package app.goke.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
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
class TonalFieldAndErrorBannerTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    @Test
    fun tonalFieldSupportsEnabledMaxLinesAndClampsSingleLine() {
        var allowInsecureHttp by mutableStateOf(false)
        var validationError by mutableStateOf<String?>("HTTP not confirmed")

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                var singleValue by remember { mutableStateOf("Single line value") }
                var multiValue by remember { mutableStateOf("") }
                Surface {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TonalField(
                            label = "Single Clamped",
                            value = singleValue,
                            onChange = { singleValue = it },
                            singleLine = true,
                            maxLines = 6,
                        )
                        TonalField(
                            label = "Disabled Multiline",
                            value = multiValue,
                            onChange = { multiValue = it },
                            singleLine = false,
                            minLines = 3,
                            maxLines = 6,
                            enabled = false,
                            placeholder = "Disabled placeholder",
                            supporting = "0 / 500",
                        )
                        MintErrorBanner(
                            message = "Insecure HTTP warning banner",
                            trailingAction = {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("http_confirm_row")
                                        .mintClickable(role = Role.Checkbox) {
                                            allowInsecureHttp = !allowInsecureHttp
                                            validationError = null
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    MintCheck(
                                        checked = allowInsecureHttp,
                                        onChange = {
                                            allowInsecureHttp = it
                                            validationError = null
                                        },
                                        size = 18.dp,
                                    )
                                    Text(
                                        text = "Confirm HTTP link",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }

        rule.onNodeWithContentDescription("Single Clamped").assertIsEnabled()
        rule.onNodeWithContentDescription("Disabled Multiline").assertIsNotEnabled()
        rule.onNodeWithText("0 / 500").assertIsDisplayed()

        val confirmRow = rule.onNodeWithTag("http_confirm_row")
        confirmRow.assertHeightIsAtLeast(48.dp)
        confirmRow.performClick()
        rule.waitForIdle()
        assertEquals(true, allowInsecureHttp)
        assertEquals(null, validationError)

        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        val file = File(dir, "tonal_field_and_error_banner.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.exists() && file.length() > 5_000L)
    }

    @Test
    fun feedbackBottomSheetRendersDisabledBannerAndEnabledTonalField() {
        var telemetryEnabled by mutableStateOf(false)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                FeedbackBottomSheet(
                    telemetryEnabled = telemetryEnabled,
                    onDismiss = {},
                )
            }
        }

        val editableField = SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)
        rule.onNode(editableField).assertIsNotEnabled()
        rule.onNodeWithText("0 / 500").assertIsDisplayed()

        telemetryEnabled = true
        rule.waitForIdle()

        val input = rule.onNode(editableField)
        input.assertIsEnabled()
        input.performTextInput("hello")
        rule.waitForIdle()
        rule.onNodeWithText("5 / 500").assertIsDisplayed()
    }
}
