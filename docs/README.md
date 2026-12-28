# Gboard Layout Tool Documentation

Documentation for **`glt.py`** — a single-file Python tool (standard library only) for creating, previewing, validating, compiling, extracting, decompiling, and patching custom Gboard keyboard layouts into installable Android APKs.

---

## Documentation Index

| Document | Covers |
| :--- | :--- |
| **[01. Getting Started](01-getting-started.md)** | Prerequisites, end-to-end walkthroughs (`init` -> `patch` -> install), generated XML/asset layout, and editing stock Gboard layouts. |
| **[02. Layout Schema, Geometry & Layers](02-layout-schema.md)** | Top-level JSON fields, language tags, row weights, `spacer` alignment, `SHIFT`/`CAPS`/`ALT` bitmasks, `alt_pages`, and responsive `conditions`. |
| **[03. Keys, Keycodes, Popups & Gestures](03-keys-popups-gestures.md)** | Full key property table, all 22 `special` keys, `STANDARD_KEYCODES`, popups & `splitter`, dotted-circle combining marks (`◌`), flicks, and double-tap actions. |
| **[04. Dynamic Keys (`dynamic_rules` & `dynamic_layout`)](04-dynamic-keys.md)** | Both dynamic systems: custom JSON inline `dynamic` / `dynamic_rules` + `mode_toggle` vs. Gboard's built-in `.pb` `dynamic_layout` (`dynamic_trigger`, `"\u00a0"` labels, `dynamic_samples`). |
| **[05. CLI Reference & APK Patching](05-cli-and-patching.md)** | Every `glt.py` command and flag, layout selectors, fast direct patching vs `--apktool`, `--mode swap` vs `--mode add`, and side-by-side `--rename-package`. |
| **[06. Architecture, XML Grammar & Internals](06-architecture-and-internals.md)** | Gboard metadata classes (`ImeDef`..`ActionDef`), XML grammar & Smali constraints, binary `resources.arsc`/AXML encoding, DEX patching, theming, and [dex/](../dex/). |
| **[07. Examples, Recipes & Troubleshooting](07-examples-and-recipes.md)** | Index of all 15 sample layouts in [layouts/](../layouts/), ready-to-adapt JSON recipes, and common pitfalls/fixes. |
| **[08. In-App Layout Studio (`--studio`)](08-in-app-layout-studio.md)** | On-device GUI keyboard creator/editor, stock APK cloner, live runtime engine (`dex/studio.dex`), unlimited layout switching (`Quick-Switch Bar` + auto-rules), and JSON/XML ZIP export. |
| **[Architecture Map](ARCHITECTURE.md)** | End-to-end build and runtime pipeline (`glt.py` → `dex/build_studio.py` → `PatchImeHooks.java` → `GboardBridge.smali` → `dex/studio_src/`). |
| **[Static Inspection Report](gboard_static_inspection_report.md)** | Baseline reverse-engineering report for `base_apks.apks` (Gboard `18.6.3`), split structure, XML parser, and native `.so` libraries. |

---

## Workspace Layout

- **[glt.py](../glt.py)** — Main CLI (`init`, `preview`, `validate`, `compile`, `export-json`, `list-layouts`, `extract`, `decompile`, `patch` including `--studio`).
- **[base_apks.apks](../base_apks.apks)** — Stock Gboard split APK bundle source (`base.apk` + config splits).
- **[dex/](../dex/)** — Runtime DEX bundles (`dynamic.dex`, `studio.dex`), `build_studio.py`, `SmaliAsm.java`, Smali bridges (`smali/`, `studio_smali/`), compile stubs (`stubs/`), and Studio Java sources (`studio_src/`).
- **[layouts/](../layouts/)** — Example and custom layout JSON definitions (`uk_01`–`uk_12`, `valesian_hybrid.json`, `khyper.json`, `pentascript_chaos.json`).
- **[compiled/](../compiled/)** — Compiled Gboard XMLs + fallback drawables (`valesian_compiled/`, `khyper/`).
- **[extracted/](../extracted/)** — Extracted stock Gboard XMLs, decoded `res/dynamic/*.json` tables, and decompiled JSONs (`bengali/`, `ipa/`, `vai/`, `zh/`).
- **[builds/](../builds/)** — Signed APK outputs (`gboard_uk_features_signed.apk`, `gboard_uk_dynamic_signed.apk`, `gboard_pentascript_erg_signed.apk`) and `.idsig` files.
- **[patcher_workspace/](../patcher_workspace/)** — Working folder for `patch` (`gboard_patch.keystore` persisted across builds; also stores Apktool decode cache when `--apktool` is passed).
- **[reference/](../reference/)** — Decompiled Gboard Java metadata/runtime classes (`java/`) and `layouts-list.txt`.
- **[archive/gboard_layout_tool.py](../archive/gboard_layout_tool.py)** — Legacy Apktool-only script kept for reference.

---

## Quick Workflows

### 1. Build a Custom Layout from Scratch

```bash
# Generate a starter layout
python3 glt.py init my_qwerty --template full_feature_qwerty -o layouts/my_qwerty.json

# Preview in terminal & validate weights/syntax
python3 glt.py preview layouts/my_qwerty.json
python3 glt.py validate layouts/my_qwerty.json

# Compile & patch into a standalone side-by-side Gboard APK
python3 glt.py patch base_apks.apks \
  --layout-json layouts/my_qwerty.json \
  --mode add \
  --rename-package com.custom.inputmethod.latin \
  -o builds/my_qwerty_signed.apk
```

### 2. Modify an Existing Stock Gboard Layout

```bash
# Find the layout selector
python3 glt.py list-layouts base_apks.apks --language en-GB

# Extract & decompile straight to editable JSON
python3 glt.py extract base_apks.apks -l en-GB:qwerty --type prime -o extracted/uk_qwerty --decompile

# Edit extracted/uk_qwerty/decompiled/qwerty.json, then patch
python3 glt.py patch base_apks.apks \
  --layout-json extracted/uk_qwerty/decompiled/qwerty.json \
  --mode add \
  -o builds/uk_qwerty_custom_signed.apk
```

### 3. Build the Dynamic Keys Showcase (`dynamic_rules` + `mode_toggle`)

```bash
python3 glt.py patch base_apks.apks \
  --layout-json layouts/uk_11_dynamic_keys.json \
  --mode add \
  --work-dir patcher_workspace \
  -o builds/gboard_uk_dynamic_signed.apk
```
