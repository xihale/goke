package app.goke.ui.components

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.data.Settings
import app.goke.jxfw.JxfwException
import app.goke.ui.LocalApp
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class JxfwErrorBannerTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @Test
    fun `MintErrorBanner renders optional title, subtitle, and 48dp action button`() {
        var clicked = 0

        rule.setContent {
            GokeTheme(Settings()) {
                MintErrorBanner(
                    title = "同步失败",
                    message = "请检查网络连接",
                    subtitle = "连接校园网方可使用",
                    primaryActionLabel = "重试",
                    onPrimaryAction = { clicked++ },
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("同步失败").assertIsDisplayed()
        rule.onNodeWithText("请检查网络连接").assertIsDisplayed()
        rule.onNodeWithText("连接校园网方可使用").assertIsDisplayed()
        val btn = rule.onNodeWithText("重试")
        btn.assertIsDisplayed()
        assertTrue(btn.getUnclippedBoundsInRoot().height >= 48.dp)
        btn.performClick()
        assertEquals(1, clicked)
    }

    @Test
    fun `JxfwErrorBanner shows relogin and retry for CREDENTIALS with 48dp targets`() {
        var retried = 0
        var relogins = 0

        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    JxfwErrorBanner(
                        kind = JxfwException.Kind.CREDENTIALS,
                        raw = "HTTP 401 unauthorized",
                        source = "Exams",
                        onRetry = { retried++ },
                        onOpenJxfw = { relogins++ },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.jxfw_err_credentials)).assertIsDisplayed()
        rule.onAllNodesWithText("HTTP 401", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText(ctx.getString(R.string.error_modal_copy)).assertCountEquals(0)

        val retryNode = rule.onNodeWithText(ctx.getString(R.string.error_banner_retry))
        retryNode.assertIsDisplayed()
        assertTrue(retryNode.getUnclippedBoundsInRoot().height >= 48.dp)
        retryNode.performClick()
        assertEquals(1, retried)

        val reloginNode = rule.onNodeWithText(ctx.getString(R.string.error_banner_relogin))
        reloginNode.assertIsDisplayed()
        assertTrue(reloginNode.getUnclippedBoundsInRoot().height >= 48.dp)
        reloginNode.performClick()
        assertEquals(1, relogins)
    }

    @Test
    fun `JxfwErrorBanner shows CAPTCHA action and optional title`() {
        var captchaClicks = 0

        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    JxfwErrorBanner(
                        kind = JxfwException.Kind.CAPTCHA,
                        raw = "captcha required",
                        source = "Evaluation",
                        title = ctx.getString(R.string.eval_error_title),
                        onRetry = {},
                        onStartCaptcha = { captchaClicks++ },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.eval_error_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.jxfw_err_captcha)).assertIsDisplayed()
        val captchaNode = rule.onNodeWithText(ctx.getString(R.string.jxfw_captcha_action))
        captchaNode.assertIsDisplayed()
        assertTrue(captchaNode.getUnclippedBoundsInRoot().height >= 48.dp)
        captchaNode.performClick()
        assertEquals(1, captchaClicks)
    }

    @Test
    fun `JxfwErrorBanner shows CopyErrorButton for PROTOCOL errors and hides raw technical copy`() {
        val raw = "IllegalStateException: login form html changed"

        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    JxfwErrorBanner(
                        kind = JxfwException.Kind.PROTOCOL,
                        raw = raw,
                        source = "CourseSelection",
                        onRetry = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.error_banner_generic)).assertIsDisplayed()
        rule.onAllNodesWithText("IllegalStateException", substring = true).assertCountEquals(0)
        val copyNode = rule.onNodeWithText(ctx.getString(R.string.error_modal_copy))
        copyNode.assertIsDisplayed()
        assertTrue(copyNode.getUnclippedBoundsInRoot().height >= 48.dp)
    }

    @Test
    fun `JxfwErrorBanner omits relogin action when onOpenJxfw is null`() {
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    JxfwErrorBanner(
                        kind = JxfwException.Kind.SESSION,
                        raw = "session expired",
                        source = "JxfwNotices",
                        onRetry = {},
                        onOpenJxfw = null,
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.error_banner_session_expired)).assertIsDisplayed()
        rule.onAllNodesWithText(ctx.getString(R.string.error_banner_relogin)).assertCountEquals(0)
    }
}
