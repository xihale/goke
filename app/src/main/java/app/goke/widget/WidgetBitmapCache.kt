package app.goke.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** 桌面小组件位图缓存与 FileProvider URI 共享工具（按前缀隔离不同小组件）。 */
internal object WidgetBitmapCache {
    internal const val CACHE_SUBDIR = "widgets"
    internal const val STALE_FILE_GRACE_MS = 10_000L

    private val uriSeq = AtomicLong(0L)

    internal fun resolveLauncherPackages(ctx: Context): Set<String> =
        runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            ctx.packageManager
                .queryIntentActivities(homeIntent, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        }.getOrDefault(emptySet())

    internal fun saveBitmapUri(
        ctx: Context,
        filePrefix: String,
        widgetId: Int,
        size: WidgetKit.SizeClass,
        bitmap: Bitmap,
        launcherPkgs: Set<String>,
        nowMs: Long = System.currentTimeMillis(),
    ): Uri? =
        runCatching {
            val dir = File(ctx.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
            val scopedPrefix = "${filePrefix}_${widgetId}_"
            dir.listFiles()?.forEach { f ->
                // 避免并发刷新时删掉 Launcher 尚未异步解码完成的上一帧 PNG
                if (f.name.startsWith(scopedPrefix) && nowMs - f.lastModified() > STALE_FILE_GRACE_MS) {
                    runCatching {
                        val oldUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                        ctx.revokeUriPermission(oldUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    f.delete()
                }
            }
            val seq = uriSeq.incrementAndGet()
            val file = File(dir, "$scopedPrefix${size.widthDp}x${size.heightDp}_${nowMs}_$seq.png")
            val compressed =
                file.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            if (!compressed) {
                file.delete()
                return@runCatching null
            }
            val uri =
                runCatching {
                    FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
                }.getOrElse {
                    file.delete()
                    return@runCatching null
                }
            launcherPkgs.forEach { pkg ->
                runCatching {
                    ctx.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            uri
        }.getOrNull()

    internal fun cleanupFiles(
        ctx: Context,
        filePrefix: String,
        widgetId: Int?,
    ) {
        runCatching {
            val dir = File(ctx.cacheDir, CACHE_SUBDIR)
            if (!dir.exists()) return@runCatching
            val prefix = widgetId?.let { "${filePrefix}_${it}_" } ?: "${filePrefix}_"
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith(prefix)) {
                    runCatching {
                        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                        ctx.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    f.delete()
                }
            }
        }
    }
}
