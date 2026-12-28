package app.goke.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import app.goke.core.change.ChangeSet
import app.goke.core.model.Attachment
import app.goke.core.model.AttachmentRefs
import app.goke.core.model.MAX_ATTACHMENT_BYTES
import app.goke.core.model.Snapshot
import app.goke.core.model.isSafeAttachmentFileName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** 待办附件的本机存储：文件放私有目录，记录里只存文件名。 */
object Attachments {
    private const val DIR = "attachments"

    fun dir(ctx: Context): File = File(ctx.filesDir, DIR).apply { mkdirs() }

    /**
     * 解析私有 `attachments/` 目录下的安全文件路径；
     * 若文件名非法或规范化路径越界（含符号链接逃逸），返回 null。
     */
    fun path(
        ctx: Context,
        a: Attachment,
    ): File? = resolveInDir(dir(ctx), a.file)

    internal fun resolveInDir(
        baseDir: File,
        fileName: String,
    ): File? {
        if (!isSafeAttachmentFileName(fileName)) return null
        return runCatching {
            val canonicalBase = baseDir.canonicalFile
            val canonicalTarget = File(canonicalBase, fileName).canonicalFile
            val basePath = canonicalBase.toPath()
            val targetPath = canonicalTarget.toPath()
            if (targetPath.startsWith(basePath) && targetPath != basePath) canonicalTarget else null
        }.getOrNull()
    }

    internal fun sanitizeGalleryDisplayName(
        rawName: String,
        fallbackExt: String,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val safeExt = fallbackExt.filter { it.isLetterOrDigit() }.ifBlank { "jpg" }
        var cleaned =
            rawName
                .filterNot { it == '/' || it == '\\' || it.code < 0x20 || it.code == 0x7F }
        while (cleaned.contains("..")) {
            cleaned = cleaned.replace("..", "")
        }
        cleaned = cleaned.trim().trimStart('.').trimEnd('.')
        if (cleaned.isBlank() || cleaned == "." || cleaned == "..") {
            return "goke_$nowMs.$safeExt"
        }
        return if (cleaned.contains('.')) cleaned else "$cleaned.$safeExt"
    }

    sealed interface ImportResult {
        data class Success(
            val attachment: Attachment,
        ) : ImportResult

        data object TooLarge : ImportResult

        data object Failed : ImportResult
    }

    private class AttachmentTooLargeException : IOException()

    /** 相册 / 文件选择 / 剪贴板给的外部 uri → 复制进私有目录（单文件上限 20 MB）。读不到或超限时返回 null。挂起：复制跑在 IO。 */
    suspend fun import(
        ctx: Context,
        uri: Uri,
        maxBytes: Long = MAX_ATTACHMENT_BYTES,
    ): Attachment? = (importWithResult(ctx, uri, maxBytes) as? ImportResult.Success)?.attachment

    /** 与 [import] 相同，但区分「超限」与「读取失败」，便于 UI 给出明确提示。 */
    suspend fun importWithResult(
        ctx: Context,
        uri: Uri,
        maxBytes: Long = MAX_ATTACHMENT_BYTES,
    ): ImportResult =
        withContext(Dispatchers.IO) {
            var target: File? = null
            try {
                val resolver = ctx.contentResolver
                val mime = resolver.getType(uri) ?: "application/octet-stream"
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
                val dest = File(dir(ctx), "${UUID.randomUUID()}.$ext")
                target = dest
                val input = resolver.openInputStream(uri) ?: return@withContext ImportResult.Failed
                input.use { stream ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val n = stream.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > maxBytes) {
                                throw AttachmentTooLargeException()
                            }
                            out.write(buf, 0, n)
                        }
                    }
                }
                ImportResult.Success(Attachment(displayName(ctx, uri) ?: "附件.$ext", mime, dest.name))
            } catch (_: AttachmentTooLargeException) {
                target?.delete()
                ImportResult.TooLarge
            } catch (_: Throwable) {
                target?.delete()
                ImportResult.Failed
            }
        }

    fun delete(
        ctx: Context,
        a: Attachment,
    ) {
        path(ctx, a)?.delete()
    }

    fun exists(
        ctx: Context,
        fileName: String,
    ): Boolean = resolveInDir(dir(ctx), fileName)?.isFile == true

    fun listFileNames(ctx: Context): Set<String> = listFileNamesInDir(dir(ctx))

    fun fileLength(
        ctx: Context,
        fileName: String,
    ): Long? = fileLengthInDir(dir(ctx), fileName)

    internal fun fileLengthInDir(
        baseDir: File,
        fileName: String,
    ): Long? {
        val file = resolveInDir(baseDir, fileName) ?: return null
        if (!file.isFile) return null
        return file.length()
    }

    fun openInputStream(
        ctx: Context,
        fileName: String,
        maxBytes: Long = MAX_ATTACHMENT_BYTES,
    ): InputStream? = openInputStreamInDir(dir(ctx), fileName, maxBytes)

    internal fun openInputStreamInDir(
        baseDir: File,
        fileName: String,
        maxBytes: Long = MAX_ATTACHMENT_BYTES,
    ): InputStream? {
        val file = resolveInDir(baseDir, fileName) ?: return null
        if (!file.isFile) return null
        val len = file.length()
        if (len <= 0L || len > maxBytes) return null
        return runCatching { BufferedInputStream(file.inputStream()) }.getOrNull()
    }

    fun readBytes(
        ctx: Context,
        fileName: String,
        maxBytes: Long = MAX_ATTACHMENT_BYTES,
    ): ByteArray? = readBytesInDir(dir(ctx), fileName, maxBytes)

    internal fun readBytesInDir(
        baseDir: File,
        fileName: String,
        maxBytes: Long = MAX_ATTACHMENT_BYTES,
    ): ByteArray? {
        val file = resolveInDir(baseDir, fileName) ?: return null
        if (!file.isFile) return null
        if (file.length() > maxBytes) return null
        return runCatching { file.readBytes() }.getOrNull()?.takeIf { it.size.toLong() <= maxBytes }
    }

    fun writeStream(
        ctx: Context,
        fileName: String,
        input: InputStream,
        maxBytes: Long = MAX_ATTACHMENT_BYTES,
    ): Boolean = writeStreamInDir(dir(ctx), fileName, input, maxBytes)

    internal fun writeStreamInDir(
        baseDir: File,
        fileName: String,
        input: InputStream,
        maxBytes: Long = MAX_ATTACHMENT_BYTES,
    ): Boolean {
        baseDir.mkdirs()
        val dest = resolveInDir(baseDir, fileName) ?: return false
        val tmp = File(baseDir, ".tmp-${UUID.randomUUID()}")
        return runCatching {
            var total = 0L
            BufferedOutputStream(tmp.outputStream()).use { out ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) {
                        throw AttachmentTooLargeException()
                    }
                    out.write(buf, 0, n)
                }
            }
            if (total == 0L) {
                tmp.delete()
                return@runCatching false
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            true
        }.onFailure {
            tmp.delete()
        }.getOrDefault(false)
    }

    fun writeStream(
        ctx: Context,
        fileName: String,
        maxBytes: Long = MAX_ATTACHMENT_BYTES,
        writer: (OutputStream) -> Unit,
    ): Boolean = writeStreamInDir(dir(ctx), fileName, maxBytes, writer)

    internal fun writeStreamInDir(
        baseDir: File,
        fileName: String,
        maxBytes: Long = MAX_ATTACHMENT_BYTES,
        writer: (OutputStream) -> Unit,
    ): Boolean {
        baseDir.mkdirs()
        val dest = resolveInDir(baseDir, fileName) ?: return false
        val tmp = File(baseDir, ".tmp-${UUID.randomUUID()}")
        var committed = false
        try {
            var total = 0L
            BufferedOutputStream(tmp.outputStream()).use { rawOut ->
                val boundedOut =
                    object : OutputStream() {
                        override fun write(b: Int) {
                            total += 1L
                            if (total > maxBytes) {
                                throw AttachmentTooLargeException()
                            }
                            rawOut.write(b)
                        }

                        override fun write(
                            b: ByteArray,
                            off: Int,
                            len: Int,
                        ) {
                            if (len <= 0) return
                            total += len.toLong()
                            if (total > maxBytes) {
                                throw AttachmentTooLargeException()
                            }
                            rawOut.write(b, off, len)
                        }

                        override fun flush() {
                            rawOut.flush()
                        }
                    }
                writer(boundedOut)
                boundedOut.flush()
            }
            if (total == 0L) {
                return false
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            committed = true
            return true
        } catch (_: AttachmentTooLargeException) {
            return false
        } finally {
            if (!committed) {
                tmp.delete()
            }
        }
    }

    fun writeBytes(
        ctx: Context,
        fileName: String,
        bytes: ByteArray,
        maxBytes: Long = MAX_ATTACHMENT_BYTES,
    ): Boolean = writeBytesInDir(dir(ctx), fileName, bytes, maxBytes)

    internal fun writeBytesInDir(
        baseDir: File,
        fileName: String,
        bytes: ByteArray,
        maxBytes: Long = MAX_ATTACHMENT_BYTES,
    ): Boolean {
        if (bytes.isEmpty() || bytes.size.toLong() > maxBytes) return false
        return writeStreamInDir(baseDir, fileName, ByteArrayInputStream(bytes), maxBytes)
    }

    internal fun listFileNamesInDir(baseDir: File): Set<String> {
        if (!baseDir.isDirectory) return emptySet()
        return baseDir
            .listFiles { f -> f.isFile && !f.name.startsWith(".tmp-") && isSafeAttachmentFileName(f.name) }
            ?.mapTo(LinkedHashSet()) { it.name }
            ?: emptySet()
    }

    /**
     * 按引用计数清理本机孤儿附件：仅删除在 [snapshot] 的所有 [app.goke.core.model.Course] 与 [app.goke.core.model.Task]
     * 中均已无引用（且不在 [extraKeep] 中）的本机文件。
     */
    fun pruneOrphans(
        ctx: Context,
        snapshot: Snapshot,
        extraKeep: Set<String> = emptySet(),
        includeDeleted: Boolean = false,
    ): Int = pruneOrphansInDir(dir(ctx), snapshot, extraKeep, includeDeleted)

    /**
     * 清理本机孤儿附件，同时保留回收站记录（[includeDeleted] = true）与待撤销变更集 [lastUndoable] 引用的文件。
     */
    fun pruneOrphansRetainingUndo(
        ctx: Context,
        snapshot: Snapshot,
        lastUndoable: ChangeSet? = null,
        extraKeep: Set<String> = emptySet(),
    ): Int = pruneOrphansRetainingUndoInDir(dir(ctx), snapshot, lastUndoable, extraKeep)

    internal fun pruneOrphansRetainingUndoInDir(
        baseDir: File,
        snapshot: Snapshot,
        lastUndoable: ChangeSet? = null,
        extraKeep: Set<String> = emptySet(),
    ): Int {
        val undoKeep = AttachmentRefs.referencedFileNames(lastUndoable)
        val combinedKeep = if (extraKeep.isEmpty()) undoKeep else extraKeep + undoKeep
        return pruneOrphansInDir(
            baseDir = baseDir,
            snapshot = snapshot,
            extraKeep = combinedKeep,
            includeDeleted = true,
        )
    }

    internal fun pruneOrphansInDir(
        baseDir: File,
        snapshot: Snapshot,
        extraKeep: Set<String> = emptySet(),
        includeDeleted: Boolean = false,
    ): Int {
        val stored = listFileNamesInDir(baseDir)
        if (stored.isEmpty()) return 0
        val orphans = AttachmentRefs.orphanFileNames(stored, snapshot, extraKeep = extraKeep, includeDeleted = includeDeleted)
        var removed = 0
        for (fileName in orphans) {
            if (resolveInDir(baseDir, fileName)?.delete() == true) {
                removed++
            }
        }
        return removed
    }

    /** 将图片附件原样导出到系统相册（`Pictures/Goke`），不重新压缩。 */
    suspend fun saveToGallery(
        ctx: Context,
        a: Attachment,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val src = path(ctx, a) ?: return@withContext false
            if (!src.isFile) return@withContext false
            val mime = a.mime.takeIf { it.startsWith("image/") } ?: "image/jpeg"
            val ext = src.extension.ifBlank { MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg" }
            val displayName = sanitizeGalleryDisplayName(a.name, ext)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = ctx.contentResolver
                val values =
                    ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                        put(MediaStore.Images.Media.MIME_TYPE, mime)
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Goke")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
                runCatching {
                    resolver.openOutputStream(uri)?.use { out ->
                        src.inputStream().use { input -> input.copyTo(out) }
                    } ?: error("openOutputStream null")
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    true
                }.onFailure {
                    resolver.delete(uri, null, null)
                }.getOrDefault(false)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Goke").apply { mkdirs() }
                runCatching {
                    val base = displayName.substringBeforeLast('.')
                    val suffix = displayName.substringAfterLast('.', ext)
                    var dest = resolveInDir(dir, displayName) ?: return@runCatching false
                    var idx = 1
                    while (dest.exists()) {
                        dest = resolveInDir(dir, "${base}_$idx.$suffix") ?: return@runCatching false
                        idx++
                    }
                    src.inputStream().use { input -> dest.outputStream().use { out -> input.copyTo(out) } }
                    MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), arrayOf(mime), null)
                    true
                }.getOrDefault(false)
            }
        }

    private fun displayName(
        ctx: Context,
        uri: Uri,
    ): String? =
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
}
