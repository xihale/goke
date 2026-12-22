package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.CellKind
import app.goke.core.agenda.TimetableCell
import app.goke.core.model.Course
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.time.SemesterCalendar
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.ui.components.CourseSheet
import app.goke.ui.screens.SelectedEmptySlot
import app.goke.ui.screens.WeekGrid
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class SlotPopoverAndCourseSheetTest {
    @get:Rule val rule = createComposeRule()

    private val periods =
        listOf(
            PeriodTime(1, LocalTime.of(8, 30), LocalTime.of(9, 15)),
            PeriodTime(2, LocalTime.of(9, 20), LocalTime.of(10, 5)),
            PeriodTime(3, LocalTime.of(10, 25), LocalTime.of(11, 10)),
            PeriodTime(4, LocalTime.of(11, 15), LocalTime.of(12, 0)),
            PeriodTime(5, LocalTime.of(13, 50), LocalTime.of(14, 35)),
            PeriodTime(6, LocalTime.of(14, 40), LocalTime.of(15, 25)),
            PeriodTime(7, LocalTime.of(15, 30), LocalTime.of(16, 15)),
            PeriodTime(8, LocalTime.of(16, 30), LocalTime.of(17, 15)),
        )

    private val sem =
        Semester(
            id = "sem-test",
            name = "2026 秋季",
            week1Monday = LocalDate.of(2026, 9, 7),
            totalWeeks = 18,
            periods = periods,
        )

    private val cal = SemesterCalendar(sem)

    private val sampleCourse =
        Course(
            id = "c-1",
            semesterId = sem.id,
            name = "高等数学",
            room = "教二-204",
            teacher = "张教授",
            dayOfWeek = 1,
            startPeriod = 1,
            endPeriod = 2,
            weeks = (1..16).toSet(),
            colorIndex = 0,
        )

    private val secondCourse =
        Course(
            id = "c-2",
            semesterId = sem.id,
            name = "数据结构与算法",
            room = "实验楼-408",
            teacher = "李老师",
            dayOfWeek = 3,
            startPeriod = 3,
            endPeriod = 4,
            weeks = (1..16).toSet(),
            colorIndex = 2,
        )

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        val file = File(dir, "$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", file.exists() && file.length() > 10_000L)
    }

    @Test
    fun weekGridInlinePopoverRendersAndDispatchesCourseAndTodoActions() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val monday = cal.dateOf(1, 1)
        val wednesday = cal.dateOf(1, 3)
        val cells =
            listOf(
                TimetableCell(
                    CourseOccurrence(
                        course = sampleCourse,
                        week = 1,
                        originalWeek = 1,
                        date = monday,
                        start = monday.atTime(8, 30),
                        end = monday.atTime(10, 5),
                        startPeriod = 1,
                        endPeriod = 2,
                        room = sampleCourse.room,
                        rescheduled = false,
                    ),
                    CellKind.NORMAL,
                ),
                TimetableCell(
                    CourseOccurrence(
                        course = secondCourse,
                        week = 1,
                        originalWeek = 1,
                        date = wednesday,
                        start = wednesday.atTime(10, 25),
                        end = wednesday.atTime(12, 0),
                        startPeriod = 3,
                        endPeriod = 4,
                        room = secondCourse.room,
                        rescheduled = false,
                    ),
                    CellKind.NORMAL,
                ),
            )
        val slot = SelectedEmptySlot(week = 1, dow = 2, period = 3)
        var addedCourseSlot: SelectedEmptySlot? = null
        var addedTodoSlot: SelectedEmptySlot? = null

        val lightSettings = Settings(darkMode = DarkMode.LIGHT)
        rule.setContent {
            val nav = remember { Nav() }
            val scope = rememberCoroutineScope()
            val actions = remember(app, scope, nav) { Actions(app, scope, nav) }
            val scroll = rememberScrollState()
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalActions provides actions,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                ) {
                    WeekGrid(
                        sem = sem,
                        cal = cal,
                        week = 1,
                        currentWeek = 1,
                        today = monday,
                        nowState = remember { mutableStateOf(monday.atTime(9, 0)) },
                        cells = cells,
                        blocks = emptyList(),
                        defaultBlockMinutes = 60,
                        showTeacher = true,
                        gridWidth = 411.dp,
                        scroll = scroll,
                        periods = periods,
                        selectedEmptySlot = slot,
                        onAddCourseAtSlot = { addedCourseSlot = it },
                        onAddTodoAtSlot = { addedTodoSlot = it },
                    )
                }
            }
        }

        val addCourseLabel = app.getString(R.string.timetable_slot_add_course)
        val addTodoLabel = app.getString(R.string.timetable_slot_add_todo)
        rule.onNodeWithText(addCourseLabel).assertIsDisplayed()
        rule.onNodeWithText(addTodoLabel).assertIsDisplayed()
        saveShot("slot_popover_and_drag_cues")

        rule.onNodeWithText(addCourseLabel).performClick()
        assertEquals(slot, addedCourseSlot)

        rule.onNodeWithText(addTodoLabel).performClick()
        assertEquals(slot, addedTodoSlot)
    }

    @Test
    fun sharedCourseSheetOpensReschedulePanelDirectlyWithoutGridPicker() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val monday = cal.dateOf(2, 1)
        val occ =
            CourseOccurrence(
                course = sampleCourse,
                week = 2,
                originalWeek = 2,
                date = monday,
                start = monday.atTime(8, 30),
                end = monday.atTime(10, 5),
                startPeriod = 1,
                endPeriod = 2,
                room = sampleCourse.room,
                rescheduled = false,
            )
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(sampleCourse, secondCourse),
            )
        val lightSettings = Settings(darkMode = DarkMode.LIGHT)

        rule.setContent {
            val nav = remember { Nav() }
            val scope = rememberCoroutineScope()
            val actions = remember(app, scope, nav) { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalActions provides actions,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                ) {
                    CourseSheet(
                        cell = TimetableCell(occ, CellKind.NORMAL),
                        sem = sem,
                        snap = snap,
                        cal = cal,
                        nowState = remember { mutableStateOf(LocalDateTime.of(monday, LocalTime.of(8, 0))) },
                        today = monday,
                        onDismiss = {},
                    )
                }
            }
        }

        rule.onNodeWithText(sampleCourse.name).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.cancel_class_this_week)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.reschedule)).assertIsDisplayed()

        rule.onNodeWithText(app.getString(R.string.reschedule)).performClick()
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.reschedule_confirm)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.weekday_label)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.start_period)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.course_end_period)).assertIsDisplayed()
        saveShot("shared_course_sheet_reschedule")
    }
}
