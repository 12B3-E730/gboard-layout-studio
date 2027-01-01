# Architecture Overview

This document describes the end-to-end build, patching, and on-device runtime pipeline for **Gboard Layout Studio**.

```mermaid
flowchart LR
    A["Layout JSON\n(layouts/*.json)"] --> B["glt.py\n(validate / compile / patch)"]
    B -->|"assets/gl_dynamic/*.json\n& XML bundle"| C["Patched Gboard APK"]
    D["dex/studio_src/\n+ dex/studio_smali/\n+ dex/stubs/"] --> E["dex/build_studio.py\n(javac + SmaliAsm + d8)"]
    E -->|"dex/studio.dex"| R["dex/RemapDex.java\n(pure dexlib2 remap)"]
    F["Target Gboard\nclasses*.dex"] --> S["dex/ResolveGboardSymbols.java\n(structural symbol resolver)"]
    S -->|"symbols.map"| R
    S -->|"symbols.map"| G["dex/PatchImeHooks.java\n(structural hook scan & patch)"]
    R -->|"remapped classes5.dex\n(+ runtime_tokens.json)"| B
    G -->|"hooks.dex\n(--check or inject)"| B
    B -->|"fast binary patch\n+ zipalign + apksigner"| C
    C --> H["Gboard Runtime\n(ImeDefCache / EntryManager\n/ JapanesePrimeKeyboard)"]
    H <--> I["GboardBridge.smali\n(obfuscated-class adapter)"]
    I <--> J["dex/studio_src/\n(StudioSubtypeMux, StudioRuntimeCompiler,\nStudioRuleEngine, StudioFontManager, UI)"]
```

## 1. CLI & Static Compiler (`glt.py`)

`glt.py` is a standalone Python standard-library CLI handling authoring, validation, extraction, decompilation, compilation, and APK patching:

- **Strict ASCII slug sanitization (`sanitize_ascii_slug`)**: Transliterates common IPA/Latin characters that NFD does not decompose (e.g., `ə→e`, `ß/ẞ→ss`, `ø/Ø→o`, `ł/Ł→l`, `ð/Ð→d`, `þ/Þ→th`, `æ/Æ→ae`, `œ/Œ→oe`, `ŋ/Ŋ→n`, `ɬ→l`, `χ→x`, `ꝗ→q`, `đ/Đ→d`, `ħ/Ħ→h`, `ı→i`, `ʔ/ʕ→""`, `ɣ→g`, `ʃ→sh`, `ʒ→zh`, `θ→th`), applies NFD decomposition, strips combining marks (`Mn`), lowercases, collapses/trims non-`[a-z0-9_]` characters to `_`, and falls back to `"layout"`. Used by `glt.py init` and as the default `variant` in `GboardLayoutCompiler` to match `StudioTextUtils.sanitizeAsciiSlug`.
- **Optional per-layout runtime metadata**:
  - `suppress_autocorrect` (`bool`, default `false`): Per-layout opt-out from English/host autocorrect commits under multiplexed subtypes.
  - `suppress_suggestions` (`bool`, default `false`): Per-layout opt-out from suggestion strip commits.
  - `font_baseline_offset` (`float`, finite percent in `[-20, 20]`, default `0.0`): Vertical baseline shift applied to custom-script/IPA keycap labels during preview and live runtime rendering.
  - `group_tag` (`string`, optional): User grouping/filter tag for organizing layout variants in the Studio Home library.
- **Class / pattern dynamic rule compilation (`dynamic_rules.patterns`)**:
  - Inside `_extract_dynamic_rules_and_targets`, high-level pattern rules compile down to the exact same flat normalized `rules` entries as manual `dynamic_rules.rules` definitions:
    - `append`: Given `triggers`, `append`, optional `target` (defaults to each trigger key), `mode`, `match_case` (default `true`), and `priority`, emits `suffix = t` rules targeting `target` (or `t`) with `press = t + append`, `label = t + append`, and `replace_prefix = true` (plus uppercase trigger/output rules when `match_case` is true).
    - `charmap` (alias `char_map`): Given equal-length non-empty `from`/`to` lists, optional `mode`, `suffix`/`suffixes`, `replace_prefix`, `auto_case` (default `true`), and `priority`, emits one rule per unique `(mode, suffix)` pair mapping every `from[i]` key target to `to[i]` (setting `shift_press`/`shift_label` and expanding uppercase suffix rules when `auto_case` is enabled).
  - The raw `patterns` array is **never** emitted into `assets/gl_dynamic/<variant>.json`; only the flat `rules` array is exported, so `dex/smali/com/custom/gboard/DynamicRuleEngine.smali` requires zero changes.
- **XML & Moshi JSON outputs**: `compile_layout_spec_to_dir` generates `keyboard_<variant>.xml`, `res/layout/gl_keyboard_body_<variant>.xml`, `keyboard_group_<variant>.xml`, `ime_<variant>.xml`, `method_subtype_snippet.xml`, bundled vector/layout assets, and optional `assets/gl_dynamic/<variant>.json`. `GboardLayoutCompiler.export_moshi_json()` exports Gboard's native Moshi JSON structure.
- **APK compatibility dry-run (`glt.py patch <apk|apks> --check`)**: Reads `classes*.dex` from `.apk` or `.apks` (`base.apk`) strictly in memory, runs the read-only signature-bypass/MissingSplits scan (`_patch_dex_code_items_inplace(..., dry_run=True)`), runs `ResolveGboardSymbols --check` to produce a verified `symbols.map`, refreshes `PatchImeHooks.class` if stale, and executes `java ... PatchImeHooks --check --symbols <symbols.map>` inside a self-cleaning temp directory without writing APK outputs or mutating `dex/.hooks_cache/`. Exits `0` only if all required symbols and hooks report `MATCHED`.
- **Version-agnostic runtime tokens (`assets/gl_studio/runtime_tokens.json`)**: During `--studio` patching, `glt.py` resolves target-APK resource IDs dynamically (`base_prime_xml_id`, `base_prime_xml_ref`, `popup_rect_attr_id`, `popup_bubble_attr_id`, `input_area_id`, `softkey_label_id`, `default_keytop_layout_id`, `ja_alphabet_icon_id`) and writes them to `assets/gl_studio/runtime_tokens.json`, keeping `dex/studio.dex` portable across Gboard releases (`18.6.3`, `18.8.4`, and newer).

## 2. Studio Bytecode Build (`dex/build_studio.py`)

`dex/build_studio.py` produces a single `dex/studio.dex` (auto-invoked by `glt.py patch --studio` when missing or stale):

1. Compiles `dex/SmaliAsm.java` if needed (using `apktool.jar`).
2. Compiles compile-time-only stubs in `dex/stubs/` against `StudioHostedKeyboard.java` (`javac --source 8 --target 8`).
3. Compiles `dex/studio_src/` against `android.jar` and the compiled stubs.
4. Packages **only** `studio_src` classes into a temporary JAR (stubs are never shipped in `studio.dex`).
5. Assembles `dex/studio_smali/` (`GboardBridge.smali` and `CustomStudio*PrimeKeyboard.smali`) via `SmaliAsm`.
6. Merges the Java bytecode and assembled Smali DEX into `dex/studio.dex` via `d8 --min-api 29`, failing if output overflows past a single DEX.

## 3. Structural Symbol Resolution, DEX Remapping & IME Hook Patching

To support newer Gboard builds where R8 re-obfuscates classes/fields/methods or flattens inner classes (e.g., `18.6.3` → `18.8.4`), the patch pipeline chains three pure-`dexlib2` Java tools (all compiled on demand by `glt.py` against `apktool.jar`):

1. **`dex/ResolveGboardSymbols.java`**: Scans all target `classes*.dex` files strictly by structural markers (zero hardcoded target obfuscated names) and writes a TSV `symbols.map` containing class (`C`), field (`F`), flattened-field (`FF`, e.g., `SoftKeyDef$Compose` flattened onto `SoftKeyDef` in `18.8.4+`), method (`M`), resource-ID literal (`R`), and reflective field-name string (`S`) mappings. Cached in `dex/.hooks_cache/` unless `--check` is passed.
2. **`dex/RemapDex.java`**: Rewrites a copy of `dex/studio.dex` (and `dynamic.dex`) in place using `DexBuilder` + `MutableMethodImplementation` (handling cyclic renames, array descriptors, inherited overrides, `Signature` annotations, `R` literal rewrites, `getDeclaredField`-scoped `S` string rewrites, and `FF` flattened-field instruction rewrites). Leaves source `dex/studio.dex` untouched, preserves DEX version, and verifies header checksums and class counts.
3. **`dex/PatchImeHooks.java`**: Accepts an optional `--symbols <symbols.map>` flag in both patch and `--check` modes, cross-checks structurally located `ImeDefCache` / `InputMethodEntryManager` classes and `Context` / `initialized` fields against `symbols.map`, disassembles only matching classes, patches them, and emits a compact `hooks.dex` (while `glt.py` strips the original class definitions from their source DEXes):
   - **`ImeDefCache_class` / `ImeDefCache_loadImeDefs`**: Located via `"ImeDefCache.loadImeDefs"`. Verifies `p1` is `Landroid/content/Context;` and locates the `f(Z)` → `Trace.endSection()` anchor to invoke `StudioSubtypeMux.augmentImeDefMap(Context, Map)`.
   - **`InputMethodEntryManager_class`**: Located via `"enableInputMethodEntries is called before initialized"`.
     - **`InputMethodEntryManager_context_field`**: First `android/content/Context` instance field.
     - **`InputMethodEntryManager_variant_label`**: Private `(final)` `(L...;Z)Ljava/lang/CharSequence;` method referencing `KeyboardGroupDef;->e:I`, hooked to call `StudioSubtypeMux.resolveVariantLabelForEntry`.
     - **`InputMethodEntryManager_initialized`**: Non-static method containing `"Notify InputMethodEntryManager initialized"`, hooked right after the unambiguous `iput-boolean` (single match, or resolved expected field) to call `StudioSubtypeMux.onEntryManagerReady`, picking either two bumped locals (`locals + 2 <= 16`) or two dead low registers (`v0..v15`).
   - **`JapanesePrimeKeyboard`**: Un-finals the resolved lifecycle methods (e.g., `cF`/`e`/`eh`/`f`/`m` on `18.6.3`, `cK`/`e`/`ep`/`f`/`m` on `18.8.4`) so `CustomStudioJapanesePrimeKeyboard` can subclass it cleanly.

In `--check` mode (`java -cp ... PatchImeHooks --check [--symbols <symbols.map>] <in_dex_1> ...`), no temp `.smali` files or output DEX are created; each hook prints `HOOK_REPORT <name> <MATCHED|MISSING|AMBIGUOUS|WARN> <detail>`, and the process exits `0` when all required hooks match (`JapanesePrimeKeyboard` emits `WARN` when absent from non-Japanese inputs, or `MISSING` if present with missing/non-final methods).

## 4. Smali Bridge (`dex/studio_smali/com/custom/gboard/GboardBridge.smali`)

`GboardBridge.smali` isolates all references to Gboard's unnamed-package obfuscated classes (such as keycode lookup, state bitmask parsing/formatting, `ActionDef`/`SoftKeyDef`/`KeyMappingDef` construction, and IME subtype registration helpers) behind stable Java-callable static methods. Custom keyboard subclasses (`CustomStudioPrimeKeyboard.smali`, `CustomStudioNumberModePrimeKeyboard.smali`, `CustomStudioJapanesePrimeKeyboard.smali`) delegate lifecycle, key events, and runtime styling back into `StudioKeyboardController`.

## 5. Studio Runtime & Editor (`dex/studio_src/com/custom/gboard/`)

Core runtime and authoring classes:

- **`StudioSubtypeMux`**: Registers unlimited `glstudio_<id>` subtypes dynamically alongside `gl_studio_prime` and resolves human-readable variant labels.
- **`StudioStore` / `StudioJsonCodec` / `StudioValidator` / `StudioXmlExporter` / `StockLayoutImporter`**: Persist, validate, import from stock Gboard XML, and export Studio layout specs.
- **`StudioRuntimeCompiler` & `StudioThemeTokens`**: Compile declarative JSON specs into live Gboard `KeyboardDef`/`SoftKeyDef` objects with active theme tokens and target-build IDs loaded from `assets/gl_studio/runtime_tokens.json`.
- **`StudioRuleEngine` & `StudioTextUtils`**: Evaluate compiled dynamic rules (suffix/mode matching, priority ordering, `auto_case`, `replace_prefix`), diacritic splitting, and ASCII slug sanitization.
- **`StudioFontManager`**: Loads imported `.ttf`/`.otf` fonts and applies per-layout scale and vertical baseline offset (`font_baseline_offset`).
- **`StudioKeyboardController` & `StudioHostedKeyboard`**: Orchestrate active custom keyboards, live rule evaluation, per-layout `suppress_autocorrect` / `suppress_suggestions` behavior, and font rendering hooks.
- **`StudioBackupManager`** *(Studio data safety module)*: Exports and restores `.zip` archives via Android SAF containing saved layout JSONs, custom `.ttf`/`.otf` fonts, per-app auto-rules, Studio preferences, and a versioned `manifest.json`, validating schemas prior to commit.
- **`StudioHistoryStack`** *(Studio editor undo/redo stack)*: Capped snapshot stack (e.g., 50 entries) supporting undo/redo across structural key, row, drag-reorder, bulk edit, dynamic rule, and JSON apply changes.
- **`ui/`**: On-device Studio screens styled with **Material 3 Expressive** geometry/motion and **Material You** wallpaper-derived Dynamic Color (`StudioHomeView`, `LayoutStudioActivity`, `KeyboardCanvasView`, `KeyInspectorSheet`, `LayoutSettingsView`, `StudioDynamicBuilder`, `StudioGuideView`, `StudioUiTheme`). Live keyboard keycap colors continue to follow Gboard's active keyboard theme.

## 6. Tests & Repository Hygiene

- **`tests/test_glt.py`**: Standard `unittest` suite covering `sanitize_ascii_slug`, `validate_layout_spec` (including new optional schema fields and invalid pattern errors), `dynamic_rules.patterns` parity with manual rules, XML bundle compilation (verifying no raw `patterns` leak into `assets/gl_dynamic/<variant>.json`), clean JSON round-trips, Moshi JSON export, and `glt.py init` CLI slug behavior. Run with:
  ```bash
  python3 -m unittest discover -s tests -v
  ```
- **`archive/gboard_layout_tool.py`**: Legacy Apktool-only script superseded by `glt.py`, kept under `archive/` for reference.
