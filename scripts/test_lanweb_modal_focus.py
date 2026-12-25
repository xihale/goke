#!/usr/bin/env python3
"""Playwright tests for unified LAN Web modal focus, shortcut guards, and modal card styles."""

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


class _CancelledModalState:
    def __init__(self) -> None:
        self.reset()

    def reset(self) -> None:
        # Start semester 14 days ago on Monday so currentWeek initializes to week 3.
        today = datetime.date.today()
        week1_monday = (today - datetime.timedelta(days=today.weekday() + 14)).isoformat()
        now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)
        self.cursor = 1
        self.pushed_batches: list[list[dict]] = []
        self.records: dict[str, dict] = {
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
                    "teacher": "张教授",
                    "room": "教A-201",
                    "dayOfWeek": 1,
                    "startPeriod": 1,
                    "endPeriod": 2,
                    "weeks": list(range(1, 17)),
                    "colorIndex": 1,
                    "kind": "NORMAL",
                    "source": "MANUAL",
                    "updatedAt": now_ms,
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
                    "teacher": "李教授",
                    "room": "实验楼-302",
                    "dayOfWeek": 2,
                    "startPeriod": 3,
                    "endPeriod": 4,
                    "weeks": list(range(1, 17)),
                    "colorIndex": 2,
                    "kind": "NORMAL",
                    "source": "MANUAL",
                    "updatedAt": now_ms,
                },
            },
            "course-3": {
                "id": "course-3",
                "kind": "Course",
                "updatedAt": now_ms,
                "data": {
                    "_t": "course",
                    "id": "course-3",
                    "semesterId": "sem-1",
                    "name": "线性代数",
                    "teacher": "王教授",
                    "room": "教B-105",
                    "dayOfWeek": 3,
                    "startPeriod": 1,
                    "endPeriod": 2,
                    "weeks": list(range(1, 17)),
                    "colorIndex": 3,
                    "kind": "NORMAL",
                    "source": "MANUAL",
                    "updatedAt": now_ms,
                },
            },
            "ex-cancel-1": {
                "id": "ex-cancel-1",
                "kind": "CourseException",
                "updatedAt": now_ms,
                "data": {
                    "_t": "courseException",
                    "id": "ex-cancel-1",
                    "courseId": "course-1",
                    "week": 3,
                    "type": "CANCEL",
                    "updatedAt": now_ms,
                },
            },
            "ex-cancel-2": {
                "id": "ex-cancel-2",
                "kind": "CourseException",
                "updatedAt": now_ms,
                "data": {
                    "_t": "courseException",
                    "id": "ex-cancel-2",
                    "courseId": "course-2",
                    "week": 3,
                    "type": "CANCEL",
                    "updatedAt": now_ms,
                },
            },
        }

    def pull_payload(self) -> dict:
        return {
            "cursor": self.cursor,
            "more": False,
            "records": list(self.records.values()),
            "parcelHighlights": {},
            "workStudy": {"hourlyWage": 25, "onePeriodOneHour": False},
        }

    def handle_push(self, records: list[dict]) -> dict:
        self.pushed_batches.append(records)
        self.cursor += 1
        for rec in records:
            rec_id = rec["id"]
            if rec.get("deletedAt") is not None:
                self.records.pop(rec_id, None)
            else:
                self.records[rec_id] = rec
        return {"cursor": self.cursor}


def _make_handler(mock_state: _CancelledModalState):
    class _Handler(http.server.BaseHTTPRequestHandler):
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
            elif path == "/favicon.ico":
                self.send_response(204)
                self.end_headers()
            elif path == "/api/v1/mode":
                self._send_json({"mode": "lan", "version": "test"})
            elif path == "/api/v1/me":
                self._send_json({"username": "TestUser"})
            elif path == "/api/v1/sync/pull":
                self._send_json(mock_state.pull_payload())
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
            raw_body = self.rfile.read(length) if length else b""
            if path == "/api/v1/sync/push":
                body = json.loads(raw_body.decode("utf-8")) if raw_body else {}
                self._send_json(mock_state.handle_push(body.get("records", [])))
            elif path == "/api/v1/login":
                self._send_json({"token": "test-token", "user": {"username": "TestUser"}})
            elif path == "/api/v1/logout":
                self._send_json({"ok": True})
            else:
                self.send_error(404)

    return _Handler


class _ReusableTCPServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True


class LanWebModalFocusTest(unittest.TestCase):
    mock_state: _CancelledModalState
    server: _ReusableTCPServer
    server_thread: threading.Thread
    base_url: str
    pw_ctx = None
    browser = None

    @classmethod
    def setUpClass(cls) -> None:
        cls.mock_state = _CancelledModalState()
        cls.server = _ReusableTCPServer(("127.0.0.1", 0), _make_handler(cls.mock_state))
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

    def _open_page(self, width: int = 1280, height: int = 900) -> tuple:
        context = self.browser.new_context(viewport={"width": width, "height": height})
        context.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page = context.new_page()
        errors: list[str] = []
        page.on("pageerror", lambda exc: errors.append(str(exc)))
        page.goto(self.base_url, wait_until="networkidle")
        page.wait_for_selector("#app-shell:not(.hidden)")
        page.wait_for_selector("#topbar-left .week-label")
        return context, page, errors

    def _inert_state(self, page: Page) -> dict:
        return page.evaluate(
            """() => ({
                appShell: Boolean(document.getElementById('app-shell')?.hasAttribute('inert')),
                gateView: Boolean(document.getElementById('gate-view')?.hasAttribute('inert')),
                mainStage: Boolean(document.getElementById('main-stage')?.hasAttribute('inert')),
            })"""
        )

    def _focus_in_modal(self, page: Page, modal_id: str) -> dict:
        return page.evaluate(
            """(id) => {
                const modal = document.getElementById(id);
                const el = document.activeElement;
                return {
                    inside: Boolean(modal && el && modal.contains(el)),
                    isInitial: Boolean(el && el.dataset && el.dataset.overlayInitial === 'true'),
                    ariaLabel: el ? el.getAttribute('aria-label') : null,
                    text: el ? (el.textContent || '').trim() : null,
                    id: el ? el.id : null,
                };
            }""",
            modal_id,
        )

    def _current_week_text(self, page: Page) -> str:
        return page.locator("#topbar-left .week-label").inner_text().strip()

    def test_cancelled_week_modal_focus_trap_inert_and_restore(self) -> None:
        context, page, errors = self._open_page()
        try:
            trigger = page.locator(".tt-cancelled-strip button")
            trigger.focus()
            page.keyboard.press("Enter")

            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            inert = self._inert_state(page)
            self.assertTrue(inert["appShell"])
            self.assertTrue(inert["gateView"])

            # Initial focus lands on the explicit initial focus marker
            initial = self._focus_in_modal(page, "cancelled-recovery-modal")
            self.assertTrue(initial["inside"])
            self.assertTrue(initial["isInitial"])

            # Shift+Tab from first control wraps to last control inside the modal
            page.locator('#cancelled-recovery-modal button[aria-label="关闭停课列表"]').focus()
            page.keyboard.press("Shift+Tab")
            after_shift_tab = self._focus_in_modal(page, "cancelled-recovery-modal")
            self.assertTrue(after_shift_tab["inside"])
            self.assertEqual(after_shift_tab["text"], "课程详情")

            # Tab from last control wraps back to first control inside the modal
            page.keyboard.press("Tab")
            after_wrap = self._focus_in_modal(page, "cancelled-recovery-modal")
            self.assertTrue(after_wrap["inside"])
            self.assertTrue(
                page.evaluate(
                    "() => document.activeElement?.getAttribute('aria-label') === '关闭停课列表'"
                )
            )

            # Escape closes modal, removes inert, and restores focus to trigger
            page.keyboard.press("Escape")
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            inert_after = self._inert_state(page)
            self.assertFalse(inert_after["appShell"])
            self.assertFalse(inert_after["gateView"])
            self.assertTrue(trigger.evaluate("el => el === document.activeElement"))

            # Close button also removes inert and restores focus to trigger
            trigger.click()
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            page.locator('#cancelled-recovery-modal button[aria-label="关闭停课列表"]').click()
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            self.assertFalse(self._inert_state(page)["appShell"])
            self.assertTrue(trigger.evaluate("el => el === document.activeElement"))

            # Backdrop click also removes inert and restores focus to trigger
            trigger.click()
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            page.mouse.click(10, 10)
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            self.assertFalse(self._inert_state(page)["appShell"])
            self.assertTrue(trigger.evaluate("el => el === document.activeElement"))
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_cancelled_ghost_modal_focus_and_inspector_handoff(self) -> None:
        context, page, errors = self._open_page()
        try:
            ghost = page.locator('[data-cancelled-course-id="course-1"]')
            ghost.focus()
            page.keyboard.press("Enter")

            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            inert = self._inert_state(page)
            self.assertTrue(inert["appShell"])
            self.assertTrue(inert["gateView"])

            initial = self._focus_in_modal(page, "cancelled-recovery-modal")
            self.assertTrue(initial["inside"])
            self.assertTrue(initial["isInitial"])

            # Tab stays trapped inside ghost modal
            page.locator('#cancelled-recovery-modal button[aria-label="关闭恢复弹窗"]').focus()
            page.keyboard.press("Shift+Tab")
            wrapped = self._focus_in_modal(page, "cancelled-recovery-modal")
            self.assertTrue(wrapped["inside"])
            self.assertEqual(wrapped["text"], "在此节次新建")

            # Escape restores focus to the ghost block trigger
            page.keyboard.press("Escape")
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            self.assertFalse(self._inert_state(page)["appShell"])
            self.assertTrue(ghost.evaluate("el => el === document.activeElement"))

            # Switching to course inspector clears inert and focuses #inspector
            ghost.click()
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            page.locator("#cancelled-recovery-modal button", has_text="课程详情").click()
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            page.wait_for_selector("#inspector:not(.hidden)")
            self.assertFalse(self._inert_state(page)["appShell"])
            self.assertFalse(self._inert_state(page)["gateView"])
            self.assertEqual(
                page.evaluate("() => document.activeElement?.id"),
                "inspector-course-name",
            )

            # Re-opening ghost modal while same course is already in inspector and clicking
            # "课程详情" still hands focus cleanly to #inspector without leaving inert
            ghost.click()
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            page.locator("#cancelled-recovery-modal button", has_text="课程详情").click()
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            self.assertFalse(self._inert_state(page)["appShell"])
            self.assertTrue(
                page.evaluate(
                    "() => Boolean(document.getElementById('inspector')?.contains(document.activeElement))"
                )
            )
            page.keyboard.press("Escape")
            page.locator("#inspector").wait_for(state="hidden")

            # "在此节次新建" also hands focus cleanly to #inspector
            ghost.click()
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            page.locator("#cancelled-recovery-modal button", has_text="在此节次新建").click()
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            page.wait_for_selector("#inspector:not(.hidden)")
            self.assertFalse(self._inert_state(page)["appShell"])
            self.assertEqual(
                page.evaluate("() => document.activeElement?.id"),
                "inspector-course-name",
            )
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_mobile_cancelled_modal_to_inspector_handoff_keeps_app_shell_interactive(self) -> None:
        context, page, errors = self._open_page(width=390, height=844)
        try:
            page.locator(".tt-cancelled-strip button").click()
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            self.assertTrue(self._inert_state(page)["appShell"])

            page.locator("#cancelled-recovery-modal button", has_text="课程详情").first.click()
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            page.wait_for_selector("#inspector:not(.hidden)")

            inert = self._inert_state(page)
            self.assertFalse(inert["appShell"])
            self.assertFalse(inert["gateView"])
            self.assertTrue(inert["mainStage"])
            self.assertEqual(page.locator("#inspector").get_attribute("aria-modal"), "true")
            self.assertTrue(
                page.evaluate(
                    "() => Boolean(document.getElementById('inspector')?.contains(document.activeElement))"
                )
            )

            # Move focus to a non-editable control inside the mobile inspector modal so
            # we verify the modal shortcut guard (not the editable-element guard) blocks shortcuts.
            page.locator("#inspector-close-btn").focus()
            initial_week = self._current_week_text(page)
            for key in ("1", "2", "3", "4", "5", "?", "n", "/", "[", "]"):
                page.keyboard.press(key)
            self.assertEqual(self._current_week_text(page), initial_week)
            self.assertTrue(
                page.locator("#shortcut-help-modal").evaluate(
                    "el => el.classList.contains('hidden')"
                )
            )
            page.keyboard.press("Escape")
            page.locator("#inspector").wait_for(state="hidden")
            self.assertFalse(self._inert_state(page)["mainStage"])
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_global_shortcuts_blocked_while_modals_open(self) -> None:
        context, page, errors = self._open_page()
        try:
            # Create an undoable edit so Ctrl+Z would trigger a push if not blocked
            page.locator("text=线性代数").first.click()
            page.wait_for_selector("#inspector-course-name")
            page.locator("#inspector-course-name").fill("线性代数（修订）")
            page.locator("#inspector button[type='submit']").click()
            page.wait_for_timeout(150)
            self.assertEqual(len(self.mock_state.pushed_batches), 1)
            page.keyboard.press("Escape")
            page.locator("#inspector").wait_for(state="hidden")

            initial_week = self._current_week_text(page)

            # 1. While #cancelled-recovery-modal is open, all background shortcuts are blocked
            page.locator(".tt-cancelled-strip button").click()
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            for key in ("Control+z", "1", "2", "3", "4", "5", "?", "n", "/", "[", "]"):
                page.keyboard.press(key)
            page.wait_for_timeout(100)
            self.assertEqual(len(self.mock_state.pushed_batches), 1)
            self.assertEqual(self._current_week_text(page), initial_week)
            self.assertEqual(
                page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                "timetable",
            )
            self.assertTrue(
                page.locator("#inspector").evaluate("el => el.classList.contains('hidden')")
            )
            self.assertTrue(
                page.locator("#shortcut-help-modal").evaluate(
                    "el => el.classList.contains('hidden')"
                )
            )
            page.keyboard.press("Escape")
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")

            # 2. While #shortcut-help-modal is open, background shortcuts are blocked,
            #    but '?' toggles the shortcut help dialog closed
            page.keyboard.press("?")
            page.wait_for_selector("#shortcut-help-modal:not(.hidden)")
            self.assertTrue(self._inert_state(page)["appShell"])
            for key in ("Control+z", "1", "2", "3", "4", "5", "n", "/", "[", "]"):
                page.keyboard.press(key)
            page.wait_for_timeout(100)
            self.assertEqual(len(self.mock_state.pushed_batches), 1)
            self.assertEqual(self._current_week_text(page), initial_week)
            self.assertEqual(
                page.locator("#nav-list .nav-item.is-active").get_attribute("data-view"),
                "timetable",
            )
            self.assertTrue(
                page.locator("#inspector").evaluate("el => el.classList.contains('hidden')")
            )
            self.assertFalse(
                page.locator("#shortcut-help-modal").evaluate(
                    "el => el.classList.contains('hidden')"
                )
            )

            # Pressing '?' toggles #shortcut-help-modal closed
            page.keyboard.press("?")
            page.locator("#shortcut-help-modal").wait_for(state="hidden")
            self.assertFalse(self._inert_state(page)["appShell"])

            # 3. Desktop non-modal inspector still permits week shortcuts
            page.locator("text=线性代数（修订）").first.click()
            page.wait_for_selector("#inspector:not(.hidden)")
            page.locator("#topbar-left .week-label-btn").focus()
            page.keyboard.press("]")
            self.assertNotEqual(self._current_week_text(page), initial_week)
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_cancelled_modal_typography_elevation_and_zero_stroke_items(self) -> None:
        context, page, errors = self._open_page()
        try:
            # Capture reference elevation from .shortcut-modal
            page.keyboard.press("?")
            page.wait_for_selector("#shortcut-help-modal:not(.hidden)")
            shortcut_styles = page.evaluate(
                """() => {
                    const modal = document.querySelector('.shortcut-modal');
                    const cs = getComputedStyle(modal);
                    return {
                        boxShadow: cs.boxShadow,
                        borderTopWidth: cs.borderTopWidth,
                        borderTopStyle: cs.borderTopStyle,
                    };
                }"""
            )
            page.keyboard.press("Escape")
            page.locator("#shortcut-help-modal").wait_for(state="hidden")

            # Open cancelled week modal and verify styles
            page.locator(".tt-cancelled-strip button").click()
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")

            cancelled_styles = page.evaluate(
                """() => {
                    const modal = document.querySelector('.cancelled-modal');
                    const mcs = getComputedStyle(modal);
                    const items = Array.from(document.querySelectorAll('.cancelled-modal-item')).map((item) => {
                        const ics = getComputedStyle(item);
                        const titleEl = item.querySelector('.course-block-top > span');
                        const tcs = titleEl ? getComputedStyle(titleEl) : null;
                        return {
                            borderTopWidth: ics.borderTopWidth,
                            borderTopStyle: ics.borderTopStyle,
                            titleClass: titleEl ? titleEl.className : '',
                            titleFontSize: tcs ? tcs.fontSize : null,
                            titleFontWeight: tcs ? tcs.fontWeight : null,
                        };
                    });
                    return {
                        boxShadow: mcs.boxShadow,
                        borderTopWidth: mcs.borderTopWidth,
                        borderTopStyle: mcs.borderTopStyle,
                        undefinedTitleSmCount: document.querySelectorAll('#cancelled-recovery-modal .title-sm').length,
                        items,
                    };
                }"""
            )

            self.assertEqual(cancelled_styles["undefinedTitleSmCount"], 0)
            self.assertEqual(cancelled_styles["boxShadow"], shortcut_styles["boxShadow"])
            self.assertEqual(cancelled_styles["borderTopStyle"], shortcut_styles["borderTopStyle"])
            self.assertEqual(len(cancelled_styles["items"]), 2)
            for item in cancelled_styles["items"]:
                self.assertEqual(item["titleClass"], "label-lg")
                self.assertEqual(item["titleFontSize"], "14px")
                self.assertEqual(item["titleFontWeight"], "500")
                self.assertEqual(item["borderTopWidth"], "0px")
                self.assertEqual(item["borderTopStyle"], "none")
            self.assertEqual(errors, [])
        finally:
            context.close()


if __name__ == "__main__":
    unittest.main()
