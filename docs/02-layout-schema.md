# 02. Layout Schema, Geometry & Layers

Every layout JSON describes one keyboard type (`prime`, `digit`, etc.), its geometry (`rows`), state layers, optional switchable pages (`alt_pages`), responsive device conditions (`conditions`), and optional dynamic key rules.

---

## Top-Level JSON Fields

| Field | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `name` | String | `"custom_layout"` | Descriptive identifier; also used as fallback for `variant` and `display_name`. |
| `language` | String | `"en"` | Language tag (`"en"`, `"en-GB"`, `"en-UK"`, `"bn-IN"`, `"vai-LR"`, etc.). Normalized to BCP-47 during compile/patch. |
| `variant` | String | lowercase `name` | Variant key registered in `<keyboard_group variant="...">` and `method.xml` `KeyboardLayoutSet=<variant>`. |
| `display_name` | String | Title-cased `name` | Human-readable label registered as `@string/gl_variant_<variant>` in `--mode add`. |
| `keyboard_class` | String | `com.google.android.apps.inputmethod.latin.keyboard.LatinPrimeKeyboard` | Java keyboard controller class. Defaults automatically to `com.custom.gboard.CustomDynamicPrimeKeyboard` if `dynamic_rules`, inline key `dynamic`, or `mode_toggle` is present and `keyboard_class` is omitted. |
| `initial_states` | String | `"LOCK_KEYBOARD"` | Initial 64-bit state flags enabled when the keyboard opens. Omit `"NONE"`/`"BASE"` when empty. |
| `session_states` | String | `"CAPS_LOCK"` | States preserved across keyboard activations in the same editor session (`"NONE"` for numeric keypads). |
| `persistent_states` | String | `null` | States persisted in preferences across sessions (requires `persistent_states_pref_key`). |
| `persistent_states_pref_key` | String | `null` | SharedPreferences key name for `persistent_states`. |
| `recent_key_type` | String | `null` | Recent key history category if `recent_key_layout` is also set. |
| `recent_key_layout` | String | `null` | Layout resource reference paired with `recent_key_type`. |
| `candidate_text_size_ratio` | Float | `1.0` | Scaling multiplier for candidate strip text size (written as AXML float). |
| `uppercase_popup` | Boolean | `true` | Automatically uppercases `popup` and `popup_labels` on `SHIFT`/`CAPS` whenever the key's shifted character differs from `BASE`. Set `false` to preserve lowercase popups across the entire layout. |
| `rows` | Array | `[]` | Array of key rows (`List[List[KeySpec]]`). Minimum 3 keys per row enforced by `validate`. |
| `alt_pages` | Object | `{}` | Map from Gboard page state (`SUB_CATEGORY_2`, `SUB_CATEGORY_3`, etc.) to row arrays matching `rows` geometry. |
| `conditions` | Array | `[]` | Responsive `<if ...>` rules (for example tablet scaling or split overrides). |
| `dynamic_rules` | Object | `null` | Custom client-side rule engine config (`rules`, `modes`, `after`, `auto_case`, `reset_on_space`, `reset_on_enter`, `clear_mode_on_type`). May also be supplied inline per key via `key.dynamic`. See [04-dynamic-keys.md](04-dynamic-keys.md). |
| `dynamic_layout` | String | `null` | Stock Gboard `.pb` dynamic layout name (`"vai"`, `"bengali_india"`, `"laz"`). See [04-dynamic-keys.md](04-dynamic-keys.md). |
| `pk_language_tag` | String | `null` | Optional physical/predictive language tag forwarded onto `<keyboard_group>` (e.g. `"bn-Beng-IN"`). |
| `pk_layout_type` | String | `null` | Optional `<keyboard_group pk_layout_type="...">` attribute (e.g. `"extended"`). |
| `keyevent_interpreter` | String | `null` | Custom `<ime keyevent_interpreter="...">` class (e.g. `BengaliKeyEventInterpreter`). |

---

## Language Tag Normalization & Subtypes

`glt.py` normalizes non-standard tags (`_normalize_bcp47_tag`):
- `"en-UK"` / `"en_UK"` -> `"en-GB"` (`android:imeSubtypeLocale="en_GB"`).
- `"en"` -> stays `"en"` in `<ime language="en">`, targets all English IME configs in `patch`, and maps to `"en_US"` in `method_subtype_snippet.xml`.
- `"en-US"` -> targets `<ime language="en-US">` in `--mode add` (`exact_en`).
- Other tags (e.g., `"bn-IN"`, `"ru"`, `"vai-LR"`) match the corresponding `<ime language="...">` XMLs in `base_apks.apks`, falling back to English IME XMLs if none match.

---

## Row Weights & Spacers (`weight`, `spacer`)

Every row compiles to a horizontal `LinearLayout` inside `@id/input_area` where `android:weightSum` equals the sum of that row's `weight` values, and each `SoftKeyView` receives `android:layout_weight="<weight>"` with `android:layout_width="0dp"`.

- Default key weight is **`1.0`** for character keys and spacers, or `SPECIAL_KEY_CONFIGS[special]["default_weight"]` (`1.5` for `SHIFT`/`DELETE`/`ENTER`, `4.5` for `SPACE`, `1.25` for `SWITCH_SYMBOLS`, `1.0` for `GLOBE_SWITCH`/`EMOJI`).
- Keeping total row weight equal across rows (e.g., `10.0` on every row) keeps key columns vertically aligned:

```json
"rows": [
  [
    {"char": "q"}, {"char": "w"}, {"char": "e"}, {"char": "r"}, {"char": "t"},
    {"spacer": true, "weight": 2.0},
    {"char": "y"}, {"char": "u"}, {"char": "i"}, {"char": "o"}, {"char": "p"}
  ],
  [
    {"special": "SWITCH_SYMBOLS", "weight": 1.4},
    {"char": "@", "label": "@at", "weight": 1.0},
    {"special": "SPACE", "weight": 2.8},
    {"char": "?", "label": "?ask", "weight": 1.4},
    {"special": "SPACE", "weight": 2.8},
    {"char": ".", "label": ".dot", "weight": 1.0},
    {"special": "ENTER", "weight": 1.6}
  ]
]
```

*(Excerpt adapted from [layouts/uk_07_weights_labels.json](../layouts/uk_07_weights_labels.json): row 1 sums to `12.00` with a `2.0`-weight split gap, and row 2 sums to `12.00` with dual spacebars.)*

When `"spacer": true` is set:
- The `SoftKeyboardView` still includes a weighted `SoftKeyView` (`@id/gl_key_<row>_<col>`).
- `glt.py` maps it to an empty `<softkey id="@id/gl_sk_spacer" layout="@layout/gl_softkey_standard"/>` with no `<action>` or `<label>`, leaving an inert gap.

---

## State Layers (`SHIFT`, `CAPS_LOCK`, `ALT`)

Gboard resolves key definitions against a 64-bit keyboard state bitfield:

| State Name | Bitmask (`STATE_BITMASKS`) | Triggered By / Meaning |
| :--- | :--- | :--- |
| `BASE` / `NONE` | `0x0` | Normal unshifted state. |
| `SHIFT` / `SHIFTED` | `0x1` | Single-character shift (`SHIFT` press/down) or auto-capitalization. |
| `ALT` | `0x4` | `ALT_LEFT` keycode (`{"char": "ALT", "keycode": "ALT_LEFT", "intention": "COMMIT"}`). |
| `LOCK_KEYBOARD` | `0x80` | Keyboard lock/active baseline (commonly set in `initial_states`). |
| `CAPS` | `0x20000000000` | Caps active. |
| `CAPS_LOCK` | `0x60000000000` | Caps Lock active (`SHIFT` long-press, double-tap, or slide-up). |

### How Each Key Resolves Across States

1. **`BASE`**: Uses `char` (with `label`, `keycode`, `intention`, `popup`, `popup_labels`, gestures).
2. **`SHIFT`**: Priority order:
   - Explicit `"shift_char"` on the key, else
   - `"states": {"SHIFT": {"char": ...}}` (or `"SHIFTED"`), else
   - `char.upper()` **only when** the layout has an active `SHIFT` key (`"special": "SHIFT"`, `"shift_char"`, `"shift_popup"`, or `"SHIFT"`/`"SHIFTED"` in `"states"`) and `char.isalpha()` changes case.
   - **Popups on `SHIFT`**: Uses explicit `"shift_popup"` / `"shift_popup_labels"` (or `states.SHIFT.popup`), else automatically uppercases `popup` and `popup_labels` (`ß -> ẞ`, leaving `@`/`?`/URLs/`.domain` suffixes unchanged) whenever `"uppercase_popup"` is `true` (default) and the shifted key changes character (`shift_char != char`). Set `"shift_popup": []` to suppress popups on Shift or `"uppercase_popup": false` to keep base popups verbatim.
3. **`CAPS`**: Uses `"caps_char"`, else `"states": {"CAPS_LOCK": ...}` / `"CAPS"`, else falls back to `shift_char`. Popups use `"caps_popup"` / `"caps_popup_labels"`, else auto-uppercase `popup` if `caps_char` differs from `shift_char`, else inherit `SHIFT` popups. If `CAPS` matches `SHIFT` on all keys, `glt.py` emits one shared `<key_mapping state="SHIFT,CAPS">` block; otherwise separate `<key_mapping state="SHIFT">` and `<key_mapping state="CAPS">` blocks are generated.
4. **`ALT`**: Uses `"alt_char"` or `"states": {"ALT": ...}`.

### Example: Combining Layers + Per-State Action Overrides

From [layouts/uk_01_layers_states.json](../layouts/uk_01_layers_states.json):

```json
[
  {"char": "e", "shift_char": "E", "caps_char": "É", "alt_char": "3", "popup": ["3", "€"]},
  {"char": "a", "shift_char": "A", "caps_char": "Á", "alt_char": "@",
   "states": {"ALT": {"char": "£", "intention": "COMMIT"}}}
]
```

And adding an explicit `ALT` toggle key on the bottom row:

```json
{"char": "ALT", "keycode": "ALT_LEFT", "intention": "COMMIT", "weight": 1.0}
```

In `states`, any state entry (`"SHIFT"`, `"SHIFTED"`, `"CAPS_LOCK"`, `"CAPS"`, `"ALT"`) accepts `"char"`, `"label"`, `"keycode"`, `"intention"`, `"popup"`, `"popup_labels"`, `"popup_keycode"`, and `"popup_intention"`. Per-key `"id"`, `"dynamic"`, `"dynamic_highlight"`, `"shift_popup"`, `"caps_popup"`, and `"uppercase_popup"` can also be specified directly on the cell.

---

## Multi-Page Layouts (`alt_pages` & `SWITCH_SUB_CATEGORY`)

To build a multi-page prime keyboard without switching away from `LatinPrimeKeyboard` (used for symbol pages, IPA grids, or extra script pages), declare `"alt_pages"` matching the exact row count and key count per row of `"rows"`, and add a `SWITCH_SUB_CATEGORY` key.

From [layouts/uk_04_alt_pages_spacer.json](../layouts/uk_04_alt_pages_spacer.json):

```json
{
  "rows": [
    [
      {"char": "q", "shift_char": "Q"}, {"char": "w", "shift_char": "W"},
      {"char": "e", "shift_char": "E"}, {"char": "r", "shift_char": "R"},
      {"char": "t", "shift_char": "T"}, {"char": "y", "shift_char": "Y"},
      {"char": "u", "shift_char": "U"}, {"char": "i", "shift_char": "I"},
      {"char": "o", "shift_char": "O"}, {"char": "p", "shift_char": "P"}
    ],
    [
      {"char": "a"}, {"char": "s"}, {"char": "d"}, {"char": "f"}, {"char": "g"},
      {"char": "h"}, {"char": "j"}, {"char": "k"}, {"char": "l"}
    ],
    [
      {"special": "SHIFT", "weight": 1.25},
      {"special": "SWITCH_SUB_CATEGORY", "label": "1/3", "data": "SUB_CATEGORY_2", "weight": 1.1},
      {"char": "z"}, {"char": "x"}, {"char": "c"}, {"char": "v"},
      {"char": "b"}, {"char": "n"}, {"char": "m"},
      {"special": "DELETE", "weight": 1.4}
    ],
    [
      {"special": "SWITCH_SYMBOLS", "weight": 1.25},
      {"special": "GLOBE_SWITCH", "weight": 1.0},
      {"char": ","},
      {"special": "SPACE", "weight": 3.8},
      {"char": "£"},
      {"char": "."},
      {"special": "ENTER", "weight": 1.5}
    ]
  ],
  "alt_pages": {
    "SUB_CATEGORY_2": [
      [
        {"char": "i"}, {"char": "y"}, {"spacer": true},
        {"char": "ɨ"}, {"char": "ʉ"}, {"spacer": true},
        {"char": "ɯ"}, {"char": "u"}, {"char": "ɪ"}, {"char": "ʊ"}
      ],
      [
        {"char": "e"}, {"char": "ø"}, {"spacer": true},
        {"char": "ɘ"}, {"char": "ə"}, {"char": "ɵ"},
        {"spacer": true}, {"char": "ɤ"}, {"char": "o"}
      ],
      [
        {"special": "SHIFT", "weight": 1.25},
        {"special": "SWITCH_SUB_CATEGORY", "label": "2/3", "data": "SUB_CATEGORY_3", "weight": 1.1},
        {"char": "ɛ"}, {"char": "ɜ"}, {"char": "æ"}, {"char": "ʌ"},
        {"char": "ɔ"}, {"char": "ɑ"}, {"char": "ɒ"},
        {"special": "DELETE", "weight": 1.4}
      ],
      [
        {"special": "SWITCH_SYMBOLS", "weight": 1.25},
        {"special": "GLOBE_SWITCH", "weight": 1.0},
        {"char": "/"},
        {"special": "SPACE", "weight": 3.8},
        {"char": "ˈ", "popup": ["ˌ", "ː"]},
        {"char": "."},
        {"special": "ENTER", "weight": 1.5}
      ]
    ],
    "SUB_CATEGORY_3": [
      [
        {"char": "£"}, {"char": "€"}, {"char": "¥"}, {"spacer": true},
        {"char": "§"}, {"char": "¶"}, {"spacer": true},
        {"char": "©"}, {"char": "®"}, {"char": "™"}
      ],
      [
        {"char": "±"}, {"char": "×"}, {"char": "÷"}, {"char": "≈"},
        {"spacer": true}, {"char": "≠"}, {"char": "≤"}, {"char": "≥"}, {"char": "∞"}
      ],
      [
        {"special": "SHIFT", "weight": 1.25},
        {"special": "SWITCH_SUB_CATEGORY", "label": "3/3", "data": "SUB_CATEGORY_1", "weight": 1.1},
        {"char": "←"}, {"char": "↑"}, {"char": "↓"}, {"char": "→"},
        {"spacer": true}, {"char": "°"}, {"char": "‰"},
        {"special": "DELETE", "weight": 1.4}
      ],
      [
        {"special": "SWITCH_SYMBOLS", "weight": 1.25},
        {"special": "GLOBE_SWITCH", "weight": 1.0},
        {"char": "—"},
        {"special": "SPACE", "weight": 3.8},
        {"char": "•"},
        {"char": "…"},
        {"special": "ENTER", "weight": 1.5}
      ]
    ]
  }
}
```

Key constraints enforced by `validate_layout_spec`:
- Each `alt_pages` page must have `len(page_rows) == len(rows)`.
- Each row inside a page must have the exact same key count as the base row at that index (`len(prow) == len(rows[r_idx])`).
- Use `{"spacer": true}` to leave unmapped holes cleanly while keeping indices aligned (`view_id="@id/gl_key_<r>_<c>"`).
- Return to the base prime page using `"data": "SUB_CATEGORY_1"` (or `"NORMAL"`).

---

## Persistent States & Responsive Conditions

From [layouts/uk_08_responsive_numrow.json](../layouts/uk_08_responsive_numrow.json):

```json
{
  "persistent_states": "LOCK_KEYBOARD",
  "persistent_states_pref_key": "pref_uk_numrow_states",
  "conditions": [
    {
      "if": "device=\"tablet\" device_size=\"large\"",
      "scaling": 1.15
    },
    {
      "if": "keyboard_mode=\"split\"",
      "scaling": 0.95
    }
  ]
}
```

- `persistent_states` is emitted on `<keyboard>` only when both `persistent_states` and `persistent_states_pref_key` are non-empty.
- Each entry in `conditions` compiles to an `<if ...>` block inside `<keyboard>`. Unquoted `key=value` pairs (like `device=tablet`) are automatically quoted (`device="tablet"`). If a condition object includes `"rows"`, `glt.py` also generates a nested `<view type="body"><key_mapping>` mapping cells containing `"key_id"`.

---

## Non-Prime / Numeric Layouts (`keyboard_class`)

To target Gboard's number pad controller instead of `LatinPrimeKeyboard`, set `keyboard_class` to `LatinNumberKeyboard` and `session_states` to `"NONE"` (from [layouts/uk_09_numpad_basic.json](../layouts/uk_09_numpad_basic.json)):

```json
{
  "name": "uk_09_numpad_basic",
  "language": "en-UK",
  "variant": "uk_09_numpad_basic",
  "display_name": "UK 09: Number Pad (No Shift)",
  "keyboard_class": "com.google.android.apps.inputmethod.latin.keyboard.LatinNumberKeyboard",
  "initial_states": "LOCK_KEYBOARD",
  "session_states": "NONE",
  "candidate_text_size_ratio": 1.0,
  "rows": [
    [{"char": "1", "popup": ["¹", "½", "⅓", "¼"]}, {"char": "2"}, {"char": "3"}, {"char": "£"}, {"special": "DELETE", "weight": 1.2}],
    [{"char": "4"}, {"char": "5"}, {"char": "6"}, {"char": "+"}, {"special": "TAB", "weight": 1.2}],
    [{"char": "7"}, {"char": "8"}, {"char": "9"}, {"char": "/"}, {"char": "="}],
    [{"special": "SWITCH_SYMBOLS", "weight": 1.2}, {"char": "0"}, {"char": "."}, {"special": "SPACE", "weight": 1.5}, {"special": "ENTER", "weight": 1.3}]
  ]
}
```

Note: `glt.py compile` preserves Gboard's base prime motion handlers when `"PrimeKeyboard" in keyboard_class`. Non-prime classes (such as `LatinNumberKeyboard`) receive `override="motion_event_handler"` with `BasicMotionEventHandler`.
