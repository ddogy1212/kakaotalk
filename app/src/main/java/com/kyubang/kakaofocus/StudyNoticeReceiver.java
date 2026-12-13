package com.kyubang.kakaofocus;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
public final class StudyNoticeReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){
        if(i==null)return;
        String a=i.getAction();
        if(StudyNotice.ACTION_DISMISS.equals(a))StudyNotice.enable(c,false);
        else if(PhoneUsage.ACTION.equals(a))PhoneUsage.refresh(c);
        else if(StudyNotice.ACTION_REFRESH.equals(a)||Intent.ACTION_TIME_CHANGED.equals(a)
                ||Intent.ACTION_TIMEZONE_CHANGED.equals(a)){
            PhoneUsage.refresh(c);
            if(!StudyNotice.ACTION_REFRESH.equals(a))PhoneUsage.schedule(c);
        }
    }
}
