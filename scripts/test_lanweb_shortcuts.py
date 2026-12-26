#!/usr/bin/env python3
"""Playwright keyboard shortcut and accessibility tests for LAN Web."""

from __future__ import annotations

import datetime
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

    def do_POST(self) -> None:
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
            self.assertTrue(
                page.locator("#task-search-input").evaluate("el => el === document.activeElement")
            )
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

            # Escape closes a clean inspector even when focus is inside an input
            page.click("#primary-create-btn")
            self.assertTrue(self._is_inspector_open(page))
            first_input = page.locator("#inspector input").first
            first_input.focus()
            page.keyboard.press("Escape")
            self.assertFalse(self._is_inspector_open(page))

            # Typing "n" inside a focused input edits the field without triggering the shortcut;
            # because the inspector is now dirty, Escape prompts before discarding and closing.
            page.click("#primary-create-btn")
            self.assertTrue(self._is_inspector_open(page))
            first_input = page.locator("#inspector input").first
            first_input.focus()
            page.keyboard.press("n")
            self.assertTrue(self._is_inspector_open(page))
            self.assertEqual(first_input.input_value(), "n")
            self.assertEqual(page.locator("#inspector-discard-draft-btn").count(), 0)
            page.keyboard.press("Escape")
            self.assertTrue(self._is_inspector_open(page))
            discard_btn = page.locator("#inspector-discard-draft-btn")
            discard_btn.wait_for(state="visible")
            discard_btn.click()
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
            self.assertEqual(page.locator('[data-shortcut-kind="char"].is-disabled').count(), 4)
            self.assertEqual(page.locator('[data-shortcut-kind="escape"].is-disabled').count(), 0)
            self.assertEqual(
                page.evaluate("() => localStorage.getItem('goke_lan_shortcuts')"), "false"
            )

            # Reload and verify persistence
            page.reload(wait_until="networkidle")
            page.wait_for_selector("#app-shell:not(.hidden)")
            page.wait_for_selector("#topbar-left .week-label")

            initial_week = self._current_week_text(page)
            for key in ("n", "Shift+N", "e", "Shift+E", "/", "[", "]"):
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
            self.assertEqual(page.locator('[data-shortcut-kind="char"].is-disabled').count(), 4)
            self.assertEqual(page.locator('[data-shortcut-kind="escape"].is-disabled').count(), 0)

            toggle.click()
            self.assertEqual(toggle.get_attribute("aria-checked"), "true")
            self.assertEqual(page.locator('[data-shortcut-kind="char"].is-disabled').count(), 0)
            self.assertEqual(
                page.evaluate("() => localStorage.getItem('goke_lan_shortcuts')"), "true"
            )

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
            self.assertEqual(page.locator('[data-shortcut-kind="char"].is-disabled').count(), 4)

            page.click('#nav-list .nav-item[data-view="timetable"]')
            page.keyboard.press("n")
            page.keyboard.press("e")
            self.assertFalse(self._is_inspector_open(page))
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_create_menu_e_shortcut_today_button_and_empty_slot_labels(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            self.assertEqual(errors, [])

            # Empty timetable slot aria-label and title describe course creation
            first_empty = page.locator(".tt-empty-slot").first
            slot_aria = first_empty.get_attribute("aria-label") or ""
            slot_title = first_empty.get_attribute("title") or ""
            self.assertIn("新建课程", slot_aria)
            self.assertNotIn("新建日程", slot_aria)
            self.assertIn("点击新建课程", slot_title)

            # Split menu visible in timetable, today, tasks; hidden in workstudy, mcp
            menu_btn = page.locator("#primary-create-menu-btn")
            menu = page.locator("#primary-create-menu")
            self.assertTrue(menu_btn.is_visible())

            # Open menu, verify Escape closes and restores focus to trigger
            menu_btn.click()
            self.assertTrue(menu.is_visible())
            self.assertEqual(menu_btn.get_attribute("aria-expanded"), "true")
            page.keyboard.press("Escape")
            self.assertFalse(menu.is_visible())
            self.assertEqual(menu_btn.get_attribute("aria-expanded"), "false")
            self.assertEqual(
                page.evaluate("() => document.activeElement && document.activeElement.id"),
                "primary-create-menu-btn",
            )

            # Outside click closes menu
            menu_btn.click()
            self.assertTrue(menu.is_visible())
            page.locator("#topbar-left h1").click()
            self.assertFalse(menu.is_visible())

            # View switch closes menu
            menu_btn.click()
            self.assertTrue(menu.is_visible())
            page.click('#nav-list .nav-item[data-view="today"]')
            self.assertFalse(menu.is_visible())
            self.assertTrue(menu_btn.is_visible())

            # Today view events header has compact New event button
            today_new_event_btn = page.locator("#today-new-event-btn")
            self.assertTrue(today_new_event_btn.is_visible())
            today_new_event_btn.click()
            self.assertTrue(self._is_inspector_open(page))
            self.assertEqual(page.locator("#inspector-title").inner_text().strip(), "新建日程")
            page.wait_for_selector("#inspector-event-title")
            page.keyboard.press("Escape")
            self.assertFalse(self._is_inspector_open(page))

            # E shortcut opens new event inspector in timetable, today, tasks
            for view in ("timetable", "today", "tasks"):
                page.click(f'#nav-list .nav-item[data-view="{view}"]')
                self.assertTrue(menu_btn.is_visible())
                page.keyboard.press("Control+e")
                page.keyboard.press("Meta+e")
                page.keyboard.press("Alt+e")
                self.assertFalse(self._is_inspector_open(page))
                page.keyboard.press("e")
                self.assertTrue(self._is_inspector_open(page))
                self.assertEqual(page.locator("#inspector-title").inner_text().strip(), "新建日程")
                page.keyboard.press("Escape")
                self.assertFalse(self._is_inspector_open(page))

            # Typing 'e' inside search input must NOT open event inspector
            page.click('#nav-list .nav-item[data-view="tasks"]')
            search_input = page.locator("#task-search-input")
            search_input.click()
            page.keyboard.type("exam")
            self.assertFalse(self._is_inspector_open(page))
            self.assertEqual(search_input.input_value(), "exam")

            # Split menu hidden and E shortcut ignored in workstudy and mcp
            for view in ("workstudy", "mcp"):
                page.click(f'#nav-list .nav-item[data-view="{view}"]')
                self.assertFalse(menu_btn.is_visible())
                page.keyboard.press("e")
                self.assertFalse(self._is_inspector_open(page))

            # Shortcut help modal lists E alongside N
            page.click('#nav-list .nav-item[data-view="timetable"]')
            page.keyboard.press("?")
            page.wait_for_selector("#shortcut-help-modal:not(.hidden)")
            modal_text = page.locator("#shortcut-help-modal").inner_text()
            self.assertIn("N", modal_text)
            self.assertIn("E", modal_text)
            self.assertIn("新建日程", modal_text)
            page.keyboard.press("Escape")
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
            # Timetable: [ and ] sync contextWeek while preserving open draft input value
            initial_week = self._current_week_text(page)
            page.click("#primary-create-btn")
            self.assertTrue(self._is_inspector_open(page))
            first_input = page.locator("#inspector-body input").first
            first_input.fill("编译原理")
            first_input.evaluate("el => el.blur()")

            page.keyboard.press("]")
            next_week = self._current_week_text(page)
            self.assertNotEqual(next_week, initial_week)
            self.assertTrue(self._is_inspector_open(page))
            self.assertEqual(page.locator("#inspector-body input").first.input_value(), "编译原理")

            page.keyboard.press("[")
            self.assertEqual(self._current_week_text(page), initial_week)
            self.assertEqual(page.locator("#inspector-body input").first.input_value(), "编译原理")

            # At week 1 boundary, pressing [ does not change contextWeek and preserves inspector DOM
            while self._current_week_text(page) != "第 1 周":
                page.keyboard.press("[")
            page.locator("#inspector-body input").first.evaluate(
                "el => { el.__sentinel = 'timetable-boundary-kept'; }"
            )
            page.keyboard.press("[")
            self.assertEqual(self._current_week_text(page), "第 1 周")
            self.assertEqual(
                page.locator("#inspector-body input").first.evaluate("el => el.__sentinel"),
                "timetable-boundary-kept",
            )
            self.assertEqual(page.locator("#inspector-body input").first.input_value(), "编译原理")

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
            self.assertEqual(
                page.locator("#inspector-body input").first.input_value(), "图书馆值班"
            )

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
                    control.evaluate(
                        "el => Array.from(el.labels || []).map(l => l.getAttribute('for'))"
                    ),
                    [control_id],
                )
                self.assertEqual(
                    page.get_by_label(label_text, exact=True).get_attribute("id"), control_id
                )

            toggle.click()
            self.assertEqual(toggle.get_attribute("aria-expanded"), "false")
            self.assertIsNone(toggle.get_attribute("aria-controls"))
            self.assertEqual(page.locator("#inspector-reschedule-form").count(), 0)
            self.assertEqual(errors, [])
        finally:
            context.close()


class _StatefulLanWebState:
    def __init__(self) -> None:
        self.lock = threading.Lock()
        self.cursor = 1
        self.pushed_batches: list[list[dict]] = []
        self.committed_batches: list[list[dict]] = []
        self.next_push_status: int | None = None
        self.next_push_rejected: list[dict] | None = None
        self.clock_skew_ms = 0
        self.enforce_lww = False
        self.promote_user_modified = False
        self.records: dict[str, dict] = {}
        self.reset()

    def reset(self) -> None:
        today = datetime.date.today()
        week1_monday = (today - datetime.timedelta(days=today.weekday() + 14)).isoformat()
        now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)
        with self.lock:
            self.cursor = 1
            self.pushed_batches = []
            self.committed_batches = []
            self.next_push_status = None
            self.next_push_rejected = None
            self.clock_skew_ms = 0
            self.enforce_lww = False
            self.promote_user_modified = False
            self.records = {
                "sem-1": {
                    "id": "sem-1",
                    "kind": "Semester",
                    "updatedAt": now_ms,
                    "data": {
                        "_t": "semester",
                        "id": "sem-1",
                        "name": "2026 秋季学期",
                        "week1Monday": week1_monday,
                        "totalWeeks": 20,
                        "isCurrent": True,
                    },
                },
                "course-1": {
                    "id": "course-1",
                    "kind": "Course",
                    "updatedAt": now_ms,
                    "data": {
                        "_t": "course",
                        "id": "course-1",
                        "semesterId": "sem-1",
                        "name": "高等数学",
                        "room": "A101",
                        "teacher": "张老师",
                        "dayOfWeek": 1,
                        "startPeriod": 1,
                        "endPeriod": 2,
                        "weeks": list(range(1, 21)),
                        "colorIndex": 0,
                        "kind": "NORMAL",
                        "remindMinutesList": [],
                    },
                },
                "course-2": {
                    "id": "course-2",
                    "kind": "Course",
                    "updatedAt": now_ms,
                    "data": {
                        "_t": "course",
                        "id": "course-2",
                        "semesterId": "sem-1",
                        "name": "大学物理",
                        "room": "B102",
                        "teacher": "李老师",
                        "dayOfWeek": 2,
                        "startPeriod": 3,
                        "endPeriod": 4,
                        "weeks": list(range(1, 21)),
                        "colorIndex": 1,
                        "kind": "NORMAL",
                        "remindMinutesList": [],
                    },
                },
                "ex-resched": {
                    "id": "ex-resched",
                    "kind": "CourseException",
                    "updatedAt": now_ms,
                    "data": {
                        "_t": "courseException",
                        "id": "ex-resched",
                        "courseId": "course-1",
                        "week": 3,
                        "type": "RESCHEDULE",
                        "newWeek": 3,
                        "newDayOfWeek": 3,
                        "newStartPeriod": 5,
                        "newEndPeriod": 6,
                        "newRoom": "B201",
                    },
                },
                "task-1": {
                    "id": "task-1",
                    "kind": "Task",
                    "updatedAt": now_ms,
                    "data": {
                        "_t": "task",
                        "id": "task-1",
                        "title": "期末复习",
                        "done": False,
                        "priority": 1,
                        "sortOrder": 1,
                        "remindMinutesList": [],
                    },
                },
                "sub-1": {
                    "id": "sub-1",
                    "kind": "Task",
                    "updatedAt": now_ms,
                    "data": {
                        "_t": "task",
                        "id": "sub-1",
                        "parentId": "task-1",
                        "title": "整理错题",
                        "done": False,
                        "priority": 0,
                        "sortOrder": 1,
                        "remindMinutesList": [],
                    },
                },
            }

    def pull_payload(self) -> dict:
        with self.lock:
            return {
                "cursor": self.cursor,
                "more": False,
                "records": list(self.records.values()),
                "parcelHighlights": {},
                "workStudy": {"hourlyWage": 25, "onePeriodOneHour": False},
            }

    def handle_push(self, records: list[dict]) -> tuple[int, dict]:
        with self.lock:
            if self.next_push_status is not None:
                status = self.next_push_status
                self.next_push_status = None
                return status, {"message": "模拟推送失败"}
            if self.next_push_rejected is not None:
                rejected = self.next_push_rejected
                self.next_push_rejected = None
                self.pushed_batches.append(records)
                self.cursor += 1
                for rec in rejected:
                    rec_id = rec.get("id")
                    if rec_id:
                        self.records[rec_id] = rec
                return 200, {
                    "accepted": [],
                    "rejected": rejected,
                    "cursor": self.cursor,
                    "records": [],
                }
            self.pushed_batches.append(records)
            self.cursor += 1
            accepted: list[str] = []
            rejected_lww: list[dict] = []
            committed: list[dict] = []
            phone_now = (
                int(datetime.datetime.now(datetime.UTC).timestamp() * 1000) + self.clock_skew_ms
            )
            for rec in records:
                rec_id = rec.get("id")
                if not rec_id:
                    continue
                existing = self.records.get(rec_id)
                if (
                    self.enforce_lww
                    and existing is not None
                    and rec.get("updatedAt", 0) <= existing.get("updatedAt", 0)
                ):
                    rejected_lww.append(existing)
                    continue
                deleted = (
                    rec.get("deletedAt") is not None
                    or (rec.get("data") or {}).get("deletedAt") is not None
                )
                committed_ts = (
                    max(phone_now, (existing.get("updatedAt", 0) if existing else 0) + 1)
                    if self.clock_skew_ms
                    else rec.get("updatedAt", phone_now)
                )
                data_copy = dict(rec.get("data") or {})
                data_copy["updatedAt"] = committed_ts
                if deleted:
                    data_copy["deletedAt"] = committed_ts
                else:
                    data_copy["deletedAt"] = None
                if self.promote_user_modified and not deleted and data_copy.get("_t") == "course":
                    data_copy["userModified"] = True
                committed_rec = {
                    "id": rec_id,
                    "kind": rec.get("kind", ""),
                    "data": data_copy,
                    "updatedAt": committed_ts,
                    "deletedAt": committed_ts if deleted else None,
                    "seq": self.cursor,
                }
                if deleted:
                    self.records.pop(rec_id, None)
                else:
                    self.records[rec_id] = committed_rec
                accepted.append(rec_id)
                committed.append(committed_rec)
            self.committed_batches.append(committed)
            return 200, {
                "accepted": accepted,
                "rejected": rejected_lww,
                "cursor": self.cursor,
                "records": committed,
            }


def _make_stateful_handler(mock_state: _StatefulLanWebState):
    class _StatefulLanWebMockHandler(_LanWebMockHandler):
        def do_GET(self) -> None:
            path = urlparse(self.path).path
            if path == "/api/v1/sync/pull":
                self._send_json(mock_state.pull_payload())
            else:
                super().do_GET()

        def do_POST(self) -> None:
            path = urlparse(self.path).path
            length = int(self.headers.get("Content-Length", "0"))
            raw_body = self.rfile.read(length) if length else b""
            if path == "/api/v1/sync/push":
                body = json.loads(raw_body.decode("utf-8")) if raw_body else {}
                status, payload = mock_state.handle_push(body.get("records", []))
                self._send_json(payload, status=status)
            elif path == "/api/v1/login":
                self._send_json({"token": "test-token", "user": {"username": "TestUser"}})
            elif path == "/api/v1/logout":
                self._send_json({"ok": True})
            else:
                self.send_error(404)

    return _StatefulLanWebMockHandler


class LanWebUndoToastRetryTest(unittest.TestCase):
    mock_state: _StatefulLanWebState
    server: _ReusableTCPServer
    server_thread: threading.Thread
    base_url: str
    pw_ctx = None
    browser = None

    @classmethod
    def setUpClass(cls) -> None:
        cls.mock_state = _StatefulLanWebState()
        handler_cls = _make_stateful_handler(cls.mock_state)
        cls.server = _ReusableTCPServer(("127.0.0.1", 0), handler_cls)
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

    def setUp(self) -> None:
        self.mock_state.reset()

    def _open_page(self) -> tuple:
        context = self.browser.new_context(viewport={"width": 1280, "height": 900})
        context.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page = context.new_page()
        errors: list[str] = []
        page.on("pageerror", lambda exc: errors.append(str(exc)))
        page.goto(self.base_url, wait_until="networkidle")
        page.wait_for_selector("#app-shell:not(.hidden)")
        page.wait_for_selector("#topbar-left .week-label")
        return context, page, errors

    def _wait_for_push_count(self, page: Page, expected: int) -> None:
        page.wait_for_timeout(120)
        for _ in range(30):
            if len(self.mock_state.pushed_batches) >= expected:
                return
            page.wait_for_timeout(50)
        self.fail(
            f"Expected at least {expected} push batches, got {len(self.mock_state.pushed_batches)}"
        )

    def test_exception_restore_undo_restores_exception_with_single_toast(self) -> None:
        context, page, errors = self._open_page()
        try:
            page.locator("text=高等数学").first.click()
            page.wait_for_selector(".exception-row")

            page.locator(".exception-row button", has_text="恢复").click()
            self._wait_for_push_count(page, 1)

            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            self.assertEqual(page.locator(".exception-row").count(), 0)
            restore_wire = self.mock_state.pushed_batches[0][0]
            self.assertEqual(restore_wire["id"], "ex-resched")
            self.assertIsNotNone(restore_wire["deletedAt"])

            # Click undo on the single toast
            page.locator("#toast-root .toast .toast-action").click()
            self._wait_for_push_count(page, 2)

            undo_wire = self.mock_state.pushed_batches[1][0]
            self.assertEqual(undo_wire["id"], "ex-resched")
            self.assertIsNone(undo_wire["deletedAt"])
            self.assertIsNone(undo_wire["data"]["deletedAt"])
            self.assertEqual(undo_wire["data"]["type"], "RESCHEDULE")
            self.assertEqual(undo_wire["data"]["newRoom"], "B201")
            self.assertGreater(undo_wire["updatedAt"], restore_wire["updatedAt"])
            self.assertEqual(page.locator(".exception-row").count(), 1)
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_exception_cancel_overwriting_reschedule_restores_reschedule_on_undo(self) -> None:
        context, page, errors = self._open_page()
        try:
            page.locator("text=高等数学").first.click()
            page.wait_for_selector(".exception-row")

            page.locator(".exception-actions button", has_text="第 3 周停课").click()
            self._wait_for_push_count(page, 1)

            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            cancel_wire = self.mock_state.pushed_batches[0][0]
            self.assertEqual(cancel_wire["id"], "ex-resched")
            self.assertEqual(cancel_wire["data"]["type"], "CANCEL")
            self.assertIsNone(cancel_wire["deletedAt"])

            page.locator("#toast-root .toast .toast-action").click()
            self._wait_for_push_count(page, 2)

            undo_wire = self.mock_state.pushed_batches[1][0]
            self.assertEqual(undo_wire["id"], "ex-resched")
            self.assertIsNone(undo_wire["deletedAt"])
            self.assertEqual(undo_wire["data"]["type"], "RESCHEDULE")
            self.assertEqual(undo_wire["data"]["newDayOfWeek"], 3)
            self.assertEqual(undo_wire["data"]["newRoom"], "B201")
            self.assertGreater(undo_wire["updatedAt"], cancel_wire["updatedAt"])
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_exception_reschedule_create_and_overwrite_undo_with_single_toast(self) -> None:
        context, page, errors = self._open_page()
        try:
            page.locator("text=大学物理").first.click()
            page.wait_for_selector(".exception-section")

            # Create a new reschedule exception on week 3
            page.locator(".exception-actions button", has_text="第 3 周调课").click()
            page.locator(".reschedule-form input").fill("C305")
            page.locator(".reschedule-form button", has_text="确认调课").click()
            self._wait_for_push_count(page, 1)

            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            create_wire = self.mock_state.pushed_batches[0][0]
            self.assertEqual(create_wire["data"]["type"], "RESCHEDULE")
            self.assertEqual(create_wire["data"]["newRoom"], "C305")
            self.assertIsNone(create_wire["deletedAt"])

            # Undo newly created reschedule -> tombstones the exception
            page.locator("#toast-root .toast .toast-action").click()
            self._wait_for_push_count(page, 2)

            undo_create_wire = self.mock_state.pushed_batches[1][0]
            self.assertEqual(undo_create_wire["id"], create_wire["id"])
            self.assertIsNotNone(undo_create_wire["deletedAt"])
            self.assertGreater(undo_create_wire["updatedAt"], create_wire["updatedAt"])

            # Now create CANCEL first, then overwrite with RESCHEDULE, and undo -> restores CANCEL
            page.evaluate("() => { document.getElementById('toast-root').replaceChildren(); }")
            page.locator(".exception-actions button", has_text="第 3 周停课").click()
            self._wait_for_push_count(page, 3)
            self.assertEqual(page.locator("#toast-root .toast").count(), 1)

            page.evaluate("() => { document.getElementById('toast-root').replaceChildren(); }")
            page.locator(".exception-actions button", has_text="第 3 周调课").click()
            page.locator(".reschedule-form input").fill("D404")
            page.locator(".reschedule-form button", has_text="确认调课").click()
            self._wait_for_push_count(page, 4)
            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            overwrite_wire = self.mock_state.pushed_batches[3][0]
            self.assertEqual(overwrite_wire["data"]["type"], "RESCHEDULE")

            page.locator("#toast-root .toast .toast-action").click()
            self._wait_for_push_count(page, 5)
            undo_overwrite_wire = self.mock_state.pushed_batches[4][0]
            self.assertEqual(undo_overwrite_wire["id"], overwrite_wire["id"])
            self.assertIsNone(undo_overwrite_wire["deletedAt"])
            self.assertEqual(undo_overwrite_wire["data"]["type"], "CANCEL")
            self.assertGreater(undo_overwrite_wire["updatedAt"], overwrite_wire["updatedAt"])
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_course_save_edit_and_create_undo_with_single_toast(self) -> None:
        context, page, errors = self._open_page()
        try:
            # Edit existing course
            page.locator("text=大学物理").first.click()
            page.wait_for_selector("#inspector-course-name")
            page.locator("#inspector-course-name").fill("大学物理（实验）")
            page.locator("#inspector button[type='submit']").click()
            self._wait_for_push_count(page, 1)

            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            edit_wire = self.mock_state.pushed_batches[0][0]
            self.assertEqual(edit_wire["id"], "course-2")
            self.assertEqual(edit_wire["data"]["name"], "大学物理（实验）")

            # Undo via Ctrl+Z
            page.keyboard.press("Control+z")
            self._wait_for_push_count(page, 2)
            undo_edit_wire = self.mock_state.pushed_batches[1][0]
            self.assertEqual(undo_edit_wire["id"], "course-2")
            self.assertIsNone(undo_edit_wire["deletedAt"])
            self.assertEqual(undo_edit_wire["data"]["name"], "大学物理")
            self.assertGreater(undo_edit_wire["updatedAt"], edit_wire["updatedAt"])

            # Create new course
            page.evaluate("() => { document.getElementById('toast-root').replaceChildren(); }")
            page.click("#primary-create-btn")
            page.wait_for_selector("#inspector-course-name")
            page.locator("#inspector-course-name").fill("编译原理")
            page.locator("#inspector button[type='submit']").click()
            self._wait_for_push_count(page, 3)

            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            create_wire = self.mock_state.pushed_batches[2][0]
            self.assertEqual(create_wire["data"]["name"], "编译原理")

            page.keyboard.press("Control+z")
            self._wait_for_push_count(page, 4)
            undo_create_wire = self.mock_state.pushed_batches[3][0]
            self.assertEqual(undo_create_wire["id"], create_wire["id"])
            self.assertIsNotNone(undo_create_wire["deletedAt"])
            self.assertGreater(undo_create_wire["updatedAt"], create_wire["updatedAt"])
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_task_save_and_subtask_delete_undo_with_single_toast(self) -> None:
        context, page, errors = self._open_page()
        try:
            page.click('#nav-list .nav-item[data-view="tasks"]')
            page.locator("text=期末复习").first.click()
            page.wait_for_selector("#inspector-task-title")

            # Delete subtask -> single toast, undo restores subtask
            page.locator('#inspector button[aria-label="删除子任务"]').first.click()
            self._wait_for_push_count(page, 1)
            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            del_sub_wire = self.mock_state.pushed_batches[0][0]
            self.assertEqual(del_sub_wire["id"], "sub-1")
            self.assertIsNotNone(del_sub_wire["deletedAt"])

            page.locator("#toast-root .toast .toast-action").click()
            self._wait_for_push_count(page, 2)
            undo_sub_wire = self.mock_state.pushed_batches[1][0]
            self.assertEqual(undo_sub_wire["id"], "sub-1")
            self.assertIsNone(undo_sub_wire["deletedAt"])
            self.assertGreater(undo_sub_wire["updatedAt"], del_sub_wire["updatedAt"])

            # Edit task title -> single toast, Ctrl+Z restores prior title
            page.evaluate("() => { document.getElementById('toast-root').replaceChildren(); }")
            page.locator("#inspector-task-title").fill("期末总复习")
            page.locator("#inspector button[type='submit']").click()
            self._wait_for_push_count(page, 3)
            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            edit_task_wire = self.mock_state.pushed_batches[2][0]
            self.assertEqual(edit_task_wire["id"], "task-1")
            self.assertEqual(edit_task_wire["data"]["title"], "期末总复习")

            page.keyboard.press("Control+z")
            self._wait_for_push_count(page, 4)
            undo_task_wire = self.mock_state.pushed_batches[3][0]
            self.assertEqual(undo_task_wire["id"], "task-1")
            self.assertIsNone(undo_task_wire["deletedAt"])
            self.assertEqual(undo_task_wire["data"]["title"], "期末复习")
            self.assertGreater(undo_task_wire["updatedAt"], edit_task_wire["updatedAt"])

            # Create new task with subtask -> single toast, Ctrl+Z tombstones both
            page.evaluate("() => { document.getElementById('toast-root').replaceChildren(); }")
            page.click("#primary-create-btn")
            page.wait_for_selector("#inspector-task-title")
            page.locator("#inspector-task-title").fill("新建待办")
            page.locator("#inspector-task-subtask-input").fill("待办子项")
            page.locator("#inspector button[type='submit']").click()
            self._wait_for_push_count(page, 5)
            self.assertEqual(page.locator("#toast-root .toast").count(), 1)

            create_batch = self.mock_state.pushed_batches[4]
            self.assertEqual(len(create_batch), 2)
            created_ids = {rec["id"]: rec["updatedAt"] for rec in create_batch}

            page.keyboard.press("Control+z")
            self._wait_for_push_count(page, 6)
            undo_create_batch = self.mock_state.pushed_batches[5]
            self.assertEqual(len(undo_create_batch), 2)
            for rec in undo_create_batch:
                self.assertIn(rec["id"], created_ids)
                self.assertIsNotNone(rec["deletedAt"])
                self.assertGreater(rec["updatedAt"], created_ids[rec["id"]])
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_failed_new_task_save_retry_does_not_duplicate_subtasks(self) -> None:
        context, page, errors = self._open_page()
        try:
            page.click('#nav-list .nav-item[data-view="tasks"]')
            page.click("#primary-create-btn")
            page.wait_for_selector("#inspector-task-title")

            page.locator("#inspector-task-title").fill("重试测试任务")
            sub_input = page.locator("#inspector-task-subtask-input")
            sub_input.fill("已添加子任务")
            sub_input.press("Enter")
            sub_input.fill("未提交子任务")

            # First save fails with 500
            self.mock_state.next_push_status = 500
            page.locator("#inspector button[type='submit']").click()
            page.wait_for_selector("#toast-root .toast.is-error")
            self.assertEqual(len(self.mock_state.pushed_batches), 0)
            self.assertEqual(page.locator("#toast-root .toast.has-action").count(), 0)
            self.assertFalse(
                page.locator("#inspector").evaluate("el => el.classList.contains('hidden')")
            )

            # Retry save succeeds without duplicating the pending subtask
            page.evaluate("() => { document.getElementById('toast-root').replaceChildren(); }")
            page.locator("#inspector button[type='submit']").click()
            self._wait_for_push_count(page, 1)

            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            batch = self.mock_state.pushed_batches[0]
            self.assertEqual(len(batch), 3)
            titles = [rec["data"]["title"] for rec in batch]
            self.assertEqual(titles, ["重试测试任务", "已添加子任务", "未提交子任务"])

            # Undo tombstones the parent task and both subtasks
            page.keyboard.press("Control+z")
            self._wait_for_push_count(page, 2)
            undo_batch = self.mock_state.pushed_batches[1]
            self.assertEqual(len(undo_batch), 3)
            self.assertTrue(all(rec["deletedAt"] is not None for rec in undo_batch))
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_cancelled_recovery_modal_blocks_global_shortcuts_and_undo(self) -> None:
        context, page, errors = self._open_page()
        try:
            # Cancel course-2 in week 3 so both .tt-cancelled-strip and ghost block exist,
            # and state.undoStack has an undoable entry.
            page.click('[data-course-id="course-2"]')
            page.wait_for_selector("#inspector:not(.hidden)")
            page.locator(".exception-actions button", has_text="第 3 周停课").click()
            self._wait_for_push_count(page, 1)
            page.keyboard.press("Escape")
            page.locator("#inspector").wait_for(state="hidden")
            page.wait_for_selector(".tt-cancelled-strip button")

            initial_week = page.locator("#topbar-left .week-label").inner_text().strip()

            def _assert_shortcuts_blocked(open_trigger_selector: str) -> None:
                trigger = page.locator(open_trigger_selector)
                trigger.focus()
                page.keyboard.press("Enter")
                page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")

                for key in (
                    "1",
                    "2",
                    "3",
                    "4",
                    "5",
                    "?",
                    "n",
                    "/",
                    "[",
                    "]",
                    "Control+z",
                    "Meta+z",
                ):
                    page.keyboard.press(key)

                # Modal stays open, focus remains trapped inside modal, no background navigation or undo occurred
                self.assertFalse(
                    page.locator("#cancelled-recovery-modal").evaluate(
                        "el => el.classList.contains('hidden')"
                    )
                )
                self.assertTrue(
                    page.evaluate(
                        "() => Boolean(document.getElementById('cancelled-recovery-modal')?.contains(document.activeElement))"
                    )
                )
                self.assertEqual(
                    page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                    "timetable",
                )
                self.assertEqual(
                    page.locator("#topbar-left .week-label").inner_text().strip(), initial_week
                )
                self.assertTrue(
                    page.locator("#shortcut-help-modal").evaluate(
                        "el => el.classList.contains('hidden')"
                    )
                )
                self.assertTrue(
                    page.locator("#inspector").evaluate("el => el.classList.contains('hidden')")
                )
                self.assertEqual(len(self.mock_state.pushed_batches), 1)

                # Escape closes modal and restores focus to trigger
                page.keyboard.press("Escape")
                page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
                self.assertTrue(trigger.evaluate("el => el === document.activeElement"))

            # Verify in both week mode and ghost mode
            _assert_shortcuts_blocked(".tt-cancelled-strip button")
            _assert_shortcuts_blocked(
                '.course-block.is-cancelled[data-cancelled-course-id="course-2"]'
            )
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_clock_skew_follow_up_edit_and_undo_use_server_committed_timestamps(
        self,
    ) -> None:
        self.mock_state.clock_skew_ms = 60_000
        self.mock_state.enforce_lww = True
        self.mock_state.promote_user_modified = True
        context, page, errors = self._open_page()
        try:
            # First edit: rename course-2 -> server assigns phone timestamp (+60s) & userModified=True
            page.locator("text=大学物理").first.click()
            page.wait_for_selector("#inspector-course-name")
            page.locator("#inspector-course-name").fill("大学物理·一")
            page.locator("#inspector button[type='submit']").click()
            self._wait_for_push_count(page, 1)

            committed1 = self.mock_state.committed_batches[0][0]
            self.assertTrue(committed1["data"]["userModified"])
            self.assertEqual(page.locator("#toast-root .toast.is-error").count(), 0)

            # Immediate follow-up edit under 60s clock skew succeeds with zero conflicts
            page.evaluate("() => { document.getElementById('toast-root').replaceChildren(); }")
            page.locator("text=大学物理·一").first.click()
            page.wait_for_selector("#inspector-course-name")
            page.locator("#inspector-course-name").fill("大学物理·二")
            page.locator("#inspector button[type='submit']").click()
            self._wait_for_push_count(page, 2)

            edit2_wire = self.mock_state.pushed_batches[1][0]
            self.assertGreater(edit2_wire["updatedAt"], committed1["updatedAt"])
            self.assertTrue(edit2_wire["data"]["userModified"])
            self.assertEqual(page.locator("#toast-root .toast.is-error").count(), 0)

            committed2 = self.mock_state.committed_batches[1][0]

            # Immediate undo under 60s clock skew uses committed2.updatedAt and succeeds
            page.locator("#toast-root .toast .toast-action").click()
            self._wait_for_push_count(page, 3)

            undo_wire = self.mock_state.pushed_batches[2][0]
            self.assertEqual(undo_wire["id"], "course-2")
            self.assertEqual(undo_wire["data"]["name"], "大学物理·一")
            self.assertGreater(undo_wire["updatedAt"], committed2["updatedAt"])
            self.assertEqual(page.locator("#toast-root .toast.is-error").count(), 0)
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_undo_network_error_preserves_undo_entry_for_retry(self) -> None:
        context, page, errors = self._open_page()
        try:
            page.locator("text=大学物理").first.click()
            page.wait_for_selector("#inspector-course-name")
            page.locator("#inspector-course-name").fill("大学物理·断网撤销")
            page.locator("#inspector button[type='submit']").click()
            self._wait_for_push_count(page, 1)

            # Simulate a transient network error on the undo push
            abort_once = {"triggered": False}

            def _abort_push(route) -> None:
                if not abort_once["triggered"]:
                    abort_once["triggered"] = True
                    route.abort("failed")
                else:
                    route.continue_()

            page.route("**/api/v1/sync/push", _abort_push)

            page.locator("#toast-root .toast .toast-action").click()
            page.wait_for_selector("#toast-root .toast.is-error")
            self.assertTrue(abort_once["triggered"])
            self.assertEqual(len(self.mock_state.pushed_batches), 1)

            # Network recovers; pressing Ctrl+Z retries the preserved undo entry and succeeds
            page.unroute("**/api/v1/sync/push", _abort_push)
            page.evaluate("() => { document.getElementById('toast-root').replaceChildren(); }")
            page.keyboard.press("Control+z")
            self._wait_for_push_count(page, 2)

            undo_wire = self.mock_state.pushed_batches[1][0]
            self.assertEqual(undo_wire["id"], "course-2")
            self.assertEqual(undo_wire["data"]["name"], "大学物理")
            self.assertEqual(page.locator("#toast-root .toast.is-error").count(), 0)
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_undo_remote_conflict_refreshes_and_discards_stale_entry(self) -> None:
        context, page, errors = self._open_page()
        try:
            page.locator("text=大学物理").first.click()
            page.wait_for_selector("#inspector-course-name")
            page.locator("#inspector-course-name").fill("大学物理·本地改")
            page.locator("#inspector button[type='submit']").click()
            self._wait_for_push_count(page, 1)

            remote_ts = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000) + 120_000
            remote_course = dict(self.mock_state.records["course-2"])
            remote_data = dict(remote_course["data"])
            remote_data["name"] = "手机端最新课程"
            remote_data["updatedAt"] = remote_ts
            remote_course["data"] = remote_data
            remote_course["updatedAt"] = remote_ts
            self.mock_state.next_push_rejected = [remote_course]

            page.locator("#toast-root .toast .toast-action").click()
            page.wait_for_selector("#toast-root .toast.is-error")
            self._wait_for_push_count(page, 2)
            page.wait_for_selector("text=手机端最新课程")

            # Stale undo entry was discarded, so Ctrl+Z does not trigger another push
            page.keyboard.press("Control+z")
            page.wait_for_timeout(200)
            self.assertEqual(len(self.mock_state.pushed_batches), 2)
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_new_event_create_via_topbar_menu_and_undo(self) -> None:
        context, page, errors = self._open_page()
        try:
            page.locator("#primary-create-menu-btn").click()
            page.wait_for_selector("#create-menu-event-btn")
            page.locator("#create-menu-event-btn").click()

            page.wait_for_selector("#inspector-event-title")
            self.assertEqual(page.locator("#inspector-title").inner_text().strip(), "新建日程")
            page.locator("#inspector-event-title").fill("计算机组成原理讲座")
            page.locator("#inspector button[type='submit']").click()
            self._wait_for_push_count(page, 1)

            created_wire = self.mock_state.pushed_batches[0][0]
            self.assertEqual(created_wire["kind"], "Event")
            self.assertEqual(created_wire["data"]["title"], "计算机组成原理讲座")
            self.assertIsNone(created_wire.get("deletedAt"))

            # Undo soft-deletes the newly created event cleanly
            page.locator("#toast-root .toast .toast-action").click()
            self._wait_for_push_count(page, 2)
            undo_wire = self.mock_state.pushed_batches[1][0]
            self.assertEqual(undo_wire["id"], created_wire["id"])
            self.assertEqual(undo_wire["kind"], "Event")
            self.assertIsNotNone(undo_wire.get("deletedAt"))
            self.assertEqual(errors, [])
        finally:
            context.close()


if __name__ == "__main__":
    unittest.main()
