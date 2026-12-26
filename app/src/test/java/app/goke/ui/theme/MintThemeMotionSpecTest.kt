package app.goke.ui.theme

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MintThemeMotionSpecTest {
    @Test
    fun allMotionSpecHelpersDegradeToSnapWhenReduceMotionEnabled() {
        assertTrue(MintTheme.pressSpec<Float>(reduceMotion = true) is SnapSpec)
        assertTrue(MintTheme.expressivePopSpec<Float>(reduceMotion = true) is SnapSpec)
        assertTrue(MintTheme.tuckExitSpec<Float>(reduceMotion = true) is SnapSpec)
        assertTrue(MintTheme.routeSettleSpec<Float>(reduceMotion = true) is SnapSpec)
        assertTrue(MintTheme.overlayEnterSpec<Float>(reduceMotion = true) is SnapSpec)
        assertTrue(MintTheme.gestureSettleSpec<Float>(reduceMotion = true) is SnapSpec)
        assertTrue(MintTheme.liquidGlideSpec<Float>(reduceMotion = true) is SnapSpec)
        assertTrue(MintTheme.layoutSettleSpec<Float>(reduceMotion = true) is SnapSpec)
        assertTrue(MintTheme.burstSpec(reduceMotion = true) is SnapSpec)
    }

    @Test
    fun motionSpecHelpersReturnExpectedPhysicsWhenMotionEnabled() {
        val press = MintTheme.pressSpec<Float>(reduceMotion = false, visibilityThreshold = 0.001f) as SpringSpec
        assertEquals(Spring.DampingRatioNoBouncy, press.dampingRatio, 0.0001f)
        assertEquals(1400f, press.stiffness, 0.0001f)
        assertEquals(0.001f, press.visibilityThreshold)

        val pop = MintTheme.expressivePopSpec<Float>(reduceMotion = false) as SpringSpec
        assertEquals(0.78f, pop.dampingRatio, 0.0001f)
        assertEquals(760f, pop.stiffness, 0.0001f)

        val tuck = MintTheme.tuckExitSpec<Float>(reduceMotion = false) as SpringSpec
        assertEquals(Spring.DampingRatioNoBouncy, tuck.dampingRatio, 0.0001f)
        assertEquals(1100f, tuck.stiffness, 0.0001f)

        val route = MintTheme.routeSettleSpec<Float>(reduceMotion = false, visibilityThreshold = 0.0005f) as SpringSpec
        assertEquals(Spring.DampingRatioNoBouncy, route.dampingRatio, 0.0001f)
        assertEquals(750f, route.stiffness, 0.0001f)
        assertEquals(0.0005f, route.visibilityThreshold)

        val overlayEnter = MintTheme.overlayEnterSpec<Float>(reduceMotion = false) as SpringSpec
        assertEquals(0.92f, overlayEnter.dampingRatio, 0.0001f)
        assertEquals(640f, overlayEnter.stiffness, 0.0001f)

        val gesture = MintTheme.gestureSettleSpec<Float>(reduceMotion = false) as SpringSpec
        assertEquals(0.85f, gesture.dampingRatio, 0.0001f)
        assertEquals(750f, gesture.stiffness, 0.0001f)

        val liquid = MintTheme.liquidGlideSpec<Float>(reduceMotion = false) as SpringSpec
        assertEquals(0.76f, liquid.dampingRatio, 0.0001f)
        assertEquals(480f, liquid.stiffness, 0.0001f)

        val layout = MintTheme.layoutSettleSpec<Float>(reduceMotion = false) as SpringSpec
        assertEquals(0.85f, layout.dampingRatio, 0.0001f)
        assertEquals(Spring.StiffnessMediumLow, layout.stiffness, 0.0001f)

        val burst = MintTheme.burstSpec(reduceMotion = false) as TweenSpec
        assertEquals(360, burst.durationMillis)
    }
}
