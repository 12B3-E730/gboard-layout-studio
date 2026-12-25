# 08. In-App Layout Studio (`--studio`)

**Gboard Layout Studio** embeds a complete GUI keyboard designer, live runtime compiler (`CustomStudioPrimeKeyboard`), stock APK decompiler/cloner (`StockLayoutImporter`), and JSON/XML exporter directly inside the patched Gboard APK (`dex/studio.dex`). You can create, edit, clone, test, import, export, and hot-reload layouts directly on-device without rebuilding the APK.

---

## 1. Quick Start & Patching Modes

Build an APK with Gboard Studio bundled cleanly via [glt.py](../glt.py):

```bash
# Recommended: side-by-side install preserving stock QWERTY (--mode add is default with --studio)
# Registers single Gboard Studio subtype host (`gl_studio_prime`) backing unlimited layouts
python3 glt.py patch base_apks.apks \
  --studio \
  --rename-package com.custom.studio.latin \
  -o builds/gboard_studio_signed.apk

# Bundle --studio alongside static/dynamic --layout-json layouts (also seeded as presets)
python3 glt.py patch base_apks.apks \
  --studio \
  --layout-json layouts/examples/ex_dynamic.json \
  --rename-package com.custom.studio.latin \
  -o builds/gboard_studio_combo.apk

# Replace primary QWERTY directly with Gboard Studio active layout
python3 glt.py patch base_apks.apks --studio --mode swap -o builds/gboard_studio_swap.apk
```

> **Notes:**
> - `--studio` requires the default fast direct patcher (`--apktool` is not supported with `--studio`).
> - `--studio-slots` is **deprecated**: Studio registers `gl_studio_prime` as the base host subtype and dynamically multiplexes every simultaneously activated layout into live `glstudio_<studioId>` Gboard subtypes (`StudioSubtypeMux` in `classes6.dex`), in addition to switching inside the keyboard (`Quick-Switch Bar`, `Quick Picker`, `EditorInfo` auto-rules, and `@gl_studio:*` actions).

---

## 2. Launching & Switching Layouts on Device

Once installed and enabled in **Android Settings -> System -> Keyboard -> On-screen keyboard**:

1. **Launcher Icon (`Gboard Studio`)**: Taps directly into `com.custom.gboard.ui.LayoutStudioActivity` (`MAIN` + `LAUNCHER`, `@android:style/Theme.DeviceDefault.NoActionBar` + safe runtime fallback, independent of Gboard's stock `@bool/show_launcher_icon`).
2. **Gboard Dynamic App Shortcuts (`ShortcutManager` + `res/xml/gl_studio_shortcuts.xml`)**: Long-press the launcher icon for **Layout Studio** plus dynamic shortcuts (`switch_layout_id`) generated from pinned and recently used layouts.
3. **Opening `.json` Files**: Tap `.json` / `.glt.json` files from any file manager via the `ACTION_VIEW` intent filter to import directly into Studio.
4. **Simultaneous Multi-Layout Activation & Switching (`Gboard Subtype Mux` + `Quick-Switch Bar` & `Auto-Rules`)**:
   - **Activate Multiple Layouts at Once**: Toggle `Activate` / `✓ Active` on any number of saved layouts in `StudioHomeView` (no fixed slot cap). All activated layouts appear together as enabled Gboard languages/layouts in Android/Gboard Settings, Globe, and Spacebar switcher (`glstudio_<studioId>` with exact mixed-case `display_name` labels) AND in the keyboard switcher.
   - **Docked Quick-Switch Bar** (`always` / `pinned` / `hidden`): sits above `@id/input_area` inside the keyboard with `✎` (open Studio), `☰ All (N)`, horizontal `✓ Active` + `★` pinned layout chips (unbounded count), and `✕` hide toggle.
   - **Editor Auto-Switch Rules** (`auto_rules`): automatically load any layout matching `pkg:<appPackage>`, `type:number`, `type:phone`, `type:email`, or `type:uri` when an editor activates (`beforeActivate`).
5. **In-Keyboard Studio Commands**: Assign a key press, gesture (e.g. `long_press`), or `studio_action` to:
   - `@gl_studio:open` — launches `LayoutStudioActivity` focused on the active layout
   - `@gl_studio:picker` — opens the floating unlimited chooser (`Active (N)` / `All` / `★ Pinned` / `Recent`, inline `ON`/`OFF` activation toggle, Prev/Next, Bar toggle, per-row `★` pin & `✎` edit)
   - `@gl_studio:next` / `@gl_studio:prev` — cycles forward/backward across activated / pinned layouts (or all layouts when only one is active)
   - `@gl_studio:bar` — cycles the docked Quick-Switch Bar visibility mode (`always` <-> `hidden` / `pinned`)
   - `@gl_studio:switch:<studioId_or_variant>` — switches directly to any saved layout live

---

## 3. Studio UI Capabilities (`dex/studio_src/.../ui/`)

- **[StudioHomeView.java](../dex/studio_src/com/custom/gboard/ui/StudioHomeView.java)**: Manage unlimited saved layouts, toggle multi-layout activation (`Activate` / `✓ Active`), `Use Now`, `Primary`, inspect validation badges (`[PRIMARY]`, `[ACTIVE]`), toggle `★` Quick-Switch Bar pinning, configure the Quick-Switch Bar mode (`always` / `pinned` / `hidden`), view the **Activated Together** strip, bind **Auto-Switch Rules** (`pkg:` / `type:`), duplicate, delete, create from starters (`+ QWERTY Starter`, `+ Numpad Starter`, `+ Blank Grid`), import `.json` via SAF / clipboard, or clone any stock APK keyboard.
- **[KeyboardCanvasView.java](../dex/studio_src/com/custom/gboard/ui/KeyboardCanvasView.java)**: Interactive proportional WYSIWYG grid across `BASE`, `SHIFT`, `CAPS`, `ALT`, and custom `SUB_CATEGORY_*` sub-pages, plus:
  - Row tools (`+ Row`, `+ Key`, Quick-Fill row from typed text, reorder/move/duplicate/delete rows)
  - Two-tap cross-row **Swap Keys** mode and **Multi-Select Batch Edit** (weight, `uppercase_popup`, clear popups, delete)
  - Collapsible **Dynamic Rule & Mode Preview Simulator** evaluating `StudioRuleEngine` overrides live on canvas tiles
- **[KeyInspectorSheet.java](../dex/studio_src/com/custom/gboard/ui/KeyInspectorSheet.java)**: 4-tab property inspector covering every key feature:
  1. **Basic & Action**: all 22 `SPECIAL_CONFIGS`, `spacer`, explicit `id`, `weight`, quick combining diacritics (`◌`) & symbols drawer, `char`, `label`, `@drawable/gl_ic_*` icon presets, `STANDARD_KEYCODES`, `intention` (`DECODE`/`COMMIT`), `mode_toggle`, and `studio_action`.
  2. **Shift / Caps / Alt**: `shift_char`, `caps_char`, `alt_char`, auto-uppercase helper (`ß -> ẞ`), `uppercase_popup` override, `shift_popup` / `caps_popup`, and full `states.*` layer editor.
  3. **Popups & Gestures**: visual popup chip editor, bulk comma/space editor, `popup_keycode` / `popup_intention`, and all 8 gesture slots (`long_press`, `slide_up`, `slide_down`, `slide_left`, `slide_right`, `double_tap`, `down`, `up`).
  4. **Dynamic Key**: inline `after` suffix & `modes` trigger editor (`auto_case`, `priority`, `press`, `label`, `shift_press`, `popups`), `dynamic_highlight`, `dynamic_trigger`, and `dynamic_samples`.
- **[LayoutSettingsView.java](../dex/studio_src/com/custom/gboard/ui/LayoutSettingsView.java)**: Layout metadata (`display_name`, `variant`, `language`, `candidate_text_size_ratio`, `gesture_typing`, `uppercase_popup`, `dynamic_layout`, `keyevent_interpreter`, `pk_language_tag`, `pk_layout_type`), 64-bit state bitmask fields (`initial_states`, `session_states`, `persistent_states`), global `dynamic_rules` manager, responsive `conditions`, Raw JSON editor, and live `StudioValidator` diagnostics.
- **[LayoutStudioActivity.java](../dex/studio_src/com/custom/gboard/ui/LayoutStudioActivity.java)**: Coordinates Undo/Redo (40 snapshots), `Save & Live` instant IME slot binding + hot-reload, collapsible **Live Keyboard Test Sandbox** with telemetry from `StudioKeyboardController.LiveEventObserver`, Stock Importer search dialog, SAF `.json` / `.zip` export, and `StudioFileProvider` sharing.

---

## 4. Import & Export Formats

- **Built-In Stock Cloner (`StockLayoutImporter`)**: `glt.py --studio` indexes stock Gboard IMEs into `assets/gl_studio/stock_index.json` (`def` + `merges` XML resource chains). At runtime, `GboardBridge.loadStockKeyboardDefChain` invokes Gboard's own XML `KeyboardDef` loader (`Lafsw`), walks row weights in `bodyViewDef.e` (including nested `<include>`/`<merge>` hierarchies), and reconstructs an editable `LayoutSpec`.
- **Clean JSON Import/Export (`StudioJsonCodec`)**: Full parity with desktop `glt.py` schema (`rows`, `states`, `shift_popup`, `caps_popup`, `dynamic`, `dynamic_rules`, `alt_pages`, `conditions`), stripped of internal Studio fields on clean export.
- **Full Android XML + Assets ZIP (`StudioXmlExporter`)**: Exports `<variant>.json`, `<variant>.studio.json`, `res/xml/keyboard_<variant>.xml`, `res/layout/gl_keyboard_body_<variant>.xml`, `res/xml/keyboard_group_<variant>.xml`, `res/xml/ime_<lang>_<variant>.xml`, `res/xml/method_subtype_snippet.xml`, and `assets/gl_dynamic/<variant>.json` via SAF `ACTION_CREATE_DOCUMENT`.

---

## 5. Runtime Architecture (`dex/studio_src/`, `dex/studio_smali/`)

Because `LatinIME`, `SettingsActivity`, and `LayoutStudioActivity` run inside the same default process, **Studio edits take effect without Binder IPC**:

1. `StudioStore` persists unlimited saved layouts and `index.json` (`active_layout_id`, `enabled_ids`, `pinned_ids`, `recent_ids`, `auto_rules`, `quick_bar_mode`, `studio_user_active`, `pending_subtype_sync`, `mux_schema_version`, and monotonic `revision`, migrating any legacy `slot_bindings`) under `files/gl_studio/` with CE/DE storage fallback.
2. `glt.py --studio` emits `<keyboard class="com.custom.gboard.CustomStudioPrimeKeyboard" ...>` without an `id` attribute (since Gboard's `KeyboardDef` parser `Afsw.g` rejects unknown `id` attributes on `<keyboard>` with `XmlPullParserException`), a canonical no-id primary `<view type="body" layout="@layout/gl_studio_body">` (resolving to default Gboard body view ID `0x7f0b0213`) plus ping-pong views (`@id/gl_studio_view_a`, `@id/gl_studio_view_b`), explicit `@id/input_area` + themed `rect_popup_layout` attributes, reserves `@id/gl_studio_key_0..199`, sentinel templates, role `SoftKeyView` templates (`res/layout/gl_studio_key_<role>.xml`), and `assets/gl_studio/theme_tokens.json` in `resources.arsc`.
3. `CustomStudioPrimeKeyboard` (Smali bridge subclassing `LatinPrimeKeyboard`) calls `StudioKeyboardController.prepareInitialKeyboardDef` before `super.<init>`, compiling the subtype/active layout's `LayoutSpec` via `StudioRuntimeCompiler` -> `GboardBridge` into live `KeyboardDef`, `KeyboardViewDef`, `KeyMappingDef`, `SoftKeyDef`, and `ActionDef` objects populated across both the canonical default body view (`Keyboard.cs(Lafuu.b)` / `0x7f0b0213`) and the target ping-pong view ID; `populateBodyView` attaches every dynamic `SoftKeyView` and runs `GboardBridge.syncSoftKeyboardRatio` (`SoftKeyboardView.F()`) so key scaling applies to dynamically added rows.
4. `PatchImeHooks.java` relocates and hooks Gboard's IME definition loader (`Laecp;`) and entry manager (`Laefh;`) into `classes6.dex`, forwarding to `StudioSubtypeMux` (`augmentImeDefMap`, `resolveVariantLabelForEntry`, `onEntryManagerReady`, `syncOnStudioUiOpen`, `syncEnabledSubtypes`) and `GboardBridge` (`getEntryLangTag` reading full BCP-47 `Lajru.n`, `isEntryManagerReady`, `clearImeDefCache`) so every layout in `enabled_ids` is synced once `Laefh.t` is ready (and persisted via `pending_subtype_sync` across pre-init edits or launcher opens) as an independent selectable Gboard subtype (`glstudio_<studioId>`).
5. On subsequent `beforeActivate(EditorInfo)` / `afterActivate` calls or live `@gl_studio:*` switches, `StudioKeyboardController` resolves explicit `glstudio_<id>` subtypes or `EditorInfo` auto-rules (`resolveForEditor`) and `revision` changes, recompiles into the alternate ping-pong body view ID (`gl_studio_view_a` <-> `gl_studio_view_b`), preserves canonical `0x7f0b0213` validity, swaps `AbstractKeyboard.B` + `KeyboardDef.q`, and calls `reloadBodyViewDef(nextViewId)` (`Keyboard.am(Lafuu.b, viewId)`).
6. Note that metadata stubs under [dex/stubs/](../dex/stubs/) initialize `final` fields in constructors rather than inline constants so `javac` never constant-folds Gboard metadata field reads into literals. Rebuilding `dex/studio.dex` standalone (also triggered automatically by `glt.py --studio` whenever Java/Smali/stub sources are newer):

```bash
python3 dex/build_studio.py
```
