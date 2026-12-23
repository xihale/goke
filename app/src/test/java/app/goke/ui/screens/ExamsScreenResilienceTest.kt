package app.goke.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.ExamEntry
import app.goke.core.agenda.ExamSourceKind
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.data.Settings
import app.goke.jxfw.JxfwException
import app.goke.ui.LocalApp
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

/** 考试页同步错误引导、验证码恢复入口与日程类考试编辑测试。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class ExamsScreenResilienceTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private val sem =
        Semester(
            id = "sem-1",
            name = "2026-2027 第一学期",
            week1Monday = LocalDate.of(2026, 8, 31),
            totalWeeks = 18,
            updatedAt = 1L,
        )

    private val now = LocalDateTime.of(2027, 1, 5, 10, 0)

    @Test
    fun `同步发生网络错误时展示错误引导并支持点击重试`() {
        var retried = 0
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    ExamsContent(
                        snap = Snapshot(semesters = listOf(sem)),
                        now = now,
                        loggedIn = true,
                        busy = false,
                        grades = emptyList(),
                        manualDeferredKeys = emptySet(),
                        dismissedAutoDeferredKeys = emptySet(),
                        onBack = {},
                        onSync = { retried++ },
                        onOpenJxfw = {},
                        onToggleDeferred = {},
                        onEditExam = {},
                        syncError = "UnknownHostException: authserver.gdut.edu.cn",
                        syncErrorKind = JxfwException.Kind.NETWORK,
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.jxfw_err_network)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.jxfw_retry)).assertIsDisplayed().performClick()
        assertEquals(1, retried)
    }

    @Test
    fun `同步触发滑块验证码时展示验证入口并回调恢复流程`() {
        var captchaStarted = 0
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    ExamsContent(
                        snap = Snapshot(semesters = listOf(sem)),
                        now = now,
                        loggedIn = true,
                        busy = false,
                        grades = emptyList(),
                        manualDeferredKeys = emptySet(),
                        dismissedAutoDeferredKeys = emptySet(),
                        onBack = {},
                        onSync = {},
                        onOpenJxfw = {},
                        onToggleDeferred = {},
                        onEditExam = {},
                        syncError = "captcha required",
                        syncErrorKind = JxfwException.Kind.CAPTCHA,
                        onStartCaptcha = { captchaStarted++ },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.jxfw_err_captcha)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.jxfw_captcha_action)).assertIsDisplayed().performClick()
        assertEquals(1, captchaStarted)
    }

    @Test
    fun `日程类考试详情页展示编辑按钮并可触发编辑回调`() {
        var edited: ExamEntry? = null
        val snap =
            Snapshot(
                semesters = listOf(sem),
                events =
                    listOf(
                        Event(
                            id = "jxfw-exam/202601/2001",
                            title = "考试：计算机网络",
                            start = LocalDateTime.of(2027, 1, 10, 9, 0),
                            end = LocalDateTime.of(2027, 1, 10, 11, 0),
                            location = "教二-301",
                            note = "座位号：18",
                            kind = EventKind.EXAM,
                            source = Source.IMPORT,
                            updatedAt = 1L,
                        ),
                    ),
            )

        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    ExamsContent(
                        snap = snap,
                        now = now,
                        loggedIn = true,
                        busy = false,
                        grades = emptyList(),
                        manualDeferredKeys = emptySet(),
                        dismissedAutoDeferredKeys = emptySet(),
                        onBack = {},
                        onSync = {},
                        onOpenJxfw = {},
                        onToggleDeferred = {},
                        onEditExam = { edited = it },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("计算机网络").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.exams_action_edit)).assertIsDisplayed().performClick()
        rule.waitForIdle()

        assertNotNull(edited)
        assertEquals(ExamSourceKind.EVENT, edited?.sourceKind)
        assertEquals("jxfw-exam/202601/2001", edited?.sourceId)
    }

    @Test
    fun `编辑日程类考试保留原标识与类型并更新字段`() {
        val original =
            Event(
                id = "jxfw-exam/202601/2002",
                title = "考试：操作系统",
                start = LocalDateTime.of(2027, 1, 12, 14, 0),
                end = LocalDateTime.of(2027, 1, 12, 16, 0),
                location = "教一-101",
                note = "座位号：08",
                kind = EventKind.EXAM,
                source = Source.IMPORT,
                updatedAt = 10L,
            )
        var saved: Event? = null

        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    ExamEventEditSheet(
                        event = original,
                        onDismiss = {},
                        onSave = { saved = it },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("教一-101").performTextReplacement("教三-405")
        rule.onNodeWithText(ctx.getString(R.string.save)).performClick()
        rule.waitForIdle()

        val result = saved
        assertNotNull(result)
        assertEquals(original.id, result?.id)
        assertEquals(EventKind.EXAM, result?.kind)
        assertEquals(Source.IMPORT, result?.source)
        assertEquals("教三-405", result?.location)
        assertEquals(original.title, result?.title)
        assertEquals(original.note, result?.note)
    }
}
