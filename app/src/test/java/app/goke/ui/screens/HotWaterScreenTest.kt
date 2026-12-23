package app.goke.ui.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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
        GokeApp::class.java
            .getDeclaredField("hotWater")
            .apply { isAccessible = true }
            .set(app, adapter)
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
            setHotWater(app, original)
        }
    }

    private class FakeHotWaterAdapter(
        initialState: HotWaterState,
        private val onFetchOrders: suspend (all: Boolean, pageIndex: Int) -> HotWaterApiResult<HotWaterOrderPage> = { _, _ ->
            HotWaterApiResult.Ok(HotWaterOrderPage(emptyList()))
        },
    ) : HotWaterAdapter {
        private val _state = MutableStateFlow(initialState)
        override val isSupported: Boolean = true
        override val state: StateFlow<HotWaterState> = _state

        override fun hydrate() = Unit

        override suspend fun ensureHydrated() = Unit

        override suspend fun sendSmsCode(phone: String): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun loginWithPassword(
            phone: String,
            password: String,
        ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun loginWithSms(
            phone: String,
            code: String,
        ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun bindWithUserId(
            userId: String,
            uuid: String,
        ): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override fun unbind() = Unit

        override fun updateArrearsConfig(
            enabled: Boolean,
            thresholdYuan: Int,
        ) = Unit

        override fun updateShowerNotifyEnabled(enabled: Boolean) = Unit

        override fun cachedShowerRecords(): List<HotWaterShowerRecord> = emptyList()

        override suspend fun refreshStatusAndCheckArrears(probeBle: Boolean): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)

        override suspend fun fetchOrders(
            all: Boolean,
            pageIndex: Int,
        ): HotWaterApiResult<HotWaterOrderPage> = onFetchOrders(all, pageIndex)

        override suspend fun toggleValve(): HotWaterOpResult = HotWaterOpResult(ok = false, phase = _state.value.phase)
    }
}
