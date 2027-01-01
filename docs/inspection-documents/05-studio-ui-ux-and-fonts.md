# 05 — Studio UI/UX & Per-Keyboard Custom Fonts

## 1. Material 3 Expressive & Material You Dynamic Color (`StudioUiTheme.java`)

[StudioUiTheme.java](../../dex/studio_src/com/custom/gboard/ui/StudioUiTheme.java) styles the Studio UI with **Material 3 Expressive** shapes/typography/motion and **Android Material You** wallpaper-derived Dynamic Color (falling back cleanly to Gboard's Material 3 DayNight theme on Android 10–11), while keeping live keyboard keycap colors tied to Gboard's active keyboard theme:

- **Dynamic Color hierarchy (`dynamicColorActive`)**:
  - **Android 14+ (API 34+):** Resolves semantic roles directly via `android.R.color.system_*_{light|dark}` (`system_primary_*`, `system_on_primary_*`, `system_primary_container_*`, `system_surface_*`, `system_surface_container_{lowest,low,high,highest}_*`, `system_secondary_*`, `system_tertiary_*`, `system_error_container_*`, `system_outline_variant_*`).
  - **Android 12–13 (API 31–33):** Falls back per-role to wallpaper-derived tonal palette stops (`system_accent1_*`, `system_accent2_*`, `system_accent3_*`, `system_neutral1_*`, `system_neutral2_*`).
  - **Android 10–11 (API 29–30):** Falls back to Gboard's `@style/DayNightTheme.NoActionBar` tokens via `resolveM3(...)` (`colorSurface*`, `colorOnSurface*`, `colorPrimary*`, `colorSecondary*`, `colorTertiary*`, `colorOutlineVariant`, `colorErrorContainer`, `colorControlHighlight`).
- **Material 3 Expressive styling**:
  - Borderless `24dp` tonal cards, `30dp` rounded bottom sheets with slide-up animation and tinted translucent window nav bars, `24dp` overflow menus, full-pill buttons/chips/badges/search/snackbar, and connected `24dp` outer / `8dp` inner segmented tabs.
  - API 28+ weighted typography (`expressiveTypeface` `500`/`600`/`700`, `applyHeadline`, `applyTitle`, `applyLabel`), emphasized curve (`PathInterpolator(0.2f, 0f, 0f, 1f)`), spring press feedback (`OvershootInterpolator(1.05f)`), and animated `0°↔180°` chevrons.
- **Themed controls & system bars**:
  - `rippleOverlay` and `showSnackbar` derive neutral hues from the active Material You palette instead of fixed grays.
  - When `dynamicColorActive` is true, `createSwitch` renders a `52dp × 32dp` M3 pill `Switch` tinted with `accent` / `onAccent` / `bgSurfaceHighest` / `textSecondary` (bypassing Gboard's static-blue `material_switch` layout); `styleSeekBar(SeekBar)` tints `LayoutSettingsView` sliders with `accent` / `bgSurfaceHighest`.
  - `LayoutStudioActivity.applySystemBarsColor()` syncs the status bar to the top bar (`bgPage` on Home, `bgSurface` in Editor/Guide), the navigation bar to `bgPage`, and light/dark system bar icons via `WindowInsetsController` (API 30+) or legacy decor flags (API 29).
- **Live keyboard theme sampling (`P11` fix)**:
  - `captureLiveKeyboardTheme(Context kbCtx)` is called during `StudioKeyboardController.prepareInitialKeyboardDef` and guarded by `sSampledDark` / `sSampledLight` flags so drawable bitmap sampling runs **once** per light/dark mode per process.
  - When a live IME `Context` exposes `kb_key_char`, `StudioUiTheme` samples drawable colors (`kb_bg`, `kb_key_char`, `kb_key_dark`, `kb_key_action`) via a 24×24 bitmap and resolves text colors (`kb_char_text`, `kb_func_text`), persisting them with `StudioStore.saveKeyboardThemeColors(...)` so the Studio Activity matches the user's active keyboard theme even when the IME isn't open.
- **Native drawable & icon cloning**:
  - `cloneKbDrawable(fallbackCtx, kbAttrKey)` and `cloneUiDrawable(ctx, key)` reuse Gboard's own drawable assets with `.getConstantState().newDrawable(...).mutate()`.
  - `StudioThemeTokens.loadUiDrawable(ctx, keyOrRef, tintColor)` loads Gboard vector icons (`shift`, `backspace`, `globe`, `tune`, `palette`, `add`, `edit`, `close`, `delete`, `pin`, `unpin`, `copy`, `more`, `undo`, `redo`, `settings`, `emoji`, `voice`, `clipboard`, `one_handed`, `float_keyboard`, `tab`, `enter`, arrows) with legacy `@drawable/gl_ic_*` alias mapping.
- **In-app dialogs & snackbars**: Replaced system toasts/selection prompts for layout deletion, creation, import, and feedback with themed `dialog(...)` builders and snackbar host (`TAG_SNACKBAR_HOST`).

## 2. Studio UI Structure (`dex/studio_src/com/custom/gboard/ui/`)

| Class | Role |
| --- | --- |
| [LayoutStudioActivity.java](../../dex/studio_src/com/custom/gboard/ui/LayoutStudioActivity.java) | Exported activity (`DayNightTheme.NoActionBar`, `configChanges="0x4a0"`, `windowSoftInputMode="0x10"`). Coordinates Home, Guide (`StudioGuideView`), Editor (Canvas + Inspector + Settings), `StudioHistoryStack` undo/redo, SAF import/export (JSON, Moshi JSON, XML ZIP, full backup/restore `.zip`, custom fonts), stock importer dialog, system bar theming (`applySystemBarsColor`), and `StudioSubtypeMux.syncOnStudioUiOpen`. |
| [StudioHomeView.java](../../dex/studio_src/com/custom/gboard/ui/StudioHomeView.java) | Two-tab home (`Layouts` / `Auto-Rules`) with connected segmented bar, `28dp` search pill, FAB-style `+ New` pill, variant grouping (`Group Variants`), `24dp` tonal layout/group cards, `40dp` circular badges, uniform `42dp` full-pill `Edit` + `Test`/`Use Now` row, `All` / `Active` / `Pinned` filters, inline auto-rules editing, and conditional diagnostics card (`View Diagnostics`). |
| [StudioGuideView.java](../../dex/studio_src/com/custom/gboard/ui/StudioGuideView.java) | In-app interactive **Tutorial** (6-step walkthrough with progress pills, `Previous`/`Mark Done`/`Next`, quick actions for Input Settings, Keyboard Switcher, and Close, persisted in `SharedPreferences("gl_studio_prefs")` under `guide_tutorial_step` and `guide_tutorial_done_mask`) and live searchable, category-filterable **Reference** (collapsible cards covering `Layout`, `Keys`, `Special`, `Dynamic`, `Flick`, `Fonts`, `CJK`, and `Diagnostics`). Reuses `StudioUiTheme` Material 3 DayNight components with zero custom assets. |
| [KeyboardCanvasView.java](../../dex/studio_src/com/custom/gboard/ui/KeyboardCanvasView.java) | Interactive board preview with layer tabs (`BASE`, `SHIFT`, `CAPS`, `ALT`, `SUB_CATEGORY_*`), swap mode, batch-selection mode, collapsible mini-strip, dynamic rule simulator (mode/context/shift), and debug overlay toggle. |
| [KeyInspectorSheet.java](../../dex/studio_src/com/custom/gboard/ui/KeyInspectorSheet.java) | Expandable key inspector with live keycap tile, prev/next navigation, move/reorder, duplicate/delete, sub-tabs (`General`, `States`, `Popups`, `Dynamic`), and **5-Way Flick Quick Fill** cross dialog. |
| [LayoutSettingsView.java](../../dex/studio_src/com/custom/gboard/ui/LayoutSettingsView.java) | Three modes: `Settings` (display name, variant, internal name, language tag + preset pills, candidate text ratio, custom font picker/scale), `Dynamic` (rule editor), and `JSON` (raw editor). |
| [StudioDynamicBuilder.java](../../dex/studio_src/com/custom/gboard/ui/StudioDynamicBuilder.java) | Shared dynamic-rule adapter, preset generator, bulk parser, and rapid board mapper supporting `r,c`, `gl_key_r_c`, and `rN:cM` target syntax. |

## 3. Per-Keyboard Custom Fonts (`StudioFontManager.java`)

[StudioFontManager.java](../../dex/studio_src/com/custom/gboard/StudioFontManager.java) implements per-layout custom font support (`.ttf`, `.otf`, `.ttc`) plus built-in presets:

- **Built-in presets**: `""` (Gboard Default), `"@sans"` (`Typeface.SANS_SERIF`), `"@serif"` (`Typeface.SERIF`), `"@mono"` (`Typeface.MONOSPACE`).
- **Scale clamping**: `clampScale(float)` restricts `fontScale` to `[0.5f, 2.0f]` (default `1.0f`).
- **SAF Import (`importFontFromUri`)**:
  - Streams into a temp file under `<filesDir>/gl_studio/fonts/`, enforcing a `30 MB` max (`MAX_FONT_BYTES`).
  - Validates magic bytes in `validateFontHeader`: accepts TrueType (`0x00010000`), OpenType (`OTTO`), Apple (`true`, `typ1`), and TrueType Collection (`ttcf`); explicitly rejects `wOFF` / `wOF2` web fonts with a clear error message.
  - Verifies parseability via `Typeface.createFromFile(tmp)`.
  - Deduplicates against existing imported fonts via `SHA-256` hash + file length.
  - Sanitizes filenames (`sanitizeBasename`) and caches loaded `Typeface`s keyed by `path#length#lastModified`.
- **Live Keyboard Application (`applyToKeyboardView`)**:
  - Uses `WeakHashMap`s (`sModifiedTextViews`, `sTextSizeState`, `sKeyboardPolicies`, `sHierarchyWatchers`) to avoid memory leaks.
  - Applies typeface and scale to every `TextView` under `@id/input_area` (and sibling rows, skipping `TAG_QUICK_BAR`).
  - Attaches a `ViewGroup.OnHierarchyChangeListener` to each `SoftKeyView` so dynamically re-inflated or recycled key label views immediately receive the layout's font policy.
  - Triggered from `StudioKeyboardController.afterActivate`, `onBeforeBodyViewAttach`, `onAfterBodyViewAttach` (plus a delayed `mainHandler.post` resync when `hasCustomFont` is true), `onStateChanged` (only when `StudioFontManager.hasCustomFont(compiled.spec)` is true — `P10` fix), and `hotSwitchLayout`. `applyActiveKeyboardFont()` short-circuits when `!hasCustom && !fontAppliedForCurrentView`.
