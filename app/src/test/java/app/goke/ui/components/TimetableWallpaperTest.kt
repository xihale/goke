package app.goke.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import app.goke.SmokeTestApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
}
