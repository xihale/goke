package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.BuildConfig
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.ui.components.ProvideMintModalScope
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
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
    fun `商店版隐私弹窗合并匿名统计开关并一次性确认`() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        var agreedTelemetry: Boolean? = null

        rule.setContent {
            GokeTheme(settings = app.settings.value) {
                Box(Modifier.fillMaxSize()) {
                    ProvideMintModalScope(active = true) {
                        PrivacyConsentDialog(
                            initialTelemetryEnabled = true,
                            onReadFull = {},
                            onAgree = { agreedTelemetry = it },
                            onDecline = {},
                        )
                    }
                }
            }
        }

        rule.onNodeWithText(app.getString(R.string.privacy_dialog_title)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.telemetry_switch_title)).assertIsDisplayed()
        saveShot("store_privacy_consent_dialog")

        // Toggle telemetry off inside the privacy dialog before agreeing
        rule.onNodeWithText(app.getString(R.string.telemetry_switch_title)).performClick()
        rule.onNodeWithText(app.getString(R.string.privacy_dialog_agree)).performClick()
        rule.waitForIdle()

        assertFalse("Toggling telemetry off before agreeing should pass telemetryEnabled=false", agreedTelemetry ?: true)
    }

    @Test
    fun `直装版冷启动展示非阻塞内联统计提示卡片且确认后消失`() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }
        app.settings.update {
            it.copy(
                privacyAccepted = false,
                telemetryEnabled = true,
                telemetryNoticeSeen = false,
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

        if (BuildConfig.STORE_BUILD) {
            rule.onNodeWithText(app.getString(R.string.privacy_dialog_title)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.telemetry_switch_title)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.telemetry_notice_title)).assertDoesNotExist()

            // Toggle telemetry off inside the store privacy dialog before agreeing
            rule.onNodeWithText(app.getString(R.string.telemetry_switch_title)).performClick()
            rule.onNodeWithText(app.getString(R.string.privacy_dialog_agree)).performClick()
            rule.waitForIdle()

            assertTrue(app.settings.value.privacyAccepted)
            assertTrue(app.settings.value.telemetryNoticeSeen)
            assertFalse(app.settings.value.telemetryEnabled)
            rule.onNodeWithText(app.getString(R.string.privacy_dialog_title)).assertDoesNotExist()
            rule.onNodeWithText(app.getString(R.string.telemetry_notice_title)).assertDoesNotExist()
        } else {
            rule.onNodeWithText(app.getString(R.string.telemetry_notice_title)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.telemetry_notice_keep)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.telemetry_notice_disable)).assertIsDisplayed()
            saveShot("direct_inline_telemetry_banner")

            // Dismiss by disabling telemetry
            rule.onNodeWithText(app.getString(R.string.telemetry_notice_disable)).performClick()
            rule.waitForIdle()

            assertTrue(app.settings.value.telemetryNoticeSeen)
            assertFalse(app.settings.value.telemetryEnabled)
            rule.onNodeWithText(app.getString(R.string.telemetry_notice_title)).assertDoesNotExist()
        }
    }

    @Test
    fun `隐私与统计文案引用我的关于且不包含二次弹窗表述`() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val telemetryBody = app.getString(R.string.telemetry_notice_body)
        val privacyBody = app.getString(R.string.privacy_dialog_body)

        assertTrue("telemetry_notice_body should reference 我的 → 关于", telemetryBody.contains("我的 → 关于"))
        assertFalse("telemetry_notice_body should not reference 设置 → 关于", telemetryBody.contains("设置 → 关于"))
        assertTrue("privacy_dialog_body should reference 我的 → 关于", privacyBody.contains("我的 → 关于"))
        assertFalse("privacy_dialog_body should not promise a second popup", privacyBody.contains("首次弹窗"))
    }
}
