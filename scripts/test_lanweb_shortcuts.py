#!/usr/bin/env python3
"""Playwright keyboard shortcut and accessibility tests for LAN Web."""

from __future__ import annotations

import datetime
import functools
import http.server
import json
import pathlib
import socketserver
import threading
import unittest
from urllib.parse import urlparse

from playwright.sync_api import Page, sync_playwright

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
LANWEB_APP_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "lanweb" / "app"


def _build_mock_sync_payload() -> dict:
    # Start semester 14 days ago so currentWeek initializes to week 3 (allows testing both [ and ]).
    start_date = (datetime.date.today() - datetime.timedelta(days=14)).isoformat()
    now_ms = int(datetime.datetime.now(datetime.timezone.utc).timestamp() * 1000)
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
                    "room": "教A-101",
                    "teacher": "王老师",
                    "dayOfWeek": 1,
                    "startPeriod": 1,
                    "endPeriod": 2,
                    "weeks": list(range(1, 17)),
                    "kind": "NORMAL",
                },
            },
        ],
        "parcelHighlights": {},
        "workStudy": {"hourlyWage": 25, "onePeriodOneHour": False},
    }


class _LanWebMockHandler(http.server.BaseHTTPRequestHandler):
    def log_message(self, format: str, *args) -> None:  # noqa: A002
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

    def do_GET(self) -> None:  # noqa: N802
        path = urlparse(self.path).path
        if path in ("/", "/app", "/app/", "/app/index.html"):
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

    def do_POST(self) -> None:  # noqa: N802
        path = urlparse(self.path).path
        length = int(self.headers.get("Content-Length", "0"))
        if length:
            self.rfile.read(length)
        if path == "/api/v1/login":
            self._send_json({"token": "test-token", "user": {"username": "TestUser"}})
        elif path == "/api/v1/logout":
            self._send_json({"ok": True})
        elif path == "/api/v1/sync/push":
            self._send_json({"cursor": 2})
        else:
            self.send_error(404)


class _ReusableTCPServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True


class LanWebShortcutsTest(unittest.TestCase):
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

    def _open_authenticated_page(self, init_script: str | None = None) -> tuple:
        context = self.browser.new_context(viewport={"width": 1280, "height": 900})
        context.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        if init_script:
            context.add_init_script(init_script)
        page = context.new_page()
        errors: list[str] = []
        page.on("pageerror", lambda exc: errors.append(str(exc)))
        page.goto(self.base_url, wait_until="networkidle")
        page.wait_for_selector("#app-shell:not(.hidden)")
        page.wait_for_selector("#topbar-left .week-label")
        return context, page, errors

    def _current_week_text(self, page: Page) -> str:
        return page.locator("#topbar-left .week-label").inner_text().strip()

    def _is_inspector_open(self, page: Page) -> bool:
        return not page.locator("#inspector").evaluate("el => el.classList.contains('hidden')")

    def test_default_shortcuts_and_modifier_guard(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            self.assertEqual(errors, [])

            # Modifier combinations must NOT trigger LAN Web shortcuts even when enabled
            initial_week = self._current_week_text(page)
            page.keyboard.press("Control+n")
            self.assertFalse(self._is_inspector_open(page))
            page.keyboard.press("Meta+n")
            self.assertFalse(self._is_inspector_open(page))
            page.keyboard.press("Alt+/")
            self.assertEqual(
                page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                "timetable",
            )
            page.keyboard.press("Control+[")
            page.keyboard.press("Meta+]")
            self.assertEqual(self._current_week_text(page), initial_week)

            # Unmodified character shortcuts work by default
            page.keyboard.press("n")
            self.assertTrue(self._is_inspector_open(page))
            page.keyboard.press("Escape")
            self.assertFalse(self._is_inspector_open(page))

            page.keyboard.press("Shift+N")
            self.assertTrue(self._is_inspector_open(page))
            page.keyboard.press("Escape")
            self.assertFalse(self._is_inspector_open(page))

            page.keyboard.press("]")
            next_week = self._current_week_text(page)
            self.assertNotEqual(next_week, initial_week)
            page.keyboard.press("[")
            self.assertEqual(self._current_week_text(page), initial_week)

            page.keyboard.press("/")
            page.wait_for_selector("#task-search-input")
            self.assertEqual(
                page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                "tasks",
            )
            self.assertTrue(page.locator("#task-search-input").evaluate("el => el === document.activeElement"))
        finally:
            context.close()

    def test_editable_elements_guard_and_escape_still_closes_inspector(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            # Verify contenteditable element does not trigger n, /, [, ]
            page.evaluate(
                """() => {
                    const div = document.createElement('div');
                    div.id = 'test-ce';
                    div.contentEditable = 'true';
                    div.tabIndex = 0;
                    document.body.appendChild(div);
                    div.focus();
                }"""
            )
            initial_week = self._current_week_text(page)
            for key in ("n", "/", "[", "]"):
                page.keyboard.press(key)
            self.assertFalse(self._is_inspector_open(page))
            self.assertEqual(self._current_week_text(page), initial_week)
            self.assertEqual(
                page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                "timetable",
            )

            # Open inspector and focus an input inside it; n should not interfere, Escape should close
            page.click("#primary-create-btn")
            self.assertTrue(self._is_inspector_open(page))
            first_input = page.locator("#inspector input").first
            first_input.focus()
            page.keyboard.press("n")
            self.assertTrue(self._is_inspector_open(page))
            page.keyboard.press("Escape")
            self.assertFalse(self._is_inspector_open(page))
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_toggle_off_persists_across_reload_and_keeps_escape_active(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            # Navigate to MCP view and disable single-character shortcuts
            page.click('#nav-list .nav-item[data-view="mcp"]')
            toggle = page.locator("#shortcuts-toggle-btn")
            toggle.wait_for()
            self.assertEqual(toggle.get_attribute("role"), "switch")
            self.assertEqual(toggle.get_attribute("aria-checked"), "true")
            self.assertEqual(page.locator('[data-shortcut-kind="char"].is-disabled').count(), 0)
            self.assertEqual(page.locator('[data-shortcut-kind="escape"].is-disabled').count(), 0)

            toggle.click()
            self.assertEqual(toggle.get_attribute("aria-checked"), "false")
            self.assertEqual(page.locator('[data-shortcut-kind="char"].is-disabled').count(), 3)
            self.assertEqual(page.locator('[data-shortcut-kind="escape"].is-disabled').count(), 0)
            self.assertEqual(page.evaluate("() => localStorage.getItem('goke_lan_shortcuts')"), "false")

            # Reload and verify persistence
            page.reload(wait_until="networkidle")
            page.wait_for_selector("#app-shell:not(.hidden)")
            page.wait_for_selector("#topbar-left .week-label")

            initial_week = self._current_week_text(page)
            for key in ("n", "Shift+N", "/", "[", "]"):
                page.keyboard.press(key)
            self.assertFalse(self._is_inspector_open(page))
            self.assertEqual(self._current_week_text(page), initial_week)
            self.assertEqual(
                page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                "timetable",
            )

            # Escape must still close an inspector opened via button click
            page.click("#primary-create-btn")
            self.assertTrue(self._is_inspector_open(page))
            page.keyboard.press("Escape")
            self.assertFalse(self._is_inspector_open(page))

            # Switch back to MCP view, verify disabled state persisted, then re-enable
            page.click('#nav-list .nav-item[data-view="mcp"]')
            toggle = page.locator("#shortcuts-toggle-btn")
            toggle.wait_for()
            self.assertEqual(toggle.get_attribute("aria-checked"), "false")
            self.assertEqual(page.locator('[data-shortcut-kind="char"].is-disabled').count(), 3)
            self.assertEqual(page.locator('[data-shortcut-kind="escape"].is-disabled').count(), 0)

            toggle.click()
            self.assertEqual(toggle.get_attribute("aria-checked"), "true")
            self.assertEqual(page.locator('[data-shortcut-kind="char"].is-disabled').count(), 0)
            self.assertEqual(page.evaluate("() => localStorage.getItem('goke_lan_shortcuts')"), "true")

            # Re-enabled shortcuts work immediately
            page.click('#nav-list .nav-item[data-view="timetable"]')
            page.keyboard.press("n")
            self.assertTrue(self._is_inspector_open(page))
            page.keyboard.press("Escape")
            self.assertFalse(self._is_inspector_open(page))
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_restricted_local_storage_falls_back_to_in_memory_state(self) -> None:
        throw_storage_script = """
            Object.defineProperty(window, 'localStorage', {
              configurable: true,
              get() {
                throw new DOMException('Storage disabled', 'SecurityError');
              },
            });
        """
        context, page, errors = self._open_authenticated_page(init_script=throw_storage_script)
        try:
            self.assertEqual(errors, [])

            # Defaults to enabled even when localStorage throws
            page.keyboard.press("n")
            self.assertTrue(self._is_inspector_open(page))
            page.keyboard.press("Escape")
            self.assertFalse(self._is_inspector_open(page))

            # Toggling off works in-memory without throwing
            page.click('#nav-list .nav-item[data-view="mcp"]')
            toggle = page.locator("#shortcuts-toggle-btn")
            toggle.wait_for()
            self.assertEqual(toggle.get_attribute("aria-checked"), "true")
            toggle.click()
            self.assertEqual(toggle.get_attribute("aria-checked"), "false")
            self.assertEqual(page.locator('[data-shortcut-kind="char"].is-disabled').count(), 3)

            page.click('#nav-list .nav-item[data-view="timetable"]')
            page.keyboard.press("n")
            self.assertFalse(self._is_inspector_open(page))
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_dirty_incompatible_view_switch_keep_editing_and_discard(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            # Open course inspector on timetable and make it dirty
            page.click("#primary-create-btn")
            self.assertTrue(self._is_inspector_open(page))
            first_input = page.locator("#inspector-body input").first
            first_input.fill("数据结构实验")

            # Incompatible view switch via nav click must stay on timetable and show warning banner
            page.click('#nav-list .nav-item[data-view="tasks"]')
            self.assertEqual(
                page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                "timetable",
            )
            self.assertEqual(page.locator("#task-search-input").count(), 0)
            self.assertTrue(self._is_inspector_open(page))
            keep_btn = page.locator("#inspector-keep-editing-btn")
            keep_btn.wait_for(state="visible")
            self.assertTrue(keep_btn.evaluate("el => el === document.activeElement"))

            # Keep editing clears warning banner, preserves draft, and stays on timetable
            keep_btn.click()
            self.assertEqual(page.locator("#inspector-keep-editing-btn").count(), 0)
            self.assertEqual(
                page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                "timetable",
            )
            self.assertTrue(self._is_inspector_open(page))
            self.assertEqual(first_input.input_value(), "数据结构实验")

            # Pressing / while dirty course inspector is open must stay on timetable and focus warning banner
            page.evaluate("() => document.activeElement && document.activeElement.blur()")
            page.keyboard.press("/")
            self.assertEqual(
                page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                "timetable",
            )
            self.assertEqual(page.locator("#task-search-input").count(), 0)
            keep_btn = page.locator("#inspector-keep-editing-btn")
            keep_btn.wait_for(state="visible")
            self.assertTrue(keep_btn.evaluate("el => el === document.activeElement"))

            # Discard draft closes inspector and completes switch to tasks
            page.click("#inspector-discard-draft-btn")
            page.wait_for_selector("#task-search-input")
            self.assertFalse(self._is_inspector_open(page))
            self.assertEqual(
                page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                "tasks",
            )

            # Compatible view switch (timetable -> today with dirty course inspector) stays open without warning
            page.click('#nav-list .nav-item[data-view="timetable"]')
            page.click("#primary-create-btn")
            self.assertTrue(self._is_inspector_open(page))
            page.locator("#inspector-body input").first.fill("高等数学")
            page.click('#nav-list .nav-item[data-view="today"]')
            self.assertEqual(
                page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                "today",
            )
            self.assertTrue(self._is_inspector_open(page))
            self.assertEqual(page.locator("#inspector-keep-editing-btn").count(), 0)
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_n_shortcut_does_not_open_inspector_on_mcp(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            page.click('#nav-list .nav-item[data-view="mcp"]')
            page.wait_for_selector("#shortcuts-toggle-btn")
            self.assertFalse(self._is_inspector_open(page))

            page.keyboard.press("n")
            self.assertFalse(self._is_inspector_open(page))
            page.keyboard.press("Shift+N")
            self.assertFalse(self._is_inspector_open(page))
            self.assertEqual(
                page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                "mcp",
            )
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_bracket_navigation_preserves_open_inspector_dom_state(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            # Timetable: [ and ] shift weeks without rebuilding #inspector-body DOM
            initial_week = self._current_week_text(page)
            page.click("#primary-create-btn")
            self.assertTrue(self._is_inspector_open(page))
            first_input = page.locator("#inspector-body input").first
            first_input.fill("编译原理")
            first_input.evaluate("el => { el.__sentinel = 'timetable-kept'; el.blur(); }")

            page.keyboard.press("]")
            next_week = self._current_week_text(page)
            self.assertNotEqual(next_week, initial_week)
            self.assertTrue(self._is_inspector_open(page))
            self.assertEqual(
                page.locator("#inspector-body input").first.evaluate("el => el.__sentinel"),
                "timetable-kept",
            )
            self.assertEqual(page.locator("#inspector-body input").first.input_value(), "编译原理")

            page.keyboard.press("[")
            self.assertEqual(self._current_week_text(page), initial_week)
            self.assertEqual(
                page.locator("#inspector-body input").first.evaluate("el => el.__sentinel"),
                "timetable-kept",
            )

            # Workstudy: [ and ] shift months without rebuilding #inspector-body DOM
            page.click("#inspector-close-btn")
            page.click("#inspector-discard-draft-btn")
            self.assertFalse(self._is_inspector_open(page))
            page.click('#nav-list .nav-item[data-view="workstudy"]')
            page.wait_for_selector("#topbar-left .week-label")
            initial_month = self._current_week_text(page)

            page.click("#primary-create-btn")
            self.assertTrue(self._is_inspector_open(page))
            ws_input = page.locator("#inspector-body input").first
            ws_input.fill("图书馆值班")
            ws_input.evaluate("el => { el.__sentinel = 'workstudy-kept'; el.blur(); }")

            page.keyboard.press("[")
            prev_month = self._current_week_text(page)
            self.assertNotEqual(prev_month, initial_month)
            self.assertEqual(
                page.locator("#inspector-body input").first.evaluate("el => el.__sentinel"),
                "workstudy-kept",
            )
            self.assertEqual(page.locator("#inspector-body input").first.input_value(), "图书馆值班")

            page.keyboard.press("]")
            self.assertEqual(self._current_week_text(page), initial_month)
            self.assertEqual(
                page.locator("#inspector-body input").first.evaluate("el => el.__sentinel"),
                "workstudy-kept",
            )
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_reschedule_form_labels_and_disclosure_aria(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            course_block = page.locator(".course-block").first
            course_block.wait_for()
            course_block.click()
            self.assertTrue(self._is_inspector_open(page))

            toggle = page.locator('#inspector .exception-section button:has-text("周调课")')
            toggle.wait_for()
            self.assertEqual(toggle.get_attribute("aria-expanded"), "false")
            self.assertIsNone(toggle.get_attribute("aria-controls"))
            self.assertEqual(page.locator("#inspector-reschedule-form").count(), 0)

            toggle.click()
            form = page.locator("#inspector-reschedule-form")
            form.wait_for()
            self.assertEqual(toggle.get_attribute("aria-expanded"), "true")
            self.assertEqual(toggle.get_attribute("aria-controls"), "inspector-reschedule-form")

            expected_fields = [
                ("inspector-reschedule-week", "调至周次", "SELECT"),
                ("inspector-reschedule-day", "调至星期", "SELECT"),
                ("inspector-reschedule-start", "新起始节", "SELECT"),
                ("inspector-reschedule-end", "新结束节", "SELECT"),
                ("inspector-reschedule-room", "新地点", "INPUT"),
            ]
            for control_id, label_text, expected_tag in expected_fields:
                label = form.locator(f'label[for="{control_id}"]')
                self.assertEqual(label.count(), 1, f"Missing label[for={control_id}]")
                self.assertEqual(label.inner_text().strip(), label_text)

                control = form.locator(f"#{control_id}")
                self.assertEqual(control.count(), 1, f"Missing control #{control_id}")
                self.assertEqual(control.evaluate("el => el.tagName"), expected_tag)
                self.assertEqual(
                    control.evaluate("el => Array.from(el.labels || []).map(l => l.getAttribute('for'))"),
                    [control_id],
                )
                self.assertEqual(page.get_by_label(label_text, exact=True).get_attribute("id"), control_id)

            toggle.click()
            self.assertEqual(toggle.get_attribute("aria-expanded"), "false")
            self.assertIsNone(toggle.get_attribute("aria-controls"))
            self.assertEqual(page.locator("#inspector-reschedule-form").count(), 0)
            self.assertEqual(errors, [])
        finally:
            context.close()


if __name__ == "__main__":
    unittest.main()
