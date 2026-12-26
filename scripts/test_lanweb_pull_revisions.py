#!/usr/bin/env python3
"""Playwright tests for LAN Web derived revision tokens and omitted incremental payloads."""

from __future__ import annotations

import datetime
import http.server
import json
import pathlib
import socketserver
import threading
import unittest
from urllib.parse import parse_qs, urlparse

from playwright.sync_api import sync_playwright

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
LANWEB_APP_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "lanweb" / "app"


def _build_initial_sync_payload() -> dict:
    today = datetime.date.today()
    this_monday = today - datetime.timedelta(days=today.weekday())
    week1_monday = this_monday - datetime.timedelta(days=14)
    now_ms = int(datetime.datetime.now(datetime.UTC).timestamp() * 1000)
    ym_now = f"{today.year:04d}-{today.month:02d}"

    return {
        "cursor": 5,
        "more": False,
        "parcelHighlightsRev": "rev-p-1",
        "workStudyRev": "rev-ws-1",
        "subscribedEventsRev": "rev-sub-1",
        "subscribedEvents": [
            {
                "id": f"sub-ev-1@{today.isoformat()}",
                "subscriptionId": "sub-holidays",
                "subscriptionTitle": "校历订阅",
                "title": "教务处校历提醒",
                "date": today.isoformat(),
                "startTime": "14:00",
                "endTime": "15:00",
                "allDay": False,
                "location": "行政楼",
                "note": "只读订阅测试",
                "colorIndex": 2,
                "readOnly": True,
            }
        ],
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
                "id": "parcel-1",
                "kind": "Task",
                "updatedAt": now_ms,
                "data": {
                    "_t": "task",
                    "id": "parcel-1",
                    "title": "顺丰快递取件",
                    "source": "PARCEL",
                    "done": False,
                    "dropped": False,
                    "priority": 2,
                    "extra": {
                        "code": "12-3-4567",
                        "place": "大学城西四东侧3号丰巢智能快递柜",
                        "company": "顺丰",
                    },
                },
            },
        ],
        "parcelHighlights": {"parcel-1": "西四东侧3号丰巢"},
        "workStudy": {
            "month": ym_now,
            "hourlyWage": 25.0,
            "onePeriodOneHour": False,
            "workedHours": 0.0,
            "workedWage": 0.0,
            "totalHours": 2.0,
            "estimatedWage": 50.0,
            "shifts": [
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
            ],
        },
    }


class _RevisionMockServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(self, server_address: tuple[str, int], handler_cls: type) -> None:
        super().__init__(server_address, handler_cls)
        self.pull_queries: list[dict[str, list[str]]] = []


class _RevisionMockHandler(http.server.BaseHTTPRequestHandler):
    server: _RevisionMockServer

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
            qs = parse_qs(parsed.query)
            self.server.pull_queries.append(qs)
            since = int(qs.get("since", ["0"])[0])
            parcel_rev = qs.get("parcelHighlightsRev", [""])[0]
            ws_rev = qs.get("workStudyRev", [""])[0]
            sub_rev = qs.get("subscribedEventsRev", [""])[0]
            if since == 0:
                self._send_json(_build_initial_sync_payload())
            else:
                # Minimal idle response omitting derived payloads when revisions match
                resp: dict = {
                    "cursor": since,
                    "more": False,
                    "records": [],
                    "parcelHighlightsRev": "rev-p-1",
                    "workStudyRev": "rev-ws-1",
                    "subscribedEventsRev": "rev-sub-1",
                }
                if parcel_rev != "rev-p-1":
                    resp["parcelHighlights"] = _build_initial_sync_payload()["parcelHighlights"]
                if ws_rev != "rev-ws-1":
                    resp["workStudy"] = _build_initial_sync_payload()["workStudy"]
                if sub_rev != "rev-sub-1":
                    resp["subscribedEvents"] = _build_initial_sync_payload()["subscribedEvents"]
                self._send_json(resp)
        else:
            self.send_error(404)


class LanWebPullRevisionsTest(unittest.TestCase):
    server: _RevisionMockServer
    server_thread: threading.Thread
    base_url: str
    pw_ctx = None
    browser = None

    @classmethod
    def setUpClass(cls) -> None:
        cls.server = _RevisionMockServer(("127.0.0.1", 0), _RevisionMockHandler)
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
        self.server.pull_queries.clear()

    def test_incremental_pull_sends_revisions_and_preserves_derived_data_when_omitted(self) -> None:
        context = self.browser.new_context(viewport={"width": 1280, "height": 900})
        context.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page = context.new_page()
        errors: list[str] = []
        page.on("pageerror", lambda exc: errors.append(str(exc)))
        try:
            page.goto(self.base_url, wait_until="networkidle")
            page.wait_for_selector("#app-shell:not(.hidden)")

            # Initial pull (since=0) should not send derived revision tokens
            self.assertEqual(len(self.server.pull_queries), 1)
            self.assertEqual(self.server.pull_queries[0].get("since"), ["0"])
            self.assertNotIn("parcelHighlightsRev", self.server.pull_queries[0])
            self.assertNotIn("workStudyRev", self.server.pull_queries[0])
            self.assertNotIn("subscribedEventsRev", self.server.pull_queries[0])

            # Check parcel highlight is displayed in tasks view
            page.locator('#nav-list .nav-item[data-view="tasks"]').click()
            page.wait_for_selector("#main-stage")
            self.assertIn("西四东侧3号丰巢", page.locator("#main-stage").inner_text())

            # Trigger an incremental pull via sync button -> server omits parcelHighlights & workStudy
            page.locator("#sync-status-btn").click()
            page.wait_for_function(
                "() => document.getElementById('sync-status-btn').textContent.includes('已同步')"
            )

            self.assertGreaterEqual(len(self.server.pull_queries), 2)
            inc_query = self.server.pull_queries[-1]
            self.assertEqual(inc_query.get("since"), ["5"])
            self.assertEqual(inc_query.get("parcelHighlightsRev"), ["rev-p-1"])
            self.assertEqual(inc_query.get("workStudyRev"), ["rev-ws-1"])
            self.assertEqual(inc_query.get("subscribedEventsRev"), ["rev-sub-1"])

            # Existing parcel highlight remains visible after omitted incremental pull
            self.assertIn("西四东侧3号丰巢", page.locator("#main-stage").inner_text())

            # Existing subscribed event remains visible in today view after omitted incremental pull
            page.locator('#nav-list .nav-item[data-view="today"]').click()
            page.wait_for_selector("#main-stage")
            self.assertIn("教务处校历提醒", page.locator("#main-stage").inner_text())

            # Existing work-study data remains visible after omitted incremental pull
            page.locator('#nav-list .nav-item[data-view="workstudy"]').click()
            page.wait_for_selector(".ws-summary-card")
            metrics = [t.strip() for t in page.locator(".ws-metric-val").all_inner_texts()]
            self.assertEqual(metrics[1:], ["2.0 h", "¥50.00"])
            self.assertEqual(errors, [])
        finally:
            context.close()


if __name__ == "__main__":
    unittest.main()
