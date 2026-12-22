package app.goke.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import app.goke.SmokeTestApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class WidgetCompatAndTransitionTest {
    class RecordingActivity : Activity() {
        val calls = mutableListOf<String>()

        override fun overrideActivityTransition(
            overrideType: Int,
            enterAnim: Int,
            exitAnim: Int,
        ) {
            calls += "overrideActivityTransition:$overrideType:$enterAnim:$exitAnim"
            super.overrideActivityTransition(overrideType, enterAnim, exitAnim)
        }

        override fun finish() {
            calls += "finish"
            super.finish()
        }

        @Deprecated("Testing legacy fallback")
        @Suppress("DEPRECATION")
        override fun overridePendingTransition(
            enterAnim: Int,
            exitAnim: Int,
        ) {
            calls += "overridePendingTransition:$enterAnim:$exitAnim"
            super.overridePendingTransition(enterAnim, exitAnim)
        }
    }

    private inline fun withSdkInt(
        sdkInt: Int,
        block: () -> Unit,
    ) {
        val prev = Build.VERSION.SDK_INT
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdkInt)
        try {
            block()
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", prev)
        }
    }

    @Test
    fun extractAppWidgetSizesFiltersPositiveEntries() {
        val options =
            Bundle().apply {
                putParcelableArrayList(
                    AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(SizeF(180f, 110f), SizeF(0f, 100f), SizeF(250f, -1f), SizeF(320f, 200f)),
                )
            }
        assertEquals(listOf(SizeF(180f, 110f), SizeF(320f, 200f)), WidgetKit.extractAppWidgetSizes(options))
        assertTrue(WidgetKit.extractAppWidgetSizes(null).isEmpty())
    }

    @Test
    fun extractAppWidgetSizesWorksOnApi32AndGuardsPreApi31() {
        val options =
            Bundle().apply {
                putParcelableArrayList(
                    AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(SizeF(200f, 140f)),
                )
            }
        withSdkInt(Build.VERSION_CODES.S_V2) {
            assertEquals(listOf(SizeF(200f, 140f)), WidgetKit.extractAppWidgetSizes(options))
        }
        withSdkInt(Build.VERSION_CODES.R) {
            assertTrue(WidgetKit.extractAppWidgetSizes(options).isEmpty())
        }
    }

    @Test
    fun finishWithoutTransitionUsesOverrideActivityTransitionBeforeFinishOnApi34Plus() {
        val activity = Robolectric.buildActivity(RecordingActivity::class.java).setup().get()
        activity.finishWithoutTransition()
        assertEquals(
            listOf(
                "overrideActivityTransition:${Activity.OVERRIDE_TRANSITION_CLOSE}:0:0",
                "finish",
            ),
            activity.calls,
        )
    }

    @Test
    fun finishWithoutTransitionFallsBackToOverridePendingTransitionOnApi33() {
        val activity = Robolectric.buildActivity(RecordingActivity::class.java).setup().get()
        withSdkInt(Build.VERSION_CODES.TIRAMISU) {
            activity.finishWithoutTransition()
        }
        assertEquals(
            listOf(
                "finish",
                "overridePendingTransition:0:0",
            ),
            activity.calls,
        )
    }
}
