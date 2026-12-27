package app.goke.core.export

import app.goke.core.model.AttachmentRefs
import app.goke.core.model.MAX_ATTACHMENT_BYTES
import app.goke.core.model.isSafeAttachmentFileName
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 解包后的备份归档内容：包含标准化后的 [ExportBundle] 及校验通过的附件二进制映射。 */
data class BackupArchiveContent(
    val bundle: ExportBundle,
    val attachments: Map<String, ByteArray> = emptyMap(),
)

/** 仅校验并解析备份归档元数据后的轻量结果：不驻留任何附件二进制内容。 */
data class BackupArchiveSummary(
    val bundle: ExportBundle,
    val attachmentNames: Set<String> = emptySet(),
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
    private const val IO_BUFFER_SIZE = 8192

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
        return runCatching { containsBackupJsonStream(bytes.inputStream(), maxTotalBytes) }.getOrDefault(false)
    }

    /** 快速检查磁盘上的 ZIP 文件中是否包含根目录 `backup.json` 条目（流式扫描，不将整包读入堆内存）。 */
    @JvmOverloads
    fun containsBackupJson(
        file: File,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): Boolean {
        if (!file.isFile) return false
        return runCatching {
            val header = ByteArray(4)
            val hasHeader =
                file.inputStream().use { input ->
                    var read = 0
                    while (read < header.size) {
                        val n = input.read(header, read, header.size - read)
                        if (n <= 0) break
                        read += n
                    }
                    read == header.size && isZipHeader(header)
                }
            if (!hasHeader) return@runCatching false
            BufferedInputStream(file.inputStream()).use { stream ->
                containsBackupJsonStream(stream, maxTotalBytes)
            }
        }.getOrDefault(false)
    }

    private fun containsBackupJsonStream(
        input: InputStream,
        maxTotalBytes: Long,
    ): Boolean {
        var entryCount = 0
        var totalBytes = 0L
        val discardBuf = ByteArray(IO_BUFFER_SIZE)
        return ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entryCount++
                if (entryCount > MAX_ENTRIES) break
                if (!entry.isDirectory && entry.name == BACKUP_JSON_ENTRY) {
                    return@use true
                }
                totalBytes += drainBounded(zip, maxTotalBytes - totalBytes, discardBuf)
                zip.closeEntry()
            }
            false
        }
    }

    /** 流式打包 ZIP 备份：将 `backup.json` 与每个活跃引用的附件通过 8 KiB 缓冲直接写入 [output]。 */
    fun writeZip(
        bundle: ExportBundle,
        output: OutputStream,
        openAttachment: (String) -> InputStream?,
        maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
    ) {
        val buf = ByteArray(IO_BUFFER_SIZE)
        ZipOutputStream(output).use { zip ->
            val jsonBytes = bundle.toJson(pretty = true).toByteArray(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry(BACKUP_JSON_ENTRY))
            zip.write(jsonBytes)
            zip.closeEntry()

            val referenced = AttachmentRefs.referencedFileNames(bundle.snapshot, includeDeleted = false)
            for (fileName in referenced.sorted()) {
                if (!isSafeAttachmentFileName(fileName)) continue
                val stream = openAttachment(fileName) ?: continue
                stream.use { input ->
                    val firstRead = input.read(buf)
                    if (firstRead <= 0) return@use
                    var written = firstRead.toLong()
                    if (written > maxAttachmentBytes) {
                        throw BackupArchiveLimitException(
                            "Backup archive entry exceeds size limit (${BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES})",
                            BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES,
                        )
                    }
                    zip.putNextEntry(ZipEntry("$ATTACHMENTS_PREFIX$fileName"))
                    zip.write(buf, 0, firstRead)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        written += n
                        if (written > maxAttachmentBytes) {
                            throw BackupArchiveLimitException(
                                "Backup archive entry exceeds size limit (${BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES})",
                                BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES,
                            )
                        }
                        zip.write(buf, 0, n)
                    }
                    zip.closeEntry()
                }
            }
        }
    }

    fun writeZip(
        bundle: ExportBundle,
        readAttachment: (String) -> ByteArray?,
        maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        writeZip(
            bundle = bundle,
            output = baos,
            openAttachment = { fileName ->
                val bytes = readAttachment(fileName)
                if (bytes == null || bytes.isEmpty() || bytes.size.toLong() > maxAttachmentBytes) {
                    null
                } else {
                    ByteArrayInputStream(bytes)
                }
            },
            maxAttachmentBytes = maxAttachmentBytes,
        )
        return baos.toByteArray()
    }

    /**
     * 单遍流式校验 ZIP 备份并解析 `backup.json`：
     * 使用 8 KiB 丢弃缓冲区校验 [MAX_ENTRIES]、[maxJsonBytes]、[maxAttachmentBytes] 与 [maxTotalBytes]，
     * 仅返回 [ExportBundle] 及校验通过的引用附件文件名集合，不在堆中保留附件字节。
     */
    fun inspectZip(
        file: File,
        maxJsonBytes: Int = DEFAULT_MAX_JSON_BYTES,
        maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): BackupArchiveSummary =
        BufferedInputStream(file.inputStream()).use { stream ->
            inspectZip(
                input = stream,
                maxJsonBytes = maxJsonBytes,
                maxAttachmentBytes = maxAttachmentBytes,
                maxTotalBytes = maxTotalBytes,
            )
        }

    fun inspectZip(
        input: InputStream,
        maxJsonBytes: Int = DEFAULT_MAX_JSON_BYTES,
        maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): BackupArchiveSummary {
        var jsonText: String? = null
        val presentAttachments = LinkedHashSet<String>()
        val discardBuf = ByteArray(IO_BUFFER_SIZE)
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
                        totalBytes += drainBounded(zip, maxTotalBytes - totalBytes, discardBuf)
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
                            val entryBytes =
                                countBounded(
                                    stream = zip,
                                    buf = discardBuf,
                                    maxEntryBytes = maxAttachmentBytes,
                                    remainingTotalBytes = maxTotalBytes - totalBytes,
                                    entryLimitKind = BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES,
                                )
                            totalBytes += entryBytes
                            if (entryBytes > 0L) {
                                presentAttachments.add(fileName)
                            }
                        } else {
                            totalBytes += drainBounded(zip, maxTotalBytes - totalBytes, discardBuf)
                        }
                    }

                    else -> {
                        totalBytes += drainBounded(zip, maxTotalBytes - totalBytes, discardBuf)
                    }
                }
                zip.closeEntry()
            }
        }

        val resolvedJson = jsonText ?: throw IllegalArgumentException("Backup archive missing $BACKUP_JSON_ENTRY")
        val bundle = ExportBundle.fromJson(resolvedJson)
        val referenced = AttachmentRefs.referencedFileNames(bundle.snapshot, includeDeleted = true)
        val filteredNames =
            presentAttachments.filterTo(LinkedHashSet()) { fileName ->
                isSafeAttachmentFileName(fileName) && fileName in referenced
            }
        return BackupArchiveSummary(bundle = bundle, attachmentNames = filteredNames)
    }

    /**
     * 按需从暂存的 ZIP 文件中流式提取 [targetNames] 指定的附件条目，逐个回调 [onEntry]（不关闭底层 ZIP 流）。
     * 返回写入失败或缺失的附件数量。
     */
    fun extractAttachments(
        file: File,
        targetNames: Set<String>,
        maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
        onEntry: (fileName: String, input: InputStream) -> Boolean,
    ): Int {
        val wanted = targetNames.filterTo(LinkedHashSet()) { isSafeAttachmentFileName(it) }
        if (wanted.isEmpty()) return 0
        val handled = LinkedHashSet<String>()
        val discardBuf = ByteArray(IO_BUFFER_SIZE)
        var failed = 0
        var totalBytes = 0L
        var entryCount = 0

        ZipInputStream(BufferedInputStream(file.inputStream())).use { zip ->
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
                val extractedFileName =
                    if (!entry.isDirectory && name.startsWith(ATTACHMENTS_PREFIX)) {
                        val fileName = name.removePrefix(ATTACHMENTS_PREFIX)
                        if (fileName in wanted && fileName !in handled) fileName else null
                    } else {
                        null
                    }
                if (extractedFileName != null) {
                    val entryStream =
                        NonClosingBoundedInputStream(
                            delegate = zip,
                            maxEntryBytes = maxAttachmentBytes,
                            remainingTotalBytes = maxTotalBytes - totalBytes,
                        )
                    var hitTotalLimit = false
                    val ok =
                        try {
                            onEntry(extractedFileName, entryStream)
                        } catch (e: BackupArchiveLimitException) {
                            if (e.limitKind == BackupArchiveLimitException.LimitKind.TOTAL_BYTES) {
                                hitTotalLimit = true
                            }
                            false
                        }
                    totalBytes += entryStream.bytesRead
                    handled.add(extractedFileName)
                    if (!ok) {
                        failed++
                    }
                    if (hitTotalLimit) {
                        throw BackupArchiveLimitException(
                            "Backup archive exceeds total size limit (${BackupArchiveLimitException.LimitKind.TOTAL_BYTES})",
                            BackupArchiveLimitException.LimitKind.TOTAL_BYTES,
                        )
                    }
                    if (handled.size < wanted.size) {
                        totalBytes += drainBounded(zip, maxTotalBytes - totalBytes, discardBuf)
                    }
                } else {
                    totalBytes += drainBounded(zip, maxTotalBytes - totalBytes, discardBuf)
                }
                if (handled.size == wanted.size) break
                zip.closeEntry()
            }
        }
        failed += (wanted.size - handled.size)
        return failed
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

    private fun countBounded(
        stream: InputStream,
        buf: ByteArray,
        maxEntryBytes: Long,
        remainingTotalBytes: Long,
        entryLimitKind: BackupArchiveLimitException.LimitKind,
    ): Long {
        val cappedByTotal = remainingTotalBytes < maxEntryBytes
        val limit = minOf(maxEntryBytes, remainingTotalBytes).coerceAtLeast(0L)
        var readTotal = 0L
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            readTotal += n
            if (readTotal > limit) {
                val kind = if (cappedByTotal) BackupArchiveLimitException.LimitKind.TOTAL_BYTES else entryLimitKind
                throw BackupArchiveLimitException("Backup archive entry exceeds size limit ($kind)", kind)
            }
        }
        return readTotal
    }

    private fun drainBounded(
        stream: InputStream,
        remainingTotalBytes: Long,
        buf: ByteArray = ByteArray(IO_BUFFER_SIZE),
    ): Long {
        val limit = remainingTotalBytes.coerceAtLeast(0L)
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
        val buf = ByteArray(IO_BUFFER_SIZE)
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

    private class NonClosingBoundedInputStream(
        private val delegate: InputStream,
        maxEntryBytes: Long,
        remainingTotalBytes: Long,
    ) : InputStream() {
        private val cappedByTotal = remainingTotalBytes < maxEntryBytes
        private val limit = minOf(maxEntryBytes, remainingTotalBytes).coerceAtLeast(0L)
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val b = delegate.read()
            if (b >= 0) {
                bytesRead++
                checkLimit()
            }
            return b
        }

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int {
            val n = delegate.read(b, off, len)
            if (n > 0) {
                bytesRead += n
                checkLimit()
            }
            return n
        }

        override fun close() {
            // Do not close underlying ZipInputStream so subsequent entries can still be read.
        }

        private fun checkLimit() {
            if (bytesRead > limit) {
                val kind =
                    if (cappedByTotal) {
                        BackupArchiveLimitException.LimitKind.TOTAL_BYTES
                    } else {
                        BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES
                    }
                throw BackupArchiveLimitException("Backup archive entry exceeds size limit ($kind)", kind)
            }
        }
    }
}
