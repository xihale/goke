package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.CellKind
import app.goke.core.agenda.TimetableCell
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.time.SemesterCalendar
import app.goke.data.DarkMode
import app.goke.data.DownloadError
import app.goke.data.ReleaseInfo
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.data.TimetableCardStyle
import app.goke.data.UpdateChecker
import app.goke.data.UpdateDownloadState
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalNowOverride
import app.goke.ui.LocalTabVisible
import app.goke.ui.Tab
import app.goke.ui.components.CourseSheet
import app.goke.ui.components.clearWallpaperCache
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import app.goke.widget.WeeklyTimetableRenderer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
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
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class CoreSurfacesMotionAndReduceMotionTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun seedSnapshot(
        app: GokeApp,
        semester: Semester? = null,
        courses: List<Course> = emptyList(),
        tasks: List<Task> = emptyList(),
    ) {
        runBlocking {
            app.repo.load()
            val live =
                app.repo.snapshot.value
                    .live()
            val changes =
                buildList<Change> {
                    live.courses.forEach { add(Change.Remove(it)) }
                    live.semesters.forEach { add(Change.Remove(it)) }
                    live.tasks.forEach { add(Change.Remove(it)) }
                    semester?.let { add(Change.Add(it)) }
                    courses.forEach { add(Change.Add(it)) }
                    tasks.forEach { add(Change.Add(it)) }
                }
            if (changes.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet("seed-motion-${System.nanoTime()}", "seed", Source.MANUAL, System.currentTimeMillis(), changes),
                    record = false,
                )
            }
        }
    }

    // 1. TimetableScreen: nav.focusDate and nav.reselect under default & reduced motion
    @Test
    fun timetableFocusDateAndReselectWorkUnderDefaultAndReduceMotion() {
        verifyTimetableJumps(reduceMotion = false)
    }

    @Test
    fun timetableFocusDateAndReselectWorkUnderReduceMotion() {
        verifyTimetableJumps(reduceMotion = true)
    }

    private fun verifyTimetableJumps(reduceMotion: Boolean) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val week1Monday = LocalDate.of(2026, 9, 7)
        val sem =
            Semester(
                id = "sem-motion",
                name = "2026 秋季",
                week1Monday = week1Monday,
                totalWeeks = 18,
                periods = GdutPeriods.default.take(8),
            )
        val course =
            Course(
                id = "c-motion",
                semesterId = sem.id,
                name = "编译原理",
                room = "教二-301",
                teacher = "李教授",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                colorIndex = 0,
            )
        seedSnapshot(app, semester = sem, courses = listOf(course))
        val fixedNow = mutableStateOf(LocalDateTime.of(week1Monday, LocalTime.of(9, 0)))
        var navRef: app.goke.ui.Nav? = null

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TIMETABLE)
            navRef = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                    LocalNowOverride provides fixedNow,
                    LocalReduceMotion provides reduceMotion,
                ) {
                    TimetableScreen()
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.week_n, 1)).assertIsDisplayed()

        // Jump to week 4 via nav.focusDate
        rule.runOnUiThread {
            navRef!!.focusDate = week1Monday.plusWeeks(3)
        }
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.week_n, 4)).assertIsDisplayed()

        // Reselect Timetable tab -> jump back to week 1
        rule.runOnUiThread {
            navRef!!.reselect += 1
        }
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.week_n, 1)).assertIsDisplayed()
    }

    // 2. CourseSheet: course-sheet-mode & course-sheet-todos MintContentSwap under default & reduced motion
    @Test
    fun courseSheetModeAndTodoSwapsWorkUnderDefaultMotion() {
        verifyCourseSheetSwaps(reduceMotion = false)
    }

    @Test
    fun courseSheetModeAndTodoSwapsWorkUnderReduceMotion() {
        verifyCourseSheetSwaps(reduceMotion = true)
    }

    private fun verifyCourseSheetSwaps(reduceMotion: Boolean) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val week1Monday = LocalDate.of(2026, 9, 7)
        val sem =
            Semester(
                id = "sem-cs",
                name = "2026 秋季",
                week1Monday = week1Monday,
                totalWeeks = 18,
                periods = GdutPeriods.default.take(8),
            )
        val course =
            Course(
                id = "c-cs",
                semesterId = sem.id,
                name = "操作系统",
                room = "教三-101",
                teacher = "王教授",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                colorIndex = 1,
            )
        val task = Task(id = "t-cs", title = "预习进程调度", due = week1Monday.atStartOfDay(), dueHasTime = false)
        seedSnapshot(app, semester = sem, courses = listOf(course), tasks = listOf(task))

        val snap = Snapshot(semesters = listOf(sem), courses = listOf(course), tasks = listOf(task))
        val cal = SemesterCalendar(sem)
        val occ =
            CourseOccurrence(
                course = course,
                week = 1,
                date = week1Monday,
                startPeriod = 1,
                endPeriod = 2,
                start = LocalDateTime.of(week1Monday, LocalTime.of(8, 30)),
                end = LocalDateTime.of(week1Monday, LocalTime.of(10, 5)),
                room = course.room,
                rescheduled = false,
                originalWeek = 1,
            )
        val cell = TimetableCell(occ = occ, kind = CellKind.NORMAL)
        val nowState = mutableStateOf(LocalDateTime.of(week1Monday, LocalTime.of(9, 0)))

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TIMETABLE)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides reduceMotion,
                ) {
                    CourseSheet(
                        cell = cell,
                        sem = sem,
                        snap = snap,
                        cal = cal,
                        nowState = nowState,
                        today = week1Monday,
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("操作系统").assertIsDisplayed()

        // Swap to todo-binding mode (course-sheet-todos)
        rule.onNodeWithContentDescription(app.getString(R.string.course_todos_bind)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("预习进程调度").assertIsDisplayed()

        // Back to course details
        rule.onNodeWithContentDescription(app.getString(R.string.back)).performClick()
        rule.waitForIdle()

        // Swap to reschedule mode (course-sheet-mode)
        rule.onNodeWithText(app.getString(R.string.reschedule)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.reschedule_title, course.name)).assertIsDisplayed()
    }

    // 3. EditTimetableScreen: JxfwSyncCard AnimatedVisibility under default & reduced motion
    @Test
    fun editTimetableScreenRendersCleanlyUnderDefaultMotion() {
        verifyEditTimetable(reduceMotion = false)
    }

    @Test
    fun editTimetableScreenRendersCleanlyUnderReduceMotion() {
        verifyEditTimetable(reduceMotion = true)
    }

    private fun verifyEditTimetable(reduceMotion: Boolean) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val sem =
            Semester(
                id = "sem-edit",
                name = "2026 秋季",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                periods = GdutPeriods.default.take(8),
            )
        seedSnapshot(app, semester = sem)

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.ME)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides reduceMotion,
                ) {
                    EditTimetableScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.edit_timetable)).assertIsDisplayed()
    }

    // 4. TodayScreen: g-parcel and g-done flattened itemsIndexed with animateItem under default & reduced motion
    @Test
    fun todayParcelsAndDoneExpandAndCollapseUnderDefaultMotion() {
        verifyTodayParcelsAndDone(reduceMotion = false)
    }

    @Test
    fun todayParcelsAndDoneExpandAndCollapseUnderReduceMotion() {
        verifyTodayParcelsAndDone(reduceMotion = true)
    }

    private fun verifyTodayParcelsAndDone(reduceMotion: Boolean) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.of(2026, 9, 8)
        val fixedNow = mutableStateOf(LocalDateTime.of(today, LocalTime.of(10, 0)))
        val parcelTask =
            Task(
                id = "t-parcel-1",
                title = "菜鸟驿站 取件码 12-3-4567",
                due = today.atStartOfDay(),
                dueHasTime = false,
                tags = listOf("取件"),
            )
        val doneTask =
            Task(
                id = "t-done-1",
                title = "已完成高数作业",
                due = today.atStartOfDay(),
                dueHasTime = false,
                done = true,
            )
        seedSnapshot(app, tasks = listOf(parcelTask, doneTask))

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODAY)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                    LocalNowOverride provides fixedNow,
                    LocalReduceMotion provides reduceMotion,
                ) {
                    TodayScreen()
                }
            }
        }
        rule.waitForIdle()

        // Parcel section displays the parcel row
        rule.onNodeWithText(parcelTask.title).assertIsDisplayed()

        // Done section starts collapsed; tap to expand and show doneTask
        rule.onAllNodesWithText(doneTask.title).assertCountEquals(0)
        rule.onNodeWithText(app.getString(R.string.bucket_done)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(doneTask.title).assertIsDisplayed()

        // Collapse Done section again
        rule.onNodeWithText(app.getString(R.string.bucket_done)).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(doneTask.title).assertCountEquals(0)
    }

    // 5. MorningSheet: animateItem on overdue task triage under default & reduced motion
    @Test
    fun morningSheetOverdueTriageAnimatesUnderDefaultMotion() {
        verifyMorningSheet(reduceMotion = false)
    }

    @Test
    fun morningSheetOverdueTriageAnimatesUnderReduceMotion() {
        verifyMorningSheet(reduceMotion = true)
    }

    private fun verifyMorningSheet(reduceMotion: Boolean) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.of(2026, 9, 8)
        val fixedNow = mutableStateOf(LocalDateTime.of(today, LocalTime.of(9, 0)))
        val t1 = Task(id = "od-1", title = "补交实验一", due = today.minusDays(2).atStartOfDay(), dueHasTime = false)
        val t2 = Task(id = "od-2", title = "补交实验二", due = today.minusDays(1).atStartOfDay(), dueHasTime = false)
        seedSnapshot(app, tasks = listOf(t1, t2))
        var tasksState by mutableStateOf(listOf(t1, t2))

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODAY)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides reduceMotion,
                ) {
                    MorningSheet(
                        tasks = tasksState,
                        nowState = fixedNow,
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("补交实验一").assertIsDisplayed()
        rule.onNodeWithText("补交实验二").assertIsDisplayed()

        // Remove first overdue task (simulate moving it to today)
        rule.runOnUiThread { tasksState = listOf(t2) }
        rule.waitForIdle()
        rule.onAllNodesWithText("补交实验一").assertCountEquals(0)
        rule.onNodeWithText("补交实验二").assertIsDisplayed()
    }

    // 6 & 7. SettingsScreens: MeScreen search results animateItem & UpdateAvailableDialog MintContentSwap
    @Test
    fun settingsSearchAndUpdateDialogWorkUnderDefaultMotion() {
        verifySettingsSearch(reduceMotion = false)
    }

    @Test
    fun settingsSearchAndUpdateDialogWorkUnderReduceMotion() {
        verifySettingsSearch(reduceMotion = true)
    }

    private fun verifySettingsSearch(reduceMotion: Boolean) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.ME)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                    LocalReduceMotion provides reduceMotion,
                ) {
                    SettingsScreen()
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("settings_search_toggle").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("settings_search_input").performTextInput("课表")
        rule.waitForIdle()
        rule.onNodeWithTag("settings_search_clear").performClick()
        rule.waitForIdle()
    }

    @Test
    fun updateDialogTransitionsStatesAndProgressUnderDefaultMotion() {
        verifyUpdateDialog(reduceMotion = false)
    }

    @Test
    fun updateDialogTransitionsStatesAndProgressUnderReduceMotion() {
        verifyUpdateDialog(reduceMotion = true)
    }

    @Suppress("UNCHECKED_CAST")
    private fun verifyUpdateDialog(reduceMotion: Boolean) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val checker = UpdateChecker(app.settings)
        val field = UpdateChecker::class.java.getDeclaredField("_downloadState")
        field.isAccessible = true
        val stateFlow = field.get(checker) as MutableStateFlow<UpdateDownloadState>
        val info =
            ReleaseInfo(
                version = "9.9.9",
                url = "https://example.com/release",
                notes = "修复动效与稳定性",
                apkUrl = "https://example.com/app.apk",
                apkSize = 4_000_000L,
            )

        rule.setContent {
            val scope = rememberCoroutineScope()
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                    UpdateAvailableDialog(
                        info = info,
                        updateChecker = checker,
                        downloadScope = scope,
                        onDismiss = {},
                        onOpenUrl = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.update_new_version_title, "9.9.9")).assertIsDisplayed()

        // Idle -> Downloading (streaming byte progress ticks)
        stateFlow.value = UpdateDownloadState.Downloading("9.9.9", 1_000_000L, 4_000_000L)
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.update_downloading)).assertIsDisplayed()

        stateFlow.value = UpdateDownloadState.Downloading("9.9.9", 3_000_000L, 4_000_000L)
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.update_downloading)).assertIsDisplayed()

        // Downloading -> Failed
        stateFlow.value = UpdateDownloadState.Failed("9.9.9", DownloadError.NETWORK)
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.update_download_failed)).assertIsDisplayed()

        // Failed -> ReadyToInstall
        stateFlow.value = UpdateDownloadState.ReadyToInstall("9.9.9", File(app.cacheDir, "fake.apk"))
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.update_install_now)).assertIsDisplayed()
    }

    // 8 & 9. WidgetsScreen: WeeklyWidgetPreview MintContentSwap & safe bitmap disposal during exit frames
    @Test
    fun weeklyWidgetPreviewSwapsAndDisposesBitmapSafelyUnderDefaultMotion() {
        verifyWeeklyWidgetPreview(reduceMotion = false)
    }

    @Test
    fun weeklyWidgetPreviewSwapsAndDisposesBitmapSafelyUnderReduceMotion() {
        verifyWeeklyWidgetPreview(reduceMotion = true)
    }

    private fun verifyWeeklyWidgetPreview(reduceMotion: Boolean) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val nowState = mutableStateOf(LocalDateTime.of(LocalDate.of(2026, 9, 7), LocalTime.of(9, 0)))
        val createdBitmaps = CopyOnWriteArrayList<Bitmap>()
        var showPreview by mutableStateOf(true)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                    if (showPreview) {
                        WeeklyWidgetPreview(
                            snap = Snapshot(),
                            st = lightSettings,
                            nowState = nowState,
                            renderTimetable = { ctx, _, st, _, _, _ ->
                                val bmp = createBitmap(16, 16)
                                createdBitmaps.add(bmp)
                                WeeklyTimetableRenderer.RenderResult(
                                    bitmap = bmp,
                                    mode = WeeklyTimetableRenderer.LayoutMode.TALL_GRID,
                                    displayedWeek = 2,
                                    dateRangeText = "9/7 - 9/13",
                                    visibleDays = listOf(1, 2, 3, 4, 5),
                                    placements = emptyList(),
                                    palette = WeeklyTimetableRenderer.resolvePalette(ctx, st, hasWallpaper = false),
                                )
                            },
                        )
                    }
                }
            }
        }
        rule.waitUntil(5_000L) {
            rule.onAllNodesWithText(app.getString(R.string.week_n, 2)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.week_n, 2)).assertIsDisplayed()
        assertTrue("Expected rendered bitmap", createdBitmaps.isNotEmpty())
        assertFalse("Active bitmap must remain unrecycled while displayed", createdBitmaps.last().isRecycled)

        // Dispose preview -> bitmap is recycled cleanly
        rule.runOnUiThread { showPreview = false }
        rule.waitForIdle()
        assertTrue("Rendered bitmap should recycle on disposal", createdBitmaps.all { it.isRecycled })
    }

    // 10. TimetableStyleScreen: adjustingWallpaper MintContentSwap under default & reduced motion
    @Test
    fun timetableStyleWallpaperAdjustSwapWorksUnderDefaultMotion() {
        verifyTimetableStyleAdjustSwap(reduceMotion = false)
    }

    @Test
    fun timetableStyleWallpaperAdjustSwapWorksUnderReduceMotion() {
        verifyTimetableStyleAdjustSwap(reduceMotion = true)
    }

    private fun verifyTimetableStyleAdjustSwap(reduceMotion: Boolean) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        clearWallpaperCache()
        val file = File(app.filesDir, "timetable_wallpaper.jpg")
        val bmp = createBitmap(8, 8)
        bmp.eraseColor(android.graphics.Color.rgb(43, 108, 176))
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp.recycle()

        val settings =
            lightSettings.copy(
                timetableCardStyle = TimetableCardStyle.Default.copy(wallpaperUpdatedAt = 1_000L),
            )
        app.settings.update { settings }

        rule.setContent {
            GokeTheme(settings = settings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalReduceMotion provides reduceMotion,
                ) {
                    TimetableStyleScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // Enter wallpaper adjust panel via MintContentSwap
        rule.onNodeWithText(app.getString(R.string.timetable_wallpaper_adjust)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.timetable_wallpaper_adjust_title)).assertIsDisplayed()

        // Cancel back to docked style panel
        rule.onNodeWithContentDescription(app.getString(R.string.cancel)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.timetable_wallpaper_adjust)).assertIsDisplayed()

        clearWallpaperCache()
        file.delete()
    }
}
