package app.goke.calendar

import app.goke.core.agenda.Agenda
import app.goke.core.agenda.EventItem
import app.goke.core.model.Snapshot
import app.goke.core.subscription.SubscriptionRefreshInterval
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext

class CalendarSubscriptionManagerTest {
    private lateinit var tempDir: File
    private lateinit var scope: CoroutineScope
    private val fakeNow = AtomicLong(1_760_000_000_000L)
    private val scheduleStates = mutableListOf<Boolean>()

    private val sampleIcs =
        """
        BEGIN:VCALENDAR
        VERSION:2.0
        PRODID:-//Goke Test//EN
        X-WR-CALNAME:School Holidays
        BEGIN:VEVENT
        UID:holiday-1@test
        SUMMARY:National Day
        DTSTART;VALUE=DATE:20261001
        DTEND;VALUE=DATE:20261002
        END:VEVENT
        BEGIN:VEVENT
        UID:weekly-1@test
        SUMMARY:Lab Seminar
        DTSTART:20261005T090000
        DTEND:20261005T103000
        LOCATION:Room 301
        RRULE:FREQ=WEEKLY;COUNT=3
        END:VEVENT
        END:VCALENDAR
        """.trimIndent()

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("goke-cal-sub-test").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        scheduleStates.clear()
    }

    @After
    fun tearDown() {
        scope.cancel()
        tempDir.deleteRecursively()
    }

    private class FakeFeedClient : IcsFeedClient {
        val requests = mutableListOf<FetchRequest>()
        var handler: (FetchRequest) -> IcsFetchResult = {
            IcsFetchResult.Error(IcsFetchErrorCode.NETWORK, "not_configured")
        }

        data class FetchRequest(
            val url: String,
            val etag: String?,
            val lastModified: String?,
            val allowInsecureHttp: Boolean,
        )

        override fun fetch(
            url: String,
            etag: String?,
            lastModified: String?,
            allowInsecureHttp: Boolean,
        ): IcsFetchResult {
            val req = FetchRequest(url, etag, lastModified, allowInsecureHttp)
            requests += req
            return handler(req)
        }
    }

    private class RecordingDispatcher(
        threadName: String,
        private val onBeforeRun: (() -> Unit)? = null,
    ) : CoroutineDispatcher() {
        private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, threadName) }
        val dispatchCount = AtomicInteger(0)
        val executionThreadNames = CopyOnWriteArrayList<String>()

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            dispatchCount.incrementAndGet()
            executor.execute {
                executionThreadNames += Thread.currentThread().name
                onBeforeRun?.invoke()
                block.run()
            }
        }

        fun close() {
            executor.shutdownNow()
        }
    }

    private fun createManager(
        client: IcsFeedClient,
        ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        defaultDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        zoneProvider: () -> ZoneId = { ZoneId.of("Asia/Shanghai") },
    ): CalendarSubscriptionManager =
        CalendarSubscriptionManager(
            context = null,
            store = CalendarSubscriptionStore(File(tempDir, "calendar_subscriptions.json")),
            scope = scope,
            client = client,
            ioDispatcher = ioDispatcher,
            defaultDispatcher = defaultDispatcher,
            clock = { fakeNow.get() },
            zoneProvider = zoneProvider,
            onScheduleChanged = { scheduleStates += it },
        )

    @Test
    fun addWebcalFeedNormalizesUrlAdoptsCalNameAndMergesReadOnlyIntoAgenda() =
        runBlocking {
            val client = FakeFeedClient()
            client.handler = {
                IcsFetchResult.Success(
                    body = sampleIcs,
                    etag = "\"v1\"",
                    lastModified = "Mon, 01 Oct 2026 00:00:00 GMT",
                )
            }
            val manager = createManager(client)

            val result =
                manager.addSubscription(
                    rawUrl = "webcal://calendar.example.edu/holidays.ics",
                    title = "",
                    colorIndex = 2,
                    refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                    allowInsecureHttp = false,
                )

            assertTrue(result.isSuccess)
            val sub = result.getOrThrow()
            assertEquals("https://calendar.example.edu/holidays.ics", sub.url)
            assertEquals("School Holidays", sub.title)
            assertEquals(2, sub.eventCount)
            assertEquals("\"v1\"", sub.etag)
            assertNull(sub.lastError)
            assertTrue(scheduleStates.last())

            // Verify merged into Agenda as read-only EventItem, completely separate from Snapshot.events
            val overlays = manager.enabledOverlayEvents()
            assertEquals(2, overlays.size)
            val snap = Snapshot()
            val dayItems = Agenda.forDay(snap, LocalDate.of(2026, 10, 12), subscribedEvents = overlays)
            val seminar = dayItems.filterIsInstance<EventItem>().firstOrNull { it.event.title == "Lab Seminar" }
            assertNotNull(seminar)
            assertTrue(seminar!!.readOnly)
            assertEquals(sub.id, seminar.subscriptionId)
            assertEquals("School Holidays", seminar.subscriptionTitle)
            assertEquals(2, seminar.event.colorIndex)
            assertTrue(snap.events.isEmpty())
        }

    @Test
    fun httpFeedBlockedUnlessConfirmed() =
        runBlocking {
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = null, lastModified = null) }
            val manager = createManager(client)

            val rejected =
                manager.addSubscription(
                    rawUrl = "http://calendar.example.edu/feed.ics",
                    title = "Legacy Feed",
                    colorIndex = 0,
                    refreshInterval = SubscriptionRefreshInterval.HOURS_24,
                    allowInsecureHttp = false,
                )
            assertTrue(rejected.isFailure)
            assertTrue(client.requests.isEmpty())

            val allowed =
                manager.addSubscription(
                    rawUrl = "http://calendar.example.edu/feed.ics",
                    title = "Legacy Feed",
                    colorIndex = 0,
                    refreshInterval = SubscriptionRefreshInterval.HOURS_24,
                    allowInsecureHttp = true,
                )
            assertTrue(allowed.isSuccess)
            assertTrue(allowed.getOrThrow().allowInsecureHttp)
            assertEquals(1, client.requests.size)
        }

    @Test
    fun conditional304SkipsReparseAndUpdatesLastCheckedAt() =
        runBlocking {
            val client = FakeFeedClient()
            val callCount = AtomicInteger(0)
            client.handler = { req ->
                if (callCount.incrementAndGet() == 1) {
                    IcsFetchResult.Success(
                        body = sampleIcs,
                        etag = "\"etag-1\"",
                        lastModified = "Tue, 02 Oct 2026 00:00:00 GMT",
                    )
                } else {
                    assertEquals("\"etag-1\"", req.etag)
                    assertEquals("Tue, 02 Oct 2026 00:00:00 GMT", req.lastModified)
                    IcsFetchResult.NotModified(etag = "\"etag-1\"", lastModified = null)
                }
            }
            val manager = createManager(client)
            val sub =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/holidays.ics",
                        title = "Holidays",
                        colorIndex = 1,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_6,
                        allowInsecureHttp = false,
                    ).getOrThrow()

            val firstSynced = sub.lastSyncedAt
            fakeNow.addAndGet(60_000L)
            val summary = manager.refreshAll(dueOnly = false)
            assertEquals(0, summary.refreshedCount)
            assertEquals(1, summary.notModifiedCount)
            assertEquals(0, summary.failedCount)

            val after =
                manager.state.value.subscriptions
                    .first()
            assertEquals(firstSynced, after.lastSyncedAt)
            assertEquals(fakeNow.get(), after.lastCheckedAt)
            assertEquals(2, after.eventCount)
            assertEquals(2, manager.enabledOverlayEvents().size)
        }

    @Test
    fun refreshFailureRetainsCachedEventsAndRecordsNonBlockingError() =
        runBlocking {
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
            val manager = createManager(client)
            val sub =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/holidays.ics",
                        title = "Holidays",
                        colorIndex = 3,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()

            client.handler = { IcsFetchResult.Error(IcsFetchErrorCode.HTTP_STATUS, "503") }
            fakeNow.addAndGet(10_000L)
            val failed = manager.refreshOne(sub.id)
            assertNotNull(failed?.lastError)
            assertEquals(2, failed?.eventCount)
            assertEquals(2, manager.enabledOverlayEvents().size)
        }

    @Test
    fun toggleVisibilityHidesImmediatelyAndDeleteClearsCachedEvents() =
        runBlocking {
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = null, lastModified = null) }
            val manager = createManager(client)
            val sub =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/holidays.ics",
                        title = "Holidays",
                        colorIndex = 4,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()

            assertEquals(2, manager.enabledOverlayEvents().size)

            manager.toggleEnabled(sub.id, false)
            assertTrue(manager.enabledOverlayEvents().isEmpty())
            assertEquals(1, manager.state.value.subscriptions.size)
            assertFalse(
                manager.state.value.subscriptions
                    .first()
                    .enabled,
            )

            manager.toggleEnabled(sub.id, true)
            assertEquals(2, manager.enabledOverlayEvents().size)

            manager.deleteSubscription(sub.id)
            assertTrue(
                manager.state.value.subscriptions
                    .isEmpty(),
            )
            assertTrue(
                manager.state.value.eventsBySubscription
                    .isEmpty(),
            )
            assertTrue(manager.enabledOverlayEvents().isEmpty())

            // Reload from disk to confirm persisted deletion
            val reloaded = createManager(client)
            reloaded.ensureLoaded()
            assertTrue(
                reloaded.state.value.subscriptions
                    .isEmpty(),
            )
            assertTrue(
                reloaded.state.value.eventsBySubscription
                    .isEmpty(),
            )
        }

    @Test
    fun httpIcsFeedClientHandles200And304AndPayloadLimit() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/feed.ics") { exchange ->
                val inm = exchange.requestHeaders.getFirst("If-None-Match")
                if (inm == "\"abc123\"") {
                    exchange.responseHeaders.add("ETag", "\"abc123\"")
                    exchange.sendResponseHeaders(304, -1)
                    exchange.close()
                } else {
                    val bytes = sampleIcs.toByteArray(Charsets.UTF_8)
                    exchange.responseHeaders.add("Content-Type", "text/calendar; charset=utf-8")
                    exchange.responseHeaders.add("ETag", "\"abc123\"")
                    exchange.sendResponseHeaders(200, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                }
            }
            server.createContext("/huge.ics") { exchange ->
                val big = ByteArray(2048) { 'A'.code.toByte() }
                exchange.sendResponseHeaders(200, big.size.toLong())
                exchange.responseBody.use { it.write(big) }
            }
            server.start()
            val base = "http://127.0.0.1:${server.address.port}"
            val client = HttpIcsFeedClient(connectTimeoutMs = 5_000, readTimeoutMs = 5_000, maxBytes = 1024)

            val r1 = client.fetch("$base/feed.ics", etag = null, lastModified = null, allowInsecureHttp = true)
            assertTrue(r1 is IcsFetchResult.Success)
            val s1 = r1 as IcsFetchResult.Success
            assertEquals("\"abc123\"", s1.etag)
            assertTrue(s1.body.contains("School Holidays"))

            val r2 = client.fetch("$base/feed.ics", etag = "\"abc123\"", lastModified = null, allowInsecureHttp = true)
            assertTrue(r2 is IcsFetchResult.NotModified)

            val r3 = client.fetch("$base/huge.ics", etag = null, lastModified = null, allowInsecureHttp = true)
            assertTrue(r3 is IcsFetchResult.Error && r3.code == IcsFetchErrorCode.TOO_LARGE)
        } finally {
            server.stop(0)
        }
    }

    private fun buildLargeSyntheticIcs(targetBytes: Int = 4_800_000): String {
        val sb = StringBuilder(targetBytes + 1024)
        sb.append("BEGIN:VCALENDAR\r\n")
        sb.append("VERSION:2.0\r\n")
        sb.append("PRODID:-//Goke Bench//EN\r\n")
        sb.append("X-WR-CALNAME:Large Feed\r\n")
        var idx = 0
        while (sb.length < targetBytes) {
            val day = (idx % 28) + 1
            val hour = (idx % 12) + 8
            val dd = day.toString().padStart(2, '0')
            val hh = hour.toString().padStart(2, '0')
            val hhEnd = (hour + 1).toString().padStart(2, '0')
            sb.append("BEGIN:VEVENT\r\n")
            sb.append("UID:bench-event-").append(idx).append("@test.goke.app\r\n")
            sb.append("SUMMARY:Synthetic Lecture Event #").append(idx).append("\r\n")
            sb
                .append("DTSTART:202610")
                .append(dd)
                .append("T")
                .append(hh)
                .append("0000\r\n")
            sb
                .append("DTEND:202610")
                .append(dd)
                .append("T")
                .append(hhEnd)
                .append("0000\r\n")
            sb.append("LOCATION:Building A Room ").append(100 + (idx % 400)).append("\r\n")
            sb.append("DESCRIPTION:Synthetic benchmark payload for ICS subscription parsing\r\n")
            sb.append("END:VEVENT\r\n")
            idx++
        }
        sb.append("END:VCALENDAR\r\n")
        return sb.toString()
    }

    @Test
    fun parseFeedDispatchesToDefaultDispatcherOnAddAndRefreshButNotOnNotModifiedOrError() =
        runBlocking {
            val callerExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-caller") }
            val callerDispatcher = callerExecutor.asCoroutineDispatcher()
            val ioDispatcher = RecordingDispatcher("test-io")
            val defaultDispatcher = RecordingDispatcher("test-default-parser")
            val zoneProviderThreads = CopyOnWriteArrayList<String>()
            try {
                val client = FakeFeedClient()
                client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
                val manager =
                    createManager(
                        client = client,
                        ioDispatcher = ioDispatcher,
                        defaultDispatcher = defaultDispatcher,
                        zoneProvider = {
                            zoneProviderThreads += Thread.currentThread().name
                            ZoneId.of("Asia/Shanghai")
                        },
                    )

                val sub =
                    withContext(callerDispatcher) {
                        manager
                            .addSubscription(
                                rawUrl = "https://calendar.example.edu/holidays.ics",
                                title = "Holidays",
                                colorIndex = 0,
                                refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                                allowInsecureHttp = false,
                            ).getOrThrow()
                    }
                assertEquals(1, defaultDispatcher.dispatchCount.get())
                assertEquals(1, defaultDispatcher.executionThreadNames.size)
                assertTrue(defaultDispatcher.executionThreadNames.all { it.startsWith("test-default-parser") })
                assertEquals(1, zoneProviderThreads.size)
                assertTrue(zoneProviderThreads.all { it.startsWith("test-default-parser") })
                assertTrue(zoneProviderThreads.none { it.startsWith("test-caller") })

                // refreshOne with Success dispatches to defaultDispatcher off the caller thread
                client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v2\"", lastModified = null) }
                withContext(callerDispatcher) {
                    manager.refreshOne(sub.id)
                }
                assertEquals(2, defaultDispatcher.dispatchCount.get())
                assertEquals(2, zoneProviderThreads.size)
                assertTrue(zoneProviderThreads.all { it.startsWith("test-default-parser") })

                // NotModified (304) must not dispatch to defaultDispatcher
                client.handler = { IcsFetchResult.NotModified(etag = "\"v2\"", lastModified = null) }
                withContext(callerDispatcher) {
                    manager.refreshOne(sub.id)
                }
                assertEquals(2, defaultDispatcher.dispatchCount.get())

                // Fetch Error must not dispatch to defaultDispatcher
                client.handler = { IcsFetchResult.Error(IcsFetchErrorCode.NETWORK, "offline") }
                withContext(callerDispatcher) {
                    manager.refreshOne(sub.id)
                }
                assertEquals(2, defaultDispatcher.dispatchCount.get())

                // Invalid ICS payload dispatches to defaultDispatcher, records error, and retains cached events
                client.handler = { IcsFetchResult.Success("not a valid ics payload", etag = "\"v3\"", lastModified = null) }
                val invalidResult =
                    withContext(callerDispatcher) {
                        manager.refreshOne(sub.id)
                    }
                assertEquals(3, defaultDispatcher.dispatchCount.get())
                assertNotNull(invalidResult?.lastError)
                assertEquals(2, invalidResult?.eventCount)
                assertEquals(2, manager.enabledOverlayEvents().size)
            } finally {
                callerDispatcher.close()
                callerExecutor.shutdownNow()
                ioDispatcher.close()
                defaultDispatcher.close()
            }
        }

    @Test
    fun cancellingRefreshDuringDefaultDispatcherParsingClearsRefreshingIds() =
        runBlocking {
            val callerExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-caller-cancel") }
            val callerDispatcher = callerExecutor.asCoroutineDispatcher()
            val ioDispatcher = RecordingDispatcher("test-io-cancel")
            val blockEntered = CountDownLatch(1)
            val blockRelease = CountDownLatch(1)
            val blockingDefaultDispatcher =
                RecordingDispatcher("test-default-block") {
                    blockEntered.countDown()
                    blockRelease.await(5, TimeUnit.SECONDS)
                }
            try {
                val client = FakeFeedClient()
                client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
                val seedManager = createManager(client = client)
                val sub =
                    seedManager
                        .addSubscription(
                            rawUrl = "https://calendar.example.edu/cancel.ics",
                            title = "Cancel Test",
                            colorIndex = 1,
                            refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                            allowInsecureHttp = false,
                        ).getOrThrow()

                val manager =
                    createManager(
                        client = client,
                        ioDispatcher = ioDispatcher,
                        defaultDispatcher = blockingDefaultDispatcher,
                    )
                manager.ensureLoaded()
                val refreshJob =
                    launch(callerDispatcher) {
                        manager.refreshOne(sub.id)
                    }
                assertTrue(blockEntered.await(5, TimeUnit.SECONDS))
                assertTrue(
                    manager.state.value.refreshingIds
                        .contains(sub.id),
                )

                refreshJob.cancel()
                blockRelease.countDown()
                refreshJob.join()

                assertTrue(refreshJob.isCancelled)
                assertTrue(
                    manager.state.value.refreshingIds
                        .isEmpty(),
                )
            } finally {
                blockRelease.countDown()
                callerDispatcher.close()
                callerExecutor.shutdownNow()
                ioDispatcher.close()
                blockingDefaultDispatcher.close()
            }
        }

    @Test
    fun largeFeedRefreshOffloadsParsingFromCallerThread() =
        runBlocking {
            val largeIcs = buildLargeSyntheticIcs()
            val callerExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "fake-main") }
            val callerDispatcher = callerExecutor.asCoroutineDispatcher()
            val ioDispatcher = RecordingDispatcher("fake-io")
            val defaultDispatcher = RecordingDispatcher("fake-default")
            val parseThreads = CopyOnWriteArrayList<String>()
            try {
                val client = FakeFeedClient()
                client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
                val manager =
                    createManager(
                        client = client,
                        ioDispatcher = ioDispatcher,
                        defaultDispatcher = defaultDispatcher,
                        zoneProvider = {
                            parseThreads += Thread.currentThread().name
                            ZoneId.of("Asia/Shanghai")
                        },
                    )
                val sub =
                    withContext(callerDispatcher) {
                        manager
                            .addSubscription(
                                rawUrl = "https://calendar.example.edu/large.ics",
                                title = "Large Feed",
                                colorIndex = 0,
                                refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                                allowInsecureHttp = false,
                            ).getOrThrow()
                    }
                parseThreads.clear()

                client.handler = { IcsFetchResult.Success(largeIcs, etag = "\"v2\"", lastModified = null) }

                val refreshed =
                    withContext(callerDispatcher) {
                        manager.refreshOne(sub.id)
                    }

                assertNotNull(refreshed)
                assertTrue((refreshed?.eventCount ?: 0) > 10_000)
                assertEquals(2, defaultDispatcher.dispatchCount.get())
                assertEquals(1, parseThreads.size)
                assertTrue(parseThreads.first().startsWith("fake-default"))
                assertFalse(parseThreads.first().startsWith("fake-main"))
            } finally {
                callerDispatcher.close()
                callerExecutor.shutdownNow()
                ioDispatcher.close()
                defaultDispatcher.close()
            }
        }
}
