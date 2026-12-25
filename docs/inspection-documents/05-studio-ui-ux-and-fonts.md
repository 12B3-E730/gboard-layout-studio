# 05 — Studio UI/UX & Per-Keyboard Custom Fonts

## 1. Native Gboard Theme Integration (`StudioUiTheme.java`)

[StudioUiTheme.java](../../dex/studio_src/com/custom/gboard/ui/StudioUiTheme.java) replaced custom hardcoded styling with Gboard's own Material 3 DayNight theme and live keyboard theme attributes:

- **Surface & accent tokens**: Resolved from `@style/DayNightTheme.NoActionBar` (`0x7f150250`) via `tokens.themedContext(ctx)` and `resolveM3(...)` (`colorSurface`, `colorSurfaceContainerLow`, `colorSurfaceContainerHigh`, `colorSurfaceContainerHighest`, `colorOnSurface`, `colorOnSurfaceVariant`, `colorPrimary`, `colorOnPrimary`, `colorPrimaryContainer`, `colorOnPrimaryContainer`, `colorOutlineVariant`, `colorErrorContainer`, `colorOnErrorContainer`, `colorTertiaryContainer`, `colorOnTertiaryContainer`, `colorSecondaryContainer`, `colorOnSecondaryContainer`, `colorControlHighlight`).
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
| [LayoutStudioActivity.java](../../dex/studio_src/com/custom/gboard/ui/LayoutStudioActivity.java) | Exported activity (`DayNightTheme.NoActionBar`, `configChanges="0x4a0"`, `windowSoftInputMode="0x10"`). Coordinates Home, Guide (`StudioGuideView`), Editor (Canvas + Inspector + Settings), undo/redo stacks, SAF import/export (JSON, Moshi JSON, XML ZIP, custom fonts), stock importer dialog, and `StudioSubtypeMux.syncOnStudioUiOpen`. Entry points to the guide: top-bar `?` (`info`) button, Home overflow menu (`Tutorial`, `Complete Reference`), and Editor overflow menu (`Tutorial & Reference`). |
| [StudioHomeView.java](../../dex/studio_src/com/custom/gboard/ui/StudioHomeView.java) | Two-tab home (`Layouts` / `Auto-Rules`), search bar, `All` / `Active` / `Pinned` filters, conditional diagnostics card (`View Diagnostics`), drag-to-reorder enabled layouts, quick actions (edit, activate, pin, duplicate, delete, export, share, test, bind auto-rule, open IME settings/picker). |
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
