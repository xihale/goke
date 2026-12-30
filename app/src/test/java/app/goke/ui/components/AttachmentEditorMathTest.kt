package app.goke.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentEditorMathTest {
    @Test
    fun magneticDisplayWidthClampsStrictlyBetweenThreeAndOneColumnsUnderReduceMotion() {
        val containerWidth = 320f
        val gapPx = 8f
        val minColW = tileWidthForColumns(containerWidth, 3, gapPx)
        val midColW = tileWidthForColumns(containerWidth, 2, gapPx)
        val maxColW = tileWidthForColumns(containerWidth, 1, gapPx)

        // Below 3-column width clamps strictly to minColW (no 0.86f undershoot).
        assertEquals(
            minColW,
            magneticDisplayWidth(
                rawWidthPx = minColW * 0.5f,
                containerWidth = containerWidth,
                snappedCols = 3,
                gapPx = gapPx,
                reduceMotion = true,
            ),
            1e-4f,
        )

        // Above 1-column width clamps strictly to maxColW (no 1.03f overshoot).
        assertEquals(
            maxColW,
            magneticDisplayWidth(
                rawWidthPx = maxColW * 1.2f,
                containerWidth = containerWidth,
                snappedCols = 1,
                gapPx = gapPx,
                reduceMotion = true,
            ),
            1e-4f,
        )

        // Inside bounds near a snap target tracks rawWidthPx 1:1 with zero magnetic pull.
        val nearTwoCols = midColW + 10f
        assertEquals(
            nearTwoCols,
            magneticDisplayWidth(
                rawWidthPx = nearTwoCols,
                containerWidth = containerWidth,
                snappedCols = 2,
                gapPx = gapPx,
                reduceMotion = true,
            ),
            1e-4f,
        )
    }

    @Test
    fun magneticDisplayWidthPreservesOvershootAndMagneticPullWhenReduceMotionDisabled() {
        val containerWidth = 320f
        val gapPx = 8f
        val minColW = tileWidthForColumns(containerWidth, 3, gapPx)
        val midColW = tileWidthForColumns(containerWidth, 2, gapPx)
        val maxColW = tileWidthForColumns(containerWidth, 1, gapPx)

        val undershoot =
            magneticDisplayWidth(
                rawWidthPx = minColW * 0.5f,
                containerWidth = containerWidth,
                snappedCols = 3,
                gapPx = gapPx,
                reduceMotion = false,
            )
        assertTrue("Expected undershoot below minColW ($minColW), got $undershoot", undershoot < minColW)

        val overshoot =
            magneticDisplayWidth(
                rawWidthPx = maxColW * 1.2f,
                containerWidth = containerWidth,
                snappedCols = 1,
                gapPx = gapPx,
                reduceMotion = false,
            )
        assertTrue("Expected overshoot above maxColW ($maxColW), got $overshoot", overshoot > maxColW)

        val nearTwoCols = midColW + 10f
        val pulled =
            magneticDisplayWidth(
                rawWidthPx = nearTwoCols,
                containerWidth = containerWidth,
                snappedCols = 2,
                gapPx = gapPx,
                reduceMotion = false,
            )
        assertTrue("Expected magnetic pull toward midColW ($midColW), got $pulled", pulled > midColW && pulled < nearTwoCols)
    }
}
