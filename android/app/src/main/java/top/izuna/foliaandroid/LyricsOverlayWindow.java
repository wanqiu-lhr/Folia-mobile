package top.izuna.foliaandroid;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;

/**
 * The floating "desktop lyrics" window: the current line (larger) over the next line, draggable,
 * drawn above other apps with TYPE_APPLICATION_OVERLAY. Owned by PlaybackService (shown only while
 * the "lyrics_overlay" pref is on and the overlay permission is granted).
 *
 * Style comes from the pref "lyrics_overlay_style" JSON {font, color, size}:
 *   font  — one of the player's lyric style ids (tune, sonnet, tempera, lumiere, hanabi, machi,
 *           nebbia, metaphor, classic, cadenza, partita, fume, tilt, claddagh, monet, pendolo,
 *           cappella, diorama, still); each maps to a typeface / spacing / glow / backdrop look
 *           below (the same names the player's lyric style picker uses). Older generic values
 *           (sans, light, heavy, serif, mono) fall back to the nearest style.
 *   color — white | yellow | pink | cyan | green
 *   size  — s | m | l | xl
 * The pref "lyrics_overlay_next" (default "1") hides or shows the next-line row.
 */
class LyricsOverlayWindow {
    private static final String TAG = "FoliaLyrics";
    private static final String PREFS = "folia_native";

    private final Context context;
    private final WindowManager windowManager;
    private LinearLayout root;
    private TextView currentView;
    private TextView nextView;
    private WindowManager.LayoutParams params;
    private boolean attached = false;
    private String lastNext = "";
    /** Run when the window is tapped (not dragged): toggles play/pause. */
    private final Runnable onTap;

    LyricsOverlayWindow(Context context, Runnable onTap) {
        this.context = context.getApplicationContext();
        this.windowManager = (WindowManager) this.context.getSystemService(Context.WINDOW_SERVICE);
        this.onTap = onTap;
    }

    boolean isAttached() {
        return attached;
    }

    void show() {
        if (windowManager == null) return;
        if (attached) {
            applyStyle();
            return;
        }
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(18), dp(9), dp(18), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x73000000);
        bg.setCornerRadius(dp(18));
        box.setBackground(bg);

        int maxWidth = Math.round(context.getResources().getDisplayMetrics().widthPixels * 0.9f);

        currentView = new TextView(context);
        currentView.setSingleLine(true);
        currentView.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        currentView.setMarqueeRepeatLimit(-1);
        currentView.setSelected(true);
        currentView.setIncludeFontPadding(false);
        currentView.setMaxWidth(maxWidth);
        box.addView(currentView);

        nextView = new TextView(context);
        nextView.setSingleLine(true);
        nextView.setEllipsize(TextUtils.TruncateAt.END);
        nextView.setIncludeFontPadding(false);
        nextView.setMaxWidth(maxWidth);
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nextLp.topMargin = dp(2);
        box.addView(nextView, nextLp);

        root = box;
        root.setContentDescription("桌面歌词");
        root.setOnTouchListener(new View.OnTouchListener() {
            private float downX;
            private float downY;
            private int startX;
            private int startY;
            private long downTime;
            private boolean moved;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (params == null) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startX = params.x;
                        startY = params.y;
                        downTime = System.currentTimeMillis();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        if (!moved && Math.hypot(dx, dy) < dp(6)) return true;
                        moved = true;
                        if (isLocked()) return true;
                        params.x = startX + Math.round(dx);
                        params.y = Math.max(0, startY + Math.round(dy));
                        try {
                            windowManager.updateViewLayout(root, params);
                        } catch (Exception ignored) {}
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        boolean isUp = event.getActionMasked() == MotionEvent.ACTION_UP;
                        // A short tap that did not move plays/pauses (pref lyrics_overlay_tap_play, default on).
                        if (isUp && !moved && System.currentTimeMillis() - downTime <= 350 && tapPlayEnabled() && onTap != null) {
                            try { onTap.run(); } catch (Exception ignored) {}
                            return true;
                        }
                        if (!isLocked()) {
                            try {
                                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                        .putInt("lyrics_overlay_x", params.x)
                                        .putInt("lyrics_overlay_y", params.y)
                                        .apply();
                            } catch (Exception ignored) {}
                        }
                        return true;
                    }
                    default:
                        return false;
                }
            }
        });

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        int defaultX = Math.max(24, Math.round(screenW * 0.12f));
        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = prefs.getInt("lyrics_overlay_x", defaultX);
        params.y = prefs.getInt("lyrics_overlay_y", dp(48));
        try {
            windowManager.addView(root, params);
            attached = true;
        } catch (Exception e) {
            Log.w(TAG, "overlay addView failed", e);
            root = null;
            currentView = null;
            nextView = null;
            attached = false;
            return;
        }
        applyStyle();
    }

    void hide() {
        if (windowManager != null && root != null && attached) {
            try {
                windowManager.removeView(root);
            } catch (Exception ignored) {}
        }
        attached = false;
        root = null;
        currentView = null;
        nextView = null;
        params = null;
    }

    /** Moves the overlay back to the default spot (forgets the dragged position). */
    void resetPosition() {
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .remove("lyrics_overlay_x").remove("lyrics_overlay_y").apply();
        } catch (Exception ignored) {}
        if (params == null) return;
        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        params.x = Math.max(24, Math.round(screenW * 0.12f));
        params.y = dp(48);
        try {
            if (attached && root != null) windowManager.updateViewLayout(root, params);
        } catch (Exception ignored) {}
    }

    /** Updates the two lines; an empty current line falls back to the song title (or a placeholder). */
    void setLines(String title, String current, String next) {
        if (!attached || currentView == null || nextView == null) return;
        String cur = current == null ? "" : current.trim();
        String nxt = next == null ? "" : next.trim();
        String ttl = title == null ? "" : title.trim();
        String shown = cur.isEmpty() ? (ttl.isEmpty() ? "♪ 桌面歌词" : "♪ " + ttl) : cur;
        try {
            if (!shown.equals(String.valueOf(currentView.getText()))) {
                currentView.setText(shown);
                // Restart the marquee from the left edge for a new line.
                currentView.setSelected(false);
                currentView.post(() -> {
                    try {
                        if (currentView != null) currentView.setSelected(true);
                    } catch (Exception ignored) {}
                });
            }
            lastNext = nxt;
            nextView.setText(nxt);
            updateNextVisibility();
        } catch (Exception ignored) {}
    }

    private boolean nextEnabled() {
        try {
            return !"0".equals(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lyrics_overlay_next", "1"));
        } catch (Exception e) {
            return true;
        }
    }

    private void updateNextVisibility() {
        if (nextView == null) return;
        String nxt = lastNext == null ? "" : lastNext.trim();
        nextView.setVisibility((!nxt.isEmpty() && nextEnabled()) ? View.VISIBLE : View.GONE);
    }

    /** Typeface family, Android typeface style, letter spacing (em), horizontal scale, size factor, glow radius (px),
     *  backdrop colour / corner radius / padding (dp), and whether the glow takes the text colour. */
    private static final class Look {
        final String family; final int tfStyle; final float spacing; final float scaleX; final float scale;
        final float glow; final int bgColor; final float radiusDp; final int padH; final int padV;
        final boolean colorGlow; final boolean colorStroke;
        Look(String family, int tfStyle, float spacing, float scaleX, float scale, float glow,
             int bgColor, float radiusDp, int padH, int padV, boolean colorGlow, boolean colorStroke) {
            this.family = family; this.tfStyle = tfStyle; this.spacing = spacing; this.scaleX = scaleX; this.scale = scale;
            this.glow = glow; this.bgColor = bgColor; this.radiusDp = radiusDp; this.padH = padH; this.padV = padV;
            this.colorGlow = colorGlow; this.colorStroke = colorStroke;
        }
    }

    private static Look lookFor(String style) {
        switch (style == null ? "" : style) {
            // 调谐：等宽、字距拉开的刻度感
            case "tune": return new Look("monospace", Typeface.NORMAL, 0.12f, 1f, 0.94f, 3f, 0x66000000, 22f, 18, 8, false, false);
            // 商籁：宋体衬线、字距舒展
            case "sonnet": return new Look("serif", Typeface.BOLD, 0.05f, 1f, 1.0f, 5f, 0x66000000, 14f, 20, 9, true, false);
            // 凝彩：中等无衬线、彩色辉光
            case "tempera": return new Look("sans-serif-medium", Typeface.BOLD, 0.03f, 1f, 1.02f, 8f, 0x66000000, 16f, 18, 8, true, false);
            // 绘光：细体、宽字距、强光晕、无底
            case "lumiere": return new Look("sans-serif-light", Typeface.NORMAL, 0.09f, 1f, 1.05f, 11f, 0x00000000, 16f, 14, 8, true, false);
            // 花火：粗体无衬线、暖色辉光
            case "hanabi": return new Look("sans-serif", Typeface.BOLD, 0.06f, 1f, 0.95f, 8f, 0x55000000, 16f, 18, 8, true, false);
            // 町景：窄体
            case "machi": return new Look("sans-serif-condensed", Typeface.BOLD, 0.02f, 0.86f, 0.96f, 4f, 0x66000000, 12f, 16, 8, false, false);
            // 雾笺：细宋体、大字距、柔光、淡底
            case "nebbia": return new Look("serif", Typeface.NORMAL, 0.16f, 1f, 0.98f, 9f, 0x44000000, 20f, 20, 9, true, false);
            // 隐喻：细体斜体、克制的光
            case "metaphor": return new Look("sans-serif-light", Typeface.ITALIC, 0.10f, 1f, 0.98f, 4f, 0x44000000, 16f, 18, 8, false, false);
            // 流光：中等无衬线、彩色流光
            case "classic": return new Look("sans-serif-medium", Typeface.BOLD, 0.04f, 1f, 1.0f, 7f, 0x66000000, 16f, 18, 8, true, false);
            // 心象：手写体
            case "cadenza": return new Look("casual", Typeface.NORMAL, 0.04f, 1f, 1.02f, 4f, 0x66000000, 18f, 18, 8, false, false);
            // 云阶：常规无衬线、阶梯般的字距
            case "partita": return new Look("sans-serif", Typeface.NORMAL, 0.12f, 1f, 1.0f, 5f, 0x55000000, 14f, 18, 8, false, false);
            // 浮名：衬线斜体
            case "fume": return new Look("serif", Typeface.BOLD_ITALIC, 0.06f, 1f, 1.0f, 6f, 0x55000000, 18f, 18, 8, true, false);
            // 倾诉：粗斜体
            case "tilt": return new Look("sans-serif", Typeface.BOLD_ITALIC, 0.02f, 1f, 0.98f, 4f, 0x66000000, 16f, 18, 8, false, false);
            // 回环：细体大字距 + 描边圆环胶囊
            case "claddagh": return new Look("sans-serif-light", Typeface.NORMAL, 0.15f, 1f, 1.0f, 6f, 0x55000000, 26f, 24, 9, true, true);
            // 莫奈：衬线斜体、柔和粉彩光
            case "monet": return new Look("serif", Typeface.BOLD_ITALIC, 0.05f, 1f, 1.02f, 7f, 0x44000000, 18f, 18, 8, true, false);
            // 时计：等宽粗体、方正深底
            case "pendolo": return new Look("monospace", Typeface.BOLD, 0.06f, 1f, 0.96f, 3f, 0x88000000, 6f, 16, 7, false, false);
            // 群唱：粗体、略宽字面
            case "cappella": return new Look("sans-serif", Typeface.BOLD, 0.03f, 1.05f, 1.0f, 5f, 0x66000000, 16f, 18, 8, false, false);
            // 镜台：中等粗体、大字距 + 方块底
            case "diorama": return new Look("sans-serif-medium", Typeface.BOLD, 0.18f, 1f, 0.94f, 2f, 0x99101014, 10f, 18, 10, false, false);
            // 静止：默认粗无衬线
            case "still": return new Look("sans-serif", Typeface.BOLD, 0.02f, 1f, 1.0f, 4f, 0x66000000, 16f, 18, 8, false, false);
            // Older stored names from the first desktop-lyrics builds.
            case "light": return lookFor("lumiere");
            case "heavy": return lookFor("diorama");
            case "serif": return lookFor("sonnet");
            case "mono": return lookFor("pendolo");
            case "sans":
            default: return lookFor("classic");
        }
    }

    /** Applies the pref "lyrics_overlay_style" (style / colour / size) to the two lines. */
    void applyStyle() {
        if (!attached || currentView == null || nextView == null) return;
        String font = "classic";
        String color = "white";
        String size = "m";
        try {
            JSONObject o = new JSONObject(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString("lyrics_overlay_style", "{}"));
            font = o.optString("font", font);
            color = o.optString("color", color);
            size = o.optString("size", size);
        } catch (Exception ignored) {}
        Look look = lookFor(font);

        int baseColor;
        switch (color) {
            case "yellow": baseColor = Color.rgb(255, 226, 120); break;
            case "pink": baseColor = Color.rgb(255, 143, 176); break;
            case "cyan": baseColor = Color.rgb(143, 232, 255); break;
            case "green": baseColor = Color.rgb(155, 255, 155); break;
            default: baseColor = Color.WHITE; break;
        }
        float baseSp;
        switch (size) {
            case "s": baseSp = 16f; break;
            case "l": baseSp = 25f; break;
            case "xl": baseSp = 31f; break;
            default: baseSp = 21f; break;
        }
        int nextColor = Color.argb(200, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor));
        int glowColor = look.colorGlow
                ? (0xB0000000 | (baseColor & 0x00FFFFFF))
                : 0xCC000000;
        float curSp = baseSp * look.scale;
        float nextSp = Math.max(11f, curSp * 0.68f);
        Typeface face = Typeface.create(look.family, look.tfStyle);
        try {
            // Backdrop: colour, corner radius, optional coloured outline, per-style padding.
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(look.bgColor);
            bg.setCornerRadius(dp(look.radiusDp));
            if (look.colorStroke) bg.setStroke(Math.max(1, dp(1)), 0x99000000 | (baseColor & 0x00FFFFFF));
            root.setBackground(bg);
            root.setPadding(dp(look.padH), dp(look.padV), dp(look.padH), dp(look.padV) + dp(1));

            currentView.setTypeface(face);
            currentView.setLetterSpacing(look.spacing);
            currentView.setTextScaleX(look.scaleX);
            currentView.setTextSize(TypedValue.COMPLEX_UNIT_SP, curSp);
            currentView.setTextColor(baseColor);
            currentView.setShadowLayer(Math.max(1f, look.glow), 0f, 1f, glowColor);

            nextView.setTypeface(face, Typeface.NORMAL);
            nextView.setLetterSpacing(look.spacing);
            nextView.setTextScaleX(look.scaleX);
            nextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, nextSp);
            nextView.setTextColor(nextColor);
            nextView.setShadowLayer(Math.max(1f, look.glow * 0.6f), 0f, 1f, glowColor);
            root.setAlpha(opacityValue());
            applyLockState();
            updateNextVisibility();
        } catch (Exception ignored) {}
    }

    /** A boolean pref of the overlay ("lyrics_overlay_*"); the fallback applies while it is unset. */
    private boolean prefFlag(String key, boolean fallback) {
        try {
            String value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, "");
            return value.isEmpty() ? fallback : "1".equals(value);
        } catch (Exception e) {
            return fallback;
        }
    }

    private boolean isLocked() { return prefFlag("lyrics_overlay_locked", false); }

    private boolean tapPlayEnabled() { return prefFlag("lyrics_overlay_tap_play", true); }

    /** Whole-window opacity from "lyrics_overlay_opacity" (percent 20-100, default 100). */
    private float opacityValue() {
        try {
            String raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lyrics_overlay_opacity", "");
            if (raw.isEmpty()) return 1f;
            int pct = Math.max(20, Math.min(100, Integer.parseInt(raw.trim())));
            return pct / 100f;
        } catch (Exception e) {
            return 1f;
        }
    }

    /** While the "lyrics_overlay_locked" pref is on, touches pass through the window and dragging is off. */
    void applyLockState() {
        if (!attached || root == null || params == null) return;
        try {
            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            if (isLocked()) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            params.flags = flags;
            windowManager.updateViewLayout(root, params);
        } catch (Exception ignored) {}
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }
}
