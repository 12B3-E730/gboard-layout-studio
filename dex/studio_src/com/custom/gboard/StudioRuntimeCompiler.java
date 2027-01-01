package com.custom.gboard;

import android.content.Context;
import android.content.res.Configuration;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import com.custom.gboard.StudioLayoutModel.ConditionSpec;
import com.custom.gboard.StudioLayoutModel.GestureMeta;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioLayoutModel.MotionHandlerSpec;
import com.custom.gboard.StudioLayoutModel.SpecialConfig;
import com.custom.gboard.StudioLayoutModel.StateLayerSpec;
import com.google.android.libraries.inputmethod.metadata.ActionDef;
import com.google.android.libraries.inputmethod.metadata.KeyMappingDef;
import com.google.android.libraries.inputmethod.metadata.KeyboardDef;
import com.google.android.libraries.inputmethod.metadata.KeyboardViewDef;
import com.google.android.libraries.inputmethod.metadata.SoftKeyDef;
import com.google.android.libraries.inputmethod.widgets.SoftKeyView;
import com.google.android.libraries.inputmethod.widgets.SoftKeyboardView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class StudioRuntimeCompiler {

    public static final class CompiledRuntime {
        public final LayoutSpec spec;
        public final KeyboardDef keyboardDef;
        public final KeyMappingDef baseMapping;
        public final int bodyViewId;
        public final List<List<KeySpec>> effectiveRows;
        public final int[][] coordToViewId;
        public final String[][] coordRoles;
        public final boolean[][] slotUsedAsRealKey;
        public final boolean hasBottomRow;
        public final double keyWidthScaling;
        public final StudioRuleEngine.ExtractedRules extractedRules;
        public final StudioRuleEngine ruleEngine;

        CompiledRuntime(
            LayoutSpec spec,
            KeyboardDef keyboardDef,
            KeyMappingDef baseMapping,
            int bodyViewId,
            List<List<KeySpec>> effectiveRows,
            int[][] coordToViewId,
            String[][] coordRoles,
            boolean[][] slotUsedAsRealKey,
            boolean hasBottomRow,
            double keyWidthScaling,
            StudioRuleEngine.ExtractedRules extractedRules,
            StudioRuleEngine ruleEngine
        ) {
            this.spec = spec;
            this.keyboardDef = keyboardDef;
            this.baseMapping = baseMapping;
            this.bodyViewId = bodyViewId;
            this.effectiveRows = effectiveRows;
            this.coordToViewId = coordToViewId;
            this.coordRoles = coordRoles;
            this.slotUsedAsRealKey = slotUsedAsRealKey;
            this.hasBottomRow = hasBottomRow;
            this.keyWidthScaling = keyWidthScaling;
            this.extractedRules = extractedRules;
            this.ruleEngine = ruleEngine;
        }
    }

    private static final class TemplateRefs {
        SoftKeyDef enterDefault;
        final List<long[]> enterActionStates = new ArrayList<>();
        final List<SoftKeyDef> enterActionDefs = new ArrayList<>();
        SoftKeyDef shiftOff;
        SoftKeyDef shiftOn;
        SoftKeyDef shiftCaps;
        SoftKeyDef globe;
        int rectPopupLayoutId;
        int flickPopupCrossLayoutId;
        int flickPopupLabelLayoutId;
        int flickPopupSlideUpLayoutId;
    }

    private static final class LayerResolved {
        final String charVal;
        final String keycode;
        final List<String> popups;
        final String label;
        final String intention;
        final List<String> popupLabels;
        final String popupKeycode;
        final Object popupIntention;

        LayerResolved(
            String charVal, String keycode, List<String> popups, String label,
            String intention, List<String> popupLabels, String popupKeycode, Object popupIntention
        ) {
            this.charVal = charVal;
            this.keycode = keycode;
            this.popups = popups;
            this.label = label;
            this.intention = intention;
            this.popupLabels = popupLabels;
            this.popupKeycode = popupKeycode;
            this.popupIntention = popupIntention;
        }

        boolean sameAs(LayerResolved o) {
            if (o == null) return false;
            return eq(charVal, o.charVal)
                && eq(keycode, o.keycode)
                && eq(label, o.label)
                && eq(intention, o.intention)
                && eq(popupKeycode, o.popupKeycode)
                && eqList(popups, o.popups)
                && eqList(popupLabels, o.popupLabels)
                && eq(String.valueOf(popupIntention), String.valueOf(o.popupIntention));
        }

        private static boolean eq(String a, String b) {
            if (a == null) return b == null;
            return a.equals(b);
        }

        private static boolean eqList(List<String> a, List<String> b) {
            if (a == null || a.isEmpty()) return b == null || b.isEmpty();
            return a.equals(b);
        }
    }

    private StudioRuntimeCompiler() {}

    public static CompiledRuntime compile(Context ctx, LayoutSpec spec, KeyboardDef fallbackDef, int targetBodyViewId) {
        StudioThemeTokens tokens = StudioThemeTokens.get(ctx);
        KeyboardViewDef tplBodyView = GboardBridge.findBodyViewDef(fallbackDef);
        TemplateRefs tpl = extractTemplates(tplBodyView, tokens);

        List<List<KeySpec>> effectiveRows = LayoutSpec.cloneRows(spec.rows);
        double scaling = 1.0;
        if (spec.conditions != null && !spec.conditions.isEmpty()) {
            Configuration cfg = ctx.getResources().getConfiguration();
            for (ConditionSpec cs : spec.conditions) {
                if (matchesCondition(cfg, cs.ifExpr)) {
                    if (cs.scaling != null && cs.scaling > 0.0) {
                        scaling = cs.scaling;
                    }
                    if (cs.rows != null && cs.rows.length() > 0) {
                        effectiveRows = StudioJsonCodec.parseRowsArray(cs.rows);
                    }
                }
            }
        }

        LayoutSpec effectiveSpec = spec.copy();
        effectiveSpec.rows = effectiveRows;
        boolean suppressDecoding = effectiveSpec.suppressAutocorrect || effectiveSpec.suppressSuggestions;
        StudioRuleEngine.ExtractedRules extracted = StudioRuleEngine.extractNormalizedRules(effectiveSpec, null);
        StudioRuleEngine ruleEngine = new StudioRuleEngine(extracted);
        if (suppressDecoding) {
            ruleEngine.setSuppressAutocorrect(true);
        }

        boolean hasBottomRow = detectBottomRow(effectiveRows, effectiveSpec);
        int rowCount = effectiveRows.size();
        int[][] coordToViewId = new int[rowCount][];
        String[][] coordRoles = new String[rowCount][];
        boolean[][] slotUsedAsRealKey = new boolean[rowCount][];
        int keySlot = 0;
        int maxKeySlots = tokens.keyIds != null ? tokens.keyIds.length : 0;
        for (int r = 0; r < rowCount; r++) {
            List<KeySpec> row = effectiveRows.get(r);
            boolean isBottom = hasBottomRow && (r == rowCount - 1);
            coordToViewId[r] = new int[row.size()];
            coordRoles[r] = new String[row.size()];
            slotUsedAsRealKey[r] = new boolean[row.size()];
            for (int c = 0; c < row.size(); c++) {
                if (maxKeySlots > 0 && keySlot >= maxKeySlots) {
                    android.util.Log.w("GboardStudio",
                        "Layout '" + (effectiveSpec.name != null ? effectiveSpec.name : effectiveSpec.studioId)
                        + "' exceeds reserved key ID pool (" + maxKeySlots + "); using generated view ID");
                }
                coordToViewId[r][c] = tokens.getKeyId(keySlot++);
                coordRoles[r][c] = classifyKeyRole(row.get(c), isBottom);
                slotUsedAsRealKey[r][c] = !row.get(c).spacer;
            }
        }
        if (spec.altPages != null && !spec.altPages.isEmpty()) {
            for (Map.Entry<String, List<List<KeySpec>>> en : spec.altPages.entrySet()) {
                long[] subStates = parseStateList(en.getKey());
                if (subStates.length == 0) continue;
                List<List<KeySpec>> pRows = en.getValue();
                if (pRows == null) continue;
                for (int r = 0; r < pRows.size() && r < slotUsedAsRealKey.length; r++) {
                    List<KeySpec> prow = pRows.get(r);
                    if (prow == null) continue;
                    for (int c = 0; c < prow.size() && c < slotUsedAsRealKey[r].length; c++) {
                        KeySpec pKey = prow.get(c);
                        if (pKey != null && !pKey.spacer) {
                            slotUsedAsRealKey[r][c] = true;
                        }
                    }
                }
            }
        }
        ruleEngine.bindViewIds(coordToViewId, ctx);

        long shiftBit = orDefault(GboardBridge.parseKeyboardState("SHIFT"), 0x1L);
        long capsBit = orDefault(GboardBridge.parseKeyboardState("CAPS"), 0x20000000000L);
        long[] shiftCapsLockStates = parseStateList("SHIFT_LOCK,CAPS_LOCK");
        long altBit = GboardBridge.parseKeyboardState("ALT");
        long[] shiftedStates = (shiftBit != 0L && capsBit != 0L && shiftBit != capsBit)
            ? new long[] {shiftBit, capsBit}
            : new long[] {shiftBit};

        boolean layoutHasShift = detectLayoutHasShift(effectiveRows);
        Object mappingBuilder = GboardBridge.createKeyMappingBuilder();

        int dynLblId = resolveDynamicLabelId(ctx, tokens);
        ruleEngine.setDefaults(dynLblId, tpl.rectPopupLayoutId);
        int dynLayId = tokens.dynamicLabelLayoutId != 0 ? tokens.dynamicLabelLayoutId : tokens.qwertyLabelLayoutId;

        for (int r = 0; r < rowCount; r++) {
            List<KeySpec> row = effectiveRows.get(r);
            for (int c = 0; c < row.size(); c++) {
                KeySpec key = row.get(c);
                int viewId = coordToViewId[r][c];
                String coord = r + "," + c;
                if (key.spacer) {
                    continue;
                }
                if (key.special != null && StudioLayoutModel.SPECIAL_CONFIGS.containsKey(key.special)) {
                    emitSpecialMappings(ctx, mappingBuilder, viewId, key, tpl, tokens, shiftedStates, shiftCapsLockStates);
                    continue;
                }
                emitCharWithStateLayers(
                    ctx, mappingBuilder, viewId, key, spec,
                    extracted.targetCoords.contains(coord),
                    extracted.multiPopupCoords.contains(coord),
                    extracted.popupCoords.contains(coord),
                    layoutHasShift, 0L,
                    shiftBit, capsBit, altBit, shiftedStates,
                    dynLayId, dynLblId, tpl, tokens, suppressDecoding
                );
            }
        }

        // Secondary sub-category pages ("SUB_CATEGORY_2", ...)
        if (spec.altPages != null && !spec.altPages.isEmpty()) {
            for (Map.Entry<String, List<List<KeySpec>>> en : spec.altPages.entrySet()) {
                long[] subStates = parseStateList(en.getKey());
                if (subStates.length == 0) continue;
                List<List<KeySpec>> pRows = en.getValue();
                boolean pageHasShift = detectLayoutHasShift(pRows);
                for (int r = 0; r < pRows.size() && r < coordToViewId.length; r++) {
                    List<KeySpec> prow = pRows.get(r);
                    for (int c = 0; c < prow.size() && c < coordToViewId[r].length; c++) {
                        KeySpec pKey = prow.get(c);
                        int vid = coordToViewId[r][c];
                        if (pKey.spacer) {
                            continue;
                        } else if (pKey.special != null && StudioLayoutModel.SPECIAL_CONFIGS.containsKey(pKey.special)) {
                            for (long basePageMask : subStates) {
                                long[] pageShiftedStates = (shiftBit != 0L && capsBit != 0L && shiftBit != capsBit)
                                    ? new long[] {basePageMask | shiftBit, basePageMask | capsBit}
                                    : new long[] {basePageMask | shiftBit};
                                emitSpecialMappings(ctx, mappingBuilder, vid, pKey, tpl, tokens, pageShiftedStates, shiftCapsLockStates, basePageMask);
                            }
                        } else {
                            for (long basePageMask : subStates) {
                                long[] pageShiftedStates = (shiftBit != 0L && capsBit != 0L && shiftBit != capsBit)
                                    ? new long[] {basePageMask | shiftBit, basePageMask | capsBit}
                                    : new long[] {basePageMask | shiftBit};
                                emitCharWithStateLayers(
                                    ctx, mappingBuilder, vid, pKey, spec,
                                    false, false, false,
                                    pageHasShift, basePageMask,
                                    shiftBit, capsBit, altBit,
                                    pageShiftedStates,
                                    dynLayId, dynLblId, tpl, tokens, suppressDecoding
                                );
                            }
                        }
                    }
                }
            }
        }

        int fallbackBodyId = (tokens != null && tokens.softkeyLabelViewId != 0)
            ? tokens.softkeyLabelViewId
            : 0x7f0b0213;
        int defBodyId = (tokens != null && tokens.defaultBodyViewId != 0)
            ? tokens.defaultBodyViewId
            : (tplBodyView != null && tplBodyView.b != 0 ? tplBodyView.b : fallbackBodyId);
        int resolvedTargetId = targetBodyViewId != 0 ? targetBodyViewId : defBodyId;

        KeyMappingDef baseMapping = GboardBridge.finishKeyMapping(mappingBuilder);
        KeyboardViewDef.MotionEventHandlerInfo[] handlers = chooseMotionHandlers(tplBodyView, spec);
        String rawKbClass = (spec.keyboardClass != null && !spec.keyboardClass.isEmpty())
            ? spec.keyboardClass : "com.custom.gboard.CustomStudioPrimeKeyboard";
        boolean isJa = rawKbClass.contains("Japanese")
            || (fallbackDef != null && fallbackDef.f != null && fallbackDef.f.contains("Japanese"));
        String kbClass;
        if (isJa) {
            kbClass = "com.custom.gboard.CustomStudioJapanesePrimeKeyboard";
        } else if (rawKbClass.contains("NumberMode")) {
            kbClass = "com.custom.gboard.CustomStudioNumberModePrimeKeyboard";
        } else if (rawKbClass.contains("LatinPrimeKeyboard") || rawKbClass.contains("CustomStudio")) {
            kbClass = "com.custom.gboard.CustomStudioPrimeKeyboard";
        } else {
            kbClass = rawKbClass;
        }
        int targetBodyLayId = (isJa && tokens.jaBodyLayoutId != 0) ? tokens.jaBodyLayoutId : tokens.bodyLayoutId;

        KeyboardViewDef newBodyView = GboardBridge.cloneBodyViewDef(
            tplBodyView, resolvedTargetId, targetBodyLayId, baseMapping, handlers
        );
        KeyboardViewDef defaultBodyView = (defBodyId != 0 && defBodyId != resolvedTargetId)
            ? GboardBridge.cloneBodyViewDef(tplBodyView, defBodyId, targetBodyLayId, baseMapping, handlers)
            : newBodyView;

        KeyboardViewDef[] views = replaceOrAddBodyViews(
            fallbackDef != null ? fallbackDef.q : null,
            newBodyView,
            defaultBodyView,
            tplBodyView,
            targetBodyLayId,
            baseMapping,
            handlers
        );
        long initialSt = parseStateMask(spec.initialStates != null ? spec.initialStates : "LOCK_KEYBOARD");
        long sessionSt = parseStateMask(spec.sessionStates != null ? spec.sessionStates : "CAPS_LOCK");
        long persistSt = parseStateMask(spec.persistentStates);

        KeyboardDef newKbDef = GboardBridge.buildKeyboardDef(
            fallbackDef,
            kbClass,
            initialSt,
            spec.candidateTextSizeRatio > 0.0f ? spec.candidateTextSizeRatio : 1.0f,
            persistSt,
            spec.persistentStatesPrefKey,
            sessionSt,
            views
        );

        return new CompiledRuntime(
            effectiveSpec, newKbDef, baseMapping, resolvedTargetId, effectiveRows,
            coordToViewId, coordRoles, slotUsedAsRealKey, hasBottomRow, scaling, extracted, ruleEngine
        );
    }

    public static void populateBodyView(Context ctx, SoftKeyboardView skv, CompiledRuntime runtime, StudioThemeTokens tokens) {
        if (skv == null || runtime == null || tokens == null) return;
        skv.F.clear();

        View inputAreaView = skv.findViewById(tokens.inputAreaId);
        if (!(inputAreaView instanceof ViewGroup)) return;
        ViewGroup inputArea = (ViewGroup) inputAreaView;
        inputArea.removeAllViews();

        ViewGroup outerLl = (inputArea.getParent() instanceof LinearLayout) ? (ViewGroup) inputArea.getParent() : null;
        if (outerLl != null) {
            for (int i = outerLl.getChildCount() - 1; i >= 0; i--) {
                View ch = outerLl.getChildAt(i);
                if (ch != inputArea) {
                    outerLl.removeViewAt(i);
                }
            }
        }

        LayoutInflater inflater = LayoutInflater.from(skv.getContext());
        int rowCount = runtime.effectiveRows.size();
        int upperRows = runtime.hasBottomRow ? (rowCount - 1) : rowCount;

        if (outerLl != null) {
            LinearLayout outerLinear = (LinearLayout) outerLl;
            for (int r = 0; r < upperRows; r++) {
                LinearLayout rowView = inflateRow(inflater, tokens.rowUpperLayoutId, inputArea);
                populateRowKeys(inflater, rowView, skv, runtime, tokens, r, false);
                inputArea.addView(rowView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
            }
            if (inputArea instanceof LinearLayout && upperRows > 0) {
                LinearLayout iaLl = (LinearLayout) inputArea;
                if (iaLl.getOrientation() == LinearLayout.VERTICAL) {
                    iaLl.setWeightSum((float) upperRows);
                }
            }
            if (runtime.hasBottomRow && rowCount > 0) {
                int bottomIdx = rowCount - 1;
                LinearLayout bottomRow = inflateRow(inflater, tokens.rowBottomLayoutId, outerLl);
                bottomRow.setBaselineAligned(false);
                populateRowKeys(inflater, bottomRow, skv, runtime, tokens, bottomIdx, true);
                outerLl.addView(bottomRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
                if (outerLinear.getOrientation() == LinearLayout.VERTICAL && upperRows > 0) {
                    ViewGroup.LayoutParams iaLp = inputArea.getLayoutParams();
                    if (iaLp instanceof LinearLayout.LayoutParams) {
                        LinearLayout.LayoutParams lIaLp = (LinearLayout.LayoutParams) iaLp;
                        lIaLp.height = 0;
                        lIaLp.weight = (float) upperRows;
                        inputArea.setLayoutParams(lIaLp);
                    }
                    outerLinear.setWeightSum((float) (upperRows + 1));
                }
            } else if (outerLinear.getOrientation() == LinearLayout.VERTICAL && rowCount > 0) {
                ViewGroup.LayoutParams iaLp = inputArea.getLayoutParams();
                if (iaLp instanceof LinearLayout.LayoutParams) {
                    LinearLayout.LayoutParams lIaLp = (LinearLayout.LayoutParams) iaLp;
                    lIaLp.height = 0;
                    lIaLp.weight = 1.0f;
                    inputArea.setLayoutParams(lIaLp);
                }
                outerLinear.setWeightSum(1.0f);
            }
        } else {
            // Non-LinearLayout parent (e.g. Japanese MotionLayoutWorkaround constraining @id/input_area):
            // keep sibling views (MonolithicCandidatesRecyclerView) untouched and nest rows cleanly inside @id/input_area.
            for (int r = 0; r < upperRows; r++) {
                LinearLayout rowView = inflateRow(inflater, tokens.rowUpperLayoutId, inputArea);
                populateRowKeys(inflater, rowView, skv, runtime, tokens, r, false);
                inputArea.addView(rowView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
            }
            if (runtime.hasBottomRow && rowCount > 0) {
                int bottomIdx = rowCount - 1;
                LinearLayout bottomRow = inflateRow(inflater, tokens.rowBottomLayoutId, inputArea);
                bottomRow.setBaselineAligned(false);
                populateRowKeys(inflater, bottomRow, skv, runtime, tokens, bottomIdx, true);
                inputArea.addView(bottomRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
            }
            if (inputArea instanceof LinearLayout && rowCount > 0) {
                LinearLayout iaLl = (LinearLayout) inputArea;
                if (iaLl.getOrientation() == LinearLayout.VERTICAL) {
                    iaLl.setWeightSum((float) rowCount);
                }
            }
        }
        GboardBridge.syncSoftKeyboardRatio(skv);
    }

    private static LinearLayout inflateRow(LayoutInflater inflater, int layoutId, ViewGroup parent) {
        if (layoutId != 0) {
            try {
                View v = inflater.inflate(layoutId, parent, false);
                if (v instanceof LinearLayout) return (LinearLayout) v;
            } catch (Throwable ignored) {}
        }
        LinearLayout ll = new LinearLayout(parent.getContext());
        ll.setOrientation(LinearLayout.HORIZONTAL);
        ll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
        return ll;
    }

    private static void populateRowKeys(
        LayoutInflater inflater,
        LinearLayout rowView,
        SoftKeyboardView skv,
        CompiledRuntime runtime,
        StudioThemeTokens tokens,
        int r,
        boolean isBottom
    ) {
        List<KeySpec> row = runtime.effectiveRows.get(r);
        for (int c = 0; c < row.size(); c++) {
            KeySpec k = row.get(c);
            int vid = runtime.coordToViewId[r][c];
            String role = runtime.coordRoles[r][c];
            float weight = (float) (k.effectiveWeight() * (isBottom ? 1.0 : runtime.keyWidthScaling));

            if (k.spacer) {
                boolean usedAsReal = runtime.slotUsedAsRealKey != null
                    && r < runtime.slotUsedAsRealKey.length
                    && c < runtime.slotUsedAsRealKey[r].length
                    && runtime.slotUsedAsRealKey[r][c];
                if (!usedAsReal) {
                    View spacerView = new View(rowView.getContext());
                    spacerView.setVisibility(View.INVISIBLE);
                    spacerView.setClickable(false);
                    spacerView.setFocusable(false);
                    spacerView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    spacerView.setBackground(null);
                    rowView.addView(spacerView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight));
                    continue;
                }
            }

            int keyLayoutId = tokens.getRoleKeyLayoutId(role);

            SoftKeyView keyView = null;
            if (keyLayoutId != 0) {
                try {
                    View inflated = inflater.inflate(keyLayoutId, rowView, false);
                    if (inflated instanceof SoftKeyView) {
                        keyView = (SoftKeyView) inflated;
                    }
                } catch (Throwable ignored) {}
            }
            if (keyView == null) {
                keyView = new SoftKeyView(rowView.getContext());
            }
            keyView.setId(vid);

            ViewGroup.LayoutParams rawLp = keyView.getLayoutParams();
            LinearLayout.LayoutParams lp;
            if (rawLp instanceof LinearLayout.LayoutParams) {
                lp = (LinearLayout.LayoutParams) rawLp;
            } else if (rawLp instanceof ViewGroup.MarginLayoutParams) {
                lp = new LinearLayout.LayoutParams((ViewGroup.MarginLayoutParams) rawLp);
            } else {
                lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT);
            }
            lp.width = 0;
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.weight = weight;

            if (k.spacer) {
                keyView.setVisibility(View.INVISIBLE);
                keyView.setClickable(false);
                keyView.setFocusable(false);
                try {
                    java.lang.reflect.Field initVisField = SoftKeyView.class.getDeclaredField("l");
                    initVisField.setAccessible(true);
                    initVisField.setInt(keyView, View.INVISIBLE);
                } catch (Throwable ignored) {}
            }
            rowView.addView(keyView, lp);
            GboardBridge.attachSoftKeyView(skv, keyView, vid);
        }
        double sumFactor = (isBottom || runtime.keyWidthScaling <= 1.0) ? 1.0 : runtime.keyWidthScaling;
        float weightSum = 0f;
        for (int c = 0; c < row.size(); c++) {
            float w = (float) (row.get(c).effectiveWeight() * sumFactor);
            if (w > 0f) weightSum += w;
        }
        if (weightSum > 0f) {
            rowView.setWeightSum(weightSum);
        }
    }

    private static TemplateRefs extractTemplates(KeyboardViewDef tplBodyView, StudioThemeTokens tokens) {
        TemplateRefs tpl = new TemplateRefs();
        if (tplBodyView == null || tplBodyView.i == null) return tpl;
        KeyMappingDef km = tplBodyView.i;

        if (tokens.tplEnterId != 0) {
            tpl.enterDefault = GboardBridge.getMappingSoftKey(km, tokens.tplEnterId, 0L);
            long[] states = GboardBridge.getMappingEntryStates(km, tokens.tplEnterId);
            if (states != null) {
                for (long st : states) {
                    if (st == 0L) continue;
                    SoftKeyDef sd = GboardBridge.getMappingSoftKey(km, tokens.tplEnterId, st);
                    if (sd != null) {
                        tpl.enterActionStates.add(new long[] {st});
                        tpl.enterActionDefs.add(sd);
                    }
                }
            }
        }
        if (tokens.tplShiftId != 0) {
            long sh = orDefault(GboardBridge.parseKeyboardState("SHIFT"), 0x1L);
            long ca = orDefault(GboardBridge.parseKeyboardState("CAPS"), 0x20000000000L);
            long shLock = GboardBridge.parseKeyboardState("SHIFT_LOCK");
            long capsLock = GboardBridge.parseKeyboardState("CAPS_LOCK");
            tpl.shiftOff = GboardBridge.getMappingSoftKey(km, tokens.tplShiftId, 0L);
            tpl.shiftOn = GboardBridge.getMappingSoftKey(km, tokens.tplShiftId, sh);
            if (tpl.shiftOn == null) tpl.shiftOn = GboardBridge.getMappingSoftKey(km, tokens.tplShiftId, ca);
            if (shLock != 0L) tpl.shiftCaps = GboardBridge.getMappingSoftKey(km, tokens.tplShiftId, shLock);
            if (tpl.shiftCaps == null && capsLock != 0L) tpl.shiftCaps = GboardBridge.getMappingSoftKey(km, tokens.tplShiftId, capsLock);
            if (tpl.shiftCaps == null) {
                long[] stList = GboardBridge.getMappingEntryStates(km, tokens.tplShiftId);
                if (stList != null) {
                    for (long st : stList) {
                        if (st != 0L && st != sh && st != ca) {
                            tpl.shiftCaps = GboardBridge.getMappingSoftKey(km, tokens.tplShiftId, st);
                            if (tpl.shiftCaps != null) break;
                        }
                    }
                }
            }
        }
        if (tokens.tplGlobeId != 0) {
            tpl.globe = GboardBridge.getMappingSoftKey(km, tokens.tplGlobeId, 0L);
        }
        if (tokens.tplRectLpId != 0) {
            SoftKeyDef rectSk = GboardBridge.getMappingSoftKey(km, tokens.tplRectLpId, 0L);
            if (rectSk != null) {
                ActionDef[] acts = GboardBridge.getSoftKeyActions(rectSk);
                if (acts != null) {
                    for (ActionDef a : acts) {
                        int pl = GboardBridge.getActionPopupLayoutId(a);
                        if (pl != 0) {
                            tpl.rectPopupLayoutId = pl;
                            break;
                        }
                    }
                }
            }
        }
        if (tpl.rectPopupLayoutId == 0) {
            tpl.rectPopupLayoutId = tokens.rectPopupLayoutId;
        }
        if (tokens != null) {
            tpl.flickPopupCrossLayoutId = tokens.flickPopupCrossLayoutId;
            tpl.flickPopupLabelLayoutId = tokens.flickPopupLabelLayoutId;
            tpl.flickPopupSlideUpLayoutId = tokens.flickPopupSlideUpLayoutId;
        }
        return tpl;
    }

    private static void emitSpecialMappings(
        Context ctx,
        Object mappingBuilder,
        int viewId,
        KeySpec key,
        TemplateRefs tpl,
        StudioThemeTokens tokens,
        long[] shiftedStates,
        long[] shiftCapsLockStates
    ) {
        emitSpecialMappings(ctx, mappingBuilder, viewId, key, tpl, tokens, shiftedStates, shiftCapsLockStates, 0L);
    }

    private static void emitSpecialMappings(
        Context ctx,
        Object mappingBuilder,
        int viewId,
        KeySpec key,
        TemplateRefs tpl,
        StudioThemeTokens tokens,
        long[] shiftedStates,
        long[] shiftCapsLockStates,
        long baseStateMask
    ) {
        String sp = key.special;
        boolean hasCustomAppearance = (key.label != null && !key.label.isEmpty())
            || (key.icon != null && !key.icon.isEmpty());

        if ("ENTER".equals(sp) && !hasCustomAppearance && key.gestures.isEmpty() && key.keycode == null && tpl.enterDefault != null) {
            GboardBridge.addKeyMapping(mappingBuilder, viewId, tpl.enterDefault, new long[] {baseStateMask});
            for (int i = 0; i < tpl.enterActionStates.size(); i++) {
                GboardBridge.addKeyMapping(mappingBuilder, viewId, tpl.enterActionDefs.get(i), orMask(tpl.enterActionStates.get(i), baseStateMask));
            }
            return;
        }

        if ("SHIFT".equals(sp) && !hasCustomAppearance && key.keycode == null && tpl.shiftOff != null) {
            SoftKeyDef offSk = mergeTemplateWithGestures(ctx, viewId, key, tpl.shiftOff, tpl, false);
            GboardBridge.addKeyMapping(mappingBuilder, viewId, offSk, new long[] {baseStateMask});

            if (tpl.shiftOn != null && shiftedStates.length > 0) {
                SoftKeyDef onSk = mergeTemplateWithGestures(ctx, viewId, key, tpl.shiftOn, tpl, false);
                GboardBridge.addKeyMapping(mappingBuilder, viewId, onSk, shiftedStates);
            }
            if (tpl.shiftCaps != null && shiftCapsLockStates.length > 0) {
                SoftKeyDef capsSk = mergeTemplateWithGestures(ctx, viewId, key, tpl.shiftCaps, tpl, true);
                GboardBridge.addKeyMapping(mappingBuilder, viewId, capsSk, orMask(shiftCapsLockStates, baseStateMask));
            }
            return;
        }

        SoftKeyDef baseSpecial = buildSpecialSingleDef(ctx, viewId, key, tpl, tokens, true);
        GboardBridge.addKeyMapping(mappingBuilder, viewId, baseSpecial, new long[] {baseStateMask});

        if ("ENTER".equals(sp) && !tpl.enterActionStates.isEmpty() && !hasCustomAppearance && key.keycode == null) {
            for (int i = 0; i < tpl.enterActionStates.size(); i++) {
                GboardBridge.addKeyMapping(mappingBuilder, viewId, tpl.enterActionDefs.get(i), orMask(tpl.enterActionStates.get(i), baseStateMask));
            }
        }
    }

    private static long[] orMask(long[] states, long baseMask) {
        if (baseMask == 0L) return states;
        long[] out = new long[states.length];
        for (int i = 0; i < states.length; i++) out[i] = states[i] | baseMask;
        return out;
    }

    private static SoftKeyDef mergeTemplateWithGestures(
        Context ctx,
        int viewId,
        KeySpec key,
        SoftKeyDef template,
        TemplateRefs tpl,
        boolean capsLockPress
    ) {
        SpecialConfig cfg = StudioLayoutModel.SPECIAL_CONFIGS.get(key.special);
        List<ActionDef> acts = new ArrayList<>();
        ActionDef[] tplActs = GboardBridge.getSoftKeyActions(template);
        Set<String> present = new HashSet<>();

        // Custom user gestures override template actions of the same type
        Map<String, String> effectiveGestures = new LinkedHashMap<>();
        if (cfg != null) {
            if (cfg.defaultLongPress != null) effectiveGestures.put("long_press", cfg.defaultLongPress);
            if (cfg.defaultSlideUp != null) effectiveGestures.put("slide_up", cfg.defaultSlideUp);
            if (cfg.defaultSlideLeft != null) effectiveGestures.put("slide_left", cfg.defaultSlideLeft);
        }
        effectiveGestures.putAll(key.gestures);

        if (tplActs != null) {
            for (ActionDef ta : tplActs) {
                String at = GboardBridge.getActionTypeName(ta);
                if (capsLockPress && "PRESS".equals(at)) {
                    int capsKc = GboardBridge.resolveKeyCode("CAPS_LOCK");
                    acts.add(GboardBridge.buildActionDef(
                        "PRESS", new int[] {capsKc}, null, new Object[] {null},
                        null, null, 0, false, false, false
                    ));
                    present.add(at);
                } else if (!effectiveGestures.containsKey(at.toLowerCase(Locale.ROOT))) {
                    acts.add(ta);
                    present.add(at);
                }
            }
        }
        appendGestureActions(acts, effectiveGestures, key.gestureMeta, false, present, tpl, ctx, key.flickPopup, false);

        return GboardBridge.buildSoftKeyDef(
            viewId,
            template.h,
            acts.toArray(new ActionDef[0]),
            GboardBridge.getSoftKeyLabelLocs(template),
            GboardBridge.getSoftKeyLabels(template),
            GboardBridge.getSoftKeyIconLocs(template),
            GboardBridge.getSoftKeyIconIds(template),
            GboardBridge.getSoftKeyPopupTiming(template),
            GboardBridge.getSoftKeySlideSensitivity(template),
            GboardBridge.getSoftKeyMultiTouch(template),
            GboardBridge.getSoftKeyDisableLiftToTap(template),
            1.0f,
            255,
            null
        );
    }

    private static SoftKeyDef buildSpecialSingleDef(
        Context ctx,
        int viewId,
        KeySpec key,
        TemplateRefs tpl,
        StudioThemeTokens tokens,
        boolean allowGlobeTpl
    ) {
        SpecialConfig cfg = StudioLayoutModel.SPECIAL_CONFIGS.get(key.special);
        boolean hasCustomLabel = key.label != null && !key.label.trim().isEmpty() && (key.icon == null || key.icon.isEmpty());
        String label = hasCustomLabel ? key.label : (key.label != null && !key.label.isEmpty() ? key.label : cfg.label);
        String iconRef = hasCustomLabel ? null : (key.icon != null && !key.icon.isEmpty() ? key.icon : cfg.icon);

        if ("GLOBE_SWITCH".equals(key.special) && allowGlobeTpl && !hasCustomLabel && key.icon == null && tpl.globe != null) {
            return mergeTemplateWithGestures(ctx, viewId, key, tpl.globe, tpl, false);
        }

        String kcName = (key.keycode != null && !key.keycode.isEmpty()) ? key.keycode : cfg.keycode;
        String mappedKc = StudioLayoutModel.STANDARD_KEYCODES.containsKey(kcName)
            ? StudioLayoutModel.STANDARD_KEYCODES.get(kcName) : kcName;
        int pressKc = GboardBridge.resolveKeyCode(mappedKc);
        String dataVal = (key.data != null && !key.data.isEmpty()) ? key.data : cfg.data;

        List<ActionDef> acts = new ArrayList<>();
        Set<String> seenTypes = new HashSet<>();
        acts.add(GboardBridge.buildActionDef(
            "PRESS",
            new int[] {pressKc},
            null,
            new Object[] {dataVal},
            null,
            null,
            0,
            cfg.actionOnDown,
            cfg.repeatable,
            false
        ));
        seenTypes.add("PRESS");

        if (cfg.extraActions != null) {
            for (String[] ex : cfg.extraActions) {
                String at = ex[0];
                seenTypes.add(at);
                int ekc = GboardBridge.resolveKeyCode(ex[1]);
                boolean onDown = "true".equals(ex[3]);
                acts.add(GboardBridge.buildActionDef(
                    at, new int[] {ekc}, null, new Object[] {ex[2]},
                    null, null, 0, onDown, false, false
                ));
            }
        }

        Map<String, String> allGestures = new LinkedHashMap<>();
        if (cfg.defaultLongPress != null) allGestures.put("long_press", cfg.defaultLongPress);
        if (cfg.defaultSlideUp != null) allGestures.put("slide_up", cfg.defaultSlideUp);
        if (cfg.defaultSlideLeft != null) allGestures.put("slide_left", cfg.defaultSlideLeft);
        if (key.gestures != null) allGestures.putAll(key.gestures);

        appendGestureActions(acts, allGestures, key.gestureMeta, true, seenTypes, tpl, ctx, false, false);

        int layoutId;
        int[] lblLocs = new int[0];
        String[] lbls = new String[0];
        int[] iconLocs = new int[0];
        int[] iconIds = new int[0];

        int resolvedIconId = tokens.resolveSpecialIconId(ctx, key.special, iconRef);
        boolean emittedIcon = false;
        if ("SPACE".equals(key.special)) {
            if ((label == null || label.trim().isEmpty()) && resolvedIconId != 0
                && tokens.funcIconLayoutId != 0 && tokens.funcIconId != 0) {
                layoutId = tokens.funcIconLayoutId;
                iconLocs = new int[] {tokens.funcIconId};
                iconIds = new int[] {resolvedIconId};
                emittedIcon = true;
            } else {
                layoutId = tokens.spaceLayoutId != 0 ? tokens.spaceLayoutId : tokens.funcLabelLayoutId;
                if (label != null && !label.isEmpty() && tokens.spaceLabelId != 0) {
                    lblLocs = new int[] {tokens.spaceLabelId};
                    lbls = new String[] {label};
                }
            }
        } else if (resolvedIconId != 0 && tokens.funcIconLayoutId != 0 && tokens.funcIconId != 0) {
            layoutId = tokens.funcIconLayoutId;
            iconLocs = new int[] {tokens.funcIconId};
            iconIds = new int[] {resolvedIconId};
            emittedIcon = true;
        } else {
            layoutId = tokens.funcLabelLayoutId != 0 ? tokens.funcLabelLayoutId : tokens.qwertyLabelLayoutId;
            if (label != null && !label.isEmpty() && tokens.funcLabelId != 0) {
                lblLocs = new int[] {tokens.funcLabelId};
                lbls = new String[] {label};
            }
        }

        boolean multiTouch = extraBool(key, "multi_touch", true);
        int defaultAlpha = emittedIcon ? tokens.iconAlphaValue : 255;
        int alpha = extraAlpha(key, defaultAlpha);

        return GboardBridge.buildSoftKeyDef(
            viewId,
            layoutId,
            acts.toArray(new ActionDef[0]),
            lblLocs,
            lbls,
            iconLocs,
            iconIds,
            "ON_GESTURE",
            "SLIDE_NORMAL",
            multiTouch,
            cfg.disableLiftToTap,
            1.0f,
            alpha,
            null
        );
    }

    private static void emitCharWithStateLayers(
        Context ctx,
        Object mappingBuilder,
        int viewId,
        KeySpec key,
        LayoutSpec spec,
        boolean hasDynRuleTarget,
        boolean forceRect,
        boolean seedDynPopup,
        boolean layoutHasShift,
        long baseStateMask,
        long shiftBit,
        long capsBit,
        long altBit,
        long[] shiftedStates,
        int dynLayId,
        int dynLblId,
        TemplateRefs tpl,
        StudioThemeTokens tokens,
        boolean suppressDecoding
    ) {
        String ch = key.charVal != null ? key.charVal : "";
        List<String> basePopups = key.popup != null ? key.popup : new ArrayList<String>();
        List<String> basePlbls = key.popupLabels;
        String trig = effectiveTrigger(key);
        boolean isDynTarget = (trig != null && !trig.isEmpty())
            || !key.dynamicSamples.isEmpty()
            || hasDynRuleTarget;
        boolean isDynStyled = key.dynamicHighlight != null
            ? key.dynamicHighlight
            : (!key.dynamicSamples.isEmpty() || (trig != null && !trig.startsWith("@gl_mode:")));
        boolean seedPopup = basePopups.isEmpty()
            && !key.gestures.containsKey("long_press")
            && seedDynPopup;
        boolean keyUpperPopup = key.uppercasePopup != null ? key.uppercasePopup : spec.uppercasePopup;
        boolean multiTouch = key.multiTouch != null ? key.multiTouch : extraBool(key, "multi_touch", true);
        boolean iconKey = key.icon != null && !key.icon.isEmpty() && ch.isEmpty() && (key.label == null || key.label.isEmpty());
        int alpha = extraAlpha(key, iconKey ? tokens.iconAlphaValue : 255);

        int skLay = chooseCharSoftKeyLayout(key, trig, isDynStyled, tokens, dynLayId);
        int skLblId = (skLay == tokens.funcLabelLayoutId) ? tokens.funcLabelId
            : ((skLay == dynLayId) ? dynLblId : tokens.labelViewId);

        SoftKeyDef baseSk = buildCharSoftKeyDef(
            ctx, viewId, skLay, skLblId, ch, key.keycode, basePopups,
            key.gestures, key.gestureMeta, trig, key.label, key.intention, key.data,
            basePlbls, key.popupKeycode, key.popupIntention,
            isDynTarget, forceRect, seedPopup, multiTouch, alpha, tpl, tokens,
            key.slideSensitivity, key.popupTiming, key.flickPopup, key.flickCenterLabel, key.icon,
            suppressDecoding
        );
        GboardBridge.addKeyMapping(mappingBuilder, viewId, baseSk, new long[] {baseStateMask});

        StateLayerSpec shiftLayer = firstNonNull(key.states.get("SHIFT"), key.states.get("SHIFTED"));
        boolean isTextKeycode = key.keycode == null || key.keycode.isEmpty()
            || "ALPHABET".equalsIgnoreCase(key.keycode)
            || "PLAIN_TEXT".equalsIgnoreCase(key.keycode)
            || "DEAD_KEY".equalsIgnoreCase(key.keycode);
        boolean charHasUpper = isTextKeycode && !ch.isEmpty()
            && StudioTextUtils.isAllLetters(ch)
            && !StudioTextUtils.smartUpper(ch).equals(ch);
        String autoShiftCh = (layoutHasShift && charHasUpper) ? StudioTextUtils.smartUpper(ch) : null;
        boolean hasShiftTrigger = (key.shiftChar != null && !key.shiftChar.isEmpty())
            || (key.shiftLabel != null && !key.shiftLabel.isEmpty())
            || (key.shiftKeycode != null && !key.shiftKeycode.isEmpty())
            || (key.shiftIntention != null && !key.shiftIntention.isEmpty())
            || shiftLayer != null
            || key.shiftPopup != null
            || key.shiftPopupLabels != null
            || autoShiftCh != null;

        LayerResolved shiftResolved = null;
        if (hasShiftTrigger) {
            String shCh = firstNonEmpty(key.shiftChar, shiftLayer != null ? shiftLayer.charVal : null, autoShiftCh, ch);
            shiftResolved = resolveShiftedLayer(
                shCh, key.shiftPopup, key.shiftPopupLabels, shiftLayer,
                key.shiftKeycode, key.shiftLabel, key.shiftIntention,
                key.keycode, ch, basePopups, basePlbls, keyUpperPopup, null
            );
        }

        StateLayerSpec capsLayer = firstNonNull(key.states.get("CAPS_LOCK"), key.states.get("CAPS"));
        boolean hasExplicitCaps = capsLayer != null
            || key.capsChar != null
            || key.capsLabel != null
            || key.capsKeycode != null
            || key.capsIntention != null
            || key.capsPopup != null
            || key.capsPopupLabels != null;
        LayerResolved capsResolved = null;
        boolean capsDiffers = false;
        if (hasExplicitCaps) {
            String explicitCapChar = firstNonEmpty(
                key.capsChar,
                capsLayer != null ? capsLayer.charVal : null,
                shiftResolved != null ? shiftResolved.charVal : ch
            );
            capsResolved = resolveShiftedLayer(
                explicitCapChar, key.capsPopup, key.capsPopupLabels, capsLayer,
                key.capsKeycode, key.capsLabel, key.capsIntention,
                key.keycode, ch, basePopups, basePlbls, keyUpperPopup, shiftResolved
            );
            capsDiffers = shiftResolved == null || !capsResolved.sameAs(shiftResolved);
        }

        if (shiftResolved != null) {
            boolean shiftHasExplicitPop = key.shiftPopup != null || (shiftLayer != null && shiftLayer.popup != null);
            SoftKeyDef shiftSk = buildCharSoftKeyDef(
                ctx, viewId, skLay, skLblId,
                shiftResolved.charVal, shiftResolved.keycode, shiftResolved.popups,
                inheritLayerMap(key.gestures, shiftHasExplicitPop),
                inheritLayerMap(key.gestureMeta, shiftHasExplicitPop),
                null, shiftResolved.label, shiftResolved.intention, null,
                shiftResolved.popupLabels, shiftResolved.popupKeycode, shiftResolved.popupIntention,
                isDynTarget, forceRect, seedPopup, multiTouch, alpha, tpl, tokens,
                key.slideSensitivity, key.popupTiming, key.flickPopup, key.flickCenterLabel, key.icon,
                suppressDecoding
            );
            long[] shTargetStates = capsDiffers ? new long[] {baseStateMask | shiftBit} : shiftedStates;
            GboardBridge.addKeyMapping(mappingBuilder, viewId, shiftSk, shTargetStates);
        }
        if (capsDiffers && capsResolved != null && (capsResolved.charVal != null || (capsResolved.popups != null && !capsResolved.popups.isEmpty()) || (capsResolved.label != null && !capsResolved.label.isEmpty()))) {
            boolean capsHasExplicitPop = key.capsPopup != null || (capsLayer != null && capsLayer.popup != null);
            SoftKeyDef capsSk = buildCharSoftKeyDef(
                ctx, viewId, skLay, skLblId,
                capsResolved.charVal != null ? capsResolved.charVal : ch,
                capsResolved.keycode, capsResolved.popups,
                inheritLayerMap(key.gestures, capsHasExplicitPop),
                inheritLayerMap(key.gestureMeta, capsHasExplicitPop),
                null, capsResolved.label, capsResolved.intention, null,
                capsResolved.popupLabels, capsResolved.popupKeycode, capsResolved.popupIntention,
                isDynTarget, forceRect, seedPopup, multiTouch, alpha, tpl, tokens,
                key.slideSensitivity, key.popupTiming, key.flickPopup, key.flickCenterLabel, key.icon,
                suppressDecoding
            );
            GboardBridge.addKeyMapping(mappingBuilder, viewId, capsSk, new long[] {baseStateMask | capsBit});
        }

        StateLayerSpec altLayer = key.states.get("ALT");
        String altCh = firstNonEmpty(key.altChar, altLayer != null ? altLayer.charVal : null, null, null);
        boolean hasAlt = (altCh != null && !altCh.isEmpty()) || (altLayer != null && (
            (altLayer.label != null && !altLayer.label.isEmpty())
                || (altLayer.keycode != null && !altLayer.keycode.isEmpty())
                || (altLayer.popup != null && !altLayer.popup.isEmpty())
        ));
        if (hasAlt && altBit != 0L) {
            boolean altHasExplicitPop = altLayer != null && altLayer.popup != null && !altLayer.popup.isEmpty();
            String altKc = (altLayer != null && altLayer.keycode != null) ? altLayer.keycode : key.keycode;
            String altInt = (altLayer != null && altLayer.intention != null) ? altLayer.intention : key.intention;
            SoftKeyDef altSk = buildCharSoftKeyDef(
                ctx, viewId, skLay, skLblId,
                (altCh != null && !altCh.isEmpty()) ? altCh : ch,
                altKc,
                altLayer != null && altLayer.popup != null ? altLayer.popup : new ArrayList<String>(),
                inheritLayerMap(key.gestures, altHasExplicitPop),
                inheritLayerMap(key.gestureMeta, altHasExplicitPop),
                null, altLayer != null ? altLayer.label : null,
                altInt, null,
                altLayer != null ? altLayer.popupLabels : null,
                altLayer != null ? altLayer.popupKeycode : null,
                altLayer != null ? altLayer.popupIntention : null,
                isDynTarget, false, false, multiTouch, alpha, tpl, tokens,
                key.slideSensitivity, key.popupTiming, key.flickPopup, key.flickCenterLabel, key.icon,
                suppressDecoding
            );
            GboardBridge.addKeyMapping(mappingBuilder, viewId, altSk, new long[] {baseStateMask | altBit});
        }

        if (key.states != null && !key.states.isEmpty()) {
            for (Map.Entry<String, StateLayerSpec> en : key.states.entrySet()) {
                String stKey = en.getKey();
                if (stKey == null || stKey.isEmpty()) continue;
                if ("SHIFT".equals(stKey) || "SHIFTED".equals(stKey)
                    || "CAPS".equals(stKey) || "CAPS_LOCK".equals(stKey)
                    || "ALT".equals(stKey)) {
                    continue;
                }
                long[] masks = parseStateList(stKey);
                StateLayerSpec stSpec = en.getValue();
                if (masks.length == 0 || stSpec == null) continue;
                long[] combined = new long[masks.length];
                for (int mi = 0; mi < masks.length; mi++) combined[mi] = baseStateMask | masks[mi];
                String stCh = (stSpec.charVal != null && !stSpec.charVal.isEmpty()) ? stSpec.charVal : ch;
                SoftKeyDef extraSk = buildCharSoftKeyDef(
                    ctx, viewId, skLay, skLblId, stCh, stSpec.keycode,
                    stSpec.popup != null ? stSpec.popup : new ArrayList<String>(),
                    null, null, null, stSpec.label, stSpec.intention, null,
                    stSpec.popupLabels, stSpec.popupKeycode, stSpec.popupIntention,
                    isDynTarget, false, false, multiTouch, alpha, tpl, tokens,
                    null, null, false, null, key.icon,
                    suppressDecoding
                );
                GboardBridge.addKeyMapping(mappingBuilder, viewId, extraSk, combined);
            }
        }
    }

    private static boolean extraBool(KeySpec key, String prop, boolean defVal) {
        if (key == null || key.extraFields == null) return defVal;
        Object v = key.extraFields.get(prop);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) {
            String s = ((String) v).trim().toLowerCase(Locale.ROOT);
            if ("true".equals(s)) return true;
            if ("false".equals(s)) return false;
        }
        return defVal;
    }

    private static int extraAlpha(KeySpec key, int defVal) {
        if (key == null || key.extraFields == null) return defVal;
        Object v = key.extraFields.get("alpha");
        if (v instanceof Number) return Math.max(0, Math.min(255, ((Number) v).intValue()));
        if (v instanceof String) {
            try {
                return Math.max(0, Math.min(255, Integer.parseInt(((String) v).trim())));
            } catch (NumberFormatException ignored) {}
        }
        return defVal;
    }

    private static String resolveExplicitKeyCode(String explicitKc) {
        String t = explicitKc.trim();
        // Pure numeric strings (e.g. Mozc 12keys keycode="1" = SOFT_LEFT) must not remap to KEYCODE_0..9
        if (t.matches("-?\\d+")) {
            return t;
        }
        return StudioLayoutModel.STANDARD_KEYCODES.containsKey(explicitKc)
            ? StudioLayoutModel.STANDARD_KEYCODES.get(explicitKc) : explicitKc;
    }

    private static void appendGestureActions(
        List<ActionDef> acts,
        Map<String, String> gestures,
        Map<String, GestureMeta> gestureMeta,
        boolean skipDuplicates,
        Set<String> seenTypes,
        TemplateRefs tpl,
        Context ctx,
        boolean flickPopup,
        boolean suppressDecoding
    ) {
        if ((gestures == null || gestures.isEmpty()) && (gestureMeta == null || gestureMeta.isEmpty())) return;
        for (String prop : StudioLayoutModel.VALID_GESTURE_PROPS) {
            String at = StudioLayoutModel.gesturePropToActionType(prop);
            if ("PRESS".equals(at)) continue;
            String gval = gestures != null ? gestures.get(prop) : null;
            GestureMeta gm = gestureMeta != null ? gestureMeta.get(prop) : null;
            if ((gval == null || gval.isEmpty()) && (gm == null || gm.isEmpty())) continue;
            if (skipDuplicates && seenTypes != null && seenTypes.contains(at)) continue;
            ActionDef ga = buildGestureAction(at, gval, gm, tpl, ctx, flickPopup, suppressDecoding);
            if (ga != null) {
                acts.add(ga);
                if (seenTypes != null) seenTypes.add(at);
            }
        }
    }

    private static SoftKeyDef buildCharSoftKeyDef(
        Context ctx,
        int viewId,
        int layoutId,
        int labelId,
        String rawChar,
        String explicitKc,
        List<String> popups,
        Map<String, String> gestures,
        Map<String, GestureMeta> gestureMeta,
        String dataOverride,
        String labelOverride,
        String explicitIntent,
        String explicitData,
        List<String> popupLabels,
        String popupKeycode,
        Object popupIntention,
        boolean forceLabelTag,
        boolean forceRectPopup,
        boolean seedPopup,
        boolean multiTouch,
        int alpha,
        TemplateRefs tpl,
        StudioThemeTokens tokens,
        String slideSensitivity,
        String popupTiming,
        boolean flickPopup,
        String flickCenterLabel,
        String iconRef,
        boolean suppressDecoding
    ) {
        String[] split = StudioTextUtils.splitDiacriticCharAndLabel(rawChar, labelOverride);
        String cleanCh = split[0];
        String autoVisLbl = split[1];

        String kcName;
        String intentName;
        String defaultData;

        if (explicitKc != null && !explicitKc.isEmpty()) {
            kcName = resolveExplicitKeyCode(explicitKc);
            if (explicitIntent != null && !explicitIntent.isEmpty()) {
                intentName = StudioTextUtils.normalizeIntentionToken(explicitIntent);
            } else if ("PLAIN_TEXT".equalsIgnoreCase(kcName)) {
                intentName = "COMMIT";
            } else if ("ALPHABET".equalsIgnoreCase(kcName)) {
                intentName = StudioTextUtils.resolveCharAction(cleanCh)[1];
            } else {
                intentName = null;
            }
            defaultData = !cleanCh.isEmpty() ? cleanCh : null;
        } else {
            String[] res = StudioTextUtils.resolveCharAction(cleanCh);
            kcName = res[0];
            intentName = res[1];
            defaultData = res[2];
        }

        if (explicitIntent != null && !explicitIntent.isEmpty()) {
            intentName = StudioTextUtils.normalizeIntentionToken(explicitIntent);
        }
        if (suppressDecoding && ("ALPHABET".equalsIgnoreCase(kcName) || "DECODE".equalsIgnoreCase(intentName))) {
            kcName = "PLAIN_TEXT";
            intentName = "COMMIT";
        }

        boolean usableOverride = dataOverride != null && !dataOverride.isEmpty() && !StockLayoutImporter.hasPua(dataOverride);
        String dataStr = (explicitData != null && !explicitData.isEmpty()) ? explicitData
            : (usableOverride ? dataOverride : defaultData);
        String dispLbl = autoVisLbl != null ? autoVisLbl : cleanCh;

        String pressPopLbl;
        if (dataOverride != null && !dataOverride.isEmpty() && !cleanCh.trim().isEmpty()
            && (labelOverride == null || "\u00a0".equals(labelOverride))) {
            pressPopLbl = cleanCh;
        } else {
            pressPopLbl = !dispLbl.isEmpty() ? dispLbl : cleanCh;
        }

        int kc = GboardBridge.resolveKeyCode(kcName);
        List<ActionDef> acts = new ArrayList<>();
        String[] intentArr = intentName != null ? new String[] {intentName} : null;

        int pressPopLayId = 0;
        if (flickPopup) {
            pressPopLayId = tpl != null && tpl.flickPopupCrossLayoutId != 0
                ? tpl.flickPopupCrossLayoutId
                : (tokens != null ? tokens.flickPopupCrossLayoutId : 0);
            pressPopLbl = buildFlickCrossPopupLabel(flickCenterLabel, dispLbl, cleanCh, gestures, gestureMeta);
        }

        acts.add(GboardBridge.buildActionDef(
            "PRESS",
            new int[] {kc},
            intentArr,
            new Object[] {dataStr},
            pressPopLbl != null && !pressPopLbl.isEmpty() ? new String[] {pressPopLbl} : null,
            null,
            pressPopLayId,
            false,
            false,
            false
        ));

        appendGestureActions(acts, gestures, gestureMeta, false, null, tpl, ctx, flickPopup, suppressDecoding);

        boolean hasCustomLp = gestures != null && gestures.containsKey("long_press")
            && gestures.get("long_press") != null && !gestures.get("long_press").isEmpty();
        boolean hasPopups = (popups != null && !popups.isEmpty()) && !hasCustomLp;

        if (hasPopups || seedPopup) {
            List<String> srcPops = hasPopups ? popups : Arrays.asList(cleanCh.isEmpty() ? " " : cleanCh);
            List<String> srcLbls = hasPopups ? popupLabels : null;
            List<String> pDatas = new ArrayList<>();
            List<String> pLbls = new ArrayList<>();
            boolean[] hasCustom = new boolean[1];
            StudioTextUtils.splitDiacriticPopups(srcPops, srcLbls, pDatas, pLbls, hasCustom);

            int cnt = pDatas.size();
            String lpKcName = (popupKeycode != null && !popupKeycode.isEmpty()) ? popupKeycode.trim() : "PLAIN_TEXT";
            if (suppressDecoding && "ALPHABET".equalsIgnoreCase(lpKcName)) {
                lpKcName = "PLAIN_TEXT";
            }
            int lpKc = GboardBridge.resolveKeyCode(lpKcName);
            String lpDefIntent = (!suppressDecoding && ("ALPHABET".equalsIgnoreCase(lpKcName)
                || "DEAD_KEY".equalsIgnoreCase(lpKcName)
                || "ALPHABET_LONG_PRESS".equalsIgnoreCase(lpKcName))) ? "DECODE" : "COMMIT";

            List<String> normIntents = StudioTextUtils.normalizeIntentionList(popupIntention, ",", cnt);
            int[] lpKcs = new int[cnt];
            String[] lpInts = new String[cnt];
            Object[] lpDataArr = new Object[cnt];
            String[] lpLblArr = new String[cnt];
            int[] lpIcons = new int[cnt];

            for (int i = 0; i < cnt; i++) {
                lpKcs[i] = lpKc;
                lpDataArr[i] = pDatas.get(i);
                lpLblArr[i] = pLbls.get(i);
                if (normIntents.size() == cnt) {
                    lpInts[i] = normIntents.get(i);
                } else if (normIntents.size() == 1) {
                    lpInts[i] = normIntents.get(0);
                } else {
                    lpInts[i] = lpDefIntent;
                }
                if (suppressDecoding && "DECODE".equalsIgnoreCase(lpInts[i])) {
                    lpInts[i] = "COMMIT";
                }
            }
            int popLayout = tpl.rectPopupLayoutId;
            acts.add(GboardBridge.buildActionDef(
                "LONG_PRESS", lpKcs, lpInts, lpDataArr, lpLblArr, lpIcons,
                popLayout, false, false, false
            ));
        }

        int[] lblLocs;
        String[] lbls;
        if ((!dispLbl.isEmpty() || forceLabelTag) && labelId != 0) {
            lblLocs = new int[] {labelId};
            lbls = new String[] {dispLbl};
        } else {
            lblLocs = new int[0];
            lbls = new String[0];
        }

        int[] icoLocs = new int[0];
        int[] icoIds = new int[0];
        if (iconRef != null && !iconRef.isEmpty() && dispLbl.isEmpty() && cleanCh.isEmpty()
            && tokens != null && tokens.funcIconLayoutId != 0 && tokens.funcIconId != 0) {
            int icId = tokens.resolveDrawable(ctx, iconRef);
            if (icId != 0) {
                layoutId = tokens.funcIconLayoutId;
                icoLocs = new int[] {tokens.funcIconId};
                icoIds = new int[] {icId};
            }
        }

        String effTiming = (popupTiming != null && !popupTiming.isEmpty())
            ? popupTiming
            : ((flickPopup || hasPopups || seedPopup) ? "ON_TOUCH" : "ON_GESTURE");
        String effSens = (slideSensitivity != null && !slideSensitivity.isEmpty()) ? slideSensitivity : "NORMAL";

        return GboardBridge.buildSoftKeyDef(
            viewId,
            layoutId,
            acts.toArray(new ActionDef[0]),
            lblLocs,
            lbls,
            icoLocs,
            icoIds,
            effTiming,
            effSens,
            multiTouch,
            false,
            1.0f,
            alpha,
            null
        );
    }

    public static String buildFlickCrossPopupLabel(
        String flickCenterLabel,
        String dispLbl,
        String cleanCh,
        Map<String, String> gestures,
        Map<String, GestureMeta> gestureMeta
    ) {
        String c = (flickCenterLabel != null && !flickCenterLabel.isEmpty()) ? flickCenterLabel
            : ((dispLbl != null && !dispLbl.isEmpty()) ? dispLbl : (cleanCh != null ? cleanCh : ""));
        String l = flickSlotLabel("slide_left", gestures, gestureMeta);
        String u = flickSlotLabel("slide_up", gestures, gestureMeta);
        String r = flickSlotLabel("slide_right", gestures, gestureMeta);
        String d = flickSlotLabel("slide_down", gestures, gestureMeta);
        return sanitizeFlickSlot(c) + " " + sanitizeFlickSlot(l) + " "
            + sanitizeFlickSlot(u) + " " + sanitizeFlickSlot(r) + " " + sanitizeFlickSlot(d);
    }

    private static String flickSlotLabel(String prop, Map<String, String> gestures, Map<String, GestureMeta> gestureMeta) {
        GestureMeta gm = gestureMeta != null ? gestureMeta.get(prop) : null;
        if (gm != null && gm.label != null && !gm.label.isEmpty()) return gm.label;
        String val = gestures != null ? gestures.get(prop) : null;
        if (val == null || val.isEmpty()) return "";
        String[] split = StudioTextUtils.splitDiacriticCharAndLabel(val, null);
        return (split[1] != null && !split[1].isEmpty()) ? split[1] : split[0];
    }

    private static String sanitizeFlickSlot(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        return raw.replace(' ', '\u00A0');
    }

    private static ActionDef buildGestureAction(
        String actionType,
        String rawVal,
        GestureMeta gm,
        TemplateRefs tpl,
        Context ctx,
        boolean flickPopup,
        boolean suppressDecoding
    ) {
        int slidePopupLayId = 0;
        if (gm != null && gm.popupLayout != null && !gm.popupLayout.isEmpty() && ctx != null) {
            slidePopupLayId = StudioThemeTokens.resolveRes(ctx, "layout", gm.popupLayout);
        }
        if (slidePopupLayId == 0 && flickPopup && tpl != null) {
            if ("SLIDE_UP".equals(actionType)) {
                slidePopupLayId = tpl.flickPopupSlideUpLayoutId != 0 ? tpl.flickPopupSlideUpLayoutId : tpl.flickPopupLabelLayoutId;
            } else if ("SLIDE_LEFT".equals(actionType) || "SLIDE_RIGHT".equals(actionType) || "SLIDE_DOWN".equals(actionType)) {
                slidePopupLayId = tpl.flickPopupLabelLayoutId;
            }
        }
        if (gm != null && !gm.isEmpty()) {
            int kc = 0;
            String intent = null;
            Object dataObj = null;
            String lblStr = (gm.label != null && !gm.label.isEmpty()) ? gm.label : null;
            String gmKcName = (gm.keycode != null && !gm.keycode.isEmpty())
                ? resolveExplicitKeyCode(gm.keycode) : null;
            if (suppressDecoding && "ALPHABET".equalsIgnoreCase(gmKcName)) {
                gmKcName = "PLAIN_TEXT";
            }
            if (gmKcName != null && !gmKcName.isEmpty()) {
                kc = GboardBridge.resolveKeyCode(gmKcName);
            }
            if (gm.intention != null && !gm.intention.isEmpty()) {
                intent = StudioTextUtils.normalizeIntentionToken(gm.intention);
            }
            if (rawVal != null && !rawVal.isEmpty()) {
                String trimmedVal = rawVal.trim();
                boolean isNumericKcEqual = gm.keycode != null
                    && trimmedVal.equals(gm.keycode.trim())
                    && trimmedVal.matches("-?\\d+");
                boolean isNamedKcEqual = isNumericKcEqual
                    || (rawVal.equals(gm.keycode) && rawVal.length() > 1
                        && GboardBridge.resolveKeyCode(rawVal) != 0);
                if (!isNamedKcEqual) {
                    String[] split = StudioTextUtils.splitDiacriticCharAndLabel(rawVal, gm.label);
                    String cleanData = split[0];
                    dataObj = cleanData;
                    if (lblStr == null && !cleanData.isEmpty()) {
                        lblStr = split[1] != null ? split[1] : cleanData;
                    }
                    if (kc == 0) {
                        String resKc = StudioTextUtils.resolveCharAction(cleanData)[0];
                        if (suppressDecoding && "ALPHABET".equalsIgnoreCase(resKc)) {
                            resKc = "PLAIN_TEXT";
                        }
                        kc = GboardBridge.resolveKeyCode(resKc);
                    }
                    if (intent == null) {
                        if ("PLAIN_TEXT".equalsIgnoreCase(gmKcName)) {
                            intent = "COMMIT";
                        } else if (gmKcName == null || "ALPHABET".equalsIgnoreCase(gmKcName)) {
                            intent = suppressDecoding ? "COMMIT" : StudioTextUtils.resolveCharAction(cleanData)[1];
                        }
                    }
                }
            }
            if (suppressDecoding && "DECODE".equalsIgnoreCase(intent)) {
                intent = "COMMIT";
            }
            if (kc == 0) {
                kc = GboardBridge.resolveKeyCode("PLAIN_TEXT");
                if (intent == null) intent = "COMMIT";
            }
            return GboardBridge.buildActionDef(
                actionType,
                new int[] {kc},
                intent != null ? new String[] {intent} : null,
                new Object[] {dataObj},
                lblStr != null ? new String[] {lblStr} : null,
                null,
                slidePopupLayId,
                false,
                false,
                false
            );
        }
        if (rawVal == null || rawVal.isEmpty()) return null;
        if (StudioLayoutModel.GESTURE_ALIASES.containsKey(rawVal)) {
            String[] ga = StudioLayoutModel.GESTURE_ALIASES.get(rawVal);
            int kc = GboardBridge.resolveKeyCode(ga[0]);
            boolean onDown = "true".equals(ga[2]);
            return GboardBridge.buildActionDef(
                actionType, new int[] {kc}, null, new Object[] {ga[1]},
                null, null, slidePopupLayId, onDown, false, false
            );
        }
        String mapped = (!rawVal.trim().matches("-?\\d+") && StudioLayoutModel.STANDARD_KEYCODES.containsKey(rawVal))
            ? StudioLayoutModel.STANDARD_KEYCODES.get(rawVal) : null;
        int directKc = mapped != null ? GboardBridge.resolveKeyCode(mapped) : GboardBridge.resolveKeyCode(rawVal);
        if (directKc != 0 && (mapped != null || (rawVal.length() > 1 && rawVal.equals(rawVal.toUpperCase(Locale.ROOT))))) {
            return GboardBridge.buildActionDef(
                actionType, new int[] {directKc}, null, new Object[] {null},
                null, null, slidePopupLayId, false, false, false
            );
        }
        if (rawVal.startsWith("@gl_studio:") || rawVal.startsWith("@gl_mode:")) {
            int pKc = GboardBridge.resolveKeyCode("PLAIN_TEXT");
            return GboardBridge.buildActionDef(
                actionType, new int[] {pKc}, new String[] {"COMMIT"}, new Object[] {rawVal},
                new String[] {rawVal.startsWith("@gl_studio:") ? "Studio" : rawVal.substring(9)},
                null, slidePopupLayId, false, false, false
            );
        }
        String[] split = StudioTextUtils.splitDiacriticCharAndLabel(rawVal, null);
        String cleanData = split[0];
        String visLbl = split[1] != null ? split[1] : cleanData;
        String[] actRes = StudioTextUtils.resolveCharAction(cleanData);
        String gKcName = (suppressDecoding && "ALPHABET".equalsIgnoreCase(actRes[0])) ? "PLAIN_TEXT" : actRes[0];
        String gIntent = (suppressDecoding && "DECODE".equalsIgnoreCase(actRes[1])) ? "COMMIT" : actRes[1];
        int kc = GboardBridge.resolveKeyCode(gKcName);
        return GboardBridge.buildActionDef(
            actionType, new int[] {kc}, new String[] {gIntent}, new Object[] {actRes[2]},
            new String[] {visLbl}, null, slidePopupLayId, false, false, false
        );
    }

    private static LayerResolved resolveShiftedLayer(
        String charVal,
        List<String> altPopups,
        List<String> altPopupLabels,
        StateLayerSpec layer,
        String altKeycode,
        String altLabel,
        String altIntention,
        String baseKeycode,
        String baseChar,
        List<String> basePopups,
        List<String> basePopupLabels,
        boolean keyUpperPopup,
        LayerResolved fallback
    ) {
        String lChar = charVal;
        boolean hasExplicitPop = altPopups != null || (layer != null && layer.popup != null);
        List<String> lPopups;
        List<String> lPopupLbls;
        if (hasExplicitPop) {
            lPopups = (layer != null && layer.popup != null) ? layer.popup : altPopups;
            lPopupLbls = (layer != null && layer.popupLabels != null) ? layer.popupLabels : altPopupLabels;
        } else if (fallback != null && eqStr(lChar, fallback.charVal)) {
            lPopups = fallback.popups != null ? new ArrayList<>(fallback.popups) : new ArrayList<String>();
            lPopupLbls = (layer != null && layer.popupLabels != null) ? layer.popupLabels : fallback.popupLabels;
        } else if (basePopups != null && !basePopups.isEmpty()) {
            boolean shouldUpper = keyUpperPopup && (lChar == null || !lChar.equals(baseChar));
            lPopups = shouldUpper ? StudioTextUtils.uppercasePopupItems(basePopups) : new ArrayList<>(basePopups);
            if (altPopupLabels != null) {
                lPopupLbls = altPopupLabels;
            } else if (layer != null && layer.popupLabels != null) {
                lPopupLbls = layer.popupLabels;
            } else if (shouldUpper && basePopupLabels != null) {
                lPopupLbls = StudioTextUtils.uppercasePopupItems(basePopupLabels);
            } else {
                lPopupLbls = basePopupLabels;
            }
        } else {
            lPopups = new ArrayList<>();
            lPopupLbls = null;
        }
        String lKc = (layer != null && layer.keycode != null) ? layer.keycode
            : (altKeycode != null ? altKeycode : (fallback != null ? fallback.keycode : baseKeycode));
        String lLbl = (layer != null && layer.label != null) ? layer.label
            : (altLabel != null ? altLabel : (fallback != null ? fallback.label : null));
        String lIntent = (layer != null && layer.intention != null) ? layer.intention
            : (altIntention != null ? altIntention : (fallback != null ? fallback.intention : null));
        String lPkc = (layer != null && layer.popupKeycode != null) ? layer.popupKeycode : (fallback != null ? fallback.popupKeycode : null);
        Object lPintent = (layer != null && layer.popupIntention != null) ? layer.popupIntention : (fallback != null ? fallback.popupIntention : null);
        return new LayerResolved(lChar, lKc, lPopups, lLbl, lIntent, lPopupLbls, lPkc, lPintent);
    }

    private static int chooseCharSoftKeyLayout(KeySpec key, String trig, boolean isDynStyled, StudioThemeTokens tokens, int dynLayId) {
        if ((trig != null && trig.startsWith("@gl_mode:"))
            || (key.studioAction != null && !key.studioAction.isEmpty())
            || "SWITCH_SUB_CATEGORY".equals(key.special)) {
            if (tokens.funcLabelLayoutId != 0) return tokens.funcLabelLayoutId;
        }
        if (isDynStyled && dynLayId != 0) return dynLayId;
        return tokens.qwertyLabelLayoutId;
    }

    private static String effectiveTrigger(KeySpec k) {
        if (k.modeToggle != null && !k.modeToggle.isEmpty()) return "@gl_mode:" + k.modeToggle;
        if (k.dynamicTrigger != null && !k.dynamicTrigger.isEmpty()) return k.dynamicTrigger;
        if (k.studioAction != null && !k.studioAction.isEmpty()) return k.studioAction;
        return null;
    }

    private static String classifyKeyRole(KeySpec k, boolean isBottomRow) {
        if (k.spacer) return isBottomRow ? "bottom_key" : "char";
        if (k.special != null) {
            switch (k.special) {
                case "SPACE":
                    return isBottomRow ? "bottom_space" : "dark";
                case "ENTER":
                    return isBottomRow ? "bottom_action" : "dark";
                case "SWITCH_SYMBOLS":
                case "SWITCH_ALPHA":
                case "SWITCH_DIGITS":
                case "SWITCH_MORE_SYMBOLS":
                    return isBottomRow ? "bottom_pill" : "dark";
                case "GLOBE_SWITCH":
                    return isBottomRow ? "bottom_dark" : "dark";
                case "VOICE":
                case "SETTINGS":
                case "ONE_HANDED":
                case "EMOJI":
                case "CLIPBOARD":
                case "FLOAT_KEYBOARD":
                    return isBottomRow ? "bottom_dark" : "dark";
                case "SHIFT":
                case "CAPS_LOCK":
                case "DELETE":
                case "HIDE_KEYBOARD":
                case "UNDO":
                case "REDO":
                case "TAB":
                case "ESCAPE":
                case "SWITCH_SUB_CATEGORY":
                case "ARROW_LEFT":
                case "ARROW_RIGHT":
                case "ARROW_UP":
                case "ARROW_DOWN":
                    return isBottomRow ? "bottom_dark" : "dark";
            }
        }
        if (k.icon != null && !k.icon.isEmpty()
            && (k.charVal == null || k.charVal.isEmpty())
            && (k.label == null || k.label.isEmpty())) {
            return isBottomRow ? "bottom_dark" : "dark";
        }
        if ((k.modeToggle != null && !k.modeToggle.isEmpty())
            || (k.studioAction != null && !k.studioAction.isEmpty())
            || (k.dynamicTrigger != null && k.dynamicTrigger.startsWith("@gl_mode:"))) {
            return isBottomRow ? "bottom_pill" : "dark";
        }
        return isBottomRow ? "bottom_popup" : "char";
    }

    private static boolean detectBottomRow(List<List<KeySpec>> rows, LayoutSpec spec) {
        if (rows == null || rows.size() <= 1) return false;
        // Grid/non-QWERTY layouts (12-key, 9-key, 10-key, CJK grid/compact variants, uniform narrow rows)
        // must not inherit QWERTY bottom-row styling/height.
        String sv = (spec != null && spec.sourceVariant != null) ? spec.sourceVariant.toLowerCase(Locale.ROOT) : "";
        String vn = (spec != null && spec.variant != null) ? spec.variant.toLowerCase(Locale.ROOT) : "";
        String combined = sv + " " + vn;
        if (combined.contains("12key") || combined.contains("9key") || combined.contains("10key")
            || combined.contains("50keys") || combined.contains("godan")
            || combined.contains("single_vowel") || combined.contains("wubi")
            || combined.contains("zhuyin")) {
            return false;
        }
        int firstLen = rows.get(0).size();
        boolean uniformNarrowGrid = firstLen > 0 && firstLen <= 6;
        if (uniformNarrowGrid) {
            for (List<KeySpec> r : rows) {
                if (r.size() != firstLen) {
                    uniformNarrowGrid = false;
                    break;
                }
            }
            if (uniformNarrowGrid) return false;
        }
        List<KeySpec> last = rows.get(rows.size() - 1);
        for (KeySpec k : last) {
            if (k.studioAction != null && !k.studioAction.isEmpty()) return true;
            if (k.special == null) continue;
            switch (k.special) {
                case "SPACE":
                case "ENTER":
                case "SWITCH_SYMBOLS":
                case "SWITCH_ALPHA":
                case "SWITCH_DIGITS":
                case "GLOBE_SWITCH":
                case "VOICE":
                case "EMOJI":
                case "SETTINGS":
                case "CLIPBOARD":
                case "ONE_HANDED":
                    return true;
            }
        }
        return false;
    }

    private static boolean detectLayoutHasShift(List<List<KeySpec>> rows) {
        for (List<KeySpec> r : rows) {
            for (KeySpec k : r) {
                if ("SHIFT".equals(k.special)
                    || (k.shiftChar != null && !k.shiftChar.isEmpty())
                    || (k.shiftLabel != null && !k.shiftLabel.isEmpty())
                    || (k.shiftKeycode != null && !k.shiftKeycode.isEmpty())
                    || (k.shiftIntention != null && !k.shiftIntention.isEmpty())
                    || k.shiftPopup != null
                    || k.states.containsKey("SHIFT")
                    || k.states.containsKey("SHIFTED")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static KeyboardViewDef.MotionEventHandlerInfo[] chooseMotionHandlers(KeyboardViewDef tplBodyView, LayoutSpec spec) {
        boolean allowGestureTyping = spec.gestureTyping && !(spec.suppressAutocorrect || spec.suppressSuggestions);
        if (spec.motionEventHandlers != null && !spec.motionEventHandlers.isEmpty()) {
            List<KeyboardViewDef.MotionEventHandlerInfo> out = new ArrayList<>();
            for (MotionHandlerSpec mh : spec.motionEventHandlers) {
                if (mh == null || mh.className == null || mh.className.isEmpty()) continue;
                if (!allowGestureTyping && mh.className.contains("GestureMotionEventHandler")) continue;
                out.add(new KeyboardViewDef.MotionEventHandlerInfo(mh.className, mh.preferenceKey, mh.reversePreference));
            }
            if (!out.isEmpty()) {
                return out.toArray(new KeyboardViewDef.MotionEventHandlerInfo[0]);
            }
        }
        boolean isPrime = spec.keyboardClass == null || spec.keyboardClass.isEmpty() || spec.keyboardClass.contains("PrimeKeyboard");
        if (isPrime && tplBodyView != null && tplBodyView.j != null && tplBodyView.j.length > 0) {
            if (allowGestureTyping) {
                boolean hasDedicatedTapHandler = false;
                for (KeyboardViewDef.MotionEventHandlerInfo h : tplBodyView.j) {
                    if (h != null && h.b != null && (h.b.contains("LatinMotionEventHandler")
                        || h.b.contains("KoreanKeyboardLayoutHandler")
                        || h.b.contains("KoreanGestureMotionEventHandler")
                        || h.b.contains("JapaneseKeyboardLayoutHandler")
                        || h.b.contains("Pinyin9KeyKeyboardLayoutHandler")
                        || h.b.contains("PinyinKeyboardLayoutHandler")
                        || h.b.contains("ZhuyinKeyboardLayoutHandler")
                        || h.b.contains("WubiKeyboardLayoutHandler")
                        || h.b.contains("KeyboardLayoutHandler")
                        || h.b.contains("BasicMotionEventHandler"))) {
                        hasDedicatedTapHandler = true;
                        break;
                    }
                }
                if (hasDedicatedTapHandler) {
                    return tplBodyView.j;
                }
            } else {
                List<KeyboardViewDef.MotionEventHandlerInfo> noGest = new ArrayList<>();
                for (KeyboardViewDef.MotionEventHandlerInfo h : tplBodyView.j) {
                    if (h == null || h.b == null) continue;
                    if (h.b.contains("GestureMotionEventHandler")) continue;
                    noGest.add(h);
                }
                if (!noGest.isEmpty()) {
                    return noGest.toArray(new KeyboardViewDef.MotionEventHandlerInfo[0]);
                }
            }
        }
        return new KeyboardViewDef.MotionEventHandlerInfo[] {
            new KeyboardViewDef.MotionEventHandlerInfo(
                "com.google.android.libraries.inputmethod.motioneventhandler.BasicMotionEventHandler",
                null,
                false
            )
        };
    }

    private static KeyboardViewDef[] replaceOrAddBodyViews(
        KeyboardViewDef[] existing,
        KeyboardViewDef primaryBody,
        KeyboardViewDef defaultBody,
        KeyboardViewDef tplBodyView,
        int bodyLayoutId,
        KeyMappingDef baseMapping,
        KeyboardViewDef.MotionEventHandlerInfo[] handlers
    ) {
        if (existing == null || existing.length == 0) {
            if (defaultBody != null && defaultBody.b != primaryBody.b) {
                return new KeyboardViewDef[] {defaultBody, primaryBody};
            }
            return new KeyboardViewDef[] {primaryBody};
        }
        List<KeyboardViewDef> list = new ArrayList<>();
        boolean replacedPrimary = false;
        boolean replacedDefault = defaultBody == null || defaultBody.b == primaryBody.b;
        for (KeyboardViewDef v : existing) {
            if (v != null && GboardBridge.isBodyViewDef(v) && v.b == primaryBody.b) {
                list.add(primaryBody);
                replacedPrimary = true;
            } else if (v != null && defaultBody != null && GboardBridge.isBodyViewDef(v) && v.b == defaultBody.b) {
                list.add(defaultBody);
                replacedDefault = true;
            } else if (v != null && GboardBridge.isBodyViewDef(v) && v.e == 0) {
                list.add(GboardBridge.cloneBodyViewDef(tplBodyView != null ? tplBodyView : v, v.b, bodyLayoutId, baseMapping, handlers));
            } else {
                list.add(v);
            }
        }
        if (!replacedDefault && defaultBody != null) list.add(0, defaultBody);
        if (!replacedPrimary) list.add(primaryBody);
        return list.toArray(new KeyboardViewDef[0]);
    }

    private static boolean matchesCondition(Configuration cfg, String ifExpr) {
        if (ifExpr == null || ifExpr.trim().isEmpty()) return false;
        String[] parts = ifExpr.trim().split("\\s+");
        boolean isTablet = (cfg.screenLayout & Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE;
        boolean isLandscape = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE;
        for (String p : parts) {
            int eq = p.indexOf('=');
            if (eq <= 0) continue;
            String k = p.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            String v = p.substring(eq + 1).trim().replace("\"", "").toLowerCase(Locale.ROOT);
            if ("device".equals(k)) {
                if ("tablet".equals(v) && !isTablet) return false;
                if ("phone".equals(v) && isTablet) return false;
            } else if ("device_size".equals(k)) {
                if (("large".equals(v) || "xlarge".equals(v)) && !isTablet) return false;
                if (("normal".equals(v) || "small".equals(v)) && isTablet) return false;
            } else if ("orientation".equals(k)) {
                if ("landscape".equals(v) && !isLandscape) return false;
                if ("portrait".equals(v) && isLandscape) return false;
            } else if ("keyboard_mode".equals(k)) {
                // Studio runtime supports normal/split detection heuristically on wide tablets
                if ("split".equals(v) && (!isTablet || !isLandscape)) return false;
            }
        }
        return true;
    }

    private static int resolveDynamicLabelId(Context ctx, StudioThemeTokens tokens) {
        String raw = tokens.rawJson != null ? tokens.rawJson.optString("dynamic_label_id", "") : "";
        int id = StudioThemeTokens.resolveRes(ctx, "id", raw);
        return id != 0 ? id : tokens.labelViewId;
    }

    private static StateLayerSpec firstNonNull(StateLayerSpec a, StateLayerSpec b) {
        return a != null ? a : b;
    }

    private static String firstNonEmpty(String... vals) {
        if (vals == null || vals.length == 0) return null;
        for (int i = 0; i < vals.length - 1; i++) {
            String s = vals[i];
            if (s != null && !s.isEmpty()) return s;
        }
        return vals[vals.length - 1];
    }

    private static <V> Map<String, V> inheritLayerMap(Map<String, V> base, boolean dropLongPress) {
        if (base == null || base.isEmpty()) return base;
        if (!dropLongPress || !base.containsKey("long_press")) return base;
        Map<String, V> copy = new LinkedHashMap<>(base);
        copy.remove("long_press");
        return copy;
    }

    private static boolean eqStr(String a, String b) {
        if (a == null) return b == null;
        return a.equals(b);
    }

    private static long orDefault(long val, long fallback) {
        return val != 0L ? val : fallback;
    }

    public static long[] parseStateList(String expr) {
        if (expr == null || expr.trim().isEmpty()) return new long[0];
        String[] parts = expr.split(",");
        List<Long> vals = new ArrayList<>();
        for (String p : parts) {
            String t = p.trim();
            if (t.isEmpty() || "NONE".equalsIgnoreCase(t) || "BASE".equalsIgnoreCase(t)) continue;
            long v = GboardBridge.parseKeyboardState(t);
            if (v != 0L) vals.add(v);
        }
        long[] out = new long[vals.size()];
        for (int i = 0; i < vals.size(); i++) out[i] = vals.get(i);
        return out;
    }

    public static long parseStateMask(String expr) {
        long mask = 0L;
        for (long v : parseStateList(expr)) {
            mask |= v;
        }
        return mask;
    }
}
