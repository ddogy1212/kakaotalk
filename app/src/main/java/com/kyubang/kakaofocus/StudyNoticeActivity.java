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
    private TextView state,day,dnd,usagePreview,usageState,goalLabel,previewMessage;
    private ImageView previewTimeline;
    private CheckBox usageToggle;
    private SeekBar goalBar;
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
        android.view.View preview=getLayoutInflater().inflate(R.layout.notification_study,page,false);
        day=preview.findViewById(R.id.study_day);
        day.setText(StudyNotice.countdown());
        TextView msg=preview.findViewById(R.id.study_message);
        msg.setText(StudyNotice.MESSAGE);previewMessage=msg;previewTimeline=preview.findViewById(R.id.study_timeline);
        usagePreview=preview.findViewById(R.id.study_usage);
        add(page,preview,20);
        state=text("",14,0xff483744);add(page,state,16);
        toggle=new Button(this);toggle.setAllCaps(false);add(page,toggle,8);
        toggle.setOnClickListener(v->{
            if(StudyNotice.enabled(this)){StudyNotice.enable(this,false);render();return;}
            if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},9045);return;
            }
            StudyNotice.enable(this,true);render();
        });
        TextView usageHeading=text("오늘 휴대폰 사용 시간",18,0xffb93478);
        usageHeading.setTypeface(null,Typeface.BOLD);add(page,usageHeading,22);
        usageToggle=new CheckBox(this);usageToggle.setText("수능 고정 알림에 사용 시간 표시");
        usageToggle.setChecked(PhoneUsage.enabled(this));add(page,usageToggle,6);
        usageState=text("",13,0xff483744);add(page,usageState,8);
        Button analysis=new Button(this);analysis.setAllCaps(false);analysis.setText("📊 휴대폰 사용 습관 분석");add(page,analysis,8);
        analysis.setOnClickListener(v->startActivity(new Intent(this,PhoneUsageActivity.class)));
        Button access=new Button(this);access.setAllCaps(false);access.setText("사용 기록 접근 권한");add(page,access,6);
        access.setOnClickListener(v->openSettings(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        goalLabel=text("",14,0xff483744);add(page,goalLabel,12);
        goalBar=new SeekBar(this);goalBar.setMax(14);goalBar.setProgress((PhoneUsage.goal(this)-60)/30);add(page,goalBar,0);
        usageToggle.setOnCheckedChangeListener((v,checked)->{
            PhoneUsage.configure(this,checked,60+30*goalBar.getProgress());render();
        });
        goalBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){
                goalLabel.setText("하루 색상 기준: "+PhoneUsage.format((60+30L*progress)*60000L));
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){
                PhoneUsage.configure(StudyNoticeActivity.this,usageToggle.isChecked(),60+30*bar.getProgress());render();
            }
        });
        add(page,text("기준 시간의 1/3 미만 초록, 1/3 이상 노랑, 2/3 이상 주황, 기준 이상 빨강. 색상은 수능 고정 알림의 사용 시간 글자에만 적용돼. 사진 위젯은 새 메시지 1~2개면 초록 점, 3개 이상이면 무지개 테두리가 표시돼. 열품타·EBSi 고교강의·대성마이맥 Player를 단독 사용한 시간은 자동 제외해. 다른 앱과 분할 화면으로 동시에 사용하면 한 번만 집계해. 잠금화면을 포함한 화면 활성 시간의 추정치야. 색상은 참고용이고 사용을 차단하지 않아.",12,0xff67515f),8);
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
    @Override protected void onResume(){super.onResume();PhoneUsage.schedule(this);PhoneUsage.refresh(this);render();}
    private void render(){
        if(state==null)return;
        day.setText(StudyNotice.countdown());
        if(dnd!=null)dnd.setText(StudyNotice.dndStatus(this));
        PhoneUsage.Report report=PhoneUsage.enabled(this)?PhoneUsage.report(this):new PhoneUsage.Report();
        long usage=report.available?report.total:-1;
        if(previewTimeline!=null){
            previewTimeline.setVisibility(report.available?android.view.View.VISIBLE:android.view.View.GONE);
            if(report.available)previewTimeline.setImageBitmap(PhoneUsage.timeline(report,false));
        }
        if(previewMessage!=null)previewMessage.setText(report.available&&report.streak>=20*60000L?
            "연속 "+PhoneUsage.format(report.streak)+" · 잠깐 확인":StudyNotice.MESSAGE);
        if(usagePreview!=null){
            usagePreview.setVisibility(PhoneUsage.enabled(this)?android.view.View.VISIBLE:android.view.View.GONE);
            usagePreview.setText(usage>=0?"오늘 "+PhoneUsage.format(usage):"사용 기록 확인 필요");
            usagePreview.setTextColor(usage>=0?PhoneUsage.color(PhoneUsage.level(this,usage)):0xffc7bff2);
        }
        if(usageState!=null)usageState.setText(!PhoneUsage.enabled(this)?"사용 시간 표시 꺼짐":
            !PhoneUsage.permitted(this)?"사용 기록 접근 권한 필요":usage<0?"아직 화면 기록을 읽을 수 없어":"오늘 사용 시간 (공부 앱 3개 제외): "+PhoneUsage.format(usage));
        if(goalLabel!=null)goalLabel.setText("하루 색상 기준: "+PhoneUsage.format(PhoneUsage.goal(this)*60000L));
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
