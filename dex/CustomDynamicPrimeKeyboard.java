package com.custom.gboard;

import android.content.Context;
import android.view.inputmethod.EditorInfo;
import com.google.android.apps.inputmethod.latin.keyboard.LatinPrimeKeyboard;
import com.google.android.libraries.inputmethod.metadata.ImeDef;
import com.google.android.libraries.inputmethod.metadata.KeyboardDef;
import com.google.android.libraries.inputmethod.metadata.KeyboardViewDef;
import com.google.android.libraries.inputmethod.widgets.SoftKeyboardView;

/**
 * Java reference for CustomDynamicPrimeKeyboard (compiled from dex/smali into dex/dynamic.dex).
 *
 * Extends LatinPrimeKeyboard to apply per-layout dynamic key rules defined in
 * assets/gl_dynamic/<variant>.json:
 *  - Loads variant rules JSON from APK assets and resolves @id/gl_key_<row>_<col> IDs
 *  - Tracks rolling text context from key presses and InputConnection state
 *  - Handles @gl_mode:<name> keys to toggle temporary or persistent modes
 *  - Updates matching SoftKeyDefs (press, shift, and long-press popups) via aeok.i(...)
 */
public class CustomDynamicPrimeKeyboard extends LatinPrimeKeyboard {
    private final DynamicRuleEngine ruleEngine;
    private boolean updatingDynamic;
    private String contextText = "";
    private String activeMode = "";

    public CustomDynamicPrimeKeyboard(
            Context context,
            aemr delegate,
            KeyboardDef keyboardDef,
            ImeDef imeDef,
            afuk keyboardType) {
        super(context, delegate, keyboardDef, imeDef, keyboardType);
        String variant = (imeDef != null && imeDef.i != null) ? imeDef.i.d : "";
        this.ruleEngine = new DynamicRuleEngine(context, variant);
    }

    private String readLiveContext(String fallback) {
        try {
            if (this.A != null) {
                aeby st = this.A.B();
                if (st != null) {
                    CharSequence cs = st.n(0);
                    if (cs != null) {
                        String s = cs.toString();
                        return s.length() > 64 ? s.substring(s.length() - 64) : s;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return DynamicRuleEngine.readTextBeforeCursorSafe(this.z, fallback);
    }

    @Override
    public void e(EditorInfo editorInfo, Object payload) {
        super.e(editorInfo, payload);
        this.activeMode = "";
        this.contextText = readLiveContext("");
        refreshDynamicKeys();
    }

    @Override
    public void eh(SoftKeyboardView view, KeyboardViewDef viewDef) {
        super.eh(view, viewDef);
        if (viewDef == null || viewDef.c != afuu.b) {
            return;
        }
        refreshDynamicKeys();
    }

    @Override
    public void f() {
        this.contextText = "";
        this.activeMode = "";
        super.f();
    }

    @Override
    public void ei(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd) {
        super.ei(oldSelStart, oldSelEnd, newSelStart, newSelEnd);
        if (newSelStart == 0 && newSelEnd == 0) {
            this.contextText = "";
        } else {
            String live = readLiveContext(null);
            if (live != null && (!live.isEmpty() || newSelEnd == 0)) {
                this.contextText = live;
            }
        }
        refreshDynamicKeys();
    }

    @Override
    public boolean m(acjd event) {
        if (!this.updatingDynamic && event != null) {
            afru kd = event.g();
            if (kd != null) {
                if (kd.d == -10067) {
                    return true;
                }
                if (DynamicRuleEngine.isTriggerAction(event.a) && DynamicRuleEngine.isModeToggleData(kd.f)) {
                    String modeName = DynamicRuleEngine.extractModeName((String) kd.f);
                    this.activeMode = modeName.equals(this.activeMode) ? "" : modeName;
                    refreshDynamicKeys();
                    return true;
                }
            }
        }
        boolean consumed = super.m(event);
        if (this.updatingDynamic || event == null) {
            return consumed;
        }
        afru kd = event.g();
        if (kd == null || !DynamicRuleEngine.isTriggerAction(event.a)) {
            return consumed;
        }
        String next = DynamicRuleEngine.advanceContext(
                this.contextText, kd, this.ruleEngine.resetOnSpace, this.ruleEngine.resetOnEnter);
        if (next != null) {
            this.contextText = next;
            if (this.ruleEngine.clearModeOnType && !this.activeMode.isEmpty()
                    && DynamicRuleEngine.isTextInputKey(kd.d, kd.f)) {
                this.activeMode = "";
            }
            refreshDynamicKeys();
        }
        return consumed;
    }

    private void refreshDynamicKeys() {
        aeok bodyHelper = ak(afuu.b, true);
        if (bodyHelper == null) {
            return;
        }
        this.updatingDynamic = true;
        try {
            this.ruleEngine.apply(bodyHelper, this.activeMode, this.contextText);
        } finally {
            this.updatingDynamic = false;
        }
    }
}
