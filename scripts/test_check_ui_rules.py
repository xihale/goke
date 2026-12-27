#!/usr/bin/env python3
"""Unit tests for reduced-motion UI rules in scripts/check_ui_rules.py."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path
from unittest import mock

from scripts import check_ui_rules


class CheckUiRulesReducedMotionTest(unittest.TestCase):
    def _check_snippet(
        self, content: str, filename: str = "SampleScreen.kt"
    ) -> list[tuple[str, str, int, str]]:
        with tempfile.TemporaryDirectory() as tmp_dir:
            root = Path(tmp_dir)
            ui_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "ui"
            screen_path = ui_dir / "screens" / filename
            screen_path.parent.mkdir(parents=True, exist_ok=True)
            screen_path.write_text(content, encoding="utf-8")

            violations: list[tuple[str, str, int, str]] = []
            with (
                mock.patch.object(check_ui_rules, "ROOT", root),
                mock.patch.object(check_ui_rules, "UI_DIR", ui_dir),
            ):
                check_ui_rules.check_kotlin_file(screen_path, violations)
            return violations

    def test_flags_bare_animated_visibility(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo(visible: Boolean) {
                AnimatedVisibility(visible = visible) {
                    Text("hello")
                }
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertIn("no-bare-animated-visibility", rules)

    def test_flags_animated_visibility_missing_exit_or_enter(self) -> None:
        missing_exit = self._check_snippet(
            """
            @Composable
            fun Demo(visible: Boolean) {
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(MintTheme.spec()),
                ) {
                    Text("hello")
                }
            }
            """
        )
        self.assertIn("no-bare-animated-visibility", [v[0] for v in missing_exit])

        missing_enter = self._check_snippet(
            """
            @Composable
            fun Demo(visible: Boolean) {
                AnimatedVisibility(
                    visible = visible,
                    exit = fadeOut(MintTheme.spec()),
                ) {
                    Text("hello")
                }
            }
            """
        )
        self.assertIn("no-bare-animated-visibility", [v[0] for v in missing_enter])

    def test_allows_animated_visibility_with_explicit_enter_and_exit(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo(visible: Boolean) {
                AnimatedVisibility(
                    visible = visible,
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.spec()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.spec()),
                ) {
                    Text("hello")
                }
            }
            """
        )
        self.assertEqual(violations, [])

    def test_flags_bare_expand_and_shrink_vertically(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo(visible: Boolean) {
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(MintTheme.spec()) + expandVertically(),
                    exit = fadeOut(MintTheme.spec()) + shrinkVertically(  ),
                ) {
                    Text("hello")
                }
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-bare-vertical-transition"), 2)

    def test_supports_ui_lint_ok_opt_out(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo(visible: Boolean) {
                // ui-lint-ok: test exemption
                AnimatedVisibility(visible = visible) {
                    Text("hello")
                }
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(MintTheme.spec()) + expandVertically(), // ui-lint-ok: test exemption
                    exit = fadeOut(MintTheme.spec()) + shrinkVertically(), // ui-lint-ok: test exemption
                ) {
                    Text("hello")
                }
            }
            """
        )
        self.assertEqual(violations, [])

    def test_ignores_comments(self) -> None:
        violations = self._check_snippet(
            """
            // AnimatedVisibility(visible = true)
            // expandVertically() shrinkVertically()
            """
        )
        self.assertEqual(violations, [])


class CheckUiRulesComponentPrimitivesTest(unittest.TestCase):
    def _check_component(self, content: str, filename: str) -> list[tuple[str, str, int, str]]:
        with tempfile.TemporaryDirectory() as tmp_dir:
            root = Path(tmp_dir)
            ui_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "ui"
            comp_path = ui_dir / "components" / filename
            comp_path.parent.mkdir(parents=True, exist_ok=True)
            comp_path.write_text(content, encoding="utf-8")

            violations: list[tuple[str, str, int, str]] = []
            with (
                mock.patch.object(check_ui_rules, "ROOT", root),
                mock.patch.object(check_ui_rules, "UI_DIR", ui_dir),
            ):
                check_ui_rules.check_kotlin_file(comp_path, violations)
            return violations

    def test_flags_raw_outlined_text_field_in_feature_component(self) -> None:
        violations = self._check_component(
            """
            @Composable
            fun FeedbackBottomSheet() {
                OutlinedTextField(value = "", onValueChange = {})
            }
            """,
            filename="FeedbackBottomSheet.kt",
        )
        rules = [v[0] for v in violations]
        self.assertIn("no-raw-m3-input", rules)

    def test_exempts_canonical_primitive_files(self) -> None:
        formkit_violations = self._check_component(
            """
            @Composable
            fun TonalField() {
                BasicTextField(value = "", onValueChange = {})
            }
            """,
            filename="FormKit.kt",
        )
        self.assertEqual(formkit_violations, [])

        kit_violations = self._check_component(
            """
            @Composable
            fun MintScreen() {
                DropdownMenu(expanded = false, onDismissRequest = {}) {}
            }
            """,
            filename="Kit.kt",
        )
        self.assertEqual(kit_violations, [])

    def test_supports_opt_out_in_feature_component(self) -> None:
        violations = self._check_component(
            """
            @Composable
            fun OverflowMenu() {
                // ui-lint-ok: legitimate overflow menu
                DropdownMenu(expanded = false, onDismissRequest = {}) {}
            }
            """,
            filename="CourseSheet.kt",
        )
        self.assertEqual(violations, [])


if __name__ == "__main__":
    unittest.main()
