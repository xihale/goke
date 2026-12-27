#!/usr/bin/env python3
"""Playwright E2E tests for LAN Web 2x2 Eisenhower Matrix view."""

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


def _build_initial_records() -> list[dict]:
    today = datetime.date.today()
    yesterday = (today - datetime.timedelta(days=1)).isoformat()
    today_iso = today.isoformat()
    tomorrow = (today + datetime.timedelta(days=1)).isoformat()
    next_week = (today + datetime.timedelta(days=7)).isoformat()
    now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)

    return [
        {
            "id": "list-study",
            "kind": "TaskList",
            "updatedAt": now_ms,
            "data": {
                "_t": "taskList",
                "id": "list-study",
                "name": "学习",
                "colorIndex": 0,
                "sort": 0,
            },
        },
        {
            "id": "list-life",
            "kind": "TaskList",
            "updatedAt": now_ms,
            "data": {
                "_t": "taskList",
                "id": "list-life",
                "name": "生活",
                "colorIndex": 1,
                "sort": 1,
            },
        },
        {
            "id": "task-q1-overdue",
            "kind": "Task",
            "updatedAt": now_ms - 5000,
            "data": {
                "_t": "task",
                "id": "task-q1-overdue",
                "title": "提交高数期中作业",
                "listId": "list-study",
                "priority": 3,
                "important": True,
                "due": f"{yesterday}T23:59",
                "dueHasTime": False,
                "done": False,
                "dropped": False,
                "source": "MANUAL",
                "extra": {},
            },
        },
        {
            "id": "task-q2-exam",
            "kind": "Task",
            "updatedAt": now_ms - 4000,
            "data": {
                "_t": "task",
                "id": "task-q2-exam",
                "title": "数据结构期末考试复习",
                "listId": "list-study",
                "priority": 2,
                "important": True,
                "due": f"{next_week}T09:00",
                "dueHasTime": True,
                "done": False,
                "dropped": False,
                "source": "MANUAL",
                "extra": {"kind": "EXAM"},
            },
        },
        {
            "id": "task-q3-tomorrow",
            "kind": "Task",
            "updatedAt": now_ms - 3000,
            "data": {
                "_t": "task",
                "id": "task-q3-tomorrow",
                "title": "归还图书馆书籍",
                "listId": "list-life",
                "priority": 1,
                "important": False,
                "due": f"{tomorrow}T17:00",
                "dueHasTime": True,
                "done": False,
                "dropped": False,
                "source": "MANUAL",
                "extra": {},
            },
        },
        {
            "id": "task-q4-inbox",
            "kind": "Task",
            "updatedAt": now_ms - 2000,
            "data": {
                "_t": "task",
                "id": "task-q4-inbox",
                "title": "整理桌面文件夹",
                "listId": "list-life",
                "priority": 0,
                "important": False,
                "due": None,
                "dueHasTime": False,
                "done": False,
                "dropped": False,
                "source": "MANUAL",
                "extra": {},
            },
        },
        {
            "id": "task-done-hidden",
            "kind": "Task",
            "updatedAt": now_ms - 1000,
            "data": {
                "_t": "task",
                "id": "task-done-hidden",
                "title": "已完成任务不应出现",
                "listId": "list-study",
                "priority": 3,
                "important": True,
                "due": f"{today_iso}T23:59",
                "dueHasTime": False,
                "done": True,
                "dropped": False,
                "source": "MANUAL",
                "extra": {},
            },
        },
    ]


class _MockServerState:
    def __init__(self) -> None:
        self.reset()

    def reset(self) -> None:
        self.records = _build_initial_records()
        self.pushed_batches: list[list[dict]] = []
        self.cursor = 10


class _ReusableTCPServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True


def _make_handler(server_state: _MockServerState):
    class Handler(http.server.BaseHTTPRequestHandler):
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
                self._send_json({"mode": "lan", "auth": "pin"})
            elif path == "/api/v1/me":
                self._send_json(
                    {
                        "id": 1,
                        "username": "TestUser",
                        "role": "user",
                        "mode": "lan",
                        "cursor": server_state.cursor,
                    }
                )
            elif path == "/api/v1/sync/pull":
                self._send_json(
                    {
                        "cursor": server_state.cursor,
                        "more": False,
                        "records": server_state.records,
                        "parcelHighlights": {},
                        "workStudy": {"hourlyWage": 25, "onePeriodOneHour": False, "shifts": []},
                    }
                )
            elif path == "/api/v1/lan/mcp/status":
                self._send_json({"enabled": False})
            else:
                self.send_error(404)

        def do_POST(self) -> None:
            path = urlparse(self.path).path
            length = int(self.headers.get("Content-Length", "0"))
            body = json.loads(self.rfile.read(length).decode("utf-8")) if length > 0 else {}
            if path == "/api/v1/sync/push":
                recs = body.get("records", [])
                server_state.pushed_batches.append(recs)
                by_id = {r["id"]: r for r in server_state.records}
                for rec in recs:
                    by_id[rec["id"]] = rec
                server_state.records = list(by_id.values())
                server_state.cursor += 1
                self._send_json(
                    {
                        "cursor": server_state.cursor,
                        "accepted": [r.get("id") for r in recs],
                        "rejected": [],
                    }
                )
            else:
                self.send_error(404)

    return Handler


class LanWebMatrixTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.state = _MockServerState()
        cls.server = _ReusableTCPServer(("127.0.0.1", 0), _make_handler(cls.state))
        cls.port = cls.server.server_address[1]
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()
        cls.pw = sync_playwright().start()
        cls.browser = cls.pw.chromium.launch(headless=True)

    @classmethod
    def tearDownClass(cls) -> None:
        cls.browser.close()
        cls.pw.stop()
        cls.server.shutdown()
        cls.server.server_close()

    def setUp(self) -> None:
        self.state.reset()

    def _open_tasks_page(self, viewport: dict | None = None) -> tuple[Page, list[str]]:
        context = self.browser.new_context(viewport=viewport or {"width": 1280, "height": 860})
        page = context.new_page()
        errors: list[str] = []
        page.on("pageerror", lambda err: errors.append(f"pageerror: {err}"))
        page.on(
            "console",
            lambda msg: (
                errors.append(f"console.{msg.type}: {msg.text}") if msg.type == "error" else None
            ),
        )
        page.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page.goto(f"http://127.0.0.1:{self.port}/app/", wait_until="networkidle")
        page.locator('#nav-list .nav-item[data-view="tasks"]').click()
        page.wait_for_selector("#tasks-todo-list-slot")
        return page, errors

    def test_matrix_classification_switch_persistence_and_filters(self) -> None:
        page, errors = self._open_tasks_page()
        try:
            # Switch to Matrix mode
            page.get_by_role("button", name="四象限").click()
            page.wait_for_selector("#eisenhower-matrix-grid")

            if os.environ.get("GOKE_CAPTURE_MATRIX_SHOTS") == "1":
                page.screenshot(path="/tmp/lanweb-matrix-desktop.png", full_page=False)

            # Verify quadrant placement and hidden completed task
            self.assertEqual(page.locator('[data-matrix-count="Q1"]').inner_text(), "1")
            self.assertEqual(page.locator('[data-matrix-count="Q2"]').inner_text(), "1")
            self.assertEqual(page.locator('[data-matrix-count="Q3"]').inner_text(), "1")
            self.assertEqual(page.locator('[data-matrix-count="Q4"]').inner_text(), "1")
            self.assertIn(
                "提交高数期中作业", page.locator('section[data-quadrant="Q1"]').inner_text()
            )
            self.assertIn(
                "数据结构期末考试复习", page.locator('section[data-quadrant="Q2"]').inner_text()
            )
            self.assertIn(
                "归还图书馆书籍", page.locator('section[data-quadrant="Q3"]').inner_text()
            )
            self.assertIn(
                "整理桌面文件夹", page.locator('section[data-quadrant="Q4"]').inner_text()
            )
            self.assertNotIn(
                "已完成任务不应出现", page.locator("#eisenhower-matrix-grid").inner_text()
            )

            # Filter by list "学习" and verify preserved when toggling back and forth
            page.locator("#task-list-filter").select_option("list-study")
            self.assertEqual(page.locator('[data-matrix-count="Q1"]').inner_text(), "1")
            self.assertEqual(page.locator('[data-matrix-count="Q2"]').inner_text(), "1")
            self.assertEqual(page.locator('[data-matrix-count="Q3"]').inner_text(), "0")
            self.assertEqual(page.locator('[data-matrix-count="Q4"]').inner_text(), "0")

            page.get_by_role("button", name="列表").click()
            self.assertEqual(page.locator("#task-list-filter").input_value(), "list-study")
            page.get_by_role("button", name="四象限").click()
            self.assertEqual(page.locator("#task-list-filter").input_value(), "list-study")

            # Reload and verify matrix mode persisted in localStorage
            page.reload(wait_until="networkidle")
            page.locator('#nav-list .nav-item[data-view="tasks"]').click()
            page.wait_for_selector("#eisenhower-matrix-grid")
            self.assertEqual(errors, [])
        finally:
            page.context.close()

    def test_matrix_quick_add_move_menu_exam_protection_and_complete(self) -> None:
        page, errors = self._open_tasks_page()
        try:
            page.get_by_role("button", name="四象限").click()
            page.wait_for_selector("#eisenhower-matrix-grid")

            # Quick-add directly into Q2 (no immediate deadline, important=True)
            page.locator('[data-matrix-add="Q2"]').click()
            page.locator("#matrix-quick-add-Q2").fill("准备物理实验报告")
            page.locator("#matrix-quick-add-Q2").press("Enter")
            page.wait_for_function(
                "() => document.querySelector('[data-quadrant=\"Q2\"]')?.textContent.includes('准备物理实验报告')"
            )
            last_added = self.state.pushed_batches[-1][0]["data"]
            self.assertEqual(last_added["priority"], 2)
            self.assertTrue(last_added["important"])
            self.assertIsNone(last_added["due"])

            # Move Q4 inbox task into Q1 via move menu
            page.locator('[data-matrix-move-trigger="task-q4-inbox"]').click()
            page.locator(
                '[data-matrix-move-task="task-q4-inbox"][data-matrix-move-target="Q1"]'
            ).click()
            page.wait_for_function(
                "() => document.querySelector('[data-quadrant=\"Q1\"]')?.textContent.includes('整理桌面文件夹')"
            )
            moved_q4 = self.state.pushed_batches[-1][0]["data"]
            self.assertTrue(moved_q4["important"])
            self.assertGreaterEqual(moved_q4["priority"], 2)
            self.assertIsNotNone(moved_q4["due"])

            # Move exam task from Q2 to Q1 via drag-and-drop and verify EXAM marker preserved
            source = page.locator('[data-task-id="task-q2-exam"]')
            target = page.locator('section[data-quadrant="Q1"]')
            source.drag_to(target)
            page.wait_for_function(
                "() => document.querySelector('[data-quadrant=\"Q1\"]')?.textContent.includes('数据结构期末考试复习')"
            )
            moved_exam = self.state.pushed_batches[-1][0]["data"]
            self.assertEqual(moved_exam["extra"].get("kind"), "EXAM")

            # Complete a task inside Q3 and verify count drops to 0
            page.locator('[data-task-id="task-q3-tomorrow"] .matrix-task-check').click()
            page.wait_for_function(
                "() => document.querySelector('[data-matrix-count=\"Q3\"]')?.textContent.trim() === '0'"
            )
            self.assertEqual(errors, [])
        finally:
            page.context.close()

    def test_matrix_mobile_responsive_layout(self) -> None:
        page, errors = self._open_tasks_page(viewport={"width": 390, "height": 844})
        try:
            page.get_by_role("button", name="四象限").click()
            page.wait_for_selector("#eisenhower-matrix-grid")
            if os.environ.get("GOKE_CAPTURE_MATRIX_SHOTS") == "1":
                page.screenshot(path="/tmp/lanweb-matrix-mobile.png", full_page=True)
            # Verify no horizontal overflow on mobile viewport
            overflow = page.evaluate(
                "() => document.documentElement.scrollWidth > window.innerWidth + 1"
            )
            self.assertFalse(overflow)
            self.assertEqual(errors, [])
        finally:
            page.context.close()


if __name__ == "__main__":
    unittest.main()
