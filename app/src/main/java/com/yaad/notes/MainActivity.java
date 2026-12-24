package com.yaad.notes;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.view.View;
import android.view.Window;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

public class MainActivity extends Activity {
    static final int RC_FILE = 11, RC_SPEECH = 12, RC_SAVE = 13, RC_NOTIF = 14;

    WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private String pendingSaveData, pendingSaveCb;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Reminders.ensureChannel(this);

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#FFF8EC"));
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        s.setSupportZoom(false);

        web.addJavascriptInterface(new Bridge(this), "YaadNative");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if ("file".equals(u.getScheme())) return false;
                openExternal(u.toString());
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try {
                    startActivityForResult(params.createIntent(), RC_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl("file:///android_asset/www/index.html");
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onPause() { super.onPause(); web.onPause(); }

    @Override
    protected void onResume() { super.onResume(); web.onResume(); }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.__yaadBack ? String(window.__yaadBack()) : 'false'", v -> {
            if (!"\"true\"".equals(v)) moveTaskToBack(true);
        });
    }

    /* ---------- helpers used by Bridge ---------- */

    void js(String code) {
        runOnUiThread(() -> web.evaluateJavascript(code, null));
    }

    void resolve(String cbId, boolean ok, String value) {
        js("window.__yaadResolve && window.__yaadResolve(" + JSONObject.quote(cbId) + "," + ok + ","
                + (value == null ? "null" : JSONObject.quote(value)) + ")");
    }

    void openExternal(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ignored) { }
    }

    boolean speechAvailable() {
        return !getPackageManager().queryIntentActivities(
                new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isEmpty();
    }

    void startSpeech() {
        runOnUiThread(() -> {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak now…");
            try {
                startActivityForResult(i, RC_SPEECH);
            } catch (ActivityNotFoundException e) {
                js("window.__yaadSpeech && window.__yaadSpeech(false,'unavailable')");
            }
        });
    }

    void saveFile(String name, String data, String cbId) {
        runOnUiThread(() -> {
            pendingSaveData = data;
            pendingSaveCb = cbId;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, name);
            try {
                startActivityForResult(i, RC_SAVE);
            } catch (ActivityNotFoundException e) {
                resolve(cbId, false, "unavailable");
            }
        });
    }

    /** Android share sheet; if pkg is given (e.g. WhatsApp) try that app first. */
    void share(String subject, String text, String pkg) {
        runOnUiThread(() -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, text);
            if (subject != null && !subject.isEmpty()) i.putExtra(Intent.EXTRA_SUBJECT, subject);
            if (pkg != null && !pkg.isEmpty()) {
                String[] pkgs = "com.whatsapp".equals(pkg) ? new String[]{"com.whatsapp", "com.whatsapp.w4b"} : new String[]{pkg};
                for (String p : pkgs) {
                    try {
                        Intent direct = new Intent(i);
                        direct.setPackage(p);
                        startActivity(direct);
                        return;
                    } catch (ActivityNotFoundException ignored) { }
                }
            }
            try {
                startActivity(Intent.createChooser(i, "Share note"));
            } catch (ActivityNotFoundException ignored) { }
        });
    }

    void email(String subject, String text) {
        runOnUiThread(() -> {
            Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"));
            i.putExtra(Intent.EXTRA_SUBJECT, subject == null ? "" : subject);
            i.putExtra(Intent.EXTRA_TEXT, text);
            try {
                startActivity(i);
            } catch (ActivityNotFoundException e) {
                share(subject, text, null);
            }
        });
    }

    void ensureNotifications() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, RC_NOTIF));
        }
    }

    void setBars(String color, boolean darkIcons) {
        runOnUiThread(() -> {
            try {
                int c = Color.parseColor(color);
                Window w = getWindow();
                w.setStatusBarColor(c);
                w.setNavigationBarColor(c);
                web.setBackgroundColor(c);
                View d = w.getDecorView();
                int flags = d.getSystemUiVisibility();
                if (darkIcons) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                else flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
                d.setSystemUiVisibility(flags);
            } catch (Exception ignored) { }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == RC_FILE) {
            if (fileCallback != null) {
                fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
                fileCallback = null;
            }
        } else if (requestCode == RC_SPEECH) {
            String text = null;
            if (resultCode == RESULT_OK && data != null) {
                ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                if (r != null && !r.isEmpty()) text = r.get(0);
            }
            if (text != null) js("window.__yaadSpeech && window.__yaadSpeech(true," + JSONObject.quote(text) + ")");
            else js("window.__yaadSpeech && window.__yaadSpeech(false,'viewer_stopped')");
        } else if (requestCode == RC_SAVE) {
            String cb = pendingSaveCb, payload = pendingSaveData;
            pendingSaveCb = null;
            pendingSaveData = null;
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                if (cb != null) resolve(cb, false, "cancelled");
                return;
            }
            try (OutputStream os = getContentResolver().openOutputStream(data.getData())) {
                os.write(payload.getBytes(StandardCharsets.UTF_8));
                if (cb != null) resolve(cb, true, "saved");
            } catch (Exception e) {
                if (cb != null) resolve(cb, false, "write_failed");
            }
        }
    }
}
