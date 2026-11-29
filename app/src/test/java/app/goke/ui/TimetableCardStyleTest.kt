package app.goke.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.goke.data.TimetableCardBackgroundMode
import app.goke.data.TimetableCardBorder
import app.goke.data.TimetableCardFontSize
import app.goke.data.TimetableCardSpacing
import app.goke.data.TimetableCardStyle
import app.goke.ui.components.cornerRadiusDpAt
import app.goke.ui.components.cornerRadiusIndex
import app.goke.ui.components.effectiveCornerRadius
import app.goke.ui.components.outerInset
import app.goke.ui.components.resolveCourseCardPalette
import app.goke.ui.components.resolveTextStyles
import app.goke.ui.components.verticalInset
import app.goke.ui.screens.Slot
import app.goke.ui.screens.slotBlockSpan
import app.goke.ui.theme.mintColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableCardStyleTest {
    @Test
    fun effectiveCornerRadiusClampsToHalfBlockHeightAndWidth() {
        val largeCorner = TimetableCardStyle(cornerRadiusDp = 24)
        assertEquals(16.dp, largeCorner.effectiveCornerRadius(blockHeight = 32.dp))
        assertEquals(24.dp, largeCorner.effectiveCornerRadius(blockHeight = 112.dp))
        assertEquals(18.dp, largeCorner.effectiveCornerRadius(blockHeight = 56.dp, blockWidth = 36.dp))
        assertEquals(0.dp, TimetableCardStyle(cornerRadiusDp = 0).effectiveCornerRadius(blockHeight = 56.dp))
        assertEquals(0.dp, largeCorner.effectiveCornerRadius(blockHeight = 0.dp))
    }

    @Test
    fun spacingInsetsAndStackedSpanPreserveColumnBounds() {
        val compact = TimetableCardStyle(spacing = TimetableCardSpacing.COMPACT)
        val standard = TimetableCardStyle(spacing = TimetableCardSpacing.STANDARD)
        val loose = TimetableCardStyle(spacing = TimetableCardSpacing.LOOSE)

        assertEquals(0.5.dp, compact.outerInset())
        assertEquals(1.5.dp, standard.outerInset())
        assertEquals(3.5.dp, loose.outerInset())
        assertTrue(compact.verticalInset() < standard.verticalInset())
        assertTrue(standard.verticalInset() < loose.verticalInset())

        val colW = 46.dp
        val compactStack = slotBlockSpan(colW, Slot(stacked = true, overlap = 2), compact.outerInset())
        assertTrue(compactStack.first >= 0.dp)
        assertEquals(45.dp, compactStack.second)

        val looseStack = slotBlockSpan(colW, Slot(stacked = true, overlap = 2), loose.outerInset())
        assertEquals(2.5.dp, looseStack.first)
        assertEquals(39.dp, looseStack.second)
    }

    @Test
    fun textStylesScaleMonotonicallyAndMatchDefault() {
        val base = TextStyle(fontSize = 11.sp)
        val small = TimetableCardStyle(fontSize = TimetableCardFontSize.SMALL).resolveTextStyles(base)
        val standard = TimetableCardStyle(fontSize = TimetableCardFontSize.STANDARD).resolveTextStyles(base)
        val large = TimetableCardStyle(fontSize = TimetableCardFontSize.LARGE).resolveTextStyles(base)

        assertEquals(11.sp, standard.title.fontSize)
        assertEquals(10.5.sp, standard.roomWide.fontSize)
        assertEquals(10.sp, standard.roomNarrow.fontSize)
        assertTrue(small.title.fontSize < standard.title.fontSize)
        assertTrue(standard.title.fontSize < large.title.fontSize)
    }

    @Test
    fun paletteResolutionSupportsAllBackgroundModesAndBordersInLightAndDark() {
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

        val solidLight =
            resolveCourseCardPalette(
                TimetableCardStyle(backgroundMode = TimetableCardBackgroundMode.SOLID, border = TimetableCardBorder.THIN),
                1,
                lightColors,
                lightScheme,
            )
        assertEquals(lightScheme.surfaceContainerLow, solidLight.activeBg)
        assertEquals(lightColors.fg(1), solidLight.activeFg)
        assertEquals(1.dp, solidLight.borderWidth)
        assertNotNull(solidLight.borderColor)

        val solidDark =
            resolveCourseCardPalette(
                TimetableCardStyle(backgroundMode = TimetableCardBackgroundMode.SOLID, border = TimetableCardBorder.MEDIUM),
                1,
                darkColors,
                darkScheme,
            )
        assertEquals(darkScheme.surfaceContainerHighest, solidDark.activeBg)
        assertEquals(darkColors.fg(1), solidDark.activeFg)
        assertEquals(2.dp, solidDark.borderWidth)
        assertNotEquals(
            resolveCourseCardPalette(TimetableCardStyle(backgroundMode = TimetableCardBackgroundMode.SOLID), 0, lightColors, lightScheme).activeFg,
            solidLight.activeFg,
        )

        val translucent =
            resolveCourseCardPalette(
                TimetableCardStyle(backgroundMode = TimetableCardBackgroundMode.TRANSLUCENT, backgroundAlpha = 0.5f),
                2,
                lightColors,
                lightScheme,
            )
        assertEquals(0.5f, translucent.bgAlpha, 0.001f)
        assertNull(translucent.gradientEndBg)

        val gradientLight =
            resolveCourseCardPalette(
                TimetableCardStyle(backgroundMode = TimetableCardBackgroundMode.GRADIENT),
                3,
                lightColors,
                lightScheme,
            )
        assertEquals(lerp(lightColors.bg(3), lightScheme.surface, 0.22f), gradientLight.activeBg)
        assertEquals(lerp(lightColors.bg(3), lightColors.fg(3), 0.14f), gradientLight.gradientEndBg)
        assertEquals(1f, gradientLight.bgAlpha, 0.001f)

        val gradientDark =
            resolveCourseCardPalette(
                TimetableCardStyle(backgroundMode = TimetableCardBackgroundMode.GRADIENT),
                3,
                darkColors,
                darkScheme,
            )
        assertEquals(lerp(darkColors.bg(3), darkColors.fg(3), 0.14f), gradientDark.activeBg)
        assertEquals(lerp(darkColors.bg(3), darkScheme.surface, 0.26f), gradientDark.gradientEndBg)
        assertEquals(darkColors.fg(3), gradientDark.activeFg)
        assertEquals(1f, gradientDark.bgAlpha, 0.001f)
    }

    @Test
    fun cornerRadiusDiscreteIndexHelpersRoundTripAndClamp() {
        TimetableCardStyle.ALLOWED_CORNER_RADII_DP.forEachIndexed { idx, dp ->
            assertEquals(idx, TimetableCardStyle(cornerRadiusDp = dp).cornerRadiusIndex())
            assertEquals(dp, cornerRadiusDpAt(idx))
        }
        assertEquals(0, cornerRadiusDpAt(-3))
        assertEquals(24, cornerRadiusDpAt(99))
        assertEquals(3, TimetableCardStyle(cornerRadiusDp = 13).cornerRadiusIndex())
    }
}
