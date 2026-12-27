# 构建、测试与性能基准

## 常用开发命令

```bash
./gradlew :core:test                                       # 纯 JVM 单元测试（JUnit 5，默认排除 @Tag("benchmark")）
./gradlew :core:benchmarkTest                              # :core 纯 JVM 微基准测试（显式运行 @Tag("benchmark")，不纳入 CI 门禁）
./gradlew :app:testDebugUnitTest                           # Robolectric 渲染冒烟 + 截图输出 app/build/shots/
./gradlew :app:testDebugUnitTest --tests app.goke.ui.TimetableTopBarLayoutTest  # 课表顶栏周次、日期与返回本周入口，截图见 app/build/shots/timetable_toolbar_*.png
./gradlew :app:lintDebug                                   # Android Lint 静态检查（严格模式，基线见 app/lint-baseline.xml）
./gradlew :app:assembleDebug                               # Debug APK（包名 app.goke.debug）
./gradlew :benchmark:compileBenchmarkKotlin                # 编译 Macrobenchmark 模块源码
# 排查编译警告时强制重跑，避免缓存跳过 Kotlin 编译和资源合并
./gradlew :app:assembleDebug :app:compileDebugUnitTestKotlin :core:compileTestKotlin :app:compileBenchmarkKotlin :benchmark:compileBenchmarkKotlin --rerun-tasks --warning-mode all -Dorg.gradle.internal.problem.summary.threshold=1000
./gradlew spotlessCheck                                    # ktlint 格式检查（spotlessApply 自动修复）
```

## 静态规范、脚本单测与本地钩子

```bash
python3 scripts/check_adapters_ref.py                      # 校验 .adapters-ref（与 CI static-checks 门禁一致）
python3 scripts/check_strings.py --unused                  # 检查 main / debug 缺失与未使用的 strings.xml 资源
python3 scripts/check_ui_rules.py                          # Compose / 小组件 UI 规范检查
python3 -m unittest discover -s scripts -p "test_check_*.py" -v  # 校验脚本单测
python3 -m unittest discover -s scripts/mcp/goke-errors -v # Python MCP 脚本单测
ruff check scripts/                                        # Python 脚本 Lint（与 CI python-lint 门禁一致）
ruff format --check scripts/                               # Python 脚本格式检查
pre-commit install                                         # 安装本地 pre-commit 钩子
pre-commit run --all-files                                 # 手动运行全部 pre-commit 检查
```

## 端到端测试脚本

```bash
# LAN Web Playwright 端到端测试（需先安装 Python playwright 与 Chromium：python3 -m pip install playwright && python3 -m playwright install chromium）
python3 -m unittest discover -s scripts -p "test_lanweb_*.py" -v
```

## Macrobenchmark（`:benchmark`，需真机）

```bash
./gradlew :benchmark:connectedBenchmarkAndroidTest   # 全量基准（启动 / 切页 / 交互）
# 只跑单一用例，避免每次全量：
./gradlew :benchmark:connectedBenchmarkAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=app.goke.benchmark.TabSwitchBenchmark
# 默认使用静态版本号（0.0.1-bench / 900_000_000）以复用 Gradle 配置与构建缓存；
# 如需在基准包中写入当前提交的 git describe 版本元数据，显式传入 -PgitVersion=true：
./gradlew :benchmark:connectedBenchmarkAndroidTest -PgitVersion=true
```

- **目标包名 `app.goke.bench`**：`:app` 的 `benchmark` 变体开启 R8/资源收缩与 `profileable`，使用 debug 签名，不会覆盖 `app.goke` 或 `app.goke.debug`。默认固定静态版本号，需要提交级版本元数据时附加 `-PgitVersion=true`。
- **测试数据**：首次启动由 `BenchSeed`（`BuildConfig.BENCHMARK` 分支）写入可滚动的课表与待办；`release` / `debug` 下该分支被常量折叠并在 R8 阶段移除。
- **用例清单（`benchmark/src/main/java/app/goke/benchmark/`）**：
  - `StartupBenchmark`：冷/温/热启动及无 Baseline Profile 对照（`StartupTimingMetric`）
  - `TabSwitchBenchmark`：底栏 4 Tab 切换（`FrameTimingMetric`）
  - `NavigationBenchmark`：设置 / 外观 / 数据 / 课程与待办编辑页压栈转场（`FrameTimingMetric`）
  - `TodayBenchmark`：今日页时间线滚动、已完成折叠区与快速添加开关
  - `TimetableBenchmark`：课表左右翻周、网格滚动与课程详情弹窗
  - `CalendarBenchmark`：月网格翻页、日期点选与月/周切换
  - `TodoBenchmark`：待办列表滚动、勾选、筛选搜索与快速添加输入
- **指标与报告**：关注 `frameDurationCpuMs`（P50/P90/P99）、`frameOverrunMs`，启动关注 `timeToInitialDisplayMs` / `timeToFullDisplayMs`。报告输出在 `benchmark/build/outputs/androidTest-results/connected/`。
- **模拟器不可用**：Macrobenchmark 依赖 Perfetto，在模拟器上会报 `did not detect tracing`；需使用解锁且屏幕常亮的真机。

## 真机专项验证清单

Robolectric 与 JVM 单测无法覆盖的系统能力，发版或大改手势/后台逻辑后需在真机复验：

- **提醒可靠性与后台限制**：进入「设置 → 提醒可靠性自检」逐项确认绿勾；点击测试提醒后立即锁屏并划掉应用，确认闹钟按时弹出（小米 / OPPO / vivo / 华为等 ROM 需按页内指引开启自启动与无限制省电）。
- **教务同步**：验证真实学号 CAS 登录（含首次/错误提示）、周日增量闹钟与重启追赶。
- **手势与 ROM 边缘冲突**：待办长按拖动跨区/右拖变子任务、左右滑完成/改期，以及课表网格拖动改时段/框选，在全面屏边缘返回手势下的触发边界。
- **小组件与系统入口**：5 款桌面小组件勾选/刷新的延迟、通知栏「完成 / 1 小时后再提醒」、快捷设置磁贴、外部分享文本与 `PROCESS_TEXT` 划词添加。
- **系统日历双向同步**：授权日历权限后开启「系统日历同步」，确认新建本地日历账本及双向防抖对账无回声循环。
