# S016 本地 MCP：App 内置服务与工具/资源

## 背景与目标

App 内置了一个轻量无状态 Streamable HTTP MCP 服务，直接读写本地 `Repository` 并走可撤销变更集，供本机 / ADB 转发或局域网内的 AI Agent 查询与操作课表、日程、待办、回收站及只读校园信息。

## 行为

- **服务与网络（`app/goke/mcp/LocalMcpServer.kt`、`LocalMcpManager.kt`、`McpStore.kt`）**：
  - 基于原生 `ServerSocket` 实现 Streamable HTTP（`POST /mcp` 与 `/`、`GET /health`，`GET /mcp` 返回 `405`、`DELETE /mcp` 返回 `200`），默认端口 `17530`（可配置 `1024–65535`）。
  - 默认仅绑定 `127.0.0.1`，可在「设置 → 本地 MCP」按需开启局域网监听（`0.0.0.0`），并支持空闲自动关闭（默认 10 分钟）。
  - 全程强制 `Authorization: Bearer <token>` 鉴权，令牌经 Android Keystore 加密存于 `SecretStore`。
- **工具（35 个，`LocalMcpTools.kt`）**：
  - **清单**：`list_lists`、`create_list`、`update_list`、`delete_list`
  - **待办**：`get_task`、`search_tasks`（支持状态/来源/清单/优先级/标签/课程/父任务/截止/逾期/日期范围）、`create_task`、`update_task`、`complete_task`、`delete_task`、`batch_tasks`、`quick_add_task`（支持 `dryRun`）
  - **日程与空闲段**：`get_agenda`、`list_events`、`save_event`、`delete_event`、`find_free_slots`
  - **课表与调停课**：`list_courses`、`save_course`、`delete_course`、`save_course_exception`、`delete_course_exception`
  - **快递、考试与工时**：`list_parcels`、`list_exams`、`get_work_study_summary`
  - **回收站与历史**：`list_trash`、`restore_trash`、`list_changes`、`undo_change`、`redo_change`
  - **校园只读与刷新**：`get_grades`、`list_notices`、`get_campus_status`、`refresh_campus_data`（仅允许只读刷新，禁止选课/提交/开关阀）、`query_free_classrooms`
- **MCP 资源（5 个，`resources/list` 与 `resources/read`）**：
  - `goke://agenda/today`、`goke://agenda/week`、`goke://tasks/open`、`goke://courses/current`、`goke://campus/status`
- **变更集与撤销**：所有写操作统一经 `Repository.commit` 写入 SQLite 与 `oplog`，与 UI 操作共享同一套撤销/重做链与冲突保护。

## 验收与测试

- `:app`：`LocalMcpServerTest`（鉴权校验、MCP 握手、`tools/list`、`resources/list` / `resources/read`、CRUD、批量操作、快速添加、回收站、撤销/重做、空闲时间段、校园数据与降级）。
