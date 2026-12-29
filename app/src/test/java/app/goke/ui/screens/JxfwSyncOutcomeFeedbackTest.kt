package app.goke.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.JxfwAdapter
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.jxfw.JxfwPlan
import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.data.Settings
import app.goke.jxfw.JxfwState
import app.goke.ui.Actions
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class JxfwSyncOutcomeFeedbackTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun runJxfwSyncTest(
        buttonRes: Int,
        fullSyncPlan: JxfwPlan? = null,
        weeklySyncPlan: JxfwPlan? = null,
        assertions: (nav: Nav, feedbackEvents: List<FeedbackEvent>, latestToast: String?) -> Unit,
    ) {
        ShadowToast.reset()
        val feedbackEvents = mutableListOf<FeedbackEvent>()
        app.feedback.onEventPlayedForTest = { feedbackEvents += it }
        val stateFlow = MutableStateFlow(JxfwState(username = "3125000001", term = "202601"))
        var syncInvoked = false
        val fake =
            object : JxfwAdapter by app.jxfw {
                override val isSupported: Boolean = true
                override val state: StateFlow<JxfwState> = stateFlow.asStateFlow()

                override suspend fun fullSync(
                    termCode: String?,
                    forceReset: Boolean,
                    promoteToCurrent: Boolean?,
                ): JxfwPlan {
                    syncInvoked = true
                    return fullSyncPlan
                        ?: JxfwPlan(changeSet = ChangeSet("cs-empty", "sync", Source.IMPORT, 1L))
                }

                override suspend fun weeklySync(auto: Boolean): JxfwPlan? {
                    syncInvoked = true
                    return weeklySyncPlan
                }
            }

        app.setJxfwForTest(fake)
        try {
            val nav = Nav(initialTab = Tab.ME)
            nav.push(Route.Jxfw())
            val actions = Actions(app, app.scope, nav)

            rule.setContent {
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        LocalActions provides actions,
                    ) {
                        JxfwScreen(onBack = { nav.pop() })
                    }
                }
            }
            rule.waitForIdle()

            rule
                .onNodeWithText(ctx.getString(buttonRes))
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(5_000) { syncInvoked }
            rule.waitForIdle()
            ShadowLooper.idleMainLooper()

            assertions(nav, feedbackEvents.toList(), ShadowToast.getTextOfLatestToast())
        } finally {
            app.setJxfwForTest(null)
            app.feedback.onEventPlayedForTest = null
        }
    }

    @Test
    fun diffAppliedFullSyncEmitsSuccessToastAndNavigatesToTimetable() {
        val sem = Semester(id = "sem-1", name = "2026秋", week1Monday = LocalDate.of(2026, 8, 31), updatedAt = 1L)
        val course =
            Course(
                id = "c-1",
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
                        id = "cs-diff",
                        description = "jxfw",
                        source = Source.IMPORT,
                        createdAt = 100L,
                        changes = listOf(Change.Add(sem), Change.Add(course)),
                    ),
                courseCount = 1,
                targetSemesterId = sem.id,
            )

        runJxfwSyncTest(buttonRes = R.string.jxfw_sync_full, fullSyncPlan = plan) { nav, feedbackEvents, toast ->
            assertEquals(listOf(FeedbackEvent.SUCCESS), feedbackEvents)
            assertTrue("Expected diff summary toast, got: $toast", toast != null && toast.contains("课表已更新"))
            assertEquals(Tab.TIMETABLE, nav.tab)
            assertFalse(nav.onRoute)
        }
    }

    @Test
    fun upToDateFullSyncEmitsSuccessAndNoopToast() {
        val plan =
            JxfwPlan(
                changeSet = ChangeSet("cs-noop-full", "jxfw", Source.IMPORT, 100L),
                courseCount = 8,
                examCount = 2,
            )

        runJxfwSyncTest(buttonRes = R.string.jxfw_sync_full, fullSyncPlan = plan) { nav, feedbackEvents, toast ->
            assertEquals(listOf(FeedbackEvent.SUCCESS), feedbackEvents)
            assertEquals(ctx.getString(R.string.jxfw_noop_full_toast), toast)
            assertEquals(Tab.ME, nav.tab)
            assertEquals(Route.Jxfw(), nav.topEntry?.route)
        }
    }

    @Test
    fun upToDateWeeklySyncEmitsSuccessAndWeeklyNoopToast() {
        val plan =
            JxfwPlan(
                changeSet = ChangeSet("cs-noop-week", "jxfw", Source.IMPORT, 100L),
                courseCount = 0,
                examCount = 0,
            )

        runJxfwSyncTest(buttonRes = R.string.jxfw_sync_week, weeklySyncPlan = plan) { nav, feedbackEvents, toast ->
            assertEquals(listOf(FeedbackEvent.SUCCESS), feedbackEvents)
            assertEquals(ctx.getString(R.string.jxfw_noop_weekly_toast), toast)
            assertEquals(Tab.ME, nav.tab)
            assertEquals(Route.Jxfw(), nav.topEntry?.route)
        }
    }

    @Test
    fun zeroCourseEmptyFullSyncSkipsSuccessFeedbackAndShowsWarningToast() {
        val plan =
            JxfwPlan(
                changeSet = ChangeSet("cs-empty-full", "jxfw", Source.IMPORT, 100L),
                courseCount = 0,
                examCount = 0,
            )

        runJxfwSyncTest(buttonRes = R.string.jxfw_sync_full, fullSyncPlan = plan) { nav, feedbackEvents, toast ->
            assertTrue("Expected no SUCCESS feedback on zero-course empty sync", feedbackEvents.isEmpty())
            assertEquals(ctx.getString(R.string.jxfw_empty_sync_toast), toast)
            assertEquals(Tab.ME, nav.tab)
            assertEquals(Route.Jxfw(), nav.topEntry?.route)
        }
    }

    @Test
    fun handleJxfwLoginSuccessSkipsSuccessFeedbackAndNavigationOnZeroCourseEmptyPlan() {
        val nav = Nav(initialTab = Tab.ME)
        nav.push(Route.Jxfw())
        val toasts = mutableListOf<String>()
        val feedback = mutableListOf<FeedbackEvent>()
        val emptyPlan =
            JxfwPlan(
                changeSet = ChangeSet("cs-login-empty", "jxfw", Source.IMPORT, 100L),
                courseCount = 0,
                examCount = 0,
            )

        handleJxfwLoginSuccess(
            beforeSnap = Snapshot(),
            plan = emptyPlan,
            ctx = ctx,
            nav = nav,
            showToast = { toasts += it },
            onFeedback = { feedback += it },
        )

        assertTrue(feedback.isEmpty())
        assertEquals(listOf(ctx.getString(R.string.jxfw_empty_sync_toast)), toasts)
        assertEquals(Tab.ME, nav.tab)
        assertEquals(Route.Jxfw(), nav.topEntry?.route)
    }
}
