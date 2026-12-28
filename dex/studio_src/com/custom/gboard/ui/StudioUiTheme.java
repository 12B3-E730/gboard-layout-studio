package com.custom.gboard.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import com.custom.gboard.StudioFontManager;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioRuleEngine;
import com.custom.gboard.StudioRuleEngine.ExtractedRules;
import com.custom.gboard.StudioStore;
import com.custom.gboard.StudioThemeTokens;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Locale;

public final class StudioUiTheme {
    public static final int TAG_SNACKBAR_HOST = 0x534E4143;

    private static volatile WeakReference<Context> sLiveKbThemeCtxDark;
    private static volatile WeakReference<Context> sLiveKbThemeCtxLight;
    private static volatile int sSampledDarkSig = 0;
    private static volatile int sSampledLightSig = 0;
    private static volatile boolean sSampledDark;
    private static volatile boolean sSampledLight;

    private static final String[] KB_THEME_ATTR_KEYS = new String[] {
        "kb_bg", "kb_key_char", "kb_key_dark", "kb_key_action", "kb_char_text", "kb_func_text"
    };

    private static final java.util.concurrent.ExecutorService sThemeSaveExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "gl-studio-theme-save");
                t.setDaemon(true);
                return t;
            }
        });

    public final boolean dark;
    public final float density;
    public final StudioThemeTokens tokens;
    public boolean devLabels;

    // Gboard Material3 DayNight Surface & Accent Palette (resolved from DayNightTheme)
    public final int bgPage;
    public final int bgSurface;
    public final int bgSurfaceAlt;
    public final int bgSurfaceHighest;
    public final int bgKeyChar;
    public final int bgKeySpecial;
    public final int bgKeyAccent;
    public final int bgKeyDynamic;
    public final int bgKeySelected;
    public final int textPrimary;
    public final int textSecondary;
    public final int accent;
    public final int onAccent;
    public final int accentTonalBg;
    public final int accentTonalText;
    public final int rippleOverlay;
    public final int border;
    public final int errorBg;
    public final int errorText;
    public final int warnBg;
    public final int warnText;
    public final int okBg;
    public final int okText;

    // Active Gboard Keyboard Theme Palette (sampled from live IME Context or persisted fallback)
    public final int kbBoardBg;
    public final int kbKeyCharBg;
    public final int kbKeyDarkBg;
    public final int kbKeyActionBg;
    public final int kbCharText;
    public final int kbFuncText;
    private final Context liveKbCtx;

    private StudioUiTheme(Context ctx) {
        this(ctx, true);
    }

    private StudioUiTheme(Context ctx, boolean allowResample) {
        this.tokens = StudioThemeTokens.get(ctx);
        Context resolvedCtx = (tokens != null && tokens.daynightThemeId != 0) ? tokens.themedContext(ctx) : ctx;
        if (resolvedCtx == null) resolvedCtx = ctx;

        this.devLabels = StudioStore.isDevLabels(ctx);
        int night = resolvedCtx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        this.dark = night == Configuration.UI_MODE_NIGHT_YES;
        this.density = resolvedCtx.getResources().getDisplayMetrics().density;

        // Resolve authentic Material3 surface & color hierarchy directly from Gboard DayNightTheme
        int defBg = dark ? 0xFF131314 : 0xFFFFFFFF;
        int defSurf = dark ? 0xFF1E1F20 : 0xFFF0F4F9;
        int defSurfHi = dark ? 0xFF282A2C : 0xFFE9EEF6;
        int defSurfHighest = dark ? 0xFF333537 : 0xFFDDE3EA;
        int defPrimary = dark ? 0xFFA8C7FA : 0xFF0B57D0;
        int defOnPrimary = dark ? 0xFF062E6F : 0xFFFFFFFF;
        int defPrimaryCont = dark ? 0xFF0842A0 : 0xFFD3E3FD;
        int defOnPrimaryCont = dark ? 0xFFD3E3FD : 0xFF041E49;
        int defOnSurface = dark ? 0xFFE3E3E3 : 0xFF1F1F1F;
        int defOnSurfaceVar = dark ? 0xFFC4C7C5 : 0xFF444746;
        int defOutline = dark ? 0xFF444746 : 0xFFC4C7C5;
        int defErrCont = dark ? 0xFF8C1D18 : 0xFFF9DEDC;
        int defOnErrCont = dark ? 0xFFF9DEDC : 0xFF410E0B;
        int defTertCont = dark ? 0xFF0F5223 : 0xFFC4EED0;
        int defOnTertCont = dark ? 0xFFC4EED0 : 0xFF072711;
        int defSecCont = dark ? 0xFF004A77 : 0xFFC2E7FF;
        int defOnSecCont = dark ? 0xFFC2E7FF : 0xFF001D35;

        this.bgPage = resolveM3(resolvedCtx, "colorSurface", android.R.attr.colorBackground, defBg);
        this.bgSurface = resolveM3(resolvedCtx, "colorSurfaceContainerLow", 0, defSurf);
        this.bgSurfaceAlt = resolveM3(resolvedCtx, "colorSurfaceContainerHigh", 0, defSurfHi);
        this.bgSurfaceHighest = resolveM3(resolvedCtx, "colorSurfaceContainerHighest", 0, defSurfHighest);
        this.textPrimary = resolveM3(resolvedCtx, "colorOnSurface", android.R.attr.textColorPrimary, defOnSurface);
        this.textSecondary = resolveM3(resolvedCtx, "colorOnSurfaceVariant", android.R.attr.textColorSecondary, defOnSurfaceVar);
        this.accent = resolveM3(resolvedCtx, "colorPrimary", android.R.attr.colorAccent, defPrimary);
        this.onAccent = resolveM3(resolvedCtx, "colorOnPrimary", 0, defOnPrimary);
        this.accentTonalBg = resolveM3(resolvedCtx, "colorPrimaryContainer", 0, defPrimaryCont);
        this.accentTonalText = resolveM3(resolvedCtx, "colorOnPrimaryContainer", 0, defOnPrimaryCont);
        this.border = resolveM3(resolvedCtx, "colorOutlineVariant", 0, defOutline);
        this.errorBg = resolveM3(resolvedCtx, "colorErrorContainer", 0, defErrCont);
        this.errorText = resolveM3(resolvedCtx, "colorOnErrorContainer", 0, defOnErrCont);
        this.okBg = resolveM3(resolvedCtx, "colorTertiaryContainer", 0, defTertCont);
        this.okText = resolveM3(resolvedCtx, "colorOnTertiaryContainer", 0, defOnTertCont);
        this.warnBg = resolveM3(resolvedCtx, "colorSecondaryContainer", 0, defSecCont);
        this.warnText = resolveM3(resolvedCtx, "colorOnSecondaryContainer", 0, defOnSecCont);

        int ctrlHighlight = resolveThemeColor(resolvedCtx, android.R.attr.colorControlHighlight, 0);
        this.rippleOverlay = ctrlHighlight != 0 ? ctrlHighlight : (dark ? 0x28FFFFFF : 0x1A000000);

        // Live Gboard Keyboard Theme resolution (live IME Context or persisted sample -> Material3 surface)
        Context candidateKb = null;
        if (tokens != null && hasKbThemeAttrs(ctx, tokens)) {
            candidateKb = ctx;
            setLiveKbThemeCtx(this.dark, ctx);
        } else {
            Context cached = getLiveKbThemeCtx(this.dark);
            if (cached != null) candidateKb = cached;
        }
        this.liveKbCtx = candidateKb;

        int[] savedKb = StudioStore.loadKeyboardThemeColors(ctx, dark);
        int sampBoard = savedKb != null && savedKb[0] != 0 ? savedKb[0] : bgSurface;
        int sampChar = savedKb != null && savedKb[1] != 0 ? savedKb[1] : (dark ? bgSurfaceHighest : bgPage);
        int sampDark = savedKb != null && savedKb[2] != 0 ? savedKb[2] : bgSurfaceAlt;
        int sampAction = savedKb != null && savedKb[3] != 0 ? savedKb[3] : accentTonalBg;
        int sampCharTxt = savedKb != null && savedKb[4] != 0 ? savedKb[4] : textPrimary;
        int sampFuncTxt = savedKb != null && savedKb[5] != 0 ? savedKb[5] : textSecondary;

        if (allowResample && candidateKb != null && tokens != null) {
            int rBoard = sampleAttrDrawableColor(candidateKb, tokens.getKbAttr("kb_bg"), sampBoard);
            int rChar = sampleAttrDrawableColor(candidateKb, tokens.getKbAttr("kb_key_char"), sampChar);
            int rDark = sampleAttrDrawableColor(candidateKb, tokens.getKbAttr("kb_key_dark"), sampDark);
            int rAction = sampleAttrDrawableColor(candidateKb, tokens.getKbAttr("kb_key_action"), sampAction);
            int rCharTxt = resolveAttrTextColor(candidateKb, tokens.getKbAttr("kb_char_text"), sampCharTxt);
            int rFuncTxt = resolveAttrTextColor(candidateKb, tokens.getKbAttr("kb_func_text"), sampFuncTxt);
            sampBoard = rBoard;
            sampChar = rChar;
            sampDark = rDark;
            sampAction = rAction;
            sampCharTxt = rCharTxt;
            sampFuncTxt = rFuncTxt;
            boolean changed = savedKb == null
                || savedKb[0] != sampBoard || savedKb[1] != sampChar || savedKb[2] != sampDark
                || savedKb[3] != sampAction || savedKb[4] != sampCharTxt || savedKb[5] != sampFuncTxt;
            if (changed) {
                final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
                final boolean fDark = dark;
                final int fBoard = sampBoard, fChar = sampChar, fDarkBg = sampDark;
                final int fAction = sampAction, fCharTxt = sampCharTxt, fFuncTxt = sampFuncTxt;
                sThemeSaveExecutor.execute(new Runnable() {
                    @Override public void run() {
                        StudioStore.saveKeyboardThemeColors(appCtx, fDark, fBoard, fChar, fDarkBg, fAction, fCharTxt, fFuncTxt);
                    }
                });
            }
        }

        this.kbBoardBg = sampBoard;
        this.kbKeyCharBg = sampChar;
        this.kbKeyDarkBg = sampDark;
        this.kbKeyActionBg = sampAction;
        this.kbCharText = sampCharTxt;
        this.kbFuncText = sampFuncTxt;

        this.bgKeyChar = kbKeyCharBg;
        this.bgKeySpecial = kbKeyDarkBg;
        this.bgKeyAccent = accentTonalBg;
        this.bgKeyDynamic = okBg;
        this.bgKeySelected = blendColor(kbKeyCharBg, accent, 0.24f);
    }

    private static Context getLiveKbThemeCtx(boolean isDark) {
        WeakReference<Context> ref = isDark ? sLiveKbThemeCtxDark : sLiveKbThemeCtxLight;
        return ref != null ? ref.get() : null;
    }

    private static void setLiveKbThemeCtx(boolean isDark, Context ctx) {
        WeakReference<Context> ref = new WeakReference<>(ctx);
        if (isDark) sLiveKbThemeCtxDark = ref;
        else sLiveKbThemeCtxLight = ref;
    }

    public static void captureLiveKeyboardTheme(Context kbCtx) {
        if (kbCtx == null) return;
        try {
            int night = kbCtx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            boolean isDark = night == Configuration.UI_MODE_NIGHT_YES;
            StudioThemeTokens tokens = StudioThemeTokens.get(kbCtx);
            if (tokens == null || !hasKbThemeAttrs(kbCtx, tokens)) {
                return;
            }
            setLiveKbThemeCtx(isDark, kbCtx);
            int sig = computeThemeSignature(kbCtx, night);
            if (isDark ? (sSampledDark && sSampledDarkSig == sig) : (sSampledLight && sSampledLightSig == sig)) {
                return;
            }
            new StudioUiTheme(kbCtx, true);
            if (isDark) {
                sSampledDark = true;
                sSampledDarkSig = sig;
            } else {
                sSampledLight = true;
                sSampledLightSig = sig;
            }
        } catch (Throwable ignored) {}
    }

    private static int computeThemeSignature(Context kbCtx, int night) {
        int h = night * 31 + kbCtx.getResources().getConfiguration().densityDpi;
        try {
            StudioThemeTokens tokens = StudioThemeTokens.get(kbCtx);
            if (tokens != null && kbCtx.getTheme() != null) {
                TypedValue tv = new TypedValue();
                for (String key : KB_THEME_ATTR_KEYS) {
                    int attr = tokens.getKbAttr(key);
                    h = h * 31 + attr;
                    if (attr != 0 && kbCtx.getTheme().resolveAttribute(attr, tv, true)) {
                        h = h * 31 + tv.type;
                        h = h * 31 + tv.resourceId;
                        h = h * 31 + tv.data;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return h == 0 ? 1 : h;
    }

    private int resolveM3(Context ctx, String tokenKey, int fallbackAndroidAttr, int fallbackHex) {
        int attrId = tokens != null ? tokens.getUiAttr(tokenKey) : 0;
        if (attrId != 0) {
            int c = resolveThemeColor(ctx, attrId, 0);
            if (c != 0) return c;
        }
        if (fallbackAndroidAttr != 0) {
            int c = resolveThemeColor(ctx, fallbackAndroidAttr, 0);
            if (c != 0) return c;
        }
        return fallbackHex;
    }

    private static boolean hasKbThemeAttrs(Context ctx, StudioThemeTokens t) {
        int a = t.getKbAttr("kb_key_char");
        if (a == 0 || ctx == null || ctx.getTheme() == null) return false;
        TypedValue tv = new TypedValue();
        try {
            return ctx.getTheme().resolveAttribute(a, tv, true) && (tv.resourceId != 0 || tv.data != 0);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static int resolveThemeColor(Context ctx, int attrId, int fallback) {
        try {
            TypedValue tv = new TypedValue();
            if (ctx != null && ctx.getTheme() != null && ctx.getTheme().resolveAttribute(attrId, tv, true)) {
                if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                    return tv.data;
                }
                if (tv.resourceId != 0) {
                    return ctx.getColor(tv.resourceId);
                }
            }
        } catch (Throwable ignored) {}
        return fallback;
    }

    private static int resolveAttrTextColor(Context ctx, int attrId, int fallback) {
        if (ctx == null || attrId == 0) return fallback;
        try {
            TypedValue tv = new TypedValue();
            if (ctx.getTheme() != null && ctx.getTheme().resolveAttribute(attrId, tv, true)) {
                if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                    return tv.data;
                }
                if (tv.resourceId != 0) {
                    ColorStateList csl = ctx.getColorStateList(tv.resourceId);
                    if (csl != null) return csl.getDefaultColor();
                    return ctx.getColor(tv.resourceId);
                }
            }
        } catch (Throwable ignored) {}
        return fallback;
    }

    private static int sampleAttrDrawableColor(Context ctx, int attrId, int fallback) {
        if (ctx == null || attrId == 0) return fallback;
        try {
            TypedValue tv = new TypedValue();
            if (ctx.getTheme() == null || !ctx.getTheme().resolveAttribute(attrId, tv, true)) return fallback;
            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                return tv.data != 0 ? tv.data : fallback;
            }
            if (tv.resourceId != 0) {
                Drawable d = ctx.getResources().getDrawable(tv.resourceId, ctx.getTheme());
                if (d == null) return fallback;
                Drawable.ConstantState cs = d.getConstantState();
                Drawable mut = cs != null ? cs.newDrawable(ctx.getResources(), ctx.getTheme()).mutate() : d.mutate();
                Bitmap bm = null;
                try {
                    bm = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
                    Canvas canvas = new Canvas(bm);
                    mut.setBounds(0, 0, 24, 24);
                    mut.draw(canvas);
                    int pixel = bm.getPixel(12, 12);
                    if (Color.alpha(pixel) > 40) {
                        return pixel;
                    }
                } finally {
                    if (bm != null) bm.recycle();
                }
            }
        } catch (Throwable ignored) {}
        return fallback;
    }

    public static int blendColor(int c1, int c2, float ratio) {
        float inv = 1f - ratio;
        int a = Math.round(Color.alpha(c1) * inv + Color.alpha(c2) * ratio);
        int r = Math.round(Color.red(c1) * inv + Color.red(c2) * ratio);
        int g = Math.round(Color.green(c1) * inv + Color.green(c2) * ratio);
        int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio);
        return Color.argb(a, r, g, b);
    }

    public String fieldLabel(String plainLabel, String rawSchemaKey) {
        if (devLabels && rawSchemaKey != null && !rawSchemaKey.isEmpty()) {
            return plainLabel + " (" + rawSchemaKey + ")";
        }
        return plainLabel;
    }

    public static StudioUiTheme of(Context ctx) {
        return new StudioUiTheme(ctx);
    }

    public int dp(float v) {
        return Math.round(v * density);
    }

    public Context themedUiContext(Context ctx) {
        return (tokens != null && tokens.daynightThemeId != 0) ? tokens.themedContext(ctx) : ctx;
    }

    public Drawable cloneKbDrawable(Context fallbackCtx, String kbAttrKey) {
        if (tokens == null || kbAttrKey == null) return null;
        int attrId = tokens.getKbAttr(kbAttrKey);
        if (attrId == 0) return null;
        Context kctx = liveKbCtx != null ? liveKbCtx : fallbackCtx;
        if (kctx == null || kctx.getTheme() == null) return null;
        try {
            TypedValue tv = new TypedValue();
            if (!kctx.getTheme().resolveAttribute(attrId, tv, true) || tv.resourceId == 0) return null;
            Drawable d = kctx.getResources().getDrawable(tv.resourceId, kctx.getTheme());
            if (d == null) return null;
            Drawable.ConstantState cs = d.getConstantState();
            return cs != null ? cs.newDrawable(kctx.getResources(), kctx.getTheme()).mutate() : d.mutate();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public Drawable cloneUiDrawable(Context ctx, String key) {
        if (tokens == null || ctx == null) return null;
        int id = tokens.getUiDrawableId(ctx, key);
        if (id == 0) return null;
        try {
            Context tc = themedUiContext(ctx);
            Drawable d = tc.getResources().getDrawable(id, tc.getTheme());
            if (d == null) return null;
            Drawable.ConstantState cs = d.getConstantState();
            return cs != null ? cs.newDrawable(tc.getResources(), tc.getTheme()).mutate() : d.mutate();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public Drawable surfaceDrawable(int fillColor, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0f && strokeColor != 0) {
            gd.setStroke(Math.max(1, dp(strokeDp)), strokeColor);
        }
        return gd;
    }

    public Drawable interactiveSurface(int normalColor, int pressedColor, float radiusDp, int strokeColor, float strokeDp) {
        Drawable base = surfaceDrawable(normalColor, radiusDp, strokeColor, strokeDp);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(dp(radiusDp));
        int rc = (pressedColor != 0 && normalColor != 0) ? ((rippleOverlay & 0xFF000000) | (pressedColor & 0x00FFFFFF)) : rippleOverlay;
        return new RippleDrawable(ColorStateList.valueOf(rc), base, mask);
    }

    public Drawable roundRect(int fillColor, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0f && strokeColor != 0) {
            gd.setStroke(Math.max(1, dp(strokeDp)), strokeColor);
        }
        return gd;
    }

    public Drawable pressableRect(int normalColor, int pressedColor, float radiusDp, int strokeColor, float strokeDp) {
        return interactiveSurface(normalColor, pressedColor, radiusDp, strokeColor, strokeDp);
    }

    /** Styles a keycap View with Gboard's live active keyboard drawable when available, or keyboard palette fallback. */
    public void styleKeycap(View v, String role, boolean selected, boolean dynamic, float cornerDp) {
        if (v == null) return;
        if ("spacer".equals(role)) {
            v.setBackground(null);
            if (Build.VERSION.SDK_INT >= 23) v.setForeground(null);
            return;
        }
        String kbKey = "kb_key_char";
        if ("action".equals(role) || "ENTER".equals(role)) kbKey = "kb_key_action";
        else if ("space".equals(role) || "SPACE".equals(role)) kbKey = "kb_key_space";
        else if ("pill".equals(role)) kbKey = "kb_key_pill";
        else if ("dark".equals(role) || "special".equals(role)) kbKey = "kb_key_dark";

        Drawable nativeKb = cloneKbDrawable(v.getContext(), kbKey);
        if (nativeKb != null && !selected && !dynamic) {
            v.setBackground(nativeKb);
            if (Build.VERSION.SDK_INT >= 23) {
                v.setForeground(cloneKbDrawable(v.getContext(), "kb_key_fg"));
            }
            return;
        }
        if (Build.VERSION.SDK_INT >= 23) {
            v.setForeground(null);
        }
        int fill = dynamic ? bgKeyDynamic
            : ("action".equals(role) || "ENTER".equals(role) ? kbKeyActionBg
            : ("dark".equals(role) || "special".equals(role) || "pill".equals(role) ? kbKeyDarkBg : kbKeyCharBg));
        int strokeCol = selected ? accent : (dynamic ? okText : border);
        float strokeW = selected ? 2.6f : (dynamic ? 1.0f : 0.7f);
        if (nativeKb != null) {
            GradientDrawable ring = new GradientDrawable();
            ring.setColor(selected ? (0x28000000 | (accent & 0x00FFFFFF)) : Color.TRANSPARENT);
            ring.setCornerRadius(dp(cornerDp));
            ring.setStroke(Math.max(1, dp(strokeW)), strokeCol);
            v.setBackground(new LayerDrawable(new Drawable[] { nativeKb, ring }));
        } else {
            v.setBackground(interactiveSurface(fill, bgKeySelected, cornerDp, strokeCol, strokeW));
        }
    }

    public void styleBoardBackground(View v, float cornerDp) {
        if (v == null) return;
        Drawable bg = cloneKbDrawable(v.getContext(), "kb_bg");
        if (bg != null) {
            final int rad = dp(cornerDp);
            GradientDrawable rim = new GradientDrawable();
            rim.setColor(Color.TRANSPARENT);
            rim.setCornerRadius(rad);
            rim.setStroke(Math.max(1, dp(0.8f)), border);
            v.setBackground(new LayerDrawable(new Drawable[] { bg, rim }));
            v.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), rad);
                }
            });
            v.setClipToOutline(true);
        } else {
            v.setBackground(surfaceDrawable(kbBoardBg, cornerDp, border, 0.9f));
            v.setClipToOutline(false);
        }
    }

    public Drawable nativeIcon(Context ctx, String keyOrRef, int tintColor) {
        return tokens != null ? tokens.loadUiDrawable(ctx, keyOrRef, tintColor) : null;
    }

    public LinearLayout card(Context ctx, int paddingDp) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(surfaceDrawable(bgSurface, 18f, border, 0.65f));
        box.setElevation(dp(1f));
        int p = dp(paddingDp);
        box.setPadding(p, p, p, p);
        return box;
    }

    public LinearLayout segmentedTrack(Context ctx) {
        LinearLayout track = new LinearLayout(ctx);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setGravity(Gravity.CENTER_VERTICAL);
        track.setBackground(surfaceDrawable(bgSurfaceAlt, 20f, border, 0.5f));
        int p = dp(3);
        track.setPadding(p, p, p, p);
        return track;
    }

    public TextView segmentedTab(Context ctx, String iconKey, String text, boolean active, View.OnClickListener clk) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(12f);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        int fg = active ? accentTonalText : textSecondary;
        tv.setTextColor(fg);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(active
            ? interactiveSurface(accentTonalBg, bgKeySelected, 16f, 0, 0f)
            : interactiveSurface(Color.TRANSPARENT, bgKeySelected, 16f, 0, 0f));
        if (iconKey != null && !iconKey.isEmpty()) {
            Drawable d = nativeIcon(ctx, iconKey, fg);
            if (d != null) {
                int s = dp(14);
                d.setBounds(0, 0, s, s);
                tv.setCompoundDrawablesRelative(d, null, null, null);
                tv.setCompoundDrawablePadding(dp(4));
            }
        }
        tv.setPadding(dp(10), dp(7), dp(10), dp(7));
        if (clk != null) tv.setOnClickListener(clk);
        return tv;
    }

    public LinearLayout segmentedDotTab(
        Context ctx, String text, boolean active, boolean showDot, int dotColor, View.OnClickListener clk
    ) {
        LinearLayout pill = new LinearLayout(ctx);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(active
            ? interactiveSurface(accentTonalBg, bgKeySelected, 16f, 0, 0f)
            : interactiveSurface(Color.TRANSPARENT, bgKeySelected, 16f, 0, 0f));
        pill.setPadding(dp(10), dp(7), dp(10), dp(7));
        pill.setMinimumHeight(dp(36));

        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(12f);
        tv.setSingleLine(true);
        tv.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tv.setTextColor(active ? accentTonalText : textSecondary);
        pill.addView(tv);

        if (showDot) {
            View dot = new View(ctx);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(dotColor != 0 ? dotColor : accent);
            dot.setBackground(gd);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(6), dp(6));
            dlp.leftMargin = dp(5);
            pill.addView(dot, dlp);
        }
        if (clk != null) pill.setOnClickListener(clk);
        return pill;
    }

    public String resolveKeyIconKey(KeySpec k) {
        if (k == null || tokens == null) return null;
        if (k.icon != null && !k.icon.isEmpty()) return k.icon;
        if (k.special != null && !k.special.isEmpty()) {
            if ("SWITCH_SYMBOLS".equals(k.special) || "SWITCH_ALPHA".equals(k.special)
                || "SWITCH_DIGITS".equals(k.special) || "SWITCH_MORE_SYMBOLS".equals(k.special)
                || "SWITCH_SUB_CATEGORY".equals(k.special) || "SPACE".equals(k.special)
                || "ESCAPE".equals(k.special)) {
                return null;
            }
            if (k.label != null && !k.label.isEmpty() && ("TAB".equals(k.special)
                || "ARROW_LEFT".equals(k.special) || "ARROW_RIGHT".equals(k.special)
                || "ARROW_UP".equals(k.special) || "ARROW_DOWN".equals(k.special))) {
                return null;
            }
            String spKey = k.special.toLowerCase(Locale.ROOT);
            if ("delete".equals(spKey)) spKey = "backspace";
            else if ("globe_switch".equals(spKey)) spKey = "globe";
            return spKey;
        }
        return null;
    }

    public LinearLayout buildMiniKeyboardPreview(Context ctx, LayoutSpec spec) {
        LinearLayout preview = new LinearLayout(ctx);
        preview.setOrientation(LinearLayout.VERTICAL);
        styleBoardBackground(preview, 10f);
        int p = dp(4);
        preview.setPadding(p, p, p, p);

        if (spec == null || spec.rows == null || spec.rows.isEmpty()) return preview;
        final Typeface customTf = StudioFontManager.resolveTypeface(ctx, spec);
        ExtractedRules er = null;
        try { er = StudioRuleEngine.extractNormalizedRules(spec, null); } catch (Throwable ignored) {}

        int rowCount = spec.rows.size();
        int rowHeightPx = rowCount <= 4 ? dp(16) : Math.max(dp(10), dp(64) / rowCount);
        for (int r = 0; r < rowCount; r++) {
            List<KeySpec> row = spec.rows.get(r);
            if (row == null || row.isEmpty()) continue;
            LinearLayout rll = new LinearLayout(ctx);
            rll.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeightPx);
            if (r < rowCount - 1) rlp.bottomMargin = dp(2.5f);
            for (int c = 0; c < row.size(); c++) {
                KeySpec k = row.get(c);
                TextView cap = new TextView(ctx);
                cap.setGravity(Gravity.CENTER);
                cap.setSingleLine(true);
                cap.setIncludeFontPadding(false);
                cap.setTextSize(9.5f);
                String coord = r + "," + c;
                boolean isDyn = er != null && er.targetCoords.contains(coord);
                if (k.spacer) {
                    cap.setBackground(null);
                    if (Build.VERSION.SDK_INT >= 23) cap.setForeground(null);
                } else {
                    String role = "ENTER".equals(k.special) ? "action"
                        : ("SPACE".equals(k.special) ? "space"
                        : (k.special != null ? "dark" : "char"));
                    styleKeycap(cap, role, false, isDyn, 4f);
                    String lbl = "";
                    if (k.special == null && k.label != null && !k.label.isEmpty()) lbl = k.label;
                    else if (k.special == null && k.charVal != null && !k.charVal.isEmpty()) lbl = k.charVal;
                    else if ("SPACE".equals(k.special)) lbl = (k.label != null && !k.label.trim().isEmpty())
                        ? k.label.trim()
                        : (spec.language != null ? spec.language : "");
                    if (lbl.codePointCount(0, lbl.length()) > 3) {
                        lbl = lbl.substring(0, lbl.offsetByCodePoints(0, 3));
                    }
                    cap.setText(lbl);
                    cap.setTextColor(isDyn ? okText : (k.special != null ? kbFuncText : kbCharText));
                    if (customTf != null || Math.abs(spec.fontBaselineOffset) > 0.01f) {
                        StudioFontManager.applyToTextView(cap, customTf, false, 1.0f, spec.fontBaselineOffset);
                    }
                }
                LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, (float) k.effectiveWeight());
                klp.leftMargin = dp(0.75f);
                klp.rightMargin = dp(0.75f);
                rll.addView(cap, klp);
            }
            preview.addView(rll, rlp);
        }
        return preview;
    }

    public interface ToggleCallback {
        void onToggled(boolean expanded);
    }

    public LinearLayout collapsibleCard(Context ctx, String title, String summary, boolean startExpanded, final View bodyView) {
        return collapsibleCard(ctx, title, summary, startExpanded, bodyView, null);
    }

    public LinearLayout collapsibleCard(
        Context ctx, String title, String summary, boolean startExpanded,
        final View bodyView, final ToggleCallback onToggle
    ) {
        LinearLayout wrap = card(ctx, 12);
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(2), dp(2), dp(2), dp(2));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.addView(label(ctx, title, 14f, true, textPrimary));
        if (summary != null && !summary.isEmpty()) {
            TextView sub = label(ctx, summary, 11.5f, false, textSecondary);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            textCol.addView(sub);
        }
        header.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final ImageView chevron = makeIcon(ctx, startExpanded ? "expand_less" : "expand_more", 18, textSecondary, startExpanded ? "-" : "+");
        header.addView(chevron, new LinearLayout.LayoutParams(dp(22), dp(22)));

        final boolean[] expanded = new boolean[] {startExpanded};
        bodyView.setVisibility(startExpanded ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = dp(10);

        header.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                expanded[0] = !expanded[0];
                bodyView.setVisibility(expanded[0] ? View.VISIBLE : View.GONE);
                Drawable d = nativeIcon(v.getContext(), expanded[0] ? "expand_less" : "expand_more", textSecondary);
                if (d != null) chevron.setImageDrawable(d);
                if (onToggle != null) onToggle.onToggled(expanded[0]);
            }
        });
        wrap.addView(header);
        wrap.addView(bodyView, bodyLp);
        return wrap;
    }

    public TextView sectionTitle(Context ctx, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(accent);
        tv.setPadding(0, dp(2), 0, dp(4));
        return tv;
    }

    public TextView label(Context ctx, String text, float sp, boolean bold, int color) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(sp);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(color);
        return tv;
    }

    public TextView badge(Context ctx, String text, int fillColor, int textColor) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(10f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(textColor);
        tv.setBackground(surfaceDrawable(fillColor, 8f, 0, 0f));
        tv.setPadding(dp(8), dp(2.5f), dp(8), dp(2.5f));
        return tv;
    }

    public ImageView makeIcon(Context ctx, String iconKey, float iconDp, int tintColor, String fallback) {
        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Drawable d = nativeIcon(ctx, iconKey, tintColor);
        if (d != null) {
            iv.setImageDrawable(d);
        }
        int sz = dp(iconDp);
        iv.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        return iv;
    }

    public View iconButton(
        Context ctx,
        String iconKey,
        String fallbackText,
        float boxDp,
        int bgColor,
        int tintColor,
        int strokeColor,
        View.OnClickListener clk
    ) {
        int visualPx = dp(boxDp);
        int hitPx = clk != null ? Math.max(dp(42), visualPx) : visualPx;

        FrameLayout hitWrapper = new FrameLayout(ctx);
        hitWrapper.setMinimumWidth(hitPx);
        hitWrapper.setMinimumHeight(hitPx);

        FrameLayout visualBox = new FrameLayout(ctx);
        visualBox.setBackground(interactiveSurface(bgColor, bgKeySelected, boxDp * 0.32f, strokeColor, strokeColor != 0 ? 0.7f : 0f));
        Drawable d = nativeIcon(ctx, iconKey, tintColor);
        if (d != null) {
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageDrawable(d);
            int icPx = Math.max(dp(15), Math.round(visualPx * 0.56f));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(icPx, icPx);
            lp.gravity = Gravity.CENTER;
            visualBox.addView(iv, lp);
        } else {
            TextView tv = new TextView(ctx);
            tv.setText(fallbackText);
            tv.setTextSize(12.5f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setTextColor(tintColor);
            tv.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lp.gravity = Gravity.CENTER;
            visualBox.addView(tv, lp);
        }
        FrameLayout.LayoutParams vlp = new FrameLayout.LayoutParams(visualPx, visualPx);
        vlp.gravity = Gravity.CENTER;
        hitWrapper.addView(visualBox, vlp);

        if (clk != null) hitWrapper.setOnClickListener(clk);
        return hitWrapper;
    }

    /** Creates an interactive switch using Gboard's native MaterialSwitch layout when available. */
    public CompoundButton createSwitch(Context ctx, boolean checked) {
        CompoundButton sw = null;
        if (tokens != null) {
            int layId = tokens.getUiLayoutId(ctx, "material_switch");
            if (layId != 0) {
                try {
                    View v = LayoutInflater.from(themedUiContext(ctx)).inflate(layId, null);
                    if (v instanceof CompoundButton) {
                        sw = (CompoundButton) v;
                    }
                } catch (Throwable ignored) {}
            }
        }
        if (sw == null) {
            sw = new Switch(ctx);
        }
        sw.setChecked(checked);
        sw.setClickable(true);
        sw.setFocusable(false);
        return sw;
    }

    /** Builds a full-width Gboard Expressive switch card row backed by MaterialSwitch. */
    public LinearLayout switchRow(
        Context ctx,
        String title,
        String subtitle,
        boolean checked,
        final CompoundButton.OnCheckedChangeListener listener
    ) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Drawable cardBg = cloneUiDrawable(ctx, "card_expressive_bg");
        row.setBackground(cardBg != null ? cardBg : interactiveSurface(bgSurfaceAlt, bgKeySelected, 14f, border, 0.5f));
        row.setPadding(dp(12), dp(10), dp(10), dp(10));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.addView(label(ctx, title, 13f, true, textPrimary));
        if (subtitle != null && !subtitle.isEmpty()) {
            textCol.addView(label(ctx, subtitle, 11.5f, false, textSecondary));
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final CompoundButton sw = createSwitch(ctx, checked);
        sw.setOnCheckedChangeListener(listener);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        slp.leftMargin = dp(10);
        row.addView(sw, slp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sw.toggle(); }
        });
        return row;
    }

    public static void showSnackbar(View anyViewInWindow, String message) {
        if (anyViewInWindow == null || message == null || message.isEmpty()) return;
        FrameLayout host = findSnackbarHost(anyViewInWindow);
        if (host == null) return;
        final StudioUiTheme t = new StudioUiTheme(host.getContext(), false);
        host.removeAllViews();

        LinearLayout bar = new LinearLayout(host.getContext());
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int bg = t.dark ? t.bgSurfaceHighest : 0xFF303030;
        int fg = t.dark ? t.textPrimary : 0xFFF2F2F2;
        bar.setBackground(t.surfaceDrawable(bg, 14f, t.accent, 0.8f));
        bar.setElevation(t.dp(8));
        bar.setPadding(t.dp(14), t.dp(11), t.dp(14), t.dp(11));

        ImageView icon = t.makeIcon(host.getContext(), "check", 16, t.okText, "*");
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(t.dp(16), t.dp(16));
        ilp.rightMargin = t.dp(9);
        bar.addView(icon, ilp);

        TextView msgTv = t.label(host.getContext(), message, 13f, true, fg);
        msgTv.setMaxLines(2);
        msgTv.setEllipsize(TextUtils.TruncateAt.END);
        msgTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(msgTv);

        final FrameLayout targetHost = host;
        final View targetBar = bar;
        bar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                targetHost.removeView(targetBar);
            }
        });

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.leftMargin = t.dp(14);
        lp.rightMargin = t.dp(14);
        lp.bottomMargin = t.dp(18);

        bar.setAlpha(0f);
        bar.setTranslationY(t.dp(16));
        host.addView(bar, lp);
        bar.animate().alpha(1f).translationY(0f).setDuration(180L).start();
        bar.postDelayed(new Runnable() {
            @Override public void run() {
                if (targetBar.getParent() == targetHost) {
                    targetBar.animate().alpha(0f).translationY(t.dp(12)).setDuration(180L)
                        .withEndAction(new Runnable() {
                            @Override public void run() { targetHost.removeView(targetBar); }
                        }).start();
                }
            }
        }, 2600L);
    }

    private static FrameLayout findSnackbarHost(View v) {
        View cur = v;
        while (cur != null) {
            if (cur instanceof ViewGroup) {
                View found = cur.findViewWithTag(TAG_SNACKBAR_HOST);
                if (found instanceof FrameLayout) return (FrameLayout) found;
            }
            Object p = cur.getParent();
            cur = (p instanceof View) ? (View) p : null;
        }
        return null;
    }

    public Button button(Context ctx, String text, boolean primary) {
        return buttonStyled(ctx, text, primary, false);
    }

    public Button buttonDestructive(Context ctx, String text) {
        return buttonStyled(ctx, text, true, true);
    }

    private Button buttonStyled(Context ctx, String text, boolean primary, boolean destructive) {
        Button b = null;
        if (tokens != null) {
            int layId = tokens.getUiLayoutId(ctx, primary ? "material_button_primary" : "material_button_secondary");
            if (layId != 0) {
                try {
                    View v = LayoutInflater.from(themedUiContext(ctx)).inflate(layId, null);
                    if (v instanceof Button) {
                        b = (Button) v;
                    }
                } catch (Throwable ignored) {}
            }
        }
        if (b == null) {
            b = new Button(ctx);
        }
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        int fill = destructive ? errorBg : (primary ? accent : bgSurfaceAlt);
        int pressed = destructive ? errorText : bgKeySelected;
        int fg = destructive ? errorText : (primary ? onAccent : textPrimary);
        b.setTextColor(fg);
        b.setBackground(interactiveSurface(fill, pressed, 20f, primary || destructive ? 0 : border, primary || destructive ? 0f : 0.7f));
        b.setPadding(dp(16), dp(9), dp(16), dp(9));
        b.setMinHeight(dp(40));
        b.setMinWidth(0);
        return b;
    }

    public TextView pillButton(Context ctx, String text, boolean active) {
        return actionChip(ctx, null, text, active, null);
    }

    public TextView actionChip(Context ctx, String iconKey, String text, boolean active, View.OnClickListener clk) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(12f);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        int fg = active ? onAccent : textPrimary;
        tv.setTextColor(fg);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(interactiveSurface(
            active ? accent : bgSurfaceAlt,
            bgKeySelected,
            20f,
            active ? 0 : border,
            active ? 0f : 0.7f
        ));
        if (iconKey != null && !iconKey.isEmpty()) {
            Drawable d = nativeIcon(ctx, iconKey, fg);
            if (d != null) {
                int s = dp(15);
                d.setBounds(0, 0, s, s);
                tv.setCompoundDrawablesRelative(d, null, null, null);
                tv.setCompoundDrawablePadding(dp(5));
            }
        }
        tv.setPadding(dp(12), dp(7), dp(12), dp(7));
        if (clk != null) tv.setOnClickListener(clk);
        return tv;
    }

    public EditText editText(Context ctx, String hint, String value, boolean singleLine) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setText(value != null ? value : "");
        et.setSingleLine(singleLine);
        et.setTextSize(13.5f);
        et.setTextColor(textPrimary);
        et.setHintTextColor(textSecondary);
        et.setBackground(surfaceDrawable(bgSurfaceAlt, 12f, border, 0.7f));
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        return et;
    }

    public View divider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(border);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))
        );
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(8);
        v.setLayoutParams(lp);
        return v;
    }

    public ScrollView wrapScroll(Context ctx, View content) {
        ScrollView sv = new ScrollView(ctx);
        sv.addView(content);
        return sv;
    }

    // --- Gboard-Themed Anchored Overflow / Dropdown Card Menu (Replaces system PopupMenu) ---

    public static final class MenuOption {
        public final String iconKey;
        public final String title;
        public final boolean checked;
        public final boolean destructive;
        public final Runnable onSelect;

        public MenuOption(String iconKey, String title, boolean checked, boolean destructive, Runnable onSelect) {
            this.iconKey = iconKey;
            this.title = title;
            this.checked = checked;
            this.destructive = destructive;
            this.onSelect = onSelect;
        }
    }

    public void showActionMenu(Context ctx, View anchor, List<MenuOption> options) {
        if (ctx == null || anchor == null || options == null || options.isEmpty()) return;
        Context cw = ctx;
        while (cw instanceof android.content.ContextWrapper) {
            if (cw instanceof android.app.Activity) {
                android.app.Activity act = (android.app.Activity) cw;
                if (act.isFinishing() || act.isDestroyed()) return;
                break;
            }
            cw = ((android.content.ContextWrapper) cw).getBaseContext();
        }
        if (anchor.getWindowToken() == null) return;

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        Drawable menuBg = cloneUiDrawable(ctx, "menu_card_bg");
        card.setBackground(menuBg != null ? menuBg : surfaceDrawable(bgSurfaceHighest, 20f, border, 0.7f));
        card.setElevation(dp(10));
        int p = dp(6);
        card.setPadding(p, p, p, p);

        final int maxMenuH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.6f);
        ScrollView sv = new ScrollView(ctx) {
            @Override protected void onMeasure(int wSpec, int hSpec) {
                super.onMeasure(wSpec, MeasureSpec.makeMeasureSpec(maxMenuH, MeasureSpec.AT_MOST));
            }
        };
        sv.setVerticalScrollBarEnabled(true);
        LinearLayout itemsBox = new LinearLayout(ctx);
        itemsBox.setOrientation(LinearLayout.VERTICAL);
        sv.addView(itemsBox, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(sv, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final PopupWindow pw = new PopupWindow(card, dp(236), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(10));

        for (final MenuOption opt : options) {
            if (opt == null) continue;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(interactiveSurface(
                opt.checked ? accentTonalBg : Color.TRANSPARENT,
                bgKeySelected, 14f, 0, 0f
            ));
            row.setPadding(dp(12), dp(11), dp(12), dp(11));
            row.setMinimumHeight(dp(44));

            int fg = opt.destructive ? errorText : (opt.checked ? accentTonalText : textPrimary);
            int icTint = opt.destructive ? errorText : (opt.checked ? accentTonalText : textSecondary);
            if (opt.iconKey != null && !opt.iconKey.isEmpty()) {
                ImageView iv = makeIcon(ctx, opt.iconKey, 18, icTint, "");
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(18), dp(18));
                ilp.rightMargin = dp(12);
                row.addView(iv, ilp);
            }
            TextView tv = label(ctx, opt.title, 13.5f, opt.checked || opt.destructive, fg);
            tv.setMaxLines(1);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tv);

            if (opt.checked) {
                ImageView chk = makeIcon(ctx, "check", 16, accentTonalText, "*");
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(16), dp(16));
                clp.leftMargin = dp(8);
                row.addView(chk, clp);
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { pw.dismiss(); } catch (Throwable ignored) {}
                    if (opt.onSelect != null) opt.onSelect.run();
                }
            });
            itemsBox.addView(row);
        }
        try {
            pw.showAsDropDown(anchor, 0, dp(4), Gravity.END);
        } catch (Throwable t) {
            try {
                pw.showAsDropDown(anchor);
            } catch (Throwable ignored) {}
        }
    }

    // --- Gboard-Themed Bottom Sheet Modal System (Replaces system AlertDialog prompts) ---

    public static final class ActionOption {
        public final String iconKey;
        public final String title;
        public final String subtitle;
        public final boolean highlighted;
        public final Runnable onSelect;

        public ActionOption(String iconKey, String title, String subtitle, boolean highlighted, Runnable onSelect) {
            this.iconKey = iconKey;
            this.title = title;
            this.subtitle = subtitle;
            this.highlighted = highlighted;
            this.onSelect = onSelect;
        }
    }

    public static final class StudioDialog implements DialogInterface {
        private final Dialog dialog;

        StudioDialog(Dialog dialog) {
            this.dialog = dialog;
        }

        public void show() {
            try { dialog.show(); } catch (Throwable ignored) {}
        }

        @Override public void dismiss() {
            try { if (dialog.isShowing()) dialog.dismiss(); } catch (Throwable ignored) {}
        }

        @Override public void cancel() {
            try { dialog.cancel(); } catch (Throwable ignored) {}
        }

        public boolean isShowing() {
            return dialog.isShowing();
        }
    }

    public SheetBuilder dialog(Context ctx, String title) {
        return new SheetBuilder(this, ctx, title);
    }

    public void showActionSheet(Context ctx, String title, String subtitle, List<ActionOption> options) {
        SheetBuilder b = new SheetBuilder(this, ctx, title);
        if (subtitle != null && !subtitle.isEmpty()) b.setMessage(subtitle);
        b.setActionOptions(options);
        b.setNegativeButton("Cancel", null);
        b.show();
    }

    public static final class SheetBuilder {
        private final StudioUiTheme t;
        private final Context ctx;
        private String title;
        private String message;
        private String iconKey;
        private boolean destructive;
        private boolean cancelable = true;
        private View customView;
        private CharSequence[] items;
        private DialogInterface.OnClickListener itemsListener;
        private boolean[] checkedItems;
        private DialogInterface.OnMultiChoiceClickListener multiListener;
        private List<ActionOption> actionOptions;
        private android.widget.ListAdapter listAdapter;
        private DialogInterface.OnClickListener adapterListener;

        private String posLabel;
        private DialogInterface.OnClickListener posListener;
        private String negLabel;
        private DialogInterface.OnClickListener negListener;
        private String neuLabel;
        private DialogInterface.OnClickListener neuListener;

        SheetBuilder(StudioUiTheme t, Context ctx, String title) {
            this.t = t;
            this.ctx = ctx;
            this.title = title;
        }

        public SheetBuilder setTitle(String title) { this.title = title; return this; }
        public SheetBuilder setMessage(CharSequence msg) { this.message = msg != null ? msg.toString() : null; return this; }
        public SheetBuilder setIcon(String iconKey) { this.iconKey = iconKey; return this; }
        public SheetBuilder setDestructive(boolean d) { this.destructive = d; return this; }
        public SheetBuilder setCancelable(boolean c) { this.cancelable = c; return this; }
        public SheetBuilder setView(View v) { this.customView = v; return this; }
        public SheetBuilder setActionOptions(List<ActionOption> opts) { this.actionOptions = opts; return this; }

        public SheetBuilder setItems(CharSequence[] items, DialogInterface.OnClickListener l) {
            this.items = items;
            this.itemsListener = l;
            return this;
        }

        public SheetBuilder setAdapter(android.widget.ListAdapter adapter, DialogInterface.OnClickListener l) {
            this.listAdapter = adapter;
            this.adapterListener = l;
            return this;
        }

        public SheetBuilder setMultiChoiceItems(CharSequence[] items, boolean[] checked, DialogInterface.OnMultiChoiceClickListener l) {
            this.items = items;
            this.checkedItems = checked;
            this.multiListener = l;
            return this;
        }

        public SheetBuilder setPositiveButton(String label, DialogInterface.OnClickListener l) {
            this.posLabel = label;
            this.posListener = l;
            return this;
        }

        public SheetBuilder setNegativeButton(String label, DialogInterface.OnClickListener l) {
            this.negLabel = label;
            this.negListener = l;
            return this;
        }

        public SheetBuilder setNeutralButton(String label, DialogInterface.OnClickListener l) {
            this.neuLabel = label;
            this.neuListener = l;
            return this;
        }

        public StudioDialog create() {
            Context hostCtx = t.themedUiContext(ctx);
            final Dialog dlg = new Dialog(hostCtx, android.R.style.Theme_Translucent_NoTitleBar);
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dlg.setCancelable(cancelable);
            dlg.setCanceledOnTouchOutside(cancelable);
            final StudioDialog handle = new StudioDialog(dlg);

            FrameLayout scrim = new FrameLayout(hostCtx);
            scrim.setBackgroundColor(0x88000000);
            if (cancelable) {
                scrim.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { handle.cancel(); }
                });
            }

            LinearLayout sheet = new LinearLayout(hostCtx);
            sheet.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable sheetBg = new GradientDrawable();
            sheetBg.setColor(t.bgSurfaceAlt);
            float rTop = t.dp(26);
            sheetBg.setCornerRadii(new float[] {rTop, rTop, rTop, rTop, 0f, 0f, 0f, 0f});
            sheetBg.setStroke(Math.max(1, t.dp(0.6f)), t.border);
            sheet.setBackground(sheetBg);
            sheet.setElevation(t.dp(16));
            sheet.setPadding(t.dp(18), t.dp(10), t.dp(18), t.dp(16));
            sheet.setClickable(true);

            // Top Gboard BottomSheet drag handle pill
            View handlePill = new View(hostCtx);
            handlePill.setBackground(t.surfaceDrawable(t.border, 4f, 0, 0f));
            FrameLayout.LayoutParams hplp = new FrameLayout.LayoutParams(t.dp(36), t.dp(4));
            hplp.gravity = Gravity.CENTER_HORIZONTAL;
            hplp.bottomMargin = t.dp(10);
            FrameLayout pillWrap = new FrameLayout(hostCtx);
            pillWrap.addView(handlePill, hplp);
            sheet.addView(pillWrap);

            // Sheet Header
            LinearLayout hdr = new LinearLayout(hostCtx);
            hdr.setOrientation(LinearLayout.HORIZONTAL);
            hdr.setGravity(Gravity.CENTER_VERTICAL);
            if (iconKey != null && !iconKey.isEmpty()) {
                View icBadge = t.iconButton(
                    hostCtx, iconKey, "", 32,
                    destructive ? t.errorBg : t.accentTonalBg,
                    destructive ? t.errorText : t.accentTonalText,
                    0, null
                );
                LinearLayout.LayoutParams iclp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                iclp.rightMargin = t.dp(10);
                hdr.addView(icBadge, iclp);
            }
            TextView titleTv = t.label(hostCtx, title != null ? title : "", 17f, true, destructive ? t.errorText : t.textPrimary);
            titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            hdr.addView(titleTv);

            if (cancelable) {
                hdr.addView(t.iconButton(hostCtx, "close", "X", 28, t.bgSurface, t.textSecondary, t.border, new View.OnClickListener() {
                    @Override public void onClick(View v) { handle.cancel(); }
                }));
            }
            sheet.addView(hdr);

            if (message != null && !message.isEmpty()) {
                TextView msgTv = t.label(hostCtx, message, 13.5f, false, t.textSecondary);
                msgTv.setPadding(0, t.dp(6), 0, t.dp(6));
                sheet.addView(msgTv);
            }

            // Body section (custom view or rich list/options)
            LinearLayout bodyHolder = new LinearLayout(hostCtx);
            bodyHolder.setOrientation(LinearLayout.VERTICAL);

            if (actionOptions != null && !actionOptions.isEmpty()) {
                for (final ActionOption opt : actionOptions) {
                    if (opt == null) continue;
                    LinearLayout row = new LinearLayout(hostCtx);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setBackground(t.interactiveSurface(
                        opt.highlighted ? t.accentTonalBg : t.bgSurface,
                        t.bgKeySelected, 16f, t.border, 0.55f
                    ));
                    row.setPadding(t.dp(12), t.dp(11), t.dp(12), t.dp(11));
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = t.dp(7);

                    if (opt.iconKey != null && !opt.iconKey.isEmpty()) {
                        View ic = t.iconButton(
                            hostCtx, opt.iconKey, "", 32,
                            opt.highlighted ? t.bgPage : t.bgSurfaceAlt,
                            opt.highlighted ? t.accent : t.textPrimary,
                            0, null
                        );
                        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        ilp.rightMargin = t.dp(10);
                        row.addView(ic, ilp);
                    }
                    LinearLayout txt = new LinearLayout(hostCtx);
                    txt.setOrientation(LinearLayout.VERTICAL);
                    txt.addView(t.label(hostCtx, opt.title, 13.5f, true, opt.highlighted ? t.accentTonalText : t.textPrimary));
                    if (opt.subtitle != null && !opt.subtitle.isEmpty()) {
                        txt.addView(t.label(hostCtx, opt.subtitle, 11.5f, false, t.textSecondary));
                    }
                    row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    row.addView(t.makeIcon(hostCtx, "arrow_right", 16, t.textSecondary, ">"));
                    row.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            handle.dismiss();
                            if (opt.onSelect != null) opt.onSelect.run();
                        }
                    });
                    bodyHolder.addView(row, rlp);
                }
            } else if (listAdapter != null) {
                int cnt = listAdapter.getCount();
                Drawable cardBg = t.cloneUiDrawable(hostCtx, "card_expressive_bg");
                for (int i = 0; i < cnt; i++) {
                    final int idx = i;
                    View itemView = listAdapter.getView(i, null, bodyHolder);
                    FrameLayout rowWrap = new FrameLayout(hostCtx);
                    rowWrap.setBackground(cardBg != null && cardBg.getConstantState() != null
                        ? cardBg.getConstantState().newDrawable(hostCtx.getResources(), hostCtx.getTheme()).mutate()
                        : t.interactiveSurface(t.bgSurface, t.bgKeySelected, 14f, t.border, 0.55f));
                    rowWrap.addView(itemView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    rowWrap.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            handle.dismiss();
                            if (adapterListener != null) adapterListener.onClick(handle, idx);
                        }
                    });
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = t.dp(6);
                    bodyHolder.addView(rowWrap, rlp);
                }
            } else if (items != null) {
                for (int i = 0; i < items.length; i++) {
                    final int idx = i;
                    final String itemLbl = items[i] != null ? items[i].toString() : "";
                    if (multiListener != null) {
                        boolean initChk = checkedItems != null && i < checkedItems.length && checkedItems[i];
                        LinearLayout sRow = t.switchRow(hostCtx, itemLbl, null, initChk, new CompoundButton.OnCheckedChangeListener() {
                            @Override public void onCheckedChanged(CompoundButton b, boolean isChecked) {
                                if (checkedItems != null && idx < checkedItems.length) checkedItems[idx] = isChecked;
                                multiListener.onClick(handle, idx, isChecked);
                            }
                        });
                        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        rlp.bottomMargin = t.dp(6);
                        bodyHolder.addView(sRow, rlp);
                    } else {
                        LinearLayout row = new LinearLayout(hostCtx);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        Drawable cardBg = t.cloneUiDrawable(hostCtx, "card_expressive_bg");
                        row.setBackground(cardBg != null ? cardBg : t.interactiveSurface(t.bgSurface, t.bgKeySelected, 14f, t.border, 0.55f));
                        row.setPadding(t.dp(14), t.dp(12), t.dp(14), t.dp(12));
                        row.setMinimumHeight(t.dp(46));
                        TextView tv = t.label(hostCtx, itemLbl, 13.5f, false, t.textPrimary);
                        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        row.addView(tv);
                        row.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                handle.dismiss();
                                if (itemsListener != null) itemsListener.onClick(handle, idx);
                            }
                        });
                        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        rlp.bottomMargin = t.dp(6);
                        bodyHolder.addView(row, rlp);
                    }
                }
            }

            if (customView != null) {
                if (customView.getParent() instanceof ViewGroup) {
                    ((ViewGroup) customView.getParent()).removeView(customView);
                }
                bodyHolder.addView(customView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            if (bodyHolder.getChildCount() > 0) {
                final int maxBodyH = Math.round(hostCtx.getResources().getDisplayMetrics().heightPixels * 0.65f);
                if (customView instanceof ScrollView && bodyHolder.getChildCount() == 1) {
                    bodyHolder.removeView(customView);
                    FrameLayout cap = new FrameLayout(hostCtx) {
                        @Override protected void onMeasure(int wSpec, int hSpec) {
                            super.onMeasure(wSpec, MeasureSpec.makeMeasureSpec(maxBodyH, MeasureSpec.AT_MOST));
                        }
                    };
                    cap.addView(customView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    blp.topMargin = t.dp(6);
                    sheet.addView(cap, blp);
                } else {
                    ScrollView sc = new ScrollView(hostCtx) {
                        @Override protected void onMeasure(int wSpec, int hSpec) {
                            super.onMeasure(wSpec, MeasureSpec.makeMeasureSpec(maxBodyH, MeasureSpec.AT_MOST));
                        }
                    };
                    sc.addView(bodyHolder, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    slp.topMargin = t.dp(6);
                    sheet.addView(sc, slp);
                }
            }

            if (posLabel != null || negLabel != null || neuLabel != null) {
                LinearLayout actions = new LinearLayout(hostCtx);
                actions.setOrientation(LinearLayout.HORIZONTAL);
                actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                alp.topMargin = t.dp(12);

                if (neuLabel != null) {
                    Button nb = t.button(hostCtx, neuLabel, false);
                    nb.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            handle.dismiss();
                            if (neuListener != null) neuListener.onClick(handle, DialogInterface.BUTTON_NEUTRAL);
                        }
                    });
                    LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    nlp.rightMargin = t.dp(8);
                    actions.addView(nb, nlp);
                }
                View spacer = new View(hostCtx);
                actions.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
                if (negLabel != null) {
                    Button nb = t.button(hostCtx, negLabel, false);
                    nb.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            handle.dismiss();
                            if (negListener != null) negListener.onClick(handle, DialogInterface.BUTTON_NEGATIVE);
                        }
                    });
                    LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    nlp.rightMargin = posLabel != null ? t.dp(8) : 0;
                    actions.addView(nb, nlp);
                }
                if (posLabel != null) {
                    Button pb = destructive ? t.buttonDestructive(hostCtx, posLabel) : t.button(hostCtx, posLabel, true);
                    pb.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            handle.dismiss();
                            if (posListener != null) posListener.onClick(handle, DialogInterface.BUTTON_POSITIVE);
                        }
                    });
                    actions.addView(pb);
                }
                sheet.addView(actions, alp);
            }

            int maxSheetW = Math.min(t.dp(560), hostCtx.getResources().getDisplayMetrics().widthPixels);
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(maxSheetW, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            scrim.addView(sheet, slp);
            dlg.setContentView(scrim);

            Window w = dlg.getWindow();
            if (w != null) {
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            return handle;
        }

        public StudioDialog show() {
            StudioDialog d = create();
            d.show();
            return d;
        }
    }
}
