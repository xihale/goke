package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.Source
import app.goke.core.util.Ids
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.screens.TodoEditScreen
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TodoEditWorkStudyTest {
    @get:Rule val rule = createComposeRule()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun seedWorkStudySemester(app: GokeApp) {
        val targetDate = LocalDate.of(2026, 12, 14) // 周一
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
            val snap0 = app.repo.snapshot.value
            val sem0 = snap0.currentSemester!!
            val sem =
                sem0.copy(
                    week1Monday = targetDate.minusWeeks(15).with(DayOfWeek.MONDAY),
                    totalWeeks = maxOf(sem0.totalWeeks, 20),
                )
            val ts = System.currentTimeMillis()
            val presetShift =
                Course(
                    id = Ids.next(),
                    semesterId = sem.id,
                    name = "(大学城) 校医院值班",
                    room = "大学城校医院",
                    dayOfWeek = 2,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(16),
                    colorIndex = 2,
                    kind = EventKind.SHIFT,
                    source = Source.MANUAL,
                    updatedAt = ts,
                )
            app.repo.commit(
                ChangeSet(
                    "seed-ws-$ts",
                    "seed",
                    Source.MANUAL,
                    ts,
                    listOf(Change.Modify(sem0, sem), Change.Add(presetShift)),
                ),
            )
        }
    }

    private fun mountDarkTodoEdit(app: GokeApp) {
        val darkSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF4A90D9.toInt(),
                darkMode = DarkMode.DARK,
                amoledBlack = true,
            )

        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = darkSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    TodoEditScreen(
                        id = null,
                        dateArg = "2026-12-14",
                        startArg = "2026-12-14T08:30",
                        endArg = "2026-12-14T10:05",
                        onBack = {},
                    )
                }
            }
        }
    }

    @Test
    fun todoEditCanToggleToWorkStudyShiftAndSave() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedWorkStudySemester(app)
        mountDarkTodoEdit(app)

        rule.waitForIdle()
        rule.onNodeWithContentDescription("转为勤工俭学排班").assertIsDisplayed()
        saveShot("todo_edit_default_dark")

        rule.onNodeWithContentDescription("转为勤工俭学排班").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("转为日程").assertIsDisplayed()
        rule.onNodeWithText("仅本周").assertIsDisplayed()
        rule.onNodeWithText("到月底").assertIsDisplayed()
        rule.onNodeWithText("自定义").assertIsDisplayed()
        saveShot("todo_edit_shift_dark")

        rule.onNodeWithText("自定义").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("显示更早周次").assertIsDisplayed()
        rule.onNodeWithText("已选第 16 · 1").assertIsDisplayed()
        saveShot("todo_edit_shift_custom_dark")

        rule.onNodeWithText("仅本周").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("确定").performClick()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value.courses.any {
                it.deletedAt == null &&
                    it.isShift &&
                    it.dayOfWeek == 1 &&
                    it.startPeriod == 1 &&
                    it.endPeriod == 2 &&
                    it.weeks == setOf(16)
            }
        }

        val savedShift =
            app.repo.snapshot.value.courses.any {
                it.deletedAt == null &&
                    it.isShift &&
                    it.dayOfWeek == 1 &&
                    it.startPeriod == 1 &&
                    it.endPeriod == 2 &&
                    it.weeks == setOf(16)
            }
        assertTrue("Expected EventKind.SHIFT course for this week to be saved", savedShift)
    }

    @Test
    fun todoEditWorkStudyShiftUntilMonthEndSavesRemainingMonthWeeks() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedWorkStudySemester(app)
        mountDarkTodoEdit(app)

        rule.waitForIdle()
        rule.onNodeWithContentDescription("转为勤工俭学排班").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("到月底").assertIsDisplayed()
        rule.onNodeWithText("第 16–18 周").assertIsDisplayed()
        rule.onNodeWithText("到月底").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("确定").performClick()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value.courses.any {
                it.deletedAt == null &&
                    it.isShift &&
                    it.dayOfWeek == 1 &&
                    it.startPeriod == 1 &&
                    it.endPeriod == 2 &&
                    it.weeks == setOf(16, 17, 18)
            }
        }

        val savedShift =
            app.repo.snapshot.value.courses.any {
                it.deletedAt == null &&
                    it.isShift &&
                    it.dayOfWeek == 1 &&
                    it.startPeriod == 1 &&
                    it.endPeriod == 2 &&
                    it.weeks == setOf(16, 17, 18)
            }
        assertTrue("Expected EventKind.SHIFT course until month end (weeks 16..18) to be saved", savedShift)
    }
}
