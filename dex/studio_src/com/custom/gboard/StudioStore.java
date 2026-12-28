package com.custom.gboard;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.content.res.AssetManager;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

public final class StudioStore {
    private static final String DIR_STUDIO = "gl_studio";
    private static final String DIR_LAYOUTS = "layouts";
    private static final String DIR_FONTS = "fonts";
    private static final String FILE_INDEX = "index.json";
    private static final AtomicInteger sMemRevision = new AtomicInteger(1);

    private StudioStore() {}

    public static final int MUX_SCHEMA_VERSION = 4;

    public static final class StudioIndex {
        public String activeLayoutId = "";
        public List<String> enabledIds = new ArrayList<>();
        public List<String> pinnedIds = new ArrayList<>();
        public List<String> recentIds = new ArrayList<>();
        public Map<String, String> autoRules = new LinkedHashMap<>();
        public String quickBarMode = "always"; // "always" | "pinned" | "hidden"
        public int revision = 1;
        public boolean pendingSubtypeSync = false;
        public boolean studioUserActive = false;
        public int muxSchemaVersion = 0;
    }

    public static final class EditorMatch {
        public final LayoutSpec spec;
        public final String matchedRuleKey;

        EditorMatch(LayoutSpec spec, String matchedRuleKey) {
            this.spec = spec;
            this.matchedRuleKey = matchedRuleKey;
        }
    }

    static File resolveRootDir(Context ctx) {
        Context storageCtx = ctx.getApplicationContext();
        if (storageCtx == null) storageCtx = ctx;
        return new File(storageCtx.getFilesDir(), DIR_STUDIO);
    }

    public static File getRootDir(Context ctx) {
        return resolveRootDir(ctx);
    }

    private static File getLayoutsDir(Context ctx) {
        File d = new File(resolveRootDir(ctx), DIR_LAYOUTS);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File getFontsDir(Context ctx) {
        File d = new File(resolveRootDir(ctx), DIR_FONTS);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static synchronized void ensureInitialized(Context ctx) {
        File root = resolveRootDir(ctx);
        if (!root.exists()) root.mkdirs();
        File layoutsDir = getLayoutsDir(ctx);
        File[] existing = layoutsDir.listFiles();
        if (existing != null) {
            for (File ef : existing) {
                if (ef.isFile() && ef.getName().endsWith(".json")) {
                    return;
                }
            }
        }
        String firstId = null;
        List<String> seededIds = new ArrayList<>();
        try {
            AssetManager am = ctx.getAssets();
            String[] presets = am.list("gl_studio/presets");
            if (presets != null) {
                java.util.Arrays.sort(presets);
                for (String p : presets) {
                    if (!p.endsWith(".json")) continue;
                    String raw;
                    try (InputStream is = am.open("gl_studio/presets/" + p)) {
                        raw = readStream(is);
                    }
                    LayoutSpec spec = StudioJsonCodec.fromJsonString(raw);
                    if (spec.studioId == null || spec.studioId.isEmpty()) {
                        spec.studioId = sanitizeId(p.substring(0, p.length() - 5));
                    }
                    saveLayoutInternal(ctx, spec, false);
                    seededIds.add(spec.studioId);
                    if (firstId == null || p.contains("full_feature") || p.contains("qwerty")) {
                        firstId = spec.studioId;
                    }
                }
            }
        } catch (Throwable ignored) {}

        if (firstId == null) {
            LayoutSpec fallback = buildStarterQwerty();
            saveLayoutInternal(ctx, fallback, false);
            firstId = fallback.studioId;
            seededIds.add(firstId);
        }
        StudioIndex idx = loadIndex(ctx);
        boolean dirtyIdx = false;
        if (idx.activeLayoutId == null || idx.activeLayoutId.isEmpty()) {
            idx.activeLayoutId = firstId;
            dirtyIdx = true;
        }
        if (idx.pinnedIds.isEmpty() && !seededIds.isEmpty()) {
            idx.pinnedIds.addAll(seededIds);
            dirtyIdx = true;
        }
        if (idx.enabledIds.isEmpty() && !seededIds.isEmpty()) {
            idx.enabledIds.addAll(seededIds);
            dirtyIdx = true;
        }
        if (dirtyIdx) {
            saveIndex(ctx, idx);
            publishDynamicShortcuts(ctx);
        }
    }

    public static int getRevision(Context ctx) {
        int disk = loadIndex(ctx).revision;
        return Math.max(disk, sMemRevision.get());
    }

    public static synchronized StudioIndex loadIndex(Context ctx) {
        StudioIndex idx = new StudioIndex();
        File f = new File(resolveRootDir(ctx), FILE_INDEX);
        if (f.isFile()) {
            try {
                JSONObject o = new JSONObject(readFile(f));
                idx.activeLayoutId = optStr(o, "active_layout_id", "");
                idx.revision = o.optInt("revision", 1);
                String qb = optStr(o, "quick_bar_mode", "always");
                if ("always".equals(qb) || "pinned".equals(qb) || "hidden".equals(qb)) {
                    idx.quickBarMode = qb;
                }
                JSONObject sb = o.optJSONObject("slot_bindings");
                if (idx.activeLayoutId.isEmpty() && sb != null) {
                    idx.activeLayoutId = optStr(sb, "gl_studio_prime", "");
                    if (idx.activeLayoutId.isEmpty()) {
                        Iterator<String> sit = sb.keys();
                        while (sit.hasNext() && idx.activeLayoutId.isEmpty()) {
                            idx.activeLayoutId = optStr(sb, sit.next(), "");
                        }
                    }
                }
                JSONArray pinArr = o.optJSONArray("pinned_ids");
                if (pinArr != null) {
                    LinkedHashSet<String> seen = new LinkedHashSet<>();
                    for (int i = 0; i < pinArr.length(); i++) {
                        String pid = pinArr.isNull(i) ? "" : pinArr.optString(i, "");
                        if (!pid.isEmpty() && seen.add(pid)) idx.pinnedIds.add(pid);
                    }
                } else if (sb != null) {
                    LinkedHashSet<String> seen = new LinkedHashSet<>();
                    String[] legacyKeys = {"gl_studio_prime", "gl_studio_slot_2", "gl_studio_slot_3", "gl_studio_slot_4"};
                    for (String lk : legacyKeys) {
                        String pid = optStr(sb, lk, "");
                        if (!pid.isEmpty() && seen.add(pid)) idx.pinnedIds.add(pid);
                    }
                    Iterator<String> sit = sb.keys();
                    while (sit.hasNext()) {
                        String pid = optStr(sb, sit.next(), "");
                        if (!pid.isEmpty() && seen.add(pid)) idx.pinnedIds.add(pid);
                    }
                }
                JSONArray enArr = o.optJSONArray("enabled_ids");
                if (enArr != null) {
                    LinkedHashSet<String> seenEn = new LinkedHashSet<>();
                    for (int i = 0; i < enArr.length(); i++) {
                        String eid = enArr.isNull(i) ? "" : enArr.optString(i, "");
                        if (!eid.isEmpty() && seenEn.add(eid)) idx.enabledIds.add(eid);
                    }
                } else {
                    LinkedHashSet<String> seenEn = new LinkedHashSet<>();
                    if (!idx.activeLayoutId.isEmpty() && seenEn.add(idx.activeLayoutId)) {
                        idx.enabledIds.add(idx.activeLayoutId);
                    }
                    for (String pid : idx.pinnedIds) {
                        if (!pid.isEmpty() && seenEn.add(pid)) idx.enabledIds.add(pid);
                    }
                }
                JSONArray recArr = o.optJSONArray("recent_ids");
                if (recArr != null) {
                    LinkedHashSet<String> seen = new LinkedHashSet<>();
                    for (int i = 0; i < recArr.length(); i++) {
                        String rid = recArr.isNull(i) ? "" : recArr.optString(i, "");
                        if (!rid.isEmpty() && seen.add(rid)) idx.recentIds.add(rid);
                    }
                }
                JSONObject ar = o.optJSONObject("auto_rules");
                if (ar != null) {
                    Iterator<String> it = ar.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        String v = optStr(ar, k, "");
                        if (!k.isEmpty() && !v.isEmpty()) idx.autoRules.put(k, v);
                    }
                }
                idx.pendingSubtypeSync = o.optBoolean("pending_subtype_sync", false);
                idx.studioUserActive = o.optBoolean("studio_user_active", false);
                idx.muxSchemaVersion = o.optInt("mux_schema_version", 0);
            } catch (Throwable t) {
                backupCorruptIndex(f);
                android.util.Log.e("GboardStudio", "Corrupt index.json backed up to .corrupt.bak", t);
            }
        }
        return idx;
    }

    private static void backupCorruptIndex(File f) {
        try {
            File bak = new File(f.getParentFile(), FILE_INDEX + ".corrupt.bak");
            if (f.isFile()) {
                if (bak.exists()) bak.delete();
                if (!f.renameTo(bak)) {
                    try (FileInputStream fis = new FileInputStream(f);
                         FileOutputStream fos = new FileOutputStream(bak)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = fis.read(buf)) > 0) fos.write(buf, 0, n);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static String optStr(JSONObject o, String k, String def) {
        if (o == null || !o.has(k) || o.isNull(k)) return def;
        return o.optString(k, def);
    }

    public static synchronized void saveIndexRaw(Context ctx, StudioIndex idx) {
        saveIndex(ctx, idx);
    }

    private static synchronized void saveIndex(Context ctx, StudioIndex idx) {
        idx.revision = Math.max(idx.revision, sMemRevision.get());
        try {
            JSONObject o = new JSONObject();
            o.put("active_layout_id", idx.activeLayoutId);
            o.put("revision", idx.revision);
            o.put("quick_bar_mode", idx.quickBarMode);
            o.put("enabled_ids", new JSONArray(idx.enabledIds));
            o.put("pinned_ids", new JSONArray(idx.pinnedIds));
            o.put("recent_ids", new JSONArray(idx.recentIds));
            o.put("auto_rules", new JSONObject(idx.autoRules));
            o.put("pending_subtype_sync", idx.pendingSubtypeSync);
            o.put("studio_user_active", idx.studioUserActive);
            o.put("mux_schema_version", idx.muxSchemaVersion);
            atomicWrite(new File(resolveRootDir(ctx), FILE_INDEX), o.toString(2));
        } catch (Throwable t) {
            android.util.Log.e("GboardStudio", "Failed to save index.json", t);
        }
    }

    public static synchronized boolean isPendingSubtypeSync(Context ctx) {
        return loadIndex(ctx).pendingSubtypeSync;
    }

    public static synchronized void setPendingSubtypeSync(Context ctx, boolean pending) {
        StudioIndex idx = loadIndex(ctx);
        if (idx.pendingSubtypeSync != pending) {
            idx.pendingSubtypeSync = pending;
            saveIndex(ctx, idx);
        }
    }

    public static synchronized boolean isStudioUserActive(Context ctx) {
        return loadIndex(ctx).studioUserActive;
    }

    public static synchronized void markStudioUserActive(Context ctx, boolean requestSyncIfUnset) {
        StudioIndex idx = loadIndex(ctx);
        boolean changed = false;
        if (!idx.studioUserActive) {
            idx.studioUserActive = true;
            if (requestSyncIfUnset) idx.pendingSubtypeSync = true;
            changed = true;
        }
        if (idx.muxSchemaVersion < MUX_SCHEMA_VERSION && requestSyncIfUnset && !idx.pendingSubtypeSync) {
            idx.pendingSubtypeSync = true;
            changed = true;
        }
        if (changed) {
            saveIndex(ctx, idx);
        }
    }

    public static synchronized int getMuxSchemaVersion(Context ctx) {
        return loadIndex(ctx).muxSchemaVersion;
    }

    public static synchronized void markMuxSynced(Context ctx) {
        StudioIndex idx = loadIndex(ctx);
        if (idx.pendingSubtypeSync || idx.muxSchemaVersion < MUX_SCHEMA_VERSION) {
            idx.pendingSubtypeSync = false;
            idx.muxSchemaVersion = MUX_SCHEMA_VERSION;
            saveIndex(ctx, idx);
        }
    }

    public static synchronized List<LayoutSpec> listLayouts(Context ctx) {
        ensureInitialized(ctx);
        List<LayoutSpec> out = new ArrayList<>();
        File[] files = getLayoutsDir(ctx).listFiles();
        if (files != null) {
            for (File f : files) {
                if (!f.isFile() || !f.getName().endsWith(".json")) continue;
                try {
                    LayoutSpec s = StudioJsonCodec.fromJsonString(readFile(f));
                    if (s.studioId == null || s.studioId.isEmpty()) {
                        String fn = f.getName();
                        s.studioId = fn.substring(0, fn.length() - 5);
                    }
                    out.add(s);
                } catch (Throwable ignored) {}
            }
        }
        Collections.sort(out, new Comparator<LayoutSpec>() {
            @Override
            public int compare(LayoutSpec a, LayoutSpec b) {
                return Long.compare(b.updatedAtMs, a.updatedAtMs);
            }
        });
        return out;
    }

    public static synchronized LayoutSpec loadLayout(Context ctx, String studioId) {
        ensureInitialized(ctx);
        if (studioId != null && !studioId.isEmpty()) {
            File f = new File(getLayoutsDir(ctx), sanitizeId(studioId) + ".json");
            if (f.isFile()) {
                try {
                    LayoutSpec s = StudioJsonCodec.fromJsonString(readFile(f));
                    if (s.studioId == null || s.studioId.isEmpty()) s.studioId = studioId;
                    return s;
                } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    public static synchronized LayoutSpec resolveActiveLayout(Context ctx) {
        return resolveForEditor(ctx, null).spec;
    }

    public static EditorMatch resolveForEditor(Context ctx, EditorInfo ei) {
        LayoutSpec spec;
        String matchedRule = null;
        boolean needsNotify = false;
        synchronized (StudioStore.class) {
            ensureInitialized(ctx);
            StudioIndex idx = loadIndex(ctx);
            String targetId = null;

            if (ei != null && !idx.autoRules.isEmpty()) {
                String[] cands = resolveAutoRuleCandidates(ei);
                for (String cand : cands) {
                    String mapped = idx.autoRules.get(cand);
                    if (mapped != null && !mapped.isEmpty() && loadLayout(ctx, mapped) != null) {
                        matchedRule = cand;
                        targetId = mapped;
                        break;
                    }
                }
            }
            if (targetId == null || targetId.isEmpty()) {
                targetId = idx.activeLayoutId;
            }
            spec = loadLayout(ctx, targetId);
            if (spec == null) {
                List<LayoutSpec> all = listLayouts(ctx);
                if (!all.isEmpty()) {
                    spec = all.get(0);
                    idx.activeLayoutId = spec.studioId;
                    saveIndex(ctx, idx);
                } else {
                    spec = buildStarterQwerty();
                    if (saveLayoutLocked(ctx, spec, true)) {
                        setActiveLayoutLocked(ctx, spec.studioId);
                        needsNotify = true;
                    }
                }
            }
        }
        if (needsNotify) {
            publishDynamicShortcuts(ctx);
            notifySubtypesChanged(ctx);
        }
        return new EditorMatch(spec, matchedRule);
    }

    public static String[] resolveAutoRuleCandidates(EditorInfo ei) {
        if (ei == null) return new String[0];
        List<String> keys = new ArrayList<>();
        if (ei.packageName != null && !ei.packageName.isEmpty()) {
            keys.add("pkg:" + ei.packageName);
        }
        int cls = ei.inputType & InputType.TYPE_MASK_CLASS;
        int var = ei.inputType & InputType.TYPE_MASK_VARIATION;
        if (cls == InputType.TYPE_CLASS_NUMBER) {
            keys.add("type:number");
            if ((var & InputType.TYPE_NUMBER_VARIATION_PASSWORD) != 0) {
                keys.add("type:password");
            }
        } else if (cls == InputType.TYPE_CLASS_PHONE) {
            keys.add("type:phone");
        } else if (cls == InputType.TYPE_CLASS_TEXT) {
            if (var == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || var == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS) {
                keys.add("type:email");
            } else if (var == InputType.TYPE_TEXT_VARIATION_URI) {
                keys.add("type:uri");
            } else if (var == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || var == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) {
                keys.add("type:password");
            }
            if ((ei.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0) {
                keys.add("type:multiline");
            }
        }
        return keys.toArray(new String[0]);
    }

    public static void saveLayout(Context ctx, LayoutSpec spec) {
        saveLayoutInternal(ctx, spec, true);
    }

    private static void saveLayoutInternal(Context ctx, LayoutSpec spec, boolean bumpRev) {
        boolean shouldNotify;
        synchronized (StudioStore.class) {
            shouldNotify = saveLayoutLocked(ctx, spec, bumpRev);
        }
        if (shouldNotify) {
            publishDynamicShortcuts(ctx);
            notifySubtypesChanged(ctx);
        }
    }

    private static String readStudioIdFromFile(File f) {
        try {
            JSONObject o = new JSONObject(readFile(f));
            return optStr(o, "_studio_id", "");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean saveLayoutLocked(Context ctx, LayoutSpec spec, boolean bumpRev) {
        if (spec.studioId == null || spec.studioId.isEmpty()) {
            spec.studioId = generateId(spec.variant != null ? spec.variant : spec.name);
        }
        File layoutsDir = getLayoutsDir(ctx);
        String safeKey = sanitizeId(spec.studioId);
        File f = new File(layoutsDir, safeKey + ".json");
        if (f.isFile()) {
            String existingId = readStudioIdFromFile(f);
            if (existingId != null && !existingId.isEmpty() && !existingId.equals(spec.studioId)) {
                int suffix = 2;
                while (true) {
                    String candId = safeKey + "_" + suffix;
                    File candFile = new File(layoutsDir, candId + ".json");
                    if (!candFile.isFile()) {
                        spec.studioId = candId;
                        f = candFile;
                        break;
                    }
                    suffix++;
                }
            }
        }
        spec.updatedAtMs = System.currentTimeMillis();
        boolean saved = false;
        try {
            atomicWrite(f, StudioJsonCodec.toJsonString(spec, true));
            saved = true;
        } catch (Throwable t) {
            android.util.Log.e("GboardStudio", "Failed to save layout " + spec.studioId, t);
        }
        if (saved && bumpRev) {
            StudioIndex idx = loadIndex(ctx);
            idx.revision = Math.max(idx.revision + 1, sMemRevision.incrementAndGet());
            idx.studioUserActive = true;
            idx.pendingSubtypeSync = true;
            saveIndex(ctx, idx);
            return true;
        }
        return false;
    }

    public static void setActiveLayout(Context ctx, String studioId) {
        synchronized (StudioStore.class) {
            setActiveLayoutLocked(ctx, studioId);
        }
        publishDynamicShortcuts(ctx);
        notifySubtypesChanged(ctx);
    }

    private static void setActiveLayoutLocked(Context ctx, String studioId) {
        StudioIndex idx = loadIndex(ctx);
        idx.activeLayoutId = studioId != null ? studioId : "";
        if (!idx.activeLayoutId.isEmpty()) {
            if (!idx.enabledIds.contains(idx.activeLayoutId)) {
                idx.enabledIds.add(idx.activeLayoutId);
            }
            idx.recentIds.remove(idx.activeLayoutId);
            idx.recentIds.add(0, idx.activeLayoutId);
            while (idx.recentIds.size() > 25) {
                idx.recentIds.remove(idx.recentIds.size() - 1);
            }
        }
        idx.revision = Math.max(idx.revision + 1, sMemRevision.incrementAndGet());
        idx.studioUserActive = true;
        idx.pendingSubtypeSync = true;
        saveIndex(ctx, idx);
    }

    public static boolean toggleEnabled(Context ctx, String studioId) {
        if (studioId == null || studioId.isEmpty()) return false;
        boolean nowEnabled;
        synchronized (StudioStore.class) {
            nowEnabled = toggleEnabledLocked(ctx, studioId);
        }
        publishDynamicShortcuts(ctx);
        notifySubtypesChanged(ctx);
        return nowEnabled;
    }

    private static boolean toggleEnabledLocked(Context ctx, String studioId) {
        StudioIndex idx = loadIndex(ctx);
        boolean nowEnabled;
        if (idx.enabledIds.contains(studioId)) {
            idx.enabledIds.remove(studioId);
            if (studioId.equals(idx.activeLayoutId)) {
                idx.activeLayoutId = !idx.enabledIds.isEmpty() ? idx.enabledIds.get(0) : "";
            }
            nowEnabled = false;
        } else {
            idx.enabledIds.add(studioId);
            if (idx.activeLayoutId == null || idx.activeLayoutId.isEmpty()) {
                idx.activeLayoutId = studioId;
            }
            idx.recentIds.remove(studioId);
            idx.recentIds.add(0, studioId);
            while (idx.recentIds.size() > 25) {
                idx.recentIds.remove(idx.recentIds.size() - 1);
            }
            nowEnabled = true;
        }
        idx.revision = Math.max(idx.revision + 1, sMemRevision.incrementAndGet());
        idx.studioUserActive = true;
        idx.pendingSubtypeSync = true;
        saveIndex(ctx, idx);
        return nowEnabled;
    }

    public static void setLayoutEnabled(Context ctx, String studioId, boolean enabled) {
        if (studioId == null || studioId.isEmpty()) return;
        boolean changed = false;
        synchronized (StudioStore.class) {
            StudioIndex idx = loadIndex(ctx);
            boolean currentlyEnabled = idx.enabledIds.contains(studioId);
            if (currentlyEnabled != enabled) {
                toggleEnabledLocked(ctx, studioId);
                changed = true;
            }
        }
        if (changed) {
            publishDynamicShortcuts(ctx);
            notifySubtypesChanged(ctx);
        }
    }

    public static synchronized boolean togglePin(Context ctx, String studioId) {
        if (studioId == null || studioId.isEmpty()) return false;
        StudioIndex idx = loadIndex(ctx);
        boolean pinned;
        if (idx.pinnedIds.contains(studioId)) {
            idx.pinnedIds.remove(studioId);
            pinned = false;
        } else {
            idx.pinnedIds.add(studioId);
            pinned = true;
        }
        idx.revision = Math.max(idx.revision + 1, sMemRevision.incrementAndGet());
        saveIndex(ctx, idx);
        publishDynamicShortcuts(ctx);
        return pinned;
    }

    public static synchronized void setQuickBarMode(Context ctx, String mode) {
        if (!"always".equals(mode) && !"pinned".equals(mode) && !"hidden".equals(mode)) {
            mode = "always";
        }
        StudioIndex idx = loadIndex(ctx);
        idx.quickBarMode = mode;
        idx.revision = Math.max(idx.revision + 1, sMemRevision.incrementAndGet());
        saveIndex(ctx, idx);
    }

    public static void reorderEnabledIds(Context ctx, List<String> newOrder) {
        if (newOrder == null || newOrder.isEmpty()) return;
        synchronized (StudioStore.class) {
            StudioIndex idx = loadIndex(ctx);
            LinkedHashSet<String> clean = new LinkedHashSet<>();
            for (String id : newOrder) {
                if (id != null && !id.isEmpty()) clean.add(id);
            }
            for (String old : idx.enabledIds) clean.add(old);
            idx.enabledIds = new ArrayList<>(clean);
            idx.revision = Math.max(idx.revision + 1, sMemRevision.incrementAndGet());
            idx.studioUserActive = true;
            idx.pendingSubtypeSync = true;
            saveIndex(ctx, idx);
        }
        publishDynamicShortcuts(ctx);
        notifySubtypesChanged(ctx);
    }

    public static boolean isDevLabels(Context ctx) {
        if (ctx == null) return false;
        try {
            return ctx.getSharedPreferences("gl_studio_prefs", Context.MODE_PRIVATE).getBoolean("dev_labels", false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void setDevLabels(Context ctx, boolean enabled) {
        if (ctx == null) return;
        try {
            ctx.getSharedPreferences("gl_studio_prefs", Context.MODE_PRIVATE).edit().putBoolean("dev_labels", enabled).apply();
        } catch (Throwable ignored) {}
    }

    public static Map<String, Object> exportPrefsSnapshot(Context ctx) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (ctx == null) return out;
        try {
            android.content.SharedPreferences sp = ctx.getSharedPreferences("gl_studio_prefs", Context.MODE_PRIVATE);
            Map<String, ?> all = sp.getAll();
            if (all != null) {
                for (Map.Entry<String, ?> en : all.entrySet()) {
                    String k = en.getKey();
                    Object v = en.getValue();
                    if (k == null || v == null) continue;
                    if (v instanceof Boolean || v instanceof Integer || v instanceof Long
                        || v instanceof Float || v instanceof String) {
                        out.put(k, v);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static void importPrefsSnapshot(Context ctx, Map<String, Object> prefs, boolean overwrite) {
        if (ctx == null) return;
        try {
            android.content.SharedPreferences sp = ctx.getSharedPreferences("gl_studio_prefs", Context.MODE_PRIVATE);
            android.content.SharedPreferences.Editor ed = sp.edit();
            if (overwrite) {
                ed.clear();
            }
            if (prefs != null) {
                for (Map.Entry<String, Object> en : prefs.entrySet()) {
                    String k = en.getKey();
                    Object v = en.getValue();
                    if (k == null || v == null) continue;
                    if (v instanceof Boolean) {
                        ed.putBoolean(k, (Boolean) v);
                    } else if (v instanceof Integer) {
                        ed.putInt(k, (Integer) v);
                    } else if (v instanceof Long) {
                        ed.putLong(k, (Long) v);
                    } else if (v instanceof Float) {
                        ed.putFloat(k, (Float) v);
                    } else if (v instanceof Double) {
                        ed.putFloat(k, ((Double) v).floatValue());
                    } else if (v instanceof String) {
                        ed.putString(k, (String) v);
                    }
                }
            }
            ed.apply();
        } catch (Throwable ignored) {}
    }

    public static void saveKeyboardThemeColors(
        Context ctx, boolean night, int boardBg, int charBg, int darkBg, int actionBg, int charText, int funcText
    ) {
        if (ctx == null) return;
        try {
            String pfx = night ? "kb_dark_" : "kb_light_";
            ctx.getSharedPreferences("gl_studio_prefs", Context.MODE_PRIVATE).edit()
                .putBoolean(pfx + "set", true)
                .putInt(pfx + "board", boardBg)
                .putInt(pfx + "char", charBg)
                .putInt(pfx + "dark", darkBg)
                .putInt(pfx + "action", actionBg)
                .putInt(pfx + "chartxt", charText)
                .putInt(pfx + "functxt", funcText)
                .apply();
        } catch (Throwable ignored) {}
    }

    public static int[] loadKeyboardThemeColors(Context ctx, boolean night) {
        if (ctx == null) return null;
        try {
            String pfx = night ? "kb_dark_" : "kb_light_";
            android.content.SharedPreferences sp = ctx.getSharedPreferences("gl_studio_prefs", Context.MODE_PRIVATE);
            if (!sp.getBoolean(pfx + "set", false)) return null;
            return new int[] {
                sp.getInt(pfx + "board", 0),
                sp.getInt(pfx + "char", 0),
                sp.getInt(pfx + "dark", 0),
                sp.getInt(pfx + "action", 0),
                sp.getInt(pfx + "chartxt", 0),
                sp.getInt(pfx + "functxt", 0)
            };
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static synchronized void setAutoRule(Context ctx, String ruleKey, String studioId) {
        if (ruleKey == null || ruleKey.trim().isEmpty()) return;
        StudioIndex idx = loadIndex(ctx);
        String k = ruleKey.trim();
        if (studioId == null || studioId.isEmpty()) {
            idx.autoRules.remove(k);
        } else {
            idx.autoRules.put(k, studioId);
        }
        idx.revision = Math.max(idx.revision + 1, sMemRevision.incrementAndGet());
        saveIndex(ctx, idx);
    }

    public static List<LayoutSpec> resolveEnabledLayouts(Context ctx, StudioIndex idx) {
        List<LayoutSpec> all = listLayouts(ctx);
        if (all.isEmpty()) return all;
        Map<String, LayoutSpec> byId = new LinkedHashMap<>();
        for (LayoutSpec s : all) byId.put(s.studioId, s);
        List<LayoutSpec> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        if (idx != null) {
            for (String eid : idx.enabledIds) {
                LayoutSpec s = byId.get(eid);
                if (s != null && seen.add(s.studioId)) out.add(s);
            }
            if (idx.activeLayoutId != null && !idx.activeLayoutId.isEmpty() && !seen.contains(idx.activeLayoutId)) {
                LayoutSpec act = byId.get(idx.activeLayoutId);
                if (act != null && seen.add(act.studioId)) out.add(0, act);
            }
        }
        if (out.isEmpty()) out.add(all.get(0));
        return out;
    }

    public static List<LayoutSpec> resolveRotationList(Context ctx, StudioIndex idx) {
        List<LayoutSpec> all = listLayouts(ctx);
        if (idx != null && !idx.pinnedIds.isEmpty()) {
            Map<String, LayoutSpec> byId = new LinkedHashMap<>();
            for (LayoutSpec s : all) byId.put(s.studioId, s);
            List<LayoutSpec> pinned = new ArrayList<>();
            for (String pid : idx.pinnedIds) {
                LayoutSpec s = byId.get(pid);
                if (s != null) pinned.add(s);
            }
            if (!pinned.isEmpty()) return pinned;
        }
        if (idx != null && !idx.enabledIds.isEmpty()) {
            return resolveEnabledLayouts(ctx, idx);
        }
        return all;
    }

    public static boolean deleteLayout(Context ctx, String studioId) {
        if (studioId == null || studioId.isEmpty()) return false;
        boolean ok;
        synchronized (StudioStore.class) {
            File f = new File(getLayoutsDir(ctx), sanitizeId(studioId) + ".json");
            ok = f.delete();
            StudioIndex idx = loadIndex(ctx);
            idx.enabledIds.remove(studioId);
            if (studioId.equals(idx.activeLayoutId)) {
                idx.activeLayoutId = !idx.enabledIds.isEmpty() ? idx.enabledIds.get(0) : "";
            }
            idx.pinnedIds.remove(studioId);
            idx.recentIds.remove(studioId);
            Iterator<Map.Entry<String, String>> it = idx.autoRules.entrySet().iterator();
            while (it.hasNext()) {
                if (studioId.equals(it.next().getValue())) it.remove();
            }
            idx.revision = Math.max(idx.revision + 1, sMemRevision.incrementAndGet());
            idx.studioUserActive = true;
            idx.pendingSubtypeSync = true;
            saveIndex(ctx, idx);
        }
        publishDynamicShortcuts(ctx);
        notifySubtypesChanged(ctx);
        return ok;
    }

    public static void syncSubtypes(Context ctx) {
        notifySubtypesChanged(ctx);
    }

    public static void notifySubtypesChanged(Context ctx) {
        try {
            Class<?> cls = Class.forName("com.custom.gboard.StudioSubtypeMux");
            cls.getMethod("syncEnabledSubtypes", Context.class).invoke(null, ctx);
        } catch (Throwable ignored) {}
    }

    public static void publishDynamicShortcuts(Context ctx) {
        if (android.os.Build.VERSION.SDK_INT < 25 || ctx == null) return;
        try {
            ShortcutManager sm = ctx.getSystemService(ShortcutManager.class);
            if (sm == null) return;
            int maxCnt = Math.max(0, sm.getMaxShortcutCountPerActivity() - 1);
            if (maxCnt == 0) maxCnt = 3;
            StudioIndex idx = loadIndex(ctx);
            List<LayoutSpec> targets = resolveRotationList(ctx, idx);
            List<ShortcutInfo> out = new ArrayList<>();
            String pkg = ctx.getPackageName();
            for (int i = 0; i < targets.size() && out.size() < maxCnt; i++) {
                LayoutSpec sp = targets.get(i);
                Intent intent = new Intent("android.intent.action.VIEW");
                intent.setClassName(pkg, "com.custom.gboard.ui.LayoutStudioActivity");
                intent.putExtra("switch_layout_id", sp.studioId);
                ShortcutInfo info = new ShortcutInfo.Builder(ctx, "studio_" + sanitizeId(sp.studioId))
                    .setShortLabel(sp.displayName != null && !sp.displayName.isEmpty() ? sp.displayName : sp.variant)
                    .setLongLabel("Switch/Edit: " + sp.displayName)
                    .setIntent(intent)
                    .build();
                out.add(info);
            }
            sm.setDynamicShortcuts(out);
        } catch (Throwable ignored) {}
    }

    public static String generateId(String baseName) {
        String clean = sanitizeId(baseName);
        if (clean.length() > 24) clean = clean.substring(0, 24);
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        return clean + "_" + suffix;
    }

    public static String sanitizeId(String raw) {
        return StudioTextUtils.sanitizeAsciiSlug(raw);
    }

    public static String deriveGroupKey(LayoutSpec spec) {
        if (spec == null) return "Layout";
        if (spec.groupTag != null && !spec.groupTag.trim().isEmpty()) {
            return spec.groupTag.trim();
        }
        String disp = spec.displayName != null ? spec.displayName.trim() : "";
        if (!disp.isEmpty()) {
            String stripped = disp.replaceAll("(?:\\s*(?:\\([^)]*\\)|\\[[^\\]]*\\])|\\s+-\\s+.*)$", "").trim();
            if (!stripped.isEmpty()) {
                return stripped;
            }
            return disp;
        }
        if (spec.variant != null && !spec.variant.trim().isEmpty()) {
            return spec.variant.trim();
        }
        if (spec.name != null && !spec.name.trim().isEmpty()) {
            return spec.name.trim();
        }
        return "Layout";
    }

    public static LayoutSpec duplicateAsVariant(LayoutSpec src, List<LayoutSpec> existing) {
        LayoutSpec copy = (src != null ? src.copy() : buildStarterQwerty());
        java.util.Set<String> existingNames = new java.util.HashSet<>();
        java.util.Set<String> existingSlugs = new java.util.HashSet<>();
        java.util.Set<String> existingIds = new java.util.HashSet<>();
        if (existing != null) {
            for (LayoutSpec ls : existing) {
                if (ls == null) continue;
                if (ls.displayName != null) existingNames.add(ls.displayName.trim().toLowerCase(Locale.ROOT));
                if (ls.variant != null) existingSlugs.add(ls.variant.trim());
                if (ls.name != null) existingSlugs.add(ls.name.trim());
                if (ls.studioId != null) existingIds.add(ls.studioId.trim());
            }
        }
        if (src != null) {
            if (src.displayName != null) existingNames.add(src.displayName.trim().toLowerCase(Locale.ROOT));
            if (src.variant != null) existingSlugs.add(src.variant.trim());
            if (src.name != null) existingSlugs.add(src.name.trim());
            if (src.studioId != null) existingIds.add(src.studioId.trim());
        }

        String baseDisp = (src != null && src.displayName != null && !src.displayName.trim().isEmpty())
            ? src.displayName.trim()
            : ((src != null && src.variant != null && !src.variant.trim().isEmpty()) ? src.variant.trim() : "Layout");
        String newDisp = null;

        java.util.regex.Matcher mDes = java.util.regex.Pattern.compile("^(.*?)\\s*\\(Des([A-Z])\\)$").matcher(baseDisp);
        java.util.regex.Matcher mNum = java.util.regex.Pattern.compile("^(.*?)\\s*\\((v|Var\\s+|Variant\\s+)(\\d+)\\)$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(baseDisp);
        java.util.regex.Matcher mAny = java.util.regex.Pattern.compile("^(.*?)\\s*\\([^)]+\\)$").matcher(baseDisp);

        if (mDes.matches()) {
            String stem = mDes.group(1).trim();
            char start = mDes.group(2).charAt(0);
            for (char ch = (char) (start + 1); ch <= 'Z'; ch++) {
                String cand = stem + " (Des" + ch + ")";
                if (!existingNames.contains(cand.toLowerCase(Locale.ROOT))) {
                    newDisp = cand;
                    break;
                }
            }
            if (newDisp == null) {
                int n = 2;
                while (true) {
                    String cand = stem + " (Var " + n + ")";
                    if (!existingNames.contains(cand.toLowerCase(Locale.ROOT))) {
                        newDisp = cand;
                        break;
                    }
                    n++;
                }
            }
        } else if (mNum.matches()) {
            String stem = mNum.group(1).trim();
            String prefix = mNum.group(2);
            int num = 1;
            try { num = Integer.parseInt(mNum.group(3)); } catch (NumberFormatException ignored) {}
            int n = Math.max(2, num + 1);
            while (true) {
                String cand = stem + " (" + prefix + n + ")";
                if (!existingNames.contains(cand.toLowerCase(Locale.ROOT))) {
                    newDisp = cand;
                    break;
                }
                n++;
            }
        } else if (mAny.matches()) {
            String stem = mAny.group(1).trim();
            if (stem.isEmpty()) stem = baseDisp;
            int n = 2;
            while (true) {
                String cand = stem + " (Var " + n + ")";
                if (!existingNames.contains(cand.toLowerCase(Locale.ROOT))) {
                    newDisp = cand;
                    break;
                }
                n++;
            }
        } else {
            int n = 2;
            while (true) {
                String cand = baseDisp + " (v" + n + ")";
                if (!existingNames.contains(cand.toLowerCase(Locale.ROOT))) {
                    newDisp = cand;
                    break;
                }
                n++;
            }
        }

        String baseSlug = StudioTextUtils.sanitizeAsciiSlug(newDisp);
        String newSlug = baseSlug;
        int suffix = 2;
        while (existingSlugs.contains(newSlug)) {
            newSlug = baseSlug + "_" + suffix;
            suffix++;
        }
        String newId = generateId(newSlug);
        while (existingIds.contains(newId)) {
            newId = generateId(newSlug);
        }

        copy.displayName = newDisp;
        copy.variant = newSlug;
        copy.name = newSlug;
        copy.studioId = newId;
        copy.updatedAtMs = System.currentTimeMillis();
        return copy;
    }

    public static LayoutSpec buildStarterProgrammerColemak() {
        LayoutSpec spec = new LayoutSpec();
        spec.studioId = "programmer_colemak";
        spec.name = "programmer_colemak";
        spec.variant = "programmer_colemak";
        spec.displayName = "Programmer Colemak";
        spec.language = "en-US";
        spec.rows.add(rowChars("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"));
        spec.rows.add(rowChars("q", "w", "f", "p", "g", "j", "l", "u", "y", ";"));
        spec.rows.add(rowChars("a", "r", "s", "t", "d", "h", "n", "e", "i", "o"));
        List<KeySpec> r3 = new ArrayList<>();
        r3.add(makeSpecial("SHIFT", 1.5));
        r3.addAll(rowChars("z", "x", "c", "v", "b", "k", "m"));
        r3.add(makeSpecial("DELETE", 1.5));
        spec.rows.add(r3);
        List<KeySpec> r4 = new ArrayList<>();
        r4.add(makeSpecial("SWITCH_SYMBOLS", 1.3));
        r4.add(makeSpecial("TAB", 1.1));
        r4.add(makeSpecial("ARROW_LEFT", 1.0));
        r4.add(makeSpecial("SPACE", 3.2));
        r4.add(makeSpecial("ARROW_RIGHT", 1.0));
        KeySpec sym = new KeySpec();
        sym.charVal = "/";
        sym.popup = new ArrayList<>(Arrays.asList("{", "}", "(", ")", "[", "]", "<", ">", "_"));
        sym.weight = 1.0;
        r4.add(sym);
        r4.add(makeSpecial("ENTER", 1.4));
        spec.rows.add(r4);
        spec.rows.get(1).get(0).popup = new ArrayList<>(Arrays.asList("~", "`", "!"));
        spec.rows.get(2).get(0).popup = new ArrayList<>(Arrays.asList("@", "&", "|", "\\"));
        return spec;
    }

    public static LayoutSpec buildStarterBlank() {
        LayoutSpec spec = new LayoutSpec();
        spec.studioId = "custom_blank";
        spec.name = "custom_blank";
        spec.variant = "custom_blank";
        spec.displayName = "Blank 4-Row Layout";
        spec.language = "en-GB";
        spec.rows.add(rowChars("a", "b", "c", "d", "e", "f", "g", "h", "i", "j"));
        spec.rows.add(rowChars("k", "l", "m", "n", "o", "p", "q", "r", "s"));
        List<KeySpec> r3 = new ArrayList<>();
        r3.add(makeSpecial("SHIFT", 1.5));
        r3.addAll(rowChars("t", "u", "v", "w", "x", "y", "z"));
        r3.add(makeSpecial("DELETE", 1.5));
        spec.rows.add(r3);
        List<KeySpec> r4 = new ArrayList<>();
        r4.add(makeSpecial("SWITCH_SYMBOLS", 1.5));
        r4.add(makeSpecial("GLOBE_SWITCH", 1.0));
        r4.add(makeSpecial("SPACE", 4.5));
        r4.add(rowChars(".").get(0));
        r4.add(makeSpecial("ENTER", 1.5));
        spec.rows.add(r4);
        return spec;
    }

    public static LayoutSpec buildStarterQwerty() {
        LayoutSpec s = new LayoutSpec();
        s.studioId = "starter_qwerty";
        s.name = "studio_qwerty";
        s.variant = "studio_qwerty";
        s.displayName = "Studio QWERTY";
        s.language = "en-GB";

        List<KeySpec> r0 = new ArrayList<>();
        String[] topChars = {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"};
        String[][] topPop = {{"1"}, {"2"}, {"3", "é", "è", "ê"}, {"4"}, {"5"}, {"6"}, {"7", "ú", "ü"}, {"8", "í"}, {"9", "ó"}, {"0"}};
        for (int i = 0; i < topChars.length; i++) {
            KeySpec k = new KeySpec();
            k.charVal = topChars[i];
            Collections.addAll(k.popup, topPop[i]);
            r0.add(k);
        }
        List<KeySpec> r1 = new ArrayList<>();
        for (String ch : new String[] {"a", "s", "d", "f", "g", "h", "j", "k", "l"}) {
            KeySpec k = new KeySpec();
            k.charVal = ch;
            if ("a".equals(ch)) Collections.addAll(k.popup, "á", "à", "â", "ä");
            if ("s".equals(ch)) Collections.addAll(k.popup, "ß", "ś", "š");
            r1.add(k);
        }
        List<KeySpec> r2 = new ArrayList<>();
        r2.add(makeSpecial("SHIFT", 1.5));
        for (String ch : new String[] {"z", "x", "c", "v", "b", "n", "m"}) {
            KeySpec k = new KeySpec();
            k.charVal = ch;
            if ("c".equals(ch)) Collections.addAll(k.popup, "ç");
            if ("n".equals(ch)) Collections.addAll(k.popup, "ñ");
            r2.add(k);
        }
        r2.add(makeSpecial("DELETE", 1.5));

        List<KeySpec> r3 = new ArrayList<>();
        r3.add(makeSpecial("SWITCH_SYMBOLS", 1.5));
        KeySpec comma = new KeySpec();
        comma.charVal = ",";
        comma.weight = 1.0;
        r3.add(comma);
        KeySpec studioBtn = new KeySpec();
        studioBtn.special = null;
        studioBtn.charVal = "";
        studioBtn.label = "✎";
        studioBtn.keycode = "PLAIN_TEXT";
        studioBtn.intention = "COMMIT";
        studioBtn.data = "@gl_studio:open";
        studioBtn.gestures.put("long_press", "@gl_studio:picker");
        studioBtn.weight = 1.0;
        r3.add(studioBtn);
        r3.add(makeSpecial("SPACE", 4.0));
        KeySpec dot = new KeySpec();
        dot.charVal = ".";
        Collections.addAll(dot.popup, ".com", ".org", "!", "?");
        dot.weight = 1.0;
        r3.add(dot);
        r3.add(makeSpecial("ENTER", 1.5));

        s.rows.add(r0);
        s.rows.add(r1);
        s.rows.add(r2);
        s.rows.add(r3);
        return s;
    }

    public static LayoutSpec buildStarterNumpad() {
        LayoutSpec s = new LayoutSpec();
        s.studioId = "starter_numpad";
        s.name = "studio_numpad";
        s.variant = "studio_numpad";
        s.displayName = "Studio Numpad";
        s.language = "en-GB";
        s.keyboardClass = "com.google.android.apps.inputmethod.latin.keyboard.LatinNumberKeyboard";
        s.sessionStates = "NONE";
        s.gestureTyping = false;

        List<KeySpec> r0 = rowChars("1", "2", "3", "-");
        r0.add(makeSpecial("DELETE", 1.2));
        List<KeySpec> r1 = rowChars("4", "5", "6", "+");
        r1.add(makeSpecial("TAB", 1.2));
        List<KeySpec> r2 = rowChars("7", "8", "9", "/");
        KeySpec eq = new KeySpec();
        eq.charVal = "=";
        r2.add(eq);
        List<KeySpec> r3 = new ArrayList<>();
        r3.add(makeSpecial("SWITCH_SYMBOLS", 1.2));
        KeySpec zero = new KeySpec();
        zero.charVal = "0";
        r3.add(zero);
        KeySpec dot = new KeySpec();
        dot.charVal = ".";
        r3.add(dot);
        r3.add(makeSpecial("SPACE", 1.5));
        r3.add(makeSpecial("ENTER", 1.3));

        s.rows.add(r0);
        s.rows.add(r1);
        s.rows.add(r2);
        s.rows.add(r3);
        return s;
    }

    private static List<KeySpec> rowChars(String... chars) {
        List<KeySpec> list = new ArrayList<>();
        for (String c : chars) {
            KeySpec k = new KeySpec();
            k.charVal = c;
            list.add(k);
        }
        return list;
    }

    public static KeySpec makeSpecial(String specialName, double w) {
        KeySpec k = new KeySpec();
        k.special = specialName;
        k.weight = w;
        return k;
    }

    private static void atomicWrite(File dst, String content) throws Exception {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new java.io.IOException("Failed to create directory: " + parent);
        }
        File tmp = File.createTempFile("." + dst.getName() + ".", ".tmp", parent);
        try {
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
                fos.getFD().sync();
            }
            if (!tmp.renameTo(dst)) {
                throw new java.io.IOException("Atomic rename failed: " + tmp + " -> " + dst);
            }
        } finally {
            if (tmp.exists()) {
                tmp.delete();
            }
        }
    }

    public static String readFile(File f) throws Exception {
        try (FileInputStream fis = new FileInputStream(f)) {
            return readStream(fis);
        }
    }

    public static String readStream(InputStream is) throws Exception {
        try (InputStream in = is) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) baos.write(buf, 0, n);
            return new String(baos.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
