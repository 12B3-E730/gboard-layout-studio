#!/usr/bin/env python3
"""
glt: Gboard Layout Tool & APK Patcher

Create, validate, preview, compile, extract, decompile, and patch custom
Gboard keyboard layouts in one standalone Python script (stdlib only).

License: MIT
"""

import os
import re
import io
import sys
import copy
import html
import json
import math
import mmap
import zlib
import time
import struct
import shutil
import tempfile
import hashlib
import zipfile
import argparse
import subprocess
import unicodedata
import xml.etree.ElementTree as ET
from collections import deque
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Dict, List, Any, Optional, Tuple, Set, Sequence, Union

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
    "UNDO": "UNDO",
    "REDO": "REDO",
    "DPAD_LEFT": "DPAD_LEFT",
    "DPAD_RIGHT": "DPAD_RIGHT",
    "DPAD_UP": "DPAD_UP",
    "DPAD_DOWN": "DPAD_DOWN",
    "DPAD_CENTER": "DPAD_CENTER",
    "OPEN_EXTENSION": "OPEN_EXTENSION",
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
    "UNDO": ("UNDO", None, False),
    "REDO": ("REDO", None, False),
    "DPAD_LEFT": ("DPAD_LEFT", None, False),
    "DPAD_RIGHT": ("DPAD_RIGHT", None, False),
    "DPAD_UP": ("DPAD_UP", None, False),
    "DPAD_DOWN": ("DPAD_DOWN", None, False),
    "DPAD_CENTER": ("DPAD_CENTER", None, False),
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


_SLUG_TRANSLIT = {
    "ə": "e",
    "ß": "ss",
    "ẞ": "ss",
    "ø": "o",
    "Ø": "o",
    "ł": "l",
    "Ł": "l",
    "ð": "d",
    "Ð": "d",
    "þ": "th",
    "Þ": "th",
    "æ": "ae",
    "Æ": "ae",
    "œ": "oe",
    "Œ": "oe",
    "ŋ": "n",
    "Ŋ": "n",
    "ɬ": "l",
    "χ": "x",
    "ꝗ": "q",
    "đ": "d",
    "Đ": "d",
    "ħ": "h",
    "Ħ": "h",
    "ı": "i",
    "ʔ": "",
    "ʕ": "",
    "ɣ": "g",
    "ʃ": "sh",
    "ʒ": "zh",
    "θ": "th",
}


def sanitize_ascii_slug(raw: Any) -> str:
    """Transliterates and normalizes a string to a strict lowercase [a-z0-9_] slug."""
    text = "" if raw is None else str(raw)
    if not text:
        return "layout"
    translit = "".join(_SLUG_TRANSLIT.get(ch, ch) for ch in text)
    decomposed = unicodedata.normalize("NFD", translit)
    stripped = "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")
    slug = re.sub(r"[^a-z0-9_]+", "_", stripped.lower())
    slug = re.sub(r"_+", "_", slug).strip("_")
    return slug or "layout"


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


def _smart_upper_str(text: Any) -> str:
    """Uppercases text with ß -> ẞ while leaving Android @/? references unchanged."""
    if text is None:
        return ""
    s = str(text)
    if not s or s.startswith(("@", "?")):
        return s
    if "\u00df" in s:
        s = s.replace("\u00df", "\u1e9e")
    return s.upper()


def _uppercase_popup_item(text: Any) -> str:
    """Uppercases a popup token while preserving URLs, domain suffixes, and @/? refs."""
    if text is None:
        return ""
    s = str(text)
    if not s or s.startswith(("@", "?", "http://", "https://")) or re.fullmatch(r"\.[a-z0-9-]{2,}(?:\.[a-z0-9-]{2,})*", s):
        return s
    return _smart_upper_str(s)


def _uppercase_popup_items(items: Optional[List[Any]]) -> Optional[List[str]]:
    """Returns uppercased copies of popup tokens/labels, preserving None."""
    if items is None:
        return None
    return [_uppercase_popup_item(it) for it in items]


def _build_dynamic_key_index(rows: List[Any]) -> Tuple[Dict[str, Tuple[int, int]], Dict[str, List[Tuple[int, int]]]]:
    """Indexes layout rows by explicit key 'id' and by 'char'/'label' for target resolution."""
    id_to_coord: Dict[str, Tuple[int, int]] = {}
    char_to_coords: Dict[str, List[Tuple[int, int]]] = {}
    for r_idx, row in enumerate(rows):
        if not isinstance(row, list):
            continue
        for c_idx, key in enumerate(row):
            if not isinstance(key, dict) or key.get("spacer"):
                continue
            coord = (r_idx, c_idx)
            kid = key.get("id")
            if isinstance(kid, str) and kid.strip() and kid.strip() not in id_to_coord:
                id_to_coord[kid.strip()] = coord
            ch = key.get("char")
            if isinstance(ch, str) and ch != "":
                char_to_coords.setdefault(ch, []).append(coord)
    return id_to_coord, char_to_coords


def _resolve_dynamic_target_spec(
    spec: Any,
    rows: List[Any],
    id_to_coord: Dict[str, Tuple[int, int]],
    char_to_coords: Dict[str, List[Tuple[int, int]]],
    fallback_coord: Optional[Tuple[int, int]] = None,
) -> Tuple[Optional[str], Optional[Tuple[int, int]], Optional[str]]:
    """
    Resolves a dynamic key target reference ('row'/'col', 'target'/'key'/'id', or 'view').
    Returns (view_name, (r, c) or None, error_message_or_None).
    """
    if isinstance(spec, str):
        ref = spec
        raw_view = None
    elif isinstance(spec, dict):
        if "row" in spec and "col" in spec:
            try:
                r_i, c_i = int(spec["row"]), int(spec["col"])
            except (TypeError, ValueError):
                return None, None, f"invalid row/col ({spec.get('row')!r}, {spec.get('col')!r})"
            if r_i < 0 or r_i >= len(rows) or not isinstance(rows[r_i], list) or c_i < 0 or c_i >= len(rows[r_i]):
                return None, None, f"coordinate ({r_i}, {c_i}) out of bounds"
            return f"gl_key_{r_i}_{c_i}", (r_i, c_i), None
        ref = spec.get("target") or spec.get("key") or spec.get("id")
        raw_view = spec.get("view")
    else:
        return None, None, "target spec must be an object or string"

    if ref is not None:
        ref_s = str(ref)
        if ref_s in id_to_coord:
            r_i, c_i = id_to_coord[ref_s]
            return f"gl_key_{r_i}_{c_i}", (r_i, c_i), None
        m_rc = re.fullmatch(r"(?:@id/)?gl_key_(\d+)_(\d+)", ref_s)
        if m_rc:
            r_i, c_i = int(m_rc.group(1)), int(m_rc.group(2))
            if 0 <= r_i < len(rows) and isinstance(rows[r_i], list) and 0 <= c_i < len(rows[r_i]):
                return f"gl_key_{r_i}_{c_i}", (r_i, c_i), None
            return None, None, f"view coordinate '{ref_s}' out of bounds"
        matches = char_to_coords.get(ref_s, [])
        if len(matches) == 1:
            r_i, c_i = matches[0]
            return f"gl_key_{r_i}_{c_i}", (r_i, c_i), None
        if len(matches) > 1:
            return None, None, f"target '{ref_s}' matches {len(matches)} keys; assign a unique 'id' or use 'row'/'col'"
        return None, None, f"unknown target key '{ref_s}'"

    if isinstance(raw_view, str) and raw_view.strip():
        v_s = raw_view.strip()
        m_rc = re.fullmatch(r"(?:@id/)?gl_key_(\d+)_(\d+)", v_s)
        if m_rc:
            r_i, c_i = int(m_rc.group(1)), int(m_rc.group(2))
            if 0 <= r_i < len(rows) and isinstance(rows[r_i], list) and 0 <= c_i < len(rows[r_i]):
                return f"gl_key_{r_i}_{c_i}", (r_i, c_i), None
        if v_s in id_to_coord:
            r_i, c_i = id_to_coord[v_s]
            return f"gl_key_{r_i}_{c_i}", (r_i, c_i), None
        return v_s, None, None

    if fallback_coord is not None:
        r_i, c_i = fallback_coord
        return f"gl_key_{r_i}_{c_i}", (r_i, c_i), None

    return None, None, "needs 'target', 'id', 'row'/'col', or 'view'"


def _normalize_dynamic_override_entry(
    raw_spec: Any,
    view_name: str,
    defaults: Optional[Dict[str, Any]] = None,
) -> Tuple[Optional[Dict[str, Any]], Optional[str]]:
    """Normalizes string/list/dict dynamic key override specs into DynamicRuleEngine JSON format."""
    defs = defaults or {}
    dflt_press = defs.get("press") if "press" in defs else defs.get("char")
    dflt_spress = defs.get("shift_press") if "shift_press" in defs else defs.get("shift_char")
    dflt_label = defs.get("label")

    raw_label: Optional[str] = None
    raw_shift_press: Optional[str] = None
    raw_shift_label: Optional[str] = None
    raw_popups: Optional[List[str]] = None
    raw_shift_popups: Optional[List[str]] = None
    raw_popup_labels: Optional[List[str]] = None
    raw_shift_popup_labels: Optional[List[str]] = None

    if isinstance(raw_spec, str):
        if dflt_press is not None:
            raw_press = str(dflt_press)
            raw_label = raw_spec
        else:
            raw_press = raw_spec
            raw_label = raw_spec
        if dflt_spress is not None:
            raw_shift_press = str(dflt_spress)
    elif isinstance(raw_spec, list):
        raw_press = "" if dflt_press is None else str(dflt_press)
        if dflt_label is not None:
            raw_label = str(dflt_label)
        if dflt_spress is not None:
            raw_shift_press = str(dflt_spress)
        raw_popups = [str(p) for p in raw_spec]
    elif isinstance(raw_spec, dict):
        if "press" in raw_spec and raw_spec["press"] is not None:
            raw_press = str(raw_spec["press"])
        elif "char" in raw_spec and raw_spec["char"] is not None:
            raw_press = str(raw_spec["char"])
        elif dflt_press is not None:
            raw_press = str(dflt_press)
        else:
            raw_press = ""

        if "label" in raw_spec and raw_spec["label"] is not None:
            raw_label = str(raw_spec["label"])
        elif dflt_label is not None:
            raw_label = str(dflt_label)

        if "shift_press" in raw_spec and raw_spec["shift_press"] is not None:
            raw_shift_press = str(raw_spec["shift_press"])
        elif "shift_char" in raw_spec and raw_spec["shift_char"] is not None:
            raw_shift_press = str(raw_spec["shift_char"])
        elif dflt_spress is not None:
            raw_shift_press = str(dflt_spress)

        if "shift_label" in raw_spec and raw_spec["shift_label"] is not None:
            raw_shift_label = str(raw_spec["shift_label"])

        pop_val = raw_spec.get("popups") if "popups" in raw_spec else raw_spec.get("popup")
        if pop_val is not None:
            if isinstance(pop_val, list):
                raw_popups = [str(p) for p in pop_val]
            elif isinstance(pop_val, str):
                raw_popups = [pop_val]
            else:
                return None, "'popup'/'popups' must be a list of strings"

        spop_val = raw_spec.get("shift_popups") if "shift_popups" in raw_spec else raw_spec.get("shift_popup")
        if spop_val is not None:
            if isinstance(spop_val, list):
                raw_shift_popups = [str(p) for p in spop_val]
            elif isinstance(spop_val, str):
                raw_shift_popups = [spop_val]
            else:
                return None, "'shift_popup'/'shift_popups' must be a list of strings"

        if "popup_labels" in raw_spec and raw_spec["popup_labels"] is not None:
            if not isinstance(raw_spec["popup_labels"], list):
                return None, "'popup_labels' must be a list of strings"
            raw_popup_labels = [str(p) for p in raw_spec["popup_labels"]]

        if "shift_popup_labels" in raw_spec and raw_spec["shift_popup_labels"] is not None:
            if not isinstance(raw_spec["shift_popup_labels"], list):
                return None, "'shift_popup_labels' must be a list of strings"
            raw_shift_popup_labels = [str(p) for p in raw_spec["shift_popup_labels"]]
    else:
        return None, "override must be an object, string, or list of popups"

    clean_press, auto_lbl = _split_diacritic_char_and_label(raw_press, raw_label)
    vis_lbl = auto_lbl if auto_lbl is not None else (raw_label if raw_label is not None else clean_press)

    entry: Dict[str, Any] = {
        "view": view_name,
        "press": clean_press,
    }
    if isinstance(raw_spec, dict) and raw_spec.get("replace_prefix"):
        entry["replace_prefix"] = True
    if vis_lbl and (vis_lbl != clean_press or raw_label is not None):
        entry["label"] = vis_lbl

    if raw_shift_press is not None:
        clean_spress, auto_slbl_from_sp = _split_diacritic_char_and_label(raw_shift_press, raw_shift_label)
    else:
        clean_spress = _smart_upper_str(clean_press) if clean_press else ""
        auto_slbl_from_sp = None

    if raw_shift_label is not None:
        vis_slbl = raw_shift_label
    elif raw_shift_press is not None and raw_label is None:
        vis_slbl = auto_slbl_from_sp if auto_slbl_from_sp is not None else clean_spress
    elif vis_lbl:
        vis_slbl = _smart_upper_str(vis_lbl) or clean_spress
    else:
        vis_slbl = clean_spress

    if clean_spress != "" or raw_shift_press is not None:
        entry["shift_press"] = clean_spress
    if vis_slbl and (vis_slbl != clean_spress or raw_shift_label is not None):
        entry["shift_label"] = vis_slbl

    if raw_popups:
        p_data, p_lbls, p_has_custom = _split_diacritic_popups(raw_popups, raw_popup_labels)
        entry["popups"] = p_data
        if p_has_custom or raw_popup_labels is not None:
            entry["popup_labels"] = p_lbls
        if raw_shift_popups is not None:
            sp_data, sp_lbls, sp_has_custom = _split_diacritic_popups(raw_shift_popups, raw_shift_popup_labels)
            entry["shift_popups"] = sp_data
            if sp_has_custom or raw_shift_popup_labels is not None:
                entry["shift_popup_labels"] = sp_lbls
        else:
            entry["shift_popups"] = _uppercase_popup_items(p_data) or []
            if p_has_custom or raw_popup_labels is not None:
                entry["shift_popup_labels"] = _uppercase_popup_items(p_lbls) or []
    elif raw_shift_popups is not None:
        sp_data, sp_lbls, sp_has_custom = _split_diacritic_popups(raw_shift_popups, raw_shift_popup_labels)
        entry["shift_popups"] = sp_data
        if sp_has_custom or raw_shift_popup_labels is not None:
            entry["shift_popup_labels"] = sp_lbls

    return entry, None


def _uppercase_dynamic_entry(entry: Dict[str, Any]) -> Dict[str, Any]:
    """Produces an uppercased variant of an already-normalized dynamic key override entry."""
    up: Dict[str, Any] = {
        "view": entry["view"],
        "press": _smart_upper_str(entry.get("press", "")),
    }
    if "label" in entry:
        up["label"] = _smart_upper_str(entry["label"])
    if "shift_press" in entry:
        up["shift_press"] = _smart_upper_str(entry["shift_press"])
    if "shift_label" in entry:
        up["shift_label"] = _smart_upper_str(entry["shift_label"])
    if entry.get("popups"):
        up["popups"] = _uppercase_popup_items(entry["popups"]) or []
    if entry.get("popup_labels"):
        up["popup_labels"] = _uppercase_popup_items(entry["popup_labels"]) or []
    if entry.get("shift_popups"):
        up["shift_popups"] = _uppercase_popup_items(entry["shift_popups"]) or []
    if entry.get("shift_popup_labels"):
        up["shift_popup_labels"] = _uppercase_popup_items(entry["shift_popup_labels"]) or []
    if entry.get("replace_prefix"):
        up["replace_prefix"] = True
    return up


def _extract_dynamic_rules_and_targets(
    spec: Dict[str, Any],
    rows: List[Any],
) -> Tuple[Optional[Dict[str, Any]], Set[Tuple[int, int]], Set[Tuple[int, int]], Set[Tuple[int, int]], List[str]]:
    """
    Collects, normalizes, and validates both top-level 'dynamic_rules' and inline key 'dynamic' specs.
    Returns (dynamic_rules_json, target_coords, popup_coords, multi_popup_coords, errors).
    """
    errors: List[str] = []
    seen_ids: Dict[str, Tuple[int, int]] = {}
    for r_idx, row in enumerate(rows):
        if not isinstance(row, list):
            continue
        for c_idx, key in enumerate(row):
            if not isinstance(key, dict):
                continue
            kid = key.get("id")
            if kid is not None:
                if not isinstance(kid, str) or not kid.strip():
                    errors.append(f"Row {r_idx + 1} Key {c_idx + 1}: 'id' must be a non-empty string.")
                else:
                    ks = kid.strip()
                    if ks in seen_ids:
                        pr, pc = seen_ids[ks]
                        errors.append(f"Duplicate key id '{ks}' at Row {r_idx + 1} Key {c_idx + 1} (already at Row {pr + 1} Key {pc + 1}).")
                    else:
                        seen_ids[ks] = (r_idx, c_idx)
            if key.get("spacer") and (key.get("dynamic") is not None or key.get("mode_toggle") or key.get("mode_set")):
                errors.append(f"Spacer key at Row {r_idx + 1} Key {c_idx + 1} cannot define 'dynamic' or 'mode_toggle'.")

    id_to_coord, char_to_coords = _build_dynamic_key_index(rows)
    target_coords: Set[Tuple[int, int]] = set()
    popup_coords: Set[Tuple[int, int]] = set()
    multi_popup_coords: Set[Tuple[int, int]] = set()
    collected_specs: List[Tuple[Optional[int], str, str, bool, List[Dict[str, Any]], int]] = []
    rule_seq = 0

    def _record_entry_coords(entry: Dict[str, Any], coord: Optional[Tuple[int, int]]) -> None:
        nonlocal target_coords, popup_coords, multi_popup_coords
        rc = coord
        if rc is None:
            m_rc = re.fullmatch(r"gl_key_(\d+)_(\d+)", entry.get("view", ""))
            if m_rc:
                rc = (int(m_rc.group(1)), int(m_rc.group(2)))
        if rc is not None:
            target_coords.add(rc)
            p_cnt = max(len(entry.get("popups") or []), len(entry.get("shift_popups") or []))
            if p_cnt > 0:
                popup_coords.add(rc)
            if p_cnt >= 2:
                multi_popup_coords.add(rc)

    def _add_expanded_rule(
        when_modes_raw: Any,
        suffixes_raw: Any,
        explicit_pri: Any,
        auto_case: bool,
        norm_keys: List[Dict[str, Any]],
    ) -> None:
        nonlocal rule_seq
        if not norm_keys:
            return
        w_list = [str(m) for m in when_modes_raw] if isinstance(when_modes_raw, (list, tuple)) else [str(when_modes_raw or "")]
        s_list = [str(s) for s in suffixes_raw] if isinstance(suffixes_raw, (list, tuple)) else [str(suffixes_raw or "")]
        pri_i: Optional[int] = None
        if explicit_pri is not None:
            try:
                pri_i = int(explicit_pri)
            except (TypeError, ValueError):
                errors.append(f"Rule priority must be an integer, got {explicit_pri!r}.")
        for wm in w_list:
            for suf in s_list:
                collected_specs.append((pri_i, wm, suf, auto_case, norm_keys, rule_seq))
                rule_seq += 1

    def _parse_rule_object(
        rule: Any,
        ctx_label: str,
        fallback_coord: Optional[Tuple[int, int]] = None,
        defaults: Optional[Dict[str, Any]] = None,
        forced_mode: Optional[str] = None,
    ) -> None:
        if not isinstance(rule, dict):
            errors.append(f"{ctx_label} must be an object.")
            return
        defs = defaults or {}
        wm = forced_mode if forced_mode is not None else (
            rule.get("when_mode") if "when_mode" in rule else rule.get("mode", defs.get("when_mode", ""))
        )
        suf = (
            rule["suffix"]
            if "suffix" in rule
            else rule.get("context_ends_with", rule.get("after_text", ""))
        )
        pri = rule.get("priority", defs.get("priority"))
        auto_case = bool(rule.get("auto_case", defs.get("auto_case", False)))
        norm_keys: List[Dict[str, Any]] = []

        targets_list = rule.get("keys") if rule.get("keys") is not None else rule.get("set_keys")
        targets_map = rule.get("set")
        if targets_list is not None:
            if not isinstance(targets_list, list) or not targets_list:
                errors.append(f"{ctx_label} has empty or invalid 'keys' list.")
                return
            for k_idx, kspec in enumerate(targets_list):
                if not isinstance(kspec, dict):
                    errors.append(f"{ctx_label}.keys[{k_idx}] must be an object.")
                    continue
                vname, coord, err = _resolve_dynamic_target_spec(kspec, rows, id_to_coord, char_to_coords, fallback_coord=fallback_coord)
                if err or not vname:
                    errors.append(f"{ctx_label}.keys[{k_idx}] {err or 'invalid target'}.")
                    continue
                entry, o_err = _normalize_dynamic_override_entry(kspec, vname, defs)
                if o_err or entry is None:
                    errors.append(f"{ctx_label}.keys[{k_idx}] {o_err}.")
                    continue
                _record_entry_coords(entry, coord)
                norm_keys.append(entry)
        elif targets_map is not None:
            if not isinstance(targets_map, dict) or not targets_map:
                errors.append(f"{ctx_label}.set must be a non-empty object mapping target -> override.")
                return
            for tref, tspec in targets_map.items():
                vname, coord, err = _resolve_dynamic_target_spec(str(tref), rows, id_to_coord, char_to_coords)
                if err or not vname:
                    errors.append(f"{ctx_label}.set['{tref}'] {err or 'invalid target'}.")
                    continue
                entry, o_err = _normalize_dynamic_override_entry(tspec, vname, defs)
                if o_err or entry is None:
                    errors.append(f"{ctx_label}.set['{tref}'] {o_err}.")
                    continue
                _record_entry_coords(entry, coord)
                norm_keys.append(entry)
        else:
            vname, coord, err = _resolve_dynamic_target_spec(rule, rows, id_to_coord, char_to_coords, fallback_coord=fallback_coord)
            if err or not vname:
                errors.append(f"{ctx_label} has no 'keys'/'set' and {err or 'missing target'}.")
                return
            entry, o_err = _normalize_dynamic_override_entry(rule, vname, defs)
            if o_err or entry is None:
                errors.append(f"{ctx_label} {o_err}.")
                return
            _record_entry_coords(entry, coord)
            norm_keys.append(entry)

        _add_expanded_rule(wm, suf, pri, auto_case, norm_keys)

    def _parse_key_target_map(
        tmap: Dict[str, Any],
        ctx_label: str,
        when_mode: Any,
        suffix: Any,
        explicit_pri: Any,
        auto_case: bool,
        defs: Dict[str, Any],
    ) -> None:
        norm_keys: List[Dict[str, Any]] = []
        for tref, tspec in tmap.items():
            vname, coord, err = _resolve_dynamic_target_spec(str(tref), rows, id_to_coord, char_to_coords)
            if err or not vname:
                errors.append(f"{ctx_label}['{tref}'] {err or 'invalid target'}.")
                continue
            entry, o_err = _normalize_dynamic_override_entry(tspec, vname, defs)
            if o_err or entry is None:
                errors.append(f"{ctx_label}['{tref}'] {o_err}.")
                continue
            _record_entry_coords(entry, coord)
            norm_keys.append(entry)
        _add_expanded_rule(when_mode, suffix, explicit_pri, auto_case, norm_keys)

    # 1. Top-level dynamic_rules (legacy + ergonomic 'modes'/'after'/'auto_case')
    raw_dyn = spec.get("dynamic_rules")
    top_defaults: Dict[str, Any] = {}
    if raw_dyn is not None:
        if not isinstance(raw_dyn, dict):
            errors.append("'dynamic_rules' must be an object.")
        else:
            top_defaults = {
                k: raw_dyn[k]
                for k in ("press", "char", "shift_press", "shift_char", "label", "auto_case", "priority")
                if k in raw_dyn
            }
            if "rules" in raw_dyn and raw_dyn["rules"] is not None:
                if not isinstance(raw_dyn["rules"], list):
                    errors.append("'dynamic_rules.rules' must be a list.")
                else:
                    for idx, rule in enumerate(raw_dyn["rules"]):
                        _parse_rule_object(rule, f"dynamic_rules.rules[{idx}]", defaults=top_defaults)
            if "modes" in raw_dyn and raw_dyn["modes"] is not None:
                if not isinstance(raw_dyn["modes"], dict):
                    errors.append("'dynamic_rules.modes' must be an object.")
                else:
                    for m_name, m_spec in raw_dyn["modes"].items():
                        if isinstance(m_spec, list):
                            _parse_rule_object(
                                {"when_mode": m_name, "keys": m_spec},
                                f"dynamic_rules.modes['{m_name}']",
                                defaults=top_defaults,
                            )
                        elif isinstance(m_spec, dict):
                            if any(k in m_spec for k in ("keys", "set_keys", "set", "rules", "after", "suffixes")) and str(m_spec_k := next((k for k in ("keys", "set_keys", "set", "rules", "after", "suffixes") if k in m_spec), "")) not in (set(id_to_coord) | set(char_to_coords)):
                                sub_defs = {
                                    **top_defaults,
                                    **{k: m_spec[k] for k in ("press", "char", "shift_press", "shift_char", "label", "auto_case", "priority") if k in m_spec},
                                }
                                if "keys" in m_spec or "set_keys" in m_spec or "set" in m_spec:
                                    _parse_rule_object(m_spec, f"dynamic_rules.modes['{m_name}']", defaults=sub_defs, forced_mode=str(m_name))
                                for suf_k in ("after", "suffixes"):
                                    if isinstance(m_spec.get(suf_k), dict):
                                        for s_val, s_tgt in m_spec[suf_k].items():
                                            if isinstance(s_tgt, list):
                                                _parse_rule_object({"when_mode": m_name, "suffix": s_val, "keys": s_tgt}, f"dynamic_rules.modes['{m_name}'].{suf_k}['{s_val}']", defaults=sub_defs)
                                            elif isinstance(s_tgt, dict):
                                                _parse_key_target_map(s_tgt, f"dynamic_rules.modes['{m_name}'].{suf_k}['{s_val}']", m_name, s_val, sub_defs.get("priority"), bool(sub_defs.get("auto_case", False)), sub_defs)
                                            else:
                                                errors.append(f"dynamic_rules.modes['{m_name}'].{suf_k}['{s_val}'] must map target -> override or be a keys list.")
                                if isinstance(m_spec.get("rules"), list):
                                    for r_i, sub_r in enumerate(m_spec["rules"]):
                                        _parse_rule_object(sub_r, f"dynamic_rules.modes['{m_name}'].rules[{r_i}]", defaults=sub_defs, forced_mode=str(m_name))
                            else:
                                _parse_key_target_map(
                                    m_spec,
                                    f"dynamic_rules.modes['{m_name}']",
                                    str(m_name),
                                    "",
                                    top_defaults.get("priority"),
                                    bool(top_defaults.get("auto_case", False)),
                                    top_defaults,
                                )
                        else:
                            errors.append(f"dynamic_rules.modes['{m_name}'] must be an object or keys list.")
            if "after" in raw_dyn and raw_dyn["after"] is not None:
                if not isinstance(raw_dyn["after"], dict):
                    errors.append("'dynamic_rules.after' must be an object.")
                else:
                    for s_val, s_tgt in raw_dyn["after"].items():
                        if isinstance(s_tgt, list):
                            _parse_rule_object({"suffix": s_val, "keys": s_tgt}, f"dynamic_rules.after['{s_val}']", defaults=top_defaults)
                        elif isinstance(s_tgt, dict):
                            _parse_key_target_map(
                                s_tgt,
                                f"dynamic_rules.after['{s_val}']",
                                "",
                                str(s_val),
                                top_defaults.get("priority"),
                                bool(top_defaults.get("auto_case", False)),
                                top_defaults,
                            )
                        else:
                            errors.append(f"dynamic_rules.after['{s_val}'] must map target -> override or be a keys list.")
            if "patterns" in raw_dyn and raw_dyn["patterns"] is not None:
                if not isinstance(raw_dyn["patterns"], list):
                    errors.append("'dynamic_rules.patterns' must be a list.")
                else:
                    for p_idx, pat in enumerate(raw_dyn["patterns"]):
                        p_ctx = f"dynamic_rules.patterns[{p_idx}]"
                        if not isinstance(pat, dict):
                            errors.append(f"{p_ctx} must be an object.")
                            continue
                        p_type = str(pat.get("type", "")).strip().lower()
                        p_mode = pat.get("when_mode") if "when_mode" in pat else pat.get("mode", top_defaults.get("when_mode", ""))
                        p_pri = pat.get("priority", top_defaults.get("priority"))
                        if p_type == "append":
                            triggers = pat.get("triggers")
                            append_val = pat.get("append")
                            target_override = pat.get("target")
                            match_case = bool(pat.get("match_case", True))
                            if not isinstance(triggers, list) or not triggers:
                                errors.append(f"{p_ctx}.triggers must be a non-empty list.")
                                continue
                            if not isinstance(append_val, str) or append_val == "":
                                errors.append(f"{p_ctx}.append must be a non-empty string.")
                                continue
                            if target_override is not None and not isinstance(target_override, str):
                                errors.append(f"{p_ctx}.target must be a string.")
                                continue
                            target_str = (target_override or "").strip()
                            for t_idx, raw_t in enumerate(triggers):
                                if not isinstance(raw_t, str) or raw_t == "":
                                    errors.append(f"{p_ctx}.triggers[{t_idx}] must be a non-empty string.")
                                    continue
                                tgt_ref = target_str if target_str else raw_t
                                vname, coord, err = _resolve_dynamic_target_spec(
                                    tgt_ref, rows, id_to_coord, char_to_coords
                                )
                                if err or not vname:
                                    errors.append(f"{p_ctx}.triggers[{t_idx}] {err or 'invalid target'}.")
                                    continue
                                out_tok = raw_t + append_val
                                entry, o_err = _normalize_dynamic_override_entry(
                                    {
                                        "press": out_tok,
                                        "label": out_tok,
                                        "replace_prefix": True,
                                    },
                                    vname,
                                    top_defaults,
                                )
                                if o_err or entry is None:
                                    errors.append(f"{p_ctx}.triggers[{t_idx}] {o_err}.")
                                    continue
                                _record_entry_coords(entry, coord)
                                _add_expanded_rule(p_mode, raw_t, p_pri, False, [entry])
                                if match_case:
                                    up_t = _smart_upper_str(raw_t)
                                    if up_t != raw_t:
                                        up_out = up_t + _smart_upper_str(append_val)
                                        up_entry, uo_err = _normalize_dynamic_override_entry(
                                            {
                                                "press": up_out,
                                                "label": up_out,
                                                "replace_prefix": True,
                                            },
                                            vname,
                                            top_defaults,
                                        )
                                        if uo_err or up_entry is None:
                                            errors.append(f"{p_ctx}.triggers[{t_idx}] {uo_err}.")
                                            continue
                                        _record_entry_coords(up_entry, coord)
                                        _add_expanded_rule(p_mode, up_t, p_pri, False, [up_entry])
                        elif p_type in ("charmap", "char_map"):
                            from_list = pat.get("from")
                            to_list = pat.get("to")
                            if (
                                not isinstance(from_list, list)
                                or not isinstance(to_list, list)
                                or not from_list
                                or len(from_list) != len(to_list)
                            ):
                                errors.append(f"{p_ctx} requires non-empty equal-length 'from' and 'to' lists.")
                                continue
                            raw_suffix = pat.get("suffix", pat.get("context_ends_with", pat.get("after_text", "")))
                            raw_suffixes = pat.get("suffixes")
                            if raw_suffixes is not None and not isinstance(raw_suffixes, list):
                                errors.append(f"{p_ctx}.suffixes must be a list.")
                                continue
                            replace_prefix = bool(pat.get("replace_prefix", False))
                            auto_case = bool(pat.get("auto_case", True))
                            mode_list = (
                                [str(m) for m in p_mode]
                                if isinstance(p_mode, (list, tuple))
                                else [str(p_mode or "")]
                            )
                            suf_candidates: List[str] = []
                            if raw_suffixes:
                                if raw_suffix is not None and str(raw_suffix) != "":
                                    suf_candidates.append(str(raw_suffix))
                                suf_candidates.extend(str(s) for s in raw_suffixes)
                            else:
                                suf_candidates.append(str(raw_suffix or ""))
                            pairs: List[Tuple[str, str]] = []
                            seen_pairs: Set[Tuple[str, str]] = set()
                            for m_str in mode_list:
                                for s_str in suf_candidates:
                                    pair = (m_str, s_str)
                                    if pair not in seen_pairs:
                                        seen_pairs.add(pair)
                                        pairs.append(pair)
                            resolved_items: List[Tuple[str, Optional[Tuple[int, int]], str]] = []
                            pair_err = False
                            for i_ch, (src_ch, dst_ch) in enumerate(zip(from_list, to_list)):
                                if not isinstance(src_ch, str) or src_ch == "":
                                    errors.append(f"{p_ctx}.from[{i_ch}] must be a non-empty string.")
                                    pair_err = True
                                    continue
                                if not isinstance(dst_ch, str):
                                    errors.append(f"{p_ctx}.to[{i_ch}] must be a string.")
                                    pair_err = True
                                    continue
                                vname, coord, err = _resolve_dynamic_target_spec(
                                    src_ch, rows, id_to_coord, char_to_coords
                                )
                                if err or not vname:
                                    errors.append(f"{p_ctx}.from[{i_ch}] {err or 'invalid target'}.")
                                    pair_err = True
                                    continue
                                resolved_items.append((vname, coord, dst_ch))
                            if pair_err or not resolved_items:
                                continue
                            for m_str, s_str in pairs:
                                norm_keys: List[Dict[str, Any]] = []
                                for vname, coord, dst_ch in resolved_items:
                                    ov: Dict[str, Any] = {
                                        "press": dst_ch,
                                        "label": dst_ch,
                                    }
                                    if replace_prefix:
                                        ov["replace_prefix"] = True
                                    if auto_case:
                                        ov["shift_press"] = _smart_upper_str(dst_ch)
                                        ov["shift_label"] = _smart_upper_str(dst_ch)
                                    entry, o_err = _normalize_dynamic_override_entry(ov, vname, top_defaults)
                                    if o_err or entry is None:
                                        errors.append(f"{p_ctx} {o_err}.")
                                        continue
                                    _record_entry_coords(entry, coord)
                                    norm_keys.append(entry)
                                _add_expanded_rule(m_str, s_str, p_pri, auto_case, norm_keys)
                        else:
                            errors.append(f"{p_ctx} has unsupported pattern type {p_type!r} (expected 'append' or 'charmap').")

    # 2. Inline key 'dynamic' definitions on rows
    for r_idx, row in enumerate(rows):
        if not isinstance(row, list):
            continue
        for c_idx, key in enumerate(row):
            if not isinstance(key, dict) or key.get("spacer"):
                continue
            dyn = key.get("dynamic")
            if dyn is None:
                continue
            coord = (r_idx, c_idx)
            vname = f"gl_key_{r_idx}_{c_idx}"
            k_ctx = f"Row {r_idx + 1} Key {c_idx + 1} dynamic"
            if isinstance(dyn, list):
                for idx, item in enumerate(dyn):
                    _parse_rule_object(item, f"{k_ctx}[{idx}]", fallback_coord=coord, defaults=top_defaults)
            elif isinstance(dyn, dict):
                k_defaults = {
                    **top_defaults,
                    **{k: dyn[k] for k in ("press", "char", "shift_press", "shift_char", "label", "auto_case", "priority", "when_mode", "mode") if k in dyn},
                }
                has_containers = any(k in dyn for k in ("after", "suffixes", "modes", "when_modes", "rules"))
                if has_containers:
                    for suf_key in ("after", "suffixes"):
                        if suf_key in dyn and dyn[suf_key] is not None:
                            smap = dyn[suf_key]
                            if not isinstance(smap, dict):
                                errors.append(f"{k_ctx}.{suf_key} must be an object.")
                            else:
                                wm_top = dyn.get("when_mode") if "when_mode" in dyn else dyn.get("mode", "")
                                for suf_str, ov_spec in smap.items():
                                    entry, o_err = _normalize_dynamic_override_entry(ov_spec, vname, k_defaults)
                                    if o_err or entry is None:
                                        errors.append(f"{k_ctx}.{suf_key}['{suf_str}'] {o_err}.")
                                        continue
                                    _record_entry_coords(entry, coord)
                                    _add_expanded_rule(wm_top, str(suf_str), k_defaults.get("priority"), bool(k_defaults.get("auto_case", False)), [entry])
                    for mode_key in ("modes", "when_modes"):
                        if mode_key in dyn and dyn[mode_key] is not None:
                            mmap = dyn[mode_key]
                            if not isinstance(mmap, dict):
                                errors.append(f"{k_ctx}.{mode_key} must be an object.")
                            else:
                                for m_str, ov_spec in mmap.items():
                                    if isinstance(ov_spec, dict) and any(sk in ov_spec for sk in ("after", "suffixes", "rules")):
                                        sub_defs = {
                                            **k_defaults,
                                            **{k: ov_spec[k] for k in ("press", "char", "shift_press", "shift_char", "label", "auto_case", "priority") if k in ov_spec},
                                        }
                                        if any(ok in ov_spec for ok in ("press", "char", "label", "popup", "popups", "shift_press", "shift_char", "shift_label", "shift_popup", "shift_popups")):
                                            base_entry, o_err = _normalize_dynamic_override_entry(ov_spec, vname, sub_defs)
                                            if o_err or base_entry is None:
                                                errors.append(f"{k_ctx}.{mode_key}['{m_str}'] {o_err}.")
                                            else:
                                                _record_entry_coords(base_entry, coord)
                                                _add_expanded_rule(str(m_str), ov_spec.get("suffix", ""), sub_defs.get("priority"), bool(sub_defs.get("auto_case", False)), [base_entry])
                                        for sk in ("after", "suffixes"):
                                            if isinstance(ov_spec.get(sk), dict):
                                                for suf_str, sub_ov in ov_spec[sk].items():
                                                    entry, o_err = _normalize_dynamic_override_entry(sub_ov, vname, sub_defs)
                                                    if o_err or entry is None:
                                                        errors.append(f"{k_ctx}.{mode_key}['{m_str}'].{sk}['{suf_str}'] {o_err}.")
                                                        continue
                                                    _record_entry_coords(entry, coord)
                                                    _add_expanded_rule(str(m_str), str(suf_str), sub_defs.get("priority"), bool(sub_defs.get("auto_case", False)), [entry])
                                        if isinstance(ov_spec.get("rules"), list):
                                            for idx, sub_r in enumerate(ov_spec["rules"]):
                                                _parse_rule_object(sub_r, f"{k_ctx}.{mode_key}['{m_str}'].rules[{idx}]", fallback_coord=coord, defaults=sub_defs, forced_mode=str(m_str))
                                    else:
                                        entry, o_err = _normalize_dynamic_override_entry(ov_spec, vname, k_defaults)
                                        if o_err or entry is None:
                                            errors.append(f"{k_ctx}.{mode_key}['{m_str}'] {o_err}.")
                                            continue
                                        _record_entry_coords(entry, coord)
                                        suf_val = ov_spec.get("suffix", "") if isinstance(ov_spec, dict) else ""
                                        pri_val = ov_spec.get("priority", k_defaults.get("priority")) if isinstance(ov_spec, dict) else k_defaults.get("priority")
                                        ac_val = bool(ov_spec.get("auto_case", k_defaults.get("auto_case", False))) if isinstance(ov_spec, dict) else bool(k_defaults.get("auto_case", False))
                                        _add_expanded_rule(str(m_str), suf_val, pri_val, ac_val, [entry])
                    if "rules" in dyn and dyn["rules"] is not None:
                        if not isinstance(dyn["rules"], list):
                            errors.append(f"{k_ctx}.rules must be a list.")
                        else:
                            for idx, sub_r in enumerate(dyn["rules"]):
                                _parse_rule_object(sub_r, f"{k_ctx}.rules[{idx}]", fallback_coord=coord, defaults=k_defaults)
                else:
                    _parse_rule_object(dyn, k_ctx, fallback_coord=coord, defaults=top_defaults)
            else:
                errors.append(f"{k_ctx} must be an object or list of rule objects.")

    if not collected_specs:
        return None, target_coords, popup_coords, multi_popup_coords, errors

    # Expand auto_case suffixes without clobbering explicit uppercase rules
    explicit_views_by_key: Dict[Tuple[str, str], Set[str]] = {}
    for _, wm, suf, _, norm_keys, _ in collected_specs:
        explicit_views_by_key.setdefault((wm, suf), set()).update(e["view"] for e in norm_keys)

    expanded_specs = list(collected_specs)
    for pri_i, wm, suf, auto_case, norm_keys, seq in collected_specs:
        if auto_case and suf:
            u_suf = _smart_upper_str(suf)
            if u_suf != suf:
                already = explicit_views_by_key.get((wm, u_suf), set())
                up_keys = [_uppercase_dynamic_entry(e) for e in norm_keys if e["view"] not in already]
                if up_keys:
                    for e in up_keys:
                        _record_entry_coords(e, None)
                    expanded_specs.append((pri_i, wm, u_suf, False, up_keys, rule_seq))
                    rule_seq += 1

    norm_rules: List[Tuple[Tuple[int, int, int], Dict[str, Any]]] = []
    for pri_i, wm, suf, _, norm_keys, idx in expanded_specs:
        sort_key = (
            pri_i if pri_i is not None else (len(suf) + (1000 if wm else 0)),
            1 if wm else 0,
            -idx,
        )
        norm_rules.append((sort_key, {
            "when_mode": wm,
            "suffix": suf,
            "keys": norm_keys,
        }))

    norm_rules.sort(key=lambda pair: pair[0], reverse=True)
    dyn_opts = raw_dyn if isinstance(raw_dyn, dict) else {}
    config_json = {
        "variant": spec.get("variant", "custom_layout"),
        "reset_on_space": bool(dyn_opts.get("reset_on_space", True)),
        "reset_on_enter": bool(dyn_opts.get("reset_on_enter", True)),
        "clear_mode_on_type": bool(dyn_opts.get("clear_mode_on_type", True)),
        "rules": [r for _, r in norm_rules],
    }
    return config_json, target_coords, popup_coords, multi_popup_coords, errors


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
        self.variant = layout_spec.get("variant", sanitize_ascii_slug(self.name))
        self.source_variant = layout_spec.get("source_variant", None)
        self.display_name = layout_spec.get("display_name", self.name.replace("_", " ").title())
        self.suppress_autocorrect = bool(layout_spec.get("suppress_autocorrect", False))
        self.suppress_suggestions = bool(layout_spec.get("suppress_suggestions", False))
        raw_offset = layout_spec.get("font_baseline_offset", 0.0)
        self.font_baseline_offset = 0.0 if raw_offset is None else float(raw_offset)
        raw_group_tag = layout_spec.get("group_tag")
        self.group_tag = raw_group_tag.strip() if isinstance(raw_group_tag, str) and raw_group_tag.strip() else None
        self.ime_class = layout_spec.get("ime_class", None)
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
        self.motion_event_handlers = list(layout_spec.get("motion_event_handlers", []) or [])
        self.override_motion_handlers = bool(layout_spec.get("override_motion_handlers", False))
        self.slide_sensitivity = layout_spec.get("slide_sensitivity", None)
        self.multi_touch = layout_spec.get("multi_touch", None)
        self.popup_timing = layout_spec.get("popup_timing", None)
        self.alt_pages = layout_spec.get("alt_pages", {})
        self.rows = [
            [dict(k) for k in row] if isinstance(row, list) else row
            for row in layout_spec.get("rows", [])
        ]
        self.conditions = layout_spec.get("conditions", [])
        self.dynamic_rules_json: Optional[Dict[str, Any]] = None
        self._prepare_dynamic_rules()

    def _prepare_dynamic_rules(self) -> None:
        """Prepare dynamic_rules JSON config and mark targeted keys and mode_toggle keys."""
        import copy
        config_json, target_coords, popup_coords, multi_popup_coords, errors = _extract_dynamic_rules_and_targets(
            self.spec, self.rows
        )
        if errors and (self.spec.get("dynamic_rules") is not None or any(isinstance(k, dict) and k.get("dynamic") is not None for row in self.rows if isinstance(row, list) for k in row)):
            raise ValueError("; ".join(errors))

        has_mode_toggle = any(
            isinstance(key, dict) and (key.get("mode_toggle") or key.get("mode_set"))
            for row in self.rows
            if isinstance(row, list)
            for key in row
        )
        if config_json is not None or has_mode_toggle:
            if "keyboard_class" not in self.spec:
                self.keyboard_class = "com.custom.gboard.CustomDynamicPrimeKeyboard"
            if config_json is not None:
                config_json["variant"] = self.variant
            self.dynamic_rules_json = config_json

        for r_idx, row in enumerate(self.rows):
            if not isinstance(row, list):
                continue
            for c_idx, key in enumerate(row):
                if not isinstance(key, dict):
                    continue
                if key.get("mode_toggle") or key.get("mode_set"):
                    m_name = str(key.get("mode_toggle") or key.get("mode_set"))
                    if not key.get("label") and not key.get("char"):
                        key["label"] = m_name
                    elif not key.get("label"):
                        key["label"] = str(key.get("char"))
                    key["char"] = ""
                    key["keycode"] = "PLAIN_TEXT"
                    key["intention"] = "COMMIT"
                    key["dynamic_trigger"] = f"@gl_mode:{m_name}"
                    key["dynamic_target"] = True
                if (r_idx, c_idx) in target_coords:
                    key["dynamic_target"] = True
                    if (r_idx, c_idx) in multi_popup_coords:
                        key["dynamic_multi_popups"] = True
                    if (r_idx, c_idx) in popup_coords and not key.get("popup") and not key.get("long_press"):
                        seed = key.get("char") or key.get("label") or " "
                        key["popup"] = [str(seed)]
                    if (r_idx, c_idx) in popup_coords and "shift_char" in key and "states" in key:
                        key["states"] = copy.deepcopy(key["states"])
                        for st_k in ("SHIFT", "SHIFTED", "CAPS_LOCK", "CAPS"):
                            if isinstance(key["states"].get(st_k), dict) and not key["states"][st_k].get("popup"):
                                s_seed = key["states"][st_k].get("char") or key.get("shift_char") or str(key.get("char", " ")).upper()
                                key["states"][st_k]["popup"] = [str(s_seed)]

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
                           action_on_down: bool = False, repeatable: bool = False,
                           popup_layout: Optional[str] = None) -> str:
        """Formats a single valid Gboard <action .../> element."""
        attrs = [f'type="{self._escape_xml(action_type)}"', f'keycode="{self._escape_xml(keycode)}"']
        if data is not None:
            attrs.append(f'data="{self._escape_aapt_literal(data)}"')
        if intention:
            attrs.append(f'intention="{self._escape_xml(intention)}"')
        if popup_label is not None:
            attrs.append(f'popup_label="{self._escape_aapt_literal(popup_label)}"')
        if popup_layout:
            attrs.append(f'popup_layout="{self._escape_xml(popup_layout)}"')
        if action_on_down:
            attrs.append('action_on_down="true"')
        if repeatable:
            attrs.append('repeatable="true"')
        return f'          <action {" ".join(attrs)}/>'

    def _format_gesture_action(
        self,
        action_type: str,
        raw_value: Any,
        meta: Optional[Dict[str, Any]] = None,
        default_popup_layout: Optional[str] = None,
    ) -> str:
        """Formats a gesture action (slide_up, slide_left, long_press) using valid Gboard attributes."""
        val_str = "" if raw_value is None else str(raw_value)
        if isinstance(meta, dict) and meta:
            m_kc = str(meta.get("keycode") or "").strip()
            if m_kc and not re.fullmatch(r"-?\d+", m_kc) and m_kc in STANDARD_KEYCODES:
                m_kc = STANDARD_KEYCODES[m_kc]
            m_int = _normalize_intention_token(meta.get("intention"))
            m_lbl = meta.get("label")
            m_pop_lay = meta.get("popup_layout") or default_popup_layout
            data_val = None if (not val_str or val_str == m_kc) else val_str
            if not m_kc:
                m_kc, def_int, def_data = self._resolve_char_action(val_str)
                m_int = m_int or def_int
                data_val = def_data
            return self._format_action_tag(action_type, m_kc, data=data_val, intention=m_int, popup_label=m_lbl, popup_layout=m_pop_lay)
        if val_str in GESTURE_KEYCODE_ALIASES:
            kc, data, on_down = GESTURE_KEYCODE_ALIASES[val_str]
            return self._format_action_tag(action_type, kc, data=data, action_on_down=on_down, popup_layout=default_popup_layout)
        if val_str in STANDARD_KEYCODES:
            return self._format_action_tag(action_type, STANDARD_KEYCODES[val_str], popup_layout=default_popup_layout)
        if default_popup_layout and val_str:
            kc, def_int, def_data = self._resolve_char_action(val_str)
            _, vis_lbl = _split_diacritic_char_and_label(val_str)
            return self._format_action_tag(
                action_type, kc, data=def_data, intention=def_int,
                popup_label=vis_lbl or def_data, popup_layout=default_popup_layout,
            )
        return self._format_action_tag(action_type, "PLAIN_TEXT", data=val_str, intention="COMMIT", popup_layout=default_popup_layout)

    def _slot_used_as_real_key(self) -> set:
        used = set()
        for r_idx, row in enumerate(self.rows):
            for c_idx, key in enumerate(row):
                if not key.get("spacer"):
                    used.add((r_idx, c_idx))
        for page_rows in (self.alt_pages or {}).values():
            for r_idx, row in enumerate(page_rows):
                for c_idx, key in enumerate(row):
                    if not key.get("spacer"):
                        used.add((r_idx, c_idx))
        return used

    def compile_body_layout_xml(self) -> str:
        """
        Generates the Android SoftKeyboardView body layout XML (res/layout/gl_keyboard_body_<variant>.xml)
        matching Gboard's native row/weight/SoftKeyView hierarchy.
        """
        used_slots = self._slot_used_as_real_key()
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
            for c_idx, (key, weight) in enumerate(zip(row, row_weights)):
                if key.get("spacer") and (r_idx, c_idx) not in used_slots:
                    lines.append('      <Space')
                    lines.append('          android:layout_width="0dp"')
                    lines.append('          android:layout_height="match_parent"')
                    lines.append(f'          android:layout_weight="{weight:.2f}"/>')
                else:
                    lines.append('      <com.google.android.libraries.inputmethod.widgets.SoftKeyView')
                    lines.append(f'          android:id="@id/gl_key_{r_idx}_{c_idx}"')
                    lines.append('          android:layout_width="0dp"')
                    lines.append('          android:layout_height="match_parent"')
                    lines.append('          android:layout_margin="2dp"')
                    lines.append(f'          android:layout_weight="{weight:.2f}"')
                    if key.get("spacer"):
                        lines.append('          android:visibility="invisible"')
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

        all_popups: List[Any] = []

        def _collect_key_popups(k: Dict[str, Any]) -> None:
            for pf in ("popup", "popup_labels", "shift_popup", "shift_popup_labels", "caps_popup", "caps_popup_labels"):
                if k.get(pf):
                    all_popups.append(k[pf])
            if k.get("popup"):
                up = _uppercase_popup_items(k["popup"])
                if up:
                    all_popups.append(up)
            if k.get("popup_labels"):
                up_l = _uppercase_popup_items(k["popup_labels"])
                if up_l:
                    all_popups.append(up_l)
            for st_dict in (k.get("states") or {}).values():
                if isinstance(st_dict, dict):
                    if st_dict.get("popup"):
                        all_popups.append(st_dict["popup"])
                    if st_dict.get("popup_labels"):
                        all_popups.append(st_dict["popup_labels"])

        for row in self.rows:
            for k in row:
                _collect_key_popups(k)
        for page_rows in (self.alt_pages or {}).values():
            for row in page_rows:
                for k in row:
                    _collect_key_popups(k)
        splitter = self._pick_splitter(all_popups)

        layout_has_shift = any(
            k.get("special") == "SHIFT"
            or "shift_char" in k
            or "shift_popup" in k
            or "SHIFT" in (k.get("states") or {})
            or "SHIFTED" in (k.get("states") or {})
            for row in self.rows
            for k in row
        )

        preserve_base_handlers = ("PrimeKeyboard" in self.keyboard_class) or ("NumberMode" in self.keyboard_class)
        lines = [
            '<?xml version="1.0" encoding="utf-8"?>',
            '<framework>',
            f'  <keyboard class="{self._escape_xml(self.keyboard_class)}"{initial_states_attr}{session_states_attr}{candidate_ratio_attr}{persistent_attr}{recent_attr}>',
        ]
        if self.motion_event_handlers:
            ovr_attr = ' override="motion_event_handler"' if self.override_motion_handlers else ''
            lines.append(f'    <view type="body" layout="@layout/gl_keyboard_body_{self._escape_xml(self.variant)}"{ovr_attr}>')
            for meh in self.motion_event_handlers:
                if not isinstance(meh, dict) or not meh.get("class"):
                    continue
                m_attrs = [f'class="{self._escape_xml(meh["class"])}"']
                if meh.get("preference_key"):
                    m_attrs.append(f'preference_key="{self._escape_xml(meh["preference_key"])}"')
                if meh.get("reverse_preference") is not None:
                    m_attrs.append(f'reverse_preference="{str(meh["reverse_preference"]).lower()}"')
                lines.append(f'      <motion_event_handler {" ".join(m_attrs)}/>')
        elif self.override_motion_handlers or not preserve_base_handlers:
            lines.append(f'    <view type="body" layout="@layout/gl_keyboard_body_{self._escape_xml(self.variant)}" override="motion_event_handler">')
            lines.append('      <motion_event_handler class="com.google.android.libraries.inputmethod.motioneventhandler.BasicMotionEventHandler"/>')
        else:
            lines.append(f'    <view type="body" layout="@layout/gl_keyboard_body_{self._escape_xml(self.variant)}">')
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

        def _flick_slot_tok(raw_v: Any, gm: Optional[Dict[str, Any]]) -> str:
            if isinstance(gm, dict) and gm.get("label"):
                return str(gm["label"]).replace(" ", "\u00a0")
            if raw_v is None or raw_v == "":
                return ""
            clean_g, vis_g = _split_diacritic_char_and_label(raw_v)
            return (vis_g or clean_g).replace(" ", "\u00a0")

        def emit_char_softkey(sk_id: str, ch: str, explicit_kc: Optional[str] = None,
                              popups: Optional[List[str]] = None, gestures: Optional[Dict[str, Any]] = None,
                              data_override: Optional[str] = None, label_override: Optional[str] = None,
                              explicit_intent: Optional[str] = None, popup_labels: Optional[List[str]] = None,
                              popup_keycode: Optional[str] = None, popup_intention: Optional[str] = None,
                              force_label_tag: bool = False, force_rect_popup: bool = False,
                              gesture_meta: Optional[Dict[str, Any]] = None,
                              icon: Optional[str] = None,
                              slide_sensitivity: Optional[str] = None,
                              multi_touch: Optional[bool] = None,
                              popup_timing: Optional[str] = None,
                              flick_popup: bool = False,
                              flick_center_label: Optional[str] = None):
            clean_ch, auto_vis_lbl = _split_diacritic_char_and_label(ch, label_override)
            kc, intent, default_data = self._resolve_char_action(clean_ch, explicit_kc, explicit_intent)
            data_str = data_override if data_override is not None else (None if (icon and clean_ch == "") else default_data)
            disp_lbl = auto_vis_lbl if auto_vis_lbl is not None else clean_ch
            gmeta_map = gesture_meta if isinstance(gesture_meta, dict) else {}
            press_popup_layout = None
            if flick_popup:
                center_tok = (
                    flick_center_label
                    or (disp_lbl if disp_lbl != "" else clean_ch)
                ).replace(" ", "\u00a0")
                press_pop_lbl = " ".join([
                    center_tok,
                    _flick_slot_tok((gestures or {}).get("slide_left"), gmeta_map.get("slide_left")),
                    _flick_slot_tok((gestures or {}).get("slide_up"), gmeta_map.get("slide_up")),
                    _flick_slot_tok((gestures or {}).get("slide_right"), gmeta_map.get("slide_right")),
                    _flick_slot_tok((gestures or {}).get("slide_down"), gmeta_map.get("slide_down")),
                ])
                press_popup_layout = "@layout/gl_popup_ja_cross_placeholder"
            else:
                press_pop_lbl = (
                    clean_ch
                    if (data_override is not None and not GboardLayoutDecompiler._is_blank_display_text(clean_ch) and (label_override is None or label_override == "\xa0"))
                    else (disp_lbl if disp_lbl != "" else clean_ch)
                )
            eff_timing = popup_timing or ("ON_TOUCH" if (popups or flick_popup) else None)
            timing = f' popup_timing="{self._escape_xml(eff_timing)}"' if eff_timing else ""
            eff_ss = slide_sensitivity or self.slide_sensitivity
            ss_attr = f' slide_sensitivity="{self._escape_xml(eff_ss)}"' if eff_ss else ""
            eff_mt = multi_touch if multi_touch is not None else (False if flick_popup else self.multi_touch)
            mt_attr = f' multi_touch="{"true" if eff_mt else "false"}"' if eff_mt is not None else ""
            lines.append(f'        <softkey id="{sk_id}" layout="@layout/gl_softkey_standard"{timing}{ss_attr}{mt_attr}>')
            lines.append(self._format_action_tag(
                "PRESS", kc, data=data_str, intention=intent,
                popup_label=press_pop_lbl if (press_pop_lbl or flick_popup) else None,
                popup_layout=press_popup_layout,
            ))
            if gestures or gmeta_map:
                for action_type in VALID_ACTION_TYPES:
                    prop = action_type.lower()
                    if prop == "press":
                        continue
                    g_val = gestures.get(prop) if gestures else None
                    g_meta = gmeta_map.get(prop)
                    if g_val or g_meta:
                        def_gl = None
                        if flick_popup and prop in ("slide_up", "slide_left", "slide_right", "slide_down"):
                            def_gl = "@layout/gl_popup_ja_slideup_placeholder" if prop == "slide_up" else "@layout/gl_popup_ja_label_placeholder"
                        lines.append(self._format_gesture_action(action_type, g_val, meta=g_meta, default_popup_layout=def_gl))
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
                    popup_layout="@layout/gl_popup_rect_placeholder" if (force_rect_popup and len(p_data_items) == 1) else None,
                ))
            if icon:
                lines.append(f'          <icon location="@id/gl_softkey_icon" value="{self._escape_xml(icon)}"/>')
            if (disp_lbl != "" or force_label_tag) and not (icon and not label_override):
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
            gmeta_map = key.get("gesture_meta") if isinstance(key.get("gesture_meta"), dict) else {}
            for action_type in VALID_ACTION_TYPES:
                if action_type in seen_types:
                    continue
                prop = action_type.lower()
                gesture_val = key.get(prop) or cfg.get(prop)
                g_meta = gmeta_map.get(prop)
                if gesture_val or g_meta:
                    lines.append(self._format_gesture_action(action_type, gesture_val, meta=g_meta))
            if icon:
                lines.append(f'          <icon location="@id/gl_softkey_icon" value="{self._escape_xml(icon)}"/>')
            elif label is not None and label != "":
                lines.append(f'          <label location="@id/gl_softkey_label" value="{self._escape_aapt_literal(label)}"/>')
            lines.append('        </softkey>')

        def resolve_shifted_layer(
            key: Dict[str, Any],
            layer_spec: Dict[str, Any],
            alt_prefix: str,
            alt_char_key: str,
            alt_popup_key: str,
            alt_plbl_key: str,
            base_char: str,
            base_popups: List[Any],
            base_plbls: Optional[List[Any]],
            key_upper_popup: bool,
            fallback_layer: Optional[Tuple[Any, ...]] = None,
        ) -> Tuple[Any, ...]:
            """Resolves (ch, kc, popups, label, intent, popup_labels, popup_kc, popup_intent, data) for SHIFT/CAPS."""
            l_char = (
                key.get(alt_char_key)
                or layer_spec.get("char")
                or (fallback_layer[0] if fallback_layer is not None else None)
            )
            has_explicit_pop = (alt_popup_key in key) or ("popup" in layer_spec)
            if has_explicit_pop:
                raw_pop = layer_spec["popup"] if "popup" in layer_spec else key[alt_popup_key]
                l_popups = list(raw_pop) if raw_pop is not None else []
                l_plbls = layer_spec["popup_labels"] if "popup_labels" in layer_spec else key.get(alt_plbl_key)
            elif fallback_layer is not None and l_char == fallback_layer[0]:
                l_popups = list(fallback_layer[2]) if fallback_layer[2] else []
                l_plbls = layer_spec.get("popup_labels", fallback_layer[5])
            elif base_popups:
                should_upper = key_upper_popup and (l_char is None or l_char != base_char)
                l_popups = (_uppercase_popup_items(base_popups) or []) if should_upper else list(base_popups)
                if alt_plbl_key in key:
                    l_plbls = key[alt_plbl_key]
                elif "popup_labels" in layer_spec:
                    l_plbls = layer_spec["popup_labels"]
                elif should_upper and base_plbls is not None:
                    l_plbls = _uppercase_popup_items(base_plbls)
                else:
                    l_plbls = base_plbls
            else:
                l_popups = []
                l_plbls = None

            l_kc = layer_spec.get("keycode") or key.get(f"{alt_prefix}_keycode") or (fallback_layer[1] if fallback_layer is not None else key.get("keycode"))
            if "label" in layer_spec:
                l_lbl = layer_spec["label"]
            elif f"{alt_prefix}_label" in key:
                l_lbl = key[f"{alt_prefix}_label"]
            elif fallback_layer is not None:
                l_lbl = fallback_layer[3]
            else:
                l_lbl = key.get("label") if (l_char is None or l_char == base_char) else None
            l_intent = layer_spec.get("intention") if "intention" in layer_spec else (key.get(f"{alt_prefix}_intention") if f"{alt_prefix}_intention" in key else (fallback_layer[4] if fallback_layer is not None else key.get("intention")))
            l_pkc = layer_spec.get("popup_keycode") if "popup_keycode" in layer_spec else (fallback_layer[6] if fallback_layer is not None else key.get("popup_keycode"))
            l_pintent = layer_spec.get("popup_intention") if "popup_intention" in layer_spec else (fallback_layer[7] if fallback_layer is not None else key.get("popup_intention"))
            l_data = layer_spec.get("data") if "data" in layer_spec else (key.get(f"{alt_prefix}_data") if f"{alt_prefix}_data" in key else (fallback_layer[8] if fallback_layer is not None else None))
            return (l_char, l_kc, l_popups, l_lbl, l_intent, l_plbls, l_pkc, l_pintent, l_data)

        # 1. Generate <softkey> definitions across layers
        for r_idx, row in enumerate(self.rows):
            for c_idx, key in enumerate(row):
                special = key.get("special")
                coord = (r_idx, c_idx)

                if key.get("spacer"):
                    continue
                elif special and special in SPECIAL_KEY_CONFIGS:
                    cfg = SPECIAL_KEY_CONFIGS[special]
                    key_id = f"@id/{cfg['id_prefix']}_{r_idx}_{c_idx}"
                    for layer in ("BASE", "SHIFT", "CAPS", "ALT"):
                        state_id_maps[layer][coord] = key_id
                    emit_special_softkey(key_id, key)
                else:
                    char = key.get("char", "")
                    popups = key.get("popup", [])
                    base_plbls = key.get("popup_labels")
                    # Use Gboard's dynamic_label_layout (.label.dynamic) only for stock PUA dynamic_layout keys or explicit opt-in
                    trig = key.get("dynamic_trigger")
                    base_data = trig if trig is not None else key.get("data")
                    is_dyn_styled = bool(
                        key["dynamic_highlight"]
                        if "dynamic_highlight" in key
                        else (key.get("dynamic_samples") or (trig and not str(trig).startswith("@gl_mode:")))
                    )
                    is_dyn_target = bool(trig or key.get("dynamic_samples") or key.get("dynamic_target"))
                    force_rect = bool(key.get("dynamic_multi_popups"))
                    key_upper_popup = bool(key.get("uppercase_popup", self.spec.get("uppercase_popup", True)))
                    id_prefix = f"@id/gl_sk_dyn_{r_idx}_{c_idx}" if is_dyn_styled else f"@id/gl_sk_{r_idx}_{c_idx}"
                    base_id = id_prefix
                    state_id_maps["BASE"][coord] = base_id
                    emit_char_softkey(
                        base_id, char, key.get("keycode"), popups=popups, gestures=key,
                        data_override=base_data, label_override=key.get("label"),
                        explicit_intent=key.get("intention"),
                        popup_labels=base_plbls,
                        popup_keycode=key.get("popup_keycode"),
                        popup_intention=key.get("popup_intention"),
                        force_label_tag=is_dyn_target,
                        force_rect_popup=force_rect,
                        gesture_meta=key.get("gesture_meta"),
                        icon=key.get("icon"),
                        slide_sensitivity=key.get("slide_sensitivity"),
                        multi_touch=key.get("multi_touch"),
                        popup_timing=key.get("popup_timing"),
                        flick_popup=bool(key.get("flick_popup", False)),
                        flick_center_label=key.get("flick_center_label"),
                    )

                    explicit_states = key.get("states", {})
                    shift_spec = explicit_states.get("SHIFT") or explicit_states.get("SHIFTED") or {}
                    auto_shift_ch = char.upper() if (layout_has_shift and char.isalpha() and char.upper() != char) else None
                    has_shift_trigger = bool(
                        key.get("shift_char")
                        or shift_spec
                        or ("shift_popup" in key)
                        or ("shift_popup_labels" in key)
                        or any(k in key for k in ("shift_keycode", "shift_intention", "shift_label", "shift_data"))
                        or auto_shift_ch
                    )
                    shift_params: Optional[Tuple[Any, ...]] = None
                    if has_shift_trigger:
                        sh_ch = key.get("shift_char") or shift_spec.get("char") or auto_shift_ch or char
                        shift_params = resolve_shifted_layer(
                            {**key, "_resolved_shift_char": sh_ch},
                            shift_spec, "shift", "_resolved_shift_char", "shift_popup", "shift_popup_labels",
                            char, popups, base_plbls, key_upper_popup,
                        )
                        shift_id = f"{id_prefix}_shift"
                        state_id_maps["SHIFT"][coord] = shift_id
                        emit_char_softkey(
                            shift_id,
                            shift_params[0],
                            shift_params[1],
                            popups=shift_params[2],
                            gestures=shift_spec or key,
                            data_override=shift_params[8],
                            label_override=shift_params[3],
                            explicit_intent=shift_params[4],
                            popup_labels=shift_params[5],
                            popup_keycode=shift_params[6],
                            popup_intention=shift_params[7],
                            force_label_tag=is_dyn_target,
                            force_rect_popup=force_rect,
                            gesture_meta=key.get("gesture_meta"),
                            slide_sensitivity=key.get("slide_sensitivity"),
                            multi_touch=key.get("multi_touch"),
                            popup_timing=key.get("popup_timing"),
                            flick_popup=bool(key.get("flick_popup", False)),
                            flick_center_label=shift_params[3] or key.get("flick_center_label"),
                        )
                    else:
                        state_id_maps["SHIFT"][coord] = base_id

                    caps_spec = explicit_states.get("CAPS_LOCK") or explicit_states.get("CAPS") or {}
                    has_explicit_caps = bool(
                        caps_spec or "caps_char" in key or "caps_popup" in key or "caps_popup_labels" in key
                        or any(k in key for k in ("caps_keycode", "caps_intention", "caps_label", "caps_data"))
                    )
                    if not has_explicit_caps:
                        state_id_maps["CAPS"][coord] = state_id_maps["SHIFT"][coord]
                    else:
                        caps_params = resolve_shifted_layer(
                            key,
                            caps_spec, "caps", "caps_char", "caps_popup", "caps_popup_labels",
                            char, popups, base_plbls, key_upper_popup,
                            fallback_layer=shift_params,
                        )
                        if shift_params is not None and caps_params == shift_params:
                            state_id_maps["CAPS"][coord] = state_id_maps["SHIFT"][coord]
                        elif caps_params[0] is not None or caps_params[2] or any(k in key for k in ("caps_keycode", "caps_intention", "caps_label", "caps_data")):
                            caps_id = f"{id_prefix}_caps"
                            state_id_maps["CAPS"][coord] = caps_id
                            emit_char_softkey(
                                caps_id,
                                caps_params[0] if caps_params[0] is not None else char,
                                caps_params[1],
                                popups=caps_params[2],
                                gestures=caps_spec or key,
                                data_override=caps_params[8],
                                label_override=caps_params[3],
                                explicit_intent=caps_params[4],
                                popup_labels=caps_params[5],
                                popup_keycode=caps_params[6],
                                popup_intention=caps_params[7],
                                force_label_tag=is_dyn_target,
                                force_rect_popup=force_rect,
                                gesture_meta=key.get("gesture_meta"),
                                slide_sensitivity=key.get("slide_sensitivity"),
                                multi_touch=key.get("multi_touch"),
                                popup_timing=key.get("popup_timing"),
                                flick_popup=bool(key.get("flick_popup", False)),
                                flick_center_label=caps_params[3] or key.get("flick_center_label"),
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
                        continue
                    elif r_idx < len(self.rows) and c_idx < len(self.rows[r_idx]) and key == self.rows[r_idx][c_idx]:
                        p_map[coord] = state_id_maps["BASE"][coord]
                    elif key.get("special") and key["special"] in SPECIAL_KEY_CONFIGS:
                        cfg = SPECIAL_KEY_CONFIGS[key["special"]]
                        p_id = f"@id/{cfg['id_prefix']}_{r_idx}_{c_idx}_{p_slug}"
                        emit_special_softkey(p_id, key)
                        p_map[coord] = p_id
                    else:
                        p_trig = key.get("dynamic_trigger")
                        is_dyn_p = bool(
                            key["dynamic_highlight"]
                            if "dynamic_highlight" in key
                            else (key.get("dynamic_samples") or (p_trig and not str(p_trig).startswith("@gl_mode:")))
                        )
                        p_id = f"@id/gl_sk_dyn_{r_idx}_{c_idx}_{p_slug}" if is_dyn_p else f"@id/gl_sk_{r_idx}_{c_idx}_{p_slug}"
                        emit_char_softkey(
                            p_id, key.get("char", ""), key.get("keycode"),
                            popups=key.get("popup", []), gestures=key,
                            data_override=p_trig if p_trig is not None else key.get("data"), label_override=key.get("label"),
                            explicit_intent=key.get("intention"),
                            popup_labels=key.get("popup_labels"),
                            popup_keycode=key.get("popup_keycode"),
                            popup_intention=key.get("popup_intention"),
                            force_label_tag=bool(p_trig or key.get("dynamic_samples") or key.get("dynamic_target")),
                            gesture_meta=key.get("gesture_meta"),
                            icon=key.get("icon"),
                            slide_sensitivity=key.get("slide_sensitivity"),
                            multi_touch=key.get("multi_touch"),
                            popup_timing=key.get("popup_timing"),
                            flick_popup=bool(key.get("flick_popup", False)),
                            flick_center_label=key.get("flick_center_label"),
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
                    key_id = mapping_dict.get((r_idx, c_idx))
                    if key_id:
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
            quoted_cond = re.sub(
                r'(\b\w+)=("([^"]*)"|([^\s">]+))',
                lambda m: f'{m.group(1)}="{self._escape_xml(m.group(3) if m.group(3) is not None else m.group(4))}"',
                cond_expr,
            )
            scaling = cond.get("scaling", 1.0)
            lines.append(f'    <if {quoted_cond}>')
            safe_comment = self._escape_xml(cond_expr).replace("--", "- -")
            lines.append(f'      <!-- Overrides for {safe_comment} (scaling: {self._escape_xml(scaling)}) -->')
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
        ime_cls = (self.ime_class or "").strip() or "com.google.android.apps.inputmethod.libs.latin5.LatinIme"
        interp_attr = f' keyevent_interpreter="{self._escape_xml(self.keyevent_interpreter)}"' if self.keyevent_interpreter else ""
        lines = [
            '<?xml version="1.0" encoding="utf-8"?>',
            '<framework>',
            f'  <ime string_id="ime_{self._escape_xml(lang_tag)}_{self._escape_xml(self.variant)}"',
            f'       class="{self._escape_xml(ime_cls)}"',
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
            k.get("special") == "SHIFT"
            or "shift_char" in k
            or "shift_popup" in k
            or "SHIFT" in (k.get("states") or {})
            or "SHIFTED" in (k.get("states") or {})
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
    0x01010126: "baselineAligned",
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


_UNPACK_H = struct.Struct("<H").unpack_from
_UNPACK_I = struct.Struct("<I").unpack_from
_UNPACK_Q = struct.Struct("<Q").unpack_from
_UNPACK_HH = struct.Struct("<HH").unpack_from
_UNPACK_II = struct.Struct("<II").unpack_from
_UNPACK_HHI = struct.Struct("<HHI").unpack_from
_UNPACK_HBBI = struct.Struct("<HBBI").unpack_from
_UNPACK_IHBBI = struct.Struct("<IHBBI").unpack_from
_UNPACK_IIIHBBI = struct.Struct("<IIIHBBI").unpack_from
_UNPACK_IIHHH = struct.Struct("<IIHHH").unpack_from
_UNPACK_5H = struct.Struct("<HHHHH").unpack_from
_UNPACK_5I = struct.Struct("<IIIII").unpack_from


class _LazyStringPool:
    """On-demand decoder for Android ResStringPool chunks avoiding decoding unused strings."""
    __slots__ = ("_pool", "_plen", "_is_utf8", "_offsets", "_cache", "_cnt")

    def __init__(self, chunk: bytes, off: int = 0) -> None:
        ct, hdr_sz, csz = _UNPACK_HHI(chunk, off)
        if ct != 0x0001:
            raise ValueError(f"Expected RES_STRING_POOL_TYPE (0x0001), got 0x{ct:04x}")
        str_cnt, _style_cnt, flags, strings_start, _styles_start = _UNPACK_5I(chunk, off + 8)
        self._cnt = str_cnt
        self._is_utf8 = bool(flags & 0x0100)
        if str_cnt == 0:
            self._offsets: Tuple[int, ...] = ()
            self._pool = b""
            self._plen = 0
            self._cache: List[Optional[str]] = []
            return
        self._offsets = struct.unpack_from(f"<{str_cnt}I", chunk, off + hdr_sz)
        end = min(len(chunk), off + csz)
        self._pool = chunk[off + strings_start : end]
        self._plen = len(self._pool)
        self._cache = [None] * str_cnt

    def __len__(self) -> int:
        return self._cnt

    def __getitem__(self, idx: int) -> str:
        cached = self._cache[idx]
        if cached is not None:
            return cached
        p = self._offsets[idx]
        plen = self._plen
        pool = self._pool
        if p >= plen:
            val = ""
        elif self._is_utf8:
            p += 2 if (pool[p] & 0x80) else 1
            if p >= plen:
                val = ""
            else:
                b0 = pool[p]
                if b0 & 0x80:
                    if p + 1 >= plen:
                        val = ""
                    else:
                        blen = ((b0 & 0x7F) << 8) | pool[p + 1]
                        p += 2
                        val = pool[p : p + blen].decode("utf-8", errors="replace")
                else:
                    p += 1
                    val = pool[p : p + b0].decode("utf-8", errors="replace")
        else:
            if p + 2 > plen:
                val = ""
            else:
                clen = _UNPACK_H(pool, p)[0]
                if clen & 0x8000:
                    if p + 4 > plen:
                        val = ""
                    else:
                        clen = ((clen & 0x7FFF) << 16) | _UNPACK_H(pool, p + 2)[0]
                        p += 4
                        val = pool[p : p + clen * 2].decode("utf-16-le", errors="replace")
                else:
                    p += 2
                    val = pool[p : p + clen * 2].decode("utf-16-le", errors="replace")
        self._cache[idx] = val
        return val


def _decode_strpool_chunk(buf: bytes, off: int = 0) -> Tuple[int, int, int, int, int, int, List[str]]:
    """Decodes an Android ResStringPool_header chunk (0x0001) into header fields and decoded strings."""
    ct, hdr_sz, _csz = _UNPACK_HHI(buf, off)
    if ct != 0x0001:
        raise ValueError(f"Expected RES_STRING_POOL_TYPE (0x0001), got 0x{ct:04x}")
    str_cnt, style_cnt, flags, strings_start, styles_start = _UNPACK_5I(buf, off + 8)
    if str_cnt == 0:
        return hdr_sz, str_cnt, style_cnt, flags, strings_start, styles_start, []
    is_utf8 = bool(flags & 0x0100)
    offsets = struct.unpack_from(f"<{str_cnt}I", buf, off + hdr_sz)
    pool_base = off + strings_start
    blen_total = len(buf)
    result: List[str] = [None] * str_cnt  # type: ignore[list-item]
    unpack_h = _UNPACK_H

    if is_utf8:
        for i, rel in enumerate(offsets):
            p = pool_base + rel
            if p >= blen_total:
                result[i] = ""
                continue
            p += 2 if (buf[p] & 0x80) else 1
            if p >= blen_total:
                result[i] = ""
                continue
            b0 = buf[p]
            if b0 & 0x80:
                if p + 1 >= blen_total:
                    result[i] = ""
                    continue
                blen = ((b0 & 0x7F) << 8) | buf[p + 1]
                p += 2
            else:
                blen = b0
                p += 1
            result[i] = buf[p : p + blen].decode("utf-8", errors="replace")
    else:
        for i, rel in enumerate(offsets):
            p = pool_base + rel
            if p + 2 > blen_total:
                result[i] = ""
                continue
            clen = unpack_h(buf, p)[0]
            if clen & 0x8000:
                if p + 4 > blen_total:
                    result[i] = ""
                    continue
                clen = ((clen & 0x7FFF) << 16) | unpack_h(buf, p + 2)[0]
                p += 4
            else:
                p += 2
            result[i] = buf[p : p + clen * 2].decode("utf-16-le", errors="replace")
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
    non_zero = len(tail) - tail.count(0)
    return (0 if non_zero == 0 else 1, non_zero)


def _strip_ns(tag: str) -> str:
    return tag.split("}", 1)[1] if "}" in tag else tag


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

    def __init__(
        self,
        source_path: str,
        preloaded_virtual_entries: Optional[Dict[str, Tuple[memoryview, int, int, int]]] = None,
        preloaded_arsc_bytes: Optional[bytes] = None,
    ):
        self.source_path = os.path.abspath(source_path)
        self.mode: str = ""
        self._outer_zf: Optional[zipfile.ZipFile] = None
        self._zf: Optional[zipfile.ZipFile] = None
        self._base_apk_bytes: Optional[bytes] = None
        self._mmap_f: Optional[Any] = None
        self._mmap_obj: Optional[mmap.mmap] = None
        self._zip_raw_buf: Optional[Any] = None
        self._zip_entry_meta: Dict[str, Tuple[int, int, int]] = {}
        self._virtual_entries: Optional[Dict[str, Tuple[memoryview, int, int, int]]] = preloaded_virtual_entries
        self._preloaded_arsc_bytes: Optional[bytes] = preloaded_arsc_bytes
        self._raw_bytes_cache: Optional[Dict[str, bytes]] = {} if preloaded_virtual_entries is not None else None
        self._zip_names: Set[str] = set()
        self._dir_res_files: Dict[str, Set[str]] = {}

        # Resource tables & memoization caches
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
        self._xml_cache: Dict[str, Tuple[ET.Element, Set[Tuple[int, str]], bool]] = {}
        self._xml_list_cache: Dict[str, List[str]] = {}
        self._xml_index_built: bool = False
        self._ime_xml_candidates: List[str] = []
        self._dynreg_xml_candidates: List[str] = []
        self._normalize_id_cache: Dict[str, str] = {}
        self._resolve_target_cache: Dict[Tuple[str, Optional[str]], Optional[str]] = {}
        self._resolve_string_cache: Dict[str, Optional[str]] = {}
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
        self._zip_raw_buf = None
        if self._mmap_obj is not None:
            self._mmap_obj.close()
            self._mmap_obj = None
        if self._mmap_f is not None:
            self._mmap_f.close()
            self._mmap_f = None

    def __enter__(self) -> "ApkResourceReader":
        return self

    def __exit__(self, exc_type, exc_val, exc_tb) -> None:
        self.close()

    def _open_source(self) -> None:
        if self._virtual_entries is not None:
            self.mode = "zip"
            self._zip_names = set(self._virtual_entries.keys())
            arsc_bytes = (
                self._preloaded_arsc_bytes
                if self._preloaded_arsc_bytes is not None
                else (self._read_zip_bytes("resources.arsc") if "resources.arsc" in self._zip_names else None)
            )
            if arsc_bytes:
                self._decode_arsc(arsc_bytes)
            return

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
            self._zip_raw_buf = memoryview(self._base_apk_bytes)
        else:
            self.mode = "zip"
            self._zf = zipfile.ZipFile(self.source_path, "r")
            try:
                f = open(self.source_path, "rb")
                self._mmap_f = f
                self._mmap_obj = mmap.mmap(f.fileno(), 0, access=mmap.ACCESS_READ)
                self._zip_raw_buf = memoryview(self._mmap_obj)
            except Exception:
                self._zip_raw_buf = None

        self._zip_entry_meta = {
            zi.filename: (zi.compress_type, zi.header_offset, zi.compress_size)
            for zi in self._zf.infolist()
        }
        self._zip_names = set(self._zip_entry_meta.keys())
        arsc_bytes = self._read_zip_bytes("resources.arsc") if "resources.arsc" in self._zip_names else None
        if arsc_bytes:
            self._decode_arsc(arsc_bytes)

    def _read_zip_bytes(self, name: str) -> bytes:
        if self._raw_bytes_cache is not None:
            cached = self._raw_bytes_cache.get(name)
            if cached is not None:
                return cached
        if self._virtual_entries is not None:
            ve = self._virtual_entries.get(name)
            if ve is None:
                raise KeyError(name)
            mv, ctype, dstart, csize = ve
            cdata = mv[dstart : dstart + csize]
            res = zlib.decompress(cdata, -15) if ctype == 8 else bytes(cdata)
            if self._raw_bytes_cache is not None:
                self._raw_bytes_cache[name] = res
            return res
        buf = self._zip_raw_buf
        if buf is not None:
            meta = self._zip_entry_meta.get(name)
            if meta is not None:
                ctype, hdr_off, csize = meta
                if (ctype == 0 or ctype == 8) and buf[hdr_off : hdr_off + 4] == b"PK\x03\x04":
                    lfn, lex = _UNPACK_HH(buf, hdr_off + 26)
                    dstart = hdr_off + 30 + lfn + lex
                    cdata = buf[dstart : dstart + csize]
                    if ctype == 8:
                        return zlib.decompress(cdata, -15)
                    return bytes(cdata)
        return self._zf.read(name)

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
        for rtype in ("xml", "layout"):
            rdir = os.path.join(self.source_path, "res", rtype)
            if os.path.isdir(rdir):
                with os.scandir(rdir) as it:
                    self._dir_res_files[rtype] = {e.name for e in it if e.is_file()}
            else:
                self._dir_res_files[rtype] = set()

        values_dir = os.path.join(self.source_path, "res", "values")
        if not os.path.isdir(values_dir):
            return

        public_xml = os.path.join(values_dir, "public.xml")
        if os.path.isfile(public_xml):
            try:
                tree = ET.parse(public_xml)
                xml_files = self._dir_res_files.get("xml", set())
                lay_files = self._dir_res_files.get("layout", set())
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
                        if rtype == "xml" and f"{rname}.xml" in xml_files:
                            rel = f"res/xml/{rname}.xml"
                            self.rid_to_zip_path[rid] = rel
                            self.zip_path_to_rid[rel] = rid
                        elif rtype == "layout" and f"{rname}.xml" in lay_files:
                            rel = f"res/layout/{rname}.xml"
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
        """Parses Android resources.arsc binary resource table natively with lazy string pools."""
        if len(arsc) < 12 or _UNPACK_H(arsc, 0)[0] != 0x0002:
            return
        _ct, hdr_sz, total_sz, _pkg_cnt = struct.unpack_from("<HHII", arsc, 0)
        global_strings: Optional[_LazyStringPool] = None
        best_scores: Dict[int, Tuple[int, int]] = {}
        pending_res_paths: Dict[int, str] = {}

        rid_to_type = self.rid_to_type
        rid_to_key = self.rid_to_key
        rid_to_display_name = self.rid_to_display_name
        rid_to_ref = self.rid_to_ref
        name_to_rid = self.name_to_rid
        rid_to_string = self.rid_to_string
        rid_to_style = self.rid_to_style
        zip_names = self._zip_names
        unpack_hhi = _UNPACK_HHI
        unpack_val = _UNPACK_HBBI
        unpack_style_hdr = _UNPACK_II
        unpack_style_item = _UNPACK_IHBBI

        off = hdr_sz
        limit = min(total_sz, len(arsc))
        while off + 8 <= limit:
            ctype, chdr, csz = unpack_hhi(arsc, off)
            if csz < 8:
                break
            if ctype == 0x0001:
                global_strings = _LazyStringPool(arsc, off)
            elif ctype == 0x0200 and off + 280 <= limit and global_strings is not None:
                pkg_id = _UNPACK_I(arsc, off + 8)[0]
                type_str_off = _UNPACK_I(arsc, off + 268)[0]
                key_str_off = _UNPACK_I(arsc, off + 276)[0]
                type_strings = _decode_strpool_strings(arsc[off + type_str_off : off + csz]) if type_str_off else []
                key_strings = _LazyStringPool(arsc, off + key_str_off) if key_str_off else None
                key_str_cnt = len(key_strings) if key_strings is not None else 0
                g_str_cnt = len(global_strings)
                key_meta_cache: Dict[int, Tuple[str, bool, Optional[str]]] = {}

                poff = off + chdr
                plimit = off + csz
                while poff + 8 <= plimit:
                    pct, phdr, pcsz = unpack_hhi(arsc, poff)
                    if pcsz < 8:
                        break
                    if pct == 0x0201 and poff + 20 <= plimit:
                        tid = arsc[poff + 8]
                        tflags = arsc[poff + 9]
                        ecnt, estart = _UNPACK_II(arsc, poff + 12)
                        type_name = type_strings[tid - 1] if 0 < tid <= len(type_strings) else f"type_{tid:02x}"
                        is_str_type = type_name == "string"
                        is_style_type = type_name == "style"
                        is_path_type = type_name in ("xml", "layout")
                        need_val = is_str_type or is_style_type or is_path_type
                        score = _config_specificity_score(arsc[poff + 20 : poff + phdr])
                        base_ep = poff + estart
                        chunk_end = poff + pcsz
                        rid_prefix = (pkg_id << 24) | (tid << 16)

                        if tflags & 0x01:  # FLAG_SPARSE
                            pos = poff + phdr
                            avail = min(ecnt, max(0, (plimit - pos) // 4))
                            if avail <= 0:
                                poff += pcsz
                                continue
                            raw_pairs = struct.unpack_from(f"<{avail * 2}H", arsc, pos)
                            for k in range(0, len(raw_pairs), 2):
                                eidx = raw_pairs[k]
                                o16 = raw_pairs[k + 1]
                                if o16 == 0xFFFF:
                                    continue
                                rel = o16 * 4
                                rid = rid_prefix | eidx
                                prev_score = best_scores.get(rid)
                                if prev_score is not None and (not need_val or score >= prev_score):
                                    continue
                                ep = base_ep + rel
                                if ep + 8 > chunk_end:
                                    continue
                                w0, eflags, w2 = unpack_hhi(arsc, ep)
                                is_compact = bool(eflags & 0x0008)
                                kidx = w0 if is_compact else w2
                                if prev_score is None:
                                    kmeta = key_meta_cache.get(kidx)
                                    if kmeta is None:
                                        kname = key_strings[kidx] if (key_strings is not None and 0 <= kidx < key_str_cnt) else ""
                                        is_obf = (not kname) or kname == "0_resource_name_obfuscated"
                                        kmeta = (kname, is_obf, None if is_obf else kname)
                                        key_meta_cache[kidx] = kmeta
                                    key_name, is_obf, disp_fixed = kmeta
                                    rid_to_type[rid] = type_name
                                    rid_to_key[rid] = key_name
                                    disp = disp_fixed if disp_fixed is not None else f"APKTOOL_DUMMYVAL_0x{rid:08x}"
                                    rid_to_display_name[rid] = disp
                                    rid_to_ref[rid] = f"@{type_name}/{disp}"
                                    if not is_obf:
                                        name_to_rid[(type_name, key_name)] = rid
                                best_scores[rid] = score
                                if need_val:
                                    if is_compact:
                                        dt = (eflags >> 8) & 0xFF
                                        if dt == 0x03 and 0 <= w2 < g_str_cnt:
                                            if is_str_type:
                                                rid_to_string[rid] = global_strings[w2]
                                            else:
                                                sval = global_strings[w2]
                                                if sval.startswith("res/") and sval in zip_names:
                                                    pending_res_paths[rid] = sval
                                    elif (eflags & 0x0001) == 0:
                                        if ep + w0 + 8 <= chunk_end:
                                            _vsz, _r0, dt, data = unpack_val(arsc, ep + w0)
                                            if dt == 0x03 and 0 <= data < g_str_cnt:
                                                if is_str_type:
                                                    rid_to_string[rid] = global_strings[data]
                                                else:
                                                    sval = global_strings[data]
                                                    if sval.startswith("res/") and sval in zip_names:
                                                        pending_res_paths[rid] = sval
                                    elif is_style_type and ep + 16 <= chunk_end:
                                        parent_rid, item_cnt = unpack_style_hdr(arsc, ep + 8)
                                        items: List[Tuple[int, int, int, str]] = []
                                        ipos = ep + w0
                                        for _ in range(item_cnt):
                                            if ipos + 12 > chunk_end:
                                                break
                                            iname_rid, _ivsz, _ir0, idt, idata = unpack_style_item(arsc, ipos)
                                            ipos += 12
                                            istr = global_strings[idata] if (idt == 0x03 and 0 <= idata < g_str_cnt) else ""
                                            items.append((iname_rid, idt, idata, istr))
                                        rid_to_style[rid] = (parent_rid, items)
                        elif tflags & 0x02:  # FLAG_OFFSET16
                            pos = poff + phdr
                            avail = min(ecnt, max(0, (plimit - pos) // 2))
                            if avail <= 0:
                                poff += pcsz
                                continue
                            raw_o16 = struct.unpack_from(f"<{avail}H", arsc, pos)
                            for eidx, o16 in enumerate(raw_o16):
                                if o16 == 0xFFFF:
                                    continue
                                rid = rid_prefix | eidx
                                prev_score = best_scores.get(rid)
                                if prev_score is not None and (not need_val or score >= prev_score):
                                    continue
                                ep = base_ep + (o16 << 2)
                                if ep + 8 > chunk_end:
                                    continue
                                w0, eflags, w2 = unpack_hhi(arsc, ep)
                                is_compact = bool(eflags & 0x0008)
                                kidx = w0 if is_compact else w2
                                if prev_score is None:
                                    kmeta = key_meta_cache.get(kidx)
                                    if kmeta is None:
                                        kname = key_strings[kidx] if (key_strings is not None and 0 <= kidx < key_str_cnt) else ""
                                        is_obf = (not kname) or kname == "0_resource_name_obfuscated"
                                        kmeta = (kname, is_obf, None if is_obf else kname)
                                        key_meta_cache[kidx] = kmeta
                                    key_name, is_obf, disp_fixed = kmeta
                                    rid_to_type[rid] = type_name
                                    rid_to_key[rid] = key_name
                                    disp = disp_fixed if disp_fixed is not None else f"APKTOOL_DUMMYVAL_0x{rid:08x}"
                                    rid_to_display_name[rid] = disp
                                    rid_to_ref[rid] = f"@{type_name}/{disp}"
                                    if not is_obf:
                                        name_to_rid[(type_name, key_name)] = rid
                                best_scores[rid] = score
                                if need_val:
                                    if is_compact:
                                        dt = (eflags >> 8) & 0xFF
                                        if dt == 0x03 and 0 <= w2 < g_str_cnt:
                                            if is_str_type:
                                                rid_to_string[rid] = global_strings[w2]
                                            else:
                                                sval = global_strings[w2]
                                                if sval.startswith("res/") and sval in zip_names:
                                                    pending_res_paths[rid] = sval
                                    elif (eflags & 0x0001) == 0:
                                        if ep + w0 + 8 <= chunk_end:
                                            _vsz, _r0, dt, data = unpack_val(arsc, ep + w0)
                                            if dt == 0x03 and 0 <= data < g_str_cnt:
                                                if is_str_type:
                                                    rid_to_string[rid] = global_strings[data]
                                                else:
                                                    sval = global_strings[data]
                                                    if sval.startswith("res/") and sval in zip_names:
                                                        pending_res_paths[rid] = sval
                                    elif is_style_type and ep + 16 <= chunk_end:
                                        parent_rid, item_cnt = unpack_style_hdr(arsc, ep + 8)
                                        items = []
                                        ipos = ep + w0
                                        for _ in range(item_cnt):
                                            if ipos + 12 > chunk_end:
                                                break
                                            iname_rid, _ivsz, _ir0, idt, idata = unpack_style_item(arsc, ipos)
                                            ipos += 12
                                            istr = global_strings[idata] if (idt == 0x03 and 0 <= idata < g_str_cnt) else ""
                                            items.append((iname_rid, idt, idata, istr))
                                        rid_to_style[rid] = (parent_rid, items)
                        else:
                            pos = poff + phdr
                            avail = min(ecnt, max(0, (plimit - pos) // 4))
                            if avail <= 0:
                                poff += pcsz
                                continue
                            raw_o32 = struct.unpack_from(f"<{avail}I", arsc, pos)
                            for eidx, rel in enumerate(raw_o32):
                                if rel == 0xFFFFFFFF:
                                    continue
                                rid = rid_prefix | eidx
                                prev_score = best_scores.get(rid)
                                if prev_score is not None and (not need_val or score >= prev_score):
                                    continue
                                ep = base_ep + rel
                                if ep + 8 > chunk_end:
                                    continue
                                w0, eflags, w2 = unpack_hhi(arsc, ep)
                                is_compact = bool(eflags & 0x0008)
                                kidx = w0 if is_compact else w2
                                if prev_score is None:
                                    kmeta = key_meta_cache.get(kidx)
                                    if kmeta is None:
                                        kname = key_strings[kidx] if (key_strings is not None and 0 <= kidx < key_str_cnt) else ""
                                        is_obf = (not kname) or kname == "0_resource_name_obfuscated"
                                        kmeta = (kname, is_obf, None if is_obf else kname)
                                        key_meta_cache[kidx] = kmeta
                                    key_name, is_obf, disp_fixed = kmeta
                                    rid_to_type[rid] = type_name
                                    rid_to_key[rid] = key_name
                                    disp = disp_fixed if disp_fixed is not None else f"APKTOOL_DUMMYVAL_0x{rid:08x}"
                                    rid_to_display_name[rid] = disp
                                    rid_to_ref[rid] = f"@{type_name}/{disp}"
                                    if not is_obf:
                                        name_to_rid[(type_name, key_name)] = rid
                                best_scores[rid] = score
                                if need_val:
                                    if is_compact:
                                        dt = (eflags >> 8) & 0xFF
                                        if dt == 0x03 and 0 <= w2 < g_str_cnt:
                                            if is_str_type:
                                                rid_to_string[rid] = global_strings[w2]
                                            else:
                                                sval = global_strings[w2]
                                                if sval.startswith("res/") and sval in zip_names:
                                                    pending_res_paths[rid] = sval
                                    elif (eflags & 0x0001) == 0:
                                        if ep + w0 + 8 <= chunk_end:
                                            _vsz, _r0, dt, data = unpack_val(arsc, ep + w0)
                                            if dt == 0x03 and 0 <= data < g_str_cnt:
                                                if is_str_type:
                                                    rid_to_string[rid] = global_strings[data]
                                                else:
                                                    sval = global_strings[data]
                                                    if sval.startswith("res/") and sval in zip_names:
                                                        pending_res_paths[rid] = sval
                                    elif is_style_type and ep + 16 <= chunk_end:
                                        parent_rid, item_cnt = unpack_style_hdr(arsc, ep + 8)
                                        items = []
                                        ipos = ep + w0
                                        for _ in range(item_cnt):
                                            if ipos + 12 > chunk_end:
                                                break
                                            iname_rid, _ivsz, _ir0, idt, idata = unpack_style_item(arsc, ipos)
                                            ipos += 12
                                            istr = global_strings[idata] if (idt == 0x03 and 0 <= idata < g_str_cnt) else ""
                                            items.append((iname_rid, idt, idata, istr))
                                        rid_to_style[rid] = (parent_rid, items)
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
        cached = self._normalize_id_cache.get(ref)
        if cached is not None:
            return cached
        s = ref.strip()
        if s.startswith("@+id/"):
            s = "@id/" + s[5:]
        rid = self._parse_res_id_token(s)
        if rid is not None and rid in self.rid_to_ref:
            res = self.rid_to_ref[rid]
        elif rid is not None:
            res = f"@id/APKTOOL_DUMMYVAL_0x{rid:08x}"
        elif s.startswith("@0x"):
            res = f"@id/APKTOOL_DUMMYVAL_{s[1:]}"
        elif s.startswith("@id/0x"):
            res = f"@id/APKTOOL_DUMMYVAL_{s[4:]}"
        else:
            res = s
        self._normalize_id_cache[ref] = res
        return res

    def resolve_xml_ref_to_target(self, ref: str, expected_type: Optional[str] = None) -> Optional[str]:
        """Maps a ref ('@xml/method', '@layout/gl_...', '@0x7f...') or relative path to archive/filesystem target."""
        if not ref:
            return None
        ckey = (ref, expected_type)
        if ckey in self._resolve_target_cache:
            return self._resolve_target_cache[ckey]

        res = self._resolve_xml_ref_uncached(ref, expected_type)
        self._resolve_target_cache[ckey] = res
        return res

    def _resolve_xml_ref_uncached(self, ref: str, expected_type: Optional[str] = None) -> Optional[str]:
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

        # Directory mode (use cached dir listings first to avoid FUSE stat syscalls)
        if os.path.isabs(s) and os.path.isfile(s):
            return s
        if s.startswith("@") and "/" in s:
            rtype, rname = s[1:].split("/", 1)
            fn_set = self._dir_res_files.get(rtype)
            fname = f"{rname}.xml"
            if fn_set is not None:
                if fname in fn_set:
                    return os.path.join(self.source_path, "res", rtype, fname)
                if rname.startswith("APKTOOL_DUMMYVAL_"):
                    short_fn = f"{rname[17:]}.xml"
                    if short_fn in fn_set:
                        return os.path.join(self.source_path, "res", rtype, short_fn)
            else:
                cand = os.path.join(self.source_path, "res", rtype, fname)
                if os.path.isfile(cand):
                    return cand
                if rname.startswith("APKTOOL_DUMMYVAL_"):
                    cand_hex = os.path.join(self.source_path, "res", rtype, f"{rname[17:]}.xml")
                    if os.path.isfile(cand_hex):
                        return cand_hex
            rid = self._parse_res_id_token(s)
            if rid is not None:
                if rid in self.rid_to_zip_path:
                    cand2 = os.path.join(self.source_path, self.rid_to_zip_path[rid])
                    if os.path.isfile(cand2):
                        return cand2
                hex_fn = f"0x{rid:08x}.xml"
                if fn_set is not None and hex_fn in fn_set:
                    return os.path.join(self.source_path, "res", rtype, hex_fn)
                cand3 = os.path.join(self.source_path, "res", rtype, hex_fn)
                if os.path.isfile(cand3):
                    return cand3
            return None
        if s.startswith("@0x"):
            try:
                rid = int(s[1:], 16)
            except ValueError:
                return None
            rtype = self.rid_to_type.get(rid) or expected_type or ""
            for t_cand in ([rtype] if rtype else ["xml", "layout"]):
                fn_set = self._dir_res_files.get(t_cand)
                for fn in (f"0x{rid:08x}.xml", f"APKTOOL_DUMMYVAL_0x{rid:08x}.xml"):
                    if fn_set is not None:
                        if fn in fn_set:
                            return os.path.join(self.source_path, "res", t_cand, fn)
                    else:
                        p = os.path.join(self.source_path, "res", t_cand, fn)
                        if os.path.isfile(p):
                            return p
            return None
        if os.path.isfile(s):
            return s
        joined = os.path.join(self.source_path, s)
        if os.path.isfile(joined):
            return joined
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
        if not val or not isinstance(val, str) or "@" not in val:
            return val
        if val in self._resolve_string_cache:
            return self._resolve_string_cache[val]
        s = val.strip()
        res = val
        if s.startswith("@"):
            if self.mode == "dir" and s.startswith("@string/"):
                sname = s[8:]
                if sname in self.dir_strings:
                    res = self.dir_strings[sname]
                else:
                    rid = self._parse_res_id_token(s)
                    if rid is not None and rid in self.rid_to_string:
                        res = self.rid_to_string[rid]
            else:
                rid = self._parse_res_id_token(s)
                if rid is not None and rid in self.rid_to_string:
                    res = self.rid_to_string[rid]
        self._resolve_string_cache[val] = res
        return res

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
        cached = self._xml_list_cache.get(res_type)
        if cached is not None:
            return cached
        if self.mode == "zip":
            if self.arsc_loaded:
                targets = sorted({
                    path for rid, path in self.rid_to_zip_path.items()
                    if self.rid_to_type.get(rid) == res_type and path in self._zip_names
                })
            else:
                pref = f"res/{res_type}/"
                targets = sorted(n for n in self._zip_names if n.startswith(pref) and n.endswith(".xml"))
        else:
            folder = os.path.join(self.source_path, "res", res_type)
            if not os.path.isdir(folder):
                targets = []
            else:
                with os.scandir(folder) as it:
                    targets = sorted(e.path for e in it if e.name.endswith(".xml") and e.is_file())
        self._xml_list_cache[res_type] = targets
        return targets

    def _build_xml_tag_index(self) -> None:
        """Single-pass raw-bytes AXML prefilter locating IME/KeyboardGroup and dynamic-registry files."""
        if self._xml_index_built:
            return
        self._xml_index_built = True
        ime_cands: List[str] = []
        reg_cands: List[str] = []
        ime_u8 = (b"ime\x00", b"imes\x00", b"keyboard_group\x00")
        ime_u16 = (b"i\x00m\x00e\x00\x00\x00", b"i\x00m\x00e\x00s\x00\x00\x00", b"k\x00e\x00y\x00b\x00o\x00a\x00r\x00d\x00_\x00g\x00r\x00o\x00u\x00p\x00\x00\x00")
        reg_u8 = (b"layouts\x00", b"rules_id\x00")
        reg_u16 = (b"l\x00a\x00y\x00o\x00u\x00t\x00s\x00\x00\x00", b"r\x00u\x00l\x00e\x00s\x00_\x00i\x00d\x00\x00\x00")
        targets = self.list_xml_targets("xml")

        for tgt in targets:
            if self.mode == "zip":
                raw = self._read_zip_bytes(tgt)
            else:
                with open(tgt, "rb") as f:
                    raw = f.read(65536)

            if len(raw) >= 12 and _UNPACK_H(raw, 0)[0] == 0x0003:
                off = _UNPACK_H(raw, 2)[0]
                if off + 28 <= len(raw):
                    ct, _ch, csz = _UNPACK_HHI(raw, off)
                    if ct == 0x0001:
                        flags = _UNPACK_I(raw, off + 16)[0]
                        pool = raw[off + 28 : off + csz]
                        if flags & 0x0100:
                            may_ime = any(p in pool for p in ime_u8)
                            may_reg = (reg_u8[0] in pool and reg_u8[1] in pool)
                        else:
                            may_ime = any(p in pool for p in ime_u16)
                            may_reg = (reg_u16[0] in pool and reg_u16[1] in pool)
                        if not may_ime and not may_reg:
                            continue
                        strs = set(_decode_strpool_strings(raw[off : off + csz]))
                        if strs & {"imes", "ime", "keyboard_group"}:
                            ime_cands.append(tgt)
                        if {"layouts", "rules_id"} <= strs:
                            reg_cands.append(tgt)
                        continue
            # Text XML fallback
            if b"<imes" in raw or b"<ime" in raw or b"<keyboard_group" in raw:
                ime_cands.append(tgt)
            if b"<layouts" in raw and b"rules_id" in raw:
                reg_cands.append(tgt)

        self._ime_xml_candidates = ime_cands
        self._dynreg_xml_candidates = reg_cands

    def get_ime_xml_candidates(self) -> List[str]:
        self._build_xml_tag_index()
        return self._ime_xml_candidates

    def get_dynreg_xml_candidates(self) -> List[str]:
        self._build_xml_tag_index()
        return self._dynreg_xml_candidates

    def peek_xml_strings(self, target: str) -> Set[str]:
        """Fast string-pool scan of an XML target without building an ElementTree."""
        if self.mode == "zip":
            raw = self._read_zip_bytes(target)
            if len(raw) >= 12 and _UNPACK_H(raw, 0)[0] == 0x0003:
                off = _UNPACK_H(raw, 2)[0]
                if off + 8 <= len(raw):
                    ct, _ch, csz = _UNPACK_HHI(raw, off)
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

    def _decode_axml_bytes(
        self,
        raw: bytes,
        typed_meta_out: Optional[Dict[int, Dict[str, Tuple[int, int, int, str]]]] = None,
        orig_formatted_out: Optional[Dict[int, Dict[str, str]]] = None,
    ) -> Tuple[ET.Element, Set[Tuple[int, str]]]:
        """Decodes binary Android AXML bytes into an ElementTree root plus string-typed attr markers."""
        if len(raw) < 8 or _UNPACK_H(raw, 0)[0] != 0x0003:
            root = ET.fromstring(raw.decode("utf-8", errors="replace"))
            return root, set()

        hdr_sz, total_sz = struct.unpack_from("<HI", raw, 2)
        limit = min(total_sz, len(raw))
        axml_strings: List[str] = []
        axml_str_cnt = 0
        rmap: List[int] = []
        root: Optional[ET.Element] = None
        stack: List[ET.Element] = []
        string_flagged: Set[Tuple[int, str]] = set()
        learned_attrs = self._learned_attr_names
        rid_to_key = self.rid_to_key
        unpack_hhi = _UNPACK_HHI
        unpack_start = _UNPACK_IIHHH
        unpack_attr = _UNPACK_IIIHBBI
        fmt_val = self._format_typed_value

        off = hdr_sz
        while off + 8 <= limit:
            ct, ch, csz = unpack_hhi(raw, off)
            if csz < 8:
                break
            if ct == 0x0001:
                axml_strings = _decode_strpool_strings(raw[off:off + csz])
                axml_str_cnt = len(axml_strings)
            elif ct == 0x0180:
                cnt = (csz - ch) // 4
                rmap = list(struct.unpack_from(f"<{cnt}I", raw, off + ch))
            elif ct == 0x0102 and off + 36 <= limit:  # START_ELEMENT
                ns_i, name_i, attr_start, attr_size, attr_cnt = unpack_start(raw, off + 16)
                tag_name = axml_strings[name_i] if 0 <= name_i < axml_str_cnt else "node"
                tag_ns = axml_strings[ns_i] if (ns_i != 0xFFFFFFFF and 0 <= ns_i < axml_str_cnt) else ""
                full_tag = f"{{{tag_ns}}}{tag_name}" if tag_ns else tag_name
                elem = ET.Element(full_tag)
                elem_id = id(elem)
                attrib = elem.attrib
                meta_map = {} if typed_meta_out is not None else None
                fmt_map = {} if orig_formatted_out is not None else None

                ao_base = off + 16 + attr_start
                chunk_end = off + csz
                for i in range(attr_cnt):
                    ao = ao_base + i * attr_size
                    if ao + 20 > chunk_end:
                        break
                    ans_i, aname_i, raw_i, _vsz, _r0, dt, data = unpack_attr(raw, ao)
                    res_id = rmap[aname_i] if 0 <= aname_i < len(rmap) else 0
                    aname = axml_strings[aname_i] if 0 <= aname_i < axml_str_cnt else ""
                    raw_aname = aname
                    if aname and aname != "0_resource_name_obfuscated":
                        if res_id and res_id not in learned_attrs:
                            learned_attrs[res_id] = aname
                    else:
                        if res_id in learned_attrs:
                            aname = learned_attrs[res_id]
                        elif res_id in rid_to_key and rid_to_key[res_id] not in ("", "0_resource_name_obfuscated"):
                            aname = rid_to_key[res_id]
                        else:
                            aname = f"attr_0x{res_id:08x}" if res_id else f"attr_{i}"

                    ans = axml_strings[ans_i] if (ans_i != 0xFFFFFFFF and 0 <= ans_i < axml_str_cnt) else ""
                    attr_key = f"{{{ans}}}{aname}" if ans else aname

                    raw_val = axml_strings[raw_i] if (raw_i != 0xFFFFFFFF and 0 <= raw_i < axml_str_cnt) else ""
                    if dt == 0x03:
                        if raw_i == 0xFFFFFFFF and 0 <= data < axml_str_cnt:
                            raw_val = axml_strings[data]
                        attrib[attr_key] = raw_val
                        string_flagged.add((elem_id, attr_key))
                    else:
                        attrib[attr_key] = fmt_val(dt, data, raw_val, res_id)
                    if meta_map is not None:
                        meta_map[attr_key] = (res_id, dt, data, raw_val if dt == 0x03 else raw_aname)
                    if fmt_map is not None:
                        fmt_map[attr_key] = attrib[attr_key]

                if meta_map is not None:
                    typed_meta_out[elem_id] = meta_map
                if fmt_map is not None:
                    orig_formatted_out[elem_id] = fmt_map

                if stack:
                    stack[-1].append(elem)
                else:
                    root = elem
                stack.append(elem)
            elif ct == 0x0103:  # END_ELEMENT
                if stack:
                    stack.pop()
            elif ct == 0x0104 and off + 20 <= limit:  # CDATA
                cdata_i = _UNPACK_I(raw, off + 16)[0]
                if stack and 0 <= cdata_i < axml_str_cnt:
                    stack[-1].text = (stack[-1].text or "") + axml_strings[cdata_i]
            off += csz

        if root is None:
            raise ValueError("Empty binary AXML document")
        return root, string_flagged

    def decode_axml_with_meta(
        self,
        target_or_bytes: Any,
    ) -> Tuple[ET.Element, Dict[int, Dict[str, Tuple[int, int, int, str]]], Dict[int, Dict[str, str]]]:
        """Decodes binary AXML while keeping per-attribute type metadata for re-encoding."""
        raw = target_or_bytes if isinstance(target_or_bytes, (bytes, bytearray)) else self._read_zip_bytes(target_or_bytes)
        tmeta: Dict[int, Dict[str, Tuple[int, int, int, str]]] = {}
        tfmt: Dict[int, Dict[str, str]] = {}
        root, _ = self._decode_axml_bytes(bytes(raw), typed_meta_out=tmeta, orig_formatted_out=tfmt)
        return root, tmeta, tfmt

    def parse_xml(self, target_or_ref: str) -> Optional[ET.Element]:
        """Parses any XML target path or '@xml/...' ref into an ElementTree Element."""
        resolved = self.resolve_xml_ref_to_target(target_or_ref) or target_or_ref
        if resolved in self._xml_cache:
            return self._xml_cache[resolved][0]
        if self.mode == "zip":
            if resolved not in self._zip_names:
                return None
            raw = self._read_zip_bytes(resolved)
            root, flagged = self._decode_axml_bytes(raw)
            is_binary = True
        else:
            if not os.path.isfile(resolved):
                return None
            with open(resolved, "rb") as f:
                raw = f.read()
            if len(raw) >= 4 and _UNPACK_H(raw, 0)[0] == 0x0003:
                root, flagged = self._decode_axml_bytes(raw)
                is_binary = True
            else:
                root = ET.fromstring(raw.decode("utf-8", errors="replace"))
                flagged = set()
                is_binary = False
        self._xml_cache[resolved] = (root, flagged, is_binary)
        return root

    def serialize_xml(self, target_or_ref: str) -> Optional[str]:
        """Returns readable UTF-8 XML text for a binary AXML or source XML target."""
        resolved = self.resolve_xml_ref_to_target(target_or_ref) or target_or_ref
        elem = self.parse_xml(resolved)
        if elem is None:
            return None
        _, flagged, is_binary = self._xml_cache[resolved]
        # Note: in dir mode with existing text XML, return exact serialized form
        if self.mode == "dir" and not is_binary:
            with open(resolved, "r", encoding="utf-8", errors="replace") as f:
                return f.read()
        return _serialize_xml_tree(elem, flagged if is_binary else None)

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
        for tgt in self.get_dynreg_xml_candidates():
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
        if self._virtual_entries:
            vcands = [n for n in self._virtual_entries if os.path.basename(n) == "libintegrated_shared_object.so"]
            if vcands:
                for pref in ("arm64-v8a", "armeabi-v7a", "x86_64", "x86"):
                    hit = next((c for c in vcands if pref in c), None)
                    if hit:
                        return self._read_zip_bytes(hit)
                return self._read_zip_bytes(vcands[0])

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
        so_len = len(so)
        if so_len < 64 or so[:4] != b"\x7fELF":
            return {}
        ei_class = so[4]
        is_64 = ei_class == 2
        if ei_class not in (1, 2):
            return {}

        if is_64:
            e_phoff, e_shoff = struct.unpack_from("<QQ", so, 32)
            e_phentsize, e_phnum, e_shentsize, e_shnum, e_shstrndx = _UNPACK_5H(so, 54)
            ptr_size, rel_type_abs = 8, 1027  # R_AARCH64_RELATIVE
            unpack_ptr = _UNPACK_Q
        else:
            e_phoff, e_shoff = _UNPACK_II(so, 28)
            e_phentsize, e_phnum, e_shentsize, e_shnum, e_shstrndx = _UNPACK_5H(so, 42)
            ptr_size, rel_type_abs = 4, 23  # R_ARM_RELATIVE
            unpack_ptr = _UNPACK_I

        if e_shoff == 0 or e_shstrndx >= e_shnum:
            return {}
        sh_str_off = e_shoff + e_shstrndx * e_shentsize
        if is_64:
            shstr_off, shstr_sz = struct.unpack_from("<QQ", so, sh_str_off + 24)
        else:
            shstr_off, shstr_sz = _UNPACK_II(so, sh_str_off + 16)
        shstr = so[shstr_off : shstr_off + shstr_sz]

        secs: Dict[str, Tuple[int, int, int, int]] = {}
        for i in range(e_shnum):
            s_off = e_shoff + i * e_shentsize
            if is_64:
                sh_name, sh_type, _, sh_addr, sh_offset, sh_size = struct.unpack_from("<IIQQQQ", so, s_off)
            else:
                sh_name, sh_type, _, sh_addr, sh_offset, sh_size = struct.unpack_from("<IIIIII", so, s_off)
            nm = shstr[sh_name:].split(b"\x00", 1)[0].decode("ascii", "ignore")
            secs[nm] = (sh_type, sh_addr, sh_offset, sh_size)

        if ".data.rel.ro" not in secs:
            return {}

        loads: List[Tuple[int, int, int]] = []
        for i in range(e_phnum):
            p_off = e_phoff + i * e_phentsize
            if is_64:
                p_type, _, p_offset, p_vaddr, _, p_filesz, _ = struct.unpack_from("<IIQQQQQ", so, p_off)
            else:
                p_type, p_offset, p_vaddr, _, p_filesz, _, _, _ = struct.unpack_from("<IIIIIIII", so, p_off)
            if p_type == 1:
                loads.append((p_vaddr, p_vaddr + p_filesz, p_offset))
        if not loads:
            return {}

        relocs: Dict[int, int] = {}

        # 1. APS2 (SHT_ANDROID_RELA / SHT_ANDROID_REL) or RELA/REL in .rela.dyn / .rel.dyn
        for sec_name in (".rela.dyn", ".rel.dyn"):
            if sec_name not in secs:
                continue
            r_type, _, roff, rsz = secs[sec_name]
            rbuf = memoryview(so)[roff : roff + rsz]
            rlen = len(rbuf)
            if rlen >= 4 and rbuf[:4] == b"APS2":
                pos = 4
                # Inline sleb128 reader for APS2 hot loop
                b = rbuf[pos]; pos += 1
                if b < 0x80:
                    num_relocs = b - 128 if (b & 0x40) else b
                else:
                    num_relocs, pos = self._read_sleb128(rbuf, pos - 1)
                b = rbuf[pos]; pos += 1
                if b < 0x80:
                    rel_off = b - 128 if (b & 0x40) else b
                else:
                    rel_off, pos = self._read_sleb128(rbuf, pos - 1)

                rel_addend, cnt = 0, 0
                valid_types = (rel_type_abs, 1027, 23, 8)
                read_sleb = self._read_sleb128
                while cnt < num_relocs and pos < rlen:
                    b = rbuf[pos]; pos += 1
                    g_size = (b - 128 if (b & 0x40) else b) if b < 0x80 else 0
                    if b >= 0x80:
                        g_size, pos = read_sleb(rbuf, pos - 1)
                    b = rbuf[pos]; pos += 1
                    g_flags = (b - 128 if (b & 0x40) else b) if b < 0x80 else 0
                    if b >= 0x80:
                        g_flags, pos = read_sleb(rbuf, pos - 1)

                    if g_flags & 2:
                        b = rbuf[pos]; pos += 1
                        g_off_d = (b - 128 if (b & 0x40) else b) if b < 0x80 else 0
                        if b >= 0x80:
                            g_off_d, pos = read_sleb(rbuf, pos - 1)
                    else:
                        g_off_d = 0

                    if g_flags & 1:
                        b = rbuf[pos]; pos += 1
                        g_info = (b - 128 if (b & 0x40) else b) if b < 0x80 else 0
                        if b >= 0x80:
                            g_info, pos = read_sleb(rbuf, pos - 1)
                    else:
                        g_info = 0

                    if (g_flags & 8) and (g_flags & 4):
                        b = rbuf[pos]; pos += 1
                        d_add = (b - 128 if (b & 0x40) else b) if b < 0x80 else 0
                        if b >= 0x80:
                            d_add, pos = read_sleb(rbuf, pos - 1)
                        rel_addend += d_add

                    gf2 = g_flags & 2
                    gf1 = g_flags & 1
                    gf8 = g_flags & 8
                    gf4 = g_flags & 4
                    for _ in range(g_size):
                        cnt += 1
                        if gf2:
                            rel_off += g_off_d
                        else:
                            b = rbuf[pos]; pos += 1
                            d_off = (b - 128 if (b & 0x40) else b) if b < 0x80 else 0
                            if b >= 0x80:
                                d_off, pos = read_sleb(rbuf, pos - 1)
                            rel_off += d_off
                        if gf1:
                            info = g_info
                        else:
                            b = rbuf[pos]; pos += 1
                            info = (b - 128 if (b & 0x40) else b) if b < 0x80 else 0
                            if b >= 0x80:
                                info, pos = read_sleb(rbuf, pos - 1)
                        if gf8:
                            if not gf4:
                                b = rbuf[pos]; pos += 1
                                d_add = (b - 128 if (b & 0x40) else b) if b < 0x80 else 0
                                if b >= 0x80:
                                    d_add, pos = read_sleb(rbuf, pos - 1)
                                rel_addend += d_add
                            addend = rel_addend
                        else:
                            addend = 0
                        if (info & 0xFFFFFFFF) in valid_types:
                            relocs[rel_off] = addend
            elif is_64 and r_type == 4:  # SHT_RELA
                unpack_rela = struct.Struct("<QQq").unpack_from
                for i in range(0, rlen - 23, 24):
                    r_off, r_info, r_add = unpack_rela(rbuf, i)
                    if (r_info & 0xFFFFFFFF) in (rel_type_abs, 8):
                        relocs[r_off] = r_add

        # 2. RELR (.relr.dyn) compressed relative relocations using bit-clear traversal
        if ".relr.dyn" in secs:
            _, _, lroff, lrsz = secs[".relr.dyn"]
            lrbuf = memoryview(so)[lroff : lroff + lrsz]
            n_entries = len(lrbuf) // ptr_size
            fmt_code = "Q" if is_64 else "I"
            relr_vals = struct.unpack_from(f"<{n_entries}{fmt_code}", lrbuf, 0) if n_entries else ()
            where = 0
            word_bits = 63 if is_64 else 31
            step_stride = word_bits * ptr_size
            for entry in relr_vals:
                if (entry & 1) == 0:
                    for st, en, loff in loads:
                        if st <= entry < en:
                            w_off = loff + (entry - st)
                            if w_off + ptr_size <= so_len:
                                relocs[entry] = unpack_ptr(so, w_off)[0]
                            break
                    where = entry + ptr_size
                else:
                    bitmap = entry >> 1
                    while bitmap:
                        lsb = bitmap & -bitmap
                        b_idx = lsb.bit_length() - 1
                        bitmap ^= lsb
                        addr = where + b_idx * ptr_size
                        for st, en, loff in loads:
                            if st <= addr < en:
                                w_off = loff + (addr - st)
                                if w_off + ptr_size <= so_len:
                                    relocs[addr] = unpack_ptr(so, w_off)[0]
                                break
                    where += step_stride

        _, daddr, _, dsz = secs[".data.rel.ro"]
        d_end = daddr + dsz - 3 * ptr_size + 1
        blobs: Dict[str, bytes] = {}
        # Only inspect relocs VAs lying inside .data.rel.ro whose neighbor (va + ptr_size) is also relocated
        for va, name_va in relocs.items():
            if not (daddr <= va < d_end) or not name_va:
                continue
            data_va = relocs.get(va + ptr_size)
            if not data_va:
                continue
            no = None
            dp = None
            voff = None
            for st, en, loff in loads:
                if no is None and st <= name_va < en:
                    no = loff + (name_va - st)
                if dp is None and st <= data_va < en:
                    dp = loff + (data_va - st)
                if voff is None and st <= va < en:
                    voff = loff + (va - st)
            if no is None or dp is None or voff is None:
                continue
            if so[no : no + 8] != b"dynamic_":
                continue
            nm = so[no : no + 96].split(b"\x00", 1)[0].decode("ascii", "ignore")
            sz = unpack_ptr(so, voff + 2 * ptr_size)[0]
            if 0 < sz < 1_000_000 and dp + sz <= so_len:
                blobs[nm] = so[dp : dp + sz]
        return blobs

    def _get_dynamic_pb_blobs(self) -> Dict[str, bytes]:
        if self._dynamic_pb_blobs_cache is None:
            so = self._find_lib_integrated_so()
            self._dynamic_pb_blobs_cache = self._extract_dynamic_pb_blobs(so) if so else {}
        return self._dynamic_pb_blobs_cache

    def load_dynamic_layout_data(self, dynamic_layout_id: str, include_pua_rules: bool = False) -> Optional[Dict[str, Any]]:
        """
        Loads & parses dynamic_keys/dynamic_rules metadata for a dynamic layout id
        (either from extracted res/dynamic/<id>.json or base.apk native .pb blobs).
        """
        if not dynamic_layout_id:
            return None
        if not include_pua_rules and dynamic_layout_id in self._dynamic_layout_cache:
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
                    pua_rules.setdefault(pua_tok, []).append((prefix, lbl, commit_val))
                    prefix_cov.setdefault(prefix, set()).add(pua_tok)
                    prefix_order.setdefault(prefix, len(prefix_order))
                    continue

                # Regex or non-PUA dynamic rule (e.g. Bengali/Devanagari consonant + vowel -> matra)
                lbl_fmt = re.sub(r"\uee5c(\d+)", r"$\1", lbl)
                com_fmt = re.sub(r"\uee5c(\d+)", r"$\1", commit_val)
                if len(regex_rules) < 5000:
                    regex_rules.append({
                        "pattern": trig,
                        "label_template": lbl_fmt,
                        "commit_template": com_fmt,
                        "priority": prio,
                    })

                if not is_regex:
                    if not self._has_pua(lbl) and len(trig) >= 2:
                        matching_known = [kt for kt in known_triggers if trig.endswith(kt) and len(trig) > len(kt)]
                        trig_key = max(matching_known, key=len) if matching_known else trig[-1]
                        pref_s = trig[: len(trig) - len(trig_key)]
                        if trig_key and pref_s:
                            samp = key_samples.setdefault(trig_key, {})
                            if len(samp) < 4 and pref_s not in samp:
                                samp[pref_s] = lbl
                    continue
                if self._has_pua(re.sub(r"\uee5c\d+", "", lbl)):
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
            for pref, out_lbl, _ in pairs[:12]:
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
                anchor_lbl = next((lbl for pref, lbl, _ in pairs if pref == best_prefix), None)
                pua_defaults[pua_tok] = anchor_lbl or pairs[0][1]

            samp: Dict[str, str] = {}
            for pref, out_lbl, _ in pairs:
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
        if not include_pua_rules:
            self._dynamic_layout_cache[dynamic_layout_id] = res_data
        else:
            res_data["pua_rules"] = {
                pt: [list(entry) for entry in pairs]
                for pt, pairs in pua_rules.items()
            }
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
    "enable_popup_on_keypress": "true",
    "enable_korean_composition_mode": "false",
    "japanese_12keys_toggle_only": "false",
    "japanese_12keys_flick_only": "false",
    "japanese_12keys_use_qwerty_layout_for_alphabet": "false",
    "japanese_use_tri_state_mode": "true",
    "japanese_landscape_qwerty": "false",
    "zhuyin_use_staggered_layout": "false",
    "enable_chinese_inline_composing_cn": "false",
    "enable_chinese_inline_composing_tw": "false",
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
        s = text if isinstance(text, str) else str(text)
        if "{" not in s:
            return s
        s_next = self._PARAM_RE.sub(lambda m: params.get(m.group(1), m.group(0)), s)
        if s_next != s and "{" in s_next:
            return self._PARAM_RE.sub(lambda m: params.get(m.group(1), m.group(0)), s_next)
        return s_next

    def _match_single_condition(self, key: str, expected_raw: str, env: Dict[str, str]) -> bool:
        expected = self.expand_params(expected_raw, env) if "{" in expected_raw else expected_raw
        actual = env.get(key)
        if "|" not in expected:
            alt = expected.strip()
            negate = False
            if alt.startswith("!"):
                negate = True
                alt = alt[1:].strip()
            if actual is None:
                matched = (alt.lower() == "false")
            else:
                a_low = actual.lower().replace("_", "-")
                e_low = alt.lower().replace("_", "-")
                matched = (a_low == e_low)
                if not matched and key == "language" and e_low:
                    matched = a_low.startswith(e_low + "-") or ({a_low, e_low} <= {"mul-xi", "mul-x-ipa", "mul-latn-x-ipa"})
                elif not matched and alt == "*" and actual != "":
                    matched = True
            return (not matched) if negate else matched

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
        raw_tag = node.tag
        tag = raw_tag.split("}", 1)[1] if "}" in raw_tag else raw_tag
        if tag in ("cond", "if", "ifnot", "else_if", "else_ifnot", "all_of"):
            for k, v in node.attrib.items():
                short = k.split("}", 1)[1] if "}" in k else k
                if not self._match_single_condition(short, v, env):
                    return False
            for c in node:
                ct = c.tag
                if isinstance(ct, str):
                    st = ct.split("}", 1)[1] if "}" in ct else ct
                    if st in COND_COMBINATOR_TAGS and not self._eval_combinator(c, env):
                        return False
            return True
        if tag == "any_of":
            for c in node:
                ct = c.tag
                if isinstance(ct, str):
                    st = ct.split("}", 1)[1] if "}" in ct else ct
                    if st in COND_COMBINATOR_TAGS and self._eval_combinator(c, env):
                        return True
            return False
        if tag == "none_of":
            for c in node:
                ct = c.tag
                if isinstance(ct, str):
                    st = ct.split("}", 1)[1] if "}" in ct else ct
                    if st in COND_COMBINATOR_TAGS and self._eval_combinator(c, env):
                        return False
            return True
        return True

    def iter_resolved_children(
        self,
        parent: ET.Element,
        params: Dict[str, str],
        include_stack: Tuple[str, ...] = (),
        parent_attrs_out: Optional[Dict[str, str]] = None,
        _env: Optional[Dict[str, str]] = None,
    ):
        """Yields (child_elem, child_params, child_include_stack), resolving <if>, <attrs>, and <include>."""
        if _env is None:
            env = {**params, **self.base_conditions} if params else dict(self.base_conditions)
        else:
            env = _env
        prev_cond_matched: Optional[bool] = None
        expand = self.expand_params
        cond_comb = COND_COMBINATOR_TAGS
        cond_br = COND_BRANCH_TAGS

        for child in parent:
            ctag = child.tag
            if not isinstance(ctag, str):
                continue
            tag = ctag.split("}", 1)[1] if "}" in ctag else ctag

            if tag in cond_comb:
                continue

            if tag in cond_br:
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
                    yield from self.iter_resolved_children(child, params, include_stack, parent_attrs_out, env)
                continue

            prev_cond_matched = None

            if tag == "attrs":
                for k, v in child.attrib.items():
                    short = k.split("}", 1)[1] if "}" in k else k
                    expanded = expand(v, params) if "{" in v else v
                    if parent_attrs_out is not None:
                        parent_attrs_out[short] = expanded
                    params[short] = expanded
                env.update(params)
                continue

            if tag == "include":
                raw_href = _get_elem_attr(child, "href")
                href = (expand(raw_href, params) if "{" in raw_href else raw_href) if raw_href else ""
                if href:
                    target = self.reader.resolve_xml_ref_to_target(href, "xml")
                    if target and target not in include_stack:
                        inc_root = self.reader.parse_xml(target)
                        if inc_root is not None:
                            new_params = dict(params)
                            for k, v in child.attrib.items():
                                short = k.split("}", 1)[1] if "}" in k else k
                                if short != "href":
                                    new_params[short] = expand(v, params) if "{" in v else v
                            for k, v in inc_root.attrib.items():
                                short = k.split("}", 1)[1] if "}" in k else k
                                if short not in new_params:
                                    new_params[short] = expand(v, new_params) if "{" in v else v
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
                    "handlers": [],
                    "override_handlers": False,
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
                    missing_required = False
                    for k, v in c_elem.attrib.items():
                        short = k.split("}", 1)[-1]
                        if is_tmpl:
                            exp = self._expand_sk_template_attr(v, merged_sk_params, c_params)
                            if exp is None:
                                act_t = (c_elem.get("type") or "").upper()
                                if short == "value" or short == "keycode" or (short == "data" and act_t != "PRESS"):
                                    missing_required = True
                                    break
                                continue
                            resolved_attrs[short] = exp[0]
                            if exp[1]:
                                any_explicit = True
                        else:
                            resolved_attrs[short] = self.expand_params(v, c_params)
                    if missing_required:
                        return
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
            if v_attrs.get("override") == "motion_event_handler":
                vstate["override_handlers"] = True
                vstate["handlers"] = []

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
                elif ch_tag == "motion_event_handler":
                    h_cls_raw = self.expand_params(ch.get("class") or "", ch_p)
                    h_cls = self.expand_class_name(h_cls_raw) if h_cls_raw else ""
                    if h_cls:
                        h_rec: Dict[str, Any] = {"class": h_cls}
                        pk = self.expand_params(ch.get("preference_key") or "", ch_p)
                        if pk:
                            h_rec["preference_key"] = pk
                        rp = self.expand_params(ch.get("reverse_preference") or "", ch_p)
                        if rp:
                            h_rec["reverse_preference"] = rp.lower() == "true"
                        if h_rec not in vstate["handlers"]:
                            vstate["handlers"].append(h_rec)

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
        self._catalog_cache: Optional[List[Dict[str, Any]]] = None
        self._subtype_cache: Optional[Tuple[Dict[Tuple[str, str], str], List[Dict[str, str]]]] = None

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
        if self._subtype_cache is not None:
            return self._subtype_cache
        by_key: Dict[Tuple[str, str], str] = {}
        subtypes: List[Dict[str, str]] = []
        method_target = self.reader.resolve_xml_ref_to_target("@xml/method", "xml")
        if not method_target:
            self._subtype_cache = (by_key, subtypes)
            return self._subtype_cache
        root = self.reader.parse_xml(method_target)
        if root is None:
            self._subtype_cache = (by_key, subtypes)
            return self._subtype_cache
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
        self._subtype_cache = (by_key, subtypes)
        return self._subtype_cache

    def _lang_matches_filter(self, ime_lang: Optional[str], lang_filters: Set[str]) -> bool:
        if not lang_filters or not ime_lang or "{" in ime_lang:
            return True
        nl = self.normalize_lang(ime_lang).lower()
        for lf in lang_filters:
            if nl == lf or nl.startswith(lf + "-") or lf.startswith(nl + "-"):
                return True
            if {nl, lf} <= {"mul-xi", "mul-x-ipa", "mul-latn-x-ipa"}:
                return True
        return False

    def discover_layouts(self, language_filters: Optional[Set[str]] = None) -> List[Dict[str, Any]]:
        """Scans IME and KeyboardGroup XMLs in the APK to catalog available keyboard layouts."""
        if not language_filters and self._catalog_cache is not None:
            return self._catalog_cache

        subtype_labels, _ = self._read_method_subtypes()
        candidate_targets = self.reader.get_ime_xml_candidates()

        records: List[Dict[str, Any]] = []
        seen_kbg_targets: Set[str] = set()
        ime_root_targets: List[str] = []

        for tgt in candidate_targets:
            root = self.reader.parse_xml(tgt)
            if root is None:
                continue
            rtag = _strip_ns(root.tag)
            has_ime = rtag in ("ime", "imes") or any(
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
                    kb_defs = collect_kb_defs_under_group(ch, ch_p, ch_st)
                    raw_variant = (kbg_attrs.get("variant") or ch_p.get("variant") or "").strip()
                    if not raw_variant:
                        continue
                    variant = raw_variant
                    raw_lang = ime_meta.get("language") or ch_p.get("language") or "en-US"
                    if raw_lang.startswith("@") and self.reader:
                        raw_lang = self.reader.resolve_string(raw_lang) or raw_lang
                    lang = self.normalize_lang(raw_lang)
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
                        if short in ("language", "string_id") and exp.startswith("@") and self.reader:
                            exp = self.reader.resolve_string(exp) or exp
                        local_meta[short] = exp
                        local_params[short] = exp
                    if language_filters and not self._lang_matches_filter(local_meta.get("language"), language_filters):
                        continue
                    collect_groups_from_ime(ch, local_params, ch_st, local_meta)

        for tgt in sorted(ime_root_targets):
            root = self.reader.parse_xml(tgt)
            if root is None:
                continue
            can_ref = self.reader.target_to_canonical_ref(tgt)
            root_params = {k.split("}", 1)[-1]: v for k, v in root.attrib.items()}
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
                    if short in ("language", "string_id") and exp.startswith("@") and self.reader:
                        exp = self.reader.resolve_string(exp) or exp
                    ime_params[short] = exp
                    ime_meta[short] = exp
                if language_filters and not self._lang_matches_filter(ime_meta.get("language"), language_filters):
                    continue
                collect_groups_from_ime(ime_el, ime_params, (tgt,), ime_meta)

        if not language_filters:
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

            self._catalog_cache = records

        return records

    def select_layouts(
        self,
        selectors: Optional[List[str]] = None,
        language: Optional[str] = None,
        variant: Optional[str] = None,
        all_matches: bool = False,
    ) -> List[Dict[str, Any]]:
        """Matches discovered APK layouts by selector ('en-US:qwerty', variant, string_id, or @xml/...)."""
        norm_lang_filter = self.normalize_lang(language).lower() if language else None
        lang_hints: Optional[Set[str]] = None
        if norm_lang_filter:
            lang_hints = {norm_lang_filter}
        elif selectors and all(":" in s and not s.startswith("@") and s.split(":", 1)[0].strip() for s in selectors):
            lang_hints = {self.normalize_lang(s.split(":", 1)[0].strip()).lower() for s in selectors}

        catalog = self.discover_layouts(language_filters=lang_hints)
        if lang_hints and not catalog:
            catalog = self.discover_layouts()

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
            if len(matches) > 1 and not all_matches and (sel is not None or norm_lang_filter is not None):
                target_lang_exact = None
                if sel is not None and ":" in sel and not sel.startswith("@") and sel.split(":")[0]:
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
        queue: deque = deque(start_refs)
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
            ref_or_tgt, params = queue.popleft()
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
        shared_ime_elems: Dict[str, List[ET.Element]] = {}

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
                            bucket = shared_ime_elems.setdefault(ime_rel, [])
                            ime_el = all_imes[rec["ime_index"]]
                            if ime_el not in bucket:
                                bucket.append(ime_el)
                        elif ime_rel not in written_files and ime_rel not in shared_ime_elems:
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

        for ime_rel, ime_elems in shared_ime_elems.items():
            pruned_root = ET.Element("framework")
            pruned_imes = ET.SubElement(pruned_root, "imes")
            for ime_el in ime_elems:
                pruned_imes.append(ime_el)
            written_files[ime_rel] = _serialize_xml_tree(pruned_root)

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
        "UNDO": "UNDO",
        "REDO": "REDO",
        "DPAD_LEFT": "DPAD_LEFT",
        "DPAD_RIGHT": "DPAD_RIGHT",
        "DPAD_UP": "DPAD_UP",
        "DPAD_DOWN": "DPAD_DOWN",
        "DPAD_CENTER": "DPAD_CENTER",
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
        sk_attrs = sk.get("attrs", {})
        ss_raw = (sk_attrs.get("slide_sensitivity") or "").strip().upper()
        if ss_raw in ("LESS", "NORMAL", "MORE") and ss_raw != "NORMAL":
            dyn_info["slide_sensitivity"] = ss_raw
        mt_raw = (sk_attrs.get("multi_touch") or "").strip().lower()
        if mt_raw == "false":
            dyn_info["multi_touch"] = False
        pt_raw = _unescape_aapt_literal(sk_attrs.get("popup_timing") or "")
        if reader and pt_raw.startswith("@string/"):
            pt_raw = reader.resolve_string(pt_raw) or pt_raw
        if pt_raw in ("ON_TOUCH", "ON_GESTURE") and pt_raw != "ON_TOUCH":
            dyn_info["popup_timing"] = pt_raw
        icons_list = sk.get("icons") or []
        is_cmd_icon_key = (
            bool(icons_list)
            and (
                not lbl_text
                or press_kc.upper() in ("SWITCH_KEYBOARD", "OPEN_EXTENSION", "UNDO", "REDO", "DPAD_CENTER", "DPAD_LEFT", "DPAD_RIGHT", "DPAD_UP", "DPAD_DOWN")
            )
            and press_kc.upper() in ("SWITCH_KEYBOARD", "OPEN_EXTENSION", "UNDO", "REDO", "DPAD_CENTER", "DPAD_LEFT", "DPAD_RIGHT", "DPAD_UP", "DPAD_DOWN", "")
        )
        if is_cmd_icon_key and icons_list[0].get("value"):
            dyn_info["icon"] = icons_list[0]["value"]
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
            elif is_cmd_icon_key and not lbl_text:
                char_val = ""
                dyn_info["data"] = raw_press_data
                dyn_info["label"] = ""
            else:
                char_val, vis_split_lbl = _split_diacritic_char_and_label(resolved_ch, lbl_text if lbl_text != "" else None)
                if lbl_text != "" and lbl_text != char_val:
                    dyn_info["label"] = lbl_text
                elif vis_split_lbl and vis_split_lbl != char_val and "\u25cc" in resolved_ch:
                    dyn_info["label"] = vis_split_lbl
        else:
            char_val = lbl_text

        if not char_val and not is_cmd_icon_key and press_kc.startswith("KEYCODE_") and len(press_kc) == 9:
            c = press_kc[-1]
            char_val = c.lower() if c.isalpha() else c

        press_pop_lay = (press_act or {}).get("popup_layout") or ""
        if "popup_bubble_ja_support" in press_pop_lay or "0x7f0e0614" in press_pop_lay.lower():
            dyn_info["flick_popup"] = True
            if press_popup_lbl:
                c_tok = press_popup_lbl.split(" ")[0].replace("\u00a0", " ")
                vis_base = lbl_text or char_val
                if c_tok and c_tok != vis_base:
                    dyn_info["flick_center_label"] = c_tok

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
                g_intent = _normalize_intention_token(_unescape_aapt_literal(act.get("intention", "")))
                if akc in self._REVERSE_GESTURES:
                    gestures[prop] = self._REVERSE_GESTURES[akc]
                elif raw_adata is not None and str(raw_adata) != "":
                    raw_g = resolve_item_str(raw_adata)
                    lbl_g = resolve_item_str(raw_albl)
                    res_g, _ = self._resolve_dynamic_token(raw_g, lbl_g, dynamic_data)
                    gestures[prop] = res_g
                    raw_akc = (act.get("keycode") or "").strip()
                    gm: Dict[str, Any] = {}
                    if raw_akc and raw_akc.upper() not in ("PLAIN_TEXT", "ALPHABET", "KEYCODE_UNKNOWN"):
                        gm["keycode"] = raw_akc
                    elif raw_akc.upper() in ("PLAIN_TEXT", "ALPHABET"):
                        def_g_kc = "ALPHABET" if (res_g and all(c.isalpha() or unicodedata.category(c).startswith("M") for c in res_g)) else "PLAIN_TEXT"
                        if raw_akc.upper() != def_g_kc:
                            gm["keycode"] = raw_akc.upper()
                    if g_intent:
                        def_g_int = "DECODE" if (raw_akc.upper() in ("ALPHABET", "DEAD_KEY", "ALPHABET_LONG_PRESS") or gm.get("keycode", raw_akc).isdigit()) else "COMMIT"
                        if g_intent != def_g_int or raw_akc.upper() not in ("PLAIN_TEXT", "ALPHABET", ""):
                            gm["intention"] = g_intent
                    if lbl_g and lbl_g != res_g:
                        gm["label"] = lbl_g
                    if gm:
                        dyn_info.setdefault("gesture_meta", {})[prop] = gm
                elif akc:
                    if akc in self._REVERSE_GESTURES and not g_intent and not (act.get("popup_layout")):
                        gestures[prop] = self._REVERSE_GESTURES[akc]
                    else:
                        gestures[prop] = ""
                        gm_empty: Dict[str, Any] = {"keycode": akc}
                        if g_intent:
                            gm_empty["intention"] = g_intent
                        lbl_g = resolve_item_str(raw_albl)
                        if lbl_g:
                            gm_empty["label"] = lbl_g
                        dyn_info.setdefault("gesture_meta", {})[prop] = gm_empty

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
        if "label" in dyn_info and dyn_info["label"] != char_val:
            kdict["label"] = dyn_info["label"]
        if dyn_info.get("icon"):
            kdict["icon"] = dyn_info["icon"]
        if dyn_info.get("data"):
            kdict["data"] = dyn_info["data"]
        if dyn_info.get("slide_sensitivity"):
            kdict["slide_sensitivity"] = dyn_info["slide_sensitivity"]
        if "multi_touch" in dyn_info:
            kdict["multi_touch"] = dyn_info["multi_touch"]
        if dyn_info.get("popup_timing"):
            kdict["popup_timing"] = dyn_info["popup_timing"]
        if dyn_info.get("flick_popup"):
            kdict["flick_popup"] = True
            if dyn_info.get("flick_center_label"):
                kdict["flick_center_label"] = dyn_info["flick_center_label"]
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
        if press_kc and press_kc not in (default_kc, "KEYCODE_UNKNOWN"):
            kdict["keycode"] = press_kc
        eff_kc = (press_kc or default_kc).upper()
        nat_intent = "DECODE" if eff_kc in ("ALPHABET", "DEAD_KEY", "ALPHABET_LONG_PRESS") else "COMMIT"
        p_intent = dyn_info.get("press_intention")
        if p_intent and p_intent != nat_intent:
            kdict["intention"] = p_intent

        if allow_layers:
            auto_sp = _uppercase_popup_items(popups) if popups else []
            base_plbls = dyn_info.get("popup_labels") or []
            auto_spl = _uppercase_popup_items(base_plbls) if base_plbls else []

            shift_kid = mappings["SHIFT"].get(view_id) if has_active_shift else None
            if shift_kid and shift_kid != sk_id and shift_kid in softkeys:
                s_char, s_kc, _, s_popups, _, s_dyn = self._extract_softkey_char_and_popups(softkeys[shift_kid], reader, dynamic_data)
                if s_char and s_char != char_val:
                    kdict["shift_char"] = s_char
                if "label" in s_dyn and s_dyn["label"] != kdict.get("label", s_char):
                    kdict["shift_label"] = s_dyn["label"]
                elif "label" in kdict and s_char == char_val and "label" not in s_dyn:
                    kdict["shift_label"] = s_char
                if s_kc and s_kc != eff_kc and s_kc != "KEYCODE_UNKNOWN":
                    kdict["shift_keycode"] = s_kc
                s_intent = s_dyn.get("press_intention")
                if s_intent and s_intent != p_intent:
                    kdict["shift_intention"] = s_intent
                s_popups = s_popups or []
                if s_popups != auto_sp:
                    kdict["shift_popup"] = s_popups
                    default_spl = _split_diacritic_popups(s_popups, None)[1]
                else:
                    default_spl = auto_spl
                s_plbls = s_dyn.get("popup_labels") or []
                if s_popups and s_plbls != default_spl:
                    kdict["shift_popup_labels"] = s_plbls
            elif has_active_shift and len(char_val) == 1 and char_val.isalpha() and char_val.upper() != char_val:
                kdict["shift_char"] = char_val.upper()

            ref_sp = kdict.get("shift_popup", auto_sp)
            ref_spl = kdict.get("shift_popup_labels", (_split_diacritic_popups(ref_sp, None)[1] if "shift_popup" in kdict else auto_spl))
            ref_s_char = kdict.get("shift_char", char_val)
            ref_s_kc = kdict.get("shift_keycode", eff_kc)
            ref_s_intent = kdict.get("shift_intention", p_intent)
            ref_s_lbl = kdict.get("shift_label", kdict.get("label", ref_s_char))
            caps_kid = mappings["CAPS"].get(view_id) if has_active_shift else None
            if caps_kid and caps_kid not in (sk_id, shift_kid) and caps_kid in softkeys:
                c_char, c_kc, _, c_popups, _, c_dyn = self._extract_softkey_char_and_popups(softkeys[caps_kid], reader, dynamic_data)
                if c_char and c_char != ref_s_char:
                    kdict["caps_char"] = c_char
                if "label" in c_dyn and c_dyn["label"] != ref_s_lbl:
                    kdict["caps_label"] = c_dyn["label"]
                if c_kc and c_kc != ref_s_kc and c_kc != "KEYCODE_UNKNOWN":
                    kdict["caps_keycode"] = c_kc
                c_intent = c_dyn.get("press_intention")
                if c_intent and c_intent != ref_s_intent:
                    kdict["caps_intention"] = c_intent
                c_popups = c_popups or []
                if c_popups != ref_sp:
                    kdict["caps_popup"] = c_popups
                    default_cpl = _split_diacritic_popups(c_popups, None)[1]
                else:
                    default_cpl = ref_spl
                c_plbls = c_dyn.get("popup_labels") or []
                if c_popups and c_plbls != default_cpl:
                    kdict["caps_popup_labels"] = c_plbls

            alt_kid = mappings["ALT"].get(view_id)
            if alt_kid and alt_kid != sk_id and alt_kid in softkeys:
                a_char, _, _, _, _, _ = self._extract_softkey_char_and_popups(softkeys[alt_kid], reader, dynamic_data)
                if a_char and a_char != char_val:
                    kdict["alt_char"] = a_char

        for gprop, gval in gestures.items():
            kdict[gprop] = gval
        if dyn_info.get("gesture_meta"):
            kdict["gesture_meta"] = dyn_info["gesture_meta"]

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

        init_layout_tgt = (reader.resolve_xml_ref_to_target(layout_ref, "layout") or layout_ref) if (reader and layout_ref) else ""
        init_stack: Tuple[str, ...] = (init_layout_tgt,) if init_layout_tgt else ()

        def resolve_includes(node: ET.Element, stack: Tuple[str, ...] = ()) -> List[Tuple[ET.Element, Tuple[str, ...]]]:
            tag = _strip_ns(node.tag)
            if tag == "include":
                lref = _get_elem_attr(node, "layout")
                if lref and reader:
                    tgt = reader.resolve_xml_ref_to_target(lref, "layout") or lref
                    if tgt not in stack:
                        sub = reader.parse_xml(tgt)
                        if sub is not None:
                            next_stack = stack + (tgt,)
                            if _strip_ns(sub.tag) == "merge":
                                out: List[Tuple[ET.Element, Tuple[str, ...]]] = []
                                for ch in sub:
                                    if isinstance(ch.tag, str):
                                        out.extend(resolve_includes(ch, next_stack))
                                return out
                            # Carry id override if specified on <include>
                            inc_id = _get_elem_attr(node, "id", ANDROID_NS)
                            if inc_id and not _get_elem_attr(sub, "id", ANDROID_NS):
                                sub = copy.deepcopy(sub)
                                sub.set(f"{{{ANDROID_NS}}}id", inc_id)
                            return resolve_includes(sub, next_stack)
                return []
            return [(node, stack)]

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

        def get_orient(el: ET.Element) -> str:
            o = (_get_elem_attr(el, "orientation", ANDROID_NS) or "").lower()
            if not o and el.get("style") and reader:
                o = (reader.resolve_style_attrs(el.get("style") or "").get("orientation") or "").lower()
            return o

        def collect_horizontal_items(
            nodes: List[Tuple[ET.Element, Tuple[str, ...]]],
            is_expanded_row: bool,
            out_rows: List[List[Tuple[str, float]]],
        ) -> Tuple[List[Tuple[str, float]], float]:
            kept_items: List[Tuple[str, float]] = []
            omitted_w = 0.0
            for ch, ch_stack in nodes:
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
                if vis == "gone":
                    continue
                # Flatten inline non-SoftKeyView horizontal sub-containers (e.g., symbol bottom row inner LinearLayout)
                if get_orient(ch) == "vertical":
                    walk_containers(ch, out_rows, ch_stack)
                else:
                    sub_children: List[Tuple[ET.Element, Tuple[str, ...]]] = []
                    for sc in ch:
                        if isinstance(sc.tag, str):
                            sub_children.extend(resolve_includes(sc, ch_stack))
                    sub_kept, sub_omit = collect_horizontal_items(sub_children, False, out_rows)
                    kept_items.extend(sub_kept)
                    omitted_w += sub_omit
            return kept_items, omitted_w

        def collect_vertical_child_weight(ch: ET.Element) -> float:
            # In vertical LinearLayouts, slot height comes from layout_weight (or weight if positive)
            w = get_weight(ch, 1.0)
            return w if w > 0 else 1.0

        def walk_containers(
            container: ET.Element,
            target_rows: Optional[List[List[Tuple[str, float]]]] = None,
            stack: Tuple[str, ...] = (),
        ) -> None:
            if get_vis(container) == "gone":
                return
            out_rows = extracted_rows if target_rows is None else target_rows
            children: List[Tuple[ET.Element, Tuple[str, ...]]] = []
            for ch in container:
                if isinstance(ch.tag, str):
                    children.extend(resolve_includes(ch, stack))

            has_softkey_view = any(_strip_ns(c.tag).endswith("SoftKeyView") for c, _ in children)
            orient = get_orient(container)
            is_expanded_row = "ExpandedChild" in _strip_ns(container.tag)

            if orient == "vertical":
                for ch, ch_stack in children:
                    if get_vis(ch) == "gone":
                        continue
                    ctag = _strip_ns(ch.tag)
                    if ctag.endswith("SoftKeyView"):
                        kept, _ = collect_horizontal_items([(ch, ch_stack)], False, out_rows)
                        if kept:
                            out_rows.append(kept)
                    elif ctag == "Space":
                        continue
                    else:
                        walk_containers(ch, out_rows, ch_stack)
                return

            if has_softkey_view or orient == "horizontal" or is_expanded_row:
                if orient == "horizontal" and not has_softkey_view and not is_expanded_row and len(children) >= 2:
                    col_entries: List[Tuple[float, List[Tuple[float, List[Tuple[str, float]]]]]] = []
                    multi_row_cols = 0
                    for ch, ch_stack in children:
                        if get_vis(ch) == "gone":
                            continue
                        # Capture direct vertical slots & sub-rows with vertical weight spans when available
                        c_rows: List[List[Tuple[str, float]]] = []
                        walk_containers(ch, c_rows, ch_stack)
                        if c_rows:
                            cw = get_weight(ch, 1.0)
                            # Try reading vertical weights of direct vertical children if single FrameLayout->vertical LinearLayout
                            col_v = ch
                            while col_v is not None and _strip_ns(col_v.tag) in ("FrameLayout", "merge"):
                                sub_ch = [sc for sc in col_v if isinstance(sc.tag, str) and _strip_ns(sc.tag) != "ImageView"]
                                col_v = sub_ch[0] if len(sub_ch) == 1 else None
                            v_weights = []
                            if col_v is not None and get_orient(col_v) == "vertical":
                                for sc in col_v:
                                    if isinstance(sc.tag, str) and get_vis(sc) != "gone":
                                        v_weights.append(collect_vertical_child_weight(sc))
                            weighted_rows: List[Tuple[float, List[Tuple[str, float]]]] = []
                            if len(v_weights) == len(c_rows):
                                tot_vh = sum(v_weights) or float(len(c_rows))
                                acc = 0.0
                                for vw, cr in zip(v_weights, c_rows):
                                    mid = (acc + vw * 0.5) / tot_vh
                                    weighted_rows.append((mid, cr))
                                    acc += vw
                            else:
                                for r_i, cr in enumerate(c_rows):
                                    weighted_rows.append(((r_i + 0.5) / float(len(c_rows)), cr))
                            col_entries.append((cw if cw > 0 else 1.0, weighted_rows))
                            if len(c_rows) >= 2:
                                multi_row_cols += 1
                    if multi_row_cols >= 2:
                        max_r = max(len(cr) for _, cr in col_entries)
                        merged_rows: List[List[Tuple[str, float]]] = [[] for _ in range(max_r)]
                        for cw, w_rows in col_entries:
                            k = len(w_rows)
                            for r_i, (mid_frac, c_row) in enumerate(w_rows):
                                target_r = r_i if k == max_r else min(max_r - 1, max(0, int(round(mid_frac * max_r - 0.5))))
                                row_sum = sum(w for _, w in c_row if w > 0) or float(len(c_row) or 1)
                                for vid, vw in c_row:
                                    merged_rows[target_r].append((vid, (vw / row_sum) * cw))
                        for mr in merged_rows:
                            if mr:
                                out_rows.append(mr)
                        return

                exp_child_ref = _get_elem_attr(container, "expandedChild")
                exp_child_id = reader.normalize_id(exp_child_ref) if (reader and exp_child_ref) else ""
                kept, omitted_weight = collect_horizontal_items(children, is_expanded_row, out_rows)

                if kept:
                    if is_expanded_row and exp_child_id and omitted_weight > 0:
                        kept = [
                            (vid, w + omitted_weight if vid == exp_child_id else w)
                            for vid, w in kept
                        ]
                    out_rows.append(kept)
                return

            for ch, ch_stack in children:
                walk_containers(ch, out_rows, ch_stack)

        walk_containers(layout_root, stack=init_stack)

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
            if m.get("ime_class"):
                spec["ime_class"] = m["ime_class"]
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
        if m.get("kb_type", "prime") == "prime":
            if body_view.get("override_handlers"):
                spec["override_motion_handlers"] = True
            if body_view.get("handlers"):
                spec["motion_event_handlers"] = [dict(h) for h in body_view["handlers"]]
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
                        reader._xml_cache[os.path.abspath(body_layout_override)] = (b_elem, set(), False)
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
            sels = layout_selectors or None
            entries = extractor.select_layouts(
                selectors=sels,
                language=language_override,
                variant=None,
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
                        "ime_class": entry.get("ime_class") or "",
                        "source_variant": var,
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
# Direct Binary APK Helpers (Framework Attrs, AXML Compiler, DEX & ARSC)
# ==============================================================================

_FW_FRAMEWORK_CACHE: Dict[str, Dict[str, Any]] = {}
_DEFAULT_FW_CANDIDATES = (
    os.path.expanduser("~/.local/share/apktool/framework/1.apk"),
    os.path.expanduser("~/Library/apktool/framework/1.apk"),
    os.path.join(os.environ.get("LOCALAPPDATA", ""), "apktool", "framework", "1.apk") if os.environ.get("LOCALAPPDATA") else "",
    os.path.expanduser("~/AppData/Local/apktool/framework/1.apk"),
    "/system/framework/framework-res.apk",
)
_DEFAULT_FW_PATH = next((p for p in _DEFAULT_FW_CANDIDATES if p and os.path.isfile(p)), _DEFAULT_FW_CANDIDATES[0])

_DEX_INSN_WIDTHS: List[int] = [1] * 256
for _op in range(0x00, 0x3E):
    if _op in (0x02, 0x05, 0x08, 0x13, 0x15, 0x16, 0x19, 0x1A, 0x1C, 0x1F, 0x20, 0x22, 0x23, 0x29, 0x2D, 0x2E, 0x2F, 0x30, 0x31) or (0x32 <= _op <= 0x3D):
        _DEX_INSN_WIDTHS[_op] = 2
    elif _op in (0x03, 0x06, 0x09, 0x14, 0x17, 0x1B, 0x24, 0x25, 0x26, 0x2A, 0x2B, 0x2C):
        _DEX_INSN_WIDTHS[_op] = 3
    elif _op == 0x18:
        _DEX_INSN_WIDTHS[_op] = 5
for _op in range(0x44, 0x6E):
    _DEX_INSN_WIDTHS[_op] = 2
for _op in range(0x6E, 0x73):
    _DEX_INSN_WIDTHS[_op] = 3
for _op in range(0x74, 0x79):
    _DEX_INSN_WIDTHS[_op] = 3
for _op in range(0x90, 0xB0):
    _DEX_INSN_WIDTHS[_op] = 2
for _op in range(0xD0, 0xE3):
    _DEX_INSN_WIDTHS[_op] = 2
_DEX_INSN_WIDTHS[0xFA] = 4
_DEX_INSN_WIDTHS[0xFB] = 4
_DEX_INSN_WIDTHS[0xFC] = 3
_DEX_INSN_WIDTHS[0xFD] = 3
_DEX_INSN_WIDTHS[0xFE] = 2
_DEX_INSN_WIDTHS[0xFF] = 2


def _encode_strpool_len(n: int, utf8: bool) -> bytes:
    """Encodes a ResStringPool length prefix (UTF-8 or UTF-16)."""
    if utf8:
        if n < 0x80:
            return bytes([n])
        return bytes([0x80 | ((n >> 8) & 0x7F), n & 0xFF])
    if n < 0x8000:
        return struct.pack("<H", n)
    return struct.pack("<HH", 0x8000 | ((n >> 16) & 0x7FFF), n & 0xFFFF)


def _encode_strpool_chunk(strings: List[str], utf8: bool = True) -> bytes:
    """Encodes an unstyled Android RES_STRING_POOL_TYPE (0x0001) chunk aligned to 4 bytes."""
    scnt = len(strings)
    hdr_sz = 28
    offsets: List[int] = []
    data = bytearray()
    if utf8:
        for s in strings:
            offsets.append(len(data))
            raw = s.encode("utf-8", errors="surrogatepass")
            # UTF-16 code-unit length for Dalvik/Android UTF-8 pool header
            u16_len = len(s.encode("utf-16-le", errors="surrogatepass")) // 2
            data.extend(_encode_strpool_len(u16_len, True))
            data.extend(_encode_strpool_len(len(raw), True))
            data.extend(raw)
            data.append(0)
        flags = 0x0100
    else:
        for s in strings:
            offsets.append(len(data))
            raw = s.encode("utf-16-le", errors="surrogatepass")
            data.extend(_encode_strpool_len(len(raw) // 2, False))
            data.extend(raw)
            data.extend(b"\x00\x00")
        flags = 0

    while len(data) & 3:
        data.append(0)
    soff = hdr_sz + 4 * scnt
    csz = soff + len(data)
    header = struct.pack("<HHIIIIII", 0x0001, hdr_sz, csz, scnt, 0, flags, soff, 0)
    off_bytes = struct.pack(f"<{scnt}I", *offsets) if scnt else b""
    return header + off_bytes + bytes(data)


def _load_android_framework_info(fw_apk_path: str = _DEFAULT_FW_PATH) -> Dict[str, Any]:
    """Loads Android framework attribute IDs, formats, enum/flag values, and @android:* refs from 1.apk."""
    cached = _FW_FRAMEWORK_CACHE.get(fw_apk_path)
    if cached is not None:
        return cached

    attr_name_to_rid: Dict[str, int] = {name: rid for rid, name in ANDROID_FRAMEWORK_ATTRS.items()}
    attr_id_to_name: Dict[int, str] = dict(ANDROID_FRAMEWORK_ATTRS)
    attr_formats: Dict[int, int] = {}
    attr_enums: Dict[int, Dict[str, int]] = {}
    for rid, val_map in ANDROID_ENUM_ATTRS.items():
        attr_enums[rid] = {str(vname): int(vint) for vint, vname in val_map.items()}
        attr_formats[rid] = 0x20000 if rid in (0x01010009, 0x010100AF, 0x01010097) else 0x10000
    res_ref_to_rid: Dict[str, int] = {}

    if not os.path.isfile(fw_apk_path) and fw_apk_path == _DEFAULT_FW_PATH:
        for cand_fw in _DEFAULT_FW_CANDIDATES:
            if cand_fw and os.path.isfile(cand_fw):
                fw_apk_path = cand_fw
                break

    if os.path.isfile(fw_apk_path):
        try:
            with zipfile.ZipFile(fw_apk_path, "r") as zf:
                arsc = zf.read("resources.arsc")
            if len(arsc) >= 12 and _UNPACK_H(arsc, 0)[0] == 0x0002:
                _t, thsz, tsz, _pcnt = struct.unpack_from("<HHII", arsc, 0)
                pos = thsz
                limit = min(tsz, len(arsc))
                while pos + 8 <= limit:
                    ct, chsz, csz = _UNPACK_HHI(arsc, pos)
                    if csz < 8:
                        break
                    if ct == 0x0200 and pos + 280 <= limit:
                        pid = _UNPACK_I(arsc, pos + 8)[0]
                        ts_off = _UNPACK_I(arsc, pos + 268)[0]
                        ks_off = _UNPACK_I(arsc, pos + 276)[0]
                        tpool = _decode_strpool_strings(arsc[pos + ts_off : pos + ks_off]) if ts_off else []
                        kpool = _LazyStringPool(arsc, pos + ks_off) if ks_off else None
                        kcnt = len(kpool) if kpool is not None else 0
                        id_map: Dict[int, str] = {}
                        raw_attr_maps: List[Tuple[int, List[Tuple[int, int]]]] = []
                        sub = pos + chsz
                        pkg_end = pos + csz
                        while sub + 8 <= pkg_end:
                            st, shsz, scsz = _UNPACK_HHI(arsc, sub)
                            if scsz < 8:
                                break
                            if st == 0x0201 and sub + 20 <= pkg_end:
                                tid = arsc[sub + 8]
                                tflags = arsc[sub + 9]
                                ecnt, estart = _UNPACK_II(arsc, sub + 12)
                                tname = tpool[tid - 1] if 0 < tid <= len(tpool) else ""
                                base = sub + estart
                                send = sub + scsz
                                if tflags & 1:
                                    ps = struct.unpack_from(f"<{ecnt * 2}H", arsc, sub + shsz)
                                    pairs_iter = ((ps[2 * k], ps[2 * k + 1] * 4) for k in range(ecnt))
                                elif tflags & 2:
                                    hs = struct.unpack_from(f"<{ecnt}H", arsc, sub + shsz)
                                    pairs_iter = ((i, o * 4) for i, o in enumerate(hs) if o != 0xFFFF)
                                else:
                                    offs_r = struct.unpack_from(f"<{ecnt}I", arsc, sub + shsz)
                                    pairs_iter = ((i, o) for i, o in enumerate(offs_r) if o != 0xFFFFFFFF)
                                for eidx, rel in pairs_iter:
                                    ep = base + rel
                                    if ep + 8 > send:
                                        continue
                                    f0, f1 = _UNPACK_HH(arsc, ep)
                                    is_compact = bool(f1 & 0x0008)
                                    if is_compact:
                                        kidx = f0
                                        eflags = f1 & 0xFF
                                    else:
                                        kidx = _UNPACK_I(arsc, ep + 4)[0]
                                        eflags = f1
                                    if not (0 <= kidx < kcnt):
                                        continue
                                    kname = kpool[kidx]
                                    if not kname:
                                        continue
                                    rid = (pid << 24) | (tid << 16) | eidx
                                    if tname:
                                        res_ref_to_rid.setdefault(f"@android:{tname}/{kname}", rid)
                                    if tname == "id":
                                        id_map[rid] = kname
                                    elif tname == "attr":
                                        attr_name_to_rid.setdefault(kname, rid)
                                        attr_id_to_name.setdefault(rid, kname)
                                        if (not is_compact) and (eflags & 0x0001) and ep + 16 <= send:
                                            _pr, mcnt = _UNPACK_II(arsc, ep + 8)
                                            items_list: List[Tuple[int, int]] = []
                                            ip = ep + 16
                                            for _ in range(mcnt):
                                                if ip + 12 > send:
                                                    break
                                                iname, _isz, _ir0, _idt, idata = _UNPACK_IHBBI(arsc, ip)
                                                items_list.append((iname, idata))
                                                ip += 12
                                            raw_attr_maps.append((rid, items_list))
                            sub += scsz
                        for arid, items_list in raw_attr_maps:
                            enums: Dict[str, int] = attr_enums.setdefault(arid, {})
                            for iname, idata in items_list:
                                if iname == 0x01000000:
                                    attr_formats[arid] = idata
                                elif iname in id_map:
                                    enums[id_map[iname]] = idata
                        break
                    pos += csz
        except Exception:
            pass

    info = {
        "attr_name_to_rid": attr_name_to_rid,
        "attr_id_to_name": attr_id_to_name,
        "attr_formats": attr_formats,
        "attr_enums": attr_enums,
        "res_ref_to_rid": res_ref_to_rid,
    }
    _FW_FRAMEWORK_CACHE[fw_apk_path] = info
    return info


_DIMEN_UNIT_RE = re.compile(r"^([+-]?(?:\d+(?:\.\d*)?|\.\d+))\s*(px|dip|dp|sp|pt|in|mm|%p|%)\s*$")
_DIMEN_UNITS = {"px": 0, "dp": 1, "dip": 1, "sp": 2, "pt": 3, "in": 4, "mm": 5}
_FRAC_UNITS = {"%": 0, "%p": 1}


def _encode_complex_dimen(val_str: str) -> Optional[Tuple[int, int]]:
    """Encodes an Android dimension (dp/sp/px/pt/in/mm) or fraction (%/%p) into (dt, uint32)."""
    m = _DIMEN_UNIT_RE.match(val_str)
    if not m:
        return None
    fval = float(m.group(1))
    unit_s = m.group(2)
    if unit_s in _FRAC_UNITS:
        dt = 0x06
        unit_idx = _FRAC_UNITS[unit_s]
        fval /= 100.0
    else:
        dt = 0x05
        unit_idx = _DIMEN_UNITS[unit_s]

    if fval == 0.0:
        return dt, unit_idx & 0xF
    best_radix = 3
    best_mant = 0
    for radix, shift in ((0, 0), (1, 7), (2, 15), (3, 23)):
        scaled = fval * (1 << shift)
        if abs(scaled) <= 0x7FFFFF:
            if radix == 0 and abs(scaled - round(scaled)) > 1e-5:
                continue
            best_radix = radix
            best_mant = int(round(scaled))
            if abs(scaled - round(scaled)) < 1e-5 or radix == 3:
                break
    packed = ((best_mant << 8) & 0xFFFFFF00) | ((best_radix & 0x3) << 4) | (unit_idx & 0xF)
    return dt, packed & 0xFFFFFFFF


def _resolve_axml_ref_token(
    token: str,
    name_to_rid: Dict[Tuple[str, str], int],
    fw_info: Dict[str, Any],
) -> Optional[int]:
    """Resolves @type/name, @android:type/name, @+id/name, or @0x... to a 32-bit resource ID."""
    s = token.strip()
    if s.startswith("@+"):
        s = "@" + s[2:]
    if not s.startswith("@"):
        return None
    if s in fw_info["res_ref_to_rid"]:
        return fw_info["res_ref_to_rid"][s]
    body = s[1:]
    if body.startswith("0x"):
        try:
            return int(body, 16)
        except ValueError:
            return None
    if "/" not in body:
        return None
    rtype, rname = body.split("/", 1)
    if rtype.startswith("android:"):
        fw_key = f"@android:{rtype[8:]}/{rname}"
        return fw_info["res_ref_to_rid"].get(fw_key)
    if rname.startswith("APKTOOL_DUMMYVAL_0x"):
        try:
            return int(rname[17:], 16)
        except ValueError:
            return None
    if rname.startswith("0x"):
        try:
            return int(rname, 16)
        except ValueError:
            return None
    return name_to_rid.get((rtype, rname))


_GBOARD_UNNS_FLOAT_ATTRS = frozenset({
    "candidate_text_size_ratio",
    "span",
    "best_candidate_width_percentile",
    "slider_display_scale",
})

_GBOARD_UNNS_INT_ATTRS = frozenset({
    "alpha",
    "long_press_delay",
    "touch_action_repeat_start_delay",
    "touch_action_repeat_interval",
    "icon_background_level",
    "merge_insertion_index",
    "merge_index",
    "merg_index",
    "max_item_per_row",
    "max_candidates_count",
    "default_sub_view_count",
    "offscreen_page_limit",
    "page_margin_ratio",
})


def _encode_axml_value(
    val: str,
    attr_rid: int,
    name_to_rid: Dict[Tuple[str, str], int],
    fw_info: Dict[str, Any],
    attr_name: str = "",
) -> Tuple[int, int, Optional[str]]:
    """Encodes an XML attribute string value into Android (dt, data_u32, raw_str_or_None)."""
    if val.startswith(("\\@", "\\?")):
        return 0x03, 0, val[1:]
    if val == "@null":
        return 0x01, 0, None
    if val.startswith("@"):
        rid = _resolve_axml_ref_token(val, name_to_rid, fw_info)
        if rid is not None:
            return 0x01, rid & 0xFFFFFFFF, None
        return 0x03, 0, val
    if val.startswith("?"):
        q = val[1:].strip()
        q_rid: Optional[int] = None
        if q.startswith("android:attr/"):
            q_rid = fw_info["attr_name_to_rid"].get(q[13:])
        elif q.startswith("android:"):
            q_rid = fw_info["attr_name_to_rid"].get(q[8:])
        elif q.startswith("attr/"):
            an = q[5:]
            if an.startswith("0x"):
                try:
                    q_rid = int(an, 16)
                except ValueError:
                    q_rid = None
            elif an.startswith("APKTOOL_DUMMYVAL_0x"):
                try:
                    q_rid = int(an[17:], 16)
                except ValueError:
                    q_rid = None
            else:
                q_rid = name_to_rid.get(("attr", an))
        elif q.startswith("0x"):
            try:
                q_rid = int(q, 16)
            except ValueError:
                q_rid = None
        else:
            q_rid = name_to_rid.get(("attr", q)) or fw_info["attr_name_to_rid"].get(q)
        if q_rid is not None:
            return 0x02, q_rid & 0xFFFFFFFF, None
        return 0x03, 0, val

    # Booleans work in both namespaced Android attributes and custom Gboard attributes
    if val == "true":
        return 0x12, 0xFFFFFFFF, None
    if val == "false":
        return 0x12, 0x00000000, None

    if attr_rid == 0:
        # Gboard unnamespaced float attrs (e.g. candidate_text_size_ratio, span) MUST be TYPE_FLOAT (0x04),
        # because XmlBlock$Parser.getAttributeFloatValue() throws "not a float!" on TYPE_STRING.
        if attr_name in _GBOARD_UNNS_FLOAT_ATTRS:
            try:
                fbits = _UNPACK_I(struct.pack("<f", float(val)), 0)[0]
                return 0x04, fbits, None
            except ValueError:
                pass
        elif attr_name in _GBOARD_UNNS_INT_ATTRS:
            if val.startswith(("0x", "0X")):
                try:
                    return 0x11, int(val, 16) & 0xFFFFFFFF, None
                except ValueError:
                    pass
            elif val.lstrip("+-").isdigit() and val not in ("", "+", "-"):
                try:
                    return 0x10, int(val) & 0xFFFFFFFF, None
                except ValueError:
                    pass
        # Other unnamespaced Gboard attributes (e.g. variant, keycode, data="1") stay strings
        return 0x03, 0, val

    fmt_mask = fw_info["attr_formats"].get(attr_rid, 0)
    enums = fw_info["attr_enums"].get(attr_rid)
    if enums:
        if val in enums:
            dt_e = 0x11 if (fmt_mask & 0x20000) else 0x10
            return dt_e, enums[val] & 0xFFFFFFFF, None
        if "|" in val:
            parts = [p.strip() for p in val.split("|") if p.strip()]
            if parts and all(p in enums for p in parts):
                mask = 0
                for p in parts:
                    mask |= enums[p]
                return 0x11, mask & 0xFFFFFFFF, None

    if not ((fmt_mask & 0x02) and not (fmt_mask & 0x10)) and val.startswith("#") and len(val) in (4, 5, 7, 9):
        h = val[1:]
        try:
            if len(h) == 3:
                c = 0xFF000000 | (int(h[0], 16) * 0x110000) | (int(h[1], 16) * 0x1100) | (int(h[2], 16) * 0x11)
                return 0x1D, c, None
            if len(h) == 4:
                c = (int(h[0], 16) * 0x11000000) | (int(h[1], 16) * 0x110000) | (int(h[2], 16) * 0x1100) | (int(h[3], 16) * 0x11)
                return 0x1C, c, None
            if len(h) == 6:
                return 0x1D, 0xFF000000 | int(h, 16), None
            return 0x1C, int(h, 16) & 0xFFFFFFFF, None
        except ValueError:
            pass

    cdim = _encode_complex_dimen(val)
    if cdim is not None:
        need_bit = 0x40 if cdim[0] == 0x05 else 0x80
        if not ((fmt_mask & 0x02) and not (fmt_mask & need_bit)):
            return cdim[0], cdim[1], None

    if val.startswith("0x") and (fmt_mask & 0x20004):
        try:
            return 0x11, int(val, 16) & 0xFFFFFFFF, None
        except ValueError:
            pass

    if (fmt_mask & 0x20) and not (fmt_mask & 0x04):
        try:
            fbits = _UNPACK_I(struct.pack("<f", float(val)), 0)[0]
            return 0x04, fbits, None
        except ValueError:
            pass

    if (fmt_mask & 0x04) or not (fmt_mask & 0x02):
        if val.lstrip("+-").isdigit() and val not in ("", "+", "-"):
            try:
                return 0x10, int(val) & 0xFFFFFFFF, None
            except ValueError:
                pass
        if fmt_mask & 0x20:
            try:
                fbits = _UNPACK_I(struct.pack("<f", float(val)), 0)[0]
                return 0x04, fbits, None
            except ValueError:
                pass

    return 0x03, 0, val


def _encode_axml_bytes(
    root: ET.Element,
    name_to_rid: Dict[Tuple[str, str], int],
    fw_info: Dict[str, Any],
    orig_meta: Optional[Dict[int, Dict[str, Tuple[int, int, int, str]]]] = None,
    orig_formatted: Optional[Dict[int, Dict[str, str]]] = None,
) -> bytes:
    """Compiles an ElementTree XML tree into Android binary AXML (0x0003)."""
    rmap_pairs: List[Tuple[int, str]] = []
    rmap_seen: Dict[Tuple[int, str], int] = {}
    used_android = False
    used_app = False

    def resolve_attr(elem_id: int, raw_k: str, val: str) -> Tuple[str, str, int, int, int, Optional[str]]:
        nonlocal used_android, used_app
        if raw_k.startswith("{") and "}" in raw_k:
            ns, local = raw_k[1:].split("}", 1)
        elif raw_k.startswith("android:"):
            ns, local = ANDROID_NS, raw_k[8:]
        elif raw_k.startswith("app:"):
            ns, local = APP_NS, raw_k[4:]
        else:
            ns, local = "", raw_k

        if ns == ANDROID_NS:
            used_android = True
        elif ns == APP_NS:
            used_app = True

        em = orig_meta.get(elem_id) if orig_meta else None
        ef = orig_formatted.get(elem_id) if orig_formatted else None
        if em and ef and raw_k in em and ef.get(raw_k) == val:
            orig_rid, orig_dt, orig_data, orig_raw = em[raw_k]
            aname_use = local
            if orig_dt == 0x03:
                return ns, aname_use, orig_rid, 0x03, orig_data, orig_raw
            if orig_rid and local.startswith("attr_0x"):
                aname_use = orig_raw if (orig_raw and orig_raw != "0_resource_name_obfuscated") else local
            return ns, aname_use, orig_rid, orig_dt, orig_data, None

        if ns == ANDROID_NS:
            rid = fw_info["attr_name_to_rid"].get(local, 0)
            if not rid and local.startswith("attr_0x"):
                try:
                    rid = int(local[7:], 16)
                except ValueError:
                    rid = 0
        elif ns == APP_NS:
            rid = name_to_rid.get(("attr", local), 0)
            if not rid and local.startswith("attr_0x"):
                try:
                    rid = int(local[7:], 16)
                except ValueError:
                    rid = 0
        else:
            rid = 0

        dt, data, raw_s = _encode_axml_value(val, rid, name_to_rid, fw_info, local)
        return ns, local, rid, dt, data, raw_s

    # First pass: resolve all elements & collect RID-mapped attribute strings first
    resolved_nodes: Dict[int, List[Tuple[str, str, int, int, int, Optional[str]]]] = {}
    other_strings: Set[str] = set()

    def collect(elem: ET.Element) -> None:
        tag = elem.tag
        if tag.startswith("{") and "}" in tag:
            tns, tloc = tag[1:].split("}", 1)
            other_strings.add(tns)
            other_strings.add(tloc)
        else:
            other_strings.add(tag)

        eid = id(elem)
        alist = []
        for ak, av in elem.attrib.items():
            ns, aname, rid, dt, data, raw_s = resolve_attr(eid, ak, av)
            if ns:
                other_strings.add(ns)
            if rid != 0:
                rkey = (rid, aname)
                if rkey not in rmap_seen:
                    rmap_seen[rkey] = 1
                    rmap_pairs.append(rkey)
            else:
                other_strings.add(aname)
            if dt == 0x03 and raw_s is not None:
                other_strings.add(raw_s)
            alist.append((ns, aname, rid, dt, data, raw_s))
        alist.sort(key=lambda x: (0 if x[2] else 1, x[2], x[0], x[1]))
        resolved_nodes[eid] = alist
        if elem.text and elem.text.strip():
            other_strings.add(elem.text)
        for ch in elem:
            collect(ch)

    collect(root)
    if used_android:
        other_strings.add("android")
        other_strings.add(ANDROID_NS)
    if used_app:
        other_strings.add("app")
        other_strings.add(APP_NS)

    rmap_pairs.sort(key=lambda x: (x[0], x[1]))
    strings: List[str] = [an for _rid, an in rmap_pairs]
    rmap_ids: List[int] = [rid for rid, _an in rmap_pairs]
    rid_str_idx: Dict[Tuple[int, str], int] = {pair: idx for idx, pair in enumerate(rmap_pairs)}

    other_idx: Dict[str, int] = {}
    for s in sorted(other_strings):
        other_idx[s] = len(strings)
        strings.append(s)

    strpool_chunk = _encode_strpool_chunk(strings, utf8=True)
    rmap_chunk = struct.pack(f"<HHI{len(rmap_ids)}I", 0x0180, 8, 8 + 4 * len(rmap_ids), *rmap_ids)

    body = bytearray()
    line_no = 1
    ns_pairs: List[Tuple[int, int]] = []
    if used_android:
        ns_pairs.append((other_idx["android"], other_idx[ANDROID_NS]))
    if used_app:
        ns_pairs.append((other_idx["app"], other_idx[APP_NS]))
    for p_i, u_i in ns_pairs:
        body.extend(struct.pack("<HHIIIII", 0x0100, 16, 24, line_no, 0xFFFFFFFF, p_i, u_i))

    def emit(elem: ET.Element) -> None:
        nonlocal line_no
        line_no += 1
        tag = elem.tag
        if tag.startswith("{") and "}" in tag:
            tns, tloc = tag[1:].split("}", 1)
            tns_i = other_idx[tns]
            tloc_i = other_idx[tloc]
        else:
            tns_i = 0xFFFFFFFF
            tloc_i = other_idx[tag]

        alist = resolved_nodes[id(elem)]
        acnt = len(alist)
        id_i = 0
        cls_i = 0
        style_i = 0
        attr_bytes = bytearray()
        for idx, (ns, aname, rid, dt, data, raw_s) in enumerate(alist, 1):
            if (ns == ANDROID_NS and aname == "id") or (ns == "" and aname == "id"):
                if not id_i:
                    id_i = idx
            elif ns == "" and aname == "class" and not cls_i:
                cls_i = idx
            elif ns == "" and aname == "style" and not style_i:
                style_i = idx

            ans_i = other_idx[ns] if ns else 0xFFFFFFFF
            aname_i = rid_str_idx[(rid, aname)] if rid else other_idx[aname]
            if dt == 0x03 and raw_s is not None:
                s_i = other_idx[raw_s]
                raw_i = s_i
                val_data = s_i
            else:
                raw_i = 0xFFFFFFFF
                val_data = data & 0xFFFFFFFF
            attr_bytes.extend(struct.pack("<IIIHBBI", ans_i, aname_i, raw_i, 8, 0, dt & 0xFF, val_data))

        chunk_sz = 36 + len(attr_bytes)
        body.extend(
            struct.pack(
                "<HHIIIIIHHHHHH",
                0x0102, 16, chunk_sz, line_no, 0xFFFFFFFF, tns_i, tloc_i, 20, 20, acnt, id_i, cls_i, style_i,
            )
        )
        body.extend(attr_bytes)

        if elem.text and elem.text.strip():
            body.extend(struct.pack("<HHIIIIII", 0x0104, 16, 28, line_no, 0xFFFFFFFF, other_idx[elem.text], 0, 0))

        for ch in elem:
            emit(ch)

        body.extend(struct.pack("<HHIIIII", 0x0103, 16, 24, line_no, 0xFFFFFFFF, tns_i, tloc_i))

    emit(root)
    for p_i, u_i in reversed(ns_pairs):
        body.extend(struct.pack("<HHIIIII", 0x0101, 16, 24, line_no, 0xFFFFFFFF, p_i, u_i))

    total_sz = 8 + len(strpool_chunk) + len(rmap_chunk) + len(body)
    return struct.pack("<HHI", 0x0003, 8, total_sz) + strpool_chunk + rmap_chunk + bytes(body)


def _dex_read_uleb(buf: bytes, p: int) -> Tuple[int, int]:
    b0 = buf[p]
    p += 1
    if b0 < 0x80:
        return b0, p
    res = b0 & 0x7F
    sh = 7
    while True:
        b = buf[p]
        p += 1
        res |= (b & 0x7F) << sh
        if b < 0x80:
            return res, p
        sh += 7


def _dex_encode_uleb(v: int) -> bytes:
    out = bytearray()
    while True:
        b = v & 0x7F
        v >>= 7
        if v:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def _dex_mutf8_encode(s: str) -> bytes:
    """Encodes Python string as length-prefixed Android MUTF-8 entry."""
    out = bytearray()
    u16_len = 0
    for ch in s:
        cp = ord(ch)
        if cp == 0:
            out.extend(b"\xC0\x80")
            u16_len += 1
        elif cp <= 0x7F:
            out.append(cp)
            u16_len += 1
        elif cp <= 0x7FF:
            out.append(0xC0 | (cp >> 6))
            out.append(0x80 | (cp & 0x3F))
            u16_len += 1
        elif cp <= 0xFFFF:
            out.append(0xE0 | (cp >> 12))
            out.append(0x80 | ((cp >> 6) & 0x3F))
            out.append(0x80 | (cp & 0x3F))
            u16_len += 1
        else:
            cp -= 0x10000
            for u in (0xD800 | (cp >> 10), 0xDC00 | (cp & 0x3FF)):
                out.append(0xE0 | (u >> 12))
                out.append(0x80 | ((u >> 6) & 0x3F))
                out.append(0x80 | (u & 0x3F))
            u16_len += 2
    return _dex_encode_uleb(u16_len) + bytes(out) + b"\x00"


def _rename_dex_strings_fast(dex_bytes: bytes, orig_pkg: str, rename_package: str) -> Tuple[bytes, int]:
    """Rewrites dot-package string constants cleanly in-memory, preserving valid DEX order and ART verification."""
    orig_b = orig_pkg.encode("ascii")
    if orig_b not in dex_bytes:
        return dex_bytes, 0

    str_sz, str_off, type_sz, type_off, proto_sz, proto_off, fld_sz, fld_off, _mth_sz, mth_off, cls_sz, cls_off = struct.unpack_from("<12I", dex_bytes, 56)
    map_off = _UNPACK_I(dex_bytes, 52)[0]
    mcnt = _UNPACK_I(dex_bytes, map_off)[0]
    map_items = {
        struct.unpack_from("<H", dex_bytes, map_off + 4 + i * 12)[0]: struct.unpack_from("<II", dex_bytes, map_off + 8 + i * 12)
        for i in range(mcnt)
    }
    str_offs = struct.unpack_from(f"<{str_sz}I", dex_bytes, str_off)
    strings_raw: List[Tuple[int, int, bytes]] = []
    replaced: Dict[int, str] = {}
    for i in range(str_sz):
        off = str_offs[i]
        p = off + 1
        if dex_bytes[off] >= 0x80:
            while dex_bytes[p] >= 0x80:
                p += 1
            p += 1
        end = dex_bytes.index(0, p)
        sraw = dex_bytes[p:end]
        if sraw.startswith(orig_b) and (len(sraw) == len(orig_b) or sraw[len(orig_b):len(orig_b) + 1] in (b".", b":")):
            replaced[i] = rename_package + sraw[len(orig_b):].decode("utf-8", errors="surrogatepass")
        strings_raw.append((off, end + 1, sraw))

    if not replaced:
        return dex_bytes, 0

    def sort_key(idx: int) -> bytes:
        if idx in replaced:
            return replaced[idx].encode("utf-16-be", errors="surrogatepass")
        sraw = strings_raw[idx][2]
        if b"\xC0\x80" in sraw:
            sraw = sraw.replace(b"\xC0\x80", b"\x00")
        if sraw.isascii():
            return sraw.decode("ascii").encode("utf-16-be")
        return sraw.decode("utf-8", errors="surrogatepass").encode("utf-16-be", errors="surrogatepass")

    new_order = sorted(range(str_sz), key=sort_key)
    old_to_new = [0] * str_sz
    for new_i, old_i in enumerate(new_order):
        old_to_new[old_i] = new_i

    prefix_types = {0x0000, 0x0001, 0x0002, 0x0003, 0x0004, 0x0005, 0x0006, 0x2001}
    tail_types = {0x2003, 0x1001, 0x2002, 0x2004, 0x2000, 0x2005, 0x1003, 0x1002, 0x2006, 0x1000}
    if 0x2002 not in map_items or not set(map_items.keys()).issubset(prefix_types | tail_types):
        return dex_bytes, 0
    ordered_map = sorted((off, t, sz) for t, (sz, off) in map_items.items())
    dbg_sec_off = min(off for t, (_, off) in map_items.items() if t in tail_types)
    if any(off >= dbg_sec_off for t, (_, off) in map_items.items() if t in prefix_types):
        return dex_bytes, 0
    if 0x2003 in map_items:
        dbg_off_val = map_items[0x2003][1]
        if 0x2001 in map_items and not (map_items[0x2001][1] < dbg_off_val):
            return dex_bytes, 0
        if dbg_off_val != dbg_sec_off:
            return dex_bytes, 0
    if 0x2000 in map_items and not any(o > map_items[0x2000][1] for o, _, _ in ordered_map):
        return dex_bytes, 0
    buf = bytearray(dex_bytes[:dbg_sec_off])

    for i in range(type_sz):
        p = type_off + i * 4
        struct.pack_into("<I", buf, p, old_to_new[_UNPACK_I(buf, p)[0]])
    for i in range(proto_sz):
        p = proto_off + i * 12
        struct.pack_into("<I", buf, p, old_to_new[_UNPACK_I(buf, p)[0]])
    for i in range(fld_sz):
        p = fld_off + i * 8 + 4
        struct.pack_into("<I", buf, p, old_to_new[_UNPACK_I(buf, p)[0]])
    for i in range(_mth_sz):
        p = mth_off + i * 8 + 4
        struct.pack_into("<I", buf, p, old_to_new[_UNPACK_I(buf, p)[0]])
    for i in range(cls_sz):
        p = cls_off + i * 32 + 16
        v = _UNPACK_I(buf, p)[0]
        if v != 0xFFFFFFFF:
            struct.pack_into("<I", buf, p, old_to_new[v])

    code_offs: List[int] = []
    seen_code_offs: Set[int] = set()
    for ci in range(cls_sz):
        cdata = _UNPACK_I(dex_bytes, cls_off + ci * 32 + 24)[0]
        if not cdata:
            continue
        p = cdata
        sf, p = _dex_read_uleb(dex_bytes, p)
        inf, p = _dex_read_uleb(dex_bytes, p)
        dm, p = _dex_read_uleb(dex_bytes, p)
        vm, p = _dex_read_uleb(dex_bytes, p)
        for _ in range(sf + inf):
            _, p = _dex_read_uleb(dex_bytes, p)
            _, p = _dex_read_uleb(dex_bytes, p)
        for mcnt_l in (dm, vm):
            for _ in range(mcnt_l):
                _, p = _dex_read_uleb(dex_bytes, p)
                _, p = _dex_read_uleb(dex_bytes, p)
                coff, p = _dex_read_uleb(dex_bytes, p)
                if coff and coff not in seen_code_offs:
                    seen_code_offs.add(coff)
                    code_offs.append(coff)

    W = _DEX_INSN_WIDTHS
    for coff in code_offs:
        isz = _UNPACK_I(buf, coff + 12)[0]
        u16 = list(struct.unpack_from(f"<{isz}H", buf, coff + 16))
        ip = 0
        changed = False
        while ip < isz:
            w0 = u16[ip]
            op = w0 & 0xFF
            if w0 == 0x0100:
                ip += 4 + u16[ip + 1] * 2
                continue
            if w0 == 0x0200:
                ip += 2 + u16[ip + 1] * 4
                continue
            if w0 == 0x0300:
                ip += 4 + (u16[ip + 1] * (u16[ip + 2] | (u16[ip + 3] << 16)) + 1) // 2
                continue
            if op == 0x1A:
                ns = old_to_new[u16[ip + 1]]
                if ns != u16[ip + 1]:
                    u16[ip + 1] = ns
                    changed = True
            elif op == 0x1B:
                os_idx = u16[ip + 1] | (u16[ip + 2] << 16)
                ns = old_to_new[os_idx]
                if ns != os_idx:
                    u16[ip + 1] = ns & 0xFFFF
                    u16[ip + 2] = ns >> 16
                    changed = True
            ip += W[op]
        if changed:
            struct.pack_into(f"<{isz}H", buf, coff + 16, *u16)

    def pad4() -> None:
        rem = len(buf) & 3
        if rem:
            buf.extend(b"\x00" * (4 - rem))

    def copy_leb_span(src: bytes, pos: int) -> Tuple[bytes, int]:
        st = pos
        while src[pos] >= 0x80:
            pos += 1
        return src[st : pos + 1], pos + 1

    def rw_encoded_value(pos: int) -> Tuple[bytes, int]:
        tag = dex_bytes[pos]
        pos += 1
        vt = tag & 0x1F
        va = tag >> 5
        if vt in (0x1E, 0x1F):
            return bytes([tag]), pos
        if vt == 0x17:
            nb = va + 1
            val = int.from_bytes(dex_bytes[pos : pos + nb], "little")
            pos += nb
            nval = old_to_new[val]
            nnb = max(1, (nval.bit_length() + 7) // 8)
            return bytes([0x17 | ((nnb - 1) << 5)]) + nval.to_bytes(nnb, "little"), pos
        if vt == 0x1C:
            out = bytearray([tag])
            cnt, pos = _dex_read_uleb(dex_bytes, pos)
            out.extend(_dex_encode_uleb(cnt))
            for _ in range(cnt):
                b_el, pos = rw_encoded_value(pos)
                out.extend(b_el)
            return bytes(out), pos
        if vt == 0x1D:
            out = bytearray([tag])
            ti, pos = _dex_read_uleb(dex_bytes, pos)
            out.extend(_dex_encode_uleb(ti))
            cnt, pos = _dex_read_uleb(dex_bytes, pos)
            out.extend(_dex_encode_uleb(cnt))
            for _ in range(cnt):
                ni, pos = _dex_read_uleb(dex_bytes, pos)
                out.extend(_dex_encode_uleb(old_to_new[ni]))
                b_el, pos = rw_encoded_value(pos)
                out.extend(b_el)
            return bytes(out), pos
        nb = va + 1
        return bytes([tag]) + dex_bytes[pos : pos + nb], pos + nb

    new_map: List[Tuple[int, int, int]] = [
        (t, sz, off)
        for off, t, sz in ordered_map
        if t in (0x0000, 0x0001, 0x0002, 0x0003, 0x0004, 0x0005, 0x0006, 0x2001)
    ]

    if 0x2003 in map_items:
        d_sz, d_off = map_items[0x2003]
        new_dbg_off = len(buf)
        dbg_remap: Dict[int, int] = {}
        p = d_off
        for _ in range(d_sz):
            dbg_remap[p] = len(buf)
            ls, p = _dex_read_uleb(dex_bytes, p)
            buf.extend(_dex_encode_uleb(ls))
            psz, p = _dex_read_uleb(dex_bytes, p)
            buf.extend(_dex_encode_uleb(psz))
            for _ in range(psz):
                ni, p = _dex_read_uleb(dex_bytes, p)
                buf.extend(_dex_encode_uleb(0 if ni == 0 else old_to_new[ni - 1] + 1))
            while True:
                opc = dex_bytes[p]
                p += 1
                buf.append(opc)
                if opc == 0:
                    break
                if opc in (1, 2, 5, 6):
                    sp, p = copy_leb_span(dex_bytes, p)
                    buf.extend(sp)
                elif opc in (3, 4):
                    sp, p = copy_leb_span(dex_bytes, p)
                    buf.extend(sp)
                    ni, p = _dex_read_uleb(dex_bytes, p)
                    buf.extend(_dex_encode_uleb(0 if ni == 0 else old_to_new[ni - 1] + 1))
                    sp, p = copy_leb_span(dex_bytes, p)
                    buf.extend(sp)
                    if opc == 4:
                        si, p = _dex_read_uleb(dex_bytes, p)
                        buf.extend(_dex_encode_uleb(0 if si == 0 else old_to_new[si - 1] + 1))
                elif opc == 9:
                    ni, p = _dex_read_uleb(dex_bytes, p)
                    buf.extend(_dex_encode_uleb(0 if ni == 0 else old_to_new[ni - 1] + 1))
        for coff in code_offs:
            do = _UNPACK_I(buf, coff + 8)[0]
            if do:
                struct.pack_into("<I", buf, coff + 8, dbg_remap[do])
        new_map.append((0x2003, d_sz, new_dbg_off))

    if 0x1001 in map_items:
        pad4()
        tl_sz, tl_off = map_items[0x1001]
        new_tl_off = len(buf)
        tl_remap: Dict[int, int] = {}
        p = tl_off
        for _ in range(tl_sz):
            p = (p + 3) & ~3
            pad4()
            tl_remap[p] = len(buf)
            cnt = _UNPACK_I(dex_bytes, p)[0]
            sz_b = 4 + cnt * 2
            buf.extend(dex_bytes[p : p + sz_b])
            p += sz_b
        for i in range(proto_sz):
            p = proto_off + i * 12 + 8
            v = _UNPACK_I(buf, p)[0]
            if v:
                struct.pack_into("<I", buf, p, tl_remap[v])
        for i in range(cls_sz):
            p = cls_off + i * 32 + 12
            v = _UNPACK_I(buf, p)[0]
            if v:
                struct.pack_into("<I", buf, p, tl_remap[v])
        new_map.append((0x1001, tl_sz, new_tl_off))

    new_sdata_off = len(buf)
    for new_i, old_i in enumerate(new_order):
        struct.pack_into("<I", buf, str_off + new_i * 4, len(buf))
        if old_i in replaced:
            buf.extend(_dex_mutf8_encode(replaced[old_i]))
        else:
            s0, s1, _ = strings_raw[old_i]
            buf.extend(dex_bytes[s0:s1])
    new_map.append((0x2002, str_sz, new_sdata_off))

    anno_remap: Dict[int, int] = {}
    if 0x2004 in map_items:
        a_sz, a_off = map_items[0x2004]
        new_anno_off = len(buf)
        p = a_off
        for _ in range(a_sz):
            anno_remap[p] = len(buf)
            buf.append(dex_bytes[p])
            p += 1
            ti, p = _dex_read_uleb(dex_bytes, p)
            buf.extend(_dex_encode_uleb(ti))
            ec, p = _dex_read_uleb(dex_bytes, p)
            buf.extend(_dex_encode_uleb(ec))
            for _ in range(ec):
                ni, p = _dex_read_uleb(dex_bytes, p)
                buf.extend(_dex_encode_uleb(old_to_new[ni]))
                ev, p = rw_encoded_value(p)
                buf.extend(ev)
        new_map.append((0x2004, a_sz, new_anno_off))

    if 0x2000 in map_items:
        cd_sz, cd_off = map_items[0x2000]
        new_cd_off = len(buf)
        cd_end = next(o for o, _, _ in ordered_map if o > cd_off)
        delta_cd = new_cd_off - cd_off
        buf.extend(dex_bytes[cd_off:cd_end])
        for i in range(cls_sz):
            p = cls_off + i * 32 + 24
            v = _UNPACK_I(buf, p)[0]
            if v:
                struct.pack_into("<I", buf, p, v + delta_cd)
        new_map.append((0x2000, cd_sz, new_cd_off))

    if 0x2005 in map_items:
        ea_sz, ea_off = map_items[0x2005]
        new_ea_off = len(buf)
        ea_remap: Dict[int, int] = {}
        p = ea_off
        for _ in range(ea_sz):
            ea_remap[p] = len(buf)
            cnt, p = _dex_read_uleb(dex_bytes, p)
            buf.extend(_dex_encode_uleb(cnt))
            for _ in range(cnt):
                ev, p = rw_encoded_value(p)
                buf.extend(ev)
        for i in range(cls_sz):
            p = cls_off + i * 32 + 28
            v = _UNPACK_I(buf, p)[0]
            if v:
                struct.pack_into("<I", buf, p, ea_remap[v])
        new_map.append((0x2005, ea_sz, new_ea_off))

    aset_remap: Dict[int, int] = {}
    if 0x1003 in map_items:
        pad4()
        as_sz, as_off = map_items[0x1003]
        new_as_off = len(buf)
        p = as_off
        for _ in range(as_sz):
            p = (p + 3) & ~3
            pad4()
            aset_remap[p] = len(buf)
            cnt = _UNPACK_I(dex_bytes, p)[0]
            offs = [anno_remap[o] if o else 0 for o in struct.unpack_from(f"<{cnt}I", dex_bytes, p + 4)]
            buf.extend(struct.pack(f"<I{cnt}I", cnt, *offs))
            p += 4 + cnt * 4
        new_map.append((0x1003, as_sz, new_as_off))

    asref_remap: Dict[int, int] = {}
    if 0x1002 in map_items:
        pad4()
        ar_sz, ar_off = map_items[0x1002]
        new_ar_off = len(buf)
        p = ar_off
        for _ in range(ar_sz):
            p = (p + 3) & ~3
            pad4()
            asref_remap[p] = len(buf)
            cnt = _UNPACK_I(dex_bytes, p)[0]
            offs = [aset_remap[o] if o else 0 for o in struct.unpack_from(f"<{cnt}I", dex_bytes, p + 4)]
            buf.extend(struct.pack(f"<I{cnt}I", cnt, *offs))
            p += 4 + cnt * 4
        new_map.append((0x1002, ar_sz, new_ar_off))

    if 0x2006 in map_items:
        pad4()
        ad_sz, ad_off = map_items[0x2006]
        new_ad_off = len(buf)
        ad_remap: Dict[int, int] = {}
        p = ad_off
        for _ in range(ad_sz):
            p = (p + 3) & ~3
            pad4()
            ad_remap[p] = len(buf)
            c_anno, fs, ms, ps = struct.unpack_from("<4I", dex_bytes, p)
            p += 16
            buf.extend(struct.pack("<4I", aset_remap[c_anno] if c_anno else 0, fs, ms, ps))
            for _ in range(fs):
                fi, ao = _UNPACK_II(dex_bytes, p)
                p += 8
                buf.extend(struct.pack("<2I", fi, aset_remap[ao]))
            for _ in range(ms):
                mi, ao = _UNPACK_II(dex_bytes, p)
                p += 8
                buf.extend(struct.pack("<2I", mi, aset_remap[ao]))
            for _ in range(ps):
                mi, ao = _UNPACK_II(dex_bytes, p)
                p += 8
                buf.extend(struct.pack("<2I", mi, asref_remap[ao]))
        for i in range(cls_sz):
            p = cls_off + i * 32 + 20
            v = _UNPACK_I(buf, p)[0]
            if v:
                struct.pack_into("<I", buf, p, ad_remap[v])
        new_map.append((0x2006, ad_sz, new_ad_off))

    pad4()
    new_map_off = len(buf)
    new_map.append((0x1000, 1, new_map_off))
    new_map.sort(key=lambda x: x[2])
    buf.extend(struct.pack("<I", len(new_map)))
    for t, sz, off in new_map:
        buf.extend(struct.pack("<HHII", t, 0, sz, off))

    data_off_hdr = _UNPACK_I(dex_bytes, 108)[0]
    struct.pack_into("<I", buf, 32, len(buf))
    struct.pack_into("<I", buf, 52, new_map_off)
    struct.pack_into("<I", buf, 104, len(buf) - data_off_hdr)
    buf[12:32] = hashlib.sha1(buf[32:]).digest()
    struct.pack_into("<I", buf, 8, zlib.adler32(buf[12:]) & 0xFFFFFFFF)
    return bytes(buf), len(replaced)


def _patch_dex_code_items_inplace(
    dex_bytes: bytes,
    dex_name: str,
    do_sig: bool = True,
    do_splits: bool = True,
    dry_run: bool = False,
) -> Tuple[bytes, List[str], Dict[str, int]]:
    """Patches signature & PlayCore MissingSplits checks directly inside DEX bytecode."""
    stats = {"sig_methods": 0, "sig_classes": 0, "internal": 0, "splits": 0}
    has_raw_hit = (
        (do_sig and (b"GoogleSignatureVerifier" in dex_bytes or b"SignatureUtils" in dex_bytes or b"unrecognized certificates" in dex_bytes))
        or (do_splits and b"MissingSplits" in dex_bytes)
    )
    if not has_raw_hit:
        return dex_bytes, [], stats

    str_sz, str_off, type_sz, type_off, _psz, proto_off, fld_sz, fld_off, _msz, mth_off, cls_sz, cls_off = struct.unpack_from("<12I", dex_bytes, 56)
    str_offs = struct.unpack_from(f"<{str_sz}I", dex_bytes, str_off)
    type_str_idxs = struct.unpack_from(f"<{type_sz}I", dex_bytes, type_off)

    def read_str_b(idx: int) -> bytes:
        p = str_offs[idx] + 1
        if dex_bytes[str_offs[idx]] >= 0x80:
            while dex_bytes[p] >= 0x80:
                p += 1
            p += 1
        return dex_bytes[p : dex_bytes.index(0, p)]

    def read_type_s(tidx: int) -> str:
        return read_str_b(type_str_idxs[tidx]).decode("utf-8", errors="replace")

    def read_proto_s(pidx: int) -> str:
        _sh, ret_ti, params_off = struct.unpack_from("<III", dex_bytes, proto_off + pidx * 12)
        if not params_off:
            return "()" + read_type_s(ret_ti)
        cnt = _UNPACK_I(dex_bytes, params_off)[0]
        tidxs = struct.unpack_from(f"<{cnt}H", dex_bytes, params_off + 4)
        return "(" + "".join(read_type_s(ti) for ti in tidxs) + ")" + read_type_s(ret_ti)

    def _sleb(pos: int) -> Tuple[int, int]:
        res = 0
        sh = 0
        while True:
            b0 = dex_bytes[pos]
            pos += 1
            res |= (b0 & 0x7F) << sh
            sh += 7
            if not (b0 & 0x80):
                if b0 & 0x40:
                    res -= 1 << sh
                return res, pos

    def _code_align4_end(coff: int) -> int:
        _r, _i, _o, tries, _d, isz = struct.unpack_from("<HHHHII", dex_bytes, coff)
        p = coff + 16 + isz * 2
        if tries:
            if isz & 1:
                p += 2
            p += tries * 8
            hcnt, p = _dex_read_uleb(dex_bytes, p)
            for _ in range(hcnt):
                sz, p = _sleb(p)
                for _ in range(abs(sz)):
                    _, p = _dex_read_uleb(dex_bytes, p)
                    _, p = _dex_read_uleb(dex_bytes, p)
                if sz <= 0:
                    _, p = _dex_read_uleb(dex_bytes, p)
        return (p + 3) & ~3

    # Locate key string indices
    needles = (
        b"GoogleSignatureVerifier",
        b"package info is not set correctly",
        b"Package has more than one signature",
        b"Test-keys aren't accepted on this build",
        b"com/google/android/libraries/inputmethod/utils/SignatureUtils",
        b"APK is signed by unrecognized certificates",
    )
    first_bytes = {ord(b) for b in ("G", "p", "P", "T", "c", "A")}
    str_roles: Dict[int, str] = {}
    for i in range(str_sz):
        p = str_offs[i] + 1
        if dex_bytes[str_offs[i]] >= 0x80:
            while dex_bytes[p] >= 0x80:
                p += 1
            p += 1
        if dex_bytes[p] in first_bytes:
            sb = dex_bytes[p : dex_bytes.index(0, p)]
            for idx_n, ndl in enumerate(needles):
                if ndl in sb:
                    str_roles[i] = ("gsv", "gsv_v", "gsv_v", "gsv_v", "su", "unrec")[idx_n]
                    break

    # Find Activity;->finish()V method index and PackageInfo;->signatures field index if present
    finish_midx: Optional[int] = None
    pkginfo_sig_fids: Set[int] = set()
    if do_splits and b"MissingSplits" in dex_bytes:
        for mi in range(_msz):
            ci, pi, ni = _UNPACK_HHI(dex_bytes, mth_off + mi * 8)
            if read_str_b(ni) == b"finish" and read_type_s(ci) == "Landroid/app/Activity;" and read_proto_s(pi) == "()V":
                finish_midx = mi
                break
    if do_sig:
        for fi in range(fld_sz):
            ci, _ti, ni = _UNPACK_HHI(dex_bytes, fld_off + fi * 8)
            if read_str_b(ni) == b"signatures" and "PackageInfo;" in read_type_s(ci):
                pkginfo_sig_fids.add(fi)

    # Locate bytecode addresses referencing target strings via C-speed bytes.find
    hit_addrs: Dict[int, str] = {}
    for sidx, role in str_roles.items():
        if sidx <= 0xFFFF:
            le16 = struct.pack("<H", sidx)
            pos = 0
            while True:
                idx = dex_bytes.find(le16, pos)
                if idx == -1:
                    break
                if idx >= 2 and (idx & 1) == 0 and dex_bytes[idx - 2] == 0x1A:
                    hit_addrs[idx - 2] = role
                pos = idx + 2
        le32 = struct.pack("<I", sidx)
        pos = 0
        while True:
            idx = dex_bytes.find(le32, pos)
            if idx == -1:
                break
            if idx >= 2 and (idx & 1) == 0 and dex_bytes[idx - 2] == 0x1B:
                hit_addrs[idx - 2] = role
            pos = idx + 4

    ms_tids = (
        {ti for ti, si in enumerate(type_str_idxs) if b"MissingSplits" in read_str_b(si)}
        if do_splits
        else set()
    )
    if not hit_addrs and not ms_tids:
        return dex_bytes, [], stats

    min_hit = min(hit_addrs) if hit_addrs else 0
    max_hit = max(hit_addrs) if hit_addrs else -1
    hit_list = sorted(hit_addrs.items())
    cls_u32 = struct.unpack_from(f"<{cls_sz * 8}I", dex_bytes, cls_off)

    # Identify candidate classes
    cand_classes: List[Tuple[int, str, Set[str]]] = []
    for ci in range(cls_sz):
        b8 = ci * 8
        cti = cls_u32[b8]
        cdata = cls_u32[b8 + 6]
        if not cdata:
            continue
        roles: Set[str] = set()
        if cti in ms_tids:
            roles.add("splits")
        p = cdata
        sf, p = _dex_read_uleb(dex_bytes, p)
        inf, p = _dex_read_uleb(dex_bytes, p)
        dm, p = _dex_read_uleb(dex_bytes, p)
        vm, p = _dex_read_uleb(dex_bytes, p)
        for _ in range(2 * (sf + inf)):
            if dex_bytes[p] < 0x80:
                p += 1
            else:
                while dex_bytes[p] >= 0x80:
                    p += 1
                p += 1
        for mcnt in (dm, vm):
            for _ in range(mcnt):
                for _ in range(2):
                    if dex_bytes[p] < 0x80:
                        p += 1
                    else:
                        while dex_bytes[p] >= 0x80:
                            p += 1
                        p += 1
                coff = dex_bytes[p]
                p += 1
                if coff >= 0x80:
                    coff &= 0x7F
                    sh = 7
                    while True:
                        b1 = dex_bytes[p]
                        p += 1
                        coff |= (b1 & 0x7F) << sh
                        if b1 < 0x80:
                            break
                        sh += 7
                if coff and hit_list and coff + 16 <= max_hit:
                    isz = _UNPACK_I(dex_bytes, coff + 12)[0]
                    cstart = coff + 16
                    cend = cstart + isz * 2
                    for ha, rname in hit_list:
                        if ha >= cend:
                            break
                        if cstart <= ha:
                            roles.add(rname)
        if roles:
            cand_classes.append((cdata, read_type_s(cti), roles))

    if not cand_classes:
        return dex_bytes, [], stats

    buf = bytearray(dex_bytes)
    logs: List[str] = []
    res_ret_re = re.compile(r"^\(Ljava/lang/String;\)(L[^;\s]+;)$")
    sig_protos = {
        "(Landroid/content/pm/PackageInfo;Z)Z",
        "(Landroid/content/pm/PackageInfo;)Z",
        "(Ljava/lang/String;)Z",
        "(I)Z",
    }

    def patch_code(coff: int, new_regs: int, new_ins: int, new_outs: int, words: List[int]) -> None:
        if dry_run:
            return
        orig_end = _code_align4_end(coff)
        total_words = (orig_end - (coff + 16)) // 2
        if len(words) > total_words:
            raise ValueError(f"Patch {len(words)} words exceeds code_item space {total_words} at coff={coff}")
        padded = words + [0x0000] * (total_words - len(words))
        struct.pack_into("<HHHHII", buf, coff, new_regs, new_ins, new_outs, 0, 0, total_words)
        struct.pack_into(f"<{total_words}H", buf, coff + 16, *padded)

    W = _DEX_INSN_WIDTHS
    for cdata, cname, roles in cand_classes:
        p = cdata
        sf, p = _dex_read_uleb(dex_bytes, p)
        inf, p = _dex_read_uleb(dex_bytes, p)
        dm, p = _dex_read_uleb(dex_bytes, p)
        vm, p = _dex_read_uleb(dex_bytes, p)
        for _ in range(sf + inf):
            _, p = _dex_read_uleb(dex_bytes, p)
            _, p = _dex_read_uleb(dex_bytes, p)

        has_gsv = ("gsv" in roles) or ("gsv_v" in roles)
        has_gsv_strings = "gsv_v" in roles
        has_su = "su" in roles
        has_unrec = "unrec" in roles
        check_ms = "splits" in roles

        for mcnt in (dm, vm):
            midx = 0
            for _ in range(mcnt):
                d, p = _dex_read_uleb(dex_bytes, p)
                midx += d
                acc, p = _dex_read_uleb(dex_bytes, p)
                coff, p = _dex_read_uleb(dex_bytes, p)
                if not coff:
                    continue
                _ci, pi, ni = _UNPACK_HHI(dex_bytes, mth_off + midx * 8)
                mname = read_str_b(ni).decode("utf-8", errors="replace")
                proto = read_proto_s(pi)
                _regs, ins, _outs, _tries, _dbg, isz = struct.unpack_from("<HHHHII", dex_bytes, coff)

                if has_gsv and proto in sig_protos:
                    should_patch = has_gsv_strings or ("Landroid/content/pm/PackageInfo;Z" in proto) or ("Ljava/lang/String;" in proto)
                    if not should_patch and pkginfo_sig_fids:
                        u16 = struct.unpack_from(f"<{isz}H", dex_bytes, coff + 16)
                        ip = 0
                        while ip < isz:
                            w0 = u16[ip]
                            op = w0 & 0xFF
                            if w0 == 0x0100:
                                ip += 4 + u16[ip + 1] * 2
                                continue
                            if w0 == 0x0200:
                                ip += 2 + u16[ip + 1] * 4
                                continue
                            if w0 == 0x0300:
                                ip += 4 + (u16[ip + 1] * (u16[ip + 2] | (u16[ip + 3] << 16)) + 1) // 2
                                continue
                            if 0x52 <= op <= 0x6D and u16[ip + 1] in pkginfo_sig_fids:
                                should_patch = True
                                break
                            ip += W[op]
                    if should_patch and _code_align4_end(coff) >= coff + 16 + 4:
                        patch_code(coff, 1 + ins, ins, 0, [0x1012, 0x000F])
                        logs.append(f"  ✓ Bypassed signature check ({dex_name}): {cname}->{mname}{proto}")
                        stats["sig_methods"] += 1
                        stats["sig_classes"] = 1
                        continue

                if has_gsv:
                    rm = res_ret_re.match(proto)
                    if rm:
                        ret_t = rm.group(1)
                        u16 = struct.unpack_from(f"<{isz}H", dex_bytes, coff + 16)
                        found_fidx: Optional[int] = None
                        ip = 0
                        while ip < isz:
                            w0 = u16[ip]
                            op = w0 & 0xFF
                            if w0 == 0x0100:
                                ip += 4 + u16[ip + 1] * 2
                                continue
                            if w0 == 0x0200:
                                ip += 2 + u16[ip + 1] * 4
                                continue
                            if w0 == 0x0300:
                                ip += 4 + (u16[ip + 1] * (u16[ip + 2] | (u16[ip + 3] << 16)) + 1) // 2
                                continue
                            if op == 0x62:  # sget-object
                                fidx = u16[ip + 1]
                                fci, fti, fni = _UNPACK_HHI(dex_bytes, fld_off + fidx * 8)
                                if read_type_s(fci) == ret_t and read_str_b(fni) == b"a" and read_type_s(fti) == ret_t:
                                    found_fidx = fidx
                                    break
                            ip += W[op]
                        if found_fidx is not None and _code_align4_end(coff) >= coff + 16 + 6:
                            patch_code(coff, 1 + ins, ins, 0, [0x0062, found_fidx, 0x0011])
                            logs.append(f"  ✓ Bypassed cert result check ({dex_name}): {cname}->{mname}{proto}")
                            stats["internal"] += 1
                            continue

                if has_su and proto in ("(Landroid/content/Context;Ljava/lang/String;)Z", "(Landroid/content/Context;)Z"):
                    if _code_align4_end(coff) >= coff + 16 + 4:
                        patch_code(coff, 1 + ins, ins, 0, [0x1012, 0x000F])
                        logs.append(f"  ✓ Bypassed SignatureUtils check ({dex_name}): {cname}->{mname}{proto}")
                        stats["internal"] += 1
                        continue

                if has_unrec and mname == "run" and proto == "()V":
                    if _code_align4_end(coff) >= coff + 16 + 2:
                        patch_code(coff, max(1, ins), ins, 0, [0x000E])
                        logs.append(f"  ✓ Bypassed startup cert check ({dex_name}): {cname}->{mname}{proto}")
                        stats["internal"] += 1
                        continue

                if check_ms and mname == "onCreate" and proto == "(Landroid/os/Bundle;)V" and (acc & 0x0004):
                    if finish_midx is not None and _code_align4_end(coff) >= coff + 16 + 8:
                        new_r = max(2, ins)
                        p0 = new_r - ins
                        patch_code(coff, new_r, ins, 1, [0x106E, finish_midx, p0 & 0xF, 0x000E])
                        logs.append(f"  ✓ Skipped MissingSplits in {cname} ({dex_name})")
                        stats["splits"] += 1

    if not logs or dry_run:
        return dex_bytes, logs, stats
    buf[12:32] = hashlib.sha1(buf[32:]).digest()
    struct.pack_into("<I", buf, 8, zlib.adler32(buf[12:]) & 0xFFFFFFFF)
    return bytes(buf), logs, stats


def _patch_dex_bytes_fast(
    dex_bytes: bytes,
    dex_name: str,
    do_sig: bool = True,
    do_splits: bool = True,
    rename_package: Optional[str] = None,
) -> Tuple[bytes, List[str], Dict[str, int]]:
    """Renames dot-package strings (if requested) and patches signature/MissingSplits checks in DEX."""
    cur = dex_bytes
    rename_cnt = 0
    logs: List[str] = []
    if rename_package:
        cur, rename_cnt = _rename_dex_strings_fast(cur, "com.google.android.inputmethod.latin", rename_package)
    cur, ci_logs, stats = _patch_dex_code_items_inplace(cur, dex_name, do_sig=do_sig, do_splits=do_splits)
    logs.extend(ci_logs)
    stats["rename_strs"] = rename_cnt
    return cur, logs, stats


class _RawApkZipWriter:
    """Writes APK ZIP archives directly, raw-copying untouched compressed/stored entries without re-deflating."""

    def __init__(self, out_path: Path):
        self._fp = open(out_path, "wb")
        self._cd: List[bytes] = []
        self._cnt = 0

    def copy_raw_entry(self, name: str, src_mv: memoryview, zinfo: zipfile.ZipInfo, dstart: int) -> None:
        fname_b = name.encode("utf-8")
        ctype = zinfo.compress_type
        csize = zinfo.compress_size
        usize = zinfo.file_size
        crc = zinfo.CRC
        dos_time, dos_date = _RawApkZipWriter._dos_datetime(zinfo.date_time)
        flags = (zinfo.flag_bits & ~0x0008) | 0x0800
        lhf_off = self._fp.tell()
        self._fp.write(struct.pack("<IHHHHHIIIHH", 0x04034B50, 20, flags, ctype, dos_time, dos_date, crc, csize, usize, len(fname_b), 0))
        self._fp.write(fname_b)
        self._fp.write(src_mv[dstart : dstart + csize])
        self._cd.append(
            struct.pack(
                "<IHHHHHHIIIHHHHHII",
                0x02014B50, 20, 20, flags, ctype, dos_time, dos_date, crc, csize, usize, len(fname_b), 0, 0, 0, 0, zinfo.external_attr, lhf_off,
            ) + fname_b
        )
        self._cnt += 1

    def write_bytes(self, name: str, payload: bytes, compress: bool = True) -> None:
        fname_b = name.encode("utf-8")
        crc = zlib.crc32(payload) & 0xFFFFFFFF
        usize = len(payload)
        if compress:
            comp = zlib.compressobj(6, zlib.DEFLATED, -15)
            cdata = comp.compress(payload) + comp.flush()
            ctype = zipfile.ZIP_DEFLATED
        else:
            cdata = payload
            ctype = zipfile.ZIP_STORED
        csize = len(cdata)
        dos_time, dos_date = (0, 0x5421)
        flags = 0x0800
        lhf_off = self._fp.tell()
        self._fp.write(struct.pack("<IHHHHHIIIHH", 0x04034B50, 20, flags, ctype, dos_time, dos_date, crc, csize, usize, len(fname_b), 0))
        self._fp.write(fname_b)
        self._fp.write(cdata)
        self._cd.append(
            struct.pack(
                "<IHHHHHHIIIHHHHHII",
                0x02014B50, 20, 20, flags, ctype, dos_time, dos_date, crc, csize, usize, len(fname_b), 0, 0, 0, 0, 0o100644 << 16, lhf_off,
            ) + fname_b
        )
        self._cnt += 1

    @staticmethod
    def _dos_datetime(dt: Tuple[int, int, int, int, int, int]) -> Tuple[int, int]:
        y = max(1980, dt[0])
        dos_time = (dt[3] << 11) | (dt[4] << 5) | (dt[5] // 2)
        dos_date = ((y - 1980) << 9) | (dt[1] << 5) | dt[2]
        return dos_time, dos_date

    def close(self) -> None:
        cd_off = self._fp.tell()
        cd_bytes = b"".join(self._cd)
        self._fp.write(cd_bytes)
        self._fp.write(struct.pack("<IHHHHIIH", 0x06054B50, 0, 0, self._cnt, self._cnt, len(cd_bytes), cd_off, 0))
        self._fp.close()

    def __enter__(self) -> "_RawApkZipWriter":
        return self

    def __exit__(self, exc_type, exc_val, exc_tb) -> None:
        self.close()


# ==============================================================================
# Gboard APK Patcher
# ==============================================================================


class GboardPatcher:
    def __init__(
        self,
        apk_input: str,
        output_apk: str,
        work_dir: str = "./patcher_workspace",
        fresh: bool = False,
        engine: str = "fast",
    ):
        self.apk_input = Path(apk_input).resolve()
        self.output_apk = Path(output_apk).resolve()
        self.work_dir = Path(work_dir).resolve()
        self.fresh = fresh
        self.engine = engine
        self.decompiled_dir = self.work_dir / "decompiled"
        self.keystore_path = self.work_dir / "gboard_patch.keystore"
        self.resource_index: Dict[str, Dict[str, str]] = {}  # type -> {name: id}
        self._dir_text_cache: Dict[str, Dict[Path, str]] = {}
        self._styles_cache: Optional[Tuple[str, Dict[str, Dict[str, Any]], Dict[str, List[str]]]] = None
        self._workers = max(2, min(8, os.cpu_count() or 4))

        # Incremental restore journal inside work_dir
        self._merge_stamp_path = self.work_dir / ".merge_stamp.json"
        self._decompile_stamp_path = self.work_dir / ".decompile_stamp.json"
        self._patch_journal_path = self.work_dir / ".patch_journal.json"
        self._pristine_backup_dir = self.work_dir / ".pristine_backup"
        self._journal_created: Set[str] = set()
        self._journal_modified: Set[str] = set()
        self._touched_dex_dirs: Set[str] = set()
        self._journal_active: bool = False

    def _rel_decompiled(self, path: Path) -> Optional[str]:
        try:
            return path.resolve().relative_to(self.decompiled_dir.resolve()).as_posix()
        except Exception:
            return None

    def _backup_before_modify(self, path: Path) -> None:
        if not self._journal_active:
            return
        rel = self._rel_decompiled(path)
        if not rel or rel in self._journal_created or rel in self._journal_modified:
            return
        if path.exists():
            bak = self._pristine_backup_dir / rel
            bak.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(path, bak)
            self._journal_modified.add(rel)
            if rel.startswith("smali"):
                self._touched_dex_dirs.add(rel.split("/", 1)[0])
        else:
            self._journal_created.add(rel)

    def _record_created(self, path: Path) -> None:
        if not self._journal_active:
            return
        rel = self._rel_decompiled(path)
        if not rel or rel in self._journal_created or rel in self._journal_modified:
            return
        if path.exists():
            self._backup_before_modify(path)
        else:
            self._journal_created.add(rel)

    def _write_decompiled_text(self, path: Path, content: str, encoding: str = "utf-8") -> None:
        if path.exists():
            self._backup_before_modify(path)
        else:
            self._record_created(path)
            path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding=encoding)
        for sub_rel, cmap in self._dir_text_cache.items():
            target_dir = (self.decompiled_dir / sub_rel)
            if path.parent == target_dir:
                cmap[path] = content

    def _copy_decompiled_file(self, src: Path, dst: Path) -> None:
        if dst.exists():
            self._backup_before_modify(dst)
        else:
            self._record_created(dst)
            dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)
        for sub_rel, cmap in self._dir_text_cache.items():
            target_dir = (self.decompiled_dir / sub_rel)
            if dst.parent == target_dir and dst.suffix == ".xml":
                cmap[dst] = src.read_text(encoding="utf-8", errors="ignore")

    def _save_journal(self) -> None:
        if not self._journal_active:
            return
        try:
            self._patch_journal_path.write_text(
                json.dumps({
                    "created": sorted(self._journal_created),
                    "modified": sorted(self._journal_modified),
                    "touched_dex_dirs": sorted(self._touched_dex_dirs),
                }, indent=2),
                encoding="utf-8",
            )
        except Exception:
            pass

    def _get_dir_texts(self, sub_rel: str) -> Dict[Path, str]:
        """Reads all XML files in decompiled/<sub_rel> concurrently once and caches in memory."""
        cached = self._dir_text_cache.get(sub_rel)
        if cached is not None:
            return cached
        target_dir = self.decompiled_dir / sub_rel
        out: Dict[Path, str] = {}
        if not target_dir.is_dir():
            self._dir_text_cache[sub_rel] = out
            return out
        with os.scandir(target_dir) as it:
            paths = sorted((Path(e.path) for e in it if e.name.endswith(".xml") and e.is_file()), key=lambda p: p.name)
        if not paths:
            self._dir_text_cache[sub_rel] = out
            return out

        def _read_one(p: Path) -> Tuple[Path, Optional[str]]:
            try:
                return p, p.read_text(encoding="utf-8", errors="ignore")
            except Exception:
                return p, None

        if len(paths) >= 32:
            with ThreadPoolExecutor(max_workers=self._workers) as ex:
                for p, txt in ex.map(_read_one, paths, chunksize=32):
                    if txt is not None:
                        out[p] = txt
        else:
            for p in paths:
                _, txt = _read_one(p)
                if txt is not None:
                    out[p] = txt
        self._dir_text_cache[sub_rel] = out
        return out

    def _get_styles_data(self) -> Tuple[str, Dict[str, Dict[str, Any]], Dict[str, List[str]]]:
        """Parses res/values/styles.xml once per patcher session."""
        if self._styles_cache is not None:
            return self._styles_cache
        styles_xml = self.decompiled_dir / "res" / "values" / "styles.xml"
        styles: Dict[str, Dict[str, Any]] = {}
        tag_to_styles: Dict[str, List[str]] = {}
        styles_txt = ""
        if styles_xml.exists():
            styles_txt = styles_xml.read_text(encoding="utf-8", errors="ignore")
            try:
                st_root = ET.fromstring(styles_txt)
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
        self._styles_cache = (styles_txt, styles, tag_to_styles)
        return self._styles_cache

    def _run_cmd(self, cmd: list, desc: str, env: Optional[Dict[str, str]] = None):
        print(f"[*] {desc}...")
        res = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, env=env)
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
        return _encode_strpool_len(n, utf8)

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
            if eflags & 0x0008:  # FLAG_COMPACT
                end = ep + 8
            elif eflags & 0x0001:  # FLAG_COMPLEX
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
        w0, eflags, w2 = struct.unpack_from("<HHI", buf, 0)
        if eflags & 0x0008:  # FLAG_COMPACT
            new_k = k_map[w0]
            dt = (eflags >> 8) & 0xFF
            new_data = g_map[w2] if dt == 0x03 else w2
            if new_k <= 0xFFFF:
                struct.pack_into("<HHI", buf, 0, new_k, eflags, new_data)
                return bytes(buf)
            non_compact_flags = eflags & ~0xFF08
            return struct.pack("<HHIHBBI", 8, non_compact_flags, new_k, 8, 0, dt, new_data)
        esz, ekey = w0, w2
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
            raise ValueError(
                f"Cannot merge split resources.arsc with styled string pool ({split_stcnt} styled string(s))"
            )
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

                    def _norm_cfg(cfg_raw: bytes) -> bytes:
                        if len(cfg_raw) < 4:
                            return cfg_raw.rstrip(b"\x00")
                        sz = _UNPACK_I(cfg_raw, 0)[0]
                        return cfg_raw[4:min(sz, len(cfg_raw))].rstrip(b"\x00")

                    scfg_norm = _norm_cfg(scfg)
                    merged_into_existing = False
                    tid_list = type_chunks_by_tid.setdefault(tid, [])
                    for idx_c, bch in enumerate(tid_list):
                        bshsz = _UNPACK_H(bch, 2)[0]
                        if _norm_cfg(bch[20:bshsz]) != scfg_norm:
                            continue
                        _, becnt, bshsz, bcfg, bentries = cls._unpack_type_entries(bch)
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

    @classmethod
    def _extend_resources_arsc(
        cls,
        arsc_bytes: bytes,
        new_ids: List[str],
        new_strings: Dict[str, str],
        new_file_res: Dict[str, List[Tuple[str, str]]],
    ) -> Tuple[bytes, Dict[Tuple[str, str], int]]:
        """
        Adds custom id, string, xml, layout, and drawable resources directly into an existing
        resources.arsc table instead of recompiling all stock resources with aapt2.
        Returns (updated_arsc_bytes, {(rtype, rname): rid}).
        """
        if len(arsc_bytes) < 12 or _UNPACK_H(arsc_bytes, 0)[0] != 0x0002:
            raise ValueError("Invalid resources.arsc header")

        _ct, thsz, tsz, _pcnt = struct.unpack_from("<HHII", arsc_bytes, 0)
        pos = thsz
        limit = min(tsz, len(arsc_bytes))
        gpool_bytes: Optional[bytes] = None
        pkgs: Dict[int, bytes] = {}
        others: List[bytes] = []
        while pos + 8 <= limit:
            ct, _ch, csz = _UNPACK_HHI(arsc_bytes, pos)
            if csz < 8:
                break
            ch = arsc_bytes[pos : pos + csz]
            if ct == 0x0001 and gpool_bytes is None:
                gpool_bytes = ch
            elif ct == 0x0200:
                pid = _UNPACK_I(ch, 8)[0]
                pkgs[pid] = ch
            else:
                others.append(ch)
            pos += csz

        if gpool_bytes is None or not pkgs:
            raise ValueError("resources.arsc missing global string pool or package chunk")

        target_pid = 0x7F if 0x7F in pkgs else sorted(pkgs)[0]
        bpkg = pkgs[target_pid]
        p_hsz = _UNPACK_H(bpkg, 2)[0]
        b_ts_off, b_last_pub_t, b_ks_off, b_last_pub_k, b_tid_off = struct.unpack_from("<IIIII", bpkg, 268)

        b_tpool_sz = _UNPACK_I(bpkg, b_ts_off + 4)[0]
        b_tpool = bpkg[b_ts_off : b_ts_off + b_tpool_sz]
        b_kpool_sz = _UNPACK_I(bpkg, b_ks_off + 4)[0]
        b_kpool = bpkg[b_ks_off : b_ks_off + b_kpool_sz]

        _, _, _, _, _, _, type_names = cls._decode_strpool_strings(b_tpool, 0)
        _, _, _, _, _, _, key_strs = cls._decode_strpool_strings(b_kpool, 0)
        key_str_to_existing = {s: i for i, s in enumerate(key_strs)}
        tid_by_name = {tname: i + 1 for i, tname in enumerate(type_names)}

        # Collect all keys and global string values we need to intern cleanly
        all_new_keys: List[str] = []
        all_new_gvals: List[str] = []
        for id_n in new_ids:
            all_new_keys.append(id_n)
        for s_k, s_v in new_strings.items():
            all_new_keys.append(s_k)
            all_new_gvals.append(s_v)
        for _rtype, items in new_file_res.items():
            for res_name, zpath in items:
                all_new_keys.append(res_name)
                all_new_gvals.append(zpath)

        new_gpool, g_val_map = cls._append_strings_to_pool(gpool_bytes, all_new_gvals)
        new_kpool, k_map = cls._append_strings_to_pool(b_kpool, all_new_keys, allow_dedup_from=0)

        # Split existing package chunks
        sub = b_ks_off + b_kpool_sz
        type_specs: Dict[int, bytearray] = {}
        type_chunks_by_tid: Dict[int, List[bytes]] = {}
        misc_chunks: List[bytes] = []
        while sub + 8 <= len(bpkg):
            st, _sh, scsz = _UNPACK_HHI(bpkg, sub)
            if scsz < 8:
                break
            ch = bpkg[sub : sub + scsz]
            if st == 0x0202:
                type_specs[ch[8]] = bytearray(ch)
            elif st == 0x0201:
                type_chunks_by_tid.setdefault(ch[8], []).append(ch)
            else:
                misc_chunks.append(ch)
            sub += scsz

        allocated: Dict[Tuple[str, str], int] = {}

        def upsert_type(
            rtype: str,
            items_to_add: List[Tuple[str, int, int]],
        ) -> None:
            """items_to_add: [(res_name, dt, data_u32)]"""
            if not items_to_add:
                return
            tid = tid_by_name.get(rtype)
            if tid is None:
                raise ValueError(f"Package missing resource type '{rtype}' in resources.arsc")

            tchunks = type_chunks_by_tid.setdefault(tid, [])
            def_idx: Optional[int] = None
            def_parsed: Optional[Tuple[int, int, int, bytes, Dict[int, bytes]]] = None
            max_ecnt = _UNPACK_I(type_specs[tid], 12)[0] if tid in type_specs else 0

            # Pick default all-zero config chunk (or create one if missing)
            cfg_template = b"\x40\x00\x00\x00" + (b"\x00" * 60)
            shsz_template = 84
            for ci, tch in enumerate(tchunks):
                t_tid, ecnt_i, shsz_i, cfg_i, entries_i = cls._unpack_type_entries(tch)
                max_ecnt = max(max_ecnt, ecnt_i)
                if len(cfg_i) >= 4:
                    cfg_template = struct.pack("<I", len(cfg_i)) + (b"\x00" * (len(cfg_i) - 4))
                    shsz_template = 20 + len(cfg_template)
                if _config_specificity_score(cfg_i) == (0, 0):
                    def_idx = ci
                    def_parsed = (t_tid, ecnt_i, shsz_i, cfg_i, entries_i)
                    break

            if def_parsed is None:
                def_entries: Dict[int, bytes] = {}
                def_ecnt = max_ecnt
                def_shsz = shsz_template
                def_cfg = cfg_template
            else:
                _, def_ecnt, def_shsz, def_cfg, def_entries = def_parsed

            # Build existing name -> entry_idx across default chunk
            existing_name_idx: Dict[str, int] = {}
            for eidx, eb in def_entries.items():
                w0, eflags, w2 = struct.unpack_from("<HHI", eb, 0)
                ek = w0 if (eflags & 0x0008) else w2
                if 0 <= ek < len(key_strs):
                    kn = key_strs[ek]
                    if kn and kn != "0_resource_name_obfuscated":
                        existing_name_idx.setdefault(kn, eidx)

            next_eidx = max(max_ecnt, def_ecnt)
            for res_name, dt, data_u32 in items_to_add:
                kidx = k_map[res_name]
                if res_name in existing_name_idx:
                    eidx = existing_name_idx[res_name]
                else:
                    eidx = next_eidx
                    next_eidx += 1
                    existing_name_idx[res_name] = eidx
                def_entries[eidx] = struct.pack("<HHIHBBI", 8, 0, kidx, 8, 0, dt & 0xFF, data_u32 & 0xFFFFFFFF)
                allocated[(rtype, res_name)] = (target_pid << 24) | (tid << 16) | eidx

            final_ecnt = next_eidx
            if tid not in type_specs:
                type_specs[tid] = bytearray(
                    struct.pack("<HHIBBHI", 0x0202, 16, 16 + 4 * final_ecnt, tid, 0, 0, final_ecnt)
                    + (b"\x00" * (4 * final_ecnt))
                )
            else:
                spec_ecnt = _UNPACK_I(type_specs[tid], 12)[0]
                if final_ecnt > spec_ecnt:
                    type_specs[tid].extend(b"\x00" * (4 * (final_ecnt - spec_ecnt)))
                    struct.pack_into("<I", type_specs[tid], 4, len(type_specs[tid]))
                    struct.pack_into("<I", type_specs[tid], 12, final_ecnt)

            packed_def = cls._pack_type_chunk(tid, final_ecnt, def_shsz, def_cfg, def_entries)
            if def_idx is not None:
                tchunks[def_idx] = packed_def
            else:
                tchunks.insert(0, packed_def)

        upsert_type("id", [(n, 0x12, 0) for n in new_ids])
        upsert_type("string", [(k, 0x03, g_val_map[v]) for k, v in new_strings.items()])
        for ftype, flist in new_file_res.items():
            upsert_type(ftype, [(rname, 0x03, g_val_map[zp]) for rname, zp in flist])

        body = bytearray()
        body.extend(bpkg[p_hsz:b_ts_off])
        new_ts_off = p_hsz + len(body)
        body.extend(b_tpool)
        new_ks_off = p_hsz + len(body)
        body.extend(new_kpool)

        for tid in sorted(set(type_specs.keys()) | set(type_chunks_by_tid.keys())):
            if tid in type_specs:
                body.extend(type_specs[tid])
            for tchunk in type_chunks_by_tid.get(tid, []):
                body.extend(tchunk)
        for mc in misc_chunks:
            body.extend(mc)

        pkg_hdr = bytearray(bpkg[:p_hsz])
        new_pkg_csz = p_hsz + len(body)
        struct.pack_into("<I", pkg_hdr, 4, new_pkg_csz)
        struct.pack_into("<IIIII", pkg_hdr, 268, new_ts_off, b_last_pub_t, new_ks_off, b_last_pub_k, b_tid_off)
        pkgs[target_pid] = bytes(pkg_hdr) + bytes(body)

        table_body = bytearray(new_gpool)
        for pid in sorted(pkgs):
            table_body.extend(pkgs[pid])
        for oc in others:
            table_body.extend(oc)
        total_sz = 12 + len(table_body)
        return struct.pack("<HHII", 0x0002, 12, total_sz, len(pkgs)) + bytes(table_body), allocated

    def prepare_base_apk(self) -> Path:
        """
        Extracts base.apk and merges split assets (xhdpi, arm64, etc.) and resources.arsc
        entries from an .apks bundle into one standalone APK.
        Uses a stamp file to reuse merged_universal_base.apk when the source hasn't changed.
        """
        self.work_dir.mkdir(parents=True, exist_ok=True)
        merged_apk = self.work_dir / "merged_universal_base.apk"

        if self.apk_input.suffix == ".apks" or (
            not self.apk_input.name.endswith(".apk")
            and zipfile.is_zipfile(self.apk_input)
            and ApkResourceReader._looks_like_apks(str(self.apk_input))
        ):
            src_stat = self.apk_input.stat()
            stamp_obj = {
                "source": str(self.apk_input),
                "size": src_stat.st_size,
                "mtime_ns": src_stat.st_mtime_ns,
            }
            if not self.fresh and merged_apk.exists() and self._merge_stamp_path.exists():
                try:
                    prev_stamp = json.loads(self._merge_stamp_path.read_text(encoding="utf-8"))
                    if prev_stamp == stamp_obj:
                        print(f"[*] Split bundle unchanged; reusing cached {merged_apk.name}")
                        return merged_apk
                except Exception:
                    pass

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

            self._merge_stamp_path.write_text(json.dumps(stamp_obj, indent=2), encoding="utf-8")
            return merged_apk

        return self.apk_input

    def _restore_pristine_decompiled(self, base_apk: Path) -> bool:
        """Restores modified stock files and removes created files using the patch journal."""
        if self.fresh or not (self.decompiled_dir / "apktool.yml").exists():
            return False
        if not (self._decompile_stamp_path.exists() and self._patch_journal_path.exists()):
            return False
        try:
            st = base_apk.stat()
            dstamp = json.loads(self._decompile_stamp_path.read_text(encoding="utf-8"))
            if dstamp.get("size") != st.st_size or dstamp.get("mtime_ns") != st.st_mtime_ns or not dstamp.get("pristine_ready"):
                return False
            journal = json.loads(self._patch_journal_path.read_text(encoding="utf-8"))
            created = journal.get("created", [])
            modified = journal.get("modified", [])
            prev_dex_dirs = set(journal.get("touched_dex_dirs", []))

            for rel in created:
                p = self.decompiled_dir / rel
                if p.exists():
                    p.unlink()

            for rel in modified:
                bak = self._pristine_backup_dir / rel
                if not bak.exists():
                    return False
                dst = self.decompiled_dir / rel
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(bak, dst)
                if rel.startswith("smali"):
                    prev_dex_dirs.add(rel.split("/", 1)[0])

            # Clear resource build intermediates (and DEX intermediates only for smali dirs we restored)
            build_apk = self.decompiled_dir / "build" / "apk"
            if build_apk.exists():
                for stale in ("resources.arsc",):
                    sp = build_apk / stale
                    if sp.exists():
                        sp.unlink()
                res_b = build_apk / "res"
                if res_b.exists():
                    shutil.rmtree(res_b)
                for sd in prev_dex_dirs:
                    dex_name = "classes.dex" if sd == "smali" else f"{sd.replace('smali_', '')}.dex"
                    dp = build_apk / dex_name
                    if dp.exists():
                        dp.unlink()

            self._journal_created.clear()
            self._journal_modified.clear()
            self._touched_dex_dirs.clear()
            self._dir_text_cache.clear()
            self._styles_cache = None
            self._journal_active = True
            self._save_journal()
            print(f"[*] Restored pristine decompiled workspace (removed {len(created)} created, reverted {len(modified)} modified files; skipped Apktool decode)")
            return True
        except Exception:
            return False

    def decompile(self, base_apk: Path):
        """Decompiles resources and Smali bytecode with Apktool (or restores pristine workspace via journal)."""
        if self._restore_pristine_decompiled(base_apk):
            return

        if self.decompiled_dir.exists():
            shutil.rmtree(self.decompiled_dir)
        if self._pristine_backup_dir.exists():
            shutil.rmtree(self._pristine_backup_dir)
        self._dir_text_cache.clear()
        self._styles_cache = None
        self._journal_created.clear()
        self._journal_modified.clear()
        self._touched_dex_dirs.clear()

        self._run_cmd(
            [shutil.which("apktool") or "apktool", "d", "-f", "-b", "-j", str(self._workers), str(base_apk), "-o", str(self.decompiled_dir)],
            "Decompiling APK with Apktool"
        )
        st = base_apk.stat()
        self._decompile_stamp_path.write_text(
            json.dumps({
                "source": str(base_apk),
                "size": st.st_size,
                "mtime_ns": st.st_mtime_ns,
                "pristine_ready": True,
            }, indent=2),
            encoding="utf-8",
        )
        self._journal_active = True
        self._save_journal()

    def _collect_smali_paths(self) -> List[Path]:
        """Collects all .smali file paths once via os.scandir."""
        smali_paths: List[Path] = []
        with os.scandir(self.decompiled_dir) as top_it:
            stack = [e.path for e in top_it if e.is_dir() and e.name.startswith("smali")]
        while stack:
            d = stack.pop()
            with os.scandir(d) as it:
                for entry in it:
                    if entry.is_dir(follow_symlinks=False):
                        stack.append(entry.path)
                    elif entry.name.endswith(".smali"):
                        smali_paths.append(Path(entry.path))
        return smali_paths

    def _patch_smali_unified(
        self,
        do_sig: bool = True,
        do_splits: bool = True,
        rename_package: Optional[str] = None,
    ) -> None:
        """Patches signature checks, MissingSplits, and optional package renaming in one Smali pass."""
        if do_sig:
            print("[*] Scanning Smali for signature checks...")
        elif do_splits:
            print("[*] Checking Smali for PlayCore MissingSplits...")
        elif rename_package:
            print(f"[*] Replacing package strings in Smali ({rename_package})...")

        smali_paths = self._collect_smali_paths()
        orig_pkg = "com.google.android.inputmethod.latin"
        orig_pkg_b = orig_pkg.encode("ascii")
        gsv_b = b"GoogleSignatureVerifier"
        sigutils_b = b"com/google/android/libraries/inputmethod/utils/SignatureUtils"
        unrec_b = b"APK is signed by unrecognized certificates"

        sig_method_pattern = re.compile(
            r"(\.method\s+[^\n(]+\((?:Landroid/content/pm/PackageInfo;Z|Landroid/content/pm/PackageInfo;|Ljava/lang/String;|I)\)Z[\s\S]*?\.end method)",
            re.MULTILINE,
        )
        sigutils_method_pattern = re.compile(
            r"(\.method\s+[^\n(]+\((?:Landroid/content/Context;Ljava/lang/String;|Landroid/content/Context;)\)Z[\s\S]*?\.end method)",
            re.MULTILINE,
        )
        run_method_pattern = re.compile(
            r"(\.method\s+[^\n(]+run\(\)V[\s\S]*?\.end method)",
            re.MULTILINE,
        )
        result_method_pattern = re.compile(
            r"(\.method\s+[^\n(]+\(Ljava/lang/String;\)(L[^;\s]+;)[\s\S]*?\.end method)",
            re.MULTILINE,
        )
        ms_pattern = re.compile(
            r"(\.method\s+protected(?:\s+final)?\s+onCreate\(Landroid/os/Bundle;\)V[\s\S]*?\.end method)"
        )
        if rename_package:
            pkg_pattern = re.compile(rf'(const-string(?:/jumbo)?\s+[vp]\d+,\s*)"{re.escape(orig_pkg)}([^"]*)"')
            flag_pattern = re.compile(rf'(\.field\s+.*STATICMENDELPACKAGENAME:Ljava/lang/String;\s*=\s*)"{re.escape(orig_pkg)}"')
        else:
            pkg_pattern = None
            flag_pattern = None

        def _process_smali(p: Path):
            fname = p.name
            check_ms = do_splits and ("PlayCoreMissingSplitsActivity" in fname or "MissingSplits" in fname)
            try:
                raw = p.read_bytes()
            except Exception:
                return None

            has_gsv = do_sig and (gsv_b in raw)
            has_su = do_sig and (sigutils_b in raw)
            has_unrec = do_sig and (unrec_b in raw)
            has_pkg = bool(rename_package) and (orig_pkg_b in raw)
            if not (check_ms or has_gsv or has_su or has_unrec or has_pkg):
                return None

            content = raw.decode("utf-8", errors="ignore")
            new_content = content
            logs: List[str] = []
            sig_methods = 0
            sig_classes = 0
            internal_cnt = 0
            ms_cnt = 0
            pkg_cnt = 0

            if has_gsv:
                before_gsv = new_content
                for match in sig_method_pattern.finditer(content):
                    method_text = match.group(1)
                    method_header = method_text.splitlines()[0]
                    if re.search(r"\b(?:abstract|native)\b", method_header):
                        continue
                    if (
                        "package info is not set correctly" in content
                        or "Package has more than one signature" in content
                        or "Test-keys aren't accepted on this build" in content
                        or "signatures" in method_text
                        or "Landroid/content/pm/PackageInfo;->signatures" in method_text
                        or "Landroid/content/pm/PackageInfo;Z" in method_header
                        or "Ljava/lang/String;" in method_header
                    ):
                        replacement = (
                            f"{method_header}\n"
                            "    .locals 1\n"
                            "    const/4 v0, 0x1\n"
                            "    return v0\n"
                            ".end method"
                        )
                        new_content = new_content.replace(method_text, replacement)
                        logs.append(f"  ✓ Bypassed signature check: {fname} -> {method_header.strip()}")
                        sig_methods += 1
                if new_content != before_gsv:
                    sig_classes = 1

                for match in result_method_pattern.finditer(new_content):
                    method_text = match.group(1)
                    ret_type = match.group(2)
                    if "sget-object " in method_text and f"{ret_type}->a:{ret_type}" in method_text:
                        method_header = method_text.splitlines()[0]
                        if re.search(r"\b(?:abstract|native)\b", method_header):
                            continue
                        replacement = (
                            f"{method_header}\n"
                            "    .locals 1\n"
                            f"    sget-object v0, {ret_type}->a:{ret_type}\n"
                            "    return-object v0\n"
                            ".end method"
                        )
                        new_content = new_content.replace(method_text, replacement)
                        logs.append(f"  ✓ Bypassed cert result check: {fname} -> {method_header.strip()}")
                        internal_cnt += 1

            if has_su:
                for match in sigutils_method_pattern.finditer(new_content):
                    method_text = match.group(1)
                    method_header = method_text.splitlines()[0]
                    if re.search(r"\b(?:abstract|native)\b", method_header):
                        continue
                    replacement = (
                        f"{method_header}\n"
                        "    .locals 1\n"
                        "    const/4 v0, 0x1\n"
                        "    return v0\n"
                        ".end method"
                    )
                    new_content = new_content.replace(method_text, replacement)
                    logs.append(f"  ✓ Bypassed SignatureUtils check: {fname} -> {method_header.strip()}")
                    internal_cnt += 1

            if has_unrec:
                for match in run_method_pattern.finditer(new_content):
                    method_text = match.group(1)
                    method_header = method_text.splitlines()[0]
                    if re.search(r"\b(?:abstract|native)\b", method_header):
                        continue
                    replacement = (
                        f"{method_header}\n"
                        "    .locals 0\n"
                        "    return-void\n"
                        ".end method"
                    )
                    new_content = new_content.replace(method_text, replacement)
                    logs.append(f"  ✓ Bypassed startup cert check: {fname} -> {method_header.strip()}")
                    internal_cnt += 1

            if check_ms and ms_pattern.search(new_content):
                replacement = (
                    ".method protected final onCreate(Landroid/os/Bundle;)V\n"
                    "    .registers 2\n"
                    "    invoke-virtual {p0}, Landroid/app/Activity;->finish()V\n"
                    "    return-void\n"
                    ".end method"
                )
                nc2 = ms_pattern.sub(replacement, new_content)
                if nc2 != new_content:
                    new_content = nc2
                    logs.append(f"  ✓ Skipped MissingSplits in {fname}")
                    ms_cnt += 1

            if has_pkg and pkg_pattern is not None and flag_pattern is not None:
                new_content, c1 = pkg_pattern.subn(rf'\1"{rename_package}\2"', new_content)
                new_content, c2 = flag_pattern.subn(rf'\1"{rename_package}"', new_content)
                pkg_cnt = c1 + c2

            if new_content != content:
                return (p, new_content, logs, sig_methods, sig_classes, internal_cnt, ms_cnt, pkg_cnt)
            return None

        tot_sig_methods = 0
        tot_sig_classes = 0
        tot_internal = 0
        tot_ms = 0
        tot_pkg_files = 0
        tot_pkg_refs = 0

        with ThreadPoolExecutor(max_workers=self._workers) as ex:
            for item in ex.map(_process_smali, smali_paths, chunksize=64):
                if item is None:
                    continue
                p, new_content, logs, sm, sc, ic, mc, pc = item
                self._backup_before_modify(p)
                p.write_text(new_content, encoding="utf-8")
                for ln in logs:
                    print(ln)
                tot_sig_methods += sm
                tot_sig_classes += sc
                tot_internal += ic
                tot_ms += mc
                if pc > 0:
                    tot_pkg_files += 1
                    tot_pkg_refs += pc

        if do_sig:
            print(f"[*] Signature checks patched: {tot_sig_methods} method(s) in {tot_sig_classes} class(es).")
            print(f"[*] Internal cert checks patched: {tot_internal} method(s).")
        if do_splits:
            print(f"[*] MissingSplits patched: {tot_ms}")
        if rename_package:
            print(f"  ✓ Updated {tot_pkg_refs} package/authority strings across {tot_pkg_files} Smali files.")

    def patch_signature_verification(self):
        """Finds and bypasses GoogleSignatureVerifier & internal cert checks."""
        self._patch_smali_unified(do_sig=True, do_splits=False, rename_package=None)

    def patch_missing_splits(self):
        """Skips PlayCore MissingSplits check on startup."""
        self._patch_smali_unified(do_sig=False, do_splits=True, rename_package=None)

    def patch_manifest(self, rename_package: Optional[str] = None):
        """
        Cleans up manifest permissions, removes split-APK metadata so it runs standalone,
        and optionally updates package name and provider authorities.
        """
        print("[*] Updating AndroidManifest.xml...")
        manifest_path = self.decompiled_dir / "AndroidManifest.xml"
        content = manifest_path.read_text(encoding="utf-8")

        content = re.sub(r'android:protectionLevel="knownSigner\|signature"', 'android:protectionLevel="normal"', content)
        content = re.sub(r'android:knownCerts="@[^"]*"', '', content)
        content = re.sub(r'\s*android:isSplitRequired="true"', '', content)
        content = re.sub(r'\s*android:requiredSplitTypes="[^"]*"', '', content)
        content = re.sub(r'\s*android:splitTypes="[^"]*"', '', content)
        content = re.sub(r'<meta-data[^>]*com\.android\.vending\.splits[^>]*/>', '', content)

        if rename_package:
            print(f"[*] Renaming package in manifest to: {rename_package}...")
            orig_pkg = "com.google.android.inputmethod.latin"
            content = content.replace(f'package="{orig_pkg}"', f'package="{rename_package}"')
            content = content.replace(f'android:authorities="{orig_pkg}', f'android:authorities="{rename_package}')
            content = content.replace(f'"{orig_pkg}.', f'"{rename_package}.')
            content = content.replace(f':{orig_pkg}"', f':{rename_package}"')
            content = content.replace(f'deeplink.{orig_pkg}', f'deeplink.{rename_package}')

            target_tag = f"<configuration-package>{orig_pkg}</configuration-package>"
            repl_tag = f"<configuration-package>{rename_package}</configuration-package>"
            for xml_file, xml_txt in list(self._get_dir_texts("res/xml").items()):
                if target_tag in xml_txt:
                    self._write_decompiled_text(xml_file, xml_txt.replace(target_tag, repl_tag))

        self._write_decompiled_text(manifest_path, content)
        print("  ✓ Updated AndroidManifest.xml.")

    def patch_smali_authorities(self, new_package: str):
        """Updates hardcoded package names and provider authorities across Smali files."""
        self._patch_smali_unified(do_sig=False, do_splits=False, rename_package=new_package)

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
        attr_b = (b"shiftDrawingOffsetForStartOverhang", b"supportsConnectionlessStylusHandwriting")
        attr_pattern = re.compile(
            r'\s+(?:' + "|".join(re.escape(a) for a in unsupported_attrs) + r')="[^"]*"'
        )
        null_re = re.compile(r"<(?:bitmap|nine-patch)\b[^>]*\bandroid:src=\"@null\"")

        res_root = self.decompiled_dir / "res"
        xml_targets: List[Path] = []
        draw_targets: List[Path] = []
        if res_root.is_dir():
            with os.scandir(res_root) as it:
                for de in it:
                    if not de.is_dir():
                        continue
                    dn = de.name
                    if dn == "layout" or dn == "xml" or dn.startswith(("layout-", "xml-")):
                        with os.scandir(de.path) as fit:
                            for fe in fit:
                                if fe.name.endswith(".xml") and fe.is_file():
                                    xml_targets.append(Path(fe.path))
                    elif dn.startswith("drawable"):
                        with os.scandir(de.path) as fit:
                            for fe in fit:
                                if fe.name.endswith(".xml") and fe.is_file():
                                    draw_targets.append(Path(fe.path))

        def _check_attr(p: Path):
            try:
                raw = p.read_bytes()
            except Exception:
                return None
            if not (attr_b[0] in raw or attr_b[1] in raw):
                return None
            content = raw.decode("utf-8", errors="ignore")
            new_content = attr_pattern.sub("", content)
            return (p, new_content) if new_content != content else None

        def _check_null_draw(p: Path):
            try:
                raw = p.read_bytes()
            except Exception:
                return None
            if b"@null" not in raw:
                return None
            c = raw.decode("utf-8", errors="ignore")
            return p.name if null_re.search(c) else None

        modified = 0
        broken_bitmaps: List[str] = []
        with ThreadPoolExecutor(max_workers=self._workers) as ex:
            for res in ex.map(_check_attr, xml_targets, chunksize=64):
                if res is not None:
                    p, new_content = res
                    self._write_decompiled_text(p, new_content)
                    modified += 1
            for bname in ex.map(_check_null_draw, draw_targets, chunksize=64):
                if bname is not None:
                    broken_bitmaps.append(bname)

        print(f"  ✓ Stripped unsupported framework attributes from {modified} resource file(s).")
        if broken_bitmaps:
            print(f"[!] WARNING: {len(broken_bitmaps)} drawable XML(s) still contain invalid src=\"@null\": {', '.join(broken_bitmaps[:10])}")

    @staticmethod
    def _sanitize_aapt_literals_text(content: str) -> Tuple[str, bool]:
        """Escapes unescaped leading '@'/'?' literals in XML text attributes (data, popup_label, value)."""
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
        return new_content, new_content != content

    def _sanitize_aapt_literals(self, xml_path: Path):
        """
        Escapes unescaped leading '@'/'?' literals in XML text attributes (data, popup_label, value)
        without touching genuine @id/@string/@drawable/... or ?attr/... resource references.
        """
        content = xml_path.read_text(encoding="utf-8")
        new_content, changed = self._sanitize_aapt_literals_text(content)
        if changed:
            self._write_decompiled_text(xml_path, new_content)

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
            self._write_decompiled_text(ids_path, ids_content)
            print(f"  ✓ Registered {len(missing_ids)} custom @id entries in res/values/ids.xml")

    def _discover_gboard_slots(self) -> Dict[str, Any]:
        """
        Dynamically discovers Gboard's prime header/candidates base XML, QWERTY keyboard_group XML,
        non-prime (digit/symbol) include XML, English IME XMLs, and MaterialRectangularPopupView ref.
        """
        xml_dir = self.decompiled_dir / "res" / "xml"
        xml_texts = self._get_dir_texts("res/xml")
        layout_texts = self._get_dir_texts("res/layout")
        styles_txt, _, _ = self._get_styles_data()

        base_prime_xml: Optional[Path] = None
        qwerty_group_xml: Optional[Path] = None
        non_prime_xml: Optional[Path] = None
        a11y_xml: Optional[Path] = None
        en_ime_xmls: List[Path] = []
        rect_popup_ref: Optional[str] = None

        for f, txt in xml_texts.items():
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
            ime_txt = xml_texts.get(ime_xml) or ime_xml.read_text(encoding="utf-8", errors="ignore")
            for inc_stem in re.findall(r'<include\s+href="@xml/([^"]+)"', ime_txt):
                cand = xml_dir / f"{inc_stem}.xml"
                cand_txt = xml_texts.get(cand)
                if cand_txt is None and cand.exists():
                    cand_txt = cand.read_text(encoding="utf-8", errors="ignore")
                if cand_txt and "<keyboard_group" in cand_txt and 'variant="qwerty"' in cand_txt and "<merge def=" in cand_txt:
                    qwerty_group_xml = cand
                    break
            if qwerty_group_xml:
                break

        if not qwerty_group_xml:
            for f, txt in xml_texts.items():
                if ("<keyboard_group" in txt
                        and 'variant="qwerty"' in txt
                        and '<keyboard def="{lang_def}" type="prime">' in txt
                        and "<merge def=" in txt):
                    qwerty_group_xml = f
                    break

        if qwerty_group_xml:
            q_txt = xml_texts.get(qwerty_group_xml) or qwerty_group_xml.read_text(encoding="utf-8", errors="ignore")
            a11y_m = re.search(r'<include\s+href="@xml/([^"]+)"\s+support_a11y_keyboard="true"', q_txt)
            if a11y_m:
                cand = xml_dir / f"{a11y_m.group(1)}.xml"
                if cand in xml_texts or cand.exists():
                    a11y_xml = cand
            inc_matches = re.findall(r'<include\s+href="@xml/([^"]+)"\s*/>', q_txt)
            for stem in reversed(inc_matches):
                cand = xml_dir / f"{stem}.xml"
                cand_txt = xml_texts.get(cand)
                if cand_txt is None and cand.exists():
                    cand_txt = cand.read_text(encoding="utf-8", errors="ignore")
                if cand_txt and ('type="symbol"' in cand_txt or 'type="digit"' in cand_txt):
                    non_prime_xml = cand
                    break

        # Discover multi-key long-press popup layout/attr (prefer balanced MaterialRectangularPopupView)
        if layout_texts:
            rect_layouts = []
            for lf, ltxt in layout_texts.items():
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

    @staticmethod
    def _inject_popup_layout_text(
        content: str,
        popup_ref: Optional[str],
        flick_cross: Optional[str] = None,
        flick_label: Optional[str] = None,
        flick_slideup: Optional[str] = None,
    ) -> Tuple[str, bool]:
        work = content
        ja_cross_tgt = flick_cross or "@layout/popup_bubble_ja_support"
        ja_lbl_tgt = flick_label or "@layout/popup_bubble_ja_label_large"
        ja_up_tgt = flick_slideup or "@layout/popup_bubble_ja_label_large_slideup"
        work = work.replace('"@layout/gl_popup_ja_cross_placeholder"', f'"{ja_cross_tgt}"')
        work = work.replace('"@layout/gl_popup_ja_label_placeholder"', f'"{ja_lbl_tgt}"')
        work = work.replace('"@layout/gl_popup_ja_slideup_placeholder"', f'"{ja_up_tgt}"')
        placeholder = ' popup_layout="@layout/gl_popup_rect_placeholder"'
        if not popup_ref:
            if placeholder in work:
                work = work.replace(placeholder, "")
            elif '"@layout/gl_popup_rect_placeholder"' in work:
                work = work.replace(' popup_layout="@layout/gl_popup_rect_placeholder"', "")
            return work, work != content
        work = work.replace('"@layout/gl_popup_rect_placeholder"', f'"{popup_ref}"') if "@layout/gl_popup_rect_placeholder" in work else work
        splitter_m = re.search(r'<softkey(?:_list|s)[^>]*splitter="([^"]+)"', work)
        splitter = splitter_m.group(1) if splitter_m else ","

        def _add_popup(match: re.Match) -> str:
            tag = match.group(0)
            if "popup_layout=" in tag or 'type="LONG_PRESS"' not in tag:
                return tag
            lbl_m = re.search(r'popup_label="([^"]*)"', tag)
            kc_m = re.search(r'keycode="([^"]*)"', tag)
            kc_val = (kc_m.group(1) if kc_m else "").upper()
            intent_m = re.search(r'intention="([^"]*)"', tag)
            intent_val = (intent_m.group(1) if intent_m else "").upper()
            if lbl_m and lbl_m.group(1).strip() != "" and (
                splitter in lbl_m.group(1)
                or kc_val in ("ALPHABET", "PLAIN_TEXT", "DEAD_KEY", "ALPHABET_LONG_PRESS")
                or any(tok in intent_val for tok in ("COMMIT", "DECODE"))
            ):
                return tag.replace('type="LONG_PRESS"', f'type="LONG_PRESS" popup_layout="{popup_ref}"')
            return tag

        new_content = re.sub(r'<action\b[^>]*/>', _add_popup, work)
        return new_content, new_content != content

    def _inject_popup_layout_attr(self, xml_path: Path, popup_ref: Optional[str]):
        """Adds popup_layout to LONG_PRESS popup actions when omitted."""
        if not popup_ref or not xml_path.exists():
            return
        content = xml_path.read_text(encoding="utf-8")
        new_content, changed = self._inject_popup_layout_text(content, popup_ref)
        if changed:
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
            a_clean = a11y_stem[5:] if a11y_stem.startswith("@xml/") else a11y_stem
            lines.append(f'        <include href="@xml/{a_clean}" support_a11y_keyboard="true" />')
        bp_clean = base_prime_stem[5:] if base_prime_stem.startswith("@xml/") else base_prime_stem
        ck_clean = custom_kb_stem[5:] if custom_kb_stem.startswith("@xml/") else custom_kb_stem
        lines.append(f'        <keyboard def="@xml/{bp_clean}" type="prime">')
        lines.append(f'            <merge def="@xml/{ck_clean}" />')
        lines.append('        </keyboard>')
        if non_prime_stem:
            np_clean = non_prime_stem[5:] if non_prime_stem.startswith("@xml/") else non_prime_stem
            lines.append(f'        <include href="@xml/{np_clean}" />')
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
                    if "ime_class" not in out and xml_p.name.startswith("ime_"):
                        mc = re.search(r'\bclass="([^"]+)"', txt)
                        if mc and mc.group(1).strip():
                            out["ime_class"] = mc.group(1).strip()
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
        self._write_decompiled_text(strings_path, content)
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
        if not raw_lang or norm_lang.lower() == "en":
            return en_imes
        if base_lang == "en":
            exact_en: List[Path] = []
            for f in en_imes:
                try:
                    txt = f.read_text(encoding="utf-8", errors="ignore")
                except Exception:
                    continue
                m = re.search(r'<ime\b[^>]*\blanguage="([^"]+)"', txt)
                if m and m.group(1).strip().lower() == norm_lang.lower():
                    exact_en.append(f)
            return exact_en if exact_en else en_imes

        exact_matches: List[Path] = []
        base_matches: List[Path] = []
        for f, txt in self._get_dir_texts("res/xml").items():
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
                    self._copy_decompiled_file(f, dst_f)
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
        self._copy_decompiled_file(custom_keyboard_xml, dst_kb_xml)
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
                    self._write_decompiled_text(ime_xml, new_txt)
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
            self._write_decompiled_text(qwerty_group_xml, new_q)
            print(f"  ✓ Swapped shared QWERTY template {qwerty_group_xml.name} -> {base_prime_xml.stem} + {dst_kb_xml.stem}")
        elif patched_imes == 0:
            self._copy_decompiled_file(dst_kb_xml, base_prime_xml)
            print(f"  -> Fallback overwrite on {base_prime_xml.name}")

    @staticmethod
    def _resolve_variant_display_name(layout_dir: Path, variant: str) -> str:
        """Extracts and XML-unescapes the human-readable variant label for a compiled layout."""
        display_name = variant.replace("_", " ").title()
        snippet_path = layout_dir / "method_subtype_snippet.xml"
        if snippet_path.exists():
            lbl_m = re.search(r'android:label="([^"]+)"', snippet_path.read_text(encoding="utf-8", errors="ignore"))
            if lbl_m:
                return html.unescape(lbl_m.group(1)).lstrip("\\")
        for kg_path in sorted(layout_dir.glob("keyboard_group_*.xml")):
            kg_m = re.search(r'variant_label="([^"]+)"', kg_path.read_text(encoding="utf-8", errors="ignore"))
            if kg_m:
                return html.unescape(kg_m.group(1)).lstrip("\\")
        return display_name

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
            self._copy_decompiled_file(xml_file, dst)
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
            display_name = self._resolve_variant_display_name(layout_dir, variant)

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
                    self._write_decompiled_text(ime_xml, new_txt)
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
                self._write_decompiled_text(method_xml_path, method_content)
                print("  ✓ Appended new subtype to res/xml/method.xml")

    def _discover_native_theme_tokens(self) -> Dict[str, Any]:
        """
        Dynamically discovers native Gboard styles, inner softkey layouts, icon attributes,
        and action mappings from res/values/styles.xml, res/layout/*.xml, and res/xml/*.xml
        using semantic android:tag and softkey structure rather than hardcoded hex IDs.
        """
        res_dir = self.decompiled_dir / "res"
        layout_dir = res_dir / "layout"
        android_ns = "{http://schemas.android.com/apk/res/android}"

        _, styles, tag_to_styles = self._get_styles_data()
        layout_texts = self._get_dir_texts("res/layout")
        xml_texts = self._get_dir_texts("res/xml")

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
            "special_icons": {},
            "ui_icons": {},
            "action_icons": {},
            "icon_alpha_value": 179,
            "daynight_theme": None,
            "daynight_theme_id": 0,
            "dynamic_layouts": [],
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
        if layout_texts and tokens["body_view_style"]:
            style_ref = f'@style/{tokens["body_view_style"]}'
            for lf, txt in layout_texts.items():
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
                u_txt = layout_texts.get(upper_p)
                b_txt = layout_texts.get(bottom_p)
                if u_txt is None or b_txt is None:
                    continue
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

        # 3. Discover softkey layouts & icons from cached res/xml/*.xml
        softkeys_by_id: Dict[str, Tuple[Path, Any]] = {}
        if xml_texts:
            qwerty_lbl_styles = set(tag_to_styles.get(".label.text-size-qwerty", []))
            dyn_lbl_styles = set(tag_to_styles.get(".label.dynamic.text-size-qwerty", []))
            action_mapping_cands: List[Tuple[Path, str, ET.Element]] = []
            shift_mapping_cands: List[Tuple[Path, str, ET.Element]] = []

            for xf, txt in xml_texts.items():
                if "<softkey" not in txt and "<key_mapping" not in txt:
                    continue
                # Quick skip when file neither contains softkeys/templates nor key mappings of interest
                need_action = (not tokens["action_state_mappings"]) and ("IME_ACTION_SEARCH" in txt and "@id/key_pos_ime_action" in txt)
                need_shift_km = (
                    (not tokens["shift_on"] or not tokens["shift_caps"])
                    and "@id/key_pos_shift" in txt
                    and "SHIFT_LOCK,CAPS_LOCK" in txt
                    and "SHIFT,CAPS" in txt
                    and "@id/key_pos_move_cursor" not in txt
                )
                has_softkey = "<softkey" in txt
                if not (has_softkey or need_action or need_shift_km):
                    continue
                try:
                    xroot = ET.fromstring(txt)
                except Exception:
                    continue

                if has_softkey:
                    has_globe_hint = not tokens["globe_icon_ref"] and 'data="globe"' in txt and 'SWITCH_TO_NEXT_LANGUAGE' in txt
                    has_del_hint = not tokens["del_icon_ref"] and 'keycode="DEL"' in txt and 'repeatable="true"' in txt
                    has_space_hint = not tokens["space_layout"] and 'keycode="SPACE"' in txt and 'long_press_delay="500"' in txt
                    has_shoff_hint = not tokens["shift_off"] and 'keycode="SHIFT_LEFT"' in txt and 'DOUBLE_TAP' in txt

                    for sk in xroot.iter("softkey"):
                        sid = sk.get("id")
                        if sid:
                            softkeys_by_id[sid] = (xf, sk)
                        if has_globe_hint and not tokens["globe_icon_ref"]:
                            acts = [a for a in sk.findall("action") if a.get("keycode") == "SWITCH_TO_NEXT_LANGUAGE" and a.get("data") == "globe"]
                            ico = sk.find("icon")
                            if acts and ico is not None and ico.get("value", "").startswith("@attr/"):
                                tokens["func_icon_layout"] = tokens["func_icon_layout"] or sk.get("layout")
                                tokens["func_icon_id"] = tokens["func_icon_id"] or ico.get("location")
                                tokens["globe_icon_ref"] = ico.get("value")
                                tokens["icon_alpha_ref"] = tokens["icon_alpha_ref"] or sk.get("alpha")
                        if has_del_hint and not tokens["del_icon_ref"]:
                            acts = [a for a in sk.findall("action") if a.get("keycode") == "DEL" and a.get("repeatable") == "true"]
                            ico = sk.find("icon")
                            if acts and ico is not None and ico.get("value", "").startswith("@drawable/"):
                                if not tokens["func_icon_layout"] or sk.get("layout") == tokens["func_icon_layout"]:
                                    tokens["del_icon_ref"] = ico.get("value")
                        if has_space_hint and not tokens["space_layout"]:
                            acts = [a for a in sk.findall("action") if a.get("keycode") == "SPACE" and a.get("data") == " "]
                            lbl = sk.find("label")
                            inc = sk.find("include")
                            if acts and lbl is not None and lbl.get("value") == " " and inc is not None:
                                tokens["space_layout"] = sk.get("layout")
                                tokens["space_label_id"] = lbl.get("location")
                                tokens["space_ext_include"] = inc.get("href")
                        if has_shoff_hint and not tokens["shift_off"]:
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

                    if not tokens["qwerty_label_layout"] or not tokens["dynamic_label_layout"] or not tokens["func_label_layout"]:
                        for skt in xroot.iter("softkey_template"):
                            if not tokens["qwerty_label_layout"] or not tokens["dynamic_label_layout"]:
                                acts = skt.findall("action")
                                lbls = skt.findall("label")
                                if len(lbls) == 1 and any(a.get("keycode") == "ALPHABET" and "DECODE" in (a.get("intention") or "") for a in acts):
                                    lay = skt.get("layout", "")
                                    if lay.startswith("@layout/"):
                                        lpath = layout_dir / (lay.replace("@layout/", "") + ".xml")
                                        ltxt = layout_texts.get(lpath)
                                        if ltxt is None and lpath.exists():
                                            ltxt = lpath.read_text(encoding="utf-8", errors="ignore")
                                        if ltxt:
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

                if need_action:
                    action_mapping_cands.append((xf, txt, xroot))
                if need_shift_km:
                    shift_mapping_cands.append((xf, txt, xroot))

            for xf, txt, xroot in action_mapping_cands:
                if tokens["action_state_mappings"]:
                    break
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

            for xf, txt, xroot in shift_mapping_cands:
                if tokens["shift_on"] and tokens["shift_caps"]:
                    break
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
                for xf, txt in xml_texts.items():
                    if ent_id in txt and 'keycode="ENTER"' in txt and 'param_data="done"' in txt:
                        tokens["action_softkeys_xml"] = xf.stem
                        break

        return tokens

    _GL_IC_TO_SPECIAL_KEY: Dict[str, str] = {
        "@drawable/gl_ic_shift": "SHIFT",
        "@drawable/gl_ic_backspace": "DELETE",
        "@drawable/gl_ic_return": "ENTER",
        "@drawable/gl_ic_emoji": "EMOJI",
        "@drawable/gl_ic_globe": "GLOBE_SWITCH",
        "@drawable/gl_ic_mic": "VOICE",
        "@drawable/gl_ic_clipboard": "CLIPBOARD",
        "@drawable/gl_ic_settings": "SETTINGS",
        "@drawable/gl_ic_one_handed": "ONE_HANDED",
        "@drawable/gl_ic_float_keyboard": "FLOAT_KEYBOARD",
    }

    @staticmethod
    def _scan_drawable_arsc_fast(reader: ApkResourceReader) -> Tuple[Dict[int, int], Dict[int, List[str]]]:
        """Collects drawable alias mappings (dt=1) and drawable XML/file paths (dt=3) from ARSC."""
        drw_aliases: Dict[int, int] = {}
        drw_files: Dict[int, List[str]] = {}
        if not reader.arsc_loaded:
            return drw_aliases, drw_files
        if reader._preloaded_arsc_bytes is not None:
            arsc = reader._preloaded_arsc_bytes
        elif "resources.arsc" in reader._zip_names:
            arsc = reader._read_zip_bytes("resources.arsc")
        else:
            return drw_aliases, drw_files
        if len(arsc) < 12 or _UNPACK_H(arsc, 0)[0] != 0x0002:
            return drw_aliases, drw_files
        _, hdr_sz, total_sz, _ = struct.unpack_from("<HHII", arsc, 0)
        off = hdr_sz
        limit = min(total_sz, len(arsc))
        gs = None
        while off + 8 <= limit:
            ctype, chdr, csz = _UNPACK_HHI(arsc, off)
            if csz < 8:
                break
            if ctype == 0x0001:
                gs = _LazyStringPool(arsc, off)
            elif ctype == 0x0200 and off + 280 <= limit and gs is not None:
                pkg_id = _UNPACK_I(arsc, off + 8)[0]
                tso = _UNPACK_I(arsc, off + 268)[0]
                ts = _decode_strpool_strings(arsc[off + tso : off + csz]) if tso else []
                poff = off + chdr
                plimit = off + csz
                while poff + 8 <= plimit:
                    pct, phdr, pcsz = _UNPACK_HHI(arsc, poff)
                    if pcsz < 8:
                        break
                    if pct == 0x0201 and poff + 20 <= plimit:
                        tid = arsc[poff + 8]
                        tflags = arsc[poff + 9]
                        ecnt, estart = _UNPACK_II(arsc, poff + 12)
                        tname = ts[tid - 1] if 0 < tid <= len(ts) else ""
                        if tname == "drawable":
                            base_ep = poff + estart
                            pos = poff + phdr
                            for i in range(ecnt):
                                if tflags & 0x01:
                                    if pos + i * 4 + 4 > poff + pcsz:
                                        break
                                    idx, eo = struct.unpack_from("<HH", arsc, pos + i * 4)
                                    if eo == 0xFFFF:
                                        continue
                                    ep = base_ep + eo * 4
                                elif tflags & 0x02:
                                    if pos + i * 2 + 2 > poff + pcsz:
                                        break
                                    idx = i
                                    eo = _UNPACK_H(arsc, pos + i * 2)[0]
                                    if eo == 0xFFFF:
                                        continue
                                    ep = base_ep + eo * 4
                                else:
                                    if pos + i * 4 + 4 > poff + pcsz:
                                        break
                                    idx = i
                                    eo = struct.unpack_from("<i", arsc, pos + i * 4)[0]
                                    if eo == -1:
                                        continue
                                    ep = base_ep + eo
                                if ep + 8 > poff + pcsz:
                                    continue
                                sz, fl, data_w = _UNPACK_HHI(arsc, ep)
                                if fl & 0x0008:  # FLAG_COMPACT
                                    dt = (fl >> 8) & 0xFF
                                    rid = (pkg_id << 24) | (tid << 16) | idx
                                    if dt == 3 and data_w < len(gs):
                                        drw_files.setdefault(rid, []).append(gs[data_w])
                                    elif dt == 1:
                                        drw_aliases[rid] = data_w
                                elif not (fl & 1) and ep + sz + 8 <= poff + pcsz:
                                    _, _, dt, dd = _UNPACK_HBBI(arsc, ep + sz)
                                    rid = (pkg_id << 24) | (tid << 16) | idx
                                    if dt == 3 and dd < len(gs):
                                        drw_files.setdefault(rid, []).append(gs[dd])
                                    elif dt == 1:
                                        drw_aliases[rid] = dd
                    poff += pcsz
            off += csz
        return drw_aliases, drw_files

    def _discover_extra_native_icons_fast(
        self,
        reader: ApkResourceReader,
        tokens: Dict[str, Any],
        xml_targets: List[str],
        layout_targets: List[str],
    ) -> None:
        """Discovers native Gboard special-key icons, action icons, UI icons, theme, and dynamic layouts."""
        android_ns = f"{{{ANDROID_NS}}}"
        drw_aliases, drw_files = self._scan_drawable_arsc_fast(reader)

        attr_to_drawable: Dict[int, str] = {}
        icon_alpha_val: Optional[int] = None
        alpha_attr_rid = reader._parse_res_id_token(tokens.get("icon_alpha_ref") or "")
        for _srid, (_prid, items) in reader.rid_to_style.items():
            for aid, dt, dd, _vs in items:
                if dt == 1 and (reader.rid_to_type.get(dd) == "drawable" or (dd >> 16) == 0x7F08):
                    tgt = drw_aliases.get(dd, dd)
                    has_base_file = bool(drw_files.get(tgt))
                    if aid not in attr_to_drawable or has_base_file:
                        if has_base_file or aid not in attr_to_drawable:
                            attr_to_drawable[aid] = reader.rid_to_ref.get(dd) or f"@drawable/APKTOOL_DUMMYVAL_0x{dd:08x}"
                if alpha_attr_rid and aid == alpha_attr_rid and dt in (16, 17) and icon_alpha_val is None and 60 <= dd <= 255:
                    icon_alpha_val = int(dd)
        if icon_alpha_val is not None:
            tokens["icon_alpha_value"] = icon_alpha_val

        def resolve_drawable_ref(ref: Optional[str]) -> Optional[str]:
            if not ref:
                return None
            if ref.startswith("?"):
                ref = "@attr/" + ref[1:]
            if ref.startswith("@attr/"):
                arid = reader._parse_res_id_token(ref)
                if arid and arid in attr_to_drawable:
                    return attr_to_drawable[arid]
            if ref.startswith("@0x"):
                rid = reader._parse_res_id_token(ref)
                if rid and (reader.rid_to_type.get(rid) == "drawable" or (rid >> 16) == 0x7F08):
                    return reader.rid_to_ref.get(rid) or f"@drawable/APKTOOL_DUMMYVAL_0x{rid:08x}"
            return ref

        def in_base_drawable(ref: Optional[str]) -> bool:
            rid = reader._parse_res_id_token(ref or "")
            return bool(rid and drw_files.get(drw_aliases.get(rid, rid)))

        def vector_paths(ref: Optional[str]) -> Tuple[bool, str, str]:
            rid = reader._parse_res_id_token(resolve_drawable_ref(ref) or "")
            if not rid:
                return False, "", ""
            tgt = drw_aliases.get(rid, rid)
            for fp in drw_files.get(tgt, []):
                if fp.endswith(".xml") and fp in reader._zip_names:
                    el = reader.parse_xml(fp)
                    if el is not None and el.tag == "vector":
                        tint = el.get(f"{android_ns}tint") or ""
                        paths = " ".join((p.get(f"{android_ns}pathData") or "") for p in el.findall("path"))
                        return True, tint, paths
            return False, "", ""

        special_icons: Dict[str, str] = {}
        ui_icons: Dict[str, str] = {}
        action_icons: Dict[str, str] = {}

        if tokens.get("shift_off") and tokens["shift_off"].get("icon"):
            special_icons["SHIFT"] = tokens["shift_off"]["icon"]
            sh_concrete = resolve_drawable_ref(tokens["shift_off"]["icon"])
            if sh_concrete and in_base_drawable(sh_concrete):
                ui_icons["shift"] = sh_concrete
        if tokens.get("shift_caps") and tokens["shift_caps"].get("icon"):
            special_icons["CAPS_LOCK"] = tokens["shift_caps"]["icon"]
        if tokens.get("del_icon_ref"):
            special_icons["DELETE"] = tokens["del_icon_ref"]
            ui_icons["backspace"] = tokens["del_icon_ref"]
        if tokens.get("globe_icon_ref"):
            special_icons["GLOBE_SWITCH"] = tokens["globe_icon_ref"]
            gl_concrete = resolve_drawable_ref(tokens["globe_icon_ref"])
            if gl_concrete:
                ui_icons["globe"] = gl_concrete

        settings_vec_pref: Optional[str] = None
        settings_fallback: Optional[str] = None
        one_hand_counts: Dict[str, int] = {}

        for xp in xml_targets:
            raw = reader._read_zip_bytes(xp)
            has_sk = self._axml_raw_contains(raw, b"softkey")
            has_pref = self._axml_raw_contains(raw, b"SettingsFragment") or self._axml_raw_contains(raw, b"ThemeListingFragment")
            if not (has_sk or has_pref):
                continue
            xr = reader.parse_xml(xp)
            if xr is None:
                continue

            if has_pref:
                for el in xr.iter():
                    frag = el.get(f"{android_ns}fragment") or ""
                    ico_val = resolve_drawable_ref(el.get(f"{android_ns}icon"))
                    if not ico_val:
                        continue
                    if frag.endswith(".VoiceSettingsFragment"):
                        special_icons["VOICE"] = ico_val
                    elif frag.endswith("TraditionalVoiceSettingsFragment") and "VOICE" not in special_icons:
                        special_icons["VOICE"] = ico_val
                    elif frag.endswith(".ClipboardSettingsFragment") and "CLIPBOARD" not in special_icons:
                        special_icons["CLIPBOARD"] = ico_val
                    elif frag.endswith(".ThemeListingFragment") and "palette" not in ui_icons:
                        ui_icons["palette"] = ico_val
                    elif frag.endswith(".PreferencesSettingsFragment") and "tune" not in ui_icons:
                        ui_icons["tune"] = ico_val

            if has_sk:
                for sk in xr.iter("softkey"):
                    acts = sk.findall("action")
                    icos = [i.get("value") for i in sk.findall("icon") if i.get("value")]
                    if icos:
                        iv = icos[0]
                        if len(acts) == 1:
                            kc1 = acts[0].get("keycode") or ""
                            if kc1 == "DPAD_LEFT" and "ARROW_LEFT" not in special_icons:
                                special_icons["ARROW_LEFT"] = iv
                            elif kc1 == "DPAD_RIGHT" and "ARROW_RIGHT" not in special_icons:
                                special_icons["ARROW_RIGHT"] = iv
                            elif kc1 == "DPAD_UP" and "ARROW_UP" not in special_icons:
                                special_icons["ARROW_UP"] = iv
                            elif kc1 == "DPAD_DOWN" and "ARROW_DOWN" not in special_icons:
                                special_icons["ARROW_DOWN"] = iv
                            elif kc1 == "UNDO" and "UNDO" not in special_icons:
                                special_icons["UNDO"] = iv
                            elif kc1 == "CAPS_LOCK":
                                if "CAPS_LOCK" not in special_icons:
                                    special_icons["CAPS_LOCK"] = iv
                                if "shift" not in ui_icons and in_base_drawable(iv):
                                    ui_icons["shift"] = iv
                        for a in acts:
                            kc = a.get("keycode") or ""
                            dt = a.get("data") or ""
                            if kc == "ENTER" and "ENTER" not in special_icons:
                                special_icons["ENTER"] = iv
                            elif kc == "TAB" and "TAB" not in special_icons:
                                special_icons["TAB"] = iv
                            elif kc == "HIDE_KEYBOARD" and "HIDE_KEYBOARD" not in special_icons:
                                special_icons["HIDE_KEYBOARD"] = iv
                            elif kc == "LAUNCH_PREFERENCE_ACTIVITY" and not settings_fallback:
                                settings_fallback = iv
                            elif (kc == "OPEN_EXTENSION" and "IEmojiOrGifExtension" in dt) or (kc == "SWITCH_KEYBOARD" and dt == "smiley"):
                                if "EMOJI" not in special_icons:
                                    special_icons["EMOJI"] = iv
                    for a in acts:
                        if a.get("keycode") == "SWITCH_TO_ONE_HANDED_MODE":
                            pi = a.get("popup_icon") or ""
                            if pi:
                                is_vec, _t, paths = vector_paths(pi)
                                if not is_vec or ("L876,876" not in paths and "L28,140" not in paths):
                                    one_hand_counts[pi] = one_hand_counts.get(pi, 0) + 1

                for skl in xr.iter("softkey_list"):
                    for sk in skl.findall("softkey"):
                        kc = sk.get("keycode") or ""
                        pd = sk.get("param_data") or ""
                        pi = sk.get("param_icon") or ""
                        if not pi:
                            continue
                        conc = resolve_drawable_ref(pi)
                        if not conc:
                            continue
                        if pd in ("go", "search", "send", "next", "previous", "done") and pd not in action_icons:
                            action_icons[pd] = conc
                        elif kc == "CLIPBOARD_ADD" and "add" not in ui_icons:
                            ui_icons["add"] = conc
                        elif kc == "CLIPBOARD_EDIT" and "edit" not in ui_icons:
                            ui_icons["edit"] = conc
                        elif kc == "CLIPBOARD_CLOSE_EDIT" and "close" not in ui_icons:
                            ui_icons["close"] = conc
                        elif kc == "CLIPBOARD_BATCH_DELETE" and "delete" not in ui_icons:
                            ui_icons["delete"] = conc
                        elif kc == "CLIPBOARD_BATCH_PIN" and "pin" not in ui_icons:
                            ui_icons["pin"] = conc
                        elif kc == "CLIPBOARD_BATCH_UNPIN" and "unpin" not in ui_icons:
                            ui_icons["unpin"] = conc

        if one_hand_counts:
            special_icons["ONE_HANDED"] = max(one_hand_counts.items(), key=lambda kv: kv[1])[0]

        for lp in layout_targets:
            if "SETTINGS" in special_icons and "UNDO" in special_icons and "REDO" in special_icons and "copy" in ui_icons and "more" in ui_icons:
                break
            raw = reader._read_zip_bytes(lp)
            if not (self._axml_raw_contains(raw, b"ImageView") or self._axml_raw_contains(raw, b"ImageButton")):
                continue
            lr = reader.parse_xml(lp)
            if lr is None:
                continue
            has_redo_text = any(
                (reader.resolve_string(n.get(f"{android_ns}text") or "") or "").strip() == "Redo"
                for n in lr.iter()
            )
            for node in lr.iter():
                src = node.get(f"{android_ns}src")
                if not src:
                    continue
                conc = resolve_drawable_ref(src)
                if not conc:
                    continue
                cd = (reader.resolve_string(node.get(f"{android_ns}contentDescription") or "") or "").strip()
                if cd == "Settings":
                    is_vec, tint, _p = vector_paths(conc)
                    if is_vec:
                        if "?0x7f04" in tint and not settings_vec_pref:
                            settings_vec_pref = conc
                        elif not settings_fallback:
                            settings_fallback = conc
                elif cd == "Copy" and "copy" not in ui_icons:
                    ui_icons["copy"] = conc
                elif cd == "More options" and "more" not in ui_icons:
                    ui_icons["more"] = conc
                elif has_redo_text and "REDO" not in special_icons:
                    special_icons["REDO"] = conc
            if lr.tag in ("FrameLayout", "LinearLayout") and (reader.resolve_string(lr.get(f"{android_ns}contentDescription") or "") or "").strip() == "Copy" and "copy" not in ui_icons:
                for img in lr.iter("ImageView"):
                    conc = resolve_drawable_ref(img.get(f"{android_ns}src"))
                    if conc:
                        ui_icons["copy"] = conc
                        break

        if settings_vec_pref or settings_fallback:
            special_icons["SETTINGS"] = settings_vec_pref or settings_fallback

        fl_rids = [r for r, s in reader.rid_to_string.items() if s in ("floating_keyboard", "Floating")]
        fl_needles = [struct.pack("<I", r) for r in fl_rids]
        if fl_needles:
            best_float: Optional[Tuple[int, str]] = None
            for zn in sorted(reader._zip_names):
                if not (zn.startswith("classes") and zn.endswith(".dex")):
                    continue
                db = reader._read_zip_bytes(zn)
                for ndl in fl_needles:
                    pos = db.find(ndl)
                    while pos != -1:
                        lo = max(0, pos - 256)
                        hi = min(len(db), pos + 320)
                        for o in range(lo, hi - 3, 2):
                            val = struct.unpack_from("<I", db, o)[0]
                            if (val >> 16) == 0x7F08:
                                ref_s = reader.rid_to_ref.get(val) or f"@drawable/APKTOOL_DUMMYVAL_0x{val:08x}"
                                is_vec, _t, paths = vector_paths(ref_s)
                                if not is_vec:
                                    continue
                                has_slash = "22.283L2.285" in paths or "L876,876" in paths
                                has_bar = "21H20.25" in paths or ("V15.3C" in paths and "V22.5H" in paths)
                                if not has_slash and has_bar:
                                    best_float = (0, ref_s)
                                    break
                                if not has_slash and "V18.8" in paths and best_float is None:
                                    best_float = (1, ref_s)
                        if best_float and best_float[0] == 0:
                            break
                        pos = db.find(ndl, pos + 4)
                    if best_float and best_float[0] == 0:
                        break
                if best_float and best_float[0] == 0:
                    break
            if best_float:
                special_icons["FLOAT_KEYBOARD"] = best_float[1]

        ui_pairs = [
            ("undo", "UNDO"), ("redo", "REDO"), ("settings", "SETTINGS"),
            ("emoji", "EMOJI"), ("voice", "VOICE"), ("clipboard", "CLIPBOARD"),
            ("one_handed", "ONE_HANDED"), ("float_keyboard", "FLOAT_KEYBOARD"),
            ("keyboard", "FLOAT_KEYBOARD"), ("tab", "TAB"),
            ("enter", "ENTER"), ("arrow_left", "ARROW_LEFT"),
            ("arrow_right", "ARROW_RIGHT"), ("arrow_up", "ARROW_UP"),
            ("arrow_down", "ARROW_DOWN"), ("hide_keyboard", "HIDE_KEYBOARD"),
            ("caps_lock", "CAPS_LOCK"),
        ]
        for ui_k, sp_k in ui_pairs:
            if ui_k not in ui_icons and sp_k in special_icons:
                c = resolve_drawable_ref(special_icons[sp_k])
                if c:
                    ui_icons[ui_k] = c
        if "search" in action_icons:
            ui_icons["search"] = action_icons["search"]
        if "done" in action_icons:
            ui_icons["check"] = action_icons["done"]

        extra_vec_need = {
            "auto_awesome": ("M19,9l1.25,-2.75", "19,9l1.25"),
            "drag": ("M348.5,668.5Q360,657", "11,18c0,1.1"),
            "list": ("M280,680V600H680", "M3,13h2v-2H3"),
            "info": ("M11,7h2v2", "M11,17h2v-6", "M11,18h2v-2"),
            "refresh": ("M17.65,6.35",),
            "share": ("M18,16.08",),
            "export": ("M40,761V561h80",),
            "swap": ("M5,6.42L8.09,9.5", "6.99,11L3,15"),
            "expand_more": ("M12,16.41l-6.71", "16.59,8.59L12,13.17"),
            "expand_less": ("M17.29,15.71L12,10.41",),
        }
        fp_to_drw_ref: Dict[str, str] = {}
        for rid_d, fps in drw_files.items():
            ref_s = reader.rid_to_ref.get(rid_d) or f"@drawable/APKTOOL_DUMMYVAL_0x{rid_d:08x}"
            for fp in fps:
                fp_to_drw_ref.setdefault(fp, ref_s)
        for rid_d, tgt_d in drw_aliases.items():
            ref_s = reader.rid_to_ref.get(rid_d) or f"@drawable/APKTOOL_DUMMYVAL_0x{rid_d:08x}"
            for fp in drw_files.get(tgt_d, []):
                fp_to_drw_ref.setdefault(fp, ref_s)

        for fp, ref_s in fp_to_drw_ref.items():
            if not (fp.endswith(".xml") and fp in reader._zip_names):
                continue
            raw_v = reader._read_zip_bytes(fp)
            if not self._axml_raw_contains(raw_v, b"vector"):
                continue
            el = reader.parse_xml(fp)
            if el is None or el.tag != "vector":
                continue
            pd = " ".join((p.get(f"{android_ns}pathData") or "") for p in el.iter("path"))
            if not pd:
                continue
            for uk, pats in extra_vec_need.items():
                if uk not in ui_icons and any(pt in pd for pt in pats):
                    ui_icons[uk] = ref_s

        tokens["special_icons"] = special_icons
        tokens["ui_icons"] = ui_icons
        tokens["action_icons"] = action_icons

        dn_rid = reader.name_to_rid.get(("style", "DayNightTheme.NoActionBar")) or reader.name_to_rid.get(("style", "DayNightTheme"))
        if dn_rid:
            tokens["daynight_theme_id"] = dn_rid
            tokens["daynight_theme"] = reader.rid_to_ref.get(dn_rid) or f"@0x{dn_rid:08x}"

        self._discover_native_ui_theme_fast(reader, tokens, dn_rid, drw_aliases, drw_files, layout_targets)

        try:
            _reg_f, dyn_reg = reader.get_dynamic_layout_registry()
            if isinstance(dyn_reg, dict) and dyn_reg:
                tokens["dynamic_layouts"] = sorted(dyn_reg.keys())
        except Exception:
            pass

    def _discover_native_ui_theme_fast(
        self,
        reader: ApkResourceReader,
        tokens: Dict[str, Any],
        dn_rid: Optional[int],
        drw_aliases: Dict[int, int],
        drw_files: Dict[int, List[str]],
        layout_targets: Sequence[str],
    ) -> None:
        """Discovers Material3 DayNight attrs, live keyboard theme attrs, and native Material widgets/drawables."""
        ui_attrs: Dict[str, int] = {}
        kb_attrs: Dict[str, int] = {}
        ui_layouts: Dict[str, str] = {}
        ui_drawables: Dict[str, str] = {}
        android_ns = f"{{{ANDROID_NS}}}"

        # 1. Material3 color attrs from DayNightTheme ancestor style bag
        col_dt_dd: Dict[int, Tuple[int, int]] = {}
        arsc: Optional[bytes] = None
        if reader.arsc_loaded:
            if reader._preloaded_arsc_bytes is not None:
                arsc = reader._preloaded_arsc_bytes
            elif "resources.arsc" in reader._zip_names:
                arsc = reader._read_zip_bytes("resources.arsc")
        if arsc and len(arsc) >= 12 and _UNPACK_H(arsc, 0)[0] == 0x0002:
            _, hdr_sz, total_sz, _ = struct.unpack_from("<HHII", arsc, 0)
            limit = min(total_sz, len(arsc))
            cur = hdr_sz
            while cur + 8 <= limit:
                ct, ch, csz = _UNPACK_HHI(arsc, cur)
                if csz < 8:
                    break
                if ct == 0x0200 and cur + 280 <= limit:
                    pkg_id = _UNPACK_I(arsc, cur + 8)[0]
                    tso = _UNPACK_I(arsc, cur + 268)[0]
                    ts = _decode_strpool_strings(arsc[cur + tso : cur + csz]) if tso else []
                    po = cur + ch
                    pl = cur + csz
                    while po + 8 <= pl:
                        pct, ph, pcsz = _UNPACK_HHI(arsc, po)
                        if pcsz < 8:
                            break
                        if pct == 0x0201 and po + 20 <= pl:
                            tid = arsc[po + 8]
                            tf = arsc[po + 9]
                            ecnt, estart = _UNPACK_II(arsc, po + 12)
                            tname = ts[tid - 1] if 0 < tid <= len(ts) else ""
                            cfg = arsc[po + 20 : po + ph]
                            ui_mode = cfg[29] if len(cfg) > 29 else 0
                            if tname == "color" and ui_mode == 0:
                                base_ep = po + estart
                                pos = po + ph
                                for i in range(ecnt):
                                    if tf & 1:
                                        idx, eo = struct.unpack_from("<HH", arsc, pos + i * 4)
                                        if eo == 0xFFFF:
                                            continue
                                        ep = base_ep + eo * 4
                                    else:
                                        idx = i
                                        eo = struct.unpack_from("<i", arsc, pos + i * 4)[0]
                                        if eo == -1:
                                            continue
                                        ep = base_ep + eo
                                    if ep + 8 > po + pcsz:
                                        continue
                                    sz, fl, _ = struct.unpack_from("<HHi", arsc, ep)
                                    if not (fl & 1) and ep + sz + 8 <= po + pcsz:
                                        _, _, dt, dd = _UNPACK_HBBI(arsc, ep + sz)
                                        rid = (pkg_id << 24) | (tid << 16) | idx
                                        if rid not in col_dt_dd or dt in (28, 29, 30, 31):
                                            col_dt_dd[rid] = (dt, dd)
                        po += pcsz
                cur += csz

        def resolve_hex(dt: int, dd: int, seen: Optional[Set[int]] = None) -> Optional[int]:
            if dt in (28, 29, 30, 31):
                return dd & 0xFFFFFFFF
            if dt == 1:
                if seen is None:
                    seen = set()
                if dd not in seen and dd in col_dt_dd:
                    seen.add(dd)
                    ndt, ndd = col_dt_dd[dd]
                    return resolve_hex(ndt, ndd, seen)
            return None

        bag_items: List[Tuple[int, int, int, str]] = []
        cur_s = dn_rid or 0
        seen_s: Set[int] = set()
        while cur_s and cur_s not in seen_s:
            seen_s.add(cur_s)
            ent = reader.rid_to_style.get(cur_s)
            if not ent:
                break
            prid, sitems = ent
            if len(sitems) >= 100 and any(a == 0x01010031 for a, _, _, _ in sitems):
                bag_items = sitems
                break
            cur_s = prid

        hex_to_m3 = {
            0xFFB3261E: "colorError",
            0xFFF9DEDC: "colorErrorContainer",
            0xFF601410: "colorOnErrorContainer",
            0xFF0B57D0: "colorPrimary",
            0xFFD3E3FD: "colorPrimaryContainer",
            0xFF041E49: "colorOnPrimaryContainer",
            0xFF00639B: "colorSecondary",
            0xFFC2E7FF: "colorSecondaryContainer",
            0xFF001D35: "colorOnSecondaryContainer",
            0xFF146C2E: "colorTertiary",
            0xFFC4EED0: "colorTertiaryContainer",
            0xFF072711: "colorOnTertiaryContainer",
            0xFFF0F4F9: "colorSurfaceContainer",
            0xFFE9EEF6: "colorSurfaceContainerHigh",
            0xFFDDE3EA: "colorSurfaceContainerHighest",
            0xFFF8FAFD: "colorSurfaceContainerLow",
            0xFFE1E3E1: "colorSurfaceVariant",
            0xFF444746: "colorOnSurfaceVariant",
            0xFF747775: "colorOutline",
            0xFFC4C7C5: "colorOutlineVariant",
        }
        for aid, dt, dd, _ in bag_items:
            if (aid >> 16) != 0x7F04:
                continue
            hx = resolve_hex(dt, dd)
            if hx in hex_to_m3 and hex_to_m3[hx] not in ui_attrs:
                ui_attrs[hex_to_m3[hx]] = aid
        if "colorSurfaceContainer" in ui_attrs:
            sc = ui_attrs["colorSurfaceContainer"]
            for aid, dt, dd, _ in bag_items:
                if sc - 6 <= aid < sc and resolve_hex(dt, dd) == 0xFFFFFFFF:
                    ui_attrs["colorSurface"] = aid
                    break
        if "colorOnPrimaryContainer" in ui_attrs:
            opc = ui_attrs["colorOnPrimaryContainer"]
            for aid, dt, dd, _ in bag_items:
                if opc - 2 <= aid < opc and resolve_hex(dt, dd) == 0xFFFFFFFF:
                    ui_attrs["colorOnPrimary"] = aid
                    break
        if "colorOnSurfaceVariant" in ui_attrs:
            osv = ui_attrs["colorOnSurfaceVariant"]
            osc = ui_attrs.get("colorOnSecondaryContainer", 0)
            for aid, dt, dd, _ in bag_items:
                if osc < aid < osv and resolve_hex(dt, dd) == 0xFF1F1F1F:
                    ui_attrs["colorOnSurface"] = aid
                    break

        # 2. Keyboard theme attr RIDs traced from discovered body/key styles
        def trace_style_attr(style_ref: Optional[str], attr_id: int) -> int:
            if not style_ref:
                return 0
            cur_st = reader._parse_res_id_token(style_ref if style_ref.startswith("@") else f"@style/{style_ref}")
            seen_st: Set[int] = set()
            while cur_st and cur_st not in seen_st:
                seen_st.add(cur_st)
                ent = reader.rid_to_style.get(cur_st)
                if not ent:
                    break
                prid, items = ent
                for a, dt, dd, _ in items:
                    if a == attr_id and dt == 2 and dd != 0:
                        return dd
                cur_st = prid
            return 0

        def trace_layout_style_attr(layout_ref: Optional[str], attr_id: int) -> int:
            if not layout_ref:
                return 0
            el = reader.parse_xml(layout_ref)
            if el is None:
                return 0
            for n in el.iter():
                st = n.get("style")
                if st:
                    found_a = trace_style_attr(st, attr_id)
                    if found_a:
                        return found_a
            return 0

        kb_style_map = [
            ("kb_bg", tokens.get("body_view_style"), 0x010100D4),
            ("kb_key_char", tokens.get("char_popup_style"), 0x010100D4),
            ("kb_key_fg", tokens.get("char_popup_style"), 0x01010109),
            ("kb_key_dark", tokens.get("dark_key_style"), 0x010100D4),
            ("kb_key_space", tokens.get("bottom_space_style"), 0x010100D4),
            ("kb_key_action", tokens.get("bottom_action_style"), 0x010100D4),
            ("kb_key_pill", tokens.get("bottom_dark_style"), 0x010100D4),
        ]
        for k_name, st_ref, a_id in kb_style_map:
            r_attr = trace_style_attr(st_ref, a_id)
            if r_attr:
                kb_attrs[k_name] = r_attr
        ch_tc = trace_layout_style_attr(tokens.get("qwerty_label_layout"), 0x01010098)
        fn_tc = trace_layout_style_attr(tokens.get("func_label_layout"), 0x01010098)
        if ch_tc:
            kb_attrs["kb_char_text"] = ch_tc
        if fn_tc:
            kb_attrs["kb_func_text"] = fn_tc

        # 3. Native UI widgets & drawables (MaterialButton, MaterialSwitch, menu card, expressive card ripple)
        for lp in layout_targets:
            raw_l = reader._read_zip_bytes(lp)
            has_mb = self._axml_raw_contains(raw_l, b"MaterialButton")
            has_ms = self._axml_raw_contains(raw_l, b"MaterialSwitch")
            if not (has_mb or has_ms):
                continue
            el = reader.parse_xml(lp)
            if el is None or len(list(el)) != 0:
                continue
            ref_l = reader.target_to_canonical_ref(lp)
            if el.tag == "com.google.android.material.materialswitch.MaterialSwitch":
                if "material_switch" not in ui_layouts or el.get(f"{android_ns}theme"):
                    ui_layouts["material_switch"] = ref_l
            elif el.tag == "com.google.android.material.button.MaterialButton":
                st = el.get("style") or ""
                if not st:
                    continue
                srid = reader._parse_res_id_token(st)
                ent = reader.rid_to_style.get(srid) if srid else None
                if ent and el.get(f"{android_ns}theme"):
                    min_h = 0
                    for a, dt, dd, _ in ent[1]:
                        if a == 0x01010140 and dt == 5:
                            min_h = dd
                    if "material_button_primary" not in ui_layouts and el.get(f"{android_ns}clipToPadding") == "false":
                        ui_layouts["material_button_primary"] = ref_l
                    elif "material_button_secondary" not in ui_layouts and el.get(f"{android_ns}clipToPadding") is None:
                        ui_layouts["material_button_secondary"] = ref_l
                    elif min_h and "material_button_primary" not in ui_layouts:
                        ui_layouts["material_button_primary"] = ref_l

        def parse_attr_or_ref_id(tok: str) -> int:
            t = (tok or "").strip()
            if not t:
                return 0
            if t.startswith("?"):
                t = "@attr/" + t[1:]
            return reader._parse_res_id_token(t) or 0

        sc_hi_attr = ui_attrs.get("colorSurfaceContainerHighest")
        for rid_d, fps in drw_files.items():
            if not (fps and fps[0].endswith(".xml") and fps[0] in reader._zip_names):
                continue
            fp = fps[0]
            raw_d = reader._read_zip_bytes(fp)
            if sc_hi_attr and "menu_card_bg" not in ui_drawables and self._axml_raw_contains(raw_d, b"shape"):
                el = reader.parse_xml(fp)
                if el is not None and el.tag == "shape" and len(list(el)) == 2:
                    sol = el.find("solid")
                    cor = el.find("corners")
                    if sol is not None and cor is not None and parse_attr_or_ref_id(sol.get(f"{android_ns}color") or "") == sc_hi_attr:
                        ui_drawables["menu_card_bg"] = reader.rid_to_ref.get(rid_d) or f"@drawable/APKTOOL_DUMMYVAL_0x{rid_d:08x}"
            if "card_expressive_bg" not in ui_drawables and self._axml_raw_contains(raw_d, b"ripple") and self._axml_raw_contains(raw_d, b"corners"):
                el = reader.parse_xml(fp)
                if el is not None and el.tag == "ripple":
                    item_el = el.find("item")
                    sh_el = item_el.find("shape") if item_el is not None else None
                    if sh_el is not None and sh_el.find("corners") is not None and sh_el.find("solid") is not None:
                        sol_ref = sh_el.find("solid").get(f"{android_ns}color") or ""
                        s_cid = parse_attr_or_ref_id(sol_ref)
                        if s_cid:
                            # Match expressive preference switch-bar / expressive row card ripple in ARSC
                            cor_el = sh_el.find("corners")
                            rad_id = parse_attr_or_ref_id(cor_el.get(f"{android_ns}radius") or "")
                            if rad_id and el.get(f"{android_ns}color"):
                                ui_drawables["card_expressive_bg"] = reader.rid_to_ref.get(rid_d) or f"@drawable/APKTOOL_DUMMYVAL_0x{rid_d:08x}"
            if "focus_ring_bg" not in ui_drawables and self._axml_raw_contains(raw_d, b"FocusRingDrawable"):
                el = reader.parse_xml(fp)
                if el is not None and "FocusRingDrawable" in el.tag and el.find("ripple") is not None:
                    ui_drawables["focus_ring_bg"] = reader.rid_to_ref.get(rid_d) or f"@drawable/APKTOOL_DUMMYVAL_0x{rid_d:08x}"

        tokens["ui_attrs"] = ui_attrs
        tokens["kb_attrs"] = kb_attrs
        tokens["ui_layouts"] = ui_layouts
        tokens["ui_drawables"] = ui_drawables

    @classmethod
    def _theme_keyboard_def_tree(cls, root: ET.Element, tokens: Dict[str, Any]) -> Dict[str, str]:
        """Applies native Gboard styles, icons, Shift states, and IME action mappings to a parsed KeyboardDef root."""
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
                enter_ico = (tokens.get("special_icons") or {}).get("ENTER")
                if icos and tokens.get("func_icon_layout") and tokens.get("func_icon_id"):
                    if sk.get("layout") == "@layout/gl_softkey_standard":
                        sk.set("layout", tokens["func_icon_layout"])
                    if tokens.get("icon_alpha_ref"):
                        sk.set("alpha", tokens["icon_alpha_ref"])
                    for ico in icos:
                        if ico.get("location") == "@id/gl_softkey_icon" or ico.get("value") in cls._GL_IC_TO_SPECIAL_KEY:
                            ico.set("location", tokens["func_icon_id"])
                            if enter_ico:
                                ico.set("value", enter_ico)
                elif lbls and tokens.get("func_label_layout") and tokens.get("func_label_id"):
                    if sk.get("layout") == "@layout/gl_softkey_standard":
                        sk.set("layout", tokens["func_label_layout"])
                    for lbl in lbls:
                        if lbl.get("location") == "@id/gl_softkey_label":
                            lbl.set("location", tokens["func_label_id"])
                sk_roles[sid] = "enter"
                enter_sk_ids.add(sid)
                invariant_sk_ids.add(sid)

            elif kc in ("TAB", "ESCAPE", "SWITCH_SUB_CATEGORY"):
                tab_ico = (tokens.get("special_icons") or {}).get("TAB") if kc == "TAB" else None
                if icos and tokens["func_icon_layout"] and tokens["func_icon_id"]:
                    sk.set("layout", tokens["func_icon_layout"])
                    if tokens["icon_alpha_ref"]:
                        sk.set("alpha", tokens["icon_alpha_ref"])
                    for ico in icos:
                        if ico.get("location") == "@id/gl_softkey_icon":
                            ico.set("location", tokens["func_icon_id"])
                        if tab_ico and ico.get("value") in cls._GL_IC_TO_SPECIAL_KEY:
                            ico.set("value", tab_ico)
                elif tokens["func_label_layout"] and lbls:
                    sk.set("layout", tokens["func_label_layout"])
                    for lbl in lbls:
                        if lbl.get("location") == "@id/gl_softkey_label" and tokens["func_label_id"]:
                            lbl.set("location", tokens["func_label_id"])
                if kc == "SWITCH_SUB_CATEGORY":
                    sk.set("disable_lift_to_tap", "true")
                sk_roles[sid] = "dark"

            elif not acts and not lbls and not icos:
                if sk.get("layout") == "@layout/gl_softkey_standard" and tokens.get("qwerty_label_layout"):
                    sk.set("layout", tokens["qwerty_label_layout"])
                sk_roles[sid] = "char"

            elif kc in ("LAUNCH_VOICE_IME", "LAUNCH_PREFERENCE_ACTIVITY", "SWITCH_TO_ONE_HANDED_MODE", "UNDO", "REDO", "DPAD_LEFT", "DPAD_RIGHT", "DPAD_UP", "DPAD_DOWN", "HIDE_KEYBOARD", "CAPS_LOCK") or (
                kc == "SWITCH_KEYBOARD" and data_val in ("smiley", "clipboard", "floating_keyboard")
            ):
                sp_map = tokens.get("special_icons") or {}
                sp_key = {
                    "LAUNCH_VOICE_IME": "VOICE",
                    "LAUNCH_PREFERENCE_ACTIVITY": "SETTINGS",
                    "SWITCH_TO_ONE_HANDED_MODE": "ONE_HANDED",
                    "UNDO": "UNDO",
                    "REDO": "REDO",
                    "DPAD_LEFT": "ARROW_LEFT",
                    "DPAD_RIGHT": "ARROW_RIGHT",
                    "DPAD_UP": "ARROW_UP",
                    "DPAD_DOWN": "ARROW_DOWN",
                    "HIDE_KEYBOARD": "HIDE_KEYBOARD",
                    "CAPS_LOCK": "CAPS_LOCK",
                }.get(kc) or {
                    "smiley": "EMOJI",
                    "clipboard": "CLIPBOARD",
                    "floating_keyboard": "FLOAT_KEYBOARD",
                }.get(data_val, "")
                native_ico = sp_map.get(sp_key) if sp_key else None
                if icos and tokens["func_icon_layout"] and tokens["func_icon_id"]:
                    sk.set("layout", tokens["func_icon_layout"])
                    if tokens["icon_alpha_ref"]:
                        sk.set("alpha", tokens["icon_alpha_ref"])
                    for ico in icos:
                        if ico.get("location") == "@id/gl_softkey_icon":
                            ico.set("location", tokens["func_icon_id"])
                        if native_ico and (ico.get("value") in cls._GL_IC_TO_SPECIAL_KEY or not ico.get("value")):
                            ico.set("value", native_ico)
                elif lbls and tokens["func_label_layout"] and tokens["func_label_id"]:
                    sk.set("layout", tokens["func_label_layout"])
                    for lbl in lbls:
                        if lbl.get("location") == "@id/gl_softkey_label":
                            lbl.set("location", tokens["func_label_id"])
                sk_roles[sid] = "bottom_dark"

            else:
                is_dyn_sk = sid.startswith("@id/gl_sk_dyn_") and tokens.get("dynamic_label_layout") and tokens.get("dynamic_label_id")
                tgt_lay = tokens["dynamic_label_layout"] if is_dyn_sk else tokens["qwerty_label_layout"]
                tgt_lbl_id = tokens["dynamic_label_id"] if is_dyn_sk else tokens["qwerty_label_id"]
                sp_map = tokens.get("special_icons") or {}
                if icos and tokens["func_icon_layout"] and tokens["func_icon_id"]:
                    if sk.get("layout") == "@layout/gl_softkey_standard":
                        sk.set("layout", tokens["func_icon_layout"])
                    for ico in icos:
                        if ico.get("location") == "@id/gl_softkey_icon":
                            ico.set("location", tokens["func_icon_id"])
                        iv = ico.get("value") or ""
                        if iv in cls._GL_IC_TO_SPECIAL_KEY and sp_map.get(cls._GL_IC_TO_SPECIAL_KEY[iv]):
                            ico.set("value", sp_map[cls._GL_IC_TO_SPECIAL_KEY[iv]])
                elif lbls and tgt_lay and tgt_lbl_id:
                    if sk.get("layout") == "@layout/gl_softkey_standard":
                        sk.set("layout", tgt_lay)
                    for lbl in lbls:
                        if lbl.get("location") == "@id/gl_softkey_label":
                            lbl.set("location", tgt_lbl_id)
                has_long_press = any(a.get("type") == "LONG_PRESS" for a in acts)
                if has_long_press:
                    sk.set("popup_timing", "ON_TOUCH")
                sk_roles[sid] = "char"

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

        use_native_action = bool(tokens["action_softkeys_xml"] and tokens["enter_default_key_id"] and enter_sk_ids)
        if use_native_action:
            href_val = f'@xml/{tokens["action_softkeys_xml"]}'
            if not any(el.get("href") == href_val for el in body_view.findall("softkeys")):
                sk_ref = ET.Element("softkeys", {"href": href_val})
                km_idx = next((i for i, ch in enumerate(list(body_view)) if ch.tag == "key_mapping"), len(list(body_view)))
                body_view.insert(km_idx, sk_ref)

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

        return view_roles

    def _theme_keyboard_def_xml(self, kb_xml_path: Path, tokens: Dict[str, Any]) -> Dict[str, str]:
        """
        Upgrades compiled keyboard_<variant>.xml to use Gboard native softkey layouts,
        native theme icons/labels, responsive touch flags (?123 / Globe), IME action pills,
        multi-state Shift highlighting, and preserves motion_event_handler inheritance for LatinPrimeKeyboard.
        Returns a mapping {view_id: role} used to style gl_keyboard_body_<variant>.xml.
        """
        tree = ET.parse(kb_xml_path)
        view_roles = self._theme_keyboard_def_tree(tree.getroot(), tokens)
        if not view_roles:
            return {}
        if hasattr(ET, "indent"):
            ET.indent(tree, space="  ")
        self._backup_before_modify(kb_xml_path)
        tree.write(kb_xml_path, encoding="utf-8", xml_declaration=True)
        return view_roles

    @classmethod
    def _theme_body_layout_tree(cls, root: ET.Element, view_roles: Dict[str, str], tokens: Dict[str, Any]) -> bool:
        """Transforms a parsed SoftKeyboardView body layout tree into Gboard's native themed view hierarchy."""
        android_ns = "http://schemas.android.com/apk/res/android"
        required = (
            "body_view_style", "rows_outer_style", "input_area_style",
            "upper_row_style", "bottom_row_style", "char_popup_style",
            "dark_key_style", "bottom_pill_style", "bottom_key_style",
            "bottom_popup_style", "bottom_space_style", "bottom_action_style",
        )
        if any(not tokens.get(k) for k in required):
            return False
        if "SoftKeyboardView" not in root.tag:
            return False

        input_area = None
        for ch in list(root):
            if ch.tag == "LinearLayout":
                input_area = ch
                break
        if input_area is None:
            return False

        row_elems = [ch for ch in list(input_area) if ch.tag == "LinearLayout"]
        if len(row_elems) >= 1 and row_elems[0].findall("LinearLayout"):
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
                if skv.tag == "Space" or skv.tag.endswith(".Space"):
                    ET.SubElement(new_row, skv.tag, dict(skv.attrib))
                    continue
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
                if skv.tag == "Space" or skv.tag.endswith(".Space"):
                    ET.SubElement(new_bottom, skv.tag, dict(skv.attrib))
                    continue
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
                    st = tokens.get("bottom_dark_style") or tokens["dark_key_style"]
                else:
                    st = tokens["bottom_popup_style"]
                copy_softkey_view(new_bottom, skv, st)

        for ch in list(root):
            root.remove(ch)
        root.append(outer_ll)
        if tokens.get("body_overlay_include"):
            ET.SubElement(root, "include", {"layout": f'@layout/{tokens["body_overlay_include"]}'})
        return True

    def _theme_body_layout_xml(self, body_xml_path: Path, view_roles: Dict[str, str], tokens: Dict[str, Any]) -> bool:
        """
        Transforms gl_keyboard_body_<variant>.xml from static 240dp/gray-box widgets into
        Gboard's native themed SoftKeyboardView hierarchy using discovered theme styles.
        """
        android_ns = "http://schemas.android.com/apk/res/android"
        app_ns = "http://schemas.android.com/apk/res-auto"
        ET.register_namespace("android", android_ns)
        ET.register_namespace("app", app_ns)

        tree = ET.parse(body_xml_path)
        if not self._theme_body_layout_tree(tree.getroot(), view_roles, tokens):
            return False

        if hasattr(ET, "indent"):
            ET.indent(tree, space="  ")
        self._backup_before_modify(body_xml_path)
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

        # 1. Apktool build (use native system aapt2 + multi-thread jobs)
        apktool_cmd = [shutil.which("apktool") or "apktool", "b", "-j", str(self._workers)]
        aapt2_path = shutil.which("aapt2")
        if aapt2_path:
            apktool_cmd.extend(["-a", aapt2_path])
        apktool_cmd.extend([str(self.decompiled_dir), "-o", str(unsigned_apk)])

        self._run_cmd(apktool_cmd, "Rebuilding APK with Apktool")
        self._align_sign_and_verify(unsigned_apk)

    def _align_sign_and_verify(self, unsigned_apk: Path) -> None:
        """Runs zipalign -p 4, creates keystore if needed, and signs/verifies with apksigner."""
        aligned_apk = self.work_dir / "aligned.apk"
        zipalign_bin = shutil.which("zipalign") or "zipalign"
        apksigner_bin = shutil.which("apksigner") or "apksigner"
        keytool_bin = shutil.which("keytool") or "keytool"

        # Zipalign (-p 4 page-aligns uncompressed native .so libs required by extractNativeLibs=false)
        if aligned_apk.exists():
            aligned_apk.unlink()
        self._run_cmd(
            [zipalign_bin, "-v", "-p", "4", str(unsigned_apk), str(aligned_apk)],
            "Aligning APK with zipalign"
        )
        self._run_cmd(
            [zipalign_bin, "-c", "-p", "4", str(aligned_apk)],
            "Verifying page alignment with zipalign"
        )

        ks_pass = os.environ.get("GL_KS_PASS", "android")
        sign_env = {**os.environ, "GL_KS_PASS": ks_pass}

        # Keystore generation (if not present)
        if not self.keystore_path.exists():
            print("[*] Generating local signing keystore...")
            subprocess.run([
                keytool_bin, "-genkey", "-v",
                "-keystore", str(self.keystore_path),
                "-alias", "gboard_patch_key",
                "-keyalg", "RSA",
                "-keysize", "2048",
                "-validity", "10000",
                "-storepass:env", "GL_KS_PASS",
                "-keypass:env", "GL_KS_PASS",
                "-dname", "CN=GboardPatcher, OU=Mod, O=Custom, L=City, S=State, C=US"
            ], env=sign_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

        self.output_apk.parent.mkdir(parents=True, exist_ok=True)
        tmp_fd, tmp_name = tempfile.mkstemp(
            prefix=f".{self.output_apk.stem}_",
            suffix=".apk.tmp",
            dir=str(self.output_apk.parent),
        )
        os.close(tmp_fd)
        tmp_signed = Path(tmp_name)
        try:
            self._run_cmd(
                [
                    apksigner_bin, "sign",
                    "--ks", str(self.keystore_path),
                    "--ks-pass", "env:GL_KS_PASS",
                    "--key-pass", "env:GL_KS_PASS",
                    "--out", str(tmp_signed),
                    str(aligned_apk)
                ],
                "Signing APK with apksigner",
                env=sign_env,
            )

            self._run_cmd(
                [apksigner_bin, "verify", "--verbose", str(tmp_signed)],
                "Verifying APK signature"
            )
            os.replace(tmp_signed, self.output_apk)
        except BaseException:
            if tmp_signed.exists():
                tmp_signed.unlink()
            raise
        print("  ✓ Signature verified successfully.")
        print(f"\n✨ SUCCESS! Patched and signed Gboard APK is ready at:\n👉 {self.output_apk}")

    def _styles_data_from_reader(
        self,
        reader: ApkResourceReader,
        fw_info: Dict[str, Any],
    ) -> Tuple[Dict[str, Dict[str, Any]], Dict[str, List[str]], Dict[int, str]]:
        """Builds native style dicts directly from ApkResourceReader's decoded resources.arsc in RAM."""
        styles: Dict[str, Dict[str, Any]] = {}
        tag_to_styles: Dict[str, List[str]] = {}
        layout_rid_to_attr: Dict[int, str] = {}
        fw_id_to_name = fw_info["attr_id_to_name"]

        for srid, (prid, items) in reader.rid_to_style.items():
            sref = reader.rid_to_ref.get(srid)
            sname = sref[7:] if (sref and sref.startswith("@style/")) else f"APKTOOL_DUMMYVAL_0x{srid:08x}"
            pref = reader.rid_to_ref.get(prid) if prid else None
            parent = pref[7:] if (pref and pref.startswith("@style/")) else ""
            item_map: Dict[str, str] = {}
            for iname_rid, idt, idata, istr in items:
                if (iname_rid >> 24) == 0x01:
                    iname = "android:" + fw_id_to_name.get(iname_rid, f"0x{iname_rid:08x}")
                else:
                    iname = reader.rid_to_key.get(iname_rid) or f"0x{iname_rid:08x}"
                val_s = reader._format_typed_value(idt, idata, istr, iname_rid)
                item_map[iname] = val_s
                if idt == 0x01 and reader.rid_to_type.get(idata) == "layout":
                    aref = reader.rid_to_ref.get(iname_rid) or f"@attr/0x{iname_rid:08x}"
                    if idata not in layout_rid_to_attr:
                        layout_rid_to_attr[idata] = aref
            styles[sname] = {"parent": parent, "items": item_map}
            tag = item_map.get("android:tag")
            if tag:
                tag_to_styles.setdefault(tag, []).append(sname)

        return styles, tag_to_styles, layout_rid_to_attr

    @staticmethod
    def _axml_raw_contains(raw: bytes, token: bytes) -> bool:
        if token in raw:
            return True
        if b"\x00" not in token:
            try:
                if token.decode("ascii").encode("utf-16-le") in raw:
                    return True
            except Exception:
                pass
        return False

    @classmethod
    def _axml_raw_rid(cls, rid: Optional[int]) -> Optional[bytes]:
        return struct.pack("<I", rid) if rid else None

    def _discover_gboard_slots_fast(
        self,
        reader: ApkResourceReader,
        layout_rid_to_attr: Dict[int, str],
    ) -> Dict[str, Any]:
        """Fast RAM equivalent of _discover_gboard_slots using binary string-pool prefilters."""
        ime_cands = list(reader.get_ime_xml_candidates())
        xml_targets = [p for rid, p in reader.rid_to_zip_path.items() if reader.rid_to_type.get(rid) == "xml" and p.endswith(".xml")]
        layout_targets = [p for rid, p in reader.rid_to_zip_path.items() if reader.rid_to_type.get(rid) == "layout" and p.endswith(".xml")]

        base_prime_ref: Optional[str] = None
        en_ime_entries: List[Tuple[str, ET.Element]] = []
        ime_cache: Dict[str, ET.Element] = {}

        for p in xml_targets:
            raw = reader._read_zip_bytes(p)
            if base_prime_ref is None and self._axml_raw_contains(raw, b"LatinPrimeKeyboard") and self._axml_raw_contains(raw, b"LatinMotionEventHandler"):
                el = reader.parse_xml(p)
                if el is not None and any(v.get("type") == "body" for v in el.findall(".//view")) and any(v.get("type") == "header" for v in el.findall(".//view")):
                    base_prime_ref = reader.target_to_canonical_ref(p)
                    break

        for p in ime_cands:
            raw = reader._read_zip_bytes(p)
            if self._axml_raw_contains(raw, b"ime_english_") and not self._axml_raw_contains(raw, b"morse"):
                el = reader.parse_xml(p)
                if el is None:
                    continue
                ime_el = el if el.tag == "ime" else el.find("ime")
                if ime_el is None:
                    continue
                sid = ime_el.get("string_id", "")
                if "ime_english_" in sid and "morse" not in sid:
                    ime_cache[p] = el
                    if sid == "ime_english_united_states":
                        en_ime_entries.insert(0, (p, el))
                    else:
                        en_ime_entries.append((p, el))

        qwerty_group_ref: Optional[str] = None
        qwerty_group_el: Optional[ET.Element] = None
        for p, ime_root in en_ime_entries:
            for inc in ime_root.iter("include"):
                href = inc.get("href")
                if not href:
                    continue
                c_el = reader.parse_xml(href)
                if c_el is not None:
                    kbg = c_el if c_el.tag == "keyboard_group" else c_el.find("keyboard_group")
                    if kbg is not None and kbg.get("variant") == "qwerty" and kbg.find(".//merge") is not None:
                        qwerty_group_ref = reader.normalize_id(href)
                        qwerty_group_el = c_el
                        break
            if qwerty_group_ref:
                break

        if not qwerty_group_ref:
            for p in xml_targets:
                raw = reader._read_zip_bytes(p)
                if self._axml_raw_contains(raw, b"keyboard_group") and self._axml_raw_contains(raw, b"{lang_def}") and self._axml_raw_contains(raw, b"qwerty"):
                    c_el = reader.parse_xml(p)
                    if c_el is not None:
                        kbg = c_el if c_el.tag == "keyboard_group" else c_el.find("keyboard_group")
                        if kbg is not None and kbg.get("variant") == "qwerty" and kbg.find(".//merge") is not None:
                            qwerty_group_ref = reader.target_to_canonical_ref(p)
                            qwerty_group_el = c_el
                            break

        a11y_ref: Optional[str] = None
        non_prime_ref: Optional[str] = None
        if qwerty_group_el is not None:
            for inc in qwerty_group_el.iter("include"):
                href = inc.get("href")
                if not href:
                    continue
                if inc.get("support_a11y_keyboard") == "true" and not a11y_ref:
                    a11y_ref = reader.normalize_id(href)
            for inc in reversed(list(qwerty_group_el.iter("include"))):
                if inc.get("support_a11y_keyboard") == "true":
                    continue
                href = inc.get("href")
                if not href:
                    continue
                c_el = reader.parse_xml(href)
                if c_el is not None and any(k.get("type") in ("symbol", "digit") for k in c_el.iter("keyboard")):
                    non_prime_ref = reader.normalize_id(href)
                    break

        rect_popup_ref: Optional[str] = None
        rect_cands: List[Tuple[int, str, int]] = []
        for lp in layout_targets:
            raw = reader._read_zip_bytes(lp)
            if self._axml_raw_contains(raw, b"MaterialRectangularPopupView"):
                el = reader.parse_xml(lp)
                if el is None:
                    continue
                bp = el.get("balanced_placement")
                mipr = el.get("max_item_per_row")
                if not bp or not mipr:
                    for sub in el.iter():
                        if "MaterialRectangularPopupView" in sub.tag:
                            bp = sub.get("balanced_placement", bp)
                            mipr = sub.get("max_item_per_row", mipr)
                prio = 0 if (bp == "true" and mipr == "5") else (1 if bp == "true" else 2)
                lrid = reader.zip_path_to_rid.get(lp, 0)
                rect_cands.append((prio, lp, lrid))
        popup_rect_attr_id = 0
        popup_bubble_attr_id = 0
        if rect_cands:
            rect_cands.sort()
            for pr, lp, lrid in rect_cands:
                if lrid and lrid in layout_rid_to_attr:
                    aref = layout_rid_to_attr[lrid]
                    arid = reader._parse_res_id_token(aref) or 0
                    if not rect_popup_ref:
                        rect_popup_ref = aref
                    if arid > 0:
                        if pr == 2 and not popup_rect_attr_id:
                            popup_rect_attr_id = arid
                        elif pr in (0, 1) and not popup_bubble_attr_id:
                            popup_bubble_attr_id = arid
            if not popup_rect_attr_id and rect_popup_ref:
                popup_rect_attr_id = reader._parse_res_id_token(rect_popup_ref) or 0
            if not rect_popup_ref:
                rect_popup_ref = reader.target_to_canonical_ref(rect_cands[0][1])

        return {
            "base_prime_ref": base_prime_ref,
            "qwerty_group_ref": qwerty_group_ref,
            "non_prime_ref": non_prime_ref,
            "a11y_ref": a11y_ref,
            "en_ime_paths": [p for p, _ in en_ime_entries],
            "rect_popup_ref": rect_popup_ref,
            "popup_rect_attr_id": popup_rect_attr_id,
            "popup_bubble_attr_id": popup_bubble_attr_id,
        }

    def _discover_native_theme_tokens_fast(
        self,
        reader: ApkResourceReader,
        styles: Dict[str, Dict[str, Any]],
        tag_to_styles: Dict[str, List[str]],
    ) -> Dict[str, Any]:
        """Fast RAM equivalent of _discover_native_theme_tokens using ARSC RIDs & AXML string pools."""
        android_ns = f"{{{ANDROID_NS}}}"
        tokens: Dict[str, Any] = {
            "body_view_style": None, "rows_outer_style": None, "input_area_style": None,
            "upper_row_style": None, "bottom_row_style": None, "body_overlay_include": None,
            "char_popup_style": None, "dark_key_style": None, "bottom_key_style": None,
            "bottom_dark_style": None, "bottom_dark_popup_style": None, "bottom_pill_style": None,
            "bottom_popup_style": None, "bottom_space_style": None, "bottom_action_style": None,
            "qwerty_label_layout": None, "qwerty_label_id": None, "dynamic_label_layout": None,
            "dynamic_label_id": None, "func_label_layout": None, "func_label_id": None,
            "func_icon_layout": None, "func_icon_id": None, "icon_alpha_ref": None,
            "globe_icon_ref": None, "del_icon_ref": None, "space_layout": None,
            "space_label_id": None, "space_ext_include": None, "shift_off": None,
            "shift_on": None, "shift_caps": None, "action_softkeys_xml": None,
            "enter_default_key_id": None, "action_state_mappings": [],
            "special_icons": {}, "ui_icons": {}, "action_icons": {},
            "icon_alpha_value": 179, "daynight_theme": None,
            "daynight_theme_id": 0, "dynamic_layouts": [],
            "flick_popup_cross_layout": None,
            "flick_popup_label_layout": None,
            "flick_popup_slideup_layout": None,
            "ja_base": {},
        }

        def first_tag_style(tag: str, parent_req: Optional[str] = None, default: Optional[str] = None) -> Optional[str]:
            cands = tag_to_styles.get(tag, [])
            if parent_req:
                for c in cands:
                    if styles.get(c, {}).get("parent") == parent_req:
                        return c
            return cands[0] if cands else default

        for sname in tag_to_styles.get(".keyboard-body-area", []):
            h = styles.get(sname, {}).get("items", {}).get("android:layout_height", "")
            if h.startswith("?"):
                tokens["body_view_style"] = sname
                break
        if not tokens["body_view_style"] and tag_to_styles.get(".keyboard-body-area"):
            tokens["body_view_style"] = tag_to_styles[".keyboard-body-area"][0]

        layout_targets = [p for rid, p in reader.rid_to_zip_path.items() if reader.rid_to_type.get(rid) == "layout" and p.endswith(".xml")]
        xml_targets = [p for rid, p in reader.rid_to_zip_path.items() if reader.rid_to_type.get(rid) == "xml" and p.endswith(".xml")]

        def _collect_all_ids(el: ET.Element) -> Set[str]:
            out: Set[str] = set()
            for node in el.iter():
                v = node.get(f"{android_ns}id")
                if v:
                    out.add(v)
            return out

        def _has_tag_substr(el: ET.Element, sub: str) -> bool:
            return any(sub in n.tag for n in el.iter())

        # 2. Paired SoftKeyboardView outer/upper/bottom discovery
        if tokens["body_view_style"]:
            bvs_ref = f'@style/{tokens["body_view_style"]}'
            bvs_rid = reader._parse_res_id_token(bvs_ref)
            bvs_le = struct.pack("<I", bvs_rid) if bvs_rid else b""
            for lp in layout_targets:
                raw = reader._read_zip_bytes(lp)
                if not (self._axml_raw_contains(raw, b"SoftKeyboardView") and (not bvs_le or bvs_le in raw)):
                    continue
                lroot = reader.parse_xml(lp)
                if lroot is None or "SoftKeyboardView" not in lroot.tag or lroot.get("style") != bvs_ref:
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
                upper_ref = includes[0].get("layout") or ""
                bottom_ref = includes[1].get("layout") or ""
                u_root = reader.parse_xml(upper_ref) if upper_ref else None
                b_root = reader.parse_xml(bottom_ref) if bottom_ref else None
                if u_root is None or b_root is None:
                    continue
                b_ids = _collect_all_ids(b_root)
                u_ids = _collect_all_ids(u_root)
                if (
                    "@id/key_pos_switch_to_symbol" in b_ids
                    and "@id/key_pos_space" in b_ids
                    and "@id/key_pos_ime_action" in b_ids
                    and not _has_tag_substr(b_root, "SplittableSoftKeyView")
                    and "@id/E01" in u_ids
                    and "@id/key_pos_shift" in u_ids
                    and "@id/key_pos_del" in u_ids
                    and "@id/F" not in u_ids
                    and "@id/E11" not in u_ids
                    and not _has_tag_substr(u_root, "SplittableView")
                ):
                    u_in_st = (u_root.get("style") or "").replace("@style/", "")
                    if "android:paddingLeft" in styles.get(u_in_st, {}).get("items", {}):
                        continue
                    tokens["rows_outer_style"] = outer_st
                    sib_inc = lroot.find("include")
                    if sib_inc is not None and sib_inc.get("layout"):
                        inc_ref = reader.normalize_id(sib_inc.get("layout"))
                        tokens["body_overlay_include"] = inc_ref[8:] if inc_ref.startswith("@layout/") else inc_ref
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
                    break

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
                if its.get("android:weightSum") in ("0", "0.0") and its.get("android:layout_weight", "").startswith("?"):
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

        # 3. Softkeys, templates & key_mappings filtered via raw bytes before XML tree decoding
        qwerty_lbl_refs = {f"@style/{s}" for s in tag_to_styles.get(".label.text-size-qwerty", [])}
        dyn_lbl_refs = {f"@style/{s}" for s in tag_to_styles.get(".label.dynamic.text-size-qwerty", [])}
        qwerty_lbl_rids = [reader._parse_res_id_token(s) for s in qwerty_lbl_refs]
        dyn_lbl_rids = [reader._parse_res_id_token(s) for s in dyn_lbl_refs]
        qwerty_lbl_les = [struct.pack("<I", r) for r in qwerty_lbl_rids if r]
        dyn_lbl_les = [struct.pack("<I", r) for r in dyn_lbl_rids if r]

        # Pre-index layout paths holding qwerty or dynamic label styles
        qwerty_layout_refs: Set[str] = set()
        dyn_layout_refs: Set[str] = set()
        for lp in layout_targets:
            lraw = reader._read_zip_bytes(lp)
            m_q = any(b in lraw for b in qwerty_lbl_les)
            m_d = any(b in lraw for b in dyn_lbl_les)
            if not (m_q or m_d):
                continue
            lel = reader.parse_xml(lp)
            if lel is None:
                continue
            ref_s = reader.target_to_canonical_ref(lp)
            for node in lel.iter():
                st_v = node.get("style") or ""
                if m_q and st_v in qwerty_lbl_refs:
                    qwerty_layout_refs.add(ref_s)
                if m_d and st_v in dyn_lbl_refs:
                    dyn_layout_refs.add(ref_s)

        shift_id_le = self._axml_raw_rid(reader.name_to_rid.get(("id", "key_pos_shift"))) or b""
        ime_act_le = self._axml_raw_rid(reader.name_to_rid.get(("id", "key_pos_ime_action"))) or b""
        move_cur_le = self._axml_raw_rid(reader.name_to_rid.get(("id", "key_pos_move_cursor"))) or b""

        softkeys_by_id: Dict[str, Any] = {}
        action_mapping_cands: List[Tuple[str, ET.Element]] = []
        shift_mapping_cands: List[Tuple[str, ET.Element]] = []

        for xp in xml_targets:
            raw = reader._read_zip_bytes(xp)
            has_sk = self._axml_raw_contains(raw, b"softkey")
            need_act = self._axml_raw_contains(raw, b"IME_ACTION_SEARCH") and (not ime_act_le or ime_act_le in raw)
            need_sh_km = (
                self._axml_raw_contains(raw, b"SHIFT_LOCK,CAPS_LOCK")
                and self._axml_raw_contains(raw, b"SHIFT,CAPS")
                and (not shift_id_le or shift_id_le in raw)
                and (not move_cur_le or move_cur_le not in raw)
            )
            if not (has_sk or need_act or need_sh_km):
                continue
            xroot = reader.parse_xml(xp)
            if xroot is None:
                continue

            if has_sk:
                has_globe = self._axml_raw_contains(raw, b"SWITCH_TO_NEXT_LANGUAGE") and self._axml_raw_contains(raw, b"globe")
                has_del = self._axml_raw_contains(raw, b"DEL")
                has_sp = self._axml_raw_contains(raw, b"SPACE")
                has_sh = self._axml_raw_contains(raw, b"SHIFT_LEFT")
                has_tpl = self._axml_raw_contains(raw, b"softkey_template")

                if need_sh_km or has_globe or has_del or has_sp or has_sh:
                    for sk in xroot.iter("softkey"):
                        sid = sk.get("id")
                        if sid:
                            softkeys_by_id[sid] = sk
                        if has_globe and not tokens["globe_icon_ref"]:
                            acts = [a for a in sk.findall("action") if a.get("keycode") == "SWITCH_TO_NEXT_LANGUAGE" and a.get("data") == "globe"]
                            ico = sk.find("icon")
                            if acts and ico is not None and (ico.get("value") or "").startswith("@attr/"):
                                tokens["func_icon_layout"] = tokens["func_icon_layout"] or sk.get("layout")
                                tokens["func_icon_id"] = tokens["func_icon_id"] or ico.get("location")
                                tokens["globe_icon_ref"] = ico.get("value")
                                tokens["icon_alpha_ref"] = tokens["icon_alpha_ref"] or sk.get("alpha")
                        if has_del and not tokens["del_icon_ref"]:
                            acts = [a for a in sk.findall("action") if a.get("keycode") == "DEL" and a.get("repeatable") == "true"]
                            ico = sk.find("icon")
                            if acts and ico is not None and (ico.get("value") or "").startswith("@drawable/"):
                                if not tokens["func_icon_layout"] or sk.get("layout") == tokens["func_icon_layout"]:
                                    tokens["del_icon_ref"] = ico.get("value")
                        if has_sp and not tokens["space_layout"]:
                            acts = [a for a in sk.findall("action") if a.get("keycode") == "SPACE" and a.get("data") == " "]
                            lbl = sk.find("label")
                            inc = sk.find("include")
                            if acts and lbl is not None and lbl.get("value") == " " and inc is not None:
                                tokens["space_layout"] = sk.get("layout")
                                tokens["space_label_id"] = lbl.get("location")
                                tokens["space_ext_include"] = inc.get("href")
                        if has_sh and not tokens["shift_off"]:
                            acts = sk.findall("action")
                            has_pd = any(a.get("type") == "PRESS" and a.get("keycode") == "SHIFT_LEFT" and a.get("action_on_down") == "true" for a in acts)
                            has_dt = any(a.get("type") == "DOUBLE_TAP" and a.get("keycode") == "CAPS_LOCK" for a in acts)
                            ico = sk.find("icon")
                            if has_pd and has_dt and ico is not None and (ico.get("value") or "").startswith("@attr/"):
                                tokens["shift_off"] = {"layout": sk.get("layout"), "icon": ico.get("value"), "alpha": sk.get("alpha")}

                if has_tpl and (not tokens["qwerty_label_layout"] or not tokens["dynamic_label_layout"] or not tokens["func_label_layout"]):
                    for skt in xroot.iter("softkey_template"):
                        acts = skt.findall("action")
                        lbls = skt.findall("label")
                        if len(lbls) == 1 and any(a.get("keycode") == "ALPHABET" and "DECODE" in (a.get("intention") or "") for a in acts):
                            lay = reader.normalize_id(skt.get("layout") or "")
                            if not tokens["qwerty_label_layout"] and lay in qwerty_layout_refs:
                                tokens["qwerty_label_layout"] = lay
                                tokens["qwerty_label_id"] = lbls[0].get("location")
                            if not tokens["dynamic_label_layout"] and lay in dyn_layout_refs:
                                tokens["dynamic_label_layout"] = lay
                                tokens["dynamic_label_id"] = lbls[0].get("location")
                        if not tokens["func_label_layout"] and len(lbls) == 1 and any(a.get("keycode") == "SWITCH_TO_NON_PRIME_KEYBOARD" and a.get("data") == "symbol" for a in acts):
                            tokens["func_label_layout"] = skt.get("layout")
                            tokens["func_label_id"] = lbls[0].get("location")

            if need_act:
                action_mapping_cands.append((xp, xroot))
            if need_sh_km:
                shift_mapping_cands.append((xp, xroot))

        # Index softkey definitions even if declared in other XML files referenced by shift mappings
        for _xp, xroot in action_mapping_cands:
            if tokens["action_state_mappings"]:
                break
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

        for _xp, xroot in shift_mapping_cands:
            if tokens["shift_on"] and tokens["shift_caps"]:
                break
            for km in xroot.findall("key_mapping"):
                st = km.get("state") or ""
                if st not in ("SHIFT,CAPS", "SHIFT_LOCK,CAPS_LOCK"):
                    continue
                for m in km.findall("mapping"):
                    if m.get("view_id") != "@id/key_pos_shift":
                        continue
                    kid = m.get("key_id")
                    if not kid:
                        continue
                    sk = softkeys_by_id.get(kid)
                    if sk is None:
                        krid = reader._parse_res_id_token(kid)
                        kle = struct.pack("<I", krid) if krid else b""
                        if kle:
                            for xp2 in xml_targets:
                                raw2 = reader._read_zip_bytes(xp2)
                                if kle in raw2 and self._axml_raw_contains(raw2, b"softkey"):
                                    xr2 = reader.parse_xml(xp2)
                                    if xr2 is not None:
                                        for sk2 in xr2.iter("softkey"):
                                            s2id = sk2.get("id")
                                            if s2id:
                                                softkeys_by_id[s2id] = sk2
                                    sk = softkeys_by_id.get(kid)
                                    if sk is not None:
                                        break
                    if sk is None:
                        continue
                    ico = sk.find("icon")
                    if ico is None:
                        continue
                    if st == "SHIFT,CAPS" and not tokens["shift_on"]:
                        tokens["shift_on"] = {"layout": sk.get("layout"), "icon": ico.get("value"), "alpha": sk.get("alpha")}
                    elif st == "SHIFT_LOCK,CAPS_LOCK" and not tokens["shift_caps"]:
                        tokens["shift_caps"] = {"layout": sk.get("layout"), "icon": ico.get("value"), "alpha": sk.get("alpha")}

        if tokens["enter_default_key_id"]:
            ent_id = tokens["enter_default_key_id"]
            ent_rid = reader._parse_res_id_token(ent_id)
            ent_le = struct.pack("<I", ent_rid) if ent_rid else b""
            for xp in xml_targets:
                raw = reader._read_zip_bytes(xp)
                if ((ent_le and ent_le in raw) or self._axml_raw_contains(raw, ent_id.encode("utf-8", errors="ignore"))) and self._axml_raw_contains(raw, b"ENTER") and self._axml_raw_contains(raw, b"done"):
                    ref_s = reader.target_to_canonical_ref(xp)
                    tokens["action_softkeys_xml"] = ref_s[5:] if ref_s.startswith("@xml/") else ref_s
                    break

        self._discover_extra_native_icons_fast(reader, tokens, xml_targets, layout_targets)

        # 4. Discover Japanese 5-way Flick Popup layouts & native Mozc Japanese container tokens
        def _res_ref(rtype: str, rname: str) -> Optional[str]:
            rid = reader.name_to_rid.get((rtype, rname))
            if not rid:
                return None
            return reader.rid_to_ref.get(rid) or f"@{rtype}/APKTOOL_DUMMYVAL_0x{rid:08x}"

        tokens["flick_popup_cross_layout"] = _res_ref("layout", "popup_bubble_ja_support")
        tokens["flick_popup_label_layout"] = _res_ref("layout", "popup_bubble_ja_label_large")
        tokens["flick_popup_slideup_layout"] = _res_ref("layout", "popup_bubble_ja_label_large_slideup")
        if not tokens["flick_popup_cross_layout"]:
            for lp in layout_targets:
                raw_lp = reader._read_zip_bytes(lp)
                if self._axml_raw_contains(raw_lp, b"MultiLabelPopupView"):
                    tokens["flick_popup_cross_layout"] = reader.target_to_canonical_ref(lp)
                    break

        ja_base: Dict[str, Any] = {}
        for ip in reader.get_ime_xml_candidates():
            raw_ip = reader._read_zip_bytes(ip)
            if not self._axml_raw_contains(raw_ip, b"SimpleJapaneseIme"):
                continue
            iel = reader.parse_xml(ip)
            if iel is None:
                continue
            ime_el = iel if iel.tag == "ime" else iel.find(".//ime")
            if ime_el is None or "SimpleJapaneseIme" not in (ime_el.get("class") or ""):
                continue
            for kb_n in ime_el.iter("keyboard"):
                if kb_n.get("type") == "prime" and kb_n.get("def"):
                    kr = reader.parse_xml(kb_n.get("def"))
                    if kr is None:
                        continue
                    kb_root = kr.find("keyboard") if kr.tag != "keyboard" else kr
                    if kb_root is None:
                        continue
                    if kb_root.get("popup"):
                        ja_base["popup_attr"] = kb_root.get("popup")
                    for v_n in kb_root.findall("view"):
                        vt = v_n.get("type")
                        if vt == "header" and not ja_base.get("header_layout"):
                            ja_base["header_layout"] = v_n.get("layout")
                            sk_h = v_n.find("softkeys")
                            inc_h = v_n.find("include")
                            if sk_h is not None and sk_h.get("href"):
                                ja_base["header_softkeys"] = sk_h.get("href")
                            if inc_h is not None and inc_h.get("href"):
                                ja_base["header_mapping"] = inc_h.get("href")
                        elif vt == "body" and not ja_base.get("body_handlers"):
                            for inc_b in v_n.findall("include"):
                                href_b = inc_b.get("href")
                                if href_b:
                                    braw = reader._read_zip_bytes(reader.resolve_xml_ref_to_target(href_b, "xml") or "")
                                    if self._axml_raw_contains(braw, b"JapaneseKeyboardLayoutHandler"):
                                        ja_base["body_handlers"] = href_b
                                        break
                    if ja_base.get("header_layout") and ja_base.get("body_handlers"):
                        break
            if ja_base.get("header_layout") and ja_base.get("body_handlers"):
                break

        for lp in layout_targets:
            raw_lp = reader._read_zip_bytes(lp)
            if not self._axml_raw_contains(raw_lp, b"MotionLayoutWorkaround"):
                continue
            jroot, jmeta, _ = reader.decode_axml_with_meta(lp)
            if jroot is None or "SoftKeyboardView" not in jroot.tag:
                continue
            mlw = next((el for el in jroot if "MotionLayoutWorkaround" in el.tag), None)
            if mlw is None:
                continue
            incs = [i.get("layout") for i in mlw.findall("include") if i.get("layout")]
            cand_lay = next((il for il in incs if (reader._read_zip_bytes(reader.resolve_xml_ref_to_target(il, "layout") or "") and self._axml_raw_contains(reader._read_zip_bytes(reader.resolve_xml_ref_to_target(il, "layout") or ""), b"CandidatesRecyclerView"))), None)
            if not cand_lay:
                continue
            desc_rid = 0
            desc_val = None
            for mk, mval in (jmeta.get(id(mlw)) or {}).items():
                if "layoutDescription" in mk:
                    desc_rid = mval[0]
                    desc_val = reader.rid_to_ref.get(mval[2]) or f"@xml/APKTOOL_DUMMYVAL_0x{mval[2]:08x}"
                    break
            if not desc_val:
                desc_val = mlw.get(f"{{{APP_NS}}}layoutDescription")
            if desc_val:
                ja_base["skv_style"] = jroot.get("style") or (f"@style/{tokens['body_view_style']}" if tokens.get("body_view_style") else None)
                ja_base["motion_id"] = mlw.get(f"{android_ns}id")
                ja_base["motion_style"] = mlw.get("style")
                ja_base["motion_scene"] = desc_val
                ja_base["motion_scene_attr_rid"] = desc_rid
                ja_base["cand_layout"] = cand_lay
                break
        tokens["ja_base"] = ja_base
        return tokens

    def _resolve_target_ime_xmls_fast(
        self,
        reader: ApkResourceReader,
        layout_dir: Path,
        en_ime_paths: List[str],
        preferred_variant: Optional[str] = None,
    ) -> Tuple[List[str], bool]:
        """Finds matching Gboard <ime> ZIP paths for the layout's configured language.
        Returns (paths, is_non_english). Resolves @string/ language attrs and prefers variant matches."""
        raw_lang = ""
        for ime_src in sorted(layout_dir.glob("ime_*.xml")):
            src_txt = ime_src.read_text(encoding="utf-8", errors="ignore")
            m = re.search(r'language="([^"]+)"', src_txt)
            if m:
                raw_lang = m.group(1)
                break
        if not raw_lang:
            sp = layout_dir / "method_subtype_snippet.xml"
            if sp.exists():
                m = re.search(r'android:imeSubtypeLocale="([^"]+)"', sp.read_text(encoding="utf-8", errors="ignore"))
                if m:
                    raw_lang = m.group(1)

        norm_lang = self._normalize_bcp47_tag(raw_lang) if raw_lang else "en"
        base_lang = norm_lang.split("-")[0].lower()
        if not raw_lang or norm_lang.lower() == "en":
            return list(en_ime_paths), False
        if base_lang == "en":
            exact_en: List[str] = []
            for p in en_ime_paths:
                el = reader.parse_xml(p)
                if el is None:
                    continue
                for ime_el in ([el] if el.tag == "ime" else el.findall(".//ime")):
                    lval = reader.resolve_string(ime_el.get("language", "")) or ime_el.get("language", "")
                    if self._normalize_bcp47_tag(lval).lower() == norm_lang.lower():
                        if p not in exact_en:
                            exact_en.append(p)
            return (exact_en if exact_en else list(en_ime_paths)), False

        alias_lang = {
            "ja": "ja-JP",
            "zh-TW": "zh-XD",
            "zh-HK": "zh-XD",
            "ko-KR": "ko",
        }.get(norm_lang)

        def _ime_has_variant(ime_el: ET.Element, target_var: str) -> bool:
            if not target_var:
                return False
            for kbg in ime_el.findall("keyboard_group"):
                if (kbg.get("variant") or "") == target_var:
                    return True
            for inc in ime_el.findall("include"):
                if (inc.get("variant") or "") == target_var:
                    return True
                href = inc.get("href") or ""
                zp = reader.resolve_xml_ref_to_target(href, "xml") if href else None
                if zp:
                    kr = reader.parse_xml(zp)
                    if kr is not None:
                        kg = kr if kr.tag == "keyboard_group" else kr.find(".//keyboard_group")
                        if kg is not None and (kg.get("variant") or "") == target_var:
                            return True
            return False

        exact_matches: List[str] = []
        exact_var_matches: List[str] = []
        base_matches: List[str] = []
        for p in reader.get_ime_xml_candidates():
            raw = reader._read_zip_bytes(p)
            if self._axml_raw_contains(raw, b"morse") or self._axml_raw_contains(raw, b"clariti") or self._axml_raw_contains(raw, b"ime_qwerty"):
                continue
            el = reader.parse_xml(p)
            if el is None:
                continue
            for ime_el in ([el] if el.tag == "ime" else el.findall(".//ime")):
                if ime_el.get("string_id") == "ime_qwerty":
                    continue
                ime_cls = ime_el.get("class", "") or ""
                if "Handwriting" in ime_cls and preferred_variant != "handwriting":
                    continue
                ime_lang_raw = ime_el.get("language", "")
                if not ime_lang_raw:
                    continue
                ime_lang = self._normalize_bcp47_tag(reader.resolve_string(ime_lang_raw) or ime_lang_raw)
                il_lo = ime_lang.lower()
                is_exact = (il_lo == norm_lang.lower()) or (alias_lang is not None and il_lo == alias_lang.lower())
                if is_exact:
                    if p not in exact_matches:
                        exact_matches.append(p)
                    if preferred_variant and _ime_has_variant(ime_el, preferred_variant) and p not in exact_var_matches:
                        exact_var_matches.append(p)
                elif il_lo == base_lang or il_lo.startswith(f"{base_lang}-"):
                    if p not in base_matches:
                        base_matches.append(p)
        if exact_var_matches:
            return exact_var_matches, True
        if exact_matches:
            return exact_matches, True
        if base_matches:
            return base_matches, True
        return list(en_ime_paths), False

    def _build_group_for_target_ime(
        self,
        reader: "ApkResourceReader",
        ime_node: ET.Element,
        variant: str,
        variant_label: Optional[str],
        base_prime_stem: str,
        custom_kb_stem: str,
        non_prime_stem: Optional[str],
        a11y_stem: Optional[str],
        ime_meta: Dict[str, str],
        is_non_english: bool,
        mode: str = "add",
    ) -> Tuple[str, Optional[ET.Element]]:
        """Builds a <keyboard_group> XML string (and returns any template element matched on ime_node).
        For non-English IMEs preserves native non-prime keyboards, native prime header/handlers
        (except Japanese SimpleJapaneseIme which merges custom_kb onto Latin base_prime_stem),
        and native pk_language_tag / pk_layout_type / dynamic_layout metadata."""
        if not is_non_english:
            return self._build_keyboard_group_xml(
                variant=variant,
                variant_label=variant_label,
                base_prime_stem=base_prime_stem,
                custom_kb_stem=custom_kb_stem,
                non_prime_stem=non_prime_stem,
                a11y_stem=a11y_stem,
                dynamic_layout=ime_meta.get("dynamic_layout"),
                pk_language_tag=ime_meta.get("pk_language_tag"),
                pk_layout_type=ime_meta.get("pk_layout_type"),
            ), None

        # Locate an existing non-handwriting group or <include> inside target ime_node to inherit native slots
        matched_child: Optional[ET.Element] = None
        template_kbg: Optional[ET.Element] = None
        template_root: Optional[ET.Element] = None
        for ch in list(ime_node):
            if ch.tag == "keyboard_group":
                if ch.get("variant") == variant:
                    matched_child = ch
                    template_kbg = ch
                    break
                if matched_child is None:
                    matched_child = ch
                    template_kbg = ch
            elif ch.tag == "include" and ch.get("href"):
                zp = reader.resolve_xml_ref_to_target(ch.get("href"), "xml")
                kr = reader.parse_xml(zp) if zp else None
                kg = (kr if kr.tag == "keyboard_group" else kr.find(".//keyboard_group")) if kr is not None else None
                if kg is not None:
                    if (ch.get("variant") or kg.get("variant")) == variant:
                        matched_child = ch
                        template_kbg = kg
                        template_root = kr
                        break
                    if matched_child is None:
                        matched_child = ch
                        template_kbg = kg
                        template_root = kr

        if template_kbg is None:
            return self._build_keyboard_group_xml(
                variant=variant,
                variant_label=variant_label,
                base_prime_stem=base_prime_stem,
                custom_kb_stem=custom_kb_stem,
                non_prime_stem=non_prime_stem,
                a11y_stem=a11y_stem,
                dynamic_layout=ime_meta.get("dynamic_layout"),
                pk_language_tag=ime_meta.get("pk_language_tag"),
                pk_layout_type=ime_meta.get("pk_layout_type"),
            ), matched_child

        new_kbg = ET.fromstring(ET.tostring(template_kbg, encoding="unicode"))
        if matched_child is not None and matched_child.tag == "include":
            params: Dict[str, str] = {}
            if template_root is not None:
                params.update(template_root.attrib)
                for a_el in template_root.findall("attrs"):
                    params.update(a_el.attrib)
            for ak, av in matched_child.attrib.items():
                if ak != "href":
                    params[ak] = av
            param_re = re.compile(r"\{([a-zA-Z0-9_]+)\}")
            for el in new_kbg.iter():
                for ak in list(el.attrib.keys()):
                    av = el.attrib[ak]
                    if "{" in av:
                        el.set(ak, param_re.sub(lambda mm: params.get(mm.group(1), ""), av))

        new_kbg.set("variant", variant)
        if variant_label:
            new_kbg.set("variant_label", variant_label)
        elif matched_child is not None and matched_child.get("variant_label") and not new_kbg.get("variant_label"):
            new_kbg.set("variant_label", matched_child.get("variant_label") or "")
        for mk in ("dynamic_layout", "pk_language_tag", "pk_layout_type"):
            if ime_meta.get(mk):
                new_kbg.set(mk, ime_meta[mk])

        ck_clean = custom_kb_stem[5:] if custom_kb_stem.startswith("@xml/") else custom_kb_stem
        if not any(kb_el.get("type") == "prime" for kb_el in new_kbg.iter("keyboard")):
            def _inline_kbg_includes(parent_el: ET.Element, seen_refs: Set[str]) -> None:
                for ch_el in list(parent_el):
                    if ch_el.tag == "include" and ch_el.get("href") and ch_el.get("support_a11y_keyboard") != "true":
                        href_i = ch_el.get("href")
                        if href_i in seen_refs:
                            continue
                        ir_el = reader.parse_xml(href_i)
                        if ir_el is not None and any(k.get("type") == "prime" for k in ir_el.iter("keyboard")):
                            seen_refs.add(href_i)
                            idx_p = list(parent_el).index(ch_el)
                            parent_el.remove(ch_el)
                            src_children = list(ir_el.find("keyboard_group") or ir_el) if ir_el.tag != "keyboard_group" else list(ir_el)
                            for off_i, sub_ch in enumerate(src_children):
                                parent_el.insert(idx_p + off_i, ET.fromstring(ET.tostring(sub_ch, encoding="unicode")))
                            _inline_kbg_includes(parent_el, seen_refs)
                    elif len(ch_el):
                        _inline_kbg_includes(ch_el, seen_refs)
            _inline_kbg_includes(new_kbg, set())
        replaced_prime = False
        for kb_el in new_kbg.iter("keyboard"):
            if kb_el.get("type") == "prime":
                replaced_prime = True
                if mode == "swap":
                    for m_el in list(kb_el):
                        if m_el.tag == "merge":
                            kb_el.remove(m_el)
                ET.SubElement(kb_el, "merge", {"def": f"@xml/{ck_clean}"})

        if not replaced_prime:
            return self._build_keyboard_group_xml(
                variant=variant,
                variant_label=variant_label,
                base_prime_stem=base_prime_stem,
                custom_kb_stem=custom_kb_stem,
                non_prime_stem=non_prime_stem,
                a11y_stem=a11y_stem,
                dynamic_layout=ime_meta.get("dynamic_layout") or new_kbg.get("dynamic_layout"),
                pk_language_tag=ime_meta.get("pk_language_tag") or new_kbg.get("pk_language_tag"),
                pk_layout_type=ime_meta.get("pk_layout_type") or new_kbg.get("pk_layout_type"),
            ), matched_child
        return ET.tostring(new_kbg, encoding="unicode"), matched_child

    @staticmethod
    def _patch_manifest_tree(root: ET.Element, rename_package: Optional[str] = None) -> None:
        """Applies split-stripping, permission downgrade, and optional package renaming onto an AXML manifest tree."""
        ans = f"{{{ANDROID_NS}}}"
        strip_attrs = (
            f"{ans}knownCerts",
            f"{ans}isSplitRequired",
            f"{ans}requiredSplitTypes",
            f"{ans}splitTypes",
        )
        orig_pkg = "com.google.android.inputmethod.latin"
        orig_authority = f"{orig_pkg}"
        orig_deep = f"deeplink.{orig_pkg}"

        for parent in list(root.iter()):
            for ch in list(parent):
                if ch.tag == "meta-data" and "com.android.vending.splits" in (ch.get(f"{ans}name") or ""):
                    parent.remove(ch)

        for elem in root.iter():
            for ak in strip_attrs:
                if ak in elem.attrib:
                    del elem.attrib[ak]
            pl = elem.attrib.get(f"{ans}protectionLevel")
            if pl is not None:
                is_known_signer = (pl == "knownSigner|signature")
                if not is_known_signer and pl.startswith("0x"):
                    try:
                        is_known_signer = bool(int(pl, 16) & 0x08000000)
                    except ValueError:
                        is_known_signer = False
                if is_known_signer:
                    elem.attrib[f"{ans}protectionLevel"] = "normal"

            if rename_package:
                for ak, av in list(elem.attrib.items()):
                    if not isinstance(av, str):
                        continue
                    nv = av
                    if elem is root and ak == "package" and av == orig_pkg:
                        nv = rename_package
                    elif ak == f"{ans}authorities" and av.startswith(orig_pkg):
                        nv = rename_package + av[len(orig_pkg):]
                    else:
                        if orig_pkg + "." in nv:
                            nv = nv.replace(orig_pkg + ".", rename_package + ".")
                        if nv.endswith(":" + orig_pkg):
                            nv = nv[: -len(orig_pkg)] + rename_package
                        if orig_deep in nv:
                            nv = nv.replace(orig_deep, f"deeplink.{rename_package}")
                    if nv != av:
                        elem.attrib[ak] = nv

    @staticmethod
    def _strip_dex_classes_fast(dex_bytes: bytes, target_descriptors: Set[str]) -> bytes:
        """
        Relocates target class_def_items + class_data_items out of a DEX file while preserving
        string/type/proto/field/method/code_item indices and 4-byte section alignment (< 0.6s).
        """
        if not target_descriptors:
            return dex_bytes
        dex = bytearray(dex_bytes)

        def uleb(buf: bytearray, pos: int) -> Tuple[int, int]:
            v = 0
            s = 0
            while True:
                b = buf[pos]
                pos += 1
                v |= (b & 0x7F) << s
                if not (b & 0x80):
                    return v, pos
                s += 7

        def cdata_end(buf: bytearray, pos: int) -> int:
            sf, pos = uleb(buf, pos)
            inf, pos = uleb(buf, pos)
            dm, pos = uleb(buf, pos)
            vm, pos = uleb(buf, pos)
            for _ in range(sf + inf):
                _, pos = uleb(buf, pos)
                _, pos = uleb(buf, pos)
            for _ in range(dm + vm):
                _, pos = uleb(buf, pos)
                _, pos = uleb(buf, pos)
                _, pos = uleb(buf, pos)
            return pos

        _str_sz, str_off, _typ_sz, typ_off, _1, _2, _3, _4, _5, _6, cdef_sz, cdef_off = struct.unpack_from("<12I", dex, 56)
        map_off = struct.unpack_from("<I", dex, 52)[0]

        def read_str(idx: int) -> str:
            o = struct.unpack_from("<I", dex, str_off + idx * 4)[0]
            _, s = uleb(dex, o)
            return dex[s:dex.index(0, s)].decode("utf-8", "replace")

        def read_type(idx: int) -> str:
            return read_str(struct.unpack_from("<I", dex, typ_off + idx * 4)[0])

        msz = struct.unpack_from("<I", dex, map_off)[0]
        sec: Dict[int, Tuple[int, int]] = {}
        for i in range(msz):
            t, _u, cnt, off = struct.unpack_from("<HHII", dex, map_off + 4 + i * 12)
            sec[t] = (cnt, off)

        if 0x2000 not in sec or 0xF000 in sec:
            return dex_bytes

        cdata_cnt, cdata_start = sec[0x2000]
        after_offs = [off for t, (_cnt, off) in sec.items() if t != 0x2000 and off > cdata_start]
        if not after_offs:
            return dex_bytes
        tail_start = min(after_offs)
        if any(sec[t][1] >= tail_start for t in (0x2002, 0x1001, 0x2003, 0x2004, 0x2001) if t in sec):
            return dex_bytes

        remove_ranges: List[Tuple[int, int]] = []
        keep_cdefs: List[List[int]] = []
        found_targets: Set[str] = set()
        for i in range(cdef_sz):
            off = cdef_off + i * 32
            row = list(struct.unpack_from("<8I", dex, off))
            tn = read_type(row[0])
            if tn in target_descriptors:
                if row[5] != 0 or row[7] != 0:
                    # Only strip classes without annotations_directory / static_values in tail
                    return dex_bytes
                found_targets.add(tn)
                if row[6]:
                    remove_ranges.append((row[6], cdata_end(dex, row[6])))
            else:
                keep_cdefs.append(row)

        if found_targets != target_descriptors:
            return dex_bytes

        remove_ranges.sort()
        new_cdata = bytearray()
        old_cur = cdata_start
        for a, b in remove_ranges:
            if a < cdata_start or b > tail_start or a < old_cur:
                return dex_bytes
            new_cdata.extend(dex[old_cur:a])
            old_cur = b
        new_cdata.extend(dex[old_cur:tail_start])

        new_cdata_end = cdata_start + len(new_cdata)
        pad_bytes = (tail_start - new_cdata_end) % 4
        new_tail_start = new_cdata_end + pad_bytes
        delta = new_tail_start - tail_start

        def map_cdata_off(o: int) -> int:
            if o == 0:
                return 0
            s = 0
            for a, b in remove_ranges:
                if o >= b:
                    s += (b - a)
            return o - s

        def rw_off(o: int) -> int:
            return (o + delta) if o >= tail_start else o

        tail = bytearray(dex[tail_start:])
        if 0x1002 in sec:
            c, o = sec[0x1002]
            if o >= tail_start:
                p = o - tail_start
                for _ in range(c):
                    cnt = struct.unpack_from("<I", tail, p)[0]
                    p += 4
                    for _j in range(cnt):
                        struct.pack_into("<I", tail, p, rw_off(struct.unpack_from("<I", tail, p)[0]))
                        p += 4
        if 0x2006 in sec:
            c, o = sec[0x2006]
            if o >= tail_start:
                p = o - tail_start
                for _ in range(c):
                    co, fs, ms, ps = struct.unpack_from("<4I", tail, p)
                    struct.pack_into("<I", tail, p, rw_off(co))
                    p += 16
                    for _j in range(fs + ms + ps):
                        struct.pack_into("<I", tail, p + 4, rw_off(struct.unpack_from("<I", tail, p + 4)[0]))
                        p += 8

        t_map_off = map_off - tail_start
        for i in range(msz):
            ioff = t_map_off + 4 + i * 12
            t, _u, _cnt, off = struct.unpack_from("<HHII", tail, ioff)
            if t == 0x0006:
                struct.pack_into("<II", tail, ioff + 4, len(keep_cdefs), off)
            elif t == 0x2000:
                struct.pack_into("<II", tail, ioff + 4, cdata_cnt - len(remove_ranges), off)
            elif off >= tail_start:
                struct.pack_into("<I", tail, ioff + 8, off + delta)

        prefix = bytearray(dex[:cdata_start])
        cdef_bytes = bytearray()
        for row in keep_cdefs:
            row[5] = rw_off(row[5])
            row[6] = map_cdata_off(row[6])
            row[7] = rw_off(row[7])
            cdef_bytes.extend(struct.pack("<8I", *row))
        cdef_bytes.extend(b"\x00" * (32 * (cdef_sz - len(keep_cdefs))))
        prefix[cdef_off : cdef_off + cdef_sz * 32] = cdef_bytes

        out = prefix + new_cdata + (b"\x00" * pad_bytes) + tail
        data_off = struct.unpack_from("<I", out, 108)[0]
        struct.pack_into("<I", out, 32, len(out))
        struct.pack_into("<I", out, 52, map_off + delta)
        struct.pack_into("<I", out, 96, len(keep_cdefs))
        struct.pack_into("<I", out, 104, len(out) - data_off)
        out[12:32] = hashlib.sha1(out[32:]).digest()
        struct.pack_into("<I", out, 8, zlib.adler32(out[12:]) & 0xFFFFFFFF)
        return bytes(out)

    @staticmethod
    def _find_apktool_jar() -> Optional[Path]:
        """Locates apktool.jar via APKTOOL_JAR env var, sys.prefix, apktool on PATH, or standard paths."""
        env_jar = os.environ.get("APKTOOL_JAR")
        if env_jar:
            p = Path(env_jar).expanduser()
            return p if p.is_file() else None
        candidates: List[Path] = [
            Path(sys.prefix) / "share" / "apktool" / "apktool.jar",
            Path(sys.prefix) / "share" / "java" / "apktool.jar",
        ]
        which_apktool = shutil.which("apktool")
        if which_apktool:
            bin_path = Path(which_apktool).resolve()
            candidates.extend([
                bin_path.parent / "apktool.jar",
                bin_path.parent.parent / "share" / "apktool" / "apktool.jar",
                bin_path.parent.parent / "share" / "java" / "apktool.jar",
                bin_path.parent.parent / "libexec" / "apktool.jar",
            ])
            try:
                wrapper_text = bin_path.read_text(encoding="utf-8", errors="ignore")
                for m in re.finditer(r"['\"]?(/[^\s'\"]*apktool[^\s'\"]*\.jar)['\"]?", wrapper_text):
                    candidates.append(Path(m.group(1)))
            except OSError:
                pass
        candidates.extend([
            Path("/usr/share/apktool/apktool.jar"),
            Path("/usr/local/share/apktool/apktool.jar"),
            Path("/usr/share/java/apktool.jar"),
            Path("/opt/homebrew/share/apktool/apktool.jar"),
        ])
        for p in candidates:
            if p.is_file():
                return p
        return None

    @staticmethod
    def _compile_dex_tool(dex_dir: Path, tool_name: str, apktool_jar: Path) -> Path:
        """Compiles dex/<tool_name>.java with UTF-8 encoding when missing or newer than .class."""
        java_path = dex_dir / f"{tool_name}.java"
        cls_path = dex_dir / f"{tool_name}.class"
        if not java_path.is_file():
            raise FileNotFoundError(f"Missing DEX tool source: {java_path}")
        if (not cls_path.is_file()) or (java_path.stat().st_mtime > cls_path.stat().st_mtime):
            subprocess.run(
                [shutil.which("javac") or "javac", "-encoding", "UTF-8", "-cp", str(apktool_jar), str(java_path)],
                check=True,
            )
        return cls_path

    @staticmethod
    def _collect_target_dex_blobs(
        modified_raw: Dict[str, Tuple[bytes, bool]],
        zip_entries: Dict[str, Tuple[memoryview, zipfile.ZipInfo, int]],
    ) -> List[Tuple[str, bytes, bool]]:
        """Collects stock APK classes*.dex entries (preferring patched bytes in modified_raw)."""
        dex_cands = sorted(
            (fn for fn in zip_entries if re.fullmatch(r"classes\d*\.dex", fn)),
            key=lambda n: (1 if n == "classes.dex" else int(n[7:-4])),
        )
        dex_blobs: List[Tuple[str, bytes, bool]] = []
        for fn in dex_cands:
            if fn in modified_raw:
                rb, is_c = modified_raw[fn]
            else:
                mv, zi, dstart = zip_entries[fn]
                is_c = zi.compress_type == 8
                rb = zlib.decompress(mv[dstart : dstart + zi.compress_size], -15) if is_c else bytes(mv[dstart : dstart + zi.compress_size])
            dex_blobs.append((fn, rb, is_c))
        return dex_blobs

    @staticmethod
    def _resolve_gboard_symbols(
        tool_root: Path,
        dex_blobs: Sequence[Tuple[Any, ...]],
        apktool_jar: Path,
        use_cache: bool = True,
    ) -> Tuple[Optional[Path], str]:
        """Resolves obfuscated Gboard symbols/resource IDs via dex/ResolveGboardSymbols.java."""
        if not dex_blobs:
            raise RuntimeError("No classes*.dex entries provided to ResolveGboardSymbols")
        dex_dir = tool_root / "dex"
        resolver_java = dex_dir / "ResolveGboardSymbols.java"
        if not resolver_java.is_file():
            raise RuntimeError(f"Missing required symbol resolver: {resolver_java}")
        GboardPatcher._compile_dex_tool(dex_dir, "ResolveGboardSymbols", apktool_jar)

        cache_dir = dex_dir / ".hooks_cache"
        c_map: Optional[Path] = None
        if use_cache:
            hasher = hashlib.sha256()
            for item in dex_blobs:
                fn, rb = item[0], item[1]
                hasher.update(str(fn).encode("utf-8"))
                hasher.update(hashlib.sha256(rb).digest())
            cache_key = hasher.hexdigest()[:16] + "_" + hashlib.sha256(resolver_java.read_bytes()).hexdigest()[:16]
            c_map = cache_dir / f"{cache_key}.symbols.map"
            if c_map.is_file():
                return c_map, c_map.read_text(encoding="utf-8")

        with tempfile.TemporaryDirectory(prefix="gboard_syms_") as tmp:
            tp = Path(tmp)
            out_map = tp / "symbols.map"
            in_paths: List[str] = []
            for idx_d, item in enumerate(dex_blobs):
                fn, rb = item[0], item[1]
                ip = tp / f"{idx_d}_{fn}"
                ip.write_bytes(rb)
                in_paths.append(str(ip))
            cmd = [
                "java", "-cp", f"{dex_dir}{os.pathsep}{apktool_jar}",
                "ResolveGboardSymbols", "--out", str(out_map),
            ]
            if not use_cache:
                cmd.append("--check")
            cmd.extend(in_paths)
            res = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, check=False)
            if res.returncode != 0 or not out_map.is_file():
                raise RuntimeError(
                    f"ResolveGboardSymbols failed (exit {res.returncode}):\n{(res.stdout or '').rstrip()}"
                )
            map_text = out_map.read_text(encoding="utf-8")

        if use_cache and c_map is not None:
            cache_dir.mkdir(parents=True, exist_ok=True)
            c_map.write_text(map_text, encoding="utf-8")
            return c_map, map_text
        return None, map_text

    @staticmethod
    def _remap_dex_bytes(
        tool_root: Path,
        dex_bytes: bytes,
        symbols_map_path: Path,
        apktool_jar: Path,
    ) -> bytes:
        """Remaps DEX bytes in a temporary directory using dex/RemapDex.java without mutating source DEXes."""
        dex_dir = tool_root / "dex"
        remap_java = dex_dir / "RemapDex.java"
        if not remap_java.is_file():
            raise RuntimeError(f"Missing required DEX remapper: {remap_java}")
        if not symbols_map_path.is_file():
            raise RuntimeError(f"Missing symbols.map for RemapDex: {symbols_map_path}")
        GboardPatcher._compile_dex_tool(dex_dir, "RemapDex", apktool_jar)

        with tempfile.TemporaryDirectory(prefix="remap_dex_") as tmp:
            tp = Path(tmp)
            in_dex = tp / "in.dex"
            out_dex = tp / "out.dex"
            in_dex.write_bytes(dex_bytes)
            res = subprocess.run(
                [
                    "java", "-cp", f"{dex_dir}{os.pathsep}{apktool_jar}",
                    "RemapDex", str(symbols_map_path), str(in_dex), str(out_dex),
                ],
                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, check=False,
            )
            if res.returncode != 0 or not out_dex.is_file() or out_dex.stat().st_size == 0:
                raise RuntimeError(
                    f"RemapDex failed (exit {res.returncode}):\n{(res.stdout or '').rstrip()}"
                )
            return out_dex.read_bytes()

    @staticmethod
    def _discover_ja_alphabet_icon_id_fast(reader: ApkResourceReader) -> int:
        """Discovers optional Japanese 12-key alphabet icon drawable resource ID from stock XMLs."""
        xml_targets = [
            p for rid, p in reader.rid_to_zip_path.items()
            if reader.rid_to_type.get(rid) == "xml" and p.endswith(".xml")
        ]
        fallback_rid = 0
        for xp in xml_targets:
            raw = reader._read_zip_bytes(xp)
            has_godan = GboardPatcher._axml_raw_contains(raw, b"softkey_ja_godan")
            has_sw_alpha = (
                GboardPatcher._axml_raw_contains(raw, b"SWITCH_KEYBOARD")
                and GboardPatcher._axml_raw_contains(raw, b"alphabet")
            )
            if not (has_godan or has_sw_alpha):
                continue
            xr = reader.parse_xml(xp)
            if xr is None:
                continue
            for sk in xr.iter("softkey"):
                key_ico = sk.get("key_icon") or ""
                if (
                    has_godan
                    and key_ico
                    and sk.get("press_data") == "a"
                    and sk.get("press_keycode") == "A"
                ):
                    rid = reader._parse_res_id_token(key_ico) or 0
                    if rid > 0:
                        return rid
                if has_sw_alpha and not fallback_rid:
                    has_act = any(
                        a.get("keycode") == "SWITCH_KEYBOARD" and a.get("data") == "alphabet"
                        for a in sk.findall("action")
                    )
                    if has_act:
                        ico_el = sk.find("icon")
                        cand_ref = (ico_el.get("value") if ico_el is not None else "") or key_ico
                        rid = reader._parse_res_id_token(cand_ref) or 0
                        if rid > 0:
                            fallback_rid = rid
        return fallback_rid

    @staticmethod
    def _build_studio_ime_hooks(
        tool_root: Path,
        modified_raw: Dict[str, Tuple[bytes, bool]],
        zip_entries: Dict[str, Tuple[memoryview, zipfile.ZipInfo, int]],
        symbols_map_path: Optional[Path] = None,
    ) -> Tuple[Dict[str, Tuple[bytes, bool]], bytes, Set[str], Path]:
        """Builds hooks.dex for dynamic Studio IME subtype multiplexing & un-finaled Japanese/base hooks across DEXes."""
        dex_dir = tool_root / "dex"
        patch_java = dex_dir / "PatchImeHooks.java"
        apktool_jar = GboardPatcher._find_apktool_jar()
        if not patch_java.is_file():
            raise RuntimeError(f"Missing required hook patcher: {patch_java}")
        if apktool_jar is None:
            raise RuntimeError("apktool.jar not found; required for ResolveGboardSymbols, PatchImeHooks, and RemapDex")

        dex_blobs = GboardPatcher._collect_target_dex_blobs(modified_raw, zip_entries)
        if not dex_blobs:
            raise RuntimeError("No classes*.dex entries found in target APK")

        if symbols_map_path is None:
            symbols_map_path, symbols_map_text = GboardPatcher._resolve_gboard_symbols(
                tool_root,
                [(fn, rb) for fn, rb, _ in dex_blobs],
                apktool_jar,
                use_cache=True,
            )
            if symbols_map_path is None:
                raise RuntimeError("ResolveGboardSymbols did not return a cached symbols.map path")
        else:
            symbols_map_text = symbols_map_path.read_text(encoding="utf-8")

        hasher = hashlib.sha256()
        for fn, rb, _ in dex_blobs:
            hasher.update(fn.encode("utf-8"))
            hasher.update(hashlib.sha256(rb).digest())

        GboardPatcher._compile_dex_tool(dex_dir, "PatchImeHooks", apktool_jar)

        cache_dir = dex_dir / ".hooks_cache"
        cache_key = (
            hasher.hexdigest()[:16]
            + "_" + hashlib.sha256(patch_java.read_bytes()).hexdigest()[:16]
            + "_" + hashlib.sha256(symbols_map_text.encode("utf-8")).hexdigest()[:16]
        )
        c_hooks = cache_dir / f"{cache_key}.hooks.dex"
        c_meta = cache_dir / f"{cache_key}.dex_targets"

        by_idx_targets: Dict[int, Set[str]] = {}
        if c_hooks.is_file() and c_meta.is_file():
            for line in c_meta.read_text(encoding="utf-8").splitlines():
                if ":" in line:
                    idx_s, cls_d = line.split(":", 1)
                    if idx_s.strip().isdigit() and cls_d.strip():
                        by_idx_targets.setdefault(int(idx_s.strip()), set()).add(cls_d.strip())
            hooks_bytes = c_hooks.read_bytes()
        else:
            with tempfile.TemporaryDirectory(prefix="ime_hooks_run_") as tmp:
                tp = Path(tmp)
                out_p = tp / "out_hooks.dex"
                in_paths: List[str] = []
                for idx_d, (fn, rb, _) in enumerate(dex_blobs):
                    ip = tp / f"{idx_d}_{fn}"
                    ip.write_bytes(rb)
                    in_paths.append(str(ip))
                res = subprocess.run(
                    [
                        "java", "-cp", f"{dex_dir}{os.pathsep}{apktool_jar}",
                        "PatchImeHooks", "--symbols", str(symbols_map_path), str(out_p), *in_paths,
                    ],
                    stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, check=False,
                )
                if res.returncode != 0:
                    raise RuntimeError(f"PatchImeHooks failed (exit {res.returncode}):\n{(res.stdout or '').rstrip()}")
                meta_lines: List[str] = []
                for line in (res.stdout or "").splitlines():
                    if line.startswith("DEX_TARGET="):
                        spec = line.split("=", 1)[1].strip()
                        if ":" in spec:
                            idx_s, cls_d = spec.split(":", 1)
                            if idx_s.strip().isdigit() and cls_d.strip():
                                by_idx_targets.setdefault(int(idx_s.strip()), set()).add(cls_d.strip())
                                meta_lines.append(f"{idx_s.strip()}:{cls_d.strip()}")
                all_found = {c for cs in by_idx_targets.values() for c in cs}
                if len(all_found) < 2 or not out_p.is_file():
                    raise RuntimeError(f"PatchImeHooks failed:\n{(res.stdout or '').rstrip()}")
                hooks_bytes = out_p.read_bytes()
            cache_dir.mkdir(parents=True, exist_ok=True)
            c_hooks.write_bytes(hooks_bytes)
            c_meta.write_text("\n".join(meta_lines), encoding="utf-8")

        reloc_map: Dict[str, Tuple[bytes, bool]] = {}
        all_targets: Set[str] = set()
        for idx_d, tgts in by_idx_targets.items():
            if not tgts:
                continue
            if idx_d >= len(dex_blobs):
                raise RuntimeError(f"PatchImeHooks target DEX index out of range: {idx_d}")
            fn, rb, is_c = dex_blobs[idx_d]
            stripped = GboardPatcher._strip_dex_classes_fast(rb, tgts)
            if stripped is rb:
                raise RuntimeError(f"Failed to strip hooked classes {sorted(tgts)} from {fn}")
            reloc_map[fn] = (stripped, is_c)
            all_targets.update(tgts)
        if not reloc_map:
            raise RuntimeError("PatchImeHooks produced no relocated DEX targets")
        return reloc_map, hooks_bytes, all_targets, symbols_map_path

    def _check_apk_compatibility(apk_path: Path, tool_root: Path) -> int:
        """Dry-runs signature-bypass, ResolveGboardSymbols, and PatchImeHooks --check without writing output or cache."""
        if not apk_path.is_file():
            print(f"✗ Target APK/APKS not found: {apk_path}")
            return 1

        is_bundle = apk_path.suffix == ".apks" or (
            not apk_path.name.endswith(".apk")
            and zipfile.is_zipfile(apk_path)
            and ApkResourceReader._looks_like_apks(str(apk_path))
        )
        dex_blobs: List[Tuple[str, bytes]] = []
        if is_bundle:
            with zipfile.ZipFile(apk_path, "r") as bundle:
                if "base.apk" not in bundle.namelist():
                    print("✗ base.apk not found inside .apks bundle.")
                    return 1
                base_bytes = bundle.read("base.apk")
            with zipfile.ZipFile(io.BytesIO(base_bytes), "r") as zf:
                dex_names = sorted(
                    (fn for fn in zf.namelist() if re.fullmatch(r"classes\d*\.dex", fn)),
                    key=lambda n: (1 if n == "classes.dex" else int(n[7:-4])),
                )
                for fn in dex_names:
                    dex_blobs.append((fn, zf.read(fn)))
        else:
            with zipfile.ZipFile(apk_path, "r") as zf:
                dex_names = sorted(
                    (fn for fn in zf.namelist() if re.fullmatch(r"classes\d*\.dex", fn)),
                    key=lambda n: (1 if n == "classes.dex" else int(n[7:-4])),
                )
                for fn in dex_names:
                    dex_blobs.append((fn, zf.read(fn)))

        if not dex_blobs:
            print(f"✗ No classes*.dex entries found in {apk_path}")
            return 1

        print(f"[*] Compatibility dry-run: {apk_path.name} ({len(dex_blobs)} DEX file(s))")
        total_stats = {"sig_methods": 0, "sig_classes": 0, "internal": 0, "splits": 0}
        for fn, rb in dex_blobs:
            _, _, stats = _patch_dex_code_items_inplace(rb, fn, do_sig=True, do_splits=True, dry_run=True)
            total_stats["sig_methods"] += stats["sig_methods"]
            total_stats["sig_classes"] += stats["sig_classes"]
            total_stats["internal"] += stats["internal"]
            total_stats["splits"] += stats["splits"]

        ok = True
        sig_status = "MATCHED" if total_stats["sig_methods"] > 0 else "MISSING"
        if sig_status != "MATCHED":
            ok = False
        print(
            f"HOOK_REPORT SignatureCheck_GoogleSignatureVerifier {sig_status} "
            f"classes={total_stats['sig_classes']} methods={total_stats['sig_methods']}"
        )
        internal_status = "MATCHED" if total_stats["internal"] > 0 else "WARN"
        print(
            f"HOOK_REPORT SignatureCheck_Internal {internal_status} "
            f"methods={total_stats['internal']}"
        )
        splits_status = "MATCHED" if total_stats["splits"] > 0 else "WARN"
        print(
            f"HOOK_REPORT MissingSplits {splits_status} "
            f"methods={total_stats['splits']}"
        )

        dex_dir = tool_root / "dex"
        resolver_java = dex_dir / "ResolveGboardSymbols.java"
        patch_java = dex_dir / "PatchImeHooks.java"
        apktool_jar = GboardPatcher._find_apktool_jar()
        if not resolver_java.is_file():
            print(f"HOOK_REPORT ResolveGboardSymbols MISSING missing {resolver_java}")
            return 1
        if not patch_java.is_file():
            print(f"HOOK_REPORT PatchImeHooks MISSING missing {patch_java}")
            return 1
        if apktool_jar is None:
            print("HOOK_REPORT PatchImeHooks MISSING apktool.jar not found")
            return 1
        GboardPatcher._compile_dex_tool(dex_dir, "ResolveGboardSymbols", apktool_jar)
        GboardPatcher._compile_dex_tool(dex_dir, "PatchImeHooks", apktool_jar)

        with tempfile.TemporaryDirectory(prefix="ime_hooks_check_") as tmp:
            tp = Path(tmp)
            in_paths: List[str] = []
            for idx_d, (fn, rb) in enumerate(dex_blobs):
                ip = tp / f"{idx_d}_{fn}"
                ip.write_bytes(rb)
                in_paths.append(str(ip))

            sym_map_path = tp / "symbols.map"
            sym_res = subprocess.run(
                [
                    "java", "-cp", f"{dex_dir}{os.pathsep}{apktool_jar}",
                    "ResolveGboardSymbols", "--out", str(sym_map_path), "--check", *in_paths,
                ],
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                text=True,
                check=False,
            )
            if sym_res.stdout:
                print(sym_res.stdout.rstrip())
            if sym_res.returncode != 0:
                ok = False

            hook_cmd = [
                "java", "-cp", f"{dex_dir}{os.pathsep}{apktool_jar}",
                "PatchImeHooks", "--check",
            ]
            if sym_map_path.is_file() and sym_map_path.stat().st_size > 0:
                hook_cmd.extend(["--symbols", str(sym_map_path)])
            hook_cmd.extend(in_paths)
            res = subprocess.run(
                hook_cmd,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                text=True,
                check=False,
            )
            if res.stdout:
                print(res.stdout.rstrip())
            if res.returncode != 0:
                ok = False

        print("✓ All required hooks matched." if ok else "✗ One or more required hooks failed compatibility check.")
        return 0 if ok else 1

    @staticmethod
    def _ensure_studio_dex(tool_root: Path) -> Path:
        """Builds or refreshes dex/studio.dex from dex/studio_src + dex/studio_smali when stale."""
        dex_dir = tool_root / "dex"
        studio_dex = dex_dir / "studio.dex"
        build_script = dex_dir / "build_studio.py"
        src_dirs = [dex_dir / "studio_src", dex_dir / "studio_smali", dex_dir / "stubs"]
        latest_mtime = 0.0
        for sd in src_dirs:
            if sd.is_dir():
                for p in sd.rglob("*"):
                    if p.suffix in (".java", ".smali") and p.is_file():
                        mt = p.stat().st_mtime
                        if mt > latest_mtime:
                            latest_mtime = mt
        if studio_dex.is_file() and (latest_mtime <= 0.0 or studio_dex.stat().st_mtime >= latest_mtime):
            return studio_dex
        if build_script.is_file():
            subprocess.run([sys.executable, str(build_script)], check=True)
            if studio_dex.is_file():
                return studio_dex
        if studio_dex.is_file():
            return studio_dex
        raise FileNotFoundError(f"Gboard Studio requires {studio_dex} or {build_script}")

    @staticmethod
    def _patch_manifest_studio(mf_root: ET.Element, final_pkg: str, theme_ref: str) -> None:
        """Injects LayoutStudioActivity, ACTION_VIEW JSON filter, App Shortcut, and StudioFileProvider."""
        ans = f"{{{ANDROID_NS}}}"
        app_el = mf_root.find("application")
        if app_el is None:
            raise ValueError("Missing <application> element in AndroidManifest.xml")

        # Remove prior injected Studio elements if re-patching
        for tag_name, target_cls in (
            ("activity", "com.custom.gboard.ui.LayoutStudioActivity"),
            ("provider", "com.custom.gboard.StudioFileProvider"),
        ):
            for el in list(app_el.findall(tag_name)):
                if el.get(f"{ans}name") == target_cls:
                    app_el.remove(el)

        act_el = ET.SubElement(app_el, "activity", {
            f"{ans}theme": theme_ref,
            f"{ans}label": "Gboard Studio",
            f"{ans}icon": "@mipmap/ic_app",
            f"{ans}name": "com.custom.gboard.ui.LayoutStudioActivity",
            f"{ans}exported": "true",
            f"{ans}windowSoftInputMode": "0x10",
            f"{ans}configChanges": "0x4a0",
        })
        if_main = ET.SubElement(act_el, "intent-filter")
        ET.SubElement(if_main, "action", {f"{ans}name": "android.intent.action.MAIN"})
        ET.SubElement(if_main, "category", {f"{ans}name": "android.intent.category.LAUNCHER"})

        if_view_mime = ET.SubElement(act_el, "intent-filter")
        ET.SubElement(if_view_mime, "action", {f"{ans}name": "android.intent.action.VIEW"})
        ET.SubElement(if_view_mime, "category", {f"{ans}name": "android.intent.category.DEFAULT"})
        ET.SubElement(if_view_mime, "category", {f"{ans}name": "android.intent.category.BROWSABLE"})
        for scheme in ("content", "file"):
            for mime in ("application/json", "text/plain"):
                ET.SubElement(if_view_mime, "data", {f"{ans}scheme": scheme, f"{ans}mimeType": mime})

        if_view_ext = ET.SubElement(act_el, "intent-filter")
        ET.SubElement(if_view_ext, "action", {f"{ans}name": "android.intent.action.VIEW"})
        ET.SubElement(if_view_ext, "category", {f"{ans}name": "android.intent.category.DEFAULT"})
        ET.SubElement(if_view_ext, "category", {f"{ans}name": "android.intent.category.BROWSABLE"})
        for scheme in ("content", "file"):
            ET.SubElement(if_view_ext, "data", {
                f"{ans}scheme": scheme,
                f"{ans}host": "*",
                f"{ans}pathPattern": ".*\\.json",
            })

        ET.SubElement(app_el, "provider", {
            f"{ans}name": "com.custom.gboard.StudioFileProvider",
            f"{ans}exported": "false",
            f"{ans}authorities": f"{final_pkg}.studiofileprovider",
            f"{ans}grantUriPermissions": "true",
        })

        for act in app_el.findall("activity"):
            if act.get(f"{ans}name") == "com.google.android.libraries.inputmethod.launcher.LauncherActivity":
                for md in list(act.findall("meta-data")):
                    if md.get(f"{ans}name") == "android.app.shortcuts":
                        act.remove(md)
                ET.SubElement(act, "meta-data", {
                    f"{ans}name": "android.app.shortcuts",
                    f"{ans}resource": "@xml/gl_studio_shortcuts",
                })

    def _prepare_studio_payload(
        self,
        reader: "ApkResourceReader",
        tokens: Dict[str, Any],
        slots: Dict[str, Any],
        base_prime_stem: str,
        qwerty_group_ref: Optional[str],
        non_prime_stem: Optional[str],
        a11y_stem: Optional[str],
        final_pkg: str,
        studio_slots: int,
        preset_jsons: Sequence[Path],
        staged_axmls: Dict[str, Tuple[ET.Element, Any, Any]],
        new_file_res: Dict[str, List[Tuple[str, str]]],
        seen_file_res: Set[Tuple[str, str, str]],
        new_strings: Dict[str, str],
        extra_id_names: Set[str],
        modified_raw: Dict[str, Tuple[bytes, bool]],
        mode: str,
        has_user_layouts: bool,
    ) -> None:
        """Stages Studio base XMLs, role templates, icons, shortcuts, IME subtypes, and runtime JSON assets."""
        def stage_xml(res_type: str, stem: str, xml_text: str) -> str:
            ext_dir = "xml" if res_type == "xml" else ("layout" if res_type == "layout" else "drawable")
            zpath = f"res/{ext_dir}/{stem}.xml"
            key = (res_type, stem, zpath)
            if key not in seen_file_res:
                seen_file_res.add(key)
                new_file_res.setdefault(res_type, []).append((stem, zpath))
            staged_axmls[zpath] = (ET.fromstring(xml_text), None, None)
            return zpath

        # 1. Self-contained vector drawables & fallback gl_softkey_standard layout are staged
        #    at the end only if native Gboard discovery left any reference unresolved.

        # 2. Reserve key slot IDs gl_studio_key_0..199 + template/view IDs
        for i in range(200):
            extra_id_names.add(f"gl_studio_key_{i}")
        for fixed_id in (
            "gl_studio_view_a", "gl_studio_view_b", "keyboard_gl_studio_base",
            "gl_studio_tpl_enter", "gl_studio_tpl_shift", "gl_studio_tpl_globe",
            "gl_studio_tpl_rect_lp", "gl_studio_tpl_alpha",
            "gl_studio_tpl_sk_shift_off", "gl_studio_tpl_sk_shift_on",
            "gl_studio_tpl_sk_shift_caps", "gl_studio_tpl_sk_globe", "gl_studio_tpl_sk_rect_lp",
            "gl_softkey_label", "gl_softkey_icon",
        ):
            extra_id_names.add(fixed_id)

        # 3. Native-styled Studio body, row, and role key template layouts
        body_style = tokens.get("body_view_style")
        rows_outer_style = tokens.get("rows_outer_style")
        input_area_style = tokens.get("input_area_style")
        upper_row_style = tokens.get("upper_row_style")
        bottom_row_style = tokens.get("bottom_row_style")
        overlay_inc = tokens.get("body_overlay_include")

        if body_style and rows_outer_style and input_area_style:
            overlay_tag = f'\n  <include layout="@layout/{overlay_inc}"/>' if overlay_inc else ""
            body_xml = (
                '<?xml version="1.0" encoding="utf-8"?>\n'
                '<com.google.android.libraries.inputmethod.widgets.SoftKeyboardView\n'
                '    xmlns:android="http://schemas.android.com/apk/res/android"\n'
                f'    style="@style/{body_style}">\n'
                f'  <LinearLayout style="@style/{rows_outer_style}">\n'
                f'    <LinearLayout android:id="@id/input_area" style="@style/{input_area_style}"/>\n'
                '  </LinearLayout>'
                f'{overlay_tag}\n'
                '</com.google.android.libraries.inputmethod.widgets.SoftKeyboardView>\n'
            )
        else:
            body_xml = (
                '<?xml version="1.0" encoding="utf-8"?>\n'
                '<com.google.android.libraries.inputmethod.widgets.SoftKeyboardView\n'
                '    xmlns:android="http://schemas.android.com/apk/res/android"\n'
                '    android:layout_width="match_parent"\n'
                '    android:layout_height="wrap_content"\n'
                '    android:orientation="vertical">\n'
                '  <LinearLayout\n'
                '      android:layout_width="match_parent"\n'
                '      android:layout_height="240dp"\n'
                '      android:orientation="vertical">\n'
                '    <LinearLayout\n'
                '        android:id="@id/input_area"\n'
                '        android:layout_width="match_parent"\n'
                '        android:layout_height="0dp"\n'
                '        android:layout_weight="1"\n'
                '        android:orientation="vertical"/>\n'
                '  </LinearLayout>\n'
                '</com.google.android.libraries.inputmethod.widgets.SoftKeyboardView>\n'
            )
        stage_xml("layout", "gl_studio_body", body_xml)

        if upper_row_style:
            row_upper_xml = f'<?xml version="1.0" encoding="utf-8"?>\n<LinearLayout style="@style/{upper_row_style}"/>\n'
        else:
            row_upper_xml = (
                '<?xml version="1.0" encoding="utf-8"?>\n'
                '<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"\n'
                '    android:layout_width="match_parent"\n'
                '    android:layout_height="0dp"\n'
                '    android:layout_weight="1"\n'
                '    android:orientation="horizontal"/>\n'
            )
        stage_xml("layout", "gl_studio_row_upper", row_upper_xml)

        if bottom_row_style:
            row_bottom_xml = (
                '<?xml version="1.0" encoding="utf-8"?>\n'
                '<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"\n'
                '    android:baselineAligned="false"\n'
                f'    style="@style/{bottom_row_style}"/>\n'
            )
        else:
            row_bottom_xml = (
                '<?xml version="1.0" encoding="utf-8"?>\n'
                '<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"\n'
                '    android:baselineAligned="false"\n'
                '    android:layout_width="match_parent"\n'
                '    android:layout_height="0dp"\n'
                '    android:layout_weight="1"\n'
                '    android:orientation="horizontal"/>\n'
            )
        stage_xml("layout", "gl_studio_row_bottom", row_bottom_xml)

        role_style_map = {
            "char": tokens.get("char_popup_style") or tokens.get("qwerty_key_style"),
            "dark": tokens.get("dark_key_style"),
            "bottom_key": tokens.get("bottom_key_style") or tokens.get("char_popup_style"),
            "bottom_dark": tokens.get("bottom_dark_style") or tokens.get("dark_key_style"),
            "bottom_pill": tokens.get("bottom_pill_style") or tokens.get("bottom_dark_style") or tokens.get("dark_key_style"),
            "bottom_popup": tokens.get("bottom_popup_style") or tokens.get("char_popup_style"),
            "bottom_space": tokens.get("bottom_space_style") or tokens.get("bottom_key_style"),
            "bottom_action": tokens.get("bottom_action_style") or tokens.get("dark_key_style"),
        }
        role_layout_refs: Dict[str, str] = {}
        for role_name, st_name in role_style_map.items():
            lay_stem = f"gl_studio_key_{role_name}"
            if st_name:
                kxml = (
                    '<?xml version="1.0" encoding="utf-8"?>\n'
                    '<com.google.android.libraries.inputmethod.widgets.SoftKeyView\n'
                    '    xmlns:android="http://schemas.android.com/apk/res/android"\n'
                    f'    style="@style/{st_name}"/>\n'
                )
            else:
                kxml = (
                    '<?xml version="1.0" encoding="utf-8"?>\n'
                    '<com.google.android.libraries.inputmethod.widgets.SoftKeyView\n'
                    '    xmlns:android="http://schemas.android.com/apk/res/android"\n'
                    '    android:layout_width="0dp"\n'
                    '    android:layout_height="match_parent"\n'
                    '    android:layout_weight="1"/>\n'
                )
            stage_xml("layout", lay_stem, kxml)
            role_layout_refs[role_name] = f"@layout/{lay_stem}"

        # 4. Base keyboard XML carrying sentinel @attr/ templates for StudioRuntimeCompiler
        func_icon_id = tokens.get("func_icon_id") or "@id/gl_softkey_icon"
        func_icon_lay = tokens.get("func_icon_layout") or "@layout/gl_softkey_standard"
        qwerty_lbl_id = tokens.get("qwerty_label_id") or "@id/gl_softkey_label"
        qwerty_lbl_lay = tokens.get("qwerty_label_layout") or "@layout/gl_softkey_standard"
        icon_alpha = tokens.get("icon_alpha_ref")
        globe_ico = tokens.get("globe_icon_ref") or "@drawable/gl_ic_globe"
        rect_pop = tokens.get("rect_popup_ref") or slots.get("rect_popup_ref")

        sh_off = tokens.get("shift_off") or {"layout": func_icon_lay, "icon": "@drawable/gl_ic_shift", "alpha": icon_alpha}
        sh_on = tokens.get("shift_on") or sh_off
        sh_caps = tokens.get("shift_caps") or sh_on

        def _alpha_attr(val: Optional[str]) -> str:
            return f' alpha="{_escape_xml_text(val)}"' if val else ""

        rect_pop_attr = f' popup_layout="{_escape_xml_text(rect_pop)}"' if rect_pop else ""
        kb_lines = [
            '<?xml version="1.0" encoding="utf-8"?>',
            '<framework>',
            '  <keyboard class="com.custom.gboard.CustomStudioPrimeKeyboard"',
            '            initial_states="LOCK_KEYBOARD"',
            '            session_states="CAPS_LOCK">',
            '    <view type="body" layout="@layout/gl_studio_body" scalable="true" direction="locale">',
            '      <softkeys>',
            '        <softkey_list splitter=",">',
            f'          <softkey id="@id/gl_studio_tpl_sk_shift_off" layout="{_escape_xml_text(sh_off.get("layout") or func_icon_lay)}"{_alpha_attr(sh_off.get("alpha"))} multi_touch="true">',
            '            <action type="PRESS" keycode="SHIFT_LEFT" action_on_down="true"/>',
            '            <action type="DOWN" keycode="SHIFT_DOWN"/>',
            '            <action type="UP" keycode="SHIFT_UP"/>',
            '            <action type="LONG_PRESS" keycode="CAPS_LOCK" action_on_down="true"/>',
            '            <action type="DOUBLE_TAP" keycode="CAPS_LOCK" action_on_down="true"/>',
            f'            <icon location="{_escape_xml_text(func_icon_id)}" value="{_escape_xml_text(sh_off.get("icon") or "@drawable/gl_ic_shift")}"/>',
            '          </softkey>',
            f'          <softkey id="@id/gl_studio_tpl_sk_shift_on" layout="{_escape_xml_text(sh_on.get("layout") or func_icon_lay)}"{_alpha_attr(sh_on.get("alpha"))} multi_touch="true">',
            '            <action type="PRESS" keycode="SHIFT_LEFT" action_on_down="true"/>',
            '            <action type="DOWN" keycode="SHIFT_DOWN"/>',
            '            <action type="UP" keycode="SHIFT_UP"/>',
            '            <action type="LONG_PRESS" keycode="CAPS_LOCK" action_on_down="true"/>',
            '            <action type="DOUBLE_TAP" keycode="CAPS_LOCK" action_on_down="true"/>',
            f'            <icon location="{_escape_xml_text(func_icon_id)}" value="{_escape_xml_text(sh_on.get("icon") or "@drawable/gl_ic_shift")}"/>',
            '          </softkey>',
            f'          <softkey id="@id/gl_studio_tpl_sk_shift_caps" layout="{_escape_xml_text(sh_caps.get("layout") or func_icon_lay)}"{_alpha_attr(sh_caps.get("alpha"))} multi_touch="true">',
            '            <action type="PRESS" keycode="CAPS_LOCK"/>',
            '            <action type="DOWN" keycode="SHIFT_DOWN"/>',
            '            <action type="UP" keycode="SHIFT_UP"/>',
            '            <action type="LONG_PRESS" keycode="CAPS_LOCK" action_on_down="true"/>',
            '            <action type="DOUBLE_TAP" keycode="CAPS_LOCK" action_on_down="true"/>',
            f'            <icon location="{_escape_xml_text(func_icon_id)}" value="{_escape_xml_text(sh_caps.get("icon") or "@drawable/gl_ic_shift")}"/>',
            '          </softkey>',
            f'          <softkey id="@id/gl_studio_tpl_sk_globe" layout="{_escape_xml_text(func_icon_lay)}"{_alpha_attr(icon_alpha)} disable_lift_to_tap="true">',
            '            <action type="PRESS" keycode="SWITCH_TO_NEXT_LANGUAGE" data="globe" play_media_effect_on_release="false"/>',
            '            <action type="LONG_PRESS" keycode="SHOW_SYSTEM_IME_PICKER" data="globe" action_on_down="true"/>',
            f'            <icon location="{_escape_xml_text(func_icon_id)}" value="{_escape_xml_text(globe_ico)}"/>',
            '          </softkey>',
            f'          <softkey id="@id/gl_studio_tpl_sk_rect_lp" layout="{_escape_xml_text(qwerty_lbl_lay)}" popup_timing="ON_TOUCH">',
            '            <action type="PRESS" keycode="PLAIN_TEXT" intention="COMMIT" data="a" popup_label="a"/>',
            f'            <action type="LONG_PRESS" keycode="PLAIN_TEXT" intention="COMMIT" data="1" popup_label="1"{rect_pop_attr}/>',
            f'            <label location="{_escape_xml_text(qwerty_lbl_id)}" value="a"/>',
            '          </softkey>',
            '        </softkey_list>',
            '      </softkeys>',
        ]
        if tokens.get("action_softkeys_xml") and tokens.get("enter_default_key_id"):
            kb_lines.append(f'      <softkeys href="@xml/{_escape_xml_text(tokens["action_softkeys_xml"])}"/>')
        kb_lines.append('      <key_mapping>')
        if tokens.get("action_softkeys_xml") and tokens.get("enter_default_key_id"):
            kb_lines.append(f'        <mapping view_id="@id/gl_studio_tpl_enter" key_id="{_escape_xml_text(tokens["enter_default_key_id"])}"/>')
        kb_lines.append('        <mapping view_id="@id/gl_studio_tpl_shift" key_id="@id/gl_studio_tpl_sk_shift_off"/>')
        kb_lines.append('        <mapping view_id="@id/gl_studio_tpl_globe" key_id="@id/gl_studio_tpl_sk_globe"/>')
        kb_lines.append('        <mapping view_id="@id/gl_studio_tpl_rect_lp" key_id="@id/gl_studio_tpl_sk_rect_lp"/>')
        kb_lines.append('      </key_mapping>')
        kb_lines.append('      <key_mapping state="SHIFT,CAPS">')
        kb_lines.append('        <mapping view_id="@id/gl_studio_tpl_shift" key_id="@id/gl_studio_tpl_sk_shift_on"/>')
        kb_lines.append('      </key_mapping>')
        kb_lines.append('      <key_mapping state="SHIFT_LOCK,CAPS_LOCK">')
        kb_lines.append('        <mapping view_id="@id/gl_studio_tpl_shift" key_id="@id/gl_studio_tpl_sk_shift_caps"/>')
        kb_lines.append('      </key_mapping>')
        if tokens.get("action_softkeys_xml") and tokens.get("action_state_mappings"):
            for st_str, act_kid in tokens["action_state_mappings"]:
                kb_lines.append(f'      <key_mapping state="{_escape_xml_text(st_str)}">')
                kb_lines.append(f'        <mapping view_id="@id/gl_studio_tpl_enter" key_id="{_escape_xml_text(act_kid)}"/>')
                kb_lines.append('      </key_mapping>')
        kb_lines.extend([
            '    </view>',
            '    <view id="@id/gl_studio_view_a" type="body" layout="@layout/gl_studio_body" scalable="true" direction="locale"/>',
            '    <view id="@id/gl_studio_view_b" type="body" layout="@layout/gl_studio_body" scalable="true" direction="locale"/>',
            '  </keyboard>',
            '</framework>',
        ])
        stage_xml("xml", "keyboard_studio_base", "\n".join(kb_lines) + "\n")

        # 4b. Japanese Mozc Studio base & MotionLayoutWorkaround body layout
        ja_b = tokens.get("ja_base") or {}
        has_ja_base = bool(ja_b.get("motion_scene") and ja_b.get("cand_layout") and ja_b.get("header_layout"))
        if has_ja_base:
            ja_skv_st = ja_b.get("skv_style") or (f"@style/{tokens['body_view_style']}" if tokens.get("body_view_style") else "")
            ja_skv_attr = f' style="{_escape_xml_text(ja_skv_st)}"' if ja_skv_st else ""
            ja_m_id = ja_b.get("motion_id") or "@+id/gl_studio_ja_motion"
            ja_m_st = f' style="{_escape_xml_text(ja_b["motion_style"])}"' if ja_b.get("motion_style") else ""
            ja_desc_rid = int(ja_b.get("motion_scene_attr_rid") or 0)
            ja_desc_attr = f"app:attr_0x{ja_desc_rid:08x}" if ja_desc_rid else "app:layoutDescription"
            ja_ia_attr = (
                f'style="@style/{_escape_xml_text(rows_outer_style)}"'
                if rows_outer_style
                else 'android:layout_width="match_parent" android:layout_height="wrap_content" android:orientation="vertical"'
            )
            ja_body_xml = (
                '<?xml version="1.0" encoding="utf-8"?>\n'
                '<com.google.android.libraries.inputmethod.widgets.SoftKeyboardView\n'
                '    xmlns:android="http://schemas.android.com/apk/res/android"\n'
                '    xmlns:app="http://schemas.android.com/apk/res-auto"\n'
                f'   {ja_skv_attr}>\n'
                '  <com.google.android.apps.inputmethod.libs.japanese.keyboard.widget.MotionLayoutWorkaround\n'
                f'      android:id="{_escape_xml_text(ja_m_id)}"\n'
                f'      {ja_desc_attr}="{_escape_xml_text(ja_b["motion_scene"])}"\n'
                f'     {ja_m_st}>\n'
                f'    <include layout="{_escape_xml_text(ja_b["cand_layout"])}"/>\n'
                f'    <LinearLayout android:id="@id/input_area" {ja_ia_attr}/>\n'
                '  </com.google.android.apps.inputmethod.libs.japanese.keyboard.widget.MotionLayoutWorkaround>\n'
                '</com.google.android.libraries.inputmethod.widgets.SoftKeyboardView>\n'
            )
            stage_xml("layout", "gl_studio_ja_body", ja_body_xml)

            ja_pop_attr = f' popup="{_escape_xml_text(ja_b["popup_attr"])}"' if ja_b.get("popup_attr") else ""
            ja_kb_lines = [
                '<?xml version="1.0" encoding="utf-8"?>',
                '<framework>',
                f'  <keyboard class="com.custom.gboard.CustomStudioJapanesePrimeKeyboard"{ja_pop_attr}>',
                f'    <view type="header" layout="{_escape_xml_text(ja_b["header_layout"])}" scalable="false" direction="locale">',
            ]
            if ja_b.get("header_softkeys"):
                ja_kb_lines.append(f'      <softkeys href="{_escape_xml_text(ja_b["header_softkeys"])}"/>')
            if ja_b.get("header_mapping"):
                ja_kb_lines.append(f'      <include href="{_escape_xml_text(ja_b["header_mapping"])}"/>')
            ja_kb_lines.extend([
                '    </view>',
                '    <view type="body" layout="@layout/gl_studio_ja_body" scalable="true" direction="locale">',
            ])
            if ja_b.get("body_handlers"):
                ja_kb_lines.append(f'      <include href="{_escape_xml_text(ja_b["body_handlers"])}"/>')
            # Reuse the exact Studio templates & key_mapping tail from kb_lines starting at <softkeys>
            sk_start = next((i for i, l in enumerate(kb_lines) if l.strip() == "<softkeys>"), 5)
            for l in kb_lines[sk_start:]:
                if '@id/gl_studio_view_a' in l:
                    ja_kb_lines.append('    <view id="@id/gl_studio_view_a" type="body" layout="@layout/gl_studio_ja_body" scalable="true" direction="locale"/>')
                elif '@id/gl_studio_view_b' in l:
                    ja_kb_lines.append('    <view id="@id/gl_studio_view_b" type="body" layout="@layout/gl_studio_ja_body" scalable="true" direction="locale"/>')
                else:
                    ja_kb_lines.append(l)
            stage_xml("xml", "keyboard_studio_ja_base", "\n".join(ja_kb_lines) + "\n")

        # 5. App shortcut XML for long-press Launcher icon
        new_strings["gl_studio_shortcut_short"] = "Layout Studio"
        new_strings["gl_studio_shortcut_long"] = "Open Gboard Studio"
        shortcut_xml = (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<shortcuts xmlns:android="http://schemas.android.com/apk/res/android">\n'
            '  <shortcut\n'
            '      android:shortcutId="open_layout_studio"\n'
            '      android:enabled="true"\n'
            '      android:icon="@mipmap/ic_app"\n'
            '      android:shortcutShortLabel="@string/gl_studio_shortcut_short"\n'
            '      android:shortcutLongLabel="@string/gl_studio_shortcut_long">\n'
            '    <intent\n'
            '        android:action="android.intent.action.VIEW"\n'
            f'        android:targetPackage="{_escape_xml_text(final_pkg)}"\n'
            '        android:targetClass="com.custom.gboard.ui.LayoutStudioActivity"/>\n'
            '  </shortcut>\n'
            '</shortcuts>\n'
        )
        stage_xml("xml", "gl_studio_shortcuts", shortcut_xml)

        # 6. Register single unlimited Gboard Studio host subtype in English IME XMLs
        svar = "gl_studio_prime"
        en_ime_paths = list(slots.get("en_ime_paths") or [])
        if not en_ime_paths:
            for _, zp in reader.rid_to_zip_path.items():
                if zp.startswith("res/xml/") and "/ime_english_" in zp:
                    en_ime_paths.append(zp)

        skey = "gl_studio_slot_label_1"
        new_strings[skey] = "Gboard Studio"

        if mode == "swap" and not has_user_layouts and qwerty_group_ref and en_ime_paths:
            swap_xml = self._build_keyboard_group_xml(
                variant="qwerty",
                variant_label=f"@string/{skey}",
                base_prime_stem=base_prime_stem,
                custom_kb_stem="keyboard_studio_base",
                non_prime_stem=non_prime_stem,
                a11y_stem=a11y_stem,
            )
            for ip in en_ime_paths:
                ir, im, ifmt = staged_axmls[ip] if ip in staged_axmls else reader.decode_axml_with_meta(ip)
                replaced = False
                for par in ir.iter():
                    children = list(par)
                    for ch_i, ch in enumerate(children):
                        if ch.tag == "include" and reader.normalize_id(ch.get("href")) == qwerty_group_ref:
                            par.remove(ch)
                            par.insert(ch_i, ET.fromstring(swap_xml))
                            replaced = True
                            break
                    if replaced:
                        break
                if replaced:
                    staged_axmls[ip] = (ir, im, ifmt)
                    print(f"  ✓ Swapped primary QWERTY in {ip} -> Gboard Studio (unlimited runtime profiles)")
        else:
            group_str = self._build_keyboard_group_xml(
                variant=svar,
                variant_label=f"@string/{skey}",
                base_prime_stem=base_prime_stem,
                custom_kb_stem="keyboard_studio_base",
                non_prime_stem=non_prime_stem,
                a11y_stem=a11y_stem,
            )
            for ip in en_ime_paths:
                ir, im, ifmt = staged_axmls[ip] if ip in staged_axmls else reader.decode_axml_with_meta(ip)
                ime_node = ir if ir.tag == "ime" else ir.find("ime")
                if ime_node is None:
                    continue
                done_sub = False
                children = list(ime_node)
                for ch_i, ch in enumerate(children):
                    if (ch.tag in ("keyboard_group", "include")) and ch.get("variant") == svar:
                        ime_node.remove(ch)
                        ime_node.insert(ch_i, ET.fromstring(group_str))
                        done_sub = True
                        break
                if not done_sub and qwerty_group_ref:
                    for ch_i, ch in enumerate(children):
                        if ch.tag == "include" and reader.normalize_id(ch.get("href")) == qwerty_group_ref:
                            ins_i = ch_i + 1
                            while ins_i < len(children) and children[ins_i].tag == "keyboard_group":
                                ins_i += 1
                            ime_node.insert(ins_i, ET.fromstring(group_str))
                            done_sub = True
                            break
                if not done_sub:
                    ev_i = next((ci for ci, ch in enumerate(children) if ch.tag == "extra_values"), len(children))
                    ime_node.insert(ev_i, ET.fromstring(group_str))
                staged_axmls[ip] = (ir, im, ifmt)
                print(f"  ✓ Registered Gboard Studio host '{svar}' in {ip} (unlimited layouts)")

        # 7. Assets: theme_tokens.json, stock_index.json, and starter/user presets
        sp_icons = dict(tokens.get("special_icons") or {})
        ui_icons = dict(tokens.get("ui_icons") or {})
        act_icons = dict(tokens.get("action_icons") or {})
        studio_tokens_json = {
            "studio_mode": "unlimited",
            "studio_slots": 0,
            "key_id_names": [f"gl_studio_key_{i}" for i in range(200)],
            "default_body_view_id": 0x7f0b0213,
            "view_a_id": "@id/gl_studio_view_a",
            "view_b_id": "@id/gl_studio_view_b",
            "body_layout": "@layout/gl_studio_body",
            "ja_base_xml": "@xml/keyboard_studio_ja_base" if has_ja_base else "",
            "ja_body_layout": "@layout/gl_studio_ja_body" if has_ja_base else "",
            "flick_popup_cross_layout": tokens.get("flick_popup_cross_layout") or "",
            "flick_popup_label_layout": tokens.get("flick_popup_label_layout") or "",
            "flick_popup_slideup_layout": tokens.get("flick_popup_slideup_layout") or "",
            "row_upper_layout": "@layout/gl_studio_row_upper",
            "row_bottom_layout": "@layout/gl_studio_row_bottom",
            "base_prime_xml": f"@xml/{base_prime_stem}",
            "role_key_layouts": role_layout_refs,
            "input_area_id": "@id/input_area",
            "qwerty_label_layout": qwerty_lbl_lay,
            "dynamic_label_layout": tokens.get("dynamic_label_layout") or "",
            "func_label_layout": tokens.get("func_label_layout") or qwerty_lbl_lay,
            "func_icon_layout": func_icon_lay,
            "space_layout": tokens.get("space_layout") or "@layout/gl_softkey_standard",
            "qwerty_label_id": qwerty_lbl_id,
            "dynamic_label_id": tokens.get("dynamic_label_id") or qwerty_lbl_id,
            "func_label_id": tokens.get("func_label_id") or qwerty_lbl_id,
            "func_icon_id": func_icon_id,
            "space_label_id": tokens.get("space_label_id") or qwerty_lbl_id,
            "tpl_enter_id": "@id/gl_studio_tpl_enter",
            "tpl_shift_id": "@id/gl_studio_tpl_shift",
            "tpl_globe_id": "@id/gl_studio_tpl_globe",
            "tpl_rect_lp_id": "@id/gl_studio_tpl_rect_lp",
            "tpl_icon_alpha_id": "@id/gl_studio_tpl_alpha",
            "icon_alpha_value": int(tokens.get("icon_alpha_value") or 179),
            "del_icon_ref": tokens.get("del_icon_ref") or "@drawable/gl_ic_backspace",
            "rect_popup_layout": rect_pop or "",
            "special_icons": sp_icons,
            "ui_icons": ui_icons,
            "action_icons": act_icons,
            "daynight_theme_id": int(tokens.get("daynight_theme_id") or 0),
            "daynight_theme": tokens.get("daynight_theme") or "",
            "ui_attrs": dict(tokens.get("ui_attrs") or {}),
            "kb_attrs": dict(tokens.get("kb_attrs") or {}),
            "ui_layouts": dict(tokens.get("ui_layouts") or {}),
            "ui_drawables": dict(tokens.get("ui_drawables") or {}),
            "dynamic_layouts": list(tokens.get("dynamic_layouts") or []),
        }
        modified_raw["assets/gl_studio/theme_tokens.json"] = (
            json.dumps(studio_tokens_json, indent=2, ensure_ascii=False).encode("utf-8"),
            True,
        )

        runtime_tokens: Dict[str, Any] = {}
        base_prime_ref_val = slots.get("base_prime_ref") or f"@xml/{base_prime_stem}"
        base_prime_rid = reader._parse_res_id_token(base_prime_ref_val) or 0
        if base_prime_rid > 0:
            runtime_tokens["base_prime_xml_id"] = int(base_prime_rid)
        if base_prime_ref_val:
            runtime_tokens["base_prime_xml_ref"] = base_prime_ref_val

        popup_rect_attr_id = int(slots.get("popup_rect_attr_id") or 0)
        if popup_rect_attr_id > 0:
            runtime_tokens["popup_rect_attr_id"] = popup_rect_attr_id
        popup_bubble_attr_id = int(slots.get("popup_bubble_attr_id") or 0)
        if popup_bubble_attr_id > 0:
            runtime_tokens["popup_bubble_attr_id"] = popup_bubble_attr_id

        input_area_rid = int(reader.name_to_rid.get(("id", "input_area"), 0) or 0)
        if input_area_rid > 0:
            runtime_tokens["input_area_id"] = input_area_rid

        softkey_label_rid = int(reader._parse_res_id_token(tokens.get("qwerty_label_id") or "") or 0)
        if softkey_label_rid > 0:
            runtime_tokens["softkey_label_id"] = softkey_label_rid

        default_keytop_layout_rid = int(reader._parse_res_id_token(tokens.get("qwerty_label_layout") or "") or 0)
        if default_keytop_layout_rid > 0:
            runtime_tokens["default_keytop_layout_id"] = default_keytop_layout_rid

        ja_alphabet_icon_rid = int(self._discover_ja_alphabet_icon_id_fast(reader) or 0)
        if ja_alphabet_icon_rid > 0:
            runtime_tokens["ja_alphabet_icon_id"] = ja_alphabet_icon_rid

        modified_raw["assets/gl_studio/runtime_tokens.json"] = (
            json.dumps(runtime_tokens, indent=2, ensure_ascii=False).encode("utf-8"),
            True,
        )

        # Stage only missing fallback assets from SELF_CONTAINED_ASSETS that are actually referenced
        ref_blobs = [ET.tostring(el, encoding="unicode") for el, _, _ in staged_axmls.values()]
        ref_blobs.append(json.dumps(studio_tokens_json, ensure_ascii=False))
        combined_refs = "\n".join(ref_blobs)
        for rel_path, content in SELF_CONTAINED_ASSETS.items():
            parts = Path(rel_path).parts
            if len(parts) == 3 and parts[0] == "res" and parts[1] in ("drawable", "layout"):
                rtype = parts[1]
                stem = Path(parts[2]).stem
                if f"@{rtype}/{stem}" not in combined_refs:
                    continue
                key = (rtype, stem, rel_path)
                if key not in seen_file_res and (rtype, stem) not in reader.name_to_rid:
                    seen_file_res.add(key)
                    new_file_res.setdefault(rtype, []).append((stem, rel_path))
                    staged_axmls[rel_path] = (ET.fromstring(content), None, None)

        def _resolve_xml_ref_to_rid(ref: str) -> Tuple[str, int]:
            if not ref:
                return "", 0
            clean = ref[5:] if ref.startswith("@xml/") else ref
            if clean.startswith("APKTOOL_DUMMYVAL_0x"):
                try:
                    return clean, int(clean[len("APKTOOL_DUMMYVAL_0x"):], 16)
                except ValueError:
                    return clean, 0
            if clean.startswith("0x"):
                try:
                    return clean, int(clean[2:], 16)
                except ValueError:
                    return clean, 0
            return clean, reader.name_to_rid.get(("xml", clean), 0)

        stock_entries: List[Dict[str, Any]] = []
        try:
            extractor = GboardLayoutExtractor(reader)
            catalog = extractor.discover_layouts()
            seen_stock: Set[Tuple[str, str, str, Tuple[int, ...]]] = set()
            for item in catalog:
                kbs = item.get("keyboards") or {}
                lang = item.get("language") or ""
                var = item.get("variant") or ""
                vlabel = item.get("variant_label") or var
                meta_extra: Dict[str, str] = {}
                for mk in ("dynamic_layout", "keyevent_interpreter", "pk_language_tag", "pk_layout_type"):
                    mv = (item.get(mk) or "").strip()
                    if mv:
                        meta_extra[mk] = mv
                for kb_type in ("prime", "symbol", "digit"):
                    kb_info = kbs.get(kb_type)
                    if not kb_info:
                        continue
                    def_name, def_rid = _resolve_xml_ref_to_rid(kb_info.get("def") or "")
                    chain_ids: List[int] = []
                    if def_rid:
                        chain_ids.append(def_rid)
                    merge_names: List[str] = []
                    for m_ref in (kb_info.get("merges") or ()):
                        mn, mrid = _resolve_xml_ref_to_rid(m_ref)
                        if mrid:
                            chain_ids.append(mrid)
                            merge_names.append(mn)
                    if not chain_ids:
                        continue
                    dedup_k = (kb_type, lang, var, tuple(chain_ids))
                    if dedup_k in seen_stock:
                        continue
                    seen_stock.add(dedup_k)
                    type_tag = "" if kb_type == "prime" else f" [{kb_type}]"
                    entry: Dict[str, Any] = {
                        "label": f"{vlabel}{type_tag} ({lang})",
                        "variant": var,
                        "language": lang,
                        "kb_type": kb_type,
                        "kb_xml": merge_names[-1] if merge_names else def_name,
                        "kb_xml_id": chain_ids[-1],
                        "xml_ids": chain_ids,
                    }
                    entry.update(meta_extra)
                    stock_entries.append(entry)
        except Exception as e:
            print(f"  [!] Stock index discovery warning: {e}")

        modified_raw["assets/gl_studio/stock_index.json"] = (
            json.dumps({"layouts": stock_entries}, indent=2, ensure_ascii=False).encode("utf-8"),
            True,
        )

        # Bundle decoded dynamic_layout data (PUA defaults/rules, regex rules, samples) for StockLayoutImporter
        dyn_layouts_map: Dict[str, Any] = {}
        try:
            dyn_ids: Set[str] = set(tokens.get("dynamic_layouts") or [])
            for se in stock_entries:
                dl = (se.get("dynamic_layout") or "").strip()
                if dl:
                    dyn_ids.add(dl)
            for did in sorted(dyn_ids):
                ddata = reader.load_dynamic_layout_data(did, include_pua_rules=True)
                if ddata:
                    dyn_layouts_map[did] = ddata
        except Exception as e:
            print(f"  [!] Dynamic layouts bundle warning: {e}")
        modified_raw["assets/gl_studio/dynamic_layouts_data.json"] = (
            json.dumps(dyn_layouts_map, ensure_ascii=False, separators=(",", ":")).encode("utf-8"),
            True,
        )

        # Starter + optional user preset JSONs
        preset_map: Dict[str, Dict[str, Any]] = {}
        for tmpl_name in ("full_feature_qwerty", "programmer_colemak", "compact_numpad"):
            t_spec = dict(get_builtin_template(tmpl_name))
            t_spec["studio_id"] = tmpl_name
            t_spec["keyboard_class"] = "com.custom.gboard.CustomStudioPrimeKeyboard"
            preset_map[f"{tmpl_name}.json"] = t_spec
        tool_root = Path(__file__).resolve().parent
        ex_dyn = tool_root / "layouts" / "examples" / "ex_dynamic.json"
        if ex_dyn.is_file():
            try:
                dyn_d = json.loads(ex_dyn.read_text(encoding="utf-8"))
                dyn_d["studio_id"] = "dynamic_showcase"
                dyn_d["keyboard_class"] = "com.custom.gboard.CustomStudioPrimeKeyboard"
                preset_map["dynamic_showcase.json"] = dyn_d
            except Exception:
                pass
        for pjson in preset_jsons:
            try:
                ud = json.loads(Path(pjson).read_text(encoding="utf-8"))
                ud["studio_id"] = ud.get("studio_id") or ud.get("variant") or Path(pjson).stem
                raw_kc = str(ud.get("keyboard_class") or "")
                if "JapanesePrimeKeyboard" in raw_kc:
                    ud["keyboard_class"] = "com.custom.gboard.CustomStudioJapanesePrimeKeyboard"
                elif "NumberMode" in raw_kc:
                    ud["keyboard_class"] = "com.custom.gboard.CustomStudioNumberModePrimeKeyboard"
                else:
                    ud["keyboard_class"] = "com.custom.gboard.CustomStudioPrimeKeyboard"
                preset_map[f"{Path(pjson).stem}.json"] = ud
            except Exception:
                pass
        for pfname, pdata in preset_map.items():
            modified_raw[f"assets/gl_studio/presets/{pfname}"] = (
                json.dumps(pdata, indent=2, ensure_ascii=False).encode("utf-8"),
                True,
            )
        print(f"  ✓ Bundled Studio assets ({len(stock_entries)} stock layouts indexed, {len(dyn_layouts_map)} dynamic rulesets, {len(preset_map)} presets)")

    def run_fast(
        self,
        layout_dir: Union[Path, Sequence[Path]],
        mode: str = "swap",
        rename_package: Optional[str] = None,
        studio: bool = False,
        studio_slots: int = 1,
        studio_presets: Optional[Sequence[Path]] = None,
    ) -> None:
        """
        Direct APK patching path without Apktool or aapt2.
        Reads the .apk/.apks in memory, patches DEX, XML, and resources.arsc directly,
        then aligns and signs the output APK.
        """
        layout_dirs: List[Path] = [Path(layout_dir)] if isinstance(layout_dir, (str, Path)) else [Path(p) for p in layout_dir]
        if not layout_dirs and not studio:
            raise ValueError("No layout directories provided to patch.")
        if mode == "swap" and len(layout_dirs) > 1:
            raise ValueError("--mode swap only supports a single layout; use --mode add for multiple layouts.")
        t_start = time.perf_counter()
        self.work_dir.mkdir(parents=True, exist_ok=True)
        fw_info = _load_android_framework_info()

        src_bufs: List[bytes] = []
        zip_entries: Dict[str, Tuple[memoryview, zipfile.ZipInfo, int]] = {}
        reader_virtual: Dict[str, Tuple[memoryview, int, int, int]] = {}
        base_arsc: Optional[bytes] = None

        def _load_apk_bytes(raw_apk_bytes: bytes, only_prefixes: Optional[Tuple[str, ...]] = None, is_base: bool = False) -> Optional[bytes]:
            src_bufs.append(raw_apk_bytes)
            mv = memoryview(raw_apk_bytes)
            arsc_chunk: Optional[bytes] = None
            with zipfile.ZipFile(io.BytesIO(raw_apk_bytes), "r") as zf:
                for zi in zf.infolist():
                    fn = zi.filename
                    if only_prefixes and not fn.startswith(only_prefixes) and fn != "resources.arsc":
                        continue
                    if fn == "resources.arsc":
                        arsc_chunk = zf.read(fn)
                        continue
                    if fn in zip_entries and not is_base:
                        continue
                    hoff = zi.header_offset
                    if mv[hoff : hoff + 4] == b"PK\x03\x04":
                        lfn, lex = _UNPACK_HH(mv, hoff + 26)
                        dstart = hoff + 30 + lfn + lex
                        zip_entries[fn] = (mv, zi, dstart)
                        reader_virtual[fn] = (mv, zi.compress_type, dstart, zi.compress_size)
            return arsc_chunk

        is_bundle = self.apk_input.suffix == ".apks" or (not self.apk_input.name.endswith(".apk") and zipfile.is_zipfile(self.apk_input) and ApkResourceReader._looks_like_apks(str(self.apk_input)))
        if is_bundle:
            print(f"[*] Split bundle detected: {self.apk_input.name}")
            with zipfile.ZipFile(self.apk_input, "r") as bundle:
                if "base.apk" not in bundle.namelist():
                    raise FileNotFoundError("base.apk not found inside .apks bundle!")
                split_names = [n for n in bundle.namelist() if n.endswith(".apk") and n != "base.apk"]
                print("  -> Loading base.apk + splits in memory...")
                base_arsc = _load_apk_bytes(bundle.read("base.apk"), is_base=True)
                for sn in split_names:
                    before_cnt = len(zip_entries)
                    sp_arsc = _load_apk_bytes(bundle.read(sn), only_prefixes=("res/", "lib/", "assets/"), is_base=False)
                    if base_arsc is not None and sp_arsc is not None:
                        base_arsc = self._merge_resources_arsc(base_arsc, sp_arsc)
                    print(f"  ✓ Merged {len(zip_entries) - before_cnt} density/config assets + ARSC entries from {sn}")
        else:
            raw_apk = self.apk_input.read_bytes()
            base_arsc = _load_apk_bytes(raw_apk, is_base=True)

        if base_arsc is None:
            raise FileNotFoundError("resources.arsc not found inside APK!")

        reader = ApkResourceReader(str(self.apk_input), preloaded_virtual_entries=reader_virtual, preloaded_arsc_bytes=base_arsc)
        try:
            # Warm binary res/{xml,layout} bytes cache concurrently once so all discoverers/scans avoid re-decompressing
            preload_targets = [
                p for rid, p in reader.rid_to_zip_path.items()
                if reader.rid_to_type.get(rid) in ("xml", "layout") and p.endswith(".xml")
            ]
            def _preload_one(zp: str) -> Tuple[str, bytes]:
                mv, ctype, dstart, csize = reader_virtual[zp]
                cdata = mv[dstart : dstart + csize]
                return zp, (zlib.decompress(cdata, -15) if ctype == 8 else bytes(cdata))

            with ThreadPoolExecutor(max_workers=self._workers) as ex:
                for zp, rb in ex.map(_preload_one, preload_targets, chunksize=64):
                    if reader._raw_bytes_cache is not None:
                        reader._raw_bytes_cache[zp] = rb

            # 1. Binary DEX patching in parallel across classes*.dex
            print("[*] Patching DEX bytecode...")
            dex_jobs: List[Tuple[str, bytes, bool]] = []
            for fn in sorted(zip_entries):
                if fn.startswith("classes") and fn.endswith(".dex"):
                    mv, zi, dstart = zip_entries[fn]
                    raw_dex = zlib.decompress(mv[dstart : dstart + zi.compress_size], -15) if zi.compress_type == 8 else bytes(mv[dstart : dstart + zi.compress_size])
                    dex_jobs.append((fn, raw_dex, zi.compress_type == 8))

            modified_raw: Dict[str, Tuple[bytes, bool]] = {}
            def _run_dex_job(item: Tuple[str, bytes, bool]):
                fn, raw_dex, is_comp = item
                patched, dlogs, dstats = _patch_dex_bytes_fast(raw_dex, fn, do_sig=True, do_splits=True, rename_package=rename_package)
                return fn, patched, is_comp, dlogs, dstats, (patched is not raw_dex)

            with ThreadPoolExecutor(max_workers=min(self._workers, max(1, len(dex_jobs)))) as ex:
                for fn, patched, is_comp, dlogs, dstats, changed in ex.map(_run_dex_job, dex_jobs):
                    for line in dlogs:
                        print(line)
                    if changed:
                        modified_raw[fn] = (patched, is_comp)
            print("  ✓ DEX binary patching completed.")

            # 2. Manifest & configuration-package in-memory AXML patching
            staged_axmls: Dict[str, Tuple[ET.Element, Optional[Dict[int, Dict[str, Tuple[int, int, int, str]]]], Optional[Dict[int, Dict[str, str]]]]] = {}
            mf_root, mf_meta, mf_fmt = reader.decode_axml_with_meta("AndroidManifest.xml")
            self._patch_manifest_tree(mf_root, rename_package=rename_package)
            staged_axmls["AndroidManifest.xml"] = (mf_root, mf_meta, mf_fmt)
            print("  ✓ Updated AndroidManifest.xml.")

            if rename_package:
                orig_pkg = "com.google.android.inputmethod.latin"
                orig_pkg_b = orig_pkg.encode("ascii")
                for zp in (p for rid, p in reader.rid_to_zip_path.items() if reader.rid_to_type.get(rid) == "xml" and p.endswith(".xml")):
                    rb = reader._read_zip_bytes(zp)
                    if self._axml_raw_contains(rb, b"configuration-package") and self._axml_raw_contains(rb, orig_pkg_b):
                        xroot, xmeta, xfmt = reader.decode_axml_with_meta(rb)
                        ch_cfg = False
                        for el in xroot.iter("configuration-package"):
                            if (el.text or "").strip() == orig_pkg:
                                el.text = rename_package
                                ch_cfg = True
                        if ch_cfg:
                            staged_axmls[zp] = (xroot, xmeta, xfmt)

            # 3. Discover slots & native theme tokens directly from ARSC + binary XMLs
            print("[*] Finding Gboard layout slots and theme styles...")
            styles, tag_to_styles, layout_rid_to_attr = self._styles_data_from_reader(reader, fw_info)
            slots = self._discover_gboard_slots_fast(reader, layout_rid_to_attr)
            if not slots["base_prime_ref"]:
                raise FileNotFoundError("Could not locate base LatinPrimeKeyboard header/candidates XML!")
            base_prime_stem = slots["base_prime_ref"][5:] if slots["base_prime_ref"].startswith("@xml/") else slots["base_prime_ref"]
            qwerty_group_ref = slots["qwerty_group_ref"]
            non_prime_stem = (slots["non_prime_ref"][5:] if slots["non_prime_ref"].startswith("@xml/") else slots["non_prime_ref"]) if slots["non_prime_ref"] else None
            a11y_stem = (slots["a11y_ref"][5:] if slots["a11y_ref"].startswith("@xml/") else slots["a11y_ref"]) if slots["a11y_ref"] else None
            rect_popup_ref = slots["rect_popup_ref"]

            tokens = self._discover_native_theme_tokens_fast(reader, styles, tag_to_styles)
            has_full_theme = not any(not tokens.get(k) for k in ("body_view_style", "char_popup_style", "dark_key_style", "qwerty_label_layout"))

            # 4. Prepare layout XMLs, bundled assets, IME registrations, and method.xml in RAM
            new_file_res: Dict[str, List[Tuple[str, str]]] = {}
            seen_file_res: Set[Tuple[str, str, str]] = set()
            new_strings: Dict[str, str] = {}
            extra_studio_ids: Set[str] = set()

            for cur_dir in layout_dirs:
                all_kb_trees: List[Tuple[str, ET.Element]] = []
                kb_files = [p for p in sorted(cur_dir.glob("keyboard_*.xml")) if not p.name.startswith("keyboard_group_")]
                if not kb_files:
                    raise FileNotFoundError(f"No keyboard_<variant>.xml found in {cur_dir}")
                if mode == "swap" or len(layout_dirs) > 1:
                    kb_files = [kb_files[0]]

                for kf in kb_files:
                    txt = kf.read_text(encoding="utf-8")
                    txt, _ = self._inject_popup_layout_text(
                        txt,
                        rect_popup_ref,
                        flick_cross=tokens.get("flick_popup_cross_layout"),
                        flick_label=tokens.get("flick_popup_label_layout"),
                        flick_slideup=tokens.get("flick_popup_slideup_layout"),
                    )
                    txt, _ = self._sanitize_aapt_literals_text(txt)
                    kroot = ET.fromstring(txt)
                    zpath = f"res/xml/{kf.name}"
                    all_kb_trees.append((zpath, kroot))
                    if ("xml", kf.stem, zpath) not in seen_file_res:
                        seen_file_res.add(("xml", kf.stem, zpath))
                        new_file_res.setdefault("xml", []).append((kf.stem, zpath))
                    print(f"  ✓ Staged KeyboardDef XML: {zpath}")

                body_trees_by_name: Dict[str, Tuple[str, ET.Element]] = {}
                deferred_res_files: List[Tuple[str, Path, ET.Element]] = []
                for sub_dir in ("layout", "drawable"):
                    src_sub = cur_dir / "res" / sub_dir
                    if src_sub.is_dir():
                        for af in sorted(src_sub.glob("*.xml")):
                            atxt = af.read_text(encoding="utf-8")
                            aroot = ET.fromstring(atxt)
                            zpath = f"res/{sub_dir}/{af.name}"
                            if sub_dir == "layout" and af.stem.startswith("gl_keyboard_body_"):
                                body_trees_by_name[af.stem] = (zpath, aroot)
                            deferred_res_files.append((sub_dir, af, aroot))

                assets_dir = cur_dir / "assets"
                if assets_dir.is_dir():
                    for af in sorted(assets_dir.rglob("*")):
                        if af.is_file():
                            rel_zp = af.relative_to(cur_dir).as_posix()
                            modified_raw[rel_zp] = (af.read_bytes(), True)
                            print(f"  ✓ Staged custom APK asset: {rel_zp}")

                if has_full_theme:
                    for zpath, kroot in all_kb_trees:
                        view_roles = self._theme_keyboard_def_tree(kroot, tokens)
                        staged_axmls[zpath] = (kroot, None, None)
                        if view_roles:
                            print(f"  ✓ Themed {Path(zpath).name} (label={tokens['qwerty_label_layout']}, globe={tokens['globe_icon_ref']})")
                            kb_el = kroot.find("keyboard")
                            if kb_el is not None:
                                for v in kb_el.findall("view"):
                                    if v.get("type") == "body":
                                        lay = (v.get("layout") or "").replace("@layout/", "")
                                        if lay.startswith("gl_") and lay in body_trees_by_name:
                                            bzp, broot = body_trees_by_name[lay]
                                            if self._theme_body_layout_tree(broot, view_roles, tokens):
                                                staged_axmls[bzp] = (broot, None, None)
                                                print(f"  ✓ Applied native SoftKeyboardView styling to {Path(bzp).name}")
                else:
                    for zpath, kroot in all_kb_trees:
                        staged_axmls[zpath] = (kroot, None, None)

                used_xml_blob = "\n".join(
                    ET.tostring(kroot, encoding="unicode") for _, kroot in all_kb_trees
                ) + "\n" + "\n".join(
                    ET.tostring(broot, encoding="unicode") for _, (_, broot) in body_trees_by_name.items()
                )
                for sub_dir, af, aroot in deferred_res_files:
                    zpath = f"res/{sub_dir}/{af.name}"
                    is_redundant_gl = has_full_theme and (
                        af.stem.startswith("gl_ic_") or af.stem in ("gl_key_bg", "gl_softkey_standard")
                    ) and f"@{sub_dir}/{af.stem}" not in used_xml_blob
                    if is_redundant_gl:
                        continue
                    if (sub_dir, af.stem, zpath) not in seen_file_res:
                        seen_file_res.add((sub_dir, af.stem, zpath))
                        new_file_res.setdefault(sub_dir, []).append((af.stem, zpath))
                        staged_axmls[zpath] = (aroot, None, None)
                        print(f"  ✓ Staged asset: {zpath}")

                ime_meta = self._detect_ime_metadata_attrs(cur_dir)
                first_kb_stem = kb_files[0].stem
                pref_var = first_kb_stem[len("keyboard_"):] if first_kb_stem.startswith("keyboard_") else first_kb_stem
                target_ime_paths, target_is_non_en = self._resolve_target_ime_xmls_fast(
                    reader, cur_dir, slots["en_ime_paths"], preferred_variant=pref_var
                )
                if mode == "swap":
                    if target_is_non_en:
                        patched_imes = 0
                        for ip in target_ime_paths:
                            ir, im, ifmt = staged_axmls[ip] if ip in staged_axmls else reader.decode_axml_with_meta(ip)
                            ime_node = ir if ir.tag == "ime" else ir.find(".//ime")
                            if ime_node is None:
                                continue
                            group_xml_str, matched_ch = self._build_group_for_target_ime(
                                reader=reader,
                                ime_node=ime_node,
                                variant=pref_var,
                                variant_label=None,
                                base_prime_stem=base_prime_stem,
                                custom_kb_stem=first_kb_stem,
                                non_prime_stem=non_prime_stem,
                                a11y_stem=a11y_stem,
                                ime_meta=ime_meta,
                                is_non_english=True,
                                mode="swap",
                            )
                            if matched_ch is not None:
                                par_children = list(ime_node)
                                ins_idx = par_children.index(matched_ch)
                                ime_node.remove(matched_ch)
                                ime_node.insert(ins_idx, ET.fromstring(group_xml_str))
                                if ime_meta.get("keyevent_interpreter"):
                                    ime_node.set("keyevent_interpreter", ime_meta["keyevent_interpreter"])
                                staged_axmls[ip] = (ir, im, ifmt)
                                patched_imes += 1
                                print(f"  ✓ Swapped native group in {ip} -> {first_kb_stem}")
                        if patched_imes == 0:
                            print(f"  [!] Warning: no matching keyboard_group found to swap in {target_ime_paths}")
                    else:
                        group_xml_str = self._build_keyboard_group_xml(
                            variant="qwerty",
                            variant_label=None,
                            base_prime_stem=base_prime_stem,
                            custom_kb_stem=first_kb_stem,
                            non_prime_stem=non_prime_stem,
                            a11y_stem=a11y_stem,
                            dynamic_layout=ime_meta.get("dynamic_layout"),
                            pk_language_tag=ime_meta.get("pk_language_tag"),
                            pk_layout_type=ime_meta.get("pk_layout_type"),
                        )
                        patched_imes = 0
                        if qwerty_group_ref and slots["en_ime_paths"]:
                            for ip in slots["en_ime_paths"]:
                                ir, im, ifmt = staged_axmls[ip] if ip in staged_axmls else reader.decode_axml_with_meta(ip)
                                replaced = False
                                for par in ir.iter():
                                    children = list(par)
                                    for idx, ch in enumerate(children):
                                        if ch.tag == "include" and reader.normalize_id(ch.get("href")) == qwerty_group_ref:
                                            par.remove(ch)
                                            par.insert(idx, ET.fromstring(group_xml_str))
                                            replaced = True
                                            break
                                    if replaced:
                                        break
                                if replaced:
                                    if ime_meta.get("keyevent_interpreter"):
                                        for ime_n in ([ir] if ir.tag == "ime" else ir.findall(".//ime")):
                                            ime_n.set("keyevent_interpreter", ime_meta["keyevent_interpreter"])
                                    staged_axmls[ip] = (ir, im, ifmt)
                                    patched_imes += 1
                                    print(f"  ✓ Swapped primary QWERTY group in {ip} -> {base_prime_stem} + {first_kb_stem}")
                        if patched_imes == 0 and qwerty_group_ref:
                            qzp = reader.resolve_xml_ref_to_target(qwerty_group_ref)
                            if qzp:
                                qr, qm, qfmt = reader.decode_axml_with_meta(qzp)
                                kbg = qr if qr.tag == "keyboard_group" else qr.find(".//keyboard_group")
                                if kbg is not None:
                                    for kb_n in kbg.findall("keyboard"):
                                        if kb_n.get("type") == "prime":
                                            kb_n.set("def", f"@xml/{base_prime_stem}")
                                            for ch in list(kb_n):
                                                if ch.tag == "merge":
                                                    kb_n.remove(ch)
                                            ET.SubElement(kb_n, "merge", {"def": f"@xml/{first_kb_stem}"})
                                            break
                                    staged_axmls[qzp] = (qr, qm, qfmt)
                                    print(f"  ✓ Swapped shared QWERTY template {qzp}")
                else:
                    sp_path = cur_dir / "method_subtype_snippet.xml"
                    for kf in kb_files:
                        kb_stem = kf.stem
                        variant = kb_stem[len("keyboard_"):] if kb_stem.startswith("keyboard_") else kb_stem
                        display_name = self._resolve_variant_display_name(cur_dir, variant)
                        str_key = re.sub(r"[^a-zA-Z0-9_]", "_", f"gl_variant_{variant}").strip("_") or "gl_custom_label"
                        if str_key[0].isdigit():
                            str_key = f"gl_{str_key}"
                        new_strings[str_key] = display_name
                        label_ref = f"@string/{str_key}"
                        print(f"  ✓ Registered string resource {label_ref} = '{display_name}'")

                        reg_cnt = 0
                        for ip in target_ime_paths:
                            ir, im, ifmt = staged_axmls[ip] if ip in staged_axmls else reader.decode_axml_with_meta(ip)
                            ime_node = ir if ir.tag == "ime" else ir.find("ime")
                            if ime_node is None:
                                continue
                            group_xml_str, _ = self._build_group_for_target_ime(
                                reader=reader,
                                ime_node=ime_node,
                                variant=variant,
                                variant_label=label_ref,
                                base_prime_stem=base_prime_stem,
                                custom_kb_stem=kb_stem,
                                non_prime_stem=non_prime_stem,
                                a11y_stem=a11y_stem,
                                ime_meta=ime_meta,
                                is_non_english=target_is_non_en,
                                mode="add",
                            )
                            done_sub = False
                            children = list(ime_node)
                            for idx, ch in enumerate(children):
                                if ch.tag == "keyboard_group" and ch.get("variant") == variant:
                                    ime_node.remove(ch)
                                    ime_node.insert(idx, ET.fromstring(group_xml_str))
                                    done_sub = True
                                    break
                                if ch.tag == "include" and ch.get("variant") == variant:
                                    ime_node.remove(ch)
                                    ime_node.insert(idx, ET.fromstring(group_xml_str))
                                    done_sub = True
                                    break
                            if not done_sub and (not target_is_non_en) and qwerty_group_ref:
                                for idx, ch in enumerate(children):
                                    if ch.tag == "include" and reader.normalize_id(ch.get("href")) == qwerty_group_ref:
                                        ins_idx = idx + 1
                                        while ins_idx < len(children) and children[ins_idx].tag == "keyboard_group":
                                            ins_idx += 1
                                        ime_node.insert(ins_idx, ET.fromstring(group_xml_str))
                                        done_sub = True
                                        break
                            if not done_sub:
                                ev_idx = next((idx for idx, ch in enumerate(children) if ch.tag == "extra_values"), len(children))
                                ime_node.insert(ev_idx, ET.fromstring(group_xml_str))
                            if ime_meta.get("keyevent_interpreter"):
                                ime_node.set("keyevent_interpreter", ime_meta["keyevent_interpreter"])
                            staged_axmls[ip] = (ir, im, ifmt)
                            reg_cnt += 1
                            print(f"  ✓ Registered variant '{variant}' in {ip}")
                        if reg_cnt == 0:
                            print(f"  [!] Warning: variant '{variant}' was not registered into any <ime> XML")

                        if sp_path.exists():
                            method_zp = reader.resolve_xml_ref_to_target("@xml/method")
                            if method_zp:
                                mr, mm, mfmt = staged_axmls[method_zp] if method_zp in staged_axmls else reader.decode_axml_with_meta(method_zp)
                                sn_txt = sp_path.read_text(encoding="utf-8")
                                wrap_el = ET.fromstring(f'<root xmlns:android="{ANDROID_NS}">{sn_txt}</root>')
                                sub_el = wrap_el.find("subtype")
                                if sub_el is None:
                                    raise ValueError(f"No <subtype> element found in {sp_path}")
                                ans = f"{{{ANDROID_NS}}}"
                                sub_el.set(f"{ans}label", label_ref)
                                loc_v = sub_el.get(f"{ans}imeSubtypeLocale")
                                if loc_v:
                                    norm_loc = self._normalize_bcp47_tag(loc_v)
                                    sub_el.set(f"{ans}imeSubtypeLocale", "en_US" if norm_loc == "en" else norm_loc.replace("-", "_"))
                                extra_v = sub_el.get(f"{ans}imeSubtypeExtraValue") or ""
                                extra_v = re.sub(r"KeyboardLayoutSet=[^,]+", f"KeyboardLayoutSet={variant}", extra_v)
                                sub_el.set(f"{ans}imeSubtypeExtraValue", extra_v)
                                dedup = f"KeyboardLayoutSet={variant}"
                                if not any(dedup in (ch.get(f"{ans}imeSubtypeExtraValue") or "") for ch in mr.findall("subtype")):
                                    mr.append(sub_el)
                                    staged_axmls[method_zp] = (mr, mm, mfmt)
                                    print(f"  ✓ Appended new subtype to {method_zp}")

            # 4b. Inject in-app Layout Studio + runtime keyboard engine when --studio is enabled
            if studio:
                final_pkg = rename_package or mf_root.get("package") or "com.google.android.inputmethod.latin"
                studio_theme = tokens.get("daynight_theme") or "@android:style/Theme.DeviceDefault.NoActionBar"
                self._patch_manifest_studio(mf_root, final_pkg, studio_theme)
                staged_axmls["AndroidManifest.xml"] = (mf_root, mf_meta, mf_fmt)
                self._prepare_studio_payload(
                    reader=reader,
                    tokens=tokens,
                    slots=slots,
                    base_prime_stem=base_prime_stem,
                    qwerty_group_ref=qwerty_group_ref,
                    non_prime_stem=non_prime_stem,
                    a11y_stem=a11y_stem,
                    final_pkg=final_pkg,
                    studio_slots=studio_slots,
                    preset_jsons=studio_presets or (),
                    staged_axmls=staged_axmls,
                    new_file_res=new_file_res,
                    seen_file_res=seen_file_res,
                    new_strings=new_strings,
                    extra_id_names=extra_studio_ids,
                    modified_raw=modified_raw,
                    mode=mode,
                    has_user_layouts=bool(layout_dirs),
                )
                print("  ✓ Staged Gboard Studio GUI + unlimited dynamic layout engine")

            # 5. Allocate custom @id/@string/@xml/@layout/@drawable RIDs in binary resources.arsc
            ref_id_names: Set[str] = set(extra_studio_ids)
            for root_el, _, _ in staged_axmls.values():
                for node in root_el.iter():
                    for av in node.attrib.values():
                        if isinstance(av, str) and ("@id/" in av or "@+id/" in av):
                            ref_id_names.update(re.findall(r"@\+?id/([A-Za-z0-9_.-]+)", av))

            new_ids = sorted(
                n for n in ref_id_names
                if ("id", n) not in reader.name_to_rid and not n.startswith("APKTOOL_DUMMYVAL_0x")
            )
            updated_arsc, extra_rids = self._extend_resources_arsc(base_arsc, new_ids, new_strings, new_file_res)
            encode_n2r = {**reader.name_to_rid, **extra_rids}
            print(f"  ✓ Added custom entries to resources.arsc (+{len(new_ids)} id, +{len(new_strings)} string, +{sum(len(v) for v in new_file_res.values())} files)")

            # 5b. Auto-bundle dynamic keyboard DEX and/or Gboard Studio DEX
            uses_custom_dyn = any(
                "CustomDynamicPrimeKeyboard" in (kb.get("class") or "")
                for zp, (root_el, _, _) in staged_axmls.items()
                if zp.startswith("res/xml/")
                for kb in root_el.iter("keyboard")
            )
            uses_studio_dex = studio or any(
                "CustomStudio" in (kb.get("class") or "")
                for zp, (root_el, _, _) in staged_axmls.items()
                if zp.startswith("res/xml/")
                for kb in root_el.iter("keyboard")
            )
            max_dex = 1
            for fn in zip_entries:
                m_dex = re.fullmatch(r"classes(\d*)\.dex", fn)
                if m_dex:
                    idx_n = int(m_dex.group(1)) if m_dex.group(1) else 1
                    if idx_n > max_dex:
                        max_dex = idx_n
            next_dex_num = max_dex + 1

            tool_root = Path(__file__).resolve().parent
            dex_dir = tool_root / "dex"
            symbols_map_path: Optional[Path] = None
            apktool_jar: Optional[Path] = None
            if uses_custom_dyn or uses_studio_dex:
                apktool_jar = self._find_apktool_jar()
                if apktool_jar is None:
                    raise RuntimeError(
                        "apktool.jar not found; required for symbol resolution and DEX remapping"
                    )
                stock_dex_blobs = self._collect_target_dex_blobs(modified_raw, zip_entries)
                symbols_map_path, _ = self._resolve_gboard_symbols(
                    tool_root,
                    [(fn, rb) for fn, rb, _ in stock_dex_blobs],
                    apktool_jar,
                    use_cache=True,
                )
                if symbols_map_path is None:
                    raise RuntimeError("ResolveGboardSymbols did not produce a symbols.map file")

            if uses_custom_dyn:
                extra_dex_path = dex_dir / "dynamic.dex"
                if not extra_dex_path.exists():
                    smali_dir = dex_dir / "smali"
                    smali_asm = dex_dir / "SmaliAsm.java"
                    if smali_dir.is_dir() and smali_asm.is_file() and apktool_jar is not None:
                        self._compile_dex_tool(dex_dir, "SmaliAsm", apktool_jar)
                        subprocess.run(
                            ["java", "-cp", f"{smali_asm.parent}{os.pathsep}{apktool_jar}", "SmaliAsm", "21", str(extra_dex_path), str(smali_dir)],
                            check=True,
                        )
                    else:
                        raise FileNotFoundError(f"CustomDynamicPrimeKeyboard requires {extra_dex_path} or {smali_dir}")
                assert apktool_jar is not None and symbols_map_path is not None
                dex_raw_bytes = extra_dex_path.read_bytes()
                remapped_dyn_bytes = self._remap_dex_bytes(tool_root, dex_raw_bytes, symbols_map_path, apktool_jar)
                next_dex = f"classes{next_dex_num}.dex"
                next_dex_num += 1
                modified_raw[next_dex] = (remapped_dyn_bytes, False)
                print(f"  ✓ Bundled remapped dynamic DEX: {next_dex} ({len(remapped_dyn_bytes):,} bytes, stored uncompressed)")

            if uses_studio_dex:
                assert apktool_jar is not None and symbols_map_path is not None
                studio_dex_path = self._ensure_studio_dex(tool_root)
                studio_dex_bytes = studio_dex_path.read_bytes()
                remapped_studio_bytes = self._remap_dex_bytes(tool_root, studio_dex_bytes, symbols_map_path, apktool_jar)
                next_dex = f"classes{next_dex_num}.dex"
                next_dex_num += 1
                modified_raw[next_dex] = (remapped_studio_bytes, False)
                print(f"  ✓ Bundled remapped Studio DEX: {next_dex} ({len(remapped_studio_bytes):,} bytes, stored uncompressed)")
                reloc_map, hooks_bytes, hooked_cls, _ = self._build_studio_ime_hooks(
                    tool_root,
                    modified_raw,
                    zip_entries,
                    symbols_map_path=symbols_map_path,
                )
                for dex_name, (reloc_b, is_c) in reloc_map.items():
                    modified_raw[dex_name] = (reloc_b, is_c)
                hooks_dex_name = f"classes{next_dex_num}.dex"
                next_dex_num += 1
                modified_raw[hooks_dex_name] = (hooks_bytes, False)
                print(f"  ✓ Dynamic Gboard Subtype Mux ({', '.join(sorted(hooked_cls))}): {hooks_dex_name} ({len(hooks_bytes):,} bytes)")

            # 6. Encode staged XMLs to binary AXML (0x0003) & write unsigned.apk directly
            encoded_axmls: Dict[str, bytes] = {
                zp: _encode_axml_bytes(root_el, encode_n2r, fw_info, tmeta, tfmt)
                for zp, (root_el, tmeta, tfmt) in staged_axmls.items()
            }

            unsigned_apk = self.work_dir / "unsigned.apk"
            with _RawApkZipWriter(unsigned_apk) as zw:
                zw.write_bytes("resources.arsc", updated_arsc, compress=False)
                written: Set[str] = {"resources.arsc"}
                for zp, abytes in encoded_axmls.items():
                    zw.write_bytes(zp, abytes, compress=True)
                    written.add(zp)
                dex_names_all = sorted(
                    {fn for fn in modified_raw if re.fullmatch(r"classes\d*\.dex", fn)}
                    | {fn for fn in zip_entries if re.fullmatch(r"classes\d*\.dex", fn)},
                    key=lambda n: (1 if n == "classes.dex" else int(n[7:-4])),
                )
                for fn in dex_names_all:
                    if fn in modified_raw:
                        dbytes, is_comp = modified_raw[fn]
                        zw.write_bytes(fn, dbytes, compress=is_comp)
                    else:
                        mv, zi, dstart = zip_entries[fn]
                        zw.copy_raw_entry(fn, mv, zi, dstart)
                    written.add(fn)
                for fn, (dbytes, is_comp) in modified_raw.items():
                    if fn in written:
                        continue
                    zw.write_bytes(fn, dbytes, compress=is_comp)
                    written.add(fn)
                for fn, (mv, zi, dstart) in zip_entries.items():
                    if fn in written:
                        continue
                    if fn.startswith("META-INF/") and (
                        fn in ("META-INF/MANIFEST.MF", "META-INF/CERT.SF", "META-INF/CERT.RSA")
                        or fn.endswith((".SF", ".RSA", ".DSA", ".EC"))
                    ) or fn == "stamp-cert-sha256":
                        continue
                    zw.copy_raw_entry(fn, mv, zi, dstart)

            print(f"  ✓ Packaged {len(zip_entries) - len(written)} stock + {len(written)} patched entries in {time.perf_counter() - t_start:.2f}s")
        finally:
            reader.close()

        # 7. Align, sign, and verify
        self._align_sign_and_verify(unsigned_apk)

    def run(
        self,
        layout_dir: Union[Path, Sequence[Path]],
        mode: str = "swap",
        rename_package: Optional[str] = None,
        studio: bool = False,
        studio_slots: int = 1,
        studio_presets: Optional[Sequence[Path]] = None,
    ) -> None:
        """Runs either fast direct patching (default) or Apktool rebuild (--apktool)."""
        layout_dirs: List[Path] = [Path(layout_dir)] if isinstance(layout_dir, (str, Path)) else [Path(p) for p in layout_dir]
        if mode == "swap" and len(layout_dirs) > 1:
            raise ValueError("--mode swap only supports a single layout; use --mode add for multiple layouts.")
        if self.engine == "fast":
            self.run_fast(
                layout_dirs,
                mode=mode,
                rename_package=rename_package,
                studio=studio,
                studio_slots=studio_slots,
                studio_presets=studio_presets,
            )
            return
        if studio:
            raise RuntimeError("--studio requires the default fast patcher (omit --apktool).")
        for cur_dir in layout_dirs:
            if (cur_dir / "assets" / "gl_dynamic").is_dir() or any(
                "CustomDynamicPrimeKeyboard" in p.read_text(encoding="utf-8", errors="ignore")
                for p in cur_dir.glob("keyboard_*.xml")
            ):
                raise RuntimeError("dynamic_rules layouts require the default fast patcher (omit --apktool).")
        base_apk = self.prepare_base_apk()
        self.decompile(base_apk)
        self._patch_smali_unified(do_sig=True, do_splits=True, rename_package=rename_package)
        self.patch_manifest(rename_package=rename_package)
        self.index_resources()

        if mode == "swap":
            kb_xmls = [p for p in sorted(layout_dirs[0].glob("keyboard_*.xml")) if not p.name.startswith("keyboard_group_")]
            if not kb_xmls:
                raise FileNotFoundError(f"No keyboard_<variant>.xml found in {layout_dirs[0]}")
            self.inject_layout_swap(kb_xmls[0], layout_dirs[0])
        else:
            for cur_dir in layout_dirs:
                self.inject_layout_add(cur_dir)

        self.apply_native_keyboard_theming()
        self.sanitize_resources()
        self._save_journal()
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
    dyn_cfg, _, _, _, dyn_errors = _extract_dynamic_rules_and_targets(data, rows)
    errors.extend(dyn_errors)
    if dyn_cfg is not None:
        summary.append(f"  Dynamic Rules: {len(dyn_cfg['rules'])} rule(s)")
    elif data.get("dynamic_rules") is not None and not dyn_errors:
        summary.append("  Dynamic Rules: 0 rule(s)")
    for bfield in ("suppress_autocorrect", "suppress_suggestions"):
        if bfield in data and data[bfield] is not None and not isinstance(data[bfield], bool):
            errors.append(f"'{bfield}' must be a boolean.")
    if "font_baseline_offset" in data and data["font_baseline_offset"] is not None:
        raw_off = data["font_baseline_offset"]
        if isinstance(raw_off, bool):
            errors.append("'font_baseline_offset' must be a number in [-20, 20].")
        else:
            try:
                off_val = float(raw_off)
            except (TypeError, ValueError):
                errors.append(f"'font_baseline_offset' must be a number in [-20, 20], got {raw_off!r}.")
            else:
                if not math.isfinite(off_val) or off_val < -20.0 or off_val > 20.0:
                    errors.append(f"'font_baseline_offset' must be finite and in [-20, 20], got {raw_off!r}.")
    if "group_tag" in data and data["group_tag"] is not None and not isinstance(data["group_tag"], str):
        errors.append("'group_tag' must be a string.")
    return summary, errors


def compile_layout_spec_to_dir(
    data: Dict[str, Any],
    outdir: str,
    bundle_assets: bool = True,
) -> Dict[str, Any]:
    """Compiles a declarative layout dict into Gboard XMLs, body layout, subtype snippet, and bundled assets."""
    compiler = GboardLayoutCompiler(data)
    if (
        not compiler.variant
        or compiler.variant in (".", "..")
        or ".." in compiler.variant
        or "/" in compiler.variant
        or "\\" in compiler.variant
        or os.path.isabs(compiler.variant)
    ):
        raise ValueError(f"Invalid layout variant name: {compiler.variant!r}")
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

    if compiler.dynamic_rules_json is not None:
        dyn_asset_path = os.path.join(outdir, "assets", "gl_dynamic", f"{compiler.variant}.json")
        os.makedirs(os.path.dirname(dyn_asset_path), exist_ok=True)
        with open(dyn_asset_path, "w", encoding="utf-8") as f:
            json.dump(compiler.dynamic_rules_json, f, indent=2, ensure_ascii=False)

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
        prog="glt",
        description="Create, convert, extract, and patch custom Gboard keyboard layouts.",
        allow_abbrev=False,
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
    compile_parser.add_argument("--bundle-assets", action=argparse.BooleanOptionalAction, default=True, help="Include standalone vector icons and fallback layouts")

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
    patch_parser = subparsers.add_parser(
        "patch",
        allow_abbrev=False,
        help="Patch and sign a Gboard APK/.apks with a custom layout directory or layout JSON",
    )
    patch_parser.add_argument("apk", help="Path to base.apk or base_apks.apks")
    src_group = patch_parser.add_mutually_exclusive_group(required=False)
    src_group.add_argument("--layout-dir", action="append", default=[], help="Folder containing compiled XMLs and bundled assets (repeatable with --mode add)")
    src_group.add_argument("--layout-json", action="append", default=[], help="Layout JSON to validate and compile before patching (repeatable with --mode add)")
    patch_parser.add_argument("--studio", action="store_true", help="Inject in-app Gboard Layout Studio GUI + unlimited runtime layout engine")
    patch_parser.add_argument("--studio-slots", type=int, default=1, help="(Deprecated/optional) Fixed slots replaced by unlimited in-keyboard switcher")
    patch_parser.add_argument("--mode", choices=["swap", "add"], default=None, help="How to add layout(s): replace QWERTY ('swap', default without --studio) or add options ('add', default with --studio)")
    patch_parser.add_argument("--rename-package", help="Optional new package name (e.g. com.custom.inputmethod.latin) to install alongside Gboard")
    patch_parser.add_argument("--work-dir", default="./patcher_workspace", help="Working folder for intermediate/cached files (default: ./patcher_workspace)")
    patch_parser.add_argument("--fresh", action="store_true", help="Start fresh and ignore cached files in the work folder")
    patch_parser.add_argument("--apktool", action="store_true", help="Use Apktool decode/rebuild instead of fast direct APK patching")
    patch_parser.add_argument("--check", action="store_true", help="Dry-run hook compatibility report against target APK/.apks without writing output")
    patch_parser.add_argument("-o", "--output", default="gboard_patched_signed.apk", help="Output APK path")

    args = parser.parse_args()

    if args.command == "init":
        tmpl = get_builtin_template(args.template)
        tmpl["name"] = args.name
        tmpl["variant"] = sanitize_ascii_slug(args.name)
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
            lang_filter = {GboardLayoutExtractor.normalize_lang(args.language).lower()} if args.language else None
            catalog = extractor.discover_layouts(language_filters=lang_filter)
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
        if args.check:
            rc = GboardPatcher._check_apk_compatibility(Path(args.apk).resolve(), Path(__file__).resolve().parent)
            sys.exit(rc)
        src_count = len(args.layout_json) + len(args.layout_dir)
        if not args.studio and src_count == 0:
            patch_parser.error("Specify --layout-json, --layout-dir, and/or --studio.")
        if args.studio and args.studio_slots != 1:
            print("Note: --studio-slots is deprecated; Gboard Studio now supports unlimited layouts without a fixed slot limit.")
        patch_mode = args.mode or ("add" if args.studio else "swap")
        if patch_mode == "swap" and src_count > 1:
            patch_parser.error("--mode swap supports only a single layout; use --mode add to patch multiple layouts.")
        patcher = GboardPatcher(
            args.apk,
            args.output,
            work_dir=args.work_dir,
            fresh=args.fresh,
            engine="apktool" if args.apktool else "fast",
        )
        layout_dirs: List[Path] = []
        preset_json_paths: List[Path] = [Path(j) for j in args.layout_json]
        if args.layout_json:
            compiled_root = Path(args.work_dir).resolve() / "compiled_layout"
            if compiled_root.exists():
                shutil.rmtree(compiled_root)
            for idx, jpath in enumerate(args.layout_json):
                with open(jpath, "r", encoding="utf-8") as f:
                    data = json.load(f)
                summary, errors = validate_layout_spec(data)
                for line in summary:
                    print(line)
                if errors:
                    print(f"Validation FAILED ({jpath}):")
                    for e in errors:
                        print(f"  ✗ {e}")
                    sys.exit(1)
                c_dir = compiled_root if len(args.layout_json) == 1 else (compiled_root / f"layout_{idx:02d}_{Path(jpath).stem}")
                res = compile_layout_spec_to_dir(data, str(c_dir), bundle_assets=True)
                print(f"✓ Compiled '{res['compiler'].display_name}' into: {c_dir}/")
                layout_dirs.append(c_dir)
        else:
            layout_dirs = [Path(d) for d in args.layout_dir]
        target_arg: Union[Path, Sequence[Path]] = (
            layout_dirs[0] if len(layout_dirs) == 1 else layout_dirs
        )
        patcher.run(
            target_arg,
            mode=patch_mode,
            rename_package=args.rename_package,
            studio=args.studio,
            studio_slots=args.studio_slots,
            studio_presets=preset_json_paths,
        )


if __name__ == "__main__":
    main()
