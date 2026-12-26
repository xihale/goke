package app.goke.core.sync

import app.goke.core.export.ExportBundle
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.ExceptionType
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Base64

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
}
