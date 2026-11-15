package com.yaad.notes;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;

/** Turns the app's reminders into real Android alarms + notifications. */
final class Reminders {
    static final String CHANNEL = "reminders";
    private static final String PREFS = "yaad_reminders";

    static void ensureChannel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Your Yaad reminders");
            ch.enableVibration(true);
            nm.createNotificationChannel(ch);
        }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** Replace every scheduled reminder with the list from the app. */
    static synchronized void sync(Context c, String json) {
        try {
            JSONArray old = new JSONArray(prefs(c).getString("list", "[]"));
            for (int i = 0; i < old.length(); i++) cancel(c, old.getJSONObject(i).optString("id"));
            JSONArray list = new JSONArray(json == null ? "[]" : json);
            prefs(c).edit().putString("list", list.toString()).apply();
            scheduleAll(c, list);
        } catch (Exception ignored) { }
    }

    static void rescheduleStored(Context c) {
        try { scheduleAll(c, new JSONArray(prefs(c).getString("list", "[]"))); } catch (Exception ignored) { }
    }

    private static void scheduleAll(Context c, JSONArray list) throws Exception {
        for (int i = 0; i < list.length(); i++) {
            JSONObject r = list.getJSONObject(i);
            long at = nextTime(r.optLong("at"), r.optString("repeat", "none"));
            if (at > 0) schedule(c, r, at);
        }
    }

    /** Next time ≥ now for repeating reminders; past one-off reminders return 0 (already due). */
    static long nextTime(long at, String repeat) {
        long now = System.currentTimeMillis();
        if (at > now) return at;
        if (repeat == null || "none".equals(repeat)) return 0;
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(at);
        int guard = 0;
        while (cal.getTimeInMillis() <= now && guard++ < 5000) {
            switch (repeat) {
                case "daily": cal.add(Calendar.DAY_OF_YEAR, 1); break;
                case "weekly": cal.add(Calendar.WEEK_OF_YEAR, 1); break;
                case "monthly": cal.add(Calendar.MONTH, 1); break;
                case "yearly": cal.add(Calendar.YEAR, 1); break;
                default: return 0;
            }
        }
        return cal.getTimeInMillis();
    }

    private static PendingIntent pending(Context c, JSONObject r, int flags) {
        Intent i = new Intent(c, AlarmReceiver.class);
        i.setAction("com.yaad.notes.REMINDER." + r.optString("id"));
        i.putExtra("id", r.optString("id"));
        i.putExtra("title", r.optString("title", "Reminder"));
        i.putExtra("body", r.optString("body", ""));
        i.putExtra("repeat", r.optString("repeat", "none"));
        return PendingIntent.getBroadcast(c, r.optString("id").hashCode(), i, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    static void schedule(Context c, JSONObject r, long at) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = pending(c, r, PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    static void cancel(Context c, String id) {
        try {
            JSONObject r = new JSONObject().put("id", id);
            PendingIntent pi = pending(c, r, PendingIntent.FLAG_NO_CREATE);
            AlarmManager am = c.getSystemService(AlarmManager.class);
            if (pi != null && am != null) { am.cancel(pi); pi.cancel(); }
        } catch (Exception ignored) { }
    }

    /** After a repeating reminder fires, store and schedule its next time. */
    static synchronized void advance(Context c, String id) {
        try {
            JSONArray list = new JSONArray(prefs(c).getString("list", "[]"));
            for (int i = 0; i < list.length(); i++) {
                JSONObject r = list.getJSONObject(i);
                if (!id.equals(r.optString("id"))) continue;
                long next = nextTime(r.optLong("at"), r.optString("repeat", "none"));
                if (next > 0) { r.put("at", next); schedule(c, r, next); }
            }
            prefs(c).edit().putString("list", list.toString()).apply();
        } catch (Exception ignored) { }
    }
}
