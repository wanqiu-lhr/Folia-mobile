package top.izuna.foliaandroid;

import android.annotation.SuppressLint;
import android.content.ContentValues;
import android.app.Activity;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.util.Base64;
import android.webkit.ConsoleMessage;
import android.webkit.ValueCallback;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import org.json.JSONObject;

public class MainActivity extends Activity {
    private static final String TAG = "FoliaMain";
    public static final String VERSION = "0.8.4-android.24";

    private WebView webView;
    private AppServer server;
    private boolean pendingStorageRequest = false;
    private boolean notifAskedOnPlay = false;
    private Object pendingToken = null;
    private long lastBackAt = 0L;
    private static MainActivity instance;
    private static final int REQ_FILE_CHOOSER = 1003;
    private ValueCallback<Uri[]> filePathCallback = null;

    // Shake to skip (pref "shake_skip", default off). Acceleration minus a slow gravity estimate is the
    // linear acceleration; a shake crosses SHAKE_TRIGGER_MPS2. Registered only while the activity is in
    // front and the pref is on, so an idle app keeps no sensor open.
    private static final float SHAKE_TRIGGER_MPS2 = 12f;
    private static final long SHAKE_COOLDOWN_MS = 1200L;
    private SensorManager shakeSensorManager = null;
    private Sensor shakeAccelerometer = null;
    private boolean shakeListening = false;
    private boolean shakeGravityReady = false;
    private long lastShakeAt = 0L;
    private final float[] shakeGravity = new float[3];
    private final SensorEventListener shakeListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            float x = event.values[0], y = event.values[1], z = event.values[2];
            if (!shakeGravityReady) {
                shakeGravity[0] = x; shakeGravity[1] = y; shakeGravity[2] = z;
                shakeGravityReady = true;
                return;
            }
            shakeGravity[0] = shakeGravity[0] * 0.82f + x * 0.18f;
            shakeGravity[1] = shakeGravity[1] * 0.82f + y * 0.18f;
            shakeGravity[2] = shakeGravity[2] * 0.82f + z * 0.18f;
            float dx = x - shakeGravity[0], dy = y - shakeGravity[1], dz = z - shakeGravity[2];
            float linear = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (linear < SHAKE_TRIGGER_MPS2) return;
            long now = System.currentTimeMillis();
            if (now - lastShakeAt < SHAKE_COOLDOWN_MS) return;
            lastShakeAt = now;
            evalJs("window.__foliaNative && window.__foliaNative.onMediaAction('next');");
            Toast.makeText(MainActivity.this, "已切到下一首", Toast.LENGTH_SHORT).show();
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    private boolean shakePrefOn() {
        try {
            return "1".equals(getSharedPreferences("folia_native", MODE_PRIVATE).getString("shake_skip", "0"));
        } catch (Exception e) {
            return false;
        }
    }

    private void applyShakeSetting() {
        boolean want = shakePrefOn();
        if (want && !shakeListening) {
            try {
                if (shakeSensorManager == null) shakeSensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
                if (shakeAccelerometer == null && shakeSensorManager != null) shakeAccelerometer = shakeSensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                if (shakeAccelerometer != null && shakeSensorManager != null) {
                    shakeGravityReady = false;
                    shakeListening = shakeSensorManager.registerListener(shakeListener, shakeAccelerometer, SensorManager.SENSOR_DELAY_GAME);
                }
            } catch (Throwable ignored) { shakeListening = false; }
        } else if (!want && shakeListening) {
            stopShakeListening();
        }
    }

    private void stopShakeListening() {
        if (!shakeListening) return;
        try { if (shakeSensorManager != null) shakeSensorManager.unregisterListener(shakeListener); } catch (Throwable ignored) {}
        shakeListening = false;
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        instance = this;

        Window window = getWindow();
        window.setStatusBarColor(Color.parseColor("#09090b"));
        window.setNavigationBarColor(Color.parseColor("#09090b"));
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        try {
            server = new AppServer(this);
            server.start();
        } catch (Exception e) {
            Log.e(TAG, "cannot start local server", e);
            Toast.makeText(this, "Folia 本地服务启动失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#09090b"));
        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#09090b"));
        root.addView(webView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        String ua = s.getUserAgentString();
        if (!ua.contains("FoliaAndroid")) s.setUserAgentString(ua + " FoliaAndroid/" + VERSION);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        WebView.setWebContentsDebuggingEnabled(true);

        webView.addJavascriptInterface(new NativeBridge(this), "FoliaAndroid");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String host = uri.getHost();
                if (host != null && (host.equals("127.0.0.1") || host.equals("localhost"))) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception ignored) {}
                return true;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                Log.w(TAG, "web error " + request.getUrl() + " : " + error.getDescription());
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage cm) {
                Log.d("FoliaWeb", cm.messageLevel() + " " + cm.message() + " @" + cm.sourceId() + ":" + cm.lineNumber());
                return true;
            }

            // <input type="file"> (import settings, lyrics, covers, video layer, ...) opens the system picker.
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) {
                    try { filePathCallback.onReceiveValue(null); } catch (Exception ignored) {}
                }
                filePathCallback = callback;
                try {
                    Intent intent = params.createIntent();
                    startActivityForResult(intent, REQ_FILE_CHOOSER);
                    return true;
                } catch (Exception e) {
                    try {
                        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        String[] accept = params.getAcceptTypes();
                        String type = "*/*";
                        if (accept != null) {
                            for (String a : accept) {
                                if (a != null && !a.trim().isEmpty()) { type = a.split(",")[0].trim(); break; }
                            }
                        }
                        intent.setType(type);
                        if (params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                        startActivityForResult(Intent.createChooser(intent, "选择文件"), REQ_FILE_CHOOSER);
                        return true;
                    } catch (Exception e2) {
                        filePathCallback = null;
                        Log.w(TAG, "file chooser failed", e2);
                        return false;
                    }
                }
            }
        });

        // Boot the bundled Node.js backends (KuGou / QQ / NetEase APIs on 127.0.0.1:3901-3903) in the background.
        NodeRuntime.startAsync(this);

        webView.loadUrl("http://127.0.0.1:" + server.getPort() + "/");

        // Full-screen: hide the status bar and the navigation bar; they only come back transiently on a swipe.
        enterImmersive();

        // Android 13+: playback notification (and its prev/play/next buttons) needs a runtime grant.
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1002);
        }
    }

    private void enterImmersive() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController c = window.getInsetsController();
            if (c != null) {
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            }
        } else {
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enterImmersive();
    }

    public static MainActivity getInstance() { return instance; }

    public WebView getWebView() { return webView; }

    public void evalJs(final String script) {
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(script, null);
        });
    }

    public void onStoragePermissionResult(final boolean granted) {
        pendingStorageRequest = false;
        pendingToken = null;
        evalJs("window.__foliaNative && window.__foliaNative.onPermission(" + granted + ");");
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The WebView is deliberately NOT paused/resumed with the activity: webView.onPause() pauses
        // timers and media work, which broke background playback and resuming from the capsule / notification.
        if (pendingStorageRequest) {
            final Object token = new Object();
            pendingToken = token;
            new Thread(() -> {
                boolean granted = false;
                for (int i = 0; i < 12; i++) {
                    if (pendingToken != token) return;
                    if (StorageUtil.hasStorageAccess(MainActivity.this)) { granted = true; break; }
                    try { Thread.sleep(200); } catch (InterruptedException ignored) {}
                }
                final boolean result = granted;
                runOnUiThread(() -> { if (pendingToken == token) onStoragePermissionResult(result); });
            }, "folia-perm-check").start();
        }
        applyShakeSetting();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Keep the WebView running so audio and the MediaSession bridge stay alive in the background.
        stopShakeListening();
    }

    @Override
    protected void onDestroy() {
        if (instance == this) instance = null;
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        if (server != null) server.stop();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE_CHOOSER) {
            Uri[] results = null;
            try {
                if (resultCode == Activity.RESULT_OK && data != null) {
                    if (data.getClipData() != null) {
                        int n = data.getClipData().getItemCount();
                        if (n > 0) {
                            results = new Uri[n];
                            for (int i = 0; i < n; i++) results[i] = data.getClipData().getItemAt(i).getUri();
                        }
                    } else if (data.getData() != null) {
                        results = new Uri[]{data.getData()};
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "file chooser result failed", e);
            }
            ValueCallback<Uri[]> cb = filePathCallback;
            filePathCallback = null;
            if (cb != null) cb.onReceiveValue(results);
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private static String mimeOfName(String name) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".m3u8")) return "audio/x-mpegurl";
        if (lower.endsWith(".zip")) return "application/zip";
        if (lower.endsWith(".lrc") || lower.endsWith(".txt")) return "text/plain";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        return "application/octet-stream";
    }

    @Override
    public void onBackPressed() {
        long now = System.currentTimeMillis();
        evalJs("(function(){try{window.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',code:'Escape',keyCode:27,which:27,bubbles:true}));}catch(e){}})();");
        if (now - lastBackAt < 1500) {
            super.onBackPressed();
        } else {
            lastBackAt = now;
            Toast.makeText(this, "再按一次退出", Toast.LENGTH_SHORT).show();
        }
    }

    // ------------------------------------------------------------------ JS bridge

    public class NativeBridge {
        private final MainActivity activity;

        NativeBridge(MainActivity activity) { this.activity = activity; }

        @JavascriptInterface
        public String getInfo() {
            JSONObject o = new JSONObject();
            try {
                o.put("version", VERSION);
                o.put("sdk", Build.VERSION.SDK_INT);
                o.put("model", Build.MANUFACTURER + " " + Build.MODEL);
                o.put("abi", Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "");
                try { o.put("pageSize", android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE)); } catch (Throwable ignored) {}
                o.put("storageAccess", StorageUtil.hasStorageAccess(activity));
                o.put("rootName", "内部存储");
            } catch (Exception ignored) {}
            return o.toString();
        }

        @JavascriptInterface
        public boolean hasStorageAccess() {
            return StorageUtil.hasStorageAccess(activity);
        }

        @JavascriptInterface
        public void requestStorageAccess() {
            runOnUiThread(() -> {
                if (StorageUtil.hasStorageAccess(activity)) {
                    activity.onStoragePermissionResult(true);
                } else {
                    pendingStorageRequest = true;
                    StorageUtil.requestStorageAccess(activity);
                }
            });
        }

        @JavascriptInterface
        public String getPref(String key) {
            try {
                return activity.getSharedPreferences("folia_native", android.content.Context.MODE_PRIVATE).getString(key, "");
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void setPref(String key, String value) {
            try {
                activity.getSharedPreferences("folia_native", android.content.Context.MODE_PRIVATE).edit().putString(key, value == null ? "" : value).apply();
                if ("shake_skip".equals(key)) {
                    activity.runOnUiThread(() -> activity.applyShakeSetting());
                }
                if ("status_overlay".equals(key)) {
                    // The clock/battery pill lives in shim.js; tell it to show or hide right away.
                    final String flag = "1".equals(value) ? "1" : "0";
                    activity.evalJs("window.dispatchEvent(new CustomEvent('folia-pref',{detail:{key:'status_overlay',value:'" + flag + "'}}));");
                }
            } catch (Exception ignored) {}
        }

        /** Battery charge in percent (0-100), or -1 when it cannot be read. Sticky broadcast, no receiver kept. */
        @JavascriptInterface
        public int getBattery() {
            try {
                Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (battery == null) return -1;
                int level = battery.getIntExtra("level", -1);
                int scale = battery.getIntExtra("scale", -1);
                if (level < 0 || scale <= 0) return -1;
                return Math.round(level * 100f / scale);
            } catch (Exception e) {
                return -1;
            }
        }

        @JavascriptInterface
        public void toast(String message) {
            runOnUiThread(() -> Toast.makeText(activity, message == null ? "" : message, Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public void openExternal(String url) {
            runOnUiThread(() -> {
                try { activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public void setPlaying(boolean playing) {
            runOnUiThread(() -> {
                Window w = activity.getWindow();
                if (playing) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        @JavascriptInterface
        public void updateMediaSession(String json) {
            try {
                JSONObject o = new JSONObject(json);
                if (Build.VERSION.SDK_INT >= 33 && !notifAskedOnPlay) {
                    notifAskedOnPlay = true;
                    if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        runOnUiThread(() -> {
                            try { requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1004); } catch (Exception ignored) {}
                        });
                    }
                }
                PlaybackService.update(activity, o.optString("title", ""), o.optString("artist", ""),
                        o.optString("album", ""), o.optBoolean("playing", false),
                        o.optString("artworkUrl", ""), o.optString("artworkData", ""),
                        (long) o.optDouble("durationMs", 0), (long) o.optDouble("positionMs", 0),
                        (float) o.optDouble("playbackRate", 1));
            } catch (Exception e) {
                Log.w(TAG, "bad media session json", e);
            }
        }

        /** Saves a blob/data URL download into the public Downloads/Folia folder (the web export buttons). */
        @JavascriptInterface
        public void saveDownload(final String name, final String dataUrl) {
            new Thread(() -> {
                try {
                    if (dataUrl == null) throw new IOException("empty data");
                    int comma = dataUrl.indexOf(',');
                    if (comma < 0) throw new IOException("bad data url");
                    String meta = dataUrl.substring(0, comma);
                    String payload = dataUrl.substring(comma + 1);
                    byte[] bytes = meta.contains(";base64")
                            ? Base64.decode(payload, Base64.DEFAULT)
                            : payload.getBytes(StandardCharsets.UTF_8);
                    String safeName = (name == null || name.trim().isEmpty()) ? ("folia-" + System.currentTimeMillis()) : name.trim();
                    safeName = safeName.replaceAll("[\\\\/:*?\"<>|]", "_");
                    final String savedAt;
                    if (Build.VERSION.SDK_INT >= 29) {
                        ContentValues cv = new ContentValues();
                        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, safeName);
                        cv.put(MediaStore.MediaColumns.MIME_TYPE, mimeOfName(safeName));
                        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Folia");
                        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                        if (uri == null) throw new IOException("MediaStore insert failed");
                        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                            if (os == null) throw new IOException("cannot open output");
                            os.write(bytes);
                        }
                        savedAt = "下载/Folia/" + safeName;
                    } else {
                        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Folia");
                        if (!dir.exists() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
                        File f = new File(dir, safeName);
                        try (FileOutputStream fos = new FileOutputStream(f)) { fos.write(bytes); }
                        savedAt = f.getAbsolutePath();
                    }
                    runOnUiThread(() -> Toast.makeText(activity, "已保存到 " + savedAt, Toast.LENGTH_LONG).show());
                } catch (Exception e) {
                    Log.w(TAG, "saveDownload failed", e);
                    runOnUiThread(() -> Toast.makeText(activity, "保存失败：" + e.getMessage(), Toast.LENGTH_LONG).show());
                }
            }, "folia-save").start();
        }

        @JavascriptInterface
        public String getMediaSessionState() {
            try { return PlaybackService.stateJson(activity).toString(); } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface
        public void testMediaSession() {
            try { PlaybackService.testPublish(activity); } catch (Exception e) { Log.w(TAG, "testMediaSession failed", e); }
        }

        @JavascriptInterface
        public void exitApp() {
            runOnUiThread(() -> {
                PlaybackService.stop(activity);
                activity.finish();
            });
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE
                || keyCode == KeyEvent.KEYCODE_MEDIA_NEXT || keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS
                || keyCode == KeyEvent.KEYCODE_HEADSETHOOK) {
            String action = keyCode == KeyEvent.KEYCODE_MEDIA_NEXT ? "next"
                    : keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS ? "prev" : "playpause";
            evalJs("window.__foliaNative && window.__foliaNative.onMediaAction('" + action + "');");
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
