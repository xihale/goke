package app.goke.data

import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.export.BackupArchive
import app.goke.core.export.BackupArchiveLimitException
import app.goke.core.export.ExportBundle
import app.goke.core.export.SharedTimetable
import app.goke.core.model.Attachment
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.ExceptionType
import app.goke.core.model.FocusMode
import app.goke.core.model.FocusSession
import app.goke.core.model.FocusSessionStatus
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskTemplate
import app.goke.share.Sharing
import app.goke.ui.Actions
import app.goke.ui.Nav
import app.goke.ui.screens.BackupLoadException
import app.goke.ui.screens.ImportState
import app.goke.ui.screens.RestorePreview
import app.goke.ui.screens.backupLoadErrorMessage
import app.goke.ui.screens.backupStagingDir
import app.goke.ui.screens.buildBackupMergeChangeSet
import app.goke.ui.screens.classifyTextImport
import app.goke.ui.screens.deleteStagedZipFile
import app.goke.ui.screens.executeBackupMerge
import app.goke.ui.screens.executeBackupReplace
import app.goke.ui.screens.loadImportStream
import app.goke.ui.screens.parseBackupArchiveStream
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.util.TimeZone
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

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
    fun `merge restore preserves focus sessions and task templates when only those differ and undo restores prior state`() =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            val repo = app.repo
            repo.load()

            val localTask = Task("task-base", "Base task")
            val localSessionKeep = FocusSession("fs-local", taskId = "task-base", startedAt = 1_000L, endedAt = 2_500L, focusedMinutes = 25)
            val localSessionShared = FocusSession("fs-shared", taskId = "task-base", startedAt = 3_000L, endedAt = 4_200L, focusedMinutes = 20)
            val localTemplateKeep = TaskTemplate("tpl-local", name = "Local Tpl", title = "Local Title")
            val localTemplateShared = TaskTemplate("tpl-shared", name = "Old Tpl", title = "Old Tpl Title")
            repo.replaceAll(
                Snapshot(
                    tasks = listOf(localTask),
                    focusSessions = listOf(localSessionKeep, localSessionShared),
                    taskTemplates = listOf(localTemplateKeep, localTemplateShared),
                ),
            )

            val incomingSessionNew =
                FocusSession(
                    id = "fs-new",
                    taskId = "task-base",
                    mode = FocusMode.STOPWATCH,
                    startedAt = 5_000L,
                    endedAt = 6_800L,
                    focusedMinutes = 30,
                    status = FocusSessionStatus.COMPLETED,
                )
            val incomingSessionModified = localSessionShared.copy(focusedMinutes = 45)
            val incomingSessionDeleted = FocusSession("fs-tombstone", taskId = "task-base", startedAt = 7_000L, endedAt = 7_600L, focusedMinutes = 10, deletedAt = 1_234L)
            val incomingTemplateNew = TaskTemplate("tpl-new", name = "Backup Tpl", title = "Backup Title", tags = listOf("exam"))
            val incomingTemplateModified = localTemplateShared.copy(name = "Updated Tpl", title = "Updated Tpl Title")
            val incomingTemplateDeleted = TaskTemplate("tpl-tombstone", name = "Deleted Tpl", title = "Deleted", deletedAt = 1_234L)

            val incoming =
                Snapshot(
                    tasks = listOf(localTask),
                    focusSessions = listOf(incomingSessionNew, incomingSessionModified, incomingSessionDeleted),
                    taskTemplates = listOf(incomingTemplateNew, incomingTemplateModified, incomingTemplateDeleted),
                )

            val cs =
                buildBackupMergeChangeSet(
                    current = repo.snapshot.value,
                    incoming = incoming,
                    description = "Merge focus sessions and templates",
                    now = 9_000L,
                    id = "cs-merge-focus-tpl",
                )
            assertFalse(cs.isEmpty)
            assertEquals(Source.IMPORT, cs.source)
            assertEquals(4, cs.changes.size)
            assertEquals(2, cs.addCount)
            assertEquals(2, cs.modifyCount)

            repo.commit(cs)
            assertNotNull(repo.snapshot.value.find("fs-local"))
            assertEquals(45, (repo.snapshot.value.find("fs-shared") as FocusSession).focusedMinutes)
            assertEquals(30, (repo.snapshot.value.find("fs-new") as FocusSession).focusedMinutes)
            assertNull(repo.snapshot.value.find("fs-tombstone"))

            assertNotNull(repo.snapshot.value.find("tpl-local"))
            assertEquals("Updated Tpl", (repo.snapshot.value.find("tpl-shared") as TaskTemplate).name)
            assertEquals("Backup Tpl", (repo.snapshot.value.find("tpl-new") as TaskTemplate).name)
            assertNull(repo.snapshot.value.find("tpl-tombstone"))

            // Merging the same backup a second time produces an empty ChangeSet
            val secondMerge =
                buildBackupMergeChangeSet(
                    current = repo.snapshot.value,
                    incoming = incoming,
                    description = "Merge again",
                    now = 10_000L,
                )
            assertTrue(secondMerge.isEmpty)

            // Undoing restores exact prior snapshot
            assertTrue(repo.undo(cs.id))
            assertNotNull(repo.snapshot.value.find("fs-local"))
            assertEquals(20, (repo.snapshot.value.find("fs-shared") as FocusSession).focusedMinutes)
            assertNull(repo.snapshot.value.find("fs-new"))
            assertNotNull(repo.snapshot.value.find("tpl-local"))
            assertEquals("Old Tpl", (repo.snapshot.value.find("tpl-shared") as TaskTemplate).name)
            assertNull(repo.snapshot.value.find("tpl-new"))
        }

    @Test
    fun `parseBackupArchiveStream differentiates too-large invalid-json and io errors`() {
        val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()

        val tooLargeErr =
            runCatching {
                parseBackupArchiveStream(ByteArrayInputStream(ByteArray(128) { 'a'.code.toByte() }), maxBytes = 64)
            }.exceptionOrNull()
        assertTrue(tooLargeErr is BackupLoadException.TooLarge)
        assertEquals(app.getString(R.string.restore_failed_too_large, "16 MB"), backupLoadErrorMessage(app, tooLargeErr!!))

        val invalidJsonErr =
            runCatching {
                parseBackupArchiveStream(ByteArrayInputStream("not valid json".toByteArray()), maxBytes = 1024)
            }.exceptionOrNull()
        assertTrue(invalidJsonErr is BackupLoadException.InvalidFormat)
        assertEquals(app.getString(R.string.restore_failed_invalid_json), backupLoadErrorMessage(app, invalidJsonErr!!))

        val ioStream =
            object : InputStream() {
                override fun read(): Int = throw IOException("stream broken")
            }
        val ioErr = runCatching { parseBackupArchiveStream(ioStream, maxBytes = 1024) }.exceptionOrNull()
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

        val futureJson = """{"app":"goke","version":2,"exportedAt":1,"snapshot":{}}"""
        val futureState =
            classifyTextImport(
                name = "future-backup.json",
                text = futureJson,
                unsupportedMessage = "unsupported",
                unsupportedVersionMessage = { v -> "update-for-v$v" },
            )
        assertTrue(futureState is ImportState.Failed)
        assertEquals("update-for-v2", (futureState as ImportState.Failed).message)
    }

    @Test
    fun `parseBackupArchiveStream maps version 2 backup to UnsupportedVersion with update prompt`() {
        val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val futureJson = """{"app":"goke","version":2,"exportedAt":1766486400000,"snapshot":{"semesters":[],"courses":[],"exceptions":[],"events":[],"tasks":[],"lists":[]}}"""

        val err =
            runCatching {
                parseBackupArchiveStream(ByteArrayInputStream(futureJson.toByteArray(Charsets.UTF_8)), maxBytes = 4096)
            }.exceptionOrNull()

        assertTrue(err is BackupLoadException.UnsupportedVersion)
        assertEquals(2, (err as BackupLoadException.UnsupportedVersion).version)
        assertEquals(
            app.getString(R.string.restore_failed_unsupported_version, 2),
            backupLoadErrorMessage(app, err),
        )
    }

    @Test
    fun `MintDb replaceAll rolls back records atomically on write failure`() {
        val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val db = MintDb(app, "atomic-replace-test-${System.nanoTime()}.db")
        try {
            val existingTask = Task("keep-1", "Existing local task", updatedAt = 100L)
            db.write(upserts = listOf(existingTask), deletes = emptyList())

            db.writableDatabase.execSQL(
                "CREATE TRIGGER fail_bad_record BEFORE INSERT ON records WHEN NEW.id = 'poison-id' BEGIN SELECT RAISE(ABORT, 'injected write failure'); END",
            )

            val replacement =
                listOf(
                    Task("ok-before-fail", "Should roll back", updatedAt = 200L),
                    Task("poison-id", "Triggers failure", updatedAt = 200L),
                )
            val result = runCatching { db.replaceAll(replacement) }
            assertTrue(result.isFailure)

            val recordsAfterFailure = db.loadRecords()
            assertEquals(listOf("keep-1"), recordsAfterFailure.map { it.id })
        } finally {
            db.close()
        }
    }

    @Test
    fun `Repository replaceAll preserves in-memory snapshot and lastUndoable when SQLite replace fails`() =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            val db = MintDb(app, "repo-atomic-replace-test-${System.nanoTime()}.db")
            try {
                val repo = Repository(db)
                repo.load()

                val initialTask = Task("stay-1", "Must stay intact")
                repo.commit(
                    ChangeSet(
                        id = "op-keep",
                        description = "Add initial task",
                        source = Source.MANUAL,
                        createdAt = 100L,
                        changes = listOf(Change.Add(initialTask)),
                    ),
                )
                assertEquals("op-keep", repo.lastUndoable?.id)
                val expectedRecordIds = db.loadRecords().map { it.id }.toSet()
                assertTrue("stay-1" in expectedRecordIds)

                db.writableDatabase.execSQL(
                    "CREATE TRIGGER fail_repo_replace BEFORE INSERT ON records WHEN NEW.id = 'fail-id' BEGIN SELECT RAISE(ABORT, 'disk error'); END",
                )

                val failingSnapshot =
                    Snapshot(
                        tasks =
                            listOf(
                                Task("first-ok", "First"),
                                Task("fail-id", "Fails"),
                            ),
                    )
                val res = runCatching { repo.replaceAll(failingSnapshot) }
                assertTrue(res.isFailure)

                assertNotNull(repo.snapshot.value.find("stay-1"))
                assertNull(repo.snapshot.value.find("first-ok"))
                assertEquals("op-keep", repo.lastUndoable?.id)
                assertEquals(expectedRecordIds, db.loadRecords().map { it.id }.toSet())
            } finally {
                db.close()
            }
        }

    @Test
    fun `iOS Event important flag survives Repository replaceAll SQLite persistence and ExportBundle re-export`() =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            val db = MintDb(app, "event-important-parity-${System.nanoTime()}.db")
            try {
                val iosJson =
                    """
                    {
                      "app": "goke-ios",
                      "version": 1,
                      "exportedAt": 1766486400000,
                      "snapshot": {
                        "semesters": [],
                        "courses": [],
                        "exceptions": [],
                        "events": [
                          {
                            "id": "ev-imp-1",
                            "title": "Important keynote",
                            "start": "2026-09-01T09:00",
                            "end": "2026-09-01T10:30",
                            "important": true,
                            "updatedAt": 1766486400000
                          }
                        ],
                        "tasks": [],
                        "lists": []
                      }
                    }
                    """.trimIndent()
                val decoded = ExportBundle.fromJson(iosJson)
                val repo = Repository(db)
                repo.load()
                repo.replaceAll(decoded.snapshot)

                // Reload from SQLite in a fresh Repository instance to confirm persistence
                val reloadedRepo = Repository(db)
                reloadedRepo.load()
                val persistedEvent = reloadedRepo.snapshot.value.find("ev-imp-1") as? Event
                assertNotNull(persistedEvent)
                assertTrue(persistedEvent!!.important)

                val reExportedJson = ExportBundle(exportedAt = 1_766_486_500_000L, snapshot = reloadedRepo.snapshot.value).toJson()
                val reDecoded = ExportBundle.fromJson(reExportedJson)
                val roundTrippedEvent = reDecoded.snapshot.events.single()
                assertEquals("ev-imp-1", roundTrippedEvent.id)
                assertTrue(roundTrippedEvent.important)
            } finally {
                db.close()
            }
        }

    @Test
    fun `backup filename timestamps format deterministically and follow runtime default timezone`() {
        val dir = Files.createTempDirectory("goke-backup-stamp-test").toFile()
        val previousTz = TimeZone.getDefault()
        try {
            val fixedEpochMs = Instant.parse("2026-03-15T08:09:05.123Z").toEpochMilli()
            val snap = Snapshot(tasks = listOf(Task("t-stamp", "Stamp test")))

            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            assertEquals("20260315-0809", AutoBackup.formatAutoBackupStamp(fixedEpochMs))
            val utcManual = AutoBackup.saveManualBackupToDir(dir, snap, keep = 5, now = fixedEpochMs).getOrThrow()
            assertEquals("goke-manual-20260315-080905.json", utcManual.name)
            val utcPreRestore = AutoBackup.savePreRestoreSnapshotToDir(dir, snap, keep = 5, now = fixedEpochMs).getOrThrow()
            assertEquals("pre-restore-20260315-080905.json", utcPreRestore.name)

            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
            assertEquals("20260315-1609", AutoBackup.formatAutoBackupStamp(fixedEpochMs))
            val shanghaiManual = AutoBackup.saveManualBackupToDir(dir, snap, keep = 5, now = fixedEpochMs).getOrThrow()
            assertEquals("goke-manual-20260315-160905.json", shanghaiManual.name)
            val shanghaiPreRestore = AutoBackup.savePreRestoreSnapshotToDir(dir, snap, keep = 5, now = fixedEpochMs).getOrThrow()
            assertEquals("pre-restore-20260315-160905.json", shanghaiPreRestore.name)
        } finally {
            TimeZone.setDefault(previousTz)
            dir.deleteRecursively()
        }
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
    fun `parseBackupArchiveStream maps BackupArchiveLimitException to TooLarge with localized limit messages`() {
        val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val bundle = ExportBundle(exportedAt = 1L, snapshot = Snapshot(tasks = listOf(Task("t1", "T"))))

        val tooManyEntries = ByteArrayOutputStream()
        ZipOutputStream(tooManyEntries).use { zos ->
            zos.putNextEntry(ZipEntry(BackupArchive.BACKUP_JSON_ENTRY))
            zos.write(bundle.toJson(pretty = false).encodeToByteArray())
            zos.closeEntry()
            repeat(BackupArchive.MAX_ENTRIES) { idx ->
                zos.putNextEntry(ZipEntry("f-$idx.txt"))
                zos.write("x".encodeToByteArray())
                zos.closeEntry()
            }
        }
        val entriesErr =
            runCatching {
                parseBackupArchiveStream(ByteArrayInputStream(tooManyEntries.toByteArray()))
            }.exceptionOrNull()
        assertTrue(entriesErr is BackupLoadException.TooLarge)
        val expectedEntriesLimit = app.getString(R.string.restore_limit_entries, BackupArchive.MAX_ENTRIES)
        assertEquals(
            app.getString(R.string.restore_failed_too_large, expectedEntriesLimit),
            backupLoadErrorMessage(app, entriesErr!!),
        )

        val zipBytes = writeBackupZipBytes(bundle)
        val jsonOverflowErr =
            runCatching {
                parseBackupArchiveStream(ByteArrayInputStream(zipBytes), maxBytes = 16)
            }.exceptionOrNull()
        assertTrue(jsonOverflowErr is BackupLoadException.TooLarge)
        assertEquals(
            app.getString(R.string.restore_failed_too_large, "16 MB"),
            backupLoadErrorMessage(app, jsonOverflowErr!!),
        )

        val zipTotalErr = BackupLoadException.TooLarge(isZip = true, limitKind = BackupArchiveLimitException.LimitKind.TOTAL_BYTES)
        assertEquals(
            app.getString(R.string.restore_failed_too_large, "200 MB"),
            backupLoadErrorMessage(app, zipTotalErr),
        )
    }

    @Test
    fun `loadImportStream routes ZIP backups above 10MB and keeps non-backup ZIP bounded at 10MB`() {
        val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val att = Attachment(name = "syllabus.pdf", mime = "application/pdf", file = "syllabus.pdf")
        val course =
            Course(
                id = "c-zip-1",
                semesterId = "sem1",
                name = "软件工程",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                attachments = listOf(att),
            )
        val bundle = ExportBundle(exportedAt = 123L, snapshot = Snapshot(courses = listOf(course)))
        val payload = "pdf-payload-data".encodeToByteArray()
        val zipBytes = writeBackupZipBytes(bundle) { name -> if (name == "syllabus.pdf") payload else null }

        // Even when maxImportBytes is smaller than zipBytes.size, ZIP backup is allowed up to maxBackupZipBytes
        val backupState =
            loadImportStream(
                ctx = app,
                raw = ByteArrayInputStream(zipBytes),
                name = "goke-backup.zip",
                maxImportBytes = 64,
                maxBackupJsonBytes = 64 * 1024,
                maxBackupZipBytes = 1024L * 1024L,
            )
        assertTrue(backupState is ImportState.Ready)
        val readyBackup = backupState as ImportState.Ready
        assertEquals(ImportState.Kind.BACKUP_ZIP, readyBackup.kind)
        assertEquals(
            "c-zip-1",
            readyBackup.backupBundle
                ?.snapshot
                ?.courses
                ?.single()
                ?.id,
        )
        assertEquals(setOf("syllabus.pdf"), readyBackup.attachmentNames)
        val stagedFile = readyBackup.stagedZipFile
        assertNotNull(stagedFile)
        assertTrue(stagedFile!!.isFile)
        var extractedPayload: ByteArray? = null
        val failedExtract =
            BackupArchive.extractAttachments(stagedFile, readyBackup.attachmentNames) { fileName, input ->
                if (fileName == "syllabus.pdf") {
                    extractedPayload = input.readBytes()
                    true
                } else {
                    false
                }
            }
        assertEquals(0, failedExtract)
        assertTrue(payload.contentEquals(extractedPayload))
        deleteStagedZipFile(stagedFile)

        // Non-backup ZIP (XLSX) within maxImportBytes routes to XLSX and deletes staged file
        val xlsxZip = ByteArrayOutputStream()
        ZipOutputStream(xlsxZip).use { zos ->
            zos.putNextEntry(ZipEntry("xl/workbook.xml"))
            zos.write("<workbook/>".encodeToByteArray())
            zos.closeEntry()
        }
        val xlsxBytes = xlsxZip.toByteArray()
        val xlsxState = loadImportStream(ctx = app, raw = ByteArrayInputStream(xlsxBytes), name = "timetable.xlsx")
        assertTrue(xlsxState is ImportState.Ready)
        val readyXlsx = xlsxState as ImportState.Ready
        assertEquals(ImportState.Kind.XLSX, readyXlsx.kind)
        assertNull(readyXlsx.stagedZipFile)
        assertTrue(backupStagingDir(app).listFiles().isNullOrEmpty())

        // Non-backup ZIP exceeding maxImportBytes fails with import_failed
        val oversizedXlsxState =
            loadImportStream(
                ctx = app,
                raw = ByteArrayInputStream(xlsxBytes),
                name = "big.xlsx",
                maxImportBytes = 16,
                maxBackupZipBytes = 1024L * 1024L,
            )
        assertTrue(oversizedXlsxState is ImportState.Failed)
        assertEquals(app.getString(R.string.import_failed), (oversizedXlsxState as ImportState.Failed).message)

        // ZIP exceeding maxBackupZipBytes fails with 200 MB localized message
        val oversizedZipState =
            loadImportStream(
                ctx = app,
                raw = ByteArrayInputStream(zipBytes),
                name = "huge-backup.zip",
                maxBackupZipBytes = 16L,
            )
        assertTrue(oversizedZipState is ImportState.Failed)
        assertEquals(
            app.getString(R.string.restore_failed_too_large, "200 MB"),
            (oversizedZipState as ImportState.Failed).message,
        )
    }

    @Test
    fun `executeBackupMerge skips attachment writes on noop merge and reports partial write failures`() =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            app.repo.load()
            val existingTask = Task("t-same", "Same task", attachments = listOf(Attachment("a.pdf", "application/pdf", "a.pdf")))
            app.repo.replaceAll(Snapshot(tasks = listOf(existingTask)))

            val actions = Actions(app, app.scope, Nav())
            val noopBundle = ExportBundle(exportedAt = 1L, snapshot = Snapshot(tasks = listOf(existingTask)))
            val noopZip =
                File(backupStagingDir(app), "noop-test.zip").apply {
                    writeBytes(writeBackupZipBytes(noopBundle) { "data".encodeToByteArray() })
                }
            var writesOnNoop = 0
            val noopPreview =
                RestorePreview(
                    fileName = "goke-backup.zip",
                    bundle = noopBundle,
                    stagedZipFile = noopZip,
                    attachmentNames = setOf("a.pdf"),
                )
            val noopRes =
                executeBackupMerge(
                    ctx = app,
                    app = app,
                    actions = actions,
                    preview = noopPreview,
                    mergeDescription = "Merge noop",
                    writeAttachmentStream = { _, _ ->
                        writesOnNoop++
                        true
                    },
                )
            assertTrue(noopRes.changeSet.isEmpty)
            assertEquals(0, writesOnNoop)
            assertEquals(0, noopRes.failedAttachments)
            assertFalse(noopZip.exists())
            assertFalse(Attachments.exists(app, "a.pdf"))

            // Non-empty merge with 1 succeeding and 1 failing attachment write reports failedAttachments = 1
            val newTask =
                Task(
                    "t-new",
                    "New task",
                    attachments =
                        listOf(
                            Attachment("ok.pdf", "application/pdf", "ok.pdf"),
                            Attachment("fail.pdf", "application/pdf", "fail.pdf"),
                        ),
                )
            val mergeBundle = ExportBundle(exportedAt = 2L, snapshot = Snapshot(tasks = listOf(newTask)))
            val mergeZip =
                File(backupStagingDir(app), "merge-test.zip").apply {
                    writeBytes(
                        writeBackupZipBytes(mergeBundle) { name -> name.encodeToByteArray() },
                    )
                }
            val mergePreview =
                RestorePreview(
                    fileName = "goke-backup.zip",
                    bundle = mergeBundle,
                    stagedZipFile = mergeZip,
                    attachmentNames = setOf("ok.pdf", "fail.pdf"),
                )
            val mergeRes =
                executeBackupMerge(
                    ctx = app,
                    app = app,
                    actions = actions,
                    preview = mergePreview,
                    mergeDescription = "Merge partial",
                    writeAttachmentStream = { name, input ->
                        input.readBytes()
                        name == "ok.pdf"
                    },
                )
            assertFalse(mergeRes.changeSet.isEmpty)
            assertEquals(1, mergeRes.failedAttachments)
            assertFalse(mergeZip.exists())
        }

    @Test
    fun `executeBackupReplace writes attachments prunes orphans and reports failed count`() =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
            app.repo.load()
            app.repo.replaceAll(Snapshot(tasks = listOf(Task("old-1", "Old"))))

            val newTask =
                Task(
                    "rep-1",
                    "Replaced",
                    attachments =
                        listOf(
                            Attachment("good.pdf", "application/pdf", "good.pdf"),
                            Attachment("bad.pdf", "application/pdf", "bad.pdf"),
                        ),
                )
            val replaceBundle = ExportBundle(exportedAt = 3L, snapshot = Snapshot(tasks = listOf(newTask)))
            val replaceZip =
                File(backupStagingDir(app), "replace-test.zip").apply {
                    writeBytes(
                        writeBackupZipBytes(replaceBundle) { name -> name.encodeToByteArray() },
                    )
                }
            val preview =
                RestorePreview(
                    fileName = "goke-backup.zip",
                    bundle = replaceBundle,
                    stagedZipFile = replaceZip,
                    attachmentNames = setOf("good.pdf", "bad.pdf"),
                )
            var pruned = false
            val res =
                executeBackupReplace(
                    ctx = app,
                    app = app,
                    preview = preview,
                    skipPreSnapshot = true,
                    writeAttachmentStream = { name, input ->
                        input.readBytes()
                        name == "good.pdf"
                    },
                    pruneOrphans = {
                        pruned = true
                        0
                    },
                )
            assertEquals(1, res.failedAttachments)
            assertTrue(pruned)
            assertFalse(replaceZip.exists())
            assertNotNull(
                app.repo.snapshot.value
                    .find("rep-1"),
            )
            assertNull(
                app.repo.snapshot.value
                    .find("old-1"),
            )
        }

    @Test
    fun `Sharing exportBackupBundle streams ZIP to disk and sweeps stale staged backups`() {
        val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val att = Attachment(name = "lab.pdf", mime = "application/pdf", file = "share-stream-lab.pdf")
        val payload = "streamed-export-content".encodeToByteArray()
        assertTrue(Attachments.writeBytes(app, att.file, payload))
        val snap = Snapshot(tasks = listOf(Task("t-exp", "Export me", attachments = listOf(att))))
        try {
            val (zipFile, mime) = Sharing.exportBackupBundle(app, snap)
            assertEquals(Sharing.MIME_ZIP, mime)
            assertEquals("goke-backup.zip", zipFile.name)
            assertTrue(zipFile.isFile)
            assertNotNull(BackupArchive.inspectZipOrNull(zipFile))

            val stale = File(backupStagingDir(app), "stale-old.zip").apply { writeText("old") }
            assertTrue(stale.exists())

            val parsed =
                zipFile.inputStream().use {
                    parseBackupArchiveStream(it, stagingDir = backupStagingDir(app))
                }
            assertFalse(stale.exists())
            assertEquals(setOf(att.file), parsed.attachmentNames)
            assertNotNull(parsed.stagedZipFile)
            deleteStagedZipFile(parsed.stagedZipFile)
        } finally {
            Attachments.delete(app, att)
        }
    }

    @Test
    fun `Sharing exportBackupBundle stores precompressed media as STORED and loadImportStream rejects entry overflow`() {
        val app = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val photo = Attachment(name = "board.jpg", mime = "image/jpeg", file = "share-board.jpg")
        val note = Attachment(name = "note.txt", mime = "text/plain", file = "share-note.txt")
        val photoBytes = "fake-jpeg-bytes-".repeat(16).encodeToByteArray()
        val noteBytes = "plain-text-note-".repeat(16).encodeToByteArray()
        assertTrue(Attachments.writeBytes(app, photo.file, photoBytes))
        assertTrue(Attachments.writeBytes(app, note.file, noteBytes))
        val snap = Snapshot(tasks = listOf(Task("t-stored", "Stored test", attachments = listOf(photo, note))))
        try {
            val (zipFile, mime) = Sharing.exportBackupBundle(app, snap)
            assertEquals(Sharing.MIME_ZIP, mime)
            ZipFile(zipFile).use { zip ->
                assertEquals(ZipEntry.DEFLATED, zip.getEntry(BackupArchive.BACKUP_JSON_ENTRY).method)
                val photoEntry = zip.getEntry("${BackupArchive.ATTACHMENTS_PREFIX}${photo.file}")
                assertNotNull(photoEntry)
                assertEquals(ZipEntry.STORED, photoEntry.method)
                assertEquals(photoBytes.size.toLong(), photoEntry.size)
                assertEquals(photoBytes.size.toLong(), photoEntry.compressedSize)
                assertEquals(CRC32().apply { update(photoBytes) }.value, photoEntry.crc)

                val noteEntry = zip.getEntry("${BackupArchive.ATTACHMENTS_PREFIX}${note.file}")
                assertNotNull(noteEntry)
                assertEquals(ZipEntry.DEFLATED, noteEntry.method)
            }

            // loadImportStream rejects backup ZIP exceeding MAX_ENTRIES with localized message in one pass
            val bundle = ExportBundle(exportedAt = 1L, snapshot = Snapshot(tasks = listOf(Task("t-over", "Over"))))
            val tooManyEntries = ByteArrayOutputStream()
            ZipOutputStream(tooManyEntries).use { zos ->
                zos.putNextEntry(ZipEntry(BackupArchive.BACKUP_JSON_ENTRY))
                zos.write(bundle.toJson(pretty = false).encodeToByteArray())
                zos.closeEntry()
                repeat(BackupArchive.MAX_ENTRIES) { idx ->
                    zos.putNextEntry(ZipEntry("extra-$idx.txt"))
                    zos.write("x".encodeToByteArray())
                    zos.closeEntry()
                }
            }
            val failed =
                loadImportStream(
                    ctx = app,
                    raw = ByteArrayInputStream(tooManyEntries.toByteArray()),
                    name = "too-many.zip",
                )
            assertTrue(failed is ImportState.Failed)
            val expectedEntriesLimit = app.getString(R.string.restore_limit_entries, BackupArchive.MAX_ENTRIES)
            assertEquals(
                app.getString(R.string.restore_failed_too_large, expectedEntriesLimit),
                (failed as ImportState.Failed).message,
            )
            assertTrue(backupStagingDir(app).listFiles().isNullOrEmpty())
        } finally {
            Attachments.delete(app, photo)
            Attachments.delete(app, note)
        }
    }
}
