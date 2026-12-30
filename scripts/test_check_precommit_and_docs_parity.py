#!/usr/bin/env python3
"""Parity tests keeping .pre-commit-config.yaml and CLAUDE.md aligned with CI."""

from __future__ import annotations

import re
import unittest
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PRECOMMIT_PATH = ROOT / ".pre-commit-config.yaml"
CLAUDE_MD_PATH = ROOT / "CLAUDE.md"
AGENTS_MD_PATH = ROOT / "AGENTS.md"
CI_YML_PATH = ROOT / ".github" / "workflows" / "ci.yml"

KEY_VALUE_RE = re.compile(r"^([A-Za-z0-9_.-]+)\s*:(.*)$")
CI_STATUS_NEEDS_RE = re.compile(
    r"^\s*ci-status\s*:\s*$.*?^\s*needs\s*:\s*\[([^\]]+)\]", re.MULTILINE | re.DOTALL
)


@dataclass(frozen=True)
class PrecommitHook:
    hook_id: str
    files: str | None = None
    args: tuple[str, ...] = ()
    types: tuple[str, ...] = ()
    pass_filenames: bool | None = None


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


def _unquote(value: str) -> str:
    stripped = value.strip()
    if len(stripped) >= 2 and stripped[0] == stripped[-1] and stripped[0] in {"'", '"'}:
        return stripped[1:-1]
    return stripped


def _parse_inline_list(value: str) -> tuple[str, ...]:
    stripped = value.strip()
    if not (stripped.startswith("[") and stripped.endswith("]")):
        return ()
    inner = stripped[1:-1].strip()
    if not inner:
        return ()
    return tuple(_unquote(item) for item in inner.split(",") if item.strip())


def parse_precommit_hooks(config_text: str) -> dict[str, PrecommitHook]:
    """Extract hook entries from a .pre-commit-config.yaml document."""
    hooks: dict[str, PrecommitHook] = {}
    lines = config_text.splitlines()
    idx = 0

    while idx < len(lines):
        cleaned = _strip_yaml_comment(lines[idx]).rstrip()
        stripped = cleaned.strip()
        match = re.match(r"^-\s+id\s*:\s*(.+)$", stripped)
        if not match:
            idx += 1
            continue

        hook_indent = len(lines[idx]) - len(lines[idx].lstrip(" "))
        hook_id = _unquote(match.group(1))
        files: str | None = None
        args: list[str] = []
        types: list[str] = []
        pass_filenames: bool | None = None

        idx += 1
        active_list_key: str | None = None
        active_list_indent: int | None = None

        while idx < len(lines):
            raw_line = lines[idx]
            cleaned_prop = _strip_yaml_comment(raw_line).rstrip()
            stripped_prop = cleaned_prop.strip()
            if not stripped_prop:
                idx += 1
                continue

            indent = len(raw_line) - len(raw_line.lstrip(" "))
            if indent <= hook_indent:
                break

            if active_list_key is not None and active_list_indent is not None:
                if indent > active_list_indent and stripped_prop.startswith("-"):
                    item = _unquote(stripped_prop[1:])
                    if active_list_key == "args":
                        args.append(item)
                    elif active_list_key == "types":
                        types.append(item)
                    idx += 1
                    continue
                active_list_key = None
                active_list_indent = None

            prop_match = KEY_VALUE_RE.match(stripped_prop)
            if not prop_match:
                idx += 1
                continue

            key, raw_val = prop_match.group(1), prop_match.group(2).strip()
            if key == "files":
                files = _unquote(raw_val)
            elif key == "pass_filenames":
                lowered = _unquote(raw_val).lower()
                if lowered == "true":
                    pass_filenames = True
                elif lowered == "false":
                    pass_filenames = False
            elif key in {"args", "types"}:
                if raw_val.startswith("["):
                    parsed_items = list(_parse_inline_list(raw_val))
                    if key == "args":
                        args = parsed_items
                    else:
                        types = parsed_items
                elif not raw_val:
                    active_list_key = key
                    active_list_indent = indent

            idx += 1

        hooks[hook_id] = PrecommitHook(
            hook_id=hook_id,
            files=files,
            args=tuple(args),
            types=tuple(types),
            pass_filenames=pass_filenames,
        )

    return hooks


def extract_ci_status_needs(ci_yml_text: str) -> tuple[str, ...]:
    """Return the job names listed in ci-status.needs inside ci.yml."""
    match = CI_STATUS_NEEDS_RE.search(ci_yml_text)
    if not match:
        return ()
    return tuple(item.strip() for item in match.group(1).split(",") if item.strip())


def validate_precommit_config(config_text: str) -> list[str]:
    """Validate that pre-commit hook filters stay aligned with ci.yml triggers."""
    issues: list[str] = []
    hooks = parse_precommit_hooks(config_text)

    for hook_id in ("ruff-check", "ruff-format"):
        hook = hooks.get(hook_id)
        if hook is None:
            issues.append(f"Missing '{hook_id}' hook in .pre-commit-config.yaml.")
            continue

        if hook.files is None:
            issues.append(f"Hook '{hook_id}' is missing a 'files' regex.")
        else:
            pattern = re.compile(hook.files)
            for must_match in (
                "ruff.toml",
                "scripts/check_strings.py",
                "scripts/mcp/goke-errors/server.py",
            ):
                if not pattern.search(must_match):
                    issues.append(
                        f"Hook '{hook_id}' files regex {hook.files!r} must match {must_match!r}."
                    )
            for must_not_match in ("README.md", "nested/ruff.toml", "scripts/helper.sh"):
                if pattern.search(must_not_match):
                    issues.append(
                        f"Hook '{hook_id}' files regex {hook.files!r} must not match {must_not_match!r}."
                    )

        if hook.pass_filenames is not False:
            issues.append(
                f"Hook '{hook_id}' must set 'pass_filenames: false' so ruff.toml is not passed as Python."
            )
        if "file" not in hook.types:
            issues.append(
                f"Hook '{hook_id}' must set 'types: [file]' to override ruff-pre-commit's Python-only types_or."
            )
        if "scripts" not in hook.args:
            issues.append(f"Hook '{hook_id}' must pass 'scripts' in args (found {hook.args!r}).")
        if hook_id == "ruff-format" and "--check" not in hook.args:
            issues.append(
                f"Hook 'ruff-format' must include '--check' in args (found {hook.args!r})."
            )

    landing_hooks = (
        (
            "validate-altstore",
            ("landing/altstore.json", "scripts/validate_altstore.py"),
            ("landing/index.html", "scripts/check_landing_images.py"),
        ),
        (
            "check-landing-images",
            ("landing/index.html", "scripts/check_landing_images.py"),
            ("landing/altstore.json", "scripts/validate_altstore.py"),
        ),
    )
    for hook_id, expected_matches, expected_non_matches in landing_hooks:
        hook = hooks.get(hook_id)
        if hook is None:
            issues.append(f"Missing '{hook_id}' hook in .pre-commit-config.yaml.")
            continue
        if hook.files is None:
            issues.append(f"Hook '{hook_id}' is missing a 'files' regex.")
            continue
        pattern = re.compile(hook.files)
        for path in expected_matches:
            if not pattern.search(path):
                issues.append(f"Hook '{hook_id}' files regex {hook.files!r} must match {path!r}.")
        for path in expected_non_matches:
            if pattern.search(path):
                issues.append(
                    f"Hook '{hook_id}' files regex {hook.files!r} must not match {path!r}."
                )

    return issues


def validate_claude_md_parity(claude_md_text: str, ci_yml_text: str) -> list[str]:
    """Validate that CLAUDE.md reflects active ci.yml jobs and offline governance commands."""
    issues: list[str] = []
    ci_jobs = extract_ci_status_needs(ci_yml_text)
    if not ci_jobs:
        issues.append("Failed to extract ci-status.needs jobs from .github/workflows/ci.yml.")
    else:
        for job in ci_jobs:
            if f"`{job}`" not in claude_md_text:
                issues.append(f"CLAUDE.md is missing active CI job `{job}` from ci-status.needs.")

    if "lanweb-tests" not in ci_jobs and "lanweb-tests" in claude_md_text:
        issues.append("CLAUDE.md still references nonexistent CI job 'lanweb-tests'.")

    offline_cmd = "python3 scripts/check_branch_protection.py --validate-only"
    if offline_cmd not in claude_md_text:
        issues.append(f"CLAUDE.md is missing offline ruleset command: {offline_cmd!r}.")

    return issues


class CheckPrecommitAndDocsParityTest(unittest.TestCase):
    def test_repo_precommit_config_matches_ci_triggers(self) -> None:
        config_text = PRECOMMIT_PATH.read_text(encoding="utf-8")
        issues = validate_precommit_config(config_text)
        self.assertEqual(issues, [], msg="\n".join(issues))

    def test_repo_claude_md_matches_ci_jobs_and_commands(self) -> None:
        claude_text = CLAUDE_MD_PATH.read_text(encoding="utf-8")
        ci_text = CI_YML_PATH.read_text(encoding="utf-8")
        issues = validate_claude_md_parity(claude_text, ci_text)
        self.assertEqual(issues, [], msg="\n".join(issues))
        self.assertTrue(AGENTS_MD_PATH.is_symlink())
        self.assertEqual(AGENTS_MD_PATH.resolve(), CLAUDE_MD_PATH.resolve())

    def test_detects_ruff_hooks_skipping_ruff_toml_or_missing_overrides(self) -> None:
        drifted = """
repos:
  - repo: https://github.com/astral-sh/ruff-pre-commit
    rev: v0.17.6
    hooks:
      - id: ruff-check
        files: ^scripts/.*\\.py$
      - id: ruff-format
        args: [--check]
        files: ^scripts/.*\\.py$
  - repo: local
    hooks:
      - id: validate-altstore
        files: ^(landing/altstore\\.json|scripts/validate_altstore\\.py)$
      - id: check-landing-images
        files: ^(landing/index\\.html|scripts/check_landing_images\\.py)$
"""
        issues = validate_precommit_config(drifted)
        joined = "\n".join(issues)
        self.assertIn("ruff.toml", joined)
        self.assertIn("pass_filenames: false", joined)
        self.assertIn("types: [file]", joined)
        self.assertIn("pass 'scripts' in args", joined)

    def test_detects_landing_hooks_skipping_validator_scripts(self) -> None:
        drifted = """
repos:
  - repo: https://github.com/astral-sh/ruff-pre-commit
    rev: v0.17.6
    hooks:
      - id: ruff-check
        args: [scripts]
        files: ^(ruff\\.toml|scripts/.*\\.py)$
        types: [file]
        pass_filenames: false
      - id: ruff-format
        args: [--check, scripts]
        files: ^(ruff\\.toml|scripts/.*\\.py)$
        types: [file]
        pass_filenames: false
  - repo: local
    hooks:
      - id: validate-altstore
        files: ^landing/altstore\\.json$
      - id: check-landing-images
        files: ^landing/index\\.html$
"""
        issues = validate_precommit_config(drifted)
        joined = "\n".join(issues)
        self.assertIn("scripts/validate_altstore.py", joined)
        self.assertIn("scripts/check_landing_images.py", joined)

    def test_detects_claude_md_drift(self) -> None:
        ci_yml = """
jobs:
  ci-status:
    needs: [changes, static-checks, android-ci, landing-check, python-lint]
"""
        drifted_doc = (
            "`changes` `static-checks` `android-ci` `landing-check` `lanweb-tests` `python-lint`"
        )
        issues = validate_claude_md_parity(drifted_doc, ci_yml)
        joined = "\n".join(issues)
        self.assertIn("lanweb-tests", joined)
        self.assertIn("check_branch_protection.py --validate-only", joined)


if __name__ == "__main__":
    unittest.main()
