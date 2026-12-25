# 05. CLI Reference & APK Patching

All commands live in [glt.py](../glt.py). Top-level and `patch` parsers disable flag abbreviations (`allow_abbrev=False`) so typos fail immediately instead of matching unrelated options.

---

## Command Summary

| Command | Purpose |
| :--- | :--- |
| `init` | Generate a starter layout JSON from a built-in template. |
| `preview` | Render a terminal ASCII preview (`BASE^SHIFT` labels and alt pages). |
| `validate` | Check row lengths, weights, `alt_pages` geometry, key `id` uniqueness, and `dynamic_rules`/inline `dynamic` targets. |
| `compile` | Compile layout JSON into Gboard XMLs, body layout, assets, and optional `assets/gl_dynamic/*.json`. |
| `export-json` | Export layout JSON into Gboard's Moshi `KeyboardDef` JSON (`*_moshi.json`). |
| `list-layouts` | Inspect all layouts inside `.apk`, `.apks`, or an unpacked folder. |
| `extract` | Extract targeted layout XMLs, drawables/layouts, styles, and `res/dynamic/*.json` tables (plus `--decompile`). |
| `decompile` | Convert extracted folders, compiled folders, XMLs, `*_moshi.json`, or APKs back to editable JSON. |
| `patch` | Inject one or more layouts into `base.apk`/`base_apks.apks`, theme, align, and sign. |

---

## 1. Authoring Commands (`init`, `preview`, `validate`, `compile`, `export-json`)

### `init`

```bash
python3 glt.py init <name> [--template full_feature_qwerty|programmer_colemak|compact_numpad] [-o output.json]
```
- Default template: `full_feature_qwerty`.
- Default output path: `<variant>.json` in the current directory.

### `preview` & `validate`

```bash
python3 glt.py preview layouts/uk_11_dynamic_keys.json
python3 glt.py validate layouts/uk_11_dynamic_keys.json
```
`validate` exits non-zero if `rows` is empty, any row has fewer than 3 keys, `alt_pages` row/column counts differ from `rows`, key `"id"` values are duplicated or attached to spacers, or `dynamic_rules` / inline key `"dynamic"` specs contain out-of-bounds coordinates, unknown/ambiguous `"target"` names, or empty `keys`/`set` overrides.

### `compile`

```bash
python3 glt.py compile layouts/valesian_hybrid.json -o compiled/valesian_compiled [--bundle-assets]
```
- `--bundle-assets` defaults to `True`, copying `gl_softkey_standard.xml`, `gl_key_bg.xml`, and the 10 `gl_ic_*.xml` drawables into `<outdir>/res/`.
- Writes `assets/gl_dynamic/<variant>.json` automatically when `dynamic_rules` or inline key `"dynamic"` rules are present.

### `export-json`

```bash
python3 glt.py export-json layouts/valesian_hybrid.json [-o compiled/velesian_hybrid_moshi.json]
```

---

## 2. Inspection & Reverse Engineering (`list-layouts`, `extract`, `decompile`)

### `list-layouts`

```bash
python3 glt.py list-layouts <apk_or_apks_or_dir> [--language lang] [--variant var]
```

Examples:

```bash
# List all English (GB) layouts in base_apks.apks
python3 glt.py list-layouts base_apks.apks --language en-GB

# Check injected variants in a patched APK
python3 glt.py list-layouts builds/gboard_uk_dynamic_signed.apk --variant uk_11_dynamic_keys
```

### `extract`

```bash
python3 glt.py extract <apk_or_apks_or_dir> \
  [-l selector]... [--language lang] [--variant var] \
  [--type prime|symbol|digit|all] [--all-matches] [--list] \
  [--decompile] [--device phone] [--keyboard-mode normal] [--number-row] \
  -o <outdir>
```

**Selector syntax (`-l` / `--layout`, repeatable):**
- `<lang>:<variant>` — e.g., `en-US:qwerty`, `ru:russian`, `lzz-XA:laz_latn_dynamic`
- `<lang>:<variant>:<type>` — e.g., `en-US:qwerty:symbol`
- `<variant>` — e.g., `colemak`, `uk_11_dynamic_keys`
- `ime_string_id` — e.g., `ime_english_great_britain`
- `@xml/...` — resource ref

**Condition flags** (used when evaluating `<if>`/`<else>` XML branches):
- `--device` (default `phone`)
- `--keyboard-mode` (default `normal`)
- `--number-row` (sets `number_row=true` and `enable_number_row=true`)

### `decompile`

```bash
python3 glt.py decompile <input_path> \
  [-o output.json] [-l selector]... [--body-layout path_or_ref] \
  [--type prime|symbol|digit|all] [--variant var] [--language lang] \
  [--device phone] [--keyboard-mode normal] [--number-row] \
  [--no-secondary-symbols] [--bottom-switch auto|globe|emoji|none] [--preview]
```

Examples:

```bash
# Decompile an extracted APK layout folder
python3 glt.py decompile extracted/uk_qwerty --type prime -o my_uk.json --preview

# Decompile directly from base_apks.apks without saving intermediate XMLs
python3 glt.py decompile base_apks.apks -l en-US:colemak -o layouts/colemak.json --preview

# Override bottom switch visibility and strip hint digits
python3 glt.py decompile extracted/uk_qwerty --type prime --bottom-switch emoji --no-secondary-symbols -o clean_uk.json

# Decompile an old compiled dir or *_moshi.json export
python3 glt.py decompile compiled/valesian_compiled -o valesian_dec.json
python3 glt.py decompile compiled/velesian_hybrid_moshi.json -o from_moshi.json
```

---

## 3. APK Patching (`patch`)

```bash
python3 glt.py patch <apk_or_apks> \
  [--layout-dir <dir> | --layout-json <file.json>]... \
  [--studio] [--studio-slots N] \
  [--mode swap|add] \
  [--rename-package <package_name>] \
  [--work-dir <dir>] [--fresh] [--apktool] \
  [-o output.apk]
```

### Input Flags
- `--layout-json` (repeatable with `--mode add`): validates and compiles each JSON into `<work_dir>/compiled_layout` before patching (also bundled into `assets/gl_studio/presets/` when `--studio` is enabled).
- `--layout-dir` (repeatable with `--mode add`): uses a folder already built by `compile`.
- `--studio`: injects the on-device GUI Layout Studio (`LayoutStudioActivity`), `StudioFileProvider`, `CustomStudioPrimeKeyboard` runtime engine (`dex/studio.dex`), native theme tokens, role templates, presets, and `stock_index.json` (can be used alone or combined with `--layout-json`/`--layout-dir`). Registers the single unlimited host subtype `gl_studio_prime` (`"Gboard Studio"`), supporting unbounded custom layouts via the in-keyboard Quick-Switch Bar, floating picker, `EditorInfo` auto-rules, and `@gl_studio:*` actions.
- `--studio-slots N`: deprecated compatibility flag (no longer caps or registers extra `gl_studio_slot_*` OS subtypes; unlimited switching is always active).

### Mode Choices (`--mode`)
- `--mode swap` (default when `--studio` is omitted; single layout only): replaces English QWERTY `<keyboard_group>` / `<include>` entries with `<keyboard def="@xml/<base_prime>" type="prime"><merge def="@xml/keyboard_<variant>"/></keyboard>` across matching English IME configs (`ime_english_*.xml` / shared `qwerty` group template), or swaps QWERTY directly to `keyboard_studio_base` if `--studio --mode swap` is used alone.
- `--mode add` (default when `--studio` is passed; supports 1 or more layouts): keeps stock QWERTY intact, registers `@string/gl_variant_<variant>` / `@string/gl_studio_slot_label_1`, inserts `<keyboard_group>` inside target `<ime>` XMLs, and appends `<subtype>` entries when snippet XMLs are present.

### Side-by-Side Package Renaming (`--rename-package`)

```bash
python3 glt.py patch base_apks.apks \
  --layout-json layouts/uk_11_dynamic_keys.json \
  --mode add \
  --rename-package com.custom.inputmethod.latin \
  -o builds/gboard_uk_dynamic_side_by_side.apk
```

Updates manifest `package`, ContentProvider authorities, Phenotype `<configuration-package>`, `STATICMENDELPACKAGENAME`, and DEX dot-package strings so the patched APK installs alongside stock Gboard.

### Multi-Layout Patching Example

```bash
python3 glt.py patch base_apks.apks \
  --layout-json layouts/uk_01_layers_states.json \
  --layout-json layouts/uk_02_popups.json \
  --layout-json layouts/uk_03_gestures.json \
  --layout-json layouts/uk_04_alt_pages_spacer.json \
  --layout-json layouts/uk_05_diacritics.json \
  --layout-json layouts/uk_06_special_keys.json \
  --layout-json layouts/uk_07_weights_labels.json \
  --layout-json layouts/uk_08_responsive_numrow.json \
  --layout-json layouts/uk_09_numpad_basic.json \
  --layout-json layouts/uk_10_custom_keycodes.json \
  --mode add \
  -o builds/gboard_uk_features_signed.apk
```

### Engine Choice: Fast Direct (Default) vs `--apktool`
- **Fast direct engine (default)**: operates in memory on `base.apk` + `split_config.*.apk`, merges `resources.arsc` entries directly, patches DEX instructions in-place, encodes changed AXML (`0x0003`), bundles `dex/dynamic.dex` + `assets/gl_dynamic/*.json`, page-aligns (`zipalign -p 4`), and signs (`apksigner`) in ~25 seconds.
- **`--apktool` (legacy)**: full Apktool decode + `aapt2` rebuild; respects `--work-dir` and `--fresh`. **Not supported** for `dynamic_rules` layouts (`CustomDynamicPrimeKeyboard`).
