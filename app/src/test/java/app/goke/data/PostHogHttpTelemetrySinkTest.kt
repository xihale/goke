package app.goke.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PostHogHttpTelemetrySinkTest {
    private lateinit var context: Context
    private lateinit var queueFile: File
    private val consented =
        Settings(
            telemetryEnabled = true,
            telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION,
        )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        queueFile = File(context.filesDir, "posthog_queue.json")
        queueFile.delete()
    }

    @After
    fun tearDown() {
        queueFile.delete()
        Telemetry.resetForTesting(PostHogHttpTelemetrySink())
    }

    @Test
    fun `default flush delay is 60 seconds and multiple screen events coalesce into one delayed batch`() {
        assertEquals(60_000L, PostHogHttpTelemetrySink.FLUSH_DELAY_MS)

        val postedBodies = CopyOnWriteArrayList<String>()
        val longDelaySink =
            PostHogHttpTelemetrySink(
                networkAvailableProvider = { true },
                flushDelayMs = 60_000L,
            ) { _, body ->
                postedBodies.add(body)
                200
            }
        Telemetry.resetForTesting(longDelaySink)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token"))
        longDelaySink.awaitIdleForTesting()

        Telemetry.screen("me")
        Telemetry.screen("timetable")
        Telemetry.screen("today")
        Telemetry.screen("todo")
        longDelaySink.awaitIdleForTesting()

        assertTrue("Delayed flush should be scheduled", longDelaySink.hasPendingFlushForTesting)
        assertTrue("Events within 60s window must not flush immediately", postedBodies.isEmpty())

        // Verify coalescing when the delayed window elapses using a short test delay.
        val coalescedBodies = CopyOnWriteArrayList<String>()
        val shortDelaySink =
            PostHogHttpTelemetrySink(
                networkAvailableProvider = { true },
                flushDelayMs = 150L,
            ) { _, body ->
                coalescedBodies.add(body)
                200
            }
        Telemetry.resetForTesting(shortDelaySink)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token"))
        shortDelaySink.awaitIdleForTesting()

        Telemetry.screen("me")
        Telemetry.screen("timetable")
        Telemetry.screen("today")
        Telemetry.screen("todo")

        awaitCondition { coalescedBodies.isNotEmpty() }
        shortDelaySink.awaitIdleForTesting()
        assertEquals(1, coalescedBodies.size)
        val batch = coalescedBodies.single()
        assertTrue(batch.contains("me"))
        assertTrue(batch.contains("timetable"))
        assertTrue(batch.contains("today"))
        assertTrue(batch.contains("todo"))
    }

    @Test
    fun `enqueueing 20 events supersedes delayed timer and flushes immediately`() {
        val postedBodies = CopyOnWriteArrayList<String>()
        val sink =
            PostHogHttpTelemetrySink(
                networkAvailableProvider = { true },
                flushDelayMs = 60_000L,
            ) { _, body ->
                postedBodies.add(body)
                200
            }
        Telemetry.resetForTesting(sink)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token"))
        sink.awaitIdleForTesting()

        repeat(19) { idx ->
            Telemetry.screen("screen_$idx")
        }
        sink.awaitIdleForTesting()
        assertTrue(postedBodies.isEmpty())
        assertTrue(sink.hasPendingFlushForTesting)

        Telemetry.screen("screen_19")
        awaitCondition { postedBodies.isNotEmpty() }
        sink.awaitIdleForTesting()

        assertEquals(1, postedBodies.size)
        assertTrue(postedBodies.single().contains("screen_0"))
        assertTrue(postedBodies.single().contains("screen_19"))
    }

    @Test
    fun `user feedback triggers expedited flush without waiting for 60 second timer`() {
        val postedBodies = CopyOnWriteArrayList<String>()
        val sink =
            PostHogHttpTelemetrySink(
                networkAvailableProvider = { true },
                flushDelayMs = 60_000L,
            ) { _, body ->
                postedBodies.add(body)
                200
            }
        Telemetry.resetForTesting(sink)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token"))
        sink.awaitIdleForTesting()

        Telemetry.screen("me")
        sink.awaitIdleForTesting()
        assertTrue(sink.hasPendingFlushForTesting)
        assertTrue(postedBodies.isEmpty())

        val result = Telemetry.feedback("timetable sync issue")
        assertTrue(result is FeedbackResult.Success)

        awaitCondition { postedBodies.isNotEmpty() }
        sink.awaitIdleForTesting()

        assertEquals(1, postedBodies.size)
        assertTrue(postedBodies.single().contains("user_feedback"))
        assertTrue(postedBodies.single().contains("timetable sync issue"))
    }

    @Test
    fun `onAppBackgrounded cancels delayed timer and flushes once on background executor`() {
        val postedBodies = CopyOnWriteArrayList<String>()
        val transportThreadName = AtomicReference<String>()
        val sink =
            PostHogHttpTelemetrySink(
                networkAvailableProvider = { true },
                flushDelayMs = 60_000L,
            ) { _, body ->
                transportThreadName.set(Thread.currentThread().name)
                postedBodies.add(body)
                200
            }
        Telemetry.resetForTesting(sink)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token"))
        sink.awaitIdleForTesting()

        Telemetry.screen("me")
        Telemetry.screen("timetable")
        sink.awaitIdleForTesting()
        assertTrue(sink.hasPendingFlushForTesting)
        assertTrue(postedBodies.isEmpty())

        Telemetry.onAppBackgrounded()
        assertFalse("Pending 60s timer must be canceled on backgrounding", sink.hasPendingFlushForTesting)
        sink.awaitIdleForTesting()

        assertEquals(1, postedBodies.size)
        assertEquals("goke-telemetry", transportThreadName.get())
        assertTrue(postedBodies.single().contains("me"))
        assertTrue(postedBodies.single().contains("timetable"))
    }

    @Test
    fun `postBatch drains inputStream on 200 and errorStream on 500 without calling disconnect`() {
        val okConnection = FakeHttpURLConnection(statusCode = 200, responseBody = """{"status":1}""")
        val okSink =
            PostHogHttpTelemetrySink(
                networkAvailableProvider = { true },
                flushDelayMs = 60_000L,
                connectionFactory = { okConnection },
            )
        Telemetry.resetForTesting(okSink)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token"))
        okSink.awaitIdleForTesting()

        Telemetry.screen("timetable")
        Telemetry.onAppBackgrounded()
        okSink.awaitIdleForTesting()

        assertTrue("200 response must drain inputStream", okConnection.inputDrained)
        assertTrue("200 response must close inputStream", okConnection.inputClosed)
        assertFalse("200 response must not touch errorStream", okConnection.errorAccessed)
        assertEquals("Normal 200 response must not call disconnect()", 0, okConnection.disconnectCount)

        val errConnection = FakeHttpURLConnection(statusCode = 500, errorBody = """{"error":"boom"}""")
        val errSink =
            PostHogHttpTelemetrySink(
                networkAvailableProvider = { true },
                flushDelayMs = 60_000L,
                connectionFactory = { errConnection },
            )
        Telemetry.resetForTesting(errSink)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token"))
        errSink.awaitIdleForTesting()

        Telemetry.screen("todo")
        Telemetry.onAppBackgrounded()
        errSink.awaitIdleForTesting()

        assertTrue("500 response must drain errorStream", errConnection.errorDrained)
        assertTrue("500 response must close errorStream", errConnection.errorClosed)
        assertFalse("500 response must not touch inputStream", errConnection.inputAccessed)
        assertEquals("Normal 500 response with drained errorStream must not call disconnect()", 0, errConnection.disconnectCount)

        val brokenConnection = FakeHttpURLConnection(statusCode = 200, throwOnRead = true)
        val brokenSink =
            PostHogHttpTelemetrySink(
                networkAvailableProvider = { true },
                flushDelayMs = 60_000L,
                connectionFactory = { brokenConnection },
            )
        Telemetry.resetForTesting(brokenSink)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token"))
        brokenSink.awaitIdleForTesting()

        Telemetry.screen("today")
        Telemetry.onAppBackgrounded()
        brokenSink.awaitIdleForTesting()

        assertEquals("Exception leaving stream unread must call disconnect()", 1, brokenConnection.disconnectCount)
        assertEquals(1, brokenSink.consecutiveFailuresForTesting)
    }

    @Test
    fun `offline flush skips HTTP transport and persists dirty queue at most once`() {
        val online = AtomicReference(false)
        val postAttempts = AtomicInteger(0)
        val sink =
            PostHogHttpTelemetrySink(
                networkAvailableProvider = { online.get() },
                flushDelayMs = 60_000L,
            ) { _, _ ->
                postAttempts.incrementAndGet()
                200
            }
        Telemetry.resetForTesting(sink)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token"))
        sink.awaitIdleForTesting()

        Telemetry.screen("timetable")
        Telemetry.screen("todo")
        Telemetry.onAppBackgrounded()
        sink.awaitIdleForTesting()

        assertEquals("Offline flush must not invoke HTTP transport", 0, postAttempts.get())
        assertTrue("Dirty queue must be persisted once when offline", queueFile.exists())
        val persistedText = queueFile.readText(Charsets.UTF_8)
        assertTrue(persistedText.contains("timetable"))
        assertTrue(persistedText.contains("todo"))

        val sentinelTimestamp = 1_700_000_000_000L
        assertTrue(queueFile.setLastModified(sentinelTimestamp))

        // Repeated offline attempts must not rewrite posthog_queue.json when queue is clean.
        Telemetry.enableForegroundFlush()
        Telemetry.onAppBackgrounded()
        Telemetry.enableForegroundFlush()
        sink.awaitIdleForTesting()

        assertEquals(0, postAttempts.get())
        assertEquals(
            "Clean queue must not rewrite posthog_queue.json on repeated offline attempts",
            sentinelTimestamp,
            queueFile.lastModified(),
        )

        // When connectivity returns, foreground flush uploads the queued events and removes the file.
        online.set(true)
        Telemetry.enableForegroundFlush()
        sink.awaitIdleForTesting()

        assertEquals(1, postAttempts.get())
        assertFalse("Queue file should be deleted after successful flush", queueFile.exists())
    }

    @Test
    fun `connectivity manager requires both INTERNET and VALIDATED capabilities`() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = cm.activeNetwork!!
        val unvalidatedCaps = ShadowNetworkCapabilities.newInstance()
        shadowOf(unvalidatedCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cm).setNetworkCapabilities(activeNetwork, unvalidatedCaps)

        val connectionCalls = AtomicInteger(0)
        val sink =
            PostHogHttpTelemetrySink(
                flushDelayMs = 60_000L,
                connectionFactory = {
                    connectionCalls.incrementAndGet()
                    FakeHttpURLConnection(statusCode = 200, responseBody = """{"status":1}""")
                },
            )
        Telemetry.resetForTesting(sink)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token"))
        sink.awaitIdleForTesting()

        Telemetry.screen("me")
        Telemetry.onAppBackgrounded()
        sink.awaitIdleForTesting()
        assertEquals("Captive portal without NET_CAPABILITY_VALIDATED must skip upload", 0, connectionCalls.get())

        val validatedCaps = ShadowNetworkCapabilities.newInstance()
        shadowOf(validatedCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(validatedCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowOf(cm).setNetworkCapabilities(activeNetwork, validatedCaps)

        Telemetry.enableForegroundFlush()
        sink.awaitIdleForTesting()
        assertEquals("Validated internet must perform upload", 1, connectionCalls.get())
    }

    @Test
    fun `exponential backoff on 5xx 429 and transport failure suppresses timers and resets on 2xx and optOut`() {
        val nowMs = AtomicLong(100_000L)
        val nextStatus = AtomicInteger(500)
        val postAttempts = AtomicInteger(0)
        val sink =
            PostHogHttpTelemetrySink(
                networkAvailableProvider = { true },
                clockMs = { nowMs.get() },
                jitterFactor = { 1.0 },
                flushDelayMs = 60_000L,
            ) { _, _ ->
                postAttempts.incrementAndGet()
                nextStatus.get()
            }
        Telemetry.resetForTesting(sink)
        assertTrue(Telemetry.init(context, consented, token = "phc_test_token"))
        sink.awaitIdleForTesting()

        // 1st failure (500): 30s backoff
        Telemetry.screen("me")
        Telemetry.onAppBackgrounded()
        sink.awaitIdleForTesting()
        assertEquals(1, postAttempts.get())
        assertEquals(1, sink.consecutiveFailuresForTesting)
        assertEquals(130_000L, sink.nextAllowedFlushAtMsForTesting)

        // During backoff: intermediate screen events must suppress 60s timer and background flush must skip transport
        nowMs.set(110_000L)
        Telemetry.screen("timetable")
        assertFalse("scheduleFlush must be suppressed during active backoff", sink.hasPendingFlushForTesting)
        Telemetry.onAppBackgrounded()
        sink.awaitIdleForTesting()
        assertEquals(1, postAttempts.get())

        // 2nd failure (429) after backoff expires: 60s backoff
        nowMs.set(130_000L)
        nextStatus.set(429)
        Telemetry.onAppBackgrounded()
        sink.awaitIdleForTesting()
        assertEquals(2, postAttempts.get())
        assertEquals(2, sink.consecutiveFailuresForTesting)
        assertEquals(190_000L, sink.nextAllowedFlushAtMsForTesting)

        // 3rd failure (transport error -1) after backoff expires: 120s backoff
        nowMs.set(190_000L)
        nextStatus.set(-1)
        Telemetry.onAppBackgrounded()
        sink.awaitIdleForTesting()
        assertEquals(3, postAttempts.get())
        assertEquals(3, sink.consecutiveFailuresForTesting)
        assertEquals(310_000L, sink.nextAllowedFlushAtMsForTesting)

        // 200 after backoff expires resets backoff and drains queue
        nowMs.set(310_000L)
        nextStatus.set(200)
        Telemetry.onAppBackgrounded()
        sink.awaitIdleForTesting()
        assertEquals(4, postAttempts.get())
        assertEquals(0, sink.consecutiveFailuresForTesting)
        assertEquals(0L, sink.nextAllowedFlushAtMsForTesting)
        assertFalse(queueFile.exists())

        // Failure followed by optOut resets backoff and deletes persisted queue
        nowMs.set(400_000L)
        nextStatus.set(503)
        Telemetry.screen("today")
        Telemetry.onAppBackgrounded()
        sink.awaitIdleForTesting()
        assertEquals(1, sink.consecutiveFailuresForTesting)
        assertTrue(queueFile.exists())

        Telemetry.setEnabled(context, isEnabled = false, settings = consented, token = "phc_test_token")
        assertEquals(0, sink.consecutiveFailuresForTesting)
        assertEquals(0L, sink.nextAllowedFlushAtMsForTesting)
        assertFalse(sink.hasPendingFlushForTesting)
        assertFalse(queueFile.exists())
    }

    private fun awaitCondition(
        timeoutMs: Long = 3_000L,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Thread.sleep(15)
        }
    }

    private class FakeHttpURLConnection(
        private val statusCode: Int,
        private val responseBody: String = "",
        private val errorBody: String? = null,
        private val throwOnRead: Boolean = false,
    ) : HttpURLConnection(URL("https://eu.i.posthog.com/batch/")) {
        private val out = ByteArrayOutputStream()
        var inputAccessed: Boolean = false
        var inputDrained: Boolean = false
        var inputClosed: Boolean = false
        var errorAccessed: Boolean = false
        var errorDrained: Boolean = false
        var errorClosed: Boolean = false
        var disconnectCount: Int = 0

        override fun connect() = Unit

        override fun disconnect() {
            disconnectCount++
        }

        override fun usingProxy(): Boolean = false

        override fun getOutputStream(): OutputStream = out

        override fun getResponseCode(): Int = statusCode

        override fun getInputStream(): InputStream {
            inputAccessed = true
            return TrackingInputStream(
                data = responseBody.toByteArray(Charsets.UTF_8),
                throwOnRead = throwOnRead,
                onDrained = { inputDrained = true },
                onClosed = { inputClosed = true },
            )
        }

        override fun getErrorStream(): InputStream? {
            errorAccessed = true
            val body = errorBody ?: return null
            return TrackingInputStream(
                data = body.toByteArray(Charsets.UTF_8),
                throwOnRead = throwOnRead,
                onDrained = { errorDrained = true },
                onClosed = { errorClosed = true },
            )
        }
    }

    private class TrackingInputStream(
        data: ByteArray,
        private val throwOnRead: Boolean,
        private val onDrained: () -> Unit,
        private val onClosed: () -> Unit,
    ) : InputStream() {
        private val delegate = ByteArrayInputStream(data)

        override fun read(): Int {
            if (throwOnRead) throw IOException("simulated read error")
            val b = delegate.read()
            if (b == -1) onDrained()
            return b
        }

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int {
            if (throwOnRead) throw IOException("simulated read error")
            val n = delegate.read(b, off, len)
            if (n == -1) onDrained()
            return n
        }

        override fun close() {
            onClosed()
            delegate.close()
        }
    }
}
