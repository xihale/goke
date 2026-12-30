# CLAUDE.md — Goke（工课）工程入口

> 本文件（`AGENTS.md` 软链指向此处）仅保留事实来源索引、跨端技术栈、简约工程红线与高频命令。设计规范、架构细节与测试指南已拆至对应文档。

## 1. 事实来源与文档导航

冲突时优先级：**实际代码 > `DESIGN.md` > `CODEMAP.md` > `docs/*`**。

- **代码地图与模块索引**：[CODEMAP.md](CODEMAP.md)（Android/iOS/私仓/Web 模块、入口路由、大文件清单与命令速查）
- **设计系统与 UI 约束**：[DESIGN.md](DESIGN.md)（薄荷 Token 真源、双端原生简约哲学、组件库索引与改设计检查清单）
- **工程结构与导航路由**：[docs/architecture.md](docs/architecture.md)（模块划分、目录树、状态流、屏幕 ↔ 文件映射）
- **构建、测试与 Benchmark**：[docs/testing.md](docs/testing.md)（JVM/Robolectric 截图、Spotless、SwiftPM、Macrobenchmark）
- **依赖与选型记录**：[docs/DEPENDENCIES.md](docs/DEPENDENCIES.md)（Android 版本以 [gradle/libs.versions.toml](gradle/libs.versions.toml) 为准）
- **需求与决策背景**：[docs/specs/README.md](docs/specs/README.md)、`docs/adr/*`

## 2. 跨端技术栈速查

| 层 | 选型与约束 | 位置 |
|---|---|---|
| Android UI | Jetpack Compose + Material 3 Expressive + `material-kolor`；`compileSdk=37`/`minSdk=26`/`targetSdk=36`；6 个 `RemoteViews` 小组件 | `app/src/main/java/app/goke/ui/`、`widget/` |
| iOS 客户端 | 已独立迁移至独立仓库 [xihale/goke-ios](https://github.com/xihale/goke-ios)（保留完整历史；官网 `landing/altstore.json` 与下载入口仍保持兼容） | `../goke-ios` |
| 共享核心与私仓适配 | Android `:core`（纯 Kotlin JVM）；可选私仓 `:adapters` 通过 `CampusContracts` 隔离 | `core/`、`adapters/` |
| Web / LAN Web | Android 内嵌 `LanWebServer.kt`（`:17531`）+ 零构建静态官网 `landing/`（含 `altstore.json` 兼容） | `app/src/main/java/app/goke/lanweb/`、`landing/` |
| 构建、测试与 CI | Gradle KTS + Spotless/ktlint + JUnit 5/Robolectric/Macrobenchmark；Python 校验脚本；GitHub Actions（`ci.yml`/`release.yml`） | `build.gradle.kts`、`scripts/`、`.github/workflows/` |

## 3. 核心工程红线（以简约为主）

1. **简约设计与原生优先（遵循 [DESIGN.md](DESIGN.md)）**：
   - 坚持「以简约为主、一屏一事、无冗余装饰」，默认自动读取系统动态取色（不可用时回退默认蓝色 `#2B6CB0` / `#8FB8EE`）与 8 套植物系课程色板；普通点击**不振动**，触觉仅用于长按/拖拽/滑动提交。
   - **Android**：业务代码严禁硬编码 `Color(0xFF…)` 与裸 `.clickable`，可点区域统一用 `mintClickable` / `mintPressable`；遵循 Ponytail 原则，二级页骨架优先用 `MintScreen`，底部抽屉优先用 `MintBottomSheet`（确需自定义须在 KDoc 与 `docs/architecture.md` 说明）。
   - **iOS**：坚持原生 SwiftUI（`GokeTheme.native`、`NativeKit`、系统 `TabView`/`List`/`Form`/工具栏 `+`），不强搬 Android 纸感画布、主题色盘或 Material FAB。
   - 修改默认回退色或课程 Token 须同步 Android `Theme.kt`、小组件 `values{,-night}/colors.xml`、iOS `GokeTheme.swift`（含 `AccentColor.colorset`）、`app/src/main/assets/lanweb/app/styles.css` 及 `landing/styles.css`。
2. **双端无 ViewModel & 统一 `ChangeSet` 提交链**：
   - Android 经 `LocalApp` / `LocalActions` / `LocalNav` 下传状态，UI 写操作统一走 `Actions.commit(ChangeSet)`（后台/小组件等待 `repo.ready` 后调 `repo.commit`）；iOS 经 `@MainActor @Observable`（`.environment`）下传，写操作统一走 `ActionDispatcher.commit(_:)` -> `RepositoryActor`。严禁绕过提交链或污染撤销历史。
   - **导航路由穷尽分发，拒绝重型封装**：Android 二级页统一定义在 `Route` sealed interface 并经 `GokeRoot.RouteStackHost` 穷尽分发，禁用 `NavHost` / `ModalHost` 或旁路根级 `BackHandler`；子页 `BackHandler` 仅用于页内瞬态（抽屉/筛选/放弃确认），须带 `enabled = <条件>` 且绝不允许无放弃路径的死锁。iOS 统一经 `AppRouter`（`GokeRoute` / `GokeSheet` + 每 Tab 独立 `NavigationPath`）分发。
3. **文案与资源规范**：
   - **Android**：所有用户可见文案外置 `app/src/main/res/values/strings.xml`，禁止在 Kotlin 中写死中文，改完必须运行 `python3 scripts/check_strings.py` 校验。
   - **iOS**：现行用户可见文案直接内联简体中文（无 `.strings` / `.xcstrings`）。
   - 新增第三方库或矢量资产许可证须登记到 [docs/DEPENDENCIES.md](docs/DEPENDENCIES.md)。
4. **安全、私仓隔离与 Web 零外链**：
   - 敏感凭据（Token/密码/Cookie）仅存系统安全存储（Android `SecretStore` Keystore AES-256-GCM / iOS `KeychainStore`），非敏感配置存 `SettingsStore` / `AppSettingsStore`。
   - 逆向校园协议实现仅放私仓 `adapters/`，公仓只保留 `CampusContracts` 契约与 `UnavailableCampusAdapters` 降级回退；发版工作流通过根目录 `.adapters-ref`（40 位小写十六进制 SHA）锁定 `xihale/goke-adapters` 提交。
   - `landing/` 与 Android `lanweb/` 坚持零构建、零 CDN、零外链字体/图片；LAN Web 严格遵守 CSP（`script-src 'self'; style-src 'self'`，禁止内联样式与字符串拼 HTML）。
5. **发版与 CI 门禁**：
   - **PR 与 `main` CI 门禁**：`.github/workflows/ci.yml` 在针对 `main` 的 `pull_request` 和 `main` 分支 `push` 时自动运行，由 `changes` 按改动范围分别输出 `static_checks`、`android`、`landing` 与 `python` 四个作用域并分发任务：`static_checks` 触发 `static-checks`（`.adapters-ref`、文案与 UI 规则校验及 Python 脚本单测，覆盖 `app/*`、`core/*`、`benchmark/*`、`.adapters-ref`、`scripts/*`、`.github/rulesets/*`、`.github/environments/*`、`.github/workflows/*` 及未归类路径）；`android` 触发 `android-ci`（单暖守护进程以 `--continue` 执行 `spotlessCheck`、`:core:test`、`:app:testDebugUnitTest`、`:app:lintDebug`、`:app:assembleDebug`、`:benchmark:compileBenchmarkKotlin`，排除 `scripts/*`、`.github/rulesets/*`、`.github/environments/*`、`.github/dependabot.yml` 与非 `ci.yml` 工作流等非 Android 工具与治理文件，同时对 `.github/workflows/ci.yml` 及未归类路径保持 fail-safe 回退）；`landing` / `python` 分别触发 `landing-check` / `python-lint`，并由始终运行的 `ci-status` 汇总结果作为 `main` 分支合入必需状态检查（规则集定义见 `.github/rulesets/main.json`，每日由 `.github/workflows/branch-protection-audit.yml` 巡检防漂移）。
   - **私有适配器 CI 与 `adapters-ci` / `release` 环境**：`.github/workflows/adapters-verify.yml`（`verify-adapters`）、`.github/workflows/adapters-sync.yml`（`verify-sync`）、`.github/workflows/release.yml`（`verify`）与 `.github/workflows/release-environment-audit.yml`（`audit-adapters-secret`）均绑定在仅允许 `main` 分支与 `v*` 标签部署的 `adapters-ci` GitHub Environment 中（策略见 `.github/environments/adapters-ci.json`；绝不绑定 `release`，也不在 `pull_request` 上触发），仅存放只读 `ADAPTERS_SSH_KEY` 以与发布签名密钥及 PostHog 凭据隔离；`open-sync-pr`、`apply-release-environment` 与 `audit-release-environment` 不读取 `ADAPTERS_SSH_KEY`，保持在 `adapters-ci` 之外。`ADAPTERS_SSH_KEY` 不作为 Repository Secret 配置，而是分别配置在 `adapters-ci` 与 `release`（供 `release.yml` `build` 使用）两个受保护环境中。主仓 `xihale/goke` 缺失 `ADAPTERS_SSH_KEY` 时直接失败，Fork 仓库自动跳过；每日 `release-environment-audit.yml` 同时巡检环境策略与 `adapters-ci` 中 `ADAPTERS_SSH_KEY` 非空（不打印也不使用密钥值）。改动 `.adapters-ref`、环境策略或适配/发布工作流后，本地执行 `python3 scripts/check_adapters_ref.py`、`python3 scripts/check_release_environment.py --validate-only` 与 `python3 -m unittest discover -s scripts -p "test_check_*.py" -v`；维护者首次配置或修复时通过 `Release Environment Audit` 工作流 `workflow_dispatch`（`apply=true`）或 `GH_TOKEN=<maintainer-token> python3 scripts/check_release_environment.py --repo xihale/goke --apply` 同步环境策略，并在 `adapters-ci` 与 `release` 中配置只读 `ADAPTERS_SSH_KEY`。
   - **Android `v*` 发版**：打 tag 前须先在 [CHANGELOG.md](CHANGELOG.md) 顶部补充 `## v<semver> (YYYY-MM-DD)` 面向用户的简洁中文更新日志（纯文本友好，供 GitHub Release 与应用内更新弹窗共用），CI 会用 `scripts/extract_changelog.py` 强校验并提取；同时确认根目录 `.adapters-ref` 指向目标 `xihale/goke-adapters` 提交 SHA（重建无 `.adapters-ref` 的历史 tag 时可在 `workflow_dispatch` 传入 `adapters_ref`）。
   - **iOS `ios-v*` 发版**：须通过 `scripts/sync_ios_version.py` 同步 `Info.plist` 与 `project.yml` 版本，并由 `scripts/generate_altstore_source.py` 更新 `landing/altstore.json`。

## 4. 高频命令

```bash
# 私有适配器 .adapters-ref 同步与更新（需已克隆或软链 xihale/goke-adapters 至 adapters/）
git -C adapters fetch origin && git -C adapters checkout "$(tr -d '[:space:]' < .adapters-ref)"  # 按 .adapters-ref 检出锁定提交
git -C adapters rev-parse HEAD > .adapters-ref                                                   # 将 .adapters-ref 更新为当前 adapters/ HEAD
python3 scripts/check_adapters_ref.py                                                            # 校验 .adapters-ref（与 CI static-checks 门禁一致）
python3 scripts/check_adapters_drift.py                                                          # 检查 .adapters-ref 相对 origin/main 的 Android 路径漂移
python3 -m unittest discover -s scripts -p "test_check_*.py" -v                                  # 校验脚本单测（.adapters-ref / 漂移 / UI 规范 / 文案等）

# Android 构建、测试与规范检查
./gradlew :core:test                                       # :core JUnit 5 JVM 单测（默认排除 @Tag("benchmark")）
./gradlew :core:benchmarkTest                              # :core JVM 微基准测试（仅运行 @Tag("benchmark")，不纳入 CI 门禁）
./gradlew :adapters:testDebugUnitTest                      # 私有适配器单元/协议测试（需挂载 adapters/）
./gradlew :app:testDebugUnitTest                           # :app Robolectric 冒烟 + 截图 app/build/shots/
./gradlew :app:assembleDebug                               # 构建 Debug APK
./gradlew :app:lintDebug                                   # Android Lint 静态检查（严格模式，基线见 app/lint-baseline.xml）
./gradlew :adapters:lintDebug                              # 私有适配器 Android Lint 静态检查（需挂载 adapters/）
./gradlew :benchmark:compileBenchmarkKotlin                # 编译 Macrobenchmark 模块源码
./gradlew spotlessCheck                                    # ktlint 检查（spotlessApply 自动修复）
python3 scripts/check_strings.py --unused                  # Android 字符串资源检查
python3 scripts/check_ui_rules.py                          # Compose / 小组件 UI 规范检查
python3 -m unittest discover -s scripts/mcp/goke-errors -v # Python MCP 脚本单测

# LAN Web Playwright 端到端测试（需先安装 Python playwright 与 Chromium：python3 -m pip install playwright && python3 -m playwright install chromium）
python3 -m unittest discover -s scripts -p "test_lanweb_*.py" -v

# 本地 pre-commit 钩子（提交前快速校验：字符串/UI 规范/官网资源/Python Ruff）
pre-commit install
pre-commit run --all-files

# Python 脚本 Lint 与格式化检查（严格模式）
ruff check scripts/
ruff format --check scripts/

# main 分支规则集与 release / adapters-ci 环境策略巡检/同步（规则定义见 .github/rulesets/main.json、.github/environments/release.json 与 .github/environments/adapters-ci.json）
# - GitHub Actions 手动应用（分支规则集）：在 Branch Protection Audit 工作流触发 workflow_dispatch 并勾选 apply=true（或 `gh workflow run branch-protection-audit.yml -f apply=true`），需先配置仓库 Secret `BRANCH_PROTECTION_ADMIN_TOKEN`（细粒度 PAT，授予目标仓库 `Administration: Read and write` 权限）；应用成功后会自动串联只读巡检校验一致性。
# - GitHub Actions 手动应用（release / adapters-ci 环境策略）：在 Release Environment Audit 工作流触发 workflow_dispatch 并勾选 apply=true（或 `gh workflow run release-environment-audit.yml -f apply=true`），需先配置仓库 Secret `RELEASE_ENVIRONMENT_ADMIN_TOKEN`（细粒度 PAT，授予目标仓库 `Environments: Read and write` 权限；未配置时回退读取 `BRANCH_PROTECTION_ADMIN_TOKEN`）；应用成功后会自动串联只读环境策略巡检与 `adapters-ci` 中 `ADAPTERS_SSH_KEY` 存在性校验。
# - 每日定时巡检与默认 workflow_dispatch（apply=false）严格保持 `permissions: contents: read`（仅使用 `github.token`，绝不读取管理员写权限 Secret）。
# - 私有个人仓库（如 `xihale/goke-adapters`）强制规则集需 GitHub Pro 及以上套餐；若 API 返回含 `PLAN_LIMITATION_MARKERS` 的 HTTP 403，脚本会将其与缺失规则集漂移区分，输出明确的 plan-gate 摘要与升级指引，并仍以非零退出码暴露治理缺口。
python3 scripts/check_branch_protection.py --validate-only                                       # 本地离线校验 .github/rulesets/main.json 规则集定义（无需 Token）
python3 scripts/check_branch_protection.py --repo xihale/goke                                    # 校验远端 ruleset 是否与 .github/rulesets/main.json 一致
python3 -m unittest discover -s scripts -p "test_check_branch_protection.py" -v                  # 分支保护巡检脚本单测
GH_TOKEN=<maintainer-token> python3 scripts/check_branch_protection.py --repo xihale/goke --apply # 本地手动应用规则集（需维护者 Administration: Read and write 权限 Token）
python3 scripts/check_release_environment.py --validate-only                                     # 本地校验 release.json / adapters-ci.json 与 release/adapters 工作流隔离
python3 scripts/check_release_environment.py --repo xihale/goke                                  # 校验远端 release 与 adapters-ci 环境策略（均仅允许 main 分支与 v* 标签）
GH_TOKEN=<maintainer-token> python3 scripts/check_release_environment.py --repo xihale/goke --apply # 应用 release 与 adapters-ci 环境部署策略（需维护者 Environments/Administration 写权限 Token）

# 官网 landing/ 静态资源检查（与 CI landing-check 保持一致）
python3 -m json.tool landing/altstore.json >/dev/null
python3 scripts/validate_altstore.py landing/altstore.json
python3 scripts/check_landing_images.py
node --check landing/app.js
```
