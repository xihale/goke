package app.goke.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** 桌面小组件位图缓存与 FileProvider URI 共享工具（按前缀隔离不同小组件）。 */
internal object WidgetBitmapCache {
    internal const val CACHE_SUBDIR = "widgets"
    internal const val STALE_FILE_GRACE_MS = 10_000L

    private val uriSeq = AtomicLong(0L)

    internal fun webpCompressFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

    internal fun resolveLauncherPackages(ctx: Context): Set<String> =
        runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            ctx.packageManager
                .queryIntentActivities(homeIntent, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        }.getOrDefault(emptySet())

    private fun grantLauncherReadPermissions(
        ctx: Context,
        uri: Uri,
        launcherPkgs: Set<String>,
    ) {
        launcherPkgs.forEach { pkg ->
            runCatching {
                ctx.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    internal fun findCachedBitmapUri(
        ctx: Context,
        fileName: String,
        launcherPkgs: Set<String>,
        nowMs: Long = System.currentTimeMillis(),
    ): Uri? =
        runCatching {
            val dir = File(ctx.cacheDir, CACHE_SUBDIR)
            val file = File(dir, fileName)
            if (!file.isFile || file.length() <= 0L) return@runCatching null
            runCatching { file.setLastModified(nowMs) }
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
            grantLauncherReadPermissions(ctx, uri, launcherPkgs)
            uri
        }.getOrNull()

    internal fun saveBitmapUri(
        ctx: Context,
        filePrefix: String,
        widgetId: Int,
        size: WidgetKit.SizeClass,
        bitmap: Bitmap,
        launcherPkgs: Set<String>,
        nowMs: Long = System.currentTimeMillis(),
        compressFormat: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG,
        compressQuality: Int = 100,
        fileName: String? = null,
    ): Uri? =
        runCatching {
            val dir = File(ctx.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
            val scopedPrefix = "${filePrefix}_${widgetId}_"
            dir.listFiles()?.forEach { f ->
                // 避免并发刷新时删掉 Launcher 尚未异步解码完成的上一帧 PNG / WebP（fileName 为确定性缓存名时跳过目标文件）
                if (f.name.startsWith(scopedPrefix) && f.name != fileName && nowMs - f.lastModified() > STALE_FILE_GRACE_MS) {
                    runCatching {
                        val oldUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                        ctx.revokeUriPermission(oldUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    f.delete()
                }
            }
            val seq = uriSeq.incrementAndGet()
            val file =
                fileName?.let { File(dir, it) }
                    ?: File(dir, "$scopedPrefix${size.widthDp}x${size.heightDp}_${nowMs}_$seq.png")
            // 确定性文件名（如内容哈希）走临时文件 + 原子替换，避免并发刷新发布半帧；
            // 压缩失败时保留上一帧目标文件，仅清理临时文件
            val compressed =
                if (fileName == null) {
                    file.outputStream().use { out ->
                        bitmap.compress(compressFormat, compressQuality, out)
                    }
                } else {
                    val tempFile = File(dir, "$scopedPrefix${size.widthDp}x${size.heightDp}_${nowMs}_$seq.tmp")
                    val ok =
                        try {
                            tempFile.outputStream().use { out ->
                                bitmap.compress(compressFormat, compressQuality, out)
                            }
                        } catch (t: Throwable) {
                            tempFile.delete()
                            throw t
                        }
                    if (!ok) {
                        tempFile.delete()
                        return@runCatching null
                    }
                    if (file.exists()) {
                        file.delete()
                    }
                    if (!tempFile.renameTo(file)) {
                        tempFile.copyTo(file, overwrite = true)
                        tempFile.delete()
                    }
                    true
                }
            if (!compressed) {
                file.delete()
                return@runCatching null
            }
            val uri =
                runCatching {
                    FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
                }.getOrElse {
                    // 确定性缓存文件与唯一命名 PNG 不同：URI 授权失败时保留文件供下次命中，仅放弃本次 URI
                    if (fileName == null) {
                        file.delete()
                    }
                    return@runCatching null
                }
            grantLauncherReadPermissions(ctx, uri, launcherPkgs)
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
