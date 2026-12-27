#!/usr/bin/env python3
"""Unit tests for scripts/check_adapters_drift.py."""

from __future__ import annotations

import io
import json
import os
import subprocess
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest import mock

from scripts import check_adapters_drift


def _git(repo: Path, *args: str) -> str:
    env = os.environ.copy()
    env.setdefault("GIT_AUTHOR_NAME", "Test User")
    env.setdefault("GIT_AUTHOR_EMAIL", "test@example.com")
    env.setdefault("GIT_COMMITTER_NAME", "Test User")
    env.setdefault("GIT_COMMITTER_EMAIL", "test@example.com")
    proc = subprocess.run(
        ["git", "-C", str(repo), *args],
        check=True,
        capture_output=True,
        text=True,
        env=env,
    )
    return proc.stdout.strip()


def _commit_file(repo: Path, rel_path: str, content: str, message: str) -> str:
    target = repo / rel_path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding="utf-8")
    _git(repo, "add", rel_path)
    _git(repo, "commit", "-m", message)
    return _git(repo, "rev-parse", "HEAD")


class CheckAdaptersDriftTest(unittest.TestCase):
    def _create_repo(self, tmp_dir: str) -> tuple[Path, str, str]:
        repo = Path(tmp_dir) / "adapters"
        repo.mkdir()
        _git(repo, "init", "-b", "main")
        base_sha = _commit_file(repo, "src/main/Base.kt", "// base\n", "init android")
        _commit_file(repo, "ios/App.swift", "// ios\n", "ios change")
        _commit_file(repo, "src/main/Fix.kt", "// fix\n", "android src fix")
        _commit_file(repo, "build.gradle.kts", "// gradle\n", "android gradle bump")
        head_sha = _commit_file(repo, "consumer-rules.pro", "# rules\n", "android consumer rules")
        _git(repo, "update-ref", "refs/remotes/origin/main", head_sha)
        return repo, base_sha, head_sha

    def test_lagging_pin_emits_warning_and_step_summary(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            repo, base_sha, head_sha = self._create_repo(tmp_dir)
            summary_file = Path(tmp_dir) / "summary.md"
            stdout = io.StringIO()
            with (
                mock.patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": str(summary_file)}),
                redirect_stdout(stdout),
            ):
                code = check_adapters_drift.main(
                    ["--adapters-dir", str(repo), "--pinned-sha", base_sha]
                )

            self.assertEqual(code, 0)
            output = stdout.getvalue()
            self.assertIn("::warning::", output)
            self.assertIn("lags 4 commit(s)", output)
            self.assertIn("3 Android commit(s)", output)

            summary = summary_file.read_text(encoding="utf-8")
            self.assertIn("### Adapters Pin Drift Summary", summary)
            self.assertIn(f"- Pinned SHA: `{base_sha}`", summary)
            self.assertIn(f"- `origin/main` SHA: `{head_sha}`", summary)
            self.assertIn("- Total commits behind: `4`", summary)
            self.assertIn("commits behind: `3`", summary)
            self.assertIn("android consumer rules", summary)
            self.assertIn("android gradle bump", summary)
            self.assertIn("android src fix", summary)
            self.assertNotIn("ios change", summary)

    def test_json_and_github_output_modes(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            repo, base_sha, head_sha = self._create_repo(tmp_dir)
            gh_output = Path(tmp_dir) / "github_output.txt"
            stdout = io.StringIO()
            with redirect_stdout(stdout):
                code = check_adapters_drift.main(
                    [
                        "--adapters-dir",
                        str(repo),
                        "--pinned-sha",
                        base_sha,
                        "--json",
                        "--github-output",
                        str(gh_output),
                    ]
                )

            self.assertEqual(code, 0)
            payload = json.loads(stdout.getvalue())
            self.assertEqual(payload["pinned_sha"], base_sha)
            self.assertEqual(payload["target_sha"], head_sha)
            self.assertEqual(payload["total_behind"], 4)
            self.assertEqual(payload["android_behind"], 3)
            self.assertTrue(payload["has_android_drift"])
            self.assertEqual(len(payload["recent_android_commits"]), 3)
            self.assertIn("android src fix", payload["commit_summary"])

            gh_text = gh_output.read_text(encoding="utf-8")
            self.assertIn(f"pinned_sha={base_sha}\n", gh_text)
            self.assertIn(f"target_sha={head_sha}\n", gh_text)
            self.assertIn("total_behind=4\n", gh_text)
            self.assertIn("android_behind=3\n", gh_text)
            self.assertIn("has_android_drift=true\n", gh_text)
            self.assertIn("commit_summary<<EOF_ADAPTERS_DRIFT\n", gh_text)
            self.assertIn("android consumer rules", gh_text)

    def test_up_to_date_pin_emits_no_warning(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            repo, _base_sha, head_sha = self._create_repo(tmp_dir)
            summary_file = Path(tmp_dir) / "summary.md"
            gh_output = Path(tmp_dir) / "github_output.txt"
            stdout = io.StringIO()
            with (
                mock.patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": str(summary_file)}),
                redirect_stdout(stdout),
            ):
                code = check_adapters_drift.main(
                    [
                        "--adapters-dir",
                        str(repo),
                        "--pinned-sha",
                        head_sha,
                        "--github-output",
                        str(gh_output),
                    ]
                )

            self.assertEqual(code, 0)
            output = stdout.getvalue()
            self.assertNotIn("::warning::", output)
            self.assertIn("up to date", output)
            self.assertFalse(summary_file.exists())
            self.assertIn("has_android_drift=false\n", gh_output.read_text(encoding="utf-8"))

    def test_ios_only_lag_reports_zero_android_drift(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            repo = Path(tmp_dir) / "adapters"
            repo.mkdir()
            _git(repo, "init", "-b", "main")
            base_sha = _commit_file(repo, "src/main/Base.kt", "// base\n", "init")
            head_sha = _commit_file(repo, "ios/Only.swift", "// ios\n", "ios only")
            _git(repo, "update-ref", "refs/remotes/origin/main", head_sha)

            report = check_adapters_drift.compute_drift(repo, base_sha)
            assert report is not None
            self.assertEqual(report.total_behind, 1)
            self.assertEqual(report.android_behind, 0)
            self.assertFalse(report.has_android_drift)
            self.assertEqual(report.recent_android_commits, ())

            stdout = io.StringIO()
            with redirect_stdout(stdout):
                code = check_adapters_drift.main(
                    ["--adapters-dir", str(repo), "--pinned-sha", base_sha]
                )
            self.assertEqual(code, 0)
            self.assertNotIn("::warning::", stdout.getvalue())
            self.assertIn("no Android-path drift detected", stdout.getvalue())

    def test_missing_adapters_dir_exits_zero_by_default_and_nonzero_in_strict_mode(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            missing_dir = Path(tmp_dir) / "missing"
            pinned = "4a6578700aebf578b27d734343f54b9d5ec7a0f6"

            stdout = io.StringIO()
            with redirect_stdout(stdout):
                code = check_adapters_drift.main(
                    ["--adapters-dir", str(missing_dir), "--pinned-sha", pinned]
                )
            self.assertEqual(code, 0)
            self.assertNotIn("::warning::", stdout.getvalue())
            self.assertIn("Skipping adapters drift check", stdout.getvalue())

            stderr = io.StringIO()
            with redirect_stderr(stderr):
                strict_code = check_adapters_drift.main(
                    ["--adapters-dir", str(missing_dir), "--pinned-sha", pinned, "--strict"]
                )
            self.assertEqual(strict_code, 1)
            self.assertIn("::error::", stderr.getvalue())

    def test_missing_origin_main_exits_zero_by_default_and_nonzero_in_strict_mode(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            repo = Path(tmp_dir) / "adapters"
            repo.mkdir()
            _git(repo, "init", "-b", "main")
            sha = _commit_file(repo, "src/main/Base.kt", "// base\n", "init")

            stdout = io.StringIO()
            with redirect_stdout(stdout):
                code = check_adapters_drift.main(["--adapters-dir", str(repo), "--pinned-sha", sha])
            self.assertEqual(code, 0)
            self.assertNotIn("::warning::", stdout.getvalue())

            stderr = io.StringIO()
            with redirect_stderr(stderr):
                strict_code = check_adapters_drift.main(
                    ["--adapters-dir", str(repo), "--pinned-sha", sha, "--strict"]
                )
            self.assertEqual(strict_code, 1)
            self.assertIn("::error::", stderr.getvalue())


if __name__ == "__main__":
    unittest.main()
