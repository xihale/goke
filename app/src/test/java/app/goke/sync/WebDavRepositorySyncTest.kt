package app.goke.sync

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.export.ExportBundle
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.sync.SyncCrypto
import app.goke.core.sync.SyncCryptoErrorCode
import app.goke.core.sync.SyncCryptoException
import app.goke.core.sync.WebDavClient
import app.goke.core.sync.WebDavErrorCode
import app.goke.core.sync.WebDavException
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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
        val periodicity = work.periodicityInfo
        assertNotNull(periodicity)
        assertEquals(TimeUnit.HOURS.toMillis(6), periodicity!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(1), periodicity.flexIntervalMillis)

        PeriodicSync.followWebDav(app, enabled = false)
        val after = wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_WORK_NAME).get()
        assertTrue(after.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun followWebDavMigratesLegacy1HourScheduleOnceThenUsesKeep() {
        val wm = WorkManager.getInstance(app)
        val guardPrefs = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        guardPrefs.edit { remove(PeriodicSync.KEY_WEBDAV_SCHEDULE_VERSION) }

        val legacyReq =
            PeriodicWorkRequestBuilder<WebDavSyncWorker>(1, TimeUnit.HOURS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
        wm
            .enqueueUniquePeriodicWork(
                PeriodicSync.WEBDAV_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                legacyReq,
            ).result
            .get()

        val before = wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_WORK_NAME).get().single()
        assertEquals(TimeUnit.HOURS.toMillis(1), before.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(1), before.periodicityInfo!!.flexIntervalMillis)

        // First call migrates legacy 1-hour no-flex schedule to 6h/1h flex via UPDATE
        PeriodicSync.followWebDav(app, enabled = true)
        val migrated = wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_WORK_NAME).get().single()
        assertEquals(before.id, migrated.id)
        assertEquals(WorkInfo.State.ENQUEUED, migrated.state)
        assertEquals(NetworkType.CONNECTED, migrated.constraints.requiredNetworkType)
        assertTrue(migrated.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.HOURS.toMillis(6), migrated.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(1), migrated.periodicityInfo!!.flexIntervalMillis)
        assertEquals(
            PeriodicSync.WEBDAV_SCHEDULE_VERSION,
            guardPrefs.getInt(PeriodicSync.KEY_WEBDAV_SCHEDULE_VERSION, 0),
        )

        // Subsequent cold-start call uses KEEP and does not rewrite existing WorkManager metadata
        val probeReq =
            PeriodicWorkRequestBuilder<WebDavSyncWorker>(2, TimeUnit.HOURS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
        wm
            .enqueueUniquePeriodicWork(
                PeriodicSync.WEBDAV_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                probeReq,
            ).result
            .get()
        PeriodicSync.followWebDav(app, enabled = true)
        val afterSecondCall = wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_WORK_NAME).get().single()
        assertEquals(TimeUnit.HOURS.toMillis(2), afterSecondCall.periodicityInfo!!.repeatIntervalMillis)
    }

    @Test
    fun webDavSyncWorkerReturnsSuccessImmediatelyOnPermanentErrors() =
        runBlocking {
            val permanentCases =
                listOf(
                    WebDavException(WebDavErrorCode.AUTH_FAILED, "401", 401),
                    WebDavException(WebDavErrorCode.FORBIDDEN, "403", 403),
                    WebDavException(WebDavErrorCode.NOT_FOUND, "404", 404),
                    WebDavException(WebDavErrorCode.INVALID_URL, "bad url"),
                    WebDavException(WebDavErrorCode.INSECURE_HTTP_NOT_ALLOWED, "http"),
                    WebDavException(WebDavErrorCode.CRYPTO_ERROR, "crypto"),
                    SyncCryptoException(SyncCryptoErrorCode.WRONG_PASSPHRASE_OR_CORRUPTED, "wrong passphrase"),
                    WebDavException(
                        WebDavErrorCode.CRYPTO_ERROR,
                        "wrapped crypto",
                        cause = SyncCryptoException(SyncCryptoErrorCode.WRONG_PASSPHRASE_OR_CORRUPTED, "wrong"),
                    ),
                )

            for (error in permanentCases) {
                val result = runWorkerWithTransportFailure(error, runAttemptCount = 0)
                assertEquals("Expected Result.success() for $error", ListenableWorker.Result.success(), result)
            }
        }

    @Test
    fun webDavSyncWorkerRetriesNetworkErrorBelowCapAndReturnsSuccessAtOrAboveCap() =
        runBlocking {
            val transientErrors =
                listOf(
                    WebDavException(WebDavErrorCode.NETWORK_ERROR, "offline"),
                    WebDavException(WebDavErrorCode.SERVER_ERROR, "503", 503),
                    WebDavException(WebDavErrorCode.RATE_LIMITED, "429", 429),
                    WebDavException(WebDavErrorCode.CONFLICT_PRECONDITION_FAILED, "412", 412),
                )

            for (error in transientErrors) {
                assertEquals(
                    "Attempt 0 should retry for ${error.code}",
                    ListenableWorker.Result.retry(),
                    runWorkerWithTransportFailure(error, runAttemptCount = 0),
                )
                assertEquals(
                    "Attempt 1 should retry for ${error.code}",
                    ListenableWorker.Result.retry(),
                    runWorkerWithTransportFailure(error, runAttemptCount = 1),
                )
                assertEquals(
                    "Attempt 2 should stop retrying for ${error.code}",
                    ListenableWorker.Result.success(),
                    runWorkerWithTransportFailure(error, runAttemptCount = 2),
                )
                assertEquals(
                    "Attempt 3 should stop retrying for ${error.code}",
                    ListenableWorker.Result.success(),
                    runWorkerWithTransportFailure(error, runAttemptCount = 3),
                )
            }
        }

    @Test
    fun foregroundResumeSkipsSyncWithinCooldownWhileLocalEditStillSyncs() =
        runBlocking {
            val db = MintDb(app, name = "webdav-cooldown-${UUID.randomUUID()}.db")
            val nowMs = AtomicLong(1_000_000L)
            val repo = Repository(db = db, clock = { nowMs.get() })
            repo.load()

            val getCalls = AtomicInteger(0)
            var remoteBytes: ByteArray? = null
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when (request.method) {
                            "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            "GET" -> {
                                getCalls.incrementAndGet()
                                val bytes = remoteBytes
                                if (bytes == null) {
                                    WebDavHttpResponse(404)
                                } else {
                                    WebDavHttpResponse(200, mapOf("ETag" to "\"e1\""), bytes)
                                }
                            }

                            "PUT" -> {
                                if (!request.url.contains("/backups/")) {
                                    remoteBytes = request.body ?: ByteArray(0)
                                }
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
                        client = WebDavClient(transport = transport, clock = { nowMs.get() }),
                        clock = { nowMs.get() },
                        debounceMs = 0L,
                    )
                mgr.saveConfig(
                    serverUrl = "https://dav.example.com",
                    username = "student",
                    password = "app-password",
                    remotePath = "/goke-sync",
                    passphrase = "",
                    allowInsecureHttp = false,
                    enabled = true,
                )

                // Initial sync succeeds and records lastSyncAt = 1_000_000L
                assertTrue(mgr.syncNow().isSuccess)
                val callsAfterInitial = getCalls.get()
                assertTrue(callsAfterInitial > 0)

                // Foreground resume 5 minutes later (within 10-minute cooldown) is skipped
                nowMs.addAndGet(TimeUnit.MINUTES.toMillis(5))
                mgr.requestDebouncedSync(delayMs = 0L, respectResumeCooldown = true)
                mgr.awaitPendingDebouncedSync()
                assertEquals(callsAfterInitial, getCalls.get())

                // Local edit during cooldown still schedules and executes debounced sync
                mgr.onLocalSnapshotChanged()
                mgr.awaitPendingDebouncedSync()
                val callsAfterLocalEdit = getCalls.get()
                assertTrue("Expected local edit to bypass resume cooldown", callsAfterLocalEdit > callsAfterInitial)

                // Foreground resume after cooldown elapses triggers sync
                nowMs.addAndGet(WebDavSyncManager.FOREGROUND_RESUME_COOLDOWN_MS)
                mgr.requestDebouncedSync(delayMs = 0L, respectResumeCooldown = true)
                mgr.awaitPendingDebouncedSync()
                assertTrue("Expected foreground resume after cooldown to sync", getCalls.get() > callsAfterLocalEdit)
            } finally {
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun remoteBackupIntervalPreventsBackupsWithin24Hours() =
        runBlocking {
            val db = MintDb(app, name = "webdav-backup-interval-${UUID.randomUUID()}.db")
            val nowMs = AtomicLong(10_000_000L)
            val repo = Repository(db = db, clock = { nowMs.get() })
            repo.load()
            repo.commit(
                ChangeSet(
                    id = "op-backup-1",
                    description = "add",
                    changes = listOf(Change.Add(Task(id = "t-b1", title = "Backup Test", updatedAt = nowMs.get()))),
                    createdAt = nowMs.get(),
                ),
            )

            val backupPutCount = AtomicInteger(0)
            var remoteBytes: ByteArray? = null
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when (request.method) {
                            "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            "GET" -> {
                                val bytes = remoteBytes
                                if (bytes == null) {
                                    WebDavHttpResponse(404)
                                } else {
                                    WebDavHttpResponse(200, mapOf("ETag" to "\"e1\""), bytes)
                                }
                            }

                            "PUT" -> {
                                if (request.url.contains("/backups/")) {
                                    backupPutCount.incrementAndGet()
                                } else {
                                    remoteBytes = request.body ?: ByteArray(0)
                                }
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
                        client = WebDavClient(transport = transport, clock = { nowMs.get() }),
                        clock = { nowMs.get() },
                    )
                mgr.saveConfig(
                    serverUrl = "https://dav.example.com",
                    username = "student",
                    password = "app-password",
                    remotePath = "/goke-sync",
                    passphrase = "",
                    allowInsecureHttp = false,
                    enabled = true,
                )

                // First sync writes initial remote backup
                val first = mgr.syncNow()
                assertTrue(first.isSuccess)
                assertTrue(first.getOrThrow().remoteBackupCreated)
                assertEquals(1, backupPutCount.get())

                // Consecutive periodic wakes with local edits at +6h and +18h do NOT write remote backups
                nowMs.addAndGet(TimeUnit.HOURS.toMillis(6))
                repo.commit(
                    ChangeSet(
                        id = "op-backup-2",
                        description = "add 2",
                        changes = listOf(Change.Add(Task(id = "t-b2", title = "Backup Test 2", updatedAt = nowMs.get()))),
                        createdAt = nowMs.get(),
                    ),
                )
                val second = mgr.syncNow()
                assertTrue(second.isSuccess)
                assertFalse(second.getOrThrow().remoteBackupCreated)
                assertEquals(1, backupPutCount.get())

                nowMs.addAndGet(TimeUnit.HOURS.toMillis(12))
                repo.commit(
                    ChangeSet(
                        id = "op-backup-3",
                        description = "add 3",
                        changes = listOf(Change.Add(Task(id = "t-b3", title = "Backup Test 3", updatedAt = nowMs.get()))),
                        createdAt = nowMs.get(),
                    ),
                )
                val third = mgr.syncNow()
                assertTrue(third.isSuccess)
                assertFalse(third.getOrThrow().remoteBackupCreated)
                assertEquals(1, backupPutCount.get())

                // Wake at +24h writes the next remote backup
                nowMs.addAndGet(TimeUnit.HOURS.toMillis(6))
                repo.commit(
                    ChangeSet(
                        id = "op-backup-4",
                        description = "add 4",
                        changes = listOf(Change.Add(Task(id = "t-b4", title = "Backup Test 4", updatedAt = nowMs.get()))),
                        createdAt = nowMs.get(),
                    ),
                )
                val fourth = mgr.syncNow()
                assertTrue(fourth.isSuccess)
                assertTrue(fourth.getOrThrow().remoteBackupCreated)
                assertEquals(2, backupPutCount.get())
            } finally {
                scope.cancel()
                db.close()
            }
        }

    private suspend fun runWorkerWithTransportFailure(
        failure: Exception,
        runAttemptCount: Int,
    ): ListenableWorker.Result {
        val db = MintDb(app, name = "webdav-worker-${UUID.randomUUID()}.db")
        val repo = Repository(db = db, clock = { 5000L })
        repo.load()
        val transport =
            object : WebDavTransport {
                override fun execute(request: WebDavHttpRequest): WebDavHttpResponse = throw failure
            }
        val vault = MemoryWebDavVault()
        val store = WebDavSyncStore(app)
        store.clear()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val original = app.webDavSync
        val field = GokeApp::class.java.getDeclaredField("webDavSync").apply { isAccessible = true }
        try {
            val mgr =
                WebDavSyncManager(
                    context = app,
                    repo = repo,
                    store = store,
                    vault = vault,
                    scope = scope,
                    client = WebDavClient(transport = transport, clock = { 5000L }),
                    clock = { 5000L },
                )
            mgr.saveConfig(
                serverUrl = "https://dav.example.com",
                username = "student",
                password = "app-password",
                remotePath = "/goke-sync",
                passphrase = "secret",
                allowInsecureHttp = false,
                enabled = true,
            )
            field.set(app, mgr)
            return TestListenableWorkerBuilder<WebDavSyncWorker>(app)
                .setRunAttemptCount(runAttemptCount)
                .build()
                .doWork()
        } finally {
            field.set(app, original)
            scope.cancel()
            db.close()
        }
    }
}
