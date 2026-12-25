# 03 — Subtype Multiplexing & Storage

## 1. Unlimited Custom Keyboards (`StudioSubtypeMux.java`)

[StudioSubtypeMux.java](../../dex/studio_src/com/custom/gboard/StudioSubtypeMux.java) exposes every saved Studio layout as its own selectable Gboard variant (`glstudio_<sanitized_studioId>`) without needing compile-time XML or `@string` entries for each layout.

### Host Variant & Language Routing
- **Host variant**: `gl_studio_prime` (injected into the 9 English `<ime>` XMLs).
- **Dynamic variant prefix**: `glstudio_`.
- **`normalizeLangTag(tag)`**: Normalizes underscores to hyphens and canonicalizes BCP-47 casing (lowercase language, title-case script, uppercase 2-letter region).
- **`buildLangCandidates(rawLang)`**: Expands aliases so Gboard's internal tags match user-friendly tags:
  - `ja` -> `ja-JP`
  - `zh-TW` / `zh-HK` / `zh-Hant` -> `zh-XD`
  - `zh` / `zh-Hans` -> `zh-CN`
  - `ko-KR` -> `ko`
  - Plus bare language subtag fallback (e.g. `en-US` -> `en`).
- **`specMatchesMapLanguage(spec, mapLang, isEnHostMap, mgr)`**:
  - Prevents cross-contamination between distinct scripts/variants:
    - `chr-XG` vs `chr` are strictly separated.
    - `zh-XD` (Traditional/Zhuyin) only attaches to `zh-xd`.
  - When `InputMethodEntryManager` is ready, resolves via `GboardBridge.lookupImeListCanonicalTag(mgr, cand)`.
  - When that returns empty or the manager is not yet initialized, falls through to the same candidate-matching logic (`P07` fix); unmatched English or conlang tags (`en`, `en-*`, `glak`, `art-*`) attach to the English Studio host map.

### Split-Exclusive Variant Selection (`pickBaseImeForSpec`)
Gboard splits certain CJK languages (notably Japanese and Korean) across multiple separate IME maps. To avoid wiring a 12-key layout into a Godan map or vice versa:
- `inferVariantHint(spec)` checks `spec.sourceVariant`, `NumberMode` (`9key`), and variant naming patterns (`japanese_12keys_toggleflick`, `godan`, `japanese_qwerty`, `50keys`, `korean_10key`, `korean_single_vowel`, `korean_two_bulsik`, `9key`, `wubi`).
- `isSplitExclusiveVariant(hint)`: If the map contains non-handwriting entries but lacks the hinted variant, returns `null` rather than cross-wiring into the wrong sibling IME.

### `augmentImeDefMap(ctx, origMap)`
1. Caches `basePrimeXmlId` from `gl_studio_prime` (`sCachedBasePrimeXmlId`), `StudioThemeTokens.basePrimeXmlId`, or fallback `@xml/APKTOOL_DUMMYVAL_0x7f170493` (`P07` fix).
2. Loads all layouts from `StudioStore.listLayouts(ctx)`.
3. For each matching layout whose `glstudio_<id>` key isn't already present:
   - Picks `baseIme` via `pickBaseImeForSpec`.
   - Detects Japanese (`baseCls` contains `"mozc"` or `"Japanese"`, or `spec.keyboardClass` contains `"Japanese"`).
   - Selects overlay XML: `keyboard_studio_ja_base` (`0x7f17124e`) for Japanese, `keyboard_studio_base` (`0x7f17124d`) otherwise.
   - Calls `GboardBridge.cloneImeDefVariantWithPrime(baseIme, varKey, basePrimeXmlId, targetOverlayId, false)`.
4. Returns `GboardBridge.toImmutableMap(expanded)` (`Lasru`).

### Variant Label Resolution (`resolveVariantLabelForEntry` / `resolveVariantLabel`)
Intercepts `Laefh.au` for any `glstudio_*` variant, looks up the corresponding `LayoutSpec` by ID or sanitized suffix, and returns `displayName` (falling back to `name`, then `variant`).

### Subtype Sync (`syncEnabledSubtypesInternal`)
- Preserves all non-`glstudio_*` user subtypes.
- Guarded by `ThreadLocal<Boolean> sSyncing`.
- Tracks `pendingSubtypeSync`, `studioUserActive`, and `muxSchemaVersion < StudioStore.MUX_SCHEMA_VERSION` (`4`).
- Calls `GboardBridge.clearImeDefCache(mgr)` and `GboardBridge.commitStudioEntries(mgr, preserved, targetLangs, targetVariants)`, then marks `StudioStore.markMuxSynced(ctx)`.
- Uses `recordError(String where, Throwable t)` / `getLastError()` in `augmentImeDefMap`, `resolveVariantLabel`, and `syncEnabledSubtypesInternal` (`P01` fix; re-throws `VirtualMachineError`).

## 2. Persistent Storage (`StudioStore.java`)

[StudioStore.java](../../dex/studio_src/com/custom/gboard/StudioStore.java) stores all Studio state under `<filesDir>/gl_studio/`:
- `layouts/<studioId>.json` — full `LayoutSpec` JSON.
- `fonts/<filename>.{ttf,otf,ttc}` — imported per-keyboard font files.
- `index.json` — `active_layout_id`, `enabled_ids`, `pinned_ids`, `recent_ids`, `auto_rules`, `quick_bar_mode` (`"always"` | `"pinned"` | `"hidden"`), `revision`, `pending_subtype_sync`, `studio_user_active`, `mux_schema_version` (`MUX_SCHEMA_VERSION = 4`).
- Uses `atomicWrite` for safe persistence and `sMemRevision` (`AtomicInteger`) so `StudioKeyboardController.beforeActivate` detects changes immediately.
- `ensureInitialized(ctx)` seeds presets from `assets/gl_studio/presets/*.json` only when `layouts/` is empty (falling back to `buildStarterQwerty()` if assets are unavailable), sets `activeLayoutId`, pins/enables the seeded IDs, and publishes dynamic shortcuts (`res/xml/gl_studio_shortcuts.xml`).
