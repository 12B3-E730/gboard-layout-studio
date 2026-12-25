package com.custom.gboard;

import android.content.Context;
import android.util.Log;
import com.custom.gboard.StudioLayoutModel.LayoutSpec;
import com.custom.gboard.StudioStore.StudioIndex;
import com.google.android.libraries.inputmethod.metadata.ImeDef;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Dynamic Gboard IME subtype multiplexer for unlimited simultaneous activated Studio layouts.
 *
 * - Exposes every Studio layout as its own selectable variant ("glstudio_<id>") alongside
 *   "gl_studio_prime" when Gboard's ImeDefCache loads an English/Studio IME list.
 * - Resolves human-readable layout names in Gboard Language Settings & Globe/Spacebar switcher
 *   without requiring compile-time @string resource IDs.
 * - Synchronizes enabled Studio layouts from StudioStore into Gboard's InputMethodEntryManager
 *   so users can enable & switch multiple custom layouts simultaneously everywhere.
 */
public final class StudioSubtypeMux {
    public static final String HOST_VARIANT = "gl_studio_prime";
    public static final String PREFIX = "glstudio_";

    private static volatile Object sEntryManager;
    private static volatile int sCachedBasePrimeXmlId;
    private static final int MAX_ERROR_HISTORY = 16;
    private static volatile String sFirstError = "";
    private static volatile String sLastError = "";
    private static final java.util.ArrayDeque<String> sErrorHistory = new java.util.ArrayDeque<>();
    private static final ThreadLocal<Boolean> sSyncing = new ThreadLocal<Boolean>() {
        @Override protected Boolean initialValue() { return Boolean.FALSE; }
    };

    public static String getLastError() {
        return sLastError;
    }

    public static String getRecentErrors() {
        synchronized (sErrorHistory) {
            if (sErrorHistory.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            if (!sFirstError.isEmpty()) {
                sb.append("[first] ").append(sFirstError).append('\n');
            }
            for (String e : sErrorHistory) {
                sb.append(e).append('\n');
            }
            return sb.toString().trim();
        }
    }

    private static void recordNote(String msg) {
        try {
            Log.w("GboardStudio", msg);
        } catch (Throwable ignored) {}
    }

    private static void recordError(String where, Throwable t) {
        if (t instanceof VirtualMachineError) {
            throw (VirtualMachineError) t;
        }
        String msg = where + ": " + t.getClass().getSimpleName()
            + (t.getMessage() != null ? (": " + t.getMessage()) : "");
        sLastError = msg;
        synchronized (sErrorHistory) {
            if (sFirstError.isEmpty()) {
                sFirstError = msg;
            }
            if (sErrorHistory.size() >= MAX_ERROR_HISTORY) {
                sErrorHistory.removeFirst();
            }
            sErrorHistory.addLast(msg);
        }
        try {
            Log.e("GboardStudio", msg, t);
        } catch (Throwable ignored) {}
    }

    private StudioSubtypeMux() {}

    public static String variantForStudioId(String studioId) {
        return PREFIX + StudioKeyboardController.sanitizeSubtypeKey(studioId);
    }

    public static String studioIdFromVariant(String variant) {
        if (variant != null && variant.startsWith(PREFIX)) {
            return variant.substring(PREFIX.length());
        }
        return null;
    }

    private static String normalizeLangTag(String tag) {
        if (tag == null) return "";
        String[] parts = tag.trim().replace('_', '-').split("-");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append('-');
            if (sb.length() == 0) {
                sb.append(p.toLowerCase(java.util.Locale.ROOT));
            } else if (p.length() == 2 && Character.isLetter(p.charAt(0)) && Character.isLetter(p.charAt(1))) {
                sb.append(p.toUpperCase(java.util.Locale.ROOT));
            } else if (p.length() == 4 && Character.isLetter(p.charAt(0))) {
                sb.append(Character.toUpperCase(p.charAt(0)))
                  .append(p.substring(1).toLowerCase(java.util.Locale.ROOT));
            } else {
                sb.append(p);
            }
        }
        return sb.toString();
    }

    private static List<String> buildLangCandidates(String rawLang) {
        List<String> cands = new ArrayList<>();
        if (rawLang == null || rawLang.trim().isEmpty()) return cands;
        String clean = rawLang.trim().replace('_', '-');
        String norm = normalizeLangTag(clean);
        addUnique(cands, clean);
        addUnique(cands, norm);
        String lo = norm.toLowerCase(java.util.Locale.ROOT);
        if ("ja".equals(lo)) addUnique(cands, "ja-JP");
        else if ("zh-tw".equals(lo) || "zh-hk".equals(lo) || "zh-hant".equals(lo)) addUnique(cands, "zh-XD");
        else if ("zh".equals(lo) || "zh-hans".equals(lo)) addUnique(cands, "zh-CN");
        else if ("ko-kr".equals(lo)) addUnique(cands, "ko");
        else if ("ko".equals(lo)) addUnique(cands, "ko-KR");
        int dash = norm.indexOf('-');
        if (dash > 0) {
            addUnique(cands, norm.substring(0, dash));
        }
        return cands;
    }

    private static void addUnique(List<String> list, String v) {
        if (v != null && !v.isEmpty() && !list.contains(v)) {
            list.add(v);
        }
    }

    private static String resolveHostLanguageForSpec(Object mgr, LayoutSpec spec, String defaultHostLang) {
        String raw = spec != null ? spec.language : null;
        if (mgr != null && raw != null && !raw.trim().isEmpty()) {
            for (String cand : buildLangCandidates(raw)) {
                String canonical = GboardBridge.lookupImeListCanonicalTag(mgr, cand);
                if (canonical != null && !canonical.isEmpty()) {
                    return canonical;
                }
            }
        }
        return defaultHostLang;
    }

    private static String inferMapLanguageTag(Map<?, ?> origMap) {
        for (Object val : origMap.values()) {
            if (val instanceof ImeDef) {
                ImeDef ime = (ImeDef) val;
                if (!GboardBridge.isHandwritingIme(ime)) {
                    String tag = GboardBridge.getImeDefLanguageTag(ime);
                    if (tag != null && !tag.isEmpty()) return tag;
                }
            }
        }
        return "";
    }

    private static boolean specMatchesMapLanguage(LayoutSpec spec, String mapLang, boolean isEnHostMap, Object mgr) {
        if (mapLang == null || mapLang.isEmpty()) return isEnHostMap;
        String mapNorm = normalizeLangTag(mapLang).toLowerCase(java.util.Locale.ROOT);
        String specNorm = normalizeLangTag(spec.language != null ? spec.language : "").toLowerCase(java.util.Locale.ROOT);
        if ("chr-xg".equals(specNorm) && "chr".equals(mapNorm)) return false;
        if ("chr".equals(specNorm) && "chr-xg".equals(mapNorm)) return false;
        if ("zh-xd".equals(specNorm) && !"zh-xd".equals(mapNorm)) return false;
        if (mgr != null && GboardBridge.isEntryManagerReady(mgr)) {
            String resolved = resolveHostLanguageForSpec(mgr, spec, null);
            if (resolved != null && !resolved.isEmpty()) {
                return normalizeLangTag(resolved).toLowerCase(java.util.Locale.ROOT).equals(mapNorm);
            }
        }
        String raw = spec.language != null ? spec.language : "";
        if (raw.trim().isEmpty()) return isEnHostMap;
        for (String cand : buildLangCandidates(raw)) {
            String clo = cand.toLowerCase(java.util.Locale.ROOT);
            if ("chr-xg".equals(specNorm) && "chr".equals(clo)) continue;
            if (clo.equals(mapNorm)) {
                return true;
            }
        }
        if (isEnHostMap) {
            // Custom or unmatched languages (e.g. conlangs) attach to the English Studio host map when no ImeList match applies
            String lo = specNorm;
            if (lo.startsWith("en-") || "en".equals(lo) || "glak".equals(lo) || lo.startsWith("art-")) {
                return true;
            }
        }
        return false;
    }

    private static String inferVariantHint(LayoutSpec spec) {
        if (spec.sourceVariant != null && !spec.sourceVariant.isEmpty()) {
            return spec.sourceVariant;
        }
        String v = spec.variant != null ? spec.variant.toLowerCase(java.util.Locale.ROOT) : "";
        if (v.startsWith("japanese_12keys") || v.contains("12keys")) return "japanese_12keys_toggleflick";
        if (v.startsWith("godan") || v.contains("_godan")) return "godan";
        if (v.startsWith("japanese_qwerty") || v.contains("ja_qwerty")) return "japanese_qwerty";
        if (v.startsWith("50keys") || v.contains("50keys")) return "50keys";
        if (v.startsWith("korean_10key") || v.contains("10key")) return "korean_10key";
        if (v.startsWith("korean_single_vowel") || v.contains("single_vowel")) return "korean_single_vowel";
        if (v.startsWith("korean_two_bulsik") || v.contains("bulsik")) return "korean_two_bulsik";
        if (v.equals("9key") || v.startsWith("9key_")) return "9key";
        if (v.equals("wubi") || v.startsWith("wubi_")) return "wubi";
        if (v.equals("zhuyin") || v.startsWith("zhuyin_")) return "zhuyin";
        if (spec.keyboardClass != null && spec.keyboardClass.contains("NumberMode")) {
            return "9key";
        }
        return null;
    }

    private static boolean isSplitExclusiveVariant(String variantHint) {
        if (variantHint == null || variantHint.isEmpty()) return false;
        // Only variants backed by distinct IME classes/hosts (e.g. Japanese Mozc vs Latin) are split-exclusive.
        // Korean 10key/single_vowel/two_bulsik all share LatinIme/ProcessorBasedIme under "ko", so allow sibling fallback.
        return "godan".equals(variantHint)
            || "japanese_12keys_toggleflick".equals(variantHint)
            || "japanese_qwerty".equals(variantHint)
            || "50keys".equals(variantHint)
            || "9key".equals(variantHint)
            || "wubi".equals(variantHint)
            || "zhuyin".equals(variantHint);
    }

    private static boolean hasNonHandwritingEntry(Map<?, ?> origMap) {
        for (Object val : origMap.values()) {
            if (val instanceof ImeDef && !GboardBridge.isHandwritingIme((ImeDef) val)) {
                return true;
            }
        }
        return false;
    }

    private static ImeDef pickBaseImeForSpec(Map<?, ?> origMap, LayoutSpec spec, boolean isEnHostMap) {
        String hint = inferVariantHint(spec);
        if (hint != null && !hint.isEmpty()) {
            Object v = origMap.get(hint);
            if (v instanceof ImeDef && !GboardBridge.isHandwritingIme((ImeDef) v)) {
                return (ImeDef) v;
            }
            if (isSplitExclusiveVariant(hint) && hasNonHandwritingEntry(origMap)) {
                // This origMap belongs to a sibling split IME (e.g. godan map vs 12keys layout); skip cross-wiring
                return null;
            }
        }
        if (spec.variant != null && !spec.variant.isEmpty()) {
            Object v = origMap.get(spec.variant);
            if (v instanceof ImeDef && !GboardBridge.isHandwritingIme((ImeDef) v)) {
                return (ImeDef) v;
            }
        }
        if (isEnHostMap) {
            Object host = origMap.get(HOST_VARIANT);
            if (host instanceof ImeDef && !GboardBridge.isHandwritingIme((ImeDef) host)) {
                return (ImeDef) host;
            }
        }
        for (String pref : new String[] { "qwerty", "japanese_qwerty", "korean_two_bulsik", "godan", "japanese_12keys_toggleflick", "zhuyin" }) {
            Object cand = origMap.get(pref);
            if (cand instanceof ImeDef && !GboardBridge.isHandwritingIme((ImeDef) cand)) {
                return (ImeDef) cand;
            }
        }
        for (Object val : origMap.values()) {
            if (val instanceof ImeDef && !GboardBridge.isHandwritingIme((ImeDef) val)) {
                return (ImeDef) val;
            }
        }
        return null;
    }

    public static Object augmentImeDefMap(Context ctx, Map<?, ?> origMap) {
        if (origMap == null || origMap.isEmpty()) return origMap;
        try {
            Object rawHost = origMap.get(HOST_VARIANT);
            boolean isEnHostMap = rawHost instanceof ImeDef;
            if (isEnHostMap) {
                int cached = GboardBridge.getPrimeFirstXmlId((ImeDef) rawHost);
                if (cached != 0) sCachedBasePrimeXmlId = cached;
            }

            List<LayoutSpec> all = StudioStore.listLayouts(ctx);
            if (all.isEmpty()) {
                return origMap;
            }

            String mapLang = inferMapLanguageTag(origMap);
            Object mgr = sEntryManager;
            StudioThemeTokens tokens = ctx != null ? StudioThemeTokens.get(ctx) : null;
            int basePrimeXmlId = (tokens != null && tokens.basePrimeXmlId != 0)
                ? tokens.basePrimeXmlId
                : sCachedBasePrimeXmlId;
            if (basePrimeXmlId == 0 && ctx != null) {
                basePrimeXmlId = StudioThemeTokens.resolveRes(ctx, "xml", "@xml/APKTOOL_DUMMYVAL_0x7f170493");
            }
            int studioBaseXmlId = ctx != null
                ? StudioThemeTokens.resolveRes(ctx, "xml", "@xml/keyboard_studio_base")
                : 0;
            int studioJaBaseXmlId = tokens != null && tokens.jaBaseXmlId != 0
                ? tokens.jaBaseXmlId
                : (ctx != null ? StudioThemeTokens.resolveRes(ctx, "xml", "@xml/keyboard_studio_ja_base") : 0);

            LinkedHashMap<Object, Object> expanded = new LinkedHashMap<>();
            for (Map.Entry<?, ?> en : origMap.entrySet()) {
                expanded.put(en.getKey(), en.getValue());
            }

            boolean modified = false;
            for (LayoutSpec spec : all) {
                if (spec == null || spec.studioId == null || spec.studioId.isEmpty()) continue;
                String varKey = variantForStudioId(spec.studioId);
                if (expanded.containsKey(varKey)) continue;
                if (!specMatchesMapLanguage(spec, mapLang, isEnHostMap, mgr)) continue;

                ImeDef baseIme = pickBaseImeForSpec(origMap, spec, isEnHostMap);
                if (baseIme == null) {
                    recordNote("augmentImeDefMap: no baseIme for id=" + spec.studioId
                        + " lang=" + spec.language + " mapLang=" + mapLang
                        + " hint=" + inferVariantHint(spec) + " keys=" + origMap.keySet());
                    continue;
                }

                String baseCls = GboardBridge.getImeDefClassName(baseIme);
                String baseClsLo = baseCls != null ? baseCls.toLowerCase(java.util.Locale.ROOT) : "";
                String specClsLo = spec.keyboardClass != null ? spec.keyboardClass.toLowerCase(java.util.Locale.ROOT) : "";
                boolean isJapanese = baseClsLo.contains("mozc") || baseClsLo.contains("japanese")
                    || specClsLo.contains("japanese");
                int targetOverlayId = (isJapanese && studioJaBaseXmlId != 0) ? studioJaBaseXmlId : studioBaseXmlId;
                int imeBasePrimeId = GboardBridge.getPrimeFirstXmlId(baseIme);
                int effectiveBasePrimeId = imeBasePrimeId != 0 ? imeBasePrimeId : basePrimeXmlId;
                ImeDef cloned = GboardBridge.cloneImeDefVariantWithPrime(
                    baseIme, varKey, effectiveBasePrimeId, targetOverlayId, false
                );
                if (cloned != null) {
                    expanded.put(varKey, cloned);
                    modified = true;
                }
            }

            if (!modified) {
                return origMap;
            }
            Object imm = GboardBridge.toImmutableMap(expanded);
            return imm != null ? imm : origMap;
        } catch (Throwable t) {
            recordError("augmentImeDefMap", t);
            return origMap;
        }
    }

    public static CharSequence resolveVariantLabelForEntry(Context ctx, Object entry) {
        if (entry == null) return null;
        try {
            String variant = GboardBridge.getEntryVariant(entry);
            return resolveVariantLabel(ctx, variant);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static CharSequence resolveVariantLabel(Context ctx, String variant) {
        if (ctx == null || variant == null || !variant.startsWith(PREFIX)) {
            return null;
        }
        try {
            String targetSuffix = variant.substring(PREFIX.length());
            LayoutSpec spec = StudioStore.loadLayout(ctx, targetSuffix);
            if (spec == null) {
                for (LayoutSpec candidate : StudioStore.listLayouts(ctx)) {
                    if (targetSuffix.equals(StudioKeyboardController.sanitizeSubtypeKey(candidate.studioId))) {
                        spec = candidate;
                        break;
                    }
                }
            }
            if (spec != null) {
                if (spec.displayName != null && !spec.displayName.isEmpty()) return spec.displayName;
                if (spec.name != null && !spec.name.isEmpty()) return spec.name;
                return spec.variant;
            }
        } catch (Throwable t) {
            recordError("resolveVariantLabel", t);
        }
        return null;
    }

    private static Object resolveEntryManager(Context ctx) {
        Object mgr = sEntryManager;
        if (mgr != null) return mgr;
        if (ctx == null) return null;
        try {
            mgr = GboardBridge.getExistingEntryManager(ctx);
            if (mgr != null && GboardBridge.isEntryManagerReady(mgr)) {
                sEntryManager = mgr;
            }
            return mgr;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void syncOnStudioUiOpen(Context ctx) {
        if (ctx == null) return;
        StudioStore.markStudioUserActive(ctx, true);
        Object mgr = resolveEntryManager(ctx);
        if (mgr != null && GboardBridge.isEntryManagerReady(mgr)) {
            syncEnabledSubtypesInternal(ctx, mgr, true);
        }
    }

    public static void onEntryManagerReady(Context ctx, Object entryManager) {
        if (entryManager != null) {
            sEntryManager = entryManager;
        }
        if (ctx == null || entryManager == null) return;
        syncEnabledSubtypesInternal(ctx, entryManager, true);
    }

    public static void onStudioKeyboardActivated(Context ctx) {
        if (ctx == null) return;
        StudioStore.markStudioUserActive(ctx, false);
        Object mgr = resolveEntryManager(ctx);
        if (mgr != null && GboardBridge.isEntryManagerReady(mgr)) {
            syncEnabledSubtypesInternal(ctx, mgr, true);
        }
    }

    public static void syncEnabledSubtypes(Context ctx) {
        if (ctx == null) return;
        StudioStore.setPendingSubtypeSync(ctx, true);
        Object mgr = resolveEntryManager(ctx);
        if (mgr != null) {
            GboardBridge.clearImeDefCache(mgr);
        }
        if (mgr == null || !GboardBridge.isEntryManagerReady(mgr)) {
            // EntryManager not yet initialized; pendingSubtypeSync=true will trigger sync on onEntryManagerReady.
            return;
        }
        syncEnabledSubtypesInternal(ctx, mgr, false);
    }

    private static void syncEnabledSubtypesInternal(Context ctx, Object mgr, boolean onlyIfInitialBoot) {
        if (mgr == null || !GboardBridge.isEntryManagerReady(mgr)) return;
        if (Boolean.TRUE.equals(sSyncing.get())) return;
        sSyncing.set(Boolean.TRUE);
        try {
            List<?> current = GboardBridge.getEnabledImeEntries();
            if (current == null) return;

            List<Object> preserved = new ArrayList<>();
            List<String> currentDynamicPairs = new ArrayList<>();
            boolean hasHost = false;
            boolean hasDynamicStudio = false;
            Set<String> hostLangs = new LinkedHashSet<>();
            Set<String> enLangs = new LinkedHashSet<>();

            for (Object entry : current) {
                if (entry == null) continue;
                String v = GboardBridge.getEntryVariant(entry);
                String lang = GboardBridge.getEntryLangTag(entry);
                if (v != null && v.startsWith(PREFIX)) {
                    hasDynamicStudio = true;
                    currentDynamicPairs.add((lang != null ? lang : "") + "|" + v);
                } else {
                    preserved.add(entry);
                    if (HOST_VARIANT.equals(v)) {
                        hasHost = true;
                        if (lang != null && !lang.isEmpty()) hostLangs.add(lang);
                    }
                    if (lang != null && (lang.equals("en") || lang.startsWith("en-"))) {
                        enLangs.add(lang);
                    }
                }
            }

            boolean pendingSync = StudioStore.isPendingSubtypeSync(ctx);
            boolean userActive = StudioStore.isStudioUserActive(ctx);
            boolean schemaUpgrade = StudioStore.getMuxSchemaVersion(ctx) < StudioStore.MUX_SCHEMA_VERSION;
            boolean allowInject = !onlyIfInitialBoot || hasHost || hasDynamicStudio || ((pendingSync || schemaUpgrade) && userActive);
            if (!allowInject) {
                return;
            }

            String fallbackHostLang = !hostLangs.isEmpty()
                ? hostLangs.iterator().next()
                : (!enLangs.isEmpty() ? enLangs.iterator().next() : "en-US");

            StudioIndex idx = StudioStore.loadIndex(ctx);
            List<LayoutSpec> enabledSpecs = StudioStore.resolveEnabledLayouts(ctx, idx);
            List<String> targetLangs = new ArrayList<>();
            List<String> targetVariants = new ArrayList<>();
            List<String> targetPairs = new ArrayList<>();
            Set<String> seenVars = new LinkedHashSet<>();
            for (LayoutSpec s : enabledSpecs) {
                if (s == null || s.studioId == null || s.studioId.isEmpty()) continue;
                String vk = variantForStudioId(s.studioId);
                if (seenVars.add(vk)) {
                    String resolvedLang = resolveHostLanguageForSpec(mgr, s, fallbackHostLang);
                    targetLangs.add(resolvedLang);
                    targetVariants.add(vk);
                    targetPairs.add(resolvedLang + "|" + vk);
                }
            }

            if (onlyIfInitialBoot && hasDynamicStudio && !pendingSync && !(schemaUpgrade && !currentDynamicPairs.equals(targetPairs))) {
                StudioStore.markMuxSynced(ctx);
                return;
            }

            if (!hasHost && currentDynamicPairs.equals(targetPairs)) {
                StudioStore.markMuxSynced(ctx);
                return;
            }

            sEntryManager = mgr;
            GboardBridge.clearImeDefCache(mgr);
            GboardBridge.commitStudioEntries(mgr, preserved, targetLangs, targetVariants);
            StudioStore.markMuxSynced(ctx);
        } catch (Throwable t) {
            recordError("syncEnabledSubtypes", t);
        } finally {
            sSyncing.set(Boolean.FALSE);
        }
    }
}
