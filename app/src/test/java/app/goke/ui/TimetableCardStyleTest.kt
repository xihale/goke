package app.goke.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.goke.data.TimetableCardStyle
import app.goke.ui.components.effectiveCornerRadius
import app.goke.ui.components.outerInset
import app.goke.ui.components.resolveCourseCardPalette
import app.goke.ui.components.resolveTextStyles
import app.goke.ui.components.verticalInset
import app.goke.ui.screens.Slot
import app.goke.ui.screens.slotBlockSpan
import app.goke.ui.theme.mintColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableCardStyleTest {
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
    fun paletteResolutionUsesCourseColorWithOpacityAndContinuousBorder() {
        val lightScheme = lightColorScheme()
        val darkScheme = darkColorScheme()
        val lightColors = mintColors(dark = false)
        val darkColors = mintColors(dark = true)

        val defaultLight = resolveCourseCardPalette(TimetableCardStyle.Default, 0, lightColors, lightScheme)
        assertEquals(lightColors.bg(0), defaultLight.activeBg)
        assertEquals(lightColors.fg(0), defaultLight.activeFg)
        assertEquals(1f, defaultLight.bgAlpha, 0.001f)
        assertNull(defaultLight.borderWidth)
        assertNull(defaultLight.borderColor)

        val borderedDark =
            resolveCourseCardPalette(
                TimetableCardStyle(cardOpacity = 0.80f, borderWidthDp = 1.5f),
                3,
                darkColors,
                darkScheme,
            )
        assertEquals(darkColors.bg(3), borderedDark.activeBg)
        assertEquals(darkColors.fg(3), borderedDark.activeFg)
        assertEquals(0.80f, borderedDark.bgAlpha, 0.001f)
        assertEquals(1.5.dp, borderedDark.borderWidth)
        assertNotNull(borderedDark.borderColor)

        // 超低透明度触发 legibility guard 且夹紧到 MIN_CARD_OPACITY
        val lowOpacity =
            resolveCourseCardPalette(
                TimetableCardStyle(cardOpacity = 0.05f, borderWidthDp = 0.05f),
                2,
                lightColors,
                lightScheme,
            )
        assertEquals(lightColors.bg(2), lowOpacity.activeBg)
        assertEquals(lerp(lightColors.fg(2), lightScheme.onSurface, 0.55f), lowOpacity.activeFg)
        assertEquals(TimetableCardStyle.MIN_CARD_OPACITY, lowOpacity.bgAlpha, 0.001f)
        assertNull(lowOpacity.borderWidth)
    }
}
