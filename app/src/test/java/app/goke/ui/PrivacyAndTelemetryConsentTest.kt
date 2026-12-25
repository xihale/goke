package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.data.CURRENT_TELEMETRY_NOTICE_VERSION
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class PrivacyAndTelemetryConsentTest {
    @get:Rule val rule = createComposeRule()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `冷启动展示非阻塞内联统计提示卡片且确认后消失`() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }
        app.settings.update {
            it.copy(
                telemetryEnabled = false,
                telemetryNoticeVersion = 0,
            )
        }

        rule.setContent {
            GokeTheme(settings = app.settings.value) {
                GokeRoot(
                    app = app,
                    incoming = null,
                    onIncomingHandled = {},
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.telemetry_notice_title)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.telemetry_notice_keep)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.telemetry_notice_disable)).assertIsDisplayed()
        saveShot("inline_telemetry_banner")

        // Dismiss by disabling telemetry
        rule.onNodeWithText(app.getString(R.string.telemetry_notice_disable)).performClick()
        rule.waitForIdle()

        assertEquals(CURRENT_TELEMETRY_NOTICE_VERSION, app.settings.value.telemetryNoticeVersion)
        assertFalse(app.settings.value.telemetryEnabled)
        rule.onNodeWithText(app.getString(R.string.telemetry_notice_title)).assertDoesNotExist()
    }

    @Test
    fun `统计文案披露 PostHog EU 并引用我的关于`() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val telemetryBody = app.getString(R.string.telemetry_notice_body)

        assertTrue("telemetry_notice_body should mention PostHog", telemetryBody.contains("PostHog"))
        assertTrue("telemetry_notice_body should mention EU", telemetryBody.contains("EU"))
        assertTrue("telemetry_notice_body should reference 我的 → 关于", telemetryBody.contains("我的 → 关于"))
        assertFalse("telemetry_notice_body should not reference 设置 → 关于", telemetryBody.contains("设置 → 关于"))
    }
}
