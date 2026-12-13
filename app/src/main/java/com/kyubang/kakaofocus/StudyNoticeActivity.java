package com.kyubang.kakaofocus;
import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.*;

public final class StudyNoticeActivity extends Activity {
    private TextView state,day,dnd;
    private Button toggle;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;
    }
    private void add(LinearLayout l,android.view.View v,int top){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(top);l.addView(v,lp);
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        StudyNotice.ensureChannel(this);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        LinearLayout page=new LinearLayout(this);page.setOrientation(1);
        page.setPadding(dp(20),dp(30),dp(20),dp(24));page.setBackgroundColor(0xfffff4fa);
        scroll.addView(page);setContentView(scroll);
        TextView heading=text("수능 고정 알림",25,0xffb93478);
        heading.setTypeface(null,Typeface.BOLD);add(page,heading,0);
        add(page,text("알림창에서 공부 목표를 바로 확인해.",14,0xff67515f),10);
        LinearLayout preview=new LinearLayout(this);preview.setGravity(Gravity.CENTER_VERTICAL);
        preview.setPadding(dp(14),dp(16),dp(14),dp(16));
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xff242426);bg.setCornerRadius(dp(18));preview.setBackground(bg);
        day=text(StudyNotice.label(),16,0xffffffff);day.setTypeface(null,Typeface.BOLD);
        preview.addView(day,new LinearLayout.LayoutParams(0,-2,1));
        TextView msg=text(StudyNotice.MESSAGE,13,0xffece6ec);msg.setGravity(Gravity.END);
        preview.addView(msg,new LinearLayout.LayoutParams(0,-2,1.5f));add(page,preview,20);
        state=text("",14,0xff483744);add(page,state,16);
        toggle=new Button(this);toggle.setAllCaps(false);add(page,toggle,8);
        toggle.setOnClickListener(v->{
            if(StudyNotice.enabled(this)){StudyNotice.enable(this,false);render();return;}
            if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},9045);return;
            }
            StudyNotice.enable(this,true);render();
        });
        TextView dndHeading=text("방해금지 중에도 표시",18,0xffb93478);
        dndHeading.setTypeface(null,Typeface.BOLD);add(page,dndHeading,22);
        dnd=text("",13,0xff483744);add(page,dnd,8);
        Button exception=new Button(this);exception.setAllCaps(false);
        exception.setText("수능 알림만 예외 설정");add(page,exception,8);
        exception.setOnClickListener(v->{
            StudyNotice.ensureChannel(this);
            openSettings(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID,StudyNotice.CHANNEL));
        });
        add(page,text("수능 고정 알림의 '방해금지 무시'를 켜 줘. 메뉴가 없으면 아래 방해금지 설정에서 앱 알림에 카톡 한눈에 정식을 추가해. 알림 방식은 무음으로 유지해.",12,0xff67515f),5);
        Button dndSettings=new Button(this);dndSettings.setAllCaps(false);
        dndSettings.setText("갤럭시 방해금지 예외 설정");add(page,dndSettings,8);
        dndSettings.setOnClickListener(v->openSettings(new Intent("android.settings.ZEN_MODE_SETTINGS")));
        add(page,text("예외를 허용해도 안 보이면 방해금지 > 알림 숨기기 > 알림창에서 숨기기(또는 모두 숨기기)를 확인해. 해당 설정을 끄면 다른 무음 알림도 보일 수 있어.",12,0xff67515f),5);
        Button settings=new Button(this);settings.setAllCaps(false);settings.setText("시스템 알림 권한 설정");add(page,settings,8);
        settings.setOnClickListener(v->openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())));
        add(page,text("무음 · 매일 날짜 갱신 · 재부팅 후 복구\n직접 알림을 지우거나 이곳에서 끄면 고정 알림이 중지돼. 방해금지 전체 설정은 앱에서 임의로 변경하지 않아.",12,0xff67515f),16);
        Button back=new Button(this);back.setText("돌아가기");add(page,back,12);back.setOnClickListener(v->finish());
    }
    private void openSettings(Intent i){
        try {startActivity(i);}
        catch(android.content.ActivityNotFoundException|SecurityException unavailable){
            try{startActivity(new Intent(Settings.ACTION_SETTINGS));}
            catch(RuntimeException ignored){Toast.makeText(this,"휴대전화 설정에서 알림을 확인해 줘.",Toast.LENGTH_LONG).show();}
        }
    }
    @Override protected void onResume(){super.onResume();StudyNotice.refresh(this);render();}
    private void render(){
        if(state==null)return;
        day.setText(StudyNotice.label());
        if(dnd!=null)dnd.setText(StudyNotice.dndStatus(this));
        boolean on=StudyNotice.enabled(this);
        state.setText(!on?"고정 알림 꺼짐":StudyNotice.allowed(this)?"고정 알림 사용 중":"시스템 알림 권한 또는 채널 설정 필요");
        toggle.setText(on?"고정 알림 끄기":"고정 알림 켜기");
    }
    @Override public void onRequestPermissionsResult(int request,String[] perms,int[] results){
        super.onRequestPermissionsResult(request,perms,results);
        if(request==9045&&results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)StudyNotice.enable(this,true);
        render();
    }
}
