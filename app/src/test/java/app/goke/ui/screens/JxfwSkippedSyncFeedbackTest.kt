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
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast

/** 教务同步返回 skippedReason 时提示与反馈行为单测。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class JxfwSkippedSyncFeedbackTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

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
                .onNodeWithText(ctx.getString(R.string.jxfw_sync_full))
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(5_000) { fullSyncCalled }
            rule.waitForIdle()
            ShadowLooper.idleMainLooper()

            assertEquals(reason, ShadowToast.getTextOfLatestToast())
            assertNotEquals(ctx.getString(R.string.jxfw_done_toast), ShadowToast.getTextOfLatestToast())
            assertEquals(Tab.ME, nav.tab)
            assertEquals(Route.Jxfw(), nav.topEntry?.route)
        } finally {
            app.setJxfwForTest(null)
        }
    }
}
