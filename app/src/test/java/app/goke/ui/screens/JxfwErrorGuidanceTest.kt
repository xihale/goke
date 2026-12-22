package app.goke.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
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
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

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
    fun `JxfwErrorGuidance 网络错误显示友好提示 隐藏复制按钮并支持点击重试`() {
        var retryClicks = 0
        val rawExceptionText = "UnknownHostException: Unable to resolve host \"authserver.gdut.edu.cn\""

        rule.setContent {
            GokeTheme(app.settings.flow.value) {
                CompositionLocalProvider(LocalApp provides app) {
                    JxfwErrorGuidance(
                        kind = JxfwException.Kind.NETWORK,
                        raw = rawExceptionText,
                        onRetry = { retryClicks += 1 },
                    )
                }
            }
        }

        rule.onNodeWithText(ctx.getString(R.string.jxfw_err_network)).assertIsDisplayed()
        rule.onNodeWithText(rawExceptionText, substring = true).assertDoesNotExist()
        rule.onNodeWithText(ctx.getString(R.string.error_modal_copy)).assertDoesNotExist()

        rule.onNodeWithText(ctx.getString(R.string.xk_retry)).assertIsDisplayed().performClick()
        assertEquals(1, retryClicks)
    }

    @Test
    fun `JxfwErrorGuidance 协议错误保留原始信息与复制报错按钮`() {
        val rawProtocol = "HTML table structure changed"

        rule.setContent {
            GokeTheme(app.settings.flow.value) {
                CompositionLocalProvider(LocalApp provides app) {
                    JxfwErrorGuidance(
                        kind = JxfwException.Kind.PROTOCOL,
                        raw = rawProtocol,
                        onRetry = {},
                    )
                }
            }
        }

        rule.onNodeWithText(rawProtocol).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.error_modal_copy)).assertIsDisplayed()
    }

    @Test
    fun `GradesErrorBanner 网络错误隐藏复制按钮并触发刷新重试`() {
        var retryClicks = 0
        val state =
            JxfwGradesState(
                lastError = "UnknownHostException: Unable to resolve host \"jxfw.gdut.edu.cn\"",
                lastErrorKind = JxfwException.Kind.NETWORK,
            )

        rule.setContent {
            GokeTheme(app.settings.flow.value) {
                CompositionLocalProvider(LocalApp provides app) {
                    GradesErrorBanner(
                        gradesState = state,
                        onRetry = { retryClicks += 1 },
                        onOpenJxfw = {},
                    )
                }
            }
        }

        rule.onNodeWithText(ctx.getString(R.string.jxfw_err_network)).assertIsDisplayed()
        rule.onNodeWithText("UnknownHostException", substring = true).assertDoesNotExist()
        rule.onNodeWithText(ctx.getString(R.string.error_modal_copy)).assertDoesNotExist()

        rule.onNodeWithText(ctx.getString(R.string.xk_retry)).assertIsDisplayed().performClick()
        assertEquals(1, retryClicks)
    }
}
