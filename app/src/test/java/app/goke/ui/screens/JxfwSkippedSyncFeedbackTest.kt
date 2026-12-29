package app.goke.ui.screens

import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.JxfwAdapter
import app.goke.core.change.ChangeSet
import app.goke.core.jxfw.JxfwPlan
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.data.Settings
import app.goke.jxfw.JxfwState
import app.goke.ui.Actions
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast

/** 教务同步返回 skippedReason 或 null 时提示与反馈行为单测。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class JxfwSkippedSyncFeedbackTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private class RecordingHapticView(
        context: Context,
    ) : View(context) {
        var hapticCount = 0

        override fun performHapticFeedback(feedbackConstant: Int): Boolean {
            hapticCount++
            return true
        }
    }

    @Test
    fun `dispatchJxfwSyncFeedback在plan为null时回退展示lastResult且不触发成功反馈`() {
        var successCount = 0
        val toasts = mutableListOf<String>()

        val succeeded =
            dispatchJxfwSyncFeedback(
                plan = null,
                fallbackSkipMessage = "本学期已没有下一周",
                onSuccessFeedback = { successCount++ },
                showToast = { toasts += it },
                successToast = "教务同步完成",
            )

        assertFalse(succeeded)
        assertEquals(0, successCount)
        assertEquals(listOf("本学期已没有下一周"), toasts)
    }

    @Test
    fun `dispatchJxfwSyncFeedback在skippedReason非空时优先展示skippedReason且不触发成功反馈`() {
        var successCount = 0
        val toasts = mutableListOf<String>()
        val plan =
            JxfwPlan(
                changeSet = ChangeSet("cs-skip-helper", "sync", Source.IMPORT, 1L),
                skippedReason = "当前学期为手动课表，已跳过周课表同步",
            )

        val succeeded =
            dispatchJxfwSyncFeedback(
                plan = plan,
                fallbackSkipMessage = "旧提示",
                onSuccessFeedback = { successCount++ },
                showToast = { toasts += it },
                successToast = "教务同步完成",
            )

        assertFalse(succeeded)
        assertEquals(0, successCount)
        assertEquals(listOf("当前学期为手动课表，已跳过周课表同步"), toasts)
    }

    @Test
    fun `dispatchJxfwSyncFeedback在正常完成时触发成功反馈并展示完成提示`() {
        var successCount = 0
        val toasts = mutableListOf<String>()
        val plan =
            JxfwPlan(
                changeSet = ChangeSet("cs-ok-helper", "sync", Source.IMPORT, 1L),
                examCount = 2,
            )

        val succeeded =
            dispatchJxfwSyncFeedback(
                plan = plan,
                fallbackSkipMessage = null,
                onSuccessFeedback = { successCount++ },
                showToast = { toasts += it },
                successToast = "教务同步完成",
            )

        assertTrue(succeeded)
        assertEquals(1, successCount)
        assertEquals(listOf("教务同步完成"), toasts)
    }

    @Test
    fun `handleJxfwLoginSuccess在skippedReason非空时展示原因且不跳转课表`() {
        val nav = Nav(initialTab = Tab.ME)
        nav.push(Route.Jxfw())
        val reason = "教务系统没有返回课程（可能本学期课表尚未发布），已保持原样"
        val plan =
            JxfwPlan(
                changeSet = ChangeSet("cs-skip", "sync", Source.IMPORT, 1L),
                skippedReason = reason,
            )
        val toasts = mutableListOf<String>()

        handleJxfwLoginSuccess(
            beforeSnap = Snapshot(),
            plan = plan,
            ctx = ctx,
            nav = nav,
            showToast = { toasts += it },
        )

        assertEquals(listOf(reason), toasts)
        assertNotEquals(ctx.getString(R.string.jxfw_done_toast), toasts.single())
        assertEquals(Tab.ME, nav.tab)
        assertEquals(Route.Jxfw(), nav.topEntry?.route)
    }

    @Test
    fun `JxfwScreen全量同步被跳过时展示skippedReason而非完成提示`() {
        ShadowToast.reset()
        val reason = "教务系统没有返回课程（可能本学期课表尚未发布），已保持原样"
        val stateFlow = MutableStateFlow(JxfwState(username = "3125000001", term = "202601"))
        var fullSyncCalled = false
        val fake =
            object : JxfwAdapter by app.jxfw {
                override val isSupported: Boolean = true
                override val state: StateFlow<JxfwState> = stateFlow.asStateFlow()

                override suspend fun fullSync(
                    termCode: String?,
                    forceReset: Boolean,
                    promoteToCurrent: Boolean?,
                ): JxfwPlan {
                    fullSyncCalled = true
                    return JxfwPlan(
                        changeSet = ChangeSet("cs-skip-run", "sync", Source.IMPORT, 2L),
                        skippedReason = reason,
                    )
                }
            }

        app.setJxfwForTest(fake)
        try {
            val nav = Nav(initialTab = Tab.ME)
            nav.push(Route.Jxfw())
            val hapticView = RecordingHapticView(ctx)
            val actions = Actions(app, app.scope, nav, viewProvider = { hapticView })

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
                .onNodeWithText(ctx.getString(R.string.jxfw_sync_full))
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(5_000) { fullSyncCalled }
            rule.waitForIdle()
            ShadowLooper.idleMainLooper()

            assertEquals(reason, ShadowToast.getTextOfLatestToast())
            assertNotEquals(ctx.getString(R.string.jxfw_done_toast), ShadowToast.getTextOfLatestToast())
            assertEquals(0, hapticView.hapticCount)
            assertEquals(Tab.ME, nav.tab)
            assertEquals(Route.Jxfw(), nav.topEntry?.route)
        } finally {
            app.setJxfwForTest(null)
        }
    }

    @Test
    fun `JxfwScreen周同步返回skippedReason或null时不触发成功反馈并展示跳过提示`() {
        ShadowToast.reset()
        val reason = ctx.getString(R.string.jxfw_result_semester_over)
        val stateFlow = MutableStateFlow(JxfwState(username = "3125000001", term = "202601", lastFullAt = 1_000L))
        var weeklyCalls = 0
        val fake =
            object : JxfwAdapter by app.jxfw {
                override val isSupported: Boolean = true
                override val state: StateFlow<JxfwState> = stateFlow.asStateFlow()

                override suspend fun weeklySync(auto: Boolean): JxfwPlan? {
                    weeklyCalls++
                    return if (weeklyCalls == 1) {
                        JxfwPlan(
                            changeSet = ChangeSet("cs-weekly-skip", "sync", Source.IMPORT, 3L),
                            skippedReason = reason,
                        )
                    } else {
                        stateFlow.value = stateFlow.value.copy(lastResult = reason)
                        null
                    }
                }
            }

        app.setJxfwForTest(fake)
        try {
            val nav = Nav(initialTab = Tab.ME)
            nav.push(Route.Jxfw())
            val hapticView = RecordingHapticView(ctx)
            val actions = Actions(app, app.scope, nav, viewProvider = { hapticView })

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

            // Case 1: weeklySync returns JxfwPlan with non-null skippedReason
            rule
                .onNodeWithText(ctx.getString(R.string.jxfw_sync_week))
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(5_000) { weeklyCalls == 1 }
            rule.waitForIdle()
            ShadowLooper.idleMainLooper()

            assertEquals(reason, ShadowToast.getTextOfLatestToast())
            assertNotEquals(ctx.getString(R.string.jxfw_done_toast), ShadowToast.getTextOfLatestToast())
            assertEquals(0, hapticView.hapticCount)

            // Case 2: weeklySync returns null and adapter records lastResult
            ShadowToast.reset()
            rule
                .onNodeWithText(ctx.getString(R.string.jxfw_sync_week))
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(5_000) { weeklyCalls == 2 }
            rule.waitForIdle()
            ShadowLooper.idleMainLooper()

            assertEquals(reason, ShadowToast.getTextOfLatestToast())
            assertNotEquals(ctx.getString(R.string.jxfw_done_toast), ShadowToast.getTextOfLatestToast())
            assertEquals(0, hapticView.hapticCount)
        } finally {
            app.setJxfwForTest(null)
        }
    }

    @Test
    fun `ExamsScreen同步返回skippedReason时展示跳过原因且不触发成功反馈或完成提示`() {
        ShadowToast.reset()
        val reason = ctx.getString(R.string.jxfw_result_no_semester)
        val stateFlow = MutableStateFlow(JxfwState(username = "3125000001", term = "202601", lastFullAt = 1_000L))
        var syncExamsCalled = false
        val fake =
            object : JxfwAdapter by app.jxfw {
                override val isSupported: Boolean = true
                override val state: StateFlow<JxfwState> = stateFlow.asStateFlow()

                override suspend fun syncExams(termCode: String?): JxfwPlan {
                    syncExamsCalled = true
                    return JxfwPlan(
                        changeSet = ChangeSet("cs-exams-skip", "sync", Source.IMPORT, 4L),
                        skippedReason = reason,
                    )
                }
            }

        app.setJxfwForTest(fake)
        try {
            val nav = Nav(initialTab = Tab.ME)
            val hapticView = RecordingHapticView(ctx)
            val actions = Actions(app, app.scope, nav, viewProvider = { hapticView })

            rule.setContent {
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        LocalActions provides actions,
                    ) {
                        ExamsScreen(onBack = { nav.pop() })
                    }
                }
            }
            rule.waitForIdle()

            rule
                .onNodeWithContentDescription(ctx.getString(R.string.exams_sync))
                .performClick()
            rule.waitUntil(5_000) { syncExamsCalled }
            rule.waitForIdle()
            ShadowLooper.idleMainLooper()

            assertEquals(reason, ShadowToast.getTextOfLatestToast())
            assertNotEquals(ctx.getString(R.string.jxfw_done_toast), ShadowToast.getTextOfLatestToast())
            assertEquals(0, hapticView.hapticCount)
        } finally {
            app.setJxfwForTest(null)
        }
    }
}
