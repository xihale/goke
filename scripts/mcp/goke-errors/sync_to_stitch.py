#!/usr/bin/env python3
"""Sync redacted, classified Goke client error reports into a Stitch Loop context.

Zero third-party dependencies. Reuses ``backend_from_env()`` from ``server.py``
(HTTPS Admin API with SSH CLI fallback) and updates a single rolling Stitch
context in place so the workspace never accumulates duplicate snapshots.

External campus-network failures (DNS failures, unreachable campus hosts, pure
socket timeouts) are separated from actionable code bugs and summarized as
aggregate counts instead of noisy individual stack traces.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import subprocess
import sys
from collections import Counter, defaultdict
from pathlib import Path
from typing import Any

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import server as goke_errors  # noqa: E402

DEFAULT_WORKSPACE_ID = "b72b9653-8f1f-41cf-86df-8e249cfdc714"
DEFAULT_DATA_SOURCE = "goke-error-reports"
DEFAULT_STATE_FILE = Path.home() / ".local" / "state" / "goke" / "stitch-errors-context.json"
MAX_PAYLOAD_BYTES = int(9.5 * 1024 * 1024)

EXTERNAL_HOST_RE = re.compile(
    r"(?:authserver|jxfw|ehall|ykt|jwgl|cas|webvpn|jwc|my)\.gdut\.edu\.cn|"
    r"(?:Unable to resolve host|UnknownHostException)\s*\"?([a-zA-Z0-9.-]+)\"?",
    re.IGNORECASE,
)

HOST_EXTRACT_RE = re.compile(
    r'Unable to resolve host\s+"([^"]+)"|failed to connect to\s+([^\s/(]+)|([a-zA-Z0-9.-]+\.gdut\.edu\.cn)',
    re.IGNORECASE,
)

EXTERNAL_NETWORK_PATTERNS: list[tuple[str, re.Pattern[str]]] = [
    (
        "dns_resolution_failed",
        re.compile(
            r"UnknownHostException|Unable to resolve host|No address associated with hostname",
            re.IGNORECASE,
        ),
    ),
    (
        "connect_timeout",
        re.compile(
            r"SocketTimeoutException|ConnectTimeoutException|timeout|timed out",
            re.IGNORECASE,
        ),
    ),
    (
        "connection_failed",
        re.compile(
            r"ConnectException|NoRouteToHostException|Network is unreachable|"
            r"Software caused connection abort|Connection reset by peer|"
            r"ECONNREFUSED|ECONNRESET|ENETUNREACH|EHOSTUNREACH",
            re.IGNORECASE,
        ),
    ),
    (
        "tls_handshake_network",
        re.compile(
            r"SSLHandshakeException.*(?:closed|reset|timeout|aborted)|Connection closed by peer",
            re.IGNORECASE,
        ),
    ),
]

REDACT_PATTERNS: list[tuple[re.Pattern[str], str]] = [
    (re.compile(r"Bearer\s+[A-Za-z0-9._\-+/=]+", re.IGNORECASE), "Bearer [REDACTED]"),
    (
        re.compile(
            r"(?i)(password|passwd|pwd|secret|token|api[_-]?key|cookie|jsessionid|castgc)"
            r"(\s*[:=]\s*[\"']?)([^\"'\s&,;}\]]+)"
        ),
        r"\1\2[REDACTED]",
    ),
    (re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b"), "[EMAIL]"),
    (re.compile(r"(?<!\d)1[3-9]\d{9}(?!\d)"), "[PHONE]"),
    (re.compile(r"(?<!\d)\d{17}[\dXx](?!\d)"), "[ID_CARD]"),
    # Student IDs commonly start with 31/32/21 and are 10 digits.
    (re.compile(r"(?<!\d)(?:31|32|21)\d{8}(?!\d)"), "[STUDENT_ID]"),
]

# Strip leading short report prefixes like "ql1: " or "tk1: " when grouping.
SHORT_PREFIX_RE = re.compile(r"^[a-z0-9]{2,6}:\s*", re.IGNORECASE)


def redact_text(text: str) -> str:
    result = text or ""
    for pattern, replacement in REDACT_PATTERNS:
        result = pattern.sub(replacement, result)
    return result


def extract_host(text: str) -> str:
    match = HOST_EXTRACT_RE.search(text or "")
    if not match:
        return ""
    for group in match.groups():
        if group:
            return group.lower().strip(".")
    return ""


def normalize_signature(summary: str) -> str:
    cleaned = SHORT_PREFIX_RE.sub("", (summary or "").strip())
    cleaned = re.sub(r"0x[0-9a-fA-F]+", "<hex>", cleaned)
    cleaned = re.sub(r"\b\d{4,}\b", "<num>", cleaned)
    cleaned = re.sub(r"\s+", " ", cleaned)
    return cleaned[:160]


def classify_report(report: dict[str, Any]) -> tuple[str, str, str]:
    """Return (category, reason, host).

    category is either ``"external_network"`` or ``"actionable"``.
    """
    summary = str(report.get("summary") or "")
    detail = str(report.get("detail") or "")
    source = str(report.get("source") or "")
    combined = f"{source}\n{summary}\n{detail[:1500]}"

    # Never swallow fatal local programming errors even if a campus URL appears in logs.
    if re.search(
        r"NullPointerException|IndexOutOfBoundsException|ClassCastException|"
        r"IllegalStateException|IllegalArgumentException|SerializationException|"
        r"JsonDecodingException|SQLiteException|OutOfMemoryError",
        summary,
        re.IGNORECASE,
    ):
        return ("actionable", "local_exception", "")

    host = extract_host(combined)
    is_campus_context = (
        source.startswith("Jxfw.")
        or "无法连接教务" in summary
        or "教务" in summary
        or bool(EXTERNAL_HOST_RE.search(combined))
    )

    for reason, pattern in EXTERNAL_NETWORK_PATTERNS:
        if pattern.search(summary) or (is_campus_context and pattern.search(detail[:1000])):
            if reason == "dns_resolution_failed" or is_campus_context:
                return ("external_network", reason, host)

    return ("actionable", "code_or_unknown", host)


def build_snapshot(
    backend: goke_errors.TelemetryBackend,
    *,
    days: int = 30,
    limit: int = 100,
    max_detail_chars: int = 2500,
    max_groups: int = 20,
    fetch_details_for_noise: bool = False,
) -> tuple[dict[str, Any], dict[str, str]]:
    summary = backend.get_error_summary(days=days)
    open_list = backend.list_errors(status="open", limit=limit)
    items = open_list.get("errors") or []

    actionable_buckets: dict[tuple[str, str], dict[str, Any]] = {}
    noise_total = 0
    noise_by_reason: Counter[str] = Counter()
    noise_by_host: Counter[str] = Counter()
    noise_by_source: Counter[str] = Counter()
    noise_by_version: Counter[str] = Counter()
    noise_sample_codes: list[str] = []

    for item in items:
        code = str(item.get("code") or "")
        source = str(item.get("source") or "unknown")
        version = str(item.get("version") or "unknown")
        platform = str(item.get("platform") or "unknown")
        item_summary = str(item.get("summary") or "")

        # Fetch full detail only when needed (always for non-obvious open errors).
        category, reason, host = classify_report(item)
        full_item = item
        if code and (category == "actionable" or fetch_details_for_noise):
            try:
                fetched = backend.get_error(code)
                if isinstance(fetched, dict):
                    full_item = fetched
                    category, reason, host = classify_report(full_item)
            except Exception:
                # Keep list-level metadata if fetching a single record fails.
                pass

        if category == "external_network":
            noise_total += 1
            noise_by_reason[reason] += 1
            noise_by_host[host or "unknown"] += 1
            noise_by_source[source] += 1
            noise_by_version[version] += 1
            if len(noise_sample_codes) < 5 and code:
                noise_sample_codes.append(code)
            continue

        sig = normalize_signature(str(full_item.get("summary") or item_summary))
        key = (source, sig)
        bucket = actionable_buckets.get(key)
        if bucket is None:
            detail_raw = str(full_item.get("detail") or "")
            if len(detail_raw) > max_detail_chars:
                detail_raw = detail_raw[:max_detail_chars] + "\n... (truncated)"
            bucket = {
                "source": source,
                "signature": redact_text(sig),
                "reason": reason,
                "count": 0,
                "fatalCount": 0,
                "codes": [],
                "versions": Counter(),
                "platforms": Counter(),
                "sampleDetail": redact_text(detail_raw),
                "sampleNotes": [],
            }
            actionable_buckets[key] = bucket

        bucket["count"] += 1
        if full_item.get("fatal"):
            bucket["fatalCount"] += 1
        if code and len(bucket["codes"]) < 5:
            bucket["codes"].append(code)
        bucket["versions"][version] += 1
        bucket["platforms"][platform] += 1
        note = str(full_item.get("note") or "").strip()
        if note and len(bucket["sampleNotes"]) < 3:
            redacted_note = redact_text(note[:300])
            if redacted_note not in bucket["sampleNotes"]:
                bucket["sampleNotes"].append(redacted_note)

    actionable_groups = sorted(
        actionable_buckets.values(),
        key=lambda g: (g["fatalCount"] > 0, g["count"]),
        reverse=True,
    )[:max_groups]

    for group in actionable_groups:
        group["versions"] = dict(group["versions"])
        group["platforms"] = dict(group["platforms"])

    generated_at = dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")
    payload: dict[str, Any] = {
        "schemaVersion": "1.0",
        "generatedAt": generated_at,
        "windowDays": days,
        "telemetrySummary": {
            "total": summary.get("total", 0),
            "countsByStatus": summary.get("counts_by_status", {}),
            "countsByPlatform": summary.get("counts_by_platform", {}),
            "recentDaily": summary.get("recent_daily", []),
        },
        "triageGuidance": (
            "Focus bug-fix proposals on actionableGroups. "
            "externalNetworkNoise reflects client-side DNS / offline / campus-server "
            "unavailability (typically not app code bugs); only consider UX improvements "
            "such as offline detection, clearer campus-network hints, or suppressing "
            "one-click error prompts for UnknownHostException."
        ),
        "actionableCount": sum(g["count"] for g in actionable_groups),
        "actionableGroupCount": len(actionable_groups),
        "actionableGroups": actionable_groups,
        "externalNetworkNoise": {
            "total": noise_total,
            "byReason": dict(noise_by_reason),
            "byHost": dict(noise_by_host),
            "bySource": dict(noise_by_source),
            "byVersion": dict(noise_by_version),
            "sampleCodes": noise_sample_codes,
        },
    }

    annotations = {
        "app": "goke",
        "env": "prod",
        "source": "goke-telemetry",
        "actionableCount": str(payload["actionableCount"]),
        "externalNetworkNoiseCount": str(noise_total),
    }
    return payload, annotations


def build_context_body(
    payload: dict[str, Any],
    annotations: dict[str, str],
    *,
    data_source: str,
    expire_days: int,
) -> dict[str, Any]:
    expire_time = (
        (dt.datetime.now(dt.timezone.utc) + dt.timedelta(days=expire_days))
        .replace(microsecond=0)
        .isoformat()
        .replace("+00:00", "Z")
    )
    actionable_count = payload["actionableCount"]
    noise_count = payload["externalNetworkNoise"]["total"]
    description = (
        f"Rolling snapshot of open Goke client error reports (last {payload['windowDays']}d): "
        f"{actionable_count} actionable across {payload['actionableGroupCount']} groups, "
        f"{noise_count} external/campus-network reports aggregated separately."
    )
    body = {
        "dataSource": data_source,
        "description": description,
        "data": payload,
        "annotations": annotations,
        "expireTime": expire_time,
    }
    encoded_len = len(json.dumps(body, ensure_ascii=False).encode("utf-8"))
    if encoded_len > MAX_PAYLOAD_BYTES:
        raise ValueError(f"Payload size {encoded_len} bytes exceeds safety cap ({MAX_PAYLOAD_BYTES} bytes)")
    return body


def load_saved_context_id(state_file: Path, workspace_id: str) -> str | None:
    if not state_file.exists():
        return None
    try:
        data = json.loads(state_file.read_text(encoding="utf-8"))
        if data.get("workspaceId") == workspace_id and isinstance(data.get("contextId"), str):
            return data["contextId"].strip() or None
    except Exception:
        return None
    return None


def save_context_id(state_file: Path, workspace_id: str, context_id: str) -> None:
    state_file.parent.mkdir(parents=True, exist_ok=True)
    state_file.write_text(
        json.dumps(
            {
                "workspaceId": workspace_id,
                "contextId": context_id,
                "updatedAt": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z"),
            },
            indent=2,
        )
        + "\n",
        encoding="utf-8",
    )


def run_stitch(args: list[str]) -> tuple[int, str, str]:
    proc = subprocess.run(
        ["stitch", *args],
        capture_output=True,
        text=True,
        check=False,
    )
    return proc.returncode, proc.stdout, proc.stderr


def load_env_from_mcp_config(path: Path) -> None:
    if not path.exists():
        raise FileNotFoundError(f"MCP config not found: {path}")
    cfg = json.loads(path.read_text(encoding="utf-8"))
    servers = cfg.get("mcpServers") or {}
    entry = servers.get("errors") or servers.get("goke-errors") or {}
    for key, value in (entry.get("env") or {}).items():
        if isinstance(value, str) and value:
            os.environ.setdefault(key, value)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Sync redacted, classified Goke client error reports to Stitch Loop."
    )
    parser.add_argument(
        "--workspace",
        default=os.environ.get("STITCH_WORKSPACE") or DEFAULT_WORKSPACE_ID,
        help="Target Stitch Loop workspace ID.",
    )
    parser.add_argument("--data-source", default=DEFAULT_DATA_SOURCE)
    parser.add_argument("--days", type=int, default=30)
    parser.add_argument("--limit", type=int, default=100)
    parser.add_argument("--expire-days", type=int, default=14)
    parser.add_argument("--max-detail-chars", type=int, default=2500)
    parser.add_argument("--state-file", type=Path, default=DEFAULT_STATE_FILE)
    parser.add_argument(
        "--context-id",
        default="",
        help="Explicit Stitch context ID to update in place (overrides state file).",
    )
    parser.add_argument(
        "--skip-if-no-actionable",
        action="store_true",
        help="Do not push to Stitch when there are 0 actionable errors.",
    )
    parser.add_argument(
        "--mcp-config",
        type=Path,
        default=None,
        help="Optional local MCP config JSON to load GOKE_TELEMETRY_* env vars from.",
    )
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--print-payload", action="store_true")
    args = parser.parse_args(argv)

    if args.mcp_config is not None:
        load_env_from_mcp_config(args.mcp_config)

    backend = goke_errors.backend_from_env()
    payload, annotations = build_snapshot(
        backend,
        days=args.days,
        limit=args.limit,
        max_detail_chars=args.max_detail_chars,
    )

    if args.skip_if_no_actionable and payload["actionableCount"] == 0:
        print(
            json.dumps(
                {
                    "skipped": True,
                    "reason": "no_actionable_errors",
                    "externalNetworkNoiseTotal": payload["externalNetworkNoise"]["total"],
                },
                ensure_ascii=False,
            )
        )
        return 0

    body = build_context_body(
        payload,
        annotations,
        data_source=args.data_source,
        expire_days=args.expire_days,
    )

    if args.print_payload:
        print(json.dumps(body, ensure_ascii=False, indent=2))
        if not args.dry_run:
            return 0

    existing_id = args.context_id.strip() or load_saved_context_id(args.state_file, args.workspace)
    body_json = json.dumps(body, ensure_ascii=False)

    if existing_id:
        cmd = [
            "edit",
            "context",
            existing_id,
            "--workspace",
            args.workspace,
            "--json",
            body_json,
        ]
    else:
        cmd = [
            "create",
            "context",
            "--workspace",
            args.workspace,
            "--json",
            body_json,
        ]
    if args.dry_run:
        cmd.append("--dry-run")

    rc, out, err = run_stitch(cmd)
    if rc != 0 and existing_id and not args.context_id and not args.dry_run:
        # Saved context may have expired or been deleted; fall back to creating a fresh one.
        fallback_cmd = [
            "create",
            "context",
            "--workspace",
            args.workspace,
            "--json",
            body_json,
        ]
        rc, out, err = run_stitch(fallback_cmd)
        existing_id = None

    if rc != 0:
        sys.stderr.write(err or out or f"stitch command failed with exit code {rc}\n")
        return rc

    if not args.dry_run:
        try:
            resp = json.loads(out)
            new_id = (
                (resp.get("data") or {}).get("id")
                or resp.get("id")
                or existing_id
                or ""
            )
            if isinstance(new_id, str) and new_id:
                save_context_id(args.state_file, args.workspace, new_id)
        except Exception:
            pass

    print(out.strip())
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
