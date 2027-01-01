package top.izuna.foliaandroid;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import org.json.JSONObject;
import android.util.Base64;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Foreground playback service + a real platform MediaSession.
 *
 * System "dynamic island" style surfaces (Honor 灵动胶囊, vivo 原子岛, OPPO 流体云, Xiaomi 超级岛, ...)
 * are driven by the platform MediaSession and the MediaStyle notification built from it: title, artist,
 * album art, play/pause state and the transport actions. This service keeps that session up to date with
 * whatever Folia's web page publishes through navigator.mediaSession (bridged by shim.js).
 */
public class PlaybackService extends Service {
    private static final String TAG = "FoliaPlayback";
    private static final String CHANNEL_ID = "folia_playback_v2";
    private static final int NOTIF_ID = 101;
    /** Artwork is capped so the bitmap stays well under the MediaSession binder transaction limit. */
    private static final int ART_MAX_PX = 360;

    public static final String ACTION_SHOW = "top.izuna.foliaandroid.action.SHOW";
    public static final String ACTION_PREV = "top.izuna.foliaandroid.action.PREV";
    public static final String ACTION_TOGGLE = "top.izuna.foliaandroid.action.TOGGLE";
    public static final String ACTION_NEXT = "top.izuna.foliaandroid.action.NEXT";
    /** Notification / capsule action: switch the desktop-lyrics overlay on or off. */
    public static final String ACTION_TOGGLE_LYRICS = "top.izuna.foliaandroid.action.TOGGLE_LYRICS";
    private static final String PREFS_NAME = "folia_native";

    private static boolean sRunning = false;
    private static boolean sPlaying = false;
    private static String sTitle = "Folia";
    private static String sArtist = "";
    private static String sAlbum = "";
    private static long sDurationMs = 0L;
    private static long sPositionMs = 0L;
    private static float sRate = 1f;
    private static Bitmap sArtwork = null;
    private static String sArtKey = null;
    private static MediaSession sSession = null;
    private static Bitmap sPlaceholderArt = null;
    private static Context sAppContext = null;

    // Diagnostics surfaced to the in-app "诊断" panel (/__diag/logs and getMediaSessionState()).
    private static String sDiagLastUpdate = "";
    private static String sDiagArtUrl = "";
    private static String sDiagArtDataLen = "";
    private static String sDiagArtStatus = "";
    private static String sDiagNotify = "";
    private static String sDiagError = "";
    private static final java.util.ArrayDeque<String> sUpdateLog = new java.util.ArrayDeque<>();
    private static Object sFocusRequest = null;
    private static boolean sHasFocus = false;
    private static String sDiagFocus = "none";
    /** Pauses playback when audio is routed away from headphones / a Bluetooth sink (ACTION_AUDIO_BECOMING_NOISY). */
    private BroadcastReceiver noisyReceiver = null;

    // Desktop lyrics overlay (Folia Android). The service owns the floating window; the web page
    // feeds the current/next lines through the bridge (updateLyrics) and the settings page (or the
    // notification action) switches the pref "lyrics_overlay" on and off.
    private static PlaybackService sInstance = null;
    private static volatile String sLyricTitle = "";
    private static volatile String sLyricCurrent = "";
    private static volatile String sLyricNext = "";
    private LyricsOverlayWindow lyricsWindow = null;

    private static void logUpdate(String line) {
        try {
            sUpdateLog.addLast(new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date()) + " " + line);
            while (sUpdateLog.size() > 14) sUpdateLog.removeFirst();
        } catch (Exception ignored) {}
    }

    private static final AudioAttributes sMediaAttrs = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build();

    /** Standard music apps hold audio focus while playing; some OEM capsules / media centres look for it. */
    private static synchronized void syncAudioFocus(Context ctx, boolean want) {
        if (ctx == null) return;
        try {
            AudioManager am = (AudioManager) ctx.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            if (want && !sHasFocus) {
                int r;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    AudioFocusRequest req = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(sMediaAttrs)
                            .setAcceptsDelayedFocusGain(false)
                            .setWillPauseWhenDucked(true)
                            .setOnAudioFocusChangeListener(focusChange -> {})
                            .build();
                    sFocusRequest = req;
                    r = am.requestAudioFocus(req);
                } else {
                    r = am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
                }
                sHasFocus = (r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
                sDiagFocus = "request -> " + r;
            } else if (!want && sHasFocus) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && sFocusRequest instanceof AudioFocusRequest) {
                    am.abandonAudioFocusRequest((AudioFocusRequest) sFocusRequest);
                } else {
                    am.abandonAudioFocus(null);
                }
                sHasFocus = false;
                sDiagFocus = "abandoned";
            }
        } catch (Exception e) {
            sDiagFocus = "error: " + e;
        }
    }

    public static synchronized void update(Context context, String title, String artist, String album, boolean playing) {
        update(context, title, artist, album, playing, null, null, 0L, 0L, 1f);
    }

    /**
     * Called from the WebView bridge (background thread) whenever navigator.mediaSession metadata, position
     * or playback state changed. artworkData is a data: URL (blob artwork converted by the shim); artworkUrl
     * is an http(s) URL downloaded here (no browser CORS involved).
     */
    public static synchronized void update(final Context context, String title, String artist, String album, boolean playing,
                                           String artworkUrl, String artworkData, long durationMs, long positionMs, float rate) {
        final Context app = context.getApplicationContext();
        sAppContext = app;
        if (title != null) sTitle = title.isEmpty() ? "Folia" : title;
        if (artist != null) sArtist = artist;
        if (album != null) sAlbum = album;
        sPlaying = playing && sTitle != null && !sTitle.isEmpty();
        sDurationMs = Math.max(0L, durationMs);
        sPositionMs = Math.max(0L, positionMs);
        sRate = rate > 0f ? rate : 1f;

        String data = artworkData == null ? "" : artworkData.trim();
        String url = artworkUrl == null ? "" : artworkUrl.trim();
        sDiagLastUpdate = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date())
                + " title=" + sTitle + " artist=" + sArtist + " album=" + sAlbum + " playing=" + sPlaying
                + " dur=" + sDurationMs + " pos=" + sPositionMs;
        sDiagArtUrl = url.length() > 120 ? url.substring(0, 120) + "..." : url;
        sDiagArtDataLen = data.isEmpty() ? "" : String.valueOf(data.length());
        logUpdate("update title=" + sTitle + " artist=" + sArtist + " playing=" + sPlaying
                + " art=" + (data.isEmpty() ? (url.isEmpty() ? "none" : "url") : ("data:" + data.length()))
                + " dur=" + sDurationMs + " pos=" + sPositionMs);
        if (sPlaying) syncAudioFocus(app, true);
        else if (sRunning) syncAudioFocus(app, false);
        if (!data.isEmpty()) {
            String key = "data:" + data.hashCode() + ":" + data.length();
            if (!key.equals(sArtKey)) {
                sArtKey = key;
                sArtwork = decodeDataUrl(data);
                sDiagArtStatus = sArtwork == null ? "data-url decode failed" : ("data-url ok " + sArtwork.getWidth() + "x" + sArtwork.getHeight());
                if (sArtwork == null) sArtwork = placeholderArtwork();
            }
        } else if (url.startsWith("http://") || url.startsWith("https://")) {
            if (!url.equals(sArtKey)) {
                sArtKey = url;
                sArtwork = placeholderArtwork();
                sDiagArtStatus = "downloading...";
                final String fetchUrl = url;
                final String expectedKey = url;
                Thread t = new Thread(() -> {
                    Bitmap bmp = null;
                    String status;
                    try {
                        byte[] bytes = downloadBytes(fetchUrl, 4 * 1024 * 1024);
                        bmp = decodeBitmap(bytes, ART_MAX_PX);
                        status = bmp == null ? ("not an image? " + bytes.length + " bytes") : ("ok " + bytes.length + " bytes -> " + bmp.getWidth() + "x" + bmp.getHeight());
                    } catch (Exception e) {
                        status = "error: " + e;
                        Log.w(TAG, "artwork download failed: " + e);
                    }
                    synchronized (PlaybackService.class) {
                        if (!expectedKey.equals(sArtKey)) return; // a newer track won meanwhile
                        sDiagArtStatus = status;
                        if (bmp != null) sArtwork = bmp;
                        else if (sArtwork == null) sArtwork = placeholderArtwork();
                        if (sRunning) {
                            applySession();
                            if (sAppContext != null) notifyNow(sAppContext);
                        }
                    }
                }, "folia-artwork");
                t.setDaemon(true);
                t.start();
            }
        } else {
            // No artwork for this track: drop the previous cover instead of showing a wrong one, and use a
            // neutral placeholder so the session always carries an image (some capsules expect one).
            sArtKey = null;
            sArtwork = (sTitle != null && !sTitle.isEmpty()) ? placeholderArtwork() : null;
        }

        if (sRunning) {
            applySession();
            notifyNow(app);
        } else {
            // First play (or the service was stopped): bring the foreground service up.
            Intent i = new Intent(app, PlaybackService.class);
            i.setAction(ACTION_SHOW);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(i);
                else app.startService(i);
            } catch (Exception e) {
                Log.w(TAG, "cannot start playback service", e);
            }
        }
    }

    public static void stop(Context context) {
        sPlaying = false;
        try { context.stopService(new Intent(context, PlaybackService.class)); } catch (Exception ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sRunning = true;
        sAppContext = getApplicationContext();
        ensureChannel(this);
        registerNoisyReceiver();
        try {
            MediaSession session = new MediaSession(this, "Folia");
            session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            session.setSessionActivity(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            session.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() { sendToPage("play"); }
                @Override public void onPause() { sendToPage("pause"); }
                @Override public void onSkipToNext() { sendToPage("next"); }
                @Override public void onSkipToPrevious() { sendToPage("prev"); }
                @Override public void onStop() { sendToPage("pause"); }
                @Override public void onCustomAction(String action, Bundle extras) {
                    // Desktop lyrics toggle exposed as a session custom action (capsules / media surfaces that list them).
                    if (ACTION_TOGGLE_LYRICS.equals(action)) toggleLyricsOverlayFromControl(PlaybackService.this);
                }
            });
            try {
                session.setPlaybackToLocal(new android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build());
            } catch (Exception ignored) {}
            sSession = session;
            session.setActive(true);
            applySession();
        } catch (Exception e) {
            sDiagError = "media session create failed: " + e;
            Log.w(TAG, "media session create failed", e);
        }
        sInstance = this;
        syncLyricsOverlay();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_PREV.equals(action) || ACTION_TOGGLE.equals(action) || ACTION_NEXT.equals(action)) {
            String js = ACTION_NEXT.equals(action) ? "next"
                    : ACTION_PREV.equals(action) ? "prev" : "playpause";
            if (ACTION_TOGGLE.equals(action)) {
                // Reflect the press in the session immediately; the page confirms with its own state.
                sPlaying = !sPlaying;
                applySession();
            }
            sendToPage(js);
        }
        if (ACTION_TOGGLE_LYRICS.equals(action)) {
            toggleLyricsOverlayFromControl(this);
        }
        try {
            startForeground(NOTIF_ID, buildNotification(this));
            syncLyricsOverlay();
            renderLyricsText();
        } catch (Exception e) {
            Log.w(TAG, "startForeground failed", e);
        }
        return START_STICKY;
    }

    /** Unplugging wired headphones or losing a Bluetooth audio link sends a sticky broadcast here; pause so
     *  the music does not suddenly play out of the phone speaker. The switch is the pref "auto_pause_unplug"
     *  (default on), written by the settings page through FoliaAndroid.setPref. */
    private void registerNoisyReceiver() {
        try {
            if (noisyReceiver != null) return;
            noisyReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    try {
                        if (intent == null || !AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) return;
                        Context app = context.getApplicationContext();
                        boolean enabled = !"0".equals(app.getSharedPreferences("folia_native", Context.MODE_PRIVATE).getString("auto_pause_unplug", "1"));
                        if (!enabled || !sPlaying) return;
                        sPlaying = false;
                        applySession();
                        sendToPage("pause");
                        logUpdate("noisy: unplugged, paused");
                    } catch (Throwable ignored) {}
                }
            };
            IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(noisyReceiver, filter);
        } catch (Throwable e) {
            Log.w(TAG, "noisy receiver register failed", e);
            noisyReceiver = null;
        }
    }

    @Override
    public void onDestroy() {
        sRunning = false;
        if (sInstance == this) sInstance = null;
        if (lyricsWindow != null) {
            try { lyricsWindow.hide(); } catch (Throwable ignored) {}
            lyricsWindow = null;
        }
        syncAudioFocus(this, false);
        try {
            if (noisyReceiver != null) unregisterReceiver(noisyReceiver);
        } catch (Throwable ignored) {}
        noisyReceiver = null;
        try {
            if (sSession != null) {
                sSession.setActive(false);
                sSession.release();
            }
        } catch (Exception ignored) {}
        sSession = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    // ------------------------------------------------------------------ desktop lyrics overlay

    private static void runOnMain(Runnable action) {
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(action);
        } catch (Throwable ignored) {}
    }

    /** Whether the "desktop lyrics" pref is switched on. */
    public static boolean isLyricsOverlayPrefOn(Context ctx) {
        try {
            return "1".equals(ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString("lyrics_overlay", "0"));
        } catch (Throwable e) {
            return false;
        }
    }

    /** Whether the app may draw over other apps (the overlay permission). */
    public static boolean canDrawOverlay(Context ctx) {
        try {
            return Build.VERSION.SDK_INT < 23 || android.provider.Settings.canDrawOverlays(ctx);
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * Turns the desktop lyrics on or off. On also starts this foreground service (it owns the
     * overlay window and its notification), so the overlay survives while the screen is elsewhere.
     * Announces the new state to the page (`folia-pref` event) and refreshes the notification's
     * lyrics action. Returns whether the requested state took effect.
     */
    public static boolean setLyricsOverlayEnabled(Context context, boolean enable) {
        Context app = context.getApplicationContext();
        if (enable && !canDrawOverlay(app)) return false;
        try {
            app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putString("lyrics_overlay", enable ? "1" : "0").apply();
        } catch (Throwable ignored) {}
        if (enable) {
            try {
                Intent i = new Intent(app, PlaybackService.class);
                i.setAction(ACTION_SHOW);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(i);
                else app.startService(i);
            } catch (Throwable e) {
                Log.w(TAG, "lyrics overlay service start failed", e);
            }
        }
        runOnMain(() -> {
            PlaybackService inst = sInstance;
            if (inst != null) {
                inst.syncLyricsOverlay();
                inst.renderLyricsText();
                // Refresh the session (custom action label) and the notification action label.
                applySession();
                try { notifyNow(inst); } catch (Throwable ignored) {}
            }
        });
        MainActivity act = MainActivity.getInstance();
        if (act != null) {
            act.evalJs("window.dispatchEvent(new CustomEvent('folia-pref',{detail:{key:'lyrics_overlay',value:'"
                    + (enable ? "1" : "0") + "'}}));");
        }
        return true;
    }

    /**
     * Toggles the desktop-lyrics overlay from a system control: the notification's lyrics action or the
     * MediaSession custom action (used by capsules / media surfaces that list custom actions). Without
     * the overlay permission it only says where to grant it; the page is told through `folia-pref`.
     */
    private static void toggleLyricsOverlayFromControl(Context ctx) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        boolean enable = !isLyricsOverlayPrefOn(app);
        if (enable && !canDrawOverlay(app)) {
            runOnMain(() -> android.widget.Toast.makeText(app,
                    "请先允许「显示在其他应用上层」：在播放器的「歌词」页签或 设置→播放控制→桌面歌词 开启桌面歌词",
                    android.widget.Toast.LENGTH_LONG).show());
            return;
        }
        if (!setLyricsOverlayEnabled(app, enable)) {
            runOnMain(() -> android.widget.Toast.makeText(app, "无法切换桌面歌词", android.widget.Toast.LENGTH_SHORT).show());
        }
    }

    /** Called from the page bridge with {"title","artist","current","next"} whenever the lyric line changes. */
    public static void updateLyricsOverlay(String json) {
        String previousCurrent = sLyricCurrent;
        try {
            JSONObject o = new JSONObject(json == null ? "{}" : json);
            sLyricTitle = o.optString("title", "");
            sLyricCurrent = o.optString("current", "");
            sLyricNext = o.optString("next", "");
        } catch (Throwable ignored) {
            return;
        }
        final PlaybackService inst = sInstance;
        if (inst != null) runOnMain(() -> { if (sInstance != null) sInstance.renderLyricsText(); });
        // "capsule_lyrics": the notification / capsule subtitle follows the current lyric line.
        String now = sLyricCurrent == null ? "" : sLyricCurrent;
        if (!now.equals(previousCurrent == null ? "" : previousCurrent)
                && nativePrefOn(sAppContext, "capsule_lyrics")) {
            refreshCapsuleLyrics();
        }
    }

    /** Whether pref `key` is "1" in the app's native preferences. */
    private static boolean nativePrefOn(Context ctx, String key) {
        try {
            return ctx != null && "1".equals(ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(key, "0"));
        } catch (Throwable e) {
            return false;
        }
    }

    public static boolean isPlayingNow() {
        return sPlaying;
    }

    /**
     * Second line of the media session / notification: with the "capsule_lyrics" pref on it is the
     * current lyric line, otherwise the artist (album when there is none). Used for both the capsule
     * (TITLE/ARTIST + display pair) and the notification text.
     */
    private static String secondaryLine() {
        String lyric = sLyricCurrent == null ? "" : sLyricCurrent.trim();
        if (!lyric.isEmpty() && nativePrefOn(sAppContext, "capsule_lyrics")) return lyric;
        if (sArtist != null && !sArtist.isEmpty()) return sArtist;
        return sAlbum == null ? "" : sAlbum;
    }

    /** Rebuilds the media session + notification after the "capsule_lyrics" switch or the lyric line changed. */
    public static void refreshCapsuleLyrics() {
        if (!sRunning) return;
        applySession();
        if (sAppContext != null) notifyNow(sAppContext);
    }

    /** A tap (not a drag) on the desktop-lyrics window toggles play/pause, like the notification button. */
    public static void onLyricsOverlayTap() {
        if (!sRunning) return;
        try {
            sPlaying = !sPlaying;
            applySession();
            logUpdate("overlay tap: playpause");
        } catch (Throwable ignored) {}
        sendToPage("playpause");
    }

    /** Moves the desktop-lyrics window back to its default spot (Settings -> reset position). */
    public static void resetLyricsOverlayPosition() {
        final PlaybackService inst = sInstance;
        if (inst != null) runOnMain(() -> { if (sInstance != null && sInstance.lyricsWindow != null) sInstance.lyricsWindow.resetPosition(); });
    }

    /** Re-reads the style pref and restyles the overlay at once (after the settings page changed it). */
    public static void refreshLyricsOverlayStyle() {
        final PlaybackService inst = sInstance;
        if (inst != null) runOnMain(() -> { if (sInstance != null && sInstance.lyricsWindow != null) sInstance.lyricsWindow.applyStyle(); });
    }

    /** Shows or hides the overlay window to match the pref and the overlay permission. */
    private void syncLyricsOverlay() {
        boolean want = isLyricsOverlayPrefOn(this) && canDrawOverlay(this);
        if (want) {
            if (lyricsWindow == null) lyricsWindow = new LyricsOverlayWindow(this, PlaybackService::onLyricsOverlayTap);
            try {
                lyricsWindow.show();
                lyricsWindow.setLines(sLyricTitle, sLyricCurrent, sLyricNext);
            } catch (Throwable e) {
                Log.w(TAG, "lyrics overlay show failed", e);
            }
        } else if (lyricsWindow != null) {
            try { lyricsWindow.hide(); } catch (Throwable ignored) {}
            lyricsWindow = null;
        }
    }

    private void renderLyricsText() {
        if (lyricsWindow == null) return;
        lyricsWindow.setLines(sLyricTitle, sLyricCurrent, sLyricNext);
    }

    // ------------------------------------------------------------------ session

    private static void sendToPage(String kind) {
        MainActivity act = MainActivity.getInstance();
        if (act != null) {
            act.evalJs("window.__foliaNative && window.__foliaNative.onMediaAction('" + kind + "');");
        }
    }

    private static void applySession() {
        MediaSession s = sSession;
        if (s == null) return;
        try {
            String secondary = secondaryLine();
            MediaMetadata.Builder mb = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, sTitle)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, secondary)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, sAlbum)
                    // Some OEM capsules read the display pair rather than TITLE/ARTIST.
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, sTitle)
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, secondary);
            if (sDurationMs > 0) mb.putLong(MediaMetadata.METADATA_KEY_DURATION, sDurationMs);
            if (sArtwork != null) {
                mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, sArtwork);
                mb.putBitmap(MediaMetadata.METADATA_KEY_ART, sArtwork);
            }
            s.setMetadata(mb.build());

            long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                    | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_STOP;
            long pos = sDurationMs > 0 ? Math.min(sPositionMs, sDurationMs) : sPositionMs;
            PlaybackState.Builder pb = new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(sPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, pos, sRate);
            try {
                // Desktop lyrics as a session custom action: capsules / media surfaces that list the
                // session's custom actions get a toggle next to the transport buttons (the notification
                // carries the same action as its 4th button).
                boolean lyricsOn = isLyricsOverlayPrefOn(sAppContext);
                pb.addCustomAction(new PlaybackState.CustomAction.Builder(
                        ACTION_TOGGLE_LYRICS, lyricsOn ? "关闭桌面歌词" : "桌面歌词", R.drawable.ic_lyrics).build());
            } catch (Exception ignored) {}
            s.setPlaybackState(pb.build());
        } catch (Exception e) {
            Log.w(TAG, "applySession failed", e);
        }
    }

    private static void notifyNow(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIF_ID, buildNotification(ctx));
                sDiagNotify = "ok " + new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date());
            }
        } catch (Exception e) {
            sDiagNotify = "error: " + e;
            Log.w(TAG, "notify failed", e);
        }
    }

    // ------------------------------------------------------------------ notification

    private static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                try { nm.deleteNotificationChannel("folia_playback"); } catch (Exception ignored) {}
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    // DEFAULT importance (with sound/vibration off) rather than LOW: some OEM capsules / media
                    // centres ignore low-importance channels, while a default one behaves like a normal media notification.
                    NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "播放控制", NotificationManager.IMPORTANCE_DEFAULT);
                    ch.setShowBadge(false);
                    ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
                    ch.setSound(null, null);
                    ch.enableVibration(false);
                    ch.setBypassDnd(false);
                    nm.createNotificationChannel(ch);
                }
            }
        }
    }

    private static Notification buildNotification(Context ctx) {
        PendingIntent content = PendingIntent.getActivity(ctx, 0, new Intent(ctx, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        PendingIntent prev = actionIntent(ctx, 1, ACTION_PREV);
        PendingIntent toggle = actionIntent(ctx, 2, ACTION_TOGGLE);
        PendingIntent next = actionIntent(ctx, 3, ACTION_NEXT);
        PendingIntent lyrics = actionIntent(ctx, 4, ACTION_TOGGLE_LYRICS);
        boolean lyricsOn = isLyricsOverlayPrefOn(ctx);

        String subtitle = secondaryLine();

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) b = new Notification.Builder(ctx, CHANNEL_ID);
        else b = new Notification.Builder(ctx);

        b.setSmallIcon(R.drawable.ic_stat_folia)
                .setContentTitle(sTitle)
                .setContentText(subtitle)
                .setContentIntent(content)
                .setOngoing(sPlaying)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous, "上一首", prev).build())
                .addAction(new Notification.Action.Builder(sPlaying ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        sPlaying ? "暂停" : "播放", toggle).build())
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next, "下一首", next).build())
                .addAction(new Notification.Action.Builder(R.drawable.ic_lyrics,
                        lyricsOn ? "关闭桌面歌词" : "桌面歌词", lyrics).build());
        if (sArtwork != null) b.setLargeIcon(sArtwork);
        if (Build.VERSION.SDK_INT >= 31) {
            try { b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE); } catch (Exception ignored) {}
        }

        Notification.MediaStyle style = new Notification.MediaStyle();
        style.setShowActionsInCompactView(0, 1, 2);
        if (sSession != null) {
            try { style.setMediaSession(sSession.getSessionToken()); } catch (Exception ignored) {}
        }
        b.setStyle(style);
        return b.build();
    }

    private static PendingIntent actionIntent(Context ctx, int requestCode, String action) {
        Intent i = new Intent(ctx, PlaybackService.class);
        i.setAction(action);
        return PendingIntent.getService(ctx, requestCode, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    // ------------------------------------------------------------------ artwork

    private static Bitmap decodeDataUrl(String dataUrl) {
        try {
            int comma = dataUrl.indexOf(',');
            if (comma < 0) return null;
            String meta = dataUrl.substring(0, comma);
            String payload = dataUrl.substring(comma + 1);
            byte[] bytes = meta.contains(";base64")
                    ? Base64.decode(payload, Base64.DEFAULT)
                    : payload.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return decodeBitmap(bytes, ART_MAX_PX);
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap decodeBitmap(byte[] bytes, int maxDim) {
        if (bytes == null || bytes.length == 0) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
            int sample = 1;
            while (maxSide / (sample * 2) >= maxDim) sample *= 2;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
            if (bmp == null) return null;
            int w = bmp.getWidth(), h = bmp.getHeight(), side = Math.max(w, h);
            if (side > maxDim) {
                float sc = (float) maxDim / side;
                int nw = Math.max(1, Math.round(w * sc));
                int nh = Math.max(1, Math.round(h * sc));
                Bitmap scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true);
                if (scaled != bmp) bmp.recycle();
                bmp = scaled;
            }
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }

    /** Neutral dark cover used when a track has no artwork (or while its cover is still downloading). */
    private static Bitmap placeholderArtwork() {
        if (sPlaceholderArt != null) return sPlaceholderArt;
        try {
            Bitmap bmp = Bitmap.createBitmap(ART_MAX_PX, ART_MAX_PX, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new LinearGradient(0, 0, ART_MAX_PX, ART_MAX_PX,
                    new int[]{Color.parseColor("#1f2937"), Color.parseColor("#312e81"), Color.parseColor("#1e1b4b")},
                    null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, ART_MAX_PX, ART_MAX_PX, p);
            p.setShader(null);
            p.setColor(Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);
            p.setFakeBoldText(true);
            p.setTextSize(150f);
            c.drawText("\u266a", ART_MAX_PX / 2f, ART_MAX_PX / 2f + 52f, p);
            p.setFakeBoldText(false);
            p.setTextSize(30f);
            c.drawText("Folia", ART_MAX_PX / 2f, ART_MAX_PX - 40f, p);
            sPlaceholderArt = bmp;
        } catch (Exception e) {
            sPlaceholderArt = null;
        }
        return sPlaceholderArt;
    }

    /** Plays a self-contained test card for ~20s so the system capsule / island can be verified without the page. */
    public static synchronized void testPublish(final Context context) {
        final Context app = context.getApplicationContext();
        sTitle = "Folia 灵动岛测试";
        sArtist = "Folia-mobile";
        sAlbum = "MediaSession test";
        sDurationMs = 20000L;
        sPositionMs = 0L;
        sRate = 1f;
        sPlaying = true;
        try {
            Bitmap bmp = Bitmap.createBitmap(ART_MAX_PX, ART_MAX_PX, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new LinearGradient(0, 0, ART_MAX_PX, ART_MAX_PX,
                    new int[]{Color.parseColor("#22d3ee"), Color.parseColor("#6366f1"), Color.parseColor("#ec4899")},
                    null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, ART_MAX_PX, ART_MAX_PX, p);
            p.setShader(null);
            p.setColor(Color.WHITE);
            p.setTextSize(84f);
            p.setTextAlign(Paint.Align.CENTER);
            p.setFakeBoldText(true);
            c.drawText("Folia", ART_MAX_PX / 2f, ART_MAX_PX / 2f + 28f, p);
            p.setTextSize(26f);
            p.setFakeBoldText(false);
            c.drawText("TEST", ART_MAX_PX / 2f, ART_MAX_PX / 2f + 70f, p);
            sArtwork = bmp;
            sArtKey = "test:" + System.currentTimeMillis();
            sDiagArtStatus = "test bitmap " + bmp.getWidth() + "x" + bmp.getHeight();
        } catch (Exception e) {
            sDiagError = "test bitmap failed: " + e;
        }
        sDiagLastUpdate = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date())
                + " TEST title=" + sTitle + " playing=true";
        sDiagArtUrl = "";
        sDiagArtDataLen = "";
        logUpdate("TEST title=" + sTitle + " playing=true");
        syncAudioFocus(app, true);
        if (sRunning) {
            applySession();
            notifyNow(app);
        } else {
            Intent i = new Intent(app, PlaybackService.class);
            i.setAction(ACTION_SHOW);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(i);
                else app.startService(i);
            } catch (Exception e) {
                sDiagError = "startForegroundService failed: " + e;
                Log.w(TAG, "testPublish start failed", e);
            }
        }
    }

    /** Snapshot of everything that matters for the capsule / island, for the diagnostics screen. */
    public static synchronized JSONObject stateJson(Context ctx) {
        JSONObject o = new JSONObject();
        try {
            o.put("serviceRunning", sRunning);
            o.put("playing", sPlaying);
            o.put("title", sTitle);
            o.put("artist", sArtist);
            o.put("album", sAlbum);
            o.put("artworkPresent", sArtwork != null);
            o.put("artKey", sArtKey == null ? "" : (sArtKey.length() > 80 ? sArtKey.substring(0, 80) + "..." : sArtKey));
            o.put("lastUpdate", sDiagLastUpdate);
            o.put("artUrl", sDiagArtUrl);
            o.put("artDataLen", sDiagArtDataLen);
            o.put("artStatus", sDiagArtStatus);
            o.put("lastNotify", sDiagNotify);
            o.put("lastError", sDiagError);
            o.put("recentUpdates", new org.json.JSONArray(sUpdateLog));
            MediaSession s = sSession;
            o.put("audioFocusHeld", sHasFocus);
            o.put("audioFocus", sDiagFocus);
            o.put("sessionExists", s != null);
            boolean active = false;
            try { active = s != null && s.isActive(); } catch (Exception ignored) {}
            o.put("sessionActive", active);
            long pbState = -1;
            try { if (s != null && s.getController() != null && s.getController().getPlaybackState() != null) pbState = s.getController().getPlaybackState().getState(); } catch (Exception ignored) {}
            o.put("playbackState", pbState);
            boolean hasTitle = false;
            boolean hasArt = false;
            try {
                if (s != null && s.getController() != null && s.getController().getMetadata() != null) {
                    android.media.MediaMetadata md = s.getController().getMetadata();
                    hasTitle = md.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) != null;
                    hasArt = md.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART) != null
                            || md.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART) != null;
                }
            } catch (Exception ignored) {}
            o.put("sessionHasTitle", hasTitle);
            o.put("sessionHasArt", hasArt);
            if (ctx != null) {
                try {
                    NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                    o.put("notificationsEnabled", nm != null && nm.areNotificationsEnabled());
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
                        NotificationChannel ch = nm.getNotificationChannel(CHANNEL_ID);
                        o.put("channelImportance", ch == null ? -1 : ch.getImportance());
                        o.put("channelBlocked", ch == null ? true : (ch.getImportance() == NotificationManager.IMPORTANCE_NONE));
                    }
                } catch (Exception ignored) {}
                try {
                    if (Build.VERSION.SDK_INT >= 33) {
                        o.put("postNotificationsGranted", ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == android.content.pm.PackageManager.PERMISSION_GRANTED);
                    } else {
                        o.put("postNotificationsGranted", true);
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception e) {
            try { o.put("error", String.valueOf(e)); } catch (Exception ignored) {}
        }
        return o;
    }

    private static byte[] downloadBytes(String urlStr, int maxBytes) throws Exception {
        String current = urlStr;
        for (int redirects = 0; redirects < 5; redirects++) {
            HttpURLConnection c = (HttpURLConnection) new URL(current).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");
            c.setRequestProperty("Accept", "image/*,*/*;q=0.8");
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isEmpty()) throw new java.io.IOException("redirect without location");
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            if (code < 200 || code >= 300) {
                c.disconnect();
                throw new java.io.IOException("HTTP " + code);
            }
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[16384];
                int n;
                int total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > maxBytes) break;
                    bos.write(buf, 0, n);
                }
                return bos.toByteArray();
            } finally {
                c.disconnect();
            }
        }
        throw new java.io.IOException("too many redirects");
    }
}
