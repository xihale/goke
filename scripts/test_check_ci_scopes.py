#!/usr/bin/env python3
"""Regression tests for CI scope classification in .github/workflows/ci.yml."""

from __future__ import annotations

import os
import re
import subprocess
import tempfile
import textwrap
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CI_WORKFLOW = ROOT / ".github" / "workflows" / "ci.yml"


def _extract_job_block(workflow_text: str, job_name: str) -> str:
    """Extract the raw YAML block for a single job under `jobs:`."""
    lines = workflow_text.splitlines()
    start_idx: int | None = None
    header = f"  {job_name}:"
    for idx, line in enumerate(lines):
        if line == header:
            start_idx = idx
            break
    if start_idx is None:
        raise AssertionError(f"Job '{job_name}' not found in {CI_WORKFLOW}")

    end_idx = len(lines)
    for idx in range(start_idx + 1, len(lines)):
        line = lines[idx]
        if re.match(r"^  [A-Za-z0-9_-]+:\s*$", line) or (line.strip() and not line[0].isspace()):
            end_idx = idx
            break
    return "\n".join(lines[start_idx:end_idx])


def _extract_scope_script(workflow_text: str) -> str:
    """Extract the bash `run: |` script from the `Detect changed scopes` step."""
    changes_block = _extract_job_block(workflow_text, "changes")
    lines = changes_block.splitlines()
    step_idx: int | None = None
    for idx, line in enumerate(lines):
        if line.strip() == "- name: Detect changed scopes":
            step_idx = idx
            break
    if step_idx is None:
        raise AssertionError("Step 'Detect changed scopes' not found in changes job")

    run_idx: int | None = None
    run_indent = 0
    for idx in range(step_idx + 1, len(lines)):
        stripped = lines[idx].strip()
        if stripped == "run: |":
            run_idx = idx
            run_indent = len(lines[idx]) - len(lines[idx].lstrip(" "))
            break
    if run_idx is None:
        raise AssertionError("'run: |' block not found in Detect changed scopes step")

    script_lines: list[str] = []
    for line in lines[run_idx + 1 :]:
        if not line.strip():
            script_lines.append("")
            continue
        indent = len(line) - len(line.lstrip(" "))
        if indent <= run_indent:
            break
        script_lines.append(line)

    return textwrap.dedent("\n".join(script_lines))


def _parse_github_output(output_path: Path) -> dict[str, str]:
    result: dict[str, str] = {}
    for line in output_path.read_text(encoding="utf-8").splitlines():
        if "=" in line:
            key, value = line.split("=", 1)
            result[key.strip()] = value.strip()
    return result


class CheckCiScopesWorkflowStructureTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.workflow_text = CI_WORKFLOW.read_text(encoding="utf-8")

    def test_changes_job_exports_expected_outputs(self) -> None:
        changes_block = _extract_job_block(self.workflow_text, "changes")
        for output_name in ("android", "static_checks", "landing", "python"):
            expected = f"      {output_name}: ${{{{ steps.scope.outputs.{output_name} }}}}"
            self.assertIn(expected, changes_block)

    def test_static_checks_and_android_ci_guards_are_split(self) -> None:
        static_checks_block = _extract_job_block(self.workflow_text, "static-checks")
        android_ci_block = _extract_job_block(self.workflow_text, "android-ci")

        self.assertIn("if: needs.changes.outputs.static_checks == 'true'", static_checks_block)
        self.assertNotIn("if: needs.changes.outputs.android == 'true'", static_checks_block)
        self.assertIn("if: needs.changes.outputs.android == 'true'", android_ci_block)

    def test_static_checks_preserves_all_five_validation_commands(self) -> None:
        static_checks_block = _extract_job_block(self.workflow_text, "static-checks")
        expected_commands = (
            "python3 scripts/check_adapters_ref.py",
            'python3 -m unittest discover -s scripts -p "test_check_*.py" -v',
            "python3 scripts/check_strings.py",
            "python3 scripts/check_ui_rules.py",
            "python3 -m unittest discover -s scripts/mcp/goke-errors -v",
        )
        for cmd in expected_commands:
            self.assertIn(cmd, static_checks_block)

    def test_ci_status_preserves_required_needs_list(self) -> None:
        ci_status_block = _extract_job_block(self.workflow_text, "ci-status")
        self.assertIn(
            "needs: [changes, static-checks, android-ci, landing-check, python-lint]",
            ci_status_block,
        )


class CheckCiScopeClassificationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.scope_script = _extract_scope_script(CI_WORKFLOW.read_text(encoding="utf-8"))
        cls.temp_dir = tempfile.TemporaryDirectory()
        cls.repo_dir = Path(cls.temp_dir.name) / "repo"
        cls.repo_dir.mkdir()
        cls._git("init", "-q")
        cls._git("commit", "--allow-empty", "-m", "base")
        cls.base_sha = cls._git("rev-parse", "HEAD").strip()

    @classmethod
    def tearDownClass(cls) -> None:
        cls.temp_dir.cleanup()

    @classmethod
    def _git(cls, *args: str) -> str:
        proc = subprocess.run(
            ["git", "-c", "user.name=Test", "-c", "user.email=test@example.com", *args],
            cwd=cls.repo_dir,
            check=True,
            capture_output=True,
            text=True,
        )
        return proc.stdout

    def _run_scope_script(
        self,
        *,
        event_name: str,
        pr_base_sha: str = "",
    ) -> dict[str, str]:
        with tempfile.NamedTemporaryFile(mode="w+", encoding="utf-8", delete=False) as tmp:
            output_path = Path(tmp.name)
        try:
            env = {
                **os.environ,
                "EVENT_NAME": event_name,
                "PR_BASE_SHA": pr_base_sha,
                "GITHUB_OUTPUT": str(output_path),
            }
            subprocess.run(
                ["bash", "-c", self.scope_script],
                cwd=self.repo_dir,
                env=env,
                check=True,
                capture_output=True,
                text=True,
            )
            return _parse_github_output(output_path)
        finally:
            output_path.unlink(missing_ok=True)

    def _classify_pr_files(self, paths: list[str]) -> dict[str, str]:
        try:
            for rel_path in paths:
                target = self.repo_dir / rel_path
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text("changed\n", encoding="utf-8")
            self._git("add", "-A")
            self._git("commit", "-q", "-m", "test change")
            return self._run_scope_script(event_name="pull_request", pr_base_sha=self.base_sha)
        finally:
            self._git("reset", "--hard", "-q", self.base_sha)
            self._git("clean", "-fdx", "-q")

    def test_tooling_paths_run_static_checks_without_android(self) -> None:
        cases = [
            (
                "scripts/check_branch_protection.py",
                {"android": "false", "static_checks": "true", "landing": "false", "python": "true"},
            ),
            (
                "scripts/check_adapters_ref.py",
                {"android": "false", "static_checks": "true", "landing": "false", "python": "true"},
            ),
            (
                "scripts/test_check_ui_rules.py",
                {"android": "false", "static_checks": "true", "landing": "false", "python": "true"},
            ),
            (
                "scripts/mcp/goke-errors/server.py",
                {"android": "false", "static_checks": "true", "landing": "false", "python": "true"},
            ),
            (
                "scripts/validate_altstore.py",
                {"android": "false", "static_checks": "true", "landing": "true", "python": "true"},
            ),
            (
                "scripts/check_landing_images.py",
                {"android": "false", "static_checks": "true", "landing": "true", "python": "true"},
            ),
        ]
        for path, expected in cases:
            with self.subTest(path=path):
                self.assertEqual(self._classify_pr_files([path]), expected)

    def test_governance_and_non_ci_workflow_paths_skip_android(self) -> None:
        cases = [
            (
                ".github/rulesets/main.json",
                {
                    "android": "false",
                    "static_checks": "true",
                    "landing": "false",
                    "python": "false",
                },
            ),
            (
                ".github/environments/release.json",
                {
                    "android": "false",
                    "static_checks": "true",
                    "landing": "false",
                    "python": "false",
                },
            ),
            (
                ".github/environments/adapters-ci.json",
                {
                    "android": "false",
                    "static_checks": "true",
                    "landing": "false",
                    "python": "false",
                },
            ),
            (
                ".github/workflows/release.yml",
                {
                    "android": "false",
                    "static_checks": "true",
                    "landing": "false",
                    "python": "false",
                },
            ),
            (
                ".github/workflows/branch-protection-audit.yml",
                {
                    "android": "false",
                    "static_checks": "true",
                    "landing": "false",
                    "python": "false",
                },
            ),
            (
                ".github/dependabot.yml",
                {
                    "android": "false",
                    "static_checks": "false",
                    "landing": "false",
                    "python": "false",
                },
            ),
        ]
        for path, expected in cases:
            with self.subTest(path=path):
                self.assertEqual(self._classify_pr_files([path]), expected)

    def test_ci_workflow_enables_all_scopes(self) -> None:
        self.assertEqual(
            self._classify_pr_files([".github/workflows/ci.yml"]),
            {"android": "true", "static_checks": "true", "landing": "true", "python": "true"},
        )

    def test_android_gradle_adapters_and_unknown_paths_run_both_android_and_static_checks(
        self,
    ) -> None:
        paths = [
            "app/src/main/res/values/strings.xml",
            "core/src/main/kotlin/app/goke/core/Sample.kt",
            "benchmark/src/main/java/app/goke/benchmark/Sample.kt",
            "gradle/libs.versions.toml",
            "build.gradle.kts",
            ".adapters-ref",
            "unknown-root-config.toml",
        ]
        expected = {
            "android": "true",
            "static_checks": "true",
            "landing": "false",
            "python": "false",
        }
        for path in paths:
            with self.subTest(path=path):
                self.assertEqual(self._classify_pr_files([path]), expected)

    def test_docs_landing_and_python_config_paths(self) -> None:
        cases = [
            (
                "docs/testing.md",
                {
                    "android": "false",
                    "static_checks": "false",
                    "landing": "false",
                    "python": "false",
                },
            ),
            (
                "CLAUDE.md",
                {
                    "android": "false",
                    "static_checks": "false",
                    "landing": "false",
                    "python": "false",
                },
            ),
            (
                "LICENSE",
                {
                    "android": "false",
                    "static_checks": "false",
                    "landing": "false",
                    "python": "false",
                },
            ),
            (
                "landing/index.html",
                {
                    "android": "false",
                    "static_checks": "false",
                    "landing": "true",
                    "python": "false",
                },
            ),
            (
                "ruff.toml",
                {
                    "android": "false",
                    "static_checks": "false",
                    "landing": "false",
                    "python": "true",
                },
            ),
            (
                ".pre-commit-config.yaml",
                {
                    "android": "false",
                    "static_checks": "false",
                    "landing": "false",
                    "python": "true",
                },
            ),
        ]
        for path, expected in cases:
            with self.subTest(path=path):
                self.assertEqual(self._classify_pr_files([path]), expected)

    def test_mixed_android_and_script_pr_enables_all_relevant_scopes(self) -> None:
        self.assertEqual(
            self._classify_pr_files(
                [
                    "scripts/check_strings.py",
                    "app/src/main/res/values/strings.xml",
                ]
            ),
            {"android": "true", "static_checks": "true", "landing": "false", "python": "true"},
        )

    def test_workflow_dispatch_and_missing_base_fallback_enable_all_scopes(self) -> None:
        all_true = {
            "android": "true",
            "static_checks": "true",
            "landing": "true",
            "python": "true",
        }
        self.assertEqual(self._run_scope_script(event_name="workflow_dispatch"), all_true)
        self.assertEqual(
            self._run_scope_script(
                event_name="pull_request",
                pr_base_sha="0000000000000000000000000000000000000000",
            ),
            all_true,
        )

    def test_release_tag_push_skips_all_scopes(self) -> None:
        try:
            self._git("tag", "v9.9.9-test")
            self.assertEqual(
                self._run_scope_script(event_name="push"),
                {
                    "android": "false",
                    "static_checks": "false",
                    "landing": "false",
                    "python": "false",
                },
            )
        finally:
            self._git("tag", "-d", "v9.9.9-test")


if __name__ == "__main__":
    unittest.main()
