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
import app.goke.core.campus.JxfwAdapter
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwSliderChallenge
import app.goke.data.Settings
import app.goke.jxfw.JxfwException
import app.goke.jxfw.JxfwGradesState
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

    @Test
    fun `captcha recovery after failed transcript lookup resumes transcript lookup instead of standard refresh`() {
        val app = ctx as GokeApp
        val stateFlow = MutableStateFlow(JxfwState(username = "3125000001", term = "202601"))
        val gradesFlow = MutableStateFlow(JxfwGradesState())
        var refreshCalls = 0
        var transcriptCalls = 0
        var prepareCaptchaCalls = 0

        val fake =
            object : JxfwAdapter by app.jxfw {
                override val isSupported: Boolean = true
                override val state: StateFlow<JxfwState> = stateFlow.asStateFlow()
                override val gradesState: StateFlow<JxfwGradesState> = gradesFlow.asStateFlow()

                override suspend fun refreshGrades(
                    termCode: String,
                    includeBreakdowns: Boolean,
                    includePlan: Boolean,
                ): Result<List<JxfwGrade>> {
                    refreshCalls++
                    return Result.success(emptyList())
                }

                override suspend fun refreshGradesViaTranscript(): Result<List<JxfwGrade>> {
                    transcriptCalls++
                    return if (transcriptCalls == 1) {
                        val err = JxfwException("captcha required", JxfwException.Kind.CAPTCHA)
                        gradesFlow.value =
                            JxfwGradesState(
                                lastError = err.message,
                                lastErrorKind = JxfwException.Kind.CAPTCHA,
                            )
                        Result.failure(err)
                    } else {
                        val grade =
                            JxfwGrade(
                                term = "202502",
                                code = "TMP5799",
                                name = "西方哲学导论",
                                credit = 1.5,
                                score = "91",
                                gpa = 4.1,
                            )
                        gradesFlow.value = JxfwGradesState(grades = listOf(grade))
                        Result.success(listOf(grade))
                    }
                }

                override suspend fun prepareLoginCaptcha(username: String): Result<JxfwSliderChallenge?> {
                    prepareCaptchaCalls++
                    return Result.success(null)
                }
            }

        val field = GokeApp::class.java.getDeclaredField("jxfw").apply { isAccessible = true }
        val prev = field.get(app)
        field.set(app, fake)
        try {
            val nav = Nav(initialTab = Tab.ME)
            nav.push(Route.Grades)
            val actions = Actions(app, app.scope, nav)

            rule.setContent {
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        LocalActions provides actions,
                    ) {
                        GradesScreen(onBack = {})
                    }
                }
            }
            rule.waitForIdle()

            // Trigger transcript lookup -> fails with CAPTCHA
            rule.onNodeWithText(ctx.getString(R.string.me_hub_transcript_title)).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(ctx.getString(R.string.grades_transcript_confirm_action)).performClick()
            rule.waitForIdle()

            assertEquals(1, transcriptCalls)
            assertEquals(0, refreshCalls)

            // Trigger CAPTCHA recovery -> resolves and resumes transcript lookup, not standard refresh
            rule.onNodeWithText(ctx.getString(R.string.jxfw_captcha_action)).performClick()
            rule.waitForIdle()

            assertEquals(1, prepareCaptchaCalls)
            assertEquals(2, transcriptCalls)
            assertEquals(0, refreshCalls)
        } finally {
            field.set(app, prev)
        }
    }
}
