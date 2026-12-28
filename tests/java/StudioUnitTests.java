import com.custom.gboard.StudioBackupManager;
import com.custom.gboard.StudioHistoryStack;
import com.custom.gboard.StudioJsonCodec;
import com.custom.gboard.StudioLayoutModel.KeySpec;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioRuleEngine;
import com.custom.gboard.StudioRuleEngine.CompiledRule;
import com.custom.gboard.StudioRuleEngine.ExtractedRules;
import com.custom.gboard.StudioRuleEngine.RuleKeyOverride;
import com.custom.gboard.StudioTextUtils;
import com.custom.gboard.StudioValidator;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class StudioUnitTests {
    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static int sPassed = 0;
    private static int sFailed = 0;

    public static void main(String[] args) {
        // 0. org.json RFC-8259 shim sanity
        runTest("json_shim_roundtrip_and_order", StudioUnitTests::testJsonShimRoundTripAndOrder);
        runTest("json_shim_rejects_invalid", StudioUnitTests::testJsonShimRejectsInvalid);

        // 1. StudioTextUtils
        runTest("text_utils_sanitize_glakspewzt", StudioUnitTests::testTextUtilsGlakspewzt);
        runTest("text_utils_ipa_transliteration", StudioUnitTests::testTextUtilsTransliteration);
        runTest("text_utils_nfd_and_fallback", StudioUnitTests::testTextUtilsNfdAndFallback);
        runTest("text_utils_is_valid_ascii_slug", StudioUnitTests::testTextUtilsIsValidAsciiSlug);

        // 2. StudioHistoryStack
        runTest("history_default_cap_and_roundtrip", StudioUnitTests::testHistoryRoundTripAndCap);
        runTest("history_clears_redo_on_push", StudioUnitTests::testHistoryClearsRedoOnPush);
        runTest("history_coalesce_and_split", StudioUnitTests::testHistoryCoalesceAndSplit);

        // 3. StudioBackupManager
        runTest("backup_roundtrip_and_manifest", StudioUnitTests::testBackupRoundTripAndManifest);
        runTest("backup_merge_vs_overwrite", StudioUnitTests::testBackupMergeVsOverwrite);
        runTest("backup_rejects_zip_slip", StudioUnitTests::testBackupRejectsZipSlip);
        runTest("backup_rejects_invalid_json", StudioUnitTests::testBackupRejectsInvalidJson);

        // 4. StudioRuleEngine
        runTest("rule_engine_priority_ordering", StudioUnitTests::testRulePriorityOrdering);
        runTest("rule_engine_match_override_features", StudioUnitTests::testRuleMatchOverrideFeatures);
        runTest("rule_engine_pattern_append", StudioUnitTests::testRulePatternAppend);
        runTest("rule_engine_pattern_charmap", StudioUnitTests::testRulePatternCharmap);
        runTest("rule_engine_pattern_invalid_mismatch", StudioUnitTests::testRulePatternInvalidMismatch);

        // 5. StudioJsonCodec & StudioValidator
        runTest("codec_and_validator_new_fields", StudioUnitTests::testCodecAndValidatorNewFields);

        System.out.println("SUMMARY: passed=" + sPassed + " failed=" + sFailed);
        if (sFailed > 0) {
            System.exit(1);
        }
    }

    private static void runTest(String name, ThrowingRunnable body) {
        try {
            body.run();
            sPassed++;
            System.out.println("PASS " + name);
        } catch (Throwable t) {
            sFailed++;
            System.out.println("FAIL " + name + ": " + t.getClass().getSimpleName() + ": " + t.getMessage());
            t.printStackTrace(System.out);
        }
    }

    // --- Assertions ---

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertFalse(boolean cond, String msg) {
        if (cond) throw new AssertionError(msg);
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(msg + " (expected=<" + expected + "> actual=<" + actual + ">)");
        }
    }

    private static void assertEquals(int expected, int actual, String msg) {
        if (expected != actual) {
            throw new AssertionError(msg + " (expected=" + expected + " actual=" + actual + ")");
        }
    }

    private static void assertEquals(long expected, long actual, String msg) {
        if (expected != actual) {
            throw new AssertionError(msg + " (expected=" + expected + " actual=" + actual + ")");
        }
    }

    private static void assertFloatEquals(float expected, float actual, float eps, String msg) {
        if (Math.abs(expected - actual) > eps) {
            throw new AssertionError(msg + " (expected=" + expected + " actual=" + actual + ")");
        }
    }

    private static void assertNotNull(Object val, String msg) {
        if (val == null) throw new AssertionError(msg + " (was null)");
    }

    private static void assertNull(Object val, String msg) {
        if (val != null) throw new AssertionError(msg + " (expected null, got <" + val + ">)");
    }

    private static void assertArrayEquals(String[] expected, String[] actual, String msg) {
        if (!Arrays.equals(expected, actual)) {
            throw new AssertionError(msg + " (expected=" + Arrays.toString(expected) + " actual=" + Arrays.toString(actual) + ")");
        }
    }

    private static void assertByteArrayEquals(byte[] expected, byte[] actual, String msg) {
        if (!Arrays.equals(expected, actual)) {
            throw new AssertionError(msg + " (byte arrays differ, expectedLen=" + expected.length + " actualLen=" + actual.length + ")");
        }
    }

    // --- 0. org.json shim tests ---

    private static void testJsonShimRoundTripAndOrder() throws Exception {
        String raw = "{\"z\":\"quote:\\\" slash:\\/ back:\\\\ nl:\\n tab:\\t uni:\\u00e9\",\"a\":42,\"big\":9876543210,\"d\":1.25,\"b\":true,\"n\":null,\"arr\":[1,\"two\",false,null]}";
        JSONObject parsed = new JSONObject(raw);
        List<String> keys = new ArrayList<>();
        Iterator<String> it = parsed.keys();
        while (it.hasNext()) keys.add(it.next());
        assertEquals(Arrays.asList("z", "a", "big", "d", "b", "n", "arr"), keys, "key insertion order");
        assertEquals("quote:\" slash:/ back:\\ nl:\n tab:\t uni:\u00e9", parsed.optString("z"), "escape decoding");
        assertEquals(42, parsed.getInt("a"), "int");
        assertEquals(9876543210L, parsed.optLong("big"), "long");
        assertTrue(Math.abs(parsed.optDouble("d") - 1.25d) < 1e-9, "double");
        assertTrue(parsed.optBoolean("b"), "boolean");
        assertTrue(parsed.has("n") && parsed.isNull("n"), "JSONObject.NULL preserved");
        assertEquals(JSONObject.NULL, parsed.opt("n"), "opt returns NULL");

        parsed.put("n", (Object) null);
        assertFalse(parsed.has("n"), "put(null) removes key");

        Map<String, String> m = new LinkedHashMap<>();
        m.put("first", "1");
        m.put("second", "2");
        JSONObject fromMap = new JSONObject(m);
        fromMap.put("list", new JSONArray(Arrays.asList("x", "y")));
        JSONObject reparsed = new JSONObject(fromMap.toString(2));
        assertEquals("1", reparsed.optString("first"), "pretty round-trip map");
        assertEquals("y", reparsed.optJSONArray("list").optString(1), "pretty round-trip array");
    }

    private static void testJsonShimRejectsInvalid() {
        String[] bad = {
            "{unquoted: 1}",
            "{\"a\": 1,}",
            "{\"a\": 1} trailing",
            "{\"a\": \"bad\\q\"}",
            "{\"a\": \"line\nbreak\"}",
            "{\"a\": 01}"
        };
        for (String sample : bad) {
            boolean threw = false;
            try {
                new JSONObject(sample);
            } catch (JSONException e) {
                threw = true;
            }
            assertTrue(threw, "Expected JSONException for invalid JSON: " + sample);
        }
    }

    // --- 1. StudioTextUtils ---

    private static void testTextUtilsGlakspewzt() {
        String slug = StudioTextUtils.sanitizeAsciiSlug("GlakSpəwzt (DesB)");
        assertEquals("glakspewzt_desb", slug, "GlakSpəwzt (DesB) slug");
        assertTrue(StudioTextUtils.isValidAsciiSlug(slug), "slug must be valid ASCII");
    }

    private static void testTextUtilsTransliteration() {
        assertEquals("ss", StudioTextUtils.sanitizeAsciiSlug("ß"), "ß transliteration");
        assertEquals("o", StudioTextUtils.sanitizeAsciiSlug("ø"), "ø transliteration");
        assertEquals("l", StudioTextUtils.sanitizeAsciiSlug("ł"), "ł transliteration");
        assertEquals("d", StudioTextUtils.sanitizeAsciiSlug("ð"), "ð transliteration");
        assertEquals("th", StudioTextUtils.sanitizeAsciiSlug("þ"), "þ transliteration");
        assertEquals("ae", StudioTextUtils.sanitizeAsciiSlug("æ"), "æ transliteration");
        assertEquals("oe", StudioTextUtils.sanitizeAsciiSlug("œ"), "œ transliteration");
        assertEquals("n", StudioTextUtils.sanitizeAsciiSlug("ŋ"), "ŋ transliteration");
        assertEquals("l", StudioTextUtils.sanitizeAsciiSlug("ɬ"), "ɬ transliteration");
        assertEquals("x", StudioTextUtils.sanitizeAsciiSlug("χ"), "χ transliteration");
        assertEquals("q", StudioTextUtils.sanitizeAsciiSlug("ꝗ"), "ꝗ transliteration");
    }

    private static void testTextUtilsNfdAndFallback() {
        assertEquals("cafe_resume_naive", StudioTextUtils.sanitizeAsciiSlug("Café résumé naïve"), "NFD stripping");
        assertEquals("angstrom", StudioTextUtils.sanitizeAsciiSlug("Ångström"), "NFD Å/ö stripping");
        assertEquals("layout", StudioTextUtils.sanitizeAsciiSlug(""), "empty fallback");
        assertEquals("layout", StudioTextUtils.sanitizeAsciiSlug("   "), "whitespace fallback");
        assertEquals("layout", StudioTextUtils.sanitizeAsciiSlug("!!!???"), "symbol fallback");
        assertEquals("layout", StudioTextUtils.sanitizeAsciiSlug(null), "null fallback");
    }

    private static void testTextUtilsIsValidAsciiSlug() {
        assertTrue(StudioTextUtils.isValidAsciiSlug("layout"), "layout valid");
        assertTrue(StudioTextUtils.isValidAsciiSlug("glakspewzt_desb"), "glakspewzt_desb valid");
        assertTrue(StudioTextUtils.isValidAsciiSlug("v2_test_01"), "v2_test_01 valid");

        assertFalse(StudioTextUtils.isValidAsciiSlug(null), "null invalid");
        assertFalse(StudioTextUtils.isValidAsciiSlug(""), "empty invalid");
        assertFalse(StudioTextUtils.isValidAsciiSlug("Upper"), "uppercase invalid");
        assertFalse(StudioTextUtils.isValidAsciiSlug("glakspəwzt"), "non-ASCII ə invalid");
        assertFalse(StudioTextUtils.isValidAsciiSlug("has-dash"), "dash invalid");
        assertFalse(StudioTextUtils.isValidAsciiSlug("has space"), "space invalid");
    }

    // --- 2. StudioHistoryStack ---

    private static void testHistoryRoundTripAndCap() {
        assertEquals(50, StudioHistoryStack.DEFAULT_MAX_ENTRIES, "DEFAULT_MAX_ENTRIES");
        StudioHistoryStack stack = new StudioHistoryStack();
        stack.reset("s0");
        assertEquals(0, stack.undoSize(), "initial undoSize");
        assertEquals(0, stack.redoSize(), "initial redoSize");
        assertNull(stack.undo(), "undo on empty stack");

        for (int i = 1; i <= 60; i++) {
            stack.record("s" + i, "step_" + i, i * 2000L);
        }
        assertEquals(50, stack.undoSize(), "cap enforced at 50");
        assertEquals("s59", stack.undo(), "first undo returns s59");
        assertEquals(1, stack.redoSize(), "redoSize after one undo");
        assertEquals("s60", stack.redo(), "redo restores s60");

        String last = null;
        int steps = 0;
        String cur;
        while ((cur = stack.undo()) != null) {
            last = cur;
            steps++;
        }
        assertEquals(50, steps, "can undo exactly 50 times");
        assertEquals("s10", last, "oldest retained snapshot is s10");
    }

    private static void testHistoryClearsRedoOnPush() {
        StudioHistoryStack stack = new StudioHistoryStack();
        stack.reset("s0");
        stack.record("s1", "a", 1000L);
        stack.record("s2", "b", 3000L);
        assertEquals("s1", stack.undo(), "undo to s1");
        assertEquals(1, stack.redoSize(), "redoSize before branch");

        stack.record("s3", "c", 5000L);
        assertEquals(0, stack.redoSize(), "redo cleared on new push");
        assertNull(stack.redo(), "redo returns null after branch");
        assertEquals("s1", stack.undo(), "undo goes back to s1");
        assertEquals("s0", stack.undo(), "undo goes back to s0");
    }

    private static void testHistoryCoalesceAndSplit() {
        StudioHistoryStack stack = new StudioHistoryStack();
        stack.reset("s0");
        stack.record("s1", "edit", 1000L);
        stack.record("s2", "edit", 1800L); // within 1200ms, same reason -> coalesce
        assertEquals(1, stack.undoSize(), "coalesced within 1200ms with same reason");
        assertEquals("s0", stack.undo(), "undo skips coalesced s1");
        assertEquals("s2", stack.redo(), "redo lands on latest coalesced s2");

        // Different reason within 1200ms -> split
        stack.record("s3", "move", 2000L);
        assertEquals(2, stack.undoSize(), "different reason splits");

        // Same reason > 1200ms -> split
        stack.record("s4", "move", 3500L);
        assertEquals(3, stack.undoSize(), "gap > 1200ms splits");
        assertEquals("s3", stack.undo(), "undo s4 -> s3");
        assertEquals("s2", stack.undo(), "undo s3 -> s2");
        assertEquals("s0", stack.undo(), "undo s2 -> s0");
    }

    // --- 3. StudioBackupManager ---

    private static byte[] makeFakeTtf() {
        byte[] ttf = new byte[64];
        ttf[0] = 0x00;
        ttf[1] = 0x01;
        ttf[2] = 0x00;
        ttf[3] = 0x00;
        for (int i = 4; i < ttf.length; i++) {
            ttf[i] = (byte) (i & 0x7f);
        }
        return ttf;
    }

    private static void testBackupRoundTripAndManifest() throws Exception {
        File tmp = Files.createTempDirectory("studio_backup_rt").toFile();
        try {
            File srcRoot = new File(tmp, "src");
            File dstRoot = new File(tmp, "dst");
            File layoutsDir = new File(srcRoot, "layouts");
            File fontsDir = new File(srcRoot, "fonts");
            layoutsDir.mkdirs();
            fontsDir.mkdirs();

            LayoutSpec a = buildSampleLayout("layout_a", "Alpha");
            LayoutSpec b = buildSampleLayout("layout_b", "Beta");
            writeText(new File(layoutsDir, "layout_a.json"), StudioJsonCodec.toJsonString(a, true));
            writeText(new File(layoutsDir, "layout_b.json"), StudioJsonCodec.toJsonString(b, true));

            byte[] fontBytes = makeFakeTtf();
            writeBytes(new File(fontsDir, "custom.ttf"), fontBytes);

            JSONObject indexObj = new JSONObject();
            indexObj.put("active_layout_id", "layout_a");
            indexObj.put("enabled_ids", new JSONArray(Arrays.asList("layout_a", "layout_b")));
            indexObj.put("pinned_ids", new JSONArray(Collections.singletonList("layout_a")));
            JSONObject autoRules = new JSONObject();
            autoRules.put("com.example.chat", "layout_b");
            indexObj.put("auto_rules", autoRules);
            writeText(new File(srcRoot, "index.json"), indexObj.toString(2));

            Map<String, Object> studioPrefs = new LinkedHashMap<>();
            studioPrefs.put("dev_schema_labels", Boolean.TRUE);
            studioPrefs.put("suggestion_scale", 1.2f);

            ByteArrayOutputStream zipOut = new ByteArrayOutputStream();
            StudioBackupManager.writeBackupArchive(srcRoot, studioPrefs, "com.example.gboard", zipOut);
            byte[] zipBytes = zipOut.toByteArray();
            assertTrue(zipBytes.length > 0, "backup archive non-empty");
            File zipFile = new File(tmp, "backup.zip");
            writeBytes(zipFile, zipBytes);

            // Check raw zip structure
            Set<String> entryNames = new LinkedHashSet<>();
            JSONObject manifest = null;
            try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
                ZipEntry ze;
                while ((ze = zis.getNextEntry()) != null) {
                    entryNames.add(ze.getName());
                    if ("manifest.json".equals(ze.getName())) {
                        manifest = new JSONObject(new String(readAll(zis), StandardCharsets.UTF_8));
                    }
                }
            }
            assertNotNull(manifest, "manifest.json present");
            assertTrue(manifest.has("schema_version"), "manifest has schema_version");
            assertTrue(manifest.has("timestamp_ms") || manifest.has("created_at_ms") || manifest.has("created_at") || manifest.has("timestamp"),
                "manifest has timestamp");
            assertTrue(entryNames.contains("layouts/layout_a.json"), "archive has layout_a.json");
            assertTrue(entryNames.contains("layouts/layout_b.json"), "archive has layout_b.json");
            assertTrue(entryNames.contains("fonts/custom.ttf"), "archive has custom.ttf");
            assertTrue(entryNames.contains("prefs/index.json"), "archive has prefs/index.json");
            assertTrue(entryNames.contains("prefs/studio_prefs.json"), "archive has prefs/studio_prefs.json");

            StudioBackupManager.BackupSummary info = StudioBackupManager.inspectBackupArchive(zipFile);
            assertTrue(info.isValid(), "inspection valid: " + info.errors);
            assertEquals(2, info.layoutCount, "inspection layout count");
            assertEquals(1, info.fontCount, "inspection font count");

            Map<String, Object> restoredPrefs = new LinkedHashMap<>();
            StudioBackupManager.RestoreResult res =
                StudioBackupManager.applyRestoreToDirectory(zipFile, dstRoot, true, restoredPrefs);
            assertEquals(2, res.layoutsRestored, "restored layout count");
            assertEquals(1, res.fontsRestored, "restored font count");
            assertTrue(res.prefsRestored, "prefs restored");
            assertTrue(new File(dstRoot, "layouts/layout_a.json").isFile(), "restored layout_a");
            assertTrue(new File(dstRoot, "layouts/layout_b.json").isFile(), "restored layout_b");
            assertByteArrayEquals(fontBytes, readBytes(new File(dstRoot, "fonts/custom.ttf")), "restored font bytes");

            JSONObject restoredIdx = new JSONObject(readText(new File(dstRoot, "index.json")));
            assertEquals("layout_b", restoredIdx.optJSONObject("auto_rules").optString("com.example.chat"), "restored auto_rules");
            assertEquals(2, restoredIdx.optJSONArray("enabled_ids").length(), "restored enabled_ids");
            assertEquals(1, restoredIdx.optJSONArray("pinned_ids").length(), "restored pinned_ids");

            assertEquals(Boolean.TRUE, restoredPrefs.get("dev_schema_labels"), "restored studio_prefs bool");
            assertTrue(restoredPrefs.get("suggestion_scale") instanceof Number, "restored studio_prefs float");
        } finally {
            deleteRecursive(tmp);
        }
    }

    private static void testBackupMergeVsOverwrite() throws Exception {
        File tmp = Files.createTempDirectory("studio_backup_merge").toFile();
        try {
            File srcRoot = new File(tmp, "src");
            new File(srcRoot, "layouts").mkdirs();
            writeText(new File(srcRoot, "layouts/layout_a.json"), StudioJsonCodec.toJsonString(buildSampleLayout("layout_a", "Alpha"), true));
            JSONObject srcIdx = new JSONObject();
            srcIdx.put("enabled_ids", new JSONArray(Collections.singletonList("layout_a")));
            srcIdx.put("pinned_ids", new JSONArray(Collections.singletonList("layout_a")));
            srcIdx.put("auto_rules", new JSONObject(Collections.singletonMap("com.backup.app", "layout_a")));
            writeText(new File(srcRoot, "index.json"), srcIdx.toString(2));

            ByteArrayOutputStream zipOut = new ByteArrayOutputStream();
            StudioBackupManager.writeBackupArchive(srcRoot, new LinkedHashMap<String, Object>(), "com.example.gboard", zipOut);
            File zipFile = new File(tmp, "backup_merge.zip");
            writeBytes(zipFile, zipOut.toByteArray());

            // Merge mode (overwrite = false)
            File mergeRoot = new File(tmp, "merge_dst");
            seedPreexistingStore(mergeRoot);
            StudioBackupManager.RestoreResult mergeRes =
                StudioBackupManager.applyRestoreToDirectory(zipFile, mergeRoot, false, new LinkedHashMap<String, Object>());
            assertEquals(1, mergeRes.layoutsRestored, "merge restore count");
            assertTrue(new File(mergeRoot, "layouts/existing.json").isFile(), "merge keeps existing layout");
            assertTrue(new File(mergeRoot, "layouts/layout_a.json").isFile(), "merge adds backup layout");
            JSONObject mergedIdx = new JSONObject(readText(new File(mergeRoot, "index.json")));
            JSONObject mergedRules = mergedIdx.optJSONObject("auto_rules");
            assertEquals("existing", mergedRules.optString("com.existing.app"), "merge keeps existing auto_rule");
            assertEquals("layout_a", mergedRules.optString("com.backup.app"), "merge adds backup auto_rule");
            Set<String> mergedEnabled = toStringSet(mergedIdx.optJSONArray("enabled_ids"));
            assertTrue(mergedEnabled.contains("existing") && mergedEnabled.contains("layout_a"), "merge combines enabled_ids");

            // Overwrite mode (overwrite = true)
            File overwriteRoot = new File(tmp, "overwrite_dst");
            seedPreexistingStore(overwriteRoot);
            StudioBackupManager.RestoreResult owRes =
                StudioBackupManager.applyRestoreToDirectory(zipFile, overwriteRoot, true, new LinkedHashMap<String, Object>());
            assertEquals(1, owRes.layoutsRestored, "overwrite restore count");
            assertFalse(new File(overwriteRoot, "layouts/existing.json").isFile(), "overwrite removes existing layout");
            assertTrue(new File(overwriteRoot, "layouts/layout_a.json").isFile(), "overwrite writes backup layout");
            JSONObject owIdx = new JSONObject(readText(new File(overwriteRoot, "index.json")));
            JSONObject owRules = owIdx.optJSONObject("auto_rules");
            assertFalse(owRules.has("com.existing.app"), "overwrite replaces auto_rules");
            assertEquals("layout_a", owRules.optString("com.backup.app"), "overwrite sets backup auto_rule");
            Set<String> owEnabled = toStringSet(owIdx.optJSONArray("enabled_ids"));
            assertEquals(Collections.singleton("layout_a"), owEnabled, "overwrite replaces enabled_ids");
        } finally {
            deleteRecursive(tmp);
        }
    }

    private static void testBackupRejectsZipSlip() throws Exception {
        File tmp = Files.createTempDirectory("studio_backup_slip").toFile();
        try {
            File target = new File(tmp, "root");
            target.mkdirs();

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (ZipOutputStream zos = new ZipOutputStream(baos)) {
                putZipText(zos, "manifest.json", "{\"schema_version\":1,\"timestamp_ms\":1}");
                putZipText(zos, "../evil.json", "{\"pwned\":true}");
            }
            File zipFile = new File(tmp, "slip.zip");
            writeBytes(zipFile, baos.toByteArray());

            boolean inspectThrew = false;
            try {
                StudioBackupManager.inspectBackupArchive(zipFile);
            } catch (Exception e) {
                inspectThrew = true;
            }
            assertTrue(inspectThrew, "Zip Slip must fail inspection");

            boolean restoreThrew = false;
            try {
                StudioBackupManager.applyRestoreToDirectory(zipFile, target, true, new LinkedHashMap<String, Object>());
            } catch (Exception e) {
                restoreThrew = true;
            }
            assertTrue(restoreThrew, "Zip Slip must fail restore");
            assertFalse(new File(tmp, "evil.json").exists(), "evil.json must not escape rootDir");
            File[] children = target.listFiles();
            assertTrue(children == null || children.length == 0, "rootDir must remain untouched on Zip Slip");
        } finally {
            deleteRecursive(tmp);
        }
    }

    private static void testBackupRejectsInvalidJson() throws Exception {
        File tmp = Files.createTempDirectory("studio_backup_badjson").toFile();
        try {
            File target = new File(tmp, "root");
            target.mkdirs();

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (ZipOutputStream zos = new ZipOutputStream(baos)) {
                putZipText(zos, "manifest.json", "{\"schema_version\":1,\"timestamp_ms\":1}");
                putZipText(zos, "layouts/bad.json", "{not valid json");
            }
            File zipFile = new File(tmp, "badjson.zip");
            writeBytes(zipFile, baos.toByteArray());

            boolean inspectThrew = false;
            try {
                StudioBackupManager.inspectBackupArchive(zipFile);
            } catch (Exception e) {
                inspectThrew = true;
            }
            assertTrue(inspectThrew, "invalid layout JSON must fail inspection");

            boolean restoreThrew = false;
            try {
                StudioBackupManager.applyRestoreToDirectory(zipFile, target, true, new LinkedHashMap<String, Object>());
            } catch (Exception e) {
                restoreThrew = true;
            }
            assertTrue(restoreThrew, "invalid layout JSON must fail restore");
            File[] children = target.listFiles();
            assertTrue(children == null || children.length == 0, "rootDir must remain untouched on invalid JSON");
        } finally {
            deleteRecursive(tmp);
        }
    }

    private static void seedPreexistingStore(File root) throws Exception {
        new File(root, "layouts").mkdirs();
        writeText(new File(root, "layouts/existing.json"), StudioJsonCodec.toJsonString(buildSampleLayout("existing", "Existing"), true));
        JSONObject idx = new JSONObject();
        idx.put("enabled_ids", new JSONArray(Collections.singletonList("existing")));
        idx.put("pinned_ids", new JSONArray(Collections.singletonList("existing")));
        idx.put("auto_rules", new JSONObject(Collections.singletonMap("com.existing.app", "existing")));
        writeText(new File(root, "index.json"), idx.toString(2));
    }

    // --- 4. StudioRuleEngine ---

    private static LayoutSpec buildRuleTestLayout() {
        LayoutSpec spec = new LayoutSpec();
        spec.name = "rule_test";
        spec.variant = "rule_test";
        spec.displayName = "Rule Test";
        String[][] rows = {
            {"p", "t", "k", "q", "h"},
            {"a", "e", "x", "b", "c"}
        };
        for (String[] rowChars : rows) {
            List<KeySpec> row = new ArrayList<>();
            for (String ch : rowChars) {
                KeySpec k = new KeySpec();
                k.charVal = ch;
                row.add(k);
            }
            spec.rows.add(row);
        }
        return spec;
    }

    private static StudioRuleEngine bindSyntheticEngine(LayoutSpec spec, ExtractedRules extracted) {
        StudioRuleEngine engine = new StudioRuleEngine(extracted);
        int[][] coordToVid = new int[spec.rows.size()][];
        for (int r = 0; r < spec.rows.size(); r++) {
            coordToVid[r] = new int[spec.rows.get(r).size()];
            for (int c = 0; c < spec.rows.get(r).size(); c++) {
                coordToVid[r][c] = 1000 + r * 100 + c;
            }
        }
        engine.bindViewIds(coordToVid, null);
        return engine;
    }

    private static int vidForChar(LayoutSpec spec, String ch) {
        for (int r = 0; r < spec.rows.size(); r++) {
            for (int c = 0; c < spec.rows.get(r).size(); c++) {
                if (ch.equals(spec.rows.get(r).get(c).charVal)) {
                    return 1000 + r * 100 + c;
                }
            }
        }
        throw new AssertionError("char not found: " + ch);
    }

    private static void testRulePriorityOrdering() throws Exception {
        LayoutSpec spec = buildRuleTestLayout();
        JSONObject dyn = new JSONObject();
        JSONArray rules = new JSONArray();
        rules.put(new JSONObject("{\"suffix\":\"a\",\"priority\":10,\"keys\":[{\"target\":\"h\",\"press\":\"LOW\"}]}"));
        rules.put(new JSONObject("{\"suffix\":\"a\",\"priority\":50,\"keys\":[{\"target\":\"h\",\"press\":\"HIGH\"}]}"));
        rules.put(new JSONObject("{\"when_mode\":\"m1\",\"suffix\":\"a\",\"keys\":[{\"target\":\"h\",\"press\":\"MODE\"}]}"));
        rules.put(new JSONObject("{\"suffix\":\"b\",\"keys\":[{\"target\":\"x\",\"press\":\"SHORT\"}]}"));
        rules.put(new JSONObject("{\"suffix\":\"ab\",\"keys\":[{\"target\":\"x\",\"press\":\"LONG\"}]}"));
        rules.put(new JSONObject("{\"suffix\":\"c\",\"keys\":[{\"target\":\"k\",\"press\":\"FIRST\"}]}"));
        rules.put(new JSONObject("{\"suffix\":\"c\",\"keys\":[{\"target\":\"k\",\"press\":\"SECOND\"}]}"));
        dyn.put("rules", rules);
        spec.dynamicRules = dyn;

        List<String> errs = new ArrayList<>();
        ExtractedRules extracted = StudioRuleEngine.extractNormalizedRules(spec, errs);
        assertTrue(errs.isEmpty(), "no rule errors: " + errs);
        StudioRuleEngine engine = bindSyntheticEngine(spec, extracted);

        int hVid = vidForChar(spec, "h");
        int xVid = vidForChar(spec, "x");
        int kVid = vidForChar(spec, "k");

        assertEquals("MODE", engine.matchOverridesByViewId("m1", "a").get(hVid).press, "when_mode wins over mode-less");
        assertEquals("HIGH", engine.matchOverridesByViewId("", "a").get(hVid).press, "higher explicit priority wins");
        assertEquals("LONG", engine.matchOverridesByViewId("", "ab").get(xVid).press, "longer suffix wins");
        assertEquals("FIRST", engine.matchOverridesByViewId("", "c").get(kVid).press, "seq tie-break picks first rule");
    }

    private static void testRuleMatchOverrideFeatures() throws Exception {
        LayoutSpec spec = buildRuleTestLayout();
        JSONObject dyn = new JSONObject();
        JSONArray rules = new JSONArray();
        rules.put(new JSONObject("{\"suffix\":\"a\",\"auto_case\":true,\"keys\":[{\"target\":\"h\",\"press\":\"\u02b0\",\"label\":\"\u02b0\"}]}"));
        rules.put(new JSONObject("{\"when_mode\":\"rx\",\"suffix_regex\":\"([ptkq])\",\"keys\":[{\"target\":\"x\",\"press\":\"$1\u02b0\",\"label\":\"$1\u02b0\"}]}"));
        rules.put(new JSONObject("{\"suffix\":\"ab\",\"keys\":[{\"target\":\"b\",\"press\":\"ac\",\"replace_prefix\":true}]}"));
        rules.put(new JSONObject("{\"suffix\":\"bc\",\"keys\":[{\"target\":\"c\",\"press\":\"bc\",\"replace_prefix\":true}]}"));
        dyn.put("rules", rules);
        spec.dynamicRules = dyn;

        List<String> errs = new ArrayList<>();
        ExtractedRules extracted = StudioRuleEngine.extractNormalizedRules(spec, errs);
        assertTrue(errs.isEmpty(), "no rule errors: " + errs);
        StudioRuleEngine engine = bindSyntheticEngine(spec, extracted);

        int hVid = vidForChar(spec, "h");
        int xVid = vidForChar(spec, "x");
        int bVid = vidForChar(spec, "b");
        int cVid = vidForChar(spec, "c");

        // Literal suffix + auto_case uppercase mirror
        assertEquals("\u02b0", engine.matchOverridesByViewId("", "a").get(hVid).press, "lowercase literal suffix");
        assertNotNull(engine.matchOverridesByViewId("", "A").get(hVid), "auto_case mirrors uppercase suffix A");

        // when_mode + suffix_regex capture expansion
        assertNull(engine.matchOverridesByViewId("", "p").get(xVid), "rx rule inactive without mode");
        RuleKeyOverride rxOv = engine.matchOverridesByViewId("rx", "p").get(xVid);
        assertNotNull(rxOv, "rx rule matches in mode rx");
        assertEquals("p\u02b0", rxOv.label, "capture group label expansion");
        assertEquals("\u02b0", rxOv.press, "capture group press delta");

        // replace_prefix delta generation
        RuleKeyOverride repOv = engine.matchOverridesByViewId("", "ab").get(bVid);
        assertNotNull(repOv, "replace_prefix matched ab");
        assertEquals("@gl_replace:1:c", repOv.press, "replace_prefix delta for ab -> ac");

        RuleKeyOverride noopOv = engine.matchOverridesByViewId("", "bc").get(cVid);
        assertNotNull(noopOv, "replace_prefix matched bc");
        assertEquals("@gl_replace:0:", noopOv.press, "replace_prefix zero-delta for bc -> bc");
    }

    private static void testRulePatternAppend() throws Exception {
        // Self-target append pattern
        LayoutSpec patSelf = buildRuleTestLayout();
        patSelf.dynamicRules = new JSONObject(
            "{\"patterns\":[{\"type\":\"append\",\"triggers\":[\"p\",\"t\",\"k\",\"q\"],\"append\":\"\u02b0\",\"match_case\":true,\"target\":\"\"}]}"
        );
        LayoutSpec manSelf = buildRuleTestLayout();
        manSelf.dynamicRules = new JSONObject(
            "{\"rules\":["
                + "{\"suffix\":\"p\",\"keys\":[{\"target\":\"p\",\"press\":\"p\u02b0\",\"label\":\"p\u02b0\",\"shift_press\":\"P\u02b0\",\"shift_label\":\"P\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"P\",\"keys\":[{\"target\":\"p\",\"press\":\"P\u02b0\",\"label\":\"P\u02b0\",\"shift_press\":\"P\u02b0\",\"shift_label\":\"P\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"t\",\"keys\":[{\"target\":\"t\",\"press\":\"t\u02b0\",\"label\":\"t\u02b0\",\"shift_press\":\"T\u02b0\",\"shift_label\":\"T\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"T\",\"keys\":[{\"target\":\"t\",\"press\":\"T\u02b0\",\"label\":\"T\u02b0\",\"shift_press\":\"T\u02b0\",\"shift_label\":\"T\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"k\",\"keys\":[{\"target\":\"k\",\"press\":\"k\u02b0\",\"label\":\"k\u02b0\",\"shift_press\":\"K\u02b0\",\"shift_label\":\"K\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"K\",\"keys\":[{\"target\":\"k\",\"press\":\"K\u02b0\",\"label\":\"K\u02b0\",\"shift_press\":\"K\u02b0\",\"shift_label\":\"K\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"q\",\"keys\":[{\"target\":\"q\",\"press\":\"q\u02b0\",\"label\":\"q\u02b0\",\"shift_press\":\"Q\u02b0\",\"shift_label\":\"Q\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"Q\",\"keys\":[{\"target\":\"q\",\"press\":\"Q\u02b0\",\"label\":\"Q\u02b0\",\"shift_press\":\"Q\u02b0\",\"shift_label\":\"Q\u02b0\",\"replace_prefix\":true}]}"
                + "]}"
        );
        assertRulesEquivalent(patSelf, manSelf, "", new String[] {"p", "t", "k", "q", "P", "T", "K", "Q"}, "append self-target");

        // Explicit target append pattern
        LayoutSpec patTgt = buildRuleTestLayout();
        patTgt.dynamicRules = new JSONObject(
            "{\"patterns\":[{\"type\":\"append\",\"triggers\":[\"p\",\"t\",\"k\",\"q\"],\"append\":\"\u02b0\",\"match_case\":true,\"target\":\"h\"}]}"
        );
        LayoutSpec manTgt = buildRuleTestLayout();
        manTgt.dynamicRules = new JSONObject(
            "{\"rules\":["
                + "{\"suffix\":\"p\",\"keys\":[{\"target\":\"h\",\"press\":\"p\u02b0\",\"label\":\"p\u02b0\",\"shift_press\":\"P\u02b0\",\"shift_label\":\"P\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"P\",\"keys\":[{\"target\":\"h\",\"press\":\"P\u02b0\",\"label\":\"P\u02b0\",\"shift_press\":\"P\u02b0\",\"shift_label\":\"P\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"t\",\"keys\":[{\"target\":\"h\",\"press\":\"t\u02b0\",\"label\":\"t\u02b0\",\"shift_press\":\"T\u02b0\",\"shift_label\":\"T\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"T\",\"keys\":[{\"target\":\"h\",\"press\":\"T\u02b0\",\"label\":\"T\u02b0\",\"shift_press\":\"T\u02b0\",\"shift_label\":\"T\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"k\",\"keys\":[{\"target\":\"h\",\"press\":\"k\u02b0\",\"label\":\"k\u02b0\",\"shift_press\":\"K\u02b0\",\"shift_label\":\"K\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"K\",\"keys\":[{\"target\":\"h\",\"press\":\"K\u02b0\",\"label\":\"K\u02b0\",\"shift_press\":\"K\u02b0\",\"shift_label\":\"K\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"q\",\"keys\":[{\"target\":\"h\",\"press\":\"q\u02b0\",\"label\":\"q\u02b0\",\"shift_press\":\"Q\u02b0\",\"shift_label\":\"Q\u02b0\",\"replace_prefix\":true}]},"
                + "{\"suffix\":\"Q\",\"keys\":[{\"target\":\"h\",\"press\":\"Q\u02b0\",\"label\":\"Q\u02b0\",\"shift_press\":\"Q\u02b0\",\"shift_label\":\"Q\u02b0\",\"replace_prefix\":true}]}"
                + "]}"
        );
        assertRulesEquivalent(patTgt, manTgt, "", new String[] {"p", "t", "k", "q", "P", "T", "K", "Q"}, "append explicit target");
    }

    private static void testRulePatternCharmap() throws Exception {
        // Mode-scoped charmap with auto_case
        LayoutSpec patMode = buildRuleTestLayout();
        patMode.dynamicRules = new JSONObject(
            "{\"patterns\":[{\"type\":\"charmap\",\"from\":[\"a\",\"e\"],\"to\":[\"\u0101\",\"\u0113\"],\"mode\":\"macron\",\"auto_case\":true}]}"
        );
        LayoutSpec manMode = buildRuleTestLayout();
        manMode.dynamicRules = new JSONObject(
            "{\"rules\":["
                + "{\"when_mode\":\"macron\",\"keys\":["
                + "{\"target\":\"a\",\"press\":\"\u0101\",\"label\":\"\u0101\",\"shift_press\":\"\u0100\",\"shift_label\":\"\u0100\"},"
                + "{\"target\":\"e\",\"press\":\"\u0113\",\"label\":\"\u0113\",\"shift_press\":\"\u0112\",\"shift_label\":\"\u0112\"}"
                + "]}"
                + "]}"
        );
        assertRulesEquivalent(patMode, manMode, "macron", new String[] {""}, "charmap mode macron");

        // Suffix-scoped charmap
        LayoutSpec patSuf = buildRuleTestLayout();
        patSuf.dynamicRules = new JSONObject(
            "{\"patterns\":[{\"type\":\"charmap\",\"from\":[\"a\",\"e\"],\"to\":[\"\u0101\",\"\u0113\"],\"suffix\":\"\u02d0\",\"auto_case\":true}]}"
        );
        LayoutSpec manSuf = buildRuleTestLayout();
        manSuf.dynamicRules = new JSONObject(
            "{\"rules\":["
                + "{\"suffix\":\"\u02d0\",\"keys\":["
                + "{\"target\":\"a\",\"press\":\"\u0101\",\"label\":\"\u0101\",\"shift_press\":\"\u0100\",\"shift_label\":\"\u0100\"},"
                + "{\"target\":\"e\",\"press\":\"\u0113\",\"label\":\"\u0113\",\"shift_press\":\"\u0112\",\"shift_label\":\"\u0112\"}"
                + "]}"
                + "]}"
        );
        assertRulesEquivalent(patSuf, manSuf, "", new String[] {"\u02d0"}, "charmap suffix");
    }

    private static void testRulePatternInvalidMismatch() throws Exception {
        LayoutSpec spec = buildRuleTestLayout();
        spec.dynamicRules = new JSONObject(
            "{\"patterns\":[{\"type\":\"charmap\",\"from\":[\"a\",\"e\"],\"to\":[\"\u0101\"]}]}"
        );
        List<String> errs = new ArrayList<>();
        StudioRuleEngine.extractNormalizedRules(spec, errs);
        assertFalse(errs.isEmpty(), "mismatched charmap from/to must populate errorsOut");
    }

    private static void assertRulesEquivalent(
        LayoutSpec patSpec, LayoutSpec manSpec, String mode, String[] contexts, String label
    ) {
        List<String> patErrs = new ArrayList<>();
        List<String> manErrs = new ArrayList<>();
        ExtractedRules patEx = StudioRuleEngine.extractNormalizedRules(patSpec, patErrs);
        ExtractedRules manEx = StudioRuleEngine.extractNormalizedRules(manSpec, manErrs);
        assertTrue(patErrs.isEmpty(), label + " pattern errors: " + patErrs);
        assertTrue(manErrs.isEmpty(), label + " manual errors: " + manErrs);
        assertEquals(manEx.rules.size(), patEx.rules.size(), label + " compiled rule count");

        StudioRuleEngine patEng = bindSyntheticEngine(patSpec, patEx);
        StudioRuleEngine manEng = bindSyntheticEngine(manSpec, manEx);
        for (String ctx : contexts) {
            Map<Integer, RuleKeyOverride> pMap = patEng.matchOverridesByViewId(mode, ctx);
            Map<Integer, RuleKeyOverride> mMap = manEng.matchOverridesByViewId(mode, ctx);
            assertEquals(mMap.keySet(), pMap.keySet(), label + " matched viewIds for ctx=" + ctx);
            for (Map.Entry<Integer, RuleKeyOverride> en : mMap.entrySet()) {
                RuleKeyOverride mv = en.getValue();
                RuleKeyOverride pv = pMap.get(en.getKey());
                assertEquals(mv.press, pv.press, label + " press for ctx=" + ctx + " vid=" + en.getKey());
                assertEquals(mv.shiftPress, pv.shiftPress, label + " shiftPress for ctx=" + ctx + " vid=" + en.getKey());
                assertEquals(mv.label, pv.label, label + " label for ctx=" + ctx + " vid=" + en.getKey());
                assertEquals(mv.shiftLabel, pv.shiftLabel, label + " shiftLabel for ctx=" + ctx + " vid=" + en.getKey());
                assertArrayEquals(mv.popups, pv.popups, label + " popups for ctx=" + ctx + " vid=" + en.getKey());
                assertArrayEquals(mv.shiftPopups, pv.shiftPopups, label + " shiftPopups for ctx=" + ctx + " vid=" + en.getKey());
            }
        }
    }

    // --- 5. StudioJsonCodec & StudioValidator ---

    private static void testCodecAndValidatorNewFields() throws Exception {
        LayoutSpec spec = buildSampleLayout("glak_proto", "GlakProto");
        spec.suppressAutocorrect = true;
        spec.suppressSuggestions = true;
        spec.fontBaselineOffset = -12.0f;
        spec.groupTag = "GlakFamily";

        String encoded = StudioJsonCodec.toJsonString(spec, true);
        JSONObject raw = new JSONObject(encoded);
        assertTrue(raw.optBoolean("suppress_autocorrect"), "encoded suppress_autocorrect");
        assertTrue(raw.optBoolean("suppress_suggestions"), "encoded suppress_suggestions");
        assertTrue(raw.has("font_baseline_offset"), "encoded font_baseline_offset");
        assertEquals("GlakFamily", raw.optString("group_tag"), "encoded group_tag");

        LayoutSpec decoded = StudioJsonCodec.fromJsonString(encoded);
        assertTrue(decoded.suppressAutocorrect, "decoded suppressAutocorrect");
        assertTrue(decoded.suppressSuggestions, "decoded suppressSuggestions");
        assertFloatEquals(-12.0f, decoded.fontBaselineOffset, 0.05f, "decoded fontBaselineOffset");
        assertEquals("GlakFamily", decoded.groupTag, "decoded groupTag");

        StudioValidator.ValidationResult ok = StudioValidator.validate(decoded);
        assertTrue(ok.isValid(), "valid baseline offset passes: " + ok.errors);

        // Out-of-range font_baseline_offset -> validation error
        LayoutSpec badOffset = decoded.copy();
        badOffset.fontBaselineOffset = 25.0f;
        StudioValidator.ValidationResult badRes = StudioValidator.validate(badOffset);
        assertFalse(badRes.isValid(), "out-of-range font_baseline_offset must produce error");

        // Non-ASCII variant -> validation warning
        LayoutSpec nonAsciiVar = decoded.copy();
        nonAsciiVar.variant = "glaksp\u0259wzt_desb";
        StudioValidator.ValidationResult warnRes = StudioValidator.validate(nonAsciiVar);
        assertFalse(warnRes.warnings.isEmpty(), "non-ASCII variant must produce warning");
    }

    // --- Helpers ---

    private static LayoutSpec buildSampleLayout(String id, String display) {
        LayoutSpec spec = new LayoutSpec();
        spec.studioId = id;
        spec.name = id;
        spec.variant = id;
        spec.displayName = display;
        spec.language = "en-US";
        List<KeySpec> row = new ArrayList<>();
        for (String ch : new String[] {"a", "b", "c"}) {
            KeySpec k = new KeySpec();
            k.charVal = ch;
            row.add(k);
        }
        spec.rows.add(row);
        return spec;
    }

    private static Set<String> toStringSet(JSONArray arr) {
        Set<String> s = new LinkedHashSet<>();
        if (arr == null) return s;
        for (int i = 0; i < arr.length(); i++) {
            s.add(arr.optString(i, ""));
        }
        return s;
    }

    private static void putZipText(ZipOutputStream zos, String name, String content) throws IOException {
        ZipEntry ze = new ZipEntry(name);
        zos.putNextEntry(ze);
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static void writeText(File f, String s) throws IOException {
        writeBytes(f, s.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeBytes(File f, byte[] data) throws IOException {
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(data);
        }
    }

    private static String readText(File f) throws IOException {
        return new String(readBytes(f), StandardCharsets.UTF_8);
    }

    private static byte[] readBytes(File f) throws IOException {
        try (FileInputStream fis = new FileInputStream(f)) {
            return readAll(fis);
        }
    }

    private static byte[] readAll(java.io.InputStream is) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursive(c);
        }
        f.delete();
    }
}
