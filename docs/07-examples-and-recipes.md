# 07. Examples, Recipes & Troubleshooting

---

## Sample Layouts Included in [layouts/](../layouts/)

| File | Feature Focus |
| :--- | :--- |
| [uk_01_layers_states.json](../layouts/uk_01_layers_states.json) | `BASE`, `SHIFT`, `CAPS_LOCK`, `ALT`, `ALT_LEFT` keycode, and per-key `states` overrides. |
| [uk_02_popups.json](../layouts/uk_02_popups.json) | Multi-item `popup`, custom `popup_labels`, `popup_keycode: "ALPHABET"`, `popup_intention` (`"C,D,D,..."` & arrays), and comma/pipe delimiter safety. |
| [uk_03_gestures.json](../layouts/uk_03_gestures.json) | Directional flicks (`slide_up`, `slide_down`, `slide_left`, `slide_right`), `double_tap`, `long_press`, and `GESTURE_KEYCODE_ALIASES`. |
| [uk_04_alt_pages_spacer.json](../layouts/uk_04_alt_pages_spacer.json) | 3 switchable pages (`alt_pages` + `SWITCH_SUB_CATEGORY`) and grid alignment with `"spacer": true`. |
| [uk_05_diacritics.json](../layouts/uk_05_diacritics.json) | Dotted-circle combining diacritics (`◌́`, `◌͠◌`, bare combining actions) and literal `"◌"`. |
| [uk_06_special_keys.json](../layouts/uk_06_special_keys.json) | Complete utility/navigation row (`ESCAPE`, `TAB`, `ARROW_*`, `CLIPBOARD`, `ONE_HANDED`, `FLOAT_KEYBOARD`, `SETTINGS`, `EMOJI`, `VOICE`). |
| [uk_07_weights_labels.json](../layouts/uk_07_weights_labels.json) | Split-gap layout (`spacer` weight `2.0`), dual spacebars, custom keycap `label`s, and `candidate_text_size_ratio: 0.85`. |
| [uk_08_responsive_numrow.json](../layouts/uk_08_responsive_numrow.json) | 5-row keyboard with number row, `persistent_states`, and tablet/split `conditions`. |
| [uk_09_numpad_basic.json](../layouts/uk_09_numpad_basic.json) | Non-prime `LatinNumberKeyboard` keypad with `session_states: "NONE"`. |
| [uk_10_custom_keycodes.json](../layouts/uk_10_custom_keycodes.json) | Text snippet keys (`"colour"`, `"cheers "`), explicit hardware keycodes (`POUND`, `AT`, `EQUALS`), and `MOVE_HOME`/`MOVE_END`/`PAGE_UP`/`PAGE_DOWN`. |
| [uk_11_dynamic_keys.json](../layouts/uk_11_dynamic_keys.json) | Custom `dynamic_rules` (suffix rules `q`, `t`, `c`, `s`, `http`, `(`, `[`) + `mode_toggle` modes (`accents`, `greek`). |
| [uk_12_vai_dynamic.json](../layouts/uk_12_vai_dynamic.json) | Stock Gboard `dynamic_layout: "vai"` with PUA `dynamic_trigger` keys, blank `"\u00a0"` labels, and `dynamic_samples`. |
| [valesian_hybrid.json](../layouts/valesian_hybrid.json) | Latin-Cyrillic hybrid QWERTY with `alt_char` numbers/symbols and tablet condition scaling. |
| [khyper.json](../layouts/khyper.json) | Ergonomic phonetic grid mixing Latin/Cyrillic/Greek/IPA characters with operator gestures. |
| [pentascript_chaos.json](../layouts/pentascript_chaos.json) | 5-page multi-script ergonomic layout (`alt_pages` cycling `1/5`..`5/5`). |

---

## Copy-Paste Recipes

### Recipe 1: Sticky Symbol/Greek Mode (`clear_mode_on_type: false` + Inline `dynamic`)

Keep a mode active for multiple letters until the user taps the toggle key again — using inline `dynamic.modes` directly on each key (no `row`/`col` math needed):

```json
{
  "rows": [
    [
      {"char": "a", "dynamic": {"modes": {"greek": {"char": "α", "popup": ["ά", "ἀ"]}}}},
      {"char": "b", "dynamic": {"modes": {"greek": "β"}}},
      {"mode_toggle": "greek", "label": "αβ"}
    ]
  ],
  "dynamic_rules": {
    "clear_mode_on_type": false
  }
}
```

### Recipe 2: Case-Matched Context Rules (`auto_case: true`)

Because raw `suffix` matching is case-sensitive, set `"auto_case": true` so `"q"` automatically mirrors to `"Q"` (and `"u"` -> `"U"`, popups uppercased, `ß -> ẞ`):

```json
{
  "char": "w",
  "dynamic": {
    "auto_case": true,
    "after": {
      "q": {"char": "u", "popup": ["ü", "ú", "ù", "û"]}
    }
  }
}
```

*(You can still define `"Q": ...` manually if you want a custom non-uppercased override instead.)*

### Recipe 3: Mixing Commit & Decode Popups on One Key (With Automatic Shifted Popups)

Put literal punctuation (`"COMMIT"`) and accented letters (`"DECODE"`) in the same popup strip — `SHIFT`/`CAPS` automatically uppercases `"é"` -> `"É"` (and `"ß"` -> `"ẞ"`), or lets you override via `"shift_popup"`:

```json
{
  "char": "e",
  "shift_char": "E",
  "popup": ["3", "é", "è", "ê", "ë"],
  "popup_labels": ["3", "é", "è", "ê", "ë"],
  "popup_keycode": "ALPHABET",
  "popup_intention": ["COMMIT", "DECODE", "DECODE", "DECODE", "DECODE"]
}
```

---

## Troubleshooting

### APK installs with signature conflict (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`)
- Stock Gboard (`com.google.android.inputmethod.latin`) is signed by Google, whereas `glt.py patch` signs with `patcher_workspace/gboard_patch.keystore`.
- Pass `--rename-package com.custom.inputmethod.latin` to install side-by-side without replacing stock Gboard.

### Custom layout shows as replacing regular English QWERTY
- `--mode swap` overwrites English QWERTY. Use `--mode add` to keep stock QWERTY and add your layout as a separate selectable variant under Languages settings.

### `dynamic_rules` with `"\b"` (e.g. `"\bá"`) types a broken/control box instead of deleting
- Gboard's `PLAIN_TEXT` (`COMMIT`) action passes strings to `InputConnection.commitText(...)`; `U+0008` (`\b`) is inserted literally rather than triggering `DEL`.
- Use combining diacritic keys (`"char": "◌́"`), append-only suffix expansions (`"q"` -> `"u"`), or `mode_toggle` accent keys (`"mode_toggle": "accents"`) instead.

### `--apktool` fails or refuses to bundle `dynamic_rules`
- `dynamic_rules` layouts depend on `dex/dynamic.dex` and `assets/gl_dynamic/<variant>.json`, which are injected by the default fast patcher (`run_fast`). Omit `--apktool`.

### Verifying modified Smali DEX bytecode locally before installing
- Bare `dex2oat64 --compiler-filter=verify` returns exit code `0` even when ART logs a soft verification error (`VerifyError` at runtime). To catch verifier rejects locally:
  1. Load `dex/dynamic.dex` alongside Gboard's `classes.dex`..`classes4.dex` with `dalvikvm -Xverify:all` calling `Class.forName("com.custom.gboard.DynamicRuleEngine", false, loader)` (and all other classes in `com.custom.gboard.*`) — note `false` avoids `<clinit>` Android framework calls like `Build` while executing full ART bytecode verification.
  2. You can also run `dex2oat64` across all `classes*.dex` into `$PREFIX/tmp/` and check `logcat -d -T "$TS"` for `Verification error|VerifyError|failed to verify`.

### Reassembling `dex/dynamic.dex` after editing `.smali`

```bash
rm -f dex/dynamic.dex
javac -cp /data/data/com.termux/files/usr/share/apktool/apktool.jar dex/SmaliAsm.java
java -cp dex:/data/data/com.termux/files/usr/share/apktool/apktool.jar SmaliAsm 21 dex/dynamic.dex dex/smali
```
