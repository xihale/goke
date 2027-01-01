package app.goke.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.data.TimetableCardStyle
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalPowerSaveMode
import app.goke.ui.theme.LocalReduceMotion
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import androidx.compose.ui.graphics.Color as ComposeColor

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = SmokeTestApp::class)
class TimetableWallpaperTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        runBlocking { clearTimetableWallpaper(context) }
        clearWallpaperCache()
    }

    @Test
    fun importTimetableWallpaperDecodesAndPersistsImage() =
        runBlocking {
            val source = File(context.cacheDir, "sample_wallpaper.png")
            val bmp = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.rgb(32, 128, 96))
            FileOutputStream(source).use { out ->
                assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
            bmp.recycle()

            val ts = importTimetableWallpaper(context, Uri.fromFile(source))
            assertNotNull(ts)
            assertTrue((ts ?: 0L) > 0L)

            val saved = File(context.filesDir, "timetable_wallpaper.jpg")
            assertTrue(saved.exists())
            val decoded = BitmapFactory.decodeFile(saved.absolutePath)
            assertNotNull(decoded)
            assertTrue((decoded?.width ?: 0) > 0)
            assertTrue((decoded?.height ?: 0) > 0)
            decoded?.recycle()

            clearTimetableWallpaper(context)
            assertFalse(saved.exists())
        }

    @Test
    fun quantizeWallpaperBlurDpRoundsToWholeDpBuckets() {
        assertEquals(0, quantizeWallpaperBlurDp(0f))
        assertEquals(0, quantizeWallpaperBlurDp(-5f))
        assertEquals(0, quantizeWallpaperBlurDp(Float.NaN))
        assertEquals(0, quantizeWallpaperBlurDp(Float.POSITIVE_INFINITY))
        assertEquals(0, quantizeWallpaperBlurDp(0.4f))
        assertEquals(1, quantizeWallpaperBlurDp(0.6f))
        assertEquals(24, quantizeWallpaperBlurDp(23.6f))
        assertEquals(24, quantizeWallpaperBlurDp(24.4f))
        assertEquals(25, quantizeWallpaperBlurDp(24.6f))
    }

    @Test
    fun resolveWallpaperBlurPolicyGatesPowerSaveAndReduceMotionWithScrimFallback() {
        val normalBlurred =
            resolveWallpaperBlurPolicy(
                blurDp = 24.3f,
                rawDim = 0.24f,
                powerSaveMode = false,
                reduceMotion = false,
            )
        assertTrue(normalBlurred.shouldBlur)
        assertEquals(24, normalBlurred.quantizedBlurDp)
        assertEquals(0.24f, normalBlurred.resolvedDim, 0.0001f)

        val powerSaveFallback =
            resolveWallpaperBlurPolicy(
                blurDp = 24f,
                rawDim = 0.24f,
                powerSaveMode = true,
                reduceMotion = false,
            )
        assertFalse(powerSaveFallback.shouldBlur)
        assertEquals(0, powerSaveFallback.quantizedBlurDp)
        assertEquals(FALLBACK_BLUR_SCRIM_MIN_ALPHA, powerSaveFallback.resolvedDim, 0.0001f)

        val reduceMotionFallback =
            resolveWallpaperBlurPolicy(
                blurDp = 16f,
                rawDim = 0.30f,
                powerSaveMode = false,
                reduceMotion = true,
            )
        assertFalse(reduceMotionFallback.shouldBlur)
        assertEquals(0, reduceMotionFallback.quantizedBlurDp)
        assertEquals(FALLBACK_BLUR_SCRIM_MIN_ALPHA, reduceMotionFallback.resolvedDim, 0.0001f)

        val preservesHigherDim =
            resolveWallpaperBlurPolicy(
                blurDp = 24f,
                rawDim = 0.68f,
                powerSaveMode = true,
                reduceMotion = true,
            )
        assertFalse(preservesHigherDim.shouldBlur)
        assertEquals(0.68f, preservesHigherDim.resolvedDim, 0.0001f)

        val zeroBlurDoesNotRaiseScrim =
            resolveWallpaperBlurPolicy(
                blurDp = 0f,
                rawDim = 0.20f,
                powerSaveMode = true,
                reduceMotion = true,
            )
        assertFalse(zeroBlurDoesNotRaiseScrim.shouldBlur)
        assertEquals(0, zeroBlurDoesNotRaiseScrim.quantizedBlurDp)
        assertEquals(0.20f, zeroBlurDoesNotRaiseScrim.resolvedDim, 0.0001f)
    }

    @Test
    fun blurCacheReusesAndEvictsLeastRecentlyUsedAtTwoEntries() {
        val cache = WallpaperBlurCache(maxEntries = 2)
        val bmp12 = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).asImageBitmap()
        val bmp24 = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).asImageBitmap()
        val bmp36 = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).asImageBitmap()

        val key12 = WallpaperBlurCacheKey(wallpaperUpdatedAt = 100L, quantizedBlurDp = 12)
        val key24 = WallpaperBlurCacheKey(wallpaperUpdatedAt = 100L, quantizedBlurDp = 24)
        val key36 = WallpaperBlurCacheKey(wallpaperUpdatedAt = 100L, quantizedBlurDp = 36)

        cache.put(key12, bmp12)
        cache.put(key24, bmp24)
        assertEquals(2, cache.size())
        // Access key12 so key24 becomes least recently used.
        assertSame(bmp12, cache.get(key12))

        cache.put(key36, bmp36)
        assertEquals(2, cache.size())
        assertTrue(cache.containsKey(key12))
        assertFalse(cache.containsKey(key24))
        assertTrue(cache.containsKey(key36))
        assertNull(cache.get(key24))
        assertSame(bmp36, cache.get(key36))
    }

    @Test
    fun clearImportAndDeleteEvictBlurredWallpaperCache() =
        runBlocking {
            val sample = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).asImageBitmap()
            val key = WallpaperBlurCacheKey(wallpaperUpdatedAt = 42L, quantizedBlurDp = 24)

            blurredWallpaperCache.put(key, sample)
            assertEquals(1, blurredWallpaperCache.size())
            clearWallpaperCache()
            assertEquals(0, blurredWallpaperCache.size())

            val source = File(context.cacheDir, "sample_evict.png")
            val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.rgb(64, 96, 160))
            FileOutputStream(source).use { out ->
                assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
            bmp.recycle()

            blurredWallpaperCache.put(key, sample)
            assertEquals(1, blurredWallpaperCache.size())
            assertNotNull(importTimetableWallpaper(context, Uri.fromFile(source)))
            assertEquals(0, blurredWallpaperCache.size())

            blurredWallpaperCache.put(key, sample)
            assertEquals(1, blurredWallpaperCache.size())
            clearTimetableWallpaper(context)
            assertEquals(0, blurredWallpaperCache.size())
        }

    @Test
    fun createPreBlurredWallpaperBitmapDownsamplesUnderOneMiBAndBlursEdges() {
        val (dstW, dstH) = computeBlurDownsampledSize(1920, 1080)
        assertEquals(480, dstW)
        assertEquals(270, dstH)
        assertTrue(dstW * dstH * 4 < 1024 * 1024)

        val highContrast = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
        for (y in 0 until 32) {
            for (x in 0 until 64) {
                highContrast.setPixel(x, y, if (x < 32) Color.BLACK else Color.WHITE)
            }
        }
        val blurred = createPreBlurredWallpaperBitmap(highContrast, quantizedBlurDp = 24, density = 2f)
        try {
            assertNotNull(blurred)
            val result = blurred!!
            assertTrue(maxOf(result.width, result.height) <= 480)
            val boundaryRed = Color.red(result.getPixel(31, 16))
            assertTrue("Expected blurred boundary pixel between black and white, got $boundaryRed", boundaryRed in 20..235)
        } finally {
            blurred?.recycle()
            highContrast.recycle()
        }
    }

    @Test
    fun timetableWallpaperLayerHonorsPowerSaveModeAndReusesPreBlurredCache() {
        val source = File(context.cacheDir, "layer_wallpaper.png")
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(48, 112, 176))
        FileOutputStream(source).use { out ->
            assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
        }
        bmp.recycle()

        val updatedAt = runBlocking { importTimetableWallpaper(context, Uri.fromFile(source)) }
        assertNotNull(updatedAt)
        val style = TimetableCardStyle(wallpaperUpdatedAt = updatedAt!!)
        val themeSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )

        var powerSave by mutableStateOf(true)
        rule.setContent {
            GokeTheme(settings = themeSettings) {
                CompositionLocalProvider(
                    LocalPowerSaveMode provides powerSave,
                    LocalReduceMotion provides false,
                ) {
                    Box(Modifier.size(120.dp)) {
                        TimetableWallpaperLayer(
                            style = style,
                            blurDp = 24.2f.dp,
                            scrimAlphaOverride = 0.24f,
                        )
                        TimetableWallpaperLayer(
                            style = style,
                            blurDp = 23.8f.dp,
                            scrimAlphaOverride = 0.24f,
                        )
                    }
                }
            }
        }
        // When Battery Saver is active, blur computation is skipped completely.
        rule.waitForIdle()
        assertEquals(0, blurredWallpaperCache.size())

        // Disabling Battery Saver computes and shares a single cached pre-blurred bitmap for both layers.
        rule.runOnIdle { powerSave = false }
        val expectedKey = WallpaperBlurCacheKey(updatedAt, 24)
        val deadlineNs = System.nanoTime() + 5_000_000_000L
        while (!blurredWallpaperCache.containsKey(expectedKey) && System.nanoTime() < deadlineNs) {
            Thread.sleep(20L)
            rule.waitForIdle()
        }
        assertTrue(blurredWallpaperCache.containsKey(expectedKey))
        assertEquals(1, blurredWallpaperCache.size())
    }

    @Test
    fun applyExifOrientationReturnsSameBitmapForNormalAndUndefined() {
        val source = Bitmap.createBitmap(6, 4, Bitmap.Config.ARGB_8888)
        try {
            assertSame(source, applyExifOrientation(source, ExifInterface.ORIENTATION_NORMAL))
            assertSame(source, applyExifOrientation(source, ExifInterface.ORIENTATION_UNDEFINED))
            assertFalse(source.isRecycled)
        } finally {
            source.recycle()
        }
    }

    @Test
    fun applyExifOrientationTransformsRotatedAndFlippedCases() {
        val source = Bitmap.createBitmap(6, 4, Bitmap.Config.ARGB_8888)
        try {
            val swapCases =
                listOf(
                    ExifInterface.ORIENTATION_ROTATE_90,
                    ExifInterface.ORIENTATION_ROTATE_270,
                    ExifInterface.ORIENTATION_TRANSPOSE,
                    ExifInterface.ORIENTATION_TRANSVERSE,
                )
            for (orientation in swapCases) {
                val result = applyExifOrientation(source, orientation)
                try {
                    assertNotSame(source, result)
                    assertEquals(4, result.width)
                    assertEquals(6, result.height)
                } finally {
                    if (result !== source) result.recycle()
                }
            }

            val preserveCases =
                listOf(
                    ExifInterface.ORIENTATION_ROTATE_180,
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                    ExifInterface.ORIENTATION_FLIP_VERTICAL,
                )
            for (orientation in preserveCases) {
                val result = applyExifOrientation(source, orientation)
                try {
                    assertNotSame(source, result)
                    assertEquals(6, result.width)
                    assertEquals(4, result.height)
                } finally {
                    if (result !== source) result.recycle()
                }
            }
        } finally {
            source.recycle()
        }
    }

    private fun importSolidWallpaper(
        name: String,
        color: Int,
    ): Long {
        val source = File(context.cacheDir, name)
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        FileOutputStream(source).use { out ->
            assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
        }
        bmp.recycle()
        val updatedAt = runBlocking { importTimetableWallpaper(context, Uri.fromFile(source)) }
        assertNotNull(updatedAt)
        return updatedAt!!
    }

    private fun centerPixel(tag: String): Int {
        val bitmap = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        return bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
    }

    @Test
    fun timetableWallpaperLayerFadesVisibilityAndStopsDrawingAtZeroAlpha() {
        val updatedAt = importSolidWallpaper("fade_wallpaper.png", Color.rgb(0, 220, 0))
        val style = TimetableCardStyle(wallpaperUpdatedAt = updatedAt, wallpaperDim = 0f)
        val themeSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )

        var visible by mutableStateOf(true)
        rule.setContent {
            GokeTheme(settings = themeSettings) {
                CompositionLocalProvider(
                    LocalPowerSaveMode provides false,
                    LocalReduceMotion provides false,
                ) {
                    Box(Modifier.size(64.dp).background(ComposeColor.Magenta).testTag("wallpaper-host")) {
                        TimetableWallpaperLayer(
                            style = style,
                            blurDp = 0.dp,
                            scrimAlphaOverride = 0f,
                            visible = visible,
                        )
                    }
                }
            }
        }

        // Wait for async wallpaper load from disk.
        val deadlineNs = System.nanoTime() + 5_000_000_000L
        while (Color.green(centerPixel("wallpaper-host")) < 180 && System.nanoTime() < deadlineNs) {
            Thread.sleep(20L)
            rule.waitForIdle()
        }
        val visiblePixel = centerPixel("wallpaper-host")
        assertTrue("Expected green wallpaper visible initially", Color.green(visiblePixel) >= 180 && Color.red(visiblePixel) < 40)

        // Pause clock to inspect intermediate fade-out frame, then let it settle to 0f.
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            visible = false
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(32L)
        val midFadePixel = centerPixel("wallpaper-host")
        assertTrue(
            "Expected intermediate blended pixel during visibility fade-out, got R=${Color.red(midFadePixel)} G=${Color.green(midFadePixel)}",
            Color.red(midFadePixel) in 20..235 && Color.green(midFadePixel) in 20..210,
        )

        rule.mainClock.advanceTimeBy(600L)
        rule.mainClock.advanceTimeByFrame()
        val hiddenPixel = centerPixel("wallpaper-host")
        assertEquals("Expected wallpaper to stop drawing once visibility settles at 0f", Color.MAGENTA, hiddenPixel)

        // Fading back in transitions smoothly and restores the wallpaper.
        rule.runOnUiThread {
            visible = true
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(32L)
        val midFadeInPixel = centerPixel("wallpaper-host")
        assertTrue(
            "Expected intermediate blended pixel during visibility fade-in, got R=${Color.red(midFadeInPixel)} G=${Color.green(midFadeInPixel)}",
            Color.red(midFadeInPixel) in 20..235 && Color.green(midFadeInPixel) in 20..210,
        )

        rule.mainClock.advanceTimeBy(600L)
        rule.mainClock.advanceTimeByFrame()
        val restoredPixel = centerPixel("wallpaper-host")
        assertTrue("Expected wallpaper restored after fade-in", Color.green(restoredPixel) >= 180 && Color.red(restoredPixel) < 40)
    }

    @Test
    fun timetableWallpaperLayerAnimatesScrimAlphaWithoutSnapping() {
        val updatedAt = importSolidWallpaper("scrim_wallpaper.png", Color.rgb(0, 220, 0))
        val style = TimetableCardStyle(wallpaperUpdatedAt = updatedAt, wallpaperDim = 0f)
        val themeSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )

        var scrimAlpha by mutableFloatStateOf(0f)
        rule.setContent {
            GokeTheme(settings = themeSettings) {
                CompositionLocalProvider(
                    LocalPowerSaveMode provides false,
                    LocalReduceMotion provides false,
                ) {
                    Box(Modifier.size(64.dp).testTag("scrim-host")) {
                        TimetableWallpaperLayer(
                            style = style,
                            blurDp = 0.dp,
                            scrimAlphaOverride = scrimAlpha,
                        )
                    }
                }
            }
        }

        val deadlineNs = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadlineNs) {
            val pixel = centerPixel("scrim-host")
            if (Color.green(pixel) >= 180 && Color.red(pixel) < 40) break
            Thread.sleep(20L)
            rule.waitForIdle()
        }
        val initialRed = Color.red(centerPixel("scrim-host"))
        assertTrue("Expected low red channel before scrim increases, got $initialRed", initialRed < 40)

        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            scrimAlpha = 0.80f
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(32L)
        val midRed = Color.red(centerPixel("scrim-host"))

        rule.mainClock.advanceTimeBy(600L)
        rule.mainClock.advanceTimeByFrame()
        val settledRed = Color.red(centerPixel("scrim-host"))

        assertTrue(
            "Expected scrim alpha to animate smoothly (initial=$initialRed, mid=$midRed, settled=$settledRed)",
            midRed > initialRed + 10 && midRed < settledRed - 10,
        )
    }

    @Test
    fun timetableWallpaperLayerRetainsBlurOnCacheMissAndCrossfadesBitmaps() {
        val updatedAt = importSolidWallpaper("blur_crossfade_wallpaper.png", Color.rgb(0, 220, 0))
        val style = TimetableCardStyle(wallpaperUpdatedAt = updatedAt, wallpaperDim = 0f)
        val themeSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )

        // Pre-populate blur 12dp (blue) and blur 24dp (red) to verify smooth Crossfade.
        val blueBmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(20, 60, 220)) }
        val redBmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(220, 40, 20)) }
        blurredWallpaperCache.put(WallpaperBlurCacheKey(updatedAt, 12), blueBmp.asImageBitmap())
        blurredWallpaperCache.put(WallpaperBlurCacheKey(updatedAt, 24), redBmp.asImageBitmap())

        var blurDp by mutableFloatStateOf(12f)
        rule.setContent {
            GokeTheme(settings = themeSettings) {
                CompositionLocalProvider(
                    LocalPowerSaveMode provides false,
                    LocalReduceMotion provides false,
                ) {
                    Box(Modifier.size(64.dp).testTag("blur-host")) {
                        TimetableWallpaperLayer(
                            style = style,
                            blurDp = blurDp.dp,
                            scrimAlphaOverride = 0f,
                        )
                    }
                }
            }
        }

        val deadlineNs = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadlineNs) {
            val pixel = centerPixel("blur-host")
            if (Color.blue(pixel) >= 180 && Color.red(pixel) < 50) break
            Thread.sleep(20L)
            rule.waitForIdle()
        }
        val blur12Pixel = centerPixel("blur-host")
        assertTrue("Expected cached 12dp blue bitmap", Color.blue(blur12Pixel) >= 180 && Color.red(blur12Pixel) < 50)

        // Switch 12dp -> 24dp (cached red) and verify Crossfade blends intermediate frame.
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            blurDp = 24f
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(32L)
        val midCrossfadePixel = centerPixel("blur-host")
        assertTrue(
            "Expected blended pixel during bitmap Crossfade, got R=${Color.red(midCrossfadePixel)} B=${Color.blue(midCrossfadePixel)}",
            Color.red(midCrossfadePixel) > 40 && Color.blue(midCrossfadePixel) > 40,
        )

        rule.mainClock.advanceTimeBy(600L)
        rule.mainClock.advanceTimeByFrame()
        val blur24Pixel = centerPixel("blur-host")
        assertTrue("Expected settled 24dp red bitmap", Color.red(blur24Pixel) >= 180 && Color.blue(blur24Pixel) < 50)

        // Switch 24dp -> 36dp (cache miss): immediate frame retains red 24dp instead of flashing green baseBitmap.
        rule.runOnUiThread {
            blurDp = 36f
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        val immediateCacheMissPixel = centerPixel("blur-host")
        assertTrue(
            "Expected cache miss to retain last valid blurred bitmap (red) rather than flashing unblurred green, got R=${Color.red(immediateCacheMissPixel)} G=${Color.green(immediateCacheMissPixel)}",
            Color.red(immediateCacheMissPixel) > Color.green(immediateCacheMissPixel),
        )
    }

    @Test
    fun timetableWallpaperLayerSnapsTransitionsUnderReduceMotion() {
        val updatedAt = importSolidWallpaper("reduce_motion_wallpaper.png", Color.rgb(0, 220, 0))
        val style = TimetableCardStyle(wallpaperUpdatedAt = updatedAt, wallpaperDim = 0f)
        val themeSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )

        var visible by mutableStateOf(true)
        var scrimAlpha by mutableFloatStateOf(0f)
        rule.setContent {
            GokeTheme(settings = themeSettings) {
                CompositionLocalProvider(
                    LocalPowerSaveMode provides false,
                    LocalReduceMotion provides true,
                ) {
                    Box(Modifier.size(64.dp).background(ComposeColor.Magenta).testTag("rm-host")) {
                        TimetableWallpaperLayer(
                            style = style,
                            blurDp = 0.dp,
                            scrimAlphaOverride = scrimAlpha,
                            visible = visible,
                        )
                    }
                }
            }
        }

        val deadlineNs = System.nanoTime() + 5_000_000_000L
        while (Color.green(centerPixel("rm-host")) < 180 && System.nanoTime() < deadlineNs) {
            Thread.sleep(20L)
            rule.waitForIdle()
        }

        rule.mainClock.autoAdvance = false

        // Scrim snaps immediately on the next frame with zero residual animation frames.
        rule.runOnUiThread {
            scrimAlpha = 0.80f
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val snappedScrimPixel = centerPixel("rm-host")
        rule.mainClock.advanceTimeBy(500L)
        val settledScrimPixel = centerPixel("rm-host")
        assertNotEquals(Color.rgb(0, 220, 0), snappedScrimPixel)
        assertEquals("Expected scrim alpha to snap immediately under reduceMotion", settledScrimPixel, snappedScrimPixel)

        // Visibility snaps immediately to 0f and stops drawing with zero residual frames.
        rule.runOnUiThread {
            visible = false
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val snappedHiddenPixel = centerPixel("rm-host")
        assertEquals("Expected visibility to snap immediately to hidden under reduceMotion", Color.MAGENTA, snappedHiddenPixel)
    }
}
