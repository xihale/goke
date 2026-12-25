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
    fun repositoryApplyRemoteAndPurgedTombstonesWorkCorrectly() =
        runBlocking {
            val db = MintDb(app, name = "webdav-test-${UUID.randomUUID()}.db")
            var now = 1000L
            val repo = Repository(db = db, clock = { now })
            repo.load()
            repo.setTrackPurges(true)

            val task = Task(id = "task-1", title = "Original", updatedAt = 1000L)
            val cs = ChangeSet(id = "op-1", description = "Add task", changes = listOf(Change.Add(task)), createdAt = 1000L)
            repo.commit(cs)

            // Applying older remote record is ignored
            val ignored = repo.applyRemote(listOf(task.copy(title = "Stale", updatedAt = 500L)))
            assertEquals(0, ignored)
            assertEquals("Original", (repo.snapshot.value.find("task-1") as Task).title)

            // Applying newer remote record updates without touching oplog
            val applied = repo.applyRemote(listOf(task.copy(title = "Remote Newer", updatedAt = 2000L)))
            assertEquals(1, applied)
            assertEquals("Remote Newer", (repo.snapshot.value.find("task-1") as Task).title)

            // Purging a record with trackPurges=true emits a tombstone
            now = 3000L
            repo.purge(listOf(task.copy(title = "Remote Newer", updatedAt = 2000L, deletedAt = 2500L)))
            val purged = repo.pendingPurged()
            assertEquals(1, purged.size)
            assertEquals("task-1", purged.single().id)
            assertNotNull(purged.single().deletedAt)

            repo.clearPurged(listOf("task-1"))
            assertTrue(repo.pendingPurged().isEmpty())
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
}
