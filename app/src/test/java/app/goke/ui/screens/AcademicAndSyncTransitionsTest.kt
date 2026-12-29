package app.goke.ui.screens

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.HotWaterAdapter
import app.goke.core.jxfw.EvalItem
import app.goke.core.jxfw.EvalPreset
import app.goke.core.jxfw.GpaScale
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwNotice
import app.goke.core.jxfw.JxfwNoticeSource
import app.goke.core.jxfw.XkCourseDetail
import app.goke.core.jxfw.XkCourseItem
import app.goke.core.jxfw.XkWindowStatus
import app.goke.core.sync.WebDavClient
import app.goke.core.sync.WebDavHttpRequest
import app.goke.core.sync.WebDavHttpResponse
import app.goke.core.sync.WebDavTransport
import app.goke.data.DarkMode
import app.goke.data.MintDb
import app.goke.data.Repository
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.data.WebDavCredentialVault
import app.goke.hotwater.HotWaterApiResult
import app.goke.hotwater.HotWaterConfig
import app.goke.hotwater.HotWaterErrorCode
import app.goke.hotwater.HotWaterOpResult
import app.goke.hotwater.HotWaterOrderPage
import app.goke.hotwater.HotWaterPhase
import app.goke.hotwater.HotWaterShowerRecord
import app.goke.hotwater.HotWaterState
import app.goke.jxfw.JxfwCourseSelectionState
import app.goke.jxfw.JxfwEvaluationState
import app.goke.jxfw.JxfwException
import app.goke.jxfw.JxfwGradesState
import app.goke.jxfw.JxfwNoticesState
import app.goke.sync.RemoteBackupsState
import app.goke.sync.WebDavSyncManager
import app.goke.sync.WebDavSyncStore
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalNowClock
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi", application = SmokeTestApp::class)
class AcademicAndSyncTransitionsTest {
    @get:Rule val rule = createComposeRule()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun advanceReduceMotionFrames() {
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
    }

    @Test
    fun courseSelectionBodyStageSwapsSmoothlyAndSnapsOnReduceMotion() {
        verifyCourseSelectionSwap(reduceMotion = true)
    }

    @Test
    fun courseSelectionBodyStageAnimatesWhenReduceMotionDisabled() {
        verifyCourseSelectionSwap(reduceMotion = false)
    }

    private fun verifyCourseSelectionSwap(reduceMotion: Boolean) {
        var loggedIn by mutableStateOf(false)
        var xkState by mutableStateOf(JxfwCourseSelectionState(loading = true))
        if (reduceMotion) rule.mainClock.autoAdvance = false

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                    CourseSelectionContent(
                        loggedIn = loggedIn,
                        xkState = xkState,
                        onBack = {},
                        onOpenJxfw = {},
                        onRefresh = {},
                        onSearch = { _, _ -> },
                        onLoadMore = {},
                        onLoadDetail = { Result.success(XkCourseDetail(kcrwdm = it.kcrwdm)) },
                        onEnroll = {},
                        onDrop = {},
                        onAddToWishlist = { _, _ -> },
                        onRemoveFromWishlist = { _, _ -> },
                    )
                }
            }
        }
        if (reduceMotion) rule.mainClock.advanceTimeByFrame() else rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.xk_not_logged_in_title)).assertIsDisplayed()

        rule.runOnUiThread {
            loggedIn = true
            Snapshot.sendApplyNotifications()
        }
        if (reduceMotion) advanceReduceMotionFrames() else rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.xk_loading)).assertIsDisplayed()

        val course =
            XkCourseItem(
                kcrwdm = "rw-001",
                name = "软件工程",
                teacher = "张老师",
                credit = 3.0,
                capacity = 60,
                enrolledCount = 30,
            )
        rule.runOnUiThread {
            xkState =
                JxfwCourseSelectionState(
                    loading = false,
                    window = XkWindowStatus(xkjd = "1", xnxqdm = "202601", canDrop = true, maxCourses = 3),
                    available = listOf(course),
                    availableTotal = 1,
                )
            Snapshot.sendApplyNotifications()
        }
        if (reduceMotion) advanceReduceMotionFrames() else rule.waitForIdle()
        rule.onNodeWithText("软件工程").assertIsDisplayed()
    }

    @Test
    fun jxfwErrorGuidanceSnapsOnReduceMotionAndAnimatesNormally() {
        verifyJxfwErrorGuidanceTransition(reduceMotion = true)
    }

    @Test
    fun jxfwErrorGuidanceAnimatesWhenReduceMotionDisabled() {
        verifyJxfwErrorGuidanceTransition(reduceMotion = false)
    }

    private fun verifyJxfwErrorGuidanceTransition(reduceMotion: Boolean) {
        var errorKind by mutableStateOf<JxfwException.Kind?>(null)
        var errorRaw by mutableStateOf<String?>(null)
        if (reduceMotion) rule.mainClock.autoAdvance = false

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalReduceMotion provides reduceMotion,
                ) {
                    JxfwErrorGuidance(
                        kind = errorKind,
                        raw = errorRaw,
                        onRetry = {},
                    )
                }
            }
        }
        if (reduceMotion) rule.mainClock.advanceTimeByFrame() else rule.waitForIdle()
        rule.onAllNodesWithText(ctx.getString(R.string.error_banner_timeout)).assertCountEquals(0)

        rule.runOnUiThread {
            errorKind = JxfwException.Kind.NETWORK
            errorRaw = "timeout"
            Snapshot.sendApplyNotifications()
        }
        if (reduceMotion) advanceReduceMotionFrames() else rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.error_banner_timeout)).assertIsDisplayed()

        rule.runOnUiThread {
            errorKind = null
            errorRaw = null
            Snapshot.sendApplyNotifications()
        }
        if (reduceMotion) advanceReduceMotionFrames() else rule.waitForIdle()
        rule.onAllNodesWithText(ctx.getString(R.string.error_banner_timeout)).assertCountEquals(0)
    }

    @Test
    fun gradesHeroReadoutTransitionsAcrossScaleWithReduceMotion() {
        var scale by mutableStateOf(GpaScale.GDUT_5)
        val grades =
            listOf(
                JxfwGrade(term = "202501", code = "CS101", name = "算法设计", credit = 3.0, score = "90", gpa = 4.0),
            )
        rule.mainClock.autoAdvance = false

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    GradesContent(
                        loggedIn = true,
                        gradesState = JxfwGradesState(grades = grades),
                        selectedScale = scale,
                        onSelectScale = { scale = it },
                        onBack = {},
                        onOpenJxfw = {},
                        onRefresh = {},
                        onOpenEval = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("4.00").assertIsDisplayed()

        rule.runOnUiThread {
            scale = GpaScale.STANDARD_4
            Snapshot.sendApplyNotifications()
        }
        advanceReduceMotionFrames()
        rule.onNodeWithText("4.00").assertIsDisplayed()
    }

    @Test
    fun hotWaterPhaseAndValveButtonSwapImmediatelyOnReduceMotion() {
        val stateFlow =
            MutableStateFlow(
                HotWaterState(
                    isBound = true,
                    config = HotWaterConfig(phone = "13800138000", machineSn = "M-42", houseName = "西三", dormitoryNo = "402"),
                    phase = HotWaterPhase.IDLE,
                    canUseAmount = 2500,
                ),
            )
        val fakeAdapter =
            object : HotWaterAdapter {
                override val isSupported: Boolean = true
                override val state: StateFlow<HotWaterState> = stateFlow

                override fun hydrate() = Unit

                override suspend fun ensureHydrated() = Unit

                override suspend fun sendSmsCode(phone: String): HotWaterOpResult = HotWaterOpResult(ok = false, phase = stateFlow.value.phase)

                override suspend fun loginWithPassword(
                    phone: String,
                    password: String,
                ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = stateFlow.value.phase)

                override suspend fun loginWithSms(
                    phone: String,
                    code: String,
                ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = stateFlow.value.phase)

                override suspend fun bindWithUserId(
                    userId: String,
                    uuid: String,
                ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = stateFlow.value.phase)

                override fun unbind() = Unit

                override fun updateArrearsConfig(
                    enabled: Boolean,
                    thresholdYuan: Int,
                ) = Unit

                override fun updateShowerNotifyEnabled(enabled: Boolean) = Unit

                override fun cachedShowerRecords(): List<HotWaterShowerRecord> = emptyList()

                override suspend fun refreshStatusAndCheckArrears(probeBle: Boolean): HotWaterOpResult = HotWaterOpResult(ok = true, phase = stateFlow.value.phase)

                override suspend fun fetchOrders(
                    all: Boolean,
                    pageIndex: Int,
                ): HotWaterApiResult<HotWaterOrderPage> = HotWaterApiResult.Ok(HotWaterOrderPage(emptyList()))

                override suspend fun toggleValve(): HotWaterOpResult = HotWaterOpResult(ok = true, phase = stateFlow.value.phase)
            }
        app.setHotWaterForTest(fakeAdapter)
        try {
            rule.mainClock.autoAdvance = false
            rule.setContent {
                val nav = rememberNav()
                val scope = rememberCoroutineScope()
                val actions = remember { Actions(app, scope, nav) }
                GokeTheme(settings = lightSettings) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalActions provides actions,
                        LocalNav provides nav,
                        LocalNowClock provides { LocalDateTime.of(2026, 3, 10, 19, 0) },
                        LocalReduceMotion provides true,
                    ) {
                        HotWaterScreen(onBack = {})
                    }
                }
            }
            rule.mainClock.advanceTimeByFrame()
            rule.onNodeWithText(ctx.getString(R.string.hotwater_status_idle)).assertIsDisplayed()
            rule.onNodeWithText(ctx.getString(R.string.hotwater_valve_open_btn)).assertIsDisplayed()

            rule.runOnUiThread {
                stateFlow.value =
                    stateFlow.value.copy(
                        phase = HotWaterPhase.VALVE_OPEN,
                        errorCode = HotWaterErrorCode.NETWORK_ERROR,
                        errorDetail = "502",
                    )
                Snapshot.sendApplyNotifications()
            }
            advanceReduceMotionFrames()
            rule.onNodeWithText(ctx.getString(R.string.hotwater_status_open)).assertIsDisplayed()
            rule.onNodeWithText(ctx.getString(R.string.hotwater_valve_close_btn)).assertIsDisplayed()
        } finally {
            app.setHotWaterForTest(null)
        }
    }

    @Test
    fun jxfwNoticesSwapsEmptyAndListImmediatelyOnReduceMotion() {
        val publicNotice =
            JxfwNotice(
                id = "n-1",
                title = "关于选课时间调整的通知",
                date = "2026-03-01",
                source = JxfwNoticeSource.PUBLIC,
            )
        var noticesState by mutableStateOf(
            JxfwNoticesState(
                notices = listOf(publicNotice),
                unreadIds = setOf("n-1"),
                publicEnabled = true,
                internalEnabled = true,
            ),
        )
        rule.mainClock.autoAdvance = false

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalReduceMotion provides true,
                ) {
                    JxfwNoticesContent(
                        state = noticesState,
                        onBack = {},
                        onRefresh = {},
                        onMarkAllRead = {},
                        onNoticeClick = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("关于选课时间调整的通知").assertIsDisplayed()

        rule.runOnUiThread {
            noticesState = noticesState.copy(notices = emptyList(), unreadIds = emptySet())
            Snapshot.sendApplyNotifications()
        }
        advanceReduceMotionFrames()
        rule.onNodeWithText(ctx.getString(R.string.jxfw_notices_empty)).assertIsDisplayed()
    }

    @Test
    fun evaluationRowStatusAndBatchControlsTransitionOnReduceMotion() {
        val pendingItem =
            EvalItem(
                pdm = "p1",
                wjdm = "102225",
                term = "202601",
                targetType = "1",
                evalType = "1",
                targetId = "t1",
                targetCode = "t1",
                teacherName = "王老师",
                coursePlatformId = "c1",
                courseName = "数据结构",
                linkCode = "01",
                linkName = "理论教学",
                scheduleType = "0",
                requireImpression = false,
                minScoreForReason = 60,
                maxScoreForReason = null,
                impressionRatio = "50",
                impressionLabel = "",
                hasComment = true,
                commentLabel = "意见：",
                questionnaireType = "2",
                surveyIndicator = "0",
                evaluatedCount = 5,
                evaluated = false,
            )
        var evalState by mutableStateOf(JxfwEvaluationState(items = listOf(pendingItem)))
        rule.mainClock.autoAdvance = false

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    EvaluationContent(
                        loggedIn = true,
                        evalState = evalState,
                        preset = EvalPreset.EXCELLENT,
                        onPresetChange = {},
                        onBack = {},
                        onOpenJxfw = {},
                        onRefresh = {},
                        onRequestBatch = {},
                        onOpenItem = {},
                        onStartCaptcha = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText(ctx.getString(R.string.eval_batch_action)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.eval_status_pending)).assertIsDisplayed()

        rule.runOnUiThread {
            evalState = JxfwEvaluationState(items = listOf(pendingItem.copy(evaluated = true)))
            Snapshot.sendApplyNotifications()
        }
        advanceReduceMotionFrames()
        rule.onAllNodesWithText(ctx.getString(R.string.eval_batch_action)).assertCountEquals(0)
        rule.onNodeWithText(ctx.getString(R.string.eval_status_done)).assertIsDisplayed()
    }

    @Test
    fun syncScreenBackupsStateTransitionsUnderReduceMotion() {
        val backupName = "backup-20261228-120000.json"
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                    if (request.method == "PROPFIND" && request.url.contains("/backups/")) {
                        WebDavHttpResponse(
                            207,
                            body =
                                """
                                <d:multistatus xmlns:d="DAV:">
                                  <d:response><d:href>/goke-sync/backups/$backupName</d:href></d:response>
                                </d:multistatus>
                                """.trimIndent().toByteArray(),
                        )
                    } else {
                        WebDavHttpResponse(200)
                    }
            }
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val suffix = UUID.randomUUID().toString()
        val db = MintDb(ctx, "sync-transition-$suffix.db")
        val repo = Repository(db)
        val store = WebDavSyncStore(app)
        val vault =
            object : WebDavCredentialVault {
                var pwd: String? = null
                var pass: String? = null

                override fun webDavPassword(): String? = pwd

                override fun setWebDavPassword(plain: String) {
                    pwd = plain.takeIf { it.isNotEmpty() }
                }

                override fun webDavPassphrase(): String? = pass

                override fun setWebDavPassphrase(plain: String) {
                    pass = plain.takeIf { it.isNotEmpty() }
                }

                override fun clearWebDavCredentials() {
                    pwd = null
                    pass = null
                }
            }
        val manager =
            WebDavSyncManager(
                context = app,
                repo = repo,
                store = store,
                vault = vault,
                scope = testScope,
                client = WebDavClient(transport = transport, clock = { 10_000L }),
                clock = { 10_000L },
            )
        manager.saveConfig("https://dav.example.com", "alice", "secret", "/goke-sync", "", false, true)
        val previous = app.webDavSync
        app.setWebDavSyncForTest(manager)
        try {
            rule.setContent {
                val nav = rememberNav()
                val scope = rememberCoroutineScope()
                val actions = remember { Actions(app, scope, nav) }
                GokeTheme(settings = lightSettings) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalActions provides actions,
                        LocalNav provides nav,
                        LocalReduceMotion provides true,
                    ) {
                        CalendarSyncScreen(onBack = {})
                    }
                }
            }
            rule.waitForIdle()
            rule.onNodeWithContentDescription(ctx.getString(R.string.webdav_expand_desc)).performClick()
            rule.waitUntil(5_000) { manager.state.value.backupsState is RemoteBackupsState.Loaded }
            rule.waitForIdle()
            rule.onNodeWithText(backupName).performScrollTo().assertIsDisplayed()
        } finally {
            app.setWebDavSyncForTest(previous)
            store.clear()
            testScope.cancel()
            db.close()
        }
    }

    @Test
    fun importWarningsListExpandsAndCollapsesImmediatelyOnReduceMotion() {
        val warnings = (1..7).map { "警告条目 $it" }
        rule.mainClock.autoAdvance = false

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    ImportWarningsList(skipped = emptyList(), warnings = warnings)
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("· 警告条目 5").assertIsDisplayed()
        rule.onAllNodesWithText("· 警告条目 7").assertCountEquals(0)

        rule.onNodeWithText(ctx.getString(R.string.import_warnings_expand, 2)).performClick()
        advanceReduceMotionFrames()
        rule.onNodeWithText("· 警告条目 7").assertIsDisplayed()

        rule.onNodeWithText(ctx.getString(R.string.import_warnings_collapse)).performClick()
        advanceReduceMotionFrames()
        rule.onAllNodesWithText("· 警告条目 7").assertCountEquals(0)
    }
}
