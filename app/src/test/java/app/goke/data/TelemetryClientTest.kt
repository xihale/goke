package app.goke.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelemetryClientTest {
    private lateinit var settings: SettingsStore

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx
            .getSharedPreferences("goke_settings", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        settings = SettingsStore(ctx)
    }

    @Test
    fun `maybePingDaily does not send before notice is seen`() =
        runTest {
            var calls = 0
            val client =
                TelemetryClient(
                    settings = settings,
                    clock = { 1_765_862_400_000L },
                    httpPost = { _, _ ->
                        calls++
                        200 to """{"ok":true}"""
                    },
                )

            assertFalse(client.maybePingDaily())
            assertEquals(0, calls)
        }

    @Test
    fun `maybePingDaily sends once per CST day when enabled and noticed`() =
        runTest {
            settings.update { it.copy(telemetryEnabled = true, telemetryNoticeSeen = true) }
            var calls = 0
            var now = 1_765_862_400_000L // 2025-12-16 13:20 CST
            val client =
                TelemetryClient(
                    settings = settings,
                    clock = { now },
                    versionProvider = { "0.0.1-beta.42" },
                    channelProvider = { "direct" },
                    osProvider = { "Android 15" },
                    httpPost = { _, _ ->
                        calls++
                        200 to """{"ok":true}"""
                    },
                )

            assertTrue(client.maybePingDaily())
            assertEquals(1, calls)
            // Same CST day should not resend.
            assertFalse(client.maybePingDaily())
            assertEquals(1, calls)

            // Next CST day should send again.
            now += 24L * 3600L * 1000L
            assertTrue(client.maybePingDaily())
            assertEquals(2, calls)
        }

    @Test
    fun `maybePingDaily respects telemetryEnabled false`() =
        runTest {
            settings.update { it.copy(telemetryEnabled = false, telemetryNoticeSeen = true) }
            var calls = 0
            val client =
                TelemetryClient(
                    settings = settings,
                    httpPost = { _, _ ->
                        calls++
                        200 to """{"ok":true}"""
                    },
                )

            assertFalse(client.maybePingDaily())
            assertEquals(0, calls)
        }

    @Test
    fun `uploadErrorReport works even when daily telemetry is disabled and redacts secrets`() =
        runTest {
            settings.update { it.copy(telemetryEnabled = false, telemetryNoticeSeen = true) }
            var sentBody = ""
            val client =
                TelemetryClient(
                    settings = settings,
                    versionProvider = { "0.0.1-beta.42" },
                    channelProvider = { "store" },
                    osProvider = { "Android 16" },
                    deviceModelProvider = { "Pixel 9" },
                    httpPost = { _, body ->
                        sentBody = body
                        200 to """{"ok":true,"code":"GK-7K3M-9P2A"}"""
                    },
                )
            val report =
                ErrorReport(
                    id = "r1",
                    timestampMs = 1L,
                    source = "Coroutine",
                    summary = "Boom token=supersecret123",
                    detail = "Header Bearer abcdef1234567890\nCookie: JSESSIONID=xyz999",
                    fatal = false,
                )

            val result = client.uploadErrorReport(report, note = "点击保存时报错")
            assertEquals(ErrorUploadResult.Success("GK-7K3M-9P2A"), result)
            assertFalse(sentBody.contains("supersecret123"))
            assertFalse(sentBody.contains("abcdef1234567890"))
            assertFalse(sentBody.contains("xyz999"))
            assertTrue(sentBody.contains("<redacted>"))
        }
}
