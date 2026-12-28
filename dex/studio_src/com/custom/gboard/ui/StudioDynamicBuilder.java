package com.custom.gboard.ui;

import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.custom.gboard.StudioFontManager;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioRuleEngine;
import com.custom.gboard.StudioRuleEngine.CompiledRule;
import com.custom.gboard.StudioRuleEngine.ExtractedRules;
import com.custom.gboard.StudioRuleEngine.RuleKeyOverride;
import com.custom.gboard.StudioTextUtils;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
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

/**
 * Shared dynamic-rule adapter, preset generator, bulk parser, and rapid board mapper.
 */
public final class StudioDynamicBuilder {
    private StudioDynamicBuilder() {}

    public interface OnApplied {
        void onApplied(String reason);
    }

    public interface OnTargetSelected {
        void onSelected(int row, int col, String targetRef);
    }

    private static final Pattern RC_COMMA = Pattern.compile("(\\d+)\\s*,\\s*(\\d+)");
    private static final Pattern RC_GL = Pattern.compile("(?:@id/)?gl_key_(\\d+)_(\\d+)");
    private static final Pattern RC_HUMAN = Pattern.compile("[rR](\\d+)\\s*[:\\-]\\s*[cC](\\d+)");

    private static final Set<String> RULE_META_KEYS = new java.util.HashSet<>(java.util.Arrays.asList(
        "mode", "when_mode", "when_modes", "modes", "suffix", "suffixes", "after",
        "suffix_regex", "match", "context_ends_with", "after_text", "replace_prefix",
        "priority", "auto_case", "keys", "set_keys", "set", "rules", "patterns",
        "reset_on_space", "reset_on_enter", "clear_mode_on_type"
    ));

    public static final class DynTarget {
        public int row = -1;
        public int col = -1;
        public String targetRef = "";
        public String view = "";
        public String press = "";
        public String label = "";
        public String shiftPress = "";
        public String shiftLabel = "";
        public List<String> popups = new ArrayList<>();
        public List<String> popupLabels = new ArrayList<>();
        public List<String> shiftPopups = new ArrayList<>();
        public List<String> shiftPopupLabels = new ArrayList<>();
        public boolean replacePrefix = false;

        public boolean hasCoord() {
            return row >= 0 && col >= 0;
        }

        public String stableKey() {
            if (hasCoord()) return row + "," + col;
            if (!targetRef.isEmpty()) return targetRef;
            return view;
        }

        public DynTarget copy() {
            DynTarget c = new DynTarget();
            c.row = row;
            c.col = col;
            c.targetRef = targetRef;
            c.view = view;
            c.press = press;
            c.label = label;
            c.shiftPress = shiftPress;
            c.shiftLabel = shiftLabel;
            c.popups = new ArrayList<>(popups);
            c.popupLabels = new ArrayList<>(popupLabels);
            c.shiftPopups = new ArrayList<>(shiftPopups);
            c.shiftPopupLabels = new ArrayList<>(shiftPopupLabels);
            c.replacePrefix = replacePrefix;
            return c;
        }

        public JSONObject toJsonObject() {
            JSONObject o = new JSONObject();
            try {
                if (hasCoord()) {
                    o.put("row", row);
                    o.put("col", col);
                } else if (!targetRef.isEmpty()) {
                    o.put("target", targetRef);
                } else if (!view.isEmpty()) {
                    o.put("view", view);
                }
                if (!press.isEmpty()) o.put("press", press);
                if (!label.isEmpty()) o.put("label", label);
                if (!shiftPress.isEmpty()) o.put("shift_press", shiftPress);
                if (!shiftLabel.isEmpty()) o.put("shift_label", shiftLabel);
                if (!popups.isEmpty()) o.put("popups", new JSONArray(popups));
                if (!popupLabels.isEmpty()) o.put("popup_labels", new JSONArray(popupLabels));
                if (!shiftPopups.isEmpty()) o.put("shift_popups", new JSONArray(shiftPopups));
                if (!shiftPopupLabels.isEmpty()) o.put("shift_popup_labels", new JSONArray(shiftPopupLabels));
                if (replacePrefix) o.put("replace_prefix", true);
            } catch (Throwable ignored) {}
            return o;
        }

        public String displayTarget(LayoutSpec spec) {
            if (hasCoord()) {
                String keyTok = "";
                if (spec != null && spec.rows != null && row < spec.rows.size() && col < spec.rows.get(row).size()) {
                    KeySpec k = spec.rows.get(row).get(col);
                    String p = k.previewLabel(false);
                    if (p != null && !p.isEmpty()) keyTok = " '" + p + "'";
                }
                return "R" + (row + 1) + ":C" + (col + 1) + keyTok;
            }
            if (!targetRef.isEmpty()) return targetRef;
            return !view.isEmpty() ? view : "(key)";
        }

        public String displayEffect() {
            String p = !label.isEmpty() ? label : press;
            if (p.isEmpty() && !popups.isEmpty()) p = "[" + TextUtils.join(" ", popups) + "]";
            String sp = !shiftLabel.isEmpty() ? shiftLabel : shiftPress;
            StringBuilder sb = new StringBuilder();
            sb.append(p.isEmpty() ? "-" : p);
            if (!sp.isEmpty() && !sp.equals(p)) sb.append(" / ").append(sp);
            if (!popups.isEmpty()) sb.append(" (").append(popups.size()).append(" pop)");
            return sb.toString();
        }
    }

    public static final class RuleRef {
        public static final int SRC_RULE = 0;
        public static final int SRC_AFTER = 1;
        public static final int SRC_MODE = 2;

        public int sourceType;
        public int ruleIndex = -1;
        public String bucketKey = "";
        public String mode = "";
        public String suffix = "";
        public List<String> suffixes = new ArrayList<>();
        public String suffixRegex = "";
        public int priority = 0;
        public boolean autoCase = false;
        public DynTarget matchingTarget;
        public int totalTargets = 0;
    }

    public static final class BulkKeyRule {
        public String mode = "";
        public String suffix = "";
        public List<String> suffixes = new ArrayList<>();
        public String press = "";
        public String label = "";
        public String shiftPress = "";
        public String shiftLabel = "";
        public List<String> popups = new ArrayList<>();
        public boolean autoCase = false;
    }

    public static final class MatrixRow {
        public String triggerText = "";
        public String outputText = "";
        public boolean matchCase = false;
        public List<String> popups = new ArrayList<>();

        public MatrixRow() {}
        public MatrixRow(String triggerText, String outputText, boolean matchCase) {
            this.triggerText = triggerText;
            this.outputText = outputText;
            this.matchCase = matchCase;
        }
    }

    public static final class RuleDisplayItem {
        public String pillTitle = "";
        public String triggerBadge = "";
        public String outputBadge = "";
        public String badgeText = "";
        public String expandedDetail = "";
        public int dragIndex = -1;
        public boolean isGrouped = false;
        public boolean hasAa = false;
        public Runnable onTap;
        public Runnable onEdit;
        public Runnable onCopy;
        public Runnable onDelete;
        public DragReorderCallback onReorder;
    }

    public interface DragReorderCallback {
        void onMove(int fromIndex, int toIndex);
    }

    public static final String[][] TRIGGER_GROUP_PRESETS = {
        {"devanagari_cons", "Consonants (Hi)", "\u0915, \u0916, \u0917, \u0918, \u0919, \u091a, \u091b, \u091c, \u091d, \u091e, \u091f, \u0920, \u0921, \u0922, \u0923, \u0924, \u0925, \u0926, \u0927, \u0928, \u092a, \u092b, \u092c, \u092d, \u092e, \u092f, \u0930, \u0932, \u0935, \u0936, \u0937, \u0938, \u0939"},
        {"bengali_cons", "Consonants (Bn)", "\u0995, \u0996, \u0997, \u0998, \u0999, \u099a, \u099b, \u099c, \u099d, \u099e, \u099f, \u09a0, \u09a1, \u09a2, \u09a3, \u09a4, \u09a5, \u09a6, \u09a7, \u09a8, \u09aa, \u09ab, \u09ac, \u09ad, \u09ae, \u09af, \u09b0, \u09b2, \u09b6, \u09b7, \u09b8, \u09b9, \u09dc, \u09dd, \u09df"},
        {"arabic_letters", "Arabic Letters", "\u0628, \u062a, \u062b, \u062c, \u062d, \u062e, \u062f, \u0630, \u0631, \u0632, \u0633, \u0634, \u0635, \u0636, \u0637, \u0638, \u0639, \u063a, \u0641, \u0642, \u0643, \u0644, \u0645, \u0646, \u0647, \u0648, \u064a"},
        {"latin_vowels", "Vowels", "a, e, i, o, u"},
        {"latin_cons", "Consonants (Lat)", "b, c, d, f, g, h, j, k, l, m, n, p, q, r, s, t, v, w, x, y, z"},
        {"digits", "Digits", "0, 1, 2, 3, 4, 5, 6, 7, 8, 9"}
    };

    public static final String[][] KEY_PACKS = {
        {"devanagari_matra", "Devanagari Vowel Signs (Matra)", "Consonants\u2192\u093e, \u0905\u2192\u0906, \u0907\u2192\u0908"},
        {"bengali_matra", "Bengali Vowel Signs (Kar)", "Consonants\u2192\u09be, \u0985\u2192\u0986, \u0987\u2192\u0988"},
        {"halant_conjunct", "Halant / Virama Helpers", "Devanagari/Bengali Cons.\u2192\u094d / \u09cd"},
        {"arabic_forms", "Arabic Contextual Helpers", "\u0644\u2192\u0644\u0627, \u0627\u2192\u0623, \u0648\u2192\u0624, \u064a\u2192\u0626"},
        {"tone_marks", "Tonal / Diacritic Stack", "a\u2192\u0101/\u00e1/\u01ce/\u00e0 on vowels"},
        {"acute", "Acute Accents (\u00b4)", "a\u2192\u00e1, e\u2192\u00e9, i\u2192\u00ed, o\u2192\u00f3, u\u2192\u00fa, c\u2192\u0107, n\u2192\u0144, s\u2192\u015b, z\u2192\u017a"},
        {"grave", "Grave Accents (\u02cb)", "a\u2192\u00e0, e\u2192\u00e8, i\u2192\u00ec, o\u2192\u00f2, u\u2192\u00f9, y\u2192\u1ef3"},
        {"circumflex", "Circumflex (\u02c6)", "a\u2192\u00e2, e\u2192\u00ea, i\u2192\u00ee, o\u2192\u00f4, u\u2192\u00fb, c\u2192\u0109, g\u2192\u011d, s\u2192\u015d"},
        {"tilde", "Tilde (~)", "a\u2192\u00e3, n\u2192\u00f1, o\u2192\u00f5, i\u2192\u0129, u\u2192\u0169"},
        {"umlaut", "Umlaut / Diaeresis (\u00a8)", "a\u2192\u00e4, e\u2192\u00eb, i\u2192\u00ef, o\u2192\u00f6, u\u2192\u00fc, y\u2192\u00ff"},
        {"caron", "Caron (\u02c7)", "c\u2192\u010d, s\u2192\u0161, z\u2192\u017e, r\u2192\u0159, d\u2192\u010f, t\u2192\u0165, n\u2192\u0148, e\u2192\u011b"},
        {"macron", "Macron (\u00af)", "a\u2192\u0101, e\u2192\u0113, i\u2192\u012b, o\u2192\u014d, u\u2192\u016b"},
        {"brackets", "Closing Brackets", "(\u2192), [\u2192], {\u2192}, <\u2192>, \u00ab\u2192\u00bb, \"\u2192\", '\u2192'"}
    };

    public static final String[][] BOARD_PACKS = {
        {"accents", "Accent Layer", "Vowels + c/n/s with accented popups"},
        {"greek", "Greek Layer", "Maps a\u2192\u03b1, b\u2192\u03b2, g\u2192\u03b3 ... \u03c9"},
        {"math", "Math & Logic", "\u2200 \u2203 \u2208 \u2211 \u221a \u00d7 \u00f7 \u2260 \u2264 \u2265 \u221e"},
        {"symbols_qwerty", "Numbers & Symbols", "Top row 1..0 + punctuation overlay"}
    };

    private static final Map<String, String[][]> KEY_PACK_DATA = new LinkedHashMap<>();
    private static final Map<String, String> KEY_PACK_MARKS = new LinkedHashMap<>();
    static {
        KEY_PACK_MARKS.put("acute", "\u0301");
        KEY_PACK_DATA.put("acute", new String[][] {
            {"a", "\u00e1", "\u00c1"}, {"e", "\u00e9", "\u00c9"}, {"i", "\u00ed", "\u00cd"},
            {"o", "\u00f3", "\u00d3"}, {"u", "\u00fa", "\u00da"}, {"y", "\u00fd", "\u00dd"},
            {"c", "\u0107", "\u0106"}, {"n", "\u0144", "\u0143"}, {"s", "\u015b", "\u015a"}, {"z", "\u017a", "\u0179"}
        });
        KEY_PACK_MARKS.put("grave", "\u0300");
        KEY_PACK_DATA.put("grave", new String[][] {
            {"a", "\u00e0", "\u00c0"}, {"e", "\u00e8", "\u00c8"}, {"i", "\u00ec", "\u00cc"},
            {"o", "\u00f2", "\u00d2"}, {"u", "\u00f9", "\u00d9"}, {"y", "\u1ef3", "\u1ef2"}
        });
        KEY_PACK_MARKS.put("circumflex", "\u0302");
        KEY_PACK_DATA.put("circumflex", new String[][] {
            {"a", "\u00e2", "\u00c2"}, {"e", "\u00ea", "\u00ca"}, {"i", "\u00ee", "\u00ce"},
            {"o", "\u00f4", "\u00d4"}, {"u", "\u00fb", "\u00db"}, {"c", "\u0109", "\u0108"},
            {"g", "\u011d", "\u011c"}, {"h", "\u0125", "\u0124"}, {"j", "\u0135", "\u0134"},
            {"s", "\u015d", "\u015c"}, {"w", "\u0175", "\u0174"}, {"y", "\u0177", "\u0176"}
        });
        KEY_PACK_MARKS.put("tilde", "\u0303");
        KEY_PACK_DATA.put("tilde", new String[][] {
            {"a", "\u00e3", "\u00c3"}, {"n", "\u00f1", "\u00d1"}, {"o", "\u00f5", "\u00d5"},
            {"i", "\u0129", "\u0128"}, {"u", "\u0169", "\u0168"}
        });
        KEY_PACK_MARKS.put("umlaut", "\u0308");
        KEY_PACK_DATA.put("umlaut", new String[][] {
            {"a", "\u00e4", "\u00c4"}, {"e", "\u00eb", "\u00cb"}, {"i", "\u00ef", "\u00cf"},
            {"o", "\u00f6", "\u00d6"}, {"u", "\u00fc", "\u00dc"}, {"y", "\u00ff", "\u0178"}
        });
        KEY_PACK_MARKS.put("caron", "\u030c");
        KEY_PACK_DATA.put("caron", new String[][] {
            {"c", "\u010d", "\u010c"}, {"s", "\u0161", "\u0160"}, {"z", "\u017e", "\u017d"},
            {"r", "\u0159", "\u0158"}, {"d", "\u010f", "\u010e"}, {"t", "\u0165", "\u0164"},
            {"n", "\u0148", "\u0147"}, {"e", "\u011b", "\u011a"}
        });
        KEY_PACK_MARKS.put("macron", "\u0304");
        KEY_PACK_DATA.put("macron", new String[][] {
            {"a", "\u0101", "\u0100"}, {"e", "\u0113", "\u0112"}, {"i", "\u012b", "\u012a"},
            {"o", "\u014d", "\u014c"}, {"u", "\u016b", "\u016a"}
        });
        KEY_PACK_DATA.put("brackets", new String[][] {
            {"(", ")", ")"}, {"[", "]", "]"}, {"{", "}", "}"}, {"<", ">", ">"},
            {"\u00ab", "\u00bb", "\u00bb"}, {"\"", "\"", "\""}, {"'", "'", "'"}
        });
    }

    // --- Schema Adapters ---

    public static String readRuleMode(JSONObject obj) {
        if (obj == null) return "";
        if (obj.has("when_mode") && !obj.isNull("when_mode")) {
            return obj.optString("when_mode", "");
        }
        return obj.optString("mode", "");
    }

    public static void writeRuleMode(JSONObject obj, String mode) throws Exception {
        if (obj == null) return;
        obj.remove("when_mode");
        obj.remove("mode");
        if (mode != null && !mode.isEmpty()) {
            obj.put("when_mode", mode);
        }
    }

    public static List<String> readRuleSuffixes(JSONObject obj) {
        List<String> out = new ArrayList<>();
        if (obj == null) return out;
        Object raw = obj.has("suffix") ? obj.opt("suffix")
            : (obj.has("context_ends_with") ? obj.opt("context_ends_with") : obj.opt("after_text"));
        if (raw instanceof JSONArray) {
            JSONArray arr = (JSONArray) raw;
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty()) out.add(s);
            }
        } else if (raw != null && raw != JSONObject.NULL) {
            String s = raw.toString();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    public static String readRuleSuffixRegex(JSONObject obj) {
        if (obj == null) return "";
        if (obj.has("suffix_regex") && !obj.isNull("suffix_regex")) {
            return obj.optString("suffix_regex", "");
        }
        if (obj.has("match") && !obj.isNull("match")) {
            return obj.optString("match", "");
        }
        return "";
    }

    public static void writeRuleSuffixRegex(JSONObject obj, String regex) throws Exception {
        if (obj == null) return;
        obj.remove("suffix_regex");
        obj.remove("match");
        if (regex != null && !regex.isEmpty()) {
            obj.put("suffix_regex", regex);
        }
    }

    public static void writeRuleSuffixes(JSONObject obj, List<String> suffixes) throws Exception {
        if (obj == null) return;
        obj.remove("suffix");
        obj.remove("context_ends_with");
        obj.remove("after_text");
        if (suffixes == null || suffixes.isEmpty()) return;
        if (suffixes.size() == 1) {
            obj.put("suffix", suffixes.get(0));
        } else {
            obj.put("suffix", new JSONArray(suffixes));
        }
    }

    public static List<String> parseTriggerGroupText(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return out;
        StringBuilder cur = new StringBuilder();
        int braceDepth = 0;
        int bracketDepth = 0;
        int parenDepth = 0;
        char quote = 0;
        boolean escaped = false;
        int len = trimmed.length();
        for (int i = 0; i < len; i++) {
            char ch = trimmed.charAt(i);
            if (escaped) {
                cur.append(ch);
                escaped = false;
                continue;
            }
            if (ch == '\\') {
                cur.append(ch);
                escaped = true;
                continue;
            }
            if (quote != 0) {
                cur.append(ch);
                if (ch == quote) quote = 0;
                continue;
            }
            if ((ch == '"' || ch == '\'') && hasMatchingQuote(trimmed, i + 1, ch)) {
                quote = ch;
                cur.append(ch);
                continue;
            }
            if (ch == '{') {
                braceDepth++;
                cur.append(ch);
            } else if (ch == '}' && braceDepth > 0) {
                braceDepth--;
                cur.append(ch);
            } else if (ch == '[') {
                bracketDepth++;
                cur.append(ch);
            } else if (ch == ']' && bracketDepth > 0) {
                bracketDepth--;
                cur.append(ch);
            } else if (ch == '(') {
                parenDepth++;
                cur.append(ch);
            } else if (ch == ')' && parenDepth > 0) {
                parenDepth--;
                cur.append(ch);
            } else if (braceDepth == 0 && bracketDepth == 0 && parenDepth == 0
                    && (ch == ',' || Character.isWhitespace(ch))) {
                String tok = cur.toString().trim();
                if (!tok.isEmpty() && !out.contains(tok)) out.add(tok);
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        String last = cur.toString().trim();
        if (!last.isEmpty() && !out.contains(last)) out.add(last);
        return out;
    }

    private static boolean hasMatchingQuote(String s, int fromIdx, char quote) {
        boolean esc = false;
        for (int i = fromIdx; i < s.length(); i++) {
            char c = s.charAt(i);
            if (esc) {
                esc = false;
                continue;
            }
            if (c == '\\') {
                esc = true;
                continue;
            }
            if (c == quote) return true;
        }
        return false;
    }

    public static String formatSuffixPreview(List<String> suffixes, int maxShown) {
        if (suffixes == null || suffixes.isEmpty()) return "";
        if (suffixes.size() == 1) return suffixes.get(0);
        int limit = Math.min(maxShown, suffixes.size());
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < limit; i++) {
            if (i > 0) sb.append(", ");
            sb.append(suffixes.get(i));
        }
        if (suffixes.size() > limit) {
            sb.append("... +").append(suffixes.size() - limit);
        }
        sb.append("]");
        return sb.toString();
    }

    public static void assignTargetToken(DynTarget t, String ref) {
        if (t == null || ref == null) return;
        String trimmed = ref.trim();
        try {
            Matcher mc = RC_COMMA.matcher(trimmed);
            if (mc.matches()) {
                t.row = Integer.parseInt(mc.group(1));
                t.col = Integer.parseInt(mc.group(2));
                t.targetRef = "";
                return;
            }
            Matcher mg = RC_GL.matcher(trimmed);
            if (mg.matches()) {
                t.row = Integer.parseInt(mg.group(1));
                t.col = Integer.parseInt(mg.group(2));
                t.targetRef = "";
                return;
            }
            Matcher mh = RC_HUMAN.matcher(trimmed);
            if (mh.matches()) {
                t.row = Math.max(0, Integer.parseInt(mh.group(1)) - 1);
                t.col = Math.max(0, Integer.parseInt(mh.group(2)) - 1);
                t.targetRef = "";
                return;
            }
        } catch (NumberFormatException ignored) {
            t.row = -1;
            t.col = -1;
        }
        t.targetRef = trimmed;
    }

    public static DynTarget targetFromRaw(Object raw, String fallbackTargetKey) {
        DynTarget t = new DynTarget();
        if (fallbackTargetKey != null && !fallbackTargetKey.isEmpty()) {
            assignTargetToken(t, fallbackTargetKey);
        }
        if (raw instanceof String) {
            t.press = (String) raw;
            t.label = (String) raw;
            return t;
        }
        if (raw instanceof JSONArray) {
            t.popups = jsonArrToList((JSONArray) raw);
            return t;
        }
        if (raw instanceof JSONObject) {
            JSONObject o = (JSONObject) raw;
            if (o.has("row") && o.has("col") && !o.isNull("row") && !o.isNull("col")) {
                t.row = o.optInt("row", -1);
                t.col = o.optInt("col", -1);
                t.targetRef = "";
            } else {
                String ref = firstNonEmpty(
                    o.optString("target", ""),
                    o.optString("key", ""),
                    o.optString("id", ""),
                    o.optString("view_id", "")
                );
                if (!ref.isEmpty()) {
                    assignTargetToken(t, ref);
                } else if (!o.optString("view", "").isEmpty()) {
                    String v = o.optString("view", "");
                    assignTargetToken(t, v);
                    if (!t.hasCoord()) {
                        t.targetRef = "";
                        t.view = v;
                    }
                }
            }
            if (o.has("press") && !o.isNull("press")) t.press = o.optString("press", "");
            else if (o.has("set") && !o.isNull("set")) t.press = o.optString("set", "");
            else if (o.has("char") && !o.isNull("char")) t.press = o.optString("char", "");

            t.label = o.optString("label", "");

            if (o.has("shift_press") && !o.isNull("shift_press")) t.shiftPress = o.optString("shift_press", "");
            else if (o.has("shift") && !o.isNull("shift")) t.shiftPress = o.optString("shift", "");
            else if (o.has("shift_char") && !o.isNull("shift_char")) t.shiftPress = o.optString("shift_char", "");
            else if (o.has("shift_set") && !o.isNull("shift_set")) t.shiftPress = o.optString("shift_set", "");

            t.shiftLabel = o.optString("shift_label", "");
            t.popups = jsonArrToList(o.has("popups") ? o.optJSONArray("popups") : o.optJSONArray("popup"));
            t.popupLabels = jsonArrToList(o.optJSONArray("popup_labels"));
            t.shiftPopups = jsonArrToList(o.has("shift_popups") ? o.optJSONArray("shift_popups") : o.optJSONArray("shift_popup"));
            t.shiftPopupLabels = jsonArrToList(o.optJSONArray("shift_popup_labels"));
            t.replacePrefix = o.optBoolean("replace_prefix", false);
            return t;
        }
        return null;
    }

    public static List<DynTarget> parseRuleTargets(JSONObject obj) {
        List<DynTarget> out = new ArrayList<>();
        if (obj == null) return out;
        Object rawContainer = null;
        for (String ck : new String[] {"keys", "set_keys", "set"}) {
            if (obj.has(ck) && !obj.isNull(ck)) {
                rawContainer = obj.opt(ck);
                break;
            }
        }
        if (rawContainer instanceof JSONArray) {
            JSONArray arr = (JSONArray) rawContainer;
            for (int i = 0; i < arr.length(); i++) {
                DynTarget t = targetFromRaw(arr.opt(i), null);
                if (t != null) out.add(t);
            }
            return out;
        }
        if (rawContainer instanceof JSONObject) {
            JSONObject map = (JSONObject) rawContainer;
            Iterator<String> it = map.keys();
            while (it.hasNext()) {
                String k = it.next();
                DynTarget t = targetFromRaw(map.opt(k), k);
                if (t != null) out.add(t);
            }
            return out;
        }
        // Direct target object (e.g., {"row": 0, "col": 1, "press": "á"} or {"target": "a", ...})
        if ((obj.has("row") && obj.has("col")) || obj.has("target") || obj.has("key") || obj.has("id") || obj.has("view")) {
            DynTarget single = targetFromRaw(obj, null);
            if (single != null) out.add(single);
            return out;
        }
        // Flat target map inside modes[m] or after[s]
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (RULE_META_KEYS.contains(k)) continue;
            Object v = obj.opt(k);
            if (v instanceof JSONObject || v instanceof JSONArray || v instanceof String) {
                DynTarget t = targetFromRaw(v, k);
                if (t != null) out.add(t);
            }
        }
        return out;
    }

    public static void writeRuleTargets(JSONObject obj, List<DynTarget> targets) throws Exception {
        if (obj == null) return;
        obj.remove("set_keys");
        obj.remove("set");
        List<String> flatKeys = new ArrayList<>();
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (!RULE_META_KEYS.contains(k)) flatKeys.add(k);
        }
        for (String fk : flatKeys) obj.remove(fk);

        JSONArray arr = new JSONArray();
        if (targets != null) {
            for (DynTarget t : targets) {
                arr.put(t.toJsonObject());
            }
        }
        obj.put("keys", arr);
    }

    public static int countTargets(JSONObject obj) {
        return parseRuleTargets(obj).size();
    }

    public static boolean targetMatchesKey(LayoutSpec spec, DynTarget t, KeySpec key, int row, int col) {
        if (t == null || key == null) return false;
        if (t.hasCoord()) {
            return t.row == row && t.col == col;
        }
        if (!t.targetRef.isEmpty()) {
            if (key.id != null && t.targetRef.equals(key.id)) return true;
            if (key.charVal != null && !key.charVal.isEmpty() && t.targetRef.equals(key.charVal)) {
                int matchCount = 0;
                if (spec != null && spec.rows != null) {
                    for (List<KeySpec> r : spec.rows) {
                        for (KeySpec ks : r) {
                            if (!ks.spacer && t.targetRef.equals(ks.charVal)) matchCount++;
                        }
                    }
                }
                return matchCount <= 1;
            }
        }
        if (!t.view.isEmpty() && key.id != null && t.view.equals(key.id)) return true;
        return false;
    }

    public static List<RuleRef> findGlobalRulesTargetingKey(LayoutSpec spec, KeySpec key, int row, int col) {
        List<RuleRef> out = new ArrayList<>();
        if (spec == null || spec.dynamicRules == null || key == null) return out;
        JSONArray gRules = spec.dynamicRules.optJSONArray("rules");
        if (gRules != null) {
            for (int i = 0; i < gRules.length(); i++) {
                JSONObject ro = gRules.optJSONObject(i);
                if (ro == null) continue;
                List<DynTarget> tgts = parseRuleTargets(ro);
                for (DynTarget t : tgts) {
                    if (targetMatchesKey(spec, t, key, row, col)) {
                        RuleRef ref = new RuleRef();
                        ref.sourceType = RuleRef.SRC_RULE;
                        ref.ruleIndex = i;
                        ref.mode = readRuleMode(ro);
                        ref.suffixes = readRuleSuffixes(ro);
                        ref.suffixRegex = readRuleSuffixRegex(ro);
                        ref.suffix = formatSuffixPreview(ref.suffixes, 3);
                        ref.priority = ro.optInt("priority", 0);
                        ref.autoCase = ro.optBoolean("auto_case", false);
                        ref.matchingTarget = t;
                        ref.totalTargets = tgts.size();
                        out.add(ref);
                        break;
                    }
                }
            }
        }
        JSONObject modes = spec.dynamicRules.optJSONObject("modes");
        if (modes != null) {
            Iterator<String> it = modes.keys();
            while (it.hasNext()) {
                String mName = it.next();
                Object mv = modes.opt(mName);
                if (mv instanceof JSONObject) {
                    JSONObject mo = (JSONObject) mv;
                    List<DynTarget> tgts = parseRuleTargets(mo);
                    for (DynTarget t : tgts) {
                        if (targetMatchesKey(spec, t, key, row, col)) {
                            RuleRef ref = new RuleRef();
                            ref.sourceType = RuleRef.SRC_MODE;
                            ref.bucketKey = mName;
                            ref.mode = mName;
                            ref.suffixes = readRuleSuffixes(mo);
                            ref.suffixRegex = readRuleSuffixRegex(mo);
                            ref.suffix = formatSuffixPreview(ref.suffixes, 3);
                            ref.matchingTarget = t;
                            ref.totalTargets = tgts.size();
                            out.add(ref);
                            break;
                        }
                    }
                }
            }
        }
        JSONObject after = spec.dynamicRules.optJSONObject("after");
        if (after != null) {
            Iterator<String> it = after.keys();
            while (it.hasNext()) {
                String sfx = it.next();
                Object av = after.opt(sfx);
                if (av instanceof JSONObject) {
                    JSONObject ao = (JSONObject) av;
                    List<DynTarget> tgts = parseRuleTargets(ao);
                    for (DynTarget t : tgts) {
                        if (targetMatchesKey(spec, t, key, row, col)) {
                            RuleRef ref = new RuleRef();
                            ref.sourceType = RuleRef.SRC_AFTER;
                            ref.bucketKey = sfx;
                            ref.mode = "";
                            ref.suffix = sfx;
                            ref.suffixes = Collections.singletonList(sfx);
                            ref.matchingTarget = t;
                            ref.totalTargets = tgts.size();
                            out.add(ref);
                            break;
                        }
                    }
                }
            }
        }
        return out;
    }

    public static void deleteGlobalRuleRefForKey(LayoutSpec spec, RuleRef ref, KeySpec key, int row, int col) {
        if (spec == null || spec.dynamicRules == null || ref == null) return;
        try {
            if (ref.sourceType == RuleRef.SRC_RULE) {
                JSONArray arr = spec.dynamicRules.optJSONArray("rules");
                if (arr == null || ref.ruleIndex < 0 || ref.ruleIndex >= arr.length()) return;
                JSONObject ro = arr.optJSONObject(ref.ruleIndex);
                List<DynTarget> tgts = parseRuleTargets(ro);
                List<DynTarget> kept = new ArrayList<>();
                for (DynTarget t : tgts) {
                    if (!targetMatchesKey(spec, t, key, row, col)) kept.add(t);
                }
                if (kept.isEmpty()) {
                    spec.dynamicRules.put("rules", removeJsonArrayCopy(arr, ref.ruleIndex));
                } else {
                    writeRuleTargets(ro, kept);
                }
            } else if (ref.sourceType == RuleRef.SRC_MODE || ref.sourceType == RuleRef.SRC_AFTER) {
                String bucket = ref.sourceType == RuleRef.SRC_MODE ? "modes" : "after";
                JSONObject map = spec.dynamicRules.optJSONObject(bucket);
                JSONObject bo = map != null ? map.optJSONObject(ref.bucketKey) : null;
                if (bo == null) return;
                List<DynTarget> tgts = parseRuleTargets(bo);
                List<DynTarget> kept = new ArrayList<>();
                for (DynTarget t : tgts) {
                    if (!targetMatchesKey(spec, t, key, row, col)) kept.add(t);
                }
                if (kept.isEmpty()) map.remove(ref.bucketKey);
                else writeRuleTargets(bo, kept);
            }
        } catch (Throwable ignored) {}
    }

    public static void duplicateGlobalRule(LayoutSpec spec, int ruleIdx) {
        if (spec == null || spec.dynamicRules == null) return;
        JSONArray arr = spec.dynamicRules.optJSONArray("rules");
        if (arr == null || ruleIdx < 0 || ruleIdx >= arr.length()) return;
        try {
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                next.put(arr.opt(i));
                if (i == ruleIdx) {
                    JSONObject cur = arr.optJSONObject(i);
                    next.put(cur != null ? new JSONObject(cur.toString()) : new JSONObject());
                }
            }
            spec.dynamicRules.put("rules", next);
        } catch (Throwable ignored) {}
    }

    public static void reorderGlobalRule(LayoutSpec spec, int fromIdx, int toIdx) {
        if (spec == null || spec.dynamicRules == null || fromIdx == toIdx) return;
        JSONArray arr = spec.dynamicRules.optJSONArray("rules");
        if (arr == null || fromIdx < 0 || fromIdx >= arr.length() || toIdx < 0 || toIdx >= arr.length()) return;
        try {
            List<Object> list = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) list.add(arr.opt(i));
            Object moved = list.remove(fromIdx);
            list.add(toIdx, moved);
            boolean anyPriority = false;
            for (Object item : list) {
                if (item instanceof JSONObject && ((JSONObject) item).optInt("priority", 0) != 0) {
                    anyPriority = true;
                    break;
                }
            }
            JSONArray next = new JSONArray();
            for (int i = 0; i < list.size(); i++) {
                Object item = list.get(i);
                if (anyPriority && item instanceof JSONObject) {
                    ((JSONObject) item).put("priority", list.size() - i);
                }
                next.put(item);
            }
            spec.dynamicRules.put("rules", next);
        } catch (Throwable ignored) {}
    }

    public static void deleteGlobalRule(LayoutSpec spec, int ruleIdx) {
        if (spec == null || spec.dynamicRules == null) return;
        JSONArray arr = spec.dynamicRules.optJSONArray("rules");
        if (arr == null || ruleIdx < 0 || ruleIdx >= arr.length()) return;
        try {
            spec.dynamicRules.put("rules", removeJsonArrayCopy(arr, ruleIdx));
        } catch (Throwable ignored) {}
    }

    private static JSONArray removeJsonArrayCopy(JSONArray arr, int skipIdx) {
        JSONArray next = new JSONArray();
        if (arr == null) return next;
        for (int i = 0; i < arr.length(); i++) {
            if (i != skipIdx) next.put(arr.opt(i));
        }
        return next;
    }

    public static JSONObject ensureDynRulesObj(LayoutSpec spec) {
        if (spec.dynamicRules == null) spec.dynamicRules = new JSONObject();
        return spec.dynamicRules;
    }

    public static void addKeyRuleToLayoutRules(LayoutSpec spec, int row, int col, BulkKeyRule rule) {
        if (spec == null || rule == null) return;
        try {
            JSONObject dr = ensureDynRulesObj(spec);
            JSONArray rules = dr.optJSONArray("rules");
            if (rules == null) {
                rules = new JSONArray();
                dr.put("rules", rules);
            }
            List<String> wantSfx = !rule.suffixes.isEmpty()
                ? rule.suffixes
                : (rule.suffix != null && !rule.suffix.isEmpty() ? Collections.singletonList(rule.suffix) : Collections.<String>emptyList());
            // Merge into existing matching rule with same mode & suffixes if present
            JSONObject matchRule = null;
            for (int i = 0; i < rules.length(); i++) {
                JSONObject r = rules.optJSONObject(i);
                if (r == null) continue;
                if (rule.mode.equals(readRuleMode(r)) && readRuleSuffixRegex(r).isEmpty() && wantSfx.equals(readRuleSuffixes(r))) {
                    matchRule = r;
                    break;
                }
            }
            DynTarget nt = new DynTarget();
            nt.row = row;
            nt.col = col;
            nt.press = rule.press;
            nt.label = rule.label;
            nt.shiftPress = rule.shiftPress;
            nt.shiftLabel = rule.shiftLabel;
            nt.popups = new ArrayList<>(rule.popups);

            if (matchRule != null) {
                List<DynTarget> tgts = parseRuleTargets(matchRule);
                boolean replaced = false;
                for (int i = 0; i < tgts.size(); i++) {
                    if (tgts.get(i).row == row && tgts.get(i).col == col) {
                        tgts.set(i, nt);
                        replaced = true;
                        break;
                    }
                }
                if (!replaced) tgts.add(nt);
                writeRuleTargets(matchRule, tgts);
                if (rule.autoCase) matchRule.put("auto_case", true);
            } else {
                JSONObject ro = new JSONObject();
                if (!rule.mode.isEmpty()) ro.put("mode", rule.mode);
                else ro.put("mode", "");
                writeRuleSuffixes(ro, wantSfx);
                if (rule.autoCase) ro.put("auto_case", true);
                writeRuleTargets(ro, Collections.singletonList(nt));
                rules.put(ro);
            }
        } catch (Throwable ignored) {}
    }

    public static List<String> collectModeNames(LayoutSpec spec) {
        Set<String> out = new LinkedHashSet<>();
        if (spec == null) return new ArrayList<>();
        if (spec.rows != null) {
            for (List<KeySpec> row : spec.rows) {
                for (KeySpec k : row) {
                    if (k.modeToggle != null && !k.modeToggle.isEmpty()) out.add(k.modeToggle);
                    if (k.dynamicTrigger != null && k.dynamicTrigger.startsWith("@gl_mode:")) {
                        out.add(k.dynamicTrigger.substring(9));
                    }
                }
            }
        }
        if (spec.dynamicRules != null) {
            JSONObject modes = spec.dynamicRules.optJSONObject("modes");
            if (modes != null) {
                Iterator<String> it = modes.keys();
                while (it.hasNext()) out.add(it.next());
            }
            JSONArray rules = spec.dynamicRules.optJSONArray("rules");
            if (rules != null) {
                for (int i = 0; i < rules.length(); i++) {
                    String m = readRuleMode(rules.optJSONObject(i));
                    if (!m.isEmpty()) out.add(m);
                }
            }
        }
        return new ArrayList<>(out);
    }

    public static boolean hasModeToggleKey(LayoutSpec spec, String modeName) {
        if (spec == null || spec.rows == null || modeName == null || modeName.isEmpty()) return false;
        for (List<KeySpec> row : spec.rows) {
            for (KeySpec k : row) {
                if (modeName.equals(k.modeToggle)) return true;
                if (("@gl_mode:" + modeName).equals(k.dynamicTrigger)) return true;
            }
        }
        return false;
    }

    public static boolean hasCoordRulesOrAltPages(LayoutSpec spec) {
        if (spec == null) return false;
        if (spec.altPages != null && !spec.altPages.isEmpty()) return true;
        if (spec.dynamicRules != null) {
            JSONArray rules = spec.dynamicRules.optJSONArray("rules");
            if (rules != null) {
                for (int i = 0; i < rules.length(); i++) {
                    for (DynTarget t : parseRuleTargets(rules.optJSONObject(i))) {
                        if (t.hasCoord()) return true;
                    }
                }
            }
            for (String bucket : new String[] {"modes", "after"}) {
                JSONObject map = spec.dynamicRules.optJSONObject(bucket);
                if (map == null) continue;
                Iterator<String> it = map.keys();
                while (it.hasNext()) {
                    for (DynTarget t : parseRuleTargets(map.optJSONObject(it.next()))) {
                        if (t.hasCoord()) return true;
                    }
                }
            }
        }
        return false;
    }

    public static boolean ensureModeToggleKeyExists(LayoutSpec spec, String modeName) {
        if (spec == null || spec.rows == null || spec.rows.isEmpty() || modeName == null || modeName.isEmpty()) {
            return false;
        }
        if (hasModeToggleKey(spec, modeName)) return false;
        KeySpec mk = new KeySpec();
        mk.modeToggle = modeName;
        mk.label = defaultLabelForMode(modeName);
        mk.weight = 1.0;
        List<KeySpec> bottom = spec.rows.get(spec.rows.size() - 1);
        int insertAt = bottom.size();
        for (int i = 0; i < bottom.size(); i++) {
            if ("SPACE".equals(bottom.get(i).special)) {
                insertAt = i;
                break;
            }
        }
        bottom.add(insertAt, mk);
        return true;
    }

    public static String defaultLabelForMode(String mode) {
        if (mode == null) return "Mode";
        String lm = mode.toLowerCase(Locale.ROOT);
        if (lm.contains("accent")) return "\u00b4";
        if (lm.contains("greek")) return "\u03b1\u03b2";
        if (lm.contains("math")) return "\u2211";
        if (lm.contains("ipa")) return "\u0259";
        return mode.length() > 3 ? mode.substring(0, 3) : mode;
    }

    // --- Pure Preset & Bulk Rule Generators (Testable in dalvikvm) ---

    public static List<BulkKeyRule> buildKeyPack(String packId, String mode, boolean combiningMarkMode, boolean autoShift) {
        List<BulkKeyRule> out = new ArrayList<>();
        String[][] rows = KEY_PACK_DATA.get(packId);
        if (rows == null) return out;
        String combMark = KEY_PACK_MARKS.get(packId);
        String useMode = mode != null ? mode.trim() : "";

        for (String[] item : rows) {
            String trig = item[0];
            String resLower = item[1];
            String resUpper = item[2];
            BulkKeyRule r = new BulkKeyRule();
            r.mode = useMode;
            r.suffix = trig;
            if (combiningMarkMode && combMark != null && !combMark.isEmpty()) {
                r.press = combMark;
                r.label = resLower;
                if (autoShift) {
                    r.shiftPress = combMark;
                    r.shiftLabel = resUpper;
                }
            } else {
                r.press = resLower;
                r.label = resLower;
                if (autoShift) {
                    r.shiftPress = resUpper;
                    r.shiftLabel = resUpper;
                }
            }
            out.add(r);
            if (autoShift) {
                String upperTrig = StudioTextUtils.smartUpper(trig);
                if (!upperTrig.equals(trig)) {
                    BulkKeyRule ur = new BulkKeyRule();
                    ur.mode = useMode;
                    ur.suffix = upperTrig;
                    if (combiningMarkMode && combMark != null && !combMark.isEmpty()) {
                        ur.press = combMark;
                        ur.label = resUpper;
                        ur.shiftPress = combMark;
                        ur.shiftLabel = resUpper;
                    } else {
                        ur.press = resUpper;
                        ur.label = resUpper;
                        ur.shiftPress = resUpper;
                        ur.shiftLabel = resUpper;
                    }
                    out.add(ur);
                }
            }
        }
        return out;
    }

    /**
     * Parses quick bulk rules like:
     *   a=á, e=é, i=í|Í, o=ó [ò ô ö]
     *   @greek: a=α
     */
    public static List<BulkKeyRule> parseBulkKeyRules(String text, String defaultMode, boolean autoShift, boolean combiningMode) {
        List<BulkKeyRule> out = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return out;
        String curMode = defaultMode != null ? defaultMode.trim() : "";
        for (String seg : splitOutsideBrackets(text)) {
            String s = seg.trim();
            if (s.isEmpty()) continue;
            if (s.startsWith("@")) {
                int colon = s.indexOf(':');
                if (colon > 1) {
                    curMode = s.substring(1, colon).trim();
                    s = s.substring(colon + 1).trim();
                    if (s.isEmpty()) continue;
                }
            }
            int eq = s.indexOf('=');
            if (eq < 0) eq = s.indexOf(':');
            if (eq <= 0) continue;
            String trig = s.substring(0, eq).trim();
            String rhs = s.substring(eq + 1).trim();
            if (trig.isEmpty() || rhs.isEmpty()) continue;

            List<String> pops = new ArrayList<>();
            int brOpen = rhs.indexOf('[');
            int brClose = rhs.lastIndexOf(']');
            if (brOpen >= 0 && brClose > brOpen) {
                String popBody = rhs.substring(brOpen + 1, brClose).trim();
                rhs = rhs.substring(0, brOpen).trim();
                for (String pt : popBody.split("[\\s,]+")) {
                    if (!pt.trim().isEmpty()) pops.add(pt.trim());
                }
            }

            String baseOut = rhs;
            String shiftOut = "";
            int pipe = rhs.indexOf('|');
            if (pipe >= 0) {
                baseOut = rhs.substring(0, pipe).trim();
                shiftOut = rhs.substring(pipe + 1).trim();
            } else if (autoShift) {
                String up = StudioTextUtils.smartUpper(baseOut);
                if (!up.equals(baseOut)) shiftOut = up;
            }

            BulkKeyRule r = new BulkKeyRule();
            r.mode = curMode;
            r.suffix = trig;
            r.popups = pops;
            String comb = combiningMode ? extractCombiningSuffix(trig, baseOut) : null;
            if (comb != null) {
                r.press = comb;
                r.label = baseOut;
                r.shiftPress = !shiftOut.isEmpty() ? comb : "";
                r.shiftLabel = shiftOut;
            } else {
                r.press = baseOut;
                r.label = baseOut;
                r.shiftPress = shiftOut;
                r.shiftLabel = shiftOut;
            }
            out.add(r);

            if (autoShift && !shiftOut.isEmpty()) {
                String upTrig = StudioTextUtils.smartUpper(trig);
                if (!upTrig.equals(trig)) {
                    BulkKeyRule ur = new BulkKeyRule();
                    ur.mode = curMode;
                    ur.suffix = upTrig;
                    if (comb != null) {
                        ur.press = comb;
                        ur.label = shiftOut;
                        ur.shiftPress = comb;
                        ur.shiftLabel = shiftOut;
                    } else {
                        ur.press = shiftOut;
                        ur.label = shiftOut;
                        ur.shiftPress = shiftOut;
                        ur.shiftLabel = shiftOut;
                    }
                    ur.popups = StudioTextUtils.uppercasePopupItems(pops);
                    out.add(ur);
                }
            }
        }
        return out;
    }

    private static String extractCombiningSuffix(String trig, String baseOut) {
        if (trig == null || baseOut == null || baseOut.isEmpty()) return null;
        if (StudioTextUtils.isPureCombiningDiacritic(baseOut)) return baseOut;
        String nfd = Normalizer.normalize(baseOut, Normalizer.Form.NFD);
        String lTrig = trig.toLowerCase(Locale.ROOT);
        if (nfd.length() > trig.length() && nfd.toLowerCase(Locale.ROOT).startsWith(lTrig)) {
            String tail = nfd.substring(trig.length());
            if (StudioTextUtils.isPureCombiningDiacritic(tail)) return tail;
        }
        return null;
    }

    public static List<DynTarget> buildBoardPresetTargets(LayoutSpec spec, String presetId, boolean autoShift) {
        Map<String, DynTarget> specMap = new LinkedHashMap<>();
        if ("accents".equals(presetId)) {
            addBoardSpec(specMap, "a", "\u00e1", autoShift, "\u00e1", "\u00e0", "\u00e2", "\u00e4", "\u00e6", "\u00e5");
            addBoardSpec(specMap, "e", "\u00e9", autoShift, "\u00e9", "\u00e8", "\u00ea", "\u00eb");
            addBoardSpec(specMap, "i", "\u00ed", autoShift, "\u00ed", "\u00ec", "\u00ee", "\u00ef");
            addBoardSpec(specMap, "o", "\u00f3", autoShift, "\u00f3", "\u00f2", "\u00f4", "\u00f6", "\u0153", "\u00f8");
            addBoardSpec(specMap, "u", "\u00fa", autoShift, "\u00fa", "\u00f9", "\u00fb", "\u00fc");
            addBoardSpec(specMap, "y", "\u00fd", autoShift, "\u00fd", "\u00ff");
            addBoardSpec(specMap, "c", "\u00e7", autoShift);
            addBoardSpec(specMap, "n", "\u00f1", autoShift);
            addBoardSpec(specMap, "s", "\u00df", autoShift, "\u015b", "\u0161");
            addBoardSpec(specMap, "z", "\u017e", autoShift);
        } else if ("greek".equals(presetId)) {
            String[][] gr = {
                {"a", "\u03b1"}, {"b", "\u03b2"}, {"g", "\u03b3"}, {"d", "\u03b4"}, {"e", "\u03b5"},
                {"z", "\u03b6"}, {"h", "\u03b7"}, {"q", "\u03b8"}, {"i", "\u03b9"}, {"k", "\u03ba"},
                {"l", "\u03bb"}, {"m", "\u03bc"}, {"n", "\u03bd"}, {"x", "\u03be"}, {"o", "\u03bf"},
                {"p", "\u03c0"}, {"r", "\u03c1"}, {"s", "\u03c3"}, {"t", "\u03c4"}, {"u", "\u03c5"},
                {"f", "\u03c6"}, {"c", "\u03c7"}, {"y", "\u03c8"}, {"w", "\u03c9"}
            };
            for (String[] g : gr) addBoardSpec(specMap, g[0], g[1], autoShift);
        } else if ("math".equals(presetId)) {
            String[][] mt = {
                {"a", "\u2200"}, {"e", "\u2203"}, {"i", "\u2208"}, {"s", "\u2211"}, {"p", "\u220f"},
                {"r", "\u221a"}, {"x", "\u00d7"}, {"d", "\u00f7"}, {"u", "\u222a"}, {"n", "\u2229"},
                {"l", "\u03bb"}, {"o", "\u2218"}, {"=", "\u2260"}, {"<", "\u2264"}, {">", "\u2265"},
                {"-", "\u00b1"}, {"8", "\u221e"}, {",", "\u2248"}, {".", "\u2234"}
            };
            for (String[] m : mt) addBoardSpec(specMap, m[0], m[1], false);
        } else if ("symbols_qwerty".equals(presetId)) {
            String[][] sy = {
                {"q", "1"}, {"w", "2"}, {"e", "3"}, {"r", "4"}, {"t", "5"},
                {"y", "6"}, {"u", "7"}, {"i", "8"}, {"o", "9"}, {"p", "0"},
                {"a", "@"}, {"s", "#"}, {"d", "$"}, {"f", "%"}, {"g", "^"},
                {"h", "&"}, {"j", "*"}, {"k", "("}, {"l", ")"},
                {"z", "_"}, {"x", "-"}, {"c", "+"}, {"v", "="}, {"b", "/"}, {"n", "["}, {"m", "]"}
            };
            for (String[] s : sy) addBoardSpec(specMap, s[0], s[1], false);
        }
        return mapTargetsToSpecBoard(spec, specMap);
    }

    public static List<DynTarget> parseBulkBoardMappings(LayoutSpec spec, String text, boolean autoShift) {
        Map<String, DynTarget> specMap = new LinkedHashMap<>();
        Set<String> seenLower = new LinkedHashSet<>();
        for (BulkKeyRule br : parseBulkKeyRules(text, "", autoShift, false)) {
            String low = br.suffix.toLowerCase(Locale.ROOT);
            if (seenLower.add(low)) {
                DynTarget t = new DynTarget();
                t.press = br.press;
                t.label = br.label;
                t.shiftPress = br.shiftPress;
                t.shiftLabel = br.shiftLabel;
                t.popups = br.popups;
                specMap.put(br.suffix, t);
            }
        }
        return mapTargetsToSpecBoard(spec, specMap);
    }

    private static List<DynTarget> mapTargetsToSpecBoard(LayoutSpec spec, Map<String, DynTarget> specMap) {
        List<DynTarget> out = new ArrayList<>();
        if (spec == null || spec.rows == null) return out;
        for (Map.Entry<String, DynTarget> en : specMap.entrySet()) {
            String keyToken = en.getKey();
            DynTarget tmpl = en.getValue().copy();
            DynTarget probe = new DynTarget();
            assignTargetToken(probe, keyToken);
            if (probe.hasCoord() && probe.row < spec.rows.size() && probe.col < spec.rows.get(probe.row).size()) {
                tmpl.row = probe.row;
                tmpl.col = probe.col;
                out.add(tmpl);
                continue;
            }
            int[] found = findBoardKeyCoord(spec, keyToken);
            if (found != null) {
                tmpl.row = found[0];
                tmpl.col = found[1];
                out.add(tmpl);
            } else {
                tmpl.targetRef = keyToken;
                out.add(tmpl);
            }
        }
        return out;
    }

    private static int[] findBoardKeyCoord(LayoutSpec spec, String tok) {
        if (spec == null || spec.rows == null || tok == null || tok.isEmpty()) return null;
        for (int r = 0; r < spec.rows.size(); r++) {
            List<KeySpec> row = spec.rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                KeySpec k = row.get(c);
                if (k.spacer) continue;
                if (tok.equals(k.id) || tok.equals(k.charVal)) return new int[] {r, c};
            }
        }
        String low = tok.toLowerCase(Locale.ROOT);
        for (int r = 0; r < spec.rows.size(); r++) {
            List<KeySpec> row = spec.rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                KeySpec k = row.get(c);
                if (k.spacer) continue;
                if (k.charVal != null && low.equals(k.charVal.toLowerCase(Locale.ROOT))) {
                    return new int[] {r, c};
                }
            }
        }
        return null;
    }

    private static void addBoardSpec(Map<String, DynTarget> map, String keyChar, String press, boolean autoShift, String... pops) {
        DynTarget t = new DynTarget();
        t.press = press;
        t.label = press;
        if (autoShift) {
            String up = StudioTextUtils.smartUpper(press);
            if (!up.equals(press)) {
                t.shiftPress = up;
                t.shiftLabel = up;
            }
        }
        if (pops != null) {
            for (String p : pops) {
                if (p != null && !p.isEmpty()) t.popups.add(p);
            }
        }
        map.put(keyChar, t);
    }

    private static List<String> splitOutsideBrackets(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '[') depth++;
            else if (ch == ']' && depth > 0) depth--;
            boolean curHasAssign = cur.indexOf("=") >= 0 || cur.indexOf(":") >= 0;
            if ((ch == '\n' || ch == '\r' || ch == ';') && depth == 0) {
                out.add(cur.toString());
                cur.setLength(0);
            } else if (ch == ',' && depth == 0 && curHasAssign) {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    // --- Fast UI Dialogs ---

    public static void applyBulkRulesToInlineKey(KeySpec key, List<BulkKeyRule> gen) {
        if (key == null || gen == null || gen.isEmpty()) return;
        try {
            JSONObject root = (key.dynamicSpec instanceof JSONObject)
                ? new JSONObject(key.dynamicSpec.toString())
                : new JSONObject();
            JSONObject after = root.optJSONObject("after");
            if (after == null) after = new JSONObject();
            JSONObject modes = root.optJSONObject("modes");
            if (modes == null) modes = new JSONObject();
            JSONArray extraRules = root.optJSONArray("rules");
            if (extraRules == null) extraRules = new JSONArray();

            for (BulkKeyRule br : gen) {
                JSONObject eo = new JSONObject();
                if (!br.press.isEmpty()) eo.put("press", br.press);
                if (!br.label.isEmpty()) eo.put("label", br.label);
                if (!br.shiftPress.isEmpty()) eo.put("shift_press", br.shiftPress);
                if (!br.shiftLabel.isEmpty()) eo.put("shift_label", br.shiftLabel);
                if (!br.popups.isEmpty()) eo.put("popups", new JSONArray(br.popups));
                if (br.autoCase) eo.put("auto_case", true);

                List<String> sfxList = !br.suffixes.isEmpty()
                    ? br.suffixes
                    : (br.suffix != null && !br.suffix.isEmpty() ? Collections.singletonList(br.suffix) : Collections.<String>emptyList());
                if (sfxList.size() == 1 && br.mode.isEmpty()) {
                    after.put(sfxList.get(0), eo);
                } else if (sfxList.isEmpty() && !br.mode.isEmpty()) {
                    modes.put(br.mode, eo);
                } else {
                    if (!br.mode.isEmpty()) eo.put("when_mode", br.mode);
                    writeRuleSuffixes(eo, sfxList);
                    extraRules.put(eo);
                }
            }
            if (after.length() > 0) root.put("after", after);
            if (modes.length() > 0) root.put("modes", modes);
            if (extraRules.length() > 0) root.put("rules", extraRules);
            key.dynamicSpec = root;
        } catch (Throwable ignored) {}
    }

    public static List<MatrixRow> buildMatrixRowsForPack(String packId) {
        List<MatrixRow> out = new ArrayList<>();
        if ("devanagari_matra".equals(packId)) {
            out.add(new MatrixRow(TRIGGER_GROUP_PRESETS[0][2], "\u093e", false));
            out.add(new MatrixRow("\u0905", "\u0906", false));
            out.add(new MatrixRow("\u0907", "\u0908", false));
            out.add(new MatrixRow("\u0909", "\u090a", false));
            return out;
        }
        if ("bengali_matra".equals(packId)) {
            out.add(new MatrixRow(TRIGGER_GROUP_PRESETS[1][2], "\u09be", false));
            out.add(new MatrixRow("\u0985", "\u0986", false));
            out.add(new MatrixRow("\u0987", "\u0988", false));
            out.add(new MatrixRow("\u0989", "\u098a", false));
            return out;
        }
        if ("halant_conjunct".equals(packId)) {
            out.add(new MatrixRow(TRIGGER_GROUP_PRESETS[0][2], "\u094d", false));
            out.add(new MatrixRow(TRIGGER_GROUP_PRESETS[1][2], "\u09cd", false));
            return out;
        }
        if ("arabic_forms".equals(packId)) {
            out.add(new MatrixRow("\u0644", "\u0644\u0627", false));
            out.add(new MatrixRow("\u0627", "\u0623", false));
            out.add(new MatrixRow("\u0648", "\u0624", false));
            out.add(new MatrixRow("\u064a", "\u0626", false));
            return out;
        }
        if ("tone_marks".equals(packId)) {
            MatrixRow r1 = new MatrixRow("a", "\u0101", true);
            r1.popups = java.util.Arrays.asList("\u0101", "\u00e1", "\u01ce", "\u00e0");
            MatrixRow r2 = new MatrixRow("e", "\u0113", true);
            r2.popups = java.util.Arrays.asList("\u0113", "\u00e9", "\u011b", "\u00e8");
            MatrixRow r3 = new MatrixRow("i", "\u012b", true);
            r3.popups = java.util.Arrays.asList("\u012b", "\u00ed", "\u01d0", "\u00ec");
            MatrixRow r4 = new MatrixRow("o", "\u014d", true);
            r4.popups = java.util.Arrays.asList("\u014d", "\u00f3", "\u01d2", "\u00f2");
            MatrixRow r5 = new MatrixRow("u", "\u016b", true);
            r5.popups = java.util.Arrays.asList("\u016b", "\u00fa", "\u01d4", "\u00f9");
            Collections.addAll(out, r1, r2, r3, r4, r5);
            return out;
        }
        String[][] data = KEY_PACK_DATA.get(packId);
        if (data != null) {
            boolean isBicameral = !"brackets".equals(packId);
            for (String[] item : data) {
                out.add(new MatrixRow(item[0], item[1], isBicameral));
            }
        }
        return out;
    }

    public static List<BulkKeyRule> expandMatrixRowToRules(
        MatrixRow row, String mode, boolean groupTriggers, boolean globalMatchCase, boolean combiningMode
    ) {
        List<BulkKeyRule> out = new ArrayList<>();
        if (row == null) return out;
        List<String> trigs = parseTriggerGroupText(row.triggerText);
        String outStr = row.outputText != null ? row.outputText : "";
        if (trigs.isEmpty() || (outStr.isEmpty() && row.popups.isEmpty())) return out;

        String useMode = mode != null ? mode.trim() : "";
        boolean syncCase = row.matchCase || globalMatchCase;

        if (groupTriggers && trigs.size() > 1) {
            BulkKeyRule gr = new BulkKeyRule();
            gr.mode = useMode;
            gr.suffixes = new ArrayList<>(trigs);
            gr.suffix = formatSuffixPreview(trigs, 3);
            gr.press = outStr;
            gr.label = outStr;
            gr.popups = new ArrayList<>(row.popups);
            gr.autoCase = syncCase;
            if (syncCase) {
                String upOut = StudioTextUtils.smartUpper(outStr);
                if (!upOut.equals(outStr)) {
                    gr.shiftPress = upOut;
                    gr.shiftLabel = upOut;
                }
            }
            out.add(gr);
            return out;
        }

        for (String trig : trigs) {
            String shiftOut = "";
            if (syncCase) {
                String up = StudioTextUtils.smartUpper(outStr);
                if (!up.equals(outStr)) shiftOut = up;
            }
            String comb = combiningMode ? extractCombiningSuffix(trig, outStr) : null;
            BulkKeyRule r = new BulkKeyRule();
            r.mode = useMode;
            r.suffix = trig;
            r.suffixes = Collections.singletonList(trig);
            r.popups = new ArrayList<>(row.popups);
            if (comb != null) {
                r.press = comb;
                r.label = outStr;
                r.shiftPress = !shiftOut.isEmpty() ? comb : "";
                r.shiftLabel = shiftOut;
            } else {
                r.press = outStr;
                r.label = outStr;
                r.shiftPress = shiftOut;
                r.shiftLabel = shiftOut;
            }
            out.add(r);

            if (syncCase && !shiftOut.isEmpty()) {
                String upTrig = StudioTextUtils.smartUpper(trig);
                if (!upTrig.equals(trig)) {
                    BulkKeyRule ur = new BulkKeyRule();
                    ur.mode = useMode;
                    ur.suffix = upTrig;
                    ur.suffixes = Collections.singletonList(upTrig);
                    ur.popups = StudioTextUtils.uppercasePopupItems(row.popups);
                    if (comb != null) {
                        ur.press = comb;
                        ur.label = shiftOut;
                        ur.shiftPress = comb;
                        ur.shiftLabel = shiftOut;
                    } else {
                        ur.press = shiftOut;
                        ur.label = shiftOut;
                        ur.shiftPress = shiftOut;
                        ur.shiftLabel = shiftOut;
                    }
                    out.add(ur);
                }
            }
        }
        return out;
    }

    public static void openQuickKeyBuilder(
        final Context ctx, final StudioUiTheme theme, final LayoutSpec spec,
        final KeySpec key, final int row, final int col,
        final boolean defaultGlobal, final OnApplied onApplied
    ) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(10), theme.dp(14), theme.dp(10));

        box.addView(theme.label(ctx,
            "Choose a Script Pack (opens in Batch Rule Builder for review) or start an empty Matrix:",
            12f, false, theme.textSecondary));

        final StudioUiTheme.StudioDialog[] dlgRef = new StudioUiTheme.StudioDialog[1];
        TextView emptyBtn = theme.actionChip(ctx, "add", "Open Empty Batch Matrix (+ Bulk Map)", true, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (dlgRef[0] != null) dlgRef[0].dismiss();
                openBatchRuleMatrix(ctx, theme, spec, key, row, col, defaultGlobal, "", null, false, true, false, onApplied);
            }
        });
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = theme.dp(8);
        elp.bottomMargin = theme.dp(8);
        box.addView(emptyBtn, elp);

        for (final String[] pk : KEY_PACKS) {
            LinearLayout rowCard = theme.card(ctx, 8);
            rowCard.setBackground(theme.pressableRect(theme.bgSurfaceAlt, theme.bgKeySelected, 10f, theme.border, 0.7f));
            rowCard.addView(theme.label(ctx, pk[1], 13f, true, theme.textPrimary));
            rowCard.addView(theme.label(ctx, pk[2], 11.5f, false, theme.textSecondary));
            rowCard.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (dlgRef[0] != null) dlgRef[0].dismiss();
                    List<MatrixRow> seed = buildMatrixRowsForPack(pk[0]);
                    boolean latinCase = KEY_PACK_DATA.containsKey(pk[0]) && !"brackets".equals(pk[0]);
                    boolean combDefault = KEY_PACK_MARKS.containsKey(pk[0]);
                    openBatchRuleMatrix(ctx, theme, spec, key, row, col, defaultGlobal, "", seed, latinCase, true, combDefault, onApplied);
                }
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = theme.dp(5);
            box.addView(rowCard, rlp);
        }

        dlgRef[0] = theme.dialog(ctx, "1-Tap Script Packs")
            .setIcon("auto_awesome")
            .setView(theme.wrapScroll(ctx, box))
            .setNegativeButton("Cancel", null)
            .create();
        dlgRef[0].show();
    }

    /**
     * Two-column Batch Rule Builder (Section 3.2 & 3.4) supporting grouped triggers,
     * script presets, optional Aa case sync, and CSV paste.
     */
    public static void openBatchRuleMatrix(
        final Context ctx, final StudioUiTheme theme, final LayoutSpec spec,
        final KeySpec key, final int row, final int col,
        final boolean defaultGlobal, final String initMode,
        final List<MatrixRow> seedRows, final boolean seedMatchCase,
        final boolean seedGroupTriggers, final boolean seedCombining,
        final OnApplied onApplied
    ) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));

        final boolean[] useGlobal = new boolean[] {defaultGlobal};
        final List<MatrixRow> rows = new ArrayList<>();
        if (seedRows != null && !seedRows.isEmpty()) {
            rows.addAll(seedRows);
        } else {
            rows.add(new MatrixRow("", "", seedMatchCase));
            rows.add(new MatrixRow("", "", seedMatchCase));
            rows.add(new MatrixRow("", "", seedMatchCase));
        }

        box.addView(theme.label(ctx,
            "Target Key: R" + (row + 1) + ":C" + (col + 1)
                + " ('" + nonEmpty(key != null ? key.previewLabel(false) : "", "?") + "')",
            12.5f, true, theme.accent));

        final LinearLayout storeTrack = theme.segmentedTrack(ctx);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = theme.dp(6);
        box.addView(storeTrack, stLp);

        final EditText etMode = theme.editText(ctx, "When Mode (optional, blank = After-Context rule)", initMode != null ? initMode : "", true);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = theme.dp(6);
        box.addView(etMode, mlp);

        List<String> modes = collectModeNames(spec);
        if (!modes.isEmpty()) {
            HorizontalScrollView mhs = new HorizontalScrollView(ctx);
            mhs.setHorizontalScrollBarEnabled(false);
            LinearLayout mStrip = new LinearLayout(ctx);
            mStrip.setOrientation(LinearLayout.HORIZONTAL);
            mStrip.setPadding(0, theme.dp(4), 0, theme.dp(2));
            for (final String m : modes) {
                TextView p = theme.pillButton(ctx, m, false);
                p.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { etMode.setText(m); }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = theme.dp(4);
                mStrip.addView(p, lp);
            }
            mhs.addView(mStrip);
            box.addView(mhs);
        }

        // Options row: Match Case (Aa), Group Triggers, Combining
        LinearLayout optRow = new LinearLayout(ctx);
        optRow.setOrientation(LinearLayout.HORIZONTAL);
        optRow.setGravity(Gravity.CENTER_VERTICAL);
        optRow.setPadding(0, theme.dp(4), 0, theme.dp(4));
        final CheckBox cbMatchCase = new CheckBox(ctx);
        cbMatchCase.setText("Match Case (Aa)");
        cbMatchCase.setTextSize(11.5f);
        cbMatchCase.setTextColor(theme.textPrimary);
        cbMatchCase.setChecked(seedMatchCase);
        optRow.addView(cbMatchCase);

        final CheckBox cbGroup = new CheckBox(ctx);
        cbGroup.setText("Group Triggers");
        cbGroup.setTextSize(11.5f);
        cbGroup.setTextColor(theme.textPrimary);
        cbGroup.setChecked(seedGroupTriggers);
        optRow.addView(cbGroup);

        final CheckBox cbComb = new CheckBox(ctx);
        cbComb.setText("Combining");
        cbComb.setTextSize(11.5f);
        cbComb.setTextColor(theme.textPrimary);
        String pCh = key != null ? key.previewLabel(false) : "";
        cbComb.setChecked(seedCombining || pCh.contains("\u00b4") || (key != null && StudioTextUtils.isPureCombiningDiacritic(key.charVal)));
        optRow.addView(cbComb);
        box.addView(optRow);

        // Quick Script Group Insert Strip
        HorizontalScrollView ghs = new HorizontalScrollView(ctx);
        ghs.setHorizontalScrollBarEnabled(false);
        LinearLayout gStrip = new LinearLayout(ctx);
        gStrip.setOrientation(LinearLayout.HORIZONTAL);
        gStrip.setPadding(0, theme.dp(2), 0, theme.dp(6));
        final LinearLayout matrixHost = new LinearLayout(ctx);
        matrixHost.setOrientation(LinearLayout.VERTICAL);

        final Runnable[] renderMatrix = new Runnable[1];
        for (final String[] gp : TRIGGER_GROUP_PRESETS) {
            TextView chip = theme.pillButton(ctx, "+ " + gp[1], false);
            chip.setTextSize(11f);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    boolean replacedBlank = false;
                    for (MatrixRow mr : rows) {
                        if (mr.triggerText.trim().isEmpty() && mr.outputText.trim().isEmpty()) {
                            mr.triggerText = gp[2];
                            replacedBlank = true;
                            break;
                        }
                    }
                    if (!replacedBlank) rows.add(new MatrixRow(gp[2], "", cbMatchCase.isChecked()));
                    cbGroup.setChecked(true);
                    renderMatrix[0].run();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(4);
            gStrip.addView(chip, lp);
        }
        ghs.addView(gStrip);
        box.addView(ghs);

        // Table Header
        LinearLayout tblHdr = new LinearLayout(ctx);
        tblHdr.setOrientation(LinearLayout.HORIZONTAL);
        tblHdr.setPadding(theme.dp(4), theme.dp(4), theme.dp(4), theme.dp(4));
        TextView h1 = theme.label(ctx, "Trigger (Before)", 11.5f, true, theme.textSecondary);
        h1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f));
        TextView h2 = theme.label(ctx, "Result (Key Output)", 11.5f, true, theme.textSecondary);
        h2.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tblHdr.addView(h1);
        tblHdr.addView(h2);
        box.addView(tblHdr);
        box.addView(matrixHost);

        renderMatrix[0] = new Runnable() {
            @Override public void run() {
                storeTrack.removeAllViews();
                String[] stLbls = {"Layout dynamic_rules", "Inline key.dynamic"};
                for (int i = 0; i < 2; i++) {
                    final boolean g = (i == 0);
                    TextView st = theme.segmentedTab(ctx, null, stLbls[i], useGlobal[0] == g, new View.OnClickListener() {
                        @Override public void onClick(View v) { useGlobal[0] = g; renderMatrix[0].run(); }
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (i == 0) lp.rightMargin = theme.dp(2);
                    storeTrack.addView(st, lp);
                }

                matrixHost.removeAllViews();
                for (int i = 0; i < rows.size(); i++) {
                    final int idx = i;
                    final MatrixRow mr = rows.get(i);
                    LinearLayout rLl = new LinearLayout(ctx);
                    rLl.setOrientation(LinearLayout.HORIZONTAL);
                    rLl.setGravity(Gravity.CENTER_VERTICAL);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = theme.dp(5);

                    final EditText etTrig = theme.editText(ctx, "e.g. \u0915, \u0916 or a", mr.triggerText, true);
                    etTrig.setTextSize(12.5f);
                    etTrig.addTextChangedListener(new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void afterTextChanged(Editable s) {
                            mr.triggerText = s != null ? s.toString() : "";
                        }
                    });
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
                    tlp.rightMargin = theme.dp(4);
                    rLl.addView(etTrig, tlp);

                    final EditText etOut = theme.editText(ctx, "Output", mr.outputText, true);
                    etOut.setTextSize(12.5f);
                    etOut.addTextChangedListener(new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void afterTextChanged(Editable s) {
                            mr.outputText = s != null ? s.toString() : "";
                        }
                    });
                    LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f);
                    olp.rightMargin = theme.dp(4);
                    rLl.addView(etOut, olp);

                    final TextView aaBtn = theme.pillButton(ctx, "Aa", mr.matchCase);
                    aaBtn.setTextSize(10.5f);
                    aaBtn.setPadding(theme.dp(6), theme.dp(4), theme.dp(6), theme.dp(4));
                    aaBtn.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            mr.matchCase = !mr.matchCase;
                            renderMatrix[0].run();
                        }
                    });
                    rLl.addView(aaBtn);

                    View delB = theme.iconButton(ctx, "delete", "X", 26, theme.errorBg, theme.errorText, 0, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if (rows.size() > 1) {
                                rows.remove(idx);
                                renderMatrix[0].run();
                            } else {
                                mr.triggerText = "";
                                mr.outputText = "";
                                renderMatrix[0].run();
                            }
                        }
                    });
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    dlp.leftMargin = theme.dp(4);
                    rLl.addView(delB, dlp);

                    matrixHost.addView(rLl, rlp);
                }
            }
        };
        renderMatrix[0].run();

        LinearLayout footRow = new LinearLayout(ctx);
        footRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView addRowBtn = theme.actionChip(ctx, "add", "+ Add Row", false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                rows.add(new MatrixRow("", "", cbMatchCase.isChecked()));
                renderMatrix[0].run();
            }
        });
        LinearLayout.LayoutParams arlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        arlp.rightMargin = theme.dp(6);
        footRow.addView(addRowBtn, arlp);

        TextView pasteBtn = theme.actionChip(ctx, "copy", "Paste Text", false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                final EditText pEt = theme.editText(ctx, "a=\u00e1, e=\u00e9 or \u0915,\u0916=\u093e", "", false);
                pEt.setMinLines(3);
                theme.dialog(ctx, "Paste Bulk Mappings")
                    .setView(pEt)
                    .setPositiveButton("Load into Table", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            String raw = pEt.getText() != null ? pEt.getText().toString() : "";
                            for (BulkKeyRule br : parseBulkKeyRules(raw, "", false, false)) {
                                rows.add(new MatrixRow(br.suffix, !br.label.isEmpty() ? br.label : br.press, cbMatchCase.isChecked()));
                            }
                            renderMatrix[0].run();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            }
        });
        footRow.addView(pasteBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f));
        box.addView(footRow);

        theme.dialog(ctx, "Batch Rule Builder")
            .setView(theme.wrapScroll(ctx, box))
            .setPositiveButton("Apply", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String m = etMode.getText() != null ? etMode.getText().toString().trim() : "";
                    boolean mc = cbMatchCase.isChecked();
                    boolean grp = cbGroup.isChecked();
                    boolean comb = cbComb.isChecked();
                    List<BulkKeyRule> gen = new ArrayList<>();
                    for (MatrixRow mr : rows) {
                        gen.addAll(expandMatrixRowToRules(mr, m, grp, mc, comb));
                    }
                    if (gen.isEmpty()) return;
                    if (useGlobal[0]) {
                        for (BulkKeyRule br : gen) addKeyRuleToLayoutRules(spec, row, col, br);
                    } else if (key != null) {
                        applyBulkRulesToInlineKey(key, gen);
                    }
                    if (onApplied != null) onApplied.onApplied("Batch rules (" + gen.size() + ")");
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private static void attachRuleDragDrop(
        final Context ctx, final StudioUiTheme theme, final View card,
        final View handle, final RuleDisplayItem item
    ) {
        if (handle == null || card == null || item == null || item.onReorder == null || item.dragIndex < 0) return;
        handle.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                ClipData cd = ClipData.newPlainText("rule_idx", String.valueOf(item.dragIndex));
                card.startDragAndDrop(cd, new View.DragShadowBuilder(card), Integer.valueOf(item.dragIndex), 0);
                return true;
            }
        });
        card.setOnDragListener(new View.OnDragListener() {
            @Override public boolean onDrag(View v, DragEvent event) {
                if (event.getAction() == DragEvent.ACTION_DROP && event.getLocalState() instanceof Integer) {
                    int fromIdx = ((Integer) event.getLocalState()).intValue();
                    if (fromIdx != item.dragIndex) {
                        item.onReorder.onMove(fromIdx, item.dragIndex);
                    }
                    return true;
                }
                return event.getAction() == DragEvent.ACTION_DRAG_STARTED || event.getAction() == DragEvent.ACTION_DRAG_ENTERED;
            }
        });
    }

    /**
     * Adaptive compact layout (Section 3.3):
     * - Simple 1-to-1 rules rendered as 2-column compact pills
     * - Grouped/multi-trigger/multi-target rules rendered as full-width expandable cards
     */
    public static void renderAdaptiveRuleGrid(
        final Context ctx, final StudioUiTheme theme, final LinearLayout container,
        final List<RuleDisplayItem> items
    ) {
        if (container == null || items == null) return;
        LinearLayout pendingPair = null;

        for (final RuleDisplayItem item : items) {
            if (!item.isGrouped) {
                if (pendingPair == null) {
                    pendingPair = new LinearLayout(ctx);
                    pendingPair.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    plp.topMargin = theme.dp(4);
                    container.addView(pendingPair, plp);
                }
                LinearLayout pill = new LinearLayout(ctx);
                pill.setOrientation(LinearLayout.HORIZONTAL);
                pill.setGravity(Gravity.CENTER_VERTICAL);
                pill.setBackground(theme.pressableRect(theme.bgKeyDynamic, theme.bgKeySelected, 10f, theme.border, 0.7f));
                pill.setPadding(theme.dp(6), theme.dp(6), theme.dp(6), theme.dp(6));

                if (item.onReorder != null && item.dragIndex >= 0) {
                    android.widget.ImageView handle = theme.makeIcon(ctx, "drag", 14, theme.textSecondary, "::");
                    handle.setPadding(theme.dp(1), theme.dp(3), theme.dp(3), theme.dp(3));
                    LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(theme.dp(18), theme.dp(22));
                    hlp.rightMargin = theme.dp(2);
                    pill.addView(handle, hlp);
                    attachRuleDragDrop(ctx, theme, pill, handle, item);
                }

                TextView tv = theme.label(ctx, item.pillTitle, 11.5f, true, theme.textPrimary);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                pill.addView(tv);

                if (item.hasAa) {
                    TextView aa = theme.label(ctx, "Aa", 9.5f, true, theme.accent);
                    aa.setPadding(theme.dp(4), 0, theme.dp(3), 0);
                    pill.addView(aa);
                }
                if (item.onDelete != null) {
                    View del = theme.iconButton(ctx, "delete", "X", 20, theme.errorBg, theme.errorText, 0, new View.OnClickListener() {
                        @Override public void onClick(View v) { item.onDelete.run(); }
                    });
                    pill.addView(del);
                }
                pill.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (item.onTap != null) item.onTap.run();
                        else if (item.onEdit != null) item.onEdit.run();
                    }
                });

                boolean isFirst = pendingPair.getChildCount() == 0;
                LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (isFirst) klp.rightMargin = theme.dp(4);
                pendingPair.addView(pill, klp);

                if (!isFirst) {
                    pendingPair = null;
                }
            } else {
                if (pendingPair != null) {
                    // Pad trailing odd column for symmetric 2-column alignment
                    View spacer = new View(ctx);
                    pendingPair.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
                    pendingPair = null;
                }
                LinearLayout card = new LinearLayout(ctx);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(theme.roundRect(theme.bgKeyDynamic, 10f, theme.border, 0.75f));
                card.setPadding(theme.dp(9), theme.dp(7), theme.dp(8), theme.dp(7));

                LinearLayout topRow = new LinearLayout(ctx);
                topRow.setOrientation(LinearLayout.HORIZONTAL);
                topRow.setGravity(Gravity.CENTER_VERTICAL);

                if (item.onReorder != null && item.dragIndex >= 0) {
                    android.widget.ImageView handle = theme.makeIcon(ctx, "drag", 18, theme.textSecondary, "::");
                    handle.setPadding(theme.dp(2), theme.dp(6), theme.dp(6), theme.dp(6));
                    LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(theme.dp(24), theme.dp(26));
                    hlp.rightMargin = theme.dp(4);
                    topRow.addView(handle, hlp);
                    attachRuleDragDrop(ctx, theme, card, handle, item);
                }

                LinearLayout txtCol = new LinearLayout(ctx);
                txtCol.setOrientation(LinearLayout.VERTICAL);
                if (!item.triggerBadge.isEmpty() || !item.outputBadge.isEmpty()) {
                    LinearLayout pillRow = new LinearLayout(ctx);
                    pillRow.setOrientation(LinearLayout.HORIZONTAL);
                    pillRow.setGravity(Gravity.CENTER_VERTICAL);
                    if (!item.triggerBadge.isEmpty()) {
                        TextView trigP = theme.badge(ctx, item.triggerBadge, theme.bgSurfaceAlt, theme.textPrimary);
                        trigP.setMaxLines(1);
                        trigP.setEllipsize(TextUtils.TruncateAt.END);
                        pillRow.addView(trigP);
                    }
                    if (!item.triggerBadge.isEmpty() && !item.outputBadge.isEmpty()) {
                        TextView arr = theme.label(ctx, " \u2192 ", 12f, true, theme.accent);
                        pillRow.addView(arr);
                    }
                    if (!item.outputBadge.isEmpty()) {
                        TextView outP = theme.badge(ctx, item.outputBadge, theme.okBg, theme.okText);
                        outP.setMaxLines(1);
                        outP.setEllipsize(TextUtils.TruncateAt.END);
                        pillRow.addView(outP);
                    }
                    txtCol.addView(pillRow);
                } else {
                    txtCol.addView(theme.label(ctx, item.pillTitle, 12f, true, theme.textPrimary));
                }
                if (item.badgeText != null && !item.badgeText.isEmpty()) {
                    TextView sub = theme.label(ctx, item.badgeText, 10.5f, false, theme.textSecondary);
                    sub.setPadding(0, theme.dp(3), 0, 0);
                    txtCol.addView(sub);
                }
                topRow.addView(txtCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                if (item.onEdit != null) {
                    topRow.addView(theme.iconButton(ctx, "edit", "E", 24, theme.bgSurface, theme.textPrimary, theme.border, new View.OnClickListener() {
                        @Override public void onClick(View v) { item.onEdit.run(); }
                    }));
                }
                if (item.onCopy != null) {
                    View cp = theme.iconButton(ctx, "copy", "C", 24, theme.bgSurface, theme.textPrimary, theme.border, new View.OnClickListener() {
                        @Override public void onClick(View v) { item.onCopy.run(); }
                    });
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    clp.leftMargin = theme.dp(4);
                    topRow.addView(cp, clp);
                }
                if (item.onDelete != null) {
                    View dl = theme.iconButton(ctx, "delete", "X", 24, theme.errorBg, theme.errorText, 0, new View.OnClickListener() {
                        @Override public void onClick(View v) { item.onDelete.run(); }
                    });
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    dlp.leftMargin = theme.dp(4);
                    topRow.addView(dl, dlp);
                }
                card.addView(topRow);

                if (item.expandedDetail != null && !item.expandedDetail.isEmpty()) {
                    final TextView detailTv = theme.label(ctx, item.expandedDetail, 11f, false, theme.textSecondary);
                    detailTv.setPadding(0, theme.dp(5), 0, 0);
                    detailTv.setVisibility(View.GONE);
                    card.addView(detailTv);
                    card.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            detailTv.setVisibility(detailTv.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                        }
                    });
                } else if (item.onTap != null) {
                    card.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) { item.onTap.run(); }
                    });
                }

                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.topMargin = theme.dp(5);
                container.addView(card, clp);
            }
        }
        if (pendingPair != null) {
            View spacer = new View(ctx);
            pendingPair.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        }
    }

    /**
     * Lightweight inline popover dialog (Section 3.3) to tweak a single rule quickly without losing scroll.
     */
    public static void showQuickInlineRulePopover(
        final Context ctx, final StudioUiTheme theme,
        final String initMode, final List<String> initSuffixes, final String initOutput, final boolean initAutoCase,
        final QuickPopoverCallback cb
    ) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(8), theme.dp(14), theme.dp(8));

        final EditText etTrig = addEdit(box, theme, "Trigger(s) (comma-separated for group)",
            initSuffixes != null ? TextUtils.join(", ", initSuffixes) : "");
        final EditText etOut = addEdit(box, theme, "Output (press / label)", initOutput != null ? initOutput : "");
        final EditText etMode = addEdit(box, theme, "When Mode (optional)", initMode != null ? initMode : "");
        final CheckBox cbAa = new CheckBox(ctx);
        cbAa.setText("Match Case (Aa)");
        cbAa.setTextColor(theme.textPrimary);
        cbAa.setChecked(initAutoCase);
        box.addView(cbAa);

        StudioUiTheme.SheetBuilder b = theme.dialog(ctx, "Quick Edit Rule")
            .setView(box)
            .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (cb != null) {
                        cb.onSave(
                            etMode.getText() != null ? etMode.getText().toString().trim() : "",
                            parseTriggerGroupText(etTrig.getText() != null ? etTrig.getText().toString() : ""),
                            etOut.getText() != null ? etOut.getText().toString() : "",
                            cbAa.isChecked()
                        );
                    }
                }
            })
            .setNegativeButton("Full Editor...", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    if (cb != null) cb.onFullEditor();
                }
            });
        if (cb != null) {
            b.setNeutralButton("Delete", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { cb.onDelete(); }
            });
        }
        b.show();
    }

    public interface QuickPopoverCallback {
        void onSave(String mode, List<String> triggers, String output, boolean matchCase);
        void onFullEditor();
        void onDelete();
    }

    /**
     * Pinned Live Sequence Preview Strip (Section 3.5):
     * Evaluates active dynamic rules live as the user types/pastes context text.
     */
    public static View buildLivePreviewStrip(
        final Context ctx, final StudioUiTheme theme, final LayoutSpec spec,
        final KeySpec focusKey, final int focusRow, final int focusCol,
        final String[] contextState, final String[] modeState, final boolean[] shiftState
    ) {
        LinearLayout card = theme.card(ctx, 10);
        card.setBackground(theme.roundRect(theme.bgSurfaceAlt, 12f, theme.accent, 1.0f));

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = theme.label(ctx, "Live Sequence Preview", 12f, true, theme.accent);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(title);

        final TextView shiftBtn = theme.pillButton(ctx, "Shift Aa", shiftState[0]);
        shiftBtn.setTextSize(10.5f);
        shiftBtn.setPadding(theme.dp(8), theme.dp(3), theme.dp(8), theme.dp(3));
        hdr.addView(shiftBtn);
        card.addView(hdr);

        List<String> modes = collectModeNames(spec);
        final LinearLayout modeStrip = new LinearLayout(ctx);
        modeStrip.setOrientation(LinearLayout.HORIZONTAL);
        if (!modes.isEmpty()) {
            HorizontalScrollView mhs = new HorizontalScrollView(ctx);
            mhs.setHorizontalScrollBarEnabled(false);
            modeStrip.setPadding(0, theme.dp(5), 0, theme.dp(2));
            mhs.addView(modeStrip);
            card.addView(mhs);
        }

        LinearLayout inputRow = new LinearLayout(ctx);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams irlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        irlp.topMargin = theme.dp(6);

        final EditText etCtx = theme.editText(ctx, "Type before-cursor text (e.g. \u0915, \u0905, a, http)...", contextState[0], true);
        etCtx.setTextSize(12.5f);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        elp.rightMargin = theme.dp(8);
        inputRow.addView(etCtx, elp);

        // Live adjacent keycap tile
        final FrameLayout keyTile = new FrameLayout(ctx);
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(theme.dp(52), theme.dp(42));
        klp.rightMargin = theme.dp(6);
        final TextView tileLbl = new TextView(ctx);
        tileLbl.setGravity(Gravity.CENTER);
        tileLbl.setTextSize(15f);
        tileLbl.setTypeface(Typeface.DEFAULT_BOLD);
        Typeface specTf = StudioFontManager.resolveTypeface(ctx, spec);
        float specFontScale = spec != null ? StudioFontManager.clampScale(spec.fontScale) : 1.0f;
        if (specTf != null) {
            StudioFontManager.applyToTextView(tileLbl, specTf, true, specFontScale);
        }
        keyTile.addView(tileLbl, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        inputRow.addView(keyTile, klp);

        final TextView resultPill = theme.label(ctx, "", 12f, true, theme.okText);
        resultPill.setPadding(theme.dp(8), theme.dp(6), theme.dp(8), theme.dp(6));
        resultPill.setBackground(theme.roundRect(theme.bgKeyDynamic, 8f, theme.border, 0.7f));
        inputRow.addView(resultPill);
        card.addView(inputRow, irlp);

        final Runnable[] refreshPreview = new Runnable[1];
        refreshPreview[0] = new Runnable() {
            @Override public void run() {
                String before = contextState[0] != null ? contextState[0] : "";
                String activeMode = modeState[0] != null ? modeState[0] : "";
                boolean shifted = shiftState[0];

                if (!modes.isEmpty()) {
                    modeStrip.removeAllViews();
                    List<String> allM = new ArrayList<>();
                    allM.add("");
                    allM.addAll(modes);
                    for (final String m : allM) {
                        TextView mp = theme.pillButton(ctx, m.isEmpty() ? "Mode: Off" : m, m.equals(activeMode));
                        mp.setTextSize(10.5f);
                        mp.setPadding(theme.dp(8), theme.dp(3), theme.dp(8), theme.dp(3));
                        mp.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                modeState[0] = m;
                                refreshPreview[0].run();
                            }
                        });
                        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        mlp.rightMargin = theme.dp(4);
                        modeStrip.addView(mp, mlp);
                    }
                }

                shiftBtn.setBackground(theme.pressableRect(
                    shifted ? theme.accent : theme.bgSurface, theme.bgKeySelected, 16f, shifted ? 0 : theme.border, shifted ? 0f : 0.8f));
                shiftBtn.setTextColor(shifted ? theme.onAccent : theme.textPrimary);

                ExtractedRules er = StudioRuleEngine.extractNormalizedRules(spec, null);
                RuleKeyOverride matched = null;
                int matchedCount = 0;
                if (er != null && er.rules != null) {
                    boolean[] hitFlag = new boolean[1];
                    for (CompiledRule cr : er.rules) {
                        if (cr.whenMode.isEmpty() && cr.suffix.isEmpty() && cr.suffixRegex.isEmpty() && activeMode.isEmpty() && before.isEmpty()) continue;
                        Matcher pm = StudioRuleEngine.matchCompiledRule(cr, activeMode, before, hitFlag);
                        if (!hitFlag[0]) continue;
                        for (RuleKeyOverride ov : cr.keys) {
                            RuleKeyOverride resolvedOv = StudioRuleEngine.resolveOverrideForMatch(cr, ov, pm);
                            if (focusRow >= 0 && focusCol >= 0) {
                                if (ov.row == focusRow && ov.col == focusCol) {
                                    if (matched == null) matched = resolvedOv;
                                    matchedCount++;
                                    break;
                                }
                            } else {
                                if (matched == null) matched = resolvedOv;
                                matchedCount++;
                            }
                        }
                    }
                }

                if (matched != null) {
                    String outPressRaw = shifted && matched.shiftPress != null && !matched.shiftPress.isEmpty()
                        ? matched.shiftPress : matched.press;
                    String outPress = StudioRuleEngine.readablePressPreview(outPressRaw);
                    String outLbl = shifted && matched.shiftLabel != null && !matched.shiftLabel.isEmpty()
                        ? matched.shiftLabel : (!matched.label.isEmpty() ? matched.label : outPress);
                    theme.styleKeycap(keyTile, "char", true, true, 8f);
                    tileLbl.setTextColor(theme.okText);
                    tileLbl.setText(nonEmpty(outLbl, "?"));
                    String combined = before + (outPress != null ? outPress : "");
                    if (focusRow < 0 && matchedCount > 1) {
                        resultPill.setText(matchedCount + " keys  (" + combined + ")");
                    } else {
                        resultPill.setText(combined.isEmpty() ? "(match)" : combined);
                    }
                } else {
                    String baseLbl = focusKey != null ? nonEmpty(focusKey.previewLabel(shifted), "?") : "\u2022";
                    String baseCh = focusKey != null && focusKey.charVal != null ? focusKey.charVal : "";
                    theme.styleKeycap(keyTile, "char", false, false, 8f);
                    tileLbl.setTextColor(theme.textPrimary);
                    tileLbl.setText(baseLbl);
                    resultPill.setText(focusKey != null ? (before + baseCh) : "No active match");
                }
            }
        };

        shiftBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                shiftState[0] = !shiftState[0];
                refreshPreview[0].run();
            }
        });
        etCtx.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                contextState[0] = s != null ? s.toString() : "";
                refreshPreview[0].run();
            }
        });
        refreshPreview[0].run();
        return card;
    }

    /**
     * Interactive board-level dynamic layer / rule mapper:
     * Pick a trigger (mode and/or after), tap any key on the mini-keyboard OR apply a 1-tap preset / bulk line!
     */
    public static void openBatchLayerBuilder(
        final Context ctx, final StudioUiTheme theme, final LayoutSpec spec,
        final String initMode, final String initSuffix, final int existingRuleIdx,
        final OnApplied onApplied
    ) {
        if (spec == null) return;
        JSONArray gRules = spec.dynamicRules != null ? spec.dynamicRules.optJSONArray("rules") : null;
        final JSONObject curRule = (existingRuleIdx >= 0 && gRules != null) ? gRules.optJSONObject(existingRuleIdx) : null;

        final List<DynTarget> workingTargets = curRule != null ? parseRuleTargets(curRule) : new ArrayList<DynTarget>();
        String startMode = curRule != null ? readRuleMode(curRule) : (initMode != null ? initMode : "");
        List<String> startSfxList = curRule != null
            ? readRuleSuffixes(curRule)
            : (initSuffix != null && !initSuffix.isEmpty() ? Collections.singletonList(initSuffix) : Collections.<String>emptyList());
        String startSfx = TextUtils.join(", ", startSfxList);
        String startRegex = curRule != null ? readRuleSuffixRegex(curRule) : "";
        int startPri = curRule != null ? curRule.optInt("priority", 0) : 0;
        boolean startAc = curRule != null && curRule.optBoolean("auto_case", false);

        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));

        TextView lblM = theme.label(ctx, "Trigger Mode (optional, e.g. accents, greek)", 11.5f, true, theme.textSecondary);
        box.addView(lblM);
        final EditText etMode = theme.editText(ctx, "e.g. accents, greek (or leave blank for always)", startMode, true);
        box.addView(etMode);

        List<String> modes = collectModeNames(spec);
        HorizontalScrollView mhs = new HorizontalScrollView(ctx);
        mhs.setHorizontalScrollBarEnabled(false);
        LinearLayout mStrip = new LinearLayout(ctx);
        mStrip.setOrientation(LinearLayout.HORIZONTAL);
        mStrip.setPadding(0, theme.dp(4), 0, theme.dp(4));
        Set<String> quickModes = new LinkedHashSet<>(modes);
        Collections.addAll(quickModes, "accents", "greek", "math", "ipa");
        TextView offPill = theme.pillButton(ctx, "(None)", startMode.isEmpty());
        offPill.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { etMode.setText(""); }
        });
        mStrip.addView(offPill);
        for (final String qm : quickModes) {
            TextView p = theme.pillButton(ctx, qm, qm.equals(startMode));
            p.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { etMode.setText(qm); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = theme.dp(4);
            mStrip.addView(p, lp);
        }
        mhs.addView(mStrip);
        box.addView(mhs);

        TextView lblS = theme.label(ctx, "Trigger After Text (optional suffix, e.g. q or http)", 11.5f, true, theme.textSecondary);
        box.addView(lblS);
        final EditText etSfx = theme.editText(ctx, "Preceding character/text", startSfx, true);
        box.addView(etSfx);

        TextView lblRx = theme.label(ctx, "Trigger Suffix Regex (optional, e.g. ([aei])o$)", 11.5f, true, theme.textSecondary);
        lblRx.setPadding(0, theme.dp(4), 0, 0);
        box.addView(lblRx);
        final EditText etRegex = theme.editText(ctx, "suffix_regex (distinct from literal suffix)", startRegex, true);
        box.addView(etRegex);

        LinearLayout optRow = new LinearLayout(ctx);
        optRow.setOrientation(LinearLayout.HORIZONTAL);
        optRow.setGravity(Gravity.CENTER_VERTICAL);
        optRow.setPadding(0, theme.dp(4), 0, theme.dp(4));
        final CheckBox cbAutoShift = new CheckBox(ctx);
        cbAutoShift.setText("Auto Shift");
        cbAutoShift.setTextColor(theme.textPrimary);
        cbAutoShift.setChecked(true);
        optRow.addView(cbAutoShift);
        final CheckBox cbAutoCase = new CheckBox(ctx);
        cbAutoCase.setText("auto_case");
        cbAutoCase.setTextColor(theme.textPrimary);
        cbAutoCase.setChecked(startAc);
        optRow.addView(cbAutoCase);
        final EditText etPri = theme.editText(ctx, "pri", String.valueOf(startPri), true);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(theme.dp(56), ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = theme.dp(8);
        optRow.addView(etPri, plp);
        box.addView(optRow);

        final boolean warnCoordShift = hasCoordRulesOrAltPages(spec);
        final CheckBox cbToggleKey = new CheckBox(ctx);
        cbToggleKey.setText(warnCoordShift
            ? "Auto-add mode_toggle key if missing (may shift coord rules / alt_pages)"
            : "Auto-add mode_toggle key if missing");
        cbToggleKey.setTextColor(theme.accent);
        cbToggleKey.setChecked(existingRuleIdx < 0);
        box.addView(cbToggleKey);

        final LinearLayout boardHost = new LinearLayout(ctx);
        boardHost.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout listHost = new LinearLayout(ctx);
        listHost.setOrientation(LinearLayout.VERTICAL);

        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = new Runnable() {
            @Override public void run() {
                Map<String, DynTarget> byCoord = new LinkedHashMap<>();
                for (DynTarget t : workingTargets) byCoord.put(t.stableKey(), t);

                boardHost.removeAllViews();
                if (spec.rows != null) {
                    for (int r = 0; r < spec.rows.size(); r++) {
                        final int rIdx = r;
                        List<KeySpec> row = spec.rows.get(r);
                        LinearLayout rLl = new LinearLayout(ctx);
                        rLl.setOrientation(LinearLayout.HORIZONTAL);
                        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(34));
                        rlp.bottomMargin = theme.dp(3);
                        for (int c = 0; c < row.size(); c++) {
                            final int cIdx = c;
                            final KeySpec k = row.get(c);
                            String ck = rIdx + "," + cIdx;
                            final DynTarget mapped = byCoord.get(ck);
                            TextView tile = new TextView(ctx);
                            tile.setGravity(Gravity.CENTER);
                            tile.setSingleLine(true);
                            tile.setTextSize(10.5f);
                            tile.setTypeface(mapped != null ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                            String baseLbl = nonEmpty(k.previewLabel(false), k.spacer ? "" : "?");
                            if (mapped != null) {
                                tile.setText(!mapped.label.isEmpty() ? mapped.label : (!mapped.press.isEmpty() ? mapped.press : "*"));
                                tile.setTextColor(theme.okText);
                                tile.setBackground(theme.pressableRect(theme.bgKeyDynamic, theme.bgKeySelected, 6f, theme.accent, 1.2f));
                            } else {
                                tile.setText(baseLbl);
                                tile.setTextColor(k.spacer ? theme.textSecondary : theme.textPrimary);
                                tile.setBackground(theme.pressableRect(
                                    k.spacer ? theme.bgPage : theme.bgKeyChar, theme.bgKeySelected, 6f, theme.border, 0.7f));
                            }
                            if (!k.spacer) {
                                tile.setOnClickListener(new View.OnClickListener() {
                                    @Override public void onClick(View v) {
                                        showFastKeyOverrideDialog(ctx, theme, spec, rIdx, cIdx, mapped, cbAutoShift.isChecked(), workingTargets, rebuild[0]);
                                    }
                                });
                            }
                            LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.MATCH_PARENT, (float) k.effectiveWeight());
                            if (cIdx < row.size() - 1) klp.rightMargin = theme.dp(2);
                            rLl.addView(tile, klp);
                        }
                        boardHost.addView(rLl, rlp);
                    }
                }

                listHost.removeAllViews();
                TextView cnt = theme.label(ctx, "Mapped Targets (" + workingTargets.size() + ") — tap board above or edit below:",
                    11.5f, true, theme.accent);
                cnt.setPadding(0, theme.dp(6), 0, theme.dp(3));
                listHost.addView(cnt);

                for (int i = 0; i < workingTargets.size(); i++) {
                    final int tIdx = i;
                    final DynTarget dt = workingTargets.get(i);
                    LinearLayout r = new LinearLayout(ctx);
                    r.setOrientation(LinearLayout.HORIZONTAL);
                    r.setGravity(Gravity.CENTER_VERTICAL);
                    r.setBackground(theme.roundRect(theme.bgSurfaceAlt, 8f, theme.border, 0.7f));
                    r.setPadding(theme.dp(8), theme.dp(4), theme.dp(6), theme.dp(4));
                    TextView tv = theme.label(ctx, dt.displayTarget(spec) + "  \u2192  " + dt.displayEffect(), 11.5f, false, theme.textPrimary);
                    tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    r.addView(tv);
                    r.addView(theme.iconButton(ctx, "edit", "E", 24, theme.bgSurface, theme.textPrimary, theme.border, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            showEditTargetDialog(ctx, theme, spec, dt, workingTargets, rebuild[0]);
                        }
                    }));
                    View delB = theme.iconButton(ctx, "delete", "X", 24, theme.errorBg, theme.errorText, 0, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            workingTargets.remove(tIdx);
                            rebuild[0].run();
                        }
                    });
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    dlp.leftMargin = theme.dp(4);
                    r.addView(delB, dlp);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = theme.dp(3);
                    listHost.addView(r, rlp);
                }
            }
        };

        // Quick 1-Tap Preset Overlay Strip
        box.addView(theme.divider(ctx));
        box.addView(theme.label(ctx, "1-Tap Board Presets (auto-maps to matching keys):", 11.5f, true, theme.textSecondary));
        HorizontalScrollView phs = new HorizontalScrollView(ctx);
        phs.setHorizontalScrollBarEnabled(false);
        LinearLayout pRow = new LinearLayout(ctx);
        pRow.setOrientation(LinearLayout.HORIZONTAL);
        pRow.setPadding(0, theme.dp(4), 0, theme.dp(6));
        for (final String[] bp : BOARD_PACKS) {
            TextView pill = theme.actionChip(ctx, "auto_awesome", bp[1], false, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (etMode.getText().toString().trim().isEmpty() && etSfx.getText().toString().trim().isEmpty()) {
                        etMode.setText(bp[0]);
                    }
                    mergeTargets(workingTargets, buildBoardPresetTargets(spec, bp[0], cbAutoShift.isChecked()));
                    rebuild[0].run();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(5);
            pRow.addView(pill, lp);
        }
        phs.addView(pRow);
        box.addView(phs);

        // Quick Bulk Text Mapper Strip
        LinearLayout bulkRow = new LinearLayout(ctx);
        bulkRow.setOrientation(LinearLayout.HORIZONTAL);
        bulkRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText etBulk = theme.editText(ctx, "Quick map: a=\u00e1, b=\u03b2, q=1 [\u00b9]", "", true);
        LinearLayout.LayoutParams ebp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ebp.rightMargin = theme.dp(6);
        bulkRow.addView(etBulk, ebp);
        bulkRow.addView(theme.actionChip(ctx, "add", "Map", true, new View.OnClickListener() {
            @Override public void onClick(View v) {
                String txt = etBulk.getText() != null ? etBulk.getText().toString().trim() : "";
                if (txt.isEmpty()) return;
                mergeTargets(workingTargets, parseBulkBoardMappings(spec, txt, cbAutoShift.isChecked()));
                etBulk.setText("");
                rebuild[0].run();
            }
        }));
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brp.bottomMargin = theme.dp(8);
        box.addView(bulkRow, brp);

        box.addView(theme.label(ctx, "Tap ANY key on the mini-keyboard to set/edit its override:", 11.5f, true, theme.accent));
        box.addView(boardHost);
        box.addView(listHost);
        rebuild[0].run();

        StudioUiTheme.SheetBuilder b = theme.dialog(ctx, existingRuleIdx >= 0 ? "Edit Rule #" + (existingRuleIdx + 1) : "Fast Dynamic Layer / Rule Builder")
            .setView(theme.wrapScroll(ctx, box))
            .setPositiveButton("Save Rule", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    try {
                        String m = etMode.getText() != null ? etMode.getText().toString().trim() : "";
                        String s = etSfx.getText() != null ? etSfx.getText().toString() : "";
                        String rx = etRegex.getText() != null ? etRegex.getText().toString() : "";
                        JSONObject ro = curRule != null ? new JSONObject(curRule.toString()) : new JSONObject();
                        writeRuleMode(ro, m);
                        if (!ro.has("when_mode") && !ro.has("mode") && m.isEmpty()) ro.put("mode", "");
                        writeRuleSuffixes(ro, parseTriggerGroupText(s));
                        writeRuleSuffixRegex(ro, rx);
                        ro.remove("priority");
                        try {
                            int pri = Integer.parseInt(etPri.getText().toString().trim());
                            if (pri != 0) ro.put("priority", pri);
                        } catch (NumberFormatException ignored) {}
                        if (cbAutoCase.isChecked()) ro.put("auto_case", true);
                        else ro.remove("auto_case");
                        writeRuleTargets(ro, workingTargets);

                        JSONObject dr = ensureDynRulesObj(spec);
                        JSONArray arr = dr.optJSONArray("rules");
                        if (arr == null) {
                            arr = new JSONArray();
                            dr.put("rules", arr);
                        }
                        if (existingRuleIdx >= 0 && existingRuleIdx < arr.length()) {
                            arr.put(existingRuleIdx, ro);
                        } else {
                            arr.put(ro);
                        }
                        boolean addedToggle = false;
                        if (cbToggleKey.isChecked() && !m.isEmpty()) {
                            addedToggle = ensureModeToggleKeyExists(spec, m);
                        }
                        if (onApplied != null) onApplied.onApplied("Save dynamic rule");
                        if (addedToggle && warnCoordShift) {
                            theme.dialog(ctx, "Check Coordinates & Sub-Pages")
                                .setMessage("Inserted a '" + m + "' mode_toggle key into the base bottom row. Existing row/col rules or alt_pages may now be shifted — please verify them.")
                                .setPositiveButton("OK", null)
                                .show();
                        }
                    } catch (Throwable t) {
                        theme.dialog(ctx, "Error").setMessage(t.getMessage()).setPositiveButton("OK", null).show();
                    }
                }
            })
            .setNegativeButton("Cancel", null);
        if (existingRuleIdx >= 0) {
            b.setNeutralButton("Delete Rule", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    deleteGlobalRule(spec, existingRuleIdx);
                    if (onApplied != null) onApplied.onApplied("Delete dynamic rule");
                }
            });
        }
        b.show();
    }

    private static void mergeTargets(List<DynTarget> dest, List<DynTarget> incoming) {
        if (incoming == null) return;
        for (DynTarget nt : incoming) {
            String sk = nt.stableKey();
            boolean found = false;
            for (int i = 0; i < dest.size(); i++) {
                if (dest.get(i).stableKey().equals(sk)) {
                    dest.set(i, nt);
                    found = true;
                    break;
                }
            }
            if (!found) dest.add(nt);
        }
    }

    private static void showFastKeyOverrideDialog(
        final Context ctx, final StudioUiTheme theme, final LayoutSpec spec,
        final int row, final int col, final DynTarget existing,
        final boolean defaultAutoShift, final List<DynTarget> workingTargets, final Runnable onUpdated
    ) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(8), theme.dp(14), theme.dp(8));

        String origSym = "";
        if (spec != null && spec.rows != null && row < spec.rows.size() && col < spec.rows.get(row).size()) {
            origSym = spec.rows.get(row).get(col).previewLabel(false);
        }
        box.addView(theme.label(ctx, "Key R" + (row + 1) + ":C" + (col + 1) + " (base '" + origSym + "')", 12.5f, true, theme.accent));

        final EditText etPress = addEdit(box, theme, "Press Output (char or mark)", existing != null ? existing.press : "");
        final EditText etPop = addEdit(box, theme, "Popups (optional, comma/space separated)",
            existing != null ? TextUtils.join(" ", existing.popups) : "");
        final CheckBox cbAutoShift = new CheckBox(ctx);
        cbAutoShift.setText("Auto-fill Shift Uppercase & Popups");
        cbAutoShift.setTextColor(theme.textPrimary);
        cbAutoShift.setChecked(defaultAutoShift);
        box.addView(cbAutoShift);

        StudioUiTheme.SheetBuilder b = theme.dialog(ctx, "Quick Map R" + (row + 1) + ":C" + (col + 1))
            .setView(box)
            .setPositiveButton("Set", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String p = etPress.getText() != null ? etPress.getText().toString() : "";
                    List<String> pops = splitList(etPop.getText() != null ? etPop.getText().toString() : "");
                    if (p.isEmpty() && pops.isEmpty()) return;
                    String prevPress = existing != null ? existing.press : "";
                    String prevUpper = prevPress.isEmpty() ? "" : StudioTextUtils.smartUpper(prevPress);
                    DynTarget nt = existing != null ? existing.copy() : new DynTarget();
                    nt.row = row;
                    nt.col = col;
                    nt.targetRef = "";
                    nt.press = p;
                    if (!p.isEmpty() && !StudioTextUtils.isPureCombiningDiacritic(p)) {
                        if (nt.label.isEmpty() || nt.label.equals(prevPress)) {
                            nt.label = p;
                        }
                    } else if (nt.label.equals(prevPress)) {
                        nt.label = "";
                    }
                    nt.popups = pops;
                    if (cbAutoShift.isChecked() && !p.isEmpty()) {
                        String up = StudioTextUtils.smartUpper(p);
                        boolean shiftWasMirror = nt.shiftPress.isEmpty() || nt.shiftPress.equals(prevUpper);
                        boolean shiftLblWasMirror = nt.shiftLabel.isEmpty() || nt.shiftLabel.equals(prevUpper);
                        if (!up.equals(p)) {
                            if (shiftWasMirror) nt.shiftPress = up;
                            if (shiftLblWasMirror) nt.shiftLabel = up;
                        } else {
                            if (shiftWasMirror && !prevUpper.equals(prevPress)) nt.shiftPress = "";
                            if (shiftLblWasMirror && !prevUpper.equals(prevPress)) nt.shiftLabel = "";
                        }
                    }
                    mergeTargets(workingTargets, Collections.singletonList(nt));
                    onUpdated.run();
                }
            })
            .setNegativeButton("Full Edit...", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    DynTarget seed = existing != null ? existing : new DynTarget();
                    seed.row = row;
                    seed.col = col;
                    showEditTargetDialog(ctx, theme, spec, seed, workingTargets, onUpdated);
                }
            });
        if (existing != null) {
            b.setNeutralButton("Remove", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    workingTargets.remove(existing);
                    onUpdated.run();
                }
            });
        }
        b.show();
    }

    public static void showEditTargetDialog(
        final Context ctx, final StudioUiTheme theme, final LayoutSpec spec,
        final DynTarget existing, final List<DynTarget> workingTargets, final Runnable onUpdated
    ) {
        final DynTarget cur = existing != null ? existing.copy() : new DynTarget();
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(14), theme.dp(8), theme.dp(14), theme.dp(8));

        String tgtInit = cur.hasCoord() ? (cur.row + "," + cur.col) : nonEmpty(cur.targetRef, cur.view);
        final EditText etTgt = addEdit(box, theme, "Target (row,col like 3,2 OR char OR key id)", tgtInit);
        final EditText etPress = addEdit(box, theme, "Base Press (press / set)", cur.press);
        final EditText etLbl = addEdit(box, theme, "Base Label (optional)", cur.label);
        final EditText etSh = addEdit(box, theme, "Shift Press (optional, auto if empty)", cur.shiftPress);
        final EditText etShLbl = addEdit(box, theme, "Shift Label (optional)", cur.shiftLabel);
        final EditText etPop = addEdit(box, theme, "Base Popups (comma/space separated)", TextUtils.join(", ", cur.popups));
        final EditText etPlbl = addEdit(box, theme, "Base Popup Labels", TextUtils.join(", ", cur.popupLabels));
        final EditText etSpop = addEdit(box, theme, "Shift Popups", TextUtils.join(", ", cur.shiftPopups));
        final EditText etSplbl = addEdit(box, theme, "Shift Popup Labels", TextUtils.join(", ", cur.shiftPopupLabels));

        StudioUiTheme.SheetBuilder b = theme.dialog(ctx, "Override " + cur.displayTarget(spec))
            .setView(theme.wrapScroll(ctx, box))
            .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    DynTarget nt = new DynTarget();
                    String tStr = etTgt.getText() != null ? etTgt.getText().toString().trim() : "";
                    if (tStr.isEmpty()) return;
                    assignTargetToken(nt, tStr);
                    nt.press = etPress.getText().toString();
                    nt.label = etLbl.getText().toString();
                    nt.shiftPress = etSh.getText().toString();
                    nt.shiftLabel = etShLbl.getText().toString();
                    nt.popups = splitList(etPop.getText().toString());
                    nt.popupLabels = splitList(etPlbl.getText().toString());
                    nt.shiftPopups = splitList(etSpop.getText().toString());
                    nt.shiftPopupLabels = splitList(etSplbl.getText().toString());
                    nt.replacePrefix = cur.replacePrefix;
                    if (existing != null) workingTargets.remove(existing);
                    mergeTargets(workingTargets, Collections.singletonList(nt));
                    onUpdated.run();
                }
            })
            .setNegativeButton("Cancel", null);
        if (existing != null && workingTargets.contains(existing)) {
            b.setNeutralButton("Remove", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    workingTargets.remove(existing);
                    onUpdated.run();
                }
            });
        }
        b.show();
    }

    public static void showPickBoardTargetDialog(
        final Context ctx, final StudioUiTheme theme, final LayoutSpec spec, final OnTargetSelected cb
    ) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));
        box.addView(theme.label(ctx, "Tap the target key on the keyboard:", 12f, true, theme.accent));

        final StudioUiTheme.StudioDialog[] dlgRef = new StudioUiTheme.StudioDialog[1];
        if (spec != null && spec.rows != null) {
            for (int r = 0; r < spec.rows.size(); r++) {
                final int rIdx = r;
                LinearLayout rowLl = new LinearLayout(ctx);
                rowLl.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(36));
                rlp.topMargin = theme.dp(3);
                List<KeySpec> row = spec.rows.get(r);
                for (int c = 0; c < row.size(); c++) {
                    final int cIdx = c;
                    KeySpec k = row.get(c);
                    TextView tv = new TextView(ctx);
                    tv.setGravity(Gravity.CENTER);
                    tv.setSingleLine(true);
                    tv.setTextSize(11f);
                    tv.setText(k.spacer ? "" : nonEmpty(k.previewLabel(false), "?"));
                    tv.setTextColor(k.spacer ? theme.textSecondary : theme.textPrimary);
                    theme.styleKeycap(tv, k.spacer ? "dark" : "char", false, false, 6f);
                    if (!k.spacer) {
                        tv.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                if (dlgRef[0] != null) dlgRef[0].dismiss();
                                if (cb != null) cb.onSelected(rIdx, cIdx, "");
                            }
                        });
                    }
                    LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, (float) k.effectiveWeight());
                    if (c < row.size() - 1) klp.rightMargin = theme.dp(2);
                    rowLl.addView(tv, klp);
                }
                box.addView(rowLl, rlp);
            }
        }
        final EditText etCustom = theme.editText(ctx, "Or custom target (e.g. a, @id/key_a, 1,2)", "", true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = theme.dp(8);
        box.addView(etCustom, clp);

        dlgRef[0] = theme.dialog(ctx, "Pick Target Key")
            .setView(theme.wrapScroll(ctx, box))
            .setPositiveButton("Use Custom", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String cv = etCustom.getText() != null ? etCustom.getText().toString().trim() : "";
                    if (!cv.isEmpty() && cb != null) {
                        DynTarget probe = new DynTarget();
                        assignTargetToken(probe, cv);
                        cb.onSelected(probe.row, probe.col, probe.targetRef);
                    }
                }
            })
            .setNegativeButton("Cancel", null)
            .create();
        dlgRef[0].show();
    }

    // --- 4.1 Class / Pattern Dynamic Rules Builders ---

    public static JSONArray getPatterns(LayoutSpec spec) {
        if (spec == null || spec.dynamicRules == null) return new JSONArray();
        JSONArray arr = spec.dynamicRules.optJSONArray("patterns");
        return arr != null ? arr : new JSONArray();
    }

    public static List<String> parsePatternItems(String raw) {
        if (raw == null) return new ArrayList<>();
        String t = raw.trim();
        if (t.startsWith("[") && t.endsWith("]") && t.length() >= 2) {
            t = t.substring(1, t.length() - 1).trim();
        }
        return parseTriggerGroupText(t);
    }

    public static String describePattern(JSONObject p) {
        if (p == null) return "(invalid pattern)";
        String type = p.optString("type", "").trim().toLowerCase(Locale.ROOT);
        String mode = readRuleMode(p);
        String modePfx = mode.isEmpty() ? "" : ("@" + mode + " • ");
        if ("append".equals(type)) {
            List<String> trigs = jsonArrToList(p.optJSONArray("triggers"));
            String append = p.optString("append", "");
            String target = p.optString("target", "").trim();
            boolean mc = p.optBoolean("match_case", p.optBoolean("auto_case", false));
            StringBuilder sb = new StringBuilder();
            sb.append(modePfx).append(formatSuffixPreview(trigs, 4)).append(" + ").append(append);
            if (!target.isEmpty()) sb.append(" (on '").append(target).append("')");
            if (mc) sb.append(" [Aa]");
            return sb.toString();
        }
        if ("charmap".equals(type)) {
            List<String> ins = jsonArrToList(p.optJSONArray("inputs"));
            List<String> outs = jsonArrToList(p.optJSONArray("outputs"));
            List<String> sfx = jsonArrToList(p.optJSONArray("suffixes"));
            boolean ac = p.optBoolean("auto_case", false);
            boolean rp = p.optBoolean("replace_prefix", false);
            StringBuilder sb = new StringBuilder();
            sb.append(modePfx);
            if (!sfx.isEmpty()) sb.append("after ").append(formatSuffixPreview(sfx, 3)).append(" ");
            sb.append(formatSuffixPreview(ins, 4)).append(" \u2192 ").append(formatSuffixPreview(outs, 4));
            if (rp) sb.append(" [replace]");
            if (ac) sb.append(" [Aa]");
            return sb.toString();
        }
        return modePfx + nonEmpty(type, "pattern");
    }

    public static void deletePattern(LayoutSpec spec, int idx) {
        if (spec == null || spec.dynamicRules == null) return;
        JSONArray arr = spec.dynamicRules.optJSONArray("patterns");
        if (arr == null || idx < 0 || idx >= arr.length()) return;
        try {
            JSONArray next = removeJsonArrayCopy(arr, idx);
            if (next.length() == 0) spec.dynamicRules.remove("patterns");
            else spec.dynamicRules.put("patterns", next);
        } catch (Throwable ignored) {}
    }

    public static void duplicatePattern(LayoutSpec spec, int idx) {
        if (spec == null || spec.dynamicRules == null) return;
        JSONArray arr = spec.dynamicRules.optJSONArray("patterns");
        if (arr == null || idx < 0 || idx >= arr.length()) return;
        try {
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                next.put(arr.opt(i));
                if (i == idx) {
                    JSONObject cur = arr.optJSONObject(i);
                    next.put(cur != null ? new JSONObject(cur.toString()) : new JSONObject());
                }
            }
            spec.dynamicRules.put("patterns", next);
        } catch (Throwable ignored) {}
    }

    public static List<JSONObject> expandPatternToRuleObjects(LayoutSpec spec, JSONObject p) {
        List<JSONObject> out = new ArrayList<>();
        if (p == null) return out;
        String type = p.optString("type", "").trim().toLowerCase(Locale.ROOT);
        String mode = readRuleMode(p);
        try {
            if ("append".equals(type)) {
                List<String> trigs = jsonArrToList(p.optJSONArray("triggers"));
                String append = p.optString("append", "");
                String targetSpec = p.optString("target", "").trim();
                boolean mc = p.optBoolean("match_case", p.optBoolean("auto_case", false));
                if (trigs.isEmpty() || append.isEmpty()) return out;
                for (String trig : trigs) {
                    if (trig == null || trig.isEmpty()) continue;
                    DynTarget dt = new DynTarget();
                    if (targetSpec.isEmpty()) {
                        int[] rc = findBoardKeyCoord(spec, trig);
                        if (rc != null) {
                            dt.row = rc[0];
                            dt.col = rc[1];
                        } else {
                            dt.targetRef = trig;
                        }
                    } else {
                        assignTargetToken(dt, targetSpec);
                        if (!dt.hasCoord()) {
                            int[] rc = findBoardKeyCoord(spec, dt.targetRef);
                            if (rc != null) {
                                dt.row = rc[0];
                                dt.col = rc[1];
                                dt.targetRef = "";
                            }
                        }
                    }
                    dt.press = append;
                    dt.label = targetSpec.isEmpty() ? (trig + append) : append;
                    if (mc) {
                        String upApp = StudioTextUtils.smartUpper(append);
                        dt.shiftPress = upApp;
                        dt.shiftLabel = targetSpec.isEmpty() ? (StudioTextUtils.smartUpper(trig) + upApp) : upApp;
                    }
                    JSONObject ro = new JSONObject();
                    if (!mode.isEmpty()) writeRuleMode(ro, mode);
                    ro.put("suffix", trig);
                    if (mc) ro.put("auto_case", true);
                    writeRuleTargets(ro, Collections.singletonList(dt));
                    out.add(ro);
                }
            } else if ("charmap".equals(type)) {
                List<String> ins = jsonArrToList(p.optJSONArray("inputs"));
                List<String> outs = jsonArrToList(p.optJSONArray("outputs"));
                List<String> suffixes = jsonArrToList(p.optJSONArray("suffixes"));
                boolean rp = p.optBoolean("replace_prefix", false);
                boolean ac = p.optBoolean("auto_case", false);
                int n = Math.min(ins.size(), outs.size());
                if (n <= 0) return out;
                List<DynTarget> targets = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    String inTok = ins.get(i);
                    String outTok = outs.get(i);
                    if (inTok == null || inTok.isEmpty()) continue;
                    DynTarget dt = new DynTarget();
                    int[] rc = findBoardKeyCoord(spec, inTok);
                    if (rc != null) {
                        dt.row = rc[0];
                        dt.col = rc[1];
                    } else {
                        assignTargetToken(dt, inTok);
                    }
                    dt.press = outTok;
                    dt.label = outTok;
                    dt.replacePrefix = rp;
                    if (ac) {
                        String upOut = StudioTextUtils.smartUpper(outTok);
                        dt.shiftPress = upOut;
                        dt.shiftLabel = upOut;
                    }
                    targets.add(dt);
                }
                if (targets.isEmpty()) return out;
                if (suffixes.isEmpty()) {
                    JSONObject ro = new JSONObject();
                    if (!mode.isEmpty()) writeRuleMode(ro, mode);
                    if (ac) ro.put("auto_case", true);
                    writeRuleTargets(ro, targets);
                    out.add(ro);
                } else {
                    for (String sfx : suffixes) {
                        if (sfx == null || sfx.isEmpty()) continue;
                        JSONObject ro = new JSONObject();
                        if (!mode.isEmpty()) writeRuleMode(ro, mode);
                        ro.put("suffix", sfx);
                        if (ac) ro.put("auto_case", true);
                        writeRuleTargets(ro, targets);
                        out.add(ro);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static void compilePatternToFlatRules(LayoutSpec spec, int idx) {
        if (spec == null || spec.dynamicRules == null) return;
        JSONArray patterns = spec.dynamicRules.optJSONArray("patterns");
        if (patterns == null || idx < 0 || idx >= patterns.length()) return;
        JSONObject p = patterns.optJSONObject(idx);
        if (p == null) return;
        try {
            List<JSONObject> flat = expandPatternToRuleObjects(spec, p);
            if (!flat.isEmpty()) {
                JSONArray rules = spec.dynamicRules.optJSONArray("rules");
                if (rules == null) {
                    rules = new JSONArray();
                    spec.dynamicRules.put("rules", rules);
                }
                for (JSONObject ro : flat) {
                    rules.put(ro);
                }
            }
            deletePattern(spec, idx);
        } catch (Throwable ignored) {}
    }

    public static void openPatternRuleBuilderDialog(
        final Context ctx, final StudioUiTheme theme, final LayoutSpec spec,
        final String initialType, final int editIdx, final OnApplied onApplied
    ) {
        if (spec == null) return;
        JSONArray existingArr = getPatterns(spec);
        final JSONObject existing = (editIdx >= 0 && editIdx < existingArr.length())
            ? existingArr.optJSONObject(editIdx) : null;
        String startType = existing != null
            ? existing.optString("type", "append").toLowerCase(Locale.ROOT)
            : (initialType != null && !initialType.isEmpty() ? initialType.toLowerCase(Locale.ROOT) : "append");
        if (!"append".equals(startType) && !"charmap".equals(startType)) startType = "append";
        final String[] curType = new String[] {startType};

        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));

        final LinearLayout typeTrack = theme.segmentedTrack(ctx);
        box.addView(typeTrack);

        final LinearLayout formHost = new LinearLayout(ctx);
        formHost.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams fhlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fhlp.topMargin = theme.dp(6);
        box.addView(formHost, fhlp);

        // Shared field state across tab switch
        final String[] appendTriggers = {existing != null ? TextUtils.join(", ", jsonArrToList(existing.optJSONArray("triggers"))) : ""};
        final String[] appendStr = {existing != null ? existing.optString("append", "") : ""};
        final String[] appendTarget = {existing != null ? existing.optString("target", "") : ""};
        final String[] appendMode = {existing != null ? readRuleMode(existing) : ""};
        final boolean[] appendMatchCase = {existing != null && existing.optBoolean("match_case", existing.optBoolean("auto_case", false))};

        final String[] mapInputs = {existing != null ? TextUtils.join(", ", jsonArrToList(existing.optJSONArray("inputs"))) : ""};
        final String[] mapOutputs = {existing != null ? TextUtils.join(", ", jsonArrToList(existing.optJSONArray("outputs"))) : ""};
        final String[] mapMode = {existing != null ? readRuleMode(existing) : ""};
        final String[] mapSuffixes = {existing != null ? TextUtils.join(", ", jsonArrToList(existing.optJSONArray("suffixes"))) : ""};
        final boolean[] mapReplacePrefix = {existing != null && existing.optBoolean("replace_prefix", false)};
        final boolean[] mapAutoCase = {existing != null && existing.optBoolean("auto_case", false)};

        final TextView previewTv = theme.label(ctx, "", 11.5f, false, theme.textSecondary);
        previewTv.setBackground(theme.roundRect(theme.bgSurfaceAlt, 8f, theme.border, 0.7f));
        previewTv.setPadding(theme.dp(9), theme.dp(7), theme.dp(9), theme.dp(7));
        LinearLayout.LayoutParams pvlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pvlp.topMargin = theme.dp(8);

        final Runnable updatePreview = new Runnable() {
            @Override public void run() {
                if ("append".equals(curType[0])) {
                    List<String> trigs = parsePatternItems(appendTriggers[0]);
                    String ap = appendStr[0] != null ? appendStr[0] : "";
                    if (trigs.isEmpty() || ap.isEmpty()) {
                        previewTv.setTextColor(theme.textSecondary);
                        previewTv.setText("Enter trigger characters and an appended string to preview.");
                        return;
                    }
                    StringBuilder sb = new StringBuilder();
                    sb.append("Expands to ").append(trigs.size()).append(" rule(s)");
                    if (appendMatchCase[0]) sb.append(" (with Aa uppercase variants)");
                    sb.append(": ");
                    int shown = Math.min(4, trigs.size());
                    for (int i = 0; i < shown; i++) {
                        if (i > 0) sb.append(", ");
                        String tgt = appendTarget[0].trim().isEmpty() ? trigs.get(i) : appendTarget[0].trim();
                        sb.append(trigs.get(i)).append("[").append(tgt).append("]\u2192").append(ap);
                    }
                    if (trigs.size() > shown) sb.append(" ...");
                    previewTv.setTextColor(theme.okText);
                    previewTv.setText(sb.toString());
                } else {
                    List<String> ins = parsePatternItems(mapInputs[0]);
                    List<String> outs = parsePatternItems(mapOutputs[0]);
                    if (ins.isEmpty() && outs.isEmpty()) {
                        previewTv.setTextColor(theme.textSecondary);
                        previewTv.setText("Enter parallel input and output character lists to preview.");
                        return;
                    }
                    if (ins.size() != outs.size()) {
                        previewTv.setTextColor(theme.errorText);
                        previewTv.setText("Length mismatch: " + ins.size() + " input(s) vs " + outs.size() + " output(s). Lists must match.");
                        return;
                    }
                    StringBuilder sb = new StringBuilder();
                    sb.append(ins.size()).append(" mapping(s)");
                    List<String> sfx = parsePatternItems(mapSuffixes[0]);
                    if (!sfx.isEmpty()) sb.append(" \u00d7 ").append(sfx.size()).append(" suffix(es)");
                    if (mapAutoCase[0]) sb.append(" [Aa]");
                    sb.append(": ");
                    int shown = Math.min(5, ins.size());
                    for (int i = 0; i < shown; i++) {
                        if (i > 0) sb.append(", ");
                        sb.append(ins.get(i)).append("\u2192").append(outs.get(i));
                    }
                    if (ins.size() > shown) sb.append(" ...");
                    previewTv.setTextColor(theme.okText);
                    previewTv.setText(sb.toString());
                }
            }
        };

        final List<String> modes = collectModeNames(spec);
        final Runnable[] renderForm = new Runnable[1];
        renderForm[0] = new Runnable() {
            @Override public void run() {
                typeTrack.removeAllViews();
                String[][] types = {{"append", "Append / Combining"}, {"charmap", "Character Map"}};
                for (int i = 0; i < types.length; i++) {
                    final String tp = types[i][0];
                    TextView tab = theme.segmentedTab(ctx, null, types[i][1], curType[0].equals(tp), new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            curType[0] = tp;
                            renderForm[0].run();
                        }
                    });
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (i == 0) tlp.rightMargin = theme.dp(2);
                    typeTrack.addView(tab, tlp);
                }

                formHost.removeAllViews();
                if ("append".equals(curType[0])) {
                    final EditText etTrigs = addEdit(formHost, theme, "Trigger Class (e.g. p, t, k, q or [p, t, k, q])", appendTriggers[0]);
                    etTrigs.addTextChangedListener(new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void afterTextChanged(Editable s) {
                            appendTriggers[0] = s != null ? s.toString() : "";
                            updatePreview.run();
                        }
                    });

                    final EditText etApp = addEdit(formHost, theme, "Appended String / Mark (e.g. \u02b0 or \u0301)", appendStr[0]);
                    etApp.addTextChangedListener(new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void afterTextChanged(Editable s) {
                            appendStr[0] = s != null ? s.toString() : "";
                            updatePreview.run();
                        }
                    });

                    LinearLayout tgtRow = new LinearLayout(ctx);
                    tgtRow.setOrientation(LinearLayout.HORIZONTAL);
                    tgtRow.setGravity(Gravity.BOTTOM);
                    LinearLayout tgtCol = new LinearLayout(ctx);
                    tgtCol.setOrientation(LinearLayout.VERTICAL);
                    final EditText etTgt = addEdit(tgtCol, theme, "Target Key (blank = self-key, or h / id / row,col)", appendTarget[0]);
                    etTgt.addTextChangedListener(new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void afterTextChanged(Editable s) {
                            appendTarget[0] = s != null ? s.toString() : "";
                            updatePreview.run();
                        }
                    });
                    LinearLayout.LayoutParams tcw = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    tcw.rightMargin = theme.dp(6);
                    tgtRow.addView(tgtCol, tcw);
                    tgtRow.addView(theme.actionChip(ctx, "search", "Pick Key", false, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            showPickBoardTargetDialog(ctx, theme, spec, new OnTargetSelected() {
                                @Override public void onSelected(int r, int c, String ref) {
                                    etTgt.setText(r >= 0 && c >= 0 ? (r + "," + c) : nonEmpty(ref, ""));
                                }
                            });
                        }
                    }));
                    formHost.addView(tgtRow);

                    final EditText etMode = addEdit(formHost, theme, "When Mode (optional)", appendMode[0]);
                    etMode.addTextChangedListener(new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void afterTextChanged(Editable s) {
                            appendMode[0] = s != null ? s.toString() : "";
                            updatePreview.run();
                        }
                    });
                    addQuickModeStrip(ctx, theme, formHost, modes, etMode);

                    final CheckBox cbMc = new CheckBox(ctx);
                    cbMc.setText("Match Case (include uppercase Shift variants)");
                    cbMc.setTextColor(theme.textPrimary);
                    cbMc.setChecked(appendMatchCase[0]);
                    cbMc.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                        @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean chk) {
                            appendMatchCase[0] = chk;
                            updatePreview.run();
                        }
                    });
                    formHost.addView(cbMc);
                } else {
                    final EditText etIns = addEdit(formHost, theme, "Input Characters (e.g. a, e, i, o, u)", mapInputs[0]);
                    etIns.addTextChangedListener(new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void afterTextChanged(Editable s) {
                            mapInputs[0] = s != null ? s.toString() : "";
                            updatePreview.run();
                        }
                    });

                    final EditText etOuts = addEdit(formHost, theme, "Output Characters (e.g. \u0101, \u0113, \u012b, \u014d, \u016b)", mapOutputs[0]);
                    etOuts.addTextChangedListener(new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void afterTextChanged(Editable s) {
                            mapOutputs[0] = s != null ? s.toString() : "";
                            updatePreview.run();
                        }
                    });

                    final EditText etMode = addEdit(formHost, theme, "When Mode (optional)", mapMode[0]);
                    etMode.addTextChangedListener(new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void afterTextChanged(Editable s) {
                            mapMode[0] = s != null ? s.toString() : "";
                            updatePreview.run();
                        }
                    });
                    addQuickModeStrip(ctx, theme, formHost, modes, etMode);

                    final EditText etSfx = addEdit(formHost, theme, "Preceding Suffix(es) (optional, comma-separated)", mapSuffixes[0]);
                    etSfx.addTextChangedListener(new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void afterTextChanged(Editable s) {
                            mapSuffixes[0] = s != null ? s.toString() : "";
                            updatePreview.run();
                        }
                    });

                    final CheckBox cbRp = new CheckBox(ctx);
                    cbRp.setText("Replace Prefix (replace_prefix)");
                    cbRp.setTextColor(theme.textPrimary);
                    cbRp.setChecked(mapReplacePrefix[0]);
                    cbRp.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                        @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean chk) {
                            mapReplacePrefix[0] = chk;
                            updatePreview.run();
                        }
                    });
                    formHost.addView(cbRp);

                    final CheckBox cbAc = new CheckBox(ctx);
                    cbAc.setText("Auto-Case (generate uppercase Shift outputs)");
                    cbAc.setTextColor(theme.textPrimary);
                    cbAc.setChecked(mapAutoCase[0]);
                    cbAc.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                        @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean chk) {
                            mapAutoCase[0] = chk;
                            updatePreview.run();
                        }
                    });
                    formHost.addView(cbAc);
                }
                updatePreview.run();
            }
        };

        renderForm[0].run();
        box.addView(previewTv, pvlp);

        StudioUiTheme.SheetBuilder b = theme.dialog(ctx, editIdx >= 0 ? "Edit Pattern Rule" : "New Pattern Rule")
            .setView(theme.wrapScroll(ctx, box))
            .setPositiveButton("Save Pattern", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    try {
                        JSONObject p = new JSONObject();
                        if ("append".equals(curType[0])) {
                            List<String> trigs = parsePatternItems(appendTriggers[0]);
                            String ap = appendStr[0] != null ? appendStr[0] : "";
                            if (trigs.isEmpty() || ap.isEmpty()) {
                                theme.dialog(ctx, "Incomplete Pattern")
                                    .setMessage("Please enter at least one trigger character and an appended string.")
                                    .setPositiveButton("OK", null).show();
                                return;
                            }
                            p.put("type", "append");
                            p.put("triggers", new JSONArray(trigs));
                            p.put("append", ap);
                            String tgt = appendTarget[0].trim();
                            if (!tgt.isEmpty()) p.put("target", tgt);
                            String m = appendMode[0].trim();
                            if (!m.isEmpty()) p.put("when_mode", m);
                            if (appendMatchCase[0]) p.put("match_case", true);
                        } else {
                            List<String> ins = parsePatternItems(mapInputs[0]);
                            List<String> outs = parsePatternItems(mapOutputs[0]);
                            if (ins.isEmpty() || outs.isEmpty() || ins.size() != outs.size()) {
                                theme.dialog(ctx, "Invalid Character Map")
                                    .setMessage("Input and output lists must be non-empty and have matching lengths ("
                                        + ins.size() + " vs " + outs.size() + ").")
                                    .setPositiveButton("OK", null).show();
                                return;
                            }
                            p.put("type", "charmap");
                            p.put("inputs", new JSONArray(ins));
                            p.put("outputs", new JSONArray(outs));
                            String m = mapMode[0].trim();
                            if (!m.isEmpty()) p.put("when_mode", m);
                            List<String> sfx = parsePatternItems(mapSuffixes[0]);
                            if (!sfx.isEmpty()) p.put("suffixes", new JSONArray(sfx));
                            if (mapReplacePrefix[0]) p.put("replace_prefix", true);
                            if (mapAutoCase[0]) p.put("auto_case", true);
                        }
                        JSONObject dr = ensureDynRulesObj(spec);
                        JSONArray arr = dr.optJSONArray("patterns");
                        if (arr == null) {
                            arr = new JSONArray();
                            dr.put("patterns", arr);
                        }
                        if (editIdx >= 0 && editIdx < arr.length()) arr.put(editIdx, p);
                        else arr.put(p);
                        if (onApplied != null) onApplied.onApplied("Save pattern rule");
                    } catch (Throwable t) {
                        theme.dialog(ctx, "Error").setMessage(t.getMessage()).setPositiveButton("OK", null).show();
                    }
                }
            })
            .setNegativeButton("Cancel", null);
        if (editIdx >= 0) {
            b.setNeutralButton("Delete", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    deletePattern(spec, editIdx);
                    if (onApplied != null) onApplied.onApplied("Delete pattern rule");
                }
            });
        }
        b.show();
    }

    private static void addQuickModeStrip(
        Context ctx, StudioUiTheme theme, LinearLayout host, List<String> modes, final EditText etMode
    ) {
        if (modes == null || modes.isEmpty()) return;
        HorizontalScrollView hs = new HorizontalScrollView(ctx);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(ctx);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setPadding(0, theme.dp(3), 0, theme.dp(2));
        for (final String m : modes) {
            TextView pill = theme.pillButton(ctx, m, false);
            pill.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { etMode.setText(m); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = theme.dp(4);
            strip.addView(pill, lp);
        }
        hs.addView(strip);
        host.addView(hs);
    }

    private static EditText addEdit(LinearLayout parent, StudioUiTheme theme, String title, String val) {
        TextView tv = theme.label(parent.getContext(), title, 11.5f, true, theme.textSecondary);
        tv.setPadding(0, theme.dp(5), 0, theme.dp(2));
        parent.addView(tv);
        EditText et = theme.editText(parent.getContext(), "", val, true);
        parent.addView(et);
        return et;
    }

    private static List<String> jsonArrToList(JSONArray arr) {
        List<String> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) out.add(arr.optString(i, ""));
        return out;
    }

    private static List<String> splitList(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        String[] parts = raw.contains(",") ? raw.split(",") : raw.trim().split("\\s+");
        for (String p : parts) {
            String t = p.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private static String nonEmpty(String s, String def) {
        return (s != null && !s.isEmpty()) ? s : def;
    }

    private static String firstNonEmpty(String... vals) {
        if (vals != null) {
            for (String v : vals) {
                if (v != null && !v.isEmpty()) return v;
            }
        }
        return "";
    }
}
