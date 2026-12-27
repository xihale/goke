#!/usr/bin/env python3
"""Playwright E2E tests for LAN Web Global Search & Command Palette (Cmd+K / Ctrl+K)."""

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

    return {
        "cursor": 20,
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
                    "name": "数据结构与算法",
                    "room": "教二-301",
                    "teacher": "张教授",
                    "dayOfWeek": 1,
                    "startPeriod": 1,
                    "endPeriod": 2,
                    "weeks": [1, 2, 3, 4],
                    "colorIndex": 1,
                    "note": "周五提交实验",
                },
            },
            {
                "id": "course-exam",
                "kind": "Course",
                "updatedAt": now_ms,
                "data": {
                    "_t": "course",
                    "id": "course-exam",
                    "semesterId": "sem-1",
                    "name": "算法期中考试",
                    "room": "教一-105",
                    "teacher": "张教授",
                    "dayOfWeek": 3,
                    "startPeriod": 3,
                    "endPeriod": 4,
                    "weeks": [9],
                    "colorIndex": 3,
                    "kind": "EXAM",
                },
            },
            {
                "id": "course-deleted",
                "kind": "Course",
                "updatedAt": now_ms,
                "deletedAt": now_ms,
                "data": {
                    "_t": "course",
                    "id": "course-deleted",
                    "semesterId": "sem-1",
                    "name": "已删除算法课",
                    "room": "教二-301",
                    "teacher": "张教授",
                    "dayOfWeek": 2,
                    "startPeriod": 1,
                    "endPeriod": 2,
                    "weeks": [1],
                    "deletedAt": now_ms,
                },
            },
            {
                "id": "event-club",
                "kind": "Event",
                "updatedAt": now_ms,
                "data": {
                    "_t": "event",
                    "id": "event-club",
                    "title": "ACM 社团宣讲会",
                    "start": f"{today.isoformat()}T19:00:00",
                    "end": f"{today.isoformat()}T21:00:00",
                    "location": "大礼堂-B201",
                    "category": "社团",
                    "note": "分享算法竞赛经验",
                    "kind": "NORMAL",
                },
            },
            {
                "id": "event-exam",
                "kind": "Event",
                "updatedAt": now_ms,
                "data": {
                    "_t": "event",
                    "id": "event-exam",
                    "title": "线性代数期末考试",
                    "start": f"{(today + datetime.timedelta(days=5)).isoformat()}T09:00:00",
                    "end": f"{(today + datetime.timedelta(days=5)).isoformat()}T11:00:00",
                    "location": "工学馆-402",
                    "category": "考试",
                    "kind": "EXAM",
                },
            },
            {
                "id": "list-hw",
                "kind": "TaskList",
                "updatedAt": now_ms,
                "data": {
                    "_t": "taskList",
                    "id": "list-hw",
                    "name": "作业",
                    "colorIndex": 2,
                },
            },
            {
                "id": "task-dp",
                "kind": "Task",
                "updatedAt": now_ms,
                "data": {
                    "_t": "task",
                    "id": "task-dp",
                    "title": "完成动态规划实验",
                    "note": "注意边界条件",
                    "listId": "list-hw",
                    "tags": ["实验", "urgent"],
                    "priority": 3,
                    "courseId": "course-algo",
                    "done": False,
                    "dropped": False,
                },
            },
            {
                "id": "task-dp-sub",
                "kind": "Task",
                "updatedAt": now_ms,
                "data": {
                    "_t": "task",
                    "id": "task-dp-sub",
                    "title": "编写单元测试用例",
                    "parentId": "task-dp",
                    "done": False,
                },
            },
        ],
    }


class _PaletteMockServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True


class _PaletteMockHandler(http.server.BaseHTTPRequestHandler):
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
        if parsed.path == "/api/v1/auth/pin":
            self._send_json({"token": "test-token", "user": {"id": "lan-user", "username": "lan"}})
            return
        self.send_error(404)


class LanWebCommandPaletteTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.server = _PaletteMockServer(("127.0.0.1", 0), _PaletteMockHandler)
        cls.port = cls.server.server_address[1]
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()
        cls.base_url = f"http://127.0.0.1:{cls.port}/app/"

    @classmethod
    def tearDownClass(cls) -> None:
        cls.server.shutdown()
        cls.server.server_close()

    def _unlock(self, page) -> None:
        page.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page.goto(self.base_url, wait_until="networkidle")
        page.locator("#app-shell:not(.hidden)").wait_for(state="visible", timeout=5000)

    def test_command_palette_search_keyboard_navigation_and_inspectors(self) -> None:
        console_errors: list[str] = []
        page_errors: list[str] = []
        capture_shots = os.environ.get("GOKE_CAPTURE_SHOTS") == "1"

        with sync_playwright() as pw:
            browser = pw.chromium.launch(headless=True)
            context = browser.new_context(viewport={"width": 1280, "height": 820})
            page = context.new_page()
            page.on(
                "console", lambda m: console_errors.append(m.text) if m.type == "error" else None
            )
            page.on("pageerror", lambda e: page_errors.append(str(e)))

            self._unlock(page)

            # 1. Open with Ctrl+K and verify focus is on input
            page.locator("#topbar-search-btn").focus()
            page.keyboard.press("Control+k")
            modal = page.locator("#command-palette-modal")
            modal.wait_for(state="visible", timeout=3000)
            inp = page.locator("#command-palette-input")
            self.assertEqual(page.evaluate("document.activeElement.id"), "command-palette-input")

            # 2. Cross-entity query "算法" returns Courses, Exams, Events, and Todos (and excludes tombstones)
            inp.fill("算法")
            results_text = page.locator("#command-palette-results").inner_text()
            self.assertIn("数据结构与算法", results_text)
            self.assertIn("算法期中考试", results_text)
            self.assertIn("ACM 社团宣讲会", results_text)
            self.assertIn("完成动态规划实验", results_text)
            self.assertNotIn("已删除算法课", results_text)

            if capture_shots:
                page.screenshot(path="/tmp/lanweb_command_palette_results.png")

            # 3. Category chip filtering
            page.locator('[data-palette-category="exams"]').click()
            exam_items = page.locator(".command-palette-item")
            self.assertEqual(exam_items.count(), 1)
            self.assertIn("算法期中考试", exam_items.first.inner_text())

            # Switch back to All
            page.locator('[data-palette-category="all"]').click()

            # 4. Structured task syntax (#list @tag !high)
            inp.fill("#作业 @urgent !high")
            items = page.locator(".command-palette-item")
            self.assertEqual(items.count(), 1)
            self.assertIn("完成动态规划实验", items.first.inner_text())

            # 5. Empty state + quick reset
            inp.fill("完全不存在的关键词xyz")
            self.assertIn(
                "没有找到匹配的记录", page.locator("#command-palette-results").inner_text()
            )
            page.locator("#command-palette-reset-btn").click()
            self.assertEqual(inp.input_value(), "")

            # 6. Keyboard navigation (ArrowDown + Enter) opens Course inspector
            inp.fill("张教授")
            self.assertEqual(page.locator(".command-palette-item").count(), 2)
            # First item is course-algo (Courses group), ArrowDown moves to second (Exam course)
            page.keyboard.press("ArrowDown")
            self.assertEqual(
                page.locator(".command-palette-item.is-active").get_attribute("data-entity-id"),
                "course-exam",
            )
            page.keyboard.press("ArrowUp")
            self.assertEqual(
                page.locator(".command-palette-item.is-active").get_attribute("data-entity-id"),
                "course-algo",
            )
            page.keyboard.press("Enter")
            page.locator("#command-palette-modal.hidden").wait_for(state="attached", timeout=3000)
            page.locator("#inspector:not(.hidden)").wait_for(state="visible", timeout=3000)
            self.assertEqual(
                page.locator("#inspector input[type='text']").first.input_value(),
                "数据结构与算法",
            )

            if capture_shots:
                page.screenshot(path="/tmp/lanweb_command_palette_course_inspector.png")

            # 7. Open via top-bar button, search event by location, press Enter -> Event inspector
            page.locator("#inspector-close-btn").click()
            page.locator("#topbar-search-btn").click()
            modal.wait_for(state="visible", timeout=3000)
            page.locator("#command-palette-input").fill("大礼堂")
            page.keyboard.press("Enter")
            page.locator("#inspector:not(.hidden)").wait_for(state="visible", timeout=3000)
            self.assertEqual(
                page.locator("#inspector input[type='text']").first.input_value(),
                "ACM 社团宣讲会",
            )

            # 8. Open via Ctrl+K, search task by subtask, press Enter -> Task inspector
            page.locator("#inspector-close-btn").click()
            page.keyboard.press("Control+k")
            modal.wait_for(state="visible", timeout=3000)
            page.locator("#command-palette-input").fill("单元测试")
            page.keyboard.press("Enter")
            page.locator("#inspector:not(.hidden)").wait_for(state="visible", timeout=3000)
            self.assertEqual(
                page.locator("#inspector input[type='text']").first.input_value(),
                "完成动态规划实验",
            )

            # 9. Escape closes palette and restores focus to trigger
            page.locator("#inspector-close-btn").click()
            page.locator("#topbar-search-btn").focus()
            page.keyboard.press("Control+k")
            modal.wait_for(state="visible", timeout=3000)
            page.keyboard.press("Escape")
            page.locator("#command-palette-modal.hidden").wait_for(state="attached", timeout=3000)
            self.assertEqual(page.evaluate("document.activeElement.id"), "topbar-search-btn")

            # 10. Respects shortcutsEnabled=false (Ctrl+K does not open when disabled)
            page.evaluate("localStorage.setItem('goke_lan_shortcuts', 'false')")
            page.reload(wait_until="networkidle")
            page.locator("#app-shell:not(.hidden)").wait_for(state="visible", timeout=5000)
            page.keyboard.press("Control+k")
            self.assertTrue(
                page.locator("#command-palette-modal").evaluate(
                    "el => el.classList.contains('hidden')"
                )
            )

            browser.close()

        self.assertEqual(console_errors, [], f"Console errors: {console_errors}")
        self.assertEqual(page_errors, [], f"Page errors: {page_errors}")


if __name__ == "__main__":
    unittest.main()
