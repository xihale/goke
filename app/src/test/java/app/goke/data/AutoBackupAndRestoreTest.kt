package app.goke.data

import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.export.ExportBundle
import app.goke.core.export.SharedTimetable
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.ExceptionType
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.ui.screens.BackupLoadException
import app.goke.ui.screens.ImportState
import app.goke.ui.screens.backupLoadErrorMessage
import app.goke.ui.screens.buildBackupMergeChangeSet
import app.goke.ui.screens.classifyTextImport
import app.goke.ui.screens.parseBackupStream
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
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = SmokeTestApp::class, sdk = [35])
class AutoBackupAndRestoreTest {
    @Test
    fun `listBackups filters backup files sorts newest first and deleteBackup removes entry`() {
        val dir = Files.createTempDirectory("goke-backup-test").toFile()
        try {
            val olderAuto = File(dir, "goke-20261220-0800.json").apply { writeText("{}") }
            val newerAuto = File(dir, "goke-20261222-0800.json").apply { writeText("{\"a\":1}") }
            val preRestore = File(dir, "pre-restore-20261223-091500.json").apply { writeText("{\"b\":2}") }
            val ignored = File(dir, "notes.txt").apply { writeText("ignore me") }
            val ignoredJson = File(dir, "other.json").apply { writeText("{}") }

            olderAuto.setLastModified(1_000L)
            newerAuto.setLastModified(2_000L)
            preRestore.setLastModified(3_000L)
            ignored.setLastModified(4_000L)
            ignoredJson.setLastModified(5_000L)

            val entries = AutoBackup.listBackupsInDir(dir)
            assertEquals(3, entries.size)
            assertEquals("pre-restore-20261223-091500.json", entries[0].name)
            assertEquals(AutoBackup.BackupKind.PRE_RESTORE, entries[0].kind)
            assertEquals("goke-20261222-0800.json", entries[1].name)
            assertEquals(AutoBackup.BackupKind.AUTO, entries[1].kind)
            assertEquals("goke-20261220-0800.json", entries[2].name)

            assertTrue(AutoBackup.deleteBackup(entries[1].file))
            val afterDelete = AutoBackup.listBackupsInDir(dir)
            assertEquals(listOf("pre-restore-20261223-091500.json", "goke-20261220-0800.json"), afterDelete.map { it.name })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `savePreRestoreSnapshot writes valid bundle and enforces bounded retention`() {
        val dir = Files.createTempDirectory("goke-prerestore-test").toFile()
        try {
            val snap = Snapshot(tasks = listOf(Task("t-keep", "Keep me", important = true)))
            repeat(5) { idx ->
                val result = AutoBackup.savePreRestoreSnapshotToDir(dir, snap, keep = 3, now = 1_766_486_400_000L + idx * 1_000L)
                assertTrue(result.isSuccess)
                result.getOrThrow().setLastModified(10_000L + idx * 1_000L)
            }
            val listed = AutoBackup.listBackupsInDir(dir)
            assertEquals(3, listed.size)
            assertTrue(listed.all { it.kind == AutoBackup.BackupKind.PRE_RESTORE })
            val decoded = ExportBundle.fromJson(listed.first().file.readText(Charsets.UTF_8))
            assertEquals(1, decoded.snapshot.tasks.size)
            assertTrue(
                decoded.snapshot.tasks
                    .single()
                    .isImportant,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `replaceAll invokes beforeReplace before clearing and aborts if safety snapshot fails`() =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            val repo = app.repo
            repo.load()

            val original = Snapshot(tasks = listOf(Task("orig-1", "Original task")))
            repo.replaceAll(original)

            val incoming = Snapshot(tasks = listOf(Task("new-1", "Replacement task")))
            var hookSawOriginal = false
            val failed =
                runCatching {
                    repo.replaceAll(incoming) { current ->
                        hookSawOriginal = current.find("orig-1") != null
                        throw IOException("disk full")
                    }
                }
            assertTrue(failed.isFailure)
            assertTrue(hookSawOriginal)
            // Original data must still be intact because beforeReplace threw before db.clearAll()
            assertNotNull(repo.snapshot.value.find("orig-1"))
            assertNull(repo.snapshot.value.find("new-1"))

            // When beforeReplace succeeds, replacement proceeds
            var savedBeforeClear: Snapshot? = null
            repo.replaceAll(incoming) { current -> savedBeforeClear = current }
            assertNotNull(savedBeforeClear?.find("orig-1"))
            assertNull(repo.snapshot.value.find("orig-1"))
            assertNotNull(repo.snapshot.value.find("new-1"))
        }

    @Test
    fun `merge restore excludes tombstones commits one undoable ChangeSet and undo restores exact prior state`() =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            val repo = app.repo
            repo.load()

            val localKeep = Task("local-only", "Stay local")
            val localModify = Task("shared-1", "Old title")
            repo.replaceAll(Snapshot(tasks = listOf(localKeep, localModify)))

            val incomingNew = Task("from-backup", "New from iOS", important = true)
            val incomingModified = Task("shared-1", "Updated title")
            val incomingDeleted = Task("tombstone-1", "Deleted in backup", deletedAt = 1234L)
            val incoming = Snapshot(tasks = listOf(incomingNew, incomingModified, incomingDeleted))

            val cs =
                buildBackupMergeChangeSet(
                    current = repo.snapshot.value,
                    incoming = incoming,
                    description = "Merge backup",
                    now = 5_000L,
                    id = "cs-merge-test",
                )
            assertEquals(Source.IMPORT, cs.source)
            assertEquals(2, cs.changes.size)

            repo.commit(cs)
            assertNotNull(repo.snapshot.value.find("local-only"))
            assertEquals("Updated title", (repo.snapshot.value.find("shared-1") as Task).title)
            val mergedTask = repo.snapshot.value.find("from-backup") as Task
            assertTrue(mergedTask.isImportant)
            assertNull(repo.snapshot.value.find("tombstone-1"))

            // Merging the same backup again produces an empty diff
            val noopCs =
                buildBackupMergeChangeSet(
                    current = repo.snapshot.value,
                    incoming = incoming,
                    description = "Merge backup again",
                    now = 6_000L,
                )
            assertTrue(noopCs.isEmpty)

            // Undoing the single ChangeSet restores the exact prior state
            assertTrue(repo.undo(cs.id))
            assertNotNull(repo.snapshot.value.find("local-only"))
            assertEquals("Old title", (repo.snapshot.value.find("shared-1") as Task).title)
            assertNull(repo.snapshot.value.find("from-backup"))
        }

    @Test
    fun `parseBackupStream differentiates too-large invalid-json and io errors`() {
        val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()

        val tooLargeErr =
            runCatching {
                parseBackupStream(ByteArrayInputStream(ByteArray(128) { 'a'.code.toByte() }), maxBytes = 64)
            }.exceptionOrNull()
        assertTrue(tooLargeErr is BackupLoadException.TooLarge)
        assertEquals(app.getString(R.string.restore_failed_too_large), backupLoadErrorMessage(app, tooLargeErr!!))

        val invalidJsonErr =
            runCatching {
                parseBackupStream(ByteArrayInputStream("not valid json".toByteArray()), maxBytes = 1024)
            }.exceptionOrNull()
        assertTrue(invalidJsonErr is BackupLoadException.InvalidFormat)
        assertEquals(app.getString(R.string.restore_failed_invalid_json), backupLoadErrorMessage(app, invalidJsonErr!!))

        val ioStream =
            object : InputStream() {
                override fun read(): Int = throw IOException("stream broken")
            }
        val ioErr = runCatching { parseBackupStream(ioStream, maxBytes = 1024) }.exceptionOrNull()
        assertTrue(ioErr is BackupLoadException.IoError)
        assertEquals(app.getString(R.string.restore_failed_io), backupLoadErrorMessage(app, ioErr!!))
    }

    @Test
    fun `saveManualBackupToDir writes valid bundle classifies as MANUAL and prunes combined auto and manual backups`() {
        val dir = Files.createTempDirectory("goke-manual-backup-test").toFile()
        try {
            val olderAuto = File(dir, "goke-20261220-0800.json").apply { writeText("{}") }
            olderAuto.setLastModified(1_000L)

            val snap = Snapshot(tasks = listOf(Task("t-manual", "Manual backup task", important = true)))
            repeat(3) { idx ->
                val result = AutoBackup.saveManualBackupToDir(dir, snap, keep = 2, now = 1_766_486_400_000L + idx * 1_000L)
                assertTrue(result.isSuccess)
                result.getOrThrow().setLastModified(10_000L + idx * 1_000L)
            }

            val listed = AutoBackup.listBackupsInDir(dir)
            assertEquals(2, listed.size)
            assertTrue(listed.all { it.kind == AutoBackup.BackupKind.MANUAL })
            val decoded = ExportBundle.fromJson(listed.first().file.readText(Charsets.UTF_8))
            assertEquals(
                "t-manual",
                decoded.snapshot.tasks
                    .single()
                    .id,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `classifyTextImport detects ICS JSON backup and rejects unsupported text`() {
        val icsState = classifyTextImport("schedule.ics", "BEGIN:VCALENDAR\nVERSION:2.0\nEND:VCALENDAR", "unsupported")
        assertTrue(icsState is ImportState.Ready)
        assertEquals(ImportState.Kind.ICS, (icsState as ImportState.Ready).kind)

        val bundleJson = ExportBundle(exportedAt = 1_766_486_400_000L, snapshot = Snapshot(tasks = listOf(Task("t1", "Task 1")))).toJson()
        val jsonState = classifyTextImport("goke-backup.json", bundleJson, "unsupported")
        assertTrue(jsonState is ImportState.Ready)
        val readyJson = jsonState as ImportState.Ready
        assertEquals(ImportState.Kind.BACKUP_JSON, readyJson.kind)
        assertNotNull(readyJson.backupBundle)
        assertEquals(
            "t1",
            readyJson.backupBundle
                ?.snapshot
                ?.tasks
                ?.single()
                ?.id,
        )

        val unknownState = classifyTextImport("notes.txt", "hello world plain text", "unsupported")
        assertTrue(unknownState is ImportState.Failed)
        assertEquals("unsupported", (unknownState as ImportState.Failed).message)
    }

    @Test
    fun `classifyTextImport detects Android and iOS goke timetable v1 JSON and preserves legacy backup`() {
        val sem =
            Semester(
                id = "sem-1",
                name = "2026秋",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                periods = GdutPeriods.default,
                isCurrent = true,
            )
        val course =
            Course(
                id = "c1",
                semesterId = sem.id,
                name = "高等数学",
                teacher = "张老师",
                room = "教1-101",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2, 3),
                colorIndex = 0,
            )
        val ex =
            CourseException(
                id = "ex1",
                courseId = course.id,
                week = 2,
                type = ExceptionType.CANCEL,
            )
        val androidJson = SharedTimetable.fromSnapshot(Snapshot(semesters = listOf(sem), courses = listOf(course), exceptions = listOf(ex)), "我的课表", updatedAt = 1000L).toJson()
        val androidState = classifyTextImport("我的课表.json", androidJson, "unsupported")
        assertTrue(androidState is ImportState.Ready)
        val readyAndroid = androidState as ImportState.Ready
        assertEquals(ImportState.Kind.TIMETABLE_JSON, readyAndroid.kind)
        assertNotNull(readyAndroid.sharedTimetable)
        assertEquals(1, readyAndroid.sharedTimetable?.courses?.size)
        assertEquals(1, readyAndroid.sharedTimetable?.exceptions?.size)

        // iOS JSONEncoder omits nil optionals (code, expiresAt, startTime, endTime) and sorts keys
        val iosJson =
            """
            {"courses":[{"colorIndex":1,"dayOfWeek":2,"endPeriod":4,"kind":"NORMAL","name":"操作系统","note":"","room":"教2-201","startPeriod":3,"teacher":"李老师","weeks":[1,2,3]}],"exceptions":[],"name":"iOS导出课表","schema":"goke.timetable.v1","semester":{"name":"2026秋","periods":[{"end":"09:15","index":1,"start":"08:30"}],"totalWeeks":18,"week1Monday":"2026-09-07"},"updatedAt":1700000000000}
            """.trimIndent()
        val iosState = classifyTextImport("Goke_2026_timetable.json", iosJson, "unsupported")
        assertTrue(iosState is ImportState.Ready)
        val readyIos = iosState as ImportState.Ready
        assertEquals(ImportState.Kind.TIMETABLE_JSON, readyIos.kind)
        assertEquals(
            "操作系统",
            readyIos.sharedTimetable
                ?.courses
                ?.single()
                ?.name,
        )

        // Legacy mintcal-web JSON still classifies as BACKUP_JSON
        val legacyWebJson = """{"app":"mintcal-web","exportedAt":1700000000000,"records":[]}"""
        val legacyState = classifyTextImport("mintcal.json", legacyWebJson, "unsupported")
        assertTrue(legacyState is ImportState.Ready)
        assertEquals(ImportState.Kind.BACKUP_JSON, (legacyState as ImportState.Ready).kind)
    }

    @Test
    fun `classifyTextImport rejects unsupported timetable schema version and malformed JSON cleanly`() {
        val v2Json =
            """
            {"schema":"goke.timetable.v2","name":"Future","updatedAt":1,"semester":{"name":"2027","week1Monday":"2027-03-01","totalWeeks":16,"periods":[]},"courses":[],"exceptions":[]}
            """.trimIndent()
        val v2State = classifyTextImport("future.json", v2Json, "unsupported")
        assertTrue(v2State is ImportState.Failed)
        assertEquals("unsupported", (v2State as ImportState.Failed).message)

        val malformedState = classifyTextImport("broken.json", "{not valid json", "unsupported")
        assertTrue(malformedState is ImportState.Failed)
        assertEquals("unsupported", (malformedState as ImportState.Failed).message)

        val randomJsonState = classifyTextImport("random.json", """{"hello":"world"}""", "unsupported")
        assertTrue(randomJsonState is ImportState.Failed)
        assertEquals("unsupported", (randomJsonState as ImportState.Failed).message)

        // Empty course list with v1 schema is classified as TIMETABLE_JSON; toImport yields empty courses
        val emptyCoursesJson =
            """
            {"schema":"goke.timetable.v1","name":"空课表","updatedAt":1,"semester":{"name":"2026秋","week1Monday":"2026-09-07","totalWeeks":18,"periods":[]},"courses":[],"exceptions":[]}
            """.trimIndent()
        val emptyState = classifyTextImport("empty.json", emptyCoursesJson, "unsupported")
        assertTrue(emptyState is ImportState.Ready)
        assertEquals(ImportState.Kind.TIMETABLE_JSON, (emptyState as ImportState.Ready).kind)
    }
}
