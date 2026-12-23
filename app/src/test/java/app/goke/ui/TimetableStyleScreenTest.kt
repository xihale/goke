package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.data.TimetableCardStyle
import app.goke.data.WallpaperScaleMode
import app.goke.ui.components.clearWallpaperCache
import app.goke.ui.screens.TimetableStyleScreen
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TimetableStyleScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun clearWallpaperFile(app: GokeApp) {
        clearWallpaperCache()
        File(app.filesDir, "timetable_wallpaper.jpg").delete()
    }

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val buildDir = File("build/shots").apply { mkdirs() }
        val buildFile = File(buildDir, "$name.png")
        buildFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", buildFile.exists() && buildFile.length() > 5_000L)
    }

    @Test
    fun normalModeUsesMintScreenAndInlineTabStripWith48dpTargets() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        clearWallpaperFile(app)
        val settings =
            Settings(
                darkMode = DarkMode.LIGHT,
                themeSource = ThemeSource.CUSTOM,
                timetableCardStyle = TimetableCardStyle.Default,
            )
        app.settings.update { settings }

        rule.setContent {
            GokeTheme(settings = settings) {
                CompositionLocalProvider(LocalApp provides app) {
                    TimetableStyleScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // Verify MintScreen top bar title and 48dp back button touch target
        rule.onNodeWithText(app.getString(R.string.timetable_card_style)).assertIsDisplayed()
        rule.onNodeWithContentDescription(app.getString(R.string.back)).assertTouchHeightIsEqualTo(48.dp)

        // Verify all 4 InlineTabStrip tabs meet 48dp minimum touch height
        val tabResIds =
            listOf(
                R.string.timetable_style_tab_background,
                R.string.timetable_style_tab_card,
                R.string.timetable_style_tab_layout,
                R.string.timetable_style_tab_display,
            )
        tabResIds.forEach { resId ->
            rule.onNodeWithText(app.getString(resId)).assertHeightIsAtLeast(48.dp)
        }

        saveShot("timetable_style_normal")

        // Collapse panel, then tap Card tab and verify panel auto-expands and shows Card controls
        rule.onNodeWithContentDescription(app.getString(R.string.timetable_style_collapse_panel)).performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(app.getString(R.string.timetable_style_expand_panel)).assertIsDisplayed()

        rule.onNodeWithText(app.getString(R.string.timetable_style_tab_card)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.timetable_style_tab_card)).assertIsSelected()
        rule.onNodeWithText(app.getString(R.string.timetable_card_corner)).assertIsDisplayed()
        rule.onNodeWithContentDescription(app.getString(R.string.timetable_style_collapse_panel)).assertIsDisplayed()
    }

    @Test
    fun wallpaperAdjustModeUsesMintScreenAndSegmentedPillWith48dpTargetsAndResetsTransform() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        clearWallpaperFile(app)
        val settings =
            Settings(
                darkMode = DarkMode.LIGHT,
                themeSource = ThemeSource.CUSTOM,
                timetableCardStyle =
                    TimetableCardStyle.Default.copy(
                        wallpaperUpdatedAt = 1_000L,
                        wallpaperScaleMode = WallpaperScaleMode.CROP,
                        wallpaperScale = 1.5f,
                        wallpaperOffsetX = 0.2f,
                        wallpaperOffsetY = -0.1f,
                    ),
            )
        app.settings.update { settings }

        rule.setContent {
            GokeTheme(settings = settings) {
                CompositionLocalProvider(LocalApp provides app) {
                    TimetableStyleScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // Enter wallpaper adjustment mode
        rule.onNodeWithText(app.getString(R.string.timetable_wallpaper_adjust)).performClick()
        rule.waitForIdle()

        // Verify MintScreen adjustment header (title, Close button 48dp touch target, Reset, Save)
        rule.onNodeWithText(app.getString(R.string.timetable_wallpaper_adjust_title)).assertIsDisplayed()
        rule.onNodeWithContentDescription(app.getString(R.string.cancel)).assertTouchHeightIsEqualTo(48.dp)
        rule.onNodeWithContentDescription(app.getString(R.string.reset_default)).assertTouchHeightIsEqualTo(48.dp)
        rule.onNodeWithText(app.getString(R.string.save)).assertIsDisplayed()
        rule.onNodeWithText("150%").assertIsDisplayed()

        // Verify all 3 SegmentedPill modes meet 48dp minimum touch height
        val modeResIds =
            listOf(
                R.string.timetable_wallpaper_mode_crop,
                R.string.timetable_wallpaper_mode_fit,
                R.string.timetable_wallpaper_mode_stretch,
            )
        modeResIds.forEach { resId ->
            rule.onNodeWithText(app.getString(resId)).assertHeightIsAtLeast(48.dp)
        }

        saveShot("timetable_style_adjust")

        // Switch mode to FIT and verify scale resets to 100%
        rule.onNodeWithText(app.getString(R.string.timetable_wallpaper_mode_fit)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.timetable_wallpaper_mode_fit)).assertIsSelected()
        rule.onNodeWithText("100%").assertIsDisplayed()
    }
}
