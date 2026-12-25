#!/usr/bin/env python3
"""Playwright accessibility and focus-order tests for LAN Web weekly timetable."""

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


def _build_sync_payload(
    semester_count: int = 1,
    include_courses: bool = True,
    include_cancelled: bool = False,
    extra_courses: list[dict] | None = None,
    extra_exceptions: list[dict] | None = None,
    include_tasks: bool = False,
) -> dict:
    # Align semester start to Monday 14 days ago so currentWeek is week 3 and today is highlighted.
    today = datetime.date.today()
    monday_this_week = today - datetime.timedelta(days=today.weekday())
    start_date = (monday_this_week - datetime.timedelta(days=14)).isoformat()
    now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)

    records: list[dict] = []
    if semester_count >= 1:
        records.append(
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
            }
        )
    if semester_count >= 2:
        records.append(
            {
                "id": "sem-2",
                "kind": "Semester",
                "updatedAt": now_ms,
                "data": {
                    "_t": "semester",
                    "id": "sem-2",
                    "name": "2027 春季学期",
                    "startDate": (monday_this_week + datetime.timedelta(days=140)).isoformat(),
                    "totalWeeks": 18,
                    "isCurrent": False,
                },
            }
        )

    if include_courses and semester_count >= 1:
        # Deliberately unsorted to verify chronological sorting (dayOfWeek asc, startPeriod asc).
        courses = [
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
            {
                "id": "c-mon-3",
                "name": "线性代数",
                "teacher": "李老师",
                "room": "教1-205",
                "dayOfWeek": 1,
                "startPeriod": 3,
                "endPeriod": 4,
                "weeks": [1, 2, 3, 4, 5],
                "semesterId": "sem-1",
                "colorIndex": 1,
                "kind": "NORMAL",
            },
            {
                "id": "c-wed-1",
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
                "id": "c-tue-7",
                "name": "图书馆值班",
                "teacher": "",
                "room": "主馆二楼",
                "dayOfWeek": 2,
                "startPeriod": 7,
                "endPeriod": 8,
                "weeks": [1, 2, 3, 4, 5],
                "semesterId": "sem-1",
                "colorIndex": 5,
                "kind": "SHIFT",
            },
        ]
        if include_cancelled:
            courses.append(
                {
                    "id": "c-thu-3",
                    "name": "操作系统",
                    "teacher": "赵老师",
                    "room": "教4-108",
                    "dayOfWeek": 4,
                    "startPeriod": 3,
                    "endPeriod": 4,
                    "weeks": [1, 2, 3, 4, 5],
                    "semesterId": "sem-1",
                    "colorIndex": 3,
                    "kind": "NORMAL",
                }
            )
            records.append(
                {
                    "id": "ex-thu-3-w1",
                    "kind": "CourseException",
                    "updatedAt": now_ms,
                    "data": {
                        "_t": "courseException",
                        "id": "ex-thu-3-w1",
                        "courseId": "c-thu-3",
                        "week": 1,
                        "type": "CANCEL",
                    },
                }
            )
        if extra_courses:
            courses.extend(extra_courses)
        if extra_exceptions:
            for ex in extra_exceptions:
                records.append(
                    {
                        "id": ex["id"],
                        "kind": "CourseException",
                        "updatedAt": now_ms,
                        "data": {"_t": "courseException", **ex},
                    }
                )
        for course in courses:
            records.append(
                {
                    "id": course["id"],
                    "kind": "Course",
                    "updatedAt": now_ms,
                    "data": {"_t": "course", **course},
                }
            )

    if include_tasks:
        records.append(
            {
                "id": "task-1",
                "kind": "Task",
                "updatedAt": now_ms,
                "data": {
                    "_t": "task",
                    "id": "task-1",
                    "title": "完成高数作业",
                    "done": False,
                    "dropped": False,
                    "priority": 1,
                    "updatedAt": now_ms,
                },
            }
        )

    return {
        "cursor": 1,
        "more": False,
        "records": records,
        "parcelHighlights": {},
        "workStudy": {"hourlyWage": 25, "onePeriodOneHour": False},
    }


class _ConfigurableMockHandler(http.server.BaseHTTPRequestHandler):
    payload_factory = staticmethod(lambda: _build_sync_payload(1, True))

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
            self._send_json(self.payload_factory())
        else:
            self.send_error(404)

    def do_POST(self) -> None:
        path = urlparse(self.path).path
        length = int(self.headers.get("Content-Length", "0"))
        if length:
            self.rfile.read(length)
        if path == "/api/v1/sync/push":
            self._send_json({"cursor": 2})
        else:
            self.send_error(404)


class _ReusableTCPServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True


class LanWebTimetableA11yTest(unittest.TestCase):
    server: _ReusableTCPServer
    server_thread: threading.Thread
    base_url: str
    pw_ctx = None
    browser = None

    @classmethod
    def setUpClass(cls) -> None:
        cls.server = _ReusableTCPServer(("127.0.0.1", 0), _ConfigurableMockHandler)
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

    def _open_timetable(
        self,
        *,
        viewport: dict[str, int],
        semester_count: int = 1,
        include_courses: bool = True,
        include_cancelled: bool = False,
        extra_courses: list[dict] | None = None,
        extra_exceptions: list[dict] | None = None,
        include_tasks: bool = False,
    ) -> tuple:
        _ConfigurableMockHandler.payload_factory = staticmethod(
            lambda: _build_sync_payload(
                semester_count,
                include_courses,
                include_cancelled=include_cancelled,
                extra_courses=extra_courses,
                extra_exceptions=extra_exceptions,
                include_tasks=include_tasks,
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
            lambda msg: console_errors.append(msg.text) if msg.type == "error" else None,
        )
        page.goto(self.base_url, wait_until="networkidle")
        page.wait_for_selector("#app-shell:not(.hidden)")
        page.wait_for_selector(".tt-grid")
        return context, page, page_errors, console_errors

    def _audit_headings_and_overflow(self, page) -> dict:
        return page.evaluate(
            """() => {
                const isVisible = (el) => {
                    if (el.closest('[hidden], .hidden')) return false;
                    const style = getComputedStyle(el);
                    return style.display !== 'none' && style.visibility !== 'hidden';
                };
                const headings = Array.from(document.querySelectorAll('h1, h2, h3, h4, h5, h6'))
                    .filter(isVisible)
                    .map((el) => ({
                        tag: el.tagName,
                        level: Number(el.tagName[1]),
                        id: el.id || '',
                        text: el.textContent.trim(),
                    }));
                const h1s = headings.filter((h) => h.level === 1);
                let headingSkips = 0;
                for (let i = 1; i < headings.length; i += 1) {
                    if (headings[i].level - headings[i - 1].level > 1) headingSkips += 1;
                }
                const topbarH1s = Array.from(document.querySelectorAll('#topbar-left h1')).map((el) => ({
                    id: el.id,
                    text: el.textContent.trim(),
                }));
                const positiveTabindex = Array.from(document.querySelectorAll('#app-shell [tabindex]'))
                    .filter((el) => Number(el.getAttribute('tabindex')) > 0)
                    .length;
                return {
                    headingsCount: headings.length,
                    h1Count: h1s.length,
                    headingSkips,
                    topbarH1s,
                    positiveTabindex,
                    scrollWidth: document.documentElement.scrollWidth,
                    innerWidth: window.innerWidth,
                    horizontalOverflow: document.documentElement.scrollWidth > window.innerWidth,
                };
            }"""
        )

    def test_h1_present_for_zero_one_and_multiple_semesters_on_desktop_and_mobile(self) -> None:
        viewports = [
            ("desktop", {"width": 1280, "height": 800}),
            ("mobile", {"width": 320, "height": 640}),
        ]
        for label, vp in viewports:
            for sem_count in (0, 1, 2):
                with self.subTest(viewport=label, semesters=sem_count):
                    context, page, page_errors, console_errors = self._open_timetable(
                        viewport=vp,
                        semester_count=sem_count,
                        include_courses=(sem_count > 0),
                    )
                    try:
                        self.assertEqual(page_errors, [])
                        self.assertEqual(console_errors, [])
                        audit = self._audit_headings_and_overflow(page)
                        self.assertEqual(audit["h1Count"], 1, audit)
                        self.assertGreaterEqual(audit["headingsCount"], 1, audit)
                        self.assertEqual(audit["headingSkips"], 0, audit)
                        self.assertEqual(len(audit["topbarH1s"]), 1, audit)
                        self.assertEqual(audit["topbarH1s"][0]["id"], "timetable-heading")
                        self.assertIn("周课表", audit["topbarH1s"][0]["text"])
                        self.assertIn("第", audit["topbarH1s"][0]["text"])
                        self.assertEqual(audit["positiveTabindex"], 0)
                        self.assertFalse(audit["horizontalOverflow"], audit)

                        scroll_wrap_labelledby = page.locator(
                            ".timetable-scroll-wrap"
                        ).get_attribute("aria-labelledby")
                        self.assertEqual(scroll_wrap_labelledby, "timetable-heading")

                        if os.environ.get("CAPTURE_SHOTS") == "1" and sem_count == 1:
                            shot_path = (
                                f"/tmp/lanweb-timetable-{label}-{vp['width']}x{vp['height']}.png"
                            )
                            page.screenshot(path=shot_path, full_page=False)
                    finally:
                        context.close()

    def test_course_blocks_sorted_before_empty_slots_with_aria_labels_and_grid_layout(self) -> None:
        context, page, page_errors, console_errors = self._open_timetable(
            viewport={"width": 1280, "height": 800},
            semester_count=1,
            include_courses=True,
            include_cancelled=True,
        )
        try:
            self.assertEqual(page_errors, [])
            self.assertEqual(console_errors, [])

            # Verify today column highlight is rendered
            self.assertEqual(page.locator(".tt-grid .tt-today-col").count(), 1)

            # Verify DOM order: all .course-block elements (regular and cancelled) precede all .tt-empty-slot elements
            grid_buttons = page.evaluate(
                """() => {
                    const getVisibleText = (root) => {
                        const chunks = [];
                        const walk = (node) => {
                            if (node.nodeType === Node.TEXT_NODE) {
                                const t = node.textContent.trim();
                                if (t) chunks.push(t);
                                return;
                            }
                            if (node.nodeType !== Node.ELEMENT_NODE) return;
                            if (node.getAttribute('aria-hidden') === 'true') return;
                            if (node.classList.contains('sr-only')) return;
                            const style = getComputedStyle(node);
                            if (style.display === 'none' || style.visibility === 'hidden') return;
                            for (const child of node.childNodes) walk(child);
                        };
                        walk(root);
                        return chunks.join(' ').replace(/\\s+/g, ' ').trim();
                    };
                    return Array.from(document.querySelectorAll('.tt-grid > button')).map((btn) => ({
                        isCourse: btn.classList.contains('course-block'),
                        isCancelled: btn.classList.contains('is-cancelled'),
                        isEmpty: btn.classList.contains('tt-empty-slot'),
                        day: Number(btn.dataset.day),
                        start: Number(btn.dataset.start),
                        span: Number(btn.dataset.span),
                        tabindex: btn.getAttribute('tabindex'),
                        ariaLabel: btn.getAttribute('aria-label') || '',
                        visibleText: getVisibleText(btn),
                        courseId: btn.dataset.courseId || btn.dataset.cancelledCourseId || '',
                    }));
                }"""
            )
            course_buttons = [b for b in grid_buttons if b["isCourse"]]
            regular_course_buttons = [b for b in course_buttons if not b["isCancelled"]]
            cancelled_course_buttons = [b for b in course_buttons if b["isCancelled"]]
            empty_buttons = [b for b in grid_buttons if b["isEmpty"]]
            self.assertEqual(len(regular_course_buttons), 5)
            self.assertEqual(len(cancelled_course_buttons), 1)
            # 84 total slots minus 6 two-period blocks (12 occupied slots) = 72 empty slots
            self.assertEqual(len(empty_buttons), 72)

            first_empty_idx = next(i for i, b in enumerate(grid_buttons) if b["isEmpty"])
            last_course_idx = max(i for i, b in enumerate(grid_buttons) if b["isCourse"])
            self.assertLess(last_course_idx, first_empty_idx)

            # Verify chronological order of regular courses: (dayOfWeek asc, startPeriod asc)
            course_order = [(b["day"], b["start"], b["courseId"]) for b in regular_course_buttons]
            self.assertEqual(
                course_order,
                [
                    (1, 1, "c-mon-1"),
                    (1, 3, "c-mon-3"),
                    (2, 7, "c-tue-7"),
                    (3, 1, "c-wed-1"),
                    (5, 5, "c-fri-5"),
                ],
            )

            # Verify WCAG 2.2 SC 2.5.3 Label in Name: every regular and cancelled card's aria-label
            # starts with its exact normalized visible text and has no empty/trailing separators.
            for btn in course_buttons:
                self.assertTrue(btn["visibleText"], btn)
                self.assertTrue(
                    btn["ariaLabel"].startswith(btn["visibleText"]),
                    f"aria-label {btn['ariaLabel']!r} must start with visible text {btn['visibleText']!r}",
                )
                self.assertNotIn("· ·", btn["ariaLabel"])
                self.assertFalse(btn["ariaLabel"].endswith("·"), btn["ariaLabel"])

            # Verify descriptive aria-labels on regular course blocks
            self.assertIn("周一", regular_course_buttons[0]["ariaLabel"])
            self.assertIn("第 1-2 节", regular_course_buttons[0]["ariaLabel"])
            self.assertIn("高等数学", regular_course_buttons[0]["ariaLabel"])
            self.assertIn("张老师", regular_course_buttons[0]["ariaLabel"])
            self.assertIn("周三", regular_course_buttons[3]["ariaLabel"])
            self.assertIn("考试", regular_course_buttons[3]["ariaLabel"])

            # Verify descriptive aria-label on cancelled ghost card retains room, weekday, and period
            cancelled_label = cancelled_course_buttons[0]["ariaLabel"]
            self.assertIn("操作系统", cancelled_label)
            self.assertIn("已停课", cancelled_label)
            self.assertIn("教4-108", cancelled_label)
            self.assertIn("3-4节", cancelled_label)
            self.assertIn("周四", cancelled_label)
            self.assertIn("第 3-4 节", cancelled_label)

            # Verify visual CSS Grid positioning still reflects day/period coordinates
            mon_p1_box = page.locator('.course-block[data-course-id="c-mon-1"]').bounding_box()
            mon_p3_box = page.locator('.course-block[data-course-id="c-mon-3"]').bounding_box()
            wed_p1_box = page.locator('.course-block[data-course-id="c-wed-1"]').bounding_box()
            self.assertIsNotNone(mon_p1_box)
            self.assertIsNotNone(mon_p3_box)
            self.assertIsNotNone(wed_p1_box)
            self.assertLess(mon_p1_box["y"], mon_p3_box["y"])
            self.assertLess(mon_p1_box["x"], wed_p1_box["x"])
        finally:
            context.close()

    def test_timetable_block_aria_label_edge_cases(self) -> None:
        extra_courses = [
            {
                "id": "c-edge-single-persistent",
                "name": "形势与政策",
                "teacher": "",
                "room": "",
                "dayOfWeek": 6,
                "startPeriod": 9,
                "endPeriod": 9,
                "weeks": [1, 2, 3, 4, 5],
                "semesterId": "sem-1",
                "colorIndex": 6,
                "kind": "NORMAL",
                "remindPersistent": True,
            },
            {
                "id": "c-edge-custom-time",
                "name": "创新实验",
                "teacher": "周老师",
                "room": "工1-301",
                "dayOfWeek": 6,
                "startPeriod": 10,
                "endPeriod": 11,
                "startTime": "19:00",
                "endTime": "21:00",
                "weeks": [1, 2, 3, 4, 5],
                "semesterId": "sem-1",
                "colorIndex": 7,
                "kind": "NORMAL",
            },
            {
                "id": "c-edge-cancelled-noroom",
                "name": "大学体育",
                "teacher": "孙老师",
                "room": "",
                "dayOfWeek": 7,
                "startPeriod": 5,
                "endPeriod": 5,
                "weeks": [1, 2, 3, 4, 5],
                "semesterId": "sem-1",
                "colorIndex": 2,
                "kind": "NORMAL",
            },
        ]
        extra_exceptions = [
            {
                "id": "ex-sun-5-w1",
                "courseId": "c-edge-cancelled-noroom",
                "week": 1,
                "type": "CANCEL",
            }
        ]
        context, page, page_errors, console_errors = self._open_timetable(
            viewport={"width": 1280, "height": 800},
            semester_count=1,
            include_courses=True,
            extra_courses=extra_courses,
            extra_exceptions=extra_exceptions,
        )
        try:
            self.assertEqual(page_errors, [])
            self.assertEqual(console_errors, [])

            cards = page.evaluate(
                """() => {
                    const getVisibleText = (root) => {
                        const chunks = [];
                        const walk = (node) => {
                            if (node.nodeType === Node.TEXT_NODE) {
                                const t = node.textContent.trim();
                                if (t) chunks.push(t);
                                return;
                            }
                            if (node.nodeType !== Node.ELEMENT_NODE) return;
                            if (node.getAttribute('aria-hidden') === 'true') return;
                            if (node.classList.contains('sr-only')) return;
                            const style = getComputedStyle(node);
                            if (style.display === 'none' || style.visibility === 'hidden') return;
                            for (const child of node.childNodes) walk(child);
                        };
                        walk(root);
                        return chunks.join(' ').replace(/\\s+/g, ' ').trim();
                    };
                    const out = {};
                    for (const btn of document.querySelectorAll('.tt-grid > button.course-block')) {
                        const id = btn.dataset.courseId || btn.dataset.cancelledCourseId || '';
                        out[id] = {
                            ariaLabel: btn.getAttribute('aria-label') || '',
                            visibleText: getVisibleText(btn),
                        };
                    }
                    return out;
                }"""
            )

            # Single-period, missing room & teacher, persistent reminder cue preserved after visible prefix
            single = cards["c-edge-single-persistent"]
            self.assertTrue(single["ariaLabel"].startswith(single["visibleText"]), single)
            self.assertEqual(single["ariaLabel"], "形势与政策 9-9节 · 周六 · 第 9 节 · 持续提醒")

            # Custom time range appears once (not duplicated in context)
            custom = cards["c-edge-custom-time"]
            self.assertTrue(custom["ariaLabel"].startswith(custom["visibleText"]), custom)
            self.assertEqual(custom["ariaLabel"].count("19:00-21:00"), 1, custom)
            self.assertEqual(
                custom["ariaLabel"],
                "创新实验 工1-301 19:00-21:00 · 周老师 · 周六 · 第 10-11 节",
            )

            # Cancelled ghost card without room & single-period has no duplicate or trailing separators
            cancelled_noroom = cards["c-edge-cancelled-noroom"]
            self.assertTrue(
                cancelled_noroom["ariaLabel"].startswith(cancelled_noroom["visibleText"]),
                cancelled_noroom,
            )
            self.assertEqual(
                cancelled_noroom["ariaLabel"],
                "大学体育 已停课 5-5节 · 周日 · 第 5 节",
            )
        finally:
            context.close()

    def test_roving_tabindex_keyboard_navigation_and_pointer_click(self) -> None:
        context, page, page_errors, console_errors = self._open_timetable(
            viewport={"width": 1280, "height": 800},
            semester_count=1,
            include_courses=True,
        )
        try:
            self.assertEqual(page_errors, [])
            self.assertEqual(console_errors, [])

            # Exactly one empty slot has tabindex="0"
            self.assertEqual(page.locator('.tt-empty-slot[tabindex="0"]').count(), 1)
            self.assertEqual(page.locator('.tt-empty-slot[tabindex="-1"]').count(), 73)

            # Tab from .timetable-scroll-wrap enters first course block immediately
            page.locator(".timetable-scroll-wrap").focus()
            expected_course_ids = ["c-mon-1", "c-mon-3", "c-tue-7", "c-wed-1", "c-fri-5"]
            for cid in expected_course_ids:
                page.keyboard.press("Tab")
                active = page.evaluate(
                    "() => ({ cls: document.activeElement.className, cid: document.activeElement.dataset.courseId || '' })"
                )
                self.assertIn("course-block", active["cls"])
                self.assertEqual(active["cid"], cid)

            # Next Tab reaches the single active empty slot (Mon Period 5 since Mon P1-4 are occupied)
            page.keyboard.press("Tab")
            active_slot = page.evaluate(
                "() => ({ cls: document.activeElement.className, day: Number(document.activeElement.dataset.day), start: Number(document.activeElement.dataset.start) })"
            )
            self.assertIn("tt-empty-slot", active_slot["cls"])
            self.assertEqual((active_slot["day"], active_slot["start"]), (1, 5))

            # ArrowDown -> (1, 6), ArrowUp -> (1, 5), ArrowRight -> (2, 5), ArrowLeft -> (1, 5)
            page.keyboard.press("ArrowDown")
            self.assertEqual(
                page.evaluate(
                    "() => [Number(document.activeElement.dataset.day), Number(document.activeElement.dataset.start)]"
                ),
                [1, 6],
            )
            self.assertEqual(page.locator('.tt-empty-slot[tabindex="0"]').count(), 1)

            page.keyboard.press("ArrowUp")
            self.assertEqual(
                page.evaluate(
                    "() => [Number(document.activeElement.dataset.day), Number(document.activeElement.dataset.start)]"
                ),
                [1, 5],
            )

            page.keyboard.press("ArrowRight")
            self.assertEqual(
                page.evaluate(
                    "() => [Number(document.activeElement.dataset.day), Number(document.activeElement.dataset.start)]"
                ),
                [2, 5],
            )

            page.keyboard.press("ArrowLeft")
            self.assertEqual(
                page.evaluate(
                    "() => [Number(document.activeElement.dataset.day), Number(document.activeElement.dataset.start)]"
                ),
                [1, 5],
            )

            # End -> (7, 12), Home -> (1, 5)
            page.keyboard.press("End")
            self.assertEqual(
                page.evaluate(
                    "() => [Number(document.activeElement.dataset.day), Number(document.activeElement.dataset.start)]"
                ),
                [7, 12],
            )
            self.assertEqual(page.locator('.tt-empty-slot[tabindex="0"]').count(), 1)

            page.keyboard.press("Home")
            self.assertEqual(
                page.evaluate(
                    "() => [Number(document.activeElement.dataset.day), Number(document.activeElement.dataset.start)]"
                ),
                [1, 5],
            )

            # One more Tab leaves .tt-grid completely (at most one tab stop for all empty slots)
            page.keyboard.press("Tab")
            in_grid = page.evaluate("() => Boolean(document.activeElement.closest('.tt-grid'))")
            self.assertFalse(in_grid)

            # Enter on an empty slot opens the course inspector prefilled for that day/period
            first_empty = page.locator('.tt-empty-slot[tabindex="0"]')
            first_empty.focus()
            page.keyboard.press("Enter")
            page.wait_for_selector("#inspector:not(.hidden)")
            self.assertEqual(page.locator("#inspector-course-day").input_value(), "1")
            self.assertEqual(page.locator("#inspector-course-start-period").input_value(), "5")
            page.keyboard.press("Escape")
            page.wait_for_selector("#inspector.hidden", state="attached")

            # Space on an empty slot also opens the course inspector
            first_empty.focus()
            page.keyboard.press("ArrowRight")
            page.keyboard.press("Space")
            page.wait_for_selector("#inspector:not(.hidden)")
            self.assertEqual(page.locator("#inspector-course-day").input_value(), "2")
            self.assertEqual(page.locator("#inspector-course-start-period").input_value(), "5")
            page.keyboard.press("Escape")
            page.wait_for_selector("#inspector.hidden", state="attached")

            # Pointer click on an empty slot still opens inspector for the clicked day and period
            page.locator('.tt-empty-slot[data-day="4"][data-start="3"]').click()
            page.wait_for_selector("#inspector:not(.hidden)")
            self.assertEqual(page.locator("#inspector-course-day").input_value(), "4")
            self.assertEqual(page.locator("#inspector-course-start-period").input_value(), "3")
            self.assertEqual(page_errors, [])
            self.assertEqual(console_errors, [])
        finally:
            context.close()

    def test_week_scrubber_close_restores_focus_on_enter_escape_and_not_outside_click(
        self,
    ) -> None:
        context, page, page_errors, console_errors = self._open_timetable(
            viewport={"width": 1280, "height": 800},
            semester_count=1,
            include_courses=True,
        )
        try:
            self.assertEqual(page_errors, [])
            self.assertEqual(console_errors, [])

            week_btn = page.locator("#topbar-left .week-label-btn")
            popover = page.locator("#topbar-left .week-jump-popover")
            scrubber = page.locator("#topbar-left .week-scrubber-track")

            for close_key in ("Enter", "Escape"):
                with self.subTest(close_key=close_key):
                    week_btn.click()
                    popover.wait_for(state="visible")
                    self.assertEqual(week_btn.get_attribute("aria-expanded"), "true")

                    scrubber.focus()
                    self.assertTrue(
                        page.evaluate(
                            "() => document.activeElement === document.querySelector('#topbar-left .week-scrubber-track')"
                        )
                    )

                    if close_key == "Enter":
                        page.keyboard.press("ArrowRight")

                    page.keyboard.press(close_key)
                    self.assertEqual(popover.count(), 0)
                    self.assertEqual(week_btn.get_attribute("aria-expanded"), "false")
                    self.assertTrue(
                        page.evaluate(
                            "() => document.activeElement === document.querySelector('#topbar-left .week-label-btn')"
                        )
                    )

            # Clicking outside .week-switcher closes the popover without moving focus back to .week-label-btn
            week_btn.click()
            popover.wait_for(state="visible")
            scrubber.focus()
            page.locator("#timetable-heading").click()
            self.assertEqual(popover.count(), 0)
            self.assertEqual(week_btn.get_attribute("aria-expanded"), "false")
            self.assertFalse(
                page.evaluate(
                    "() => document.activeElement === document.querySelector('#topbar-left .week-label-btn')"
                )
            )
            self.assertEqual(page_errors, [])
            self.assertEqual(console_errors, [])
        finally:
            context.close()

    def test_focus_rings_and_forced_colors_on_timetable_and_row_trigger(self) -> None:
        context, page, page_errors, console_errors = self._open_timetable(
            viewport={"width": 1280, "height": 800},
            semester_count=1,
            include_courses=True,
            include_tasks=True,
        )
        try:
            self.assertEqual(page_errors, [])
            self.assertEqual(console_errors, [])

            def inspect_focus(selector: str) -> dict:
                return page.evaluate(
                    """(sel) => {
                        const el = document.querySelector(sel);
                        if (!el) return { found: false };
                        const st = getComputedStyle(el);
                        const probe = document.createElement('span');
                        probe.style.outline = '2px solid Highlight';
                        document.body.appendChild(probe);
                        const highlightColor = getComputedStyle(probe).outlineColor;
                        probe.remove();

                        let clippedByAncestor = false;
                        let p = el.parentElement;
                        while (p && p !== document.documentElement) {
                            const ps = getComputedStyle(p);
                            if (
                                ps.overflowX === 'hidden' ||
                                ps.overflowY === 'hidden' ||
                                ps.overflowX === 'clip' ||
                                ps.overflowY === 'clip'
                            ) {
                                clippedByAncestor = true;
                                break;
                            }
                            p = p.parentElement;
                        }
                        return {
                            found: true,
                            focusVisible: el.matches(':focus-visible'),
                            outlineStyle: st.outlineStyle,
                            outlineWidth: st.outlineWidth,
                            outlineOffset: st.outlineOffset,
                            outlineColor: st.outlineColor,
                            highlightColor,
                            boxShadow: st.boxShadow,
                            clippedByAncestor,
                        };
                    }""",
                    selector,
                )

            # Focus .timetable-scroll-wrap via keyboard navigation to activate :focus-visible
            page.locator('.course-block[data-course-id="c-mon-1"]').focus()
            page.keyboard.press("Shift+Tab")
            tt_normal = inspect_focus(".timetable-scroll-wrap")
            self.assertTrue(tt_normal["found"])
            self.assertTrue(tt_normal["focusVisible"], tt_normal)
            self.assertEqual(tt_normal["outlineStyle"], "solid")
            self.assertEqual(tt_normal["outlineWidth"], "2px")
            self.assertEqual(tt_normal["outlineOffset"], "2px")
            self.assertNotEqual(tt_normal["boxShadow"], "none")
            self.assertGreaterEqual(tt_normal["boxShadow"].count("0px 0px 0px"), 2, tt_normal)
            self.assertFalse(tt_normal["clippedByAncestor"], tt_normal)

            page.emulate_media(forced_colors="active")
            tt_forced = inspect_focus(".timetable-scroll-wrap")
            self.assertTrue(tt_forced["focusVisible"], tt_forced)
            self.assertEqual(tt_forced["outlineStyle"], "solid")
            self.assertEqual(tt_forced["outlineWidth"], "2px")
            self.assertEqual(tt_forced["outlineOffset"], "2px")
            self.assertEqual(tt_forced["outlineColor"], tt_forced["highlightColor"], tt_forced)

            # Reset forced-colors and switch to Tasks view to inspect .row-trigger
            page.emulate_media(forced_colors="none")
            page.locator('.nav-item[data-view="tasks"]').click()
            page.wait_for_selector(".row-trigger")
            page.locator(".todo-row .mint-check").first.focus()
            page.keyboard.press("Tab")
            row_normal = inspect_focus(".row-trigger")
            self.assertTrue(row_normal["found"])
            self.assertTrue(row_normal["focusVisible"], row_normal)
            self.assertEqual(row_normal["outlineStyle"], "solid")
            self.assertEqual(row_normal["outlineWidth"], "2px")
            self.assertEqual(row_normal["outlineOffset"], "2px")
            self.assertNotEqual(row_normal["boxShadow"], "none")
            self.assertGreaterEqual(row_normal["boxShadow"].count("0px 0px 0px"), 2, row_normal)
            self.assertFalse(row_normal["clippedByAncestor"], row_normal)

            page.emulate_media(forced_colors="active")
            row_forced = inspect_focus(".row-trigger")
            self.assertTrue(row_forced["focusVisible"], row_forced)
            self.assertEqual(row_forced["outlineStyle"], "solid")
            self.assertEqual(row_forced["outlineWidth"], "2px")
            self.assertEqual(row_forced["outlineOffset"], "2px")
            self.assertEqual(row_forced["outlineColor"], row_forced["highlightColor"], row_forced)

            self.assertEqual(page_errors, [])
            self.assertEqual(console_errors, [])
        finally:
            context.close()


if __name__ == "__main__":
    unittest.main()
