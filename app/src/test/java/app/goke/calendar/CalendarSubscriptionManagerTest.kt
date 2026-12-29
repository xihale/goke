package app.goke.calendar

import app.goke.core.agenda.Agenda
import app.goke.core.agenda.EventItem
import app.goke.core.model.Event
import app.goke.core.model.Snapshot
import app.goke.core.subscription.CalendarSubscription
import app.goke.core.subscription.IcsSubscriptionParser
import app.goke.core.subscription.SubscriptionRefreshInterval
import app.goke.core.util.MintJson
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
import kotlin.system.measureTimeMillis

class CalendarSubscriptionManagerTest {
    private lateinit var tempDir: File
    private lateinit var scope: CoroutineScope
    private val fakeNow = AtomicLong(1_760_000_000_000L)
    private val scheduleStates = mutableListOf<Int?>()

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

    private class CountingSubscriptionStore(
        file: File,
    ) : CalendarSubscriptionStore(file) {
        val saveCount = AtomicInteger(0)
        val metadataSaveCount = AtomicInteger(0)
        val eventSaveCount = AtomicInteger(0)
        val eventDeleteCount = AtomicInteger(0)
        val savedEventSubscriptionIds = CopyOnWriteArrayList<String>()
        val deletedEventSubscriptionIds = CopyOnWriteArrayList<String>()

        override fun save(payload: CalendarSubscriptionStorePayload) {
            saveCount.incrementAndGet()
            super.save(payload)
        }

        override fun saveMetadata(subscriptions: List<CalendarSubscription>) {
            saveCount.incrementAndGet()
            metadataSaveCount.incrementAndGet()
            super.saveMetadata(subscriptions)
        }

        override fun saveSubscriptionEvents(
            subscriptionId: String,
            events: List<Event>,
        ) {
            eventSaveCount.incrementAndGet()
            savedEventSubscriptionIds += subscriptionId
            super.saveSubscriptionEvents(subscriptionId, events)
        }

        override fun deleteSubscriptionEvents(subscriptionId: String) {
            eventDeleteCount.incrementAndGet()
            deletedEventSubscriptionIds += subscriptionId
            super.deleteSubscriptionEvents(subscriptionId)
        }

        fun resetCounts() {
            saveCount.set(0)
            metadataSaveCount.set(0)
            eventSaveCount.set(0)
            eventDeleteCount.set(0)
            savedEventSubscriptionIds.clear()
            deletedEventSubscriptionIds.clear()
        }
    }

    private fun buildLargeIcs(
        feedIndex: Int,
        eventCount: Int,
    ): String =
        buildString {
            appendLine("BEGIN:VCALENDAR")
            appendLine("VERSION:2.0")
            appendLine("PRODID:-//Goke Bench//EN")
            appendLine("X-WR-CALNAME:Feed $feedIndex")
            for (i in 1..eventCount) {
                val day = ((i - 1) % 28) + 1
                val dayStr = day.toString().padStart(2, '0')
                appendLine("BEGIN:VEVENT")
                appendLine("UID:feed-$feedIndex-event-$i@test")
                appendLine("SUMMARY:Feed $feedIndex Event $i")
                appendLine("DTSTART:202610${dayStr}T090000")
                appendLine("DTEND:202610${dayStr}T100000")
                appendLine("END:VEVENT")
            }
            appendLine("END:VCALENDAR")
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
        store: CalendarSubscriptionStore = CalendarSubscriptionStore(File(tempDir, "calendar_subscriptions.json")),
        ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        defaultDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        zoneProvider: () -> ZoneId = { ZoneId.of("Asia/Shanghai") },
    ): CalendarSubscriptionManager =
        CalendarSubscriptionManager(
            context = null,
            store = store,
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
            val saveOutcome = result.getOrThrow()
            val sub = saveOutcome.subscription
            assertTrue(saveOutcome.refreshOutcome is SubscriptionRefreshOutcome.Updated)
            assertNull(saveOutcome.refreshError)
            assertEquals("https://calendar.example.edu/holidays.ics", sub.url)
            assertEquals("School Holidays", sub.title)
            assertEquals(2, sub.eventCount)
            assertEquals("\"v1\"", sub.etag)
            assertNull(sub.lastError)
            assertEquals(12, scheduleStates.last())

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
            assertTrue(allowed.getOrThrow().subscription.allowInsecureHttp)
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
                    .subscription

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
                    .subscription

            client.handler = { IcsFetchResult.Error(IcsFetchErrorCode.HTTP_STATUS, "503") }
            fakeNow.addAndGet(10_000L)
            val outcome = manager.refreshOne(sub.id)
            assertTrue(outcome is SubscriptionRefreshOutcome.Failed)
            val failedOutcome = outcome as SubscriptionRefreshOutcome.Failed
            assertTrue(failedOutcome.errorMessage.contains("503"))
            assertEquals(failedOutcome.errorMessage, failedOutcome.subscription.lastError)
            assertEquals(2, failedOutcome.subscription.eventCount)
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
                    .subscription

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

    @Test
    fun enabledOverlayEventsMemoizesListReferenceUntilStateChanges() =
        runBlocking {
            val client = FakeFeedClient()
            client.handler = {
                IcsFetchResult.Success(
                    body = sampleIcs,
                    etag = "\"v-memo\"",
                    lastModified = null,
                )
            }
            val manager = createManager(client)
            val sub =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/holidays.ics",
                        title = "School Holidays",
                        colorIndex = 4,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription

            val first = manager.enabledOverlayEvents()
            val second = manager.enabledOverlayEvents()
            assertEquals(2, first.size)
            assertSame(first, second)

            // Toggling enabled mutates CalendarSubscriptionsState and produces a fresh list
            manager.toggleEnabled(sub.id, enabled = false)
            val disabled = manager.enabledOverlayEvents()
            assertTrue(disabled.isEmpty())
            assertNotSame(first, disabled)
            assertSame(disabled, manager.enabledOverlayEvents())
        }

    @Test
    fun lazyStartupDefersDiskLoadAndScheduleCallbackUntilEnsureLoaded() =
        runBlocking {
            val storeFile = File(tempDir, "calendar_subscriptions.json")
            CalendarSubscriptionStore(storeFile).save(
                CalendarSubscriptionStorePayload(
                    subscriptions =
                        listOf(
                            CalendarSubscription(
                                id = "sub-1",
                                url = "https://calendar.example.edu/holidays.ics",
                                title = "Holidays",
                                enabled = true,
                                refreshInterval = SubscriptionRefreshInterval.HOURS_24,
                            ),
                        ),
                ),
            )
            val client = FakeFeedClient()
            val manager = createManager(client)

            assertTrue(
                "Constructing manager must not eagerly load subscriptions",
                manager.state.value.subscriptions
                    .isEmpty(),
            )
            assertTrue("Constructing manager must not invoke onScheduleChanged eagerly", scheduleStates.isEmpty())

            manager.ensureLoaded()
            assertEquals(1, manager.state.value.subscriptions.size)
            assertEquals(24, manager.state.value.minimumAutomaticIntervalHours)
            assertEquals(listOf<Int?>(24), scheduleStates)

            // Repeated ensureLoaded() is a no-op
            manager.ensureLoaded()
            assertEquals(listOf<Int?>(24), scheduleStates)
        }

    @Test
    fun scheduleCallbackSuppressedOnMetadataSavesAndTracksMinimumActiveInterval() =
        runBlocking {
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
            val manager = createManager(client)

            val sub12 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/12h.ics",
                        title = "Feed 12h",
                        colorIndex = 0,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            // Initial empty load -> null, adding 12h feed -> 12, refresh metadata save suppressed
            assertEquals(listOf<Int?>(null, 12), scheduleStates)
            scheduleStates.clear()

            // 304 Not Modified metadata save must not notify schedule callback
            client.handler = { IcsFetchResult.NotModified(etag = "\"v1\"", lastModified = null) }
            fakeNow.addAndGet(60_000L)
            manager.refreshAll(dueOnly = false)
            assertTrue(scheduleStates.isEmpty())

            // 200 Updated metadata save must not notify schedule callback
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v2\"", lastModified = null) }
            fakeNow.addAndGet(60_000L)
            manager.refreshOne(sub12.id)
            assertTrue(scheduleStates.isEmpty())

            // Fetch error metadata save must not notify schedule callback
            client.handler = { IcsFetchResult.Error(IcsFetchErrorCode.HTTP_STATUS, "503") }
            fakeNow.addAndGet(60_000L)
            manager.refreshOne(sub12.id)
            assertTrue(scheduleStates.isEmpty())

            // Non-interval update must not notify schedule callback
            manager.updateSubscription(
                id = sub12.id,
                rawUrl = sub12.url,
                title = "Feed 12h Renamed",
                colorIndex = 3,
                refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                allowInsecureHttp = false,
            )
            assertTrue(scheduleStates.isEmpty())

            // Adding a faster 6h subscription lowers minimum interval to 6
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = null, lastModified = null) }
            val sub6 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/6h.ics",
                        title = "Feed 6h",
                        colorIndex = 1,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_6,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            assertEquals(listOf<Int?>(6), scheduleStates)

            // Adding a slower 24h subscription keeps minimum interval at 6
            val sub24 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/24h.ics",
                        title = "Feed 24h",
                        colorIndex = 2,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_24,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            assertEquals(listOf<Int?>(6), scheduleStates)

            // Changing 6h subscription to MANUAL raises minimum interval back to 12
            manager.updateSubscription(
                id = sub6.id,
                rawUrl = sub6.url,
                title = sub6.title,
                colorIndex = sub6.colorIndex,
                refreshInterval = SubscriptionRefreshInterval.MANUAL,
                allowInsecureHttp = false,
            )
            assertEquals(listOf<Int?>(6, 12), scheduleStates)

            // Disabling 12h subscription raises minimum interval to 24
            manager.toggleEnabled(sub12.id, false)
            assertEquals(listOf<Int?>(6, 12, 24), scheduleStates)

            // Deleting 24h subscription leaves only MANUAL/disabled -> null
            manager.deleteSubscription(sub24.id)
            assertEquals(listOf<Int?>(6, 12, 24, null), scheduleStates)
        }

    @Test
    fun refreshAllDueOnlyWithRetryFailedRetriesOnlyEnabledAutomaticFailedFeeds() =
        runBlocking {
            val client = FakeFeedClient()
            val failUrls = mutableSetOf("https://calendar.example.edu/fail.ics", "https://calendar.example.edu/manual.ics", "https://calendar.example.edu/disabled.ics")
            client.handler = { req ->
                if (req.url in failUrls) {
                    IcsFetchResult.Error(IcsFetchErrorCode.NETWORK, "offline")
                } else {
                    IcsFetchResult.Success(sampleIcs, etag = "\"ok\"", lastModified = null)
                }
            }
            val manager = createManager(client)

            manager
                .addSubscription(
                    rawUrl = "https://calendar.example.edu/ok.ics",
                    title = "OK",
                    colorIndex = 0,
                    refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                    allowInsecureHttp = false,
                ).getOrThrow()
            val subFail =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/fail.ics",
                        title = "Fail",
                        colorIndex = 1,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            manager
                .addSubscription(
                    rawUrl = "https://calendar.example.edu/manual.ics",
                    title = "Manual",
                    colorIndex = 2,
                    refreshInterval = SubscriptionRefreshInterval.MANUAL,
                    allowInsecureHttp = false,
                ).getOrThrow()
            val subDisabled =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/disabled.ics",
                        title = "Disabled",
                        colorIndex = 3,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            manager.toggleEnabled(subDisabled.id, false)
            client.requests.clear()

            // 15 minutes later: nothing is due yet
            fakeNow.addAndGet(15 * 60 * 1000L)
            val withoutRetry = manager.refreshAll(dueOnly = true, retryFailed = false)
            assertEquals(SubscriptionRefreshSummary(0, 0, 0), withoutRetry)
            assertTrue(client.requests.isEmpty())

            // With retryFailed = true, only enabled automatic feed with lastError != null is retried
            failUrls.remove(subFail.url)
            val withRetry = manager.refreshAll(dueOnly = true, retryFailed = true)
            assertEquals(SubscriptionRefreshSummary(refreshedCount = 1, notModifiedCount = 0, failedCount = 0), withRetry)
            assertEquals(listOf(subFail.url), client.requests.map { it.url })
            assertNull(
                manager.state.value.subscriptions
                    .first { it.id == subFail.id }
                    .lastError,
            )

            // Once recovered, retryFailed = true skips it too
            client.requests.clear()
            val afterRecovery = manager.refreshAll(dueOnly = true, retryFailed = true)
            assertEquals(SubscriptionRefreshSummary(0, 0, 0), afterRecovery)
            assertTrue(client.requests.isEmpty())
        }

    @Test
    fun refreshAllRunsBoundedParallelFetchesWithSingleBatchedSave() =
        runBlocking {
            val feedCount = 8
            val eventsPerFeed = 50
            val latencyMs = 200L
            val icsByUrl =
                (1..feedCount).associate { i ->
                    "https://calendar.example.edu/feed-$i.ics" to buildLargeIcs(i, eventsPerFeed)
                }
            val inFlight = AtomicInteger(0)
            val maxConcurrent = AtomicInteger(0)
            val simulateLatency = AtomicInteger(0)
            val client =
                IcsFeedClient { url, _, _, _ ->
                    if (simulateLatency.get() > 0) {
                        val active = inFlight.incrementAndGet()
                        maxConcurrent.accumulateAndGet(active, ::maxOf)
                        try {
                            Thread.sleep(latencyMs)
                        } finally {
                            inFlight.decrementAndGet()
                        }
                    }
                    IcsFetchResult.Success(
                        body = icsByUrl.getValue(url),
                        etag = "\"etag-${fakeNow.get()}\"",
                        lastModified = null,
                    )
                }

            val store = CountingSubscriptionStore(File(tempDir, "calendar_subscriptions.json"))
            val manager = createManager(client = client, store = store, ioDispatcher = Dispatchers.IO)
            manager.ensureLoaded()
            for (i in 1..feedCount) {
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/feed-$i.ics",
                        title = "Feed $i",
                        colorIndex = i % 8,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
            }

            // Reset counters before measuring refreshAll
            store.saveCount.set(0)
            scheduleStates.clear()
            simulateLatency.set(1)
            fakeNow.addAndGet(60_000L)

            val elapsedMs =
                measureTimeMillis {
                    val summary = manager.refreshAll(dueOnly = false)
                    assertEquals(feedCount, summary.refreshedCount)
                    assertEquals(0, summary.notModifiedCount)
                    assertEquals(0, summary.failedCount)
                }

            assertTrue(
                "Expected parallel fetches (maxConcurrent=${maxConcurrent.get()})",
                maxConcurrent.get() in 2..CalendarSubscriptionManager.DEFAULT_MAX_CONCURRENT_REFRESHES,
            )
            assertTrue(
                "Expected parallel refreshAll to beat sequential time (elapsedMs=$elapsedMs)",
                elapsedMs < feedCount * latencyMs * 3 / 4,
            )
            assertEquals(1, store.saveCount.get())
            assertTrue("Expected zero redundant schedule callbacks during refreshAll", scheduleStates.isEmpty())
            assertEquals(feedCount * eventsPerFeed, manager.enabledOverlayEvents().size)
            assertFalse(manager.state.value.isRefreshingAll)
            assertTrue(
                manager.state.value.refreshingIds
                    .isEmpty(),
            )
        }

    @Test
    fun refreshAllMixedOutcomesProducesAccurateSummaryAndSingleSave() =
        runBlocking {
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
            val store = CountingSubscriptionStore(File(tempDir, "calendar_subscriptions.json"))
            val manager = createManager(client = client, store = store, ioDispatcher = Dispatchers.IO)
            manager.ensureLoaded()

            val subUpdate =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/update.ics",
                        title = "Update",
                        colorIndex = 0,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            val subNotMod =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/notmod.ics",
                        title = "NotMod",
                        colorIndex = 1,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            val subFail =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/fail.ics",
                        title = "Fail",
                        colorIndex = 2,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription

            store.saveCount.set(0)
            scheduleStates.clear()
            fakeNow.addAndGet(60_000L)
            client.handler = { req ->
                when (req.url) {
                    subUpdate.url -> IcsFetchResult.Success(sampleIcs, etag = "\"v2\"", lastModified = null)
                    subNotMod.url -> IcsFetchResult.NotModified(etag = "\"v1\"", lastModified = null)
                    else -> IcsFetchResult.Error(IcsFetchErrorCode.HTTP_STATUS, "500")
                }
            }

            val summary = manager.refreshAll(dueOnly = false)
            assertEquals(SubscriptionRefreshSummary(refreshedCount = 1, notModifiedCount = 1, failedCount = 1), summary)
            assertEquals(1, store.saveCount.get())
            assertTrue(scheduleStates.isEmpty())

            val subsById =
                manager.state.value.subscriptions
                    .associateBy { it.id }
            assertEquals("\"v2\"", subsById.getValue(subUpdate.id).etag)
            assertNull(subsById.getValue(subUpdate.id).lastError)
            assertEquals(fakeNow.get(), subsById.getValue(subNotMod.id).lastCheckedAt)
            assertNull(subsById.getValue(subNotMod.id).lastError)
            assertNotNull(subsById.getValue(subFail.id).lastError)
            assertEquals(2, subsById.getValue(subFail.id).eventCount)
        }

    @Test
    fun refreshAllSkipsDeletedAndUrlChangedSubscriptions() =
        runBlocking {
            val startedLatch = CountDownLatch(3)
            val releaseLatch = CountDownLatch(1)
            val blockInitialRefresh = AtomicInteger(0)

            val updatedUrl = "https://calendar.example.edu/feed-2-new.ics"
            val updatedIcs = sampleIcs.replace("Lab Seminar", "New URL Seminar")
            val staleIcs = sampleIcs.replace("Lab Seminar", "Stale Seminar")

            val client =
                IcsFeedClient { url, _, _, _ ->
                    if (url == updatedUrl) {
                        IcsFetchResult.Success(updatedIcs, etag = "\"new-url\"", lastModified = null)
                    } else if (blockInitialRefresh.get() > 0) {
                        startedLatch.countDown()
                        assertTrue(releaseLatch.await(5, TimeUnit.SECONDS))
                        IcsFetchResult.Success(staleIcs, etag = "\"stale\"", lastModified = null)
                    } else {
                        IcsFetchResult.Success(sampleIcs, etag = "\"init\"", lastModified = null)
                    }
                }

            val store = CountingSubscriptionStore(File(tempDir, "calendar_subscriptions.json"))
            val manager = createManager(client = client, store = store, ioDispatcher = Dispatchers.IO)
            manager.ensureLoaded()

            val sub1 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/feed-1.ics",
                        title = "Feed 1",
                        colorIndex = 0,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            val sub2 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/feed-2.ics",
                        title = "Feed 2",
                        colorIndex = 1,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            val sub3 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/feed-3.ics",
                        title = "Feed 3",
                        colorIndex = 2,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription

            blockInitialRefresh.set(1)
            var summary: SubscriptionRefreshSummary? = null
            val refreshJob =
                launch(Dispatchers.Default) {
                    summary = manager.refreshAll(dueOnly = false)
                }

            assertTrue("All 3 fetches should start in parallel", startedLatch.await(5, TimeUnit.SECONDS))
            manager.deleteSubscription(sub1.id)
            manager
                .updateSubscription(
                    id = sub2.id,
                    rawUrl = updatedUrl,
                    title = "Feed 2 Updated",
                    colorIndex = 1,
                    refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                    allowInsecureHttp = false,
                ).getOrThrow()

            releaseLatch.countDown()
            refreshJob.join()

            assertEquals(SubscriptionRefreshSummary(refreshedCount = 1, notModifiedCount = 0, failedCount = 0), summary)
            val state = manager.state.value
            assertNull(state.subscriptions.firstOrNull { it.id == sub1.id })
            assertNull(state.eventsBySubscription[sub1.id])

            val afterSub2 = state.subscriptions.first { it.id == sub2.id }
            assertEquals(updatedUrl, afterSub2.url)
            assertEquals("\"new-url\"", afterSub2.etag)
            assertTrue(state.eventsBySubscription[sub2.id].orEmpty().any { it.title == "New URL Seminar" })

            val afterSub3 = state.subscriptions.first { it.id == sub3.id }
            assertEquals("\"stale\"", afterSub3.etag)
            assertTrue(state.eventsBySubscription[sub3.id].orEmpty().any { it.title == "Stale Seminar" })
        }

    @Test
    fun refreshAllCancellationClearsRefreshingFlags() =
        runBlocking {
            val startedLatch = CountDownLatch(2)
            val releaseLatch = CountDownLatch(1)
            val blockRefresh = AtomicInteger(0)

            val client =
                IcsFeedClient { _, _, _, _ ->
                    if (blockRefresh.get() > 0) {
                        startedLatch.countDown()
                        releaseLatch.await(5, TimeUnit.SECONDS)
                    }
                    IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null)
                }

            val manager = createManager(client = client, ioDispatcher = Dispatchers.IO)
            manager.ensureLoaded()
            manager
                .addSubscription(
                    rawUrl = "https://calendar.example.edu/cancel-1.ics",
                    title = "Cancel 1",
                    colorIndex = 0,
                    refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                    allowInsecureHttp = false,
                ).getOrThrow()
            manager
                .addSubscription(
                    rawUrl = "https://calendar.example.edu/cancel-2.ics",
                    title = "Cancel 2",
                    colorIndex = 1,
                    refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                    allowInsecureHttp = false,
                ).getOrThrow()

            blockRefresh.set(1)
            val job: Job =
                launch(Dispatchers.Default) {
                    manager.refreshAll(dueOnly = false)
                }
            assertTrue(startedLatch.await(5, TimeUnit.SECONDS))
            assertTrue(manager.state.value.isRefreshingAll)
            assertTrue(
                manager.state.value.refreshingIds
                    .isNotEmpty(),
            )

            job.cancel()
            releaseLatch.countDown()
            job.join()

            assertFalse(manager.state.value.isRefreshingAll)
            assertTrue(
                manager.state.value.refreshingIds
                    .isEmpty(),
            )
        }

    @Test
    fun onScheduleChangedFiresOnlyOnInitialLoadAndStateTransitions() =
        runBlocking {
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
            val manager = createManager(client = client)
            manager.ensureLoaded()
            assertEquals(listOf<Int?>(null), scheduleStates)

            // Manual subscription does not change minimumAutomaticIntervalHours (still null)
            manager
                .addSubscription(
                    rawUrl = "https://calendar.example.edu/manual.ics",
                    title = "Manual",
                    colorIndex = 0,
                    refreshInterval = SubscriptionRefreshInterval.MANUAL,
                    allowInsecureHttp = false,
                ).getOrThrow()
            assertEquals(listOf<Int?>(null), scheduleStates)

            // Adding an automatic subscription transitions null -> 12 once (not again on its initial fetch)
            val autoSub =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/auto.ics",
                        title = "Auto",
                        colorIndex = 1,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            assertEquals(listOf<Int?>(null, 12), scheduleStates)

            // Subsequent refreshes do not re-trigger onScheduleChanged
            manager.refreshOne(autoSub.id)
            manager.refreshAll(dueOnly = false)
            assertEquals(listOf<Int?>(null, 12), scheduleStates)

            // Disabling the only automatic subscription transitions 12 -> null
            manager.toggleEnabled(autoSub.id, false)
            assertEquals(listOf<Int?>(null, 12, null), scheduleStates)

            // Deleting while already null does not emit a duplicate null
            manager.deleteSubscription(autoSub.id)
            assertEquals(listOf<Int?>(null, 12, null), scheduleStates)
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
                            .subscription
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
                assertTrue(invalidResult is SubscriptionRefreshOutcome.Failed)
                assertNotNull(invalidResult.subscriptionOrNull?.lastError)
                assertEquals(2, invalidResult.subscriptionOrNull?.eventCount)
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
                        .subscription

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
                            .subscription
                    }
                parseThreads.clear()

                client.handler = { IcsFetchResult.Success(largeIcs, etag = "\"v2\"", lastModified = null) }

                val refreshedOutcome =
                    withContext(callerDispatcher) {
                        manager.refreshOne(sub.id)
                    }

                assertTrue(refreshedOutcome is SubscriptionRefreshOutcome.Updated)
                val refreshed = refreshedOutcome.subscriptionOrNull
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

    @Test
    fun addSubscriptionPersistsAndPropagatesFailedInitialFetchOutcome() =
        runBlocking {
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Error(IcsFetchErrorCode.TIMEOUT, "timeout") }
            val manager = createManager(client)

            val result =
                manager.addSubscription(
                    rawUrl = "https://calendar.example.edu/offline.ics",
                    title = "Campus Feed",
                    colorIndex = 1,
                    refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                    allowInsecureHttp = false,
                )

            assertTrue(result.isSuccess)
            val saveOutcome = result.getOrThrow()
            assertTrue(saveOutcome.refreshOutcome is SubscriptionRefreshOutcome.Failed)
            val failed = saveOutcome.refreshOutcome as SubscriptionRefreshOutcome.Failed
            assertEquals(failed.errorMessage, saveOutcome.refreshError)
            assertEquals(failed.errorMessage, saveOutcome.subscription.lastError)
            assertEquals(1, manager.state.value.subscriptions.size)
            assertEquals(
                saveOutcome.subscription.id,
                manager.state.value.subscriptions
                    .first()
                    .id,
            )
        }

    @Test
    fun updateSubscriptionPropagatesFailedUrlChangeFetchAndRetainsCachedEvents() =
        runBlocking {
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
            val manager = createManager(client)

            val added =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/initial.ics",
                        title = "Initial",
                        colorIndex = 2,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            assertEquals(2, manager.enabledOverlayEvents().size)

            // Non-URL update does not trigger fetch and returns refreshOutcome == null
            val metaUpdate =
                manager
                    .updateSubscription(
                        id = added.id,
                        rawUrl = added.url,
                        title = "Renamed",
                        colorIndex = 4,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_6,
                        allowInsecureHttp = false,
                    ).getOrThrow()
            assertNull(metaUpdate.refreshOutcome)
            assertNull(metaUpdate.refreshError)
            assertEquals("Renamed", metaUpdate.subscription.title)

            // URL change with failing fetch persists new URL, retains cached events, and propagates failure
            client.handler = { IcsFetchResult.Error(IcsFetchErrorCode.HTTP_STATUS, "502") }
            val urlUpdate =
                manager
                    .updateSubscription(
                        id = added.id,
                        rawUrl = "https://calendar.example.edu/broken.ics",
                        title = "Renamed",
                        colorIndex = 4,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_6,
                        allowInsecureHttp = false,
                    ).getOrThrow()
            assertTrue(urlUpdate.refreshOutcome is SubscriptionRefreshOutcome.Failed)
            assertNotNull(urlUpdate.refreshError)
            assertTrue(urlUpdate.refreshError!!.contains("502"))
            assertEquals("https://calendar.example.edu/broken.ics", urlUpdate.subscription.url)
            assertEquals(urlUpdate.refreshError, urlUpdate.subscription.lastError)
            assertEquals(2, manager.enabledOverlayEvents().size)
        }

    @Test
    fun updateDeletedSubscriptionReturnsLocalizedNotFoundFailure() =
        runBlocking {
            val client = FakeFeedClient()
            val manager = createManager(client)

            val result =
                manager.updateSubscription(
                    id = "non-existent-id",
                    rawUrl = "https://calendar.example.edu/feed.ics",
                    title = "Ghost",
                    colorIndex = 0,
                    refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                    allowInsecureHttp = false,
                )

            assertTrue(result.isFailure)
            val err = result.exceptionOrNull()
            assertTrue(err is NoSuchElementException)
            assertEquals("未找到该订阅", err?.message)
        }

    @Test
    fun refreshOneReturnsTypedUpdatedNotModifiedFailedAndMissingOutcomes() =
        runBlocking {
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
            val manager = createManager(client)

            assertEquals(SubscriptionRefreshOutcome.Missing, manager.refreshOne("missing-id"))

            val sub =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/feed.ics",
                        title = "Feed",
                        colorIndex = 0,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription

            client.handler = { IcsFetchResult.NotModified(etag = "\"v1\"", lastModified = null) }
            val notMod = manager.refreshOne(sub.id)
            assertTrue(notMod is SubscriptionRefreshOutcome.NotModified)
            assertNull(notMod.subscriptionOrNull?.lastError)

            client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v2\"", lastModified = null) }
            val updated = manager.refreshOne(sub.id)
            assertTrue(updated is SubscriptionRefreshOutcome.Updated)
            assertEquals("\"v2\"", updated.subscriptionOrNull?.etag)

            client.handler = { IcsFetchResult.Error(IcsFetchErrorCode.NETWORK, "offline") }
            val failed = manager.refreshOne(sub.id)
            assertTrue(failed is SubscriptionRefreshOutcome.Failed)
            assertTrue((failed as SubscriptionRefreshOutcome.Failed).errorMessage.isNotBlank())
            assertEquals(2, manager.enabledOverlayEvents().size)
        }

    @Test
    fun refreshSummaryHasFailuresReflectsNonZeroFailedCount() {
        assertFalse(SubscriptionRefreshSummary(refreshedCount = 2, notModifiedCount = 1, failedCount = 0).hasFailures)
        assertTrue(SubscriptionRefreshSummary(refreshedCount = 1, notModifiedCount = 0, failedCount = 1).hasFailures)
        assertTrue(SubscriptionRefreshSummary(refreshedCount = 0, notModifiedCount = 0, failedCount = 2).hasFailures)
    }

    @Test
    fun metadataOnlyMutationsDoNotRewritePerFeedEventFiles() =
        runBlocking {
            val storeFile = File(tempDir, "calendar_subscriptions.json")
            val store = CountingSubscriptionStore(storeFile)
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
            val manager = createManager(client = client, store = store)

            val sub1 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/feed-1.ics",
                        title = "Feed 1",
                        colorIndex = 0,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            val sub2 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/feed-2.ics",
                        title = "Feed 2",
                        colorIndex = 1,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            val sub3 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/feed-3.ics",
                        title = "Feed 3",
                        colorIndex = 2,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription

            val eventFiles = listOf(sub1.id, sub2.id, sub3.id).map { store.eventCacheFile(it) }
            val sentinelTime = 1_700_000_000_000L
            for (f in eventFiles) {
                assertTrue("Expected per-feed event cache file to exist: $f", f.exists())
                assertTrue(f.setLastModified(sentinelTime))
            }
            val originalBytesByFile = eventFiles.associateWith { it.readBytes() }
            store.resetCounts()

            // 1. toggleEnabled must write only metadata
            manager.toggleEnabled(sub1.id, false)
            assertEquals(1, store.metadataSaveCount.get())
            assertEquals(0, store.eventSaveCount.get())

            // 2. updateSubscription with unchanged colorIndex must write only metadata
            manager
                .updateSubscription(
                    id = sub2.id,
                    rawUrl = sub2.url,
                    title = "Feed 2 Renamed",
                    colorIndex = sub2.colorIndex,
                    refreshInterval = SubscriptionRefreshInterval.HOURS_24,
                    allowInsecureHttp = false,
                ).getOrThrow()
            assertEquals(2, store.metadataSaveCount.get())
            assertEquals(0, store.eventSaveCount.get())

            // 3. refreshOne returning 304 NotModified must write only metadata
            client.handler = { IcsFetchResult.NotModified(etag = "\"v1\"", lastModified = null) }
            fakeNow.addAndGet(60_000L)
            assertTrue(manager.refreshOne(sub2.id) is SubscriptionRefreshOutcome.NotModified)
            assertEquals(3, store.metadataSaveCount.get())
            assertEquals(0, store.eventSaveCount.get())

            // 4. refreshOne returning Failed must write only metadata
            client.handler = { IcsFetchResult.Error(IcsFetchErrorCode.HTTP_STATUS, "503") }
            fakeNow.addAndGet(60_000L)
            assertTrue(manager.refreshOne(sub3.id) is SubscriptionRefreshOutcome.Failed)
            assertEquals(4, store.metadataSaveCount.get())
            assertEquals(0, store.eventSaveCount.get())

            // 5. refreshAll returning only NotModified and Failed must write only metadata
            client.handler = { req ->
                if (req.url == sub2.url) {
                    IcsFetchResult.NotModified(etag = "\"v1\"", lastModified = null)
                } else {
                    IcsFetchResult.Error(IcsFetchErrorCode.NETWORK, "offline")
                }
            }
            fakeNow.addAndGet(60_000L)
            val summary = manager.refreshAll(dueOnly = false)
            assertEquals(SubscriptionRefreshSummary(refreshedCount = 0, notModifiedCount = 1, failedCount = 1), summary)
            assertEquals(5, store.metadataSaveCount.get())
            assertEquals(0, store.eventSaveCount.get())

            // 6. Initial addSubscription with failing fetch writes only metadata (zero event files)
            client.handler = { IcsFetchResult.Error(IcsFetchErrorCode.TIMEOUT, "timeout") }
            val failedAdd =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/offline.ics",
                        title = "Offline",
                        colorIndex = 3,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
            assertEquals(0, store.eventSaveCount.get())
            assertFalse(store.eventCacheFile(failedAdd.subscription.id).exists())

            // Verify zero event cache files were touched
            for (f in eventFiles) {
                assertEquals("Event cache file should not have been rewritten: $f", sentinelTime, f.lastModified())
                assertTrue(originalBytesByFile.getValue(f).contentEquals(f.readBytes()))
            }

            // Verify index file contains zero inline events
            val indexJson = storeFile.readText(Charsets.UTF_8)
            assertFalse("Index file must not embed eventsBySubscription", indexJson.contains("eventsBySubscription"))
            assertFalse("Index file must not serialize cached event summaries", indexJson.contains("Lab Seminar"))
        }

    @Test
    fun refreshAllSingleUpdatedFeedRewritesOnlyModifiedFeedCacheFile() =
        runBlocking {
            val storeFile = File(tempDir, "calendar_subscriptions.json")
            val store = CountingSubscriptionStore(storeFile)
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
            val manager = createManager(client = client, store = store)

            val sub1 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/u1.ics",
                        title = "Feed 1",
                        colorIndex = 0,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            val sub2 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/u2.ics",
                        title = "Feed 2",
                        colorIndex = 1,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            val sub3 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/u3.ics",
                        title = "Feed 3",
                        colorIndex = 2,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription

            val f1 = store.eventCacheFile(sub1.id)
            val f2 = store.eventCacheFile(sub2.id)
            val f3 = store.eventCacheFile(sub3.id)
            val sentinelTime = 1_700_000_000_000L
            assertTrue(f1.setLastModified(sentinelTime))
            assertTrue(f2.setLastModified(sentinelTime))
            assertTrue(f3.setLastModified(sentinelTime))
            store.resetCounts()

            val updatedIcs = sampleIcs.replace("Lab Seminar", "Updated Lab Seminar")
            client.handler = { req ->
                when (req.url) {
                    sub1.url -> IcsFetchResult.Success(updatedIcs, etag = "\"v2\"", lastModified = null)
                    sub2.url -> IcsFetchResult.NotModified(etag = "\"v1\"", lastModified = null)
                    else -> IcsFetchResult.Error(IcsFetchErrorCode.HTTP_STATUS, "502")
                }
            }
            fakeNow.addAndGet(60_000L)
            val summary = manager.refreshAll(dueOnly = false)
            assertEquals(SubscriptionRefreshSummary(refreshedCount = 1, notModifiedCount = 1, failedCount = 1), summary)
            assertEquals(1, store.metadataSaveCount.get())
            assertEquals(1, store.eventSaveCount.get())
            assertEquals(listOf(sub1.id), store.savedEventSubscriptionIds.toList())
            assertTrue("Updated feed file must be rewritten", f1.lastModified() > sentinelTime)
            assertEquals("NotModified feed file must remain untouched", sentinelTime, f2.lastModified())
            assertEquals("Failed feed file must remain untouched", sentinelTime, f3.lastModified())

            // Reload from disk and verify all 3 feeds' cached events are intact
            val reloaded = createManager(client = client, store = CalendarSubscriptionStore(storeFile))
            reloaded.ensureLoaded()
            assertTrue(
                reloaded.state.value.eventsBySubscription[sub1.id]
                    .orEmpty()
                    .any { it.title == "Updated Lab Seminar" },
            )
            assertTrue(
                reloaded.state.value.eventsBySubscription[sub2.id]
                    .orEmpty()
                    .any { it.title == "Lab Seminar" },
            )
            assertTrue(
                reloaded.state.value.eventsBySubscription[sub3.id]
                    .orEmpty()
                    .any { it.title == "Lab Seminar" },
            )
        }

    @Test
    fun updateSubscriptionColorChangeRewritesOnlyTargetFeedFile() =
        runBlocking {
            val storeFile = File(tempDir, "calendar_subscriptions.json")
            val store = CountingSubscriptionStore(storeFile)
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
            val manager = createManager(client = client, store = store)

            val sub1 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/c1.ics",
                        title = "Feed 1",
                        colorIndex = 1,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            val sub2 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/c2.ics",
                        title = "Feed 2",
                        colorIndex = 2,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription

            val f1 = store.eventCacheFile(sub1.id)
            val f2 = store.eventCacheFile(sub2.id)
            val sentinelTime = 1_700_000_000_000L
            assertTrue(f1.setLastModified(sentinelTime))
            assertTrue(f2.setLastModified(sentinelTime))
            store.resetCounts()

            manager
                .updateSubscription(
                    id = sub1.id,
                    rawUrl = sub1.url,
                    title = sub1.title,
                    colorIndex = 5,
                    refreshInterval = sub1.refreshInterval,
                    allowInsecureHttp = false,
                ).getOrThrow()

            assertEquals(1, store.metadataSaveCount.get())
            assertEquals(1, store.eventSaveCount.get())
            assertEquals(listOf(sub1.id), store.savedEventSubscriptionIds.toList())
            assertTrue(f1.lastModified() > sentinelTime)
            assertEquals(sentinelTime, f2.lastModified())

            val reloaded = createManager(client = client, store = CalendarSubscriptionStore(storeFile))
            reloaded.ensureLoaded()
            assertTrue(
                reloaded.state.value.eventsBySubscription[sub1.id]
                    .orEmpty()
                    .all { it.colorIndex == 5 },
            )
            assertTrue(
                reloaded.state.value.eventsBySubscription[sub2.id]
                    .orEmpty()
                    .all { it.colorIndex == 2 },
            )
        }

    @Test
    fun deleteSubscriptionRemovesOnlyDeletedEventFileAndLoadPrunesOrphans() =
        runBlocking {
            val storeFile = File(tempDir, "calendar_subscriptions.json")
            val store = CountingSubscriptionStore(storeFile)
            val client = FakeFeedClient()
            client.handler = { IcsFetchResult.Success(sampleIcs, etag = "\"v1\"", lastModified = null) }
            val manager = createManager(client = client, store = store)

            val sub1 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/d1.ics",
                        title = "Feed 1",
                        colorIndex = 0,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription
            val sub2 =
                manager
                    .addSubscription(
                        rawUrl = "https://calendar.example.edu/d2.ics",
                        title = "Feed 2",
                        colorIndex = 1,
                        refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                        allowInsecureHttp = false,
                    ).getOrThrow()
                    .subscription

            val f1 = store.eventCacheFile(sub1.id)
            val f2 = store.eventCacheFile(sub2.id)
            val sentinelTime = 1_700_000_000_000L
            assertTrue(f2.setLastModified(sentinelTime))
            store.resetCounts()

            manager.deleteSubscription(sub1.id)
            assertEquals(1, store.metadataSaveCount.get())
            assertEquals(0, store.eventSaveCount.get())
            assertEquals(1, store.eventDeleteCount.get())
            assertEquals(listOf(sub1.id), store.deletedEventSubscriptionIds.toList())
            assertFalse("Deleted feed cache file must be removed", f1.exists())
            assertTrue("Remaining feed cache file must stay intact", f2.exists())
            assertEquals(sentinelTime, f2.lastModified())

            // Plant orphaned files in calendar_subscription_events/ and verify load() cleans them up
            val orphanJson = File(store.eventsDir, "feed_orphan.json").apply { writeText("[]", Charsets.UTF_8) }
            val orphanTmp = File(store.eventsDir, "feed_orphan.json.tmp").apply { writeText("[]", Charsets.UTF_8) }
            assertTrue(orphanJson.exists())
            assertTrue(orphanTmp.exists())

            val reloaded = CalendarSubscriptionStore(storeFile).load()
            assertFalse("Orphaned cache file must be pruned on load", orphanJson.exists())
            assertFalse("Orphaned temp file must be pruned on load", orphanTmp.exists())
            assertTrue(f2.exists())
            assertEquals(listOf(sub2.id), reloaded.subscriptions.map { it.id })
            assertEquals(2, reloaded.eventsBySubscription[sub2.id]?.size)
        }

    @Test
    fun legacyMonolithicFileMigratesToSplitStorageWithZeroDataLoss() =
        runBlocking {
            val storeFile = File(tempDir, "calendar_subscriptions.json")
            val sub1Id = "sub/one:alpha?1"
            val sub2Id = "../sub two\\beta"
            val zone = ZoneId.of("Asia/Shanghai")
            val events1 =
                IcsSubscriptionParser
                    .parseFeed(
                        subscriptionId = sub1Id,
                        colorIndex = 1,
                        icsText = sampleIcs,
                        nowMillis = fakeNow.get(),
                        targetZone = zone,
                    ).value!!
                    .events
            val events2 =
                IcsSubscriptionParser
                    .parseFeed(
                        subscriptionId = sub2Id,
                        colorIndex = 4,
                        icsText = sampleIcs.replace("Lab Seminar", "Design Review"),
                        nowMillis = fakeNow.get(),
                        targetZone = zone,
                    ).value!!
                    .events

            val sub1 =
                CalendarSubscription(
                    id = sub1Id,
                    url = "https://calendar.example.edu/legacy-1.ics",
                    title = "Legacy One",
                    colorIndex = 1,
                    enabled = true,
                    refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                    eventCount = events1.size,
                )
            val sub2 =
                CalendarSubscription(
                    id = sub2Id,
                    url = "https://calendar.example.edu/legacy-2.ics",
                    title = "Legacy Two",
                    colorIndex = 4,
                    enabled = true,
                    refreshInterval = SubscriptionRefreshInterval.HOURS_24,
                    eventCount = events2.size,
                )
            val legacyPayload =
                CalendarSubscriptionStorePayload(
                    subscriptions = listOf(sub1, sub2),
                    eventsBySubscription =
                        mapOf(
                            sub1Id to events1,
                            sub2Id to events2,
                            "stale-removed-id" to events1,
                        ),
                )

            // Write pre-existing monolithic JSON directly to disk
            storeFile.writeText(
                MintJson.encodeToString(CalendarSubscriptionStorePayload.serializer(), legacyPayload),
                Charsets.UTF_8,
            )
            assertTrue(storeFile.readText(Charsets.UTF_8).contains("eventsBySubscription"))

            val expectedOverlays =
                CalendarSubscriptionsState(
                    subscriptions = listOf(sub1, sub2),
                    eventsBySubscription = mapOf(sub1Id to events1, sub2Id to events2),
                ).enabledOverlayEvents

            val store = CalendarSubscriptionStore(storeFile)
            val manager = createManager(client = FakeFeedClient(), store = store)
            manager.ensureLoaded()

            // Verify exact data parity
            assertEquals(listOf(sub1, sub2), manager.state.value.subscriptions)
            assertEquals(events1, manager.state.value.eventsBySubscription[sub1Id])
            assertEquals(events2, manager.state.value.eventsBySubscription[sub2Id])
            assertNull(manager.state.value.eventsBySubscription["stale-removed-id"])
            assertEquals(expectedOverlays, manager.enabledOverlayEvents())

            // Verify index was rewritten without inline events and per-feed cache files were created safely
            val migratedIndex = storeFile.readText(Charsets.UTF_8)
            assertFalse("Migrated index must not contain eventsBySubscription", migratedIndex.contains("eventsBySubscription"))
            val f1 = store.eventCacheFile(sub1Id)
            val f2 = store.eventCacheFile(sub2Id)
            assertTrue(f1.exists())
            assertTrue(f2.exists())
            assertEquals(store.eventsDir, f1.parentFile)
            assertEquals(store.eventsDir, f2.parentFile)
            assertFalse(store.eventCacheFile("stale-removed-id").exists())

            // Reload a second time from the migrated split storage and verify identical state
            val reloadedManager = createManager(client = FakeFeedClient(), store = CalendarSubscriptionStore(storeFile))
            reloadedManager.ensureLoaded()
            assertEquals(expectedOverlays, reloadedManager.enabledOverlayEvents())
        }

    @Test
    fun benchmarkMetadataToggleAndNotModifiedPollVsMonolithicBaseline() =
        runBlocking {
            val feedCount = 6
            val eventsPerFeed = 250
            val iterations = 10

            val icsByUrl =
                (1..feedCount).associate { i ->
                    "https://calendar.example.edu/bench-$i.ics" to buildLargeIcs(i, eventsPerFeed)
                }
            val client = FakeFeedClient()
            client.handler = { req ->
                IcsFetchResult.Success(
                    body = icsByUrl.getValue(req.url),
                    etag = "\"bench-v1\"",
                    lastModified = null,
                )
            }

            val splitFile = File(tempDir, "calendar_subscriptions.json")
            val splitStore = CountingSubscriptionStore(splitFile)
            val manager = createManager(client = client, store = splitStore)
            val subs =
                (1..feedCount).map { i ->
                    manager
                        .addSubscription(
                            rawUrl = "https://calendar.example.edu/bench-$i.ics",
                            title = "Bench Feed $i",
                            colorIndex = i % 8,
                            refreshInterval = SubscriptionRefreshInterval.HOURS_12,
                            allowInsecureHttp = false,
                        ).getOrThrow()
                        .subscription
                }

            val fullPayload =
                CalendarSubscriptionStorePayload(
                    subscriptions = manager.state.value.subscriptions,
                    eventsBySubscription = manager.state.value.eventsBySubscription,
                )

            // Warmup JIT for both monolithic and split paths
            client.handler = { IcsFetchResult.NotModified(etag = "\"bench-v1\"", lastModified = null) }
            MintJson.encodeToString(CalendarSubscriptionStorePayload.serializer(), fullPayload)
            manager.toggleEnabled(subs[0].id, enabled = false)
            manager.toggleEnabled(subs[0].id, enabled = true)

            // Monolithic baseline: serializing and atomically writing full payload on each mutation
            val baselineFile = File(tempDir, "monolithic_baseline.json")
            val baselineTmp = File(tempDir, "monolithic_baseline.json.tmp")
            var monolithicBytes = 0L
            val monolithicStartNs = System.nanoTime()
            repeat(iterations * 2) {
                val encoded = MintJson.encodeToString(CalendarSubscriptionStorePayload.serializer(), fullPayload)
                monolithicBytes += encoded.toByteArray(Charsets.UTF_8).size
                baselineTmp.writeText(encoded, Charsets.UTF_8)
                if (!baselineTmp.renameTo(baselineFile)) {
                    baselineFile.writeText(encoded, Charsets.UTF_8)
                    baselineTmp.delete()
                }
            }
            val monolithicElapsedNs = System.nanoTime() - monolithicStartNs

            // Split storage: 10 toggles + 10 304 NotModified refreshAll polls
            splitStore.resetCounts()
            var splitBytes = 0L
            val splitStartNs = System.nanoTime()
            for (i in 0 until iterations) {
                manager.toggleEnabled(subs[0].id, enabled = i % 2 == 0)
                splitBytes += splitFile.length()
            }
            for (i in 0 until iterations) {
                fakeNow.addAndGet(60_000L)
                val summary = manager.refreshAll(dueOnly = false)
                assertEquals(0, summary.refreshedCount)
                assertEquals(0, summary.failedCount)
                splitBytes += splitFile.length()
            }
            val splitElapsedNs = System.nanoTime() - splitStartNs

            assertEquals(iterations * 2, splitStore.metadataSaveCount.get())
            assertEquals(0, splitStore.eventSaveCount.get())
            assertTrue(
                "Expected split write bytes ($splitBytes) to be < 10% of monolithic ($monolithicBytes)",
                splitBytes * 10 < monolithicBytes,
            )
            assertTrue(
                "Expected split write elapsed (${splitElapsedNs / 1_000_000}ms) to be faster than monolithic (${monolithicElapsedNs / 1_000_000}ms)",
                splitElapsedNs < monolithicElapsedNs,
            )
            println(
                "[CalendarSubscriptionStore Bench] feeds=$feedCount events=${feedCount * eventsPerFeed} ops=${iterations * 2}: " +
                    "monolithic=${monolithicBytes}B (${monolithicElapsedNs / 1_000_000}ms) vs " +
                    "split=${splitBytes}B (${splitElapsedNs / 1_000_000}ms)",
            )
        }
}
