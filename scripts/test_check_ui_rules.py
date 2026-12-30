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

    def _check_snippet_at(self, content: str, rel_subpath: str) -> list[tuple[str, str, int, str]]:
        with tempfile.TemporaryDirectory() as tmp_dir:
            root = Path(tmp_dir)
            ui_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "ui"
            target_path = ui_dir / rel_subpath
            target_path.parent.mkdir(parents=True, exist_ok=True)
            target_path.write_text(content, encoding="utf-8")

            violations: list[tuple[str, str, int, str]] = []
            with (
                mock.patch.object(check_ui_rules, "ROOT", root),
                mock.patch.object(check_ui_rules, "UI_DIR", ui_dir),
            ):
                check_ui_rules.check_kotlin_file(target_path, violations)
            return violations

    def test_flags_raw_dialogs_outside_components(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo() {
                AlertDialog(onDismissRequest = {}, confirmButton = {})
                BasicAlertDialog(onDismissRequest = {}) {}
                Dialog(onDismissRequest = {}) {}
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-raw-alert-dialog"), 3)

    def test_allows_mint_dialogs_and_opt_out_and_components(self) -> None:
        screen_violations = self._check_snippet(
            """
            @Composable
            fun Demo() {
                ConfirmDialog(title = "t", text = "b", confirm = "ok", onConfirm = {}, onDismiss = {})
                MintAlertDialog(onDismissRequest = {}, confirmButton = {})
                // ui-lint-ok: test exemption
                AlertDialog(onDismissRequest = {}, confirmButton = {})
            }
            """
        )
        self.assertEqual(screen_violations, [])

        component_violations = self._check_snippet_at(
            """
            @Composable
            fun CustomDialog() {
                Dialog(onDismissRequest = {}) {}
            }
            """,
            "components/Kit.kt",
        )
        self.assertEqual(component_violations, [])

        feature_component_violations = self._check_snippet_at(
            """
            @Composable
            fun CustomViewer() {
                Dialog(onDismissRequest = {}) {}
            }
            """,
            "components/ImageViewerDialog.kt",
        )
        self.assertEqual([v[0] for v in feature_component_violations], ["no-raw-alert-dialog"])

    def test_flags_legacy_time_and_date_picker_dialogs(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo(ctx: Context) {
                TimePickerDialog(ctx, { _, _, _ -> }, 9, 0, true).show()
                DatePickerDialog(ctx, { _, _, _, _ -> }, 2026, 0, 1).show()
                android.app.TimePickerDialog(ctx, { _, _, _ -> }, 9, 0, true).show()
                android.app.DatePickerDialog(ctx, { _, _, _, _ -> }, 2026, 0, 1).show()
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-legacy-picker-dialog"), 4)

    def test_allows_compose_time_and_date_picker_dlgs(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo() {
                TimePickerDlg(initial = LocalTime.of(9, 0), onDismiss = {}) {}
                DatePickerDlg(initial = LocalDate.now(), onDismiss = {}) {}
                // ui-lint-ok: test exemption
                TimePickerDialog(ctx, { _, _, _ -> }, 9, 0, true).show()
            }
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

    def test_flags_raw_dropdown_menu_and_directs_to_mint_overflow_and_hold_drag(self) -> None:
        violations = self._check_component(
            """
            @Composable
            fun OverflowMenu() {
                DropdownMenu(expanded = false, onDismissRequest = {}) {}
            }
            """,
            filename="CourseSheet.kt",
        )
        self.assertEqual(len(violations), 1)
        rule_id, _rel, _line, message = violations[0]
        self.assertEqual(rule_id, "no-raw-dropdown-menu")
        self.assertIn("HoldDragMenu", message)
        self.assertIn("MintOverflowMenu", message)

    def test_allows_mint_overflow_menu_without_opt_out(self) -> None:
        violations = self._check_component(
            """
            @Composable
            fun OverflowMenu() {
                MintOverflowMenu(expanded = false, onDismissRequest = {}) {}
            }
            """,
            filename="CourseSheet.kt",
        )
        self.assertEqual(violations, [])


class CheckUiRulesWidgetScopeTest(unittest.TestCase):
    def _check_widget_snippet(
        self, content: str, filename: str = "WidgetOverlayActivity.kt"
    ) -> list[tuple[str, str, int, str]]:
        with tempfile.TemporaryDirectory() as tmp_dir:
            root = Path(tmp_dir)
            ui_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "ui"
            widget_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "widget"
            widget_path = widget_dir / filename
            widget_path.parent.mkdir(parents=True, exist_ok=True)
            widget_path.write_text(content, encoding="utf-8")

            violations: list[tuple[str, str, int, str]] = []
            with (
                mock.patch.object(check_ui_rules, "ROOT", root),
                mock.patch.object(check_ui_rules, "UI_DIR", ui_dir),
                mock.patch.object(check_ui_rules, "WIDGET_DIR", widget_dir),
            ):
                check_ui_rules.check_kotlin_file(widget_path, violations)
            return violations

    def test_widget_compose_file_flags_primitives_and_unellipsized_text(self) -> None:
        violations = self._check_widget_snippet(
            """
            @Composable
            fun WidgetEditor(value: String, expanded: Boolean) {
                BasicTextField(value = value, onValueChange = {})
                Text(
                    text = value,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                DropdownMenu(expanded = expanded, onDismissRequest = {}) {}
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertIn("no-screen-basic-text-field", rules)
        self.assertIn("no-unellipsized-constrained-single-line-text", rules)
        self.assertIn("no-raw-dropdown-menu", rules)

    def test_widget_compose_file_passes_when_compliant(self) -> None:
        violations = self._check_widget_snippet(
            """
            class TodoWidgetConfigActivity : ComponentActivity() {
                override fun onCreate(savedInstanceState: Bundle?) {
                    setContent {
                        Text(
                            text = "Today",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            """,
            filename="TodoWidgetConfigActivity.kt",
        )
        self.assertEqual(violations, [])

    def test_discover_ui_kotlin_files_includes_widget_compose_and_skips_remote_views(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            root = Path(tmp_dir)
            ui_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "ui"
            widget_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "widget"
            (ui_dir / "screens").mkdir(parents=True, exist_ok=True)
            widget_dir.mkdir(parents=True, exist_ok=True)

            screen_file = ui_dir / "screens" / "HomeScreen.kt"
            screen_file.write_text("@Composable fun HomeScreen() {}", encoding="utf-8")

            overlay_file = widget_dir / "WidgetOverlayActivity.kt"
            overlay_file.write_text("@Composable fun Overlay() {}", encoding="utf-8")

            config_file = widget_dir / "TodoWidgetConfigActivity.kt"
            config_file.write_text("fun onCreate() { setContent { } }", encoding="utf-8")

            provider_file = widget_dir / "TodoWidgetProvider.kt"
            provider_file.write_text(
                """
                class TodoWidgetProvider {
                    fun logError(e: Exception) {
                        println(e.message)
                    }
                }
                """,
                encoding="utf-8",
            )

            kit_file = widget_dir / "WidgetKit.kt"
            kit_file.write_text(
                """
                object WidgetKit {
                    fun bind(views: RemoteViews) {
                        views.setContentDescription(1, "desc")
                    }
                }
                """,
                encoding="utf-8",
            )

            with (
                mock.patch.object(check_ui_rules, "UI_DIR", ui_dir),
                mock.patch.object(check_ui_rules, "WIDGET_DIR", widget_dir),
            ):
                discovered = check_ui_rules.discover_ui_kotlin_files()

            self.assertEqual(discovered, [screen_file, config_file, overlay_file])


class CheckUiRulesTonalHierarchyTest(unittest.TestCase):
    def _check_snippet(
        self, content: str, rel_subpath: str = "screens/SampleScreen.kt"
    ) -> list[tuple[str, str, int, str]]:
        with tempfile.TemporaryDirectory() as tmp_dir:
            root = Path(tmp_dir)
            ui_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "ui"
            target_path = ui_dir / rel_subpath
            target_path.parent.mkdir(parents=True, exist_ok=True)
            target_path.write_text(content, encoding="utf-8")

            violations: list[tuple[str, str, int, str]] = []
            with (
                mock.patch.object(check_ui_rules, "ROOT", root),
                mock.patch.object(check_ui_rules, "UI_DIR", ui_dir),
            ):
                check_ui_rules.check_kotlin_file(target_path, violations)
            return violations

    def test_flags_outlined_button_and_border_stroke(self) -> None:
        violations = self._check_snippet(
            """
            import androidx.compose.foundation.BorderStroke
            import androidx.compose.material3.OutlinedButton

            @Composable
            fun Demo() {
                OutlinedButton(onClick = {}) {
                    Text("Secondary")
                }
                Surface(
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text("Card")
                }
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-outlined-button"), 1)
        self.assertEqual(rules.count("no-surface-border-stroke"), 1)

    def test_allows_tonal_buttons_modifier_border_comments_and_opt_out(self) -> None:
        violations = self._check_snippet(
            """
            // OutlinedButton(onClick = {}) {}
            // BorderStroke(1.dp, Color.Transparent)
            @Composable
            fun Demo() {
                FilledTonalButton(onClick = {}) {
                    Text("Secondary")
                }
                TextButton(onClick = {}) {
                    Text("Cancel")
                }
                Box(Modifier.border(1.dp, MaterialTheme.colorScheme.primary, CircleShape))
                // ui-lint-ok: tracked separately
                OutlinedButton(onClick = {}) {
                    Text("Exempt")
                }
                Surface(
                    // ui-lint-ok: widget preview frame
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {}
            }
            """
        )
        self.assertEqual(violations, [])


class CheckUiRulesTouchTargetTest(unittest.TestCase):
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

    def test_flags_undersized_icon_button_and_filled_tonal_button(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo() {
                IconButton(onClick = {}, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = null)
                }
                FilledTonalButton(onClick = {}, modifier = Modifier.heightIn(min = 36.dp)) {
                    Text("Drop")
                }
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-undersized-touch-target"), 2)

    def test_flags_undersized_clickable_and_pressable_containers(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo() {
                Box(Modifier.size(22.dp).mintClickable { }) {}
                Row(Modifier.height(32.dp).mintClickable { }) {}
                Surface(modifier = Modifier.heightIn(min = 40.dp).mintPressable { }) {}
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-undersized-touch-target"), 3)

    def test_allows_48dp_default_icon_button_and_outer_wrapper_pattern(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo() {
                IconButton(onClick = {}) {
                    Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = {}, modifier = Modifier.size(48.dp)) {}
                FilledTonalButton(onClick = {}, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Drop")
                }
                Box(Modifier.size(48.dp).mintClickable { }) {
                    Box(Modifier.size(22.dp)) {}
                }
                Box(Modifier.minimumInteractiveComponentSize().mintClickable { }) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
            """
        )
        self.assertEqual(violations, [])

    def test_supports_opt_out_and_ignores_comments(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo() {
                // Box(Modifier.size(22.dp).mintClickable { }) {}
                // ui-lint-ok: test call-level exemption
                IconButton(onClick = {}, modifier = Modifier.size(40.dp)) {}
                Box(
                    Modifier
                        .size(36.dp) // ui-lint-ok: test modifier-level exemption
                        .mintClickable { },
                ) {}
            }
            """
        )
        self.assertEqual(violations, [])

    def test_flags_undersized_button_text_button_outlined_button_and_clickable_text(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo() {
                Button(onClick = {}, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text("Apply")
                }
                TextButton(onClick = {}, modifier = Modifier.height(28.dp)) {
                    Text("Clear")
                }
                OutlinedButton(onClick = {}, modifier = Modifier.heightIn(min = 40.dp)) {
                    Text("Outline")
                }
                Text(
                    "Jump",
                    modifier = Modifier.height(24.dp).mintClickable { },
                )
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-undersized-touch-target"), 4)

    def test_flags_two_argument_size_and_size_in_below_48dp(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo() {
                Box(Modifier.size(width = 36.dp, height = 48.dp).mintClickable { }) {}
                Box(Modifier.size(48.dp, 36.dp).mintClickable { }) {}
                Row(Modifier.sizeIn(minWidth = 36.dp, minHeight = 48.dp).mintClickable { }) {}
                Text(
                    "Link",
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 32.dp).mintClickable { },
                )
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-undersized-touch-target"), 4)

    def test_enforces_rule_on_countdowns_screen(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun CountdownsDemo() {
                Button(onClick = {}, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text("Add")
                }
            }
            """,
            filename="CountdownsScreen.kt",
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-undersized-touch-target"), 1)

    def test_allows_valid_48dp_buttons_text_two_arg_size_and_non_clickable_text(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo() {
                Button(onClick = {}, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Save")
                }
                TextButton(onClick = {}, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Clear")
                }
                Box(Modifier.size(width = 48.dp, height = 48.dp).mintClickable { }) {}
                Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).mintClickable { }) {}
                Text(
                    "Preset",
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).mintClickable { },
                )
                Text("Static label", modifier = Modifier.height(20.dp))
            }
            """
        )
        self.assertEqual(violations, [])

    def test_flags_undersized_hold_drag_menu_root_triggers(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo(options: List<HoldDragOption<Int>>) {
                HoldDragMenu(options = options, onSelect = {}) { expanded ->
                    val tint = if (expanded) Color.Red else Color.Gray
                    Box(Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Flag, null, tint = tint, modifier = Modifier.size(20.dp))
                    }
                }
                HoldDragMenu(options = options, onSelect = {}) {
                    Row(Modifier.heightIn(min = 40.dp)) {
                        Text("Pick")
                    }
                }
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-undersized-touch-target"), 2)

    def test_allows_48dp_hold_drag_menu_outer_wrapper_with_nested_visual_badge(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo(options: List<HoldDragOption<Int>>) {
                HoldDragMenu(options = options, onSelect = {}) { expanded ->
                    val bg =
                        when {
                            expanded -> Color.Red
                            else -> Color.Gray
                        }
                    Box(
                        modifier = Modifier.size(48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier.size(30.dp).background(bg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                // ui-lint-ok: test hold drag menu exemption
                HoldDragMenu(options = options, onSelect = {}) {
                    Box(Modifier.size(40.dp)) {}
                }
            }
            """
        )
        self.assertEqual(violations, [])


class CheckUiRulesNewGuardrailsTest(unittest.TestCase):
    def _check_ui(self, content: str, rel_subpath: str = "screens/SampleScreen.kt"):
        with tempfile.TemporaryDirectory() as tmp_dir:
            root = Path(tmp_dir)
            ui_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "ui"
            target_path = ui_dir / rel_subpath
            target_path.parent.mkdir(parents=True, exist_ok=True)
            target_path.write_text(content, encoding="utf-8")

            violations: list[tuple[str, str, int, str]] = []
            with (
                mock.patch.object(check_ui_rules, "ROOT", root),
                mock.patch.object(check_ui_rules, "UI_DIR", ui_dir),
            ):
                check_ui_rules.check_kotlin_file(target_path, violations)
            return violations

    def test_flags_mint_screen_with_more_than_two_actions(self) -> None:
        violations = self._check_ui(
            """
            @Composable
            fun Demo(onBack: () -> Unit) {
                MintScreen(
                    title = "Demo",
                    onBack = onBack,
                    actions = {
                        IconButton(onClick = {}) {}
                        IconButton(onClick = {}) {}
                        IconButton(onClick = {}) {}
                    },
                ) {}
            }
            """
        )
        self.assertEqual([v[0] for v in violations], ["no-mint-screen-excess-actions"])

    def test_allows_mint_screen_with_two_actions_or_opt_out(self) -> None:
        ok = self._check_ui(
            """
            @Composable
            fun Demo(onBack: () -> Unit) {
                MintScreen(
                    title = "Demo",
                    onBack = onBack,
                    actions = {
                        IconButton(onClick = {}) {}
                        IconButton(onClick = {}) {}
                    },
                ) {}
            }
            """
        )
        self.assertEqual(ok, [])

        opted_out = self._check_ui(
            """
            @Composable
            fun Demo(onBack: () -> Unit) {
                MintScreen(
                    title = "Demo",
                    onBack = onBack,
                    // ui-lint-ok: test exemption
                    actions = {
                        IconButton(onClick = {}) {}
                        IconButton(onClick = {}) {}
                        IconButton(onClick = {}) {}
                    },
                ) {}
            }
            """
        )
        self.assertEqual(opted_out, [])

    def test_flags_custom_mint_dialog_confirmation_and_allows_non_confirm_and_opt_out(self) -> None:
        flagged = self._check_ui(
            """
            @Composable
            fun ConfirmBox(onDismiss: () -> Unit, onConfirm: () -> Unit) {
                MintDialog(onDismissRequest = onDismiss) {
                    Surface {
                        Column {
                            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                            Button(onClick = onConfirm) { Text("OK") }
                        }
                    }
                }
            }
            """
        )
        self.assertEqual([v[0] for v in flagged], ["no-custom-mint-dialog-confirm"])

        opted_out = self._check_ui(
            """
            @Composable
            fun ConfirmBox(onDismiss: () -> Unit, onConfirm: () -> Unit) {
                // ui-lint-ok: test exemption
                MintDialog(onDismissRequest = onDismiss) {
                    Surface {
                        Column {
                            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                            Button(onClick = onConfirm) { Text("OK") }
                        }
                    }
                }
            }
            """
        )
        self.assertEqual(opted_out, [])

        qr_card = self._check_ui(
            """
            @Composable
            fun QrCard(onDismiss: () -> Unit) {
                MintDialog(onDismissRequest = onDismiss) {
                    Surface {
                        Row {
                            TextButton(onClick = {}) { Text("Copy") }
                            TextButton(onClick = {}) { Text("Save") }
                        }
                    }
                }
            }
            """,
            rel_subpath="components/CuteQrCode.kt",
        )
        self.assertEqual(qr_card, [])

        canonical = self._check_ui(
            """
            @Composable
            fun MintAlertDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
                MintDialog(onDismissRequest = onDismiss) {
                    Surface {
                        TextButton(onClick = onDismiss) {}
                        Button(onClick = onConfirm) {}
                    }
                }
            }
            """,
            rel_subpath="components/FormKit.kt",
        )
        self.assertEqual(canonical, [])

    def test_flags_filled_button_in_mint_alert_dialog_actions(self) -> None:
        flagged = self._check_ui(
            """
            @Composable
            fun BatchConfirm(onDismiss: () -> Unit, onConfirm: () -> Unit) {
                MintAlertDialog(
                    onDismissRequest = onDismiss,
                    title = { Text("Confirm") },
                    confirmButton = {
                        Button(onClick = onConfirm) {
                            Text("Submit")
                        }
                    },
                    dismissButton = {
                        Button(onClick = onDismiss) {
                            Text("Cancel")
                        }
                    },
                )
            }
            """
        )
        self.assertEqual(
            [v[0] for v in flagged],
            ["no-filled-button-in-alert-dialog", "no-filled-button-in-alert-dialog"],
        )

    def test_allows_text_button_comments_body_button_and_opt_out_in_mint_alert_dialog(self) -> None:
        allowed = self._check_ui(
            """
            @Composable
            fun CompliantDialogs(onDismiss: () -> Unit, onConfirm: () -> Unit) {
                MintAlertDialog(
                    onDismissRequest = onDismiss,
                    title = { Text("Confirm") },
                    text = {
                        Button(onClick = {}) { Text("Body action") }
                    },
                    confirmButton = {
                        // Button(onClick = onConfirm) { Text("Commented") }
                        TextButton(onClick = onConfirm) { Text("Submit") }
                    },
                    dismissButton = {
                        TextButton(onClick = onDismiss) { Text("Cancel") }
                    },
                )
                MintAlertDialog(
                    onDismissRequest = onDismiss,
                    confirmButton = {
                        // ui-lint-ok: test exemption
                        Button(onClick = onConfirm) { Text("Exempt") }
                    },
                )
                // ui-lint-ok: test dialog-level exemption
                MintAlertDialog(
                    onDismissRequest = onDismiss,
                    dismissButton = {
                        Button(onClick = onDismiss) { Text("Exempt") }
                    },
                )
            }
            """
        )
        self.assertEqual(allowed, [])

    def test_flags_course_color_bypass_and_allows_resolve_and_non_course(self) -> None:
        flagged = self._check_ui(
            """
            @Composable
            fun HitRow(hit: GlobalSearchHit) {
                val bg = MintTheme.colors.bg(hit.course?.colorIndex ?: 0)
                val fg = MintTheme.colors.fg(course.colorIndex)
            }
            """
        )
        self.assertEqual(
            [v[0] for v in flagged],
            ["no-course-color-bypass", "no-course-color-bypass"],
        )

        allowed = self._check_ui(
            """
            @Composable
            fun HitRow(hit: GlobalSearchHit, currentList: TaskList) {
                val bg = MintTheme.colors.resolveBg(hit.course?.colorIndex ?: 0, hit.course?.customColor)
                val fg = MintTheme.colors.resolveFg(hit.course?.colorIndex ?: 0, hit.course?.customColor)
                val listFg = MintTheme.colors.fg(currentList.colorIndex)
                val opted = MintTheme.colors.bg(course.colorIndex) // ui-lint-ok: test exemption
            }
            """
        )
        self.assertEqual(allowed, [])


class CheckUiRulesMotionTokensTest(unittest.TestCase):
    def _check_motion(
        self, content: str, rel_subpath: str = "screens/SampleScreen.kt"
    ) -> list[tuple[str, str, int, str]]:
        with tempfile.TemporaryDirectory() as tmp_dir:
            root = Path(tmp_dir)
            ui_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "ui"
            target_path = ui_dir / rel_subpath
            target_path.parent.mkdir(parents=True, exist_ok=True)
            target_path.write_text(content, encoding="utf-8")

            violations: list[tuple[str, str, int, str]] = []
            with (
                mock.patch.object(check_ui_rules, "ROOT", root),
                mock.patch.object(check_ui_rules, "UI_DIR", ui_dir),
            ):
                check_ui_rules.check_motion_rules(target_path, violations)
            return violations

    def test_flags_fade_variable_prefixes_with_spatial_tokens_and_allows_effects_and_opt_out(
        self,
    ) -> None:
        flagged = self._check_motion(
            """
            @Composable
            fun Demo(reduce: Boolean) {
                val fadeSpec = MintTheme.spec<Float>()
                val fadeInSpec = MintTheme.layoutSettle<Float>()
                val summaryFadeSpec = MintTheme.gestureSettleSpec<Float>(reduce)
                Modifier.animateItem(
                    fadeInSpec = MintTheme.spec(),
                    placementSpec = MintTheme.spec(),
                    fadeOutSpec = MintTheme.press(),
                )
            }
            """
        )
        self.assertEqual(
            [v[0] for v in flagged],
            ["no-spatial-token-for-effects"] * 5,
        )

        allowed = self._check_motion(
            """
            @Composable
            fun Demo() {
                val fadeSpec = MintTheme.effects<Float>()
                val fadeInSpec = MintTheme.fastEffects<Float>()
                val fadeOutSpec = MintTheme.fastEffects<Float>()
                Modifier.animateItem(
                    fadeInSpec = MintTheme.effects(),
                    placementSpec = MintTheme.spec(),
                    fadeOutSpec = MintTheme.fastEffects(),
                )
                // ui-lint-ok: test exemption
                val legacyFadeSpec = MintTheme.spec<Float>()
            }
            """
        )
        self.assertEqual(allowed, [])

    def test_flags_expanded_spatial_tokens_in_fades_and_colors(self) -> None:
        flagged = self._check_motion(
            """
            @Composable
            fun Demo(reduce: Boolean) {
                fadeIn(MintTheme.layoutSettle())
                fadeOut(MintTheme.layoutSettleSpec(reduce))
                fadeIn(MintTheme.gestureSettleSpec(reduce))
                fadeOut(MintTheme.liquidGlideSpec(reduce))
                fadeIn(MintTheme.overlayEnterSpec(reduce))
                fadeOut(MintTheme.routeSettleSpec(reduce))
                fadeIn(MintTheme.pressSpec(reduce))
                fadeOut(MintTheme.expressivePopSpec(reduce))
                animateColorAsState(
                    targetValue = Color.Red,
                    animationSpec = MintTheme.tuckExitSpec(reduce),
                )
            }
            """
        )
        self.assertEqual(
            [v[0] for v in flagged],
            ["no-spatial-token-for-effects"] * 9,
        )

        opted_out = self._check_motion(
            """
            @Composable
            fun Demo(reduce: Boolean) {
                fadeIn(MintTheme.layoutSettle()) // ui-lint-ok: test exemption
                fadeOut(MintTheme.routeSettleSpec(reduce)) // ui-lint-ok: test exemption
            }
            """
        )
        self.assertEqual(opted_out, [])

    def test_flags_effects_tokens_on_slides_and_scales_and_allows_spatial_and_opt_out(self) -> None:
        flagged = self._check_motion(
            """
            @Composable
            fun Demo() {
                val slideSpec = MintTheme.fastEffects<IntOffset>()
                val fastEffectsIntOffset = MintTheme.fastEffects<IntOffset>()
                slideInHorizontally(MintTheme.fastEffects()) { it / 2 }
                slideOutVertically(MintTheme.effects()) { -it / 2 }
                scaleIn(MintTheme.effects())
                scaleOut(MintTheme.fastEffects())
            }
            """
        )
        self.assertEqual(
            [v[0] for v in flagged],
            ["no-effects-token-for-spatial"] * 6,
        )

        allowed = self._check_motion(
            """
            @Composable
            fun Demo() {
                val slideSpec = MintTheme.press<IntOffset>()
                slideInHorizontally(MintTheme.spec()) { it / 2 }
                slideOutVertically(MintTheme.press()) { -it / 2 }
                scaleIn(MintTheme.expressivePop())
                scaleOut(MintTheme.tuckExit())
                // ui-lint-ok: test exemption
                val legacySlide = MintTheme.fastEffects<IntOffset>()
                slideInVertically(MintTheme.fastEffects()) { it } // ui-lint-ok: test exemption
            }
            """
        )
        self.assertEqual(allowed, [])

    def test_flags_unguarded_animated_content_size_transform_variants(self) -> None:
        missing_spec = self._check_motion(
            """
            @Composable
            fun Demo(state: Int) {
                AnimatedContent(targetState = state) { Text("$it") }
            }
            """
        )
        self.assertEqual(
            [v[0] for v in missing_spec], ["no-unguarded-animated-content-size-transform"]
        )

        missing_using = self._check_motion(
            """
            @Composable
            fun Demo(state: Int) {
                val fadeSpec = MintTheme.effects<Float>()
                AnimatedContent(
                    targetState = state,
                    transitionSpec = { fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec) },
                ) { Text("$it") }
            }
            """
        )
        self.assertEqual(
            [v[0] for v in missing_using],
            ["no-unguarded-animated-content-size-transform"],
        )

        reduce_missing_using = self._check_motion(
            """
            @Composable
            fun Demo(state: Int, reduce: Boolean) {
                val fadeSpec = MintTheme.effects<Float>()
                val sizeSpec = MintTheme.spec<IntSize>()
                AnimatedContent(
                    targetState = state,
                    transitionSpec = {
                        if (reduce) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            (fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)).using(
                                SizeTransform(clip = false) { _, _ -> sizeSpec },
                            )
                        }
                    },
                ) { Text("$it") }
            }
            """
        )
        self.assertEqual(
            [v[0] for v in reduce_missing_using],
            ["no-unguarded-animated-content-size-transform"],
        )

        bare_size_transform = self._check_motion(
            """
            @Composable
            fun Demo(state: Int) {
                val fadeSpec = MintTheme.effects<Float>()
                AnimatedContent(
                    targetState = state,
                    transitionSpec = {
                        (fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)) using
                            SizeTransform(clip = false)
                    },
                ) { Text("$it") }
            }
            """
        )
        self.assertEqual(
            [v[0] for v in bare_size_transform],
            ["no-unguarded-animated-content-size-transform"],
        )

        uncontrolled_size_transform = self._check_motion(
            """
            @Composable
            fun Demo(state: Int, customSpec: FiniteAnimationSpec<IntSize>) {
                val fadeSpec = MintTheme.effects<Float>()
                AnimatedContent(
                    targetState = state,
                    transitionSpec = {
                        (fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)).using(
                            SizeTransform(clip = false) { _, _ -> customSpec },
                        )
                    },
                ) { Text("$it") }
            }
            """
        )
        self.assertEqual(
            [v[0] for v in uncontrolled_size_transform],
            ["no-unguarded-animated-content-size-transform"],
        )

    def test_allows_guarded_animated_content_and_opt_out(self) -> None:
        allowed = self._check_motion(
            """
            @Composable
            fun Demo(state: Int, reduce: Boolean) {
                val fadeSpec = MintTheme.effects<Float>()
                val sizeSpec = MintTheme.spec<IntSize>()
                AnimatedContent(
                    targetState = state,
                    transitionSpec = {
                        (fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)).using(null)
                    },
                ) { Text("$it") }
                AnimatedContent(
                    targetState = state,
                    transitionSpec = {
                        if (reduce) {
                            (EnterTransition.None togetherWith ExitTransition.None).using(null)
                        } else {
                            (fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)).using(
                                SizeTransform(clip = false) { _, _ -> sizeSpec },
                            )
                        }
                    },
                ) { Text("$it") }
                AnimatedContent(
                    targetState = state,
                    transitionSpec = {
                        val transition =
                            if (reduce) {
                                fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)
                            } else {
                                fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)
                            }
                        transition.using(if (reduce) null else SizeTransform(clip = true) { _, _ -> sizeSpec })
                    },
                ) { Text("$it") }
                // ui-lint-ok: test exemption
                AnimatedContent(targetState = state) { Text("$it") }
                AnimatedContent(
                    targetState = state,
                    // ui-lint-ok: test exemption
                    transitionSpec = { fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec) },
                ) { Text("$it") }
                AnimatedContent(
                    targetState = state,
                    transitionSpec = {
                        (fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)) using
                            SizeTransform(clip = false) // ui-lint-ok: test exemption
                    },
                ) { Text("$it") }
            }
            """
        )
        self.assertEqual(allowed, [])

    def test_flags_unguarded_infinite_transition_and_allows_reduce_guard_or_opt_out(self) -> None:
        flagged = self._check_motion(
            """
            @Composable
            fun Demo() {
                val reduce = LocalReduceMotion.current
                val transition = rememberInfiniteTransition(label = "pulse")
            }
            """,
            rel_subpath="screens/SampleScreen.kt",
        )
        self.assertEqual([v[0] for v in flagged], ["no-unguarded-infinite-transition"])

        flagged_component = self._check_motion(
            """
            @Composable
            fun Spinner() {
                val transition = rememberInfiniteTransition(label = "spin")
            }
            """,
            rel_subpath="components/Spinner.kt",
        )
        self.assertEqual([v[0] for v in flagged_component], ["no-unguarded-infinite-transition"])

        allowed = self._check_motion(
            """
            @Composable
            fun Demo() {
                // rememberInfiniteTransition(label = "commented")
                val reduce = LocalReduceMotion.current
                if (!reduce) {
                    val transition = rememberInfiniteTransition(label = "guarded-if")
                }
                if (LocalReduceMotion.current) {
                    Text("static")
                } else {
                    val transition = rememberInfiniteTransition(label = "guarded-else")
                }
                // ui-lint-ok: test exemption
                val optedOut = rememberInfiniteTransition(label = "opt-out")
            }
            """,
            rel_subpath="screens/SampleScreen.kt",
        )
        self.assertEqual(allowed, [])

    def test_flags_unguarded_indeterminate_progress_indicators(self) -> None:
        flagged = self._check_motion(
            """
            @Composable
            fun Loader() {
                CircularProgressIndicator()
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            """,
            rel_subpath="components/Loader.kt",
        )
        self.assertEqual(
            [v[0] for v in flagged],
            ["no-unguarded-indeterminate-progress-indicator"] * 3,
        )

        allowed_in_components = self._check_motion(
            """
            @Composable
            fun CompliantLoader(ratio: Float) {
                // CircularProgressIndicator()
                MintProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                MintLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                CircularProgressIndicator(progress = { ratio }, modifier = Modifier.size(20.dp))
                CircularProgressIndicator({ ratio })
                LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth())
                // ui-lint-ok: canonical reduced-motion wrapper
                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                // ui-lint-ok: canonical reduced-motion wrapper
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            """,
            rel_subpath="components/Kit.kt",
        )
        self.assertEqual(allowed_in_components, [])

        screen_level_flagged = self._check_motion(
            """
            @Composable
            fun LegacyScreen() {
                CircularProgressIndicator()
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            """,
            rel_subpath="screens/LegacyScreen.kt",
        )
        self.assertEqual(
            [v[0] for v in screen_level_flagged],
            ["no-unguarded-indeterminate-progress-indicator"] * 2,
        )

        screen_level_allowed = self._check_motion(
            """
            @Composable
            fun CompliantScreen(ratio: Float) {
                MintProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                MintLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth())
            }
            """,
            rel_subpath="screens/CompliantScreen.kt",
        )
        self.assertEqual(screen_level_allowed, [])

    def test_flags_unguarded_predictive_back_handler(self) -> None:
        violations = self._check_motion(
            """
            @Composable
            fun Demo(enabled: Boolean, reduce: Boolean) {
                PredictiveBackHandler(enabled = enabled) { progress ->
                    try {
                        progress.collect { event ->
                            predictiveProgress.snapTo(event.progress)
                        }
                        onDismiss()
                    } catch (e: CancellationException) {
                        if (!reduce) predictiveProgress.animateTo(0f, MintTheme.pressSpec(reduce))
                        throw e
                    }
                }
            }
            """
        )
        self.assertEqual([v[0] for v in violations], ["no-unguarded-predictive-back"])

    def test_allows_guarded_predictive_back_handler_and_opt_out(self) -> None:
        violations = self._check_motion(
            """
            @Composable
            fun Demo(enabled: Boolean, currentReduce: Boolean) {
                PredictiveBackHandler(enabled = enabled) { progress ->
                    progress.collect { event ->
                        if (currentReduce) {
                            predictiveProgress.snapTo(0f)
                        } else {
                            predictiveProgress.snapTo(event.progress)
                        }
                    }
                    onDismiss()
                }
                PredictiveBackHandler(enabled = enabled) { progress ->
                    if (!currentReduce) {
                        progress.collect { event ->
                            predictiveProgress.snapTo(event.progress)
                        }
                    }
                    onDismiss()
                }
                // ui-lint-ok: intentional custom back handling
                PredictiveBackHandler(enabled = enabled) { progress ->
                    progress.collect { event ->
                        predictiveProgress.snapTo(event.progress)
                    }
                    onDismiss()
                }
            }
            """
        )
        self.assertEqual(violations, [])

    def test_flags_bare_default_spec_compose_animations(self) -> None:
        violations = self._check_motion(
            """
            @Composable
            fun Demo(active: Boolean, color: Color) {
                val a by animateFloatAsState(if (active) 1f else 0f, label = "a")
                val c by animateColorAsState(color)
                val d by animateDpAsState(targetValue = 12.dp)
                Box(Modifier.animateContentSize())
                Crossfade(targetState = active) { Text("$it") }
                val enter = fadeIn() + scaleIn(initialScale = 0.9f) + expandVertically(expandFrom = Alignment.Top)
                val exit = fadeOut(targetAlpha = 0f) + slideOutHorizontally(targetOffsetX = { it })
                LaunchedEffect(active) {
                    progress.animateTo(1f)
                }
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-bare-animation-spec"), 11)

    def test_allows_explicit_spec_compose_animations_and_opt_out(self) -> None:
        violations = self._check_motion(
            """
            @Composable
            fun Demo(active: Boolean, color: Color) {
                val a by animateFloatAsState(if (active) 1f else 0f, MintTheme.spec(), label = "a")
                val c by animateColorAsState(targetValue = color, animationSpec = MintTheme.fastEffects())
                val d by animateDpAsState(12.dp, MintTheme.spec())
                Box(Modifier.animateContentSize(MintTheme.spec()))
                Crossfade(targetState = active, animationSpec = MintTheme.effects()) { Text("$it") }
                val enter = fadeIn(MintTheme.fastEffects()) + scaleIn(MintTheme.spec(), initialScale = 0.9f)
                val exit = fadeOut(animationSpec = MintTheme.fastEffects()) + slideOutHorizontally(MintTheme.spec())
                LaunchedEffect(active) {
                    progress.animateTo(1f, MintTheme.spec())
                }
                // ui-lint-ok: test exemption
                val exempted by animateFloatAsState(if (active) 1f else 0f)
            }
            """
        )
        self.assertEqual(violations, [])

    def test_flags_adhoc_exponential_decay_outside_theme_and_allows_theme_and_opt_out(self) -> None:
        flagged = self._check_motion(
            """
            @Composable
            fun ImageViewer() {
                val panDecay = remember { exponentialDecay<Offset>(frictionMultiplier = 1.8f) }
                val scalarDecay = remember { exponentialDecay(frictionMultiplier = 2.0f) }
            }
            """,
            rel_subpath="components/ImageViewerDialog.kt",
        )
        self.assertEqual([v[0] for v in flagged], ["no-adhoc-motion-spec", "no-adhoc-motion-spec"])

        in_theme = self._check_motion(
            """
            object MintTheme {
                fun <T> panDecaySpec(): DecayAnimationSpec<T> = exponentialDecay(frictionMultiplier = 1.8f)
            }
            """,
            rel_subpath="theme/Theme.kt",
        )
        self.assertEqual(in_theme, [])

        opted_out = self._check_motion(
            """
            @Composable
            fun ImageViewer() {
                // ui-lint-ok: custom physics test
                val panDecay = remember { exponentialDecay<Offset>(frictionMultiplier = 1.8f) }
                val tokenDecay = remember { MintTheme.panDecaySpec<Offset>() }
            }
            """,
            rel_subpath="components/ImageViewerDialog.kt",
        )
        self.assertEqual(opted_out, [])

    def test_flags_bare_animate_scroll_to_page_and_allows_explicit_spec_and_opt_out(self) -> None:
        flagged = self._check_motion(
            """
            @Composable
            fun MonthPager(pager: PagerState, target: Int) {
                LaunchedEffect(target) {
                    pager.animateScrollToPage(target)
                    pager.animateScrollToPage(target, 0f)
                }
            }
            """
        )
        self.assertEqual(
            [v[0] for v in flagged], ["no-bare-animation-spec", "no-bare-animation-spec"]
        )

        allowed = self._check_motion(
            """
            @Composable
            fun MonthPager(pager: PagerState, target: Int) {
                val pagerSpec = MintTheme.spec<Float>()
                LaunchedEffect(target) {
                    pager.animateScrollToPage(target, animationSpec = pagerSpec)
                    pager.animateScrollToPage(target, 0f, pagerSpec)
                    // ui-lint-ok: test pager exemption
                    pager.animateScrollToPage(target)
                }
            }
            """
        )
        self.assertEqual(allowed, [])

    def test_flags_uncached_animated_visibility_exit_reads(self) -> None:
        violations = self._check_motion(
            """
            @Composable
            fun Demo(
                lastError: String?,
                personSwitcher: Switcher?,
                relatedTodos: List<String>,
                clashes: List<String>,
            ) {
                AnimatedVisibility(
                    visible = lastError != null,
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                ) {
                    lastError?.let { err -> Text(err) }
                }
                AnimatedVisibility(
                    visible = personSwitcher != null && personSwitcher.people.size > 1,
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
                ) {
                    val switcher = personSwitcher ?: return@AnimatedVisibility
                    Text(switcher.selected)
                }
                AnimatedVisibility(
                    visible = relatedTodos.isNotEmpty(),
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                ) {
                    relatedTodos.forEach { Text(it) }
                }
                AnimatedVisibility(
                    visible = clashes.isNotEmpty(),
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                ) {
                    clashes.take(4).forEach { Text(it) }
                }
            }
            """
        )
        self.assertEqual([v[0] for v in violations], ["no-uncached-animated-visibility-exit"] * 4)

    def test_allows_cached_animated_visibility_exits_and_opt_out(self) -> None:
        violations = self._check_motion(
            """
            @Composable
            fun Demo(
                lastError: String?,
                clashes: List<String>,
                activeWeeks: Set<Int>,
            ) {
                val cachedError = remember { mutableStateOf(lastError) }
                val shownError = lastError ?: cachedError.value
                AnimatedVisibility(
                    visible = lastError != null,
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                ) {
                    val err = lastError ?: cachedError.value ?: return@AnimatedVisibility
                    Text(err)
                }
                val cachedClashes = remember { mutableStateOf(clashes) }
                AnimatedVisibility(
                    visible = clashes.isNotEmpty(),
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                ) {
                    val shown = clashes.ifEmpty { cachedClashes.value }
                    shown.forEach { Text(it) }
                }
                AnimatedVisibility(
                    visible = activeWeeks.isNotEmpty(),
                    enter = fadeIn(MintTheme.fastEffects()),
                    exit = fadeOut(MintTheme.fastEffects()),
                ) {
                    Button(onClick = { activeWeeks.toString() }) { Text("Clear") }
                }
                // ui-lint-ok: intentional uncached exit
                AnimatedVisibility(
                    visible = lastError != null,
                    enter = fadeIn(MintTheme.effects()),
                    exit = fadeOut(MintTheme.fastEffects()),
                ) {
                    lastError?.let { Text(it) }
                }
            }
            """
        )
        self.assertEqual(violations, [])

    def test_flags_uncached_lazy_items_inside_animated_visibility_and_allows_cached(self) -> None:
        flagged = self._check_motion(
            """
            @Composable
            fun Demo(
                uploadedPhotos: List<String>,
                attachments: List<String>,
                namedItems: List<String>,
            ) {
                AnimatedVisibility(
                    visible = uploadedPhotos.isNotEmpty(),
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                ) {
                    LazyRow {
                        items(uploadedPhotos, key = { it }) { item -> Text(item) }
                    }
                }
                AnimatedVisibility(
                    visible = attachments.isNotEmpty(),
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                ) {
                    LazyRow {
                        itemsIndexed(attachments) { _, item -> Text(item) }
                    }
                }
                AnimatedVisibility(
                    visible = namedItems.isNotEmpty(),
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                ) {
                    LazyRow {
                        items(items = namedItems) { item -> Text(item) }
                    }
                }
            }
            """
        )
        self.assertEqual([v[0] for v in flagged], ["no-uncached-animated-visibility-exit"] * 3)

        allowed = self._check_motion(
            """
            @Composable
            fun Demo(uploadedPhotos: List<String>) {
                val cached = remember { mutableStateOf(uploadedPhotos) }
                val shown = uploadedPhotos.ifEmpty { cached.value }
                AnimatedVisibility(
                    visible = uploadedPhotos.isNotEmpty(),
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                ) {
                    LazyRow {
                        items(shown, key = { it }) { item -> Text(item) }
                    }
                }
                AnimatedVisibility(
                    visible = uploadedPhotos.isNotEmpty(),
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                ) {
                    LazyRow {
                        // ui-lint-ok: intentional uncached list
                        items(uploadedPhotos, key = { it }) { item -> Text(item) }
                    }
                }
            }
            """
        )
        self.assertEqual(allowed, [])

    def test_flags_early_return_in_mint_content_swap_and_allows_opt_out_or_handler_return(
        self,
    ) -> None:
        flagged = self._check_motion(
            """
            @Composable
            fun Demo(stage: String, parsed: String?, plan: String?) {
                MintContentSwap(targetState = stage, label = "parse") { s ->
                    Column {
                        if (s == "READY") {
                            val item = parsed ?: return@Column
                            Text(item)
                        }
                    }
                }
                MintContentSwap(targetState = plan != null, label = "plan") { hasPlan ->
                    if (hasPlan) {
                        val activePlan = plan ?: return@MintContentSwap
                        Text(activePlan)
                    }
                }
            }
            """
        )
        self.assertEqual([v[0] for v in flagged], ["no-early-return-in-mint-content-swap"] * 2)

        allowed = self._check_motion(
            """
            @Composable
            fun Demo(stage: String, parsed: String?, dayOverride: String?) {
                MintContentSwap(targetState = stage, label = "handler") { _ ->
                    Column {
                        TextButton(
                            onClick = {
                                val ov = dayOverride ?: return@TextButton
                                println(ov)
                            },
                        ) { Text("Revert") }
                    }
                }
                MintContentSwap(targetState = stage, label = "opt-out-line") { _ ->
                    Column {
                        // ui-lint-ok: intentional early return
                        val item = parsed ?: return@Column
                        Text(item)
                    }
                }
                // ui-lint-ok: intentional swap opt-out
                MintContentSwap(targetState = stage, label = "opt-out-swap") { _ ->
                    val item = parsed ?: return@MintContentSwap
                    Text(item)
                }
            }
            """
        )
        self.assertEqual(allowed, [])

    def test_flags_unguarded_zero_animatable_overlay_and_allows_guarded_or_opt_out(self) -> None:
        flagged = self._check_motion(
            """
            @Composable
            fun Overlay(visible: Boolean) {
                val progress = remember { Animatable(0f) }
                val scrimAlpha = remember { Animatable(0f) }
                val overlayProgress = remember(visible) { Animatable(0f) }
            }
            """
        )
        self.assertEqual(
            [v[0] for v in flagged],
            ["no-unguarded-zero-animatable-overlay"] * 3,
        )

        allowed = self._check_motion(
            """
            @Composable
            fun Overlay(visible: Boolean, reduce: Boolean) {
                val progress = remember { Animatable(if (reduce && visible) 1f else 0f) }
                val predictiveProgress = remember { Animatable(0f) }
                val dragOffsetY = remember { Animatable(0f) }
                // ui-lint-ok: starts hidden until user gesture
                val overlayAlpha = remember { Animatable(0f) }
            }
            """
        )
        self.assertEqual(allowed, [])


class CheckUiRulesTonalSurfaceAndCardNestingTest(unittest.TestCase):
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

    def test_flags_modifier_border_on_non_swatch_surface(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun PreviewCard() {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, scheme.outlineVariant, RoundedCornerShape(12.dp)),
                ) {}
                Box(
                    Modifier.border(
                        width = 0.8.dp,
                        color = scheme.outline,
                        shape = RoundedCornerShape(10.dp),
                    ),
                )
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-modifier-border-surface"), 2)

    def test_allows_circle_shape_swatches_and_modifier_border_opt_out(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun SwatchesAndFocusRing(focused: Boolean) {
                Box(Modifier.size(24.dp).border(2.dp, scheme.onSurface, CircleShape))
                Box(
                    Modifier
                        .size(28.dp)
                        .border(
                            1.dp,
                            scheme.outlineVariant,
                            CircleShape,
                        ),
                )
                // ui-lint-ok: focus ring
                Box(Modifier.border(1.5.dp, scheme.primary, RoundedCornerShape(12.dp)))
                Box(Modifier.border(2.dp, scheme.primary, RoundedCornerShape(14.dp))) // ui-lint-ok: drag outline
            }
            """
        )
        self.assertEqual(violations, [])

    def test_flags_nested_mint_card(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun NestedCards() {
                MintCard(color = scheme.errorContainer) {
                    Column {
                        MintCard(color = scheme.surfaceContainerLowest) {
                            Text("inner")
                        }
                    }
                }
                MintCard {
                    MintCard {
                        Text("nested no-parens")
                    }
                }
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules.count("no-nested-mint-card"), 2)

    def test_allows_sibling_mint_cards_comments_and_opt_out(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun FlatCards() {
                MintCard {
                    // MintCard { Text("commented out") }
                    Text("first")
                }
                MintCard {
                    Text("second")
                }
                MintCard {
                    // ui-lint-ok: intentional nested card
                    MintCard {
                        Text("exempt inner")
                    }
                }
                // ui-lint-ok: intentional nested card
                MintCard {
                    MintCard {
                        Text("exempt outer")
                    }
                }
            }
            """
        )
        self.assertEqual(violations, [])


class CheckUiRulesMintSheetOverlayTest(unittest.TestCase):
    def _check_file(self, rel_path: str, content: str) -> list[tuple[str, str, int, str]]:
        with tempfile.TemporaryDirectory() as tmp_dir:
            root = Path(tmp_dir)
            ui_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "ui"
            target = root / rel_path
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(content, encoding="utf-8")

            violations: list[tuple[str, str, int, str]] = []
            with (
                mock.patch.object(check_ui_rules, "ROOT", root),
                mock.patch.object(check_ui_rules, "UI_DIR", ui_dir),
            ):
                check_ui_rules.check_kotlin_file(target, violations)
            return violations

    def test_flags_unqualified_and_qualified_mint_sheet_overlay_outside_form_kit(self) -> None:
        violations = self._check_file(
            "app/src/main/java/app/goke/ui/screens/SampleScreen.kt",
            """
            @Composable
            fun Demo(visible: Boolean) {
                MintSheetOverlay(visible = visible, onDismissRequest = {}) {}
                app.goke.ui.components.MintSheetOverlay(visible = visible, onDismissRequest = {}) {}
            }
            """,
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules, ["no-direct-mint-sheet-overlay", "no-direct-mint-sheet-overlay"])

    def test_allows_mint_sheet_overlay_in_form_kit_and_with_opt_out(self) -> None:
        in_form_kit = self._check_file(
            "app/src/main/java/app/goke/ui/components/FormKit.kt",
            """
            @Composable
            fun Demo(visible: Boolean) {
                MintSheetOverlay(visible = visible, onDismissRequest = {}) {}
            }
            """,
        )
        self.assertEqual(in_form_kit, [])

        exempted = self._check_file(
            "app/src/main/java/app/goke/ui/screens/QuickAddBar.kt",
            """
            @Composable
            fun Demo(visible: Boolean) {
                // ui-lint-ok: non-sheet quick-add composer overlay
                app.goke.ui.components.MintSheetOverlay(visible = visible, onDismissRequest = {}) {}
            }
            """,
        )
        self.assertEqual(exempted, [])


class CheckUiRulesRawExceptionTest(unittest.TestCase):
    def _check_file(self, rel_path: str, content: str) -> list[tuple[str, str, int, str]]:
        with tempfile.TemporaryDirectory() as tmp_dir:
            root = Path(tmp_dir)
            ui_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "ui"
            target = root / rel_path
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(content, encoding="utf-8")

            violations: list[tuple[str, str, int, str]] = []
            with (
                mock.patch.object(check_ui_rules, "ROOT", root),
                mock.patch.object(check_ui_rules, "UI_DIR", ui_dir),
            ):
                check_ui_rules.check_kotlin_file(target, violations)
            return violations

    def test_flags_failure_and_exception_or_null_message_reads(self) -> None:
        violations = self._check_file(
            "app/src/main/java/app/goke/ui/components/CaptchaRecovery.kt",
            """
            fun handle(result: Result<Unit>, failure: Throwable?) {
                val a = failure?.message
                val b = failure.message
                val c = result.exceptionOrNull()?.message
                val d = result.exceptionOrNull().message
            }
            """,
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules, ["no-raw-exception-message"] * 4)

    def test_allows_mapped_errors_opt_out_and_error_message_mapper(self) -> None:
        allowed = self._check_file(
            "app/src/main/java/app/goke/ui/components/CaptchaRecovery.kt",
            """
            fun handle(ctx: Context, result: Result<Unit>, failure: Throwable?) {
                val mappedA = ErrorMessageMapper.mapJxfwMessage(ctx, failure)
                val mappedB = ErrorMessageMapper.mapMessage(ctx, result.exceptionOrNull())
                // ui-lint-ok: diagnostic copy payload
                val diagA = failure?.message
                val diagB = result.exceptionOrNull()?.message // ui-lint-ok: diagnostic copy payload
            }
            """,
        )
        self.assertEqual(allowed, [])

        mapper_file = self._check_file(
            "app/src/main/java/app/goke/ui/components/ErrorMessageMapper.kt",
            """
            fun map(result: Result<Unit>, failure: Throwable?): String? {
                return failure?.message ?: result.exceptionOrNull()?.message
            }
            """,
        )
        self.assertEqual(mapper_file, [])


class CheckUiRulesConstrainedButtonTextTest(unittest.TestCase):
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

    def test_flags_unellipsized_single_line_text_inside_weight_buttons(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo() {
                Row {
                    FilledTonalButton(
                        onClick = {},
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text("扫码导入", maxLines = 1)
                    }
                    Button(
                        onClick = {},
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text("完整同步", maxLines = 1)
                    }
                }
            }
            """
        )
        rules = [v[0] for v in violations]
        self.assertEqual(rules, ["no-unellipsized-constrained-single-line-text"] * 2)

    def test_allows_ellipsized_button_text_and_opt_out(self) -> None:
        violations = self._check_snippet(
            """
            @Composable
            fun Demo() {
                Row {
                    FilledTonalButton(
                        onClick = {},
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text("扫码导入", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = {},
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        // ui-lint-ok: short label
                        Text("确认", maxLines = 1)
                    }
                }
            }
            """
        )
        self.assertEqual(violations, [])


class CheckUiRulesFormPrimitivesGuardrailsTest(unittest.TestCase):
    def _check_file(self, rel_path: str, content: str) -> list[tuple[str, str, int, str]]:
        with tempfile.TemporaryDirectory() as tmp_dir:
            root = Path(tmp_dir)
            ui_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "ui"
            target = root / rel_path
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(content, encoding="utf-8")

            violations: list[tuple[str, str, int, str]] = []
            with (
                mock.patch.object(check_ui_rules, "ROOT", root),
                mock.patch.object(check_ui_rules, "UI_DIR", ui_dir),
            ):
                check_ui_rules.check_kotlin_file(target, violations)
            return violations

    def test_flags_soft_wrap_false_single_line_text_without_overflow(self) -> None:
        violations = self._check_file(
            "app/src/main/java/app/goke/ui/screens/SampleScreen.kt",
            """
            @Composable
            fun Demo() {
                Text(
                    text = "Option",
                    maxLines = 1,
                    softWrap = false,
                )
            }
            """,
        )
        self.assertEqual(
            [v[0] for v in violations], ["no-unellipsized-constrained-single-line-text"]
        )

    def test_allows_soft_wrap_false_single_line_text_with_overflow_or_opt_out(self) -> None:
        violations = self._check_file(
            "app/src/main/java/app/goke/ui/screens/SampleScreen.kt",
            """
            @Composable
            fun Demo() {
                Text(
                    text = "Option",
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                // ui-lint-ok: fixed badge text
                Text(
                    text = "Badge",
                    maxLines = 1,
                    softWrap = false,
                )
            }
            """,
        )
        self.assertEqual(violations, [])

    def test_flags_switch_row_directly_inside_mint_card(self) -> None:
        violations = self._check_file(
            "app/src/main/java/app/goke/ui/screens/SampleScreen.kt",
            """
            @Composable
            fun Demo(checked: Boolean, onChange: (Boolean) -> Unit) {
                MintCard(contentPadding = PaddingValues(16.dp)) {
                    SwitchRow(
                        title = "Archive",
                        checked = checked,
                        onChange = onChange,
                    )
                }
            }
            """,
        )
        self.assertEqual([v[0] for v in violations], ["no-switch-row-in-mint-card"])

    def test_allows_switch_row_in_expressive_group_or_with_opt_out(self) -> None:
        violations = self._check_file(
            "app/src/main/java/app/goke/ui/screens/SampleScreen.kt",
            """
            @Composable
            fun Demo(checked: Boolean, onChange: (Boolean) -> Unit) {
                ExpressiveGroup {
                    item {
                        SwitchRow(
                            title = "Archive",
                            checked = checked,
                            onChange = onChange,
                        )
                    }
                }
                MintCard {
                    // ui-lint-ok: expandable card combines toggle header with body
                    SwitchRow(
                        title = "Simulator",
                        checked = checked,
                        onChange = onChange,
                    )
                }
            }
            """,
        )
        self.assertEqual(violations, [])

    def test_flags_private_and_internal_chip_or_pill_composables_outside_components(self) -> None:
        violations = self._check_file(
            "app/src/main/java/app/goke/ui/screens/SampleScreen.kt",
            """
            @Composable
            private fun ViewOptionChip(label: String) {
                Text(label)
            }

            @Composable
            internal fun HabitOptionPill(label: String) {
                Text(label)
            }
            """,
        )
        self.assertEqual(
            [v[0] for v in violations],
            ["no-private-chip-or-pill-composable", "no-private-chip-or-pill-composable"],
        )

    def test_allows_chip_or_pill_in_components_non_composable_or_opt_out(self) -> None:
        in_components = self._check_file(
            "app/src/main/java/app/goke/ui/components/AttachmentEditor.kt",
            """
            @Composable
            private fun AttachmentChip(label: String) {
                Text(label)
            }
            """,
        )
        self.assertEqual(in_components, [])

        screen_allowed = self._check_file(
            "app/src/main/java/app/goke/ui/screens/SampleScreen.kt",
            """
            private fun formatChip(label: String): String = label

            // ui-lint-ok: toolbar trigger pill
            @Composable
            private fun FilterPill(label: String) {
                Text(label)
            }
            """,
        )
        self.assertEqual(screen_allowed, [])


class CheckUiRulesAnimateScrollTest(unittest.TestCase):
    def _check_motion(self, content: str) -> list[tuple[str, str, int, str]]:
        with tempfile.TemporaryDirectory() as tmp_dir:
            root = Path(tmp_dir)
            ui_dir = root / "app" / "src" / "main" / "java" / "app" / "goke" / "ui"
            screen_path = ui_dir / "screens" / "SampleScreen.kt"
            screen_path.parent.mkdir(parents=True, exist_ok=True)
            screen_path.write_text(content, encoding="utf-8")

            violations: list[tuple[str, str, int, str]] = []
            with (
                mock.patch.object(check_ui_rules, "ROOT", root),
                mock.patch.object(check_ui_rules, "UI_DIR", ui_dir),
            ):
                check_ui_rules.check_motion_rules(screen_path, violations)
            return violations

    def test_flags_unguarded_animate_scroll_to_and_item(self) -> None:
        violations = self._check_motion(
            """
            @Composable
            fun Demo(scrollState: ScrollState, listState: LazyListState) {
                LaunchedEffect(Unit) {
                    scrollState.animateScrollTo(120)
                    listState.animateScrollToItem(0)
                }
            }
            """
        )
        self.assertEqual(
            [v[0] for v in violations],
            ["no-unguarded-animate-scroll", "no-unguarded-animate-scroll"],
        )

    def test_allows_guarded_animate_scroll_and_opt_out(self) -> None:
        violations = self._check_motion(
            """
            @Composable
            fun Demo(scrollState: ScrollState, listState: LazyListState) {
                val reduce = LocalReduceMotion.current
                LaunchedEffect(reduce) {
                    if (reduce) {
                        scrollState.scrollTo(120)
                    } else {
                        scrollState.animateScrollTo(120)
                    }
                    if (LocalReduceMotion.current) {
                        listState.scrollToItem(0)
                    } else {
                        listState.animateScrollToItem(0)
                    }
                    if (reduce) listState.scrollToItem(0) else listState.animateScrollToItem(0)
                    // ui-lint-ok: user-initiated smooth scroll demo
                    scrollState.animateScrollTo(240)
                    // scrollState.animateScrollTo(360)
                }
            }
            """
        )
        self.assertEqual(violations, [])


if __name__ == "__main__":
    unittest.main()
