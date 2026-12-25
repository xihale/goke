package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.util.Ids
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import app.goke.ui.weekdayShort
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class ConflictPreviewAsyncTest {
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

    private fun seed(
        app: GokeApp,
        courses: List<Course> = emptyList(),
        tasks: List<Task> = emptyList(),
    ): String =
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
            val sem = app.repo.snapshot.value.currentSemester!!
            val changes =
                buildList<Change> {
                    courses.forEach { add(Change.Add(it.copy(semesterId = sem.id))) }
                    tasks.forEach { add(Change.Add(it)) }
                }
            if (changes.isNotEmpty()) {
                val ts = System.currentTimeMillis()
                app.repo.commit(
                    ChangeSet("seed-conflict-preview-$ts", "seed", Source.MANUAL, ts, changes),
                )
            }
            sem.id
        }

    @Test
    fun courseEditScreenComputesConflictPreviewOffMainThreadAndUpdatesOnEdit() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val existing =
            Course(
                id = Ids.next(),
                semesterId = "placeholder",
                name = "高等数学",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = (1..16).toSet(),
                source = Source.MANUAL,
            )
        seed(app, courses = listOf(existing))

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
                    CourseEditScreen(
                        id = null,
                        initialDow = 2,
                        initialPeriod = 3,
                        initialEndPeriod = 4,
                        onBack = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        val nameLabel = app.getString(R.string.course_name_placeholder)
        val conflictTitle = app.getString(R.string.conflict_title)

        // Type course name to make form valid & dirty -> debounced background conflict preview appears
        rule.onNodeWithContentDescription(nameLabel).performScrollTo().performTextInput("线性代数")
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(conflictTitle).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(conflictTitle).performScrollTo().assertIsDisplayed()
        saveShot("course_edit_conflict_preview")

        // Switch weekday to Thursday (no conflict) -> preview clears after debounce
        rule.onNodeWithText(app.weekdayShort(4)).performScrollTo().performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(conflictTitle).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun singleCourseEditScreenComputesConflictPreviewOffMainThread() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val editableId = Ids.next()
        val editable =
            Course(
                id = editableId,
                semesterId = "placeholder",
                name = "大学英语",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                source = Source.MANUAL,
            )
        val blocker =
            Course(
                id = Ids.next(),
                semesterId = "placeholder",
                name = "数据结构",
                dayOfWeek = 3,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                source = Source.MANUAL,
            )
        seed(app, courses = listOf(editable, blocker))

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
                        courseId = editableId,
                        focusWeek = 2,
                        onBack = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        val conflictTitle = app.getString(R.string.conflict_title)
        // Move course from Monday to Wednesday -> overlaps 数据结构
        rule.onNodeWithText(app.weekdayShort(3)).performScrollTo().performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(conflictTitle).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(conflictTitle).performScrollTo().assertIsDisplayed()
        saveShot("single_course_edit_conflict_preview")
    }

    @Test
    fun todoEditScreenComputesClashBannerOffMainThread() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val sem =
            runBlocking {
                app.repo.load()
                app.repo.ensureDefaultSemester()
                app.repo.snapshot.value.currentSemester!!
            }
        val monday = sem.week1Monday
        val p1 = sem.periods.first { it.index == 1 }
        val course =
            Course(
                id = Ids.next(),
                semesterId = sem.id,
                name = "概率论",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                source = Source.MANUAL,
            )
        val taskId = Ids.next()
        val editingTask =
            Task(
                id = taskId,
                title = "复习概率论",
                blockStart = LocalDateTime.of(monday, p1.start),
                blockMinutes = 60,
            )
        val otherTask =
            Task(
                id = Ids.next(),
                title = "小组例会",
                blockStart = LocalDateTime.of(monday, p1.start.plusMinutes(15)),
                blockMinutes = 45,
            )
        seed(app, courses = listOf(course), tasks = listOf(editingTask, otherTask))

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
                    TodoEditScreen(
                        id = taskId,
                        onBack = {},
                    )
                }
            }
        }

        val conflictTitle = app.getString(R.string.conflict_title)
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(conflictTitle).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(conflictTitle).assertIsDisplayed()
        saveShot("todo_edit_clash_preview")
    }
}
