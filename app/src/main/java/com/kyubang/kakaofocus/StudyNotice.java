package com.kyubang.kakaofocus;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.RemoteViews;
import java.time.LocalDate;
import java.time.ZoneId;

final class StudyNotice {
    static final String ACTION_REFRESH="com.kyubang.kakaofocus.STUDY_NOTICE_REFRESH";
    static final String ACTION_DISMISS="com.kyubang.kakaofocus.STUDY_NOTICE_DISMISS";
    static final String CHANNEL="study_countdown_v1";
    static final int ID=9041;
    static final String MESSAGE="벌써 포기하는거냐 공부해라";
    static final String PREF="study_notice_settings";
    private StudyNotice(){}
    static boolean enabled(Context c){return c.getSharedPreferences(PREF,0).getBoolean("enabled",false);}
    static String label(){return ExamDay.label().replace("수능 ","수능까지 ");}
    static String countdown(){return ExamDay.label().replace("수능 ","");}
    static void enable(Context c,boolean enabled){
        c.getSharedPreferences(PREF,0).edit().putBoolean("enabled",enabled).apply();
        if(enabled) refresh(c); else stop(c);
        PhoneUsage.schedule(c);
    }
    static boolean allowed(Context c){
        NotificationManager m=c.getSystemService(NotificationManager.class);
        if(m==null||!m.areNotificationsEnabled())return false;
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false;
        NotificationChannel channel=m.getNotificationChannel(CHANNEL);
        return channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    private static PendingIntent broadcast(Context c,String action,int id){
        return PendingIntent.getBroadcast(c,id,new Intent(c,StudyNoticeReceiver.class).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    // Keep the existing channel ID so the user's notification preferences
    // and any manually granted DND exception survive an update.
    static void ensureChannel(Context c){
        NotificationManager m=c.getSystemService(NotificationManager.class);
        if(m==null||m.getNotificationChannel(CHANNEL)!=null)return;
        NotificationChannel channel=new NotificationChannel(CHANNEL,"수능 고정 알림",NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("소리 없이 수능 D-day와 공부 문구를 표시합니다.");
        channel.setSound(null,null);channel.enableVibration(false);channel.setShowBadge(false);
        m.createNotificationChannel(channel);
    }
    static String dndStatus(Context c){
        NotificationManager m=c.getSystemService(NotificationManager.class);
        if(m==null)return "방해금지 상태 확인 불가";
        NotificationChannel channel=m.getNotificationChannel(CHANNEL);
        boolean bypass=channel!=null&&channel.canBypassDnd();
        int filter=m.getCurrentInterruptionFilter();
        if(filter==NotificationManager.INTERRUPTION_FILTER_ALL)
            return bypass?"방해금지 꺼짐 · 알림 예외 설정됨":"방해금지 꺼짐 · 필요 시 예외 설정";
        if(filter==NotificationManager.INTERRUPTION_FILTER_PRIORITY&&bypass)
            return "방해금지 켜짐 · 채널 예외 설정됨 (시스템 정책에 따라 표시)";
        if(filter==NotificationManager.INTERRUPTION_FILTER_NONE||filter==NotificationManager.INTERRUPTION_FILTER_ALARMS)
            return "방해금지 제한 모드 · 시스템에서 앱 알림 예외를 허용해야 해.";
        return "방해금지 켜짐 · 수능 알림 예외와 알림 숨기기 설정을 확인해 줘.";
    }
    static void refresh(Context c){
        if(!enabled(c))return;
        NotificationManager m=c.getSystemService(NotificationManager.class);
        if(m==null)return;
        try {
            ensureChannel(c);
            if(allowed(c)){
                RemoteViews row=new RemoteViews(c.getPackageName(),R.layout.notification_study);
                row.setTextViewText(R.id.study_day,countdown());
                row.setTextViewText(R.id.study_message,MESSAGE);
                PhoneUsage.Report report=PhoneUsage.enabled(c)?PhoneUsage.report(c):new PhoneUsage.Report();
                long usage=report.available?report.total:-1;
                boolean show=PhoneUsage.enabled(c);
                boolean hasUsage=show&&report.available;
                boolean warn=hasUsage&&report.streak>=20*60000L;
                if(warn)row.setTextViewText(R.id.study_message,"연속 "+PhoneUsage.format(report.streak)+" · 잠깐 확인");
                row.setViewVisibility(R.id.study_timeline,hasUsage?android.view.View.VISIBLE:android.view.View.GONE);
                if(hasUsage)row.setImageViewBitmap(R.id.study_timeline,PhoneUsage.timeline(report,false));
                row.setViewVisibility(R.id.study_usage,show?android.view.View.VISIBLE:android.view.View.GONE);
                row.setTextViewText(R.id.study_usage,usage>=0?"오늘 "+PhoneUsage.format(usage):"사용 기록 확인 필요");
                row.setTextColor(R.id.study_usage,usage>=0?PhoneUsage.color(PhoneUsage.level(c,usage)):0xffc7bff2);
                RemoteViews expanded=new RemoteViews(c.getPackageName(),R.layout.notification_study_expanded);
                expanded.setTextViewText(R.id.study_big_day,label());
                expanded.setTextViewText(R.id.study_big_usage,hasUsage?"오늘 "+PhoneUsage.format(usage):"사용 기록 확인 필요");
                expanded.setTextColor(R.id.study_big_usage,hasUsage?PhoneUsage.color(PhoneUsage.level(c,usage)):0xffc7bff2);
                expanded.setTextViewText(R.id.study_big_streak,warn?"연속 사용 "+PhoneUsage.format(report.streak):"연속 사용 20분 이상부터 표시");
                expanded.setViewVisibility(R.id.study_big_usage,show?android.view.View.VISIBLE:android.view.View.GONE);
                expanded.setViewVisibility(R.id.study_big_streak,show?android.view.View.VISIBLE:android.view.View.GONE);
                expanded.setViewVisibility(R.id.study_big_timeline,hasUsage?android.view.View.VISIBLE:android.view.View.GONE);
                expanded.setViewVisibility(R.id.study_big_legend,hasUsage?android.view.View.VISIBLE:android.view.View.GONE);
                if(hasUsage)expanded.setImageViewBitmap(R.id.study_big_timeline,PhoneUsage.timeline(report,true));
                Intent settings=new Intent(c,StudyNoticeActivity.class);
                PendingIntent open=PendingIntent.getActivity(c,9042,settings,
                    PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
                Notification n=new Notification.Builder(c,CHANNEL)
                    .setSmallIcon(R.drawable.ic_study_notice)
                    .setContentTitle(label()).setContentText(MESSAGE)
                    .setCustomContentView(row).setCustomBigContentView(expanded)
                    .setStyle(new Notification.DecoratedCustomViewStyle())
                    .setContentIntent(open).setDeleteIntent(broadcast(c,ACTION_DISMISS,9043))
                    .setOngoing(true).setAutoCancel(false).setOnlyAlertOnce(true)
                    .setShowWhen(false).setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setCategory(Notification.CATEGORY_REMINDER).build();
                m.notify(ID,n);
            }
        }catch(RuntimeException ignored){}
        schedule(c);
    }
    private static void schedule(Context c){
        if(!enabled(c))return;
        AlarmManager am=c.getSystemService(AlarmManager.class);
        if(am==null)return;
        ZoneId korea=ZoneId.of("Asia/Seoul");
        long next=LocalDate.now(korea).plusDays(1).atStartOfDay(korea).plusMinutes(1).toInstant().toEpochMilli();
        try{am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next,broadcast(c,ACTION_REFRESH,9044));}catch(RuntimeException ignored){}
    }
    private static void stop(Context c){
        NotificationManager m=c.getSystemService(NotificationManager.class);
        if(m!=null)m.cancel(ID);
        AlarmManager am=c.getSystemService(AlarmManager.class);
        if(am!=null)am.cancel(broadcast(c,ACTION_REFRESH,9044));
    }
}
