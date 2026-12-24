package com.yaad.notes;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.view.View;
import android.util.Base64;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.app.AlarmManager;
import android.provider.Settings;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

public class MainActivity extends Activity {
    static final int RC_FILE = 11, RC_SPEECH = 12, RC_SAVE = 13, RC_NOTIF = 14;

    WebView web;
    FrameLayout root;
    private OnBackInvokedCallback backCallback;
    private ValueCallback<Uri[]> fileCallback;
    private String pendingSaveData, pendingSaveCb;
    private String pendingIncoming;

    SharedPreferences appPrefs() { return getSharedPreferences("yaad_app", MODE_PRIVATE); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (appPrefs().getBoolean("shield", true)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        Reminders.ensureChannel(this);

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#FFF8EC"));
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#FFF8EC"));
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30) {
            // Draw edge-to-edge (required on Android 15+) and keep the page clear of the status bar,
            // navigation bar, camera cut-out and keyboard.
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
                return WindowInsets.CONSUMED;
            });
        }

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

        // Android 13+ (and always when targeting Android 16): Back is delivered through this callback,
        // not onBackPressed(). Yaad decides: close the open sheet, clear search/filter, or leave.
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = this::handleBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        }

        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else {
            web.loadUrl("file:///android_asset/www/index.html");
            handleIntent(getIntent());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    /* ---------- things arriving from other apps / the widget ---------- */
    @SuppressWarnings("deprecation")
    private void handleIntent(Intent i) {
        if (i == null) return;
        try {
            JSONObject o = new JSONObject();
            String act = i.getStringExtra("yaad_action");
            if (act != null) {
                o.put("action", act);
                String arg = i.getStringExtra("yaad_arg");
                if (arg != null) o.put("arg", arg);
            } else if (Intent.ACTION_SEND.equals(i.getAction()) || Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
                o.put("action", "share");
                CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
                String sub = i.getStringExtra(Intent.EXTRA_SUBJECT);
                if (t != null) o.put("text", t.toString());
                if (sub != null) o.put("subject", sub);
                String type = i.getType();
                if (type != null && type.startsWith("image/")) {
                    ArrayList<Uri> uris = new ArrayList<>();
                    if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
                        ArrayList<Uri> list = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                        if (list != null) uris.addAll(list);
                    } else {
                        Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
                        if (u != null) uris.add(u);
                    }
                    JSONArray imgs = new JSONArray();
                    for (int k = 0; k < uris.size() && imgs.length() < 6; k++) {
                        String img = loadImage(uris.get(k));
                        if (img != null) imgs.put(img);
                    }
                    if (imgs.length() > 0) {
                        o.put("image", imgs.getString(0));
                        o.put("images", imgs);
                    }
                }
                // Which app the share came from (e.g. com.whatsapp), when Android tells us.
                Uri ref = getReferrer();
                if (ref != null && "android-app".equals(ref.getScheme()) && ref.getHost() != null
                        && !ref.getHost().equals(getPackageName())) {
                    o.put("from", ref.getHost());
                }
            } else {
                return;
            }
            pendingIncoming = o.toString();
            setIntent(new Intent(this, MainActivity.class));
            js("window.__yaadIncoming && window.__yaadIncoming()");
        } catch (Exception ignored) { }
    }

    String takeIncoming() {
        String s = pendingIncoming;
        pendingIncoming = null;
        return s;
    }

    /** Reads a shared picture, fixes its rotation and shrinks it to a sensible size. */
    private String loadImage(Uri u) {
        try {
            BitmapFactory.Options b = new BitmapFactory.Options();
            b.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(in, null, b); }
            int sample = 1;
            while (Math.max(b.outWidth, b.outHeight) / sample > 1600) sample *= 2;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap bmp;
            try (InputStream in = getContentResolver().openInputStream(u)) { bmp = BitmapFactory.decodeStream(in, null, o); }
            if (bmp == null) return null;
            int rot = 0;
            try (InputStream in = getContentResolver().openInputStream(u)) {
                int ori = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                rot = ori == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : ori == ExifInterface.ORIENTATION_ROTATE_180 ? 180 : ori == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
            } catch (Exception ignored) { }
            if (rot != 0) {
                Matrix m = new Matrix();
                m.postRotate(rot);
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 82, out);
            return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    void setSecure(boolean on) {
        appPrefs().edit().putBoolean("shield", on).apply();
        runOnUiThread(() -> {
            if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        });
    }

    /** Share text together with one or more pictures (as JPEG files served by ShareProvider). */
    void shareImages(String subject, String text, String imagesJson, String pkg) {
        runOnUiThread(() -> {
            try {
                JSONArray arr = new JSONArray(imagesJson);
                File dir = new File(getCacheDir(), "share");
                dir.mkdirs();
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) f.delete();
                ArrayList<Uri> uris = new ArrayList<>();
                long stamp = System.currentTimeMillis();
                for (int k = 0; k < arr.length(); k++) {
                    String d = arr.getString(k);
                    int comma = d.indexOf(',');
                    byte[] bytes = Base64.decode(comma >= 0 ? d.substring(comma + 1) : d, Base64.DEFAULT);
                    File f = new File(dir, "yaad_" + stamp + "_" + k + ".jpg");
                    try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(bytes); }
                    uris.add(Uri.parse("content://" + ShareProvider.AUTHORITY + "/" + f.getName()));
                }
                if (uris.isEmpty()) { share(subject, text, pkg); return; }
                Intent i;
                if (uris.size() == 1) {
                    i = new Intent(Intent.ACTION_SEND);
                    i.putExtra(Intent.EXTRA_STREAM, uris.get(0));
                } else {
                    i = new Intent(Intent.ACTION_SEND_MULTIPLE);
                    i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                }
                i.setType("image/jpeg");
                i.putExtra(Intent.EXTRA_TEXT, text);
                if (subject != null && !subject.isEmpty()) i.putExtra(Intent.EXTRA_SUBJECT, subject);
                ClipData clip = ClipData.newRawUri("", uris.get(0));
                for (int k = 1; k < uris.size(); k++) clip.addItem(new ClipData.Item(uris.get(k)));
                i.setClipData(clip);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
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
                Intent chooser = Intent.createChooser(i, "Share note");
                chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(chooser);
            } catch (Exception e) {
                share(subject, text, pkg);
            }
        });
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
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        handleBack(); // Android 9-12
    }

    private void handleBack() {
        web.evaluateJavascript("window.__yaadBack ? String(window.__yaadBack()) : 'false'", v -> {
            if (!"\"true\"".equals(v)) moveTaskToBack(true);
        });
    }

    @Override
    protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        }
        super.onDestroy();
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

    void startSpeech(String lang) {
        runOnUiThread(() -> {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            if (lang != null && !lang.isEmpty()) {
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang);
            }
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

    boolean exactAlarmsAllowed() {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = getSystemService(AlarmManager.class);
        return am != null && am.canScheduleExactAlarms();
    }

    void requestExactAlarms() {
        if (Build.VERSION.SDK_INT < 31) return;
        runOnUiThread(() -> {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) { }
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
                web.setBackgroundColor(c);
                root.setBackgroundColor(c);
                if (Build.VERSION.SDK_INT < 35) {
                    w.setStatusBarColor(c);
                    w.setNavigationBarColor(c);
                }
                if (Build.VERSION.SDK_INT >= 30) {
                    WindowInsetsController ic = w.getInsetsController();
                    if (ic != null) {
                        int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                        ic.setSystemBarsAppearance(darkIcons ? mask : 0, mask);
                    }
                } else {
                    View d = w.getDecorView();
                    int flags = d.getSystemUiVisibility();
                    if (darkIcons) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    else flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
                    d.setSystemUiVisibility(flags);
                }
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
