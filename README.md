# Gboard Layout Studio

Create, inspect, validate, compile, and patch custom Gboard keyboard layouts — including an on-device **In-App Layout Studio** (`--studio`) with dynamic keys, 5-way flick popups, per-keyboard custom fonts, stock layout cloning, and automatic subtype multiplexing.

> **Status:** Early / private development. Not yet ready for general public release.

## Important Notice

This repository contains **no** Google Gboard APKs, APKS bundles, extracted resources, decompiled proprietary Java sources, signing keystores, or device logs. You must supply your own Gboard APK/APKS bundle locally when running the patcher.

## Repository Layout

- `glt.py` — Main CLI (Python standard library only): `init`, `preview`, `validate`, `compile`, `export-json`, `list-layouts`, `extract`, `decompile`, and `patch` (including `--studio`).
- `dex/` — Studio & dynamic runtime sources:
  - `dex/build_studio.py` — Builds `dex/studio.dex` (gitignored) from `dex/studio_src/`, `dex/studio_smali/`, and compile-time `dex/stubs/`.
  - `dex/PatchImeHooks.java` — Dynamically locates and patches Gboard IME hook classes across input DEX files.
  - `dex/SmaliAsm.java` — Small Smali assembler wrapper using `apktool.jar`.
  - `dex/studio_src/` — In-app Studio UI, runtime compiler, subtype mux, font manager, rule engine, and stock layout importer.
  - `dex/studio_smali/` — Smali bridge (`GboardBridge.smali`) and custom keyboard subclasses (`CustomStudio*PrimeKeyboard`).
  - `dex/smali/` & `dex/CustomDynamicPrimeKeyboard.java` — Standalone dynamic-key runtime (`dex/dynamic.dex`).
  - `dex/stubs/` — Compile-time-only stubs (never packaged into DEX output).
- `layouts/` — Sample JSON layouts (`uk_01`–`uk_12`, `khyper.json`, `valesian_hybrid.json`, `pentascript_chaos.json`), plus additional examples under `layouts/examples/`.
- `docs/` — User guides, schema docs, engineering inspection docs, and planning notes:
  - [docs/README.md](docs/README.md) — Tool and layout schema documentation index.
  - [docs/inspection-documents/README.md](docs/inspection-documents/README.md) — Deep-dive architecture, hook contracts, bug fixes, and verification notes.
  - `docs/notes/` — Design and troubleshooting notes (`Dynamic Keys UX Redesign.md`, `Gboard Studio UI_UX Recommendations.md`, `Gboard Studio Implementation Problems (Unified Agent Reference).md`).
- `gboard_layout_tool.py` — Legacy Apktool-only script kept for reference.

## Prerequisites

- Python 3.8+ (standard library only for `glt.py`)
- JDK (`javac`, `java`)
- Android SDK (`android.jar`, `d8`, `zipalign`, `apksigner`)
- `apktool.jar` (for Smali assembly and optional `--apktool` patching mode)

> Tool discovery checks environment variables first (`ANDROID_HOME`, `ANDROID_SDK_ROOT`, `ANDROID_JAR`, `D8_BIN`, `APKTOOL_JAR`), then `PATH`, `sys.prefix`, and standard OS SDK/apktool install paths.

## Quick Start

```bash
# 1. Build Studio DEX (also auto-triggered by glt.py --studio if missing/stale)
python3 dex/build_studio.py

# 2. Validate or preview a layout JSON
python3 glt.py validate layouts/uk_01_layers_states.json
python3 glt.py preview layouts/uk_01_layers_states.json

# 3. Patch your own Gboard APK/APKS bundle with In-App Studio enabled
python3 glt.py patch path/to/gboard.apks --studio -o gboard_patched_signed.apk
```

See [docs/01-getting-started.md](docs/01-getting-started.md) and [docs/08-in-app-layout-studio.md](docs/08-in-app-layout-studio.md) for detailed guides.

## Public Release Checklist

Before switching this repository from **Private** to **Public**:

- [ ] Choose and add a `LICENSE` file.
- [x] Replace Termux-specific default tool paths in `glt.py` and `dex/build_studio.py` with cross-platform env/PATH discovery.
- [x] Organize root example JSONs into `layouts/examples/` and planning notes into `docs/notes/`.
- [ ] Confirm core on-device issues (Japanese 12-key parity, Korean `10 key` selectability, CJK/password-field behavior) are resolved and documented.
- [ ] Re-audit git history for any accidentally committed binaries, keys, or personal data.
