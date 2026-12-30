package app.goke.core

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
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
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Random
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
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
    fun `AttachmentRefs collects ChangeSet references for extraKeep and preserves trash when includeDeleted is true`() {
        val removedFromTask = Attachment(name = "removed.jpg", mime = "image/jpeg", file = "removed.jpg")
        val addedToTask = Attachment(name = "added.jpg", mime = "image/jpeg", file = "added.jpg")
        val deletedCourseAtt = Attachment(name = "course-del.pdf", mime = "application/pdf", file = "course-del.pdf")
        val trashTaskAtt = Attachment(name = "trash.png", mime = "image/png", file = "trash.png")
        val unsafeAtt = Attachment(name = "evil.bin", mime = "application/octet-stream", file = "../evil.bin")

        val beforeTask = Task(id = "t1", title = "HW", attachments = listOf(removedFromTask, unsafeAtt))
        val afterTask = beforeTask.copy(attachments = listOf(addedToTask))
        val removedCourse = sampleCourse(id = "c-del", attachments = listOf(deletedCourseAtt))
        val addedTask = Task(id = "t2", title = "New", attachments = listOf(Attachment("new.pdf", "application/pdf", "new.pdf")))

        val undoable =
            ChangeSet(
                id = "cs-undo",
                changes =
                    listOf(
                        Change.Modify(before = beforeTask, after = afterTask),
                        Change.Remove(before = removedCourse),
                        Change.Add(after = addedTask),
                    ),
            )

        assertEquals(emptySet(), AttachmentRefs.referencedFileNames(null))
        assertEquals(emptySet(), AttachmentRefs.referencedFileNames(ChangeSet(id = "empty")))

        val undoRefs = AttachmentRefs.referencedFileNames(undoable)
        assertEquals(setOf("removed.jpg", "added.jpg", "course-del.pdf", "new.pdf"), undoRefs)

        val snap =
            Snapshot(
                tasks =
                    listOf(
                        afterTask,
                        Task(id = "t-trash", title = "Trash", attachments = listOf(trashTaskAtt), deletedAt = 123L),
                    ),
            )
        val stored = setOf("removed.jpg", "added.jpg", "course-del.pdf", "trash.png", "draft-orphan.jpg")

        // While undoable is active and trash is protected, only draft-orphan.jpg is an orphan
        val orphansDuringUndo =
            AttachmentRefs.orphanFileNames(
                storedFiles = stored,
                snapshot = snap,
                extraKeep = undoRefs,
                includeDeleted = true,
            )
        assertEquals(setOf("draft-orphan.jpg"), orphansDuringUndo)

        // Once undoable settles, removed.jpg and course-del.pdf become orphans while trash.png stays protected
        val orphansAfterUndoSettles =
            AttachmentRefs.orphanFileNames(
                storedFiles = stored,
                snapshot = snap,
                extraKeep = emptySet(),
                includeDeleted = true,
            )
        assertEquals(setOf("removed.jpg", "course-del.pdf", "draft-orphan.jpg"), orphansAfterUndoSettles)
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

    private fun writeBackupZipBytes(
        bundle: ExportBundle,
        readAttachment: (String) -> ByteArray? = { null },
    ): ByteArray {
        val out = ByteArrayOutputStream()
        BackupArchive.writeZip(
            bundle = bundle,
            output = out,
            openAttachment = { name -> readAttachment(name)?.let(::ByteArrayInputStream) },
        )
        return out.toByteArray()
    }

    @Test
    fun `BackupArchive round-trips ZIP bundle and rejects zip-slip and oversized entries`() {
        val dir = Files.createTempDirectory("goke-roundtrip-zip-test").toFile()
        try {
            val att = Attachment(name = "slides.pdf", mime = "application/pdf", file = "slides-1.pdf")
            val bundle = ExportBundle(exportedAt = 999L, snapshot = Snapshot(courses = listOf(sampleCourse(attachments = listOf(att)))))
            val rawBytes = "pdf-binary-payload".encodeToByteArray()

            val zipBytes = writeBackupZipBytes(bundle) { name -> if (name == "slides-1.pdf") rawBytes else null }
            assertTrue(BackupArchive.isZipHeader(zipBytes))

            val zipFile = File(dir, "roundtrip.zip").apply { writeBytes(zipBytes) }
            val summary = BackupArchive.inspectZip(zipFile)
            assertEquals(
                listOf(att),
                summary.bundle.snapshot.courses
                    .single()
                    .attachments,
            )
            assertEquals(setOf("slides-1.pdf"), summary.attachmentNames)
            val extracted = linkedMapOf<String, ByteArray>()
            val failed =
                BackupArchive.extractAttachments(zipFile, summary.attachmentNames) { fileName, input ->
                    extracted[fileName] = input.readBytes()
                    true
                }
            assertEquals(0, failed)
            assertContentEquals(rawBytes, extracted["slides-1.pdf"])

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
            val zipSlipFile = File(dir, "zip-slip.zip").apply { writeBytes(zipSlipBytes.toByteArray()) }
            val parsedSlip = BackupArchive.inspectZip(zipSlipFile)
            assertTrue(parsedSlip.attachmentNames.isEmpty())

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
            val oversizedFile = File(dir, "oversized.zip").apply { writeBytes(oversizedZip.toByteArray()) }
            assertFailsWith<IllegalArgumentException> {
                BackupArchive.inspectZip(oversizedFile, maxAttachmentBytes = 16L)
            }
            assertEquals(MAX_ATTACHMENT_BYTES, 20L * 1024L * 1024L)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `BackupArchive throws BackupArchiveLimitException for entry count and size overflows and detects backup json`() {
        val dir = Files.createTempDirectory("goke-limits-zip-test").toFile()
        try {
            val att = Attachment(name = "slides.pdf", mime = "application/pdf", file = "slides-1.pdf")
            val bundle = ExportBundle(exportedAt = 999L, snapshot = Snapshot(courses = listOf(sampleCourse(attachments = listOf(att)))))
            val validZip = writeBackupZipBytes(bundle) { "hello".encodeToByteArray() }
            val validFile = File(dir, "valid.zip").apply { writeBytes(validZip) }
            assertNotNull(BackupArchive.inspectZipOrNull(validFile))

            // Non-backup ZIP (e.g. XLSX) returns null for inspectZipOrNull
            val xlsxZip = ByteArrayOutputStream()
            ZipOutputStream(xlsxZip).use { zos ->
                zos.putNextEntry(ZipEntry("xl/workbook.xml"))
                zos.write("<workbook/>".encodeToByteArray())
                zos.closeEntry()
            }
            val xlsxFile = File(dir, "sheet.xlsx").apply { writeBytes(xlsxZip.toByteArray()) }
            assertNull(BackupArchive.inspectZipOrNull(xlsxFile))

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
            val tooManyEntriesFile = File(dir, "too-many.zip").apply { writeBytes(tooManyEntriesZip.toByteArray()) }
            val entriesErr =
                assertFailsWith<BackupArchiveLimitException> {
                    BackupArchive.inspectZip(tooManyEntriesFile)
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
            val oversizedAttFile = File(dir, "oversized-att.zip").apply { writeBytes(oversizedAttZip.toByteArray()) }
            val attErr =
                assertFailsWith<BackupArchiveLimitException> {
                    BackupArchive.inspectZip(oversizedAttFile, maxAttachmentBytes = 16L)
                }
            assertEquals(BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES, attErr.limitKind)

            // JSON entry size overflow throws BackupArchiveLimitException(JSON_BYTES)
            val jsonErr =
                assertFailsWith<BackupArchiveLimitException> {
                    BackupArchive.inspectZip(validFile, maxJsonBytes = 8)
                }
            assertEquals(BackupArchiveLimitException.LimitKind.JSON_BYTES, jsonErr.limitKind)

            // Total byte budget overflow throws BackupArchiveLimitException(TOTAL_BYTES)
            val totalErr =
                assertFailsWith<BackupArchiveLimitException> {
                    BackupArchive.inspectZip(
                        oversizedAttFile,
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
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `BackupArchive streaming writeZip inspectZip and extractAttachments enforce limits and stream selectively`() {
        val dir = Files.createTempDirectory("goke-stream-zip-test").toFile()
        try {
            val attA = Attachment(name = "a.pdf", mime = "application/pdf", file = "a.pdf")
            val attB = Attachment(name = "b.pdf", mime = "application/pdf", file = "b.pdf")
            val bundle = ExportBundle(exportedAt = 777L, snapshot = Snapshot(courses = listOf(sampleCourse(attachments = listOf(attA, attB)))))
            val bytesA = "alpha-attachment-payload".encodeToByteArray()
            val bytesB = "beta-attachment-payload".encodeToByteArray()

            val zipFile = File(dir, "backup.zip")
            BufferedOutputStream(zipFile.outputStream()).use { out ->
                BackupArchive.writeZip(
                    bundle = bundle,
                    output = out,
                    openAttachment = { name ->
                        when (name) {
                            "a.pdf" -> ByteArrayInputStream(bytesA)
                            "b.pdf" -> ByteArrayInputStream(bytesB)
                            else -> null
                        }
                    },
                )
            }

            assertNotNull(BackupArchive.inspectZipOrNull(zipFile))
            val summary = BackupArchive.inspectZip(zipFile)
            assertEquals(setOf("a.pdf", "b.pdf"), summary.attachmentNames)
            assertEquals(
                listOf(attA, attB),
                summary.bundle.snapshot.courses
                    .single()
                    .attachments,
            )

            // Selective extraction + partial failure count
            val extracted = linkedMapOf<String, ByteArray>()
            val failed =
                BackupArchive.extractAttachments(
                    file = zipFile,
                    targetNames = setOf("a.pdf", "b.pdf", "missing.pdf"),
                ) { fileName, input ->
                    val data = input.readBytes()
                    if (fileName == "a.pdf") {
                        extracted[fileName] = data
                        true
                    } else {
                        false
                    }
                }
            // b.pdf returned false + missing.pdf not found in archive => 2 failures
            assertEquals(2, failed)
            assertContentEquals(bytesA, extracted["a.pdf"])
            assertFalse("b.pdf" in extracted)

            // Limit checks on inspectZip
            val attErr =
                assertFailsWith<BackupArchiveLimitException> {
                    BackupArchive.inspectZip(zipFile, maxAttachmentBytes = 8L)
                }
            assertEquals(BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES, attErr.limitKind)

            val jsonErr =
                assertFailsWith<BackupArchiveLimitException> {
                    BackupArchive.inspectZip(zipFile, maxJsonBytes = 8)
                }
            assertEquals(BackupArchiveLimitException.LimitKind.JSON_BYTES, jsonErr.limitKind)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `BackupArchive 40 MiB streaming export inspect and extract succeed under -Xmx128m`() {
        val javaBin = File(System.getProperty("java.home"), "bin/java").absolutePath
        val classpath = System.getProperty("java.class.path")
        val process =
            ProcessBuilder(
                javaBin,
                "-Xmx128m",
                "-cp",
                classpath,
                BackupArchiveBoundedHeapMain::class.java.name,
            ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        assertEquals(0, exitCode, "Bounded-heap (-Xmx128m) child JVM failed:\n$output")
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
        val dir = Files.createTempDirectory("goke-bounded-skipped-test").toFile()
        try {
            for ((idx, entryName) in listOf("ignored.bin", "attachments/../evil.bin", "dir/").withIndex()) {
                val zipBytes = writeCompressedBackupZip(listOf(entryName to oversized), bundle)
                val zipFile = File(dir, "oversized-$idx.zip").apply { writeBytes(zipBytes) }
                val inspectErr =
                    assertFailsWith<BackupArchiveLimitException>("Expected inspectZip TOTAL_BYTES limit for $entryName") {
                        BackupArchive.inspectZip(
                            file = zipFile,
                            maxJsonBytes = 1024 * 1024,
                            maxAttachmentBytes = 1024 * 1024L,
                            maxTotalBytes = budget,
                        )
                    }
                assertEquals(BackupArchiveLimitException.LimitKind.TOTAL_BYTES, inspectErr.limitKind, "inspectZip Entry: $entryName")
                val inspectOrNullErr =
                    assertFailsWith<BackupArchiveLimitException>("Expected inspectZipOrNull TOTAL_BYTES limit for $entryName") {
                        BackupArchive.inspectZipOrNull(
                            file = zipFile,
                            maxJsonBytes = 1024 * 1024,
                            maxAttachmentBytes = 1024 * 1024L,
                            maxTotalBytes = budget,
                        )
                    }
                assertEquals(
                    BackupArchiveLimitException.LimitKind.TOTAL_BYTES,
                    inspectOrNullErr.limitKind,
                    "inspectZipOrNull Entry: $entryName",
                )
            }

            // Valid archive with small directory and skipped entries under budget still succeeds
            val validWithSkipped =
                writeCompressedBackupZip(
                    prefixEntries = listOf("dir/" to 0, "ignored.bin" to 128, "attachments/../ignored.bin" to 64),
                    bundle = bundle,
                )
            val validFile = File(dir, "valid-skipped.zip").apply { writeBytes(validWithSkipped) }
            assertNotNull(BackupArchive.inspectZipOrNull(validFile, maxTotalBytes = budget))
            val summary = BackupArchive.inspectZip(validFile, maxTotalBytes = budget)
            assertEquals(1, summary.bundle.snapshot.courses.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `BackupArchive writeZip stores precompressed media as STORED and deflates json and text attachments`() {
        val dir = Files.createTempDirectory("goke-stored-media-test").toFile()
        try {
            val precompressedNames = listOf("photo.jpg", "UPPER.JPG", "diagram.png", "slides.pdf", "clip.mp4", "report.docx")
            val compressibleNames = listOf("notes.txt", "data.json", "sheet.csv", "icon.svg", "raw.bin")
            val allNames = precompressedNames + compressibleNames
            val attachments = allNames.map { name -> Attachment(name = name, mime = "application/octet-stream", file = name) }
            val bundle = ExportBundle(exportedAt = 1234L, snapshot = Snapshot(courses = listOf(sampleCourse(attachments = attachments))))
            val payloads = allNames.associateWith { name -> "payload-content-repeated-".repeat(20).plus(name).encodeToByteArray() }

            val zipFile = File(dir, "mixed.zip")
            BufferedOutputStream(zipFile.outputStream()).use { out ->
                BackupArchive.writeZip(
                    bundle = bundle,
                    output = out,
                    openAttachment = { name -> payloads[name]?.let { ByteArrayInputStream(it) } },
                    reopenableAttachments = true,
                )
            }

            ZipFile(zipFile).use { zip ->
                val jsonEntry = assertNotNull(zip.getEntry(BackupArchive.BACKUP_JSON_ENTRY))
                assertEquals(ZipEntry.DEFLATED, jsonEntry.method)

                for (name in precompressedNames) {
                    val entry = assertNotNull(zip.getEntry("${BackupArchive.ATTACHMENTS_PREFIX}$name"), "Missing $name")
                    val expectedBytes = payloads.getValue(name)
                    val crc = CRC32().apply { update(expectedBytes) }.value
                    assertEquals(ZipEntry.STORED, entry.method, "Expected STORED for $name")
                    assertEquals(expectedBytes.size.toLong(), entry.size, "Size mismatch for $name")
                    assertEquals(expectedBytes.size.toLong(), entry.compressedSize, "Compressed size mismatch for $name")
                    assertEquals(crc, entry.crc, "CRC-32 mismatch for $name")
                    assertContentEquals(expectedBytes, zip.getInputStream(entry).use { it.readBytes() })
                }

                for (name in compressibleNames) {
                    val entry = assertNotNull(zip.getEntry("${BackupArchive.ATTACHMENTS_PREFIX}$name"), "Missing $name")
                    assertEquals(ZipEntry.DEFLATED, entry.method, "Expected DEFLATED for $name")
                    assertContentEquals(payloads.getValue(name), zip.getInputStream(entry).use { it.readBytes() })
                }
            }

            // One-shot stream fallback (reopenableAttachments = false) opens each stream once and still round-trips
            val openCounts = linkedMapOf<String, Int>()
            val oneShotZip = File(dir, "oneshot.zip")
            BufferedOutputStream(oneShotZip.outputStream()).use { out ->
                BackupArchive.writeZip(
                    bundle = bundle,
                    output = out,
                    openAttachment = { name ->
                        val count = (openCounts[name] ?: 0) + 1
                        openCounts[name] = count
                        if (count == 1) payloads[name]?.let { ByteArrayInputStream(it) } else null
                    },
                    reopenableAttachments = false,
                )
            }
            for (name in allNames) {
                assertEquals(1, openCounts[name], "One-shot mode must open $name exactly once")
            }
            ZipFile(oneShotZip).use { zip ->
                val jpgEntry = assertNotNull(zip.getEntry("${BackupArchive.ATTACHMENTS_PREFIX}photo.jpg"))
                assertEquals(ZipEntry.DEFLATED, jpgEntry.method)
                assertContentEquals(payloads.getValue("photo.jpg"), zip.getInputStream(jpgEntry).use { it.readBytes() })
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `BackupArchive inspectZip and inspectZipOrNull use ZipFile central directory without decompressing attachments`() {
        val dir = Files.createTempDirectory("goke-zipfile-inspect-test").toFile()
        try {
            val att = Attachment(name = "notes.txt", mime = "text/plain", file = "notes.txt")
            val bundle = ExportBundle(exportedAt = 456L, snapshot = Snapshot(courses = listOf(sampleCourse(attachments = listOf(att)))))
            val payload = "compressible-text-body-".repeat(64).encodeToByteArray()
            val zipBytes = writeBackupZipBytes(bundle) { name -> if (name == "notes.txt") payload else null }

            // Corrupt the compressed data of attachments/notes.txt while leaving the ZIP central directory intact.
            // If inspectZip decompressed attachment payloads, this would fail with ZipException.
            val corrupted = zipBytes.copyOf()
            val marker = "${BackupArchive.ATTACHMENTS_PREFIX}notes.txt".encodeToByteArray()
            val localNameIdx = indexOfBytes(corrupted, marker)
            assertTrue(localNameIdx > 0)
            val dataStart = localNameIdx + marker.size
            for (i in dataStart until minOf(dataStart + 16, corrupted.size)) {
                corrupted[i] = (corrupted[i].toInt() xor 0xFF).toByte()
            }

            val zipFile = File(dir, "corrupt-att-payload.zip").apply { writeBytes(corrupted) }
            val summary = BackupArchive.inspectZip(zipFile)
            assertEquals(setOf("notes.txt"), summary.attachmentNames)
            assertEquals(
                "c1",
                summary.bundle.snapshot.courses
                    .single()
                    .id,
            )

            val summaryOrNull = BackupArchive.inspectZipOrNull(zipFile)
            assertNotNull(summaryOrNull)
            assertEquals(setOf("notes.txt"), summaryOrNull.attachmentNames)

            // Non-backup ZIP returns null from inspectZipOrNull
            val xlsxFile = File(dir, "sheet.xlsx")
            ZipOutputStream(xlsxFile.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("xl/workbook.xml"))
                zos.write("<workbook/>".encodeToByteArray())
                zos.closeEntry()
            }
            assertNull(BackupArchive.inspectZipOrNull(xlsxFile))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `BackupArchive rejects spoofed central-directory sizes on backup json and attachments`() {
        val dir = Files.createTempDirectory("goke-spoofed-size-test").toFile()
        try {
            val att = Attachment(name = "bomb.txt", mime = "text/plain", file = "bomb.txt")
            val bundle = ExportBundle(exportedAt = 789L, snapshot = Snapshot(courses = listOf(sampleCourse(attachments = listOf(att)))))
            val payload = ByteArray(256) { 'A'.code.toByte() }
            val validZip = writeBackupZipBytes(bundle) { name -> if (name == "bomb.txt") payload else null }

            // 1. Spoof backup.json central-directory uncompressed size to 4 bytes while actual JSON > 32 bytes
            val spoofedJsonZip = patchCentralDirectoryUncompressedSize(validZip, BackupArchive.BACKUP_JSON_ENTRY, 4)
            val spoofedJsonFile = File(dir, "spoofed-json.zip").apply { writeBytes(spoofedJsonZip) }
            ZipFile(spoofedJsonFile).use { zip ->
                assertEquals(4L, zip.getEntry(BackupArchive.BACKUP_JSON_ENTRY).size)
            }
            val jsonErr =
                assertFailsWith<BackupArchiveLimitException> {
                    BackupArchive.inspectZip(spoofedJsonFile, maxJsonBytes = 32)
                }
            assertEquals(BackupArchiveLimitException.LimitKind.JSON_BYTES, jsonErr.limitKind)

            // 2. Spoof attachment central-directory uncompressed size to 4 bytes while actual payload is 256 bytes
            val spoofedAttZip = patchCentralDirectoryUncompressedSize(validZip, "${BackupArchive.ATTACHMENTS_PREFIX}bomb.txt", 4)
            val spoofedAttFile = File(dir, "spoofed-att.zip").apply { writeBytes(spoofedAttZip) }
            ZipFile(spoofedAttFile).use { zip ->
                assertEquals(4L, zip.getEntry("${BackupArchive.ATTACHMENTS_PREFIX}bomb.txt").size)
            }
            // Attachment exceeds maxAttachmentBytes during actual stream extraction -> fails extraction
            val failedCount =
                BackupArchive.extractAttachments(
                    file = spoofedAttFile,
                    targetNames = setOf("bomb.txt"),
                    maxAttachmentBytes = 32L,
                    maxTotalBytes = 1024L,
                ) { _, input ->
                    input.readBytes()
                    true
                }
            assertEquals(1, failedCount)

            // Attachment exceeds maxTotalBytes during actual stream extraction -> throws TOTAL_BYTES even if callback swallows it
            val totalErr =
                assertFailsWith<BackupArchiveLimitException> {
                    BackupArchive.extractAttachments(
                        file = spoofedAttFile,
                        targetNames = setOf("bomb.txt"),
                        maxAttachmentBytes = 1024L,
                        maxTotalBytes = 32L,
                    ) { _, input ->
                        runCatching { input.readBytes() }.isSuccess
                    }
                }
            assertEquals(BackupArchiveLimitException.LimitKind.TOTAL_BYTES, totalErr.limitKind)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun indexOfBytes(
        haystack: ByteArray,
        needle: ByteArray,
    ): Int {
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun patchCentralDirectoryUncompressedSize(
        zipBytes: ByteArray,
        entryName: String,
        spoofedSize: Int,
    ): ByteArray {
        val patched = zipBytes.copyOf()
        val nameBytes = entryName.encodeToByteArray()
        var i = 0
        while (i <= patched.size - 46) {
            if (patched[i] == 0x50.toByte() &&
                patched[i + 1] == 0x4B.toByte() &&
                patched[i + 2] == 0x01.toByte() &&
                patched[i + 3] == 0x02.toByte()
            ) {
                val fnLen = (patched[i + 28].toInt() and 0xFF) or ((patched[i + 29].toInt() and 0xFF) shl 8)
                val extraLen = (patched[i + 30].toInt() and 0xFF) or ((patched[i + 31].toInt() and 0xFF) shl 8)
                val commentLen = (patched[i + 32].toInt() and 0xFF) or ((patched[i + 33].toInt() and 0xFF) shl 8)
                if (fnLen == nameBytes.size && i + 46 + fnLen <= patched.size) {
                    var matches = true
                    for (k in nameBytes.indices) {
                        if (patched[i + 46 + k] != nameBytes[k]) {
                            matches = false
                            break
                        }
                    }
                    if (matches) {
                        patched[i + 24] = (spoofedSize and 0xFF).toByte()
                        patched[i + 25] = ((spoofedSize ushr 8) and 0xFF).toByte()
                        patched[i + 26] = ((spoofedSize ushr 16) and 0xFF).toByte()
                        patched[i + 27] = ((spoofedSize ushr 24) and 0xFF).toByte()
                        return patched
                    }
                }
                i += 46 + fnLen + extraLen + commentLen
            } else {
                i++
            }
        }
        error("Central directory header not found for $entryName")
    }
}

object BackupArchiveBoundedHeapMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val workDir = Files.createTempDirectory("goke-heap-128m-test").toFile()
        try {
            val srcDir = File(workDir, "src").apply { mkdirs() }
            val dstDir = File(workDir, "dst").apply { mkdirs() }
            val attachmentSize = 10 * 1024 * 1024
            val count = 4
            val expectedCrcs = linkedMapOf<String, Long>()
            val attachments = mutableListOf<Attachment>()
            val rng = Random(42L)
            val buf = ByteArray(8192)

            repeat(count) { idx ->
                val name = "att-$idx.bin"
                val file = File(srcDir, name)
                val crc = CRC32()
                BufferedOutputStream(file.outputStream()).use { out ->
                    var remaining = attachmentSize
                    while (remaining > 0) {
                        val chunk = minOf(buf.size, remaining)
                        rng.nextBytes(buf)
                        out.write(buf, 0, chunk)
                        crc.update(buf, 0, chunk)
                        remaining -= chunk
                    }
                }
                expectedCrcs[name] = crc.value
                attachments += Attachment(name = name, mime = "application/octet-stream", file = name)
            }

            val course =
                Course(
                    id = "c-heap",
                    semesterId = "sem-heap",
                    name = "Large Attachments",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(1),
                    attachments = attachments,
                )
            val bundle = ExportBundle(exportedAt = 1_766_486_400_000L, snapshot = Snapshot(courses = listOf(course)))
            val zipFile = File(workDir, "backup-40m.zip")

            // 1. Stream export 40 MiB ZIP to disk
            BufferedOutputStream(zipFile.outputStream()).use { out ->
                BackupArchive.writeZip(
                    bundle = bundle,
                    output = out,
                    openAttachment = { fileName -> File(srcDir, fileName).inputStream().buffered() },
                )
            }
            check(zipFile.length() >= 40L * 1024L * 1024L) { "Expected >= 40 MiB archive, got ${zipFile.length()}" }
            check(BackupArchive.inspectZipOrNull(zipFile) != null) { "inspectZipOrNull(File) returned null" }

            // 2. Inspect ZIP in a single pass without retaining attachment bytes
            val summary = BackupArchive.inspectZip(zipFile)
            check(summary.attachmentNames == expectedCrcs.keys) { "Unexpected attachmentNames: ${summary.attachmentNames}" }

            System.gc()
            val runtime = Runtime.getRuntime()
            val liveHeapBytes = runtime.totalMemory() - runtime.freeMemory()
            check(liveHeapBytes < 32L * 1024L * 1024L) {
                "Expected post-GC preview heap < 32 MiB, got ${liveHeapBytes / (1024 * 1024)} MiB"
            }

            // 3. Deferred streaming extraction
            val failed =
                BackupArchive.extractAttachments(
                    file = zipFile,
                    targetNames = summary.attachmentNames,
                ) { fileName, input ->
                    val outFile = File(dstDir, fileName)
                    val crc = CRC32()
                    var total = 0L
                    BufferedOutputStream(outFile.outputStream()).use { out ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            crc.update(buf, 0, n)
                            total += n
                        }
                    }
                    total == attachmentSize.toLong() && crc.value == expectedCrcs[fileName]
                }
            check(failed == 0) { "Expected 0 failed attachments, got $failed" }
        } finally {
            workDir.deleteRecursively()
        }
    }
}
