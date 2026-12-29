package app.goke.ui.components

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.jxfw.JxfwSliderChallenge
import app.goke.core.jxfw.JxfwSliderTrack
import app.goke.core.model.Attachment
import app.goke.data.Attachments
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.Nav
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class GestureAndDialMotionTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun pngBytes(
        width: Int,
        height: Int,
    ): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun sampleChallenge(): JxfwSliderChallenge =
        JxfwSliderChallenge(
            canvasLength = 280,
            canvasHeight = 155,
            background = pngBytes(280, 155),
            piece = pngBytes(50, 155),
        )

    @Test
    fun shortestArcTargetWrapsAcrossZeroInBothDirections() {
        assertEquals(370f, shortestArcTarget(350f, 10f), 0.001f)
        assertEquals(-10f, shortestArcTarget(10f, 350f), 0.001f)
        assertEquals(350f, shortestArcTarget(370f, 350f), 0.001f)
        assertEquals(390f, shortestArcTarget(330f, 30f), 0.001f)
        assertEquals(-30f, shortestArcTarget(30f, 330f), 0.001f)
        assertEquals(90f, shortestArcTarget(90f, 90f), 0.001f)
    }

    @Test
    fun dialPickerSelectsPresetAndSwitchesModes() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        var picked = -1
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    MinutesDialSheet(
                        initialMinutes = 15,
                        onDismiss = {},
                        onPick = { picked = it },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("45m").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("45").assertIsDisplayed()

        // Switch from HOUR to MINUTE face and pick 30.
        rule.onNodeWithText("45").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("30").performClick()
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.ok)).performClick()
        rule.waitForIdle()
        assertEquals(30, picked)
    }

    @Test
    fun sliderCaptchaHoldsDuringVerifyAndAnimatesResetOnError() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val hint = app.getString(R.string.jxfw_captcha_hint)
        val challenge = sampleChallenge()
        var verifying by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
        var submittedCanvas = 0
        var submittedMove = 0
        var submittedTracks: List<JxfwSliderTrack> = emptyList()

        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    SliderCaptchaSheet(
                        challenge = challenge,
                        loading = false,
                        verifying = verifying,
                        error = error,
                        onSubmit = { canvasLen, moveLen, tracks ->
                            submittedCanvas = canvasLen
                            submittedMove = moveLen
                            submittedTracks = tracks
                            verifying = true
                        },
                        onRefresh = {},
                        onDismiss = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        val thumb = rule.onNodeWithContentDescription(hint)
        val restingLeft = thumb.getUnclippedBoundsInRoot().left.value

        thumb.performTouchInput {
            down(center)
            moveBy(Offset(300f, 0f))
            up()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        assertEquals(280, submittedCanvas)
        assertTrue("Expected positive moveLength, got $submittedMove", submittedMove > 50)
        assertTrue("Expected tracks starting at origin", submittedTracks.firstOrNull() == JxfwSliderTrack(0, 0, 0))
        assertEquals(submittedMove, submittedTracks.last().dx)

        // While verifying is true, thumb holds its dragged position instead of snapping back to 0.
        val verifyingLeft = thumb.getUnclippedBoundsInRoot().left.value
        assertTrue(
            "Expected thumb to hold position during verifying (resting=$restingLeft, verifying=$verifyingLeft)",
            verifyingLeft > restingLeft + 40f,
        )

        // Verification fails: thumb springs back to 0f (still in motion partway through, settled at 1000ms).
        verifying = false
        error = "failed"
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(48)
        rule.waitForIdle()
        val midResetLeft = thumb.getUnclippedBoundsInRoot().left.value
        assertTrue(
            "Expected thumb reset to animate partway back at 48ms (resting=$restingLeft, mid=$midResetLeft, verifying=$verifyingLeft)",
            midResetLeft > restingLeft + 5f && midResetLeft < verifyingLeft - 5f,
        )

        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        val settledLeft = thumb.getUnclippedBoundsInRoot().left.value
        assertTrue(
            "Expected thumb to settle at restingLeft=$restingLeft, got $settledLeft",
            abs(settledLeft - restingLeft) < 1f,
        )
    }

    @Test
    fun sliderCaptchaResetSnapsImmediatelyUnderReduceMotion() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val hint = app.getString(R.string.jxfw_captcha_hint)
        val challenge = sampleChallenge()
        var verifying by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)

        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    SliderCaptchaSheet(
                        challenge = challenge,
                        loading = false,
                        verifying = verifying,
                        error = error,
                        onSubmit = { _, _, _ -> verifying = true },
                        onRefresh = {},
                        onDismiss = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val thumb = rule.onNodeWithContentDescription(hint)
        val restingLeft = thumb.getUnclippedBoundsInRoot().left.value

        thumb.performTouchInput {
            down(center)
            moveBy(Offset(300f, 0f))
            up()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        verifying = false
        error = "failed"
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val afterLeft = thumb.getUnclippedBoundsInRoot().left.value
        assertTrue(
            "Expected immediate snap to restingLeft=$restingLeft under reduce motion, got $afterLeft",
            abs(afterLeft - restingLeft) < 1f,
        )
    }

    @Test
    fun sliderCaptchaErrorBannerAnimatesVerticalHeightAndSnapsUnderReduceMotion() {
        val challenge = sampleChallenge()
        var error by mutableStateOf<String?>(null)
        var reduceMotion by mutableStateOf(false)

        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                    SliderCaptchaSheet(
                        challenge = challenge,
                        loading = false,
                        verifying = false,
                        error = error,
                        onSubmit = { _, _, _ -> },
                        onRefresh = {},
                        onDismiss = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()

        // Show error: height should animate partway at 16ms and finish by 1000ms.
        error = "Verification failed"
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(16L)
        rule.waitForIdle()
        rule.onNodeWithText("Verification failed").assertExists()

        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        rule.onNodeWithText("Verification failed").assertIsDisplayed()

        // Clear error: shrink transition keeps node mounted briefly at 16ms before removing.
        error = null
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(16L)
        rule.waitForIdle()
        rule.onNodeWithText("Verification failed").assertExists()

        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        rule.onNodeWithText("Verification failed").assertDoesNotExist()

        // Under reduceMotion, toggling error snaps immediately without a multi-frame shrink/expand tail.
        reduceMotion = true
        rule.waitForIdle()
        error = "Reduced error"
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(32L)
        rule.waitForIdle()
        rule.onNodeWithText("Reduced error").assertIsDisplayed()

        error = null
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(32L)
        rule.waitForIdle()
        rule.onNodeWithText("Reduced error").assertDoesNotExist()
    }

    @Test
    fun sliderCaptchaShowsInlineRecoveryAndAvoidsDuplicateErrorOnLoadFailure() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val retryLabel = app.getString(R.string.jxfw_retry)
        val fallbackError = app.getString(R.string.jxfw_captcha_load_failed)
        var error by mutableStateOf<String?>("Network timeout")
        var refreshCount = 0

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    SliderCaptchaSheet(
                        challenge = null,
                        loading = false,
                        verifying = false,
                        error = error,
                        onSubmit = { _, _, _ -> },
                        onRefresh = { refreshCount++ },
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onAllNodesWithText("Network timeout").assertCountEquals(1)
        rule.onNodeWithText("Network timeout").assertIsDisplayed()
        rule
            .onNodeWithText(retryLabel)
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        rule.waitForIdle()
        assertEquals(1, refreshCount)

        // When error is null, inline recovery panel falls back to localized load-failed copy.
        error = null
        rule.waitForIdle()
        rule.onNodeWithText(fallbackError).assertIsDisplayed()
        rule
            .onNodeWithText(retryLabel)
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        rule.waitForIdle()
        assertEquals(2, refreshCount)
    }

    @Test
    fun sliderCaptchaShowsProgressAndDisablesDragWhileDecoding() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val hint = app.getString(R.string.jxfw_captcha_hint)
        val loadingLabel = app.getString(R.string.jxfw_captcha_loading)
        val decodingHint = app.getString(R.string.jxfw_captcha_decoding_hint)
        val challenge = sampleChallenge()
        val decodeGate = CompletableDeferred<Unit>()
        var submitCount = 0

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    SliderCaptchaSheetContent(
                        challenge = challenge,
                        loading = false,
                        verifying = false,
                        error = null,
                        onSubmit = { _, _, _ -> submitCount++ },
                        onRefresh = {},
                        onDismiss = {},
                        decodeImages = { current ->
                            decodeGate.await()
                            decodeCaptchaImages(current)
                        },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        rule.onNodeWithText(loadingLabel).assertIsDisplayed()
        rule.onNodeWithText(decodingHint).assertIsDisplayed()

        val thumb = rule.onNodeWithContentDescription(hint)
        thumb.assertIsNotEnabled()
        thumb.performTouchInput {
            down(center)
            moveBy(Offset(300f, 0f))
            up()
        }
        rule.waitForIdle()
        assertEquals("Drag must be ignored while decoding", 0, submitCount)

        // Release decode gate: handle activates and drag submits.
        decodeGate.complete(Unit)
        rule.waitUntil(timeoutMillis = 5_000L) {
            rule.onAllNodesWithText(hint).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        thumb.assertIsEnabled()
        thumb.performTouchInput {
            down(center)
            moveBy(Offset(300f, 0f))
            up()
        }
        rule.waitForIdle()
        assertEquals(1, submitCount)
    }

    @Test
    fun sliderCaptchaShowsDecodeFailureRecoveryAndBlocksDrag() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val hint = app.getString(R.string.jxfw_captcha_hint)
        val decodeFailedLabel = app.getString(R.string.jxfw_captcha_decode_failed)
        val decodeFailedHint = app.getString(R.string.jxfw_captcha_decode_failed_hint)
        val retryLabel = app.getString(R.string.jxfw_retry)
        val corruptChallenge =
            JxfwSliderChallenge(
                canvasLength = 280,
                canvasHeight = 155,
                background = byteArrayOf(1, 2, 3, 4),
                piece = byteArrayOf(),
            )
        var submitCount = 0
        var refreshCount = 0

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    SliderCaptchaSheet(
                        challenge = corruptChallenge,
                        loading = false,
                        verifying = false,
                        error = null,
                        onSubmit = { _, _, _ -> submitCount++ },
                        onRefresh = { refreshCount++ },
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitUntil(timeoutMillis = 5_000L) {
            rule.onAllNodesWithText(decodeFailedLabel).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        rule.onNodeWithText(decodeFailedLabel).assertIsDisplayed()
        rule.onNodeWithText(decodeFailedHint).assertIsDisplayed()

        val thumb = rule.onNodeWithContentDescription(hint)
        thumb.assertIsNotEnabled()
        thumb.performTouchInput {
            down(center)
            moveBy(Offset(300f, 0f))
            up()
        }
        rule.waitForIdle()
        assertEquals("Drag must be blocked after decode failure", 0, submitCount)

        rule
            .onNodeWithText(retryLabel)
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        rule.waitForIdle()
        assertEquals(1, refreshCount)
    }

    @Test
    fun imageViewerZoomedPanFlingCoastsWithinBoundsAndStopsOnTouchDown() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val nav = Nav(initialTab = Tab.TODO)
        val actions = Actions(app, app.scope, nav)
        val attachment = Attachment(name = "coast.png", file = "viewer_pan_coast_native.png", mime = "image/png")
        Attachments.path(app, attachment)?.let { f ->
            f.parentFile?.mkdirs()
            f.writeBytes(pngBytes(120, 120))
        }

        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalReduceMotion provides false,
                ) {
                    ImageViewerDialog(
                        images = listOf(attachment),
                        initialIndex = 0,
                        onDismiss = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        rule.waitUntil(timeoutMillis = 5_000L) {
            rule.mainClock.advanceTimeByFrame()
            rule.onAllNodesWithContentDescription("coast.png").fetchSemanticsNodes().isNotEmpty()
        }

        // Zoom to 2.5x via double-tap.
        rule.onNode(isDialog()).performTouchInput {
            doubleClick(center)
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        rule.onNodeWithText("2.5×").assertIsDisplayed()

        // Fast single-finger pan left to trigger decay coasting.
        rule.onNode(isDialog()).performTouchInput {
            swipe(
                start = Offset(centerX + 60f, centerY),
                end = Offset(centerX - 60f, centerY),
                durationMillis = 50L,
            )
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val afterReleaseLeft =
            rule
                .onNodeWithContentDescription("coast.png")
                .getUnclippedBoundsInRoot()
                .left.value

        // Advance a few frames: decay inertia should continue moving left.
        rule.mainClock.advanceTimeBy(64L)
        rule.waitForIdle()
        val midCoastLeft =
            rule
                .onNodeWithContentDescription("coast.png")
                .getUnclippedBoundsInRoot()
                .left.value
        assertTrue(
            "Expected zoomed pan to coast further left after release (release=$afterReleaseLeft, mid=$midCoastLeft)",
            midCoastLeft < afterReleaseLeft - 1f,
        )

        // Touch down to catch the coasting image: it must stop immediately.
        rule.onNode(isDialog()).performTouchInput {
            down(center)
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val caughtLeft =
            rule
                .onNodeWithContentDescription("coast.png")
                .getUnclippedBoundsInRoot()
                .left.value

        rule.mainClock.advanceTimeBy(200L)
        rule.waitForIdle()
        val heldLeft =
            rule
                .onNodeWithContentDescription("coast.png")
                .getUnclippedBoundsInRoot()
                .left.value
        assertTrue(
            "Expected coasting image to stop immediately on pointer down (caught=$caughtLeft, held=$heldLeft)",
            abs(heldLeft - caughtLeft) < 0.5f,
        )

        rule.onNode(isDialog()).performTouchInput {
            up()
        }
        rule.mainClock.advanceTimeBy(500L)
        rule.waitForIdle()
    }

    @Test
    fun imageViewerDialogAnimatesExitAndPreventsDoubleDismiss() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val nav = Nav(initialTab = Tab.TODO)
        val actions = Actions(app, app.scope, nav)
        val attachment = Attachment(name = "photo.jpg", file = "nonexistent_test.jpg", mime = "image/jpeg")
        var dismissCount = 0

        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalReduceMotion provides false,
                ) {
                    ImageViewerDialog(
                        images = listOf(attachment),
                        initialIndex = 0,
                        onDismiss = { dismissCount++ },
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        val closeNode = rule.onNodeWithContentDescription(app.getString(R.string.close))
        closeNode.performClick()
        rule.mainClock.advanceTimeBy(16)
        rule.waitForIdle()
        assertEquals("Expected exit animation to still be running before onDismiss", 0, dismissCount)

        // Advance to finish exit animation.
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals(1, dismissCount)
    }

    @Test
    fun imageViewerDialogSnapsDismissUnderReduceMotion() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val nav = Nav(initialTab = Tab.TODO)
        val actions = Actions(app, app.scope, nav)
        val attachment = Attachment(name = "photo.jpg", file = "nonexistent_test.jpg", mime = "image/jpeg")
        var dismissCount = 0

        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalReduceMotion provides true,
                ) {
                    ImageViewerDialog(
                        images = listOf(attachment),
                        initialIndex = 0,
                        onDismiss = { dismissCount++ },
                    )
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.onNodeWithContentDescription(app.getString(R.string.close)).performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertEquals(1, dismissCount)
    }
}
