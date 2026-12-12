package org.sosalerter.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import androidx.core.app.NotificationCompat;

/** Fires at the scheduled time and brings up the fake incoming-call screen. */
public class FakeCallReceiver extends BroadcastReceiver {
    private static final String CHANNEL = "safeline_fakecall";

    @Override
    public void onReceive(Context context, Intent intent) {
        Intent ring = new Intent(context, FakeCallRingingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("name", intent.getStringExtra("name"))
                .putExtra("number", intent.getStringExtra("number"))
                .putExtra("tone", intent.getIntExtra("tone", 0));

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL,
                    context.getString(R.string.ch_fakecall), NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(ch);
            PendingIntent pi = PendingIntent.getActivity(context, 4243, ring,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n = new NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_phone)
                    .setContentTitle(intent.getStringExtra("name"))
                    .setContentText(context.getString(R.string.fake_incoming))
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setFullScreenIntent(pi, true)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(4244, n);
        }
        try { context.startActivity(ring); } catch (Exception ignored) {}
    }
}
