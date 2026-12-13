package com.kyubang.kakaofocus;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.view.View;
import android.widget.RemoteViews;

public final class MiniChatWidgetProvider extends AppWidgetProvider {
    @Override public void onEnabled(Context c){PhoneUsage.schedule(c);}
    @Override public void onDisabled(Context c){PhoneUsage.schedule(c);}
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) { updateAll(c); PhoneUsage.schedule(c); }
    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m,int id,android.os.Bundle options){updateAll(c);}
    // Transparent centre; the soft halo and saturated rim cover only the edge.
    // A static sweep gradient avoids continuous launcher redraws or a timer.
    private static Bitmap rainbow;
    private static synchronized Bitmap rainbowFrame() {
        if(rainbow!=null&&!rainbow.isRecycled())return rainbow;
        final int size=256;
        Bitmap image=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(image);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setShader(new SweepGradient(size/2f,size/2f,
            new int[]{0xffff4b79,0xffffa143,0xffffe86a,0xff55f1a3,
                      0xff49d7ff,0xff717bff,0xffd767ff,0xffff4b79},null));
        // Layered translucent strokes imitate a neon glow while preserving
        // the centre of the user's photo.
        RectF edge=new RectF(6,6,size-6,size-6);
        paint.setStrokeWidth(17);paint.setAlpha(38);
        canvas.drawRoundRect(edge,40,40,paint);
        paint.setStrokeWidth(11);paint.setAlpha(95);
        canvas.drawRoundRect(edge,40,40,paint);
        paint.setStrokeWidth(6);paint.setAlpha(255);
        canvas.drawRoundRect(edge,40,40,paint);
        paint.setStrokeWidth(2);paint.setAlpha(235);
        paint.setShader(null);paint.setColor(0xfffdf5ff);paint.setAlpha(155);
        canvas.drawRoundRect(new RectF(6,6,size-6,size-6),40,40,paint);
        rainbow=image;return image;
    }
    private static final Bitmap[][] frames=new Bitmap[2][4];
    private static synchronized Bitmap combinedFrame(boolean hasRainbow,int level){
        if(level<0)return rainbowFrame();
        int index=hasRainbow?1:0;
        if(frames[index][level]!=null)return frames[index][level];
        Bitmap image=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(image);
        if(hasRainbow)canvas.drawBitmap(rainbowFrame(),0,0,null);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(PhoneUsage.color(level));
        float inset=hasRainbow?17f:7f;
        RectF edge=new RectF(inset,inset,256-inset,256-inset);
        paint.setStrokeWidth(9);paint.setAlpha(55);
        canvas.drawRoundRect(edge,Math.max(22,40-inset+7),Math.max(22,40-inset+7),paint);
        paint.setStrokeWidth(4);paint.setAlpha(255);
        canvas.drawRoundRect(edge,Math.max(22,40-inset+7),Math.max(22,40-inset+7),paint);
        frames[index][level]=image;return image;
    }
    static void updateAll(Context c) {
        AppWidgetManager m=AppWidgetManager.getInstance(c);
        int[] ids=m.getAppWidgetIds(new ComponentName(c,MiniChatWidgetProvider.class));
        if(ids.length==0) return;
        RemoteViews v=new RemoteViews(c.getPackageName(),R.layout.widget_mini_chat);
        Bitmap b=MiniChatStore.bitmap(c);
        v.setViewVisibility(R.id.mini_photo,b==null?View.GONE:View.VISIBLE);
        v.setViewVisibility(R.id.mini_icon,b==null?View.VISIBLE:View.GONE);
        if(b!=null) v.setImageViewBitmap(R.id.mini_photo,b);
        int count=MiniChatStore.count();
        boolean indicators=MiniChatStore.showCount(c);
        v.setViewVisibility(R.id.mini_badge,indicators&&count>0?View.VISIBLE:View.GONE);
        boolean rainbow=indicators&&count>=2;
        int usageLevel=PhoneUsage.level(c,PhoneUsage.today(c));
        boolean hasFrame=rainbow||usageLevel>=0;
        v.setViewVisibility(R.id.mini_rainbow,hasFrame?View.VISIBLE:View.GONE);
        if(hasFrame) v.setImageViewBitmap(R.id.mini_rainbow,combinedFrame(rainbow,usageLevel));
        Intent i=new Intent(c,MiniChatActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.mini_root,PendingIntent.getActivity(c,714,i,
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));
        m.updateAppWidget(ids,v);
        if(b!=null)b.recycle();
    }
}
