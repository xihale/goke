package app.goke.core.sync

import app.goke.core.export.ExportBundle
import app.goke.core.model.AttachmentRefs
import app.goke.core.model.MAX_ATTACHMENT_BYTES
import app.goke.core.model.Record
import app.goke.core.model.Snapshot
import app.goke.core.model.isSafeAttachmentFileName
import app.goke.core.net.HttpUrlConnectionHelpers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.spec.SecretKeySpec

data class WebDavConfig(
    val serverUrl: String,
    val username: String,
    val password: String,
    val remotePath: String = DEFAULT_REMOTE_PATH,
    val passphrase: String? = null,
    val allowInsecureHttp: Boolean = false,
    val remoteBackupKeep: Int = DEFAULT_BACKUP_KEEP,
) {
    companion object {
        const val DEFAULT_REMOTE_PATH = "/goke-sync"
        const val DEFAULT_BACKUP_KEEP = 5
    }
}

enum class WebDavErrorCode {
    INVALID_URL,
    INSECURE_HTTP_NOT_ALLOWED,
    AUTH_FAILED,
    FORBIDDEN,
    NOT_FOUND,
    CONFLICT_PRECONDITION_FAILED,
    RATE_LIMITED,
    SERVER_ERROR,
    NETWORK_ERROR,
    CRYPTO_ERROR,
}

class WebDavException(
    val code: WebDavErrorCode,
    message: String,
    val statusCode: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

data class WebDavHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val maxResponseBytes: Int? = null,
)

data class WebDavHttpResponse(
    val statusCode: Int,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0),
) {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
}

interface WebDavTransport {
    fun execute(request: WebDavHttpRequest): WebDavHttpResponse

    fun executeUpload(
        request: WebDavHttpRequest,
        contentLength: Long? = null,
        writeBody: (OutputStream) -> Unit,
    ): WebDavHttpResponse {
        val buffer =
            if (contentLength != null && contentLength in 0..Int.MAX_VALUE) {
                ByteArrayOutputStream(contentLength.toInt())
            } else {
                ByteArrayOutputStream()
            }
        writeBody(buffer)
        return execute(request.copy(body = buffer.toByteArray()))
    }

    fun <T> executeDownload(
        request: WebDavHttpRequest,
        onResponse: (statusCode: Int, headers: Map<String, String>, body: InputStream) -> T,
    ): T {
        val resp = execute(request)
        return resp.body.inputStream().use { stream ->
            onResponse(resp.statusCode, resp.headers, stream)
        }
    }
}

data class RemoteBackupInfo(
    val fileName: String,
    val url: String,
    val timestampMillis: Long? = null,
    val sizeBytes: Long? = null,
)

data class WebDavSyncOutcome(
    val mergeResult: MergeResult,
    val etag: String?,
    val syncedAt: Long,
    val remoteBackupCreated: Boolean,
)

data class AttachmentSyncSummary(
    val uploaded: Int = 0,
    val downloaded: Int = 0,
    val deletedRemote: Int = 0,
    val failedTransfers: Int = 0,
    val lastError: Throwable? = null,
    val missingRemote: Set<String> = emptySet(),
)

data class LocalAttachmentInput(
    val sizeBytes: Long,
    val openStream: () -> InputStream?,
)

/**
 * Standard `HttpURLConnection` WebDAV transport (supports `PROPFIND`, `MKCOL`, `GET`, `PUT`, `DELETE`).
 */
class HttpUrlConnectionWebDavTransport
    @JvmOverloads
    constructor(
        private val connectTimeoutMs: Int = 15_000,
        private val readTimeoutMs: Int = 30_000,
        private val maxResponseBytes: Int = DEFAULT_MAX_RESPONSE_BYTES,
    ) : WebDavTransport {
        init {
            require(maxResponseBytes > 0) { "maxResponseBytes must be positive" }
        }

        override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
            val body = request.body
            val writeRequestBody: ((HttpURLConnection) -> Unit)? =
                if (body != null) {
                    { conn ->
                        conn.doOutput = true
                        conn.setFixedLengthStreamingMode(body.size)
                        conn.outputStream.use { it.write(body) }
                    }
                } else {
                    null
                }
            return executeStream(request = request, writeRequestBody = writeRequestBody) { code, headers, stream ->
                WebDavHttpResponse(code, headers, stream.readBytes())
            }
        }

        override fun executeUpload(
            request: WebDavHttpRequest,
            contentLength: Long?,
            writeBody: (OutputStream) -> Unit,
        ): WebDavHttpResponse =
            executeStream(
                request = request,
                writeRequestBody = { conn ->
                    conn.doOutput = true
                    if (contentLength != null && contentLength >= 0L) {
                        conn.setFixedLengthStreamingMode(contentLength)
                    } else {
                        conn.setChunkedStreamingMode(0)
                    }
                    conn.outputStream.use { writeBody(it) }
                },
            ) { code, headers, stream ->
                WebDavHttpResponse(code, headers, stream.readBytes())
            }

        override fun <T> executeDownload(
            request: WebDavHttpRequest,
            onResponse: (statusCode: Int, headers: Map<String, String>, body: InputStream) -> T,
        ): T = executeStream(request = request, onResponse = onResponse)

        private fun <T> executeStream(
            request: WebDavHttpRequest,
            writeRequestBody: ((HttpURLConnection) -> Unit)? = null,
            onResponse: (statusCode: Int, headers: Map<String, String>, body: InputStream) -> T,
        ): T {
            val conn =
                try {
                    URI.create(request.url).toURL().openConnection() as HttpURLConnection
                } catch (e: Exception) {
                    throw WebDavException(WebDavErrorCode.INVALID_URL, "Invalid WebDAV URL", cause = e)
                }
            var shouldDisconnect = true
            var openedRawStream: InputStream? = null
            try {
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                conn.instanceFollowRedirects = false
                setRequestMethod(conn, request.method)
                for ((k, v) in request.headers) {
                    conn.setRequestProperty(k, v)
                }
                writeRequestBody?.invoke(conn)
                val code = conn.responseCode
                val effectiveMaxBytes = request.maxResponseBytes ?: maxResponseBytes
                val contentLength = conn.contentLengthLong
                if (contentLength > effectiveMaxBytes.toLong()) {
                    throw WebDavException(
                        WebDavErrorCode.NETWORK_ERROR,
                        "WebDAV response exceeds maximum allowed size ($effectiveMaxBytes bytes)",
                        statusCode = code,
                    )
                }
                val respHeaders = LinkedHashMap<String, String>()
                for ((k, v) in conn.headerFields) {
                    if (k != null && !v.isNullOrEmpty()) {
                        respHeaders[k] = v.first()
                    }
                }
                val rawStream = if (code in 200..299) conn.inputStream else conn.errorStream
                openedRawStream = rawStream
                val result =
                    if (rawStream != null) {
                        val bounded = BoundedInputStream(rawStream, effectiveMaxBytes, code)
                        val value = onResponse(code, respHeaders, bounded)
                        when {
                            bounded.eofReached -> {
                                if (!bounded.isClosed) {
                                    try {
                                        rawStream.close()
                                    } catch (_: IOException) {
                                        conn.disconnect()
                                    }
                                }
                            }

                            bounded.isClosed -> {
                                conn.disconnect()
                            }

                            else -> {
                                HttpUrlConnectionHelpers.drainAndClose(conn, rawStream)
                            }
                        }
                        openedRawStream = null
                        value
                    } else {
                        val value = onResponse(code, respHeaders, ByteArray(0).inputStream())
                        HttpUrlConnectionHelpers.drainAndClose(conn, code)
                        value
                    }
                shouldDisconnect = false
                return result
            } catch (e: WebDavException) {
                throw e
            } catch (e: IOException) {
                throw WebDavException(WebDavErrorCode.NETWORK_ERROR, e.message ?: "Network error", cause = e)
            } finally {
                if (shouldDisconnect) {
                    runCatching { openedRawStream?.close() }
                    conn.disconnect()
                }
            }
        }

        private class BoundedInputStream(
            input: InputStream,
            private val maxBytes: Int,
            private val statusCode: Int,
        ) : FilterInputStream(input) {
            private var totalRead = 0L
            var eofReached: Boolean = false
                private set
            var isClosed: Boolean = false
                private set

            override fun read(): Int {
                val b = `in`.read()
                if (b < 0) {
                    eofReached = true
                } else {
                    totalRead++
                    checkLimit()
                }
                return b
            }

            override fun read(
                b: ByteArray,
                off: Int,
                len: Int,
            ): Int {
                val n = `in`.read(b, off, len)
                if (n < 0) {
                    eofReached = true
                } else if (n > 0) {
                    totalRead += n
                    checkLimit()
                }
                return n
            }

            override fun close() {
                isClosed = true
                super.close()
            }

            private fun checkLimit() {
                if (totalRead > maxBytes.toLong()) {
                    throw WebDavException(
                        WebDavErrorCode.NETWORK_ERROR,
                        "WebDAV response exceeds maximum allowed size ($maxBytes bytes)",
                        statusCode = statusCode,
                    )
                }
            }
        }

        private fun setRequestMethod(
            conn: HttpURLConnection,
            method: String,
        ) {
            try {
                conn.requestMethod = method
            } catch (_: java.net.ProtocolException) {
                // HttpURLConnection rejects non-standard WebDAV verbs like PROPFIND / MKCOL; set via reflection.
                var cls: Class<*>? = conn.javaClass
                var set = false
                while (cls != null && !set) {
                    try {
                        val field = cls.getDeclaredField("method")
                        field.isAccessible = true
                        field.set(conn, method)
                        set = true
                    } catch (_: NoSuchFieldException) {
                        cls = cls.superclass
                    }
                }
                if (!set) {
                    conn.setRequestProperty("X-HTTP-Method-Override", method)
                }
            }
        }

        companion object {
            const val DEFAULT_MAX_RESPONSE_BYTES: Int = 16 * 1024 * 1024
            const val ATTACHMENT_MAX_RESPONSE_BYTES: Int = 32 * 1024 * 1024
        }
    }

/**
 * Stateless WebDAV snapshot sync client supporting:
 * - HTTPS enforcement (with explicit opt-in for local LAN HTTP)
 * - Connection & write-access probe (`testConnection`)
 * - Fetch-merge-put with `ETag` / `If-Match` and HTTP 412 retry loop
 * - Rolling remote backup snapshots under `<folder>/backups/`
 */
class WebDavClient(
    private val transport: WebDavTransport = HttpUrlConnectionWebDavTransport(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun resolveFolderUrl(config: WebDavConfig): String {
        val rawBase = config.serverUrl.trim().trimEnd('/')
        val uri =
            try {
                URI(rawBase)
            } catch (e: Exception) {
                throw WebDavException(WebDavErrorCode.INVALID_URL, "Invalid server URL", cause = e)
            }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") {
            throw WebDavException(WebDavErrorCode.INVALID_URL, "Server URL must use https:// or http://")
        }
        if (scheme == "http" && !config.allowInsecureHttp) {
            throw WebDavException(
                WebDavErrorCode.INSECURE_HTTP_NOT_ALLOWED,
                "HTTPS is required by default; enable local HTTP opt-in to use http://",
            )
        }
        if (uri.host.isNullOrBlank()) {
            throw WebDavException(WebDavErrorCode.INVALID_URL, "Server URL is missing host")
        }
        val cleanPath = config.remotePath.trim().trim('/')
        return if (cleanPath.isEmpty()) {
            "$rawBase/"
        } else {
            "$rawBase/$cleanPath/"
        }
    }

    fun testConnection(config: WebDavConfig) {
        val folderUrl = resolveFolderUrl(config)
        ensureCollection(config, folderUrl)
        val probeUrl = "${folderUrl}$PROBE_FILE_NAME"
        val putResp =
            transport.execute(
                WebDavHttpRequest(
                    method = "PUT",
                    url = probeUrl,
                    headers = authHeaders(config) + ("Content-Type" to "text/plain; charset=utf-8"),
                    body = "goke-probe".toByteArray(Charsets.UTF_8),
                ),
            )
        checkWriteStatus(putResp)
        // Best-effort cleanup of probe file
        runCatching {
            transport.execute(
                WebDavHttpRequest(
                    method = "DELETE",
                    url = probeUrl,
                    headers = authHeaders(config),
                ),
            )
        }
    }

    fun sync(
        config: WebDavConfig,
        localProvider: () -> Pair<Snapshot, List<Record>>,
        onApplyRemote: (MergeResult) -> Unit,
        shouldWriteRemoteBackup: Boolean = false,
        maxConflictRetries: Int = MAX_CONFLICT_RETRIES,
        lastEtag: String? = null,
        onUploadedPayload: ((ByteArray, Long) -> Unit)? = null,
        optimisticPutEtag: String? = null,
    ): WebDavSyncOutcome {
        val folderUrl = resolveFolderUrl(config)
        val normalizedLastEtag = lastEtag?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedOptimisticPutEtag = optimisticPutEtag?.trim()?.takeIf { it.isNotEmpty() }
        val syncFileUrl = "${folderUrl}$SYNC_FILE_NAME"
        var collectionEnsured = false
        var sessionWriteKey: SyncDerivedKey? = null

        fun encodeForPut(bundle: ExportBundle): ByteArray {
            val passphrase = config.passphrase?.takeIf { it.isNotEmpty() } ?: return SyncCrypto.encodeBundle(bundle, passphrase = null)
            val key = sessionWriteKey ?: SyncCrypto.deriveBatchKey(passphrase).also { sessionWriteKey = it }
            return SyncCrypto.encodeBundle(bundle, key)
        }

        if (normalizedOptimisticPutEtag != null) {
            val (localSnapshot, localPurged) = localProvider()
            val optimisticMerge =
                if (localPurged.isEmpty()) {
                    MergeResult(
                        mergedSnapshot = localSnapshot,
                        toApplyLocally = emptyList(),
                        pulledCount = 0,
                        pushedCount = localSnapshot.allRecords().size,
                        conflictCount = 0,
                        remoteNeedsUpdate = true,
                    )
                } else {
                    SnapshotMerger.merge(localSnapshot, null, localPurged)
                }
            val now = clock()
            val outBundle = ExportBundle(exportedAt = now, snapshot = optimisticMerge.mergedSnapshot)
            val encodedPayload = encodeForPut(outBundle)
            val putHeaders = LinkedHashMap<String, String>(authHeaders(config))
            putHeaders["Content-Type"] = "application/json; charset=utf-8"
            putHeaders["If-Match"] = normalizedOptimisticPutEtag

            val putResp =
                transport.execute(
                    WebDavHttpRequest(
                        method = "PUT",
                        url = syncFileUrl,
                        headers = putHeaders,
                        body = encodedPayload,
                    ),
                )

            if (putResp.statusCode in 200..299) {
                onUploadedPayload?.invoke(encodedPayload, now)
                val backupCreated =
                    if (shouldWriteRemoteBackup && config.remoteBackupKeep > 0) {
                        runCatching {
                            writeRollingBackup(config, folderUrl, encodedPayload, now)
                            true
                        }.getOrDefault(false)
                    } else {
                        false
                    }
                return WebDavSyncOutcome(
                    mergeResult = optimisticMerge,
                    etag = putResp.header("ETag")?.trim()?.takeIf { it.isNotEmpty() },
                    syncedAt = now,
                    remoteBackupCreated = backupCreated,
                )
            }

            if (putResp.statusCode != 412 && putResp.statusCode != 404 && putResp.statusCode != 409) {
                checkWriteStatus(putResp)
            }

            ensureCollection(config, folderUrl)
            collectionEnsured = true
        } else if (normalizedLastEtag == null) {
            ensureCollection(config, folderUrl)
            collectionEnsured = true
        }

        var attempt = 0
        while (true) {
            attempt++
            val sendIfNoneMatch = attempt == 1 && normalizedOptimisticPutEtag == null && normalizedLastEtag != null
            val getHeaders =
                if (sendIfNoneMatch) {
                    authHeaders(config) + ("If-None-Match" to normalizedLastEtag)
                } else {
                    authHeaders(config)
                }
            val getResp =
                transport.execute(
                    WebDavHttpRequest(
                        method = "GET",
                        url = syncFileUrl,
                        headers = getHeaders,
                    ),
                )
            val remoteBundle: ExportBundle?
            val remoteEtag: String?
            when (getResp.statusCode) {
                304 -> {
                    if (!sendIfNoneMatch) {
                        throw mapErrorStatus(getResp.statusCode)
                    }
                    val (localSnapshot, _) = localProvider()
                    val now = clock()
                    val responseEtag = getResp.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                    return WebDavSyncOutcome(
                        mergeResult =
                            MergeResult(
                                mergedSnapshot = localSnapshot,
                                toApplyLocally = emptyList(),
                                pulledCount = 0,
                                pushedCount = 0,
                                conflictCount = 0,
                                remoteNeedsUpdate = false,
                            ),
                        etag = responseEtag ?: normalizedLastEtag,
                        syncedAt = now,
                        remoteBackupCreated = false,
                    )
                }

                200 -> {
                    remoteBundle =
                        try {
                            SyncCrypto.decodeBundle(getResp.body, config.passphrase)
                        } catch (e: SyncCryptoException) {
                            throw WebDavException(WebDavErrorCode.CRYPTO_ERROR, e.message ?: "Crypto error", cause = e)
                        }
                    remoteEtag = getResp.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                }

                404 -> {
                    if (!collectionEnsured) {
                        ensureCollection(config, folderUrl)
                        collectionEnsured = true
                    }
                    remoteBundle = null
                    remoteEtag = null
                }

                else -> {
                    throw mapErrorStatus(getResp.statusCode)
                }
            }

            val (localSnapshot, localPurged) = localProvider()
            val mergeResult = SnapshotMerger.merge(localSnapshot, remoteBundle?.snapshot, localPurged)
            val now = clock()

            if (!mergeResult.remoteNeedsUpdate) {
                if (mergeResult.toApplyLocally.isNotEmpty() || mergeResult.discardPristineLocal) {
                    onApplyRemote(mergeResult)
                }
                return WebDavSyncOutcome(
                    mergeResult = mergeResult,
                    etag = remoteEtag,
                    syncedAt = now,
                    remoteBackupCreated = false,
                )
            }

            val outBundle = ExportBundle(exportedAt = now, snapshot = mergeResult.mergedSnapshot)
            val encodedPayload = encodeForPut(outBundle)
            val putHeaders = LinkedHashMap<String, String>(authHeaders(config))
            putHeaders["Content-Type"] = "application/json; charset=utf-8"
            if (!remoteEtag.isNullOrBlank()) {
                putHeaders["If-Match"] = remoteEtag
            } else if (remoteBundle == null) {
                putHeaders["If-None-Match"] = "*"
            }

            val putResp =
                transport.execute(
                    WebDavHttpRequest(
                        method = "PUT",
                        url = syncFileUrl,
                        headers = putHeaders,
                        body = encodedPayload,
                    ),
                )

            if (putResp.statusCode == 412 || putResp.statusCode == 409) {
                if (attempt <= maxConflictRetries) {
                    continue
                }
                throw WebDavException(
                    WebDavErrorCode.CONFLICT_PRECONDITION_FAILED,
                    "Concurrent remote modification conflict after $maxConflictRetries retries",
                    statusCode = putResp.statusCode,
                )
            }
            checkWriteStatus(putResp)

            if (mergeResult.toApplyLocally.isNotEmpty() || mergeResult.discardPristineLocal) {
                onApplyRemote(mergeResult)
            }

            onUploadedPayload?.invoke(encodedPayload, now)

            val backupCreated =
                if (shouldWriteRemoteBackup && config.remoteBackupKeep > 0) {
                    runCatching {
                        writeRollingBackup(config, folderUrl, encodedPayload, now)
                        true
                    }.getOrDefault(false)
                } else {
                    false
                }

            return WebDavSyncOutcome(
                mergeResult = mergeResult,
                etag = putResp.header("ETag")?.trim()?.takeIf { it.isNotEmpty() },
                syncedAt = now,
                remoteBackupCreated = backupCreated,
            )
        }
    }

    fun listRemoteBackups(config: WebDavConfig): List<RemoteBackupInfo> {
        val folderUrl = resolveFolderUrl(config)
        val backupsUrl = "${folderUrl}$BACKUPS_DIR_NAME/"
        val resp =
            transport.execute(
                WebDavHttpRequest(
                    method = "PROPFIND",
                    url = backupsUrl,
                    headers = authHeaders(config) + ("Depth" to "1"),
                ),
            )
        if (resp.statusCode == 404) return emptyList()
        if (resp.statusCode !in 200..299) throw mapErrorStatus(resp.statusCode)
        val xml = resp.body.toString(Charsets.UTF_8)
        val sizeByName = mutableMapOf<String, Long>()
        RESPONSE_BLOCK_REGEX.findAll(xml).forEach { blockMatch ->
            val block = blockMatch.value
            val name =
                HREF_REGEX
                    .find(block)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.let { href -> BACKUP_NAME_REGEX.find(href)?.value }
                    ?: BACKUP_NAME_REGEX.find(block)?.value
                    ?: return@forEach
            val size =
                CONTENT_LENGTH_REGEX
                    .find(block)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.toLongOrNull()
                    ?.takeIf { it >= 0L }
            if (size != null && name !in sizeByName) {
                sizeByName[name] = size
            }
        }
        val matches =
            BACKUP_NAME_REGEX
                .findAll(xml)
                .map { it.value }
                .distinct()
                .sortedDescending()
                .toList()
        return matches.map { name ->
            RemoteBackupInfo(
                fileName = name,
                url = "$backupsUrl$name",
                timestampMillis = parseBackupTimestampMillis(name),
                sizeBytes = sizeByName[name],
            )
        }
    }

    fun fetchRemoteBackup(
        config: WebDavConfig,
        fileName: String,
    ): ExportBundle {
        require(BACKUP_NAME_REGEX.matches(fileName)) { "Invalid backup file name" }
        val folderUrl = resolveFolderUrl(config)
        val url = "${folderUrl}$BACKUPS_DIR_NAME/$fileName"
        val resp =
            transport.execute(
                WebDavHttpRequest(
                    method = "GET",
                    url = url,
                    headers = authHeaders(config),
                ),
            )
        if (resp.statusCode != 200) throw mapErrorStatus(resp.statusCode)
        return try {
            SyncCrypto.decodeBundle(resp.body, config.passphrase)
        } catch (e: SyncCryptoException) {
            throw WebDavException(WebDavErrorCode.CRYPTO_ERROR, e.message ?: "Crypto error", cause = e)
        }
    }

    fun pushSnapshotDirect(
        config: WebDavConfig,
        snapshot: Snapshot,
    ): String? {
        val folderUrl = resolveFolderUrl(config)
        ensureCollection(config, folderUrl)
        val syncFileUrl = "${folderUrl}$SYNC_FILE_NAME"
        val now = clock()
        val payload = SyncCrypto.encodeBundle(ExportBundle(exportedAt = now, snapshot = snapshot), config.passphrase)
        val resp =
            transport.execute(
                WebDavHttpRequest(
                    method = "PUT",
                    url = syncFileUrl,
                    headers = authHeaders(config) + ("Content-Type" to "application/json; charset=utf-8"),
                    body = payload,
                ),
            )
        checkWriteStatus(resp)
        return resp.header("ETag")
    }

    fun listRemoteAttachments(config: WebDavConfig): Set<String> {
        val folderUrl = resolveFolderUrl(config)
        val attachmentsUrl = "${folderUrl}$ATTACHMENTS_DIR_NAME/"
        val resp =
            transport.execute(
                WebDavHttpRequest(
                    method = "PROPFIND",
                    url = attachmentsUrl,
                    headers = authHeaders(config) + ("Depth" to "1"),
                ),
            )
        if (resp.statusCode == 404) return emptySet()
        if (resp.statusCode !in 200..299) throw mapErrorStatus(resp.statusCode)
        val xml = resp.body.toString(Charsets.UTF_8)
        return extractRemoteAttachmentNames(xml)
    }

    fun downloadAttachment(
        config: WebDavConfig,
        fileName: String,
    ): ByteArray? {
        var result: ByteArray? = null
        val downloaded =
            downloadAttachment(config, fileName, keyCache = null) { write ->
                val out = ByteArrayOutputStream()
                write(out)
                result = out.toByteArray()
                true
            }
        return if (downloaded == true) result else null
    }

    /**
     * Streams and decrypts a remote attachment directly into [writeStream] (typically backed by a
     * temporary file that is renamed atomically only after [writeStream]'s callback completes without
     * throwing, guaranteeing AES-GCM tag verification before commit).
     *
     * @return `null` if the remote blob was not found (HTTP 404), `true` if downloaded and committed,
     * or `false` if [writeStream] declined the payload (e.g. empty or local I/O rejection).
     */
    fun downloadAttachment(
        config: WebDavConfig,
        fileName: String,
        writeStream: ((OutputStream) -> Unit) -> Boolean,
    ): Boolean? = downloadAttachment(config, fileName, keyCache = null, writeStream = writeStream)

    private fun downloadAttachment(
        config: WebDavConfig,
        fileName: String,
        keyCache: ConcurrentHashMap<Pair<String, Int>, SecretKeySpec>?,
        writeStream: ((OutputStream) -> Unit) -> Boolean,
    ): Boolean? {
        require(isSafeAttachmentFileName(fileName)) { "Unsafe attachment file name: $fileName" }
        val passphrase =
            config.passphrase?.takeIf { it.isNotEmpty() }
                ?: throw WebDavException(
                    WebDavErrorCode.CRYPTO_ERROR,
                    "Passphrase is required to download encrypted attachments",
                )
        val folderUrl = resolveFolderUrl(config)
        val encodedName = encodePathSegment("$fileName$ATTACHMENT_BLOB_SUFFIX")
        val url = "${folderUrl}$ATTACHMENTS_DIR_NAME/$encodedName"
        return transport.executeDownload(
            WebDavHttpRequest(
                method = "GET",
                url = url,
                headers = authHeaders(config),
                maxResponseBytes = HttpUrlConnectionWebDavTransport.ATTACHMENT_MAX_RESPONSE_BYTES,
            ),
        ) { statusCode, _, stream ->
            if (statusCode == 404) return@executeDownload null
            if (statusCode != 200) throw mapErrorStatus(statusCode)
            try {
                writeStream { out ->
                    SyncCrypto.decodeAttachmentBlobToStream(stream, passphrase, out, keyCache)
                }
            } catch (e: SyncCryptoException) {
                throw WebDavException(WebDavErrorCode.CRYPTO_ERROR, e.message ?: "Crypto error", cause = e)
            }
        }
    }

    fun deleteRemoteAttachment(
        config: WebDavConfig,
        fileName: String,
    ) {
        require(isSafeAttachmentFileName(fileName)) { "Unsafe attachment file name: $fileName" }
        val folderUrl = resolveFolderUrl(config)
        val encodedName = encodePathSegment("$fileName$ATTACHMENT_BLOB_SUFFIX")
        val url = "${folderUrl}$ATTACHMENTS_DIR_NAME/$encodedName"
        val resp =
            transport.execute(
                WebDavHttpRequest(
                    method = "DELETE",
                    url = url,
                    headers = authHeaders(config),
                ),
            )
        if (resp.statusCode == 404) return
        if (resp.statusCode !in 200..299) throw mapErrorStatus(resp.statusCode)
    }

    private sealed interface UploadItemOutcome {
        data object Skipped : UploadItemOutcome

        data object Oversized : UploadItemOutcome

        data object Uploaded : UploadItemOutcome

        data class Failed(
            val error: Throwable?,
        ) : UploadItemOutcome
    }

    private sealed interface TransferItemOutcome {
        data object Succeeded : TransferItemOutcome

        data class Failed(
            val error: Throwable?,
        ) : TransferItemOutcome
    }

    private class ByteBudgetSemaphore(
        budgetBytes: Long,
    ) {
        private val totalUnits: Int =
            ((budgetBytes + BUDGET_UNIT_BYTES - 1L) / BUDGET_UNIT_BYTES)
                .coerceAtLeast(1L)
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt()
        private val acquireMutex = Mutex()
        private val semaphore = Semaphore(totalUnits)

        suspend fun <T> withBudget(
            bytes: Long,
            block: suspend () -> T,
        ): T {
            val units =
                ((bytes.coerceAtLeast(1L) + BUDGET_UNIT_BYTES - 1L) / BUDGET_UNIT_BYTES)
                    .coerceAtLeast(1L)
                    .coerceAtMost(totalUnits.toLong())
                    .toInt()
            var acquired = 0
            acquireMutex.withLock {
                try {
                    while (acquired < units) {
                        semaphore.acquire()
                        acquired++
                    }
                } catch (t: Throwable) {
                    repeat(acquired) { semaphore.release() }
                    throw t
                }
            }
            return try {
                block()
            } finally {
                repeat(units) { semaphore.release() }
            }
        }

        companion object {
            private const val BUDGET_UNIT_BYTES = 64L * 1024L
        }
    }

    private suspend fun <T, R> runPhase(
        items: List<T>,
        maxConcurrency: Int,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        block: suspend (T) -> R,
    ): List<R> {
        if (items.isEmpty()) return emptyList()
        if (items.size == 1 || maxConcurrency <= 1) {
            return items.map { item ->
                currentCoroutineContext().ensureActive()
                block(item)
            }
        }
        val semaphore = Semaphore(maxConcurrency)
        return coroutineScope {
            items
                .map { item ->
                    async(dispatcher) {
                        semaphore.withPermit {
                            currentCoroutineContext().ensureActive()
                            block(item)
                        }
                    }
                }.awaitAll()
        }
    }

    /**
     * Synchronizes encrypted attachment binaries referenced by active courses and tasks:
     * - Skips cleanly when no encryption passphrase is configured (never uploads plaintext student files).
     * - Uploads local files missing on WebDAV (capped at [MAX_ATTACHMENT_BYTES]).
     * - Downloads remote files missing locally.
     * - Removes remote orphan blobs only when unreferenced by all [app.goke.core.model.Course] and [app.goke.core.model.Task] records.
     */
    suspend fun syncAttachments(
        config: WebDavConfig,
        snapshot: Snapshot,
        hasLocal: (String) -> Boolean,
        readLocal: (String) -> ByteArray?,
        writeLocal: (String, ByteArray) -> Boolean,
        deleteRemoteOrphans: Boolean = true,
        maxConcurrency: Int = DEFAULT_ATTACHMENT_SYNC_CONCURRENCY,
    ): AttachmentSyncSummary =
        syncAttachments(
            config = config,
            snapshot = snapshot,
            hasLocal = hasLocal,
            openLocal = { fileName ->
                readLocal(fileName)?.let { bytes ->
                    LocalAttachmentInput(sizeBytes = bytes.size.toLong()) { ByteArrayInputStream(bytes) }
                }
            },
            writeLocalStream = { fileName, write ->
                val out = ByteArrayOutputStream()
                write(out)
                val bytes = out.toByteArray()
                bytes.isNotEmpty() && writeLocal(fileName, bytes)
            },
            deleteRemoteOrphans = deleteRemoteOrphans,
            maxConcurrency = maxConcurrency,
        )

    /**
     * Streaming variant of [syncAttachments] that avoids loading full attachment payloads into memory
     * by streaming local reads via [openLocal] and verified decrypted writes via [writeLocalStream],
     * bounded by [maxConcurrency], [maxDownloadConcurrency], and [maxInFlightBytes].
     */
    suspend fun syncAttachments(
        config: WebDavConfig,
        snapshot: Snapshot,
        hasLocal: (String) -> Boolean,
        openLocal: (String) -> LocalAttachmentInput?,
        writeLocalStream: (fileName: String, write: (OutputStream) -> Unit) -> Boolean,
        deleteRemoteOrphans: Boolean = true,
        maxConcurrency: Int = DEFAULT_ATTACHMENT_SYNC_CONCURRENCY,
        maxDownloadConcurrency: Int = maxConcurrency,
        maxInFlightBytes: Long = DEFAULT_ATTACHMENT_SYNC_MEMORY_BUDGET_BYTES,
    ): AttachmentSyncSummary {
        require(maxConcurrency >= 1) { "maxConcurrency must be at least 1" }
        require(maxDownloadConcurrency >= 1) { "maxDownloadConcurrency must be at least 1" }
        require(maxInFlightBytes >= 1L) { "maxInFlightBytes must be positive" }
        currentCoroutineContext().ensureActive()
        val passphrase = config.passphrase?.takeIf { it.isNotEmpty() } ?: return AttachmentSyncSummary()
        val referenced = AttachmentRefs.referencedFileNames(snapshot, includeDeleted = false).sorted()
        val remoteFiles = listRemoteAttachments(config)
        val folderUrl = resolveFolderUrl(config)
        val attachmentsUrl = "${folderUrl}$ATTACHMENTS_DIR_NAME/"

        var uploaded = 0
        var downloaded = 0
        var deletedRemote = 0
        var failedTransfers = 0
        var lastError: Throwable? = null

        val localPresent = referenced.filterTo(LinkedHashSet()) { hasLocal(it) }
        val missingRemote = referenced.filterTo(LinkedHashSet()) { it !in localPresent && it !in remoteFiles }
        val toUpload = referenced.filter { it !in remoteFiles && it in localPresent }
        if (toUpload.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            if (remoteFiles.isEmpty()) {
                ensureCollection(config, folderUrl)
                ensureCollection(config, attachmentsUrl)
            }
            val batchUploadKey = SyncCrypto.deriveBatchKey(passphrase)
            val uploadBudget = ByteBudgetSemaphore(maxInFlightBytes)
            val uploadOutcomes =
                runPhase(toUpload, maxConcurrency) { fileName ->
                    val localInput = openLocal(fileName)
                    if (localInput == null || localInput.sizeBytes <= 0L) {
                        return@runPhase UploadItemOutcome.Skipped
                    }
                    if (localInput.sizeBytes > MAX_ATTACHMENT_BYTES) {
                        return@runPhase UploadItemOutcome.Oversized
                    }
                    uploadBudget.withBudget(localInput.sizeBytes) {
                        val encodedName = encodePathSegment("$fileName$ATTACHMENT_BLOB_SUFFIX")
                        val contentLength = SyncCrypto.encodedAttachmentBlobLength(localInput.sizeBytes, batchUploadKey.iterations)
                        try {
                            val inputStream = localInput.openStream() ?: return@withBudget UploadItemOutcome.Skipped
                            val putResp =
                                inputStream.use { stream ->
                                    transport.executeUpload(
                                        request =
                                            WebDavHttpRequest(
                                                method = "PUT",
                                                url = "$attachmentsUrl$encodedName",
                                                headers = authHeaders(config) + ("Content-Type" to "application/json; charset=utf-8"),
                                            ),
                                        contentLength = contentLength,
                                    ) { out ->
                                        SyncCrypto.encodeAttachmentBlobFromStream(stream, batchUploadKey, out)
                                    }
                                }
                            if (putResp.statusCode in 200..299) {
                                UploadItemOutcome.Uploaded
                            } else {
                                UploadItemOutcome.Failed(mapErrorStatus(putResp.statusCode))
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (err: Throwable) {
                            val mapped =
                                if (err is SyncCryptoException) {
                                    WebDavException(WebDavErrorCode.CRYPTO_ERROR, err.message ?: "Crypto error", cause = err)
                                } else {
                                    err
                                }
                            UploadItemOutcome.Failed(mapped)
                        }
                    }
                }
            for (outcome in uploadOutcomes) {
                when (outcome) {
                    UploadItemOutcome.Skipped, UploadItemOutcome.Oversized -> {}

                    UploadItemOutcome.Uploaded -> {
                        uploaded++
                    }

                    is UploadItemOutcome.Failed -> {
                        failedTransfers++
                        lastError = lastError ?: outcome.error
                    }
                }
            }
        }

        val toDownload = referenced.filter { it !in localPresent && it in remoteFiles }
        if (toDownload.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val downloadKeyCache = ConcurrentHashMap<Pair<String, Int>, SecretKeySpec>()
            val downloadOutcomes =
                runPhase(toDownload, maxDownloadConcurrency) { fileName ->
                    try {
                        val downloadedOk =
                            downloadAttachment(config, fileName, downloadKeyCache) { write ->
                                writeLocalStream(fileName, write)
                            }
                        if (downloadedOk == true) {
                            TransferItemOutcome.Succeeded
                        } else {
                            TransferItemOutcome.Failed(null)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (err: Throwable) {
                        TransferItemOutcome.Failed(err)
                    }
                }
            for (outcome in downloadOutcomes) {
                when (outcome) {
                    TransferItemOutcome.Succeeded -> {
                        downloaded++
                    }

                    is TransferItemOutcome.Failed -> {
                        failedTransfers++
                        lastError = lastError ?: outcome.error
                    }
                }
            }
        }

        if (deleteRemoteOrphans && remoteFiles.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val orphans = AttachmentRefs.orphanFileNames(remoteFiles, snapshot, includeDeleted = false).sorted()
            val deleteOutcomes =
                runPhase(orphans, maxConcurrency) { orphan ->
                    try {
                        deleteRemoteAttachment(config, orphan)
                        TransferItemOutcome.Succeeded
                    } catch (e: CancellationException) {
                        throw e
                    } catch (err: Throwable) {
                        TransferItemOutcome.Failed(err)
                    }
                }
            for (outcome in deleteOutcomes) {
                when (outcome) {
                    TransferItemOutcome.Succeeded -> {
                        deletedRemote++
                    }

                    is TransferItemOutcome.Failed -> {
                        failedTransfers++
                        lastError = lastError ?: outcome.error
                    }
                }
            }
        }

        return AttachmentSyncSummary(
            uploaded = uploaded,
            downloaded = downloaded,
            deletedRemote = deletedRemote,
            failedTransfers = failedTransfers,
            lastError = lastError,
            missingRemote = missingRemote,
        )
    }

    private fun extractRemoteAttachmentNames(xml: String): Set<String> {
        val result = LinkedHashSet<String>()
        for (match in HREF_REGEX.findAll(xml)) {
            val rawHref = match.groupValues[1].trim().trimEnd('/')
            val lastSegment = rawHref.substringAfterLast('/')
            if (lastSegment.isEmpty()) continue
            val decoded = runCatching { URLDecoder.decode(lastSegment, "UTF-8") }.getOrDefault(lastSegment)
            if (!decoded.endsWith(ATTACHMENT_BLOB_SUFFIX)) continue
            val baseName = decoded.removeSuffix(ATTACHMENT_BLOB_SUFFIX)
            if (isSafeAttachmentFileName(baseName)) {
                result.add(baseName)
            }
        }
        return result
    }

    private fun encodePathSegment(segment: String): String = URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    fun writeRollingBackup(
        config: WebDavConfig,
        encodedPayload: ByteArray,
        nowMillis: Long = clock(),
    ) {
        if (config.remoteBackupKeep <= 0) return
        val folderUrl = resolveFolderUrl(config)
        writeRollingBackup(config, folderUrl, encodedPayload, nowMillis)
    }

    private fun writeRollingBackup(
        config: WebDavConfig,
        folderUrl: String,
        encodedPayload: ByteArray,
        nowMillis: Long,
    ) {
        if (config.remoteBackupKeep <= 0) return
        val backupsUrl = "${folderUrl}$BACKUPS_DIR_NAME/"
        val stamp = BACKUP_STAMP_FMT.format(Instant.ofEpochMilli(nowMillis).atOffset(ZoneOffset.UTC))
        val fileName = "backup-$stamp.json"
        val putRequest =
            WebDavHttpRequest(
                method = "PUT",
                url = "$backupsUrl$fileName",
                headers = authHeaders(config) + ("Content-Type" to "application/json; charset=utf-8"),
                body = encodedPayload,
            )
        var putResp = transport.execute(putRequest)
        if (putResp.statusCode == 404 || putResp.statusCode == 409) {
            ensureCollection(config, backupsUrl)
            putResp = transport.execute(putRequest)
        }
        checkWriteStatus(putResp)

        val existing = runCatching { listRemoteBackups(config) }.getOrDefault(emptyList())
        if (existing.size > config.remoteBackupKeep) {
            for (stale in existing.drop(config.remoteBackupKeep)) {
                runCatching {
                    transport.execute(
                        WebDavHttpRequest(
                            method = "DELETE",
                            url = stale.url,
                            headers = authHeaders(config),
                        ),
                    )
                }
            }
        }
    }

    private fun ensureCollection(
        config: WebDavConfig,
        collectionUrl: String,
    ) {
        val propResp =
            transport.execute(
                WebDavHttpRequest(
                    method = "PROPFIND",
                    url = collectionUrl,
                    headers = authHeaders(config) + ("Depth" to "0"),
                ),
            )
        when (propResp.statusCode) {
            in 200..299 -> {
                return
            }

            404 -> {
                val mkcolResp =
                    transport.execute(
                        WebDavHttpRequest(
                            method = "MKCOL",
                            url = collectionUrl,
                            headers = authHeaders(config),
                        ),
                    )
                if (mkcolResp.statusCode !in 200..299 && mkcolResp.statusCode != 405) {
                    throw mapErrorStatus(mkcolResp.statusCode)
                }
            }

            else -> {
                throw mapErrorStatus(propResp.statusCode)
            }
        }
    }

    private fun authHeaders(config: WebDavConfig): Map<String, String> {
        if (config.username.isBlank() && config.password.isBlank()) return emptyMap()
        val token = Base64.getEncoder().encodeToString("${config.username}:${config.password}".toByteArray(Charsets.UTF_8))
        return mapOf("Authorization" to "Basic $token")
    }

    private fun checkWriteStatus(resp: WebDavHttpResponse) {
        if (resp.statusCode !in 200..299) {
            throw mapErrorStatus(resp.statusCode)
        }
    }

    private fun mapErrorStatus(code: Int): WebDavException =
        when (code) {
            401 -> WebDavException(WebDavErrorCode.AUTH_FAILED, "WebDAV authentication failed (401)", code)
            403 -> WebDavException(WebDavErrorCode.FORBIDDEN, "WebDAV access forbidden (403)", code)
            404 -> WebDavException(WebDavErrorCode.NOT_FOUND, "WebDAV resource not found (404)", code)
            409, 412 -> WebDavException(WebDavErrorCode.CONFLICT_PRECONDITION_FAILED, "WebDAV precondition conflict ($code)", code)
            429 -> WebDavException(WebDavErrorCode.RATE_LIMITED, "WebDAV server rate limited (429)", code)
            in 500..599 -> WebDavException(WebDavErrorCode.SERVER_ERROR, "WebDAV server error ($code)", code)
            else -> WebDavException(WebDavErrorCode.NETWORK_ERROR, "Unexpected WebDAV HTTP status ($code)", code)
        }

    companion object {
        const val SYNC_FILE_NAME = "goke-sync.json"
        const val BACKUPS_DIR_NAME = "backups"
        const val ATTACHMENTS_DIR_NAME = "attachments"
        const val ATTACHMENT_BLOB_SUFFIX = ".enc"
        const val DEFAULT_ATTACHMENT_SYNC_CONCURRENCY = 4
        const val DEFAULT_ATTACHMENT_SYNC_MEMORY_BUDGET_BYTES = 24L * 1024L * 1024L
        private const val PROBE_FILE_NAME = ".goke-probe"
        const val MAX_CONFLICT_RETRIES = 3
        private val BACKUP_STAMP_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
        private val BACKUP_NAME_REGEX = Regex("backup-[0-9]{8}-[0-9]{6}\\.json")
        private val BACKUP_NAME_CAPTURE_REGEX = Regex("^backup-([0-9]{8}-[0-9]{6})\\.json$")
        private val HREF_REGEX = Regex("<(?:[A-Za-z0-9_-]+:)?href>([^<]+)</(?:[A-Za-z0-9_-]+:)?href>", RegexOption.IGNORE_CASE)
        private val RESPONSE_BLOCK_REGEX =
            Regex(
                "<(?:[A-Za-z0-9_-]+:)?response\\b[^>]*>.*?</(?:[A-Za-z0-9_-]+:)?response>",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
            )
        private val CONTENT_LENGTH_REGEX =
            Regex(
                "<(?:[A-Za-z0-9_-]+:)?getcontentlength\\b[^>]*>\\s*([0-9]+)\\s*</(?:[A-Za-z0-9_-]+:)?getcontentlength>",
                RegexOption.IGNORE_CASE,
            )

        fun parseBackupTimestampMillis(fileName: String): Long? {
            val stamp = BACKUP_NAME_CAPTURE_REGEX.matchEntire(fileName)?.groupValues?.getOrNull(1) ?: return null
            return runCatching {
                LocalDateTime.parse(stamp, BACKUP_STAMP_FMT).toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrNull()
        }
    }
}
