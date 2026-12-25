#!/usr/bin/env python3
"""Playwright E2E tests for LAN Web overlap clustering and cross-view synced events."""

from __future__ import annotations

import datetime
import http.server
import json
import pathlib
import socketserver
import threading
import unittest
from typing import ClassVar
from urllib.parse import urlparse

from playwright.sync_api import sync_playwright

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
LANWEB_APP_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "lanweb" / "app"

STRICT_CSP = (
    "default-src 'none'; "
    "script-src 'self'; "
    "style-src 'self'; "
    "img-src 'self' data:; "
    "connect-src 'self'; "
    "font-src 'self'; "
    "frame-ancestors 'none'; "
    "base-uri 'none'; "
    "form-action 'self'"
)


def _build_overlap_and_events_payload(*, include_third_collision: bool = False) -> dict:
    today = datetime.date.today()
    monday = today - datetime.timedelta(days=today.weekday())
    wednesday = monday + datetime.timedelta(days=2)
    friday = monday + datetime.timedelta(days=4)
    start_date = (monday - datetime.timedelta(days=14)).isoformat()
    now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)

    records: list[dict] = [
        {
            "id": "sem-1",
            "kind": "Semester",
            "updatedAt": now_ms,
            "data": {
                "_t": "semester",
                "id": "sem-1",
                "name": "2026 秋季学期",
                "week1Monday": start_date,
                "startDate": start_date,
                "totalWeeks": 20,
                "isCurrent": True,
            },
        }
    ]

    courses = [
        {
            "id": "c-mon-1",
            "name": "高等数学",
            "teacher": "张老师",
            "room": "教2-101",
            "dayOfWeek": 1,
            "startPeriod": 1,
            "endPeriod": 2,
            "weeks": [1, 2, 3, 4, 5],
            "semesterId": "sem-1",
            "colorIndex": 0,
            "kind": "NORMAL",
        },
        {
            "id": "c-wed-1a",
            "name": "大学物理实验",
            "teacher": "赵老师",
            "room": "实验楼A302",
            "dayOfWeek": 3,
            "startPeriod": 1,
            "endPeriod": 2,
            "weeks": [1, 2, 3, 4, 5],
            "semesterId": "sem-1",
            "colorIndex": 3,
            "kind": "NORMAL",
        },
        {
            "id": "c-wed-1b",
            "name": "数据结构期中",
            "teacher": "王老师",
            "room": "实验楼B201",
            "dayOfWeek": 3,
            "startPeriod": 1,
            "endPeriod": 2,
            "weeks": [1, 2, 3, 4, 5],
            "semesterId": "sem-1",
            "colorIndex": 2,
            "kind": "EXAM",
        },
        {
            "id": "c-fri-5",
            "name": "计算机网络",
            "teacher": "陈老师",
            "room": "教3-402",
            "dayOfWeek": 5,
            "startPeriod": 5,
            "endPeriod": 6,
            "weeks": [1, 2, 3, 4, 5],
            "semesterId": "sem-1",
            "colorIndex": 4,
            "kind": "NORMAL",
        },
    ]
    for course in courses:
        records.append(
            {
                "id": course["id"],
                "kind": "Course",
                "updatedAt": now_ms,
                "data": {"_t": "course", **course},
            }
        )

    events = [
        # Timed manual exam on today's date (periods 5-6: 13:50-15:20)
        {
            "id": "ev-exam-today",
            "title": "微积分随堂测验",
            "start": f"{today.isoformat()}T13:50",
            "end": f"{today.isoformat()}T15:20",
            "allDay": False,
            "location": "教4-108",
            "note": "闭卷考试",
            "colorIndex": 6,
            "category": "手动考试",
            "remindMinutes": 15,
            "remindMinutesList": [15],
            "recurrence": None,
            "kind": "EXAM",
            "source": "MANUAL",
        },
        # Erke imported all-day campus activity on today
        {
            "id": "ev-erke-allday",
            "title": "创新创业讲座 · 第二课堂",
            "start": f"{today.isoformat()}T00:00",
            "end": f"{today.isoformat()}T23:59",
            "allDay": True,
            "location": "大学生活动中心",
            "note": "校团委 · +1.0学时",
            "colorIndex": 1,
            "category": "第二课堂",
            "remindMinutes": 30,
            "remindMinutesList": [30],
            "recurrence": None,
            "kind": "NORMAL",
            "source": "IMPORT",
        },
        # Erke imported >180min long activity on Friday (should route to all-day strip)
        {
            "id": "ev-erke-long",
            "title": "志愿服务打卡",
            "start": f"{friday.isoformat()}T09:00",
            "end": f"{friday.isoformat()}T13:00",
            "allDay": False,
            "location": "校门广场",
            "note": "青协",
            "colorIndex": 0,
            "category": "志愿服务",
            "remindMinutes": 30,
            "remindMinutesList": [30],
            "recurrence": None,
            "kind": "NORMAL",
            "source": "IMPORT",
        },
        # Out-of-hours timed event (21:30-22:30, after period 12 -> all-day strip with HH:mm)
        {
            "id": "ev-late-meeting",
            "title": "晚间社团复盘",
            "start": f"{monday.isoformat()}T21:30",
            "end": f"{monday.isoformat()}T22:30",
            "allDay": False,
            "location": "线上会议",
            "note": "",
            "colorIndex": 5,
            "category": "社团",
            "remindMinutes": None,
            "remindMinutesList": [],
            "recurrence": None,
            "kind": "NORMAL",
            "source": "MANUAL",
        },
        # Recurring weekly event (Mon & Thu periods 10-11: 18:30-20:00)
        {
            "id": "ev-recurring-club",
            "title": "算法集训",
            "start": f"{(monday - datetime.timedelta(days=7)).isoformat()}T18:30",
            "end": f"{(monday - datetime.timedelta(days=7)).isoformat()}T20:00",
            "allDay": False,
            "location": "实验楼C101",
            "note": "每周一四",
            "colorIndex": 7,
            "category": "竞赛",
            "remindMinutes": 10,
            "remindMinutesList": [10],
            "recurrence": {
                "freq": "WEEKLY",
                "interval": 1,
                "byDays": [1, 4],
                "until": (monday + datetime.timedelta(days=30)).isoformat(),
                "count": None,
                "exDates": [],
            },
            "kind": "NORMAL",
            "source": "MANUAL",
        },
    ]

    if include_third_collision:
        events.append(
            {
                "id": "ev-wed-collision",
                "title": "英语口语抽测",
                "start": f"{wednesday.isoformat()}T08:30",
                "end": f"{wednesday.isoformat()}T10:00",
                "allDay": False,
                "location": "外语楼205",
                "note": "",
                "colorIndex": 6,
                "category": "抽测",
                "remindMinutes": 15,
                "remindMinutesList": [15],
                "recurrence": None,
                "kind": "EXAM",
                "source": "MANUAL",
            }
        )

    for ev in events:
        records.append(
            {
                "id": ev["id"],
                "kind": "Event",
                "updatedAt": now_ms,
                "data": {"_t": "event", **ev},
            }
        )

    return {
        "cursor": 1,
        "more": False,
        "records": records,
        "parcelHighlights": {},
        "workStudy": {"hourlyWage": 25, "onePeriodOneHour": False},
    }


class _OverlapMockHandler(http.server.BaseHTTPRequestHandler):
    payload_factory = staticmethod(
        lambda: _build_overlap_and_events_payload(include_third_collision=False)
    )
    pushed_records: ClassVar[list[dict]] = []

    def log_message(self, format: str, *args) -> None:
        return

    def _send_bytes(self, body: bytes, content_type: str, status: int = 200) -> None:
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Content-Security-Policy", STRICT_CSP)
        self.end_headers()
        self.wfile.write(body)

    def _send_json(self, payload: dict, status: int = 200) -> None:
        self._send_bytes(
            json.dumps(payload).encode("utf-8"), "application/json; charset=utf-8", status
        )

    def do_GET(self) -> None:
        path = urlparse(self.path).path
        if path in ("/app/", "/app/index.html"):
            self._send_bytes(
                (LANWEB_APP_DIR / "index.html").read_bytes(), "text/html; charset=utf-8"
            )
        elif path == "/app/styles.css":
            self._send_bytes(
                (LANWEB_APP_DIR / "styles.css").read_bytes(), "text/css; charset=utf-8"
            )
        elif path == "/app/app.js":
            self._send_bytes(
                (LANWEB_APP_DIR / "app.js").read_bytes(), "application/javascript; charset=utf-8"
            )
        elif path == "/favicon.ico":
            self.send_response(204)
            self.end_headers()
        elif path == "/api/v1/mode":
            self._send_json({"mode": "lan", "version": "test"})
        elif path == "/api/v1/me":
            self._send_json({"username": "TestUser"})
        elif path == "/api/v1/sync/pull":
            self._send_json(self.payload_factory())
        else:
            self.send_error(404)

    def do_POST(self) -> None:
        path = urlparse(self.path).path
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(length) if length else b"{}"
        if path == "/api/v1/sync/push":
            body = json.loads(raw.decode("utf-8"))
            recs = body.get("records", [])
            type(self).pushed_records.extend(recs)
            self._send_json({"cursor": 2, "accepted": [r["id"] for r in recs], "rejected": []})
        else:
            self.send_error(404)


class _ReusableTCPServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True


class LanWebOverlapAndEventsTest(unittest.TestCase):
    server: _ReusableTCPServer
    server_thread: threading.Thread
    base_url: str
    pw_ctx = None
    browser = None

    @classmethod
    def setUpClass(cls) -> None:
        cls.server = _ReusableTCPServer(("127.0.0.1", 0), _OverlapMockHandler)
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

    def _open_app(self, *, viewport: dict[str, int], include_third_collision: bool = False):
        _OverlapMockHandler.pushed_records = []
        _OverlapMockHandler.payload_factory = staticmethod(
            lambda: _build_overlap_and_events_payload(
                include_third_collision=include_third_collision
            )
        )
        context = self.browser.new_context(viewport=viewport)
        context.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page = context.new_page()
        page_errors: list[str] = []
        console_errors: list[str] = []
        page.on("pageerror", lambda exc: page_errors.append(str(exc)))
        page.on(
            "console",
            lambda msg: (
                console_errors.append(msg.text)
                if msg.type == "error" or "Content Security Policy" in msg.text
                else None
            ),
        )
        page.goto(self.base_url, wait_until="domcontentloaded")
        page.locator(".tt-grid .course-block").first.wait_for(state="visible", timeout=5000)
        return context, page, page_errors, console_errors

    def test_desktop_side_by_side_overlap_and_zero_csp_violations(self) -> None:
        context, page, page_errors, console_errors = self._open_app(
            viewport={"width": 1280, "height": 800}, include_third_collision=False
        )
        try:
            card_a = page.locator('.tt-grid .course-block[data-course-id="c-wed-1a"]')
            card_b = page.locator('.tt-grid .course-block[data-course-id="c-wed-1b"]')
            self.assertEqual(card_a.count(), 1)
            self.assertEqual(card_b.count(), 1)
            self.assertEqual(card_a.get_attribute("data-lanes"), "2")
            self.assertEqual(card_b.get_attribute("data-lanes"), "2")
            self.assertEqual(
                {card_a.get_attribute("data-lane"), card_b.get_attribute("data-lane")}, {"0", "1"}
            )

            box_a = card_a.bounding_box()
            box_b = card_b.bounding_box()
            self.assertIsNotNone(box_a)
            self.assertIsNotNone(box_b)
            left_box, right_box = sorted([box_a, box_b], key=lambda b: b["x"])
            self.assertLessEqual(left_box["x"] + left_box["width"], right_box["x"] + 1.0)

            # Both cards are independently keyboard focusable and clickable
            card_a.focus()
            self.assertEqual(
                page.evaluate("() => document.activeElement?.dataset?.courseId"), "c-wed-1a"
            )
            card_b.focus()
            self.assertEqual(
                page.evaluate("() => document.activeElement?.dataset?.courseId"), "c-wed-1b"
            )

            card_b.click()
            page.locator("#inspector").wait_for(state="visible")
            self.assertEqual(page.locator("#inspector-course-name").input_value(), "数据结构期中")

            self.assertEqual(page_errors, [])
            self.assertEqual(console_errors, [])
        finally:
            context.close()

    def test_narrow_viewport_stacked_cluster_peek_and_slot_picker_focus(self) -> None:
        context, page, page_errors, console_errors = self._open_app(
            viewport={"width": 768, "height": 900}, include_third_collision=True
        )
        try:
            # 3 colliding entries on Wednesday periods 1-2 collapse to 1 stacked anchor card
            wed_blocks = page.locator('.tt-grid .course-block[data-day="3"][data-start="1"]')
            self.assertEqual(wed_blocks.count(), 1)
            anchor = wed_blocks.first
            self.assertEqual(anchor.get_attribute("data-stacked"), "true")
            self.assertEqual(anchor.get_attribute("data-overlap-count"), "3")
            self.assertEqual(anchor.locator('[data-overlap-badge="true"]').inner_text(), "+2")
            self.assertGreaterEqual(
                page.locator('.tt-grid .tt-stack-peek[data-day="3"]').count(), 1
            )

            # Click anchor card -> opens accessible slot-picker modal
            anchor.click()
            modal = page.locator("#slot-picker-modal")
            modal.wait_for(state="visible")
            items = modal.locator(".slot-picker-item")
            self.assertEqual(items.count(), 3)
            self.assertTrue(
                page.evaluate(
                    "() => document.getElementById('slot-picker-modal').contains(document.activeElement)"
                )
            )

            # Escape closes modal and restores focus to anchor card
            page.keyboard.press("Escape")
            modal.wait_for(state="hidden")
            self.assertEqual(
                page.evaluate("() => document.activeElement?.dataset?.stacked"), "true"
            )

            # Re-open modal and select the hidden timed exam event -> opens event inspector
            anchor.click()
            modal.wait_for(state="visible")
            modal.locator('.slot-picker-item[data-slot-entry-id="ev-wed-collision"]').click()
            modal.wait_for(state="hidden")
            page.locator("#inspector").wait_for(state="visible")
            self.assertEqual(page.locator("#inspector-title").inner_text(), "日程详情")
            self.assertEqual(page.locator("#inspector-event-title").input_value(), "英语口语抽测")

            # Closing inspector restores focus to stacked anchor card
            page.locator("#inspector-close-btn").click()
            page.locator("#inspector").wait_for(state="hidden")
            self.assertEqual(
                page.evaluate("() => document.activeElement?.dataset?.stacked"), "true"
            )

            self.assertEqual(page_errors, [])
            self.assertEqual(console_errors, [])
        finally:
            context.close()

    def test_cross_view_synced_events_and_inspector_edit_delete(self) -> None:
        context, page, page_errors, console_errors = self._open_app(
            viewport={"width": 1280, "height": 800}, include_third_collision=False
        )
        try:
            # 1. Timetable: timed exam in grid, all-day & >180m & out-of-hours in .tt-allday-row, recurring weekly event expanded
            timed_exam = page.locator('.tt-grid .course-block[data-event-id="ev-exam-today"]')
            self.assertEqual(timed_exam.count(), 1)
            self.assertIn("微积分随堂测验", timed_exam.inner_text())
            self.assertIn("考试", timed_exam.inner_text())

            allday_erke = page.locator('.tt-allday-row [data-event-id="ev-erke-allday"]')
            self.assertEqual(allday_erke.count(), 1)
            allday_long = page.locator('.tt-allday-row [data-event-id="ev-erke-long"]')
            self.assertEqual(allday_long.count(), 1)
            late_fallback = page.locator('.tt-allday-row [data-event-id="ev-late-meeting"]')
            self.assertEqual(late_fallback.count(), 1)
            self.assertIn("21:30-22:30", late_fallback.inner_text())

            # Recurring Mon & Thu event produces 2 occurrences in the active week
            self.assertEqual(
                page.locator('.tt-grid .course-block[data-event-id="ev-recurring-club"]').count(), 2
            )

            # 2. Today view: all-day strip + timed exam in chronological timeline
            page.locator('#nav-list .nav-item[data-view="today"]').click()
            page.locator(".today-allday-strip").wait_for(state="visible")
            self.assertEqual(
                page.locator('.today-allday-strip [data-event-id="ev-erke-allday"]').count(), 1
            )
            self.assertEqual(
                page.locator('.timeline-list [data-event-id="ev-exam-today"]').count(), 1
            )

            # 3. Tasks view -> exam tab includes synced EventKind.EXAM
            page.locator('#nav-list .nav-item[data-view="tasks"]').click()
            page.locator('.seg-option:has-text("考试")').click()
            exam_row = page.locator('.event-exam-row[data-event-id="ev-exam-today"]')
            exam_row.wait_for(state="visible")
            self.assertIn("微积分随堂测验", exam_row.inner_text())
            self.assertIn("考试", exam_row.inner_text())

            # 4. Edit event in inspector -> pushes valid Event wire record
            exam_row.locator(".todo-row-trigger").click()
            page.locator("#inspector").wait_for(state="visible")
            page.locator("#inspector-event-title").fill("微积分期中测验（已改）")
            page.locator("#inspector-event-location").fill("教4-208")
            page.locator("#inspector-event-save-btn").click()
            page.locator("#inspector").wait_for(state="hidden")

            self.assertEqual(len(_OverlapMockHandler.pushed_records), 1)
            pushed = _OverlapMockHandler.pushed_records[0]
            self.assertEqual(pushed["kind"], "Event")
            self.assertEqual(pushed["data"]["_t"], "event")
            self.assertEqual(pushed["data"]["title"], "微积分期中测验（已改）")
            self.assertEqual(pushed["data"]["location"], "教4-208")
            self.assertIsNone(pushed["deletedAt"])
            self.assertIn("微积分期中测验（已改）", exam_row.inner_text())

            # 5. Delete event in inspector -> pushes valid tombstone & removes from view
            exam_row.locator(".todo-row-trigger").click()
            page.locator("#inspector").wait_for(state="visible")
            page.locator('[data-focus-key="inspector-event-delete-trigger"]').click()
            page.locator('[data-focus-key="inspector-event-delete-confirm"]').click()
            page.locator("#inspector").wait_for(state="hidden")

            self.assertEqual(len(_OverlapMockHandler.pushed_records), 2)
            deleted_rec = _OverlapMockHandler.pushed_records[1]
            self.assertEqual(deleted_rec["kind"], "Event")
            self.assertEqual(deleted_rec["data"]["_t"], "event")
            self.assertIsNotNone(deleted_rec["deletedAt"])
            self.assertEqual(
                page.locator('.event-exam-row[data-event-id="ev-exam-today"]').count(), 0
            )

            self.assertEqual(page_errors, [])
            self.assertEqual(console_errors, [])
        finally:
            context.close()


if __name__ == "__main__":
    unittest.main()
