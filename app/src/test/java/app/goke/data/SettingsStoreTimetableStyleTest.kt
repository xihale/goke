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
        assertEquals(TimetableCardSpacing.STANDARD, style.spacing)
        assertEquals(12, style.cornerRadiusDp)
        assertEquals(TimetableCardBackgroundMode.FOLLOW_COURSE, style.backgroundMode)
        assertEquals(TimetableCardStyle.DEFAULT_BACKGROUND_ALPHA, style.backgroundAlpha, 0.001f)
        assertEquals(TimetableCardBorder.NONE, style.border)
        assertEquals(TimetableCardFontSize.STANDARD, style.fontSize)
    }

    @Test
    fun persistsAndReloadsTimetableCardStyleAcrossRestart() {
        val custom =
            TimetableCardStyle(
                spacing = TimetableCardSpacing.LOOSE,
                cornerRadiusDp = 16,
                backgroundMode = TimetableCardBackgroundMode.TRANSLUCENT,
                backgroundAlpha = 0.62f,
                border = TimetableCardBorder.MEDIUM,
                fontSize = TimetableCardFontSize.LARGE,
            )

        val writer = SettingsStore(context)
        writer.update { it.copy(timetableCardStyle = custom) }
        assertFalse(writer.value.timetableCardStyle.isDefault)

        val reloaded = SettingsStore(context).value.timetableCardStyle
        assertEquals(custom, reloaded)
    }

    @Test
    fun normalizesOutOfRangeValuesAndRecoversFromInvalidPrefs() {
        val store = SettingsStore(context)
        store.update {
            it.copy(
                timetableCardStyle =
                    TimetableCardStyle(
                        cornerRadiusDp = 19,
                        backgroundAlpha = 0.05f,
                    ),
            )
        }
        assertEquals(16, store.value.timetableCardStyle.cornerRadiusDp)
        assertEquals(TimetableCardStyle.MIN_ALPHA, store.value.timetableCardStyle.backgroundAlpha, 0.001f)

        context
            .getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit()
            .putString("timetableCardSpacing", "UNKNOWN")
            .putString("timetableCardBackgroundMode", "BROKEN")
            .putString("timetableCardBorder", "INVALID")
            .putString("timetableCardFontSize", "MEGA")
            .putInt("timetableCardCornerRadiusDp", 99)
            .putFloat("timetableCardBackgroundAlpha", 5.0f)
            .commit()

        val recovered = SettingsStore(context).value.timetableCardStyle
        assertEquals(TimetableCardSpacing.STANDARD, recovered.spacing)
        assertEquals(TimetableCardBackgroundMode.FOLLOW_COURSE, recovered.backgroundMode)
        assertEquals(TimetableCardBorder.NONE, recovered.border)
        assertEquals(TimetableCardFontSize.STANDARD, recovered.fontSize)
        assertEquals(24, recovered.cornerRadiusDp)
        assertEquals(TimetableCardStyle.MAX_ALPHA, recovered.backgroundAlpha, 0.001f)
    }
}
