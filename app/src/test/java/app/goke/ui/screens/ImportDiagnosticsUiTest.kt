package app.goke.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.export.SharedCourse
import app.goke.core.export.SharedCourseException
import app.goke.core.export.SharedSemester
import app.goke.core.export.SharedTimetablePayload
import app.goke.data.Settings
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class ImportDiagnosticsUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val app: GokeApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun loadImportUriHandlesNullStreamAndRuntimeExceptionsSafely() {
        val dummyUri = Uri.parse("content://app.goke.test/missing.xlsx")

        val (nullName, nullState) =
            loadImportUri(
                ctx = ctx,
                uri = dummyUri,
                openStream = { null },
                nameResolver = { "missing.xlsx" },
            )
        assertEquals("missing.xlsx", nullName)
        assertTrue(nullState is ImportState.Failed)
        val nullMsg = (nullState as ImportState.Failed).message
        assertEquals(ctx.getString(R.string.import_failed), nullMsg)

        val (_, secState) =
            loadImportUri(
                ctx = ctx,
                uri = dummyUri,
                openStream = { throw SecurityException("Permission denied: reading provider") },
                nameResolver = { "denied.xlsx" },
            )
        assertTrue(secState is ImportState.Failed)
        val secMsg = (secState as ImportState.Failed).message
        assertEquals(ctx.getString(R.string.error_banner_permission), secMsg)
        assertFalse(secMsg.contains("SecurityException"))

        val (_, blankErrState) =
            loadImportUri(
                ctx = ctx,
                uri = dummyUri,
                openStream = { throw IllegalStateException() },
                nameResolver = { "broken.xlsx" },
            )
        assertTrue(blankErrState is ImportState.Failed)
        val blankErrMsg = (blankErrState as ImportState.Failed).message
        assertEquals(ctx.getString(R.string.import_failed), blankErrMsg)
        assertTrue(blankErrMsg.isNotBlank())
    }

    @Test
    fun importWarningsListShowsTotalCountAndTogglesExpandCollapseBeyondFive() {
        val warnings = (1..8).map { idx -> "已跳过第 $idx 门异常课程" }

        rule.setContent {
            GokeTheme(Settings()) {
                Column(Modifier.padding(16.dp)) {
                    ImportWarningsList(skipped = emptyList(), warnings = warnings)
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.import_warnings_header, 8)).assertIsDisplayed()
        rule.onNodeWithText("· 已跳过第 1 门异常课程").assertIsDisplayed()
        rule.onNodeWithText("· 已跳过第 5 门异常课程").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("· 已跳过第 6 门异常课程").fetchSemanticsNodes().isEmpty())

        val expandLabel = ctx.getString(R.string.import_warnings_expand, 3)
        rule.onNodeWithText(expandLabel).assertIsDisplayed()

        val collapsedBmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File("/tmp/import_warnings_collapsed.png").outputStream().use { collapsedBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        rule.onNodeWithText(expandLabel).performClick()
        rule.waitForIdle()

        rule.onNodeWithText("· 已跳过第 6 门异常课程").assertIsDisplayed()
        rule.onNodeWithText("· 已跳过第 8 门异常课程").assertIsDisplayed()
        val collapseLabel = ctx.getString(R.string.import_warnings_collapse)
        rule.onNodeWithText(collapseLabel).assertIsDisplayed()

        val expandedBmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File("/tmp/import_warnings_expanded.png").outputStream().use { expandedBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        rule.onNodeWithText(collapseLabel).performClick()
        rule.waitForIdle()

        assertTrue(rule.onAllNodesWithText("· 已跳过第 6 门异常课程").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText(expandLabel).assertIsDisplayed()
    }

    @Test
    fun importScreenRendersLocalizedXlsxErrorBannerWithoutRawTokens() {
        val badXlsxBytes =
            ByteArrayOutputStream()
                .apply {
                    ZipOutputStream(this).use { zos ->
                        zos.putNextEntry(ZipEntry("xl/workbook.xml"))
                        zos.write("<workbook><broken".toByteArray(Charsets.UTF_8))
                        zos.closeEntry()
                    }
                }.toByteArray()
        val badFile = File(ctx.cacheDir, "broken-timetable.xlsx").apply { writeBytes(badXlsxBytes) }

        try {
            val nav = Nav(initialTab = Tab.TIMETABLE)
            val actions = Actions(app, app.scope, nav)
            rule.setContent {
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        LocalActions provides actions,
                    ) {
                        ImportScreen(uri = Uri.fromFile(badFile).toString(), onBack = {})
                    }
                }
            }

            val expectedError = ctx.getString(R.string.import_err_bad_xlsx)
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText(expectedError).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText(expectedError).assertIsDisplayed()
            assertTrue(rule.onAllNodesWithText("bad_xlsx", substring = true).fetchSemanticsNodes().isEmpty())
            assertTrue(rule.onAllNodesWithText("not_xlsx", substring = true).fetchSemanticsNodes().isEmpty())
            assertTrue(rule.onAllNodesWithText("xlsx_too_large", substring = true).fetchSemanticsNodes().isEmpty())

            val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
            File("/tmp/import_xlsx_error_banner.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            badFile.delete()
        }
    }

    @Test
    fun importScreenSharedJsonFailureReusesExpandableImportWarningsList() {
        val payload =
            SharedTimetablePayload(
                schema = SharedTimetablePayload.SCHEMA_V1,
                name = "异常课表",
                updatedAt = 1_700_000_000_000L,
                semester = SharedSemester("2026秋", "2026-09-07", 20, emptyList()),
                courses =
                    (1..6).map { idx ->
                        SharedCourse(
                            name = "空周次课程$idx",
                            teacher = "",
                            room = "",
                            dayOfWeek = 1,
                            startPeriod = 1,
                            endPeriod = 2,
                            weeks = emptyList(),
                            colorIndex = 0,
                            kind = "NORMAL",
                            note = "",
                        )
                    },
                exceptions = listOf(SharedCourseException(courseIndex = 99, week = 1, type = "CANCEL")),
            )
        val jsonFile = File(ctx.cacheDir, "empty-courses.json").apply { writeText(payload.toJson()) }

        try {
            val nav = Nav(initialTab = Tab.TIMETABLE)
            val actions = Actions(app, app.scope, nav)
            rule.setContent {
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        LocalActions provides actions,
                    ) {
                        ImportScreen(uri = Uri.fromFile(jsonFile).toString(), onBack = {})
                    }
                }
            }

            val expectedError = ctx.getString(R.string.share_import_empty_courses)
            val expectedHeader = ctx.getString(R.string.import_warnings_header, 7)
            val expandLabel = ctx.getString(R.string.import_warnings_expand, 2)
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText(expectedHeader).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText(expectedError).assertIsDisplayed()
            rule.onNodeWithText(expectedHeader).assertIsDisplayed()
            rule.onNodeWithText(expandLabel).assertIsDisplayed()
            assertTrue(rule.onAllNodesWithText("courseIndex=", substring = true).fetchSemanticsNodes().isEmpty())

            rule.onNodeWithText(expandLabel).performClick()
            rule.waitForIdle()
            val expectedExceptionWarn = "· ${ctx.getString(R.string.import_warn_skipped_unlinked_exception)}"
            rule.onNodeWithText(expectedExceptionWarn).assertIsDisplayed()
            rule.onNodeWithText(ctx.getString(R.string.import_warnings_collapse)).assertIsDisplayed()
        } finally {
            jsonFile.delete()
        }
    }
}
