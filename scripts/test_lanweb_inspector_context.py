#!/usr/bin/env python3
"""Playwright E2E tests for course inspector contextWeek sync and semester switch guards."""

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


def _monday_weeks_ago(weeks: int) -> str:
    today = datetime.date.today()
    this_monday = today - datetime.timedelta(days=today.weekday())
    return (this_monday - datetime.timedelta(weeks=weeks)).isoformat()


def _build_mock_sync_payload() -> dict:
    today = datetime.date.today()
    today_iso = today.isoformat()
    today_dow = today.isoweekday()
    now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)

    # sem-1 starts 2 weeks ago Monday -> currentWeek == 3 (totalWeeks = 20)
    # sem-2 starts 1 week ago Monday -> currentWeek == 2 (totalWeeks = 16)
    sem1_w1 = _monday_weeks_ago(2)
    sem2_w1 = _monday_weeks_ago(1)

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
                    "week1Monday": sem1_w1,
                    "totalWeeks": 20,
                    "isCurrent": True,
                },
            },
            {
                "id": "sem-2",
                "kind": "Semester",
                "updatedAt": now_ms,
                "data": {
                    "_t": "semester",
                    "id": "sem-2",
                    "name": "2026 春季学期",
                    "week1Monday": sem2_w1,
                    "totalWeeks": 16,
                    "isCurrent": False,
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
                    "dayOfWeek": today_dow,
                    "startPeriod": 1,
                    "endPeriod": 2,
                    "weeks": list(range(1, 21)),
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
                "id": "shift-1",
                "kind": "Course",
                "updatedAt": now_ms,
                "data": {
                    "_t": "course",
                    "id": "shift-1",
                    "semesterId": "sem-1",
                    "name": "图书馆值班",
                    "teacher": "",
                    "room": "南馆前台",
                    "dayOfWeek": 1,
                    "startPeriod": 3,
                    "endPeriod": 4,
                    "weeks": list(range(1, 21)),
                    "colorIndex": 5,
                    "remindMinutes": 15,
                    "remindMinutesList": [15],
                    "remindPersistent": False,
                    "kind": "SHIFT",
                    "startTime": "14:00",
                    "endTime": "16:00",
                    "note": "",
                    "source": "MANUAL",
                    "updatedAt": now_ms,
                },
            },
            {
                "id": "course-short",
                "kind": "Course",
                "updatedAt": now_ms,
                "data": {
                    "_t": "course",
                    "id": "course-short",
                    "semesterId": "sem-2",
                    "name": "离散数学",
                    "teacher": "李老师",
                    "room": "教B-105",
                    "dayOfWeek": 1,
                    "startPeriod": 1,
                    "endPeriod": 2,
                    "weeks": list(range(1, 17)),
                    "colorIndex": 2,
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
                    "title": "提交实验报告",
                    "note": "",
                    "listId": None,
                    "tags": [],
                    "priority": 1,
                    "startDate": None,
                    "due": today_iso,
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
        ],
        "parcelHighlights": {},
        "workStudy": {"hourlyWage": 25, "onePeriodOneHour": False},
    }


class _LanWebMockServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(self, server_address, handler_cls):
        super().__init__(server_address, handler_cls)
        self.pushed_records: list[dict] = []
        self.cursor = 1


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
        elif path == "/favicon.ico":
            self.send_response(204)
            self.end_headers()
        elif path == "/api/v1/mode":
            self._send_json({"mode": "lan", "version": "test"})
        elif path == "/api/v1/me":
            self._send_json({"username": "TestUser"})
        elif path == "/api/v1/sync/pull":
            payload = _build_mock_sync_payload()
            payload["cursor"] = self.server.cursor
            payload["records"].extend(self.server.pushed_records)
            self._send_json(payload)
        else:
            self.send_error(404)

    def do_POST(self) -> None:
        path = urlparse(self.path).path
        length = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(length) if length else b"{}"
        if path == "/api/v1/login":
            self._send_json({"token": "test-token", "user": {"username": "TestUser"}})
        elif path == "/api/v1/logout":
            self._send_json({"ok": True})
        elif path == "/api/v1/sync/push":
            parsed = json.loads(body.decode("utf-8"))
            for rec in parsed.get("records", []):
                self.server.pushed_records.append(rec)
            self.server.cursor += 1
            self._send_json({"cursor": self.server.cursor})
        else:
            self.send_error(404)


class LanWebInspectorContextTest(unittest.TestCase):
    server: _LanWebMockServer
    server_thread: threading.Thread
    base_url: str
    pw_ctx = None
    browser = None

    @classmethod
    def setUpClass(cls) -> None:
        cls.server = _LanWebMockServer(("127.0.0.1", 0), _LanWebMockHandler)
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
        self.server.pushed_records.clear()
        self.server.cursor = 1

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

    def _is_inspector_open(self, page: Page) -> bool:
        return not page.locator("#inspector").evaluate("el => el.classList.contains('hidden')")

    def _cancel_btn_text(self, page: Page) -> str:
        return (
            page.locator('#inspector [data-focus-key="inspector-course-exception-cancel"]')
            .inner_text()
            .strip()
        )

    def _reschedule_btn_text(self, page: Page) -> str:
        return (
            page.locator('#inspector [data-focus-key="inspector-course-reschedule-toggle"]')
            .inner_text()
            .strip()
        )

    def test_week_controls_and_same_course_click_sync_context_week(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            self.assertEqual(
                page.locator("#topbar-left .week-label").inner_text().strip(), "第 3 周"
            )

            # Open course-1 in week 3
            page.locator('.course-block:has-text("高等数学")').first.click()
            self.assertTrue(self._is_inspector_open(page))
            self.assertEqual(self._cancel_btn_text(page), "第 3 周停课")
            self.assertEqual(self._reschedule_btn_text(page), "第 3 周调课")

            # Open reschedule form so we can verify week change resets it
            page.locator('#inspector [data-focus-key="inspector-course-reschedule-toggle"]').click()
            page.wait_for_selector("#inspector-reschedule-form")

            # Blur focus out of inputs before using ] shortcut
            page.evaluate("() => document.activeElement && document.activeElement.blur()")
            page.keyboard.press("]")
            self.assertEqual(
                page.locator("#topbar-left .week-label").inner_text().strip(), "第 4 周"
            )
            self.assertEqual(self._cancel_btn_text(page), "第 4 周停课")
            self.assertEqual(self._reschedule_btn_text(page), "第 4 周调课")
            self.assertEqual(page.locator("#inspector-reschedule-form").count(), 0)

            # Next week button -> week 5
            page.locator('#topbar-left button[aria-label="下一周"]').click()
            self.assertEqual(
                page.locator("#topbar-left .week-label").inner_text().strip(), "第 5 周"
            )
            self.assertEqual(self._cancel_btn_text(page), "第 5 周停课")
            self.assertEqual(self._reschedule_btn_text(page), "第 5 周调课")

            # Prev week button -> week 4
            page.locator('#topbar-left button[aria-label="上一周"]').click()
            self.assertEqual(
                page.locator("#topbar-left .week-label").inner_text().strip(), "第 4 周"
            )
            self.assertEqual(self._cancel_btn_text(page), "第 4 周停课")

            # [ shortcut -> week 3
            page.evaluate("() => document.activeElement && document.activeElement.blur()")
            page.keyboard.press("[")
            self.assertEqual(
                page.locator("#topbar-left .week-label").inner_text().strip(), "第 3 周"
            )
            self.assertEqual(self._cancel_btn_text(page), "第 3 周停课")

            # Week popover scrubber -> scrub right 3 weeks to week 6, then jump back via popover button
            page.locator("#topbar-left .week-label-btn").click()
            scrubber = page.locator(".week-jump-popover .week-scrubber-track")
            scrubber.wait_for(state="visible")
            scrubber.focus()
            for _ in range(3):
                page.keyboard.press("ArrowRight")
            self.assertEqual(
                page.locator("#topbar-left .week-label").inner_text().strip(), "第 6 周"
            )
            self.assertEqual(self._cancel_btn_text(page), "第 6 周停课")
            page.locator(".week-jump-popover .week-scrubber-jump").click()
            self.assertEqual(
                page.locator("#topbar-left .week-label").inner_text().strip(), "第 3 周"
            )
            self.assertEqual(self._cancel_btn_text(page), "第 3 周停课")

            # Topbar "回到本周" button from week 5 -> week 3
            page.locator('#topbar-left button[aria-label="下一周"]').click()
            page.locator('#topbar-left button[aria-label="下一周"]').click()
            self.assertEqual(self._cancel_btn_text(page), "第 5 周停课")
            page.locator('#topbar-left button:has-text("回到本周")').click()
            self.assertEqual(
                page.locator("#topbar-left .week-label").inner_text().strip(), "第 3 周"
            )
            self.assertEqual(self._cancel_btn_text(page), "第 3 周停课")

            # Navigate to week 5, click the SAME course card, and cancel week 5
            page.locator('#topbar-left button[aria-label="下一周"]').click()
            page.locator('#topbar-left button[aria-label="下一周"]').click()
            self.assertEqual(
                page.locator("#topbar-left .week-label").inner_text().strip(), "第 5 周"
            )

            # Open reschedule form and then re-click the same course card in week 5
            page.locator('.course-block:has-text("高等数学")').first.click()
            self.assertEqual(self._cancel_btn_text(page), "第 5 周停课")
            self.assertEqual(self._reschedule_btn_text(page), "第 5 周调课")

            # Cancel week 5 and verify pushed CourseException targets week 5
            page.locator('#inspector [data-focus-key="inspector-course-exception-cancel"]').click()
            page.wait_for_selector('.exception-row:has-text("第 5 周")')
            ex_records = [
                rec for rec in self.server.pushed_records if rec.get("kind") == "CourseException"
            ]
            self.assertEqual(len(ex_records), 1)
            self.assertEqual(ex_records[0]["data"]["week"], 5)
            self.assertEqual(ex_records[0]["data"]["type"], "CANCEL")
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_workstudy_clicking_same_shift_on_different_dates_updates_context_week(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            page.click('#nav-list .nav-item[data-view="workstudy"]')
            page.wait_for_selector(".shift-row")

            rows = page.locator(".shift-row")
            self.assertGreaterEqual(rows.count(), 2)

            rows.nth(0).click()
            self.assertTrue(self._is_inspector_open(page))
            first_label = self._cancel_btn_text(page)

            # Open reschedule form on first shift date so we can verify it resets on second click
            page.locator('#inspector [data-focus-key="inspector-course-reschedule-toggle"]').click()
            page.wait_for_selector("#inspector-reschedule-form")

            rows.nth(1).click()
            second_label = self._cancel_btn_text(page)
            self.assertNotEqual(first_label, second_label)
            self.assertEqual(page.locator("#inspector-reschedule-form").count(), 0)
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_semester_switch_guard_across_views_and_clean_or_task_inspector(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            # 1. Dirty course inspector in timetable, today, and workstudy views
            for view_name, open_action in [
                (
                    "timetable",
                    lambda: page.locator('.course-block:has-text("高等数学")').first.click(),
                ),
                ("today", lambda: page.locator('[data-course-id="course-1"]').first.click()),
                ("workstudy", lambda: page.locator(".shift-row").first.click()),
            ]:
                page.click(f'#nav-list .nav-item[data-view="{view_name}"]')
                select_el = page.locator("#topbar-left select.semester-select")
                select_el.wait_for(state="visible")
                if select_el.input_value() != "sem-1":
                    select_el.select_option("sem-1")
                    page.wait_for_timeout(50)

                open_action()
                self.assertTrue(self._is_inspector_open(page))
                name_input = page.locator("#inspector-course-name")
                name_input.fill(f"已修改-{view_name}")

                # Attempt semester switch -> must revert select and show warning banner
                select_el.select_option("sem-2")
                self.assertEqual(select_el.input_value(), "sem-1")
                keep_btn = page.locator("#inspector-keep-editing-btn")
                keep_btn.wait_for(state="visible")
                self.assertTrue(keep_btn.evaluate("el => el === document.activeElement"))

                # Keep editing -> stays on sem-1 and preserves draft
                keep_btn.click()
                self.assertEqual(page.locator("#inspector-keep-editing-btn").count(), 0)
                self.assertEqual(select_el.input_value(), "sem-1")
                self.assertEqual(name_input.input_value(), f"已修改-{view_name}")

                # Switch again and confirm discard -> switches to sem-2 and closes inspector
                select_el.select_option("sem-2")
                page.locator("#inspector-discard-draft-btn").click()
                page.locator("#inspector").wait_for(state="hidden")
                self.assertEqual(
                    page.locator("#topbar-left select.semester-select").input_value(), "sem-2"
                )

                # Switch back to sem-1 cleanly for next iteration
                page.locator("#topbar-left select.semester-select").select_option("sem-1")
                self.assertEqual(
                    page.locator("#topbar-left select.semester-select").input_value(), "sem-1"
                )

            # 2. Clean course inspector in timetable -> closes without prompt, new course saves to sem-2
            page.click('#nav-list .nav-item[data-view="timetable"]')
            page.locator('.course-block:has-text("高等数学")').first.click()
            self.assertTrue(self._is_inspector_open(page))

            page.locator("#topbar-left select.semester-select").select_option("sem-2")
            self.assertEqual(page.locator("#inspector-keep-editing-btn").count(), 0)
            page.locator("#inspector").wait_for(state="hidden")
            self.assertEqual(
                page.locator("#topbar-left select.semester-select").input_value(), "sem-2"
            )

            # Create a new course now -> must save with semesterId == "sem-2"
            page.click("#primary-create-btn")
            self.assertTrue(self._is_inspector_open(page))
            page.locator("#inspector-course-name").fill("新学期课程")
            page.locator('#inspector-footer button[type="submit"]').click()
            page.locator("#inspector").wait_for(state="hidden")

            pushed_courses = [
                rec for rec in self.server.pushed_records if rec.get("kind") == "Course"
            ]
            self.assertEqual(len(pushed_courses), 1)
            self.assertEqual(pushed_courses[0]["data"]["name"], "新学期课程")
            self.assertEqual(pushed_courses[0]["data"]["semesterId"], "sem-2")

            # 3. Dirty task inspector in today view -> semester switch must NOT prompt or close task
            page.click('#nav-list .nav-item[data-view="today"]')
            page.locator('.todo-row:has-text("提交实验报告")').first.click()
            self.assertTrue(self._is_inspector_open(page))
            task_input = page.locator("#inspector-task-title")
            task_input.fill("提交实验报告（草稿）")

            page.locator("#topbar-left select.semester-select").select_option("sem-1")
            self.assertEqual(page.locator("#inspector-keep-editing-btn").count(), 0)
            self.assertTrue(self._is_inspector_open(page))
            self.assertEqual(
                page.locator("#topbar-left select.semester-select").input_value(), "sem-1"
            )
            self.assertEqual(
                page.locator("#inspector-task-title").input_value(), "提交实验报告（草稿）"
            )
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_course_inspector_uses_draft_semester_total_weeks(self) -> None:
        context, page, errors = self._open_authenticated_page()
        try:
            # sem-1 has 20 weeks
            page.locator('.course-block:has-text("高等数学")').first.click()
            self.assertTrue(self._is_inspector_open(page))
            self.assertEqual(
                page.locator('#inspector [role="listbox"] [role="option"]').count(), 20
            )
            page.locator('#inspector [data-focus-key="inspector-course-reschedule-toggle"]').click()
            self.assertEqual(page.locator("#inspector-reschedule-week option").count(), 20)

            # Switch to sem-2 (16 weeks) and open course-short
            page.locator("#topbar-left select.semester-select").select_option("sem-2")
            page.locator("#inspector").wait_for(state="hidden")
            page.locator('.course-block:has-text("离散数学")').first.click()
            self.assertTrue(self._is_inspector_open(page))
            self.assertEqual(
                page.locator('#inspector [role="listbox"] [role="option"]').count(), 16
            )
            page.locator('#inspector [data-focus-key="inspector-course-reschedule-toggle"]').click()
            self.assertEqual(page.locator("#inspector-reschedule-week option").count(), 16)
            self.assertEqual(errors, [])
        finally:
            context.close()


if __name__ == "__main__":
    unittest.main()
