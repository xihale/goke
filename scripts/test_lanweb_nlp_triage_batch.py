#!/usr/bin/env python3
"""Playwright E2E tests for LAN Web NLP quick-add, overdue triage, and batch bar."""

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
    yesterday = (today - datetime.timedelta(days=1)).isoformat()
    two_days_ago = (today - datetime.timedelta(days=2)).isoformat()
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
            "id": "course-math",
            "kind": "Course",
            "updatedAt": now_ms,
            "data": {
                "_t": "course",
                "id": "course-math",
                "semesterId": "sem-1",
                "name": "高等数学",
                "room": "教A-101",
                "teacher": "王老师",
                "dayOfWeek": 5,
                "startPeriod": 1,
                "endPeriod": 2,
                "weeks": list(range(1, 17)),
                "colorIndex": 0,
                "kind": "NORMAL",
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
            "id": "task-overdue-1",
            "kind": "Task",
            "updatedAt": now_ms - 3000,
            "data": {
                "_t": "task",
                "id": "task-overdue-1",
                "title": "完成第五章定积分习题集",
                "priority": 3,
                "due": f"{yesterday}T00:05",
                "dueHasTime": True,
                "done": False,
                "dropped": False,
                "courseId": "course-math",
                "source": "MANUAL",
                "extra": {},
            },
        },
        {
            "id": "task-overdue-2",
            "kind": "Task",
            "updatedAt": now_ms - 2000,
            "data": {
                "_t": "task",
                "id": "task-overdue-2",
                "title": "提交数据结构实验报告",
                "priority": 2,
                "due": f"{two_days_ago}T23:59",
                "dueHasTime": False,
                "done": False,
                "dropped": False,
                "listId": "list-study",
                "source": "MANUAL",
                "extra": {},
            },
        },
        {
            "id": "task-future-1",
            "kind": "Task",
            "updatedAt": now_ms - 1000,
            "data": {
                "_t": "task",
                "id": "task-future-1",
                "title": "准备英语四级听力模考",
                "priority": 1,
                "due": f"{tomorrow}T19:00",
                "dueHasTime": True,
                "done": False,
                "dropped": False,
                "source": "MANUAL",
                "extra": {},
            },
        },
        {
            "id": "task-future-2",
            "kind": "Task",
            "updatedAt": now_ms - 500,
            "data": {
                "_t": "task",
                "id": "task-future-2",
                "title": "归还图书馆《算法导论》",
                "priority": 0,
                "due": f"{tomorrow}T16:30",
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
        self.parse_requests: list[dict] = []
        self.parse_offline = False
        self.cursor = 10


def _mock_parse_single(text: str, ignored_tokens: list[dict]) -> dict:
    ignored = {(t.get("text"), str(t.get("kind", "")).upper()) for t in ignored_tokens}
    tokens: list[dict] = []
    title = text.strip()
    tomorrow = (datetime.date.today() + datetime.timedelta(days=1)).isoformat()

    due = None
    due_has_time = False
    block_start = None
    block_minutes = None
    priority = 0
    list_name = None
    list_id = None
    tags: list[str] = []
    course_name = None
    course_id = None
    course_display = None
    next_class_due = None
    remind_list: list[int] = []
    repeat = None
    today_iso = datetime.date.today().isoformat()

    if "明天" in title and ("明天", "DATE") not in ignored:
        due = f"{tomorrow}T23:59"
        tokens.append({"text": "明天", "kind": "DATE"})
        title = title.replace("明天", " ")
    if "14:00-15:30" in title and ("14:00-15:30", "TIME") not in ignored:
        date_prefix = (due or today_iso)[:10]
        block_start = f"{date_prefix}T14:00"
        block_minutes = 90
        due = f"{date_prefix}T15:30"
        due_has_time = True
        tokens.append({"text": "14:00-15:30", "kind": "TIME"})
        title = title.replace("14:00-15:30", " ")
    elif "16:00-17:00" in title and ("16:00-17:00", "TIME") not in ignored:
        date_prefix = (due or today_iso)[:10]
        block_start = f"{date_prefix}T16:00"
        block_minutes = 60
        due = f"{date_prefix}T17:00"
        due_has_time = True
        tokens.append({"text": "16:00-17:00", "kind": "TIME"})
        title = title.replace("16:00-17:00", " ")
    elif "20:00" in title and ("20:00", "TIME") not in ignored:
        due = f"{(due or tomorrow)[:10]}T20:00"
        due_has_time = True
        tokens.append({"text": "20:00", "kind": "TIME"})
        title = title.replace("20:00", " ")
    if "!高" in title:
        priority = 3
        tokens.append({"text": "!高", "kind": "PRIORITY"})
        title = title.replace("!高", " ")
    if "#学习" in title:
        list_name = "学习"
        list_id = "list-study"
        tokens.append({"text": "#学习", "kind": "LIST"})
        title = title.replace("#学习", " ")
    if "@作业" in title:
        tags.append("作业")
        tokens.append({"text": "@作业", "kind": "TAG"})
        title = title.replace("@作业", " ")
    if "/高等数学" in title:
        course_name = "高等数学"
        course_id = "course-math"
        course_display = "高等数学"
        next_class_due = f"{tomorrow}T08:30"
        tokens.append({"text": "/高等数学", "kind": "COURSE"})
        title = title.replace("/高等数学", " ")
    if "提前30分钟提醒" in title:
        remind_list = [30]
        tokens.append({"text": "提前30分钟提醒", "kind": "REMIND"})
        title = title.replace("提前30分钟提醒", " ")
    if "每周五" in title and ("每周五", "REPEAT") not in ignored:
        repeat = {
            "freq": "WEEKLY",
            "interval": 1,
            "byDays": [5],
            "until": None,
            "count": None,
            "exDates": [],
            "byMonths": [],
        }
        tokens.append({"text": "每周五", "kind": "REPEAT"})
        title = title.replace("每周五", " ")

    clean_title = " ".join(title.split()) or text.strip()
    if course_id is not None:
        block_start = None
        block_minutes = None
    return {
        "title": clean_title,
        "due": due,
        "dueHasTime": due_has_time,
        "blockStart": block_start,
        "blockMinutes": block_minutes,
        "priority": priority,
        "listName": list_name,
        "listId": list_id,
        "tags": tags,
        "courseName": course_name,
        "courseId": course_id,
        "courseDisplayName": course_display,
        "nextClassDue": next_class_due,
        "dueBeforeNextClass": course_id is not None,
        "remindMinutes": remind_list[0] if remind_list else None,
        "remindMinutesList": remind_list,
        "remindPersistent": False,
        "repeat": repeat,
        "tokens": tokens,
        "parentIndex": None,
    }


def _mock_parse_multiline(raw_text: str) -> list[dict]:
    items: list[dict] = []
    last_top: int | None = None
    for raw in raw_text.splitlines():
        if not raw.strip():
            continue
        indented = raw.startswith((" ", "\t"))
        dash = raw.lstrip().startswith(("- ", "• "))
        body = raw.strip()
        for prefix in ("1. ", "2. ", "3. ", "- ", "• "):
            if body.startswith(prefix):
                body = body[len(prefix) :].strip()
                break
        parent_index = last_top if (indented or dash) and last_top is not None else None
        parsed = _mock_parse_single(body, [])
        parsed["parentIndex"] = parent_index
        items.append(parsed)
        if parent_index is None:
            last_top = len(items) - 1
    return items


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
            else:
                self.send_error(404)

        def do_POST(self) -> None:
            path = urlparse(self.path).path
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length) if length else b"{}"
            body = json.loads(raw.decode("utf-8") or "{}")

            if path == "/api/v1/login":
                self._send_json(
                    {
                        "token": "test-token",
                        "user": {"id": 1, "username": "TestUser", "role": "user", "mode": "lan"},
                    }
                )
            elif path == "/api/v1/tasks/parse":
                server_state.parse_requests.append(body)
                if server_state.parse_offline:
                    self._send_json({"error": "unavailable", "message": "offline"}, status=503)
                    return
                text = body.get("text", "")
                multiline = bool(body.get("multiline")) or ("\n" in text) or ("\r" in text)
                if multiline:
                    items = _mock_parse_multiline(text)
                    self._send_json({"mode": "multiline", "item": None, "items": items})
                else:
                    item = _mock_parse_single(text, body.get("ignoredTokens") or [])
                    self._send_json({"mode": "single", "item": item, "items": [item]})
            elif path == "/api/v1/sync/push":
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


class LanWebNlpTriageBatchTest(unittest.TestCase):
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

    def _open_tasks_page(self) -> Page:
        context = self.browser.new_context(viewport={"width": 1400, "height": 900})
        page = context.new_page()
        page.on(
            "console",
            lambda msg: self.console_errors.append(msg.text) if msg.type == "error" else None,
        )
        page.on("pageerror", lambda err: self.page_errors.append(str(err)))
        page.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page.goto(self.base_url, wait_until="networkidle")
        page.locator('#nav-list .nav-item[data-view="tasks"]').click()
        page.locator("#quick-add-input").wait_for(state="visible")
        return page

    def _assert_no_errors(self) -> None:
        self.assertEqual(self.page_errors, [], f"Unexpected page errors: {self.page_errors}")
        self.assertEqual(
            self.console_errors, [], f"Unexpected console errors: {self.console_errors}"
        )

    def test_single_line_nlp_chips_dismiss_and_offline_fallback(self) -> None:
        page = self._open_tasks_page()
        try:
            q_input = page.locator("#quick-add-input")
            q_input.fill("明天 20:00 交高数作业 !高 #学习 @作业 /高等数学 提前30分钟提醒 每周五")
            page.locator("#quick-add-chips .quick-token-chip").first.wait_for(state="visible")

            chips = page.locator("#quick-add-chips .quick-token-chip")
            self.assertEqual(chips.count(), 8)

            # Dismiss DATE token ("明天") so it stays literal in title
            date_chip_close = page.locator(
                '#quick-add-chips .quick-token-chip[data-token-kind="DATE"] .quick-token-chip-close'
            )
            date_chip_close.click()
            page.wait_for_timeout(200)
            self.assertEqual(
                page.locator('#quick-add-chips .quick-token-chip[data-token-kind="DATE"]').count(),
                0,
            )

            # Submit with Enter
            q_input.press("Enter")
            page.wait_for_function("() => document.getElementById('quick-add-input').value === ''")

            self.assertEqual(len(self.server_state.pushed_batches), 1)
            pushed_task = self.server_state.pushed_batches[0][0]["data"]
            self.assertIn("明天", pushed_task["title"])
            self.assertEqual(pushed_task["priority"], 3)
            self.assertEqual(pushed_task["listId"], "list-study")
            self.assertEqual(pushed_task["tags"], ["作业"])
            self.assertEqual(pushed_task["courseId"], "course-math")
            self.assertTrue(pushed_task["dueBeforeNextClass"])
            self.assertEqual(pushed_task["remindMinutesList"], [30])
            self.assertEqual(pushed_task["repeat"]["freq"], "WEEKLY")

            # Offline fallback when parse endpoint fails
            self.server_state.parse_offline = True
            q_input.fill("离线模式纯文本任务 !高")
            page.locator("#quick-add-status.is-offline").wait_for(state="visible")
            q_input.press("Enter")
            page.wait_for_function("() => document.getElementById('quick-add-input').value === ''")
            self.assertEqual(len(self.server_state.pushed_batches), 2)
            fallback_task = self.server_state.pushed_batches[1][0]["data"]
            self.assertEqual(fallback_task["title"], "离线模式纯文本任务 !高")

            self.assertEqual(self.page_errors, [], f"Unexpected page errors: {self.page_errors}")
            unexpected_console = [e for e in self.console_errors if "503" not in e]
            self.assertEqual(
                unexpected_console, [], f"Unexpected console errors: {unexpected_console}"
            )
        finally:
            page.context.close()

    def test_multiline_paste_opens_batch_preview_and_commits_atomically(self) -> None:
        page = self._open_tasks_page()
        try:
            paste_text = "1. 完成高数第五章作业 明天 !高\n  - 第1题到第5题\n  - 整理错题本\n2. 复习数据结构 @作业"
            page.evaluate(
                """(text) => {
                  const input = document.getElementById('quick-add-input');
                  const dt = new DataTransfer();
                  dt.setData('text/plain', text);
                  const ev = new ClipboardEvent('paste', { clipboardData: dt, bubbles: true, cancelable: true });
                  input.dispatchEvent(ev);
                }""",
                paste_text,
            )
            page.locator("#batch-preview-modal:not(.hidden)").wait_for(state="visible")
            self.assertEqual(page.locator("#batch-preview-modal .batch-preview-item").count(), 4)
            self.assertEqual(
                page.locator("#batch-preview-modal .batch-preview-item.is-subtask").count(), 2
            )

            page.locator("#batch-preview-confirm-btn").click()
            page.locator("#batch-preview-modal.hidden").wait_for(state="attached")

            self.assertEqual(len(self.server_state.pushed_batches), 1)
            batch = self.server_state.pushed_batches[0]
            self.assertEqual(len(batch), 4)
            parent_id = batch[0]["data"]["id"]
            self.assertIsNone(batch[0]["data"]["parentId"])
            self.assertEqual(batch[1]["data"]["parentId"], parent_id)
            self.assertEqual(batch[2]["data"]["parentId"], parent_id)
            self.assertIsNone(batch[3]["data"]["parentId"])

            self._assert_no_errors()
        finally:
            page.context.close()

    def test_overdue_triage_banner_and_panel_clear_past_time_and_commit_atomically(self) -> None:
        page = self._open_tasks_page()
        try:
            banner = page.locator("#tasks-overdue-slot .overdue-banner")
            banner.wait_for(state="visible")
            self.assertIn("2 项逾期任务待整理", banner.inner_text())

            # Expand triage panel and move one task to Today (clearing past 00:05 time)
            page.locator('#tasks-overdue-slot [data-overdue-action="toggle-panel"]').click()
            page.locator("#overdue-triage-panel").wait_for(state="visible")
            page.locator(
                '#overdue-triage-panel [data-triage-item-action="today"][data-task-id="task-overdue-1"]'
            ).click()

            page.wait_for_function(
                "() => document.querySelectorAll('#overdue-triage-panel .overdue-triage-row').length === 1"
            )
            self.assertEqual(len(self.server_state.pushed_batches), 1)
            moved = self.server_state.pushed_batches[0][0]["data"]
            self.assertEqual(moved["id"], "task-overdue-1")
            self.assertFalse(moved["dueHasTime"])
            self.assertTrue(moved["due"].startswith(datetime.date.today().isoformat()))

            # Switch to Today view and confirm remaining overdue banner appears there too
            page.locator('#nav-list .nav-item[data-view="today"]').click()
            today_banner = page.locator("#today-overdue-slot .overdue-banner")
            today_banner.wait_for(state="visible")
            self.assertIn("1 项逾期任务待整理", today_banner.inner_text())

            # Move all remaining overdue tasks to Tomorrow
            page.locator('#today-overdue-slot [data-overdue-action="all-tomorrow"]').click()
            page.wait_for_function(
                "() => document.querySelector('#today-overdue-slot .overdue-banner') === null"
            )
            self.assertEqual(len(self.server_state.pushed_batches), 2)
            moved_tomorrow = self.server_state.pushed_batches[1][0]["data"]
            self.assertEqual(moved_tomorrow["id"], "task-overdue-2")
            expected_tomorrow = (datetime.date.today() + datetime.timedelta(days=1)).isoformat()
            self.assertTrue(moved_tomorrow["due"].startswith(expected_tomorrow))

            self._assert_no_errors()
        finally:
            page.context.close()

    def test_multiselect_shortcuts_and_floating_batch_bar(self) -> None:
        page = self._open_tasks_page()
        try:
            rows = page.locator("#tasks-todo-list-slot .todo-row")
            self.assertEqual(rows.count(), 4)

            # 1. Checkbox click selects first row
            rows.nth(0).locator(".task-select-check").click()
            bar = page.locator("#bulk-action-bar:not(.hidden)")
            bar.wait_for(state="visible")
            self.assertEqual(page.locator("#bulk-selected-count").inner_text(), "已选 1 项")

            # 2. Shift-click third row selects range (rows 0, 1, 2)
            rows.nth(2).locator(".todo-row-trigger").click(modifiers=["Shift"])
            self.assertEqual(page.locator("#bulk-selected-count").inner_text(), "已选 3 项")
            self.assertTrue(
                page.locator("#inspector").evaluate("el => el.classList.contains('hidden')")
            )

            # 3. Ctrl-click toggles 4th row
            rows.nth(3).locator(".todo-row-trigger").click(modifiers=["Control"])
            self.assertEqual(page.locator("#bulk-selected-count").inner_text(), "已选 4 项")

            # 4. Escape clears selection
            page.keyboard.press("Escape")
            page.locator("#bulk-action-bar.hidden").wait_for(state="attached")

            # 5. Shift+ArrowDown selects first two rows
            page.keyboard.press("Shift+ArrowDown")
            page.keyboard.press("Shift+ArrowDown")
            bar.wait_for(state="visible")
            self.assertEqual(page.locator("#bulk-selected-count").inner_text(), "已选 2 项")

            # 6. Batch priority change in one atomic push
            page.locator('#bulk-action-bar [data-bulk-action="priority"]').click()
            page.locator('#bulk-popover-root [data-bulk-priority="3"]').click()
            page.locator("#bulk-action-bar.hidden").wait_for(state="attached")
            self.assertEqual(len(self.server_state.pushed_batches), 1)
            self.assertEqual(len(self.server_state.pushed_batches[0]), 2)
            self.assertTrue(
                all(r["data"]["priority"] == 3 for r in self.server_state.pushed_batches[0])
            )

            # 7. Select 2 rows and batch delete in one atomic push
            rows.nth(0).locator(".task-select-check").click()
            rows.nth(1).locator(".task-select-check").click()
            page.locator('#bulk-action-bar [data-bulk-action="delete"]').click()
            page.locator('#bulk-popover-root [data-bulk-delete-confirm="true"]').click()
            page.locator("#bulk-action-bar.hidden").wait_for(state="attached")
            self.assertEqual(len(self.server_state.pushed_batches), 2)
            self.assertEqual(len(self.server_state.pushed_batches[1]), 2)
            self.assertTrue(
                all(r.get("deletedAt") is not None for r in self.server_state.pushed_batches[1])
            )

            self._assert_no_errors()
        finally:
            page.context.close()

    def test_time_range_preview_chips_dismissal_and_batch_course_precedence(self) -> None:
        page = self._open_tasks_page()
        try:
            q_input = page.locator("#quick-add-input")

            # 1. Single-line inline time range shows start-to-end range with duration on TIME chip
            q_input.fill("复习笔记 14:00-15:30")
            time_chip = page.locator('#quick-add-chips .quick-token-chip[data-token-kind="TIME"]')
            time_chip.wait_for(state="visible")
            self.assertIn("14:00–15:30", time_chip.inner_text())
            self.assertIn("1小时30分钟", time_chip.inner_text())

            # Submit and verify blockStart, blockMinutes, due, dueHasTime on pushed Task
            q_input.press("Enter")
            page.wait_for_function("() => document.getElementById('quick-add-input').value === ''")
            self.assertEqual(len(self.server_state.pushed_batches), 1)
            today_iso = datetime.date.today().isoformat()
            saved_block = self.server_state.pushed_batches[0][0]["data"]
            self.assertEqual(saved_block["title"], "复习笔记")
            self.assertEqual(saved_block["blockStart"], f"{today_iso}T14:00")
            self.assertEqual(saved_block["blockMinutes"], 90)
            self.assertEqual(saved_block["due"], f"{today_iso}T15:30")
            self.assertTrue(saved_block["dueHasTime"])

            # 2. Dismiss TIME chip -> re-parses with ignoredTokens, clears block fields, keeps text in title
            q_input.fill("复习笔记 14:00-15:30")
            time_chip.wait_for(state="visible")
            time_chip.locator(".quick-token-chip-close").click()
            page.wait_for_timeout(200)
            self.assertEqual(
                page.locator('#quick-add-chips .quick-token-chip[data-token-kind="TIME"]').count(),
                0,
            )
            q_input.press("Enter")
            page.wait_for_function("() => document.getElementById('quick-add-input').value === ''")
            self.assertEqual(len(self.server_state.pushed_batches), 2)
            dismissed_task = self.server_state.pushed_batches[1][0]["data"]
            self.assertEqual(dismissed_task["title"], "复习笔记 14:00-15:30")
            self.assertIsNone(dismissed_task["blockStart"])
            self.assertIsNone(dismissed_task["blockMinutes"])

            # 3. Multi-line batch paste with mixed timed block and course-linked task
            paste_text = "整理笔记 14:00-15:30\n完成高数习题 16:00-17:00 /高等数学"
            page.evaluate(
                """(text) => {
                  const input = document.getElementById('quick-add-input');
                  const dt = new DataTransfer();
                  dt.setData('text/plain', text);
                  const ev = new ClipboardEvent('paste', { clipboardData: dt, bubbles: true, cancelable: true });
                  input.dispatchEvent(ev);
                }""",
                paste_text,
            )
            page.locator("#batch-preview-modal:not(.hidden)").wait_for(state="visible")
            preview_items = page.locator("#batch-preview-modal .batch-preview-item")
            self.assertEqual(preview_items.count(), 2)
            self.assertIn("14:00–15:30", preview_items.nth(0).inner_text())
            self.assertIn("1小时30分钟", preview_items.nth(0).inner_text())
            self.assertIn("/高等数学", preview_items.nth(1).inner_text())
            self.assertNotIn("16:00–17:00", preview_items.nth(1).inner_text())
            self.assertNotIn("17:00", preview_items.nth(1).inner_text())

            page.locator("#batch-preview-confirm-btn").click()
            page.locator("#batch-preview-modal.hidden").wait_for(state="attached")
            self.assertEqual(len(self.server_state.pushed_batches), 3)
            batch = self.server_state.pushed_batches[2]
            self.assertEqual(len(batch), 2)
            timed_task = batch[0]["data"]
            course_task = batch[1]["data"]
            self.assertEqual(timed_task["blockStart"], f"{today_iso}T14:00")
            self.assertEqual(timed_task["blockMinutes"], 90)
            self.assertEqual(timed_task["due"], f"{today_iso}T15:30")
            self.assertTrue(timed_task["dueHasTime"])
            self.assertEqual(course_task["courseId"], "course-math")
            self.assertIsNone(course_task["blockStart"])
            self.assertIsNone(course_task["blockMinutes"])
            self.assertIsNone(course_task["due"])
            self.assertFalse(course_task["dueHasTime"])

            self._assert_no_errors()
        finally:
            page.context.close()


if __name__ == "__main__":
    unittest.main()
