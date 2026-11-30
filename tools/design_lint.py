"""Design-system checks for the Android app (AL1-SPEC-0014 §11.3; alondra1-strategy quality/UI-QUALITY-GATE.md).

- Every color in design/Theme.kt (object Brand), res/values/colors.xml and the tag palettes in features/tags/Tags.kt
  equals what design/token-map.json says: a design-system token of the pinned version, or an exception with a reason.
- No color literals (Color(0x…), Color.White and other named colors) or gradients anywhere else in app/src/main.
- The Material color roles that are drawn on each other meet WCAG contrast in both themes; tags 3:1 on the surface.
- The pinned token files carry the version in design/DESIGN_SYSTEM_VERSION.

    python -I tools/design_lint.py      # exit 1 with a list of problems
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAIN = ROOT / "app" / "src" / "main"
THEME = MAIN / "java" / "com" / "alondra1" / "app" / "design" / "Theme.kt"
TAGS = MAIN / "java" / "com" / "alondra1" / "app" / "features" / "tags" / "Tags.kt"
COLORS_XML = MAIN / "res" / "values" / "colors.xml"
ALLOWED_LITERAL_FILES = {THEME, TAGS}  # the only places colors are defined
NAMED = re.compile(r"\bColor\.(White|Black|Red|Green|Blue|Gray|DarkGray|LightGray|Yellow|Cyan|Magenta)\b")
LITERAL = re.compile(r"\bColor\(\s*0x[0-9A-Fa-f]{6,8}")
GRADIENT = re.compile(r"\b(linear|vertical|horizontal|radial|sweep)Gradient\(")
# Components whose Material defaults break the design system, with the app's own version to use instead.
WRAPPED = {"Switch": "AppSwitch (design/Components.kt): the default off state is 1.2:1"}
COMPONENTS = MAIN / "java" / "com" / "alondra1" / "app" / "design" / "Components.kt"


def load() -> dict:
    version = (ROOT / "design" / "DESIGN_SYSTEM_VERSION").read_text(encoding="utf-8").strip()
    tokens = json.loads((ROOT / "design" / "tokens" / "colors.json").read_text(encoding="utf-8"))
    mapping = json.loads((ROOT / "design" / "token-map.json").read_text(encoding="utf-8"))
    return {"version": version, "tokens": tokens, "map": mapping}


def resolve(ref, ds: dict, name: str) -> str:
    """The hex value a map entry stands for. Raises ValueError for an unknown or unapproved token, or a bare exception."""
    if isinstance(ref, dict):
        if len(str(ref.get("reason", ""))) < 10:
            raise ValueError(f"{name}: an exception needs its reason")
        return ref["value"].upper()
    token, _, theme = ref.partition(".")
    entry = ds["tokens"]["color"].get(token)
    if entry is None:
        raise ValueError(f"{name}: unknown design token {token}")
    if entry.get("status") != "approved":
        raise ValueError(f"{name}: {token} is {entry.get('status')}, not approved")
    if theme not in ("light", "dark"):
        raise ValueError(f"{name}: say which theme of {token} (light or dark)")
    return entry[theme].upper()


def argb(hex8: str) -> str:
    h = hex8.upper()
    if len(h) == 8:
        if h[:2] != "FF":
            raise ValueError(f"0x{h} is not opaque")
        h = h[2:]
    return "#" + h


def brand_colors(theme_kt: str) -> dict[str, str]:
    body = theme_kt[theme_kt.index("object Brand"):]
    body = body[:body.index("\n}\n")]
    return {m.group(1): argb(m.group(2)) for m in re.finditer(r"val (\w+) = Color\(0x([0-9A-Fa-f]{6,8})\)", body)}


def schemes(theme_kt: str, brand: dict[str, str]) -> dict[str, dict[str, str]]:
    out = {}
    for theme, name in (("light", "LightColors"), ("dark", "DarkColors")):
        m = re.search(name + r" = \w+ColorScheme\((.*?)\n\)", theme_kt, re.S)
        roles = {}
        for role, ref in re.findall(r"(\w+) = Brand\.(\w+)", m.group(1)):
            roles[role] = brand[ref]
        out[theme] = roles
    return out


def tag_palettes(tags_kt: str) -> dict[str, dict[str, str]]:
    out = {}
    for theme, name in (("light", "TAGS_LIGHT"), ("dark", "TAGS_DARK")):
        m = re.search(name + r" = mapOf\((.*?)\n\)", tags_kt, re.S)
        out[theme] = {k: argb(v) for k, v in re.findall(r'"(\w+)" to Color\(0x([0-9A-Fa-f]{6,8})\)', m.group(1))} if m else {}
    return out


def _lum(hex_color: str) -> float:
    h = hex_color.lstrip("#")
    rgb = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    lin = [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in rgb]
    return 0.2126 * lin[0] + 0.7152 * lin[1] + 0.0722 * lin[2]


def contrast(a: str, b: str) -> float:
    hi, lo = sorted((_lum(a), _lum(b)), reverse=True)
    return (hi + 0.05) / (lo + 0.05)


def value_problems(ds: dict, brand: dict, resources: dict, tags: dict) -> list[str]:
    out = []
    m = ds["map"]
    for name, value in brand.items():
        if name not in m["brand"]:
            out.append(f"Theme.kt: Brand.{name} {value} is not in design/token-map.json (map it to a token or a reasoned exception)")
            continue
        try:
            want = resolve(m["brand"][name], ds, f"Brand.{name}")
        except ValueError as e:
            out.append(str(e))
            continue
        if want != value:
            out.append(f"Theme.kt: Brand.{name} is {value}, the design system gives {want} ({m['brand'][name] if isinstance(m['brand'][name], str) else 'exception'})")
    for name in m["brand"]:
        if name not in brand:
            out.append(f"design/token-map.json: Brand.{name} no longer exists in Theme.kt")
    for name, value in resources.items():
        if name not in m["resources"]:
            out.append(f"colors.xml: {name} {value} is not in design/token-map.json")
            continue
        try:
            want = resolve(m["resources"][name], ds, name)
        except ValueError as e:
            out.append(str(e))
            continue
        if want != value:
            out.append(f"colors.xml: {name} is {value}, the design system gives {want}")
    for theme in ("light", "dark"):
        want = {k: v.upper() for k, v in m["tags"][theme].items()}
        if tags.get(theme) != want:
            out.append(f"Tags.kt: the {theme} tag palette differs from design/token-map.json")
    return out


def literal_problems() -> list[str]:
    out = []
    for path in sorted(MAIN.rglob("*.kt")):
        rel = path.relative_to(ROOT).as_posix()
        for n, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            code = line.split("//")[0]
            if path not in ALLOWED_LITERAL_FILES and LITERAL.search(code):
                out.append(f"{rel}:{n}: color literal (use Brand, MaterialTheme.colorScheme or LocalExtra)")
            if NAMED.search(code):
                out.append(f"{rel}:{n}: named color {NAMED.search(code).group(0)} (use a design token)")
            if GRADIENT.search(code):
                out.append(f"{rel}:{n}: gradient (not part of the design system, L15)")
            if path != COMPONENTS:
                for name, use in WRAPPED.items():
                    if re.search(r"(?<![\w.])" + name + r"\(", code):
                        out.append(f"{rel}:{n}: Material {name} directly; use {use}")
    return out


def contrast_problems(ds: dict, roles: dict, tags: dict) -> list[str]:
    out = []
    c = ds["map"]["contrast"]
    for theme in ("light", "dark"):
        r = roles[theme]
        for pairs, minimum in ((c["text"], 4.5), (c["nonText"], 3.0)):
            for fg, bg in pairs:
                if fg not in r or bg not in r:
                    out.append(f"{theme}: color role {fg if fg not in r else bg} is not set from Brand in {theme} scheme")
                    continue
                ratio = contrast(r[fg], r[bg])
                if ratio < minimum:
                    out.append(f"{theme}: {fg} {r[fg]} on {bg} {r[bg]} is {ratio:.2f}:1, needs {minimum}:1")
        surface = r.get("surfaceContainerLow", r.get("surface"))
        for name, value in tags.get(theme, {}).items():
            ratio = contrast(value, surface)
            if ratio < 3:
                out.append(f"{theme}: tag {name} {value} on the surface {surface} is {ratio:.2f}:1, needs 3:1")
    return out


def pinned_problems(ds: dict) -> list[str]:
    out = []
    for name in ("colors", "typography", "spacing", "components"):
        v = json.loads((ROOT / "design" / "tokens" / f"{name}.json").read_text(encoding="utf-8")).get("$version")
        if v != ds["version"]:
            out.append(f"design/tokens/{name}.json is {v}, the pinned version is {ds['version']}")
    return out


def main() -> int:
    ds = load()
    theme_kt = THEME.read_text(encoding="utf-8")
    brand = brand_colors(theme_kt)
    resources = {m.group(1): m.group(2).upper() for m in re.finditer(r'<color name="(\w+)">(#[0-9A-Fa-f]{6})</color>', COLORS_XML.read_text(encoding="utf-8"))}
    tags = tag_palettes(TAGS.read_text(encoding="utf-8"))
    problems = (value_problems(ds, brand, resources, tags) + literal_problems()
                + contrast_problems(ds, schemes(theme_kt, brand), tags) + pinned_problems(ds))
    for p in problems:
        print(p)
    print(f"design lint: ok (design system {ds['version']})" if not problems else f"design lint: {len(problems)} problem(s)")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
