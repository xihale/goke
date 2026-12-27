package app.goke.data

import android.content.Context
import app.goke.SmokeTestApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class SettingsFrostedAppearanceTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context
            .getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun legacyOtherCardOpacityBelowFloorClampsOnReadAndUpdate() {
        context
            .getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit()
            .putFloat("otherCardOpacity", 0.06f)
            .commit()

        val loaded = SettingsStore(context).value
        assertEquals(Settings.MIN_OTHER_CARD_OPACITY, loaded.otherCardOpacity, 0.0001f)

        val store = SettingsStore(context)
        store.update { it.copy(otherCardOpacity = 0.06f) }
        assertEquals(Settings.MIN_OTHER_CARD_OPACITY, store.value.otherCardOpacity, 0.0001f)

        val reloaded = SettingsStore(context).value
        assertEquals(Settings.MIN_OTHER_CARD_OPACITY, reloaded.otherCardOpacity, 0.0001f)
    }

    @Test
    fun resetFrostedDefaultsRestoresFiveSlidersWithoutRemovingWallpaper() {
        val customStyle =
            TimetableCardStyle.Default.copy(
                wallpaperUpdatedAt = 1_732_000_000_000L,
                cornerRadiusDp = 18f,
            )
        val store = SettingsStore(context)
        store.update {
            it.copy(
                timetableCardStyle = customStyle,
                wallpaperAllScreens = true,
                timetableWallpaperBlurDp = 28f,
                otherWallpaperBlurDp = 42f,
                otherWallpaperDim = 0.65f,
                otherCardOpacity = 0.22f,
                foregroundBlurDp = 30f,
            )
        }

        store.update { it.resetFrostedDefaults() }

        val defaults = Settings()
        val after = store.value
        assertEquals(defaults.timetableWallpaperBlurDp, after.timetableWallpaperBlurDp, 0.0001f)
        assertEquals(defaults.otherWallpaperBlurDp, after.otherWallpaperBlurDp, 0.0001f)
        assertEquals(defaults.otherWallpaperDim, after.otherWallpaperDim, 0.0001f)
        assertEquals(defaults.otherCardOpacity, after.otherCardOpacity, 0.0001f)
        assertEquals(defaults.foregroundBlurDp, after.foregroundBlurDp, 0.0001f)
        assertTrue(after.timetableCardStyle.hasWallpaper)
        assertEquals(customStyle, after.timetableCardStyle)

        val reloaded = SettingsStore(context).value
        assertEquals(defaults.otherCardOpacity, reloaded.otherCardOpacity, 0.0001f)
        assertEquals(defaults.foregroundBlurDp, reloaded.foregroundBlurDp, 0.0001f)
        assertTrue(reloaded.timetableCardStyle.hasWallpaper)
    }

    @Test
    fun legacyThemeScopeShellPreferenceDeserializesSafely() {
        context
            .getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("themeScopeShell", false)
            .commit()

        val loaded = SettingsStore(context).value
        assertFalse(loaded.themeScopeShell)
    }
}
