#!/usr/bin/env python3
"""Playwright E2E regression tests for LAN Web portaled bulk popovers and 1023px bar breakpoint."""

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


def _build_initial_records() -> list[dict]:
    today = datetime.date.today()
    tomorrow = (today + datetime.timedelta(days=1)).isoformat()
    start_date = (today - datetime.timedelta(days=14)).isoformat()
    now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)

    return [
        {
            "id": "sem-1",
            "kind": "Semester",
            "updatedAt": now_ms,
            "data": {
                "_t": "semester",
                "id": "sem-1",
                "name": "2026 秋季学期",
                "week1Monday": start_date,
                "totalWeeks": 20,
                "isCurrent": True,
            },
        },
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
            "id": "task-1",
            "kind": "Task",
            "updatedAt": now_ms - 2000,
            "data": {
                "_t": "task",
                "id": "task-1",
                "title": "完成第五章定积分习题集",
                "priority": 2,
                "due": f"{today.isoformat()}T18:00",
                "dueHasTime": True,
                "done": False,
                "dropped": False,
                "listId": "list-study",
                "source": "MANUAL",
                "extra": {},
            },
        },
        {
            "id": "task-2",
            "kind": "Task",
            "updatedAt": now_ms - 1000,
            "data": {
                "_t": "task",
                "id": "task-2",
                "title": "提交数据结构实验报告",
                "priority": 1,
                "due": f"{tomorrow}T20:00",
                "dueHasTime": True,
                "done": False,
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
            elif path == "/favicon.ico":
                self.send_response(204)
                self.end_headers()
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
            else:
                self.send_error(404)

        def do_POST(self) -> None:
            path = urlparse(self.path).path
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length) if length else b"{}"
            body = json.loads(raw.decode("utf-8") or "{}")

            if path == "/api/v1/sync/push":
                recs = body.get("records") or []
                server_state.pushed_batches.append(recs)
                server_state.cursor += 1
                self._send_json(
                    {
                        "accepted": [r.get("id") for r in recs],
                        "rejected": [],
                        "cursor": server_state.cursor,
                    }
                )
            else:
                self.send_error(404)

    return Handler


class LanWebBulkPopoversTest(unittest.TestCase):
    server: _ReusableTCPServer
    server_thread: threading.Thread
    server_state: _MockServerState
    base_url: str
    pw_ctx = None
    browser = None

    @classmethod
    def setUpClass(cls) -> None:
        cls.server_state = _MockServerState()
        cls.server = _ReusableTCPServer(("127.0.0.1", 0), _make_handler(cls.server_state))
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
        self.server_state.reset()
        self.console_errors: list[str] = []
        self.page_errors: list[str] = []

    def _open_view(self, width: int, height: int, view: str = "tasks") -> Page:
        context = self.browser.new_context(viewport={"width": width, "height": height})
        page = context.new_page()
        page.on(
            "console",
            lambda msg: self.console_errors.append(msg.text) if msg.type == "error" else None,
        )
        page.on("pageerror", lambda err: self.page_errors.append(str(err)))
        page.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page.goto(self.base_url, wait_until="networkidle")
        page.locator(f'#nav-list .nav-item[data-view="{view}"]').click()
        if view == "tasks":
            page.locator("#tasks-todo-list-slot .todo-row").first.wait_for(state="visible")
        else:
            page.locator("#today-todo-list-slot .todo-row").first.wait_for(state="visible")
        return page

    def _assert_no_errors(self) -> None:
        self.assertEqual(self.page_errors, [], f"Unexpected page errors: {self.page_errors}")
        self.assertEqual(
            self.console_errors, [], f"Unexpected console errors: {self.console_errors}"
        )

    def _assert_popover_unclipped(self, page: Page, kind: str, viewport_w: int) -> None:
        trigger = page.locator(f'#bulk-action-bar [data-bulk-action="{kind}"]')
        trigger.scroll_into_view_if_needed()
        trigger.click()

        pop = page.locator("#bulk-popover-root .bulk-popover")
        pop.wait_for(state="visible")
        self.assertEqual(
            page.locator("#bulk-action-bar .bulk-popover").count(),
            0,
            f"Popover '{kind}' should be portaled outside #bulk-action-bar",
        )

        bar_box = page.locator("#bulk-action-bar").bounding_box()
        pop_box = pop.bounding_box()
        self.assertIsNotNone(bar_box)
        self.assertIsNotNone(pop_box)
        assert bar_box is not None and pop_box is not None

        self.assertGreater(pop_box["height"], 40, f"Popover '{kind}' height unexpectedly small")
        self.assertGreaterEqual(pop_box["x"], 8 - 0.5, f"Popover '{kind}' clipped on left")
        self.assertLessEqual(
            pop_box["x"] + pop_box["width"],
            viewport_w - 8 + 0.5,
            f"Popover '{kind}' clipped on right",
        )
        self.assertGreaterEqual(pop_box["y"], 0, f"Popover '{kind}' clipped at top")
        gap = bar_box["y"] - (pop_box["y"] + pop_box["height"])
        self.assertAlmostEqual(
            gap,
            10,
            delta=2.5,
            msg=f"Popover '{kind}' should sit ~10px above .bulk-bar (got {gap:.1f}px)",
        )

        # Verify first menu item is hit-testable (not clipped by overflow or covered by another layer)
        item = pop.locator(".bulk-popover-item").first
        item_box = item.bounding_box()
        self.assertIsNotNone(item_box)
        assert item_box is not None
        hit_inside_popover = page.evaluate(
            """({ x, y }) => {
              const hit = document.elementFromPoint(x, y);
              const root = document.getElementById('bulk-popover-root');
              return Boolean(hit && root && root.contains(hit));
            }""",
            {
                "x": item_box["x"] + item_box["width"] / 2,
                "y": item_box["y"] + item_box["height"] / 2,
            },
        )
        self.assertTrue(hit_inside_popover, f"First item in popover '{kind}' is not hit-testable")

    def test_all_four_popovers_unclipped_and_clamped_at_375px_and_900px(self) -> None:
        for width, height in ((375, 812), (900, 900)):
            with self.subTest(viewport=f"{width}x{height}"):
                page = self._open_view(width, height, "tasks")
                try:
                    page.locator("#tasks-todo-list-slot .todo-row .task-select-check").first.click()
                    page.locator("#bulk-action-bar:not(.hidden)").wait_for(state="visible")

                    for kind in ("reschedule", "list", "priority", "delete"):
                        self._assert_popover_unclipped(page, kind, width)

                    # Clicking inside #bulk-popover-root (date input in reschedule) keeps menu open
                    self._assert_popover_unclipped(page, "reschedule", width)
                    page.locator("#bulk-popover-root .bulk-date-input").click()
                    self.assertTrue(page.locator("#bulk-popover-root .bulk-popover").is_visible())

                    # Clicking outside closes popover and clears #bulk-popover-root
                    page.locator("#main-stage").click(position={"x": 20, "y": 20})
                    page.locator("#bulk-popover-root.hidden").wait_for(state="attached")
                    self.assertEqual(page.locator("#bulk-popover-root .bulk-popover").count(), 0)

                    # Escape dismisses open popover without clearing task selection
                    self._assert_popover_unclipped(page, "priority", width)
                    page.keyboard.press("Escape")
                    page.locator("#bulk-popover-root.hidden").wait_for(state="attached")
                    self.assertTrue(page.locator("#bulk-action-bar:not(.hidden)").is_visible())

                    # Resize repositions an open popover whose trigger stays visible
                    self._assert_popover_unclipped(page, "reschedule", width)
                    page.set_viewport_size({"width": 360, "height": 740})
                    page.wait_for_timeout(100)
                    pop_box = page.locator("#bulk-popover-root .bulk-popover").bounding_box()
                    self.assertIsNotNone(pop_box)
                    assert pop_box is not None
                    self.assertGreaterEqual(pop_box["x"], 8 - 0.5)
                    self.assertLessEqual(pop_box["x"] + pop_box["width"], 360 - 8 + 0.5)

                    # Scrolling .bulk-bar so an edge trigger moves out of view closes its popover
                    self._assert_popover_unclipped(page, "delete", 360)
                    page.evaluate(
                        "() => { const b = document.getElementById('bulk-action-bar'); b.scrollLeft = 0; }"
                    )
                    page.locator("#bulk-popover-root.hidden").wait_for(state="attached")
                    self.assertEqual(page.locator("#bulk-popover-root .bulk-popover").count(), 0)

                    self._assert_no_errors()
                finally:
                    page.context.close()

    def test_bulk_bar_clears_nav_rail_between_901px_and_1023px_and_preserves_desktop(self) -> None:
        for width in (901, 960, 1023):
            with self.subTest(viewport=f"{width}x800"):
                page = self._open_view(width, 800, "tasks")
                try:
                    page.locator("#tasks-todo-list-slot .todo-row .task-select-check").first.click()
                    bar = page.locator("#bulk-action-bar:not(.hidden)")
                    bar.wait_for(state="visible")

                    nav_box = page.locator(".nav-rail").bounding_box()
                    bar_box = bar.bounding_box()
                    self.assertIsNotNone(nav_box)
                    self.assertIsNotNone(bar_box)
                    assert nav_box is not None and bar_box is not None

                    # .nav-rail is docked at the bottom at <= 1023px
                    self.assertAlmostEqual(nav_box["y"] + nav_box["height"], 800, delta=1.5)
                    # .bulk-bar sits ~12px above .nav-rail without overlapping
                    clearance = nav_box["y"] - (bar_box["y"] + bar_box["height"])
                    self.assertAlmostEqual(
                        clearance,
                        12,
                        delta=2.0,
                        msg=f"Expected ~12px clearance above .nav-rail at {width}px, got {clearance:.1f}px",
                    )
                    # .bulk-bar is horizontally centered in the viewport
                    bar_center = bar_box["x"] + bar_box["width"] / 2
                    self.assertAlmostEqual(
                        bar_center,
                        width / 2,
                        delta=2.0,
                        msg=f"Expected .bulk-bar centered at {width}px",
                    )

                    self._assert_popover_unclipped(page, "priority", width)
                    self._assert_no_errors()
                finally:
                    page.context.close()

        # Desktop (>= 1024px) preserves left nav-rail offset and bottom: 24px
        page = self._open_view(1280, 900, "today")
        try:
            page.locator("#today-todo-list-slot .todo-row .task-select-check").first.click()
            bar = page.locator("#bulk-action-bar:not(.hidden)")
            bar.wait_for(state="visible")

            nav_box = page.locator(".nav-rail").bounding_box()
            bar_box = bar.bounding_box()
            self.assertIsNotNone(nav_box)
            self.assertIsNotNone(bar_box)
            assert nav_box is not None and bar_box is not None

            self.assertAlmostEqual(nav_box["height"], 900, delta=1.5)
            bottom_gap = 900 - (bar_box["y"] + bar_box["height"])
            self.assertAlmostEqual(bottom_gap, 24, delta=2.0)
            expected_center = 1280 / 2 + nav_box["width"] / 2
            self.assertAlmostEqual(bar_box["x"] + bar_box["width"] / 2, expected_center, delta=2.0)

            self._assert_popover_unclipped(page, "reschedule", 1280)
            self._assert_no_errors()
        finally:
            page.context.close()


if __name__ == "__main__":
    unittest.main()
