# 02 — Runtime Compiler, Controller & Smali Bridge

## 1. `StudioKeyboardController.java`

[StudioKeyboardController.java](../../dex/studio_src/com/custom/gboard/StudioKeyboardController.java) manages per-instance compilation, hot-switching, quick-switch bar attachment, font application, and dynamic rule evaluation.

### Key Caches & Error Recording (`P01`, `P08` Fixes)
- `sCompiledCache`: `IdentityHashMap<KeyboardDef, WeakReference<CompiledRuntime>>` linking the `KeyboardDef` returned by `prepareInitialKeyboardDef` to the instance constructor.
- `sTemplateByDef`: `IdentityHashMap<KeyboardDef, WeakReference<KeyboardDef>>` preserving the uncompiled Gboard template `KeyboardDef` for hot-reloads.
- `sTemplateByVariant`: `HashMap<String, WeakReference<KeyboardDef>>` fallback template map keyed by variant (`gl_studio_prime` or `glstudio_<id>`).
- `pruneWeakMap(...)` clears dead `WeakReference` entries when cache size exceeds `MAX_DEF_CACHE_SIZE` (`32`).
- `recordError(String where, Throwable t)` and `getLastError()` record structured failure summaries across `prepareInitialKeyboardDef`, `beforeActivate`, `afterActivate`, `onBeforeBodyViewAttach`, `applyActiveKeyboardFont`, and `applyKeyboardDefToInstance` while re-throwing `VirtualMachineError`.

### Key Methods
- **`prepareInitialKeyboardDef(ctx, rawFallbackDef, imeDef, keyboardType)`**:
  - Only intercepts `PRIME` keyboards (`isPrimeKeyboardType`).
  - Calls `StudioStore.ensureInitialized(ctx)`, `StudioThemeTokens.get(ctx)`, `StudioUiTheme.captureLiveKeyboardTheme(ctx)`, `resolveInitialSpec(ctx, imeDef)`, and `StudioRuntimeCompiler.compile(ctx, spec, rawFallbackDef, initialViewId)`.
  - Swallows any `Throwable` (logs to tag `GboardStudio`) and returns `rawFallbackDef`.
- **`beforeActivate(editorInfo, payload)`**:
  - Resets `activeMode`, trims live text before cursor via `readLiveTextBeforeCursor`.
  - Checks if `latestRev != loadedRevision`, if the desired layout ID changed (via editor auto-rules or `glstudio_<id>` variant), or if `curActive` has `e == 0 || i == null` (`brokenView`).
  - Recompiles into an alternate view ID (`viewAId` / `viewBId`) and stages `pendingReloadViewId`.
- **`onBeforeBodyViewAttach(skv, viewDef)`**:
  - Resets `fontAppliedForCurrentView = false` and invalidates the rule engine's cached base mapping.
  - Calls `StudioRuntimeCompiler.populateBodyView(ctx, skv, compiled, tokens)`.
  - Calls `removeQuickSwitchBarIfPresent(skv)` (the fast keyboard switching bar was removed after being confirmed broken and calling `StudioUiTheme.captureLiveKeyboardTheme`/`StudioUiTheme.of` inside `onBeforeBodyViewAttach`).
  - Calls `kb.refreshMapperOnAttachedView(skv, compiled.baseMapping, null)` (which updates `Laeok.f` / `Laepz`).
  - Calls `applyActiveKeyboardFont()` (short-circuited when `!StudioFontManager.hasCustomFont(compiled.spec)` and no reset is pending — `P10` fix).
- **`onAfterBodyViewAttach(skv, viewDef)`**: Refreshes live cursor context, applies dynamic rules, reapplies active font, and posts a delayed font resync if custom fonts are configured.
- **`installRuntimeKeyboardDef` / `applyKeyboardDefToInstance`**: Replaces matching body `KeyboardViewDef` slots in `activeKeyboardDef.q` and reflectively writes `AbstractKeyboard.B` to swap the live `KeyboardDef`.
- **`removeQuickSwitchBarIfPresent(skv)`**: Strips any stale `TAG_QUICK_BAR` view from `inputArea` or its parent; `attachQuickSwitchBar(skv)` now delegates to it as a safe cleanup no-op.

## 2. `StudioRuntimeCompiler.java`

[StudioRuntimeCompiler.java](../../dex/studio_src/com/custom/gboard/StudioRuntimeCompiler.java) converts a `LayoutSpec` into a live `CompiledRuntime` (`KeyboardDef`, `KeyMappingDef`, `coordToViewId`, `coordRoles`, `StudioRuleEngine`).

### Compilation Steps (`compile(...)`)
1. Reads `StudioThemeTokens.get(ctx)` and extracts template `SoftKeyDef`s (`enter`, `shiftOff/On/Caps`, `globe`, `rectPopupLayoutId`, plus flick popup layouts) from `tplBodyView`.
2. Evaluates `spec.conditions` against `Configuration` (`device`, `device_size`, `orientation`, `keyboard_mode`).
3. Extracts normalized dynamic rules (`StudioRuleEngine.extractNormalizedRules`).
4. Assigns sequential view IDs (`tokens.getKeyId(keySlot++)` -> `gl_studio_key_0..199`) and key roles (`char`, `dark`, `bottom_key`, `bottom_dark`, `bottom_pill`, `bottom_popup`, `bottom_space`, `bottom_action`). Spacer softkeys use `tokens.getKeyId(199)` when `keySlot < 199`, otherwise `View.generateViewId()` to avoid colliding with slot `199` (`P09` fix).
5. Builds `KeyMappingDef` entries for:
   - Spacers (invisible `gl_studio_key_199`),
   - Special keys (`emitSpecialMappings`, preserving Gboard's stateful `ENTER` action variants and `SHIFT` off/on/caps templates when uncustomized),
   - Character keys (`emitCharWithStateLayers`, handling `BASE`, `SHIFT`, `CAPS_LOCK`, `ALT`, and arbitrary custom states, plus `dynamic_label_layout`, `slide_sensitivity`, `multi_touch`, `popup_timing`, `icon`, and `flick_popup`).
   - Secondary `alt_pages` (`SUB_CATEGORY_2`, etc.).
6. Resolves the target keyboard class:
   - `CustomStudioJapanesePrimeKeyboard` when `spec.keyboardClass` or `fallbackDef.f` contains `"Japanese"`.
   - `CustomStudioNumberModePrimeKeyboard` when `spec.keyboardClass` contains `"NumberMode"`.
   - `CustomStudioPrimeKeyboard` for `LatinPrimeKeyboard` or `CustomStudio*`.
7. Picks `targetBodyLayId`: `tokens.jaBodyLayoutId` (`gl_studio_ja_body`) for Japanese, otherwise `tokens.bodyLayoutId` (`gl_studio_body`).
8. Calls `chooseMotionHandlers(tplBodyView, spec)`:
   - Honors explicit `spec.motionEventHandlers` (filtering `LatinGestureMotionEventHandler` when `spec.gestureTyping == false`).
   - Preserves native tap handlers (`LatinMotionEventHandler`, `JapaneseKeyboardLayoutHandler`, `Pinyin9KeyKeyboardLayoutHandler`, `ZhuyinKeyboardLayoutHandler`, `BasicMotionEventHandler`) from `tplBodyView.j`.
   - Falls back to `BasicMotionEventHandler`.
9. Calls `replaceOrAddBodyViews(...)` and `GboardBridge.buildKeyboardDef(...)`.

### Body View Population (`populateBodyView(...)`)
- Clears `skv.F` (`SparseArray` of softkey views).
- Clears `@id/input_area`.
- If `inputArea.getParent()` is a `LinearLayout`, upper rows go inside `inputArea` and the bottom row goes directly inside `outerLl` (matching stock Gboard layout geometry). Each row is added with explicit `new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1.0f)`, `inputArea.setWeightSum((float) upperRows)`, and (when `outerLl` is vertical) `inputArea` gets `height = 0, weight = upperRows` with `outerLl.setWeightSum(upperRows + 1)` (or `weight = 1.0f` / `weightSum = 1.0f` when there is no bottom row).
- If `inputArea.getParent()` is **not** a `LinearLayout` (e.g. Japanese `MotionLayoutWorkaround`), keeps sibling candidate views untouched, nests all rows (including bottom row) inside `inputArea` with explicit `new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1.0f)`, and calls `inputArea.setWeightSum((float) rowCount)` so 4-row layouts never clip the bottom row due to inherited stock `gl_studio_row_upper.xml` (`style=@0x7f150396`) height/weight attributes.
- Calls `detectBottomRow(rows, spec)` to decide whether the final row should use QWERTY's `gl_studio_row_bottom.xml` and `bottom_*` key styles. It returns `false` for `12key`/`9key`/`10key` variants (by `sourceVariant` or `variant`) and uniform narrow grids (`rows.get(0).size() <= 6` with equal row lengths), preventing Japanese 12-key row 3 from being inflated with QWERTY bottom-row geometry.
- Inflates each `SoftKeyView` from the role-matched `gl_studio_key_*.xml`, sets `lp.width = 0`, `lp.height = ViewGroup.LayoutParams.MATCH_PARENT`, weighted `lp.weight`, and calls `rowView.setWeightSum(weightSum)` on every row. Marks spacers `INVISIBLE`, adds to row, and calls `GboardBridge.attachSoftKeyView(skv, keyView, vid)`.
- Calls `GboardBridge.syncSoftKeyboardRatio(skv)` (`SoftKeyboardView.F()`).

### Numeric Keycode Preservation Fix
In `resolveExplicitKeyCode(String explicitKc)`:
```java
if (t.matches("-?\\d+")) {
    return t;
}
```
Pure numeric strings (such as Mozc 12-keys `keycode="1"` = `SOFT_LEFT`) are no longer accidentally remapped via `STANDARD_KEYCODES` to `KEYCODE_0..9`.

### Flick Cross Popup Label Formatting
`buildFlickCrossPopupLabel(...)` produces the 5-slot space-separated string expected by Gboard's `MultiLabelPopupView`:
```text
<center> <slide_left> <slide_up> <slide_right> <slide_down>
```
Spaces inside individual slot labels are replaced with `\u00A0` (NBSP) so `MultiLabelPopupView` never splits a single label across slots.

## 3. `GboardBridge.smali`

[GboardBridge.smali](../../dex/studio_smali/com/custom/gboard/GboardBridge.smali) isolates all references to Gboard's unnamed-package obfuscated classes:

| Method | Obfuscated Target | Purpose |
| --- | --- | --- |
| `resolveKeyCode` / `keyCodeName` | `Lafrv;->f`, `g` | Keycode string <-> int lookup |
| `parseKeyboardState` / `formatKeyboardState` | `Lafuf;->b`, `c` | Keyboard state mask parsing/formatting |
| `parseActionType` | `Lafqb` | `PRESS`, `LONG_PRESS`, `SLIDE_*`, etc. |
| `parseIntention` | `Lafrt` | `DECODE` (`c`), `COMMIT` (`d`) |
| `parsePopupTiming` | `Lafvt` | `NONE` (`a`), `ON_TOUCH` (`b`), `ON_GESTURE` (`c`) |
| `parseSlideSensitivity` | `Lafvu` | `ABSOLUTE` (`a`), `HIGH` (`b`), `NORMAL` (`c`), `LESS` (`d`), `NO_SLIDE` (`e`) |
| `buildActionDef` | `Lafqf` | Builds `ActionDef` instances |
| `buildSoftKeyDef` | `Lafvo` | Builds `SoftKeyDef` instances |
| `createKeyMappingBuilder` / `addKeyMapping` / `finishKeyMapping` | `Lafse` | Builds `KeyMappingDef` |
| `cloneBodyViewDef` / `buildKeyboardDef` | `KeyboardViewDef`, `KeyboardDef` | Clones view defs and constructs `KeyboardDef` |
| `attachSoftKeyView` | `SoftKeyView.n`, `SoftKeyboardView.H/M/F` | Wires listener, theme, dark/light flags, and registers view in `skv.F` |
| `syncSoftKeyboardRatio` | `SoftKeyboardView.F()` | Applies keyboard height / text-size ratios |
| `getImeExtraString` / `getImeDefClassName` | `ImeDef.r` (`Lafqy`), `0x7f0b02e7` | Unwraps `EditTrackingImeWrapper` to read the real underlying IME class name |
| `getPrimeFirstXmlId` / `clonePrimeKeyboardDefInfo` / `cloneImeDefVariantWithPrime` | `KeyboardSource$Xml` (`Lafud`), `KeyboardDefInfo`, `KeyboardGroupDef`, `Lafrh.a`, `Lafrf` | Unwraps/wraps XML resource IDs in `KeyboardSource$Xml` (fixing the `ClassCastException: Integer cannot be cast to afud` crash), deduplicates overlays, and preserves `KeyboardGroupDef.h` |

## 4. `StudioThemeTokens.java`

[StudioThemeTokens.java](../../dex/studio_src/com/custom/gboard/StudioThemeTokens.java) loads `assets/gl_studio/theme_tokens.json` (generated by `glt.py` from the target APK) and resolves all resource IDs at runtime:
- `keyIds[0..199]`, `defaultBodyViewId`, `viewAId`, `viewBId`, `bodyLayoutId`, `jaBaseXmlId`, `jaBodyLayoutId`
- `flickPopupCrossLayoutId` (fallback `0x7f0e0614`), `flickPopupLabelLayoutId` (fallback `0x7f0e0611`), `flickPopupSlideUpLayoutId` (fallback `0x7f0e0612`)
- `roleKeyLayoutIds`, `specialIcons`, `uiIcons`, `actionIcons`, `uiAttrs`, `kbAttrs`, `uiLayouts`, `uiDrawables`, `dynamicLayouts`
- `resolveDrawable(ctx, ref)`: resolves `@drawable/`, `@attr/`, and `?attr/` tokens (with `themedContext(ctx)` fallback to concrete `uiIcons` when needed).
- `resolveRes(ctx, defType, ref)`: handles `APKTOOL_DUMMYVAL_0x...` hex literals directly as well as `Resources.getIdentifier`.
