package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.Agenda
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Snapshot
import app.goke.core.subscription.SubscribedEvent
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.notify.ReminderScheduler
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class EveningDigestPreviewTest {
    @get:Rule val rule = createComposeRule()

    private fun saveTmpShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 2_000L)
    }

    @Test
    fun livePreviewShowsLiveHeaderAndSubscribedEventWithoutSampleBadge() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val tomorrow = LocalDate.now().plusDays(1)
        val subscribed =
            listOf(
                SubscribedEvent(
                    subscriptionId = "sub-1",
                    subscriptionTitle = "学院日程",
                    event =
                        Event(
                            id = "sub-exam-1",
                            title = "线性代数期末考",
                            start = LocalDateTime.of(tomorrow.year, tomorrow.month, tomorrow.dayOfMonth, 9, 0),
                            end = LocalDateTime.of(tomorrow.year, tomorrow.month, tomorrow.dayOfMonth, 11, 0),
                            location = "教3-201",
                            kind = EventKind.EXAM,
                        ),
                ),
            )
        val items = Agenda.forDay(Snapshot(), tomorrow, subscribedEvents = subscribed)
        val liveBody = ReminderScheduler.formatDigestSummary(app, items, isEvening = true)
        assertNotNull(liveBody)

        val settings = Settings(darkMode = DarkMode.LIGHT, themeSource = ThemeSource.CUSTOM)
        rule.setContent {
            GokeTheme(settings = settings) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    EveningDigestPreviewCard(
                        livePreviewBody = liveBody,
                        eveningTimeLabel = "21:00",
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.digest_preview_live_label)).assertIsDisplayed()
        rule.onNodeWithText(liveBody!!).assertIsDisplayed()
        rule.onAllNodesWithText(app.getString(R.string.digest_preview_sample_badge)).assertCountEquals(0)
        rule.onAllNodesWithText(app.getString(R.string.digest_evening_preview_empty)).assertCountEquals(0)
        saveTmpShot("digest_preview_live")
    }

    @Test
    fun emptyTomorrowShowsEmptyExplanationAndBadgedSamplePreview() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val settings = Settings(darkMode = DarkMode.LIGHT, themeSource = ThemeSource.CUSTOM)

        rule.setContent {
            GokeTheme(settings = settings) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    EveningDigestPreviewCard(
                        livePreviewBody = null,
                        eveningTimeLabel = "21:00",
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.digest_evening_preview_empty)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.digest_preview_sample_label)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.digest_evening_preview_sample)).assertIsDisplayed()
        rule.onAllNodesWithText(app.getString(R.string.digest_preview_sample_badge)).assertCountEquals(1)
        rule.onAllNodesWithText(app.getString(R.string.digest_preview_live_label)).assertCountEquals(0)
        saveTmpShot("digest_preview_empty")
    }
}
