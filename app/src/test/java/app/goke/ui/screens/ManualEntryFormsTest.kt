package app.goke.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.parcel.ParcelInfo
import app.goke.data.Settings
import app.goke.notify.ParcelTasks
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

/** Android 考试页手动添加入口与快递页手动录入表单测试。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class ManualEntryFormsTest {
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

    @Test
    fun `activeExamInitialWeek returns week only inside current semester`() {
        val snap = Snapshot(semesters = listOf(sem))
        assertEquals(1, activeExamInitialWeek(snap, LocalDate.of(2026, 9, 2)))
        assertEquals(3, activeExamInitialWeek(snap, LocalDate.of(2026, 9, 15)))
        assertNull(activeExamInitialWeek(snap, LocalDate.of(2026, 8, 30)))
        assertNull(activeExamInitialWeek(snap, LocalDate.of(2027, 2, 1)))
        assertNull(activeExamInitialWeek(Snapshot(), LocalDate.of(2026, 9, 2)))
    }

    @Test
    fun `ExamsContent exposes top-bar add button and empty-state manual exam action without jxfw login`() {
        var addClicks = 0
        rule.setContent {
            GokeTheme(Settings()) {
                ExamsContent(
                    snap = Snapshot(semesters = listOf(sem)),
                    now = LocalDateTime.of(2026, 9, 15, 10, 0),
                    loggedIn = false,
                    busy = false,
                    grades = emptyList(),
                    manualDeferredKeys = emptySet(),
                    dismissedAutoDeferredKeys = emptySet(),
                    onBack = {},
                    onSync = {},
                    onOpenJxfw = {},
                    onToggleDeferred = {},
                    onEditExam = {},
                    onAddExam = { addClicks++ },
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithContentDescription(ctx.getString(R.string.exams_add_manual)).performClick()
        rule.onNodeWithText(ctx.getString(R.string.exams_add_manual)).performClick()
        rule.waitForIdle()

        assertEquals(2, addClicks)
    }

    @Test
    fun `ManualParcelCard validates required inputs, builds redacted PARCEL task, and clears form`() {
        var submitted: ParcelInfo? = null
        rule.setContent {
            GokeTheme(Settings()) {
                ManualParcelCard(onAdd = { submitted = it })
            }
        }
        rule.waitForIdle()

        val addButton = rule.onNodeWithText(ctx.getString(R.string.parcel_add_task))
        val inputs = rule.onAllNodes(hasSetTextAction())
        addButton.assertIsNotEnabled()

        inputs[0].performTextInput(" 4-2-1086 ")
        addButton.assertIsNotEnabled()

        inputs[1].performTextInput(" 东门菜鸟驿站 ")
        inputs[2].performTextInput("联系 13800138000 运单 123456789012")
        addButton.assertIsEnabled()

        addButton.performClick()
        rule.waitForIdle()

        val info = requireNotNull(submitted)
        assertEquals("4-2-1086", info.code)
        assertEquals("东门菜鸟驿站", info.place)
        assertEquals("manual", info.ruleId)

        val task = ParcelTasks.build(ctx, info)
        assertEquals(Source.PARCEL, task.source)
        assertTrue(task.title.contains("4-2-1086"))
        assertTrue(task.title.contains("东门菜鸟驿站"))
        assertTrue(task.note.contains("[手机号]"))
        assertTrue(task.note.contains("[长数字]"))

        // Form fields are reset after submit so the button is disabled again.
        addButton.assertIsNotEnabled()
    }
}
