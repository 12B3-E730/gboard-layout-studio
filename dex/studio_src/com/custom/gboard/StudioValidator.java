package com.custom.gboard;

import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class StudioValidator {
    private StudioValidator() {}

    public static final class ValidationResult {
        public final List<String> summary = new ArrayList<>();
        public final List<String> errors = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();

        public boolean isValid() {
            return errors.isEmpty();
        }
    }

    public static ValidationResult validate(LayoutSpec spec) {
        ValidationResult res = new ValidationResult();
        if (spec == null || spec.rows == null || spec.rows.isEmpty()) {
            res.errors.add("Layout must have at least one non-empty row in 'rows'.");
            return res;
        }
        if (!Float.isFinite(spec.candidateTextSizeRatio) || spec.candidateTextSizeRatio <= 0.0f) {
            res.errors.add("'candidate_text_size_ratio' must be a finite positive number.");
        }
        if (!Float.isFinite(spec.fontBaselineOffset)
            || spec.fontBaselineOffset < -20.0f
            || spec.fontBaselineOffset > 20.0f) {
            res.errors.add("'font_baseline_offset' must be a finite number between -20.0 and 20.0.");
        }
        if (spec.variant != null && !spec.variant.isEmpty() && !StudioTextUtils.isValidAsciiSlug(spec.variant)) {
            res.warnings.add("'variant' ('" + spec.variant + "') should contain only [a-z0-9_]. Suggested: '"
                + StudioTextUtils.sanitizeAsciiSlug(spec.variant) + "'.");
        }
        if (spec.name != null && !spec.name.isEmpty() && !StudioTextUtils.isValidAsciiSlug(spec.name)) {
            res.warnings.add("'name' ('" + spec.name + "') should contain only [a-z0-9_]. Suggested: '"
                + StudioTextUtils.sanitizeAsciiSlug(spec.name) + "'.");
        }
        if (spec.persistentStates != null && !spec.persistentStates.isEmpty()
            && !spec.persistentStates.equalsIgnoreCase("NONE")
            && !spec.persistentStates.equalsIgnoreCase("BASE")
            && (spec.persistentStatesPrefKey == null || spec.persistentStatesPrefKey.isEmpty())) {
            res.errors.add("'persistent_states_pref_key' is required when 'persistent_states' is set.");
        }

        Map<String, int[]> seenIds = new LinkedHashMap<>();
        for (int r = 0; r < spec.rows.size(); r++) {
            List<KeySpec> row = spec.rows.get(r);
            if (row == null || row.isEmpty()) {
                res.errors.add("Row " + (r + 1) + " is empty.");
                continue;
            }
            if (row.size() < 3) {
                res.warnings.add("Row " + (r + 1) + " has fewer than 3 keys (" + row.size() + "); desktop `glt.py validate` requires >= 3 keys per row.");
            }
            double totalWeight = 0.0;
            for (int c = 0; c < row.size(); c++) {
                KeySpec k = row.get(c);
                if (k == null) {
                    res.errors.add("Row " + (r + 1) + " Key " + (c + 1) + " is null.");
                    continue;
                }
                double w = k.effectiveWeight();
                if (!Double.isFinite(w) || w <= 0.0) {
                    res.errors.add("Row " + (r + 1) + " Key " + (c + 1) + ": weight must be a finite number > 0.");
                }
                totalWeight += w;
                if (k.id != null) {
                    String tid = k.id.trim();
                    if (tid.isEmpty()) {
                        res.errors.add("Row " + (r + 1) + " Key " + (c + 1) + ": 'id' must not be empty.");
                    } else if (seenIds.containsKey(tid)) {
                        int[] prev = seenIds.get(tid);
                        res.errors.add("Duplicate key id '" + tid + "' at Row " + (r + 1) + " Key " + (c + 1)
                            + " (already at Row " + (prev[0] + 1) + " Key " + (prev[1] + 1) + ").");
                    } else {
                        seenIds.put(tid, new int[] {r, c});
                    }
                }
                if (k.spacer && (k.dynamicSpec != null || (k.modeToggle != null && !k.modeToggle.isEmpty()))) {
                    res.errors.add("Spacer at Row " + (r + 1) + " Key " + (c + 1) + " cannot define 'dynamic' or 'mode_toggle'.");
                }
                if (k.special != null && !k.special.isEmpty() && !StudioLayoutModel.SPECIAL_CONFIGS.containsKey(k.special)) {
                    res.errors.add("Row " + (r + 1) + " Key " + (c + 1) + ": unknown special '" + k.special + "'.");
                }
                if (k.popupLabels != null && !k.popup.isEmpty() && k.popupLabels.size() != k.popup.size()) {
                    res.warnings.add("Row " + (r + 1) + " Key " + (c + 1) + ": popup_labels count differs from popup count.");
                }
                if (k.gestures.containsKey("long_press") && !k.popup.isEmpty()) {
                    res.warnings.add("Row " + (r + 1) + " Key " + (c + 1) + ": 'long_press' gesture overrides 'popup'.");
                }
            }
            res.summary.add(String.format(Locale.US, "Row %d: %d keys, weight=%.2f", r + 1, row.size(), totalWeight));
        }

        if (spec.altPages != null) {
            for (Map.Entry<String, List<List<KeySpec>>> en : spec.altPages.entrySet()) {
                String pName = en.getKey();
                if (pName == null || pName.trim().isEmpty()) {
                    res.errors.add("alt_pages contains an empty page name.");
                }
                List<List<KeySpec>> pRows = en.getValue();
                if (pRows == null || pRows.size() != spec.rows.size()) {
                    res.errors.add("alt_pages['" + pName + "'] row count must match 'rows' (" + spec.rows.size() + ").");
                } else {
                    for (int r = 0; r < spec.rows.size(); r++) {
                        List<KeySpec> baseRow = spec.rows.get(r);
                        List<KeySpec> altRow = pRows.get(r);
                        if (baseRow == null) continue;
                        if (altRow == null || altRow.size() != baseRow.size()) {
                            res.errors.add("alt_pages['" + pName + "'] row " + (r + 1) + " key count must match base row (" + baseRow.size() + ").");
                            continue;
                        }
                        for (int c = 0; c < altRow.size(); c++) {
                            KeySpec ak = altRow.get(c);
                            if (ak == null) {
                                res.errors.add("alt_pages['" + pName + "'] row " + (r + 1) + " key " + (c + 1) + " is null.");
                                continue;
                            }
                            double aw = ak.effectiveWeight();
                            if (!Double.isFinite(aw) || aw <= 0.0) {
                                res.errors.add("alt_pages['" + pName + "'] row " + (r + 1) + " key " + (c + 1) + ": weight must be a finite number > 0.");
                            }
                            if (ak.special != null && !ak.special.isEmpty() && !StudioLayoutModel.SPECIAL_CONFIGS.containsKey(ak.special)) {
                                res.errors.add("alt_pages['" + pName + "'] row " + (r + 1) + " key " + (c + 1) + ": unknown special '" + ak.special + "'.");
                            }
                        }
                    }
                }
            }
        }

        if (spec.conditions != null) {
            for (int i = 0; i < spec.conditions.size(); i++) {
                StudioLayoutModel.ConditionSpec cs = spec.conditions.get(i);
                if (cs == null) {
                    res.errors.add("conditions[" + i + "] is null.");
                    continue;
                }
                if (cs.scaling != null && (!Double.isFinite(cs.scaling) || cs.scaling <= 0.0)) {
                    res.errors.add("conditions[" + i + "].scaling must be a finite number > 0.");
                }
                if (cs.rows != null) {
                    if (cs.rows.length() == 0) {
                        res.errors.add("conditions[" + i + "].rows must not be empty.");
                    } else {
                        for (int r = 0; r < cs.rows.length(); r++) {
                            org.json.JSONArray cRow = cs.rows.optJSONArray(r);
                            if (cRow == null || cRow.length() == 0) {
                                res.errors.add("conditions[" + i + "].rows[" + r + "] must be a non-empty array.");
                                continue;
                            }
                            for (int c = 0; c < cRow.length(); c++) {
                                org.json.JSONObject ko = cRow.optJSONObject(c);
                                if (ko == null) {
                                    res.errors.add("conditions[" + i + "].rows[" + r + "][" + c + "] must be an object.");
                                    continue;
                                }
                                KeySpec ck = StudioJsonCodec.parseKey(ko);
                                double cw = ck.effectiveWeight();
                                if (!Double.isFinite(cw) || cw <= 0.0) {
                                    res.errors.add("conditions[" + i + "].rows[" + r + "][" + c + "]: weight must be a finite number > 0.");
                                }
                                if (ck.special != null && !ck.special.isEmpty() && !StudioLayoutModel.SPECIAL_CONFIGS.containsKey(ck.special)) {
                                    res.errors.add("conditions[" + i + "].rows[" + r + "][" + c + "]: unknown special '" + ck.special + "'.");
                                }
                            }
                        }
                    }
                }
            }
        }

        // Validate dynamic rule extraction and target resolution
        List<String> dynErrors = new ArrayList<>();
        StudioRuleEngine.extractNormalizedRules(spec, dynErrors);
        res.errors.addAll(dynErrors);
        return res;
    }
}
