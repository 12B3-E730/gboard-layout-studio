package com.custom.gboard;

import com.google.android.libraries.inputmethod.metadata.ActionDef;
import com.google.android.libraries.inputmethod.metadata.KeyMappingDef;
import com.google.android.libraries.inputmethod.metadata.SoftKeyDef;

public final class GboardBridge {
    private GboardBridge() {}

    public static int resolveKeyCode(String name) { return 0; }
    public static long parseKeyboardState(String expr) { return 0L; }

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
    ) { return new ActionDef(); }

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
    ) { return new SoftKeyDef(); }

    public static Object createKeyMappingBuilder() { return null; }
    public static void addKeyMapping(Object builder, int viewId, SoftKeyDef sk, long[] states) {}
    public static KeyMappingDef finishKeyMapping(Object builder) { return null; }
    public static long[] getMappingEntryStates(KeyMappingDef km, int viewId) { return null; }
    public static SoftKeyDef getMappingSoftKey(KeyMappingDef km, int viewId, long state) { return null; }
    public static ActionDef[] getSoftKeyActions(SoftKeyDef sk) { return new ActionDef[0]; }
    public static String[] getSoftKeyLabels(SoftKeyDef sk) { return new String[0]; }
    public static int[] getSoftKeyLabelLocs(SoftKeyDef sk) { return new int[0]; }
    public static int[] getSoftKeyIconIds(SoftKeyDef sk) { return new int[0]; }
    public static int[] getSoftKeyIconLocs(SoftKeyDef sk) { return new int[0]; }
    public static float getSoftKeySpan(SoftKeyDef sk) { return 1.0f; }
    public static String getSoftKeyPopupTiming(SoftKeyDef sk) { return "ON_GESTURE"; }
    public static String getSoftKeySlideSensitivity(SoftKeyDef sk) { return "NO_SLIDE"; }
    public static boolean getSoftKeyDisableLiftToTap(SoftKeyDef sk) { return false; }
    public static boolean getSoftKeyMultiTouch(SoftKeyDef sk) { return false; }
    public static String getActionTypeName(ActionDef act) { return "PRESS"; }
    public static int getActionPopupLayoutId(ActionDef act) { return 0; }
    public static boolean isActionOnDown(ActionDef act) { return false; }
    public static boolean isActionRepeatable(ActionDef act) { return false; }
}
