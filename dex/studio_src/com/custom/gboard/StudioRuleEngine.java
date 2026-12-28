package com.custom.gboard;

import android.content.Context;
import android.util.SparseArray;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.google.android.libraries.inputmethod.metadata.ActionDef;
import com.google.android.libraries.inputmethod.metadata.KeyMappingDef;
import com.google.android.libraries.inputmethod.metadata.SoftKeyDef;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

public final class StudioRuleEngine {

    private static final Pattern GL_KEY_RC = Pattern.compile("(?:@id/)?gl_key_(\\d+)_(\\d+)");
    private static final Pattern COMMA_RC = Pattern.compile("(\\d+)\\s*,\\s*(\\d+)");

    public static final class RuleKeyOverride {
        public int row = -1;
        public int col = -1;
        public int viewId = 0;
        public String viewName = "";
        public String press = "";
        public String label = "";
        public String shiftPress = "";
        public String shiftLabel = "";
        public String[] popups;
        public String[] popupLabels;
        public String[] shiftPopups;
        public String[] shiftPopupLabels;
        public boolean replacePrefix = false;

        public RuleKeyOverride uppercaseCopy() {
            RuleKeyOverride c = new RuleKeyOverride();
            c.row = row;
            c.col = col;
            c.viewId = viewId;
            c.viewName = viewName;
            c.press = StudioTextUtils.smartUpper(press);
            c.label = label.isEmpty() ? "" : StudioTextUtils.smartUpper(label);
            c.shiftPress = !shiftPress.isEmpty() ? StudioTextUtils.smartUpper(shiftPress) : c.press;
            c.shiftLabel = !shiftLabel.isEmpty() ? StudioTextUtils.smartUpper(shiftLabel) : c.label;
            c.replacePrefix = replacePrefix;
            if (popups != null) c.popups = StudioTextUtils.uppercasePopupArray(popups);
            if (popupLabels != null) c.popupLabels = StudioTextUtils.uppercasePopupArray(popupLabels);
            if (shiftPopups != null) c.shiftPopups = StudioTextUtils.uppercasePopupArray(shiftPopups);
            else if (c.popups != null) c.shiftPopups = c.popups.clone();
            if (shiftPopupLabels != null) c.shiftPopupLabels = StudioTextUtils.uppercasePopupArray(shiftPopupLabels);
            else if (c.popupLabels != null) c.shiftPopupLabels = c.popupLabels.clone();
            return c;
        }
    }

    public static final class CompiledRule {
        public String whenMode = "";
        public String suffix = "";
        public String suffixRegex = "";
        public Pattern compiledSuffixPattern;
        public int priority;
        public boolean autoCase;
        public int seq;
        public List<RuleKeyOverride> keys = new ArrayList<>();
    }

    public static final class ExtractedRules {
        public boolean resetOnSpace = true;
        public boolean resetOnEnter = true;
        public boolean clearModeOnType = true;
        public List<CompiledRule> rules = new ArrayList<>();
        public Set<String> targetCoords = new HashSet<>(); // "r,c"
        public Set<String> popupCoords = new HashSet<>();
        public Set<String> multiPopupCoords = new HashSet<>();
    }

    private final ExtractedRules config;
    private KeyMappingDef cachedBaseMapping;
    private boolean hasActiveOverride = false;
    private String lastAppliedMode = null;
    private String lastAppliedContext = null;
    private int defaultLabelId = 0;
    private int rectPopupLayoutId = 0;
    private boolean suppressAutocorrect = false;

    public StudioRuleEngine(ExtractedRules config) {
        this.config = config;
    }

    public void setDefaults(int defaultLabelId, int rectPopupLayoutId) {
        this.defaultLabelId = defaultLabelId;
        this.rectPopupLayoutId = rectPopupLayoutId;
    }

    public void setSuppressAutocorrect(boolean suppress) {
        this.suppressAutocorrect = suppress;
    }

    public boolean isSuppressAutocorrect() {
        return suppressAutocorrect;
    }

    public boolean isResetOnSpace() { return config.resetOnSpace; }
    public boolean isResetOnEnter() { return config.resetOnEnter; }
    public boolean isClearModeOnType() { return config.clearModeOnType; }
    public boolean hasRules() { return !config.rules.isEmpty(); }
    public List<CompiledRule> getRules() { return config.rules; }

    public void invalidateBaseMapping() {
        cachedBaseMapping = null;
        hasActiveOverride = false;
        lastAppliedMode = null;
        lastAppliedContext = null;
    }

    private static volatile int[] sIgnoredCommandKeyCodes;

    private static int[] getIgnoredCommandKeyCodes() {
        int[] cached = sIgnoredCommandKeyCodes;
        if (cached != null) return cached;
        String[] names = new String[] {
            "SWITCH_KEYBOARD", "SWITCH_TO_NON_PRIME_KEYBOARD", "SWITCH_TO_NEXT_LANGUAGE",
            "SHOW_SYSTEM_IME_PICKER", "LAUNCH_VOICE_IME", "LAUNCH_PREFERENCE_ACTIVITY",
            "SWITCH_TO_ONE_HANDED_MODE", "SWITCH_SUB_CATEGORY"
        };
        int[] resolved = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            try {
                resolved[i] = GboardBridge.resolveKeyCode(names[i]);
            } catch (Throwable ignored) {
                resolved[i] = 0;
            }
        }
        sIgnoredCommandKeyCodes = resolved;
        return resolved;
    }

    public static boolean isTextInputKey(int keyCode, Object data) {
        if (keyCode == 62 || keyCode == 66) return true;
        if (keyCode == 67 || keyCode == -10133 || keyCode == -10020 || keyCode == -10067) return false;
        if (keyCode == 59 || keyCode == 60 || keyCode == 113 || keyCode == 114
            || keyCode == 115 || keyCode == 116 || keyCode == 117 || keyCode == 118
            || (keyCode >= 19 && keyCode <= 22)) {
            return false;
        }
        for (int cmdKc : getIgnoredCommandKeyCodes()) {
            if (cmdKc != 0 && keyCode == cmdKc) return false;
        }
        if (data instanceof String) {
            String ds = (String) data;
            if (ds.startsWith("@gl_studio:") || ds.startsWith("@gl_mode:") || ds.startsWith("@gl_replace:")) return false;
            return !ds.isEmpty();
        }
        return false;
    }

    private static boolean isWordDelimiter(int cp) {
        return cp == ' ' || cp == '\n' || cp == '\t' || cp == '\u00a0' || cp == '\u3000';
    }

    public static String advanceContext(String current, int keyCode, Object data, boolean resetOnSpace, boolean resetOnEnter) {
        String s = current != null ? current : "";
        if (keyCode == 67 || keyCode == -10133) { // DEL or DELETE_WORD
            if (keyCode == -10133) {
                int i = s.length();
                while (i > 0) {
                    int cp = s.codePointBefore(i);
                    if (!isWordDelimiter(cp)) break;
                    i -= Character.charCount(cp);
                }
                while (i > 0) {
                    int cp = s.codePointBefore(i);
                    if (isWordDelimiter(cp)) break;
                    i -= Character.charCount(cp);
                }
                s = s.substring(0, i);
            } else if (!s.isEmpty()) {
                int cp = s.codePointBefore(s.length());
                s = s.substring(0, s.length() - Character.charCount(cp));
            }
        } else if (keyCode == -10020) { // CLEAR_ALL
            s = "";
        } else if (keyCode == 62) { // SPACE
            s = resetOnSpace ? "" : (s + " ");
        } else if (keyCode == 66) { // ENTER
            s = resetOnEnter ? "" : (s + "\n");
        } else if (data instanceof String && isTextInputKey(keyCode, data)) {
            String ds = (String) data;
            if (resetOnEnter && ds.contains("\n")) {
                int nl = ds.lastIndexOf('\n');
                s = (nl + 1 < ds.length()) ? ds.substring(nl + 1) : "";
                if (resetOnSpace && s.contains(" ")) {
                    int sp = s.lastIndexOf(' ');
                    s = (sp + 1 < s.length()) ? s.substring(sp + 1) : "";
                }
            } else if (resetOnSpace && ds.contains(" ")) {
                int sp = ds.lastIndexOf(' ');
                s = (sp + 1 < ds.length()) ? ds.substring(sp + 1) : "";
            } else if (!ds.isEmpty()) {
                s = s + ds;
            }
        }
        int cpCount = s.codePointCount(0, s.length());
        if (cpCount > 64) {
            int startIdx = s.offsetByCodePoints(s.length(), -64);
            s = s.substring(startIdx);
        }
        return s;
    }

    public static Matcher matchCompiledRule(CompiledRule rule, String mode, String context, boolean[] matchedOut) {
        String m = mode != null ? mode : "";
        String ctx = context != null ? context : "";
        if (!rule.whenMode.isEmpty() && !rule.whenMode.equals(m)) {
            if (matchedOut != null) matchedOut[0] = false;
            return null;
        }
        if (!rule.suffix.isEmpty() && !ctx.endsWith(rule.suffix)) {
            if (matchedOut != null) matchedOut[0] = false;
            return null;
        }
        if (rule.compiledSuffixPattern != null) {
            Matcher pm = rule.compiledSuffixPattern.matcher(ctx);
            if (!pm.find()) {
                if (matchedOut != null) matchedOut[0] = false;
                return null;
            }
            if (matchedOut != null) matchedOut[0] = true;
            return pm;
        }
        if (matchedOut != null) matchedOut[0] = true;
        return null;
    }

    public static RuleKeyOverride resolveOverrideForMatch(CompiledRule rule, RuleKeyOverride ov, Matcher pm) {
        if (ov == null) return null;
        if (pm == null && !ov.replacePrefix) return ov;
        String matchedPrefix = pm != null ? pm.group(0) : (rule != null && rule.suffix != null ? rule.suffix : "");
        RuleKeyOverride out = new RuleKeyOverride();
        out.row = ov.row;
        out.col = ov.col;
        out.viewId = ov.viewId;
        out.viewName = ov.viewName;
        out.popups = expandCaptureArray(ov.popups, pm);
        out.popupLabels = expandCaptureArray(ov.popupLabels, pm);
        out.shiftPopups = expandCaptureArray(ov.shiftPopups, pm);
        out.shiftPopupLabels = expandCaptureArray(ov.shiftPopupLabels, pm);
        out.replacePrefix = ov.replacePrefix;
        String expLabel = pm != null ? expandCaptureRefs(ov.label, pm) : ov.label;
        String expPress = pm != null ? expandCaptureRefs(ov.press, pm) : ov.press;
        String expSLabel = pm != null ? expandCaptureRefs(ov.shiftLabel, pm) : ov.shiftLabel;
        String expSPress = pm != null ? expandCaptureRefs(ov.shiftPress, pm) : ov.shiftPress;
        out.label = expLabel;
        out.shiftLabel = expSLabel;
        out.press = resolveCommitDeltaOrReplace(expPress, matchedPrefix, pm != null || ov.replacePrefix, ov.replacePrefix);
        out.shiftPress = resolveCommitDeltaOrReplace(expSPress, matchedPrefix, pm != null || ov.replacePrefix, ov.replacePrefix);
        return out;
    }

    private static String[] expandCaptureArray(String[] arr, Matcher m) {
        if (arr == null || m == null) return arr;
        String[] out = new String[arr.length];
        for (int i = 0; i < arr.length; i++) {
            out[i] = expandCaptureRefs(arr[i], m);
        }
        return out;
    }

    private static String expandCaptureRefs(String tmpl, Matcher m) {
        if (tmpl == null || tmpl.isEmpty() || m == null || tmpl.indexOf('$') < 0) {
            return tmpl != null ? tmpl : "";
        }
        StringBuilder sb = new StringBuilder(tmpl.length());
        int len = tmpl.length();
        for (int i = 0; i < len; i++) {
            char c = tmpl.charAt(i);
            if (c == '$' && i + 1 < len) {
                char nxt = tmpl.charAt(i + 1);
                if (nxt == '$') {
                    sb.append('$');
                    i++;
                    continue;
                }
                if (nxt >= '1' && nxt <= '9') {
                    int grp = nxt - '0';
                    if (grp <= m.groupCount()) {
                        String g = m.group(grp);
                        if (g != null) sb.append(g);
                    }
                    i++;
                    continue;
                }
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static String resolveCommitDeltaOrReplace(String expandedCommit, String matchedPrefix, boolean canDeltaOrReplace, boolean replacePrefix) {
        if (expandedCommit == null || expandedCommit.isEmpty()) return "";
        if (!canDeltaOrReplace || matchedPrefix == null || matchedPrefix.isEmpty()) {
            return expandedCommit;
        }
        if (replacePrefix && expandedCommit.equals(matchedPrefix)) {
            return "@gl_replace:0:";
        }
        if (expandedCommit.startsWith(matchedPrefix)) {
            return expandedCommit.substring(matchedPrefix.length());
        }
        int keep = 0;
        int lim = Math.min(matchedPrefix.length(), expandedCommit.length());
        while (keep < lim && matchedPrefix.charAt(keep) == expandedCommit.charAt(keep)) {
            keep++;
        }
        if (keep > 0 && Character.isHighSurrogate(matchedPrefix.charAt(keep - 1))) {
            keep--;
        }
        int delLen = matchedPrefix.length() - keep;
        String append = expandedCommit.substring(keep);
        if (delLen <= 0) return append;
        return "@gl_replace:" + delLen + ":" + append;
    }

    public static String readablePressPreview(String press) {
        if (press == null) return "";
        if (press.startsWith("@gl_replace:")) {
            int colon = press.indexOf(':', "@gl_replace:".length());
            if (colon >= 0) return press.substring(colon + 1);
        }
        return press;
    }

    public Map<Integer, RuleKeyOverride> matchOverridesByViewId(String mode, String context) {
        Map<Integer, RuleKeyOverride> matched = new LinkedHashMap<>();
        String m = mode != null ? mode : "";
        String ctx = context != null ? context : "";
        boolean[] hitFlag = new boolean[1];
        for (CompiledRule rule : config.rules) {
            Matcher pm = matchCompiledRule(rule, m, ctx, hitFlag);
            if (!hitFlag[0]) continue;
            for (RuleKeyOverride ov : rule.keys) {
                if (ov.viewId != 0 && !matched.containsKey(ov.viewId)) {
                    matched.put(ov.viewId, resolveOverrideForMatch(rule, ov, pm));
                }
            }
        }
        return matched;
    }

    public void bindViewIds(int[][] coordToViewId, Context ctx) {
        for (CompiledRule rule : config.rules) {
            for (RuleKeyOverride ov : rule.keys) {
                if (ov.row >= 0 && ov.row < coordToViewId.length && ov.col >= 0 && ov.col < coordToViewId[ov.row].length) {
                    ov.viewId = coordToViewId[ov.row][ov.col];
                } else if (ov.viewId == 0 && ov.viewName != null && !ov.viewName.isEmpty() && ctx != null) {
                    ov.viewId = StudioThemeTokens.resolveRes(ctx, "id", ov.viewName);
                }
            }
        }
    }

    private static volatile long sShiftBit;
    private static volatile long sCapsBit;
    private static volatile long sShiftLockBit;
    private static volatile long sCapsLockBit;
    private static volatile boolean sStateBitsResolved;

    private static void ensureStateBits() {
        if (sStateBitsResolved) return;
        long sh = 0L;
        long cp = 0L;
        long shLock = 0L;
        long cpLock = 0L;
        try { sh = GboardBridge.parseKeyboardState("SHIFT"); } catch (Throwable ignored) {}
        try { cp = GboardBridge.parseKeyboardState("CAPS"); } catch (Throwable ignored) {}
        try { shLock = GboardBridge.parseKeyboardState("SHIFT_LOCK"); } catch (Throwable ignored) {}
        try { cpLock = GboardBridge.parseKeyboardState("CAPS_LOCK"); } catch (Throwable ignored) {}
        sShiftBit = sh != 0L ? sh : 0x1L;
        sCapsBit = cp != 0L ? cp : 0x20000000000L;
        sShiftLockBit = shLock;
        sCapsLockBit = cpLock;
        if (sh != 0L && cp != 0L) {
            sStateBitsResolved = true;
        }
    }

    public static boolean isShiftedState(long state) {
        ensureStateBits();
        long mask = sShiftBit | sCapsBit | sShiftLockBit | sCapsLockBit;
        return (state & mask) != 0L;
    }

    public void apply(StudioHostedKeyboard kb, String mode, String context) {
        if (kb == null || config.rules.isEmpty()) return;
        if (cachedBaseMapping == null) {
            cachedBaseMapping = kb.getActiveBaseMapping();
        }
        if (cachedBaseMapping == null) return;

        String m = mode != null ? mode : "";
        String ctx = context != null ? context : "";
        if (m.equals(lastAppliedMode) && ctx.equals(lastAppliedContext)) {
            return;
        }

        Map<Integer, RuleKeyOverride> matched = matchOverridesByViewId(m, ctx);
        if (matched.isEmpty()) {
            if (hasActiveOverride) {
                kb.applyDynamicOverlay(null);
                hasActiveOverride = false;
            }
            lastAppliedMode = m;
            lastAppliedContext = ctx;
            return;
        }
        ensureStateBits();
        long shiftBit = sShiftBit != 0L ? sShiftBit : 0x1L;
        long capsBit = sCapsBit != 0L ? sCapsBit : 0x20000000000L;
        long allShiftMask = shiftBit | capsBit | sShiftLockBit | sCapsLockBit;
        Object builder = GboardBridge.createKeyMappingBuilder();
        for (Map.Entry<Integer, RuleKeyOverride> en : matched.entrySet()) {
            int vid = en.getKey();
            RuleKeyOverride ov = en.getValue();
            long[] states = GboardBridge.getMappingEntryStates(cachedBaseMapping, vid);
            if (states == null || states.length == 0) {
                states = new long[] {0L};
            }
            boolean handledShift = false;
            boolean handledCaps = false;
            for (long st : states) {
                SoftKeyDef src = GboardBridge.getMappingSoftKey(cachedBaseMapping, vid, st);
                if (src == null) continue;
                // Avoid overwriting unrelated page states (SUB_CATEGORY_*, ALT, etc.)
                if (st != 0L && (st & ~allShiftMask) != 0L) {
                    continue;
                }
                boolean shifted = (st & allShiftMask) != 0L;
                if (st == shiftBit) handledShift = true;
                if (st == capsBit) handledCaps = true;
                SoftKeyDef transformed = transformSoftKey(src, ov, st == 0L ? false : shifted);
                GboardBridge.addKeyMapping(builder, vid, transformed, new long[] {st});
            }
            if (!handledShift || !handledCaps) {
                SoftKeyDef baseSrc = GboardBridge.getMappingSoftKey(cachedBaseMapping, vid, 0L);
                if (baseSrc != null) {
                    SoftKeyDef shSk = transformSoftKey(baseSrc, ov, true);
                    long[] missing;
                    if (!handledShift && !handledCaps) {
                        missing = (shiftBit == capsBit) ? new long[] {shiftBit} : new long[] {shiftBit, capsBit};
                    } else if (!handledShift) {
                        missing = new long[] {shiftBit};
                    } else {
                        missing = new long[] {capsBit};
                    }
                    GboardBridge.addKeyMapping(builder, vid, shSk, missing);
                }
            }
        }
        KeyMappingDef overlay = GboardBridge.finishKeyMapping(builder);
        kb.applyDynamicOverlay(overlay);
        hasActiveOverride = true;
        lastAppliedMode = m;
        lastAppliedContext = ctx;
    }

    private SoftKeyDef transformSoftKey(SoftKeyDef baseSk, RuleKeyOverride ov, boolean shifted) {
        String press = shifted ? ov.shiftPress : ov.press;
        String visLbl = shifted ? ov.shiftLabel : ov.label;
        String[] popups = shifted ? (ov.shiftPopups != null ? ov.shiftPopups : ov.popups) : ov.popups;
        String[] popupLbls = shifted ? (ov.shiftPopupLabels != null ? ov.shiftPopupLabels : ov.popupLabels) : ov.popupLabels;

        String[] baseLbls = GboardBridge.getSoftKeyLabels(baseSk);
        int[] baseLblLocs = GboardBridge.getSoftKeyLabelLocs(baseSk);
        String[] newLbls;
        int[] newLblLocs;
        if (baseLblLocs.length > 0 && baseLbls.length > 0) {
            int cnt = Math.min(baseLblLocs.length, baseLbls.length);
            newLbls = new String[cnt];
            newLblLocs = new int[cnt];
            System.arraycopy(baseLblLocs, 0, newLblLocs, 0, cnt);
            System.arraycopy(baseLbls, 0, newLbls, 0, cnt);
            if (!visLbl.isEmpty()) newLbls[0] = visLbl;
        } else if (!visLbl.isEmpty()) {
            newLbls = new String[] {visLbl};
            newLblLocs = new int[] {defaultLabelId};
        } else {
            newLbls = new String[0];
            newLblLocs = new int[0];
        }

        ActionDef[] srcActs = GboardBridge.getSoftKeyActions(baseSk);
        List<ActionDef> dstList = new ArrayList<>(srcActs.length + 1);
        boolean handledPress = false;
        boolean handledLongPress = false;
        boolean hasLongPressPopups = popups != null && popups.length > 0;
        for (int i = 0; i < srcActs.length; i++) {
            ActionDef a = srcActs[i];
            String atype = GboardBridge.getActionTypeName(a);
            if ("PRESS".equals(atype) && !press.isEmpty()) {
                handledPress = true;
                boolean letters = !suppressAutocorrect && StudioTextUtils.isAllLetters(press);
                int kc = letters ? -10043 : -10009;
                String intent = letters ? "DECODE" : "COMMIT";
                String pLbl = !visLbl.isEmpty() ? visLbl : press;
                dstList.add(GboardBridge.buildActionDef(
                    "PRESS", new int[] {kc}, new String[] {intent}, new Object[] {press},
                    new String[] {pLbl}, new int[] {0},
                    GboardBridge.getActionPopupLayoutId(a),
                    GboardBridge.isActionOnDown(a), GboardBridge.isActionRepeatable(a), false
                ));
            } else if ("LONG_PRESS".equals(atype) && hasLongPressPopups) {
                handledLongPress = true;
                int origPopLayout = GboardBridge.getActionPopupLayoutId(a);
                int popLayout = (rectPopupLayoutId != 0) ? rectPopupLayoutId : origPopLayout;
                dstList.add(buildDynamicLongPressAction(
                    popups, popupLbls, popLayout,
                    GboardBridge.isActionOnDown(a), GboardBridge.isActionRepeatable(a)
                ));
            } else {
                dstList.add(a);
            }
        }
        if (!handledPress && !press.isEmpty()) {
            boolean letters = !suppressAutocorrect && StudioTextUtils.isAllLetters(press);
            int kc = letters ? -10043 : -10009;
            String intent = letters ? "DECODE" : "COMMIT";
            String pLbl = !visLbl.isEmpty() ? visLbl : press;
            dstList.add(0, GboardBridge.buildActionDef(
                "PRESS", new int[] {kc}, new String[] {intent}, new Object[] {press},
                new String[] {pLbl}, new int[] {0}, 0, false, false, false
            ));
        }
        if (!handledLongPress && hasLongPressPopups) {
            dstList.add(buildDynamicLongPressAction(popups, popupLbls, rectPopupLayoutId, false, false));
        }
        String timing = GboardBridge.getSoftKeyPopupTiming(baseSk);
        if (hasLongPressPopups && "NONE".equals(timing)) {
            timing = "ON_TOUCH";
        }
        return GboardBridge.buildSoftKeyDef(
            baseSk.g, baseSk.h, dstList.toArray(new ActionDef[0]),
            newLblLocs, newLbls,
            GboardBridge.getSoftKeyIconLocs(baseSk), GboardBridge.getSoftKeyIconIds(baseSk),
            timing,
            GboardBridge.getSoftKeySlideSensitivity(baseSk),
            GboardBridge.getSoftKeyMultiTouch(baseSk),
            GboardBridge.getSoftKeyDisableLiftToTap(baseSk),
            GboardBridge.getSoftKeySpan(baseSk),
            255, null
        );
    }

    private static ActionDef buildDynamicLongPressAction(
        String[] popups, String[] popupLbls, int popLayout, boolean onDown, boolean repeatable
    ) {
        int[] kcs = new int[popups.length];
        String[] ints = new String[popups.length];
        Object[] datas = new Object[popups.length];
        String[] lbls = new String[popups.length];
        int[] icons = new int[popups.length];
        Arrays.fill(kcs, -10009);
        Arrays.fill(ints, "COMMIT");
        for (int p = 0; p < popups.length; p++) {
            String ps = popups[p] != null ? popups[p] : "";
            datas[p] = ps;
            lbls[p] = (popupLbls != null && p < popupLbls.length && popupLbls[p] != null && !popupLbls[p].isEmpty())
                ? popupLbls[p] : ps;
        }
        return GboardBridge.buildActionDef(
            "LONG_PRESS", kcs, ints, datas, lbls, icons, popLayout, onDown, repeatable, false
        );
    }

    public static ExtractedRules extractNormalizedRules(LayoutSpec spec, List<String> errorsOut) {
        if (errorsOut == null) errorsOut = new ArrayList<>();
        ExtractedRules result = new ExtractedRules();
        if (spec == null || spec.rows == null) return result;

        Map<String, int[]> idToCoord = new HashMap<>();
        Map<String, List<int[]>> charToCoords = new HashMap<>();
        for (int r = 0; r < spec.rows.size(); r++) {
            List<KeySpec> row = spec.rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                KeySpec k = row.get(c);
                if (k.spacer) continue;
                int[] coord = new int[] {r, c};
                if (k.id != null && !k.id.trim().isEmpty()) {
                    String tid = k.id.trim();
                    if (!idToCoord.containsKey(tid)) idToCoord.put(tid, coord);
                }
                if (k.charVal != null && !k.charVal.isEmpty()) {
                    List<int[]> cl = charToCoords.get(k.charVal);
                    if (cl == null) {
                        cl = new ArrayList<>();
                        charToCoords.put(k.charVal, cl);
                    }
                    cl.add(coord);
                }
            }
        }

        List<CompiledRule> collected = new ArrayList<>();
        int[] seqBox = new int[] {0};

        JSONObject dynObj = spec.dynamicRules;
        JSONObject topDefaults = new JSONObject();
        if (dynObj != null) {
            result.resetOnSpace = dynObj.optBoolean("reset_on_space", true);
            result.resetOnEnter = dynObj.optBoolean("reset_on_enter", true);
            result.clearModeOnType = dynObj.optBoolean("clear_mode_on_type", true);
            for (String dk : new String[] {"press", "char", "shift_press", "shift_char", "label", "auto_case", "priority"}) {
                if (dynObj.has(dk)) try { topDefaults.put(dk, dynObj.opt(dk)); } catch (Exception ignored) {}
            }
            JSONArray rArr = dynObj.optJSONArray("rules");
            if (rArr != null) {
                for (int i = 0; i < rArr.length(); i++) {
                    JSONObject ro = rArr.optJSONObject(i);
                    if (ro != null) {
                        parseRuleObject(ro, "dynamic_rules.rules[" + i + "]", null, topDefaults, null, spec.rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                    } else {
                        errorsOut.add("dynamic_rules.rules[" + i + "] must be an object.");
                    }
                }
            }
            if (dynObj.has("patterns") && !dynObj.isNull("patterns")) {
                JSONArray patArr = dynObj.optJSONArray("patterns");
                if (patArr != null) {
                    parsePatternsArray(patArr, topDefaults, spec.rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                } else {
                    errorsOut.add("dynamic_rules.patterns must be a list.");
                }
            }
            JSONObject modesObj = dynObj.optJSONObject("modes");
            if (modesObj != null) {
                parseTopModes(modesObj, topDefaults, spec.rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
            }
            JSONObject afterObj = dynObj.optJSONObject("after");
            if (afterObj != null) {
                parseTopAfter(afterObj, null, topDefaults, spec.rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
            }
        }

        // Inline key.dynamic definitions
        for (int r = 0; r < spec.rows.size(); r++) {
            List<KeySpec> row = spec.rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                KeySpec k = row.get(c);
                if (k.spacer || k.dynamicSpec == null) continue;
                int[] coord = new int[] {r, c};
                String kCtx = "Row " + (r + 1) + " Key " + (c + 1) + " dynamic";
                if (k.dynamicSpec instanceof JSONArray) {
                    JSONArray arr = (JSONArray) k.dynamicSpec;
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject item = arr.optJSONObject(i);
                        if (item != null) {
                            parseRuleObject(item, kCtx + "[" + i + "]", coord, topDefaults, null, spec.rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                        } else {
                            errorsOut.add(kCtx + "[" + i + "] must be an object.");
                        }
                    }
                } else if (k.dynamicSpec instanceof JSONObject) {
                    JSONObject dobj = (JSONObject) k.dynamicSpec;
                    parseInlineDynamicDict(dobj, kCtx, coord, topDefaults, spec.rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                } else {
                    errorsOut.add(kCtx + " must be an object or list.");
                }
            }
        }

        // Expand auto_case rules without overriding explicit uppercase rules
        Map<String, Set<String>> explicitViews = new HashMap<>();
        for (CompiledRule cr : collected) {
            String key = cr.whenMode + "\0" + cr.suffix + "\0" + cr.suffixRegex;
            Set<String> vs = explicitViews.get(key);
            if (vs == null) {
                vs = new HashSet<>();
                explicitViews.put(key, vs);
            }
            for (RuleKeyOverride ov : cr.keys) vs.add(ov.viewName);
        }
        List<CompiledRule> expanded = new ArrayList<>(collected);
        for (CompiledRule cr : collected) {
            if (cr.autoCase && !cr.suffix.isEmpty()) {
                String uSuf = StudioTextUtils.smartUpper(cr.suffix);
                if (!uSuf.equals(cr.suffix)) {
                    Set<String> already = explicitViews.getOrDefault(cr.whenMode + "\0" + uSuf + "\0" + cr.suffixRegex, Collections.emptySet());
                    CompiledRule mirror = new CompiledRule();
                    mirror.whenMode = cr.whenMode;
                    mirror.suffix = uSuf;
                    mirror.suffixRegex = cr.suffixRegex;
                    mirror.compiledSuffixPattern = cr.compiledSuffixPattern;
                    mirror.priority = cr.priority;
                    mirror.autoCase = false;
                    mirror.seq = seqBox[0]++;
                    for (RuleKeyOverride ov : cr.keys) {
                        if (!already.contains(ov.viewName)) {
                            RuleKeyOverride uc = ov.uppercaseCopy();
                            recordEntryCoords(uc, result);
                            mirror.keys.add(uc);
                        }
                    }
                    if (!mirror.keys.isEmpty()) expanded.add(mirror);
                }
            }
        }

        Collections.sort(expanded, new Comparator<CompiledRule>() {
            @Override
            public int compare(CompiledRule a, CompiledRule b) {
                int c = Integer.compare(b.priority, a.priority);
                if (c != 0) return c;
                int am = a.whenMode.isEmpty() ? 0 : 1;
                int bm = b.whenMode.isEmpty() ? 0 : 1;
                if (am != bm) return Integer.compare(bm, am);
                return Integer.compare(a.seq, b.seq);
            }
        });
        result.rules = expanded;
        return result;
    }

    private static void parsePatternsArray(
        JSONArray patArr, JSONObject topDefaults,
        List<List<KeySpec>> rows, Map<String, int[]> idToCoord, Map<String, List<int[]>> charToCoords,
        List<CompiledRule> collected, int[] seqBox, ExtractedRules result, List<String> errorsOut
    ) {
        for (int i = 0; i < patArr.length(); i++) {
            String ctx = "dynamic_rules.patterns[" + i + "]";
            JSONObject po = patArr.optJSONObject(i);
            if (po == null) {
                errorsOut.add(ctx + " must be an object.");
                continue;
            }
            String rawType = po.isNull("type") ? "" : po.optString("type", "").trim();
            String pType = rawType.toLowerCase(Locale.ROOT);
            if ("append".equals(pType)) {
                parseAppendPattern(po, ctx, topDefaults, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
            } else if ("charmap".equals(pType) || "char_map".equals(pType)) {
                parseCharmapPattern(po, ctx, topDefaults, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
            } else {
                errorsOut.add(ctx + ": unknown pattern type '" + rawType + "' (expected 'append' or 'charmap').");
            }
        }
    }

    private static Integer optNonZeroPriority(JSONObject po, JSONObject defaults) {
        if (po != null && po.has("priority") && !po.isNull("priority")) {
            int p = po.optInt("priority", 0);
            return p != 0 ? Integer.valueOf(p) : null;
        }
        Integer dp = optInt(defaults, "priority");
        return (dp != null && dp.intValue() != 0) ? dp : null;
    }

    private static void parseAppendPattern(
        JSONObject po, String ctx, JSONObject topDefaults,
        List<List<KeySpec>> rows, Map<String, int[]> idToCoord, Map<String, List<int[]>> charToCoords,
        List<CompiledRule> collected, int[] seqBox, ExtractedRules result, List<String> errorsOut
    ) {
        List<String> triggers = new ArrayList<>();
        Object trigRaw = po.has("triggers") ? po.opt("triggers") : null;
        if (trigRaw instanceof JSONArray) {
            JSONArray ta = (JSONArray) trigRaw;
            for (int i = 0; i < ta.length(); i++) {
                String t = ta.isNull(i) ? "" : ta.optString(i, "");
                if (!t.isEmpty()) triggers.add(t);
            }
        } else if (trigRaw instanceof String) {
            String t = (String) trigRaw;
            if (!t.isEmpty()) triggers.add(t);
        }
        if (triggers.isEmpty()) {
            errorsOut.add(ctx + " ('append') requires non-empty 'triggers'.");
            return;
        }
        String appendStr = po.isNull("append") ? "" : po.optString("append", "");
        if (appendStr.isEmpty()) {
            errorsOut.add(ctx + " ('append') requires non-empty 'append'.");
            return;
        }
        String targetRef = po.isNull("target") ? "" : po.optString("target", "").trim();
        Object modeRaw = po.has("mode") && !po.isNull("mode") ? po.opt("mode")
            : (po.has("when_mode") && !po.isNull("when_mode") ? po.opt("when_mode") : "");
        boolean matchCase = po.optBoolean("match_case", true);
        Integer explicitPri = optNonZeroPriority(po, topDefaults);

        for (String t : triggers) {
            String effTarget = !targetRef.isEmpty() ? targetRef : t;
            String[] vOut = new String[1];
            String[] tErr = new String[1];
            int[] coord = resolveTargetSpec(effTarget, rows, idToCoord, charToCoords, null, vOut, tErr);
            if (vOut[0] == null) {
                errorsOut.add(ctx + " target '" + effTarget + "' " + tErr[0] + ".");
                continue;
            }
            RuleKeyOverride ov = new RuleKeyOverride();
            ov.viewName = vOut[0];
            if (coord != null) {
                ov.row = coord[0];
                ov.col = coord[1];
            }
            String outStr = t + appendStr;
            String[] clp = StudioTextUtils.splitDiacriticCharAndLabel(outStr, outStr);
            ov.press = clp[0];
            ov.label = clp[1] != null ? clp[1] : outStr;
            String upOut = StudioTextUtils.smartUpper(outStr);
            String[] uclp = StudioTextUtils.splitDiacriticCharAndLabel(upOut, upOut);
            ov.shiftPress = uclp[0];
            ov.shiftLabel = uclp[1] != null ? uclp[1] : upOut;
            ov.replacePrefix = true;
            recordEntryCoords(ov, result);
            addExpandedRule(modeRaw, t, "", explicitPri, false, Collections.singletonList(ov), collected, seqBox, ctx, errorsOut);

            if (matchCase) {
                String upT = StudioTextUtils.smartUpper(t);
                if (!upT.equals(t)) {
                    String upView = vOut[0];
                    int[] upCoord = coord;
                    if (targetRef.isEmpty()) {
                        String[] uvOut = new String[1];
                        String[] utErr = new String[1];
                        int[] uc = resolveTargetSpec(upT, rows, idToCoord, charToCoords, null, uvOut, utErr);
                        if (uvOut[0] != null) {
                            upView = uvOut[0];
                            upCoord = uc;
                        }
                    }
                    RuleKeyOverride uov = new RuleKeyOverride();
                    uov.viewName = upView;
                    if (upCoord != null) {
                        uov.row = upCoord[0];
                        uov.col = upCoord[1];
                    }
                    String upperOut = upT + StudioTextUtils.smartUpper(appendStr);
                    String[] upperClp = StudioTextUtils.splitDiacriticCharAndLabel(upperOut, upperOut);
                    uov.press = upperClp[0];
                    uov.label = upperClp[1] != null ? upperClp[1] : upperOut;
                    uov.shiftPress = uov.press;
                    uov.shiftLabel = uov.label;
                    uov.replacePrefix = true;
                    recordEntryCoords(uov, result);
                    addExpandedRule(modeRaw, upT, "", explicitPri, false, Collections.singletonList(uov), collected, seqBox, ctx, errorsOut);
                }
            }
        }
    }

    private static void parseCharmapPattern(
        JSONObject po, String ctx, JSONObject topDefaults,
        List<List<KeySpec>> rows, Map<String, int[]> idToCoord, Map<String, List<int[]>> charToCoords,
        List<CompiledRule> collected, int[] seqBox, ExtractedRules result, List<String> errorsOut
    ) {
        JSONArray fromArr = po.optJSONArray("from");
        JSONArray toArr = po.optJSONArray("to");
        if (fromArr == null || toArr == null || fromArr.length() == 0 || toArr.length() == 0) {
            errorsOut.add(ctx + " ('charmap') requires non-empty 'from' and 'to' lists.");
            return;
        }
        if (fromArr.length() != toArr.length()) {
            errorsOut.add(ctx + " ('charmap') requires 'from' and 'to' to have equal length ("
                + fromArr.length() + " != " + toArr.length() + ").");
            return;
        }
        Object modeRaw = po.has("mode") && !po.isNull("mode") ? po.opt("mode")
            : (po.has("when_mode") && !po.isNull("when_mode") ? po.opt("when_mode") : "");
        Set<String> suffixSet = new LinkedHashSet<>();
        if (po.has("suffix") && !po.isNull("suffix")) {
            Object sr = po.opt("suffix");
            if (sr instanceof JSONArray) {
                for (String s : toStringList((JSONArray) sr)) {
                    if (!s.isEmpty()) suffixSet.add(s);
                }
            } else {
                String s = sr.toString();
                if (!s.isEmpty()) suffixSet.add(s);
            }
        }
        if (po.has("suffixes") && !po.isNull("suffixes")) {
            Object srs = po.opt("suffixes");
            if (srs instanceof JSONArray) {
                for (String s : toStringList((JSONArray) srs)) {
                    if (!s.isEmpty()) suffixSet.add(s);
                }
            } else {
                String s = srs.toString();
                if (!s.isEmpty()) suffixSet.add(s);
            }
        }
        JSONArray sufList = new JSONArray();
        if (suffixSet.isEmpty()) {
            sufList.put("");
        } else {
            for (String s : suffixSet) sufList.put(s);
        }
        boolean replacePrefix = po.optBoolean("replace_prefix", false);
        boolean autoCase = po.optBoolean("auto_case", true);
        Integer explicitPri = optNonZeroPriority(po, topDefaults);

        List<RuleKeyOverride> normKeys = new ArrayList<>();
        for (int i = 0; i < fromArr.length(); i++) {
            String f = fromArr.isNull(i) ? "" : fromArr.optString(i, "");
            String t = toArr.isNull(i) ? "" : toArr.optString(i, "");
            if (f.isEmpty()) {
                errorsOut.add(ctx + " from[" + i + "] must not be empty.");
                continue;
            }
            String[] vOut = new String[1];
            String[] tErr = new String[1];
            int[] coord = resolveTargetSpec(f, rows, idToCoord, charToCoords, null, vOut, tErr);
            if (vOut[0] == null) {
                errorsOut.add(ctx + " from[" + i + "] ('" + f + "') " + tErr[0] + ".");
                continue;
            }
            RuleKeyOverride ov = new RuleKeyOverride();
            ov.viewName = vOut[0];
            if (coord != null) {
                ov.row = coord[0];
                ov.col = coord[1];
            }
            String[] clp = StudioTextUtils.splitDiacriticCharAndLabel(t, t);
            ov.press = clp[0];
            ov.label = clp[1] != null ? clp[1] : t;
            ov.replacePrefix = replacePrefix;
            if (autoCase) {
                String upT = StudioTextUtils.smartUpper(t);
                String[] uclp = StudioTextUtils.splitDiacriticCharAndLabel(upT, upT);
                ov.shiftPress = uclp[0];
                ov.shiftLabel = uclp[1] != null ? uclp[1] : upT;
            } else {
                ov.shiftPress = ov.press;
                ov.shiftLabel = ov.label;
            }
            recordEntryCoords(ov, result);
            normKeys.add(ov);
        }
        addExpandedRule(modeRaw, sufList, "", explicitPri, autoCase, normKeys, collected, seqBox, ctx, errorsOut);
    }

    private static void parseTopModes(
        JSONObject modesObj, JSONObject topDefaults,
        List<List<KeySpec>> rows, Map<String, int[]> idToCoord, Map<String, List<int[]>> charToCoords,
        List<CompiledRule> collected, int[] seqBox, ExtractedRules result, List<String> errorsOut
    ) {
        Iterator<String> it = modesObj.keys();
        while (it.hasNext()) {
            String mName = it.next();
            Object mVal = modesObj.opt(mName);
            String ctx = "dynamic_rules.modes['" + mName + "']";
            if (mVal instanceof JSONArray) {
                JSONObject synth = new JSONObject();
                try {
                    synth.put("when_mode", mName);
                    synth.put("keys", mVal);
                } catch (Exception ignored) {}
                parseRuleObject(synth, ctx, null, topDefaults, mName, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
            } else if (mVal instanceof JSONObject) {
                JSONObject mObj = (JSONObject) mVal;
                boolean isContainer = false;
                for (String ck : new String[] {"keys", "set_keys", "set", "rules", "after", "suffixes"}) {
                    if (mObj.has(ck) && !idToCoord.containsKey(ck) && !charToCoords.containsKey(ck)) {
                        isContainer = true;
                        break;
                    }
                }
                if (isContainer) {
                    JSONObject subDefs = mergeDefaults(topDefaults, mObj);
                    if (mObj.has("keys") || mObj.has("set_keys") || mObj.has("set")) {
                        parseRuleObject(mObj, ctx, null, subDefs, mName, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                    }
                    for (String sk : new String[] {"after", "suffixes"}) {
                        JSONObject aObj = mObj.optJSONObject(sk);
                        if (aObj != null) {
                            parseTopAfter(aObj, mName, subDefs, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                        }
                    }
                    JSONArray subRules = mObj.optJSONArray("rules");
                    if (subRules != null) {
                        for (int i = 0; i < subRules.length(); i++) {
                            JSONObject sr = subRules.optJSONObject(i);
                            if (sr != null) {
                                parseRuleObject(sr, ctx + ".rules[" + i + "]", null, subDefs, mName, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                            }
                        }
                    }
                } else {
                    parseTargetMap(mObj, ctx, mName, "", topDefaults, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                }
            } else {
                errorsOut.add(ctx + " must be an object or keys list.");
            }
        }
    }

    private static void parseTopAfter(
        JSONObject afterObj, String forcedMode, JSONObject defaults,
        List<List<KeySpec>> rows, Map<String, int[]> idToCoord, Map<String, List<int[]>> charToCoords,
        List<CompiledRule> collected, int[] seqBox, ExtractedRules result, List<String> errorsOut
    ) {
        Iterator<String> it = afterObj.keys();
        while (it.hasNext()) {
            String sufVal = it.next();
            Object tgtVal = afterObj.opt(sufVal);
            String ctx = "after['" + sufVal + "']";
            if (tgtVal instanceof JSONArray) {
                JSONObject synth = new JSONObject();
                try {
                    if (forcedMode != null) {
                        synth.put("when_mode", forcedMode);
                    }
                    synth.put("suffix", sufVal);
                    synth.put("keys", tgtVal);
                } catch (Exception ignored) {}
                parseRuleObject(synth, ctx, null, defaults, forcedMode, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
            } else if (tgtVal instanceof JSONObject) {
                JSONObject aObj = (JSONObject) tgtVal;
                boolean isContainer = false;
                for (String ck : new String[] {"keys", "set_keys", "set", "rules", "press", "char", "label"}) {
                    if (aObj.has(ck) && !idToCoord.containsKey(ck) && !charToCoords.containsKey(ck)) {
                        isContainer = true;
                        break;
                    }
                }
                if (isContainer) {
                    JSONObject subDefs = mergeDefaults(defaults, aObj);
                    if (aObj.has("keys") || aObj.has("set_keys") || aObj.has("set") || aObj.has("press") || aObj.has("char") || aObj.has("label")) {
                        try {
                            JSONObject copy = new JSONObject(aObj.toString());
                            copy.put("suffix", sufVal);
                            if (forcedMode != null && !forcedMode.isEmpty() && !copy.has("when_mode") && !copy.has("mode")) {
                                copy.put("when_mode", forcedMode);
                            }
                            parseRuleObject(copy, ctx, null, subDefs, forcedMode, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                        } catch (Exception ignored) {}
                    }
                    JSONArray subRules = aObj.optJSONArray("rules");
                    if (subRules != null) {
                        for (int i = 0; i < subRules.length(); i++) {
                            JSONObject sr = subRules.optJSONObject(i);
                            if (sr != null) {
                                try {
                                    JSONObject copy = new JSONObject(sr.toString());
                                    if (!copy.has("suffix")) copy.put("suffix", sufVal);
                                    parseRuleObject(copy, ctx + ".rules[" + i + "]", null, subDefs, forcedMode, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                                } catch (Exception ignored) {}
                            }
                        }
                    }
                } else {
                    parseTargetMap(aObj, ctx, forcedMode, sufVal, defaults, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                }
            } else {
                errorsOut.add(ctx + " must map target -> override or be a keys list.");
            }
        }
    }

    private static void parseInlineDynamicDict(
        JSONObject dyn, String kCtx, int[] coord, JSONObject topDefaults,
        List<List<KeySpec>> rows, Map<String, int[]> idToCoord, Map<String, List<int[]>> charToCoords,
        List<CompiledRule> collected, int[] seqBox, ExtractedRules result, List<String> errorsOut
    ) {
        JSONObject kDefs = mergeDefaults(topDefaults, dyn);
        boolean hasContainers = dyn.has("after") || dyn.has("suffixes") || dyn.has("modes") || dyn.has("when_modes") || dyn.has("rules");
        if (!hasContainers) {
            parseRuleObject(dyn, kCtx, coord, topDefaults, null, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
            return;
        }
        Object wmTop = (dyn.has("when_mode") && !dyn.isNull("when_mode")) ? dyn.opt("when_mode")
            : ((dyn.has("mode") && !dyn.isNull("mode")) ? dyn.opt("mode") : "");
        String vname = "gl_key_" + coord[0] + "_" + coord[1];
        for (String sufKey : new String[] {"after", "suffixes"}) {
            if (!dyn.has(sufKey) || dyn.isNull(sufKey)) continue;
            JSONObject smap = dyn.optJSONObject(sufKey);
            if (smap == null) {
                errorsOut.add(kCtx + "." + sufKey + " must be an object.");
                continue;
            }
            Iterator<String> it = smap.keys();
            while (it.hasNext()) {
                String sufStr = it.next();
                Object ovSpec = smap.opt(sufStr);
                String[] errOut = new String[1];
                RuleKeyOverride entry = normalizeOverrideEntry(ovSpec, vname, coord, kDefs, errOut);
                if (entry == null) {
                    errorsOut.add(kCtx + "." + sufKey + "['" + sufStr + "'] " + errOut[0] + ".");
                    continue;
                }
                recordEntryCoords(entry, result);
                addExpandedRule(wmTop, sufStr, optInt(kDefs, "priority"), kDefs.optBoolean("auto_case", false), Collections.singletonList(entry), collected, seqBox);
            }
        }
        for (String mk : new String[] {"modes", "when_modes"}) {
            if (!dyn.has(mk) || dyn.isNull(mk)) continue;
            JSONObject mmap = dyn.optJSONObject(mk);
            if (mmap == null) {
                errorsOut.add(kCtx + "." + mk + " must be an object.");
                continue;
            }
            Iterator<String> it = mmap.keys();
            while (it.hasNext()) {
                String mStr = it.next();
                Object ovSpec = mmap.opt(mStr);
                if (ovSpec instanceof JSONObject) {
                    JSONObject mo = (JSONObject) ovSpec;
                    if (mo.has("after") || mo.has("suffixes") || mo.has("rules")) {
                        JSONObject subDefs = mergeDefaults(kDefs, mo);
                        for (String ok : new String[] {"press", "char", "label", "popup", "popups", "shift_press", "shift_char", "shift_label", "shift_popup", "shift_popups"}) {
                            if (mo.has(ok)) {
                                String[] errOut = new String[1];
                                RuleKeyOverride baseEntry = normalizeOverrideEntry(mo, vname, coord, subDefs, errOut);
                                if (baseEntry != null) {
                                    recordEntryCoords(baseEntry, result);
                                    addExpandedRule(mStr, optVal(mo, "suffix"), optInt(subDefs, "priority"), subDefs.optBoolean("auto_case", false), Collections.singletonList(baseEntry), collected, seqBox);
                                } else {
                                    errorsOut.add(kCtx + "." + mk + "['" + mStr + "'] " + errOut[0] + ".");
                                }
                                break;
                            }
                        }
                        for (String sk : new String[] {"after", "suffixes"}) {
                            JSONObject subA = mo.optJSONObject(sk);
                            if (subA != null) {
                                Iterator<String> sit = subA.keys();
                                while (sit.hasNext()) {
                                    String ss = sit.next();
                                    String[] errOut = new String[1];
                                    RuleKeyOverride en = normalizeOverrideEntry(subA.opt(ss), vname, coord, subDefs, errOut);
                                    if (en != null) {
                                        recordEntryCoords(en, result);
                                        addExpandedRule(mStr, ss, optInt(subDefs, "priority"), subDefs.optBoolean("auto_case", false), Collections.singletonList(en), collected, seqBox);
                                    } else {
                                        errorsOut.add(kCtx + "." + mk + "['" + mStr + "']." + sk + "['" + ss + "'] " + errOut[0] + ".");
                                    }
                                }
                            }
                        }
                        JSONArray sr = mo.optJSONArray("rules");
                        if (sr != null) {
                            for (int i = 0; i < sr.length(); i++) {
                                JSONObject subR = sr.optJSONObject(i);
                                if (subR != null) {
                                    parseRuleObject(subR, kCtx + "." + mk + "['" + mStr + "'].rules[" + i + "]", coord, subDefs, mStr, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                                }
                            }
                        }
                        continue;
                    }
                }
                String[] errOut = new String[1];
                RuleKeyOverride en = normalizeOverrideEntry(ovSpec, vname, coord, kDefs, errOut);
                if (en == null) {
                    errorsOut.add(kCtx + "." + mk + "['" + mStr + "'] " + errOut[0] + ".");
                    continue;
                }
                recordEntryCoords(en, result);
                Object sufV = (ovSpec instanceof JSONObject) ? optVal((JSONObject) ovSpec, "suffix") : "";
                Integer priV = (ovSpec instanceof JSONObject) ? optInt((JSONObject) ovSpec, "priority") : optInt(kDefs, "priority");
                if (priV == null) priV = optInt(kDefs, "priority");
                boolean acV = (ovSpec instanceof JSONObject) ? ((JSONObject) ovSpec).optBoolean("auto_case", kDefs.optBoolean("auto_case", false)) : kDefs.optBoolean("auto_case", false);
                addExpandedRule(mStr, sufV, priV, acV, Collections.singletonList(en), collected, seqBox);
            }
        }
        if (dyn.has("rules") && !dyn.isNull("rules")) {
            JSONArray ra = dyn.optJSONArray("rules");
            if (ra == null) {
                errorsOut.add(kCtx + ".rules must be a list.");
            } else {
                for (int i = 0; i < ra.length(); i++) {
                    JSONObject subR = ra.optJSONObject(i);
                    if (subR != null) {
                        parseRuleObject(subR, kCtx + ".rules[" + i + "]", coord, kDefs, null, rows, idToCoord, charToCoords, collected, seqBox, result, errorsOut);
                    }
                }
            }
        }
    }

    private static void parseRuleObject(
        JSONObject rule, String ctx, int[] fallbackCoord, JSONObject defaults, String forcedMode,
        List<List<KeySpec>> rows, Map<String, int[]> idToCoord, Map<String, List<int[]>> charToCoords,
        List<CompiledRule> collected, int[] seqBox, ExtractedRules result, List<String> errorsOut
    ) {
        Object wmRaw = forcedMode != null ? forcedMode
            : (rule.has("when_mode") && !rule.isNull("when_mode") ? rule.opt("when_mode")
            : (rule.has("mode") && !rule.isNull("mode") ? rule.opt("mode")
            : (defaults.has("when_mode") && !defaults.isNull("when_mode") ? defaults.opt("when_mode")
            : (defaults.has("mode") && !defaults.isNull("mode") ? defaults.opt("mode") : ""))));
        Object sufRaw = rule.has("suffix") && !rule.isNull("suffix") ? rule.opt("suffix")
            : (rule.has("context_ends_with") && !rule.isNull("context_ends_with") ? rule.opt("context_ends_with")
            : optVal(rule, "after_text"));
        String sfxRegex = (rule.has("suffix_regex") && !rule.isNull("suffix_regex")) ? rule.optString("suffix_regex", "")
            : optStr(rule, "match", "");
        Integer pri = (rule.has("priority") && !rule.isNull("priority"))
            ? Integer.valueOf(rule.optInt("priority"))
            : optInt(defaults, "priority");
        boolean ac = rule.has("auto_case") ? rule.optBoolean("auto_case") : defaults.optBoolean("auto_case", false);

        List<RuleKeyOverride> normKeys = new ArrayList<>();
        Object keysRaw = rule.has("keys") && !rule.isNull("keys") ? rule.opt("keys")
            : (rule.has("set_keys") && !rule.isNull("set_keys") ? rule.opt("set_keys") : rule.opt("set"));
        JSONArray targetsList = (keysRaw instanceof JSONArray) ? (JSONArray) keysRaw : null;
        JSONObject targetsMap = (keysRaw instanceof JSONObject) ? (JSONObject) keysRaw : null;
        if (targetsList != null) {
            if (targetsList.length() == 0) {
                errorsOut.add(ctx + " has empty 'keys' list.");
                return;
            }
            for (int i = 0; i < targetsList.length(); i++) {
                JSONObject kspec = targetsList.optJSONObject(i);
                if (kspec == null) {
                    errorsOut.add(ctx + ".keys[" + i + "] must be an object.");
                    continue;
                }
                String[] tErr = new String[1];
                String[] vOut = new String[1];
                int[] coord = resolveTargetSpec(kspec, rows, idToCoord, charToCoords, fallbackCoord, vOut, tErr);
                if (vOut[0] == null) {
                    errorsOut.add(ctx + ".keys[" + i + "] " + tErr[0] + ".");
                    continue;
                }
                String[] oErr = new String[1];
                RuleKeyOverride en = normalizeOverrideEntry(kspec, vOut[0], coord, defaults, oErr);
                if (en == null) {
                    errorsOut.add(ctx + ".keys[" + i + "] " + oErr[0] + ".");
                    continue;
                }
                recordEntryCoords(en, result);
                normKeys.add(en);
            }
        } else if (targetsMap != null) {
            if (targetsMap.length() == 0) {
                errorsOut.add(ctx + ".set must be a non-empty object.");
                return;
            }
            parseTargetEntries(targetsMap, ctx + ".set", defaults, rows, idToCoord, charToCoords, result, errorsOut, normKeys);
        } else {
            String[] tErr = new String[1];
            String[] vOut = new String[1];
            int[] coord = resolveTargetSpec(rule, rows, idToCoord, charToCoords, fallbackCoord, vOut, tErr);
            if (vOut[0] == null) {
                errorsOut.add(ctx + " has no 'keys'/'set' and " + tErr[0] + ".");
                return;
            }
            String[] oErr = new String[1];
            RuleKeyOverride en = normalizeOverrideEntry(rule, vOut[0], coord, defaults, oErr);
            if (en == null) {
                errorsOut.add(ctx + " " + oErr[0] + ".");
                return;
            }
            recordEntryCoords(en, result);
            normKeys.add(en);
        }
        addExpandedRule(wmRaw, sufRaw, sfxRegex, pri, ac, normKeys, collected, seqBox, ctx, errorsOut);
    }

    private static void parseTargetMap(
        JSONObject tmap, String ctx, String whenMode, String suffix, JSONObject defaults,
        List<List<KeySpec>> rows, Map<String, int[]> idToCoord, Map<String, List<int[]>> charToCoords,
        List<CompiledRule> collected, int[] seqBox, ExtractedRules result, List<String> errorsOut
    ) {
        List<RuleKeyOverride> normKeys = new ArrayList<>();
        parseTargetEntries(tmap, ctx, defaults, rows, idToCoord, charToCoords, result, errorsOut, normKeys);
        addExpandedRule(whenMode, suffix, optInt(defaults, "priority"), defaults.optBoolean("auto_case", false), normKeys, collected, seqBox);
    }

    private static void parseTargetEntries(
        JSONObject tmap, String ctx, JSONObject defaults,
        List<List<KeySpec>> rows, Map<String, int[]> idToCoord, Map<String, List<int[]>> charToCoords,
        ExtractedRules result, List<String> errorsOut, List<RuleKeyOverride> normKeys
    ) {
        Iterator<String> it = tmap.keys();
        while (it.hasNext()) {
            String tref = it.next();
            String[] tErr = new String[1];
            String[] vOut = new String[1];
            int[] coord = resolveTargetSpec(tref, rows, idToCoord, charToCoords, null, vOut, tErr);
            if (vOut[0] == null) {
                errorsOut.add(ctx + "['" + tref + "'] " + tErr[0] + ".");
                continue;
            }
            String[] oErr = new String[1];
            RuleKeyOverride en = normalizeOverrideEntry(tmap.opt(tref), vOut[0], coord, defaults, oErr);
            if (en == null) {
                errorsOut.add(ctx + "['" + tref + "'] " + oErr[0] + ".");
                continue;
            }
            recordEntryCoords(en, result);
            normKeys.add(en);
        }
    }

    private static int[] resolveTargetSpec(
        Object spec, List<List<KeySpec>> rows,
        Map<String, int[]> idToCoord, Map<String, List<int[]>> charToCoords,
        int[] fallbackCoord, String[] vOut, String[] errOut
    ) {
        String ref = null;
        String rawView = null;
        if (spec instanceof String) {
            ref = (String) spec;
        } else if (spec instanceof JSONObject) {
            JSONObject o = (JSONObject) spec;
            if (o.has("row") && o.has("col")) {
                try {
                    int r = o.getInt("row");
                    int c = o.getInt("col");
                    if (r < 0 || r >= rows.size() || c < 0 || c >= rows.get(r).size()) {
                        errOut[0] = "coordinate (" + r + ", " + c + ") out of bounds";
                        return null;
                    }
                    vOut[0] = "gl_key_" + r + "_" + c;
                    return new int[] {r, c};
                } catch (Exception e) {
                    errOut[0] = "invalid row/col";
                    return null;
                }
            }
            if (o.has("target") && !o.isNull("target")) ref = o.optString("target", null);
            else if (o.has("key") && !o.isNull("key")) ref = o.optString("key", null);
            else if (o.has("id") && !o.isNull("id")) ref = o.optString("id", null);
            if (o.has("view") && !o.isNull("view")) rawView = o.optString("view", null);
        } else {
            errOut[0] = "target spec must be object or string";
            return null;
        }

        if (ref != null) {
            if (idToCoord.containsKey(ref)) {
                int[] rc = idToCoord.get(ref);
                vOut[0] = "gl_key_" + rc[0] + "_" + rc[1];
                return rc;
            }
            Matcher m = GL_KEY_RC.matcher(ref);
            if (!m.matches()) m = COMMA_RC.matcher(ref.trim());
            if (m.matches()) {
                int r = Integer.parseInt(m.group(1));
                int c = Integer.parseInt(m.group(2));
                if (r >= 0 && r < rows.size() && c >= 0 && c < rows.get(r).size()) {
                    vOut[0] = "gl_key_" + r + "_" + c;
                    return new int[] {r, c};
                }
                errOut[0] = "view coordinate '" + ref + "' out of bounds";
                return null;
            }
            List<int[]> matches = charToCoords.get(ref);
            if (matches != null && matches.size() == 1) {
                int[] rc = matches.get(0);
                vOut[0] = "gl_key_" + rc[0] + "_" + rc[1];
                return rc;
            }
            if (matches != null && matches.size() > 1) {
                errOut[0] = "target '" + ref + "' matches " + matches.size() + " keys; assign a unique 'id' or use 'row'/'col'";
                return null;
            }
            errOut[0] = "unknown target key '" + ref + "'";
            return null;
        }
        if (rawView != null && !rawView.trim().isEmpty()) {
            String vs = rawView.trim();
            Matcher m = GL_KEY_RC.matcher(vs);
            if (!m.matches()) m = COMMA_RC.matcher(vs);
            if (m.matches()) {
                int r = Integer.parseInt(m.group(1));
                int c = Integer.parseInt(m.group(2));
                if (r >= 0 && r < rows.size() && c >= 0 && c < rows.get(r).size()) {
                    vOut[0] = "gl_key_" + r + "_" + c;
                    return new int[] {r, c};
                }
            }
            if (idToCoord.containsKey(vs)) {
                int[] rc = idToCoord.get(vs);
                vOut[0] = "gl_key_" + rc[0] + "_" + rc[1];
                return rc;
            }
            vOut[0] = vs;
            return null;
        }
        if (fallbackCoord != null) {
            vOut[0] = "gl_key_" + fallbackCoord[0] + "_" + fallbackCoord[1];
            return fallbackCoord;
        }
        errOut[0] = "needs 'target', 'id', 'row'/'col', or 'view'";
        return null;
    }

    private static RuleKeyOverride normalizeOverrideEntry(
        Object rawSpec, String viewName, int[] coord, JSONObject defaults, String[] errOut
    ) {
        String dfltPress = defaults.has("press") && !defaults.isNull("press") ? defaults.optString("press")
            : (defaults.has("char") && !defaults.isNull("char") ? defaults.optString("char")
            : (defaults.has("set") && !defaults.isNull("set") ? defaults.optString("set") : null));
        String dfltSPress = defaults.has("shift_press") && !defaults.isNull("shift_press") ? defaults.optString("shift_press")
            : (defaults.has("shift_char") && !defaults.isNull("shift_char") ? defaults.optString("shift_char")
            : (defaults.has("shift") && !defaults.isNull("shift") ? defaults.optString("shift")
            : (defaults.has("shift_set") && !defaults.isNull("shift_set") ? defaults.optString("shift_set") : null)));
        String dfltLabel = defaults.has("label") && !defaults.isNull("label") ? defaults.optString("label") : null;

        String rawPress = "";
        String rawLabel = null;
        String rawShiftPress = null;
        String rawShiftLabel = null;
        List<String> rawPopups = null;
        List<String> rawShiftPopups = null;
        List<String> rawPopupLabels = null;
        List<String> rawShiftPopupLabels = null;

        if (rawSpec instanceof String) {
            if (dfltPress != null) {
                rawPress = dfltPress;
                rawLabel = (String) rawSpec;
            } else {
                rawPress = (String) rawSpec;
                rawLabel = (String) rawSpec;
            }
            rawShiftPress = dfltSPress;
        } else if (rawSpec instanceof JSONArray) {
            rawPress = dfltPress != null ? dfltPress : "";
            rawLabel = dfltLabel;
            rawShiftPress = dfltSPress;
            rawPopups = toStringList((JSONArray) rawSpec);
        } else if (rawSpec instanceof JSONObject) {
            JSONObject o = (JSONObject) rawSpec;
            if (o.has("press") && !o.isNull("press")) rawPress = o.optString("press");
            else if (o.has("char") && !o.isNull("char")) rawPress = o.optString("char");
            else if (o.has("set") && !o.isNull("set")) rawPress = o.optString("set");
            else if (dfltPress != null) rawPress = dfltPress;

            if (o.has("label") && !o.isNull("label")) rawLabel = o.optString("label");
            else rawLabel = dfltLabel;

            if (o.has("shift_press") && !o.isNull("shift_press")) rawShiftPress = o.optString("shift_press");
            else if (o.has("shift_char") && !o.isNull("shift_char")) rawShiftPress = o.optString("shift_char");
            else if (o.has("shift") && !o.isNull("shift")) rawShiftPress = o.optString("shift");
            else if (o.has("shift_set") && !o.isNull("shift_set")) rawShiftPress = o.optString("shift_set");
            else rawShiftPress = dfltSPress;

            if (o.has("shift_label") && !o.isNull("shift_label")) rawShiftLabel = o.optString("shift_label");

            Object pv = o.has("popups") ? o.opt("popups") : o.opt("popup");
            if (pv instanceof JSONArray) rawPopups = toStringList((JSONArray) pv);
            else if (pv instanceof String) rawPopups = Collections.singletonList((String) pv);
            else if (pv != null && pv != JSONObject.NULL) {
                errOut[0] = "'popup'/'popups' must be a list of strings";
                return null;
            }

            Object spv = o.has("shift_popups") ? o.opt("shift_popups") : o.opt("shift_popup");
            if (spv instanceof JSONArray) rawShiftPopups = toStringList((JSONArray) spv);
            else if (spv instanceof String) rawShiftPopups = Collections.singletonList((String) spv);
            else if (spv != null && spv != JSONObject.NULL) {
                errOut[0] = "'shift_popup'/'shift_popups' must be a list of strings";
                return null;
            }

            if (o.has("popup_labels") && !o.isNull("popup_labels")) {
                JSONArray pl = o.optJSONArray("popup_labels");
                if (pl == null) { errOut[0] = "'popup_labels' must be a list"; return null; }
                rawPopupLabels = toStringList(pl);
            }
            if (o.has("shift_popup_labels") && !o.isNull("shift_popup_labels")) {
                JSONArray spl = o.optJSONArray("shift_popup_labels");
                if (spl == null) { errOut[0] = "'shift_popup_labels' must be a list"; return null; }
                rawShiftPopupLabels = toStringList(spl);
            }
            if (o.has("replace_prefix") && !o.isNull("replace_prefix")) {
                // parsed below after constructing en
            }
        } else {
            errOut[0] = "override must be object, string, or popup list";
            return null;
        }

        RuleKeyOverride en = new RuleKeyOverride();
        if (rawSpec instanceof JSONObject && ((JSONObject) rawSpec).optBoolean("replace_prefix", false)) {
            en.replacePrefix = true;
        }
        en.viewName = viewName;
        if (coord != null) {
            en.row = coord[0];
            en.col = coord[1];
        } else {
            Matcher m = GL_KEY_RC.matcher(viewName);
            if (m.matches()) {
                en.row = Integer.parseInt(m.group(1));
                en.col = Integer.parseInt(m.group(2));
            }
        }

        String[] clp = StudioTextUtils.splitDiacriticCharAndLabel(rawPress, rawLabel);
        en.press = clp[0];
        String visLbl = clp[1] != null ? clp[1] : (rawLabel != null ? rawLabel : en.press);
        en.label = visLbl;

        String cleanSpress;
        String autoSlblFromSp = null;
        if (rawShiftPress != null) {
            String[] cls = StudioTextUtils.splitDiacriticCharAndLabel(rawShiftPress, rawShiftLabel);
            cleanSpress = cls[0];
            autoSlblFromSp = cls[1];
        } else {
            cleanSpress = !en.press.isEmpty() ? StudioTextUtils.smartUpper(en.press) : "";
        }
        String visSlbl;
        if (rawShiftLabel != null) visSlbl = rawShiftLabel;
        else if (rawShiftPress != null && rawLabel == null) visSlbl = autoSlblFromSp != null ? autoSlblFromSp : cleanSpress;
        else if (!visLbl.isEmpty()) {
            String up = StudioTextUtils.smartUpper(visLbl);
            visSlbl = !up.isEmpty() ? up : cleanSpress;
        } else {
            visSlbl = cleanSpress;
        }
        en.shiftPress = cleanSpress;
        en.shiftLabel = visSlbl;

        if (rawPopups != null && !rawPopups.isEmpty()) {
            List<String> pData = new ArrayList<>();
            List<String> pLbls = new ArrayList<>();
            boolean[] custom = new boolean[1];
            StudioTextUtils.splitDiacriticPopups(rawPopups, rawPopupLabels, pData, pLbls, custom);
            en.popups = pData.toArray(new String[0]);
            if (custom[0] || rawPopupLabels != null) en.popupLabels = pLbls.toArray(new String[0]);
            if (rawShiftPopups != null) {
                List<String> spData = new ArrayList<>();
                List<String> spLbls = new ArrayList<>();
                boolean[] sCustom = new boolean[1];
                StudioTextUtils.splitDiacriticPopups(rawShiftPopups, rawShiftPopupLabels, spData, spLbls, sCustom);
                en.shiftPopups = spData.toArray(new String[0]);
                if (sCustom[0] || rawShiftPopupLabels != null) en.shiftPopupLabels = spLbls.toArray(new String[0]);
            } else {
                en.shiftPopups = StudioTextUtils.uppercasePopupArray(en.popups);
                if (en.popupLabels != null) en.shiftPopupLabels = StudioTextUtils.uppercasePopupArray(en.popupLabels);
            }
        } else if (rawShiftPopups != null && !rawShiftPopups.isEmpty()) {
            List<String> spData = new ArrayList<>();
            List<String> spLbls = new ArrayList<>();
            boolean[] sCustom = new boolean[1];
            StudioTextUtils.splitDiacriticPopups(rawShiftPopups, rawShiftPopupLabels, spData, spLbls, sCustom);
            en.shiftPopups = spData.toArray(new String[0]);
            if (sCustom[0] || rawShiftPopupLabels != null) en.shiftPopupLabels = spLbls.toArray(new String[0]);
        }
        return en;
    }

    private static void addExpandedRule(
        Object wmRaw, Object sufRaw, Integer explicitPri, boolean autoCase,
        List<RuleKeyOverride> normKeys, List<CompiledRule> collected, int[] seqBox
    ) {
        addExpandedRule(wmRaw, sufRaw, "", explicitPri, autoCase, normKeys, collected, seqBox, "rule", null);
    }

    private static void addExpandedRule(
        Object wmRaw, Object sufRaw, String suffixRegex, Integer explicitPri, boolean autoCase,
        List<RuleKeyOverride> normKeys, List<CompiledRule> collected, int[] seqBox,
        String errCtx, List<String> errorsOut
    ) {
        if (normKeys == null || normKeys.isEmpty()) return;
        String cleanRegex = suffixRegex != null ? suffixRegex : "";
        Pattern compiledPat = null;
        if (!cleanRegex.isEmpty()) {
            try {
                compiledPat = Pattern.compile("(?s)(?:" + cleanRegex + ")\\z");
            } catch (Throwable t) {
                if (errorsOut != null) errorsOut.add(errCtx + " invalid suffix_regex: " + t.getMessage());
                return;
            }
        }
        List<String> wms = (wmRaw instanceof JSONArray) ? toStringList((JSONArray) wmRaw)
            : Collections.singletonList(wmRaw != null && wmRaw != JSONObject.NULL ? wmRaw.toString() : "");
        List<String> sufs = (sufRaw instanceof JSONArray) ? toStringList((JSONArray) sufRaw)
            : Collections.singletonList(sufRaw != null && sufRaw != JSONObject.NULL ? sufRaw.toString() : "");
        for (String wm : wms) {
            for (String suf : sufs) {
                CompiledRule cr = new CompiledRule();
                cr.whenMode = wm;
                cr.suffix = suf;
                cr.suffixRegex = cleanRegex;
                cr.compiledSuffixPattern = compiledPat;
                cr.priority = explicitPri != null ? explicitPri
                    : ((!cleanRegex.isEmpty() ? 50 + cleanRegex.length() : suf.length()) + (wm.isEmpty() ? 0 : 1000));
                cr.autoCase = autoCase;
                cr.seq = seqBox[0]++;
                cr.keys = new ArrayList<>(normKeys);
                collected.add(cr);
            }
        }
    }

    private static void recordEntryCoords(RuleKeyOverride en, ExtractedRules res) {
        if (en.row >= 0 && en.col >= 0) {
            String key = en.row + "," + en.col;
            res.targetCoords.add(key);
            int pCnt = Math.max(en.popups != null ? en.popups.length : 0, en.shiftPopups != null ? en.shiftPopups.length : 0);
            if (pCnt > 0) res.popupCoords.add(key);
            if (pCnt >= 2) res.multiPopupCoords.add(key);
        }
    }

    private static JSONObject mergeDefaults(JSONObject parent, JSONObject child) {
        JSONObject out = new JSONObject();
        for (String dk : new String[] {"press", "char", "shift_press", "shift_char", "label", "auto_case", "priority", "when_mode", "mode"}) {
            if (parent != null && parent.has(dk)) try { out.put(dk, parent.opt(dk)); } catch (Exception ignored) {}
            if (child != null && child.has(dk)) try { out.put(dk, child.opt(dk)); } catch (Exception ignored) {}
        }
        return out;
    }

    private static Integer optInt(JSONObject o, String key) {
        if (o != null && o.has(key) && !o.isNull(key)) {
            return o.optInt(key);
        }
        return null;
    }

    private static String optStr(JSONObject o, String key, String def) {
        if (o != null && o.has(key) && !o.isNull(key)) {
            return o.optString(key, def);
        }
        return def;
    }

    private static Object optVal(JSONObject o, String key) {
        if (o != null && o.has(key) && !o.isNull(key)) {
            return o.opt(key);
        }
        return "";
    }

    private static List<String> toStringList(JSONArray arr) {
        List<String> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            out.add(arr.isNull(i) ? "" : arr.optString(i, ""));
        }
        return out;
    }
}
