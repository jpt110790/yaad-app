package com.yaad.notes;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        String id = intent.getStringExtra("id");
        String title = intent.getStringExtra("title");
        String body = intent.getStringExtra("body");
        String repeat = intent.getStringExtra("repeat");
        if (id == null) return;

        Reminders.ensureChannel(c);
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(c, Reminders.CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("⏰ " + (title == null || title.isEmpty() ? "Reminder" : title))
                .setContentText(body == null || body.isEmpty() ? "Tap to open Yaad" : body)
                .setStyle(new Notification.BigTextStyle().bigText(body == null || body.isEmpty() ? "Tap to open Yaad" : body))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setColor(0xFFFF4FB8)
                .build();
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) {
            try { nm.notify(id.hashCode(), n); } catch (SecurityException ignored) { }
        }

        if (repeat != null && !"none".equals(repeat)) Reminders.advance(c, id);
    }
}
