#!/usr/bin/env python3
"""Goke Error Triage MCP Server (stdio JSON-RPC 2.0, zero external dependencies).

Talks to `goke-telemetry` via:
  1. HTTP Admin API (default when GOKE_TELEMETRY_ADMIN_TOKEN is set):
       GOKE_TELEMETRY_URL         (default: https://goke.xeed.ink)
       GOKE_TELEMETRY_ADMIN_TOKEN (required for HTTP mode)
       GOKE_TELEMETRY_TIMEOUT     (default: 15 seconds)
  2. SSH CLI fallback (when GOKE_TELEMETRY_SSH_HOST is set and no HTTP token,
     or when GOKE_TELEMETRY_TRANSPORT=ssh):
       GOKE_TELEMETRY_SSH_HOST    (e.g. gx)
       GOKE_TELEMETRY_SSH_BIN     (default: /usr/local/bin/goke-telemetry)
       GOKE_TELEMETRY_REMOTE_DATA (default: /var/lib/goke-telemetry)
"""

from __future__ import annotations

import contextlib
import json
import os
import re
import shlex
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
from typing import Any, BinaryIO, Protocol

SERVER_NAME = "goke-errors"
SERVER_VERSION = "1.0.0"
SUPPORTED_PROTOCOL_VERSIONS = ("2025-06-18", "2025-03-26", "2024-11-05")
DEFAULT_PROTOCOL_VERSION = "2024-11-05"

VALID_STATUSES = ("open", "investigating", "fixed", "ignored", "duplicate")
CODE_RE = re.compile(
    r"^GK-[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{4}-[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{4}$"
)


class BackendError(Exception):
    """Raised when a telemetry backend operation fails."""


class TelemetryBackend(Protocol):
    def list_errors(
        self,
        *,
        status: str = "open",
        source: str = "",
        version: str = "",
        platform: str = "",
        q: str = "",
        limit: int = 50,
    ) -> dict[str, Any]: ...

    def get_error(self, code: str) -> dict[str, Any]: ...

    def update_error_status(self, code: str, patch: dict[str, Any]) -> dict[str, Any]: ...

    def batch_update_error_status(self, payload: dict[str, Any]) -> dict[str, Any]: ...

    def get_error_summary(self, *, days: int = 14) -> dict[str, Any]: ...


def normalize_code(raw: Any) -> str:
    if not isinstance(raw, str):
        raise ValueError("code must be a string in GK-XXXX-XXXX format")
    code = raw.strip().upper()
    if not CODE_RE.match(code):
        raise ValueError(f"invalid error code {raw!r}; expected GK-XXXX-XXXX")
    return code


def validate_status(raw: Any) -> str:
    if not isinstance(raw, str):
        raise ValueError(f"status must be one of: {', '.join(VALID_STATUSES)}")
    val = raw.strip().lower()
    if val not in VALID_STATUSES:
        raise ValueError(f"invalid status {raw!r}; expected one of: {', '.join(VALID_STATUSES)}")
    return val


def validate_status_filter(raw: Any) -> str:
    if raw is None:
        return "open"
    if not isinstance(raw, str):
        raise ValueError("status filter must be a string")
    cleaned = raw.strip().lower()
    if not cleaned:
        return "open"
    if cleaned == "all":
        return "all"
    parts = [p.strip() for p in cleaned.split(",") if p.strip()]
    if not parts:
        return "open"
    for p in parts:
        if p == "all":
            return "all"
        if p not in VALID_STATUSES:
            raise ValueError(
                f"invalid status filter {p!r}; expected 'all' or {', '.join(VALID_STATUSES)}"
            )
    return ",".join(dict.fromkeys(parts))


class HttpBackend:
    """Admin HTTP client for goke-telemetry (/api/v1/admin/errors/*)."""

    def __init__(self, base_url: str, admin_token: str, timeout: float = 15.0) -> None:
        self.base_url = base_url.rstrip("/")
        self.admin_token = admin_token.strip()
        self.timeout = timeout

    def _request(
        self,
        method: str,
        path: str,
        *,
        params: dict[str, Any] | None = None,
        body: dict[str, Any] | None = None,
    ) -> dict[str, Any]:
        url = f"{self.base_url}{path}"
        if params:
            filtered = {k: str(v) for k, v in params.items() if v is not None and str(v) != ""}
            if filtered:
                url = f"{url}?{urllib.parse.urlencode(filtered)}"

        data = None
        headers = {
            "Authorization": f"Bearer {self.admin_token}",
            "Accept": "application/json",
            "User-Agent": f"{SERVER_NAME}-mcp/{SERVER_VERSION}",
        }
        if body is not None:
            data = json.dumps(body, ensure_ascii=False).encode("utf-8")
            headers["Content-Type"] = "application/json; charset=utf-8"

        req = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                raw = resp.read().decode("utf-8")
                return json.loads(raw) if raw.strip() else {}
        except urllib.error.HTTPError as exc:
            err_body = ""
            with contextlib.suppress(Exception):
                err_body = exc.read().decode("utf-8", errors="replace").strip()
            raise BackendError(
                f"HTTP {exc.code} {method} {path}: {err_body or exc.reason}"
            ) from exc
        except urllib.error.URLError as exc:
            raise BackendError(f"Network error contacting {self.base_url}: {exc.reason}") from exc
        except json.JSONDecodeError as exc:
            raise BackendError(f"Invalid JSON response from {url}: {exc}") from exc

    def list_errors(
        self,
        *,
        status: str = "open",
        source: str = "",
        version: str = "",
        platform: str = "",
        q: str = "",
        limit: int = 50,
    ) -> dict[str, Any]:
        return self._request(
            "GET",
            "/api/v1/admin/errors",
            params={
                "status": status,
                "source": source,
                "version": version,
                "platform": platform,
                "q": q,
                "limit": limit,
            },
        )

    def get_error(self, code: str) -> dict[str, Any]:
        return self._request("GET", f"/api/v1/admin/errors/{urllib.parse.quote(code, safe='')}")

    def update_error_status(self, code: str, patch: dict[str, Any]) -> dict[str, Any]:
        return self._request(
            "PATCH",
            f"/api/v1/admin/errors/{urllib.parse.quote(code, safe='')}",
            body=patch,
        )

    def batch_update_error_status(self, payload: dict[str, Any]) -> dict[str, Any]:
        return self._request("POST", "/api/v1/admin/errors/batch-status", body=payload)

    def get_error_summary(self, *, days: int = 14) -> dict[str, Any]:
        return self._request("GET", "/api/v1/admin/errors/summary", params={"days": days})


class SshBackend:
    """SSH fallback invoking `goke-telemetry <subcmd> -json` on a remote host."""

    def __init__(
        self,
        host: str,
        remote_bin: str = "/usr/local/bin/goke-telemetry",
        remote_data: str = "/var/lib/goke-telemetry",
        timeout: float = 20.0,
    ) -> None:
        self.host = host.strip()
        self.remote_bin = remote_bin.strip() or "/usr/local/bin/goke-telemetry"
        self.remote_data = remote_data.strip() or "/var/lib/goke-telemetry"
        self.timeout = timeout

    def _run(self, subcmd: str, args: list[str]) -> dict[str, Any]:
        remote_argv = [self.remote_bin, subcmd, "-data", self.remote_data, "-json", *args]
        remote_cmd = " ".join(shlex.quote(a) for a in remote_argv)
        ssh_cmd = [
            "ssh",
            "-o",
            "BatchMode=yes",
            "-o",
            f"ConnectTimeout={max(3, int(min(self.timeout, 15)))}",
            self.host,
            remote_cmd,
        ]
        try:
            proc = subprocess.run(
                ssh_cmd,
                capture_output=True,
                text=True,
                timeout=self.timeout,
                check=False,
            )
        except subprocess.TimeoutExpired as exc:
            raise BackendError(
                f"SSH command timed out after {self.timeout}s on host {self.host}"
            ) from exc
        except OSError as exc:
            raise BackendError(f"Failed to execute ssh: {exc}") from exc

        if proc.returncode != 0:
            stderr = (proc.stderr or proc.stdout or "").strip()
            raise BackendError(
                f"SSH {self.host} `{subcmd}` failed (exit {proc.returncode}): {stderr}"
            )
        try:
            return json.loads(proc.stdout)
        except json.JSONDecodeError as exc:
            raise BackendError(
                f"Invalid JSON output from remote goke-telemetry `{subcmd}`: {exc}"
            ) from exc

    def list_errors(
        self,
        *,
        status: str = "open",
        source: str = "",
        version: str = "",
        platform: str = "",
        q: str = "",
        limit: int = 50,
    ) -> dict[str, Any]:
        args: list[str] = ["-limit", str(limit)]
        if status:
            args.extend(["-status", status])
        if source:
            args.extend(["-source", source])
        if version:
            args.extend(["-version", version])
        if platform:
            args.extend(["-platform", platform])
        if q:
            args.extend(["-q", q])
        return self._run("list", args)

    def get_error(self, code: str) -> dict[str, Any]:
        return self._run("show", [code])

    def update_error_status(self, code: str, patch: dict[str, Any]) -> dict[str, Any]:
        args: list[str] = []
        if "status" in patch:
            args.extend(["-status", str(patch["status"])])
        if "resolution" in patch:
            args.extend(["-resolution", str(patch["resolution"])])
        if "fixed_version" in patch:
            args.extend(["-fixed-version", str(patch["fixed_version"])])
        if "commit_sha" in patch:
            args.extend(["-commit", str(patch["commit_sha"])])
        if "duplicate_of" in patch:
            args.extend(["-duplicate-of", str(patch["duplicate_of"])])
        args.append(code)
        return self._run("status", args)

    def batch_update_error_status(self, payload: dict[str, Any]) -> dict[str, Any]:
        args: list[str] = ["-status", str(payload["status"])]
        if "resolution" in payload:
            args.extend(["-resolution", str(payload["resolution"])])
        if "fixed_version" in payload:
            args.extend(["-fixed-version", str(payload["fixed_version"])])
        if "commit_sha" in payload:
            args.extend(["-commit", str(payload["commit_sha"])])
        if "duplicate_of" in payload:
            args.extend(["-duplicate-of", str(payload["duplicate_of"])])
        args.extend(payload["codes"])
        res = self._run("status", args)
        # Single-code CLI invocation returns an ErrorRecord; normalize to batch result shape.
        if "updated_count" not in res and "code" in res:
            return {
                "ok": True,
                "status": res.get("status", payload["status"]),
                "updated": [res["code"]],
                "not_found": [],
                "updated_count": 1,
            }
        return res

    def get_error_summary(self, *, days: int = 14) -> dict[str, Any]:
        return self._run("summary", ["-days", str(days)])


class UnconfiguredBackend:
    """Allows MCP handshake/tools listing even before credentials are configured."""

    def _fail(self) -> Any:
        raise BackendError(
            "goke-errors MCP server is not configured. Set GOKE_TELEMETRY_ADMIN_TOKEN "
            "(with optional GOKE_TELEMETRY_URL, default https://goke.xeed.ink) for HTTP mode, "
            "or set GOKE_TELEMETRY_SSH_HOST (e.g. gx) for SSH fallback mode."
        )

    def list_errors(self, **_: Any) -> dict[str, Any]:
        return self._fail()

    def get_error(self, code: str) -> dict[str, Any]:
        return self._fail()

    def update_error_status(self, code: str, patch: dict[str, Any]) -> dict[str, Any]:
        return self._fail()

    def batch_update_error_status(self, payload: dict[str, Any]) -> dict[str, Any]:
        return self._fail()

    def get_error_summary(self, **_: Any) -> dict[str, Any]:
        return self._fail()


def backend_from_env(env: dict[str, str] | None = None) -> TelemetryBackend:
    cfg = os.environ if env is None else env
    transport = cfg.get("GOKE_TELEMETRY_TRANSPORT", "").strip().lower()
    token = cfg.get("GOKE_TELEMETRY_ADMIN_TOKEN", "").strip()
    url = cfg.get("GOKE_TELEMETRY_URL", "https://goke.xeed.ink").strip() or "https://goke.xeed.ink"
    ssh_host = cfg.get("GOKE_TELEMETRY_SSH_HOST", "").strip()
    ssh_bin = cfg.get("GOKE_TELEMETRY_SSH_BIN", "/usr/local/bin/goke-telemetry").strip()
    remote_data = cfg.get("GOKE_TELEMETRY_REMOTE_DATA", "/var/lib/goke-telemetry").strip()
    try:
        timeout = float(cfg.get("GOKE_TELEMETRY_TIMEOUT", "15"))
    except ValueError:
        timeout = 15.0

    if transport == "ssh":
        if ssh_host:
            return SshBackend(
                ssh_host, remote_bin=ssh_bin, remote_data=remote_data, timeout=timeout
            )
        return UnconfiguredBackend()
    if transport == "http":
        if token:
            return HttpBackend(url, token, timeout=timeout)
        return UnconfiguredBackend()

    if token:
        return HttpBackend(url, token, timeout=timeout)
    if ssh_host:
        return SshBackend(ssh_host, remote_bin=ssh_bin, remote_data=remote_data, timeout=timeout)
    return UnconfiguredBackend()


TOOL_DEFINITIONS: list[dict[str, Any]] = [
    {
        "name": "list_error_reports",
        "description": (
            "List Goke client error reports with optional filters. Defaults to status='open' "
            "so triage focuses on unresolved issues. Returns compact summaries (without full stacktrace) "
            "and overall counts_by_status."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "status": {
                    "type": "string",
                    "description": (
                        "Status filter: 'open' (default), 'investigating', 'fixed', 'ignored', "
                        "'duplicate', comma-separated values (e.g. 'open,investigating'), or 'all'."
                    ),
                    "default": "open",
                },
                "source": {
                    "type": "string",
                    "description": "Filter by source substring (e.g. 'Jxfw.jwcwx').",
                },
                "version": {
                    "type": "string",
                    "description": "Filter by app version substring (e.g. 'beta.44').",
                },
                "platform": {
                    "type": "string",
                    "enum": ["android", "ios"],
                    "description": "Filter by client platform.",
                },
                "q": {
                    "type": "string",
                    "description": "Case-insensitive search across code, summary, detail, user note, resolution, and device.",
                },
                "limit": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": 500,
                    "default": 50,
                    "description": "Maximum number of reports to return (default 50).",
                },
            },
            "additionalProperties": False,
        },
        "annotations": {
            "readOnlyHint": True,
            "idempotentHint": True,
            "openWorldHint": True,
        },
    },
    {
        "name": "get_error_report",
        "description": (
            "Fetch full details of a single Goke error report by code (GK-XXXX-XXXX), "
            "including stacktrace/breadcrumbs, client metadata, and lifecycle status."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "code": {
                    "type": "string",
                    "description": "Error report code in GK-XXXX-XXXX format.",
                },
            },
            "required": ["code"],
            "additionalProperties": False,
        },
        "annotations": {
            "readOnlyHint": True,
            "idempotentHint": True,
            "openWorldHint": True,
        },
    },
    {
        "name": "update_error_status",
        "description": (
            "Update the lifecycle status and/or resolution metadata for a single Goke error report."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "code": {
                    "type": "string",
                    "description": "Error report code in GK-XXXX-XXXX format.",
                },
                "status": {
                    "type": "string",
                    "enum": list(VALID_STATUSES),
                    "description": "New lifecycle status.",
                },
                "resolution": {
                    "type": "string",
                    "description": "Resolution or investigation note.",
                },
                "fixed_version": {
                    "type": "string",
                    "description": "App version containing the fix (e.g. 'v0.0.1-beta.50').",
                },
                "commit_sha": {
                    "type": "string",
                    "description": "Git commit SHA of the fix.",
                },
                "duplicate_of": {
                    "type": "string",
                    "description": "Canonical error code (GK-XXXX-XXXX) when marking as duplicate, or '' to clear.",
                },
            },
            "required": ["code"],
            "additionalProperties": False,
        },
        "annotations": {
            "readOnlyHint": False,
            "destructiveHint": False,
            "idempotentHint": True,
            "openWorldHint": True,
        },
    },
    {
        "name": "batch_update_error_status",
        "description": (
            "Update lifecycle status and resolution metadata for multiple Goke error report codes in one call."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "codes": {
                    "type": "array",
                    "items": {"type": "string"},
                    "minItems": 1,
                    "maxItems": 200,
                    "description": "List of error report codes (GK-XXXX-XXXX).",
                },
                "status": {
                    "type": "string",
                    "enum": list(VALID_STATUSES),
                    "description": "New lifecycle status to apply to all codes.",
                },
                "resolution": {
                    "type": "string",
                    "description": "Resolution or investigation note.",
                },
                "fixed_version": {
                    "type": "string",
                    "description": "App version containing the fix (e.g. 'v0.0.1-beta.50').",
                },
                "commit_sha": {
                    "type": "string",
                    "description": "Git commit SHA of the fix.",
                },
                "duplicate_of": {
                    "type": "string",
                    "description": "Canonical error code (GK-XXXX-XXXX) when marking as duplicate.",
                },
            },
            "required": ["codes", "status"],
            "additionalProperties": False,
        },
        "annotations": {
            "readOnlyHint": False,
            "destructiveHint": False,
            "idempotentHint": True,
            "openWorldHint": True,
        },
    },
    {
        "name": "get_error_summary",
        "description": (
            "Get aggregated counts of Goke client error reports by status, source, version, "
            "platform, and recent daily trend."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "days": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": 90,
                    "default": 14,
                    "description": "Number of recent days for the daily trend (default 14).",
                },
            },
            "additionalProperties": False,
        },
        "annotations": {
            "readOnlyHint": True,
            "idempotentHint": True,
            "openWorldHint": True,
        },
    },
]


class McpServer:
    """Minimal JSON-RPC 2.0 MCP server for Goke error triage."""

    def __init__(self, backend: TelemetryBackend) -> None:
        self.backend = backend

    def handle_message(self, msg: dict[str, Any]) -> dict[str, Any] | None:
        if not isinstance(msg, dict):
            return self._error(None, -32600, "Invalid Request: expected JSON object")

        method = msg.get("method")
        req_id = msg.get("id")
        is_notification = "id" not in msg

        if not isinstance(method, str) or not method:
            if is_notification:
                return None
            return self._error(req_id, -32600, "Invalid Request: missing method")

        params = msg.get("params")
        if params is None:
            params = {}
        elif not isinstance(params, dict):
            if is_notification:
                return None
            return self._error(req_id, -32602, "Invalid params: expected object")

        if method == "notifications/initialized" or method.startswith("notifications/"):
            return None

        if method == "initialize":
            client_version = params.get("protocolVersion")
            negotiated = (
                client_version
                if isinstance(client_version, str) and client_version in SUPPORTED_PROTOCOL_VERSIONS
                else DEFAULT_PROTOCOL_VERSION
            )
            return self._result(
                req_id,
                {
                    "protocolVersion": negotiated,
                    "capabilities": {"tools": {"listChanged": False}},
                    "serverInfo": {"name": SERVER_NAME, "version": SERVER_VERSION},
                },
            )

        if method == "ping":
            return self._result(req_id, {})

        if method == "tools/list":
            return self._result(req_id, {"tools": TOOL_DEFINITIONS})

        if method == "tools/call":
            return self._handle_tool_call(req_id, params)

        if is_notification:
            return None
        return self._error(req_id, -32601, f"Method not found: {method}")

    def _handle_tool_call(self, req_id: Any, params: dict[str, Any]) -> dict[str, Any]:
        name = params.get("name")
        arguments = params.get("arguments") or {}
        if not isinstance(name, str) or not name:
            return self._error(req_id, -32602, "Invalid params: missing tool name")
        if not isinstance(arguments, dict):
            return self._error(req_id, -32602, "Invalid params: arguments must be an object")

        try:
            data = self.dispatch_tool(name, arguments)
        except ValueError as exc:
            return self._tool_error(req_id, f"Validation error: {exc}")
        except BackendError as exc:
            return self._tool_error(req_id, str(exc))
        except Exception as exc:
            return self._tool_error(req_id, f"Unexpected error: {exc}")

        return self._result(
            req_id,
            {
                "content": [
                    {
                        "type": "text",
                        "text": json.dumps(data, ensure_ascii=False, indent=2),
                    }
                ],
                "structuredContent": data,
                "isError": False,
            },
        )

    def dispatch_tool(self, name: str, args: dict[str, Any]) -> dict[str, Any]:
        if name == "list_error_reports":
            status = validate_status_filter(args.get("status", "open"))
            limit = int(args.get("limit", 50))
            if limit < 1 or limit > 500:
                raise ValueError("limit must be between 1 and 500")
            platform = str(args.get("platform", "") or "").strip().lower()
            if platform and platform not in ("android", "ios"):
                raise ValueError("platform must be 'android' or 'ios'")
            return self.backend.list_errors(
                status=status,
                source=str(args.get("source", "") or "").strip(),
                version=str(args.get("version", "") or "").strip(),
                platform=platform,
                q=str(args.get("q", "") or "").strip(),
                limit=limit,
            )

        if name == "get_error_report":
            code = normalize_code(args.get("code"))
            return self.backend.get_error(code)

        if name == "update_error_status":
            code = normalize_code(args.get("code"))
            patch: dict[str, Any] = {}
            if "status" in args and args["status"] is not None:
                patch["status"] = validate_status(args["status"])
            for field in ("resolution", "fixed_version", "commit_sha"):
                if field in args and args[field] is not None:
                    patch[field] = str(args[field])
            if "duplicate_of" in args and args["duplicate_of"] is not None:
                raw_dup = str(args["duplicate_of"]).strip()
                if raw_dup == "":
                    patch["duplicate_of"] = ""
                else:
                    dup = normalize_code(raw_dup)
                    if dup == code:
                        raise ValueError("duplicate_of cannot reference the same error code")
                    patch["duplicate_of"] = dup
            if not patch:
                raise ValueError(
                    "at least one field to update is required (status, resolution, fixed_version, commit_sha, duplicate_of)"
                )
            return self.backend.update_error_status(code, patch)

        if name == "batch_update_error_status":
            raw_codes = args.get("codes")
            if not isinstance(raw_codes, list) or not raw_codes:
                raise ValueError("codes must be a non-empty list of GK-XXXX-XXXX codes")
            if len(raw_codes) > 200:
                raise ValueError("at most 200 codes may be updated per batch")
            codes = [normalize_code(c) for c in raw_codes]
            status = validate_status(args.get("status"))
            payload: dict[str, Any] = {"codes": codes, "status": status}
            for field in ("resolution", "fixed_version", "commit_sha"):
                if field in args and args[field] is not None:
                    payload[field] = str(args[field])
            if "duplicate_of" in args and args["duplicate_of"] is not None:
                raw_dup = str(args["duplicate_of"]).strip()
                if raw_dup == "":
                    payload["duplicate_of"] = ""
                else:
                    dup = normalize_code(raw_dup)
                    if dup in codes:
                        raise ValueError("duplicate_of cannot be in the codes list")
                    payload["duplicate_of"] = dup
            return self.backend.batch_update_error_status(payload)

        if name == "get_error_summary":
            days = int(args.get("days", 14))
            if days < 1 or days > 90:
                raise ValueError("days must be between 1 and 90")
            return self.backend.get_error_summary(days=days)

        raise ValueError(f"unknown tool: {name}")

    @staticmethod
    def _result(req_id: Any, result: dict[str, Any]) -> dict[str, Any]:
        return {"jsonrpc": "2.0", "id": req_id, "result": result}

    @staticmethod
    def _error(req_id: Any, code: int, message: str) -> dict[str, Any]:
        return {"jsonrpc": "2.0", "id": req_id, "error": {"code": code, "message": message}}

    @staticmethod
    def _tool_error(req_id: Any, message: str) -> dict[str, Any]:
        return {
            "jsonrpc": "2.0",
            "id": req_id,
            "result": {
                "content": [{"type": "text", "text": message}],
                "isError": True,
            },
        }

    def serve_stdio(self, stdin: BinaryIO | None = None, stdout: BinaryIO | None = None) -> None:
        in_stream = sys.stdin.buffer if stdin is None else stdin
        out_stream = sys.stdout.buffer if stdout is None else stdout

        for raw_line in in_stream:
            line = raw_line.strip()
            if not line:
                continue
            try:
                msg = json.loads(line.decode("utf-8"))
            except (UnicodeDecodeError, json.JSONDecodeError) as exc:
                resp = self._error(None, -32700, f"Parse error: {exc}")
            else:
                resp = self.handle_message(msg)
            if resp is not None:
                encoded = (json.dumps(resp, ensure_ascii=False) + "\n").encode("utf-8")
                out_stream.write(encoded)
                out_stream.flush()


def main() -> int:
    server = McpServer(backend_from_env())
    server.serve_stdio()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
