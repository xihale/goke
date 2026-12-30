package app.goke.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.export.BackupArchive
import app.goke.core.export.ExportBundle
import app.goke.core.model.Attachment
import app.goke.core.model.Course
import app.goke.core.model.FocusSession
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskTemplate
import app.goke.data.Attachments
import app.goke.data.AutoBackup
import app.goke.data.Settings
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class DataScreenRestoreTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @After
    fun cleanUpBackupDir() {
        AutoBackup.backupDir(ctx)?.deleteRecursively()
    }

    @Test
    fun `DataScreen lists local backups shows live-count restore preview and merges undoably`() {
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot(tasks = listOf(Task("local-1", "Existing local task"))))
        }

        val dir = AutoBackup.backupDir(ctx)!!.apply { mkdirs() }
        val sem = Semester("sem-1", "Fall", LocalDate.of(2026, 8, 31), updatedAt = 1L)
        val liveCourse = Course("c-1", sem.id, "Algorithms", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1))
        val deletedCourse = Course("c-del", sem.id, "Dropped", dayOfWeek = 2, startPeriod = 1, endPeriod = 2, weeks = setOf(1), deletedAt = 100L)
        val liveTask = Task("ios-t-1", "Starred from iOS", important = true)
        val deletedTask = Task("t-del", "Deleted task", deletedAt = 200L)
        val bundle =
            ExportBundle(
                app = "goke-ios",
                version = 1,
                exportedAt = 1_766_486_400_000L,
                snapshot =
                    Snapshot(
                        semesters = listOf(sem),
                        courses = listOf(liveCourse, deletedCourse),
                        tasks = listOf(liveTask, deletedTask),
                    ),
            )
        val backupFile = File(dir, "goke-20261223-0800.json")
        backupFile.writeText(bundle.toJson(), Charsets.UTF_8)

        rule.setContent {
            val scope = rememberCoroutineScope()
            val nav = Nav()
            val actions = Actions(app, scope, nav)
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(settings = Settings()) {
                    DataScreen(onBack = {})
                }
            }
        }

        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("goke-20261223-0800.json").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("goke-20261223-0800.json").performClick()

        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(ctx.getString(R.string.restore_preview_title)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("goke-ios · v1").assertIsDisplayed()
        // Click Merge
        rule.onNodeWithText(ctx.getString(R.string.restore_merge_action)).performClick()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .find("ios-t-1") != null
        }
        // Existing local task preserved, starred iOS task merged with important=true, tombstones excluded
        assertNotNull(
            app.repo.snapshot.value
                .find("local-1"),
        )
        val mergedTask =
            app.repo.snapshot.value
                .find("ios-t-1") as Task
        assertTrue(mergedTask.isImportant)
        assertEquals(
            null,
            app.repo.snapshot.value
                .find("c-del"),
        )
        assertEquals(
            null,
            app.repo.snapshot.value
                .find("t-del"),
        )
    }

    @Test
    fun `DataScreen replace saves pre-restore snapshot before clearing and refreshes local backup list`() {
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot(tasks = listOf(Task("before-replace", "Before replace"))))
        }

        val dir = AutoBackup.backupDir(ctx)!!.apply { mkdirs() }
        val backupFile = File(dir, "goke-20261222-0800.json")
        backupFile.writeText(
            ExportBundle(
                app = "goke",
                version = 1,
                exportedAt = 1_766_400_000_000L,
                snapshot = Snapshot(tasks = listOf(Task("after-replace", "After replace"))),
            ).toJson(),
            Charsets.UTF_8,
        )

        rule.setContent {
            val scope = rememberCoroutineScope()
            val nav = Nav()
            val actions = Actions(app, scope, nav)
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(settings = Settings()) {
                    DataScreen(onBack = {})
                }
            }
        }

        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("goke-20261222-0800.json").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("goke-20261222-0800.json").performClick()

        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(ctx.getString(R.string.restore_action)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(ctx.getString(R.string.restore_action)).performClick()

        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(ctx.getString(R.string.restore_confirm_title)).fetchSemanticsNodes().isNotEmpty()
        }
        // Confirm replace in ConfirmDialog
        rule.onAllNodesWithText(ctx.getString(R.string.restore_action))[1].performClick()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .find("after-replace") != null &&
                AutoBackup.listBackups(ctx).any { it.kind == AutoBackup.BackupKind.PRE_RESTORE }
        }
        assertEquals(
            null,
            app.repo.snapshot.value
                .find("before-replace"),
        )
        val preRestoreEntry = AutoBackup.listBackups(ctx).first { it.kind == AutoBackup.BackupKind.PRE_RESTORE }
        val savedBefore = ExportBundle.fromJson(preRestoreEntry.file.readText(Charsets.UTF_8))
        assertNotNull(savedBefore.snapshot.find("before-replace"))
    }

    @Test
    fun `DataScreen Backup Now writes a local manual backup and refreshes the list`() {
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot(tasks = listOf(Task("manual-1", "Snapshot task"))))
        }

        rule.setContent {
            val scope = rememberCoroutineScope()
            val nav = Nav()
            val actions = Actions(app, scope, nav)
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(settings = Settings()) {
                    DataScreen(onBack = {})
                }
            }
        }

        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(ctx.getString(R.string.backup_now)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(ctx.getString(R.string.backup_now)).performClick()

        rule.waitUntil(5_000) {
            AutoBackup.listBackups(ctx).any { it.kind == AutoBackup.BackupKind.MANUAL }
        }
        val entry = AutoBackup.listBackups(ctx).first { it.kind == AutoBackup.BackupKind.MANUAL }
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(entry.name).fetchSemanticsNodes().isNotEmpty()
        }
        val decoded = ExportBundle.fromJson(entry.file.readText(Charsets.UTF_8))
        assertNotNull(decoded.snapshot.find("manual-1"))
    }

    @Test
    fun `ImportScreen opens RestorePreviewSheet for JSON backup and supports replace with pre-restore snapshot`() {
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot(tasks = listOf(Task("existing-1", "Before import replace"))))
        }

        val tempBackup = File(ctx.cacheDir, "goke-import-test.json")
        tempBackup.writeText(
            ExportBundle(
                app = "goke-ios",
                version = 1,
                exportedAt = 1_766_486_400_000L,
                snapshot = Snapshot(tasks = listOf(Task("imported-json-1", "Restored via ImportScreen"))),
            ).toJson(),
            Charsets.UTF_8,
        )

        var backedOut = false
        try {
            rule.setContent {
                val scope = rememberCoroutineScope()
                val nav = Nav()
                val actions = Actions(app, scope, nav)
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalActions provides actions,
                ) {
                    GokeTheme(settings = Settings()) {
                        ImportScreen(
                            uri = Uri.fromFile(tempBackup).toString(),
                            onBack = { backedOut = true },
                        )
                    }
                }
            }

            rule.waitUntil(5_000) {
                rule.onAllNodesWithText(ctx.getString(R.string.restore_preview_title)).fetchSemanticsNodes().size >= 2
            }
            rule.onNodeWithText("goke-ios · v1").assertIsDisplayed()
            rule.onNodeWithText(ctx.getString(R.string.restore_action)).performClick()

            rule.waitUntil(5_000) {
                rule.onAllNodesWithText(ctx.getString(R.string.restore_confirm_title)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onAllNodesWithText(ctx.getString(R.string.restore_action))[1].performClick()

            rule.waitUntil(5_000) {
                app.repo.snapshot.value
                    .find("imported-json-1") != null &&
                    AutoBackup.listBackups(ctx).any { it.kind == AutoBackup.BackupKind.PRE_RESTORE } &&
                    backedOut
            }
            assertEquals(
                null,
                app.repo.snapshot.value
                    .find("existing-1"),
            )
            val preRestore = AutoBackup.listBackups(ctx).first { it.kind == AutoBackup.BackupKind.PRE_RESTORE }
            assertNotNull(ExportBundle.fromJson(preRestore.file.readText(Charsets.UTF_8)).snapshot.find("existing-1"))
        } finally {
            tempBackup.delete()
        }
    }

    @Test
    fun `Canceling RestorePreviewSheet on ZIP backup extracts zero attachments and deletes staged file`() {
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot())
        }

        val att = Attachment(name = "cancel-me.pdf", mime = "application/pdf", file = "cancel-me.pdf")
        val bundle =
            ExportBundle(
                app = "goke",
                version = 1,
                exportedAt = 1_766_486_400_000L,
                snapshot = Snapshot(tasks = listOf(Task("t-cancel", "Cancel test", attachments = listOf(att)))),
            )
        val stagedZip = File(backupStagingDir(ctx), "cancel-preview-test.zip")
        stagedZip.outputStream().use { out ->
            BackupArchive.writeZip(
                bundle = bundle,
                output = out,
                openAttachment = { ByteArrayInputStream("cancel-bytes".encodeToByteArray()) },
            )
        }
        var dismissed = false

        try {
            rule.setContent {
                GokeTheme(settings = Settings()) {
                    RestorePreviewSheet(
                        preview =
                            RestorePreview(
                                fileName = "goke-backup.zip",
                                bundle = bundle,
                                stagedZipFile = stagedZip,
                                attachmentNames = setOf(att.file),
                            ),
                        busy = false,
                        onDismiss = {
                            deleteStagedZipFile(stagedZip)
                            dismissed = true
                        },
                        onMerge = {},
                        onRequestReplace = {},
                    )
                }
            }

            rule.waitUntil(5_000) {
                rule.onAllNodesWithText(ctx.getString(R.string.restore_preview_attachments)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText(ctx.getString(R.string.cancel)).performClick()
            rule.waitUntil(5_000) { dismissed }

            assertFalse(stagedZip.exists())
            assertFalse(Attachments.exists(ctx, att.file))
        } finally {
            stagedZip.delete()
            Attachments.delete(ctx, att)
        }
    }

    @Test
    fun `RestorePreviewSheet displays live counts for focus sessions and task templates`() {
        val bundle =
            ExportBundle(
                app = "goke",
                version = 1,
                exportedAt = 1_766_486_400_000L,
                snapshot =
                    Snapshot(
                        tasks = listOf(Task("t-1", "Task 1")),
                        focusSessions =
                            listOf(
                                FocusSession("fs-1", taskId = "t-1", startedAt = 1_000L, endedAt = 2_500L, focusedMinutes = 25),
                                FocusSession("fs-2", taskId = "t-1", startedAt = 3_000L, endedAt = 4_500L, focusedMinutes = 25),
                                FocusSession("fs-3", taskId = "t-1", startedAt = 5_000L, endedAt = 6_500L, focusedMinutes = 25),
                                FocusSession("fs-del", taskId = "t-1", startedAt = 7_000L, endedAt = 8_500L, focusedMinutes = 25, deletedAt = 9_999L),
                            ),
                        taskTemplates =
                            listOf(
                                TaskTemplate("tpl-1", name = "Template 1", title = "Title 1"),
                                TaskTemplate("tpl-2", name = "Template 2", title = "Title 2"),
                                TaskTemplate("tpl-del", name = "Deleted Template", title = "Deleted", deletedAt = 9_999L),
                            ),
                    ),
            )

        rule.setContent {
            GokeTheme(settings = Settings()) {
                RestorePreviewSheet(
                    preview =
                        RestorePreview(
                            fileName = "goke-focus-tpl.json",
                            bundle = bundle,
                            stagedZipFile = null,
                            attachmentNames = emptySet(),
                        ),
                    busy = false,
                    onDismiss = {},
                    onMerge = {},
                    onRequestReplace = {},
                )
            }
        }

        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(ctx.getString(R.string.restore_preview_focus_sessions)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(ctx.getString(R.string.restore_preview_focus_sessions)).assertIsDisplayed()
        rule.onNodeWithText("3").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.restore_preview_task_templates)).assertIsDisplayed()
        rule.onNodeWithText("2").assertIsDisplayed()
    }
}
