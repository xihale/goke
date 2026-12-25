#!/usr/bin/env python3
"""Playwright accessibility tests for control resting borders and forced-colors active states."""

from __future__ import annotations

import datetime
import http.server
import json
import os
import pathlib
import re
import socketserver
import threading
import unittest
from urllib.parse import urlparse

from playwright.sync_api import sync_playwright

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
LANWEB_APP_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "lanweb" / "app"
LANDING_DIR = REPO_ROOT / "landing"

_RGB_RE = re.compile(r"rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)(?:\s*,\s*([0-9.]+))?\s*\)")


def _parse_rgb(color: str) -> tuple[int, int, int, float]:
    match = _RGB_RE.fullmatch(color.strip())
    if not match:
        raise ValueError(f"Unsupported color format: {color!r}")
    r, g, b = (int(match.group(i)) for i in (1, 2, 3))
    alpha = float(match.group(4)) if match.group(4) is not None else 1.0
    return r, g, b, alpha


def _relative_luminance(rgb: tuple[int, int, int]) -> float:
    def channel(value: int) -> float:
        srgb = value / 255.0
        return srgb / 12.92 if srgb <= 0.03928 else ((srgb + 0.055) / 1.055) ** 2.4

    r, g, b = rgb
    return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)


def _contrast_ratio(fg: str, bg: str) -> float:
    fr, fg_c, fb, fa = _parse_rgb(fg)
    br, bg_c, bb, _ = _parse_rgb(bg)
    if fa == 0.0:
        return 1.0
    comp_r = round(fr * fa + br * (1.0 - fa))
    comp_g = round(fg_c * fa + bg_c * (1.0 - fa))
    comp_b = round(fb * fa + bb * (1.0 - fa))
    l1 = _relative_luminance((comp_r, comp_g, comp_b))
    l2 = _relative_luminance((br, bg_c, bb))
    lighter, darker = max(l1, l2), min(l1, l2)
    return (lighter + 0.05) / (darker + 0.05)


def _build_mock_sync_payload() -> dict:
    today = datetime.date.today()
    monday_this_week = today - datetime.timedelta(days=today.weekday())
    start_date = (monday_this_week - datetime.timedelta(days=14)).isoformat()
    now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)
    return {
        "cursor": 1,
        "more": False,
        "records": [
            {
                "id": "sem-1",
                "kind": "Semester",
                "updatedAt": now_ms,
                "data": {
                    "_t": "semester",
                    "id": "sem-1",
                    "name": "2026 秋季学期",
                    "startDate": start_date,
                    "totalWeeks": 20,
                    "isCurrent": True,
                },
            },
            {
                "id": "course-1",
                "kind": "Course",
                "updatedAt": now_ms,
                "data": {
                    "_t": "course",
                    "id": "course-1",
                    "semesterId": "sem-1",
                    "name": "高等数学",
                    "teacher": "张教授",
                    "room": "教A-201",
                    "dayOfWeek": 1,
                    "startPeriod": 1,
                    "endPeriod": 2,
                    "weeks": list(range(1, 21)),
                    "colorIndex": 0,
                    "remindMinutes": 15,
                    "remindMinutesList": [15],
                    "remindPersistent": False,
                    "kind": "NORMAL",
                    "startTime": None,
                    "endTime": None,
                    "note": "",
                    "source": "MANUAL",
                    "updatedAt": now_ms,
                },
            },
            {
                "id": "task-1",
                "kind": "Task",
                "updatedAt": now_ms,
                "data": {
                    "_t": "task",
                    "id": "task-1",
                    "title": "完成实验报告",
                    "note": "",
                    "listId": None,
                    "tags": ["实验", "重要"],
                    "priority": 1,
                    "startDate": None,
                    "due": None,
                    "dueHasTime": False,
                    "estimateMinutes": None,
                    "done": False,
                    "doneAt": None,
                    "dropped": False,
                    "parentId": None,
                    "repeat": None,
                    "remindMinutes": 15,
                    "remindMinutesList": [15],
                    "remindPersistent": False,
                    "courseId": None,
                    "dueBeforeNextClass": False,
                    "blockStart": None,
                    "blockMinutes": None,
                    "sortOrder": 1,
                    "source": "MANUAL",
                    "extra": {},
                    "attachments": [],
                    "updatedAt": now_ms,
                },
            },
            {
                "id": "sub-1",
                "kind": "Task",
                "updatedAt": now_ms,
                "data": {
                    "_t": "task",
                    "id": "sub-1",
                    "title": "整理实验数据",
                    "parentId": "task-1",
                    "done": False,
                    "doneAt": None,
                    "dropped": False,
                    "sortOrder": 1,
                    "source": "MANUAL",
                    "extra": {},
                    "updatedAt": now_ms,
                },
            },
        ],
        "parcelHighlights": {},
        "workStudy": {"hourlyWage": 25, "onePeriodOneHour": False},
    }


class _DualMockHandler(http.server.BaseHTTPRequestHandler):
    def log_message(self, format: str, *args) -> None:
        return

    def _send_json(self, payload: dict, status: int = 200) -> None:
        raw = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def _send_file(
        self, file_path: pathlib.Path, content_type: str, csp: str | None = None
    ) -> None:
        if not file_path.is_file():
            self.send_error(404)
            return
        raw = file_path.read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", content_type)
        if csp:
            self.send_header("Content-Security-Policy", csp)
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def do_GET(self) -> None:
        path = urlparse(self.path).path
        lanweb_csp = (
            "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:;"
        )
        if path in ("/", "/app", "/app/", "/app/index.html"):
            self._send_file(LANWEB_APP_DIR / "index.html", "text/html; charset=utf-8", lanweb_csp)
        elif path == "/app/app.js":
            self._send_file(
                LANWEB_APP_DIR / "app.js", "application/javascript; charset=utf-8", lanweb_csp
            )
        elif path == "/app/styles.css":
            self._send_file(LANWEB_APP_DIR / "styles.css", "text/css; charset=utf-8", lanweb_csp)
        elif path == "/favicon.ico":
            self.send_response(204)
            self.end_headers()
        elif path == "/api/v1/mode":
            self._send_json({"mode": "lan", "version": "test"})
        elif path == "/api/v1/me":
            self._send_json({"username": "TestUser"})
        elif path == "/api/v1/sync/pull":
            self._send_json(_build_mock_sync_payload())
        elif path.startswith("/landing"):
            rel = path[len("/landing") :].lstrip("/") or "index.html"
            target = (LANDING_DIR / rel).resolve()
            if not str(target).startswith(str(LANDING_DIR.resolve())) or not target.is_file():
                self.send_error(404)
                return
            suffix = target.suffix.lower()
            ctype = {
                ".html": "text/html; charset=utf-8",
                ".css": "text/css; charset=utf-8",
                ".js": "application/javascript; charset=utf-8",
                ".png": "image/png",
                ".jpg": "image/jpeg",
                ".webp": "image/webp",
                ".svg": "image/svg+xml",
                ".json": "application/json; charset=utf-8",
            }.get(suffix, "application/octet-stream")
            self._send_file(target, ctype)
        else:
            self.send_error(404)


class _ReusableTCPServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True


class ControlContrastAndForcedColorsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls._server = _ReusableTCPServer(("127.0.0.1", 0), _DualMockHandler)
        cls._port = cls._server.server_address[1]
        cls._thread = threading.Thread(target=cls._server.serve_forever, daemon=True)
        cls._thread.start()
        cls._pw = sync_playwright().start()
        chrome_path = "/usr/bin/google-chrome"
        launch_kwargs: dict = {"headless": True}
        if os.path.exists(chrome_path):
            launch_kwargs["executable_path"] = chrome_path
            launch_kwargs["args"] = ["--no-sandbox", "--disable-gpu"]
        cls._browser = cls._pw.chromium.launch(**launch_kwargs)

    @classmethod
    def tearDownClass(cls) -> None:
        cls._browser.close()
        cls._pw.stop()
        cls._server.shutdown()
        cls._server.server_close()

    def _open_lanweb(self, *, theme: str = "light", forced_colors: str = "none"):
        context = self._browser.new_context(
            viewport={"width": 1280, "height": 800},
            color_scheme="dark" if theme == "dark" else "light",
            forced_colors=forced_colors,
        )
        context.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token-123');")
        page = context.new_page()
        page.goto(f"http://127.0.0.1:{self._port}/app/", wait_until="networkidle")
        page.locator(".app-shell:not(.hidden)").wait_for(state="visible", timeout=10000)
        if forced_colors == "none":
            page.evaluate("(t) => document.documentElement.setAttribute('data-theme', t)", theme)
        return context, page

    def test_lanweb_resting_border_contrast_light_and_dark(self) -> None:
        thresholds = {
            "light": {"color_dot": 3.91, "subtask_input": 3.74},
            "dark": {"color_dot": 4.08, "subtask_input": 3.65},
        }
        for theme, expected in thresholds.items():
            context, page = self._open_lanweb(theme=theme)
            try:
                # 1. Open course inspector and inspect unselected .color-dot controls
                page.locator('.nav-item[data-view="timetable"]').click()
                page.locator(".course-block").first.click()
                page.locator(".color-dot:not(.is-active)").first.wait_for(
                    state="visible", timeout=5000
                )

                dot_metrics = page.evaluate(
                    """() => {
                        const surface = getComputedStyle(document.querySelector('.inspector')).backgroundColor;
                        const dots = Array.from(document.querySelectorAll('.color-dot:not(.is-active)'));
                        return {
                            surface,
                            dots: dots.map((el) => {
                                const cs = getComputedStyle(el);
                                return {
                                    borderWidth: cs.borderTopWidth,
                                    borderStyle: cs.borderTopStyle,
                                    borderColor: cs.borderTopColor,
                                };
                            }),
                        };
                    }"""
                )
                self.assertGreaterEqual(len(dot_metrics["dots"]), 7)
                for dot in dot_metrics["dots"]:
                    self.assertEqual(dot["borderWidth"], "2px")
                    self.assertEqual(dot["borderStyle"], "solid")
                    ratio = _contrast_ratio(dot["borderColor"], dot_metrics["surface"])
                    self.assertGreaterEqual(
                        ratio,
                        expected["color_dot"] - 0.02,
                        f"{theme} unselected .color-dot border contrast too low: {ratio:.2f}",
                    )

                # 2. Open task inspector and inspect resting .subtask-title-input
                page.locator('.nav-item[data-view="tasks"]').click()
                page.locator(".row-trigger").first.click()
                page.locator(".subtask-title-input").first.wait_for(state="visible", timeout=5000)

                subtask_metrics = page.evaluate(
                    """() => {
                        const row = document.querySelector('.subtask-row');
                        const input = document.querySelector('.subtask-title-input');
                        const rowBg = getComputedStyle(row).backgroundColor;
                        const cs = getComputedStyle(input);
                        return {
                            rowBg,
                            borderWidth: cs.borderTopWidth,
                            borderStyle: cs.borderTopStyle,
                            borderColor: cs.borderTopColor,
                        };
                    }"""
                )
                self.assertEqual(subtask_metrics["borderWidth"], "1px")
                self.assertEqual(subtask_metrics["borderStyle"], "solid")
                subtask_ratio = _contrast_ratio(
                    subtask_metrics["borderColor"], subtask_metrics["rowBg"]
                )
                self.assertGreaterEqual(
                    subtask_ratio,
                    expected["subtask_input"] - 0.02,
                    f"{theme} resting .subtask-title-input border contrast too low: {subtask_ratio:.2f}",
                )
            finally:
                context.close()

    def test_lanweb_forced_colors_active_and_focus_states(self) -> None:
        context, page = self._open_lanweb(theme="light", forced_colors="active")
        try:
            # Check .nav-item.is-active vs inactive sibling
            nav_styles = page.evaluate(
                """() => {
                    const active = document.querySelector('.nav-item.is-active');
                    const inactive = document.querySelector('.nav-item:not(.is-active)');
                    const a = getComputedStyle(active);
                    const i = getComputedStyle(inactive);
                    return {
                        activeBorderWidth: parseFloat(a.borderTopWidth),
                        activeBorderStyle: a.borderTopStyle,
                        inactiveBorderWidth: parseFloat(i.borderTopWidth),
                    };
                }"""
            )
            self.assertGreaterEqual(nav_styles["activeBorderWidth"], 2.0)
            self.assertEqual(nav_styles["activeBorderStyle"], "solid")
            self.assertEqual(nav_styles["inactiveBorderWidth"], 0.0)

            # Focus active .nav-item via keyboard and verify separate focus-visible outline
            page.locator(".nav-item.is-active").focus()
            page.keyboard.press("Tab")
            page.keyboard.press("Shift+Tab")
            focused_nav = page.evaluate(
                """() => {
                    const el = document.querySelector('.nav-item.is-active');
                    const cs = getComputedStyle(el);
                    return {
                        isFocused: document.activeElement === el,
                        matchesFocusVisible: el.matches(':focus-visible'),
                        borderWidth: parseFloat(cs.borderTopWidth),
                        outlineWidth: parseFloat(cs.outlineWidth),
                        outlineStyle: cs.outlineStyle,
                        outlineOffset: parseFloat(cs.outlineOffset),
                    };
                }"""
            )
            self.assertTrue(focused_nav["isFocused"])
            self.assertTrue(focused_nav["matchesFocusVisible"])
            self.assertGreaterEqual(focused_nav["borderWidth"], 2.0)
            self.assertGreaterEqual(focused_nav["outlineWidth"], 2.0)
            self.assertEqual(focused_nav["outlineStyle"], "solid")
            self.assertGreaterEqual(focused_nav["outlineOffset"], 2.0)

            # Check .seg-option.is-active vs inactive sibling
            seg_styles = page.evaluate(
                """() => {
                    const active = document.querySelector('.seg-option.is-active');
                    const inactive = document.querySelector('.seg-option:not(.is-active)');
                    const a = getComputedStyle(active);
                    const i = getComputedStyle(inactive);
                    return {
                        activeBorderWidth: parseFloat(a.borderTopWidth),
                        inactiveBorderWidth: parseFloat(i.borderTopWidth),
                    };
                }"""
            )
            self.assertGreaterEqual(seg_styles["activeBorderWidth"], 2.0)
            self.assertEqual(seg_styles["inactiveBorderWidth"], 0.0)

            # Check .inline-tab-item.is-active and .color-dot.is-active in course inspector
            page.locator('.nav-item[data-view="timetable"]').click()
            page.locator(".course-block").first.click()
            page.locator(".color-dot.is-active").wait_for(state="visible", timeout=5000)
            course_controls = page.evaluate(
                """() => {
                    const activeTab = document.querySelector('.inline-tab-item.is-active');
                    const inactiveTab = document.querySelector('.inline-tab-item:not(.is-active)');
                    const activeDot = document.querySelector('.color-dot.is-active');
                    const inactiveDot = document.querySelector('.color-dot:not(.is-active)');
                    return {
                        activeTabBorder: activeTab ? parseFloat(getComputedStyle(activeTab).borderTopWidth) : 0,
                        inactiveTabBorder: inactiveTab ? parseFloat(getComputedStyle(inactiveTab).borderTopWidth) : -1,
                        activeDotBorder: parseFloat(getComputedStyle(activeDot).borderTopWidth),
                        activeDotBorderColor: getComputedStyle(activeDot).borderTopColor,
                        inactiveDotBorderColor: getComputedStyle(inactiveDot).borderTopColor,
                    };
                }"""
            )
            self.assertGreaterEqual(course_controls["activeTabBorder"], 2.0)
            self.assertEqual(course_controls["inactiveTabBorder"], 0.0)
            self.assertGreaterEqual(course_controls["activeDotBorder"], 2.0)
            self.assertNotEqual(
                course_controls["activeDotBorderColor"],
                course_controls["inactiveDotBorderColor"],
            )

            # Check .chip.is-active and .seg-grid-btn.is-active rules under forced-colors
            extra_controls = page.evaluate(
                """() => {
                    const host = document.createElement('div');
                    host.innerHTML = `
                        <button type="button" class="chip is-active">A</button>
                        <button type="button" class="chip">B</button>
                        <button type="button" class="seg-grid-btn is-active">C</button>
                        <button type="button" class="seg-grid-btn">D</button>
                    `;
                    document.body.appendChild(host);
                    const res = {
                        chipActive: parseFloat(getComputedStyle(host.querySelector('.chip.is-active')).borderTopWidth),
                        chipInactive: parseFloat(getComputedStyle(host.querySelector('.chip:not(.is-active)')).borderTopWidth),
                        segGridActive: parseFloat(getComputedStyle(host.querySelector('.seg-grid-btn.is-active')).borderTopWidth),
                        segGridInactive: parseFloat(getComputedStyle(host.querySelector('.seg-grid-btn:not(.is-active)')).borderTopWidth),
                    };
                    host.remove();
                    return res;
                }"""
            )
            self.assertGreaterEqual(extra_controls["chipActive"], 2.0)
            self.assertEqual(extra_controls["chipInactive"], 0.0)
            self.assertGreaterEqual(extra_controls["segGridActive"], 2.0)
            self.assertEqual(extra_controls["segGridInactive"], 0.0)
        finally:
            context.close()

    def test_landing_forced_colors_and_standard_layout(self) -> None:
        # 1. Forced-colors active state checks on landing page
        fc_context = self._browser.new_context(
            viewport={"width": 1280, "height": 800},
            forced_colors="active",
        )
        try:
            page = fc_context.new_page()
            page.goto(f"http://127.0.0.1:{self._port}/landing/index.html", wait_until="networkidle")
            fc_metrics = page.evaluate(
                """() => {
                    const heroActive = document.querySelector('#heroTabTimetable.is-active');
                    const heroInactive = document.querySelector('.seg-pill button:not(.is-active)');
                    const filterActive = document.querySelector('#screenFilterAll.is-active');
                    const filterInactive = document.querySelector('.filter-pills button:not(.is-active)');
                    const modeActive = document.querySelector('.mode-switch button.is-active');
                    const modeInactive = document.querySelector('.mode-switch button:not(.is-active)');
                    const btn = document.querySelector('.btn');
                    const thumb = document.querySelector('.seg-thumb');
                    return {
                        heroActiveBorder: parseFloat(getComputedStyle(heroActive).borderTopWidth),
                        heroInactiveBorder: parseFloat(getComputedStyle(heroInactive).borderTopWidth),
                        filterActiveBorder: parseFloat(getComputedStyle(filterActive).borderTopWidth),
                        filterInactiveBorder: parseFloat(getComputedStyle(filterInactive).borderTopWidth),
                        modeActiveBorder: parseFloat(getComputedStyle(modeActive).borderTopWidth),
                        modeInactiveBorder: parseFloat(getComputedStyle(modeInactive).borderTopWidth),
                        btnBorder: parseFloat(getComputedStyle(btn).borderTopWidth),
                        thumbDisplay: getComputedStyle(thumb).display,
                    };
                }"""
            )
            self.assertGreaterEqual(fc_metrics["heroActiveBorder"], 2.0)
            self.assertEqual(fc_metrics["heroInactiveBorder"], 0.0)
            self.assertGreaterEqual(fc_metrics["filterActiveBorder"], 2.0)
            self.assertEqual(fc_metrics["filterInactiveBorder"], 0.0)
            self.assertGreaterEqual(fc_metrics["modeActiveBorder"], 2.0)
            self.assertEqual(fc_metrics["modeInactiveBorder"], 0.0)
            self.assertGreaterEqual(fc_metrics["btnBorder"], 1.0)
            self.assertEqual(fc_metrics["thumbDisplay"], "none")

            # Verify focusing an active tab shows separate focus-visible outline
            page.locator("#heroTabTimetable").focus()
            page.keyboard.press("Tab")
            page.keyboard.press("Shift+Tab")
            focused_tab = page.evaluate(
                """() => {
                    const el = document.querySelector('#heroTabTimetable');
                    const cs = getComputedStyle(el);
                    return {
                        isFocused: document.activeElement === el,
                        matchesFocusVisible: el.matches(':focus-visible'),
                        borderWidth: parseFloat(cs.borderTopWidth),
                        outlineWidth: parseFloat(cs.outlineWidth),
                        outlineStyle: cs.outlineStyle,
                        outlineOffset: parseFloat(cs.outlineOffset),
                    };
                }"""
            )
            self.assertTrue(focused_tab["isFocused"])
            self.assertTrue(focused_tab["matchesFocusVisible"])
            self.assertGreaterEqual(focused_tab["borderWidth"], 2.0)
            self.assertGreaterEqual(focused_tab["outlineWidth"], 2.0)
            self.assertEqual(focused_tab["outlineStyle"], "solid")
            self.assertGreaterEqual(focused_tab["outlineOffset"], 2.0)
        finally:
            fc_context.close()

        # 2. Standard light and dark mode desktop + mobile layout checks (no clipping / seg-thumb alignment)
        for theme in ("light", "dark"):
            for viewport in ({"width": 1280, "height": 800}, {"width": 390, "height": 844}):
                context = self._browser.new_context(
                    viewport=viewport,
                    color_scheme=theme,
                    forced_colors="none",
                )
                try:
                    page = context.new_page()
                    page.goto(
                        f"http://127.0.0.1:{self._port}/landing/index.html",
                        wait_until="networkidle",
                    )
                    layout = page.evaluate(
                        """() => {
                            const checks = [];
                            for (const sel of ['.seg-pill button', '.filter-pills button', '.mode-switch button']) {
                                for (const el of document.querySelectorAll(sel)) {
                                    checks.push({
                                        sel,
                                        text: el.textContent.trim(),
                                        clippedX: el.scrollWidth > el.clientWidth + 1,
                                        clippedY: el.scrollHeight > el.clientHeight + 1,
                                    });
                                }
                            }
                            const segThumb = document.querySelector('.seg-pill .seg-thumb');
                            const activeHero = document.querySelector('#heroTabTimetable');
                            const thumbRect = segThumb.getBoundingClientRect();
                            const btnRect = activeHero.getBoundingClientRect();
                            return {
                                checks,
                                thumbDisplay: getComputedStyle(segThumb).display,
                                thumbDeltaX: Math.abs(thumbRect.left - btnRect.left),
                                thumbDeltaW: Math.abs(thumbRect.width - btnRect.width),
                            };
                        }"""
                    )
                    self.assertNotEqual(layout["thumbDisplay"], "none")
                    self.assertLessEqual(layout["thumbDeltaX"], 2.0)
                    self.assertLessEqual(layout["thumbDeltaW"], 2.0)
                    for item in layout["checks"]:
                        self.assertFalse(
                            item["clippedX"], f"Horizontal clipping on {item} ({theme}, {viewport})"
                        )
                        self.assertFalse(
                            item["clippedY"], f"Vertical clipping on {item} ({theme}, {viewport})"
                        )
                finally:
                    context.close()


if __name__ == "__main__":
    unittest.main()
