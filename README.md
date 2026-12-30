# Goke（工课）

半开源、本地优先的校园日程工具，将 **课表、日历、待办与取件提醒** 整合在一个轻量应用里。支持广东工业大学教务同步、局域网电脑端管理、本地/云端 MCP 接入外部 AI 助手，以及可选的自建多端同步服务。

## 界面预览

| 周课表 | 今日与取件 | 成绩与均绩 | 桌面小组件 |
| :---: | :---: | :---: | :---: |
| ![周课表](landing/assets/shot-timetable.webp) | ![今日与取件](landing/assets/shot-today.webp) | ![成绩与均绩](landing/assets/shot-grades.webp) | ![桌面小组件](landing/assets/shot-widgets.webp) |

## 功能概览

- **四核心视图**：底部导航常驻 **今日 · 课表 · 日历 · 待办**，Material 3 风格，支持多套植物主题、自定义主题色与 Android 12+ 动态取色。
- **广工教务同步**：统一认证登录导入学期课表、开学日期与考试安排，支持每周自动更新调停课，并可在本地只读查询各学期成绩与加权均绩（GPA）。
- **课表与编辑**：周视图支持长按拖动调整时段、拖拽边缘改时长、空白格框选新建，以及冲突课程叠放切换。
- **待办与日历**：支持自然语言快速录入、子任务、时间线分区整理、手势完成/改期与多选批量处理，待办可直接排入日历与课表。
- **取件与系统联动**：本地规则自动识别取件通知并加入顺路取件日程；提供 5 款桌面小组件（支持设置页预览与一键添加）、上课自动勿扰、系统日历双向同步与提醒自检。
- **电脑端管理 & MCP**：可在手机端开启局域网 Web 管理，用电脑浏览器大屏编辑课表与待办；提供 App 本地 MCP（含 QuickJS 脚本批量修改与撤销）与服务端云端 MCP 两种接入方式。
- **纯本地可用 & 可选同步**：不登录即纯本地 SQLite 存储，支持完整导入导出备份；如需多端同步与网页端访问，可部署自带的 Go 同步服务。

## 仓库结构

| 目录 | 说明 |
| --- | --- |
| `app/` | Android 客户端（Kotlin / Jetpack Compose，最低 Android 8.0 / API 26） |
| `core/` | 纯 Kotlin 核心领域逻辑 |
| `script/` | QuickJS 脚本沙箱（用于批量修改与预览） |
| `server/` | Go + SQLite 自建同步服务与内嵌 Web 端 |
| `landing/` | 静态零构建产品介绍页（已部署于 [goke.xeed.ink](https://goke.xeed.ink)） |
| `benchmark/` | 真机 Macrobenchmark 性能基准测试 |

## 构建与测试

```bash
./gradlew :app:assembleDebug        # 构建 Debug APK
./gradlew :core:test :script:test   # 运行核心模块单元测试
./gradlew :app:testDebugUnitTest    # 运行 App 单元测试（Robolectric）
./gradlew spotlessCheck             # Kotlin 代码格式检查（spotlessApply 可自动修复）
```

自建同步服务与网页端的部署、测试说明见 [server/README.md](server/README.md)。

## 发布与签名

版本号由 `v*` Git Tag 通过 `git describe` 自动派生（支持 `v0.0.1-beta.1` 等 SemVer 预发布标签）。推送 `v*` 标签会自动触发 Release 工作流（`.github/workflows/release.yml`），通过 `ADAPTERS_SSH_KEY`（只读 Deploy Key）从私有仓库拉取 `adapters/` 模块并构建正式签名 APK 后创建 GitHub Release（含 `-` 后缀的标签自动标记为 Pre-release）。

GitHub Actions 需在受保护的 GitHub Environments 中配置以下 Secrets（不再作为 Repository Secret 暴露；缺一不可，构建脚本不会回退 Debug 签名，缺失私有适配器时工作流也会直接中止）：

- **`adapters-ci` Environment Secret（仅 `release.yml` 的 `verify`、`adapters-verify.yml` 的 `verify-adapters`、`adapters-sync.yml` 的 `verify-sync` 与 `release-environment-audit.yml` 的 `audit-adapters-secret` 绑定；环境策略限制为仅允许 `main` 分支与 `v*` 标签，无人工审批与等待计时，规则定义见 `.github/environments/adapters-ci.json`）**：
  - `ADAPTERS_SSH_KEY`：私有 `adapters` 仓库只读 Deploy Key 私钥（与签名及 PostHog 凭据完全隔离）
- **`release` Environment Secrets（仅 `release.yml` 的 `build` 与 `publish` 绑定；环境策略限制为仅允许 `main` 分支与 `v*` 标签，规则定义见 `.github/environments/release.json`。因 GitHub Actions 每个 Job 只能绑定一个 Environment，`build` 所需的 `ADAPTERS_SSH_KEY` 也须同时配置在 `release` 环境中）**：

| Secret | 说明 |
| --- | --- |
| `ADAPTERS_SSH_KEY` | 私有 `adapters` 仓库只读 Deploy Key 私钥（供 `build` 检出 `adapters/`） |
| `SIGNING_KEYSTORE_BASE64` | Keystore 文件的 Base64 编码 |
| `SIGNING_KEYSTORE_PASSWORD` | Keystore 密码 |
| `SIGNING_KEY_ALIAS` | Key 别名 |
| `SIGNING_KEY_PASSWORD` | Key 密码 |
| `POSTHOG_PROJECT_TOKEN` | PostHog 项目 Token |
| `POSTHOG_CLI_PROJECT_ID` | PostHog CLI 项目 ID（mapping 上传） |
| `POSTHOG_CLI_API_KEY` | PostHog CLI API Key（mapping 上传） |

私有适配器校验工作流（`.github/workflows/adapters-verify.yml` 的 `verify-adapters`）与定期同步工作流（`.github/workflows/adapters-sync.yml` 的 `verify-sync`）不在 `pull_request` 上触发，`open-sync-pr` 不读取 `ADAPTERS_SSH_KEY` 并保持在 `adapters-ci` 之外。在 `xihale/goke` 上若缺失 `ADAPTERS_SSH_KEY` 将直接失败；Fork 仓库则自动跳过私有适配器步骤。修改 `.adapters-ref`、环境策略或适配/发布工作流后，可在本地运行：

```bash
python3 scripts/check_adapters_ref.py
python3 scripts/check_release_environment.py --validate-only
python3 -m unittest discover -s scripts -p "test_check_*.py" -v
```

维护者首次在 `xihale/goke` 上初始化或修复 GitHub Environments 时，执行以下一次性配置步骤：

1. 应用受保护环境策略（同步 `.github/environments/release.json` 与 `.github/environments/adapters-ci.json`）：可在 GitHub Actions 中触发 `Release Environment Audit` 工作流的 `workflow_dispatch` 并勾选 `apply=true`（或运行 `gh workflow run release-environment-audit.yml -f apply=true`，需配置具 `Environments: Read and write` 权限的 `RELEASE_ENVIRONMENT_ADMIN_TOKEN`），或在本地执行：
   ```bash
   GH_TOKEN=<maintainer-token> python3 scripts/check_release_environment.py --repo xihale/goke --apply
   ```
2. 在 GitHub 仓库 `Settings -> Environments -> adapters-ci` 中配置只读 Deploy Key `ADAPTERS_SSH_KEY`，并确认 `Settings -> Environments -> release` 中同样已配置 `ADAPTERS_SSH_KEY`（供 `release.yml` 的 `build` 使用）。
3. 确认 `Release Environment Audit` 工作流（含环境策略巡检 `audit-release-environment` 与不泄露密钥值的 `audit-adapters-secret` 存在性校验；或在本地运行 `python3 scripts/check_release_environment.py --repo xihale/goke`）通过，并在 `main` 上手动触发一次 `adapters-verify.yml` 验证通过。

本地构建 `./gradlew :app:assembleRelease` 时，可在仓库根目录放置未入库的 `keystore.properties`，或设置环境变量 `SIGNING_KEYSTORE_FILE`、`SIGNING_KEYSTORE_PASSWORD`、`SIGNING_KEY_ALIAS`、`SIGNING_KEY_PASSWORD`。

## 半开源说明与贡献边界

为防止第三方校园与硬件协议被恶意滥用，本项目采用**核心及界面开源 + 逆向协议适配器闭源**的半开源架构：

- **公开仓库包含**：全部 Android UI 页面与组件、桌面小组件、本地 SQLite 存储、课表/日历/待办/取件核心逻辑、QuickJS 脚本沙箱、Go 同步服务端、Web 端与所有适配器接口契约。
- **公开仓库不包含**：教务、体测、空教室、选课、智慧热水等逆向通信协议、抓包文档与真实网络/蓝牙实现（本地私有 `adapters/` 模块由构建脚本按需挂载）。
- **欢迎 UI 与本地功能贡献**：即使没有私有适配器源码，也可直接克隆本仓库执行 `./gradlew :app:assembleDebug` 与 `./gradlew :app:testDebugUnitTest` 编译、预览和参与 UI 及本地功能开发（仅校内/热水联机功能在半开源编译版本中不可用）。

## 开发文档

- [工程入口与规范](CLAUDE.md) · [代码模块索引](CODEMAP.md) · [视觉与组件规范](DESIGN.md)
- [架构说明](docs/architecture.md) · [测试与基准指南](docs/testing.md) · [功能规格索引](docs/specs/README.md)

## 许可证

本项目采用 [Goke Noncommercial Share-Alike License 2.0 (Goke-NC-SA-2.0)](LICENSE)（基于 PolyForm Noncommercial License 1.0.0 修订的非商业共享许可）：

- **仅限非商业用途**：适用于个人日常使用、学习研究及非营利场景；未经许可，不得将本软件及其衍生版本用于商业分发、付费服务、广告变现或商业托管等营利性用途。
- **衍生同协议共享（Share-Alike）**：基于本软件的修改、衍生版本或对外提供的网络服务，须继续沿用本协议并公开对应的源代码。
- 第三方依赖库各自保留其原有协议，详见 [依赖清单](docs/DEPENDENCIES.md)。
