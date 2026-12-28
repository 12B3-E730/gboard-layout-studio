package com.custom.gboard;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.fonts.Font;
import android.graphics.fonts.FontFamily;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.text.style.MetricAffectingSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.google.android.libraries.inputmethod.widgets.SoftKeyView;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Manages per-keyboard custom fonts (.ttf, .otf, .ttc) and system typeface presets,
 * handles SAF import validation, caching, and safe live application/reset on IME & Studio views.
 */
public final class StudioFontManager {
    private static final String TAG = "GboardStudioFonts";
    private static final int MAX_FONT_BYTES = 30 * 1024 * 1024;

    public static final String BUILTIN_DEFAULT = "";
    public static final String BUILTIN_SANS = "@sans";
    public static final String BUILTIN_SERIF = "@serif";
    public static final String BUILTIN_MONO = "@mono";

    public static final class FontEntry {
        public final String fontRef;
        public final String displayName;
        public final long sizeBytes;
        public final boolean builtin;
        public final Typeface typeface;
        public final String subtitle;

        public FontEntry(String fontRef, String displayName, long sizeBytes, boolean builtin, Typeface typeface) {
            this(fontRef, displayName, sizeBytes, builtin, typeface, "");
        }

        public FontEntry(String fontRef, String displayName, long sizeBytes, boolean builtin, Typeface typeface, String subtitle) {
            this.fontRef = fontRef;
            this.displayName = displayName;
            this.sizeBytes = sizeBytes;
            this.builtin = builtin;
            this.typeface = typeface;
            this.subtitle = subtitle != null ? subtitle : "";
        }
    }

    private static final class KeyboardFontPolicy {
        Typeface typeface;
        float scale = 1.0f;
        float baselineOffsetPct = 0.0f;
    }

    private static final Map<String, Typeface> sTypefaceCache = new HashMap<>();
    private static final Map<String, CmapCoverage> sCoverageCache = new HashMap<>();
    private static final WeakHashMap<Typeface, CmapCoverage> sTypefaceCoverage = new WeakHashMap<>();
    private static final WeakHashMap<TextView, Typeface> sModifiedTextViews = new WeakHashMap<>();
    private static final WeakHashMap<TextView, float[]> sTextSizeState = new WeakHashMap<>();
    private static final WeakHashMap<TextView, float[]> sTranslationState = new WeakHashMap<>();
    private static final WeakHashMap<TextView, FallbackTextWatcher> sTextWatchers = new WeakHashMap<>();
    private static final WeakHashMap<View, KeyboardFontPolicy> sKeyboardPolicies = new WeakHashMap<>();
    private static final WeakHashMap<ViewGroup, ChainedHierarchyListener> sHierarchyWatchers = new WeakHashMap<>();

    private StudioFontManager() {}

    public static boolean isBuiltinFont(String ref) {
        return BUILTIN_SANS.equals(ref) || BUILTIN_SERIF.equals(ref) || BUILTIN_MONO.equals(ref);
    }

    public static boolean hasCustomFont(LayoutSpec spec) {
        if (spec == null) return false;
        boolean hasRef = spec.fontFile != null && !spec.fontFile.trim().isEmpty();
        boolean hasScale = Math.abs(clampScale(spec.fontScale) - 1.0f) > 0.005f;
        boolean hasOffset = Math.abs(clampBaselineOffset(spec.fontBaselineOffset)) > 0.1f;
        return hasRef || hasScale || hasOffset;
    }

    public static boolean hasAppliedFont(View bodyRoot) {
        if (bodyRoot == null) return false;
        synchronized (sKeyboardPolicies) {
            KeyboardFontPolicy p = sKeyboardPolicies.get(bodyRoot);
            if (p == null) return false;
            return p.typeface != null
                || Math.abs(p.scale - 1.0f) > 0.005f
                || Math.abs(p.baselineOffsetPct) > 0.1f;
        }
    }

    public static float clampScale(float scale) {
        if (Float.isNaN(scale) || Float.isInfinite(scale) || scale <= 0f) return 1.0f;
        if (scale < 0.5f) return 0.5f;
        if (scale > 2.0f) return 2.0f;
        return scale;
    }

    public static float clampBaselineOffset(float pct) {
        if (Float.isNaN(pct) || Float.isInfinite(pct)) return 0.0f;
        if (pct < -20.0f) return -20.0f;
        if (pct > 20.0f) return 20.0f;
        return pct;
    }

    public static List<FontEntry> getBuiltinPresets() {
        List<FontEntry> list = new ArrayList<>();
        list.add(new FontEntry(BUILTIN_DEFAULT, "Gboard Default", 0L, true, null,
            "Fallback: Gboard's default typeface"));
        list.add(new FontEntry(BUILTIN_SANS, "Sans Serif", 0L, true, Typeface.SANS_SERIF,
            "Built-in preset"));
        list.add(new FontEntry(BUILTIN_SERIF, "Serif", 0L, true, Typeface.SERIF,
            "Built-in preset"));
        list.add(new FontEntry(BUILTIN_MONO, "Monospace", 0L, true, Typeface.MONOSPACE,
            "Built-in preset"));
        return list;
    }

    public static List<FontEntry> listImportedFonts(Context ctx) {
        List<FontEntry> out = new ArrayList<>();
        if (ctx == null) return out;
        File dir = StudioStore.getFontsDir(ctx);
        File[] files = dir.listFiles();
        if (files == null) return out;
        Arrays.sort(files, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (File f : files) {
            if (!f.isFile() || !isSupportedFontExtension(f.getName())) continue;
            String name = f.getName();
            Typeface tf = resolveTypeface(ctx, name);
            if (tf == null) continue;
            out.add(new FontEntry(name, friendlyNameFromFile(name), f.length(), false, tf));
        }
        return out;
    }

    public static Typeface resolveTypeface(Context ctx, LayoutSpec spec) {
        if (spec == null || spec.fontFile == null) return null;
        return resolveTypeface(ctx, spec.fontFile);
    }

    public static Typeface resolveTypeface(Context ctx, String fontRef) {
        if (fontRef == null) return null;
        String ref = fontRef.trim();
        if (ref.isEmpty()) return null;
        if (BUILTIN_SANS.equals(ref)) return Typeface.SANS_SERIF;
        if (BUILTIN_SERIF.equals(ref)) return Typeface.SERIF;
        if (BUILTIN_MONO.equals(ref)) return Typeface.MONOSPACE;
        if (ctx == null) return null;

        String safeName = sanitizeBasename(ref);
        if (safeName.isEmpty()) return null;

        File f = new File(StudioStore.getFontsDir(ctx), safeName);
        if (!f.isFile() || f.length() < 12) return null;

        String cacheKey = f.getAbsolutePath() + "#" + f.length() + "#" + f.lastModified();
        synchronized (sTypefaceCache) {
            Typeface cached = sTypefaceCache.get(cacheKey);
            if (cached != null) return cached;
        }
        try {
            Typeface loaded = buildTypefaceWithFallback(f);
            CmapCoverage cov = CmapCoverage.fromFontFile(f);
            if (loaded != null) {
                synchronized (sTypefaceCache) {
                    sTypefaceCache.put(cacheKey, loaded);
                    if (cov != null) sCoverageCache.put(cacheKey, cov);
                }
                if (cov != null) {
                    synchronized (sTypefaceCoverage) {
                        sTypefaceCoverage.put(loaded, cov);
                    }
                }
            }
            return loaded;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to load font: " + f.getAbsolutePath(), t);
            return null;
        }
    }

    private static Typeface buildTypefaceWithFallback(File f) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                Font font = new Font.Builder(f).build();
                FontFamily family = new FontFamily.Builder(font).build();
                Typeface built = new Typeface.CustomFallbackBuilder(family)
                    .setSystemFallback("sans-serif")
                    .build();
                if (built != null) return built;
            } catch (Throwable t) {
                Log.w(TAG, "CustomFallbackBuilder failed for " + f.getName() + ", falling back to createFromFile", t);
            }
        }
        return Typeface.createFromFile(f);
    }

    private static CmapCoverage getCoverage(Typeface tf) {
        if (tf == null) return null;
        synchronized (sTypefaceCoverage) {
            return sTypefaceCoverage.get(tf);
        }
    }

    private static boolean isPrivateUseCodePoint(int cp) {
        return (cp >= 0xE000 && cp <= 0xF8FF)
            || (cp >= 0xF0000 && cp <= 0xFFFFD)
            || (cp >= 0x100000 && cp <= 0x10FFFD);
    }

    private static boolean isNeutralWhitespace(int cp) {
        return cp == ' ' || cp == '\t' || cp == '\n' || cp == '\r' || cp == '\u00A0';
    }

    private static final class StudioTypefaceSpan extends MetricAffectingSpan {
        final Typeface tf;

        StudioTypefaceSpan(Typeface tf) {
            this.tf = tf;
        }

        @Override public void updateDrawState(TextPaint ds) {
            apply(ds);
        }

        @Override public void updateMeasureState(TextPaint paint) {
            apply(paint);
        }

        private void apply(Paint p) {
            if (tf != null) p.setTypeface(tf);
        }
    }

    private static final class FallbackTextWatcher implements TextWatcher {
        final TextView tv;
        volatile Typeface origTf;
        volatile Typeface targetTf;
        volatile CmapCoverage cov;
        volatile boolean active;
        boolean updating;

        FallbackTextWatcher(TextView tv) {
            this.tv = tv;
        }

        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

        @Override public void afterTextChanged(Editable s) {
            if (!active || updating) return;
            updating = true;
            try {
                applyTypefaceWithFallback(tv, origTf, targetTf, cov, false);
            } finally {
                updating = false;
            }
        }
    }

    private static final class CmapCoverage {
        final int[] starts;
        final int[] ends;

        CmapCoverage(int[] starts, int[] ends) {
            this.starts = starts;
            this.ends = ends;
        }

        boolean hasCodePoint(int cp) {
            int lo = 0;
            int hi = starts.length - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (cp < starts[mid]) hi = mid - 1;
                else if (cp > ends[mid]) lo = mid + 1;
                else return true;
            }
            return false;
        }

        static CmapCoverage fromFontFile(File f) {
            try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
                long len = raf.length();
                if (len < 12) return null;
                int sfntOffset = 0;
                int tag0 = raf.readInt();
                if (tag0 == 0x74746366) { // 'ttcf'
                    raf.seek(8);
                    int numFonts = raf.readInt();
                    if (numFonts <= 0) return null;
                    sfntOffset = raf.readInt();
                    if (sfntOffset < 0 || sfntOffset + 12 > len) return null;
                }
                raf.seek(sfntOffset + 4L);
                int numTables = raf.readUnsignedShort();
                raf.seek(sfntOffset + 12L);
                int cmapOff = -1;
                int cmapLen = 0;
                for (int i = 0; i < numTables; i++) {
                    if (raf.getFilePointer() + 16 > len) break;
                    int tTag = raf.readInt();
                    raf.skipBytes(4); // checksum
                    int off = raf.readInt();
                    int tLen = raf.readInt();
                    if (tTag == 0x636D6170) { // 'cmap'
                        cmapOff = off;
                        cmapLen = tLen;
                        break;
                    }
                }
                if (cmapOff < 0 || cmapLen < 4 || (long) cmapOff + cmapLen > len) return null;
                byte[] cmap = new byte[cmapLen];
                raf.seek(cmapOff);
                raf.readFully(cmap);

                int numSub = u16(cmap, 2);
                int sub12 = -1;
                int sub4 = -1;
                for (int i = 0; i < numSub; i++) {
                    int rec = 4 + i * 8;
                    if (rec + 8 > cmap.length) break;
                    int platform = u16(cmap, rec);
                    int encoding = u16(cmap, rec + 2);
                    int sOff = s32(cmap, rec + 4);
                    if (sOff < 0 || sOff + 4 > cmap.length) continue;
                    int fmt = u16(cmap, sOff);
                    boolean unicodePlatform = (platform == 0) || (platform == 3 && (encoding == 1 || encoding == 10));
                    if (!unicodePlatform) continue;
                    if (fmt == 12 && (platform == 0 || encoding == 10)) {
                        sub12 = sOff;
                    } else if (fmt == 4 && sub4 < 0) {
                        sub4 = sOff;
                    }
                }
                if (sub12 >= 0) {
                    CmapCoverage c12 = parseFormat12(cmap, sub12);
                    if (c12 != null && c12.starts.length > 0) return c12;
                }
                if (sub4 >= 0) {
                    CmapCoverage c4 = parseFormat4(cmap, sub4);
                    if (c4 != null && c4.starts.length > 0) return c4;
                }
                return null;
            } catch (Throwable t) {
                return null;
            }
        }

        private static CmapCoverage parseFormat12(byte[] d, int off) {
            if (off + 16 > d.length) return null;
            int nGroups = s32(d, off + 12);
            if (nGroups <= 0 || nGroups > 200000) return null;
            ArrayList<int[]> ranges = new ArrayList<>(Math.min(nGroups, 1024));
            int p = off + 16;
            for (int i = 0; i < nGroups; i++) {
                if (p + 12 > d.length) break;
                long s = u32(d, p);
                long e = u32(d, p + 4);
                long startGid = u32(d, p + 8);
                p += 12;
                if (s > e || s > 0x10FFFFL) continue;
                if (e > 0x10FFFFL) e = 0x10FFFFL;
                if (startGid == 0L) {
                    s++;
                    if (s > e) continue;
                }
                ranges.add(new int[] {(int) s, (int) e});
            }
            return compactRanges(ranges);
        }

        private static CmapCoverage parseFormat4(byte[] d, int off) {
            if (off + 16 > d.length) return null;
            int segCount = u16(d, off + 6) / 2;
            if (segCount <= 0) return null;
            int endOff = off + 14;
            int startOff = endOff + segCount * 2 + 2;
            int deltaOff = startOff + segCount * 2;
            int rangeOff = deltaOff + segCount * 2;
            if (rangeOff + segCount * 2 > d.length) return null;
            ArrayList<int[]> ranges = new ArrayList<>();
            for (int i = 0; i < segCount; i++) {
                int endC = u16(d, endOff + i * 2);
                int startC = u16(d, startOff + i * 2);
                if (startC == 0xFFFF && endC == 0xFFFF) break;
                if (startC > endC) continue;
                int idDelta = (short) u16(d, deltaOff + i * 2);
                int idRO = u16(d, rangeOff + i * 2);
                if (idRO == 0) {
                    int runStart = -1;
                    for (int c = startC; c <= endC; c++) {
                        int gid = (c + idDelta) & 0xFFFF;
                        if (gid != 0) {
                            if (runStart < 0) runStart = c;
                        } else if (runStart >= 0) {
                            ranges.add(new int[] {runStart, c - 1});
                            runStart = -1;
                        }
                    }
                    if (runStart >= 0) ranges.add(new int[] {runStart, endC});
                } else {
                    int runStart = -1;
                    for (int c = startC; c <= endC; c++) {
                        int gOff = rangeOff + i * 2 + idRO + (c - startC) * 2;
                        int gid = 0;
                        if (gOff >= 0 && gOff + 2 <= d.length) {
                            gid = u16(d, gOff);
                            if (gid != 0) gid = (gid + idDelta) & 0xFFFF;
                        }
                        if (gid != 0) {
                            if (runStart < 0) runStart = c;
                        } else if (runStart >= 0) {
                            ranges.add(new int[] {runStart, c - 1});
                            runStart = -1;
                        }
                    }
                    if (runStart >= 0) ranges.add(new int[] {runStart, endC});
                }
            }
            return compactRanges(ranges);
        }

        private static CmapCoverage compactRanges(ArrayList<int[]> raw) {
            if (raw.isEmpty()) return null;
            Collections.sort(raw, new Comparator<int[]>() {
                @Override public int compare(int[] a, int[] b) {
                    return Integer.compare(a[0], b[0]);
                }
            });
            ArrayList<int[]> merged = new ArrayList<>(raw.size());
            int[] cur = new int[] {raw.get(0)[0], raw.get(0)[1]};
            for (int i = 1; i < raw.size(); i++) {
                int[] nx = raw.get(i);
                if (nx[0] <= cur[1] + 1) {
                    if (nx[1] > cur[1]) cur[1] = nx[1];
                } else {
                    merged.add(cur);
                    cur = new int[] {nx[0], nx[1]};
                }
            }
            merged.add(cur);
            int[] s = new int[merged.size()];
            int[] e = new int[merged.size()];
            for (int i = 0; i < merged.size(); i++) {
                s[i] = merged.get(i)[0];
                e[i] = merged.get(i)[1];
            }
            return new CmapCoverage(s, e);
        }

        private static int u16(byte[] d, int off) {
            return ((d[off] & 0xFF) << 8) | (d[off + 1] & 0xFF);
        }

        private static int s32(byte[] d, int off) {
            return ((d[off] & 0xFF) << 24) | ((d[off + 1] & 0xFF) << 16)
                | ((d[off + 2] & 0xFF) << 8) | (d[off + 3] & 0xFF);
        }

        private static long u32(byte[] d, int off) {
            return s32(d, off) & 0xFFFFFFFFL;
        }
    }

    public static synchronized FontEntry importFontFromUri(Context ctx, Uri uri) throws IOException {
        if (ctx == null || uri == null) {
            throw new IllegalArgumentException("No font file URI selected.");
        }
        ContentResolver cr = ctx.getContentResolver();
        String origName = queryDisplayName(cr, uri);
        String ext = extractSupportedExt(origName);
        File dir = StudioStore.getFontsDir(ctx);
        File tmp = File.createTempFile(".import_", ext.isEmpty() ? ".ttf" : ext, dir);
        byte[] head = new byte[16];
        int headLen = 0;
        long total = 0L;
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (Throwable t) {
            throw new IOException("SHA-256 unavailable", t);
        }

        try (InputStream is = cr.openInputStream(uri)) {
            if (is == null) throw new IOException("Unable to open selected file stream.");
            byte[] buf = new byte[8192];
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                int n;
                while ((n = is.read(buf)) > 0) {
                    if (headLen < head.length) {
                        int copy = Math.min(n, head.length - headLen);
                        System.arraycopy(buf, 0, head, headLen, copy);
                        headLen += copy;
                    }
                    total += n;
                    if (total > MAX_FONT_BYTES) {
                        throw new IllegalArgumentException("Font file exceeds 30 MB limit.");
                    }
                    sha.update(buf, 0, n);
                    fos.write(buf, 0, n);
                }
            }

            if (total < 12) {
                throw new IllegalArgumentException("Selected file is empty or too small to be a valid font.");
            }
            String err = validateFontHeader(head, headLen);
            if (err != null) {
                throw new IllegalArgumentException(err);
            }

            if (ext.isEmpty()) {
                ext = inferExtFromHeader(head, headLen);
            }
            Typeface testTf;
            try {
                testTf = Typeface.createFromFile(tmp);
            } catch (Throwable t) {
                throw new IllegalArgumentException("Android rejected this font file: " + t.getMessage());
            }
            if (testTf == null) {
                throw new IllegalArgumentException("Unable to parse font into an Android Typeface.");
            }

            byte[] importedHash = sha.digest();
            File[] existingFiles = dir.listFiles();
            if (existingFiles != null) {
                for (File ef : existingFiles) {
                    if (!ef.isFile() || ef.equals(tmp) || ef.getName().startsWith(".import_")) continue;
                    if (ef.length() == total && isSupportedFontExtension(ef.getName())) {
                        byte[] existingHash = sha256File(ef);
                        if (existingHash != null && Arrays.equals(importedHash, existingHash)) {
                            tmp.delete();
                            Typeface cached = resolveTypeface(ctx, ef.getName());
                            return new FontEntry(ef.getName(), friendlyNameFromFile(ef.getName()), ef.length(), false,
                                cached != null ? cached : testTf);
                        }
                    }
                }
            }

            String stem = stripExtension(sanitizeBasename(origName != null ? origName : "custom_font"));
            if (stem.isEmpty()) stem = "custom_font";
            File dest = new File(dir, stem + ext);
            int suffix = 2;
            while (dest.exists()) {
                dest = new File(dir, stem + "_" + suffix + ext);
                suffix++;
            }
            boolean destCreated = false;
            try {
                if (!tmp.renameTo(dest)) {
                    destCreated = true;
                    copyFile(tmp, dest);
                    tmp.delete();
                } else {
                    destCreated = true;
                }
                Typeface loaded = Typeface.createFromFile(dest);
                if (loaded == null) loaded = testTf;
                synchronized (sTypefaceCache) {
                    String cacheKey = dest.getAbsolutePath() + "#" + dest.length() + "#" + dest.lastModified();
                    sTypefaceCache.put(cacheKey, loaded);
                }
                return new FontEntry(dest.getName(), friendlyNameFromFile(dest.getName()), dest.length(), false, loaded);
            } catch (IOException | RuntimeException e) {
                if (destCreated && dest.exists()) {
                    dest.delete();
                }
                throw e;
            }
        } catch (IOException | RuntimeException e) {
            tmp.delete();
            throw e;
        }
    }

    public static boolean deleteImportedFont(Context ctx, String fontRef) {
        if (ctx == null || fontRef == null || isBuiltinFont(fontRef)) return false;
        String safeName = sanitizeBasename(fontRef);
        if (safeName.isEmpty()) return false;
        File f = new File(StudioStore.getFontsDir(ctx), safeName);
        boolean deleted = f.isFile() && f.delete();
        synchronized (sTypefaceCache) {
            List<String> drop = new ArrayList<>();
            String prefix = f.getAbsolutePath() + "#";
            for (String k : sTypefaceCache.keySet()) {
                if (k.startsWith(prefix)) drop.add(k);
            }
            for (String k : drop) {
                sTypefaceCache.remove(k);
                sCoverageCache.remove(k);
            }
        }
        return deleted;
    }

    public static String describeFont(Context ctx, LayoutSpec spec) {
        if (spec == null || spec.fontFile == null || spec.fontFile.trim().isEmpty()) {
            float sc = spec != null ? clampScale(spec.fontScale) : 1.0f;
            if (Math.abs(sc - 1.0f) > 0.005f) {
                return String.format(Locale.US, "Gboard Default (%.2fx)", sc);
            }
            return "Gboard Default";
        }
        String ref = spec.fontFile.trim();
        String base;
        boolean missing = false;
        if (BUILTIN_SANS.equals(ref)) base = "Sans Serif";
        else if (BUILTIN_SERIF.equals(ref)) base = "Serif";
        else if (BUILTIN_MONO.equals(ref)) base = "Monospace";
        else {
            String friendly = (spec.fontName != null && !spec.fontName.trim().isEmpty())
                ? spec.fontName.trim()
                : friendlyNameFromFile(ref);
            Typeface tf = ctx != null ? resolveTypeface(ctx, ref) : null;
            base = friendly;
            missing = (ctx != null && tf == null);
        }
        float sc = clampScale(spec.fontScale);
        boolean hasScale = Math.abs(sc - 1.0f) > 0.005f;
        if (missing) {
            return hasScale
                ? String.format(Locale.US, "Missing: %s (%.2fx, fallback: Gboard Default)", base, sc)
                : ("Missing: " + base + " (fallback: Gboard Default)");
        }
        return hasScale ? String.format(Locale.US, "%s (%.2fx)", base, sc) : base;
    }

    public static void applyToTextView(TextView tv, Typeface customTf, boolean preserveBoldStyle, float scale) {
        applyToTextView(tv, customTf, preserveBoldStyle, scale, 0.0f);
    }

    public static void applyToTextView(
        TextView tv,
        Typeface customTf,
        boolean preserveBoldStyle,
        float scale,
        float baselineOffsetPct
    ) {
        if (tv == null) return;
        float clampedScale = clampScale(scale);
        float clampedOffset = clampBaselineOffset(baselineOffsetPct);

        synchronized (sModifiedTextViews) {
            if (customTf != null) {
                Typeface curTf = tv.getTypeface();
                if (!sModifiedTextViews.containsKey(tv)) {
                    sModifiedTextViews.put(tv, curTf);
                }
                Typeface origTf = sModifiedTextViews.get(tv);
                CmapCoverage cov = getCoverage(customTf);
                Typeface targetTf = customTf;
                if (preserveBoldStyle && origTf != null && origTf.isBold() && !customTf.isBold()) {
                    try {
                        targetTf = Typeface.create(customTf, Typeface.BOLD);
                        if (cov != null && targetTf != null && targetTf != customTf) {
                            synchronized (sTypefaceCoverage) {
                                sTypefaceCoverage.put(targetTf, cov);
                            }
                        }
                    } catch (Throwable ignored) {
                        targetTf = customTf;
                    }
                }
                applyTypefaceWithFallback(tv, origTf, targetTf, cov, true);
            } else if (sModifiedTextViews.containsKey(tv)) {
                Typeface origTf = sModifiedTextViews.remove(tv);
                FallbackTextWatcher w;
                synchronized (sTextWatchers) {
                    w = sTextWatchers.get(tv);
                }
                if (w != null) w.active = false;
                stripStudioTypefaceSpans(tv);
                if (tv.getTypeface() != origTf) {
                    tv.setTypeface(origTf);
                }
            }
        }

        synchronized (sTextSizeState) {
            float curPx = tv.getTextSize();
            float[] state = sTextSizeState.get(tv);
            if (state == null || Math.abs(curPx - state[1]) > 0.25f) {
                state = new float[] {curPx, curPx};
                sTextSizeState.put(tv, state);
            }
            float basePx = state[0];
            if (Math.abs(clampedScale - 1.0f) <= 0.005f) {
                if (Math.abs(curPx - basePx) > 0.25f) {
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, basePx);
                }
                state[1] = basePx;
                sTextSizeState.remove(tv);
            } else {
                float targetPx = Math.max(4f, basePx * clampedScale);
                if (Math.abs(curPx - targetPx) > 0.25f) {
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, targetPx);
                }
                state[1] = tv.getTextSize();
            }
        }

        synchronized (sTranslationState) {
            float curTransY = tv.getTranslationY();
            float[] state = sTranslationState.get(tv);
            if (state == null || Math.abs(curTransY - state[1]) > 0.25f) {
                state = new float[] {curTransY, curTransY};
                sTranslationState.put(tv, state);
            }
            float origTransY = state[0];
            if (Math.abs(clampedOffset) <= 0.1f) {
                if (Math.abs(curTransY - origTransY) > 0.25f) {
                    tv.setTranslationY(origTransY);
                }
                state[1] = origTransY;
                sTranslationState.remove(tv);
            } else {
                float targetTransY = origTransY + (tv.getTextSize() * (clampedOffset / 100.0f));
                if (Math.abs(curTransY - targetTransY) > 0.25f) {
                    tv.setTranslationY(targetTransY);
                }
                state[1] = tv.getTranslationY();
            }
        }
    }

    private static void applyTypefaceWithFallback(
        TextView tv,
        Typeface origTf,
        Typeface targetTf,
        CmapCoverage cov,
        boolean attachWatcher
    ) {
        CharSequence cs = tv.getText();
        boolean hasText = cs != null && cs.length() > 0;
        if (attachWatcher && (cov != null || hasPrivateUse(cs))) {
            FallbackTextWatcher w;
            synchronized (sTextWatchers) {
                w = sTextWatchers.get(tv);
                if (w == null) {
                    w = new FallbackTextWatcher(tv);
                    sTextWatchers.put(tv, w);
                    tv.addTextChangedListener(w);
                }
            }
            w.origTf = origTf;
            w.targetTf = targetTf;
            w.cov = cov;
            w.active = true;
        }

        if (!hasText) {
            if (tv.getTypeface() != targetTf) tv.setTypeface(targetTf);
            return;
        }

        if (cov == null) {
            if (hasPrivateUse(cs)) {
                stripStudioTypefaceSpans(tv);
                if (tv.getTypeface() != origTf) tv.setTypeface(origTf);
            } else {
                stripStudioTypefaceSpans(tv);
                if (tv.getTypeface() != targetTf) tv.setTypeface(targetTf);
            }
            return;
        }

        int len = cs.length();
        boolean anySupported = false;
        boolean anyMissing = false;
        for (int i = 0; i < len; ) {
            int cp = Character.codePointAt(cs, i);
            int step = Character.charCount(cp);
            if (!isNeutralWhitespace(cp)) {
                if (!isPrivateUseCodePoint(cp) && cov.hasCodePoint(cp)) {
                    anySupported = true;
                } else {
                    anyMissing = true;
                }
            }
            i += step;
        }

        if (!anyMissing) {
            stripStudioTypefaceSpans(tv);
            if (tv.getTypeface() != targetTf) tv.setTypeface(targetTf);
            return;
        }
        if (!anySupported) {
            stripStudioTypefaceSpans(tv);
            if (tv.getTypeface() != origTf) tv.setTypeface(origTf);
            return;
        }

        if (tv.getTypeface() != origTf) tv.setTypeface(origTf);
        SpannableString sp = (cs instanceof SpannableString) ? (SpannableString) cs : new SpannableString(cs);
        boolean changed = !(cs instanceof Spanned);
        if (cs instanceof Spanned) {
            StudioTypefaceSpan[] oldSpans = ((Spanned) cs).getSpans(0, len, StudioTypefaceSpan.class);
            if (oldSpans != null && oldSpans.length > 0) {
                for (StudioTypefaceSpan s : oldSpans) sp.removeSpan(s);
                changed = true;
            }
        }
        int runStart = -1;
        boolean runSup = false;
        for (int i = 0; i < len; ) {
            int cp = Character.codePointAt(cs, i);
            int step = Character.charCount(cp);
            boolean sup = isNeutralWhitespace(cp) ? runSup : (!isPrivateUseCodePoint(cp) && cov.hasCodePoint(cp));
            if (runStart < 0) {
                runStart = i;
                runSup = sup;
            } else if (sup != runSup) {
                sp.setSpan(new StudioTypefaceSpan(runSup ? targetTf : origTf), runStart, i, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                runStart = i;
                runSup = sup;
                changed = true;
            }
            i += step;
        }
        if (runStart >= 0) {
            sp.setSpan(new StudioTypefaceSpan(runSup ? targetTf : origTf), runStart, len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            changed = true;
        }
        if (changed) {
            FallbackTextWatcher w;
            synchronized (sTextWatchers) {
                w = sTextWatchers.get(tv);
            }
            if (w != null) w.updating = true;
            try {
                tv.setText(sp, TextView.BufferType.SPANNABLE);
            } finally {
                if (w != null) w.updating = false;
            }
        }
    }

    private static boolean hasPrivateUse(CharSequence cs) {
        if (cs == null) return false;
        for (int i = 0; i < cs.length(); ) {
            int cp = Character.codePointAt(cs, i);
            if (isPrivateUseCodePoint(cp)) return true;
            i += Character.charCount(cp);
        }
        return false;
    }

    private static void stripStudioTypefaceSpans(TextView tv) {
        CharSequence cs = tv.getText();
        if (!(cs instanceof Spanned)) return;
        StudioTypefaceSpan[] spans = ((Spanned) cs).getSpans(0, cs.length(), StudioTypefaceSpan.class);
        if (spans == null || spans.length == 0) return;
        FallbackTextWatcher w;
        synchronized (sTextWatchers) {
            w = sTextWatchers.get(tv);
        }
        if (w != null) w.updating = true;
        try {
            if (cs instanceof Spannable) {
                Spannable sp = (Spannable) cs;
                for (StudioTypefaceSpan s : spans) sp.removeSpan(s);
            } else {
                tv.setText(cs.toString());
            }
        } finally {
            if (w != null) w.updating = false;
        }
    }

    public static void applyToKeyboardView(Context ctx, View bodyRoot, LayoutSpec spec, int inputAreaId, Object skipTag) {
        if (bodyRoot == null) return;
        Typeface tf = resolveTypeface(ctx, spec);
        float scale = spec != null ? clampScale(spec.fontScale) : 1.0f;
        float offsetPct = spec != null ? clampBaselineOffset(spec.fontBaselineOffset) : 0.0f;

        KeyboardFontPolicy policy;
        synchronized (sKeyboardPolicies) {
            policy = sKeyboardPolicies.get(bodyRoot);
            if (policy == null) {
                policy = new KeyboardFontPolicy();
                sKeyboardPolicies.put(bodyRoot, policy);
            }
            policy.typeface = tf;
            policy.scale = scale;
            policy.baselineOffsetPct = offsetPct;
        }

        View inputArea = (inputAreaId != 0) ? bodyRoot.findViewById(inputAreaId) : null;
        if (inputArea != null && inputArea.getParent() instanceof ViewGroup) {
            ViewGroup outer = (ViewGroup) inputArea.getParent();
            for (int i = 0; i < outer.getChildCount(); i++) {
                View child = outer.getChildAt(i);
                if (skipTag != null && skipTag.equals(child.getTag())) continue;
                applySubtree(child, policy, skipTag);
            }
        } else {
            applySubtree(bodyRoot, policy, skipTag);
        }
    }

    private static void applySubtree(View view, final KeyboardFontPolicy policy, final Object skipTag) {
        if (view == null) return;
        if (skipTag != null && skipTag.equals(view.getTag())) return;

        if (view instanceof TextView) {
            applyToTextView((TextView) view, policy.typeface, true, policy.scale, policy.baselineOffsetPct);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            if (vg instanceof SoftKeyView) {
                boolean hasPolicy = policy.typeface != null
                    || Math.abs(policy.scale - 1.0f) > 0.005f
                    || Math.abs(policy.baselineOffsetPct) > 0.1f;
                if (hasPolicy) {
                    attachWatcherIfNeeded(vg, policy, skipTag);
                } else {
                    updateWatcherIfPresent(vg, policy, skipTag);
                }
            }
            for (int i = 0; i < vg.getChildCount(); i++) {
                applySubtree(vg.getChildAt(i), policy, skipTag);
            }
        }
    }

    private static final class ChainedHierarchyListener implements ViewGroup.OnHierarchyChangeListener {
        final ViewGroup.OnHierarchyChangeListener delegate;
        volatile KeyboardFontPolicy policy;
        volatile Object skipTag;
        boolean dispatching;

        ChainedHierarchyListener(ViewGroup.OnHierarchyChangeListener delegate, KeyboardFontPolicy policy, Object skipTag) {
            this.delegate = delegate;
            this.policy = policy;
            this.skipTag = skipTag;
        }

        @Override public void onChildViewAdded(View parent, View child) {
            if (dispatching) return;
            dispatching = true;
            try {
                if (delegate != null) {
                    delegate.onChildViewAdded(parent, child);
                }
                KeyboardFontPolicy p = policy;
                if (p != null && (p.typeface != null || Math.abs(p.scale - 1.0f) > 0.005f || Math.abs(p.baselineOffsetPct) > 0.1f)) {
                    applySubtree(child, p, skipTag);
                }
            } finally {
                dispatching = false;
            }
        }

        @Override public void onChildViewRemoved(View parent, View child) {
            if (dispatching) return;
            dispatching = true;
            try {
                if (delegate != null) {
                    delegate.onChildViewRemoved(parent, child);
                }
            } finally {
                dispatching = false;
            }
        }
    }

    private static ViewGroup.OnHierarchyChangeListener getPriorHierarchyListener(ViewGroup vg) {
        try {
            java.lang.reflect.Field f = ViewGroup.class.getDeclaredField("mOnHierarchyChangeListener");
            f.setAccessible(true);
            Object val = f.get(vg);
            if (val instanceof ViewGroup.OnHierarchyChangeListener) {
                return (ViewGroup.OnHierarchyChangeListener) val;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void updateWatcherIfPresent(ViewGroup vg, KeyboardFontPolicy policy, Object skipTag) {
        synchronized (sHierarchyWatchers) {
            ChainedHierarchyListener existing = sHierarchyWatchers.get(vg);
            if (existing != null) {
                existing.policy = policy;
                existing.skipTag = skipTag;
            }
        }
    }

    private static void attachWatcherIfNeeded(ViewGroup vg, final KeyboardFontPolicy policy, final Object skipTag) {
        synchronized (sHierarchyWatchers) {
            ViewGroup.OnHierarchyChangeListener current = getPriorHierarchyListener(vg);
            if (current instanceof ChainedHierarchyListener) {
                ChainedHierarchyListener chained = (ChainedHierarchyListener) current;
                chained.policy = policy;
                chained.skipTag = skipTag;
                sHierarchyWatchers.put(vg, chained);
                return;
            }
            ChainedHierarchyListener existing = sHierarchyWatchers.get(vg);
            if (existing != null && current == null) {
                existing.policy = policy;
                existing.skipTag = skipTag;
                return;
            }
            ChainedHierarchyListener listener = new ChainedHierarchyListener(current, policy, skipTag);
            sHierarchyWatchers.put(vg, listener);
            vg.setOnHierarchyChangeListener(listener);
        }
    }

    public static String validateFontHeader(byte[] head, int len) {
        if (head == null || len < 4) {
            return "File too short to inspect font header.";
        }
        int b0 = head[0] & 0xFF;
        int b1 = head[1] & 0xFF;
        int b2 = head[2] & 0xFF;
        int b3 = head[3] & 0xFF;
        // TrueType 0x00010000
        if (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) return null;
        String tag = new String(new byte[] {(byte) b0, (byte) b1, (byte) b2, (byte) b3});
        if ("OTTO".equals(tag) || "true".equals(tag) || "typ1".equals(tag) || "ttcf".equals(tag)) {
            return null;
        }
        if ("wOFF".equals(tag) || "wOF2".equals(tag)) {
            return "WOFF/WOFF2 web fonts are not supported by Android; please convert to .ttf or .otf.";
        }
        return "Unrecognized font file (expected .ttf, .otf, or .ttc).";
    }

    private static String inferExtFromHeader(byte[] head, int len) {
        if (head != null && len >= 4) {
            String tag = new String(new byte[] {head[0], head[1], head[2], head[3]});
            if ("OTTO".equals(tag)) return ".otf";
            if ("ttcf".equals(tag)) return ".ttc";
        }
        return ".ttf";
    }

    private static boolean isSupportedFontExtension(String name) {
        if (name == null) return false;
        String low = name.toLowerCase(Locale.US);
        return low.endsWith(".ttf") || low.endsWith(".otf") || low.endsWith(".ttc");
    }

    private static String extractSupportedExt(String name) {
        if (name == null) return "";
        String low = name.toLowerCase(Locale.US);
        if (low.endsWith(".ttf")) return ".ttf";
        if (low.endsWith(".otf")) return ".otf";
        if (low.endsWith(".ttc")) return ".ttc";
        return "";
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String sanitizeBasename(String raw) {
        if (raw == null) return "";
        String base = new File(raw.trim()).getName();
        String cleaned = base.replaceAll("[^a-zA-Z0-9._-]", "_");
        while (cleaned.startsWith(".")) cleaned = cleaned.substring(1);
        return cleaned;
    }

    public static String friendlyNameFromFile(String fileName) {
        if (fileName == null || fileName.isEmpty()) return "Custom Font";
        String stem = stripExtension(sanitizeBasename(fileName));
        if (stem.isEmpty()) return fileName;
        return stem.replace('_', ' ');
    }

    private static String queryDisplayName(ContentResolver cr, Uri uri) {
        try (Cursor c = cr.query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String n = c.getString(idx);
                    if (n != null && !n.trim().isEmpty()) return n.trim();
                }
            }
        } catch (Throwable ignored) {}
        String seg = uri.getLastPathSegment();
        return seg != null ? seg : "custom_font.ttf";
    }

    private static byte[] sha256File(File f) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            try (FileInputStream fis = new FileInputStream(f)) {
                int n;
                while ((n = fis.read(buf)) > 0) md.update(buf, 0, n);
            }
            return md.digest();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void copyFile(File src, File dst) throws IOException {
        byte[] buf = new byte[8192];
        try (FileInputStream fis = new FileInputStream(src);
             FileOutputStream fos = new FileOutputStream(dst)) {
            int n;
            while ((n = fis.read(buf)) > 0) fos.write(buf, 0, n);
        }
    }
}
