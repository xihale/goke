# S017 报错与行为分析迁至 PostHog Cloud，并移除 store 渠道

状态：已批准（待实施）

## 背景与目标

当前三套自研机制（Android）：

- **报错**：`ErrorReporter` 本地 20 条环形记录 + 未捕获异常/协程捕获 + 40 条面包屑；无 ANR、无自动上传、无符号化（release 开 R8，`mapping.txt` 只作为 GitHub release artifact 留存，服务端不还原）。
- **一键报障**：`TelemetryClient.uploadErrorReport` → 自建 `goke-telemetry`（`scripts/server/telemetry`，Go 单二进制）→ 返回 `GK-XXXX-XXXX`，靠 `scripts/mcp/goke-errors` 排查。
- **DAU**：`TelemetryClient.maybePingDaily` → `/api/v1/ping`，字段仅 `platform/channel/version/os`，无设备标识 → 只能算每日活跃设备数，无法算留存、漏斗、功能使用。
- **渠道**：`direct` / `store` 双 flavor，`BuildConfig.STORE_BUILD` 贯穿 ~10 个文件，store 渠道剥离短信/自安装/蓝牙/定位权限与 `:adapters`，并独有首启 `PrivacyConsentDialog`（`privacyAccepted`）、`verifyStoreCompliance` 校验。

目标：Android 端用 PostHog Cloud 统一替换报错收集、一键报障、DAU/行为统计；删除 store 渠道全部适配；同步改隐私政策与文案。

非目标：iOS 接入（独立仓库 `../goke-ios` 暂不动）；session replay；A/B 实验与 feature flags；ANR 专项；下线旧服务端（iOS 与旧版 Android 仍在用）。

## 已定（用户）

- 接受第三方 SaaS。
- 删除 store 渠道相关适配。
- 可以修改隐私政策。
- 优先 Android；iOS 暂不接入。

## 我的决定（可推翻）

1. **单供应商 PostHog Cloud，EU 区域**（`https://eu.i.posthog.com` / `https://eu.posthog.com`）。覆盖 analytics + error tracking + 反馈；不引入 Sentry。理由：一个 SDK、一套隐私披露；工程无 JNI/NDK（`proguard-rules.pro` 明示无反射无 JNI），PostHog Android 4.x 的 `autoCapture`（包 `UncaughtExceptionHandler`）+ R8 mapping 上传 + `addExceptionStep` 面包屑足够。PostHog 文档未提供 ANR 自动采集，作为已知缺口，后续真有需要再加 Sentry。
2. **删除全部 flavor**，不保留 `direct` 名：变体统一为 `debug` / `release`，`:adapters` 改 `implementation`（存在时挂载）。同步改 CI 路径与文档（`app/build/outputs/apk/release/app-release.apk`、`app/build/outputs/mapping/release/mapping.txt`）。
3. **v1 关闭 session replay**（`sessionReplay = false`）。Compose 界面在 4.x 以截图录制，`maskAllTextInputs` 默认只遮输入框，课表/待办文本会被拍进去；先不开，后续要开需先确认遮罩方案与抽样。
4. **一键报障改为两件事**：异常自动上报（无需点击）；保留一个轻量「反馈问题」入口（关于/设置页对话框，备注 ≤500 字，脱敏后发 `user_feedback` 事件），提交成功后显示**匿名短码**（PostHog `distinct_id` 前/后 8 位，可点击复制），方便在群里/Issue 中对照排查。删除 `GK-XXXX-XXXX` 服务端回执码、本地异常记录 UI、错误弹窗、`ErrorLogListDialog`。
5. **旧服务端与 MCP 保留**：`scripts/server/telemetry`、`scripts/mcp/goke-errors`、`ci.yml` 里的 MCP 单测保留，服务 iOS 与未升级的旧 Android；Android 新版本不再调用。待 iOS 迁移后再另行下线。
6. **同意门控（含老用户重授）**：使用版本化门控（如 `telemetryNoticeVersion`，初始为新版版本）。未达到当前版本之前**不调用 `PostHogAndroid.setup`（零网络）**，老用户（仅看过旧版 `telemetryNoticeSeen = true`）升级后**必须重新披露并重新允许**后才初始化；提示选「关闭统计」则不初始化；设置开关关闭 → `PostHog.optOut()`，重新开启 → 初始化/`optIn()`。删除 store 专属 `privacyAccepted` 与 `PrivacyConsentDialog`。
7. **匿名与降噪**：`personProfiles = PersonProfiles.NEVER`，不调用 `identify`；只发白名单事件与属性（下表），不含课表、待办、成绩、学号、校园账号等任何用户内容；`beforeSend` 过滤预期内网络失败、**用户输入/凭据类错误（密码错、验证码错、会话过期等）**以及 `CancellationException`/系统进程死亡，并复用现有脱敏正则。
8. **反馈用自定义事件** `user_feedback`，不开 PostHog Surveys（少一个后台配置依赖）。
9. **关闭 IP/GeoIP 富化**：PostHog 项目设置关闭 IP 采集与 GeoIP，并在 `beforeSend` 给事件加 `$geoip_disable = true` 兜底；隐私政策保持「不采集/不落盘 IP、不按 IP 推断位置」。若以后要国家维度 DAU，再单独评估并改隐私文本。
10. **关闭深链自动采集**：`captureDeepLinks = false`（SDK 默认 true），本应用深链带 `code`/`url` 查询参数，命中「禁止发送 URL 查询参数」。
11. **构建隔离**：`POSTHOG_PROJECT_TOKEN` 默认空串（本地 `debug` 构建不带 token，Telemetry 禁用）；`debug` 与 `release` 均支持通过环境变量显式覆盖以便联调。`release` CI 注入 `POSTHOG_PROJECT_TOKEN`，缺 token 或 mapping 上传凭据时**硬失败**（与签名缺失一致），不静默出包。

## 实施清单

### A. 移除 store 渠道

- `app/build.gradle.kts`
  - 删除 `flavorDimensions` / `productFlavors` 与 `STORE_BUILD` buildConfigField；删除 `verifyStoreCompliance` 任务及 `assembleStoreRelease` / `bundleStoreRelease` 的 `dependsOn`。
  - `directImplementation` → `implementation`（`:adapters` 存在时）。
- 删除 `app/src/store/AndroidManifest.xml`、`app/src/store/res/values/strings.xml`。
- 删除所有 `BuildConfig.STORE_BUILD` 分支（改为无条件执行原 direct 行为）：
  - `GokeApp.kt`：`networkAllowed` 三处 → 恒 true；保留 `telemetryNoticeSeen` 后才自动检查更新的逻辑。
  - `GokeRoot.kt`：`pendingUpdate` 条件、`DeepLink.ShareImport` 守卫、`needsPrivacyConsent` / `PrivacyConsentDialog`、`Route.TimetableShare` 与 `Route.ShareImport` 守卫。
  - `DataScreens.kt`、`ManageScreens.kt`、`SettingsScreens.kt`、`ShowSmsScreen.kt`、`TimetableScreen.kt` 的 `!BuildConfig.STORE_BUILD` 守卫（原 direct 才有的分享导入、短信取件码、应用内更新、课表分享等入口变为常显）。
- `Settings.kt`：删除 `privacyAccepted`（默认值、读取、写入）；保留 `telemetryEnabled`，将 `telemetryNoticeSeen` 升级为 `telemetryNoticeVersion`（或新增版本字段并迁移旧值视为未确认）。
- `res/values/strings.xml`：删除 `privacy_dialog_*`；清理随之未使用的文案（`python3 scripts/check_strings.py --unused` 校验）。
- `app/src/test/.../PrivacyAndTelemetryConsentTest.kt`：删掉 store 隐私弹窗相关用例，保留/改写首次统计提示用例。
- CI：`.github/workflows/ci.yml` 去掉 `:app:testStoreDebugUnitTest`、`:app:verifyStoreCompliance`、`:app:assembleStoreDebug` 与 storeRelease manifest 清单打印；`release.yml` 去掉 `testStoreDebugUnitTest` / `verifyStoreCompliance` / manifest 打印，`assembleDirectRelease` → `assembleRelease`，APK 与 mapping 路径更新。
- 文档：`CLAUDE.md`（即 `AGENTS.md`）、`CODEMAP.md`、`docs/testing.md`、`README.md`、`docs/architecture.md` 中 flavor/store 描述与命令。

### B. PostHog 接入（Android）

- 依赖：`gradle/libs.versions.toml` 固定 `com.posthog:posthog-android` 4.x 具体版本；`app/build.gradle.kts` 应用 `com.posthog.android` Gradle 插件（≥1.10.0，上传 R8 mapping）；`docs/DEPENDENCIES.md` 登记（MIT，说明为何选 SaaS 而非自建）。
- 构建配置：
  - `buildConfigField("String", "POSTHOG_PROJECT_TOKEN", ...)` 取环境变量，缺省空串；空串 → Telemetry 整体禁用（本地/贡献者构建不发数据）。
  - `POSTHOG_HOST = "https://eu.i.posthog.com"`；本地 `debug` 构建默认空串，允许显式环境变量覆盖。
  - release CI：`POSTHOG_PROJECT_TOKEN` 注入构建；缺 token 或 mapping 上传凭据直接失败；mapping 上传用 `PostHog/setup-hog`（`id-token: write` + `hog ci setup --scope error_tracking:write`，或 `HOG_PERSONAL_API_KEY` + `HOG_PROJECT_ID` + `HOG_HOST=https://eu.posthog.com` secrets）；保留 GitHub release 的 mapping artifact 上传。
- 新增 `app/src/main/java/app/goke/data/Telemetry.kt`（名字实施时可调）：
  - `init(context)`：仅在 `telemetryNoticeSeen && telemetryEnabled` 且 token 非空时调用 `PostHogAndroid.setup`；`PostHogAndroidConfig` 配置：`captureApplicationLifecycleEvents = true`、`captureScreenViews = false`（单 Activity Compose，改手动 `screen`）、`captureDeepLinks = false`、`sessionReplay = false`、`surveys = false`、`personProfiles = PersonProfiles.NEVER`、`preloadFeatureFlags = false`、`errorTrackingConfig.autoCapture = true`、`captureNativeCrashes = false`、`debug = BuildConfig.DEBUG`、`addBeforeSend(...)`（含 `$geoip_disable = true`）。
  - `setEnabled(enabled)`：关闭 `PostHog.optOut()`，开启按需初始化 + `PostHog.optIn()`。
  - `screen(key)`、`capture(event, props)`、`captureException(t)`、`exceptionStep(msg)`、`feedback(note)`。
  - 内部持有可注入的 sink 接口，便于 JVM 单测验证门控与过滤，不触碰真实网络。
- 新增 `app/src/main/java/app/goke/data/TelemetryFilters.kt`：从 `ErrorReporter` 迁出 `isExpectedNetworkFailure`、`transientNetworkReason`、`sanitizeSensitiveText`（Bearer/Cookie/Token/密码 正则）及 `CancellationException`/系统进程死亡过滤；`beforeSend` 里：命中预期内网络失败 → 返回 null 丢弃；字符串属性过脱敏正则并限长。
- 删除：`ErrorReporter.kt`、`ErrorReportDialog.kt`、`TelemetryClient.kt`（含 `ErrorUploadResult`）、`ErrorReporterTest`、`TelemetryClientTest`；`GokeApp.errors`、`telemetry` 字段；`GokeRoot` 的错误弹窗与 `app.errors.pendingModal`；`SettingsScreens` 的「诊断与统计」异常记录区与 `ErrorLogListDialog`；`WidgetOverlayActivity` 的错误弹窗。
- 替换调用点（7 处）：`GokeApp.recordCampusError` / 面包屑、`Nav.kt`（ActionCommit / ActionUndo）、`WidgetOverlayActivity`、`SystemCalendarSync`、`LanWebManager`、`TimetableShareManager` 里的 `errors.record` / `breadcrumb` → `Telemetry.captureException` / `Telemetry.exceptionStep`；协程 `CoroutineExceptionHandler` 走 `Telemetry.captureException`。
- 页面追踪：在导航路由/顶层 Tab 变化处调用 `Telemetry.screen(routeKey)`，`routeKey` 用白名单常量（`timetable`、`todo`、`settings`、`about` 等），不带参数。
- 反馈入口：`AboutScreen`（或设置页）新增「反馈问题」行 → 复用现有 `MintBottomSheet`/弹窗组件，输入备注 ≤500 字，提交调用 `Telemetry.feedback(note)`（内部 `capture("user_feedback", mapOf("note" to sanitized))`）并返回匿名短码（`distinct_id` 截取 8 位）供复制排查；统计关闭时提示先开启匿名统计。
- 文案：`telemetry_notice_*`、`telemetry_switch_*` 改写为披露 PostHog、匿名安装 ID、崩溃堆栈、EU 区域、可随时关闭；`settings_search_kw_*` 更新；删除 `error_log_*`。
- 测试：`TelemetryFiltersTest`（预期网络失败判定、脱敏、CancellationException 过滤）；`TelemetryConsentTest`（未看提示不初始化/不发送；关闭开关触发 optOut；重新开启恢复）。

### C. 隐私政策

- `landing/privacy.html`：
  - 开头与「零商业 SDK」pillar 改写：明确使用 PostHog（PostHog Inc.，EU 区域）作为第三方数据处理者；不再声称「无第三方商业统计 SDK」。
  - 「一、收集范围」：替换「每日匿名活跃统计」「主动一键匿名错误上报」两条，列出：匿名安装 UUID（PostHog `distinct_id`）、事件名与页面名、应用版本（仅平台与版本）、系统版本、设备型号、崩溃堆栈（R8 还原后）、用户主动提交的反馈备注；不含课表/待办/成绩/学号/账号内容，不采集广告 ID、不采集 IP、不做 GeoIP 定位，未开启 session replay。
  - 删除 store 渠道专属段落（「Android 应用商店版…点击同意前不联网」等）；保留「提示前不初始化 SDK、可随时关闭」的表述。
  - 存储与删除：写明数据在 PostHog EU 区域、免费计划 1 年保留（以实际项目设置为准）、关闭开关即停止上报。
  - 更新生效/最近更新日期。
- `landing/index.html` 若有相关表述同步检查；`landing/altstore.json` 属 iOS，不动。

### D. 保留不动

- `scripts/server/telemetry`、`scripts/mcp/goke-errors` 及其测试与 CI 步骤（服务 iOS / 旧 Android）。
- `../goke-ios` 仓库。
- `landing/altstore.json` 与 iOS 发布脚本。

## 事件与属性白名单

| 事件 | 触发 | 属性（仅白名单） |
|---|---|---|
| `$pageview`/`screen`（手动 `screen(key)`） | 顶层 Tab / 路由切换 | `$screen_name` = routeKey |
| 应用生命周期（SDK 自动） | 前后台 | 版本、OS（SDK 自动附带） |
| `user_feedback` | 用户提交反馈 | `note`（脱敏、≤500 字） |
| 功能事件（实施时从现有埋点点位挑选，数量控制在 ~10 个） | 如导入完成、待办创建、教务同步、取件码捕获、小组件配置、LAN Web 打开、分享导出、日历同步、本地 MCP 开启 | 仅计数/枚举/布尔，无文本内容 |
| `$exception`（SDK 自动 + `captureException`） | 未捕获异常 / 协程 / 显式捕获 | 堆栈（脱敏）、`$exception_steps`、版本、OS、设备型号 |

禁止发送：任何课表/待办/成绩/考试/快递/学号/姓名/校园账号文本、URL 查询参数、备注原文以外内容、剪贴板、广告 ID。

## 验收

1. 本地 debug 构建（无 `POSTHOG_PROJECT_TOKEN`）：启动、触发异常、点反馈均无 PostHog 网络请求、无崩溃。
2. 配置 token 后：首次提示前零请求；点「保持开启」后 PostHog EU 项目收到 `Application Opened` 与 `screen` 事件；关闭开关后不再有新事件；重新开启恢复。
3. 测试崩溃：配置 token 的构建均上报；release 的 mapping 由 Gradle 插件上传后堆栈可还原；预期内网络失败（DNS/无路由/超时）不产生 `$exception`；事件无 `$geoip_*`/`$ip` 属性、无深链查询参数。
4. 协程异常、`Nav` 提交异常、`WidgetOverlay` 异常均出现在 PostHog Error Tracking，带 `$exception_steps`。
5. 仓库内无 `STORE_BUILD`、`verifyStoreCompliance`、`store` flavor、`privacyAccepted`、`PrivacyConsentDialog` 残留（`grep` 验证）；`app/src/store` 已删除。
6. `./gradlew spotlessCheck :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 通过；`python3 scripts/check_strings.py --unused` 无缺失/无用；`python3 scripts/check_ui_rules.py` 通过；CI 两个 workflow 跑通；release 产出 `app-release.apk` 并上传 mapping artifact。
7. `landing/privacy.html` 与文案中不再出现「无第三方统计 SDK」等旧承诺，新增 PostHog 披露；`python3 -m json.tool landing/altstore.json`、`node --check landing/app.js` 通过。

## 风险与后续

- PostHog Cloud 无 ANR 自动采集；若 ANR 成为主要问题再评估 Sentry Cloud（只需新增 SDK，不影响 PostHog 分析）。
- 数据出境（PIPL）：EU 区域 + 首次提示明示第三方处理者与境外接收方；校园用户不发送任何内容数据。
- 大陆网络：开发机实测 `eu.i.posthog.com` 可达（~1.9s）；校园网未验证；SDK 离线队列 + 重试，不可达时静默降级，不影响 App 功能。
- 免费额度：1M events/月、100k exceptions/月、1 年数据保留（以 PostHog 当前定价页为准）；超限前在项目里设用量告警。
- `hog` CLI / OIDC 需在 CI 一次性配置（`hog ci setup` 需管理员批准）；备选个人 API key secret。
- 删除 flavor 后变体名变化，CI、release 路径、文档需一次性全量改到位（不做兼容层）。
- `telemetryNoticeVersion`：已定，老用户升级后需重新披露并重新允许（同意前不初始化 PostHog）。
