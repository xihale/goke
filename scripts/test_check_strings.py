#!/usr/bin/env python3
"""Unit tests for scripts/check_strings.py."""

from __future__ import annotations

import io
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

from scripts import check_strings


def _write(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


class CheckStringsTest(unittest.TestCase):
    def test_valid_main_and_debug_references(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            src_root = Path(tmp_dir)
            _write(
                src_root / "main" / "res" / "values" / "strings.xml",
                """<resources>
                    <string name="app_name">Goke</string>
                    <string name="sync_diff_title">Sync Diff</string>
                    <string-array name="weekdays"><item>Mon</item></string-array>
                </resources>""",
            )
            _write(
                src_root / "debug" / "res" / "values" / "strings.xml",
                """<resources>
                    <string name="demo_data_title">Demo</string>
                </resources>""",
            )
            _write(
                src_root / "main" / "java" / "Main.kt",
                "val a = R.string.app_name\nval b = R.array.weekdays\n",
            )
            _write(
                src_root / "debug" / "java" / "DebugHooks.kt",
                "val c = R.string.sync_diff_title\nval d = R.string.demo_data_title\n",
            )

            stdout = io.StringIO()
            with redirect_stdout(stdout):
                code = check_strings.main(["--unused"], src_root=src_root)

            self.assertEqual(code, 0)
            self.assertEqual(stdout.getvalue(), "")

    def test_missing_debug_reference_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            src_root = Path(tmp_dir)
            _write(
                src_root / "main" / "res" / "values" / "strings.xml",
                '<resources><string name="app_name">Goke</string></resources>',
            )
            _write(
                src_root / "main" / "java" / "Main.kt",
                "val a = R.string.app_name\n",
            )
            _write(
                src_root / "debug" / "java" / "DebugHooks.kt",
                "val missing = R.string.debug_missing_key\n",
            )
            _write(
                src_root / "debug" / "res" / "layout" / "debug_panel.xml",
                '<TextView android:text="@string/debug_missing_xml" />',
            )

            stdout = io.StringIO()
            with redirect_stdout(stdout):
                code = check_strings.main([], src_root=src_root)

            self.assertEqual(code, 1)
            output = stdout.getvalue()
            self.assertIn("MISSING string (2):", output)
            self.assertIn("debug_missing_key", output)
            self.assertIn("debug_missing_xml", output)

    def test_main_referencing_debug_only_string_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            src_root = Path(tmp_dir)
            _write(
                src_root / "main" / "res" / "values" / "strings.xml",
                '<resources><string name="app_name">Goke</string></resources>',
            )
            _write(
                src_root / "debug" / "res" / "values" / "strings.xml",
                '<resources><string name="demo_data_title">Demo</string></resources>',
            )
            _write(
                src_root / "main" / "java" / "Main.kt",
                "val a = R.string.app_name\nval bad = R.string.demo_data_title\n",
            )

            stdout = io.StringIO()
            with redirect_stdout(stdout):
                code = check_strings.main([], src_root=src_root)

            self.assertEqual(code, 1)
            output = stdout.getvalue()
            self.assertIn("MISSING string (1):", output)
            self.assertIn("demo_data_title", output)

    def test_unused_reports_across_both_source_sets(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            src_root = Path(tmp_dir)
            _write(
                src_root / "main" / "res" / "values" / "strings.xml",
                """<resources>
                    <string name="used_in_main">Main</string>
                    <string name="used_in_debug_only">Sync Diff</string>
                    <string name="unused_main_key">Unused Main</string>
                </resources>""",
            )
            _write(
                src_root / "debug" / "res" / "values" / "strings.xml",
                """<resources>
                    <string name="used_debug_key">Demo</string>
                    <string name="unused_debug_key">Unused Debug</string>
                </resources>""",
            )
            _write(
                src_root / "main" / "java" / "Main.kt",
                "val a = R.string.used_in_main\n",
            )
            _write(
                src_root / "debug" / "java" / "DebugHooks.kt",
                "val b = R.string.used_in_debug_only\nval c = R.string.used_debug_key\n",
            )

            stdout_quiet = io.StringIO()
            with redirect_stdout(stdout_quiet):
                code_quiet = check_strings.main([], src_root=src_root)
            self.assertEqual(code_quiet, 0)
            self.assertEqual(stdout_quiet.getvalue(), "")

            stdout_unused = io.StringIO()
            with redirect_stdout(stdout_unused):
                code_unused = check_strings.main(["--unused"], src_root=src_root)
            self.assertEqual(code_unused, 0)
            output = stdout_unused.getvalue()
            self.assertIn("UNUSED string (2): unused_debug_key, unused_main_key", output)
            self.assertNotIn("used_in_debug_only", output)

    def test_handles_missing_debug_directory(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            src_root = Path(tmp_dir)
            _write(
                src_root / "main" / "res" / "values" / "strings.xml",
                '<resources><string name="app_name">Goke</string></resources>',
            )
            _write(
                src_root / "main" / "java" / "Main.kt",
                "val a = R.string.app_name\n",
            )

            result = check_strings.check_strings(src_root)
            self.assertEqual(result["missing"], {"string": [], "array": []})
            self.assertEqual(result["unused"], {"string": [], "array": []})

    def test_values_en_parity_scoped_to_main(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            src_root = Path(tmp_dir)
            _write(
                src_root / "main" / "res" / "values" / "strings.xml",
                '<resources><string name="app_name">Goke</string></resources>',
            )
            _write(
                src_root / "main" / "res" / "values-en" / "strings.xml",
                '<resources><string name="app_name">Goke</string></resources>',
            )
            _write(
                src_root / "debug" / "res" / "values" / "strings.xml",
                '<resources><string name="demo_data_title">Demo</string></resources>',
            )
            _write(
                src_root / "main" / "java" / "Main.kt",
                "val a = R.string.app_name\n",
            )
            _write(
                src_root / "debug" / "java" / "DebugHooks.kt",
                "val b = R.string.demo_data_title\n",
            )

            stdout = io.StringIO()
            with redirect_stdout(stdout):
                code = check_strings.main(["--unused"], src_root=src_root)

            self.assertEqual(code, 0)
            self.assertEqual(stdout.getvalue(), "")

    def test_repo_strings_pass_with_unused_flag(self) -> None:
        stdout = io.StringIO()
        with redirect_stdout(stdout):
            code = check_strings.main(["--unused"])
        self.assertEqual(code, 0, msg=stdout.getvalue())
        self.assertNotIn("UNUSED", stdout.getvalue())
        self.assertNotIn("MISSING", stdout.getvalue())


if __name__ == "__main__":
    unittest.main()
