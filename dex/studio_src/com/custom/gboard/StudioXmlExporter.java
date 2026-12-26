package com.custom.gboard;

import com.custom.gboard.StudioLayoutModel.ConditionSpec;
import com.custom.gboard.StudioLayoutModel.GestureMeta;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioLayoutModel.MotionHandlerSpec;
import com.custom.gboard.StudioLayoutModel.SpecialConfig;
import com.custom.gboard.StudioLayoutModel.StateLayerSpec;
import com.custom.gboard.StudioRuleEngine.CompiledRule;
import com.custom.gboard.StudioRuleEngine.ExtractedRules;
import com.custom.gboard.StudioRuleEngine.RuleKeyOverride;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

public final class StudioXmlExporter {
    private StudioXmlExporter() {}

    public static void exportZipBundle(LayoutSpec spec, File outZip) throws Exception {
        exportZipBundle(spec, outZip, null);
    }

    public static void exportZipBundle(LayoutSpec spec, File outZip, StudioThemeTokens tokens) throws Exception {
        if (spec == null) throw new IllegalArgumentException("LayoutSpec is null");
        String variant = sanitizeVariant(spec.variant != null && !spec.variant.isEmpty() ? spec.variant : spec.name);
        String langTag = normalizeBcp47(spec.language != null && !spec.language.isEmpty() ? spec.language : "en-US");
        String subtypeLocale = langTag.contains("-") ? langTag.replace("-", "_") : ("en".equals(langTag) ? "en_US" : langTag);

        byte[] cleanJson = StudioJsonCodec.toJsonString(spec, false).getBytes(StandardCharsets.UTF_8);
        byte[] studioJson = StudioJsonCodec.toJsonString(spec, true).getBytes(StandardCharsets.UTF_8);
        byte[] moshiJson = exportMoshiJsonString(spec).getBytes(StandardCharsets.UTF_8);
        byte[] bodyXml = buildBodyLayoutXml(spec).getBytes(StandardCharsets.UTF_8);
        byte[] kbXml = buildKeyboardDefXml(spec, variant, tokens).getBytes(StandardCharsets.UTF_8);
        byte[] groupXml = buildKeyboardGroupXml(spec, variant).getBytes(StandardCharsets.UTF_8);
        byte[] imeXml = buildImeXml(spec, variant, langTag).getBytes(StandardCharsets.UTF_8);
        byte[] methodXml = buildMethodSnippet(spec, variant, subtypeLocale).getBytes(StandardCharsets.UTF_8);
        byte[] dynJson = buildDynamicAssetJson(spec);

        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outZip))) {
            putEntry(zos, variant + ".json", cleanJson);
            putEntry(zos, variant + ".studio.json", studioJson);
            putEntry(zos, variant + "_moshi.json", moshiJson);
            putEntry(zos, "res/layout/gl_keyboard_body_" + variant + ".xml", bodyXml);
            putEntry(zos, "res/xml/keyboard_" + variant + ".xml", kbXml);
            putEntry(zos, "res/xml/keyboard_group_" + variant + ".xml", groupXml);
            putEntry(zos, "res/xml/ime_" + langTag.toLowerCase(Locale.ROOT).replace("-", "_") + "_" + variant + ".xml", imeXml);
            putEntry(zos, "res/xml/method_subtype_snippet.xml", methodXml);
            if (dynJson != null) {
                putEntry(zos, "assets/gl_dynamic/" + variant + ".json", dynJson);
            }
        }
    }

    private static void putEntry(ZipOutputStream zos, String name, byte[] data) throws Exception {
        ZipEntry entry = new ZipEntry(name);
        zos.putNextEntry(entry);
        zos.write(data);
        zos.closeEntry();
    }

    private static boolean[][] computeSlotUsedAsRealKey(LayoutSpec spec) {
        List<List<KeySpec>> rows = spec != null && spec.rows != null ? spec.rows : new ArrayList<List<KeySpec>>();
        boolean[][] used = new boolean[rows.size()][];
        for (int r = 0; r < rows.size(); r++) {
            List<KeySpec> row = rows.get(r);
            int cols = row != null ? row.size() : 0;
            used[r] = new boolean[cols];
            for (int c = 0; c < cols; c++) {
                KeySpec k = row.get(c);
                used[r][c] = k != null && !k.spacer;
            }
        }
        if (spec != null && spec.altPages != null && !spec.altPages.isEmpty()) {
            for (List<List<KeySpec>> pRows : spec.altPages.values()) {
                if (pRows == null) continue;
                for (int r = 0; r < pRows.size() && r < used.length; r++) {
                    List<KeySpec> prow = pRows.get(r);
                    if (prow == null) continue;
                    for (int c = 0; c < prow.size() && c < used[r].length; c++) {
                        KeySpec pk = prow.get(c);
                        if (pk != null && !pk.spacer) {
                            used[r][c] = true;
                        }
                    }
                }
            }
        }
        return used;
    }

    public static String buildBodyLayoutXml(LayoutSpec spec) {
        boolean[][] slotUsedAsRealKey = computeSlotUsedAsRealKey(spec);
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        sb.append("<com.google.android.libraries.inputmethod.widgets.SoftKeyboardView\n");
        sb.append("    xmlns:android=\"http://schemas.android.com/apk/res/android\"\n");
        sb.append("    android:layout_width=\"match_parent\"\n");
        sb.append("    android:layout_height=\"wrap_content\"\n");
        sb.append("    android:orientation=\"vertical\">\n");
        sb.append("  <LinearLayout\n");
        sb.append("      android:layout_width=\"match_parent\"\n");
        sb.append("      android:layout_height=\"240dp\"\n");
        sb.append("      android:orientation=\"vertical\">\n");

        List<List<KeySpec>> rows = spec.rows;
        for (int r = 0; r < rows.size(); r++) {
            sb.append("    <LinearLayout\n");
            sb.append("        android:layout_width=\"match_parent\"\n");
            sb.append("        android:layout_height=\"0dp\"\n");
            sb.append("        android:layout_weight=\"1\"\n");
            sb.append("        android:orientation=\"horizontal\">\n");
            List<KeySpec> row = rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                KeySpec k = row.get(c);
                if (k.spacer && !slotUsedAsRealKey[r][c]) {
                    sb.append("      <Space\n");
                    sb.append("          android:layout_width=\"0dp\"\n");
                    sb.append("          android:layout_height=\"match_parent\"\n");
                    sb.append("          android:layout_weight=\"").append(formatWeight(k.effectiveWeight())).append("\"/>\n");
                } else {
                    sb.append("      <com.google.android.libraries.inputmethod.widgets.SoftKeyView\n");
                    sb.append("          android:id=\"@id/gl_key_").append(r).append("_").append(c).append("\"\n");
                    sb.append("          android:layout_width=\"0dp\"\n");
                    sb.append("          android:layout_height=\"match_parent\"\n");
                    if (k.spacer) {
                        sb.append("          android:visibility=\"invisible\"\n");
                    }
                    sb.append("          android:layout_weight=\"").append(formatWeight(k.effectiveWeight())).append("\"/>\n");
                }
            }
            sb.append("    </LinearLayout>\n");
        }
        sb.append("  </LinearLayout>\n");
        sb.append("</com.google.android.libraries.inputmethod.widgets.SoftKeyboardView>\n");
        return sb.toString();
    }

    public static String buildKeyboardDefXml(LayoutSpec spec, String variant) {
        return buildKeyboardDefXml(spec, variant, null);
    }

    public static String buildKeyboardDefXml(LayoutSpec spec, String variant, StudioThemeTokens tokens) {
        ExtractedRules extracted = StudioRuleEngine.extractNormalizedRules(spec, null);
        List<String> allPopups = new ArrayList<>();
        collectAllPopups(spec, extracted, allPopups);
        String splitter = StudioTextUtils.pickSplitter(allPopups);

        String kbClass = (spec.keyboardClass != null && !spec.keyboardClass.isEmpty())
            ? spec.keyboardClass : "com.google.android.apps.inputmethod.latin.keyboard.LatinPrimeKeyboard";
        if (kbClass.contains("CustomStudioJapanesePrimeKeyboard")) {
            kbClass = "com.google.android.apps.inputmethod.latin.keyboard.LatinJapanesePrimeKeyboard";
        } else if (kbClass.contains("CustomStudioNumberModePrimeKeyboard")) {
            kbClass = "com.google.android.apps.inputmethod.latin.keyboard.LatinKeyboardWithNumberMode";
        } else if (kbClass.contains("CustomStudioPrimeKeyboard") && !extracted.rules.isEmpty()) {
            kbClass = "com.custom.gboard.CustomDynamicPrimeKeyboard";
        } else if (kbClass.contains("CustomStudioPrimeKeyboard")) {
            kbClass = "com.google.android.apps.inputmethod.latin.keyboard.LatinPrimeKeyboard";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        sb.append("<framework>\n");
        sb.append("  <keyboard id=\"@id/keyboard_").append(esc(variant)).append("\"\n");
        sb.append("            class=\"").append(esc(kbClass)).append("\"\n");
        sb.append("            initial_states=\"").append(esc(nonEmpty(spec.initialStates, "LOCK_KEYBOARD"))).append("\"\n");
        sb.append("            candidate_text_size_ratio=\"").append(String.format(Locale.US, "%.2f", spec.candidateTextSizeRatio > 0 ? spec.candidateTextSizeRatio : 1.0f)).append("\"");
        if (spec.persistentStates != null && !spec.persistentStates.isEmpty()) {
            sb.append("\n            persistent_states=\"").append(esc(spec.persistentStates)).append("\"");
            sb.append("\n            persistent_states_pref_key=\"").append(esc(nonEmpty(spec.persistentStatesPrefKey, ""))).append("\"");
        }
        if (spec.sessionStates != null && !spec.sessionStates.isEmpty()) {
            sb.append("\n            session_states=\"").append(esc(spec.sessionStates)).append("\"");
        }
        if (spec.recentKeyType != null && !spec.recentKeyType.isEmpty()) {
            sb.append("\n            recent_key_type=\"").append(esc(spec.recentKeyType)).append("\"");
        }
        if (spec.recentKeyLayout != null && !spec.recentKeyLayout.isEmpty()) {
            sb.append("\n            recent_key_layout=\"").append(esc(spec.recentKeyLayout)).append("\"");
        }
        if (spec.dynamicLayout != null && !spec.dynamicLayout.isEmpty()) {
            sb.append("\n            dynamic_layout=\"").append(esc(spec.dynamicLayout)).append("\"");
        }
        sb.append(">\n");
        if (spec.motionEventHandlers != null && !spec.motionEventHandlers.isEmpty()) {
            String ovAttr = (spec.overrideMotionHandlers == null || spec.overrideMotionHandlers)
                ? " override=\"motion_event_handler\"" : "";
            sb.append("    <view type=\"body\" layout=\"@layout/gl_keyboard_body_").append(esc(variant)).append("\"").append(ovAttr).append(">\n");
            for (MotionHandlerSpec mh : spec.motionEventHandlers) {
                if (mh == null || mh.className == null || mh.className.isEmpty()) continue;
                sb.append("      <motion_event_handler class=\"").append(esc(mh.className)).append("\"");
                if (mh.preferenceKey != null && !mh.preferenceKey.isEmpty()) {
                    sb.append(" preference_key=\"").append(escAapt(mh.preferenceKey)).append("\"");
                }
                if (mh.reversePreference) {
                    sb.append(" reverse_preference=\"true\"");
                }
                sb.append("/>\n");
            }
        } else if (!spec.gestureTyping || !kbClass.contains("PrimeKeyboard")) {
            sb.append("    <view type=\"body\" layout=\"@layout/gl_keyboard_body_").append(esc(variant)).append("\" override=\"motion_event_handler\">\n");
            sb.append("      <motion_event_handler class=\"com.google.android.libraries.inputmethod.motioneventhandler.BasicMotionEventHandler\"/>\n");
        } else {
            sb.append("    <view type=\"body\" layout=\"@layout/gl_keyboard_body_").append(esc(variant)).append("\">\n");
        }
        sb.append("      <softkeys>\n");
        sb.append("        <softkey_list splitter=\"").append(esc(splitter)).append("\">\n");

        Map<String, String> baseMap = new LinkedHashMap<>();
        Map<String, String> shiftMap = new LinkedHashMap<>();
        Map<String, String> capsMap = new LinkedHashMap<>();
        Map<String, String> altMap = new LinkedHashMap<>();

        boolean hasShift = detectHasShift(spec.rows);
        boolean keyDefaultUpper = spec.uppercasePopup;

        for (int r = 0; r < spec.rows.size(); r++) {
            List<KeySpec> row = spec.rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                KeySpec k = row.get(c);
                String coord = r + "," + c;
                if (k.spacer) {
                    continue;
                }
                if (k.special != null && StudioLayoutModel.SPECIAL_CONFIGS.containsKey(k.special)) {
                    SpecialConfig cfg = StudioLayoutModel.SPECIAL_CONFIGS.get(k.special);
                    String skId = "@id/gl_sk_" + cfg.name.toLowerCase(Locale.ROOT) + "_" + r + "_" + c;
                    emitSpecialXml(sb, skId, k, cfg, tokens);
                    baseMap.put(coord, skId);
                    shiftMap.put(coord, skId);
                    capsMap.put(coord, skId);
                    altMap.put(coord, skId);
                    continue;
                }

                String trig = effectiveTrigger(k);
                boolean isDynTarget = (trig != null && !trig.isEmpty())
                    || !k.dynamicSamples.isEmpty()
                    || extracted.targetCoords.contains(coord);
                boolean isDynStyled = k.dynamicHighlight != null
                    ? k.dynamicHighlight
                    : (!k.dynamicSamples.isEmpty() || (trig != null && !trig.startsWith("@gl_mode:")));
                String idPrefix = (isDynStyled ? "@id/gl_sk_dyn_" : "@id/gl_sk_") + r + "_" + c;
                baseMap.put(coord, idPrefix);

                emitCharXml(
                    sb, idPrefix, k.charVal, k.keycode, k.popup, k.gestures, k.gestureMeta,
                    trig != null ? trig : k.data, k.label, k.intention, k.popupLabels,
                    k.popupKeycode, k.popupIntention, splitter, isDynTarget,
                    extracted.multiPopupCoords.contains(coord), tokens,
                    k.slideSensitivity, k.popupTiming, k.multiTouch, k.flickPopup, k.flickCenterLabel, k.icon
                );

                StateLayerSpec shSpec = k.states.containsKey("SHIFT") ? k.states.get("SHIFT") : k.states.get("SHIFTED");
                boolean isTextKeycode = k.keycode == null || k.keycode.isEmpty()
                    || "ALPHABET".equalsIgnoreCase(k.keycode)
                    || "PLAIN_TEXT".equalsIgnoreCase(k.keycode)
                    || "DEAD_KEY".equalsIgnoreCase(k.keycode);
                String autoSh = (isTextKeycode && hasShift && StudioTextUtils.isAllLetters(k.charVal)
                    && !StudioTextUtils.smartUpper(k.charVal).equals(k.charVal))
                    ? StudioTextUtils.smartUpper(k.charVal) : null;
                boolean hasSh = (k.shiftChar != null && !k.shiftChar.isEmpty())
                    || (k.shiftLabel != null && !k.shiftLabel.isEmpty())
                    || (k.shiftKeycode != null && !k.shiftKeycode.isEmpty())
                    || (k.shiftIntention != null && !k.shiftIntention.isEmpty())
                    || shSpec != null || k.shiftPopup != null || k.shiftPopupLabels != null || autoSh != null;
                boolean keyUpPop = k.uppercasePopup != null ? k.uppercasePopup : keyDefaultUpper;
                String resolvedShCh = null;

                if (hasSh) {
                    String shCh = firstNonEmpty(k.shiftChar, shSpec != null ? shSpec.charVal : null, autoSh, k.charVal);
                    resolvedShCh = shCh;
                    List<String> shPop = shSpec != null && shSpec.popup != null ? shSpec.popup
                        : (k.shiftPopup != null ? k.shiftPopup
                        : ((keyUpPop && !eq(shCh, k.charVal)) ? StudioTextUtils.uppercasePopupItems(k.popup) : k.popup));
                    List<String> shPlbl = shSpec != null && shSpec.popupLabels != null ? shSpec.popupLabels
                        : (k.shiftPopupLabels != null ? k.shiftPopupLabels
                        : ((keyUpPop && !eq(shCh, k.charVal) && k.popupLabels != null) ? StudioTextUtils.uppercasePopupItems(k.popupLabels) : k.popupLabels));
                    String shKc = shSpec != null && shSpec.keycode != null ? shSpec.keycode
                        : (k.shiftKeycode != null ? k.shiftKeycode : k.keycode);
                    String shLbl = shSpec != null && shSpec.label != null ? shSpec.label : k.shiftLabel;
                    String shInt = shSpec != null && shSpec.intention != null ? shSpec.intention : k.shiftIntention;
                    String shId = idPrefix + "_shift";
                    shiftMap.put(coord, shId);
                    emitCharXml(
                        sb, shId, shCh, shKc,
                        shPop, null, null, null, shLbl,
                        shInt, shPlbl,
                        shSpec != null && shSpec.popupKeycode != null ? shSpec.popupKeycode : k.popupKeycode,
                        shSpec != null && shSpec.popupIntention != null ? shSpec.popupIntention : k.popupIntention,
                        splitter, isDynTarget, extracted.multiPopupCoords.contains(coord), tokens,
                        null, null, k.multiTouch, false, null, k.icon
                    );
                } else {
                    shiftMap.put(coord, idPrefix);
                }

                StateLayerSpec capSpec = k.states.containsKey("CAPS_LOCK") ? k.states.get("CAPS_LOCK") : k.states.get("CAPS");
                if (capSpec != null || k.capsChar != null || k.capsLabel != null || k.capsKeycode != null
                    || k.capsIntention != null || k.capsPopup != null || k.capsPopupLabels != null) {
                    String cpCh = firstNonEmpty(k.capsChar, capSpec != null ? capSpec.charVal : null, resolvedShCh, k.charVal);
                    List<String> cpPop = capSpec != null && capSpec.popup != null ? capSpec.popup
                        : (k.capsPopup != null ? k.capsPopup
                        : ((keyUpPop && !eq(cpCh, k.charVal)) ? StudioTextUtils.uppercasePopupItems(k.popup) : k.popup));
                    List<String> cpPlbl = capSpec != null && capSpec.popupLabels != null ? capSpec.popupLabels
                        : (k.capsPopupLabels != null ? k.capsPopupLabels
                        : ((keyUpPop && !eq(cpCh, k.charVal) && k.popupLabels != null) ? StudioTextUtils.uppercasePopupItems(k.popupLabels) : k.popupLabels));
                    String cpKc = capSpec != null && capSpec.keycode != null ? capSpec.keycode
                        : (k.capsKeycode != null ? k.capsKeycode : k.keycode);
                    String cpLbl = capSpec != null && capSpec.label != null ? capSpec.label : k.capsLabel;
                    String cpInt = capSpec != null && capSpec.intention != null ? capSpec.intention : k.capsIntention;
                    String capId = idPrefix + "_caps";
                    capsMap.put(coord, capId);
                    emitCharXml(
                        sb, capId, cpCh, cpKc,
                        cpPop, null, null, null, cpLbl,
                        cpInt,
                        cpPlbl,
                        capSpec != null && capSpec.popupKeycode != null ? capSpec.popupKeycode : k.popupKeycode,
                        capSpec != null && capSpec.popupIntention != null ? capSpec.popupIntention : k.popupIntention,
                        splitter, isDynTarget, false, tokens,
                        null, null, k.multiTouch, false, null, k.icon
                    );
                } else {
                    capsMap.put(coord, shiftMap.get(coord));
                }

                StateLayerSpec altSpec = k.states.get("ALT");
                String altCh = firstNonEmpty(k.altChar, altSpec != null ? altSpec.charVal : null, null, null);
                if (altCh != null && !altCh.isEmpty()) {
                    String altId = idPrefix + "_alt";
                    altMap.put(coord, altId);
                    emitCharXml(
                        sb, altId, altCh, altSpec != null ? altSpec.keycode : null,
                        altSpec != null ? altSpec.popup : null, null, null, null,
                        altSpec != null ? altSpec.label : null, altSpec != null ? altSpec.intention : null,
                        altSpec != null ? altSpec.popupLabels : null, null, null, splitter, false, false, tokens,
                        null, null, null, false, null, k.icon
                    );
                } else {
                    altMap.put(coord, idPrefix);
                }
            }
        }

        Map<String, Map<String, String>> altPageMaps = new LinkedHashMap<>();
        if (spec.altPages != null) {
            for (Map.Entry<String, List<List<KeySpec>>> en : spec.altPages.entrySet()) {
                String pState = en.getKey();
                String slug = pState.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
                Map<String, String> pMap = new LinkedHashMap<>();
                List<List<KeySpec>> pRows = en.getValue();
                for (int r = 0; r < pRows.size(); r++) {
                    List<KeySpec> prow = pRows.get(r);
                    for (int c = 0; c < prow.size(); c++) {
                        KeySpec pk = prow.get(c);
                        String coord = r + "," + c;
                        if (pk.spacer) {
                            continue;
                        } else if (pk.special != null && StudioLayoutModel.SPECIAL_CONFIGS.containsKey(pk.special)) {
                            SpecialConfig cfg = StudioLayoutModel.SPECIAL_CONFIGS.get(pk.special);
                            String pid = "@id/gl_sk_" + cfg.name.toLowerCase(Locale.ROOT) + "_" + r + "_" + c + "_" + slug;
                            emitSpecialXml(sb, pid, pk, cfg, tokens);
                            pMap.put(coord, pid);
                        } else {
                            String pid = "@id/gl_sk_" + r + "_" + c + "_" + slug;
                            emitCharXml(
                                sb, pid, pk.charVal, pk.keycode, pk.popup, pk.gestures, pk.gestureMeta,
                                effectiveTrigger(pk), pk.label, pk.intention, pk.popupLabels,
                                pk.popupKeycode, pk.popupIntention, splitter, false, false, tokens,
                                pk.slideSensitivity, pk.popupTiming, pk.multiTouch, pk.flickPopup, pk.flickCenterLabel, pk.icon
                            );
                            pMap.put(coord, pid);
                        }
                    }
                }
                altPageMaps.put(pState, pMap);
            }
        }

        sb.append("        </softkey_list>\n");
        sb.append("      </softkeys>\n");

        emitMappingXml(sb, null, baseMap, spec.rows);
        boolean shDiff = !shiftMap.equals(baseMap);
        boolean capDiff = !capsMap.equals(baseMap);
        if (shDiff && capsMap.equals(shiftMap)) {
            emitMappingXml(sb, "SHIFT,CAPS", shiftMap, spec.rows);
        } else {
            if (shDiff) emitMappingXml(sb, "SHIFT", shiftMap, spec.rows);
            if (capDiff) emitMappingXml(sb, "CAPS", capsMap, spec.rows);
        }
        if (!altMap.equals(baseMap)) {
            emitMappingXml(sb, "ALT", altMap, spec.rows);
        }
        for (Map.Entry<String, List<List<KeySpec>>> en : spec.altPages.entrySet()) {
            emitMappingXml(sb, en.getKey(), altPageMaps.get(en.getKey()), en.getValue());
        }
        sb.append("    </view>\n");

        if (spec.conditions != null) {
            for (ConditionSpec cs : spec.conditions) {
                sb.append("    <if");
                appendIfAttributes(sb, cs.ifExpr);
                if (cs.scaling != null) {
                    sb.append(" scaling=\"").append(String.format(Locale.US, "%.2f", cs.scaling)).append("\"");
                }
                sb.append("/>\n");
            }
        }
        sb.append("  </keyboard>\n");
        sb.append("</framework>\n");
        return sb.toString();
    }

    private static void emitMappingXml(StringBuilder sb, String stateAttr, Map<String, String> map, List<List<KeySpec>> rows) {
        if (stateAttr != null) {
            sb.append("      <key_mapping state=\"").append(esc(stateAttr)).append("\">\n");
        } else {
            sb.append("      <key_mapping>\n");
        }
        for (int r = 0; r < rows.size(); r++) {
            List<KeySpec> row = rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                String kid = map.get(r + "," + c);
                if (kid != null) {
                    sb.append("        <mapping view_id=\"@id/gl_key_").append(r).append("_").append(c)
                      .append("\" key_id=\"").append(esc(kid)).append("\"/>\n");
                }
            }
        }
        sb.append("      </key_mapping>\n");
    }

    private static void emitSpecialXml(StringBuilder sb, String keyId, KeySpec k, SpecialConfig cfg, StudioThemeTokens tokens) {
        boolean customLbl = k.label != null && !k.label.trim().isEmpty() && (k.icon == null || k.icon.isEmpty());
        String rawIcon = (k.icon != null && !k.icon.isEmpty()) ? k.icon : cfg.icon;
        String nativeIcon = StudioLayoutModel.defaultIconForSpecial(cfg.name, tokens);
        String icon = customLbl ? null : (
            (tokens != null && rawIcon != null && rawIcon.startsWith("@drawable/gl_ic_") && !nativeIcon.isEmpty())
                ? nativeIcon : (rawIcon != null && !rawIcon.isEmpty() ? rawIcon : nativeIcon)
        );
        String label = customLbl ? k.label : (k.label != null && !k.label.isEmpty() ? k.label : cfg.label);
        boolean emitIcon = icon != null && !icon.isEmpty() && (!"SPACE".equals(cfg.name) || label == null || label.trim().isEmpty());
        String kc = (k.keycode != null && !k.keycode.isEmpty()) ? k.keycode : cfg.keycode;
        String dataVal = (k.data != null && !k.data.isEmpty()) ? k.data : cfg.data;
        String lay = "@layout/gl_softkey_standard";
        if (tokens != null && tokens.rawJson != null) {
            if (emitIcon && !tokens.rawJson.optString("func_icon_layout", "").isEmpty()) {
                lay = tokens.rawJson.optString("func_icon_layout");
            } else if ("SPACE".equals(cfg.name) && !tokens.rawJson.optString("space_layout", "").isEmpty()) {
                lay = tokens.rawJson.optString("space_layout");
            } else if (!tokens.rawJson.optString("func_label_layout", "").isEmpty()) {
                lay = tokens.rawJson.optString("func_label_layout");
            } else if (!tokens.rawJson.optString("qwerty_label_layout", "").isEmpty()) {
                lay = tokens.rawJson.optString("qwerty_label_layout");
            }
        }
        String iconLoc = (tokens != null && tokens.rawJson != null && !tokens.rawJson.optString("func_icon_id", "").isEmpty())
            ? tokens.rawJson.optString("func_icon_id", "@id/gl_softkey_icon")
            : "@id/gl_softkey_icon";

        sb.append("          <softkey id=\"").append(esc(keyId)).append("\" layout=\"").append(esc(lay)).append("\" multi_touch=\"true\">\n");
        appendActionTag(sb, "PRESS", kc, dataVal, null, null, null, cfg.actionOnDown, cfg.repeatable);

        Set<String> seen = new LinkedHashSet<>();
        seen.add("PRESS");
        if (cfg.extraActions != null) {
            for (String[] ex : cfg.extraActions) {
                String prop = ex[0].toLowerCase(Locale.ROOT);
                boolean overridden = (k.gestures != null && k.gestures.containsKey(prop))
                    || (k.gestureMeta != null && k.gestureMeta.containsKey(prop));
                if (overridden) continue;
                seen.add(ex[0]);
                appendActionTag(sb, ex[0], ex[1], ex[2], null, null, null, "true".equals(ex[3]), false);
            }
        }
        Map<String, String> gestures = new LinkedHashMap<>();
        if (cfg.defaultLongPress != null) gestures.put("long_press", cfg.defaultLongPress);
        if (cfg.defaultSlideUp != null) gestures.put("slide_up", cfg.defaultSlideUp);
        if (cfg.defaultSlideLeft != null) gestures.put("slide_left", cfg.defaultSlideLeft);
        if (k.gestures != null) gestures.putAll(k.gestures);

        for (String prop : StudioLayoutModel.VALID_GESTURE_PROPS) {
            String at = StudioLayoutModel.gesturePropToActionType(prop);
            if (seen.contains(at)) continue;
            String gv = gestures.get(prop);
            GestureMeta gm = k.gestureMeta != null ? k.gestureMeta.get(prop) : null;
            if ((gv != null && !gv.isEmpty()) || (gm != null && !gm.isEmpty())) {
                appendGestureXml(sb, at, gv, gm, false);
                seen.add(at);
            }
        }
        if (emitIcon) {
            sb.append("            <icon location=\"").append(esc(iconLoc)).append("\" value=\"").append(esc(icon)).append("\"/>\n");
        } else if (label != null && !label.isEmpty()) {
            String lblLoc = "@id/gl_softkey_label";
            if (tokens != null && tokens.rawJson != null) {
                if ("SPACE".equals(cfg.name) && !tokens.rawJson.optString("space_label_id", "").isEmpty()) {
                    lblLoc = tokens.rawJson.optString("space_label_id");
                } else if (!tokens.rawJson.optString("func_label_id", "").isEmpty()) {
                    lblLoc = tokens.rawJson.optString("func_label_id");
                }
            }
            sb.append("            <label location=\"").append(esc(lblLoc)).append("\" value=\"").append(escAapt(label)).append("\"/>\n");
        }
        sb.append("          </softkey>\n");
    }

    private static void emitCharXml(
        StringBuilder sb, String skId, String rawChar, String explicitKc, List<String> popups,
        Map<String, String> gestures, Map<String, GestureMeta> gestureMeta, String dataOverride, String labelOverride, String explicitIntent,
        List<String> popupLabels, String popupKc, Object popupIntent, String splitter,
        boolean forceLabelTag, boolean forceRectPopup, StudioThemeTokens tokens,
        String slideSensitivity, String popupTiming, Boolean multiTouch, boolean flickPopup, String flickCenterLabel, String iconRef
    ) {
        String[] sp = StudioTextUtils.splitDiacriticCharAndLabel(rawChar, labelOverride);
        String cleanCh = sp[0];
        String autoLbl = sp[1];
        String[] resolved = StudioTextUtils.resolveCharAction(cleanCh);
        String kc = (explicitKc != null && !explicitKc.isEmpty())
            ? resolveExplicitKeyCode(explicitKc)
            : resolved[0];
        String intent = (explicitIntent != null && !explicitIntent.isEmpty())
            ? StudioTextUtils.normalizeIntentionToken(explicitIntent)
            : (explicitKc != null && !explicitKc.isEmpty()
                ? ("PLAIN_TEXT".equalsIgnoreCase(kc)
                    ? "COMMIT"
                    : ("ALPHABET".equalsIgnoreCase(kc) ? resolved[1] : null))
                : resolved[1]);
        String dataStr = (dataOverride != null && !dataOverride.isEmpty()) ? dataOverride : resolved[2];
        String dispLbl = autoLbl != null ? autoLbl : cleanCh;
        String pressPopLbl = flickPopup
            ? StudioRuntimeCompiler.buildFlickCrossPopupLabel(flickCenterLabel, dispLbl, cleanCh, gestures, gestureMeta)
            : (!dispLbl.isEmpty() ? dispLbl : cleanCh);
        String pressPopLay = flickPopup ? "@layout/popup_bubble_ja_support" : null;

        boolean iconOnly = iconRef != null && !iconRef.isEmpty() && dispLbl.isEmpty() && cleanCh.isEmpty();
        String chLay = "@layout/gl_softkey_standard";
        String chLoc = "@id/gl_softkey_label";
        String chIconLoc = "@id/gl_softkey_icon";
        if (tokens != null && tokens.rawJson != null) {
            String dynL = tokens.rawJson.optString("dynamic_label_layout", "");
            String qL = tokens.rawJson.optString("qwerty_label_layout", "");
            String fiL = tokens.rawJson.optString("func_icon_layout", "");
            if (iconOnly && !fiL.isEmpty()) chLay = fiL;
            else if (forceLabelTag && !dynL.isEmpty()) chLay = dynL;
            else if (!qL.isEmpty()) chLay = qL;
            String qLoc = tokens.rawJson.optString("qwerty_label_id", "");
            if (!qLoc.isEmpty()) chLoc = qLoc;
            String fiLoc = tokens.rawJson.optString("func_icon_id", "");
            if (!fiLoc.isEmpty()) chIconLoc = fiLoc;
        }
        boolean hasPop = popups != null && !popups.isEmpty() && !(gestures != null && gestures.containsKey("long_press"));
        String effPt = (popupTiming != null && !popupTiming.isEmpty())
            ? popupTiming : ((flickPopup || hasPop) ? "ON_TOUCH" : "");
        sb.append("          <softkey id=\"").append(esc(skId)).append("\" layout=\"").append(esc(chLay)).append("\"");
        if (!effPt.isEmpty()) sb.append(" popup_timing=\"").append(esc(effPt)).append("\"");
        if (slideSensitivity != null && !slideSensitivity.isEmpty()) {
            sb.append(" slide_sensitivity=\"").append(esc(slideSensitivity)).append("\"");
        }
        if (multiTouch != null) {
            sb.append(" multi_touch=\"").append(multiTouch.booleanValue() ? "true" : "false").append("\"");
        }
        sb.append(">\n");
        appendActionTag(sb, "PRESS", kc, dataStr, intent, pressPopLbl, pressPopLay, false, false);

        if (gestures != null || gestureMeta != null) {
            for (String prop : StudioLayoutModel.VALID_GESTURE_PROPS) {
                String gv = gestures != null ? gestures.get(prop) : null;
                GestureMeta gm = gestureMeta != null ? gestureMeta.get(prop) : null;
                if ((gv != null && !gv.isEmpty()) || (gm != null && !gm.isEmpty())) {
                    appendGestureXml(sb, StudioLayoutModel.gesturePropToActionType(prop), gv, gm, flickPopup);
                }
            }
        }
        if (hasPop) {
            List<String> pDatas = new ArrayList<>();
            List<String> pLbls = new ArrayList<>();
            boolean[] hc = new boolean[1];
            StudioTextUtils.splitDiacriticPopups(popups, popupLabels, pDatas, pLbls, hc);
            String lpKc = (popupKc != null && !popupKc.isEmpty()) ? popupKc.trim() : "PLAIN_TEXT";
            String lpDefIntent = ("ALPHABET".equalsIgnoreCase(lpKc) || "DEAD_KEY".equalsIgnoreCase(lpKc) || "ALPHABET_LONG_PRESS".equalsIgnoreCase(lpKc))
                ? "DECODE" : "COMMIT";
            List<String> pToks = StudioTextUtils.normalizeIntentionList(popupIntent, splitter, pDatas.size());
            String lpIntent = !pToks.isEmpty() ? join(splitter, pToks) : lpDefIntent;
            String popLayout = (forceRectPopup && pDatas.size() == 1) ? "@layout/gl_popup_rect_placeholder" : null;
            appendActionTag(sb, "LONG_PRESS", lpKc, join(splitter, pDatas), lpIntent, join(splitter, pLbls), popLayout, false, false);
        }
        if (iconOnly) {
            String resolvedIcon = (tokens != null) ? tokens.mapLegacyGlIcRef(iconRef) : iconRef;
            sb.append("            <icon location=\"").append(esc(chIconLoc)).append("\" value=\"").append(esc(resolvedIcon)).append("\"/>\n");
        } else if (!dispLbl.isEmpty() || forceLabelTag) {
            sb.append("            <label location=\"").append(esc(chLoc)).append("\" value=\"").append(escAapt(dispLbl)).append("\"/>\n");
        }
        sb.append("          </softkey>\n");
    }

    private static void appendGestureXml(StringBuilder sb, String actionType, String val, GestureMeta gm, boolean flickPopup) {
        String popLay = null;
        if (gm != null && gm.popupLayout != null && !gm.popupLayout.isEmpty()) {
            popLay = gm.popupLayout;
        } else if (flickPopup) {
            if ("SLIDE_UP".equals(actionType)) popLay = "@layout/popup_bubble_ja_label_large_slideup";
            else if ("SLIDE_LEFT".equals(actionType) || "SLIDE_RIGHT".equals(actionType) || "SLIDE_DOWN".equals(actionType)) {
                popLay = "@layout/popup_bubble_ja_label_large";
            }
        }
        if (gm != null && !gm.isEmpty()) {
            String kc = (gm.keycode != null && !gm.keycode.isEmpty())
                ? resolveExplicitKeyCode(gm.keycode)
                : null;
            String data = null;
            String lbl = (gm.label != null && !gm.label.isEmpty()) ? gm.label : null;
            String intent = (gm.intention != null && !gm.intention.isEmpty())
                ? StudioTextUtils.normalizeIntentionToken(gm.intention) : null;
            if (val != null && !val.isEmpty()) {
                String trimmedVal = val.trim();
                boolean isNumericKcEqual = gm.keycode != null
                    && trimmedVal.equals(gm.keycode.trim())
                    && trimmedVal.matches("-?\\d+");
                if (!isNumericKcEqual && !(val.equals(gm.keycode) && val.length() > 1)) {
                    String[] sp = StudioTextUtils.splitDiacriticCharAndLabel(val, gm.label);
                    String[] res = StudioTextUtils.resolveCharAction(sp[0]);
                    data = sp[0];
                    if (kc == null) kc = res[0];
                    if (intent == null) {
                        if ("PLAIN_TEXT".equalsIgnoreCase(kc)) intent = "COMMIT";
                        else if ("ALPHABET".equalsIgnoreCase(kc)) intent = res[1];
                    }
                    if (lbl == null) lbl = sp[1] != null ? sp[1] : sp[0];
                }
            }
            if (kc == null) kc = "PLAIN_TEXT";
            appendActionTag(sb, actionType, kc, data, intent, lbl, popLay, false, false);
            return;
        }
        if (val == null || val.isEmpty()) return;
        if (StudioLayoutModel.GESTURE_ALIASES.containsKey(val)) {
            String[] ga = StudioLayoutModel.GESTURE_ALIASES.get(val);
            appendActionTag(sb, actionType, ga[0], ga[1], null, null, popLay, "true".equals(ga[2]), false);
        } else if (!val.trim().matches("-?\\d+") && StudioLayoutModel.STANDARD_KEYCODES.containsKey(val)) {
            appendActionTag(sb, actionType, StudioLayoutModel.STANDARD_KEYCODES.get(val), null, null, null, popLay, false, false);
        } else {
            String[] sp = StudioTextUtils.splitDiacriticCharAndLabel(val, null);
            String[] res = StudioTextUtils.resolveCharAction(sp[0]);
            appendActionTag(sb, actionType, res[0], res[2], res[1], sp[1] != null ? sp[1] : sp[0], popLay, false, false);
        }
    }

    private static void appendActionTag(
        StringBuilder sb, String type, String keycode, String data, String intention,
        String popupLabel, String popupLayout, boolean actionOnDown, boolean repeatable
    ) {
        sb.append("            <action type=\"").append(esc(type)).append("\" keycode=\"").append(esc(keycode)).append("\"");
        if (data != null) sb.append(" data=\"").append(escAapt(data)).append("\"");
        if (intention != null) sb.append(" intention=\"").append(esc(intention)).append("\"");
        if (popupLabel != null) sb.append(" popup_label=\"").append(escAapt(popupLabel)).append("\"");
        if (popupLayout != null) sb.append(" popup_layout=\"").append(esc(popupLayout)).append("\"");
        if (actionOnDown) sb.append(" action_on_down=\"true\"");
        if (repeatable) sb.append(" repeatable=\"true\"");
        sb.append("/>\n");
    }

    public static String buildKeyboardGroupXml(LayoutSpec spec, String variant) {
        String disp = spec.displayName != null && !spec.displayName.isEmpty() ? spec.displayName : variant;
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<framework>\n");
        sb.append("  <keyboard_group variant=\"").append(esc(variant)).append("\" variant_label=\"").append(escAapt(disp)).append("\" supports_split_mode=\"false\"");
        if (spec.pkLanguageTag != null && !spec.pkLanguageTag.isEmpty()) {
            sb.append(" pk_language_tag=\"").append(esc(spec.pkLanguageTag)).append("\"");
        }
        if (spec.pkLayoutType != null && !spec.pkLayoutType.isEmpty()) {
            sb.append(" pk_layout_type=\"").append(esc(spec.pkLayoutType)).append("\"");
        }
        sb.append(">\n");
        if (spec.dynamicLayout != null && !spec.dynamicLayout.isEmpty()) {
            sb.append("    <keyboard type=\"prime\" def=\"@xml/keyboard_").append(esc(variant))
              .append("\" dynamic_layout=\"").append(esc(spec.dynamicLayout)).append("\"/>\n");
        } else {
            sb.append("    <keyboard type=\"prime\" def=\"@xml/keyboard_").append(esc(variant)).append("\"/>\n");
        }
        sb.append("  </keyboard_group>\n</framework>\n");
        return sb.toString();
    }

    public static String buildImeXml(LayoutSpec spec, String variant, String langTag) {
        String id = "ime_" + langTag + "_" + variant;
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<framework>\n");
        sb.append("  <ime string_id=\"").append(esc(id)).append("\"\n");
        sb.append("       class=\"com.google.android.apps.inputmethod.libs.latin5.LatinIme\"\n");
        if (spec.keyeventInterpreter != null && !spec.keyeventInterpreter.isEmpty()) {
            sb.append("       keyevent_interpreter=\"").append(esc(spec.keyeventInterpreter)).append("\"\n");
        }
        sb.append("       language=\"").append(esc(langTag)).append("\">\n");
        sb.append("    <include href=\"@xml/keyboard_group_").append(esc(variant)).append("\"/>\n");
        sb.append("  </ime>\n</framework>\n");
        return sb.toString();
    }

    public static String exportMoshiJsonString(LayoutSpec spec) {
        try {
            JSONObject obj = StudioJsonCodec.toJsonObject(spec, false);
            JSONObject moshi = new JSONObject();
            String lang = spec.language != null && !spec.language.isEmpty() ? spec.language : "en-US";
            String var = sanitizeVariant(spec.variant != null && !spec.variant.isEmpty() ? spec.variant : spec.name);
            moshi.put("language", lang);
            moshi.put("variant", var);
            moshi.put("label", spec.displayName != null && !spec.displayName.isEmpty() ? spec.displayName : var);
            if (spec.dynamicLayout != null && !spec.dynamicLayout.isEmpty()) moshi.put("dynamic_layout", spec.dynamicLayout);
            if (spec.keyeventInterpreter != null && !spec.keyeventInterpreter.isEmpty()) moshi.put("keyevent_interpreter", spec.keyeventInterpreter);
            if (spec.pkLanguageTag != null && !spec.pkLanguageTag.isEmpty()) moshi.put("pk_language_tag", spec.pkLanguageTag);
            if (spec.pkLayoutType != null && !spec.pkLayoutType.isEmpty()) moshi.put("pk_layout_type", spec.pkLayoutType);
            moshi.put("layout", obj);
            return moshi.toString(2);
        } catch (Throwable t) {
            return "{}";
        }
    }

    public static String buildMethodSnippet(LayoutSpec spec, String variant, String subtypeLocale) {
        String disp = spec.displayName != null && !spec.displayName.isEmpty() ? spec.displayName : variant;
        String commentDisp = esc(disp);
        while (commentDisp.contains("--")) {
            commentDisp = commentDisp.replace("--", "- -");
        }
        return "<!-- Subtype for " + commentDisp + " -->\n"
            + "<subtype\n"
            + "    android:label=\"" + escAapt(disp) + "\"\n"
            + "    android:imeSubtypeLocale=\"" + esc(subtypeLocale) + "\"\n"
            + "    android:imeSubtypeMode=\"keyboard\"\n"
            + "    android:imeSubtypeExtraValue=\"KeyboardLayoutSet=" + esc(variant) + ",AsciiCapable,EmojiCapable\" />\n";
    }

    private static byte[] buildDynamicAssetJson(LayoutSpec spec) {
        try {
            ExtractedRules rules = StudioRuleEngine.extractNormalizedRules(spec, null);
            if (rules.rules.isEmpty()) return null;
            JSONObject root = new JSONObject();
            root.put("reset_on_space", rules.resetOnSpace);
            root.put("reset_on_enter", rules.resetOnEnter);
            root.put("clear_mode_on_type", rules.clearModeOnType);
            JSONArray rArr = new JSONArray();
            for (CompiledRule cr : rules.rules) {
                JSONObject ro = new JSONObject();
                if (!cr.whenMode.isEmpty()) ro.put("when_mode", cr.whenMode);
                if (!cr.suffix.isEmpty()) ro.put("suffix", cr.suffix);
                if (!cr.suffixRegex.isEmpty()) ro.put("suffix_regex", cr.suffixRegex);
                ro.put("priority", cr.priority);
                if (cr.autoCase) ro.put("auto_case", true);
                JSONArray kArr = new JSONArray();
                for (RuleKeyOverride ov : cr.keys) {
                    JSONObject ko = new JSONObject();
                    if (ov.row >= 0 && ov.col >= 0) ko.put("view_id", "@id/gl_key_" + ov.row + "_" + ov.col);
                    else if (!ov.viewName.isEmpty()) ko.put("view_id", ov.viewName);
                    if (!ov.press.isEmpty()) ko.put("press", ov.press);
                    if (!ov.label.isEmpty()) ko.put("label", ov.label);
                    if (!ov.shiftPress.isEmpty()) ko.put("shift_press", ov.shiftPress);
                    if (!ov.shiftLabel.isEmpty()) ko.put("shift_label", ov.shiftLabel);
                    if (ov.popups != null) ko.put("popups", arrFrom(ov.popups));
                    if (ov.popupLabels != null) ko.put("popup_labels", arrFrom(ov.popupLabels));
                    if (ov.shiftPopups != null) ko.put("shift_popups", arrFrom(ov.shiftPopups));
                    if (ov.shiftPopupLabels != null) ko.put("shift_popup_labels", arrFrom(ov.shiftPopupLabels));
                    if (ov.replacePrefix) ko.put("replace_prefix", true);
                    kArr.put(ko);
                }
                ro.put("keys", kArr);
                rArr.put(ro);
            }
            root.put("rules", rArr);
            return root.toString(2).getBytes(StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static JSONArray arrFrom(String[] arr) {
        JSONArray ja = new JSONArray();
        for (String s : arr) ja.put(s);
        return ja;
    }

    private static void collectAllPopups(LayoutSpec spec, ExtractedRules extracted, List<String> out) {
        collectRowsPopups(spec.rows, out);
        if (spec.altPages != null) {
            for (List<List<KeySpec>> pRows : spec.altPages.values()) {
                collectRowsPopups(pRows, out);
            }
        }
        for (CompiledRule cr : extracted.rules) {
            for (RuleKeyOverride ov : cr.keys) {
                if (ov.popups != null) for (String s : ov.popups) out.add(s);
                if (ov.popupLabels != null) for (String s : ov.popupLabels) out.add(s);
                if (ov.shiftPopups != null) for (String s : ov.shiftPopups) out.add(s);
                if (ov.shiftPopupLabels != null) for (String s : ov.shiftPopupLabels) out.add(s);
            }
        }
    }

    private static void collectRowsPopups(List<List<KeySpec>> rows, List<String> out) {
        if (rows == null) return;
        for (List<KeySpec> row : rows) {
            for (KeySpec k : row) {
                if (k.popup != null) out.addAll(k.popup);
                if (k.popupLabels != null) out.addAll(k.popupLabels);
                if (k.shiftPopup != null) out.addAll(k.shiftPopup);
                if (k.shiftPopupLabels != null) out.addAll(k.shiftPopupLabels);
                if (k.capsPopup != null) out.addAll(k.capsPopup);
                if (k.capsPopupLabels != null) out.addAll(k.capsPopupLabels);
                if (k.states != null) {
                    for (StateLayerSpec st : k.states.values()) {
                        if (st == null) continue;
                        if (st.popup != null) out.addAll(st.popup);
                        if (st.popupLabels != null) out.addAll(st.popupLabels);
                    }
                }
            }
        }
    }

    private static String effectiveTrigger(KeySpec k) {
        if (k.modeToggle != null && !k.modeToggle.isEmpty()) return "@gl_mode:" + k.modeToggle;
        if (k.dynamicTrigger != null && !k.dynamicTrigger.isEmpty()) return k.dynamicTrigger;
        if (k.studioAction != null && !k.studioAction.isEmpty()) return k.studioAction;
        return null;
    }

    private static boolean detectHasShift(List<List<KeySpec>> rows) {
        for (List<KeySpec> r : rows) {
            for (KeySpec k : r) {
                if ("SHIFT".equals(k.special) || k.shiftChar != null || k.shiftPopup != null
                    || k.states.containsKey("SHIFT") || k.states.containsKey("SHIFTED")) return true;
            }
        }
        return false;
    }

    private static String formatWeight(double w) {
        if (Math.abs(w - Math.rint(w)) < 1e-6) return String.valueOf((long) Math.rint(w));
        return String.format(Locale.US, "%.2f", w).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static String sanitizeVariant(String v) {
        if (v == null || v.isEmpty()) return "custom_layout";
        return v.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
    }

    private static final java.util.regex.Pattern IF_ATTR_PATTERN =
        java.util.regex.Pattern.compile("([A-Za-z_][A-Za-z0-9_:-]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|(\\S+))");

    private static void appendIfAttributes(StringBuilder sb, String ifExpr) {
        if (ifExpr == null || ifExpr.trim().isEmpty()) return;
        java.util.regex.Matcher m = IF_ATTR_PATTERN.matcher(ifExpr);
        int matched = 0;
        while (m.find()) {
            String k = m.group(1);
            String v = m.group(2) != null ? m.group(2) : (m.group(3) != null ? m.group(3) : m.group(4));
            sb.append(' ').append(esc(k)).append("=\"").append(esc(v)).append("\"");
            matched++;
        }
        if (matched == 0) {
            sb.append(' ').append(esc(ifExpr.trim()));
        }
    }

    private static String resolveExplicitKeyCode(String explicitKc) {
        String t = explicitKc.trim();
        if (t.matches("-?\\d+")) {
            return t;
        }
        return StudioLayoutModel.STANDARD_KEYCODES.containsKey(explicitKc)
            ? StudioLayoutModel.STANDARD_KEYCODES.get(explicitKc) : explicitKc;
    }

    private static String normalizeBcp47(String tag) {
        String s = tag.trim().replace("_", "-");
        if ("en-UK".equalsIgnoreCase(s)) return "en-GB";
        String[] parts = s.split("-");
        StringBuilder sb = new StringBuilder();
        boolean afterSingleton = false;
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append('-');
            if (i == 0) {
                sb.append(p.toLowerCase(Locale.ROOT));
            } else if (afterSingleton) {
                sb.append(p.toLowerCase(Locale.ROOT));
                if (p.length() == 1) afterSingleton = true;
            } else if (p.length() == 1) {
                sb.append(p.toLowerCase(Locale.ROOT));
                afterSingleton = true;
            } else if (p.length() == 4 && p.matches("[A-Za-z]{4}")) {
                sb.append(Character.toUpperCase(p.charAt(0)))
                  .append(p.substring(1).toLowerCase(Locale.ROOT));
            } else if (p.length() == 2 && p.matches("[A-Za-z]{2}")) {
                sb.append(p.toUpperCase(Locale.ROOT));
            } else if (p.length() == 3 && p.matches("[0-9]{3}")) {
                sb.append(p);
            } else {
                sb.append(p.toLowerCase(Locale.ROOT));
            }
        }
        return sb.length() > 0 ? sb.toString() : "en-US";
    }

    private static String join(String sep, List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(items.get(i));
        }
        return sb.toString();
    }

    private static String firstNonEmpty(String a, String b, String c, String d) {
        if (a != null && !a.isEmpty()) return a;
        if (b != null && !b.isEmpty()) return b;
        if (c != null && !c.isEmpty()) return c;
        return d;
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private static String nonEmpty(String s, String fallback) {
        return (s != null && !s.isEmpty()) ? s : fallback;
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("\n", "&#10;")
            .replace("\r", "&#13;")
            .replace("\t", "&#9;");
    }

    private static String escAapt(String s) {
        String e = esc(s);
        if (e.startsWith("@") || e.startsWith("?")) return "\\" + e;
        return e;
    }
}
