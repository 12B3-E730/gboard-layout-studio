# 06 — Dynamic Keys & Rule Engine

## 1. Architecture Overview

Two dynamic-key runtimes exist in the repository:
1. **Studio runtime (`classes5.dex`)**: [StudioRuleEngine.java](../../dex/studio_src/com/custom/gboard/StudioRuleEngine.java) driven by [StudioKeyboardController.java](../../dex/studio_src/com/custom/gboard/StudioKeyboardController.java) over any `StudioHostedKeyboard`. Rules are compiled directly from `LayoutSpec`.
2. **Standalone static-patch runtime (`dex/dynamic.dex`)**: [CustomDynamicPrimeKeyboard.java](../../dex/CustomDynamicPrimeKeyboard.java) (Java reference for `dex/smali/`) loading `assets/gl_dynamic/<variant>.json` and applying overlays via `aeok.i(...)`.

## 2. Rule Model (`StudioRuleEngine.java`)

### Extracted Configuration (`ExtractedRules`)
- `resetOnSpace` (default `true`)
- `resetOnEnter` (default `true`)
- `clearModeOnType` (default `true`)
- `rules`: list of `CompiledRule` (`whenMode`, `suffix`, `suffixRegex`, `compiledSuffixPattern`, `priority`, `autoCase`, `seq`, `keys`)
- `targetCoords`, `popupCoords`, `multiPopupCoords` (`"r,c"` sets used by `StudioRuntimeCompiler` to choose `dynamic_label_layout` and seed popup flags)

### Key Override (`RuleKeyOverride`)
- Targets keys by `(row, col)` / `viewId` / `viewName` (`gl_key_<r>_<c>` or `<r>,<c>`).
- Supports `press`, `label`, `shiftPress`, `shiftLabel`, `popups`, `popupLabels`, `shiftPopups`, `shiftPopupLabels`, and `replacePrefix`.
- `uppercaseCopy()` derives uppercase shifted variants using `StudioTextUtils.smartUpper(...)` and `uppercasePopupArray(...)` (preserving `@`/`?` refs, `http(s)://` URLs, and domain strings like `.com`).

### Context & Mode Tracking
- `isTextInputKey(keyCode, data)` ignores modifier/navigation/delete keys, `@gl_studio:`, `@gl_mode:`, `@gl_replace:` commands, and Gboard command keycodes (`SWITCH_KEYBOARD`, `SWITCH_TO_NON_PRIME_KEYBOARD`, `SWITCH_TO_NEXT_LANGUAGE`, `SHOW_SYSTEM_IME_PICKER`, `LAUNCH_VOICE_IME`, `LAUNCH_PREFERENCE_ACTIVITY`, `SWITCH_TO_ONE_HANDED_MODE`, `SWITCH_SUB_CATEGORY`).
- `advanceContext(current, keyCode, data, resetOnSpace, resetOnEnter)` handles `DEL` (`67`), `DELETE_WORD` (`-10133`), `CLEAR_ALL` (`-10020`), `SPACE` (`62`), `ENTER` (`66`), and normal text input, capping the rolling buffer at 64 chars.
- `StudioKeyboardController` synchronizes live context from `InputConnection.getTextBeforeCursor(64, 0)` on activation, `onAfterBodyViewAttach`, and `onContextSelectionChanged(start, end)`, ensuring dynamic labels reflect deletions and cursor jumps accurately.

### Rule Matching & Overlay Application
- `matchCompiledRule(rule, mode, context, matchedOut)` checks `whenMode` equality, `suffix` (`context.endsWith(...)`), and optional compiled regex (`suffixRegex`).
- When a rule matches, `StudioRuleEngine` builds an overlay `KeyMappingDef` from `cachedBaseMapping` and applies it through `StudioHostedKeyboard.applyDynamicOverlay(KeyMappingDef)` -> `Laeok.i(KeyMappingDef)`.
- Invalidating the base mapping (`invalidateBaseMapping()`) on `onBeforeBodyViewAttach` ensures stale overlays never overwrite freshly attached views or labels.
- In `StudioKeyboardController.preHandleEvent`:
  - `-10067` is consumed as a no-op guard.
  - `@gl_studio:<cmd>` dispatches Studio actions (`open`, cycle, picker, toggle quick bar, switch layout).
  - `@gl_mode:<name>` toggles `activeMode` and immediately re-runs `applyDynamicState()`.

## 3. Text & Diacritic Handling (`StudioTextUtils.java`)

[StudioTextUtils.java](../../dex/studio_src/com/custom/gboard/StudioTextUtils.java) ensures combining marks and non-ASCII scripts round-trip cleanly:
- `smartUpper(s)`: Preserves `@`/`?` resource tokens and converts `ß` -> `ẞ` (`\u1e9e`).
- `uppercasePopupItem(s)`: Skips uppercasing for resource refs, URLs, and domain popups.
- `isCombiningMark(cp)` / `isPureCombiningDiacritic(s)` / `isAllLetters(s)`.
- `splitDiacriticCharAndLabel(rawChar, explicitLabel)`: Separates dotted-circle display placeholders (`◌`, `\u25cc`) from committed combining codepoints; automatically adds `\u25cc` (or `\u25cc...\u25cc` for double-width combining marks `\u0361`, `\u035c`) to visual labels when no explicit label is provided.
- `SPLITTERS = {",", ";", "|", "/", "~", "§"}` for safe popup list delimiter selection.
