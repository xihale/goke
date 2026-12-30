package app.goke.ui.components

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import app.goke.GokeApp
import app.goke.SmokeTestApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class AttachmentBitmapCacheTest {
    private lateinit var context: Context
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        tempDir = File(context.cacheDir, "attachment_bitmap_cache_test").apply { mkdirs() }
        clearAttachmentBitmapCache()
    }

    @After
    fun tearDown() {
        clearAttachmentBitmapCache()
        tempDir.deleteRecursively()
    }

    private fun writeSamplePng(
        name: String,
        width: Int = 64,
        height: Int = 32,
        color: Int = Color.rgb(32, 128, 96),
    ): File {
        val file = File(tempDir, name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        try {
            FileOutputStream(file).use { out ->
                assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
        } finally {
            bmp.recycle()
        }
        return file
    }

    @Test
    fun computeAttachmentInSampleSizeCapsDecodedDimensionsToMaxDimAndGuardsNonPositiveInputs() {
        assertEquals(1, computeAttachmentInSampleSize(width = 1280, height = 960, maxDim = 1280))
        assertEquals(2, computeAttachmentInSampleSize(width = 1281, height = 960, maxDim = 1280))
        assertEquals(4, computeAttachmentInSampleSize(width = 4000, height = 3000, maxDim = 1280))
        assertEquals(2, computeAttachmentInSampleSize(width = 4000, height = 3000, maxDim = 2560))
        assertEquals(4, computeAttachmentInSampleSize(width = 1000, height = 3000, maxDim = 1280))

        // Non-positive maxDim or image dimensions safely fall back to sample size 1.
        assertEquals(1, computeAttachmentInSampleSize(width = 4000, height = 3000, maxDim = 0))
        assertEquals(1, computeAttachmentInSampleSize(width = 4000, height = 3000, maxDim = -1280))
        assertEquals(1, computeAttachmentInSampleSize(width = 0, height = 3000, maxDim = 1280))
        assertEquals(1, computeAttachmentInSampleSize(width = 4000, height = -1, maxDim = 1280))
    }

    @Test
    fun decodeImageWithMetaReturnsCachedInstanceForSameFileTimestampAndMaxDim() {
        val file = writeSamplePng("cache_hit.png", width = 80, height = 40)

        val first = decodeImageWithMeta(file, maxDim = 1280)
        val second = decodeImageWithMeta(file, maxDim = 1280)
        val fullScreen = decodeImageWithMeta(file, maxDim = 2560)

        assertNotNull(first)
        assertSame(first, second)
        assertEquals(2f, first!!.aspectRatio, 0.01f)
        assertNotNull(fullScreen)
        assertNotSame(first, fullScreen)
    }

    @Test
    fun decodeImageWithMetaInvalidatesCacheWhenLastModifiedChanges() {
        val file = writeSamplePng("cache_invalidate.png", width = 64, height = 32)
        val originalModified = file.lastModified()

        val first = decodeImageWithMeta(file, maxDim = 1280)
        assertNotNull(first)

        assertTrue(file.setLastModified(originalModified + 5_000L))
        val second = decodeImageWithMeta(file, maxDim = 1280)

        assertNotNull(second)
        assertNotSame(first, second)
    }

    @Test
    fun clearAttachmentBitmapCacheAndOnTrimMemoryEvictCachedBitmaps() {
        val file = writeSamplePng("cache_clear.png", width = 64, height = 64)

        val first = decodeImageWithMeta(file, maxDim = 1280)
        assertNotNull(first)

        clearAttachmentBitmapCache()
        val afterClear = decodeImageWithMeta(file, maxDim = 1280)
        assertNotNull(afterClear)
        assertNotSame(first, afterClear)

        val app = context as GokeApp
        app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        val afterTrim = decodeImageWithMeta(file, maxDim = 1280)
        assertNotNull(afterTrim)
        assertNotSame(afterClear, afterTrim)
    }

    @Test
    fun thumbnailMaxDecodePxIsStableAcrossColumnCountsAndReusesCache() {
        val cols1 = attachmentThumbnailMaxDecodePx(1)
        val cols2 = attachmentThumbnailMaxDecodePx(2)
        val cols3 = attachmentThumbnailMaxDecodePx(3)

        assertEquals(ATTACHMENT_THUMBNAIL_MAX_DECODE_PX, cols1)
        assertEquals(cols1, cols2)
        assertEquals(cols2, cols3)

        val file = writeSamplePng("stable_cols.png", width = 96, height = 48)
        val decodedAt1Col = decodeImageWithMeta(file, maxDim = cols1)
        val decodedAt2Cols = decodeImageWithMeta(file, maxDim = cols2)
        val decodedAt3Cols = decodeImageWithMeta(file, maxDim = cols3)

        assertNotNull(decodedAt1Col)
        assertSame(decodedAt1Col, decodedAt2Cols)
        assertSame(decodedAt2Cols, decodedAt3Cols)
    }

    @Test
    fun oversizedEntryIsNotCachedAndDoesNotEvictExistingThumbnail() {
        val file = writeSamplePng("existing_thumb.png", width = 64, height = 32)
        val existing = decodeImageWithMeta(file, maxDim = 1280)
        assertNotNull(existing)

        val oversizedKey =
            AttachmentBitmapCacheKey(
                path = "/tmp/oversized.jpg",
                lastModified = 1234L,
                maxDim = 2560,
            )
        val inserted =
            putAttachmentBitmapCacheEntry(
                key = oversizedKey,
                decoded = existing!!,
                byteCount = ATTACHMENT_BITMAP_CACHE_MAX_BYTES + 1,
            )

        assertFalse(inserted)
        assertSame(existing, decodeImageWithMeta(file, maxDim = 1280))
    }

    @Test
    fun decodeImageWithMetaReturnsNullForMissingFile() {
        val missing = File(tempDir, "does_not_exist.png")
        assertNull(decodeImageWithMeta(missing, maxDim = 1280))
    }
}
