package app.goke.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import app.goke.ui.theme.GokeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

/** 考试页「已考完」条目自动查分提醒小图标展示边界测试。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class ExamsGradeCheckIndicatorTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    private val sem =
        Semester(
            id = "sem-1",
            name = "2026-2027 第一学期",
            week1Monday = LocalDate.of(2026, 8, 31),
            totalWeeks = 18,
            updatedAt = 1L,
        )

    private val now = LocalDateTime.of(2027, 1, 20, 10, 0)

    private fun examEvent(
        id: String,
        title: String,
        start: LocalDateTime,
        end: LocalDateTime,
    ): Event =
        Event(
            id = id,
            title = title,
            start = start,
            end = end,
            kind = EventKind.EXAM,
            updatedAt = 1L,
        )

    private fun renderAndExpandFinished(
        snap: Snapshot,
        grades: List<JxfwGrade> = emptyList(),
        loggedIn: Boolean = true,
        autoGradeCheck: Boolean = true,
    ) {
        rule.setContent {
            GokeTheme(Settings()) {
                ExamsContent(
                    snap = snap,
                    now = now,
                    loggedIn = loggedIn,
                    autoGradeCheck = autoGradeCheck,
                    busy = false,
                    grades = grades,
                    manualDeferredKeys = emptySet(),
                    dismissedAutoDeferredKeys = emptySet(),
                    onBack = {},
                    onSync = {},
                    onOpenJxfw = {},
                    onToggleDeferred = {},
                    onEditExam = {},
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.exams_section_finished), substring = true).performClick()
        rule.waitForIdle()
    }

    @Test
    fun `开启开关且考完满7天未出分时展示自动查分小图标`() {
        val snap =
            Snapshot(
                semesters = listOf(sem),
                events =
                    listOf(
                        examEvent(
                            id = "jxfw-exam/202601/1001",
                            title = "考试：数据结构",
                            start = LocalDateTime.of(2027, 1, 10, 9, 0),
                            end = LocalDateTime.of(2027, 1, 10, 11, 0),
                        ),
                    ),
            )
        renderAndExpandFinished(snap = snap, grades = emptyList(), loggedIn = true, autoGradeCheck = true)

        rule.onAllNodesWithContentDescription(ctx.getString(R.string.exams_grade_checking_cd)).assertCountEquals(1)
    }

    @Test
    fun `考完未满7天或已出分或关闭开关时不展示小图标`() {
        val snap =
            Snapshot(
                semesters = listOf(sem),
                events =
                    listOf(
                        // 未满 7 天（5 天前）
                        examEvent(
                            id = "jxfw-exam/202601/1002",
                            title = "考试：操作系统",
                            start = LocalDateTime.of(2027, 1, 15, 9, 0),
                            end = LocalDateTime.of(2027, 1, 15, 11, 0),
                        ),
                        // 满 7 天但已出分
                        examEvent(
                            id = "jxfw-exam/202601/1003",
                            title = "考试：数据结构",
                            start = LocalDateTime.of(2027, 1, 10, 9, 0),
                            end = LocalDateTime.of(2027, 1, 10, 11, 0),
                        ),
                    ),
            )
        val grades =
            listOf(
                JxfwGrade(term = "202601", code = "CS1", name = "数据结构", credit = 3.0, score = "92", gpa = 4.2),
            )
        renderAndExpandFinished(snap = snap, grades = grades, loggedIn = true, autoGradeCheck = true)

        rule.onAllNodesWithContentDescription(ctx.getString(R.string.exams_grade_checking_cd)).assertCountEquals(0)
    }

    @Test
    fun `关闭自动查成绩开关时不展示小图标`() {
        val snap =
            Snapshot(
                semesters = listOf(sem),
                events =
                    listOf(
                        examEvent(
                            id = "jxfw-exam/202601/1004",
                            title = "考试：计算机网络",
                            start = LocalDateTime.of(2027, 1, 10, 9, 0),
                            end = LocalDateTime.of(2027, 1, 10, 11, 0),
                        ),
                    ),
            )
        renderAndExpandFinished(snap = snap, grades = emptyList(), loggedIn = true, autoGradeCheck = false)

        rule.onAllNodesWithContentDescription(ctx.getString(R.string.exams_grade_checking_cd)).assertCountEquals(0)
    }
}
