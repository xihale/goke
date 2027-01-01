package app.goke.core.sync

import app.goke.core.export.ExportBundle
import app.goke.core.model.Attachment
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.ExceptionType
import app.goke.core.model.FocusSession
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckIn
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.model.TaskTemplate
import app.goke.core.util.MintJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.lang.management.ManagementFactory
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.spec.SecretKeySpec

class WebDavSyncCoreTest {
    private fun sampleBundle(): ExportBundle {
        val sem = Semester(id = "sem-1", name = "2026 Fall", week1Monday = LocalDate.of(2026, 8, 31), updatedAt = 1000L)
        val course =
            Course(
                id = "course-1",
                semesterId = "sem-1",
                name = "Algorithms",
                teacher = "Dr. Lin",
                room = "B201",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2, 3),
                updatedAt = 2000L,
            )
        val ex =
            CourseException(
                id = "ex-1",
                courseId = "course-1",
                week = 2,
                type = ExceptionType.CANCEL,
                updatedAt = 2100L,
            )
        val event =
            Event(
                id = "ev-1",
                title = "Lab Demo",
                start = LocalDateTime.of(2026, 9, 10, 14, 0),
                end = LocalDateTime.of(2026, 9, 10, 16, 0),
                updatedAt = 2200L,
            )
        val list = TaskList(id = "list-1", name = "Homework", updatedAt = 2300L)
        val task =
            Task(
                id = "task-1",
                title = "Submit Lab 1",
                listId = "list-1",
                updatedAt = 2400L,
            )
        return ExportBundle(
            exportedAt = 3000L,
            snapshot = Snapshot(listOf(sem), listOf(course), listOf(ex), listOf(event), listOf(task), listOf(list)),
        )
    }

    @Test
    fun `aes gcm round trip hides plaintext and rejects wrong passphrase`() {
        val bundle = sampleBundle()
        val encoded = SyncCrypto.encodeBundle(bundle, passphrase = "sync-passphrase-vector", iterations = 10_000)
        val rawText = encoded.toString(Charsets.UTF_8)

        assertTrue(SyncCrypto.isEncryptedPayload(encoded))
        assertFalse(rawText.contains("Algorithms"))
        assertFalse(rawText.contains("Submit Lab 1"))
        assertFalse(rawText.contains("Dr. Lin"))

        val decoded = SyncCrypto.decodeBundle(encoded, passphrase = "sync-passphrase-vector")
        assertEquals(bundle, decoded)

        val wrongErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.decodeBundle(encoded, passphrase = "wrong-passphrase")
            }
        assertEquals(SyncCryptoErrorCode.WRONG_PASSPHRASE_OR_CORRUPTED, wrongErr.code)

        val missingErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.decodeBundle(encoded, passphrase = null)
            }
        assertEquals(SyncCryptoErrorCode.PASSPHRASE_REQUIRED, missingErr.code)
    }

    @Test
    fun `decodeBundle rejects unencrypted payloads when passphrase is set and allows plaintext when unset`() {
        val bundle = sampleBundle()
        val plaintextPayload = SyncCrypto.encodeBundle(bundle, passphrase = null)
        assertFalse(SyncCrypto.isEncryptedPayload(plaintextPayload))

        // Plaintext remains readable when passphrase is null or empty
        assertEquals(bundle, SyncCrypto.decodeBundle(plaintextPayload, passphrase = null))
        assertEquals(bundle, SyncCrypto.decodeBundle(plaintextPayload, passphrase = ""))

        // Plain ExportBundle JSON must be rejected when passphrase is non-empty
        val plainErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.decodeBundle(plaintextPayload, passphrase = "test-e2e-passphrase")
            }
        assertEquals(SyncCryptoErrorCode.ENCRYPTION_REQUIRED, plainErr.code)

        // SyncEnvelope with encrypted=false must also be rejected when passphrase is non-empty
        val downgradedEnvelope =
            """{"format":"goke-webdav-sync","version":1,"encrypted":false,"kdf":"PBKDF2-HMAC-SHA256","iterations":10000,"salt":"AAECAwQFBgcICQoLDA0ODw==","cipher":"AES-256-GCM","nonce":"oKGio6Slpqeoqaqr","ciphertext":"AAAA"}"""
                .toByteArray(Charsets.UTF_8)
        val downgradedErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.decodeBundle(downgradedEnvelope, passphrase = "test-e2e-passphrase")
            }
        assertEquals(SyncCryptoErrorCode.ENCRYPTION_REQUIRED, downgradedErr.code)
    }

    @Test
    fun `WebDavClient sync and fetchRemoteBackup reject unencrypted payloads when passphrase is set`() {
        val plaintextBody =
            """{"app":"goke","version":1,"exportedAt":1700000000000,"snapshot":{"tasks":[{"id":"marker-task-1","title":"UNAUTHENTICATED_MARKER_TASK","done":false,"updatedAt":2000000000000}]}}"""
                .toByteArray(Charsets.UTF_8)
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                    when (request.method) {
                        "PROPFIND" -> WebDavHttpResponse(207)
                        "GET" -> WebDavHttpResponse(200, mapOf("ETag" to "\"v1\""), plaintextBody)
                        else -> WebDavHttpResponse(200)
                    }
            }
        val config =
            WebDavConfig(
                serverUrl = "https://dav.example.com",
                username = "user",
                password = "pass",
                remotePath = "/goke-sync",
                passphrase = "test-e2e-passphrase",
            )
        val client = WebDavClient(transport = transport, clock = { 5000L })

        var applied = false
        val syncErr =
            assertThrows(WebDavException::class.java) {
                client.sync(
                    config = config,
                    localProvider = { Snapshot() to emptyList() },
                    onApplyRemote = { applied = true },
                    shouldWriteRemoteBackup = false,
                    maxConflictRetries = 1,
                )
            }
        assertFalse(applied)
        assertEquals(WebDavErrorCode.CRYPTO_ERROR, syncErr.code)
        val syncCryptoCause = syncErr.cause as? SyncCryptoException
        assertNotNull(syncCryptoCause)
        assertEquals(SyncCryptoErrorCode.ENCRYPTION_REQUIRED, syncCryptoCause?.code)

        val backupErr =
            assertThrows(WebDavException::class.java) {
                client.fetchRemoteBackup(config, "backup-20261225-100000.json")
            }
        assertEquals(WebDavErrorCode.CRYPTO_ERROR, backupErr.code)
        val backupCryptoCause = backupErr.cause as? SyncCryptoException
        assertNotNull(backupCryptoCause)
        assertEquals(SyncCryptoErrorCode.ENCRYPTION_REQUIRED, backupCryptoCause?.code)
    }

    @Test
    fun `deterministic cross-platform test vector matches iOS GokeCore`() {
        val salt = ByteArray(16) { it.toByte() }
        val nonce = ByteArray(12) { (0xA0 + it).toByte() }
        val plaintext = """{"app":"goke","version":1,"exportedAt":1700000000000,"snapshot":{}}""".toByteArray(Charsets.UTF_8)

        val key = SyncCrypto.deriveKey("goke-vector-pass", salt, iterations = 10_000)
        val keyHex = key.encoded.joinToString("") { "%02x".format(it) }
        assertEquals("ea097b93e343c4def5f5a959af8c8ca4d4d4da431c73c9ba6b925ef6d768c8dc", keyHex)

        val env = SyncCrypto.encryptBytes(plaintext, "goke-vector-pass", salt, nonce, iterations = 10_000)
        assertEquals("AAECAwQFBgcICQoLDA0ODw==", env.salt)
        assertEquals("oKGio6Slpqeoqaqr", env.nonce)
        assertEquals(
            "oc72GkOt22d61+O7Dq5MWXrVL4TBbJuAdx37A1ZeOMGZwdnHKXVV68KRMLncjy99qLS1o7dpNEejOFqHXx+4vyc7CBvwA4HbBPPs/iY/GCO4yJU=",
            env.ciphertext,
        )
        // Cross-check decrypt produces exact plaintext
        val decrypted = SyncCrypto.decryptBytes(env, "goke-vector-pass")
        assertArrayEquals(plaintext, decrypted)
    }

    @Test
    fun `lww merge preserves concurrent edits and propagates soft deletes and purged tombstones`() {
        val sem = Semester(id = "sem-1", name = "2026 Fall", week1Monday = LocalDate.of(2026, 8, 31), updatedAt = 1000L)
        val taskA = Task(id = "t-a", title = "Task A Local Edit", done = true, updatedAt = 5000L)
        val taskB = Task(id = "t-b", title = "Task B Remote New", done = false, updatedAt = 4000L)
        val taskC = Task(id = "t-c", title = "Task C Deleted On Remote", updatedAt = 3000L)
        val taskCRemoteDeleted = taskC.copy(updatedAt = 6000L, deletedAt = 6000L)
        val taskDLocal = Task(id = "t-d", title = "Task D Undone Locally", updatedAt = 2000L)
        val taskDPurged = taskDLocal.copy(updatedAt = 7000L, deletedAt = 7000L)
        val taskTieLocal = Task(id = "t-tie", title = "Tie Live", updatedAt = 8000L, deletedAt = null)
        val taskTieRemote = Task(id = "t-tie", title = "Tie Deleted", updatedAt = 8000L, deletedAt = 8000L)

        val local = Snapshot(semesters = listOf(sem), tasks = listOf(taskA, taskC, taskTieLocal))
        val remote =
            Snapshot(
                semesters = listOf(sem),
                tasks = listOf(taskA.copy(done = false, updatedAt = 2000L), taskB, taskCRemoteDeleted, taskDLocal, taskTieRemote),
            )

        val result = SnapshotMerger.merge(local, remote, localPurged = listOf(taskDPurged))

        assertTrue(result.remoteNeedsUpdate)
        assertEquals(4, result.conflictCount) // t-a, t-c, t-d, t-tie
        val mergedById = result.mergedSnapshot.tasks.associateBy { it.id }
        assertEquals(true, mergedById.getValue("t-a").done)
        assertEquals("Task B Remote New", mergedById.getValue("t-b").title)
        assertEquals(6000L, mergedById.getValue("t-c").deletedAt)
        assertEquals(7000L, mergedById.getValue("t-d").deletedAt)
        assertEquals(8000L, mergedById.getValue("t-tie").deletedAt)
        assertEquals(setOf("t-b", "t-c", "t-tie"), result.toApplyLocally.map { it.id }.toSet())
    }

    @Test
    fun `pristine fresh install adopts remote snapshot without pushing empty default semester`() {
        val freshDefault = Semester(id = "default-new", name = "2026-2027", week1Monday = LocalDate.of(2026, 8, 31), updatedAt = 9999L)
        val local = Snapshot(semesters = listOf(freshDefault))
        val remote = sampleBundle().snapshot

        val result = SnapshotMerger.merge(local, remote)

        assertTrue(result.discardPristineLocal)
        assertFalse(result.remoteNeedsUpdate)
        assertEquals(remote, result.mergedSnapshot)
        assertNull(result.mergedSnapshot.find("default-new"))
        assertNotNull(result.mergedSnapshot.find("sem-1"))
    }

    @Test
    fun `http 412 conflict triggers fetch merge retry and succeeds`() {
        val config = WebDavConfig(serverUrl = "https://dav.example.com", username = "u", password = "p", passphrase = "secret")
        val initialRemote = sampleBundle()
        val concurrentRemote =
            initialRemote.copy(
                snapshot =
                    initialRemote.snapshot.put(
                        Task(id = "task-remote-concurrent", title = "Added on iPad", updatedAt = 4500L),
                    ),
            )

        var putAttempts = 0
        var currentRemoteBytes = SyncCrypto.encodeBundle(initialRemote, config.passphrase, iterations = 10_000)
        var currentEtag = "\"v1\""
        val capturedIfMatch = mutableListOf<String?>()

        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                    when (request.method) {
                        "PROPFIND" -> {
                            WebDavHttpResponse(207)
                        }

                        "GET" -> {
                            WebDavHttpResponse(200, mapOf("ETag" to currentEtag), currentRemoteBytes)
                        }

                        "PUT" -> {
                            putAttempts++
                            capturedIfMatch += request.headers["If-Match"]
                            if (putAttempts == 1) {
                                // Simulate another device updating remote before our first PUT lands
                                currentRemoteBytes = SyncCrypto.encodeBundle(concurrentRemote, config.passphrase, iterations = 10_000)
                                currentEtag = "\"v2\""
                                WebDavHttpResponse(412)
                            } else {
                                currentRemoteBytes = request.body ?: ByteArray(0)
                                currentEtag = "\"v3\""
                                WebDavHttpResponse(204, mapOf("ETag" to currentEtag))
                            }
                        }

                        else -> {
                            WebDavHttpResponse(200)
                        }
                    }
            }

        val localSnap =
            initialRemote.snapshot.put(
                Task(id = "task-android-local", title = "Added on Android", updatedAt = 4600L),
            )
        var appliedResult: MergeResult? = null
        val client = WebDavClient(transport = transport, clock = { 5000L })

        val outcome =
            client.sync(
                config = config,
                localProvider = { localSnap to emptyList() },
                onApplyRemote = { appliedResult = it },
            )

        assertEquals(2, putAttempts)
        assertEquals(listOf("\"v1\"", "\"v2\""), capturedIfMatch)
        assertEquals("\"v3\"", outcome.etag)
        assertNotNull(appliedResult)
        val finalRemote = SyncCrypto.decodeBundle(currentRemoteBytes, config.passphrase).snapshot
        assertNotNull(finalRemote.find("task-android-local"))
        assertNotNull(finalRemote.find("task-remote-concurrent"))
    }

    @Test
    fun `https enforced by default and local http requires explicit opt in`() {
        val client =
            WebDavClient(
                transport =
                    object : WebDavTransport {
                        override fun execute(request: WebDavHttpRequest) = WebDavHttpResponse(200)
                    },
            )
        val httpConfig = WebDavConfig(serverUrl = "http://192.168.1.10:8080/dav", username = "u", password = "p", allowInsecureHttp = false)
        val err =
            assertThrows(WebDavException::class.java) {
                client.resolveFolderUrl(httpConfig)
            }
        assertEquals(WebDavErrorCode.INSECURE_HTTP_NOT_ALLOWED, err.code)

        val allowed = client.resolveFolderUrl(httpConfig.copy(allowInsecureHttp = true))
        assertEquals("http://192.168.1.10:8080/dav/goke-sync/", allowed)
    }

    @Test
    fun `test connection creates missing folder and probes write access`() {
        val seen = mutableListOf<Pair<String, String>>()
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    seen += request.method to request.url
                    return when (request.method) {
                        "PROPFIND" -> WebDavHttpResponse(404)
                        "MKCOL" -> WebDavHttpResponse(201)
                        "PUT" -> WebDavHttpResponse(201)
                        "DELETE" -> WebDavHttpResponse(204)
                        else -> WebDavHttpResponse(200)
                    }
                }
            }
        val client = WebDavClient(transport = transport)
        client.testConnection(WebDavConfig("https://dav.example.com", "user", "pass", "/my-goke"))

        assertEquals(
            listOf(
                "PROPFIND" to "https://dav.example.com/my-goke/",
                "MKCOL" to "https://dav.example.com/my-goke/",
                "PUT" to "https://dav.example.com/my-goke/.goke-probe",
                "DELETE" to "https://dav.example.com/my-goke/.goke-probe",
            ),
            seen,
        )
    }

    @Test
    fun `rolling remote backups are written and pruned beyond keep count`() {
        val deletedUrls = mutableListOf<String>()
        val existingBackupsXml =
            """
            <d:multistatus xmlns:d="DAV:">
              <d:response><d:href>/goke-sync/backups/backup-20260905-100000.json</d:href></d:response>
              <d:response><d:href>/goke-sync/backups/backup-20260904-100000.json</d:href></d:response>
              <d:response><d:href>/goke-sync/backups/backup-20260903-100000.json</d:href></d:response>
            </d:multistatus>
            """.trimIndent()
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                    when {
                        request.method == "PROPFIND" && request.headers["Depth"] == "1" -> {
                            WebDavHttpResponse(207, body = existingBackupsXml.toByteArray(Charsets.UTF_8))
                        }

                        request.method == "PROPFIND" -> {
                            WebDavHttpResponse(207)
                        }

                        request.method == "GET" -> {
                            WebDavHttpResponse(404)
                        }

                        request.method == "PUT" -> {
                            WebDavHttpResponse(201, mapOf("ETag" to "\"v1\""))
                        }

                        request.method == "DELETE" -> {
                            deletedUrls += request.url
                            WebDavHttpResponse(204)
                        }

                        else -> {
                            WebDavHttpResponse(200)
                        }
                    }
            }
        val client = WebDavClient(transport = transport, clock = { 1_788_602_400_000L })
        val config = WebDavConfig("https://dav.example.com", "u", "p", remoteBackupKeep = 2)
        val outcome =
            client.sync(
                config = config,
                localProvider = { sampleBundle().snapshot to emptyList() },
                onApplyRemote = {},
                shouldWriteRemoteBackup = true,
            )

        assertTrue(outcome.remoteBackupCreated)
        assertEquals(listOf("https://dav.example.com/goke-sync/backups/backup-20260903-100000.json"), deletedUrls)
    }

    @Test
    fun `conditional GET with If-None-Match short-circuits on 304 without PROPFIND decryption or PUT`() {
        val requests = mutableListOf<WebDavHttpRequest>()
        var responseEtag: String? = null
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    requests += request
                    val headers = responseEtag?.let { mapOf("ETag" to it) } ?: emptyMap()
                    // Return invalid/unencrypted body bytes to prove decodeBundle is never invoked on 304
                    return WebDavHttpResponse(304, headers, "not-valid-encrypted-json".toByteArray(Charsets.UTF_8))
                }
            }
        val config =
            WebDavConfig(
                serverUrl = "https://dav.example.com",
                username = "u",
                password = "p",
                passphrase = "secret",
            )
        val localSnap = sampleBundle().snapshot
        val client = WebDavClient(transport = transport, clock = { 9000L })
        var applied = false

        val outcome1 =
            client.sync(
                config = config,
                localProvider = { localSnap to emptyList() },
                onApplyRemote = { applied = true },
                shouldWriteRemoteBackup = true,
                lastEtag = "\"v1\"",
            )

        assertEquals(1, requests.size)
        assertEquals("GET", requests.single().method)
        assertEquals("\"v1\"", requests.single().headers["If-None-Match"])
        assertFalse(applied)
        assertEquals("\"v1\"", outcome1.etag)
        assertEquals(9000L, outcome1.syncedAt)
        assertFalse(outcome1.remoteBackupCreated)
        assertEquals(0, outcome1.mergeResult.pulledCount)
        assertEquals(0, outcome1.mergeResult.pushedCount)
        assertEquals(0, outcome1.mergeResult.conflictCount)
        assertFalse(outcome1.mergeResult.remoteNeedsUpdate)
        assertEquals(localSnap, outcome1.mergeResult.mergedSnapshot)

        // When 304 response includes an updated ETag header, adopt it
        requests.clear()
        responseEtag = "\"v1-refreshed\""
        val outcome2 =
            client.sync(
                config = config,
                localProvider = { localSnap to emptyList() },
                onApplyRemote = { applied = true },
                lastEtag = "\"v1\"",
            )
        assertEquals(1, requests.size)
        assertEquals("\"v1-refreshed\"", outcome2.etag)
    }

    @Test
    fun `conditional GET with lastEtag merges normally on 200 when remote changed`() {
        val baseSnap = sampleBundle().snapshot
        val remoteSnap = baseSnap.put(Task(id = "task-remote-new", title = "Remote Change", updatedAt = 5000L))
        val config = WebDavConfig("https://dav.example.com", "u", "p", passphrase = "secret")
        val remoteBytes = SyncCrypto.encodeBundle(ExportBundle(exportedAt = 5000L, snapshot = remoteSnap), config.passphrase, iterations = 10_000)

        val seenMethods = mutableListOf<String>()
        var capturedIfNoneMatch: String? = null
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    seenMethods += request.method
                    if (request.method == "GET") {
                        capturedIfNoneMatch = request.headers["If-None-Match"]
                        return WebDavHttpResponse(200, mapOf("ETag" to "\"v2\""), remoteBytes)
                    }
                    return WebDavHttpResponse(200)
                }
            }

        var applied: MergeResult? = null
        val client = WebDavClient(transport = transport, clock = { 6000L })
        val outcome =
            client.sync(
                config = config,
                localProvider = { baseSnap to emptyList() },
                onApplyRemote = { applied = it },
                lastEtag = "\"v1\"",
            )

        assertEquals(listOf("GET"), seenMethods)
        assertEquals("\"v1\"", capturedIfNoneMatch)
        assertEquals("\"v2\"", outcome.etag)
        assertEquals(1, outcome.mergeResult.pulledCount)
        assertEquals(0, outcome.mergeResult.pushedCount)
        assertNotNull(applied)
        assertNotNull(outcome.mergeResult.mergedSnapshot.find("task-remote-new"))
    }

    @Test
    fun `conditional GET recovers missing collection on 404 before PUT and does not keep stale ETag`() {
        val seen = mutableListOf<Pair<String, String?>>()
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    seen += request.method to request.headers["If-None-Match"]
                    // PUT intentionally omits ETag header
                    return when (request.method) {
                        "GET" -> WebDavHttpResponse(404)
                        "PROPFIND" -> WebDavHttpResponse(404)
                        "MKCOL" -> WebDavHttpResponse(201)
                        "PUT" -> WebDavHttpResponse(201)
                        else -> WebDavHttpResponse(200)
                    }
                }
            }
        val config = WebDavConfig("https://dav.example.com", "u", "p")
        val client = WebDavClient(transport = transport, clock = { 7000L })
        val outcome =
            client.sync(
                config = config,
                localProvider = { sampleBundle().snapshot to emptyList() },
                onApplyRemote = {},
                lastEtag = "\"stale-etag\"",
            )

        assertEquals(
            listOf(
                "GET" to "\"stale-etag\"",
                "PROPFIND" to null,
                "MKCOL" to null,
                "PUT" to "*",
            ),
            seen,
        )
        assertNull(outcome.etag)
    }

    @Test
    fun `http 412 retry omits stale If-None-Match and PUT omitting ETag returns null instead of pre-PUT ETag`() {
        val config = WebDavConfig("https://dav.example.com", "u", "p", passphrase = "secret")
        val initialRemote = sampleBundle()
        val concurrentRemote =
            initialRemote.copy(
                snapshot = initialRemote.snapshot.put(Task(id = "task-concurrent", title = "Concurrent", updatedAt = 4500L)),
            )

        var currentRemoteBytes = SyncCrypto.encodeBundle(initialRemote, config.passphrase, iterations = 10_000)
        var currentEtag = "\"v1\""
        var putAttempts = 0
        val capturedGetIfNoneMatch = mutableListOf<String?>()

        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                    when (request.method) {
                        "GET" -> {
                            capturedGetIfNoneMatch += request.headers["If-None-Match"]
                            WebDavHttpResponse(200, mapOf("ETag" to currentEtag), currentRemoteBytes)
                        }

                        "PUT" -> {
                            putAttempts++
                            if (putAttempts == 1) {
                                currentRemoteBytes = SyncCrypto.encodeBundle(concurrentRemote, config.passphrase, iterations = 10_000)
                                currentEtag = "\"v2\""
                                WebDavHttpResponse(412)
                            } else {
                                currentRemoteBytes = request.body ?: ByteArray(0)
                                // Deliberately omit ETag header on PUT success
                                WebDavHttpResponse(204)
                            }
                        }

                        else -> {
                            WebDavHttpResponse(200)
                        }
                    }
            }

        val localSnap = initialRemote.snapshot.put(Task(id = "task-local", title = "Local", updatedAt = 4600L))
        val client = WebDavClient(transport = transport, clock = { 5000L })

        val outcome =
            client.sync(
                config = config,
                localProvider = { localSnap to emptyList() },
                onApplyRemote = {},
                lastEtag = "\"v0\"",
            )

        assertEquals(2, putAttempts)
        assertEquals(listOf("\"v0\"", null), capturedGetIfNoneMatch)
        assertNull(outcome.etag)
    }

    @Test
    fun `optimistic conditional PUT succeeds in one HTTP call with single encode and zero decode`() {
        val config = WebDavConfig("https://dav.example.com", "u", "p", passphrase = "secret", remoteBackupKeep = 2)
        val localSnap = sampleBundle().snapshot.put(Task(id = "task-opt-1", title = "Local Edit", updatedAt = 6000L))
        val requests = mutableListOf<WebDavHttpRequest>()
        var uploadedCallbackBytes: ByteArray? = null
        var uploadedCallbackAt: Long? = null

        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    requests += request
                    return WebDavHttpResponse(204, mapOf("ETag" to "\"v2\""))
                }
            }

        var applied = false
        val client = WebDavClient(transport = transport, clock = { 8000L })
        val outcome =
            client.sync(
                config = config,
                localProvider = { localSnap to emptyList() },
                onApplyRemote = { applied = true },
                shouldWriteRemoteBackup = false,
                optimisticPutEtag = "\"v1\"",
                onUploadedPayload = { bytes, at ->
                    uploadedCallbackBytes = bytes
                    uploadedCallbackAt = at
                },
            )

        assertEquals(1, requests.size)
        val putReq = requests.single()
        assertEquals("PUT", putReq.method)
        assertEquals("\"v1\"", putReq.headers["If-Match"])
        assertEquals("application/json; charset=utf-8", putReq.headers["Content-Type"])
        assertFalse(applied)
        assertEquals("\"v2\"", outcome.etag)
        assertEquals(8000L, outcome.syncedAt)
        assertFalse(outcome.remoteBackupCreated)
        assertEquals(0, outcome.mergeResult.pulledCount)
        assertEquals(localSnap.allRecords().size, outcome.mergeResult.pushedCount)
        assertEquals(0, outcome.mergeResult.conflictCount)
        assertEquals(localSnap, outcome.mergeResult.mergedSnapshot)
        assertNotNull(uploadedCallbackBytes)
        assertArrayEquals(putReq.body, uploadedCallbackBytes)
        assertEquals(8000L, uploadedCallbackAt)

        // Verify uploaded payload is encrypted and round-trips to localSnap
        val body = putReq.body!!
        assertTrue(SyncCrypto.isEncryptedPayload(body))
        val decoded = SyncCrypto.decodeBundle(body, config.passphrase)
        assertEquals(localSnap, decoded.snapshot)
    }

    @Test
    fun `optimistic conditional PUT omitting response ETag returns null instead of stale ETag`() {
        val config = WebDavConfig("https://dav.example.com", "u", "p")
        val requests = mutableListOf<WebDavHttpRequest>()
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    requests += request
                    return WebDavHttpResponse(204)
                }
            }
        val client = WebDavClient(transport = transport, clock = { 8100L })
        val outcome =
            client.sync(
                config = config,
                localProvider = { sampleBundle().snapshot to emptyList() },
                onApplyRemote = {},
                optimisticPutEtag = "\"v1\"",
            )

        assertEquals(1, requests.size)
        assertEquals("PUT", requests.single().method)
        assertNull(outcome.etag)
    }

    @Test
    fun `optimistic conditional PUT falls back to ensureCollection GET merge and retry PUT on 412, 404, and 409`() {
        val config = WebDavConfig("https://dav.example.com", "u", "p", passphrase = "secret")
        val baseSnap = sampleBundle().snapshot
        val localSnap = baseSnap.put(Task(id = "task-local-fb", title = "Local Fallback", updatedAt = 7000L))
        val remoteSnap = baseSnap.put(Task(id = "task-remote-fb", title = "Remote Fallback", updatedAt = 7100L))
        val remoteBytes =
            SyncCrypto.encodeBundle(
                ExportBundle(exportedAt = 7100L, snapshot = remoteSnap),
                config.passphrase,
                iterations = 10_000,
            )

        for (conflictStatus in listOf(412, 409)) {
            val seen = mutableListOf<WebDavHttpRequest>()
            var putCount = 0
            var finalUploaded: ByteArray? = null
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        seen += request
                        return when (request.method) {
                            "PUT" -> {
                                putCount++
                                if (putCount == 1) {
                                    WebDavHttpResponse(conflictStatus)
                                } else {
                                    finalUploaded = request.body
                                    WebDavHttpResponse(204, mapOf("ETag" to "\"v3\""))
                                }
                            }

                            "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            "GET" -> {
                                WebDavHttpResponse(200, mapOf("ETag" to "\"v2\""), remoteBytes)
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                    }
                }

            var applied: MergeResult? = null
            val client = WebDavClient(transport = transport, clock = { 8200L })
            val outcome =
                client.sync(
                    config = config,
                    localProvider = { localSnap to emptyList() },
                    onApplyRemote = { applied = it },
                    optimisticPutEtag = "\"v1\"",
                )

            assertEquals(listOf("PUT", "PROPFIND", "GET", "PUT"), seen.map { it.method })
            assertEquals("\"v1\"", seen[0].headers["If-Match"])
            assertNull(seen[2].headers["If-None-Match"])
            assertEquals("\"v2\"", seen[3].headers["If-Match"])
            assertEquals("\"v3\"", outcome.etag)
            assertNotNull(applied)
            val decoded = SyncCrypto.decodeBundle(finalUploaded!!, config.passphrase).snapshot
            assertNotNull(decoded.find("task-local-fb"))
            assertNotNull(decoded.find("task-remote-fb"))
        }

        // 404 fallback recreates missing collection and retries PUT with If-None-Match: *
        val seen404 = mutableListOf<WebDavHttpRequest>()
        var put404Count = 0
        val transport404 =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    seen404 += request
                    return when (request.method) {
                        "PUT" -> {
                            put404Count++
                            if (put404Count == 1) {
                                WebDavHttpResponse(404)
                            } else {
                                WebDavHttpResponse(201, mapOf("ETag" to "\"v-recreated\""))
                            }
                        }

                        "PROPFIND" -> {
                            WebDavHttpResponse(404)
                        }

                        "MKCOL" -> {
                            WebDavHttpResponse(201)
                        }

                        "GET" -> {
                            WebDavHttpResponse(404)
                        }

                        else -> {
                            WebDavHttpResponse(200)
                        }
                    }
                }
            }
        val client404 = WebDavClient(transport = transport404, clock = { 8300L })
        val outcome404 =
            client404.sync(
                config = config,
                localProvider = { localSnap to emptyList() },
                onApplyRemote = {},
                optimisticPutEtag = "\"v1\"",
            )
        assertEquals(listOf("PUT", "PROPFIND", "MKCOL", "GET", "PUT"), seen404.map { it.method })
        assertEquals("\"v1\"", seen404[0].headers["If-Match"])
        assertNull(seen404[3].headers["If-None-Match"])
        assertEquals("*", seen404[4].headers["If-None-Match"])
        assertEquals("\"v-recreated\"", outcome404.etag)
    }

    @Test
    fun `optimistic conditional PUT fails immediately on non-conflict write errors without fallback`() {
        val config = WebDavConfig("https://dav.example.com", "u", "p")
        val cases =
            listOf(
                401 to WebDavErrorCode.AUTH_FAILED,
                403 to WebDavErrorCode.FORBIDDEN,
                429 to WebDavErrorCode.RATE_LIMITED,
                503 to WebDavErrorCode.SERVER_ERROR,
            )
        for ((statusCode, expectedCode) in cases) {
            val seenMethods = mutableListOf<String>()
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        seenMethods += request.method
                        return WebDavHttpResponse(statusCode)
                    }
                }
            val client = WebDavClient(transport = transport, clock = { 8400L })
            val err =
                assertThrows(WebDavException::class.java) {
                    client.sync(
                        config = config,
                        localProvider = { sampleBundle().snapshot to emptyList() },
                        onApplyRemote = {},
                        optimisticPutEtag = "\"v1\"",
                    )
                }
            assertEquals(expectedCode, err.code)
            assertEquals(listOf("PUT"), seenMethods)
        }
    }

    @Test
    fun `encodeAttachmentBlob and decodeAttachmentBlob preserve SyncEnvelope v1 wire format and stream without DOM`() {
        val plain = ByteArray(4096) { ((it * 31) and 0xFF).toByte() }
        val passphrase = "attachment-v1-secret"
        val iterations = 10_000

        val encoded = SyncCrypto.encodeAttachmentBlob(plain, passphrase, iterations = iterations)
        assertEquals(SyncCrypto.encodedAttachmentBlobLength(plain.size, iterations), encoded.size.toLong())

        val streamed = java.io.ByteArrayOutputStream()
        SyncCrypto.encodeAttachmentBlobToStream(plain, passphrase, streamed, iterations = iterations)
        val streamedBytes = streamed.toByteArray()
        assertEquals(SyncCrypto.encodedAttachmentBlobLength(plain.size, iterations), streamedBytes.size.toLong())

        // Verify exact SyncEnvelope v1 wire format compatibility
        val envelope =
            app.goke.core.util.MintJson
                .decodeFromString(SyncEnvelope.serializer(), encoded.toString(Charsets.UTF_8))
        assertEquals(SyncEnvelope.FORMAT, envelope.format)
        assertEquals(SyncEnvelope.VERSION, envelope.version)
        assertTrue(envelope.encrypted)
        assertEquals(SyncEnvelope.KDF_PBKDF2_SHA256, envelope.kdf)
        assertEquals(iterations, envelope.iterations)
        assertEquals(SyncEnvelope.CIPHER_AES_256_GCM, envelope.cipher)
        assertEquals(SyncEnvelope.SALT_BYTES, Base64.getDecoder().decode(envelope.salt).size)
        assertEquals(SyncEnvelope.NONCE_BYTES, Base64.getDecoder().decode(envelope.nonce).size)

        // Round-trip via ByteArray and InputStream
        assertArrayEquals(plain, SyncCrypto.decodeAttachmentBlob(encoded, passphrase))
        assertArrayEquals(plain, SyncCrypto.decodeAttachmentBlob(streamedBytes.inputStream(), passphrase))

        // Cross-check envelope generated via encryptBytes decodes cleanly through decodeAttachmentBlob
        val deterministicEnv =
            SyncCrypto.encryptBytes(
                plaintext = plain,
                passphrase = passphrase,
                salt = ByteArray(16) { it.toByte() },
                nonce = ByteArray(12) { (0x10 + it).toByte() },
                iterations = iterations,
            )
        val envJsonBytes =
            app.goke.core.util.MintJson
                .encodeToString(SyncEnvelope.serializer(), deterministicEnv)
                .toByteArray(Charsets.UTF_8)
        assertArrayEquals(plain, SyncCrypto.decodeAttachmentBlob(envJsonBytes, passphrase))
    }

    @Test
    fun `decodeAttachmentBlob rejects invalid JSON, unencrypted blobs, missing fields, and oversized payloads`() {
        val invalidJsonErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.decodeAttachmentBlob("not-json".toByteArray(Charsets.UTF_8), "pass")
            }
        assertEquals(SyncCryptoErrorCode.INVALID_PAYLOAD, invalidJsonErr.code)

        val unencryptedErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.decodeAttachmentBlob("""{"app":"goke","version":1}""".toByteArray(Charsets.UTF_8), "pass")
            }
        assertEquals(SyncCryptoErrorCode.ENCRYPTION_REQUIRED, unencryptedErr.code)

        val downgradedErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.decodeAttachmentBlob(
                    """{"format":"goke-webdav-sync","version":1,"encrypted":false,"salt":"AAECAwQFBgcICQoLDA0ODw==","nonce":"oKGio6Slpqeoqaqr","ciphertext":"AAAA"}"""
                        .toByteArray(Charsets.UTF_8),
                    "pass",
                )
            }
        assertEquals(SyncCryptoErrorCode.ENCRYPTION_REQUIRED, downgradedErr.code)

        val missingCiphertextErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.decodeAttachmentBlob(
                    """{"format":"goke-webdav-sync","version":1,"encrypted":true,"salt":"AAECAwQFBgcICQoLDA0ODw==","nonce":"oKGio6Slpqeoqaqr"}"""
                        .toByteArray(Charsets.UTF_8),
                    "pass",
                )
            }
        assertEquals(SyncCryptoErrorCode.INVALID_PAYLOAD, missingCiphertextErr.code)

        val oversizedPlain = ByteArray((app.goke.core.model.MAX_ATTACHMENT_BYTES + 1L).toInt())
        val oversizedEncodeErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.encodeAttachmentBlob(oversizedPlain, "pass", iterations = 10_000)
            }
        assertEquals(SyncCryptoErrorCode.INVALID_PAYLOAD, oversizedEncodeErr.code)
    }

    @Test
    fun `deriveBatchKey and encodeAttachmentBlobToStream preserve SyncEnvelope v1 with shared salt and unique nonces`() {
        val passphrase = "batch-attachment-pass"
        val iterations = 10_000
        val batchKey = SyncCrypto.deriveBatchKey(passphrase, iterations = iterations)

        val payloads =
            listOf(
                "attachment-alpha".toByteArray(Charsets.UTF_8),
                ByteArray(2048) { ((it * 17) and 0xFF).toByte() },
                "attachment-gamma".toByteArray(Charsets.UTF_8),
            )
        val encodedBlobs =
            payloads.map { plain ->
                val out = ByteArrayOutputStream()
                SyncCrypto.encodeAttachmentBlobToStream(plain, batchKey, out)
                val bytes = out.toByteArray()
                assertEquals(SyncCrypto.encodedAttachmentBlobLength(plain.size, iterations), bytes.size.toLong())
                bytes
            }

        val envelopes =
            encodedBlobs.map { blob ->
                app.goke.core.util.MintJson
                    .decodeFromString(SyncEnvelope.serializer(), blob.toString(Charsets.UTF_8))
            }
        assertEquals(setOf(batchKey.saltBase64), envelopes.map { it.salt }.toSet())
        assertEquals(payloads.size, envelopes.map { it.nonce }.toSet().size)
        for (env in envelopes) {
            assertEquals(SyncEnvelope.FORMAT, env.format)
            assertEquals(SyncEnvelope.VERSION, env.version)
            assertTrue(env.encrypted)
            assertEquals(SyncEnvelope.KDF_PBKDF2_SHA256, env.kdf)
            assertEquals(iterations, env.iterations)
            assertEquals(SyncEnvelope.CIPHER_AES_256_GCM, env.cipher)
            assertEquals(SyncEnvelope.SALT_BYTES, Base64.getDecoder().decode(env.salt).size)
            assertEquals(SyncEnvelope.NONCE_BYTES, Base64.getDecoder().decode(env.nonce).size)
        }

        // Standard decodeAttachmentBlob (no cache) decodes every blob cleanly
        payloads.zip(encodedBlobs).forEach { (plain, blob) ->
            assertArrayEquals(plain, SyncCrypto.decodeAttachmentBlob(blob, passphrase))
        }

        // Per-sync key cache reuses derived key for shared salt and caches distinct salts separately
        val keyCache = ConcurrentHashMap<Pair<String, Int>, SecretKeySpec>()
        payloads.zip(encodedBlobs).forEach { (plain, blob) ->
            assertArrayEquals(plain, SyncCrypto.decodeAttachmentBlob(blob, passphrase, keyCache))
        }
        assertEquals(1, keyCache.size)

        val distinctPlain = "distinct-salt-blob".toByteArray(Charsets.UTF_8)
        val distinctBlob = SyncCrypto.encodeAttachmentBlob(distinctPlain, passphrase, iterations = iterations)
        assertArrayEquals(distinctPlain, SyncCrypto.decodeAttachmentBlob(distinctBlob, passphrase, keyCache))
        assertEquals(2, keyCache.size)

        val missingPassErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.deriveBatchKey("", iterations = iterations)
            }
        assertEquals(SyncCryptoErrorCode.PASSPHRASE_REQUIRED, missingPassErr.code)

        val oversized = ByteArray((app.goke.core.model.MAX_ATTACHMENT_BYTES + 1L).toInt())
        val oversizedErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.encodeAttachmentBlobToStream(oversized, batchKey, ByteArrayOutputStream())
            }
        assertEquals(SyncCryptoErrorCode.INVALID_PAYLOAD, oversizedErr.code)
    }

    @Test
    fun `syncAttachments parallelizes uploads downloads and orphan deletes within maxConcurrency`() =
        runBlocking {
            val remoteDir = "https://dav.example.com/goke-sync/attachments/"
            val config =
                WebDavConfig(
                    serverUrl = "https://dav.example.com",
                    username = "u",
                    password = "p",
                    passphrase = "parallel-sync-pass",
                )
            val remoteFiles = ConcurrentHashMap<String, ByteArray>()
            val localStore = ConcurrentHashMap<String, ByteArray>()

            val uploadCount = 8
            val downloadCount = 8
            val orphanCount = 8
            val attachments = mutableListOf<Attachment>()

            for (i in 0 until uploadCount) {
                val file = "up-$i.bin"
                attachments += Attachment(name = file, mime = "application/octet-stream", file = file)
                localStore[file] = "upload-payload-$i".toByteArray(Charsets.UTF_8)
            }

            val remoteBatchKey = SyncCrypto.deriveBatchKey(config.passphrase, iterations = 10_000)
            val expectedDownloads = mutableMapOf<String, ByteArray>()
            for (i in 0 until downloadCount) {
                val file = "down-$i.bin"
                attachments += Attachment(name = file, mime = "application/octet-stream", file = file)
                val plain = "download-payload-$i".toByteArray(Charsets.UTF_8)
                expectedDownloads[file] = plain
                val out = ByteArrayOutputStream()
                if (i == 0) {
                    SyncCrypto.encodeAttachmentBlobToStream(plain, config.passphrase, out, iterations = 10_000)
                } else {
                    SyncCrypto.encodeAttachmentBlobToStream(plain, remoteBatchKey, out)
                }
                remoteFiles["$remoteDir$file.enc"] = out.toByteArray()
            }
            for (i in 0 until orphanCount) {
                val file = "orphan-$i.bin"
                remoteFiles["$remoteDir$file.enc"] = "orphan".toByteArray(Charsets.UTF_8)
            }

            val inFlight = AtomicInteger(0)
            val maxInFlight = AtomicInteger(0)
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        if (request.method in setOf("PUT", "GET", "DELETE")) {
                            val active = inFlight.incrementAndGet()
                            maxInFlight.accumulateAndGet(active, ::maxOf)
                            try {
                                Thread.sleep(35)
                                return handleRequest(request)
                            } finally {
                                inFlight.decrementAndGet()
                            }
                        }
                        return handleRequest(request)
                    }

                    private fun handleRequest(request: WebDavHttpRequest): WebDavHttpResponse =
                        when (request.method) {
                            "PROPFIND" -> {
                                val items =
                                    remoteFiles.keys.sorted().joinToString("\n") { path ->
                                        "<d:response><d:href>$path</d:href></d:response>"
                                    }
                                val xml = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">$items</d:multistatus>"""
                                WebDavHttpResponse(207, emptyMap(), xml.toByteArray(Charsets.UTF_8))
                            }

                            "MKCOL" -> {
                                WebDavHttpResponse(201)
                            }

                            "PUT" -> {
                                remoteFiles[request.url] = request.body ?: ByteArray(0)
                                WebDavHttpResponse(201)
                            }

                            "GET" -> {
                                val data = remoteFiles[request.url]
                                if (data != null) WebDavHttpResponse(200, emptyMap(), data) else WebDavHttpResponse(404)
                            }

                            "DELETE" -> {
                                remoteFiles.remove(request.url)
                                WebDavHttpResponse(204)
                            }

                            else -> {
                                WebDavHttpResponse(405)
                            }
                        }
                }

            val snap = Snapshot(tasks = listOf(Task(id = "t-attach", title = "Files", attachments = attachments, updatedAt = 1000L)))
            val client = WebDavClient(transport)
            val summary =
                client.syncAttachments(
                    config = config,
                    snapshot = snap,
                    hasLocal = { localStore.containsKey(it) },
                    readLocal = { localStore[it] },
                    writeLocal = { k, v ->
                        localStore[k] = v
                        true
                    },
                    maxConcurrency = 4,
                )

            assertEquals(uploadCount, summary.uploaded)
            assertEquals(downloadCount, summary.downloaded)
            assertEquals(orphanCount, summary.deletedRemote)
            assertEquals(0, summary.failedTransfers)
            assertNull(summary.lastError)
            assertTrue(maxInFlight.get() > 1, "Expected parallel in-flight transfers (>1), got ${maxInFlight.get()}")
            assertTrue(maxInFlight.get() <= 4, "Expected bounded concurrency (<=4), got ${maxInFlight.get()}")

            // Verify all uploaded blobs share one batch salt, have unique nonces, and decode cleanly
            val uploadedSalts = mutableSetOf<String>()
            val uploadedNonces = mutableSetOf<String>()
            for (i in 0 until uploadCount) {
                val file = "up-$i.bin"
                val blob = remoteFiles["$remoteDir$file.enc"]
                assertNotNull(blob)
                val env =
                    app.goke.core.util.MintJson
                        .decodeFromString(SyncEnvelope.serializer(), blob!!.toString(Charsets.UTF_8))
                uploadedSalts += env.salt
                uploadedNonces += env.nonce
                assertArrayEquals("upload-payload-$i".toByteArray(Charsets.UTF_8), SyncCrypto.decodeAttachmentBlob(blob, config.passphrase))
            }
            assertEquals(1, uploadedSalts.size)
            assertEquals(uploadCount, uploadedNonces.size)

            // Verify downloads and orphan deletions
            for ((file, expectedBytes) in expectedDownloads) {
                assertArrayEquals(expectedBytes, localStore[file])
            }
            for (i in 0 until orphanCount) {
                assertFalse(remoteFiles.containsKey("${remoteDir}orphan-$i.bin.enc"))
            }
        }

    @Test
    fun `syncAttachments isolates partial failures and merges counts and lastError deterministically`() =
        runBlocking {
            val remoteDir = "https://dav.example.com/goke-sync/attachments/"
            val config =
                WebDavConfig(
                    serverUrl = "https://dav.example.com",
                    username = "u",
                    password = "p",
                    passphrase = "partial-failure-pass",
                )
            val remoteFiles = ConcurrentHashMap<String, ByteArray>()
            val localStore = ConcurrentHashMap<String, ByteArray>()
            val attachments = mutableListOf<Attachment>()

            for (i in 0 until 6) {
                val file = "up-$i.bin"
                attachments += Attachment(name = file, mime = "application/octet-stream", file = file)
                localStore[file] = "up-$i".toByteArray(Charsets.UTF_8)
            }
            val batchKey = SyncCrypto.deriveBatchKey(config.passphrase, iterations = 10_000)
            for (i in 0 until 4) {
                val file = "down-$i.bin"
                attachments += Attachment(name = file, mime = "application/octet-stream", file = file)
                val out = ByteArrayOutputStream()
                SyncCrypto.encodeAttachmentBlobToStream("down-$i".toByteArray(Charsets.UTF_8), batchKey, out)
                remoteFiles["$remoteDir$file.enc"] = out.toByteArray()
            }
            for (i in 0 until 4) {
                val file = "orphan-$i.bin"
                remoteFiles["$remoteDir$file.enc"] = "orphan".toByteArray(Charsets.UTF_8)
            }

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when (request.method) {
                            "PROPFIND" -> {
                                val items =
                                    remoteFiles.keys.sorted().joinToString("\n") { path ->
                                        "<d:response><d:href>$path</d:href></d:response>"
                                    }
                                val xml = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">$items</d:multistatus>"""
                                WebDavHttpResponse(207, emptyMap(), xml.toByteArray(Charsets.UTF_8))
                            }

                            "PUT" -> {
                                when {
                                    request.url.endsWith("up-2.bin.enc") -> {
                                        Thread.sleep(30)
                                        WebDavHttpResponse(500)
                                    }

                                    request.url.endsWith("up-4.bin.enc") -> {
                                        WebDavHttpResponse(429)
                                    }

                                    else -> {
                                        remoteFiles[request.url] = request.body ?: ByteArray(0)
                                        WebDavHttpResponse(201)
                                    }
                                }
                            }

                            "GET" -> {
                                if (request.url.endsWith("down-1.bin.enc")) {
                                    WebDavHttpResponse(503)
                                } else {
                                    val data = remoteFiles[request.url]
                                    if (data != null) WebDavHttpResponse(200, emptyMap(), data) else WebDavHttpResponse(404)
                                }
                            }

                            "DELETE" -> {
                                if (request.url.endsWith("orphan-3.bin.enc")) {
                                    WebDavHttpResponse(500)
                                } else {
                                    remoteFiles.remove(request.url)
                                    WebDavHttpResponse(204)
                                }
                            }

                            else -> {
                                WebDavHttpResponse(405)
                            }
                        }
                }

            val snap = Snapshot(tasks = listOf(Task(id = "t-partial", title = "Partial", attachments = attachments, updatedAt = 1000L)))
            val summary =
                WebDavClient(transport).syncAttachments(
                    config = config,
                    snapshot = snap,
                    hasLocal = { localStore.containsKey(it) },
                    readLocal = { localStore[it] },
                    writeLocal = { k, v ->
                        localStore[k] = v
                        true
                    },
                    maxConcurrency = 4,
                )

            assertEquals(4, summary.uploaded)
            assertEquals(3, summary.downloaded)
            assertEquals(3, summary.deletedRemote)
            assertEquals(4, summary.failedTransfers)
            val err = summary.lastError as? WebDavException
            assertNotNull(err)
            assertEquals(WebDavErrorCode.SERVER_ERROR, err?.code)
            assertEquals(500, err?.statusCode)
        }

    @Test
    fun `syncAttachments propagates cancellation and stops queued transfers`() =
        runBlocking {
            val config =
                WebDavConfig(
                    serverUrl = "https://dav.example.com",
                    username = "u",
                    password = "p",
                    passphrase = "cancel-sync-pass",
                )
            val totalFiles = 12
            val localStore = ConcurrentHashMap<String, ByteArray>()
            val attachments =
                (0 until totalFiles).map { i ->
                    val file = "cancel-$i.bin"
                    localStore[file] = "payload-$i".toByteArray(Charsets.UTF_8)
                    Attachment(name = file, mime = "application/octet-stream", file = file)
                }

            val startedPuts = AtomicInteger(0)
            val firstBatchStarted = CountDownLatch(2)
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when (request.method) {
                            "PROPFIND" -> {
                                WebDavHttpResponse(404)
                            }

                            "MKCOL" -> {
                                WebDavHttpResponse(201)
                            }

                            "PUT" -> {
                                startedPuts.incrementAndGet()
                                firstBatchStarted.countDown()
                                Thread.sleep(150)
                                WebDavHttpResponse(201)
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                }

            val snap = Snapshot(tasks = listOf(Task(id = "t-cancel", title = "Cancel", attachments = attachments, updatedAt = 1000L)))
            val deferred =
                async(Dispatchers.Default) {
                    WebDavClient(transport).syncAttachments(
                        config = config,
                        snapshot = snap,
                        hasLocal = { localStore.containsKey(it) },
                        readLocal = { localStore[it] },
                        writeLocal = { _, _ -> true },
                        maxConcurrency = 2,
                    )
                }

            assertTrue(firstBatchStarted.await(5, TimeUnit.SECONDS), "Expected initial batch of PUTs to start")
            deferred.cancel()
            assertThrows(CancellationException::class.java) {
                runBlocking { deferred.await() }
            }
            assertTrue(startedPuts.get() < totalFiles, "Expected cancellation to skip queued PUTs, started=${startedPuts.get()}")
        }

    @Tag("benchmark")
    @Test
    fun `benchmark syncAttachments compares maxConcurrency 1 vs 4`() =
        runBlocking {
            val fileCount = 16
            val payloadSize = 128 * 1024
            val simulatedRttMs = 50L
            val config =
                WebDavConfig(
                    serverUrl = "https://dav.example.com",
                    username = "u",
                    password = "p",
                    passphrase = "benchmark-attachment-pass",
                )
            val localStore = HashMap<String, ByteArray>(fileCount)
            val attachments =
                (0 until fileCount).map { i ->
                    val file = "bench-$i.bin"
                    localStore[file] = ByteArray(payloadSize) { ((it + i) and 0xFF).toByte() }
                    Attachment(name = file, mime = "application/octet-stream", file = file)
                }
            val snap = Snapshot(tasks = listOf(Task(id = "t-bench", title = "Bench", attachments = attachments, updatedAt = 1000L)))

            fun buildTransport(): WebDavTransport {
                val remote = ConcurrentHashMap<String, ByteArray>()
                return object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when (request.method) {
                            "PROPFIND" -> {
                                WebDavHttpResponse(404)
                            }

                            "MKCOL" -> {
                                WebDavHttpResponse(201)
                            }

                            "PUT" -> {
                                Thread.sleep(simulatedRttMs)
                                remote[request.url] = request.body ?: ByteArray(0)
                                WebDavHttpResponse(201)
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                }
            }

            val seqStart = System.nanoTime()
            val seqSummary =
                WebDavClient(buildTransport()).syncAttachments(
                    config = config,
                    snapshot = snap,
                    hasLocal = { it in localStore },
                    readLocal = { localStore[it] },
                    writeLocal = { _, _ -> true },
                    maxConcurrency = 1,
                )
            val seqMs = (System.nanoTime() - seqStart) / 1_000_000.0

            val parStart = System.nanoTime()
            val parSummary =
                WebDavClient(buildTransport()).syncAttachments(
                    config = config,
                    snapshot = snap,
                    hasLocal = { it in localStore },
                    readLocal = { localStore[it] },
                    writeLocal = { _, _ -> true },
                    maxConcurrency = 4,
                )
            val parMs = (System.nanoTime() - parStart) / 1_000_000.0

            assertEquals(fileCount, seqSummary.uploaded)
            assertEquals(0, seqSummary.failedTransfers)
            assertEquals(fileCount, parSummary.uploaded)
            assertEquals(0, parSummary.failedTransfers)
            println(
                "WebDavClient.syncAttachments benchmark ($fileCount x ${payloadSize / 1024} KiB, ${simulatedRttMs}ms RTT): " +
                    "maxConcurrency=1: ${"%.2f".format(seqMs)}ms vs maxConcurrency=4: ${"%.2f".format(parMs)}ms " +
                    "(speedup=${"%.2f".format(seqMs / parMs)}x)",
            )
            assertTrue(parMs < seqMs, "Expected maxConcurrency=4 (${parMs}ms) to be faster than maxConcurrency=1 (${seqMs}ms)")
        }

    @Test
    fun `writeRollingBackup skips PROPFIND when backups folder exists and prunes stale backups`() {
        val seen = mutableListOf<Triple<String, String, String?>>()
        val existingBackupsXml =
            """
            <d:multistatus xmlns:d="DAV:">
              <d:response><d:href>/goke-sync/backups/backup-20260905-100000.json</d:href></d:response>
              <d:response><d:href>/goke-sync/backups/backup-20260904-100000.json</d:href></d:response>
              <d:response><d:href>/goke-sync/backups/backup-20260903-100000.json</d:href></d:response>
            </d:multistatus>
            """.trimIndent()
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    seen += Triple(request.method, request.url, request.headers["Depth"])
                    return when {
                        request.method == "PUT" -> {
                            WebDavHttpResponse(201)
                        }

                        request.method == "PROPFIND" && request.headers["Depth"] == "1" -> {
                            WebDavHttpResponse(207, body = existingBackupsXml.toByteArray(Charsets.UTF_8))
                        }

                        request.method == "DELETE" -> {
                            WebDavHttpResponse(204)
                        }

                        else -> {
                            WebDavHttpResponse(200)
                        }
                    }
                }
            }
        val client = WebDavClient(transport = transport)
        val config = WebDavConfig("https://dav.example.com", "u", "p", remoteBackupKeep = 2)
        val payload = """{"ok":true}""".toByteArray(Charsets.UTF_8)

        client.writeRollingBackup(config, payload, nowMillis = 1_788_602_400_000L)

        assertEquals(
            listOf(
                Triple("PUT", "https://dav.example.com/goke-sync/backups/backup-20260905-100000.json", null),
                Triple("PROPFIND", "https://dav.example.com/goke-sync/backups/", "1"),
                Triple("DELETE", "https://dav.example.com/goke-sync/backups/backup-20260903-100000.json", null),
            ),
            seen,
        )
    }

    @Test
    fun `writeRollingBackup creates backups collection on 404 or 409 and prunes stale backups`() {
        val existingBackupsXml =
            """
            <d:multistatus xmlns:d="DAV:">
              <d:response><d:href>/goke-sync/backups/backup-20260905-100000.json</d:href></d:response>
              <d:response><d:href>/goke-sync/backups/backup-20260904-100000.json</d:href></d:response>
              <d:response><d:href>/goke-sync/backups/backup-20260903-100000.json</d:href></d:response>
            </d:multistatus>
            """.trimIndent()

        for (missingStatus in listOf(404, 409)) {
            val seen = mutableListOf<Triple<String, String, String?>>()
            var putAttempts = 0
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        seen += Triple(request.method, request.url, request.headers["Depth"])
                        return when {
                            request.method == "PUT" -> {
                                putAttempts++
                                if (putAttempts == 1) WebDavHttpResponse(missingStatus) else WebDavHttpResponse(201)
                            }

                            request.method == "PROPFIND" && request.headers["Depth"] == "0" -> {
                                WebDavHttpResponse(404)
                            }

                            request.method == "MKCOL" -> {
                                WebDavHttpResponse(201)
                            }

                            request.method == "PROPFIND" && request.headers["Depth"] == "1" -> {
                                WebDavHttpResponse(207, body = existingBackupsXml.toByteArray(Charsets.UTF_8))
                            }

                            request.method == "DELETE" -> {
                                WebDavHttpResponse(204)
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                    }
                }
            val client = WebDavClient(transport = transport)
            val config = WebDavConfig("https://dav.example.com", "u", "p", remoteBackupKeep = 2)
            client.writeRollingBackup(config, """{"ok":true}""".toByteArray(Charsets.UTF_8), nowMillis = 1_788_602_400_000L)

            assertEquals(
                listOf(
                    Triple("PUT", "https://dav.example.com/goke-sync/backups/backup-20260905-100000.json", null),
                    Triple("PROPFIND", "https://dav.example.com/goke-sync/backups/", "0"),
                    Triple("MKCOL", "https://dav.example.com/goke-sync/backups/", null),
                    Triple("PUT", "https://dav.example.com/goke-sync/backups/backup-20260905-100000.json", null),
                    Triple("PROPFIND", "https://dav.example.com/goke-sync/backups/", "1"),
                    Triple("DELETE", "https://dav.example.com/goke-sync/backups/backup-20260903-100000.json", null),
                ),
                seen,
            )
        }
    }

    @Test
    fun `sync invokes onUploadedPayload after main PUT succeeds without inline backup`() {
        var putBody: ByteArray? = null
        val seenMethods = mutableListOf<String>()
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    seenMethods += request.method
                    return when (request.method) {
                        "PROPFIND" -> {
                            WebDavHttpResponse(207)
                        }

                        "GET" -> {
                            WebDavHttpResponse(404)
                        }

                        "PUT" -> {
                            putBody = request.body
                            WebDavHttpResponse(201, mapOf("ETag" to "\"v1\""))
                        }

                        else -> {
                            WebDavHttpResponse(200)
                        }
                    }
                }
            }
        val client = WebDavClient(transport = transport, clock = { 12_345L })
        val config = WebDavConfig("https://dav.example.com", "u", "p", remoteBackupKeep = 3)
        var capturedPayload: ByteArray? = null
        var capturedTime: Long? = null

        val outcome =
            client.sync(
                config = config,
                localProvider = { sampleBundle().snapshot to emptyList() },
                onApplyRemote = {},
                shouldWriteRemoteBackup = false,
                onUploadedPayload = { bytes, ts ->
                    capturedPayload = bytes
                    capturedTime = ts
                },
            )

        assertFalse(outcome.remoteBackupCreated)
        assertEquals(listOf("PROPFIND", "GET", "PUT"), seenMethods)
        assertNotNull(capturedPayload)
        assertArrayEquals(putBody, capturedPayload)
        assertEquals(12_345L, capturedTime)
    }

    @Test
    fun `encodeAttachmentBlobFromStream and decodeAttachmentBlobToStream round-trip multi-chunk payloads and out-of-order JSON`() {
        val plain = ByteArray(200_003) { ((it * 73 + 19) and 0xFF).toByte() }
        val passphrase = "streaming-multi-chunk-pass"
        val iterations = 10_000

        val encodedOut = ByteArrayOutputStream()
        SyncCrypto.encodeAttachmentBlobFromStream(plain.inputStream(), passphrase, encodedOut, iterations = iterations)
        val encodedBytes = encodedOut.toByteArray()
        assertEquals(SyncCrypto.encodedAttachmentBlobLength(plain.size.toLong(), iterations), encodedBytes.size.toLong())

        // Cross-check compatibility with existing decodeAttachmentBlob and streaming decodeAttachmentBlobToStream
        assertArrayEquals(plain, SyncCrypto.decodeAttachmentBlob(encodedBytes, passphrase))

        val decodedOut = ByteArrayOutputStream()
        val decodedLen = SyncCrypto.decodeAttachmentBlobToStream(encodedBytes.inputStream(), passphrase, decodedOut)
        assertEquals(plain.size.toLong(), decodedLen)
        assertArrayEquals(plain, decodedOut.toByteArray())

        // Out-of-order JSON with ciphertext before salt/nonce/format/encrypted, \/ escapes, and unknown keys
        val env =
            app.goke.core.util.MintJson
                .decodeFromString(SyncEnvelope.serializer(), encodedBytes.toString(Charsets.UTF_8))
        val escapedCiphertext = env.ciphertext.replace("/", "\\/")
        val reorderedJson =
            """{
                "extra": {"nested": [1, true, null, "ok"]},
                "ciphertext": "$escapedCiphertext",
                "nonce": "${env.nonce}",
                "salt": "${env.salt}",
                "cipher": "${env.cipher}",
                "kdf": "${env.kdf}",
                "iterations": ${env.iterations},
                "version": ${env.version},
                "encrypted": true,
                "format": "${env.format}"
            }""".toByteArray(Charsets.UTF_8)
        val reorderedOut = ByteArrayOutputStream()
        val reorderedLen = SyncCrypto.decodeAttachmentBlobToStream(reorderedJson.inputStream(), passphrase, reorderedOut)
        assertEquals(plain.size.toLong(), reorderedLen)
        assertArrayEquals(plain, reorderedOut.toByteArray())
    }

    @Test
    fun `streaming attachment crypto rejects corrupted GCM tag, wrong passphrase, and oversized streams`() {
        val plain = ByteArray(131_077) { ((it * 13) and 0xFF).toByte() }
        val passphrase = "tag-check-passphrase"
        val iterations = 10_000

        val encodedOut = ByteArrayOutputStream()
        SyncCrypto.encodeAttachmentBlobFromStream(plain.inputStream(), passphrase, encodedOut, iterations = iterations)
        val encoded = encodedOut.toByteArray()

        // Corrupt last byte of ciphertext (inside 16-byte GCM authentication tag)
        val env =
            app.goke.core.util.MintJson
                .decodeFromString(SyncEnvelope.serializer(), encoded.toString(Charsets.UTF_8))
        val rawCt = Base64.getDecoder().decode(env.ciphertext)
        rawCt[rawCt.lastIndex] = (rawCt[rawCt.lastIndex].toInt() xor 0xFF).toByte()
        val tamperedJson =
            app.goke.core.util.MintJson
                .encodeToString(SyncEnvelope.serializer(), env.copy(ciphertext = Base64.getEncoder().encodeToString(rawCt)))
                .toByteArray(Charsets.UTF_8)

        val badTagErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.decodeAttachmentBlobToStream(tamperedJson.inputStream(), passphrase, ByteArrayOutputStream())
            }
        assertEquals(SyncCryptoErrorCode.WRONG_PASSPHRASE_OR_CORRUPTED, badTagErr.code)

        val wrongPassErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.decodeAttachmentBlobToStream(encoded.inputStream(), "wrong-pass", ByteArrayOutputStream())
            }
        assertEquals(SyncCryptoErrorCode.WRONG_PASSPHRASE_OR_CORRUPTED, wrongPassErr.code)

        // Streaming upload rejects > MAX_ATTACHMENT_BYTES without allocating full payload
        val oversizedStream =
            object : java.io.InputStream() {
                private var remaining = app.goke.core.model.MAX_ATTACHMENT_BYTES + 1L

                override fun read(): Int {
                    if (remaining <= 0L) return -1
                    remaining--
                    return 0x41
                }

                override fun read(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ): Int {
                    if (remaining <= 0L) return -1
                    val toRead = minOf(len.toLong(), remaining).toInt()
                    b.fill(0x41, off, off + toRead)
                    remaining -= toRead.toLong()
                    return toRead
                }
            }
        val discardOut =
            object : java.io.OutputStream() {
                override fun write(b: Int) = Unit

                override fun write(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ) = Unit
            }
        val oversizedUploadErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.encodeAttachmentBlobFromStream(oversizedStream, passphrase, discardOut, iterations = iterations)
            }
        assertEquals(SyncCryptoErrorCode.INVALID_PAYLOAD, oversizedUploadErr.code)

        // Streaming download rejects ciphertext Base64 exceeding MAX_ATTACHMENT_BASE64_CHARS
        val prefix =
            """{"format":"${SyncEnvelope.FORMAT}","version":${SyncEnvelope.VERSION},"encrypted":true,"kdf":"${SyncEnvelope.KDF_PBKDF2_SHA256}","iterations":$iterations,"salt":"${env.salt}","cipher":"${SyncEnvelope.CIPHER_AES_256_GCM}","nonce":"${env.nonce}","ciphertext":""""
                .toByteArray(Charsets.US_ASCII)
        val oversizedDownloadStream =
            object : java.io.InputStream() {
                private var prefixIdx = 0
                private var emittedB64 = 0L
                private val totalB64 = (((app.goke.core.model.MAX_ATTACHMENT_BYTES + 16L + 2L) / 3L) * 4L) + 4L

                override fun read(): Int {
                    if (prefixIdx < prefix.size) return prefix[prefixIdx++].toInt() and 0xFF
                    if (emittedB64 < totalB64) {
                        emittedB64++
                        return 'A'.code
                    }
                    return -1
                }

                override fun read(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ): Int {
                    if (prefixIdx < prefix.size) {
                        val n = minOf(len, prefix.size - prefixIdx)
                        System.arraycopy(prefix, prefixIdx, b, off, n)
                        prefixIdx += n
                        return n
                    }
                    if (emittedB64 >= totalB64) return -1
                    val n = minOf(len.toLong(), totalB64 - emittedB64).toInt()
                    b.fill('A'.code.toByte(), off, off + n)
                    emittedB64 += n.toLong()
                    return n
                }
            }
        val oversizedDownloadErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.decodeAttachmentBlobToStream(oversizedDownloadStream, passphrase, discardOut)
            }
        assertEquals(SyncCryptoErrorCode.INVALID_PAYLOAD, oversizedDownloadErr.code)
    }

    @Test
    fun `syncAttachments streaming reports missingRemote and enforces byte-budget and download concurrency`() =
        runBlocking {
            val remoteDir = "https://dav.example.com/goke-sync/attachments/"
            val config =
                WebDavConfig(
                    serverUrl = "https://dav.example.com",
                    username = "u",
                    password = "p",
                    passphrase = "bounded-stream-pass",
                )
            val remoteFiles = ConcurrentHashMap<String, ByteArray>()
            val localFiles = ConcurrentHashMap<String, ByteArray>()

            val up1 = ByteArray(160 * 1024) { 1 }
            val up2 = ByteArray(160 * 1024) { 2 }
            localFiles["up-1.bin"] = up1
            localFiles["up-2.bin"] = up2

            val batchKey = SyncCrypto.deriveBatchKey(config.passphrase, iterations = 10_000)
            for (i in 1..3) {
                val out = ByteArrayOutputStream()
                SyncCrypto.encodeAttachmentBlobFromStream("dl-$i".toByteArray(Charsets.UTF_8).inputStream(), batchKey, out)
                remoteFiles["${remoteDir}dl-$i.bin.enc"] = out.toByteArray()
            }

            val attachments =
                listOf(
                    Attachment("up-1.bin", "application/octet-stream", "up-1.bin"),
                    Attachment("up-2.bin", "application/octet-stream", "up-2.bin"),
                    Attachment("dl-1.bin", "application/octet-stream", "dl-1.bin"),
                    Attachment("dl-2.bin", "application/octet-stream", "dl-2.bin"),
                    Attachment("dl-3.bin", "application/octet-stream", "dl-3.bin"),
                    Attachment("gone.pdf", "application/pdf", "gone.pdf"),
                )

            val putInFlight = AtomicInteger(0)
            val maxPutInFlight = AtomicInteger(0)
            val getInFlight = AtomicInteger(0)
            val maxGetInFlight = AtomicInteger(0)
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when (request.method) {
                            "PROPFIND" -> {
                                val items =
                                    remoteFiles.keys.sorted().joinToString("\n") { path ->
                                        "<d:response><d:href>$path</d:href></d:response>"
                                    }
                                val xml = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">$items</d:multistatus>"""
                                WebDavHttpResponse(207, emptyMap(), xml.toByteArray(Charsets.UTF_8))
                            }

                            "PUT" -> {
                                val active = putInFlight.incrementAndGet()
                                maxPutInFlight.accumulateAndGet(active, ::maxOf)
                                try {
                                    Thread.sleep(40)
                                    remoteFiles[request.url] = request.body ?: ByteArray(0)
                                    WebDavHttpResponse(201)
                                } finally {
                                    putInFlight.decrementAndGet()
                                }
                            }

                            "GET" -> {
                                val active = getInFlight.incrementAndGet()
                                maxGetInFlight.accumulateAndGet(active, ::maxOf)
                                try {
                                    Thread.sleep(40)
                                    val data = remoteFiles[request.url]
                                    if (data != null) WebDavHttpResponse(200, emptyMap(), data) else WebDavHttpResponse(404)
                                } finally {
                                    getInFlight.decrementAndGet()
                                }
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                }

            val snap = Snapshot(tasks = listOf(Task(id = "t-stream", title = "Stream", attachments = attachments, updatedAt = 1000L)))
            val summary =
                WebDavClient(transport).syncAttachments(
                    config = config,
                    snapshot = snap,
                    hasLocal = { localFiles.containsKey(it) },
                    openLocal = { name ->
                        localFiles[name]?.let { bytes ->
                            LocalAttachmentInput(sizeBytes = bytes.size.toLong()) { bytes.inputStream() }
                        }
                    },
                    writeLocalStream = { name, write ->
                        val out = ByteArrayOutputStream()
                        write(out)
                        localFiles[name] = out.toByteArray()
                        true
                    },
                    maxConcurrency = 4,
                    maxDownloadConcurrency = 1,
                    maxInFlightBytes = 200L * 1024L,
                )

            assertEquals(2, summary.uploaded)
            assertEquals(3, summary.downloaded)
            assertEquals(0, summary.failedTransfers)
            assertEquals(setOf("gone.pdf"), summary.missingRemote)
            assertEquals(1, maxPutInFlight.get(), "Byte budget (200 KiB) must serialize 160 KiB uploads")
            assertEquals(1, maxGetInFlight.get(), "maxDownloadConcurrency=1 must serialize downloads")
            assertArrayEquals("dl-1".toByteArray(Charsets.UTF_8), localFiles["dl-1.bin"])
            assertArrayEquals("dl-2".toByteArray(Charsets.UTF_8), localFiles["dl-2.bin"])
            assertArrayEquals("dl-3".toByteArray(Charsets.UTF_8), localFiles["dl-3.bin"])
        }

    @Test
    fun `listRemoteBackups parses UTC timestampMillis and per-response getcontentlength sizeBytes gracefully`() {
        val propfindXml =
            """
            <d:multistatus xmlns:d="DAV:" xmlns:lp1="DAV:">
              <d:response>
                <d:href>/goke-sync/backups/</d:href>
                <d:propstat>
                  <d:prop><d:getcontentlength>0</d:getcontentlength></d:prop>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/goke-sync/backups/backup-20260905-103045.json</d:href>
                <d:propstat>
                  <d:prop><d:getcontentlength>4096</d:getcontentlength></d:prop>
                </d:propstat>
              </d:response>
              <D:response>
                <D:href>/goke-sync/backups/backup-20260904-081500.json</D:href>
                <D:propstat>
                  <D:prop><lp1:getcontentlength> 123456 </lp1:getcontentlength></D:prop>
                </D:propstat>
              </D:response>
              <response>
                <href>/goke-sync/backups/backup-20260903-000000.json</href>
                <propstat>
                  <prop></prop>
                </propstat>
              </response>
              <d:response>
                <d:href>/goke-sync/backups/backup-20260902-235959.json</d:href>
                <d:propstat>
                  <d:prop><d:getcontentlength>not-a-number</d:getcontentlength></d:prop>
                </d:propstat>
              </d:response>
            </d:multistatus>
            """.trimIndent()

        var requestCount = 0
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    requestCount++
                    assertEquals("PROPFIND", request.method)
                    assertEquals("1", request.headers["Depth"])
                    return WebDavHttpResponse(207, body = propfindXml.toByteArray(Charsets.UTF_8))
                }
            }

        val client = WebDavClient(transport = transport)
        val backups = client.listRemoteBackups(WebDavConfig("https://dav.example.com", "u", "p"))

        assertEquals(1, requestCount)
        assertEquals(4, backups.size)

        assertEquals("backup-20260905-103045.json", backups[0].fileName)
        assertEquals(
            LocalDateTime.of(2026, 9, 5, 10, 30, 45).toInstant(ZoneOffset.UTC).toEpochMilli(),
            backups[0].timestampMillis,
        )
        assertEquals(4096L, backups[0].sizeBytes)

        assertEquals("backup-20260904-081500.json", backups[1].fileName)
        assertEquals(
            LocalDateTime.of(2026, 9, 4, 8, 15, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
            backups[1].timestampMillis,
        )
        assertEquals(123456L, backups[1].sizeBytes)

        assertEquals("backup-20260903-000000.json", backups[2].fileName)
        assertEquals(
            LocalDateTime.of(2026, 9, 3, 0, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
            backups[2].timestampMillis,
        )
        assertNull(backups[2].sizeBytes)

        assertEquals("backup-20260902-235959.json", backups[3].fileName)
        assertEquals(
            LocalDateTime.of(2026, 9, 2, 23, 59, 59).toInstant(ZoneOffset.UTC).toEpochMilli(),
            backups[3].timestampMillis,
        )
        assertNull(backups[3].sizeBytes)

        // Backwards-compatible default constructor and invalid timestamp handling
        val legacy = RemoteBackupInfo(fileName = "backup-20260901-000000.json", url = "https://dav.example.com/x")
        assertNull(legacy.timestampMillis)
        assertNull(legacy.sizeBytes)
        assertNull(WebDavClient.parseBackupTimestampMillis("backup-20261399-999999.json"))
        assertNull(WebDavClient.parseBackupTimestampMillis("not-a-backup.json"))
    }

    @Test
    fun `decodeBundle and isEncryptedPayload handle out-of-order headers, unexpected types, and error precedence`() {
        val bundle = sampleBundle()
        val passphrase = "header-probe-passphrase"
        val salt = ByteArray(SyncEnvelope.SALT_BYTES) { (it + 1).toByte() }
        val nonce = ByteArray(SyncEnvelope.NONCE_BYTES) { (0x20 + it).toByte() }
        val env =
            SyncCrypto.encryptBytes(
                bundle.toJson(pretty = false).toByteArray(Charsets.UTF_8),
                passphrase,
                salt,
                nonce,
                iterations = 10_000,
            )

        // Out-of-order header: ciphertext and metadata precede encrypted and format
        val outOfOrderPayload =
            """{"ciphertext":"${env.ciphertext}","nonce":"${env.nonce}","salt":"${env.salt}","iterations":${env.iterations},"cipher":"${env.cipher}","kdf":"${env.kdf}","version":${env.version},"extra":{"nested":[1,true,null,"x"]},"encrypted":true,"format":"${SyncEnvelope.FORMAT}"}"""
                .toByteArray(Charsets.UTF_8)
        assertTrue(SyncCrypto.isEncryptedPayload(outOfOrderPayload))
        assertEquals(bundle, SyncCrypto.decodeBundle(outOfOrderPayload, passphrase))

        // Non-string format and non-boolean encrypted must skip cleanly and not be treated as encrypted
        val unexpectedHeaderPayloads =
            listOf(
                """{"format":123,"encrypted":true,"app":"goke","version":1,"exportedAt":3000,"snapshot":{}}""",
                """{"format":true,"encrypted":true,"app":"goke","version":1,"exportedAt":3000,"snapshot":{}}""",
                """{"format":null,"encrypted":true,"app":"goke","version":1,"exportedAt":3000,"snapshot":{}}""",
                """{"format":{"nested":"goke-webdav-sync"},"encrypted":true,"app":"goke","version":1,"exportedAt":3000,"snapshot":{}}""",
                """{"format":["goke-webdav-sync"],"encrypted":true,"app":"goke","version":1,"exportedAt":3000,"snapshot":{}}""",
                """{"format":"goke-webdav-sync","encrypted":"true","app":"goke","version":1,"exportedAt":3000,"snapshot":{}}""",
                """{"format":"goke-webdav-sync","encrypted":1,"app":"goke","version":1,"exportedAt":3000,"snapshot":{}}""",
                """{"format":"goke-webdav-sync","encrypted":null,"app":"goke","version":1,"exportedAt":3000,"snapshot":{}}""",
                """{"format":"goke-webdav-sync","encrypted":{"flag":true},"app":"goke","version":1,"exportedAt":3000,"snapshot":{}}""",
                """{"format":"goke-webdav-sync","encrypted":[true],"app":"goke","version":1,"exportedAt":3000,"snapshot":{}}""",
            )
        for (raw in unexpectedHeaderPayloads) {
            val bytes = raw.toByteArray(Charsets.UTF_8)
            assertFalse(SyncCrypto.isEncryptedPayload(bytes), "Expected non-encrypted for: $raw")
            val decoded = SyncCrypto.decodeBundle(bytes, passphrase = null)
            assertEquals("goke", decoded.app)
            val encReq =
                assertThrows(SyncCryptoException::class.java) {
                    SyncCrypto.decodeBundle(bytes, passphrase = passphrase)
                }
            assertEquals(SyncCryptoErrorCode.ENCRYPTION_REQUIRED, encReq.code)
        }

        // Malformed JSON must report INVALID_PAYLOAD even when passphrase is configured
        val malformedPayloads =
            listOf(
                "{not-json",
                """{"app":"goke","version":1,"broken":}""",
                """{"app":"goke","version":1,"exportedAt":3000,"snapshot":{}} trailing""",
                """[1, 2, 3]""",
                "",
            )
        for (malformed in malformedPayloads) {
            val bytes = malformed.toByteArray(Charsets.UTF_8)
            assertFalse(SyncCrypto.isEncryptedPayload(bytes))
            val errWithPass =
                assertThrows(SyncCryptoException::class.java) {
                    SyncCrypto.decodeBundle(bytes, passphrase = passphrase)
                }
            assertEquals(SyncCryptoErrorCode.INVALID_PAYLOAD, errWithPass.code, "Payload: $malformed")
        }

        // Encrypted envelope missing required fields must report INVALID_PAYLOAD over PASSPHRASE_REQUIRED
        val incompleteEnvelope =
            """{"format":"goke-webdav-sync","version":1,"encrypted":true}""".toByteArray(Charsets.UTF_8)
        assertTrue(SyncCrypto.isEncryptedPayload(incompleteEnvelope))
        val incompleteErr =
            assertThrows(SyncCryptoException::class.java) {
                SyncCrypto.decodeBundle(incompleteEnvelope, passphrase = null)
            }
        assertEquals(SyncCryptoErrorCode.INVALID_PAYLOAD, incompleteErr.code)
    }

    @Tag("benchmark")
    @Test
    fun `benchmark sync and backup JSON decode without DOM trees`() {
        val semesters =
            (1..6).map { s ->
                Semester(
                    id = "sem-$s",
                    name = "2026 Semester $s",
                    week1Monday = LocalDate.of(2024 + (s / 2), if (s % 2 == 1) 2 else 9, 1),
                    updatedAt = 1_700_000_000_000L + s,
                )
            }
        val courses =
            (1..60).map { i ->
                Course(
                    id = "course-$i",
                    semesterId = "sem-${(i % semesters.size) + 1}",
                    name = "Course $i Data Structures and Systems",
                    teacher = "Prof. Teacher $i",
                    room = "B${100 + i}",
                    dayOfWeek = (i % 5) + 1,
                    startPeriod = ((i % 4) * 2) + 1,
                    endPeriod = ((i % 4) * 2) + 2,
                    weeks = (1..16).toSet(),
                    note = "Lecture notes and lab schedule for course $i",
                    updatedAt = 1_700_000_100_000L + i,
                )
            }
        val exceptions =
            (1..120).map { i ->
                CourseException(
                    id = "ex-$i",
                    courseId = "course-${(i % courses.size) + 1}",
                    week = (i % 16) + 1,
                    type = ExceptionType.CANCEL,
                    updatedAt = 1_700_000_200_000L + i,
                )
            }
        val events =
            (1..200).map { i ->
                Event(
                    id = "ev-$i",
                    title = "Campus Seminar $i",
                    start = LocalDateTime.of(2026, 3, (i % 28) + 1, 9, 0),
                    end = LocalDateTime.of(2026, 3, (i % 28) + 1, 11, 0),
                    location = "Hall ${(i % 10) + 1}",
                    note = "Agenda details for seminar $i",
                    important = i % 5 == 0,
                    updatedAt = 1_700_000_300_000L + i,
                )
            }
        val lists =
            (1..20).map { i ->
                TaskList(id = "list-$i", name = "List $i", updatedAt = 1_700_000_400_000L + i)
            }
        val tasks =
            (1..400).map { i ->
                Task(
                    id = "task-$i",
                    title = "Assignment $i for coursework",
                    note = "Checklist and references for task $i",
                    listId = "list-${(i % lists.size) + 1}",
                    courseId = "course-${(i % courses.size) + 1}",
                    tags = listOf("study", "week-${(i % 16) + 1}"),
                    important = i % 7 == 0,
                    updatedAt = 1_700_000_500_000L + i,
                )
            }
        val focusSessions =
            (1..150).map { i ->
                FocusSession(
                    id = "focus-$i",
                    taskId = "task-${(i % tasks.size) + 1}",
                    courseId = "course-${(i % courses.size) + 1}",
                    startedAt = 1_700_000_600_000L + i * 1_800_000L,
                    endedAt = 1_700_000_600_000L + i * 1_800_000L + 1_500_000L,
                    focusedMinutes = 25,
                    updatedAt = 1_700_000_600_000L + i,
                )
            }
        val templates =
            (1..30).map { i ->
                TaskTemplate(
                    id = "tpl-$i",
                    name = "Template $i",
                    title = "Recurring lab report $i",
                    listId = "list-${(i % lists.size) + 1}",
                    tags = listOf("template"),
                    updatedAt = 1_700_000_700_000L + i,
                )
            }
        val habits =
            (1..20).map { i ->
                Habit(
                    id = "habit-$i",
                    name = "Habit $i",
                    note = "Daily practice $i",
                    updatedAt = 1_700_000_800_000L + i,
                )
            }
        val checkIns =
            (1..500).map { i ->
                HabitCheckIn(
                    id = "checkin-$i",
                    habitId = "habit-${(i % habits.size) + 1}",
                    date = LocalDate.of(2026, 1, 1).plusDays((i % 180).toLong()),
                    amount = 1,
                    updatedAt = 1_700_000_900_000L + i,
                )
            }

        val largeBundle =
            ExportBundle(
                exportedAt = 1_700_001_000_000L,
                snapshot =
                    Snapshot(
                        semesters = semesters,
                        courses = courses,
                        exceptions = exceptions,
                        events = events,
                        tasks = tasks,
                        lists = lists,
                        focusSessions = focusSessions,
                        taskTemplates = templates,
                        habits = habits,
                        habitCheckIns = checkIns,
                    ),
            )
        val plainJson = largeBundle.toJson(pretty = false)
        val plainBytes = plainJson.toByteArray(Charsets.UTF_8)
        val passphrase = "benchmark-sync-passphrase"
        val encryptedBytes = SyncCrypto.encodeBundle(largeBundle, passphrase = passphrase, iterations = 10_000)

        fun legacyExportBundleFromJson(text: String): ExportBundle {
            val root = MintJson.parseToJsonElement(text).jsonObject
            return MintJson.decodeFromJsonElement(ExportBundle.serializer(), root)
        }

        fun legacyDecodeUnencrypted(payload: ByteArray): ExportBundle {
            val text = payload.toString(Charsets.UTF_8)
            val root = MintJson.parseToJsonElement(text).jsonObject
            val format = root["format"]?.jsonPrimitive?.contentOrNull
            val encrypted = root["encrypted"]?.jsonPrimitive?.booleanOrNull == true
            check(!(format == SyncEnvelope.FORMAT && encrypted))
            return legacyExportBundleFromJson(text)
        }

        fun legacyIsEncrypted(payload: ByteArray): Boolean {
            val text = payload.toString(Charsets.UTF_8)
            val root = runCatching { MintJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return false
            return root["format"]?.jsonPrimitive?.contentOrNull == SyncEnvelope.FORMAT &&
                root["encrypted"]?.jsonPrimitive?.booleanOrNull == true
        }

        fun currentThreadAllocatedBytes(): Long {
            val mxBean = ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean ?: return -1L
            return mxBean.getThreadAllocatedBytes(Thread.currentThread().id)
        }

        data class BenchResult(
            val msPerOp: Double,
            val kibPerOp: Double,
        )

        fun measure(
            warmup: Int,
            iters: Int,
            block: () -> Any?,
        ): BenchResult {
            var sink: Any? = null
            repeat(warmup) { sink = block() }
            val allocBefore = currentThreadAllocatedBytes()
            val startNs = System.nanoTime()
            repeat(iters) { sink = block() }
            val elapsedNs = System.nanoTime() - startNs
            val allocAfter = currentThreadAllocatedBytes()
            assertNotNull(sink)
            val msPerOp = (elapsedNs / 1_000_000.0) / iters
            val kibPerOp = if (allocBefore >= 0L && allocAfter >= allocBefore) ((allocAfter - allocBefore) / 1024.0) / iters else -1.0
            return BenchResult(msPerOp = msPerOp, kibPerOp = kibPerOp)
        }

        // Verify parity first
        val expectedBundle = legacyExportBundleFromJson(plainJson)
        assertEquals(expectedBundle, ExportBundle.fromJson(plainJson))
        assertEquals(expectedBundle, SyncCrypto.decodeBundle(plainBytes, passphrase = null))
        assertEquals(expectedBundle, SyncCrypto.decodeBundle(encryptedBytes, passphrase = passphrase))
        assertEquals(legacyIsEncrypted(plainBytes), SyncCrypto.isEncryptedPayload(plainBytes))
        assertEquals(legacyIsEncrypted(encryptedBytes), SyncCrypto.isEncryptedPayload(encryptedBytes))

        val fromJsonBefore = measure(warmup = 5, iters = 30) { legacyExportBundleFromJson(plainJson) }
        val fromJsonAfter = measure(warmup = 5, iters = 30) { ExportBundle.fromJson(plainJson) }

        val decodePlainBefore = measure(warmup = 5, iters = 30) { legacyDecodeUnencrypted(plainBytes) }
        val decodePlainAfter = measure(warmup = 5, iters = 30) { SyncCrypto.decodeBundle(plainBytes, passphrase = null) }

        val probePlainBefore = measure(warmup = 5, iters = 30) { legacyIsEncrypted(plainBytes) }
        val probePlainAfter = measure(warmup = 5, iters = 30) { SyncCrypto.isEncryptedPayload(plainBytes) }

        val probeEncBefore = measure(warmup = 5, iters = 30) { legacyIsEncrypted(encryptedBytes) }
        val probeEncAfter = measure(warmup = 5, iters = 30) { SyncCrypto.isEncryptedPayload(encryptedBytes) }

        val decodeEncAfter = measure(warmup = 2, iters = 10) { SyncCrypto.decodeBundle(encryptedBytes, passphrase = passphrase) }

        println(
            "=== Decode JSON without DOM benchmark (plain=${plainBytes.size / 1024} KiB, encrypted=${encryptedBytes.size / 1024} KiB) ===",
        )
        println(
            "ExportBundle.fromJson:           before=${"%.2f".format(fromJsonBefore.msPerOp)}ms (${"%.0f".format(fromJsonBefore.kibPerOp)} KiB) " +
                "-> after=${"%.2f".format(fromJsonAfter.msPerOp)}ms (${"%.0f".format(fromJsonAfter.kibPerOp)} KiB) " +
                "[${"%.2f".format(fromJsonBefore.msPerOp / fromJsonAfter.msPerOp)}x faster]",
        )
        println(
            "SyncCrypto.decodeBundle(plain):  before=${"%.2f".format(decodePlainBefore.msPerOp)}ms (${"%.0f".format(decodePlainBefore.kibPerOp)} KiB) " +
                "-> after=${"%.2f".format(decodePlainAfter.msPerOp)}ms (${"%.0f".format(decodePlainAfter.kibPerOp)} KiB) " +
                "[${"%.2f".format(decodePlainBefore.msPerOp / decodePlainAfter.msPerOp)}x faster]",
        )
        println(
            "SyncCrypto.isEncrypted(plain):   before=${"%.2f".format(probePlainBefore.msPerOp)}ms (${"%.0f".format(probePlainBefore.kibPerOp)} KiB) " +
                "-> after=${"%.2f".format(probePlainAfter.msPerOp)}ms (${"%.0f".format(probePlainAfter.kibPerOp)} KiB) " +
                "[${"%.2f".format(probePlainBefore.msPerOp / probePlainAfter.msPerOp)}x faster]",
        )
        println(
            "SyncCrypto.isEncrypted(enc):     before=${"%.2f".format(probeEncBefore.msPerOp)}ms (${"%.0f".format(probeEncBefore.kibPerOp)} KiB) " +
                "-> after=${"%.2f".format(probeEncAfter.msPerOp)}ms (${"%.0f".format(probeEncAfter.kibPerOp)} KiB) " +
                "[${"%.2f".format(probeEncBefore.msPerOp / probeEncAfter.msPerOp)}x faster]",
        )
        println(
            "SyncCrypto.decodeBundle(enc):    after=${"%.2f".format(decodeEncAfter.msPerOp)}ms (${"%.0f".format(decodeEncAfter.kibPerOp)} KiB, incl. PBKDF2 10k)",
        )
    }

    @Test
    fun `encodeBundle with SyncDerivedKey generates unique 96-bit nonces without re-running PBKDF2`() {
        SyncCrypto.clearKeyCache()
        val derivations = AtomicInteger(0)
        SyncCrypto.onPbkdf2DerivedForTest = { derivations.incrementAndGet() }
        try {
            val passphrase = "reused-session-passphrase"
            val derivedKey = SyncCrypto.deriveBatchKey(passphrase, iterations = 10_000)
            assertEquals(1, derivations.get())

            val bundle = sampleBundle()
            val encodedPayloads = (1..4).map { SyncCrypto.encodeBundle(bundle, derivedKey) }
            assertEquals(1, derivations.get())

            val envelopes =
                encodedPayloads.map { payload ->
                    MintJson.decodeFromString(SyncEnvelope.serializer(), payload.toString(Charsets.UTF_8))
                }
            assertEquals(setOf(derivedKey.saltBase64), envelopes.map { it.salt }.toSet())
            assertEquals(4, envelopes.map { it.nonce }.toSet().size)
            for (env in envelopes) {
                assertEquals(SyncEnvelope.FORMAT, env.format)
                assertEquals(SyncEnvelope.VERSION, env.version)
                assertTrue(env.encrypted)
                assertEquals(SyncEnvelope.KDF_PBKDF2_SHA256, env.kdf)
                assertEquals(SyncEnvelope.CIPHER_AES_256_GCM, env.cipher)
                assertEquals(10_000, env.iterations)
                assertEquals(SyncEnvelope.NONCE_BYTES, Base64.getDecoder().decode(env.nonce).size)
            }

            // Decoding all 4 payloads with the same salt/passphrase only derives once and hits the decrypt cache on subsequent calls
            encodedPayloads.forEach { payload ->
                assertEquals(bundle, SyncCrypto.decodeBundle(payload, passphrase))
            }
            assertEquals(2, derivations.get())
        } finally {
            SyncCrypto.onPbkdf2DerivedForTest = null
            SyncCrypto.clearKeyCache()
        }
    }

    @Test
    fun `bounded decrypt key cache enforces LRU eviction, passphrase isolation, and clearKeyCache`() {
        SyncCrypto.clearKeyCache()
        val derivations = AtomicInteger(0)
        SyncCrypto.onPbkdf2DerivedForTest = { derivations.incrementAndGet() }
        try {
            val bundle = sampleBundle()
            val passphraseA = "cache-passphrase-A"
            val passphraseB = "cache-passphrase-B"
            val payloadA = SyncCrypto.encodeBundle(bundle, passphraseA, iterations = 10_000)

            // Reset after setup encode
            derivations.set(0)

            // First decode derives once; second decode hits the cache
            assertEquals(bundle, SyncCrypto.decodeBundle(payloadA, passphraseA))
            assertEquals(1, derivations.get())
            assertEquals(1, SyncCrypto.keyCacheSizeForTest())

            assertEquals(bundle, SyncCrypto.decodeBundle(payloadA, passphraseA))
            assertEquals(1, derivations.get())

            // Different passphrase with same salt must NOT hit cached key for passphraseA
            val wrongErr =
                assertThrows(SyncCryptoException::class.java) {
                    SyncCrypto.decodeBundle(payloadA, passphraseB)
                }
            assertEquals(SyncCryptoErrorCode.WRONG_PASSPHRASE_OR_CORRUPTED, wrongErr.code)
            assertEquals(2, derivations.get())

            // Original passphrase still hits cache
            assertEquals(bundle, SyncCrypto.decodeBundle(payloadA, passphraseA))
            assertEquals(2, derivations.get())

            // clearKeyCache() evicts all entries and forces re-derivation
            SyncCrypto.clearKeyCache()
            assertEquals(0, SyncCrypto.keyCacheSizeForTest())
            assertEquals(bundle, SyncCrypto.decodeBundle(payloadA, passphraseA))
            assertEquals(3, derivations.get())

            // LRU eviction bound: fill beyond MAX_CACHED_DERIVED_KEYS (32)
            SyncCrypto.clearKeyCache()
            val totalDistinct = SyncCrypto.MAX_CACHED_DERIVED_KEYS + 4
            val distinctPayloads =
                (0 until totalDistinct).map {
                    SyncCrypto.encodeBundle(bundle, passphraseA, iterations = 10_000)
                }
            derivations.set(0)

            distinctPayloads.forEach { payload ->
                assertEquals(bundle, SyncCrypto.decodeBundle(payload, passphraseA))
            }
            assertEquals(totalDistinct, derivations.get())
            assertEquals(SyncCrypto.MAX_CACHED_DERIVED_KEYS, SyncCrypto.keyCacheSizeForTest())

            // Most recently used entry is still cached (0 extra derivations)
            assertEquals(bundle, SyncCrypto.decodeBundle(distinctPayloads.last(), passphraseA))
            assertEquals(totalDistinct, derivations.get())

            // Oldest entry was evicted (1 extra derivation)
            assertEquals(bundle, SyncCrypto.decodeBundle(distinctPayloads.first(), passphraseA))
            assertEquals(totalDistinct + 1, derivations.get())
            assertEquals(SyncCrypto.MAX_CACHED_DERIVED_KEYS, SyncCrypto.keyCacheSizeForTest())
        } finally {
            SyncCrypto.onPbkdf2DerivedForTest = null
            SyncCrypto.clearKeyCache()
        }
    }

    @Test
    fun `WebDavClient multi-step sync reuses session write key with unique nonces and caches remote decrypt key`() {
        SyncCrypto.clearKeyCache()
        val passphrase = "multi-step-sync-pass"
        val remoteTask1 = Task(id = "t-remote-1", title = "Remote 1", updatedAt = 4000L)
        val remoteTask2 = Task(id = "t-remote-2", title = "Remote 2", updatedAt = 4500L)
        val remoteBatchKey = SyncCrypto.deriveBatchKey(passphrase, iterations = 10_000)
        val remotePayload1 = SyncCrypto.encodeBundle(ExportBundle(exportedAt = 4000L, snapshot = Snapshot(tasks = listOf(remoteTask1))), remoteBatchKey)
        val remotePayload2 = SyncCrypto.encodeBundle(ExportBundle(exportedAt = 4500L, snapshot = Snapshot(tasks = listOf(remoteTask1, remoteTask2))), remoteBatchKey)

        val putBodies = mutableListOf<ByteArray>()
        var getCalls = 0
        var putCalls = 0
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                    when (request.method) {
                        "PROPFIND" -> {
                            WebDavHttpResponse(207)
                        }

                        "GET" -> {
                            getCalls++
                            if (getCalls == 1) {
                                WebDavHttpResponse(200, mapOf("ETag" to "\"e2\""), remotePayload1)
                            } else {
                                WebDavHttpResponse(200, mapOf("ETag" to "\"e3\""), remotePayload2)
                            }
                        }

                        "PUT" -> {
                            putCalls++
                            putBodies.add(request.body ?: ByteArray(0))
                            when (putCalls) {
                                // 1: optimistic PUT hits 412; 2: first merged PUT hits 412 conflict retry; 3: retry merged PUT succeeds
                                1, 2 -> WebDavHttpResponse(412)

                                else -> WebDavHttpResponse(204, mapOf("ETag" to "\"e4\""))
                            }
                        }

                        else -> {
                            WebDavHttpResponse(200)
                        }
                    }
            }

        val config =
            WebDavConfig(
                serverUrl = "https://dav.example.com",
                username = "user",
                password = "pass",
                remotePath = "/goke-sync",
                passphrase = passphrase,
            )
        val localTask = Task(id = "t-local", title = "Local", updatedAt = 5000L)
        val client = WebDavClient(transport = transport, clock = { 6000L })

        val derivations = AtomicInteger(0)
        SyncCrypto.onPbkdf2DerivedForTest = { derivations.incrementAndGet() }
        try {
            val outcome =
                client.sync(
                    config = config,
                    localProvider = { Snapshot(tasks = listOf(localTask)) to emptyList() },
                    onApplyRemote = {},
                    shouldWriteRemoteBackup = false,
                    maxConflictRetries = 2,
                    optimisticPutEtag = "\"e1\"",
                )

            assertEquals("\"e4\"", outcome.etag)
            assertEquals(3, putBodies.size)
            assertEquals(2, getCalls)

            // 1 derivation for sessionWriteKey (shared across all 3 PUTs) + 1 derivation for remoteBatchKey (cached across both GETs) = 2 total
            assertEquals(2, derivations.get())

            val putEnvelopes =
                putBodies.map { body ->
                    MintJson.decodeFromString(SyncEnvelope.serializer(), body.toString(Charsets.UTF_8))
                }
            // All 3 PUTs share the session salt but each uses a fresh random 96-bit nonce
            assertEquals(1, putEnvelopes.map { it.salt }.toSet().size)
            assertEquals(3, putEnvelopes.map { it.nonce }.toSet().size)
            putEnvelopes.forEach { env ->
                assertEquals(SyncEnvelope.NONCE_BYTES, Base64.getDecoder().decode(env.nonce).size)
            }

            // Final uploaded payload decrypts cleanly to merged snapshot
            val finalDecoded = SyncCrypto.decodeBundle(putBodies.last(), passphrase)
            assertNotNull(finalDecoded.snapshot.find("t-local"))
            assertNotNull(finalDecoded.snapshot.find("t-remote-1"))
            assertNotNull(finalDecoded.snapshot.find("t-remote-2"))
        } finally {
            SyncCrypto.onPbkdf2DerivedForTest = null
            SyncCrypto.clearKeyCache()
        }
    }

    @Test
    fun `public WebDavClient downloadAttachment reuses bounded decrypt cache across sequential downloads`() {
        SyncCrypto.clearKeyCache()
        val passphrase = "ondemand-attachment-pass"
        val batchKey = SyncCrypto.deriveBatchKey(passphrase, iterations = 10_000)

        val plain1 = "first-on-demand-attachment".toByteArray(Charsets.UTF_8)
        val plain2 = "second-on-demand-attachment".toByteArray(Charsets.UTF_8)
        val enc1 = ByteArrayOutputStream().also { SyncCrypto.encodeAttachmentBlobToStream(plain1, batchKey, it) }.toByteArray()
        val enc2 = ByteArrayOutputStream().also { SyncCrypto.encodeAttachmentBlobToStream(plain2, batchKey, it) }.toByteArray()

        val remote =
            mapOf(
                "file1.pdf.enc" to enc1,
                "file2.pdf.enc" to enc2,
            )
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                    val found = remote.entries.firstOrNull { request.url.endsWith(it.key) }?.value
                    return if (found != null) {
                        WebDavHttpResponse(200, emptyMap(), found)
                    } else {
                        WebDavHttpResponse(404)
                    }
                }
            }
        val config =
            WebDavConfig(
                serverUrl = "https://dav.example.com",
                username = "user",
                password = "pass",
                remotePath = "/goke-sync",
                passphrase = passphrase,
            )
        val client = WebDavClient(transport = transport, clock = { 7000L })

        val derivations = AtomicInteger(0)
        SyncCrypto.onPbkdf2DerivedForTest = { derivations.incrementAndGet() }
        try {
            val downloaded1 = client.downloadAttachment(config, "file1.pdf")
            val downloaded2 = client.downloadAttachment(config, "file2.pdf")
            assertArrayEquals(plain1, downloaded1)
            assertArrayEquals(plain2, downloaded2)
            assertEquals(1, derivations.get())
        } finally {
            SyncCrypto.onPbkdf2DerivedForTest = null
            SyncCrypto.clearKeyCache()
        }
    }
}
