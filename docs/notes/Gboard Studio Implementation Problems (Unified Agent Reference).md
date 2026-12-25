# Gboard Studio — Implementation Problems (Unified Agent Reference)

> **Scope:** Problem identification only. No fixes or implementation proposals are included.
> **Constraint:** Designed for an offline agent without access to a live Android device. Each problem includes severity, exact file/method scope, and offline-inspectability status.

---

## Summary Index

| ID | Severity | Category | Primary Files | Offline Inspectable |
| --- | --- | --- | --- | --- |
| `N01` | Critical | `CustomStudioNumberModePrimeKeyboard` Unreachable for Muxed Layouts | `StudioSubtypeMux.java`, `StudioRuntimeCompiler.java`, `CustomStudioPrimeKeyboard.smali`, `CustomStudioNumberModePrimeKeyboard.smali` | Yes |
| `N02` | High | Cache Rewrite Leaks Strong Keys & Risks Premature GC Eviction | `StudioKeyboardController.java` | Yes |
| `N03` | High | Font Short-Circuit Leaks Custom Fonts onto Recycled Views | `StudioKeyboardController.java`, `StudioFontManager.java` | Yes |
| `N04` | High | Spacer View ID Collisions & 200-Key Cap | `StudioRuntimeCompiler.java`, `StudioThemeTokens.java` | Yes |
| `N05` | High | `KeyboardSource$Xml` Overlay Ordering & Equality Unverified | `GboardBridge.smali`, `StudioSubtypeMux.java` | Partial |
| `N06` | High | Silent Failure Masking & Single-Slot Error Overwriting | `StudioKeyboardController.java`, `StudioSubtypeMux.java`, `LayoutStudioActivity.java` | Yes |
| `N07` | Medium | Dead Quick-Switch Bar UI, State, and Commands | `StudioHomeView.java`, `StudioStore.java`, `StudioKeyboardController.java`, `StudioFontManager.java` | Yes |
| `N08` | Medium | Fragile Sizing Heuristics & Unmigrated Saved Layouts | `StockLayoutImporter.java`, `StudioRuntimeCompiler.java`, `StudioStore.java` | Yes |
| `N09` | Medium | Stale In-Process Theme Sampling & IME-Thread Blocking | `StudioUiTheme.java`, `StudioKeyboardController.java` | Yes |
| `KC01` | Critical | Korean & Chinese Forced onto Latin `CustomStudioPrimeKeyboard` | `StudioSubtypeMux.java`, `StudioRuntimeCompiler.java`, `CustomStudio*.smali` | Yes |
| `KC02` | Critical | Native Korean & Chinese Body/Header/Template Structures Dropped | `glt.py`, `StudioSubtypeMux.java`, `StudioRuntimeCompiler.java` | Yes |
| `KC03` | High | Motion Event Handler Allowlist Drops Korean & Unlisted Chinese Handlers | `StudioRuntimeCompiler.java`, `res/xml/keyboard_studio_base.xml` | Yes |
| `KC04` | High | Language Aliasing, `zh-XD` Isolation & Split-Exclusive Misrouting | `StudioSubtypeMux.java`, `GboardBridge.smali` | Yes |
| `KC05` | Medium | Bottom-Row & Column Sizing Heuristics Mismatch Korean & Chinese | `StudioRuntimeCompiler.java`, `StockLayoutImporter.java` | Yes |
| `KC06` | Medium | Dynamic Rule Context Conflicts with Composing Korean & Chinese IMEs | `StudioRuleEngine.java`, `StudioKeyboardController.java` | Yes |
| `KC07` | High | Zero Offline or On-Device Test Coverage for Korean & Chinese | `07-build-verification-and-status_2.md`, `RunStudioFull`, `TestMuxAndFlows` | Yes |
| `R01` | High | Hardcoded Obfuscated Symbols & Build-Specific Resource IDs | `GboardBridge.smali`, `CustomStudio*.smali`, `PatchImeHooks.java`, `StudioSubtypeMux.java`, `StudioThemeTokens.java`, `StudioUiTheme.java`, `StudioRuleEngine.java`, `AndroidManifest.xml` | Yes |
| `R02` | High | In-Place Reflective `KeyboardDef` Mutation & `super.eh` Side Effects | `StudioKeyboardController.java`, `CustomStudio*.smali` | Partial |
| `R03` | Medium | Fragile DEX Stripping, Mixed DEX Versions & Incomplete Hook Cache Key | `glt.py`, `dex/build_studio.py` | Yes |
| `R04` | Medium | Subtype Mux Init Race & Case-Sensitive Japanese Matching | `StudioSubtypeMux.java` | Yes |
| `R05` | Medium | Dynamic Rule Context Conflicts with Composing CJK IMEs | `StudioRuleEngine.java`, `StudioKeyboardController.java` | Yes |
| `R06` | Low | Dual, Divergent Dynamic-Key Runtimes | `StudioRuleEngine.java`, `CustomDynamicPrimeKeyboard.java` | Yes |
| `V01` | High | Unverified Live Runtime Paths & Stale Build/Test Evidence | `07-build-verification-and-status_2.md`, `gboard_patched_signed.apk`, `RunStudioFull`, `TestMuxAndFlows` | Partial |

---

## 1. New Regressions & Incomplete Fixes

### `N01` [CRITICAL] — `CustomStudioNumberModePrimeKeyboard` Is Never Instantiated for Muxed Layouts
- **Scope:** `StudioSubtypeMux.java`, `StudioRuntimeCompiler.java`, `CustomStudioPrimeKeyboard.smali`, `CustomStudioNumberModePrimeKeyboard.smali`
- **Offline-Inspectable:** Yes
- **Problem:**
  - Gboard's `Laemn.a` reflectively instantiates the keyboard class declared in `KeyboardDef.f` from the XML.
  - `StudioSubtypeMux.augmentImeDefMap` only selects between two base overlay XMLs: `keyboard_studio_ja_base` (which declares `CustomStudioJapanesePrimeKeyboard`) and `keyboard_studio_base` (which declares `CustomStudioPrimeKeyboard`).
  - `StudioRuntimeCompiler.compile` assigns `CustomStudioNumberModePrimeKeyboard` inside `prepareInitialKeyboardDef`, which executes inside the constructor of the already-instantiated `CustomStudioPrimeKeyboard` before `super.<init>(...)`.
  - Mutating `KeyboardDef.f` inside `prepareInitialKeyboardDef` cannot change the runtime Java class of `this`, so `CustomStudioNumberModePrimeKeyboard` and its `cQ(JJ)I` override are never active on dynamically muxed `glstudio_*` layouts.
  - Hot-switching layouts within an existing keyboard instance similarly cannot switch between `CustomStudioPrimeKeyboard`, `CustomStudioJapanesePrimeKeyboard`, and `CustomStudioNumberModePrimeKeyboard`.
  - `CustomStudioNumberModePrimeKeyboard` subclasses `CustomStudioPrimeKeyboard` (`LatinPrimeKeyboard`) rather than Gboard's native `NumberMode` keyboard class, dropping any native `NumberMode` behavior outside `cQ(JJ)I`.

### `N02` [HIGH] — Cache Rewrite Causes Premature GC Eviction While Still Leaking Strong Keys
- **Scope:** `StudioKeyboardController.java` (`sCompiledCache`, `sTemplateByDef`, `sTemplateByVariant`, `pruneWeakMap`)
- **Offline-Inspectable:** Yes
- **Problem:**
  - `sCompiledCache` (`IdentityHashMap<KeyboardDef, WeakReference<CompiledRuntime>>`) and `sTemplateByDef` (`IdentityHashMap<KeyboardDef, WeakReference<KeyboardDef>>`) only wrap the **values** in `WeakReference` while `IdentityHashMap` continues to hold **strong** references to `KeyboardDef` keys.
  - Dead entries are only pruned when map size exceeds `MAX_DEF_CACHE_SIZE` (`32`), leaving up to 32 `KeyboardDef` keys strongly retained.
  - `prepareInitialKeyboardDef` caches `CompiledRuntime` in `sCompiledCache` behind a `WeakReference` before `super.<init>(...)` runs, with no strong reference protecting it until the constructor retrieves it afterward; a GC cycle during `super.<init>(...)` can clear the entry.
  - Because `prepareInitialKeyboardDef` replaces `rawFallbackDef` with the compiled `KeyboardDef`, Gboard holds no strong reference to the uncompiled template; storing `rawFallbackDef` only via `WeakReference` in `sTemplateByDef` and `sTemplateByVariant` allows GC to evict the template before any hot-reload or revision change occurs.

### `N03` [HIGH] — Font Short-Circuit Leaks Custom Fonts onto Recycled Default-Font Views
- **Scope:** `StudioKeyboardController.java` (`onBeforeBodyViewAttach`, `applyActiveKeyboardFont`, `onAfterBodyViewAttach`, `onStateChanged`), `StudioFontManager.java` (`applyToKeyboardView`)
- **Offline-Inspectable:** Yes
- **Problem:**
  - `onBeforeBodyViewAttach` resets `fontAppliedForCurrentView = false` before invoking `applyActiveKeyboardFont()`.
  - `applyActiveKeyboardFont()` short-circuits whenever `!hasCustom && !fontAppliedForCurrentView`.
  - If Gboard recycles a `SoftKeyboardView` previously styled by a custom-font layout into a default-font layout, resetting `fontAppliedForCurrentView` to `false` triggers the short-circuit and prevents the recycled `TextView`s from being restored to Gboard's default typeface and scale.
  - When a custom font is active, `StudioFontManager.applyToKeyboardView` still calls `setOnHierarchyChangeListener` on each `SoftKeyView`, which silently overwrites any single-slot `OnHierarchyChangeListener` registered by Gboard itself.
  - When a custom font is active, `onStateChanged` still traverses the keyboard view tree on every state transition (e.g., every shift press), and `onAfterBodyViewAttach` posts a delayed `mainHandler.post` resync with no documented cancellation on `onDeactivate` or view detachment.

### `N04` [HIGH] — Spacer View ID Fix Still Collides and Breaks Above 200 Keys
- **Scope:** `StudioRuntimeCompiler.java` (`compile`, `populateBodyView`), `StudioThemeTokens.java`
- **Offline-Inspectable:** Yes
- **Problem:**
  - Spacers still reuse the single ID `tokens.getKeyId(199)` (`gl_studio_key_199`) whenever `keySlot < 199`. Any layout with two or more spacers while `keySlot < 199` assigns duplicate IDs in the view hierarchy and overwrites prior entries in `skv.F` (`SparseArray`).
  - If a spacer is emitted early (when `keySlot < 199`, taking `gl_studio_key_199`) and the layout subsequently reaches `keySlot == 199`, the 200th real key is also assigned `tokens.getKeyId(199)` (`gl_studio_key_199`), colliding with the earlier spacer.
  - Non-spacer keys remain capped at 200 slots (`gl_studio_key_0..199`).
  - Falling back to `View.generateViewId()` when `keySlot >= 199` produces non-resource IDs outside the `0x7f0b....` namespace, causing `Resources.NotFoundException` in any Gboard path that resolves view IDs through `Resources`.

### `N05` [HIGH] — `KeyboardSource$Xml` Overlay Ordering & Equality Remain Unverified
- **Scope:** `GboardBridge.smali` (`getPrimeFirstXmlId`, `clonePrimeKeyboardDefInfo`), `StudioSubtypeMux.java`
- **Offline-Inspectable:** Partial (bytecode inspection of `KeyboardSource$Xml` / `Lafud` and `KeyboardDefInfo.d` consumers)
- **Problem:**
  - The device `dumpState` log (`line 292223`) showed `keyboardSources=[Xml(resId=2132214931), Xml(resId=2132218445), 2132218445, Xml(resId=2132215317)]`, revealing that an additional overlay (`Xml(resId=2132215317)`) sits **after** `keyboard_studio_base` (`2132218445`) and can override Studio's prime keyboard definition during sequential XML merging.
  - Deduplicating `@xml/keyboard_studio_base` via `List.contains(new KeyboardSource$Xml(resId))` depends on `KeyboardSource$Xml` overriding `equals(Object)` by `resId`; no bytecode check of `KeyboardSource$Xml.equals` is documented.
  - `TestMuxAndFlows` passed before this fix and reports identical output afterward (`[0x7f170493, 0x7f17124d]`), demonstrating that the offline test harness does not invoke Gboard's `KeyboardSource` consumer (`aftv.a` -> `aftx.<init>` -> `afty.b` -> `adwz.h`).

### `N06` [HIGH] — Silent Failure Masking & Single-Slot Error Overwriting
- **Scope:** `StudioKeyboardController.java`, `StudioSubtypeMux.java`, `LayoutStudioActivity.java`
- **Offline-Inspectable:** Yes
- **Problem:**
  - Non-`VirtualMachineError` exceptions (including `ClassCastException`, `LinkageError`, `NoSuchMethodError`, `NoSuchFieldError`, `InflateException`, and `Resources.NotFoundException`) are still caught and swallowed in `prepareInitialKeyboardDef` (falling back to `rawFallbackDef`), `beforeActivate`, `afterActivate`, `onBeforeBodyViewAttach`, `applyActiveKeyboardFont`, `applyKeyboardDefToInstance`, and `StudioSubtypeMux` hooks.
  - `recordError` / `getLastError()` only keeps a single last error string, so secondary cascading exceptions overwrite the initial root cause.
  - No Studio UI screen is documented as reading or surfacing `getLastError()` to the user.
  - `02-runtime-compiler-and-bridge_2.md` itself contradicts the error-handling claim by stating `prepareInitialKeyboardDef` "Swallows any `Throwable`" while elsewhere stating `recordError` re-throws `VirtualMachineError`.

### `N07` [MEDIUM] — Gutted Quick-Switch Bar Leaves Dead UI Controls, State, and Commands
- **Scope:** `StudioHomeView.java`, `StudioStore.java`, `StudioKeyboardController.java`, `StudioFontManager.java`
- **Offline-Inspectable:** Yes
- **Problem:**
  - `attachQuickSwitchBar` was reduced to a cleanup no-op (`removeQuickSwitchBarIfPresent`).
  - `StudioHomeView` still presents a `Quick Bar & Rules` tab, `Pinned` filter, and `pin`/`unpin` actions.
  - `StudioStore` still persists `quick_bar_mode` (`"always"` | `"pinned"` | `"hidden"`) and `pinned_ids`, and pins presets during initialization.
  - `StudioKeyboardController.preHandleEvent` still dispatches `@gl_studio:` `toggle quick bar`, and `StudioFontManager.applyToKeyboardView` still skips `TAG_QUICK_BAR`.

### `N08` [MEDIUM] — Key & Column Sizing Fixes Rely on Fragile Heuristics and Lack Saved-Layout Migration
- **Scope:** `StockLayoutImporter.java`, `StudioRuntimeCompiler.java`, `StudioStore.java`
- **Offline-Inspectable:** Yes
- **Problem:**
  - `StockLayoutImporter.resolveStyleMeta` reads `android.R.attr.layout_weight` via hardcoded index `2` (`ta.peekValue(2)` / `ta.getFloat(2, -1.0f)`), which is tightly coupled to the exact sorted attribute array ordering.
  - `StockLayoutImporter.collectContainerRows` only applies mixed weight-scale inference when `multiRowCols >= 2` and a column weight is `<= 2.0f` alongside weights `>= 20.0f`, clamping to `Math.max(100.0f, (inferredTotal - knownLargeSum) / smallCnt)`. Single-row containers (`multiRowCols < 2`) with style-inherited weights bypass this logic, and layouts whose weight sum differs from `inferredTotal` or where `knownLargeSum >= inferredTotal` clamp to an arbitrary `100.0f`.
  - `StudioRuntimeCompiler.detectBottomRow(rows, spec)` keys off literal variant substrings (`12key`/`9key`/`10key`) and equal-length narrow grids (`rows.get(0).size() <= 6`). Compact equal-width layouts with legitimate bottom bars trigger false negatives, while non-QWERTY/CJK layouts without those exact substrings (such as `godan`, `50keys`, `korean_single_vowel`, `wubi`, or user-renamed variants) with uneven row counts trigger false positives.
  - `populateRowKeys` unconditionally forces `lp.height = MATCH_PARENT` and `rowView.setWeightSum(weightSum)`, which breaks if any row container relies on `wrap_content` height or contains zero-weight keys.
  - Existing layouts saved in `<filesDir>/gl_studio/layouts/*.json` are not migrated, leaving previously cloned Japanese 12-key layouts with broken weights unless manually re-cloned.

### `N09` [MEDIUM] — Theme Sampling Stales on In-Process Theme Switches and Still Blocks the IME Thread
- **Scope:** `StudioUiTheme.java` (`captureLiveKeyboardTheme`), `StudioKeyboardController.java` (`prepareInitialKeyboardDef`)
- **Offline-Inspectable:** Yes
- **Problem:**
  - Process-lifetime `sSampledDark` and `sSampledLight` flags prevent re-sampling if the user switches Gboard themes within the same light or dark mode without killing the Gboard process.
  - On the first keyboard open in each mode, `prepareInitialKeyboardDef` still renders 4 drawables into 24×24 bitmaps and writes disk state (`StudioStore.saveKeyboardThemeColors`) synchronously on the IME thread during construction.

---

## 2. Korean & Chinese Keyboard-Specific Problems

### `KC01` [CRITICAL] — Korean & Chinese Keyboards Are Forced onto Latin `CustomStudioPrimeKeyboard`
- **Scope:** `StudioSubtypeMux.java` (`augmentImeDefMap`), `StudioRuntimeCompiler.java` (`compile`), `dex/studio_smali/com/custom/gboard/CustomStudio*.smali`
- **Offline-Inspectable:** Yes
- **Problem:**
  - `StudioSubtypeMux.augmentImeDefMap` only selects between two overlay XMLs: `keyboard_studio_ja_base` (`0x7f17124e`) for Japanese, and `keyboard_studio_base` (`0x7f17124d`) for every other language, including Korean and Chinese.
  - Only Japanese has a dedicated host subclass (`CustomStudioJapanesePrimeKeyboard` extending `JapanesePrimeKeyboard`); there is no Korean or Chinese prime keyboard host subclass in `dex/studio_smali/com/custom/gboard/`.
  - Because `keyboard_studio_base` declares `CustomStudioPrimeKeyboard` (which subclasses `LatinPrimeKeyboard`), `Laemn.a` instantiates Korean and Chinese keyboards as `LatinPrimeKeyboard` instances rather than their native Gboard prime keyboard classes.
  - `StudioRuntimeCompiler.compile` only maps target classes to `CustomStudioJapanesePrimeKeyboard`, `CustomStudioNumberModePrimeKeyboard`, or `CustomStudioPrimeKeyboard`.
  - Even for Chinese/Korean 9-key or 10-key `NumberMode` layouts, `CustomStudioNumberModePrimeKeyboard` subclasses `CustomStudioPrimeKeyboard` (`LatinPrimeKeyboard`) rather than Gboard's native `NumberMode` keyboard class, and cannot be instantiated at all for muxed `glstudio_*` layouts because `Laemn.a` creates `CustomStudioPrimeKeyboard` from `keyboard_studio_base` before `prepareInitialKeyboardDef` runs.

### `KC02` [CRITICAL] — Native Korean & Chinese Body Layouts, Headers, and Template Softkeys Are Not Preserved
- **Scope:** `glt.py` (`_discover_native_theme_tokens_fast`), `StudioSubtypeMux.java`, `StudioRuntimeCompiler.java` (`populateBodyView`, `emitSpecialMappings`)
- **Offline-Inspectable:** Yes
- **Problem:**
  - `glt.py`'s native CJK discovery only extracts `popup` attrs, header layouts/softkeys/mappings, candidate recycler views, and body handler includes for `SimpleJapaneseIme` (`gl_studio_ja_body.xml` and `keyboard_studio_ja_base.xml`).
  - Korean and Chinese layouts receive `keyboard_studio_base.xml` (`0x7f17124d`) and `gl_studio_body.xml` (`0x7f0e0830`), which mirror stock Latin `LinearLayout` bodies rather than native Korean or Chinese body/header structures.
  - `StudioRuntimeCompiler.populateBodyView` clears `skv.F` and `@id/input_area` and inflates only flat `gl_studio_row_upper.xml` / `gl_studio_row_bottom.xml` rows, leaving no native non-key containers (such as side candidate or symbol panels) outside Japanese's `MotionLayoutWorkaround`.
  - `emitSpecialMappings` pulls uncustomized `ENTER`, `SHIFT`, `GLOBE`, and `RECT_LP` softkey templates from `keyboard_studio_base` (`gl_studio_tpl_*`), which are Latin templates rather than Korean or Chinese IME control keys.

### `KC03` [HIGH] — Motion Event Handler Allowlist Drops Korean & Unlisted Chinese Handlers
- **Scope:** `StudioRuntimeCompiler.java` (`chooseMotionHandlers`), `res/xml/keyboard_studio_base.xml`
- **Offline-Inspectable:** Yes
- **Problem:**
  - `StudioRuntimeCompiler.chooseMotionHandlers` only preserves native tap handlers from `tplBodyView.j` matching a hardcoded list: `LatinMotionEventHandler`, `JapaneseKeyboardLayoutHandler`, `Pinyin9KeyKeyboardLayoutHandler`, `ZhuyinKeyboardLayoutHandler`, and `BasicMotionEventHandler`, falling back to `BasicMotionEventHandler`.
  - No Korean motion event handler is included in that allowlist, and Chinese handlers outside `Pinyin9KeyKeyboardLayoutHandler` and `ZhuyinKeyboardLayoutHandler` (such as Pinyin QWERTY, Wubi, or other Chinese handlers) are excluded unless explicitly stored in `spec.motionEventHandlers`.
  - Unlike `keyboard_studio_ja_base.xml` (which explicitly preserves `body_handlers` for `JapaneseKeyboardLayoutHandler`), `keyboard_studio_base.xml` does not preserve native Korean or Chinese body handler includes, so `tplBodyView.j` can lack them altogether.

### `KC04` [HIGH] — Language Tag Aliasing, `zh-XD` Isolation, and Split-Exclusive Filtering Drop or Misroute Korean & Chinese Layouts
- **Scope:** `StudioSubtypeMux.java` (`buildLangCandidates`, `specMatchesMapLanguage`, `pickBaseImeForSpec`, `inferVariantHint`, `isSplitExclusiveVariant`, `augmentImeDefMap`), `GboardBridge.smali` (`cloneImeDefVariantWithPrime`)
- **Offline-Inspectable:** Yes
- **Problem:**
  - `buildLangCandidates` aliases `zh-TW`, `zh-HK`, and `zh-Hant` to `zh-XD`, aliases `zh` and `zh-Hans` to `zh-CN`, and aliases `ko-KR` to `ko`.
  - `specMatchesMapLanguage` strictly restricts `zh-XD` to attach only to `zh-xd`, preventing `zh-TW`, `zh-HK`, or `zh-Hant` layouts from matching Chinese maps registered under other tags.
  - `pickBaseImeForSpec` treats `korean_10key`, `korean_single_vowel`, `korean_two_bulsik`, `9key`, and `wubi` as split-exclusive variants (`isSplitExclusiveVariant`) and returns `null` whenever a non-handwriting map lacks the inferred variant, silently omitting the layout from `augmentImeDefMap`.
  - `inferVariantHint` maps any `NumberMode` layout to `"9key"`, causing split-exclusive rejection or misrouting for `NumberMode` layouts whose target map uses a different variant key (such as `korean_10key`).
  - Chinese and Korean variants not listed in `isSplitExclusiveVariant` (such as Pinyin QWERTY or Zhuyin) are not protected against cross-wiring into the wrong sibling IME map across Gboard's split CJK maps.
  - Static `gl_studio_prime` host injection only exists in the 9 English `<ime>` XMLs, leaving Korean and Chinese with no static host fallback.
  - `augmentImeDefMap` passes `basePrimeXmlId` cached from English `gl_studio_prime` (or hardcoded fallback `@xml/APKTOOL_DUMMYVAL_0x7f170493`) into `GboardBridge.cloneImeDefVariantWithPrime`.
  - `augmentImeDefMap` runs during `Laecp.a` (`ImeDefCache.loadImeDefs`), which can execute before `Laefh.Z` (`onEntryManagerReady`) initializes `InputMethodEntryManager`, causing pre-init candidate matching to diverge from `GboardBridge.lookupImeListCanonicalTag`.

### `KC05` [MEDIUM] — Bottom-Row Detection & Column Sizing Heuristics Mismatch Korean & Chinese Layouts
- **Scope:** `StudioRuntimeCompiler.java` (`detectBottomRow`, `populateRowKeys`), `StockLayoutImporter.java` (`collectContainerRows`)
- **Offline-Inspectable:** Yes
- **Problem:**
  - `detectBottomRow(rows, spec)` only disables QWERTY bottom-row styling (`gl_studio_row_bottom.xml` and `bottom_*` key layouts) for literal `12key`/`9key`/`10key` substrings or uniform narrow grids (`rows.get(0).size() <= 6` with equal row lengths).
  - Non-matching Korean and Chinese layouts (such as `korean_single_vowel`, `korean_two_bulsik`, `wubi`, Zhuyin, or user-renamed 9-key/10-key variants) with uneven or wider row counts still receive QWERTY bottom-row geometry.
  - `StockLayoutImporter.collectContainerRows` only runs its mixed weight-scale fallback when `multiRowCols >= 2` and a column weight falls back to `<= 2.0f` alongside weights `>= 20.0f`, leaving other multi-column or single-row Korean/Chinese weight layouts unhandled.

### `KC06` [MEDIUM] — Dynamic Rule Context Tracking Conflicts with Composing Korean & Chinese IMEs
- **Scope:** `StudioRuleEngine.java` (`advanceContext`), `StudioKeyboardController.java`
- **Offline-Inspectable:** Yes
- **Problem:**
  - `advanceContext` resets the rolling 64-character context buffer on `SPACE` (`62`) and `ENTER` (`66`) by default, while `StudioKeyboardController` synchronizes from `InputConnection.getTextBeforeCursor(64, 0)`.
  - In composing Korean and Chinese IMEs, keystrokes, `SPACE`, and `ENTER` manipulate or commit active composition candidates rather than appending literal characters and whitespace, causing the rule engine's rolling buffer and `getTextBeforeCursor` state to diverge.

### `KC07` [HIGH] — Zero Offline or On-Device Test Coverage for Korean & Chinese
- **Scope:** `07-build-verification-and-status_2.md`, `RunStudioFull`, `TestMuxAndFlows`
- **Offline-Inspectable:** Yes
- **Problem:**
  - `RunStudioFull` only tests Latin presets, `ja_test`, and `nm_test`.
  - `TestMuxAndFlows` only tests `en-US` and `ja-JP`.
  - No Korean (`ko`, `ko-KR`, `korean_*`) or Chinese (`zh-CN`, `zh-XD`, `zh-TW`, `zh-HK`, `9key`, `wubi`, Pinyin, Zhuyin) layout is tested in `StudioSubtypeMux.augmentImeDefMap`, `StockLayoutImporter`, `StudioRuntimeCompiler.compile`, or live device verification.

---

## 3. Remaining Structural & Architectural Defects

### `R01` [HIGH] — Extensive Hardcoded Obfuscated Symbols & Build-Specific Resource IDs
- **Scope:** `GboardBridge.smali`, `CustomStudio*.smali`, `PatchImeHooks.java`, `StudioKeyboardController.java`, `StudioSubtypeMux.java`, `StudioThemeTokens.java`, `StudioUiTheme.java`, `StudioRuleEngine.java`, `AndroidManifest.xml`
- **Offline-Inspectable:** Yes
- **Problem:**
  - `GboardBridge.smali` and `CustomStudio*.smali` hardcode obfuscated Gboard descriptors, fields, and methods (`Lafrv`, `Lafuf`, `Lafqb`, `Lafrt`, `Lafvt`, `Lafvu`, `Lafqf`, `Lafvo`, `Lafse`, `Lafqy`, `Lafrh`, `Lafrf`, `Lafud`, `Laeok`, `Laepz`, `Lasru`, `Laemr`, `Lafuk`, `Lacjd`, `Lafuu`, `AbstractKeyboard.B`, `KeyboardDef.f/q`, `KeyboardViewDef.c/j`, `KeyboardGroupDef.h`, `ImeDef.r`, `SoftKeyboardView.F/H/M`, `SoftKeyView.n`, `e`/`eh`/`ei`/`cF`/`f`/`m`/`cQ`).
  - `PatchImeHooks.java` hardcodes obfuscated method names (`cF`, `e`, `eh`, `f`, `m`) on `JapanesePrimeKeyboard` and `f(Z)` in `Laecp`, undermining its structural-matching design across Gboard updates.
  - Build-specific APK resource IDs are hardcoded across multiple components: `0x7f170493` (in `StudioSubtypeMux.java` and injected into the 9 English `<ime>` XMLs), `0x7f0b02e7` (`GboardBridge.smali`), `0x7f1402a2`/`0x7f1402a1` (`CustomStudioNumberModePrimeKeyboard.smali`), `0x7f0e0614`/`0x7f0e0611`/`0x7f0e0612` (`StudioThemeTokens.java`), and `0x7f150250` (`StudioUiTheme.java` and `AndroidManifest.xml`).
  - `StudioRuleEngine` and `StudioKeyboardController` hardcode internal Gboard negative keycodes (`-10133`, `-10020`, `-10067`).

### `R02` [HIGH] — In-Place Reflective Mutation of Live `KeyboardDef` & Unverified `super.eh` Side Effects
- **Scope:** `StudioKeyboardController.java` (`installRuntimeKeyboardDef`, `applyKeyboardDefToInstance`, `onBeforeBodyViewAttach`), `CustomStudio*.smali` (`eh`)
- **Offline-Inspectable:** Partial (bytecode inspection of `LatinPrimeKeyboard.eh`, `JapanesePrimeKeyboard.eh`, `Laeok`, `Lonc`)
- **Problem:**
  - `installRuntimeKeyboardDef` / `applyKeyboardDefToInstance` mutates `activeKeyboardDef.q` in place and reflectively overwrites `AbstractKeyboard.B` on an already-constructed keyboard, risking desynchronization with Gboard view helpers holding references to the previous `KeyboardDef` or `KeyboardViewDef`.
  - While bytecode inspection verified that populating `skv` before `super.eh` is intentional, `onBeforeBodyViewAttach` also invokes `kb.refreshMapperOnAttachedView(skv, compiled.baseMapping, null)` *before* `super.eh` (`LatinPrimeKeyboard.eh` calling `y(skv)`, `e.eh`, `k.i`; `JapanesePrimeKeyboard.eh` calling `b.eh` / `Lonc`). There is no verification that `super.eh` does not overwrite `Laeok.f`/`Laepz` or expect stock view IDs cleared by `populateBodyView`.

### `R03` [MEDIUM] — Fragile DEX Stripping, Mixed DEX Formats, and Incomplete Hook Cache Key
- **Scope:** `glt.py` (`_build_studio_ime_hooks`, `_strip_dex_classes_fast`), `dex/build_studio.py`
- **Offline-Inspectable:** Yes
- **Problem:**
  - `_strip_dex_classes_fast()` only strips classes that lack `annotations_directory` or `static_values` in the tail; any Gboard release adding annotations or static initializers to `Laecp`, `Laefh`, or `JapanesePrimeKeyboard` causes stripping to fail or produces duplicate `class_def` entries across DEX files.
  - Stock DEXes (`classes.dex`–`classes4.dex`) use `dex\n035`, while `classes5.dex` and `classes6.dex` use `dex\n039` (`d8 --min-api 29`), mixing bytecode versions and raising the API floor to Android 10 (API 29) while assembling Smali at API 21 (`SmaliAsm 21`).
  - `_build_studio_ime_hooks()` keys `dex/.hooks_cache/` only on input DEX hashes plus `PatchImeHooks.java`, ignoring changes to `StudioSubtypeMux` target method signatures or `glt.py` patching logic.

### `R04` [MEDIUM] — Subtype Mux Initialization Race & Case-Sensitive Japanese Matching
- **Scope:** `StudioSubtypeMux.java` (`augmentImeDefMap`, `specMatchesMapLanguage`)
- **Offline-Inspectable:** Yes
- **Problem:**
  - `augmentImeDefMap` runs during `ImeDefCache.loadImeDefs`, which can execute before `Laefh.Z` (`onEntryManagerReady`) initializes `InputMethodEntryManager`. Candidate fallback matching can therefore populate the cache differently than `lookupImeListCanonicalTag` does post-initialization.
  - Japanese IME detection checks whether `baseCls` contains lowercase `"mozc"` or capitalized `"Japanese"`, which is case-sensitive and misses variants such as `"Mozc"`.

### `R05` [MEDIUM] — Dynamic Rule Context Tracking Conflicts with Composing CJK IMEs
- **Scope:** `StudioRuleEngine.java` (`advanceContext`), `StudioKeyboardController.java`
- **Offline-Inspectable:** Yes
- **Problem:**
  - `advanceContext` resets the 64-character context buffer on `SPACE` (`62`) and `ENTER` (`66`) by default, while `StudioKeyboardController` also syncs from `InputConnection.getTextBeforeCursor(64, 0)`.
  - In composing IMEs (Japanese Mozc, Chinese Pinyin/Zhuyin, Korean), `SPACE` and `ENTER` frequently convert or commit active compositions rather than inserting spaces/newlines, causing rolling key-event context and `getTextBeforeCursor` state to diverge.

### `R06` [LOW] — Dual, Divergent Dynamic-Key Runtimes
- **Scope:** `StudioRuleEngine.java` (`classes5.dex`) vs. `CustomDynamicPrimeKeyboard.java` (`dex/dynamic.dex` / `dex/smali/`)
- **Offline-Inspectable:** Yes
- **Problem:**
  - Two separate dynamic-key implementations with separate configuration formats (`LayoutSpec` vs. `assets/gl_dynamic/<variant>.json`) coexist in the repository, duplicating rule evaluation and overlay logic.

---

## 4. Verification & Artifact Blind Spots

### `V01` [HIGH] — Unverified Live Runtime Paths & Stale Build/Test Evidence
- **Scope:** `07-build-verification-and-status_2.md`, `gboard_patched_signed.apk`, ART test harnesses (`RunStudioFull`, `TestMuxAndFlows`)
- **Offline-Inspectable:** Partial (artifact inspection & test coverage are offline-inspectable; live UI/IME behavior requires device logs)
- **Problem:**
  - **Artifact size discrepancy:** `07-build-verification-and-status_2.md` lists `gboard_patched_signed.apk` as `93,797,848` bytes—identical to `07-build-verification-and-status.md`—even though uncompressed (`comp=0`) `dex/studio.dex` / `classes5.dex` grew by 348 bytes (`579,008` -> `579,356`), indicating either stale documentation metadata, zip-alignment padding absorption, or an un-rebuilt APK.
  - **Unchanged harness metrics & missing test coverage:** All `RunStudioFull` XML sizes and `TestMuxAndFlows` results are verbatim identical to the pre-fix run. Offline tests still do not cover `StockLayoutImporter` on real stock XMLs (such as Japanese 12-key `res/vIT.xml` / `res/VA-.xml`), `detectBottomRow`, `StudioFontManager`, `KeyboardCanvasView.renderBoard` (cited in older `Dec 07` crashes), `SoftKeyboardView.onLayout`, or non-`en-US`/`ja-JP` mux routing (`zh-CN`, `zh-XD`, `ko`, `chr`, `chr-XG`).
  - **Unverified live IME stack:** The rebuilt APK has not been executed on a device to verify `LayoutInflater` inflation of `gl_studio_body.xml`, `gl_studio_ja_body.xml`, and `gl_studio_key_*.xml` in Gboard's themed IME `Context`, live `Laeok`/`Laepz` softkey binding, touch/flick dispatch, or reopening custom keyboards.
  - **Re-signing side effects:** `dumpState` confirmed `SecurityException` failures from Google Play Services signature checks on the re-signed APK, breaking Play Services–dependent Gboard functionality.