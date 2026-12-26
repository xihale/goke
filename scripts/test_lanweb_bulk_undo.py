#!/usr/bin/env python3
"""Playwright E2E tests for LAN Web bulk task undo, drop confirmation, and honest copy."""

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


def _build_initial_records(*, extra_subtasks_for_parent: int = 0) -> list[dict]:
    today = datetime.date.today()
    yesterday = (today - datetime.timedelta(days=1)).isoformat()
    two_days_ago = (today - datetime.timedelta(days=2)).isoformat()
    tomorrow = (today + datetime.timedelta(days=1)).isoformat()
    start_date = (today - datetime.timedelta(days=14)).isoformat()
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
            "id": "task-overdue-1",
            "kind": "Task",
            "updatedAt": now_ms - 5000,
            "data": {
                "_t": "task",
                "id": "task-overdue-1",
                "title": "完成第五章定积分习题集",
                "priority": 3,
                "due": f"{yesterday}T00:05",
                "dueHasTime": True,
                "done": False,
                "dropped": False,
                "source": "MANUAL",
                "extra": {},
            },
        },
        {
            "id": "task-overdue-2",
            "kind": "Task",
            "updatedAt": now_ms - 4000,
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
            "id": "task-parent",
            "kind": "Task",
            "updatedAt": now_ms - 3000,
            "data": {
                "_t": "task",
                "id": "task-parent",
                "title": "期末大作业总任务",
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
            "id": "task-child-1",
            "kind": "Task",
            "updatedAt": now_ms - 2500,
            "data": {
                "_t": "task",
                "id": "task-child-1",
                "parentId": "task-parent",
                "title": "收集参考文献",
                "priority": 0,
                "done": False,
                "dropped": False,
                "source": "MANUAL",
                "extra": {},
            },
        },
        {
            "id": "task-grandchild-1",
            "kind": "Task",
            "updatedAt": now_ms - 2000,
            "data": {
                "_t": "task",
                "id": "task-grandchild-1",
                "parentId": "task-child-1",
                "title": "整理引用格式",
                "priority": 0,
                "done": False,
                "dropped": False,
                "source": "MANUAL",
                "extra": {},
            },
        },
        {
            "id": "task-other",
            "kind": "Task",
            "updatedAt": now_ms - 1000,
            "data": {
                "_t": "task",
                "id": "task-other",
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

    for i in range(extra_subtasks_for_parent):
        records.append(
            {
                "id": f"task-extra-sub-{i}",
                "kind": "Task",
                "updatedAt": now_ms - 500,
                "data": {
                    "_t": "task",
                    "id": f"task-extra-sub-{i}",
                    "parentId": "task-parent",
                    "title": f"批量子任务 {i}",
                    "priority": 0,
                    "done": False,
                    "dropped": False,
                    "source": "MANUAL",
                    "extra": {},
                },
            }
        )

    return records


class _MockServerState:
    def __init__(self) -> None:
        self.reset()

    def reset(self, *, extra_subtasks_for_parent: int = 0) -> None:
        self.records = _build_initial_records(extra_subtasks_for_parent=extra_subtasks_for_parent)
        self.pushed_batches: list[list[dict]] = []
        self.cursor = 10


def _make_handler(server_state: _MockServerState):
    class Handler(http.server.BaseHTTPRequestHandler):
        def log_message(self, format: str, *args) -> None:
            return

        def _send_json(self, payload: dict, status: int = 200) -> None:
            body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def _send_file(self, path: pathlib.Path, content_type: str) -> None:
            data = path.read_bytes()
            self.send_response(200)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(data)))
            self.send_header(
                "Content-Security-Policy",
                "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:;",
            )
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self) -> None:
            parsed = urlparse(self.path)
            if parsed.path in ("/", "/app", "/app/", "/app/index.html"):
                self._send_file(LANWEB_APP_DIR / "index.html", "text/html; charset=utf-8")
                return
            if parsed.path == "/app/app.js":
                self._send_file(LANWEB_APP_DIR / "app.js", "application/javascript; charset=utf-8")
                return
            if parsed.path == "/app/styles.css":
                self._send_file(LANWEB_APP_DIR / "styles.css", "text/css; charset=utf-8")
                return
            if parsed.path == "/api/v1/mode":
                self._send_json({"mode": "lan", "auth": "pin"})
                return
            if parsed.path == "/api/v1/me":
                self._send_json(
                    {
                        "id": 1,
                        "username": "TestUser",
                        "role": "user",
                        "mode": "lan",
                        "cursor": server_state.cursor,
                    }
                )
                return
            if parsed.path == "/api/v1/sync/pull":
                self._send_json(
                    {
                        "cursor": server_state.cursor,
                        "more": False,
                        "records": server_state.records,
                        "parcelHighlights": {},
                        "workStudy": {"hourlyWage": 25, "onePeriodOneHour": False, "shifts": []},
                    }
                )
                return
            if parsed.path == "/api/v1/mcp/status":
                self._send_json({"enabled": False, "running": False})
                return
            self._send_json({"message": "not found"}, status=404)

        def do_POST(self) -> None:
            parsed = urlparse(self.path)
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length).decode("utf-8") if length > 0 else "{}"
            body = json.loads(raw) if raw else {}

            if parsed.path == "/api/v1/login":
                self._send_json(
                    {
                        "token": "test-token",
                        "user": {"id": 1, "username": "TestUser", "role": "user", "mode": "lan"},
                    }
                )
                return

            if parsed.path == "/api/v1/tasks/parse":
                text = body.get("text", "")
                items = []
                last_top = None
                for line in text.splitlines():
                    if not line.strip():
                        continue
                    indented = line[:1].isspace() or line.lstrip().startswith("-")
                    title = line.strip().lstrip("-•1234567890.、)） ").strip()
                    parent_idx = last_top if (indented and last_top is not None) else None
                    items.append(
                        {
                            "title": title,
                            "due": None,
                            "dueHasTime": False,
                            "priority": 0,
                            "listName": None,
                            "listId": None,
                            "tags": [],
                            "courseName": None,
                            "courseId": None,
                            "dueBeforeNextClass": False,
                            "remindMinutesList": [],
                            "remindPersistent": False,
                            "repeat": None,
                            "tokens": [],
                            "parentIndex": parent_idx,
                        }
                    )
                    if parent_idx is None:
                        last_top = len(items) - 1
                self._send_json({"mode": "multiline", "items": items})
                return

            if parsed.path == "/api/v1/sync/push":
                incoming = body.get("records", [])
                server_state.pushed_batches.append(incoming)
                server_state.cursor += 1
                by_id = {r["id"]: r for r in server_state.records}
                for rec in incoming:
                    by_id[rec["id"]] = rec
                server_state.records = list(by_id.values())
                self._send_json(
                    {
                        "cursor": server_state.cursor,
                        "rejected": [],
                        "records": incoming,
                    }
                )
                return

            self._send_json({"message": "not found"}, status=404)

    return Handler


class _ThreadedHTTPServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True


class LanWebBulkUndoTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.server_state = _MockServerState()
        cls.httpd = _ThreadedHTTPServer(("127.0.0.1", 0), _make_handler(cls.server_state))
        cls.port = cls.httpd.server_address[1]
        cls.thread = threading.Thread(target=cls.httpd.serve_forever, daemon=True)
        cls.thread.start()
        cls.playwright = sync_playwright().start()
        cls.browser = cls.playwright.chromium.launch(headless=True)

    @classmethod
    def tearDownClass(cls) -> None:
        cls.browser.close()
        cls.playwright.stop()
        cls.httpd.shutdown()
        cls.httpd.server_close()

    def setUp(self) -> None:
        self.server_state.reset()
        self.page_errors: list[str] = []
        self.console_errors: list[str] = []

    def _open_page(self, *, unlock: bool = True, view: str = "tasks") -> Page:
        context = self.browser.new_context(viewport={"width": 1360, "height": 900})
        page = context.new_page()
        page.on("pageerror", lambda err: self.page_errors.append(str(err)))
        page.on(
            "console",
            lambda msg: self.console_errors.append(msg.text) if msg.type == "error" else None,
        )
        if unlock:
            page.add_init_script("sessionStorage.setItem('goke_lan_token', 'test-token');")
        page.goto(f"http://127.0.0.1:{self.port}/app/", wait_until="networkidle")
        if unlock:
            page.locator("#app-shell:not(.hidden)").wait_for(state="visible")
            if view != "timetable":
                page.locator(f'#nav-list .nav-item[data-view="{view}"]').click()
                if view == "tasks":
                    page.locator("#quick-add-input").wait_for(state="visible")
        return page

    def _assert_no_errors(self) -> None:
        self.assertEqual(self.page_errors, [], f"Unexpected page errors: {self.page_errors}")
        self.assertEqual(
            self.console_errors, [], f"Unexpected console errors: {self.console_errors}"
        )

    def test_overdue_drop_all_requires_confirmation_and_supports_undo(self) -> None:
        page = self._open_page()
        try:
            page.locator('#tasks-overdue-slot [data-overdue-action="toggle-panel"]').click()
            page.locator("#overdue-triage-panel").wait_for(state="visible")

            # Click "全部不做了" -> confirmation modal opens showing count (2), zero pushes sent
            page.locator('#overdue-triage-panel [data-overdue-action="all-drop"]').click()
            modal = page.locator("#confirm-dialog-modal:not(.hidden)")
            modal.wait_for(state="visible")
            self.assertIn("2 项逾期任务", modal.inner_text())
            self.assertEqual(len(self.server_state.pushed_batches), 0)

            # Cancel closes dialog without mutating
            page.locator("#confirm-dialog-cancel-btn").click()
            page.locator("#confirm-dialog-modal.hidden").wait_for(state="attached")
            self.assertEqual(len(self.server_state.pushed_batches), 0)

            # Open again and confirm -> drops both overdue tasks and shows single Undo toast
            page.locator('#overdue-triage-panel [data-overdue-action="all-drop"]').click()
            modal.wait_for(state="visible")
            page.locator("#confirm-dialog-confirm-btn").click()
            page.locator("#confirm-dialog-modal.hidden").wait_for(state="attached")

            undo_btn = page.locator("#toast-root .toast .toast-action")
            undo_btn.wait_for(state="visible")
            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            self.assertEqual(len(self.server_state.pushed_batches), 1)
            dropped_batch = self.server_state.pushed_batches[0]
            self.assertEqual(len(dropped_batch), 2)
            self.assertTrue(all(r["data"]["dropped"] is True for r in dropped_batch))

            # Click Undo -> restores both overdue tasks
            undo_btn.click()
            page.locator("#tasks-overdue-slot .overdue-banner").wait_for(state="visible")
            self.assertEqual(len(self.server_state.pushed_batches), 2)
            restored_batch = self.server_state.pushed_batches[1]
            self.assertEqual(len(restored_batch), 2)
            self.assertTrue(
                all(
                    r["data"]["done"] is False and r["data"]["dropped"] is False
                    for r in restored_batch
                )
            )
            self.assertIn("2 项逾期任务待整理", page.locator("#tasks-overdue-slot").inner_text())
            self._assert_no_errors()
        finally:
            page.context.close()

    def test_overdue_triage_reschedule_undo_via_keyboard(self) -> None:
        page = self._open_page()
        try:
            page.locator('#tasks-overdue-slot [data-overdue-action="all-tomorrow"]').click()
            page.locator("#toast-root .toast .toast-action").wait_for(state="visible")
            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            self.assertEqual(len(self.server_state.pushed_batches), 1)

            # Blur any focused input and press Ctrl+Z to undo
            page.evaluate("() => document.activeElement && document.activeElement.blur()")
            page.keyboard.press("Control+z")
            page.locator("#tasks-overdue-slot .overdue-banner").wait_for(state="visible")
            self.assertEqual(len(self.server_state.pushed_batches), 2)
            restored_ids = {r["id"] for r in self.server_state.pushed_batches[1]}
            self.assertEqual(restored_ids, {"task-overdue-1", "task-overdue-2"})
            self._assert_no_errors()
        finally:
            page.context.close()

    def test_batch_preview_creation_undo_tombstones_all_created_tasks(self) -> None:
        page = self._open_page()
        try:
            paste_text = "1. 准备答辩PPT\n  - 整理图表\n  - 排练演讲\n2. 打印论文"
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
            page.locator("#batch-preview-confirm-btn").click()
            page.locator("#batch-preview-modal.hidden").wait_for(state="attached")

            undo_btn = page.locator("#toast-root .toast .toast-action")
            undo_btn.wait_for(state="visible")
            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            self.assertEqual(len(self.server_state.pushed_batches), 1)
            created_ids = [r["id"] for r in self.server_state.pushed_batches[0]]
            self.assertEqual(len(created_ids), 4)

            # Click Undo -> tombstones all 4 created tasks
            undo_btn.click()
            page.wait_for_function(
                "() => document.querySelectorAll('#toast-root .toast .toast-action').length === 0"
            )
            self.assertEqual(len(self.server_state.pushed_batches), 2)
            undo_batch = self.server_state.pushed_batches[1]
            self.assertEqual([r["id"] for r in undo_batch], created_ids)
            self.assertTrue(all(r.get("deletedAt") is not None for r in undo_batch))
            self._assert_no_errors()
        finally:
            page.context.close()

    def test_bulk_actions_and_cascading_delete_undo_restores_hierarchy(self) -> None:
        page = self._open_page()
        try:
            # 1. Select parent task and bulk-change priority -> Undo restores original priority
            parent_row = page.locator('#tasks-todo-list-slot .todo-row[data-task-id="task-parent"]')
            parent_row.locator(".task-select-check").click()
            page.locator("#bulk-action-bar:not(.hidden)").wait_for(state="visible")
            page.locator('#bulk-action-bar [data-bulk-action="priority"]').click()
            page.locator('#bulk-popover-root [data-bulk-priority="3"]').click()
            page.locator("#bulk-action-bar.hidden").wait_for(state="attached")

            undo_btn = page.locator("#toast-root .toast .toast-action").last
            undo_btn.wait_for(state="visible")
            self.assertEqual(len(self.server_state.pushed_batches), 1)
            self.assertEqual(self.server_state.pushed_batches[0][0]["data"]["priority"], 3)

            undo_btn.click()
            page.wait_for_timeout(200)
            self.assertEqual(len(self.server_state.pushed_batches), 2)
            self.assertEqual(self.server_state.pushed_batches[1][0]["data"]["priority"], 1)

            # 2. Select parent task (which has child + grandchild) and bulk delete
            parent_row.locator(".task-select-check").click()
            page.locator('#bulk-action-bar [data-bulk-action="delete"]').click()
            page.locator('#bulk-popover-root [data-bulk-delete-confirm="true"]').click()
            page.locator("#bulk-action-bar.hidden").wait_for(state="attached")

            self.assertEqual(len(self.server_state.pushed_batches), 3)
            delete_batch = self.server_state.pushed_batches[2]
            self.assertEqual(
                {r["id"] for r in delete_batch},
                {"task-parent", "task-child-1", "task-grandchild-1"},
            )
            self.assertTrue(all(r.get("deletedAt") is not None for r in delete_batch))

            # 3. Undo cascading bulk delete -> restores parent, child, and grandchild
            undo_btn = page.locator("#toast-root .toast .toast-action").last
            undo_btn.wait_for(state="visible")
            undo_btn.click()
            parent_row.wait_for(state="visible")
            self.assertEqual(len(self.server_state.pushed_batches), 4)
            restore_batch = self.server_state.pushed_batches[3]
            self.assertEqual(
                {r["id"] for r in restore_batch},
                {"task-parent", "task-child-1", "task-grandchild-1"},
            )
            self.assertTrue(all(r.get("deletedAt") is None for r in restore_batch))
            self._assert_no_errors()
        finally:
            page.context.close()

    def test_toggle_task_done_supports_undo(self) -> None:
        page = self._open_page()
        try:
            other_row = page.locator('#tasks-todo-list-slot .todo-row[data-task-id="task-other"]')
            other_row.locator('button[aria-label="标记完成"]').click()
            undo_btn = page.locator("#toast-root .toast .toast-action")
            undo_btn.wait_for(state="visible")
            self.assertEqual(page.locator("#toast-root .toast").count(), 1)
            self.assertEqual(len(self.server_state.pushed_batches), 1)
            self.assertTrue(self.server_state.pushed_batches[0][0]["data"]["done"])

            undo_btn.click()
            other_row.wait_for(state="visible")
            self.assertEqual(len(self.server_state.pushed_batches), 2)
            self.assertFalse(self.server_state.pushed_batches[1][0]["data"]["done"])
            self.assertIsNone(self.server_state.pushed_batches[1][0]["data"].get("doneAt"))
            self._assert_no_errors()
        finally:
            page.context.close()

    def test_perform_undo_chunks_large_batches_by_max_push_batch(self) -> None:
        # Seed parent with 1002 subtasks -> deleting parent from inspector creates 1005-item undo entry
        self.server_state.reset(extra_subtasks_for_parent=1002)
        page = self._open_page()
        try:
            parent_row = page.locator('#tasks-todo-list-slot .todo-row[data-task-id="task-parent"]')
            parent_row.locator(".todo-row-trigger").click()
            page.locator("#inspector:not(.hidden)").wait_for(state="visible")
            page.locator('#inspector [data-focus-key="inspector-delete-trigger"]').click()
            page.locator('#inspector [data-focus-key="inspector-delete-confirm"]').click()

            undo_btn = page.locator("#toast-root .toast .toast-action")
            undo_btn.wait_for(state="visible")
            self.assertEqual(len(self.server_state.pushed_batches), 1)
            self.assertEqual(len(self.server_state.pushed_batches[0]), 1005)

            # Clicking Undo must chunk 1005 records into 1000 + 5 without truncation
            undo_btn.click()
            parent_row.wait_for(state="visible")
            self.assertEqual(len(self.server_state.pushed_batches), 3)
            self.assertEqual(len(self.server_state.pushed_batches[1]), 1000)
            self.assertEqual(len(self.server_state.pushed_batches[2]), 5)
            restored_ids = {
                r["id"]
                for batch in self.server_state.pushed_batches[1:]
                for r in batch
                if r.get("deletedAt") is None
            }
            self.assertEqual(len(restored_ids), 1005)
            self.assertIn("task-parent", restored_ids)
            self.assertIn("task-extra-sub-1001", restored_ids)
            self._assert_no_errors()
        finally:
            page.context.close()

    def test_honest_recovery_copy_across_gate_and_views(self) -> None:
        # Static asset check
        for filename in ("index.html", "app.js"):
            content = (LANWEB_APP_DIR / filename).read_text(encoding="utf-8")
            self.assertNotIn("手机端可一键撤销", content)
            self.assertNotIn("手机端一键撤销", content)
            self.assertNotIn("手机端也可一键撤销", content)

        # Rendered UI check on gate, tasks overdue footer, task inspector, and MCP view
        page = self._open_page(unlock=False)
        try:
            gate_notice = page.locator(".gate-notice").inner_text()
            self.assertIn("电脑端当前会话支持撤销", gate_notice)
            self.assertIn("回收站", gate_notice)

            for idx, digit in enumerate("123456"):
                page.locator(f"#pin-{idx}").fill(digit)
            page.locator("#app-shell:not(.hidden)").wait_for(state="visible")

            page.locator('#nav-list .nav-item[data-view="tasks"]').click()
            page.locator('#tasks-overdue-slot [data-overdue-action="toggle-panel"]').click()
            footer_text = page.locator(".overdue-triage-footer").inner_text()
            self.assertIn("撤销", footer_text)
            self.assertIn("回收站", footer_text)

            page.locator(
                '#tasks-todo-list-slot .todo-row[data-task-id="task-other"] .todo-row-trigger'
            ).click()
            page.locator("#inspector:not(.hidden)").wait_for(state="visible")
            inspector_hint = page.locator("#inspector-footer .gate-hint").inner_text()
            self.assertIn("当前会话支持撤销", inspector_hint)
            self.assertIn("回收站", inspector_hint)

            page.locator('#nav-list .nav-item[data-view="mcp"]').click()
            mcp_text = page.locator("#main-stage").inner_text()
            self.assertIn("回收站", mcp_text)
            self.assertNotIn("手机端一键撤销", mcp_text)
            self._assert_no_errors()
        finally:
            page.context.close()


if __name__ == "__main__":
    unittest.main()
