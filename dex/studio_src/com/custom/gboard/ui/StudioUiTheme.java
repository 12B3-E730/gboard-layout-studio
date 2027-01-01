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
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.SeekBar;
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

    // Material 3 Expressive motion curves
    public static final PathInterpolator M3_EMPHASIZED = new PathInterpolator(0.2f, 0f, 0f, 1f);
    public static final OvershootInterpolator M3_SPRING = new OvershootInterpolator(1.05f);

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
    public final boolean dynamicColorActive;
    public final float density;
    public final StudioThemeTokens tokens;
    public boolean devLabels;

    // Studio Material You / Material 3 Surface & Accent Palette (API 34+ semantic -> API 31+ tonal -> DayNightTheme)
    public final int bgSurfaceLowest;
    public final int bgPage;
    public final int bgSurface;
    public final int bgSurfaceContainer;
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
    public final int secondary;
    public final int onSecondary;
    public final int tertiary;
    public final int onTertiary;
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

        // Resolve authentic Material3 Expressive surface & color hierarchy directly from Gboard DayNightTheme
        int defSurfLowest = dark ? 0xFF0E0E11 : 0xFFFFFFFF;
        int defBg = dark ? 0xFF121316 : 0xFFFAF8FD;
        int defSurfLow = dark ? 0xFF1B1C20 : 0xFFF3F2F8;
        int defSurfCont = dark ? 0xFF212227 : 0xFFECEAF3;
        int defSurfHi = dark ? 0xFF2A2B32 : 0xFFE5E3EE;
        int defSurfHighest = dark ? 0xFF34353E : 0xFFDCD9E6;
        int defPrimary = dark ? 0xFFAFC6FF : 0xFF2956B8;
        int defOnPrimary = dark ? 0xFF002D6E : 0xFFFFFFFF;
        int defPrimaryCont = dark ? 0xFF0F439D : 0xFFD9E2FF;
        int defOnPrimaryCont = dark ? 0xFFD9E2FF : 0xFF001945;
        int defSecondary = dark ? 0xFFC0C6DC : 0xFF565E71;
        int defOnSecondary = dark ? 0xFF293042 : 0xFFFFFFFF;
        int defSecCont = dark ? 0xFF3F4759 : 0xFFDAE2F9;
        int defOnSecCont = dark ? 0xFFDAE2F9 : 0xFF131C2B;
        int defTertiary = dark ? 0xFF9CD4B5 : 0xFF2A6A4C;
        int defOnTertiary = dark ? 0xFF003822 : 0xFFFFFFFF;
        int defTertCont = dark ? 0xFF0C5135 : 0xFFB7F1D0;
        int defOnTertCont = dark ? 0xFFB7F1D0 : 0xFF002112;
        int defOnSurface = dark ? 0xFFE4E2E9 : 0xFF1A1B20;
        int defOnSurfaceVar = dark ? 0xFFC5C6D0 : 0xFF45464F;
        int defOutline = dark ? 0xFF45464F : 0xFFC5C6D0;
        int defErrCont = dark ? 0xFF8C1D18 : 0xFFF9DEDC;
        int defOnErrCont = dark ? 0xFFF9DEDC : 0xFF410E0B;

        String mode = dark ? "dark" : "light";
        int dynPrimary = resolveDynamicColor(ctx, "system_primary_" + mode, dark ? "system_accent1_200" : "system_accent1_600", 0);
        this.dynamicColorActive = dynPrimary != 0;

        int fbSurfLowest = resolveM3(resolvedCtx, "colorSurfaceContainerLowest", 0, defSurfLowest);
        int fbBg = resolveM3(resolvedCtx, "colorSurface", android.R.attr.colorBackground, defBg);
        int fbSurfLow = resolveM3(resolvedCtx, "colorSurfaceContainerLow", 0, defSurfLow);
        int fbSurfCont = resolveM3(resolvedCtx, "colorSurfaceContainer", 0, defSurfCont);
        int fbSurfHi = resolveM3(resolvedCtx, "colorSurfaceContainerHigh", 0, defSurfHi);
        int fbSurfHighest = resolveM3(resolvedCtx, "colorSurfaceContainerHighest", 0, defSurfHighest);
        int fbOnSurface = resolveM3(resolvedCtx, "colorOnSurface", android.R.attr.textColorPrimary, defOnSurface);
        int fbOnSurfaceVar = resolveM3(resolvedCtx, "colorOnSurfaceVariant", android.R.attr.textColorSecondary, defOnSurfaceVar);
        int fbPrimary = resolveM3(resolvedCtx, "colorPrimary", android.R.attr.colorAccent, defPrimary);
        int fbOnPrimary = resolveM3(resolvedCtx, "colorOnPrimary", 0, defOnPrimary);
        int fbPrimaryCont = resolveM3(resolvedCtx, "colorPrimaryContainer", 0, defPrimaryCont);
        int fbOnPrimaryCont = resolveM3(resolvedCtx, "colorOnPrimaryContainer", 0, defOnPrimaryCont);
        int fbSecondary = resolveM3(resolvedCtx, "colorSecondary", 0, defSecondary);
        int fbOnSecondary = resolveM3(resolvedCtx, "colorOnSecondary", 0, defOnSecondary);
        int fbTertiary = resolveM3(resolvedCtx, "colorTertiary", 0, defTertiary);
        int fbOnTertiary = resolveM3(resolvedCtx, "colorOnTertiary", 0, defOnTertiary);
        int fbOutline = resolveM3(resolvedCtx, "colorOutlineVariant", 0, defOutline);
        int fbErrCont = resolveM3(resolvedCtx, "colorErrorContainer", 0, defErrCont);
        int fbOnErrCont = resolveM3(resolvedCtx, "colorOnErrorContainer", 0, defOnErrCont);
        int fbTertCont = resolveM3(resolvedCtx, "colorTertiaryContainer", 0, defTertCont);
        int fbOnTertCont = resolveM3(resolvedCtx, "colorOnTertiaryContainer", 0, defOnTertCont);
        int fbSecCont = resolveM3(resolvedCtx, "colorSecondaryContainer", 0, defSecCont);
        int fbOnSecCont = resolveM3(resolvedCtx, "colorOnSecondaryContainer", 0, defOnSecCont);

        if (this.dynamicColorActive) {
            int n1_0 = resolveSysColor(ctx, "system_neutral1_0");
            int n1_10 = resolveSysColor(ctx, "system_neutral1_10");
            int n1_50 = resolveSysColor(ctx, "system_neutral1_50");
            int n1_100 = resolveSysColor(ctx, "system_neutral1_100");
            int n1_700 = resolveSysColor(ctx, "system_neutral1_700");
            int n1_800 = resolveSysColor(ctx, "system_neutral1_800");
            int n1_900 = resolveSysColor(ctx, "system_neutral1_900");
            int n1_1000 = resolveSysColor(ctx, "system_neutral1_1000");

            int api31SurfLowest = dark
                ? (n1_1000 != 0 && n1_900 != 0 ? blendColor(n1_1000, n1_900, 0.40f) : n1_1000)
                : n1_0;
            int api31Bg = dark
                ? (n1_900 != 0 && n1_1000 != 0 ? blendColor(n1_900, n1_1000, 0.40f) : n1_900)
                : (n1_10 != 0 && n1_50 != 0 ? blendColor(n1_10, n1_50, 0.25f) : n1_10);
            int api31SurfLow = dark ? n1_900 : n1_50;
            int api31SurfCont = dark
                ? (n1_900 != 0 && n1_800 != 0 ? blendColor(n1_900, n1_800, 0.20f) : n1_900)
                : (n1_50 != 0 && n1_100 != 0 ? blendColor(n1_50, n1_100, 0.20f) : n1_50);
            int api31SurfHi = dark
                ? (n1_900 != 0 && n1_800 != 0 ? blendColor(n1_900, n1_800, 0.70f) : n1_800)
                : (n1_50 != 0 && n1_100 != 0 ? blendColor(n1_50, n1_100, 0.60f) : n1_100);
            int api31SurfHighest = dark
                ? (n1_800 != 0 && n1_700 != 0 ? blendColor(n1_800, n1_700, 0.20f) : n1_800)
                : n1_100;

            this.bgSurfaceLowest = resolveDynamicColor(ctx, "system_surface_container_lowest_" + mode, api31SurfLowest, fbSurfLowest);
            this.bgPage = resolveDynamicColor(ctx, "system_surface_" + mode, api31Bg, fbBg);
            this.bgSurface = resolveDynamicColor(ctx, "system_surface_container_low_" + mode, api31SurfLow, fbSurfLow);
            this.bgSurfaceContainer = resolveDynamicColor(ctx, "system_surface_container_" + mode, api31SurfCont, fbSurfCont);
            this.bgSurfaceAlt = resolveDynamicColor(ctx, "system_surface_container_high_" + mode, api31SurfHi, fbSurfHi);
            this.bgSurfaceHighest = resolveDynamicColor(ctx, "system_surface_container_highest_" + mode, api31SurfHighest, fbSurfHighest);
            this.textPrimary = resolveDynamicColor(ctx, "system_on_surface_" + mode, dark ? "system_neutral1_100" : "system_neutral1_900", fbOnSurface);
            this.textSecondary = resolveDynamicColor(ctx, "system_on_surface_variant_" + mode, dark ? "system_neutral2_200" : "system_neutral2_700", fbOnSurfaceVar);
            this.accent = dynPrimary;
            this.onAccent = resolveDynamicColor(ctx, "system_on_primary_" + mode, dark ? "system_accent1_800" : "system_accent1_0", fbOnPrimary);
            this.accentTonalBg = resolveDynamicColor(ctx, "system_primary_container_" + mode, dark ? "system_accent1_700" : "system_accent1_100", fbPrimaryCont);
            this.accentTonalText = resolveDynamicColor(ctx, "system_on_primary_container_" + mode, dark ? "system_accent1_100" : "system_accent1_900", fbOnPrimaryCont);
            this.secondary = resolveDynamicColor(ctx, "system_secondary_" + mode, dark ? "system_accent2_200" : "system_accent2_600", fbSecondary);
            this.onSecondary = resolveDynamicColor(ctx, "system_on_secondary_" + mode, dark ? "system_accent2_800" : "system_accent2_0", fbOnSecondary);
            this.warnBg = resolveDynamicColor(ctx, "system_secondary_container_" + mode, dark ? "system_accent2_700" : "system_accent2_100", fbSecCont);
            this.warnText = resolveDynamicColor(ctx, "system_on_secondary_container_" + mode, dark ? "system_accent2_100" : "system_accent2_900", fbOnSecCont);
            this.tertiary = resolveDynamicColor(ctx, "system_tertiary_" + mode, dark ? "system_accent3_200" : "system_accent3_600", fbTertiary);
            this.onTertiary = resolveDynamicColor(ctx, "system_on_tertiary_" + mode, dark ? "system_accent3_800" : "system_accent3_0", fbOnTertiary);
            this.okBg = resolveDynamicColor(ctx, "system_tertiary_container_" + mode, dark ? "system_accent3_700" : "system_accent3_100", fbTertCont);
            this.okText = resolveDynamicColor(ctx, "system_on_tertiary_container_" + mode, dark ? "system_accent3_100" : "system_accent3_900", fbOnTertCont);
            this.border = resolveDynamicColor(ctx, "system_outline_variant_" + mode, dark ? "system_neutral2_700" : "system_neutral2_200", fbOutline);
            this.errorBg = resolveDynamicColor(ctx, "system_error_container_" + mode, 0, fbErrCont);
            this.errorText = resolveDynamicColor(ctx, "system_on_error_container_" + mode, 0, fbOnErrCont);
            this.rippleOverlay = withAlpha(this.textPrimary, dark ? 0x26 : 0x18);
        } else {
            this.bgSurfaceLowest = fbSurfLowest;
            this.bgPage = fbBg;
            this.bgSurface = fbSurfLow;
            this.bgSurfaceContainer = fbSurfCont;
            this.bgSurfaceAlt = fbSurfHi;
            this.bgSurfaceHighest = fbSurfHighest;
            this.textPrimary = fbOnSurface;
            this.textSecondary = fbOnSurfaceVar;
            this.accent = fbPrimary;
            this.onAccent = fbOnPrimary;
            this.accentTonalBg = fbPrimaryCont;
            this.accentTonalText = fbOnPrimaryCont;
            this.secondary = fbSecondary;
            this.onSecondary = fbOnSecondary;
            this.tertiary = fbTertiary;
            this.onTertiary = fbOnTertiary;
            this.border = fbOutline;
            this.errorBg = fbErrCont;
            this.errorText = fbOnErrCont;
            this.okBg = fbTertCont;
            this.okText = fbOnTertCont;
            this.warnBg = fbSecCont;
            this.warnText = fbOnSecCont;

            int ctrlHighlight = resolveThemeColor(resolvedCtx, android.R.attr.colorControlHighlight, 0);
            this.rippleOverlay = ctrlHighlight != 0 ? ctrlHighlight : (dark ? 0x28FFFFFF : 0x1A000000);
        }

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

    private static int resolveSysColor(Context ctx, String name) {
        if (ctx == null || name == null || name.isEmpty() || Build.VERSION.SDK_INT < 31) return 0;
        try {
            int id = ctx.getResources().getIdentifier(name, "color", "android");
            if (id != 0) return ctx.getColor(id);
        } catch (Throwable ignored) {}
        return 0;
    }

    private static int resolveDynamicColor(Context ctx, String api34Name, String api31Name, int fallback) {
        if (Build.VERSION.SDK_INT >= 34 && api34Name != null && !api34Name.isEmpty()) {
            int c = resolveSysColor(ctx, api34Name);
            if (c != 0) return c;
        }
        if (Build.VERSION.SDK_INT >= 31 && api31Name != null && !api31Name.isEmpty()) {
            int c = resolveSysColor(ctx, api31Name);
            if (c != 0) return c;
        }
        return fallback;
    }

    private static int resolveDynamicColor(Context ctx, String api34Name, int api31Color, int fallback) {
        if (Build.VERSION.SDK_INT >= 34 && api34Name != null && !api34Name.isEmpty()) {
            int c = resolveSysColor(ctx, api34Name);
            if (c != 0) return c;
        }
        if (Build.VERSION.SDK_INT >= 31 && api31Color != 0) {
            return api31Color;
        }
        return fallback;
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

    public static int withAlpha(int color, int alpha) {
        int clamped = Math.max(0, Math.min(255, alpha));
        return (color & 0x00FFFFFF) | (clamped << 24);
    }

    public static Typeface expressiveTypeface(int weight) {
        if (Build.VERSION.SDK_INT >= 28) {
            return Typeface.create(Typeface.SANS_SERIF, weight, false);
        }
        return weight >= 600 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
    }

    public static void applyHeadline(TextView tv, float sp) {
        if (tv == null) return;
        tv.setTextSize(sp);
        tv.setTypeface(expressiveTypeface(700));
        tv.setLetterSpacing(-0.02f);
    }

    public static void applyTitle(TextView tv, float sp) {
        if (tv == null) return;
        tv.setTextSize(sp);
        tv.setTypeface(expressiveTypeface(600));
        tv.setLetterSpacing(-0.01f);
    }

    public static void applyLabel(TextView tv, float sp, boolean active) {
        if (tv == null) return;
        tv.setTextSize(sp);
        tv.setTypeface(expressiveTypeface(active ? 600 : 500));
        tv.setLetterSpacing(0.01f);
    }

    public static void applyExpressivePress(View v) {
        if (v == null) return;
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent ev) {
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    view.animate().cancel();
                    view.animate().scaleX(0.955f).scaleY(0.955f)
                        .setDuration(80L).setInterpolator(M3_EMPHASIZED).start();
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    view.animate().cancel();
                    view.animate().scaleX(1f).scaleY(1f)
                        .setDuration(220L).setInterpolator(M3_SPRING).start();
                }
                return false;
            }
        });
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

    public Drawable pillSurface(int fillColor, int pressedColor, int strokeColor, float strokeDp) {
        return interactiveSurface(fillColor, pressedColor, 999f, strokeColor, strokeDp);
    }

    public Drawable connectedShape(int fillColor, int pressedColor, boolean first, boolean last, int strokeColor, float strokeDp) {
        float outer = dp(24f);
        float inner = dp(8f);
        float tl = first ? outer : inner;
        float bl = first ? outer : inner;
        float tr = last ? outer : inner;
        float br = last ? outer : inner;
        float[] radii = new float[] {tl, tl, tr, tr, br, br, bl, bl};
        GradientDrawable base = new GradientDrawable();
        base.setColor(fillColor);
        base.setCornerRadii(radii);
        if (strokeDp > 0f && strokeColor != 0) {
            base.setStroke(Math.max(1, dp(strokeDp)), strokeColor);
        }
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadii(radii);
        int rc = (pressedColor != 0 && fillColor != 0)
            ? ((rippleOverlay & 0xFF000000) | (pressedColor & 0x00FFFFFF))
            : rippleOverlay;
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
        box.setBackground(surfaceDrawable(bgSurface, 24f, withAlpha(border, 0x2E), 0.5f));
        box.setElevation(dp(1.5f));
        int p = dp(paddingDp);
        box.setPadding(p, p, p, p);
        return box;
    }

    public LinearLayout segmentedTrack(Context ctx) {
        LinearLayout track = new LinearLayout(ctx);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setGravity(Gravity.CENTER_VERTICAL);
        track.setBackground(surfaceDrawable(bgSurfaceAlt, 28f, withAlpha(border, 0x24), 0.5f));
        int p = dp(4);
        track.setPadding(p, p, p, p);
        return track;
    }

    public TextView segmentedTab(Context ctx, String iconKey, String text, boolean active, final View.OnClickListener clk) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        applyLabel(tv, 12.5f, active);
        int fg = active ? accentTonalText : textSecondary;
        tv.setTextColor(fg);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(active
            ? interactiveSurface(accentTonalBg, bgKeySelected, 22f, 0, 0f)
            : interactiveSurface(Color.TRANSPARENT, bgKeySelected, 22f, 0, 0f));
        if (iconKey != null && !iconKey.isEmpty()) {
            Drawable d = nativeIcon(ctx, iconKey, fg);
            if (d != null) {
                int s = dp(15);
                d.setBounds(0, 0, s, s);
                tv.setCompoundDrawablesRelative(d, null, null, null);
                tv.setCompoundDrawablePadding(dp(5));
            }
        }
        tv.setPadding(dp(12), dp(9), dp(12), dp(9));
        tv.setMinimumHeight(dp(38));
        applyExpressivePress(tv);
        if (clk != null) {
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    v.animate().cancel();
                    v.setScaleX(0.94f);
                    v.animate().scaleX(1f).setDuration(220L).setInterpolator(M3_SPRING).start();
                    clk.onClick(v);
                }
            });
        }
        return tv;
    }

    public LinearLayout segmentedDotTab(
        Context ctx, String text, boolean active, boolean showDot, int dotColor, final View.OnClickListener clk
    ) {
        LinearLayout pill = new LinearLayout(ctx);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(active
            ? interactiveSurface(accentTonalBg, bgKeySelected, 22f, 0, 0f)
            : interactiveSurface(Color.TRANSPARENT, bgKeySelected, 22f, 0, 0f));
        pill.setPadding(dp(12), dp(8), dp(12), dp(8));
        pill.setMinimumHeight(dp(38));

        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setSingleLine(true);
        applyLabel(tv, 12.5f, active);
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
        applyExpressivePress(pill);
        if (clk != null) {
            pill.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    v.animate().cancel();
                    v.setScaleX(0.94f);
                    v.animate().scaleX(1f).setDuration(220L).setInterpolator(M3_SPRING).start();
                    clk.onClick(v);
                }
            });
        }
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
        LinearLayout wrap = card(ctx, 14);
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackground(interactiveSurface(Color.TRANSPARENT, bgKeySelected, 16f, 0, 0f));
        header.setPadding(dp(4), dp(4), dp(4), dp(4));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView titleTv = new TextView(ctx);
        titleTv.setText(title);
        titleTv.setTextColor(textPrimary);
        applyTitle(titleTv, 14.5f);
        textCol.addView(titleTv);
        if (summary != null && !summary.isEmpty()) {
            TextView sub = label(ctx, summary, 11.5f, false, textSecondary);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            textCol.addView(sub);
        }
        header.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final ImageView chevron = makeIcon(ctx, "expand_more", 20, textSecondary, "v");
        chevron.setRotation(startExpanded ? 180f : 0f);
        header.addView(chevron, new LinearLayout.LayoutParams(dp(24), dp(24)));

        final boolean[] expanded = new boolean[] {startExpanded};
        bodyView.setVisibility(startExpanded ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = dp(10);

        header.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                expanded[0] = !expanded[0];
                chevron.animate().cancel();
                chevron.animate()
                    .rotation(expanded[0] ? 180f : 0f)
                    .setDuration(220L)
                    .setInterpolator(M3_EMPHASIZED)
                    .start();
                bodyView.animate().cancel();
                if (expanded[0]) {
                    bodyView.setAlpha(0f);
                    bodyView.setTranslationY(-dp(6));
                    bodyView.setVisibility(View.VISIBLE);
                    bodyView.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(220L)
                        .setInterpolator(M3_EMPHASIZED)
                        .start();
                } else {
                    bodyView.setAlpha(1f);
                    bodyView.setTranslationY(0f);
                    bodyView.setVisibility(View.GONE);
                }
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
        tv.setTypeface(expressiveTypeface(700));
        tv.setLetterSpacing(0.01f);
        tv.setTextColor(accent);
        tv.setPadding(0, dp(2), 0, dp(4));
        return tv;
    }

    public TextView label(Context ctx, String text, float sp, boolean bold, int color) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(sp);
        if (bold) {
            tv.setTypeface(expressiveTypeface(sp >= 16f ? 700 : 600));
            if (sp >= 15f) tv.setLetterSpacing(-0.01f);
        } else {
            tv.setTypeface(expressiveTypeface(400));
        }
        tv.setTextColor(color);
        return tv;
    }

    public TextView badge(Context ctx, String text, int fillColor, int textColor) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(10.5f);
        tv.setTypeface(expressiveTypeface(600));
        tv.setLetterSpacing(0.02f);
        tv.setTextColor(textColor);
        tv.setBackground(surfaceDrawable(fillColor, 999f, 0, 0f));
        tv.setPadding(dp(9), dp(3f), dp(9), dp(3f));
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
        visualBox.setBackground(pillSurface(bgColor, bgKeySelected, strokeColor != 0 ? withAlpha(strokeColor, 0x3A) : 0, strokeColor != 0 ? 0.5f : 0f));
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
            tv.setTypeface(expressiveTypeface(600));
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

        if (clk != null) {
            hitWrapper.setOnClickListener(clk);
            applyExpressivePress(hitWrapper);
        }
        return hitWrapper;
    }

    /** Creates an interactive switch styled with Material You colors on API 31+ or Gboard's MaterialSwitch otherwise. */
    public CompoundButton createSwitch(Context ctx, boolean checked) {
        CompoundButton sw = null;
        if (!dynamicColorActive && tokens != null) {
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
            Switch nativeSw = new Switch(ctx);
            styleMaterialSwitch(nativeSw);
            sw = nativeSw;
        } else if (sw instanceof Switch) {
            styleMaterialSwitch((Switch) sw);
        }
        sw.setChecked(checked);
        sw.setClickable(true);
        sw.setFocusable(false);
        return sw;
    }

    private void styleMaterialSwitch(Switch sw) {
        if (sw == null) return;
        sw.setShowText(false);
        sw.setSplitTrack(false);
        sw.setSwitchMinWidth(dp(52));
        sw.setTrackTintList(null);
        sw.setThumbTintList(null);

        GradientDrawable trackOn = new GradientDrawable();
        trackOn.setShape(GradientDrawable.RECTANGLE);
        trackOn.setCornerRadius(dp(16));
        trackOn.setColor(accent);
        trackOn.setSize(dp(52), dp(32));

        GradientDrawable trackOff = new GradientDrawable();
        trackOff.setShape(GradientDrawable.RECTANGLE);
        trackOff.setCornerRadius(dp(16));
        trackOff.setColor(bgSurfaceHighest);
        trackOff.setStroke(Math.max(1, dp(1.5f)), withAlpha(textSecondary, 0x99));
        trackOff.setSize(dp(52), dp(32));

        StateListDrawable track = new StateListDrawable();
        track.addState(new int[] { android.R.attr.state_checked }, trackOn);
        track.addState(new int[0], trackOff);
        sw.setTrackDrawable(track);

        GradientDrawable thumbOnShape = new GradientDrawable();
        thumbOnShape.setShape(GradientDrawable.OVAL);
        thumbOnShape.setColor(onAccent);
        thumbOnShape.setSize(dp(24), dp(24));
        InsetDrawable thumbOn = new InsetDrawable(thumbOnShape, dp(4));

        GradientDrawable thumbOffShape = new GradientDrawable();
        thumbOffShape.setShape(GradientDrawable.OVAL);
        thumbOffShape.setColor(textSecondary);
        thumbOffShape.setSize(dp(16), dp(16));
        InsetDrawable thumbOff = new InsetDrawable(thumbOffShape, dp(8));

        StateListDrawable thumb = new StateListDrawable();
        thumb.addState(new int[] { android.R.attr.state_checked }, thumbOn);
        thumb.addState(new int[0], thumbOff);
        sw.setThumbDrawable(thumb);
    }

    public void styleSeekBar(SeekBar sb) {
        if (sb == null) return;
        ColorStateList accentList = ColorStateList.valueOf(accent);
        ColorStateList trackBgList = ColorStateList.valueOf(bgSurfaceHighest);
        sb.setProgressTintList(accentList);
        sb.setThumbTintList(accentList);
        sb.setProgressBackgroundTintList(trackBgList);
    }

    /** Builds a full-width M3 Expressive switch container row backed by MaterialSwitch. */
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
        row.setBackground(interactiveSurface(bgSurfaceAlt, bgKeySelected, 22f, 0, 0f));
        row.setPadding(dp(16), dp(12), dp(14), dp(12));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView titleTv = new TextView(ctx);
        titleTv.setText(title);
        titleTv.setTextColor(textPrimary);
        applyTitle(titleTv, 13.5f);
        textCol.addView(titleTv);
        if (subtitle != null && !subtitle.isEmpty()) {
            textCol.addView(label(ctx, subtitle, 11.5f, false, textSecondary));
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final CompoundButton sw = createSwitch(ctx, checked);
        sw.setOnCheckedChangeListener(listener);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        slp.leftMargin = dp(12);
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
        int bg = t.dark ? t.bgSurfaceHighest : blendColor(t.textPrimary, t.bgPage, 0.08f);
        int fg = t.dark ? t.textPrimary : t.bgSurfaceLowest;
        bar.setBackground(t.surfaceDrawable(bg, 24f, withAlpha(t.border, 0x33), 0.5f));
        bar.setElevation(t.dp(10));
        bar.setPadding(t.dp(10), t.dp(10), t.dp(18), t.dp(10));

        FrameLayout checkBadge = new FrameLayout(host.getContext());
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(t.okBg);
        checkBadge.setBackground(badgeBg);
        ImageView icon = t.makeIcon(host.getContext(), "check", 15, t.okText, "*");
        FrameLayout.LayoutParams icLp = new FrameLayout.LayoutParams(t.dp(15), t.dp(15));
        icLp.gravity = Gravity.CENTER;
        checkBadge.addView(icon, icLp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(t.dp(26), t.dp(26));
        blp.rightMargin = t.dp(11);
        bar.addView(checkBadge, blp);

        TextView msgTv = new TextView(host.getContext());
        msgTv.setText(message);
        msgTv.setTextColor(fg);
        applyLabel(msgTv, 13f, true);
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
        lp.leftMargin = t.dp(16);
        lp.rightMargin = t.dp(16);
        lp.bottomMargin = t.dp(20);

        bar.setAlpha(0f);
        bar.setScaleX(0.94f);
        bar.setScaleY(0.94f);
        bar.setTranslationY(t.dp(24));
        host.addView(bar, lp);
        bar.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(260L)
            .setInterpolator(M3_SPRING)
            .start();
        bar.postDelayed(new Runnable() {
            @Override public void run() {
                if (targetBar.getParent() == targetHost) {
                    targetBar.animate()
                        .alpha(0f)
                        .scaleX(0.96f)
                        .scaleY(0.96f)
                        .translationY(t.dp(14))
                        .setDuration(180L)
                        .setInterpolator(M3_EMPHASIZED)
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
        applyLabel(b, 13.5f, true);
        int fill = destructive ? errorBg : (primary ? accent : accentTonalBg);
        int pressed = destructive ? errorText : bgKeySelected;
        int fg = destructive ? errorText : (primary ? onAccent : accentTonalText);
        b.setTextColor(fg);
        b.setBackground(pillSurface(fill, pressed, 0, 0f));
        b.setPadding(dp(18), dp(10), dp(18), dp(10));
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setMinWidth(0);
        b.setElevation(primary && !destructive ? dp(1f) : 0f);
        applyExpressivePress(b);
        return b;
    }

    public TextView pillButton(Context ctx, String text, boolean active) {
        return actionChip(ctx, null, text, active, null);
    }

    public TextView actionChip(Context ctx, String iconKey, String text, boolean active, View.OnClickListener clk) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        applyLabel(tv, 12.5f, active);
        int fg = active ? onAccent : textPrimary;
        tv.setTextColor(fg);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(pillSurface(
            active ? accent : bgSurfaceAlt,
            bgKeySelected,
            active ? 0 : withAlpha(border, 0x33),
            active ? 0f : 0.5f
        ));
        if (iconKey != null && !iconKey.isEmpty()) {
            Drawable d = nativeIcon(ctx, iconKey, fg);
            if (d != null) {
                int s = dp(16);
                d.setBounds(0, 0, s, s);
                tv.setCompoundDrawablesRelative(d, null, null, null);
                tv.setCompoundDrawablePadding(dp(5));
            }
        }
        tv.setPadding(dp(14), dp(8), dp(14), dp(8));
        tv.setMinimumHeight(dp(36));
        applyExpressivePress(tv);
        if (clk != null) tv.setOnClickListener(clk);
        return tv;
    }

    public EditText editText(Context ctx, String hint, String value, boolean singleLine) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setText(value != null ? value : "");
        et.setSingleLine(singleLine);
        et.setTextSize(13.5f);
        et.setTypeface(expressiveTypeface(400));
        et.setTextColor(textPrimary);
        et.setHintTextColor(textSecondary);
        et.setBackground(surfaceDrawable(bgSurfaceAlt, 18f, withAlpha(border, 0x40), 0.5f));
        et.setPadding(dp(14), dp(11), dp(14), dp(11));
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
        card.setBackground(surfaceDrawable(bgSurfaceHighest, 24f, withAlpha(border, 0x33), 0.5f));
        card.setElevation(dp(12));
        int p = dp(8);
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

        final PopupWindow pw = new PopupWindow(card, dp(244), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(12));

        for (final MenuOption opt : options) {
            if (opt == null) continue;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(interactiveSurface(
                opt.checked ? accentTonalBg : Color.TRANSPARENT,
                bgKeySelected, 16f, 0, 0f
            ));
            row.setPadding(dp(14), dp(11), dp(14), dp(11));
            row.setMinimumHeight(dp(46));

            int fg = opt.destructive ? errorText : (opt.checked ? accentTonalText : textPrimary);
            int icTint = opt.destructive ? errorText : (opt.checked ? accentTonalText : textSecondary);
            if (opt.iconKey != null && !opt.iconKey.isEmpty()) {
                ImageView iv = makeIcon(ctx, opt.iconKey, 18, icTint, "");
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(18), dp(18));
                ilp.rightMargin = dp(12);
                row.addView(iv, ilp);
            }
            TextView tv = new TextView(ctx);
            tv.setText(opt.title);
            tv.setTextColor(fg);
            applyLabel(tv, 13.5f, opt.checked || opt.destructive);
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
            final View scrimBackdrop = new View(hostCtx);
            scrimBackdrop.setBackgroundColor(0x88000000);
            scrim.addView(scrimBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (cancelable) {
                scrimBackdrop.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { handle.cancel(); }
                });
            }

            final LinearLayout sheet = new LinearLayout(hostCtx);
            sheet.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable sheetBg = new GradientDrawable();
            sheetBg.setColor(t.bgSurfaceAlt);
            float rTop = t.dp(30);
            sheetBg.setCornerRadii(new float[] {rTop, rTop, rTop, rTop, 0f, 0f, 0f, 0f});
            sheetBg.setStroke(Math.max(1, t.dp(0.5f)), withAlpha(t.border, 0x28));
            sheet.setBackground(sheetBg);
            sheet.setElevation(t.dp(18));
            sheet.setPadding(t.dp(20), t.dp(12), t.dp(20), t.dp(18));
            sheet.setClickable(true);

            // Top M3 Expressive BottomSheet drag handle pill
            View handlePill = new View(hostCtx);
            handlePill.setBackground(t.surfaceDrawable(withAlpha(t.textSecondary, 0x55), 999f, 0, 0f));
            FrameLayout.LayoutParams hplp = new FrameLayout.LayoutParams(t.dp(40), t.dp(4));
            hplp.gravity = Gravity.CENTER_HORIZONTAL;
            hplp.bottomMargin = t.dp(14);
            FrameLayout pillWrap = new FrameLayout(hostCtx);
            pillWrap.addView(handlePill, hplp);
            sheet.addView(pillWrap);

            // Sheet Header
            LinearLayout hdr = new LinearLayout(hostCtx);
            hdr.setOrientation(LinearLayout.HORIZONTAL);
            hdr.setGravity(Gravity.CENTER_VERTICAL);
            if (iconKey != null && !iconKey.isEmpty()) {
                View icBadge = t.iconButton(
                    hostCtx, iconKey, "", 40,
                    destructive ? t.errorBg : t.accentTonalBg,
                    destructive ? t.errorText : t.accentTonalText,
                    0, null
                );
                LinearLayout.LayoutParams iclp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                iclp.rightMargin = t.dp(12);
                hdr.addView(icBadge, iclp);
            }
            TextView titleTv = new TextView(hostCtx);
            titleTv.setText(title != null ? title : "");
            titleTv.setTextColor(destructive ? t.errorText : t.textPrimary);
            applyHeadline(titleTv, 18.5f);
            titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            hdr.addView(titleTv);

            if (cancelable) {
                hdr.addView(t.iconButton(hostCtx, "close", "X", 32, t.bgSurface, t.textSecondary, 0, new View.OnClickListener() {
                    @Override public void onClick(View v) { handle.cancel(); }
                }));
            }
            sheet.addView(hdr);

            if (message != null && !message.isEmpty()) {
                TextView msgTv = t.label(hostCtx, message, 13.5f, false, t.textSecondary);
                msgTv.setPadding(0, t.dp(8), 0, t.dp(8));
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
                        t.bgKeySelected, 20f, 0, 0f
                    ));
                    row.setPadding(t.dp(14), t.dp(12), t.dp(14), t.dp(12));
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = t.dp(8);

                    if (opt.iconKey != null && !opt.iconKey.isEmpty()) {
                        View ic = t.iconButton(
                            hostCtx, opt.iconKey, "", 40,
                            opt.highlighted ? t.bgPage : t.bgSurfaceAlt,
                            opt.highlighted ? t.accent : t.textPrimary,
                            0, null
                        );
                        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        ilp.rightMargin = t.dp(12);
                        row.addView(ic, ilp);
                    }
                    LinearLayout txt = new LinearLayout(hostCtx);
                    txt.setOrientation(LinearLayout.VERTICAL);
                    TextView optTitle = new TextView(hostCtx);
                    optTitle.setText(opt.title);
                    optTitle.setTextColor(opt.highlighted ? t.accentTonalText : t.textPrimary);
                    applyTitle(optTitle, 14f);
                    txt.addView(optTitle);
                    if (opt.subtitle != null && !opt.subtitle.isEmpty()) {
                        txt.addView(t.label(hostCtx, opt.subtitle, 11.5f, false, t.textSecondary));
                    }
                    row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    row.addView(t.makeIcon(hostCtx, "arrow_right", 16, t.textSecondary, ">"));
                    applyExpressivePress(row);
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
                for (int i = 0; i < cnt; i++) {
                    final int idx = i;
                    View itemView = listAdapter.getView(i, null, bodyHolder);
                    FrameLayout rowWrap = new FrameLayout(hostCtx);
                    rowWrap.setBackground(t.interactiveSurface(t.bgSurface, t.bgKeySelected, 20f, 0, 0f));
                    rowWrap.addView(itemView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    rowWrap.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            handle.dismiss();
                            if (adapterListener != null) adapterListener.onClick(handle, idx);
                        }
                    });
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = t.dp(7);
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
                        rlp.bottomMargin = t.dp(7);
                        bodyHolder.addView(sRow, rlp);
                    } else {
                        LinearLayout row = new LinearLayout(hostCtx);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setBackground(t.interactiveSurface(t.bgSurface, t.bgKeySelected, 20f, 0, 0f));
                        row.setPadding(t.dp(16), t.dp(13), t.dp(16), t.dp(13));
                        row.setMinimumHeight(t.dp(48));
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
                        rlp.bottomMargin = t.dp(7);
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

            scrimBackdrop.setAlpha(0f);
            sheet.setAlpha(0f);
            sheet.setTranslationY(t.dp(56));
            dlg.setOnShowListener(new DialogInterface.OnShowListener() {
                @Override public void onShow(DialogInterface d) {
                    scrimBackdrop.animate().cancel();
                    sheet.animate().cancel();
                    scrimBackdrop.animate().alpha(1f).setDuration(220L).setInterpolator(M3_EMPHASIZED).start();
                    sheet.animate().alpha(1f).translationY(0f).setDuration(300L).setInterpolator(M3_EMPHASIZED).start();
                }
            });

            Window w = dlg.getWindow();
            if (w != null) {
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                try {
                    w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                    w.setStatusBarColor(Color.TRANSPARENT);
                    w.setNavigationBarColor(t.bgSurfaceAlt);
                    if (Build.VERSION.SDK_INT >= 30) {
                        android.view.WindowInsetsController ic = w.getInsetsController();
                        if (ic != null) {
                            int navMask = android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                            ic.setSystemBarsAppearance(t.dark ? 0 : navMask, navMask);
                        }
                    } else {
                        View decor = w.getDecorView();
                        if (decor != null) {
                            int flags = decor.getSystemUiVisibility();
                            int lightNav = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                            flags = t.dark ? (flags & ~lightNav) : (flags | lightNav);
                            decor.setSystemUiVisibility(flags);
                        }
                    }
                } catch (Throwable ignored) {}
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
