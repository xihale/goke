package app.goke.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.jxfw.JxfwPlan
import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.data.Settings
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** 教务首次登录直达课表与今日空状态导入快捷入口测试。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class TimetableImportRoutingTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @Test
    fun `登录成功且导入课程时提示并切回课表根页`() {
        val sem =
            Semester(
                id = "sem-1",
                name = "2026-2027 第一学期",
                week1Monday = LocalDate.of(2026, 8, 31),
                updatedAt = 1L,
            )
        val course =
            Course(
                id = "jxfw-course/202601/1",
                semesterId = sem.id,
                name = "高等数学",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                source = Source.IMPORT,
                updatedAt = 1L,
            )
        val plan =
            JxfwPlan(
                changeSet =
                    ChangeSet(
                        id = "cs-1",
                        description = "jxfw",
                        source = Source.IMPORT,
                        createdAt = 100L,
                        changes = listOf(Change.Add(sem), Change.Add(course)),
                    ),
                courseCount = 1,
            )
        val nav = Nav(initialTab = Tab.TODAY)
        nav.push(Route.Jxfw())
        val toasts = mutableListOf<String>()

        handleJxfwLoginSuccess(
            beforeSnap = Snapshot(),
            plan = plan,
            ctx = ctx,
            nav = nav,
            showToast = { toasts += it },
        )

        assertEquals(Tab.TIMETABLE, nav.tab)
        assertFalse(nav.onRoute)
        assertEquals(1, toasts.size)
    }

    @Test
    fun `教务返回零课程并带skippedReason时不自动跳转`() {
        val plan =
            JxfwPlan(
                changeSet = ChangeSet(id = "cs-empty", description = "jxfw", source = Source.IMPORT, createdAt = 100L),
                skippedReason = "empty",
            )
        val nav = Nav(initialTab = Tab.TODAY)
        nav.push(Route.Jxfw())
        val toasts = mutableListOf<String>()

        handleJxfwLoginSuccess(
            beforeSnap = Snapshot(),
            plan = plan,
            ctx = ctx,
            nav = nav,
            showToast = { toasts += it },
        )

        assertEquals(Tab.TODAY, nav.tab)
        assertTrue(nav.onRoute)
        assertEquals(Route.Jxfw(), nav.topEntry?.route)
        assertEquals(listOf("empty"), toasts)
    }

    @Test
    fun `仅登录模式成功后只弹栈返回调用页，保留原Tab与栈底页面并递增认证计数`() {
        val nav = Nav(initialTab = Tab.ME)
        nav.push(Route.Grades)
        nav.push(Route.Jxfw(returnToCaller = true))
        val toasts = mutableListOf<String>()

        handleJxfwLoginSuccess(
            beforeSnap = Snapshot(),
            plan = null,
            ctx = ctx,
            nav = nav,
            showToast = { toasts += it },
            returnToCaller = true,
        )

        assertEquals(Tab.ME, nav.tab)
        assertTrue(nav.onRoute)
        assertEquals(Route.Grades, nav.topEntry?.route)
        assertEquals(1, nav.jxfwAuthTick)
        assertEquals(listOf(ctx.getString(R.string.jxfw_login_done_toast)), toasts)
    }

    @Test
    fun `今日空状态在无课时显示导入教务课表并可跳转，有课后隐藏`() {
        runBlocking { app.repo.ready.first { it } }
        val nav = Nav(initialTab = Tab.TODAY)
        val actions = Actions(app, app.scope, nav)

        rule.setContent {
            GokeTheme(Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalActions provides actions,
                ) {
                    TodayScreen()
                }
            }
        }
        rule.waitForIdle()

        val importLabel = ctx.getString(R.string.today_import_jxfw)
        rule.onNodeWithText(importLabel).performClick()
        rule.waitForIdle()
        assertEquals(Route.Jxfw(), nav.topEntry?.route)

        // 导入一个学期和一门课（排在远期周次，今日依然为空），应隐藏「导入教务课表」入口
        val sem =
            Semester(
                id = "sem-today-test",
                name = "2026-2027 第一学期",
                week1Monday = LocalDate.now().plusWeeks(10),
                totalWeeks = 20,
                updatedAt = 2L,
            )
        val course =
            Course(
                id = "course-today-test",
                semesterId = sem.id,
                name = "线性代数",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                source = Source.IMPORT,
                updatedAt = 2L,
            )
        runBlocking {
            app.repo.commit(
                ChangeSet(
                    id = "cs-seed-today",
                    description = "seed",
                    source = Source.IMPORT,
                    createdAt = 2L,
                    changes = listOf(Change.Add(sem), Change.Add(course)),
                ),
            )
        }
        rule.waitForIdle()

        rule.onAllNodesWithText(importLabel).assertCountEquals(0)
    }
}
