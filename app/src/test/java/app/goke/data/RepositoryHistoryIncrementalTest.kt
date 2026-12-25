package app.goke.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.canRedo
import app.goke.core.change.canUndo
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(application = SmokeTestApp::class, sdk = [35])
class RepositoryHistoryIncrementalTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val dbNames = mutableListOf<String>()

    private class CountingMintDb(
        context: Context,
        name: String,
    ) : MintDb(context, name) {
        val opsCalls = AtomicInteger(0)

        override fun ops(limit: Int): List<OpRow> {
            opsCalls.incrementAndGet()
            return super.ops(limit)
        }

        fun rawOps(limit: Int = Repository.HISTORY_LIMIT): List<OpRow> = super.ops(limit)
    }

    private fun newDb(tag: String): CountingMintDb {
        val name = "test-history-$tag-${System.nanoTime()}.db"
        dbNames += name
        return CountingMintDb(ctx, name)
    }

    @After
    fun tearDown() {
        for (name in dbNames) {
            ctx.deleteDatabase(name)
        }
        dbNames.clear()
    }

    @Test
    fun `incremental history updates match MintDb ops parity without reloading on commit undo redo and replaceAll`() =
        runBlocking {
            val db = newDb("incremental")
            var now = 10_000L
            val repo =
                Repository(db, clock = {
                    now += 10L
                    now
                })
            repo.load()
            assertEquals(0, db.opsCalls.get())
            assertTrue(repo.history.value.isEmpty())

            // Commits before ensureHistoryLoaded do not query oplog and still seed changeSetCache.
            for (i in 0 until 3) {
                val cs =
                    ChangeSet(
                        id = "pre-$i",
                        description = "pre $i",
                        source = Source.MANUAL,
                        changes = listOf(Change.Add(Task("t-pre-$i", "Pre $i"))),
                    )
                repo.commit(cs)
                assertTrue(repo.isChangeSetCached(cs.id))
            }
            assertEquals(0, db.opsCalls.get())
            assertTrue(repo.history.value.isEmpty())

            // ensureHistoryLoaded runs db.ops once and is idempotent.
            repo.ensureHistoryLoaded()
            repo.ensureHistoryLoaded()
            assertEquals(1, db.opsCalls.get())
            assertEquals(db.rawOps(Repository.HISTORY_LIMIT), repo.history.value)

            // Commit 105 more ChangeSets to cross the 100-entry cap; zero db.ops reloads should occur.
            lateinit var latestCs: ChangeSet
            for (i in 0 until 105) {
                latestCs =
                    ChangeSet(
                        id = "inc-$i",
                        description = "inc $i",
                        source = Source.IMPORT,
                        changes = listOf(Change.Add(Task("t-inc-$i", "Inc $i"))),
                    )
                repo.commit(latestCs)
                assertTrue(repo.isChangeSetCached(latestCs.id))
            }
            assertEquals(1, db.opsCalls.get())
            assertEquals(Repository.HISTORY_LIMIT, repo.history.value.size)
            assertEquals(
                latestCs.id,
                repo.history.value
                    .first()
                    .id,
            )
            assertEquals(db.rawOps(Repository.HISTORY_LIMIT), repo.history.value)

            // Undo updates undoneAt in memory without querying db.ops.
            assertTrue(repo.undo(latestCs.id))
            assertEquals(1, db.opsCalls.get())
            assertNotNull(
                repo.history.value
                    .first()
                    .undoneAt,
            )
            assertEquals(db.rawOps(Repository.HISTORY_LIMIT), repo.history.value)

            // Redo clears undoneAt in memory without querying db.ops.
            assertTrue(repo.redo(latestCs.id))
            assertEquals(1, db.opsCalls.get())
            assertNull(
                repo.history.value
                    .first()
                    .undoneAt,
            )
            assertEquals(db.rawOps(Repository.HISTORY_LIMIT), repo.history.value)

            // replaceAll clears both _history and changeSetCache without querying db.ops.
            repo.replaceAll(Snapshot())
            assertEquals(1, db.opsCalls.get())
            assertTrue(repo.history.value.isEmpty())
            assertFalse(repo.isChangeSetCached(latestCs.id))
            assertEquals(db.rawOps(Repository.HISTORY_LIMIT), repo.history.value)

            // Post-replaceAll commit still updates incrementally without reloading db.ops.
            val postCs =
                ChangeSet(
                    id = "post-replace",
                    description = "post replace",
                    source = Source.MANUAL,
                    changes = listOf(Change.Add(Task("t-post", "Post"))),
                )
            repo.commit(postCs)
            assertEquals(1, db.opsCalls.get())
            assertEquals(1, repo.history.value.size)
            assertEquals(
                postCs.id,
                repo.history.value
                    .first()
                    .id,
            )
            assertTrue(repo.isChangeSetCached(postCs.id))
            assertEquals(db.rawOps(Repository.HISTORY_LIMIT), repo.history.value)

            db.close()
        }

    @Test
    fun `background historyEntriesFlow matches Snapshot canUndo and canRedo on large payloads`() =
        runBlocking {
            val db = newDb("large-payload")
            var now = 20_000L
            val repo =
                Repository(db, clock = {
                    now += 10L
                    now
                })
            repo.load()
            repo.ensureHistoryLoaded()

            val initialTasks = List(100) { i -> Task("lg-$i", "Task $i") }
            val cs1 =
                ChangeSet(
                    id = "cs-1-add",
                    description = "Bulk add 100",
                    source = Source.IMPORT,
                    changes = initialTasks.map { Change.Add(it) },
                )
            repo.commit(cs1)

            val snapAfter1 = repo.snapshot.value
            val mixedChanges =
                buildList {
                    for (i in 0 until 50) {
                        val orig = snapAfter1.find("lg-$i") as Task
                        add(Change.Modify(orig, orig.copy(title = "Edited $i")))
                    }
                    for (i in 50 until 80) {
                        val orig = snapAfter1.find("lg-$i") as Task
                        add(Change.Remove(orig))
                    }
                    for (i in 100 until 120) {
                        add(Change.Add(Task("lg-$i", "Extra $i")))
                    }
                }
            val cs2 =
                ChangeSet(
                    id = "cs-2-mixed",
                    description = "Bulk mixed 100",
                    source = Source.IMPORT,
                    changes = mixedChanges,
                )
            repo.commit(cs2)

            // Modify lg-0 again so cs2 and cs1 are blocked from undo.
            val t0 = repo.snapshot.value.find("lg-0") as Task
            val cs3 =
                ChangeSet(
                    id = "cs-3-conflict",
                    description = "Conflict edit",
                    source = Source.MANUAL,
                    changes = listOf(Change.Modify(t0, t0.copy(title = "Conflict 0"))),
                )
            repo.commit(cs3)

            // Large undone changeset that remains redoable.
            val cs4 =
                ChangeSet(
                    id = "cs-4-undone",
                    description = "Bulk redoable 60",
                    source = Source.AI,
                    changes = List(60) { i -> Change.Add(Task("redo-$i", "Redo $i")) },
                )
            repo.commit(cs4)
            assertTrue(repo.undo(cs4.id))

            // Large independent changeset that remains undoable.
            val cs5 =
                ChangeSet(
                    id = "cs-5-undoable",
                    description = "Bulk undoable 40",
                    source = Source.CODE,
                    changes = List(40) { i -> Change.Add(Task("indep-$i", "Indep $i")) },
                )
            repo.commit(cs5)

            val callerThread = Thread.currentThread().name
            val dispatchThreads = Collections.synchronizedList(mutableListOf<String>())
            val executor =
                Executors.newSingleThreadExecutor { r ->
                    Thread(r, "history-bg-worker")
                }
            val bgDispatcher = executor.asCoroutineDispatcher()
            val trackingDispatcher =
                object : CoroutineDispatcher() {
                    override fun dispatch(
                        context: CoroutineContext,
                        block: Runnable,
                    ) {
                        bgDispatcher.dispatch(context) {
                            dispatchThreads += Thread.currentThread().name
                            block.run()
                        }
                    }
                }
            try {
                val entries =
                    repo
                        .historyEntriesFlow(trackingDispatcher)
                        .first { it.size == 5 }

                assertTrue(dispatchThreads.isNotEmpty())
                assertTrue(dispatchThreads.all { it == "history-bg-worker" && it != callerThread })
                assertNotEquals(callerThread, dispatchThreads.first())

                val snap = repo.snapshot.value
                assertEquals(repo.history.value.map { it.id }, entries.map { it.op.id })

                for (entry in entries) {
                    val cs = ChangeSet.fromJson(entry.op.json)
                    val expectedUndo = entry.op.undoneAt == null && snap.canUndo(cs)
                    val expectedRedo = entry.op.undoneAt != null && snap.canRedo(cs)
                    assertEquals("canUndo mismatch for ${entry.op.id}", expectedUndo, entry.canUndo)
                    assertEquals("canRedo mismatch for ${entry.op.id}", expectedRedo, entry.canRedo)
                    assertEquals(repo.undoable(entry.op, snap), entry.canUndo)
                    assertEquals(repo.redoable(entry.op, snap), entry.canRedo)
                }

                val byId = entries.associateBy { it.op.id }
                assertTrue(byId.getValue(cs5.id).canUndo)
                assertFalse(byId.getValue(cs5.id).canRedo)
                assertFalse(byId.getValue(cs4.id).canUndo)
                assertTrue(byId.getValue(cs4.id).canRedo)
                assertTrue(byId.getValue(cs3.id).canUndo)
                assertFalse(byId.getValue(cs3.id).canRedo)
                assertFalse(byId.getValue(cs2.id).canUndo)
                assertFalse(byId.getValue(cs2.id).canRedo)
                assertFalse(byId.getValue(cs1.id).canUndo)
                assertFalse(byId.getValue(cs1.id).canRedo)

                // Rapid sequential writes settle to the latest snapshot & history state.
                for (i in 0 until 10) {
                    repo.commit(
                        ChangeSet(
                            id = "rapid-$i",
                            description = "Rapid $i",
                            source = Source.MANUAL,
                            changes = listOf(Change.Add(Task("rapid-t-$i", "Rapid $i"))),
                        ),
                    )
                }
                val settled = repo.historyEntriesFlow(bgDispatcher).first { it.size == 15 }
                assertEquals("rapid-9", settled.first().op.id)
                assertTrue(settled.first().canUndo)
            } finally {
                bgDispatcher.close()
                executor.shutdownNow()
                db.close()
            }
        }
}
