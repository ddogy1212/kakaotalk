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
import java.util.*;
import android.graphics.*;

/** Device-local interactive-screen duration excluding selected study apps.
 * Aggregates are cached in process memory only; no raw event history or message contents are saved. */
final class PhoneUsage {
    static final String ACTION="com.kyubang.kakaofocus.REFRESH_PHONE_USAGE";
    private static final String PREF="phone_usage_display";
    private static final ZoneId ZONE=ZoneId.of("Asia/Seoul");
    private static final long MINUTE=60000L;
    private static long cacheDay=-1,cacheAt=-1;
    private static Report cached;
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
    static final class AppUse {
        long ms; int opens;
    }
    static final class Report {
        boolean available;
        long total, streak, longest, lastEnd=-1, runStart=-1;
        int unlocks, sessions;
        final long[] hours=new long[24], studyHours=new long[24];
        final Map<String,AppUse> apps=new HashMap<>();
        void add(long start,long end,long midnight,String pkg,boolean study){
            if(end<=start)return;
            long from=start;
            while(from<end){
                int hour=(int)((from-midnight)/3600000L);
                if(hour<0||hour>=24)break;
                long next=Math.min(end,midnight+(hour+1L)*3600000L);
                (study?studyHours:hours)[hour]+=next-from;
                from=next;
            }
            if(study)return;
            total+=end-start;
            if(lastEnd!=start){sessions++;runStart=start;}
            lastEnd=end;longest=Math.max(longest,end-runStart);
            if(pkg!=null)apps.computeIfAbsent(pkg,k->new AppUse()).ms+=end-start;
        }
        long average(){return sessions==0?0:total/sessions;}
    }
    static long today(Context c){Report r=report(c);return enabled(c)&&r.available?r.total:-1;}
    static synchronized Report report(Context c){
        if(!permitted(c))return new Report();
        long now=System.currentTimeMillis(), elapsed=SystemClock.elapsedRealtime();
        long midnight=LocalDate.now(ZONE).atStartOfDay(ZONE).toInstant().toEpochMilli();
        if(cached!=null&&cacheDay==midnight&&cacheAt>=0&&elapsed-cacheAt>=0&&elapsed-cacheAt<30000)return cached;
        cached=read(c,midnight,now);cacheDay=midnight;cacheAt=elapsed;return cached;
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
    private static String foreground(Map<String,String> active,boolean locked){
        if(locked)return null;
        String result=null;
        for(String pkg:active.values())if(!excluded(pkg))result=pkg;
        return result;
    }
    private static void interval(Report r,Map<String,String> active,boolean locked,
                                 long from,long to,long midnight,boolean on){
        if(!on||to<=from)return;
        boolean study=!countable(active,locked);
        r.add(from,to,midnight,foreground(active,locked),study);
    }
    private static Report read(Context c,long midnight,long now){
        Report r=new Report();
        try{
            UsageStatsManager m=c.getSystemService(UsageStatsManager.class);
            if(m==null)return r;
            UsageEvents events=m.queryEvents(Math.max(0,midnight-24L*60L*MINUTE),now);
            if(events==null)return r;
            UsageEvents.Event e=new UsageEvents.Event();
            boolean known=false,on=false,locked=false,lockKnown=false;
            long last=midnight;
            Map<String,String> active=new LinkedHashMap<>();
            Map<String,Long> lastOpen=new HashMap<>();
            while(events.hasNextEvent()){
                events.getNextEvent(e);
                long at=e.getTimeStamp();
                if(at>now)continue;
                int t=e.getEventType();
                boolean start=t==UsageEvents.Event.SCREEN_INTERACTIVE;
                boolean stop=t==UsageEvents.Event.SCREEN_NON_INTERACTIVE;
                boolean reset=t==UsageEvents.Event.DEVICE_SHUTDOWN||t==UsageEvents.Event.DEVICE_STARTUP;
                boolean resume=t==UsageEvents.Event.ACTIVITY_RESUMED;
                boolean pause=t==UsageEvents.Event.ACTIVITY_PAUSED||t==UsageEvents.Event.ACTIVITY_STOPPED;
                boolean lock=t==UsageEvents.Event.KEYGUARD_SHOWN;
                boolean unlock=t==UsageEvents.Event.KEYGUARD_HIDDEN;
                if(!start&&!stop&&!reset&&!resume&&!pause&&!lock&&!unlock)continue;
                if(at>=midnight){
                    interval(r,active,locked,last,at,midnight,known&&on);
                    last=Math.max(last,at);
                }
                if(start){known=true;on=true;}
                else if(stop){known=true;on=false;}
                else if(reset){known=true;on=false;locked=false;lockKnown=false;active.clear();}
                else if(lock){locked=true;lockKnown=true;}
                else if(unlock){
                    if(at>=midnight&&(!lockKnown||locked))r.unlocks++;
                    locked=false;lockKnown=true;
                }else{
                    String pkg=e.getPackageName();
                    if(pkg==null)continue;
                    String key=pkg+"|"+String.valueOf(e.getClassName());
                    if(resume){
                        boolean wasActive=active.containsValue(pkg);
                        if(Build.VERSION.SDK_INT<29)active.clear();
                        active.remove(key);active.put(key,pkg);
                        if(at>=midnight&&!excluded(pkg)&&!wasActive&&on&&!locked
                              &&at-lastOpen.getOrDefault(pkg,0L)>=3000L){
                            r.apps.computeIfAbsent(pkg,k->new AppUse()).opens++;
                            lastOpen.put(pkg,at);
                        }
                    }else active.remove(key);
                }
            }
            if(!known)return new Report();
            interval(r,active,locked,last,now,midnight,on);
            if(on&&countable(active,locked)&&r.lastEnd==now&&r.runStart>=0)r.streak=now-r.runStart;
            r.available=true;return r;
        }catch(RuntimeException e){return new Report();}
    }
    static String shortTime(long ms){
        long n=Math.max(0,ms/60000L);
        return n>=60?(n/60)+"h "+(n%60)+"m":n+"m";
    }
    static Bitmap timeline(Report r,boolean labels){
        return timeline(r,labels,false);
    }
    static Bitmap compactTimeline(Report r){return timeline(r,true,true);}
    private static Bitmap timeline(Report r,boolean labels,boolean compact){
        int w=720,h=compact?52:labels?88:28;
        Bitmap bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(bitmap);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        float cell=w/24f,top=compact?2:labels?4:2,bottom=compact?22:labels?55:26;
        for(int i=0;i<24;i++){
            float x=i*cell+2,right=(i+1)*cell-2;
            p.setColor(0xff45444f);c.drawRoundRect(x,top,right,bottom,4,4,p);
            if(!r.available)continue;
            float study=Math.min(1f,r.studyHours[i]/3600000f),use=Math.min(1f,r.hours[i]/3600000f);
            float width=right-x;
            if(study>0){p.setColor(0xff64cbb2);c.drawRoundRect(x,top,x+width*study,bottom,3,3,p);}
            if(use>0){p.setColor(0xfff2a6c7);c.drawRoundRect(x+width*study,top,Math.min(right,x+width*(study+use)),bottom,3,3,p);}
        }
        if(labels){
            float y=compact?49:82;
            p.setColor(0xffe3dce8);p.setTextSize(compact?28:25);
            p.setTextAlign(Paint.Align.LEFT);c.drawText("00",2,y,p);
            p.setTextAlign(Paint.Align.CENTER);c.drawText("06",w/4f,y,p);c.drawText("12",w/2f,y,p);c.drawText("18",w*3/4f,y,p);
            p.setTextAlign(Paint.Align.RIGHT);c.drawText("24",w-2,y,p);
        }
        return bitmap;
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
                a.setInexactRepeating(AlarmManager.ELAPSED_REALTIME,SystemClock.elapsedRealtime()+5*MINUTE,5*MINUTE,alarm(c));
            else a.cancel(alarm(c));
        }catch(RuntimeException ignored){}
    }
    static void refresh(Context c){
        invalidate();
        StudyNotice.refresh(c);
    }
}
