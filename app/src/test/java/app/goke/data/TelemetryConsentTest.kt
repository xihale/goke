package app.goke.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.goke.jxfw.JxfwException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelemetryConsentTest {
    private class FakeTelemetrySink(
        private val fakeDistinctId: String = "f1e2-d3c4-b5a6-9876",
    ) : TelemetrySink {
        override var isInitialized: Boolean = false
        var initCount: Int = 0
        var optInCount: Int = 0
        var enableUploadsCount: Int = 0
        var optOutCount: Int = 0
        val screens = mutableListOf<String>()
        val events = mutableListOf<Pair<String, Map<String, Any>>>()
        val exceptions = mutableListOf<Pair<Throwable, Map<String, Any>>>()
        val steps = mutableListOf<String>()

        override fun initialize(
            context: Context,
            token: String,
            host: String,
            debug: Boolean,
        ) {
            isInitialized = true
            initCount++
        }

        override fun optIn() {
            optInCount++
        }

        override fun enableUploads() {
            enableUploadsCount++
        }

        override fun optOut() {
            optOutCount++
        }

        override fun screen(routeKey: String) {
            screens.add(routeKey)
        }

        override fun capture(
            event: String,
            properties: Map<String, Any>,
        ) {
            events.add(event to properties)
        }

        override fun captureException(
            throwable: Throwable,
            properties: Map<String, Any>,
        ) {
            exceptions.add(throwable to properties)
        }

        override fun addExceptionStep(message: String) {
            steps.add(message)
        }

        override fun distinctId(): String? = fakeDistinctId
    }

    private lateinit var context: Context
    private lateinit var fakeSink: FakeTelemetrySink

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        fakeSink = FakeTelemetrySink()
        Telemetry.resetForTesting(fakeSink)
    }

    @Test
    fun `before notice or without token Telemetry never initializes or sends`() {
        val unconsented = Settings(telemetryEnabled = true, telemetryNoticeVersion = 0)
        assertFalse(Telemetry.init(context, unconsented, token = "phc_test_token"))
        assertEquals(0, fakeSink.initCount)

        Telemetry.screen("timetable")
        Telemetry.capture("test_event", mapOf("ok" to true))
        Telemetry.captureException("Test", IllegalStateException("boom"))
        assertEquals(0, fakeSink.screens.size)
        assertEquals(0, fakeSink.events.size)
        assertEquals(0, fakeSink.exceptions.size)
        assertEquals(FeedbackResult.Disabled, Telemetry.feedback("hello"))

        val consentedNoToken = Settings(telemetryEnabled = true, telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION)
        assertFalse(Telemetry.init(context, consentedNoToken, token = ""))
        assertEquals(0, fakeSink.initCount)
    }

    @Test
    fun `upgraded user with old boolean notice key defaults to version 0 and must re-consent`() {
        val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        sp
            .edit()
            .clear()
            .putBoolean("telemetryNoticeSeen", true)
            .putBoolean("telemetryEnabled", true)
            .commit()

        val store = SettingsStore(context)
        assertEquals(0, store.value.telemetryNoticeVersion)
        assertFalse(Telemetry.init(context, store.value, token = "phc_test_token"))
        assertEquals(0, fakeSink.initCount)
    }

    @Test
    fun `consent enables init, optOut stops sending, optIn resumes, feedback returns 8-char code`() {
        val consented = Settings(telemetryEnabled = true, telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token"))
        assertEquals(1, fakeSink.initCount)
        assertEquals(1, fakeSink.optInCount)

        Telemetry.screen("timetable")
        assertEquals(listOf("timetable"), fakeSink.screens)

        // Expected network failure and credential error are dropped to breadcrumbs
        Telemetry.captureException("Jxfw", UnknownHostException("offline"))
        Telemetry.captureException("Jxfw", JxfwException("wrong pwd", JxfwException.Kind.CREDENTIALS))
        assertEquals(0, fakeSink.exceptions.size)
        assertTrue(fakeSink.steps.size >= 2)

        // Real exception is sent
        Telemetry.captureException("ActionCommit", IllegalStateException("boom"))
        assertEquals(1, fakeSink.exceptions.size)

        // Feedback sends sanitized note and returns 8-char short code
        val result = Telemetry.feedback("登录出错 token=secret123")
        assertTrue(result is FeedbackResult.Success)
        assertEquals("F1E2D3C4", (result as FeedbackResult.Success).shortCode)
        val (eventName, eventProps) = fakeSink.events.last()
        assertEquals("user_feedback", eventName)
        assertEquals(true, eventProps["\$geoip_disable"])
        assertFalse((eventProps["note"] as String).contains("secret123"))

        // Opt out stops further sends
        Telemetry.setEnabled(context, isEnabled = false, settings = consented, token = "phc_test_token")
        assertEquals(1, fakeSink.optOutCount)
        assertEquals(FeedbackResult.Disabled, Telemetry.feedback("should not send"))
        Telemetry.screen("todo")
        assertEquals(listOf("timetable"), fakeSink.screens)

        // Opt in resumes without re-initializing
        Telemetry.setEnabled(context, isEnabled = true, settings = consented, token = "phc_test_token")
        assertEquals(1, fakeSink.initCount)
        assertEquals(2, fakeSink.optInCount)
        Telemetry.screen("todo")
        assertEquals(listOf("timetable", "todo"), fakeSink.screens)
    }

    @Test
    fun `exceptionStep formats breadcrumb timestamp with ASCII HH mm ss digits`() {
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            Telemetry.exceptionStep("Sync", "refreshed")
        } finally {
            Locale.setDefault(previousLocale)
        }

        val breadcrumbs = Telemetry.recentBreadcrumbs()
        assertEquals(1, breadcrumbs.size)
        assertTrue(Regex("""^\d{2}:\d{2}:\d{2} \[Sync\] refreshed$""").matches(breadcrumbs.single()))
    }

    @Test
    fun `init with allowFlush false defers uploads until enableForegroundFlush`() {
        val consented = Settings(telemetryEnabled = true, telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token", allowFlush = false))
        assertEquals(1, fakeSink.initCount)
        assertEquals(1, fakeSink.optInCount)
        assertEquals(0, fakeSink.enableUploadsCount)

        Telemetry.enableForegroundFlush()
        assertEquals(1, fakeSink.enableUploadsCount)
    }

    @Test
    fun `http sink skips disk queue and HTTPS upload on background wakeup until foreground`() {
        val queueFile = File(context.filesDir, "posthog_queue.json")
        queueFile.writeText(
            """[{"uuid":"u1","event":"prior_crash","distinct_id":"d1","timestamp":"2026-01-01T00:00:00.000Z","properties":{}}]""",
            Charsets.UTF_8,
        )
        val postedBodies = CopyOnWriteArrayList<String>()
        val httpSink =
            PostHogHttpTelemetrySink { _, body ->
                postedBodies.add(body)
                200
            }
        Telemetry.resetForTesting(httpSink)
        try {
            val consented = Settings(telemetryEnabled = true, telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION)
            assertTrue(Telemetry.init(context, consented, token = "phc_test_token", allowFlush = false))
            Telemetry.captureException("BgWorker", IllegalStateException("background failure"))

            Thread.sleep(200)
            assertTrue("Background wakeup must not perform HTTPS /batch/ upload", postedBodies.isEmpty())
            assertTrue("Disk queue must remain untouched before foreground flush", queueFile.exists())

            Telemetry.enableForegroundFlush()
            val deadline = System.currentTimeMillis() + 5_000L
            while (postedBodies.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            assertEquals(1, postedBodies.size)
            assertTrue(postedBodies.single().contains("prior_crash"))
            assertTrue(postedBodies.single().contains("background failure"))

            // Subsequent foreground resume must not re-upload already flushed events
            Telemetry.enableForegroundFlush()
            Thread.sleep(150)
            assertEquals(1, postedBodies.size)
        } finally {
            queueFile.delete()
            Telemetry.resetForTesting(fakeSink)
        }
    }
}
