# 04 — CJK, Japanese, Cherokee & 5-Way Flick Fixes

This document captures the round-trip, runtime hosting, and flick-popup changes implemented across [glt.py](../../glt.py), [PatchImeHooks.java](../../dex/PatchImeHooks.java), [StudioRuntimeCompiler.java](../../dex/studio_src/com/custom/gboard/StudioRuntimeCompiler.java), [StudioLayoutModel.java](../../dex/studio_src/com/custom/gboard/StudioLayoutModel.java), [StudioJsonCodec.java](../../dex/studio_src/com/custom/gboard/StudioJsonCodec.java), [StockLayoutImporter.java](../../dex/studio_src/com/custom/gboard/StockLayoutImporter.java), and [StudioXmlExporter.java](../../dex/studio_src/com/custom/gboard/StudioXmlExporter.java).

## 1. Preserving Motion Event Handlers & Class Hierarchy

### Problem
Decompiling and recompiling CJK/Japanese/Korean/Cherokee keyboards previously dropped:
- View-level `<motion_event_handler>` declarations and `override="motion_event_handler"`.
- `NumberMode` handler preservation (`preserve_base_handlers` only checked `"PrimeKeyboard"`).
- `EditTrackingImeWrapper` unwrapping when determining the real IME class name (`SimpleJapaneseIme`, etc.).
- `KeyboardGroupDef.h` (dropped as `null` in `GboardBridge.cloneImeDefVariantWithPrime`).

### Fixes
1. **`glt.py` (`GboardLayoutDecompiler.process_view_node`)**:
   - Tracks `handlers` and `override_handlers` per view state.
   - Records `<motion_event_handler class="..." preference_key="..." reverse_preference="..."/>` entries.
   - Records reverse gestures for `UNDO`, `REDO`, `DPAD_LEFT`, `DPAD_RIGHT`, `DPAD_UP`, `DPAD_DOWN`, `DPAD_CENTER`.
2. **`glt.py` (`GboardLayoutCompiler`)**:
   - Updates `preserve_base_handlers = ("PrimeKeyboard" in self.keyboard_class) or ("NumberMode" in self.keyboard_class)`.
   - Re-emits explicit `self.motion_event_handlers` with `override="motion_event_handler"` when requested.
3. **`glt.py` (`_build_group_for_target_ime`)**:
   - Adds `_inline_kbg_includes()` so `<keyboard_group>` templates whose `<keyboard type="prime">` lives behind an `<include>` (non-a11y) are resolved and merged cleanly.
   - Simplifies prime `<merge>` insertion to always append `<merge def="@xml/<custom_kb>"/>` on `<keyboard type="prime">`.
4. **`GboardBridge.smali`**:
   - Adds `getImeExtraString(ImeDef, int)` and updates `getImeDefClassName(ImeDef)` to unwrap `EditTrackingImeWrapper` via `0x7f0b02e7`.
   - Preserves `KeyboardGroupDef.h` in `cloneImeDefVariantWithPrime`.
5. **`PatchImeHooks.java` & `CustomStudioJapanesePrimeKeyboard.smali`**:
   - Un-finals `JapanesePrimeKeyboard.{cF,e,eh,f,m}` in `classes6.dex`.
   - Subclasses `JapanesePrimeKeyboard` directly instead of forcing `LatinPrimeKeyboard`.
6. **`CustomStudioNumberModePrimeKeyboard.smali`**:
   - Subclasses `CustomStudioPrimeKeyboard` and overrides `cQ(JJ)I` for 9-key/number-mode state handling.
7. **`StudioSubtypeMux.java`**:
   - Strictly separates `chr` vs `chr-XG` and isolates `zh-XD`.
   - Avoids cross-wiring split-exclusive CJK variants (`godan`, `japanese_12keys_toggleflick`, `japanese_qwerty`, `50keys`, `korean_10key`, `korean_single_vowel`, `korean_two_bulsik`, `9key`, `wubi`).

## 2. Japanese Mozc Studio Body & Base XML

### Discovery (`glt.py` `_discover_native_theme_tokens_fast`)
Scans the target APK for:
- `SimpleJapaneseIme`'s prime keyboard `popup` attr, header layout/softkeys/mapping, and body `JapaneseKeyboardLayoutHandler` include.
- The `SoftKeyboardView` layout containing `MotionLayoutWorkaround` + `MonolithicCandidatesRecyclerView` (`CandidatesRecyclerView`), extracting `skv_style`, `motion_id`, `motion_style`, `motion_scene`, `motion_scene_attr_rid`, and `cand_layout`.

### Generation (`glt.py`)
- **`res/layout/gl_studio_ja_body.xml` (`0x7f0e083b`)**: Hosts `MotionLayoutWorkaround` containing the native candidate layout and `@id/input_area`.
- **`res/xml/keyboard_studio_ja_base.xml` (`0x7f17124e`)**: Declares `class="com.custom.gboard.CustomStudioJapanesePrimeKeyboard"`, preserves the native Japanese header view and `body_handlers`, and reuses the Studio template softkeys and key mappings pointing at `@layout/gl_studio_ja_body`.
- **`theme_tokens.json`**: Exports `ja_base_xml` and `ja_body_layout`.

### Runtime Handling
- `StudioRuntimeCompiler.populateBodyView` detects non-`LinearLayout` parents (`MotionLayoutWorkaround`) and places all rows (including the bottom row) inside `@id/input_area` without removing sibling candidate views.
- The broken fast keyboard switching bar was removed (`StudioKeyboardController.removeQuickSwitchBarIfPresent(skv)`).

### Japanese 12-Key & Multi-Column Sizing Fixes
Japanese 12-key (`ja-JP:japanese_12keys_toggleflick`, `res/vIT.xml`) uses a 3-column horizontal `LinearLayout` (`res/VA-.xml`) where the left and right columns (`res/kxO.xml`, `res/EAM.xml`) inherit `layout_weight="200"` from `style="0x7f15039f"`, while the middle column (`res/1SV.xml`) specifies `android:layout_weight="600"` inline. To keep cloned and rendered layouts properly proportioned:
- **[StockLayoutImporter.java](../../dex/studio_src/com/custom/gboard/StockLayoutImporter.java)**:
  - `resolveStyleMeta`: Uses `ta.peekValue(2)` to resolve `TYPE_FLOAT`, `TYPE_INT_*`, and `TYPE_REFERENCE` for `android.R.attr.layout_weight` before falling back to `ta.getFloat(2, -1.0f)`.
  - `parseXmlToNodeTree` (`<include>` branch): Extracts `incWeight` and propagates it onto included root/merged child nodes.
  - `collectContainerRows` (`multiRowCols >= 2` branch): Guards against mixed weight scales when a sibling column's `layout_weight` falls back to a small value (`<= 2.0f`) alongside explicit large weights (`>= 20.0f` like `600f`), inferring a proportional fallback column weight (`avgLarge`-based) instead of collapsing outer columns.
  - `buildWeightedColRows` (replacing `extractDirectVerticalChildWeights`): Preserves `visibility="gone"` children's weights in the vertical `totH`/`acc` sum when computing row `midFrac` positions. This fixes `res/kxO.xml` (Japanese 12-key left column), where child #3 is `visibility="gone"` (`layout_weight=250`): skipping it previously shifted `◀` from `midFrac=0.375` (row 1, `た な は`) to `midFrac=0.50` (row 2, `ま や ら`).
- **[StudioRuntimeCompiler.java](../../dex/studio_src/com/custom/gboard/StudioRuntimeCompiler.java)**:
  - `detectBottomRow(rows, spec)` returns `false` for `12key`/`9key`/`10key`/`50keys`/`godan`/`single_vowel`/`wubi`/`zhuyin` variants and uniform narrow grids (`rows.get(0).size() <= 6` with equal row lengths), preventing row 3 from adopting `gl_studio_row_bottom.xml` and `bottom_*` styles.
  - `populateKeyboardView` enforces explicit `LinearLayout.LayoutParams(MATCH_PARENT, 0, 1.0f)` on every row and matching `setWeightSum(...)` on `inputArea` / `outerLl` so all 4 rows fit cleanly inside the keyboard height.
  - `populateRowKeys` sets `lp.height = ViewGroup.LayoutParams.MATCH_PARENT` and explicitly calls `rowView.setWeightSum(weightSum)`.

## 3. Lossless Key / Layer Metadata Round-Trip

Extended `StudioLayoutModel.java` (and `StudioJsonCodec.java`, `StudioRuntimeCompiler.java`, `StockLayoutImporter.java`, `glt.py`, `StudioXmlExporter.java`) with:
- **`GestureMeta.popupLayout`**: Per-gesture popup layout override.
- **`MotionHandlerSpec`**: `className`, `preferenceKey`, `reversePreference`.
- **`KeySpec`**: `shiftLabel`, `shiftKeycode`, `shiftIntention`, `capsLabel`, `capsKeycode`, `capsIntention`, `slideSensitivity`, `popupTiming`, `multiTouch`, `flickPopup`, `flickCenterLabel`.
- **`LayoutSpec`**: `overrideMotionHandlers`, `motionEventHandlers`, `extraValues`.
- **Decompiler extraction (`glt.py`)**: Preserves `slide_sensitivity`, `multi_touch`, `popup_timing`, command `icon`, `data`, explicit shifted/caps `label`/`keycode`/`intention`/`data`, and prevents `shift_label` from inheriting stale base labels when `s_char == char_val`.
- **Numeric keycode preservation**: `StudioRuntimeCompiler.resolveExplicitKeyCode` keeps pure numeric strings (e.g. Mozc `keycode="1"`) unchanged instead of mapping them to `KEYCODE_0..9`.

## 4. 5-Way Cross Flick Popups (Custom Keyboards & Round-Trip)

Gboard's Japanese 5-way flick uses three native popup layouts discovered dynamically by `glt.py`:

| Token | Resource Name | Fallback ID | Role |
| --- | --- | --- | --- |
| `flick_popup_cross_layout` | `@layout/popup_bubble_ja_support` | `0x7f0e0614` | `MultiLabelPopupView` cross shown on `PRESS` |
| `flick_popup_label_layout` | `@layout/popup_bubble_ja_label_large` | `0x7f0e0611` | Large popup shown on `SLIDE_LEFT` / `SLIDE_RIGHT` / `SLIDE_DOWN` |
| `flick_popup_slideup_layout` | `@layout/popup_bubble_ja_label_large_slideup` | `0x7f0e0612` | Large slide-up popup shown on `SLIDE_UP` |

### How It Works
- **In `glt.py` (`emit_char_softkey` & `_inject_popup_layout_text`)**:
  - When `flick_popup=True`, formats `PRESS` `popup_label` as `"<center> <left> <up> <right> <down>"` (with spaces inside labels converted to `\u00A0`), sets `PRESS` `popup_layout` to `gl_popup_ja_cross_placeholder`, sets `SLIDE_UP` `popup_layout` to `gl_popup_ja_slideup_placeholder`, and sets `SLIDE_LEFT/RIGHT/DOWN` to `gl_popup_ja_label_placeholder`.
  - `_inject_popup_layout_text` replaces all three placeholders with the discovered APK resource refs.
  - Defaults `popup_timing` to `ON_TOUCH` and `multi_touch` to `false` for flick keys.
- **In `StudioRuntimeCompiler.java`**:
  - `buildFlickCrossPopupLabel(...)` generates the exact same 5-slot NBSP-sanitized label string.
  - `buildCharSoftKeyDef(...)` assigns `flickPopupCrossLayoutId` to `PRESS`.
  - `buildGestureAction(...)` assigns `flickPopupSlideUpLayoutId` to `SLIDE_UP` and `flickPopupLabelLayoutId` to `SLIDE_LEFT`/`SLIDE_RIGHT`/`SLIDE_DOWN` (unless overridden by `gm.popupLayout`).
- **In `KeyInspectorSheet.java`**:
  - Provides a **5-Way Flick Quick Fill** cross dialog configuring center label override and all 4 directions in one step, automatically enabling `flickPopup = true`, `popupTiming = "ON_TOUCH"`, and `multiTouch = false`, plus a **Clear Cross** action.
