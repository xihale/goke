package app.goke.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
}
