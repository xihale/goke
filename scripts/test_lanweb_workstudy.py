#!/usr/bin/env python3
"""Playwright tests for LAN Web work-study cache invalidation and viewed-month shift creation."""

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


def _shift_year_month(year: int, month: int, delta: int) -> tuple[int, int]:
    total = year * 12 + (month - 1) + delta
    return total // 12, (total % 12) + 1


def _build_mock_sync_payload(include_ghost_shift: bool = False) -> dict:
    today = datetime.date.today()
    this_monday = today - datetime.timedelta(days=today.weekday())
    # Start semester 2 weeks before this Monday so today is always week 3, dayOfWeek = today.isoweekday().
    week1_monday = this_monday - datetime.timedelta(days=14)
    now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)
    ym_now = f"{today.year:04d}-{today.month:02d}"

    shifts = [
        {
            "courseId": "shift-1",
            "week": 3,
            "date": today.isoformat(),
            "startPeriod": 3,
            "endPeriod": 4,
            "startTime": "10:00",
            "endTime": "12:00",
            "hours": 2.0,
            "worked": False,
        }
    ]
    total_hours = 2.0
    if include_ghost_shift:
        shifts.append(
            {
                "courseId": "ghost-deleted-shift",
                "week": 3,
                "date": today.isoformat(),
                "startPeriod": 5,
                "endPeriod": 6,
                "startTime": "14:00",
                "endTime": "16:00",
                "hours": 2.0,
                "worked": False,
            }
        )
        total_hours = 4.0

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
                    "week1Monday": week1_monday.isoformat(),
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
                    "name": "2027 春季学期",
                    "week1Monday": week1_monday.isoformat(),
                    "totalWeeks": 20,
                    "isCurrent": False,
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
                    "room": "图书馆 2F",
                    "teacher": "",
                    "dayOfWeek": today.isoweekday(),
                    "startPeriod": 3,
                    "endPeriod": 4,
                    "weeks": [3],
                    "kind": "SHIFT",
                    "startTime": "10:00",
                    "endTime": "12:00",
                },
            },
            {
                "id": "shift-2",
                "kind": "Course",
                "updatedAt": now_ms,
                "data": {
                    "_t": "course",
                    "id": "shift-2",
                    "semesterId": "sem-2",
                    "name": "实验室值班",
                    "room": "实验楼 301",
                    "teacher": "",
                    "dayOfWeek": today.isoweekday(),
                    "startPeriod": 1,
                    "endPeriod": 4,
                    "weeks": [3],
                    "kind": "SHIFT",
                    "startTime": "09:00",
                    "endTime": "13:00",
                },
            },
        ],
        "parcelHighlights": {},
        "workStudy": {
            "month": ym_now,
            "hourlyWage": 25.0,
            "onePeriodOneHour": False,
            "workedHours": 0.0,
            "workedWage": 0.0,
            "totalHours": total_hours,
            "estimatedWage": total_hours * 25.0,
            "shifts": shifts,
        },
    }


class _WorkStudyMockServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(self, server_address: tuple[str, int], handler_cls: type) -> None:
        super().__init__(server_address, handler_cls)
        self.include_ghost_shift = False
        self.cursor = 1


class _WorkStudyMockHandler(http.server.BaseHTTPRequestHandler):
    server: _WorkStudyMockServer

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
        path = parsed.path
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
            payload = _build_mock_sync_payload(include_ghost_shift=self.server.include_ghost_shift)
            if "since=0" not in parsed.query:
                payload["records"] = []
                payload["cursor"] = self.server.cursor
            self._send_json(payload)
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
            self.server.cursor += 1
            self._send_json({"cursor": self.server.cursor})
        else:
            self.send_error(404)


class LanWebWorkStudyTest(unittest.TestCase):
    server: _WorkStudyMockServer
    server_thread: threading.Thread
    base_url: str
    pw_ctx = None
    browser = None

    @classmethod
    def setUpClass(cls) -> None:
        cls.server = _WorkStudyMockServer(("127.0.0.1", 0), _WorkStudyMockHandler)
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
        self.server.include_ghost_shift = False
        self.server.cursor = 1

    def _open_workstudy_page(self) -> tuple:
        context = self.browser.new_context(viewport={"width": 1280, "height": 900})
        context.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page = context.new_page()
        errors: list[str] = []
        page.on("pageerror", lambda exc: errors.append(str(exc)))
        page.goto(self.base_url, wait_until="networkidle")
        page.wait_for_selector("#app-shell:not(.hidden)")
        page.locator('#nav-list .nav-item[data-view="workstudy"]').click()
        page.wait_for_selector(".ws-summary-card")
        return context, page, errors

    def _metrics(self, page: Page) -> list[str]:
        return [t.strip() for t in page.locator(".ws-metric-val").all_inner_texts()]

    def _selected_weeks(self, page: Page) -> list[int]:
        return page.locator('#inspector [role="option"][aria-selected="true"]').evaluate_all(
            "els => els.map(e => Number((e.textContent || '').replace(/\\D+/g, '')))"
        )

    def _wait_inspector_closed(self, page: Page) -> None:
        page.wait_for_selector("#inspector.hidden", state="attached")

    def _save_inspector(self, page: Page) -> None:
        page.locator('#inspector-footer button[type="submit"]').click()
        self._wait_inspector_closed(page)

    def test_create_edit_delete_shift_invalidates_cache_and_preserves_overrides(self) -> None:
        context, page, errors = self._open_workstudy_page()
        try:
            self.assertEqual(errors, [])
            self.assertEqual(self._metrics(page)[1:], ["2.0 h", "¥50.00"])
            self.assertEqual(page.locator(".shift-row").count(), 1)

            # Customize hourly wage and one-period-one-hour toggle
            wage_input = page.locator(".wage-input")
            wage_input.fill("30")
            wage_input.dispatch_event("change")
            p1h_btn = page.locator(".ws-controls button.inline-tab-item")
            self.assertEqual(p1h_btn.get_attribute("aria-pressed"), "false")
            self.assertFalse(p1h_btn.evaluate("el => el.classList.contains('is-active')"))
            p1h_btn.click()
            p1h_btn = page.locator(".ws-controls button.inline-tab-item")
            self.assertEqual(p1h_btn.get_attribute("aria-pressed"), "true")
            self.assertTrue(p1h_btn.evaluate("el => el.classList.contains('is-active')"))
            self.assertEqual(self._metrics(page)[1:], ["2.0 h", "¥60.00"])

            # Create a new shift in the current month via topbar create button
            page.locator("#primary-create-btn").click()
            page.wait_for_selector("#inspector:not(.hidden)")
            self.assertEqual(page.locator("#inspector-course-start-time").input_value(), "14:30")
            self.assertEqual(page.locator("#inspector-course-end-time").input_value(), "17:30")
            page.locator("#inspector-course-name").fill("教务处排班")
            self._save_inspector(page)

            # Immediately reflects new shift (+3.0h) and preserves user overrides
            self.assertEqual(page.locator(".shift-row").count(), 2)
            self.assertEqual(self._metrics(page)[1:], ["5.0 h", "¥150.00"])
            self.assertEqual(page.locator(".wage-input").input_value(), "30")
            self.assertEqual(
                page.locator(".ws-controls button.inline-tab-item").get_attribute("aria-pressed"),
                "true",
            )
            self.assertTrue(
                page.locator(".ws-controls button.inline-tab-item").evaluate(
                    "el => el.classList.contains('is-active')"
                )
            )

            # Edit shift-1 end time from 12:00 to 13:00 (+1.0h)
            page.locator('.shift-row[data-course-id="shift-1"]').click()
            page.wait_for_selector("#inspector:not(.hidden)")
            page.locator("#inspector-course-end-time").fill("13:00")
            page.locator("#inspector-course-end-time").dispatch_event("change")
            self._save_inspector(page)
            self.assertEqual(self._metrics(page)[1:], ["6.0 h", "¥180.00"])

            # Delete shift-1 and confirm it vanishes immediately without any ghost '排班' row
            page.locator('.shift-row[data-course-id="shift-1"]').click()
            page.wait_for_selector("#inspector:not(.hidden)")
            page.locator("#inspector-footer button", has_text="删除课程").click()
            page.locator("#inspector-footer button", has_text="确认删除").click()
            self._wait_inspector_closed(page)

            self.assertEqual(page.locator(".shift-row").count(), 1)
            self.assertEqual(page.locator('.shift-row[data-course-id="shift-1"]').count(), 0)
            self.assertIn("教务处排班", page.locator(".shift-row").inner_text())
            self.assertEqual(self._metrics(page)[1:], ["3.0 h", "¥90.00"])
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_semester_switch_invalidates_cache_and_ignores_default_semester_cache(self) -> None:
        context, page, errors = self._open_workstudy_page()
        try:
            self.assertEqual(errors, [])
            self.assertIn("图书馆值班", page.locator(".shift-row").inner_text())
            self.assertEqual(self._metrics(page)[1:], ["2.0 h", "¥50.00"])

            # Switch to sem-2
            page.locator(".semester-select").select_option("sem-2")
            self.assertEqual(page.locator(".shift-row").count(), 1)
            self.assertIn("实验室值班", page.locator(".shift-row").inner_text())
            self.assertEqual(self._metrics(page)[1:], ["4.0 h", "¥100.00"])

            # Trigger sync button; server returns workStudy for default sem-1, but sem-2 view must still compute locally
            sync_btn = page.locator("#topbar-sync-btn")
            if sync_btn.count() > 0:
                sync_btn.click()
                page.wait_for_timeout(300)
            self.assertIn("实验室值班", page.locator(".shift-row").inner_text())
            self.assertEqual(self._metrics(page)[1:], ["4.0 h", "¥100.00"])
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_cached_workstudy_with_missing_course_falls_back_locally(self) -> None:
        self.server.include_ghost_shift = True
        context, page, errors = self._open_workstudy_page()
        try:
            self.assertEqual(errors, [])
            self.assertEqual(page.locator(".shift-row").count(), 1)
            self.assertEqual(
                page.locator('.shift-row[data-course-id="ghost-deleted-shift"]').count(), 0
            )
            self.assertIn("图书馆值班", page.locator(".shift-row").inner_text())
            self.assertEqual(self._metrics(page)[1:], ["2.0 h", "¥50.00"])
        finally:
            context.close()

    def test_create_shift_in_viewed_month_via_all_three_entry_points(self) -> None:
        today = datetime.date.today()
        next_y, next_m = _shift_year_month(today.year, today.month, 1)
        expected_prefix = f"{next_y:04d}-{next_m:02d}-"

        context, page, errors = self._open_workstudy_page()
        try:
            self.assertEqual(errors, [])
            # Navigate to next month
            page.keyboard.press("]")
            page.wait_for_selector("#empty-new-shift-btn")

            # 1) Empty-state '+ 新增排班' button
            page.locator("#empty-new-shift-btn").click()
            page.wait_for_selector("#inspector:not(.hidden)")
            self.assertEqual(len(self._selected_weeks(page)), 1)
            self.assertEqual(page.locator("#inspector-context-notice").count(), 0)
            page.locator("#inspector-course-name").fill("下月排班-空态")
            self._save_inspector(page)

            self.assertEqual(page.locator(".shift-row").count(), 1)
            first_date = page.locator(".shift-row").first.get_attribute("data-shift-date")
            self.assertIsNotNone(first_date)
            self.assertTrue(first_date.startswith(expected_prefix), first_date)

            # 2) Topbar '#primary-create-btn'
            page.locator("#primary-create-btn").click()
            page.wait_for_selector("#inspector:not(.hidden)")
            page.locator("#inspector-course-name").fill("下月排班-顶栏")
            self._save_inspector(page)
            self.assertEqual(page.locator(".shift-row").count(), 2)

            # 3) Keyboard shortcut 'N'
            page.keyboard.press("n")
            page.wait_for_selector("#inspector:not(.hidden)")
            page.locator("#inspector-course-name").fill("下月排班-快捷键")
            self._save_inspector(page)
            self.assertEqual(page.locator(".shift-row").count(), 3)

            shift_dates = page.locator(".shift-row").evaluate_all(
                "els => els.map(e => e.dataset.shiftDate)"
            )
            for dt_str in shift_dates:
                self.assertTrue(dt_str.startswith(expected_prefix), dt_str)

            # Verify timetable creation remains anchored to state.currentWeek (week 3)
            page.locator('#nav-list .nav-item[data-view="timetable"]').click()
            page.wait_for_selector("#topbar-left .week-label")
            page.keyboard.press("n")
            page.wait_for_selector("#inspector:not(.hidden)")
            self.assertEqual(page.locator("#inspector-context-notice").count(), 0)
            page.locator("#inspector button", has_text="仅本周").click()
            self.assertEqual(self._selected_weeks(page), [3])
            self.assertEqual(errors, [])
        finally:
            context.close()

    def test_out_of_range_month_falls_back_gracefully_with_inspector_notice(self) -> None:
        context, page, errors = self._open_workstudy_page()
        try:
            self.assertEqual(errors, [])
            # Navigate 8 months ahead (beyond 20-week semester)
            for _ in range(8):
                page.keyboard.press("]")
            page.wait_for_selector("#empty-new-shift-btn")
            page.locator("#empty-new-shift-btn").click()
            page.wait_for_selector("#inspector:not(.hidden)")

            notice = page.locator("#inspector-context-notice")
            self.assertEqual(notice.count(), 1)
            self.assertIn("第 20 周", notice.inner_text())
            self.assertEqual(self._selected_weeks(page), [20])
            self.assertEqual(page.locator("#inspector-course-day").input_value(), "7")

            # Dismiss notice
            notice.locator("button", has_text="知道了").click()
            self.assertEqual(page.locator("#inspector-context-notice").count(), 0)
            page.keyboard.press("Escape")
            self._wait_inspector_closed(page)

            # Navigate 12 months back (before semester start)
            for _ in range(12):
                page.keyboard.press("[")
            page.wait_for_selector("#empty-new-shift-btn")
            page.locator("#empty-new-shift-btn").click()
            page.wait_for_selector("#inspector:not(.hidden)")

            notice = page.locator("#inspector-context-notice")
            self.assertEqual(notice.count(), 1)
            self.assertIn("第 1 周", notice.inner_text())
            self.assertEqual(self._selected_weeks(page), [1])
            self.assertEqual(page.locator("#inspector-course-day").input_value(), "1")
            self.assertEqual(errors, [])
        finally:
            context.close()


if __name__ == "__main__":
    unittest.main()
