package com.custom.gboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public final class StudioLayoutModel {

    public static final class SpecialConfig {
        public final String name;
        public final String label;
        public final String icon;
        public final String keycode;
        public final String data;
        public final boolean actionOnDown;
        public final boolean disableLiftToTap;
        public final boolean repeatable;
        public final double defaultWeight;
        public final String[][] extraActions; // {type, keycode, data, actionOnDown(true/false)}
        public final String defaultLongPress;
        public final String defaultSlideUp;
        public final String defaultSlideLeft;

        public SpecialConfig(
            String name, String label, String icon, String keycode, String data,
            boolean actionOnDown, boolean disableLiftToTap, boolean repeatable,
            double defaultWeight, String[][] extraActions,
            String defaultLongPress, String defaultSlideUp, String defaultSlideLeft
        ) {
            this.name = name;
            this.label = label;
            this.icon = icon;
            this.keycode = keycode;
            this.data = data;
            this.actionOnDown = actionOnDown;
            this.disableLiftToTap = disableLiftToTap;
            this.repeatable = repeatable;
            this.defaultWeight = defaultWeight;
            this.extraActions = extraActions;
            this.defaultLongPress = defaultLongPress;
            this.defaultSlideUp = defaultSlideUp;
            this.defaultSlideLeft = defaultSlideLeft;
        }
    }

    public static final String[] VALID_GESTURE_PROPS = new String[] {
        "long_press", "slide_up", "slide_down", "slide_left", "slide_right",
        "double_tap", "down", "up"
    };

    public static String gesturePropToActionType(String prop) {
        if (prop == null) return "PRESS";
        switch (prop) {
            case "long_press": return "LONG_PRESS";
            case "slide_up": return "SLIDE_UP";
            case "slide_down": return "SLIDE_DOWN";
            case "slide_left": return "SLIDE_LEFT";
            case "slide_right": return "SLIDE_RIGHT";
            case "double_tap": return "DOUBLE_TAP";
            case "down": return "DOWN";
            case "up": return "UP";
            default: return prop.toUpperCase();
        }
    }

    public static final Map<String, String> STANDARD_KEYCODES;
    public static final Map<String, String[]> GESTURE_ALIASES;
    public static final Map<String, SpecialConfig> SPECIAL_CONFIGS;

    static {
        LinkedHashMap<String, String> kc = new LinkedHashMap<>();
        for (char c = 'A'; c <= 'Z'; c++) kc.put(String.valueOf(c), "KEYCODE_" + c);
        for (char c = '0'; c <= '9'; c++) kc.put(String.valueOf(c), "KEYCODE_" + c);
        kc.put(",", "COMMA");
        kc.put(".", "PERIOD");
        kc.put("/", "SLASH");
        kc.put(";", "SEMICOLON");
        kc.put("'", "APOSTROPHE");
        kc.put("-", "MINUS");
        kc.put("=", "EQUALS");
        kc.put("[", "LEFT_BRACKET");
        kc.put("]", "RIGHT_BRACKET");
        kc.put("\\", "BACKSLASH");
        kc.put("`", "GRAVE");
        kc.put("+", "PLUS");
        kc.put("@", "AT");
        kc.put("#", "POUND");
        kc.put("*", "STAR");
        kc.put("SPACE", "SPACE");
        kc.put("ENTER", "ENTER");
        kc.put("DELETE", "DEL");
        kc.put("SHIFT", "SHIFT_LEFT");
        kc.put("TAB", "TAB");
        kc.put("ESCAPE", "ESCAPE");
        kc.put("ARROW_LEFT", "DPAD_LEFT");
        kc.put("ARROW_RIGHT", "DPAD_RIGHT");
        kc.put("ARROW_UP", "DPAD_UP");
        kc.put("ARROW_DOWN", "DPAD_DOWN");
        kc.put("PAGE_UP", "PAGE_UP");
        kc.put("PAGE_DOWN", "PAGE_DOWN");
        kc.put("MOVE_HOME", "MOVE_HOME");
        kc.put("MOVE_END", "MOVE_END");
        kc.put("SWITCH_SYMBOLS", "SWITCH_TO_NON_PRIME_KEYBOARD");
        kc.put("SWITCH_ALPHA", "SWITCH_KEYBOARD");
        kc.put("SWITCH_DIGITS", "SWITCH_KEYBOARD");
        kc.put("SWITCH_MORE_SYMBOLS", "SWITCH_KEYBOARD");
        kc.put("EMOJI", "SWITCH_KEYBOARD");
        kc.put("VOICE", "LAUNCH_VOICE_IME");
        kc.put("CLIPBOARD", "SWITCH_KEYBOARD");
        kc.put("SETTINGS", "LAUNCH_PREFERENCE_ACTIVITY");
        kc.put("ONE_HANDED", "SWITCH_TO_ONE_HANDED_MODE");
        kc.put("FLOAT_KEYBOARD", "SWITCH_KEYBOARD");
        kc.put("GLOBE_SWITCH", "SWITCH_TO_NEXT_LANGUAGE");
        kc.put("CAPS_LOCK", "CAPS_LOCK");
        kc.put("DELETE_WORD", "DELETE_WORD");
        kc.put("UNDO", "UNDO");
        kc.put("REDO", "REDO");
        kc.put("DPAD_CENTER", "DPAD_CENTER");
        kc.put("DPAD_UP", "DPAD_UP");
        kc.put("DPAD_DOWN", "DPAD_DOWN");
        kc.put("DPAD_LEFT", "DPAD_LEFT");
        kc.put("DPAD_RIGHT", "DPAD_RIGHT");
        kc.put("OPEN_EXTENSION", "OPEN_EXTENSION");
        kc.put("SWITCH_TO_NEXT_LANGUAGE", "SWITCH_TO_NEXT_LANGUAGE");
        STANDARD_KEYCODES = Collections.unmodifiableMap(kc);

        // {resolvedKeyCode, defaultDataOrNull, actionOnDownStr}
        LinkedHashMap<String, String[]> ga = new LinkedHashMap<>();
        ga.put("CAPS_LOCK", new String[] {"CAPS_LOCK", null, "true"});
        ga.put("LOCK_SHIFT", new String[] {"LOCK_SHIFT", null, "true"});
        ga.put("UNLOCK_SHIFT", new String[] {"UNLOCK_SHIFT", null, "true"});
        ga.put("DELETE_WORD", new String[] {"DELETE_WORD", null, "false"});
        ga.put("CLEAR_ALL", new String[] {"CLEAR_ALL", null, "false"});
        ga.put("UNDO", new String[] {"UNDO", null, "false"});
        ga.put("REDO", new String[] {"REDO", null, "false"});
        ga.put("DPAD_CENTER", new String[] {"DPAD_CENTER", null, "false"});
        ga.put("DPAD_UP", new String[] {"DPAD_UP", null, "false"});
        ga.put("DPAD_DOWN", new String[] {"DPAD_DOWN", null, "false"});
        ga.put("DPAD_LEFT", new String[] {"DPAD_LEFT", null, "false"});
        ga.put("DPAD_RIGHT", new String[] {"DPAD_RIGHT", null, "false"});
        ga.put("OPEN_EXTENSION", new String[] {"OPEN_EXTENSION", null, "false"});
        ga.put("SWITCH_TO_NEXT_LANGUAGE", new String[] {"SWITCH_TO_NEXT_LANGUAGE", null, "false"});
        ga.put("SWITCH_INPUT_METHOD", new String[] {"SHOW_SYSTEM_IME_PICKER", "globe", "true"});
        ga.put("SHOW_SYSTEM_IME_PICKER", new String[] {"SHOW_SYSTEM_IME_PICKER", "globe", "true"});
        ga.put("LAUNCH_VOICE_IME", new String[] {"LAUNCH_VOICE_IME", null, "false"});
        ga.put("LAUNCH_PREFERENCE_ACTIVITY", new String[] {"LAUNCH_PREFERENCE_ACTIVITY", "", "false"});
        GESTURE_ALIASES = Collections.unmodifiableMap(ga);

        LinkedHashMap<String, SpecialConfig> sp = new LinkedHashMap<>();
        sp.put("SHIFT", new SpecialConfig("SHIFT", "", "@drawable/gl_ic_shift", "SHIFT_LEFT", null,
            true, false, false, 1.5,
            new String[][] {
                {"DOWN", "SHIFT_DOWN", null, "false"},
                {"UP", "SHIFT_UP", null, "false"},
                {"LONG_PRESS", "CAPS_LOCK", null, "true"},
                {"DOUBLE_TAP", "CAPS_LOCK", null, "true"},
            }, null, "CAPS_LOCK", null));
        sp.put("DELETE", new SpecialConfig("DELETE", "", "@drawable/gl_ic_backspace", "DEL", null,
            false, false, true, 1.5,
            new String[][] {{"UP", "DELETE_FINISH", null, "false"}},
            null, null, "DELETE_WORD"));
        sp.put("SPACE", new SpecialConfig("SPACE", " ", null, "SPACE", " ",
            false, false, false, 4.5, null, "SWITCH_INPUT_METHOD", null, null));
        sp.put("ENTER", new SpecialConfig("ENTER", "", "@drawable/gl_ic_return", "ENTER", null,
            false, true, false, 1.5, null, null, null, null));
        sp.put("SWITCH_SYMBOLS", new SpecialConfig("SWITCH_SYMBOLS", "?123", null, "SWITCH_TO_NON_PRIME_KEYBOARD", "symbol",
            true, true, false, 1.25, null, null, null, null));
        sp.put("SWITCH_ALPHA", new SpecialConfig("SWITCH_ALPHA", "ABC", null, "SWITCH_KEYBOARD", "prime",
            true, true, false, 1.25, null, null, null, null));
        sp.put("SWITCH_DIGITS", new SpecialConfig("SWITCH_DIGITS", "1234", null, "SWITCH_KEYBOARD", "digit",
            true, true, false, 1.25, null, null, null, null));
        sp.put("SWITCH_MORE_SYMBOLS", new SpecialConfig("SWITCH_MORE_SYMBOLS", "=\\<", null, "SWITCH_KEYBOARD", "symbol",
            true, true, false, 1.25, null, null, null, null));
        sp.put("EMOJI", new SpecialConfig("EMOJI", "", "@drawable/gl_ic_emoji", "SWITCH_KEYBOARD", "smiley",
            false, false, false, 1.0, null, null, null, null));
        sp.put("VOICE", new SpecialConfig("VOICE", "", "@drawable/gl_ic_mic", "LAUNCH_VOICE_IME", null,
            false, false, false, 1.0, null, null, null, null));
        sp.put("CLIPBOARD", new SpecialConfig("CLIPBOARD", "", "@drawable/gl_ic_clipboard", "SWITCH_KEYBOARD", "clipboard",
            false, false, false, 1.0, null, null, null, null));
        sp.put("SETTINGS", new SpecialConfig("SETTINGS", "", "@drawable/gl_ic_settings", "LAUNCH_PREFERENCE_ACTIVITY", "",
            false, false, false, 1.0, null, null, null, null));
        sp.put("ONE_HANDED", new SpecialConfig("ONE_HANDED", "", "@drawable/gl_ic_one_handed", "SWITCH_TO_ONE_HANDED_MODE", "2",
            false, false, false, 1.0, null, null, null, null));
        sp.put("FLOAT_KEYBOARD", new SpecialConfig("FLOAT_KEYBOARD", "", "@drawable/gl_ic_float_keyboard", "SWITCH_KEYBOARD", "floating_keyboard",
            false, false, false, 1.0, null, null, null, null));
        sp.put("GLOBE_SWITCH", new SpecialConfig("GLOBE_SWITCH", "", "@drawable/gl_ic_globe", "SWITCH_TO_NEXT_LANGUAGE", "globe",
            false, true, false, 1.0, null, "SHOW_SYSTEM_IME_PICKER", null, null));
        sp.put("TAB", new SpecialConfig("TAB", "Tab", null, "TAB", null,
            false, false, false, 1.25, null, null, null, null));
        sp.put("ESCAPE", new SpecialConfig("ESCAPE", "Esc", null, "ESCAPE", null,
            false, false, false, 1.25, null, null, null, null));
        sp.put("ARROW_LEFT", new SpecialConfig("ARROW_LEFT", "←", null, "DPAD_LEFT", null,
            false, false, false, 1.0, null, null, null, null));
        sp.put("ARROW_RIGHT", new SpecialConfig("ARROW_RIGHT", "→", null, "DPAD_RIGHT", null,
            false, false, false, 1.0, null, null, null, null));
        sp.put("ARROW_UP", new SpecialConfig("ARROW_UP", "↑", null, "DPAD_UP", null,
            false, false, false, 1.0, null, null, null, null));
        sp.put("ARROW_DOWN", new SpecialConfig("ARROW_DOWN", "↓", null, "DPAD_DOWN", null,
            false, false, false, 1.0, null, null, null, null));
        sp.put("SWITCH_SUB_CATEGORY", new SpecialConfig("SWITCH_SUB_CATEGORY", "1/2", null, "SWITCH_SUB_CATEGORY", "SUB_CATEGORY_2",
            true, true, false, 1.0, null, null, null, null));
        sp.put("CAPS_LOCK", new SpecialConfig("CAPS_LOCK", "Caps", "@drawable/gl_ic_shift", "CAPS_LOCK", null,
            true, false, false, 1.25, null, null, null, null));
        sp.put("HIDE_KEYBOARD", new SpecialConfig("HIDE_KEYBOARD", "Hide", null, "HIDE_KEYBOARD", null,
            false, true, false, 1.0, null, null, null, null));
        sp.put("UNDO", new SpecialConfig("UNDO", "Undo", null, "UNDO", null,
            false, false, false, 1.0, null, null, null, null));
        sp.put("REDO", new SpecialConfig("REDO", "Redo", null, "REDO", null,
            false, false, false, 1.0, null, null, null, null));
        SPECIAL_CONFIGS = Collections.unmodifiableMap(sp);
    }

    public static String defaultIconForSpecial(String specialName, StudioThemeTokens tokens) {
        if (specialName == null || specialName.isEmpty()) return "";
        if (tokens != null) {
            String nref = tokens.getSpecialIconRef(specialName);
            if (nref != null && !nref.isEmpty()) return nref;
        }
        SpecialConfig cfg = SPECIAL_CONFIGS.get(specialName);
        return (cfg != null && cfg.icon != null) ? cfg.icon : "";
    }

    public static final class StateLayerSpec {
        public String charVal;
        public String label;
        public String keycode;
        public String intention;
        public List<String> popup;
        public List<String> popupLabels;
        public String popupKeycode;
        public Object popupIntention; // String or List<String>

        public StateLayerSpec copy() {
            StateLayerSpec s = new StateLayerSpec();
            s.charVal = charVal;
            s.label = label;
            s.keycode = keycode;
            s.intention = intention;
            if (popup != null) s.popup = new ArrayList<>(popup);
            if (popupLabels != null) s.popupLabels = new ArrayList<>(popupLabels);
            s.popupKeycode = popupKeycode;
            if (popupIntention instanceof List) {
                s.popupIntention = new ArrayList<>((List<?>) popupIntention);
            } else {
                s.popupIntention = popupIntention;
            }
            return s;
        }
    }

    public static final class GestureMeta {
        public String keycode;
        public String intention;
        public String label;
        public String popupLayout;

        public GestureMeta() {}

        public GestureMeta(String keycode, String intention, String label) {
            this(keycode, intention, label, null);
        }

        public GestureMeta(String keycode, String intention, String label, String popupLayout) {
            this.keycode = keycode;
            this.intention = intention;
            this.label = label;
            this.popupLayout = popupLayout;
        }

        public GestureMeta copy() {
            return new GestureMeta(keycode, intention, label, popupLayout);
        }

        public boolean isEmpty() {
            return (keycode == null || keycode.isEmpty())
                && (intention == null || intention.isEmpty())
                && (label == null || label.isEmpty())
                && (popupLayout == null || popupLayout.isEmpty());
        }
    }

    public static final class MotionHandlerSpec {
        public String className = "";
        public String preferenceKey;
        public boolean reversePreference;

        public MotionHandlerSpec() {}

        public MotionHandlerSpec(String className, String preferenceKey, boolean reversePreference) {
            this.className = className != null ? className : "";
            this.preferenceKey = preferenceKey;
            this.reversePreference = reversePreference;
        }

        public MotionHandlerSpec copy() {
            return new MotionHandlerSpec(className, preferenceKey, reversePreference);
        }
    }

    public static final class KeySpec {
        public String id;
        public String charVal = "";
        public String shiftChar;
        public String shiftLabel;
        public String shiftKeycode;
        public String shiftIntention;
        public String capsChar;
        public String capsLabel;
        public String capsKeycode;
        public String capsIntention;
        public String altChar;
        public String label;
        public String icon;
        public String special;
        public Double weight;
        public boolean spacer;
        public String keycode;
        public String intention;
        public String data;
        public String slideSensitivity;
        public String popupTiming;
        public Boolean multiTouch;
        public boolean flickPopup;
        public String flickCenterLabel;
        public List<String> popup = new ArrayList<>();
        public List<String> popupLabels;
        public List<String> shiftPopup;
        public List<String> shiftPopupLabels;
        public List<String> capsPopup;
        public List<String> capsPopupLabels;
        public Boolean uppercasePopup;
        public String popupKeycode;
        public Object popupIntention; // String or List<String>
        public Map<String, String> gestures = new LinkedHashMap<>();
        public Map<String, GestureMeta> gestureMeta = new LinkedHashMap<>();
        public Map<String, StateLayerSpec> states = new LinkedHashMap<>();
        public String modeToggle;
        public String studioAction; // convenience helper OR encoded in char/trigger
        public Object dynamicSpec; // JSONObject or JSONArray
        public Boolean dynamicHighlight;
        public String dynamicTrigger;
        public Map<String, String> dynamicSamples = new LinkedHashMap<>();
        public Map<String, Object> extraFields = new LinkedHashMap<>(); // key_id, multi_touch, custom tint, etc.

        public double effectiveWeight() {
            if (weight != null) return weight;
            if (special != null && SPECIAL_CONFIGS.containsKey(special)) {
                return SPECIAL_CONFIGS.get(special).defaultWeight;
            }
            return 1.0;
        }

        public String previewLabel(boolean shifted) {
            if (spacer) return "";
            if (modeToggle != null && !modeToggle.isEmpty()) {
                return (label != null && !label.isEmpty()) ? label : modeToggle;
            }
            if (special != null) {
                if (label != null && !label.isEmpty()) return label;
                SpecialConfig sc = SPECIAL_CONFIGS.get(special);
                if (sc != null && !sc.label.isEmpty()) return sc.label;
                return special;
            }
            if (shifted) {
                if (shiftChar != null && !shiftChar.isEmpty()) return shiftChar;
                StateLayerSpec sh = states.get("SHIFT");
                if (sh != null && sh.label != null) return sh.label;
                if (sh != null && sh.charVal != null) return sh.charVal;
                if (charVal != null && !charVal.isEmpty()) return charVal.toUpperCase(java.util.Locale.ROOT);
            }
            if (label != null) return label;
            return charVal != null ? charVal : "";
        }

        public KeySpec copy() {
            KeySpec k = new KeySpec();
            k.id = id;
            k.charVal = charVal;
            k.shiftChar = shiftChar;
            k.shiftLabel = shiftLabel;
            k.shiftKeycode = shiftKeycode;
            k.shiftIntention = shiftIntention;
            k.capsChar = capsChar;
            k.capsLabel = capsLabel;
            k.capsKeycode = capsKeycode;
            k.capsIntention = capsIntention;
            k.altChar = altChar;
            k.label = label;
            k.icon = icon;
            k.special = special;
            k.weight = weight;
            k.spacer = spacer;
            k.keycode = keycode;
            k.intention = intention;
            k.data = data;
            k.slideSensitivity = slideSensitivity;
            k.popupTiming = popupTiming;
            k.multiTouch = multiTouch;
            k.flickPopup = flickPopup;
            k.flickCenterLabel = flickCenterLabel;
            k.popup = new ArrayList<>(popup);
            if (popupLabels != null) k.popupLabels = new ArrayList<>(popupLabels);
            if (shiftPopup != null) k.shiftPopup = new ArrayList<>(shiftPopup);
            if (shiftPopupLabels != null) k.shiftPopupLabels = new ArrayList<>(shiftPopupLabels);
            if (capsPopup != null) k.capsPopup = new ArrayList<>(capsPopup);
            if (capsPopupLabels != null) k.capsPopupLabels = new ArrayList<>(capsPopupLabels);
            k.uppercasePopup = uppercasePopup;
            k.popupKeycode = popupKeycode;
            if (popupIntention instanceof List) {
                k.popupIntention = new ArrayList<>((List<?>) popupIntention);
            } else {
                k.popupIntention = popupIntention;
            }
            k.gestures = new LinkedHashMap<>(gestures);
            for (Map.Entry<String, GestureMeta> ge : gestureMeta.entrySet()) {
                if (ge.getValue() != null) k.gestureMeta.put(ge.getKey(), ge.getValue().copy());
            }
            for (Map.Entry<String, StateLayerSpec> en : states.entrySet()) {
                if (en.getValue() != null) {
                    k.states.put(en.getKey(), en.getValue().copy());
                }
            }
            k.modeToggle = modeToggle;
            k.studioAction = studioAction;
            k.dynamicSpec = deepCopyJsonValue(dynamicSpec);
            k.dynamicHighlight = dynamicHighlight;
            k.dynamicTrigger = dynamicTrigger;
            k.dynamicSamples = new LinkedHashMap<>(dynamicSamples);
            k.extraFields = new LinkedHashMap<>();
            for (Map.Entry<String, Object> ef : extraFields.entrySet()) {
                k.extraFields.put(ef.getKey(), deepCopyJsonValue(ef.getValue()));
            }
            return k;
        }

        private static Object deepCopyJsonValue(Object value) {
            try {
                if (value instanceof JSONObject) {
                    return new JSONObject(value.toString());
                } else if (value instanceof JSONArray) {
                    return new JSONArray(value.toString());
                }
            } catch (Exception ignored) {}
            return value;
        }
    }

    public static final class ConditionSpec {
        public String ifExpr = "";
        public Double scaling;
        public JSONArray rows;

        public ConditionSpec copy() {
            ConditionSpec c = new ConditionSpec();
            c.ifExpr = ifExpr;
            c.scaling = scaling;
            if (rows != null) {
                try { c.rows = new JSONArray(rows.toString()); } catch (Exception ignored) {}
            }
            return c;
        }
    }

    public static final class LayoutSpec {
        public String studioId = "";
        public String name = "custom_layout";
        public String variant = "custom_layout";
        public String sourceVariant;
        public String displayName = "Custom Layout";
        public String language = "en-GB";
        public String keyboardClass = "com.custom.gboard.CustomStudioPrimeKeyboard";
        public String initialStates = "LOCK_KEYBOARD";
        public String sessionStates = "CAPS_LOCK";
        public String persistentStates;
        public String persistentStatesPrefKey;
        public float candidateTextSizeRatio = 1.0f;
        public String recentKeyType;
        public String recentKeyLayout;
        public boolean uppercasePopup = true;
        public boolean gestureTyping = true;
        public boolean suppressAutocorrect = false;
        public boolean suppressSuggestions = false;
        public Boolean overrideMotionHandlers;
        public List<MotionHandlerSpec> motionEventHandlers = new ArrayList<>();
        public String dynamicLayout;
        public String keyeventInterpreter;
        public String pkLanguageTag;
        public String pkLayoutType;
        public Map<String, String> extraValues = new LinkedHashMap<>();
        public String fontFile;
        public String fontName;
        public float fontScale = 1.0f;
        public float fontBaselineOffset = 0.0f;
        public String groupTag;
        public List<List<KeySpec>> rows = new ArrayList<>();
        public Map<String, List<List<KeySpec>>> altPages = new LinkedHashMap<>();
        public List<ConditionSpec> conditions = new ArrayList<>();
        public JSONObject dynamicRules;
        public long updatedAtMs = System.currentTimeMillis();

        public LayoutSpec copy() {
            LayoutSpec c = new LayoutSpec();
            c.studioId = studioId;
            c.name = name;
            c.variant = variant;
            c.sourceVariant = sourceVariant;
            c.displayName = displayName;
            c.language = language;
            c.keyboardClass = keyboardClass;
            c.initialStates = initialStates;
            c.sessionStates = sessionStates;
            c.persistentStates = persistentStates;
            c.persistentStatesPrefKey = persistentStatesPrefKey;
            c.candidateTextSizeRatio = candidateTextSizeRatio;
            c.recentKeyType = recentKeyType;
            c.recentKeyLayout = recentKeyLayout;
            c.uppercasePopup = uppercasePopup;
            c.gestureTyping = gestureTyping;
            c.suppressAutocorrect = suppressAutocorrect;
            c.suppressSuggestions = suppressSuggestions;
            c.overrideMotionHandlers = overrideMotionHandlers;
            for (MotionHandlerSpec mh : motionEventHandlers) {
                if (mh != null) c.motionEventHandlers.add(mh.copy());
            }
            c.dynamicLayout = dynamicLayout;
            c.keyeventInterpreter = keyeventInterpreter;
            c.pkLanguageTag = pkLanguageTag;
            c.pkLayoutType = pkLayoutType;
            c.extraValues = new LinkedHashMap<>(extraValues);
            c.fontFile = fontFile;
            c.fontName = fontName;
            c.fontScale = fontScale;
            c.fontBaselineOffset = fontBaselineOffset;
            c.groupTag = groupTag;
            c.rows = cloneRows(rows);
            for (Map.Entry<String, List<List<KeySpec>>> en : altPages.entrySet()) {
                c.altPages.put(en.getKey(), cloneRows(en.getValue()));
            }
            for (ConditionSpec cs : conditions) {
                if (cs != null) c.conditions.add(cs.copy());
            }
            if (dynamicRules != null) {
                try { c.dynamicRules = new JSONObject(dynamicRules.toString()); } catch (Exception ignored) {}
            }
            c.updatedAtMs = updatedAtMs;
            return c;
        }

        public static List<List<KeySpec>> cloneRows(List<List<KeySpec>> src) {
            List<List<KeySpec>> out = new ArrayList<>();
            if (src == null) return out;
            for (List<KeySpec> row : src) {
                if (row == null) {
                    out.add(null);
                    continue;
                }
                List<KeySpec> nr = new ArrayList<>();
                for (KeySpec k : row) nr.add(k != null ? k.copy() : null);
                out.add(nr);
            }
            return out;
        }
    }
}
