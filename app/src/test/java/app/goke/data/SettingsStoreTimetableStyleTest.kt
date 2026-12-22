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
class SettingsStoreTimetableStyleTest {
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
    fun defaultsMatchOriginalTimetableCardAppearance() {
        val store = SettingsStore(context)
        val style = store.value.timetableCardStyle

        assertTrue(style.isDefault)
        assertFalse(style.hasWallpaper)
        assertEquals(12f, style.cornerRadiusDp, 0.001f)
        assertEquals(1.5f, style.cardInsetDp, 0.001f)
        assertEquals(0f, style.borderWidthDp, 0.001f)
        assertEquals(1.0f, style.cardOpacity, 0.001f)
        assertEquals(1.0f, style.fontScale, 0.001f)
        assertEquals(60f, style.rowHeightDp, 0.001f)
        assertEquals(0L, style.wallpaperUpdatedAt)
        assertEquals(0.18f, style.wallpaperDim, 0.001f)
        assertEquals(WallpaperScaleMode.CROP, style.wallpaperScaleMode)
        assertEquals(1.0f, style.wallpaperScale, 0.001f)
        assertEquals(0f, style.wallpaperOffsetX, 0.001f)
        assertEquals(0f, style.wallpaperOffsetY, 0.001f)
        assertFalse(style.hasWallpaperTransform)
        assertTrue(style.showRoom)
        assertFalse(style.showGridLines)
        assertFalse(style.showOtherWeekCourses)
    }

    @Test
    fun persistsAndReloadsContinuousTimetableCardStyleAcrossRestart() {
        val custom =
            TimetableCardStyle(
                cornerRadiusDp = 18.5f,
                cardInsetDp = 3.2f,
                borderWidthDp = 1.4f,
                cardOpacity = 0.62f,
                fontScale = 1.18f,
                rowHeightDp = 74f,
                wallpaperUpdatedAt = 1_732_000_000_000L,
                wallpaperDim = 0.35f,
                wallpaperScaleMode = WallpaperScaleMode.STRETCH,
                wallpaperScale = 1.65f,
                wallpaperOffsetX = 0.25f,
                wallpaperOffsetY = -0.30f,
                showRoom = false,
                showGridLines = true,
                showOtherWeekCourses = true,
            )

        val writer = SettingsStore(context)
        writer.update { it.copy(timetableCardStyle = custom) }
        assertFalse(writer.value.timetableCardStyle.isDefault)
        assertTrue(writer.value.timetableCardStyle.hasWallpaper)
        assertTrue(writer.value.timetableCardStyle.hasWallpaperTransform)

        val reloaded = SettingsStore(context).value.timetableCardStyle
        assertEquals(custom, reloaded)
        assertFalse(reloaded.resetWallpaperTransform().hasWallpaperTransform)
    }

    @Test
    fun normalizesOutOfRangeValuesAndRecoversFromInvalidPrefs() {
        val store = SettingsStore(context)
        store.update {
            it.copy(
                timetableCardStyle =
                    TimetableCardStyle(
                        cornerRadiusDp = 42f,
                        cardInsetDp = -2f,
                        borderWidthDp = 9f,
                        cardOpacity = 0.02f,
                        fontScale = 2.5f,
                        rowHeightDp = 20f,
                        wallpaperUpdatedAt = -100L,
                        wallpaperDim = 0.99f,
                        wallpaperScale = 12f,
                        wallpaperOffsetX = -5f,
                        wallpaperOffsetY = 5f,
                    ),
            )
        }
        val clamped = store.value.timetableCardStyle
        assertEquals(TimetableCardStyle.MAX_CORNER_RADIUS_DP, clamped.cornerRadiusDp, 0.001f)
        assertEquals(TimetableCardStyle.MIN_CARD_INSET_DP, clamped.cardInsetDp, 0.001f)
        assertEquals(TimetableCardStyle.MAX_BORDER_WIDTH_DP, clamped.borderWidthDp, 0.001f)
        assertEquals(TimetableCardStyle.MIN_CARD_OPACITY, clamped.cardOpacity, 0.001f)
        assertEquals(TimetableCardStyle.MAX_FONT_SCALE, clamped.fontScale, 0.001f)
        assertEquals(TimetableCardStyle.MIN_ROW_HEIGHT_DP, clamped.rowHeightDp, 0.001f)
        assertEquals(0L, clamped.wallpaperUpdatedAt)
        assertEquals(TimetableCardStyle.MAX_WALLPAPER_DIM, clamped.wallpaperDim, 0.001f)
        assertEquals(TimetableCardStyle.MAX_WALLPAPER_SCALE, clamped.wallpaperScale, 0.001f)
        assertEquals(TimetableCardStyle.MIN_WALLPAPER_OFFSET, clamped.wallpaperOffsetX, 0.001f)
        assertEquals(TimetableCardStyle.MAX_WALLPAPER_OFFSET, clamped.wallpaperOffsetY, 0.001f)

        context
            .getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit()
            .putString("timetableCardColorMode", "BROKEN_MODE")
            .putString("timetableWallpaperScaleMode", "BROKEN_SCALE_MODE")
            .putFloat("timetableCardCornerRadiusF", -5f)
            .putFloat("timetableCardOpacity", 5.0f)
            .putFloat("timetableCardRowHeightDp", 150f)
            .commit()

        val recovered = SettingsStore(context).value.timetableCardStyle
        assertEquals(TimetableCardStyle.MIN_CORNER_RADIUS_DP, recovered.cornerRadiusDp, 0.001f)
        assertEquals(TimetableCardStyle.MAX_CARD_OPACITY, recovered.cardOpacity, 0.001f)
        assertEquals(TimetableCardStyle.MAX_ROW_HEIGHT_DP, recovered.rowHeightDp, 0.001f)
        assertEquals(WallpaperScaleMode.CROP, recovered.wallpaperScaleMode)
    }

    @Test
    fun migratesLegacyDiscretePreferencesGracefully() {
        context
            .getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit()
            .putInt("timetableCardCornerRadiusDp", 16)
            .putString("timetableCardSpacing", "COMPACT")
            .putString("timetableCardBorder", "THIN")
            .putString("timetableCardBackgroundMode", "TRANSLUCENT")
            .putFloat("timetableCardBackgroundAlpha", 0.58f)
            .putString("timetableCardFontSize", "SMALL")
            .commit()

        val migrated = SettingsStore(context).value.timetableCardStyle
        assertEquals(16f, migrated.cornerRadiusDp, 0.001f)
        assertEquals(0.5f, migrated.cardInsetDp, 0.001f)
        assertEquals(1.0f, migrated.borderWidthDp, 0.001f)
        assertEquals(0.58f, migrated.cardOpacity, 0.001f)
        assertEquals(0.90f, migrated.fontScale, 0.001f)

        // 验证旧 LOOSE / MEDIUM / LARGE 映射且非 TRANSLUCENT 旧模式保持默认不透明
        context
            .getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .putString("timetableCardSpacing", "LOOSE")
            .putString("timetableCardBorder", "MEDIUM")
            .putString("timetableCardBackgroundMode", "SOLID")
            .putString("timetableCardFontSize", "LARGE")
            .commit()

        val migratedSolid = SettingsStore(context).value.timetableCardStyle
        assertEquals(3.5f, migratedSolid.cardInsetDp, 0.001f)
        assertEquals(2.0f, migratedSolid.borderWidthDp, 0.001f)
        assertEquals(1.0f, migratedSolid.cardOpacity, 0.001f)
        assertEquals(1.15f, migratedSolid.fontScale, 0.001f)
    }

    @Test
    fun persistsShowWeekendAndPreservesExistingDisplayKeys() {
        val initial = SettingsStore(context)
        assertTrue(initial.value.showWeekend)
        assertTrue(initial.value.showTeacher)
        assertTrue(initial.value.weekStartsMonday)

        initial.update {
            it.copy(
                showWeekend = false,
                showTeacher = false,
                weekStartsMonday = false,
            )
        }

        val reloaded = SettingsStore(context).value
        assertFalse(reloaded.showWeekend)
        assertFalse(reloaded.showTeacher)
        assertFalse(reloaded.weekStartsMonday)
    }
}
