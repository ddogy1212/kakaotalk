package com.kyubang.kakaofocus;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import java.time.LocalDate;
import java.time.ZoneId;

/** Device-local interactive-screen duration, not a sum of individual app times.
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
    private static long read(Context c,long midnight,long now){
        try {
            UsageStatsManager m=c.getSystemService(UsageStatsManager.class);
            if(m==null)return -1;
            UsageEvents events=m.queryEvents(Math.max(0,midnight-24L*60L*MINUTE),now);
            if(events==null)return -1;
            UsageEvents.Event e=new UsageEvents.Event();
            boolean known=false,on=false;
            long from=midnight,total=0;
            while(events.hasNextEvent()){
                events.getNextEvent(e);
                long at=e.getTimeStamp();
                int t=e.getEventType();
                if(at>now)continue;
                boolean starts=t==UsageEvents.Event.SCREEN_INTERACTIVE;
                boolean stops=t==UsageEvents.Event.SCREEN_NON_INTERACTIVE||t==UsageEvents.Event.DEVICE_SHUTDOWN||t==UsageEvents.Event.DEVICE_STARTUP;
                if(!starts&&!stops)continue;
                if(at<midnight){known=true;on=starts;from=midnight;continue;}
                if(!known){known=true;on=false;from=at;}
                if(starts&&!on){on=true;from=at;}
                else if(stops&&on){total+=Math.max(0,at-Math.max(midnight,from));on=false;}
            }
            if(!known)return -1;
            // The current open interval is estimated from the last recorded transition.
            if(on)total+=Math.max(0,now-Math.max(midnight,from));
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
        AppWidgetManager w=AppWidgetManager.getInstance(c);
        boolean widget=w.getAppWidgetIds(new ComponentName(c,MiniChatWidgetProvider.class)).length>0;
        try{
            if(enabled(c)&&permitted(c)&&(widget||StudyNotice.enabled(c)))
                a.setInexactRepeating(AlarmManager.ELAPSED_REALTIME,SystemClock.elapsedRealtime()+15*MINUTE,15*MINUTE,alarm(c));
            else a.cancel(alarm(c));
        }catch(RuntimeException ignored){}
    }
    static void refresh(Context c){
        invalidate();
        try{MiniChatWidgetProvider.updateAll(c);}catch(RuntimeException ignored){}
        StudyNotice.refresh(c);
    }
}
