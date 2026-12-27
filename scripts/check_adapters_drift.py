#!/usr/bin/env python3
"""Check whether goke/.adapters-ref lags behind xihale/goke-adapters origin/main on Android paths.

Focuses strictly on Android adapter paths (src/, build.gradle.kts, consumer-rules.pro)
and ignores ios/-only commits. Supports both human-readable local checks (non-blocking by
default) and machine-readable outputs (--json, --github-output, --strict) for automated
sync workflows.
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from check_adapters_ref import DEFAULT_ADAPTERS_REF, validate_adapters_ref, validate_sha  # noqa: E402

DEFAULT_ADAPTERS_DIR = SCRIPT_DIR.parent / "adapters"
DEFAULT_TARGET_REF = "origin/main"
ANDROID_PATHS: tuple[str, ...] = ("src/", "build.gradle.kts", "consumer-rules.pro")
MAX_RECENT_COMMITS = 20


@dataclass(frozen=True)
class DriftReport:
    pinned_sha: str
    target_sha: str
    target_ref: str
    total_behind: int
    android_behind: int
    recent_android_commits: tuple[str, ...] = ()

    @property
    def has_android_drift(self) -> bool:
        return self.android_behind > 0


def _run_git(adapters_dir: Path, *args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["git", "-C", str(adapters_dir), *args],
        check=False,
        capture_output=True,
        text=True,
    )


def compute_drift(
    adapters_dir: Path,
    pinned_sha: str,
    target_ref: str = DEFAULT_TARGET_REF,
    paths: tuple[str, ...] = ANDROID_PATHS,
) -> DriftReport | None:
    """Compare *pinned_sha* against *target_ref* in *adapters_dir* for Android *paths*.

    Returns None when the repository or refs are unavailable.
    """
    if not adapters_dir.is_dir():
        return None

    target_proc = _run_git(adapters_dir, "rev-parse", "--verify", f"{target_ref}^{{commit}}")
    if target_proc.returncode != 0:
        return None
    target_sha = target_proc.stdout.strip()

    pinned_proc = _run_git(adapters_dir, "cat-file", "-e", f"{pinned_sha}^{{commit}}")
    if pinned_proc.returncode != 0:
        return None

    if pinned_sha == target_sha:
        return DriftReport(
            pinned_sha=pinned_sha,
            target_sha=target_sha,
            target_ref=target_ref,
            total_behind=0,
            android_behind=0,
        )

    rev_range = f"{pinned_sha}..{target_sha}"
    total_proc = _run_git(adapters_dir, "rev-list", "--count", rev_range)
    android_proc = _run_git(adapters_dir, "rev-list", "--count", rev_range, "--", *paths)
    if total_proc.returncode != 0 or android_proc.returncode != 0:
        return None

    total_behind = int(total_proc.stdout.strip())
    android_behind = int(android_proc.stdout.strip())

    recent_android: tuple[str, ...] = ()
    if android_behind > 0:
        log_proc = _run_git(
            adapters_dir,
            "log",
            "--oneline",
            f"-n{MAX_RECENT_COMMITS}",
            rev_range,
            "--",
            *paths,
        )
        if log_proc.returncode == 0:
            recent_android = tuple(
                line.strip() for line in log_proc.stdout.splitlines() if line.strip()
            )

    return DriftReport(
        pinned_sha=pinned_sha,
        target_sha=target_sha,
        target_ref=target_ref,
        total_behind=total_behind,
        android_behind=android_behind,
        recent_android_commits=recent_android,
    )


def format_commit_summary(report: DriftReport) -> str:
    if not report.recent_android_commits:
        return ""
    lines = [f"- `{entry}`" for entry in report.recent_android_commits]
    if report.android_behind > len(report.recent_android_commits):
        remaining = report.android_behind - len(report.recent_android_commits)
        lines.append(f"- ... and {remaining} more Android commit(s)")
    return "\n".join(lines)


def format_warning(report: DriftReport) -> str:
    pinned_short = report.pinned_sha[:7]
    target_short = report.target_sha[:7]
    return (
        f"::warning::goke .adapters-ref ({pinned_short}) lags {report.total_behind} "
        f"commit(s) behind xihale/goke-adapters {report.target_ref} ({target_short}), "
        f"including {report.android_behind} Android commit(s)."
    )


def format_step_summary(report: DriftReport) -> str:
    paths_desc = ", ".join(f"`{path}`" for path in ANDROID_PATHS)
    lines = [
        "### Adapters Pin Drift Summary",
        "- Repository: `xihale/goke-adapters`",
        f"- Pinned SHA: `{report.pinned_sha}`",
        f"- `{report.target_ref}` SHA: `{report.target_sha}`",
        f"- Total commits behind: `{report.total_behind}`",
        f"- Android ({paths_desc}) commits behind: `{report.android_behind}`",
    ]
    commit_summary = format_commit_summary(report)
    if commit_summary:
        lines.append("")
        lines.append("Pending Android commits:")
        lines.append(commit_summary)
    return "\n".join(lines) + "\n"


def report_to_dict(report: DriftReport) -> dict[str, object]:
    return {
        "pinned_sha": report.pinned_sha,
        "target_sha": report.target_sha,
        "target_ref": report.target_ref,
        "total_behind": report.total_behind,
        "android_behind": report.android_behind,
        "has_android_drift": report.has_android_drift,
        "recent_android_commits": list(report.recent_android_commits),
        "commit_summary": format_commit_summary(report),
    }


def _choose_delimiter(value: str, base: str = "EOF_ADAPTERS_DRIFT") -> str:
    delimiter = base
    suffix = 0
    while delimiter in value:
        suffix += 1
        delimiter = f"{base}_{suffix}"
    return delimiter


def write_github_output(report: DriftReport, output_path: Path) -> None:
    commit_summary = format_commit_summary(report)
    delimiter = _choose_delimiter(commit_summary)
    lines = [
        f"pinned_sha={report.pinned_sha}",
        f"target_sha={report.target_sha}",
        f"target_ref={report.target_ref}",
        f"total_behind={report.total_behind}",
        f"android_behind={report.android_behind}",
        f"has_android_drift={'true' if report.has_android_drift else 'false'}",
        f"commit_summary<<{delimiter}",
    ]
    if commit_summary:
        lines.append(commit_summary)
    lines.append(delimiter)
    with output_path.open("a", encoding="utf-8") as handle:
        handle.write("\n".join(lines) + "\n")


def _append_step_summary(markdown: str, summary_path: str | None) -> None:
    if not summary_path:
        return
    with Path(summary_path).open("a", encoding="utf-8") as handle:
        handle.write(markdown)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Check whether .adapters-ref lags behind xihale/goke-adapters on Android paths."
    )
    parser.add_argument(
        "--adapters-dir",
        type=Path,
        default=DEFAULT_ADAPTERS_DIR,
        help="Path to checked-out xihale/goke-adapters git repository (default: adapters/)",
    )
    parser.add_argument(
        "--adapters-ref",
        type=Path,
        default=DEFAULT_ADAPTERS_REF,
        help="Path to .adapters-ref file (default: repository root .adapters-ref)",
    )
    parser.add_argument(
        "--pinned-sha",
        help="Explicit 40-character lowercase hex SHA override instead of reading .adapters-ref.",
    )
    parser.add_argument(
        "--target-ref",
        default=DEFAULT_TARGET_REF,
        help=f"Git ref in adapters repository to compare against (default: {DEFAULT_TARGET_REF})",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        help="Print machine-readable JSON drift report to stdout.",
    )
    parser.add_argument(
        "--github-output",
        type=Path,
        help="Append GitHub Actions step outputs to the given file path.",
    )
    parser.add_argument(
        "--strict",
        action="store_true",
        help="Exit non-zero if .adapters-ref, adapters directory, or git refs cannot be resolved.",
    )
    args = parser.parse_args(argv)

    try:
        if args.pinned_sha is not None:
            pinned_sha = validate_sha(args.pinned_sha, source="--pinned-sha")
        else:
            pinned_sha = validate_adapters_ref(args.adapters_ref)
    except ValueError as exc:
        if args.strict:
            print(f"::error::{exc}", file=sys.stderr)
            return 1
        print(f"Skipping adapters drift check: {exc}")
        return 0

    report = compute_drift(
        adapters_dir=args.adapters_dir,
        pinned_sha=pinned_sha,
        target_ref=args.target_ref,
    )
    if report is None:
        message = (
            f"unable to compare {pinned_sha[:7]} against {args.target_ref} in {args.adapters_dir}."
        )
        if args.strict:
            print(f"::error::Adapters drift check failed: {message}", file=sys.stderr)
            return 1
        print(f"Skipping adapters drift check: {message}")
        return 0

    if args.github_output is not None:
        write_github_output(report, args.github_output)

    if args.json:
        print(json.dumps(report_to_dict(report), indent=2))
        return 0

    if report.has_android_drift:
        print(format_warning(report))
        _append_step_summary(format_step_summary(report), os.environ.get("GITHUB_STEP_SUMMARY"))
    elif report.total_behind > 0:
        print(
            f"xihale/goke-adapters pin {report.pinned_sha[:7]} is {report.total_behind} "
            f"non-Android commit(s) behind {report.target_ref} ({report.target_sha[:7]}); "
            "no Android-path drift detected."
        )
    else:
        print(
            f"xihale/goke-adapters pin {report.pinned_sha[:7]} is up to date with "
            f"{report.target_ref} ({report.target_sha[:7]})."
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
