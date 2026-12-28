package com.custom.gboard;

import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioRuntimeCompiler.CompiledRuntime;
import com.custom.gboard.StudioStore.EditorMatch;
import com.custom.gboard.StudioStore.StudioIndex;
import com.custom.gboard.ui.StudioUiTheme;
import com.google.android.libraries.inputmethod.metadata.ImeDef;
import com.google.android.libraries.inputmethod.metadata.KeyMappingDef;
import com.google.android.libraries.inputmethod.metadata.KeyboardDef;
import com.google.android.libraries.inputmethod.metadata.KeyboardViewDef;
import com.google.android.libraries.inputmethod.widgets.SoftKeyboardView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class StudioKeyboardController {

    public interface LiveEventObserver {
        void onKeyboardEvent(String slotVariant, String layoutName, String action, int keyCode, String data, String activeMode, String contextText);
    }

    private static final String TAG_QUICK_BAR = "gl_studio_quick_bar";
    private static volatile WeakReference<LiveEventObserver> sLiveObserver;
    private static final int MAX_ERROR_HISTORY = 16;
    private static volatile String sFirstError = "";
    private static volatile String sLastError = "";
    private static final java.util.ArrayDeque<String> sErrorHistory = new java.util.ArrayDeque<>();
    private static final Map<KeyboardDef, WeakReference<CompiledRuntime>> sCompiledCache =
        Collections.synchronizedMap(new java.util.WeakHashMap<KeyboardDef, WeakReference<CompiledRuntime>>());
    private static final Map<KeyboardDef, KeyboardDef> sTemplateByDef =
        Collections.synchronizedMap(new java.util.WeakHashMap<KeyboardDef, KeyboardDef>());
    private static final Map<String, KeyboardDef> sTemplateByVariant =
        Collections.synchronizedMap(new HashMap<String, KeyboardDef>());

    public static String getLastError() {
        return sLastError;
    }

    public static String getRecentErrors() {
        synchronized (sErrorHistory) {
            if (sErrorHistory.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            if (!sFirstError.isEmpty()) {
                sb.append("[first] ").append(sFirstError).append('\n');
            }
            for (String e : sErrorHistory) {
                sb.append(e).append('\n');
            }
            return sb.toString().trim();
        }
    }

    private static void recordError(String where, Throwable t) {
        if (t instanceof VirtualMachineError) {
            throw (VirtualMachineError) t;
        }
        String msg = where + ": " + t.getClass().getSimpleName()
            + (t.getMessage() != null ? (": " + t.getMessage()) : "");
        sLastError = msg;
        synchronized (sErrorHistory) {
            if (sFirstError.isEmpty()) {
                sFirstError = msg;
            }
            if (sErrorHistory.size() >= MAX_ERROR_HISTORY) {
                sErrorHistory.removeFirst();
            }
            sErrorHistory.addLast(msg);
        }
        try {
            Log.e("GboardStudio", msg, t);
        } catch (Throwable ignored) {}
    }

    private final Context ctx;
    private final StudioHostedKeyboard kb;
    private final ImeDef imeDef;
    private final String slotVariant;
    private final StudioThemeTokens tokens;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private KeyboardDef templateKeyboardDef;
    private KeyboardDef activeKeyboardDef;
    private CompiledRuntime compiled;
    private int loadedRevision;
    private String loadedLayoutId = "";
    private String loadedAutoSignature = "";
    private String manualEditorOverrideId = "";
    private int pendingReloadViewId = 0;

    private String activeMode = "";
    private String contextText = "";
    private String preEventLiveContext = null;
    private SoftKeyboardView attachedBodyView;
    private Runnable pendingFontResync;
    private PopupWindow activePickerWindow;
    private int pickerTab = 0; // 0=All, 1=Pinned, 2=Recent
    private EditorInfo modifiedEditorInfo;
    private int savedInputType;
    private boolean inputTypeModified;

    public static void setLiveObserver(LiveEventObserver observer) {
        sLiveObserver = observer != null ? new WeakReference<>(observer) : null;
    }

    private static String resolveSlotVariant(ImeDef imeDef) {
        if (imeDef != null && imeDef.i != null && imeDef.i.d != null && !imeDef.i.d.isEmpty()) {
            return imeDef.i.d;
        }
        return "gl_studio_prime";
    }

    private static boolean isPrimeKeyboardType(String keyboardType) {
        if (keyboardType == null || keyboardType.isEmpty()) return true;
        return "PRIME".equalsIgnoreCase(keyboardType);
    }

    private static int resolveDefaultBodyViewId(
        StudioHostedKeyboard kb,
        StudioThemeTokens tokens,
        KeyboardViewDef bodyTpl
    ) {
        if (kb != null) {
            try {
                int id = kb.getDefaultBodyViewId();
                if (id != 0) return id;
            } catch (Throwable ignored) {}
        }
        if (tokens != null && tokens.defaultBodyViewId != 0) return tokens.defaultBodyViewId;
        if (bodyTpl != null && bodyTpl.b != 0) return bodyTpl.b;
        return tokens != null ? tokens.viewAId : 0;
    }

    private static LayoutSpec resolveInitialSpec(Context ctx, ImeDef imeDef) {
        String variant = resolveSlotVariant(imeDef);
        if (variant != null && variant.startsWith("glstudio_")) {
            String targetId = variant.substring("glstudio_".length());
            LayoutSpec byVariant = findLayoutByVariantSuffix(ctx, targetId);
            if (byVariant != null) return byVariant;
        }
        return StudioStore.resolveActiveLayout(ctx);
    }

    private static LayoutSpec findLayoutByVariantSuffix(Context ctx, String targetId) {
        if (targetId == null || targetId.isEmpty()) return null;
        LayoutSpec exact = StudioStore.loadLayout(ctx, targetId);
        if (exact != null) return exact;
        for (LayoutSpec s : StudioStore.listLayouts(ctx)) {
            if (targetId.equals(sanitizeSubtypeKey(s.studioId))) return s;
        }
        return null;
    }

    public static String sanitizeSubtypeKey(String raw) {
        if (raw == null || raw.isEmpty()) return "layout";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        return sb.length() > 0 ? sb.toString() : "layout";
    }

    public static KeyboardDef prepareInitialKeyboardDef(
        Context ctx,
        KeyboardDef rawFallbackDef,
        ImeDef imeDef,
        String keyboardType
    ) {
        if (ctx == null || rawFallbackDef == null) return rawFallbackDef;
        if (!isPrimeKeyboardType(keyboardType)) return rawFallbackDef;

        try {
            String slotVar = resolveSlotVariant(imeDef);
            if (GboardBridge.findBodyViewDef(rawFallbackDef) != null) {
                sTemplateByVariant.put(slotVar, rawFallbackDef);
            }
            StudioStore.ensureInitialized(ctx);
            StudioThemeTokens tokens = StudioThemeTokens.get(ctx);
            StudioUiTheme.captureLiveKeyboardTheme(ctx);
            LayoutSpec spec = resolveInitialSpec(ctx, imeDef);

            KeyboardViewDef bodyTpl = GboardBridge.findBodyViewDef(rawFallbackDef);
            int initialViewId = resolveDefaultBodyViewId(null, tokens, bodyTpl);

            CompiledRuntime runtime = StudioRuntimeCompiler.compile(ctx, spec, rawFallbackDef, initialViewId);
            sCompiledCache.put(runtime.keyboardDef, new WeakReference<>(runtime));
            sTemplateByDef.put(runtime.keyboardDef, rawFallbackDef);
            return runtime.keyboardDef;
        } catch (Throwable t) {
            recordError("prepareInitialKeyboardDef", t);
            return rawFallbackDef;
        }
    }

    public StudioKeyboardController(
        Context ctx,
        StudioHostedKeyboard kb,
        ImeDef imeDef,
        KeyboardDef activeDef
    ) {
        this.ctx = ctx;
        this.kb = kb;
        this.imeDef = imeDef;
        this.slotVariant = resolveSlotVariant(imeDef);
        this.tokens = StudioThemeTokens.get(ctx);
        this.activeKeyboardDef = activeDef;
        KeyboardDef mappedTpl = activeDef != null ? sTemplateByDef.get(activeDef) : null;
        if (mappedTpl == null) {
            mappedTpl = sTemplateByVariant.get(this.slotVariant);
        }
        this.templateKeyboardDef = mappedTpl != null ? mappedTpl : activeDef;

        WeakReference<CompiledRuntime> cachedRef = activeDef != null ? sCompiledCache.remove(activeDef) : null;
        CompiledRuntime cached = cachedRef != null ? cachedRef.get() : null;
        if (cached != null) {
            this.compiled = cached;
        } else {
            LayoutSpec spec = resolveInitialSpec(ctx, imeDef);
            KeyboardViewDef bodyTpl = GboardBridge.findBodyViewDef(this.templateKeyboardDef);
            int vid = resolveDefaultBodyViewId(kb, tokens, bodyTpl);
            this.compiled = StudioRuntimeCompiler.compile(ctx, spec, this.templateKeyboardDef, vid);
            this.activeKeyboardDef = this.compiled.keyboardDef;
            applyKeyboardDefToInstance(this.activeKeyboardDef);
        }
        this.loadedRevision = StudioStore.getRevision(ctx);
        this.loadedLayoutId = this.compiled.spec.studioId != null ? this.compiled.spec.studioId : "";
        StudioSubtypeMux.onStudioKeyboardActivated(ctx);
    }

    public void beforeActivate(EditorInfo editorInfo, Object payload) {
        restoreEditorInputType();
        this.activeMode = "";
        this.preEventLiveContext = null;
        String live = safeLiveContext();
        this.contextText = live != null ? trimContext(live) : "";
        this.pendingReloadViewId = 0;

        try {
            StudioStore.ensureInitialized(ctx);
            StudioIndex idx = StudioStore.loadIndex(ctx);
            int latestRev = Math.max(idx.revision, StudioStore.getRevision(ctx));
            String autoSig = editorInfo != null
                ? ((editorInfo.packageName != null ? editorInfo.packageName : "") + "#" + editorInfo.inputType)
                : "";
            if (!autoSig.equals(loadedAutoSignature)) {
                manualEditorOverrideId = "";
                loadedAutoSignature = autoSig;
            }
            LayoutSpec desiredSpec;
            if (!manualEditorOverrideId.isEmpty()) {
                LayoutSpec ov = StudioStore.loadLayout(ctx, manualEditorOverrideId);
                desiredSpec = ov != null ? ov : StudioStore.resolveForEditor(ctx, editorInfo).spec;
            } else if (slotVariant != null && slotVariant.startsWith("glstudio_")) {
                LayoutSpec sv = findLayoutByVariantSuffix(ctx, slotVariant.substring("glstudio_".length()));
                desiredSpec = sv != null ? sv : StudioStore.resolveForEditor(ctx, editorInfo).spec;
            } else {
                desiredSpec = StudioStore.resolveForEditor(ctx, editorInfo).spec;
            }
            if (editorInfo != null && desiredSpec != null
                && (desiredSpec.suppressAutocorrect || desiredSpec.suppressSuggestions)) {
                modifiedEditorInfo = editorInfo;
                savedInputType = editorInfo.inputType;
                inputTypeModified = true;
                int updatedType = editorInfo.inputType;
                if (desiredSpec.suppressAutocorrect) {
                    updatedType &= ~InputType.TYPE_TEXT_FLAG_AUTO_CORRECT;
                }
                if (desiredSpec.suppressSuggestions) {
                    updatedType |= InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
                }
                editorInfo.inputType = updatedType;
            }
            String desiredId = desiredSpec.studioId != null ? desiredSpec.studioId : "";
            KeyboardViewDef curActive = kb != null ? kb.getActiveBodyViewDef() : null;
            KeyboardViewDef tplBody = GboardBridge.findBodyViewDef(templateKeyboardDef);
            int defBodyId = resolveDefaultBodyViewId(kb, tokens, tplBody);
            boolean brokenView = (curActive != null && (curActive.e == 0 || curActive.i == null))
                || (curActive == null && (compiled == null || compiled.bodyViewId != defBodyId));
            if (latestRev != loadedRevision || !desiredId.equals(loadedLayoutId) || brokenView) {
                int nextBodyId = (curActive == null) ? defBodyId : pickAlternateBodyViewId(curActive.b);
                CompiledRuntime nextRuntime = StudioRuntimeCompiler.compile(ctx, desiredSpec, templateKeyboardDef, nextBodyId);
                this.compiled = nextRuntime;
                this.loadedRevision = latestRev;
                this.loadedLayoutId = desiredId;
                installRuntimeKeyboardDef(nextRuntime, curActive != null ? curActive.b : 0);
                this.pendingReloadViewId = (curActive != null || nextBodyId != defBodyId) ? nextBodyId : 0;
            }
        } catch (Throwable t) {
            recordError("beforeActivate", t);
        }
    }

    public void afterActivate(EditorInfo editorInfo) {
        if (pendingReloadViewId != 0) {
            int reloadId = pendingReloadViewId;
            pendingReloadViewId = 0;
            try {
                KeyboardViewDef cur = kb.getActiveBodyViewDef();
                if (cur == null || cur.b != reloadId) {
                    kb.reloadBodyViewDef(reloadId);
                }
            } catch (Throwable t) {
                recordError("afterActivate reload", t);
            }
        }
        applyDynamicState();
        applyActiveKeyboardFont();
    }

    public void onBeforeBodyViewAttach(SoftKeyboardView skv, KeyboardViewDef viewDef) {
        this.attachedBodyView = skv;
        if (compiled == null) return;
        try {
            if (compiled.ruleEngine != null) {
                compiled.ruleEngine.invalidateBaseMapping();
            }
            StudioRuntimeCompiler.populateBodyView(ctx, skv, compiled, tokens);
            removeQuickSwitchBarIfPresent(skv);
            kb.refreshMapperOnAttachedView(skv, compiled.baseMapping, null);
            applyActiveKeyboardFont();
        } catch (Throwable t) {
            recordError("onBeforeBodyViewAttach", t);
        }
    }

    public void onAfterBodyViewAttach(SoftKeyboardView skv, KeyboardViewDef viewDef) {
        this.attachedBodyView = skv;
        String live = safeLiveContext();
        if (live != null) {
            this.contextText = trimContext(live);
        }
        applyDynamicState();
        applyActiveKeyboardFont();
        postFontResyncIfNeeded();
    }

    public void onContextSelectionChanged(int start, int end) {
        String prev = contextText != null ? contextText : "";
        if (start == 0 && end == 0) {
            contextText = "";
        } else {
            String live = safeLiveContext();
            if (live != null) {
                contextText = trimContext(live);
            }
        }
        applyDynamicState();
        if (!prev.equals(contextText)) {
            notifyObserver("CTX", 0, "");
        }
    }

    public void onStateChanged(long oldState, long newState) {
        long diff = oldState ^ newState;
        if (diff != 0L && StudioRuleEngine.isShiftedState(diff)) {
            applyDynamicState();
        }
        if (diff != 0L && compiled != null && StudioFontManager.hasCustomFont(compiled.spec)) {
            applyActiveKeyboardFont();
            postFontResyncIfNeeded();
        }
    }

    private void restoreEditorInputType() {
        if (inputTypeModified && modifiedEditorInfo != null) {
            if (modifiedEditorInfo.inputType != savedInputType) {
                modifiedEditorInfo.inputType = savedInputType;
            }
        }
        modifiedEditorInfo = null;
        savedInputType = 0;
        inputTypeModified = false;
    }

    public void onDeactivate() {
        restoreEditorInputType();
        if (pendingFontResync != null) {
            mainHandler.removeCallbacks(pendingFontResync);
            pendingFontResync = null;
        }
        dismissPicker();
        preEventLiveContext = null;
        attachedBodyView = null;
    }

    public boolean preHandleEvent(String actionName, int keyCode, Object data) {
        if (keyCode == -10067) {
            return true;
        }
        if (data instanceof String) {
            String ds = (String) data;
            if (ds.startsWith("@gl_studio:")) {
                handleStudioCommand(ds.substring("@gl_studio:".length()));
                notifyObserver(actionName, keyCode, ds);
                return true;
            }
            if (ds.startsWith("@gl_mode:")) {
                String mode = ds.substring("@gl_mode:".length());
                activeMode = activeMode.equals(mode) ? "" : mode;
                applyDynamicState();
                notifyObserver(actionName, keyCode, ds);
                return true;
            }
            if (ds.startsWith("@gl_replace:")) {
                if ("PRESS".equals(actionName)) {
                    handleDynamicReplace(ds.substring("@gl_replace:".length()));
                    notifyObserver(actionName, keyCode, ds);
                }
                return true;
            }
        }
        preEventLiveContext = safeLiveContext();
        return false;
    }

    public void postHandleEvent(boolean consumed, String actionName, int keyCode, Object data) {
        if (compiled == null) {
            notifyObserver(actionName, keyCode, data != null ? String.valueOf(data) : "");
            return;
        }
        if (keyCode == -10067) return;
        if (data instanceof String) {
            String ds = (String) data;
            if (ds.startsWith("@gl_studio:") || ds.startsWith("@gl_mode:") || ds.startsWith("@gl_replace:")) return;
        }
        boolean triggerType = "PRESS".equals(actionName)
            || "LONG_PRESS".equals(actionName)
            || "DOUBLE_TAP".equals(actionName)
            || (actionName != null && actionName.startsWith("SLIDE_"));
        if (!triggerType) {
            notifyObserver(actionName, keyCode, data != null ? String.valueOf(data) : "");
            return;
        }

        StudioRuleEngine eng = compiled.ruleEngine;
        boolean cjkComposing = isComposingCjkLayout();
        boolean effResetSpace = !cjkComposing && eng.isResetOnSpace();
        boolean effResetEnter = !cjkComposing && eng.isResetOnEnter();
        String predicted = (cjkComposing && (keyCode == 62 || keyCode == 66))
            ? contextText
            : StudioRuleEngine.advanceContext(contextText, keyCode, data, effResetSpace, effResetEnter);
        String liveAfter = safeLiveContext();
        if (liveAfter != null && !liveAfter.equals(preEventLiveContext)) {
            String trimmedLive = trimContext(liveAfter);
            if (!cjkComposing && data instanceof String && !((String) data).isEmpty()
                    && StudioRuleEngine.isTextInputKey(keyCode, data)
                    && !" ".equals(data) && keyCode != 62 && keyCode != 66
                    && !trimmedLive.endsWith((String) data)) {
                contextText = StudioRuleEngine.advanceContext(
                    trimmedLive, keyCode, data, effResetSpace, effResetEnter
                );
            } else {
                contextText = trimmedLive;
            }
        } else {
            contextText = predicted;
        }
        preEventLiveContext = null;

        if (!activeMode.isEmpty() && eng.isClearModeOnType() && StudioRuleEngine.isTextInputKey(keyCode, data)) {
            activeMode = "";
        }
        applyDynamicState();
        notifyObserver(actionName, keyCode, data != null ? String.valueOf(data) : "");
    }

    private boolean isComposingCjkLayout() {
        if (compiled == null || compiled.spec == null) return false;
        String lang = compiled.spec.language != null ? compiled.spec.language.toLowerCase(java.util.Locale.ROOT) : "";
        return lang.startsWith("ja") || lang.startsWith("zh") || lang.startsWith("ko");
    }

    private void handleStudioCommand(final String cmd) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if ("open".equals(cmd) || cmd.isEmpty()) {
                    launchStudioActivity(null);
                } else if ("next".equals(cmd)) {
                    cycleLayout(1);
                } else if ("prev".equals(cmd)) {
                    cycleLayout(-1);
                } else if ("picker".equals(cmd)) {
                    showQuickPicker();
                } else if ("bar".equals(cmd)) {
                    toggleQuickBarVisibility();
                } else if (cmd.startsWith("switch:")) {
                    switchToLayoutId(cmd.substring("switch:".length()));
                }
            }
        });
    }

    private void launchStudioActivity(String openLayoutId) {
        dismissPicker();
        Intent intent = new Intent("android.intent.action.VIEW");
        intent.setComponent(new ComponentName(ctx.getPackageName(), "com.custom.gboard.ui.LayoutStudioActivity"));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        String lid = openLayoutId != null ? openLayoutId
            : (compiled != null && compiled.spec != null ? compiled.spec.studioId : null);
        if (lid != null && !lid.isEmpty()) {
            intent.putExtra("layout_id", lid);
        }
        try {
            ctx.startActivity(intent);
        } catch (Throwable t) {
            try {
                Context appCtx = ctx.getApplicationContext();
                if (appCtx != null && appCtx != ctx) {
                    appCtx.startActivity(intent);
                    return;
                }
            } catch (Throwable ignored) {}
            Toast.makeText(ctx, "Unable to open Layout Studio: " + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void cycleLayout(int delta) {
        StudioIndex idx = StudioStore.loadIndex(ctx);
        List<LayoutSpec> list = "pinned".equals(idx.quickBarMode)
            ? StudioStore.resolveRotationList(ctx, idx)
            : StudioStore.resolveEnabledLayouts(ctx, idx);
        if (list.size() <= 1) {
            List<LayoutSpec> all = StudioStore.listLayouts(ctx);
            if (!all.isEmpty()) list = all;
        }
        if (list.isEmpty()) return;
        int curIdx = 0;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).studioId.equals(loadedLayoutId)) {
                curIdx = i;
                break;
            }
        }
        int nextIdx = ((curIdx + delta) % list.size() + list.size()) % list.size();
        LayoutSpec next = list.get(nextIdx);
        hotSwitchLayout(next, true);
    }

    private void toggleQuickBarVisibility() {
        StudioIndex idx = StudioStore.loadIndex(ctx);
        String nextMode = "hidden".equals(idx.quickBarMode) ? "always" : "hidden";
        StudioStore.setQuickBarMode(ctx, nextMode);
        LayoutSpec cur = compiled != null && compiled.spec != null ? compiled.spec : StudioStore.resolveActiveLayout(ctx);
        hotSwitchLayout(cur, false);
    }

    private void switchToLayoutId(String target) {
        LayoutSpec found = StudioStore.loadLayout(ctx, target);
        if (found == null) {
            for (LayoutSpec s : StudioStore.listLayouts(ctx)) {
                if (target.equals(s.variant) || target.equals(s.name)) {
                    found = s;
                    break;
                }
            }
        }
        if (found != null) {
            hotSwitchLayout(found, true);
        }
    }

    private void hotSwitchLayout(LayoutSpec spec, boolean persistAsActive) {
        if (spec == null) return;
        this.manualEditorOverrideId = spec.studioId != null ? spec.studioId : "";
        if (persistAsActive) {
            StudioStore.setActiveLayout(ctx, spec.studioId);
        }
        try {
            KeyboardViewDef curActive = kb != null ? kb.getActiveBodyViewDef() : null;
            int curBodyId = curActive != null ? curActive.b : (compiled != null ? compiled.bodyViewId : tokens.viewAId);
            int nextBodyId = pickAlternateBodyViewId(curBodyId);
            CompiledRuntime nextRuntime = StudioRuntimeCompiler.compile(ctx, spec, templateKeyboardDef, nextBodyId);
            this.compiled = nextRuntime;
            this.loadedRevision = StudioStore.getRevision(ctx);
            this.loadedLayoutId = spec.studioId != null ? spec.studioId : "";
            this.activeMode = "";
            installRuntimeKeyboardDef(nextRuntime, curBodyId);
            kb.reloadBodyViewDef(nextBodyId);
            applyDynamicState();
            applyActiveKeyboardFont();
        } catch (Throwable t) {
            recordError("hotSwitchLayout", t);
        }
    }

    private void removeQuickSwitchBarIfPresent(SoftKeyboardView skv) {
        if (skv == null || tokens.inputAreaId == 0) return;
        View inputArea = skv.findViewById(tokens.inputAreaId);
        if (inputArea == null) return;
        if (inputArea.getParent() instanceof ViewGroup) {
            ViewGroup outerLl = (ViewGroup) inputArea.getParent();
            for (int i = outerLl.getChildCount() - 1; i >= 0; i--) {
                if (TAG_QUICK_BAR.equals(outerLl.getChildAt(i).getTag())) {
                    outerLl.removeViewAt(i);
                }
            }
        }
        if (inputArea instanceof ViewGroup) {
            ViewGroup iaVg = (ViewGroup) inputArea;
            for (int i = iaVg.getChildCount() - 1; i >= 0; i--) {
                if (TAG_QUICK_BAR.equals(iaVg.getChildAt(i).getTag())) {
                    iaVg.removeViewAt(i);
                }
            }
        }
    }

    private void attachQuickSwitchBar(SoftKeyboardView skv) {
        // Removed per user request: fast keyboard switching bar was broken and non-functional.
        removeQuickSwitchBarIfPresent(skv);
    }

    private TextView makeBarPill(StudioUiTheme ui, Context viewCtx, String txt, boolean active, float d, View.OnClickListener clk) {
        TextView tv = new TextView(viewCtx);
        tv.setText(txt);
        tv.setTextColor(active ? ui.kbCharText : ui.kbFuncText);
        tv.setTextSize(11.5f);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        ui.styleKeycap(tv, active ? "action" : "dark", active, false, 14f);
        tv.setPadding((int) (10 * d), (int) (4 * d), (int) (10 * d), (int) (4 * d));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = (int) (5 * d);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(clk);
        return tv;
    }

    private void showQuickPicker() {
        dismissPicker();
        if (attachedBodyView == null || !attachedBodyView.isAttachedToWindow()) {
            launchStudioActivity(null);
            return;
        }
        final Context viewCtx = attachedBodyView.getContext() != null ? attachedBodyView.getContext() : ctx;
        final StudioUiTheme ui = StudioUiTheme.of(viewCtx);
        final List<LayoutSpec> all = StudioStore.listLayouts(ctx);
        final StudioIndex idx = StudioStore.loadIndex(ctx);
        float d = ui.density;

        LinearLayout card = new LinearLayout(viewCtx);
        card.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.Drawable menuBg = ui.cloneUiDrawable(viewCtx, "menu_card_bg");
        card.setBackground(menuBg != null ? menuBg : ui.surfaceDrawable(ui.bgSurfaceHighest, 22f, ui.border, 0.8f));
        card.setElevation(ui.dp(8));
        int pad = ui.dp(12);
        card.setPadding(pad, pad, pad, pad);

        LinearLayout topHdr = new LinearLayout(viewCtx);
        topHdr.setOrientation(LinearLayout.HORIZONTAL);
        topHdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView header = ui.label(viewCtx, "Layouts (" + all.size() + ")", 15f, true, ui.textPrimary);
        header.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topHdr.addView(header);

        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        navLp.leftMargin = ui.dp(2);
        topHdr.addView(ui.iconButton(viewCtx, "arrow_left", "<", 28, ui.bgSurface, ui.textPrimary, ui.border, new View.OnClickListener() {
            @Override public void onClick(View v) { dismissPicker(); cycleLayout(-1); }
        }), navLp);
        topHdr.addView(ui.iconButton(viewCtx, "arrow_right", ">", 28, ui.bgSurface, ui.textPrimary, ui.border, new View.OnClickListener() {
            @Override public void onClick(View v) { dismissPicker(); cycleLayout(1); }
        }), navLp);
        topHdr.addView(ui.iconButton(viewCtx, "close", "X", 28, ui.bgSurface, ui.textSecondary, ui.border, new View.OnClickListener() {
            @Override public void onClick(View v) { dismissPicker(); }
        }), navLp);
        card.addView(topHdr);

        // Tabs: Active / All / Pinned / Recent
        final LinearLayout tabRow = new LinearLayout(viewCtx);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(0, ui.dp(8), 0, ui.dp(8));
        final LinearLayout list = new LinearLayout(viewCtx);
        list.setOrientation(LinearLayout.VERTICAL);

        final Runnable[] renderHolder = new Runnable[1];
        renderHolder[0] = new Runnable() {
            @Override public void run() {
                StudioIndex curIdx = StudioStore.loadIndex(ctx);
                tabRow.removeAllViews();
                LinearLayout track = ui.segmentedTrack(viewCtx);
                String[] tNames = {
                    "Active (" + curIdx.enabledIds.size() + ")",
                    "All (" + all.size() + ")",
                    "Pinned (" + curIdx.pinnedIds.size() + ")",
                    "Recent"
                };
                for (int i = 0; i < tNames.length; i++) {
                    final int ti = i;
                    TextView pill = ui.segmentedTab(viewCtx, null, tNames[i], pickerTab == ti, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            pickerTab = ti;
                            renderHolder[0].run();
                        }
                    });
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i < tNames.length - 1) plp.rightMargin = ui.dp(2);
                    track.addView(pill, plp);
                }
                tabRow.addView(track, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                Map<String, LayoutSpec> byId = new LinkedHashMap<>();
                for (LayoutSpec ls : all) byId.put(ls.studioId, ls);
                List<LayoutSpec> shown = new ArrayList<>();
                if (pickerTab == 0) {
                    shown.addAll(StudioStore.resolveEnabledLayouts(ctx, curIdx));
                } else if (pickerTab == 2) {
                    for (String pid : curIdx.pinnedIds) {
                        LayoutSpec sp = byId.get(pid);
                        if (sp != null) shown.add(sp);
                    }
                } else if (pickerTab == 3) {
                    for (String rid : curIdx.recentIds) {
                        LayoutSpec sp = byId.get(rid);
                        if (sp != null) shown.add(sp);
                    }
                    if (shown.isEmpty()) shown.addAll(all);
                } else {
                    shown.addAll(all);
                }

                list.removeAllViews();
                if (shown.isEmpty()) {
                    TextView empty = ui.label(viewCtx, "No layouts in this view.", 13f, false, ui.textSecondary);
                    empty.setPadding(ui.dp(8), ui.dp(14), ui.dp(8), ui.dp(14));
                    list.addView(empty);
                    return;
                }

                for (final LayoutSpec s : shown) {
                    boolean active = s.studioId.equals(loadedLayoutId);
                    boolean enabled = active || curIdx.enabledIds.contains(s.studioId);
                    boolean pinned = curIdx.pinnedIds.contains(s.studioId);

                    LinearLayout rowWrap = new LinearLayout(viewCtx);
                    rowWrap.setOrientation(LinearLayout.HORIZONTAL);
                    rowWrap.setGravity(Gravity.CENTER_VERTICAL);
                    rowWrap.setPadding(ui.dp(8), ui.dp(6), ui.dp(6), ui.dp(6));
                    rowWrap.setBackground(ui.pressableRect(
                        active ? ui.bgKeySelected : ui.bgPage,
                        ui.bgKeySelected,
                        12f,
                        active ? ui.accent : ui.border,
                        active ? 1f : 0.4f
                    ));
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = ui.dp(4);

                    LinearLayout infoCol = new LinearLayout(viewCtx);
                    infoCol.setOrientation(LinearLayout.VERTICAL);
                    String disp = s.displayName != null && !s.displayName.isEmpty() ? s.displayName : s.variant;
                    TextView titleTv = ui.label(viewCtx, disp, 13.5f, active || enabled, active ? ui.accent : ui.textPrimary);
                    titleTv.setMaxLines(1);
                    titleTv.setEllipsize(TextUtils.TruncateAt.END);
                    infoCol.addView(titleTv);
                    TextView subTv = ui.label(viewCtx, s.language + " • " + s.variant + (active ? " • Current" : ""), 11f, false, ui.textSecondary);
                    subTv.setMaxLines(1);
                    subTv.setEllipsize(TextUtils.TruncateAt.END);
                    infoCol.addView(subTv);
                    infoCol.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            dismissPicker();
                            hotSwitchLayout(s, true);
                        }
                    });
                    rowWrap.addView(infoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    actLp.leftMargin = ui.dp(2);
                    rowWrap.addView(ui.iconButton(
                        viewCtx,
                        enabled ? "check" : "add",
                        enabled ? "ON" : "OFF",
                        28,
                        enabled ? ui.okBg : ui.bgSurfaceAlt,
                        enabled ? ui.okText : ui.textSecondary,
                        ui.border,
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                StudioStore.toggleEnabled(ctx, s.studioId);
                                attachQuickSwitchBar(attachedBodyView);
                                renderHolder[0].run();
                            }
                        }
                    ), actLp);
                    rowWrap.addView(ui.iconButton(
                        viewCtx,
                        pinned ? "unpin" : "pin",
                        pinned ? "Pin" : "Pin",
                        28,
                        pinned ? ui.warnBg : ui.bgSurfaceAlt,
                        pinned ? ui.warnText : ui.textSecondary,
                        ui.border,
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                StudioStore.togglePin(ctx, s.studioId);
                                attachQuickSwitchBar(attachedBodyView);
                                renderHolder[0].run();
                            }
                        }
                    ), actLp);
                    rowWrap.addView(ui.iconButton(
                        viewCtx,
                        "edit",
                        "Edit",
                        28,
                        ui.bgSurfaceAlt,
                        ui.textPrimary,
                        ui.border,
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                launchStudioActivity(s.studioId);
                            }
                        }
                    ), actLp);
                    list.addView(rowWrap, rlp);
                }
            }
        };
        card.addView(tabRow);

        ScrollView scroll = new ScrollView(viewCtx);
        scroll.addView(list);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, (int) Math.min(240 * d, ctx.getResources().getDisplayMetrics().heightPixels * 0.45f)
        );
        card.addView(scroll, slp);
        renderHolder[0].run();

        LinearLayout botRow = new LinearLayout(viewCtx);
        botRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = ui.dp(8);

        TextView barBtn = ui.actionChip(
            viewCtx,
            "close",
            "hidden".equals(idx.quickBarMode) ? "Show Bar" : "Hide Bar",
            false,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dismissPicker();
                    toggleQuickBarVisibility();
                }
            }
        );
        LinearLayout.LayoutParams bblp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.44f);
        bblp.rightMargin = ui.dp(6);
        botRow.addView(barBtn, bblp);

        TextView openBtn = ui.actionChip(
            viewCtx,
            "settings",
            "Open Studio",
            true,
            new View.OnClickListener() {
                @Override public void onClick(View v) {
                    launchStudioActivity(null);
                }
            }
        );
        botRow.addView(openBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.56f));
        card.addView(botRow, brLp);

        int width = Math.min(ui.dp(340), attachedBodyView.getWidth() > 0 ? attachedBodyView.getWidth() - ui.dp(16) : ui.dp(320));
        PopupWindow pw = new PopupWindow(card, width, ViewGroup.LayoutParams.WRAP_CONTENT, false);
        pw.setOutsideTouchable(true);
        pw.setElevation(12 * d);
        activePickerWindow = pw;
        try {
            pw.showAtLocation(attachedBodyView, Gravity.CENTER, 0, 0);
        } catch (Throwable ignored) {}
    }

    private void dismissPicker() {
        if (activePickerWindow != null) {
            try { activePickerWindow.dismiss(); } catch (Throwable ignored) {}
            activePickerWindow = null;
        }
    }

    private void applyDynamicState() {
        if (compiled != null && compiled.ruleEngine != null && compiled.ruleEngine.hasRules()) {
            try {
                compiled.ruleEngine.apply(kb, activeMode, contextText);
            } catch (Throwable ignored) {}
        }
        applyActiveKeyboardFont();
    }

    private void handleDynamicReplace(String payload) {
        int colon = payload.indexOf(':');
        if (colon <= 0) return;
        int delCount;
        try {
            delCount = Integer.parseInt(payload.substring(0, colon));
        } catch (NumberFormatException e) {
            return;
        }
        String append = payload.substring(colon + 1);
        InputConnection ic = resolveCurrentInputConnection(ctx, kb);
        if (ic != null) {
            try {
                ic.beginBatchEdit();
                ic.finishComposingText();
                if (delCount > 0) {
                    ic.deleteSurroundingText(delCount, 0);
                }
                if (!append.isEmpty()) {
                    ic.commitText(append, 1);
                }
            } finally {
                try { ic.endBatchEdit(); } catch (Throwable ignored) {}
            }
        }
        String nextCtx = contextText != null ? contextText : "";
        if (delCount > 0 && nextCtx.length() >= delCount) {
            nextCtx = nextCtx.substring(0, nextCtx.length() - delCount);
        } else if (delCount > 0) {
            nextCtx = "";
        }
        contextText = trimContext(nextCtx + append);
        if (!activeMode.isEmpty() && compiled != null && compiled.ruleEngine != null && compiled.ruleEngine.isClearModeOnType()) {
            activeMode = "";
        }
        applyDynamicState();
    }

    private void applyActiveKeyboardFont() {
        if (attachedBodyView == null || compiled == null) return;
        boolean hasCustom = StudioFontManager.hasCustomFont(compiled.spec);
        if (!hasCustom && !StudioFontManager.hasAppliedFont(attachedBodyView)) return;
        try {
            StudioFontManager.applyToKeyboardView(
                ctx, attachedBodyView, compiled.spec, tokens.inputAreaId, TAG_QUICK_BAR
            );
        } catch (Throwable t) {
            recordError("applyActiveKeyboardFont", t);
        }
    }

    private void postFontResyncIfNeeded() {
        if (pendingFontResync != null) {
            mainHandler.removeCallbacks(pendingFontResync);
            pendingFontResync = null;
        }
        if (compiled != null && StudioFontManager.hasCustomFont(compiled.spec)) {
            final SoftKeyboardView targetView = this.attachedBodyView;
            pendingFontResync = new Runnable() {
                @Override public void run() {
                    pendingFontResync = null;
                    if (attachedBodyView == targetView) {
                        applyActiveKeyboardFont();
                    }
                }
            };
            mainHandler.post(pendingFontResync);
        }
    }

    private void installRuntimeKeyboardDef(CompiledRuntime nextRuntime, int keepIntactViewId) {
        if (activeKeyboardDef != null && activeKeyboardDef != templateKeyboardDef
                && activeKeyboardDef.q != null
                && (templateKeyboardDef == null || activeKeyboardDef.q != templateKeyboardDef.q)
                && nextRuntime != null && nextRuntime.keyboardDef != null && nextRuntime.keyboardDef.q != null) {
            int defViewId = resolveDefaultBodyViewId(kb, tokens, null);
            for (KeyboardViewDef nv : nextRuntime.keyboardDef.q) {
                if (nv == null || !GboardBridge.isBodyViewDef(nv)) continue;
                if (nv.b != nextRuntime.bodyViewId && nv.b != defViewId && nv.e == 0) continue;
                if (keepIntactViewId != 0 && nv.b == keepIntactViewId && keepIntactViewId != nextRuntime.bodyViewId) continue;
                for (int i = 0; i < activeKeyboardDef.q.length; i++) {
                    KeyboardViewDef oldV = activeKeyboardDef.q[i];
                    if (oldV != null && GboardBridge.isBodyViewDef(oldV) && oldV.b == nv.b) {
                        activeKeyboardDef.q[i] = nv;
                        break;
                    }
                }
            }
        }
        applyKeyboardDefToInstance(nextRuntime.keyboardDef);
        if (nextRuntime != null && nextRuntime.keyboardDef != null && this.templateKeyboardDef != null) {
            sTemplateByDef.put(nextRuntime.keyboardDef, this.templateKeyboardDef);
        }
        this.activeKeyboardDef = nextRuntime.keyboardDef;
    }

    private void applyKeyboardDefToInstance(KeyboardDef newDef) {
        if (newDef == null || kb == null) return;
        try {
            Field f = com.google.android.libraries.inputmethod.keyboard.impl.AbstractKeyboard.class.getDeclaredField("B");
            f.setAccessible(true);
            f.set(kb, newDef);
        } catch (Throwable t) {
            recordError("applyKeyboardDefToInstance", t);
        }
    }

    private int pickAlternateBodyViewId(int currentViewId) {
        if (tokens.viewAId != 0 && tokens.viewBId != 0) {
            return (currentViewId == tokens.viewAId) ? tokens.viewBId : tokens.viewAId;
        }
        return currentViewId;
    }

    private static volatile WeakReference<InputMethodService> sCachedIms;

    public static String readLiveTextBeforeCursor(Context keyboardCtx, Object delegate) {
        try {
            InputConnection ic = resolveCurrentInputConnection(keyboardCtx, delegate);
            if (ic != null) {
                CharSequence cs = ic.getTextBeforeCursor(64, 0);
                return cs != null ? cs.toString() : null;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static InputConnection resolveCurrentInputConnection(Context keyboardCtx, Object delegate) {
        WeakReference<InputMethodService> ref = sCachedIms;
        InputMethodService cached = ref != null ? ref.get() : null;
        if (cached != null) {
            InputConnection cic = cached.getCurrentInputConnection();
            if (cic != null) {
                return cic;
            }
            sCachedIms = null;
        }
        InputMethodService ims = resolveInputMethodService(keyboardCtx, delegate);
        return ims != null ? ims.getCurrentInputConnection() : null;
    }

    private static InputMethodService resolveInputMethodService(Context keyboardCtx, Object delegate) {
        InputMethodService found = unwrapImsContext(keyboardCtx);
        if (found == null && delegate != null) {
            Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
            if (delegate instanceof com.google.android.libraries.inputmethod.keyboard.impl.AbstractKeyboard) {
                try {
                    Field f = com.google.android.libraries.inputmethod.keyboard.impl.AbstractKeyboard.class.getDeclaredField("A");
                    f.setAccessible(true);
                    Object kbDelegate = f.get(delegate);
                    if (kbDelegate != null) {
                        found = scanForIms(kbDelegate, 0, visited);
                    }
                } catch (Throwable ignored) {}
            }
            if (found == null) {
                found = scanForIms(delegate, 0, visited);
            }
        }
        if (found != null) {
            sCachedIms = new WeakReference<>(found);
        }
        return found;
    }

    private static InputMethodService unwrapImsContext(Object obj) {
        Object cur = obj;
        for (int i = 0; i < 8 && cur != null; i++) {
            if (cur instanceof InputMethodService) {
                return (InputMethodService) cur;
            }
            if (cur instanceof ContextWrapper) {
                cur = ((ContextWrapper) cur).getBaseContext();
            } else {
                break;
            }
        }
        return null;
    }

    private static InputMethodService scanForIms(Object obj, int depth, Set<Object> visited) {
        if (obj == null || depth > 2 || !visited.add(obj)) return null;
        InputMethodService direct = unwrapImsContext(obj);
        if (direct != null) return direct;
        Class<?> cls = obj.getClass();
        String cn = cls.getName();
        if (cn.startsWith("java.") || cn.startsWith("javax.") || cn.startsWith("android.")
                || cn.startsWith("androidx.") || cn.startsWith("com.custom.gboard.")) {
            return null;
        }
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            Field[] fields = c.getDeclaredFields();
            for (Field f : fields) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                try {
                    f.setAccessible(true);
                    Object val = f.get(obj);
                    if (val == null) continue;
                    InputMethodService hit = unwrapImsContext(val);
                    if (hit != null) return hit;
                    if (depth < 2) {
                        InputMethodService nested = scanForIms(val, depth + 1, visited);
                        if (nested != null) return nested;
                    }
                } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    private String safeLiveContext() {
        try {
            return kb != null ? kb.getLiveContextText() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String trimContext(String raw) {
        if (raw == null) return "";
        if (compiled != null && compiled.ruleEngine != null && !isComposingCjkLayout()) {
            int start = 0;
            boolean resetSpace = compiled.ruleEngine.isResetOnSpace();
            boolean resetEnter = compiled.ruleEngine.isResetOnEnter();
            for (int i = raw.length() - 1; i >= 0; i--) {
                char c = raw.charAt(i);
                if ((resetSpace && c == ' ') || (resetEnter && c == '\n')) {
                    start = i + 1;
                    break;
                }
            }
            raw = raw.substring(start);
        }
        return raw.length() > 64 ? raw.substring(raw.length() - 64) : raw;
    }

    private void notifyObserver(String action, int keyCode, String data) {
        WeakReference<LiveEventObserver> ref = sLiveObserver;
        LiveEventObserver obs = ref != null ? ref.get() : null;
        if (obs != null) {
            String lName = compiled != null && compiled.spec != null ? compiled.spec.displayName : "";
            obs.onKeyboardEvent(slotVariant, lName, action != null ? action : "", keyCode, data, activeMode, contextText);
        }
    }
}
