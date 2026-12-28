package app.goke.data

import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Attachment
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.ui.Actions
import app.goke.ui.Nav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = SmokeTestApp::class, sdk = [35])
class AttachmentUndoRetentionTest {
    private lateinit var app: SmokeTestApp
    private lateinit var testScope: CoroutineScope
    private lateinit var actions: Actions

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        actions = Actions(app, testScope, Nav())
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot())
        }
        Attachments.dir(app).listFiles()?.forEach { it.delete() }
    }

    @After
    fun tearDown() {
        testScope.cancel()
        Attachments.dir(app).listFiles()?.forEach { it.delete() }
    }

    private suspend fun awaitCondition(
        timeoutMs: Long = 3_000L,
        predicate: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            delay(20L)
        }
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", predicate())
    }

    @Test
    fun `undo restores removed attachment reference and keeps file intact on disk`() =
        runBlocking {
            val existingAtt = Attachment(name = "photo.jpg", mime = "image/jpeg", file = "photo-undo.jpg")
            val addedDraftAtt = Attachment(name = "draft.jpg", mime = "image/jpeg", file = "draft-undo.jpg")
            assertTrue(Attachments.writeBytes(app, existingAtt.file, "photo-bytes".encodeToByteArray()))
            assertTrue(Attachments.writeBytes(app, addedDraftAtt.file, "draft-bytes".encodeToByteArray()))

            val initialTask = Task(id = "t-undo", title = "Homework", attachments = listOf(existingAtt))
            app.repo.commit(
                ChangeSet("cs-seed", "seed", Source.MANUAL, 1_000L, listOf(Change.Add(initialTask))),
                record = false,
            )

            // User removes existingAtt, adds addedDraftAtt, and commits with undoable = true
            val editedTask = initialTask.copy(attachments = listOf(addedDraftAtt))
            val editCs = ChangeSet("cs-edit", "edit", Source.MANUAL, 2_000L, listOf(Change.Modify(initialTask, editedTask)))
            actions.commit(editCs, "Edited", undoable = true)

            awaitCondition { actions.undo?.csId == "cs-edit" }
            assertEquals(
                listOf(addedDraftAtt),
                (
                    app.repo.snapshot.value
                        .find("t-undo") as? Task
                )?.attachments,
            )
            assertTrue("Removed file must stay on disk during undo window", Attachments.exists(app, existingAtt.file))
            assertTrue(Attachments.exists(app, addedDraftAtt.file))

            // User taps Undo within the undo window
            actions.undoNow()

            awaitCondition {
                app.repo.lastUndoable == null &&
                    (
                        app.repo.snapshot.value
                            .find("t-undo") as? Task
                    )?.attachments == listOf(existingAtt) &&
                    !Attachments.exists(app, addedDraftAtt.file)
            }
            assertTrue("Restored attachment file must still exist on disk", Attachments.exists(app, existingAtt.file))
        }

    @Test
    fun `dismissUndo clears undoable and prunes unreferenced file while protecting trash`() =
        runBlocking {
            val removedAtt = Attachment(name = "removed.jpg", mime = "image/jpeg", file = "removed-dismiss.jpg")
            val trashAtt = Attachment(name = "trash.pdf", mime = "application/pdf", file = "trash-dismiss.pdf")
            assertTrue(Attachments.writeBytes(app, removedAtt.file, "removed".encodeToByteArray()))
            assertTrue(Attachments.writeBytes(app, trashAtt.file, "trash".encodeToByteArray()))

            val task = Task(id = "t-dismiss", title = "Task", attachments = listOf(removedAtt))
            val trashTask = Task(id = "t-trash", title = "Deleted Task", attachments = listOf(trashAtt), deletedAt = 500L)
            app.repo.replaceAll(Snapshot(tasks = listOf(task, trashTask)))

            val edited = task.copy(attachments = emptyList())
            val editCs = ChangeSet("cs-remove-att", "remove att", Source.MANUAL, 2_000L, listOf(Change.Modify(task, edited)))
            actions.commit(editCs, "Removed", undoable = true)

            awaitCondition { actions.undo?.csId == "cs-remove-att" }
            assertTrue("File must remain while undo banner is active", Attachments.exists(app, removedAtt.file))

            // Undo banner times out or is dismissed
            actions.dismissUndo()

            awaitCondition { !Attachments.exists(app, removedAtt.file) }
            assertNull(actions.undo)
            assertNull(app.repo.lastUndoable)
            assertTrue("Trash attachment must remain protected", Attachments.exists(app, trashAtt.file))
        }

    @Test
    fun `subsequent commit prunes previous undo orphan while protecting new undo step`() =
        runBlocking {
            val att1 = Attachment(name = "one.jpg", mime = "image/jpeg", file = "att-one.jpg")
            val att2 = Attachment(name = "two.jpg", mime = "image/jpeg", file = "att-two.jpg")
            assertTrue(Attachments.writeBytes(app, att1.file, "one".encodeToByteArray()))
            assertTrue(Attachments.writeBytes(app, att2.file, "two".encodeToByteArray()))

            val t1 = Task(id = "t-1", title = "One", attachments = listOf(att1))
            val t2 = Task(id = "t-2", title = "Two", attachments = listOf(att2))
            app.repo.replaceAll(Snapshot(tasks = listOf(t1, t2)))

            // First commit removes att1
            val cs1 = ChangeSet("cs-1", "edit 1", Source.MANUAL, 1_000L, listOf(Change.Modify(t1, t1.copy(attachments = emptyList()))))
            actions.commit(cs1, "Edited 1", undoable = true)
            awaitCondition { actions.undo?.csId == "cs-1" }
            assertTrue(Attachments.exists(app, att1.file))

            // Second commit removes att2, replacing cs1 in lastUndoable
            val cs2 = ChangeSet("cs-2", "edit 2", Source.MANUAL, 2_000L, listOf(Change.Modify(t2, t2.copy(attachments = emptyList()))))
            actions.commit(cs2, "Edited 2", undoable = true)

            awaitCondition { actions.undo?.csId == "cs-2" && !Attachments.exists(app, att1.file) }
            assertNotNull(app.repo.lastUndoable)
            assertEquals("cs-2", app.repo.lastUndoable?.id)
            assertTrue("New undo step attachment must stay protected", Attachments.exists(app, att2.file))
        }

    @Test
    fun `repository purge prunes purged trash attachment while keeping remaining trash and undoable files`() =
        runBlocking {
            val activeAtt = Attachment(name = "active.jpg", mime = "image/jpeg", file = "purge-active.jpg")
            val purgedTrashAtt = Attachment(name = "purged.pdf", mime = "application/pdf", file = "purge-gone.pdf")
            val keptTrashAtt = Attachment(name = "kept-trash.pdf", mime = "application/pdf", file = "purge-kept-trash.pdf")
            val undoOnlyAtt = Attachment(name = "undo-only.jpg", mime = "image/jpeg", file = "purge-undo-only.jpg")

            assertTrue(Attachments.writeBytes(app, activeAtt.file, "a".encodeToByteArray()))
            assertTrue(Attachments.writeBytes(app, purgedTrashAtt.file, "p".encodeToByteArray()))
            assertTrue(Attachments.writeBytes(app, keptTrashAtt.file, "k".encodeToByteArray()))
            assertTrue(Attachments.writeBytes(app, undoOnlyAtt.file, "u".encodeToByteArray()))

            val activeTask = Task(id = "t-active", title = "Active", attachments = listOf(activeAtt, undoOnlyAtt))
            val purgedTrash = Task(id = "t-purge", title = "Purge Me", attachments = listOf(purgedTrashAtt), deletedAt = 100L)
            val keptTrash = Task(id = "t-keep-trash", title = "Keep Trash", attachments = listOf(keptTrashAtt), deletedAt = 200L)
            app.repo.replaceAll(Snapshot(tasks = listOf(activeTask, purgedTrash, keptTrash)))

            // Remove undoOnlyAtt in an undoable commit so it is only referenced by lastUndoable
            val updatedActive = activeTask.copy(attachments = listOf(activeAtt))
            app.repo.commit(
                ChangeSet("cs-undo-only", "remove", Source.MANUAL, 300L, listOf(Change.Modify(activeTask, updatedActive))),
                record = true,
            )

            // Purge only purgedTrash
            app.repo.purge(listOf(purgedTrash))

            assertFalse("Purged trash attachment should be removed", Attachments.exists(app, purgedTrashAtt.file))
            assertTrue("Active attachment should remain", Attachments.exists(app, activeAtt.file))
            assertTrue("Remaining trash attachment should remain", Attachments.exists(app, keptTrashAtt.file))
            assertTrue("Pending undo attachment should remain", Attachments.exists(app, undoOnlyAtt.file))
        }
}
