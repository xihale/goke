package app.goke.data

import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Source
import app.goke.core.model.Task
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

@RunWith(RobolectricTestRunner::class)
@Config(application = SmokeTestApp::class, sdk = [35])
class RepositoryBatchTest {
    @Test
    fun `commit undo restoreFromTrash and purge work end to end on multi-record batches`() =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            val repo = app.repo
            repo.load()

            val initialTasks = List(50) { i -> Task("batch-t-$i", "Task $i") }
            val addCs =
                ChangeSet(
                    id = "cs-bulk-add",
                    description = "bulk add",
                    source = Source.IMPORT,
                    createdAt = 1_000L,
                    changes = initialTasks.map { Change.Add(it) },
                )
            repo.commit(addCs)
            assertEquals(
                50,
                repo.snapshot.value.tasks
                    .count { it.id.startsWith("batch-t-") },
            )
            assertEquals("Task 49", (repo.snapshot.value.find("batch-t-49") as? Task)?.title)

            val mixedChanges =
                buildList {
                    for (i in 0 until 15) {
                        val orig = repo.snapshot.value.find("batch-t-$i") as Task
                        add(Change.Modify(orig, orig.copy(title = "Edited $i")))
                    }
                    for (i in 15 until 30) {
                        val orig = repo.snapshot.value.find("batch-t-$i") as Task
                        add(Change.Remove(orig))
                    }
                    for (i in 50 until 65) {
                        add(Change.Add(Task("batch-t-$i", "Added $i")))
                    }
                }
            val mixedCs =
                ChangeSet(
                    id = "cs-bulk-mixed",
                    description = "bulk mixed",
                    source = Source.IMPORT,
                    createdAt = 2_000L,
                    changes = mixedChanges,
                )
            repo.commit(mixedCs)
            assertEquals("Edited 0", (repo.snapshot.value.find("batch-t-0") as? Task)?.title)
            assertNotNull(
                repo.snapshot.value
                    .find("batch-t-20")
                    ?.deletedAt,
            )
            assertEquals("Added 64", (repo.snapshot.value.find("batch-t-64") as? Task)?.title)

            assertTrue(repo.undo(mixedCs.id))
            assertEquals("Task 0", (repo.snapshot.value.find("batch-t-0") as? Task)?.title)
            assertNull(
                repo.snapshot.value
                    .find("batch-t-20")
                    ?.deletedAt,
            )
            assertNull(repo.snapshot.value.find("batch-t-64"))
            assertNull(repo.lastUndoable)
            assertFalse(repo.undo(mixedCs.id))

            // Re-apply mixedCs to verify batch purge & atomic restoreFromTrash
            repo.commit(mixedCs)
            assertEquals("Edited 0", (repo.snapshot.value.find("batch-t-0") as? Task)?.title)
            assertNotNull(
                repo.snapshot.value
                    .find("batch-t-20")
                    ?.deletedAt,
            )
            assertEquals("Added 64", (repo.snapshot.value.find("batch-t-64") as? Task)?.title)

            val deletedRecords =
                repo.snapshot.value.tasks
                    .filter { it.deletedAt != null }
            assertEquals(15, deletedRecords.size)
            val restoredRecords = deletedRecords.take(3)
            repo.restoreFromTrash(restoredRecords)
            for (r in restoredRecords) {
                assertNull(
                    repo.snapshot.value
                        .find(r.id)
                        ?.deletedAt,
                )
            }
            val remainingDeleted =
                repo.snapshot.value.tasks
                    .filter { it.deletedAt != null }
            assertEquals(12, remainingDeleted.size)
            repo.purge(remainingDeleted)
            for (r in remainingDeleted) {
                assertNull(repo.snapshot.value.find(r.id))
            }
            assertFalse(
                repo.snapshot.value.tasks
                    .any { it.deletedAt != null },
            )
        }
}
