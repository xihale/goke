package app.goke.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.export.BackupArchive
import app.goke.core.export.ExportBundle
import app.goke.core.importer.CourseCsvImporter
import app.goke.core.model.Attachment
import app.goke.core.model.Course
import app.goke.core.model.Snapshot
import app.goke.data.Attachments
import app.goke.data.Settings
import app.goke.jxfw.JxfwException
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class ImportScreenCsvHtmlTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @Test
    fun `classifyTextImport routes course CSV separately from shift CSV and HTML separately from ICS`() {
        val courseCsvState = classifyTextImport("courses.csv", CourseCsvImporter.templateCsv(), "unsupported")
        assertTrue(courseCsvState is ImportState.Ready)
        assertEquals(ImportState.Kind.COURSE_CSV, (courseCsvState as ImportState.Ready).kind)

        val shiftCsv =
            """
            节次,9/2 周一,9/3 周二,9/4 周三
            1-2节,张三,李四,张三
            3-4节,李四,张三,王五
            """.trimIndent()
        val shiftState = classifyTextImport("shifts.csv", shiftCsv, "unsupported")
        assertTrue(shiftState is ImportState.Ready)
        assertEquals(ImportState.Kind.SHIFT_CSV, (shiftState as ImportState.Ready).kind)

        val html = "<!DOCTYPE html><html><body><table><tr><td>星期一</td></tr></table></body></html>"
        val htmlState = classifyTextImport("timetable.html", html, "unsupported")
        assertTrue(htmlState is ImportState.Ready)
        assertEquals(ImportState.Kind.EAS_HTML, (htmlState as ImportState.Ready).kind)
    }

    @Test
    fun `ImportScreen displays 3-card Import Hub with CSV template and HTML recovery guidance`() {
        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = Actions(app, app.scope, nav)

        rule.setContent {
            GokeTheme(Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalActions provides actions,
                ) {
                    ImportScreen(uri = null, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_file)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.import_pick)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.share_import_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.import_csv_template_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.import_csv_template_download)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.import_html_recovery_title)).assertIsDisplayed()

        // Capture screenshot for visual verification
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val out = File("/tmp/android_import_screen.png")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(out.exists() && out.length() > 0L)
    }

    @Test
    fun `JxfwErrorGuidance shows one-tap offline import fallback on portal parse failure`() {
        var openedOfflineImport = 0
        rule.setContent {
            CompositionLocalProvider(LocalApp provides app) {
                GokeTheme(Settings()) {
                    JxfwErrorGuidance(
                        kind = JxfwException.Kind.PROTOCOL,
                        raw = "课表数据为空或页面已改版",
                        onRetry = {},
                        onOfflineImport = { openedOfflineImport++ },
                    )
                }
            }
        }
        rule.waitForIdle()

        val fallback = rule.onNodeWithText(ctx.getString(R.string.jxfw_offline_import_fallback))
        fallback.assertIsDisplayed()
        fallback.performClick()
        assertEquals(1, openedOfflineImport)
    }

    @Test
    fun `ImportScreen opens RestorePreviewSheet for ZIP backup shows attachment count and restores attachments`() {
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot())
        }

        val att = Attachment(name = "lecture1.pdf", mime = "application/pdf", file = "zip-test-lecture1.pdf")
        val payload = "zip-backup-attachment-bytes".encodeToByteArray()
        val course =
            Course(
                id = "c-zip-ui",
                semesterId = "sem-zip",
                name = "编译原理",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                attachments = listOf(att),
            )
        val bundle =
            ExportBundle(
                app = "goke",
                version = 1,
                exportedAt = 1_766_486_400_000L,
                snapshot = Snapshot(courses = listOf(course)),
            )
        val zipFile = File(ctx.cacheDir, "goke-backup.zip")
        zipFile.outputStream().use { out ->
            BackupArchive.writeZip(
                bundle = bundle,
                output = out,
                openAttachment = { name -> if (name == att.file) ByteArrayInputStream(payload) else null },
            )
        }
        var backedOut = false

        try {
            rule.setContent {
                val scope = rememberCoroutineScope()
                val nav = Nav(initialTab = Tab.TIMETABLE)
                val actions = Actions(app, scope, nav)
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        LocalActions provides actions,
                    ) {
                        ImportScreen(
                            uri = Uri.fromFile(zipFile).toString(),
                            onBack = { backedOut = true },
                        )
                    }
                }
            }

            rule.waitUntil(5_000) {
                rule.onAllNodesWithText(ctx.getString(R.string.restore_preview_attachments)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText(ctx.getString(R.string.restore_preview_attachments)).assertIsDisplayed()

            // Capture screenshot of RestorePreviewSheet with attachment count
            val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
            val out = File("/tmp/android_restore_preview_zip.png")
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue(out.exists() && out.length() > 0L)

            // Merge the ZIP backup and verify both record and attachment file are restored
            rule.onNodeWithText(ctx.getString(R.string.restore_merge_action)).performClick()
            rule.waitUntil(5_000) {
                app.repo.snapshot.value
                    .find("c-zip-ui") != null && backedOut
            }
            assertTrue(Attachments.exists(ctx, att.file))
            assertArrayEquals(payload, Attachments.readBytes(ctx, att.file))
        } finally {
            zipFile.delete()
            Attachments.delete(ctx, att)
        }
    }
}
