package app.goke.data

import android.content.Context
import app.goke.SmokeTestApp
import app.goke.core.export.ExportBundle
import app.goke.core.model.Attachment
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class AttachmentsSecurityTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        Attachments.dir(ctx).deleteRecursively()
        Attachments.dir(ctx).mkdirs()
    }

    @Test
    fun pathAndDeleteRejectTraversalAndPreserveSentinel() {
        val attachmentsDir = Attachments.dir(ctx).canonicalFile
        val sentinel = File(ctx.filesDir, "sentinel.txt").apply { writeText("keep-me") }
        assertTrue(sentinel.exists())

        val malicious =
            listOf(
                Attachment(name = "probe.jpg", mime = "image/jpeg", file = "../sentinel.txt"),
                Attachment(name = "probe.jpg", mime = "image/jpeg", file = "sub/file.jpg"),
                Attachment(name = "probe.jpg", mime = "image/jpeg", file = "/etc/passwd"),
                Attachment(name = "probe.jpg", mime = "image/jpeg", file = "..\\sentinel.txt"),
                Attachment(name = "probe.jpg", mime = "image/jpeg", file = "."),
                Attachment(name = "probe.jpg", mime = "image/jpeg", file = ".."),
            )

        for (att in malicious) {
            assertNull("Expected null path for ${att.file}", Attachments.path(ctx, att))
            Attachments.delete(ctx, att)
            val saved = runBlocking { Attachments.saveToGallery(ctx, att) }
            assertFalse("Expected saveToGallery=false for ${att.file}", saved)
        }

        assertTrue("Sentinel outside attachments/ must remain intact", sentinel.exists())
        assertEquals("keep-me", sentinel.readText())
        assertTrue(attachmentsDir.isDirectory)
    }

    @Test
    fun backupImportTraversalProofLeavesSentinelIntact() {
        val sentinel = File(ctx.filesDir, "sentinel.txt").apply { writeText("secret") }
        val backupJson =
            """
            {
              "app": "goke",
              "version": 1,
              "exportedAt": 1730000000000,
              "snapshot": {
                "tasks": [
                  {
                    "id": "t1",
                    "title": "Probe",
                    "attachments": [
                      {"name": "probe.jpg", "mime": "image/jpeg", "file": "../sentinel.txt"}
                    ]
                  }
                ]
              }
            }
            """.trimIndent()

        val bundle = ExportBundle.fromJson(backupJson)
        assertTrue(
            bundle.snapshot.tasks
                .single()
                .attachments
                .isEmpty(),
        )

        // Even if constructed directly without deserialization, Attachments refuses it.
        val directAtt = Attachment(name = "probe.jpg", mime = "image/jpeg", file = "../sentinel.txt")
        assertNull(Attachments.path(ctx, directAtt))
        Attachments.delete(ctx, directAtt)
        assertTrue(sentinel.exists())
    }

    @Test
    fun pathRejectsSymlinkEscapingAttachmentsDir() {
        val outside = File(ctx.filesDir, "outside.txt").apply { writeText("outside") }
        val linkFile = File(Attachments.dir(ctx), "escape-link.txt")
        Files.createSymbolicLink(linkFile.toPath(), outside.toPath())

        val att = Attachment(name = "link.txt", mime = "text/plain", file = "escape-link.txt")
        assertNull(Attachments.path(ctx, att))
        Attachments.delete(ctx, att)
        assertTrue(outside.exists())
    }

    @Test
    fun validAttachmentPathAndDeleteWorkNormally() {
        val fileName = "550e8400-e29b-41d4-a716-446655440000.jpg"
        val file = File(Attachments.dir(ctx), fileName).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val att = Attachment(name = "photo.jpg", mime = "image/jpeg", file = fileName)

        val resolved = Attachments.path(ctx, att)
        assertNotNull(resolved)
        assertEquals(file.canonicalFile, resolved)

        Attachments.delete(ctx, att)
        assertFalse(file.exists())
    }

    @Test
    fun sanitizeGalleryDisplayNameStripsTraversalAndPreservesUnicode() {
        assertEquals(
            "evil.jpg",
            Attachments.sanitizeGalleryDisplayName("../../evil.jpg", "jpg", nowMs = 100L),
        )
        assertEquals(
            "nestedfile.png",
            Attachments.sanitizeGalleryDisplayName("nested\\file.png", "jpg", nowMs = 100L),
        )
        assertEquals(
            "goke_100.jpg",
            Attachments.sanitizeGalleryDisplayName("../..", "jpg", nowMs = 100L),
        )
        assertEquals(
            "我的 照片.png",
            Attachments.sanitizeGalleryDisplayName("我的 照片.png", "jpg", nowMs = 100L),
        )
        assertEquals(
            "holiday photo.jpg",
            Attachments.sanitizeGalleryDisplayName("holiday photo", "jpg", nowMs = 100L),
        )
    }
}
