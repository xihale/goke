package app.goke.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.ExamEntry
import app.goke.core.agenda.ExamSourceKind
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.data.Settings
import app.goke.jxfw.JxfwException
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 考试页同步错误引导、验证码恢复入口与日程类考试编辑测试。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class ExamsScreenResilienceTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private val sem =
        Semester(
            id = "sem-1",
            name = "2026-2027 第一学期",
            week1Monday = LocalDate.of(2026, 8, 31),
            totalWeeks = 18,
            updatedAt = 1L,
        )

    private val now = LocalDateTime.of(2027, 1, 5, 10, 0)

    @Test
    fun `同步发生网络错误时展示错误引导并支持点击重试`() {
        var retried = 0
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    ExamsContent(
                        snap = Snapshot(semesters = listOf(sem)),
                        now = now,
                        loggedIn = true,
                        busy = false,
                        grades = emptyList(),
                        manualDeferredKeys = emptySet(),
                        dismissedAutoDeferredKeys = emptySet(),
                        onBack = {},
                        onSync = { retried++ },
                        onOpenJxfw = {},
                        onToggleDeferred = {},
                        onEditExam = {},
                        syncError = "UnknownHostException: authserver.gdut.edu.cn",
                        syncErrorKind = JxfwException.Kind.NETWORK,
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.jxfw_err_network)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.jxfw_retry)).assertIsDisplayed().performClick()
        assertEquals(1, retried)
    }

    @Test
    fun `同步触发滑块验证码时展示验证入口并回调恢复流程`() {
        var captchaStarted = 0
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    ExamsContent(
                        snap = Snapshot(semesters = listOf(sem)),
                        now = now,
                        loggedIn = true,
                        busy = false,
                        grades = emptyList(),
                        manualDeferredKeys = emptySet(),
                        dismissedAutoDeferredKeys = emptySet(),
                        onBack = {},
                        onSync = {},
                        onOpenJxfw = {},
                        onToggleDeferred = {},
                        onEditExam = {},
                        syncError = "captcha required",
                        syncErrorKind = JxfwException.Kind.CAPTCHA,
                        onStartCaptcha = { captchaStarted++ },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.jxfw_err_captcha)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.jxfw_captcha_action)).assertIsDisplayed().performClick()
        assertEquals(1, captchaStarted)
    }

    @Test
    fun `日程类考试详情页展示编辑按钮并可触发编辑回调`() {
        var edited: ExamEntry? = null
        val snap =
            Snapshot(
                semesters = listOf(sem),
                events =
                    listOf(
                        Event(
                            id = "jxfw-exam/202601/2001",
                            title = "考试：计算机网络",
                            start = LocalDateTime.of(2027, 1, 10, 9, 0),
                            end = LocalDateTime.of(2027, 1, 10, 11, 0),
                            location = "教二-301",
                            note = "座位号：18",
                            kind = EventKind.EXAM,
                            source = Source.IMPORT,
                            updatedAt = 1L,
                        ),
                    ),
            )

        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    ExamsContent(
                        snap = snap,
                        now = now,
                        loggedIn = true,
                        busy = false,
                        grades = emptyList(),
                        manualDeferredKeys = emptySet(),
                        dismissedAutoDeferredKeys = emptySet(),
                        onBack = {},
                        onSync = {},
                        onOpenJxfw = {},
                        onToggleDeferred = {},
                        onEditExam = { edited = it },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("计算机网络").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.exams_action_edit)).assertIsDisplayed().performClick()
        rule.waitForIdle()

        assertNotNull(edited)
        assertEquals(ExamSourceKind.EVENT, edited?.sourceKind)
        assertEquals("jxfw-exam/202601/2001", edited?.sourceId)
    }

    @Test
    fun `编辑日程类考试保留原标识与类型并更新字段`() {
        val original =
            Event(
                id = "jxfw-exam/202601/2002",
                title = "考试：操作系统",
                start = LocalDateTime.of(2027, 1, 12, 14, 0),
                end = LocalDateTime.of(2027, 1, 12, 16, 0),
                location = "教一-101",
                note = "座位号：08",
                kind = EventKind.EXAM,
                source = Source.IMPORT,
                updatedAt = 10L,
            )
        var saved: Event? = null

        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    ExamEventEditSheet(
                        event = original,
                        onDismiss = {},
                        onSave = { saved = it },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("教一-101").performTextReplacement("教三-405")
        rule.onNodeWithText(ctx.getString(R.string.save)).performClick()
        rule.waitForIdle()

        val result = saved
        assertNotNull(result)
        assertEquals(original.id, result?.id)
        assertEquals(EventKind.EXAM, result?.kind)
        assertEquals(Source.IMPORT, result?.source)
        assertEquals("教三-405", result?.location)
        assertEquals(original.title, result?.title)
        assertEquals(original.note, result?.note)
    }

    @Test
    fun `新建日程类考试默认当天两小时窗口并保存为手动考试`() {
        val defaultDay = LocalDate.of(2027, 1, 15)
        var saved: Event? = null

        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    ExamEventEditSheet(
                        event = null,
                        onDismiss = {},
                        onSave = { saved = it },
                        onDelete = {},
                        defaultDate = defaultDay,
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.exams_add_event_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.delete)).assertDoesNotExist()
        val inputs = rule.onAllNodes(hasSetTextAction())
        inputs[0].performTextInput("高等数学期末")
        inputs[1].performTextInput("教四-201")
        rule.onNodeWithText(ctx.getString(R.string.save)).performClick()
        rule.waitForIdle()

        val result = saved
        assertNotNull(result)
        assertEquals("高等数学期末", result?.title)
        assertEquals(LocalDateTime.of(defaultDay, LocalTime.of(9, 0)), result?.start)
        assertEquals(LocalDateTime.of(defaultDay, LocalTime.of(11, 0)), result?.end)
        assertEquals("教四-201", result?.location)
        assertEquals(EventKind.EXAM, result?.kind)
        assertEquals(Source.MANUAL, result?.source)
    }

    @Test
    fun `编辑日程类考试弹窗展示删除按钮并触发删除回调`() {
        val original =
            Event(
                id = "jxfw-exam/202601/2003",
                title = "考试：编译原理",
                start = LocalDateTime.of(2027, 1, 14, 9, 0),
                end = LocalDateTime.of(2027, 1, 14, 11, 0),
                location = "教二-202",
                kind = EventKind.EXAM,
                source = Source.IMPORT,
                updatedAt = 10L,
            )
        var deleted = 0

        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    ExamEventEditSheet(
                        event = original,
                        onDismiss = {},
                        onSave = {},
                        onDelete = { deleted++ },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.delete)).assertIsDisplayed().performClick()
        rule.waitForIdle()

        assertEquals(1, deleted)
    }

    @Test
    fun `考试页点击添加打开新建考试弹窗并保存后立即展示在列表`() {
        app.settings.update { it.copy(unifiedTasks = true) }
        runBlocking { app.repo.load() }
        lateinit var capturedNav: Nav

        rule.setContent {
            val nav = rememberNav()
            capturedNav = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            CompositionLocalProvider(
                LocalApp provides app,
                LocalActions provides actions,
                LocalNav provides nav,
            ) {
                GokeTheme(Settings()) {
                    ExamsScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithContentDescription(ctx.getString(R.string.exams_add_manual)).performClick()
        rule.waitForIdle()

        assertTrue(capturedNav.stack.none { it.route is Route.CourseEdit })
        rule.onNodeWithText(ctx.getString(R.string.exams_add_event_title)).assertIsDisplayed()
        // 日期选「明天」：默认日期为当天 09:00–11:00，过了 11 点会被归入折叠的「已考完」而不可见
        rule.onNodeWithText(ctx.getString(R.string.exams_edit_field_date)).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.tomorrow)).performClick()
        rule.waitForIdle()
        val inputs = rule.onAllNodes(hasSetTextAction())
        inputs[0].performTextInput("离散数学随堂考")
        inputs[1].performTextInput("教三-108")
        rule.onNodeWithText(ctx.getString(R.string.save)).performClick()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value.events.any {
                it.deletedAt == null &&
                    it.title == "离散数学随堂考" &&
                    it.kind == EventKind.EXAM &&
                    it.source == Source.MANUAL
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("离散数学随堂考").assertIsDisplayed()
    }

    @Test
    fun `考试详情弹窗支持提醒快捷入口与直接软删除并可撤销`() {
        val examEvent =
            Event(
                id = "jxfw-exam/202601/3001",
                title = "考试：数据库系统",
                start =
                    LocalDateTime
                        .now()
                        .plusDays(3)
                        .withHour(9)
                        .withMinute(0)
                        .withSecond(0)
                        .withNano(0),
                end =
                    LocalDateTime
                        .now()
                        .plusDays(3)
                        .withHour(11)
                        .withMinute(0)
                        .withSecond(0)
                        .withNano(0),
                location = "教一-305",
                note = "座位号：12",
                kind = EventKind.EXAM,
                source = Source.IMPORT,
                updatedAt = 100L,
            )
        app.settings.update { it.copy(unifiedTasks = true) }
        runBlocking {
            app.repo.load()
            app.repo.commit(
                ChangeSet(
                    id = "seed-exam-delete-3001",
                    description = "seed",
                    source = Source.IMPORT,
                    createdAt = 100L,
                    changes = listOf(Change.Add(examEvent)),
                ),
            )
        }
        lateinit var capturedNav: Nav
        lateinit var capturedActions: Actions

        rule.setContent {
            val nav = rememberNav()
            capturedNav = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            capturedActions = actions
            CompositionLocalProvider(
                LocalApp provides app,
                LocalActions provides actions,
                LocalNav provides nav,
            ) {
                GokeTheme(Settings()) {
                    ExamsScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("数据库系统").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.exams_action_reminders)).assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertEquals(Route.Reminders, capturedNav.stack.lastOrNull()?.route)

        rule.onNodeWithText("数据库系统").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.delete)).assertIsDisplayed().performClick()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value.events
                .firstOrNull { it.id == examEvent.id }
                ?.deletedAt != null &&
                capturedActions.undo != null
        }
        rule.waitForIdle()
        rule.onNodeWithText("数据库系统").assertDoesNotExist()

        rule.runOnIdle { capturedActions.undoNow() }
        rule.waitForIdle()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value.events
                .firstOrNull { it.id == examEvent.id }
                ?.deletedAt == null
        }
        assertNull(
            app.repo.snapshot.value.events
                .firstOrNull { it.id == examEvent.id }
                ?.deletedAt,
        )
    }

    @Test
    fun `编辑日程类考试弹窗内点击删除软删除考试并从列表移除`() {
        val examEvent =
            Event(
                id = "jxfw-exam/202601/3002",
                title = "考试：软件工程",
                start =
                    LocalDateTime
                        .now()
                        .plusDays(4)
                        .withHour(14)
                        .withMinute(0)
                        .withSecond(0)
                        .withNano(0),
                end =
                    LocalDateTime
                        .now()
                        .plusDays(4)
                        .withHour(16)
                        .withMinute(0)
                        .withSecond(0)
                        .withNano(0),
                location = "教二-108",
                kind = EventKind.EXAM,
                source = Source.IMPORT,
                updatedAt = 200L,
            )
        app.settings.update { it.copy(unifiedTasks = true) }
        runBlocking {
            app.repo.load()
            app.repo.commit(
                ChangeSet(
                    id = "seed-exam-edit-delete-3002",
                    description = "seed",
                    source = Source.IMPORT,
                    createdAt = 200L,
                    changes = listOf(Change.Add(examEvent)),
                ),
            )
        }

        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            CompositionLocalProvider(
                LocalApp provides app,
                LocalActions provides actions,
                LocalNav provides nav,
            ) {
                GokeTheme(Settings()) {
                    ExamsScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("软件工程").assertIsDisplayed().performClick()
        rule.waitUntil(5_000) {
            runCatching {
                rule.onNodeWithText(ctx.getString(R.string.exams_action_edit)).assertIsDisplayed()
            }.isSuccess
        }
        rule.onNodeWithText(ctx.getString(R.string.exams_action_edit)).performClick()
        rule.waitUntil(5_000) {
            runCatching {
                rule.onNodeWithText(ctx.getString(R.string.exams_edit_event_title)).assertIsDisplayed()
            }.isSuccess
        }
        rule
            .onNodeWithText(ctx.getString(R.string.delete))
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value.events
                .firstOrNull { it.id == examEvent.id }
                ?.deletedAt != null
        }
        rule.waitForIdle()
        rule.onNodeWithText("软件工程").assertDoesNotExist()
    }
}
