#!/usr/bin/env python3
"""Unit tests for the Goke Error Triage MCP server (stdlib unittest)."""

from __future__ import annotations

import http.server
import io
import json
import subprocess
import sys
import threading
import unittest
from pathlib import Path
from typing import Any
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import server as mcp


class FakeBackend:
    def __init__(self) -> None:
        self.calls: list[tuple[str, Any]] = []

    def list_errors(self, **kwargs: Any) -> dict[str, Any]:
        self.calls.append(("list_errors", kwargs))
        return {
            "total": 1,
            "returned": 1,
            "counts_by_status": {
                "open": 1,
                "investigating": 0,
                "fixed": 2,
                "ignored": 0,
                "duplicate": 0,
            },
            "errors": [
                {
                    "code": "GK-4FN2-9QSX",
                    "status": "open",
                    "source": "Jxfw.jwcwx",
                    "summary": "jwcwx unexpected redirect (302)",
                }
            ],
        }

    def get_error(self, code: str) -> dict[str, Any]:
        self.calls.append(("get_error", code))
        return {"code": code, "status": "open", "detail": "stacktrace..."}

    def update_error_status(self, code: str, patch: dict[str, Any]) -> dict[str, Any]:
        self.calls.append(("update_error_status", (code, patch)))
        return {"code": code, **patch}

    def batch_update_error_status(self, payload: dict[str, Any]) -> dict[str, Any]:
        self.calls.append(("batch_update_error_status", payload))
        return {
            "ok": True,
            "status": payload["status"],
            "updated": payload["codes"],
            "not_found": [],
            "updated_count": len(payload["codes"]),
        }

    def get_error_summary(self, *, days: int = 14) -> dict[str, Any]:
        self.calls.append(("get_error_summary", days))
        return {
            "total": 5,
            "counts_by_status": {
                "open": 5,
                "investigating": 0,
                "fixed": 0,
                "ignored": 0,
                "duplicate": 0,
            },
            "counts_by_source": {"Jxfw.jwcwx": 3},
            "counts_by_version": {"0.0.1-beta.44": 2},
            "counts_by_platform": {"android": 5},
            "recent_daily": [{"date": "2026-12-18", "total": 5, "open": 5}],
        }


class McpProtocolTests(unittest.TestCase):
    def setUp(self) -> None:
        self.backend = FakeBackend()
        self.srv = mcp.McpServer(self.backend)

    def test_initialize_and_notifications(self) -> None:
        resp = self.srv.handle_message(
            {
                "jsonrpc": "2.0",
                "id": 1,
                "method": "initialize",
                "params": {"protocolVersion": "2025-03-26"},
            }
        )
        assert resp is not None
        self.assertEqual(resp["result"]["protocolVersion"], "2025-03-26")
        self.assertEqual(resp["result"]["serverInfo"]["name"], "goke-errors")

        # Unknown protocol version falls back to default.
        resp2 = self.srv.handle_message(
            {
                "jsonrpc": "2.0",
                "id": 2,
                "method": "initialize",
                "params": {"protocolVersion": "1999-01-01"},
            }
        )
        assert resp2 is not None
        self.assertEqual(resp2["result"]["protocolVersion"], mcp.DEFAULT_PROTOCOL_VERSION)

        # Notification produces no response.
        self.assertIsNone(
            self.srv.handle_message({"jsonrpc": "2.0", "method": "notifications/initialized"})
        )

    def test_tools_list_contains_all_five_tools(self) -> None:
        resp = self.srv.handle_message({"jsonrpc": "2.0", "id": 3, "method": "tools/list"})
        assert resp is not None
        names = [t["name"] for t in resp["result"]["tools"]]
        self.assertEqual(
            names,
            [
                "list_error_reports",
                "get_error_report",
                "update_error_status",
                "batch_update_error_status",
                "get_error_summary",
            ],
        )

    def test_stdio_roundtrip_and_parse_error(self) -> None:
        raw_in = (
            b'{"jsonrpc":"2.0","id":1,"method":"ping"}\n'
            b'{"jsonrpc":"2.0","method":"notifications/initialized"}\n'
            b"{not json\n"
            b'{"jsonrpc":"2.0","id":2,"method":"unknown/method"}\n'
        )
        stdin = io.BytesIO(raw_in)
        stdout = io.BytesIO()
        self.srv.serve_stdio(stdin=stdin, stdout=stdout)

        lines = [
            json.loads(line)
            for line in stdout.getvalue().decode("utf-8").splitlines()
            if line.strip()
        ]
        self.assertEqual(len(lines), 3)
        self.assertEqual(lines[0], {"jsonrpc": "2.0", "id": 1, "result": {}})
        self.assertEqual(lines[1]["error"]["code"], -32700)
        self.assertEqual(lines[2]["error"]["code"], -32601)

    def test_tool_calls_and_validation(self) -> None:
        # list_error_reports defaults to status="open".
        resp = self.srv.handle_message(
            {
                "jsonrpc": "2.0",
                "id": 10,
                "method": "tools/call",
                "params": {"name": "list_error_reports", "arguments": {}},
            }
        )
        assert resp is not None
        self.assertFalse(resp["result"]["isError"])
        self.assertEqual(self.backend.calls[-1][0], "list_errors")
        self.assertEqual(self.backend.calls[-1][1]["status"], "open")

        # get_error_report normalizes lowercase code.
        resp_get = self.srv.handle_message(
            {
                "jsonrpc": "2.0",
                "id": 11,
                "method": "tools/call",
                "params": {"name": "get_error_report", "arguments": {"code": "gk-4fn2-9qsx"}},
            }
        )
        assert resp_get is not None
        self.assertFalse(resp_get["result"]["isError"])
        self.assertEqual(self.backend.calls[-1], ("get_error", "GK-4FN2-9QSX"))

        # update_error_status rejects empty patch and self-duplicate.
        resp_bad = self.srv.handle_message(
            {
                "jsonrpc": "2.0",
                "id": 12,
                "method": "tools/call",
                "params": {"name": "update_error_status", "arguments": {"code": "GK-4FN2-9QSX"}},
            }
        )
        assert resp_bad is not None
        self.assertTrue(resp_bad["result"]["isError"])

        resp_self_dup = self.srv.handle_message(
            {
                "jsonrpc": "2.0",
                "id": 13,
                "method": "tools/call",
                "params": {
                    "name": "update_error_status",
                    "arguments": {
                        "code": "GK-4FN2-9QSX",
                        "status": "duplicate",
                        "duplicate_of": "GK-4FN2-9QSX",
                    },
                },
            }
        )
        assert resp_self_dup is not None
        self.assertTrue(resp_self_dup["result"]["isError"])

        # batch_update_error_status succeeds.
        resp_batch = self.srv.handle_message(
            {
                "jsonrpc": "2.0",
                "id": 14,
                "method": "tools/call",
                "params": {
                    "name": "batch_update_error_status",
                    "arguments": {
                        "codes": ["gk-4fn2-9qsx", "GK-5TAR-DZ5E"],
                        "status": "fixed",
                        "fixed_version": "v0.0.1-beta.50",
                        "commit_sha": "abc1234",
                    },
                },
            }
        )
        assert resp_batch is not None
        self.assertFalse(resp_batch["result"]["isError"])
        self.assertEqual(
            resp_batch["result"]["structuredContent"]["updated"], ["GK-4FN2-9QSX", "GK-5TAR-DZ5E"]
        )

        # get_error_summary succeeds.
        resp_sum = self.srv.handle_message(
            {
                "jsonrpc": "2.0",
                "id": 15,
                "method": "tools/call",
                "params": {"name": "get_error_summary", "arguments": {"days": 7}},
            }
        )
        assert resp_sum is not None
        self.assertFalse(resp_sum["result"]["isError"])
        self.assertEqual(self.backend.calls[-1], ("get_error_summary", 7))


class HttpBackendTests(unittest.TestCase):
    def setUp(self) -> None:
        self.received: list[tuple[str, str, str, Any]] = []
        outer = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def _handle(self) -> None:
                auth = self.headers.get("Authorization", "")
                length = int(self.headers.get("Content-Length", "0") or "0")
                raw = self.rfile.read(length).decode("utf-8") if length > 0 else ""
                body = json.loads(raw) if raw else None
                outer.received.append((self.command, self.path, auth, body))

                if auth != "Bearer test-token":
                    self.send_response(401)
                    self.send_header("Content-Type", "application/json")
                    self.end_headers()
                    self.wfile.write(b'{"error":"unauthorized"}')
                    return

                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.end_headers()
                self.wfile.write(
                    json.dumps({"ok": True, "path": self.path, "body": body}).encode("utf-8")
                )

            do_GET = _handle
            do_PATCH = _handle
            do_POST = _handle

            def log_message(self, format: str, *args: Any) -> None:
                pass

        self.httpd = http.server.HTTPServer(("127.0.0.1", 0), Handler)
        self.port = self.httpd.server_address[1]
        self.thread = threading.Thread(target=self.httpd.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self) -> None:
        self.httpd.shutdown()
        self.httpd.server_close()

    def test_http_backend_requests_and_auth_error(self) -> None:
        backend = mcp.HttpBackend(f"http://127.0.0.1:{self.port}", "test-token")
        res_list = backend.list_errors(status="open", source="Jxfw", limit=20)
        self.assertTrue(res_list["ok"])
        self.assertIn("status=open", self.received[-1][1])
        self.assertIn("source=Jxfw", self.received[-1][1])

        res_patch = backend.update_error_status(
            "GK-4FN2-9QSX", {"status": "fixed", "commit_sha": "deadbeef"}
        )
        self.assertTrue(res_patch["ok"])
        self.assertEqual(self.received[-1][0], "PATCH")
        self.assertEqual(self.received[-1][3], {"status": "fixed", "commit_sha": "deadbeef"})

        res_batch = backend.batch_update_error_status(
            {"codes": ["GK-4FN2-9QSX"], "status": "ignored"}
        )
        self.assertTrue(res_batch["ok"])
        self.assertEqual(self.received[-1][0], "POST")
        self.assertEqual(self.received[-1][1], "/api/v1/admin/errors/batch-status")

        res_sum = backend.get_error_summary(days=7)
        self.assertTrue(res_sum["ok"])
        self.assertEqual(self.received[-1][1], "/api/v1/admin/errors/summary?days=7")

        bad_backend = mcp.HttpBackend(f"http://127.0.0.1:{self.port}", "wrong-token")
        with self.assertRaises(mcp.BackendError) as ctx:
            bad_backend.get_error("GK-4FN2-9QSX")
        self.assertIn("HTTP 401", str(ctx.exception))


class SshAndEnvSelectionTests(unittest.TestCase):
    def test_ssh_backend_builds_safe_commands(self) -> None:
        backend = mcp.SshBackend(
            "gx", remote_bin="/usr/local/bin/goke-telemetry", remote_data="/var/lib/goke-telemetry"
        )

        fake_proc = subprocess.CompletedProcess(
            args=["ssh"],
            returncode=0,
            stdout=json.dumps({"code": "GK-4FN2-9QSX", "status": "fixed"}),
            stderr="",
        )
        with mock.patch("subprocess.run", return_value=fake_proc) as run_mock:
            res = backend.batch_update_error_status(
                {"codes": ["GK-4FN2-9QSX"], "status": "fixed", "resolution": "fixed $(whoami)"}
            )
            self.assertEqual(res["updated_count"], 1)
            self.assertEqual(res["updated"], ["GK-4FN2-9QSX"])
            called_cmd = run_mock.call_args[0][0]
            self.assertEqual(called_cmd[0], "ssh")
            self.assertIn("gx", called_cmd)
            # Shell-quoted resolution prevents command substitution.
            self.assertIn("'fixed $(whoami)'", called_cmd[-1])

    def test_backend_from_env_selection(self) -> None:
        self.assertIsInstance(mcp.backend_from_env({}), mcp.UnconfiguredBackend)
        self.assertIsInstance(
            mcp.backend_from_env({"GOKE_TELEMETRY_ADMIN_TOKEN": "tok"}),
            mcp.HttpBackend,
        )
        self.assertIsInstance(
            mcp.backend_from_env({"GOKE_TELEMETRY_SSH_HOST": "gx"}),
            mcp.SshBackend,
        )
        self.assertIsInstance(
            mcp.backend_from_env(
                {
                    "GOKE_TELEMETRY_ADMIN_TOKEN": "tok",
                    "GOKE_TELEMETRY_SSH_HOST": "gx",
                    "GOKE_TELEMETRY_TRANSPORT": "ssh",
                }
            ),
            mcp.SshBackend,
        )


if __name__ == "__main__":
    unittest.main()
