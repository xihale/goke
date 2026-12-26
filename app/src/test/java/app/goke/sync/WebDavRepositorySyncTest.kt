package app.goke.sync

import androidx.test.core.app.ApplicationProvider
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.export.ExportBundle
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.sync.SyncCrypto
import app.goke.core.sync.WebDavClient
import app.goke.core.sync.WebDavHttpRequest
import app.goke.core.sync.WebDavHttpResponse
import app.goke.core.sync.WebDavTransport
import app.goke.data.MintDb
import app.goke.data.Repository
import app.goke.data.WebDavCredentialVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

private class MemoryWebDavVault : WebDavCredentialVault {
    var pwd: String? = null
    var pass: String? = null

    override fun webDavPassword(): String? = pwd

    override fun setWebDavPassword(plain: String) {
        pwd = plain.takeIf { it.isNotEmpty() }
    }

    override fun webDavPassphrase(): String? = pass

    override fun setWebDavPassphrase(plain: String) {
        pass = plain.takeIf { it.isNotEmpty() }
    }

    override fun clearWebDavCredentials() {
        pwd = null
        pass = null
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class WebDavRepositorySyncTest {
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @Test
    fun repositoryApplyRemoteAndDiscardAllLocalWorkCorrectly() =
        runBlocking {
            val db = MintDb(app, name = "webdav-test-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 1000L })
            repo.load()

            val task = Task(id = "task-1", title = "Original", updatedAt = 1000L)
            val cs = ChangeSet(id = "op-1", description = "Add task", changes = listOf(Change.Add(task)), createdAt = 1000L)
            repo.commit(cs)

            // Applying older remote record is ignored
            val ignored = repo.applyRemote(listOf(task.copy(title = "Stale", updatedAt = 500L)))
            assertEquals(0, ignored)
            assertEquals("Original", (repo.snapshot.value.find("task-1") as Task).title)

            // Applying newer remote record updates snapshot without mutating lastUndoable
            val applied = repo.applyRemote(listOf(task.copy(title = "Remote Newer", updatedAt = 2000L)))
            assertEquals(1, applied)
            assertEquals("Remote Newer", (repo.snapshot.value.find("task-1") as Task).title)

            // Discarding all local records clears both memory snapshot and database
            repo.discardAllLocal()
            assertNull(repo.snapshot.value.find("task-1"))
            db.close()
        }

    @Test
    fun webDavSyncManagerEndToEndSyncWrongPassphraseAndDisconnect() =
        runBlocking {
            val db = MintDb(app, name = "webdav-mgr-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 5000L })
            repo.load()
            val localTask = Task(id = "t-local", title = "Android Local Task", updatedAt = 5000L)
            repo.commit(ChangeSet(id = "op-local", description = "add", changes = listOf(Change.Add(localTask)), createdAt = 5000L))

            val remoteTask = Task(id = "t-ios", title = "iOS Remote Task", updatedAt = 6000L)
            val remoteBundle = ExportBundle(exportedAt = 6000L, snapshot = Snapshot(tasks = listOf(remoteTask)))
            var remoteBytes = SyncCrypto.encodeBundle(remoteBundle, passphrase = "shared-secret", iterations = 10_000)

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when (request.method) {
                            "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            "GET" -> {
                                WebDavHttpResponse(200, mapOf("ETag" to "\"e1\""), remoteBytes)
                            }

                            "PUT" -> {
                                remoteBytes = request.body ?: ByteArray(0)
                                WebDavHttpResponse(204, mapOf("ETag" to "\"e2\""))
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                }

            val vault = MemoryWebDavVault()
            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val mgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = vault,
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 7000L }),
                        clock = { 7000L },
                    )

                // Wrong passphrase fails gracefully without corrupting local SQLite
                mgr.saveConfig(
                    serverUrl = "https://dav.example.com",
                    username = "student",
                    password = "app-password",
                    remotePath = "/goke-sync",
                    passphrase = "wrong-secret",
                    allowInsecureHttp = false,
                    enabled = true,
                )
                val failed = mgr.syncNow()
                assertTrue(failed.isFailure)
                assertNotNull(mgr.state.value.lastError)
                assertNotNull(repo.snapshot.value.find("t-local"))
                assertNull(repo.snapshot.value.find("t-ios"))

                // Correct passphrase merges both Android and iOS tasks and encrypts uploaded snapshot
                mgr.saveConfig(
                    serverUrl = "https://dav.example.com",
                    username = "student",
                    password = "app-password",
                    remotePath = "/goke-sync",
                    passphrase = "shared-secret",
                    allowInsecureHttp = false,
                    enabled = true,
                )
                val ok = mgr.syncNow()
                assertTrue(ok.isSuccess)
                assertNull(mgr.state.value.lastError)
                assertNotNull(repo.snapshot.value.find("t-local"))
                assertNotNull(repo.snapshot.value.find("t-ios"))
                assertTrue(SyncCrypto.isEncryptedPayload(remoteBytes))

                // Disconnect clears credentials immediately while keeping local records intact
                mgr.disconnect()
                assertNull(vault.webDavPassword())
                assertNull(vault.webDavPassphrase())
                assertFalse(mgr.state.value.prefs.isConfigured)
                assertNotNull(repo.snapshot.value.find("t-local"))
                assertNotNull(repo.snapshot.value.find("t-ios"))
            } finally {
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun followWebDavSchedulesNetworkAndBatteryConstrainedPeriodicWork() {
        val wm = WorkManager.getInstance(app)
        PeriodicSync.followWebDav(app, enabled = true)
        val infos = wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_WORK_NAME).get()
        assertEquals(1, infos.size)
        val work = infos.single()
        assertEquals(WorkInfo.State.ENQUEUED, work.state)
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
        assertTrue(work.constraints.requiresBatteryNotLow())

        PeriodicSync.followWebDav(app, enabled = false)
        val after = wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_WORK_NAME).get()
        assertTrue(after.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun idleSyncSendsIfNoneMatchAndSkipsDecryptionWhileLocalEditsPushChanges() =
        runBlocking {
            val db = MintDb(app, name = "webdav-etag-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 5000L })
            repo.load()
            val initialTask = Task(id = "t-1", title = "Initial Task", updatedAt = 5000L)
            repo.commit(ChangeSet(id = "op-1", description = "add", changes = listOf(Change.Add(initialTask)), createdAt = 5000L))

            var remoteBytes =
                SyncCrypto.encodeBundle(
                    ExportBundle(exportedAt = 5000L, snapshot = repo.snapshot.value),
                    passphrase = "shared-secret",
                    iterations = 10_000,
                )
            var currentEtag = "\"etag-1\""
            val recordedRequests = mutableListOf<WebDavHttpRequest>()
            var downloadedBytes = 0L

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        recordedRequests += request
                        return when (request.method) {
                            "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            "GET" -> {
                                if (request.headers["If-None-Match"] == currentEtag) {
                                    WebDavHttpResponse(304, mapOf("ETag" to currentEtag))
                                } else {
                                    downloadedBytes += remoteBytes.size
                                    WebDavHttpResponse(200, mapOf("ETag" to currentEtag), remoteBytes)
                                }
                            }

                            "PUT" -> {
                                remoteBytes = request.body ?: ByteArray(0)
                                currentEtag = "\"etag-2\""
                                WebDavHttpResponse(204, mapOf("ETag" to currentEtag))
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                    }
                }

            val vault = MemoryWebDavVault()
            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val mgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = vault,
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 7000L }),
                        clock = { 7000L },
                    )
                mgr.saveConfig(
                    serverUrl = "https://dav.example.com",
                    username = "student",
                    password = "app-password",
                    remotePath = "/goke-sync",
                    passphrase = "shared-secret",
                    allowInsecureHttp = false,
                    enabled = true,
                )

                // 1. Initial sync has no saved ETag/hash -> full PROPFIND + GET
                assertTrue(mgr.syncNow().isSuccess)
                assertEquals("\"etag-1\"", mgr.state.value.prefs.lastEtag)
                assertNotNull(mgr.state.value.prefs.lastSyncedSnapshotHash)
                assertEquals(mgr.state.value.prefs.lastSyncedSnapshotHash, store.load().lastSyncedSnapshotHash)

                // 2. Idle sync -> sends If-None-Match, gets 304, skips PROPFIND and decryption
                recordedRequests.clear()
                downloadedBytes = 0L
                val idleRes = mgr.syncNow()
                assertTrue(idleRes.isSuccess)
                assertEquals(1, recordedRequests.size)
                assertEquals("GET", recordedRequests.single().method)
                assertEquals("\"etag-1\"", recordedRequests.single().headers["If-None-Match"])
                assertEquals(0L, downloadedBytes)
                assertEquals("\"etag-1\"", mgr.state.value.prefs.lastEtag)

                // 3. Offline/background local edit -> hash changes -> omits If-None-Match and pushes edit
                val offlineTask = Task(id = "t-offline", title = "Offline Edit", updatedAt = 8000L)
                repo.commit(ChangeSet(id = "op-2", description = "offline", changes = listOf(Change.Add(offlineTask)), createdAt = 8000L))
                recordedRequests.clear()
                val pushRes = mgr.syncNow()
                assertTrue(pushRes.isSuccess)
                val getReq = recordedRequests.first { it.method == "GET" }
                assertNull(getReq.headers["If-None-Match"])
                assertTrue(recordedRequests.any { it.method == "PUT" })
                assertEquals("\"etag-2\"", mgr.state.value.prefs.lastEtag)
                val decodedRemote = SyncCrypto.decodeBundle(remoteBytes, "shared-secret")
                assertNotNull(decodedRemote.snapshot.find("t-offline"))
            } finally {
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun saveConfigInvalidatesEtagWhenTargetOrPassphraseChanges() =
        runBlocking {
            val db = MintDb(app, name = "webdav-cfg-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 5000L })
            repo.load()

            var remoteBytes =
                SyncCrypto.encodeBundle(
                    ExportBundle(exportedAt = 5000L, snapshot = repo.snapshot.value),
                    passphrase = "pass-a",
                    iterations = 10_000,
                )
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when (request.method) {
                            "PROPFIND" -> WebDavHttpResponse(207)
                            "GET" -> WebDavHttpResponse(200, mapOf("ETag" to "\"etag-cfg\""), remoteBytes)
                            "PUT" -> WebDavHttpResponse(204, mapOf("ETag" to "\"etag-cfg\""))
                            else -> WebDavHttpResponse(200)
                        }
                }

            val vault = MemoryWebDavVault()
            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val mgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = vault,
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 7000L }),
                        clock = { 7000L },
                    )
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "pass-a", false, true)
                assertTrue(mgr.syncNow().isSuccess)
                assertEquals("\"etag-cfg\"", mgr.state.value.prefs.lastEtag)
                assertNotNull(mgr.state.value.prefs.lastSyncedSnapshotHash)

                // Saving without changing serverUrl, remotePath, or passphrase preserves ETag & hash
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "pass-a", false, false)
                assertEquals("\"etag-cfg\"", mgr.state.value.prefs.lastEtag)
                assertNotNull(mgr.state.value.prefs.lastSyncedSnapshotHash)

                // Changing passphrase invalidates ETag & hash
                remoteBytes =
                    SyncCrypto.encodeBundle(
                        ExportBundle(exportedAt = 5000L, snapshot = repo.snapshot.value),
                        passphrase = "pass-b",
                        iterations = 10_000,
                    )
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "pass-b", false, true)
                assertNull(mgr.state.value.prefs.lastEtag)
                assertNull(mgr.state.value.prefs.lastSyncedSnapshotHash)
                assertNull(store.load().lastEtag)
                assertNull(store.load().lastSyncedSnapshotHash)

                // Re-sync then change remotePath -> invalidates ETag & hash
                assertTrue(mgr.syncNow().isSuccess)
                assertNotNull(mgr.state.value.prefs.lastEtag)
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync-2", "pass-b", false, true)
                assertNull(mgr.state.value.prefs.lastEtag)
                assertNull(mgr.state.value.prefs.lastSyncedSnapshotHash)

                // Re-sync then change serverUrl -> invalidates ETag & hash
                assertTrue(mgr.syncNow().isSuccess)
                assertNotNull(mgr.state.value.prefs.lastEtag)
                mgr.saveConfig("https://dav2.example.com", "u", "p", "/goke-sync-2", "pass-b", false, true)
                assertNull(mgr.state.value.prefs.lastEtag)
                assertNull(mgr.state.value.prefs.lastSyncedSnapshotHash)
            } finally {
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun idleSyncBenchmarkAgainst100kPbkdf2Payload() =
        runBlocking {
            val db = MintDb(app, name = "webdav-bench-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 5000L })
            repo.load()
            val tasks = (1..20).map { i -> Task(id = "bench-task-$i", title = "Benchmark Task #$i", updatedAt = 5000L + i) }
            repo.commit(
                ChangeSet(
                    id = "op-bench",
                    description = "seed",
                    changes = tasks.map { Change.Add(it) },
                    createdAt = 5000L,
                ),
            )

            // Default 100,000 PBKDF2 iterations payload matching production SyncCrypto.encodeBundle
            val encryptedPayload =
                SyncCrypto.encodeBundle(
                    ExportBundle(exportedAt = 6000L, snapshot = repo.snapshot.value),
                    passphrase = "benchmark-passphrase",
                )
            val etag = "\"bench-etag-1\""
            var requestCount = 0
            var downloadedBytes = 0L

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        requestCount++
                        return when (request.method) {
                            "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            "GET" -> {
                                if (request.headers["If-None-Match"] == etag) {
                                    WebDavHttpResponse(304, mapOf("ETag" to etag))
                                } else {
                                    downloadedBytes += encryptedPayload.size
                                    WebDavHttpResponse(200, mapOf("ETag" to etag), encryptedPayload)
                                }
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                    }
                }

            val vault = MemoryWebDavVault()
            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val mgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = vault,
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 7000L }),
                        clock = { 7000L },
                    )
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "benchmark-passphrase", false, true)

                // Baseline (unconditional sync: PROPFIND + GET + 100,000-iter PBKDF2 decode)
                val beforeStartNs = System.nanoTime()
                assertTrue(mgr.syncNow().isSuccess)
                val beforeElapsedMs = (System.nanoTime() - beforeStartNs) / 1_000_000.0
                val beforeRequests = requestCount
                val beforeBytes = downloadedBytes

                // After (idle conditional sync: If-None-Match -> 304, 0 PROPFIND, 0 bytes, 0 PBKDF2)
                requestCount = 0
                downloadedBytes = 0L
                val afterStartNs = System.nanoTime()
                assertTrue(mgr.syncNow().isSuccess)
                val afterElapsedMs = (System.nanoTime() - afterStartNs) / 1_000_000.0
                val afterRequests = requestCount
                val afterBytes = downloadedBytes

                println(
                    "IDLE_SYNC_BENCHMARK: " +
                        "before(requests=$beforeRequests, bytes=$beforeBytes, elapsedMs=${"%.2f".format(beforeElapsedMs)}) -> " +
                        "after(requests=$afterRequests, bytes=$afterBytes, elapsedMs=${"%.2f".format(afterElapsedMs)})",
                )

                assertEquals(2, beforeRequests)
                assertEquals(encryptedPayload.size.toLong(), beforeBytes)
                assertEquals(1, afterRequests)
                assertEquals(0L, afterBytes)
            } finally {
                scope.cancel()
                db.close()
            }
        }
}
