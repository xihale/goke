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
}
