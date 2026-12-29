package app.goke.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.data.Settings
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.rememberNav
import app.goke.ui.screens.ImportShareScreen
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import android.provider.Settings as AndroidSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class RuntimePermissionRequesterTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @Test
    fun `isPermissionPermanentlyDenied handles single camera permission rationale transitions`() {
        val perms = listOf(Manifest.permission.CAMERA)
        val denied = mapOf(Manifest.permission.CAMERA to false)
        val granted = mapOf(Manifest.permission.CAMERA to true)

        assertFalse(
            isPermissionPermanentlyDenied(
                permissions = perms,
                results = denied,
                preRequestRationale = mapOf(Manifest.permission.CAMERA to false),
                postRequestRationale = mapOf(Manifest.permission.CAMERA to true),
            ),
        )
        assertTrue(
            isPermissionPermanentlyDenied(
                permissions = perms,
                results = denied,
                preRequestRationale = mapOf(Manifest.permission.CAMERA to true),
                postRequestRationale = mapOf(Manifest.permission.CAMERA to false),
            ),
        )
        assertTrue(
            isPermissionPermanentlyDenied(
                permissions = perms,
                results = denied,
                preRequestRationale = mapOf(Manifest.permission.CAMERA to false),
                postRequestRationale = mapOf(Manifest.permission.CAMERA to false),
            ),
        )
        assertFalse(
            isPermissionPermanentlyDenied(
                permissions = perms,
                results = granted,
                preRequestRationale = mapOf(Manifest.permission.CAMERA to false),
                postRequestRationale = mapOf(Manifest.permission.CAMERA to false),
            ),
        )
        assertFalse(
            isPermissionPermanentlyDenied(
                permissions = perms,
                results = emptyMap(),
                preRequestRationale = mapOf(Manifest.permission.CAMERA to false),
                postRequestRationale = mapOf(Manifest.permission.CAMERA to false),
            ),
        )
    }

    @Test
    fun `isPermissionPermanentlyDenied detects partial permanent denial for multiple permissions`() {
        val perms = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        assertTrue(
            isPermissionPermanentlyDenied(
                permissions = perms,
                results =
                    mapOf(
                        Manifest.permission.READ_CALENDAR to true,
                        Manifest.permission.WRITE_CALENDAR to false,
                    ),
                preRequestRationale =
                    mapOf(
                        Manifest.permission.READ_CALENDAR to false,
                        Manifest.permission.WRITE_CALENDAR to true,
                    ),
                postRequestRationale =
                    mapOf(
                        Manifest.permission.READ_CALENDAR to false,
                        Manifest.permission.WRITE_CALENDAR to false,
                    ),
            ),
        )
    }

    @Test
    fun `buildAppDetailsSettingsIntent includes package uri and NEW_TASK flag`() {
        val intent = buildAppDetailsSettingsIntent(app)
        assertEquals(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:${app.packageName}", intent.dataString)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test
    fun `rememberRuntimePermissionRequester reports permanent denial when Activity cannot be unwrapped`() {
        var callbackGranted: Boolean? = null
        var callbackPermanentlyDenied: Boolean? = null

        rule.setContent {
            CompositionLocalProvider(
                LocalContext provides app,
                LocalActivityResultRegistryOwner provides rule.activity,
            ) {
                GokeTheme(Settings()) {
                    val requestCamera =
                        rememberRuntimePermissionRequester(Manifest.permission.CAMERA) { granted, permanentlyDenied ->
                            callbackGranted = granted
                            callbackPermanentlyDenied = permanentlyDenied
                        }
                    Button(onClick = requestCamera) {
                        Text("RequestCamera")
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("RequestCamera").performClick()
        rule.waitForIdle()

        assertEquals(false, callbackGranted)
        assertEquals(true, callbackPermanentlyDenied)
    }

    @Test
    fun `ImportShareScreen shows App Settings action on permanent camera denial and launches settings intent`() {
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        Shadows.shadowOf(app).clearNextStartedActivities()

        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember(app, scope, nav) { Actions(app, scope, nav) }
            CompositionLocalProvider(
                LocalApp provides app,
                LocalActions provides actions,
                LocalNav provides nav,
                LocalContext provides app,
                LocalActivityResultRegistryOwner provides rule.activity,
            ) {
                GokeTheme(Settings()) {
                    ImportShareScreen(
                        initialInput = null,
                        onBack = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.share_import_scan)).performClick()
        rule.waitForIdle()

        val firstIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull("Expected permanent camera denial to open App Settings immediately", firstIntent)
        assertEquals(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, firstIntent.action)
        assertEquals("package:${app.packageName}", firstIntent.dataString)

        rule.onNodeWithText(ctx.getString(R.string.share_import_camera_denied)).assertIsDisplayed()
        val settingsAction = rule.onNodeWithText(ctx.getString(R.string.error_banner_open_settings))
        settingsAction.assertIsDisplayed()
        assertTrue(settingsAction.getUnclippedBoundsInRoot().height >= 48.dp)

        settingsAction.performClick()
        rule.waitForIdle()

        val secondIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull("Expected banner App Settings action to launch App Settings", secondIntent)
        assertEquals(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, secondIntent.action)
        assertEquals("package:${app.packageName}", secondIntent.dataString)
    }
}
