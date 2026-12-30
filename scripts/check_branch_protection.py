#!/usr/bin/env python3
"""Audit and apply GitHub repository branch rulesets against .github/rulesets/main.json.

Compares live GitHub Rulesets API state against the checked-in ruleset specification so
missing or weakened branch protection on ``main`` fails CI drift audits immediately.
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
DEFAULT_RULESET_PATH = ROOT / ".github" / "rulesets" / "main.json"
DEFAULT_API_URL = "https://api.github.com"
GITHUB_API_VERSION = "2022-11-28"
GITHUB_ACTIONS_INTEGRATION_ID = 15368
MAIN_REF_TARGETS = frozenset({"refs/heads/main", "~DEFAULT_BRANCH"})
REPO_SLUG_RE = re.compile(r"^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
GIT_REMOTE_RE = re.compile(
    r"^(?:https?://[^/]+/|ssh://git@[^/]+/|git@[^:]+:)([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+?)(?:\.git)?/?$"
)
PLAN_LIMITATION_MARKERS = (
    "upgrade to github pro",
    "make this repository public",
    "repository rules",
    "not available for private repositories",
    "plan does not support",
)


class RulesetError(RuntimeError):
    """Base error for ruleset validation or GitHub API failures."""


class GitHubApiError(RulesetError):
    """Error raised when a GitHub Rulesets API request fails."""

    def __init__(
        self,
        status: int | None,
        message: str,
        *,
        is_plan_error: bool = False,
        api_message: str = "",
    ) -> None:
        super().__init__(message)
        self.status = status
        self.is_plan_error = is_plan_error
        self.api_message = api_message


def load_ruleset_spec(path: Path = DEFAULT_RULESET_PATH) -> dict[str, Any]:
    """Load and validate the checked-in ruleset JSON specification."""
    if not path.is_file():
        raise RulesetError(f"Missing ruleset specification at {path}.")
    try:
        raw = path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as exc:
        raise RulesetError(f"Unable to read ruleset specification {path}: {exc}") from exc
    try:
        spec = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise RulesetError(f"Invalid JSON in ruleset specification {path}: {exc}") from exc
    validate_ruleset_spec(spec, source=str(path))
    return spec


def _rules_by_type(rules: Any) -> dict[str, dict[str, Any]]:
    if not isinstance(rules, list):
        return {}
    result: dict[str, dict[str, Any]] = {}
    for entry in rules:
        if isinstance(entry, dict) and isinstance(entry.get("type"), str):
            result[entry["type"]] = entry
    return result


def _targets_main(ruleset: dict[str, Any]) -> bool:
    conditions = ruleset.get("conditions")
    if not isinstance(conditions, dict):
        return False
    ref_name = conditions.get("ref_name")
    if not isinstance(ref_name, dict):
        return False
    include = ref_name.get("include")
    exclude = ref_name.get("exclude", [])
    if not isinstance(include, list) or not isinstance(exclude, list):
        return False
    if any(ref in MAIN_REF_TARGETS for ref in exclude):
        return False
    return any(ref in MAIN_REF_TARGETS for ref in include)


def validate_ruleset_spec(spec: Any, *, source: str = "ruleset") -> None:
    """Validate that a local ruleset specification enforces the required main guardrails."""
    if not isinstance(spec, dict):
        raise RulesetError(f"{source}: ruleset specification must be a JSON object.")

    name = spec.get("name")
    if not isinstance(name, str) or not name.strip():
        raise RulesetError(f"{source}: 'name' must be a non-empty string.")
    if spec.get("target") != "branch":
        raise RulesetError(f"{source}: 'target' must be 'branch', got {spec.get('target')!r}.")
    if spec.get("enforcement") != "active":
        raise RulesetError(
            f"{source}: 'enforcement' must be 'active', got {spec.get('enforcement')!r}."
        )
    if not _targets_main(spec):
        raise RulesetError(
            f"{source}: conditions.ref_name.include must target 'refs/heads/main' or "
            "'~DEFAULT_BRANCH' without excluding main."
        )

    rules = _rules_by_type(spec.get("rules"))
    for required_type in ("deletion", "non_fast_forward", "pull_request", "required_status_checks"):
        if required_type not in rules:
            raise RulesetError(f"{source}: missing required rule {required_type!r}.")

    status_params = rules["required_status_checks"].get("parameters")
    if not isinstance(status_params, dict):
        raise RulesetError(f"{source}: 'required_status_checks.parameters' must be an object.")
    if status_params.get("strict_required_status_checks_policy") is not True:
        raise RulesetError(
            f"{source}: 'strict_required_status_checks_policy' must be true in "
            "required_status_checks."
        )
    checks = status_params.get("required_status_checks")
    if not isinstance(checks, list) or not checks:
        raise RulesetError(
            f"{source}: 'required_status_checks.parameters.required_status_checks' must be "
            "a non-empty list."
        )
    if not any(
        isinstance(check, dict)
        and check.get("context") == "ci-status"
        and check.get("integration_id") == GITHUB_ACTIONS_INTEGRATION_ID
        for check in checks
    ):
        raise RulesetError(
            f"{source}: required_status_checks must include context 'ci-status' with "
            f"GitHub Actions integration_id {GITHUB_ACTIONS_INTEGRATION_ID}."
        )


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
        raise RulesetError(f"Invalid repository slug {candidate!r}; expected 'owner/repo'.")

    try:
        proc = subprocess.run(
            ["git", "remote", "get-url", "origin"],
            cwd=cwd,
            check=True,
            capture_output=True,
            text=True,
        )
    except (OSError, subprocess.CalledProcessError) as exc:
        raise RulesetError(
            "Unable to infer repository from git remote 'origin'. Pass --repo owner/repo."
        ) from exc

    parsed = parse_repo_from_remote_url(proc.stdout)
    if not parsed:
        raise RulesetError(
            f"Unsupported git origin URL {proc.stdout.strip()!r}. Pass --repo owner/repo."
        )
    return parsed


def resolve_token(explicit_token: str | None = None) -> str | None:
    """Resolve an optional GitHub API token from CLI flag or standard environment variables."""
    for value in (explicit_token, os.environ.get("GH_TOKEN"), os.environ.get("GITHUB_TOKEN")):
        if value and value.strip():
            return value.strip()
    return None


def is_plan_limitation_error(status: int | None, api_message: str) -> bool:
    """Return True when a GitHub API 403 response indicates a plan limitation."""
    if status != 403:
        return False
    lowered = api_message.lower()
    return any(marker in lowered for marker in PLAN_LIMITATION_MARKERS)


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

    if is_plan_limitation_error(status, api_message):
        return GitHubApiError(
            status,
            f"GitHub plan limitation for {repo} ({method} {endpoint}): {api_message}. "
            "Enforcing branch rulesets on a private user repository requires GitHub Pro "
            "or a higher plan; refusing to silently pass the branch protection audit.",
            is_plan_error=True,
            api_message=api_message,
        )

    if status in (401, 403):
        guidance = (
            "Pass a maintainer token with 'Administration: Read and write' permission "
            "via --token or GH_TOKEN."
            if is_apply
            else "Ensure GH_TOKEN/GITHUB_TOKEN has read access to repository rulesets "
            "(for private repositories or restricted integrations, a token with "
            "'Administration: Read' or 'contents: read' on public repos is required)."
        )
        return GitHubApiError(
            status,
            f"GitHub API authorization error ({status}) for {repo} ({method} {endpoint}): "
            f"{api_message or 'Forbidden'}. {guidance}",
            api_message=api_message,
        )

    if status == 404:
        return GitHubApiError(
            status,
            f"GitHub API returned 404 for {repo} ({method} {endpoint}): "
            f"{api_message or 'Not Found'}. Verify the repository name and token access.",
            api_message=api_message,
        )

    status_label = f"HTTP {status}" if status is not None else "network error"
    return GitHubApiError(
        status,
        f"GitHub API request failed ({status_label}) for {repo} ({method} {endpoint}): "
        f"{api_message or 'unknown error'}",
        api_message=api_message,
    )


class GitHubRulesetsClient:
    """Minimal stdlib HTTP client for the GitHub Repository Rulesets API."""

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
            "User-Agent": "goke-branch-protection-audit",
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

    def list_rulesets(self, repo: str) -> list[dict[str, Any]]:
        owner, name = repo.split("/", 1)
        endpoint = (
            f"/repos/{urllib.parse.quote(owner)}/{urllib.parse.quote(name)}"
            "/rulesets?includes_parents=false"
        )
        response = self._request("GET", endpoint, repo=repo)
        if not isinstance(response, list):
            raise RulesetError(
                f"Unexpected response from GitHub Rulesets API for {repo}: expected a JSON list."
            )
        return [item for item in response if isinstance(item, dict)]

    def get_ruleset(self, repo: str, ruleset_id: int) -> dict[str, Any]:
        owner, name = repo.split("/", 1)
        endpoint = (
            f"/repos/{urllib.parse.quote(owner)}/{urllib.parse.quote(name)}/rulesets/{ruleset_id}"
        )
        response = self._request("GET", endpoint, repo=repo)
        if not isinstance(response, dict):
            raise RulesetError(
                f"Unexpected ruleset detail response for {repo} ruleset {ruleset_id}."
            )
        return response

    def create_ruleset(self, repo: str, spec: dict[str, Any]) -> dict[str, Any]:
        owner, name = repo.split("/", 1)
        endpoint = f"/repos/{urllib.parse.quote(owner)}/{urllib.parse.quote(name)}/rulesets"
        response = self._request("POST", endpoint, repo=repo, payload=spec, is_apply=True)
        if not isinstance(response, dict):
            raise RulesetError(f"Unexpected response when creating ruleset in {repo}.")
        return response

    def update_ruleset(self, repo: str, ruleset_id: int, spec: dict[str, Any]) -> dict[str, Any]:
        owner, name = repo.split("/", 1)
        endpoint = (
            f"/repos/{urllib.parse.quote(owner)}/{urllib.parse.quote(name)}/rulesets/{ruleset_id}"
        )
        response = self._request("PUT", endpoint, repo=repo, payload=spec, is_apply=True)
        if not isinstance(response, dict):
            raise RulesetError(f"Unexpected response when updating ruleset {ruleset_id} in {repo}.")
        return response


def compare_ruleset(expected: dict[str, Any], actual: dict[str, Any]) -> list[str]:
    """Compare a single live GitHub ruleset against the desired specification."""
    issues: list[str] = []
    label = f"ruleset {actual.get('name', '<unnamed>')!r} (id={actual.get('id', '?')})"

    if actual.get("target") != expected.get("target"):
        issues.append(
            f"{label}: expected target {expected.get('target')!r}, got {actual.get('target')!r}."
        )
    if actual.get("enforcement") != "active":
        issues.append(f"{label}: expected enforcement 'active', got {actual.get('enforcement')!r}.")
    if not _targets_main(actual):
        issues.append(
            f"{label}: conditions.ref_name does not protect 'refs/heads/main' or '~DEFAULT_BRANCH'."
        )

    expected_rules = _rules_by_type(expected.get("rules"))
    actual_rules = _rules_by_type(actual.get("rules"))

    for rule_type in ("deletion", "non_fast_forward"):
        if rule_type in expected_rules and rule_type not in actual_rules:
            issues.append(f"{label}: missing required rule {rule_type!r}.")

    if "pull_request" in expected_rules:
        if "pull_request" not in actual_rules:
            issues.append(f"{label}: missing required rule 'pull_request'.")
        else:
            exp_pr = expected_rules["pull_request"].get("parameters") or {}
            act_pr = actual_rules["pull_request"].get("parameters") or {}
            exp_reviews = int(exp_pr.get("required_approving_review_count", 0))
            act_reviews = int(act_pr.get("required_approving_review_count", 0))
            if act_reviews < exp_reviews:
                issues.append(
                    f"{label}: pull_request.required_approving_review_count is {act_reviews}, "
                    f"expected at least {exp_reviews}."
                )

    if "required_status_checks" in expected_rules:
        if "required_status_checks" not in actual_rules:
            issues.append(f"{label}: missing required rule 'required_status_checks'.")
        else:
            exp_rsc = expected_rules["required_status_checks"].get("parameters") or {}
            act_rsc = actual_rules["required_status_checks"].get("parameters") or {}
            if exp_rsc.get("strict_required_status_checks_policy") is True and (
                act_rsc.get("strict_required_status_checks_policy") is not True
            ):
                issues.append(
                    f"{label}: strict_required_status_checks_policy is "
                    f"{act_rsc.get('strict_required_status_checks_policy')!r}, expected true."
                )

            act_checks = act_rsc.get("required_status_checks")
            if not isinstance(act_checks, list):
                act_checks = []
            for exp_check in exp_rsc.get("required_status_checks") or []:
                context = exp_check.get("context")
                exp_integration = exp_check.get("integration_id")
                matching_context = [
                    item
                    for item in act_checks
                    if isinstance(item, dict) and item.get("context") == context
                ]
                if not matching_context:
                    issues.append(f"{label}: missing required status check context {context!r}.")
                elif exp_integration is not None and not any(
                    item.get("integration_id") == exp_integration for item in matching_context
                ):
                    actual_ids = [item.get("integration_id") for item in matching_context]
                    issues.append(
                        f"{label}: status check {context!r} has integration_id {actual_ids!r}, "
                        f"expected {exp_integration}."
                    )

    return issues


def audit_rulesets(
    expected: dict[str, Any],
    live_rulesets: list[dict[str, Any]],
) -> list[str]:
    """Compare all fetched live branch rulesets against the desired specification."""
    branch_rulesets = [rs for rs in live_rulesets if rs.get("target") == "branch"]
    if not branch_rulesets:
        return ["No branch rulesets configured on GitHub (rulesets: [])."]

    expected_name = expected.get("name")
    named_matches = [rs for rs in branch_rulesets if rs.get("name") == expected_name]
    if named_matches:
        best_issues: list[str] | None = None
        for candidate in named_matches:
            issues = compare_ruleset(expected, candidate)
            if not issues:
                return []
            if best_issues is None or len(issues) < len(best_issues):
                best_issues = issues
        return best_issues or []

    main_matches = [rs for rs in branch_rulesets if _targets_main(rs)]
    if main_matches:
        best_issues = None
        for candidate in main_matches:
            issues = compare_ruleset(expected, candidate)
            if not issues:
                return []
            if best_issues is None or len(issues) < len(best_issues):
                best_issues = issues
        return best_issues or []

    existing_names = ", ".join(repr(rs.get("name")) for rs in branch_rulesets)
    return [
        (
            f"No branch ruleset targeting 'main' found (expected ruleset {expected_name!r}; "
            f"found: {existing_names})."
        )
    ]


def fetch_detailed_branch_rulesets(
    client: GitHubRulesetsClient,
    repo: str,
) -> list[dict[str, Any]]:
    """List repository rulesets and fetch full details for every branch ruleset."""
    summaries = client.list_rulesets(repo)
    detailed: list[dict[str, Any]] = []
    for summary in summaries:
        if summary.get("target") != "branch":
            continue
        ruleset_id = summary.get("id")
        if isinstance(ruleset_id, int):
            detailed.append(client.get_ruleset(repo, ruleset_id))
    return detailed


def apply_ruleset(
    client: GitHubRulesetsClient,
    repo: str,
    spec: dict[str, Any],
) -> tuple[str, dict[str, Any]]:
    """Create or update the named ruleset on GitHub using the Rulesets API."""
    summaries = client.list_rulesets(repo)
    expected_name = spec.get("name")
    for summary in summaries:
        if summary.get("target") == "branch" and summary.get("name") == expected_name:
            ruleset_id = summary.get("id")
            if isinstance(ruleset_id, int):
                updated = client.update_ruleset(repo, ruleset_id, spec)
                return ("updated", updated)
    created = client.create_ruleset(repo, spec)
    return ("created", created)


def build_remediation_command(repo: str, ruleset_path: Path) -> str:
    """Format the manual maintainer command to reconcile the ruleset on GitHub."""
    try:
        display_path = ruleset_path.relative_to(ROOT)
    except ValueError:
        display_path = ruleset_path
    return (
        f"GH_TOKEN=<maintainer-token> python3 scripts/check_branch_protection.py "
        f"--repo {repo} --ruleset {display_path} --apply"
    )


def format_plan_limitation_summary(
    repo: str,
    error: GitHubApiError,
    ruleset_path: Path,
) -> str:
    """Build a human-readable plan-gate summary and upgrade instructions."""
    remediation = build_remediation_command(repo, ruleset_path)
    detail = error.api_message or str(error)
    return (
        f"Plan-gate status for {repo}: blocked by GitHub plan limitation (HTTP 403), "
        "not a missing-ruleset drift error.\n"
        f"GitHub API response: {detail}\n"
        "Upgrade / remediation options:\n"
        "  1. Upgrade the repository owner account to GitHub Pro (or transfer the repository "
        "to an organization on GitHub Team/Enterprise) to enforce Rulesets on private "
        "repositories.\n"
        "  2. Alternatively, make the repository public if private visibility is not required.\n"
        "  3. Once eligible, apply the checked-in ruleset via Branch Protection Audit "
        "workflow_dispatch (apply=true) with BRANCH_PROTECTION_ADMIN_TOKEN or run:\n"
        f"     {remediation}"
    )


def format_drift_step_summary(
    repo: str,
    issues: list[str],
    ruleset_path: Path,
) -> str:
    """Build an actionable Markdown step summary for missing-ruleset or drift failures."""
    remediation = build_remediation_command(repo, ruleset_path)
    issue_lines = "\n".join(f"  - {issue}" for issue in issues)
    return (
        f"### Branch Protection Audit: Drift Detected ({repo})\n\n"
        "- **Status**: Live GitHub rulesets do not match the checked-in ruleset specification.\n"
        f"- **Findings**:\n{issue_lines}\n"
        "- **Remediation**:\n"
        "  1. Ensure repository secret `BRANCH_PROTECTION_ADMIN_TOKEN` is configured with "
        "`Administration: Read and write` permission.\n"
        "  2. Trigger the `Branch Protection Audit` workflow via `workflow_dispatch` with "
        "`apply=true` (or run the command below locally):\n\n"
        f"```bash\n{remediation}\n```\n"
    )


def write_step_summary(markdown: str) -> None:
    """Append a Markdown summary to GITHUB_STEP_SUMMARY when running in GitHub Actions."""
    summary_path = os.environ.get("GITHUB_STEP_SUMMARY", "").strip()
    if not summary_path:
        return
    try:
        with Path(summary_path).open("a", encoding="utf-8") as handle:
            handle.write(markdown.rstrip() + "\n")
    except OSError:
        return


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description=(
            "Audit or apply GitHub repository rulesets for main against .github/rulesets/main.json."
        )
    )
    parser.add_argument(
        "--repo",
        default=None,
        help="GitHub repository in 'owner/repo' format (default: GITHUB_REPOSITORY or git origin).",
    )
    parser.add_argument(
        "--ruleset",
        type=Path,
        default=DEFAULT_RULESET_PATH,
        help="Path to the checked-in ruleset JSON file (default: .github/rulesets/main.json).",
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
        help="Create or update the live GitHub ruleset from --ruleset (requires maintainer token).",
    )
    parser.add_argument(
        "--validate-only",
        action="store_true",
        help="Validate the local ruleset JSON specification without calling the GitHub API.",
    )
    args = parser.parse_args(argv)

    try:
        spec = load_ruleset_spec(args.ruleset)
    except RulesetError as exc:
        print(f"::error::{exc}", file=sys.stderr)
        return 1

    if args.validate_only:
        print(f"Ruleset specification {args.ruleset} is valid (name={spec['name']!r}).")
        return 0

    try:
        repo = resolve_repo(args.repo)
    except RulesetError as exc:
        print(f"::error::{exc}", file=sys.stderr)
        return 1

    token = resolve_token(args.token)
    if args.apply and not token:
        print(
            "::error::Applying rulesets requires an explicit maintainer token with "
            "'Administration: Read and write' permission. Pass --token or set GH_TOKEN.",
            file=sys.stderr,
        )
        return 1

    client = GitHubRulesetsClient(api_url=args.api_url, token=token)

    try:
        if args.apply:
            action, result = apply_ruleset(client, repo, spec)
            print(
                f"Successfully {action} ruleset {result.get('name', spec['name'])!r} "
                f"(id={result.get('id', '?')}) on {repo}."
            )
            return 0

        live_rulesets = fetch_detailed_branch_rulesets(client, repo)
    except GitHubApiError as exc:
        if exc.is_plan_error:
            summary = format_plan_limitation_summary(repo, exc, args.ruleset)
            print(f"::error title=GitHub plan limitation::{exc}", file=sys.stderr)
            print(summary, file=sys.stderr)
            remediation = build_remediation_command(repo, args.ruleset)
            write_step_summary(
                f"### Branch Protection Audit: Plan-Blocked ({repo})\n\n"
                "- **Status**: Blocked by GitHub plan limitation (HTTP 403); "
                "distinct from missing-ruleset drift.\n"
                f"- **GitHub API message**: `{exc.api_message or exc}`\n"
                "- **Upgrade / remediation**: Upgrade the personal account to **GitHub Pro** "
                "(or transfer to an organization on GitHub Team/Enterprise), or make the "
                "repository public, then trigger `Branch Protection Audit` via "
                "`workflow_dispatch` with `apply=true` (using `BRANCH_PROTECTION_ADMIN_TOKEN`) "
                f"or run:\n\n```bash\n{remediation}\n```\n"
            )
            return 1
        print(f"::error::{exc}", file=sys.stderr)
        return 1
    except RulesetError as exc:
        print(f"::error::{exc}", file=sys.stderr)
        return 1

    issues = audit_rulesets(spec, live_rulesets)
    if issues:
        for issue in issues:
            print(f"::error::{repo}: {issue}", file=sys.stderr)
        remediation = build_remediation_command(repo, args.ruleset)
        print(f"Remediation: {remediation}", file=sys.stderr)
        write_step_summary(format_drift_step_summary(repo, issues, args.ruleset))
        return 1

    print(
        f"Branch protection audit passed for {repo}: active 'main' ruleset matches {args.ruleset}."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
