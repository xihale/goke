package app.goke.core

import app.goke.core.export.BackupArchive
import app.goke.core.export.BackupArchiveLimitException
import app.goke.core.export.ExportBundle
import app.goke.core.model.Attachment
import app.goke.core.model.AttachmentRefs
import app.goke.core.model.Course
import app.goke.core.model.MAX_ATTACHMENT_BYTES
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.sync.SyncCodec
import app.goke.core.sync.SyncCrypto
import app.goke.core.sync.SyncCryptoException
import app.goke.core.sync.WebDavClient
import app.goke.core.sync.WebDavConfig
import app.goke.core.sync.WebDavHttpRequest
import app.goke.core.sync.WebDavHttpResponse
import app.goke.core.sync.WebDavTransport
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CourseAttachmentTest {
    private fun sampleCourse(
        id: String = "c1",
        name: String = "高等数学",
        attachments: List<Attachment> = emptyList(),
        deletedAt: Long? = null,
    ) = Course(
        id = id,
        semesterId = "sem1",
        name = name,
        dayOfWeek = 1,
        startPeriod = 1,
        endPeriod = 2,
        weeks = setOf(1, 2, 3),
        attachments = attachments,
        deletedAt = deletedAt,
    )

    @Test
    fun `Course decodes legacy JSON without attachments field and round-trips attachments`() {
        val legacyJson =
            """
            {
              "app": "goke",
              "version": 1,
              "exportedAt": 1730000000000,
              "snapshot": {
                "courses": [
                  {
                    "id": "c-legacy",
                    "semesterId": "s1",
                    "name": "线代",
                    "dayOfWeek": 2,
                    "startPeriod": 3,
                    "endPeriod": 4,
                    "weeks": [1, 2]
                  }
                ]
              }
            }
            """.trimIndent()
        val decodedLegacy = ExportBundle.fromJson(legacyJson)
        assertEquals(
            emptyList(),
            decodedLegacy.snapshot.courses
                .single()
                .attachments,
        )

        val att = Attachment(name = "syllabus.pdf", mime = "application/pdf", file = "uuid-1.pdf")
        val bundle = ExportBundle(exportedAt = 42L, snapshot = Snapshot(courses = listOf(sampleCourse(attachments = listOf(att)))))
        val roundTripped = ExportBundle.fromJson(bundle.toJson(pretty = false))
        assertEquals(
            listOf(att),
            roundTripped.snapshot.courses
                .single()
                .attachments,
        )
    }

    @Test
    fun `ExportBundle and SyncCodec strip unsafe attachment filenames on Course`() {
        val safe = Attachment(name = "notes.pdf", mime = "application/pdf", file = "safe-1.pdf")
        val unsafe = Attachment(name = "evil.pdf", mime = "application/pdf", file = "../sentinel.txt")
        val course = sampleCourse(attachments = listOf(safe, unsafe)).withMeta(100L, null)

        val bundleJson = ExportBundle(exportedAt = 100L, snapshot = Snapshot(courses = listOf(course))).toJson(pretty = false)
        val decodedBundle = ExportBundle.fromJson(bundleJson)
        assertEquals(
            listOf(safe),
            decodedBundle.snapshot.courses
                .single()
                .attachments,
        )

        val wire = SyncCodec.encode(course)
        val decodedCourse = SyncCodec.decode(wire) as? Course
        assertNotNull(decodedCourse)
        assertEquals(listOf(safe), decodedCourse.attachments)
    }

    @Test
    fun `AttachmentRefs counts references across Course and Task and detects orphans`() {
        val shared = Attachment(name = "shared.pdf", mime = "application/pdf", file = "shared.pdf")
        val courseOnly = Attachment(name = "c.png", mime = "image/png", file = "course.png")
        val taskOnly = Attachment(name = "t.png", mime = "image/png", file = "task.png")
        val deletedCourseAtt = Attachment(name = "del.png", mime = "image/png", file = "deleted.png")

        val snap =
            Snapshot(
                courses =
                    listOf(
                        sampleCourse(id = "c1", attachments = listOf(shared, courseOnly)),
                        sampleCourse(id = "c2", attachments = listOf(shared)),
                        sampleCourse(id = "c3", attachments = listOf(deletedCourseAtt), deletedAt = 999L),
                    ),
                tasks =
                    listOf(
                        Task(id = "t1", title = "HW", attachments = listOf(shared, taskOnly)),
                    ),
            )

        val counts = AttachmentRefs.referenceCounts(snap)
        assertEquals(3, counts["shared.pdf"])
        assertEquals(1, counts["course.png"])
        assertEquals(1, counts["task.png"])
        assertNull(counts["deleted.png"])

        val orphans =
            AttachmentRefs.orphanFileNames(
                storedFiles = setOf("shared.pdf", "course.png", "task.png", "deleted.png", "orphan.bin"),
                snapshot = snap,
            )
        assertEquals(setOf("deleted.png", "orphan.bin"), orphans)
    }

    @Test
    fun `SyncCrypto encrypts and decrypts attachment blobs and enforces passphrase`() {
        val plain = "course-syllabus-bytes".encodeToByteArray()
        val encrypted = SyncCrypto.encodeAttachmentBlob(plain, "secret-pass")
        assertFalse(encrypted.decodeToString().contains("course-syllabus-bytes"))
        val decrypted = SyncCrypto.decodeAttachmentBlob(encrypted, "secret-pass")
        assertContentEquals(plain, decrypted)

        assertFailsWith<SyncCryptoException> {
            SyncCrypto.encodeAttachmentBlob(plain, "")
        }
        assertFailsWith<SyncCryptoException> {
            SyncCrypto.encodeAttachmentBlob(plain, null)
        }
        assertFailsWith<SyncCryptoException> {
            SyncCrypto.decodeAttachmentBlob(encrypted, "")
        }
        assertFailsWith<SyncCryptoException> {
            SyncCrypto.decodeAttachmentBlob(encrypted, "wrong-pass")
        }
    }

    @Test
    fun `WebDavClient syncAttachments uploads downloads and prunes orphans encrypted-only`() =
        runBlocking {
            val remoteFiles = linkedMapOf<String, ByteArray>()
            val fakeTransport =
                object : WebDavTransport {
                    override fun execute(request: WebDavHttpRequest): WebDavHttpResponse =
                        when (request.method) {
                            "MKCOL" -> {
                                WebDavHttpResponse(201, emptyMap(), ByteArray(0))
                            }

                            "PROPFIND" -> {
                                val items =
                                    remoteFiles.keys.joinToString("\n") { path ->
                                        "<d:response><d:href>$path</d:href></d:response>"
                                    }
                                val xml = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">$items</d:multistatus>"""
                                WebDavHttpResponse(207, emptyMap(), xml.encodeToByteArray())
                            }

                            "PUT" -> {
                                remoteFiles[request.url] = request.body ?: ByteArray(0)
                                WebDavHttpResponse(201, emptyMap(), ByteArray(0))
                            }

                            "GET" -> {
                                val data = remoteFiles[request.url]
                                if (data != null) {
                                    WebDavHttpResponse(200, emptyMap(), data)
                                } else {
                                    WebDavHttpResponse(404, emptyMap(), ByteArray(0))
                                }
                            }

                            "DELETE" -> {
                                remoteFiles.remove(request.url)
                                WebDavHttpResponse(204, emptyMap(), ByteArray(0))
                            }

                            else -> {
                                WebDavHttpResponse(405, emptyMap(), ByteArray(0))
                            }
                        }
                }

            val client = WebDavClient(fakeTransport)
            val cfgNoPass =
                WebDavConfig(
                    serverUrl = "https://dav.example.com/root/",
                    username = "u",
                    password = "p",
                    remotePath = "/goke",
                    passphrase = "",
                )
            val cfg = cfgNoPass.copy(passphrase = "strong-pass")

            val localAtt = Attachment(name = "local.pdf", mime = "application/pdf", file = "local.pdf")
            val remoteAtt = Attachment(name = "remote.png", mime = "image/png", file = "remote.png")
            val snap = Snapshot(courses = listOf(sampleCourse(attachments = listOf(localAtt, remoteAtt))))

            val localStore = linkedMapOf("local.pdf" to "local-pdf-content".encodeToByteArray())
            val remoteDir = "https://dav.example.com/root/goke/attachments/"
            remoteFiles["${remoteDir}remote.png.enc"] = SyncCrypto.encodeAttachmentBlob("remote-png-bytes".encodeToByteArray(), cfg.passphrase)
            remoteFiles["${remoteDir}orphan.jpg.enc"] = SyncCrypto.encodeAttachmentBlob("old".encodeToByteArray(), cfg.passphrase)

            // Without passphrase, no upload or download happens
            val skipped =
                client.syncAttachments(
                    config = cfgNoPass,
                    snapshot = snap,
                    hasLocal = { it in localStore },
                    readLocal = { localStore[it] },
                    writeLocal = { k, v ->
                        localStore[k] = v
                        true
                    },
                )
            assertEquals(0, skipped.uploaded)
            assertEquals(0, skipped.downloaded)
            assertEquals(0, skipped.deletedRemote)
            assertFalse("${remoteDir}local.pdf.enc" in remoteFiles)

            // With passphrase, uploads local.pdf, downloads remote.png, and deletes orphan.jpg
            val summary =
                client.syncAttachments(
                    config = cfg,
                    snapshot = snap,
                    hasLocal = { it in localStore },
                    readLocal = { localStore[it] },
                    writeLocal = { k, v ->
                        localStore[k] = v
                        true
                    },
                )
            assertEquals(1, summary.uploaded)
            assertEquals(1, summary.downloaded)
            assertEquals(1, summary.deletedRemote)
            assertTrue("${remoteDir}local.pdf.enc" in remoteFiles)
            assertFalse("${remoteDir}orphan.jpg.enc" in remoteFiles)
            assertContentEquals("remote-png-bytes".encodeToByteArray(), localStore["remote.png"])
            assertFalse(remoteFiles["${remoteDir}local.pdf.enc"]!!.decodeToString().contains("local-pdf-content"))
        }

    @Test
    fun `BackupArchive round-trips ZIP bundle and rejects zip-slip and oversized entries`() {
        val att = Attachment(name = "slides.pdf", mime = "application/pdf", file = "slides-1.pdf")
        val bundle = ExportBundle(exportedAt = 999L, snapshot = Snapshot(courses = listOf(sampleCourse(attachments = listOf(att)))))
        val rawBytes = "pdf-binary-payload".encodeToByteArray()

        val zipBytes = BackupArchive.writeZip(bundle, readAttachment = { name -> if (name == "slides-1.pdf") rawBytes else null })
        assertTrue(BackupArchive.isZipHeader(zipBytes))

        val parsed = BackupArchive.readZip(ByteArrayInputStream(zipBytes))
        assertEquals(
            listOf(att),
            parsed.bundle.snapshot.courses
                .single()
                .attachments,
        )
        assertContentEquals(rawBytes, parsed.attachments["slides-1.pdf"])

        // Craft a ZIP containing a zip-slip entry (ignored) and valid json
        val zipSlipBytes = ByteArrayOutputStream()
        ZipOutputStream(zipSlipBytes).use { zos ->
            zos.putNextEntry(ZipEntry(BackupArchive.BACKUP_JSON_ENTRY))
            zos.write(bundle.toJson(pretty = false).encodeToByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("attachments/../evil.txt"))
            zos.write("evil".encodeToByteArray())
            zos.closeEntry()
        }
        val parsedSlip = BackupArchive.readZip(ByteArrayInputStream(zipSlipBytes.toByteArray()))
        assertTrue(parsedSlip.attachments.isEmpty())

        // Craft a ZIP containing an oversized attachment entry (rejected)
        val oversizedZip = ByteArrayOutputStream()
        ZipOutputStream(oversizedZip).use { zos ->
            zos.putNextEntry(ZipEntry(BackupArchive.BACKUP_JSON_ENTRY))
            zos.write(bundle.toJson(pretty = false).encodeToByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("attachments/slides-1.pdf"))
            zos.write(ByteArray(32))
            zos.closeEntry()
        }
        assertFailsWith<IllegalArgumentException> {
            BackupArchive.readZip(ByteArrayInputStream(oversizedZip.toByteArray()), maxAttachmentBytes = 16L)
        }
        assertEquals(MAX_ATTACHMENT_BYTES, 20L * 1024L * 1024L)
    }

    @Test
    fun `BackupArchive throws BackupArchiveLimitException for entry count and size overflows and detects backup json`() {
        val att = Attachment(name = "slides.pdf", mime = "application/pdf", file = "slides-1.pdf")
        val bundle = ExportBundle(exportedAt = 999L, snapshot = Snapshot(courses = listOf(sampleCourse(attachments = listOf(att)))))
        val validZip = BackupArchive.writeZip(bundle, readAttachment = { "hello".encodeToByteArray() })
        assertTrue(BackupArchive.containsBackupJson(validZip))

        // Non-backup ZIP (e.g. XLSX) returns false for containsBackupJson
        val xlsxZip = ByteArrayOutputStream()
        ZipOutputStream(xlsxZip).use { zos ->
            zos.putNextEntry(ZipEntry("xl/workbook.xml"))
            zos.write("<workbook/>".encodeToByteArray())
            zos.closeEntry()
        }
        assertFalse(BackupArchive.containsBackupJson(xlsxZip.toByteArray()))

        // Entry count overflow throws BackupArchiveLimitException(ENTRIES)
        val tooManyEntriesZip = ByteArrayOutputStream()
        ZipOutputStream(tooManyEntriesZip).use { zos ->
            zos.putNextEntry(ZipEntry(BackupArchive.BACKUP_JSON_ENTRY))
            zos.write(bundle.toJson(pretty = false).encodeToByteArray())
            zos.closeEntry()
            repeat(BackupArchive.MAX_ENTRIES) { idx ->
                zos.putNextEntry(ZipEntry("extra-$idx.txt"))
                zos.write("x".encodeToByteArray())
                zos.closeEntry()
            }
        }
        val entriesErr =
            assertFailsWith<BackupArchiveLimitException> {
                BackupArchive.readZip(ByteArrayInputStream(tooManyEntriesZip.toByteArray()))
            }
        assertEquals(BackupArchiveLimitException.LimitKind.ENTRIES, entriesErr.limitKind)

        // Attachment entry size overflow throws BackupArchiveLimitException(ATTACHMENT_BYTES)
        val oversizedAttZip = ByteArrayOutputStream()
        ZipOutputStream(oversizedAttZip).use { zos ->
            zos.putNextEntry(ZipEntry(BackupArchive.BACKUP_JSON_ENTRY))
            zos.write(bundle.toJson(pretty = false).encodeToByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("attachments/slides-1.pdf"))
            zos.write(ByteArray(32))
            zos.closeEntry()
        }
        val attErr =
            assertFailsWith<BackupArchiveLimitException> {
                BackupArchive.readZip(ByteArrayInputStream(oversizedAttZip.toByteArray()), maxAttachmentBytes = 16L)
            }
        assertEquals(BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES, attErr.limitKind)

        // JSON entry size overflow throws BackupArchiveLimitException(JSON_BYTES)
        val jsonErr =
            assertFailsWith<BackupArchiveLimitException> {
                BackupArchive.readZip(ByteArrayInputStream(validZip), maxJsonBytes = 8)
            }
        assertEquals(BackupArchiveLimitException.LimitKind.JSON_BYTES, jsonErr.limitKind)

        // Total byte budget overflow throws BackupArchiveLimitException(TOTAL_BYTES)
        val totalErr =
            assertFailsWith<BackupArchiveLimitException> {
                BackupArchive.readZip(
                    ByteArrayInputStream(oversizedAttZip.toByteArray()),
                    maxJsonBytes = 4096,
                    maxAttachmentBytes = 4096L,
                    maxTotalBytes =
                        bundle
                            .toJson(pretty = false)
                            .encodeToByteArray()
                            .size
                            .toLong() + 8L,
                )
            }
        assertEquals(BackupArchiveLimitException.LimitKind.TOTAL_BYTES, totalErr.limitKind)
    }

    private fun writeCompressedBackupZip(
        prefixEntries: List<Pair<String, Int>>,
        bundle: ExportBundle,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.setLevel(Deflater.BEST_COMPRESSION)
            val chunk = ByteArray(64 * 1024)
            for ((name, size) in prefixEntries) {
                zos.putNextEntry(ZipEntry(name))
                var remaining = size
                while (remaining > 0) {
                    val toWrite = minOf(remaining, chunk.size)
                    zos.write(chunk, 0, toWrite)
                    remaining -= toWrite
                }
                zos.closeEntry()
            }
            zos.putNextEntry(ZipEntry(BackupArchive.BACKUP_JSON_ENTRY))
            zos.write(bundle.toJson(pretty = false).encodeToByteArray())
            zos.closeEntry()
        }
        return out.toByteArray()
    }

    @Test
    fun `BackupArchive enforces total byte budget on skipped, unsafe attachment, and directory entries`() {
        val bundle = ExportBundle(exportedAt = 999L, snapshot = Snapshot(courses = listOf(sampleCourse())))
        val budget = 1L * 1024L * 1024L
        val oversized = 2 * 1024 * 1024

        for (entryName in listOf("ignored.bin", "attachments/../evil.bin", "dir/")) {
            val zipBytes = writeCompressedBackupZip(listOf(entryName to oversized), bundle)
            val err =
                assertFailsWith<BackupArchiveLimitException>("Expected TOTAL_BYTES limit for $entryName") {
                    BackupArchive.readZip(
                        input = ByteArrayInputStream(zipBytes),
                        maxJsonBytes = 1024 * 1024,
                        maxAttachmentBytes = 1024 * 1024L,
                        maxTotalBytes = budget,
                    )
                }
            assertEquals(BackupArchiveLimitException.LimitKind.TOTAL_BYTES, err.limitKind, "Entry: $entryName")
            assertFalse(
                BackupArchive.containsBackupJson(zipBytes, maxTotalBytes = budget),
                "containsBackupJson should stop and return false for oversized $entryName",
            )
        }

        // Valid archive with small directory and skipped entries under budget still succeeds
        val validWithSkipped =
            writeCompressedBackupZip(
                prefixEntries = listOf("dir/" to 0, "ignored.bin" to 128, "attachments/../ignored.bin" to 64),
                bundle = bundle,
            )
        assertTrue(BackupArchive.containsBackupJson(validWithSkipped, maxTotalBytes = budget))
        val parsed = BackupArchive.readZip(ByteArrayInputStream(validWithSkipped), maxTotalBytes = budget)
        assertEquals(1, parsed.bundle.snapshot.courses.size)
    }
}
