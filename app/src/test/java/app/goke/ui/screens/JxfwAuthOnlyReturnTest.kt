package app.goke.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.JxfwAdapter
import app.goke.core.jxfw.JxfwPlan
import app.goke.core.jxfw.JxfwSliderChallenge
import app.goke.data.Settings
import app.goke.jxfw.JxfwException
import app.goke.jxfw.JxfwState
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalRouteIsTop
import app.goke.ui.Nav
import app.goke.ui.OnJxfwAuthReturn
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

/** 校园工具页跳转教务「仅登录并返回调用页」模式单测。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class JxfwAuthOnlyReturnTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun withFakeJxfw(
        fake: JxfwAdapter,
        block: () -> Unit,
    ) {
        val field = GokeApp::class.java.getDeclaredField("jxfw").apply { isAccessible = true }
        val prev = field.get(app)
        field.set(app, fake)
        try {
            block()
        } finally {
            field.set(app, prev)
        }
    }

    @Test
    fun `returnToCaller为true时即使已有旧账号元数据也展示登录表单并调用loginOnly返回原页`() {
        val stateFlow = MutableStateFlow(JxfwState(username = "3125000001", term = "202601"))
        var loginCalled = false
        var loginOnlyArgs: Pair<String, String>? = null
        val fake =
            object : JxfwAdapter by app.jxfw {
                override val isSupported: Boolean = true
                override val state: StateFlow<JxfwState> = stateFlow.asStateFlow()

                override suspend fun prepareLoginCaptcha(username: String): Result<JxfwSliderChallenge?> = Result.success(null)

                override suspend fun login(
                    username: String,
                    password: String,
                    termCode: String?,
                ): JxfwPlan {
                    loginCalled = true
                    error("login() must not be called in returnToCaller mode")
                }

                override suspend fun loginOnly(
                    username: String,
                    password: String,
                ) {
                    loginOnlyArgs = username to password
                }
            }

        withFakeJxfw(fake) {
            val nav = Nav(initialTab = Tab.ME)
            nav.push(Route.Grades)
            nav.push(Route.Jxfw(returnToCaller = true))
            val actions = Actions(app, app.scope, nav)

            rule.setContent {
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        LocalActions provides actions,
                    ) {
                        JxfwScreen(onBack = { nav.pop() }, returnToCaller = true)
                    }
                }
            }
            rule.waitForIdle()

            // 显示登录表单与「登录教务」按钮，而非已登录账号面板
            rule.onNodeWithText(ctx.getString(R.string.jxfw_card_bind_action)).assertIsDisplayed()
            assertTrue(rule.onAllNodesWithText(ctx.getString(R.string.jxfw_sync_full)).fetchSemanticsNodes().isEmpty())

            // 输入密码并提交（学号已由旧元数据预填）
            rule.onAllNodes(hasSetTextAction())[1].performTextInput("secret123")
            rule.onNodeWithText(ctx.getString(R.string.jxfw_card_bind_action)).performClick()

            rule.waitUntil(5_000) { nav.topEntry?.route == Route.Grades }

            assertFalse(loginCalled)
            assertEquals("3125000001" to "secret123", loginOnlyArgs)
            assertEquals(Tab.ME, nav.tab)
            assertEquals(Route.Grades, nav.topEntry?.route)
            assertEquals(1, nav.jxfwAuthTick)
        }
    }

    @Test
    fun `仅登录失败时不弹栈也不递增认证计数`() {
        val stateFlow = MutableStateFlow(JxfwState())
        val fake =
            object : JxfwAdapter by app.jxfw {
                override val isSupported: Boolean = true
                override val state: StateFlow<JxfwState> = stateFlow.asStateFlow()

                override suspend fun prepareLoginCaptcha(username: String): Result<JxfwSliderChallenge?> = Result.success(null)

                override suspend fun loginOnly(
                    username: String,
                    password: String,
                ) {
                    val err = JxfwException("bad credentials", JxfwException.Kind.CREDENTIALS)
                    stateFlow.value = stateFlow.value.copy(lastError = err.message, lastErrorKind = err.kind)
                    throw err
                }
            }

        withFakeJxfw(fake) {
            val nav = Nav(initialTab = Tab.ME)
            nav.push(Route.Exams)
            nav.push(Route.Jxfw(returnToCaller = true))
            val actions = Actions(app, app.scope, nav)

            rule.setContent {
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        LocalActions provides actions,
                    ) {
                        JxfwScreen(onBack = { nav.pop() }, returnToCaller = true)
                    }
                }
            }
            rule.waitForIdle()

            rule.onAllNodes(hasSetTextAction())[0].performTextInput("3125000002")
            rule.onAllNodes(hasSetTextAction())[1].performTextInput("wrong")
            rule.onNodeWithText(ctx.getString(R.string.jxfw_card_bind_action)).performClick()

            rule.waitUntil(5_000) { stateFlow.value.lastErrorKind == JxfwException.Kind.CREDENTIALS }

            assertEquals(Tab.ME, nav.tab)
            assertEquals(Route.Jxfw(returnToCaller = true), nav.topEntry?.route)
            assertEquals(0, nav.jxfwAuthTick)
        }
    }

    @Test
    fun `OnJxfwAuthReturn在初始进入与取消返回时不触发，仅在认证成功重获焦点后触发一次`() {
        val nav = Nav(initialTab = Tab.ME)
        var isTop by mutableStateOf(true)
        var refreshCount = 0

        rule.setContent {
            CompositionLocalProvider(
                LocalNav provides nav,
                LocalRouteIsTop provides isTop,
            ) {
                OnJxfwAuthReturn(nav = nav) { refreshCount++ }
            }
        }
        rule.waitForIdle()
        assertEquals(0, refreshCount)

        // 模拟压入登录页后用户取消返回：tick 不变，不应触发刷新
        isTop = false
        rule.waitForIdle()
        isTop = true
        rule.waitForIdle()
        assertEquals(0, refreshCount)

        // 模拟压入登录页并认证成功返回：后台期间不触发，重获焦点后触发一次
        isTop = false
        rule.waitForIdle()
        nav.jxfwAuthTick++
        rule.waitForIdle()
        assertEquals(0, refreshCount)

        isTop = true
        rule.waitForIdle()
        assertEquals(1, refreshCount)
    }
}
