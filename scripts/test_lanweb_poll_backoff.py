#!/usr/bin/env python3
"""Playwright tests for LAN Web passive sync and MCP polling idle backoff."""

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

    return {
        "cursor": 1,
        "more": False,
        "parcelHighlightsRev": "rev-p-1",
        "workStudyRev": "rev-ws-1",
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
            }
        ],
    }


class _PollBackoffMockServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(self, server_address: tuple[str, int], handler_cls: type) -> None:
        super().__init__(server_address, handler_cls)
        self.lock = threading.Lock()
        self.pull_queries: list[dict[str, list[str]]] = []
        self.mcp_queries: list[dict[str, list[str]]] = []

    def passive_pull_count(self) -> int:
        with self.lock:
            return sum(1 for q in self.pull_queries if q.get("passive") == ["1"])

    def passive_mcp_count(self) -> int:
        with self.lock:
            return sum(1 for q in self.mcp_queries if q.get("passive") == ["1"])


class _PollBackoffMockHandler(http.server.BaseHTTPRequestHandler):
    server: _PollBackoffMockServer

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
            with self.server.lock:
                self.server.pull_queries.append(qs)
            since = int(qs.get("since", ["0"])[0])
            if since == 0:
                self._send_json(_build_initial_sync_payload())
            else:
                self._send_json(
                    {
                        "cursor": since,
                        "more": False,
                        "records": [],
                        "parcelHighlightsRev": "rev-p-1",
                        "workStudyRev": "rev-ws-1",
                    }
                )
        elif path == "/api/v1/mcp/status":
            qs = parse_qs(parsed.query)
            with self.server.lock:
                self.server.mcp_queries.append(qs)
            self._send_json(
                {
                    "running": True,
                    "host": "127.0.0.1",
                    "port": 17532,
                    "endpoint": "http://127.0.0.1:17532/mcp",
                    "lanEndpoint": "http://192.168.1.10:17532/mcp",
                    "allowLan": True,
                    "hasToken": True,
                    "mcpServersJson": "{}",
                    "toolCount": 4,
                }
            )
        else:
            self.send_error(404)


class LanWebPollBackoffTest(unittest.TestCase):
    server: _PollBackoffMockServer
    server_thread: threading.Thread
    base_url: str
    pw_ctx = None
    browser = None

    @classmethod
    def setUpClass(cls) -> None:
        cls.server = _PollBackoffMockServer(("127.0.0.1", 0), _PollBackoffMockHandler)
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
        with self.server.lock:
            self.server.pull_queries.clear()
            self.server.mcp_queries.clear()

    def _poll_schedule_count(self, page) -> int:
        return page.evaluate("() => (window.__pollScheduledDelays || []).length")

    def _wait_for_poll_scheduled(self, page, prev_count: int, expected_delay: int) -> None:
        page.wait_for_function(
            "([prev, delay]) => (window.__pollScheduledDelays || []).slice(prev).includes(delay)",
            arg=[prev_count, expected_delay],
            timeout=3000,
        )

    def test_passive_sync_and_mcp_polls_back_off_when_idle_and_reset_on_activity(self) -> None:
        context = self.browser.new_context(viewport={"width": 1280, "height": 900})
        context.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page = context.new_page()
        errors: list[str] = []
        page.on("pageerror", lambda exc: errors.append(str(exc)))
        try:
            page.clock.install()
            page.add_init_script(
                """
                (() => {
                  const origSetTimeout = window.setTimeout.bind(window);
                  window.__pollScheduledDelays = [];
                  window.setTimeout = (fn, delay, ...args) => {
                    if (typeof delay === 'number' && delay >= 15000) {
                      window.__pollScheduledDelays.push(delay);
                    }
                    return origSetTimeout(fn, delay, ...args);
                  };
                })();
                """
            )
            with page.expect_response(lambda r: "/api/v1/sync/pull" in r.url and r.status == 200):
                page.goto(self.base_url, wait_until="domcontentloaded")
            page.wait_for_selector("#app-shell:not(.hidden)")
            page.wait_for_function(
                "() => document.getElementById('sync-dot')?.classList.contains('status-dot-ok')"
                " && (window.__pollScheduledDelays || []).includes(25000)",
                timeout=3000,
            )
            self.assertEqual(len(self.server.pull_queries), 1)
            self.assertEqual(self.server.passive_pull_count(), 0)

            # Passive sync polls step up: 25s -> 45s -> 75s -> 120s
            page.clock.fast_forward(24_000)
            self.assertEqual(self.server.passive_pull_count(), 0)
            prev_sched = self._poll_schedule_count(page)
            with page.expect_response(
                lambda r: "/api/v1/sync/pull" in r.url and "passive=1" in r.url and r.status == 200
            ):
                page.clock.fast_forward(1_500)
            self._wait_for_poll_scheduled(page, prev_sched, 45_000)
            self.assertEqual(self.server.passive_pull_count(), 1)

            page.clock.fast_forward(25_000)
            self.assertEqual(self.server.passive_pull_count(), 1)
            prev_sched = self._poll_schedule_count(page)
            with page.expect_response(
                lambda r: "/api/v1/sync/pull" in r.url and "passive=1" in r.url and r.status == 200
            ):
                page.clock.fast_forward(20_500)
            self._wait_for_poll_scheduled(page, prev_sched, 75_000)
            self.assertEqual(self.server.passive_pull_count(), 2)

            page.clock.fast_forward(45_000)
            self.assertEqual(self.server.passive_pull_count(), 2)
            prev_sched = self._poll_schedule_count(page)
            with page.expect_response(
                lambda r: "/api/v1/sync/pull" in r.url and "passive=1" in r.url and r.status == 200
            ):
                page.clock.fast_forward(30_500)
            self._wait_for_poll_scheduled(page, prev_sched, 120_000)
            self.assertEqual(self.server.passive_pull_count(), 3)

            page.clock.fast_forward(75_000)
            self.assertEqual(self.server.passive_pull_count(), 3)
            prev_sched = self._poll_schedule_count(page)
            with page.expect_response(
                lambda r: "/api/v1/sync/pull" in r.url and "passive=1" in r.url and r.status == 200
            ):
                page.clock.fast_forward(45_500)
            self._wait_for_poll_scheduled(page, prev_sched, 120_000)
            self.assertEqual(self.server.passive_pull_count(), 4)

            # User input resets backoff to base 25s
            prev_sched = self._poll_schedule_count(page)
            page.locator("#app-shell").dispatch_event("pointerdown")
            self._wait_for_poll_scheduled(page, prev_sched, 25_000)
            prev_sched = self._poll_schedule_count(page)
            with page.expect_response(
                lambda r: "/api/v1/sync/pull" in r.url and "passive=1" in r.url and r.status == 200
            ):
                page.clock.fast_forward(25_500)
            self._wait_for_poll_scheduled(page, prev_sched, 45_000)
            self.assertEqual(self.server.passive_pull_count(), 5)

            # Active sync request resets backoff to base 25s
            prev_sched = self._poll_schedule_count(page)
            with page.expect_response(
                lambda r: (
                    "/api/v1/sync/pull" in r.url and "passive=1" not in r.url and r.status == 200
                )
            ):
                page.locator("#sync-status-btn").click()
            self._wait_for_poll_scheduled(page, prev_sched, 25_000)
            prev_sched = self._poll_schedule_count(page)
            with page.expect_response(
                lambda r: "/api/v1/sync/pull" in r.url and "passive=1" in r.url and r.status == 200
            ):
                page.clock.fast_forward(25_500)
            self._wait_for_poll_scheduled(page, prev_sched, 45_000)
            self.assertEqual(self.server.passive_pull_count(), 6)

            # Switch to MCP view -> passive MCP polls step up: 15s -> 30s
            prev_sched = self._poll_schedule_count(page)
            with page.expect_response(
                lambda r: (
                    "/api/v1/mcp/status" in r.url and "passive=1" not in r.url and r.status == 200
                )
            ):
                page.locator('#nav-list .nav-item[data-view="mcp"]').click()
            self._wait_for_poll_scheduled(page, prev_sched, 15_000)
            self.assertEqual(len(self.server.mcp_queries), 1)
            self.assertEqual(self.server.passive_mcp_count(), 0)

            page.clock.fast_forward(14_000)
            self.assertEqual(self.server.passive_mcp_count(), 0)
            prev_sched = self._poll_schedule_count(page)
            with page.expect_response(
                lambda r: "/api/v1/mcp/status" in r.url and "passive=1" in r.url and r.status == 200
            ):
                page.clock.fast_forward(1_500)
            self._wait_for_poll_scheduled(page, prev_sched, 30_000)
            self.assertEqual(self.server.passive_mcp_count(), 1)

            # Advancing 15s triggers the background 25s sync poll at t=+25s; wait for it to finish
            prev_sched = self._poll_schedule_count(page)
            with page.expect_response(
                lambda r: "/api/v1/sync/pull" in r.url and "passive=1" in r.url and r.status == 200
            ):
                page.clock.fast_forward(15_000)
            self._wait_for_poll_scheduled(page, prev_sched, 45_000)
            self.assertEqual(self.server.passive_mcp_count(), 1)

            prev_sched = self._poll_schedule_count(page)
            with page.expect_response(
                lambda r: "/api/v1/mcp/status" in r.url and "passive=1" in r.url and r.status == 200
            ):
                page.clock.fast_forward(15_500)
            self._wait_for_poll_scheduled(page, prev_sched, 60_000)
            self.assertEqual(self.server.passive_mcp_count(), 2)

            # Window focus resets MCP backoff back to base 15s
            prev_sched = self._poll_schedule_count(page)
            page.evaluate("() => window.dispatchEvent(new Event('focus'))")
            self._wait_for_poll_scheduled(page, prev_sched, 15_000)
            prev_sched = self._poll_schedule_count(page)
            with page.expect_response(
                lambda r: "/api/v1/mcp/status" in r.url and "passive=1" in r.url and r.status == 200
            ):
                page.clock.fast_forward(15_500)
            self._wait_for_poll_scheduled(page, prev_sched, 30_000)
            self.assertEqual(self.server.passive_mcp_count(), 3)

            self.assertEqual(errors, [])
        finally:
            context.close()


if __name__ == "__main__":
    unittest.main()
