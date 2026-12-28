#!/usr/bin/env python3
"""
gboard_layout_tool: Gboard Layout Tool & Apktool Patcher

Create, validate, preview, compile, extract, decompile, and patch custom
Gboard keyboard layouts using Apktool decode/rebuild.

License: MIT
"""

import os
import re
import io
import sys
import json
import struct
import shutil
import zipfile
import argparse
import subprocess
import unicodedata
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Dict, List, Any, Optional, Tuple, Set

# Genuine Gboard / Android KeyEvent keycode names accepted by Gboard's KeyCode lookup (Lafuv / Lafrv)
STANDARD_KEYCODES = {
    # Alphabetic (A-Z exist in Lafuv without KEYCODE_ prefix; ALPHABET is Gboard's primary decoding letter code)
    **{chr(c): f"KEYCODE_{chr(c)}" for c in range(ord("A"), ord("Z") + 1)},

    # Numbers
    **{str(d): f"KEYCODE_{d}" for d in range(10)},

    # Punctuation supported directly by Android/Gboard KeyCodes (others map via PLAIN_TEXT + intention="COMMIT")
    ",": "COMMA",
    ".": "PERIOD",
    "/": "SLASH",
    ";": "SEMICOLON",
    "'": "APOSTROPHE",
    "-": "MINUS",
    "=": "EQUALS",
    "[": "LEFT_BRACKET",
    "]": "RIGHT_BRACKET",
    "\\": "BACKSLASH",
    "`": "GRAVE",
    "+": "PLUS",
    "@": "AT",
    "#": "POUND",
    "*": "STAR",

    # Navigation & Control
    "SPACE": "SPACE",
    "ENTER": "ENTER",
    "DELETE": "DEL",
    "SHIFT": "SHIFT_LEFT",
    "TAB": "TAB",
    "ESCAPE": "ESCAPE",
    "ARROW_LEFT": "DPAD_LEFT",
    "ARROW_RIGHT": "DPAD_RIGHT",
    "ARROW_UP": "DPAD_UP",
    "ARROW_DOWN": "DPAD_DOWN",
    "PAGE_UP": "PAGE_UP",
    "PAGE_DOWN": "PAGE_DOWN",
    "MOVE_HOME": "MOVE_HOME",
    "MOVE_END": "MOVE_END",

    # Gboard Special View Switches & Functions (all verified against Lafuv)
    "SWITCH_SYMBOLS": "SWITCH_TO_NON_PRIME_KEYBOARD",
    "SWITCH_ALPHA": "SWITCH_KEYBOARD",
    "SWITCH_DIGITS": "SWITCH_KEYBOARD",
    "SWITCH_MORE_SYMBOLS": "SWITCH_KEYBOARD",
    "EMOJI": "SWITCH_KEYBOARD",
    "VOICE": "LAUNCH_VOICE_IME",
    "CLIPBOARD": "SWITCH_KEYBOARD",
    "SETTINGS": "LAUNCH_PREFERENCE_ACTIVITY",
    "ONE_HANDED": "SWITCH_TO_ONE_HANDED_MODE",
    "FLOAT_KEYBOARD": "SWITCH_KEYBOARD",
    "GLOBE_SWITCH": "SWITCH_TO_NEXT_LANGUAGE",
    "CAPS_LOCK": "CAPS_LOCK",
    "DELETE_WORD": "DELETE_WORD",
}

# Known Gboard command keycodes referenced by name in gesture properties (slide_up, slide_left, long_press)
GESTURE_KEYCODE_ALIASES = {
    "CAPS_LOCK": ("CAPS_LOCK", None, True),
    "LOCK_SHIFT": ("LOCK_SHIFT", None, True),
    "UNLOCK_SHIFT": ("UNLOCK_SHIFT", None, True),
    "DELETE_WORD": ("DELETE_WORD", None, False),
    "CLEAR_ALL": ("CLEAR_ALL", None, False),
    "SWITCH_INPUT_METHOD": ("SHOW_SYSTEM_IME_PICKER", "globe", True),
    "SHOW_SYSTEM_IME_PICKER": ("SHOW_SYSTEM_IME_PICKER", "globe", True),
    "LAUNCH_VOICE_IME": ("LAUNCH_VOICE_IME", None, False),
    "LAUNCH_PREFERENCE_ACTIVITY": ("LAUNCH_PREFERENCE_ACTIVITY", "", False),
}

# State bitmask constants (from Gboard KeyboardState bitfield)
STATE_BITMASKS = {
    "BASE": 0x0,
    "NONE": 0x0,
    "SHIFT": 0x1,
    "SHIFTED": 0x1,
    "CAPS": 0x20000000000,
    "CAPS_LOCK": 0x60000000000,
    "ALT": 0x4,
}

# Default configurations for special keys using self-contained @drawable/gl_ic_* assets
SPECIAL_KEY_CONFIGS = {
    "SHIFT": {
        "label": "",
        "icon": "@drawable/gl_ic_shift",
        "keycode": "SHIFT_LEFT",
        "action_on_down": True,
        "extra_actions": [
            {"type": "DOWN", "keycode": "SHIFT_DOWN"},
            {"type": "UP", "keycode": "SHIFT_UP"},
            {"type": "LONG_PRESS", "keycode": "CAPS_LOCK", "action_on_down": True},
            {"type": "DOUBLE_TAP", "keycode": "CAPS_LOCK", "action_on_down": True},
        ],
        "default_weight": 1.5,
        "id_prefix": "key_pos_shift",
        "slide_up": "CAPS_LOCK",
    },
    "DELETE": {
        "label": "",
        "icon": "@drawable/gl_ic_backspace",
        "keycode": "DEL",
        "repeatable": True,
        "extra_actions": [
            {"type": "UP", "keycode": "DELETE_FINISH"},
        ],
        "default_weight": 1.5,
        "id_prefix": "key_pos_del",
        "slide_left": "DELETE_WORD",
    },
    "SPACE": {
        "label": " ",
        "icon": None,
        "keycode": "SPACE",
        "data": " ",
        "default_weight": 4.5,
        "id_prefix": "key_pos_space",
        "long_press": "SWITCH_INPUT_METHOD",
    },
    "ENTER": {
        "label": "",
        "icon": "@drawable/gl_ic_return",
        "keycode": "ENTER",
        "disable_lift_to_tap": True,
        "default_weight": 1.5,
        "id_prefix": "key_pos_enter",
    },
    "SWITCH_SYMBOLS": {
        "label": "?123",
        "icon": None,
        "keycode": "SWITCH_TO_NON_PRIME_KEYBOARD",
        "data": "symbol",
        "action_on_down": True,
        "disable_lift_to_tap": True,
        "default_weight": 1.25,
        "id_prefix": "key_pos_switch_symbol",
    },
    "SWITCH_ALPHA": {
        "label": "ABC",
        "icon": None,
        "keycode": "SWITCH_KEYBOARD",
        "data": "prime",
        "action_on_down": True,
        "disable_lift_to_tap": True,
        "default_weight": 1.25,
        "id_prefix": "key_pos_switch_alpha",
    },
    "SWITCH_DIGITS": {
        "label": "1234",
        "icon": None,
        "keycode": "SWITCH_KEYBOARD",
        "data": "digit",
        "action_on_down": True,
        "disable_lift_to_tap": True,
        "default_weight": 1.25,
        "id_prefix": "key_pos_switch_digit",
    },
    "SWITCH_MORE_SYMBOLS": {
        "label": "=\\<",
        "icon": None,
        "keycode": "SWITCH_KEYBOARD",
        "data": "symbol",
        "action_on_down": True,
        "disable_lift_to_tap": True,
        "default_weight": 1.25,
        "id_prefix": "key_pos_switch_more_symbol",
    },
    "EMOJI": {
        "label": "",
        "icon": "@drawable/gl_ic_emoji",
        "keycode": "SWITCH_KEYBOARD",
        "data": "smiley",
        "default_weight": 1.0,
        "id_prefix": "key_pos_emoji",
    },
    "VOICE": {
        "label": "",
        "icon": "@drawable/gl_ic_mic",
        "keycode": "LAUNCH_VOICE_IME",
        "default_weight": 1.0,
        "id_prefix": "key_pos_voice",
    },
    "CLIPBOARD": {
        "label": "",
        "icon": "@drawable/gl_ic_clipboard",
        "keycode": "SWITCH_KEYBOARD",
        "data": "clipboard",
        "default_weight": 1.0,
        "id_prefix": "key_pos_clipboard",
    },
    "SETTINGS": {
        "label": "",
        "icon": "@drawable/gl_ic_settings",
        "keycode": "LAUNCH_PREFERENCE_ACTIVITY",
        "data": "",
        "default_weight": 1.0,
        "id_prefix": "key_pos_settings",
    },
    "ONE_HANDED": {
        "label": "",
        "icon": "@drawable/gl_ic_one_handed",
        "keycode": "SWITCH_TO_ONE_HANDED_MODE",
        "data": "2",
        "default_weight": 1.0,
        "id_prefix": "key_pos_one_handed",
    },
    "FLOAT_KEYBOARD": {
        "label": "",
        "icon": "@drawable/gl_ic_float_keyboard",
        "keycode": "SWITCH_KEYBOARD",
        "data": "floating_keyboard",
        "default_weight": 1.0,
        "id_prefix": "key_pos_float",
    },
    "GLOBE_SWITCH": {
        "label": "",
        "icon": "@drawable/gl_ic_globe",
        "keycode": "SWITCH_TO_NEXT_LANGUAGE",
        "data": "globe",
        "disable_lift_to_tap": True,
        "play_media_effect_on_release": False,
        "default_weight": 1.0,
        "id_prefix": "key_pos_globe",
        "long_press": "SHOW_SYSTEM_IME_PICKER",
    },
    "TAB": {
        "label": "Tab",
        "icon": None,
        "keycode": "TAB",
        "default_weight": 1.25,
        "id_prefix": "key_pos_tab",
    },
    "ESCAPE": {
        "label": "Esc",
        "icon": None,
        "keycode": "ESCAPE",
        "default_weight": 1.25,
        "id_prefix": "key_pos_esc",
    },
    "ARROW_LEFT": {
        "label": "←",
        "icon": None,
        "keycode": "DPAD_LEFT",
        "default_weight": 1.0,
        "id_prefix": "key_pos_arrow_left",
    },
    "ARROW_RIGHT": {
        "label": "→",
        "icon": None,
        "keycode": "DPAD_RIGHT",
        "default_weight": 1.0,
        "id_prefix": "key_pos_arrow_right",
    },
    "ARROW_UP": {
        "label": "↑",
        "icon": None,
        "keycode": "DPAD_UP",
        "default_weight": 1.0,
        "id_prefix": "key_pos_arrow_up",
    },
    "ARROW_DOWN": {
        "label": "↓",
        "icon": None,
        "keycode": "DPAD_DOWN",
        "default_weight": 1.0,
        "id_prefix": "key_pos_arrow_down",
    },
    "SWITCH_SUB_CATEGORY": {
        "label": "1/2",
        "icon": None,
        "keycode": "SWITCH_SUB_CATEGORY",
        "data": "SUB_CATEGORY_2",
        "action_on_down": True,
        "disable_lift_to_tap": True,
        "default_weight": 1.0,
        "id_prefix": "key_pos_subcat",
    },
}

VALID_ACTION_TYPES = [
    "PRESS", "LONG_PRESS", "DOWN", "UP",
    "SLIDE_LEFT", "SLIDE_RIGHT", "SLIDE_UP", "SLIDE_DOWN", "DOUBLE_TAP"
]

# XML content for self-contained vector assets and softkey layouts
SELF_CONTAINED_ASSETS = {
    "res/drawable/gl_ic_shift.xml": """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
  <path
      android:fillColor="#FFFFFFFF"
      android:pathData="M12,4l-8,8h5v8h6v-8h5z"/>
</vector>
""",
    "res/drawable/gl_ic_backspace.xml": """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
  <path
      android:fillColor="#FFFFFFFF"
      android:pathData="M22,3H7c-0.69,0 -1.23,0.35 -1.59,0.88L0,12l5.41,8.11c0.36,0.53 0.9,0.89 1.59,0.89h15c1.1,0 2,-0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2zm-3,12.59L17.59,17 14,13.41 10.41,17 9,15.59 12.59,12 9,8.41 10.41,7 14,10.59 17.59,7 19,8.41 15.41,12 19,15.59z"/>
</vector>
""",
    "res/drawable/gl_ic_return.xml": """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
  <path
      android:fillColor="#FFFFFFFF"
      android:pathData="M19,7v4H5.83l3.58,-3.59L8,6l-6,6 6,6 1.41,-1.41L5.83,13H21V7h-2z"/>
</vector>
""",
    "res/drawable/gl_ic_emoji.xml": """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
  <path
      android:fillColor="#FFFFFFFF"
      android:pathData="M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8zm3.5,-9c0.83,0 1.5,-0.67 1.5,-1.5S16.33,8 15.5,8 14,8.67 14,9.5s0.67,1.5 1.5,1.5zm-7,0c0.83,0 1.5,-0.67 1.5,-1.5S9.33,8 8.5,8 7,8.67 7,9.5 7.67,11 8.5,11zm3.5,6.5c2.33,0 4.31,-1.46 5.11,-3.5H6.89c0.8,2.04 2.78,3.5 5.11,3.5z"/>
</vector>
""",
    "res/drawable/gl_ic_globe.xml": """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="960"
    android:viewportHeight="960">
  <path
      android:fillColor="#FFFFFFFF"
      android:pathData="M325,848.5q-73-31.5-127.5-86T111.5,635T80,479.5t31.5-155t86-127t127.5-86T480.5,80t155,31.5t127,86t86,127t31.5,155T848.5,635t-86,127.5t-127,86T480.5,880T325,848.5ZM480,798q26-36 45-75t31-83H404q12,44 31,83t45,75ZM376,782q-18-33-31.5-68.5T322,640H204q29,50 72.5,87T376,782Zm208,0q56-18 99.5-55T756,640H638q-9,38-22.5,73.5T584,782ZM170,560H306q-3-20-4.5-39.5T300,480t1.5-40.5T306,400H170q-5,20-7.5,39.5T160,480t2.5,40.5T170,560Zm216,0H574q3-20 4.5-39.5T580,480t-1.5-40.5T574,400H386q-3,20-4.5,39.5T380,480t1.5,40.5T386,560Zm268,0H790q5-20 7.5-39.5T800,480t-2.5-40.5T790,400H654q3,20 4.5,39.5T660,480t-1.5,40.5T654,560ZM638,320H756q-29-50-72.5-87T584,178q18,33 31.5,68.5T638,320Zm-234,0H556q-12-44-31-83t-45-75q-26,36-45,75t-31,83Zm-200,0H322q9-38 22.5-73.5T376,178q-56,18-99.5,55T204,320Z"/>
</vector>
""",
    "res/drawable/gl_ic_mic.xml": """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
  <path
      android:fillColor="#FFFFFFFF"
      android:pathData="M12,14c1.66,0 3,-1.34 3,-3V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3zm5.3,-3c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11H5c0,3.41 2.72,6.23 6,6.72V21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z"/>
</vector>
""",
    "res/drawable/gl_ic_clipboard.xml": """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
  <path
      android:fillColor="#FFFFFFFF"
      android:pathData="M19,2h-4.18C14.4,0.84 13.3,0 12,0c-1.3,0 -2.4,0.84 -2.82,2H5c-1.1,0 -2,0.9 -2,2v16c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zm-7,0c0.55,0 1,0.45 1,1s-0.45,1 -1,1 -1,-0.45 -1,-1 0.45,-1 1,-1zm7,18H5V4h2v3h10V4h2v16z"/>
</vector>
""",
    "res/drawable/gl_ic_settings.xml": """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
  <path
      android:fillColor="#FFFFFFFF"
      android:pathData="M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94 0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6 3.6,1.62 3.6,3.6 -1.62,3.6 -3.6,3.6z"/>
</vector>
""",
    "res/drawable/gl_ic_one_handed.xml": """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
  <path
      android:fillColor="#FFFFFFFF"
      android:pathData="M19,3H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2zm0,16H5V5h14v14zM7,10h6v6H7v-6z"/>
</vector>
""",
    "res/drawable/gl_ic_float_keyboard.xml": """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
  <path
      android:fillColor="#FFFFFFFF"
      android:pathData="M19,11h-8v6h8v-6zm4,8V4.98C23,3.88 22.1,3 21,3H3c-1.1,0 -2,0.88 -2,1.98V19c0,1.1 0.9,2 2,2h18c1.1,0 2,-0.9 2,-2zm-2,0.02H3V4.97h18v14.05z"/>
</vector>
""",
    "res/drawable/gl_key_bg.xml": """<?xml version="1.0" encoding="utf-8"?>
<ripple xmlns:android="http://schemas.android.com/apk/res/android"
    android:color="#33888888">
    <item>
        <shape android:shape="rectangle">
            <solid android:color="#1F808080"/>
            <corners android:radius="6dp"/>
        </shape>
    </item>
</ripple>
""",
    "res/layout/gl_softkey_standard.xml": """<?xml version="1.0" encoding="utf-8"?>
<merge xmlns:android="http://schemas.android.com/apk/res/android">
    <TextView
        android:id="@id/gl_softkey_label"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:gravity="center"
        android:textSize="20sp"
        android:textColor="?android:attr/textColorPrimary"
        android:visibility="gone"/>
    <ImageView
        android:id="@id/gl_softkey_icon"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:padding="10dp"
        android:scaleType="centerInside"
        android:tint="?android:attr/textColorPrimary"
        android:visibility="gone"/>
</merge>
"""
}


def _is_standalone_diacritic_mark(ch: str) -> bool:
    """Returns True for standalone Unicode Combining Diacritical Marks rendered on a dotted circle."""
    if not ch or len(ch) != 1:
        return False
    cp = ord(ch)
    return (
        (0x0300 <= cp <= 0x036F)
        or (0x1AB0 <= cp <= 0x1AFF)
        or (0x1DC0 <= cp <= 0x1DFF)
        or (0x20D0 <= cp <= 0x20FF)
        or (0xFE20 <= cp <= 0xFE2F)
    )


def _split_diacritic_char_and_label(raw_char: Any, raw_label: Optional[Any] = None) -> Tuple[str, Optional[str]]:
    """
    Separates dotted-circle visual placeholders (U+25CC) from actual combining/modifier action data.
    Ensures literal '◌' never leaks into committed <action data="..."> unless the key literally represents '◌' alone.
    """
    ch_s = "" if raw_char is None else str(raw_char)
    lbl_s = None if raw_label is None else str(raw_label)
    if ch_s and "\u25cc" in ch_s:
        stripped = ch_s.replace("\u25cc", "")
        if stripped:
            vis_lbl = lbl_s if (lbl_s is not None and lbl_s != "") else ch_s
            return stripped, vis_lbl
    if lbl_s is not None and lbl_s != "":
        return ch_s, lbl_s
    if ch_s and _is_standalone_diacritic_mark(ch_s[0]):
        if len(ch_s) == 1 and ord(ch_s[0]) in (0x0361, 0x035C):
            return ch_s, f"\u25cc{ch_s}\u25cc"
        return ch_s, f"\u25cc{ch_s}"
    return ch_s, None


def _split_diacritic_popups(
    popups: List[Any],
    popup_labels: Optional[List[Any]] = None,
) -> Tuple[List[str], List[str], bool]:
    """Normalizes popup tokens into (data_tokens, label_tokens, has_custom_labels)."""
    data_list: List[str] = []
    label_list: List[str] = []
    has_custom = False
    for idx, raw_p in enumerate(popups):
        raw_pl = popup_labels[idx] if (popup_labels and idx < len(popup_labels)) else None
        p_data, p_lbl = _split_diacritic_char_and_label(raw_p, raw_pl)
        lbl_out = p_lbl if p_lbl is not None else p_data
        data_list.append(p_data)
        label_list.append(lbl_out)
        if lbl_out != p_data:
            has_custom = True
    return data_list, label_list, has_custom


def _normalize_intention_token(raw_intent: Optional[Any]) -> Optional[str]:
    if raw_intent is None:
        return None
    s = str(raw_intent).strip()
    if not s:
        return None
    up = s.upper()
    if up == "D":
        return "DECODE"
    if up == "C":
        return "COMMIT"
    return up if up in ("DECODE", "COMMIT") else s


def _normalize_intention_list(
    raw_intent: Optional[Any],
    splitter: str = ",",
    popup_count: Optional[int] = None,
) -> List[str]:
    """Normalizes popup intention specs into standard tokens."""
    if raw_intent is None:
        return []
    if isinstance(raw_intent, (list, tuple)):
        raw_items = [str(x) for x in raw_intent]
    else:
        text = str(raw_intent).strip()
        if not text:
            return []
        seps = {c for c in (splitter or "") if c and c != "\\"} | {",", "|"}
        sep_re = "[" + "".join(re.escape(c) for c in sorted(seps)) + "]"
        raw_items = re.split(sep_re, text)
    tokens = [t for t in (_normalize_intention_token(it) for it in raw_items) if t]
    if popup_count is not None and popup_count > 0 and len(tokens) > popup_count:
        tokens = tokens[:popup_count]
    if len(tokens) > 1 and len(set(tokens)) == 1:
        return [tokens[0]]
    return tokens


def _display_width(text: str) -> int:
    """Computes monospace terminal cell width while ignoring zero-width/combining marks."""
    w = 0
    for ch in text:
        if unicodedata.category(ch).startswith("M") or ch in ("\u200b", "\u200c", "\u200d", "\ufe0e", "\ufe0f"):
            continue
        w += 2 if unicodedata.east_asian_width(ch) in ("W", "F") else 1
    return w


class GboardLayoutCompiler:
    def __init__(self, layout_spec: Dict[str, Any]):
        self.spec = layout_spec
        self.name = layout_spec.get("name", "custom_layout")
        self.language = layout_spec.get("language", "en")
        self.variant = layout_spec.get("variant", self.name.lower().replace(" ", "_"))
        self.display_name = layout_spec.get("display_name", self.name.replace("_", " ").title())
        self.keyboard_class = layout_spec.get("keyboard_class", "com.google.android.apps.inputmethod.latin.keyboard.LatinPrimeKeyboard")
        self.initial_states = layout_spec.get("initial_states", "LOCK_KEYBOARD")
        self.session_states = layout_spec.get("session_states", "CAPS_LOCK")
        self.persistent_states = layout_spec.get("persistent_states", None)
        self.persistent_states_pref_key = layout_spec.get("persistent_states_pref_key", None)
        self.candidate_text_size_ratio = float(layout_spec.get("candidate_text_size_ratio", 1.0))
        self.recent_key_type = layout_spec.get("recent_key_type", None)
        self.recent_key_layout = layout_spec.get("recent_key_layout", None)
        self.dynamic_layout = layout_spec.get("dynamic_layout", None)
        self.keyevent_interpreter = layout_spec.get("keyevent_interpreter", None)
        self.pk_language_tag = layout_spec.get("pk_language_tag", None)
        self.pk_layout_type = layout_spec.get("pk_layout_type", None)
        self.alt_pages = layout_spec.get("alt_pages", {})
        self.rows = layout_spec.get("rows", [])
        self.conditions = layout_spec.get("conditions", [])

    def _escape_xml(self, text: Any) -> str:
        if text is None:
            return ""
        return (str(text)
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace('"', "&quot;")
                .replace("'", "&apos;"))

    def _escape_aapt_literal(self, text: Any) -> str:
        """Escapes XML entities and leading '@'/'?' so aapt2 treats literals as strings."""
        escaped = self._escape_xml(text)
        if escaped.startswith(("@", "?")):
            return "\\" + escaped
        return escaped

    def _pick_splitter(self, candidates: List[List[str]]) -> str:
        """Selects a popup list delimiter that does not appear inside any popup item."""
        all_items = [str(item) for grp in candidates for item in grp]
        for delim in (",", ";", "|", "/", "~", "§"):
            if all(delim not in item for item in all_items):
                return delim
        return ","

    def _resolve_char_action(self, char_val: str, explicit_keycode: Optional[str] = None,
                             explicit_intention: Optional[str] = None) -> tuple:
        """Resolves valid Gboard (keycode, intention, data) for character, diacritic, and Indic keys."""
        clean_data, _ = _split_diacritic_char_and_label(char_val)
        norm_intent = _normalize_intention_token(explicit_intention)
        if explicit_keycode and explicit_keycode != "KEYCODE_UNKNOWN":
            kc_u = explicit_keycode.strip().upper()
            default_intent = "DECODE" if kc_u in ("ALPHABET", "DEAD_KEY", "ALPHABET_LONG_PRESS") else "COMMIT"
            return explicit_keycode, (norm_intent or default_intent), clean_data
        if clean_data and (
            (all(c.isalpha() or unicodedata.category(c).startswith("M") for c in clean_data) and any(c.isalpha() for c in clean_data))
            or (len(clean_data) == 1 and _is_standalone_diacritic_mark(clean_data[0]))
        ):
            return "ALPHABET", (norm_intent or "DECODE"), clean_data
        return "PLAIN_TEXT", (norm_intent or "COMMIT"), clean_data

    def _format_action_tag(self, action_type: str, keycode: str, data: Optional[str] = None,
                           intention: Optional[str] = None, popup_label: Optional[str] = None,
                           action_on_down: bool = False, repeatable: bool = False) -> str:
        """Formats a single valid Gboard <action .../> element."""
        attrs = [f'type="{self._escape_xml(action_type)}"', f'keycode="{self._escape_xml(keycode)}"']
        if data is not None:
            attrs.append(f'data="{self._escape_aapt_literal(data)}"')
        if intention:
            attrs.append(f'intention="{self._escape_xml(intention)}"')
        if popup_label is not None:
            attrs.append(f'popup_label="{self._escape_aapt_literal(popup_label)}"')
        if action_on_down:
            attrs.append('action_on_down="true"')
        if repeatable:
            attrs.append('repeatable="true"')
        return f'          <action {" ".join(attrs)}/>'

    def _format_gesture_action(self, action_type: str, raw_value: Any) -> str:
        """Formats a gesture action (slide_up, slide_left, long_press) using valid Gboard attributes."""
        val_str = str(raw_value)
        if val_str in GESTURE_KEYCODE_ALIASES:
            kc, data, on_down = GESTURE_KEYCODE_ALIASES[val_str]
            return self._format_action_tag(action_type, kc, data=data, action_on_down=on_down)
        if val_str in STANDARD_KEYCODES:
            return self._format_action_tag(action_type, STANDARD_KEYCODES[val_str])
        return self._format_action_tag(action_type, "PLAIN_TEXT", data=val_str, intention="COMMIT")

    def compile_body_layout_xml(self) -> str:
        """
        Generates the Android SoftKeyboardView body layout XML (res/layout/gl_keyboard_body_<variant>.xml)
        matching Gboard's native row/weight/SoftKeyView hierarchy.
        """
        lines = [
            '<?xml version="1.0" encoding="utf-8"?>',
            '<com.google.android.libraries.inputmethod.widgets.SoftKeyboardView',
            '    xmlns:android="http://schemas.android.com/apk/res/android"',
            '    android:layout_width="match_parent"',
            '    android:layout_height="240dp"',
            '    android:paddingStart="2dp"',
            '    android:paddingEnd="2dp"',
            '    android:paddingTop="4dp"',
            '    android:paddingBottom="4dp">',
            '  <LinearLayout',
            '      android:id="@id/input_area"',
            '      android:layout_width="match_parent"',
            '      android:layout_height="match_parent"',
            '      android:orientation="vertical"',
            '      android:baselineAligned="false">'
        ]
        for r_idx, row in enumerate(self.rows):
            row_weights = []
            for key in row:
                special = key.get("special")
                default_w = SPECIAL_KEY_CONFIGS[special]["default_weight"] if (special and special in SPECIAL_KEY_CONFIGS) else 1.0
                row_weights.append(float(key.get("weight", default_w)))
            weight_sum = sum(row_weights) or float(len(row) or 1)
            lines.append('    <LinearLayout')
            lines.append('        android:layout_width="match_parent"')
            lines.append('        android:layout_height="0dp"')
            lines.append('        android:layout_weight="1"')
            lines.append('        android:orientation="horizontal"')
            lines.append(f'        android:weightSum="{weight_sum:.2f}">')
            for c_idx, weight in enumerate(row_weights):
                lines.append('      <com.google.android.libraries.inputmethod.widgets.SoftKeyView')
                lines.append(f'          android:id="@id/gl_key_{r_idx}_{c_idx}"')
                lines.append('          android:layout_width="0dp"')
                lines.append('          android:layout_height="match_parent"')
                lines.append('          android:layout_margin="2dp"')
                lines.append(f'          android:layout_weight="{weight:.2f}"')
                lines.append('          android:background="@drawable/gl_key_bg"/>')
            lines.append('    </LinearLayout>')
        lines.extend([
            '  </LinearLayout>',
            '</com.google.android.libraries.inputmethod.widgets.SoftKeyboardView>'
        ])
        return "\n".join(lines) + "\n"

    def compile_keyboard_xml(self) -> str:
        """
        Generates a Gboard-compliant KeyboardDef XML with valid <view layout=...>,
        <softkeys><softkey_list splitter=...>, <label>/<icon>, and <key_mapping><mapping .../></key_mapping>.
        """
        empty_states = {"", "NONE", "BASE", "NORMAL"}
        initial_states_attr = (
            f' initial_states="{self._escape_xml(self.initial_states)}"'
            if self.initial_states and str(self.initial_states).strip().upper() not in empty_states
            else ""
        )
        session_states_attr = (
            f' session_states="{self._escape_xml(self.session_states)}"'
            if self.session_states and str(self.session_states).strip().upper() not in empty_states
            else ""
        )
        candidate_ratio_attr = f' candidate_text_size_ratio="{self.candidate_text_size_ratio:.1f}"'
        persistent_attr = ""
        if self.persistent_states and self.persistent_states_pref_key:
            persistent_attr = (
                f' persistent_states="{self._escape_xml(self.persistent_states)}"'
                f' persistent_states_pref_key="{self._escape_xml(self.persistent_states_pref_key)}"'
            )
        recent_attr = ""
        if self.recent_key_type and self.recent_key_layout:
            recent_attr = (
                f' recent_key_type="{self._escape_xml(self.recent_key_type)}"'
                f' recent_key_layout="{self._escape_xml(self.recent_key_layout)}"'
            )

        all_popups = [k.get("popup", []) for row in self.rows for k in row if k.get("popup")]
        all_popups.extend(k.get("popup_labels", []) for row in self.rows for k in row if k.get("popup_labels"))
        for page_rows in (self.alt_pages or {}).values():
            all_popups.extend(k.get("popup", []) for row in page_rows for k in row if k.get("popup"))
            all_popups.extend(k.get("popup_labels", []) for row in page_rows for k in row if k.get("popup_labels"))
        splitter = self._pick_splitter(all_popups)

        layout_has_shift = any(
            k.get("special") == "SHIFT"
            or "shift_char" in k
            or "SHIFT" in (k.get("states") or {})
            or "SHIFTED" in (k.get("states") or {})
            for row in self.rows
            for k in row
        )

        preserve_base_handlers = "PrimeKeyboard" in self.keyboard_class
        lines = [
            '<?xml version="1.0" encoding="utf-8"?>',
            '<framework>',
            f'  <keyboard class="{self._escape_xml(self.keyboard_class)}"{initial_states_attr}{session_states_attr}{candidate_ratio_attr}{persistent_attr}{recent_attr}>',
        ]
        if preserve_base_handlers:
            lines.append(f'    <view type="body" layout="@layout/gl_keyboard_body_{self._escape_xml(self.variant)}">')
        else:
            lines.append(f'    <view type="body" layout="@layout/gl_keyboard_body_{self._escape_xml(self.variant)}" override="motion_event_handler">')
            lines.append('      <motion_event_handler class="com.google.android.libraries.inputmethod.motioneventhandler.BasicMotionEventHandler"/>')
        lines.extend([
            '      <softkeys>',
            f'        <softkey_list splitter="{self._escape_xml(splitter)}">'
        ])

        state_id_maps: Dict[str, Dict[tuple, str]] = {
            "BASE": {},
            "SHIFT": {},
            "CAPS": {},
            "ALT": {}
        }
        spacer_emitted = False

        def ensure_spacer_softkey() -> str:
            nonlocal spacer_emitted
            if not spacer_emitted:
                lines.append('        <softkey id="@id/gl_sk_spacer" layout="@layout/gl_softkey_standard"/>')
                spacer_emitted = True
            return "@id/gl_sk_spacer"

        def emit_char_softkey(sk_id: str, ch: str, explicit_kc: Optional[str] = None,
                              popups: Optional[List[str]] = None, gestures: Optional[Dict[str, Any]] = None,
                              data_override: Optional[str] = None, label_override: Optional[str] = None,
                              explicit_intent: Optional[str] = None, popup_labels: Optional[List[str]] = None,
                              popup_keycode: Optional[str] = None, popup_intention: Optional[str] = None):
            clean_ch, auto_vis_lbl = _split_diacritic_char_and_label(ch, label_override)
            kc, intent, default_data = self._resolve_char_action(clean_ch, explicit_kc, explicit_intent)
            data_str = data_override if data_override is not None else default_data
            disp_lbl = auto_vis_lbl if auto_vis_lbl is not None else clean_ch
            press_pop_lbl = (
                clean_ch
                if (data_override is not None and not GboardLayoutDecompiler._is_blank_display_text(clean_ch) and (label_override is None or label_override == "\xa0"))
                else (disp_lbl if disp_lbl != "" else clean_ch)
            )
            timing = ' popup_timing="ON_TOUCH"' if popups else ""
            lines.append(f'        <softkey id="{sk_id}" layout="@layout/gl_softkey_standard"{timing}>')
            lines.append(self._format_action_tag(
                "PRESS", kc, data=data_str, intention=intent,
                popup_label=press_pop_lbl,
            ))
            if gestures:
                for action_type in VALID_ACTION_TYPES:
                    prop = action_type.lower()
                    if prop != "press" and gestures.get(prop):
                        lines.append(self._format_gesture_action(action_type, gestures[prop]))
            if popups and not (gestures and gestures.get("long_press")):
                p_data_items, p_lbl_items, _ = _split_diacritic_popups(popups, popup_labels)
                lp_kc = (popup_keycode or "").strip() or "PLAIN_TEXT"
                lp_default_intent = "DECODE" if lp_kc.upper() in ("ALPHABET", "DEAD_KEY", "ALPHABET_LONG_PRESS") else "COMMIT"
                lp_tokens = _normalize_intention_list(popup_intention, popup_count=len(p_data_items))
                lp_intent = splitter.join(lp_tokens) if lp_tokens else lp_default_intent
                lines.append(self._format_action_tag(
                    "LONG_PRESS", lp_kc,
                    data=splitter.join(p_data_items),
                    intention=lp_intent,
                    popup_label=splitter.join(p_lbl_items),
                ))
            if disp_lbl != "":
                lines.append(f'          <label location="@id/gl_softkey_label" value="{self._escape_aapt_literal(disp_lbl)}"/>')
            lines.append('        </softkey>')

        def emit_special_softkey(key_id: str, key: Dict[str, Any]) -> None:
            cfg = SPECIAL_KEY_CONFIGS[key["special"]]
            has_custom_label = "label" in key and key.get("label") not in (None, "") and "icon" not in key
            label = key.get("label", cfg["label"])
            icon = None if has_custom_label else key.get("icon", cfg["icon"])
            keycode = key.get("keycode", cfg["keycode"])
            data_val = key.get("data", cfg.get("data"))

            lines.append(f'        <softkey id="{key_id}" layout="@layout/gl_softkey_standard" multi_touch="true">')
            lines.append(self._format_action_tag(
                "PRESS", keycode, data=data_val,
                action_on_down=bool(cfg.get("action_on_down", False)),
                repeatable=bool(cfg.get("repeatable", False)),
            ))
            seen_types = {"PRESS"}
            for extra in cfg.get("extra_actions", []):
                seen_types.add(extra["type"])
                lines.append(self._format_action_tag(
                    extra["type"], extra["keycode"],
                    data=extra.get("data"),
                    action_on_down=bool(extra.get("action_on_down", False)),
                    repeatable=bool(extra.get("repeatable", False)),
                ))
            for action_type in VALID_ACTION_TYPES:
                if action_type in seen_types:
                    continue
                prop = action_type.lower()
                gesture_val = key.get(prop) or cfg.get(prop)
                if gesture_val:
                    lines.append(self._format_gesture_action(action_type, gesture_val))
            if icon:
                lines.append(f'          <icon location="@id/gl_softkey_icon" value="{self._escape_xml(icon)}"/>')
            elif label is not None and label != "":
                lines.append(f'          <label location="@id/gl_softkey_label" value="{self._escape_aapt_literal(label)}"/>')
            lines.append('        </softkey>')

        # 1. Generate <softkey> definitions across layers
        for r_idx, row in enumerate(self.rows):
            for c_idx, key in enumerate(row):
                special = key.get("special")
                coord = (r_idx, c_idx)

                if key.get("spacer"):
                    sp_id = ensure_spacer_softkey()
                    for layer in ("BASE", "SHIFT", "CAPS", "ALT"):
                        state_id_maps[layer][coord] = sp_id
                elif special and special in SPECIAL_KEY_CONFIGS:
                    cfg = SPECIAL_KEY_CONFIGS[special]
                    key_id = f"@id/{cfg['id_prefix']}_{r_idx}_{c_idx}"
                    for layer in ("BASE", "SHIFT", "CAPS", "ALT"):
                        state_id_maps[layer][coord] = key_id
                    emit_special_softkey(key_id, key)
                else:
                    char = key.get("char", "")
                    popups = key.get("popup", [])
                    is_dyn_key = bool(key.get("dynamic_trigger") or key.get("dynamic_samples"))
                    base_id = f"@id/gl_sk_dyn_{r_idx}_{c_idx}" if is_dyn_key else f"@id/gl_sk_{r_idx}_{c_idx}"
                    state_id_maps["BASE"][coord] = base_id
                    emit_char_softkey(
                        base_id, char, key.get("keycode"), popups=popups, gestures=key,
                        data_override=key.get("dynamic_trigger"), label_override=key.get("label"),
                        explicit_intent=key.get("intention"),
                        popup_labels=key.get("popup_labels"),
                        popup_keycode=key.get("popup_keycode"),
                        popup_intention=key.get("popup_intention"),
                    )

                    explicit_states = key.get("states", {})
                    shift_spec = explicit_states.get("SHIFT") or explicit_states.get("SHIFTED") or {}
                    shift_char = (
                        key.get("shift_char")
                        or shift_spec.get("char")
                        or (char.upper() if (layout_has_shift and char.isalpha() and char.upper() != char) else None)
                    )
                    if shift_char:
                        shift_id = f"@id/gl_sk_{r_idx}_{c_idx}_shift"
                        state_id_maps["SHIFT"][coord] = shift_id
                        emit_char_softkey(
                            shift_id, shift_char, shift_spec.get("keycode") or key.get("keycode"),
                            popups=shift_spec.get("popup", popups),
                            label_override=shift_spec.get("label"),
                            explicit_intent=shift_spec.get("intention"),
                            popup_labels=shift_spec.get("popup_labels", key.get("popup_labels")),
                            popup_keycode=shift_spec.get("popup_keycode", key.get("popup_keycode")),
                            popup_intention=shift_spec.get("popup_intention", key.get("popup_intention")),
                        )
                    else:
                        state_id_maps["SHIFT"][coord] = base_id

                    caps_spec = explicit_states.get("CAPS_LOCK") or explicit_states.get("CAPS") or {}
                    caps_char = key.get("caps_char") or caps_spec.get("char") or shift_char
                    if caps_char == shift_char and shift_char is not None and not caps_spec.get("keycode") and not caps_spec.get("intention"):
                        state_id_maps["CAPS"][coord] = state_id_maps["SHIFT"][coord]
                    elif caps_char:
                        caps_id = f"@id/gl_sk_{r_idx}_{c_idx}_caps"
                        state_id_maps["CAPS"][coord] = caps_id
                        emit_char_softkey(
                            caps_id, caps_char, caps_spec.get("keycode") or key.get("keycode"),
                            popups=caps_spec.get("popup", popups),
                            label_override=caps_spec.get("label"),
                            explicit_intent=caps_spec.get("intention"),
                            popup_labels=caps_spec.get("popup_labels", key.get("popup_labels")),
                            popup_keycode=caps_spec.get("popup_keycode", key.get("popup_keycode")),
                            popup_intention=caps_spec.get("popup_intention", key.get("popup_intention")),
                        )
                    else:
                        state_id_maps["CAPS"][coord] = base_id

                    alt_spec = explicit_states.get("ALT") or {}
                    alt_char = key.get("alt_char") or alt_spec.get("char")
                    if alt_char:
                        alt_id = f"@id/gl_sk_{r_idx}_{c_idx}_alt"
                        state_id_maps["ALT"][coord] = alt_id
                        emit_char_softkey(
                            alt_id, alt_char, alt_spec.get("keycode"),
                            popups=alt_spec.get("popup"),
                            label_override=alt_spec.get("label"),
                            explicit_intent=alt_spec.get("intention"),
                        )
                    else:
                        state_id_maps["ALT"][coord] = base_id

        alt_page_id_maps: Dict[str, Dict[tuple, str]] = {}
        for page_state, page_rows in (self.alt_pages or {}).items():
            p_slug = re.sub(r"[^a-z0-9_]", "_", page_state.lower())
            p_map: Dict[tuple, str] = {}
            for r_idx, prow in enumerate(page_rows):
                for c_idx, key in enumerate(prow):
                    coord = (r_idx, c_idx)
                    if key.get("spacer"):
                        p_map[coord] = ensure_spacer_softkey()
                    elif r_idx < len(self.rows) and c_idx < len(self.rows[r_idx]) and key == self.rows[r_idx][c_idx]:
                        p_map[coord] = state_id_maps["BASE"][coord]
                    elif key.get("special") and key["special"] in SPECIAL_KEY_CONFIGS:
                        cfg = SPECIAL_KEY_CONFIGS[key["special"]]
                        p_id = f"@id/{cfg['id_prefix']}_{r_idx}_{c_idx}_{p_slug}"
                        emit_special_softkey(p_id, key)
                        p_map[coord] = p_id
                    else:
                        is_dyn_p = bool(key.get("dynamic_trigger") or key.get("dynamic_samples"))
                        p_id = f"@id/gl_sk_dyn_{r_idx}_{c_idx}_{p_slug}" if is_dyn_p else f"@id/gl_sk_{r_idx}_{c_idx}_{p_slug}"
                        emit_char_softkey(
                            p_id, key.get("char", ""), key.get("keycode"),
                            popups=key.get("popup", []), gestures=key,
                            data_override=key.get("dynamic_trigger"), label_override=key.get("label"),
                            explicit_intent=key.get("intention"),
                            popup_labels=key.get("popup_labels"),
                            popup_keycode=key.get("popup_keycode"),
                            popup_intention=key.get("popup_intention"),
                        )
                        p_map[coord] = p_id
            alt_page_id_maps[page_state] = p_map

        lines.append('        </softkey_list>')
        lines.append('      </softkeys>')

        # 2. Valid Gboard <key_mapping> blocks (<mapping view_id="..." key_id="..."/>)
        def emit_mapping_block(state_attr: Optional[str], mapping_dict: Dict[tuple, str], target_rows: Optional[List[List[Any]]] = None):
            header = f'      <key_mapping state="{state_attr}">' if state_attr else '      <key_mapping>'
            lines.append(header)
            t_rows = target_rows if target_rows is not None else self.rows
            for r_idx, row in enumerate(t_rows):
                for c_idx in range(len(row)):
                    key_id = mapping_dict[(r_idx, c_idx)]
                    lines.append(f'        <mapping view_id="@id/gl_key_{r_idx}_{c_idx}" key_id="{key_id}"/>')
            lines.append('      </key_mapping>')

        emit_mapping_block(None, state_id_maps["BASE"])

        shift_diff = any(state_id_maps["SHIFT"][c] != state_id_maps["BASE"][c] for c in state_id_maps["BASE"])
        caps_diff = any(state_id_maps["CAPS"][c] != state_id_maps["BASE"][c] for c in state_id_maps["BASE"])
        caps_equals_shift = state_id_maps["CAPS"] == state_id_maps["SHIFT"]

        if shift_diff and caps_equals_shift:
            emit_mapping_block("SHIFT,CAPS", state_id_maps["SHIFT"])
        else:
            if shift_diff:
                emit_mapping_block("SHIFT", state_id_maps["SHIFT"])
            if caps_diff:
                emit_mapping_block("CAPS", state_id_maps["CAPS"])

        if any(state_id_maps["ALT"][c] != state_id_maps["BASE"][c] for c in state_id_maps["BASE"]):
            emit_mapping_block("ALT", state_id_maps["ALT"])

        for page_state, page_rows in (self.alt_pages or {}).items():
            emit_mapping_block(page_state, alt_page_id_maps[page_state], target_rows=page_rows)

        lines.append('    </view>')

        # 3. Responsive Condition Overrides (<if ...>)
        for cond in self.conditions:
            cond_expr = cond.get("if", "")
            quoted_cond = re.sub(r'(\b\w+)=(?!")([^\s">]+)', r'\1="\2"', cond_expr)
            scaling = cond.get("scaling", 1.0)
            lines.append(f'    <if {quoted_cond}>')
            lines.append(f'      <!-- Overrides for {quoted_cond} (scaling: {scaling}) -->')
            if "rows" in cond:
                lines.append('      <view type="body">')
                lines.append('        <key_mapping>')
                for r_idx, row in enumerate(cond["rows"]):
                    for c_idx, k in enumerate(row):
                        if k.get("key_id"):
                            lines.append(f'          <mapping view_id="@id/gl_key_{r_idx}_{c_idx}" key_id="{self._escape_xml(k["key_id"])}"/>')
                lines.append('        </key_mapping>')
                lines.append('      </view>')
            lines.append('    </if>')

        lines.extend([
            '  </keyboard>',
            '</framework>'
        ])

        return "\n".join(lines) + "\n"

    def _ime_meta_attrs_str(self) -> str:
        """Formats optional dynamic_layout, pk_language_tag, and pk_layout_type XML attributes."""
        parts: List[str] = []
        if self.dynamic_layout:
            parts.append(f' dynamic_layout="{self._escape_xml(self.dynamic_layout)}"')
        if self.pk_language_tag:
            parts.append(f' pk_language_tag="{self._escape_xml(self.pk_language_tag)}"')
        if self.pk_layout_type:
            parts.append(f' pk_layout_type="{self._escape_xml(self.pk_layout_type)}"')
        return "".join(parts)

    def compile_keyboard_group_xml(self) -> str:
        """Generates KeyboardGroupDef XML for standalone layout inspection."""
        meta_attrs = self._ime_meta_attrs_str()
        lines = [
            '<?xml version="1.0" encoding="utf-8"?>',
            '<framework>',
            f'  <keyboard_group variant="{self._escape_xml(self.variant)}" variant_label="{self._escape_aapt_literal(self.display_name)}" supports_split_mode="false"{meta_attrs}>',
            f'    <keyboard type="prime" def="@xml/keyboard_{self._escape_xml(self.variant)}"/>',
            '  </keyboard_group>',
            '</framework>'
        ]
        return "\n".join(lines) + "\n"

    @staticmethod
    def _normalize_bcp47_language(tag: str) -> str:
        """Normalizes a language tag to valid BCP-47 (e.g. en-UK -> en-GB, en_us -> en-US)."""
        return _normalize_bcp47_tag(tag)

    def _android_subtype_locale(self) -> str:
        """Converts language tag to Android imeSubtypeLocale format (e.g. en_GB, en_US)."""
        bcp47 = self._normalize_bcp47_language(self.language)
        if "-" not in bcp47:
            return "en_US" if bcp47 == "en" else bcp47
        return bcp47.replace("-", "_")

    def compile_ime_xml(self) -> str:
        """Generates ImeDef XML for the layout."""
        lang_tag = self._normalize_bcp47_language(self.language)
        meta_attrs = self._ime_meta_attrs_str()
        interp_attr = f' keyevent_interpreter="{self._escape_xml(self.keyevent_interpreter)}"' if self.keyevent_interpreter else ""
        lines = [
            '<?xml version="1.0" encoding="utf-8"?>',
            '<framework>',
            f'  <ime string_id="ime_{self._escape_xml(lang_tag)}_{self._escape_xml(self.variant)}"',
            '       class="com.google.android.apps.inputmethod.libs.latin5.LatinIme"',
            f'       language="{self._escape_xml(lang_tag)}"{interp_attr}>',
            f'    <include href="@xml/keyboard_group_{self._escape_xml(self.variant)}"{meta_attrs}/>',
            '  </ime>',
            '</framework>'
        ]
        return "\n".join(lines) + "\n"

    def compile_method_subtype_snippet(self) -> str:
        """Generates <subtype> block for res/xml/method.xml."""
        subtype_locale = self._android_subtype_locale()
        return (
            f'<!-- Subtype for {self._escape_xml(self.display_name)} -->\n'
            f'<subtype\n'
            f'    android:label="{self._escape_aapt_literal(self.display_name)}"\n'
            f'    android:imeSubtypeLocale="{self._escape_xml(subtype_locale)}"\n'
            f'    android:imeSubtypeMode="keyboard"\n'
            f'    android:imeSubtypeExtraValue="KeyboardLayoutSet={self._escape_xml(self.variant)},AsciiCapable,EmojiCapable" />\n'
        )

    def export_moshi_json(self) -> Dict[str, Any]:
        """
        Exports the layout in exact accordance with Gboard's native Moshi JSON adapters
        (KeyboardDefJsonAdapter and MetadataJsonAdapters).
        """
        # Calculate state bitmask
        initial_bitmask = STATE_BITMASKS.get(self.initial_states, 0x0)
        session_bitmask = STATE_BITMASKS.get(self.session_states, 0x2)
        persistent_bitmask = STATE_BITMASKS.get(self.persistent_states, 0x0) if self.persistent_states else 0x0

        soft_keys_list = []
        key_mappings_list = []

        for r_idx, row in enumerate(self.rows):
            for c_idx, key in enumerate(row):
                special = key.get("special")
                if key.get("spacer"):
                    soft_keys_list.append({
                        "id": "gl_sk_spacer",
                        "label": "",
                        "action": "PRESS",
                        "keycode": "KEYCODE_UNKNOWN",
                    })
                    key_mappings_list.append({
                        "row": r_idx,
                        "col": c_idx,
                        "keyId": "gl_sk_spacer",
                        "weight": float(key.get("weight", 1.0)),
                    })
                elif special and special in SPECIAL_KEY_CONFIGS:
                    cfg = SPECIAL_KEY_CONFIGS[special]
                    key_id = f"{cfg['id_prefix']}_{r_idx}_{c_idx}"
                    has_custom_label = "label" in key and key.get("label") not in (None, "") and "icon" not in key
                    label = key.get("label", cfg["label"])
                    icon = None if has_custom_label else key.get("icon", cfg["icon"])
                    keycode = key.get("keycode", cfg["keycode"])
                    soft_keys_list.append({
                        "id": key_id,
                        "label": label,
                        "icon": icon,
                        "action": "PRESS",
                        "keycode": keycode
                    })
                    key_mappings_list.append({
                        "row": r_idx,
                        "col": c_idx,
                        "keyId": key_id,
                        "weight": float(key.get("weight", cfg["default_weight"]))
                    })
                else:
                    char = key.get("char", "")
                    key_id = f"gl_sk_{r_idx}_{c_idx}"
                    clean_ch, auto_vis_lbl = _split_diacritic_char_and_label(char, key.get("label"))
                    keycode, intent, _ = self._resolve_char_action(clean_ch, key.get("keycode"), key.get("intention"))
                    popups = key.get("popup", [])
                    p_data_items, p_lbl_items, p_has_lbl = _split_diacritic_popups(popups, key.get("popup_labels"))
                    sk_obj = {
                        "id": key_id,
                        "label": auto_vis_lbl if auto_vis_lbl is not None else clean_ch,
                        "data": key.get("dynamic_trigger") or clean_ch,
                        "action": "PRESS",
                        "keycode": keycode,
                        "intention": intent,
                        "popups": p_data_items,
                    }
                    if p_has_lbl:
                        sk_obj["popupLabels"] = p_lbl_items
                    soft_keys_list.append(sk_obj)
                    key_mappings_list.append({
                        "row": r_idx,
                        "col": c_idx,
                        "keyId": key_id,
                        "weight": float(key.get("weight", 1.0))
                    })

        moshi_obj = {
            "sources": [
                {
                    "sourceType": "DYNAMIC_INJECTION",
                    "resourceName": f"xml/keyboard_{self.variant}"
                }
            ],
            "className": self.keyboard_class,
            "popupBubbleLayoutId": 0,
            "initialStates": initial_bitmask,
            "candidateTextSizeRatio": self.candidate_text_size_ratio,
            "persistentStates": persistent_bitmask,
            "persistentStatesPrefKey": self.persistent_states_pref_key or f"pref_{self.variant}_states",
            "sessionStates": session_bitmask,
            "rememberRecentKey": "AUTO",
            "recentKeyType": (self.recent_key_type or "NONE").upper(),
            "recentKeyLayoutId": 0,
            "recentKeyPopupLayoutId": 0,
            "keyboardViewDefs": [
                {
                    "type": "body",
                    "direction": "locale",
                    "scalable": True,
                    "softKeys": soft_keys_list,
                    "keyMappings": key_mappings_list
                }
            ],
            "candidateSelectionKeys": [],
            "candidateSelectionKeysEnableState": 0,
            "candidateSelectionKeysEnableStateOnWidget": 0,
            "processedConditions": {},
            "globalConditions": {}
        }
        return moshi_obj

    def render_ascii_preview(self) -> str:
        """Renders an ASCII terminal preview of the keyboard (including alt_pages if present)."""
        has_shift = any(
            k.get("special") == "SHIFT" or "shift_char" in k
            for row in self.rows
            for k in row
        )

        def fmt_cell(k: Dict[str, Any]) -> str:
            if k.get("spacer"):
                return "[    ]"
            if k.get("special"):
                lbl = (k.get("label") or k["special"]) if k["special"] == "SWITCH_SUB_CATEGORY" else k["special"]
                return f"[{lbl[:4]:^4}]"
            raw_c = k.get("char", " ")
            raw_lbl = k.get("label", "")
            clean_c, auto_vis_lbl = _split_diacritic_char_and_label(raw_c, raw_lbl if not GboardLayoutDecompiler._is_blank_display_text(raw_lbl) else None)
            if clean_c and any(0xE000 <= ord(ch) <= 0xF8FF for ch in clean_c):
                disp_c = raw_lbl if (raw_lbl and not GboardLayoutDecompiler._is_blank_display_text(raw_lbl) and not any(0xE000 <= ord(ch) <= 0xF8FF for ch in raw_lbl)) else "?"
            elif clean_c == "\u200c":
                disp_c = "ZNJ"
            elif clean_c == "\u200d":
                disp_c = "ZWJ"
            elif raw_lbl and not GboardLayoutDecompiler._is_blank_display_text(raw_lbl) and not any(0xE000 <= ord(ch) <= 0xF8FF for ch in raw_lbl):
                disp_c = raw_lbl
            elif auto_vis_lbl is not None:
                disp_c = auto_vis_lbl
            else:
                disp_c = clean_c or " "
            s = k.get("shift_char") or (clean_c.upper() if (has_shift and clean_c.isalpha() and clean_c.upper() != clean_c) else " ")
            if s in ("\u200c", "\u200d") or (s and _is_standalone_diacritic_mark(s[0])):
                s = " "
            return f"[{disp_c}^{s}]"

        def pad_row(cells_str: str) -> str:
            line = "│ " + cells_str
            pad = max(0, 63 - _display_width(line))
            return line + (" " * pad) + "│"

        output = [f"┌{'─' * 62}┐", f"│ {self.display_name:^60} │", f"├{'─' * 62}┤"]
        for row in self.rows:
            output.append(pad_row("".join(fmt_cell(k) for k in row)))
        for page_name, page_rows in (self.alt_pages or {}).items():
            output.append(f"├{'─' * 62}┤")
            output.append(f"│ {f'Alt Page: {page_name}':^60} │")
            output.append(f"├{'─' * 62}┤")
            for row in page_rows:
                output.append(pad_row("".join(fmt_cell(k) for k in row)))
        output.append(f"└{'─' * 62}┘")
        return "\n".join(output)


def get_builtin_template(name: str) -> Dict[str, Any]:
    if name == "full_feature_qwerty":
        return {
            "name": "full_feature_qwerty",
            "language": "en",
            "variant": "full_feature_qwerty",
            "display_name": "Full Feature QWERTY with Controls",
            "initial_states": "LOCK_KEYBOARD",
            "session_states": "CAPS_LOCK",
            "candidate_text_size_ratio": 1.0,
            "rows": [
                [
                    {"char": "q", "shift_char": "Q", "alt_char": "1", "popup": ["1", "!"]},
                    {"char": "w", "shift_char": "W", "alt_char": "2", "popup": ["2", "@"]},
                    {"char": "e", "shift_char": "E", "alt_char": "3", "popup": ["3", "#", "€"]},
                    {"char": "r", "shift_char": "R", "alt_char": "4", "popup": ["4", "$"]},
                    {"char": "t", "shift_char": "T", "alt_char": "5", "popup": ["5", "%"]},
                    {"char": "y", "shift_char": "Y", "alt_char": "6", "popup": ["6", "^"]},
                    {"char": "u", "shift_char": "U", "alt_char": "7", "popup": ["7", "&"]},
                    {"char": "i", "shift_char": "I", "alt_char": "8", "popup": ["8", "*"]},
                    {"char": "o", "shift_char": "O", "alt_char": "9", "popup": ["9", "("]},
                    {"char": "p", "shift_char": "P", "alt_char": "0", "popup": ["0", ")"]}
                ],
                [
                    {"char": "a", "shift_char": "A", "popup": ["~"]},
                    {"char": "s", "shift_char": "S", "popup": ["_"]},
                    {"char": "d", "shift_char": "D", "popup": ["-"]},
                    {"char": "f", "shift_char": "F", "popup": ["+"]},
                    {"char": "g", "shift_char": "G", "popup": ["="]},
                    {"char": "h", "shift_char": "H", "popup": ["/"]},
                    {"char": "j", "shift_char": "J", "popup": ["\\"]},
                    {"char": "k", "shift_char": "K", "popup": [";"]},
                    {"char": "l", "shift_char": "L", "popup": [":"]}
                ],
                [
                    {"special": "SHIFT", "weight": 1.25, "slide_up": "CAPS_LOCK"},
                    {"char": "z", "shift_char": "Z", "popup": ["<"]},
                    {"char": "x", "shift_char": "X", "popup": [">"]},
                    {"char": "c", "shift_char": "C", "popup": ["{"]},
                    {"char": "v", "shift_char": "V", "popup": ["}"]},
                    {"char": "b", "shift_char": "B", "popup": ["["]},
                    {"char": "n", "shift_char": "N", "popup": ["]"]},
                    {"char": "m", "shift_char": "M", "popup": ["\""]},
                    {"special": "DELETE", "weight": 1.5, "slide_left": "DELETE_WORD"}
                ],
                [
                    {"special": "SWITCH_SYMBOLS", "weight": 1.25},
                    {"special": "EMOJI", "weight": 1.0},
                    {"special": "CLIPBOARD", "weight": 1.0},
                    {"char": ",", "shift_char": "<", "popup": ["?"]},
                    {"special": "SPACE", "weight": 4.0},
                    {"char": ".", "shift_char": ">", "popup": ["/"]},
                    {"special": "VOICE", "weight": 1.0},
                    {"special": "ENTER", "weight": 1.5}
                ]
            ],
            "conditions": [
                {
                    "if": "device=tablet device_size=large",
                    "scaling": 1.15
                }
            ]
        }
    elif name == "programmer_colemak":
        return {
            "name": "programmer_colemak",
            "language": "en",
            "variant": "programmer_colemak",
            "display_name": "Programmer Colemak-DH with Cursor Keys",
            "initial_states": "LOCK_KEYBOARD",
            "session_states": "CAPS_LOCK",
            "candidate_text_size_ratio": 1.0,
            "rows": [
                [
                    {"special": "ESCAPE", "weight": 1.0},
                    {"char": "q", "shift_char": "Q", "alt_char": "`", "popup": ["1", "`"]},
                    {"char": "w", "shift_char": "W", "alt_char": "~", "popup": ["2", "~"]},
                    {"char": "f", "shift_char": "F", "alt_char": "#", "popup": ["3", "#"]},
                    {"char": "p", "shift_char": "P", "alt_char": "$", "popup": ["4", "$"]},
                    {"char": "b", "shift_char": "B", "alt_char": "%", "popup": ["5", "%"]},
                    {"char": "j", "shift_char": "J", "alt_char": "^", "popup": ["6", "^"]},
                    {"char": "l", "shift_char": "L", "alt_char": "&", "popup": ["7", "&"]},
                    {"char": "u", "shift_char": "U", "alt_char": "*", "popup": ["8", "*"]},
                    {"char": "y", "shift_char": "Y", "alt_char": "(", "popup": ["9", "("]},
                    {"char": ";", "shift_char": ":", "alt_char": ")", "popup": ["0", ")"]}
                ],
                [
                    {"special": "TAB", "weight": 1.0},
                    {"char": "a", "shift_char": "A", "popup": ["-", "_"]},
                    {"char": "r", "shift_char": "R", "popup": ["+", "="]},
                    {"char": "s", "shift_char": "S", "popup": ["[", "{"]},
                    {"char": "t", "shift_char": "T", "popup": ["]", "}"]},
                    {"char": "g", "shift_char": "G", "popup": ["\\", "|"]},
                    {"char": "m", "shift_char": "M", "popup": ["/", "?"]},
                    {"char": "n", "shift_char": "N", "popup": ["<", "«"]},
                    {"char": "e", "shift_char": "E", "popup": [">", "»"]},
                    {"char": "i", "shift_char": "I", "popup": [":"]},
                    {"char": "o", "shift_char": "O", "popup": ["\""]}
                ],
                [
                    {"special": "SHIFT", "weight": 1.25},
                    {"char": "z", "shift_char": "Z", "popup": ["!"]},
                    {"char": "x", "shift_char": "X", "popup": ["@"]},
                    {"char": "c", "shift_char": "C", "popup": ["'"]},
                    {"char": "d", "shift_char": "D", "popup": ["`"]},
                    {"char": "v", "shift_char": "V", "popup": ["^"]},
                    {"char": "k", "shift_char": "K", "popup": ["&"]},
                    {"char": "h", "shift_char": "H", "popup": ["*"]},
                    {"special": "ARROW_LEFT", "weight": 1.0},
                    {"special": "ARROW_RIGHT", "weight": 1.0},
                    {"special": "DELETE", "weight": 1.25}
                ],
                [
                    {"special": "SWITCH_SYMBOLS", "weight": 1.25},
                    {"special": "CLIPBOARD", "weight": 1.0},
                    {"char": ",", "shift_char": "<", "popup": ["<"]},
                    {"special": "SPACE", "weight": 4.0},
                    {"char": ".", "shift_char": ">", "popup": [">"]},
                    {"special": "ENTER", "weight": 1.5}
                ]
            ]
        }
    elif name == "compact_numpad":
        return {
            "name": "compact_numpad",
            "language": "en",
            "variant": "compact_numpad",
            "display_name": "Numeric Pad Mode",
            "initial_states": "LOCK_KEYBOARD",
            "session_states": "NONE",
            "candidate_text_size_ratio": 1.0,
            "keyboard_class": "com.google.android.apps.inputmethod.latin.keyboard.LatinNumberKeyboard",
            "rows": [
                [
                    {"char": "1"}, {"char": "2"}, {"char": "3"}, {"char": "/"}, {"special": "DELETE", "weight": 1.2}
                ],
                [
                    {"char": "4"}, {"char": "5"}, {"char": "6"}, {"char": "*"}, {"special": "TAB", "weight": 1.2}
                ],
                [
                    {"char": "7"}, {"char": "8"}, {"char": "9"}, {"char": "-"}, {"special": "ENTER", "weight": 1.2}
                ],
                [
                    {"char": "."}, {"char": "0"}, {"char": "="}, {"char": "+"}, {"special": "SPACE", "weight": 1.2}
                ]
            ]
        }
    else:
        raise ValueError(f"Unknown template: {name}")


# ==============================================================================
# APK Binary Resource & AXML Decoding / Extraction / Decompilation Support
# ==============================================================================

ANDROID_NS = "http://schemas.android.com/apk/res/android"
APP_NS = "http://schemas.android.com/apk/res-auto"

# Core Android framework attribute IDs -> names (augmented dynamically per AXML)
ANDROID_FRAMEWORK_ATTRS = {
    0x01010000: "theme",
    0x01010001: "label",
    0x01010002: "icon",
    0x01010003: "name",
    0x01010095: "textSize",
    0x01010098: "textColor",
    0x010100af: "gravity",
    0x010100c4: "orientation",
    0x010100d0: "id",
    0x010100d1: "tag",
    0x010100d4: "background",
    0x010100dc: "visibility",
    0x010100f4: "layout_width",
    0x010100f5: "layout_height",
    0x01010119: "src",
    0x01010128: "weightSum",
    0x0101014f: "text",
    0x01010181: "layout_weight",
    0x01010256: "baselineAligned",
}

ANDROID_ENUM_ATTRS = {
    0x010100c4: {0: "horizontal", 1: "vertical"},
    0x010100dc: {0: "visible", 1: "invisible", 2: "gone"},
    0x010100f4: {-1: "match_parent", -2: "wrap_content"},
    0x010100f5: {-1: "match_parent", -2: "wrap_content"},
}


def _unescape_aapt_literal(text: Optional[str]) -> str:
    """Reverses AAPT2 leading '\\@' / '\\?' escaping and basic string escapes."""
    if text is None:
        return ""
    s = str(text)
    if s.startswith(("\\@", "\\?")):
        s = s[1:]
    return s


def _escape_xml_text(text: Any) -> str:
    if text is None:
        return ""
    return (
        str(text)
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace('"', "&quot;")
    )


def _normalize_bcp47_tag(tag: str) -> str:
    """Normalizes locale tags (e.g. en-UK, en_UK_US -> en-GB, en_us -> en-US) to BCP-47."""
    cleaned = (tag or "").strip().replace("_", "-")
    if not cleaned:
        return "en-US"
    parts = [p for p in cleaned.split("-") if p]
    if len(parts) >= 3 and parts[-1].upper() == "US" and len(parts[-2]) == 2:
        parts = parts[:-1]
    if not parts:
        return "en-US"
    parts[0] = parts[0].lower()
    for i in range(1, len(parts)):
        p = parts[i]
        if len(p) == 2 and p.isalpha():
            up = p.upper()
            if up == "UK" and parts[0] == "en":
                up = "GB"
            parts[i] = up
        elif len(p) == 4 and p.isalpha():
            parts[i] = p.title()
    return "-".join(parts)


def _decode_strpool_chunk(buf: bytes, off: int = 0) -> Tuple[int, int, int, int, int, int, List[str]]:
    """Decodes an Android ResStringPool_header chunk (0x0001) into header fields and decoded strings."""
    ct, hdr_sz, _csz = struct.unpack_from("<HHI", buf, off)
    if ct != 0x0001:
        raise ValueError(f"Expected RES_STRING_POOL_TYPE (0x0001), got 0x{ct:04x}")
    str_cnt, style_cnt, flags, strings_start, styles_start = struct.unpack_from("<IIIII", buf, off + 8)
    if str_cnt == 0:
        return hdr_sz, str_cnt, style_cnt, flags, strings_start, styles_start, []
    is_utf8 = bool(flags & 0x0100)
    offsets = struct.unpack_from(f"<{str_cnt}I", buf, off + hdr_sz)
    pool_base = off + strings_start
    result: List[str] = []

    for rel in offsets:
        p = pool_base + rel
        if p >= len(buf):
            result.append("")
            continue
        if is_utf8:
            if p < len(buf) and (buf[p] & 0x80):
                p += 2
            else:
                p += 1
            if p >= len(buf):
                result.append("")
                continue
            if buf[p] & 0x80:
                if p + 1 >= len(buf):
                    result.append("")
                    continue
                blen = ((buf[p] & 0x7F) << 8) | buf[p + 1]
                p += 2
            else:
                blen = buf[p]
                p += 1
            result.append(buf[p : p + blen].decode("utf-8", errors="replace"))
        else:
            if p + 2 > len(buf):
                result.append("")
                continue
            clen = struct.unpack_from("<H", buf, p)[0]
            if clen & 0x8000:
                if p + 4 > len(buf):
                    result.append("")
                    continue
                clen = ((clen & 0x7FFF) << 16) | struct.unpack_from("<H", buf, p + 2)[0]
                p += 4
            else:
                p += 2
            result.append(buf[p : p + clen * 2].decode("utf-16-le", errors="replace"))
    return hdr_sz, str_cnt, style_cnt, flags, strings_start, styles_start, result


def _decode_strpool_strings(chunk: bytes) -> List[str]:
    """Decodes an Android ResStringPool_header chunk (0x0001) into Python strings."""
    if len(chunk) < 28:
        return []
    return _decode_strpool_chunk(chunk, 0)[-1]


def _decode_complex_number(data: int, is_fraction: bool = False) -> str:
    """Decodes Android TypedValue dimension or fraction binary representation."""
    radix = (data >> 4) & 0x3
    radix_mults = (1.0 / (1 << 8), 1.0 / (1 << 15), 1.0 / (1 << 23), 1.0 / (1 << 31))
    mant = data & 0xFFFFFF00
    if mant & 0x80000000:
        mant -= 0x100000000
    val = mant * radix_mults[radix]
    unit_idx = data & 0xF
    if is_fraction:
        units = ("%", "%p")
        val *= 100.0
        unit = units[unit_idx] if unit_idx < len(units) else "%"
    else:
        units = ("px", "dp", "sp", "pt", "in", "mm")
        unit = units[unit_idx] if unit_idx < len(units) else "px"
    if abs(val - round(val)) < 1e-4:
        return f"{int(round(val))}{unit}"
    return f"{val:.4g}{unit}"


def _config_specificity_score(cfg_bytes: bytes) -> Tuple[int, int]:
    """Ranks ResTable_config so default all-zero configs win over qualified variants."""
    if len(cfg_bytes) <= 4:
        return (0, 0)
    tail = cfg_bytes[4:]
    non_zero = sum(1 for b in tail if b != 0)
    return (0 if non_zero == 0 else 1, non_zero)


def _strip_ns(tag: str) -> str:
    if tag.startswith("{") and "}" in tag:
        return tag.split("}", 1)[1]
    return tag


def _get_elem_attr(elem: ET.Element, name: str, ns: Optional[str] = None, default: Optional[str] = None) -> Optional[str]:
    """Gets an XML attribute, checking namespaced then unprefixed names."""
    if ns:
        v = elem.attrib.get(f"{{{ns}}}{name}")
        if v is not None:
            return v
    v = elem.attrib.get(name)
    if v is not None:
        return v
    suffix = f"}}{name}"
    for k, val in elem.attrib.items():
        if k.endswith(suffix):
            return val
    return default


def _serialize_xml_tree(
    root: ET.Element,
    xml_attrs_string_flagged: Optional[Set[Tuple[int, str]]] = None,
) -> str:
    """Serializes an ElementTree XML node with readable android/app prefixes and AAPT escaping."""
    used_android = False
    used_app = False

    def scan_ns(node: ET.Element) -> None:
        nonlocal used_android, used_app
        for k in node.attrib:
            if k.startswith(f"{{{ANDROID_NS}}}"):
                used_android = True
            elif k.startswith(f"{{{APP_NS}}}"):
                used_app = True
        for ch in node:
            scan_ns(ch)

    scan_ns(root)

    def fmt_attr_name(k: str) -> str:
        if k.startswith(f"{{{ANDROID_NS}}}"):
            return "android:" + k[len(ANDROID_NS) + 2:]
        if k.startswith(f"{{{APP_NS}}}"):
            return "app:" + k[len(APP_NS) + 2:]
        if k.startswith("{") and "}" in k:
            return k.split("}", 1)[1]
        return k

    lines: List[str] = ['<?xml version="1.0" encoding="utf-8"?>']

    def emit(node: ET.Element, depth: int, is_root: bool = False) -> None:
        indent = "  " * depth
        tag = _strip_ns(node.tag)
        attr_parts: List[str] = []
        if is_root:
            if used_android:
                attr_parts.append(f'xmlns:android="{ANDROID_NS}"')
            if used_app:
                attr_parts.append(f'xmlns:app="{APP_NS}"')
        for k, v in node.attrib.items():
            aname = fmt_attr_name(k)
            val_str = str(v)
            if (
                xml_attrs_string_flagged is not None
                and (id(node), k) in xml_attrs_string_flagged
                and val_str.startswith(("@", "?"))
            ):
                val_str = "\\" + val_str
            attr_parts.append(f'{aname}="{_escape_xml_text(val_str)}"')

        attrs_str = (" " + " ".join(attr_parts)) if attr_parts else ""
        children = [c for c in node if isinstance(c.tag, str)]
        text = (node.text or "").strip()
        if not children and not text:
            lines.append(f"{indent}<{tag}{attrs_str}/>")
        elif not children:
            lines.append(f"{indent}<{tag}{attrs_str}>{_escape_xml_text(text)}</{tag}>")
        else:
            lines.append(f"{indent}<{tag}{attrs_str}>")
            for ch in children:
                emit(ch, depth + 1, is_root=False)
            lines.append(f"{indent}</{tag}>")

    emit(root, 0, is_root=True)
    return "\n".join(lines) + "\n"


class ApkResourceReader:
    """
    Reads resources and XMLs from standalone APKs (.apk), split bundles (.apks),
    or extracted/apktool resource folders. Decodes resources.arsc and binary XML natively.
    """

    def __init__(self, source_path: str):
        self.source_path = os.path.abspath(source_path)
        self.mode: str = ""
        self._outer_zf: Optional[zipfile.ZipFile] = None
        self._zf: Optional[zipfile.ZipFile] = None
        self._base_apk_bytes: Optional[bytes] = None
        self._zip_names: Set[str] = set()

        # Resource tables
        self.arsc_loaded: bool = False
        self.rid_to_type: Dict[int, str] = {}
        self.rid_to_key: Dict[int, str] = {}
        self.rid_to_display_name: Dict[int, str] = {}
        self.rid_to_ref: Dict[int, str] = {}
        self.rid_to_zip_path: Dict[int, str] = {}
        self.zip_path_to_rid: Dict[str, int] = {}
        self.name_to_rid: Dict[Tuple[str, str], int] = {}
        self.rid_to_string: Dict[int, str] = {}
        self.rid_to_style: Dict[int, Tuple[int, List[Tuple[int, int, int, str]]]] = {}
        self.dir_strings: Dict[str, str] = {}
        self.dir_styles: Dict[str, Tuple[Optional[str], Dict[str, str]]] = {}
        self.dir_ids: Set[str] = set()
        self._learned_attr_names: Dict[int, str] = dict(ANDROID_FRAMEWORK_ATTRS)
        self._xml_cache: Dict[str, Tuple[ET.Element, Set[Tuple[int, str]]]] = {}
        self._dynamic_registry_cache: Optional[Tuple[Optional[str], Dict[str, Tuple[str, str]]]] = None
        self._dynamic_pb_blobs_cache: Optional[Dict[str, bytes]] = None
        self._dynamic_layout_cache: Dict[str, Optional[Dict[str, Any]]] = {}

        self._open_source()

    def close(self) -> None:
        if self._zf is not None:
            self._zf.close()
            self._zf = None
        if self._outer_zf is not None:
            self._outer_zf.close()
            self._outer_zf = None

    def __enter__(self) -> "ApkResourceReader":
        return self

    def __exit__(self, exc_type, exc_val, exc_tb) -> None:
        self.close()

    def _open_source(self) -> None:
        if os.path.isdir(self.source_path):
            self.mode = "dir"
            self._load_dir_tables()
            return
        if not os.path.isfile(self.source_path):
            raise FileNotFoundError(f"APK / directory not found: {self.source_path}")

        low = self.source_path.lower()
        if low.endswith(".apks") or self._looks_like_apks(self.source_path):
            self.mode = "zip"
            self._outer_zf = zipfile.ZipFile(self.source_path, "r")
            names = self._outer_zf.namelist()
            base_entry = next((n for n in names if os.path.basename(n) == "base.apk"), None)
            if not base_entry:
                base_entry = next((n for n in names if n.lower().endswith(".apk") and "base" in n.lower()), None)
            if not base_entry:
                base_entry = next((n for n in names if n.lower().endswith(".apk")), None)
            if not base_entry:
                raise ValueError(f"No base.apk found inside bundle: {self.source_path}")
            self._base_apk_bytes = self._outer_zf.read(base_entry)
            self._zf = zipfile.ZipFile(io.BytesIO(self._base_apk_bytes), "r")
        else:
            self.mode = "zip"
            self._zf = zipfile.ZipFile(self.source_path, "r")

        self._zip_names = set(self._zf.namelist())
        if "resources.arsc" in self._zip_names:
            self._decode_arsc(self._zf.read("resources.arsc"))

    @staticmethod
    def _looks_like_apks(path: str) -> bool:
        try:
            with zipfile.ZipFile(path, "r") as zf:
                names = set(zf.namelist())
                return "base.apk" in names and "resources.arsc" not in names
        except Exception:
            return False

    def _load_dir_tables(self) -> None:
        """Loads public.xml, strings.xml, styles.xml, ids.xml when reading an unpacked dir."""
        values_dir = os.path.join(self.source_path, "res", "values")
        if not os.path.isdir(values_dir):
            return

        public_xml = os.path.join(values_dir, "public.xml")
        if os.path.isfile(public_xml):
            try:
                tree = ET.parse(public_xml)
                for elem in tree.getroot().findall("public"):
                    rtype = elem.get("type", "")
                    rname = elem.get("name", "")
                    rid_s = elem.get("id", "")
                    if rtype and rname and rid_s:
                        try:
                            rid = int(rid_s, 16) if rid_s.startswith("0x") else int(rid_s)
                        except ValueError:
                            continue
                        self.rid_to_type[rid] = rtype
                        self.rid_to_key[rid] = rname
                        self.rid_to_display_name[rid] = rname
                        self.rid_to_ref[rid] = f"@{rtype}/{rname}"
                        self.name_to_rid[(rtype, rname)] = rid
                        if rtype in ("xml", "layout"):
                            cand = os.path.join(self.source_path, "res", rtype, f"{rname}.xml")
                            if os.path.isfile(cand):
                                rel = f"res/{rtype}/{rname}.xml"
                                self.rid_to_zip_path[rid] = rel
                                self.zip_path_to_rid[rel] = rid
            except ET.ParseError:
                pass

        for xml_file in sorted(Path(values_dir).glob("*.xml")):
            fname = xml_file.name
            if fname == "public.xml":
                continue
            try:
                tree = ET.parse(xml_file)
                root = tree.getroot()
            except ET.ParseError:
                continue
            for child in root:
                tag = _strip_ns(child.tag)
                name = child.get("name", "")
                if not name:
                    continue
                if tag == "string":
                    self.dir_strings[name] = child.text or ""
                elif tag == "style":
                    parent = child.get("parent")
                    items: Dict[str, str] = {}
                    for item in child.findall("item"):
                        iname = item.get("name", "")
                        if iname:
                            short = iname.split(":", 1)[-1]
                            items[short] = (item.text or "").strip()
                    self.dir_styles[name] = (parent, items)
                elif tag == "item" and child.get("type") == "id":
                    self.dir_ids.add(name)

    def _decode_arsc(self, arsc: bytes) -> None:
        """Parses Android resources.arsc binary resource table natively."""
        if len(arsc) < 12 or struct.unpack_from("<H", arsc, 0)[0] != 0x0002:
            return
        _ct, hdr_sz, total_sz, _pkg_cnt = struct.unpack_from("<HHII", arsc, 0)
        global_strings: List[str] = []
        best_scores: Dict[int, Tuple[int, int]] = {}
        pending_res_paths: Dict[int, str] = {}

        off = hdr_sz
        limit = min(total_sz, len(arsc))
        while off + 8 <= limit:
            ctype, chdr, csz = struct.unpack_from("<HHI", arsc, off)
            if csz < 8:
                break
            if ctype == 0x0001:
                global_strings = _decode_strpool_strings(arsc[off:off + csz])
            elif ctype == 0x0200 and off + 280 <= limit:
                pkg_id = struct.unpack_from("<I", arsc, off + 8)[0]
                type_str_off = struct.unpack_from("<I", arsc, off + 268)[0]
                key_str_off = struct.unpack_from("<I", arsc, off + 276)[0]
                type_strings = _decode_strpool_strings(arsc[off + type_str_off:off + csz]) if type_str_off else []
                key_strings = _decode_strpool_strings(arsc[off + key_str_off:off + csz]) if key_str_off else []

                poff = off + chdr
                plimit = off + csz
                while poff + 8 <= plimit:
                    pct, phdr, pcsz = struct.unpack_from("<HHI", arsc, poff)
                    if pcsz < 8:
                        break
                    if pct == 0x0201 and poff + 20 <= plimit:
                        tid = arsc[poff + 8]
                        tflags = arsc[poff + 9]
                        ecnt, estart = struct.unpack_from("<II", arsc, poff + 12)
                        type_name = type_strings[tid - 1] if 0 < tid <= len(type_strings) else f"type_{tid:02x}"
                        score = _config_specificity_score(arsc[poff + 20:poff + phdr])
                        base_ep = poff + estart

                        entry_offsets: List[Tuple[int, int]] = []
                        if tflags & 0x01:  # FLAG_SPARSE
                            pos = poff + phdr
                            for _ in range(ecnt):
                                if pos + 4 > plimit:
                                    break
                                eidx, eoff_div4 = struct.unpack_from("<HH", arsc, pos)
                                pos += 4
                                entry_offsets.append((eidx, eoff_div4 * 4))
                        elif tflags & 0x02:  # FLAG_OFFSET16
                            pos = poff + phdr
                            for eidx in range(ecnt):
                                if pos + 2 > plimit:
                                    break
                                eoff_div4 = struct.unpack_from("<H", arsc, pos)[0]
                                pos += 2
                                if eoff_div4 != 0xFFFF:
                                    entry_offsets.append((eidx, eoff_div4 * 4))
                        else:
                            pos = poff + phdr
                            for eidx in range(ecnt):
                                if pos + 4 > plimit:
                                    break
                                rel = struct.unpack_from("<I", arsc, pos)[0]
                                pos += 4
                                if rel != 0xFFFFFFFF:
                                    entry_offsets.append((eidx, rel))

                        for eidx, rel in entry_offsets:
                            ep = base_ep + rel
                            if ep + 8 > poff + pcsz:
                                continue
                            esz, eflags, kidx = struct.unpack_from("<HHI", arsc, ep)
                            key_name = key_strings[kidx] if 0 <= kidx < len(key_strings) else ""
                            rid = (pkg_id << 24) | (tid << 16) | eidx

                            if rid not in self.rid_to_type:
                                self.rid_to_type[rid] = type_name
                                self.rid_to_key[rid] = key_name
                                is_obf = (not key_name) or key_name == "0_resource_name_obfuscated"
                                disp = f"APKTOOL_DUMMYVAL_0x{rid:08x}" if is_obf else key_name
                                self.rid_to_display_name[rid] = disp
                                self.rid_to_ref[rid] = f"@{type_name}/{disp}"
                                if not is_obf:
                                    self.name_to_rid[(type_name, key_name)] = rid

                            prev_score = best_scores.get(rid)
                            if prev_score is not None and score >= prev_score:
                                continue
                            best_scores[rid] = score

                            if (eflags & 0x0001) == 0:  # Simple Res_value
                                if ep + esz + 8 <= poff + pcsz:
                                    _vsz, _r0, dt, data = struct.unpack_from("<HBBI", arsc, ep + esz)
                                    if dt == 0x03 and 0 <= data < len(global_strings):
                                        sval = global_strings[data]
                                        if type_name == "string":
                                            self.rid_to_string[rid] = sval
                                        elif sval.startswith("res/") and sval in self._zip_names:
                                            pending_res_paths[rid] = sval
                            elif type_name == "style" and ep + 16 <= poff + pcsz:
                                parent_rid, item_cnt = struct.unpack_from("<II", arsc, ep + 8)
                                items: List[Tuple[int, int, int, str]] = []
                                ipos = ep + esz
                                for _ in range(item_cnt):
                                    if ipos + 12 > poff + pcsz:
                                        break
                                    iname_rid, _ivsz, _ir0, idt, idata = struct.unpack_from("<IHBBI", arsc, ipos)
                                    ipos += 12
                                    istr = global_strings[idata] if (idt == 0x03 and 0 <= idata < len(global_strings)) else ""
                                    items.append((iname_rid, idt, idata, istr))
                                self.rid_to_style[rid] = (parent_rid, items)
                    poff += pcsz
            off += csz

        for rid, path in pending_res_paths.items():
            self.rid_to_zip_path[rid] = path
            self.zip_path_to_rid[path] = rid
        self.arsc_loaded = True

    def _parse_res_id_token(self, token: str) -> Optional[int]:
        """Resolves '@xml/foo', '@0x7f170158', '@id/bar', etc. to numeric resource ID when known."""
        if not token:
            return None
        s = token.strip()
        if s.startswith("@+"):
            s = "@" + s[2:]
        if not s.startswith("@"):
            return None
        body = s[1:]
        if body.startswith("0x"):
            try:
                return int(body, 16)
            except ValueError:
                return None
        if "/" not in body:
            return None
        rtype, rname = body.split("/", 1)
        if rname.startswith("APKTOOL_DUMMYVAL_0x"):
            try:
                return int(rname[len("APKTOOL_DUMMYVAL_"):], 16)
            except ValueError:
                return None
        if rname.startswith("0x"):
            try:
                return int(rname, 16)
            except ValueError:
                return None
        return self.name_to_rid.get((rtype, rname))

    def normalize_id(self, ref: Optional[str]) -> str:
        """Canonicalizes any id reference ('@+id/foo', '@0x7f0b...', '@id/0x...', '@id/APKTOOL_DUMMYVAL_...') to '@id/<name>'."""
        if not ref:
            return ""
        s = ref.strip()
        if s.startswith("@+id/"):
            s = "@id/" + s[5:]
        rid = self._parse_res_id_token(s)
        if rid is not None and rid in self.rid_to_ref:
            return self.rid_to_ref[rid]
        if rid is not None:
            return f"@id/APKTOOL_DUMMYVAL_0x{rid:08x}"
        if s.startswith("@0x"):
            return f"@id/APKTOOL_DUMMYVAL_{s[1:]}"
        if s.startswith("@id/0x"):
            return f"@id/APKTOOL_DUMMYVAL_{s[4:]}"
        return s

    def resolve_xml_ref_to_target(self, ref: str, expected_type: Optional[str] = None) -> Optional[str]:
        """Maps a ref ('@xml/method', '@layout/gl_...', '@0x7f...') or relative path to archive/filesystem target."""
        if not ref:
            return None
        s = ref.strip()
        if self.mode == "zip":
            if s in self._zip_names:
                return s
            rid = self._parse_res_id_token(s)
            if rid is not None and rid in self.rid_to_zip_path:
                return self.rid_to_zip_path[rid]
            if s.startswith("@") and "/" in s:
                rtype, rname = s[1:].split("/", 1)
                if rname.startswith("APKTOOL_DUMMYVAL_0x"):
                    try:
                        rid2 = int(rname[len("APKTOOL_DUMMYVAL_"):], 16)
                        if rid2 in self.rid_to_zip_path:
                            return self.rid_to_zip_path[rid2]
                    except ValueError:
                        pass
                cand = f"res/{rtype}/{rname}.xml"
                if cand in self._zip_names:
                    return cand
            return None

        # Directory mode
        if os.path.isfile(s):
            return s
        joined = os.path.join(self.source_path, s)
        if os.path.isfile(joined):
            return joined
        if s.startswith("@") and "/" in s:
            rtype, rname = s[1:].split("/", 1)
            for cand_name in (f"{rname}.xml",):
                cand = os.path.join(self.source_path, "res", rtype, cand_name)
                if os.path.isfile(cand):
                    return cand
            if rname.startswith("APKTOOL_DUMMYVAL_"):
                short_hex = rname[len("APKTOOL_DUMMYVAL_"):]
                cand_hex = os.path.join(self.source_path, "res", rtype, f"{short_hex}.xml")
                if os.path.isfile(cand_hex):
                    return cand_hex
            rid = self._parse_res_id_token(s)
            if rid is not None:
                if rid in self.rid_to_zip_path:
                    cand2 = os.path.join(self.source_path, self.rid_to_zip_path[rid])
                    if os.path.isfile(cand2):
                        return cand2
                cand3 = os.path.join(self.source_path, "res", rtype, f"0x{rid:08x}.xml")
                if os.path.isfile(cand3):
                    return cand3
        if s.startswith("@0x"):
            try:
                rid = int(s[1:], 16)
            except ValueError:
                return None
            rtype = self.rid_to_type.get(rid) or expected_type or ""
            for t_cand in ([rtype] if rtype else ["xml", "layout"]):
                for fn in (f"0x{rid:08x}.xml", f"APKTOOL_DUMMYVAL_0x{rid:08x}.xml"):
                    p = os.path.join(self.source_path, "res", t_cand, fn)
                    if os.path.isfile(p):
                        return p
        return None

    def target_to_canonical_ref(self, target: str) -> str:
        """Converts an archive path ('res/vrM.xml') or file path to an '@type/name' ref."""
        if self.mode == "zip":
            rid = self.zip_path_to_rid.get(target)
            if rid is not None and rid in self.rid_to_ref:
                return self.rid_to_ref[rid]
            parts = Path(target).parts
            if len(parts) >= 3 and parts[0] == "res":
                return f"@{parts[1]}/{Path(parts[-1]).stem}"
            return target
        rel = os.path.relpath(target, self.source_path).replace("\\", "/")
        rid = self.zip_path_to_rid.get(rel)
        if rid is not None and rid in self.rid_to_ref:
            return self.rid_to_ref[rid]
        p = Path(target)
        parent = p.parent.name
        stem = p.stem
        if stem.startswith("0x"):
            stem = f"APKTOOL_DUMMYVAL_{stem}"
        return f"@{parent}/{stem}" if parent in ("xml", "layout") else rel

    def canonical_relpath_for_target(self, target: str) -> str:
        """Computes clean extracted path like 'res/xml/APKTOOL_DUMMYVAL_0x7f170158.xml'."""
        ref = self.target_to_canonical_ref(target)
        if ref.startswith("@") and "/" in ref:
            rtype, rname = ref[1:].split("/", 1)
            return f"res/{rtype}/{rname}.xml"
        return target if not os.path.isabs(target) else os.path.relpath(target, self.source_path)

    def resolve_string(self, val: Optional[str]) -> Optional[str]:
        """Resolves '@string/...' or '@0x7f14...' to its concrete string, if available."""
        if not val or not isinstance(val, str):
            return val
        s = val.strip()
        if not s.startswith("@"):
            return val
        if self.mode == "dir" and s.startswith("@string/"):
            sname = s[len("@string/"):]
            if sname in self.dir_strings:
                return self.dir_strings[sname]
        rid = self._parse_res_id_token(s)
        if rid is not None and rid in self.rid_to_string:
            return self.rid_to_string[rid]
        return val

    def resolve_style_attrs(self, style_ref: Optional[str]) -> Dict[str, str]:
        """Resolves a style ref (including parent chain) to {attr_short_name: formatted_value}."""
        if not style_ref or not style_ref.startswith("@"):
            return {}
        out: Dict[str, str] = {}
        seen: Set[str] = set()

        def walk_dir(ref: str, depth: int = 0) -> None:
            if depth > 8 or ref in seen:
                return
            seen.add(ref)
            sname = ref.split("/", 1)[-1]
            if sname.startswith("0x"):
                sname = f"APKTOOL_DUMMYVAL_{sname}"
            entry = self.dir_styles.get(sname) or self.dir_styles.get(ref.split("/", 1)[-1])
            if not entry:
                return
            parent, items = entry
            if parent:
                walk_dir(parent if parent.startswith("@") else f"@style/{parent}", depth + 1)
            out.update(items)

        def walk_arsc(rid: Optional[int], depth: int = 0) -> None:
            if rid is None or depth > 8 or rid in seen:
                return
            seen.add(str(rid))
            entry = self.rid_to_style.get(rid)
            if not entry:
                return
            parent_rid, items = entry
            if parent_rid:
                walk_arsc(parent_rid, depth + 1)
            for name_rid, idt, idata, istr in items:
                aname = self._learned_attr_names.get(name_rid) or self.rid_to_key.get(name_rid) or f"attr_0x{name_rid:08x}"
                val = self._format_typed_value(idt, idata, istr, name_rid)
                out[aname] = val

        if self.mode == "dir" and not self.rid_to_style:
            walk_dir(style_ref)
        else:
            walk_arsc(self._parse_res_id_token(style_ref))
        return out

    def list_xml_targets(self, res_type: str = "xml") -> List[str]:
        """Lists archive/filesystem targets for all entries of a resource type ('xml' or 'layout')."""
        if self.mode == "zip":
            if self.arsc_loaded:
                targets = [
                    path for rid, path in self.rid_to_zip_path.items()
                    if self.rid_to_type.get(rid) == res_type and path in self._zip_names
                ]
                return sorted(set(targets))
            return sorted(n for n in self._zip_names if n.startswith(f"res/{res_type}/") and n.endswith(".xml"))
        folder = os.path.join(self.source_path, "res", res_type)
        if not os.path.isdir(folder):
            return []
        return sorted(str(p) for p in Path(folder).glob("*.xml"))

    def peek_xml_strings(self, target: str) -> Set[str]:
        """Fast string-pool scan of an XML target without building an ElementTree."""
        if self.mode == "zip":
            raw = self._zf.read(target)
            if len(raw) >= 12 and struct.unpack_from("<H", raw, 0)[0] == 0x0003:
                off = struct.unpack_from("<H", raw, 2)[0]
                if off + 8 <= len(raw):
                    ct, _ch, csz = struct.unpack_from("<HHI", raw, off)
                    if ct == 0x0001:
                        return set(_decode_strpool_strings(raw[off:off + csz]))
            text = raw.decode("utf-8", errors="ignore")
            return set(re.findall(r"<\s*([A-Za-z0-9_.:-]+)", text))
        with open(target, "r", encoding="utf-8", errors="ignore") as f:
            head = f.read(65536)
        return set(re.findall(r"<\s*([A-Za-z0-9_.:-]+)", head))

    def _format_typed_value(
        self,
        dt: int,
        data: int,
        raw_str: str = "",
        attr_res_id: int = 0,
    ) -> str:
        """Formats an Android Res_value (type, data) using decoded resource tables."""
        if dt == 0x00:
            return raw_str
        if dt == 0x01:
            if data == 0:
                return "@null"
            return self.rid_to_ref.get(data, f"@0x{data:08x}")
        if dt == 0x02:
            if data in self.rid_to_key and self.rid_to_key[data] not in ("", "0_resource_name_obfuscated"):
                return f"?attr/{self.rid_to_key[data]}"
            if data in self._learned_attr_names:
                return f"?android:attr/{self._learned_attr_names[data]}" if (data >> 24) == 0x01 else f"?attr/{self._learned_attr_names[data]}"
            return f"?0x{data:08x}"
        if dt == 0x03:
            return raw_str
        if dt == 0x04:
            fval = struct.unpack("<f", struct.pack("<I", data))[0]
            return f"{fval:g}"
        if dt == 0x05:
            return _decode_complex_number(data, is_fraction=False)
        if dt == 0x06:
            return _decode_complex_number(data, is_fraction=True)
        if dt in (0x10, 0x11):
            sval = data - 0x100000000 if (data & 0x80000000) else data
            if attr_res_id in ANDROID_ENUM_ATTRS and sval in ANDROID_ENUM_ATTRS[attr_res_id]:
                return ANDROID_ENUM_ATTRS[attr_res_id][sval]
            return f"0x{data:x}" if dt == 0x11 else str(sval)
        if dt == 0x12:
            return "true" if data != 0 else "false"
        if dt in (0x1C, 0x1D, 0x1E, 0x1F):
            return f"#{data:08x}"
        return raw_str if raw_str else str(data)

    def _decode_axml_bytes(self, raw: bytes) -> Tuple[ET.Element, Set[Tuple[int, str]]]:
        """Decodes binary Android AXML bytes into an ElementTree root plus string-typed attr markers."""
        if len(raw) < 8 or struct.unpack_from("<H", raw, 0)[0] != 0x0003:
            root = ET.fromstring(raw.decode("utf-8", errors="replace"))
            return root, set()

        hdr_sz, total_sz = struct.unpack_from("<HI", raw, 2)
        limit = min(total_sz, len(raw))
        axml_strings: List[str] = []
        rmap: List[int] = []
        root: Optional[ET.Element] = None
        stack: List[ET.Element] = []
        string_flagged: Set[Tuple[int, str]] = set()

        off = hdr_sz
        while off + 8 <= limit:
            ct, ch, csz = struct.unpack_from("<HHI", raw, off)
            if csz < 8:
                break
            if ct == 0x0001:
                axml_strings = _decode_strpool_strings(raw[off:off + csz])
            elif ct == 0x0180:
                cnt = (csz - ch) // 4
                rmap = list(struct.unpack_from(f"<{cnt}I", raw, off + ch))
            elif ct == 0x0102 and off + 36 <= limit:  # START_ELEMENT
                ns_i, name_i, attr_start, attr_size, attr_cnt = struct.unpack_from("<IIHHH", raw, off + 16)
                tag_name = axml_strings[name_i] if 0 <= name_i < len(axml_strings) else "node"
                tag_ns = axml_strings[ns_i] if (ns_i != 0xFFFFFFFF and 0 <= ns_i < len(axml_strings)) else ""
                full_tag = f"{{{tag_ns}}}{tag_name}" if tag_ns else tag_name
                elem = ET.Element(full_tag)

                ao_base = off + 16 + attr_start
                for i in range(attr_cnt):
                    ao = ao_base + i * attr_size
                    if ao + 20 > off + csz:
                        break
                    ans_i, aname_i, raw_i, _vsz, _r0, dt, data = struct.unpack_from("<IIIHBBI", raw, ao)
                    res_id = rmap[aname_i] if 0 <= aname_i < len(rmap) else 0
                    aname = axml_strings[aname_i] if 0 <= aname_i < len(axml_strings) else ""
                    if aname and aname != "0_resource_name_obfuscated":
                        if res_id:
                            self._learned_attr_names.setdefault(res_id, aname)
                    else:
                        if res_id in self._learned_attr_names:
                            aname = self._learned_attr_names[res_id]
                        elif res_id in self.rid_to_key and self.rid_to_key[res_id] not in ("", "0_resource_name_obfuscated"):
                            aname = self.rid_to_key[res_id]
                        else:
                            aname = f"attr_0x{res_id:08x}" if res_id else f"attr_{i}"

                    ans = axml_strings[ans_i] if (ans_i != 0xFFFFFFFF and 0 <= ans_i < len(axml_strings)) else ""
                    attr_key = f"{{{ans}}}{aname}" if ans else aname

                    raw_val = axml_strings[raw_i] if (raw_i != 0xFFFFFFFF and 0 <= raw_i < len(axml_strings)) else ""
                    if dt == 0x03:
                        raw_val = axml_strings[data] if (raw_i == 0xFFFFFFFF and 0 <= data < len(axml_strings)) else raw_val
                        val_str = raw_val
                        string_flagged.add((id(elem), attr_key))
                    else:
                        val_str = self._format_typed_value(dt, data, raw_val, res_id)
                    elem.set(attr_key, val_str)

                if stack:
                    stack[-1].append(elem)
                else:
                    root = elem
                stack.append(elem)
            elif ct == 0x0103:  # END_ELEMENT
                if stack:
                    stack.pop()
            elif ct == 0x0104 and off + 20 <= limit:  # CDATA
                cdata_i = struct.unpack_from("<I", raw, off + 16)[0]
                if stack and 0 <= cdata_i < len(axml_strings):
                    stack[-1].text = (stack[-1].text or "") + axml_strings[cdata_i]
            off += csz

        if root is None:
            raise ValueError("Empty binary AXML document")
        return root, string_flagged

    def parse_xml(self, target_or_ref: str) -> Optional[ET.Element]:
        """Parses any XML target path or '@xml/...' ref into an ElementTree Element."""
        resolved = self.resolve_xml_ref_to_target(target_or_ref) or target_or_ref
        if resolved in self._xml_cache:
            return self._xml_cache[resolved][0]
        if self.mode == "zip":
            if resolved not in self._zip_names:
                return None
            raw = self._zf.read(resolved)
            root, flagged = self._decode_axml_bytes(raw)
        else:
            if not os.path.isfile(resolved):
                return None
            with open(resolved, "rb") as f:
                raw = f.read()
            if len(raw) >= 4 and struct.unpack_from("<H", raw, 0)[0] == 0x0003:
                root, flagged = self._decode_axml_bytes(raw)
            else:
                root = ET.fromstring(raw.decode("utf-8", errors="replace"))
                flagged = set()
        self._xml_cache[resolved] = (root, flagged)
        return root

    def serialize_xml(self, target_or_ref: str) -> Optional[str]:
        """Returns readable UTF-8 XML text for a binary AXML or source XML target."""
        resolved = self.resolve_xml_ref_to_target(target_or_ref) or target_or_ref
        elem = self.parse_xml(resolved)
        if elem is None:
            return None
        _, flagged = self._xml_cache[resolved]
        # Note: in dir mode with existing text XML, return exact serialized form
        if self.mode == "dir" and flagged == set():
            with open(resolved, "r", encoding="utf-8", errors="replace") as f:
                return f.read()
        return _serialize_xml_tree(elem, flagged if self.mode == "zip" else None)

    def export_referenced_values_xmls(self, ref_tokens: Set[str], values_dir: str) -> None:
        """Writes self-contained strings.xml, ids.xml, and styles.xml for extracted layouts."""
        string_entries: Dict[str, str] = {}
        id_names: Set[str] = set()
        style_entries: Dict[str, Tuple[Optional[str], Dict[str, str]]] = {}
        visited_styles: Set[str] = set()

        def collect_style(sref: str) -> None:
            if not sref or sref in visited_styles:
                return
            visited_styles.add(sref)
            if not sref.startswith("@"):
                sref_canon = f"@style/{sref}"
            else:
                sref_canon = sref
            sname = sref_canon.split("/", 1)[-1]
            rid = self._parse_res_id_token(sref_canon)
            if self.mode == "dir" and not self.rid_to_style:
                key_name = sname if sname in self.dir_styles else (
                    f"APKTOOL_DUMMYVAL_{sname}" if sname.startswith("0x") else sname
                )
                entry = self.dir_styles.get(key_name)
                if entry:
                    parent, items = entry
                    style_entries[key_name] = (parent, dict(items))
                    if parent:
                        collect_style(parent if parent.startswith("@") else f"@style/{parent}")
                return

            if rid is not None and rid in self.rid_to_style:
                disp = self.rid_to_display_name.get(rid, sname)
                parent_rid, items = self.rid_to_style[rid]
                parent_ref = self.rid_to_ref.get(parent_rid) if parent_rid else None
                item_map: Dict[str, str] = {}
                for name_rid, idt, idata, istr in items:
                    aname = (
                        self._learned_attr_names.get(name_rid)
                        or self.rid_to_key.get(name_rid)
                        or f"attr_0x{name_rid:08x}"
                    )
                    if (name_rid >> 24) == 0x01 and ":" not in aname:
                        attr_label = f"android:{aname}"
                    else:
                        attr_label = aname
                    val = self._format_typed_value(idt, idata, istr, name_rid)
                    item_map[attr_label] = val
                style_entries[disp] = (parent_ref, item_map)
                if parent_ref:
                    collect_style(parent_ref)

        for tok in ref_tokens:
            if tok.startswith("@+id/"):
                tok = "@id/" + tok[5:]
            rid = self._parse_res_id_token(tok)
            if tok.startswith("@id/") or (rid is not None and self.rid_to_type.get(rid) == "id"):
                norm = self.normalize_id(tok)
                if norm.startswith("@id/"):
                    id_names.add(norm[4:])
            elif tok.startswith("@string/") or (rid is not None and self.rid_to_type.get(rid) == "string"):
                resolved = self.resolve_string(tok)
                if resolved is not None and resolved != tok:
                    sname = self.rid_to_display_name.get(rid) if rid is not None else tok.split("/", 1)[-1]
                    if sname:
                        string_entries[sname] = resolved
            elif tok.startswith("@style/") or (rid is not None and self.rid_to_type.get(rid) == "style"):
                collect_style(tok)

        os.makedirs(values_dir, exist_ok=True)
        if string_entries:
            lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
            for sname in sorted(string_entries):
                lines.append(f'  <string name="{_escape_xml_text(sname)}">{_escape_xml_text(string_entries[sname])}</string>')
            lines.append("</resources>\n")
            with open(os.path.join(values_dir, "strings.xml"), "w", encoding="utf-8") as f:
                f.write("\n".join(lines))
        if id_names:
            lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
            for iname in sorted(id_names):
                lines.append(f'  <item type="id" name="{_escape_xml_text(iname)}"/>')
            lines.append("</resources>\n")
            with open(os.path.join(values_dir, "ids.xml"), "w", encoding="utf-8") as f:
                f.write("\n".join(lines))
        if style_entries:
            lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
            for sname in sorted(style_entries):
                parent_ref, items = style_entries[sname]
                parent_attr = f' parent="{_escape_xml_text(parent_ref)}"' if parent_ref else ""
                if not items:
                    lines.append(f'  <style name="{_escape_xml_text(sname)}"{parent_attr}/>')
                else:
                    lines.append(f'  <style name="{_escape_xml_text(sname)}"{parent_attr}>')
                    for k, v in items.items():
                        lines.append(f'    <item name="{_escape_xml_text(k)}">{_escape_xml_text(v)}</item>')
                    lines.append("  </style>")
            lines.append("</resources>\n")
            with open(os.path.join(values_dir, "styles.xml"), "w", encoding="utf-8") as f:
                f.write("\n".join(lines))

    @staticmethod
    def _has_pua(text: Optional[str]) -> bool:
        return bool(text) and any(0xE000 <= ord(ch) <= 0xF8FF for ch in text)

    @staticmethod
    def _read_sleb128(buf: bytes, pos: int) -> Tuple[int, int]:
        res = 0
        shift = 0
        n = len(buf)
        while pos < n:
            b = buf[pos]
            pos += 1
            res |= (b & 0x7F) << shift
            shift += 7
            if not (b & 0x80):
                if b & 0x40:
                    res -= 1 << shift
                return res, pos
        return res, pos

    @staticmethod
    def _parse_pb_fields(data: bytes) -> Dict[int, List[Any]]:
        out: Dict[int, List[Any]] = {}
        i, n = 0, len(data)

        def uvar(p: int) -> Tuple[int, int]:
            r, s = 0, 0
            while p < n:
                b = data[p]
                p += 1
                r |= (b & 0x7F) << s
                if not (b & 0x80):
                    return r, p
                s += 7
            return r, p

        while i < n:
            tag, i = uvar(i)
            fn, wt = tag >> 3, tag & 7
            if wt == 0:
                val, i = uvar(i)
            elif wt == 1:
                if i + 8 > n:
                    break
                val = struct.unpack_from("<Q", data, i)[0]
                i += 8
            elif wt == 2:
                ln, i = uvar(i)
                if ln < 0 or i + ln > n:
                    break
                val = data[i : i + ln]
                i += ln
            elif wt == 5:
                if i + 4 > n:
                    break
                val = struct.unpack_from("<I", data, i)[0]
                i += 4
            else:
                break
            out.setdefault(fn, []).append(val)
        return out

    def get_dynamic_layout_registry(self) -> Tuple[Optional[str], Dict[str, Tuple[str, str]]]:
        """Finds Gboard's <layouts> dynamic-layout registry mapping id -> (keys_id, rules_id)."""
        if self._dynamic_registry_cache is not None:
            return self._dynamic_registry_cache
        reg: Dict[str, Tuple[str, str]] = {}
        found_tgt: Optional[str] = None
        for tgt in self.list_xml_targets("xml"):
            sp = self.peek_xml_strings(tgt)
            if not ({"layouts", "rules_id"} <= sp):
                continue
            root = self.parse_xml(tgt)
            if root is None or _strip_ns(root.tag) != "layouts":
                continue
            found_tgt = tgt
            for ch in root:
                if isinstance(ch.tag, str) and _strip_ns(ch.tag) == "layout":
                    lid = ch.get("id", "").strip()
                    kid = ch.get("keys_id", lid).strip() or lid
                    rid = ch.get("rules_id", lid).strip() or lid
                    if lid:
                        reg[lid] = (kid, rid)
            break
        self._dynamic_registry_cache = (found_tgt, reg)
        return self._dynamic_registry_cache

    def _find_lib_integrated_so(self) -> Optional[bytes]:
        """Locates libintegrated_shared_object.so inside base.apk or split ABI APKs."""
        def pick_from_zip(zf: zipfile.ZipFile) -> Optional[bytes]:
            candidates = [n for n in zf.namelist() if os.path.basename(n) == "libintegrated_shared_object.so"]
            if not candidates:
                return None
            for pref in ("arm64-v8a", "armeabi-v7a", "x86_64", "x86"):
                hit = next((c for c in candidates if pref in c), None)
                if hit:
                    return zf.read(hit)
            return zf.read(candidates[0])

        if self._zf is not None:
            res = pick_from_zip(self._zf)
            if res is not None:
                return res
        if self._outer_zf is not None:
            apk_names = [n for n in self._outer_zf.namelist() if n.lower().endswith(".apk")]
            # Prefer arm64/armeabi split APKs first
            apk_names.sort(key=lambda n: (0 if "arm64" in n else 1 if "armeabi" in n else 2, n))
            for aname in apk_names:
                try:
                    with zipfile.ZipFile(io.BytesIO(self._outer_zf.read(aname)), "r") as azf:
                        res = pick_from_zip(azf)
                        if res is not None:
                            return res
                except Exception:
                    continue
        return None

    def _extract_dynamic_pb_blobs(self, so: bytes) -> Dict[str, bytes]:
        """Parses ELF64/ELF32 relocations in libintegrated_shared_object.so to recover dynamic_*.pb blobs."""
        if len(so) < 64 or so[:4] != b"\x7fELF":
            return {}
        ei_class = so[4]
        is_64 = ei_class == 2
        if ei_class not in (1, 2):
            return {}

        if is_64:
            e_phoff, e_shoff = struct.unpack_from("<QQ", so, 32)
            e_phentsize, e_phnum, e_shentsize, e_shnum, e_shstrndx = struct.unpack_from("<HHHHH", so, 54)
            ptr_size, ptr_fmt, rel_type_abs = 8, "<Q", 1027  # R_AARCH64_RELATIVE
        else:
            e_phoff, e_shoff = struct.unpack_from("<II", so, 28)
            e_phentsize, e_phnum, e_shentsize, e_shnum, e_shstrndx = struct.unpack_from("<HHHHH", so, 42)
            ptr_size, ptr_fmt, rel_type_abs = 4, "<I", 23  # R_ARM_RELATIVE

        if e_shoff == 0 or e_shstrndx >= e_shnum:
            return {}
        sh_str_hdr = so[e_shoff + e_shstrndx * e_shentsize : e_shoff + (e_shstrndx + 1) * e_shentsize]
        if is_64:
            shstr_off, shstr_sz = struct.unpack_from("<QQ", sh_str_hdr, 24)
        else:
            shstr_off, shstr_sz = struct.unpack_from("<II", sh_str_hdr, 16)
        shstr = so[shstr_off : shstr_off + shstr_sz]

        secs: Dict[str, Tuple[int, int, int, int]] = {}
        for i in range(e_shnum):
            s = so[e_shoff + i * e_shentsize : e_shoff + (i + 1) * e_shentsize]
            if is_64:
                sh_name, sh_type, _, sh_addr, sh_offset, sh_size = struct.unpack_from("<IIQQQQ", s, 0)
            else:
                sh_name, sh_type, _, sh_addr, sh_offset, sh_size = struct.unpack_from("<IIIIII", s, 0)
            nm = shstr[sh_name:].split(b"\x00", 1)[0].decode("ascii", "ignore")
            secs[nm] = (sh_type, sh_addr, sh_offset, sh_size)

        loads: List[Tuple[int, int, int]] = []
        for i in range(e_phnum):
            p = so[e_phoff + i * e_phentsize : e_phoff + (i + 1) * e_phentsize]
            if is_64:
                p_type, _, p_offset, p_vaddr, _, p_filesz, _ = struct.unpack_from("<IIQQQQQ", p, 0)
            else:
                p_type, p_offset, p_vaddr, _, p_filesz, _, _, _ = struct.unpack_from("<IIIIIIII", p, 0)
            if p_type == 1:
                loads.append((p_vaddr, p_vaddr + p_filesz, p_offset))

        def va_to_off(va: int) -> Optional[int]:
            for st, en, off in loads:
                if st <= va < en:
                    return off + (va - st)
            return None

        if ".data.rel.ro" not in secs:
            return {}
        relocs: Dict[int, int] = {}

        # 1. APS2 (SHT_ANDROID_RELA / SHT_ANDROID_REL) or RELA/REL in .rela.dyn / .rel.dyn
        for sec_name in (".rela.dyn", ".rel.dyn"):
            if sec_name not in secs:
                continue
            r_type, _, roff, rsz = secs[sec_name]
            rbuf = so[roff : roff + rsz]
            if rbuf.startswith(b"APS2"):
                pos = 4
                num_relocs, pos = self._read_sleb128(rbuf, pos)
                rel_off, pos = self._read_sleb128(rbuf, pos)
                rel_addend, cnt = 0, 0
                while cnt < num_relocs and pos < len(rbuf):
                    g_size, pos = self._read_sleb128(rbuf, pos)
                    g_flags, pos = self._read_sleb128(rbuf, pos)
                    g_off_d = 0
                    if g_flags & 2:
                        g_off_d, pos = self._read_sleb128(rbuf, pos)
                    g_info = 0
                    if g_flags & 1:
                        g_info, pos = self._read_sleb128(rbuf, pos)
                    if (g_flags & 8) and (g_flags & 4):
                        d_add, pos = self._read_sleb128(rbuf, pos)
                        rel_addend += d_add
                    for _ in range(g_size):
                        cnt += 1
                        if g_flags & 2:
                            rel_off += g_off_d
                        else:
                            d_off, pos = self._read_sleb128(rbuf, pos)
                            rel_off += d_off
                        info = g_info
                        if not (g_flags & 1):
                            info, pos = self._read_sleb128(rbuf, pos)
                        if g_flags & 8:
                            if not (g_flags & 4):
                                d_add, pos = self._read_sleb128(rbuf, pos)
                                rel_addend += d_add
                            addend = rel_addend
                        else:
                            addend = 0
                        if (info & 0xFFFFFFFF) in (rel_type_abs, 1027, 23, 8):
                            relocs[rel_off] = addend
            elif is_64 and r_type == 4:  # SHT_RELA
                for i in range(0, len(rbuf) - 23, 24):
                    r_off, r_info, r_add = struct.unpack_from("<QQq", rbuf, i)
                    if (r_info & 0xFFFFFFFF) in (rel_type_abs, 8):
                        relocs[r_off] = r_add

        # 2. RELR (.relr.dyn) relative compressed relocations (modern NDK builds)
        if ".relr.dyn" in secs:
            _, _, lroff, lrsz = secs[".relr.dyn"]
            lrbuf = so[lroff : lroff + lrsz]
            where = 0
            word_bits = 63 if is_64 else 31
            for i in range(0, len(lrbuf) - ptr_size + 1, ptr_size):
                entry = struct.unpack_from(ptr_fmt, lrbuf, i)[0]
                if (entry & 1) == 0:
                    w_off = va_to_off(entry)
                    if w_off is not None and w_off + ptr_size <= len(so):
                        relocs[entry] = struct.unpack_from(ptr_fmt, so, w_off)[0]
                    where = entry + ptr_size
                else:
                    bitmap = entry >> 1
                    for b_idx in range(word_bits):
                        if bitmap & (1 << b_idx):
                            addr = where + b_idx * ptr_size
                            w_off = va_to_off(addr)
                            if w_off is not None and w_off + ptr_size <= len(so):
                                relocs[addr] = struct.unpack_from(ptr_fmt, so, w_off)[0]
                    where += word_bits * ptr_size

        _, daddr, _, dsz = secs[".data.rel.ro"]
        blobs: Dict[str, bytes] = {}
        for va in range(daddr, daddr + dsz - 3 * ptr_size + 1, ptr_size):
            name_va = relocs.get(va)
            data_va = relocs.get(va + ptr_size)
            if not name_va or not data_va:
                continue
            no, dp, voff = va_to_off(name_va), va_to_off(data_va), va_to_off(va)
            if no is None or dp is None or voff is None:
                continue
            if so[no : no + 8] != b"dynamic_":
                continue
            nm = so[no : no + 96].split(b"\x00", 1)[0].decode("ascii", "ignore")
            sz = struct.unpack_from(ptr_fmt, so, voff + 2 * ptr_size)[0]
            if 0 < sz < 1_000_000 and dp + sz <= len(so):
                blobs[nm] = so[dp : dp + sz]
        return blobs

    def _get_dynamic_pb_blobs(self) -> Dict[str, bytes]:
        if self._dynamic_pb_blobs_cache is None:
            so = self._find_lib_integrated_so()
            self._dynamic_pb_blobs_cache = self._extract_dynamic_pb_blobs(so) if so else {}
        return self._dynamic_pb_blobs_cache

    def load_dynamic_layout_data(self, dynamic_layout_id: str) -> Optional[Dict[str, Any]]:
        """
        Loads & parses dynamic_keys/dynamic_rules metadata for a dynamic layout id
        (either from extracted res/dynamic/<id>.json or base.apk native .pb blobs).
        """
        if not dynamic_layout_id:
            return None
        if dynamic_layout_id in self._dynamic_layout_cache:
            return self._dynamic_layout_cache[dynamic_layout_id]

        # Directory mode sidecar lookup
        if self.mode == "dir":
            base_dir = Path(self.source_path)
            for cand_root in (base_dir, base_dir.parent, base_dir.parent.parent):
                sidecar = cand_root / "res" / "dynamic" / f"{dynamic_layout_id}.json"
                if sidecar.is_file():
                    try:
                        with open(sidecar, "r", encoding="utf-8") as f:
                            data = json.load(f)
                        self._dynamic_layout_cache[dynamic_layout_id] = data
                        return data
                    except Exception:
                        pass

        _, reg = self.get_dynamic_layout_registry()
        keys_id, rules_id = reg.get(dynamic_layout_id, (dynamic_layout_id, dynamic_layout_id))
        blobs = self._get_dynamic_pb_blobs()
        rules_raw = blobs.get(f"dynamic_rules_{rules_id}.pb")
        keys_raw = blobs.get(f"dynamic_keys_{keys_id}.pb")
        if not rules_raw and not keys_raw:
            self._dynamic_layout_cache[dynamic_layout_id] = None
            return None

        dyn_keys: List[str] = []
        key_specs: List[Dict[str, Any]] = []
        seen_key_specs: Set[str] = set()
        if keys_raw:
            kpb = self._parse_pb_fields(keys_raw)
            for raw_item in kpb.get(1, []):
                if not isinstance(raw_item, bytes):
                    continue
                ksub = self._parse_pb_fields(raw_item)
                for b in ksub.get(4, []):
                    if not isinstance(b, bytes):
                        continue
                    primary = ""
                    variants: List[str] = []
                    try:
                        npb = self._parse_pb_fields(b)
                        if 1 in npb and npb[1] and isinstance(npb[1][0], bytes):
                            primary = npb[1][0].decode("utf-8", "ignore")
                        for v in npb.get(2, []):
                            if isinstance(v, bytes):
                                vs = v.decode("utf-8", "ignore")
                                if vs:
                                    variants.append(vs)
                    except Exception:
                        primary = ""
                    if not primary:
                        s = b.decode("utf-8", "ignore")
                        pua_idx = next((idx for idx, ch in enumerate(s) if 0xE000 <= ord(ch) <= 0xF8FF), -1)
                        if pua_idx >= 0:
                            primary = s[pua_idx:]
                    if not primary:
                        continue
                    pua_idx = next((idx for idx, ch in enumerate(primary) if 0xE000 <= ord(ch) <= 0xF8FF), -1)
                    if pua_idx >= 0:
                        tok = primary[pua_idx:]
                        if tok not in dyn_keys:
                            dyn_keys.append(tok)
                    elif primary not in dyn_keys:
                        dyn_keys.append(primary)
                    if primary not in seen_key_specs:
                        seen_key_specs.add(primary)
                        spec_entry: Dict[str, Any] = {"key": primary}
                        if variants:
                            spec_entry["variants"] = variants
                        key_specs.append(spec_entry)

        # Parse both direct PUA substitution rules and regex combining rules (e.g. Indic vowel-matra rules)
        pua_rules: Dict[str, List[Tuple[str, str]]] = {}
        prefix_cov: Dict[str, Set[str]] = {}
        prefix_order: Dict[str, int] = {}
        regex_rules: List[Dict[str, Any]] = []
        key_samples: Dict[str, Dict[str, str]] = {}

        known_triggers: Set[str] = set()
        for ks in key_specs:
            known_triggers.add(ks["key"])
            for v in ks.get("variants", []):
                known_triggers.add(v)

        def _cand_prefixes_from_regex(pat: str) -> List[str]:
            base_cands: List[str] = []
            for cls_m in re.finditer(r"\[([^\]]+)\]", pat):
                cls_body = cls_m.group(1)
                j = 0
                while j < len(cls_body):
                    if j + 2 < len(cls_body) and cls_body[j + 1] == "-":
                        s_cp, e_cp = ord(cls_body[j]), ord(cls_body[j + 2])
                        added = 0
                        for cp in range(s_cp, min(e_cp + 1, s_cp + 48)):
                            ch = chr(cp)
                            if ch not in base_cands and not unicodedata.category(ch).startswith("M"):
                                base_cands.append(ch)
                                added += 1
                                if added >= 3:
                                    break
                        j += 3
                    else:
                        ch = cls_body[j]
                        if ch not in ("^", "\\") and not unicodedata.category(ch).startswith("M") and ch not in base_cands:
                            base_cands.append(ch)
                        j += 1
                if base_cands:
                    break
            viramas = [ch for ch in pat if unicodedata.category(ch) == "Mn" and ch not in ("\u09bc", "\u093c", "\u0a3c", "\u0abc", "\u0b3c", "\u0cbc")]
            out_cands = list(base_cands[:3])
            if len(base_cands) >= 3 and viramas:
                out_cands.append(f"{base_cands[0]}{viramas[0]}{base_cands[2]}")
            return out_cands

        def _expand_backrefs(tmpl: str, match_obj: re.Match) -> str:
            res = re.sub(
                r"\uee5c(\d+)",
                lambda gm: match_obj.group(int(gm.group(1))) if int(gm.group(1)) <= (match_obj.lastindex or 0) else "",
                tmpl,
            )
            return re.sub(r"\u200c{2,}", "\u200c", res)

        if rules_raw:
            rpb = self._parse_pb_fields(rules_raw)
            for raw_rule in rpb.get(1, []):
                if not isinstance(raw_rule, bytes):
                    continue
                rm = self._parse_pb_fields(raw_rule)
                trig = rm.get(1, [b""])[0].decode("utf-8", "ignore") if rm.get(1) else ""
                lbl = rm.get(2, [b""])[0].decode("utf-8", "ignore") if rm.get(2) else ""
                commit_val = rm.get(3, [b""])[0].decode("utf-8", "ignore") if rm.get(3) else lbl
                prio = rm.get(4, [0])[0] if rm.get(4) else 0
                if not trig or not lbl:
                    continue

                is_regex = any(ch in trig for ch in "()[]?+*")
                pua_chars = [ch for ch in trig if 0xE000 <= ord(ch) <= 0xF8FF]

                if not is_regex and pua_chars and not self._has_pua(lbl):
                    if lbl.strip() in ("", "\xa0", "\u200c", "\u200d"):
                        continue
                    pua_tok = pua_chars[0]
                    prefix = "".join(ch for ch in trig if ch != pua_tok)
                    if not prefix:
                        continue
                    pua_rules.setdefault(pua_tok, []).append((prefix, lbl))
                    prefix_cov.setdefault(prefix, set()).add(pua_tok)
                    prefix_order.setdefault(prefix, len(prefix_order))
                    continue

                # Regex or non-PUA dynamic rule (e.g. Bengali/Devanagari consonant + vowel -> matra)
                lbl_fmt = re.sub(r"\uee5c(\d+)", r"$\1", lbl)
                com_fmt = re.sub(r"\uee5c(\d+)", r"$\1", commit_val)
                if len(regex_rules) < 200:
                    regex_rules.append({
                        "pattern": trig,
                        "label_template": lbl_fmt,
                        "commit_template": com_fmt,
                        "priority": prio,
                    })

                if not is_regex or self._has_pua(re.sub(r"\uee5c\d+", "", lbl)):
                    continue

                # Determine trailing trigger key character (after final regex group/quantifier)
                last_meta = max((trig.rfind(mc) for mc in (")", "]", "*", "+", "?")), default=-1)
                trailing = trig[last_meta + 1 :] if last_meta >= 0 else ""
                trig_key = ""
                if trailing:
                    matching_known = [kt for kt in known_triggers if trailing.endswith(kt)]
                    trig_key = max(matching_known, key=len) if matching_known else trailing
                if not trig_key or "\uee5c" not in lbl:
                    continue

                try:
                    pat_re = re.compile(trig)
                except re.error:
                    continue
                samp = key_samples.setdefault(trig_key, {})
                for cand in _cand_prefixes_from_regex(trig):
                    if len(samp) >= 4:
                        break
                    m = pat_re.fullmatch(cand + trig_key)
                    if m:
                        out_lbl = _expand_backrefs(lbl, m)
                        if out_lbl and cand not in samp:
                            samp[cand] = out_lbl

        # Pick best uniform anchor prefix covering maximum PUA triggers (tie-break by rule order, e.g. 'ꕉ' / 'ህ')
        best_prefix = max(prefix_cov, key=lambda p: (len(prefix_cov[p]), -prefix_order[p]), default="")

        pua_defaults: Dict[str, str] = {}
        pua_labels: Dict[str, str] = {}
        pua_samples: Dict[str, Dict[str, str]] = {}
        for pua_tok, pairs in pua_rules.items():
            # Check for NFD combining diacritic pattern (e.g. Basaa: 'a\ue000' -> 'à')
            diacritic_marks: List[str] = []
            for pref, out_lbl in pairs[:12]:
                nfd = unicodedata.normalize("NFD", out_lbl)
                if len(nfd) >= 2 and nfd[0].lower() == pref.lower():
                    marks = "".join(c for c in nfd[1:] if unicodedata.category(c).startswith("M"))
                    if marks:
                        diacritic_marks.append(marks)
            if diacritic_marks and len(diacritic_marks) >= max(1, min(len(pairs), 12) // 2):
                # Store bare combining mark in pua_defaults so char stays clean; keep dotted circle in pua_labels
                top_mark = max(set(diacritic_marks), key=diacritic_marks.count)
                pua_defaults[pua_tok] = top_mark
                pua_labels[pua_tok] = "\u25cc" + top_mark
            else:
                anchor_lbl = next((lbl for pref, lbl in pairs if pref == best_prefix), None)
                pua_defaults[pua_tok] = anchor_lbl or pairs[0][1]

            samp: Dict[str, str] = {}
            for pref, out_lbl in pairs:
                if pref not in samp:
                    samp[pref] = out_lbl
                if len(samp) >= 6:
                    break
            pua_samples[pua_tok] = samp

        res_data: Dict[str, Any] = {
            "id": dynamic_layout_id,
            "keys_id": keys_id,
            "rules_id": rules_id,
            "keys": dyn_keys,
            "default_prefix": best_prefix,
            "pua_defaults": pua_defaults,
            "pua_samples": pua_samples,
        }
        if pua_labels:
            res_data["pua_labels"] = pua_labels
        if key_specs:
            res_data["key_specs"] = key_specs
        if key_samples:
            res_data["key_samples"] = key_samples
        if regex_rules:
            res_data["regex_rules"] = regex_rules
        self._dynamic_layout_cache[dynamic_layout_id] = res_data
        return res_data


# ==============================================================================
# Gboard XML Grammar Resolver, Extractor & Decompiler
# ==============================================================================

DEFAULT_EVAL_CONDITIONS: Dict[str, str] = {
    "device": "phone",
    "device_size": "normal",
    "orientation": "portrait",
    "keyboard_mode": "normal",
    "split_keyboard": "false",
    "enable_number_row": "false",
    "number_row": "false",
    "enable_secondary_symbols": "true",
    "show_secondary_symbols": "true",
    "show_secondary_digits": "true",
    "show_comma_key": "true",
    "show_period_key": "true",
    "show_suggestions": "true",
    "enable_sc_tc": "false",
    "enable_pk_simulator": "false",
    "enable_pk_simulator_setting": "false",
    "enable_more_candidates_view_for_multilingual": "false",
    "enable_inline_composing_on_tablet": "false",
    "physical_keyboard": "nokeys",
    "one_handed_mode": "false",
    "ime_action": "",
}

COND_COMBINATOR_TAGS = {"any_of", "all_of", "none_of", "cond"}
COND_BRANCH_TAGS = {"if", "ifnot", "else_if", "else_ifnot", "else"}


class GboardXmlResolver:
    """
    Evaluates Gboard's conditional streaming XML grammar (<include>, <if>/<ifnot>/
    <else_if>/<else_ifnot>/<else>, <any_of>/<all_of>/<none_of>/<cond>, <attrs>,
    <softkey_template>, <unicode_range>, <softkey_list>, <merge>, <merge_key_mapping>).
    """

    _PARAM_RE = re.compile(r"\{([A-Za-z0-9_]+)\}")
    _SK_VAR_RE = re.compile(r"\$([A-Za-z0-9_]+)(?:=([^$]*))?\$")

    def __init__(self, reader: ApkResourceReader, conditions: Optional[Dict[str, str]] = None):
        self.reader = reader
        self.base_conditions: Dict[str, str] = dict(DEFAULT_EVAL_CONDITIONS)
        if conditions:
            self.base_conditions.update({k: str(v) for k, v in conditions.items()})

    @staticmethod
    def expand_class_name(cls_name: str) -> str:
        if cls_name and cls_name.startswith("."):
            return "com.google.android.apps.inputmethod" + cls_name
        return cls_name

    def expand_params(self, text: Optional[str], params: Dict[str, str]) -> str:
        if text is None:
            return ""
        s = str(text)
        for _ in range(2):
            if "{" not in s:
                break
            s_next = self._PARAM_RE.sub(lambda m: params.get(m.group(1), m.group(0)), s)
            if s_next == s:
                break
            s = s_next
        return s

    def _match_single_condition(self, key: str, expected_raw: str, env: Dict[str, str]) -> bool:
        expected = self.expand_params(expected_raw, env)
        actual = env.get(key)
        for alt_raw in expected.split("|"):
            alt = alt_raw.strip()
            negate = False
            if alt.startswith("!"):
                negate = True
                alt = alt[1:].strip()
            matched = False
            if actual is None:
                matched = (alt.lower() == "false")
            else:
                a_low = actual.lower().replace("_", "-")
                e_low = alt.lower().replace("_", "-")
                if a_low == e_low:
                    matched = True
                elif key == "language" and e_low:
                    if a_low.startswith(e_low + "-"):
                        matched = True
                    elif {a_low, e_low} <= {"mul-xi", "mul-x-ipa", "mul-latn-x-ipa"}:
                        matched = True
                elif alt == "*" and actual != "":
                    matched = True
            if negate:
                matched = not matched
            if matched:
                return True
        return False

    def _eval_combinator(self, node: ET.Element, env: Dict[str, str]) -> bool:
        tag = _strip_ns(node.tag)
        if tag in ("cond", "if", "ifnot", "else_if", "else_ifnot", "all_of"):
            for k, v in node.attrib.items():
                short = k.split("}", 1)[-1]
                if not self._match_single_condition(short, v, env):
                    return False
            sub_conds = [c for c in node if isinstance(c.tag, str) and _strip_ns(c.tag) in COND_COMBINATOR_TAGS]
            return all(self._eval_combinator(c, env) for c in sub_conds)
        if tag == "any_of":
            sub_conds = [c for c in node if isinstance(c.tag, str) and _strip_ns(c.tag) in COND_COMBINATOR_TAGS]
            return any(self._eval_combinator(c, env) for c in sub_conds)
        if tag == "none_of":
            sub_conds = [c for c in node if isinstance(c.tag, str) and _strip_ns(c.tag) in COND_COMBINATOR_TAGS]
            return not any(self._eval_combinator(c, env) for c in sub_conds)
        return True

    def iter_resolved_children(
        self,
        parent: ET.Element,
        params: Dict[str, str],
        include_stack: Tuple[str, ...] = (),
        parent_attrs_out: Optional[Dict[str, str]] = None,
    ):
        """Yields (child_elem, child_params, child_include_stack), resolving <if>, <attrs>, and <include>."""
        env = {**params, **self.base_conditions}
        prev_cond_matched: Optional[bool] = None

        for child in parent:
            if not isinstance(child.tag, str):
                continue
            tag = _strip_ns(child.tag)

            if tag in COND_COMBINATOR_TAGS:
                continue

            if tag in COND_BRANCH_TAGS:
                if tag == "if":
                    matched = self._eval_combinator(child, env)
                    prev_cond_matched = matched
                    take = matched
                elif tag == "ifnot":
                    matched = not self._eval_combinator(child, env)
                    prev_cond_matched = matched
                    take = matched
                elif tag == "else_if":
                    if prev_cond_matched:
                        take = False
                    else:
                        matched = self._eval_combinator(child, env)
                        prev_cond_matched = matched
                        take = matched
                elif tag == "else_ifnot":
                    if prev_cond_matched:
                        take = False
                    else:
                        matched = not self._eval_combinator(child, env)
                        prev_cond_matched = matched
                        take = matched
                else:  # else
                    take = (prev_cond_matched is False)
                    prev_cond_matched = True
                if take:
                    yield from self.iter_resolved_children(child, params, include_stack, parent_attrs_out)
                continue

            prev_cond_matched = None

            if tag == "attrs":
                for k, v in child.attrib.items():
                    short = k.split("}", 1)[-1]
                    expanded = self.expand_params(v, params)
                    if parent_attrs_out is not None:
                        parent_attrs_out[short] = expanded
                    params[short] = expanded
                env.update(params)
                continue

            if tag == "include":
                href = self.expand_params(_get_elem_attr(child, "href"), params)
                if href:
                    target = self.reader.resolve_xml_ref_to_target(href, "xml")
                    if target and target not in include_stack:
                        inc_root = self.reader.parse_xml(target)
                        if inc_root is not None:
                            new_params = dict(params)
                            for k, v in child.attrib.items():
                                short = k.split("}", 1)[-1]
                                if short != "href":
                                    new_params[short] = self.expand_params(v, params)
                            for k, v in inc_root.attrib.items():
                                short = k.split("}", 1)[-1]
                                if short not in new_params:
                                    new_params[short] = self.expand_params(v, new_params)
                            yield from self.iter_resolved_children(
                                inc_root, new_params, include_stack + (target,), parent_attrs_out
                            )
                continue

            yield child, dict(params), include_stack

    def _expand_sk_template_attr(
        self, raw_val: str, sk_params: Dict[str, str], ctx_params: Dict[str, str]
    ) -> Optional[Tuple[str, bool]]:
        """
        Expands '$var$' and '$var=default$' placeholders in softkey template child attrs.
        Returns (expanded_str, used_explicit_var) or None if an unqualified '$var$' is missing.
        """
        if "$" not in raw_val:
            return self.expand_params(raw_val, ctx_params), True
        used_explicit = False
        missing = False

        def repl(m: re.Match) -> str:
            nonlocal used_explicit, missing
            var_name = m.group(1)
            default_val = m.group(2)
            if var_name in sk_params:
                used_explicit = True
                return sk_params[var_name]
            if var_name in ctx_params:
                used_explicit = True
                return ctx_params[var_name]
            if default_val is not None:
                return default_val
            missing = True
            return ""

        out = self._SK_VAR_RE.sub(repl, raw_val)
        if missing:
            return None
        return self.expand_params(out, ctx_params), used_explicit

    def resolve_keyboard_def(
        self,
        def_ref: str,
        merge_refs: Optional[List[str]] = None,
        init_params: Optional[Dict[str, str]] = None,
    ) -> Dict[str, Any]:
        """
        Fully resolves a Gboard <KeyboardDef> XML (plus <merge def=.../> layers),
        producing keyboard metadata, per-view softkeys, mappings, body layout refs, and conditions.
        """
        kb_attrs: Dict[str, str] = {}
        views: Dict[str, Dict[str, Any]] = {}
        raw_conditions: List[Dict[str, Any]] = []

        def ensure_view(vtype: str) -> Dict[str, Any]:
            if vtype not in views:
                views[vtype] = {
                    "type": vtype,
                    "layout": None,
                    "direction": "locale",
                    "scalable": True,
                    "templates": {},
                    "softkeys": {},
                    "mappings": {
                        "BASE": {},
                        "SHIFT": {},
                        "CAPS": {},
                        "ALT": {},
                    },
                    "extra_mappings": {},
                    "legacy_rows": None,
                }
            return views[vtype]

        def parse_state_list(state_str: Optional[str]) -> List[str]:
            if not state_str:
                return ["BASE"]
            out: List[str] = []
            for part in state_str.split(","):
                tok = part.strip().upper()
                if not tok or tok == "BASE" or tok == "NORMAL":
                    out.append("BASE")
                elif tok in ("SHIFT", "SHIFTED"):
                    out.append("SHIFT")
                elif tok in ("CAPS", "CAPS_LOCK"):
                    out.append("CAPS")
                elif tok == "ALT":
                    out.append("ALT")
                else:
                    out.append(tok)
            return out or ["BASE"]

        def build_softkey_record(
            sk_elem: ET.Element,
            sk_params: Dict[str, str],
            view_state: Dict[str, Any],
            splitter: str,
            default_tmpl_id: str,
            inc_stack: Tuple[str, ...],
        ) -> Optional[Dict[str, Any]]:
            # Resolve own attrs (supporting template placeholders if inherited)
            own_attrs: Dict[str, str] = {}
            for k, v in sk_elem.attrib.items():
                short = k.split("}", 1)[-1]
                own_attrs[short] = self.expand_params(v, sk_params)

            merged_sk_params = dict(sk_params)
            merged_sk_params.update(own_attrs)
            local_splitter = own_attrs.get("splitter", splitter)
            tmpl_ref = own_attrs.get("template_id") or default_tmpl_id
            tmpl_id = self.reader.normalize_id(tmpl_ref) if tmpl_ref else ""

            sk_id = self.reader.normalize_id(own_attrs.get("id", ""))
            actions: List[Dict[str, Any]] = []
            labels: List[Dict[str, str]] = []
            icons: List[Dict[str, str]] = []
            legacy_popups: List[str] = []

            def collect_child_node(c_elem: ET.Element, c_params: Dict[str, str], c_stack: Tuple[str, ...], is_tmpl: bool = False):
                ctag = _strip_ns(c_elem.tag)
                if ctag == "attrs":
                    for k, v in c_elem.attrib.items():
                        short = k.split("}", 1)[-1]
                        res_v = self._expand_sk_template_attr(v, merged_sk_params, c_params) if is_tmpl else (self.expand_params(v, c_params), True)
                        if res_v is not None:
                            own_attrs[short] = res_v[0]
                    return
                if ctag in ("action", "label", "icon"):
                    resolved_attrs: Dict[str, str] = {}
                    any_explicit = False
                    for k, v in c_elem.attrib.items():
                        short = k.split("}", 1)[-1]
                        if is_tmpl:
                            exp = self._expand_sk_template_attr(v, merged_sk_params, c_params)
                            if exp is None:
                                return
                            resolved_attrs[short] = exp[0]
                            if exp[1]:
                                any_explicit = True
                        else:
                            resolved_attrs[short] = self.expand_params(v, c_params)
                    # Skip optional template <label value=""/> or <action data=""/> when unbound default was empty
                    if is_tmpl and ctag == "label" and resolved_attrs.get("value", "") == "":
                        return
                    if is_tmpl and ctag == "icon" and resolved_attrs.get("value", "") == "":
                        return
                    if is_tmpl and ctag == "action" and "$" in str(c_elem.attrib) and not any_explicit and resolved_attrs.get("data", None) == "":
                        return

                    if ctag == "action":
                        a_rec = dict(resolved_attrs)
                        if local_splitter:
                            a_rec["_splitter"] = local_splitter
                        actions.append(a_rec)
                    elif ctag == "label":
                        labels.append(resolved_attrs)
                    elif ctag == "icon":
                        icons.append(resolved_attrs)
                elif ctag == "popup_keys":
                    for item in c_elem:
                        if isinstance(item.tag, str) and _strip_ns(item.tag) == "item":
                            pdata = item.get("data")
                            if pdata is not None:
                                legacy_popups.append(_unescape_aapt_literal(pdata))

            if tmpl_id and tmpl_id in view_state["templates"]:
                tmpl_elem = view_state["templates"][tmpl_id]
                for tk, tv in tmpl_elem.attrib.items():
                    short = tk.split("}", 1)[-1]
                    if short == "id" or short in own_attrs:
                        continue
                    exp = self._expand_sk_template_attr(tv, merged_sk_params, sk_params)
                    if exp is not None:
                        own_attrs[short] = exp[0]
                for sub_elem, sub_params, sub_stack in self.iter_resolved_children(tmpl_elem, sk_params, inc_stack, own_attrs):
                    collect_child_node(sub_elem, sub_params, sub_stack, is_tmpl=True)

            for sub_elem, sub_params, sub_stack in self.iter_resolved_children(sk_elem, sk_params, inc_stack, own_attrs):
                collect_child_node(sub_elem, sub_params, sub_stack, is_tmpl=False)

            if not sk_id:
                return None

            # Support legacy <softkey id="..." label="q" keycode="KEYCODE_Q"/> without children
            if not actions and own_attrs.get("keycode"):
                actions.append({
                    "type": "PRESS",
                    "keycode": own_attrs["keycode"],
                    "data": own_attrs.get("label", ""),
                })
            if not labels and own_attrs.get("label") is not None:
                labels.append({"location": "@id/gl_softkey_label", "value": own_attrs["label"]})
            if not icons and own_attrs.get("icon"):
                icons.append({"location": "@id/gl_softkey_icon", "value": own_attrs["icon"]})
            if legacy_popups:
                actions.append({
                    "type": "LONG_PRESS",
                    "keycode": "PLAIN_TEXT",
                    "data": legacy_popups,
                    "_is_list": True,
                })

            return {
                "id": sk_id,
                "attrs": own_attrs,
                "actions": actions,
                "labels": labels,
                "icons": icons,
                "splitter": local_splitter,
            }

        def process_softkeys_node(
            node: ET.Element,
            params: Dict[str, str],
            view_state: Dict[str, Any],
            splitter: str,
            default_tmpl_id: str,
            inc_stack: Tuple[str, ...],
        ) -> None:
            href = _get_elem_attr(node, "href")
            if href:
                href_exp = self.expand_params(href, params)
                target = self.reader.resolve_xml_ref_to_target(href_exp, "xml")
                if target and target not in inc_stack:
                    ext_root = self.reader.parse_xml(target)
                    if ext_root is not None:
                        ext_params = dict(params)
                        for k, v in node.attrib.items():
                            short = k.split("}", 1)[-1]
                            if short != "href":
                                ext_params[short] = self.expand_params(v, params)
                        for k, v in ext_root.attrib.items():
                            short = k.split("}", 1)[-1]
                            if short not in ext_params:
                                ext_params[short] = self.expand_params(v, ext_params)
                        for ch, ch_p, ch_st in self.iter_resolved_children(ext_root, ext_params, inc_stack + (target,)):
                            ch_tag = _strip_ns(ch.tag)
                            if ch_tag == "softkeys":
                                process_softkeys_node(ch, ch_p, view_state, splitter, default_tmpl_id, ch_st)
                            elif ch_tag == "softkey_list":
                                process_softkey_list(ch, ch_p, view_state, splitter, default_tmpl_id, ch_st)
                            elif ch_tag == "softkey_template":
                                tid = self.reader.normalize_id(_get_elem_attr(ch, "id"))
                                if tid:
                                    view_state["templates"][tid] = ch
                            elif ch_tag == "softkey":
                                sk = build_softkey_record(ch, ch_p, view_state, splitter, default_tmpl_id, ch_st)
                                if sk:
                                    view_state["softkeys"][sk["id"]] = sk
                return

            cur_splitter = self.expand_params(node.get("splitter", splitter), params)
            cur_tmpl = self.expand_params(node.get("template_id", default_tmpl_id), params)
            for ch, ch_p, ch_st in self.iter_resolved_children(node, params, inc_stack):
                ch_tag = _strip_ns(ch.tag)
                if ch_tag == "softkey_template":
                    tid = self.reader.normalize_id(self.expand_params(_get_elem_attr(ch, "id"), ch_p))
                    if tid:
                        view_state["templates"][tid] = ch
                elif ch_tag == "softkey_list":
                    process_softkey_list(ch, ch_p, view_state, cur_splitter, cur_tmpl, ch_st)
                elif ch_tag == "unicode_range":
                    process_unicode_range(ch, ch_p, view_state, cur_splitter, cur_tmpl, ch_st)
                elif ch_tag == "softkey":
                    sk = build_softkey_record(ch, ch_p, view_state, cur_splitter, cur_tmpl, ch_st)
                    if sk:
                        view_state["softkeys"][sk["id"]] = sk
                elif ch_tag == "softkeys":
                    process_softkeys_node(ch, ch_p, view_state, cur_splitter, cur_tmpl, ch_st)

        def process_softkey_list(
            node: ET.Element,
            params: Dict[str, str],
            view_state: Dict[str, Any],
            splitter: str,
            default_tmpl_id: str,
            inc_stack: Tuple[str, ...],
        ) -> None:
            cur_splitter = self.expand_params(node.get("splitter", splitter), params)
            cur_tmpl = self.expand_params(node.get("template_id", default_tmpl_id), params)
            for ch, ch_p, ch_st in self.iter_resolved_children(node, params, inc_stack):
                ch_tag = _strip_ns(ch.tag)
                if ch_tag == "softkey":
                    sk = build_softkey_record(ch, ch_p, view_state, cur_splitter, cur_tmpl, ch_st)
                    if sk:
                        view_state["softkeys"][sk["id"]] = sk
                elif ch_tag == "unicode_range":
                    process_unicode_range(ch, ch_p, view_state, cur_splitter, cur_tmpl, ch_st)
                elif ch_tag == "softkey_template":
                    tid = self.reader.normalize_id(self.expand_params(_get_elem_attr(ch, "id"), ch_p))
                    if tid:
                        view_state["templates"][tid] = ch

        def parse_codepoint(token: str) -> Optional[int]:
            t = token.strip()
            if not t:
                return None
            if t.upper().startswith(("U+", "0X")):
                return int(t[2:], 16)
            if len(t) == 1 and not t.isdigit():
                return ord(t)
            return int(t)

        def process_unicode_range(
            node: ET.Element,
            params: Dict[str, str],
            view_state: Dict[str, Any],
            splitter: str,
            default_tmpl_id: str,
            inc_stack: Tuple[str, ...],
        ) -> None:
            from_cp = parse_codepoint(self.expand_params(node.get("from", ""), params))
            to_cp = parse_codepoint(self.expand_params(node.get("to", ""), params))
            param_name = self.expand_params(node.get("param", "char"), params)
            skip_raw = self.expand_params(node.get("skip", ""), params)
            skip_cps: Set[int] = set()
            for tok in re.split(r"[\s,]+", skip_raw):
                cp = parse_codepoint(tok) if tok else None
                if cp is not None:
                    skip_cps.add(cp)
            if from_cp is None or to_cp is None:
                return
            for cp in range(from_cp, to_cp + 1):
                if cp in skip_cps:
                    continue
                loop_params = dict(params)
                loop_params[param_name] = chr(cp)
                for ch, ch_p, ch_st in self.iter_resolved_children(node, loop_params, inc_stack):
                    if _strip_ns(ch.tag) == "softkey":
                        sk = build_softkey_record(ch, ch_p, view_state, splitter, default_tmpl_id, ch_st)
                        if sk:
                            view_state["softkeys"][sk["id"]] = sk

        def process_key_mapping(
            node: ET.Element,
            params: Dict[str, str],
            view_state: Dict[str, Any],
            inc_stack: Tuple[str, ...],
        ) -> None:
            state_attr = self.expand_params(node.get("state", ""), params)
            exclude_attr = self.expand_params(node.get("exclude_state", ""), params)
            states = parse_state_list(state_attr)
            excludes = set(parse_state_list(exclude_attr)) if exclude_attr else set()

            # Check legacy <row><key softkey=... weight=.../></row> format first
            rows_found = [ch for ch, _, _ in self.iter_resolved_children(node, params, inc_stack) if _strip_ns(ch.tag) == "row"]
            if rows_found:
                legacy_rows: List[List[Tuple[str, float]]] = []
                for row_el in rows_found:
                    r_items: List[Tuple[str, float]] = []
                    for key_el, kp, _ in self.iter_resolved_children(row_el, params, inc_stack):
                        if _strip_ns(key_el.tag) == "key":
                            sk_ref = self.reader.normalize_id(self.expand_params(key_el.get("softkey", ""), kp))
                            w_str = self.expand_params(key_el.get("weight", "1.0"), kp)
                            try:
                                w_val = float(w_str)
                            except ValueError:
                                w_val = 1.0
                            r_items.append((sk_ref, w_val))
                    if r_items:
                        legacy_rows.append(r_items)
                if "BASE" in states and view_state["legacy_rows"] is None:
                    view_state["legacy_rows"] = legacy_rows
                # Also map synthetic gl_key_r_c ids for layer lookup
                for r_idx, r_items in enumerate(legacy_rows):
                    for c_idx, (sk_ref, _) in enumerate(r_items):
                        syn_vid = f"@id/gl_key_{r_idx}_{c_idx}"
                        for st in states:
                            if st in excludes:
                                continue
                            bucket = view_state["mappings"] if st in view_state["mappings"] else view_state["extra_mappings"]
                            bucket.setdefault(st, {})[syn_vid] = sk_ref
                return

            for ch, ch_p, _ in self.iter_resolved_children(node, params, inc_stack):
                if _strip_ns(ch.tag) != "mapping":
                    continue
                vid = self.reader.normalize_id(self.expand_params(_get_elem_attr(ch, "view_id"), ch_p))
                kid = self.reader.normalize_id(self.expand_params(_get_elem_attr(ch, "key_id"), ch_p))
                if not vid or not kid:
                    continue
                for st in states:
                    if st in excludes:
                        continue
                    if st in view_state["mappings"]:
                        view_state["mappings"][st][vid] = kid
                    else:
                        view_state["extra_mappings"].setdefault(st, {})[vid] = kid

        def clone_sk(sk: Dict[str, Any], new_id: str) -> Dict[str, Any]:
            return {
                "id": new_id,
                "attrs": dict(sk["attrs"]),
                "actions": [dict(a) for a in sk["actions"]],
                "labels": [dict(l) for l in sk["labels"]],
                "icons": [dict(i) for i in sk["icons"]],
                "splitter": sk["splitter"],
            }

        def split_act_pairs(act: Dict[str, Any], sk: Dict[str, Any]) -> Tuple[List[str], List[str]]:
            act_spl = act.get("_splitter") or sk.get("splitter") or ","
            raw_d = act.get("data")
            if isinstance(raw_d, list):
                d_items = [str(x) for x in raw_d]
            elif sk.get("splitter"):
                d_items = [x for x in _unescape_aapt_literal(raw_d or "").split(act_spl) if x]
            else:
                d_items = [_unescape_aapt_literal(raw_d or "")] if raw_d else []
            raw_l = act.get("popup_label")
            if isinstance(raw_l, list):
                l_items = [str(x) for x in raw_l]
            elif raw_l:
                l_items = [x for x in _unescape_aapt_literal(raw_l).split(act_spl)] if sk.get("splitter") else [_unescape_aapt_literal(raw_l)]
            else:
                l_items = []
            return d_items, l_items

        def merge_softkey_data(
            base_sk: Dict[str, Any],
            overlay_sk: Dict[str, Any],
            insertion_index: Optional[int],
            new_id: str,
        ) -> Dict[str, Any]:
            merged = clone_sk(base_sk, new_id)
            for ov_act in overlay_sk["actions"]:
                ov_type = ov_act.get("type", "").upper()
                if ov_type == "LONG_PRESS":
                    # Merge LONG_PRESS popups respecting merge_insertion_index
                    existing_lp = next((a for a in merged["actions"] if a.get("type", "").upper() == "LONG_PRESS"), None)
                    if existing_lp is not None:
                        ov_d, ov_l = split_act_pairs(ov_act, overlay_sk)
                        bs_d, bs_l = split_act_pairs(existing_lp, base_sk)
                        ov_pairs = [(d, ov_l[i] if i < len(ov_l) else "") for i, d in enumerate(ov_d)]
                        bs_pairs = [(d, bs_l[i] if i < len(bs_l) else "") for i, d in enumerate(bs_d)]
                        combined = (ov_pairs + bs_pairs) if insertion_index == 0 else (bs_pairs + ov_pairs)
                        dedup_d: List[str] = []
                        dedup_l: List[str] = []
                        seen_d: Set[str] = set()
                        for d_item, l_item in combined:
                            if d_item and d_item not in seen_d:
                                seen_d.add(d_item)
                                dedup_d.append(d_item)
                                dedup_l.append(l_item)
                        existing_lp["data"] = dedup_d
                        existing_lp["_is_list"] = True
                        if any(dedup_l):
                            existing_lp["popup_label"] = dedup_l
                        continue
                merged["actions"].append(dict(ov_act))
            for ov_lbl in overlay_sk["labels"]:
                merged["labels"].append(dict(ov_lbl))
            for ov_ic in overlay_sk["icons"]:
                merged["icons"].append(dict(ov_ic))
            return merged

        merge_counter = 0

        def process_merge_key_mapping(
            node: ET.Element,
            params: Dict[str, str],
            view_state: Dict[str, Any],
            inc_stack: Tuple[str, ...],
        ) -> None:
            nonlocal merge_counter
            state_attr = self.expand_params(node.get("state", ""), params)
            exclude_attr = self.expand_params(node.get("exclude_state", ""), params)
            excludes = set(parse_state_list(exclude_attr)) if exclude_attr else set()
            if state_attr:
                target_states = [st for st in parse_state_list(state_attr) if st not in excludes]
            else:
                target_states = [st for st in ("BASE", "SHIFT", "CAPS", "ALT") if st not in excludes]

            for ch, ch_p, _ in self.iter_resolved_children(node, params, inc_stack):
                if _strip_ns(ch.tag) not in ("mapping", "merge"):
                    continue
                vid = self.reader.normalize_id(self.expand_params(_get_elem_attr(ch, "view_id"), ch_p))
                kid = self.reader.normalize_id(self.expand_params(_get_elem_attr(ch, "key_id"), ch_p))
                idx_str = ch.get("merge_insertion_index")
                ins_idx = int(idx_str) if (idx_str and idx_str.lstrip("-").isdigit()) else None
                overlay_sk = view_state["softkeys"].get(kid)
                if not vid or not kid:
                    continue
                for st in target_states:
                    if st in view_state["mappings"]:
                        st_map = view_state["mappings"][st]
                    else:
                        st_map = view_state["extra_mappings"].setdefault(st, {})
                    cur_kid = st_map.get(vid)
                    cur_sk = view_state["softkeys"].get(cur_kid) if cur_kid else None
                    is_empty_cur = (
                        cur_sk is None
                        or (not cur_sk.get("actions") and not cur_sk.get("labels") and not cur_sk.get("icons"))
                    )
                    if is_empty_cur:
                        st_map[vid] = kid
                    elif overlay_sk:
                        merge_counter += 1
                        new_kid = f"{cur_kid}__merged_{merge_counter}"
                        view_state["softkeys"][new_kid] = merge_softkey_data(cur_sk, overlay_sk, ins_idx, new_kid)
                        st_map[vid] = new_kid

        def process_view_node(node: ET.Element, params: Dict[str, str], inc_stack: Tuple[str, ...]) -> None:
            vtype = self.expand_params(node.get("type", "body"), params)
            vstate = ensure_view(vtype)
            v_attrs = {}
            for k, v in node.attrib.items():
                v_attrs[k.split("}", 1)[-1]] = self.expand_params(v, params)
            if v_attrs.get("layout"):
                vstate["layout"] = v_attrs["layout"]
            if v_attrs.get("direction"):
                vstate["direction"] = v_attrs["direction"]
            if "scalable" in v_attrs:
                vstate["scalable"] = v_attrs["scalable"].lower() != "false"

            for ch, ch_p, ch_st in self.iter_resolved_children(node, params, inc_stack, v_attrs):
                if v_attrs.get("layout"):
                    vstate["layout"] = v_attrs["layout"]
                ch_tag = _strip_ns(ch.tag)
                if ch_tag == "softkeys":
                    process_softkeys_node(ch, ch_p, vstate, "", "", ch_st)
                elif ch_tag == "softkey_template":
                    tid = self.reader.normalize_id(self.expand_params(_get_elem_attr(ch, "id"), ch_p))
                    if tid:
                        vstate["templates"][tid] = ch
                elif ch_tag == "key_mapping":
                    process_key_mapping(ch, ch_p, vstate, ch_st)
                elif ch_tag == "merge_key_mapping":
                    process_merge_key_mapping(ch, ch_p, vstate, ch_st)

        def record_raw_cond(node: ET.Element) -> None:
            expr = " ".join(f"{k.split('}', 1)[-1]}={v}" for k, v in node.attrib.items())
            if expr:
                raw_conditions.append({"if": expr})

        def process_keyboard_node(node: ET.Element, params: Dict[str, str], inc_stack: Tuple[str, ...]) -> None:
            for k, v in node.attrib.items():
                short = k.split("}", 1)[-1]
                if short not in ("def", "type"):
                    kb_attrs[short] = self.expand_params(v, params)
            # Also collect non-evaluated <if> expressions on compiled files as metadata if desired
            for ch in node:
                if isinstance(ch.tag, str) and _strip_ns(ch.tag) == "if":
                    record_raw_cond(ch)
            for ch, ch_p, ch_st in self.iter_resolved_children(node, params, inc_stack, kb_attrs):
                ch_tag = _strip_ns(ch.tag)
                if ch_tag == "view":
                    process_view_node(ch, ch_p, ch_st)
                elif ch_tag == "merge":
                    mref = self.expand_params(_get_elem_attr(ch, "def"), ch_p)
                    if mref:
                        load_keyboard_file(mref, ch_p, ch_st)

        def load_keyboard_file(ref_or_path: str, params: Dict[str, str], inc_stack: Tuple[str, ...]) -> None:
            target = self.reader.resolve_xml_ref_to_target(ref_or_path, "xml") or ref_or_path
            if target in inc_stack:
                return
            root = self.reader.parse_xml(target)
            if root is None:
                return
            local_params = dict(params)
            for k, v in root.attrib.items():
                short = k.split("}", 1)[-1]
                if short not in local_params:
                    local_params[short] = self.expand_params(v, local_params)
            next_stack = inc_stack + (target,)
            rtag = _strip_ns(root.tag)
            if rtag == "keyboard":
                process_keyboard_node(root, local_params, next_stack)
                return
            for ch, ch_p, ch_st in self.iter_resolved_children(root, local_params, next_stack):
                ch_tag = _strip_ns(ch.tag)
                if ch_tag == "keyboard":
                    kb_def_inner = _get_elem_attr(ch, "def")
                    if kb_def_inner:
                        load_keyboard_file(self.expand_params(kb_def_inner, ch_p), ch_p, ch_st)
                    process_keyboard_node(ch, ch_p, ch_st)
                elif ch_tag == "view":
                    process_view_node(ch, ch_p, ch_st)
                elif ch_tag == "softkeys":
                    process_softkeys_node(ch, ch_p, ensure_view("body"), "", "", ch_st)

        base_params = {k: str(v) for k, v in (init_params or {}).items()}
        load_keyboard_file(def_ref, base_params, ())
        for mref in merge_refs or []:
            load_keyboard_file(mref, base_params, ())

        return {
            "attrs": kb_attrs,
            "views": views,
            "raw_conditions": raw_conditions,
        }


class GboardLayoutExtractor:
    """
    Discovers keyboard layouts inside Gboard APKs / APKS bundles / unpacked trees
    and extracts self-contained layout resource trees for inspection or decompilation.
    """

    def __init__(self, reader: ApkResourceReader, conditions: Optional[Dict[str, str]] = None):
        self.reader = reader
        self.resolver = GboardXmlResolver(reader, conditions)

    @staticmethod
    def normalize_lang(tag: Optional[str]) -> str:
        if not tag:
            return "en-US"
        parts = [p for p in tag.strip().replace("_", "-").split("-") if p]
        if not parts:
            return "en-US"
        parts[0] = parts[0].lower()
        for i in range(1, len(parts)):
            if len(parts[i]) == 2 and parts[i].isalpha():
                parts[i] = parts[i].upper()
            elif len(parts[i]) == 4 and parts[i].isalpha():
                parts[i] = parts[i].title()
        return "-".join(parts)

    def _read_method_subtypes(self) -> Tuple[Dict[Tuple[str, str], str], List[Dict[str, str]]]:
        """Reads res/xml/method.xml subtype labels and variant mappings."""
        by_key: Dict[Tuple[str, str], str] = {}
        subtypes: List[Dict[str, str]] = []
        method_target = self.reader.resolve_xml_ref_to_target("@xml/method", "xml")
        if not method_target:
            return by_key, subtypes
        root = self.reader.parse_xml(method_target)
        if root is None:
            return by_key, subtypes
        for elem in root.iter():
            if not isinstance(elem.tag, str) or _strip_ns(elem.tag) != "subtype":
                continue
            locale = _get_elem_attr(elem, "imeSubtypeLocale", ANDROID_NS) or ""
            label_raw = _get_elem_attr(elem, "label", ANDROID_NS) or ""
            extra = _get_elem_attr(elem, "imeSubtypeExtraValue", ANDROID_NS) or ""
            label = self.reader.resolve_string(label_raw) or label_raw
            variant = ""
            for kv in extra.split(","):
                if kv.startswith("KeyboardLayoutSet="):
                    variant = kv.split("=", 1)[1].strip()
                    break
            norm_lang = self.normalize_lang(locale) if locale else ""
            subtypes.append({
                "locale": locale,
                "language": norm_lang,
                "variant": variant,
                "label": label,
                "extra": extra,
            })
            if norm_lang and variant:
                by_key[(norm_lang.lower(), variant.lower())] = label
            if variant and ("", variant.lower()) not in by_key:
                by_key[("", variant.lower())] = label
        return by_key, subtypes

    def discover_layouts(self) -> List[Dict[str, Any]]:
        """Scans all IME and KeyboardGroup XMLs in the APK to catalog available keyboard layouts."""
        subtype_labels, _ = self._read_method_subtypes()
        xml_targets = self.reader.list_xml_targets("xml")
        candidate_targets: List[str] = []

        for tgt in xml_targets:
            sp = self.reader.peek_xml_strings(tgt)
            if sp & {"imes", "ime", "keyboard_group"}:
                candidate_targets.append(tgt)

        records: List[Dict[str, Any]] = []
        seen_kbg_targets: Set[str] = set()
        ime_root_targets: List[str] = []

        for tgt in candidate_targets:
            root = self.reader.parse_xml(tgt)
            if root is None:
                continue
            has_ime = _strip_ns(root.tag) in ("ime", "imes") or any(
                isinstance(ch.tag, str) and _strip_ns(ch.tag) in ("ime", "imes") for ch in root
            )
            if has_ime:
                ime_root_targets.append(tgt)

        def collect_kb_defs_under_group(
            kbg_elem: ET.Element,
            kbg_params: Dict[str, str],
            inc_stack: Tuple[str, ...],
        ) -> Dict[str, Dict[str, Any]]:
            kb_defs: Dict[str, Dict[str, Any]] = {}
            for ch, ch_p, ch_st in self.resolver.iter_resolved_children(kbg_elem, kbg_params, inc_stack):
                if _strip_ns(ch.tag) != "keyboard":
                    continue
                ktype = self.resolver.expand_params(ch.get("type", "prime"), ch_p)
                kdef = self.resolver.expand_params(ch.get("def", ""), ch_p)
                merges: List[str] = []
                for m_ch, m_p, _ in self.resolver.iter_resolved_children(ch, ch_p, ch_st):
                    if _strip_ns(m_ch.tag) == "merge":
                        mdef = self.resolver.expand_params(_get_elem_attr(m_ch, "def"), m_p)
                        if mdef:
                            merges.append(mdef)
                if ktype not in kb_defs:
                    kb_defs[ktype] = {"def": kdef, "merges": merges}
                else:
                    if kdef and not kb_defs[ktype]["def"]:
                        kb_defs[ktype]["def"] = kdef
                    kb_defs[ktype]["merges"].extend(merges)
            return kb_defs

        def collect_groups_from_ime(
            node: ET.Element,
            params: Dict[str, str],
            inc_stack: Tuple[str, ...],
            ime_meta: Dict[str, Any],
        ) -> None:
            for ch, ch_p, ch_st in self.resolver.iter_resolved_children(node, params, inc_stack, ime_meta):
                tag = _strip_ns(ch.tag)
                if tag == "keyboard_group":
                    kbg_attrs: Dict[str, str] = {}
                    for k, v in ch.attrib.items():
                        kbg_attrs[k.split("}", 1)[-1]] = self.resolver.expand_params(v, ch_p)
                    # Process immediate <attrs> children for variant / variant_label
                    kb_defs = collect_kb_defs_under_group(ch, ch_p, ch_st)
                    raw_variant = (kbg_attrs.get("variant") or ch_p.get("variant") or "").strip()
                    if not raw_variant:
                        continue
                    variant = raw_variant
                    lang = self.normalize_lang(ime_meta.get("language") or ch_p.get("language") or "en-US")
                    vlabel_raw = kbg_attrs.get("variant_label") or ch_p.get("variant_label") or ""
                    vlabel = (
                        (self.reader.resolve_string(vlabel_raw) if vlabel_raw else None)
                        or subtype_labels.get((lang.lower(), variant.lower()))
                        or subtype_labels.get(("", variant.lower()))
                        or variant.replace("_", " ").title()
                    )
                    if ch_st:
                        seen_kbg_targets.add(ch_st[-1])
                    dyn_id = (
                        kbg_attrs.get("dynamic_layout")
                        or ch_p.get("dynamic_layout")
                        or ime_meta.get("dynamic_layout")
                        or ""
                    ).strip()
                    key_interp = (
                        ime_meta.get("keyevent_interpreter")
                        or ch_p.get("keyevent_interpreter")
                        or ""
                    ).strip()
                    pk_lang = (
                        kbg_attrs.get("pk_language_tag")
                        or ch_p.get("pk_language_tag")
                        or ""
                    ).strip()
                    pk_ltype = (
                        kbg_attrs.get("pk_layout_type")
                        or ch_p.get("pk_layout_type")
                        or ""
                    ).strip()
                    records.append({
                        "language": lang,
                        "variant": variant,
                        "variant_label": vlabel,
                        "ime_string_id": ime_meta.get("string_id", ""),
                        "ime_class": self.resolver.expand_class_name(ime_meta.get("class", "")),
                        "ime_xml": ime_meta.get("ime_xml", ""),
                        "ime_index": ime_meta.get("ime_index", 0),
                        "dynamic_layout": dyn_id,
                        **({"keyevent_interpreter": key_interp} if key_interp else {}),
                        **({"pk_language_tag": pk_lang} if pk_lang else {}),
                        **({"pk_layout_type": pk_ltype} if pk_ltype else {}),
                        "keyboard_group_xml": self.reader.target_to_canonical_ref(ch_st[-1]) if ch_st else ime_meta.get("ime_xml", ""),
                        "params": dict(ch_p),
                        "keyboards": kb_defs,
                    })
                elif tag == "ime":
                    local_meta = dict(ime_meta)
                    local_params = dict(params)
                    for k, v in ch.attrib.items():
                        short = k.split("}", 1)[-1]
                        exp = self.resolver.expand_params(v, local_params)
                        local_meta[short] = exp
                        local_params[short] = exp
                    collect_groups_from_ime(ch, local_params, ch_st, local_meta)

        for tgt in sorted(ime_root_targets):
            root = self.reader.parse_xml(tgt)
            if root is None:
                continue
            can_ref = self.reader.target_to_canonical_ref(tgt)
            root_params = {k.split("}", 1)[-1]: v for k, v in root.attrib.items()}
            # Find all <ime> elements (inside <framework>/<imes> or directly <ime>)
            ime_nodes: List[ET.Element] = []
            for ch, ch_p, _ in self.resolver.iter_resolved_children(root, root_params, (tgt,)):
                ctag = _strip_ns(ch.tag)
                if ctag == "ime":
                    ime_nodes.append(ch)
                elif ctag == "imes":
                    for sub, _, _ in self.resolver.iter_resolved_children(ch, ch_p, (tgt,)):
                        if _strip_ns(sub.tag) == "ime":
                            ime_nodes.append(sub)
            for idx, ime_el in enumerate(ime_nodes):
                ime_params = dict(root_params)
                ime_meta = {"ime_xml": can_ref, "ime_index": idx}
                for k, v in ime_el.attrib.items():
                    short = k.split("}", 1)[-1]
                    exp = self.resolver.expand_params(v, ime_params)
                    ime_params[short] = exp
                    ime_meta[short] = exp
                collect_groups_from_ime(ime_el, ime_params, (tgt,), ime_meta)

        # Fallback: standalone <keyboard_group> files not referenced by any <ime>
        for tgt in sorted(candidate_targets):
            if tgt in seen_kbg_targets:
                continue
            root = self.reader.parse_xml(tgt)
            if root is None:
                continue
            for ch in root.iter():
                if isinstance(ch.tag, str) and _strip_ns(ch.tag) == "keyboard_group":
                    can_ref = self.reader.target_to_canonical_ref(tgt)
                    base_params = {k.split("}", 1)[-1]: v for k, v in root.attrib.items()}
                    base_params.update({k.split("}", 1)[-1]: v for k, v in ch.attrib.items()})
                    collect_groups_from_ime(
                        root, base_params, (tgt,),
                        {"ime_xml": can_ref, "ime_index": 0, "language": "en-US", "string_id": ch.get("variant", "")},
                    )
                    break

        return records

    def select_layouts(
        self,
        selectors: Optional[List[str]] = None,
        language: Optional[str] = None,
        variant: Optional[str] = None,
        all_matches: bool = False,
    ) -> List[Dict[str, Any]]:
        """Matches discovered APK layouts by selector ('en-US:qwerty', variant, string_id, or @xml/...)."""
        catalog = self.discover_layouts()
        norm_lang_filter = self.normalize_lang(language).lower() if language else None

        def match_entry(rec: Dict[str, Any], sel: Optional[str]) -> bool:
            if norm_lang_filter:
                rl = rec["language"].lower()
                if rl != norm_lang_filter and not rl.startswith(norm_lang_filter + "-"):
                    return False
            if variant and rec["variant"].lower() != variant.lower():
                return False
            if not sel:
                return True
            if ":" in sel and not sel.startswith("@"):
                parts = sel.split(":")
                s_lang = self.normalize_lang(parts[0]).lower()
                s_var = parts[1].lower() if len(parts) > 1 and parts[1] else None
                rl = rec["language"].lower()
                if rl != s_lang and not rl.startswith(s_lang + "-"):
                    return False
                if s_var and rec["variant"].lower() != s_var:
                    return False
                return True
            s_low = sel.lower()
            return (
                rec["variant"].lower() == s_low
                or rec["ime_string_id"].lower() == s_low
                or rec["ime_xml"].lower() == s_low
                or rec["keyboard_group_xml"].lower() == s_low
                or any(
                    (kb.get("def") or "").lower() in (s_low, f"@xml/{s_low}")
                    for kb in rec["keyboards"].values()
                )
            )

        selected: List[Dict[str, Any]] = []
        selectors_to_run = selectors if selectors else [None]
        for sel in selectors_to_run:
            matches = [r for r in catalog if match_entry(r, sel)]
            if not matches and sel:
                # Direct fallback: raw @xml/<keyboard_name> target
                tgt = self.reader.resolve_xml_ref_to_target(sel if sel.startswith("@") else f"@xml/{sel}", "xml")
                if not tgt:
                    tgt = self.reader.resolve_xml_ref_to_target(sel, "xml")
                if tgt:
                    can = self.reader.target_to_canonical_ref(tgt)
                    stem = Path(can.split("/", 1)[-1]).stem
                    var_guess = stem[len("keyboard_"):] if stem.startswith("keyboard_") else stem
                    selected.append({
                        "language": self.normalize_lang(language or "en-US"),
                        "variant": variant or var_guess,
                        "variant_label": var_guess.replace("_", " ").title(),
                        "ime_string_id": f"ime_{var_guess}",
                        "ime_class": "",
                        "ime_xml": "",
                        "ime_index": 0,
                        "keyboard_group_xml": "",
                        "params": {},
                        "keyboards": {"prime": {"def": can, "merges": []}},
                    })
                    continue
                raise ValueError(f"No keyboard layout matched selector '{sel}'. Use 'list-layouts' to inspect available layouts.")
            if len(matches) > 1 and not all_matches and sel is not None:
                target_lang_exact = None
                if ":" in sel and not sel.startswith("@") and sel.split(":")[0]:
                    target_lang_exact = self.normalize_lang(sel.split(":")[0]).lower()
                elif norm_lang_filter:
                    target_lang_exact = norm_lang_filter
                if target_lang_exact:
                    exact_lang_matches = [m for m in matches if m["language"].lower() == target_lang_exact]
                    if exact_lang_matches:
                        matches = exact_lang_matches
                # Deduplicate exact identical (language, variant, prime_def) first
                uniq: Dict[Tuple[str, str, str], Dict[str, Any]] = {}
                for m in matches:
                    pdef = (m["keyboards"].get("prime") or {}).get("def", "")
                    uniq.setdefault((m["language"].lower(), m["variant"].lower(), pdef), m)
                matches = list(uniq.values())
                if len(matches) > 1:
                    preview_opts = ", ".join(f"{m['language']}:{m['variant']}" for m in matches[:10])
                    more = f" (+{len(matches) - 10} more)" if len(matches) > 10 else ""
                    raise ValueError(
                        f"Selector '{sel}' is ambiguous and matched {len(matches)} layouts: {preview_opts}{more}. "
                        f"Specify '<lang>:<variant>' or pass --language / --all-matches."
                    )
            for m in matches:
                if sel and ":" in sel and len(sel.split(":")) >= 3:
                    ktype_filter = sel.split(":")[2].strip().lower()
                    if ktype_filter and ktype_filter != "all":
                        m = dict(m)
                        m["keyboards"] = {k: v for k, v in m["keyboards"].items() if k.lower() == ktype_filter}
                selected.append(m)

        return selected

    def _collect_transitive_deps(
        self,
        start_refs: List[Tuple[str, Dict[str, str]]],
        written_files: Dict[str, str],
        referenced_tokens: Set[str],
        wanted_types: Optional[Set[str]] = None,
    ) -> None:
        """
        Recursively collects XML/layout dependencies reachable from selected layouts,
        pruning unrelated language/variant/mode/device/simulator branches for fast self-contained extraction.
        """
        queue: List[Tuple[str, Dict[str, str]]] = list(start_refs)
        seen_targets: Set[str] = set()
        prune_cond_keys = {"language", "variant", "device", "device_size", "keyboard_mode", "enable_pk_simulator", "enable_pk_simulator_setting"}

        def branch_touches_static_filter(cond_node: ET.Element) -> bool:
            for k in cond_node.attrib:
                if k.split("}", 1)[-1] in prune_cond_keys:
                    return True
            for sub in cond_node:
                if isinstance(sub.tag, str) and _strip_ns(sub.tag) in COND_COMBINATOR_TAGS:
                    if branch_touches_static_filter(sub):
                        return True
            return False

        def scan_elem_for_refs(elem: ET.Element, params: Dict[str, str]) -> None:
            tag = _strip_ns(elem.tag)
            if tag == "keyboard" and wanted_types:
                kt = elem.get("type", "").lower()
                if kt and kt not in wanted_types:
                    return

            for _, v in elem.attrib.items():
                val = self.resolver.expand_params(v, params)
                for tok in re.findall(r"@[+A-Za-z0-9_./:-]+", val):
                    referenced_tokens.add(tok)
                    if tok.startswith(("@xml/", "@layout/")):
                        t_type = "layout" if tok.startswith("@layout/") else "xml"
                        t_path = self.reader.resolve_xml_ref_to_target(tok, t_type)
                        if t_path and t_path not in seen_targets:
                            queue.append((t_path, params))
                    elif tok.startswith("@0x"):
                        t_path = self.reader.resolve_xml_ref_to_target(tok)
                        if t_path:
                            ref_canon = self.reader.target_to_canonical_ref(t_path)
                            referenced_tokens.add(ref_canon)
                            if t_path not in seen_targets:
                                queue.append((t_path, params))

            env = {**params, **self.resolver.base_conditions}
            prev_matched: Optional[bool] = None
            for ch in elem:
                if not isinstance(ch.tag, str):
                    continue
                ctag = _strip_ns(ch.tag)
                if ctag in COND_COMBINATOR_TAGS:
                    continue
                if ctag in COND_BRANCH_TAGS:
                    touches_static = branch_touches_static_filter(ch)
                    if ctag == "if":
                        m = self.resolver._eval_combinator(ch, env)
                        prev_matched = m if touches_static else None
                        take = m if touches_static else True
                    elif ctag == "ifnot":
                        m = not self.resolver._eval_combinator(ch, env)
                        prev_matched = m if touches_static else None
                        take = m if touches_static else True
                    elif ctag == "else_if":
                        if prev_matched is True:
                            take = False
                        elif prev_matched is False or touches_static:
                            m = self.resolver._eval_combinator(ch, env)
                            prev_matched = m
                            take = m
                        else:
                            take = True
                    elif ctag == "else_ifnot":
                        if prev_matched is True:
                            take = False
                        elif prev_matched is False or touches_static:
                            m = not self.resolver._eval_combinator(ch, env)
                            prev_matched = m
                            take = m
                        else:
                            take = True
                    else:  # else
                        take = (prev_matched is not True)
                        if prev_matched is False:
                            prev_matched = True
                    if take:
                        scan_elem_for_refs(ch, params)
                    continue
                prev_matched = None
                sub_p = dict(params)
                for ak, av in ch.attrib.items():
                    short = ak.split("}", 1)[-1]
                    if short not in ("href", "def", "layout"):
                        sub_p[short] = self.resolver.expand_params(av, params)
                scan_elem_for_refs(ch, sub_p)

        while queue:
            ref_or_tgt, params = queue.pop(0)
            target = self.reader.resolve_xml_ref_to_target(ref_or_tgt) or ref_or_tgt
            if not target or target in seen_targets:
                continue
            seen_targets.add(target)
            xml_text = self.reader.serialize_xml(target)
            elem = self.reader.parse_xml(target)
            if xml_text is None or elem is None:
                continue
            rel_out = self.reader.canonical_relpath_for_target(target)
            written_files[rel_out] = xml_text

            merged_p = dict(params)
            for k, v in elem.attrib.items():
                short = k.split("}", 1)[-1]
                if short not in merged_p:
                    merged_p[short] = self.resolver.expand_params(v, merged_p)
            scan_elem_for_refs(elem, merged_p)

    def extract_to_dir(
        self,
        layouts: List[Dict[str, Any]],
        outdir: str,
        keyboard_types: Optional[List[str]] = None,
    ) -> Dict[str, Any]:
        """Extracts selected layouts + transitive resources + manifest into outdir."""
        os.makedirs(outdir, exist_ok=True)
        written_files: Dict[str, str] = {}
        referenced_tokens: Set[str] = set()
        manifest_layouts: List[Dict[str, Any]] = []
        matched_subtypes: List[ET.Element] = []

        # Collect matching method.xml subtypes if available
        method_tgt = self.reader.resolve_xml_ref_to_target("@xml/method", "xml")
        method_root = self.reader.parse_xml(method_tgt) if method_tgt else None
        selected_pairs = {(l["language"].lower(), l["variant"].lower()) for l in layouts}
        if method_root is not None:
            for sub in method_root.iter():
                if isinstance(sub.tag, str) and _strip_ns(sub.tag) == "subtype":
                    loc = _get_elem_attr(sub, "imeSubtypeLocale", ANDROID_NS) or ""
                    extra = _get_elem_attr(sub, "imeSubtypeExtraValue", ANDROID_NS) or ""
                    var = ""
                    for kv in extra.split(","):
                        if kv.startswith("KeyboardLayoutSet="):
                            var = kv.split("=", 1)[1].strip()
                    if (self.normalize_lang(loc).lower(), var.lower()) in selected_pairs:
                        matched_subtypes.append(sub)
                        lbl = _get_elem_attr(sub, "label", ANDROID_NS)
                        if lbl and lbl.startswith("@"):
                            referenced_tokens.add(lbl)

        for rec in layouts:
            # Filter keyboard types if requested
            kb_map = rec["keyboards"]
            if keyboard_types and "all" not in keyboard_types:
                want = {t.lower() for t in keyboard_types}
                kb_map = {k: v for k, v in kb_map.items() if k.lower() in want}
            if not kb_map:
                continue

            start_refs: List[Tuple[str, Dict[str, str]]] = []
            ime_rel = ""
            if rec.get("ime_xml"):
                ime_tgt = self.reader.resolve_xml_ref_to_target(rec["ime_xml"], "xml")
                if ime_tgt:
                    ime_root = self.reader.parse_xml(ime_tgt)
                    if ime_root is not None:
                        ime_rel = self.reader.canonical_relpath_for_target(ime_tgt)
                        # If shared <imes> container, write pruned <framework><imes><ime>...</ime></imes></framework>
                        all_imes = [e for e in ime_root.iter() if isinstance(e.tag, str) and _strip_ns(e.tag) == "ime"]
                        if len(all_imes) > 1 and rec["ime_index"] < len(all_imes):
                            pruned_root = ET.Element("framework")
                            pruned_imes = ET.SubElement(pruned_root, "imes")
                            pruned_imes.append(all_imes[rec["ime_index"]])
                            written_files[ime_rel] = _serialize_xml_tree(pruned_root)
                        elif ime_rel not in written_files:
                            written_files[ime_rel] = self.reader.serialize_xml(ime_tgt) or ""

            if rec.get("keyboard_group_xml") and rec["keyboard_group_xml"] != rec.get("ime_xml"):
                start_refs.append((rec["keyboard_group_xml"], rec.get("params", {})))

            manifest_kbs: Dict[str, Any] = {}
            rec_params = {"language": rec["language"], "variant": rec["variant"], **rec.get("params", {})}
            for ktype, kinfo in kb_map.items():
                kdef = kinfo.get("def") or ""
                merges = list(kinfo.get("merges") or [])
                if kdef:
                    start_refs.append((kdef, rec_params))
                for mref in merges:
                    start_refs.append((mref, rec_params))
                kdef_tgt = self.reader.resolve_xml_ref_to_target(kdef, "xml") if kdef else None
                manifest_kbs[ktype] = {
                    "def": kdef,
                    "def_file": self.reader.canonical_relpath_for_target(kdef_tgt) if kdef_tgt else "",
                    "merges": merges,
                }

            want_set = {k.lower() for k in kb_map.keys()}
            self._collect_transitive_deps(start_refs, written_files, referenced_tokens, wanted_types=want_set)
            dyn_id = (rec.get("dynamic_layout") or rec.get("params", {}).get("dynamic_layout") or "").strip()
            key_interp = (rec.get("keyevent_interpreter") or rec.get("params", {}).get("keyevent_interpreter") or "").strip()
            pk_lang = (rec.get("pk_language_tag") or rec.get("params", {}).get("pk_language_tag") or "").strip()
            pk_ltype = (rec.get("pk_layout_type") or rec.get("params", {}).get("pk_layout_type") or "").strip()
            manifest_layouts.append({
                "language": rec["language"],
                "variant": rec["variant"],
                "variant_label": rec["variant_label"],
                "ime_string_id": rec["ime_string_id"],
                "ime_class": rec["ime_class"],
                "ime_xml": rec["ime_xml"],
                "ime_file": ime_rel,
                **({"dynamic_layout": dyn_id} if dyn_id else {}),
                **({"keyevent_interpreter": key_interp} if key_interp else {}),
                **({"pk_language_tag": pk_lang} if pk_lang else {}),
                **({"pk_layout_type": pk_ltype} if pk_ltype else {}),
                "keyboard_group_xml": rec["keyboard_group_xml"],
                "params": rec.get("params", {}),
                "keyboards": manifest_kbs,
            })
            if dyn_id:
                dyn_data = self.reader.load_dynamic_layout_data(dyn_id)
                if dyn_data:
                    written_files[f"res/dynamic/{dyn_id}.json"] = json.dumps(dyn_data, indent=2, ensure_ascii=False) + "\n"
                reg_tgt, _ = self.reader.get_dynamic_layout_registry()
                if reg_tgt:
                    reg_rel = self.reader.canonical_relpath_for_target(reg_tgt)
                    if reg_rel not in written_files:
                        written_files[reg_rel] = self.reader.serialize_xml(reg_tgt) or ""

        if matched_subtypes:
            im_root = ET.Element("input-method", {f"{{{ANDROID_NS}}}settingsActivity": "com.google.android.apps.inputmethod.libs.preference.SettingsActivity"})
            for sub in matched_subtypes:
                im_root.append(sub)
            written_files["res/xml/method.xml"] = _serialize_xml_tree(im_root)

        for rel_path, content in written_files.items():
            full_path = os.path.join(outdir, rel_path)
            os.makedirs(os.path.dirname(full_path), exist_ok=True)
            with open(full_path, "w", encoding="utf-8") as f:
                f.write(content)

        self.reader.export_referenced_values_xmls(referenced_tokens, os.path.join(outdir, "res", "values"))

        manifest = {
            "extractor": "glt",
            "source": self.reader.source_path,
            "conditions": self.resolver.base_conditions,
            "file_count": len(written_files),
            "layouts": manifest_layouts,
        }
        manifest_path = os.path.join(outdir, "extract_manifest.json")
        with open(manifest_path, "w", encoding="utf-8") as f:
            json.dump(manifest, f, indent=2, ensure_ascii=False)
        return manifest


class GboardLayoutDecompiler:
    """
    Decompiles Gboard XML, extracted APK layouts, older row/key XMLs, or
    Gboard JSON exports (*_moshi.json) back into editable layout JSON files.
    """

    # Inverse mappings to match Gboard SPECIAL_KEY_CONFIGS
    _KEYCODE_TO_SPECIAL = {
        "DEL": "DELETE",
        "KEYCODE_DEL": "DELETE",
        "ENTER": "ENTER",
        "KEYCODE_ENTER": "ENTER",
        "SPACE": "SPACE",
        "KEYCODE_SPACE": "SPACE",
        "SHIFT_LEFT": "SHIFT",
        "KEYCODE_SHIFT_LEFT": "SHIFT",
        "SHIFT_RIGHT": "SHIFT",
        "SHIFT": "SHIFT",
        "TAB": "TAB",
        "KEYCODE_TAB": "TAB",
        "ESCAPE": "ESCAPE",
        "KEYCODE_ESCAPE": "ESCAPE",
        "DPAD_LEFT": "ARROW_LEFT",
        "DPAD_RIGHT": "ARROW_RIGHT",
        "DPAD_UP": "ARROW_UP",
        "DPAD_DOWN": "ARROW_DOWN",
        "LAUNCH_VOICE_IME": "VOICE",
        "KEYCODE_VOICE": "VOICE",
        "KEYCODE_EMOJI": "EMOJI",
        "EMOJI": "EMOJI",
        "KEYCODE_CLIPBOARD": "CLIPBOARD",
        "CLIPBOARD": "CLIPBOARD",
        "KEYCODE_SWITCH_TO_SYMBOL_VIEW": "SWITCH_SYMBOLS",
        "SWITCH_TO_NON_PRIME_KEYBOARD": "SWITCH_SYMBOLS",
        "SWITCH_TO_NEXT_LANGUAGE": "GLOBE_SWITCH",
        "SHOW_SYSTEM_IME_PICKER": "GLOBE_SWITCH",
        "LAUNCH_PREFERENCE_ACTIVITY": "SETTINGS",
        "SWITCH_TO_ONE_HANDED_MODE": "ONE_HANDED",
    }

    _REVERSE_GESTURES = {
        "CAPS_LOCK": "CAPS_LOCK",
        "LOCK_SHIFT": "LOCK_SHIFT",
        "UNLOCK_SHIFT": "UNLOCK_SHIFT",
        "DELETE_WORD": "DELETE_WORD",
        "CLEAR_ALL": "CLEAR_ALL",
        "SHOW_SYSTEM_IME_PICKER": "SWITCH_INPUT_METHOD",
        "LAUNCH_VOICE_IME": "LAUNCH_VOICE_IME",
        "LAUNCH_PREFERENCE_ACTIVITY": "LAUNCH_PREFERENCE_ACTIVITY",
    }

    def __init__(
        self,
        conditions: Optional[Dict[str, str]] = None,
        bottom_switch: str = "auto",
        no_secondary_symbols: bool = False,
    ):
        self.conditions = dict(DEFAULT_EVAL_CONDITIONS)
        if conditions:
            self.conditions.update({k: str(v) for k, v in conditions.items()})
        if no_secondary_symbols:
            self.conditions["enable_secondary_symbols"] = "false"
            self.conditions["show_secondary_symbols"] = "false"
            self.conditions["show_secondary_digits"] = "false"
        self.bottom_switch = bottom_switch
        self.no_secondary_symbols = no_secondary_symbols

    @staticmethod
    def _reverse_state_bitmask(mask: int) -> str:
        if not mask:
            return "NONE"
        for name, val in STATE_BITMASKS.items():
            if val == mask and name not in ("NONE", "BASE", "SHIFTED"):
                return name
        return "CAPS_LOCK" if (mask & 0x40000000000) else "NONE"

    @classmethod
    def decompile_moshi_json(cls, moshi_data: Dict[str, Any], overrides: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
        """Rebuilds an editable layout JSON from a Gboard JSON export (*_moshi.json)."""
        ovr = overrides or {}
        src_res = ""
        if moshi_data.get("sources"):
            src_res = moshi_data["sources"][0].get("resourceName", "")
        stem = Path(src_res).stem if src_res else "custom_layout"
        variant = ovr.get("variant") or (stem[len("keyboard_"):] if stem.startswith("keyboard_") else stem)
        display_name = ovr.get("display_name") or variant.replace("_", " ").title()

        kv_defs = moshi_data.get("keyboardViewDefs") or []
        body_kv = next((kv for kv in kv_defs if kv.get("type") == "body"), kv_defs[0] if kv_defs else {})
        softkeys_by_id = {sk["id"]: sk for sk in body_kv.get("softKeys", []) if sk.get("id")}

        rows_map: Dict[int, List[Tuple[int, Dict[str, Any]]]] = {}
        for mp in body_kv.get("keyMappings", []):
            r = int(mp.get("row", 0))
            c = int(mp.get("col", 0))
            sk = softkeys_by_id.get(mp.get("keyId", ""), {})
            kc = sk.get("keycode", "")
            lbl = sk.get("label", "")
            popups = sk.get("popups", [])
            w = float(mp.get("weight", 1.0))

            special = cls._classify_special_keycode(kc, lbl, "", mp.get("keyId", ""))
            if special:
                kdict: Dict[str, Any] = {"special": special}
                def_w = SPECIAL_KEY_CONFIGS.get(special, {}).get("default_weight", 1.0)
                if abs(w - def_w) > 1e-3:
                    kdict["weight"] = round(w, 2)
            else:
                ch = lbl
                if not ch and kc.startswith("KEYCODE_") and len(kc) == 9:
                    ch = kc[-1].lower()
                kdict = {"char": ch}
                if ch.isalpha():
                    kdict["shift_char"] = ch.upper()
                if popups:
                    kdict["popup"] = list(popups)
                if abs(w - 1.0) > 1e-3:
                    kdict["weight"] = round(w, 2)
            rows_map.setdefault(r, []).append((c, kdict))

        rows = [[kd for _, kd in sorted(rows_map[r], key=lambda t: t[0])] for r in sorted(rows_map)]
        out: Dict[str, Any] = {
            "name": variant,
            "language": ovr.get("language") or "en",
            "variant": variant,
            "display_name": display_name,
            "initial_states": cls._reverse_state_bitmask(int(moshi_data.get("initialStates", 0))),
            "session_states": cls._reverse_state_bitmask(int(moshi_data.get("sessionStates", 0))),
            "candidate_text_size_ratio": float(moshi_data.get("candidateTextSizeRatio", 1.0)),
            "keyboard_class": moshi_data.get("className", "com.google.android.apps.inputmethod.latin.keyboard.LatinPrimeKeyboard"),
            "rows": rows,
        }
        return out

    @classmethod
    def _classify_special_keycode(
        cls,
        keycode: str,
        label: str = "",
        data: str = "",
        view_or_sk_id: str = "",
    ) -> Optional[str]:
        kc_u = (keycode or "").strip().upper()
        dt_l = _unescape_aapt_literal(data).strip().lower()
        lb_l = _unescape_aapt_literal(label).strip()
        vid_l = (view_or_sk_id or "").lower()

        if kc_u == "SWITCH_KEYBOARD":
            if dt_l == "prime":
                return "SWITCH_ALPHA"
            if dt_l == "digit":
                return "SWITCH_DIGITS"
            if dt_l == "clipboard":
                return "CLIPBOARD"
            if dt_l in ("smiley", "emoji"):
                return "EMOJI"
            if dt_l == "floating_keyboard":
                return "FLOAT_KEYBOARD"
            if dt_l == "symbol":
                if lb_l in ("=\\<", "~\\", "=\\") or "more_symbol" in vid_l:
                    return "SWITCH_MORE_SYMBOLS"
                return "SWITCH_SYMBOLS"
        if kc_u == "SWITCH_TO_NON_PRIME_KEYBOARD":
            return "SWITCH_DIGITS" if dt_l == "digit" else "SWITCH_SYMBOLS"
        if kc_u == "SWITCH_SUB_CATEGORY":
            return "SWITCH_SUB_CATEGORY"
        if kc_u == "OPEN_EXTENSION":
            if "emoji" in dt_l:
                return "EMOJI"
            if "clipboard" in dt_l:
                return "CLIPBOARD"
            if "voice" in dt_l:
                return "VOICE"
            return "EMOJI"
        if kc_u in cls._KEYCODE_TO_SPECIAL:
            return cls._KEYCODE_TO_SPECIAL[kc_u]
        if vid_l.endswith("0x7f0b0fce") or "key_pos_enter" in vid_l or "key_pos_action" in vid_l:
            return "ENTER"
        if "key_pos_del" in vid_l:
            return "DELETE"
        if "key_pos_space" in vid_l:
            return "SPACE"
        return None

    _ALT_PAGE_RE = re.compile(r"^(?:SUB_CATEGORY_\d+|PAGE_\d+)$")

    @staticmethod
    def _is_blank_display_text(val: Optional[str]) -> bool:
        return not val or val.strip() in ("", "\xa0", "\u200c", "\u200d")

    @classmethod
    def _resolve_dynamic_token(
        cls,
        raw_val: str,
        vis_label: str,
        dynamic_data: Optional[Dict[str, Any]],
    ) -> Tuple[str, Optional[str]]:
        """
        Resolves a raw action string (possibly containing PUA codepoints) to a visible display
        string using the explicit visible label (e.g. Cree) or dynamic_rules pua_defaults (e.g. Vai/Ge'ez/Basaa).
        Returns (resolved_display, pua_trigger_if_dynamic).
        """
        if not ApkResourceReader._has_pua(raw_val):
            return raw_val, None
        if not cls._is_blank_display_text(vis_label) and not ApkResourceReader._has_pua(vis_label):
            return vis_label, raw_val
        pua_defaults = (dynamic_data or {}).get("pua_defaults", {})
        if raw_val in pua_defaults:
            return pua_defaults[raw_val], raw_val
        # Replace individual PUA codepoints if embedded in multi-char string
        replaced = "".join(pua_defaults.get(ch, ch) for ch in raw_val)
        if not ApkResourceReader._has_pua(replaced):
            return replaced, raw_val
        return raw_val, raw_val

    def _extract_softkey_char_and_popups(
        self,
        sk: Dict[str, Any],
        reader: Optional[ApkResourceReader] = None,
        dynamic_data: Optional[Dict[str, Any]] = None,
    ) -> Tuple[str, str, str, List[str], Dict[str, str], Dict[str, Any]]:
        """Extracts (char_text, press_keycode, press_data, popups, extra_gestures, dyn_info) from a resolved SoftKey."""
        actions = sk.get("actions", [])
        press_act = next((a for a in actions if a.get("type", "").upper() == "PRESS"), None)
        if press_act is None:
            press_act = next((a for a in actions if a.get("type", "").upper() == "DOWN"), None)

        press_kc = (press_act or {}).get("keycode", sk.get("attrs", {}).get("keycode", ""))
        raw_press_data = _unescape_aapt_literal((press_act or {}).get("data", ""))
        if reader and raw_press_data.startswith("@string/"):
            raw_press_data = reader.resolve_string(raw_press_data) or raw_press_data

        # Primary label text
        lbl_text = ""
        sup_labels: List[str] = []
        for lbl in sk.get("labels", []):
            val = _unescape_aapt_literal(lbl.get("value", ""))
            if reader and val.startswith("@string/"):
                val = reader.resolve_string(val) or val
            loc = (lbl.get("location") or "").lower()
            if "sup" in loc or "hint" in loc or "sec" in loc or "0x7f0b05e9" in loc or "0x7f0b05ef" in loc:
                if val:
                    sup_labels.append(val)
            elif not lbl_text and val != "":
                lbl_text = val
        if not lbl_text and sk.get("attrs", {}).get("label") is not None:
            lbl_text = _unescape_aapt_literal(sk["attrs"]["label"])
        press_popup_lbl = _unescape_aapt_literal((press_act or {}).get("popup_label", ""))
        if reader and press_popup_lbl.startswith("@string/"):
            press_popup_lbl = reader.resolve_string(press_popup_lbl) or press_popup_lbl

        vis_hint = lbl_text if not self._is_blank_display_text(lbl_text) else press_popup_lbl
        dyn_info: Dict[str, Any] = {}
        press_data = raw_press_data
        raw_press_intent = _normalize_intention_token(_unescape_aapt_literal((press_act or {}).get("intention", "")))
        if raw_press_intent:
            dyn_info["press_intention"] = raw_press_intent
        if raw_press_data != "":
            resolved_ch, trig = self._resolve_dynamic_token(raw_press_data, vis_hint, dynamic_data)
            if trig:
                char_val = resolved_ch
                dyn_info["dynamic_trigger"] = trig
                pua_lbl = (dynamic_data or {}).get("pua_labels", {}).get(trig)
                if lbl_text != "" and lbl_text != char_val:
                    dyn_info["label"] = lbl_text
                elif pua_lbl and pua_lbl != char_val:
                    dyn_info["label"] = pua_lbl
                samples = (dynamic_data or {}).get("pua_samples", {}).get(trig)
                if samples:
                    dyn_info["dynamic_samples"] = samples
            else:
                char_val, vis_split_lbl = _split_diacritic_char_and_label(resolved_ch, lbl_text if lbl_text != "" else None)
                if lbl_text != "" and lbl_text != char_val:
                    dyn_info["label"] = lbl_text
                elif vis_split_lbl and vis_split_lbl != char_val and "\u25cc" in resolved_ch:
                    dyn_info["label"] = vis_split_lbl
        else:
            char_val = lbl_text

        if not char_val and press_kc.startswith("KEYCODE_") and len(press_kc) == 9:
            c = press_kc[-1]
            char_val = c.lower() if c.isalpha() else c

        # Popups & extra gestures
        popups: List[str] = []
        popup_labels: List[str] = []
        gestures: Dict[str, str] = {}
        splitter = sk.get("splitter") or ""

        def resolve_item_str(val: Any) -> str:
            res = _unescape_aapt_literal(str(val) if val is not None else "")
            if reader and res.startswith("@"):
                r_str = reader.resolve_string(res)
                if r_str is not None and r_str != res:
                    res = r_str
            return res

        def split_tokens(val: str, act_spl: str) -> List[str]:
            if not val:
                return []
            if act_spl and val != act_spl and act_spl in val:
                return [x for x in val.split(act_spl) if x != ""]
            if val.startswith(" ") and " " in val.strip():
                return val.split()
            return [val]

        def append_popup_tokens(raw_item: Any, raw_lbl_item: Any, act_spl: str) -> None:
            if isinstance(raw_item, list):
                d_items = [resolve_item_str(x) for x in raw_item]
            else:
                d_items = split_tokens(resolve_item_str(raw_item), act_spl)
            if isinstance(raw_lbl_item, list):
                l_items = [resolve_item_str(x) for x in raw_lbl_item]
            else:
                l_items = split_tokens(resolve_item_str(raw_lbl_item), act_spl)
            for idx, d_tok in enumerate(d_items):
                if not d_tok:
                    continue
                l_tok = l_items[idx] if idx < len(l_items) else ""
                disp_tok, pua_p_trig = self._resolve_dynamic_token(d_tok, l_tok, dynamic_data)
                if pua_p_trig:
                    vis_tok = l_tok if not self._is_blank_display_text(l_tok) else disp_tok
                else:
                    disp_tok, auto_p_lbl = _split_diacritic_char_and_label(disp_tok, l_tok if l_tok != "" else None)
                    vis_tok = l_tok if l_tok else (auto_p_lbl if (auto_p_lbl and ("\u25cc" in d_tok or auto_p_lbl == l_tok)) else disp_tok)
                if disp_tok and disp_tok not in popups:
                    popups.append(disp_tok)
                    popup_labels.append(vis_tok or disp_tok)

        for act in actions:
            atype = act.get("type", "").upper()
            if atype in ("PRESS", "DOWN") and act is press_act:
                continue
            akc = (act.get("keycode") or "").upper()
            raw_adata = act.get("data")
            raw_albl = act.get("popup_label")
            act_spl = act.get("_splitter") or splitter
            if atype == "LONG_PRESS":
                if act.get("_is_list") or akc in ("PLAIN_TEXT", "ALPHABET", "") or act.get("intention", "").upper() in ("COMMIT", "DECODE"):
                    lp_before = len(popups)
                    append_popup_tokens(raw_adata or "", raw_albl or "", act_spl)
                    lp_added = len(popups) - lp_before
                    if akc:
                        dyn_info["popup_keycode"] = akc
                    raw_lp_str = _unescape_aapt_literal(act.get("intention", ""))
                    lp_norm_tokens = _normalize_intention_list(raw_lp_str, splitter=act_spl, popup_count=lp_added or None)
                    if len(lp_norm_tokens) == 1:
                        dyn_info["popup_intention"] = lp_norm_tokens[0]
                    elif len(lp_norm_tokens) > 1:
                        dyn_info["popup_intention"] = lp_norm_tokens
                else:
                    gestures["long_press"] = self._REVERSE_GESTURES.get(akc, akc or _unescape_aapt_literal(raw_adata or ""))
            elif atype in ("SLIDE_UP", "SLIDE_DOWN", "SLIDE_LEFT", "SLIDE_RIGHT", "DOUBLE_TAP"):
                prop = atype.lower()
                if akc in self._REVERSE_GESTURES:
                    gestures[prop] = self._REVERSE_GESTURES[akc]
                elif akc in ("PLAIN_TEXT", "ALPHABET") and raw_adata is not None:
                    raw_g = resolve_item_str(raw_adata)
                    lbl_g = resolve_item_str(raw_albl)
                    gestures[prop], _ = self._resolve_dynamic_token(raw_g, lbl_g, dynamic_data)
                elif akc:
                    gestures[prop] = akc

        if popup_labels and any(pl != pd for pl, pd in zip(popup_labels, popups)):
            dyn_info["popup_labels"] = popup_labels

        if self.no_secondary_symbols and sup_labels and popups:
            pass

        return char_val, press_kc, press_data, popups, gestures, dyn_info

    def _build_softkey_key_dict(
        self,
        sk: Optional[Dict[str, Any]],
        sk_id: Optional[str],
        view_id: str,
        weight: float,
        weight_scale: float,
        view_state: Dict[str, Any],
        reader: Optional[ApkResourceReader],
        dynamic_data: Optional[Dict[str, Any]] = None,
        has_active_shift: bool = False,
        allow_layers: bool = True,
    ) -> Optional[Dict[str, Any]]:
        mappings = view_state["mappings"]
        softkeys = view_state["softkeys"]

        if not sk or self._is_empty_softkey(sk):
            return None

        char_val, press_kc, press_data, popups, gestures, dyn_info = self._extract_softkey_char_and_popups(
            sk, reader, dynamic_data
        )
        norm_w = round(weight / weight_scale, 2) if weight_scale > 0 else round(weight, 2)

        raw_lbl = ""
        for lbl in sk.get("labels") or []:
            loc = (lbl.get("location") or "").lower()
            if "sup" in loc or "hint" in loc or "sec" in loc or "0x7f0b05e9" in loc or "0x7f0b05ef" in loc:
                continue
            cand = _unescape_aapt_literal(lbl.get("value", ""))
            if reader and cand.startswith("@string/"):
                cand = reader.resolve_string(cand) or cand
            if cand != "":
                raw_lbl = cand
                break
        lbl_for_cls = char_val if press_data == "" else raw_lbl
        special = self._classify_special_keycode(press_kc, lbl_for_cls, press_data, view_id)

        if special:
            kdict: Dict[str, Any] = {"special": special}
            cfg = SPECIAL_KEY_CONFIGS.get(special, {})
            if abs(norm_w - float(cfg.get("default_weight", 1.0))) > 0.02:
                kdict["weight"] = norm_w
            eff_lbl = lbl_for_cls
            if special == "SWITCH_SUB_CATEGORY" and not eff_lbl:
                pd_u = press_data.strip().upper()
                eff_lbl = "=\\<" if pd_u == "SUB_CATEGORY_1" else ("?123" if pd_u == "NORMAL" else press_data)
            if (cfg.get("icon") is None or special == "SWITCH_SUB_CATEGORY") and eff_lbl and (
                special == "SWITCH_SUB_CATEGORY" or eff_lbl != cfg.get("label")
            ):
                kdict["label"] = eff_lbl
            if press_data and (special == "SWITCH_SUB_CATEGORY" or (cfg.get("data") is not None and press_data != cfg.get("data"))):
                kdict["data"] = press_data
            for gprop, gval in gestures.items():
                if cfg.get(gprop) != gval:
                    kdict[gprop] = gval
            return kdict

        kdict = {"char": char_val}
        if abs(norm_w - 1.0) > 0.02:
            kdict["weight"] = norm_w
        if dyn_info.get("label") and dyn_info["label"] != char_val:
            kdict["label"] = dyn_info["label"]
        if dyn_info.get("dynamic_trigger"):
            kdict["dynamic_trigger"] = dyn_info["dynamic_trigger"]
            if dyn_info.get("dynamic_samples"):
                kdict["dynamic_samples"] = dyn_info["dynamic_samples"]
        if popups:
            kdict["popup"] = popups
            if dyn_info.get("popup_labels"):
                kdict["popup_labels"] = dyn_info["popup_labels"]
            lp_kc = (dyn_info.get("popup_keycode") or "").strip()
            if lp_kc and lp_kc.upper() != "PLAIN_TEXT":
                kdict["popup_keycode"] = lp_kc
            lp_intent = dyn_info.get("popup_intention")
            nat_lp_intent = "DECODE" if (lp_kc or "PLAIN_TEXT").upper() in ("ALPHABET", "DEAD_KEY", "ALPHABET_LONG_PRESS") else "COMMIT"
            if lp_intent and lp_intent != nat_lp_intent:
                kdict["popup_intention"] = lp_intent

        # Keep explicit keycode/intention only if not naturally generated by GboardLayoutCompiler._resolve_char_action
        is_alpha_like = bool(char_val) and (
            (all(c.isalpha() or unicodedata.category(c).startswith("M") for c in char_val) and any(c.isalpha() for c in char_val))
            or (len(char_val) == 1 and _is_standalone_diacritic_mark(char_val[0]))
        )
        default_kc = "ALPHABET" if is_alpha_like else "PLAIN_TEXT"
        if press_kc and press_kc not in (default_kc, f"KEYCODE_{char_val.upper()}", "KEYCODE_UNKNOWN"):
            kdict["keycode"] = press_kc
        eff_kc = (press_kc or default_kc).upper()
        nat_intent = "DECODE" if eff_kc in ("ALPHABET", "DEAD_KEY", "ALPHABET_LONG_PRESS") else "COMMIT"
        p_intent = dyn_info.get("press_intention")
        if p_intent and p_intent != nat_intent:
            kdict["intention"] = p_intent

        if allow_layers:
            shift_kid = mappings["SHIFT"].get(view_id) if has_active_shift else None
            if shift_kid and shift_kid != sk_id and shift_kid in softkeys:
                s_char, _, _, _, _, _ = self._extract_softkey_char_and_popups(softkeys[shift_kid], reader, dynamic_data)
                if s_char and s_char != char_val:
                    kdict["shift_char"] = s_char
            elif has_active_shift and len(char_val) == 1 and char_val.isalpha() and char_val.upper() != char_val:
                kdict["shift_char"] = char_val.upper()

            caps_kid = mappings["CAPS"].get(view_id) if has_active_shift else None
            if caps_kid and caps_kid not in (sk_id, shift_kid) and caps_kid in softkeys:
                c_char, _, _, _, _, _ = self._extract_softkey_char_and_popups(softkeys[caps_kid], reader, dynamic_data)
                if c_char and c_char != kdict.get("shift_char", char_val):
                    kdict["caps_char"] = c_char

            alt_kid = mappings["ALT"].get(view_id)
            if alt_kid and alt_kid != sk_id and alt_kid in softkeys:
                a_char, _, _, _, _, _ = self._extract_softkey_char_and_popups(softkeys[alt_kid], reader, dynamic_data)
                if a_char and a_char != char_val:
                    kdict["alt_char"] = a_char

        for gprop, gval in gestures.items():
            kdict[gprop] = gval

        return kdict

    def _build_key_dict(
        self,
        view_id: str,
        weight: float,
        weight_scale: float,
        view_state: Dict[str, Any],
        reader: Optional[ApkResourceReader],
        dynamic_data: Optional[Dict[str, Any]] = None,
        has_active_shift: bool = False,
    ) -> Optional[Dict[str, Any]]:
        mappings = view_state["mappings"]
        extra_mappings = view_state["extra_mappings"]
        softkeys = view_state["softkeys"]

        base_kid = mappings["BASE"].get(view_id)
        base_sk = softkeys.get(base_kid) if base_kid else None

        # Promote dynamic language/emoji switch slot on bottom row if BASE is empty
        if self._is_empty_softkey(base_sk) and ("switch_to_next_language" in view_id.lower() or "0x7f0b17f" in view_id.lower()):
            if self.bottom_switch == "none":
                return None
            promo_kid = None
            if self.bottom_switch == "globe":
                promo_kid = extra_mappings.get("SHOW_LANGUAGE_SWITCH_KEY", {}).get(view_id)
            elif self.bottom_switch == "emoji":
                promo_kid = extra_mappings.get("SHOW_EMOJI_SWITCH_KEY", {}).get(view_id)
            else:  # auto
                promo_kid = (
                    extra_mappings.get("SHOW_LANGUAGE_SWITCH_KEY", {}).get(view_id)
                    or extra_mappings.get("SHOW_EMOJI_SWITCH_KEY", {}).get(view_id)
                )
            if promo_kid and promo_kid in softkeys and not self._is_empty_softkey(softkeys[promo_kid]):
                base_kid = promo_kid
                base_sk = softkeys[promo_kid]

        if not base_sk or self._is_empty_softkey(base_sk):
            # Keep coordinate slot as spacer if populated in an alt page
            alt_used = any(
                not self._is_empty_softkey(softkeys.get(em_map.get(view_id, "")))
                for st, em_map in extra_mappings.items()
                if self._ALT_PAGE_RE.match(st)
            )
            if alt_used:
                norm_w = round(weight / weight_scale, 2) if weight_scale > 0 else round(weight, 2)
                sp: Dict[str, Any] = {"spacer": True}
                if abs(norm_w - 1.0) > 0.02:
                    sp["weight"] = norm_w
                return sp
            return None

        return self._build_softkey_key_dict(
            base_sk, base_kid, view_id, weight, weight_scale, view_state, reader,
            dynamic_data=dynamic_data, has_active_shift=has_active_shift, allow_layers=True,
        )

    @staticmethod
    def _is_empty_softkey(sk: Optional[Dict[str, Any]]) -> bool:
        if not sk:
            return True
        # Thematic enter slot placeholder or real key with actions/labels/icons is non-empty
        sk_id = (sk.get("id") or "").lower()
        if sk_id.endswith("0x7f0b0fce"):
            return False
        if sk_id.endswith("0x7f0b0fc9") and not sk.get("actions") and not sk.get("labels") and not sk.get("icons"):
            return True
        return not (sk.get("actions") or sk.get("labels") or sk.get("icons"))

    def _collect_layout_rows(
        self,
        layout_ref: Optional[str],
        view_state: Dict[str, Any],
        reader: Optional[ApkResourceReader],
    ) -> Tuple[List[List[Tuple[str, float]]], float]:
        """
        Extracts rows of (view_id, raw_weight) from Android SoftKeyboardView layout XML
        (with <include>, style visibility='gone', ExpandedChildLinearLayout adjustment),
        or falls back to legacy <row><key> / coordinate view_id reconstruction.
        """
        if view_state.get("legacy_rows"):
            raw_rows = []
            for r_idx, r_items in enumerate(view_state["legacy_rows"]):
                raw_rows.append([(f"@id/gl_key_{r_idx}_{c_idx}", w) for c_idx, (_, w) in enumerate(r_items)])
            return raw_rows, 1.0

        layout_root = reader.parse_xml(layout_ref) if (reader and layout_ref) else None
        if layout_root is None:
            # Reconstruct coordinates from @id/gl_key_<r>_<c>
            coord_rows: Dict[int, List[Tuple[int, str, float]]] = {}
            coord_re = re.compile(r"(?:gl_key|key_pos)_(\d+)_(\d+)$")
            for vid in view_state["mappings"]["BASE"]:
                m = coord_re.search(vid)
                if m:
                    r, c = int(m.group(1)), int(m.group(2))
                    coord_rows.setdefault(r, []).append((c, vid, 1.0))
            if not coord_rows:
                return [], 1.0
            return [[(v, w) for _, v, w in sorted(coord_rows[r], key=lambda x: x[0])] for r in sorted(coord_rows)], 1.0

        def get_vis(el: ET.Element) -> str:
            v = _get_elem_attr(el, "visibility", ANDROID_NS)
            if v is not None:
                return v.lower()
            sref = el.get("style")
            if sref and reader:
                st_vis = reader.resolve_style_attrs(sref).get("visibility")
                if st_vis:
                    return st_vis.lower()
            return "visible"

        def get_weight(el: ET.Element, default: float = 1.0) -> float:
            w_raw = _get_elem_attr(el, "layout_weight", ANDROID_NS)
            if w_raw is not None:
                try:
                    return float(w_raw)
                except ValueError:
                    pass
            sref = el.get("style")
            if sref and reader:
                w_st = reader.resolve_style_attrs(sref).get("layout_weight")
                if w_st:
                    try:
                        return float(w_st)
                    except ValueError:
                        pass
            return default

        def resolve_includes(node: ET.Element, stack: Tuple[str, ...] = ()) -> List[ET.Element]:
            tag = _strip_ns(node.tag)
            if tag == "include":
                lref = _get_elem_attr(node, "layout")
                if lref and reader:
                    tgt = reader.resolve_xml_ref_to_target(lref, "layout") or lref
                    if tgt not in stack:
                        sub = reader.parse_xml(tgt)
                        if sub is not None:
                            if _strip_ns(sub.tag) == "merge":
                                out: List[ET.Element] = []
                                for ch in sub:
                                    if isinstance(ch.tag, str):
                                        out.extend(resolve_includes(ch, stack + (tgt,)))
                                return out
                            # Carry id override if specified on <include>
                            inc_id = _get_elem_attr(node, "id", ANDROID_NS)
                            if inc_id and not _get_elem_attr(sub, "id", ANDROID_NS):
                                sub.set(f"{{{ANDROID_NS}}}id", inc_id)
                            return resolve_includes(sub, stack + (tgt,))
                return []
            return [node]

        extracted_rows: List[List[Tuple[str, float]]] = []

        def is_slot_promoted_or_mapped(vid: str) -> bool:
            base_kid = view_state["mappings"]["BASE"].get(vid)
            base_sk = view_state["softkeys"].get(base_kid) if base_kid else None
            if not self._is_empty_softkey(base_sk):
                return True
            if any(
                not self._is_empty_softkey(view_state["softkeys"].get(em_map.get(vid, "")))
                for st, em_map in view_state["extra_mappings"].items()
                if self._ALT_PAGE_RE.match(st)
            ):
                return True
            if self.bottom_switch != "none" and ("switch_to_next_language" in vid.lower() or "0x7f0b17f" in vid.lower()):
                em = view_state["extra_mappings"]
                has_promo = (
                    (self.bottom_switch in ("auto", "globe") and not self._is_empty_softkey(view_state["softkeys"].get(em.get("SHOW_LANGUAGE_SWITCH_KEY", {}).get(vid, ""))))
                    or (self.bottom_switch in ("auto", "emoji") and not self._is_empty_softkey(view_state["softkeys"].get(em.get("SHOW_EMOJI_SWITCH_KEY", {}).get(vid, ""))))
                )
                if has_promo:
                    return True
            return False

        def collect_horizontal_items(nodes: List[ET.Element], is_expanded_row: bool) -> Tuple[List[Tuple[str, float]], float]:
            kept_items: List[Tuple[str, float]] = []
            omitted_w = 0.0
            for ch in nodes:
                ctag = _strip_ns(ch.tag)
                vis = get_vis(ch)
                w = get_weight(ch, 1.0)
                if ctag == "Space":
                    if vis != "gone":
                        omitted_w += w
                    continue
                if ctag.endswith("SoftKeyView"):
                    raw_id = _get_elem_attr(ch, "id", ANDROID_NS)
                    vid = reader.normalize_id(raw_id) if reader else (raw_id or "")
                    if vid and is_slot_promoted_or_mapped(vid):
                        kept_items.append((vid, w))
                    else:
                        omitted_w += w
                    continue
                # Flatten inline non-SoftKeyView horizontal sub-containers (e.g., symbol bottom row inner LinearLayout)
                sub_orient = (_get_elem_attr(ch, "orientation", ANDROID_NS) or "").lower()
                if sub_orient == "vertical":
                    walk_containers(ch)
                else:
                    sub_children: List[ET.Element] = []
                    for sc in ch:
                        if isinstance(sc.tag, str):
                            sub_children.extend(resolve_includes(sc))
                    sub_kept, sub_omit = collect_horizontal_items(sub_children, is_expanded_row=False)
                    kept_items.extend(sub_kept)
                    omitted_w += sub_omit
            return kept_items, omitted_w

        def walk_containers(container: ET.Element) -> None:
            children: List[ET.Element] = []
            for ch in container:
                if isinstance(ch.tag, str):
                    children.extend(resolve_includes(ch))

            has_softkey_view = any(_strip_ns(c.tag).endswith("SoftKeyView") for c in children)
            orient = (_get_elem_attr(container, "orientation", ANDROID_NS) or "").lower()
            is_expanded_row = "ExpandedChild" in _strip_ns(container.tag)

            if has_softkey_view or orient == "horizontal" or is_expanded_row:
                exp_child_ref = _get_elem_attr(container, "expandedChild")
                exp_child_id = reader.normalize_id(exp_child_ref) if (reader and exp_child_ref) else ""
                kept, omitted_weight = collect_horizontal_items(children, is_expanded_row)

                if kept:
                    if is_expanded_row and exp_child_id and omitted_weight > 0:
                        kept = [
                            (vid, w + omitted_weight if vid == exp_child_id else w)
                            for vid, w in kept
                        ]
                    extracted_rows.append(kept)
                return

            for ch in children:
                walk_containers(ch)

        walk_containers(layout_root)

        # Compute clean weight normalization scale per row (handles mixed-scale layouts like digit numpads)
        normalized_rows: List[List[Tuple[str, float]]] = []
        for row in extracted_rows:
            pos_w = sorted(w for _, w in row if w > 0)
            row_scale = 100.0 if (pos_w and pos_w[len(pos_w) // 2] >= 20.0) else 1.0
            normalized_rows.append([(vid, round(w / row_scale, 2)) for vid, w in row])
        return normalized_rows, 1.0

    def decompile_resolved_keyboard(
        self,
        resolved_kb: Dict[str, Any],
        reader: Optional[ApkResourceReader],
        meta: Optional[Dict[str, Any]] = None,
    ) -> Dict[str, Any]:
        """Converts a resolved KeyboardDef dictionary into an editable layout JSON."""
        m = meta or {}
        attrs = resolved_kb.get("attrs", {})
        views = resolved_kb.get("views", {})
        body_view = views.get("body") or (next(iter(views.values())) if views else None)
        if not body_view:
            raise ValueError("Resolved keyboard XML contains no <view> body definition.")

        dyn_layout_id = (m.get("dynamic_layout") or "").strip()
        dynamic_data = reader.load_dynamic_layout_data(dyn_layout_id) if (reader and dyn_layout_id) else None

        raw_rows, weight_scale = self._collect_layout_rows(body_view.get("layout"), body_view, reader)
        mappings = body_view["mappings"]
        extra_mappings = body_view["extra_mappings"]
        softkeys = body_view["softkeys"]

        # Detect whether the active body layout actually has a SHIFT key or distinct SHIFT mappings
        has_active_shift = False
        for raw_row in raw_rows:
            for vid, _ in raw_row:
                b_kid = mappings["BASE"].get(vid)
                b_sk = softkeys.get(b_kid) if b_kid else None
                if not self._is_empty_softkey(b_sk):
                    _, kc, pdata, _, _, _ = self._extract_softkey_char_and_popups(b_sk, reader, dynamic_data)
                    if kc.upper() in ("SHIFT", "SHIFT_LEFT", "SHIFT_RIGHT", "KEYCODE_SHIFT_LEFT", "KEYCODE_SHIFT_RIGHT"):
                        has_active_shift = True
                        break
                s_kid = mappings["SHIFT"].get(vid)
                if s_kid and s_kid != b_kid and s_kid in softkeys and not self._is_empty_softkey(softkeys[s_kid]):
                    s_ch, _, _, _, _, _ = self._extract_softkey_char_and_popups(softkeys[s_kid], reader, dynamic_data)
                    b_ch = self._extract_softkey_char_and_popups(b_sk, reader, dynamic_data)[0] if not self._is_empty_softkey(b_sk) else ""
                    if s_ch and s_ch != b_ch:
                        has_active_shift = True
                        break
            if has_active_shift:
                break

        dyn_key_samples = (dynamic_data or {}).get("key_samples", {})

        def attach_regex_dynamic_info(kdict: Dict[str, Any]) -> bool:
            if kdict.get("special") or kdict.get("spacer"):
                return False
            if kdict.get("dynamic_trigger"):
                return True
            ch_val = kdict.get("char", "")
            if ch_val and ch_val in dyn_key_samples and not kdict.get("dynamic_samples"):
                kdict["dynamic_samples"] = dict(dyn_key_samples[ch_val])
                return True
            return False

        rows: List[List[Dict[str, Any]]] = []
        kept_raw_rows: List[List[Tuple[str, float]]] = []
        used_dynamic = False
        for raw_row in raw_rows:
            out_row: List[Dict[str, Any]] = []
            kept_row: List[Tuple[str, float]] = []
            for vid, w in raw_row:
                kdict = self._build_key_dict(
                    vid, w, weight_scale, body_view, reader,
                    dynamic_data=dynamic_data, has_active_shift=has_active_shift,
                )
                if kdict is not None:
                    if attach_regex_dynamic_info(kdict):
                        used_dynamic = True
                    out_row.append(kdict)
                    kept_row.append((vid, w))
            if out_row:
                rows.append(out_row)
                kept_raw_rows.append(kept_row)

        # Reconstruct secondary sub-category / page layers (e.g. IPA SUB_CATEGORY_2/3, Symbol SUB_CATEGORY_1)
        alt_page_states = [
            st for st in extra_mappings.keys()
            if self._ALT_PAGE_RE.match(st) and extra_mappings[st]
        ]
        alt_page_states.sort(key=lambda s: (int(s.rsplit("_", 1)[-1]) if s.rsplit("_", 1)[-1].isdigit() else 999, s))

        alt_pages: Dict[str, List[List[Dict[str, Any]]]] = {}
        for p_state in alt_page_states:
            p_map = extra_mappings[p_state]
            page_rows: List[List[Dict[str, Any]]] = []
            for r_idx, kept_row in enumerate(kept_raw_rows):
                prow: List[Dict[str, Any]] = []
                for c_idx, (vid, w) in enumerate(kept_row):
                    if vid in p_map:
                        pkid = p_map[vid]
                        psk = softkeys.get(pkid)
                        if self._is_empty_softkey(psk):
                            norm_w = round(w / weight_scale, 2) if weight_scale > 0 else round(w, 2)
                            sp: Dict[str, Any] = {"spacer": True}
                            if abs(norm_w - 1.0) > 0.02:
                                sp["weight"] = norm_w
                            prow.append(sp)
                        else:
                            pk = self._build_softkey_key_dict(
                                psk, pkid, vid, w, weight_scale, body_view, reader,
                                dynamic_data=dynamic_data, has_active_shift=False, allow_layers=False,
                            )
                            if pk is not None:
                                if attach_regex_dynamic_info(pk):
                                    used_dynamic = True
                                prow.append(pk)
                            else:
                                prow.append(dict(rows[r_idx][c_idx]))
                    else:
                        prow.append(dict(rows[r_idx][c_idx]))
                page_rows.append(prow)
            if page_rows != rows:
                alt_pages[p_state] = page_rows

        variant = m.get("variant") or "custom_layout"
        display_name = m.get("display_name") or m.get("variant_label") or variant.replace("_", " ").title()
        language = m.get("language") or "en"
        kb_class = GboardXmlResolver.expand_class_name(
            attrs.get("class") or "com.google.android.apps.inputmethod.latin.keyboard.LatinPrimeKeyboard"
        )
        initial_states = attrs.get("initial_states") or ("LOCK_KEYBOARD" if "PrimeKeyboard" in kb_class else "NONE")
        session_states = attrs.get("session_states") or ("CAPS_LOCK" if "PrimeKeyboard" in kb_class else "NONE")
        try:
            cand_ratio = float(attrs.get("candidate_text_size_ratio", "1.0"))
        except ValueError:
            cand_ratio = 1.0

        spec: Dict[str, Any] = {
            "name": m.get("name") or variant,
            "language": language,
            "variant": variant,
            "display_name": display_name,
            "initial_states": initial_states,
            "session_states": session_states,
            "candidate_text_size_ratio": cand_ratio,
            "keyboard_class": kb_class,
        }
        if dyn_layout_id and (used_dynamic or m.get("kb_type", "prime") == "prime"):
            spec["dynamic_layout"] = dyn_layout_id
        if m.get("kb_type", "prime") == "prime":
            if m.get("keyevent_interpreter"):
                spec["keyevent_interpreter"] = m["keyevent_interpreter"]
            if m.get("pk_language_tag"):
                spec["pk_language_tag"] = m["pk_language_tag"]
            if m.get("pk_layout_type"):
                spec["pk_layout_type"] = m["pk_layout_type"]
        if attrs.get("persistent_states"):
            spec["persistent_states"] = attrs["persistent_states"]
        if attrs.get("persistent_states_pref_key"):
            spec["persistent_states_pref_key"] = attrs["persistent_states_pref_key"]
        if attrs.get("recent_key_type"):
            spec["recent_key_type"] = attrs["recent_key_type"]
        if attrs.get("recent_key_layout"):
            spec["recent_key_layout"] = attrs["recent_key_layout"]
        spec["rows"] = rows
        if alt_pages:
            spec["alt_pages"] = alt_pages
        if resolved_kb.get("raw_conditions") and not m.get("from_apk"):
            spec["conditions"] = resolved_kb["raw_conditions"]
        return spec

    @staticmethod
    def _find_project_root_for_xml(xml_path: str) -> Optional[str]:
        p = Path(os.path.abspath(xml_path)).parent
        for cand in [p, p.parent, p.parent.parent]:
            if (cand / "res" / "layout").is_dir() or (cand / "res" / "values").is_dir():
                return str(cand)
        return str(p)

    @staticmethod
    def _read_dir_metadata(root_dir: str, keyboard_xml_path: Optional[str] = None) -> Dict[str, Any]:
        meta: Dict[str, Any] = {}
        # Infer variant from keyboard_<variant>.xml filename
        kb_stem = Path(keyboard_xml_path).stem if keyboard_xml_path else ""
        if kb_stem.startswith("keyboard_"):
            meta["variant"] = kb_stem[len("keyboard_"):]

        # Read ime_*.xml, keyboard_group_*.xml, method_subtype_snippet.xml if present
        search_dirs = [Path(root_dir), Path(root_dir) / "res" / "xml"]
        for sdir in search_dirs:
            if not sdir.is_dir():
                continue
            for p in sorted(sdir.glob("ime_*.xml")):
                try:
                    r = ET.parse(p).getroot()
                    ime_el = r if _strip_ns(r.tag) == "ime" else r.find(".//ime")
                    if ime_el is not None:
                        if ime_el.get("language"):
                            meta["language"] = ime_el.get("language")
                        if ime_el.get("keyevent_interpreter"):
                            meta["keyevent_interpreter"] = ime_el.get("keyevent_interpreter")
                        inc_el = ime_el.find(".//include")
                        inc_dyn = ime_el.get("dynamic_layout") or (inc_el is not None and inc_el.get("dynamic_layout"))
                        if inc_dyn:
                            meta["dynamic_layout"] = inc_dyn
                        if inc_el is not None:
                            if inc_el.get("pk_language_tag"):
                                meta["pk_language_tag"] = inc_el.get("pk_language_tag")
                            if inc_el.get("pk_layout_type"):
                                meta["pk_layout_type"] = inc_el.get("pk_layout_type")
                except ET.ParseError:
                    pass
            for p in sorted(sdir.glob("keyboard_group_*.xml")):
                try:
                    r = ET.parse(p).getroot()
                    kbg = r if _strip_ns(r.tag) == "keyboard_group" else r.find(".//keyboard_group")
                    if kbg is not None:
                        if kbg.get("variant"):
                            meta["variant"] = kbg.get("variant")
                        if kbg.get("variant_label"):
                            meta["display_name"] = _unescape_aapt_literal(kbg.get("variant_label"))
                        if kbg.get("dynamic_layout"):
                            meta["dynamic_layout"] = kbg.get("dynamic_layout")
                        if kbg.get("pk_language_tag"):
                            meta["pk_language_tag"] = kbg.get("pk_language_tag")
                        if kbg.get("pk_layout_type"):
                            meta["pk_layout_type"] = kbg.get("pk_layout_type")
                except ET.ParseError:
                    pass
            snippet = sdir / "method_subtype_snippet.xml"
            if snippet.is_file():
                try:
                    txt = snippet.read_text(encoding="utf-8", errors="ignore")
                    m_lbl = re.search(r'android:label="([^"]+)"', txt)
                    m_loc = re.search(r'android:imeSubtypeLocale="([^"]+)"', txt)
                    m_var = re.search(r'KeyboardLayoutSet=([A-Za-z0-9_.-]+)', txt)
                    if m_lbl and "display_name" not in meta:
                        meta["display_name"] = _unescape_aapt_literal(m_lbl.group(1))
                    if m_loc and "language" not in meta:
                        meta["language"] = m_loc.group(1).replace("_", "-")
                    if m_var and "variant" not in meta:
                        meta["variant"] = m_var.group(1)
                except OSError:
                    pass
        return meta

    def decompile(
        self,
        input_path: str,
        body_layout_override: Optional[str] = None,
        kb_type_filter: Optional[str] = None,
        variant_override: Optional[str] = None,
        language_override: Optional[str] = None,
        layout_selectors: Optional[List[str]] = None,
    ) -> List[Tuple[str, Dict[str, Any]]]:
        """
        Main decompile entry point. Accepts:
        - Gboard JSON file (*_moshi.json)
        - Extracted layout folder (with extract_manifest.json)
        - Compiled layout folder
        - Unpacked APK folder or standalone keyboard XML file
        - .apk / .apks archive (with optional --layout selector)
        Returns list of (suggested_stem, layout_json_dict).
        """
        ap = os.path.abspath(input_path)

        # 1. Single JSON file (Gboard KeyboardDef JSON)
        if os.path.isfile(ap) and ap.lower().endswith(".json"):
            with open(ap, "r", encoding="utf-8") as f:
                raw_json = json.load(f)
            if "keyboardViewDefs" in raw_json or "className" in raw_json:
                spec = self.decompile_moshi_json(raw_json, {
                    "variant": variant_override,
                    "language": language_override,
                })
                return [(spec["variant"], spec)]
            raise ValueError(f"JSON file '{input_path}' looks like a regular layout JSON already or has an unknown format.")

        # 2. Extracted directory with extract_manifest.json
        if os.path.isdir(ap) and os.path.isfile(os.path.join(ap, "extract_manifest.json")):
            with open(os.path.join(ap, "extract_manifest.json"), "r", encoding="utf-8") as f:
                manifest = json.load(f)
            with ApkResourceReader(ap) as reader:
                resolver = GboardXmlResolver(reader, self.conditions)
                results: List[Tuple[str, Dict[str, Any]]] = []
                want_type = (kb_type_filter or "prime").lower()
                for entry in manifest.get("layouts", []):
                    entry_var = entry.get("variant", "custom")
                    if variant_override and entry_var.lower() != variant_override.lower():
                        continue
                    kbs = entry.get("keyboards", {})
                    types_to_do = (
                        list(kbs.keys())
                        if want_type == "all"
                        else ([want_type] if want_type in kbs else ([next(iter(kbs))] if kbs else []))
                    )
                    entry_params = {"language": entry.get("language", "en-US"), "variant": entry_var, **entry.get("params", {})}
                    for ktype in types_to_do:
                        kinfo = kbs[ktype]
                        resolved = resolver.resolve_keyboard_def(
                            kinfo["def"],
                            merge_refs=kinfo.get("merges", []),
                            init_params=entry_params,
                        )
                        if body_layout_override:
                            resolved["views"].setdefault("body", {})["layout"] = body_layout_override
                        lang = language_override or entry.get("language", "en")
                        var = variant_override or entry_var
                        meta = {
                            "name": f"{var}_{ktype}" if ktype != "prime" else var,
                            "variant": f"{var}_{ktype}" if (len(types_to_do) > 1 or ktype != "prime") else var,
                            "display_name": (
                                f"{entry.get('variant_label', var)} ({ktype})"
                                if ktype != "prime"
                                else entry.get("variant_label", var)
                            ),
                            "language": lang,
                            "kb_type": ktype,
                            "dynamic_layout": entry.get("dynamic_layout") or (entry.get("params") or {}).get("dynamic_layout") or "",
                            "keyevent_interpreter": entry.get("keyevent_interpreter") or (entry.get("params") or {}).get("keyevent_interpreter") or "",
                            "pk_language_tag": entry.get("pk_language_tag") or (entry.get("params") or {}).get("pk_language_tag") or "",
                            "pk_layout_type": entry.get("pk_layout_type") or (entry.get("params") or {}).get("pk_layout_type") or "",
                            "from_apk": True,
                        }
                        spec = self.decompile_resolved_keyboard(resolved, reader, meta)
                        results.append((spec["variant"], spec))
                if not results:
                    raise ValueError(f"No matching layouts found inside extracted directory: {input_path}")
                return results

        # 3. Single XML file (compiled keyboard_*.xml or decompiled APK res/xml/*.xml)
        if os.path.isfile(ap) and ap.lower().endswith(".xml"):
            proj_root = self._find_project_root_for_xml(ap) or os.path.dirname(ap)
            meta = self._read_dir_metadata(proj_root, ap)
            if variant_override:
                meta["variant"] = variant_override
            if language_override:
                meta["language"] = language_override
            with ApkResourceReader(proj_root) as reader:
                resolver = GboardXmlResolver(reader, self.conditions)
                resolved = resolver.resolve_keyboard_def(ap)
                if body_layout_override:
                    if os.path.isfile(body_layout_override):
                        b_elem = ET.parse(body_layout_override).getroot()
                        reader._xml_cache[os.path.abspath(body_layout_override)] = (b_elem, set())
                        resolved["views"].setdefault("body", {})["layout"] = os.path.abspath(body_layout_override)
                    else:
                        resolved["views"].setdefault("body", {})["layout"] = body_layout_override
                spec = self.decompile_resolved_keyboard(resolved, reader, meta)
                return [(spec["variant"], spec)]

        # 4. Compiled layout directory (contains keyboard_*.xml at top level)
        if os.path.isdir(ap):
            top_kbs = sorted(Path(ap).glob("keyboard_*.xml"))
            top_kbs = [p for p in top_kbs if not p.name.startswith("keyboard_group_")]
            if top_kbs:
                kb_file = str(top_kbs[0])
                meta = self._read_dir_metadata(ap, kb_file)
                if variant_override:
                    meta["variant"] = variant_override
                if language_override:
                    meta["language"] = language_override
                with ApkResourceReader(ap) as reader:
                    resolver = GboardXmlResolver(reader, self.conditions)
                    resolved = resolver.resolve_keyboard_def(kb_file)
                    if body_layout_override:
                        resolved["views"].setdefault("body", {})["layout"] = body_layout_override
                    spec = self.decompile_resolved_keyboard(resolved, reader, meta)
                    return [(spec["variant"], spec)]

        # 5. Direct .apk / .apks or decompiled APK directory using selector discovery
        with ApkResourceReader(ap) as reader:
            extractor = GboardLayoutExtractor(reader, self.conditions)
            sels = layout_selectors or ([variant_override] if variant_override else None)
            entries = extractor.select_layouts(
                selectors=sels,
                language=language_override,
                variant=variant_override,
            )
            results = []
            want_type = (kb_type_filter or "prime").lower()
            for entry in entries:
                kbs = entry.get("keyboards", {})
                types_to_do = (
                    list(kbs.keys())
                    if want_type == "all"
                    else ([want_type] if want_type in kbs else ([next(iter(kbs))] if kbs else []))
                )
                entry_params = {"language": entry.get("language", "en-US"), "variant": entry.get("variant", ""), **entry.get("params", {})}
                for ktype in types_to_do:
                    kinfo = kbs[ktype]
                    resolved = extractor.resolver.resolve_keyboard_def(
                        kinfo["def"],
                        merge_refs=kinfo.get("merges", []),
                        init_params=entry_params,
                    )
                    if body_layout_override:
                        resolved["views"].setdefault("body", {})["layout"] = body_layout_override
                    var = variant_override or entry["variant"]
                    meta = {
                        "name": f"{var}_{ktype}" if ktype != "prime" else var,
                        "variant": f"{var}_{ktype}" if (len(types_to_do) > 1 or ktype != "prime") else var,
                        "display_name": (
                            f"{entry.get('variant_label', var)} ({ktype})"
                            if ktype != "prime"
                            else entry.get("variant_label", var)
                        ),
                        "language": language_override or entry.get("language", "en"),
                        "kb_type": ktype,
                        "dynamic_layout": entry.get("dynamic_layout") or (entry.get("params") or {}).get("dynamic_layout") or "",
                        "keyevent_interpreter": entry.get("keyevent_interpreter") or (entry.get("params") or {}).get("keyevent_interpreter") or "",
                        "pk_language_tag": entry.get("pk_language_tag") or (entry.get("params") or {}).get("pk_language_tag") or "",
                        "pk_layout_type": entry.get("pk_layout_type") or (entry.get("params") or {}).get("pk_layout_type") or "",
                        "from_apk": True,
                    }
                    spec = self.decompile_resolved_keyboard(resolved, reader, meta)
                    results.append((spec["variant"], spec))
            return results



# ==============================================================================
# Gboard APK Patcher (Apktool)
# ==============================================================================


class GboardPatcher:
    def __init__(self, apk_input: str, output_apk: str, work_dir: str = "./patcher_workspace"):
        self.apk_input = Path(apk_input).resolve()
        self.output_apk = Path(output_apk).resolve()
        self.work_dir = Path(work_dir).resolve()
        self.decompiled_dir = self.work_dir / "decompiled"
        self.keystore_path = self.work_dir / "gboard_patch.keystore"
        self.resource_index: Dict[str, Dict[str, str]] = {}  # type -> {name: id}

    def _run_cmd(self, cmd: list, desc: str):
        print(f"[*] {desc}...")
        res = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
        if res.returncode != 0:
            print(f"[!] ERROR in {desc} (Exit code {res.returncode}):")
            print(res.stderr or res.stdout)
            sys.exit(res.returncode)
        return res.stdout

    @staticmethod
    def _decode_strpool_strings(buf: bytes, off: int) -> Tuple[int, int, int, int, int, int, List[str]]:
        """Decodes an Android ResStringPool chunk into header fields and decoded strings."""
        return _decode_strpool_chunk(buf, off)

    @staticmethod
    def _encode_strpool_len(n: int, utf8: bool) -> bytes:
        """Encodes a ResStringPool string length prefix (UTF-8 or UTF-16)."""
        if utf8:
            if n < 0x80:
                return bytes([n])
            return bytes([0x80 | ((n >> 8) & 0x7F), n & 0xFF])
        if n < 0x8000:
            return struct.pack("<H", n)
        return struct.pack("<HH", 0x8000 | ((n >> 16) & 0x7FFF), n & 0xFFFF)

    @classmethod
    def _append_strings_to_pool(cls, pool_chunk: bytes, extra_strings: List[str], allow_dedup_from: Optional[int] = None) -> Tuple[bytes, Dict[str, int]]:
        """
        Appends unstyled strings to an existing ResStringPool chunk while preserving all
        existing string indices (0..scnt-1) and style spans verbatim.
        Returns (new_pool_chunk, str_to_index_map_for_extra_strings).
        """
        hsz, scnt, stcnt, flags, soff, st_off, strings = cls._decode_strpool_strings(pool_chunk, 0)
        dedup_start = allow_dedup_from if allow_dedup_from is not None else stcnt
        existing_map: Dict[str, int] = {}
        for i in range(dedup_start, len(strings)):
            existing_map.setdefault(strings[i], i)

        to_append: List[str] = []
        result_map: Dict[str, int] = {}
        next_idx = scnt
        for s in extra_strings:
            if s in existing_map:
                result_map[s] = existing_map[s]
            elif s in result_map:
                continue
            else:
                result_map[s] = next_idx
                existing_map[s] = next_idx
                to_append.append(s)
                next_idx += 1

        if not to_append:
            return pool_chunk, result_map

        utf8 = bool(flags & 0x0100)
        offs = list(struct.unpack_from(f"<{scnt}I", pool_chunk, hsz)) if scnt else []
        styles_index_bytes = pool_chunk[hsz + 4 * scnt : hsz + 4 * scnt + 4 * stcnt]
        old_data_end_limit = st_off if stcnt > 0 else len(pool_chunk)

        # Locate exact end of the final string entry before alignment padding
        if scnt > 0:
            last_rel = max(offs)
            p = soff + last_rel
            if utf8:
                p += 2 if (pool_chunk[p] & 0x80) else 1
                u8 = pool_chunk[p]
                if u8 & 0x80:
                    u8 = ((u8 & 0x7F) << 8) | pool_chunk[p + 1]
                    p += 2
                else:
                    p += 1
                data_end = p + u8 + 1
            else:
                c1 = struct.unpack_from("<H", pool_chunk, p)[0]
                if c1 & 0x8000:
                    c2 = struct.unpack_from("<H", pool_chunk, p + 2)[0]
                    u16 = ((c1 & 0x7FFF) << 16) | c2
                    p += 4
                else:
                    u16 = c1
                    p += 2
                data_end = p + (u16 + 1) * 2
            existing_str_data = bytearray(pool_chunk[soff:data_end])
        else:
            existing_str_data = bytearray()

        for s in to_append:
            offs.append(len(existing_str_data))
            u16_units = len(s.encode("utf-16-le")) // 2
            if utf8:
                raw = s.encode("utf-8")
                existing_str_data.extend(cls._encode_strpool_len(u16_units, True))
                existing_str_data.extend(cls._encode_strpool_len(len(raw), True))
                existing_str_data.extend(raw)
                existing_str_data.append(0)
            else:
                raw = s.encode("utf-16-le")
                existing_str_data.extend(cls._encode_strpool_len(u16_units, False))
                existing_str_data.extend(raw)
                existing_str_data.extend(b"\x00\x00")

        while len(existing_str_data) % 4 != 0:
            existing_str_data.append(0)

        new_scnt = scnt + len(to_append)
        new_soff = hsz + 4 * new_scnt + 4 * stcnt
        styles_data = pool_chunk[st_off:] if stcnt > 0 else b""
        new_st_off = (new_soff + len(existing_str_data)) if stcnt > 0 else 0
        total_body = len(existing_str_data) + len(styles_data)
        pad_tail = (4 - ((new_soff + total_body) % 4)) % 4
        new_csz = new_soff + total_body + pad_tail

        new_header = struct.pack(
            "<HHIIIIII",
            0x0001, hsz, new_csz, new_scnt, stcnt, flags, new_soff, new_st_off
        )
        if hsz > 28:
            new_header += pool_chunk[28:hsz]
        offs_bytes = struct.pack(f"<{new_scnt}I", *offs)
        return (
            new_header
            + offs_bytes
            + styles_index_bytes
            + bytes(existing_str_data)
            + styles_data
            + (b"\x00" * pad_tail),
            result_map,
        )

    @classmethod
    def _unpack_type_entries(cls, chunk: bytes) -> Tuple[int, int, int, bytes, Dict[int, bytes]]:
        """Unpacks a RES_TABLE_TYPE_TYPE (0x0201) chunk into (tid, ecnt, shsz, cfg_bytes, {idx: entry_bytes})."""
        ct, shsz, csz = struct.unpack_from("<HHI", chunk, 0)
        if ct != 0x0201:
            raise ValueError(f"Expected RES_TABLE_TYPE_TYPE (0x0201), got 0x{ct:04x}")
        tid, tflags, _ = struct.unpack_from("<BBH", chunk, 8)
        ecnt, estart = struct.unpack_from("<II", chunk, 12)
        cfg_bytes = chunk[20:shsz]
        entries: Dict[int, bytes] = {}
        sparse = bool(tflags & 0x01)
        off16 = bool(tflags & 0x02)

        if sparse:
            pairs = []
            for k in range(ecnt):
                idx, off_div4 = struct.unpack_from("<HH", chunk, shsz + k * 4)
                pairs.append((idx, off_div4 * 4))
        elif off16:
            offs_raw = struct.unpack_from(f"<{ecnt}H", chunk, shsz)
            pairs = [(i, o * 4) for i, o in enumerate(offs_raw) if o != 0xFFFF]
        else:
            offs_raw = struct.unpack_from(f"<{ecnt}i", chunk, shsz)
            pairs = [(i, o) for i, o in enumerate(offs_raw) if o != -1]

        for idx, rel in pairs:
            ep = estart + rel
            esz, eflags, _ = struct.unpack_from("<HHI", chunk, ep)
            if eflags & 0x0001:  # FLAG_COMPLEX
                mcnt = struct.unpack_from("<I", chunk, ep + 12)[0]
                end = ep + esz + mcnt * 12
            else:
                vsz = struct.unpack_from("<H", chunk, ep + esz)[0]
                end = ep + esz + vsz
            entries[idx] = chunk[ep:end]

        return tid, ecnt, shsz, cfg_bytes, entries

    @classmethod
    def _remap_entry_bytes(cls, entry: bytes, g_map: Dict[int, int], k_map: Dict[int, int]) -> bytes:
        """Remaps key index and any TYPE_STRING (0x03) global string indices inside an entry."""
        buf = bytearray(entry)
        esz, eflags, ekey = struct.unpack_from("<HHI", buf, 0)
        struct.pack_into("<I", buf, 4, k_map[ekey])
        if eflags & 0x0001:  # FLAG_COMPLEX
            mcnt = struct.unpack_from("<I", buf, 12)[0]
            mp = esz
            for k in range(mcnt):
                v_type = buf[mp + k * 12 + 7]
                if v_type == 0x03:
                    v_data = struct.unpack_from("<I", buf, mp + k * 12 + 8)[0]
                    struct.pack_into("<I", buf, mp + k * 12 + 8, g_map[v_data])
        else:
            v_type = buf[esz + 3]
            if v_type == 0x03:
                v_data = struct.unpack_from("<I", buf, esz + 4)[0]
                struct.pack_into("<I", buf, esz + 4, g_map[v_data])
        return bytes(buf)

    @classmethod
    def _pack_type_chunk(cls, tid: int, ecnt: int, shsz: int, cfg_bytes: bytes, entries: Dict[int, bytes]) -> bytes:
        """Packs entries into a standard non-sparse RES_TABLE_TYPE_TYPE (0x0201) chunk."""
        offs = [-1] * ecnt
        data = bytearray()
        for idx in sorted(entries):
            if idx >= ecnt:
                continue
            offs[idx] = len(data)
            data.extend(entries[idx])
            while len(data) % 4 != 0:
                data.append(0)
        estart = shsz + 4 * ecnt
        csz = estart + len(data)
        header = struct.pack("<HHIBBHII", 0x0201, shsz, csz, tid, 0, 0, ecnt, estart) + cfg_bytes
        if len(header) != shsz:
            raise ValueError(f"Header mismatch building TYPE chunk: {len(header)} != {shsz}")
        return header + struct.pack(f"<{ecnt}i", *offs) + bytes(data)

    @classmethod
    def _merge_resources_arsc(cls, base_arsc: bytes, split_arsc: bytes) -> bytes:
        """
        Merges split APK resource chunks (GlobalStringPool strings, Package keyStrings,
        and RES_TABLE_TYPE_TYPE entries/configs) directly into base resources.arsc.
        """
        _, _, _, base_pkg_cnt = struct.unpack_from("<HHII", base_arsc, 0)
        # Parse top-level chunks of base & split
        def _split_top(buf: bytes):
            pos = 12
            gpool = None
            pkgs: Dict[int, bytes] = {}
            others: List[bytes] = []
            while pos < len(buf):
                ct, _, csz = struct.unpack_from("<HHI", buf, pos)
                chunk = buf[pos : pos + csz]
                if ct == 0x0001 and gpool is None:
                    gpool = chunk
                elif ct == 0x0200:
                    pid = struct.unpack_from("<I", chunk, 8)[0]
                    pkgs[pid] = chunk
                else:
                    others.append(chunk)
                pos += csz
            return gpool, pkgs, others

        base_gpool, base_pkgs, base_others = _split_top(base_arsc)
        split_gpool, split_pkgs, _ = _split_top(split_arsc)
        if not base_gpool or not split_gpool:
            return base_arsc

        _, _, split_stcnt, _, _, _, split_gstrs = cls._decode_strpool_strings(split_gpool, 0)
        if split_stcnt > 0:
            # Skip styled pool appending if unexpected, map only unstyled suffix safely
            base_gpool, str_to_idx = cls._append_strings_to_pool(base_gpool, split_gstrs[split_stcnt:])
            g_map = {split_stcnt + i: str_to_idx[s] for i, s in enumerate(split_gstrs[split_stcnt:])}
        else:
            base_gpool, str_to_idx = cls._append_strings_to_pool(base_gpool, split_gstrs)
            g_map = {i: str_to_idx[s] for i, s in enumerate(split_gstrs)}

        for pid, split_pkg in split_pkgs.items():
            if pid not in base_pkgs:
                base_pkgs[pid] = split_pkg
                continue
            bpkg = base_pkgs[pid]
            p_hsz = struct.unpack_from("<H", bpkg, 2)[0]
            b_ts_off, b_last_pub_t, b_ks_off, b_last_pub_k, b_tid_off = struct.unpack_from("<IIIII", bpkg, 268)
            sp_ts_off, _, sp_ks_off, _, _ = struct.unpack_from("<IIIII", split_pkg, 268)

            b_tpool_sz = struct.unpack_from("<I", bpkg, b_ts_off + 4)[0]
            b_tpool = bpkg[b_ts_off : b_ts_off + b_tpool_sz]
            b_kpool_sz = struct.unpack_from("<I", bpkg, b_ks_off + 4)[0]
            b_kpool = bpkg[b_ks_off : b_ks_off + b_kpool_sz]

            _, _, _, _, _, _, split_kstrs = cls._decode_strpool_strings(split_pkg, sp_ks_off)
            new_b_kpool, key_to_idx = cls._append_strings_to_pool(b_kpool, split_kstrs, allow_dedup_from=0)
            k_map = {i: key_to_idx[s] for i, s in enumerate(split_kstrs)}

            # Parse existing subchunks of base package after string pools
            sub = b_ks_off + b_kpool_sz
            type_specs: Dict[int, bytearray] = {}
            type_chunks_by_tid: Dict[int, List[bytes]] = {}
            misc_pkg_chunks: List[bytes] = []
            while sub < len(bpkg):
                st, shsz, scsz = struct.unpack_from("<HHI", bpkg, sub)
                ch = bpkg[sub : sub + scsz]
                if st == 0x0202:
                    tid = ch[8]
                    type_specs[tid] = bytearray(ch)
                elif st == 0x0201:
                    tid = ch[8]
                    type_chunks_by_tid.setdefault(tid, []).append(ch)
                else:
                    misc_pkg_chunks.append(ch)
                sub += scsz

            # Parse split type chunks and merge into base
            sp_kpool_sz = struct.unpack_from("<I", split_pkg, sp_ks_off + 4)[0]
            ssub = sp_ks_off + sp_kpool_sz
            while ssub < len(split_pkg):
                st, shsz, scsz = struct.unpack_from("<HHI", split_pkg, ssub)
                sch = split_pkg[ssub : ssub + scsz]
                if st == 0x0201:
                    tid, secnt, sshsz, scfg, sentries = cls._unpack_type_entries(sch)
                    remapped_entries = {
                        idx: cls._remap_entry_bytes(eb, g_map, k_map)
                        for idx, eb in sentries.items()
                    }
                    # Ensure TYPE_SPEC exists and covers ecnt
                    if tid not in type_specs:
                        spec_hdr = struct.pack("<HHIBBHI", 0x0202, 16, 16 + 4 * secnt, tid, 0, 0, secnt)
                        type_specs[tid] = bytearray(spec_hdr + b"\x00" * (4 * secnt))
                    else:
                        spec_ecnt = struct.unpack_from("<I", type_specs[tid], 12)[0]
                        if secnt > spec_ecnt:
                            extra = secnt - spec_ecnt
                            type_specs[tid].extend(b"\x00" * (4 * extra))
                            struct.pack_into("<I", type_specs[tid], 4, len(type_specs[tid]))
                            struct.pack_into("<I", type_specs[tid], 12, secnt)

                    scfg_sz = struct.unpack_from("<I", scfg, 0)[0]
                    merged_into_existing = False
                    tid_list = type_chunks_by_tid.setdefault(tid, [])
                    for idx_c, bch in enumerate(tid_list):
                        _, becnt, bshsz, bcfg, bentries = cls._unpack_type_entries(bch)
                        bcfg_sz = struct.unpack_from("<I", bcfg, 0)[0]
                        if bcfg[:bcfg_sz] == scfg[:scfg_sz] and bshsz == sshsz:
                            for e_i, e_b in remapped_entries.items():
                                bentries.setdefault(e_i, e_b)
                            target_ecnt = max(becnt, secnt)
                            tid_list[idx_c] = cls._pack_type_chunk(tid, target_ecnt, bshsz, bcfg, bentries)
                            merged_into_existing = True
                            break

                    if not merged_into_existing:
                        spec_ecnt = struct.unpack_from("<I", type_specs[tid], 12)[0]
                        target_ecnt = max(spec_ecnt, secnt)
                        tid_list.append(cls._pack_type_chunk(tid, target_ecnt, sshsz, scfg, remapped_entries))
                ssub += scsz

            # Reassemble base package chunk cleanly
            body = bytearray()
            body.extend(bpkg[p_hsz:b_ts_off])
            new_ts_off = p_hsz + len(body)
            body.extend(b_tpool)
            new_ks_off = p_hsz + len(body)
            body.extend(new_b_kpool)

            all_tids = sorted(set(type_specs.keys()) | set(type_chunks_by_tid.keys()))
            for tid in all_tids:
                if tid in type_specs:
                    body.extend(type_specs[tid])
                for tchunk in type_chunks_by_tid.get(tid, []):
                    body.extend(tchunk)
            for mc in misc_pkg_chunks:
                body.extend(mc)

            pkg_hdr = bytearray(bpkg[:p_hsz])
            new_pkg_csz = p_hsz + len(body)
            struct.pack_into("<I", pkg_hdr, 4, new_pkg_csz)
            struct.pack_into("<IIIII", pkg_hdr, 268, new_ts_off, b_last_pub_t, new_ks_off, b_last_pub_k, b_tid_off)
            base_pkgs[pid] = bytes(pkg_hdr) + bytes(body)

        table_body = bytearray(base_gpool)
        for pid in sorted(base_pkgs):
            table_body.extend(base_pkgs[pid])
        for oc in base_others:
            table_body.extend(oc)
        total_sz = 12 + len(table_body)
        return struct.pack("<HHII", 0x0002, 12, total_sz, len(base_pkgs)) + bytes(table_body)

    def prepare_base_apk(self) -> Path:
        """
        Extracts base.apk and merges split assets (xhdpi, arm64, etc.) and resources.arsc
        entries from an .apks bundle into one standalone APK.
        """
        self.work_dir.mkdir(parents=True, exist_ok=True)
        merged_apk = self.work_dir / "merged_universal_base.apk"

        # Check if input is .apks bundle or a zip containing base.apk
        if self.apk_input.suffix == ".apks" or (not self.apk_input.name.endswith(".apk") and zipfile.is_zipfile(self.apk_input)):
            print(f"[*] Split bundle detected: {self.apk_input.name}")
            with zipfile.ZipFile(self.apk_input, "r") as bundle:
                if "base.apk" not in bundle.namelist():
                    raise FileNotFoundError("base.apk not found inside .apks bundle!")

                split_names = [n for n in bundle.namelist() if n.endswith(".apk") and n != "base.apk"]
                print("  -> Extracting base.apk as base universal container...")
                base_bytes = io.BytesIO(bundle.read("base.apk"))
                print(f"  -> Found {len(split_names)} split config APK(s) to merge: {', '.join(split_names)}")

                with zipfile.ZipFile(base_bytes, "r") as src_base:
                    merged_arsc = src_base.read("resources.arsc") if "resources.arsc" in src_base.namelist() else None
                    existing_names: Set[str] = set()
                    with zipfile.ZipFile(merged_apk, "w", compression=zipfile.ZIP_STORED) as dst_zip:
                        for item in src_base.infolist():
                            if item.filename == "resources.arsc":
                                continue
                            dst_zip.writestr(item.filename, src_base.read(item.filename))
                            existing_names.add(item.filename)

                        for split_name in split_names:
                            split_bytes = io.BytesIO(bundle.read(split_name))
                            with zipfile.ZipFile(split_bytes, "r") as split_zip:
                                merged_count = 0
                                if merged_arsc is not None and "resources.arsc" in split_zip.namelist():
                                    merged_arsc = self._merge_resources_arsc(merged_arsc, split_zip.read("resources.arsc"))
                                for item in split_zip.infolist():
                                    if item.filename.startswith(("res/", "lib/", "assets/")):
                                        if item.filename not in existing_names:
                                            dst_zip.writestr(item.filename, split_zip.read(item.filename))
                                            existing_names.add(item.filename)
                                            merged_count += 1
                                print(f"  ✓ Merged {merged_count} density/config assets + resource table entries from {split_name}")

                        if merged_arsc is not None:
                            dst_zip.writestr("resources.arsc", merged_arsc)

            return merged_apk

        return self.apk_input

    def decompile(self, base_apk: Path):
        """Decompiles resources and Smali bytecode with apktool."""
        if self.decompiled_dir.exists():
            shutil.rmtree(self.decompiled_dir)
        self._run_cmd(
            ["apktool", "d", "-f", str(base_apk), "-o", str(self.decompiled_dir)],
            "Decompiling APK with Apktool"
        )

    def patch_signature_verification(self):
        """
        Finds and bypasses GoogleSignatureVerifier methods without relying on hardcoded names.
        """
        print("[*] Scanning Smali for GoogleSignatureVerifier...")
        
        # Regex to match methods that verify package signatures:
        # Matches:
        # .method <flags> <name>(Landroid/content/pm/PackageInfo;Z)Z
        # .method <flags> <name>(Landroid/content/pm/PackageInfo;)Z
        # .method <flags> <name>(Ljava/lang/String;)Z
        # .method <flags> <name>(I)Z
        sig_method_pattern = re.compile(
            r"(\.method\s+[^\n(]+\((?:Landroid/content/pm/PackageInfo;Z|Landroid/content/pm/PackageInfo;|Ljava/lang/String;|I)\)Z[\s\S]*?\.end method)",
            re.MULTILINE
        )

        patched_classes = 0
        patched_methods = 0

        for smali_file in self.decompiled_dir.glob("smali*/**/*.smali"):
            try:
                content = smali_file.read_text(encoding="utf-8", errors="ignore")
            except Exception:
                continue

            if "GoogleSignatureVerifier" not in content:
                continue

            # Identify candidate signature-verification methods
            matches = list(sig_method_pattern.finditer(content))
            if not matches:
                continue

            new_content = content
            for match in matches:
                method_text = match.group(1)
                method_header = method_text.splitlines()[0]
                
                # Check if this method logs or references signature errors
                if ("package info is not set correctly" in content or
                    "Package has more than one signature" in content or
                    "Test-keys aren't accepted on this build" in content or
                    "signatures" in method_text or "Landroid/content/pm/PackageInfo;->signatures" in method_text or
                    "Landroid/content/pm/PackageInfo;Z" in method_header or
                    "Ljava/lang/String;" in method_header):

                    # Formulate bypass body returning true (1)
                    replacement = (
                        f"{method_header}\n"
                        "    .locals 1\n"
                        "    const/4 v0, 0x1\n"
                        "    return v0\n"
                        ".end method"
                    )
                    new_content = new_content.replace(method_text, replacement)
                    print(f"  ✓ Bypassed signature check: {smali_file.name} -> {method_header.strip()}")
                    patched_methods += 1

            if new_content != content:
                smali_file.write_text(new_content, encoding="utf-8")
                patched_classes += 1

        print(f"[*] Signature checks patched: {patched_methods} method(s) in {patched_classes} class(es).")

        # Also check Gboard's internal SignatureUtils, GoogleCertificates result, & startup cert checks
        print("[*] Checking Gboard SignatureUtils & certificate helpers...")
        sigutils_method_pattern = re.compile(
            r"(\.method\s+[^\n(]+\((?:Landroid/content/Context;Ljava/lang/String;|Landroid/content/Context;)\)Z[\s\S]*?\.end method)",
            re.MULTILINE
        )
        run_method_pattern = re.compile(
            r"(\.method\s+[^\n(]+run\(\)V[\s\S]*?\.end method)",
            re.MULTILINE
        )
        result_method_pattern = re.compile(
            r"(\.method\s+[^\n(]+\(Ljava/lang/String;\)(L[^;\s]+;)[\s\S]*?\.end method)",
            re.MULTILINE
        )
        internal_patched = 0

        for smali_file in self.decompiled_dir.glob("smali*/**/*.smali"):
            try:
                content = smali_file.read_text(encoding="utf-8", errors="ignore")
            except Exception:
                continue

            new_content = content
            if "GoogleSignatureVerifier" in new_content:
                for match in result_method_pattern.finditer(new_content):
                    method_text = match.group(1)
                    ret_type = match.group(2)
                    if "sget-object " in method_text and f"{ret_type}->a:{ret_type}" in method_text:
                        method_header = method_text.splitlines()[0]
                        replacement = (
                            f"{method_header}\n"
                            "    .locals 1\n"
                            f"    sget-object v0, {ret_type}->a:{ret_type}\n"
                            "    return-object v0\n"
                            ".end method"
                        )
                        new_content = new_content.replace(method_text, replacement)
                        print(f"  ✓ Bypassed cert result check: {smali_file.name} -> {method_header.strip()}")
                        internal_patched += 1

            if "com/google/android/libraries/inputmethod/utils/SignatureUtils" in new_content:
                for match in sigutils_method_pattern.finditer(new_content):
                    method_text = match.group(1)
                    method_header = method_text.splitlines()[0]
                    replacement = (
                        f"{method_header}\n"
                        "    .locals 1\n"
                        "    const/4 v0, 0x1\n"
                        "    return v0\n"
                        ".end method"
                    )
                    new_content = new_content.replace(method_text, replacement)
                    print(f"  ✓ Bypassed SignatureUtils check: {smali_file.name} -> {method_header.strip()}")
                    internal_patched += 1

            if "APK is signed by unrecognized certificates" in new_content:
                for match in run_method_pattern.finditer(new_content):
                    method_text = match.group(1)
                    method_header = method_text.splitlines()[0]
                    replacement = (
                        f"{method_header}\n"
                        "    .locals 0\n"
                        "    return-void\n"
                        ".end method"
                    )
                    new_content = new_content.replace(method_text, replacement)
                    print(f"  ✓ Bypassed startup cert check: {smali_file.name} -> {method_header.strip()}")
                    internal_patched += 1

            if new_content != content:
                smali_file.write_text(new_content, encoding="utf-8")

        print(f"[*] Internal cert checks patched: {internal_patched} method(s).")

    def patch_missing_splits(self):
        """Skips PlayCore MissingSplits check on startup."""
        print("[*] Checking Smali for PlayCore MissingSplits...")
        patched = 0
        for smali_file in self.decompiled_dir.glob("smali*/**/*.smali"):
            if "PlayCoreMissingSplitsActivity" in smali_file.name or "MissingSplits" in smali_file.name:
                try:
                    content = smali_file.read_text(encoding="utf-8", errors="ignore")
                except Exception:
                    continue

                pattern = r"(\.method\s+protected(?:\s+final)?\s+onCreate\(Landroid/os/Bundle;\)V[\s\S]*?\.end method)"
                if re.search(pattern, content):
                    replacement = (
                        ".method protected final onCreate(Landroid/os/Bundle;)V\n"
                        "    .registers 2\n"
                        "    invoke-virtual {p0}, Landroid/app/Activity;->finish()V\n"
                        "    return-void\n"
                        ".end method"
                    )
                    new_content = re.sub(pattern, replacement, content)
                    if new_content != content:
                        smali_file.write_text(new_content, encoding="utf-8")
                        print(f"  ✓ Skipped MissingSplits in {smali_file.name}")
                        patched += 1

        print(f"[*] MissingSplits patched: {patched}")

    def patch_manifest(self, rename_package: Optional[str] = None):
        """
        Cleans up manifest permissions, removes split-APK metadata so it runs standalone,
        and optionally updates package name and provider authorities.
        """
        print("[*] Updating AndroidManifest.xml...")
        manifest_path = self.decompiled_dir / "AndroidManifest.xml"
        content = manifest_path.read_text(encoding="utf-8")

        # 1. Sanitize knownSigner permissions
        content = re.sub(r'android:protectionLevel="knownSigner\|signature"', 'android:protectionLevel="normal"', content)
        content = re.sub(r'android:knownCerts="@[^"]*"', '', content)

        # 2. Strip split-APK requirements to enable standalone universal installation
        content = re.sub(r'\s*android:isSplitRequired="true"', '', content)
        content = re.sub(r'\s*android:requiredSplitTypes="[^"]*"', '', content)
        content = re.sub(r'\s*android:splitTypes="[^"]*"', '', content)
        content = re.sub(r'<meta-data[^>]*com\.android\.vending\.splits[^>]*/>', '', content)

        # 3. Package renaming if requested
        if rename_package:
            print(f"[*] Renaming package in manifest to: {rename_package}...")
            orig_pkg = "com.google.android.inputmethod.latin"
            content = content.replace(f'package="{orig_pkg}"', f'package="{rename_package}"')
            content = content.replace(f'android:authorities="{orig_pkg}', f'android:authorities="{rename_package}')
            content = content.replace(f'"{orig_pkg}.', f'"{rename_package}.')
            content = content.replace(f':{orig_pkg}"', f':{rename_package}"')
            content = content.replace(f'deeplink.{orig_pkg}', f'deeplink.{rename_package}')

            # Update Phenotype registration XML configuration-package entries if present
            res_xml_dir = self.decompiled_dir / "res" / "xml"
            if res_xml_dir.exists():
                target_tag = f"<configuration-package>{orig_pkg}</configuration-package>"
                repl_tag = f"<configuration-package>{rename_package}</configuration-package>"
                for xml_file in res_xml_dir.glob("*.xml"):
                    try:
                        xml_txt = xml_file.read_text(encoding="utf-8", errors="ignore")
                    except Exception:
                        continue
                    if target_tag in xml_txt:
                        xml_file.write_text(xml_txt.replace(target_tag, repl_tag), encoding="utf-8")

        manifest_path.write_text(content, encoding="utf-8")
        print("  ✓ Updated AndroidManifest.xml.")

    def patch_smali_authorities(self, new_package: str):
        """
        Updates hardcoded package names and provider authorities across Smali files
        when renaming the package.
        """
        print(f"[*] Replacing package strings in Smali ({new_package})...")
        orig_pkg = "com.google.android.inputmethod.latin"
        modified_files = 0
        total_replacements = 0

        # Pattern for string literals matching the original package name (including const-string/jumbo)
        pkg_pattern = re.compile(rf'(const-string(?:/jumbo)?\s+[vp]\d+,\s*)"{re.escape(orig_pkg)}([^"]*)"')
        flag_pattern = re.compile(rf'(\.field\s+.*STATICMENDELPACKAGENAME:Ljava/lang/String;\s*=\s*)"{re.escape(orig_pkg)}"')

        for smali_file in self.decompiled_dir.glob("smali*/**/*.smali"):
            try:
                content = smali_file.read_text(encoding="utf-8", errors="ignore")
            except Exception:
                continue

            if orig_pkg not in content:
                continue

            # Replace const-string literals
            new_content, count1 = pkg_pattern.subn(rf'\1"{new_package}\2"', content)
            # Replace static field initializers
            new_content, count2 = flag_pattern.subn(rf'\1"{new_package}"', new_content)

            total_count = count1 + count2
            if total_count > 0:
                smali_file.write_text(new_content, encoding="utf-8")
                modified_files += 1
                total_replacements += total_count

        print(f"  ✓ Deep Smali rewrite: {total_replacements} package/authority references updated in {modified_files} files.")

    def index_resources(self):
        """Parses res/values/public.xml into memory for dynamic reference resolution."""
        public_xml = self.decompiled_dir / "res" / "values" / "public.xml"
        if not public_xml.exists():
            return

        print("[*] Indexing res/values/public.xml...")
        tree = ET.parse(public_xml)
        root = tree.getroot()
        for item in root.findall("public"):
            res_type = item.get("type")
            res_name = item.get("name")
            res_id = item.get("id")
            if res_type and res_name and res_id:
                if res_type not in self.resource_index:
                    self.resource_index[res_type] = {}
                self.resource_index[res_type][res_name] = res_id
        print(f"  ✓ Indexed {sum(len(v) for v in self.resource_index.values())} resources across {len(self.resource_index)} types.")

    def sanitize_resources(self):
        """
        Removes newer Android SDK attributes unsupported by Apktool's bundled
        framework.
        """
        print("[*] Cleaning up unsupported framework attributes in resources...")
        unsupported_attrs = [
            "android:shiftDrawingOffsetForStartOverhang",
            "android:supportsConnectionlessStylusHandwriting",
        ]
        attr_pattern = re.compile(
            r'\s+(?:' + "|".join(re.escape(a) for a in unsupported_attrs) + r')="[^"]*"'
        )
        modified = 0
        for sub_dir in ["layout", "xml"]:
            res_sub = self.decompiled_dir / "res" / sub_dir
            if not res_sub.exists():
                continue
            for xml_file in res_sub.glob("*.xml"):
                try:
                    content = xml_file.read_text(encoding="utf-8", errors="ignore")
                except Exception:
                    continue
                if any(attr in content for attr in unsupported_attrs):
                    new_content = attr_pattern.sub("", content)
                    if new_content != content:
                        xml_file.write_text(new_content, encoding="utf-8")
                        modified += 1
        print(f"  ✓ Stripped unsupported framework attributes from {modified} resource file(s).")

        broken_bitmaps = []
        res_root = self.decompiled_dir / "res"
        if res_root.exists():
            for d_dir in res_root.glob("drawable*"):
                for xml_file in d_dir.glob("*.xml"):
                    try:
                        c = xml_file.read_text(encoding="utf-8", errors="ignore")
                    except Exception:
                        continue
                    if re.search(r"<(?:bitmap|nine-patch)\b[^>]*\bandroid:src=\"@null\"", c):
                        broken_bitmaps.append(xml_file.name)
        if broken_bitmaps:
            print(f"[!] WARNING: {len(broken_bitmaps)} drawable XML(s) still contain invalid src=\"@null\": {', '.join(broken_bitmaps[:10])}")

    def _sanitize_aapt_literals(self, xml_path: Path):
        """
        Escapes unescaped leading '@'/'?' literals in XML text attributes (data, popup_label, value)
        without touching genuine @id/@string/@drawable/... or ?attr/... resource references.
        """
        content = xml_path.read_text(encoding="utf-8")
        ref_prefix = re.compile(
            r'^(?:@(?:id|string|drawable|layout|xml|attr|dimen|color|style|integer|bool|array|raw|android:|null\b)'
            r'|\?(?:attr/|android:|APKTOOL_))'
        )

        def _repl(match: re.Match) -> str:
            prefix, val = match.group(1), match.group(2)
            if val.startswith(("@", "?")) and not ref_prefix.match(val):
                return f'{prefix}\\{val}"'
            return match.group(0)

        new_content = re.sub(r'(\b(?:data|popup_label|value|android:label)=")([^"]*)"', _repl, content)
        if new_content != content:
            xml_path.write_text(new_content, encoding="utf-8")

    def _register_missing_ids(self, xml_paths: List[Path]):
        """Registers any @id/<name> references missing from res/values/ids.xml."""
        ids_path = self.decompiled_dir / "res" / "values" / "ids.xml"
        if not ids_path.exists():
            return

        ids_content = ids_path.read_text(encoding="utf-8")
        existing_ids = {
            item.get("name")
            for item in ET.fromstring(ids_content).findall("item")
            if item.get("name")
        }

        referenced_ids: Set[str] = set()
        for xml_path in xml_paths:
            if xml_path.exists():
                txt = xml_path.read_text(encoding="utf-8", errors="ignore")
                referenced_ids.update(re.findall(r"@id/([A-Za-z0-9_.-]+)", txt))

        missing_ids = sorted(referenced_ids - existing_ids)
        if missing_ids:
            new_entries = "\n".join(f'    <item type="id" name="{name}" />' for name in missing_ids)
            ids_content = ids_content.replace("</resources>", f"{new_entries}\n</resources>")
            ids_path.write_text(ids_content, encoding="utf-8")
            print(f"  ✓ Registered {len(missing_ids)} custom @id entries in res/values/ids.xml")

    def _discover_gboard_slots(self) -> Dict[str, Any]:
        """
        Dynamically discovers Gboard's prime header/candidates base XML, QWERTY keyboard_group XML,
        non-prime (digit/symbol) include XML, English IME XMLs, and MaterialRectangularPopupView ref.
        """
        xml_dir = self.decompiled_dir / "res" / "xml"
        layout_dir = self.decompiled_dir / "res" / "layout"
        styles_xml = self.decompiled_dir / "res" / "values" / "styles.xml"

        base_prime_xml: Optional[Path] = None
        qwerty_group_xml: Optional[Path] = None
        non_prime_xml: Optional[Path] = None
        a11y_xml: Optional[Path] = None
        en_ime_xmls: List[Path] = []
        rect_popup_ref: Optional[str] = None

        for f in sorted(xml_dir.glob("*.xml")):
            try:
                txt = f.read_text(encoding="utf-8", errors="ignore")
            except Exception:
                continue

            if (not base_prime_xml
                    and "LatinPrimeKeyboard" in txt
                    and "LatinMotionEventHandler" in txt
                    and '<view type="body">' in txt
                    and 'type="header"' in txt):
                base_prime_xml = f

            if "<ime " in txt and 'string_id="ime_english_' in txt and "morse" not in txt:
                if 'string_id="ime_english_united_states"' in txt:
                    en_ime_xmls.insert(0, f)
                else:
                    en_ime_xmls.append(f)

        # Resolve the QWERTY keyboard_group XML actually included by English IMEs (e.g. ime_english_united_states)
        for ime_xml in en_ime_xmls:
            ime_txt = ime_xml.read_text(encoding="utf-8", errors="ignore")
            for inc_stem in re.findall(r'<include\s+href="@xml/([^"]+)"', ime_txt):
                cand = xml_dir / f"{inc_stem}.xml"
                if cand.exists():
                    cand_txt = cand.read_text(encoding="utf-8", errors="ignore")
                    if "<keyboard_group" in cand_txt and 'variant="qwerty"' in cand_txt and "<merge def=" in cand_txt:
                        qwerty_group_xml = cand
                        break
            if qwerty_group_xml:
                break

        if not qwerty_group_xml:
            for f in sorted(xml_dir.glob("*.xml")):
                try:
                    txt = f.read_text(encoding="utf-8", errors="ignore")
                except Exception:
                    continue
                if ("<keyboard_group" in txt
                        and 'variant="qwerty"' in txt
                        and '<keyboard def="{lang_def}" type="prime">' in txt
                        and "<merge def=" in txt):
                    qwerty_group_xml = f
                    break

        if qwerty_group_xml:
            q_txt = qwerty_group_xml.read_text(encoding="utf-8", errors="ignore")
            a11y_m = re.search(r'<include\s+href="@xml/([^"]+)"\s+support_a11y_keyboard="true"', q_txt)
            if a11y_m:
                cand = xml_dir / f"{a11y_m.group(1)}.xml"
                if cand.exists():
                    a11y_xml = cand
            inc_matches = re.findall(r'<include\s+href="@xml/([^"]+)"\s*/>', q_txt)
            for stem in reversed(inc_matches):
                cand = xml_dir / f"{stem}.xml"
                if cand.exists():
                    cand_txt = cand.read_text(encoding="utf-8", errors="ignore")
                    if 'type="symbol"' in cand_txt or 'type="digit"' in cand_txt:
                        non_prime_xml = cand
                        break

        # Discover multi-key long-press popup layout/attr (prefer balanced MaterialRectangularPopupView)
        if layout_dir.exists():
            rect_layouts = []
            for lf in sorted(layout_dir.glob("*.xml")):
                try:
                    ltxt = lf.read_text(encoding="utf-8", errors="ignore")
                except Exception:
                    continue
                if "MaterialRectangularPopupView" in ltxt:
                    if 'balanced_placement="true"' in ltxt and 'max_item_per_row="5"' in ltxt:
                        priority = 0
                    elif 'balanced_placement="true"' in ltxt:
                        priority = 1
                    else:
                        priority = 2
                    rect_layouts.append((priority, lf.stem))
            if rect_layouts:
                rect_layouts.sort()
                styles_txt = styles_xml.read_text(encoding="utf-8", errors="ignore") if styles_xml.exists() else ""
                for _, stem in rect_layouts:
                    m_attr = re.search(rf'<item name="([^"]+)">@layout/{re.escape(stem)}</item>', styles_txt)
                    if m_attr:
                        rect_popup_ref = f"@attr/{m_attr.group(1)}"
                        break
                if not rect_popup_ref:
                    rect_popup_ref = f"@layout/{rect_layouts[0][1]}"

        return {
            "base_prime_xml": base_prime_xml,
            "qwerty_group_xml": qwerty_group_xml,
            "non_prime_xml": non_prime_xml,
            "a11y_xml": a11y_xml,
            "en_ime_xmls": en_ime_xmls,
            "rect_popup_ref": rect_popup_ref,
        }

    def _inject_popup_layout_attr(self, xml_path: Path, popup_ref: Optional[str]):
        """Adds popup_layout to LONG_PRESS popup actions when omitted."""
        if not popup_ref or not xml_path.exists():
            return
        content = xml_path.read_text(encoding="utf-8")
        splitter_m = re.search(r'<softkey(?:_list|s)[^>]*splitter="([^"]+)"', content)
        splitter = splitter_m.group(1) if splitter_m else ","

        def _add_popup(match: re.Match) -> str:
            tag = match.group(0)
            if "popup_layout=" in tag or 'type="LONG_PRESS"' not in tag:
                return tag
            lbl_m = re.search(r'popup_label="([^"]*)"', tag)
            kc_m = re.search(r'keycode="([^"]*)"', tag)
            kc_val = (kc_m.group(1) if kc_m else "").upper()
            if lbl_m and lbl_m.group(1) != "" and (splitter in lbl_m.group(1) or kc_val == "ALPHABET"):
                return tag.replace('type="LONG_PRESS"', f'type="LONG_PRESS" popup_layout="{popup_ref}"')
            return tag

        new_content = re.sub(r'<action\b[^>]*/>', _add_popup, content)
        if new_content != content:
            xml_path.write_text(new_content, encoding="utf-8")

    def _build_keyboard_group_xml(self, variant: str, variant_label: Optional[str],
                                  base_prime_stem: str, custom_kb_stem: str,
                                  non_prime_stem: Optional[str], a11y_stem: Optional[str],
                                  dynamic_layout: Optional[str] = None,
                                  pk_language_tag: Optional[str] = None,
                                  pk_layout_type: Optional[str] = None) -> str:
        """Builds a valid Gboard <keyboard_group> block merging custom body onto base prime header/candidates."""
        label_attr = f' variant_label="{variant_label}"' if variant_label else ""
        dyn_attr = f' dynamic_layout="{dynamic_layout}"' if dynamic_layout else ""
        pk_lang_attr = f' pk_language_tag="{pk_language_tag}"' if pk_language_tag else ""
        pk_type_attr = f' pk_layout_type="{pk_layout_type}"' if pk_layout_type else ""
        lines = [f'    <keyboard_group supports_split_mode="false" variant="{variant}"{label_attr}{dyn_attr}{pk_lang_attr}{pk_type_attr}>']
        if a11y_stem:
            lines.append(f'        <include href="@xml/{a11y_stem}" support_a11y_keyboard="true" />')
        lines.append(f'        <keyboard def="@xml/{base_prime_stem}" type="prime">')
        lines.append(f'            <merge def="@xml/{custom_kb_stem}" />')
        lines.append('        </keyboard>')
        if non_prime_stem:
            lines.append(f'        <include href="@xml/{non_prime_stem}" />')
        lines.append('    </keyboard_group>')
        return "\n".join(lines)

    @staticmethod
    def _normalize_bcp47_tag(tag: str) -> str:
        """Normalizes locale tags (e.g. en-UK, en_UK_US -> en-GB) to BCP-47."""
        return _normalize_bcp47_tag(tag)

    @staticmethod
    def _detect_ime_metadata_attrs(layout_dir: Path) -> Dict[str, str]:
        """Reads dynamic_layout, keyevent_interpreter, pk_language_tag, pk_layout_type from compiled XMLs."""
        out: Dict[str, str] = {}
        for pat in ("ime_*.xml", "keyboard_group_*.xml"):
            for xml_p in sorted(layout_dir.glob(pat)):
                try:
                    txt = xml_p.read_text(encoding="utf-8", errors="ignore")
                    for attr in ("dynamic_layout", "keyevent_interpreter", "pk_language_tag", "pk_layout_type"):
                        if attr not in out:
                            m = re.search(rf'\b{attr}="([^"]+)"', txt)
                            if m and m.group(1).strip():
                                out[attr] = m.group(1).strip()
                except Exception:
                    pass
        return out

    @classmethod
    def _detect_dynamic_layout_attr(cls, layout_dir: Path) -> Optional[str]:
        """Reads any dynamic_layout attribute declared in compiled keyboard_group/ime XMLs."""
        return cls._detect_ime_metadata_attrs(layout_dir).get("dynamic_layout")

    @staticmethod
    def _apply_keyevent_interpreter_to_ime_xml(xml_txt: str, keyevent_interpreter: Optional[str]) -> str:
        if not keyevent_interpreter:
            return xml_txt
        def _upd(m: re.Match) -> str:
            tag = m.group(0)
            if 'keyevent_interpreter="' in tag:
                return re.sub(r'keyevent_interpreter="[^"]*"', f'keyevent_interpreter="{keyevent_interpreter}"', tag, count=1)
            return tag[:-1] + f' keyevent_interpreter="{keyevent_interpreter}">'
        return re.sub(r'<ime\b[^>]*>', _upd, xml_txt, count=1)

    def _register_string_resource(self, name: str, value: str) -> str:
        """Registers or updates a string resource in res/values/strings.xml and returns @string/<name>."""
        safe_name = re.sub(r"[^a-zA-Z0-9_]", "_", name).strip("_") or "gl_custom_label"
        if safe_name[0].isdigit():
            safe_name = f"gl_{safe_name}"

        strings_path = self.decompiled_dir / "res" / "values" / "strings.xml"
        if not strings_path.exists():
            strings_path.parent.mkdir(parents=True, exist_ok=True)
            strings_path.write_text('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n</resources>\n', encoding="utf-8")

        escaped = (
            value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace('"', '\\"')
            .replace("'", "\\'")
        )
        if escaped.startswith(("@", "?")):
            escaped = "\\" + escaped

        content = strings_path.read_text(encoding="utf-8", errors="ignore")
        entry = f'    <string name="{safe_name}">{escaped}</string>'
        pattern = re.compile(rf'[ \t]*<string name="{re.escape(safe_name)}">[\s\S]*?</string>')
        if pattern.search(content):
            content = pattern.sub(entry, content, count=1)
        elif "</resources>" in content:
            content = content.replace("</resources>", f"{entry}\n</resources>", 1)
        else:
            content = content.rstrip() + f"\n{entry}\n</resources>\n"
        strings_path.write_text(content, encoding="utf-8")
        return f"@string/{safe_name}"

    def _resolve_target_ime_xmls(self, layout_dir: Path, slots: Dict[str, Any]) -> List[Path]:
        """Finds all Gboard <ime> XML files matching the layout's configured language."""
        raw_lang = ""
        for ime_src in sorted(layout_dir.glob("ime_*.xml")):
            src_txt = ime_src.read_text(encoding="utf-8", errors="ignore")
            m = re.search(r'language="([^"]+)"', src_txt)
            if m:
                raw_lang = m.group(1)
                break
        if not raw_lang:
            snippet_path = layout_dir / "method_subtype_snippet.xml"
            if snippet_path.exists():
                m = re.search(r'android:imeSubtypeLocale="([^"]+)"', snippet_path.read_text(encoding="utf-8", errors="ignore"))
                if m:
                    raw_lang = m.group(1)

        norm_lang = self._normalize_bcp47_tag(raw_lang) if raw_lang else "en"
        base_lang = norm_lang.split("-")[0].lower()

        en_imes: List[Path] = list(slots.get("en_ime_xmls") or [])
        if base_lang == "en" or not raw_lang:
            return en_imes

        xml_dir = self.decompiled_dir / "res" / "xml"
        exact_matches: List[Path] = []
        base_matches: List[Path] = []
        for f in sorted(xml_dir.glob("*.xml")):
            try:
                txt = f.read_text(encoding="utf-8", errors="ignore")
            except Exception:
                continue
            if "<ime " not in txt or "morse" in txt or "clariti" in txt or 'string_id="ime_qwerty"' in txt:
                continue
            m = re.search(r'<ime\b[^>]*\blanguage="([^"]+)"', txt)
            if not m:
                continue
            ime_lang = m.group(1)
            if ime_lang.lower() == norm_lang.lower():
                exact_matches.append(f)
            elif ime_lang.lower() == base_lang or ime_lang.lower().startswith(f"{base_lang}-"):
                base_matches.append(f)

        targets = exact_matches + [p for p in base_matches if p not in exact_matches]
        return targets if targets else en_imes

    def inject_bundled_assets(self, layout_dir: Path) -> List[Path]:
        """Copies generated gl_* assets (layouts/drawables) into the APK."""
        installed: List[Path] = []
        for sub_dir in ["layout", "drawable"]:
            src_sub = layout_dir / "res" / sub_dir
            if src_sub.exists():
                dst_sub = self.decompiled_dir / "res" / sub_dir
                dst_sub.mkdir(parents=True, exist_ok=True)
                for f in sorted(src_sub.glob("*")):
                    dst_f = dst_sub / f.name
                    shutil.copyfile(f, dst_f)
                    installed.append(dst_f)
                    print(f"  ✓ Installed bundled asset: res/{sub_dir}/{f.name}")
        return installed

    def inject_layout_swap(self, custom_keyboard_xml: Path, layout_dir: Path):
        """
        Swaps English IMEs' primary QWERTY keyboard with custom_keyboard_xml while preserving
        Gboard's native header, floating_candidates, motion handlers, and symbol/digit keyboards.
        """
        print("[*] Finding Gboard base keyboard & English IME slots...")
        slots = self._discover_gboard_slots()
        base_prime_xml = slots["base_prime_xml"]
        qwerty_group_xml = slots["qwerty_group_xml"]
        non_prime_xml = slots["non_prime_xml"]
        a11y_xml = slots["a11y_xml"]
        en_ime_xmls = slots["en_ime_xmls"]
        rect_popup_ref = slots["rect_popup_ref"]

        if not base_prime_xml:
            raise FileNotFoundError("Could not locate base LatinPrimeKeyboard header/candidates XML!")

        res_xml_dir = self.decompiled_dir / "res" / "xml"
        dst_kb_xml = res_xml_dir / custom_keyboard_xml.name
        shutil.copyfile(custom_keyboard_xml, dst_kb_xml)
        self._inject_popup_layout_attr(dst_kb_xml, rect_popup_ref)
        self._sanitize_aapt_literals(dst_kb_xml)
        print(f"  ✓ Installed custom KeyboardDef XML: res/xml/{dst_kb_xml.name}")

        installed_assets = self.inject_bundled_assets(layout_dir)
        self._register_missing_ids([dst_kb_xml] + installed_assets)

        ime_meta = self._detect_ime_metadata_attrs(layout_dir)
        group_block = self._build_keyboard_group_xml(
            variant="qwerty",
            variant_label=None,
            base_prime_stem=base_prime_xml.stem,
            custom_kb_stem=dst_kb_xml.stem,
            non_prime_stem=non_prime_xml.stem if non_prime_xml else None,
            a11y_stem=a11y_xml.stem if a11y_xml else None,
            dynamic_layout=ime_meta.get("dynamic_layout"),
            pk_language_tag=ime_meta.get("pk_language_tag"),
            pk_layout_type=ime_meta.get("pk_layout_type"),
        )

        patched_imes = 0
        if qwerty_group_xml and en_ime_xmls:
            inc_pattern = re.compile(rf'[ \t]*<include\b[^>]*\bhref="@xml/{re.escape(qwerty_group_xml.stem)}"[^>]*/>\s*')
            for ime_xml in en_ime_xmls:
                txt = ime_xml.read_text(encoding="utf-8", errors="ignore")
                new_txt, count = inc_pattern.subn(group_block + "\n", txt, count=1)
                if count > 0:
                    new_txt = self._apply_keyevent_interpreter_to_ime_xml(new_txt, ime_meta.get("keyevent_interpreter"))
                    ime_xml.write_text(new_txt, encoding="utf-8")
                    patched_imes += 1
                    print(f"  ✓ Swapped primary QWERTY group in {ime_xml.name} -> {base_prime_xml.stem} + {dst_kb_xml.stem}")

        if patched_imes == 0 and qwerty_group_xml:
            q_txt = qwerty_group_xml.read_text(encoding="utf-8", errors="ignore")
            new_q = re.sub(
                r'<keyboard\s+def="[^"]*"\s+type="prime">[\s\S]*?</keyboard>',
                f'<keyboard def="@xml/{base_prime_xml.stem}" type="prime">\n            <merge def="@xml/{dst_kb_xml.stem}" />\n        </keyboard>',
                q_txt,
                count=1,
            )
            qwerty_group_xml.write_text(new_q, encoding="utf-8")
            print(f"  ✓ Swapped shared QWERTY template {qwerty_group_xml.name} -> {base_prime_xml.stem} + {dst_kb_xml.stem}")
        elif patched_imes == 0:
            shutil.copyfile(dst_kb_xml, base_prime_xml)
            print(f"  -> Fallback overwrite on {base_prime_xml.name}")

    def inject_layout_add(self, layout_dir: Path):
        """
        Adds the custom layout as a selectable variant across matching Gboard IME keyboard_groups
        (with a compiled @string variant_label resource) and appends its subtype entry to method.xml.
        """
        print(f"[*] Adding custom layout files from {layout_dir}...")
        slots = self._discover_gboard_slots()
        base_prime_xml = slots["base_prime_xml"]
        qwerty_group_xml = slots["qwerty_group_xml"]
        non_prime_xml = slots["non_prime_xml"]
        a11y_xml = slots["a11y_xml"]
        rect_popup_ref = slots["rect_popup_ref"]

        if not base_prime_xml:
            raise FileNotFoundError("Could not locate base LatinPrimeKeyboard header/candidates XML!")

        res_xml_dir = self.decompiled_dir / "res" / "xml"
        res_xml_dir.mkdir(parents=True, exist_ok=True)

        installed_xmls: List[Path] = []
        kb_xmls = [p for p in sorted(layout_dir.glob("keyboard_*.xml")) if not p.name.startswith("keyboard_group_")]
        for xml_file in kb_xmls:
            dst = res_xml_dir / xml_file.name
            shutil.copyfile(xml_file, dst)
            self._inject_popup_layout_attr(dst, rect_popup_ref)
            self._sanitize_aapt_literals(dst)
            installed_xmls.append(dst)
            print(f"  ✓ Installed {xml_file.name} to res/xml/")

        installed_assets = self.inject_bundled_assets(layout_dir)
        self._register_missing_ids(installed_xmls + installed_assets)

        variant = ""
        display_name = ""
        label_ref: Optional[str] = None
        target_ime_xmls = self._resolve_target_ime_xmls(layout_dir, slots)

        if installed_xmls and target_ime_xmls:
            kb_stem = installed_xmls[0].stem
            variant = kb_stem[len("keyboard_"):] if kb_stem.startswith("keyboard_") else kb_stem
            display_name = variant.replace("_", " ").title()

            snippet_path = layout_dir / "method_subtype_snippet.xml"
            if snippet_path.exists():
                lbl_m = re.search(r'android:label="([^"]+)"', snippet_path.read_text(encoding="utf-8", errors="ignore"))
                if lbl_m:
                    display_name = lbl_m.group(1).lstrip("\\")
            else:
                for kg_path in sorted(layout_dir.glob("keyboard_group_*.xml")):
                    kg_m = re.search(r'variant_label="([^"]+)"', kg_path.read_text(encoding="utf-8", errors="ignore"))
                    if kg_m:
                        display_name = kg_m.group(1).lstrip("\\")
                        break

            # KeyboardGroupDef$Builder requires variant_label to be an @string resource ID;
            # raw strings evaluate to 0 and fall back to uppercased variant IDs.
            label_ref = self._register_string_resource(f"gl_variant_{variant}", display_name)
            print(f"  ✓ Registered string resource {label_ref} = '{display_name}'")

            ime_meta = self._detect_ime_metadata_attrs(layout_dir)
            group_block = self._build_keyboard_group_xml(
                variant=variant,
                variant_label=label_ref,
                base_prime_stem=base_prime_xml.stem,
                custom_kb_stem=kb_stem,
                non_prime_stem=non_prime_xml.stem if non_prime_xml else None,
                a11y_stem=a11y_xml.stem if a11y_xml else None,
                dynamic_layout=ime_meta.get("dynamic_layout"),
                pk_language_tag=ime_meta.get("pk_language_tag"),
                pk_layout_type=ime_meta.get("pk_layout_type"),
            )

            qwerty_line_re = (
                re.compile(rf'([ \t]*<include\b[^>]*\bhref="@xml/{re.escape(qwerty_group_xml.stem)}"[^>]*/>[ \t]*\r?\n?)')
                if qwerty_group_xml else None
            )
            existing_inc_re = re.compile(rf'[ \t]*<include\b[^>]*\bvariant="{re.escape(variant)}"[^>]*/>\s*')
            existing_kbg_re = re.compile(rf'[ \t]*<keyboard_group\b[^>]*\bvariant="{re.escape(variant)}"[^>]*>[\s\S]*?</keyboard_group>\s*')
            registered_count = 0
            for ime_xml in target_ime_xmls:
                txt = ime_xml.read_text(encoding="utf-8", errors="ignore")
                if "</ime>" not in txt:
                    continue
                if existing_kbg_re.search(txt):
                    new_txt = existing_kbg_re.sub(group_block + "\n", txt, count=1)
                elif existing_inc_re.search(txt):
                    new_txt = existing_inc_re.sub(group_block + "\n", txt, count=1)
                elif qwerty_line_re and qwerty_line_re.search(txt):
                    # Place directly after the primary QWERTY card so it is visible immediately without scrolling past 5+ stock cards.
                    new_txt = qwerty_line_re.sub(lambda m: m.group(1).rstrip("\r\n") + "\n" + group_block + "\n", txt, count=1)
                elif "<extra_values>" in txt:
                    new_txt = txt.replace("<extra_values>", f"{group_block}\n        <extra_values>", 1)
                else:
                    new_txt = txt.replace("</ime>", f"{group_block}\n</ime>", 1)
                new_txt = self._apply_keyevent_interpreter_to_ime_xml(new_txt, ime_meta.get("keyevent_interpreter"))
                if new_txt != txt:
                    ime_xml.write_text(new_txt, encoding="utf-8")
                    registered_count += 1
                    print(f"  ✓ Registered variant '{variant}' in {ime_xml.name}")
            if registered_count == 0:
                print(f"  [!] Warning: variant '{variant}' was not registered into any <ime> XML")

        # Append subtype to method.xml (skip if KeyboardLayoutSet=<variant> already present)
        method_snippet_path = layout_dir / "method_subtype_snippet.xml"
        method_xml_path = res_xml_dir / "method.xml"
        if method_snippet_path.exists() and method_xml_path.exists():
            snippet = method_snippet_path.read_text(encoding="utf-8")
            if label_ref:
                snippet = re.sub(r'android:label="[^"]+"', f'android:label="{label_ref}"', snippet, count=1)
            loc_m = re.search(r'android:imeSubtypeLocale="([^"]+)"', snippet)
            if loc_m:
                norm_loc = self._normalize_bcp47_tag(loc_m.group(1))
                android_loc = "en_US" if norm_loc == "en" else norm_loc.replace("-", "_")
                snippet = re.sub(
                    r'android:imeSubtypeLocale="[^"]+"',
                    f'android:imeSubtypeLocale="{android_loc}"',
                    snippet,
                    count=1,
                )

            method_content = method_xml_path.read_text(encoding="utf-8")
            dedup_key = f"KeyboardLayoutSet={variant}" if variant else snippet.strip()
            if "</input-method>" in method_content and dedup_key not in method_content:
                method_content = method_content.replace("</input-method>", f"\n{snippet}\n</input-method>")
                method_xml_path.write_text(method_content, encoding="utf-8")
                print("  ✓ Appended new subtype to res/xml/method.xml")

    def _discover_native_theme_tokens(self) -> Dict[str, Any]:
        """
        Dynamically discovers native Gboard styles, inner softkey layouts, icon attributes,
        and action mappings from res/values/styles.xml, res/layout/*.xml, and res/xml/*.xml
        using semantic android:tag and softkey structure rather than hardcoded hex IDs.
        """
        res_dir = self.decompiled_dir / "res"
        styles_xml = res_dir / "values" / "styles.xml"
        layout_dir = res_dir / "layout"
        xml_dir = res_dir / "xml"
        android_ns = "{http://schemas.android.com/apk/res/android}"

        styles: Dict[str, Dict[str, Any]] = {}
        tag_to_styles: Dict[str, List[str]] = {}
        if styles_xml.exists():
            try:
                st_root = ET.parse(styles_xml).getroot()
                for st in st_root.findall("style"):
                    sname = st.get("name", "")
                    parent = (st.get("parent") or "").replace("@style/", "")
                    items = {
                        it.get("name", ""): (it.text or "")
                        for it in st.findall("item")
                        if it.get("name")
                    }
                    styles[sname] = {"parent": parent, "items": items}
                    tag = items.get("android:tag")
                    if tag:
                        tag_to_styles.setdefault(tag, []).append(sname)
            except Exception as e:
                print(f"  [!] Failed parsing styles.xml for native theme discovery: {e}")

        def first_tag_style(tag: str, parent_req: Optional[str] = None, default: Optional[str] = None) -> Optional[str]:
            cands = tag_to_styles.get(tag, [])
            if parent_req:
                for c in cands:
                    if styles.get(c, {}).get("parent") == parent_req:
                        return c
            return cands[0] if cands else default

        tokens: Dict[str, Any] = {
            "body_view_style": None,
            "rows_outer_style": None,
            "input_area_style": None,
            "upper_row_style": None,
            "bottom_row_style": None,
            "body_overlay_include": None,
            "char_popup_style": None,
            "dark_key_style": None,
            "bottom_key_style": None,
            "bottom_dark_style": None,
            "bottom_dark_popup_style": None,
            "bottom_pill_style": None,
            "bottom_popup_style": None,
            "bottom_space_style": None,
            "bottom_action_style": None,
            "qwerty_label_layout": None,
            "qwerty_label_id": None,
            "dynamic_label_layout": None,
            "dynamic_label_id": None,
            "func_label_layout": None,
            "func_label_id": None,
            "func_icon_layout": None,
            "func_icon_id": None,
            "icon_alpha_ref": None,
            "globe_icon_ref": None,
            "del_icon_ref": None,
            "space_layout": None,
            "space_label_id": None,
            "space_ext_include": None,
            "shift_off": None,
            "shift_on": None,
            "shift_caps": None,
            "action_softkeys_xml": None,
            "enter_default_key_id": None,
            "action_state_mappings": [],
        }

        # 1. Body view style (.keyboard-body-area with dynamic ?height)
        for sname in tag_to_styles.get(".keyboard-body-area", []):
            h = styles.get(sname, {}).get("items", {}).get("android:layout_height", "")
            if h.startswith("?"):
                tokens["body_view_style"] = sname
                break
        if not tokens["body_view_style"] and tag_to_styles.get(".keyboard-body-area"):
            tokens["body_view_style"] = tag_to_styles[".keyboard-body-area"][0]

        # 2. Discover SoftKeyboardView -> outer LinearLayout -> upper rows & bottom row layouts
        bottom_layout_file: Optional[Path] = None
        if layout_dir.exists() and tokens["body_view_style"]:
            style_ref = f'@style/{tokens["body_view_style"]}'
            for lf in sorted(layout_dir.glob("*.xml")):
                txt = lf.read_text(encoding="utf-8", errors="ignore")
                if style_ref not in txt or "SoftKeyboardView" not in txt or txt.count("<include ") < 2:
                    continue
                try:
                    lroot = ET.fromstring(txt)
                except Exception:
                    continue
                outer_ll = lroot.find("LinearLayout")
                if outer_ll is None:
                    continue
                outer_st = (outer_ll.get("style") or "").replace("@style/", "")
                outer_ws = styles.get(outer_st, {}).get("items", {}).get("android:weightSum", "")
                if not outer_ws.startswith("@integer/"):
                    continue
                includes = outer_ll.findall("include")
                if len(includes) != 2:
                    continue
                upper_stem = (includes[0].get("layout") or "").replace("@layout/", "")
                bottom_stem = (includes[1].get("layout") or "").replace("@layout/", "")
                upper_p = layout_dir / f"{upper_stem}.xml"
                bottom_p = layout_dir / f"{bottom_stem}.xml"
                if not (upper_p.exists() and bottom_p.exists()):
                    continue
                u_txt = upper_p.read_text(encoding="utf-8", errors="ignore")
                b_txt = bottom_p.read_text(encoding="utf-8", errors="ignore")
                if (
                    "@id/key_pos_switch_to_symbol" in b_txt
                    and "@id/key_pos_space" in b_txt
                    and "@id/key_pos_ime_action" in b_txt
                    and "SplittableSoftKeyView" not in b_txt
                    and "@id/E01" in u_txt
                    and "@id/key_pos_shift" in u_txt
                    and "@id/key_pos_del" in u_txt
                    and "@id/F" not in u_txt
                    and "@id/E11" not in u_txt
                    and "SplittableView" not in u_txt
                ):
                    u_root = ET.fromstring(u_txt)
                    u_in_st = (u_root.get("style") or "").replace("@style/", "")
                    if "android:paddingLeft" in styles.get(u_in_st, {}).get("items", {}):
                        continue
                    tokens["rows_outer_style"] = outer_st
                    sib_inc = lroot.find("include")
                    if sib_inc is not None:
                        tokens["body_overlay_include"] = (sib_inc.get("layout") or "").replace("@layout/", "")
                    try:
                        b_root = ET.fromstring(b_txt)
                        tokens["bottom_row_style"] = (b_root.get("style") or "").replace("@style/", "")
                        for el in b_root.iter():
                            eid = el.get(f"{android_ns}id")
                            est = (el.get("style") or "").replace("@style/", "")
                            if not est:
                                continue
                            if eid == "@id/key_pos_switch_to_symbol":
                                tokens["bottom_pill_style"] = est
                            elif eid == "@id/key_pos_switch_to_next_language":
                                tokens["bottom_key_style"] = est
                            elif eid == "@id/key_pos_space":
                                tokens["bottom_space_style"] = est
                            elif eid == "@id/key_pos_ime_action":
                                tokens["bottom_action_style"] = est
                        tokens["input_area_style"] = u_in_st
                        row_ll = u_root.find("LinearLayout")
                        if row_ll is not None:
                            tokens["upper_row_style"] = (row_ll.get("style") or "").replace("@style/", "")
                        for el in u_root.iter():
                            eid = el.get(f"{android_ns}id")
                            est = (el.get("style") or "").replace("@style/", "")
                            if not est:
                                continue
                            if eid == "@id/E01":
                                tokens["char_popup_style"] = est
                            elif eid in ("@id/key_pos_shift", "@id/key_pos_del"):
                                tokens["dark_key_style"] = est
                        bottom_layout_file = bottom_p
                        break
                    except Exception:
                        continue

        # Fallbacks from styles.xml tags if paired SoftKeyboardView wasn't matched cleanly
        if not tokens["rows_outer_style"]:
            for sname, sdata in styles.items():
                its = sdata["items"]
                if its.get("android:orientation") == "vertical" and its.get("android:weightSum", "").startswith("@integer/"):
                    tokens["rows_outer_style"] = sname
                    break
        if not tokens["input_area_style"]:
            for sname, sdata in styles.items():
                p = styles.get(sdata["parent"], {}).get("items", {})
                if sdata["items"].get("android:orientation") == "vertical" and p.get("android:id") == "@id/input_area":
                    tokens["input_area_style"] = sname
                    break
        if not tokens["upper_row_style"]:
            for sname, sdata in styles.items():
                its = sdata["items"]
                if its.get("android:weightSum") == "0.0" and its.get("android:layout_weight", "").startswith("?"):
                    tokens["upper_row_style"] = sname
                    break
        if not tokens["bottom_row_style"]:
            for sname, sdata in styles.items():
                its = sdata["items"]
                if its.get("android:orientation") == "horizontal" and its.get("android:layout_weight", "").startswith("?") and its.get("android:id", "").startswith("@id/"):
                    tokens["bottom_row_style"] = sname
                    break

        tokens["bottom_key_style"] = tokens["bottom_key_style"] or first_tag_style(".keytop.for-bottom-key")
        tokens["bottom_space_style"] = tokens["bottom_space_style"] or first_tag_style(".keytop.for-bottom-key.for-space-bar")
        tokens["bottom_action_style"] = tokens["bottom_action_style"] or first_tag_style(".keytop.for-bottom-key.for-action-key-holder.pill-shaped")
        tokens["bottom_dark_style"] = first_tag_style(".keytop.dark.for-bottom-key", parent_req=tokens["bottom_key_style"]) or first_tag_style(".keytop.dark.for-bottom-key")
        tokens["bottom_dark_popup_style"] = first_tag_style(".keytop.dark.for-bottom-key.with-popup") or tokens["bottom_dark_style"]
        tokens["bottom_popup_style"] = first_tag_style(".keytop.for-bottom-key.with-popup") or tokens["bottom_key_style"]
        tokens["bottom_pill_style"] = tokens["bottom_pill_style"] or first_tag_style(".keytop.dark.for-bottom-key.pill-shaped.pill-colored", parent_req=tokens["bottom_dark_style"]) or first_tag_style(".keytop.dark.for-bottom-key.pill-shaped.pill-colored")
        if not tokens["char_popup_style"] or not tokens["dark_key_style"]:
            popup_cands = set(tag_to_styles.get(".keytop.with-popup", []))
            dark_cands = set(tag_to_styles.get(".keytop.dark", []))
            for ps in popup_cands:
                parent_s = styles.get(ps, {}).get("parent")
                for ds in dark_cands:
                    if styles.get(ds, {}).get("parent") == parent_s:
                        tokens["char_popup_style"] = tokens["char_popup_style"] or ps
                        tokens["dark_key_style"] = tokens["dark_key_style"] or ds
                        break

        # 3. Discover softkey layouts & icons from res/xml/*.xml
        softkeys_by_id: Dict[str, Tuple[Path, Any]] = {}
        if xml_dir.exists():
            # Index layouts tagged .label.text-size-qwerty and .label.dynamic.text-size-qwerty
            qwerty_lbl_styles = set(tag_to_styles.get(".label.text-size-qwerty", []))
            dyn_lbl_styles = set(tag_to_styles.get(".label.dynamic.text-size-qwerty", []))
            for xf in sorted(xml_dir.glob("*.xml")):
                txt = xf.read_text(encoding="utf-8", errors="ignore")
                if "<softkey" not in txt and "<key_mapping" not in txt:
                    continue
                try:
                    xroot = ET.fromstring(txt)
                except Exception:
                    continue

                for sk in xroot.iter("softkey"):
                    sid = sk.get("id")
                    if sid:
                        softkeys_by_id[sid] = (xf, sk)

                    # Globe key (wireframe globe @attr/...)
                    if not tokens["globe_icon_ref"] and 'data="globe"' in txt and 'SWITCH_TO_NEXT_LANGUAGE' in txt:
                        acts = [a for a in sk.findall("action") if a.get("keycode") == "SWITCH_TO_NEXT_LANGUAGE" and a.get("data") == "globe"]
                        ico = sk.find("icon")
                        if acts and ico is not None and ico.get("value", "").startswith("@attr/"):
                            tokens["func_icon_layout"] = tokens["func_icon_layout"] or sk.get("layout")
                            tokens["func_icon_id"] = tokens["func_icon_id"] or ico.get("location")
                            tokens["globe_icon_ref"] = ico.get("value")
                            tokens["icon_alpha_ref"] = tokens["icon_alpha_ref"] or sk.get("alpha")

                    # Delete key
                    if not tokens["del_icon_ref"] and 'keycode="DEL"' in txt and 'repeatable="true"' in txt:
                        acts = [a for a in sk.findall("action") if a.get("keycode") == "DEL" and a.get("repeatable") == "true"]
                        ico = sk.find("icon")
                        if acts and ico is not None and ico.get("value", "").startswith("@drawable/"):
                            if not tokens["func_icon_layout"] or sk.get("layout") == tokens["func_icon_layout"]:
                                tokens["del_icon_ref"] = ico.get("value")

                    # Spacebar key
                    if not tokens["space_layout"] and 'keycode="SPACE"' in txt and 'long_press_delay="500"' in txt:
                        acts = [a for a in sk.findall("action") if a.get("keycode") == "SPACE" and a.get("data") == " "]
                        lbl = sk.find("label")
                        inc = sk.find("include")
                        if acts and lbl is not None and lbl.get("value") == " " and inc is not None:
                            tokens["space_layout"] = sk.get("layout")
                            tokens["space_label_id"] = lbl.get("location")
                            tokens["space_ext_include"] = inc.get("href")

                    # Shift base key (off state)
                    if not tokens["shift_off"] and 'keycode="SHIFT_LEFT"' in txt and 'DOUBLE_TAP' in txt:
                        acts = sk.findall("action")
                        has_press_down = any(a.get("type") == "PRESS" and a.get("keycode") == "SHIFT_LEFT" and a.get("action_on_down") == "true" for a in acts)
                        has_dt_caps = any(a.get("type") == "DOUBLE_TAP" and a.get("keycode") == "CAPS_LOCK" for a in acts)
                        ico = sk.find("icon")
                        if has_press_down and has_dt_caps and ico is not None and ico.get("value", "").startswith("@attr/"):
                            tokens["shift_off"] = {
                                "layout": sk.get("layout"),
                                "icon": ico.get("value"),
                                "alpha": sk.get("alpha"),
                            }

                # QWERTY & dynamic single-label templates + function label template (?123)
                for skt in xroot.iter("softkey_template"):
                    if not tokens["qwerty_label_layout"] or not tokens["dynamic_label_layout"]:
                        acts = skt.findall("action")
                        lbls = skt.findall("label")
                        if len(lbls) == 1 and any(a.get("keycode") == "ALPHABET" and "DECODE" in (a.get("intention") or "") for a in acts):
                            lay = skt.get("layout", "")
                            if lay.startswith("@layout/"):
                                lpath = layout_dir / (lay.replace("@layout/", "") + ".xml")
                                if lpath.exists():
                                    ltxt = lpath.read_text(encoding="utf-8", errors="ignore")
                                    if not tokens["qwerty_label_layout"] and any(s in ltxt for s in qwerty_lbl_styles):
                                        tokens["qwerty_label_layout"] = lay
                                        tokens["qwerty_label_id"] = lbls[0].get("location")
                                    if not tokens["dynamic_label_layout"] and any(s in ltxt for s in dyn_lbl_styles):
                                        tokens["dynamic_label_layout"] = lay
                                        tokens["dynamic_label_id"] = lbls[0].get("location")

                    if not tokens["func_label_layout"]:
                        acts = skt.findall("action")
                        lbls = skt.findall("label")
                        if len(lbls) == 1 and any(a.get("keycode") == "SWITCH_TO_NON_PRIME_KEYBOARD" and a.get("data") == "symbol" for a in acts):
                            tokens["func_label_layout"] = skt.get("layout")
                            tokens["func_label_id"] = lbls[0].get("location")

            # Action / IME Enter key mappings + softkeys XML
            for xf in sorted(xml_dir.glob("*.xml")):
                txt = xf.read_text(encoding="utf-8", errors="ignore")
                if "IME_ACTION_SEARCH" in txt and "@id/key_pos_ime_action" in txt and not tokens["action_state_mappings"]:
                    try:
                        xroot = ET.fromstring(txt)
                    except Exception:
                        continue
                    has_search = any(
                        km.get("state") == "IME_ACTION_SEARCH"
                        and any(m.get("view_id") == "@id/key_pos_ime_action" for m in km.findall("mapping"))
                        for km in xroot.findall("key_mapping")
                    )
                    if has_search:
                        for km in xroot.findall("key_mapping"):
                            st = km.get("state")
                            for m in km.findall("mapping"):
                                if m.get("view_id") == "@id/key_pos_ime_action" and m.get("key_id"):
                                    if st is None and not tokens["enter_default_key_id"]:
                                        tokens["enter_default_key_id"] = m.get("key_id")
                                    elif st and ("IME_ACTION_" in st or st == "INPUT_TYPE_EMAIL_ADDRESS"):
                                        tokens["action_state_mappings"].append((st, m.get("key_id")))

                # Shift active / caps-lock softkeys from standard key_mapping on @id/key_pos_shift
                if (
                    "@id/key_pos_shift" in txt
                    and "SHIFT_LOCK,CAPS_LOCK" in txt
                    and "SHIFT,CAPS" in txt
                    and "@id/key_pos_move_cursor" not in txt
                    and (not tokens["shift_on"] or not tokens["shift_caps"])
                ):
                    try:
                        xroot = ET.fromstring(txt)
                    except Exception:
                        continue
                    for km in xroot.findall("key_mapping"):
                        st = km.get("state") or ""
                        for m in km.findall("mapping"):
                            if m.get("view_id") != "@id/key_pos_shift":
                                continue
                            kid = m.get("key_id")
                            if kid not in softkeys_by_id:
                                continue
                            _, sk = softkeys_by_id[kid]
                            ico = sk.find("icon")
                            if ico is None:
                                continue
                            if st == "SHIFT,CAPS" and not tokens["shift_on"]:
                                tokens["shift_on"] = {
                                    "layout": sk.get("layout"),
                                    "icon": ico.get("value"),
                                    "alpha": sk.get("alpha"),
                                }
                            elif st == "SHIFT_LOCK,CAPS_LOCK" and not tokens["shift_caps"]:
                                tokens["shift_caps"] = {
                                    "layout": sk.get("layout"),
                                    "icon": ico.get("value"),
                                    "alpha": sk.get("alpha"),
                                }

            # Locate non-split <softkeys> XML defining enter_default_key_id
            if tokens["enter_default_key_id"]:
                ent_id = tokens["enter_default_key_id"]
                for xf in sorted(xml_dir.glob("*.xml")):
                    txt = xf.read_text(encoding="utf-8", errors="ignore")
                    if ent_id in txt and 'keycode="ENTER"' in txt and 'param_data="done"' in txt:
                        tokens["action_softkeys_xml"] = xf.stem
                        break

        return tokens

    def _theme_keyboard_def_xml(self, kb_xml_path: Path, tokens: Dict[str, Any]) -> Dict[str, str]:
        """
        Upgrades compiled keyboard_<variant>.xml to use Gboard native softkey layouts,
        native theme icons/labels, responsive touch flags (?123 / Globe), IME action pills,
        multi-state Shift highlighting, and preserves motion_event_handler inheritance for LatinPrimeKeyboard.
        Returns a mapping {view_id: role} used to style gl_keyboard_body_<variant>.xml.
        """
        tree = ET.parse(kb_xml_path)
        root = tree.getroot()
        kb_el = root.find("keyboard")
        if kb_el is None:
            return {}

        body_views = [v for v in kb_el.findall("view") if v.get("type") == "body"]
        if not body_views:
            return {}
        body_view = body_views[0]

        # Preserve base prime handlers (LatinGestureMotionEventHandler, LatinKeyboardLayoutHandler, etc.)
        if "PrimeKeyboard" in kb_el.get("class", ""):
            if body_view.get("override") == "motion_event_handler":
                del body_view.attrib["override"]
            for meh in list(body_view.findall("motion_event_handler")):
                if "BasicMotionEventHandler" in (meh.get("class") or ""):
                    body_view.remove(meh)

        sk_roles: Dict[str, str] = {}
        shift_sk_meta: Dict[str, Tuple[Any, Any]] = {}  # base_sk_id -> (parent_elem, base_sk_elem)
        enter_sk_ids: set = set()
        invariant_sk_ids: set = set()

        # Collect all <softkey> tags inside <softkeys> (including inside <softkey_list>)
        def iter_softkey_containers():
            for sks_el in body_view.findall("softkeys"):
                for sk_el in list(sks_el.findall("softkey")):
                    yield sks_el, sk_el
                for skl_el in list(sks_el.findall("softkey_list")):
                    for sk_el in list(skl_el.findall("softkey")):
                        yield skl_el, sk_el

        for parent_el, sk in list(iter_softkey_containers()):
            sid = sk.get("id", "")
            acts = sk.findall("action")
            press_act = next((a for a in acts if a.get("type") == "PRESS"), None)
            kc = press_act.get("keycode", "") if press_act is not None else ""
            data_val = press_act.get("data", "") if press_act is not None else ""
            lbls = sk.findall("label")
            icos = sk.findall("icon")

            if kc in ("SWITCH_KEYBOARD", "SWITCH_TO_NON_PRIME_KEYBOARD") and data_val in ("symbol", "prime", "digit"):
                if tokens["func_label_layout"]:
                    sk.set("layout", tokens["func_label_layout"])
                sk.set("disable_lift_to_tap", "true")
                if "multi_touch" in sk.attrib:
                    del sk.attrib["multi_touch"]
                if press_act is not None:
                    if data_val == "symbol" and any(lbl.get("value", "") in ("\\?123", "?123") for lbl in lbls):
                        press_act.set("keycode", "SWITCH_TO_NON_PRIME_KEYBOARD")
                    press_act.set("action_on_down", "true")
                for lbl in lbls:
                    if lbl.get("location") == "@id/gl_softkey_label" and tokens["func_label_id"]:
                        lbl.set("location", tokens["func_label_id"])
                sk_roles[sid] = "bottom_pill"
                invariant_sk_ids.add(sid)

            elif kc == "SWITCH_TO_NEXT_LANGUAGE":
                if tokens["func_icon_layout"]:
                    sk.set("layout", tokens["func_icon_layout"])
                if tokens["icon_alpha_ref"]:
                    sk.set("alpha", tokens["icon_alpha_ref"])
                sk.set("disable_lift_to_tap", "true")
                if "multi_touch" in sk.attrib:
                    del sk.attrib["multi_touch"]
                if press_act is not None:
                    press_act.set("play_media_effect_on_release", "false")
                for a in acts:
                    if a.get("type") == "LONG_PRESS":
                        a.set("keycode", "SHOW_SYSTEM_IME_PICKER")
                        a.set("data", "globe")
                        a.set("action_on_down", "true")
                for ico in icos:
                    if ico.get("location") == "@id/gl_softkey_icon" and tokens["func_icon_id"] and tokens["globe_icon_ref"]:
                        ico.set("location", tokens["func_icon_id"])
                        ico.set("value", tokens["globe_icon_ref"])
                sk_roles[sid] = "bottom_globe"
                invariant_sk_ids.add(sid)

            elif kc == "DEL":
                if tokens["func_icon_layout"]:
                    sk.set("layout", tokens["func_icon_layout"])
                if tokens["icon_alpha_ref"]:
                    sk.set("alpha", tokens["icon_alpha_ref"])
                sk.set("multi_touch", "false")
                for ico in icos:
                    if ico.get("location") == "@id/gl_softkey_icon" and tokens["func_icon_id"] and tokens["del_icon_ref"]:
                        ico.set("location", tokens["func_icon_id"])
                        ico.set("value", tokens["del_icon_ref"])
                sk_roles[sid] = "dark"
                invariant_sk_ids.add(sid)

            elif kc == "SHIFT_LEFT":
                if tokens["shift_off"] and tokens["func_icon_id"]:
                    sk.set("layout", tokens["shift_off"]["layout"])
                    if tokens["shift_off"]["alpha"]:
                        sk.set("alpha", tokens["shift_off"]["alpha"])
                    for ico in icos:
                        if ico.get("location") == "@id/gl_softkey_icon":
                            ico.set("location", tokens["func_icon_id"])
                            ico.set("value", tokens["shift_off"]["icon"])
                    shift_sk_meta[sid] = (parent_el, sk)
                sk_roles[sid] = "dark"

            elif kc == "SPACE":
                if tokens["space_layout"] and tokens["space_label_id"]:
                    sk.set("layout", tokens["space_layout"])
                    for lbl in lbls:
                        if lbl.get("location") == "@id/gl_softkey_label":
                            lbl.set("location", tokens["space_label_id"])
                    if tokens["space_ext_include"]:
                        for a in list(acts):
                            if a.get("type") == "LONG_PRESS" and a.get("keycode") in ("SWITCH_INPUT_METHOD", "SHOW_SYSTEM_IME_PICKER"):
                                sk.remove(a)
                        if not any(inc.get("href") == tokens["space_ext_include"] for inc in sk.findall("include")):
                            inc_el = ET.Element("include", {"href": tokens["space_ext_include"]})
                            sk.append(inc_el)
                sk_roles[sid] = "space"
                invariant_sk_ids.add(sid)

            elif kc == "ENTER":
                sk.set("disable_lift_to_tap", "true")
                sk_roles[sid] = "enter"
                enter_sk_ids.add(sid)
                invariant_sk_ids.add(sid)

            elif kc in ("TAB", "ESCAPE", "SWITCH_SUB_CATEGORY"):
                if tokens["func_label_layout"] and lbls:
                    sk.set("layout", tokens["func_label_layout"])
                    for lbl in lbls:
                        if lbl.get("location") == "@id/gl_softkey_label" and tokens["func_label_id"]:
                            lbl.set("location", tokens["func_label_id"])
                if kc == "SWITCH_SUB_CATEGORY":
                    sk.set("disable_lift_to_tap", "true")
                sk_roles[sid] = "dark"

            elif not acts and not lbls and not icos:
                # Spacer placeholder softkey (e.g. @id/gl_sk_spacer)
                sk_roles[sid] = "char"

            elif kc in ("LAUNCH_VOICE_IME", "LAUNCH_PREFERENCE_ACTIVITY", "SWITCH_TO_ONE_HANDED_MODE") or (
                kc == "SWITCH_KEYBOARD" and data_val in ("smiley", "clipboard", "floating_keyboard")
            ):
                if icos and tokens["func_icon_layout"] and tokens["func_icon_id"]:
                    sk.set("layout", tokens["func_icon_layout"])
                    if tokens["icon_alpha_ref"]:
                        sk.set("alpha", tokens["icon_alpha_ref"])
                    for ico in icos:
                        if ico.get("location") == "@id/gl_softkey_icon":
                            ico.set("location", tokens["func_icon_id"])
                elif lbls and tokens["func_label_layout"] and tokens["func_label_id"]:
                    sk.set("layout", tokens["func_label_layout"])
                    for lbl in lbls:
                        if lbl.get("location") == "@id/gl_softkey_label":
                            lbl.set("location", tokens["func_label_id"])
                sk_roles[sid] = "bottom_dark"

            else:
                # Standard character / dynamic / symbol / punctuation softkey
                is_dyn_sk = sid.startswith("@id/gl_sk_dyn_") and tokens.get("dynamic_label_layout") and tokens.get("dynamic_label_id")
                tgt_lay = tokens["dynamic_label_layout"] if is_dyn_sk else tokens["qwerty_label_layout"]
                tgt_lbl_id = tokens["dynamic_label_id"] if is_dyn_sk else tokens["qwerty_label_id"]
                if lbls and tgt_lay and tgt_lbl_id:
                    if sk.get("layout") == "@layout/gl_softkey_standard":
                        sk.set("layout", tgt_lay)
                    for lbl in lbls:
                        if lbl.get("location") == "@id/gl_softkey_label":
                            lbl.set("location", tgt_lbl_id)
                has_long_press = any(a.get("type") == "LONG_PRESS" for a in acts)
                if has_long_press:
                    sk.set("popup_timing", "ON_TOUCH")
                sk_roles[sid] = "char"

        # Generate native active / caps-lock Shift softkeys next to base Shift softkey
        shift_on_ids: Dict[str, str] = {}
        shift_caps_ids: Dict[str, str] = {}
        for base_shift_id, (parent_el, base_sk) in shift_sk_meta.items():
            if tokens["shift_on"] and tokens["func_icon_id"]:
                on_id = f"{base_shift_id}_on"
                if not any(el.get("id") == on_id for el in parent_el.findall("softkey")):
                    sk_on = ET.fromstring(ET.tostring(base_sk, encoding="unicode"))
                    sk_on.set("id", on_id)
                    sk_on.set("layout", tokens["shift_on"]["layout"])
                    if tokens["shift_on"]["alpha"]:
                        sk_on.set("alpha", tokens["shift_on"]["alpha"])
                    for ico in sk_on.findall("icon"):
                        if ico.get("location") == tokens["func_icon_id"]:
                            ico.set("value", tokens["shift_on"]["icon"])
                    parent_el.append(sk_on)
                shift_on_ids[base_shift_id] = on_id

            if tokens["shift_caps"] and tokens["func_icon_id"]:
                caps_id = f"{base_shift_id}_caps"
                if not any(el.get("id") == caps_id for el in parent_el.findall("softkey")):
                    sk_caps = ET.fromstring(ET.tostring(base_sk, encoding="unicode"))
                    sk_caps.set("id", caps_id)
                    sk_caps.set("layout", tokens["shift_caps"]["layout"])
                    if tokens["shift_caps"]["alpha"]:
                        sk_caps.set("alpha", tokens["shift_caps"]["alpha"])
                    for act in sk_caps.findall("action"):
                        if act.get("type") == "PRESS":
                            act.set("keycode", "CAPS_LOCK")
                            if "action_on_down" in act.attrib:
                                del act.attrib["action_on_down"]
                    for ico in sk_caps.findall("icon"):
                        if ico.get("location") == tokens["func_icon_id"]:
                            ico.set("value", tokens["shift_caps"]["icon"])
                    parent_el.append(sk_caps)
                shift_caps_ids[base_shift_id] = caps_id

        # Include native action softkeys XML (<softkeys href="@xml/..."/>) if discovered
        use_native_action = bool(tokens["action_softkeys_xml"] and tokens["enter_default_key_id"] and enter_sk_ids)
        if use_native_action:
            href_val = f'@xml/{tokens["action_softkeys_xml"]}'
            if not any(el.get("href") == href_val for el in body_view.findall("softkeys")):
                sk_ref = ET.Element("softkeys", {"href": href_val})
                km_idx = next((i for i, ch in enumerate(list(body_view)) if ch.tag == "key_mapping"), len(list(body_view)))
                body_view.insert(km_idx, sk_ref)

        # Map view_id -> role from base <key_mapping>, update Enter & Shift mappings
        view_roles: Dict[str, str] = {}
        shift_view_to_base_sk: Dict[str, str] = {}
        enter_view_ids: List[str] = []
        invariant_view_ids: set = set()

        for km in body_view.findall("key_mapping"):
            if km.get("state") is None:
                for m in km.findall("mapping"):
                    vid = m.get("view_id", "")
                    kid = m.get("key_id", "")
                    if not vid:
                        continue
                    if kid in sk_roles:
                        view_roles[vid] = sk_roles[kid]
                    if kid in shift_sk_meta:
                        shift_view_to_base_sk[vid] = kid
                    if kid in enter_sk_ids:
                        enter_view_ids.append(vid)
                        if use_native_action:
                            m.set("key_id", tokens["enter_default_key_id"])
                    if kid in invariant_sk_ids:
                        invariant_view_ids.add(vid)

        # Update SHIFT,CAPS mappings to highlight Shift icon and omit invariant keys (e.g. Enter/IME actions)
        for km in list(body_view.findall("key_mapping")):
            st = km.get("state")
            if st is None:
                continue
            is_modifier_layer = any(tok in st for tok in ("SHIFT", "CAPS", "ALT"))
            for m in list(km.findall("mapping")):
                vid = m.get("view_id", "")
                kid = m.get("key_id", "")
                if is_modifier_layer and (vid in enter_view_ids or vid in invariant_view_ids):
                    km.remove(m)
                elif vid in shift_view_to_base_sk and ("SHIFT" in st or "CAPS" in st):
                    base_sk_id = shift_view_to_base_sk[vid]
                    if base_sk_id in shift_on_ids and kid == base_sk_id:
                        m.set("key_id", shift_on_ids[base_sk_id])

        # Add SHIFT_LOCK,CAPS_LOCK state for Caps Lock underline icon & IME_ACTION_* for dynamic Enter pill
        if shift_view_to_base_sk and any(b in shift_caps_ids for b in shift_view_to_base_sk.values()):
            caps_km = ET.Element("key_mapping", {"state": "SHIFT_LOCK,CAPS_LOCK"})
            for vid, base_sk_id in shift_view_to_base_sk.items():
                if base_sk_id in shift_caps_ids:
                    ET.SubElement(caps_km, "mapping", {"view_id": vid, "key_id": shift_caps_ids[base_sk_id]})
            body_view.append(caps_km)

        if use_native_action and tokens["action_state_mappings"]:
            for st_str, action_kid in tokens["action_state_mappings"]:
                if any(km.get("state") == st_str for km in body_view.findall("key_mapping")):
                    continue
                act_km = ET.Element("key_mapping", {"state": st_str})
                for vid in enter_view_ids:
                    ET.SubElement(act_km, "mapping", {"view_id": vid, "key_id": action_kid})
                body_view.append(act_km)

        if hasattr(ET, "indent"):
            ET.indent(tree, space="  ")
        tree.write(kb_xml_path, encoding="utf-8", xml_declaration=True)
        return view_roles

    def _theme_body_layout_xml(self, body_xml_path: Path, view_roles: Dict[str, str], tokens: Dict[str, Any]) -> bool:
        """
        Transforms gl_keyboard_body_<variant>.xml from static 240dp/gray-box widgets into
        Gboard's native themed SoftKeyboardView hierarchy using discovered theme styles.
        """
        android_ns = "http://schemas.android.com/apk/res/android"
        app_ns = "http://schemas.android.com/apk/res-auto"
        ET.register_namespace("android", android_ns)
        ET.register_namespace("app", app_ns)

        required = (
            "body_view_style", "rows_outer_style", "input_area_style",
            "upper_row_style", "bottom_row_style", "char_popup_style",
            "dark_key_style", "bottom_pill_style", "bottom_key_style",
            "bottom_popup_style", "bottom_space_style", "bottom_action_style",
        )
        if any(not tokens.get(k) for k in required):
            return False

        tree = ET.parse(body_xml_path)
        root = tree.getroot()
        if "SoftKeyboardView" not in root.tag:
            return False

        # Find rows container (<LinearLayout android:id="@id/input_area"> or old flat layout)
        input_area = None
        for ch in list(root):
            if ch.tag == "LinearLayout":
                input_area = ch
                break
        if input_area is None:
            return False

        # Handle already-transformed or fresh rows
        nested_upper = None
        row_elems = [ch for ch in list(input_area) if ch.tag == "LinearLayout"]
        if len(row_elems) >= 1 and row_elems[0].findall("LinearLayout"):
            # Already nested (idempotent rerun)
            upper_rows = list(row_elems[0].findall("LinearLayout"))
            bottom_row = row_elems[1] if len(row_elems) > 1 else None
        else:
            last_row = row_elems[-1] if row_elems else None
            has_bottom = False
            if last_row is not None and len(row_elems) > 1:
                for skv in last_row.iter():
                    if "SoftKeyView" in skv.tag:
                        vid = skv.get(f"{{{android_ns}}}id", "")
                        if view_roles.get(vid) in ("space", "enter", "bottom_pill", "bottom_globe", "bottom_dark"):
                            has_bottom = True
                            break
            if has_bottom:
                upper_rows = row_elems[:-1]
                bottom_row = row_elems[-1]
            else:
                upper_rows = row_elems
                bottom_row = None

        # Rewrite root SoftKeyboardView attributes
        for k in list(root.attrib.keys()):
            del root.attrib[k]
        root.set("style", f'@style/{tokens["body_view_style"]}')

        outer_ll = ET.Element("LinearLayout", {"style": f'@style/{tokens["rows_outer_style"]}'})
        upper_ll = ET.SubElement(outer_ll, "LinearLayout", {"style": f'@style/{tokens["input_area_style"]}'})

        strip_attrs = {
            f"{{{android_ns}}}layout_width",
            f"{{{android_ns}}}layout_height",
            f"{{{android_ns}}}layout_margin",
            f"{{{android_ns}}}background",
        }

        def copy_softkey_view(parent_row, skv_el, style_name: str):
            new_attrs = {k: v for k, v in skv_el.attrib.items() if k not in strip_attrs}
            new_attrs["style"] = f"@style/{style_name}"
            ET.SubElement(parent_row, skv_el.tag, new_attrs)

        for r_el in upper_rows:
            new_row = ET.SubElement(upper_ll, "LinearLayout", {"style": f'@style/{tokens["upper_row_style"]}'})
            for skv in list(r_el):
                if "SoftKeyView" not in skv.tag:
                    continue
                vid = skv.get(f"{{{android_ns}}}id", "")
                role = view_roles.get(vid, "char")
                st = tokens["dark_key_style"] if role == "dark" else tokens["char_popup_style"]
                copy_softkey_view(new_row, skv, st)

        if bottom_row is not None:
            b_attrs = {
                f"{{{android_ns}}}baselineAligned": "false",
                "style": f'@style/{tokens["bottom_row_style"]}',
            }
            new_bottom = ET.SubElement(outer_ll, "LinearLayout", b_attrs)
            for skv in list(bottom_row):
                if "SoftKeyView" not in skv.tag:
                    continue
                vid = skv.get(f"{{{android_ns}}}id", "")
                role = view_roles.get(vid, "char")
                if role == "space":
                    st = tokens["bottom_space_style"]
                elif role == "enter":
                    st = tokens["bottom_action_style"]
                elif role == "bottom_pill":
                    st = tokens["bottom_pill_style"]
                elif role == "bottom_globe":
                    st = tokens["bottom_key_style"]
                elif role in ("dark", "bottom_dark"):
                    st = tokens["bottom_dark_style"]
                else:
                    st = tokens["bottom_popup_style"]
                copy_softkey_view(new_bottom, skv, st)

        for ch in list(root):
            root.remove(ch)
        root.append(outer_ll)
        if tokens.get("body_overlay_include"):
            ET.SubElement(root, "include", {"layout": f'@layout/{tokens["body_overlay_include"]}'})

        if hasattr(ET, "indent"):
            ET.indent(tree, space="  ")
        tree.write(body_xml_path, encoding="utf-8", xml_declaration=True)
        return True

    def apply_native_keyboard_theming(self):
        """
        Applies Gboard's native theme styles, dynamic heights, native icons, IME action pills,
        multi-state Shift highlighting, and gesture-enabled motion handlers to injected keyboards.
        """
        print("[*] Applying native Gboard theme & gesture integration...")
        tokens = self._discover_native_theme_tokens()
        missing = [k for k in ("body_view_style", "char_popup_style", "dark_key_style", "qwerty_label_layout") if not tokens.get(k)]
        if missing:
            print(f"  [!] Incomplete native theme discovery ({missing}); skipping style rewrite.")
            return

        res_xml_dir = self.decompiled_dir / "res" / "xml"
        res_layout_dir = self.decompiled_dir / "res" / "layout"
        modified_files: List[Path] = []
        for kb_xml in sorted(res_xml_dir.glob("keyboard_*.xml")):
            view_roles = self._theme_keyboard_def_xml(kb_xml, tokens)
            if not view_roles:
                continue
            modified_files.append(kb_xml)
            print(
                f"  ✓ Themed {kb_xml.name} (label={tokens['qwerty_label_layout']}, "
                f"globe={tokens['globe_icon_ref']}, action_xml={tokens['action_softkeys_xml']})"
            )
            # Find referenced gl_keyboard_body_*.xml
            try:
                kb_root = ET.parse(kb_xml).getroot().find("keyboard")
                if kb_root is None:
                    continue
                for v in kb_root.findall("view"):
                    if v.get("type") == "body":
                        lay = (v.get("layout") or "").replace("@layout/", "")
                        body_path = res_layout_dir / f"{lay}.xml"
                        if lay.startswith("gl_") and body_path.exists():
                            if self._theme_body_layout_xml(body_path, view_roles, tokens):
                                modified_files.append(body_path)
                                print(
                                    f"  ✓ Applied native SoftKeyboardView styling to {body_path.name} "
                                    f"(body={tokens['body_view_style']}, key={tokens['char_popup_style']}, "
                                    f"dark={tokens['dark_key_style']}, space={tokens['bottom_space_style']}, "
                                    f"action={tokens['bottom_action_style']})"
                                )
            except Exception as e:
                print(f"  [!] Warning theming body layout for {kb_xml.name}: {e}")

        if modified_files:
            self._register_missing_ids(modified_files)

    def build_and_sign(self):
        """Recompiles with apktool, aligns with zipalign, and signs with apksigner."""
        unsigned_apk = self.work_dir / "unsigned.apk"
        aligned_apk = self.work_dir / "aligned.apk"

        # 1. Apktool build (use native system aapt2 if available so Termux/ARM hosts don't run bundled x86_64 binary)
        apktool_cmd = ["apktool", "b"]
        aapt2_path = shutil.which("aapt2")
        if aapt2_path:
            apktool_cmd.extend(["-a", aapt2_path])
        apktool_cmd.extend([str(self.decompiled_dir), "-o", str(unsigned_apk)])

        self._run_cmd(apktool_cmd, "Rebuilding APK with Apktool")

        # 2. Zipalign (-p 4 page-aligns uncompressed native .so libs required by extractNativeLibs=false)
        if aligned_apk.exists():
            aligned_apk.unlink()
        self._run_cmd(
            ["zipalign", "-v", "-p", "4", str(unsigned_apk), str(aligned_apk)],
            "Aligning APK with zipalign"
        )
        self._run_cmd(
            ["zipalign", "-c", "-p", "4", str(aligned_apk)],
            "Verifying page alignment with zipalign"
        )

        # 3. Keystore generation (if not present)
        if not self.keystore_path.exists():
            print("[*] Generating local signing keystore...")
            subprocess.run([
                "keytool", "-genkey", "-v",
                "-keystore", str(self.keystore_path),
                "-alias", "gboard_patch_key",
                "-keyalg", "RSA",
                "-keysize", "2048",
                "-validity", "10000",
                "-storepass", "android",
                "-keypass", "android",
                "-dname", "CN=GboardPatcher, OU=Mod, O=Custom, L=City, S=State, C=US"
            ], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

        # 4. Apksigner
        self.output_apk.parent.mkdir(parents=True, exist_ok=True)
        if self.output_apk.exists():
            self.output_apk.unlink()

        self._run_cmd(
            [
                "apksigner", "sign",
                "--ks", str(self.keystore_path),
                "--ks-pass", "pass:android",
                "--key-pass", "pass:android",
                "--out", str(self.output_apk),
                str(aligned_apk)
            ],
            "Signing APK with apksigner"
        )

        # Verify signature
        verify_output = self._run_cmd(
            ["apksigner", "verify", "--verbose", str(self.output_apk)],
            "Verifying APK signature"
        )
        print("  ✓ Signature verified successfully.")
        print(f"\n✨ SUCCESS! Patched and signed Gboard APK is ready at:\n👉 {self.output_apk}")

    def run(self, layout_dir: Path, mode: str = "swap", rename_package: Optional[str] = None) -> None:
        """Executes the full split-merge, decompile, patch, theme, rebuild, align, and sign pipeline."""
        base_apk = self.prepare_base_apk()
        self.decompile(base_apk)
        self.patch_signature_verification()
        self.patch_missing_splits()
        self.patch_manifest(rename_package=rename_package)
        if rename_package:
            self.patch_smali_authorities(rename_package)
        self.index_resources()

        if mode == "swap":
            kb_xmls = [p for p in sorted(layout_dir.glob("keyboard_*.xml")) if not p.name.startswith("keyboard_group_")]
            if not kb_xmls:
                raise FileNotFoundError(f"No keyboard_<variant>.xml found in {layout_dir}")
            self.inject_layout_swap(kb_xmls[0], layout_dir)
        else:
            self.inject_layout_add(layout_dir)

        self.apply_native_keyboard_theming()
        self.sanitize_resources()
        self.build_and_sign()


def validate_layout_spec(data: Dict[str, Any]) -> Tuple[List[str], List[str]]:
    """Validates a declarative layout dict; returns (summary_lines, error_lines)."""
    summary: List[str] = []
    errors: List[str] = []
    rows = data.get("rows", [])
    if not rows:
        errors.append("No rows defined.")
    for r_idx, row in enumerate(rows):
        total_weight = sum(
            float(k.get("weight", SPECIAL_KEY_CONFIGS.get(k.get("special", ""), {}).get("default_weight", 1.0)))
            for k in row
        )
        if len(row) < 3:
            errors.append(f"Row {r_idx + 1} has fewer than 3 keys.")
        summary.append(f"  Row {r_idx + 1}: {len(row)} keys, Total Weight: {total_weight:.2f}")
    for page_name, page_rows in (data.get("alt_pages") or {}).items():
        if not page_rows:
            errors.append(f"Alt page '{page_name}' has no rows.")
            continue
        if len(page_rows) != len(rows):
            errors.append(f"Alt page '{page_name}' has {len(page_rows)} rows, expected {len(rows)}.")
        for r_idx, prow in enumerate(page_rows):
            if r_idx < len(rows) and len(prow) != len(rows[r_idx]):
                errors.append(
                    f"Alt page '{page_name}' Row {r_idx + 1} has {len(prow)} keys, expected {len(rows[r_idx])}."
                )
        summary.append(f"  Alt Page {page_name}: {len(page_rows)} rows")
    return summary, errors


def compile_layout_spec_to_dir(
    data: Dict[str, Any],
    outdir: str,
    bundle_assets: bool = True,
) -> Dict[str, Any]:
    """Compiles a declarative layout dict into Gboard XMLs, body layout, subtype snippet, and bundled assets."""
    compiler = GboardLayoutCompiler(data)
    os.makedirs(outdir, exist_ok=True)

    kb_path = os.path.join(outdir, f"keyboard_{compiler.variant}.xml")
    with open(kb_path, "w", encoding="utf-8") as f:
        f.write(compiler.compile_keyboard_xml())

    body_layout_path = os.path.join(outdir, "res", "layout", f"gl_keyboard_body_{compiler.variant}.xml")
    os.makedirs(os.path.dirname(body_layout_path), exist_ok=True)
    with open(body_layout_path, "w", encoding="utf-8") as f:
        f.write(compiler.compile_body_layout_xml())

    kbg_path = os.path.join(outdir, f"keyboard_group_{compiler.variant}.xml")
    with open(kbg_path, "w", encoding="utf-8") as f:
        f.write(compiler.compile_keyboard_group_xml())

    ime_path = os.path.join(outdir, f"ime_{compiler.variant}.xml")
    with open(ime_path, "w", encoding="utf-8") as f:
        f.write(compiler.compile_ime_xml())

    method_path = os.path.join(outdir, "method_subtype_snippet.xml")
    with open(method_path, "w", encoding="utf-8") as f:
        f.write(compiler.compile_method_subtype_snippet())

    if bundle_assets:
        for rel_path, asset_content in SELF_CONTAINED_ASSETS.items():
            full_asset_path = os.path.join(outdir, rel_path)
            os.makedirs(os.path.dirname(full_asset_path), exist_ok=True)
            with open(full_asset_path, "w", encoding="utf-8") as f:
                f.write(asset_content)

    return {
        "compiler": compiler,
        "kb_path": kb_path,
        "body_layout_path": body_layout_path,
        "kbg_path": kbg_path,
        "ime_path": ime_path,
        "method_path": method_path,
    }



def _build_eval_conditions(args: argparse.Namespace) -> Dict[str, str]:
    conds = dict(DEFAULT_EVAL_CONDITIONS)
    if getattr(args, "device", None):
        conds["device"] = args.device
    if getattr(args, "keyboard_mode", None):
        conds["keyboard_mode"] = args.keyboard_mode
        if args.keyboard_mode == "split":
            conds["split_keyboard"] = "true"
    if getattr(args, "number_row", False):
        conds["number_row"] = "true"
        conds["enable_number_row"] = "true"
    if getattr(args, "no_secondary_symbols", False):
        conds["enable_secondary_symbols"] = "false"
        conds["show_secondary_symbols"] = "false"
        conds["show_secondary_digits"] = "false"
    return conds


def main():
    parser = argparse.ArgumentParser(
        prog="gboard_layout_tool",
        description="Create, convert, extract, and patch custom Gboard keyboard layouts (Apktool engine)."
    )
    subparsers = parser.add_subparsers(dest="command", required=True)

    # Init
    init_parser = subparsers.add_parser("init", help="Create a starter layout JSON file")
    init_parser.add_argument("name", help="Name of layout (e.g., custom_layout)")
    init_parser.add_argument("--template", choices=["full_feature_qwerty", "programmer_colemak", "compact_numpad"], default="full_feature_qwerty")
    init_parser.add_argument("-o", "--output", help="Output JSON path")

    # Preview
    preview_parser = subparsers.add_parser("preview", help="Show an ASCII preview of a layout in the terminal")
    preview_parser.add_argument("layout_json", help="Path to layout JSON")

    # Validate
    validate_parser = subparsers.add_parser("validate", help="Check layout structure, weights, and keycodes")
    validate_parser.add_argument("layout_json", help="Path to layout JSON")

    # Compile XML
    compile_parser = subparsers.add_parser("compile", help="Compile layout JSON into Gboard XML files + assets")
    compile_parser.add_argument("layout_json", help="Path to layout JSON")
    compile_parser.add_argument("-o", "--outdir", required=True, help="Directory to output compiled XML files")
    compile_parser.add_argument("--bundle-assets", action="store_true", default=True, help="Include standalone vector icons and fallback layouts")

    # Export Gboard native JSON (*_moshi.json)
    json_parser = subparsers.add_parser("export-json", help="Export layout to Gboard's native JSON format (*_moshi.json)")
    json_parser.add_argument("layout_json", help="Path to layout JSON")
    json_parser.add_argument("-o", "--output", help="Output JSON path (defaults to <variant>_moshi.json)")

    # List layouts inside APK / APKS / decompiled APK dir
    list_parser = subparsers.add_parser("list-layouts", help="List keyboard layouts inside an APK, .apks bundle, or folder")
    list_parser.add_argument("apk_path", help="Path to .apk, .apks bundle, or unpacked APK folder")
    list_parser.add_argument("--language", help="Filter by language tag (e.g., en-US, ru)")
    list_parser.add_argument("--variant", help="Filter by layout variant (e.g., qwerty, colemak)")

    # Extract specified layouts from APK / APKS / decompiled APK dir
    extract_parser = subparsers.add_parser("extract", help="Extract keyboard layout XMLs from an APK, .apks bundle, or folder")
    extract_parser.add_argument("apk_path", help="Path to .apk, .apks bundle, or unpacked APK folder")
    extract_parser.add_argument(
        "-l", "--layout", dest="layouts", action="append", default=[],
        help="Layout selector: '<lang>:<variant>', '<lang>:<variant>:<type>', variant, string_id, or @xml/... (repeatable)"
    )
    extract_parser.add_argument("--language", help="Filter/target language tag (e.g., en-US)")
    extract_parser.add_argument("--variant", help="Filter/target layout variant (e.g., qwerty, khyper_ergonomic)")
    extract_parser.add_argument(
        "--type", dest="kb_type", default="prime",
        help="Keyboard type(s) to extract: prime, symbol, digit, all, or comma-separated (default: prime)"
    )
    extract_parser.add_argument("--all-matches", action="store_true", help="Extract all matching languages/variants instead of requiring disambiguation")
    extract_parser.add_argument("--list", dest="list_only", action="store_true", help="List matching layouts without writing files")
    extract_parser.add_argument("-o", "--outdir", help="Output folder for extracted layout XMLs & values")
    extract_parser.add_argument("--decompile", action="store_true", help="Also convert extracted layouts into editable layout JSON files")
    extract_parser.add_argument("--device", default="phone", help="Device condition for XML evaluation (default: phone)")
    extract_parser.add_argument("--keyboard-mode", default="normal", help="Keyboard mode condition (default: normal)")
    extract_parser.add_argument("--number-row", action="store_true", help="Evaluate number_row=true condition")

    # Decompile compiled or extracted layout back to editable layout JSON
    decomp_parser = subparsers.add_parser("decompile", help="Convert compiled layouts, extracted APK layouts, or *_moshi.json back to layout JSON")
    decomp_parser.add_argument("input_path", help="Compiled folder, extracted folder, XML file, *_moshi.json, or APK path")
    decomp_parser.add_argument("-o", "--output", help="Output JSON file (or folder when decompiling multiple types)")
    decomp_parser.add_argument("-l", "--layout", dest="layouts", action="append", default=[], help="Layout selector when decompiling directly from an APK/folder")
    decomp_parser.add_argument("--body-layout", help="Optional override path/@layout/... for SoftKeyboardView body layout XML")
    decomp_parser.add_argument("--type", dest="kb_type", default="prime", help="Keyboard type to decompile (prime, symbol, digit, all; default: prime)")
    decomp_parser.add_argument("--variant", help="Override variant name in output JSON")
    decomp_parser.add_argument("--language", help="Override language tag in output JSON")
    decomp_parser.add_argument("--device", default="phone", help="Device condition (default: phone)")
    decomp_parser.add_argument("--keyboard-mode", default="normal", help="Keyboard mode condition (default: normal)")
    decomp_parser.add_argument("--number-row", action="store_true", help="Evaluate number_row=true condition")
    decomp_parser.add_argument("--no-secondary-symbols", action="store_true", help="Hide secondary symbol hint overlays")
    decomp_parser.add_argument("--bottom-switch", choices=["auto", "globe", "emoji", "none"], default="auto", help="Resolve dynamic bottom switch key visibility")
    decomp_parser.add_argument("--preview", action="store_true", help="Print ASCII preview of decompiled layout")

    # Patch APK (split merging + signature bypass + theme matching + signing)
    patch_parser = subparsers.add_parser("patch", help="Patch and sign a Gboard APK/.apks with a custom layout directory or layout JSON")
    patch_parser.add_argument("apk", help="Path to base.apk or base_apks.apks")
    src_group = patch_parser.add_mutually_exclusive_group(required=True)
    src_group.add_argument("--layout-dir", help="Folder containing compiled XMLs and bundled assets")
    src_group.add_argument("--layout-json", help="Layout JSON to validate and compile before patching")
    patch_parser.add_argument("--mode", choices=["swap", "add"], default="swap", help="How to add the layout: replace QWERTY ('swap') or add a new option ('add')")
    patch_parser.add_argument("--rename-package", help="Optional new package name (e.g. com.custom.inputmethod.latin) to install alongside Gboard")
    patch_parser.add_argument("--work-dir", default="./patcher_workspace", help="Working folder for unpacked/rebuilt files (default: ./patcher_workspace)")
    patch_parser.add_argument("-o", "--output", default="gboard_patched_signed.apk", help="Output APK path")

    args = parser.parse_args()

    if args.command == "init":
        tmpl = get_builtin_template(args.template)
        tmpl["name"] = args.name
        tmpl["variant"] = args.name.lower().replace(" ", "_")
        tmpl["display_name"] = args.name.replace("_", " ").title()
        out_file = args.output or f"{tmpl['variant']}.json"
        with open(out_file, "w", encoding="utf-8") as f:
            json.dump(tmpl, f, indent=2, ensure_ascii=False)
        print(f"✓ Initialized new layout template at: {out_file}")
        compiler = GboardLayoutCompiler(tmpl)
        print(compiler.render_ascii_preview())

    elif args.command == "preview":
        with open(args.layout_json, "r", encoding="utf-8") as f:
            data = json.load(f)
        compiler = GboardLayoutCompiler(data)
        print(compiler.render_ascii_preview())

    elif args.command == "validate":
        with open(args.layout_json, "r", encoding="utf-8") as f:
            data = json.load(f)
        summary, errors = validate_layout_spec(data)
        for line in summary:
            print(line)
        if errors:
            print("Validation FAILED:")
            for e in errors:
                print(f"  ✗ {e}")
            sys.exit(1)
        print("✓ Layout is valid and ready for compilation.")

    elif args.command == "compile":
        with open(args.layout_json, "r", encoding="utf-8") as f:
            data = json.load(f)
        res = compile_layout_spec_to_dir(data, args.outdir, bundle_assets=args.bundle_assets)
        compiler = res["compiler"]
        print(f"✓ Compiled {compiler.display_name} successfully into: {args.outdir}/")
        print(f"  • Layout XML:        {res['kb_path']}")
        print(f"  • Body View Layout:  {res['body_layout_path']}")
        print(f"  • KeyboardGroup XML: {res['kbg_path']}")
        print(f"  • IME XML:           {res['ime_path']}")
        print(f"  • Subtype Snippet:   {res['method_path']}")
        if args.bundle_assets:
            print(f"  • Bundled Assets:    {len(SELF_CONTAINED_ASSETS)} standalone vector/layout resources created")

    elif args.command == "export-json":
        with open(args.layout_json, "r", encoding="utf-8") as f:
            data = json.load(f)
        compiler = GboardLayoutCompiler(data)
        moshi_data = compiler.export_moshi_json()
        out_file = args.output or f"{compiler.variant}_moshi.json"
        with open(out_file, "w", encoding="utf-8") as f:
            json.dump(moshi_data, f, indent=2, ensure_ascii=False)
        print(f"✓ Exported Gboard JSON layout to: {out_file}")

    elif args.command == "list-layouts":
        with ApkResourceReader(args.apk_path) as reader:
            extractor = GboardLayoutExtractor(reader)
            catalog = extractor.discover_layouts()
        if args.language:
            nl = GboardLayoutExtractor.normalize_lang(args.language).lower()
            catalog = [r for r in catalog if r["language"].lower() == nl or r["language"].lower().startswith(nl + "-")]
        if args.variant:
            vl = args.variant.lower()
            catalog = [r for r in catalog if r["variant"].lower() == vl]
        print(f"Found {len(catalog)} keyboard layout(s) in {args.apk_path}:")
        for r in catalog:
            ktypes = ",".join(sorted(r["keyboards"].keys()))
            pdef = (r["keyboards"].get("prime") or {}).get("def", "")
            print(f"  • {r['language']}:{r['variant']}  [{r['variant_label']}]  types=({ktypes})  def={pdef}")

    elif args.command == "extract":
        eval_conds = _build_eval_conditions(args)
        selectors = list(args.layouts)
        if not selectors and not args.language and not args.variant and not args.list_only:
            extract_parser.error("Specify --layout <selector> (e.g. en-US:qwerty), --variant, --language, or --list.")
        with ApkResourceReader(args.apk_path) as reader:
            extractor = GboardLayoutExtractor(reader, eval_conds)
            if args.list_only:
                selected = extractor.discover_layouts()
                if args.language or args.variant or selectors:
                    selected = extractor.select_layouts(
                        selectors=selectors or None,
                        language=args.language,
                        variant=args.variant,
                        all_matches=True,
                    )
                print(f"Matching layouts ({len(selected)}):")
                for r in selected:
                    print(f"  • {r['language']}:{r['variant']}  [{r['variant_label']}]  ime={r['ime_xml']}")
                return
            if not args.outdir:
                extract_parser.error("-o/--outdir is required when extracting layouts.")
            selected = extractor.select_layouts(
                selectors=selectors or None,
                language=args.language,
                variant=args.variant,
                all_matches=args.all_matches,
            )
            kb_types = [t.strip() for t in args.kb_type.split(",") if t.strip()]
            manifest = extractor.extract_to_dir(selected, args.outdir, keyboard_types=kb_types)
        print(f"✓ Extracted {len(manifest['layouts'])} layout(s) ({manifest['file_count']} XML/layout files) to: {args.outdir}/")
        for item in manifest["layouts"]:
            print(f"  • {item['language']}:{item['variant']}  types={list(item['keyboards'].keys())}")
        if args.decompile:
            decompiler = GboardLayoutDecompiler(conditions=eval_conds)
            dec_dir = os.path.join(args.outdir, "decompiled")
            os.makedirs(dec_dir, exist_ok=True)
            results = decompiler.decompile(args.outdir, kb_type_filter=args.kb_type)
            for stem, spec in results:
                out_json = os.path.join(dec_dir, f"{stem}.json")
                with open(out_json, "w", encoding="utf-8") as f:
                    json.dump(spec, f, indent=2, ensure_ascii=False)
                print(f"  ✓ Decompiled -> {out_json}")

    elif args.command == "decompile":
        eval_conds = _build_eval_conditions(args)
        decompiler = GboardLayoutDecompiler(
            conditions=eval_conds,
            bottom_switch=args.bottom_switch,
            no_secondary_symbols=args.no_secondary_symbols,
        )
        results = decompiler.decompile(
            args.input_path,
            body_layout_override=args.body_layout,
            kb_type_filter=args.kb_type,
            variant_override=args.variant,
            language_override=args.language,
            layout_selectors=args.layouts or None,
        )
        if len(results) == 1:
            stem, spec = results[0]
            out_path = args.output or f"{stem}.json"
            if args.output and os.path.isdir(args.output):
                out_path = os.path.join(args.output, f"{stem}.json")
            elif os.path.dirname(out_path):
                os.makedirs(os.path.dirname(out_path), exist_ok=True)
            with open(out_path, "w", encoding="utf-8") as f:
                json.dump(spec, f, indent=2, ensure_ascii=False)
            print(f"✓ Decompiled '{spec['display_name']}' ({len(spec['rows'])} rows) -> {out_path}")
            if args.preview:
                print(GboardLayoutCompiler(spec).render_ascii_preview())
        else:
            out_dir = args.output if (args.output and not args.output.lower().endswith(".json")) else "."
            os.makedirs(out_dir, exist_ok=True)
            for stem, spec in results:
                out_path = os.path.join(out_dir, f"{stem}.json")
                with open(out_path, "w", encoding="utf-8") as f:
                    json.dump(spec, f, indent=2, ensure_ascii=False)
                print(f"✓ Decompiled '{spec['display_name']}' ({len(spec['rows'])} rows) -> {out_path}")
                if args.preview:
                    print(GboardLayoutCompiler(spec).render_ascii_preview())

    elif args.command == "patch":
        patcher = GboardPatcher(args.apk, args.output, work_dir=args.work_dir)
        if args.layout_json:
            with open(args.layout_json, "r", encoding="utf-8") as f:
                data = json.load(f)
            summary, errors = validate_layout_spec(data)
            for line in summary:
                print(line)
            if errors:
                print("Validation FAILED:")
                for e in errors:
                    print(f"  ✗ {e}")
                sys.exit(1)
            compiled_dir = Path(args.work_dir).resolve() / "compiled_layout"
            res = compile_layout_spec_to_dir(data, str(compiled_dir), bundle_assets=True)
            print(f"✓ Compiled '{res['compiler'].display_name}' into: {compiled_dir}/")
            layout_dir_path = compiled_dir
        else:
            layout_dir_path = Path(args.layout_dir)
        patcher.run(layout_dir_path, mode=args.mode, rename_package=args.rename_package)


if __name__ == "__main__":
    main()
