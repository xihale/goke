package app.goke.data

import android.content.ClipboardManager
import android.content.Context
import android.os.DeadSystemException
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.jxfw.JxfwException
import app.goke.ui.GokeRoot
import app.goke.ui.components.CopyErrorButton
import app.goke.ui.components.ErrorLogListDialog
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class ErrorReporterTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()
    private var savedHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun setUp() {
        savedHandler = Thread.getDefaultUncaughtExceptionHandler()
        File(ctx.filesDir, "error_reports.json").delete()
        app.errors.clearHistory()
    }

    @After
    fun tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(savedHandler)
        File(ctx.filesDir, "error_reports.json").delete()
    }

    @Test
    fun `异常记录持久化并在重启加载后恢复待展示弹窗`() {
        var now = 1_700_000_000_000L
        val first = ErrorReporter { now }
        first.attach(ctx)

        first.record("Sync", IllegalStateException("boom state"), fatal = true, threadName = "main")
        val recorded = first.pendingModal.value
        assertNotNull(recorded)
        assertTrue(recorded!!.fatal)
        assertTrue(recorded.detail.contains("IllegalStateException: boom state"))
        assertTrue(recorded.detail.contains("Source: Sync (fatal)"))

        // 模拟应用崩溃后重启：新实例读取磁盘上的未确认记录
        val restarted = ErrorReporter { now + 5_000L }
        restarted.attach(ctx)
        assertEquals(1, restarted.reports.value.size)
        assertEquals(recorded.id, restarted.pendingModal.value?.id)

        restarted.dismissPending()
        assertNull(restarted.pendingModal.value)
        assertEquals(1, restarted.reports.value.size)
        assertTrue(
            restarted.reports.value
                .first()
                .acknowledged,
        )

        restarted.clearHistory()
        assertTrue(restarted.reports.value.isEmpty())
    }

    @Test
    fun `协程异常处理器记录普通异常并忽略 CancellationException`() {
        val reporter = ErrorReporter { 1_700_000_001_000L }
        reporter.attach(ctx)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + reporter.coroutineExceptionHandler)
        scope.launch { throw CancellationException("cancelled") }
        assertTrue(reporter.reports.value.isEmpty())

        scope.launch { throw IllegalArgumentException("bad arg") }
        assertEquals(1, reporter.reports.value.size)
        val item = reporter.pendingModal.value
        assertNotNull(item)
        assertFalse(item!!.fatal)
        assertTrue(item.detail.contains("IllegalArgumentException: bad arg"))
    }

    @Test
    fun `根组件弹出异常 Modal 支持一键复制堆栈并关闭`() {
        runBlocking { app.repo.load() }
        app.settings.update { it.copy(telemetryNoticeSeen = true) }
        rule.setContent {
            val st by app.settings.flow.collectAsState()
            GokeTheme(st) {
                GokeRoot(app, null) {}
            }
        }
        rule.waitForIdle()

        app.errors.record("Jxfw", RuntimeException("unexpected parser crash"), fatal = false)
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.error_modal_title)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.error_modal_copy)).performClick()
        rule.waitForIdle()

        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copied =
            cm.primaryClip
                ?.getItemAt(0)
                ?.text
                ?.toString()
                .orEmpty()
        assertTrue(copied.contains("RuntimeException: unexpected parser crash"))
        assertTrue(copied.contains("=== Goke Error Report ==="))

        rule.onNodeWithText(app.getString(R.string.close)).performClick()
        rule.waitForIdle()
        assertNull(app.errors.pendingModal.value)
    }

    @Test
    fun `兜底错误报告包含网络信息、额外上下文、脱敏 URL 与面包屑并过滤敏感字段`() {
        val payload =
            ErrorReporter.buildCopyPayload(
                errorSummary = "未能建立教务系统会话 (url=https://user:pass@jxfw.gdut.edu.cn:8443/login?ticket=ST-123&token=secret#frag)",
                reports = emptyList(),
                extraContext =
                    mapOf(
                        "source" to "Jxfw",
                        "kind" to "PROTOCOL",
                        "portal" to "https://jxfw.gdut.edu.cn/index?foo=bar",
                        "password" to "should-never-appear",
                        "cookie" to "JSESSIONID=abc",
                        "raw" to "http=401 ticket=ST-999 hasTicket=true",
                    ),
                recentBreadcrumbs = listOf("12:00:01.000 [Jxfw] GET https://auth.gdut.edu.cn/login?service=abc"),
                networkSummary = "WIFI (validated)",
            )

        assertTrue(payload.contains("=== Goke Error Report (Fallback) ==="))
        assertTrue(payload.contains("version="))
        assertTrue(payload.contains("device="))
        assertTrue(payload.contains("sdk="))
        assertTrue(payload.contains("network=WIFI (validated)"))
        assertTrue(payload.contains("source=Jxfw"))
        assertTrue(payload.contains("kind=PROTOCOL"))
        assertTrue(payload.contains("portal=https://jxfw.gdut.edu.cn/index"))
        assertTrue(payload.contains("https://jxfw.gdut.edu.cn:8443/login"))
        assertTrue(payload.contains("hasTicket=true"))
        assertTrue(payload.contains("=== Recent Breadcrumbs ==="))
        assertTrue(payload.contains("https://auth.gdut.edu.cn/login"))

        // Privacy assertions: no userinfo, query params, fragments, or secrets
        assertFalse(payload.contains("user:pass"))
        assertFalse(payload.contains("ST-123"))
        assertFalse(payload.contains("ST-999"))
        assertFalse(payload.contains("secret"))
        assertFalse(payload.contains("foo=bar"))
        assertFalse(payload.contains("service=abc"))
        assertFalse(payload.contains("should-never-appear"))
        assertFalse(payload.contains("JSESSIONID=abc"))
    }

    @Test
    fun `命中已有 ErrorReport 时通过 raw 或包装文案匹配并附加非重复上下文`() {
        val reporter = ErrorReporter { 1_700_000_002_000L }
        reporter.attach(ctx)
        reporter.breadcrumb("Jxfw", "login attempt 1/2")
        reporter.record("Jxfw", IllegalStateException("未能建立教务系统会话 (http=401)"), fatal = false)

        val reports = reporter.reports.value
        val payload =
            ErrorReporter.buildCopyPayload(
                errorSummary = "网络请求失败（未能建立教务系统会话 (http=401)）",
                reports = reports,
                extraContext =
                    mapOf(
                        "source" to "Jxfw",
                        "kind" to "PROTOCOL",
                        "portal" to "https://jxfw.gdut.edu.cn/sso?ticket=ST-777",
                        "raw" to "未能建立教务系统会话 (http=401)",
                    ),
            )

        assertTrue(payload.contains("=== Goke Error Report ==="))
        assertTrue(payload.contains("IllegalStateException: 未能建立教务系统会话 (http=401)"))
        assertTrue(payload.contains("login attempt 1/2"))
        assertTrue(payload.contains("=== Extra Context ==="))
        assertTrue(payload.contains("kind=PROTOCOL"))
        assertTrue(payload.contains("portal=https://jxfw.gdut.edu.cn/sso"))
        assertFalse(payload.contains("ST-777"))
        // Should not duplicate source or raw already present in matched report
        assertFalse(payload.contains("source=Jxfw"))
        assertFalse(payload.contains("raw=未能建立教务系统会话"))
    }

    @Test
    fun `CopyErrorButton 点击后兜底复制附带 reporter 面包屑与额外上下文`() {
        app.errors.breadcrumb("Jxfw", "post_cas redirect failed")
        rule.setContent {
            val st by app.settings.flow.collectAsState()
            GokeTheme(st) {
                CopyErrorButton(
                    errorSummary = "未能建立教务系统会话",
                    reports = emptyList(),
                    extraContext = mapOf("source" to "Jxfw", "kind" to "PROTOCOL"),
                    reporter = app.errors,
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.error_modal_copy)).performClick()
        rule.waitForIdle()

        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copied =
            cm.primaryClip
                ?.getItemAt(0)
                ?.text
                ?.toString()
                .orEmpty()
        assertTrue(copied.contains("=== Goke Error Report (Fallback) ==="))
        assertTrue(copied.contains("source=Jxfw"))
        assertTrue(copied.contains("kind=PROTOCOL"))
        assertTrue(copied.contains("=== Recent Breadcrumbs ==="))
        assertTrue(copied.contains("post_cas redirect failed"))
    }

    @Test
    fun `ticket=present 安全标记在兜底与命中去重路径中均完整保留且不吞噬后续状态码`() {
        val diagnostic =
            "未能建立教务系统会话 [phase=post_cas, attempt=2/2, hops=GET jxfw.gdut.edu.cn/sso(ticket=present)->302]"

        // Fallback path preserves (ticket=present)->302 verbatim while still redacting real ticket values without eating )->302
        val fallback =
            ErrorReporter.buildCopyPayload(
                errorSummary = diagnostic,
                reports = emptyList(),
                extraContext =
                    mapOf(
                        "source" to "Jxfw",
                        "raw" to "$diagnostic (ticket=ST-secret-value)->302",
                    ),
            )
        assertTrue(fallback.contains("(ticket=present)->302"))
        assertTrue(fallback.contains("(ticket=<redacted>)->302"))
        assertFalse(fallback.contains("ST-secret-value"))

        // Matched report path: sanitized raw matches report.detail so raw is NOT duplicated under Extra Context
        val reporter = ErrorReporter { 1_700_000_003_000L }
        reporter.attach(ctx)
        reporter.record("Jxfw", IllegalStateException(diagnostic), fatal = false)
        val matchedPayload =
            ErrorReporter.buildCopyPayload(
                errorSummary = diagnostic,
                reports = reporter.reports.value,
                extraContext =
                    mapOf(
                        "source" to "Jxfw",
                        "kind" to "PROTOCOL",
                        "raw" to diagnostic,
                    ),
            )
        assertTrue(matchedPayload.contains("(ticket=present)->302"))
        assertTrue(matchedPayload.contains("=== Extra Context ==="))
        assertTrue(matchedPayload.contains("kind=PROTOCOL"))
        assertFalse(matchedPayload.contains("raw="))
        assertFalse(matchedPayload.contains("source=Jxfw"))
    }

    @Test
    fun `面包屑连续重复只保留一条`() {
        val reporter = ErrorReporter { 1_700_000_004_000L }
        reporter.attach(ctx)
        repeat(3) { reporter.breadcrumb("WorkStudy", "refresh month=2026-12 job=auto") }
        reporter.breadcrumb("WorkStudy", "xsgl cas login ok")

        val crumbs = reporter.recentBreadcrumbs()
        assertEquals(2, crumbs.size)
        assertEquals(1, crumbs.count { it.contains("refresh month=2026-12 job=auto") })

        reporter.record("WorkStudy.refresh", IllegalStateException("boom"), fatal = false)
        val detail = reporter.pendingModal.value!!.detail
        assertEquals(1, detail.lines().count { it.contains("refresh month=2026-12 job=auto") })
        assertTrue(detail.contains("xsgl cas login ok"))
    }

    @Test
    fun `报告只附带最近十二条去重面包屑`() {
        val reporter = ErrorReporter { 1_700_000_005_000L }
        reporter.attach(ctx)
        repeat(20) { reporter.breadcrumb("Jxfw", "step $it") }

        val crumbs = reporter.recentBreadcrumbs()
        assertEquals(12, crumbs.size)
        assertTrue(crumbs.first().contains("step 8"))
        assertTrue(crumbs.last().contains("step 19"))
    }

    @Test
    fun `勤工助学未找到项目只提示用户不生成错误报告`() {
        app.workStudyNotice.value = null
        app.recordCampusError(
            "WorkStudy.refresh",
            IllegalStateException("未在学工系统中找到勤工助学岗位，请在设置中手动填写岗位申请 ID"),
        )
        assertTrue(
            app.errors.reports.value
                .isEmpty(),
        )
        assertNull(app.errors.pendingModal.value)
        assertEquals(app.getString(R.string.work_study_no_project_notice), app.workStudyNotice.value)

        // 非预期异常仍走完整诊断上报
        app.recordCampusError("WorkStudy.refresh", IllegalStateException("unexpected parser crash"))
        assertEquals(1, app.errors.reports.value.size)
        assertTrue(
            app.errors.reports.value
                .first()
                .detail
                .contains("unexpected parser crash"),
        )
    }

    @Test
    fun `忽略 system_server 死亡引发的 DeadSystemException 异常链`() {
        val reporter = ErrorReporter { 1_700_000_006_000L }
        reporter.attach(ctx)

        reporter.record("UncaughtException", DeadSystemException(), fatal = true, threadName = "main")
        val wrapped =
            RuntimeException(
                "Unable to unbind to service ScheduleWidgetService",
                RuntimeException("DeadSystemRuntimeException", DeadSystemException()),
            )
        reporter.record("UncaughtException", wrapped, fatal = true, threadName = "main")
        assertTrue(reporter.reports.value.isEmpty())
        assertNull(reporter.pendingModal.value)

        reporter.record("UncaughtException", IllegalStateException("app bug"), fatal = true, threadName = "main")
        assertEquals(1, reporter.reports.value.size)
        assertTrue(
            reporter.pendingModal.value!!
                .detail
                .contains("IllegalStateException: app bug"),
        )
    }

    @Test
    fun `预期内网络故障仅记录面包屑不触发阻断弹窗 协议异常仍正常上报`() {
        val reporter = ErrorReporter { 1_700_000_007_000L }
        reporter.attach(ctx)

        reporter.record("Jxfw.refreshGrades", UnknownHostException("Unable to resolve host \"authserver.gdut.edu.cn\""))
        reporter.record("Jxfw.runWeekly", SocketTimeoutException("timeout"))
        reporter.record("Jxfw.runFull", ConnectException("Failed to connect"))
        reporter.record("Jxfw.refreshGrades", JxfwException("network down", JxfwException.Kind.NETWORK))

        assertTrue(reporter.reports.value.isEmpty())
        assertNull(reporter.pendingModal.value)
        assertTrue(reporter.recentBreadcrumbs().any { it.contains("UnknownHostException") })

        // 校园错误入口也应拦截 DNS / 超时异常
        app.recordCampusError("Jxfw.refreshGrades", UnknownHostException("Unable to resolve host \"jxfw.gdut.edu.cn\""))
        assertTrue(
            app.errors.reports.value
                .isEmpty(),
        )
        assertNull(app.errors.pendingModal.value)

        // 协议变更与未知异常仍应记录并弹出诊断弹窗
        reporter.record("Jxfw.refreshGrades", JxfwException("HTML schema changed", JxfwException.Kind.PROTOCOL))
        assertEquals(1, reporter.reports.value.size)
        assertNotNull(reporter.pendingModal.value)
        assertTrue(
            reporter.pendingModal.value!!
                .detail
                .contains("HTML schema changed"),
        )
    }

    @Test
    fun `非致命网络连接异常不落盘也不触发错误弹窗且重启后无残留`() {
        val reporter = ErrorReporter { 1_700_000_007_000L }
        reporter.attach(ctx)

        val dns = UnknownHostException("Unable to resolve host \"authserver.gdut.edu.cn\"")
        reporter.record("Jxfw.refreshGrades", dns, fatal = false)
        reporter.record("Jxfw.runWeekly", JxfwException("dns failed", JxfwException.Kind.NETWORK, dns), fatal = false)
        reporter.record("Jxfw.refreshGrades", ConnectException("failed to connect"), fatal = false)
        reporter.record("Jxfw.refreshGrades", SocketTimeoutException("timeout"), fatal = false)
        reporter.record("Jxfw.refreshGrades", RuntimeException("wrapped", NoRouteToHostException("no route")), fatal = false)

        assertTrue(reporter.reports.value.isEmpty())
        assertNull(reporter.pendingModal.value)
        assertFalse(File(ctx.filesDir, "error_reports.json").exists())

        // 模拟冷重启重新 attach：不会从持久化文件恢复出待确认弹窗
        val restarted = ErrorReporter { 1_700_000_008_000L }
        restarted.attach(ctx)
        assertTrue(restarted.reports.value.isEmpty())
        assertNull(restarted.pendingModal.value)

        // 真实 PROTOCOL / 运行时异常仍正常记录并触发弹窗
        reporter.record("Jxfw.refreshGrades", JxfwException("html changed", JxfwException.Kind.PROTOCOL), fatal = false)
        assertEquals(1, reporter.reports.value.size)
        assertNotNull(reporter.pendingModal.value)
        assertTrue(File(ctx.filesDir, "error_reports.json").exists())
    }

    @Test
    fun `未捕获线程崩溃即使原因为网络异常也照常记录`() {
        val reporter = ErrorReporter { 1_700_000_009_000L }
        reporter.attach(ctx)

        reporter.record("UncaughtException", UnknownHostException("fatal crash"), fatal = true, threadName = "main")
        assertEquals(1, reporter.reports.value.size)
        assertTrue(reporter.pendingModal.value!!.fatal)
    }

    @Test
    fun `recordCampusError 过滤离线连接异常并记录面包屑同时保留真实协议异常`() {
        val dns = UnknownHostException("Unable to resolve host \"authserver.gdut.edu.cn\"")
        app.recordCampusError("Jxfw.refreshGrades", JxfwException("dns", JxfwException.Kind.NETWORK, dns))
        app.recordCampusError("Jxfw.runWeekly", SocketTimeoutException("timed out"))

        assertTrue(
            app.errors.reports.value
                .isEmpty(),
        )
        assertNull(app.errors.pendingModal.value)
        assertTrue(app.errors.recentBreadcrumbs().any { it.contains("network unavailable (UnknownHostException)") })
        assertTrue(app.errors.recentBreadcrumbs().any { it.contains("network unavailable (SocketTimeoutException)") })

        app.recordCampusError("Jxfw.refreshGrades", JxfwException("unexpected html", JxfwException.Kind.PROTOCOL))
        assertEquals(1, app.errors.reports.value.size)
        assertNotNull(app.errors.pendingModal.value)
    }

    @Test
    fun `breadcrumb and report detail format exact timestamps and reflect runtime timezone changes`() {
        val previousTz = TimeZone.getDefault()
        try {
            val fixedEpochMs = Instant.parse("2026-03-15T08:09:05.123Z").toEpochMilli()

            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val utcReporter = ErrorReporter { fixedEpochMs }
            utcReporter.attach(ctx)
            utcReporter.breadcrumb("Sync", "started")
            assertEquals(listOf("08:09:05.123 [Sync] started"), utcReporter.recentBreadcrumbs())
            utcReporter.record("Sync", IllegalStateException("utc boom"), fatal = false, threadName = "main")
            val utcDetail = utcReporter.pendingModal.value!!.detail
            assertTrue(utcDetail.contains("Time: 2026-03-15 08:09:05"))
            assertTrue(utcDetail.contains("08:09:05.123 [Sync] started"))

            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
            val shanghaiReporter = ErrorReporter { fixedEpochMs }
            shanghaiReporter.attach(ctx)
            shanghaiReporter.breadcrumb("Sync", "started-shanghai")
            assertEquals(listOf("16:09:05.123 [Sync] started-shanghai"), shanghaiReporter.recentBreadcrumbs())
            shanghaiReporter.record("Sync", IllegalStateException("shanghai boom"), fatal = false, threadName = "main")
            val shanghaiDetail = shanghaiReporter.pendingModal.value!!.detail
            assertTrue(shanghaiDetail.contains("Time: 2026-03-15 16:09:05"))
            assertTrue(shanghaiDetail.contains("16:09:05.123 [Sync] started-shanghai"))
        } finally {
            TimeZone.setDefault(previousTz)
        }
    }

    @Test
    fun `ErrorLogListDialog formats report timestamps with MM-dd HH-mm-ss`() {
        val previousTz = TimeZone.getDefault()
        try {
            val fixedEpochMs = Instant.parse("2026-03-15T08:09:05.123Z").toEpochMilli()
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

            val reports =
                listOf(
                    ErrorReport(
                        id = "r1",
                        timestampMs = fixedEpochMs,
                        source = "Sync",
                        summary = "IllegalStateException: boom",
                        detail = "detail",
                        fatal = false,
                    ),
                    ErrorReport(
                        id = "r2",
                        timestampMs = fixedEpochMs,
                        source = "Jxfw",
                        summary = "RuntimeException: uploaded",
                        detail = "detail2",
                        fatal = true,
                        uploadedCode = "AB12CD",
                    ),
                )

            rule.setContent {
                val st by app.settings.flow.collectAsState()
                GokeTheme(st) {
                    ErrorLogListDialog(
                        reports = reports,
                        onClear = {},
                        onDismiss = {},
                    )
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText("Sync · 03-15 08:09:05").assertIsDisplayed()
            rule.onNodeWithText("Jxfw · 03-15 08:09:05 · AB12CD").assertIsDisplayed()
        } finally {
            TimeZone.setDefault(previousTz)
        }
    }
}
