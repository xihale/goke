package app.goke.core.export

import app.goke.core.model.AttachmentRefs
import app.goke.core.model.MAX_ATTACHMENT_BYTES
import app.goke.core.model.isSafeAttachmentFileName
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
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
    private val PRECOMPRESSED_EXTENSIONS =
        setOf(
            "jpg",
            "jpeg",
            "png",
            "webp",
            "heic",
            "heif",
            "gif",
            "mp4",
            "mov",
            "m4a",
            "mp3",
            "aac",
            "ogg",
            "opus",
            "pdf",
            "docx",
            "xlsx",
            "pptx",
            "zip",
            "gz",
            "7z",
            "rar",
        )

    /** 判断附件文件名扩展名是否属于已压缩格式（适合以 [ZipEntry.STORED] 原样存储，避免重复 DEFLATE）。 */
    fun isPrecompressedAttachment(fileName: String): Boolean {
        val dot = fileName.lastIndexOf('.')
        if (dot < 0 || dot == fileName.lastIndex) return false
        val ext = fileName.substring(dot + 1).lowercase(Locale.ROOT)
        return ext in PRECOMPRESSED_EXTENSIONS
    }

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

    /** 快速检查磁盘上的 ZIP 文件中是否包含根目录 `backup.json` 条目（通过 [ZipFile] 中央目录随机访问，不解压附件内容）。 */
    @JvmOverloads
    fun containsBackupJson(
        file: File,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): Boolean {
        if (!file.isFile) return false
        return runCatching {
            ZipFile(file).use { zip ->
                val backupEntry = zip.getEntry(BACKUP_JSON_ENTRY)
                if (backupEntry == null || backupEntry.isDirectory) return@use false
                if (zip.size() > MAX_ENTRIES) return@use false
                var entryCount = 0
                var totalBytes = 0L
                var discardBuf: ByteArray? = null
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    entryCount++
                    if (entryCount > MAX_ENTRIES) return@use false
                    val declaredSize = entry.size
                    val entryBytes =
                        if (declaredSize >= 0L) {
                            if (declaredSize > (maxTotalBytes - totalBytes).coerceAtLeast(0L)) {
                                return@use false
                            }
                            declaredSize
                        } else {
                            val buf = discardBuf ?: ByteArray(IO_BUFFER_SIZE).also { discardBuf = it }
                            zip.getInputStream(entry).use { stream ->
                                drainBounded(stream, maxTotalBytes - totalBytes, buf)
                            }
                        }
                    totalBytes += entryBytes
                }
                true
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

    private data class StoredEntryStats(
        val size: Long,
        val crc32: Long,
    )

    private fun measureAttachmentStream(
        input: InputStream,
        buf: ByteArray,
        maxAttachmentBytes: Long,
    ): StoredEntryStats? {
        val crc = CRC32()
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxAttachmentBytes) {
                throw BackupArchiveLimitException(
                    "Backup archive entry exceeds size limit (${BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES})",
                    BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES,
                )
            }
            crc.update(buf, 0, n)
        }
        return if (total == 0L) null else StoredEntryStats(size = total, crc32 = crc.value)
    }

    private fun writeDeflatedAttachment(
        zip: ZipOutputStream,
        entryName: String,
        input: InputStream,
        buf: ByteArray,
        maxAttachmentBytes: Long,
        compressionLevel: Int,
    ) {
        val firstRead = input.read(buf)
        if (firstRead <= 0) return
        var written = firstRead.toLong()
        if (written > maxAttachmentBytes) {
            throw BackupArchiveLimitException(
                "Backup archive entry exceeds size limit (${BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES})",
                BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES,
            )
        }
        zip.setLevel(compressionLevel)
        try {
            zip.putNextEntry(ZipEntry(entryName))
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
        } finally {
            if (compressionLevel != Deflater.DEFAULT_COMPRESSION) {
                zip.setLevel(Deflater.DEFAULT_COMPRESSION)
            }
        }
    }

    /**
     * 流式打包 ZIP 备份：将 `backup.json` 以 DEFLATE 压缩，并将每个活跃引用的附件通过 8 KiB 缓冲写入 [output]。
     * 已压缩媒体/文档格式在 [reopenableAttachments] 为 true 时先流式计算 CRC-32 与长度后以 [ZipEntry.STORED] 写入，
     * 否则降级为单遍 [ZipEntry.DEFLATED] + [Deflater.NO_COMPRESSION]。
     */
    @JvmOverloads
    fun writeZip(
        bundle: ExportBundle,
        output: OutputStream,
        openAttachment: (String) -> InputStream?,
        maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
        reopenableAttachments: Boolean = true,
    ) {
        val buf = ByteArray(IO_BUFFER_SIZE)
        ZipOutputStream(output).use { zip ->
            zip.setLevel(Deflater.DEFAULT_COMPRESSION)
            val jsonBytes = bundle.toJson(pretty = true).toByteArray(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry(BACKUP_JSON_ENTRY))
            zip.write(jsonBytes)
            zip.closeEntry()

            val referenced = AttachmentRefs.referencedFileNames(bundle.snapshot, includeDeleted = false)
            for (fileName in referenced.sorted()) {
                if (!isSafeAttachmentFileName(fileName)) continue
                val entryName = "$ATTACHMENTS_PREFIX$fileName"
                if (isPrecompressedAttachment(fileName)) {
                    if (reopenableAttachments) {
                        val stats =
                            openAttachment(fileName)?.use { input ->
                                measureAttachmentStream(input, buf, maxAttachmentBytes)
                            } ?: continue
                        val stream = openAttachment(fileName) ?: continue
                        stream.use { input ->
                            val entry =
                                ZipEntry(entryName).apply {
                                    method = ZipEntry.STORED
                                    size = stats.size
                                    compressedSize = stats.size
                                    crc = stats.crc32
                                }
                            zip.putNextEntry(entry)
                            var written = 0L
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
                    } else {
                        val stream = openAttachment(fileName) ?: continue
                        stream.use { input ->
                            writeDeflatedAttachment(
                                zip = zip,
                                entryName = entryName,
                                input = input,
                                buf = buf,
                                maxAttachmentBytes = maxAttachmentBytes,
                                compressionLevel = Deflater.NO_COMPRESSION,
                            )
                        }
                    }
                } else {
                    val stream = openAttachment(fileName) ?: continue
                    stream.use { input ->
                        writeDeflatedAttachment(
                            zip = zip,
                            entryName = entryName,
                            input = input,
                            buf = buf,
                            maxAttachmentBytes = maxAttachmentBytes,
                            compressionLevel = Deflater.DEFAULT_COMPRESSION,
                        )
                    }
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
        val cache = HashMap<String, ByteArray?>()
        writeZip(
            bundle = bundle,
            output = baos,
            openAttachment = { fileName ->
                val bytes =
                    if (fileName in cache) {
                        cache[fileName]
                    } else {
                        readAttachment(fileName)
                            ?.takeIf { it.isNotEmpty() && it.size.toLong() <= maxAttachmentBytes }
                            .also { cache[fileName] = it }
                    }
                bytes?.let { ByteArrayInputStream(it) }
            },
            maxAttachmentBytes = maxAttachmentBytes,
            reopenableAttachments = true,
        )
        return baos.toByteArray()
    }

    /**
     * 通过 [ZipFile] 中央目录随机访问校验 ZIP 备份并解析 `backup.json`：
     * 校验 [MAX_ENTRIES]、[maxJsonBytes]、[maxAttachmentBytes] 与 [maxTotalBytes]，
     * 当附件条目元数据包含有效大小时不解压附件内容；若元数据缺失（`size < 0`）则回退为有界流计数。
     */
    fun inspectZip(
        file: File,
        maxJsonBytes: Int = DEFAULT_MAX_JSON_BYTES,
        maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): BackupArchiveSummary =
        ZipFile(file).use { zip ->
            inspectZipFile(
                zip = zip,
                maxJsonBytes = maxJsonBytes,
                maxAttachmentBytes = maxAttachmentBytes,
                maxTotalBytes = maxTotalBytes,
            )
        }

    /**
     * 单次打开 [ZipFile] 同时完成 `backup.json` 存在性检测与预览校验：
     * 若文件不是有效 ZIP 或根目录不含 `backup.json`，返回 null；否则执行完整校验（超限或格式错误照常抛出异常）。
     */
    fun inspectZipOrNull(
        file: File,
        maxJsonBytes: Int = DEFAULT_MAX_JSON_BYTES,
        maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): BackupArchiveSummary? {
        if (!file.isFile) return null
        val zip =
            try {
                ZipFile(file)
            } catch (_: IOException) {
                return null
            }
        return zip.use { archive ->
            val backupEntry = archive.getEntry(BACKUP_JSON_ENTRY)
            if (backupEntry == null || backupEntry.isDirectory) {
                return@use null
            }
            inspectZipFile(
                zip = archive,
                maxJsonBytes = maxJsonBytes,
                maxAttachmentBytes = maxAttachmentBytes,
                maxTotalBytes = maxTotalBytes,
            )
        }
    }

    private fun inspectZipFile(
        zip: ZipFile,
        maxJsonBytes: Int,
        maxAttachmentBytes: Long,
        maxTotalBytes: Long,
    ): BackupArchiveSummary {
        if (zip.size() > MAX_ENTRIES) {
            throw BackupArchiveLimitException(
                "Backup archive exceeds maximum entry count ($MAX_ENTRIES)",
                BackupArchiveLimitException.LimitKind.ENTRIES,
            )
        }
        var jsonText: String? = null
        val presentAttachments = LinkedHashSet<String>()
        var totalBytes = 0L
        var entryCount = 0
        var discardBuf: ByteArray? = null

        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            entryCount++
            if (entryCount > MAX_ENTRIES) {
                throw BackupArchiveLimitException(
                    "Backup archive exceeds maximum entry count ($MAX_ENTRIES)",
                    BackupArchiveLimitException.LimitKind.ENTRIES,
                )
            }
            val name = entry.name
            val remainingTotal = maxTotalBytes - totalBytes
            when {
                !entry.isDirectory && name == BACKUP_JSON_ENTRY -> {
                    val declaredSize = entry.size
                    if (declaredSize >= 0L) {
                        checkEntryBudget(
                            entrySize = declaredSize,
                            maxEntryBytes = maxJsonBytes.toLong(),
                            remainingTotalBytes = remainingTotal,
                            entryLimitKind = BackupArchiveLimitException.LimitKind.JSON_BYTES,
                        )
                    }
                    val bytes =
                        zip.getInputStream(entry).use { stream ->
                            readBounded(
                                stream = stream,
                                maxEntryBytes = maxJsonBytes.toLong(),
                                remainingTotalBytes = remainingTotal,
                                entryLimitKind = BackupArchiveLimitException.LimitKind.JSON_BYTES,
                            )
                        }
                    totalBytes += bytes.size.toLong()
                    jsonText = bytes.toString(Charsets.UTF_8)
                }

                !entry.isDirectory && name.startsWith(ATTACHMENTS_PREFIX) -> {
                    val fileName = name.removePrefix(ATTACHMENTS_PREFIX)
                    if (isSafeAttachmentFileName(fileName)) {
                        val declaredSize = entry.size
                        val entryBytes =
                            if (declaredSize >= 0L) {
                                checkEntryBudget(
                                    entrySize = declaredSize,
                                    maxEntryBytes = maxAttachmentBytes,
                                    remainingTotalBytes = remainingTotal,
                                    entryLimitKind = BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES,
                                )
                                declaredSize
                            } else {
                                val buf = discardBuf ?: ByteArray(IO_BUFFER_SIZE).also { discardBuf = it }
                                zip.getInputStream(entry).use { stream ->
                                    countBounded(
                                        stream = stream,
                                        buf = buf,
                                        maxEntryBytes = maxAttachmentBytes,
                                        remainingTotalBytes = remainingTotal,
                                        entryLimitKind = BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES,
                                    )
                                }
                            }
                        totalBytes += entryBytes
                        if (entryBytes > 0L) {
                            presentAttachments.add(fileName)
                        }
                    } else {
                        totalBytes +=
                            accountOtherEntry(zip, entry, remainingTotal) {
                                discardBuf ?: ByteArray(IO_BUFFER_SIZE).also { discardBuf = it }
                            }
                    }
                }

                else -> {
                    totalBytes +=
                        accountOtherEntry(zip, entry, remainingTotal) {
                            discardBuf ?: ByteArray(IO_BUFFER_SIZE).also { discardBuf = it }
                        }
                }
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

    private fun checkEntryBudget(
        entrySize: Long,
        maxEntryBytes: Long,
        remainingTotalBytes: Long,
        entryLimitKind: BackupArchiveLimitException.LimitKind,
    ) {
        val cappedByTotal = remainingTotalBytes < maxEntryBytes
        val limit = minOf(maxEntryBytes, remainingTotalBytes).coerceAtLeast(0L)
        if (entrySize > limit) {
            val kind = if (cappedByTotal) BackupArchiveLimitException.LimitKind.TOTAL_BYTES else entryLimitKind
            throw BackupArchiveLimitException("Backup archive entry exceeds size limit ($kind)", kind)
        }
    }

    private fun accountOtherEntry(
        zip: ZipFile,
        entry: ZipEntry,
        remainingTotalBytes: Long,
        getBuf: () -> ByteArray,
    ): Long {
        val declaredSize = entry.size
        if (declaredSize >= 0L) {
            if (declaredSize > remainingTotalBytes.coerceAtLeast(0L)) {
                throw BackupArchiveLimitException(
                    "Backup archive exceeds total size limit (${BackupArchiveLimitException.LimitKind.TOTAL_BYTES})",
                    BackupArchiveLimitException.LimitKind.TOTAL_BYTES,
                )
            }
            return declaredSize
        }
        return zip.getInputStream(entry).use { stream ->
            drainBounded(stream, remainingTotalBytes, getBuf())
        }
    }

    fun inspectZip(
        input: InputStream,
        maxJsonBytes: Int = DEFAULT_MAX_JSON_BYTES,
        maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): BackupArchiveSummary {
        val presentAttachments = LinkedHashSet<String>()
        val parsed =
            parseZip(
                input = input,
                maxJsonBytes = maxJsonBytes,
                maxTotalBytes = maxTotalBytes,
            ) { zip, fileName, discardBuf, remainingTotalBytes ->
                val entryBytes =
                    countBounded(
                        stream = zip,
                        buf = discardBuf,
                        maxEntryBytes = maxAttachmentBytes,
                        remainingTotalBytes = remainingTotalBytes,
                        entryLimitKind = BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES,
                    )
                if (entryBytes > 0L) {
                    presentAttachments.add(fileName)
                }
                entryBytes
            }
        val filteredNames =
            presentAttachments.filterTo(LinkedHashSet()) { fileName ->
                isSafeAttachmentFileName(fileName) && fileName in parsed.referenced
            }
        return BackupArchiveSummary(bundle = parsed.bundle, attachmentNames = filteredNames)
    }

    /**
     * 按需通过 [ZipFile] 直接定位并流式提取 [targetNames] 指定的附件条目，逐个回调 [onEntry]。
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
        var failed = 0
        var totalBytes = 0L

        ZipFile(file).use { zip ->
            if (zip.size() > MAX_ENTRIES) {
                throw BackupArchiveLimitException(
                    "Backup archive exceeds maximum entry count ($MAX_ENTRIES)",
                    BackupArchiveLimitException.LimitKind.ENTRIES,
                )
            }
            for (fileName in wanted) {
                val entry = zip.getEntry("$ATTACHMENTS_PREFIX$fileName")
                if (entry == null || entry.isDirectory) {
                    failed++
                    continue
                }
                val remainingTotal = maxTotalBytes - totalBytes
                val declaredSize = entry.size
                if (declaredSize >= 0L) {
                    val cappedByTotal = remainingTotal < maxAttachmentBytes
                    val limit = minOf(maxAttachmentBytes, remainingTotal).coerceAtLeast(0L)
                    if (declaredSize > limit) {
                        if (cappedByTotal) {
                            throw BackupArchiveLimitException(
                                "Backup archive exceeds total size limit (${BackupArchiveLimitException.LimitKind.TOTAL_BYTES})",
                                BackupArchiveLimitException.LimitKind.TOTAL_BYTES,
                            )
                        }
                        failed++
                        continue
                    }
                }
                zip.getInputStream(entry).use { rawStream ->
                    val entryStream =
                        NonClosingBoundedInputStream(
                            delegate = rawStream,
                            maxEntryBytes = maxAttachmentBytes,
                            remainingTotalBytes = remainingTotal,
                        )
                    var hitTotalLimit = false
                    val ok =
                        try {
                            onEntry(fileName, entryStream)
                        } catch (e: BackupArchiveLimitException) {
                            if (e.limitKind == BackupArchiveLimitException.LimitKind.TOTAL_BYTES) {
                                hitTotalLimit = true
                            }
                            false
                        }
                    totalBytes += entryStream.bytesRead
                    if (!ok) {
                        failed++
                    }
                    if (hitTotalLimit || entryStream.limitExceeded == BackupArchiveLimitException.LimitKind.TOTAL_BYTES) {
                        throw BackupArchiveLimitException(
                            "Backup archive exceeds total size limit (${BackupArchiveLimitException.LimitKind.TOTAL_BYTES})",
                            BackupArchiveLimitException.LimitKind.TOTAL_BYTES,
                        )
                    }
                }
            }
        }
        return failed
    }

    fun readZip(
        input: InputStream,
        maxJsonBytes: Int = DEFAULT_MAX_JSON_BYTES,
        maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): BackupArchiveContent {
        val rawAttachments = LinkedHashMap<String, ByteArray>()
        val parsed =
            parseZip(
                input = input,
                maxJsonBytes = maxJsonBytes,
                maxTotalBytes = maxTotalBytes,
            ) { zip, fileName, _, remainingTotalBytes ->
                val bytes =
                    readBounded(
                        stream = zip,
                        maxEntryBytes = maxAttachmentBytes,
                        remainingTotalBytes = remainingTotalBytes,
                        entryLimitKind = BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES,
                    )
                if (bytes.isNotEmpty()) {
                    rawAttachments[fileName] = bytes
                }
                bytes.size.toLong()
            }
        val filteredAttachments =
            rawAttachments.filterKeys { fileName ->
                isSafeAttachmentFileName(fileName) && fileName in parsed.referenced
            }
        return BackupArchiveContent(bundle = parsed.bundle, attachments = filteredAttachments)
    }

    private data class ParsedZip(
        val bundle: ExportBundle,
        val referenced: Set<String>,
    )

    private fun parseZip(
        input: InputStream,
        maxJsonBytes: Int,
        maxTotalBytes: Long,
        onSafeAttachment: (
            zip: ZipInputStream,
            fileName: String,
            discardBuf: ByteArray,
            remainingTotalBytes: Long,
        ) -> Long,
    ): ParsedZip {
        var jsonText: String? = null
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
                            totalBytes += onSafeAttachment(zip, fileName, discardBuf, maxTotalBytes - totalBytes)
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
        return ParsedZip(bundle = bundle, referenced = referenced)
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
        var limitExceeded: BackupArchiveLimitException.LimitKind? = null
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
                limitExceeded = kind
                throw BackupArchiveLimitException("Backup archive entry exceeds size limit ($kind)", kind)
            }
        }
    }
}
