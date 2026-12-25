# 03. Keys, Keycodes, Popups, Diacritics & Gestures

Each cell in `rows` or `alt_pages[...]` is a JSON object representing a character key, a `special` key, a `mode_toggle` button, or an empty `spacer`.

---

## Per-Key Property Reference

| Property | Type | Applies To | Description |
| :--- | :--- | :--- | :--- |
| `id` | String | Any non-spacer key | Optional unique key identifier referenced by `"target"` in `dynamic_rules` (`set`, `after`, `modes`, `rules`). |
| `char` | String | Char key | Base `PRESS` character or snippet. Also handles dotted-circle combining marks (see below). |
| `shift_char` | String | Char key | Character emitted on `SHIFT` state (`SHIFT`). |
| `caps_char` | String | Char key | Character emitted on `CAPS_LOCK` state (defaults to `shift_char`). |
| `alt_char` | String | Char key | Character emitted on `ALT` state. |
| `label` | String | Any key | Explicit visible keycap text. Overrides default icon on `special` keys when `"icon"` is not specified. Use `"\u00a0"` for blank `dynamic_layout` rest labels. |
| `icon` | String | Special key | Drawable reference override (for example `"@drawable/gl_ic_globe"`). |
| `special` | String | Special key | Named functional key from `SPECIAL_KEY_CONFIGS` (table below). |
| `weight` | Float | Any key | Horizontal layout weight inside the row (defaults to `1.0`, or special key default weight). |
| `spacer` | Boolean | Spacer cell | When `true`, leaves an unmapped empty slot (`@id/gl_sk_spacer`) with the given `weight`. |
| `keycode` | String | Char/Special | Explicit Gboard `KeyCode` (overrides automatic `ALPHABET`/`PLAIN_TEXT` choice or special key default). |
| `intention` | String | Char key | Explicit `PRESS` intention: `"DECODE"` (`"D"`) or `"COMMIT"` (`"C"`). |
| `data` | String | Special key | Explicit `<action data="...">` (most commonly `"SUB_CATEGORY_2"` or `"NORMAL"` on `SWITCH_SUB_CATEGORY`). |
| `states` | Object | Char key | State-specific overrides keyed by `"SHIFT"`, `"SHIFTED"`, `"CAPS_LOCK"`, `"CAPS"`, or `"ALT"`. |
| `popup` | Array | Char key | Items shown on long press (sets `popup_timing="ON_TOUCH"`). Overridden if `"long_press"` gesture is set. Automatically uppercased on `SHIFT`/`CAPS` when the shifted key changes case (`ß -> ẞ`). |
| `popup_labels` | Array | Char key | Visible labels paired 1:1 with `popup` entries (also auto-uppercased on `SHIFT`/`CAPS` unless overridden). |
| `shift_popup` | Array | Char key | Explicit long-press popup list for `SHIFT` (set `[]` to suppress popups on Shift). Overrides automatic popup uppercasing. |
| `shift_popup_labels` | Array | Char key | Visible labels paired 1:1 with `shift_popup` (or used on shifted auto-uppercased `popup`). |
| `caps_popup` | Array | Char key | Explicit long-press popup list for `CAPS`/`CAPS_LOCK` (falls back to `shift_popup`, or auto-uppercased `popup` if `caps_char != shift_char`). |
| `caps_popup_labels` | Array | Char key | Visible labels paired 1:1 with `caps_popup`. |
| `uppercase_popup` | Boolean | Char key | Per-key override (default `true`, or top-level layout `uppercase_popup`) controlling whether `popup` and `popup_labels` auto-uppercase on `SHIFT`/`CAPS`. |
| `popup_keycode` | String | Char key | `LONG_PRESS` keycode (defaults to `"PLAIN_TEXT"`). Set to `"ALPHABET"` for decoding popup letters/diacritics. |
| `popup_intention` | String / Array | Char key | `"DECODE"`, `"COMMIT"`, array (`["COMMIT", "DECODE"]`), or delimited shorthand (`"C,D,D"`). |
| `long_press`, `slide_up`, `slide_down`, `slide_left`, `slide_right`, `double_tap`, `down`, `up` | String | Any key | Gesture/event action (`GESTURE_KEYCODE_ALIASES`, `STANDARD_KEYCODES`, or literal committed text). |
| `dynamic` | Object / Array | Any non-spacer key | Inline runtime rule block (`after`, `modes`, `rules`, `auto_case`) bound automatically to this key (see [04-dynamic-keys.md](04-dynamic-keys.md)). |
| `dynamic_highlight` | Boolean | Char/Mode key | Set `true` to opt a key into stock `.label.dynamic.text-size-qwerty` accent styling (`@id/gl_sk_dyn_*`). `dynamic_rules` keys default to `false` (normal contrast). |
| `mode_toggle` | String | Mode key | Toggles a named mode defined in `dynamic_rules` or inline `dynamic` (`@gl_mode:<name>`; alias `mode_set`). See [04-dynamic-keys.md](04-dynamic-keys.md). |
| `dynamic_trigger` | String | Built-in dynamic | Raw PUA trigger sent to Gboard's `DynamicLayoutHandler` when `dynamic_layout` is active (see [04-dynamic-keys.md](04-dynamic-keys.md)). |
| `dynamic_samples` | Object | Built-in dynamic | Reference map of context prefix -> rendered output populated/used for preview and built-in `dynamic_layout`. |

---

## Automatic Keycode & Intention Resolution (`char`)

When `"keycode"` is omitted on a character key (`_resolve_char_action`, [glt.py](../glt.py#L711)):
1. Leading/embedded dotted circles (`◌`, `U+25CC`) are stripped for `<action data>` (unless the key is literally `"◌"` alone).
2. If all remaining characters in `data` are alphabetic letters or Unicode combining marks (`unicodedata.category(c).startswith("M")`) with at least one letter, **or** `data` is a single standalone Unicode diacritic mark (`U+0300`–`U+036F`, `U+1AB0`–`U+1AFF`, `U+1DC0`–`U+1DFF`, `U+20D0`–`U+20FF`, `U+FE20`–`U+FE2F`):
   - `keycode = "ALPHABET"`
   - `intention = "DECODE"` (unless overridden by `"intention"`).
3. Everything else (digits, punctuation, whitespace snippets, multi-word text):
   - `keycode = "PLAIN_TEXT"`
   - `intention = "COMMIT"` (unless overridden by `"intention"`).
4. If you set `"keycode"` manually:
   - `"ALPHABET"`, `"DEAD_KEY"`, and `"ALPHABET_LONG_PRESS"` default `"intention"` to `"DECODE"`.
   - All other explicit keycodes default `"intention"` to `"COMMIT"`.

### Custom Keycodes & Word Snippets

From [layouts/uk_10_custom_keycodes.json](../layouts/uk_10_custom_keycodes.json):

```json
[
  {"char": "colour", "label": "colour", "keycode": "PLAIN_TEXT", "intention": "COMMIT"},
  {"char": "cheers ", "label": "cheers", "keycode": "PLAIN_TEXT", "intention": "COMMIT"},
  {"char": "£", "keycode": "POUND", "intention": "COMMIT"},
  {"char": "@", "keycode": "AT", "intention": "COMMIT"},
  {"char": "=", "keycode": "EQUALS", "intention": "COMMIT"},
  {"char": "Home", "label": "Home", "keycode": "MOVE_HOME", "intention": "COMMIT"},
  {"char": "End", "label": "End", "keycode": "MOVE_END", "intention": "COMMIT"},
  {"char": "PgUp", "label": "Pg↑", "keycode": "PAGE_UP", "intention": "COMMIT"},
  {"char": "PgDn", "label": "Pg↓", "keycode": "PAGE_DOWN", "intention": "COMMIT"}
]
```

And multi-character keys can explicitly bind `ALPHABET` + `DECODE` or hardware keycodes (`COMMA`, `PERIOD`):

```json
[
  {"char": "q", "shift_char": "Q", "keycode": "ALPHABET", "intention": "DECODE"},
  {"char": ",", "keycode": "COMMA", "intention": "COMMIT", "weight": 0.9},
  {"char": ".", "keycode": "PERIOD", "intention": "COMMIT", "weight": 0.9}
]
```

---

## All 22 Built-in `special` Keys (`SPECIAL_KEY_CONFIGS`)

| `special` Value | Label / Icon | Keycode (`PRESS`) | Default Weight | Extra Actions / Built-in Behavior |
| :--- | :--- | :--- | :--- | :--- |
| `SHIFT` | `@drawable/gl_ic_shift` | `SHIFT_LEFT` | `1.5` | `action_on_down="true"`, `DOWN` (`SHIFT_DOWN`), `UP` (`SHIFT_UP`), `LONG_PRESS`/`DOUBLE_TAP` (`CAPS_LOCK`, `action_on_down`), default `slide_up: "CAPS_LOCK"`. |
| `DELETE` | `@drawable/gl_ic_backspace` | `DEL` | `1.5` | `repeatable="true"`, `UP` (`DELETE_FINISH`), default `slide_left: "DELETE_WORD"`. |
| `SPACE` | `" "` | `SPACE` | `4.5` | `data=" "`, default `long_press: "SWITCH_INPUT_METHOD"`. |
| `ENTER` | `@drawable/gl_ic_return` | `ENTER` | `1.5` | `disable_lift_to_tap="true"` (themed with native `IME_ACTION_*` states in `patch`). |
| `SWITCH_SYMBOLS` | `"?123"` | `SWITCH_TO_NON_PRIME_KEYBOARD` | `1.25` | `data="symbol"`, `action_on_down="true"`, `disable_lift_to_tap="true"`. |
| `SWITCH_ALPHA` | `"ABC"` | `SWITCH_KEYBOARD` | `1.25` | `data="prime"`, `action_on_down="true"`, `disable_lift_to_tap="true"`. |
| `SWITCH_DIGITS` | `"1234"` | `SWITCH_KEYBOARD` | `1.25` | `data="digit"`, `action_on_down="true"`, `disable_lift_to_tap="true"`. |
| `SWITCH_MORE_SYMBOLS` | `"=\\<"` | `SWITCH_KEYBOARD` | `1.25` | `data="symbol"`, `action_on_down="true"`, `disable_lift_to_tap="true"`. |
| `SWITCH_SUB_CATEGORY` | `"1/2"` | `SWITCH_SUB_CATEGORY` | `1.0` | Default `data="SUB_CATEGORY_2"` (override with `"data"` and `"label"`), `action_on_down="true"`, `disable_lift_to_tap="true"`. |
| `GLOBE_SWITCH` | `@drawable/gl_ic_globe` | `SWITCH_TO_NEXT_LANGUAGE` | `1.0` | `data="globe"`, `disable_lift_to_tap="true"`, default `long_press: "SHOW_SYSTEM_IME_PICKER"`. |
| `EMOJI` | `@drawable/gl_ic_emoji` | `SWITCH_KEYBOARD` | `1.0` | `data="smiley"`. |
| `VOICE` | `@drawable/gl_ic_mic` | `LAUNCH_VOICE_IME` | `1.0` | Opens voice input. |
| `CLIPBOARD` | `@drawable/gl_ic_clipboard` | `SWITCH_KEYBOARD` | `1.0` | `data="clipboard"`. |
| `SETTINGS` | `@drawable/gl_ic_settings` | `LAUNCH_PREFERENCE_ACTIVITY` | `1.0` | Opens Gboard settings. |
| `ONE_HANDED` | `@drawable/gl_ic_one_handed` | `SWITCH_TO_ONE_HANDED_MODE` | `1.0` | `data="2"`. |
| `FLOAT_KEYBOARD` | `@drawable/gl_ic_float_keyboard` | `SWITCH_KEYBOARD` | `1.0` | `data="floating_keyboard"`. |
| `TAB` | `"Tab"` | `TAB` | `1.25` | Text label. |
| `ESCAPE` | `"Esc"` | `ESCAPE` | `1.25` | Text label. |
| `ARROW_LEFT` | `"←"` | `DPAD_LEFT` | `1.0` | Cursor left. |
| `ARROW_RIGHT` | `"→"` | `DPAD_RIGHT` | `1.0` | Cursor right. |
| `ARROW_UP` | `"↑"` | `DPAD_UP` | `1.0` | Cursor up. |
| `ARROW_DOWN` | `"↓"` | `DPAD_DOWN` | `1.0` | Cursor down. |

Notes on `special` customization:
- Providing `"label"` without `"icon"` replaces the default icon with your text label.
- Specifying any gesture property (`"long_press"`, `"slide_up"`, etc.) on a `special` key overrides the config default (except `extra_actions` already bound in `SPECIAL_KEY_CONFIGS`, like `SHIFT` `LONG_PRESS`/`DOUBLE_TAP` and `DELETE` `UP`).
- See [layouts/uk_06_special_keys.json](../layouts/uk_06_special_keys.json) for a full showcase row combining all navigation, utility, and switcher keys.

---

## `STANDARD_KEYCODES` Reference

Valid keycode names recognized when resolving gestures (`_format_gesture_action`) or `export-json`:
- **Alphanumeric**: `"A"`–`"Z"` -> `KEYCODE_A`..`KEYCODE_Z`, `"0"`–`"9"` -> `KEYCODE_0`..`KEYCODE_9`.
- **Punctuation**: `,` (`COMMA`), `.` (`PERIOD`), `/` (`SLASH`), `;` (`SEMICOLON`), `'` (`APOSTROPHE`), `-` (`MINUS`), `=` (`EQUALS`), `[` (`LEFT_BRACKET`), `]` (`RIGHT_BRACKET`), `\` (`BACKSLASH`), `` ` `` (`GRAVE`), `+` (`PLUS`), `@` (`AT`), `#` (`POUND`), `*` (`STAR`).
- **Control & Navigation**: `SPACE`, `ENTER`, `DELETE` (`DEL`), `SHIFT` (`SHIFT_LEFT`), `TAB`, `ESCAPE`, `ARROW_LEFT` (`DPAD_LEFT`), `ARROW_RIGHT` (`DPAD_RIGHT`), `ARROW_UP` (`DPAD_UP`), `ARROW_DOWN` (`DPAD_DOWN`), `PAGE_UP`, `PAGE_DOWN`, `MOVE_HOME`, `MOVE_END`, `CAPS_LOCK`, `DELETE_WORD`.
- **Switches**: `SWITCH_SYMBOLS`, `SWITCH_ALPHA`, `SWITCH_DIGITS`, `SWITCH_MORE_SYMBOLS`, `EMOJI`, `VOICE`, `CLIPBOARD`, `SETTINGS`, `ONE_HANDED`, `FLOAT_KEYBOARD`, `GLOBE_SWITCH`.

---

## Popups & Delimiters (`popup`, `popup_labels`, `popup_keycode`, `popup_intention`)

From [layouts/uk_02_popups.json](../layouts/uk_02_popups.json):

```json
[
  {
    "char": "q",
    "shift_char": "Q",
    "popup": ["1", "!", "£", "€", "$", "¥", "₹"]
  },
  {
    "char": "e",
    "shift_char": "E",
    "popup": ["3", "é", "è", "ê", "ë", "ē"],
    "popup_labels": ["3", "é ac", "è gr", "ê cf", "ë um", "ē mc"],
    "popup_keycode": "ALPHABET",
    "popup_intention": ["COMMIT", "DECODE", "DECODE", "DECODE", "DECODE", "DECODE"]
  },
  {
    "char": "u",
    "shift_char": "U",
    "popup": ["7", "ú", "ù", "û", "ü", "ū"],
    "popup_keycode": "ALPHABET",
    "popup_intention": "C,D,D,D,D,D"
  },
  {
    "char": ",",
    "shift_char": ";",
    "popup": [";", "|", "‚", "„", ","]
  }
]
```

Important behavior in `glt.py`:
- **Automatic `SHIFT` / `CAPS` popup uppercasing (`_uppercase_popup_items`)**: Whenever a key changes character in `SHIFT` or `CAPS`, `popup` and `popup_labels` are automatically uppercased (`"á"` -> `"Á"`, `"ß"` -> `"ẞ"`), while preserving `@`/`?` references, `http://`/`https://` URLs, and `.tld` domain tokens (such as `.com` / `.co.uk`). Override per state via `"shift_popup"` / `"shift_popup_labels"` / `"caps_popup"` / `"caps_popup_labels"`, suppress with `"shift_popup": []`, or opt out via `"uppercase_popup": false` on a key or layout. `GboardLayoutDecompiler` omits redundant auto-uppercased `shift_popup` arrays while preserving custom `shift_popup` / `caps_popup` differences on round-trip.
- **Non-colliding `splitter`**: `_pick_splitter` tries `,`, `;`, `|`, `/`, `~`, `§` in order across all `BASE`, `SHIFT`, `CAPS`, and `states` popups/labels in `rows` and `alt_pages`, picking the first delimiter absent from every popup item and emitting `<softkey_list splitter="...">` (which Gboard reads only on `<softkey_list>`). That allows `,`, `;`, and `|` inside `"popup"` arrays without breaking parsing (e.g. `uk_02_popups.json` picks `"/"`).
- **`popup_intention`**: Accepts a single string (`"DECODE"`, `"COMMIT"`), a list (`["COMMIT", "DECODE", ...]`), or shorthand strings using `"C"`/`"D"` separated by commas/pipes (`"C,D,D,D,D,D"`). If all items share the same intention, it collapses to one token.
- **Default `popup_keycode`**: If omitted, `LONG_PRESS` popups use `PLAIN_TEXT` + `COMMIT`. Set `"popup_keycode": "ALPHABET"` when popup items should feed Gboard's decoder (`DECODE`).
- **`long_press` precedence**: If a key sets `"long_press"`, it fills the `LONG_PRESS` action slot and `"popup"` is ignored for that key.

---

## Dotted-Circle Combining Diacritics (`◌`)

When designing dead-key or combining-mark keyboards, you want the keycap to show a readable dotted circle (`◌́`) while committing only the bare Unicode combining mark (`"\u0301"`).

`_split_diacritic_char_and_label` handles this automatically (from [layouts/uk_05_diacritics.json](../layouts/uk_05_diacritics.json)):

```json
[
  {"char": "◌́", "intention": "DECODE", "popup": ["◌́", "◌̋", "◌́"], "popup_keycode": "ALPHABET"},
  {"char": "◌̃", "intention": "DECODE", "popup": ["◌̃", "◌̰", "◌͠◌"], "popup_keycode": "ALPHABET"},
  {"char": "◌̊", "intention": "DECODE", "popup": ["◌̊", "◌̥", "°"], "popup_keycode": "ALPHABET", "popup_intention": "D,D,C"},
  {"char": "◌", "intention": "COMMIT", "label": "◌"}
]
```

What `glt.py` generates:
- `"◌́"` -> `<action data="\u0301" .../>` with `<label value="◌́"/>`.
- `"◌͠◌"` -> `<action data="\u0360" .../>` (double-combining inverted breve) with `<label value="◌͠◌"/>`.
- Bare combining mark input (`"\u0301"` without `"label"`) -> keeps `"\u0301"` in `<action data>` and auto-synthesizes `"◌́"` (or `"◌\u0361◌"` / `"◌\u035c◌"` for `U+0361`/`U+035C`) as the visible `<label>`.
- Literal `"◌"` alone -> stripped result is empty, so `"◌"` itself is kept in both `<action data="◌">` and `<label value="◌"/>`.

---

## Gestures & Flicks

Supported event keys on any cell (`VALID_ACTION_TYPES`):
- `long_press`
- `slide_up`, `slide_down`, `slide_left`, `slide_right`
- `double_tap`
- `down`, `up`

Supported values:
1. **`GESTURE_KEYCODE_ALIASES`**:
   - `"CAPS_LOCK"` (`action_on_down="true"`)
   - `"LOCK_SHIFT"` (`action_on_down="true"`)
   - `"UNLOCK_SHIFT"` (`action_on_down="true"`)
   - `"DELETE_WORD"`
   - `"CLEAR_ALL"`
   - `"SWITCH_INPUT_METHOD"` / `"SHOW_SYSTEM_IME_PICKER"` (`data="globe"`, `action_on_down="true"`)
   - `"LAUNCH_VOICE_IME"`
   - `"LAUNCH_PREFERENCE_ACTIVITY"` (`data=""`)
2. **Any `STANDARD_KEYCODES` key name** (for example `"TAB"`, `"ARROW_LEFT"`, `"ARROW_RIGHT"`, `"ENTER"`, `"DELETE"`).
3. **Any other string**: Compiled as literal committed text (`keycode="PLAIN_TEXT"`, `data="<value>"`, `intention="COMMIT"`), such as `"slide_up": "1"` or `"double_tap": ". "`.

Example from [layouts/uk_03_gestures.json](../layouts/uk_03_gestures.json):

```json
[
  {"char": "q", "shift_char": "Q", "slide_up": "1", "slide_down": "!"},
  {"char": "c", "shift_char": "C", "slide_up": "©", "long_press": "LAUNCH_PREFERENCE_ACTIVITY"},
  {"special": "SHIFT", "weight": 1.3, "slide_up": "CAPS_LOCK", "slide_down": "UNLOCK_SHIFT", "double_tap": "LOCK_SHIFT"},
  {"special": "DELETE", "weight": 1.5, "slide_left": "DELETE_WORD", "slide_up": "CLEAR_ALL"},
  {"special": "SPACE", "weight": 3.8, "slide_up": "LAUNCH_VOICE_IME", "double_tap": ". "}
]
```
