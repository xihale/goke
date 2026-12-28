package app.goke.ui.theme

import android.content.Context
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.data.TimetableCardStyle
import app.goke.ui.components.resolveCourseCardPalette
import app.goke.widget.WidgetKit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class CustomCourseColorTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun resolveBgAndFgFallBackToColorIndexWhenCustomColorIsNull() {
        for (dark in listOf(false, true)) {
            val colors = mintColors(dark)
            for (i in 0 until 8) {
                assertEquals(colors.bg(i), colors.resolveBg(i, null))
                assertEquals(colors.fg(i), colors.resolveFg(i, null))
            }
        }
    }

    @Test
    fun resolveCustomCourseColorsGuaranteesWcagAaContrastAndOpaqueAlphaInLightAndDarkModes() {
        val testColors =
            ExtendedCourseColorPresets +
                listOf(
                    0xFF000000.toInt(), // pure black
                    0xFFFFFFFF.toInt(), // pure white
                    0xFF808080.toInt(), // mid gray
                    0xFFFF0000.toInt(), // pure red
                    0xFF00FF00.toInt(), // pure green
                    0xFF0000FF.toInt(), // pure blue
                    0xFFFFFF00.toInt(), // pure yellow
                    0xFF00FFFF.toInt(), // pure cyan
                    0xFFFF00FF.toInt(), // pure magenta
                    0x00E55353, // zero-alpha translucent
                    0x401E9B9B, // partial-alpha translucent
                )

        for (dark in listOf(false, true)) {
            val colors = mintColors(dark)
            for (argb in testColors) {
                val bg = colors.resolveBg(0, argb).toArgb()
                val fg = colors.resolveFg(0, argb).toArgb()
                assertEquals("bg alpha must be opaque for ${Integer.toHexString(argb)}", 0xFF, (bg ushr 24) and 0xFF)
                assertEquals("fg alpha must be opaque for ${Integer.toHexString(argb)}", 0xFF, (fg ushr 24) and 0xFF)
                val contrast = ColorUtils.calculateContrast(fg, bg)
                assertTrue(
                    "contrast $contrast < 4.5 for argb=${Integer.toHexString(argb)} dark=$dark",
                    contrast >= 4.5,
                )
            }
        }
    }

    @Test
    fun resolveCourseCardPaletteAndWidgetKitRespectCustomColor() {
        val customArgb = 0xFFE55353.toInt()
        val lightColors = mintColors(false)
        val darkColors = mintColors(true)

        val defaultLight = resolveCourseCardPalette(TimetableCardStyle.Default, 0, lightColors, lightColorScheme(), null)
        val customLight = resolveCourseCardPalette(TimetableCardStyle.Default, 0, lightColors, lightColorScheme(), customArgb)
        assertEquals(lightColors.bg(0), defaultLight.activeBg)
        assertEquals(lightColors.resolveBg(0, customArgb), customLight.activeBg)
        assertEquals(lightColors.resolveFg(0, customArgb), customLight.activeFg)
        assertNotEquals(defaultLight.activeBg, customLight.activeBg)

        val customDark = resolveCourseCardPalette(TimetableCardStyle.Default, 0, darkColors, darkColorScheme(), customArgb)
        assertEquals(darkColors.resolveBg(0, customArgb), customDark.activeBg)
        assertEquals(darkColors.resolveFg(0, customArgb), customDark.activeFg)

        val defaultWidget = WidgetKit.courseColors(ctx, 0)
        val customWidget = WidgetKit.courseColors(ctx, 0, customColor = customArgb)
        assertNotEquals(defaultWidget.first, customWidget.first)
        assertEquals(customWidget.second, WidgetKit.courseFg(ctx, 0, customColor = customArgb))
        assertTrue(ColorUtils.calculateContrast(customWidget.second, customWidget.first) >= 4.5)
    }

    @Test
    fun widgetRowsResolveCustomColorInLightAndDarkModes() {
        val customArgb = 0xFF9354C9.toInt()
        val todayRow =
            app.goke.widget.TodayWidgetProvider.Row(
                key = "c1",
                time = "08:00",
                endTime = "09:35",
                title = "高等数学",
                sub = "教A-101",
                code = null,
                colorIndex = 2,
                customColor = customArgb,
                priority = 0,
                overdue = false,
                ongoing = false,
                finished = false,
                taskId = null,
                targetUri = "goke://timetable",
                courseId = "c1",
            )
        val scheduleRow =
            app.goke.widget.ScheduleWidgetProvider.Row(
                key = "c1",
                courseId = "c1",
                courseDate = "2026-09-01",
                startPeriod = 1,
                endPeriod = 2,
                startTime = "08:00",
                endTime = "09:35",
                name = "高等数学",
                room = "教A-101",
                colorIndex = 2,
                customColor = customArgb,
                phase = WidgetKit.TimePhase.UPCOMING,
                progress = 0f,
            )

        for (dark in listOf(false, true)) {
            val colors = mintColors(dark)
            assertNotEquals(colors.bg(todayRow.colorIndex), colors.resolveBg(todayRow.colorIndex, todayRow.customColor))
            assertNotEquals(colors.fg(todayRow.colorIndex), colors.resolveFg(todayRow.colorIndex, todayRow.customColor))
            assertEquals(
                colors.resolveFg(todayRow.colorIndex, todayRow.customColor),
                colors.resolveFg(scheduleRow.colorIndex, scheduleRow.customColor),
            )
            assertEquals(colors.bg(todayRow.colorIndex), colors.resolveBg(todayRow.colorIndex, null))
            assertEquals(colors.fg(todayRow.colorIndex), colors.resolveFg(todayRow.colorIndex, null))
        }
    }
}
