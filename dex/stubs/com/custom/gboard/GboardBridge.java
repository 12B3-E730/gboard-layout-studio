package com.custom.gboard;

import android.content.Context;
import com.google.android.libraries.inputmethod.metadata.ActionDef;
import com.google.android.libraries.inputmethod.metadata.ImeDef;
import com.google.android.libraries.inputmethod.metadata.KeyMappingDef;
import com.google.android.libraries.inputmethod.metadata.KeyboardDef;
import com.google.android.libraries.inputmethod.metadata.KeyboardViewDef;
import com.google.android.libraries.inputmethod.metadata.SoftKeyDef;
import com.google.android.libraries.inputmethod.widgets.SoftKeyView;
import com.google.android.libraries.inputmethod.widgets.SoftKeyboardView;
import java.util.List;
import java.util.Map;

public final class GboardBridge {
    private GboardBridge() {}

    public static int resolveKeyCode(String name) { return 0; }
    public static String keyCodeName(int code) { return null; }
    public static long parseKeyboardState(String expr) { return 0L; }
    public static String formatKeyboardState(long state) { return ""; }

    public static ActionDef buildActionDef(
        String actionTypeName,
        int[] keyCodes,
        String[] intentNames,
        Object[] datas,
        String[] popupLabels,
        int[] popupIcons,
        int popupLayoutId,
        boolean actionOnDown,
        boolean repeatable,
        boolean suppressLongClick
    ) { return null; }

    public static SoftKeyDef buildSoftKeyDef(
        int id,
        int layoutId,
        ActionDef[] actions,
        int[] labelLocs,
        String[] labels,
        int[] iconLocs,
        int[] iconIds,
        String popupTiming,
        String slideSensitivity,
        boolean multiTouch,
        boolean disableLiftToTap,
        float span,
        int alpha,
        String tooltip
    ) { return null; }

    public static Object createKeyMappingBuilder() { return null; }
    public static void addKeyMapping(Object builder, int viewId, SoftKeyDef sk, long[] states) {}
    public static KeyMappingDef finishKeyMapping(Object builder) { return null; }

    public static KeyboardViewDef cloneBodyViewDef(
        KeyboardViewDef template,
        int viewId,
        int layoutId,
        KeyMappingDef keyMapping,
        KeyboardViewDef.MotionEventHandlerInfo[] handlers
    ) { return null; }

    public static KeyboardDef buildKeyboardDef(
        KeyboardDef fallback,
        String className,
        long initialStates,
        float candidateRatio,
        long persistentStates,
        String prefKey,
        long sessionStates,
        KeyboardViewDef[] views
    ) { return null; }

    public static KeyboardViewDef findBodyViewDef(KeyboardDef kbDef) { return null; }
    public static int findBodyViewDefIndex(KeyboardDef kbDef) { return -1; }
    public static boolean isBodyViewDef(KeyboardViewDef viewDef) { return false; }
    public static void attachSoftKeyView(SoftKeyboardView parent, SoftKeyView child, int viewId) {}
    public static void syncSoftKeyboardRatio(SoftKeyboardView parent) {}

    public static KeyboardDef loadStockKeyboardDef(Context ctx, int xmlResId) { return null; }
    public static KeyboardDef loadStockKeyboardDefChain(Context ctx, int[] xmlResIds) { return null; }
    public static KeyboardDef loadStockKeyboardDefChain(Context ctx, int[] xmlResIds, String language, String variant) { return null; }
    public static String getLastStockError() { return ""; }
    public static long[] getMappingEntryStates(KeyMappingDef km, int viewId) { return null; }
    public static SoftKeyDef getMappingSoftKey(KeyMappingDef km, int viewId, long state) { return null; }
    public static ActionDef[] getSoftKeyActions(SoftKeyDef sk) { return null; }
    public static String[] getSoftKeyLabels(SoftKeyDef sk) { return null; }
    public static int[] getSoftKeyLabelLocs(SoftKeyDef sk) { return null; }
    public static int[] getSoftKeyIconIds(SoftKeyDef sk) { return null; }
    public static int[] getSoftKeyIconLocs(SoftKeyDef sk) { return null; }
    public static float getSoftKeySpan(SoftKeyDef sk) { return 1.0f; }
    public static String getSoftKeyPopupTiming(SoftKeyDef sk) { return "ON_GESTURE"; }
    public static String getSoftKeySlideSensitivity(SoftKeyDef sk) { return "NO_SLIDE"; }
    public static boolean getSoftKeyDisableLiftToTap(SoftKeyDef sk) { return false; }
    public static boolean getSoftKeyMultiTouch(SoftKeyDef sk) { return false; }

    public static String getActionTypeName(ActionDef act) { return "PRESS"; }
    public static int getActionPopupLayoutId(ActionDef act) { return 0; }
    public static boolean isActionOnDown(ActionDef act) { return false; }
    public static boolean isActionRepeatable(ActionDef act) { return false; }
    public static int[] getActionKeyCodes(ActionDef act) { return null; }
    public static String[] getActionIntentions(ActionDef act) { return null; }
    public static String[] getActionDataStrings(ActionDef act) { return null; }
    public static String[] getActionPopupLabels(ActionDef act) { return null; }

    public static ImeDef cloneImeDefVariant(ImeDef baseIme, String newVariant) { return null; }
    public static String getImeDefLanguageTag(ImeDef ime) { return null; }
    public static String getImeDefClassName(ImeDef ime) { return null; }
    public static boolean isHandwritingIme(ImeDef ime) { return false; }
    public static int getPrimeFirstXmlId(ImeDef ime) { return 0; }
    public static String lookupImeListCanonicalTag(Object entryManager, String langTag) { return null; }
    public static ImeDef cloneImeDefVariantWithPrime(
        ImeDef baseIme,
        String newVariant,
        int basePrimeXmlId,
        int studioBaseXmlId,
        boolean useBasePrime
    ) { return null; }
    public static ImeDef cloneImeDefVariantWithPrimeAndFlags(
        ImeDef baseIme,
        String newVariant,
        int basePrimeXmlId,
        int studioBaseXmlId,
        boolean useBasePrime,
        boolean suppressAutocorrect,
        boolean suppressSuggestions
    ) { return null; }
    public static Object toImmutableMap(Map<?, ?> map) { return null; }
    public static Object getExistingEntryManager(Context ctx) { return null; }
    public static boolean isEntryManagerReady(Object entryManager) { return false; }
    public static void clearImeDefCache(Object entryManager) {}
    public static List<?> getEnabledImeEntries() { return null; }
    public static String getEntryVariant(Object entry) { return null; }
    public static String getEntryLangTag(Object entry) { return null; }
    public static void commitStudioEntries(
        Object entryManager,
        List<?> baseEntries,
        List<String> targetLangTags,
        List<String> targetVariants
    ) {}
}
