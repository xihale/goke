#!/usr/bin/env python3
"""Playwright accessibility tests for inspector focus restoration across renders."""

from __future__ import annotations

import datetime
import http.server
import json
import os
import pathlib
import socketserver
import threading
import unittest
from urllib.parse import urlparse

from playwright.sync_api import Page, sync_playwright

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
LANWEB_APP_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "lanweb" / "app"


def _build_mock_sync_payload() -> dict:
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
                    "teacher": "张教授",
                    "room": "教A-201",
                    "dayOfWeek": 1,
                    "startPeriod": 1,
                    "endPeriod": 2,
                    "weeks": [1, 2, 3, 4, 5, 6, 7, 8],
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
                    "tags": [],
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
            {
                "id": "sub-2",
                "kind": "Task",
                "updatedAt": now_ms,
                "data": {
                    "_t": "task",
                    "id": "sub-2",
                    "title": "绘制曲线图",
                    "parentId": "task-1",
                    "done": False,
                    "doneAt": None,
                    "dropped": False,
                    "sortOrder": 2,
                    "source": "MANUAL",
                    "extra": {},
                    "updatedAt": now_ms,
                },
            },
            {
                "id": "sub-3",
                "kind": "Task",
                "updatedAt": now_ms,
                "data": {
                    "_t": "task",
                    "id": "sub-3",
                    "title": "撰写结论",
                    "parentId": "task-1",
                    "done": False,
                    "doneAt": None,
                    "dropped": False,
                    "sortOrder": 3,
                    "source": "MANUAL",
                    "extra": {},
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


class LanWebInspectorFocusTest(unittest.TestCase):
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
        page.wait_for_selector("#topbar-left .week-label")
        return context, page, errors

    def _active_info(self, page: Page) -> dict:
        return page.evaluate(
            """() => {
                const el = document.activeElement;
                return {
                    tag: el ? el.tagName : null,
                    id: el ? el.id : null,
                    focusKey: el && el.dataset ? el.dataset.focusKey || null : null,
                    subtaskId: el && el.dataset ? el.dataset.subtaskId || null : null,
                    subtaskRole: el && el.dataset ? el.dataset.subtaskRole || null : null,
                    inInspector: Boolean(el && document.getElementById('inspector')?.contains(el)),
                };
            }"""
        )

    def test_course_inspector_focus_keys_reschedule_and_delete_zone(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            # Opening a new course inspector focuses the primary name input
            page.click("#primary-create-btn")
            page.wait_for_selector("#inspector:not(.hidden)")
            self.assertEqual(self._active_info(page)["id"], "inspector-course-name")
            page.keyboard.press("Escape")
            page.wait_for_selector("#inspector.hidden", state="attached")

            # Open saved course inspector
            page.click('[data-course-id="course-1"]')
            page.wait_for_selector("#inspector:not(.hidden)")
            self.assertEqual(self._active_info(page)["id"], "inspector-course-name")

            # Schedule kind segmented control keeps focus on activated button
            exam_btn = page.locator('[data-focus-key="inspector-course-kind-EXAM"]')
            exam_btn.focus()
            page.keyboard.press("Enter")
            self.assertEqual(self._active_info(page)["focusKey"], "inspector-course-kind-EXAM")

            # Color dot keeps focus on activated color dot
            color_btn = page.locator('[data-focus-key="inspector-course-color-4"]')
            color_btn.focus()
            page.keyboard.press("Enter")
            self.assertEqual(self._active_info(page)["focusKey"], "inspector-course-color-4")

            # Course reminder checkbox keeps focus on activated reminder
            remind_btn = page.locator('[data-focus-key="inspector-course-remind-30"]')
            remind_btn.focus()
            page.keyboard.press("Space")
            self.assertEqual(self._active_info(page)["focusKey"], "inspector-course-remind-30")

            # Reschedule toggle keeps focus on toggle, and reschedule cancel returns focus to toggle
            reschedule_toggle = page.locator(
                '[data-focus-key="inspector-course-reschedule-toggle"]'
            )
            reschedule_toggle.focus()
            page.keyboard.press("Enter")
            self.assertEqual(
                self._active_info(page)["focusKey"], "inspector-course-reschedule-toggle"
            )

            reschedule_cancel = page.locator(
                '[data-focus-key="inspector-course-reschedule-cancel"]'
            )
            reschedule_cancel.wait_for()
            reschedule_cancel.focus()
            page.keyboard.press("Enter")
            self.assertEqual(
                self._active_info(page)["focusKey"], "inspector-course-reschedule-toggle"
            )

            # Footer delete trigger -> cancel button -> delete trigger
            delete_trigger = page.locator(
                '#inspector-footer [data-focus-key="inspector-delete-trigger"]'
            )
            delete_trigger.focus()
            page.keyboard.press("Enter")
            self.assertEqual(self._active_info(page)["focusKey"], "inspector-delete-cancel")

            if os.environ.get("CAPTURE_SHOTS"):
                page.screenshot(path="/tmp/inspector_course_delete_focus.png")

            page.keyboard.press("Enter")
            self.assertEqual(self._active_info(page)["focusKey"], "inspector-delete-trigger")

            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_task_inspector_priority_reminders_subtasks_and_delete_zone(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            page.click('#nav-list .nav-item[data-view="tasks"]')
            task_item = (
                page.locator("#main-stage", has_text="完成实验报告")
                .get_by_text("完成实验报告")
                .first
            )
            task_item.wait_for()

            # Opening a new task inspector focuses the primary title input
            page.click("#primary-create-btn")
            page.wait_for_selector("#inspector:not(.hidden)")
            self.assertEqual(self._active_info(page)["id"], "inspector-task-title")
            page.keyboard.press("Escape")
            page.wait_for_selector("#inspector.hidden", state="attached")

            # Open saved task inspector with 3 subtasks
            task_item.click()
            page.wait_for_selector("#inspector:not(.hidden)")
            self.assertEqual(self._active_info(page)["id"], "inspector-task-title")

            # Task priority segmented control keeps focus
            priority_btn = page.locator('[data-focus-key="inspector-task-priority-3"]')
            priority_btn.focus()
            page.keyboard.press("Enter")
            self.assertEqual(self._active_info(page)["focusKey"], "inspector-task-priority-3")

            # Task reminder checkbox keeps focus
            remind_btn = page.locator('[data-focus-key="inspector-task-remind-30"]')
            remind_btn.focus()
            page.keyboard.press("Space")
            self.assertEqual(self._active_info(page)["focusKey"], "inspector-task-remind-30")

            # Toggle subtask completion keeps focus on that subtask checkbox
            sub2_toggle = page.locator('[data-focus-key="inspector-subtask-sub-2-toggle"]')
            sub2_toggle.focus()
            page.keyboard.press("Enter")
            page.wait_for_selector('[data-focus-key="inspector-subtask-sub-2-toggle"].is-checked')
            info = self._active_info(page)
            self.assertEqual(info["subtaskId"], "sub-2")
            self.assertEqual(info["subtaskRole"], "toggle")

            if os.environ.get("CAPTURE_SHOTS"):
                page.screenshot(path="/tmp/inspector_task_subtask_focus.png")

            # Delete middle subtask (sub-2) -> focus moves to next subtask delete button (sub-3)
            sub2_delete = page.locator('[data-focus-key="inspector-subtask-sub-2-delete"]')
            sub2_delete.focus()
            page.keyboard.press("Enter")
            page.wait_for_function(
                "() => document.querySelectorAll('#inspector-subtask-list .subtask-row').length === 2"
            )
            info = self._active_info(page)
            self.assertEqual(info["subtaskId"], "sub-3")
            self.assertEqual(info["subtaskRole"], "delete")

            # Delete last subtask (sub-3) -> focus moves to previous subtask delete button (sub-1)
            page.keyboard.press("Enter")
            page.wait_for_function(
                "() => document.querySelectorAll('#inspector-subtask-list .subtask-row').length === 1"
            )
            info = self._active_info(page)
            self.assertEqual(info["subtaskId"], "sub-1")
            self.assertEqual(info["subtaskRole"], "delete")

            # Delete final remaining subtask (sub-1) -> focus moves to #inspector-task-subtask-input
            page.keyboard.press("Enter")
            page.wait_for_function(
                "() => document.querySelectorAll('#inspector-subtask-list .subtask-row').length === 0"
            )
            self.assertEqual(self._active_info(page)["id"], "inspector-task-subtask-input")

            # Footer delete trigger -> cancel -> delete trigger
            delete_trigger = page.locator(
                '#inspector-footer [data-focus-key="inspector-delete-trigger"]'
            )
            delete_trigger.focus()
            page.keyboard.press("Enter")
            self.assertEqual(self._active_info(page)["focusKey"], "inspector-delete-cancel")
            page.keyboard.press("Enter")
            self.assertEqual(self._active_info(page)["focusKey"], "inspector-delete-trigger")

            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_draft_task_subtask_toggle_and_delete_focus(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            page.click('#nav-list .nav-item[data-view="tasks"]')
            page.wait_for_selector("#primary-create-btn")
            page.click("#primary-create-btn")
            page.wait_for_selector("#inspector-task-subtask-input")

            # Add two draft subtasks
            sub_input = page.locator("#inspector-task-subtask-input")
            sub_input.fill("草稿子任务 A")
            page.keyboard.press("Enter")
            sub_input.fill("草稿子任务 B")
            page.keyboard.press("Enter")
            page.wait_for_function(
                "() => document.querySelectorAll('#inspector-subtask-list .subtask-row').length === 2"
            )

            row_ids = page.evaluate(
                "() => Array.from(document.querySelectorAll('#inspector-subtask-list .subtask-row')).map(r => r.dataset.subtaskId)"
            )
            self.assertEqual(len(row_ids), 2)

            # Toggle first draft subtask
            page.locator(f'[data-focus-key="inspector-subtask-{row_ids[0]}-toggle"]').focus()
            page.keyboard.press("Enter")
            info = self._active_info(page)
            self.assertEqual(info["subtaskId"], row_ids[0])
            self.assertEqual(info["subtaskRole"], "toggle")

            # Delete first draft subtask -> focus moves to second draft subtask delete button
            page.locator(f'[data-focus-key="inspector-subtask-{row_ids[0]}-delete"]').focus()
            page.keyboard.press("Enter")
            info = self._active_info(page)
            self.assertEqual(info["subtaskId"], row_ids[1])
            self.assertEqual(info["subtaskRole"], "delete")

            # Delete remaining draft subtask -> focus moves to #inspector-task-subtask-input
            page.keyboard.press("Enter")
            self.assertEqual(self._active_info(page)["id"], "inspector-task-subtask-input")
            self.assertEqual(errors, [])
        finally:
            context.close()


class _CancelledModalStatefulState:
    def __init__(self) -> None:
        self.lock = threading.Lock()
        self.cursor = 1
        self.next_push_status: int | None = None
        self.records: dict[str, dict] = {}
        self.reset()

    def reset(self) -> None:
        today = datetime.date.today()
        week1_monday = (today - datetime.timedelta(days=today.weekday() + 14)).isoformat()
        now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)
        with self.lock:
            self.cursor = 1
            self.next_push_status = None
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
                        "teacher": "张教授",
                        "room": "教A-201",
                        "dayOfWeek": 1,
                        "startPeriod": 1,
                        "endPeriod": 2,
                        "weeks": list(range(1, 21)),
                        "colorIndex": 1,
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
                        "teacher": "李教授",
                        "room": "教B-102",
                        "dayOfWeek": 2,
                        "startPeriod": 3,
                        "endPeriod": 4,
                        "weeks": list(range(1, 21)),
                        "colorIndex": 2,
                        "kind": "NORMAL",
                        "remindMinutesList": [],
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
                return status, {"message": "会话已过期"}
            self.cursor += 1
            for rec in records:
                rec_id = rec.get("id")
                if not rec_id:
                    continue
                deleted = (
                    rec.get("deletedAt") is not None
                    or (rec.get("data") or {}).get("deletedAt") is not None
                )
                if deleted:
                    self.records.pop(rec_id, None)
                else:
                    self.records[rec_id] = rec
            return 200, {"cursor": self.cursor}


def _make_cancelled_modal_handler(mock_state: _CancelledModalStatefulState):
    class _CancelledModalMockHandler(_LanWebMockHandler):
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

    return _CancelledModalMockHandler


class LanWebCancelledRecoveryModalFocusTest(unittest.TestCase):
    mock_state: _CancelledModalStatefulState
    server: _ReusableTCPServer
    server_thread: threading.Thread
    base_url: str
    pw_ctx = None
    browser = None

    @classmethod
    def setUpClass(cls) -> None:
        cls.mock_state = _CancelledModalStatefulState()
        cls.server = _ReusableTCPServer(
            ("127.0.0.1", 0), _make_cancelled_modal_handler(cls.mock_state)
        )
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

    def _open_authenticated_page(self) -> tuple:
        context = self.browser.new_context(viewport={"width": 1280, "height": 900})
        context.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page = context.new_page()
        errors: list[str] = []
        page.on("pageerror", lambda exc: errors.append(str(exc)))
        page.goto(self.base_url, wait_until="networkidle")
        page.wait_for_selector("#app-shell:not(.hidden)")
        page.wait_for_selector(".tt-cancelled-strip button")
        return context, page, errors

    def _modal_focus_state(self, page: Page) -> dict:
        return page.evaluate(
            """() => {
                const active = document.activeElement;
                const modal = document.getElementById('cancelled-recovery-modal');
                const shell = document.getElementById('app-shell');
                const gate = document.getElementById('gate-view');
                return {
                    modalHidden: Boolean(!modal || modal.classList.contains('hidden')),
                    inModal: Boolean(modal && active && modal.contains(active)),
                    activeId: active ? active.id || null : null,
                    activeText: active ? (active.textContent || '').trim() : null,
                    activeAriaLabel: active ? active.getAttribute('aria-label') : null,
                    overlayInitial: Boolean(active && active.dataset && active.dataset.overlayInitial === 'true'),
                    courseId: active && active.dataset ? active.dataset.courseId || null : null,
                    cancelledCourseId: active && active.dataset ? active.dataset.cancelledCourseId || null : null,
                    day: active && active.dataset ? active.dataset.day || null : null,
                    start: active && active.dataset ? active.dataset.start || null : null,
                    isStripBtn: Boolean(active && active.closest && active.closest('.tt-cancelled-strip')),
                    shellInert: Boolean(shell && (shell.inert || shell.hasAttribute('inert'))),
                    gateInert: Boolean(gate && (gate.inert || gate.hasAttribute('inert'))),
                };
            }"""
        )

    def test_week_modal_focus_trap_rerender_handoff_and_restore(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            # Open week modal from .tt-cancelled-strip button via keyboard
            strip_btn = page.locator(".tt-cancelled-strip button")
            strip_btn.focus()
            page.keyboard.press("Enter")
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")

            st = self._modal_focus_state(page)
            self.assertFalse(st["modalHidden"])
            self.assertTrue(st["inModal"])
            self.assertTrue(st["overlayInitial"])
            self.assertEqual(st["activeText"], "恢复上课")
            self.assertTrue(st["shellInert"])
            self.assertTrue(st["gateInert"])

            if os.environ.get("CAPTURE_SHOTS"):
                page.screenshot(path="/tmp/cancelled_modal_week_focus.png")

            # Tab on last focusable button wraps to first focusable control (close button),
            # and Shift+Tab on first wraps back to last
            modal_buttons = page.locator("#cancelled-recovery-modal button:not([disabled])")
            btn_count = modal_buttons.count()
            self.assertGreaterEqual(btn_count, 5)
            modal_buttons.last.focus()
            page.keyboard.press("Tab")
            st = self._modal_focus_state(page)
            self.assertTrue(st["inModal"])
            self.assertEqual(st["activeAriaLabel"], "关闭停课列表")

            page.keyboard.press("Shift+Tab")
            st = self._modal_focus_state(page)
            self.assertTrue(st["inModal"])
            self.assertEqual(st["activeText"], "课程详情")

            # Escape closes modal, clears inert, and restores focus to .tt-cancelled-strip button
            page.keyboard.press("Escape")
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            st = self._modal_focus_state(page)
            self.assertTrue(st["modalHidden"])
            self.assertFalse(st["shellInert"])
            self.assertFalse(st["gateInert"])
            self.assertTrue(st["isStripBtn"])

            # Close button dismisses modal and restores focus to .tt-cancelled-strip button
            page.keyboard.press("Enter")
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            page.locator('#cancelled-recovery-modal button[aria-label="关闭停课列表"]').click()
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            st = self._modal_focus_state(page)
            self.assertFalse(st["shellInert"])
            self.assertFalse(st["gateInert"])
            self.assertTrue(st["isStripBtn"])

            # Backdrop click dismisses modal and restores focus to .tt-cancelled-strip button
            page.keyboard.press("Enter")
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            page.locator("#cancelled-recovery-modal").click(position={"x": 8, "y": 8})
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            st = self._modal_focus_state(page)
            self.assertFalse(st["shellInert"])
            self.assertFalse(st["gateInert"])
            self.assertTrue(st["isStripBtn"])

            # Handoff to #inspector via "课程详情" closes modal without fighting #inspector for focus
            page.keyboard.press("Enter")
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            page.locator('#cancelled-recovery-modal button:has-text("课程详情")').first.click()
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            page.wait_for_selector("#inspector:not(.hidden)")
            st = self._modal_focus_state(page)
            self.assertFalse(st["shellInert"])
            self.assertFalse(st["gateInert"])
            self.assertEqual(st["activeId"], "inspector-course-name")
            page.keyboard.press("Escape")
            page.locator("#inspector").wait_for(state="hidden")

            # Restoring 1 of 2 cancelled courses re-renders modal and keeps focus inside modal
            page.locator(".tt-cancelled-strip button").focus()
            page.keyboard.press("Enter")
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            page.locator('#cancelled-recovery-modal button:has-text("恢复上课")').first.click()
            page.wait_for_function(
                "() => document.querySelectorAll('#cancelled-recovery-modal .cancelled-modal-item').length === 1"
            )
            st = self._modal_focus_state(page)
            self.assertFalse(st["modalHidden"])
            self.assertTrue(st["inModal"])
            self.assertTrue(st["overlayInitial"])
            self.assertTrue(st["shellInert"])
            self.assertTrue(st["gateInert"])

            # Restoring the final cancelled course auto-closes modal and falls back to #main-stage
            page.locator('#cancelled-recovery-modal button:has-text("恢复上课")').first.click()
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            st = self._modal_focus_state(page)
            self.assertTrue(st["modalHidden"])
            self.assertFalse(st["shellInert"])
            self.assertFalse(st["gateInert"])
            self.assertEqual(st["activeId"], "main-stage")
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_ghost_modal_focus_trap_restore_handoff_and_session_expiry(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            # Open ghost modal from .course-block.is-cancelled via keyboard
            ghost_btn = page.locator(
                '.course-block.is-cancelled[data-cancelled-course-id="course-1"]'
            )
            ghost_btn.wait_for()
            ghost_btn.focus()
            page.keyboard.press("Enter")
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")

            st = self._modal_focus_state(page)
            self.assertFalse(st["modalHidden"])
            self.assertTrue(st["inModal"])
            self.assertTrue(st["overlayInitial"])
            self.assertEqual(st["activeText"], "恢复上课")
            self.assertTrue(st["shellInert"])
            self.assertTrue(st["gateInert"])

            if os.environ.get("CAPTURE_SHOTS"):
                page.screenshot(path="/tmp/cancelled_modal_ghost_focus.png")

            # Tab wraps from last button ("在此节次新建") to first (close button) and Shift+Tab wraps back
            modal_buttons = page.locator("#cancelled-recovery-modal button:not([disabled])")
            self.assertEqual(modal_buttons.count(), 4)
            modal_buttons.last.focus()
            page.keyboard.press("Tab")
            st = self._modal_focus_state(page)
            self.assertTrue(st["inModal"])
            self.assertEqual(st["activeAriaLabel"], "关闭恢复弹窗")

            page.keyboard.press("Shift+Tab")
            st = self._modal_focus_state(page)
            self.assertTrue(st["inModal"])
            self.assertEqual(st["activeText"], "在此节次新建")

            # Escape closes modal, clears inert, and restores focus to ghost card
            page.keyboard.press("Escape")
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            st = self._modal_focus_state(page)
            self.assertFalse(st["shellInert"])
            self.assertFalse(st["gateInert"])
            self.assertEqual(st["cancelledCourseId"], "course-1")

            # Handoff to #inspector via "在此节次新建"
            page.keyboard.press("Enter")
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            page.locator('#cancelled-recovery-modal button:has-text("在此节次新建")').click()
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            page.wait_for_selector("#inspector:not(.hidden)")
            st = self._modal_focus_state(page)
            self.assertFalse(st["shellInert"])
            self.assertFalse(st["gateInert"])
            self.assertEqual(st["activeId"], "inspector-course-name")
            page.keyboard.press("Escape")
            page.locator("#inspector").wait_for(state="hidden")

            # Restore course in ghost mode -> auto-close and focus restored [data-course-id] block
            ghost_btn = page.locator(
                '.course-block.is-cancelled[data-cancelled-course-id="course-1"]'
            )
            ghost_btn.focus()
            page.keyboard.press("Enter")
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            page.locator('#cancelled-recovery-modal button:has-text("恢复上课")').click()
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            st = self._modal_focus_state(page)
            self.assertFalse(st["shellInert"])
            self.assertFalse(st["gateInert"])
            self.assertEqual(st["courseId"], "course-1")
            self.assertEqual(st["day"], "1")
            self.assertEqual(st["start"], "1")

            # Session expiry (401) while modal is open closes modal, clears inert on #gate-view, and focuses #pin-0
            ghost2 = page.locator('.course-block.is-cancelled[data-cancelled-course-id="course-2"]')
            ghost2.focus()
            page.keyboard.press("Enter")
            page.wait_for_selector("#cancelled-recovery-modal:not(.hidden)")
            self.mock_state.next_push_status = 401
            page.locator('#cancelled-recovery-modal button:has-text("恢复上课")').click()
            page.wait_for_selector("#gate-view:not(.hidden)")
            page.locator("#cancelled-recovery-modal").wait_for(state="hidden")
            st = self._modal_focus_state(page)
            self.assertTrue(st["modalHidden"])
            self.assertFalse(st["shellInert"])
            self.assertFalse(st["gateInert"])
            self.assertEqual(st["activeId"], "pin-0")
            self.assertEqual(errors, [])
        finally:
            context.close()


if __name__ == "__main__":
    unittest.main()
