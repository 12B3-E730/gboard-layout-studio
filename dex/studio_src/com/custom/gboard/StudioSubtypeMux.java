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
import java.util.concurrent.atomic.AtomicBoolean;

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
    private static final AtomicBoolean sSyncing = new AtomicBoolean(false);
    private static volatile String sLastUnresolvedKey = "";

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

    private static boolean isZhuyinSpec(LayoutSpec spec) {
        if (spec == null) return false;
        String v = spec.variant != null ? spec.variant.toLowerCase(java.util.Locale.ROOT) : "";
        String sv = spec.sourceVariant != null ? spec.sourceVariant.toLowerCase(java.util.Locale.ROOT) : "";
        return v.contains("zhuyin") || sv.contains("zhuyin");
    }

    private static List<String> buildLangCandidates(String rawLang, LayoutSpec spec) {
        List<String> cands = new ArrayList<>();
        if (rawLang == null || rawLang.trim().isEmpty()) return cands;
        String clean = rawLang.trim().replace('_', '-');
        String norm = normalizeLangTag(clean);
        String lo = norm.toLowerCase(java.util.Locale.ROOT);
        boolean zhuyin = isZhuyinSpec(spec);
        boolean isHant = "zh-hant".equals(lo) || lo.startsWith("zh-hant-");
        if (zhuyin && ("zh-tw".equals(lo) || "zh-hk".equals(lo) || "zh-mo".equals(lo) || isHant || "zh-xd".equals(lo))) {
            addUnique(cands, "zh-XD");
        }
        addUnique(cands, clean);
        addUnique(cands, norm);
        if ("ja".equals(lo)) addUnique(cands, "ja-JP");
        else if (!zhuyin && ("zh-mo".equals(lo) || "zh-hant-hk".equals(lo) || "zh-hant-mo".equals(lo))) {
            addUnique(cands, "zh-HK");
            addUnique(cands, "zh-TW");
        } else if (!zhuyin && isHant) {
            addUnique(cands, "zh-TW");
            addUnique(cands, "zh-HK");
        } else if ("zh".equals(lo) || "zh-hans".equals(lo)) addUnique(cands, "zh-CN");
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
            for (String cand : buildLangCandidates(raw, spec)) {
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
        for (String cand : buildLangCandidates(raw, spec)) {
            String clo = cand.toLowerCase(java.util.Locale.ROOT);
            if ("chr-xg".equals(specNorm) && "chr".equals(clo)) continue;
            if (clo.equals(mapNorm)) {
                return true;
            }
        }
        if (isEnHostMap) {
            // Custom or unmatched languages (e.g. conlangs) attach to the English Studio host map when no ImeList match applies
            if (mgr != null && GboardBridge.isEntryManagerReady(mgr)) {
                return true;
            }
            if (specNorm.startsWith("en-") || "en".equals(specNorm) || "glak".equals(specNorm) || specNorm.startsWith("art-")) {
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
        // Korean 10key/single_vowel/two_bulsik have distinct decoder/IME XMLs, so pickBaseImeForSpec prefers
        // origMap.get(hint) first and logs a warning before falling back to a sibling "ko" IME.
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
        boolean missingKoreanHint = false;
        if (hint != null && !hint.isEmpty()) {
            Object v = origMap.get(hint);
            if (v instanceof ImeDef && !GboardBridge.isHandwritingIme((ImeDef) v)) {
                return (ImeDef) v;
            }
            if (isSplitExclusiveVariant(hint) && hasNonHandwritingEntry(origMap)) {
                // This origMap belongs to a sibling split IME (e.g. godan map vs 12keys layout); skip cross-wiring
                return null;
            }
            if (hint.startsWith("korean_")) {
                missingKoreanHint = true;
            }
        }
        if (spec.variant != null && !spec.variant.isEmpty()) {
            Object v = origMap.get(spec.variant);
            if (v instanceof ImeDef && !GboardBridge.isHandwritingIme((ImeDef) v)) {
                if (missingKoreanHint) {
                    recordNote("pickBaseImeForSpec: Korean variant '" + hint + "' missing from origMap "
                        + origMap.keySet() + " for id=" + spec.studioId + "; falling back to '" + spec.variant + "'");
                }
                return (ImeDef) v;
            }
        }
        if (isEnHostMap) {
            Object host = origMap.get(HOST_VARIANT);
            if (host instanceof ImeDef && !GboardBridge.isHandwritingIme((ImeDef) host)) {
                if (missingKoreanHint) {
                    recordNote("pickBaseImeForSpec: Korean variant '" + hint + "' missing from origMap "
                        + origMap.keySet() + " for id=" + spec.studioId + "; falling back to '" + HOST_VARIANT + "'");
                }
                return (ImeDef) host;
            }
        }
        for (String pref : new String[] { "qwerty", "japanese_qwerty", "korean_two_bulsik", "godan", "japanese_12keys_toggleflick", "zhuyin" }) {
            Object cand = origMap.get(pref);
            if (cand instanceof ImeDef && !GboardBridge.isHandwritingIme((ImeDef) cand)) {
                if (missingKoreanHint) {
                    recordNote("pickBaseImeForSpec: Korean variant '" + hint + "' missing from origMap "
                        + origMap.keySet() + " for id=" + spec.studioId + "; falling back to sibling IME '" + pref + "'");
                }
                return (ImeDef) cand;
            }
        }
        for (Map.Entry<?, ?> en : origMap.entrySet()) {
            Object val = en.getValue();
            if (val instanceof ImeDef && !GboardBridge.isHandwritingIme((ImeDef) val)) {
                if (missingKoreanHint) {
                    recordNote("pickBaseImeForSpec: Korean variant '" + hint + "' missing from origMap "
                        + origMap.keySet() + " for id=" + spec.studioId + "; falling back to sibling IME '" + en.getKey() + "'");
                }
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
            Object mgr = resolveEntryManager(ctx);
            StudioThemeTokens tokens = ctx != null ? StudioThemeTokens.get(ctx) : null;
            int basePrimeXmlId = (tokens != null && tokens.basePrimeXmlId != 0)
                ? tokens.basePrimeXmlId
                : sCachedBasePrimeXmlId;
            if (basePrimeXmlId == 0 && ctx != null) {
                String fallbackPrimeRef = (tokens != null && tokens.basePrimeXmlRef != null && !tokens.basePrimeXmlRef.isEmpty())
                    ? tokens.basePrimeXmlRef
                    : "@xml/APKTOOL_DUMMYVAL_0x7f170493";
                basePrimeXmlId = StudioThemeTokens.resolveRes(ctx, "xml", fallbackPrimeRef);
                if (basePrimeXmlId == 0 && !"@xml/APKTOOL_DUMMYVAL_0x7f170493".equals(fallbackPrimeRef)) {
                    basePrimeXmlId = StudioThemeTokens.resolveRes(ctx, "xml", "@xml/APKTOOL_DUMMYVAL_0x7f170493");
                }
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
            Map<String, String> usedVarToStudioId = new LinkedHashMap<>();
            for (LayoutSpec spec : all) {
                if (spec == null || spec.studioId == null || spec.studioId.isEmpty()) continue;
                String varKey = variantForStudioId(spec.studioId);
                String rawSuffix = varKey.substring(PREFIX.length());
                if (expanded.containsKey(varKey)) {
                    String prevId = usedVarToStudioId.get(varKey);
                    if (prevId != null && !prevId.equals(spec.studioId)) {
                        recordNote("augmentImeDefMap: variant key collision '" + varKey
                            + "' between studioId='" + prevId + "' and '" + spec.studioId + "'");
                        boolean newIsExact = spec.studioId.equals(rawSuffix);
                        boolean prevIsExact = prevId.equals(rawSuffix);
                        if (!newIsExact || prevIsExact) continue;
                    } else {
                        continue;
                    }
                }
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
                ImeDef cloned = GboardBridge.cloneImeDefVariantWithPrimeAndFlags(
                    baseIme, varKey, effectiveBasePrimeId, targetOverlayId, false,
                    spec.suppressAutocorrect, spec.suppressSuggestions
                );
                if (cloned != null) {
                    expanded.put(varKey, cloned);
                    usedVarToStudioId.put(varKey, spec.studioId);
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
            if (spec == null || !targetSuffix.equals(spec.studioId)) {
                LayoutSpec fallbackMatch = spec;
                for (LayoutSpec candidate : StudioStore.listLayouts(ctx)) {
                    if (candidate == null || candidate.studioId == null) continue;
                    if (targetSuffix.equals(candidate.studioId)) {
                        fallbackMatch = candidate;
                        break;
                    }
                    if (targetSuffix.equals(StudioKeyboardController.sanitizeSubtypeKey(candidate.studioId))) {
                        if (fallbackMatch == null) {
                            fallbackMatch = candidate;
                        } else if (!candidate.studioId.equals(fallbackMatch.studioId)) {
                            recordNote("resolveVariantLabel: sanitized key collision '" + targetSuffix
                                + "' between '" + fallbackMatch.studioId + "' and '" + candidate.studioId + "'");
                        }
                    }
                }
                spec = fallbackMatch;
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
        sLastUnresolvedKey = "";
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
        if (!sSyncing.compareAndSet(false, true)) return;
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

            if (onlyIfInitialBoot && hasDynamicStudio && !pendingSync && !hasHost && currentDynamicPairs.equals(targetPairs)) {
                StudioStore.markMuxSynced(ctx);
                sLastUnresolvedKey = "";
                return;
            }

            if (!hasHost && currentDynamicPairs.equals(targetPairs)) {
                StudioStore.markMuxSynced(ctx);
                sLastUnresolvedKey = "";
                return;
            }

            String unresolvedKey = targetPairs.toString() + "|" + currentDynamicPairs.toString();
            if (onlyIfInitialBoot && !sLastUnresolvedKey.isEmpty() && sLastUnresolvedKey.equals(unresolvedKey)) {
                return;
            }

            sEntryManager = mgr;
            GboardBridge.clearImeDefCache(mgr);
            GboardBridge.commitStudioEntries(mgr, preserved, targetLangs, targetVariants);

            List<?> after = GboardBridge.getEnabledImeEntries();
            if (after == null) {
                recordNote("syncEnabledSubtypes: post-commit entry list unavailable");
                sLastUnresolvedKey = unresolvedKey;
                return;
            }
            List<String> afterDynamicPairs = new ArrayList<>();
            Set<String> afterDynamicVariants = new LinkedHashSet<>();
            boolean afterHasHost = false;
            for (Object entry : after) {
                if (entry == null) continue;
                String v = GboardBridge.getEntryVariant(entry);
                String lang = GboardBridge.getEntryLangTag(entry);
                if (v != null && v.startsWith(PREFIX)) {
                    afterDynamicVariants.add(v);
                    afterDynamicPairs.add((lang != null ? lang : "") + "|" + v);
                } else if (HOST_VARIANT.equals(v)) {
                    afterHasHost = true;
                }
            }
            boolean exactMatch = afterDynamicPairs.equals(targetPairs);
            boolean variantsMatch = afterDynamicVariants.containsAll(targetVariants);
            if (!afterHasHost && (exactMatch || variantsMatch)) {
                StudioStore.markMuxSynced(ctx);
                sLastUnresolvedKey = "";
                if (!exactMatch) {
                    recordNote("syncEnabledSubtypes: committed with fallback host tags; expected=" + targetPairs + " actual=" + afterDynamicPairs);
                }
            } else {
                List<String> missing = new ArrayList<>();
                for (String vk : targetVariants) {
                    if (!afterDynamicVariants.contains(vk)) missing.add(vk);
                }
                sLastUnresolvedKey = targetPairs.toString() + "|" + afterDynamicPairs.toString();
                recordNote("syncEnabledSubtypes: incomplete commit (hasHost=" + afterHasHost + ", missing=" + missing + ")");
            }
        } catch (Throwable t) {
            recordError("syncEnabledSubtypes", t);
        } finally {
            sSyncing.set(false);
        }
    }
}
