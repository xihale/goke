package app.goke

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.export.BackupArchive
import app.goke.core.export.ExportBundle
import app.goke.core.model.Attachment
import app.goke.core.model.Course
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.data.Attachments
import app.goke.ui.screens.SlotDraft
import app.goke.ui.screens.buildSlotChanges
import app.goke.ui.screens.parseBackupArchiveStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class CourseAttachmentAppTest {
    @Test
    fun buildSlotChangesPropagatesAttachmentsAcrossSiblingSlotsAndPreservesUserModified() {
        val baseA =
            Course(
                id = "c-a",
                semesterId = "sem1",
                name = "数据结构",
                room = "A101",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                userModified = false,
            )
        val baseB =
            Course(
                id = "c-b",
                semesterId = "sem1",
                name = "数据结构",
                room = "B202",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 2),
                userModified = true,
            )
        val initialSlots =
            listOf(
                SlotDraft("c-a", baseA, 1, 1, 2, setOf(1, 2), "A101"),
                SlotDraft("c-b", baseB, 3, 3, 4, setOf(1, 2), "B202"),
            )
        val newAtt = Attachment(name = "lab1.pdf", mime = "application/pdf", file = "lab1.pdf")

        val changes =
            buildSlotChanges(
                semesterId = "sem1",
                name = "数据结构",
                teacher = "",
                colorIndex = 0,
                note = "",
                initialSlots = initialSlots,
                slots = initialSlots,
                liveExceptions = emptyList(),
                attachments = listOf(newAtt),
            )

        assertEquals(2, changes.size)
        val updated = changes.filterIsInstance<Change.Modify>().map { it.after as Course }.associateBy { it.id }
        assertEquals(listOf(newAtt), updated["c-a"]?.attachments)
        assertEquals(listOf(newAtt), updated["c-b"]?.attachments)
        assertEquals("A101", updated["c-a"]?.room)
        assertEquals("B202", updated["c-b"]?.room)
        // Academic fields were not edited on slot A, so userModified stays false; slot B stays true.
        assertFalse(updated["c-a"]!!.userModified)
        assertTrue(updated["c-b"]!!.userModified)
    }

    @Test
    fun attachmentsDirHelpersEnforceSizeCapAndPruneOrphans() {
        val dir = Files.createTempDirectory("goke-att-test").toFile()
        try {
            assertTrue(Attachments.writeBytesInDir(dir, "keep.pdf", "hello".encodeToByteArray(), maxBytes = 1024L))
            assertTrue(Attachments.writeBytesInDir(dir, "orphan.pdf", "bye".encodeToByteArray(), maxBytes = 1024L))
            assertFalse(Attachments.writeBytesInDir(dir, "too-big.bin", ByteArray(2048), maxBytes = 1024L))
            assertFalse(Attachments.writeBytesInDir(dir, "../escape.bin", "x".encodeToByteArray(), maxBytes = 1024L))

            assertArrayEquals("hello".encodeToByteArray(), Attachments.readBytesInDir(dir, "keep.pdf", maxBytes = 1024L))
            assertNull(Attachments.readBytesInDir(dir, "keep.pdf", maxBytes = 2L))

            val snap =
                Snapshot(
                    courses =
                        listOf(
                            Course(
                                id = "c1",
                                semesterId = "s1",
                                name = "OS",
                                dayOfWeek = 1,
                                startPeriod = 1,
                                endPeriod = 2,
                                weeks = setOf(1),
                                attachments = listOf(Attachment("keep.pdf", "application/pdf", "keep.pdf")),
                            ),
                        ),
                    tasks = listOf(Task(id = "t1", title = "Read")),
                )

            val removed = Attachments.pruneOrphansInDir(dir, snap)
            assertEquals(1, removed)
            assertTrue(File(dir, "keep.pdf").exists())
            assertFalse(File(dir, "orphan.pdf").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pruneOrphansRetainingUndoPreservesUndoAndTrashFilesUntilUndoSettles() {
        val dir = Files.createTempDirectory("goke-att-undo-retain-test").toFile()
        try {
            val activeAtt = Attachment("active.jpg", "image/jpeg", "active.jpg")
            val removedAtt = Attachment("removed.jpg", "image/jpeg", "removed.jpg")
            val trashAtt = Attachment("trash.pdf", "application/pdf", "trash.pdf")

            assertTrue(Attachments.writeBytesInDir(dir, "active.jpg", "a".encodeToByteArray()))
            assertTrue(Attachments.writeBytesInDir(dir, "removed.jpg", "r".encodeToByteArray()))
            assertTrue(Attachments.writeBytesInDir(dir, "trash.pdf", "t".encodeToByteArray()))
            assertTrue(Attachments.writeBytesInDir(dir, "discarded-draft.jpg", "d".encodeToByteArray()))

            val beforeTask = Task(id = "t1", title = "Task", attachments = listOf(activeAtt, removedAtt))
            val afterTask = beforeTask.copy(attachments = listOf(activeAtt))
            val trashTask = Task(id = "t2", title = "Trash", attachments = listOf(trashAtt), deletedAt = 1000L)
            val snap = Snapshot(tasks = listOf(afterTask, trashTask))
            val undoable = ChangeSet(id = "cs-1", changes = listOf(Change.Modify(beforeTask, afterTask)))

            // While undoable is active: discarded-draft.jpg is pruned, but active, removed (undo), and trash stay
            val removedDuringUndo = Attachments.pruneOrphansRetainingUndoInDir(dir, snap, lastUndoable = undoable)
            assertEquals(1, removedDuringUndo)
            assertTrue(File(dir, "active.jpg").exists())
            assertTrue(File(dir, "removed.jpg").exists())
            assertTrue(File(dir, "trash.pdf").exists())
            assertFalse(File(dir, "discarded-draft.jpg").exists())

            // Once undo settles (lastUndoable = null): removed.jpg is pruned, active and trash remain
            val removedAfterSettle = Attachments.pruneOrphansRetainingUndoInDir(dir, snap, lastUndoable = null)
            assertEquals(1, removedAfterSettle)
            assertTrue(File(dir, "active.jpg").exists())
            assertFalse(File(dir, "removed.jpg").exists())
            assertTrue(File(dir, "trash.pdf").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun parseBackupArchiveStreamReadsBothJsonAndZipBackups() {
        val att = Attachment(name = "notes.pdf", mime = "application/pdf", file = "notes.pdf")
        val bundle =
            ExportBundle(
                exportedAt = 123L,
                snapshot =
                    Snapshot(
                        courses =
                            listOf(
                                Course(
                                    id = "c1",
                                    semesterId = "s1",
                                    name = "编译原理",
                                    dayOfWeek = 2,
                                    startPeriod = 1,
                                    endPeriod = 2,
                                    weeks = setOf(1),
                                    attachments = listOf(att),
                                ),
                            ),
                    ),
            )
        val jsonParsed = parseBackupArchiveStream(ByteArrayInputStream(bundle.toJson(pretty = false).encodeToByteArray()))
        assertNotNull(jsonParsed)
        assertEquals(
            listOf(att),
            jsonParsed
                .bundle.snapshot.courses
                .single()
                .attachments,
        )
        assertTrue(jsonParsed.attachmentNames.isEmpty())
        assertNull(jsonParsed.stagedZipFile)

        val payload = "zip-pdf-content".encodeToByteArray()
        val zipBytes =
            ByteArrayOutputStream()
                .also { out ->
                    BackupArchive.writeZip(
                        bundle = bundle,
                        output = out,
                        openAttachment = { name -> if (name == "notes.pdf") ByteArrayInputStream(payload) else null },
                    )
                }.toByteArray()
        val stagingDir = Files.createTempDirectory("goke-parse-staging").toFile()
        try {
            val zipParsed = parseBackupArchiveStream(ByteArrayInputStream(zipBytes), stagingDir = stagingDir)
            assertNotNull(zipParsed)
            assertEquals(
                listOf(att),
                zipParsed
                    .bundle.snapshot.courses
                    .single()
                    .attachments,
            )
            assertEquals(setOf("notes.pdf"), zipParsed.attachmentNames)
            val stagedFile = zipParsed.stagedZipFile
            assertNotNull(stagedFile)
            assertTrue(stagedFile!!.isFile)
            var extracted: ByteArray? = null
            val failed =
                BackupArchive.extractAttachments(stagedFile, zipParsed.attachmentNames) { fileName, input ->
                    if (fileName == "notes.pdf") {
                        extracted = input.readBytes()
                        true
                    } else {
                        false
                    }
                }
            assertEquals(0, failed)
            assertArrayEquals(payload, extracted)
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    @Test
    fun attachmentsStreamHelpersEnforceBoundsSafetyAndRoundTrip() {
        val dir = Files.createTempDirectory("goke-att-stream-test").toFile()
        try {
            val payload = "streamed-attachment-payload".encodeToByteArray()
            assertTrue(Attachments.writeStreamInDir(dir, "doc.pdf", ByteArrayInputStream(payload), maxBytes = 1024L))
            assertFalse(Attachments.writeStreamInDir(dir, "empty.pdf", ByteArrayInputStream(ByteArray(0)), maxBytes = 1024L))
            assertFalse(Attachments.writeStreamInDir(dir, "huge.bin", ByteArrayInputStream(ByteArray(2048)), maxBytes = 1024L))
            assertFalse(Attachments.writeStreamInDir(dir, "../escape.bin", ByteArrayInputStream(payload), maxBytes = 1024L))
            assertFalse(File(dir, "huge.bin").exists())
            assertFalse(File(dir, "empty.pdf").exists())

            val opened = Attachments.openInputStreamInDir(dir, "doc.pdf", maxBytes = 1024L)
            assertNotNull(opened)
            val readBack = opened!!.use { it.readBytes() }
            assertArrayEquals(payload, readBack)

            assertNull(Attachments.openInputStreamInDir(dir, "doc.pdf", maxBytes = 4L))
            assertNull(Attachments.openInputStreamInDir(dir, "../doc.pdf", maxBytes = 1024L))
        } finally {
            dir.deleteRecursively()
        }
    }
}
