#!/usr/bin/env python3
"""Playwright accessibility and interaction tests for LAN Web WeekRangeTrack."""

from __future__ import annotations

import datetime
import http.server
import json
import pathlib
import socketserver
import threading
import unittest
from urllib.parse import urlparse

from playwright.sync_api import sync_playwright

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
LANWEB_APP_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "lanweb" / "app"


def _build_mock_sync_payload() -> dict:
    start_date = (datetime.date.today() - datetime.timedelta(days=14)).isoformat()
    now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)
    return {
        "cursor": 2,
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
                    "teacher": "李明",
                    "room": "教三 201",
                    "dayOfWeek": 1,
                    "startPeriod": 1,
                    "endPeriod": 2,
                    "weeks": list(range(1, 17)),
                    "colorIndex": 1,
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
        ],
        "parcelHighlights": {},
        "workStudy": {"hourlyWage": 25, "onePeriodOneHour": False},
    }


class _LanWebMockHandler(http.server.BaseHTTPRequestHandler):
    def log_message(self, format: str, *args) -> None:
        return

    def _send_json(self, payload: dict, status: int = 200) -> None:
        raw = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def _send_static(self, filename: str, content_type: str) -> None:
        file_path = LANWEB_APP_DIR / filename
        if not file_path.is_file():
            self.send_error(404)
            return
        raw = file_path.read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", content_type)
        self.send_header(
            "Content-Security-Policy",
            "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:;",
        )
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def do_GET(self) -> None:
        path = urlparse(self.path).path
        if path == "/favicon.ico":
            self.send_response(204)
            self.end_headers()
        elif path in ("/", "/app", "/app/", "/app/index.html"):
            self._send_static("index.html", "text/html; charset=utf-8")
        elif path == "/app/app.js":
            self._send_static("app.js", "application/javascript; charset=utf-8")
        elif path == "/app/styles.css":
            self._send_static("styles.css", "text/css; charset=utf-8")
        elif path == "/api/v1/mode":
            self._send_json({"mode": "lan", "version": "test"})
        elif path == "/api/v1/me":
            self._send_json({"username": "TestUser"})
        elif path == "/api/v1/sync/pull":
            self._send_json(_build_mock_sync_payload())
        elif path == "/api/v1/mcp/status":
            self._send_json(
                {
                    "running": True,
                    "host": "127.0.0.1",
                    "port": 17530,
                    "allowLan": False,
                    "hasToken": True,
                    "toolCount": 12,
                }
            )
        else:
            self.send_error(404)

    def do_POST(self) -> None:
        path = urlparse(self.path).path
        length = int(self.headers.get("Content-Length", "0"))
        if length:
            self.rfile.read(length)
        if path == "/api/v1/sync/push":
            self._send_json({"cursor": 3})
        else:
            self._send_json({"ok": True})


class _ReusableTCPServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True


class LanWebWeekTrackAriaTest(unittest.TestCase):
    server: _ReusableTCPServer
    server_thread: threading.Thread
    base_url: str
    pw_ctx = None
    browser = None

    @classmethod
    def setUpClass(cls) -> None:
        cls.server = _ReusableTCPServer(("127.0.0.1", 0), _LanWebMockHandler)
        port = cls.server.server_address[1]
        cls.base_url = f"http://127.0.0.1:{port}/app/"
        cls.server_thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.server_thread.start()

        cls.pw_ctx = sync_playwright().start()
        cls.browser = cls.pw_ctx.chromium.launch(headless=True)

    @classmethod
    def tearDownClass(cls) -> None:
        if cls.browser is not None:
            cls.browser.close()
        if cls.pw_ctx is not None:
            cls.pw_ctx.stop()
        cls.server.shutdown()
        cls.server.server_close()

    def _open_authenticated_page(self) -> tuple:
        context = self.browser.new_context(viewport={"width": 1280, "height": 900})
        context.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page = context.new_page()
        errors: list[str] = []
        page.on("pageerror", lambda exc: errors.append(str(exc)))
        page.goto(self.base_url, wait_until="networkidle")
        page.wait_for_selector("#app-shell:not(.hidden)")
        return context, page, errors

    def test_listbox_semantics_and_unique_option_ids(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            # Course inspector (editing existing course)
            page.locator(".course-block").first.click()
            track = page.locator("#inspector .week-range-track")
            track.wait_for()
            self.assertEqual(track.get_attribute("role"), "listbox")
            self.assertEqual(track.get_attribute("aria-multiselectable"), "true")
            self.assertEqual(track.get_attribute("aria-orientation"), "horizontal")
            self.assertEqual(track.get_attribute("aria-labelledby"), "inspector-course-weeks-label")
            self.assertIsNone(track.get_attribute("aria-valuetext"))
            self.assertEqual(track.locator('[role="option"]').count(), 20)
            first_active = track.get_attribute("aria-activedescendant")
            self.assertIsNotNone(first_active)
            self.assertIn("（本周）", page.locator(f"#{first_active}").inner_text())

            # Close and open new course drawer -> option IDs must be unique across renders
            page.keyboard.press("Escape")
            page.click("#primary-create-btn")
            track = page.locator("#inspector .week-range-track")
            track.wait_for()
            second_active = track.get_attribute("aria-activedescendant")
            self.assertIsNotNone(second_active)
            self.assertNotEqual(first_active, second_active)
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_keyboard_navigation_live_region_and_validation(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            page.click("#primary-create-btn")
            track = page.locator("#inspector .week-range-track")
            track.wait_for()
            status = page.locator('#inspector .week-range-wrap [role="status"]')
            self.assertEqual(status.get_attribute("aria-live"), "polite")
            self.assertEqual(status.get_attribute("aria-atomic"), "true")
            self.assertEqual(status.inner_text(), "")

            # Clear weeks via preset and submit to trigger validation error
            page.locator("#inspector .week-picker-head button", has_text="清空").click()
            self.assertEqual(status.inner_text(), "未选择周次")
            page.locator("#inspector input").first.fill("线性代数")
            page.locator('#inspector button[type="submit"]').click()
            self.assertEqual(track.get_attribute("aria-invalid"), "true")
            self.assertEqual(
                track.get_attribute("aria-describedby"), "inspector-course-weeks-error"
            )

            # Arrow, Home, End update aria-activedescendant & visual cursor while keeping focus on track
            track.focus()
            page.keyboard.press("Home")
            self.assertTrue(track.get_attribute("aria-activedescendant").endswith("-opt-1"))
            cx_home = float(track.locator(".wt-kbd-cursor").get_attribute("cx"))

            page.keyboard.press("ArrowRight")
            self.assertTrue(track.get_attribute("aria-activedescendant").endswith("-opt-2"))
            cx_next = float(track.locator(".wt-kbd-cursor").get_attribute("cx"))
            self.assertGreater(cx_next, cx_home)

            page.keyboard.press("ArrowLeft")
            self.assertTrue(track.get_attribute("aria-activedescendant").endswith("-opt-1"))
            self.assertTrue(track.evaluate("el => el === document.activeElement"))

            # Space selects week 1, clears invalid state, and announces summary
            page.keyboard.press("Space")
            self.assertIsNone(track.get_attribute("aria-invalid"))
            self.assertIsNone(track.get_attribute("aria-describedby"))
            self.assertEqual(status.inner_text(), "第 1 周 · 共 1 周")

            # Shift+ArrowRight extends range and announces summary
            page.keyboard.press("Shift+ArrowRight")
            page.keyboard.press("Shift+ArrowRight")
            self.assertEqual(status.inner_text(), "第 1-3 周 · 共 3 周")

            # End + Enter toggles week 20
            page.keyboard.press("End")
            self.assertTrue(track.get_attribute("aria-activedescendant").endswith("-opt-20"))
            page.keyboard.press("Enter")
            self.assertEqual(
                page.locator(f"#{track.get_attribute('aria-activedescendant')}").get_attribute(
                    "aria-selected"
                ),
                "true",
            )
            self.assertIn("共 4 周", status.inner_text())

            # Preset selection updates aria-selected and status without stealing focus
            odd_btn = page.locator("#inspector .week-picker-head button", has_text="单周")
            odd_btn.click()
            self.assertEqual(track.locator('[role="option"][aria-selected="true"]').count(), 10)
            self.assertIn("共 10 周", status.inner_text())
            self.assertTrue(odd_btn.evaluate("el => el === document.activeElement"))
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_pointer_tap_and_drag_gestures(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            page.click("#primary-create-btn")
            track = page.locator("#inspector .week-range-track")
            track.wait_for()
            status = page.locator('#inspector .week-range-wrap [role="status"]')

            page.locator("#inspector .week-picker-head button", has_text="清空").click()
            box = track.bounding_box()
            self.assertIsNotNone(box)
            y = box["y"] + box["height"] * 0.68

            # Tap near week 20
            tap_x = box["x"] + box["width"] * 0.955
            page.mouse.click(tap_x, y)
            self.assertTrue(track.get_attribute("aria-activedescendant").endswith("-opt-20"))
            self.assertEqual(status.inner_text(), "第 20 周 · 共 1 周")

            # Drag from week 2 to week 5
            start_x = box["x"] + box["width"] * (14 + (312 - 28) * (1 / 19)) / 312
            end_x = box["x"] + box["width"] * (14 + (312 - 28) * (4 / 19)) / 312
            page.mouse.move(start_x, y)
            page.mouse.down()
            page.mouse.move(end_x, y, steps=8)
            page.mouse.up()
            self.assertEqual(status.inner_text(), "第 2-5,20 周 · 共 5 周")
            self.assertEqual(errors, [])
        finally:
            context.close()


if __name__ == "__main__":
    unittest.main()
