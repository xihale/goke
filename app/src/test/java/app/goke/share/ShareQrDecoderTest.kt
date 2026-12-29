package app.goke.share

import android.graphics.Bitmap
import android.graphics.Color
import app.goke.SmokeTestApp
import app.goke.core.util.QrMatrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.ByteBuffer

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

    @Test
    fun frameDecoder_reusesScratchBufferAndGrowsSafely() {
        val decoder = ShareQrDecoder.FrameDecoder()
        val smallBuf = ByteBuffer.allocateDirect(640 * 480)
        val largeBuf = ByteBuffer.allocateDirect(1280 * 720)

        // Routine cropped frames at 640x480 reuse the exact same scratch buffer
        assertNull(decoder.decodeYPlaneBuffer(smallBuf, 640, 480, rowStride = 640, pixelStride = 1, cropFraction = 0.76f))
        val roiBuffer = decoder.scratchBufferForTest
        assertNull(decoder.decodeYPlaneBuffer(smallBuf, 640, 480, rowStride = 640, pixelStride = 1, cropFraction = 0.76f))
        assertSame(roiBuffer, decoder.scratchBufferForTest)
        assertNull(decoder.decodeYPlaneBuffer(smallBuf, 640, 480, rowStride = 640, pixelStride = 1, cropFraction = 0.76f))
        assertSame(roiBuffer, decoder.scratchBufferForTest)

        // 4th frame triggers full-frame scan (640x480 > ROI) and grows buffer safely
        assertNull(decoder.decodeYPlaneBuffer(smallBuf, 640, 480, rowStride = 640, pixelStride = 1, cropFraction = 0.76f))
        val fullSmallBuffer = decoder.scratchBufferForTest
        assertNotSame(roiBuffer, fullSmallBuffer)
        assertEquals(640 * 480, fullSmallBuffer.size)

        // Subsequent cropped frame at 1280x720 (547x547 = 299,209 <= 307,200) reuses fullSmallBuffer
        assertNull(decoder.decodeYPlaneBuffer(largeBuf, 1280, 720, rowStride = 1280, pixelStride = 1, cropFraction = 0.76f))
        assertSame(fullSmallBuffer, decoder.scratchBufferForTest)

        // Full-frame 1280x720 grows buffer safely to 921,600 bytes and keeps reusing it
        assertNull(decoder.decodeYPlaneBuffer(largeBuf, 1280, 720, rowStride = 1280, pixelStride = 1, cropFraction = null))
        val fullLargeBuffer = decoder.scratchBufferForTest
        assertNotSame(fullSmallBuffer, fullLargeBuffer)
        assertEquals(1280 * 720, fullLargeBuffer.size)

        assertNull(decoder.decodeYPlaneBuffer(smallBuf, 640, 480, rowStride = 640, pixelStride = 1, cropFraction = 0.76f))
        assertSame(fullLargeBuffer, decoder.scratchBufferForTest)
    }

    @Test
    fun frameDecoder_decodesCenteredQrInsideCroppedRoi() {
        val url = "https://goke.xeed.ink/s/11223344"
        val frameW = 1280
        val frameH = 720
        val yPlane = renderQrOnYuvFrame(url, frameW, frameH, offsetX = null, offsetY = null, inverted = false)
        val buffer =
            ByteBuffer.allocateDirect(yPlane.size).apply {
                put(yPlane)
                flip()
            }

        val decoder = ShareQrDecoder.FrameDecoder()
        val decoded =
            decoder.decodeYPlaneBuffer(
                buffer = buffer,
                width = frameW,
                height = frameH,
                rowStride = frameW,
                pixelStride = 1,
                cropFraction = 0.76f,
            )
        assertEquals(url, decoded)
    }

    @Test
    fun frameDecoder_handlesPaddedRowStrideAndPixelStride() {
        val url = "https://goke.xeed.ink/s/99887766"
        val frameW = 640
        val frameH = 480
        val contiguousY = renderQrOnYuvFrame(url, frameW, frameH, offsetX = null, offsetY = null, inverted = false)

        // Case 1: rowStride > width with final row having no trailing padding
        val rowStride = frameW + 32
        val paddedY = ByteArray((frameH - 1) * rowStride + frameW)
        for (r in 0 until frameH) {
            contiguousY.copyInto(
                destination = paddedY,
                destinationOffset = r * rowStride,
                startIndex = r * frameW,
                endIndex = r * frameW + frameW,
            )
        }
        val paddedBuf =
            ByteBuffer.allocateDirect(paddedY.size).apply {
                put(paddedY)
                flip()
            }
        val decoder = ShareQrDecoder.FrameDecoder()
        assertEquals(
            url,
            decoder.decodeYPlaneBuffer(
                buffer = paddedBuf,
                width = frameW,
                height = frameH,
                rowStride = rowStride,
                pixelStride = 1,
                cropFraction = 0.76f,
            ),
        )

        // Case 2: pixelStride = 2 with extra row padding
        val interleavedRowStride = frameW * 2 + 16
        val interleavedY = ByteArray((frameH - 1) * interleavedRowStride + (frameW - 1) * 2 + 1)
        for (r in 0 until frameH) {
            for (c in 0 until frameW) {
                interleavedY[r * interleavedRowStride + c * 2] = contiguousY[r * frameW + c]
            }
        }
        val interleavedBuf =
            ByteBuffer.allocateDirect(interleavedY.size).apply {
                put(interleavedY)
                flip()
            }
        assertEquals(
            url,
            decoder.decodeYPlaneBuffer(
                buffer = interleavedBuf,
                width = frameW,
                height = frameH,
                rowStride = interleavedRowStride,
                pixelStride = 2,
                cropFraction = 0.76f,
            ),
        )
    }

    @Test
    fun frameDecoder_decodesDarkModeInvertedQrOnAlternatingPass() {
        val deepLink = "goke://share/44556677"
        val frameW = 1280
        val frameH = 720
        val invertedY = renderQrOnYuvFrame(deepLink, frameW, frameH, offsetX = null, offsetY = null, inverted = true)
        val buffer =
            ByteBuffer.allocateDirect(invertedY.size).apply {
                put(invertedY)
                flip()
            }

        val decoder = ShareQrDecoder.FrameDecoder()
        // Frame 0 runs normal HybridBinarizer only; Frame 1 adds inverted HybridBinarizer pass
        val first = decoder.decodeYPlaneBuffer(buffer, frameW, frameH, rowStride = frameW, pixelStride = 1, cropFraction = 0.76f)
        val second = decoder.decodeYPlaneBuffer(buffer, frameW, frameH, rowStride = frameW, pixelStride = 1, cropFraction = 0.76f)
        assertEquals(deepLink, first ?: second)
    }

    @Test
    fun frameDecoder_decodesOffCenterQrOnPeriodicFullFrameFallback() {
        val url = "https://goke.xeed.ink/s/31415926"
        val frameW = 1280
        val frameH = 720
        // Place QR code near top-left edge, completely outside centered 0.76x square ROI (left ~= 366)
        val offCenterY = renderQrOnYuvFrame(url, frameW, frameH, offsetX = 16, offsetY = 16, inverted = false, modulePx = 6)
        val buffer =
            ByteBuffer.allocateDirect(offCenterY.size).apply {
                put(offCenterY)
                flip()
            }

        val decoder = ShareQrDecoder.FrameDecoder()
        // Routine cropped frames 0, 1, 2 should miss the off-center QR code
        assertNull(decoder.decodeYPlaneBuffer(buffer, frameW, frameH, rowStride = frameW, pixelStride = 1, cropFraction = 0.76f))
        assertNull(decoder.decodeYPlaneBuffer(buffer, frameW, frameH, rowStride = frameW, pixelStride = 1, cropFraction = 0.76f))
        assertNull(decoder.decodeYPlaneBuffer(buffer, frameW, frameH, rowStride = frameW, pixelStride = 1, cropFraction = 0.76f))
        // 4th processed frame runs full-frame fallback and decodes the off-center QR code
        assertEquals(
            url,
            decoder.decodeYPlaneBuffer(buffer, frameW, frameH, rowStride = frameW, pixelStride = 1, cropFraction = 0.76f),
        )
    }

    @Test
    fun computeCenteredSquareCrop_clampsForLandscapePortraitAndTinyFrames() {
        val landscape = ShareQrDecoder.computeCenteredSquareCrop(1280, 720, 0.76f)
        assertEquals(547, landscape.width)
        assertEquals(547, landscape.height)
        assertTrue(landscape.left >= 0 && landscape.left + landscape.width <= 1280)
        assertTrue(landscape.top >= 0 && landscape.top + landscape.height <= 720)

        val portrait = ShareQrDecoder.computeCenteredSquareCrop(720, 1280, 0.76f)
        assertEquals(547, portrait.width)
        assertEquals(547, portrait.height)
        assertTrue(portrait.left >= 0 && portrait.left + portrait.width <= 720)
        assertTrue(portrait.top >= 0 && portrait.top + portrait.height <= 1280)

        val tiny = ShareQrDecoder.computeCenteredSquareCrop(1, 1, 0.76f)
        assertEquals(ShareQrDecoder.CropRect(0, 0, 1, 1), tiny)

        val invalidZero = ShareQrDecoder.computeCenteredSquareCrop(640, 480, 0f)
        assertEquals(ShareQrDecoder.CropRect(0, 0, 640, 480), invalidZero)

        val invalidNaN = ShareQrDecoder.computeCenteredSquareCrop(640, 480, Float.NaN)
        assertEquals(ShareQrDecoder.CropRect(0, 0, 640, 480), invalidNaN)
    }

    @Test
    fun frameDecoder_nonQrSyntheticYuvMicroBenchmark() {
        val width = 1280
        val height = 720
        val rowStride = width + 32
        // Synthesize textured non-QR YUV frame so ZXing binarizers exercise real finder scanning
        val syntheticY = ByteArray((height - 1) * rowStride + width)
        for (y in 0 until height) {
            val rowOffset = y * rowStride
            for (x in 0 until width) {
                syntheticY[rowOffset + x] = (((x * 13 + y * 29) xor ((x / 8) * (y / 8) * 17)) and 0xFF).toByte()
            }
        }
        val directBuf =
            ByteBuffer.allocateDirect(syntheticY.size).apply {
                put(syntheticY)
                flip()
            }

        val decoder = ShareQrDecoder.FrameDecoder()
        // Warmup JIT
        repeat(4) {
            assertNull(ShareQrDecoder.decodeYuv420(syntheticY, width, height, rowStride = rowStride))
            assertNull(decoder.decodeYPlaneBuffer(directBuf, width, height, rowStride = rowStride, pixelStride = 1, cropFraction = 0.76f))
        }
        val steadyBuffer = decoder.scratchBufferForTest

        val iterations = 16
        val baselineStartNs = System.nanoTime()
        repeat(iterations) {
            assertNull(ShareQrDecoder.decodeYuv420(syntheticY, width, height, rowStride = rowStride))
        }
        val baselineAvgMs = (System.nanoTime() - baselineStartNs) / 1_000_000.0 / iterations

        val optimizedStartNs = System.nanoTime()
        repeat(iterations) {
            assertNull(decoder.decodeYPlaneBuffer(directBuf, width, height, rowStride = rowStride, pixelStride = 1, cropFraction = 0.76f))
        }
        val optimizedAvgMs = (System.nanoTime() - optimizedStartNs) / 1_000_000.0 / iterations

        assertSame(steadyBuffer, decoder.scratchBufferForTest)
        println(
            String.format(
                "ShareQrDecoder non-QR 1280x720 YUV micro-benchmark: fullFrameTryHarder=%.2f ms/frame, frameDecoderRoi=%.2f ms/frame, speedup=%.2fx",
                baselineAvgMs,
                optimizedAvgMs,
                if (optimizedAvgMs > 0.0) baselineAvgMs / optimizedAvgMs else 0.0,
            ),
        )
    }

    private fun renderQrOnYuvFrame(
        payload: String,
        frameWidth: Int,
        frameHeight: Int,
        offsetX: Int?,
        offsetY: Int?,
        inverted: Boolean,
        modulePx: Int = 8,
    ): ByteArray {
        val bgLuma: Byte = if (inverted) 24 else 235.toByte()
        val darkColor = if (inverted) Color.rgb(220, 234, 255) else Color.BLACK
        val lightColor = if (inverted) Color.rgb(18, 28, 42) else Color.WHITE
        val bitmap = renderQrBitmap(payload, darkColor = darkColor, lightColor = lightColor, modulePx = modulePx)
        try {
            val qrW = bitmap.width
            val qrH = bitmap.height
            val pixels = IntArray(qrW * qrH)
            bitmap.getPixels(pixels, 0, qrW, 0, 0, qrW, qrH)

            val dstX = offsetX ?: ((frameWidth - qrW) / 2)
            val dstY = offsetY ?: ((frameHeight - qrH) / 2)
            val yPlane = ByteArray(frameWidth * frameHeight) { bgLuma }
            for (r in 0 until qrH) {
                val frameRow = (dstY + r) * frameWidth + dstX
                val qrRow = r * qrW
                for (c in 0 until qrW) {
                    val px = pixels[qrRow + c]
                    val luma = (0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)).toInt().coerceIn(0, 255)
                    yPlane[frameRow + c] = luma.toByte()
                }
            }
            return yPlane
        } finally {
            bitmap.recycle()
        }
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
