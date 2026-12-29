package app.goke.ui.screens

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.HotWaterAdapter
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.hotwater.HotWaterApiResult
import app.goke.hotwater.HotWaterConfig
import app.goke.hotwater.HotWaterErrorCode
import app.goke.hotwater.HotWaterOpResult
import app.goke.hotwater.HotWaterOrder
import app.goke.hotwater.HotWaterOrderPage
import app.goke.hotwater.HotWaterPhase
import app.goke.hotwater.HotWaterShowerRecord
import app.goke.hotwater.HotWaterState
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalNowClock
import app.goke.ui.LocalNowOverride
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.LocalTabVisible
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class HotWaterScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun mountScreen(
        app: GokeApp,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        val lightSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    content()
                }
            }
        }
    }

    private fun setHotWater(
        app: GokeApp,
        adapter: HotWaterAdapter,
    ) {
        app.setHotWaterForTest(adapter)
    }

    @Test
    fun hotWaterScreenShowsSingleBlePermissionBannerWhenErrorCodeIsNoBlePermission() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val fake =
            FakeHotWaterAdapter(
                initialState =
                    HotWaterState(
                        isBound = true,
                        userIdMasked = "138****0000",
                        config = HotWaterConfig(houseName = "紫荆2号楼", dormitoryNo = "408", machineSn = "HW-8899"),
                        phase = HotWaterPhase.ERROR,
                        errorCode = HotWaterErrorCode.NO_BLE_PERMISSION,
                        canUseAmount = 1234,
                    ),
            )
        setHotWater(app, fake)
        try {
            mountScreen(app) { HotWaterScreen(onBack = {}) }
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_ble_perm_title)).assertIsDisplayed()
            rule.onAllNodesWithText(app.getString(R.string.hotwater_ble_perm_grant)).assertCountEquals(1)
            rule.onAllNodesWithText(app.getString(R.string.hotwater_err_no_ble_perm)).assertCountEquals(0)
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterScreenPreservesOtherErrorBannersWhenBlePermissionMissing() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val fake =
            FakeHotWaterAdapter(
                initialState =
                    HotWaterState(
                        isBound = true,
                        userIdMasked = "138****0000",
                        config = HotWaterConfig(houseName = "紫荆2号楼", dormitoryNo = "408", machineSn = "HW-8899"),
                        phase = HotWaterPhase.ERROR,
                        errorCode = HotWaterErrorCode.NETWORK_ERROR,
                        canUseAmount = 1234,
                    ),
            )
        setHotWater(app, fake)
        try {
            mountScreen(app) { HotWaterScreen(onBack = {}) }
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_ble_perm_title)).assertIsDisplayed()
            rule.onAllNodesWithText(app.getString(R.string.hotwater_ble_perm_grant)).assertCountEquals(1)
            rule.onNodeWithText(app.getString(R.string.hotwater_err_network)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.error_banner_retry)).assertIsDisplayed()
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterBillsScreenUsesDistinctCurrentTabLabelAndShowsRetryablePaginationError() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val page1Orders =
            listOf(
                HotWaterOrder(
                    orderId = "ORD-1001",
                    usePrice = "1.50",
                    status = 0,
                    createTime = "2026-12-20 21:00",
                    payTime = "",
                ),
                HotWaterOrder(
                    orderId = "ORD-1002",
                    usePrice = "2.20",
                    status = 0,
                    createTime = "2026-12-21 21:30",
                    payTime = "",
                ),
            )
        val page2Orders =
            listOf(
                HotWaterOrder(
                    orderId = "ORD-1003",
                    usePrice = "1.80",
                    status = 0,
                    createTime = "2026-12-22 22:00",
                    payTime = "",
                ),
            )
        var page2Attempts = 0
        val requestedPages = mutableListOf<Int>()
        val fake =
            FakeHotWaterAdapter(
                initialState = HotWaterState(isBound = true),
                onFetchOrders = { _, pageIndex ->
                    requestedPages.add(pageIndex)
                    when (pageIndex) {
                        1 -> {
                            HotWaterApiResult.Ok(HotWaterOrderPage(orders = page1Orders, totalAmount = 5.50, hasMore = true))
                        }

                        2 -> {
                            page2Attempts++
                            if (page2Attempts == 1) {
                                HotWaterApiResult.Err(HotWaterErrorCode.NETWORK_ERROR)
                            } else {
                                HotWaterApiResult.Ok(HotWaterOrderPage(orders = page2Orders, totalAmount = 5.50, hasMore = false))
                            }
                        }

                        else -> {
                            HotWaterApiResult.Ok(HotWaterOrderPage(orders = emptyList(), hasMore = false))
                        }
                    }
                },
            )
        setHotWater(app, fake)
        app.hotWaterBillsCache.clear()
        try {
            mountScreen(app) { HotWaterBillsScreen(onBack = {}) }
            rule.waitForIdle()

            // Screen title and first tab label are distinct
            rule.onAllNodesWithText(app.getString(R.string.hotwater_bills_title)).assertCountEquals(1)
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_current)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_all)).assertIsDisplayed()
            rule.onNodeWithText("2026-12-20 21:00").assertIsDisplayed()
            rule.onNodeWithText("2026-12-21 21:30").assertIsDisplayed()

            // Trigger page 2 load, which fails
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_load_more)).performScrollTo().performClick()
            rule.waitForIdle()

            // Page 1 items preserved, inline error banner + Retry displayed
            rule.onNodeWithText("2026-12-20 21:00").assertIsDisplayed()
            rule.onNodeWithText("2026-12-21 21:30").assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.hotwater_err_network)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_retry)).assertIsDisplayed()

            // Retry fetches page 2 again and appends order 3 without duplicates
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_retry)).performClick()
            rule.waitForIdle()

            assertEquals(listOf(1, 2, 2), requestedPages)
            rule.onNodeWithText("2026-12-20 21:00").assertIsDisplayed()
            rule.onNodeWithText("2026-12-21 21:30").assertIsDisplayed()
            rule.onNodeWithText("2026-12-22 22:00").assertIsDisplayed()
            rule.onAllNodesWithText(app.getString(R.string.hotwater_err_network)).assertCountEquals(0)
        } finally {
            app.hotWaterBillsCache.clear()
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterBillsScreenShowsPartialSummaryWhenHasMoreWithoutTotalCountAndExactOtherwise() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val page1Orders =
            listOf(
                HotWaterOrder("ORD-2001", "1.50", 0, "2026-12-20 21:00", ""),
                HotWaterOrder("ORD-2002", "2.20", 0, "2026-12-21 21:30", ""),
            )
        val page2Orders =
            listOf(
                HotWaterOrder("ORD-2003", "1.80", 0, "2026-12-22 22:00", ""),
            )
        val fake =
            FakeHotWaterAdapter(
                initialState = HotWaterState(isBound = true),
                onFetchOrders = { _, pageIndex ->
                    if (pageIndex == 1) {
                        HotWaterApiResult.Ok(
                            HotWaterOrderPage(orders = page1Orders, totalAmount = 5.50, hasMore = true, totalCount = null),
                        )
                    } else {
                        HotWaterApiResult.Ok(
                            HotWaterOrderPage(orders = page2Orders, totalAmount = 5.50, hasMore = false, totalCount = null),
                        )
                    }
                },
            )
        setHotWater(app, fake)
        app.hotWaterBillsCache.clear()
        try {
            mountScreen(app) { HotWaterBillsScreen(onBack = {}) }
            rule.waitForIdle()

            // hasMore = true && totalCount == null -> qualified partial summary (2+)
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_summary_partial, 2, 5.50)).assertIsDisplayed()
            rule.onAllNodesWithText(app.getString(R.string.hotwater_bills_summary, 2, 5.50)).assertCountEquals(0)

            // Load page 2 with hasMore = false -> exact summary (3)
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_load_more)).performScrollTo().performClick()
            rule.waitForIdle()
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_summary, 3, 5.50)).assertIsDisplayed()
        } finally {
            app.hotWaterBillsCache.clear()
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterBillsScreenShowsExactSummaryWhenTotalCountProvidedWithHasMore() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val page1Orders =
            listOf(
                HotWaterOrder("ORD-2101", "1.50", 0, "2026-12-20 21:00", ""),
                HotWaterOrder("ORD-2102", "2.20", 0, "2026-12-21 21:30", ""),
            )
        val fake =
            FakeHotWaterAdapter(
                initialState = HotWaterState(isBound = true),
                onFetchOrders = { _, _ ->
                    HotWaterApiResult.Ok(
                        HotWaterOrderPage(orders = page1Orders, totalAmount = 19.80, hasMore = true, totalCount = 12),
                    )
                },
            )
        setHotWater(app, fake)
        app.hotWaterBillsCache.clear()
        try {
            mountScreen(app) { HotWaterBillsScreen(onBack = {}) }
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_bills_summary, 12, 19.80)).assertIsDisplayed()
            rule.onAllNodesWithText(app.getString(R.string.hotwater_bills_summary_partial, 2, 19.80)).assertCountEquals(0)
        } finally {
            app.hotWaterBillsCache.clear()
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterBillsScreenShowsLoadingLabelWhileLoadingMore() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val page1Orders =
            listOf(
                HotWaterOrder("ORD-3001", "1.50", 0, "2026-12-20 21:00", ""),
            )
        val page2Orders =
            listOf(
                HotWaterOrder("ORD-3002", "2.00", 0, "2026-12-21 21:00", ""),
            )
        val page2Deferred = CompletableDeferred<HotWaterApiResult<HotWaterOrderPage>>()
        val fake =
            FakeHotWaterAdapter(
                initialState = HotWaterState(isBound = true),
                onFetchOrders = { _, pageIndex ->
                    if (pageIndex == 1) {
                        HotWaterApiResult.Ok(HotWaterOrderPage(orders = page1Orders, totalAmount = 3.50, hasMore = true))
                    } else {
                        page2Deferred.await()
                    }
                },
            )
        setHotWater(app, fake)
        app.hotWaterBillsCache.clear()
        try {
            mountScreen(app) { HotWaterBillsScreen(onBack = {}) }
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_bills_load_more)).performScrollTo().performClick()
            rule.waitForIdle()

            // While page 2 is in-flight, loading label is shown instead of static load-more label
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_loading_more)).assertIsDisplayed()
            rule.onAllNodesWithText(app.getString(R.string.hotwater_bills_load_more)).assertCountEquals(0)

            page2Deferred.complete(
                HotWaterApiResult.Ok(HotWaterOrderPage(orders = page2Orders, totalAmount = 3.50, hasMore = false)),
            )
            rule.waitForIdle()

            rule.onNodeWithText("2026-12-21 21:00").assertIsDisplayed()
            rule.onAllNodesWithText(app.getString(R.string.hotwater_bills_loading_more)).assertCountEquals(0)
        } finally {
            app.hotWaterBillsCache.clear()
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterBillsScreenPullToRefreshUpdatesLocalRecordsAndRetriesFailedRefreshAsPageOne() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val page1Orders =
            listOf(
                HotWaterOrder("ORD-4001", "1.03", 0, "2026-12-20 21:00:05", ""),
                HotWaterOrder("ORD-4002", "2.20", 0, "2026-12-21 21:30:00", ""),
            )
        var showerRecords: List<HotWaterShowerRecord> = emptyList()
        var page1Calls = 0
        val requestedPages = mutableListOf<Int>()
        val fake =
            FakeHotWaterAdapter(
                initialState = HotWaterState(isBound = true),
                onFetchOrders = { _, pageIndex ->
                    requestedPages.add(pageIndex)
                    if (pageIndex == 1) {
                        page1Calls++
                        when (page1Calls) {
                            1 -> HotWaterApiResult.Ok(HotWaterOrderPage(orders = page1Orders, totalAmount = 5.50, hasMore = true))
                            2 -> HotWaterApiResult.Err(HotWaterErrorCode.NETWORK_ERROR)
                            else -> HotWaterApiResult.Ok(HotWaterOrderPage(orders = page1Orders, totalAmount = 5.50, hasMore = true))
                        }
                    } else {
                        HotWaterApiResult.Ok(HotWaterOrderPage(orders = emptyList(), hasMore = false))
                    }
                },
                onCachedShowerRecords = { showerRecords },
            )
        setHotWater(app, fake)
        app.hotWaterBillsCache.clear()
        try {
            mountScreen(app) { HotWaterBillsScreen(onBack = {}) }
            rule.waitForIdle()
            assertEquals(listOf(1), requestedPages)

            // Add a local shower record matching ORD-4001 before pull-to-refresh
            showerRecords =
                listOf(
                    HotWaterShowerRecord(
                        consumeId = 1L,
                        startTime = "2026-12-20 21:00:04",
                        endTime = "2026-12-20 21:05:04",
                        durationSec = 300L,
                        useAmount = 42,
                        costYuan = 1.03,
                        liters = 42.0,
                    ),
                )

            // Pull down to trigger refresh, which fails on call #2 while hasMore == true
            rule.onRoot().performTouchInput { swipeDown(startY = 250f, endY = 950f) }
            rule.waitForIdle()

            assertEquals(listOf(1, 1), requestedPages)
            // Cached/loaded bills stay visible alongside inline retryable error banner
            rule.onNodeWithText("2026-12-20 21:00:05").assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.hotwater_err_network)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_retry)).assertIsDisplayed()

            // Retrying the failed refresh must replay page 1 (append = false), NOT page 2
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_retry)).performClick()
            rule.waitForIdle()

            assertEquals(listOf(1, 1, 1), requestedPages)
            rule.onAllNodesWithText(app.getString(R.string.hotwater_err_network)).assertCountEquals(0)
            // Updated local shower record duration is now reflected on ORD-4001
            rule.onNodeWithText("用时 5 分钟 · 约 42.0 L").assertIsDisplayed()
        } finally {
            app.hotWaterBillsCache.clear()
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterBillsScreenHydratesOfflineCacheToleratesCorruptJsonAndClearsOnUnbind() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val cachedOrders =
            listOf(
                HotWaterOrder("ORD-5001", "1.50", 0, "2026-12-20 21:00", ""),
                HotWaterOrder("ORD-5002", "2.00", 0, "2026-12-21 21:00", ""),
            )
        app.hotWaterBillsCache.clear()
        // Corrupt cache entry should safely return null
        app.getSharedPreferences("hotwater_bills_cache", Context.MODE_PRIVATE).edit {
            putString("current_page1", "{corrupt-json")
        }
        assertNull(app.hotWaterBillsCache.read(all = false))

        // Seed valid page-1 cache for offline open
        app.hotWaterBillsCache.write(
            all = false,
            page = HotWaterOrderPage(orders = cachedOrders, totalAmount = 8.50, hasMore = true),
            cachedAtMs = 1_700_000_000_000L,
        )
        val requestedPages = mutableListOf<Int>()
        val fake =
            FakeHotWaterAdapter(
                initialState = HotWaterState(isBound = true, userIdMasked = "138****0000"),
                onFetchOrders = { _, pageIndex ->
                    requestedPages.add(pageIndex)
                    HotWaterApiResult.Err(HotWaterErrorCode.NETWORK_ERROR)
                },
            )
        setHotWater(app, fake)
        try {
            mountScreen(app) { HotWaterBillsScreen(onBack = {}) }
            rule.waitForIdle()

            // Offline open shows cached page-1 bills + partial summary + retryable inline banner
            rule.onNodeWithText("2026-12-20 21:00").assertIsDisplayed()
            rule.onNodeWithText("2026-12-21 21:00").assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_summary_partial, 2, 8.50)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.hotwater_err_network)).assertIsDisplayed()

            // Tapping retry replays page 1
            rule.onNodeWithText(app.getString(R.string.hotwater_bills_retry)).performClick()
            rule.waitForIdle()
            assertEquals(listOf(1, 1), requestedPages)
        } finally {
            app.hotWaterBillsCache.clear()
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterScreenUnbindClearsCachedBills() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val cachedOrders =
            listOf(
                HotWaterOrder("ORD-6001", "1.50", 0, "2026-12-20 21:00", ""),
            )
        app.hotWaterBillsCache.write(all = false, page = HotWaterOrderPage(orders = cachedOrders, totalAmount = 1.50, hasMore = false))
        app.hotWaterBillsCache.write(all = true, page = HotWaterOrderPage(orders = cachedOrders, totalAmount = 1.50, hasMore = false))
        val boundFake =
            FakeHotWaterAdapter(
                initialState =
                    HotWaterState(
                        isBound = true,
                        userIdMasked = "138****0000",
                        config = HotWaterConfig(houseName = "紫荆2号楼", dormitoryNo = "408", machineSn = "HW-8899"),
                        phase = HotWaterPhase.IDLE,
                    ),
            )
        setHotWater(app, boundFake)
        try {
            mountScreen(app) { HotWaterScreen(onBack = {}) }
            rule.waitForIdle()

            rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(app.getString(R.string.hotwater_unbind)))
            rule.onNodeWithText(app.getString(R.string.hotwater_unbind)).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(app.getString(R.string.hotwater_unbind_confirm_action)).performClick()
            rule.waitForIdle()

            assertNull(app.hotWaterBillsCache.read(all = false))
            assertNull(app.hotWaterBillsCache.read(all = true))
        } finally {
            app.hotWaterBillsCache.clear()
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterScreenPausesClockInCreatedAndRefreshesOnStarted() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val boundFake =
            FakeHotWaterAdapter(
                initialState =
                    HotWaterState(
                        isBound = true,
                        userIdMasked = "138****0000",
                        config = HotWaterConfig(houseName = "紫荆2号楼", dormitoryNo = "408", machineSn = "HW-8899"),
                        phase = HotWaterPhase.IDLE,
                        canUseAmount = 1234,
                    ),
            )
        setHotWater(app, boundFake)

        val lifecycleOwner =
            object : LifecycleOwner {
                val registry = LifecycleRegistry.createUnsafe(this)
                override val lifecycle: Lifecycle get() = registry
            }
        lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED

        val fakeClock = AtomicReference(LocalDateTime.of(LocalDate.of(2026, 11, 30), LocalTime.of(11, 59, 30)))
        val clockReads = AtomicInteger(0)
        val visibleState = mutableStateOf(true)

        try {
            mountScreen(app) {
                CompositionLocalProvider(
                    LocalLifecycleOwner provides lifecycleOwner,
                    LocalTabVisible provides visibleState,
                    LocalNowClock provides {
                        clockReads.incrementAndGet()
                        fakeClock.get()
                    },
                ) {
                    HotWaterScreen(onBack = {})
                }
            }
            rule.waitForIdle()

            // Initially off-hours (11:59:30 -> next window 12:00)
            rule.onNodeWithText(app.getString(R.string.hotwater_supply_off_next, "12:00")).assertIsDisplayed()

            // Move to CREATED: 30s polling must stop (zero clock reads while backgrounded)
            rule.runOnUiThread { lifecycleOwner.registry.currentState = Lifecycle.State.CREATED }
            rule.waitForIdle()
            val readsAtStop = clockReads.get()

            fakeClock.set(LocalDateTime.of(LocalDate.of(2026, 11, 30), LocalTime.of(12, 5, 0)))
            rule.mainClock.advanceTimeBy(90_000L)
            rule.waitForIdle()

            assertEquals("No 30s clock ticks should execute while CREATED", readsAtStop, clockReads.get())
            rule.onNodeWithText(app.getString(R.string.hotwater_supply_off_next, "12:00")).assertIsDisplayed()

            // Return to STARTED: immediately catches up and updates supply badge to 1h55m remaining
            rule.runOnUiThread { lifecycleOwner.registry.currentState = Lifecycle.State.STARTED }
            rule.waitForIdle()

            assertTrue("Clock should be read immediately on STARTED", clockReads.get() > readsAtStop)
            rule.onNodeWithText(app.getString(R.string.hotwater_supply_on_hour_min, 1, 55)).assertIsDisplayed()

            // Background again across midnight into winter season (2026-12-01)
            rule.runOnUiThread { lifecycleOwner.registry.currentState = Lifecycle.State.CREATED }
            rule.waitForIdle()
            val readsBeforeMidnight = clockReads.get()

            fakeClock.set(LocalDateTime.of(LocalDate.of(2026, 12, 1), LocalTime.of(0, 0, 30)))
            rule.mainClock.advanceTimeBy(60_000L)
            rule.waitForIdle()
            assertEquals("No clock reads while CREATED across midnight", readsBeforeMidnight, clockReads.get())

            rule.runOnUiThread { lifecycleOwner.registry.currentState = Lifecycle.State.STARTED }
            rule.waitForIdle()
            assertTrue("Clock should refresh immediately on STARTED after midnight", clockReads.get() > readsBeforeMidnight)
            rule.onNodeWithText(app.getString(R.string.hotwater_supply_off_next, "07:00")).assertIsDisplayed()
            rule
                .onNodeWithText(
                    app.getString(R.string.hotwater_supply_schedule_winter_line, "07:00–08:30 · 12:00–14:00 · 17:30–24:00"),
                ).assertIsDisplayed()
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterScreenZeroRootRecompositionOnTicksAndFreshOffHoursValveTap() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val boundFake =
            FakeHotWaterAdapter(
                initialState =
                    HotWaterState(
                        isBound = true,
                        userIdMasked = "138****0000",
                        config = HotWaterConfig(houseName = "紫荆2号楼", dormitoryNo = "408", machineSn = "HW-8899"),
                        phase = HotWaterPhase.IDLE,
                        canUseAmount = 1234,
                    ),
            )
        setHotWater(app, boundFake)

        val baseDate = LocalDate.of(2026, 9, 7)
        val fakeNow = mutableStateOf(LocalDateTime.of(baseDate, LocalTime.of(10, 0, 0)))
        val fakeClock = AtomicReference(fakeNow.value)
        val counts = mutableMapOf<String, Int>()

        try {
            mountScreen(app) {
                CompositionLocalProvider(
                    LocalNowOverride provides fakeNow,
                    LocalNowClock provides { fakeClock.get() },
                    LocalRecompositionCounter provides { key ->
                        counts[key] = (counts[key] ?: 0) + 1
                    },
                ) {
                    HotWaterScreen(onBack = {})
                }
            }
            rule.waitForIdle()

            val rootBaseline = counts["HotWaterScreen"] ?: 0
            val tagBaseline = counts["HotWaterSupplyStatusTag"] ?: 0
            val summaryBaseline = counts["HotWaterScheduleSummaryText"] ?: 0
            assertTrue("HotWaterScreen should compose initially", rootBaseline > 0)
            assertTrue("HotWaterSupplyStatusTag should compose initially", tagBaseline > 0)
            assertTrue("HotWaterScheduleSummaryText should compose initially", summaryBaseline > 0)

            // Same-state off-hours 30s ticks: zero recompositions anywhere
            repeat(3) {
                fakeNow.value = fakeNow.value.plusSeconds(30)
                rule.waitForIdle()
            }
            assertEquals("HotWaterScreen root must not recompose on off-hours ticks", rootBaseline, counts["HotWaterScreen"] ?: 0)
            assertEquals("Supply tag must not recompose when HotWaterSupplyState is unchanged", tagBaseline, counts["HotWaterSupplyStatusTag"] ?: 0)
            assertEquals("Schedule summary must not recompose on same-day ticks", summaryBaseline, counts["HotWaterScheduleSummaryText"] ?: 0)

            // Enter active supply window and tick minutes: only SupplyStatusTag recomposes, never root or schedule summary
            fakeNow.value = LocalDateTime.of(baseDate, LocalTime.of(12, 0, 0))
            rule.waitForIdle()
            fakeNow.value = LocalDateTime.of(baseDate, LocalTime.of(12, 1, 0))
            rule.waitForIdle()

            assertEquals("HotWaterScreen root must not recompose on supply-window ticks", rootBaseline, counts["HotWaterScreen"] ?: 0)
            assertEquals("Schedule summary must not recompose on supply-window ticks", summaryBaseline, counts["HotWaterScheduleSummaryText"] ?: 0)
            assertTrue("Supply tag must recompose when remaining minutes change", (counts["HotWaterSupplyStatusTag"] ?: 0) > tagBaseline)
            rule.onNodeWithText(app.getString(R.string.hotwater_supply_on_hour_min, 1, 59)).assertIsDisplayed()

            // Edge case: nowState still shows supplying (13:59:45), but real clock just crossed window end (14:00:05).
            // Tapping open valve must evaluate fresh clock and show off-hours dialog with next window (17:30).
            fakeNow.value = LocalDateTime.of(baseDate, LocalTime.of(13, 59, 45))
            rule.waitForIdle()
            fakeClock.set(LocalDateTime.of(baseDate, LocalTime.of(14, 0, 5)))

            rule.onNodeWithText(app.getString(R.string.hotwater_valve_open_btn)).performClick()
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_off_hours_title)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.hotwater_off_hours_body, "17:30", "17:30–24:00")).assertIsDisplayed()
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterScreenRetriesFailedSendSmsCodeWithEmptySmsCodeAndDisablesWhenPhoneCleared() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        var attempts = 0
        val fake =
            FakeHotWaterAdapter(
                initialState =
                    HotWaterState(
                        isBound = false,
                        config = HotWaterConfig(phone = "13800138000"),
                    ),
                onSendSmsCode = { _, updateState ->
                    attempts++
                    if (attempts == 1) {
                        updateState { it.copy(errorCode = HotWaterErrorCode.NETWORK_ERROR, errorDetail = "timeout") }
                        HotWaterOpResult(ok = false, phase = HotWaterPhase.UNBOUND, errorCode = HotWaterErrorCode.NETWORK_ERROR)
                    } else {
                        updateState { it.copy(errorCode = HotWaterErrorCode.NONE, errorDetail = "") }
                        HotWaterOpResult(ok = true, phase = HotWaterPhase.UNBOUND)
                    }
                },
            )
        setHotWater(app, fake)
        try {
            mountScreen(app) { HotWaterScreen(onBack = {}) }
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_mode_sms)).performClick()
            rule.waitForIdle()

            // Send SMS fails while smsCode is empty; Retry must stay enabled
            rule.onNodeWithText(app.getString(R.string.hotwater_send_sms)).performClick()
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_err_network)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.error_banner_retry)).assertIsDisplayed().assertIsEnabled()

            // Clearing phone disables Retry; restoring phone re-enables Retry
            rule.onNodeWithContentDescription(app.getString(R.string.hotwater_phone_label)).performTextReplacement("")
            rule.waitForIdle()
            rule.onNodeWithText(app.getString(R.string.error_banner_retry)).assertIsNotEnabled()

            rule.onNodeWithContentDescription(app.getString(R.string.hotwater_phone_label)).performTextReplacement("13800138000")
            rule.waitForIdle()
            rule.onNodeWithText(app.getString(R.string.error_banner_retry)).assertIsEnabled()

            // Clicking Retry re-invokes sendSmsCode (not loginWithSms) and marks smsSent on success
            rule.onNodeWithText(app.getString(R.string.error_banner_retry)).performClick()
            rule.waitForIdle()

            assertEquals(listOf("sendSmsCode:13800138000", "sendSmsCode:13800138000"), fake.bindCalls)
            rule.onAllNodesWithText(app.getString(R.string.hotwater_err_network)).assertCountEquals(0)
            rule.onNodeWithText(app.getString(R.string.hotwater_sms_sent)).assertIsDisplayed()
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterScreenRetriesFailedLoginWithSmsAction() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        var attempts = 0
        val fake =
            FakeHotWaterAdapter(
                initialState =
                    HotWaterState(
                        isBound = false,
                        config = HotWaterConfig(phone = "13800138000"),
                    ),
                onLoginWithSms = { _, _, updateState ->
                    attempts++
                    if (attempts == 1) {
                        updateState { it.copy(errorCode = HotWaterErrorCode.NETWORK_ERROR, errorDetail = "login fail") }
                        HotWaterOpResult(ok = false, phase = HotWaterPhase.UNBOUND, errorCode = HotWaterErrorCode.NETWORK_ERROR)
                    } else {
                        updateState { it.copy(errorCode = HotWaterErrorCode.NONE, errorDetail = "") }
                        HotWaterOpResult(ok = true, phase = HotWaterPhase.UNBOUND)
                    }
                },
            )
        setHotWater(app, fake)
        try {
            mountScreen(app) { HotWaterScreen(onBack = {}) }
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_mode_sms)).performClick()
            rule.waitForIdle()

            rule.onNodeWithContentDescription(app.getString(R.string.hotwater_sms_code_label)).performTextReplacement("123456")
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_bind_submit)).performClick()
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_err_network)).assertIsDisplayed()
            rule.onNodeWithText(app.getString(R.string.error_banner_retry)).assertIsEnabled().performClick()
            rule.waitForIdle()

            assertEquals(
                listOf("loginWithSms:13800138000:123456", "loginWithSms:13800138000:123456"),
                fake.bindCalls,
            )
            rule.onAllNodesWithText(app.getString(R.string.hotwater_err_network)).assertCountEquals(0)
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterScreenHidesStaleBindErrorWhenSwitchingBindMode() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val fake =
            FakeHotWaterAdapter(
                initialState =
                    HotWaterState(
                        isBound = false,
                        config = HotWaterConfig(phone = "13800138000"),
                    ),
                onSendSmsCode = { _, updateState ->
                    updateState { it.copy(errorCode = HotWaterErrorCode.NETWORK_ERROR, errorDetail = "timeout") }
                    HotWaterOpResult(ok = false, phase = HotWaterPhase.UNBOUND, errorCode = HotWaterErrorCode.NETWORK_ERROR)
                },
            )
        setHotWater(app, fake)
        try {
            mountScreen(app) { HotWaterScreen(onBack = {}) }
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_mode_sms)).performClick()
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_send_sms)).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(app.getString(R.string.hotwater_err_network)).assertIsDisplayed()

            // Switching bindMode hides the stale error banner
            rule.onNodeWithText(app.getString(R.string.hotwater_mode_password)).performClick()
            rule.waitForIdle()
            rule.onAllNodesWithText(app.getString(R.string.hotwater_err_network)).assertCountEquals(0)

            // Switching back to SMS keeps the stale error hidden until a new action runs
            rule.onNodeWithText(app.getString(R.string.hotwater_mode_sms)).performClick()
            rule.waitForIdle()
            rule.onAllNodesWithText(app.getString(R.string.hotwater_err_network)).assertCountEquals(0)
        } finally {
            setHotWater(app, original)
        }
    }

    @Test
    fun hotWaterScreenResetsSmsSentWhenPhoneChanges() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val original = app.hotWater
        val fake =
            FakeHotWaterAdapter(
                initialState =
                    HotWaterState(
                        isBound = false,
                        config = HotWaterConfig(phone = "13800138000"),
                    ),
                onSendSmsCode = { _, _ ->
                    HotWaterOpResult(ok = true, phase = HotWaterPhase.UNBOUND)
                },
            )
        setHotWater(app, fake)
        try {
            mountScreen(app) { HotWaterScreen(onBack = {}) }
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_mode_sms)).performClick()
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_send_sms)).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(app.getString(R.string.hotwater_sms_sent)).assertIsDisplayed()

            // Editing phone in SMS mode resets smsSent
            rule.onNodeWithContentDescription(app.getString(R.string.hotwater_phone_label)).performTextReplacement("13900139000")
            rule.waitForIdle()
            rule.onNodeWithText(app.getString(R.string.hotwater_send_sms)).assertIsDisplayed()
            rule.onAllNodesWithText(app.getString(R.string.hotwater_sms_sent)).assertCountEquals(0)

            // Send again, then edit phone in PASSWORD mode -> smsSent must also reset
            rule.onNodeWithText(app.getString(R.string.hotwater_send_sms)).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(app.getString(R.string.hotwater_sms_sent)).assertIsDisplayed()

            rule.onNodeWithText(app.getString(R.string.hotwater_mode_password)).performClick()
            rule.waitForIdle()
            rule.onNodeWithContentDescription(app.getString(R.string.hotwater_phone_label)).performTextReplacement("13700137000")
            rule.waitForIdle()

            rule.onNodeWithText(app.getString(R.string.hotwater_mode_sms)).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(app.getString(R.string.hotwater_send_sms)).assertIsDisplayed()
            rule.onAllNodesWithText(app.getString(R.string.hotwater_sms_sent)).assertCountEquals(0)
        } finally {
            setHotWater(app, original)
        }
    }

    private class FakeHotWaterAdapter(
        initialState: HotWaterState,
        private val onFetchOrders: suspend (all: Boolean, pageIndex: Int) -> HotWaterApiResult<HotWaterOrderPage> = { _, _ ->
            HotWaterApiResult.Ok(HotWaterOrderPage(emptyList()))
        },
        private val onCachedShowerRecords: () -> List<HotWaterShowerRecord> = { emptyList() },
        private val onSendSmsCode: suspend (phone: String, updateState: ((HotWaterState) -> HotWaterState) -> Unit) -> HotWaterOpResult =
            { _, _ -> HotWaterOpResult(ok = false, phase = HotWaterPhase.UNBOUND) },
        private val onLoginWithPassword: suspend (
            phone: String,
            password: String,
            updateState: ((HotWaterState) -> HotWaterState) -> Unit,
        ) -> HotWaterOpResult = { _, _, _ -> HotWaterOpResult(ok = false, phase = HotWaterPhase.UNBOUND) },
        private val onLoginWithSms: suspend (
            phone: String,
            code: String,
            updateState: ((HotWaterState) -> HotWaterState) -> Unit,
        ) -> HotWaterOpResult = { _, _, _ -> HotWaterOpResult(ok = false, phase = HotWaterPhase.UNBOUND) },
        private val onBindWithUserId: suspend (
            userId: String,
            uuid: String,
            updateState: ((HotWaterState) -> HotWaterState) -> Unit,
        ) -> HotWaterOpResult = { _, _, _ -> HotWaterOpResult(ok = false, phase = HotWaterPhase.UNBOUND) },
    ) : HotWaterAdapter {
        private val _state = MutableStateFlow(initialState)
        val bindCalls = mutableListOf<String>()
        override val isSupported: Boolean = true
        override val state: StateFlow<HotWaterState> = _state

        private fun updateState(transform: (HotWaterState) -> HotWaterState) {
            _state.value = transform(_state.value)
        }

        override fun hydrate() = Unit

        override suspend fun ensureHydrated() = Unit

        override suspend fun sendSmsCode(phone: String): HotWaterOpResult {
            bindCalls.add("sendSmsCode:$phone")
            return onSendSmsCode(phone, ::updateState)
        }

        override suspend fun loginWithPassword(
            phone: String,
            password: String,
        ): HotWaterOpResult {
            bindCalls.add("loginWithPassword:$phone")
            return onLoginWithPassword(phone, password, ::updateState)
        }

        override suspend fun loginWithSms(
            phone: String,
            code: String,
        ): HotWaterOpResult {
            bindCalls.add("loginWithSms:$phone:$code")
            return onLoginWithSms(phone, code, ::updateState)
        }

        override suspend fun bindWithUserId(
            userId: String,
            uuid: String,
        ): HotWaterOpResult {
            bindCalls.add("bindWithUserId:$userId:$uuid")
            return onBindWithUserId(userId, uuid, ::updateState)
        }

        override fun unbind() = Unit

        override fun updateArrearsConfig(
            enabled: Boolean,
            thresholdYuan: Int,
        ) = Unit

        override fun updateShowerNotifyEnabled(enabled: Boolean) = Unit

        override fun cachedShowerRecords(): List<HotWaterShowerRecord> = onCachedShowerRecords()

        override suspend fun refreshStatusAndCheckArrears(probeBle: Boolean): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun fetchOrders(
            all: Boolean,
            pageIndex: Int,
        ): HotWaterApiResult<HotWaterOrderPage> = onFetchOrders(all, pageIndex)

        override suspend fun toggleValve(): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)
    }
}
