#!/usr/bin/env python3
"""Unit tests for scripts/check_release_environment.py."""

from __future__ import annotations

import copy
import io
import os
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from typing import Any
from unittest import mock

from scripts import check_release_environment as cre


def _make_live_env(
    *,
    custom_branch_policies: bool = True,
    protected_branches: bool = False,
    null_policy: bool = False,
    protection_rules: list[dict[str, Any]] | None = None,
) -> dict[str, Any]:
    dbp: dict[str, Any] | None = (
        None
        if null_policy
        else {
            "protected_branches": protected_branches,
            "custom_branch_policies": custom_branch_policies,
        }
    )
    return {
        "id": 28056557747,
        "name": "release",
        "protection_rules": (
            protection_rules
            if protection_rules is not None
            else [{"id": 1, "type": "branch_policy"}]
        ),
        "deployment_branch_policy": dbp,
    }


def _make_live_policies(
    pairs: list[tuple[str, str]] | None = None,
) -> list[dict[str, Any]]:
    items = pairs if pairs is not None else [("branch", "main"), ("tag", "v*")]
    return [
        {"id": 100 + idx, "type": p_type, "name": p_name}
        for idx, (p_type, p_name) in enumerate(items)
    ]


class CheckReleaseEnvironmentSpecAndWorkflowTest(unittest.TestCase):
    def test_checked_in_spec_and_workflow_are_valid(self) -> None:
        spec = cre.load_environment_spec()
        self.assertEqual(spec["name"], "release")
        self.assertTrue(spec["deployment_branch_policy"]["custom_branch_policies"])
        self.assertFalse(spec["deployment_branch_policy"]["protected_branches"])
        self.assertEqual(cre.load_and_validate_workflow(), [])

    def test_validate_only_cli_exits_zero(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            code = cre.main(["--validate-only"])
        self.assertEqual(code, 0, msg=stderr.getvalue())
        self.assertIn("are valid", stdout.getvalue())

    def test_missing_spec_file_raises(self) -> None:
        with (
            tempfile.TemporaryDirectory() as tmp_dir,
            self.assertRaisesRegex(cre.EnvironmentAuditError, "Missing release environment"),
        ):
            cre.load_environment_spec(Path(tmp_dir) / "missing.json")

    def test_spec_rejects_manual_reviewers(self) -> None:
        spec = copy.deepcopy(cre.load_environment_spec())
        spec["reviewers"] = [{"type": "User", "id": 1}]
        with self.assertRaisesRegex(cre.EnvironmentAuditError, "reviewers"):
            cre.validate_environment_spec(spec)

    def test_spec_rejects_extra_ref_policy(self) -> None:
        spec = copy.deepcopy(cre.load_environment_spec())
        spec["custom_branch_policies"].append({"name": "feature/*", "type": "branch"})
        with self.assertRaisesRegex(cre.EnvironmentAuditError, "custom_branch_policies"):
            cre.validate_environment_spec(spec)

    def test_workflow_rejects_verify_bound_to_release_environment(self) -> None:
        workflow_text = cre.DEFAULT_WORKFLOW_PATH.read_text(encoding="utf-8")
        mutated = workflow_text.replace(
            "  verify:\n    needs: resolve-adapters\n    runs-on: ubuntu-latest\n    timeout-minutes: 20\n",
            "  verify:\n    needs: resolve-adapters\n    runs-on: ubuntu-latest\n    timeout-minutes: 20\n    environment: release\n",
            1,
        )
        issues = cre.validate_release_workflow(mutated)
        self.assertTrue(
            any("verify" in issue and "environment: release" in issue for issue in issues)
        )

    def test_workflow_rejects_release_secrets_in_verify(self) -> None:
        workflow_text = cre.DEFAULT_WORKFLOW_PATH.read_text(encoding="utf-8")
        mutated = workflow_text.replace(
            "ADAPTERS_SSH_KEY: ${{ secrets.ADAPTERS_SSH_KEY }}",
            "ADAPTERS_SSH_KEY: ${{ secrets.ADAPTERS_SSH_KEY }}\n          POSTHOG_PROJECT_TOKEN: ${{ secrets.POSTHOG_PROJECT_TOKEN }}",
            1,
        )
        issues = cre.validate_release_workflow(mutated)
        self.assertTrue(any("POSTHOG_PROJECT_TOKEN" in issue for issue in issues))

    def test_workflow_rejects_missing_release_environment_on_build(self) -> None:
        workflow_text = cre.DEFAULT_WORKFLOW_PATH.read_text(encoding="utf-8")
        mutated = workflow_text.replace(
            "  build:\n    needs: resolve-adapters\n    runs-on: ubuntu-latest\n    timeout-minutes: 20\n    environment: release\n",
            "  build:\n    needs: resolve-adapters\n    runs-on: ubuntu-latest\n    timeout-minutes: 20\n",
            1,
        )
        issues = cre.validate_release_workflow(mutated)
        self.assertTrue(any("job 'build'" in issue for issue in issues))

    def test_workflow_rejects_pull_request_trigger(self) -> None:
        workflow_text = cre.DEFAULT_WORKFLOW_PATH.read_text(encoding="utf-8")
        mutated = workflow_text.replace("on:\n", "on:\n  pull_request:\n", 1)
        issues = cre.validate_release_workflow(mutated)
        self.assertTrue(any("pull_request" in issue for issue in issues))


class CheckReleaseEnvironmentAuditTest(unittest.TestCase):
    def setUp(self) -> None:
        self.spec = cre.load_environment_spec()

    def test_audit_passes_on_matching_live_environment(self) -> None:
        issues = cre.audit_environment(self.spec, _make_live_env(), _make_live_policies())
        self.assertEqual(issues, [])

    def test_audit_fails_when_deployment_branch_policy_is_null_and_404(self) -> None:
        issues = cre.audit_environment(self.spec, _make_live_env(null_policy=True), None)
        joined = "\n".join(issues)
        self.assertIn("deployment_branch_policy is None", joined)
        self.assertIn("returned 404", joined)

    def test_audit_fails_when_tag_policy_missing(self) -> None:
        issues = cre.audit_environment(
            self.spec,
            _make_live_env(),
            _make_live_policies([("branch", "main")]),
        )
        self.assertTrue(any("tag:v*" in issue for issue in issues))

    def test_audit_fails_when_extra_permissive_policy_present(self) -> None:
        issues = cre.audit_environment(
            self.spec,
            _make_live_env(),
            _make_live_policies([("branch", "main"), ("tag", "v*"), ("branch", "feature/*")]),
        )
        self.assertTrue(any("branch:feature/*" in issue for issue in issues))

    def test_audit_fails_when_manual_reviewer_gate_present(self) -> None:
        issues = cre.audit_environment(
            self.spec,
            _make_live_env(
                protection_rules=[
                    {"id": 1, "type": "branch_policy"},
                    {"id": 2, "type": "required_reviewers", "reviewers": [{"id": 99}]},
                ]
            ),
            _make_live_policies(),
        )
        self.assertTrue(any("required_reviewers" in issue for issue in issues))


class CheckReleaseEnvironmentCliAndApplyTest(unittest.TestCase):
    def test_cli_audit_exits_zero_when_live_matches(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with (
            mock.patch.object(
                cre.GitHubEnvironmentsClient,
                "get_environment",
                return_value=_make_live_env(),
            ),
            mock.patch.object(
                cre.GitHubEnvironmentsClient,
                "list_deployment_branch_policies",
                return_value=_make_live_policies(),
            ),
            redirect_stdout(stdout),
            redirect_stderr(stderr),
        ):
            code = cre.main(["--repo", "xihale/goke"])
        self.assertEqual(code, 0, msg=stderr.getvalue())
        self.assertIn("audit passed", stdout.getvalue())

    def test_cli_audit_handles_404_policies_with_remediation(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with (
            mock.patch.object(
                cre.GitHubEnvironmentsClient,
                "get_environment",
                return_value=_make_live_env(null_policy=True, protection_rules=[]),
            ),
            mock.patch.object(
                cre.GitHubEnvironmentsClient,
                "list_deployment_branch_policies",
                side_effect=cre.GitHubApiError(404, "Not Found"),
            ),
            redirect_stdout(stdout),
            redirect_stderr(stderr),
        ):
            code = cre.main(["--repo", "xihale/goke"])
        self.assertEqual(code, 1)
        self.assertIn("::error::", stderr.getvalue())
        self.assertIn("--apply", stderr.getvalue())

    def test_apply_requires_explicit_token(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        env = {k: v for k, v in os.environ.items() if k not in {"GH_TOKEN", "GITHUB_TOKEN"}}
        with (
            mock.patch.dict(os.environ, env, clear=True),
            redirect_stdout(stdout),
            redirect_stderr(stderr),
        ):
            code = cre.main(["--repo", "xihale/goke", "--apply"])
        self.assertEqual(code, 1)
        self.assertIn("maintainer token", stderr.getvalue())

    def test_apply_reconciles_environment_and_policies(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with (
            mock.patch.object(
                cre.GitHubEnvironmentsClient,
                "upsert_environment",
                return_value=_make_live_env(),
            ) as mock_upsert,
            mock.patch.object(
                cre.GitHubEnvironmentsClient,
                "list_deployment_branch_policies",
                return_value=[
                    {"id": 10, "type": "branch", "name": "main"},
                    {"id": 11, "type": "branch", "name": "feature/*"},
                ],
            ),
            mock.patch.object(
                cre.GitHubEnvironmentsClient,
                "delete_deployment_branch_policy",
            ) as mock_delete,
            mock.patch.object(
                cre.GitHubEnvironmentsClient,
                "create_deployment_branch_policy",
                return_value={"id": 12, "type": "tag", "name": "v*"},
            ) as mock_create,
            redirect_stdout(stdout),
            redirect_stderr(stderr),
        ):
            code = cre.main(["--repo", "xihale/goke", "--token", "ghp_test", "--apply"])
        self.assertEqual(code, 0, msg=stderr.getvalue())
        mock_upsert.assert_called_once()
        mock_delete.assert_called_once_with("xihale/goke", "release", 11)
        mock_create.assert_called_once_with(
            "xihale/goke",
            "release",
            name="v*",
            policy_type="tag",
        )
        self.assertIn("created=1, deleted=1", stdout.getvalue())


class ReleaseEnvironmentAuditWorkflowTest(unittest.TestCase):
    AUDIT_WORKFLOW_PATH = cre.ROOT / ".github" / "workflows" / "release-environment-audit.yml"
    CHECKOUT_SHA = "actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1"

    def setUp(self) -> None:
        self.workflow_text = self.AUDIT_WORKFLOW_PATH.read_text(encoding="utf-8")
        self.lines = self.workflow_text.splitlines()
        self.jobs = cre._extract_jobs(self.workflow_text)

    def test_workflow_dispatch_apply_input_defaults_false(self) -> None:
        on_block = "\n".join(
            cre._strip_yaml_comment(line) for line in cre._extract_top_level_block(self.lines, "on")
        )
        self.assertIn("schedule:", on_block)
        self.assertIn("workflow_dispatch:", on_block)
        self.assertIn("inputs:", on_block)
        self.assertIn("apply:", on_block)
        self.assertIn("type: boolean", on_block)
        self.assertIn("required: false", on_block)
        self.assertIn("default: false", on_block)
        self.assertIn("Environments: Read and write", on_block)

    def test_concurrency_does_not_cancel_manual_dispatch(self) -> None:
        concurrency_block = "\n".join(
            cre._strip_yaml_comment(line)
            for line in cre._extract_top_level_block(self.lines, "concurrency")
        )
        self.assertIn(
            "cancel-in-progress: ${{ github.event_name != 'workflow_dispatch' }}",
            concurrency_block,
        )

    def test_checkout_steps_are_pinned_and_disable_persist_credentials(self) -> None:
        self.assertEqual(
            set(self.jobs.keys()),
            {"apply-release-environment", "audit-release-environment"},
        )
        for job_name, job_lines in self.jobs.items():
            job_body = "\n".join(cre._strip_yaml_comment(line) for line in job_lines)
            self.assertIn(
                f"uses: {self.CHECKOUT_SHA}",
                job_body,
                msg=f"job {job_name!r} must pin actions/checkout to full commit SHA",
            )
            self.assertIn(
                "persist-credentials: false",
                job_body,
                msg=f"job {job_name!r} must set persist-credentials: false",
            )

    def test_apply_job_is_gated_and_resolves_admin_token_with_fallback(self) -> None:
        apply_body = "\n".join(
            cre._strip_yaml_comment(line) for line in self.jobs["apply-release-environment"]
        )
        self.assertIn(
            "if: github.event_name == 'workflow_dispatch' && inputs.apply == true",
            apply_body,
        )
        self.assertIn("contents: read", apply_body)
        self.assertIn("timeout-minutes: 5", apply_body)
        self.assertIn("secrets.RELEASE_ENVIRONMENT_ADMIN_TOKEN", apply_body)
        self.assertIn("secrets.BRANCH_PROTECTION_ADMIN_TOKEN", apply_body)
        self.assertIn("::error::", apply_body)
        self.assertIn("Environments: Read and write", apply_body)
        self.assertIn(
            'GH_TOKEN="${ADMIN_TOKEN}" python3 scripts/check_release_environment.py '
            '--repo "${GITHUB_REPOSITORY}" --apply',
            apply_body,
        )

    def test_audit_job_chains_after_apply_and_isolates_admin_secrets(self) -> None:
        audit_body = "\n".join(
            cre._strip_yaml_comment(line) for line in self.jobs["audit-release-environment"]
        )
        self.assertIn("needs: apply-release-environment", audit_body)
        self.assertIn(
            "if: always() && (needs.apply-release-environment.result == 'success' || "
            "needs.apply-release-environment.result == 'skipped')",
            audit_body,
        )
        self.assertIn("contents: read", audit_body)
        self.assertIn("GH_TOKEN: ${{ github.token }}", audit_body)
        self.assertNotIn("secrets.", audit_body)
        self.assertNotIn("RELEASE_ENVIRONMENT_ADMIN_TOKEN", audit_body)
        self.assertNotIn("BRANCH_PROTECTION_ADMIN_TOKEN", audit_body)
        self.assertNotIn("--apply", audit_body)


if __name__ == "__main__":
    unittest.main()
