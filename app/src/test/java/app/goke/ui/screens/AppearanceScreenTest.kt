package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.data.TimetableCardStyle
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.clearWallpaperCache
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class AppearanceScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun clearWallpaperFile(app: GokeApp) {
        clearWallpaperCache()
        File(app.filesDir, "timetable_wallpaper.jpg").delete()
    }

    private fun createDummyWallpaperFile(app: GokeApp): File {
        clearWallpaperCache()
        val file = File(app.filesDir, "timetable_wallpaper.jpg")
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.rgb(43, 108, 176))
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp.recycle()
        return file
    }

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 5_000L)
    }

    @Test
    fun withoutWallpaperHidesFrostedPreviewAndSlidersAndShowsTimetableStyleShortcut() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        clearWallpaperFile(app)
        val initial =
            Settings(
                darkMode = DarkMode.LIGHT,
                themeSource = ThemeSource.CUSTOM,
                liquidGlass = true,
                wallpaperAllScreens = true,
                timetableCardStyle = TimetableCardStyle.Default,
            )
        app.settings.update { initial }
        val nav = Nav(initialTab = Tab.ME)

        rule.setContent {
            GokeTheme(settings = app.settings.value) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                ) {
                    AppearanceScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // Frosted wallpaper preview and 4 wallpaper-dependent sliders are hidden
        rule.onNodeWithText(app.getString(R.string.theme_frosted_preview_hero)).assertDoesNotExist()
        rule.onNodeWithText(app.getString(R.string.theme_timetable_blur)).assertDoesNotExist()
        rule.onNodeWithText(app.getString(R.string.theme_other_blur)).assertDoesNotExist()
        rule.onNodeWithText(app.getString(R.string.theme_other_dim)).assertDoesNotExist()
        rule.onNodeWithText(app.getString(R.string.theme_other_card_opacity)).assertDoesNotExist()
        rule.onNodeWithText(app.getString(R.string.reset_default)).assertDoesNotExist()

        // Foreground blur slider is shown under liquidGlass independently of wallpaper
        rule.onNodeWithText(app.getString(R.string.theme_foreground_blur)).performScrollTo().assertIsDisplayed()

        // Compact callout row is visible and opens Route.TimetableStyle
        val callout = rule.onNodeWithText(app.getString(R.string.theme_wallpaper_all_screens_empty_title))
        callout.performScrollTo().assertIsDisplayed()
        saveShot("appearance_no_wallpaper")

        // Dead shell scope switch is removed; active scope controls remain
        rule.onNodeWithText(app.getString(R.string.theme_scope_campus)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.theme_scope_course_label)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.theme_scope_widgets)).performScrollTo().assertIsDisplayed()

        callout.performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(Route.TimetableStyle, nav.stack.lastOrNull()?.route)

        // Toggling liquidGlass off hides foregroundBlurDp slider
        app.settings.update { it.copy(liquidGlass = false) }
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.theme_foreground_blur)).assertDoesNotExist()
    }

    @Test
    fun withWallpaperShowsFrostedPreviewSlidersAndResetActionPreservesWallpaper() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        createDummyWallpaperFile(app)
        val initial =
            Settings(
                darkMode = DarkMode.LIGHT,
                themeSource = ThemeSource.CUSTOM,
                liquidGlass = true,
                wallpaperAllScreens = true,
                timetableWallpaperBlurDp = 20f,
                otherWallpaperBlurDp = 40f,
                otherWallpaperDim = 0.60f,
                otherCardOpacity = 0.25f,
                foregroundBlurDp = 30f,
                timetableCardStyle = TimetableCardStyle.Default.copy(wallpaperUpdatedAt = 1_732_000_000_000L),
            )
        app.settings.update { initial }
        val nav = Nav(initialTab = Tab.ME)

        rule.setContent {
            GokeTheme(settings = app.settings.value) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                ) {
                    AppearanceScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // No-wallpaper callout is hidden when wallpaper is set
        rule.onNodeWithText(app.getString(R.string.theme_wallpaper_all_screens_empty_title)).assertDoesNotExist()

        // Preview and all wallpaper sliders + reset action are shown
        rule.onNodeWithText(app.getString(R.string.theme_frosted_preview_hero)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.theme_timetable_blur)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.theme_other_blur)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.theme_other_dim)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.theme_other_card_opacity)).performScrollTo().assertIsDisplayed()
        val resetNode = rule.onNodeWithText(app.getString(R.string.reset_default))
        resetNode.performScrollTo().assertIsDisplayed()
        saveShot("appearance_with_wallpaper")

        // Tap reset action -> restores all 5 frosted values to Settings() defaults while keeping wallpaper
        resetNode.performClick()
        rule.waitForIdle()

        val defaults = Settings()
        val updated = app.settings.value
        assertEquals(defaults.timetableWallpaperBlurDp, updated.timetableWallpaperBlurDp, 0.0001f)
        assertEquals(defaults.otherWallpaperBlurDp, updated.otherWallpaperBlurDp, 0.0001f)
        assertEquals(defaults.otherWallpaperDim, updated.otherWallpaperDim, 0.0001f)
        assertEquals(defaults.otherCardOpacity, updated.otherCardOpacity, 0.0001f)
        assertEquals(defaults.foregroundBlurDp, updated.foregroundBlurDp, 0.0001f)
        assertTrue(updated.timetableCardStyle.hasWallpaper)
    }

    @Test
    fun gokeThemeClampsLegacyLowCardOpacityToSafeFloor() {
        val legacySettings =
            Settings(
                darkMode = DarkMode.LIGHT,
                themeSource = ThemeSource.CUSTOM,
                wallpaperAllScreens = true,
                otherCardOpacity = 0.06f,
                timetableCardStyle = TimetableCardStyle.Default.copy(wallpaperUpdatedAt = 1_000L),
            )
        var lowest = Color.Transparent
        var low = Color.Transparent

        rule.setContent {
            GokeTheme(settings = legacySettings, allowGlobalWallpaper = true) {
                lowest = MaterialTheme.colorScheme.surfaceContainerLowest
                low = MaterialTheme.colorScheme.surfaceContainerLow
            }
        }
        rule.waitForIdle()

        assertEquals(Settings.MIN_SURFACE_CONTAINER_LOWEST_ALPHA, lowest.alpha, 0.001f)
        assertEquals(Settings.MIN_OTHER_CARD_OPACITY, low.alpha, 0.001f)
    }
}
