package app.goke.ui.screens

import android.Manifest
import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.export.SharedCourse
import app.goke.core.export.SharedPeriodTime
import app.goke.core.export.SharedSemester
import app.goke.core.export.SharedTimetableImport
import app.goke.core.export.SharedTimetablePayload
import app.goke.core.model.Course
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.share.ShareException
import app.goke.ui.Actions
import app.goke.ui.ClipboardReadResult
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class ImportShareScreenTest {
    @get:Rule val rule = createComposeRule()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun sampleReadyState(title: String = "Alice 的课表"): ShareImportUiState.Ready {
        val payload =
            SharedTimetablePayload(
                code = "12345678",
                name = title,
                updatedAt = 1_766_486_400_000L,
                semester =
                    SharedSemester(
                        name = "2026 秋",
                        week1Monday = "2026-08-31",
                        totalWeeks = 18,
                        periods = listOf(SharedPeriodTime(1, "08:00", "08:45")),
                    ),
                courses =
                    listOf(
                        SharedCourse(
                            name = "高等数学",
                            teacher = "张老师",
                            room = "A101",
                            dayOfWeek = 1,
                            startPeriod = 1,
                            endPeriod = 2,
                            weeks = listOf(1, 2),
                            colorIndex = 0,
                            kind = "COURSE",
                            note = "",
                        ),
                    ),
            )
        val imported =
            SharedTimetableImport(
                courses =
                    listOf(
                        Course(
                            id = "c-1",
                            semesterId = "sem-preview",
                            name = "高等数学",
                            dayOfWeek = 1,
                            startPeriod = 1,
                            endPeriod = 2,
                            weeks = setOf(1, 2),
                        ),
                    ),
                exceptions = emptyList(),
                suggestedWeek1Monday = LocalDate.of(2026, 8, 31),
                suggestedTotalWeeks = 18,
                semesterName = "2026 秋",
                displayName = title,
                maxWeek = 2,
            )
        return ShareImportUiState.Ready(
            payload = payload,
            imported = imported,
            warnings = listOf("示例提示"),
        )
    }

    private fun mountImportShare(
        initialInput: String? = null,
        initialUiState: ShareImportUiState = ShareImportUiState.Idle,
        readClipboard: (Context) -> ClipboardReadResult = { ClipboardReadResult.Empty },
        decodeQrUri: (Context, Uri) -> String? = { _, _ -> null },
        fetchPayload: suspend (serverUrl: String, code: String) -> SharedTimetablePayload = { _, _ ->
            error("unexpected network fetch")
        },
        galleryUriToEmit: Uri? = null,
        scannerErrorToEmit: String? = null,
    ) {
        val lightSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )
        val registryOwner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry: ActivityResultRegistry =
                    object : ActivityResultRegistry() {
                        override fun <I, O> onLaunch(
                            requestCode: Int,
                            contract: ActivityResultContract<I, O>,
                            input: I,
                            options: ActivityOptionsCompat?,
                        ) {
                            @Suppress("UNCHECKED_CAST")
                            dispatchResult(requestCode, galleryUriToEmit as O)
                        }
                    }
            }
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalActivityResultRegistryOwner provides registryOwner,
                ) {
                    ImportShareScreenContent(
                        initialInput = initialInput,
                        onBack = {},
                        initialUiState = initialUiState,
                        readClipboard = readClipboard,
                        decodeQrUri = decodeQrUri,
                        fetchPayload = fetchPayload,
                        scannerContent = { _, onError, _ ->
                            if (scannerErrorToEmit != null) {
                                TextButton(onClick = { onError(scannerErrorToEmit) }) {
                                    Text("TriggerScannerError")
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    @Test
    fun pasteWithEmptyClipboardShowsLocalizedFeedbackWithoutCrashing() {
        ShadowToast.reset()
        mountImportShare(readClipboard = { ClipboardReadResult.Empty })
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.share_import_paste)).performClick()
        rule.waitForIdle()
        ShadowLooper.idleMainLooper()

        assertEquals(
            ctx.getString(R.string.share_import_clipboard_empty),
            ShadowToast.getTextOfLatestToast(),
        )
    }

    @Test
    fun pasteWithUnavailableClipboardShowsLocalizedFeedbackWithoutCrashing() {
        ShadowToast.reset()
        mountImportShare(readClipboard = { ClipboardReadResult.Unavailable })
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.share_import_paste)).performClick()
        rule.waitForIdle()
        ShadowLooper.idleMainLooper()

        assertEquals(
            ctx.getString(R.string.share_import_clipboard_unavailable),
            ShadowToast.getTextOfLatestToast(),
        )
    }

    @Test
    fun pasteWithTextUpdatesInputField() {
        mountImportShare(readClipboard = { ClipboardReadResult.Text("12345678") })
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.share_import_paste)).performClick()
        rule.waitForIdle()

        rule.onNodeWithText("12345678").assertIsDisplayed()
    }

    @Test
    fun invalidInputClearsPreviousReadyPreviewAndShowsErrorBanner() {
        val ready = sampleReadyState("Alice 的课表")
        mountImportShare(initialInput = "not-a-valid-share!", initialUiState = ready)
        rule.waitForIdle()

        rule.onNodeWithText("Alice 的课表").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.share_import_fetch)).performClick()
        rule.waitForIdle()

        rule.onAllNodesWithText("Alice 的课表").assertCountEquals(0)
        rule.onNodeWithText(ctx.getString(R.string.share_import_invalid_input)).assertIsDisplayed()
    }

    @Test
    fun untrustedServerClearsPreviousReadyPreviewAndShowsErrorBanner() {
        val ready = sampleReadyState("Alice 的课表")
        mountImportShare(initialInput = "https://evil.example.com/s/12345678", initialUiState = ready)
        rule.waitForIdle()

        rule.onNodeWithText("Alice 的课表").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.share_import_fetch)).performClick()
        rule.waitForIdle()

        rule.onAllNodesWithText("Alice 的课表").assertCountEquals(0)
        rule.onNodeWithText(ctx.getString(R.string.share_import_untrusted_server)).assertIsDisplayed()
    }

    @Test
    fun galleryQrDecodeFailureClearsPreviousReadyPreviewAndShowsErrorBanner() {
        val ready = sampleReadyState("Alice 的课表")
        mountImportShare(
            initialUiState = ready,
            decodeQrUri = { _, _ -> null },
            galleryUriToEmit = Uri.parse("content://media/picker/image/1"),
        )
        rule.waitForIdle()

        rule.onNodeWithText("Alice 的课表").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.share_import_gallery)).performClick()
        rule.waitUntil(5_000) {
            rule
                .onAllNodesWithText(ctx.getString(R.string.share_import_qr_not_found))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        rule.waitForIdle()

        rule.onAllNodesWithText("Alice 的课表").assertCountEquals(0)
        rule.onNodeWithText(ctx.getString(R.string.share_import_qr_not_found)).assertIsDisplayed()
    }

    @Test
    fun scannerErrorClearsPreviousReadyPreviewAndShowsErrorBanner() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        val ready = sampleReadyState("Alice 的课表")
        val scannerError = ctx.getString(R.string.share_import_camera_error)
        mountImportShare(
            initialUiState = ready,
            scannerErrorToEmit = scannerError,
        )
        rule.waitForIdle()

        rule.onNodeWithText("Alice 的课表").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.share_import_scan)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("TriggerScannerError").performClick()
        rule.waitForIdle()

        rule.onAllNodesWithText("Alice 的课表").assertCountEquals(0)
        rule.onNodeWithText(scannerError).assertIsDisplayed()
    }

    @Test
    fun networkFailureClearsPreviousReadyPreviewAndShowsErrorBanner() {
        val ready = sampleReadyState("Alice 的课表")
        mountImportShare(
            initialInput = "12345678",
            initialUiState = ready,
            fetchPayload = { _, _ -> throw ShareException(status = 404, message = "not found") },
        )
        rule.waitForIdle()

        rule.onNodeWithText("Alice 的课表").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.share_import_fetch)).performClick()
        rule.waitUntil(5_000) {
            rule
                .onAllNodesWithText(ctx.getString(R.string.share_import_expired_or_not_found))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        rule.waitForIdle()

        rule.onAllNodesWithText("Alice 的课表").assertCountEquals(0)
        rule.onNodeWithText(ctx.getString(R.string.share_import_expired_or_not_found)).assertIsDisplayed()
    }
}
