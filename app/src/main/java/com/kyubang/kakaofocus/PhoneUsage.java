package com.kyubang.kakaofocus;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import java.time.LocalDate;
import java.time.ZoneId;

/** Device-local interactive-screen duration excluding selected study apps.
 * No package names, app histories or message contents are retained by this feature. */
final class PhoneUsage {
    static final String ACTION="com.kyubang.kakaofocus.REFRESH_PHONE_USAGE";
    private static final String PREF="phone_usage_display";
    private static final ZoneId ZONE=ZoneId.of("Asia/Seoul");
    private static final long MINUTE=60000L;
    private static long cacheDay=-1,cacheAt=-1,cacheValue=-1;
    private static final int[] COLORS={0xff5ce7aa,0xfff2d466,0xffffa15c,0xffff687b};
    private PhoneUsage(){}
    static boolean enabled(Context c){return c.getSharedPreferences(PREF,0).getBoolean("enabled",true);}
    static int goal(Context c){return Math.max(60,Math.min(480,c.getSharedPreferences(PREF,0).getInt("goal",180)));}
    static void configure(Context c,boolean enabled,int goal){
        c.getSharedPreferences(PREF,0).edit().putBoolean("enabled",enabled).putInt("goal",Math.max(60,Math.min(480,goal))).apply();
        invalidate();schedule(c);refresh(c);
    }
    static synchronized void invalidate(){cacheAt=-1;}
    static boolean permitted(Context c){
        return Build.VERSION.SDK_INT>=28&&KakaoUsageReader.hasPermission(c);
    }
    static synchronized long today(Context c){
        if(!enabled(c)||!permitted(c))return -1;
        long now=System.currentTimeMillis(), elapsed=SystemClock.elapsedRealtime();
        long midnight=LocalDate.now(ZONE).atStartOfDay(ZONE).toInstant().toEpochMilli();
        if(cacheDay==midnight&&cacheAt>=0&&elapsed-cacheAt>=0&&elapsed-cacheAt<60000)return cacheValue;
        long result=read(c,midnight,now);
        cacheDay=midnight;cacheAt=elapsed;cacheValue=result;return result;
    }
    private static boolean excluded(String pkg){
        return "com.pallo.passiontimerscoped".equals(pkg)
                ||"com.pallo.passiontimer".equals(pkg)
                ||"com.coden.android.ebs".equals(pkg)
                ||"com.ds.mimacstudy.smartnplayer".equals(pkg);
    }
    // Count each wall-clock interval once. An excluded app only suppresses
    // time when it is the only resumed app (split-screen non-study still counts).
    private static boolean countable(java.util.Map<String,String> active,boolean locked){
        if(locked||active.isEmpty())return true;
        for(String pkg:active.values())if(!excluded(pkg))return true;
        return false;
    }
    private static long read(Context c,long midnight,long now){
        try {
            UsageStatsManager m=c.getSystemService(UsageStatsManager.class);
            if(m==null)return -1;
            UsageEvents events=m.queryEvents(Math.max(0,midnight-24L*60L*MINUTE),now);
            if(events==null)return -1;
            UsageEvents.Event e=new UsageEvents.Event();
            boolean known=false,on=false,locked=false;
            long last=midnight,total=0;
            java.util.Map<String,String> active=new java.util.HashMap<>();
            while(events.hasNextEvent()){
                events.getNextEvent(e);
                long at=e.getTimeStamp();
                if(at>now)continue;
                int t=e.getEventType();
                boolean start=t==UsageEvents.Event.SCREEN_INTERACTIVE;
                boolean stop=t==UsageEvents.Event.SCREEN_NON_INTERACTIVE;
                boolean reset=t==UsageEvents.Event.DEVICE_SHUTDOWN||t==UsageEvents.Event.DEVICE_STARTUP;
                boolean resume=t==UsageEvents.Event.ACTIVITY_RESUMED;
                boolean pause=t==UsageEvents.Event.ACTIVITY_PAUSED;
                boolean lock=t==UsageEvents.Event.KEYGUARD_SHOWN;
                boolean unlock=t==UsageEvents.Event.KEYGUARD_HIDDEN;
                if(!start&&!stop&&!reset&&!resume&&!pause&&!lock&&!unlock)continue;
                if(at>=midnight){
                    if(known&&on&&countable(active,locked))total+=Math.max(0,at-last);
                    last=Math.max(last,at);
                }
                if(start){known=true;on=true;}
                else if(stop){known=true;on=false;}
                else if(reset){known=true;on=false;locked=false;active.clear();}
                else if(lock){locked=true;}
                else if(unlock){locked=false;}
                else {
                    String pkg=e.getPackageName();
                    if(pkg==null)continue;
                    String key=pkg+"|"+String.valueOf(e.getClassName());
                    if(resume){
                        // Older Android releases only support a single resumed activity.
                        if(Build.VERSION.SDK_INT<29)active.clear();
                        active.put(key,pkg);
                    }else active.remove(key);
                }
            }
            if(!known)return -1;
            if(on&&countable(active,locked))total+=Math.max(0,now-last);
            return Math.min(Math.max(0,now-midnight),Math.max(0,total));
        }catch(RuntimeException e){return -1;}
    }
    static String format(long ms){
        if(ms<0)return "기록 확인 필요";
        long min=ms/MINUTE;
        return min>=60?(min/60)+"시간 "+(min%60)+"분":min+"분";
    }
    static int level(Context c,long ms){
        if(ms<0)return -1;
        double ratio=ms/(goal(c)*60000.0);
        return ratio>=1?3:ratio>=2.0/3?2:ratio>=1.0/3?1:0;
    }
    static int color(int level){return COLORS[Math.max(0,Math.min(3,level))];}
    private static PendingIntent alarm(Context c){
        return PendingIntent.getBroadcast(c,9050,new Intent(c,StudyNoticeReceiver.class).setAction(ACTION),
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    static void schedule(Context c){
        AlarmManager a=c.getSystemService(AlarmManager.class);
        if(a==null)return;
        try{
            if(enabled(c)&&permitted(c)&&StudyNotice.enabled(c))
                a.setInexactRepeating(AlarmManager.ELAPSED_REALTIME,SystemClock.elapsedRealtime()+15*MINUTE,15*MINUTE,alarm(c));
            else a.cancel(alarm(c));
        }catch(RuntimeException ignored){}
    }
    static void refresh(Context c){
        invalidate();
        StudyNotice.refresh(c);
    }
}
