# Goke Error Triage MCP Server (`goke-errors`)

Zero-dependency Python 3 stdlib MCP server (stdio JSON-RPC 2.0) for querying, inspecting, and updating Goke client error reports stored by `goke-telemetry`.

## Architecture

- **Primary transport (HTTP Admin API)**: Connects to `goke-telemetry` over HTTPS (`https://goke.xeed.ink/api/v1/admin/errors/*`) using `Authorization: Bearer $GOKE_TELEMETRY_ADMIN_TOKEN`.
- **Fallback transport (SSH CLI)**: When `GOKE_TELEMETRY_ADMIN_TOKEN` is unset (or `GOKE_TELEMETRY_TRANSPORT=ssh`), runs `goke-telemetry <list|show|status|summary> -json` on `GOKE_TELEMETRY_SSH_HOST` via `ssh -o BatchMode=yes`.
- **Storage compatibility**: Lifecycle metadata (`status`, `resolution`, `fixed_version`, `commit_sha`, `updated_at`, `duplicate_of`) is stored atomically in `/var/lib/goke-telemetry/errors/GK-XXXX-XXXX.json`. Legacy records without `status` default to `open`, and `deployd` (`deploy.xeed.ink`) continues reading the same JSON files without breaking.

## Tools

| Tool | Purpose |
|---|---|
| `list_error_reports` | List compact error summaries (defaults to `status="open"`), filterable by `status`, `source`, `version`, `platform`, `q`, `limit`, plus overall `counts_by_status`. |
| `get_error_report` | Fetch full details for a single code (`GK-XXXX-XXXX`), including stacktrace/breadcrumbs (`detail`), client metadata, and lifecycle status. |
| `update_error_status` | Update a single report's `status` (`open`, `investigating`, `fixed`, `ignored`, `duplicate`), `resolution`, `fixed_version`, `commit_sha`, and/or `duplicate_of`. |
| `batch_update_error_status` | Update multiple error codes in one request (e.g. marking all reports for a fixed root cause as `fixed` or `duplicate`). |
| `get_error_summary` | Return aggregated counts by `status`, `source`, `version`, `platform`, and recent daily trend (`days`, default 14). |

## Environment Variables

Do **not** commit tokens or host secrets into the repository. Configure via environment variables in your local MCP client config:

| Variable | Default | Description |
|---|---|---|
| `GOKE_TELEMETRY_URL` | `https://goke.xeed.ink` | Base URL for `goke-telemetry` HTTP mode. |
| `GOKE_TELEMETRY_ADMIN_TOKEN` | _(unset)_ | Bearer token for `/api/v1/admin/*` (enables HTTP mode). |
| `GOKE_TELEMETRY_TIMEOUT` | `15` | Request/command timeout in seconds. |
| `GOKE_TELEMETRY_TRANSPORT` | _(auto)_ | Optional override: `http` or `ssh`. |
| `GOKE_TELEMETRY_SSH_HOST` | _(unset)_ | SSH host alias (e.g. `gx`) for SSH fallback mode. |
| `GOKE_TELEMETRY_SSH_BIN` | `/usr/local/bin/goke-telemetry` | Remote `goke-telemetry` binary path in SSH mode. |
| `GOKE_TELEMETRY_REMOTE_DATA` | `/var/lib/goke-telemetry` | Remote telemetry data dir in SSH mode. |

## MCP Client Registration

Replace `/ABS/PATH/TO/mintcal` with your local repository path.

### Antigravity (`~/.gemini/antigravity/mcp_config.json`)

```json
{
  "mcpServers": {
    "goke-errors": {
      "command": "python3",
      "args": ["/ABS/PATH/TO/mintcal/scripts/mcp/goke-errors/server.py"],
      "env": {
        "GOKE_TELEMETRY_URL": "https://goke.xeed.ink",
        "GOKE_TELEMETRY_ADMIN_TOKEN": "YOUR_ADMIN_TOKEN"
      }
    }
  }
}
```

SSH fallback variant (no token needed if key-based `ssh gx` works):

```json
{
  "mcpServers": {
    "goke-errors": {
      "command": "python3",
      "args": ["/ABS/PATH/TO/mintcal/scripts/mcp/goke-errors/server.py"],
      "env": {
        "GOKE_TELEMETRY_SSH_HOST": "gx"
      }
    }
  }
}
```

### Claude Code / Claude Desktop

```bash
claude mcp add goke-errors \
  -e GOKE_TELEMETRY_URL=https://goke.xeed.ink \
  -e GOKE_TELEMETRY_ADMIN_TOKEN=YOUR_ADMIN_TOKEN \
  -- python3 /ABS/PATH/TO/mintcal/scripts/mcp/goke-errors/server.py
```

Or add the same `mcpServers.goke-errors` block above to `claude_desktop_config.json`.

### Cursor (`.cursor/mcp.json`)

Use the same `mcpServers.goke-errors` JSON block in `.cursor/mcp.json` (keep tokens in `~/.cursor/mcp.json` rather than committing them to the repo).

## Pairing with Periodic `/automation` Triage

Once `goke-errors` is registered, you can schedule a recurring daily triage automation (via `/automation` in Antigravity) with a prompt like:

> Every morning at 09:00, call `get_error_summary(days=7)` and `list_error_reports(status="open", limit=50)` via the `goke-errors` MCP server.
> - If there are no open errors, stop quietly.
> - For each open error, inspect full details with `get_error_report(code=...)`, group duplicates by root cause, and check `git log` to see if any report is already fixed on `main`.
> - For errors already fixed on `main`, call `batch_update_error_status` with `status="fixed"`, `fixed_version`, `commit_sha`, and a concise `resolution`.
> - For remaining unfixed open errors, summarize the grouped root causes, affected versions/platforms, and suspected source files for follow-up.

## Upgrading `goke-telemetry` on `gx`

After updating `scripts/server/telemetry/`, rebuild and deploy the static binary:

```bash
cd scripts/server/telemetry
CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -trimpath -ldflags="-s -w" -o goke-telemetry .
scp goke-telemetry gx:/tmp/goke-telemetry
ssh gx 'sudo install -m 0755 /tmp/goke-telemetry /usr/local/bin/goke-telemetry && rm -f /tmp/goke-telemetry && sudo systemctl restart goke-telemetry'
```

## Running Tests

```bash
python3 -m unittest discover -s scripts/mcp/goke-errors -v
```
