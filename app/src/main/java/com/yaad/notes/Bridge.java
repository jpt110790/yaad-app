package com.yaad.notes;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.webkit.JavascriptInterface;

/** Methods the web page can call as window.YaadNative.*  (run on a background thread). */
public class Bridge {
    private final MainActivity a;

    Bridge(MainActivity activity) { this.a = activity; }

    @JavascriptInterface public boolean isApp() { return true; }

    @JavascriptInterface public String version() { return BuildConfigCompat.versionName(a); }

    @JavascriptInterface
    public void copy(String text) {
        a.runOnUiThread(() -> {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Yaad", text));
        });
    }

    @JavascriptInterface public void openUrl(String url) { a.runOnUiThread(() -> a.openExternal(url)); }

    @JavascriptInterface
    public void vibrate(int ms) {
        Vibrator v = (Vibrator) a.getSystemService(Context.VIBRATOR_SERVICE);
        if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(Math.max(5, ms), VibrationEffect.DEFAULT_AMPLITUDE));
    }

    @JavascriptInterface public void setBars(String color, boolean darkIcons) { a.setBars(color, darkIcons); }

    /* sharing */
    @JavascriptInterface public void share(String subject, String text, String pkg) { a.share(subject, text, pkg); }
    @JavascriptInterface public void email(String subject, String text) { a.email(subject, text); }

    @JavascriptInterface public void shareImages(String subject, String text, String imagesJson, String pkg) { a.shareImages(subject, text, imagesJson, pkg); }

    /* things shared into Yaad, widget taps */
    @JavascriptInterface public String takeIncoming() { return a.takeIncoming(); }

    /* privacy shield: no screenshots, hidden in recent apps */
    @JavascriptInterface public void setSecure(boolean on) { a.setSecure(on); }

    /* home screen widget */
    @JavascriptInterface public void updateWidget(String json) { YaadWidget.save(a, json); }

    /* speech-to-text */
    @JavascriptInterface public boolean speechAvailable() { return a.speechAvailable(); }
    @JavascriptInterface public void startSpeech(String lang) { a.startSpeech(lang); }

    /* backups */
    @JavascriptInterface public void saveFile(String name, String data, String cbId) { a.saveFile(name, data, cbId); }

    /* reminders → real notifications */
    @JavascriptInterface public void ensureNotifications() { a.ensureNotifications(); }
    @JavascriptInterface public boolean exactAlarmsAllowed() { return a.exactAlarmsAllowed(); }
    @JavascriptInterface public void requestExactAlarms() { a.requestExactAlarms(); }
    @JavascriptInterface public void syncReminders(String json) { Reminders.sync(a, json); }

    /* fingerprint (Android Keystore + BiometricPrompt) */
    @JavascriptInterface public boolean bioAvailable() { return Bio.available(a); }
    @JavascriptInterface public boolean bioEnrolled() { return Bio.enrolled(a); }
    @JavascriptInterface public void bioRemove() { Bio.remove(a); }

    @JavascriptInterface
    public void bioEnroll(String rawB64, String cbId) {
        a.runOnUiThread(() -> Bio.enroll(a, rawB64, (ok, val) -> a.resolve(cbId, ok, val)));
    }

    @JavascriptInterface
    public void bioUnlock(String cbId) {
        a.runOnUiThread(() -> Bio.unlock(a, (ok, val) -> a.resolve(cbId, ok, val)));
    }
}
