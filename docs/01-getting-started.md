# 01. Getting Started

This guide walks through installing prerequisites, creating your first layout JSON, compiling it into Gboard XMLs, patching `base_apks.apks`, and loading the keyboard on Android.

---

## Prerequisites

- **Python 3**: `glt.py` uses only the Python standard library for JSON validation, XML generation, `resources.arsc` editing, DEX binary patching, and AXML encoding.
- **Android Build Tools** (on `PATH`):
  - `zipalign` — page-aligns DEX and uncompressed files (`zipalign -p 4` / `zipalign -c -p 4`).
  - `apksigner` — signs the APK (v3 scheme) and verifies the signature.
  - `keytool` (JDK) — generates `gboard_patch.keystore` inside `--work-dir` on the first build.
- **Optional Tools**:
  - `apktool` + `aapt2` — only needed if you explicitly pass `--apktool` to `patch`. The default fast patcher modifies `base_apks.apks` in memory without Apktool.
- **Stock Gboard Source**: `base.apk` or split bundle `base_apks.apks`.

---

## Walkthrough 1: From Starter Template to Signed APK

### Step 1: Initialize a Starter JSON

`glt.py init` writes a ready-to-edit layout file and prints an ASCII preview:

```bash
python3 glt.py init my_layout --template full_feature_qwerty -o layouts/my_layout.json
```

Available `--template` presets:
- `full_feature_qwerty` — 4-row English QWERTY with numbers/symbols in `alt_char` + `popup`, Emoji/Clipboard/Voice keys, `slide_up: "CAPS_LOCK"` on Shift, `slide_left: "DELETE_WORD"` on Delete, and tablet scaling.
- `programmer_colemak` — 4-row Colemak-DH with `ESCAPE`, `TAB`, brackets/operators in popups, `ARROW_LEFT`/`ARROW_RIGHT`, and `CLIPBOARD`.
- `compact_numpad` — 4×5 numeric keypad using `LatinNumberKeyboard` (`session_states: "NONE"`).

### Step 2: Inspect and Validate

```bash
# Render terminal grid showing BASE^SHIFT labels
python3 glt.py preview layouts/my_layout.json

# Verify rows, key counts, row weights, and dynamic_rules coordinates
python3 glt.py validate layouts/my_layout.json
```

Example validation output:

```text
  Row 1: 10 keys, Total Weight: 10.00
  Row 2: 9 keys, Total Weight: 9.00
  Row 3: 9 keys, Total Weight: 9.75
  Row 4: 8 keys, Total Weight: 11.25
✓ Layout is valid and ready for compilation.
```

### Step 3: (Optional) Compile Standalone XMLs

If you want to inspect the generated Gboard XML files before patching:

```bash
python3 glt.py compile layouts/my_layout.json -o compiled/my_layout
```

Files written to `compiled/my_layout/`:

```text
compiled/my_layout/
├── keyboard_my_layout.xml                 # <keyboard>, <softkeys>, <key_mapping>, <if>
├── keyboard_group_my_layout.xml           # <keyboard_group> preview wrapper
├── ime_my_layout.xml                      # <ime> wrapper targeting LatinIme
├── method_subtype_snippet.xml             # <subtype> entry used in --mode add
├── assets/gl_dynamic/my_layout.json       # Written only when dynamic_rules is present
└── res/
    ├── layout/
    │   ├── gl_keyboard_body_my_layout.xml # SoftKeyboardView row/weight grid
    │   └── gl_softkey_standard.xml        # Default fallback softkey view
    └── drawable/
        ├── gl_key_bg.xml
        ├── gl_ic_backspace.xml
        ├── gl_ic_clipboard.xml
        ├── gl_ic_emoji.xml
        ├── gl_ic_float_keyboard.xml
        ├── gl_ic_globe.xml
        ├── gl_ic_mic.xml
        ├── gl_ic_one_handed.xml
        ├── gl_ic_return.xml
        ├── gl_ic_settings.xml
        └── gl_ic_shift.xml
```

### Step 4: Patch and Sign the APK

You can pass `--layout-json` directly (`patch` validates and compiles automatically into `<work_dir>/compiled_layout`):

```bash
# Replace English QWERTY directly (--mode swap)
python3 glt.py patch base_apks.apks \
  --layout-json layouts/my_layout.json \
  --mode swap \
  -o builds/gboard_my_layout_signed.apk
```

Or add the layout as a selectable variant alongside Gboard's built-in QWERTY (`--mode add`), plus `--rename-package` to install side-by-side with stock Gboard:

```bash
python3 glt.py patch base_apks.apks \
  --layout-json layouts/my_layout.json \
  --mode add \
  --rename-package com.custom.inputmethod.latin \
  --work-dir patcher_workspace \
  -o builds/gboard_my_layout_signed.apk
```

Under `--mode add`, you can bundle multiple layouts into one APK in a single pass (~25 seconds):

```bash
python3 glt.py patch base_apks.apks \
  --layout-json layouts/uk_01_layers_states.json \
  --layout-json layouts/uk_02_popups.json \
  --layout-json layouts/uk_11_dynamic_keys.json \
  --mode add \
  --work-dir patcher_workspace \
  -o builds/gboard_multi_signed.apk
```

---

## Walkthrough 2: Extract & Edit a Stock Gboard Layout

1. **Discover available layouts**:
   ```bash
   python3 glt.py list-layouts base_apks.apks --language en
   ```
2. **Extract and decompile**:
   ```bash
   python3 glt.py extract base_apks.apks -l en-GB:qwerty --type all -o extracted/uk_qwerty --decompile
   ```
   Or decompile straight from the `.apks` bundle in one step:
   ```bash
   python3 glt.py decompile base_apks.apks -l en-GB:qwerty -o layouts/my_uk_qwerty.json --preview
   ```
3. **Edit `layouts/my_uk_qwerty.json`**, change `"variant"` and `"display_name"` so it doesn't collide if using `--mode add`, and patch:
   ```bash
   python3 glt.py patch base_apks.apks --layout-json layouts/my_uk_qwerty.json --mode add -o builds/uk_custom.apk
   ```

---

## Installing & Enabling on Android

1. **Install the signed APK**:
   ```bash
   adb install -r builds/gboard_my_layout_signed.apk
   ```
   > **Important:** If stock Gboard (`com.google.android.inputmethod.latin`) is preinstalled with Google's release key and you did **not** pass `--rename-package`, Android will reject the install (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Either pass `--rename-package com.custom.inputmethod.latin` for side-by-side install, or uninstall updates on rooted/unbundled setups first.
2. **Enable the IME**:
   - Open **Android Settings -> System -> Keyboard -> On-screen keyboard -> Manage on-screen keyboards** (wording varies by Android skin).
   - Enable the custom Gboard entry.
3. **Select your layout variant**:
   - In `--mode swap`: select the standard English (`en-US` / `en-GB` / etc.) QWERTY layout.
   - In `--mode add`: open **Gboard Settings -> Languages -> Add keyboard**, select the language (`English (UK)`, etc.), enable your variant (`my_layout`, `UK 11: Dynamic Keys`, etc.), then switch to it via the globe key or long-pressing Spacebar.
