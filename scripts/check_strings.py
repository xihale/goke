#!/usr/bin/env python3
"""检查 Kotlin / XML 中引用的 R.string.* / R.array.* / @string/* 是否都在 values*/strings.xml 里定义。"""

from __future__ import annotations

import pathlib
import re
import sys

DEFAULT_SRC_ROOT = pathlib.Path(__file__).resolve().parent.parent / "app" / "src"
KINDS = ("string", "array")


def collect_used(source_root: pathlib.Path) -> dict[str, set[str]]:
    used: dict[str, set[str]] = {kind: set() for kind in KINDS}
    if not source_root.exists():
        return used
    for p in source_root.rglob("*.kt"):
        t = p.read_text(encoding="utf-8")
        for kind, name in re.findall(r"R\.(string|array)\.(\w+)", t):
            used[kind].add(name)
    for p in source_root.rglob("*.xml"):
        if p.parent.name.startswith("values") and p.name == "strings.xml":
            continue
        t = p.read_text(encoding="utf-8")
        for kind, name in re.findall(r"@(string|array)/(\w+)", t):
            used[kind].add(name)
    return used


def load_defined(source_root: pathlib.Path, folder: str = "values") -> dict[str, set[str]]:
    out: dict[str, set[str]] = {kind: set() for kind in KINDS}
    f = source_root / "res" / folder / "strings.xml"
    if not f.exists():
        return out
    t = f.read_text(encoding="utf-8")
    out["string"] = set(re.findall(r'<string name="(\w+)"', t))
    out["array"] = set(re.findall(r'<string-array name="(\w+)"', t))
    return out


def check_strings(src_root: pathlib.Path = DEFAULT_SRC_ROOT) -> dict[str, dict[str, list[str]]]:
    main_root = src_root / "main"
    debug_root = src_root / "debug"

    used_main = collect_used(main_root)
    used_debug = collect_used(debug_root)

    base_main = load_defined(main_root, "values")
    base_debug = load_defined(debug_root, "values")

    missing: dict[str, list[str]] = {}
    unused: dict[str, list[str]] = {}
    en_missing: dict[str, list[str]] = {}

    has_en = (main_root / "res" / "values-en").exists()
    en_main = load_defined(main_root, "values-en") if has_en else {kind: set() for kind in KINDS}

    for kind in KINDS:
        combined_defined = base_main[kind] | base_debug[kind]
        combined_used = used_main[kind] | used_debug[kind]

        missing_main = used_main[kind] - base_main[kind]
        missing_debug = used_debug[kind] - combined_defined
        missing[kind] = sorted(missing_main | missing_debug)
        unused[kind] = sorted(combined_defined - combined_used)
        en_missing[kind] = sorted(base_main[kind] - en_main[kind]) if has_en else []

    return {"missing": missing, "unused": unused, "en_missing": en_missing}


def main(argv: list[str] | None = None, src_root: pathlib.Path = DEFAULT_SRC_ROOT) -> int:
    args = sys.argv[1:] if argv is None else argv
    show_unused = "--unused" in args
    result = check_strings(src_root)

    bad = 0
    for kind in KINDS:
        missing = result["missing"][kind]
        unused = result["unused"][kind]
        if missing:
            bad += 1
            print(f"MISSING {kind} ({len(missing)}):")
            for m in missing:
                print("  ", m)
        if unused and show_unused:
            print(f"UNUSED {kind} ({len(unused)}):", ", ".join(unused))

    for kind in KINDS:
        en_miss = result["en_missing"][kind]
        if en_miss:
            print(f"EN lacks {len(en_miss)} {kind}s")

    return 1 if bad else 0


if __name__ == "__main__":
    raise SystemExit(main())
