#!/usr/bin/env python3
"""Regression tests ensuring read-only workflow checkouts disable persisted credentials."""

from __future__ import annotations

import re
import unittest
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WORKFLOWS_DIR = ROOT / ".github" / "workflows"

# Write jobs that intentionally rely on actions/checkout persisting credentials for `git push`.
PERSISTED_CREDENTIALS_ALLOWLIST: frozenset[tuple[str, str]] = frozenset(
    {
        ("sync-altstore.yml", "commit-sync"),
        ("adapters-sync.yml", "open-sync-pr"),
    }
)

BLOCK_SCALAR_RE = re.compile(r"^[|>](?:[+-]\d*|\d*[+-]?)$")
KEY_VALUE_RE = re.compile(r"^([A-Za-z0-9_.-]+)\s*:(.*)$")


@dataclass(frozen=True)
class CheckoutStep:
    workflow: str
    job: str
    line_number: int
    uses: str
    persist_credentials: str | None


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


def _extract_top_level_jobs_lines(lines: list[str]) -> list[tuple[int, str]]:
    start_idx: int | None = None
    for idx, raw_line in enumerate(lines):
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        if cleaned == "jobs:" or cleaned.startswith("jobs: "):
            start_idx = idx
            break
    if start_idx is None:
        return []

    block: list[tuple[int, str]] = []
    for idx in range(start_idx + 1, len(lines)):
        raw_line = lines[idx]
        if raw_line.strip() and not raw_line[0].isspace():
            break
        block.append((idx + 1, raw_line))
    return block


def _extract_jobs(workflow_text: str) -> dict[str, list[tuple[int, str]]]:
    lines = workflow_text.splitlines()
    jobs_lines = _extract_top_level_jobs_lines(lines)
    if not jobs_lines:
        return {}

    jobs: dict[str, list[tuple[int, str]]] = {}
    current_job: str | None = None
    job_indent: int | None = None
    block_scalar_indent: int | None = None

    for line_no, raw_line in jobs_lines:
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        stripped = cleaned.strip()
        if not stripped:
            if current_job is not None:
                jobs[current_job].append((line_no, raw_line))
            continue

        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if block_scalar_indent is not None:
            if indent > block_scalar_indent:
                if current_job is not None:
                    jobs[current_job].append((line_no, raw_line))
                continue
            block_scalar_indent = None

        if job_indent is None:
            job_indent = indent

        if indent == job_indent and stripped.endswith(":"):
            current_job = stripped[:-1].strip().strip("\"'")
            jobs[current_job] = []
        elif current_job is not None:
            jobs[current_job].append((line_no, raw_line))

        if _is_block_scalar_header(stripped):
            block_scalar_indent = indent

    return jobs


def _extract_steps_blocks(job_lines: list[tuple[int, str]]) -> list[list[tuple[int, str]]]:
    if not job_lines:
        return []

    prop_indent: int | None = None
    steps_lines: list[tuple[int, str]] = []
    in_steps = False
    block_scalar_indent: int | None = None

    for line_no, raw_line in job_lines:
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        stripped = cleaned.strip()
        if not stripped:
            if in_steps:
                steps_lines.append((line_no, raw_line))
            continue

        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if block_scalar_indent is not None:
            if indent > block_scalar_indent:
                if in_steps:
                    steps_lines.append((line_no, raw_line))
                continue
            block_scalar_indent = None

        if prop_indent is None:
            prop_indent = indent

        if indent == prop_indent:
            if stripped == "steps:" or stripped.startswith("steps: "):
                in_steps = True
            elif in_steps:
                break
        elif in_steps:
            steps_lines.append((line_no, raw_line))

        if _is_block_scalar_header(stripped):
            block_scalar_indent = indent

    if not steps_lines:
        return []

    steps: list[list[tuple[int, str]]] = []
    step_indent: int | None = None
    current_step: list[tuple[int, str]] | None = None
    block_scalar_indent = None

    for line_no, raw_line in steps_lines:
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        stripped = cleaned.strip()
        if not stripped:
            if current_step is not None:
                current_step.append((line_no, raw_line))
            continue

        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if block_scalar_indent is not None:
            if indent > block_scalar_indent:
                if current_step is not None:
                    current_step.append((line_no, raw_line))
                continue
            block_scalar_indent = None

        if step_indent is None and stripped.startswith("-"):
            step_indent = indent

        if step_indent is not None and indent == step_indent and stripped.startswith("-"):
            current_step = [(line_no, raw_line)]
            steps.append(current_step)
        elif current_step is not None:
            current_step.append((line_no, raw_line))

        content_for_scalar = (
            stripped[1:].lstrip()
            if step_indent is not None and indent == step_indent and stripped.startswith("-")
            else stripped
        )
        if _is_block_scalar_header(content_for_scalar):
            block_scalar_indent = indent

    return steps


def _parse_checkout_step(
    workflow_name: str,
    job_name: str,
    step_lines: list[tuple[int, str]],
) -> CheckoutStep | None:
    if not step_lines:
        return None

    first_line_no, first_raw = step_lines[0]
    first_indent = len(first_raw) - len(first_raw.lstrip(" "))
    uses_value: str | None = None
    uses_line_no = first_line_no
    persist_credentials: str | None = None

    # Normalize step properties as (line_no, prop_indent, cleaned_stripped).
    # For `- key: val`, the effective property indent is the column after `- `.
    normalized: list[tuple[int, int, str]] = []
    block_scalar_indent: int | None = None
    for idx, (line_no, raw_line) in enumerate(step_lines):
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        stripped = cleaned.strip()
        if not stripped:
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if block_scalar_indent is not None:
            if indent > block_scalar_indent:
                continue
            block_scalar_indent = None

        if idx == 0 and stripped.startswith("-"):
            after_dash = stripped[1:]
            if after_dash.strip():
                dash_offset = len(after_dash) - len(after_dash.lstrip(" "))
                eff_indent = first_indent + 1 + dash_offset
                content = after_dash.strip()
                normalized.append((line_no, eff_indent, content))
                if _is_block_scalar_header(content):
                    block_scalar_indent = eff_indent
            continue

        normalized.append((line_no, indent, stripped))
        if _is_block_scalar_header(stripped):
            block_scalar_indent = indent

    if not normalized:
        return None

    step_prop_indent = normalized[0][1]
    in_with = False
    with_child_indent: int | None = None

    for line_no, indent, content in normalized:
        if indent == step_prop_indent:
            in_with = False
            with_child_indent = None
            match = KEY_VALUE_RE.match(content)
            if not match:
                continue
            key, val = match.group(1), match.group(2).strip()
            if key == "uses":
                uses_value = val.strip("\"'")
                uses_line_no = line_no
            elif key == "with":
                in_with = True
        elif in_with and indent > step_prop_indent:
            if with_child_indent is None:
                with_child_indent = indent
            if indent == with_child_indent:
                match = KEY_VALUE_RE.match(content)
                if match and match.group(1) == "persist-credentials":
                    persist_credentials = match.group(2).strip().strip("\"'")

    if uses_value is None:
        return None
    if uses_value == "actions/checkout" or uses_value.startswith("actions/checkout@"):
        return CheckoutStep(
            workflow=workflow_name,
            job=job_name,
            line_number=uses_line_no,
            uses=uses_value,
            persist_credentials=persist_credentials,
        )
    return None


def find_checkout_steps(workflow_name: str, workflow_text: str) -> list[CheckoutStep]:
    """Return all actions/checkout steps declared in a workflow YAML document."""
    results: list[CheckoutStep] = []
    for job_name, job_lines in _extract_jobs(workflow_text).items():
        for step_lines in _extract_steps_blocks(job_lines):
            parsed = _parse_checkout_step(workflow_name, job_name, step_lines)
            if parsed is not None:
                results.append(parsed)
    return results


def validate_workflows_checkout_credentials(
    workflows: dict[str, str],
    *,
    allowlist: frozenset[tuple[str, str]] = PERSISTED_CREDENTIALS_ALLOWLIST,
) -> list[str]:
    """Validate that all non-allowlisted checkout steps set persist-credentials: false."""
    issues: list[str] = []
    found_jobs: set[tuple[str, str]] = set()
    checkout_jobs: set[tuple[str, str]] = set()

    for workflow_name, workflow_text in sorted(workflows.items()):
        jobs = _extract_jobs(workflow_text)
        for job_name in jobs:
            found_jobs.add((workflow_name, job_name))

        for step in find_checkout_steps(workflow_name, workflow_text):
            job_key = (step.workflow, step.job)
            checkout_jobs.add(job_key)
            if job_key in allowlist:
                continue
            if step.persist_credentials is None or step.persist_credentials.lower() != "false":
                issues.append(
                    f".github/workflows/{step.workflow}:{step.line_number} "
                    f"(job '{step.job}'): actions/checkout step must set "
                    f"'persist-credentials: false' (found {step.persist_credentials!r})."
                )

    for workflow_name, job_name in sorted(allowlist):
        if (workflow_name, job_name) not in found_jobs:
            issues.append(
                f"Allowlisted write job ({workflow_name!r}, {job_name!r}) no longer exists."
            )
        elif (workflow_name, job_name) not in checkout_jobs:
            issues.append(
                f"Allowlisted write job ({workflow_name!r}, {job_name!r}) "
                f"no longer contains an actions/checkout step."
            )

    return issues


class CheckWorkflowCheckoutCredentialsTest(unittest.TestCase):
    def test_repo_workflows_disable_persisted_checkout_credentials(self) -> None:
        workflow_paths = sorted(WORKFLOWS_DIR.glob("*.yml"))
        self.assertTrue(workflow_paths, msg=f"No workflow files found under {WORKFLOWS_DIR}")

        workflows = {path.name: path.read_text(encoding="utf-8") for path in workflow_paths}
        issues = validate_workflows_checkout_credentials(workflows)
        self.assertEqual(issues, [], msg="\n".join(issues))

    def test_detects_missing_with_block(self) -> None:
        workflow = """
name: Sample
on: [push]
jobs:
  lint:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - run: echo ok
"""
        issues = validate_workflows_checkout_credentials(
            {"sample.yml": workflow},
            allowlist=frozenset(),
        )
        self.assertEqual(len(issues), 1)
        self.assertIn("job 'lint'", issues[0])

    def test_detects_with_block_missing_persist_credentials(self) -> None:
        workflow = """
name: Sample
on: [push]
jobs:
  changes:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
        with:
          fetch-depth: 0
"""
        issues = validate_workflows_checkout_credentials(
            {"sample.yml": workflow},
            allowlist=frozenset(),
        )
        self.assertEqual(len(issues), 1)
        self.assertIn("job 'changes'", issues[0])

    def test_detects_persist_credentials_true(self) -> None:
        workflow = """
name: Sample
on: [push]
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout repo
        uses: actions/checkout@v4
        with:
          persist-credentials: true
"""
        issues = validate_workflows_checkout_credentials(
            {"sample.yml": workflow},
            allowlist=frozenset(),
        )
        self.assertEqual(len(issues), 1)
        self.assertIn("found 'true'", issues[0])

    def test_ignores_checkout_mentions_inside_run_block_scalar(self) -> None:
        workflow = """
name: Sample
on: [push]
jobs:
  audit:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
        with:
          fetch-depth: 0
          persist-credentials: false
      - name: Print example
        run: |
          cat <<'EOF'
          - uses: actions/checkout@v4
          EOF
"""
        issues = validate_workflows_checkout_credentials(
            {"sample.yml": workflow},
            allowlist=frozenset(),
        )
        self.assertEqual(issues, [])

    def test_detects_stale_allowlist_entry(self) -> None:
        workflow = """
name: Sample
on: [push]
jobs:
  audit:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
        with:
          persist-credentials: false
"""
        issues = validate_workflows_checkout_credentials(
            {"sample.yml": workflow},
            allowlist=frozenset({("sample.yml", "removed-job")}),
        )
        self.assertEqual(len(issues), 1)
        self.assertIn("no longer exists", issues[0])


if __name__ == "__main__":
    unittest.main()
