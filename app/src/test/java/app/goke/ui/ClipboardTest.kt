package app.goke.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class ClipboardTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun readClipboardTextSafelyReturnsTextAndRespectsTrim() {
        val cm = ctx.getSystemService(ClipboardManager::class.java)!!
        cm.setPrimaryClip(ClipData.newPlainText("share", "  https://goke.xeed.ink/s/12345678  "))

        assertEquals(
            ClipboardReadResult.Text("  https://goke.xeed.ink/s/12345678  "),
            readClipboardTextSafely(ctx, trim = false),
        )
        assertEquals(
            ClipboardReadResult.Text("https://goke.xeed.ink/s/12345678"),
            readClipboardTextSafely(ctx, trim = true),
        )
    }

    @Test
    fun readClipboardTextSafelyReturnsEmptyForNullOrZeroItemsOrBlankText() {
        assertEquals(
            ClipboardReadResult.Empty,
            readClipboardTextSafely(
                readPrimaryClip = { null },
                coerceItemText = { it.text },
                trim = true,
            ),
        )

        val emptyClip = ClipData(ClipDescription("empty", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)), ClipData.Item(""))
        assertEquals(
            ClipboardReadResult.Empty,
            readClipboardTextSafely(
                readPrimaryClip = { emptyClip },
                coerceItemText = { it.text },
                trim = true,
            ),
        )

        val zeroItemClip =
            ClipData(ClipDescription("zero", emptyArray()), ClipData.Item("ignored")).also {
                val itemsField = ClipData::class.java.getDeclaredField("mItems")
                itemsField.isAccessible = true
                (itemsField.get(it) as MutableList<*>).clear()
            }
        assertEquals(0, zeroItemClip.itemCount)
        assertEquals(
            ClipboardReadResult.Empty,
            readClipboardTextSafely(
                readPrimaryClip = { zeroItemClip },
                coerceItemText = { it.text },
                trim = true,
            ),
        )
    }

    @Test
    fun readClipboardTextSafelyReturnsUnavailableOnSecurityException() {
        assertEquals(
            ClipboardReadResult.Unavailable,
            readClipboardTextSafely(
                readPrimaryClip = { throw SecurityException("restricted") },
                coerceItemText = { it.text },
                trim = true,
            ),
        )

        val clip = ClipData.newPlainText("share", "12345678")
        assertEquals(
            ClipboardReadResult.Unavailable,
            readClipboardTextSafely(
                readPrimaryClip = { clip },
                coerceItemText = { throw SecurityException("uri denied") },
                trim = true,
            ),
        )
    }
}
