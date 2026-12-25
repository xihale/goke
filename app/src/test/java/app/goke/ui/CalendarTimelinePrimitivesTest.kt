package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.screens.CalendarScreen
import app.goke.ui.theme.GokeTheme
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
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class CalendarTimelinePrimitivesTest {
    @get:Rule val rule = createComposeRule()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val buildDir = File("build/shots").apply { mkdirs() }
        val buildFile = File(buildDir, "$name.png")
        buildFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", buildFile.exists() && buildFile.length() > 10_000L)
    }

    private fun seedTasks(app: GokeApp) {
        val today = LocalDate.now()
        val blockHour = LocalTime.now().hour.coerceIn(1, 20)
        val tasks =
            listOf(
                Task(
                    id = "t-block-1",
                    title = "线性代数习题",
                    blockStart = today.atTime(blockHour, 0),
                    blockMinutes = 45,
                ),
                Task(
                    id = "t-unsched-1",
                    title = "高数第5章作业",
                    due = today.atTime(22, 0),
                    estimateMinutes = 60,
                ),
                Task(
                    id = "t-unsched-2",
                    title = "背英语六级词汇",
                    due = today.atTime(23, 0),
                    estimateMinutes = 30,
                ),
            )
        runBlocking {
            app.repo.commit(
                ChangeSet(
                    id = "seed-primitives",
                    description = "seed",
                    source = Source.MANUAL,
                    createdAt = System.currentTimeMillis(),
                    changes = tasks.map { Change.Add(it) },
                ),
                record = false,
            )
        }
    }

    private fun mountCalendar(
        app: GokeApp,
        darkMode: DarkMode,
    ) {
        val settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = darkMode)
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.CALENDAR)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = settings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    CalendarScreen()
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun touchTargetsDurationPresetsAndLightScreenshots() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedTasks(app)
        mountCalendar(app, DarkMode.LIGHT)

        // Switch to Day mode
        rule.onAllNodesWithText("日").onFirst().performClick()
        rule.waitForIdle()

        // Expand drawer and verify >= 48dp touch heights for filter tabs and quick-add button
        rule.onNodeWithText("未排期 (2)").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("今天").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("收集箱").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("全部").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("新建").assertIsDisplayed().assertHeightIsAtLeast(48.dp)

        // Select one task card and re-expand drawer so both selected (primaryContainer) and default (surfaceContainerHigh) states are visible
        rule.onNodeWithContentDescription("高数第5章作业").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("未排期 (2)").performClick()
        rule.waitForIdle()
        saveShot("android_timeline_drawer_selected_light")

        // Cancel tap-to-place and collapse drawer
        rule.onNodeWithText("取消").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("未排期 (2)").performClick()
        rule.waitForIdle()

        // Tap scheduled task block to open quick action sheet with InlineTabStrip duration presets
        rule.onNodeWithText("线性代数习题").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("15分钟").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("45分钟").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("60分钟").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        saveShot("android_timeline_duration_sheet_light")

        // Selecting a duration preset invokes commitResizeTask and updates the block duration
        rule.onNodeWithText("60分钟").performClick()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value.tasks
                .firstOrNull { it.id == "t-block-1" }
                ?.blockMinutes == 60
        }
        assertEquals(
            60,
            app.repo.snapshot.value.tasks
                .first { it.id == "t-block-1" }
                .blockMinutes,
        )

        // Navigate to a different day and verify Back to Today pill exposes >= 48dp touch height
        rule.waitForIdle()
        rule.onAllNodesWithText("月").onFirst().performClick()
        rule.waitForIdle()
        val otherDay = if (LocalDate.now().dayOfMonth == 15) "16" else "15"
        rule.onAllNodesWithText(otherDay).onFirst().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("日").onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("回今天").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun darkThemeDrawerTonalCardsAndDurationSheetScreenshots() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedTasks(app)
        mountCalendar(app, DarkMode.DARK)

        // Switch to Day mode
        rule.onAllNodesWithText("日").onFirst().performClick()
        rule.waitForIdle()

        // Expand drawer, select one card, and re-expand to verify dark-mode tonal contrast for both states
        rule.onNodeWithText("未排期 (2)").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("高数第5章作业").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("未排期 (2)").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("背英语六级词汇").onLast().assertIsDisplayed()
        saveShot("android_timeline_drawer_selected_dark")

        // Cancel tap-to-place, collapse drawer, and open block duration sheet in dark mode
        rule.onNodeWithText("取消").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("未排期 (2)").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("线性代数习题").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("45分钟").assertIsDisplayed()
        saveShot("android_timeline_duration_sheet_dark")
    }
}
