# 07 — Build Pipeline, Verification Results & Current Status

## 1. Build Command

The patched APK is built from `base_apks.apks` using:
```bash
python3 glt.py patch base_apks.apks --studio -o gboard_patched_signed.apk
```
And `dex/studio.dex` is rebuilt (when Java/Smali/stubs change) using:
```bash
python3 dex/build_studio.py
```

### Artifact State Verified on Disk
| File | Size (bytes) | Status |
| --- | ---: | --- |
| `gboard_patched_signed.apk` | 93,830,616 | Signed (APK Signature Scheme v3, 1 signer) |
| `dex/studio.dex` | 602,868 | Rebuilt from 23 Java + 4 Smali files with Phases 1–5 unified fixes, `StudioGuideView`, and screenshot-driven row sizing/`gone`-slot alignment fixes |
| `dex/PatchImeHooks.java` | 14,807 | Compiled & cached via `glt.py` `_build_studio_ime_hooks` |
| `glt.py` | 756,513 | Patched & used in latest build |

## 2. Checks Executed & Observed Results

### A. APK, ZIP, Signature & DEX Integrity
- `apksigner verify --verbose gboard_patched_signed.apk`: `Verifies`, APK Signature Scheme v3 = `true`, `Number of signers: 1`.
- Uncompressed storage (`comp=0`) confirmed for `resources.arsc`, `classes.dex`–`classes6.dex`, and JNI `.so` entries.
- All 6 DEX headers (`classes.dex`–`classes6.dex`) verified: valid `dex\n035`/`dex\n039` magic, matching header file size, valid Adler-32 checksum, and valid SHA-1 signature.
- Zero duplicate `class_def` entries across all 6 DEXes:
  - `classes.dex`: 13,108 class_defs
  - `classes2.dex`: 13,398 class_defs
  - `classes3.dex`: 13,876 class_defs
  - `classes4.dex`: 632 class_defs
  - `classes5.dex`: 491 class_defs (`602,868` bytes; `CustomStudioPrimeKeyboard`, `CustomStudioJapanesePrimeKeyboard`, `StudioSubtypeMux`, `StudioGuideView`, references `KeyboardSource$Xml`, `WeakHashMap`, `getRecentErrors`, `hasAppliedFont`, `computeThemeSignature`, `KoreanKeyboardLayoutHandler`, `isComposingCjkLayout`)
  - `classes6.dex`: 3 class_defs (`Laecp;`, `Laefh;`, `JapanesePrimeKeyboard`)
- `CheckCrossDex`: 0 errors.

### B. XML, ARSC & Asset Checks
- `AndroidManifest.xml`: Contains exported `com.custom.gboard.ui.LayoutStudioActivity` with `@style/DayNightTheme.NoActionBar` (`0x7f150250`), `configChanges="0x4a0"`, `windowSoftInputMode="0x10"`.
- All 9 English `<ime>` XMLs (`res/{7XM,Dsp,Jg7,LPR,N6x,OfU,p0x,vrM,wJh}.xml`) contain `<keyboard_group variant="gl_studio_prime" variant_label="@string/gl_studio_slot_label_1">` merging `@xml/keyboard_studio_base` onto `@xml/APKTOOL_DUMMYVAL_0x7f170493`.
- Verified `resources.arsc` entries:
  - `xml/keyboard_studio_base`: `0x7f17124d`
  - `xml/keyboard_studio_ja_base`: `0x7f17124e`
  - `layout/gl_studio_body`: `0x7f0e0830`
  - `layout/gl_studio_ja_body`: `0x7f0e083b`
  - `layout/gl_studio_row_upper`: `0x7f0e0831`
  - `layout/gl_studio_row_bottom`: `0x7f0e0832`
  - `layout/popup_bubble_ja_support`: `0x7f0e0614`
  - `layout/popup_bubble_ja_label_large`: `0x7f0e0611`
  - `layout/popup_bubble_ja_label_large_slideup`: `0x7f0e0612`
  - `string/gl_studio_slot_label_1`: `0x7f1416d7`
  - `id/gl_studio_key_0..199`: `0x7f0b2a5f..0x7f0b2ace`
  - `id/gl_studio_view_a` / `gl_studio_view_b`: `0x7f0b2b31` / `0x7f0b2b32`
  - `id/gl_studio_tpl_{enter,globe,rect_lp,shift}`: `0x7f0b2b28..0x7f0b2b2b`
- Verified `res/layout/gl_studio_body.xml` uses stock Gboard styles (`0x7f1501d8`, `0x7f1501e2`, `0x7f15033f`, include `0x7f0e01b2`), matching stock layouts such as `res/-FO.xml` and `res/-MJ.xml`.
- Verified all 4 bundled presets (`compact_numpad`, `dynamic_showcase`, `full_feature_qwerty`, `programmer_colemak`) parse cleanly with `keyboard_class="com.custom.gboard.CustomStudioPrimeKeyboard"`.

### C. ART (`dalvikvm`) Runtime Tests
Because bare Termux `dalvikvm` does not run Zygote/`libandroid_runtime.so`, Flogger's `Build.FINGERPRINT` check was shimmed in a temporary test-only `shim_dex` (no project files modified).

- **`RunStudioFull`** (exit code `0`):
  - `StudioRuntimeCompiler.compile` and `StudioXmlExporter.buildKeyboardDefXml` passed for:
    - `full_feature_qwerty_26e36f` (`views=3`, `activeViewLay=0x7f0e0830`, `coordRows=4`, `handlers=2`, `xml=37296`)
    - `programmer_colemak_724baf` (`views=3`, `activeViewLay=0x7f0e0830`, `coordRows=4`, `handlers=2`, `xml=39388`)
    - `compact_numpad_73ba1d` (`views=3`, `activeViewLay=0x7f0e0830`, `coordRows=4`, `handlers=2`, `xml=7756`)
    - `dynamic_accent_single_ta_c6cc92` (`views=3`, `activeViewLay=0x7f0e0830`, `coordRows=4`, `hasDyn=true`, `handlers=2`, `xml=30485`)
    - `flick_test` (`views=3`, `activeViewLay=0x7f0e0830`, `coordRows=4`, `handlers=2`, `xml=27226`)
    - `programmer_colemak` (`views=3`, `activeViewLay=0x7f0e0830`, `coordRows=5`, `handlers=2`, `xml=28695`)
    - `ja_test` (`cls=CustomStudioJapanesePrimeKeyboard`, `views=3`, `activeViewLay=0x7f0e083b`, `coordRows=4`, `handlers=2`, `xml=26908`)
    - `nm_test` (`cls=CustomStudioNumberModePrimeKeyboard`, `views=3`, `activeViewLay=0x7f0e0830`, `coordRows=4`, `handlers=2`, `xml=27063`)
  - `StudioKeyboardController.prepareInitialKeyboardDef` returned `CustomStudioPrimeKeyboard` (`views=3`, `sameAsTpl=false`).
  - Class initialization succeeded for `CustomStudioPrimeKeyboard`, `CustomStudioJapanesePrimeKeyboard`, `CustomStudioNumberModePrimeKeyboard`, `StudioKeyboardController`, `StudioSubtypeMux`, `aecp`, and `aefh`.
- **`TestMuxAndFlows`** (exit code `0`):
  - `StudioSubtypeMux.augmentImeDefMap` succeeded for `en-US` (cloning all 4 presets as `glstudio_*` with prime XMLs `[0x7f170493, 0x7f17124d]` and non-null variant labels).
  - `StudioSubtypeMux.augmentImeDefMap` succeeded for `ja-JP` (cloning `custom_ja_1` as `glstudio_custom_ja_1` with `SimpleJapaneseIme` and prime XMLs `[0x7f170001, 0x7f17124e]`).

### D. Root Cause Found in Device `dumpState` & Resolved
Inspection of an on-device `dumpState` log identified the exact on-device crash that caused custom keyboards to display a non-functional English QWERTY view and refuse to reopen:
```text
E NotificationQueue: java.lang.ClassCastException: java.lang.Integer cannot be cast to afud
    at aftv.a(PG:1)
    at aftx.<init>(PG:55)
    at afty.b(PG:29)
    at adwz.h(PG:85)
```
Line `292223` showed the corrupted `KeyboardDefInfo.d` list:
```text
keyboardSources=[Xml(resId=2132214931), Xml(resId=2132218445), 2132218445, Xml(resId=2132215317)]
```
In this Gboard build, `KeyboardDefInfo.d` is `List<Lafud>` containing `KeyboardSource$Xml` wrappers (not raw `Integer`s).
- **Fixed in `GboardBridge.smali`**: `getPrimeFirstXmlId` now unwraps `KeyboardSource$Xml.a` first (keeping `Integer` as fallback), and `clonePrimeKeyboardDefInfo` wraps XML IDs in `new KeyboardSource$Xml(resId)` so `contains(...)` deduplicates `@xml/keyboard_studio_base` (`0x7f17124d`) and `aftv.a` receives only `afud` instances.
- **Phases 1–5 Unified Fixes Applied**:
  - **Phase 1 (`N02`, `N03`, `N04`, `N06`, `N09`, `R04`)**: `WeakHashMap` caches + strong `sTemplateByVariant` (`StudioKeyboardController`); per-view `StudioFontManager.hasAppliedFont(bodyRoot)`, guarded `OnHierarchyChangeListener`, and `pendingFontResync` cancellation on `onDeactivate`; non-colliding `spacerSlot` + >200-slot warning (`StudioRuntimeCompiler`); 16-entry error ring buffers preserving `sFirstError` + `StudioHomeView` `View Diagnostics` banner; theme-signature cache key + background `gl-studio-theme-save` thread (`StudioUiTheme`); case-insensitive Japanese detection (`StudioSubtypeMux`).
  - **Phase 2 Bytecode Audits (`N05`, `R02`)**: Verified `KeyboardSource$Xml.equals`/`hashCode` compare `resId` directly (safe); identified `2132215317` (`0x7f170615`) as `res/b_o.xml` (`LatinPasswordKeyboard`, appended by Gboard on password fields); verified `LatinPrimeKeyboard.y(skv)` is a no-op and `JapanesePrimeKeyboard.eh` → `onc.eh` only configures `MonolithicCandidatesRecyclerView` (`2131428369`).
  - **Phase 3 (`KC01`–`KC04`)**: Confirmed Gboard has no separate Korean/Chinese `*PrimeKeyboard` classes (Korean uses `LatinPrimeKeyboard` via `res/ur_.xml`); added `KoreanKeyboardLayoutHandler`, `KoreanGestureMotionEventHandler`, `PinyinKeyboardLayoutHandler`, `WubiKeyboardLayoutHandler`, and `KeyboardLayoutHandler` to `chooseMotionHandlers`; prioritized explicit `spec.variant` patterns (`zhuyin`, `korean_10key`) in `inferVariantHint`, added `"zhuyin"` to `isSplitExclusiveVariant`, and used `GboardBridge.getPrimeFirstXmlId(baseIme)` for `effectiveBasePrimeId`.
  - **Phase 4 (`N07`, `N08`, `KC05`)**: Renamed `Quick Bar & Rules` tab to `Auto-Rules` and removed the dead quick-switch bar preview & configuration cards (`StudioHomeView`); expanded `detectBottomRow` to exclude `50keys`, `godan`, `single_vowel`, `wubi`, `zhuyin`; named `IDX_ORIENTATION`/`IDX_VISIBILITY`/`IDX_LAYOUT_WEIGHT` and replaced the arbitrary `100.0f` clamp in `StockLayoutImporter.collectContainerRows` with `avgLarge`-proportional fallback.
  - **Phase 5 (`KC06`/`R05`)**: Added `isComposingCjkLayout()` guard in `StudioKeyboardController.postHandleEvent` so `SPACE`/`ENTER` do not wipe rolling context on composing `ja`/`zh`/`ko` IMEs.
  - **In-App Tutorial & Reference (`StudioGuideView.java`)**: Added a native Material 3 DayNight interactive 6-step Tutorial (progress persisted in `SharedPreferences("gl_studio_prefs")`) and searchable, category-filterable Reference (`Layout`, `Keys`, `Special`, `Dynamic`, `Flick`, `Fonts`, `CJK`, `Diagnostics`), wired into `LayoutStudioActivity` via the top-bar `?` button and Home/Editor overflow menus.
  - **Screenshot-Driven Sizing & Alignment Fixes (`sizing problem/`)**:
    - `StockLayoutImporter.buildWeightedColRows`: Keeps `visibility="gone"` sibling weights in `totH`/`acc` so Japanese 12-key `res/kxO.xml` keeps `◀` on row 1 (`た な は`) instead of jumping to row 2 (`ま や ら`).
    - `StudioRuntimeCompiler.populateKeyboardView`: Adds every row with explicit `LinearLayout.LayoutParams(MATCH_PARENT, 0, 1.0f)` and calls `setWeightSum(...)` on `inputArea` / `outerLl` in both standard and `MotionLayoutWorkaround` branches, fixing oversized rows and clipped 4th row.
- **Additional fixes applied**:
  - **Key & column sizing (`StockLayoutImporter.java`, `StudioRuntimeCompiler.java`)**: Resolved `style` `layout_weight` via `ta.peekValue(2)` and `<include>` weight propagation, added mixed weight-scale fallback inference in `collectContainerRows` (`multiRowCols >= 2`) so outer columns of Japanese 12-key (`res/VA-.xml`) don't collapse, guarded `detectBottomRow(rows, spec)` against `12key`/`9key`/`10key` and uniform narrow grids, and set `lp.height = MATCH_PARENT` + `rowView.setWeightSum(weightSum)` in `populateRowKeys`.
  - Removed the broken fast keyboard switching bar (`attachQuickSwitchBar` -> `removeQuickSwitchBarIfPresent`).
  - `P01`: Structured `recordError`/`getLastError` in `StudioKeyboardController` and `StudioSubtypeMux` (re-throwing `VirtualMachineError`).
  - `P04`: Added `implements StudioHostedKeyboard` to `CustomStudio*` stubs and compiled `StudioHostedKeyboard.java` alongside stubs in `build_studio.py`.
  - `P07`: Unified `specMatchesMapLanguage` fallback and added `@xml/APKTOOL_DUMMYVAL_0x7f170493` fallback in `StudioSubtypeMux`.
  - `P08`: Converted `sCompiledCache`/`sTemplateByDef`/`sTemplateByVariant` to `WeakReference` values with `pruneWeakMap`.
  - `P09`: Avoided `gl_studio_key_199` spacer ID collision when `keySlot >= 199` in `StudioRuntimeCompiler`.
  - `P10`: Short-circuited `applyActiveKeyboardFont` and `onStateChanged` font calls when using Gboard default font.
  - `P11`: Guarded `StudioUiTheme.captureLiveKeyboardTheme` with `sSampledDark`/`sSampledLight` flags.
- **Bytecode check on `P02`**: Verified `Keyboard.eh` is a no-op, `LatinPrimeKeyboard.eh` invokes `y(skv)`, `e.eh`, and `k.i`, and `JapanesePrimeKeyboard.eh` delegates to `b.eh` (`Lonc`); populating `skv` before `super.eh` is intentional.
- **Other `dumpState` notes**: Older `Dec 07` `AndroidRuntime` crashes (`KeyboardCanvasView.renderBoard`, `SoftKeyboardView.onLayout`) and expected `SecurityException`s from Google Play Services signature checks on a re-signed APK were unrelated to the `Dec 20` failure.

### E. Remaining Open / On-Device Items
Install the rebuilt `gboard_18_8_4_studio_signed.apk` (or preserved `gboard_patched_signed.apk` for `18.6.3`) and confirm custom keyboards open, type, and reopen cleanly. If a Japanese 12-key keyboard is already saved in Studio, re-clone it from stock so its saved JSON picks up the fixed column weights from `StockLayoutImporter`. Remaining open/architectural items: `N01` (`CustomStudioNumberModePrimeKeyboard` overlay XML for muxed layouts), `R03` (DEX stripping/mixed `035` vs `039` formats & hook cache key), `R06` (dual dynamic-key runtimes), and live on-device testing of Korean/Chinese/password-field paths (`res/b_o.xml`). (`R01` hardcoded obfuscated symbols/IDs is resolved by `ResolveGboardSymbols.java` + `RemapDex.java` + `runtime_tokens.json`.)

## 3. Latest Build Verification (`18.8.4` + Material 3 Expressive + Material You)

Built from `base_apks_new.apks` (Gboard `18.8.4.1022711984-beta-arm64-v8a`) with the version-agnostic pipeline and updated Studio UI:

| Artifact | Size (bytes) | Status |
| --- | ---: | --- |
| `gboard_18_8_4_studio_signed.apk` | 95,275,578 | Signed (APK Signature Scheme v3, 1 signer) |
| `gboard_patched_signed.apk` (`18.6.3`) | 93,978,072 | Preserved untouched |
| `dex/studio.dex` | 776,708 | Rebuilt from 25 Java + 4 Smali files |
| `dex/ResolveGboardSymbols.java` | 180,965 | Structural resolver (`305` matched / `2` warn / `0` missing on `18.8.4`; `307/307` on `18.6.3`) |
| `dex/RemapDex.java` | 81,363 | Pure-`dexlib2` DEX remapper (`FF` flattened fields, `R` literals, `S` reflective strings) |
| `dex/PatchImeHooks.java` | 49,810 | Supports `--symbols <symbols.map>` in patch and `--check` modes |
| `glt.py` | 798,856 | Emits `assets/gl_studio/runtime_tokens.json`, integrates resolver + remapper |

### Observed Checks (`gboard_18_8_4_studio_signed.apk`)
- `python3 -m unittest discover -s tests -v`: `15` tests passed (`OK` in `21.997s`, including 14 Python tests + 19 JVM assertions).
- `python3 glt.py patch base_apks_new.apks --check`: exit `0` (`305` matched, `2` informational `WARN`, `0` missing/ambiguous, all hooks `MATCHED`).
- All 6 DEX entries stored uncompressed (`comp=0`) with valid magic, header file size, Adler-32 checksum, and SHA-1:
  - `classes.dex` (`8,139,496` B, `dex\n035`, `12,686` class_defs)
  - `classes2.dex` (`7,678,180` B, `dex\n035`, `14,226` class_defs)
  - `classes3.dex` (`6,963,456` B, `dex\n035`, `14,756` class_defs)
  - `classes4.dex` (`674,876` B, `dex\n035`, `794` class_defs)
  - `classes5.dex` (`776,424` B, `dex\n039`, `631` class_defs; Material You `system_primary_` / `system_accent1_200` / `system_surface_container_low_` strings present, `0` dangling `18.6.3` / `SoftKeyDef$Compose` refs)
  - `classes6.dex` (`57,892` B, `dex\n035`, `3` class_defs: `Laevg;`, `Laexy;`, `JapanesePrimeKeyboard`)
- `assets/gl_studio/runtime_tokens.json` resolved all 8 `18.8.4` IDs (`base_prime_xml_id=0x7f170498`, `popup_rect_attr_id=0x7f04027c`, `popup_bubble_attr_id=0x7f04027e`, `input_area_id=0x7f0b03f7`, `softkey_label_id=0x7f0b05e9`, `default_keytop_layout_id=0x7f0e0763`, `ja_alphabet_icon_id=0x7f080594`).
- `apksigner verify --verbose gboard_18_8_4_studio_signed.apk`: `Verifies`, APK Signature Scheme v3 = `true`, `Number of signers: 1`.
