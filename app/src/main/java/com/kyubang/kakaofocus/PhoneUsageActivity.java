package com.kyubang.kakaofocus;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.*;

public final class PhoneUsageActivity extends Activity {
    private LinearLayout page;
    private static final int BG=0xff17171e,PANEL=0xff24242e,INK=0xfff7f0fa,MUTED=0xffb8afc4,ACCENT=0xfff2a6c7;
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView text(String s,int sp,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(color);
        if(bold)t.setTypeface(null,Typeface.BOLD);return t;
    }
    private GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private void add(LinearLayout parent,View v,int margin){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(margin);parent.addView(v,lp);
    }
    private LinearLayout card(int margin){
        LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(dp(16),dp(14),dp(16),dp(14));l.setBackground(bg(PANEL,18));add(page,l,margin);return l;
    }
    private void button(LinearLayout parent,String label,Runnable action){
        TextView t=text(label,14,INK,true);t.setGravity(Gravity.CENTER);t.setPadding(dp(12),dp(14),dp(12),dp(14));t.setBackground(bg(0xff41354b,13));add(parent,t,12);t.setOnClickListener(v->action.run());
    }
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        ScrollView s=new ScrollView(this);s.setFillViewport(true);s.setBackgroundColor(BG);
        page=new LinearLayout(this);page.setOrientation(1);page.setPadding(dp(18),dp(24),dp(18),dp(28));s.addView(page);setContentView(s);
    }
    @Override protected void onResume(){super.onResume();draw();}
    private void draw(){
        if(page==null)return;page.removeAllViews();
        add(page,text("SCREEN TIME / TODAY",11,ACCENT,true),0);
        add(page,text("휴대폰 사용 습관",26,INK,true),4);
        add(page,text("오늘의 사용 패턴을 알아보자. 공부 앱 3개는 집계에서 제외돼.",13,MUTED,false),7);
        if(!PhoneUsage.permitted(this)){
            LinearLayout panel=card(18);add(panel,text("사용 기록 접근 권한 필요",17,INK,true),0);
            button(panel,"설정에서 권한 허용",()->{try{startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));}catch(RuntimeException ignored){}});
            return;
        }
        PhoneUsage.invalidate();PhoneUsage.Report r=PhoneUsage.report(this);
        if(!r.available){add(card(18),text("아직 오늘의 화면 기록을 읽을 수 없어.",15,INK,true),0);button(page,"다시 확인",()->draw());return;}
        LinearLayout total=card(18);
        add(total,text("오늘 집계 시간",12,MUTED,true),0);
        add(total,text(PhoneUsage.format(r.total),33,PhoneUsage.color(PhoneUsage.level(this,r.total)),true),3);
        add(total,text("열품타 · EBSi · 대성마이맥 단독 사용 제외",11,MUTED,false),4);
        LinearLayout metrics=new LinearLayout(this);add(page,metrics,10);
        metric(metrics,"잠금 해제",r.unlocks+"회");
        metric(metrics,"평균 사용",PhoneUsage.format(r.average()));
        metric(metrics,"최장 연속",PhoneUsage.format(r.longest));
        LinearLayout pattern=card(12);
        add(pattern,text("24시간 사용 타임라인",16,INK,true),0);
        ImageView timeline=new ImageView(this);timeline.setImageBitmap(PhoneUsage.timeline(r,true));timeline.setScaleType(ImageView.ScaleType.FIT_XY);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(44));lp.topMargin=dp(12);pattern.addView(timeline,lp);
        add(pattern,text("분홍 · 집계 시간     초록 · 제외 공부 앱",11,MUTED,false),5);
        add(pattern,text("현재 연속 "+PhoneUsage.format(r.streak)+" · 사용 구간 "+r.sessions+"회",12,INK,false),8);
        LinearLayout apps=card(12);
        add(apps,text("자주 연 앱",16,INK,true),0);
        List<Map.Entry<String,PhoneUsage.AppUse>> items=new ArrayList<>(r.apps.entrySet());
        items.removeIf(e->e.getValue().opens==0&&e.getValue().ms==0);
        items.sort((x,y)->{int cmp=Integer.compare(y.getValue().opens,x.getValue().opens);return cmp!=0?cmp:Long.compare(y.getValue().ms,x.getValue().ms);});
        if(items.isEmpty())add(apps,text("아직 기록 없음",12,MUTED,false),10);
        for(int i=0;i<Math.min(6,items.size());i++){
            Map.Entry<String,PhoneUsage.AppUse> e=items.get(i);PhoneUsage.AppUse use=e.getValue();
            LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);add(apps,row,14);
            TextView name=text(appName(e.getKey()),14,INK,true);name.setMaxLines(2);row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            TextView count=text(use.opens+"회 · "+PhoneUsage.format(use.ms),12,MUTED,false);count.setGravity(Gravity.END);row.addView(count);
        }
        add(apps,text("앱 실행 횟수와 시간은 시스템 기록 기반 추정치야. 분할 화면은 최근 활성 일반 앱에 시간을 배정해 중복 집계하지 않아.",11,MUTED,false),14);
        add(page,text("잠금 해제는 전체 기기 기준이야. 평균은 공부 앱을 제외한 연속 화면 사용 구간 기준이며, 이 수치는 집중력이나 공부 성과를 평가하지 않아. 기록은 서버에 보내지 않아.",12,MUTED,false),15);
        button(page,"새로고침",()->draw());button(page,"돌아가기",()->finish());
    }
    private void metric(LinearLayout row,String title,String value){
        LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(dp(8),dp(12),dp(8),dp(12));l.setBackground(bg(PANEL,14));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(2),0,dp(2),0);row.addView(l,lp);
        TextView a=text(title,11,MUTED,false);a.setGravity(Gravity.CENTER);l.addView(a);
        TextView b=text(value,15,INK,true);b.setGravity(Gravity.CENTER);add(l,b,5);
    }
    private String appName(String pkg){try{return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg,0)).toString();}catch(Exception e){return pkg;}}
}
