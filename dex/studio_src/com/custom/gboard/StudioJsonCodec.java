package com.custom.gboard;

import com.custom.gboard.StudioLayoutModel.ConditionSpec;
import com.custom.gboard.StudioLayoutModel.GestureMeta;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioLayoutModel.MotionHandlerSpec;
import com.custom.gboard.StudioLayoutModel.StateLayerSpec;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class StudioJsonCodec {
    private StudioJsonCodec() {}

    public static LayoutSpec fromJsonString(String rawJson) throws JSONException {
        JSONObject obj = new JSONObject(rawJson);
        return fromJsonObject(obj);
    }

    public static LayoutSpec fromJsonObject(JSONObject obj) {
        LayoutSpec spec = new LayoutSpec();
        if (obj == null) return spec;
        spec.studioId = optStr(obj, "_studio_id", "");
        spec.name = optStr(obj, "name", "custom_layout");
        String defaultVar = spec.name.toLowerCase(Locale.ROOT).replace(" ", "_");
        spec.variant = optStr(obj, "variant", defaultVar);
        spec.sourceVariant = optNullableStr(obj, "source_variant");
        spec.displayName = optStr(obj, "display_name", titleCase(spec.name));
        spec.language = optStr(obj, "language", "en-GB");
        if (obj.has("keyboard_class") && !obj.isNull("keyboard_class")) {
            spec.keyboardClass = obj.optString("keyboard_class", "com.custom.gboard.CustomStudioPrimeKeyboard");
        }
        spec.initialStates = optStr(obj, "initial_states", "LOCK_KEYBOARD");
        spec.sessionStates = optStr(obj, "session_states", "CAPS_LOCK");
        spec.persistentStates = optNullableStr(obj, "persistent_states");
        spec.persistentStatesPrefKey = optNullableStr(obj, "persistent_states_pref_key");
        double ratio = obj.optDouble("candidate_text_size_ratio", 1.0);
        if (Double.isFinite(ratio)) {
            spec.candidateTextSizeRatio = (float) ratio;
        }
        spec.recentKeyType = optNullableStr(obj, "recent_key_type");
        spec.recentKeyLayout = optNullableStr(obj, "recent_key_layout");
        spec.uppercasePopup = obj.optBoolean("uppercase_popup", true);
        boolean defaultGest = spec.keyboardClass == null || spec.keyboardClass.contains("PrimeKeyboard");
        spec.gestureTyping = obj.optBoolean("gesture_typing", defaultGest);
        spec.suppressAutocorrect = obj.optBoolean("suppress_autocorrect", false);
        spec.suppressSuggestions = obj.optBoolean("suppress_suggestions", false);
        if (obj.has("override_motion_handlers") && !obj.isNull("override_motion_handlers")) {
            spec.overrideMotionHandlers = obj.optBoolean("override_motion_handlers");
        }
        JSONArray mhArr = obj.optJSONArray("motion_event_handlers");
        if (mhArr != null) {
            for (int i = 0; i < mhArr.length(); i++) {
                JSONObject mo = mhArr.optJSONObject(i);
                if (mo == null) continue;
                String cls = mo.isNull("class") ? "" : mo.optString("class", "").trim();
                if (!cls.isEmpty()) {
                    spec.motionEventHandlers.add(new MotionHandlerSpec(
                        cls,
                        optNullableStr(mo, "preference_key"),
                        mo.optBoolean("reverse_preference", false)
                    ));
                }
            }
        }
        spec.dynamicLayout = optNullableStr(obj, "dynamic_layout");
        spec.keyeventInterpreter = optNullableStr(obj, "keyevent_interpreter");
        spec.pkLanguageTag = optNullableStr(obj, "pk_language_tag");
        spec.pkLayoutType = optNullableStr(obj, "pk_layout_type");
        JSONObject evObj = obj.optJSONObject("extra_values");
        if (evObj != null) {
            Iterator<String> eit = evObj.keys();
            while (eit.hasNext()) {
                String ek = eit.next();
                String ev = evObj.isNull(ek) ? "" : evObj.optString(ek, "");
                if (!ek.isEmpty() && !ev.isEmpty()) spec.extraValues.put(ek, ev);
            }
        }
        String fontRef = optNullableStr(obj, "font_file");
        if (fontRef == null) fontRef = optNullableStr(obj, "font");
        spec.fontFile = fontRef;
        spec.fontName = optNullableStr(obj, "font_name");
        double fScale = obj.optDouble("font_scale", 1.0d);
        if (Double.isFinite(fScale)) {
            if (fScale < 0.5d) spec.fontScale = 0.5f;
            else if (fScale > 2.0d) spec.fontScale = 2.0f;
            else spec.fontScale = (float) fScale;
        }
        double fBase = obj.optDouble("font_baseline_offset", 0.0d);
        if (Double.isFinite(fBase)) {
            if (fBase < -20.0d) spec.fontBaselineOffset = -20.0f;
            else if (fBase > 20.0d) spec.fontBaselineOffset = 20.0f;
            else spec.fontBaselineOffset = (float) fBase;
        }
        spec.groupTag = optNullableStr(obj, "group_tag");
        spec.updatedAtMs = obj.optLong("_updated_at_ms", System.currentTimeMillis());

        JSONArray rowsArr = obj.optJSONArray("rows");
        if (rowsArr != null) {
            spec.rows = parseRowsArray(rowsArr);
        }

        JSONObject pagesObj = obj.optJSONObject("alt_pages");
        if (pagesObj != null) {
            Iterator<String> it = pagesObj.keys();
            while (it.hasNext()) {
                String pname = it.next();
                JSONArray pa = pagesObj.optJSONArray(pname);
                if (pa != null) {
                    spec.altPages.put(pname, parseRowsArray(pa));
                }
            }
        }

        JSONArray condArr = obj.optJSONArray("conditions");
        if (condArr != null) {
            for (int i = 0; i < condArr.length(); i++) {
                JSONObject co = condArr.optJSONObject(i);
                if (co == null) continue;
                ConditionSpec cs = new ConditionSpec();
                cs.ifExpr = co.isNull("if") ? "" : co.optString("if", "");
                if (co.has("scaling") && !co.isNull("scaling")) {
                    double sc = co.optDouble("scaling", Double.NaN);
                    if (Double.isFinite(sc)) {
                        cs.scaling = sc;
                    }
                }
                if (co.has("rows") && !co.isNull("rows")) {
                    cs.rows = co.optJSONArray("rows");
                }
                spec.conditions.add(cs);
            }
        }

        JSONObject dynObj = obj.optJSONObject("dynamic_rules");
        if (dynObj != null) {
            spec.dynamicRules = dynObj;
        }
        return spec;
    }

    public static List<List<KeySpec>> parseRowsArray(JSONArray rowsArr) {
        List<List<KeySpec>> rows = new ArrayList<>();
        for (int r = 0; r < rowsArr.length(); r++) {
            JSONArray rArr = rowsArr.optJSONArray(r);
            List<KeySpec> row = new ArrayList<>();
            if (rArr != null) {
                for (int c = 0; c < rArr.length(); c++) {
                    JSONObject ko = rArr.optJSONObject(c);
                    if (ko != null) {
                        row.add(parseKey(ko));
                    }
                }
            }
            rows.add(row);
        }
        return rows;
    }

    public static KeySpec parseKey(JSONObject obj) {
        KeySpec k = new KeySpec();
        k.id = optNullableStr(obj, "id");
        k.charVal = obj.has("char") && !obj.isNull("char") ? obj.optString("char", "") : "";
        k.shiftChar = optNullableStr(obj, "shift_char");
        k.shiftLabel = optNullableStr(obj, "shift_label");
        k.shiftKeycode = optNullableStr(obj, "shift_keycode");
        k.shiftIntention = optNullableStr(obj, "shift_intention");
        k.capsChar = optNullableStr(obj, "caps_char");
        k.capsLabel = optNullableStr(obj, "caps_label");
        k.capsKeycode = optNullableStr(obj, "caps_keycode");
        k.capsIntention = optNullableStr(obj, "caps_intention");
        k.altChar = optNullableStr(obj, "alt_char");
        k.label = obj.has("label") && !obj.isNull("label") ? obj.optString("label", "") : null;
        k.icon = optNullableStr(obj, "icon");
        k.special = optNullableStr(obj, "special");
        if (obj.has("weight") && !obj.isNull("weight")) {
            double w = obj.optDouble("weight", Double.NaN);
            if (Double.isFinite(w)) {
                k.weight = w;
            }
        }
        k.spacer = obj.optBoolean("spacer", false);
        k.keycode = optNullableStr(obj, "keycode");
        k.intention = optNullableStr(obj, "intention");
        k.data = optNullableStr(obj, "data");
        k.slideSensitivity = optNullableStr(obj, "slide_sensitivity");
        k.popupTiming = optNullableStr(obj, "popup_timing");
        if (obj.has("multi_touch") && !obj.isNull("multi_touch")) {
            k.multiTouch = obj.optBoolean("multi_touch");
        }
        k.flickPopup = obj.optBoolean("flick_popup", false);
        k.flickCenterLabel = optNullableStr(obj, "flick_center_label");
        k.popup = parseStringList(obj.optJSONArray("popup"));
        if (obj.has("popup_labels") && !obj.isNull("popup_labels")) {
            JSONArray pa = obj.optJSONArray("popup_labels");
            if (pa != null) k.popupLabels = parseStringList(pa);
        }
        if (obj.has("shift_popup") && !obj.isNull("shift_popup")) {
            JSONArray pa = obj.optJSONArray("shift_popup");
            if (pa != null) k.shiftPopup = parseStringList(pa);
        }
        if (obj.has("shift_popup_labels") && !obj.isNull("shift_popup_labels")) {
            JSONArray pa = obj.optJSONArray("shift_popup_labels");
            if (pa != null) k.shiftPopupLabels = parseStringList(pa);
        }
        if (obj.has("caps_popup") && !obj.isNull("caps_popup")) {
            JSONArray pa = obj.optJSONArray("caps_popup");
            if (pa != null) k.capsPopup = parseStringList(pa);
        }
        if (obj.has("caps_popup_labels") && !obj.isNull("caps_popup_labels")) {
            JSONArray pa = obj.optJSONArray("caps_popup_labels");
            if (pa != null) k.capsPopupLabels = parseStringList(pa);
        }
        if (obj.has("uppercase_popup") && !obj.isNull("uppercase_popup")) {
            k.uppercasePopup = obj.optBoolean("uppercase_popup");
        }
        k.popupKeycode = optNullableStr(obj, "popup_keycode");
        if (obj.has("popup_intention") && !obj.isNull("popup_intention")) {
            Object pi = obj.opt("popup_intention");
            if (pi instanceof JSONArray) {
                k.popupIntention = parseStringList((JSONArray) pi);
            } else if (pi != null) {
                k.popupIntention = pi.toString();
            }
        }
        for (String gp : StudioLayoutModel.VALID_GESTURE_PROPS) {
            String gv = optNullableStr(obj, gp);
            if (gv != null) {
                k.gestures.put(gp, gv);
            }
        }
        JSONObject gmObj = obj.optJSONObject("gesture_meta");
        if (gmObj != null) {
            Iterator<String> git = gmObj.keys();
            while (git.hasNext()) {
                String gdir = git.next();
                JSONObject mjo = gmObj.optJSONObject(gdir);
                if (mjo != null) {
                    GestureMeta gm = new GestureMeta(
                        optNullableStr(mjo, "keycode"),
                        optNullableStr(mjo, "intention"),
                        optNullableStr(mjo, "label"),
                        optNullableStr(mjo, "popup_layout")
                    );
                    if (!gm.isEmpty()) {
                        k.gestureMeta.put(gdir, gm);
                    }
                }
            }
        }
        JSONObject stObj = obj.optJSONObject("states");
        if (stObj != null) {
            Iterator<String> it = stObj.keys();
            while (it.hasNext()) {
                String stName = it.next();
                JSONObject sjo = stObj.optJSONObject(stName);
                if (sjo != null) {
                    StateLayerSpec st = new StateLayerSpec();
                    st.charVal = optNullableStr(sjo, "char");
                    if (sjo.has("label") && !sjo.isNull("label")) st.label = sjo.optString("label", "");
                    st.keycode = optNullableStr(sjo, "keycode");
                    st.intention = optNullableStr(sjo, "intention");
                    if (sjo.has("popup") && !sjo.isNull("popup")) {
                        JSONArray pa = sjo.optJSONArray("popup");
                        if (pa != null) st.popup = parseStringList(pa);
                    }
                    if (sjo.has("popup_labels") && !sjo.isNull("popup_labels")) {
                        JSONArray pla = sjo.optJSONArray("popup_labels");
                        if (pla != null) st.popupLabels = parseStringList(pla);
                    }
                    st.popupKeycode = optNullableStr(sjo, "popup_keycode");
                    if (sjo.has("popup_intention") && !sjo.isNull("popup_intention")) {
                        Object pi = sjo.opt("popup_intention");
                        st.popupIntention = (pi instanceof JSONArray) ? parseStringList((JSONArray) pi) : String.valueOf(pi);
                    }
                    k.states.put(stName, st);
                }
            }
        }
        k.modeToggle = optNullableStr(obj, "mode_toggle");
        if (k.modeToggle == null) k.modeToggle = optNullableStr(obj, "mode_set");
        k.studioAction = optNullableStr(obj, "studio_action");
        if (obj.has("dynamic") && !obj.isNull("dynamic")) {
            k.dynamicSpec = obj.opt("dynamic");
        }
        if (obj.has("dynamic_highlight") && !obj.isNull("dynamic_highlight")) {
            k.dynamicHighlight = obj.optBoolean("dynamic_highlight");
        }
        k.dynamicTrigger = optNullableStr(obj, "dynamic_trigger");
        JSONObject smpObj = obj.optJSONObject("dynamic_samples");
        if (smpObj != null) {
            Iterator<String> it = smpObj.keys();
            while (it.hasNext()) {
                String key = it.next();
                if (!smpObj.isNull(key)) {
                    k.dynamicSamples.put(key, smpObj.optString(key, ""));
                }
            }
        }
        for (String extraKey : new String[] {"key_id", "alpha", "tooltip", "color", "dynamic_target", "dynamic_multi_popups"}) {
            if (obj.has(extraKey) && !obj.isNull(extraKey)) {
                k.extraFields.put(extraKey, obj.opt(extraKey));
            }
        }
        return k;
    }

    public static String toJsonString(LayoutSpec spec, boolean includeStudioMeta) throws JSONException {
        return toJsonObject(spec, includeStudioMeta).toString(2);
    }

    public static JSONObject toJsonObject(LayoutSpec spec, boolean includeStudioMeta) throws JSONException {
        JSONObject root = new JSONObject();
        if (includeStudioMeta) {
            if (spec.studioId != null && !spec.studioId.isEmpty()) root.put("_studio_id", spec.studioId);
            root.put("_updated_at_ms", spec.updatedAtMs);
        }
        root.put("name", spec.name);
        root.put("language", spec.language);
        root.put("variant", spec.variant);
        if (spec.sourceVariant != null && !spec.sourceVariant.isEmpty()) {
            root.put("source_variant", spec.sourceVariant);
        }
        root.put("display_name", spec.displayName);
        if (spec.keyboardClass != null) {
            root.put("keyboard_class", spec.keyboardClass);
        }
        if (spec.initialStates != null) root.put("initial_states", spec.initialStates);
        if (spec.sessionStates != null) root.put("session_states", spec.sessionStates);
        if (spec.persistentStates != null && !spec.persistentStates.isEmpty()) {
            root.put("persistent_states", spec.persistentStates);
        }
        if (spec.persistentStatesPrefKey != null && !spec.persistentStatesPrefKey.isEmpty()) {
            root.put("persistent_states_pref_key", spec.persistentStatesPrefKey);
        }
        if (Math.abs(spec.candidateTextSizeRatio - 1.0f) > 0.001f) {
            root.put("candidate_text_size_ratio", (double) Math.round(spec.candidateTextSizeRatio * 100.0) / 100.0);
        }
        if (spec.recentKeyType != null) root.put("recent_key_type", spec.recentKeyType);
        if (spec.recentKeyLayout != null) root.put("recent_key_layout", spec.recentKeyLayout);
        if (!spec.uppercasePopup) root.put("uppercase_popup", false);
        boolean defaultGest = spec.keyboardClass == null || spec.keyboardClass.contains("PrimeKeyboard");
        if (spec.gestureTyping != defaultGest) {
            root.put("gesture_typing", spec.gestureTyping);
        }
        if (spec.suppressAutocorrect) {
            root.put("suppress_autocorrect", true);
        }
        if (spec.suppressSuggestions) {
            root.put("suppress_suggestions", true);
        }
        if (spec.overrideMotionHandlers != null) {
            root.put("override_motion_handlers", spec.overrideMotionHandlers.booleanValue());
        }
        if (!spec.motionEventHandlers.isEmpty()) {
            JSONArray mhs = new JSONArray();
            for (MotionHandlerSpec mh : spec.motionEventHandlers) {
                if (mh == null || mh.className == null || mh.className.isEmpty()) continue;
                JSONObject mo = new JSONObject();
                mo.put("class", mh.className);
                if (mh.preferenceKey != null && !mh.preferenceKey.isEmpty()) mo.put("preference_key", mh.preferenceKey);
                if (mh.reversePreference) mo.put("reverse_preference", true);
                mhs.put(mo);
            }
            if (mhs.length() > 0) root.put("motion_event_handlers", mhs);
        }
        if (spec.dynamicLayout != null) root.put("dynamic_layout", spec.dynamicLayout);
        if (spec.keyeventInterpreter != null) root.put("keyevent_interpreter", spec.keyeventInterpreter);
        if (spec.pkLanguageTag != null) root.put("pk_language_tag", spec.pkLanguageTag);
        if (spec.pkLayoutType != null) root.put("pk_layout_type", spec.pkLayoutType);
        if (!spec.extraValues.isEmpty()) {
            root.put("extra_values", new JSONObject(spec.extraValues));
        }
        if (spec.fontFile != null && !spec.fontFile.trim().isEmpty()) {
            root.put("font_file", spec.fontFile.trim());
        }
        if (spec.fontName != null && !spec.fontName.trim().isEmpty()) {
            root.put("font_name", spec.fontName.trim());
        }
        if (Math.abs(spec.fontScale - 1.0f) > 0.005f) {
            root.put("font_scale", (double) Math.round(spec.fontScale * 100f) / 100d);
        }
        if (Float.isFinite(spec.fontBaselineOffset) && Math.abs(spec.fontBaselineOffset) > 0.01f) {
            float clampedBase = Math.max(-20.0f, Math.min(20.0f, spec.fontBaselineOffset));
            root.put("font_baseline_offset", (double) Math.round(clampedBase * 100f) / 100d);
        }
        if (spec.groupTag != null && !spec.groupTag.trim().isEmpty()) {
            root.put("group_tag", spec.groupTag.trim());
        }

        root.put("rows", rowsToJsonArray(spec.rows));

        if (!spec.altPages.isEmpty()) {
            JSONObject pages = new JSONObject();
            for (Map.Entry<String, List<List<KeySpec>>> en : spec.altPages.entrySet()) {
                pages.put(en.getKey(), rowsToJsonArray(en.getValue()));
            }
            root.put("alt_pages", pages);
        }
        if (!spec.conditions.isEmpty()) {
            JSONArray conds = new JSONArray();
            for (ConditionSpec cs : spec.conditions) {
                JSONObject co = new JSONObject();
                co.put("if", cs.ifExpr);
                if (cs.scaling != null) co.put("scaling", cs.scaling.doubleValue());
                if (cs.rows != null) co.put("rows", cs.rows);
                conds.put(co);
            }
            root.put("conditions", conds);
        }
        if (spec.dynamicRules != null && spec.dynamicRules.length() > 0) {
            root.put("dynamic_rules", spec.dynamicRules);
        }
        return root;
    }

    public static JSONArray rowsToJsonArray(List<List<KeySpec>> rows) throws JSONException {
        JSONArray rowsArr = new JSONArray();
        for (List<KeySpec> row : rows) {
            JSONArray rArr = new JSONArray();
            for (KeySpec k : row) {
                rArr.put(keyToJson(k));
            }
            rowsArr.put(rArr);
        }
        return rowsArr;
    }

    public static JSONObject keyToJson(KeySpec k) throws JSONException {
        JSONObject obj = new JSONObject();
        if (k.id != null && !k.id.isEmpty()) obj.put("id", k.id);
        if (k.spacer) {
            obj.put("spacer", true);
            if (k.weight != null) obj.put("weight", k.weight.doubleValue());
            return obj;
        }
        if (k.special != null && !k.special.isEmpty()) {
            obj.put("special", k.special);
        } else if (k.modeToggle != null && !k.modeToggle.isEmpty()) {
            obj.put("mode_toggle", k.modeToggle);
        } else {
            obj.put("char", k.charVal != null ? k.charVal : "");
        }
        if (k.label != null) obj.put("label", k.label);
        if (k.icon != null) obj.put("icon", k.icon);
        if (k.shiftChar != null && !k.shiftChar.isEmpty()) obj.put("shift_char", k.shiftChar);
        if (k.shiftLabel != null && !k.shiftLabel.isEmpty()) obj.put("shift_label", k.shiftLabel);
        if (k.shiftKeycode != null && !k.shiftKeycode.isEmpty()) obj.put("shift_keycode", k.shiftKeycode);
        if (k.shiftIntention != null && !k.shiftIntention.isEmpty()) obj.put("shift_intention", k.shiftIntention);
        if (k.capsChar != null && !k.capsChar.isEmpty()) obj.put("caps_char", k.capsChar);
        if (k.capsLabel != null && !k.capsLabel.isEmpty()) obj.put("caps_label", k.capsLabel);
        if (k.capsKeycode != null && !k.capsKeycode.isEmpty()) obj.put("caps_keycode", k.capsKeycode);
        if (k.capsIntention != null && !k.capsIntention.isEmpty()) obj.put("caps_intention", k.capsIntention);
        if (k.altChar != null && !k.altChar.isEmpty()) obj.put("alt_char", k.altChar);
        if (k.weight != null) obj.put("weight", k.weight.doubleValue());
        if (k.keycode != null && !k.keycode.isEmpty()) obj.put("keycode", k.keycode);
        if (k.intention != null && !k.intention.isEmpty()) obj.put("intention", k.intention);
        if (k.data != null) obj.put("data", k.data);
        if (k.slideSensitivity != null && !k.slideSensitivity.isEmpty()) obj.put("slide_sensitivity", k.slideSensitivity);
        if (k.popupTiming != null && !k.popupTiming.isEmpty()) obj.put("popup_timing", k.popupTiming);
        if (k.multiTouch != null) obj.put("multi_touch", k.multiTouch.booleanValue());
        if (k.flickPopup) obj.put("flick_popup", true);
        if (k.flickCenterLabel != null) obj.put("flick_center_label", k.flickCenterLabel);

        if (k.popup != null && !k.popup.isEmpty()) obj.put("popup", new JSONArray(k.popup));
        if (k.popupLabels != null) obj.put("popup_labels", new JSONArray(k.popupLabels));
        if (k.shiftPopup != null) obj.put("shift_popup", new JSONArray(k.shiftPopup));
        if (k.shiftPopupLabels != null) obj.put("shift_popup_labels", new JSONArray(k.shiftPopupLabels));
        if (k.capsPopup != null) obj.put("caps_popup", new JSONArray(k.capsPopup));
        if (k.capsPopupLabels != null) obj.put("caps_popup_labels", new JSONArray(k.capsPopupLabels));
        if (k.uppercasePopup != null) obj.put("uppercase_popup", k.uppercasePopup.booleanValue());
        if (k.popupKeycode != null && !k.popupKeycode.isEmpty()) obj.put("popup_keycode", k.popupKeycode);
        if (k.popupIntention != null) {
            if (k.popupIntention instanceof List) {
                obj.put("popup_intention", new JSONArray((List<?>) k.popupIntention));
            } else {
                String s = k.popupIntention.toString();
                if (!s.isEmpty()) obj.put("popup_intention", s);
            }
        }
        for (Map.Entry<String, String> ge : k.gestures.entrySet()) {
            if (ge.getValue() != null) {
                obj.put(ge.getKey(), ge.getValue());
            }
        }
        if (!k.gestureMeta.isEmpty()) {
            JSONObject gmObj = new JSONObject();
            for (Map.Entry<String, GestureMeta> me : k.gestureMeta.entrySet()) {
                GestureMeta gm = me.getValue();
                if (gm == null || gm.isEmpty()) continue;
                JSONObject mjo = new JSONObject();
                if (gm.keycode != null && !gm.keycode.isEmpty()) mjo.put("keycode", gm.keycode);
                if (gm.intention != null && !gm.intention.isEmpty()) mjo.put("intention", gm.intention);
                if (gm.label != null && !gm.label.isEmpty()) mjo.put("label", gm.label);
                if (gm.popupLayout != null && !gm.popupLayout.isEmpty()) mjo.put("popup_layout", gm.popupLayout);
                if (mjo.length() > 0) gmObj.put(me.getKey(), mjo);
            }
            if (gmObj.length() > 0) obj.put("gesture_meta", gmObj);
        }
        if (!k.states.isEmpty()) {
            JSONObject stObj = new JSONObject();
            for (Map.Entry<String, StateLayerSpec> en : k.states.entrySet()) {
                StateLayerSpec st = en.getValue();
                JSONObject sjo = new JSONObject();
                if (st.charVal != null) sjo.put("char", st.charVal);
                if (st.label != null) sjo.put("label", st.label);
                if (st.keycode != null) sjo.put("keycode", st.keycode);
                if (st.intention != null) sjo.put("intention", st.intention);
                if (st.popup != null) sjo.put("popup", new JSONArray(st.popup));
                if (st.popupLabels != null) sjo.put("popup_labels", new JSONArray(st.popupLabels));
                if (st.popupKeycode != null) sjo.put("popup_keycode", st.popupKeycode);
                if (st.popupIntention != null) {
                    sjo.put("popup_intention", st.popupIntention instanceof List
                        ? new JSONArray((List<?>) st.popupIntention)
                        : st.popupIntention.toString());
                }
                if (sjo.length() > 0) stObj.put(en.getKey(), sjo);
            }
            if (stObj.length() > 0) obj.put("states", stObj);
        }
        if (k.studioAction != null && !k.studioAction.isEmpty()) obj.put("studio_action", k.studioAction);
        if (k.dynamicSpec != null) obj.put("dynamic", k.dynamicSpec);
        if (k.dynamicHighlight != null) obj.put("dynamic_highlight", k.dynamicHighlight.booleanValue());
        if (k.dynamicTrigger != null && !k.dynamicTrigger.isEmpty()) obj.put("dynamic_trigger", k.dynamicTrigger);
        if (!k.dynamicSamples.isEmpty()) obj.put("dynamic_samples", new JSONObject(k.dynamicSamples));
        for (Map.Entry<String, Object> ex : k.extraFields.entrySet()) {
            obj.put(ex.getKey(), ex.getValue());
        }
        return obj;
    }

    private static List<String> parseStringList(JSONArray arr) {
        List<String> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            out.add(arr.isNull(i) ? "" : arr.optString(i, ""));
        }
        return out;
    }

    private static String optStr(JSONObject o, String k, String def) {
        if (o == null || !o.has(k) || o.isNull(k)) return def;
        return o.optString(k, def);
    }

    private static String optNullableStr(JSONObject o, String k) {
        if (o == null || !o.has(k) || o.isNull(k)) return null;
        return o.optString(k, null);
    }

    private static String titleCase(String raw) {
        if (raw == null || raw.isEmpty()) return "Custom Layout";
        String[] parts = raw.replace('_', ' ').split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) sb.append(p.substring(1));
        }
        return sb.length() > 0 ? sb.toString() : raw;
    }
}
