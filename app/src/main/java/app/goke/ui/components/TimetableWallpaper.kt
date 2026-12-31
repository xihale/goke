package app.goke.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import app.goke.data.TimetableCardStyle
import app.goke.data.WallpaperScaleMode
import app.goke.ui.theme.LocalPowerSaveMode
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

private const val WALLPAPER_FILENAME = "timetable_wallpaper.jpg"
private const val WALLPAPER_TMP_FILENAME = "timetable_wallpaper.jpg.tmp"
private const val MAX_WALLPAPER_DIM_PX = 1920
private const val WALLPAPER_JPEG_QUALITY = 88
private const val SEED_SAMPLE_MAX_PX = 112
private const val MAX_BLUR_SOURCE_DIM_PX = 480
private const val MAX_BLUR_CACHE_ENTRIES = 2
private const val MAX_SOFTWARE_BLUR_RADIUS = 64
private const val SOFTWARE_BLUR_PASSES = 3
internal const val FALLBACK_BLUR_SCRIM_MIN_ALPHA = 0.60f

internal data class WallpaperBlurPolicy(
    val quantizedBlurDp: Int,
    val shouldBlur: Boolean,
    val resolvedDim: Float,
)

internal data class WallpaperBlurCacheKey(
    val wallpaperUpdatedAt: Long,
    val quantizedBlurDp: Int,
)

internal class WallpaperBlurCache(
    private val maxEntries: Int = MAX_BLUR_CACHE_ENTRIES,
) {
    private val lock = Any()
    private val entries = LinkedHashMap<WallpaperBlurCacheKey, ImageBitmap>(maxEntries + 1, 0.75f, true)

    fun get(key: WallpaperBlurCacheKey): ImageBitmap? =
        synchronized(lock) {
            entries[key]
        }

    fun put(
        key: WallpaperBlurCacheKey,
        bitmap: ImageBitmap,
    ) {
        synchronized(lock) {
            entries[key] = bitmap
            while (entries.size > maxEntries) {
                val eldestKey =
                    entries.entries
                        .iterator()
                        .next()
                        .key
                entries.remove(eldestKey)
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
        }
    }

    fun size(): Int = synchronized(lock) { entries.size }

    fun containsKey(key: WallpaperBlurCacheKey): Boolean = synchronized(lock) { entries.containsKey(key) }
}

private class RetainedBitmapHolder(
    var value: ImageBitmap? = null,
)

@Volatile
private var cachedWallpaper: Pair<Long, ImageBitmap>? = null

internal val blurredWallpaperCache = WallpaperBlurCache()

/** 清空课表背景图与预模糊位图内存缓存（线程安全，供 `onTrimMemory` 等场景回收）。 */
fun clearWallpaperCache() {
    cachedWallpaper = null
    blurredWallpaperCache.clear()
}

internal fun quantizeWallpaperBlurDp(blurDp: Float): Int {
    if (!blurDp.isFinite() || blurDp <= 0f) return 0
    return blurDp.roundToInt().coerceAtLeast(0)
}

internal fun resolveWallpaperBlurPolicy(
    blurDp: Float,
    rawDim: Float,
    powerSaveMode: Boolean,
    reduceMotion: Boolean,
): WallpaperBlurPolicy {
    val clampedDim = rawDim.coerceIn(0f, TimetableCardStyle.MAX_WALLPAPER_DIM)
    val blurRequested = blurDp.isFinite() && blurDp > 0f
    val quantized = quantizeWallpaperBlurDp(blurDp)
    val suppressBlur = powerSaveMode || reduceMotion
    val shouldBlur = blurRequested && quantized > 0 && !suppressBlur
    val resolvedDim =
        if (blurRequested && suppressBlur) {
            clampedDim.coerceAtLeast(FALLBACK_BLUR_SCRIM_MIN_ALPHA)
        } else {
            clampedDim
        }
    return WallpaperBlurPolicy(
        quantizedBlurDp = if (shouldBlur) quantized else 0,
        shouldBlur = shouldBlur,
        resolvedDim = resolvedDim,
    )
}

/** 从相册 URI 降采样（最长边 <= 1920px）并按 EXIF 旋正后，原子写入应用私有目录；失败返回 null。 */
suspend fun importTimetableWallpaper(
    context: Context,
    uri: Uri,
): Long? =
    withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val openedBounds =
                resolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                    true
                } ?: false
            if (!openedBounds || bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_WALLPAPER_DIM_PX)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded =
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
                    ?: return@runCatching null

            val orientation =
                runCatching {
                    resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
                        ?: ExifInterface.ORIENTATION_NORMAL
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val oriented = applyExifOrientation(decoded, orientation)
            if (oriented !== decoded) decoded.recycle()

            val target = File(context.filesDir, WALLPAPER_FILENAME)
            val tmp = File(context.filesDir, WALLPAPER_TMP_FILENAME)
            try {
                FileOutputStream(tmp).use { out ->
                    if (!oriented.compress(Bitmap.CompressFormat.JPEG, WALLPAPER_JPEG_QUALITY, out)) {
                        return@runCatching null
                    }
                    out.flush()
                }
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            } finally {
                oriented.recycle()
            }

            clearWallpaperCache()
            System.currentTimeMillis().coerceAtLeast(1L)
        }.getOrNull()
    }

/** 删除自定义课表背景图并清空内存缓存。 */
suspend fun clearTimetableWallpaper(context: Context) {
    withContext(Dispatchers.IO) {
        runCatching {
            File(context.filesDir, WALLPAPER_FILENAME).delete()
            File(context.filesDir, WALLPAPER_TMP_FILENAME).delete()
        }
        clearWallpaperCache()
    }
}

/**
 * 从当前保存的自定义背景图中提取莫奈种子色（QuantizerCelebi + Score）。
 * 仅在 IO 线程运行；若文件不存在或解析失败返回 null。
 */
suspend fun extractWallpaperSeedColorFromFile(context: Context): Int? =
    withContext(Dispatchers.IO) {
        runCatching {
            val file = File(context.filesDir, WALLPAPER_FILENAME)
            if (!file.exists()) return@runCatching null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, SEED_SAMPLE_MAX_PX)
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@runCatching null
            try {
                extractSeedColorFromBitmap(decoded)
            } finally {
                decoded.recycle()
            }
        }.getOrNull()
    }

/** 使用 Material Color Utilities 从位图提取最适合作为莫奈主色的种子 ARGB。 */
internal fun extractSeedColorFromBitmap(bitmap: Bitmap): Int? {
    if (bitmap.width <= 0 || bitmap.height <= 0) return null
    val maxSide = maxOf(bitmap.width, bitmap.height)
    val scaled =
        if (maxSide > SEED_SAMPLE_MAX_PX) {
            val ratio = SEED_SAMPLE_MAX_PX.toFloat() / maxSide
            val w = (bitmap.width * ratio).toInt().coerceAtLeast(1)
            val h = (bitmap.height * ratio).toInt().coerceAtLeast(1)
            bitmap.scale(w, h)
        } else {
            bitmap
        }
    return try {
        val pixels = IntArray(scaled.width * scaled.height)
        scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        val quantized = QuantizerCelebi.quantize(pixels, 128)
        Score.score(quantized, 1, null, true).firstOrNull()
    } finally {
        if (scaled !== bitmap) scaled.recycle()
    }
}

/** 按 [wallpaperUpdatedAt] 键值读取课表背景图，命中单条内存缓存时同步零闪烁返回。 */
@Composable
fun rememberTimetableWallpaper(wallpaperUpdatedAt: Long): ImageBitmap? {
    if (wallpaperUpdatedAt <= 0L) return null
    val hit = cachedWallpaper
    if (hit != null && hit.first == wallpaperUpdatedAt) return hit.second

    val ctx = LocalContext.current.applicationContext
    val loaded by produceState<ImageBitmap?>(initialValue = hit?.second, key1 = wallpaperUpdatedAt) {
        value =
            withContext(Dispatchers.IO) {
                val file = File(ctx.filesDir, WALLPAPER_FILENAME)
                if (!file.exists()) {
                    null
                } else {
                    runCatching {
                        val dm = ctx.resources.displayMetrics
                        val screenMax = maxOf(dm.widthPixels, dm.heightPixels).takeIf { it > 0 } ?: MAX_WALLPAPER_DIM_PX
                        val targetMax = minOf(MAX_WALLPAPER_DIM_PX, screenMax)
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.absolutePath, bounds)
                        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                        val decodeOpts =
                            BitmapFactory.Options().apply {
                                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, targetMax)
                            }
                        BitmapFactory.decodeFile(file.absolutePath, decodeOpts)?.asImageBitmap()
                    }.getOrNull()?.also { bmp ->
                        cachedWallpaper = wallpaperUpdatedAt to bmp
                    }
                }
            }
    }
    return loaded
}

@Composable
private fun rememberBlurredWallpaper(
    wallpaperUpdatedAt: Long,
    baseBitmap: ImageBitmap,
    quantizedBlurDp: Int,
    density: Float,
): ImageBitmap {
    val retainedHolder = remember(wallpaperUpdatedAt) { RetainedBitmapHolder() }
    if (quantizedBlurDp <= 0) {
        retainedHolder.value = baseBitmap
        return baseBitmap
    }
    val cacheKey = WallpaperBlurCacheKey(wallpaperUpdatedAt, quantizedBlurDp)
    val cachedHit = blurredWallpaperCache.get(cacheKey)
    if (cachedHit != null) {
        retainedHolder.value = cachedHit
        return cachedHit
    }

    val computed by produceState<ImageBitmap?>(
        initialValue = retainedHolder.value,
        key1 = wallpaperUpdatedAt,
        key2 = quantizedBlurDp,
        key3 = baseBitmap,
    ) {
        val hitAfterLaunch = blurredWallpaperCache.get(cacheKey)
        if (hitAfterLaunch != null) {
            retainedHolder.value = hitAfterLaunch
            value = hitAfterLaunch
            return@produceState
        }
        val blurred =
            withContext(Dispatchers.Default) {
                runCatching {
                    createPreBlurredWallpaperBitmap(
                        source = baseBitmap.asAndroidBitmap(),
                        quantizedBlurDp = quantizedBlurDp,
                        density = density,
                    )?.asImageBitmap()
                }.getOrNull()
            }
        if (blurred != null) {
            blurredWallpaperCache.put(cacheKey, blurred)
            retainedHolder.value = blurred
            value = blurred
        }
    }
    return computed ?: retainedHolder.value ?: baseBitmap
}

/** 全屏铺底的课表自定义背景图层 + 跟随深浅主题的遮罩纱幕（可选离线预模糊，省电/减少动画时自动降级）。 */
@Composable
fun TimetableWallpaperLayer(
    style: TimetableCardStyle,
    modifier: Modifier = Modifier,
    blurDp: Dp = 0.dp,
    scrimAlphaOverride: Float? = null,
    visible: Boolean = true,
) {
    if (!style.hasWallpaper) return
    val visibilityAlphaState =
        animateFloatAsState(
            targetValue = if (visible) 1f else 0f,
            animationSpec = MintTheme.effects(),
            label = "wallpaper-visibility-alpha",
        )
    val shouldDrawWallpaper by remember { derivedStateOf { visibilityAlphaState.value > 0f } }
    val bitmap = rememberTimetableWallpaper(style.wallpaperUpdatedAt) ?: return
    val powerSaveMode = LocalPowerSaveMode.current
    val reduceMotion = LocalReduceMotion.current
    val rawDim = scrimAlphaOverride ?: style.wallpaperDim
    val blurPolicy =
        resolveWallpaperBlurPolicy(
            blurDp = blurDp.value,
            rawDim = rawDim,
            powerSaveMode = powerSaveMode,
            reduceMotion = reduceMotion,
        )
    val scrimAlphaState =
        animateFloatAsState(
            targetValue = blurPolicy.resolvedDim,
            animationSpec = MintTheme.effects(),
            label = "wallpaper-scrim-alpha",
        )
    val displayBitmap =
        rememberBlurredWallpaper(
            wallpaperUpdatedAt = style.wallpaperUpdatedAt,
            baseBitmap = bitmap,
            quantizedBlurDp = if (blurPolicy.shouldBlur) blurPolicy.quantizedBlurDp else 0,
            density = LocalDensity.current.density,
        )
    if (!shouldDrawWallpaper) return
    val contentScale =
        when (style.wallpaperScaleMode) {
            WallpaperScaleMode.CROP -> ContentScale.Crop
            WallpaperScaleMode.FIT -> ContentScale.Fit
            WallpaperScaleMode.STRETCH -> ContentScale.FillBounds
        }
    val scale = style.wallpaperScale.coerceIn(TimetableCardStyle.MIN_WALLPAPER_SCALE, TimetableCardStyle.MAX_WALLPAPER_SCALE)
    val offsetX = style.wallpaperOffsetX.coerceIn(TimetableCardStyle.MIN_WALLPAPER_OFFSET, TimetableCardStyle.MAX_WALLPAPER_OFFSET)
    val offsetY = style.wallpaperOffsetY.coerceIn(TimetableCardStyle.MIN_WALLPAPER_OFFSET, TimetableCardStyle.MAX_WALLPAPER_OFFSET)
    val scrimBaseColor = MaterialTheme.colorScheme.background
    Box(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .graphicsLayer { alpha = visibilityAlphaState.value },
    ) {
        Crossfade(
            targetState = displayBitmap,
            modifier = Modifier.fillMaxSize(),
            animationSpec = MintTheme.effects(),
            label = "wallpaper-bitmap-crossfade",
        ) { targetBitmap ->
            Image(
                bitmap = targetBitmap,
                contentDescription = null,
                contentScale = contentScale,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX * size.width
                            translationY = offsetY * size.height
                        },
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val alpha = scrimAlphaState.value
                    if (alpha > 0f) {
                        drawRect(scrimBaseColor.copy(alpha = alpha))
                    }
                },
        )
    }
}

internal fun computeBlurDownsampledSize(
    width: Int,
    height: Int,
    maxDim: Int = MAX_BLUR_SOURCE_DIM_PX,
): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return 0 to 0
    val longest = maxOf(width, height)
    if (longest <= maxDim) return width to height
    val ratio = maxDim.toFloat() / longest.toFloat()
    val dstW = (width * ratio).roundToInt().coerceAtLeast(1)
    val dstH = (height * ratio).roundToInt().coerceAtLeast(1)
    return dstW to dstH
}

internal fun computeSoftwareBlurRadiusPx(
    quantizedBlurDp: Int,
    density: Float,
    sourceMaxDim: Int,
    downsampledMaxDim: Int,
): Int {
    if (quantizedBlurDp <= 0 || sourceMaxDim <= 0 || downsampledMaxDim <= 0) return 0
    val safeDensity = if (density.isFinite() && density > 0f) density else 1f
    val downscaleRatio = downsampledMaxDim.toFloat() / sourceMaxDim.toFloat()
    val scaledBlurPx = quantizedBlurDp * safeDensity * downscaleRatio
    return (scaledBlurPx - 0.5f).roundToInt().coerceIn(1, MAX_SOFTWARE_BLUR_RADIUS)
}

internal fun createPreBlurredWallpaperBitmap(
    source: Bitmap,
    quantizedBlurDp: Int,
    density: Float,
): Bitmap? {
    if (source.isRecycled || source.width <= 0 || source.height <= 0 || quantizedBlurDp <= 0) return null
    val (dstW, dstH) = computeBlurDownsampledSize(source.width, source.height, MAX_BLUR_SOURCE_DIM_PX)
    if (dstW <= 0 || dstH <= 0) return null
    val radius =
        computeSoftwareBlurRadiusPx(
            quantizedBlurDp = quantizedBlurDp,
            density = density,
            sourceMaxDim = maxOf(source.width, source.height),
            downsampledMaxDim = maxOf(dstW, dstH),
        )
    if (radius <= 0) return null

    val scaled =
        if (dstW != source.width || dstH != source.height) {
            source.scale(dstW, dstH)
        } else {
            source
        }
    val readable =
        if (scaled.config == Bitmap.Config.HARDWARE) {
            scaled.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            scaled
        }
    try {
        val pixelCount = dstW * dstH
        val srcPixels = IntArray(pixelCount)
        val dstPixels = IntArray(pixelCount)
        readable.getPixels(srcPixels, 0, dstW, 0, 0, dstW, dstH)
        repeat(SOFTWARE_BLUR_PASSES) {
            boxBlurHorizontal(srcPixels, dstPixels, dstW, dstH, radius)
            boxBlurVertical(dstPixels, srcPixels, dstW, dstH, radius)
        }
        val output = createBitmap(dstW, dstH)
        output.setPixels(srcPixels, 0, dstW, 0, 0, dstW, dstH)
        return output
    } finally {
        if (readable !== scaled) readable.recycle()
        if (scaled !== source) scaled.recycle()
    }
}

private fun boxBlurHorizontal(
    src: IntArray,
    dst: IntArray,
    width: Int,
    height: Int,
    radius: Int,
) {
    val div = radius * 2 + 1
    val lastX = width - 1
    for (y in 0 until height) {
        val rowOffset = y * width
        val firstPixel = src[rowOffset]
        var aSum = ((firstPixel ushr 24) and 0xFF) * (radius + 1)
        var rSum = ((firstPixel ushr 16) and 0xFF) * (radius + 1)
        var gSum = ((firstPixel ushr 8) and 0xFF) * (radius + 1)
        var bSum = (firstPixel and 0xFF) * (radius + 1)
        for (i in 1..radius) {
            val p = src[rowOffset + minOf(i, lastX)]
            aSum += (p ushr 24) and 0xFF
            rSum += (p ushr 16) and 0xFF
            gSum += (p ushr 8) and 0xFF
            bSum += p and 0xFF
        }
        for (x in 0 until width) {
            dst[rowOffset + x] =
                ((aSum / div) shl 24) or
                ((rSum / div) shl 16) or
                ((gSum / div) shl 8) or
                (bSum / div)
            val addPixel = src[rowOffset + minOf(x + radius + 1, lastX)]
            val subPixel = src[rowOffset + maxOf(x - radius, 0)]
            aSum += ((addPixel ushr 24) and 0xFF) - ((subPixel ushr 24) and 0xFF)
            rSum += ((addPixel ushr 16) and 0xFF) - ((subPixel ushr 16) and 0xFF)
            gSum += ((addPixel ushr 8) and 0xFF) - ((subPixel ushr 8) and 0xFF)
            bSum += (addPixel and 0xFF) - (subPixel and 0xFF)
        }
    }
}

private fun boxBlurVertical(
    src: IntArray,
    dst: IntArray,
    width: Int,
    height: Int,
    radius: Int,
) {
    val div = radius * 2 + 1
    val lastY = height - 1
    for (x in 0 until width) {
        val firstPixel = src[x]
        var aSum = ((firstPixel ushr 24) and 0xFF) * (radius + 1)
        var rSum = ((firstPixel ushr 16) and 0xFF) * (radius + 1)
        var gSum = ((firstPixel ushr 8) and 0xFF) * (radius + 1)
        var bSum = (firstPixel and 0xFF) * (radius + 1)
        for (i in 1..radius) {
            val p = src[minOf(i, lastY) * width + x]
            aSum += (p ushr 24) and 0xFF
            rSum += (p ushr 16) and 0xFF
            gSum += (p ushr 8) and 0xFF
            bSum += p and 0xFF
        }
        for (y in 0 until height) {
            dst[y * width + x] =
                ((aSum / div) shl 24) or
                ((rSum / div) shl 16) or
                ((gSum / div) shl 8) or
                (bSum / div)
            val addPixel = src[minOf(y + radius + 1, lastY) * width + x]
            val subPixel = src[maxOf(y - radius, 0) * width + x]
            aSum += ((addPixel ushr 24) and 0xFF) - ((subPixel ushr 24) and 0xFF)
            rSum += ((addPixel ushr 16) and 0xFF) - ((subPixel ushr 16) and 0xFF)
            gSum += ((addPixel ushr 8) and 0xFF) - ((subPixel ushr 8) and 0xFF)
            bSum += (addPixel and 0xFF) - (subPixel and 0xFF)
        }
    }
}

private fun computeInSampleSize(
    width: Int,
    height: Int,
    maxDim: Int,
): Int {
    var sample = 1
    var longest = maxOf(width, height)
    while (longest / 2 > maxDim) {
        sample *= 2
        longest /= 2
    }
    return sample.coerceAtLeast(1)
}

internal fun applyExifOrientation(
    bitmap: Bitmap,
    orientation: Int,
): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> {
            matrix.postRotate(90f)
        }

        ExifInterface.ORIENTATION_ROTATE_180 -> {
            matrix.postRotate(180f)
        }

        ExifInterface.ORIENTATION_ROTATE_270 -> {
            matrix.postRotate(270f)
        }

        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
            matrix.postScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
            matrix.postScale(1f, -1f)
        }

        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }

        else -> {
            return bitmap
        }
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}
