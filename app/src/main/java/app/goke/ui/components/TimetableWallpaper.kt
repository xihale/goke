package app.goke.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import app.goke.data.TimetableCardStyle
import app.goke.data.WallpaperScaleMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private const val WALLPAPER_FILENAME = "timetable_wallpaper.jpg"
private const val WALLPAPER_TMP_FILENAME = "timetable_wallpaper.jpg.tmp"
private const val MAX_WALLPAPER_DIM_PX = 1920
private const val WALLPAPER_JPEG_QUALITY = 88

@Volatile
private var cachedWallpaper: Pair<Long, ImageBitmap>? = null

/** 清空课表背景图内存缓存（线程安全，供 `onTrimMemory` 等场景回收）。 */
fun clearWallpaperCache() {
    cachedWallpaper = null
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

            cachedWallpaper = null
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
        cachedWallpaper = null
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

/** 全屏铺底的课表自定义背景图层 + 跟随深浅主题的遮罩纱幕。 */
@Composable
fun TimetableWallpaperLayer(
    style: TimetableCardStyle,
    modifier: Modifier = Modifier,
) {
    if (!style.hasWallpaper) return
    val bitmap = rememberTimetableWallpaper(style.wallpaperUpdatedAt) ?: return
    val scrimColor = MaterialTheme.colorScheme.background.copy(alpha = style.wallpaperDim.coerceIn(TimetableCardStyle.MIN_WALLPAPER_DIM, TimetableCardStyle.MAX_WALLPAPER_DIM))
    val contentScale =
        when (style.wallpaperScaleMode) {
            WallpaperScaleMode.CROP -> ContentScale.Crop
            WallpaperScaleMode.FIT -> ContentScale.Fit
            WallpaperScaleMode.STRETCH -> ContentScale.FillBounds
        }
    val scale = style.wallpaperScale.coerceIn(TimetableCardStyle.MIN_WALLPAPER_SCALE, TimetableCardStyle.MAX_WALLPAPER_SCALE)
    val offsetX = style.wallpaperOffsetX.coerceIn(TimetableCardStyle.MIN_WALLPAPER_OFFSET, TimetableCardStyle.MAX_WALLPAPER_OFFSET)
    val offsetY = style.wallpaperOffsetY.coerceIn(TimetableCardStyle.MIN_WALLPAPER_OFFSET, TimetableCardStyle.MAX_WALLPAPER_OFFSET)
    Box(modifier.fillMaxSize().clipToBounds()) {
        Image(
            bitmap = bitmap,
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
        Box(
            Modifier
                .fillMaxSize()
                .background(scrimColor),
        )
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

private fun applyExifOrientation(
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
