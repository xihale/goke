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
import java.nio.ByteBuffer
import java.util.EnumMap

/**
 * 纯 Java 离线二维码解码器（基于 ZXing `core`，无需 GMS）。
 *
 * 同时支持 CameraX YUV_420_888 实时帧与相册降采样 [Bitmap]，
 * 并兼容深色模式下 [app.goke.ui.components.CuteQrCode] 的浅色墨迹反色二维码。
 */
object ShareQrDecoder {
    private const val MAX_DECODE_DIM_PX = 1600
    private const val FULL_FRAME_FALLBACK_INTERVAL = 4

    private val decodeHints: Map<DecodeHintType, Any> =
        EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
            put(DecodeHintType.POSSIBLE_FORMATS, listOf(BarcodeFormat.QR_CODE))
            put(DecodeHintType.TRY_HARDER, true)
            put(DecodeHintType.ALSO_INVERTED, true)
            put(DecodeHintType.CHARACTER_SET, "UTF-8")
        }

    private val liveDecodeHints: Map<DecodeHintType, Any> =
        EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
            put(DecodeHintType.POSSIBLE_FORMATS, listOf(BarcodeFormat.QR_CODE))
            put(DecodeHintType.CHARACTER_SET, "UTF-8")
        }

    internal data class CropRect(
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int,
    )

    /**
     * 面向实时相机帧的有状态解码器（非线程安全，应在单线程 `analysisExecutor` 中复用）。
     *
     * 复用单个 [ByteArray] 缓冲与单个 [MultiFormatReader]，常规帧仅裁切中心取景框区域并省去 `TRY_HARDER`，
     * 隔帧尝试反色以兼容深色二维码，并每 4 帧执行一次全帧 + `GlobalHistogramBinarizer` 兜底。
     */
    class FrameDecoder {
        private val reader = MultiFormatReader().apply { setHints(liveDecodeHints) }
        private var scratchBuffer = ByteArray(0)
        private var frameCounter = 0

        internal val scratchBufferForTest: ByteArray
            get() = scratchBuffer

        /** 从 CameraX `ImageAnalysis` 输出的 YUV_420_888 [ImageProxy] 实时解码二维码文本。 */
        fun decodeImageProxy(
            image: ImageProxy,
            cropFraction: Float? = null,
        ): String? {
            val width = image.width
            val height = image.height
            if (width <= 0 || height <= 0 || image.planes.isEmpty()) return null

            val yPlane = image.planes[0]
            return decodeYPlaneBuffer(
                buffer = yPlane.buffer,
                width = width,
                height = height,
                rowStride = yPlane.rowStride,
                pixelStride = yPlane.pixelStride,
                cropFraction = cropFraction,
            )
        }

        internal fun decodeYPlaneBuffer(
            buffer: ByteBuffer,
            width: Int,
            height: Int,
            rowStride: Int,
            pixelStride: Int,
            cropFraction: Float? = null,
        ): String? {
            if (width <= 0 || height <= 0 || rowStride < width || pixelStride <= 0) return null

            val frameIndex = frameCounter++
            val isFullFrameFallback = frameIndex % FULL_FRAME_FALLBACK_INTERVAL == FULL_FRAME_FALLBACK_INTERVAL - 1
            val tryInverted = frameIndex % 2 == 1

            val crop =
                if (cropFraction != null && !isFullFrameFallback) {
                    computeCenteredSquareCrop(width, height, cropFraction)
                } else {
                    CropRect(left = 0, top = 0, width = width, height = height)
                }

            val requiredSize = crop.width * crop.height
            if (scratchBuffer.size < requiredSize) {
                scratchBuffer = ByteArray(requiredSize)
            }
            val extracted =
                extractCropYPlaneIntoBuffer(
                    buffer = buffer,
                    rowStride = rowStride,
                    pixelStride = pixelStride,
                    crop = crop,
                    dst = scratchBuffer,
                )
            if (!extracted) return null

            return runCatching {
                val source =
                    PlanarYUVLuminanceSource(
                        scratchBuffer,
                        crop.width,
                        crop.height,
                        0,
                        0,
                        crop.width,
                        crop.height,
                        false,
                    )
                decodeLiveSource(
                    reader = reader,
                    source = source,
                    tryInverted = tryInverted,
                    tryGlobalHistogram = isFullFrameFallback,
                )
            }.getOrNull()
        }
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
        val rowStride = yPlane.rowStride
        val pixelStride = yPlane.pixelStride
        if (rowStride < width || pixelStride <= 0) return null

        val yData = ByteArray(width * height)
        val extracted =
            extractCropYPlaneIntoBuffer(
                buffer = yPlane.buffer,
                rowStride = rowStride,
                pixelStride = pixelStride,
                crop = CropRect(left = 0, top = 0, width = width, height = height),
                dst = yData,
            )
        if (!extracted) return null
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
        val minRequired = (height - 1).toLong() * rowStride + width
        if (yData.size < minRequired) return null

        return runCatching {
            val source =
                PlanarYUVLuminanceSource(
                    yData,
                    rowStride,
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

    internal fun computeCenteredSquareCrop(
        width: Int,
        height: Int,
        cropFraction: Float,
    ): CropRect {
        if (cropFraction.isNaN() || cropFraction <= 0f || cropFraction >= 1f) {
            return CropRect(left = 0, top = 0, width = width, height = height)
        }
        val baseSide = minOf(width, height)
        val cropSide = (baseSide * cropFraction).toInt().coerceIn(1, baseSide)
        val left = ((width - cropSide) / 2).coerceIn(0, width - cropSide)
        val top = ((height - cropSide) / 2).coerceIn(0, height - cropSide)
        return CropRect(left = left, top = top, width = cropSide, height = cropSide)
    }

    private fun extractCropYPlaneIntoBuffer(
        buffer: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        crop: CropRect,
        dst: ByteArray,
    ): Boolean {
        val dup = buffer.duplicate()
        val limit = dup.limit()
        val cropLeft = crop.left
        val cropTop = crop.top
        val cropWidth = crop.width
        val cropHeight = crop.height
        if (cropWidth <= 0 || cropHeight <= 0 || dst.size < cropWidth * cropHeight) return false

        if (pixelStride == 1) {
            if (cropLeft == 0 && rowStride == cropWidth) {
                val startOffset = cropTop * rowStride
                val byteCount = cropWidth * cropHeight
                if (startOffset < 0 || startOffset + byteCount > limit) return false
                dup.position(startOffset)
                dup.get(dst, 0, byteCount)
            } else {
                for (row in 0 until cropHeight) {
                    val srcRowStart = (cropTop + row) * rowStride + cropLeft
                    if (srcRowStart < 0 || srcRowStart + cropWidth > limit) return false
                    dup.position(srcRowStart)
                    dup.get(dst, row * cropWidth, cropWidth)
                }
            }
        } else {
            for (row in 0 until cropHeight) {
                val srcRowStart = (cropTop + row) * rowStride + cropLeft * pixelStride
                val lastIdx = srcRowStart + (cropWidth - 1) * pixelStride
                if (srcRowStart < 0 || lastIdx >= limit) return false
                val dstRowStart = row * cropWidth
                for (col in 0 until cropWidth) {
                    dst[dstRowStart + col] = dup.get(srcRowStart + col * pixelStride)
                }
            }
        }
        return true
    }

    private fun decodeSource(source: LuminanceSource): String? {
        val reader = MultiFormatReader().apply { setHints(decodeHints) }
        return tryDecode(reader, source) ?: tryDecode(reader, source.invert())
    }

    private fun decodeLiveSource(
        reader: MultiFormatReader,
        source: LuminanceSource,
        tryInverted: Boolean,
        tryGlobalHistogram: Boolean,
    ): String? {
        tryDecodeHybrid(reader, source)?.let { return it }
        if (tryInverted) {
            tryDecodeHybrid(reader, source.invert())?.let { return it }
        }
        if (tryGlobalHistogram) {
            tryDecodeGlobalHistogram(reader, source)?.let { return it }
        }
        return null
    }

    private fun tryDecode(
        reader: MultiFormatReader,
        source: LuminanceSource,
    ): String? = tryDecodeHybrid(reader, source) ?: tryDecodeGlobalHistogram(reader, source)

    private fun tryDecodeHybrid(
        reader: MultiFormatReader,
        source: LuminanceSource,
    ): String? =
        try {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text?.takeIf { it.isNotBlank() }
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }

    private fun tryDecodeGlobalHistogram(
        reader: MultiFormatReader,
        source: LuminanceSource,
    ): String? =
        try {
            reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source))).text?.takeIf { it.isNotBlank() }
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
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
