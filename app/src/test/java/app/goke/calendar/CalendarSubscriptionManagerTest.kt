package app.goke.calendar

import app.goke.core.agenda.Agenda
import app.goke.core.agenda.EventItem
import app.goke.core.model.Snapshot
import app.goke.core.subscription.CalendarSubscription
import app.goke.core.subscription.SubscriptionRefreshInterval
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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

    private fun createManager(client: IcsFeedClient): CalendarSubscriptionManager =
        CalendarSubscriptionManager(
            context = null,
            store = CalendarSubscriptionStore(File(tempDir, "calendar_subscriptions.json")),
            scope = scope,
            client = client,
            ioDispatcher = Dispatchers.Unconfined,
            clock = { fakeNow.get() },
            zoneProvider = { ZoneId.of("Asia/Shanghai") },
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
}
