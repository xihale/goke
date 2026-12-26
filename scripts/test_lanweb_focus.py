#!/usr/bin/env python3
"""Playwright E2E tests for LAN Web Focus Timer, FocusSession sync, and Focus Statistics."""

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

from playwright.sync_api import sync_playwright

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
LANWEB_APP_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "lanweb" / "app"


def _build_sync_payload() -> dict:
    today = datetime.date.today()
    this_monday = today - datetime.timedelta(days=today.weekday())
    week1_monday = this_monday - datetime.timedelta(days=14)
    now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)
    yesterday_ms = now_ms - 86400 * 1000

    return {
        "cursor": 10,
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
                    "week1Monday": week1_monday.isoformat(),
                    "totalWeeks": 20,
                    "isCurrent": True,
                },
            },
            {
                "id": "course-algo",
                "kind": "Course",
                "updatedAt": now_ms,
                "data": {
                    "_t": "course",
                    "id": "course-algo",
                    "semesterId": "sem-1",
                    "name": "算法设计与分析",
                    "room": "工学一号馆 202",
                    "teacher": "张教授",
                    "dayOfWeek": 1,
                    "startPeriod": 1,
                    "endPeriod": 2,
                    "weeks": [1, 2, 3, 4],
                    "colorIndex": 1,
                },
            },
            {
                "id": "task-1",
                "kind": "Task",
                "updatedAt": now_ms,
                "data": {
                    "_t": "task",
                    "id": "task-1",
                    "title": "完成动态规划实验报告",
                    "courseId": "course-algo",
                    "estimateMinutes": 60,
                    "source": "MANUAL",
                    "done": False,
                    "dropped": False,
                    "priority": 3,
                },
            },
            {
                "id": "task-2",
                "kind": "Task",
                "updatedAt": now_ms,
                "data": {
                    "_t": "task",
                    "id": "task-2",
                    "title": "整理操作系统复习提纲",
                    "estimateMinutes": 45,
                    "source": "MANUAL",
                    "done": False,
                    "dropped": False,
                    "priority": 2,
                },
            },
            {
                "id": "fs-1",
                "kind": "FocusSession",
                "updatedAt": now_ms,
                "data": {
                    "_t": "focusSession",
                    "id": "fs-1",
                    "taskId": "task-1",
                    "courseId": "course-algo",
                    "mode": "POMODORO",
                    "startedAt": now_ms - 30 * 60 * 1000,
                    "endedAt": now_ms - 5 * 60 * 1000,
                    "focusedMinutes": 25,
                    "status": "COMPLETED",
                },
            },
            {
                "id": "fs-2",
                "kind": "FocusSession",
                "updatedAt": yesterday_ms,
                "data": {
                    "_t": "focusSession",
                    "id": "fs-2",
                    "taskId": "task-2",
                    "courseId": None,
                    "mode": "STOPWATCH",
                    "startedAt": yesterday_ms - 20 * 60 * 1000,
                    "endedAt": yesterday_ms,
                    "focusedMinutes": 20,
                    "status": "COMPLETED",
                },
            },
        ],
    }


class _FocusMockServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(self, server_address: tuple[str, int], handler_cls: type) -> None:
        super().__init__(server_address, handler_cls)
        self.pushed_records: list[dict] = []


class _FocusMockHandler(http.server.BaseHTTPRequestHandler):
    server: _FocusMockServer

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
        parsed = urlparse(self.path)
        if parsed.path in ("/", "/app/", "/app/index.html"):
            self._send_static("index.html", "text/html; charset=utf-8")
            return
        if parsed.path == "/app/app.js":
            self._send_static("app.js", "application/javascript; charset=utf-8")
            return
        if parsed.path == "/app/styles.css":
            self._send_static("styles.css", "text/css; charset=utf-8")
            return
        if parsed.path in ("/api/v1/health", "/api/v1/mode"):
            self._send_json({"ok": True, "mode": "lan", "version": "test"})
            return
        if parsed.path == "/api/v1/me":
            self._send_json({"id": "lan-user", "username": "lan"})
            return
        if parsed.path == "/api/v1/sync/pull":
            self._send_json(_build_sync_payload())
            return
        self.send_error(404)

    def do_POST(self) -> None:
        parsed = urlparse(self.path)
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(length) if length > 0 else b"{}"
        body = json.loads(raw.decode("utf-8"))
        if parsed.path == "/api/v1/auth/pin":
            self._send_json({"token": "test-token", "user": {"id": "lan-user", "username": "lan"}})
            return
        if parsed.path == "/api/v1/sync/push":
            recs = body.get("records", [])
            self.server.pushed_records.extend(recs)
            self._send_json(
                {
                    "cursor": 11 + len(self.server.pushed_records),
                    "records": recs,
                    "rejected": [],
                }
            )
            return
        self.send_error(404)


class LanWebFocusTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.server = _FocusMockServer(("127.0.0.1", 0), _FocusMockHandler)
        cls.port = cls.server.server_address[1]
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()
        cls.base_url = f"http://127.0.0.1:{cls.port}/app/"

    @classmethod
    def tearDownClass(cls) -> None:
        cls.server.shutdown()
        cls.server.server_close()

    def test_focus_timer_switch_prompt_and_stats(self) -> None:
        console_errors: list[str] = []
        page_errors: list[str] = []

        with sync_playwright() as pw:
            browser = pw.chromium.launch(headless=True)
            context = browser.new_context(viewport={"width": 1280, "height": 820})
            page = context.new_page()
            page.on(
                "console", lambda m: console_errors.append(m.text) if m.type == "error" else None
            )
            page.on("pageerror", lambda e: page_errors.append(str(e)))

            page.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
            page.goto(self.base_url, wait_until="networkidle")

            # Switch to tasks view
            page.locator("#nav-list .nav-item[data-view='tasks']").click()
            page.wait_for_selector(".todo-row[data-task-id='task-1']")

            # Task row shows synced focused minutes vs estimateMinutes
            row1 = page.locator(".todo-row[data-task-id='task-1']")
            self.assertIn("专注 25/60m", row1.inner_text())

            # Launch Focus Timer in 1 click from task row
            row1.locator(".todo-focus-btn").click()
            page.wait_for_selector("#focus-modal:not(.hidden)")
            self.assertEqual(page.locator("#focus-clock-digits").inner_text(), "25:00")

            # Start Pomodoro timer
            page.locator("#focus-start-btn").click()
            page.wait_for_selector("#topbar-focus-pill:not(.hidden)")
            self.assertIn("专注", page.locator("#topbar-focus-text").inner_text())

            if os.environ.get("CAPTURE_SCREENSHOTS") == "1":
                page.screenshot(path="/tmp/lanweb_focus_timer.png")

            # Close modal and click focus on task-2 -> triggers switch prompt
            page.keyboard.press("Escape")
            page.wait_for_selector("#focus-modal", state="hidden")
            page.locator(".todo-row[data-task-id='task-2'] .todo-focus-btn").click()
            page.wait_for_selector("#focus-switch-prompt")
            self.assertIn("切换专注任务", page.locator("#focus-switch-prompt").inner_text())

            # Switch to Focus Statistics tab
            page.locator("#focus-modal .seg-option", has_text="专注统计").click()
            self.assertIn("45 分钟", page.locator("#focus-modal").inner_text())
            self.assertIn("算法设计与分析", page.locator("#focus-modal").inner_text())
            self.assertIn("25 / 60 分钟", page.locator("#focus-modal").inner_text())

            if os.environ.get("CAPTURE_SCREENSHOTS") == "1":
                page.screenshot(path="/tmp/lanweb_focus_stats.png")

            browser.close()

        self.assertEqual(console_errors, [], f"Console errors: {console_errors}")
        self.assertEqual(page_errors, [], f"Page errors: {page_errors}")


if __name__ == "__main__":
    unittest.main()
