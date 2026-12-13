package com.telefonhooshmand.app;
import android.app.*;
import android.content.Intent;
import android.os.*;
import androidx.core.app.NotificationCompat;

public final class CallService extends Service {
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        String channel="th-live-audio";
        if(Build.VERSION.SDK_INT>=26)getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(channel,"مکالمه فعال",NotificationManager.IMPORTANCE_LOW));
        PendingIntent back=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),PendingIntent.FLAG_IMMUTABLE);
        startForeground(192,new NotificationCompat.Builder(this,channel).setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("مکالمه تلفن هوشمند").setContentText("برای بازگشت به مکالمه لمس کنید.")
            .setContentIntent(back).setOngoing(true).build());
        return START_NOT_STICKY;
    }
}
