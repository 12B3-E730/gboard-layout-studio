#!/usr/bin/env python3
"""Unit tests for glt.py validation, slugs, dynamic patterns, compilation, and exports."""

import json
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

import glt  # noqa: E402


def _make_minimal_layout(**overrides):
    spec = {
        "name": "Test Layout",
        "language": "en-US",
        "variant": "test_layout",
        "display_name": "Test Layout",
        "rows": [
            [{"char": "q"}, {"char": "w"}, {"char": "e"}, {"char": "r"}, {"char": "t"}, {"char": "p"}],
            [{"char": "a"}, {"char": "s"}, {"char": "d"}, {"char": "k"}, {"char": "l"}],
            [{"special": "SHIFT"}, {"char": "z"}, {"char": "i"}, {"char": "o"}, {"char": "u"}, {"special": "DELETE"}],
            [{"special": "SWITCH_SYMBOLS"}, {"special": "SPACE"}, {"special": "ENTER"}],
        ],
    }
    spec.update(overrides)
    return spec


class TestAsciiSlug(unittest.TestCase):
    def test_ipa_and_punctuation(self):
        self.assertEqual(glt.sanitize_ascii_slug("GlakSpəwzt (DesB)"), "glakspewzt_desb")

    def test_accents_and_transliterations(self):
        self.assertEqual(glt.sanitize_ascii_slug("Café Français"), "cafe_francais")
        self.assertEqual(glt.sanitize_ascii_slug("Über Straße"), "uber_strasse")
        self.assertEqual(glt.sanitize_ascii_slug("Søren Łukasz"), "soren_lukasz")
        self.assertEqual(
            glt.sanitize_ascii_slug("ðþæœŋɬχꝗđħıʔʕɣʃʒθ"),
            "dthaeoenlxqdhigshzhth",
        )
        self.assertEqual(glt.sanitize_ascii_slug("ẞØŁÐÞÆŒŊĐĦ"), "ssoldthaeoendh")

    def test_symbols_collapse_and_fallback(self):
        self.assertEqual(glt.sanitize_ascii_slug("  ---My__Cool++Layout!!  "), "my_cool_layout")
        self.assertEqual(glt.sanitize_ascii_slug(""), "layout")
        self.assertEqual(glt.sanitize_ascii_slug("   "), "layout")
        self.assertEqual(glt.sanitize_ascii_slug("()!?ʔʕ"), "layout")
        self.assertEqual(glt.sanitize_ascii_slug(None), "layout")

    def test_init_cli_uses_ascii_slug(self):
        with tempfile.TemporaryDirectory() as tmp:
            res = subprocess.run(
                [sys.executable, str(REPO_ROOT / "glt.py"), "init", "GlakSpəwzt (DesB)"],
                cwd=tmp,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
                check=True,
            )
            self.assertIn("glakspewzt_desb.json", res.stdout)
            out_file = Path(tmp) / "glakspewzt_desb.json"
            self.assertTrue(out_file.is_file())
            data = json.loads(out_file.read_text(encoding="utf-8"))
            self.assertEqual(data["variant"], "glakspewzt_desb")
            _, errors = glt.validate_layout_spec(data)
            self.assertEqual(errors, [])


class TestValidation(unittest.TestCase):
    def test_builtin_template_valid(self):
        tmpl = glt.get_builtin_template("full_feature_qwerty")
        summary, errors = glt.validate_layout_spec(tmpl)
        self.assertEqual(errors, [])
        self.assertTrue(summary)

    def test_missing_rows_fails(self):
        spec = _make_minimal_layout(rows=[])
        _, errors = glt.validate_layout_spec(spec)
        self.assertTrue(any("No rows" in e for e in errors))

    def test_alt_page_mismatch_fails(self):
        spec_rows = _make_minimal_layout(
            alt_pages={"ALT": [[{"char": "1"}, {"char": "2"}, {"char": "3"}]]}
        )
        _, err_rows = glt.validate_layout_spec(spec_rows)
        self.assertTrue(any("expected 4." in e for e in err_rows))

        alt_rows = [list(r) for r in _make_minimal_layout()["rows"]]
        alt_rows[0] = alt_rows[0][:-1]
        spec_keys = _make_minimal_layout(alt_pages={"ALT": alt_rows})
        _, err_keys = glt.validate_layout_spec(spec_keys)
        self.assertTrue(any("expected 6." in e for e in err_keys))

    def test_optional_schema_fields(self):
        valid = _make_minimal_layout(
            suppress_autocorrect=True,
            suppress_suggestions=False,
            font_baseline_offset=-12.5,
            group_tag="GlakSpəwzt",
        )
        _, errors = glt.validate_layout_spec(valid)
        self.assertEqual(errors, [])
        compiler = glt.GboardLayoutCompiler(valid)
        self.assertTrue(compiler.suppress_autocorrect)
        self.assertFalse(compiler.suppress_suggestions)
        self.assertAlmostEqual(compiler.font_baseline_offset, -12.5)
        self.assertEqual(compiler.group_tag, "GlakSpəwzt")

        for good_off in (-20, -20.0, 0, 20, 20.0):
            _, errs = glt.validate_layout_spec(_make_minimal_layout(font_baseline_offset=good_off))
            self.assertEqual(errs, [], f"offset {good_off} should be valid")

        for bad_off in (-20.1, 20.1, float("nan"), float("inf"), float("-inf"), True, "bad"):
            _, errs = glt.validate_layout_spec(_make_minimal_layout(font_baseline_offset=bad_off))
            self.assertTrue(any("font_baseline_offset" in e for e in errs), f"offset {bad_off!r} should fail")

        _, errs_b1 = glt.validate_layout_spec(_make_minimal_layout(suppress_autocorrect="yes"))
        self.assertTrue(any("suppress_autocorrect" in e for e in errs_b1))
        _, errs_b2 = glt.validate_layout_spec(_make_minimal_layout(suppress_suggestions=1))
        self.assertTrue(any("suppress_suggestions" in e for e in errs_b2))
        _, errs_tag = glt.validate_layout_spec(_make_minimal_layout(group_tag=123))
        self.assertTrue(any("group_tag" in e for e in errs_tag))

    def test_invalid_pattern_definitions(self):
        cases = [
            {"patterns": "not_a_list"},
            {"patterns": [{"type": "bogus"}]},
            {"patterns": [{"type": "append", "triggers": [], "append": "ʰ"}]},
            {"patterns": [{"type": "append", "triggers": ["p"], "append": ""}]},
            {"patterns": [{"type": "charmap", "from": ["a", "e"], "to": ["ā"]}]},
            {"patterns": [{"type": "charmap", "from": [], "to": []}]},
            {"patterns": [{"type": "charmap", "from": ["a"], "to": ["ā"], "suffixes": "bad"}]},
        ]
        for dyn in cases:
            spec = _make_minimal_layout(dynamic_rules=dyn)
            _, errors = glt.validate_layout_spec(spec)
            self.assertTrue(errors, f"expected errors for {dyn}")


class TestDynamicRulePatterns(unittest.TestCase):
    def test_append_self_target_matches_manual(self):
        pat_spec = _make_minimal_layout(
            dynamic_rules={
                "patterns": [
                    {
                        "type": "append",
                        "triggers": ["p", "t", "k"],
                        "append": "ʰ",
                        "target": "",
                        "mode": "",
                        "match_case": True,
                        "priority": 0,
                    }
                ]
            }
        )
        manual_spec = _make_minimal_layout(
            dynamic_rules={
                "rules": [
                    {
                        "when_mode": "",
                        "suffix": "p",
                        "priority": 0,
                        "keys": [{"target": "p", "press": "pʰ", "label": "pʰ", "replace_prefix": True}],
                    },
                    {
                        "when_mode": "",
                        "suffix": "P",
                        "priority": 0,
                        "keys": [{"target": "p", "press": "Pʰ", "label": "Pʰ", "replace_prefix": True}],
                    },
                    {
                        "when_mode": "",
                        "suffix": "t",
                        "priority": 0,
                        "keys": [{"target": "t", "press": "tʰ", "label": "tʰ", "replace_prefix": True}],
                    },
                    {
                        "when_mode": "",
                        "suffix": "T",
                        "priority": 0,
                        "keys": [{"target": "t", "press": "Tʰ", "label": "Tʰ", "replace_prefix": True}],
                    },
                    {
                        "when_mode": "",
                        "suffix": "k",
                        "priority": 0,
                        "keys": [{"target": "k", "press": "kʰ", "label": "kʰ", "replace_prefix": True}],
                    },
                    {
                        "when_mode": "",
                        "suffix": "K",
                        "priority": 0,
                        "keys": [{"target": "k", "press": "Kʰ", "label": "Kʰ", "replace_prefix": True}],
                    },
                ]
            }
        )
        pat_cfg, pat_tgts, _, _, pat_errs = glt._extract_dynamic_rules_and_targets(pat_spec, pat_spec["rows"])
        man_cfg, man_tgts, _, _, man_errs = glt._extract_dynamic_rules_and_targets(manual_spec, manual_spec["rows"])
        self.assertEqual(pat_errs, [])
        self.assertEqual(man_errs, [])
        self.assertEqual(pat_cfg, man_cfg)
        self.assertEqual(pat_tgts, man_tgts)
        self.assertNotIn("patterns", pat_cfg)

    def test_append_explicit_target_no_match_case(self):
        pat_spec = _make_minimal_layout(
            dynamic_rules={
                "patterns": [
                    {
                        "type": "append",
                        "triggers": ["p", "t"],
                        "append": "w",
                        "target": "q",
                        "mode": "ipa",
                        "match_case": False,
                        "priority": 5,
                    }
                ]
            }
        )
        manual_spec = _make_minimal_layout(
            dynamic_rules={
                "rules": [
                    {
                        "when_mode": "ipa",
                        "suffix": "p",
                        "priority": 5,
                        "keys": [{"target": "q", "press": "pw", "label": "pw", "replace_prefix": True}],
                    },
                    {
                        "when_mode": "ipa",
                        "suffix": "t",
                        "priority": 5,
                        "keys": [{"target": "q", "press": "tw", "label": "tw", "replace_prefix": True}],
                    },
                ]
            }
        )
        pat_cfg, _, _, _, pat_errs = glt._extract_dynamic_rules_and_targets(pat_spec, pat_spec["rows"])
        man_cfg, _, _, _, man_errs = glt._extract_dynamic_rules_and_targets(manual_spec, manual_spec["rows"])
        self.assertEqual(pat_errs, [])
        self.assertEqual(man_errs, [])
        self.assertEqual(pat_cfg, man_cfg)
        self.assertEqual(len(pat_cfg["rules"]), 2)

    def test_charmap_matches_manual_and_supports_alias(self):
        for pat_type in ("charmap", "char_map"):
            pat_spec = _make_minimal_layout(
                dynamic_rules={
                    "patterns": [
                        {
                            "type": pat_type,
                            "from": ["a", "e", "i"],
                            "to": ["ā", "ē", "ī"],
                            "mode": "long",
                            "suffix": "h",
                            "suffixes": ["h", "r"],
                            "replace_prefix": False,
                            "auto_case": True,
                            "priority": 0,
                        }
                    ]
                }
            )
            manual_spec = _make_minimal_layout(
                dynamic_rules={
                    "rules": [
                        {
                            "when_mode": "long",
                            "suffix": "h",
                            "auto_case": True,
                            "priority": 0,
                            "keys": [
                                {"target": "a", "press": "ā", "label": "ā", "shift_press": "Ā", "shift_label": "Ā"},
                                {"target": "e", "press": "ē", "label": "ē", "shift_press": "Ē", "shift_label": "Ē"},
                                {"target": "i", "press": "ī", "label": "ī", "shift_press": "Ī", "shift_label": "Ī"},
                            ],
                        },
                        {
                            "when_mode": "long",
                            "suffix": "r",
                            "auto_case": True,
                            "priority": 0,
                            "keys": [
                                {"target": "a", "press": "ā", "label": "ā", "shift_press": "Ā", "shift_label": "Ā"},
                                {"target": "e", "press": "ē", "label": "ē", "shift_press": "Ē", "shift_label": "Ē"},
                                {"target": "i", "press": "ī", "label": "ī", "shift_press": "Ī", "shift_label": "Ī"},
                            ],
                        },
                    ]
                }
            )
            pat_cfg, pat_tgts, _, _, pat_errs = glt._extract_dynamic_rules_and_targets(pat_spec, pat_spec["rows"])
            man_cfg, man_tgts, _, _, man_errs = glt._extract_dynamic_rules_and_targets(manual_spec, manual_spec["rows"])
            self.assertEqual(pat_errs, [])
            self.assertEqual(man_errs, [])
            self.assertEqual(pat_cfg, man_cfg)
            self.assertEqual(pat_tgts, man_tgts)
            self.assertNotIn("patterns", pat_cfg)
            self.assertEqual(
                {r["suffix"] for r in pat_cfg["rules"]},
                {"h", "H", "r", "R"},
            )


class TestXmlBundleAndExports(unittest.TestCase):
    def test_compile_bundle_and_flat_dynamic_json(self):
        spec = _make_minimal_layout(
            variant="pattern_demo",
            suppress_autocorrect=True,
            suppress_suggestions=True,
            font_baseline_offset=5.0,
            group_tag="demo",
            dynamic_rules={
                "patterns": [
                    {"type": "append", "triggers": ["p"], "append": "ʰ", "match_case": True}
                ]
            },
        )
        with tempfile.TemporaryDirectory() as tmp:
            res = glt.compile_layout_spec_to_dir(spec, tmp, bundle_assets=True)
            out = Path(tmp)
            for key in ("kb_path", "body_layout_path", "kbg_path", "ime_path", "method_path"):
                self.assertTrue(Path(res[key]).is_file(), f"missing {key}")
            for key in ("kb_path", "body_layout_path", "kbg_path", "ime_path"):
                ET.parse(res[key])
            for rel_asset in glt.SELF_CONTAINED_ASSETS:
                self.assertTrue((out / rel_asset).is_file(), f"missing asset {rel_asset}")
            dyn_path = out / "assets" / "gl_dynamic" / "pattern_demo.json"
            self.assertTrue(dyn_path.is_file())
            dyn_data = json.loads(dyn_path.read_text(encoding="utf-8"))
            self.assertNotIn("patterns", dyn_data)
            self.assertEqual(dyn_data["variant"], "pattern_demo")
            self.assertEqual(len(dyn_data["rules"]), 2)
            self.assertTrue(dyn_data["rules"][0]["keys"][0]["replace_prefix"])

    def test_clean_json_roundtrip_and_moshi_export(self):
        spec = _make_minimal_layout(
            suppress_autocorrect=True,
            font_baseline_offset=-4.0,
            group_tag="roundtrip",
        )
        roundtripped = json.loads(json.dumps(spec, ensure_ascii=False))
        _, errors = glt.validate_layout_spec(roundtripped)
        self.assertEqual(errors, [])

        compiler = glt.GboardLayoutCompiler(roundtripped)
        moshi = compiler.export_moshi_json()
        moshi_rt = json.loads(json.dumps(moshi, ensure_ascii=False))
        for req_key in (
            "sources",
            "className",
            "initialStates",
            "sessionStates",
            "candidateTextSizeRatio",
            "keyboardViewDefs",
        ):
            self.assertIn(req_key, moshi_rt)
        body = moshi_rt["keyboardViewDefs"][0]
        self.assertEqual(body["type"], "body")
        self.assertEqual(len(body["softKeys"]), len(body["keyMappings"]))
        self.assertGreater(len(body["softKeys"]), 0)


if __name__ == "__main__":
    unittest.main()
