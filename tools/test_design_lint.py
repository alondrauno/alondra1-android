"""The Android design lint refuses what it should (AL1-SPEC-0014 §11.3; negative fixtures).

    python -I tools/test_design_lint.py
"""

import copy
import importlib.util
import sys
import unittest
from pathlib import Path

_spec = importlib.util.spec_from_file_location("design_lint", Path(__file__).with_name("design_lint.py"))
dl = importlib.util.module_from_spec(_spec)
sys.modules["design_lint"] = dl
_spec.loader.exec_module(dl)

THEME = '''object Brand {
    val Page = Color(0xFFF6F4FA) // page
    val Text = Color(0xFF2A2940) // text
    val Odd = Color(0xFF123456)
}

private val LightColors = lightColorScheme(
    background = Brand.Page,
    onBackground = Brand.Text,
)

private val DarkColors = darkColorScheme(
    background = Brand.Page,
    onBackground = Brand.Page,
)
'''


class DesignLint(unittest.TestCase):
    def setUp(self):
        self.ds = dl.load()

    def test_the_app_passes(self):
        self.assertEqual(dl.main(), 0)

    def test_unmapped_mismatched_and_bare_exceptions_are_refused(self):
        ds = copy.deepcopy(self.ds)
        ds["map"]["brand"] = {"Page": "page.light", "Text": "text.dark", "Gone": "page.dark"}
        found = "\n".join(dl.value_problems(ds, dl.brand_colors(THEME), {}, {"light": {}, "dark": {}}))
        self.assertIn("Brand.Odd #123456 is not in design/token-map.json", found)
        self.assertIn("Brand.Text is #2A2940, the design system gives #ECEBF5", found)
        self.assertIn("Brand.Gone no longer exists", found)
        with self.assertRaisesRegex(ValueError, "needs its reason"):
            dl.resolve({"value": "#123456"}, ds, "x")
        with self.assertRaisesRegex(ValueError, "unknown design token"):
            dl.resolve("nope.light", ds, "x")
        with self.assertRaisesRegex(ValueError, "which theme"):
            dl.resolve("page", ds, "x")

    def test_contrast_of_color_roles(self):
        ds = copy.deepcopy(self.ds)
        ds["map"]["contrast"] = {"text": [["onBackground", "background"]], "nonText": []}
        roles = dl.schemes(THEME, dl.brand_colors(THEME))
        found = dl.contrast_problems(ds, roles, {})
        self.assertEqual(found, ["dark: onBackground #F6F4FA on background #F6F4FA is 1.00:1, needs 4.5:1"])

    def test_literal_patterns(self):
        self.assertTrue(dl.LITERAL.search("Surface(color = Color(0xFFC2410C))"))
        self.assertTrue(dl.NAMED.search('Text("DEV", color = Color.White)'))
        self.assertFalse(dl.NAMED.search("Color.Transparent"))
        self.assertTrue(dl.GRADIENT.search("Brush.verticalGradient(listOf(a, b))"))

    def test_wrapped_components_must_use_the_app_version(self):
        import re
        rule = lambda code: re.search(r"(?<![\w.])Switch\(", code)
        self.assertTrue(rule("trailingContent = { Switch(checked = on, onCheckedChange = null) }"))
        self.assertFalse(rule("AppSwitch(checked = on, onCheckedChange = null)"))
        self.assertIn("Switch", dl.WRAPPED)


if __name__ == "__main__":
    unittest.main()
