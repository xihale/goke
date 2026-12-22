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
import app.goke.data.Settings
import app.goke.jxfw.JxfwException
import app.goke.jxfw.JxfwGradesState
import app.goke.ui.LocalApp
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class GradesTranscriptTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `logged out transcript action prompts login without triggering lookup`() {
        var loginCalls = 0
        var transcriptCalls = 0

        rule.setContent {
            GokeTheme(Settings()) {
                GradesContent(
                    loggedIn = false,
                    gradesState = JxfwGradesState(),
                    onBack = {},
                    onOpenJxfw = { loginCalls++ },
                    onRefresh = {},
                    onOpenEval = {},
                    onTranscriptLookup = { transcriptCalls++ },
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.me_hub_transcript_title)).performClick()
        rule.waitForIdle()

        assertEquals(1, loginCalls)
        assertEquals(0, transcriptCalls)
        rule.onAllNodesWithText(ctx.getString(R.string.grades_transcript_confirm_note)).assertCountEquals(0)
    }

    @Test
    fun `logged in transcript action shows confirmation sheet before running lookup`() {
        var transcriptCalls = 0

        rule.setContent {
            GokeTheme(Settings()) {
                GradesContent(
                    loggedIn = true,
                    gradesState = JxfwGradesState(),
                    onBack = {},
                    onOpenJxfw = {},
                    onRefresh = {},
                    onOpenEval = {},
                    onTranscriptLookup = { transcriptCalls++ },
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.me_hub_transcript_title)).performClick()
        rule.waitForIdle()

        assertEquals(0, transcriptCalls)
        rule.onAllNodesWithText(ctx.getString(R.string.grades_transcript_confirm_desc)).assertCountEquals(1)
        rule.onAllNodesWithText(ctx.getString(R.string.grades_transcript_confirm_note)).assertCountEquals(1)

        rule.onNodeWithText(ctx.getString(R.string.grades_transcript_confirm_action)).performClick()
        rule.waitForIdle()

        assertEquals(1, transcriptCalls)
    }

    @Test
    fun `transcript loading state renders inline loading banner`() {
        rule.setContent {
            GokeTheme(Settings()) {
                GradesContent(
                    loggedIn = true,
                    gradesState = JxfwGradesState(),
                    transcriptBusy = true,
                    onBack = {},
                    onOpenJxfw = {},
                    onRefresh = {},
                    onOpenEval = {},
                )
            }
        }
        rule.waitForIdle()

        rule.onAllNodesWithText(ctx.getString(R.string.grades_transcript_loading)).assertCountEquals(1)
        rule.onAllNodesWithText(ctx.getString(R.string.grades_transcript_loading_hint)).assertCountEquals(1)
    }

    @Test
    fun `error banner renders retry and login actions`() {
        var retryCalls = 0
        var loginCalls = 0

        rule.setContent {
            CompositionLocalProvider(LocalApp provides (ctx as GokeApp)) {
                GokeTheme(Settings()) {
                    GradesContent(
                        loggedIn = true,
                        gradesState =
                            JxfwGradesState(
                                lastError = "portal timeout",
                                lastErrorKind = JxfwException.Kind.NETWORK,
                            ),
                        onBack = {},
                        onOpenJxfw = { loginCalls++ },
                        onRefresh = {},
                        onOpenEval = {},
                        onRetryError = { retryCalls++ },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.jxfw_retry)).performClick()
        rule.waitForIdle()

        assertEquals(1, retryCalls)
        assertEquals(0, loginCalls)
    }

    @Test
    fun `credentials error banner renders login action`() {
        var loginCalls = 0

        rule.setContent {
            CompositionLocalProvider(LocalApp provides (ctx as GokeApp)) {
                GokeTheme(Settings()) {
                    GradesContent(
                        loggedIn = true,
                        gradesState =
                            JxfwGradesState(
                                lastError = "portal timeout",
                                lastErrorKind = JxfwException.Kind.CREDENTIALS,
                            ),
                        onBack = {},
                        onOpenJxfw = { loginCalls++ },
                        onRefresh = {},
                        onOpenEval = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.grades_relogin_jxfw)).performClick()
        rule.waitForIdle()

        assertEquals(1, loginCalls)
    }
}
