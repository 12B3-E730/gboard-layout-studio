package com.custom.gboard;

import android.content.Context;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/** Minimal compile-only stub so StudioBackupManager compiles on standard JVM without Android SDK. */
public final class StudioStore {
    private StudioStore() {}

    public static void ensureInitialized(Context ctx) {}

    public static File getRootDir(Context ctx) {
        throw new UnsupportedOperationException("Android Context stub");
    }

    public static Map<String, Object> exportPrefsSnapshot(Context ctx) {
        return new LinkedHashMap<>();
    }

    public static void importPrefsSnapshot(Context ctx, Map<String, Object> prefs, boolean overwrite) {}

    public static void syncSubtypes(Context ctx) {}

    public static void publishDynamicShortcuts(Context ctx) {}
}
