package app.goke.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import app.goke.SmokeTestApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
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
class TimetableWallpaperTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        runBlocking { clearTimetableWallpaper(context) }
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
