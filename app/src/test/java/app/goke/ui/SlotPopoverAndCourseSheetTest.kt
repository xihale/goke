package app.goke.ui

import android.graphics.Bitmap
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
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.CellKind
import app.goke.core.agenda.TimetableCell
import app.goke.core.change.Edits
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.DayScheduleOverride
import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.model.ExceptionType
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.time.SemesterCalendar
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.ui.components.CourseSheet
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

    @Test
    fun dayOverrideMovedCourseShowsHintAndRevertsSemesterOverrideWithUndo() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val wedWeek5 = cal.dateOf(5, 3)
        val satWeek5 = cal.dateOf(5, 6)
        val ov =
            DayScheduleOverride(
                id = "ov-national-day",
                mode = DayScheduleOverrideMode.MOVE,
                sourceDate = wedWeek5,
                targetDate = satWeek5,
                label = "国庆调休",
            )
        val semWithOv = sem.copy(dayOverrides = listOf(ov))
        runBlocking {
            app.repo.ready.first { it }
            val cur = app.repo.snapshot.value
            app.repo.commit(Edits.save(cur, semWithOv, "seed sem", System.currentTimeMillis()))
            val afterSem = app.repo.snapshot.value
            app.repo.commit(Edits.save(afterSem, secondCourse, "seed course", System.currentTimeMillis()))
        }
        val seededSnap = app.repo.snapshot.value
        val occ =
            CourseExpander
                .occurrences(semWithOv, seededSnap.courses, seededSnap.exceptions, satWeek5, satWeek5)
                .single { it.course.id == secondCourse.id }
        assertEquals(ov.id, occ.dayOverrideId)

        var jumpedWeek: Int? = null
        var dismissed = false
        lateinit var capturedActions: Actions
        val lightSettings = Settings(darkMode = DarkMode.LIGHT)

        rule.setContent {
            val nav = remember { Nav() }
            val scope = rememberCoroutineScope()
            val actions = remember(app, scope, nav) { Actions(app, scope, nav) }
            capturedActions = actions
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalActions provides actions,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                ) {
                    CourseSheet(
                        cell = TimetableCell(occ, CellKind.NORMAL),
                        sem = semWithOv,
                        snap = seededSnap,
                        cal = cal,
                        nowState = remember { mutableStateOf(LocalDateTime.of(satWeek5, LocalTime.of(8, 0))) },
                        today = satWeek5,
                        onJumpToWeek = { jumpedWeek = it },
                        onDismiss = { dismissed = true },
                    )
                }
            }
        }
        rule.waitForIdle()

        val expectedHint =
            app.getString(R.string.course_day_override_from_hint_labeled, app.fullDate(wedWeek5), "国庆调休")
        rule.onNodeWithText(expectedHint).assertIsDisplayed()
        val revertBtn = rule.onNodeWithText(app.getString(R.string.course_day_override_revert))
        revertBtn.assertIsDisplayed()
        saveShot("course_sheet_day_override")

        revertBtn.performClick()
        // Nav.commit runs repo.commit + undo-assignment inside one scope.launch: repo state can be
        // visible before `undo` is assigned, so wait for BOTH before asserting.
        rule.waitUntil(5_000L) {
            app.repo.snapshot.value.semesters
                .firstOrNull { it.id == semWithOv.id }
                ?.dayOverrides
                ?.none { it.id == ov.id } == true &&
                capturedActions.undo?.text == app.getString(R.string.day_override_reverted_toast)
        }

        assertEquals(5, jumpedWeek)
        assertTrue(dismissed)
        assertEquals(app.getString(R.string.day_override_reverted_toast), capturedActions.undo?.text)

        // Verify the committed ChangeSet is undoable and restores the override.
        runBlocking { app.repo.undo() }
        val restoredSem =
            app.repo.snapshot.value.semesters
                .first { it.id == semWithOv.id }
        assertTrue(restoredSem.dayOverrides.any { it.id == ov.id })
    }

    @Test
    fun perCourseExceptionRescheduleRestoresOnlyExceptionAndKeepsDayOverrides() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val wedWeek5 = cal.dateOf(5, 3)
        val satWeek5 = cal.dateOf(5, 6)
        val unrelatedOv =
            DayScheduleOverride(
                id = "ov-other",
                mode = DayScheduleOverrideMode.MOVE,
                sourceDate = wedWeek5,
                targetDate = satWeek5,
                label = "国庆调休",
            )
        val semWithOv = sem.copy(dayOverrides = listOf(unrelatedOv))
        val ex =
            CourseException(
                id = "ex-single",
                courseId = sampleCourse.id,
                week = 2,
                type = ExceptionType.RESCHEDULE,
                newWeek = 2,
                newDayOfWeek = 4,
                newStartPeriod = 5,
                newEndPeriod = 6,
            )
        runBlocking {
            app.repo.ready.first { it }
            val cur = app.repo.snapshot.value
            app.repo.commit(Edits.save(cur, semWithOv, "seed sem", System.currentTimeMillis()))
            val s1 = app.repo.snapshot.value
            app.repo.commit(Edits.save(s1, sampleCourse, "seed course", System.currentTimeMillis()))
            val s2 = app.repo.snapshot.value
            app.repo.commit(Edits.save(s2, ex, "seed ex", System.currentTimeMillis()))
        }
        val seededSnap = app.repo.snapshot.value
        val thuWeek2 = cal.dateOf(2, 4)
        val occ =
            CourseExpander
                .occurrences(semWithOv, seededSnap.courses, seededSnap.exceptions, thuWeek2, thuWeek2)
                .single { it.course.id == sampleCourse.id }
        assertTrue(occ.rescheduled)
        assertEquals(null, occ.dayOverrideId)

        var jumpedWeek: Int? = null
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
                        sem = semWithOv,
                        snap = seededSnap,
                        cal = cal,
                        nowState = remember { mutableStateOf(LocalDateTime.of(thuWeek2, LocalTime.of(8, 0))) },
                        today = thuWeek2,
                        onJumpToWeek = { jumpedWeek = it },
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        val restoreBtn = rule.onNodeWithText(app.getString(R.string.restore_class))
        restoreBtn.assertIsDisplayed()
        restoreBtn.performClick()

        rule.waitUntil(5_000L) {
            app.repo.snapshot.value.exceptions
                .none { it.id == ex.id && it.deletedAt == null }
        }

        assertEquals(2, jumpedWeek)
        val currentSem =
            app.repo.snapshot.value.semesters
                .first { it.id == semWithOv.id }
        assertEquals(listOf(unrelatedOv), currentSem.dayOverrides)
    }
}
