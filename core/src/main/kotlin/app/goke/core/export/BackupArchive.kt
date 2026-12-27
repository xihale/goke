package app.goke.core.export

import app.goke.core.model.AttachmentRefs
import app.goke.core.model.MAX_ATTACHMENT_BYTES
import app.goke.core.model.isSafeAttachmentFileName
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 解包后的备份归档内容：包含标准化后的 [ExportBundle] 及校验通过的附件二进制映射。 */
data class BackupArchiveContent(
    val bundle: ExportBundle,
    val attachments: Map<String, ByteArray> = emptyMap(),
)

/** 备份归档超出条目数或体积上限时抛出的专用异常。 */
class BackupArchiveLimitException(
    message: String,
    val limitKind: LimitKind = LimitKind.TOTAL_BYTES,
) : IllegalArgumentException(message) {
    enum class LimitKind {
        ENTRIES,
        JSON_BYTES,
        ATTACHMENT_BYTES,
        TOTAL_BYTES,
    }
}

/**
 * 跨端兼容的 ZIP 备份打包与解包器：
 * - `backup.json`：标准 v1 [ExportBundle] JSON；
 * - `attachments/<fileName>`：由快照中活跃课程/待办引用的单层安全文件名附件（单文件上限 20 MB）。
 *
 * 与 iOS `BackupArchive.swift` 格式完全一致。
 */
object BackupArchive {
    const val BACKUP_JSON_ENTRY = "backup.json"
    const val ATTACHMENTS_PREFIX = "attachments/"
    const val DEFAULT_MAX_JSON_BYTES = 16 * 1024 * 1024
    const val DEFAULT_MAX_TOTAL_BYTES = 200L * 1024L * 1024L
    const val MAX_ENTRIES = 512

    fun isZipHeader(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()

    /** 快速检查 ZIP 字节流中是否包含根目录 `backup.json` 条目（最多检查 [MAX_ENTRIES] 个条目，解压总字节不超过 [maxTotalBytes]）。 */
    @JvmOverloads
    fun containsBackupJson(
        bytes: ByteArray,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): Boolean {
        if (!isZipHeader(bytes)) return false
        return runCatching {
            var entryCount = 0
            var totalBytes = 0L
            ZipInputStream(bytes.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ENTRIES) break
                    if (!entry.isDirectory && entry.name == BACKUP_JSON_ENTRY) {
                        return@use true
                    }
                    totalBytes += drainBounded(zip, maxTotalBytes - totalBytes)
                    zip.closeEntry()
                }
                false
            }
        }.getOrDefault(false)
    }

    fun writeZip(
        bundle: ExportBundle,
        readAttachment: (String) -> ByteArray?,
        maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            val jsonBytes = bundle.toJson(pretty = true).toByteArray(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry(BACKUP_JSON_ENTRY))
            zip.write(jsonBytes)
            zip.closeEntry()

            val referenced = AttachmentRefs.referencedFileNames(bundle.snapshot, includeDeleted = false)
            for (fileName in referenced.sorted()) {
                if (!isSafeAttachmentFileName(fileName)) continue
                val bytes = readAttachment(fileName) ?: continue
                if (bytes.isEmpty() || bytes.size.toLong() > maxAttachmentBytes) continue
                zip.putNextEntry(ZipEntry("$ATTACHMENTS_PREFIX$fileName"))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    fun readZip(
        input: InputStream,
        maxJsonBytes: Int = DEFAULT_MAX_JSON_BYTES,
        maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): BackupArchiveContent {
        var jsonText: String? = null
        val rawAttachments = LinkedHashMap<String, ByteArray>()
        var totalBytes = 0L
        var entryCount = 0

        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entryCount++
                if (entryCount > MAX_ENTRIES) {
                    throw BackupArchiveLimitException(
                        "Backup archive exceeds maximum entry count ($MAX_ENTRIES)",
                        BackupArchiveLimitException.LimitKind.ENTRIES,
                    )
                }
                val name = entry.name
                when {
                    entry.isDirectory -> {
                        totalBytes += drainBounded(zip, maxTotalBytes - totalBytes)
                    }

                    name == BACKUP_JSON_ENTRY -> {
                        val bytes =
                            readBounded(
                                stream = zip,
                                maxEntryBytes = maxJsonBytes.toLong(),
                                remainingTotalBytes = maxTotalBytes - totalBytes,
                                entryLimitKind = BackupArchiveLimitException.LimitKind.JSON_BYTES,
                            )
                        totalBytes += bytes.size
                        jsonText = bytes.toString(Charsets.UTF_8)
                    }

                    name.startsWith(ATTACHMENTS_PREFIX) -> {
                        val fileName = name.removePrefix(ATTACHMENTS_PREFIX)
                        if (isSafeAttachmentFileName(fileName)) {
                            val bytes =
                                readBounded(
                                    stream = zip,
                                    maxEntryBytes = maxAttachmentBytes,
                                    remainingTotalBytes = maxTotalBytes - totalBytes,
                                    entryLimitKind = BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES,
                                )
                            totalBytes += bytes.size
                            if (bytes.isNotEmpty()) {
                                rawAttachments[fileName] = bytes
                            }
                        } else {
                            totalBytes += drainBounded(zip, maxTotalBytes - totalBytes)
                        }
                    }

                    else -> {
                        totalBytes += drainBounded(zip, maxTotalBytes - totalBytes)
                    }
                }
                zip.closeEntry()
            }
        }

        val resolvedJson = jsonText ?: throw IllegalArgumentException("Backup archive missing $BACKUP_JSON_ENTRY")
        val bundle = ExportBundle.fromJson(resolvedJson)
        val referenced = AttachmentRefs.referencedFileNames(bundle.snapshot, includeDeleted = true)
        val filteredAttachments =
            rawAttachments.filterKeys { fileName ->
                isSafeAttachmentFileName(fileName) && fileName in referenced
            }
        return BackupArchiveContent(bundle = bundle, attachments = filteredAttachments)
    }

    private fun drainBounded(
        stream: InputStream,
        remainingTotalBytes: Long,
    ): Long {
        val limit = remainingTotalBytes.coerceAtLeast(0L)
        val buf = ByteArray(8192)
        var readTotal = 0L
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            readTotal += n
            if (readTotal > limit) {
                throw BackupArchiveLimitException(
                    "Backup archive exceeds total size limit (${BackupArchiveLimitException.LimitKind.TOTAL_BYTES})",
                    BackupArchiveLimitException.LimitKind.TOTAL_BYTES,
                )
            }
        }
        return readTotal
    }

    private fun readBounded(
        stream: InputStream,
        maxEntryBytes: Long,
        remainingTotalBytes: Long,
        entryLimitKind: BackupArchiveLimitException.LimitKind,
    ): ByteArray {
        val cappedByTotal = remainingTotalBytes < maxEntryBytes
        val limit = minOf(maxEntryBytes, remainingTotalBytes).coerceAtLeast(0L)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var readTotal = 0L
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            readTotal += n
            if (readTotal > limit) {
                val kind = if (cappedByTotal) BackupArchiveLimitException.LimitKind.TOTAL_BYTES else entryLimitKind
                throw BackupArchiveLimitException("Backup archive entry exceeds size limit ($kind)", kind)
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
