#!/usr/bin/env python3
"""Regression tests ensuring push runs are isolated by run ID in workflow concurrency groups."""

from __future__ import annotations

import re
import unittest
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WORKFLOWS_DIR = ROOT / ".github" / "workflows"

BLOCK_SCALAR_RE = re.compile(r"^[|>](?:[+-]\d*|\d*[+-]?)$")
KEY_VALUE_RE = re.compile(r"^([A-Za-z0-9_.-]+)\s*:(.*)$")
PUSH_RUN_ID_FALLBACK_REF_RE = re.compile(
    r"\$\{\{\s*github\.event_name\s*==\s*['\"]push['\"]\s*&&\s*github\.run_id\s*\|\|\s*github\.ref\s*\}\}"
)


@dataclass(frozen=True)
class WorkflowConcurrencyPolicy:
    workflow: str
    expected_group: str
    expected_cancel_in_progress: str


REQUIRED_PUSH_ISOLATED_POLICIES: tuple[WorkflowConcurrencyPolicy, ...] = (
    WorkflowConcurrencyPolicy(
        workflow="ci.yml",
        expected_group=(
            "ci-${{ github.workflow }}-"
            "${{ github.event_name == 'push' && github.run_id || github.ref }}"
        ),
        expected_cancel_in_progress="${{ github.event_name == 'pull_request' }}",
    ),
    WorkflowConcurrencyPolicy(
        workflow="adapters-verify.yml",
        expected_group=(
            "adapters-verify-${{ github.event_name == 'push' && github.run_id || github.ref }}"
        ),
        expected_cancel_in_progress="${{ github.event_name != 'push' }}",
    ),
)


def _strip_yaml_comment(line: str) -> str:
    in_single = False
    in_double = False
    for idx, ch in enumerate(line):
        if ch == "'" and not in_double:
            in_single = not in_single
        elif ch == '"' and not in_single:
            in_double = not in_double
        elif (
            ch == "#" and not in_single and not in_double and (idx == 0 or line[idx - 1].isspace())
        ):
            return line[:idx]
    return line


def _is_block_scalar_header(cleaned_stripped: str) -> bool:
    if ":" not in cleaned_stripped:
        return False
    _, raw_val = cleaned_stripped.split(":", 1)
    return bool(BLOCK_SCALAR_RE.match(raw_val.strip()))


def _unquote_yaml_scalar(value: str) -> str:
    stripped = value.strip()
    if len(stripped) >= 2 and stripped[0] == stripped[-1] and stripped[0] in {"'", '"'}:
        return stripped[1:-1]
    return stripped


def extract_top_level_concurrency(workflow_text: str) -> dict[str, str]:
    """Extract key/value entries from a workflow's top-level `concurrency:` block."""
    lines = workflow_text.splitlines()
    start_idx: int | None = None
    block_scalar_indent: int | None = None

    for idx, raw_line in enumerate(lines):
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        stripped = cleaned.strip()
        if not stripped:
            continue

        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if block_scalar_indent is not None:
            if indent > block_scalar_indent:
                continue
            block_scalar_indent = None

        if indent == 0 and (cleaned == "concurrency:" or cleaned.startswith("concurrency: ")):
            start_idx = idx
            break

        if _is_block_scalar_header(stripped):
            block_scalar_indent = indent

    if start_idx is None:
        return {}

    result: dict[str, str] = {}
    child_indent: int | None = None
    for raw_line in lines[start_idx + 1 :]:
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        stripped = cleaned.strip()
        if not stripped:
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if indent == 0:
            break
        if child_indent is None:
            child_indent = indent
        if indent != child_indent:
            continue
        match = KEY_VALUE_RE.match(stripped)
        if match:
            result[match.group(1)] = _unquote_yaml_scalar(match.group(2))

    return result


def validate_workflows_concurrency(
    workflows: dict[str, str],
    *,
    policies: tuple[WorkflowConcurrencyPolicy, ...] = REQUIRED_PUSH_ISOLATED_POLICIES,
) -> list[str]:
    """Validate that required workflows isolate push runs by run ID and preserve cancellation."""
    issues: list[str] = []

    for policy in policies:
        workflow_text = workflows.get(policy.workflow)
        if workflow_text is None:
            issues.append(f".github/workflows/{policy.workflow}: workflow file is missing.")
            continue

        concurrency = extract_top_level_concurrency(workflow_text)
        if not concurrency:
            issues.append(
                f".github/workflows/{policy.workflow}: missing top-level 'concurrency' block."
            )
            continue

        group = concurrency.get("group")
        if group is None:
            issues.append(f".github/workflows/{policy.workflow}: missing 'concurrency.group'.")
        else:
            if not PUSH_RUN_ID_FALLBACK_REF_RE.search(group):
                issues.append(
                    f".github/workflows/{policy.workflow}: concurrency.group must isolate push "
                    f"runs with github.run_id and fall back to github.ref for non-push runs "
                    f"(found {group!r})."
                )
            elif group != policy.expected_group:
                issues.append(
                    f".github/workflows/{policy.workflow}: unexpected concurrency.group "
                    f"(expected {policy.expected_group!r}, found {group!r})."
                )

        cancel_in_progress = concurrency.get("cancel-in-progress")
        if cancel_in_progress != policy.expected_cancel_in_progress:
            issues.append(
                f".github/workflows/{policy.workflow}: unexpected concurrency.cancel-in-progress "
                f"(expected {policy.expected_cancel_in_progress!r}, found {cancel_in_progress!r})."
            )

    return issues


class CheckWorkflowConcurrencyTest(unittest.TestCase):
    def test_repo_workflows_isolate_push_concurrency_by_run_id(self) -> None:
        workflows = {
            policy.workflow: (WORKFLOWS_DIR / policy.workflow).read_text(encoding="utf-8")
            for policy in REQUIRED_PUSH_ISOLATED_POLICIES
        }
        issues = validate_workflows_concurrency(workflows)
        self.assertEqual(issues, [], msg="\n".join(issues))

    def test_detects_shared_ref_concurrency_group_on_push(self) -> None:
        ci_workflow = """
name: CI
on: [push, pull_request]
concurrency:
  group: ci-${{ github.workflow }}-${{ github.ref }}
  cancel-in-progress: ${{ github.event_name == 'pull_request' }}
jobs: {}
"""
        issues = validate_workflows_concurrency(
            {"ci.yml": ci_workflow},
            policies=(REQUIRED_PUSH_ISOLATED_POLICIES[0],),
        )
        self.assertEqual(len(issues), 1)
        self.assertIn("github.run_id", issues[0])

    def test_detects_missing_ref_fallback_for_non_push_runs(self) -> None:
        adapters_workflow = """
name: Verify Private Adapters
on: [push, schedule, workflow_dispatch]
concurrency:
  group: adapters-verify-${{ github.run_id }}
  cancel-in-progress: ${{ github.event_name != 'push' }}
jobs: {}
"""
        issues = validate_workflows_concurrency(
            {"adapters-verify.yml": adapters_workflow},
            policies=(REQUIRED_PUSH_ISOLATED_POLICIES[1],),
        )
        self.assertEqual(len(issues), 1)
        self.assertIn("github.ref", issues[0])

    def test_detects_cancel_in_progress_regression_for_push(self) -> None:
        ci_workflow = """
name: CI
on: [push, pull_request]
concurrency:
  group: ci-${{ github.workflow }}-${{ github.event_name == 'push' && github.run_id || github.ref }}
  cancel-in-progress: true
jobs: {}
"""
        adapters_workflow = """
name: Verify Private Adapters
on: [push, schedule, workflow_dispatch]
concurrency:
  group: adapters-verify-${{ github.event_name == 'push' && github.run_id || github.ref }}
  cancel-in-progress: true
jobs: {}
"""
        issues = validate_workflows_concurrency(
            {
                "ci.yml": ci_workflow,
                "adapters-verify.yml": adapters_workflow,
            }
        )
        self.assertEqual(len(issues), 2)
        self.assertIn("ci.yml", issues[0])
        self.assertIn("cancel-in-progress", issues[0])
        self.assertIn("adapters-verify.yml", issues[1])
        self.assertIn("cancel-in-progress", issues[1])

    def test_detects_missing_concurrency_block(self) -> None:
        workflow = """
name: CI
on: [push]
jobs:
  lint:
    runs-on: ubuntu-latest
    steps:
      - run: |
          concurrency:
            group: fake
"""
        issues = validate_workflows_concurrency(
            {"ci.yml": workflow},
            policies=(REQUIRED_PUSH_ISOLATED_POLICIES[0],),
        )
        self.assertEqual(len(issues), 1)
        self.assertIn("missing top-level 'concurrency' block", issues[0])

    def test_handles_inline_comments_and_quoted_values(self) -> None:
        workflow = """
name: CI
on: [push, pull_request]
concurrency: # top-level comment
  group: "ci-${{ github.workflow }}-${{ github.event_name == 'push' && github.run_id || github.ref }}" # isolate push
  cancel-in-progress: "${{ github.event_name == 'pull_request' }}" # cancel stale PRs
jobs: {}
"""
        issues = validate_workflows_concurrency(
            {"ci.yml": workflow},
            policies=(REQUIRED_PUSH_ISOLATED_POLICIES[0],),
        )
        self.assertEqual(issues, [])


if __name__ == "__main__":
    unittest.main()
