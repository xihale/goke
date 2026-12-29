package app.goke.share

import android.graphics.Bitmap
import android.graphics.Color
import app.goke.SmokeTestApp
import app.goke.core.util.QrMatrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = SmokeTestApp::class)
class ShareQrDecoderTest {
    @Test
    fun decodeBitmap_decodesStandardShareUrl() {
        val url = "https://goke.xeed.ink/s/12345678"
        val bitmap = renderQrBitmap(url, darkColor = Color.BLACK, lightColor = Color.WHITE)
        try {
            val decoded = ShareQrDecoder.decodeBitmap(bitmap)
            assertEquals(url, decoded)

            val parsed = TimetableShareClient.parseShareInput(decoded!!)
            assertNotNull(parsed)
            assertEquals("12345678", parsed!!.code)
            assertEquals("https://goke.xeed.ink", parsed.serverUrl)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun decodeBitmap_decodesInvertedDarkModeQrCode() {
        val deepLink = "goke://share/87654321"
        val bitmap =
            renderQrBitmap(
                payload = deepLink,
                darkColor = Color.rgb(220, 234, 255),
                lightColor = Color.rgb(18, 28, 42),
            )
        try {
            val decoded = ShareQrDecoder.decodeBitmap(bitmap)
            assertEquals(deepLink, decoded)

            val parsed = TimetableShareClient.parseShareInput(decoded!!)
            assertNotNull(parsed)
            assertEquals("87654321", parsed!!.code)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun decodeBitmap_decodesCuteQrCodeWithCenterBadgeHole() {
        val url = "https://goke.xeed.ink/s/55667788"
        val bitmap =
            renderQrBitmap(
                payload = url,
                darkColor = Color.rgb(20, 48, 84),
                lightColor = Color.rgb(232, 242, 255),
                clearCenterHole = true,
            )
        try {
            assertEquals(url, ShareQrDecoder.decodeBitmap(bitmap))
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun decodeYuv420_decodesContiguousAndPaddedStrides() {
        val url = "https://goke.xeed.ink/s/24681357"
        val bitmap = renderQrBitmap(url, darkColor = Color.BLACK, lightColor = Color.WHITE)
        try {
            val w = bitmap.width
            val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

            val contiguousY = ByteArray(w * h) { idx -> if (Color.red(pixels[idx]) < 128) 16 else 235.toByte() }
            assertEquals(url, ShareQrDecoder.decodeYuv420(contiguousY, w, h, rowStride = w))

            // Simulate camera rowStride > width where the final row has no trailing padding
            val rowStride = w + 16
            val paddedY = ByteArray((h - 1) * rowStride + w)
            for (r in 0 until h) {
                contiguousY.copyInto(
                    destination = paddedY,
                    destinationOffset = r * rowStride,
                    startIndex = r * w,
                    endIndex = r * w + w,
                )
            }
            assertEquals(url, ShareQrDecoder.decodeYuv420(paddedY, w, h, rowStride = rowStride))
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun decodeInvalidImagesAndBuffers_returnsNull() {
        val blank = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        blank.eraseColor(Color.WHITE)
        try {
            assertNull(ShareQrDecoder.decodeBitmap(blank))
        } finally {
            blank.recycle()
        }

        val tiny = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        try {
            assertNull(ShareQrDecoder.decodeBitmap(tiny))
        } finally {
            tiny.recycle()
        }

        assertNull(ShareQrDecoder.decodeYuv420(ByteArray(0), 100, 100))
        assertNull(ShareQrDecoder.decodeYuv420(ByteArray(100), 100, 100, rowStride = 50))
        assertEquals(1, ShareQrDecoder.computeInSampleSize(800, 600, 1600))
        assertEquals(4, ShareQrDecoder.computeInSampleSize(4000, 3000, 1600))
    }

    private fun renderQrBitmap(
        payload: String,
        darkColor: Int,
        lightColor: Int,
        modulePx: Int = 8,
        quietZoneModules: Int = 4,
        clearCenterHole: Boolean = false,
    ): Bitmap {
        val matrix = QrMatrix.encode(payload)
        val n = matrix.size
        val totalModules = n + quietZoneModules * 2
        val sizePx = totalModules * modulePx
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(lightColor)

        val center = (n - 1) / 2f
        val holeR = n * 0.135f
        val pixels = IntArray(sizePx * sizePx) { lightColor }
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (!matrix[r][c]) continue
                if (clearCenterHole) {
                    val dr = r - center
                    val dc = c - center
                    if (dr * dr + dc * dc <= holeR * holeR) continue
                }
                val startY = (r + quietZoneModules) * modulePx
                val startX = (c + quietZoneModules) * modulePx
                for (dy in 0 until modulePx) {
                    val rowOffset = (startY + dy) * sizePx + startX
                    for (dx in 0 until modulePx) {
                        pixels[rowOffset + dx] = darkColor
                    }
                }
            }
        }
        bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        return bitmap
    }
}
