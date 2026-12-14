package app.goke.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldDragMathTest {
    @Test
    fun opensAboveWhenTopClearanceIsSufficient() {
        assertTrue(
            HoldDragMath.shouldOpenAbove(
                anchorTopInWindowPx = 600f,
                menuHeightPx = 188f,
                gapPx = 8f,
                minTopClearancePx = 48f,
            ),
        )
        assertFalse(
            HoldDragMath.shouldOpenAbove(
                anchorTopInWindowPx = 120f,
                menuHeightPx = 188f,
                gapPx = 8f,
                minTopClearancePx = 48f,
            ),
        )
    }

    @Test
    fun hitTestsRowsAboveTrigger() {
        // 4 rows * 44px + 2 * 6px pad = 188px; gap = 8px -> menuTop = -196px
        // Row 0: [-190, -146), Row 1: [-146, -102), Row 2: [-102, -58), Row 3: [-58, -14)
        fun hit(
            x: Float,
            y: Float,
        ) = HoldDragMath.hitTestIndex(
            pointerLocalX = x,
            pointerLocalY = y,
            anchorHeightPx = 48f,
            menuLeftRelativeToAnchorPx = -50f,
            menuWidthPx = 150f,
            menuPaddingVerticalPx = 6f,
            rowHeightPx = 44f,
            gapPx = 8f,
            optionCount = 4,
            openAbove = true,
            horizontalSlopPx = 36f,
        )

        assertEquals(3, hit(20f, -20f))
        assertEquals(2, hit(20f, -70f))
        assertEquals(1, hit(20f, -120f))
        assertEquals(0, hit(20f, -180f))
        // Back on trigger -> null (cancel)
        assertNull(hit(20f, 10f))
        // Above top of menu -> null
        assertNull(hit(20f, -210f))
        // Within horizontal slop -> valid
        assertEquals(2, hit(-80f, -70f))
        // Far outside horizontal slop -> null
        assertNull(hit(-120f, -70f))
    }

    @Test
    fun hitTestsRowsBelowTrigger() {
        // anchorHeight = 48, gap = 8 -> menuTop = 56, pad = 6 -> row 0 starts at 62
        fun hit(y: Float) =
            HoldDragMath.hitTestIndex(
                pointerLocalX = 10f,
                pointerLocalY = y,
                anchorHeightPx = 48f,
                menuLeftRelativeToAnchorPx = -20f,
                menuWidthPx = 140f,
                menuPaddingVerticalPx = 6f,
                rowHeightPx = 44f,
                gapPx = 8f,
                optionCount = 3,
                openAbove = false,
                horizontalSlopPx = 36f,
            )

        assertNull(hit(20f))
        assertEquals(0, hit(70f))
        assertEquals(1, hit(115f))
        assertEquals(2, hit(160f))
        assertNull(hit(200f))
    }

    @Test
    fun magneticMicroDriftScalesAndClamps() {
        assertEquals(0f, HoldDragMath.magneticMicroDrift(0f, maxDriftPx = 10f), 1e-4f)
        assertEquals(1.4f, HoldDragMath.magneticMicroDrift(10f, maxDriftPx = 10f, factor = 0.14f), 1e-4f)
        assertEquals(-1.4f, HoldDragMath.magneticMicroDrift(-10f, maxDriftPx = 10f, factor = 0.14f), 1e-4f)
        assertEquals(3.5f, HoldDragMath.magneticMicroDrift(100f, maxDriftPx = 3.5f, factor = 0.14f), 1e-4f)
        assertEquals(-3.5f, HoldDragMath.magneticMicroDrift(-100f, maxDriftPx = 3.5f, factor = 0.14f), 1e-4f)
        assertEquals(0f, HoldDragMath.magneticMicroDrift(10f, maxDriftPx = 0f), 1e-4f)
    }

    @Test
    fun rubberBandIsSymmetricMonotonicAndBounded() {
        assertEquals(0f, HoldDragMath.rubberBand(0f, limitPx = 18f), 1e-4f)
        val rSmall = HoldDragMath.rubberBand(10f, limitPx = 18f)
        val rMed = HoldDragMath.rubberBand(30f, limitPx = 18f)
        val rHuge = HoldDragMath.rubberBand(500f, limitPx = 18f)
        assertTrue(rSmall > 0f)
        assertTrue(rMed > rSmall)
        assertTrue(rHuge > rMed)
        assertTrue(rHuge <= 18f)
        assertEquals(-rMed, HoldDragMath.rubberBand(-30f, limitPx = 18f), 1e-4f)
    }

    @Test
    fun hitTestAtOffsetSupportsVariableHeightsAndMicroDrift() {
        // Row 0: [6, 50) height 44 (center 28)
        // Row 1: [50, 110) height 60 (subtitle row, center 80)
        // Row 2: [110, 154) height 44 (center 132)
        val tops = floatArrayOf(6f, 50f, 110f)
        val heights = floatArrayOf(44f, 60f, 44f)
        val menuTop = -168f

        val hit1Center =
            HoldDragMath.hitTestAtOffset(
                pointerLocalX = 20f,
                pointerLocalY = menuTop + 80f,
                menuLeftRelativeToAnchorPx = -40f,
                menuTopRelativeToAnchorPx = menuTop,
                menuWidthPx = 160f,
                rowTopsPx = tops,
                rowHeightsPx = heights,
                optionCount = 3,
                openAbove = true,
                horizontalSlopPx = 36f,
                overshootZonePx = 28f,
                maxMicroDriftPx = 5f,
                rubberLimitPx = 12f,
            )
        assertEquals(1, hit1Center.index)
        assertEquals(0f, hit1Center.microDriftYPx, 1e-4f)
        assertEquals(0f, hit1Center.rubberBandYPx, 1e-4f)

        val hit1Lower =
            HoldDragMath.hitTestAtOffset(
                pointerLocalX = 20f,
                pointerLocalY = menuTop + 100f,
                menuLeftRelativeToAnchorPx = -40f,
                menuTopRelativeToAnchorPx = menuTop,
                menuWidthPx = 160f,
                rowTopsPx = tops,
                rowHeightsPx = heights,
                optionCount = 3,
                openAbove = true,
                horizontalSlopPx = 36f,
                overshootZonePx = 28f,
                maxMicroDriftPx = 5f,
                rubberLimitPx = 12f,
            )
        assertEquals(1, hit1Lower.index)
        assertTrue(hit1Lower.microDriftYPx > 0f)
        assertEquals(0f, hit1Lower.rubberBandYPx, 1e-4f)

        val hit2 =
            HoldDragMath.hitTestAtOffset(
                pointerLocalX = 20f,
                pointerLocalY = menuTop + 120f,
                menuLeftRelativeToAnchorPx = -40f,
                menuTopRelativeToAnchorPx = menuTop,
                menuWidthPx = 160f,
                rowTopsPx = tops,
                rowHeightsPx = heights,
                optionCount = 3,
                openAbove = true,
                horizontalSlopPx = 36f,
                overshootZonePx = 28f,
                maxMicroDriftPx = 5f,
                rubberLimitPx = 12f,
            )
        assertEquals(2, hit2.index)
        assertTrue(hit2.microDriftYPx < 0f)
    }

    @Test
    fun hitTestAtOffsetRubberBandsOnlyOnFarEdgeWithinOvershootZone() {
        val tops = floatArrayOf(6f, 50f, 94f)
        val heights = floatArrayOf(44f, 44f, 44f)
        val menuTopAbove = -152f

        // Open above: far edge is top (menuY < 6f). Overshoot by 16px -> keeps row 0 + negative rubberBand
        val farOvershootAbove =
            HoldDragMath.hitTestAtOffset(
                pointerLocalX = 20f,
                pointerLocalY = menuTopAbove - 10f,
                menuLeftRelativeToAnchorPx = -40f,
                menuTopRelativeToAnchorPx = menuTopAbove,
                menuWidthPx = 160f,
                rowTopsPx = tops,
                rowHeightsPx = heights,
                optionCount = 3,
                openAbove = true,
                horizontalSlopPx = 36f,
                overshootZonePx = 28f,
                maxMicroDriftPx = 5f,
                rubberLimitPx = 12f,
            )
        assertEquals(0, farOvershootAbove.index)
        assertTrue(farOvershootAbove.rubberBandYPx < 0f)

        // Open above: beyond overshootZonePx -> cancel (null)
        val tooFarAbove =
            HoldDragMath.hitTestAtOffset(
                pointerLocalX = 20f,
                pointerLocalY = menuTopAbove - 40f,
                menuLeftRelativeToAnchorPx = -40f,
                menuTopRelativeToAnchorPx = menuTopAbove,
                menuWidthPx = 160f,
                rowTopsPx = tops,
                rowHeightsPx = heights,
                optionCount = 3,
                openAbove = true,
                horizontalSlopPx = 36f,
                overshootZonePx = 28f,
                maxMicroDriftPx = 5f,
                rubberLimitPx = 12f,
            )
        assertNull(tooFarAbove.index)

        // Open above: near edge toward trigger (menuY > 138f) -> cancel immediately (no rubber-band)
        val nearEdgeAbove =
            HoldDragMath.hitTestAtOffset(
                pointerLocalX = 20f,
                pointerLocalY = menuTopAbove + 145f,
                menuLeftRelativeToAnchorPx = -40f,
                menuTopRelativeToAnchorPx = menuTopAbove,
                menuWidthPx = 160f,
                rowTopsPx = tops,
                rowHeightsPx = heights,
                optionCount = 3,
                openAbove = true,
                horizontalSlopPx = 36f,
                overshootZonePx = 28f,
                maxMicroDriftPx = 5f,
                rubberLimitPx = 12f,
            )
        assertNull(nearEdgeAbove.index)

        // Open below: far edge is bottom (menuY > 138f). Overshoot by 12px -> keeps row 2 + positive rubberBand
        val menuTopBelow = 56f
        val farOvershootBelow =
            HoldDragMath.hitTestAtOffset(
                pointerLocalX = 20f,
                pointerLocalY = menuTopBelow + 150f,
                menuLeftRelativeToAnchorPx = -40f,
                menuTopRelativeToAnchorPx = menuTopBelow,
                menuWidthPx = 160f,
                rowTopsPx = tops,
                rowHeightsPx = heights,
                optionCount = 3,
                openAbove = false,
                horizontalSlopPx = 36f,
                overshootZonePx = 28f,
                maxMicroDriftPx = 5f,
                rubberLimitPx = 12f,
            )
        assertEquals(2, farOvershootBelow.index)
        assertTrue(farOvershootBelow.rubberBandYPx > 0f)

        // Open below: near edge toward trigger (menuY < 6f) -> cancel immediately
        val nearEdgeBelow =
            HoldDragMath.hitTestAtOffset(
                pointerLocalX = 20f,
                pointerLocalY = menuTopBelow - 2f,
                menuLeftRelativeToAnchorPx = -40f,
                menuTopRelativeToAnchorPx = menuTopBelow,
                menuWidthPx = 160f,
                rowTopsPx = tops,
                rowHeightsPx = heights,
                optionCount = 3,
                openAbove = false,
                horizontalSlopPx = 36f,
                overshootZonePx = 28f,
                maxMicroDriftPx = 5f,
                rubberLimitPx = 12f,
            )
        assertNull(nearEdgeBelow.index)
    }

    @Test
    fun hitTestAtOffsetRespectsHorizontalSlop() {
        val tops = floatArrayOf(6f, 50f)
        val heights = floatArrayOf(44f, 44f)
        val insideSlop =
            HoldDragMath.hitTestAtOffset(
                pointerLocalX = -70f,
                pointerLocalY = 70f,
                menuLeftRelativeToAnchorPx = -40f,
                menuTopRelativeToAnchorPx = 50f,
                menuWidthPx = 140f,
                rowTopsPx = tops,
                rowHeightsPx = heights,
                optionCount = 2,
                openAbove = false,
                horizontalSlopPx = 36f,
                overshootZonePx = 28f,
                maxMicroDriftPx = 5f,
                rubberLimitPx = 12f,
            )
        assertEquals(0, insideSlop.index)

        val outsideSlop =
            HoldDragMath.hitTestAtOffset(
                pointerLocalX = -90f,
                pointerLocalY = 70f,
                menuLeftRelativeToAnchorPx = -40f,
                menuTopRelativeToAnchorPx = 50f,
                menuWidthPx = 140f,
                rowTopsPx = tops,
                rowHeightsPx = heights,
                optionCount = 2,
                openAbove = false,
                horizontalSlopPx = 36f,
                overshootZonePx = 28f,
                maxMicroDriftPx = 5f,
                rubberLimitPx = 12f,
            )
        assertNull(outsideSlop.index)
    }
}
