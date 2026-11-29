package app.goke.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.goke.data.TimetableCardColorMode
import app.goke.data.TimetableCardStyle
import app.goke.ui.components.effectiveCornerRadius
import app.goke.ui.components.outerInset
import app.goke.ui.components.resolveCourseCardPalette
import app.goke.ui.components.resolveTextStyles
import app.goke.ui.components.verticalInset
import app.goke.ui.screens.Slot
import app.goke.ui.screens.slotBlockSpan
import app.goke.ui.theme.TimetableUnifiedSwatches
import app.goke.ui.theme.autoContrastOnColor
import app.goke.ui.theme.mintColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class TimetableCardStyleTest {
    private fun contrastRatio(
        a: Color,
        b: Color,
    ): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    @Test
    fun effectiveCornerRadiusClampsToHalfBlockHeightAndWidth() {
        val largeCorner = TimetableCardStyle(cornerRadiusDp = 24f)
        assertEquals(16.dp, largeCorner.effectiveCornerRadius(blockHeight = 32.dp))
        assertEquals(24.dp, largeCorner.effectiveCornerRadius(blockHeight = 112.dp))
        assertEquals(18.dp, largeCorner.effectiveCornerRadius(blockHeight = 56.dp, blockWidth = 36.dp))
        assertEquals(0.dp, TimetableCardStyle(cornerRadiusDp = 0f).effectiveCornerRadius(blockHeight = 56.dp))
        assertEquals(0.dp, largeCorner.effectiveCornerRadius(blockHeight = 0.dp))
    }

    @Test
    fun continuousInsetsAndStackedSpanPreserveColumnBounds() {
        val flush = TimetableCardStyle(cardInsetDp = 0f)
        val compact = TimetableCardStyle(cardInsetDp = 0.5f)
        val standard = TimetableCardStyle.Default
        val loose = TimetableCardStyle(cardInsetDp = 3.5f)

        assertEquals(0.dp, flush.outerInset())
        assertEquals(0.dp, flush.verticalInset())
        assertEquals(0.5.dp, compact.outerInset())
        assertEquals(1.dp, compact.verticalInset())
        assertEquals(1.5.dp, standard.outerInset())
        assertEquals(2.dp, standard.verticalInset())
        assertEquals(3.5.dp, loose.outerInset())
        assertEquals(4.dp, loose.verticalInset())

        val colW = 46.dp
        val compactStack = slotBlockSpan(colW, Slot(stacked = true, overlap = 2), compact.outerInset())
        assertTrue(compactStack.first >= 0.dp)
        assertEquals(45.dp, compactStack.second)

        val looseStack = slotBlockSpan(colW, Slot(stacked = true, overlap = 2), loose.outerInset())
        assertEquals(2.5.dp, looseStack.first)
        assertEquals(39.dp, looseStack.second)
    }

    @Test
    fun textStylesScaleContinuouslyAndMatchDefault() {
        val base = TextStyle(fontSize = 11.sp)
        val small = TimetableCardStyle(fontScale = 0.85f).resolveTextStyles(base)
        val standard = TimetableCardStyle.Default.resolveTextStyles(base)
        val large = TimetableCardStyle(fontScale = 1.30f).resolveTextStyles(base)

        assertEquals(11.sp, standard.title.fontSize)
        assertEquals(10.5.sp, standard.roomWide.fontSize)
        assertEquals(10.sp, standard.roomNarrow.fontSize)
        assertEquals(10.sp, standard.taskTime.fontSize)
        assertTrue(small.title.fontSize < standard.title.fontSize)
        assertTrue(standard.title.fontSize < large.title.fontSize)
    }

    @Test
    fun paletteResolutionSupportsColorModesOpacityAndContinuousBorder() {
        val lightScheme = lightColorScheme()
        val darkScheme = darkColorScheme()
        val lightColors = mintColors(dark = false)
        val darkColors = mintColors(dark = true)

        val follow = resolveCourseCardPalette(TimetableCardStyle.Default, 0, lightColors, lightScheme)
        assertEquals(lightColors.bg(0), follow.activeBg)
        assertEquals(lightColors.fg(0), follow.activeFg)
        assertNull(follow.gradientEndBg)
        assertEquals(1f, follow.bgAlpha, 0.001f)
        assertNull(follow.borderWidth)
        assertNull(follow.borderColor)

        val gradientLight =
            resolveCourseCardPalette(
                TimetableCardStyle(colorMode = TimetableCardColorMode.GRADIENT, borderWidthDp = 1.5f),
                3,
                lightColors,
                lightScheme,
            )
        assertEquals(lerp(lightColors.bg(3), lightScheme.surface, 0.14f), gradientLight.activeBg)
        assertEquals(lerp(lightColors.bg(3), lightColors.fg(3), 0.24f), gradientLight.gradientEndBg)
        assertEquals(1.5.dp, gradientLight.borderWidth)
        assertNotNull(gradientLight.borderColor)

        val gradientDark =
            resolveCourseCardPalette(
                TimetableCardStyle(colorMode = TimetableCardColorMode.GRADIENT),
                3,
                darkColors,
                darkScheme,
            )
        assertEquals(lerp(darkColors.bg(3), darkColors.fg(3), 0.22f), gradientDark.activeBg)
        assertEquals(lerp(darkColors.bg(3), darkScheme.surface, 0.30f), gradientDark.gradientEndBg)
        assertEquals(darkColors.fg(3), gradientDark.activeFg)

        // 超低透明度触发 legibility guard 且夹紧到 MIN_CARD_OPACITY
        val lowOpacity =
            resolveCourseCardPalette(
                TimetableCardStyle(cardOpacity = 0.05f, borderWidthDp = 0.05f),
                2,
                lightColors,
                lightScheme,
            )
        assertEquals(TimetableCardStyle.MIN_CARD_OPACITY, lowOpacity.bgAlpha, 0.001f)
        assertNull(lowOpacity.borderWidth)
    }

    @Test
    fun unifiedColorSwatchesAchieveAccessibleContrastInLightAndDark() {
        val lightScheme = lightColorScheme()
        val darkScheme = darkColorScheme()
        val lightColors = mintColors(dark = false)
        val darkColors = mintColors(dark = true)

        assertEquals(12, TimetableUnifiedSwatches.size)
        TimetableUnifiedSwatches.forEach { swatch ->
            val bg = Color(swatch.argb)
            val ink = autoContrastOnColor(bg)
            val ratio = contrastRatio(bg, ink)
            assertTrue("Swatch 0x${swatch.argb.toUInt().toString(16)} contrast $ratio < 4.5", ratio >= 4.5f)

            val style = TimetableCardStyle(colorMode = TimetableCardColorMode.UNIFIED_COLOR, unifiedColorArgb = swatch.argb)
            val lightPalette = resolveCourseCardPalette(style, 0, lightColors, lightScheme)
            val darkPalette = resolveCourseCardPalette(style, 0, darkColors, darkScheme)
            assertEquals(bg, lightPalette.activeBg)
            assertEquals(ink, lightPalette.activeFg)
            assertEquals(bg, darkPalette.activeBg)
            assertEquals(ink, darkPalette.activeFg)
        }
    }
}
