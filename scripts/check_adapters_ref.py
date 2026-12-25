#!/usr/bin/env python3
"""Validate .adapters-ref against the strict 40-character lowercase hex SHA format.

Mirrors the validation rules in .github/workflows/release.yml so malformed
xihale/goke-adapters commit pins fail fast in PR and main CI before release.
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_ADAPTERS_REF = ROOT / ".adapters-ref"
SHA_RE = re.compile(r"[0-9a-f]{40}")


def validate_adapters_ref(path: Path = DEFAULT_ADAPTERS_REF) -> str:
    """Validate that *path* exists and contains a single 40-char lowercase hex SHA."""
    if not path.is_file():
        raise ValueError(
            f"Missing {path.name} at {path}. Commit a 40-character lowercase hex "
            "xihale/goke-adapters commit SHA."
        )

    try:
        content = path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as exc:
        raise ValueError(f"Unable to read {path}: {exc}") from exc

    non_empty_lines = [
        stripped
        for raw_line in content.replace("\r", "").split("\n")
        if (stripped := raw_line.strip())
    ]

    if len(non_empty_lines) != 1:
        raise ValueError(
            f"Invalid {path.name}: expected exactly one 40-character lowercase hex commit SHA, "
            f"found {len(non_empty_lines)} non-empty line(s)."
        )

    sha = non_empty_lines[0]
    if SHA_RE.fullmatch(sha) is None:
        raise ValueError(
            f"Invalid adapters commit SHA in {path.name}: expected a strict 40-character "
            f"lowercase hex SHA (^[0-9a-f]{{40}}$), got {sha!r}."
        )

    return sha


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Validate .adapters-ref contains a strict 40-character lowercase hex SHA."
    )
    parser.add_argument(
        "path",
        nargs="?",
        type=Path,
        default=DEFAULT_ADAPTERS_REF,
        help="Path to .adapters-ref (default: repository root .adapters-ref)",
    )
    args = parser.parse_args(argv)

    try:
        sha = validate_adapters_ref(args.path)
    except ValueError as exc:
        print(f"::error::{exc}", file=sys.stderr)
        return 1

    print(f"Resolved xihale/goke-adapters SHA from {args.path.name}: {sha}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
