package app.goke.core

import app.goke.core.export.ExportBundle
import app.goke.core.model.Attachment
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.isSafeAttachmentFileName
import app.goke.core.sync.SyncCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AttachmentSafetyTest {
    @Test
    fun `isSafeAttachmentFileName rejects traversal and unsafe names`() {
        val unsafe =
            listOf(
                "",
                "   ",
                ".",
                "..",
                " . ",
                " .. ",
                "../sentinel.txt",
                "..\\sentinel.txt",
                "sub/file.jpg",
                "sub\\file.jpg",
                "/etc/passwd",
                "\\windows\\system.ini",
                "good.jpg\u0000.png",
            )
        for (name in unsafe) {
            assertFalse(isSafeAttachmentFileName(name), "Expected unsafe filename to be rejected: $name")
        }
    }

    @Test
    fun `isSafeAttachmentFileName allows standard uuid, spaced, and unicode filenames`() {
        val safe =
            listOf(
                "550e8400-e29b-41d4-a716-446655440000.jpg",
                "photo 1.png",
                "作业截图.webp",
                "notes.v1.pdf",
                "a..b.jpg",
            )
        for (name in safe) {
            assertTrue(isSafeAttachmentFileName(name), "Expected safe filename to be accepted: $name")
        }
    }

    @Test
    fun `ExportBundle fromJson strips unsafe attachments in v1 backups`() {
        val safeAtt = Attachment(name = "ok.jpg", mime = "image/jpeg", file = "550e8400-e29b-41d4-a716-446655440000.jpg")
        val unsafeAtts =
            listOf(
                Attachment(name = "probe1.jpg", mime = "image/jpeg", file = "../sentinel.txt"),
                Attachment(name = "probe2.jpg", mime = "image/jpeg", file = "sub/file.jpg"),
                Attachment(name = "probe3.jpg", mime = "image/jpeg", file = "/etc/passwd"),
                Attachment(name = "probe4.jpg", mime = "image/jpeg", file = "..\\sentinel.txt"),
            )
        val task = Task(id = "t1", title = "Homework", attachments = listOf(safeAtt) + unsafeAtts)
        val rawJson = ExportBundle(exportedAt = 1234L, snapshot = Snapshot(tasks = listOf(task))).toJson(pretty = false)

        val decoded = ExportBundle.fromJson(rawJson)
        val decodedAttachments =
            decoded.snapshot.tasks
                .single()
                .attachments
        assertEquals(listOf(safeAtt), decodedAttachments)
    }

    @Test
    fun `ExportBundle fromJson strips unsafe attachments in legacy mintcal-web backups`() {
        val legacyJson =
            """
            {
              "app": "mintcal-web",
              "exportedAt": 1730000000000,
              "records": [
                {
                  "_t": "task",
                  "id": "t-legacy",
                  "title": "Legacy",
                  "attachments": [
                    {"name": "bad", "mime": "image/jpeg", "file": "../sentinel.txt"},
                    {"name": "good", "mime": "image/png", "file": "valid-uuid.png"}
                  ]
                }
              ]
            }
            """.trimIndent()

        val decoded = ExportBundle.fromJson(legacyJson)
        val decodedAttachments =
            decoded.snapshot.tasks
                .single()
                .attachments
        assertEquals(
            listOf(Attachment(name = "good", mime = "image/png", file = "valid-uuid.png")),
            decodedAttachments,
        )
    }

    @Test
    fun `SyncCodec decode strips unsafe attachments from synced tasks`() {
        val safeAtt = Attachment(name = "ok.png", mime = "image/png", file = "1234.png")
        val badAtt = Attachment(name = "probe.jpg", mime = "image/jpeg", file = "../sentinel.txt")
        val task = Task(id = "t-sync", title = "Synced", attachments = listOf(badAtt, safeAtt)).withMeta(10L, null)

        val wire = SyncCodec.encode(task)
        val decoded = SyncCodec.decode(wire) as? Task
        assertNotNull(decoded)
        assertEquals(listOf(safeAtt), decoded.attachments)
    }
}
