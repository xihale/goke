#!/usr/bin/env python3
"""Audit and apply GitHub environment deployment policies and verify workflow isolation.

Compares live GitHub Environments API state against .github/environments/release.json and
.github/environments/adapters-ci.json, and checks that:
- .github/workflows/release.yml binds ``verify`` to ``environment: adapters-ci`` (isolated from
  ``environment: release`` and release-only secrets) while retaining ``environment: release`` on
  ``build`` and ``publish``.
- .github/workflows/adapters-verify.yml binds ``verify-adapters`` to ``environment: adapters-ci``
  and never triggers on ``pull_request`` or ``pull_request_target``.
- .github/workflows/adapters-sync.yml binds ``verify-sync`` to ``environment: adapters-ci`` while
  keeping ``open-sync-pr`` unbound, and never triggers on ``pull_request`` or
  ``pull_request_target``.
- .github/workflows/release-environment-audit.yml binds ``audit-adapters-secret`` to
  ``environment: adapters-ci`` (isolated from release-only and admin secrets), keeps
  ``apply-release-environment`` and ``audit-release-environment`` unbound, and never triggers on
  ``pull_request`` or ``pull_request_target``.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_SPEC_PATH = ROOT / ".github" / "environments" / "release.json"
DEFAULT_ADAPTERS_CI_SPEC_PATH = ROOT / ".github" / "environments" / "adapters-ci.json"
DEFAULT_SPEC_PATHS = (DEFAULT_SPEC_PATH, DEFAULT_ADAPTERS_CI_SPEC_PATH)
DEFAULT_WORKFLOW_PATH = ROOT / ".github" / "workflows" / "release.yml"
DEFAULT_ADAPTERS_VERIFY_WORKFLOW_PATH = ROOT / ".github" / "workflows" / "adapters-verify.yml"
DEFAULT_ADAPTERS_SYNC_WORKFLOW_PATH = ROOT / ".github" / "workflows" / "adapters-sync.yml"
DEFAULT_AUDIT_WORKFLOW_PATH = ROOT / ".github" / "workflows" / "release-environment-audit.yml"
DEFAULT_API_URL = "https://api.github.com"
GITHUB_API_VERSION = "2022-11-28"
ALLOWED_ENVIRONMENT_NAMES = frozenset({"release", "adapters-ci"})
ALLOWED_POLICY_TYPES = frozenset({"branch", "tag"})
EXPECTED_POLICIES = frozenset({("branch", "main"), ("tag", "v*")})
REPO_SLUG_RE = re.compile(r"^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
GIT_REMOTE_RE = re.compile(
    r"^(?:https?://[^/]+/|ssh://git@[^/]+/|git@[^:]+:)([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+?)(?:\.git)?/?$"
)
RELEASE_ONLY_SECRET_RE = re.compile(r"secrets\.(?:SIGNING_KEYSTORE_[A-Z0-9_]+|POSTHOG_[A-Z0-9_]+)")
ADAPTERS_SSH_SECRET_RE = re.compile(r"secrets\.ADAPTERS_SSH_KEY\b")
ADMIN_SECRET_RE = re.compile(
    r"secrets\.(?:RELEASE_ENVIRONMENT_ADMIN_TOKEN|BRANCH_PROTECTION_ADMIN_TOKEN)\b"
)
ADAPTERS_SSH_PRINT_RE = re.compile(
    r"(?:echo|printf)\b[^\n]*(?:\$\{?ADAPTERS_SSH_KEY\b|secrets\.ADAPTERS_SSH_KEY\b)"
)


class EnvironmentAuditError(RuntimeError):
    """Base error for release environment validation or GitHub API failures."""


class GitHubApiError(EnvironmentAuditError):
    """Error raised when a GitHub Environments API request fails."""

    def __init__(self, status: int | None, message: str) -> None:
        super().__init__(message)
        self.status = status


def _normalize_policies(raw: Any, *, source: str) -> set[tuple[str, str]]:
    if not isinstance(raw, list) or not raw:
        raise EnvironmentAuditError(f"{source}: 'custom_branch_policies' must be a non-empty list.")
    policies: set[tuple[str, str]] = set()
    for entry in raw:
        if not isinstance(entry, dict):
            raise EnvironmentAuditError(
                f"{source}: each entry in 'custom_branch_policies' must be an object."
            )
        policy_type = entry.get("type")
        policy_name = entry.get("name")
        if policy_type not in ALLOWED_POLICY_TYPES:
            raise EnvironmentAuditError(
                f"{source}: invalid policy type {policy_type!r}; expected 'branch' or 'tag'."
            )
        if not isinstance(policy_name, str) or not policy_name.strip():
            raise EnvironmentAuditError(
                f"{source}: policy 'name' must be a non-empty string, got {policy_name!r}."
            )
        pair = (policy_type, policy_name.strip())
        if pair in policies:
            raise EnvironmentAuditError(
                f"{source}: duplicate deployment branch policy {policy_type}:{policy_name!r}."
            )
        policies.add(pair)
    return policies


def load_environment_spec(
    path: Path = DEFAULT_SPEC_PATH,
    *,
    expected_name: str | None = None,
) -> dict[str, Any]:
    """Load and validate a checked-in GitHub Environment JSON specification."""
    if not path.is_file():
        raise EnvironmentAuditError(f"Missing environment specification at {path}.")
    try:
        raw = path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as exc:
        raise EnvironmentAuditError(
            f"Unable to read environment specification {path}: {exc}"
        ) from exc
    try:
        spec = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise EnvironmentAuditError(
            f"Invalid JSON in environment specification {path}: {exc}"
        ) from exc
    validate_environment_spec(spec, source=str(path), expected_name=expected_name)
    return spec


def validate_environment_spec(
    spec: Any,
    *,
    source: str = "environment spec",
    expected_name: str | None = None,
) -> None:
    """Validate that a local environment spec restricts refs without manual gates."""
    if not isinstance(spec, dict):
        raise EnvironmentAuditError(f"{source}: environment specification must be a JSON object.")

    name = spec.get("name")
    if expected_name is not None:
        if name != expected_name:
            raise EnvironmentAuditError(
                f"{source}: 'name' must be {expected_name!r}, got {name!r}."
            )
    elif name not in ALLOWED_ENVIRONMENT_NAMES:
        allowed = sorted(ALLOWED_ENVIRONMENT_NAMES)
        raise EnvironmentAuditError(f"{source}: 'name' must be one of {allowed}, got {name!r}.")

    wait_timer = spec.get("wait_timer", 0)
    if not isinstance(wait_timer, int) or isinstance(wait_timer, bool) or wait_timer != 0:
        raise EnvironmentAuditError(
            f"{source}: 'wait_timer' must be 0 so automated workflows and tag releases do not block, "
            f"got {wait_timer!r}."
        )

    reviewers = spec.get("reviewers", [])
    if reviewers != []:
        raise EnvironmentAuditError(
            f"{source}: 'reviewers' must be empty (no manual reviewer gates), got {reviewers!r}."
        )

    dbp = spec.get("deployment_branch_policy")
    if not isinstance(dbp, dict):
        raise EnvironmentAuditError(f"{source}: 'deployment_branch_policy' must be an object.")
    if dbp.get("protected_branches") is not False:
        raise EnvironmentAuditError(
            f"{source}: 'deployment_branch_policy.protected_branches' must be false."
        )
    if dbp.get("custom_branch_policies") is not True:
        raise EnvironmentAuditError(
            f"{source}: 'deployment_branch_policy.custom_branch_policies' must be true."
        )

    policies = _normalize_policies(spec.get("custom_branch_policies"), source=source)
    if policies != EXPECTED_POLICIES:
        formatted = sorted(f"{t}:{n}" for t, n in policies)
        expected = sorted(f"{t}:{n}" for t, n in EXPECTED_POLICIES)
        raise EnvironmentAuditError(
            f"{source}: 'custom_branch_policies' must allow only {expected}, got {formatted}."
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


def _extract_top_level_block(lines: list[str], key: str) -> list[str]:
    prefix = f"{key}:"
    start_idx: int | None = None
    for idx, raw_line in enumerate(lines):
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        if cleaned == prefix or cleaned.startswith(f"{prefix} "):
            start_idx = idx
            break
    if start_idx is None:
        return []
    block = [lines[start_idx]]
    for raw_line in lines[start_idx + 1 :]:
        if raw_line.strip() and not raw_line[0].isspace():
            break
        block.append(raw_line)
    return block


def _extract_jobs(workflow_text: str) -> dict[str, list[str]]:
    lines = workflow_text.splitlines()
    jobs_block = _extract_top_level_block(lines, "jobs")
    if not jobs_block:
        return {}

    jobs: dict[str, list[str]] = {}
    current_job: str | None = None
    job_indent: int | None = None

    for raw_line in jobs_block[1:]:
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        if not cleaned.strip():
            if current_job is not None:
                jobs[current_job].append(raw_line)
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if job_indent is None:
            job_indent = indent
        if indent == job_indent and cleaned.lstrip(" ").endswith(":"):
            current_job = cleaned.strip()[:-1].strip().strip("\"'")
            jobs[current_job] = []
        elif current_job is not None:
            jobs[current_job].append(raw_line)

    return jobs


def _extract_job_environment(job_lines: list[str]) -> str | None:
    if not job_lines:
        return None
    prop_indent: int | None = None
    for idx, raw_line in enumerate(job_lines):
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        if not cleaned.strip():
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if prop_indent is None:
            prop_indent = indent
        if indent != prop_indent:
            continue
        stripped = cleaned.strip()
        if stripped.startswith("environment:"):
            inline = stripped[len("environment:") :].strip()
            if inline:
                return inline.strip("\"'")
            for sub_line in job_lines[idx + 1 :]:
                sub_clean = _strip_yaml_comment(sub_line).rstrip()
                if not sub_clean.strip():
                    continue
                sub_indent = len(sub_line) - len(sub_line.lstrip(" "))
                if sub_indent <= prop_indent:
                    break
                sub_stripped = sub_clean.strip()
                if sub_stripped.startswith("name:"):
                    return sub_stripped[len("name:") :].strip().strip("\"'")
            return ""
    return None


def _extract_job_needs(job_lines: list[str]) -> list[str]:
    if not job_lines:
        return []
    prop_indent: int | None = None
    for idx, raw_line in enumerate(job_lines):
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        if not cleaned.strip():
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if prop_indent is None:
            prop_indent = indent
        if indent != prop_indent:
            continue
        stripped = cleaned.strip()
        if stripped.startswith("needs:"):
            inline = stripped[len("needs:") :].strip()
            if inline:
                if inline.startswith("[") and inline.endswith("]"):
                    inner = inline[1:-1].strip()
                    if not inner:
                        return []
                    return [item.strip().strip("\"'") for item in inner.split(",") if item.strip()]
                return [inline.strip("\"'")]
            needs: list[str] = []
            for sub_line in job_lines[idx + 1 :]:
                sub_clean = _strip_yaml_comment(sub_line).rstrip()
                if not sub_clean.strip():
                    continue
                sub_indent = len(sub_line) - len(sub_line.lstrip(" "))
                if sub_indent <= prop_indent:
                    break
                sub_stripped = sub_clean.strip()
                if sub_stripped.startswith("- "):
                    value = sub_stripped[2:].strip().strip("\"'")
                    if value:
                        needs.append(value)
            return needs
    return []


def _extract_step_with_values(
    job_lines: list[str],
    *,
    uses_prefix: str,
    key: str,
) -> list[str | None]:
    if not job_lines:
        return []
    prop_indent: int | None = None
    steps_lines: list[str] = []
    in_steps = False
    for raw_line in job_lines:
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        if not cleaned.strip():
            if in_steps:
                steps_lines.append(raw_line)
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if prop_indent is None:
            prop_indent = indent
        if indent == prop_indent:
            if in_steps:
                break
            if cleaned.strip() == "steps:":
                in_steps = True
            continue
        if in_steps:
            steps_lines.append(raw_line)

    if not steps_lines:
        return []

    steps: list[list[tuple[int, str]]] = []
    step_indent: int | None = None
    for raw_line in steps_lines:
        cleaned = _strip_yaml_comment(raw_line).rstrip()
        if not cleaned.strip():
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        stripped = cleaned.strip()
        if step_indent is None and stripped.startswith("-"):
            step_indent = indent
        if (
            step_indent is not None
            and indent == step_indent
            and (stripped == "-" or stripped.startswith("- "))
        ):
            steps.append([])
            after_dash = stripped[1:].lstrip(" ")
            if after_dash:
                key_indent = indent + (len(stripped) - len(after_dash))
                steps[-1].append((key_indent, after_dash))
        elif steps:
            steps[-1].append((indent, stripped))

    values: list[str | None] = []
    key_prefix = f"{key}:"
    for step in steps:
        if not step:
            continue
        step_key_indent = min(indent for indent, _ in step)
        uses_val: str | None = None
        for indent, text in step:
            if indent == step_key_indent and text.startswith("uses:"):
                uses_val = text[len("uses:") :].strip().strip("\"'")
                break
        if uses_val is None or not (
            uses_val == uses_prefix or uses_val.startswith(f"{uses_prefix}@")
        ):
            continue

        found_value: str | None = None
        for idx, (indent, text) in enumerate(step):
            if indent == step_key_indent and text == "with:":
                for sub_indent, sub_text in step[idx + 1 :]:
                    if sub_indent <= step_key_indent:
                        break
                    if sub_text.startswith(key_prefix):
                        found_value = sub_text[len(key_prefix) :].strip().strip("\"'")
                        break
                break
        values.append(found_value)

    return values


def _has_pr_trigger(workflow_text: str) -> bool:
    lines = workflow_text.splitlines()
    on_block = _extract_top_level_block(lines, "on")
    on_text = "\n".join(_strip_yaml_comment(line) for line in on_block)
    return bool(re.search(r"\bpull_request(?:_target)?\b", on_text))


def validate_release_workflow(
    workflow_text: str,
    *,
    source: str = ".github/workflows/release.yml",
) -> list[str]:
    """Verify release.yml isolates verify, gates build on verify, and keeps verify cache read-only."""
    issues: list[str] = []

    if _has_pr_trigger(workflow_text):
        issues.append(
            f"{source}: release workflow must not trigger on pull_request or pull_request_target."
        )

    jobs = _extract_jobs(workflow_text)
    if not jobs:
        return [f"{source}: no jobs found in workflow."]

    if "verify" not in jobs:
        issues.append(f"{source}: missing 'verify' job.")
    else:
        verify_lines = jobs["verify"]
        verify_env = _extract_job_environment(verify_lines)
        if verify_env == "release":
            issues.append(
                f"{source}: job 'verify' must not bind 'environment: release' "
                "(unit tests must stay isolated from signing and PostHog secrets)."
            )
        elif verify_env != "adapters-ci":
            issues.append(
                f"{source}: job 'verify' must bind 'environment: adapters-ci', got {verify_env!r}."
            )
        verify_body = "\n".join(_strip_yaml_comment(line) for line in verify_lines)
        leaked = sorted(set(RELEASE_ONLY_SECRET_RE.findall(verify_body)))
        if leaked:
            issues.append(
                f"{source}: job 'verify' must not reference release-only secrets: {', '.join(leaked)}."
            )
        for required_cmd in (
            "scripts/check_strings.py",
            "scripts/check_ui_rules.py",
            "spotlessCheck",
            ":core:test",
            ":adapters:testDebugUnitTest",
            ":app:testDebugUnitTest",
        ):
            if required_cmd not in verify_body:
                issues.append(f"{source}: job 'verify' is missing required check {required_cmd!r}.")
        gradle_cache_read_only = _extract_step_with_values(
            verify_lines,
            uses_prefix="gradle/actions/setup-gradle",
            key="cache-read-only",
        )
        if not gradle_cache_read_only:
            issues.append(
                f"{source}: job 'verify' must configure 'gradle/actions/setup-gradle' "
                "with 'cache-read-only: true'."
            )
        elif any(val is None or val.lower() != "true" for val in gradle_cache_read_only):
            issues.append(
                f"{source}: job 'verify' must set 'cache-read-only: true' on "
                f"'gradle/actions/setup-gradle', got {gradle_cache_read_only!r}."
            )

    for release_job in ("build", "publish"):
        if release_job not in jobs:
            issues.append(f"{source}: missing {release_job!r} job.")
            continue
        env_name = _extract_job_environment(jobs[release_job])
        if env_name != "release":
            issues.append(
                f"{source}: job {release_job!r} must bind 'environment: release', got {env_name!r}."
            )

    if "build" in jobs:
        build_needs = _extract_job_needs(jobs["build"])
        if "verify" not in build_needs:
            issues.append(
                f"{source}: job 'build' must depend on 'verify' via 'needs' "
                f"(got {build_needs!r}) so unverified commits cannot access 'environment: release'."
            )

    return issues


def validate_adapters_verify_workflow(
    workflow_text: str,
    *,
    source: str = ".github/workflows/adapters-verify.yml",
) -> list[str]:
    """Verify adapters-verify.yml binds verify-adapters to adapters-ci without PR triggers."""
    issues: list[str] = []

    if _has_pr_trigger(workflow_text):
        issues.append(
            f"{source}: adapters-verify workflow must not trigger on pull_request or "
            "pull_request_target."
        )

    jobs = _extract_jobs(workflow_text)
    if not jobs:
        return [f"{source}: no jobs found in workflow."]

    if "verify-adapters" not in jobs:
        issues.append(f"{source}: missing 'verify-adapters' job.")
    else:
        job_lines = jobs["verify-adapters"]
        env_name = _extract_job_environment(job_lines)
        if env_name == "release":
            issues.append(
                f"{source}: job 'verify-adapters' must not bind 'environment: release' "
                "(adapter tests must stay isolated from signing and PostHog secrets)."
            )
        elif env_name != "adapters-ci":
            issues.append(
                f"{source}: job 'verify-adapters' must bind 'environment: adapters-ci', "
                f"got {env_name!r}."
            )
        job_body = "\n".join(_strip_yaml_comment(line) for line in job_lines)
        leaked = sorted(set(RELEASE_ONLY_SECRET_RE.findall(job_body)))
        if leaked:
            issues.append(
                f"{source}: job 'verify-adapters' must not reference release-only secrets: "
                f"{', '.join(leaked)}."
            )

    return issues


def validate_adapters_sync_workflow(
    workflow_text: str,
    *,
    source: str = ".github/workflows/adapters-sync.yml",
) -> list[str]:
    """Verify adapters-sync.yml binds verify-sync to adapters-ci and keeps open-sync-pr unbound."""
    issues: list[str] = []

    if _has_pr_trigger(workflow_text):
        issues.append(
            f"{source}: adapters-sync workflow must not trigger on pull_request or "
            "pull_request_target."
        )

    jobs = _extract_jobs(workflow_text)
    if not jobs:
        return [f"{source}: no jobs found in workflow."]

    if "verify-sync" not in jobs:
        issues.append(f"{source}: missing 'verify-sync' job.")
    else:
        verify_lines = jobs["verify-sync"]
        verify_env = _extract_job_environment(verify_lines)
        if verify_env == "release":
            issues.append(
                f"{source}: job 'verify-sync' must not bind 'environment: release' "
                "(adapter sync verification must stay isolated from signing and PostHog secrets)."
            )
        elif verify_env != "adapters-ci":
            issues.append(
                f"{source}: job 'verify-sync' must bind 'environment: adapters-ci', "
                f"got {verify_env!r}."
            )
        verify_body = "\n".join(_strip_yaml_comment(line) for line in verify_lines)
        leaked = sorted(set(RELEASE_ONLY_SECRET_RE.findall(verify_body)))
        if leaked:
            issues.append(
                f"{source}: job 'verify-sync' must not reference release-only secrets: "
                f"{', '.join(leaked)}."
            )

    if "open-sync-pr" not in jobs:
        issues.append(f"{source}: missing 'open-sync-pr' job.")
    else:
        open_lines = jobs["open-sync-pr"]
        open_env = _extract_job_environment(open_lines)
        if open_env is not None:
            issues.append(
                f"{source}: job 'open-sync-pr' must stay unbound (outside 'adapters-ci' and "
                f"'release'), got {open_env!r}."
            )
        open_body = "\n".join(_strip_yaml_comment(line) for line in open_lines)
        leaked = sorted(set(RELEASE_ONLY_SECRET_RE.findall(open_body)))
        if leaked:
            issues.append(
                f"{source}: job 'open-sync-pr' must not reference release-only secrets: "
                f"{', '.join(leaked)}."
            )
        if ADAPTERS_SSH_SECRET_RE.search(open_body):
            issues.append(
                f"{source}: job 'open-sync-pr' must not reference secrets.ADAPTERS_SSH_KEY."
            )

    return issues


def validate_release_environment_audit_workflow(
    workflow_text: str,
    *,
    source: str = ".github/workflows/release-environment-audit.yml",
) -> list[str]:
    """Verify release-environment-audit.yml isolates apply/audit jobs and checks adapters-ci secret."""
    issues: list[str] = []

    if _has_pr_trigger(workflow_text):
        issues.append(
            f"{source}: release-environment-audit workflow must not trigger on pull_request or "
            "pull_request_target."
        )

    jobs = _extract_jobs(workflow_text)
    if not jobs:
        return [f"{source}: no jobs found in workflow."]

    for unbound_job in ("apply-release-environment", "audit-release-environment"):
        if unbound_job not in jobs:
            issues.append(f"{source}: missing {unbound_job!r} job.")
            continue
        job_lines = jobs[unbound_job]
        job_env = _extract_job_environment(job_lines)
        if job_env is not None:
            issues.append(
                f"{source}: job {unbound_job!r} must stay unbound (outside 'adapters-ci' and "
                f"'release'), got {job_env!r}."
            )
        job_body = "\n".join(_strip_yaml_comment(line) for line in job_lines)
        leaked = sorted(set(RELEASE_ONLY_SECRET_RE.findall(job_body)))
        if leaked:
            issues.append(
                f"{source}: job {unbound_job!r} must not reference release-only secrets: "
                f"{', '.join(leaked)}."
            )
        if ADAPTERS_SSH_SECRET_RE.search(job_body):
            issues.append(
                f"{source}: job {unbound_job!r} must not reference secrets.ADAPTERS_SSH_KEY."
            )
        if unbound_job == "audit-release-environment":
            admin_leaked = sorted(set(ADMIN_SECRET_RE.findall(job_body)))
            if admin_leaked:
                issues.append(
                    f"{source}: job {unbound_job!r} must not reference admin secrets: "
                    f"{', '.join(admin_leaked)}."
                )

    if "audit-adapters-secret" not in jobs:
        issues.append(f"{source}: missing 'audit-adapters-secret' job.")
    else:
        secret_lines = jobs["audit-adapters-secret"]
        secret_env = _extract_job_environment(secret_lines)
        if secret_env == "release":
            issues.append(
                f"{source}: job 'audit-adapters-secret' must not bind 'environment: release' "
                "(secret presence check must stay isolated from signing and PostHog secrets)."
            )
        elif secret_env != "adapters-ci":
            issues.append(
                f"{source}: job 'audit-adapters-secret' must bind 'environment: adapters-ci', "
                f"got {secret_env!r}."
            )
        secret_body = "\n".join(_strip_yaml_comment(line) for line in secret_lines)
        leaked = sorted(set(RELEASE_ONLY_SECRET_RE.findall(secret_body)))
        if leaked:
            issues.append(
                f"{source}: job 'audit-adapters-secret' must not reference release-only secrets: "
                f"{', '.join(leaked)}."
            )
        admin_leaked = sorted(set(ADMIN_SECRET_RE.findall(secret_body)))
        if admin_leaked:
            issues.append(
                f"{source}: job 'audit-adapters-secret' must not reference admin secrets: "
                f"{', '.join(admin_leaked)}."
            )
        if not ADAPTERS_SSH_SECRET_RE.search(secret_body):
            issues.append(
                f"{source}: job 'audit-adapters-secret' must verify secrets.ADAPTERS_SSH_KEY "
                "presence."
            )
        if ADAPTERS_SSH_PRINT_RE.search(secret_body):
            issues.append(
                f"{source}: job 'audit-adapters-secret' must not print or echo ADAPTERS_SSH_KEY."
            )
        if "xihale/goke" not in secret_body:
            issues.append(
                f"{source}: job 'audit-adapters-secret' must scope failure to 'xihale/goke' "
                "so forks continue to pass cleanly."
            )

    return issues


def _read_workflow(path: Path, *, label: str) -> str:
    if not path.is_file():
        raise EnvironmentAuditError(f"Missing {label} workflow at {path}.")
    try:
        return path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as exc:
        raise EnvironmentAuditError(f"Unable to read {label} workflow {path}: {exc}") from exc


def load_and_validate_workflow(path: Path = DEFAULT_WORKFLOW_PATH) -> list[str]:
    """Read release.yml and run release isolation validation checks."""
    text = _read_workflow(path, label="release")
    return validate_release_workflow(text, source=str(path))


def load_and_validate_workflows(
    *,
    release_workflow: Path = DEFAULT_WORKFLOW_PATH,
    adapters_verify_workflow: Path = DEFAULT_ADAPTERS_VERIFY_WORKFLOW_PATH,
    adapters_sync_workflow: Path = DEFAULT_ADAPTERS_SYNC_WORKFLOW_PATH,
    audit_workflow: Path = DEFAULT_AUDIT_WORKFLOW_PATH,
) -> list[str]:
    """Read and validate release, adapters-verify, adapters-sync, and audit workflows."""
    issues: list[str] = []
    issues.extend(load_and_validate_workflow(release_workflow))
    issues.extend(
        validate_adapters_verify_workflow(
            _read_workflow(adapters_verify_workflow, label="adapters-verify"),
            source=str(adapters_verify_workflow),
        )
    )
    issues.extend(
        validate_adapters_sync_workflow(
            _read_workflow(adapters_sync_workflow, label="adapters-sync"),
            source=str(adapters_sync_workflow),
        )
    )
    issues.extend(
        validate_release_environment_audit_workflow(
            _read_workflow(audit_workflow, label="release-environment-audit"),
            source=str(audit_workflow),
        )
    )
    return issues


def parse_repo_from_remote_url(url: str) -> str | None:
    """Extract 'owner/repo' from a GitHub HTTPS or SSH remote URL."""
    match = GIT_REMOTE_RE.match(url.strip())
    return match.group(1) if match else None


def resolve_repo(explicit_repo: str | None = None, *, cwd: Path = ROOT) -> str:
    """Resolve the target GitHub 'owner/repo' from CLI arg, env, or git origin remote."""
    candidate = explicit_repo or os.environ.get("GITHUB_REPOSITORY")
    if candidate:
        candidate = candidate.strip()
        if REPO_SLUG_RE.fullmatch(candidate):
            return candidate
        raise EnvironmentAuditError(
            f"Invalid repository slug {candidate!r}; expected 'owner/repo'."
        )

    try:
        proc = subprocess.run(
            ["git", "remote", "get-url", "origin"],
            cwd=cwd,
            check=True,
            capture_output=True,
            text=True,
        )
    except (OSError, subprocess.CalledProcessError) as exc:
        raise EnvironmentAuditError(
            "Unable to infer repository from git remote 'origin'. Pass --repo owner/repo."
        ) from exc

    parsed = parse_repo_from_remote_url(proc.stdout)
    if not parsed:
        raise EnvironmentAuditError(
            f"Unsupported git origin URL {proc.stdout.strip()!r}. Pass --repo owner/repo."
        )
    return parsed


def resolve_token(explicit_token: str | None = None) -> str | None:
    """Resolve an optional GitHub API token from CLI flag or standard environment variables."""
    for value in (explicit_token, os.environ.get("GH_TOKEN"), os.environ.get("GITHUB_TOKEN")):
        if value and value.strip():
            return value.strip()
    return None


def _format_api_error(
    status: int | None,
    body_text: str,
    *,
    repo: str,
    method: str,
    endpoint: str,
    is_apply: bool,
) -> GitHubApiError:
    api_message = body_text.strip()
    try:
        parsed = json.loads(body_text)
    except json.JSONDecodeError:
        parsed = None
    if isinstance(parsed, dict) and isinstance(parsed.get("message"), str):
        api_message = parsed["message"]

    if status in (401, 403):
        guidance = (
            "Pass a maintainer token with 'Environments: Read and write' / "
            "'Administration: Read and write' permission via --token or GH_TOKEN."
            if is_apply
            else "Ensure GH_TOKEN/GITHUB_TOKEN has read access to repository environments."
        )
        return GitHubApiError(
            status,
            f"GitHub API authorization error ({status}) for {repo} ({method} {endpoint}): "
            f"{api_message or 'Forbidden'}. {guidance}",
        )

    if status == 404:
        return GitHubApiError(
            status,
            f"GitHub API returned 404 for {repo} ({method} {endpoint}): "
            f"{api_message or 'Not Found'}.",
        )

    status_label = f"HTTP {status}" if status is not None else "network error"
    return GitHubApiError(
        status,
        f"GitHub API request failed ({status_label}) for {repo} ({method} {endpoint}): "
        f"{api_message or 'unknown error'}",
    )


class GitHubEnvironmentsClient:
    """Minimal stdlib HTTP client for the GitHub Environments REST API."""

    def __init__(
        self,
        *,
        api_url: str = DEFAULT_API_URL,
        token: str | None = None,
        timeout: int = 20,
    ) -> None:
        self.api_url = api_url.rstrip("/")
        self.token = token
        self.timeout = timeout

    def _request(
        self,
        method: str,
        endpoint: str,
        *,
        repo: str,
        payload: dict[str, Any] | None = None,
        is_apply: bool = False,
    ) -> Any:
        url = f"{self.api_url}{endpoint}"
        headers = {
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": GITHUB_API_VERSION,
            "User-Agent": "goke-release-environment-audit",
        }
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"

        data: bytes | None = None
        if payload is not None:
            data = json.dumps(payload).encode("utf-8")
            headers["Content-Type"] = "application/json"

        request = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=self.timeout) as response:
                raw = response.read().decode("utf-8")
                return json.loads(raw) if raw.strip() else None
        except urllib.error.HTTPError as exc:
            body_text = exc.read().decode("utf-8", errors="replace")
            raise _format_api_error(
                exc.code,
                body_text,
                repo=repo,
                method=method,
                endpoint=endpoint,
                is_apply=is_apply,
            ) from exc
        except (urllib.error.URLError, TimeoutError, OSError) as exc:
            raise _format_api_error(
                None,
                str(exc),
                repo=repo,
                method=method,
                endpoint=endpoint,
                is_apply=is_apply,
            ) from exc

    def _env_endpoint(self, repo: str, environment_name: str) -> str:
        owner, name = repo.split("/", 1)
        return (
            f"/repos/{urllib.parse.quote(owner)}/{urllib.parse.quote(name)}"
            f"/environments/{urllib.parse.quote(environment_name, safe='')}"
        )

    def get_environment(self, repo: str, environment_name: str) -> dict[str, Any]:
        endpoint = self._env_endpoint(repo, environment_name)
        response = self._request("GET", endpoint, repo=repo)
        if not isinstance(response, dict):
            raise EnvironmentAuditError(
                f"Unexpected environment response for {repo} environment {environment_name!r}."
            )
        return response

    def upsert_environment(
        self,
        repo: str,
        environment_name: str,
        payload: dict[str, Any],
    ) -> dict[str, Any]:
        endpoint = self._env_endpoint(repo, environment_name)
        response = self._request("PUT", endpoint, repo=repo, payload=payload, is_apply=True)
        if not isinstance(response, dict):
            raise EnvironmentAuditError(
                f"Unexpected response when updating {repo} environment {environment_name!r}."
            )
        return response

    def list_deployment_branch_policies(
        self,
        repo: str,
        environment_name: str,
    ) -> list[dict[str, Any]]:
        endpoint = f"{self._env_endpoint(repo, environment_name)}/deployment-branch-policies"
        response = self._request("GET", endpoint, repo=repo)
        if not isinstance(response, dict) or not isinstance(response.get("branch_policies"), list):
            raise EnvironmentAuditError(
                f"Unexpected deployment branch policies response for {repo} "
                f"environment {environment_name!r}."
            )
        return [item for item in response["branch_policies"] if isinstance(item, dict)]

    def create_deployment_branch_policy(
        self,
        repo: str,
        environment_name: str,
        *,
        name: str,
        policy_type: str,
    ) -> dict[str, Any]:
        endpoint = f"{self._env_endpoint(repo, environment_name)}/deployment-branch-policies"
        response = self._request(
            "POST",
            endpoint,
            repo=repo,
            payload={"name": name, "type": policy_type},
            is_apply=True,
        )
        if not isinstance(response, dict):
            raise EnvironmentAuditError(
                f"Unexpected response creating policy {policy_type}:{name!r} on {repo}."
            )
        return response

    def delete_deployment_branch_policy(
        self,
        repo: str,
        environment_name: str,
        policy_id: int,
    ) -> None:
        endpoint = (
            f"{self._env_endpoint(repo, environment_name)}/deployment-branch-policies/{policy_id}"
        )
        self._request("DELETE", endpoint, repo=repo, is_apply=True)


def audit_environment(
    spec: dict[str, Any],
    live_env: dict[str, Any],
    live_policies: list[dict[str, Any]] | None,
) -> list[str]:
    """Compare live GitHub Environment and deployment branch policies against spec."""
    issues: list[str] = []
    env_name = spec["name"]

    dbp = live_env.get("deployment_branch_policy")
    if not isinstance(dbp, dict):
        issues.append(
            f"environment {env_name!r}: deployment_branch_policy is {dbp!r}, "
            "expected custom_branch_policies: true."
        )
    else:
        if dbp.get("custom_branch_policies") is not True:
            issues.append(
                f"environment {env_name!r}: deployment_branch_policy.custom_branch_policies is "
                f"{dbp.get('custom_branch_policies')!r}, expected true."
            )
        if dbp.get("protected_branches") is not False:
            issues.append(
                f"environment {env_name!r}: deployment_branch_policy.protected_branches is "
                f"{dbp.get('protected_branches')!r}, expected false."
            )

    protection_rules = live_env.get("protection_rules")
    if isinstance(protection_rules, list):
        for rule in protection_rules:
            if not isinstance(rule, dict):
                continue
            rule_type = rule.get("type")
            if rule_type == "required_reviewers" and rule.get("reviewers"):
                issues.append(
                    f"environment {env_name!r}: unexpected required_reviewers protection rule "
                    "(tag-triggered releases must stay automated without manual reviewer gates)."
                )
            elif rule_type == "wait_timer" and int(rule.get("wait_timer") or 0) > 0:
                issues.append(
                    f"environment {env_name!r}: wait_timer is {rule.get('wait_timer')!r}, expected 0."
                )

    expected_set = _normalize_policies(spec["custom_branch_policies"], source="spec")
    if live_policies is None:
        issues.append(
            f"environment {env_name!r}: deployment-branch-policies endpoint returned 404 "
            "(custom deployment branch policies are not enabled)."
        )
        return issues

    actual_set: set[tuple[str, str]] = set()
    for policy in live_policies:
        p_type = policy.get("type")
        p_name = policy.get("name")
        if isinstance(p_type, str) and isinstance(p_name, str):
            actual_set.add((p_type, p_name))

    missing = sorted(expected_set - actual_set)
    extra = sorted(actual_set - expected_set)
    if missing:
        formatted = ", ".join(f"{t}:{n}" for t, n in missing)
        issues.append(
            f"environment {env_name!r}: missing required deployment branch policies: {formatted}."
        )
    if extra:
        formatted = ", ".join(f"{t}:{n}" for t, n in extra)
        issues.append(
            f"environment {env_name!r}: unexpected extra deployment branch policies: {formatted}."
        )

    return issues


def apply_environment(
    client: GitHubEnvironmentsClient,
    repo: str,
    spec: dict[str, Any],
) -> tuple[list[tuple[str, str]], list[tuple[str, str]]]:
    """Reconcile the GitHub Environment and its custom deployment branch/tag policies."""
    env_name = spec["name"]
    env_payload = {
        "wait_timer": spec.get("wait_timer", 0),
        "prevent_self_review": spec.get("prevent_self_review", False),
        "reviewers": spec.get("reviewers", []),
        "deployment_branch_policy": spec["deployment_branch_policy"],
    }
    client.upsert_environment(repo, env_name, env_payload)

    existing = client.list_deployment_branch_policies(repo, env_name)
    desired = _normalize_policies(spec["custom_branch_policies"], source="spec")

    existing_pairs: set[tuple[str, str]] = set()
    deleted: list[tuple[str, str]] = []
    for item in existing:
        p_type = item.get("type")
        p_name = item.get("name")
        p_id = item.get("id")
        if isinstance(p_type, str) and isinstance(p_name, str):
            pair = (p_type, p_name)
            if pair in desired and pair not in existing_pairs:
                existing_pairs.add(pair)
            elif isinstance(p_id, int):
                client.delete_deployment_branch_policy(repo, env_name, p_id)
                deleted.append(pair)

    created: list[tuple[str, str]] = []
    for p_type, p_name in sorted(desired - existing_pairs):
        client.create_deployment_branch_policy(
            repo,
            env_name,
            name=p_name,
            policy_type=p_type,
        )
        created.append((p_type, p_name))

    return created, deleted


def _display_path(path: Path) -> str:
    try:
        return str(path.relative_to(ROOT))
    except ValueError:
        return str(path)


def build_remediation_command(
    repo: str,
    spec_paths: Path | list[Path] | tuple[Path, ...],
) -> str:
    """Format the manual maintainer command to reconcile GitHub environments."""
    if isinstance(spec_paths, Path):
        paths: list[Path] = [spec_paths]
    else:
        paths = list(spec_paths)
    if tuple(paths) == DEFAULT_SPEC_PATHS:
        return (
            f"GH_TOKEN=<maintainer-token> python3 scripts/check_release_environment.py "
            f"--repo {repo} --apply"
        )
    spec_flags = " ".join(f"--spec {_display_path(path)}" for path in paths)
    return (
        f"GH_TOKEN=<maintainer-token> python3 scripts/check_release_environment.py "
        f"--repo {repo} {spec_flags} --apply"
    )


def build_remediation_guidance(
    repo: str,
    spec_paths: Path | list[Path] | tuple[Path, ...],
) -> list[str]:
    """Format actionable remediation steps for missing environment policies and secrets."""
    cli_command = build_remediation_command(repo, spec_paths)
    return [
        (
            "Remediation (policies): run workflow 'Release Environment Audit' with apply=true "
            "(gh workflow run release-environment-audit.yml -f apply=true), or run locally: "
            f"{cli_command}"
        ),
        (
            f"Remediation (secrets): ensure the read-only ADAPTERS_SSH_KEY deploy key is "
            f"configured in {repo} Settings -> Environments -> adapters-ci and "
            "Settings -> Environments -> release."
        ),
    ]


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description=(
            "Audit or apply GitHub environment deployment policies against "
            ".github/environments/release.json and .github/environments/adapters-ci.json "
            "and validate release.yml, adapters-verify.yml, and adapters-sync.yml isolation."
        )
    )
    parser.add_argument(
        "--repo",
        default=None,
        help="GitHub repository in 'owner/repo' format (default: GITHUB_REPOSITORY or git origin).",
    )
    parser.add_argument(
        "--spec",
        action="append",
        type=Path,
        default=None,
        help=(
            "Path to a checked-in environment spec JSON (repeatable; defaults to both "
            ".github/environments/release.json and .github/environments/adapters-ci.json)."
        ),
    )
    parser.add_argument(
        "--workflow",
        type=Path,
        default=DEFAULT_WORKFLOW_PATH,
        help="Path to the release workflow YAML (default: .github/workflows/release.yml).",
    )
    parser.add_argument(
        "--adapters-verify-workflow",
        type=Path,
        default=DEFAULT_ADAPTERS_VERIFY_WORKFLOW_PATH,
        help=(
            "Path to the adapters-verify workflow YAML "
            "(default: .github/workflows/adapters-verify.yml)."
        ),
    )
    parser.add_argument(
        "--adapters-sync-workflow",
        type=Path,
        default=DEFAULT_ADAPTERS_SYNC_WORKFLOW_PATH,
        help=(
            "Path to the adapters-sync workflow YAML "
            "(default: .github/workflows/adapters-sync.yml)."
        ),
    )
    parser.add_argument(
        "--audit-workflow",
        type=Path,
        default=DEFAULT_AUDIT_WORKFLOW_PATH,
        help=(
            "Path to the release-environment-audit workflow YAML "
            "(default: .github/workflows/release-environment-audit.yml)."
        ),
    )
    parser.add_argument(
        "--api-url",
        default=os.environ.get("GITHUB_API_URL", DEFAULT_API_URL),
        help="GitHub REST API base URL (default: GITHUB_API_URL or https://api.github.com).",
    )
    parser.add_argument(
        "--token",
        default=None,
        help="GitHub API token (default: GH_TOKEN or GITHUB_TOKEN). Required for --apply.",
    )
    parser.add_argument(
        "--apply",
        action="store_true",
        help="Reconcile live GitHub environments from --spec (requires maintainer token).",
    )
    parser.add_argument(
        "--validate-only",
        action="store_true",
        help="Validate local environment specs and workflow isolation without calling GitHub API.",
    )
    args = parser.parse_args(argv)

    spec_paths = args.spec if args.spec else list(DEFAULT_SPEC_PATHS)
    specs: list[tuple[Path, dict[str, Any]]] = []
    seen_env_names: set[str] = set()

    try:
        for spec_path in spec_paths:
            spec = load_environment_spec(spec_path)
            env_name = spec["name"]
            if env_name in seen_env_names:
                raise EnvironmentAuditError(
                    f"Duplicate environment specification for environment {env_name!r} "
                    f"at {spec_path}."
                )
            seen_env_names.add(env_name)
            specs.append((spec_path, spec))
        workflow_issues = load_and_validate_workflows(
            release_workflow=args.workflow,
            adapters_verify_workflow=args.adapters_verify_workflow,
            adapters_sync_workflow=args.adapters_sync_workflow,
            audit_workflow=args.audit_workflow,
        )
    except EnvironmentAuditError as exc:
        print(f"::error::{exc}", file=sys.stderr)
        return 1

    if workflow_issues:
        for issue in workflow_issues:
            print(f"::error::{issue}", file=sys.stderr)
        return 1

    env_names = [spec["name"] for _, spec in specs]
    if args.validate_only:
        spec_list = ", ".join(_display_path(path) for path, _ in specs)
        print(
            f"Environment specs ({spec_list}) and workflows are valid (environments={env_names!r})."
        )
        return 0

    try:
        repo = resolve_repo(args.repo)
    except EnvironmentAuditError as exc:
        print(f"::error::{exc}", file=sys.stderr)
        return 1

    token = resolve_token(args.token)
    if args.apply and not token:
        print(
            "::error::Applying environment policies requires an explicit maintainer token "
            "with 'Environments: Read and write' / 'Administration: Read and write' permission. "
            "Pass --token or set GH_TOKEN.",
            file=sys.stderr,
        )
        return 1

    client = GitHubEnvironmentsClient(api_url=args.api_url, token=token)

    try:
        if args.apply:
            for _, spec in specs:
                env_name = spec["name"]
                created, deleted = apply_environment(client, repo, spec)
                print(
                    f"Successfully reconciled environment {env_name!r} on {repo} "
                    f"(created={len(created)}, deleted={len(deleted)})."
                )
            return 0

        all_issues: list[str] = []
        failed_spec_paths: list[Path] = []
        for spec_path, spec in specs:
            env_name = spec["name"]
            try:
                live_env = client.get_environment(repo, env_name)
            except GitHubApiError as exc:
                if exc.status == 404:
                    all_issues.append(
                        f"environment {env_name!r}: environment does not exist on {repo} (HTTP 404)."
                    )
                    failed_spec_paths.append(spec_path)
                    continue
                raise
            try:
                live_policies: list[dict[str, Any]] | None = client.list_deployment_branch_policies(
                    repo, env_name
                )
            except GitHubApiError as exc:
                if exc.status == 404:
                    live_policies = None
                else:
                    raise
            env_issues = audit_environment(spec, live_env, live_policies)
            if env_issues:
                all_issues.extend(env_issues)
                failed_spec_paths.append(spec_path)
    except EnvironmentAuditError as exc:
        print(f"::error::{exc}", file=sys.stderr)
        return 1

    if all_issues:
        for issue in all_issues:
            print(f"::error::{repo}: {issue}", file=sys.stderr)
        remediation_paths = (
            spec_paths if len(failed_spec_paths) == len(spec_paths) else failed_spec_paths
        )
        for line in build_remediation_guidance(repo, remediation_paths):
            print(line, file=sys.stderr)
        return 1

    print(
        f"Environment audit passed for {repo}: environments {env_names!r} match specs and "
        "workflows isolate secrets."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
