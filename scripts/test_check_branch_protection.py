#!/usr/bin/env python3
"""Unit tests for scripts/check_branch_protection.py."""

from __future__ import annotations

import copy
import io
import json
import os
import tempfile
import unittest
import urllib.error
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from typing import Any
from unittest import mock

from scripts import check_branch_protection as cbp


def _make_live_ruleset(
    *,
    ruleset_id: int = 101,
    name: str = "main",
    enforcement: str = "active",
    include: list[str] | None = None,
    exclude: list[str] | None = None,
    strict: bool = True,
    checks: list[dict[str, Any]] | None = None,
    drop_rules: set[str] | None = None,
) -> dict[str, Any]:
    drop = drop_rules or set()
    rules: list[dict[str, Any]] = []
    if "deletion" not in drop:
        rules.append({"type": "deletion"})
    if "non_fast_forward" not in drop:
        rules.append({"type": "non_fast_forward"})
    if "pull_request" not in drop:
        rules.append(
            {
                "type": "pull_request",
                "parameters": {
                    "required_approving_review_count": 0,
                    "dismiss_stale_reviews_on_push": False,
                    "require_code_owner_review": False,
                    "require_last_push_approval": False,
                    "required_review_thread_resolution": False,
                },
            }
        )
    if "required_status_checks" not in drop:
        rules.append(
            {
                "type": "required_status_checks",
                "parameters": {
                    "strict_required_status_checks_policy": strict,
                    "do_not_enforce_on_create": False,
                    "required_status_checks": (
                        checks
                        if checks is not None
                        else [
                            {
                                "context": "ci-status",
                                "integration_id": cbp.GITHUB_ACTIONS_INTEGRATION_ID,
                            }
                        ]
                    ),
                },
            }
        )
    return {
        "id": ruleset_id,
        "name": name,
        "target": "branch",
        "enforcement": enforcement,
        "bypass_actors": [],
        "conditions": {
            "ref_name": {
                "include": include if include is not None else ["refs/heads/main"],
                "exclude": exclude if exclude is not None else [],
            }
        },
        "rules": rules,
    }


class CheckBranchProtectionSpecTest(unittest.TestCase):
    def test_checked_in_ruleset_spec_is_valid(self) -> None:
        spec = cbp.load_ruleset_spec()
        self.assertEqual(spec["name"], "main")
        self.assertEqual(spec["enforcement"], "active")

    def test_validate_only_cli_exits_zero(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            code = cbp.main(["--validate-only"])
        self.assertEqual(code, 0, msg=stderr.getvalue())
        self.assertIn("is valid", stdout.getvalue())

    def test_missing_spec_file_raises(self) -> None:
        with (
            tempfile.TemporaryDirectory() as tmp_dir,
            self.assertRaisesRegex(cbp.RulesetError, "Missing ruleset specification"),
        ):
            cbp.load_ruleset_spec(Path(tmp_dir) / "missing.json")

    def test_non_strict_spec_raises(self) -> None:
        spec = copy.deepcopy(cbp.load_ruleset_spec())
        for rule in spec["rules"]:
            if rule["type"] == "required_status_checks":
                rule["parameters"]["strict_required_status_checks_policy"] = False
        with self.assertRaisesRegex(cbp.RulesetError, "strict_required_status_checks_policy"):
            cbp.validate_ruleset_spec(spec)

    def test_missing_ci_status_in_spec_raises(self) -> None:
        spec = copy.deepcopy(cbp.load_ruleset_spec())
        for rule in spec["rules"]:
            if rule["type"] == "required_status_checks":
                rule["parameters"]["required_status_checks"] = [
                    {"context": "other-check", "integration_id": 15368}
                ]
        with self.assertRaisesRegex(cbp.RulesetError, "ci-status"):
            cbp.validate_ruleset_spec(spec)

    def test_parse_repo_from_remote_urls(self) -> None:
        self.assertEqual(
            cbp.parse_repo_from_remote_url("https://github.com/xihale/goke.git"),
            "xihale/goke",
        )
        self.assertEqual(
            cbp.parse_repo_from_remote_url("git@github.com:xihale/goke-adapters.git"),
            "xihale/goke-adapters",
        )
        self.assertIsNone(cbp.parse_repo_from_remote_url("not-a-remote-url"))


class CheckBranchProtectionAuditTest(unittest.TestCase):
    def setUp(self) -> None:
        self.spec = cbp.load_ruleset_spec()

    def test_audit_passes_on_matching_live_ruleset(self) -> None:
        live = [_make_live_ruleset()]
        self.assertEqual(cbp.audit_rulesets(self.spec, live), [])

    def test_audit_accepts_default_branch_target(self) -> None:
        live = [_make_live_ruleset(include=["~DEFAULT_BRANCH"])]
        self.assertEqual(cbp.audit_rulesets(self.spec, live), [])

    def test_audit_fails_when_rulesets_empty(self) -> None:
        issues = cbp.audit_rulesets(self.spec, [])
        self.assertEqual(len(issues), 1)
        self.assertIn("rulesets: []", issues[0])

    def test_audit_fails_when_enforcement_inactive(self) -> None:
        live = [_make_live_ruleset(enforcement="evaluate")]
        issues = cbp.audit_rulesets(self.spec, live)
        self.assertTrue(any("enforcement" in issue for issue in issues))

    def test_audit_fails_when_ci_status_missing(self) -> None:
        live = [_make_live_ruleset(checks=[{"context": "build", "integration_id": 15368}])]
        issues = cbp.audit_rulesets(self.spec, live)
        self.assertTrue(any("ci-status" in issue for issue in issues))

    def test_audit_fails_when_ci_status_wrong_integration_id(self) -> None:
        live = [_make_live_ruleset(checks=[{"context": "ci-status", "integration_id": None}])]
        issues = cbp.audit_rulesets(self.spec, live)
        self.assertTrue(any("integration_id" in issue for issue in issues))

    def test_audit_fails_when_strict_policy_disabled(self) -> None:
        live = [_make_live_ruleset(strict=False)]
        issues = cbp.audit_rulesets(self.spec, live)
        self.assertTrue(any("strict_required_status_checks_policy" in issue for issue in issues))

    def test_audit_fails_when_pull_request_or_force_push_rules_missing(self) -> None:
        live = [_make_live_ruleset(drop_rules={"pull_request", "non_fast_forward", "deletion"})]
        issues = cbp.audit_rulesets(self.spec, live)
        joined = "\n".join(issues)
        self.assertIn("pull_request", joined)
        self.assertIn("non_fast_forward", joined)
        self.assertIn("deletion", joined)


class CheckBranchProtectionCliAndApiTest(unittest.TestCase):
    def test_cli_audit_exits_zero_when_live_matches(self) -> None:
        live = _make_live_ruleset()
        stdout = io.StringIO()
        stderr = io.StringIO()
        with (
            mock.patch.object(
                cbp.GitHubRulesetsClient,
                "list_rulesets",
                return_value=[{"id": 101, "name": "main", "target": "branch"}],
            ),
            mock.patch.object(cbp.GitHubRulesetsClient, "get_ruleset", return_value=live),
            redirect_stdout(stdout),
            redirect_stderr(stderr),
        ):
            code = cbp.main(["--repo", "xihale/goke"])
        self.assertEqual(code, 0, msg=stderr.getvalue())
        self.assertIn("audit passed", stdout.getvalue())

    def test_cli_audit_exits_nonzero_with_remediation_when_empty(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with tempfile.TemporaryDirectory() as tmp_dir:
            summary_file = Path(tmp_dir) / "step_summary.md"
            with (
                mock.patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": str(summary_file)}),
                mock.patch.object(cbp.GitHubRulesetsClient, "list_rulesets", return_value=[]),
                redirect_stdout(stdout),
                redirect_stderr(stderr),
            ):
                code = cbp.main(["--repo", "xihale/goke"])
            summary_content = summary_file.read_text(encoding="utf-8")
        self.assertEqual(code, 1)
        self.assertIn("::error::", stderr.getvalue())
        self.assertIn("--apply", stderr.getvalue())
        self.assertIn("Drift Detected (xihale/goke)", summary_content)
        self.assertIn("No branch rulesets configured on GitHub (rulesets: [])", summary_content)
        self.assertIn("BRANCH_PROTECTION_ADMIN_TOKEN", summary_content)
        self.assertIn("apply=true", summary_content)
        self.assertIn("--apply", summary_content)

    def test_plan_limitation_403_reports_clear_error_and_fails(self) -> None:
        body = json.dumps(
            {
                "message": (
                    "Upgrade to GitHub Pro or make this repository public to enable this feature."
                ),
                "documentation_url": "https://docs.github.com/rest/repos/rules",
            }
        ).encode("utf-8")
        http_error = urllib.error.HTTPError(
            url="https://api.github.com/repos/xihale/goke-adapters/rulesets",
            code=403,
            msg="Forbidden",
            hdrs=None,  # type: ignore[arg-type]
            fp=io.BytesIO(body),
        )
        stdout = io.StringIO()
        stderr = io.StringIO()
        with (
            mock.patch("urllib.request.urlopen", side_effect=http_error),
            redirect_stdout(stdout),
            redirect_stderr(stderr),
        ):
            code = cbp.main(["--repo", "xihale/goke-adapters"])
        self.assertEqual(code, 1)
        self.assertIn("GitHub plan limitation", stderr.getvalue())
        self.assertIn("GitHub Pro", stderr.getvalue())

    def test_apply_requires_explicit_token(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        env = {k: v for k, v in os.environ.items() if k not in {"GH_TOKEN", "GITHUB_TOKEN"}}
        with (
            mock.patch.dict(os.environ, env, clear=True),
            redirect_stdout(stdout),
            redirect_stderr(stderr),
        ):
            code = cbp.main(["--repo", "xihale/goke", "--apply"])
        self.assertEqual(code, 1)
        self.assertIn("maintainer token", stderr.getvalue())

    def test_apply_creates_ruleset_when_missing(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with (
            mock.patch.object(cbp.GitHubRulesetsClient, "list_rulesets", return_value=[]),
            mock.patch.object(
                cbp.GitHubRulesetsClient,
                "create_ruleset",
                return_value={"id": 202, "name": "main"},
            ) as mock_create,
            redirect_stdout(stdout),
            redirect_stderr(stderr),
        ):
            code = cbp.main(["--repo", "xihale/goke", "--token", "ghp_test", "--apply"])
        self.assertEqual(code, 0, msg=stderr.getvalue())
        mock_create.assert_called_once()
        self.assertIn("created ruleset", stdout.getvalue())

    def test_apply_updates_ruleset_when_existing(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with (
            mock.patch.object(
                cbp.GitHubRulesetsClient,
                "list_rulesets",
                return_value=[{"id": 303, "name": "main", "target": "branch"}],
            ),
            mock.patch.object(
                cbp.GitHubRulesetsClient,
                "update_ruleset",
                return_value={"id": 303, "name": "main"},
            ) as mock_update,
            redirect_stdout(stdout),
            redirect_stderr(stderr),
        ):
            code = cbp.main(["--repo", "xihale/goke", "--token", "ghp_test", "--apply"])
        self.assertEqual(code, 0, msg=stderr.getvalue())
        mock_update.assert_called_once()
        self.assertEqual(mock_update.call_args.args[1], 303)
        self.assertIn("updated ruleset", stdout.getvalue())

    def test_plan_limitation_classification_and_step_summary(self) -> None:
        self.assertTrue(
            cbp.is_plan_limitation_error(
                403,
                "Upgrade to GitHub Pro or make this repository public to enable this feature.",
            )
        )
        self.assertFalse(
            cbp.is_plan_limitation_error(403, "Resource not accessible by personal access token")
        )
        self.assertFalse(
            cbp.is_plan_limitation_error(
                404, "Upgrade to GitHub Pro or make this repository public"
            )
        )

        body = json.dumps(
            {
                "message": (
                    "Repository rules are not available for private repositories on this plan."
                ),
            }
        ).encode("utf-8")
        http_error = urllib.error.HTTPError(
            url="https://api.github.com/repos/xihale/goke-adapters/rulesets",
            code=403,
            msg="Forbidden",
            hdrs=None,  # type: ignore[arg-type]
            fp=io.BytesIO(body),
        )
        stdout = io.StringIO()
        stderr = io.StringIO()
        with tempfile.TemporaryDirectory() as tmp_dir:
            summary_file = Path(tmp_dir) / "step_summary.md"
            with (
                mock.patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": str(summary_file)}),
                mock.patch("urllib.request.urlopen", side_effect=http_error),
                redirect_stdout(stdout),
                redirect_stderr(stderr),
            ):
                code = cbp.main(["--repo", "xihale/goke-adapters"])
            summary_content = summary_file.read_text(encoding="utf-8")

        self.assertEqual(code, 1)
        err_text = stderr.getvalue()
        self.assertIn("::error title=GitHub plan limitation::", err_text)
        self.assertIn("not a missing-ruleset drift error", err_text)
        self.assertIn("Upgrade / remediation options:", err_text)
        self.assertNotIn("No branch rulesets configured", err_text)
        self.assertIn("Plan-Blocked (xihale/goke-adapters)", summary_content)
        self.assertIn("GitHub Pro", summary_content)

    def test_apply_plan_limitation_403_prints_plan_gate_summary(self) -> None:
        body = json.dumps(
            {
                "message": (
                    "Upgrade to GitHub Pro or make this repository public to enable this feature."
                ),
            }
        ).encode("utf-8")
        http_error = urllib.error.HTTPError(
            url="https://api.github.com/repos/xihale/goke-adapters/rulesets",
            code=403,
            msg="Forbidden",
            hdrs=None,  # type: ignore[arg-type]
            fp=io.BytesIO(body),
        )
        stdout = io.StringIO()
        stderr = io.StringIO()
        with (
            mock.patch.object(cbp.GitHubRulesetsClient, "list_rulesets", return_value=[]),
            mock.patch("urllib.request.urlopen", side_effect=http_error),
            redirect_stdout(stdout),
            redirect_stderr(stderr),
        ):
            code = cbp.main(["--repo", "xihale/goke-adapters", "--token", "ghp_test", "--apply"])
        self.assertEqual(code, 1)
        err_text = stderr.getvalue()
        self.assertIn("::error title=GitHub plan limitation::", err_text)
        self.assertIn("Plan-gate status for xihale/goke-adapters", err_text)
        self.assertIn("BRANCH_PROTECTION_ADMIN_TOKEN", err_text)

    def test_apply_non_plan_403_reports_authorization_error(self) -> None:
        body = json.dumps({"message": "Resource not accessible by personal access token"}).encode(
            "utf-8"
        )
        http_error = urllib.error.HTTPError(
            url="https://api.github.com/repos/xihale/goke/rulesets",
            code=403,
            msg="Forbidden",
            hdrs=None,  # type: ignore[arg-type]
            fp=io.BytesIO(body),
        )
        stdout = io.StringIO()
        stderr = io.StringIO()
        with (
            mock.patch.object(cbp.GitHubRulesetsClient, "list_rulesets", return_value=[]),
            mock.patch("urllib.request.urlopen", side_effect=http_error),
            redirect_stdout(stdout),
            redirect_stderr(stderr),
        ):
            code = cbp.main(["--repo", "xihale/goke", "--token", "ghp_test", "--apply"])
        self.assertEqual(code, 1)
        err_text = stderr.getvalue()
        self.assertIn("GitHub API authorization error (403)", err_text)
        self.assertIn("Administration: Read and write", err_text)
        self.assertNotIn("GitHub plan limitation", err_text)


def _parse_top_level_concurrency(workflow_path: Path) -> dict[str, str]:
    lines = workflow_path.read_text(encoding="utf-8").splitlines()
    in_concurrency = False
    result: dict[str, str] = {}
    for line in lines:
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        if not in_concurrency:
            if line.rstrip() == "concurrency:":
                in_concurrency = True
            continue
        if not line[0].isspace():
            break
        key, sep, value = stripped.partition(":")
        if sep:
            result[key.strip()] = value.strip()
    return result


class WorkflowConcurrencyTest(unittest.TestCase):
    REPO_ROOT = Path(__file__).resolve().parent.parent

    def test_ci_workflow_cancels_only_pull_requests(self) -> None:
        concurrency = _parse_top_level_concurrency(
            self.REPO_ROOT / ".github" / "workflows" / "ci.yml"
        )
        self.assertEqual(
            concurrency.get("group"),
            "ci-${{ github.workflow }}-${{ github.event_name == 'push' && github.run_id || github.ref }}",
        )
        self.assertEqual(
            concurrency.get("cancel-in-progress"),
            "${{ github.event_name == 'pull_request' }}",
        )

    def test_branch_protection_audit_guards_workflow_dispatch(self) -> None:
        concurrency = _parse_top_level_concurrency(
            self.REPO_ROOT / ".github" / "workflows" / "branch-protection-audit.yml"
        )
        self.assertEqual(
            concurrency.get("group"),
            "branch-protection-audit-${{ github.ref }}",
        )
        self.assertEqual(
            concurrency.get("cancel-in-progress"),
            "${{ github.event_name != 'workflow_dispatch' }}",
        )


if __name__ == "__main__":
    unittest.main()
