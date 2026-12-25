# 04. Dynamic Keys (`dynamic_rules` & `dynamic_layout`)

Gboard supports **two completely separate ways** to make keytops change labels, outputs, or popups while typing:

| Feature | Custom `dynamic_rules` + `mode_toggle` | Stock Gboard `dynamic_layout` |
| :--- | :--- | :--- |
| **Rule storage** | JSON defined in your layout -> bundled as `assets/gl_dynamic/<variant>.json` | Stock Gboard `.pb` rules compiled inside `libintegrated_shared_object.so` |
| **Keyboard class** | `com.custom.gboard.CustomDynamicPrimeKeyboard` (uses [dex/dynamic.dex](../dex/dynamic.dex)) | `com.google.android.apps.inputmethod.latin.keyboard.LatinPrimeKeyboard` |
| **Triggers** | Any `suffix` before cursor + toggleable `mode_toggle` modes | Script-specific triggers (PUA `dynamic_trigger` glyphs or `.pb` prefix/regex rules) |
| **Build mode** | Default fast patcher only (`glt.py patch`, omit `--apktool`) | Default fast patcher or `--apktool` |
| **Best for** | Custom adaptive QWERTY, URL shortcuts, bracket pairing, inline Greek/accent modes | Extracted/derived layouts for scripts Gboard natively models (`vai`, `bengali_india`, `laz`) |

---

## Part A: Custom Dynamic Rules (`dynamic_rules` & Inline `dynamic`)

Custom dynamic rules let any key change its `press` (`char`) output, `label`, `shift_press` (`shift_char`), `shift_label`, `popup` (`popups`), `popup_labels`, `shift_popup` (`shift_popups`), and `shift_popup_labels` at runtime based on either:
- What sits immediately before the cursor (`suffix` / `after`), and/or
- Whether a named mode toggled by a `mode_toggle` key (`mode`) is active.

You can write rules **inline directly on keys inside `rows`** (recommended for per-key adaptations), via **compact `dynamic_rules.modes` / `dynamic_rules.after` tables** using key `"id"` or unique `"char"` `"target"` names, or with explicit **`dynamic_rules.rules[].keys[]`**. All three styles compile to the same normalized `assets/gl_dynamic/<variant>.json` runtime table and can be mixed freely.

### Concise Example (Inline `dynamic` + `modes` / `after` / `id` Targets)

```json
{
  "name": "my_dynamic_qwerty",
  "language": "en-GB",
  "rows": [
    [
      {"char": "q", "popup": ["1"]},
      {"char": "w", "popup": ["2"], "dynamic": {"after": {"q": {"char": "u", "popup": ["ü", "ú", "ù", "û"]}}, "auto_case": true}},
      {"char": "e", "id": "e_key", "popup": ["3", "é", "è", "ê", "ë"]},
      {"char": "r"}, {"char": "t"}, {"char": "y"}, {"char": "u"}, {"char": "i"}, {"char": "o"},
      {"char": "p", "id": "slash_slot"}
    ],
    [
      {"char": "a", "dynamic": {"modes": {"accents": {"char": "á", "popup": ["á", "à", "â", "ä", "æ"]}, "greek": "α"}}},
      {"char": "s"}, {"char": "d"}, {"char": "f"}, {"char": "g"},
      {"char": "h"}, {"char": "j"}, {"char": "k"}, {"char": "l"},
      {"mode_toggle": "accents", "label": "´"}
    ],
    [
      {"special": "SHIFT", "weight": 1.5},
      {"char": "z"}, {"char": "x"}, {"char": "c"}, {"char": "v"},
      {"char": "b"}, {"char": "n", "id": "n_key"}, {"char": "m"},
      {"special": "DELETE", "weight": 1.5}
    ],
    [
      {"special": "SWITCH_SYMBOLS", "label": "?123", "weight": 1.5},
      {"char": ",", "weight": 1.0},
      {"mode_toggle": "greek", "label": "αβ", "weight": 1.0},
      {"special": "SPACE", "weight": 3.0},
      {"char": ".", "id": "dot_key", "popup": [".co.uk", ".com", "!", "?"], "weight": 1.0},
      {"char": "£", "weight": 1.0},
      {"special": "ENTER", "weight": 1.5}
    ]
  ],
  "dynamic_rules": {
    "clear_mode_on_type": true,
    "after": {
      "http": {
        "slash_slot": "://",
        "dot_key": {"char": ".co.uk", "label": ".uk", "popup": [".co.uk", ".org.uk", ".com"]}
      }
    },
    "modes": {
      "accents": {
        "e_key": {"char": "é", "popup": ["é", "è", "ê", "ë"]}
      },
      "greek": {
        "n_key": "β"
      }
    }
  }
}
```

### Legacy Explicit Example (`row`/`col` `rules[].keys[]`)

[layouts/uk_11_dynamic_keys.json](../layouts/uk_11_dynamic_keys.json) demonstrates the full low-level `dynamic_rules.rules` array format, which remains 100% supported:

```json
  "dynamic_rules": {
    "reset_on_space": true,
    "reset_on_enter": true,
    "clear_mode_on_type": true,
    "rules": [
      {
        "mode": "",
        "suffix": "http",
        "keys": [
          {"row": 0, "col": 9, "press": "://", "label": "://"},
          {"row": 3, "col": 4, "press": ".co.uk", "label": ".uk", "popups": [".co.uk", ".org.uk", ".gov.uk", ".com"]}
        ]
      }
    ]
  }
```

### Ways to Define Dynamic Keys

1. **Inline on any key (`"dynamic": ...`)**:
   - `{"after": {"q": ...}}` (alias `suffixes`) triggers when preceding text ends with that suffix (optionally scoped by `"mode"` / `"when_mode"` on `"dynamic"`).
   - `{"modes": {"greek": ...}}` (alias `when_modes`) triggers when that `mode_toggle` mode is active; each mode entry can either be an override shorthand (`"α"`, `["á", "à"]`, or `{...}`) or nest `"after"` / `"suffixes"` / `"rules"`.
   - `"rules": [...]` (or assigning a rule object or list of rule objects directly to `"dynamic"`) supports `"suffix"`, `"mode"`, `"priority"`, and `"auto_case"` scoped straight to the enclosing key.
2. **Compact top-level `dynamic_rules.after` & `dynamic_rules.modes`**:
   - `after`: maps `suffix -> {target: override, ...}` or `suffix -> [override_objs...]`.
   - `modes`: maps `mode -> {target: override, ...}`, `mode -> [override_objs...]`, or `mode -> {"after": ..., "rules": ..., "set": ..., "auto_case": ...}`.
3. **Rule objects (`dynamic_rules.rules[]`)**:
   - Accept `"keys"` (`"set_keys"`) as an array, **or** `"set"` as a map `{target: override, ...}`, **or** target fields directly on a single-key rule object.

### Top-Level `dynamic_rules` Options

| Option | Default | Effect |
| :--- | :--- | :--- |
| `reset_on_space` | `true` | Clears tracked `suffix` context when `SPACE` (or `" "`) is pressed. |
| `reset_on_enter` | `true` | Clears tracked `suffix` context when `ENTER` is pressed. |
| `clear_mode_on_type` | `true` | One-shot mode behavior: turns `activeMode` back to `""` right after typing a non-mode key. Set `false` for sticky toggle layers (for instance keeping `"greek"` active until tapped again). |
| `auto_case` | `false` | Default `auto_case` setting inherited by rules, `after`, `modes`, and inline `dynamic` blocks unless overridden per rule. |
| `after` | `{}` | Compact suffix map: `{suffix: {target: override}}` or `{suffix: [keys...]}`. |
| `modes` | `{}` | Compact mode map: `{mode: {target: override}}`, `{mode: [keys...]}`, or nested `{"after": ..., "rules": ..., "set": ...}`. |
| `rules` | `[]` | List of explicit rule objects. |

### Rule Object Fields

| Field | Description |
| :--- | :--- |
| `mode` | Mode name required (`""` for default mode, `"accents"` to match `"mode_toggle": "accents"`, etc.). Alias `when_mode` also accepted. List/tuple values expand into multiple rules. |
| `suffix` | Case-sensitive trailing substring matched against up to 32 chars before the cursor (`""` matches regardless of preceding text). Aliases `context_ends_with` and `after_text` also accepted. List/tuple values expand into multiple rules. |
| `auto_case` | When `true` and `suffix` changes under smart uppercasing (`ß -> ẞ`), automatically generates an uppercased mirror rule (uppercasing `suffix`, `press`, `shift_press`, `label`, `shift_label`, `popups`, and `shift_popups`) without overriding any explicit rule for that uppercase `(mode, suffix, view)`. |
| `priority` | Optional explicit integer sorting weight. When omitted, `glt.py` sorts active `mode` rules ahead of normal rules (`+1000`) and longer `suffix` rules ahead of shorter ones, preserving earlier definition order on ties. |
| `keys` / `set` | Array of key override entries (`keys` / `set_keys`), or an object mapping `target -> override` (`set`). May also inherit rule-level defaults such as `press`, `char`, `shift_press`, `shift_char`, `label`, `auto_case`, and `priority`. |

### Target Resolution (`id`, `target`, or `row`/`col`)

Overrides outside inline `"dynamic"` identify which key in `rows` to mutate using any of:
1. **`"id"` on a key in `rows`**: Give any non-spacer cell `"id": "e_key"` and reference `"target": "e_key"` (or use `"e_key"` as a map key in `set` / `after` / `modes`). Duplicate `"id"` values fail `validate`.
2. **Unique base `"char"`**: Reference `"target": "e"` when only one cell in `rows` has `"char": "e"`. Ambiguous `"char"` values (appearing on multiple keys) require a unique `"id"` or `"row"`/`"col"`.
3. **Explicit coordinates / view name**: `"row"` + `"col"` (0-based), `"@id/gl_key_<row>_<col>"`, or `"view": "gl_key_<row>_<col>"`.

### Key Override Fields & Shorthands

Each override entry can be:
- **String shorthand**: `"α"` sets `press="α"` and `label="α"` (or overrides `label` alone when a rule-level `press`/`char` default is present).
- **List shorthand**: `["á", "à"]` sets `popups` (preserving any enclosing rule `press`/`label` defaults).
- **Object**: Accepts both `dynamic_rules` names and standard layout key aliases:

| Field | Required | Behavior |
| :--- | :--- | :--- |
| Target (`row`/`col`, `target`/`key`/`id`, `view`) | Outside inline `dynamic` | Automatically inferred from the enclosing cell when defined inside key `"dynamic"`. |
| `press` / `char` | Yes (unless popup-only or inherited) | Text/character emitted on tap in `BASE` state. Letters-only strings emit `ALPHABET` + `DECODE`; punctuation/multi-word strings emit `PLAIN_TEXT` + `COMMIT`. Supports dotted circles (`"◌́"`). |
| `label` | No | Visible keycap text in `BASE` state (defaults to `press`). |
| `shift_press` / `shift_char` | No | Output when `SHIFT` / `CAPS` is active (defaults to smart uppercasing of `press`, with `ß -> ẞ`). |
| `shift_label` | No | Visible keycap text in `SHIFT` / `CAPS` state (defaults to smart uppercasing of `label` or `shift_press`, preserving explicit/diacritic preview labels). |
| `popups` / `popup` | No | Long-press popup array (`PLAIN_TEXT` + `COMMIT`). Supports dotted circles. |
| `popup_labels` | No | Visible labels paired 1:1 with `popups`. |
| `shift_popups` / `shift_popup` | No | Long-press popup array when shifted. Defaults to automatically uppercased `popups` (`ß -> ẞ`, preserving `@`/`?`/URLs/`.domain` suffixes). |
| `shift_popup_labels` | No | Visible labels paired 1:1 with `shift_popups` (defaults to uppercased `popup_labels` when present). |

### Mode Toggle Keys (`mode_toggle`)

Put `"mode_toggle": "<mode_name>"` (alias `mode_set`) on any non-spacer cell in `rows`:

```json
{"mode_toggle": "accents", "label": "´", "weight": 1.0}
```

- Tapping `"´"` switches `activeMode` to `"accents"`; tapping `"´"` again turns it back off (`""`).
- Switching between two modes works directly: tapping `"αβ"` (`"mode_toggle": "greek"`) while in `"accents"` switches immediately to `"greek"`.
- Under the hood, `_prepare_dynamic_rules` compiles the key to `PLAIN_TEXT` + `COMMIT` with `data="@gl_mode:<name>"`, which `CustomDynamicPrimeKeyboard.m()` intercepts **before** `super.m(event)` (`return true`), so `@gl_mode:...` is never committed to the editor or sent to stock handlers.

### Runtime Label, Popup & Shift Mechanics

- **Empty base keys work**: Keys with `"char": ""` and no initial `"label"` still emit `<label location="@id/gl_softkey_label" value=""/>` on targets (`force_label_tag=True`), and `DynamicRuleEngine.transformKey` adds a label slot (`Lafvo.i(0, label)`) when a compiled `SoftKeyDef` had none, allowing blank keys (like `"://"`) to appear dynamically.
- **Popups work even when added dynamically**: When any rule sets `popups` or `shift_popups` on a key that has no base `"popup"`, `_prepare_dynamic_rules` seeds a base popup and sets `popup_timing="ON_TOUCH"` + `LONG_PRESS` template so `DynamicRuleEngine` can swap popup strips and `MaterialRectangularPopupView` multi-popup grids cleanly at runtime.
- **Standard contrast vs `.label.dynamic` highlight**: `dynamic_rules` target keys keep Gboard's standard `qwerty_label_layout` contrast/sizing across `BASE`, `SHIFT`, and `CAPS` by default. Add `"dynamic_highlight": true` on any key to opt into `@id/gl_sk_dyn_<r>_<c>` (`dynamic_label_layout` / `.label.dynamic.text-size-qwerty`).
- **`SHIFT` & `CAPS` work on all targeted keys**: `DynamicRuleEngine.isShiftedState` masks both `SHIFT` (`0x1`) and `CAPS` (`0x20000000000`) (covering `SHIFT_LOCK`, `MANUAL_SHIFT`, and `CAPS_LOCK`), and `applyForView` synthesizes `SHIFT` (`0x1`) and `CAPS` (`0x20000000000`) overlays even if a base key (such as punctuation or a blank key) had no static `shift_char`.
- **Package rename & live editor context**: `DynamicRuleEngine.parseOverride` resolves `@id/gl_key_<r>_<c>` in `context.getPackageName()` first and falls back to `"com.google.android.inputmethod.latin"` (and optional integer `view_id`), keeping dynamic keys working with `--rename-package`. `CustomDynamicPrimeKeyboard.readLiveContext` checks the keyboard delegate (`A.B().n(0)`) with `InputConnection` fallback and refreshes views on attach even when the editor starts empty.
- **Combining multiple rules**: Rules are evaluated in sorted priority order; for every target `view`, the **first** matching rule wins while non-overlapping keys from other matching rules merge per view ID.

### Known Constraints (`dynamic_rules`)

- **Does not simulate Backspace**: `press: "\bá"` commits literal `U+0008` + `á` via Android `commitText` (`PLAIN_TEXT`), **not** a delete-before-insert edit. Use precomposed keys only when adding new text after context (`q` -> `u`, `http` -> `://`), use combining diacritics (`"◌́"`) to attach marks onto already-committed letters, or toggle a `mode_toggle` key before typing the accented character.
- **Case-sensitive `suffix` unless `auto_case: true`**: `"suffix": "q"` matches `"q"` only unless `"auto_case": true` is enabled on the rule/container (or you add explicit uppercase rules).
- **Default fast patcher required**: `dynamic_rules` bundles [dex/dynamic.dex](../dex/dynamic.dex) as `classes<N>.dex`; running `glt.py patch` with `--apktool` raises an error.

---

## Part B: Built-in Gboard Dynamic Layouts (`dynamic_layout`)

When targeting languages whose dynamic rules already ship inside Gboard's `libintegrated_shared_object.so` (`dynamic_keys_*.pb` + `dynamic_rules_*.pb`), keep `keyboard_class` on stock `LatinPrimeKeyboard` and specify `"dynamic_layout"` plus per-key `"dynamic_trigger"`, `"label"`, and `"dynamic_samples"`.

`glt.py list-layouts base_apks.apks` exposes dozens of stock dynamic layouts, including `vai-LR:vai`, `bn-IN:bengali_india`, `lzz-XA:laz_latn_dynamic`, `gez:geez_dynamic`, and `iu-CA:inuktitut_dynamic`.

### Pattern 1: PUA `dynamic_trigger` + Blank `"\u00a0"` Labels (`vai`)

From [layouts/uk_12_vai_dynamic.json](../layouts/uk_12_vai_dynamic.json) (mirrors [extracted/vai/decompiled/vai_prime.json](../extracted/vai/decompiled/vai_prime.json)):

```json
{
  "name": "uk_12_vai_dynamic",
  "language": "en-GB",
  "variant": "uk_12_vai_dynamic",
  "display_name": "UK 12: Built-in Dynamic (Vai)",
  "keyboard_class": "com.google.android.apps.inputmethod.latin.keyboard.LatinPrimeKeyboard",
  "dynamic_layout": "vai",
  "rows": [
    [
      {"char": "ꕉ"}, {"char": "ꕌ"}, {"char": "ꕎ"}, {"char": "ꕐ"}, {"char": "ꕑ"},
      {"char": "ꕒ"}, {"char": "ꕔ"}, {"char": "ꕗ"}, {"char": "ꕪ"}, {"char": "ꕬ"}
    ],
    [
      {
        "char": "ꕊ",
        "label": "\u00a0",
        "dynamic_trigger": "\ue70a",
        "dynamic_samples": {"ꕉ": "ꕊ", "ꕌ": "ꕍ", "ꕎ": "ꕏ", "ꕔ": "ꕕ", "ꕪ": "ꕫ", "ꕋ": "ꕋ"}
      },
      {
        "char": "ꔀ",
        "label": "\u00a0",
        "dynamic_trigger": "\ue700",
        "dynamic_samples": {"ꕉ": "ꔀ", "ꕌ": "ꔂ", "ꕎ": "ꔃ", "ꕐ": "ꔅ", "ꕑ": "ꔆ", "ꕒ": "ꔇ"}
      }
    ]
  ]
}
```

How `glt.py` compiles and themes these keys:
- Stock non-`@gl_mode:` `"dynamic_trigger"` or `"dynamic_samples"` keys (as well as any key with `"dynamic_highlight": true`) receive softkey ID `@id/gl_sk_dyn_<row>_<col>` (`dynamic_label_layout` / `.label.dynamic.text-size-qwerty`), while custom `dynamic_rules` / `mode_toggle` keys keep standard `@id/gl_sk_<row>_<col>` (`qwerty_label_layout`) by default.
- `<action>` receives `data="\ue70a"` (`dynamic_trigger`) and `popup_label="ꕊ"` (`char`), while `<label>` uses `"\u00a0"` (blank NBSP placeholder).
- `glt.py patch` forwards `dynamic_layout="vai"` onto `<keyboard_group>` and applies Gboard's `.label.dynamic.text-size-qwerty` layout (`dynamic_label_layout`) to `@id/gl_sk_dyn_*` keys.

### Pattern 2: Indic Vowel Signs + `keyevent_interpreter` (`bengali_india`)

From [extracted/bengali/decompiled/bengali_india_prime.json](../extracted/bengali/decompiled/bengali_india_prime.json):

```json
{
  "name": "bengali_india",
  "language": "bn-IN",
  "variant": "bengali_india_prime",
  "keyboard_class": "com.google.android.apps.inputmethod.latin.keyboard.LatinPrimeKeyboard",
  "dynamic_layout": "bengali_india",
  "keyevent_interpreter": "com.google.android.libraries.inputmethod.keyevent.interpreters.BengaliKeyEventInterpreter",
  "pk_language_tag": "bn-Beng-IN",
  "pk_layout_type": "extended",
  "rows": [
    [
      {
        "char": "আ",
        "popup": ["া"],
        "popup_keycode": "ALPHABET",
        "dynamic_samples": {"ক": "কা", "খ": "খা", "গ": "গা", "ক্গ": "ক্গা"}
      }
    ]
  ]
}
```

### Pattern 3: Latin Regex Doubling (`laz_latn_dynamic`)

Gboard also includes Latin-script `.pb` dynamic layouts such as `lzz-XA:laz_latn_dynamic` (`"dynamic_layout": "laz"`), where native rules watch repeated consonants (`"kk"` -> `"k̆"`, `"gg"` -> `"ğ"`, `"çç"` -> `"ç̆"`). You can inspect any of these tables offline by running `glt.py extract` and inspecting `res/dynamic/<id>.json`.
