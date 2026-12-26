#!/usr/bin/env python3
"""Unit tests for scripts/minify_lanweb.py."""

from __future__ import annotations

import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPTS_DIR.parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from minify_lanweb import (  # noqa: E402
    DEFAULT_SRC_DIR,
    format_report,
    minify_css,
    minify_directory,
    minify_html,
    minify_js,
)


class MinifyJsTests(unittest.TestCase):
    def test_strips_line_and_block_comments_keeps_license(self) -> None:
        src = (
            "/*! keep license */\n"
            "// line comment\n"
            "const a = 1; /* inline comment */ const b = 2;\n"
            "/* multi\n"
            "   line */\n"
            "const c = 3;\n"
        )
        out = minify_js(src)
        self.assertIn("/*! keep license */", out)
        self.assertNotIn("line comment", out)
        self.assertNotIn("inline comment", out)
        self.assertNotIn("multi", out)
        self.assertIn("const a=1;const b=2;", out)
        self.assertIn("const c=3;", out)

    def test_preserves_strings_and_urls(self) -> None:
        src = (
            'const u1 = "http://example.com/a//b /* not a comment */";\n'
            "const u2 = 'https://example.com/x\\'y';\n"
        )
        out = minify_js(src)
        self.assertIn('"http://example.com/a//b /* not a comment */"', out)
        self.assertIn("'https://example.com/x\\'y'", out)

    def test_preserves_template_literals_and_nested_expressions(self) -> None:
        src = (
            "const name = 'goke';\n"
            "const msg = `hello ${name /* strip me */} // keep me ${`nested ${1 + 2}`}!`;\n"
            "const url = `http://host/${path}`;\n"
        )
        out = minify_js(src)
        self.assertIn("`hello ${name} // keep me ${`nested ${1+2}`}!`", out)
        self.assertIn("`http://host/${path}`", out)
        self.assertNotIn("strip me", out)

    def test_preserves_regex_literals_and_division(self) -> None:
        src = (
            "function f(s, a, b) {\n"
            "  if (/^https?:\\/\\/[a-z/]+/i.test(s)) return /foo[/]bar/g;\n"
            "  return a / b / 2;\n"
            "}\n"
        )
        out = minify_js(src)
        self.assertIn(r"/^https?:\/\/[a-z/]+/i.test(s)", out)
        self.assertIn("/foo[/]bar/g", out)
        self.assertIn("a/b/2", out)

    def test_preserves_token_separation_and_asi_newlines(self) -> None:
        src = "const x = a + +b;\nconst y = a - -b;\nfunction g() {\n  return\n  42\n}\n"
        out = minify_js(src)
        self.assertIn("a+ +b", out)
        self.assertIn("a- -b", out)
        self.assertIn("return\n42", out)


class MinifyCssTests(unittest.TestCase):
    def test_strips_comments_and_trailing_semicolons(self) -> None:
        src = (
            "/*! license */\n"
            "/* header comment */\n"
            ".card {\n"
            "  padding: 8px 16px;\n"
            "  color: var(--ink);\n"
            "}\n"
        )
        out = minify_css(src)
        self.assertIn("/*! license */", out)
        self.assertNotIn("header comment", out)
        self.assertIn(".card{padding:8px 16px;color:var(--ink)}", out)

    def test_preserves_calc_min_max_clamp_spacing_and_custom_props(self) -> None:
        src = (
            ".box {\n"
            "  width: calc(100% - var(--gap) + 4px);\n"
            "  height: min(calc(100vh - 20px), 800px);\n"
            "  font-size: clamp(14px, 1rem + 0.5vw, 18px);\n"
            "  margin-top: -8px;\n"
            "}\n"
        )
        out = minify_css(src)
        self.assertIn("calc(100% - var(--gap) + 4px)", out)
        self.assertIn("min(calc(100vh - 20px),800px)", out)
        self.assertIn("clamp(14px,1rem + 0.5vw,18px)", out)
        self.assertIn("margin-top:-8px", out)

    def test_preserves_url_and_descendant_pseudo_selector(self) -> None:
        src = (
            '.bg { background: url("http://example.com/a b.png"); }\n'
            "a :hover { color: red; }\n"
            "a:hover { color: blue; }\n"
        )
        out = minify_css(src)
        self.assertIn('url("http://example.com/a b.png")', out)
        self.assertIn("a :hover{color:red}", out)
        self.assertIn("a:hover{color:blue}", out)


class MinifyHtmlTests(unittest.TestCase):
    def test_strips_comments_and_collapses_block_whitespace(self) -> None:
        src = (
            "<!DOCTYPE html>\n"
            "<!-- remove me -->\n"
            '<html lang="zh-CN">\n'
            "  <body>\n"
            '    <div class="a   b"   id="x" >\n'
            "      <span>Hello</span> <span>World</span>\n"
            "    </div>\n"
            "  </body>\n"
            "</html>\n"
        )
        out = minify_html(src)
        self.assertNotIn("remove me", out)
        self.assertTrue(out.startswith("<!DOCTYPE html>"))
        self.assertIn('<div class="a   b" id="x">', out)
        self.assertIn("<span>Hello</span> <span>World</span>", out)

    def test_preserves_pre_and_script_verbatim(self) -> None:
        src = "<div>\n  <pre>  line 1\n    line 2  </pre>\n  <script>const s = '  a  b  ';</script>\n</div>\n"
        out = minify_html(src)
        self.assertIn("<pre>  line 1\n    line 2  </pre>", out)
        self.assertIn("<script>const s = '  a  b  ';</script>", out)


class RealLanwebAssetsTests(unittest.TestCase):
    def setUp(self) -> None:
        self.src_dir = REPO_ROOT / DEFAULT_SRC_DIR

    def test_minify_directory_refuses_in_place(self) -> None:
        with self.assertRaises(ValueError):
            minify_directory(self.src_dir, self.src_dir)

    def test_real_assets_minify_and_app_js_passes_node_check(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            out_dir = Path(tmp) / "out"
            minify_directory(self.src_dir, out_dir)
            for name in ("index.html", "styles.css", "app.js"):
                orig = (self.src_dir / name).read_bytes()
                minified = (out_dir / name).read_bytes()
                self.assertGreater(len(minified), 0)
                self.assertLess(len(minified), len(orig))

            # Check styles.css kept calc() spacing intact
            css_min = (out_dir / "styles.css").read_text(encoding="utf-8")
            self.assertIn("calc(", css_min)
            self.assertNotIn("calc(100%-", css_min)

            # Check app.js syntax with node --check
            node = shutil.which("node")
            if node is not None:
                proc = subprocess.run(
                    [node, "--check", str(out_dir / "app.js")],
                    capture_output=True,
                    text=True,
                    check=False,
                )
                self.assertEqual(
                    proc.returncode,
                    0,
                    f"node --check failed on minified app.js:\n{proc.stderr}",
                )

    def test_report_outputs_all_targets_and_total(self) -> None:
        text, stats = format_report(self.src_dir)
        self.assertIn("TOTAL", text)
        for name in ("index.html", "styles.css", "app.js"):
            self.assertIn(name, stats)
            self.assertLess(stats[name]["raw_min"], stats[name]["raw_orig"])
            self.assertLess(stats[name]["deflate9_min"], stats[name]["deflate9_orig"])


if __name__ == "__main__":
    unittest.main()
