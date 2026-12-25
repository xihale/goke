package app.goke.ui.components

import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.data.Settings
import app.goke.notify.ParcelCapture
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.provider.Settings as AndroidSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class SmsCapturePermissionGroupTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `disabled group hides permission rows and enabling launches listener settings`() {
        shadowOf(ctx.packageManager).setSystemFeature(PackageManager.FEATURE_TELEPHONY, true)
        var enabled by mutableStateOf(false)
        val changes = mutableListOf<Boolean>()

        rule.setContent {
            GokeTheme(Settings()) {
                SmsCapturePermissionGroup(
                    title = ctx.getString(R.string.show_enable),
                    subtitle = ctx.getString(R.string.show_remind_default_value),
                    enabled = enabled,
                    onEnabledChange = { v ->
                        changes += v
                        enabled = v
                    },
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.show_enable)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.show_remind_default_value)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.parcel_enable_desc)).assertDoesNotExist()
        rule.onNodeWithText(ctx.getString(R.string.parcel_sms_perm)).assertDoesNotExist()

        rule.onNodeWithText(ctx.getString(R.string.show_enable)).performClick()
        rule.waitForIdle()

        assertEquals(listOf(true), changes)
        assertTrue(enabled)
        val started = shadowOf(rule.activity).nextStartedActivity
        assertEquals(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS, started?.action)

        rule.onNodeWithText(ctx.getString(R.string.parcel_enable_desc)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.parcel_sms_perm)).assertIsDisplayed()
        val expectedHint =
            if (ParcelCapture.redactedDetected.value) {
                R.string.parcel_redacted_sms_hint
            } else {
                R.string.parcel_restricted_settings_hint
            }
        rule.onNodeWithText(ctx.getString(expectedHint)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.parcel_open_app_details)).assertIsDisplayed()
    }

    @Test
    fun `non-telephony device hides sms row and app details button opens package settings`() {
        shadowOf(ctx.packageManager).setSystemFeature(PackageManager.FEATURE_TELEPHONY, false)

        rule.setContent {
            GokeTheme(Settings()) {
                SmsCapturePermissionGroup(
                    title = ctx.getString(R.string.parcel_enable),
                    subtitle = null,
                    enabled = true,
                    onEnabledChange = {},
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.parcel_enable_desc)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.parcel_sms_perm)).assertDoesNotExist()
        rule.onNodeWithText(ctx.getString(R.string.parcel_open_app_details)).performClick()
        rule.waitForIdle()

        val started = shadowOf(rule.activity).nextStartedActivity
        assertEquals(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, started?.action)
        assertEquals("package:${ctx.packageName}", started?.dataString)
    }
}
