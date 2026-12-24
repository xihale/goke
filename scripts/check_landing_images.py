#!/usr/bin/env python3
"""Static check ensuring landing/index.html prioritizes the hero LCP image
and defers all hidden hero and below-the-fold images."""

from __future__ import annotations

import pathlib
import sys
from html.parser import HTMLParser

ROOT = pathlib.Path(__file__).resolve().parent.parent
INDEX_HTML = ROOT / "landing" / "index.html"

LCP_HERO_SRC = "./assets/shot-timetable.webp"
BRAND_LOGO_SRC = "./assets/logo.svg"


class LandingImgAuditor(HTMLParser):
    def __init__(self) -> None:
        super().__init__()
        self.stack: list[tuple[str, set[str], str]] = []
        self.images: list[dict[str, object]] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        attr_map = {k: (v or "") for k, v in attrs}
        classes = set(attr_map.get("class", "").split())
        elem_id = attr_map.get("id", "")
        if tag == "img":
            line, _ = self.getpos()
            ancestors = [c for _, cs, _ in self.stack for c in cs]
            ancestor_ids = [aid for _, _, aid in self.stack if aid]
            self.images.append(
                {
                    "line": line,
                    "attrs": attr_map,
                    "classes": classes,
                    "id": elem_id,
                    "ancestors": set(ancestors),
                    "ancestor_ids": set(ancestor_ids),
                }
            )
            return
        if tag not in {
            "meta",
            "link",
            "br",
            "hr",
            "input",
            "source",
            "area",
            "base",
            "col",
            "embed",
            "param",
            "track",
            "wbr",
        }:
            self.stack.append((tag, classes, elem_id))

    def handle_endtag(self, tag: str) -> None:
        for i in range(len(self.stack) - 1, -1, -1):
            if self.stack[i][0] == tag:
                del self.stack[i:]
                break


def audit_landing_html(path: pathlib.Path = INDEX_HTML) -> list[tuple[int, str]]:
    text = path.read_text(encoding="utf-8")
    auditor = LandingImgAuditor()
    auditor.feed(text)

    violations: list[tuple[int, str]] = []
    lcp_count = 0

    for img in auditor.images:
        line = int(img["line"])
        attrs: dict[str, str] = img["attrs"]  # type: ignore[assignment]
        classes: set[str] = img["classes"]  # type: ignore[assignment]
        ancestors: set[str] = img["ancestors"]  # type: ignore[assignment]
        ancestor_ids: set[str] = img["ancestor_ids"]  # type: ignore[assignment]
        img_id = str(img["id"])
        src = attrs.get("src")
        data_src = attrs.get("data-src")
        loading = attrs.get("loading")
        decoding = attrs.get("decoding")
        fetchpriority = attrs.get("fetchpriority")

        # Lightbox placeholder modal image starts with empty src
        if img_id == "lightboxImg":
            if src:
                violations.append(
                    (line, f"#lightboxImg must start with empty src, found src={src!r}")
                )
            continue

        # Topbar brand logo (eager) and footer logo (lazy)
        if src == BRAND_LOGO_SRC:
            if "footer-brand" in ancestors and loading != "lazy":
                violations.append((line, 'Footer logo should have loading="lazy"'))
            continue

        # Hero preview screenshots
        if "screen-img" in classes:
            is_visible_lcp = "hero-layer--light" in ancestors and "is-active" in classes
            if is_visible_lcp:
                lcp_count += 1
                if src != LCP_HERO_SRC:
                    violations.append(
                        (
                            line,
                            f"LCP hero image must use eager src={LCP_HERO_SRC!r}, found src={src!r}",
                        )
                    )
                if data_src is not None:
                    violations.append((line, "LCP hero image must not use data-src"))
                if fetchpriority != "high":
                    violations.append((line, 'LCP hero image must set fetchpriority="high"'))
                if loading == "lazy":
                    violations.append((line, 'LCP hero image must not set loading="lazy"'))
            else:
                if src is not None:
                    violations.append(
                        (line, f"Hidden hero image must defer with data-src instead of src={src!r}")
                    )
                if not data_src:
                    violations.append((line, "Hidden hero image is missing data-src"))
                if loading != "lazy":
                    violations.append(
                        (line, f'Hidden hero image ({data_src}) must set loading="lazy"')
                    )
                if decoding != "async":
                    violations.append(
                        (line, f'Hidden hero image ({data_src}) must set decoding="async"')
                    )
            continue

        # All other images (widgets, classroom playground, gallery) are below the fold
        if loading != "lazy":
            violations.append(
                (line, f'Below-the-fold image ({src or data_src}) must set loading="lazy"')
            )
        if ("widgetMatrix" in ancestor_ids or "pgCanvas" in ancestor_ids) and decoding != "async":
            violations.append(
                (
                    line,
                    f'Below-the-fold showcase image ({src or data_src}) must set decoding="async"',
                )
            )

    if lcp_count != 1:
        violations.append(
            (1, f"Expected exactly 1 active light-layer LCP hero image, found {lcp_count}")
        )

    return violations


def main() -> int:
    violations = audit_landing_html()
    rel = INDEX_HTML.relative_to(ROOT).as_posix()
    if violations:
        for line, msg in violations:
            print(f"{rel}:{line}: {msg}", file=sys.stderr)
        print(f"\nFound {len(violations)} landing image loading violation(s).", file=sys.stderr)
        return 1
    print(f"OK: {rel} image loading and LCP priority checks passed.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
