package com.yaad.notes;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

/** Home screen widget: quick-add buttons + up to 4 pinned notes (never locked ones). */
public class YaadWidget extends AppWidgetProvider {
    private static final String PREFS = "yaad_widget";
    private static final int[] ROWS = {R.id.w_p1, R.id.w_p2, R.id.w_p3, R.id.w_p4};

    static void save(Context c, String json) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("data", json).apply();
        refresh(c);
    }

    static void refresh(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, YaadWidget.class));
        for (int id : ids) m.updateAppWidget(id, build(c));
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) m.updateAppWidget(id, build(c));
    }

    private static PendingIntent open(Context c, String action, String arg, int req) {
        Intent i = new Intent(c, MainActivity.class);
        i.setAction("com.yaad.notes.W." + action + "." + arg);
        i.putExtra("yaad_action", action);
        if (arg != null) i.putExtra("yaad_arg", arg);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static RemoteViews build(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        JSONObject data;
        try {
            data = new JSONObject(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("data", "{}"));
        } catch (Exception e) {
            data = new JSONObject();
        }
        JSONObject lb = data.optJSONObject("labels");
        if (lb == null) lb = new JSONObject();
        v.setTextViewText(R.id.w_note, "📝\n" + lb.optString("note", "Note"));
        v.setTextViewText(R.id.w_voice, "🎙️\n" + lb.optString("voice", "Voice"));
        v.setTextViewText(R.id.w_rem, "⏰\n" + lb.optString("reminder", "Reminder"));
        v.setTextViewText(R.id.w_kept, "📍\n" + lb.optString("kept", "Kept"));
        v.setTextViewText(R.id.w_pinhead, "📌 " + lb.optString("pinned", "Pinned"));
        v.setTextViewText(R.id.w_empty, lb.optString("empty", "Pin a note in Yaad to see it here"));

        v.setOnClickPendingIntent(R.id.w_title, open(c, "home", null, 1));
        v.setOnClickPendingIntent(R.id.w_note, open(c, "new", "note", 2));
        v.setOnClickPendingIntent(R.id.w_voice, open(c, "new", "voice", 3));
        v.setOnClickPendingIntent(R.id.w_rem, open(c, "new", "reminder", 4));
        v.setOnClickPendingIntent(R.id.w_kept, open(c, "new", "kept", 5));

        JSONArray pins = data.optJSONArray("pins");
        boolean show = data.optBoolean("show", true);
        int n = (pins == null || !show) ? 0 : Math.min(pins.length(), ROWS.length);
        for (int k = 0; k < ROWS.length; k++) {
            if (k < n) {
                JSONObject p = pins.optJSONObject(k);
                v.setViewVisibility(ROWS[k], View.VISIBLE);
                v.setTextViewText(ROWS[k], p.optString("t", ""));
                v.setOnClickPendingIntent(ROWS[k], open(c, "open", p.optString("id"), 10 + k));
            } else {
                v.setViewVisibility(ROWS[k], View.GONE);
            }
        }
        v.setViewVisibility(R.id.w_pinhead, show ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.w_empty, show && n == 0 ? View.VISIBLE : View.GONE);
        return v;
    }
}
