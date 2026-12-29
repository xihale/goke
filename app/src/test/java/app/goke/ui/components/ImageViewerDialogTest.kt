package app.goke.ui.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Attachment
import app.goke.data.Attachments
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.Nav
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class ImageViewerDialogTest {
    @get:Rule
    val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun mountViewer(
        images: List<Attachment>,
        counts: MutableMap<String, Int>,
        reduceMotion: Boolean = false,
        onDismiss: () -> Unit = {},
    ) {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        images.forEach { attachment ->
            Attachments.path(app, attachment)?.let { f ->
                f.parentFile?.mkdirs()
                if (!f.exists()) f.writeBytes(ByteArray(0))
            }
        }
        val nav = Nav(initialTab = Tab.TODO)
        val actions = Actions(app, app.scope, nav)
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalReduceMotion provides reduceMotion,
                    LocalRecompositionCounter provides { key ->
                        counts[key] = (counts[key] ?: 0) + 1
                    },
                ) {
                    ImageViewerDialog(
                        images = images,
                        initialIndex = 0,
                        onDismiss = onDismiss,
                    )
                }
            }
        }
    }

    @Test
    fun scaleDispatchKeyDeduplicatesMidGestureFramesAndEmitsAtThresholds() {
        // Within <= 1.01f (pager + vertical drag allowed, badge hidden)
        assertEquals(scaleDispatchKey(1.00f), scaleDispatchKey(1.005f))
        assertEquals(scaleDispatchKey(1.00f), scaleDispatchKey(1.01f))

        // Crossing 1.01f flips canPagerScroll
        assertNotEquals(scaleDispatchKey(1.01f), scaleDispatchKey(1.015f))
        assertEquals(scaleDispatchKey(1.012f), scaleDispatchKey(1.02f))

        // Crossing 1.02f flips canVerticalDrag
        assertNotEquals(scaleDispatchKey(1.02f), scaleDispatchKey(1.025f))
        assertEquals(scaleDispatchKey(1.025f), scaleDispatchKey(1.05f))

        // Crossing 1.05f flips showZoomBadge
        assertNotEquals(scaleDispatchKey(1.05f), scaleDispatchKey(1.06f))

        // Above 1.05f: frames within the same tenth step deduplicate; crossing a tenth emits
        assertEquals(scaleDispatchKey(1.51f), scaleDispatchKey(1.54f))
        assertNotEquals(scaleDispatchKey(1.54f), scaleDispatchKey(1.56f))
        assertEquals(scaleDispatchKey(2.46f), scaleDispatchKey(2.54f))
    }

    @Test
    fun doubleTapZoomShowsBadgeRetainsLabelDuringResetFadeWithoutParentRecompositions() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val counts = mutableMapOf<String, Int>()
        val attachment = Attachment(name = "photo.jpg", file = "viewer_zoom_badge_test.jpg", mime = "image/jpeg")

        rule.mainClock.autoAdvance = false
        mountViewer(images = listOf(attachment), counts = counts, reduceMotion = false)
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()

        val rootBaseline = counts["ImageViewerDialog"] ?: 0
        assertTrue("ImageViewerDialog should have composed initially", rootBaseline > 0)

        // Double-tap center to animate zoom to 2.5x.
        rule.onNode(isDialog()).performTouchInput {
            doubleClick(center)
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()

        rule.onNodeWithText("2.5×").assertIsDisplayed()
        assertEquals(
            "ImageViewerDialog root must not recompose during zoom",
            rootBaseline,
            counts["ImageViewerDialog"] ?: 0,
        )

        // Tap zoom reset badge and advance slightly into the exit fade: label must retain 2.5× (not 1.0×).
        rule.onNodeWithContentDescription(app.getString(R.string.attachment_zoom_reset)).performClick()
        rule.mainClock.advanceTimeBy(48L)
        rule.waitForIdle()

        rule.onNodeWithText("1.0×").assertDoesNotExist()
        rule.onNodeWithText("2.5×").assertExists()

        // Complete zoom reset and exit fade.
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        rule.onNodeWithText("2.5×").assertDoesNotExist()
        assertEquals(
            "ImageViewerDialog root must not recompose during zoom reset",
            rootBaseline,
            counts["ImageViewerDialog"] ?: 0,
        )
    }

    @Test
    fun pinchZoomMidGestureFramesDoNotRecomposeDialogParent() {
        val counts = mutableMapOf<String, Int>()
        val attachment = Attachment(name = "photo.jpg", file = "viewer_pinch_test.jpg", mime = "image/jpeg")

        rule.mainClock.autoAdvance = false
        mountViewer(images = listOf(attachment), counts = counts, reduceMotion = true)
        rule.mainClock.advanceTimeBy(500L)
        rule.waitForIdle()

        // Zoom past all thresholds (> 1.05f) via double-tap first.
        rule.onNode(isDialog()).performTouchInput {
            doubleClick(center)
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        rule.onNodeWithText("2.5×").assertIsDisplayed()

        val rootBaseline = counts["ImageViewerDialog"] ?: 0
        val contentBaseline = counts["ImageViewerDialogContent"] ?: 0
        val badgeBaseline = counts["ImageViewerZoomBadge"] ?: 0

        // Multi-frame pinch-out from 2.5x while staying above all gesture thresholds (> 1.05f).
        rule.onNode(isDialog()).performTouchInput {
            pinch(
                start0 = Offset(centerX - 60f, centerY),
                end0 = Offset(centerX - 110f, centerY),
                start1 = Offset(centerX + 60f, centerY),
                end1 = Offset(centerX + 110f, centerY),
                durationMillis = 300L,
            )
        }
        rule.mainClock.advanceTimeBy(400L)
        rule.waitForIdle()

        assertTrue(
            "ZoomResetBadge leaf should have recomposed for updated tenth-step zoom label",
            (counts["ImageViewerZoomBadge"] ?: 0) > badgeBaseline,
        )
        assertEquals(
            "ImageViewerDialog root must not recompose during mid-gesture pinch zoom",
            rootBaseline,
            counts["ImageViewerDialog"] ?: 0,
        )
        assertEquals(
            "ImageViewerDialogContent must not recompose during mid-gesture pinch zoom above thresholds",
            contentBaseline,
            counts["ImageViewerDialogContent"] ?: 0,
        )
    }

    @Test
    fun verticalDragMidGestureFramesDoNotRecomposeParentAndZoomGatesPagerScroll() {
        val counts = mutableMapOf<String, Int>()
        val images =
            listOf(
                Attachment(name = "first.jpg", file = "viewer_drag_1.jpg", mime = "image/jpeg"),
                Attachment(name = "second.jpg", file = "viewer_drag_2.jpg", mime = "image/jpeg"),
            )

        rule.mainClock.autoAdvance = false
        mountViewer(images = images, counts = counts, reduceMotion = false)
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()

        rule.onNodeWithText("1 / 2").assertIsDisplayed()

        // Start a vertical drag past touch slop and cross the 4f pager-scroll threshold.
        rule.onNode(isDialog()).performTouchInput {
            down(center)
            moveBy(Offset(0f, 40f))
            moveBy(Offset(0f, 16f))
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val rootBaseline = counts["ImageViewerDialog"] ?: 0
        val contentBaseline = counts["ImageViewerDialogContent"] ?: 0

        // Continue dragging vertically across multiple mid-gesture frames (staying below 110dp dismiss threshold).
        repeat(4) {
            rule.onNode(isDialog()).performTouchInput {
                moveBy(Offset(0f, 20f))
            }
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }

        assertEquals(
            "ImageViewerDialog root must not recompose during mid-gesture vertical drag frames",
            rootBaseline,
            counts["ImageViewerDialog"] ?: 0,
        )
        assertEquals(
            "ImageViewerDialogContent must not recompose during mid-gesture vertical drag frames",
            contentBaseline,
            counts["ImageViewerDialogContent"] ?: 0,
        )

        // Release and let drag settle back to rest.
        rule.onNode(isDialog()).performTouchInput {
            up()
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()

        // While zoomed (> 1.01f), horizontal swipe must not change pager page.
        rule.onNode(isDialog()).performTouchInput {
            doubleClick(center)
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        rule.onNodeWithText("2.5×").assertIsDisplayed()

        rule.onNode(isDialog()).performTouchInput {
            swipeLeft()
        }
        rule.mainClock.advanceTimeBy(500L)
        rule.waitForIdle()
        rule.onNodeWithText("1 / 2").assertIsDisplayed()

        // Reset zoom back to 1.0x and verify horizontal swipe now advances pager to page 2.
        rule.onNode(isDialog()).performTouchInput {
            doubleClick(center)
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()

        rule.onNode(isDialog()).performTouchInput {
            swipeLeft()
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        rule.onNodeWithText("2 / 2").assertIsDisplayed()
    }

    @Test
    fun verticalDismissDecisionHonorsDistanceAndDirectionalVelocity() {
        // Distance past threshold dismisses regardless of velocity.
        assertTrue(shouldDismissImageByVerticalDrag(offsetY = 120f, velocityY = 0f, dismissThresholdPx = 110f, velocityThresholdPxPerSec = 650f))
        assertTrue(shouldDismissImageByVerticalDrag(offsetY = -120f, velocityY = 0f, dismissThresholdPx = 110f, velocityThresholdPxPerSec = 650f))

        // Short fast flick in drag direction dismisses.
        assertTrue(shouldDismissImageByVerticalDrag(offsetY = 40f, velocityY = 900f, dismissThresholdPx = 110f, velocityThresholdPxPerSec = 650f))
        assertTrue(shouldDismissImageByVerticalDrag(offsetY = -40f, velocityY = -900f, dismissThresholdPx = 110f, velocityThresholdPxPerSec = 650f))

        // Fast reversal opposite to drag offset does not dismiss.
        assertFalse(shouldDismissImageByVerticalDrag(offsetY = 40f, velocityY = -900f, dismissThresholdPx = 110f, velocityThresholdPxPerSec = 650f))

        // Slow short drag below both thresholds does not dismiss.
        assertFalse(shouldDismissImageByVerticalDrag(offsetY = 40f, velocityY = 300f, dismissThresholdPx = 110f, velocityThresholdPxPerSec = 650f))
    }

    @Test
    fun rubberBandImageScaleAppliesBoundedResistanceAndRespectsReduceMotion() {
        assertEquals(1f, rubberBandImageScale(1f), 0.0001f)
        assertEquals(2.5f, rubberBandImageScale(2.5f), 0.0001f)
        assertEquals(5f, rubberBandImageScale(5f), 0.0001f)

        val under = rubberBandImageScale(0.5f, reduceMotion = false)
        assertTrue("Expected soft underscroll in (0.72, 1.0), got $under", under > IMAGE_MIN_RUBBER_SCALE && under < IMAGE_MIN_SCALE)

        val over = rubberBandImageScale(7.0f, reduceMotion = false)
        assertTrue("Expected soft overscroll in (5.0, 5.65), got $over", over > IMAGE_MAX_SCALE && over < IMAGE_MAX_RUBBER_SCALE)

        assertEquals(IMAGE_MIN_SCALE, rubberBandImageScale(0.5f, reduceMotion = true), 0.0001f)
        assertEquals(IMAGE_MAX_SCALE, rubberBandImageScale(7.0f, reduceMotion = true), 0.0001f)
    }

    @Test
    fun fastShortVerticalFlickDismissesDialogWithoutDoubleDismiss() {
        val counts = mutableMapOf<String, Int>()
        val attachment = Attachment(name = "photo.jpg", file = "viewer_flick_dismiss.jpg", mime = "image/jpeg")
        var dismissCount = 0

        rule.mainClock.autoAdvance = false
        mountViewer(
            images = listOf(attachment),
            counts = counts,
            reduceMotion = false,
            onDismiss = { dismissCount++ },
        )
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()

        // Short fast downward flick: 180px (60dp < 110dp at xxhdpi) over 50ms -> ~3600 px/s.
        rule.onNode(isDialog()).performTouchInput {
            swipe(
                start = Offset(centerX, centerY),
                end = Offset(centerX, centerY + 180f),
                durationMillis = 50L,
            )
        }
        rule.mainClock.advanceTimeBy(16L)
        rule.waitForIdle()
        assertEquals("Exit animation should still be running at 16ms", 0, dismissCount)

        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        assertEquals("Fast short vertical flick should dismiss exactly once", 1, dismissCount)
    }

    @Test
    fun pinchOverscrollSpringsBackInsideBoundsOnRelease() {
        val counts = mutableMapOf<String, Int>()
        val attachment = Attachment(name = "photo.jpg", file = "viewer_rubber_band.jpg", mime = "image/jpeg")

        rule.mainClock.autoAdvance = false
        mountViewer(images = listOf(attachment), counts = counts, reduceMotion = false)
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()

        // Zoom to 2.5x first.
        rule.onNode(isDialog()).performTouchInput {
            doubleClick(center)
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        rule.onNodeWithText("2.5×").assertIsDisplayed()

        // Over-pinch past 5.0x (4x multiplier from 2.5x -> raw 10x -> rubber-banded > 5.0x).
        rule.onNode(isDialog()).performTouchInput {
            pinch(
                start0 = Offset(centerX - 40f, centerY),
                end0 = Offset(centerX - 180f, centerY),
                start1 = Offset(centerX + 40f, centerY),
                end1 = Offset(centerX + 180f, centerY),
                durationMillis = 200L,
            )
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        rule.onNodeWithText("5.0×").assertIsDisplayed()
    }

    @Test
    fun clampImageOffsetRespectsZoomBounds() {
        assertEquals(Offset.Zero, clampImageOffset(Offset(100f, 100f), scale = 1f, widthPx = 400f, heightPx = 800f))
        assertEquals(
            Offset(200f, -400f),
            clampImageOffset(Offset(500f, -900f), scale = 2f, widthPx = 400f, heightPx = 800f),
        )
        assertEquals(
            Offset(50f, -80f),
            clampImageOffset(Offset(50f, -80f), scale = 2f, widthPx = 400f, heightPx = 800f),
        )
    }
}
