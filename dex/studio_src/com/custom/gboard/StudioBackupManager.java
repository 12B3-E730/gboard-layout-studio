package com.custom.gboard;

import android.content.Context;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Full Studio library backup & restore (.zip).
 * Core archive methods (writeBackupArchive, inspectBackupArchive, applyRestoreToDirectory)
 * are pure Java with no Android runtime dependencies so they can be exercised in JVM tests.
 */
public final class StudioBackupManager {
    public static final int BACKUP_SCHEMA_VERSION = 1;

    private static final String ENTRY_MANIFEST = "manifest.json";
    private static final String PREFIX_LAYOUTS = "layouts/";
    private static final String PREFIX_FONTS = "fonts/";
    private static final String ENTRY_INDEX = "prefs/index.json";
    private static final String ENTRY_PREFS = "prefs/studio_prefs.json";
    private static final String DIR_LAYOUTS = "layouts";
    private static final String DIR_FONTS = "fonts";
    private static final String FILE_INDEX = "index.json";

    private static final int MAX_ENTRIES = 2000;
    private static final long MAX_ENTRY_BYTES = 32L * 1024L * 1024L;
    private static final long MAX_TOTAL_BYTES = 128L * 1024L * 1024L;

    public static final class BackupSummary {
        public int schemaVersion = BACKUP_SCHEMA_VERSION;
        public long createdAtMs;
        public int layoutCount;
        public int fontCount;
        public int autoRuleCount;
        public boolean hasPrefs;
        public String appPackage = "";
        public List<String> layoutNames = new ArrayList<>();
        public List<String> warnings = new ArrayList<>();
        public List<String> errors = new ArrayList<>();

        public boolean isValid() {
            return errors.isEmpty();
        }
    }

    public static final class RestoreResult {
        public int layoutsRestored;
        public int fontsRestored;
        public int autoRulesRestored;
        public boolean prefsRestored;
        public List<String> warnings = new ArrayList<>();
    }

    private static final class ParsedArchive {
        BackupSummary summary = new BackupSummary();
        Map<String, byte[]> layouts = new LinkedHashMap<>();
        Map<String, byte[]> fonts = new LinkedHashMap<>();
        JSONObject indexJson;
        Map<String, Object> prefsMap = new LinkedHashMap<>();
        boolean hasPrefsEntry;
        boolean hasIndexEntry;
    }

    private StudioBackupManager() {}

    public static BackupSummary exportBackup(Context ctx, OutputStream out) throws Exception {
        if (ctx == null) throw new IllegalArgumentException("Context is null.");
        StudioStore.ensureInitialized(ctx);
        File rootDir = StudioStore.getRootDir(ctx);
        Map<String, Object> prefs = StudioStore.exportPrefsSnapshot(ctx);
        return writeBackupArchive(rootDir, prefs, ctx.getPackageName(), out);
    }

    public static BackupSummary inspectBackup(Context ctx, File zipFile) throws Exception {
        return inspectBackupArchive(zipFile);
    }

    public static RestoreResult restoreBackup(Context ctx, File zipFile, boolean overwrite) throws Exception {
        if (ctx == null) throw new IllegalArgumentException("Context is null.");
        Map<String, Object> restoredPrefs = new LinkedHashMap<>();
        RestoreResult res = applyRestoreToDirectory(zipFile, StudioStore.getRootDir(ctx), overwrite, restoredPrefs);
        if (overwrite || !restoredPrefs.isEmpty()) {
            StudioStore.importPrefsSnapshot(ctx, restoredPrefs, overwrite);
        }
        StudioStore.syncSubtypes(ctx);
        StudioStore.publishDynamicShortcuts(ctx);
        return res;
    }

    public static BackupSummary writeBackupArchive(
        File rootDir,
        Map<String, Object> prefsSnapshot,
        String appPackage,
        OutputStream out
    ) throws Exception {
        if (out == null) throw new IllegalArgumentException("OutputStream is null.");
        long now = System.currentTimeMillis();
        BackupSummary summary = new BackupSummary();
        summary.schemaVersion = BACKUP_SCHEMA_VERSION;
        summary.createdAtMs = now;
        summary.appPackage = appPackage != null ? appPackage : "";

        File layoutsDir = rootDir != null ? new File(rootDir, DIR_LAYOUTS) : null;
        File fontsDir = rootDir != null ? new File(rootDir, DIR_FONTS) : null;
        File indexFile = rootDir != null ? new File(rootDir, FILE_INDEX) : null;

        List<File> layoutFiles = listSortedFiles(layoutsDir, true);
        List<File> fontFiles = listSortedFiles(fontsDir, false);

        byte[] indexBytes = null;
        if (indexFile != null && indexFile.isFile()) {
            indexBytes = readFileBytes(indexFile, MAX_ENTRY_BYTES);
            try {
                JSONObject idxObj = new JSONObject(new String(indexBytes, StandardCharsets.UTF_8));
                JSONObject ar = idxObj.optJSONObject("auto_rules");
                if (ar != null) summary.autoRuleCount = ar.length();
            } catch (Throwable ignored) {}
        }

        boolean hasPrefs = prefsSnapshot != null && !prefsSnapshot.isEmpty();
        summary.hasPrefs = hasPrefs;

        List<String> safeLayoutNames = new ArrayList<>();
        for (File lf : layoutFiles) {
            safeLayoutNames.add(lf.getName());
        }
        summary.layoutCount = layoutFiles.size();
        summary.fontCount = fontFiles.size();

        JSONObject manifest = new JSONObject();
        manifest.put("schema_version", BACKUP_SCHEMA_VERSION);
        manifest.put("created_at_ms", now);
        manifest.put("layout_count", summary.layoutCount);
        manifest.put("font_count", summary.fontCount);
        manifest.put("auto_rule_count", summary.autoRuleCount);
        manifest.put("has_prefs", summary.hasPrefs);
        manifest.put("app_package", summary.appPackage);

        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            putEntry(zos, ENTRY_MANIFEST, manifest.toString(2).getBytes(StandardCharsets.UTF_8));

            for (int i = 0; i < layoutFiles.size(); i++) {
                File lf = layoutFiles.get(i);
                byte[] data = readFileBytes(lf, MAX_ENTRY_BYTES);
                String safeName = sanitizeArchiveBaseName(lf.getName(), "layout_" + i + ".json");
                putEntry(zos, PREFIX_LAYOUTS + safeName, data);
                try {
                    LayoutSpec parsed = StudioJsonCodec.fromJsonString(new String(data, StandardCharsets.UTF_8));
                    String disp = (parsed.displayName != null && !parsed.displayName.isEmpty())
                        ? parsed.displayName : parsed.variant;
                    if (disp != null && !disp.isEmpty()) summary.layoutNames.add(disp);
                } catch (Throwable ignored) {
                    summary.layoutNames.add(safeName);
                }
            }

            for (int i = 0; i < fontFiles.size(); i++) {
                File ff = fontFiles.get(i);
                byte[] data = readFileBytes(ff, MAX_ENTRY_BYTES);
                String safeName = sanitizeArchiveBaseName(ff.getName(), "font_" + i + ".ttf");
                putEntry(zos, PREFIX_FONTS + safeName, data);
            }

            if (indexBytes != null) {
                putEntry(zos, ENTRY_INDEX, indexBytes);
            }

            if (hasPrefs) {
                JSONObject prefsObj = encodePrefsMap(prefsSnapshot);
                putEntry(zos, ENTRY_PREFS, prefsObj.toString(2).getBytes(StandardCharsets.UTF_8));
            }
        }
        return summary;
    }

    public static BackupSummary inspectBackupArchive(File zipFile) throws Exception {
        ParsedArchive parsed = parseAndValidateArchive(zipFile);
        return parsed.summary;
    }

    public static RestoreResult applyRestoreToDirectory(
        File zipFile,
        File rootDir,
        boolean overwrite,
        Map<String, Object> outPrefs
    ) throws Exception {
        if (rootDir == null) throw new IllegalArgumentException("Target directory is null.");
        ParsedArchive parsed = parseAndValidateArchive(zipFile);

        if (!rootDir.exists() && !rootDir.mkdirs()) {
            throw new IOException("Failed to create Studio root directory: " + rootDir);
        }
        File layoutsDir = new File(rootDir, DIR_LAYOUTS);
        File fontsDir = new File(rootDir, DIR_FONTS);
        if (!layoutsDir.exists() && !layoutsDir.mkdirs()) {
            throw new IOException("Failed to create layouts directory: " + layoutsDir);
        }
        if (!fontsDir.exists() && !fontsDir.mkdirs()) {
            throw new IOException("Failed to create fonts directory: " + fontsDir);
        }

        if (overwrite) {
            File[] oldLayouts = layoutsDir.listFiles();
            if (oldLayouts != null) {
                for (File f : oldLayouts) {
                    if (f.isFile() && f.getName().endsWith(".json")) f.delete();
                }
            }
            File[] oldFonts = fontsDir.listFiles();
            if (oldFonts != null) {
                for (File f : oldFonts) {
                    if (f.isFile() && isSupportedFontExt(f.getName())) f.delete();
                }
            }
        }

        RestoreResult result = new RestoreResult();
        result.warnings.addAll(parsed.summary.warnings);

        String layoutsCanon = layoutsDir.getCanonicalPath() + File.separator;
        for (Map.Entry<String, byte[]> en : parsed.layouts.entrySet()) {
            File dst = new File(layoutsDir, en.getKey());
            if (!dst.getCanonicalPath().startsWith(layoutsCanon)) {
                throw new IOException("Layout path escapes target directory: " + en.getKey());
            }
            atomicWriteBytes(dst, en.getValue());
            result.layoutsRestored++;
        }

        String fontsCanon = fontsDir.getCanonicalPath() + File.separator;
        for (Map.Entry<String, byte[]> en : parsed.fonts.entrySet()) {
            File dst = new File(fontsDir, en.getKey());
            if (!dst.getCanonicalPath().startsWith(fontsCanon)) {
                throw new IOException("Font path escapes target directory: " + en.getKey());
            }
            atomicWriteBytes(dst, en.getValue());
            result.fontsRestored++;
        }

        File indexFile = new File(rootDir, FILE_INDEX);
        JSONObject existingIndex = null;
        if (indexFile.isFile()) {
            try {
                existingIndex = new JSONObject(new String(readFileBytes(indexFile, MAX_ENTRY_BYTES), StandardCharsets.UTF_8));
            } catch (Throwable ignored) {}
        }

        JSONObject mergedIndex = buildRestoredIndex(existingIndex, parsed.indexJson, overwrite);
        atomicWriteBytes(indexFile, mergedIndex.toString(2).getBytes(StandardCharsets.UTF_8));
        result.autoRulesRestored = parsed.summary.autoRuleCount;

        if (outPrefs != null) {
            if (overwrite) outPrefs.clear();
            outPrefs.putAll(parsed.prefsMap);
        }
        result.prefsRestored = parsed.hasPrefsEntry && !parsed.prefsMap.isEmpty();
        return result;
    }

    private static ParsedArchive parseAndValidateArchive(File zipFile) throws Exception {
        if (zipFile == null || !zipFile.isFile()) {
            throw new IOException("Backup archive does not exist.");
        }
        ParsedArchive parsed = new ParsedArchive();
        boolean hasManifest = false;
        long totalBytes = 0L;
        int entryCount = 0;

        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > MAX_ENTRIES) {
                    throw new IOException("Archive contains too many entries (limit " + MAX_ENTRIES + ").");
                }
                String name = normalizeSafeZipEntryName(entry.getName());
                if (entry.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }
                byte[] data = readStreamBounded(zis, MAX_ENTRY_BYTES, name);
                totalBytes += data.length;
                if (totalBytes > MAX_TOTAL_BYTES) {
                    throw new IOException("Archive uncompressed size exceeds safety limit.");
                }
                zis.closeEntry();

                if (ENTRY_MANIFEST.equals(name)) {
                    hasManifest = true;
                    JSONObject m = new JSONObject(new String(data, StandardCharsets.UTF_8));
                    int ver = m.optInt("schema_version", 1);
                    if (ver < 1 || ver > BACKUP_SCHEMA_VERSION) {
                        throw new IOException("Unsupported backup schema version: " + ver);
                    }
                    parsed.summary.schemaVersion = ver;
                    parsed.summary.createdAtMs = m.optLong("created_at_ms", 0L);
                    parsed.summary.appPackage = m.optString("app_package", "");
                } else if (name.startsWith(PREFIX_LAYOUTS)) {
                    String fileName = name.substring(PREFIX_LAYOUTS.length());
                    validateSingleFileName(fileName, name);
                    if (!fileName.endsWith(".json") || fileName.length() <= 5) {
                        throw new IOException("Invalid layout archive entry: " + name);
                    }
                    String rawJson = new String(data, StandardCharsets.UTF_8);
                    LayoutSpec spec;
                    try {
                        spec = StudioJsonCodec.fromJsonString(rawJson);
                    } catch (Throwable t) {
                        throw new IOException("Invalid JSON in " + name + ": " + t.getMessage(), t);
                    }
                    StudioValidator.ValidationResult vr = StudioValidator.validate(spec);
                    if (!vr.isValid()) {
                        throw new IOException("Validation failed for " + name + ": " + vr.errors.get(0));
                    }
                    parsed.layouts.put(fileName, data);
                    String disp = (spec.displayName != null && !spec.displayName.isEmpty())
                        ? spec.displayName : (spec.variant != null ? spec.variant : fileName);
                    parsed.summary.layoutNames.add(disp);
                } else if (name.startsWith(PREFIX_FONTS)) {
                    String fileName = name.substring(PREFIX_FONTS.length());
                    validateSingleFileName(fileName, name);
                    if (!isSupportedFontExt(fileName)) {
                        throw new IOException("Unsupported font file in archive: " + name);
                    }
                    if (!hasValidFontHeader(data)) {
                        throw new IOException("Invalid font header in archive entry: " + name);
                    }
                    parsed.fonts.put(fileName, data);
                } else if (ENTRY_INDEX.equals(name)) {
                    String rawIdx = new String(data, StandardCharsets.UTF_8);
                    try {
                        parsed.indexJson = new JSONObject(rawIdx);
                    } catch (Throwable t) {
                        throw new IOException("Invalid JSON in " + name + ": " + t.getMessage(), t);
                    }
                    parsed.hasIndexEntry = true;
                } else if (ENTRY_PREFS.equals(name)) {
                    String rawPrefs = new String(data, StandardCharsets.UTF_8);
                    try {
                        JSONObject po = new JSONObject(rawPrefs);
                        parsed.prefsMap = decodePrefsMap(po);
                    } catch (Throwable t) {
                        throw new IOException("Invalid JSON in " + name + ": " + t.getMessage(), t);
                    }
                    parsed.hasPrefsEntry = true;
                } else {
                    parsed.summary.warnings.add("Ignored unknown archive entry: " + name);
                }
            }
        }

        if (!hasManifest) {
            parsed.summary.schemaVersion = 1;
            parsed.summary.warnings.add("Archive missing manifest.json; assuming schema v1.");
        }
        parsed.summary.layoutCount = parsed.layouts.size();
        parsed.summary.fontCount = parsed.fonts.size();
        if (parsed.indexJson != null) {
            JSONObject ar = parsed.indexJson.optJSONObject("auto_rules");
            if (ar != null) parsed.summary.autoRuleCount = ar.length();
        }
        parsed.summary.hasPrefs = parsed.hasPrefsEntry && !parsed.prefsMap.isEmpty();
        return parsed;
    }

    private static JSONObject buildRestoredIndex(JSONObject existing, JSONObject incoming, boolean overwrite) throws Exception {
        JSONObject out = new JSONObject();
        int existingRev = existing != null ? existing.optInt("revision", 1) : 1;
        int incomingRev = incoming != null ? incoming.optInt("revision", 1) : 1;
        int existingMux = existing != null ? existing.optInt("mux_schema_version", 0) : 0;
        int incomingMux = incoming != null ? incoming.optInt("mux_schema_version", 0) : 0;

        if (overwrite || existing == null) {
            String activeId = incoming != null ? incoming.optString("active_layout_id", "") : "";
            String qbMode = incoming != null ? incoming.optString("quick_bar_mode", "always") : "always";
            if (!"always".equals(qbMode) && !"pinned".equals(qbMode) && !"hidden".equals(qbMode)) {
                qbMode = "always";
            }
            out.put("active_layout_id", activeId);
            out.put("quick_bar_mode", qbMode);
            out.put("enabled_ids", copyStringArray(incoming != null ? incoming.optJSONArray("enabled_ids") : null));
            out.put("pinned_ids", copyStringArray(incoming != null ? incoming.optJSONArray("pinned_ids") : null));
            out.put("recent_ids", copyStringArray(incoming != null ? incoming.optJSONArray("recent_ids") : null));
            JSONObject arOut = new JSONObject();
            if (incoming != null) copyStringMap(incoming.optJSONObject("auto_rules"), arOut);
            out.put("auto_rules", arOut);
        } else {
            String activeId = existing.optString("active_layout_id", "");
            if (activeId.isEmpty() && incoming != null) {
                activeId = incoming.optString("active_layout_id", "");
            }
            String qbMode = existing.optString("quick_bar_mode", "always");
            if (!"always".equals(qbMode) && !"pinned".equals(qbMode) && !"hidden".equals(qbMode)) {
                qbMode = incoming != null ? incoming.optString("quick_bar_mode", "always") : "always";
            }
            out.put("active_layout_id", activeId);
            out.put("quick_bar_mode", qbMode);
            out.put("enabled_ids", mergeStringArrays(
                existing.optJSONArray("enabled_ids"),
                incoming != null ? incoming.optJSONArray("enabled_ids") : null
            ));
            out.put("pinned_ids", mergeStringArrays(
                existing.optJSONArray("pinned_ids"),
                incoming != null ? incoming.optJSONArray("pinned_ids") : null
            ));
            out.put("recent_ids", mergeStringArrays(
                existing.optJSONArray("recent_ids"),
                incoming != null ? incoming.optJSONArray("recent_ids") : null
            ));
            JSONObject arOut = new JSONObject();
            copyStringMap(existing.optJSONObject("auto_rules"), arOut);
            if (incoming != null) copyStringMap(incoming.optJSONObject("auto_rules"), arOut);
            out.put("auto_rules", arOut);
        }

        out.put("revision", Math.max(existingRev, incomingRev) + 1);
        out.put("pending_subtype_sync", true);
        out.put("studio_user_active", true);
        out.put("mux_schema_version", Math.max(existingMux, incomingMux));
        return out;
    }

    private static JSONArray copyStringArray(JSONArray src) {
        Set<String> seen = new LinkedHashSet<>();
        if (src != null) {
            for (int i = 0; i < src.length(); i++) {
                String s = src.isNull(i) ? "" : src.optString(i, "");
                if (!s.isEmpty()) seen.add(s);
            }
        }
        return new JSONArray(new ArrayList<>(seen));
    }

    private static JSONArray mergeStringArrays(JSONArray a, JSONArray b) {
        Set<String> seen = new LinkedHashSet<>();
        if (a != null) {
            for (int i = 0; i < a.length(); i++) {
                String s = a.isNull(i) ? "" : a.optString(i, "");
                if (!s.isEmpty()) seen.add(s);
            }
        }
        if (b != null) {
            for (int i = 0; i < b.length(); i++) {
                String s = b.isNull(i) ? "" : b.optString(i, "");
                if (!s.isEmpty()) seen.add(s);
            }
        }
        return new JSONArray(new ArrayList<>(seen));
    }

    private static void copyStringMap(JSONObject src, JSONObject dst) throws Exception {
        if (src == null) return;
        Iterator<String> it = src.keys();
        while (it.hasNext()) {
            String k = it.next();
            String v = src.isNull(k) ? "" : src.optString(k, "");
            if (!k.isEmpty() && !v.isEmpty()) dst.put(k, v);
        }
    }

    private static JSONObject encodePrefsMap(Map<String, Object> prefs) throws Exception {
        JSONObject out = new JSONObject();
        if (prefs == null) return out;
        for (Map.Entry<String, Object> en : prefs.entrySet()) {
            String k = en.getKey();
            Object v = en.getValue();
            if (k == null || v == null) continue;
            JSONObject entry = new JSONObject();
            if (v instanceof Boolean) {
                entry.put("type", "bool");
                entry.put("value", ((Boolean) v).booleanValue());
            } else if (v instanceof Integer) {
                entry.put("type", "int");
                entry.put("value", ((Integer) v).intValue());
            } else if (v instanceof Long) {
                entry.put("type", "long");
                entry.put("value", ((Long) v).longValue());
            } else if (v instanceof Float) {
                entry.put("type", "float");
                entry.put("value", ((Float) v).doubleValue());
            } else if (v instanceof Double) {
                entry.put("type", "float");
                entry.put("value", ((Double) v).doubleValue());
            } else if (v instanceof String) {
                entry.put("type", "str");
                entry.put("value", v);
            } else {
                continue;
            }
            out.put(k, entry);
        }
        return out;
    }

    private static Map<String, Object> decodePrefsMap(JSONObject obj) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (obj == null) return out;
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (k == null || k.isEmpty() || obj.isNull(k)) continue;
            Object raw = obj.opt(k);
            if (raw instanceof JSONObject) {
                JSONObject w = (JSONObject) raw;
                String t = w.optString("type", "");
                if (!w.has("value") || w.isNull("value")) continue;
                if ("bool".equals(t) || "boolean".equals(t)) {
                    out.put(k, Boolean.valueOf(w.optBoolean("value")));
                } else if ("int".equals(t) || "integer".equals(t)) {
                    out.put(k, Integer.valueOf(w.optInt("value")));
                } else if ("long".equals(t)) {
                    out.put(k, Long.valueOf(w.optLong("value")));
                } else if ("float".equals(t)) {
                    out.put(k, Float.valueOf((float) w.optDouble("value")));
                } else if ("str".equals(t) || "string".equals(t)) {
                    out.put(k, w.optString("value", ""));
                }
            } else if (raw instanceof Boolean) {
                out.put(k, raw);
            } else if (raw instanceof Integer) {
                out.put(k, raw);
            } else if (raw instanceof Long) {
                out.put(k, raw);
            } else if (raw instanceof Float) {
                out.put(k, raw);
            } else if (raw instanceof Double) {
                out.put(k, Float.valueOf(((Double) raw).floatValue()));
            } else if (raw instanceof String) {
                out.put(k, raw);
            }
        }
        return out;
    }

    private static String normalizeSafeZipEntryName(String rawName) throws IOException {
        if (rawName == null || rawName.isEmpty()) {
            throw new IOException("Archive contains an empty entry name.");
        }
        if (rawName.indexOf('\0') >= 0) {
            throw new IOException("Archive entry contains NUL byte.");
        }
        if (rawName.indexOf('\\') >= 0) {
            throw new IOException("Unsafe archive entry path (backslash): " + rawName);
        }
        if (rawName.startsWith("/")) {
            throw new IOException("Unsafe archive entry path (absolute): " + rawName);
        }
        if (rawName.length() >= 2 && Character.isLetter(rawName.charAt(0)) && rawName.charAt(1) == ':') {
            throw new IOException("Unsafe archive entry path (drive prefix): " + rawName);
        }
        String[] parts = rawName.split("/");
        for (String p : parts) {
            if ("..".equals(p)) {
                throw new IOException("Unsafe archive entry path (traversal): " + rawName);
            }
        }
        return rawName;
    }

    private static void validateSingleFileName(String fileName, String fullEntryName) throws IOException {
        if (fileName == null || fileName.isEmpty() || fileName.indexOf('/') >= 0
            || ".".equals(fileName) || "..".equals(fileName)) {
            throw new IOException("Invalid nested archive entry path: " + fullEntryName);
        }
    }

    private static String sanitizeArchiveBaseName(String raw, String fallback) {
        if (raw == null || raw.isEmpty()) return fallback;
        String base = new File(raw).getName();
        String cleaned = base.replaceAll("[^a-zA-Z0-9._-]", "_");
        while (cleaned.startsWith(".")) cleaned = cleaned.substring(1);
        return cleaned.isEmpty() ? fallback : cleaned;
    }

    private static boolean isSupportedFontExt(String name) {
        if (name == null) return false;
        String lo = name.toLowerCase(Locale.ROOT);
        return lo.endsWith(".ttf") || lo.endsWith(".otf") || lo.endsWith(".ttc");
    }

    private static boolean hasValidFontHeader(byte[] data) {
        if (data == null || data.length < 12) return false;
        int b0 = data[0] & 0xFF;
        int b1 = data[1] & 0xFF;
        int b2 = data[2] & 0xFF;
        int b3 = data[3] & 0xFF;
        if (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) return true;
        String tag = new String(new byte[] {(byte) b0, (byte) b1, (byte) b2, (byte) b3}, StandardCharsets.US_ASCII);
        return "OTTO".equals(tag) || "true".equals(tag) || "typ1".equals(tag) || "ttcf".equals(tag);
    }

    private static List<File> listSortedFiles(File dir, boolean jsonOnly) {
        List<File> out = new ArrayList<>();
        if (dir == null || !dir.isDirectory()) return out;
        File[] files = dir.listFiles();
        if (files == null) return out;
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (File f : files) {
            if (!f.isFile()) continue;
            if (jsonOnly) {
                if (f.getName().endsWith(".json")) out.add(f);
            } else {
                if (isSupportedFontExt(f.getName())) out.add(f);
            }
        }
        return out;
    }

    private static void putEntry(ZipOutputStream zos, String name, byte[] data) throws IOException {
        ZipEntry e = new ZipEntry(name);
        zos.putNextEntry(e);
        zos.write(data);
        zos.closeEntry();
    }

    private static byte[] readFileBytes(File f, long maxBytes) throws IOException {
        try (FileInputStream fis = new FileInputStream(f)) {
            return readStreamBounded(fis, maxBytes, f.getName());
        }
    }

    private static byte[] readStreamBounded(InputStream is, long maxBytes, String label) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        long total = 0L;
        int n;
        while ((n = is.read(buf)) > 0) {
            total += n;
            if (total > maxBytes) {
                throw new IOException("Archive entry exceeds size limit: " + label);
            }
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }

    private static void atomicWriteBytes(File dst, byte[] data) throws IOException {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Failed to create directory: " + parent);
        }
        File tmp = File.createTempFile("." + dst.getName() + ".", ".tmp", parent);
        try {
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(data);
                fos.getFD().sync();
            }
            if (!tmp.renameTo(dst)) {
                throw new IOException("Atomic rename failed: " + tmp + " -> " + dst);
            }
        } finally {
            if (tmp.exists()) {
                tmp.delete();
            }
        }
    }
}
