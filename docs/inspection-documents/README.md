# Gboard Studio — Inspection & Engineering Documentation

This folder documents the exact architecture, patching pipeline, runtime hooks, compiler/bridge contracts, UI/UX systems, bug fixes, and verification results for patched Gboard APKs built via [glt.py](../../glt.py) (`--studio`), including the version-agnostic `18.8.4` build (`gboard_18_8_4_studio_signed.apk`) and the preserved `18.6.3` build (`gboard_patched_signed.apk`).

## Document Index

| Document | Scope |
| --- | --- |
| [01-dex-injection-and-ime-hooks.md](01-dex-injection-and-ime-hooks.md) | `build_studio.py`, `ResolveGboardSymbols.java`, `RemapDex.java`, `PatchImeHooks.java` (`--symbols`), `_build_studio_ime_hooks` / `_strip_dex_classes_fast`, `StudioHostedKeyboard`, `CustomStudio*` subclasses, `JapanesePrimeKeyboard` un-finaling, multi-DEX layout |
| [02-runtime-compiler-and-bridge.md](02-runtime-compiler-and-bridge.md) | `StudioRuntimeCompiler.java`, `GboardBridge.smali`, `StudioThemeTokens.java`, `StudioKeyboardController.java`, `SoftKeyboardView` / `SoftKeyView` population, motion handler preservation, Japanese `MotionLayoutWorkaround` hosting |
| [03-subtype-mux-and-storage.md](03-subtype-mux-and-storage.md) | `StudioSubtypeMux.java`, `StudioStore.java`, `MUX_SCHEMA_VERSION = 4`, language routing (`en-*`, `ja-JP`, `zh-CN`, `zh-XD`, `ko`, `chr`, `chr-XG`), split-exclusive variant selection, dynamic `ImeDef` cloning |
| [04-cjk-japanese-cherokee-and-flick.md](04-cjk-japanese-cherokee-and-flick.md) | Japanese/Korean/Chinese/Cherokee round-trip fixes in `glt.py`, `StockLayoutImporter.java`, `StudioXmlExporter.java`, `CustomStudioJapanesePrimeKeyboard`, `CustomStudioNumberModePrimeKeyboard`, and 5-way cross flick popups |
| [05-studio-ui-ux-and-fonts.md](05-studio-ui-ux-and-fonts.md) | `StudioUiTheme.java` (Material 3 Expressive + Material You Dynamic Color on API 31+/34+, DayNight fallback, live keyboard theme sampling), `StudioHomeView.java`, `StudioGuideView.java`, `LayoutStudioActivity.java` (synced system bars), `KeyboardCanvasView.java`, `KeyInspectorSheet.java`, `LayoutSettingsView.java`, `StudioFontManager.java` |
| [06-dynamic-keys-and-rule-engine.md](06-dynamic-keys-and-rule-engine.md) | `StudioRuleEngine.java`, `StudioTextUtils.java`, `StudioDynamicBuilder.java`, `CustomDynamicPrimeKeyboard.java`, live overlay lifecycle, context/mode tracking, and UX improvements |
| [07-build-verification-and-status.md](07-build-verification-and-status.md) | Build artifacts, APK/DEX/ARSC/AXML checks, `dalvikvm` ART harness results (`RunStudioFull`, `TestMuxAndFlows`), confirmed clean layers, and open on-device diagnostic items |

## High-Level Architecture

```mermaid
flowchart TD
    A["base_apks.apks (Stock Gboard)"] --> B["glt.py patch --studio"]
    B --> C["resources.arsc + AXML Staging<br/>gl_studio_* layouts, keyboard_studio_* XMLs,<br/>theme_tokens.json, bundled presets"]
    B --> D["classes5.dex (dex/studio.dex)<br/>Java runtime + UI + Smali bridge"]
    B --> E["classes6.dex (hooks.dex)<br/>Patched Laecp, Laefh, un-finaled JapanesePrimeKeyboard"]
    C --> F["gboard_patched_signed.apk (APK v3 signed)"]
    D --> F
    E --> F
    F --> G["Laecp.a -> StudioSubtypeMux.augmentImeDefMap"]
    F --> H["Laefh.au -> resolveVariantLabelForEntry"]
    F --> I["Laefh.Z -> onEntryManagerReady"]
    G --> J["CustomStudio*PrimeKeyboard<br/>(StudioHostedKeyboard)"]
    J --> K["StudioKeyboardController<br/>+ StudioRuntimeCompiler<br/>+ StudioRuleEngine<br/>+ StudioFontManager"]
    K --> L["SoftKeyboardView / SoftKeyView<br/>via GboardBridge.smali"]
```

## Patched APK DEX Layout (`gboard_18_8_4_studio_signed.apk` — Gboard `18.8.4`)

| DEX Entry | Size (bytes) | DEX Magic | `class_defs` | Role |
| --- | ---: | --- | ---: | --- |
| `classes.dex` | 8,139,496 | `dex\n035` | 12,686 | Stock Gboard (with relocated classes stripped) |
| `classes2.dex` | 7,678,180 | `dex\n035` | 14,226 | Stock Gboard (with relocated classes stripped if hosted here) |
| `classes3.dex` | 6,963,456 | `dex\n035` | 14,756 | Stock Gboard |
| `classes4.dex` | 674,876 | `dex\n035` | 794 | Stock Gboard |
| `classes5.dex` | 776,424 | `dex\n039` | 631 | Remapped `dex/studio.dex` (runtime, compiler, M3 Expressive + Material You UI, in-app guide, Smali bridge) |
| `classes6.dex` | 57,892 | `dex\n035` | 3 | Dynamically generated `hooks.dex` (`Laevg;`, `Laexy;`, un-finaled `JapanesePrimeKeyboard`) |

Target-specific runtime resource IDs (`base_prime_xml_id`, `base_prime_xml_ref`, `popup_rect_attr_id`, `popup_bubble_attr_id`, `input_area_id`, `softkey_label_id`, `default_keytop_layout_id`, `ja_alphabet_icon_id`) are emitted into `assets/gl_studio/runtime_tokens.json`. On Gboard `18.6.3` (`gboard_patched_signed.apk`), the same pipeline produces an identity map with `Laecp;` and `Laefh;` in `classes6.dex`.

## Key Injected Resources

- **Base prime overlays**: `res/xml/keyboard_studio_base.xml` (`0x7f17124d`), `res/xml/keyboard_studio_ja_base.xml` (`0x7f17124e`)
- **Shortcuts**: `res/xml/gl_studio_shortcuts.xml` (`0x7f17124f`)
- **Body & row layouts**: `res/layout/gl_studio_body.xml` (`0x7f0e0830`), `res/layout/gl_studio_ja_body.xml` (`0x7f0e083b`), `res/layout/gl_studio_row_upper.xml` (`0x7f0e0831`), `res/layout/gl_studio_row_bottom.xml` (`0x7f0e0832`)
- **Role key layouts (8)**: `gl_studio_key_{char,dark,bottom_key,bottom_dark,bottom_pill,bottom_popup,bottom_space,bottom_action}.xml`
- **Slot IDs**: `gl_studio_key_0..199` (`0x7f0b2a5f..0x7f0b2ace`), `gl_studio_view_a` (`0x7f0b2b31`), `gl_studio_view_b` (`0x7f0b2b32`)
- **Template IDs**: `gl_studio_tpl_enter` (`0x7f0b2b28`), `gl_studio_tpl_globe` (`0x7f0b2b29`), `gl_studio_tpl_rect_lp` (`0x7f0b2b2a`), `gl_studio_tpl_shift` (`0x7f0b2b2b`)
- **Host English `<ime>` XMLs (9)**: `res/{7XM,Dsp,Jg7,LPR,N6x,OfU,p0x,vrM,wJh}.xml` (`en-GB`, `en-CA`, `en-KE`, `en-ZA`, `en-NG`, `en-AU`, `en-PH`, `en-US`, `en-IN`)
- **Assets**: `assets/gl_studio/theme_tokens.json`, `stock_index.json`, `dynamic_layouts_data.json`, and 4 presets under `assets/gl_studio/presets/` (`compact_numpad`, `dynamic_showcase`, `full_feature_qwerty`, `programmer_colemak`).
