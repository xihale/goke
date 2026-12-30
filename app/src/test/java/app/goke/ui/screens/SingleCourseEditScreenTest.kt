package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.PeriodTime
import app.goke.core.model.Source
import app.goke.core.time.WeekSets
import app.goke.core.util.Ids
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.weekdayShort
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class SingleCourseEditScreenTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun seedSemester(
        app: GokeApp,
        courses: List<Course> = emptyList(),
        exceptions: List<CourseException> = emptyList(),
    ): Pair<String, Int> =
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
            val sem = app.repo.snapshot.value.currentSemester!!
            val changes =
                buildList<Change> {
                    courses.forEach { add(Change.Add(it.copy(semesterId = sem.id))) }
                    exceptions.forEach { add(Change.Add(it)) }
                }
            if (changes.isNotEmpty()) {
                val ts = System.currentTimeMillis()
                app.repo.commit(
                    ChangeSet(
                        "seed-single-course-edit-$ts",
                        "seed",
                        Source.MANUAL,
                        ts,
                        changes,
                    ),
                )
            }
            sem.id to sem.totalWeeks
        }

    private fun mountSingleCourseEdit(
        app: GokeApp,
        courseId: String,
        focusWeek: Int,
        onBack: () -> Unit = {},
    ) {
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    SingleCourseEditScreen(
                        courseId = courseId,
                        focusWeek = focusWeek,
                        onBack = onBack,
                    )
                }
            }
        }
    }

    @Test
    fun editsIdentityPeriodRangeAndWeeksViaSharedComponents() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val courseId = Ids.next()
        val existing =
            Course(
                id = courseId,
                semesterId = "placeholder",
                name = "离散数学",
                teacher = "陈老师",
                room = "教1-201",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                colorIndex = 0,
                source = Source.MANUAL,
            )
        val (_, totalWeeks) = seedSemester(app, courses = listOf(existing))
        var backCalled = false

        mountSingleCourseEdit(app, courseId = courseId, focusWeek = 3, onBack = { backCalled = true })
        rule.waitForIdle()

        val nameLabel = app.getString(R.string.course_name_placeholder)
        val examLabel = app.getString(R.string.course_kind_exam)
        val examHint = app.getString(R.string.course_exam_remind_hint)
        val rangeHint = app.getString(R.string.course_period_range_hint)
        val oddWeeksLabel = app.getString(R.string.quick_slot_week_odd)
        val saveLabel = app.getString(R.string.save)

        // Edit identity via CourseIdentitySection
        rule.onNodeWithContentDescription(nameLabel).performScrollTo().performTextReplacement("高等数学")
        rule.onNodeWithText(examLabel).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(examHint).performScrollTo().assertIsDisplayed()

        // Edit weekday via WeekdaySelector
        rule.onNodeWithText(app.weekdayShort(4)).performScrollTo().performClick()

        // Edit period range via PeriodRangeGrid (two-tap: 5 -> 6)
        rule.onNodeWithText("5").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(rangeHint).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("6").performScrollTo().performClick()
        rule.waitForIdle()

        // Edit weeks via CourseWeekPicker preset chip
        rule.onNodeWithText(oddWeeksLabel).performScrollTo().performClick()
        rule.waitForIdle()

        saveShot("single_course_edit_modified")

        // Save changes
        rule.onNodeWithText(saveLabel).performClick()
        rule.waitUntil(5_000) {
            backCalled &&
                app.repo.snapshot.value.courses.any {
                    it.deletedAt == null && it.id == courseId && it.name == "高等数学"
                }
        }

        val saved =
            app.repo.snapshot.value.courses
                .first { it.id == courseId }
        assertEquals("高等数学", saved.name)
        assertEquals(EventKind.EXAM, saved.kind)
        assertTrue(saved.remindPersistent)
        assertEquals(4, saved.dayOfWeek)
        assertEquals(5, saved.startPeriod)
        assertEquals(6, saved.endPeriod)
        assertEquals(WeekSets.odd(totalWeeks), saved.weeks)
    }

    @Test
    fun restoresCourseExceptionViaSharedExceptionsSection() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val courseId = Ids.next()
        val exceptionId = Ids.next()
        val existing =
            Course(
                id = courseId,
                semesterId = "placeholder",
                name = "计算机网络",
                teacher = "赵老师",
                room = "教2-105",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = (1..16).toSet(),
                colorIndex = 3,
                source = Source.MANUAL,
            )
        val exception =
            CourseException(
                id = exceptionId,
                courseId = courseId,
                week = 4,
                type = ExceptionType.CANCEL,
            )
        seedSemester(app, courses = listOf(existing), exceptions = listOf(exception))

        mountSingleCourseEdit(app, courseId = courseId, focusWeek = 3)
        rule.waitForIdle()

        val cancelSummary = app.getString(R.string.course_exception_cancel, 4)
        val restoreLabel = app.getString(R.string.course_exception_restore)

        rule.onNodeWithText(cancelSummary).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(restoreLabel).performScrollTo().assertIsDisplayed()

        saveShot("single_course_edit_exceptions")

        rule.onNodeWithText(restoreLabel).performClick()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value.exceptions
                .none { it.deletedAt == null && it.id == exceptionId }
        }

        val removed =
            app.repo.snapshot.value.exceptions
                .firstOrNull { it.id == exceptionId }
        assertTrue(removed == null || removed.deletedAt != null)
    }

    @Test
    fun periodRangeGridResetsAnchorWhenResetKeyChanges() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val periods =
            (1..6).map { idx ->
                PeriodTime(
                    index = idx,
                    start = LocalTime.of(8 + idx, 0),
                    end = LocalTime.of(8 + idx, 45),
                )
            }
        var resetKey by mutableStateOf("slot-1")
        var startPeriod by mutableIntStateOf(1)
        var endPeriod by mutableIntStateOf(2)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                PeriodRangeGrid(
                    periods = periods,
                    startPeriod = startPeriod,
                    endPeriod = endPeriod,
                    resetKey = resetKey,
                    onRangeChange = { sp, ep ->
                        startPeriod = sp
                        endPeriod = ep
                    },
                )
            }
        }
        rule.waitForIdle()

        val rangeHint = app.getString(R.string.course_period_range_hint)

        // First tap sets rangeAnchor = 2 and shows range hint
        rule.onNodeWithText("2").performClick()
        rule.waitForIdle()
        assertEquals(2, startPeriod)
        assertEquals(2, endPeriod)
        rule.onNodeWithText(rangeHint).assertIsDisplayed()

        // Changing resetKey resets rangeAnchor so hint disappears and next tap starts fresh
        rule.runOnIdle { resetKey = "slot-2" }
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodesWithText(rangeHint).fetchSemanticsNodes().size)

        rule.onNodeWithText("5").performClick()
        rule.waitForIdle()
        assertEquals(5, startPeriod)
        assertEquals(5, endPeriod)
        rule.onNodeWithText(rangeHint).assertIsDisplayed()
    }

    @Test
    fun defaultRemindSummaryAndFormatRemindValueReflectEventKindAndPersistent() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val settings =
            Settings(
                remindCourse = true,
                courseRemindMinutes = 15,
                courseRemindMinutesList = listOf(15),
                remindExam = false,
                examRemindMinutesList = listOf(60),
            )
        var normalSummary: String? = null
        var examSummary: String? = null
        var shiftSummary: String? = null
        var formattedDefaultPersistent: String? = null
        var formattedCustom: String? = null

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                val normal = defaultRemindSummary(EventKind.NORMAL, settings)
                normalSummary = normal
                examSummary = defaultRemindSummary(EventKind.EXAM, settings)
                shiftSummary = defaultRemindSummary(EventKind.SHIFT, settings)
                formattedDefaultPersistent = formatRemindValue(emptyList(), true, normal)
                formattedCustom = formatRemindValue(listOf(30), false, normal)
            }
        }
        rule.waitForIdle()

        assertNotNull(normalSummary)
        assertEquals(normalSummary, shiftSummary)
        assertEquals(
            app.getString(R.string.remind_follow_default, app.getString(R.string.none)),
            examSummary,
        )
        assertEquals(
            "$normalSummary · ${app.getString(R.string.remind_persistent)}",
            formattedDefaultPersistent,
        )
        assertTrue(formattedCustom!!.contains("30"))
    }

    @Test
    fun singleSlotCourseShowsManageAllSlotsPersistsEditsAndNavigatesToCourseEdit() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val courseId = Ids.next()
        val existing =
            Course(
                id = courseId,
                semesterId = "placeholder",
                name = "线性代数",
                teacher = "李老师",
                room = "教3-102",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                colorIndex = 1,
                source = Source.MANUAL,
            )
        seedSemester(app, courses = listOf(existing))

        lateinit var capturedNav: app.goke.ui.Nav
        rule.setContent {
            val nav = rememberNav()
            capturedNav = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    val top = nav.stack.lastOrNull()?.route
                    if (top is Route.CourseEdit) {
                        if (top.id != null && top.focusWeek != null) {
                            SingleCourseEditScreen(
                                courseId = top.id,
                                focusWeek = top.focusWeek,
                                focusWeekPicker = top.focusWeekPicker,
                                onBack = { nav.pop() },
                            )
                        } else {
                            CourseEditScreen(
                                id = top.id,
                                onBack = { nav.pop() },
                            )
                        }
                    }
                }
            }
        }
        rule.runOnIdle {
            capturedNav.push(Route.CourseEdit(id = courseId, focusWeek = 3))
        }
        rule.waitForIdle()

        val manageAllSlotsLabel = app.getString(R.string.course_edit_manage_all_slots)
        val nameLabel = app.getString(R.string.course_name_placeholder)
        val roomLabel = app.getString(R.string.label_room)
        val syncOtherSlotsLabel = app.getString(R.string.course_edit_sync_other_slots, 1)
        val pickSlotsOnGridLabel = app.getString(R.string.course_pick_slots_on_grid)
        val addSlotLabel = app.getString(R.string.course_add_slot)
        val backLabel = app.getString(R.string.back)

        // Single-slot course displays Manage all slots action
        rule.onNodeWithText(manageAllSlotsLabel).performScrollTo().assertIsDisplayed()
        saveShot("single_course_edit_manage_all_slots")

        // Edit title and room; single-slot course must not show sync-to-other-slots toggle
        rule.onNodeWithContentDescription(nameLabel).performScrollTo().performTextReplacement("线性代数（强化）")
        rule.onNodeWithContentDescription(roomLabel).performScrollTo().performTextReplacement("教4-208")
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodesWithText(syncOtherSlotsLabel).fetchSemanticsNodes().size)

        // Tap Manage all slots: saves edits, pops SingleCourseEditScreen, and pushes CourseEditScreen
        rule.onNodeWithText(manageAllSlotsLabel).performScrollTo().performClick()
        rule.waitUntil(5_000) {
            capturedNav.stack.size == 1 &&
                capturedNav.stack.lastOrNull()?.route == Route.CourseEdit(id = courseId, focusWeek = null) &&
                app.repo.snapshot.value.courses.any {
                    it.deletedAt == null && it.id == courseId && it.name == "线性代数（强化）" && it.room == "教4-208"
                }
        }
        rule.waitForIdle()

        // CourseEditScreen displays persisted edits along with grid picker and add slot actions
        rule.onNodeWithText("线性代数（强化）").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(pickSlotsOnGridLabel).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(addSlotLabel).performScrollTo().assertIsDisplayed()
        saveShot("course_edit_from_single_slot")

        // Back from CourseEditScreen returns directly without reopening SingleCourseEditScreen
        rule.onNodeWithContentDescription(backLabel).performClick()
        rule.waitForIdle()
        assertTrue(capturedNav.stack.isEmpty())
    }

    @Test
    fun manageAllSlotsWithInvalidDraftShowsDiscardConfirmationWithoutNavigating() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val courseId = Ids.next()
        val existing =
            Course(
                id = courseId,
                semesterId = "placeholder",
                name = "概率论",
                teacher = "王老师",
                room = "教1-304",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = (1..16).toSet(),
                colorIndex = 2,
                source = Source.MANUAL,
            )
        seedSemester(app, courses = listOf(existing))

        lateinit var capturedNav: app.goke.ui.Nav
        rule.setContent {
            val nav = rememberNav()
            capturedNav = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    SingleCourseEditScreen(
                        courseId = courseId,
                        focusWeek = 3,
                        onBack = { nav.pop() },
                    )
                }
            }
        }
        rule.runOnIdle {
            capturedNav.push(Route.CourseEdit(id = courseId, focusWeek = 3))
        }
        rule.waitForIdle()

        val nameLabel = app.getString(R.string.course_name_placeholder)
        val manageAllSlotsLabel = app.getString(R.string.course_edit_manage_all_slots)
        val discardTitle = app.getString(R.string.detail_editor_discard_title)

        // Make draft invalid by clearing the course name
        rule.onNodeWithContentDescription(nameLabel).performScrollTo().performTextReplacement("   ")
        rule.waitForIdle()

        // Tap Manage all slots -> discard confirmation appears and route does not change
        rule.onNodeWithText(manageAllSlotsLabel).performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNodeWithText(discardTitle).assertIsDisplayed()
        assertEquals(1, capturedNav.stack.size)
        assertEquals(Route.CourseEdit(id = courseId, focusWeek = 3), capturedNav.stack.last().route)
    }

    @Test
    fun switchingScopeSyncsRescheduledSlotWithoutMarkingDirtyAndPreservesRescheduleOnNoteSave() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val courseId = Ids.next()
        val exceptionId = Ids.next()
        val existing =
            Course(
                id = courseId,
                semesterId = "placeholder",
                name = "数据结构",
                teacher = "王老师",
                room = "教1-101",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = (1..8).toSet(),
                colorIndex = 2,
                source = Source.MANUAL,
            )
        val reschedule =
            CourseException(
                id = exceptionId,
                courseId = courseId,
                week = 5,
                type = ExceptionType.RESCHEDULE,
                newWeek = 5,
                newDayOfWeek = 5,
                newStartPeriod = 7,
                newEndPeriod = 8,
                newRoom = "实验楼-302",
            )
        seedSemester(app, courses = listOf(existing), exceptions = listOf(reschedule))
        var backCalled = false

        mountSingleCourseEdit(app, courseId = courseId, focusWeek = 5, onBack = { backCalled = true })
        rule.waitForIdle()

        val thisWeekLabel = app.getString(R.string.course_edit_scope_this_week, 5)
        val allSimilarLabel = app.getString(R.string.course_edit_scope_all_similar)
        val backDesc = app.getString(R.string.back)
        val discardTitle = app.getString(R.string.detail_editor_discard_title)
        val weekNoteLabel = app.getString(R.string.course_edit_week_note_label, 5)
        val saveLabel = app.getString(R.string.save)

        // Entry defaults to ALL_SIMILAR with base room
        rule.onNodeWithText("教1-101").performScrollTo().assertIsDisplayed()

        // Switching to THIS_WEEK populates rescheduled room and period range
        rule.onNodeWithText(thisWeekLabel).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("实验楼-302").performScrollTo().assertIsDisplayed()
        saveShot("single_course_edit_rescheduled_this_week")

        // Switching back to ALL_SIMILAR restores base room
        rule.onNodeWithText(allSimilarLabel).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("教1-101").performScrollTo().assertIsDisplayed()

        // Switching to THIS_WEEK again without editing keeps dirty = false (Back does not prompt discard)
        rule.onNodeWithText(thisWeekLabel).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(backDesc).performClick()
        rule.waitForIdle()
        assertTrue(backCalled)
        assertEquals(0, rule.onAllNodesWithText(discardTitle).fetchSemanticsNodes().size)

        // Now edit only note under THIS_WEEK and save -> split week keeps rescheduled slot & room
        backCalled = false
        rule.onNodeWithContentDescription(weekNoteLabel).performScrollTo().performTextReplacement("带实验报告")
        rule.waitForIdle()
        rule.onNodeWithText(saveLabel).performClick()
        rule.waitUntil(5_000) {
            backCalled &&
                app.repo.snapshot.value.courses
                    .count { it.deletedAt == null && it.name == "数据结构" } == 2
        }

        val liveCourses =
            app.repo.snapshot.value.courses
                .filter { it.deletedAt == null && it.name == "数据结构" }
        val base = liveCourses.single { it.id == courseId }
        val split = liveCourses.single { it.id != courseId }
        assertEquals((1..8).toSet() - 5, base.weeks)
        assertEquals(setOf(5), split.weeks)
        assertEquals(5, split.dayOfWeek)
        assertEquals(7, split.startPeriod)
        assertEquals(8, split.endPeriod)
        assertEquals("实验楼-302", split.room)
        assertEquals("带实验报告", split.note)
        assertTrue(
            app.repo.snapshot.value.exceptions
                .none { it.deletedAt == null && it.id == exceptionId },
        )
    }

    @Test
    fun manualSlotEditBeforeScopeSwitchIsPreservedAndCrossWeekRescheduleWritesNewWeek() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val courseId = Ids.next()
        val exceptionId = Ids.next()
        val existing =
            Course(
                id = courseId,
                semesterId = "placeholder",
                name = "操作系统",
                teacher = "李老师",
                room = "教1-101",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = (1..8).toSet(),
                colorIndex = 4,
                source = Source.MANUAL,
            )
        val crossWeekReschedule =
            CourseException(
                id = exceptionId,
                courseId = courseId,
                week = 5,
                type = ExceptionType.RESCHEDULE,
                newWeek = 6,
                newDayOfWeek = 5,
                newStartPeriod = 7,
                newEndPeriod = 8,
                newRoom = "实验楼-302",
            )
        seedSemester(app, courses = listOf(existing), exceptions = listOf(crossWeekReschedule))
        var backCalled = false

        mountSingleCourseEdit(app, courseId = courseId, focusWeek = 5, onBack = { backCalled = true })
        rule.waitForIdle()

        val thisWeekLabel = app.getString(R.string.course_edit_scope_this_week, 5)
        val saveLabel = app.getString(R.string.save)

        // Manually edit period range to 9-10 before switching scope
        rule.onNodeWithText("9").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("10").performScrollTo().performClick()
        rule.waitForIdle()

        // Switch scope to THIS_WEEK: unedited dayOfWeek & room refresh from exception, edited periods stay 9-10
        rule.onNodeWithText(thisWeekLabel).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("实验楼-302").performScrollTo().assertIsDisplayed()

        // Save -> cross-week reschedule lands on week 6 with preserved 9-10 periods and refreshed dow/room
        rule.onNodeWithText(saveLabel).performClick()
        rule.waitUntil(5_000) {
            backCalled &&
                app.repo.snapshot.value.courses
                    .count { it.deletedAt == null && it.name == "操作系统" } == 2
        }

        val liveCourses =
            app.repo.snapshot.value.courses
                .filter { it.deletedAt == null && it.name == "操作系统" }
        val base = liveCourses.single { it.id == courseId }
        val split = liveCourses.single { it.id != courseId }
        assertEquals((1..8).toSet() - 5, base.weeks)
        assertEquals(setOf(6), split.weeks)
        assertEquals(5, split.dayOfWeek)
        assertEquals(9, split.startPeriod)
        assertEquals(10, split.endPeriod)
        assertEquals("实验楼-302", split.room)
        assertTrue(
            app.repo.snapshot.value.exceptions
                .none { it.deletedAt == null && it.id == exceptionId },
        )
    }

    @Test
    fun `custom color change shows sync toggle and propagates to other slots`() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val monId = Ids.next()
        val thuId = Ids.next()
        val mon =
            Course(
                id = monId,
                semesterId = "",
                name = "计算机网络",
                teacher = "陈老师",
                room = "教1-401",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                colorIndex = 0,
                source = Source.MANUAL,
            )
        val thu =
            mon.copy(
                id = thuId,
                dayOfWeek = 4,
                startPeriod = 5,
                endPeriod = 6,
                room = "教1-402",
            )
        seedSemester(app, courses = listOf(mon, thu))
        var backCalled = false

        mountSingleCourseEdit(app, courseId = monId, focusWeek = 3, onBack = { backCalled = true })
        rule.waitForIdle()

        val customDesc = app.getString(R.string.course_custom_color)
        val okLabel = app.getString(R.string.ok)
        val saveLabel = app.getString(R.string.save)
        val syncLabel = app.getString(R.string.course_edit_sync_other_slots, 1)

        // Open custom color dialog and tap extended preset #9354C9
        rule.onNodeWithContentDescription(customDesc).performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("#9354C9").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(okLabel).performClick()
        rule.waitForIdle()

        // Changing customColor reveals sync-other-slots toggle
        rule
            .onNodeWithText(syncLabel)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        rule.waitForIdle()

        rule.onNodeWithText(saveLabel).performClick()
        rule.waitUntil(5_000) {
            backCalled &&
                app.repo.snapshot.value.courses
                    .filter { it.deletedAt == null && it.name == "计算机网络" }
                    .all { it.customColor == 0xFF9354C9.toInt() }
        }
        val live =
            app.repo.snapshot.value.courses
                .filter { it.deletedAt == null && it.name == "计算机网络" }
                .associateBy { it.id }
        assertEquals(0xFF9354C9.toInt(), live.getValue(monId).customColor)
        assertEquals(0xFF9354C9.toInt(), live.getValue(thuId).customColor)
    }

    @Test
    fun focusWeekPickerJumpsImmediatelyWhenReduceMotionEnabled() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val courseId = Ids.next()
        val existing =
            Course(
                id = courseId,
                semesterId = "placeholder",
                name = "操作系统",
                teacher = "王老师",
                room = "教3-301",
                dayOfWeek = 2,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                colorIndex = 1,
                source = Source.MANUAL,
            )
        seedSemester(app, courses = listOf(existing))

        rule.mainClock.autoAdvance = false
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides true,
                ) {
                    SingleCourseEditScreen(
                        courseId = courseId,
                        focusWeek = 3,
                        focusWeekPicker = true,
                        onBack = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()

        val oddWeeksLabel = app.getString(R.string.quick_slot_week_odd)
        rule.onNodeWithText(oddWeeksLabel).assertIsDisplayed()
    }
}
