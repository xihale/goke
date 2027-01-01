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
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.export.ExportBundle
import app.goke.core.model.Attachment
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.ExceptionType
import app.goke.core.model.FocusSession
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.model.TaskTemplate
import app.goke.core.sync.SyncCrypto
import app.goke.core.sync.SyncCryptoErrorCode
import app.goke.core.sync.SyncCryptoException
import app.goke.core.sync.SyncEnvelope
import app.goke.core.sync.WebDavClient
import app.goke.core.sync.WebDavErrorCode
import app.goke.core.sync.WebDavException
import app.goke.core.sync.WebDavHttpRequest
import app.goke.core.sync.WebDavHttpResponse
import app.goke.core.sync.WebDavTransport
import app.goke.core.util.MintJson
import app.goke.data.Attachments
import app.goke.data.AutoBackup
import app.goke.data.MintDb
import app.goke.data.Repository
import app.goke.data.WebDavCredentialVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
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
        guardPrefs.edit {
            remove(PeriodicSync.KEY_WEBDAV_SCHEDULE_VERSION)
            remove(PeriodicSync.KEY_WEBDAV_SYNC_ENABLED)
        }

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
        assertTrue(PeriodicSync.followWebDav(app, enabled = true))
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
        assertTrue(guardPrefs.getBoolean(PeriodicSync.KEY_WEBDAV_SYNC_ENABLED, false))

        // Subsequent cold-start call is skipped by persisted guard and does not rewrite WorkManager metadata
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
        assertFalse(PeriodicSync.followWebDav(app, enabled = true))
        val afterSecondCall = wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_WORK_NAME).get().single()
        assertEquals(TimeUnit.HOURS.toMillis(2), afterSecondCall.periodicityInfo!!.repeatIntervalMillis)
    }

    @Test
    fun followWebDavSkipsIdempotentCallsAndReactsToTransitions() {
        val wm = WorkManager.getInstance(app)
        val guardPrefs = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        guardPrefs.edit {
            remove(PeriodicSync.KEY_WEBDAV_SYNC_ENABLED)
            remove(PeriodicSync.KEY_WEBDAV_SCHEDULE_VERSION)
        }

        // First disabled call persists guard; repeat disabled call is skipped
        assertTrue(PeriodicSync.followWebDav(app, enabled = false))
        assertFalse(guardPrefs.getBoolean(PeriodicSync.KEY_WEBDAV_SYNC_ENABLED, true))
        assertFalse(PeriodicSync.followWebDav(app, enabled = false))

        // Enabling transitions guard and enqueues 6h/1h flex work
        assertTrue(PeriodicSync.followWebDav(app, enabled = true))
        assertTrue(guardPrefs.getBoolean(PeriodicSync.KEY_WEBDAV_SYNC_ENABLED, false))
        val enqueued = wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_WORK_NAME).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, enqueued.state)
        assertEquals(TimeUnit.HOURS.toMillis(6), enqueued.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(1), enqueued.periodicityInfo!!.flexIntervalMillis)
        assertFalse(PeriodicSync.followWebDav(app, enabled = true))

        // Disabling cancels work and persists false; re-enabling re-enqueues work
        assertTrue(PeriodicSync.followWebDav(app, enabled = false))
        assertTrue(wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_WORK_NAME).get().all { it.state == WorkInfo.State.CANCELLED })
        assertFalse(PeriodicSync.followWebDav(app, enabled = false))

        assertTrue(PeriodicSync.followWebDav(app, enabled = true))
        val reenabled = wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_WORK_NAME).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, reenabled.state)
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
    fun foregroundResumeAppliesExponentialFailureBackoffAndResetsOnConfigDisconnectOrSuccess() =
        runBlocking {
            val db = MintDb(app, name = "webdav-failure-backoff-${UUID.randomUUID()}.db")
            val nowMs = AtomicLong(10_000_000L)
            val repo = Repository(db = db, clock = { nowMs.get() })
            repo.load()

            var shouldFail = true
            val attemptCount = AtomicInteger(0)
            var remoteBytes: ByteArray? = null
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        if (request.method == "PROPFIND" || request.method == "GET") {
                            attemptCount.incrementAndGet()
                        }
                        if (shouldFail) {
                            throw WebDavException(WebDavErrorCode.NETWORK_ERROR, "offline")
                        }
                        return when (request.method) {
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

                // Verify exponential backoff progression and cap
                assertEquals(60_000L, WebDavSyncManager.failureBackoffMs(1))
                assertEquals(120_000L, WebDavSyncManager.failureBackoffMs(2))
                assertEquals(240_000L, WebDavSyncManager.failureBackoffMs(3))
                assertEquals(480_000L, WebDavSyncManager.failureBackoffMs(4))
                assertEquals(WebDavSyncManager.FOREGROUND_RESUME_COOLDOWN_MS, WebDavSyncManager.failureBackoffMs(5))
                assertEquals(WebDavSyncManager.FOREGROUND_RESUME_COOLDOWN_MS, WebDavSyncManager.failureBackoffMs(20))

                // 1st failure -> 60s backoff
                assertTrue(mgr.syncNow().isFailure)
                val afterFirstFailure = attemptCount.get()
                assertTrue(afterFirstFailure > 0)

                // Resume 30s later is skipped
                nowMs.addAndGet(30_000L)
                mgr.requestDebouncedSync(delayMs = 0L, respectResumeCooldown = true)
                mgr.awaitPendingDebouncedSync()
                assertEquals(afterFirstFailure, attemptCount.get())

                // Local edit bypasses failure backoff
                mgr.onLocalSnapshotChanged()
                mgr.awaitPendingDebouncedSync()
                val afterLocalEditFailure = attemptCount.get()
                assertTrue(afterLocalEditFailure > afterFirstFailure)
                // Now at 2 consecutive failures -> 120s backoff

                // Resume 60s later is still within 120s backoff -> skipped
                nowMs.addAndGet(60_000L)
                mgr.requestDebouncedSync(delayMs = 0L, respectResumeCooldown = true)
                mgr.awaitPendingDebouncedSync()
                assertEquals(afterLocalEditFailure, attemptCount.get())

                // Resume at +120s after 2nd failure retries (3rd consecutive failure -> 240s backoff)
                nowMs.addAndGet(60_000L)
                mgr.requestDebouncedSync(delayMs = 0L, respectResumeCooldown = true)
                mgr.awaitPendingDebouncedSync()
                val afterThirdFailure = attemptCount.get()
                assertTrue(afterThirdFailure > afterLocalEditFailure)

                // Clock skew backwards (elapsed < 0) does not stall resume sync
                nowMs.addAndGet(-10_000L)
                mgr.requestDebouncedSync(delayMs = 0L, respectResumeCooldown = true)
                mgr.awaitPendingDebouncedSync()
                val afterClockSkewRetry = attemptCount.get()
                assertTrue(afterClockSkewRetry > afterThirdFailure)

                // saveConfig resets failure backoff immediately so fixed credentials sync on next resume
                mgr.saveConfig(
                    serverUrl = "https://dav.example.com",
                    username = "student",
                    password = "fixed-password",
                    remotePath = "/goke-sync",
                    passphrase = "",
                    allowInsecureHttp = false,
                    enabled = true,
                )
                mgr.requestDebouncedSync(delayMs = 0L, respectResumeCooldown = true)
                mgr.awaitPendingDebouncedSync()
                val afterSaveConfigRetry = attemptCount.get()
                assertTrue(afterSaveConfigRetry > afterClockSkewRetry)

                // disconnect resets failure backoff as well
                mgr.disconnect()
                mgr.saveConfig(
                    serverUrl = "https://dav.example.com",
                    username = "student",
                    password = "fixed-password",
                    remotePath = "/goke-sync",
                    passphrase = "",
                    allowInsecureHttp = false,
                    enabled = true,
                )
                shouldFail = false
                mgr.requestDebouncedSync(delayMs = 0L, respectResumeCooldown = true)
                mgr.awaitPendingDebouncedSync()
                val afterSuccess = attemptCount.get()
                assertTrue(afterSuccess > afterSaveConfigRetry)
                assertNotNull(mgr.state.value.prefs.lastSyncAt)

                // After success, normal 10-minute cooldown applies; after 10 minutes + new failure, backoff restarts at 60s
                shouldFail = true
                nowMs.addAndGet(WebDavSyncManager.FOREGROUND_RESUME_COOLDOWN_MS)
                mgr.requestDebouncedSync(delayMs = 0L, respectResumeCooldown = true)
                mgr.awaitPendingDebouncedSync()
                val afterResetFailure = attemptCount.get()
                assertTrue(afterResetFailure > afterSuccess)

                // Verify backoff restarted at 60s (retries after 60s, not 120s+)
                nowMs.addAndGet(60_000L)
                mgr.requestDebouncedSync(delayMs = 0L, respectResumeCooldown = true)
                mgr.awaitPendingDebouncedSync()
                assertTrue(attemptCount.get() > afterResetFailure)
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

                // First sync dispatches initial remote backup asynchronously
                val first = mgr.syncNow()
                assertTrue(first.isSuccess)
                assertFalse(first.getOrThrow().remoteBackupCreated)
                mgr.awaitPendingRemoteBackup()
                assertEquals(1, backupPutCount.get())
                assertEquals(nowMs.get(), mgr.state.value.prefs.lastRemoteBackupAt)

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
                mgr.awaitPendingRemoteBackup()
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
                mgr.awaitPendingRemoteBackup()
                assertEquals(1, backupPutCount.get())

                // Wake at +24h dispatches the next remote backup asynchronously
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
                assertFalse(fourth.getOrThrow().remoteBackupCreated)
                mgr.awaitPendingRemoteBackup()
                assertEquals(2, backupPutCount.get())
                assertEquals(nowMs.get(), mgr.state.value.prefs.lastRemoteBackupAt)
            } finally {
                scope.cancel()
                db.close()
            }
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
            val recordedRequests = CopyOnWriteArrayList<WebDavHttpRequest>()
            val downloadedBytes = AtomicLong(0L)

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        if (request.url.contains("/backups/")) {
                            return when (request.method) {
                                "PROPFIND" -> WebDavHttpResponse(207, body = "<d:multistatus/>".toByteArray(Charsets.UTF_8))
                                "PUT" -> WebDavHttpResponse(204)
                                else -> WebDavHttpResponse(200)
                            }
                        }
                        recordedRequests += request
                        return when (request.method) {
                            "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            "GET" -> {
                                if (request.headers["If-None-Match"] == currentEtag) {
                                    WebDavHttpResponse(304, mapOf("ETag" to currentEtag))
                                } else {
                                    downloadedBytes.addAndGet(remoteBytes.size.toLong())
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
                downloadedBytes.set(0L)
                val idleRes = mgr.syncNow()
                assertTrue(idleRes.isSuccess)
                assertEquals(1, recordedRequests.size)
                assertEquals("GET", recordedRequests.single().method)
                assertEquals("\"etag-1\"", recordedRequests.single().headers["If-None-Match"])
                assertEquals(0L, downloadedBytes.get())
                assertEquals("\"etag-1\"", mgr.state.value.prefs.lastEtag)

                // 3. Offline/background local edit -> hash changes -> optimistic conditional PUT with If-Match
                val offlineTask = Task(id = "t-offline", title = "Offline Edit", updatedAt = 8000L)
                repo.commit(ChangeSet(id = "op-2", description = "offline", changes = listOf(Change.Add(offlineTask)), createdAt = 8000L))
                recordedRequests.clear()
                downloadedBytes.set(0L)
                val pushRes = mgr.syncNow()
                assertTrue(pushRes.isSuccess)
                assertEquals(1, recordedRequests.size)
                assertEquals("PUT", recordedRequests.single().method)
                assertEquals("\"etag-1\"", recordedRequests.single().headers["If-Match"])
                assertEquals(0L, downloadedBytes.get())
                assertEquals("\"etag-2\"", mgr.state.value.prefs.lastEtag)
                val decodedRemote = SyncCrypto.decodeBundle(remoteBytes, "shared-secret")
                assertNotNull(decodedRemote.snapshot.find("t-offline"))
                mgr.awaitPendingRemoteBackup()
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
            app.setWebDavSyncForTest(mgr)
            return TestListenableWorkerBuilder<WebDavSyncWorker>(app)
                .setRunAttemptCount(runAttemptCount)
                .build()
                .doWork()
        } finally {
            app.setWebDavSyncForTest(null)
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun attachmentSyncEnqueuesUnmeteredWorkerOnDiffAndSkipsPropfindOnTextOnlyEdit() =
        runBlocking {
            val wm = WorkManager.getInstance(app)
            wm.cancelUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).result.get()
            wm.pruneWork().result.get()

            val db = MintDb(app, name = "webdav-att-diff-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 5000L })
            repo.load()
            val attFileName = "syllabus-${UUID.randomUUID()}.pdf"
            val attBytes = "pdf-syllabus-payload".encodeToByteArray()
            assertTrue(Attachments.writeBytes(app, attFileName, attBytes))

            val task =
                Task(
                    id = "t-att-1",
                    title = "Read Syllabus",
                    attachments = listOf(Attachment(name = "Syllabus.pdf", mime = "application/pdf", file = attFileName)),
                    updatedAt = 5000L,
                )
            repo.commit(ChangeSet(id = "op-att-1", description = "add", changes = listOf(Change.Add(task)), createdAt = 5000L))

            var snapshotBytes: ByteArray? = null
            var etagCounter = 0
            val remoteAttachments = linkedMapOf<String, ByteArray>()
            val recordedRequests = CopyOnWriteArrayList<WebDavHttpRequest>()

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        recordedRequests += request
                        return when {
                            request.method == "PROPFIND" && request.url.contains("/attachments/") -> {
                                val items =
                                    remoteAttachments.keys.joinToString("\n") { url ->
                                        "<d:response><d:href>$url</d:href></d:response>"
                                    }
                                val xml = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">$items</d:multistatus>"""
                                WebDavHttpResponse(207, emptyMap(), xml.encodeToByteArray())
                            }

                            request.method == "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            request.method == "MKCOL" -> {
                                WebDavHttpResponse(201)
                            }

                            request.method == "GET" && request.url.endsWith("/goke-sync.json") -> {
                                val bytes = snapshotBytes
                                if (bytes == null) {
                                    WebDavHttpResponse(404)
                                } else {
                                    WebDavHttpResponse(200, mapOf("ETag" to "\"e$etagCounter\""), bytes)
                                }
                            }

                            request.method == "GET" && request.url.contains("/attachments/") -> {
                                val data = remoteAttachments[request.url]
                                if (data != null) WebDavHttpResponse(200, emptyMap(), data) else WebDavHttpResponse(404)
                            }

                            request.method == "PUT" && request.url.endsWith("/goke-sync.json") -> {
                                snapshotBytes = request.body ?: ByteArray(0)
                                etagCounter++
                                WebDavHttpResponse(204, mapOf("ETag" to "\"e$etagCounter\""))
                            }

                            request.method == "PUT" && request.url.contains("/attachments/") -> {
                                remoteAttachments[request.url] = request.body ?: ByteArray(0)
                                WebDavHttpResponse(201)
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
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "att-secret", false, true)
                app.setWebDavSyncForTest(mgr)

                // 1. First sync enqueues unmetered attachment worker and does NOT run attachment PROPFIND inline
                assertTrue(mgr.syncNow().isSuccess)
                assertFalse(recordedRequests.any { it.method == "PROPFIND" && it.url.contains("/attachments/") })
                val enqueued = wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get()
                assertEquals(1, enqueued.size)
                assertEquals(WorkInfo.State.ENQUEUED, enqueued.single().state)
                assertEquals(NetworkType.UNMETERED, enqueued.single().constraints.requiredNetworkType)
                assertTrue(enqueued.single().constraints.requiresBatteryNotLow())
                assertNull(mgr.state.value.prefs.lastSyncedAttachmentsHash)

                // 2. Running WebDavAttachmentSyncWorker uploads encrypted attachment and persists lastSyncedAttachmentsHash
                val worker = TestListenableWorkerBuilder<WebDavAttachmentSyncWorker>(app).build()
                assertEquals(ListenableWorker.Result.success(), worker.doWork())
                val expectedHash = WebDavSyncManager.attachmentsHash(setOf(attFileName))
                assertEquals(expectedHash, mgr.state.value.prefs.lastSyncedAttachmentsHash)
                assertEquals(expectedHash, store.load().lastSyncedAttachmentsHash)
                assertEquals(1, remoteAttachments.size)

                // 3. Non-304 local text edit without attachment changes -> 0 PROPFIND, no attachment worker enqueued
                wm.cancelUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).result.get()
                wm.pruneWork().result.get()
                recordedRequests.clear()

                val editedTask = task.copy(title = "Read Syllabus (Updated)", updatedAt = 8000L)
                repo.commit(
                    ChangeSet(
                        id = "op-att-2",
                        description = "edit title",
                        changes = listOf(Change.Modify(task, editedTask)),
                        createdAt = 8000L,
                    ),
                )
                assertTrue(mgr.syncNow().isSuccess)
                assertTrue(recordedRequests.any { it.method == "PUT" && it.url.endsWith("/goke-sync.json") })
                assertEquals(
                    0,
                    recordedRequests.count {
                        it.method == "PROPFIND" && (it.url.contains("/attachments/") || it.headers["Depth"] == "1")
                    },
                )
                assertTrue(wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get().isEmpty())

                // 4. Deleting local attachment file causes next syncNow() to enqueue unmetered worker
                Attachments.delete(app, Attachment(name = "Syllabus.pdf", mime = "application/pdf", file = attFileName))
                assertFalse(Attachments.exists(app, attFileName))
                assertTrue(mgr.syncNow().isSuccess)
                val reEnqueued = wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get()
                assertEquals(1, reEnqueued.size)
                assertEquals(WorkInfo.State.ENQUEUED, reEnqueued.single().state)

                // 5. disconnect() cancels pending attachment work and clears lastSyncedAttachmentsHash
                mgr.disconnect()
                assertNull(mgr.state.value.prefs.lastSyncedAttachmentsHash)
                assertNull(store.load().lastSyncedAttachmentsHash)
                assertTrue(
                    wm
                        .getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME)
                        .get()
                        .all { it.state == WorkInfo.State.CANCELLED },
                )
            } finally {
                app.setWebDavSyncForTest(null)
                Attachments.delete(app, Attachment(name = "Syllabus.pdf", mime = "application/pdf", file = attFileName))
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun saveConfigClearsLastSyncedAttachmentsHashWhenTargetOrPassphraseChanges() =
        runBlocking {
            val db = MintDb(app, name = "webdav-att-cfg-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 5000L })
            repo.load()
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse = WebDavHttpResponse(207)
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
                assertTrue(mgr.syncAttachmentsNow().isSuccess)
                val initialHash = mgr.state.value.prefs.lastSyncedAttachmentsHash
                assertNotNull(initialHash)
                assertEquals(initialHash, store.load().lastSyncedAttachmentsHash)

                // Unchanged target and passphrase preserves hash
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "pass-a", false, true)
                assertEquals(initialHash, mgr.state.value.prefs.lastSyncedAttachmentsHash)

                // Changing passphrase clears hash
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "pass-b", false, true)
                assertNull(mgr.state.value.prefs.lastSyncedAttachmentsHash)
                assertNull(store.load().lastSyncedAttachmentsHash)

                // Re-sync then change remotePath -> clears hash
                assertTrue(mgr.syncAttachmentsNow().isSuccess)
                assertNotNull(mgr.state.value.prefs.lastSyncedAttachmentsHash)
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync-2", "pass-b", false, true)
                assertNull(mgr.state.value.prefs.lastSyncedAttachmentsHash)

                // Re-sync then change serverUrl -> clears hash
                assertTrue(mgr.syncAttachmentsNow().isSuccess)
                assertNotNull(mgr.state.value.prefs.lastSyncedAttachmentsHash)
                mgr.saveConfig("https://dav2.example.com", "u", "p", "/goke-sync-2", "pass-b", false, true)
                assertNull(mgr.state.value.prefs.lastSyncedAttachmentsHash)
            } finally {
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun webDavAttachmentSyncWorkerRetriesTransientErrorsWithinCapAndStopsOnPermanentErrors() =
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
                    runAttachmentWorkerWithFailure(error, runAttemptCount = 0),
                )
                assertEquals(
                    "Attempt 1 should retry for ${error.code}",
                    ListenableWorker.Result.retry(),
                    runAttachmentWorkerWithFailure(error, runAttemptCount = 1),
                )
                assertEquals(
                    "Attempt 2 should stop retrying for ${error.code}",
                    ListenableWorker.Result.success(),
                    runAttachmentWorkerWithFailure(error, runAttemptCount = 2),
                )
            }

            val permanentErrors =
                listOf(
                    WebDavException(WebDavErrorCode.AUTH_FAILED, "401", 401),
                    WebDavException(WebDavErrorCode.FORBIDDEN, "403", 403),
                    WebDavException(WebDavErrorCode.CRYPTO_ERROR, "crypto"),
                    SyncCryptoException(SyncCryptoErrorCode.WRONG_PASSPHRASE_OR_CORRUPTED, "wrong passphrase"),
                )
            for (error in permanentErrors) {
                assertEquals(
                    "Permanent error $error should return success immediately",
                    ListenableWorker.Result.success(),
                    runAttachmentWorkerWithFailure(error, runAttemptCount = 0),
                )
            }
        }

    private suspend fun runAttachmentWorkerWithFailure(
        failure: Exception,
        runAttemptCount: Int,
    ): ListenableWorker.Result {
        val db = MintDb(app, name = "webdav-att-worker-${UUID.randomUUID()}.db")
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
            mgr.saveConfig("https://dav.example.com", "student", "app-password", "/goke-sync", "secret", false, true)
            app.setWebDavSyncForTest(mgr)
            val result =
                TestListenableWorkerBuilder<WebDavAttachmentSyncWorker>(app)
                    .setRunAttemptCount(runAttemptCount)
                    .build()
                    .doWork()
            assertNull(mgr.state.value.prefs.lastSyncedAttachmentsHash)
            assertNull(store.load().lastSyncedAttachmentsHash)
            return result
        } finally {
            app.setWebDavSyncForTest(null)
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun ensureAttachmentDownloadedReturnsTypedResultsAndDeduplicatesConcurrentRequests() =
        runBlocking {
            val db = MintDb(app, name = "webdav-ondemand-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 5000L })
            repo.load()

            val fileName = "lecture-${UUID.randomUUID()}.jpg"
            val concurrentFileName = "notes-${UUID.randomUUID()}.pdf"
            val plainBytes = "encrypted-image-bytes".encodeToByteArray()
            val concurrentPlainBytes = "concurrent-pdf-bytes".encodeToByteArray()
            val encryptedBlob = SyncCrypto.encodeAttachmentBlob(plainBytes, passphrase = "secret-pass", iterations = 10_000)
            val concurrentEncryptedBlob =
                SyncCrypto.encodeAttachmentBlob(concurrentPlainBytes, passphrase = "secret-pass", iterations = 10_000)

            val remoteBlobs = linkedMapOf<String, ByteArray>()
            var failWithNetworkError = false
            val getCount = AtomicInteger(0)
            val concurrentStarted = CountDownLatch(1)
            val concurrentRelease = CountDownLatch(1)

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        if (request.method == "GET") {
                            getCount.incrementAndGet()
                            if (failWithNetworkError) {
                                throw WebDavException(WebDavErrorCode.NETWORK_ERROR, "offline")
                            }
                            if (request.url.contains(concurrentFileName)) {
                                concurrentStarted.countDown()
                                concurrentRelease.await(5, TimeUnit.SECONDS)
                            }
                            val found = remoteBlobs.entries.firstOrNull { request.url.contains(it.key) }?.value
                            return if (found != null) {
                                WebDavHttpResponse(200, emptyMap(), found)
                            } else {
                                WebDavHttpResponse(404)
                            }
                        }
                        return WebDavHttpResponse(200)
                    }
                }

            val vault = MemoryWebDavVault()
            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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

                // 1. Unconfigured WebDAV -> NotConfigured, zero network calls
                assertEquals(AttachmentDownloadResult.NotConfigured, mgr.ensureAttachmentDownloaded(fileName))
                assertEquals(0, getCount.get())

                // 2. Configured without passphrase -> MissingPassphrase, zero network calls
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)
                assertEquals(AttachmentDownloadResult.MissingPassphrase, mgr.ensureAttachmentDownloaded(fileName))
                assertTrue(mgr.state.value.attachmentSyncSkippedNoPassphrase)
                assertEquals(0, getCount.get())

                // 3. Configured with passphrase but missing remotely -> NotFound
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "secret-pass", false, true)
                assertEquals(AttachmentDownloadResult.NotFound, mgr.ensureAttachmentDownloaded(fileName))
                assertEquals(1, getCount.get())

                // 4. Network error -> localized Error
                remoteBlobs[fileName] = encryptedBlob
                failWithNetworkError = true
                val netErr = mgr.ensureAttachmentDownloaded(fileName)
                assertTrue(netErr is AttachmentDownloadResult.Error)
                assertEquals(app.getString(R.string.webdav_error_network), (netErr as AttachmentDownloadResult.Error).message)
                failWithNetworkError = false

                // 5. Wrong passphrase -> localized decryption Error
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "wrong-pass", false, true)
                val cryptoErr = mgr.ensureAttachmentDownloaded(fileName)
                assertTrue(cryptoErr is AttachmentDownloadResult.Error)
                assertEquals(
                    app.getString(R.string.webdav_error_wrong_passphrase),
                    (cryptoErr as AttachmentDownloadResult.Error).message,
                )

                // 6. Correct passphrase -> Success, writes decrypted bytes, increments attachmentRevision
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "secret-pass", false, true)
                val revBefore = mgr.attachmentRevision.value
                assertEquals(AttachmentDownloadResult.Success, mgr.ensureAttachmentDownloaded(fileName))
                assertTrue(Attachments.exists(app, fileName))
                assertArrayEquals(plainBytes, Attachments.readBytes(app, fileName))
                assertEquals(revBefore + 1L, mgr.attachmentRevision.value)

                // 7. Subsequent call hits local fast-path with zero network requests
                val callsBeforeFastPath = getCount.get()
                assertEquals(AttachmentDownloadResult.Success, mgr.ensureAttachmentDownloaded(fileName))
                assertEquals(callsBeforeFastPath, getCount.get())

                // 8. Concurrent calls for the same fileName share a single GET request
                remoteBlobs[concurrentFileName] = concurrentEncryptedBlob
                val callsBeforeConcurrent = getCount.get()
                val firstCall = async(Dispatchers.IO) { mgr.ensureAttachmentDownloaded(concurrentFileName) }
                assertTrue(concurrentStarted.await(5, TimeUnit.SECONDS))
                // Drive the second call from the main coroutine while the first is parked inside GET, so
                // it always observes the in-flight deferred regardless of pool scheduling on slow runners.
                val releaser = async(Dispatchers.IO) { concurrentRelease.countDown() }
                val secondCall = mgr.ensureAttachmentDownloaded(concurrentFileName)
                val results = listOf(firstCall.await(), secondCall)
                assertEquals(listOf(AttachmentDownloadResult.Success, AttachmentDownloadResult.Success), results)
                assertEquals(callsBeforeConcurrent + 1, getCount.get())
                assertArrayEquals(concurrentPlainBytes, Attachments.readBytes(app, concurrentFileName))
            } finally {
                Attachments.delete(app, Attachment("img", "image/jpeg", fileName))
                Attachments.delete(app, Attachment("doc", "application/pdf", concurrentFileName))
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun backgroundAttachmentSyncUpdatesStateForMissingPassphraseErrorsAndSuccess() =
        runBlocking {
            val wm = WorkManager.getInstance(app)
            wm.cancelUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).result.get()
            wm.pruneWork().result.get()

            val db = MintDb(app, name = "webdav-att-state-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 5000L })
            repo.load()
            val attFileName = "handout-${UUID.randomUUID()}.pdf"
            val plainBytes = "handout-payload".encodeToByteArray()
            val encryptedBlob = SyncCrypto.encodeAttachmentBlob(plainBytes, passphrase = "sync-secret", iterations = 10_000)

            val task =
                Task(
                    id = "t-state-1",
                    title = "Review Handout",
                    attachments = listOf(Attachment(name = "Handout.pdf", mime = "application/pdf", file = attFileName)),
                    updatedAt = 5000L,
                )
            repo.commit(ChangeSet(id = "op-state-1", description = "add", changes = listOf(Change.Add(task)), createdAt = 5000L))

            var failAttachments = false
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        if (request.url.contains("/attachments/")) {
                            if (failAttachments) {
                                throw WebDavException(WebDavErrorCode.NETWORK_ERROR, "offline")
                            }
                            return when (request.method) {
                                "PROPFIND" -> {
                                    val xml =
                                        """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:"><d:response><d:href>/goke-sync/attachments/$attFileName.enc</d:href></d:response></d:multistatus>"""
                                    WebDavHttpResponse(207, emptyMap(), xml.encodeToByteArray())
                                }

                                "GET" -> {
                                    WebDavHttpResponse(200, emptyMap(), encryptedBlob)
                                }

                                else -> {
                                    WebDavHttpResponse(200)
                                }
                            }
                        }
                        return when (request.method) {
                            "PROPFIND" -> WebDavHttpResponse(207)
                            "GET" -> WebDavHttpResponse(404)
                            "PUT" -> WebDavHttpResponse(204, mapOf("ETag" to "\"e1\""))
                            else -> WebDavHttpResponse(200)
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

                // 1. Empty passphrase -> syncNow marks skipped-no-passphrase and does not enqueue worker
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)
                assertTrue(mgr.syncNow().isSuccess)
                assertTrue(mgr.state.value.attachmentSyncSkippedNoPassphrase)
                assertTrue(wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get().isEmpty())

                // 2. Network error during attachment sync records localized error in state
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "sync-secret", false, true)
                assertFalse(mgr.state.value.attachmentSyncSkippedNoPassphrase)
                failAttachments = true
                assertTrue(mgr.syncAttachmentsNow().isFailure)
                assertFalse(mgr.state.value.attachmentSyncing)
                assertEquals(app.getString(R.string.webdav_error_network), mgr.state.value.lastAttachmentSyncError)

                // 3. Recovery succeeds, downloads missing file, bumps revision, records summary, clears error
                failAttachments = false
                val revBefore = mgr.attachmentRevision.value
                val res = mgr.syncAttachmentsNow()
                assertTrue(res.isSuccess)
                assertFalse(mgr.state.value.attachmentSyncing)
                assertNull(mgr.state.value.lastAttachmentSyncError)
                assertEquals(
                    1,
                    mgr.state.value.lastAttachmentSyncSummary
                        ?.downloaded,
                )
                assertTrue(mgr.attachmentRevision.value > revBefore)
                assertArrayEquals(plainBytes, Attachments.readBytes(app, attFileName))

                // 4. disconnect() clears all attachment sync state
                mgr.disconnect()
                assertFalse(mgr.state.value.attachmentSyncing)
                assertFalse(mgr.state.value.attachmentSyncSkippedNoPassphrase)
                assertNull(mgr.state.value.lastAttachmentSyncSummary)
                assertNull(mgr.state.value.lastAttachmentSyncError)
            } finally {
                Attachments.delete(app, Attachment("Handout.pdf", "application/pdf", attFileName))
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun restoreRemoteBackupSchedulesBackgroundAttachmentSyncWhenReferenced() =
        runBlocking {
            val wm = WorkManager.getInstance(app)
            wm.cancelUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).result.get()
            wm.pruneWork().result.get()

            val db = MintDb(app, name = "webdav-restore-att-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 5000L })
            repo.load()

            val restoredFileName = "restored-${UUID.randomUUID()}.jpg"
            val backupFileName = "backup-20260101-120000.json"
            val restoredSnapshot =
                Snapshot(
                    tasks =
                        listOf(
                            Task(
                                id = "t-restored",
                                title = "Restored Task",
                                attachments = listOf(Attachment(name = "Board.jpg", mime = "image/jpeg", file = restoredFileName)),
                                updatedAt = 9000L,
                            ),
                        ),
                )
            var backupBytes =
                SyncCrypto.encodeBundle(
                    ExportBundle(exportedAt = 9000L, snapshot = restoredSnapshot),
                    passphrase = "restore-secret",
                    iterations = 10_000,
                )

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when {
                            request.method == "GET" && request.url.endsWith("/backups/$backupFileName") -> {
                                WebDavHttpResponse(200, emptyMap(), backupBytes)
                            }

                            request.method == "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            request.method == "PUT" -> {
                                WebDavHttpResponse(204, mapOf("ETag" to "\"e-restored\""))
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
                        client = WebDavClient(transport = transport, clock = { 9500L }),
                        clock = { 9500L },
                    )

                // 1. With passphrase -> restoreRemoteBackup enqueues background attachment sync immediately
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "restore-secret", false, true)
                assertTrue(mgr.restoreRemoteBackup(backupFileName).isSuccess)
                assertNotNull(repo.snapshot.value.find("t-restored"))
                val enqueued = wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get()
                assertEquals(1, enqueued.size)
                assertEquals(WorkInfo.State.ENQUEUED, enqueued.single().state)
                assertFalse(mgr.state.value.attachmentSyncSkippedNoPassphrase)

                // 2. Without passphrase -> restoreRemoteBackup records skipped-no-passphrase and does not enqueue worker
                wm.cancelUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).result.get()
                wm.pruneWork().result.get()
                backupBytes = SyncCrypto.encodeBundle(ExportBundle(exportedAt = 9000L, snapshot = restoredSnapshot), passphrase = null)
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)
                assertTrue(mgr.restoreRemoteBackup(backupFileName).isSuccess)
                assertTrue(mgr.state.value.attachmentSyncSkippedNoPassphrase)
                assertTrue(wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get().isEmpty())
            } finally {
                Attachments.delete(app, Attachment("Board.jpg", "image/jpeg", restoredFileName))
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun streamingSnapshotHashMatchesStringEncodedSha256AcrossAllCollections() {
        val sem1 = Semester(id = "sem-a", name = "Fall", week1Monday = LocalDate.of(2026, 8, 31), updatedAt = 100L)
        val sem2 = Semester(id = "sem-b", name = "Spring", week1Monday = LocalDate.of(2027, 2, 22), updatedAt = 200L)
        val course1 =
            Course(
                id = "c-a",
                semesterId = "sem-a",
                name = "Algorithms",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                updatedAt = 300L,
            )
        val course2 =
            Course(
                id = "c-b",
                semesterId = "sem-b",
                name = "Networks",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(3, 4),
                updatedAt = 400L,
            )
        val ex1 = CourseException(id = "ex-a", courseId = "c-a", week = 1, type = ExceptionType.CANCEL, updatedAt = 500L)
        val ex2 = CourseException(id = "ex-b", courseId = "c-b", week = 2, type = ExceptionType.CANCEL, updatedAt = 600L)
        val ev1 =
            Event(
                id = "ev-a",
                title = "Lab 1",
                start = LocalDateTime.of(2026, 9, 10, 9, 0),
                end = LocalDateTime.of(2026, 9, 10, 10, 0),
                updatedAt = 700L,
            )
        val ev2 =
            Event(
                id = "ev-b",
                title = "Lab 2",
                start = LocalDateTime.of(2026, 9, 11, 9, 0),
                end = LocalDateTime.of(2026, 9, 11, 10, 0),
                updatedAt = 800L,
            )
        val task1 = Task(id = "t-a", title = "Read Ch 1", updatedAt = 900L)
        val task2 = Task(id = "t-b", title = "Read Ch 2", updatedAt = 1000L)
        val list1 = TaskList(id = "l-a", name = "Inbox", updatedAt = 1100L)
        val list2 = TaskList(id = "l-b", name = "Exams", updatedAt = 1200L)
        val focus1 = FocusSession(id = "f-a", taskId = "t-a", startedAt = 1000L, endedAt = 2500L, focusedMinutes = 25, updatedAt = 1300L)
        val focus2 = FocusSession(id = "f-b", taskId = "t-b", startedAt = 3000L, endedAt = 4500L, focusedMinutes = 25, updatedAt = 1400L)
        val tpl1 = TaskTemplate(id = "tpl-a", name = "Review", title = "Weekly Review", updatedAt = 1500L)
        val tpl2 = TaskTemplate(id = "tpl-b", name = "Lab", title = "Lab Report", updatedAt = 1600L)

        val unsorted =
            Snapshot(
                semesters = listOf(sem2, sem1),
                courses = listOf(course2, course1),
                exceptions = listOf(ex2, ex1),
                events = listOf(ev2, ev1),
                tasks = listOf(task2, task1),
                lists = listOf(list2, list1),
                focusSessions = listOf(focus2, focus1),
                taskTemplates = listOf(tpl2, tpl1),
            )
        val canonical =
            Snapshot(
                semesters = listOf(sem1, sem2),
                courses = listOf(course1, course2),
                exceptions = listOf(ex1, ex2),
                events = listOf(ev1, ev2),
                tasks = listOf(task1, task2),
                lists = listOf(list1, list2),
                focusSessions = listOf(focus1, focus2),
                taskTemplates = listOf(tpl1, tpl2),
            )

        val expectedBytes = MintJson.encodeToString(Snapshot.serializer(), canonical).toByteArray(Charsets.UTF_8)
        val expectedHex =
            MessageDigest
                .getInstance("SHA-256")
                .digest(expectedBytes)
                .joinToString("") { "%02x".format(it) }

        assertEquals(expectedHex, WebDavSyncManager.snapshotHash(unsorted))
        assertEquals(expectedHex, WebDavSyncManager.snapshotHash(canonical))
    }

    @Test
    fun repeatedIdleSyncsAndRestoreAvoidRedundantSnapshotHashing() =
        runBlocking {
            val db = MintDb(app, name = "webdav-hash-cache-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 5000L })
            repo.load()
            repo.commit(
                ChangeSet(
                    id = "op-hc-1",
                    description = "seed",
                    changes = listOf(Change.Add(Task(id = "t-hc-1", title = "Initial", updatedAt = 5000L))),
                    createdAt = 5000L,
                ),
            )

            var remoteBytes =
                SyncCrypto.encodeBundle(
                    ExportBundle(exportedAt = 5000L, snapshot = repo.snapshot.value),
                    passphrase = null,
                )
            var currentEtag = "\"etag-hc-1\""
            val backupFileName = "backup-20260905-100000.json"
            val restoreSnapshot = Snapshot(tasks = listOf(Task(id = "t-hc-restored", title = "Restored", updatedAt = 9000L)))
            val backupBytes = SyncCrypto.encodeBundle(ExportBundle(exportedAt = 9000L, snapshot = restoreSnapshot), passphrase = null)

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when {
                            request.method == "GET" && request.url.endsWith("/backups/$backupFileName") -> {
                                WebDavHttpResponse(200, emptyMap(), backupBytes)
                            }

                            request.method == "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            request.method == "GET" -> {
                                if (request.headers["If-None-Match"] == currentEtag) {
                                    WebDavHttpResponse(304, mapOf("ETag" to currentEtag))
                                } else {
                                    WebDavHttpResponse(200, mapOf("ETag" to currentEtag), remoteBytes)
                                }
                            }

                            request.method == "PUT" -> {
                                if (!request.url.contains("/backups/")) {
                                    remoteBytes = request.body ?: ByteArray(0)
                                    currentEtag = if (currentEtag == "\"etag-hc-1\"") "\"etag-hc-2\"" else "\"etag-hc-3\""
                                }
                                WebDavHttpResponse(204, mapOf("ETag" to currentEtag))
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
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)

                // Initial sync skips pre-sync hash (no saved ETag/hash) and computes post-sync hash once
                assertTrue(mgr.syncNow().isSuccess)
                mgr.awaitPendingRemoteBackup()
                assertEquals(1, mgr.snapshotHashComputationCount())

                // Repeated idle 304 syncs hit the reference cache and perform 0 additional hashes
                repeat(3) {
                    assertTrue(mgr.syncNow().isSuccess)
                }
                assertEquals(1, mgr.snapshotHashComputationCount())

                // Local edit changes Snapshot reference -> hashes once before sync and reuses for post-sync
                repo.commit(
                    ChangeSet(
                        id = "op-hc-2",
                        description = "edit",
                        changes = listOf(Change.Add(Task(id = "t-hc-2", title = "Edited", updatedAt = 8000L))),
                        createdAt = 8000L,
                    ),
                )
                assertTrue(mgr.syncNow().isSuccess)
                mgr.awaitPendingRemoteBackup()
                assertEquals(2, mgr.snapshotHashComputationCount())

                // Subsequent idle sync reuses cached hash (0 additional hashes)
                assertTrue(mgr.syncNow().isSuccess)
                assertEquals(2, mgr.snapshotHashComputationCount())

                // restoreRemoteBackup primes the reference cache so the following idle sync performs 0 hashes
                assertTrue(mgr.restoreRemoteBackup(backupFileName).isSuccess)
                assertEquals(3, mgr.snapshotHashComputationCount())
                assertTrue(mgr.syncNow().isSuccess)
                assertEquals(3, mgr.snapshotHashComputationCount())
            } finally {
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun syncNowCompletesBeforeAsyncRollingBackupFinishesAndDisconnectPreventsStaleTimestamp() =
        runBlocking {
            val db = MintDb(app, name = "webdav-async-backup-${UUID.randomUUID()}.db")
            val nowMs = AtomicLong(20_000_000L)
            val repo = Repository(db = db, clock = { nowMs.get() })
            repo.load()
            repo.commit(
                ChangeSet(
                    id = "op-ab-1",
                    description = "add",
                    changes = listOf(Change.Add(Task(id = "t-ab-1", title = "Async Backup", updatedAt = nowMs.get()))),
                    createdAt = nowMs.get(),
                ),
            )

            val backupStarted = CountDownLatch(1)
            val allowBackupFinish = CountDownLatch(1)
            val syncRequests = CopyOnWriteArrayList<WebDavHttpRequest>()
            val backupRequests = CopyOnWriteArrayList<WebDavHttpRequest>()
            var remoteBytes: ByteArray? = null

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        if (request.url.contains("/backups/")) {
                            backupRequests += request
                            if (request.method == "PUT") {
                                backupStarted.countDown()
                                allowBackupFinish.await(5, TimeUnit.SECONDS)
                            }
                            return when (request.method) {
                                "PUT" -> WebDavHttpResponse(201)
                                "PROPFIND" -> WebDavHttpResponse(207, body = "<d:multistatus/>".toByteArray(Charsets.UTF_8))
                                else -> WebDavHttpResponse(200)
                            }
                        }
                        syncRequests += request
                        return when (request.method) {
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
                                remoteBytes = request.body ?: ByteArray(0)
                                WebDavHttpResponse(204, mapOf("ETag" to "\"e2\""))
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
                        client = WebDavClient(transport = transport, clock = { nowMs.get() }),
                        clock = { nowMs.get() },
                    )
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)

                // syncNow returns before background backup completes and releases syncing state
                val res = mgr.syncNow()
                assertTrue(res.isSuccess)
                assertFalse(mgr.state.value.syncing)
                assertEquals(listOf("PROPFIND", "GET", "PUT"), syncRequests.map { it.method })
                assertNull(mgr.state.value.prefs.lastRemoteBackupAt)
                assertTrue("Expected async backup PUT to start in background", backupStarted.await(5, TimeUnit.SECONDS))

                // Once backup finishes, lastRemoteBackupAt is persisted
                allowBackupFinish.countDown()
                mgr.awaitPendingRemoteBackup()
                assertEquals(nowMs.get(), mgr.state.value.prefs.lastRemoteBackupAt)
                assertEquals(nowMs.get(), store.load().lastRemoteBackupAt)
                assertEquals(listOf("PUT", "PROPFIND"), backupRequests.map { it.method })
            } finally {
                allowBackupFinish.countDown()
                scope.cancel()
                db.close()
            }

            // Verify disconnect mid-flight cancels backup and never persists a stale lastRemoteBackupAt
            val db2 = MintDb(app, name = "webdav-async-backup-dc-${UUID.randomUUID()}.db")
            val repo2 = Repository(db = db2, clock = { nowMs.get() })
            repo2.load()
            repo2.commit(
                ChangeSet(
                    id = "op-ab-2",
                    description = "add",
                    changes = listOf(Change.Add(Task(id = "t-ab-2", title = "Disconnect Test", updatedAt = nowMs.get()))),
                    createdAt = nowMs.get(),
                ),
            )
            val backupStarted2 = CountDownLatch(1)
            val allowBackupFinish2 = CountDownLatch(1)
            val transport2 =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        if (request.url.contains("/backups/")) {
                            if (request.method == "PUT") {
                                backupStarted2.countDown()
                                allowBackupFinish2.await(5, TimeUnit.SECONDS)
                            }
                            return WebDavHttpResponse(201)
                        }
                        return when (request.method) {
                            "PROPFIND" -> WebDavHttpResponse(207)
                            "GET" -> WebDavHttpResponse(404)
                            "PUT" -> WebDavHttpResponse(204, mapOf("ETag" to "\"e-dc\""))
                            else -> WebDavHttpResponse(200)
                        }
                    }
                }
            val store2 = WebDavSyncStore(app)
            store2.clear()
            val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val mgr2 =
                    WebDavSyncManager(
                        context = app,
                        repo = repo2,
                        store = store2,
                        vault = MemoryWebDavVault(),
                        scope = scope2,
                        client = WebDavClient(transport = transport2, clock = { nowMs.get() }),
                        clock = { nowMs.get() },
                    )
                mgr2.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)
                assertTrue(mgr2.syncNow().isSuccess)
                assertTrue(backupStarted2.await(5, TimeUnit.SECONDS))
                mgr2.disconnect()
                allowBackupFinish2.countDown()
                mgr2.awaitPendingRemoteBackup()
                assertNull(mgr2.state.value.prefs.lastRemoteBackupAt)
                assertNull(store2.load().lastRemoteBackupAt)
            } finally {
                allowBackupFinish2.countDown()
                scope2.cancel()
                db2.close()
            }
        }

    @Test
    fun idle304SyncSkipsPrefsSaveAndAttachmentWorkerEnqueueWhenReconciled() =
        runBlocking {
            val wm = WorkManager.getInstance(app)
            wm.cancelUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).result.get()
            wm.pruneWork().result.get()

            val db = MintDb(app, name = "webdav-idle304-noop-${UUID.randomUUID()}.db")
            val nowMs = AtomicLong(10_000L)
            val repo = Repository(db = db, clock = { nowMs.get() })
            repo.load()
            val attFileName = "idle304-${UUID.randomUUID()}.pdf"
            assertTrue(Attachments.writeBytes(app, attFileName, "idle-pdf".encodeToByteArray()))
            val task =
                Task(
                    id = "t-idle304",
                    title = "Idle 304 Task",
                    attachments = listOf(Attachment("Idle.pdf", "application/pdf", attFileName)),
                    updatedAt = 10_000L,
                )
            repo.commit(ChangeSet(id = "op-idle304", description = "add", changes = listOf(Change.Add(task)), createdAt = 10_000L))

            val initialRemoteBytes =
                SyncCrypto.encodeBundle(
                    ExportBundle(exportedAt = 10_000L, snapshot = repo.snapshot.value),
                    passphrase = "idle-secret",
                    iterations = 10_000,
                )
            val currentEtag = "\"etag-idle-1\""
            val remoteAttachments = linkedMapOf<String, ByteArray>()
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when {
                            request.method == "PROPFIND" && request.url.contains("/attachments/") -> {
                                val items =
                                    remoteAttachments.keys.joinToString("\n") { "<d:response><d:href>$it</d:href></d:response>" }
                                val xml = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">$items</d:multistatus>"""
                                WebDavHttpResponse(207, emptyMap(), xml.encodeToByteArray())
                            }

                            request.method == "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            request.method == "MKCOL" -> {
                                WebDavHttpResponse(201)
                            }

                            request.method == "PUT" && request.url.contains("/attachments/") -> {
                                remoteAttachments[request.url] = request.body ?: ByteArray(0)
                                WebDavHttpResponse(201)
                            }

                            request.method == "GET" && request.url.endsWith("/goke-sync.json") -> {
                                if (request.headers["If-None-Match"] == currentEtag) {
                                    WebDavHttpResponse(304, mapOf("ETag" to currentEtag))
                                } else {
                                    WebDavHttpResponse(200, mapOf("ETag" to currentEtag), initialRemoteBytes)
                                }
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
            val sp = app.getSharedPreferences("sync", android.content.Context.MODE_PRIVATE)
            val prefChanges = AtomicInteger(0)
            val listener =
                android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                    prefChanges.incrementAndGet()
                }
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
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "idle-secret", false, true)

                // Initial sync (200 with 0 pulled/pushed) + attachment sync reconciles state
                assertTrue(mgr.syncNow().isSuccess)
                assertTrue(mgr.syncAttachmentsNow().isSuccess)
                val persistedSyncAtBeforeIdle = store.load().lastSyncAt
                assertNotNull(persistedSyncAtBeforeIdle)

                wm.cancelUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).result.get()
                wm.pruneWork().result.get()
                prefChanges.set(0)
                sp.registerOnSharedPreferenceChangeListener(listener)

                // Advance clock by 6 hours and run idle 304 sync -> zero sync.xml writes and zero worker enqueues
                nowMs.addAndGet(TimeUnit.HOURS.toMillis(6))
                assertTrue(mgr.syncNow().isSuccess)
                assertEquals(0, prefChanges.get())
                assertEquals(persistedSyncAtBeforeIdle, store.load().lastSyncAt)
                assertEquals(nowMs.get(), mgr.state.value.prefs.lastSyncAt)
                assertTrue(wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get().isEmpty())
            } finally {
                sp.unregisterOnSharedPreferenceChangeListener(listener)
                Attachments.delete(app, Attachment("Idle.pdf", "application/pdf", attFileName))
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun missingRemoteAttachmentPersistsReconciledStateAndPreventsRepeatWorkerEnqueue() =
        runBlocking {
            val wm = WorkManager.getInstance(app)
            wm.cancelUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).result.get()
            wm.pruneWork().result.get()

            val db = MintDb(app, name = "webdav-missing-remote-${UUID.randomUUID()}.db")
            val nowMs = AtomicLong(20_000L)
            val repo = Repository(db = db, clock = { nowMs.get() })
            repo.load()
            val missingFile = "missing-both-${UUID.randomUUID()}.pdf"
            val newFile = "newly-added-${UUID.randomUUID()}.jpg"
            val task =
                Task(
                    id = "t-missing",
                    title = "Missing Attachment",
                    attachments = listOf(Attachment("Gone.pdf", "application/pdf", missingFile)),
                    updatedAt = 20_000L,
                )
            repo.commit(ChangeSet(id = "op-missing-1", description = "add", changes = listOf(Change.Add(task)), createdAt = 20_000L))

            var snapshotBytes: ByteArray? = null
            var etagCounter = 0
            val remoteAttachments = linkedMapOf<String, ByteArray>()
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when {
                            request.method == "PROPFIND" && request.url.contains("/attachments/") -> {
                                val items =
                                    remoteAttachments.keys.joinToString("\n") { "<d:response><d:href>$it</d:href></d:response>" }
                                val xml = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">$items</d:multistatus>"""
                                WebDavHttpResponse(207, emptyMap(), xml.encodeToByteArray())
                            }

                            request.method == "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            request.method == "MKCOL" -> {
                                WebDavHttpResponse(201)
                            }

                            request.method == "GET" && request.url.endsWith("/goke-sync.json") -> {
                                val bytes = snapshotBytes
                                val etag = "\"e$etagCounter\""
                                when {
                                    bytes == null -> WebDavHttpResponse(404)
                                    request.headers["If-None-Match"] == etag -> WebDavHttpResponse(304, mapOf("ETag" to etag))
                                    else -> WebDavHttpResponse(200, mapOf("ETag" to etag), bytes)
                                }
                            }

                            request.method == "PUT" && request.url.endsWith("/goke-sync.json") -> {
                                snapshotBytes = request.body ?: ByteArray(0)
                                etagCounter++
                                WebDavHttpResponse(204, mapOf("ETag" to "\"e$etagCounter\""))
                            }

                            request.method == "GET" && request.url.contains("/attachments/") -> {
                                val data = remoteAttachments[request.url]
                                if (data != null) WebDavHttpResponse(200, emptyMap(), data) else WebDavHttpResponse(404)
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
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "missing-secret", false, true)

                // 1. Initial sync enqueues attachment worker because lastSyncedAttachmentsHash is null
                assertTrue(mgr.syncNow().isSuccess)
                assertEquals(1, wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get().size)

                // 2. syncAttachmentsNow reports missingRemote and persists reconciled hash + tombstone set
                val summary = mgr.syncAttachmentsNow().getOrThrow()
                assertEquals(setOf(missingFile), summary.missingRemote)
                val expectedHash = WebDavSyncManager.attachmentsHash(setOf(missingFile))
                assertEquals(expectedHash, mgr.state.value.prefs.lastSyncedAttachmentsHash)
                assertEquals(setOf(missingFile), mgr.state.value.prefs.missingRemoteAttachments)
                assertEquals(setOf(missingFile), store.load().missingRemoteAttachments)

                // 3. Subsequent 304 sync AND text-only 200 sync do NOT re-enqueue attachment worker
                wm.cancelUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).result.get()
                wm.pruneWork().result.get()
                nowMs.addAndGet(TimeUnit.HOURS.toMillis(6))
                assertTrue(mgr.syncNow().isSuccess)
                assertTrue(wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get().isEmpty())

                val textEdited = task.copy(title = "Text Only Edit", updatedAt = nowMs.incrementAndGet())
                repo.commit(
                    ChangeSet(
                        id = "op-missing-2",
                        description = "edit title",
                        changes = listOf(Change.Modify(task, textEdited)),
                        createdAt = nowMs.get(),
                    ),
                )
                assertTrue(mgr.syncNow().isSuccess)
                assertTrue(wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get().isEmpty())

                // 4. Changing referenced attachment set invalidates hash and re-enqueues attachment worker
                assertTrue(Attachments.writeBytes(app, newFile, "new-image".encodeToByteArray()))
                val withNewAttachment =
                    textEdited.copy(
                        attachments = textEdited.attachments + Attachment("New.jpg", "image/jpeg", newFile),
                        updatedAt = nowMs.incrementAndGet(),
                    )
                repo.commit(
                    ChangeSet(
                        id = "op-missing-3",
                        description = "add attachment",
                        changes = listOf(Change.Modify(textEdited, withNewAttachment)),
                        createdAt = nowMs.get(),
                    ),
                )
                assertTrue(mgr.syncNow().isSuccess)
                assertEquals(1, wm.getWorkInfosForUniqueWork(PeriodicSync.WEBDAV_ATTACHMENT_WORK_NAME).get().size)

                // 5. Manual resync recovers missingFile once it reappears remotely and clears tombstone
                val recoveredBytes = "recovered-pdf".encodeToByteArray()
                remoteAttachments["https://dav.example.com/goke-sync/attachments/$missingFile.enc"] =
                    SyncCrypto.encodeAttachmentBlob(recoveredBytes, passphrase = "missing-secret", iterations = 10_000)
                val resyncSummary = mgr.syncAttachmentsNow(requireEnabled = false).getOrThrow()
                assertEquals(1, resyncSummary.downloaded)
                assertTrue(resyncSummary.missingRemote.isEmpty())
                assertTrue(
                    mgr.state.value.prefs.missingRemoteAttachments
                        .isEmpty(),
                )
                assertTrue(store.load().missingRemoteAttachments.isEmpty())
                assertArrayEquals(recoveredBytes, Attachments.readBytes(app, missingFile))
            } finally {
                Attachments.delete(app, Attachment("Gone.pdf", "application/pdf", missingFile))
                Attachments.delete(app, Attachment("New.jpg", "image/jpeg", newFile))
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun streamingDownloadRejectsCorruptedTagWithoutLeavingPartialOrTempFiles() =
        runBlocking {
            val db = MintDb(app, name = "webdav-corrupt-tag-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 5000L })
            repo.load()

            val fileName = "corrupt-${UUID.randomUUID()}.bin"
            val plain = ByteArray(140_000) { ((it * 19) and 0xFF).toByte() }
            val validBlob = SyncCrypto.encodeAttachmentBlob(plain, passphrase = "tag-secret", iterations = 10_000)
            val env =
                MintJson.decodeFromString(SyncEnvelope.serializer(), validBlob.toString(Charsets.UTF_8))
            val rawCt =
                java.util.Base64
                    .getDecoder()
                    .decode(env.ciphertext)
            rawCt[rawCt.lastIndex] = (rawCt[rawCt.lastIndex].toInt() xor 0x5A).toByte()
            val corruptedBlob =
                MintJson
                    .encodeToString(
                        SyncEnvelope.serializer(),
                        env.copy(
                            ciphertext =
                                java.util.Base64
                                    .getEncoder()
                                    .encodeToString(rawCt),
                        ),
                    ).toByteArray(Charsets.UTF_8)

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        if (request.method == "GET") {
                            WebDavHttpResponse(200, emptyMap(), corruptedBlob)
                        } else {
                            WebDavHttpResponse(200)
                        }
                }

            val vault = MemoryWebDavVault()
            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "tag-secret", false, true)

                val result = mgr.ensureAttachmentDownloaded(fileName)
                assertTrue(result is AttachmentDownloadResult.Error)
                assertEquals(
                    app.getString(R.string.webdav_error_wrong_passphrase),
                    (result as AttachmentDownloadResult.Error).message,
                )
                assertFalse(Attachments.exists(app, fileName))
                val leftoverTemps =
                    Attachments
                        .dir(app)
                        .listFiles { f -> f.name.startsWith(".tmp-") }
                        .orEmpty()
                assertTrue("Expected no leftover .tmp-* files", leftoverTemps.isEmpty())
            } finally {
                Attachments.delete(app, Attachment("corrupt.bin", "application/octet-stream", fileName))
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun remoteBackupsStateModelsIdleLoadingLoadedErrorAndCoalescesConcurrentRefresh() =
        runBlocking {
            val db = MintDb(app, name = "webdav-backups-state-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 10_000L })
            repo.load()

            val backupsPropfindCount = AtomicInteger(0)
            val backupsPropfindStarted = CountDownLatch(1)
            val allowBackupsPropfind = CountDownLatch(1)
            var backupsMode = "error"
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        if (request.method == "PROPFIND" && request.url.contains("/backups/")) {
                            val attempt = backupsPropfindCount.incrementAndGet()
                            if (attempt == 1) {
                                backupsPropfindStarted.countDown()
                                allowBackupsPropfind.await(5, TimeUnit.SECONDS)
                            }
                            return when (backupsMode) {
                                "error" -> {
                                    WebDavHttpResponse(503)
                                }

                                "empty" -> {
                                    WebDavHttpResponse(404)
                                }

                                else -> {
                                    WebDavHttpResponse(
                                        207,
                                        body =
                                            """
                                            <d:multistatus xmlns:d="DAV:">
                                              <d:response><d:href>/goke-sync/backups/backup-20260102-120000.json</d:href></d:response>
                                            </d:multistatus>
                                            """.trimIndent().toByteArray(),
                                    )
                                }
                            }
                        }
                        return WebDavHttpResponse(500)
                    }
                }

            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val mgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = MemoryWebDavVault(),
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 10_000L }),
                        clock = { 10_000L },
                    )
                assertEquals(RemoteBackupsState.Idle, mgr.state.value.backupsState)
                assertNull(mgr.state.value.lastBackupRestoreError)

                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)
                assertTrue(mgr.syncNow().isFailure)
                val parentSyncError = mgr.state.value.lastError
                assertNotNull(parentSyncError)

                // Concurrent refreshes coalesce into a single PROPFIND and surface Loading -> Error without altering lastError.
                // Start the second refresh UNDISPATCHED so it synchronously enters refreshRemoteBackups() and attaches to
                // the in-flight deferred before allowBackupsPropfind is released, eliminating any scheduling race on CI.
                val first = async(Dispatchers.Default) { mgr.refreshRemoteBackups() }
                assertTrue(backupsPropfindStarted.await(5, TimeUnit.SECONDS))
                assertEquals(RemoteBackupsState.Loading, mgr.state.value.backupsState)
                val second = async(start = CoroutineStart.UNDISPATCHED) { mgr.refreshRemoteBackups() }
                allowBackupsPropfind.countDown()
                val results = listOf(first.await(), second.await())
                assertTrue(results.all { it.isFailure })
                assertEquals(1, backupsPropfindCount.get())
                assertTrue(mgr.state.value.backupsState is RemoteBackupsState.Error)
                assertEquals(parentSyncError, mgr.state.value.lastError)

                // Subsequent empty fetch clears list error and records verified Loaded(emptyList())
                backupsMode = "empty"
                assertTrue(mgr.refreshRemoteBackups().isSuccess)
                assertEquals(RemoteBackupsState.Loaded(emptyList()), mgr.state.value.backupsState)
                assertEquals(parentSyncError, mgr.state.value.lastError)

                // Populated fetch records Loaded with parsed backup info
                backupsMode = "populated"
                assertTrue(mgr.refreshRemoteBackups().isSuccess)
                val loaded = mgr.state.value.backupsState as RemoteBackupsState.Loaded
                assertEquals(listOf("backup-20260102-120000.json"), loaded.backups.map { it.fileName })
                assertEquals(parentSyncError, mgr.state.value.lastError)
            } finally {
                allowBackupsPropfind.countDown()
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun restoreRemoteBackupFailureIsolatesErrorAndTargetChangeOrDisconnectResetsState() =
        runBlocking {
            val db = MintDb(app, name = "webdav-restore-err-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 20_000L })
            repo.load()

            val backupName = "backup-20260103-083000.json"
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when {
                            request.method == "PROPFIND" && request.url.contains("/backups/") -> {
                                WebDavHttpResponse(
                                    207,
                                    body =
                                        """
                                        <d:multistatus xmlns:d="DAV:">
                                          <d:response><d:href>/goke-sync/backups/$backupName</d:href></d:response>
                                        </d:multistatus>
                                        """.trimIndent().toByteArray(),
                                )
                            }

                            request.method == "GET" && request.url.endsWith("/backups/$backupName") -> {
                                WebDavHttpResponse(503)
                            }

                            else -> {
                                WebDavHttpResponse(500)
                            }
                        }
                }

            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val mgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = MemoryWebDavVault(),
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 20_000L }),
                        clock = { 20_000L },
                    )
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)
                assertTrue(mgr.refreshRemoteBackups().isSuccess)
                assertTrue(mgr.state.value.backupsState is RemoteBackupsState.Loaded)

                // Seed a parent sync error and ensure restore failure leaves it untouched
                assertTrue(mgr.syncNow().isFailure)
                val parentSyncError = mgr.state.value.lastError
                assertNotNull(parentSyncError)

                val restoreResult = mgr.restoreRemoteBackup(backupName)
                assertTrue(restoreResult.isFailure)
                assertEquals(parentSyncError, mgr.state.value.lastError)
                assertNull(mgr.state.value.restoringBackupFileName)
                val restoreError = mgr.state.value.lastBackupRestoreError
                assertNotNull(restoreError)
                assertEquals(backupName, restoreError!!.fileName)
                assertEquals(app.getString(R.string.webdav_error_server, 503), restoreError.message)
                val loadedAfterFailure = mgr.state.value.backupsState as RemoteBackupsState.Loaded
                assertEquals(listOf(backupName), loadedAfterFailure.backups.map { it.fileName })

                // Saving non-target fields preserves loaded backups and restore error
                mgr.saveConfig("https://dav.example.com", "u2", "p2", "/goke-sync", "", false, true)
                assertTrue(mgr.state.value.backupsState is RemoteBackupsState.Loaded)
                assertNotNull(mgr.state.value.lastBackupRestoreError)

                // Changing remotePath (or URL/passphrase) resets backupsState to Idle and clears restore error
                mgr.saveConfig("https://dav.example.com", "u2", "p2", "/goke-sync-v2", "", false, true)
                assertEquals(RemoteBackupsState.Idle, mgr.state.value.backupsState)
                assertNull(mgr.state.value.lastBackupRestoreError)

                // Disconnect also resets backupsState to Idle and clears restore error
                assertTrue(mgr.refreshRemoteBackups().isSuccess)
                assertTrue(mgr.restoreRemoteBackup(backupName).isFailure)
                assertNotNull(mgr.state.value.lastBackupRestoreError)
                mgr.disconnect()
                assertEquals(RemoteBackupsState.Idle, mgr.state.value.backupsState)
                assertNull(mgr.state.value.lastBackupRestoreError)
                assertNull(mgr.state.value.restoringBackupFileName)
            } finally {
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun restoreRemoteBackupSavesPreRestoreSnapshotAndPushesBeforeReplacingLocalData() =
        runBlocking {
            val db = MintDb(app, name = "webdav-restore-order-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 30_000L })
            repo.load()
            val localTask = Task(id = "t-local-before", title = "Current Local Schedule", updatedAt = 30_000L)
            repo.commit(
                ChangeSet(
                    id = "op-local-before",
                    description = "add local",
                    changes = listOf(Change.Add(localTask)),
                    createdAt = 30_000L,
                ),
            )

            val backupName = "backup-20260905-100000.json"
            val remoteTask = Task(id = "t-remote-target", title = "Target Remote Backup", updatedAt = 25_000L)
            val backupBundle = ExportBundle(exportedAt = 25_000L, snapshot = Snapshot(tasks = listOf(remoteTask)))
            val backupBytes = SyncCrypto.encodeBundle(backupBundle, passphrase = null)

            val events = CopyOnWriteArrayList<String>()
            var savedSnapshotFile: java.io.File? = null
            var localStillPresentDuringPut = false
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when {
                            request.method == "GET" && request.url.endsWith("/backups/$backupName") -> {
                                events += "GET_BACKUP"
                                WebDavHttpResponse(200, emptyMap(), backupBytes)
                            }

                            request.method == "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            request.method == "PUT" -> {
                                events += "PUT_SNAPSHOT"
                                // Verify local SQLite has NOT been replaced yet when pushSnapshotDirect executes
                                localStillPresentDuringPut =
                                    repo.snapshot.value.find("t-local-before") != null &&
                                    repo.snapshot.value.find("t-remote-target") == null
                                WebDavHttpResponse(204, mapOf("ETag" to "\"e-pushed\""))
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                }

            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val mgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = MemoryWebDavVault(),
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 35_000L }),
                        clock = { 35_000L },
                        savePreRestoreSnapshot = { snap ->
                            events += "SAVE_PRE_RESTORE"
                            AutoBackup.savePreRestoreSnapshot(app, snap, now = 35_000L).also { res ->
                                savedSnapshotFile = res.getOrNull()
                            }
                        },
                    )
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)

                val result = mgr.restoreRemoteBackup(backupName)
                assertTrue(result.isSuccess)
                assertEquals(listOf("GET_BACKUP", "SAVE_PRE_RESTORE", "PUT_SNAPSHOT"), events)
                assertTrue("Local data must remain intact until remote PUT succeeds", localStillPresentDuringPut)

                // Verify local SQLite was replaced after PUT succeeded and prefs updated
                assertNull(repo.snapshot.value.find("t-local-before"))
                assertNotNull(repo.snapshot.value.find("t-remote-target"))
                assertEquals("\"e-pushed\"", mgr.state.value.prefs.lastEtag)
                assertEquals(
                    WebDavSyncManager.snapshotHash(backupBundle.snapshot),
                    mgr.state.value.prefs.lastSyncedSnapshotHash,
                )

                // Verify written pre-restore-*.json file exists and contains the previous local schedule
                val preRestoreFile = savedSnapshotFile
                assertNotNull(preRestoreFile)
                assertTrue(preRestoreFile!!.exists())
                assertTrue(preRestoreFile.name.startsWith("pre-restore-"))
                assertTrue(preRestoreFile.name.endsWith(".json"))
                val recovered = ExportBundle.fromJson(preRestoreFile.readText(Charsets.UTF_8))
                assertNotNull(recovered.snapshot.find("t-local-before"))
                assertNull(recovered.snapshot.find("t-remote-target"))
            } finally {
                savedSnapshotFile?.delete()
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun restoreRemoteBackupAbortsWithoutRemotePushOrLocalWriteWhenPreRestoreSnapshotFails() =
        runBlocking {
            val db = MintDb(app, name = "webdav-restore-snapfail-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 40_000L })
            repo.load()
            val localTask = Task(id = "t-local-keep", title = "Keep Me", updatedAt = 40_000L)
            repo.commit(
                ChangeSet(
                    id = "op-keep",
                    description = "add local",
                    changes = listOf(Change.Add(localTask)),
                    createdAt = 40_000L,
                ),
            )

            val backupName = "backup-20260905-110000.json"
            val remoteTask = Task(id = "t-remote-aborted", title = "Should Not Apply", updatedAt = 39_000L)
            val backupBytes =
                SyncCrypto.encodeBundle(
                    ExportBundle(exportedAt = 39_000L, snapshot = Snapshot(tasks = listOf(remoteTask))),
                    passphrase = null,
                )

            val putCount = AtomicInteger(0)
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when {
                            request.method == "GET" && request.url.endsWith("/backups/$backupName") -> {
                                WebDavHttpResponse(200, emptyMap(), backupBytes)
                            }

                            request.method == "PUT" -> {
                                putCount.incrementAndGet()
                                WebDavHttpResponse(204, mapOf("ETag" to "\"should-not-happen\""))
                            }

                            else -> {
                                WebDavHttpResponse(207)
                            }
                        }
                }

            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val mgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = MemoryWebDavVault(),
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 45_000L }),
                        clock = { 45_000L },
                        savePreRestoreSnapshot = { Result.failure(IOException("disk full")) },
                    )
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)

                val result = mgr.restoreRemoteBackup(backupName)
                assertTrue(result.isFailure)
                assertEquals(0, putCount.get())
                assertNotNull(repo.snapshot.value.find("t-local-keep"))
                assertNull(repo.snapshot.value.find("t-remote-aborted"))
                val err = mgr.state.value.lastBackupRestoreError
                assertNotNull(err)
                assertEquals(backupName, err!!.fileName)
                assertEquals(app.getString(R.string.webdav_error_pre_restore_snapshot_failed), err.message)
            } finally {
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun restoreRemoteBackupPushFailureLeavesLocalSqliteAndSyncMetadataUnchanged() =
        runBlocking {
            val db = MintDb(app, name = "webdav-restore-pushfail-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 50_000L })
            repo.load()
            val localTask = Task(id = "t-local-intact", title = "Intact Local Task", updatedAt = 50_000L)
            repo.commit(
                ChangeSet(
                    id = "op-intact",
                    description = "add local",
                    changes = listOf(Change.Add(localTask)),
                    createdAt = 50_000L,
                ),
            )

            val backupName = "backup-20260905-120000.json"
            val remoteTask = Task(id = "t-remote-failed-push", title = "Remote Target", updatedAt = 49_000L)
            val backupBytes =
                SyncCrypto.encodeBundle(
                    ExportBundle(exportedAt = 49_000L, snapshot = Snapshot(tasks = listOf(remoteTask))),
                    passphrase = null,
                )

            var failPush = false
            var currentRemoteBytes: ByteArray? = null
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when {
                            request.method == "GET" && request.url.endsWith("/backups/$backupName") -> {
                                WebDavHttpResponse(200, emptyMap(), backupBytes)
                            }

                            request.method == "GET" -> {
                                val bytes = currentRemoteBytes
                                if (bytes == null) WebDavHttpResponse(404) else WebDavHttpResponse(200, mapOf("ETag" to "\"e-initial\""), bytes)
                            }

                            request.method == "PUT" && !request.url.contains("/backups/") -> {
                                if (failPush) {
                                    throw WebDavException(WebDavErrorCode.NETWORK_ERROR, "connection reset")
                                }
                                currentRemoteBytes = request.body
                                WebDavHttpResponse(204, mapOf("ETag" to "\"e-initial\""))
                            }

                            request.method == "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                }

            val store = WebDavSyncStore(app)
            store.clear()
            var savedSnapshotFile: java.io.File? = null
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val mgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = MemoryWebDavVault(),
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 55_000L }),
                        clock = { 55_000L },
                        savePreRestoreSnapshot = { snap ->
                            AutoBackup.savePreRestoreSnapshot(app, snap, now = 55_000L).also { res ->
                                savedSnapshotFile = res.getOrNull()
                            }
                        },
                    )
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)
                // Seed initial sync metadata (lastEtag, lastSyncedSnapshotHash)
                assertTrue(mgr.syncNow().isSuccess)
                val preRestoreEtag = mgr.state.value.prefs.lastEtag
                val preRestoreHash = mgr.state.value.prefs.lastSyncedSnapshotHash
                assertEquals("\"e-initial\"", preRestoreEtag)
                assertNotNull(preRestoreHash)

                // Now simulate network error during pushSnapshotDirect
                failPush = true
                val result = mgr.restoreRemoteBackup(backupName)
                assertTrue(result.isFailure)

                // Local SQLite records and sync metadata must remain completely unchanged
                assertNotNull(repo.snapshot.value.find("t-local-intact"))
                assertNull(repo.snapshot.value.find("t-remote-failed-push"))
                val persistedDbRecords = db.loadRecords().map { it.id }.toSet()
                assertTrue("t-local-intact" in persistedDbRecords)
                assertFalse("t-remote-failed-push" in persistedDbRecords)
                assertEquals(preRestoreEtag, mgr.state.value.prefs.lastEtag)
                assertEquals(preRestoreHash, mgr.state.value.prefs.lastSyncedSnapshotHash)
                assertEquals(preRestoreEtag, store.load().lastEtag)
                assertEquals(preRestoreHash, store.load().lastSyncedSnapshotHash)
                assertNotNull(savedSnapshotFile)
                assertTrue(savedSnapshotFile!!.exists())
                assertEquals(
                    app.getString(R.string.webdav_error_network),
                    mgr.state.value.lastBackupRestoreError
                        ?.message,
                )
            } finally {
                savedSnapshotFile?.delete()
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun optimisticPutReusesSnapshotHashFallsBackOn412AndHandlesMissingEtag() =
        runBlocking {
            val db = MintDb(app, name = "webdav-opt-put-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 10_000L })
            repo.load()
            val t1 = Task(id = "t-opt-1", title = "Initial", updatedAt = 10_000L)
            repo.commit(ChangeSet(id = "op-opt-1", description = "add", changes = listOf(Change.Add(t1)), createdAt = 10_000L))

            var remoteBytes =
                SyncCrypto.encodeBundle(
                    ExportBundle(exportedAt = 10_000L, snapshot = repo.snapshot.value),
                    passphrase = "shared-secret",
                    iterations = 10_000,
                )
            var currentEtag = "\"e-1\""
            var nextPutEtag: String? = "\"e-2\""
            val recordedRequests = CopyOnWriteArrayList<WebDavHttpRequest>()

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        // Ignore asynchronous rolling-backup requests launched on Dispatchers.IO so
                        // they neither race with recordedRequests nor overwrite remoteBytes/currentEtag.
                        if (request.url.contains("/backups/")) {
                            return when (request.method) {
                                "PROPFIND" -> WebDavHttpResponse(207, body = "<d:multistatus/>".toByteArray(Charsets.UTF_8))
                                "PUT" -> WebDavHttpResponse(204)
                                else -> WebDavHttpResponse(200)
                            }
                        }
                        recordedRequests += request
                        return when (request.method) {
                            "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            "GET" -> {
                                WebDavHttpResponse(200, mapOf("ETag" to currentEtag), remoteBytes)
                            }

                            "PUT" -> {
                                val ifMatch = request.headers["If-Match"]
                                if (ifMatch != null && ifMatch != currentEtag) {
                                    WebDavHttpResponse(412)
                                } else {
                                    remoteBytes = request.body ?: ByteArray(0)
                                    val respEtag = nextPutEtag
                                    if (respEtag != null) {
                                        currentEtag = respEtag
                                        WebDavHttpResponse(204, mapOf("ETag" to respEtag))
                                    } else {
                                        WebDavHttpResponse(204)
                                    }
                                }
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                    }
                }

            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val mgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = MemoryWebDavVault(),
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 12_000L }),
                        clock = { 12_000L },
                    )
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "shared-secret", false, true)
                assertTrue(mgr.syncNow().isSuccess)
                assertEquals("\"e-1\"", mgr.state.value.prefs.lastEtag)

                // 1. Single-device local edit -> optimistic PUT (1 HTTP call, 1 snapshotHash computation)
                val t2 = Task(id = "t-opt-2", title = "Local Edit", updatedAt = 13_000L)
                repo.commit(ChangeSet(id = "op-opt-2", description = "edit", changes = listOf(Change.Add(t2)), createdAt = 13_000L))
                recordedRequests.clear()
                val hashesBefore = mgr.snapshotHashComputationCount()
                assertTrue(mgr.syncNow().isSuccess)
                assertEquals(listOf("PUT"), recordedRequests.map { it.method })
                assertEquals("\"e-1\"", recordedRequests.single().headers["If-Match"])
                assertEquals(hashesBefore + 1, mgr.snapshotHashComputationCount())
                assertEquals("\"e-2\"", mgr.state.value.prefs.lastEtag)
                assertEquals(
                    WebDavSyncManager.snapshotHash(repo.snapshot.value),
                    mgr.state.value.prefs.lastSyncedSnapshotHash,
                )

                // 2. Concurrent remote edit -> optimistic PUT gets 412 -> falls back to PROPFIND + GET + merge + PUT
                val remoteConcurrentTask = Task(id = "t-remote-concurrent", title = "From iOS", updatedAt = 14_000L)
                val remoteSnapshot = repo.snapshot.value.put(remoteConcurrentTask)
                remoteBytes =
                    SyncCrypto.encodeBundle(
                        ExportBundle(exportedAt = 14_000L, snapshot = remoteSnapshot),
                        passphrase = "shared-secret",
                        iterations = 10_000,
                    )
                currentEtag = "\"e-remote\""
                nextPutEtag = "\"e-3\""

                val t3 = Task(id = "t-opt-3", title = "Local Concurrent", updatedAt = 14_500L)
                repo.commit(ChangeSet(id = "op-opt-3", description = "edit3", changes = listOf(Change.Add(t3)), createdAt = 14_500L))
                recordedRequests.clear()
                assertTrue(mgr.syncNow().isSuccess)
                assertEquals(listOf("PUT", "PROPFIND", "GET", "PUT"), recordedRequests.map { it.method })
                assertEquals("\"e-2\"", recordedRequests[0].headers["If-Match"])
                assertNull(recordedRequests[2].headers["If-None-Match"])
                assertEquals("\"e-remote\"", recordedRequests[3].headers["If-Match"])
                assertEquals("\"e-3\"", mgr.state.value.prefs.lastEtag)
                assertNotNull(repo.snapshot.value.find("t-remote-concurrent"))
                assertNotNull(repo.snapshot.value.find("t-opt-3"))

                // 3. Server omits ETag on optimistic PUT -> lastEtag becomes null -> next edit uses standard path
                nextPutEtag = null
                val t4 = Task(id = "t-opt-4", title = "Missing ETag Edit", updatedAt = 15_000L)
                repo.commit(ChangeSet(id = "op-opt-4", description = "edit4", changes = listOf(Change.Add(t4)), createdAt = 15_000L))
                recordedRequests.clear()
                assertTrue(mgr.syncNow().isSuccess)
                assertEquals(listOf("PUT"), recordedRequests.map { it.method })
                assertNull(mgr.state.value.prefs.lastEtag)

                nextPutEtag = "\"e-5\""
                val t5 = Task(id = "t-opt-5", title = "After Missing ETag", updatedAt = 16_000L)
                repo.commit(ChangeSet(id = "op-opt-5", description = "edit5", changes = listOf(Change.Add(t5)), createdAt = 16_000L))
                recordedRequests.clear()
                assertTrue(mgr.syncNow().isSuccess)
                assertEquals(listOf("PROPFIND", "GET", "PUT"), recordedRequests.map { it.method })
                assertEquals("\"e-5\"", mgr.state.value.prefs.lastEtag)
                mgr.awaitPendingRemoteBackup()
            } finally {
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun localEditsCoalesceWith15SecondDebounceAndFlushOnBackgrounding() =
        runBlocking {
            assertEquals(15_000L, WebDavSyncManager.DEBOUNCE_MS)

            val db = MintDb(app, name = "webdav-debounce-flush-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 20_000L })
            repo.load()

            var remoteBytes =
                SyncCrypto.encodeBundle(
                    ExportBundle(exportedAt = 20_000L, snapshot = repo.snapshot.value),
                    passphrase = null,
                )
            var currentEtag = "\"e-init\""
            val putCount = AtomicInteger(0)
            val totalRequests = AtomicInteger(0)
            val firstFlushLatch = CountDownLatch(1)

            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        if (request.url.contains("/backups/")) {
                            return when (request.method) {
                                "PROPFIND" -> WebDavHttpResponse(207)
                                "PUT" -> WebDavHttpResponse(204)
                                else -> WebDavHttpResponse(200)
                            }
                        }
                        totalRequests.incrementAndGet()
                        return when (request.method) {
                            "PROPFIND" -> {
                                WebDavHttpResponse(207)
                            }

                            "GET" -> {
                                WebDavHttpResponse(200, mapOf("ETag" to currentEtag), remoteBytes)
                            }

                            "PUT" -> {
                                remoteBytes = request.body ?: ByteArray(0)
                                val n = putCount.incrementAndGet()
                                currentEtag = "\"e-put-$n\""
                                firstFlushLatch.countDown()
                                WebDavHttpResponse(204, mapOf("ETag" to currentEtag))
                            }

                            else -> {
                                WebDavHttpResponse(200)
                            }
                        }
                    }
                }

            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                // Part A: Rapid edits coalesce into a single sync
                val coalescingMgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = MemoryWebDavVault(),
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 21_000L }),
                        clock = { 21_000L },
                        debounceMs = 150L,
                    )
                coalescingMgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)
                assertTrue(coalescingMgr.syncNow().isSuccess)
                val putsAfterInit = putCount.get()

                repeat(3) { i ->
                    repo.commit(
                        ChangeSet(
                            id = "op-coal-$i",
                            description = "coal-$i",
                            changes = listOf(Change.Add(Task(id = "t-coal-$i", title = "Coal $i", updatedAt = 21_100L + i))),
                            createdAt = 21_100L + i,
                        ),
                    )
                    coalescingMgr.onLocalSnapshotChanged()
                }
                coalescingMgr.awaitPendingDebouncedSync()
                assertEquals(putsAfterInit + 1, putCount.get())

                // Part B: 15-second debounce cancels and flushes immediately on flushPendingSyncIfNeeded() and GokeApp backgrounding
                val flushMgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = MemoryWebDavVault(),
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 22_000L }),
                        clock = { 22_000L },
                        debounceMs = WebDavSyncManager.DEBOUNCE_MS,
                    )
                flushMgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "", false, true)

                // Flushing without pending local edits does zero network I/O
                val requestsBeforeIdleFlush = totalRequests.get()
                flushMgr.flushPendingSyncIfNeeded()
                flushMgr.awaitPendingDebouncedSync()
                assertEquals(requestsBeforeIdleFlush, totalRequests.get())

                // Pending local edit with 15s debounce flushes immediately on flushPendingSyncIfNeeded()
                repo.commit(
                    ChangeSet(
                        id = "op-flush-1",
                        description = "flush-1",
                        changes = listOf(Change.Add(Task(id = "t-flush-1", title = "Flush 1", updatedAt = 22_100L))),
                        createdAt = 22_100L,
                    ),
                )
                val putsBeforeFlush = putCount.get()
                flushMgr.onLocalSnapshotChanged()
                val startMs = System.currentTimeMillis()
                flushMgr.flushPendingSyncIfNeeded()
                flushMgr.awaitPendingDebouncedSync()
                val elapsedMs = System.currentTimeMillis() - startMs
                assertEquals(putsBeforeFlush + 1, putCount.get())
                assertTrue("Expected immediate flush well under 15s debounce, took ${elapsedMs}ms", elapsedMs < 5_000L)

                // Subsequent flush without new edits does zero network I/O
                val requestsAfterFlush = totalRequests.get()
                flushMgr.flushPendingSyncIfNeeded()
                flushMgr.awaitPendingDebouncedSync()
                assertEquals(requestsAfterFlush, totalRequests.get())

                // GokeApp uiActive true -> false triggers flushPendingSyncIfNeeded()
                app.setWebDavSyncForTest(flushMgr)
                try {
                    app.uiActive.value = true
                    repo.commit(
                        ChangeSet(
                            id = "op-bg-1",
                            description = "bg-1",
                            changes = listOf(Change.Add(Task(id = "t-bg-1", title = "BG Flush", updatedAt = 22_200L))),
                            createdAt = 22_200L,
                        ),
                    )
                    val putsBeforeBg = putCount.get()
                    flushMgr.onLocalSnapshotChanged()
                    app.uiActive.value = false
                    val bgDeadline = System.currentTimeMillis() + 5_000L
                    while (putCount.get() == putsBeforeBg && System.currentTimeMillis() < bgDeadline) {
                        Thread.sleep(20L)
                    }
                    flushMgr.awaitPendingDebouncedSync()
                    assertEquals(putsBeforeBg + 1, putCount.get())
                } finally {
                    app.uiActive.value = false
                    app.setWebDavSyncForTest(null)
                }
            } finally {
                scope.cancel()
                db.close()
            }
        }

    @Test
    fun saveConfigAndDisconnectClearPbkdf2KeyCacheAndOnDemandDownloadsReuseBatchKey() =
        runBlocking {
            SyncCrypto.clearKeyCache()
            val db = MintDb(app, name = "webdav-keycache-${UUID.randomUUID()}.db")
            val repo = Repository(db = db, clock = { 5000L })
            repo.load()

            val passphrase = "manager-keycache-pass"
            val batchKey = SyncCrypto.deriveBatchKey(passphrase, iterations = 10_000)
            val file1 = "cache-a-${UUID.randomUUID()}.pdf"
            val file2 = "cache-b-${UUID.randomUUID()}.pdf"
            val plain1 = "attachment-one-payload".encodeToByteArray()
            val plain2 = "attachment-two-payload".encodeToByteArray()
            val enc1 =
                java.io
                    .ByteArrayOutputStream()
                    .also { SyncCrypto.encodeAttachmentBlobToStream(plain1, batchKey, it) }
                    .toByteArray()
            val enc2 =
                java.io
                    .ByteArrayOutputStream()
                    .also { SyncCrypto.encodeAttachmentBlobToStream(plain2, batchKey, it) }
                    .toByteArray()

            val remoteBlobs = mapOf(file1 to enc1, file2 to enc2)
            val transport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse {
                        val found = remoteBlobs.entries.firstOrNull { request.url.contains(it.key) }?.value
                        return if (found != null) {
                            WebDavHttpResponse(200, emptyMap(), found)
                        } else {
                            WebDavHttpResponse(404)
                        }
                    }
                }

            val vault = MemoryWebDavVault()
            val store = WebDavSyncStore(app)
            store.clear()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val derivations = AtomicInteger(0)
            try {
                val mgr =
                    WebDavSyncManager(
                        context = app,
                        repo = repo,
                        store = store,
                        vault = vault,
                        scope = scope,
                        client = WebDavClient(transport = transport, clock = { 8000L }),
                        clock = { 8000L },
                    )

                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", passphrase, false, true)
                SyncCrypto.clearKeyCache()
                SyncCrypto.onPbkdf2DerivedForTest = { derivations.incrementAndGet() }

                // Sequential on-demand attachment downloads sharing the same batch salt derive PBKDF2 only once
                assertEquals(AttachmentDownloadResult.Success, mgr.ensureAttachmentDownloaded(file1))
                assertEquals(AttachmentDownloadResult.Success, mgr.ensureAttachmentDownloaded(file2))
                assertEquals(1, derivations.get())
                assertEquals(1, SyncCrypto.keyCacheSizeForTest())
                assertArrayEquals(plain1, Attachments.readBytes(app, file1))
                assertArrayEquals(plain2, Attachments.readBytes(app, file2))

                // Non-target config edit (e.g. toggling enabled) keeps cached keys intact
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", passphrase, false, false)
                assertEquals(1, SyncCrypto.keyCacheSizeForTest())

                // Changing passphrase clears cached keys immediately
                mgr.saveConfig("https://dav.example.com", "u", "p", "/goke-sync", "rotated-passphrase", false, true)
                assertEquals(0, SyncCrypto.keyCacheSizeForTest())

                // Re-populate cache, then verify changing sync target URL clears it
                SyncCrypto.decodeAttachmentBlob(enc1, passphrase)
                assertEquals(1, SyncCrypto.keyCacheSizeForTest())
                mgr.saveConfig("https://other.example.com", "u", "p", "/goke-sync", "rotated-passphrase", false, true)
                assertEquals(0, SyncCrypto.keyCacheSizeForTest())

                // Re-populate cache, then verify disconnect() clears it
                SyncCrypto.decodeAttachmentBlob(enc1, passphrase)
                assertEquals(1, SyncCrypto.keyCacheSizeForTest())
                mgr.disconnect()
                assertEquals(0, SyncCrypto.keyCacheSizeForTest())
            } finally {
                SyncCrypto.onPbkdf2DerivedForTest = null
                SyncCrypto.clearKeyCache()
                Attachments.delete(app, Attachment("doc1", "application/pdf", file1))
                Attachments.delete(app, Attachment("doc2", "application/pdf", file2))
                scope.cancel()
                db.close()
            }
        }
}
