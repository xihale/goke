package app.goke.ui.screens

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
import app.goke.jxfw.JxfwGradesState
import app.goke.ui.LocalApp
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class JxfwErrorGuidanceTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @Test
    fun `isUnexpectedJxfwError 排除 NETWORK 保留 PROTOCOL 与 OTHER`() {
        assertFalse(isUnexpectedJxfwError(JxfwException.Kind.NETWORK))
        assertFalse(isUnexpectedJxfwError(JxfwException.Kind.CREDENTIALS))
        assertFalse(isUnexpectedJxfwError(JxfwException.Kind.CAPTCHA))
        assertFalse(isUnexpectedJxfwError(JxfwException.Kind.SMS))
        assertFalse(isUnexpectedJxfwError(JxfwException.Kind.SESSION))
        assertFalse(isUnexpectedJxfwError(JxfwException.Kind.BLOCKED))
        assertFalse(isUnexpectedJxfwError(JxfwException.Kind.UNSUPPORTED))
        assertTrue(isUnexpectedJxfwError(JxfwException.Kind.PROTOCOL))
        assertTrue(isUnexpectedJxfwError(JxfwException.Kind.OTHER))
        assertTrue(isUnexpectedJxfwError(null))
    }

    @Test
    fun `网络异常显示校园网与VPN提示并隐藏复制按钮且可一键重试`() {
        var retried = 0
        val raw = "UnknownHostException: Unable to resolve host \"authserver.gdut.edu.cn\""

        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    JxfwErrorGuidance(
                        kind = JxfwException.Kind.NETWORK,
                        raw = raw,
                        onRetry = { retried++ },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.jxfw_err_network)).assertIsDisplayed()
        rule.onAllNodesWithText(raw, substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("UnknownHostException", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText(ctx.getString(R.string.error_modal_copy)).assertCountEquals(0)

        val retryNode = rule.onNodeWithText(ctx.getString(R.string.jxfw_retry))
        retryNode.assertIsDisplayed()
        assertTrue(retryNode.getUnclippedBoundsInRoot().height >= 48.dp)
        retryNode.performClick()
        assertEquals(1, retried)
    }

    @Test
    fun `协议异常仍保留复制错误按钮且不显示网络重试按钮`() {
        val raw = "login form html changed unexpectedly"

        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    JxfwErrorGuidance(
                        kind = JxfwException.Kind.PROTOCOL,
                        raw = raw,
                        onRetry = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(raw).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.error_modal_copy)).assertIsDisplayed()
        rule.onAllNodesWithText(ctx.getString(R.string.jxfw_retry)).assertCountEquals(0)
    }

    @Test
    fun `成绩页网络错误横幅支持一键重试`() {
        var retried = 0
        val state =
            JxfwGradesState(
                lastError = "UnknownHostException: authserver.gdut.edu.cn",
                lastErrorKind = JxfwException.Kind.NETWORK,
            )

        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    GradesErrorBanner(
                        gradesState = state,
                        onOpenJxfw = {},
                        onRetry = { retried++ },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.jxfw_err_network)).assertIsDisplayed()
        rule.onAllNodesWithText("UnknownHostException", substring = true).assertCountEquals(0)
        rule.onNodeWithText(ctx.getString(R.string.jxfw_retry)).performClick()
        assertEquals(1, retried)
    }
}
