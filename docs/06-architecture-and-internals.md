# 06. Architecture, XML Grammar & Internals

Technical reference covering Gboard's metadata model, XML parser constraints, `glt.py` binary patching pipeline, and the `dex/` dynamic keyboard runtime (verified against Gboard `18.6.3` in [base_apks.apks](../base_apks.apks)). For native `.so` analysis and startup providers, see [gboard_static_inspection_report.md](gboard_static_inspection_report.md).

---

## 1. Gboard Metadata Object Hierarchy

Gboard models layouts under `com.google.android.libraries.inputmethod.metadata`:

```mermaid
classDiagram
    class ImeDef {
        +String stringId
        +String className
        +String language
        +KeyboardGroupDef i
    }
    class KeyboardGroupDef {
        +String d
        +String h
        +Map~String, KeyboardSource~ sources
    }
    class KeyboardDef {
        +String f
        +long initialStates
        +long persistentStates
        +long sessionStates
        +KeyboardViewDef[] keyboardViewDefs
    }
    class KeyboardViewDef {
        +afuu c
        +int b
        +int e
        +KeyMappingDef i
    }
    class SoftKeyDef {
        +int g
        +int h
        +asrk i
        +asrk j
        +int[] k
    }
    class ActionDef {
        +afqb f
        +asrk g
        +asrk q
        +int[] r
    }

    ImeDef *-- KeyboardGroupDef
    KeyboardGroupDef *-- KeyboardDef
    KeyboardDef *-- KeyboardViewDef
    KeyboardViewDef *-- SoftKeyDef
    SoftKeyDef *-- ActionDef
```

Key verified mappings in Gboard `18.6.3`:
- **`KeyboardGroupDef`** (`ImeDef.i`): `.d` = `variant`, `.h` = `dynamic_layout`.
- **`KeyboardDef`** (built by `afsw` via streaming pull-parser runner `amzi`): `.f` = keyboard controller class name (`"class"` attribute; overridden sequentially across `<merge def="@xml/...">`).
- **Keyboard Instantiation (`aemn.a`)**: Checks Hilt factory (`aemo`), falls back cleanly to reflection via `ajtf.D(context.getClassLoader(), aemq.class, keyboardDef.f, ...)` calling the 5-argument constructor `(Context, aemr, KeyboardDef, ImeDef, afuk)`.
- **`KeyboardViewDef`**: `.b` = view ID, `.c` = `afuu` (`afuu.b` = `BODY`), `.e` = Android layout resource ID, `.i` = base `KeyMappingDef` (`c`: `SparseArray<afwj>`).
- **`SoftKeyDef`** (built by `afvo`): `.i` = `asrk<ActionDef>`, `.j` = `asrk<CharSequence>` labels, `.k` = `int[]` label location view IDs.
- **`ActionDef`** (built by `afqf`): `.f` = `afqb` (`a=PRESS`, `b=LONG_PRESS`, `c..f=SLIDE_*`, `g=DOUBLE_TAP`), `.g` = `asrk<afru>` key datas, `.q` = `asrk<String>` popup labels, `.r` = `int[]` popup icon IDs.
- **`afru` (`KeyData`)**: `.d` = int keyCode (`-10043` = `ALPHABET`, `-10009` = `PLAIN_TEXT`, `67` = `DEL`, `62` = `SPACE`, `66` = `ENTER`, `-10133` = `DELETE_WORD`, `-10020` = `CLEAR_ALL`), `.e` = `afrt` intention (`c=DECODE`, `d=COMMIT`), `.f` = `Object` data.
- **View Updates (`aeok` / `aepz`)**: `aeok.i(KeyMappingDef)` assigns an overlay `KeyMappingDef` onto `aepz.d` (`SoftKeyViewsMapper`) and refreshes changed `SoftKeyView` widgets via `SoftKeyboardView.K(...)`.

---

## 2. Gboard XML Layout Grammar & Smali Constraints

Example compiled `KeyboardDef` XML structure:

```xml
<?xml version="1.0" encoding="utf-8"?>
<framework>
  <keyboard class="com.google.android.apps.inputmethod.latin.keyboard.LatinPrimeKeyboard"
            initial_states="LOCK_KEYBOARD"
            session_states="CAPS_LOCK"
            candidate_text_size_ratio="1.0">
    <view type="body" layout="@layout/gl_keyboard_body_example">
      <softkeys>
        <softkey_list splitter=",">
          <softkey id="@id/gl_sk_0_0"
                   layout="@layout/APKTOOL_DUMMYVAL_0x7f0e075e"
                   popup_timing="ON_TOUCH">
            <action type="PRESS" keycode="ALPHABET" data="я" intention="DECODE" popup_label="я"/>
            <action type="LONG_PRESS" keycode="PLAIN_TEXT"
                    data="1,ꙗ" intention="COMMIT" popup_label="1,ꙗ"
                    popup_layout="@attr/APKTOOL_DUMMYVAL_0x7f04027c"/>
            <label location="@id/APKTOOL_DUMMYVAL_0x7f0b05e2" value="я"/>
          </softkey>
        </softkey_list>
      </softkeys>
      <key_mapping>
        <mapping view_id="@id/gl_key_0_0" key_id="@id/gl_sk_0_0"/>
      </key_mapping>
      <key_mapping state="SHIFT,CAPS">
        <mapping view_id="@id/gl_key_0_0" key_id="@id/gl_sk_0_0_shift"/>
      </key_mapping>
    </view>
  </keyboard>
</framework>
```

Critical parser contracts:
1. **`splitter` placement (`afwb.smali`)**: Read on `<softkey_list>` and `<unicode_range>`, **not** on `<softkeys>`. Putting `splitter` only on `<softkeys>` causes `data="1,2"` to be treated as one literal key.
2. **Popup timing (`afvo.smali`)**: Defaults to `ON_GESTURE` (`afvt.c`), so character keys with long-press popups require `popup_timing="ON_TOUCH"`.
3. **Preserving gesture typing (`LatinPrimeKeyboard` merge)**: Do not override `motion_event_handler` on `<view type="body">` for prime keyboards; merging onto base prime XML (`0x7f170493`) preserves `LatinMotionEventHandler`, `LatinPreemptiveDecodeHandler`, `LatinGestureMotionEventHandler` (which queries `@id/input_area`), `ScrubDeleteMotionEventHandler`, and `LatinKeyboardLayoutHandler`.
4. **Instant switches (`?123`, `SUB_CATEGORY`)**: Require `action_on_down="true"` and `disable_lift_to_tap="true"` (matching `SWITCH_TO_NON_PRIME_KEYBOARD` in stock Gboard XMLs).

---

## 3. How `glt.py` Works Internally

### A. Resource Reader & Extractor (`ApkResourceReader`, `GboardXmlResolver`, `GboardLayoutExtractor`)
- **Pure-Python `resources.arsc` & AXML reader**: Decodes UTF-8/UTF-16 string pools (`_decode_strpool_chunk`), `FLAG_SPARSE`/`FLAG_OFFSET16` tables, specificity-scored configs, style parent chains, and binary XML attributes. Maps stripped `0_resource_name_obfuscated` names to `@type/APKTOOL_DUMMYVAL_0x...`.
- **Conditional XML evaluation**: Resolves `{param}` placeholders, `<framework>`/`<include>` attribute scoping, `<if>`/`<else_if>`/`<else>` with `<any_of>`/`<all_of>`/`<none_of>`/`<cond>`, `<softkey_template>` `$var=default$`, `<unicode_range>`, `<merge>`, and `<merge_key_mapping>`.
- **ELF `.pb` dynamic table decoder**: Parses ELF relocations (`APS2` `SHT_ANDROID_RELA`, `SHT_RELA`, `.relr.dyn`) inside `libintegrated_shared_object.so` to extract embedded `dynamic_keys_*.pb` and `dynamic_rules_*.pb` tables into `res/dynamic/<id>.json`.

### B. Decompiler (`GboardLayoutDecompiler`)
- Expands `<include>` body layouts, flattens nested horizontal containers, resolves `ExpandedChildLinearLayout` weights, extracts per-row normalized weights and `spacer` slots, reconstructs `alt_pages` (`SUB_CATEGORY_*`/`PAGE_*`), separates dotted circles into `label`/`popup_labels`, omits redundant auto-uppercased shifted popups while preserving custom `shift_popup`/`caps_popup` lists (`_build_softkey_key_dict`), and attaches `dynamic_samples` for `dynamic_layout` keyboards.

### C. Direct In-Memory Patcher (`GboardPatcher.run_fast`)
1. **Split merging**: Reads `base.apk` and config splits (such as `split_config.xhdpi.apk`), merging split assets and `resources.arsc` entries so split-only drawables resolve cleanly.
2. **DEX bytecode patching**: Scans `classes*.dex` in-place via `_patch_dex_code_items_inplace` (updating Adler32 + SHA-1 checksums) to bypass `GoogleSignatureVerifier`, `SignatureUtils`, `GoogleCertificates`, startup cert `run()` checks, and `PlayCoreMissingSplitsActivity`.
3. **Manifest & package rename**: Strips `isSplitRequired` / `requiredSplitTypes` / `splitTypes` / split metadata; `--rename-package` rewrites manifest package, all 10 `ContentProvider` authorities, Phenotype `<configuration-package>`, `STATICMENDELPACKAGENAME`, and DEX dot-package strings.
4. **Native theme matching (`apply_native_keyboard_theming`)**: Discovers stock theme styles/layouts via `android:tag` (`.keyboard-body-area`, `.keytop*`, `.label.text-size-qwerty`, `.label.dynamic.text-size-qwerty`, `.label.for-function-key*`, `.icon.for-function-key*`) and applies stock icons, Shift states, `IME_ACTION_*` Enter pills, `@id/gl_sk_dyn_*` dynamic highlight slots, and `MaterialRectangularPopupView` popups (`@layout/gl_popup_rect_placeholder` rewritten to Gboard's native popup layout in `_inject_popup_layout_text`).
5. **Resource & AXML encoding (`_extend_resources_arsc`, `_encode_axml_bytes`, `_RawApkZipWriter`)**: Allocates new `@id`/`@string`/`@xml`/`@layout`/`@drawable` IDs directly in `resources.arsc`, encodes modified XMLs to binary AXML (`0x0003`), stages `assets/` files (`compress=True`), bundles [dex/dynamic.dex](../dex/dynamic.dex) uncompressed (`compress=False`) as `classes<N+1>.dex` when needed, copies untouched APK entries raw, and runs `zipalign -p 4` + `apksigner`.

---

## 4. Custom Dynamic DEX Runtime (`dex/`)

Located under [dex/](../dex/):
- [CustomDynamicPrimeKeyboard.java](../dex/CustomDynamicPrimeKeyboard.java) (Java reference)
- [dex/smali/com/custom/gboard/](../dex/smali/com/custom/gboard/) (`CustomDynamicPrimeKeyboard.smali`, `DynamicRuleEngine.smali`, `DynamicRule.smali`, `DynamicKeyOverride.smali`)
- [SmaliAsm.java](../dex/SmaliAsm.java) (API 21 Smali -> DEX assembler built on `apktool.jar`'s `SmaliMod` + `DexBuilder`)
- [dynamic.dex](../dex/dynamic.dex) (prebuilt DEX, `12,240` bytes)

Runtime flow:
1. `CustomDynamicPrimeKeyboard` subclasses `LatinPrimeKeyboard` and loads `assets/gl_dynamic/<variant>.json` via `DynamicRuleEngine(context, variant)`.
2. Overrides `e(EditorInfo, Object)`, `eh(SoftKeyboardView, KeyboardViewDef)`, `ei(int, int, int, int)`, `f()`, and `m(acjd)`.
3. Intercepts `-10067` (`UPDATE_DYNAMIC_KEYS`) and `@gl_mode:<name>` `mode_toggle` keys **before** `super.m(acjd)`, reads live editor text via delegate `A.B().n(0)` (`readLiveContext`, with `InputConnection.getTextBeforeCursor` fallback), refreshes attached views cleanly even on empty context, resolves target view IDs across renamed packages (`context.getPackageName()` then `"com.google.android.inputmethod.latin"` fallback plus `view_id`), auto-uppercases shifted labels/popups via `smartUpper` (`ß -> ẞ`), handles empty base label slots (`Lafvo.i(0, label)`), checks bitmasked `SHIFT`/`CAPS` states (`0x1L` / `0x20000000000L`), and synthesizes `SHIFT`/`CAPS` `aeok.i(...)` overlays via `jlu` (`afvo` / `afqf` / `afse`).

---

## 5. In-App Studio DEX (`dex/studio.dex`, `dex/studio_src/`, `dex/studio_smali/`)

When `--studio` (or `CustomStudioPrimeKeyboard`) is used, `GboardPatcher.run_fast` sequentially stacks `dex/dynamic.dex` (if needed) and `dex/studio.dex` (built/refreshed via [dex/build_studio.py](../dex/build_studio.py)) as uncompressed `classes{N}.dex` entries:

- **[dex/stubs/](../dex/stubs/)** (compile-time only, stripped from `studio.dex`): stub declarations matching Gboard metadata, `SoftKeyView`, `SoftKeyboardView`, `AbstractKeyboard`, `Keyboard`, `LatinPrimeKeyboard`, `GboardBridge`, and `CustomStudioPrimeKeyboard`.
- **[dex/studio_smali/](../dex/studio_smali/)**: `GboardBridge.smali` (constructs/reads unnamed-package `afqf`/`afvo`/`afse`/`afsw`/`afrv`/`afuf` builders & calls `Lafsw` chains for stock cloning) and `CustomStudioPrimeKeyboard.smali` (bridges `KeyboardDef` prep, body `SoftKeyboardView` population, mapper refresh, state/selection hooks, and event interception to `StudioKeyboardController`).
- **[dex/studio_src/com/custom/gboard/](../dex/studio_src/com/custom/gboard/)**: `StudioRuntimeCompiler`, `StudioKeyboardController`, `StudioRuleEngine`, `StudioStore`, `StudioJsonCodec`, `StudioValidator`, `StudioThemeTokens`, `StudioTextUtils`, `StockLayoutImporter`, `StudioXmlExporter`, `StudioFileProvider`, and [ui/](../dex/studio_src/com/custom/gboard/ui/) (`LayoutStudioActivity`, `StudioHomeView`, `KeyboardCanvasView`, `KeyInspectorSheet`, `LayoutSettingsView`, `StudioUiTheme`). See [08. In-App Layout Studio](08-in-app-layout-studio.md) for full details.
