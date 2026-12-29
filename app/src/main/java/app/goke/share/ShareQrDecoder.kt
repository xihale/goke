package app.goke.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import java.util.EnumMap

/**
 * 纯 Java 离线二维码解码器（基于 ZXing `core`，无需 GMS）。
 *
 * 同时支持 CameraX YUV_420_888 实时帧与相册降采样 [Bitmap]，
 * 并兼容深色模式下 [app.goke.ui.components.CuteQrCode] 的浅色墨迹反色二维码。
 */
object ShareQrDecoder {
    private const val MAX_DECODE_DIM_PX = 1600

    private val decodeHints: Map<DecodeHintType, Any> =
        EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
            put(DecodeHintType.POSSIBLE_FORMATS, listOf(BarcodeFormat.QR_CODE))
            put(DecodeHintType.TRY_HARDER, true)
            put(DecodeHintType.ALSO_INVERTED, true)
            put(DecodeHintType.CHARACTER_SET, "UTF-8")
        }

    /** 从相册 [Uri] 降采样读取图片并解码其中的二维码文本；无二维码或读取失败返回 `null`。 */
    fun decodeUri(
        context: Context,
        uri: Uri,
        maxDimPx: Int = MAX_DECODE_DIM_PX,
    ): String? =
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val openedBounds =
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                    true
                } ?: false
            if (!openedBounds || bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return@runCatching null
            }

            val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimPx)
            val decodeOpts =
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            val bitmap =
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                } ?: return@runCatching null
            try {
                decodeBitmap(bitmap)
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()

    /** 从 [Bitmap] 解码二维码文本；未识别到二维码返回 `null`。 */
    fun decodeBitmap(bitmap: Bitmap): String? {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return null

        val readable =
            if (bitmap.config == Bitmap.Config.HARDWARE) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            } else {
                bitmap
            }
        return try {
            val pixels = IntArray(width * height)
            readable.getPixels(pixels, 0, width, 0, 0, width, height)
            decodeSource(RGBLuminanceSource(width, height, pixels))
        } catch (_: Throwable) {
            null
        } finally {
            if (readable !== bitmap) {
                readable.recycle()
            }
        }
    }

    /** 从 CameraX `ImageAnalysis` 输出的 YUV_420_888 [ImageProxy] 解码二维码文本。 */
    fun decodeImageProxy(image: ImageProxy): String? {
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0 || image.planes.isEmpty()) return null

        val yPlane = image.planes[0]
        val buffer = yPlane.buffer
        val rowStride = yPlane.rowStride
        val pixelStride = yPlane.pixelStride
        if (rowStride < width || pixelStride <= 0) return null

        val yData =
            if (pixelStride == 1 && rowStride == width && buffer.remaining() >= width * height) {
                ByteArray(width * height).also { dst ->
                    val dup = buffer.duplicate()
                    dup.rewind()
                    dup.get(dst)
                }
            } else {
                extractCompactYPlane(
                    buffer = buffer.duplicate().apply { rewind() },
                    width = width,
                    height = height,
                    rowStride = rowStride,
                    pixelStride = pixelStride,
                ) ?: return null
            }
        return decodeYuv420(yData = yData, width = width, height = height, rowStride = width)
    }

    /** 从 YUV420 亮度平面字节数组解码二维码文本；支持 `rowStride >= width`。 */
    fun decodeYuv420(
        yData: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int = width,
    ): String? {
        if (width <= 0 || height <= 0 || rowStride < width) return null
        val compact =
            if (rowStride == width) {
                if (yData.size < width * height) return null
                yData
            } else {
                val minRequired = (height - 1) * rowStride + width
                if (yData.size < minRequired) return null
                ByteArray(width * height).also { dst ->
                    for (row in 0 until height) {
                        yData.copyInto(
                            destination = dst,
                            destinationOffset = row * width,
                            startIndex = row * rowStride,
                            endIndex = row * rowStride + width,
                        )
                    }
                }
            }
        return runCatching {
            val source =
                PlanarYUVLuminanceSource(
                    compact,
                    width,
                    height,
                    0,
                    0,
                    width,
                    height,
                    false,
                )
            decodeSource(source)
        }.getOrNull()
    }

    private fun extractCompactYPlane(
        buffer: java.nio.ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
    ): ByteArray? {
        val dst = ByteArray(width * height)
        val limit = buffer.limit()
        if (pixelStride == 1) {
            val rowBuf = ByteArray(rowStride)
            for (row in 0 until height) {
                val rowStart = row * rowStride
                if (rowStart + width > limit) return null
                buffer.position(rowStart)
                val toRead = minOf(rowStride, limit - rowStart)
                buffer.get(rowBuf, 0, toRead)
                rowBuf.copyInto(dst, destinationOffset = row * width, startIndex = 0, endIndex = width)
            }
        } else {
            for (row in 0 until height) {
                val rowStart = row * rowStride
                val lastIdx = rowStart + (width - 1) * pixelStride
                if (lastIdx >= limit) return null
                val dstRowStart = row * width
                for (col in 0 until width) {
                    dst[dstRowStart + col] = buffer.get(rowStart + col * pixelStride)
                }
            }
        }
        return dst
    }

    private fun decodeSource(source: LuminanceSource): String? {
        val reader = MultiFormatReader().apply { setHints(decodeHints) }
        return tryDecode(reader, source) ?: tryDecode(reader, source.invert())
    }

    private fun tryDecode(
        reader: MultiFormatReader,
        source: LuminanceSource,
    ): String? {
        try {
            return reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text?.takeIf { it.isNotBlank() }
        } catch (_: ReaderException) {
            // Fall through to GlobalHistogramBinarizer
        } finally {
            reader.reset()
        }
        try {
            return reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source))).text?.takeIf { it.isNotBlank() }
        } catch (_: ReaderException) {
            return null
        } finally {
            reader.reset()
        }
    }

    internal fun computeInSampleSize(
        width: Int,
        height: Int,
        maxDimPx: Int,
    ): Int {
        if (width <= 0 || height <= 0 || maxDimPx <= 0) return 1
        var sample = 1
        var curW = width
        var curH = height
        while (maxOf(curW, curH) > maxDimPx) {
            sample *= 2
            curW /= 2
            curH /= 2
        }
        return sample
    }
}
