package app.goke.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.data.HotWaterBillCacheSnapshot
import app.goke.hotwater.HotWaterApiResult
import app.goke.hotwater.HotWaterErrorCode
import app.goke.hotwater.HotWaterMetrics
import app.goke.hotwater.HotWaterOrder
import app.goke.hotwater.HotWaterShowerRecord
import app.goke.notify.Notifications
import app.goke.ui.LocalApp
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintErrorBanner
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.Tag
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class HotWaterBillTab {
    CURRENT,
    ALL,
}

private enum class HotWaterBillsBodyState {
    LOADING,
    ERROR,
    EMPTY,
    LIST,
}

private data class BillRetryRequest(
    val pageIndex: Int,
    val append: Boolean,
)

private data class BillTabState(
    val loaded: Boolean = false,
    val attemptedInitialFetch: Boolean = false,
    val initialLoading: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val orders: List<HotWaterOrder> = emptyList(),
    val totalAmount: Double? = null,
    val totalCount: Int? = null,
    val hasMore: Boolean = false,
    val pageIndex: Int = 1,
    val error: HotWaterErrorCode? = null,
    val failedRequest: BillRetryRequest? = null,
) {
    val isBusy: Boolean get() = initialLoading || refreshing || loadingMore
}

private fun HotWaterBillCacheSnapshot.toHydratedTabState(): BillTabState =
    BillTabState(
        loaded = true,
        attemptedInitialFetch = false,
        orders = orders,
        totalAmount = totalAmount,
        totalCount = totalCount,
        hasMore = hasMore,
        pageIndex = 1,
    )

@Composable
fun HotWaterBillsScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(HotWaterBillTab.CURRENT) }
    var currentTab by remember {
        mutableStateOf(
            if (app.hotWater.state.value.isBound) {
                app.hotWaterBillsCache.read(all = false)?.toHydratedTabState() ?: BillTabState()
            } else {
                BillTabState()
            },
        )
    }
    var allTab by remember {
        mutableStateOf(
            if (app.hotWater.state.value.isBound) {
                app.hotWaterBillsCache.read(all = true)?.toHydratedTabState() ?: BillTabState()
            } else {
                BillTabState()
            },
        )
    }
    var localRecords by remember { mutableStateOf(app.hotWater.cachedShowerRecords()) }

    fun tabState(target: HotWaterBillTab): BillTabState = if (target == HotWaterBillTab.CURRENT) currentTab else allTab

    fun setTabState(
        target: HotWaterBillTab,
        value: BillTabState,
    ) {
        if (target == HotWaterBillTab.CURRENT) currentTab = value else allTab = value
    }

    suspend fun loadPage(
        target: HotWaterBillTab,
        pageIndex: Int,
        append: Boolean,
        isPullToRefresh: Boolean = false,
    ) {
        val prev = tabState(target)
        if (prev.isBusy) return
        setTabState(
            target,
            prev.copy(
                initialLoading = !append && !isPullToRefresh && prev.orders.isEmpty(),
                refreshing = isPullToRefresh,
                loadingMore = append,
                error = null,
            ),
        )
        val isAll = target == HotWaterBillTab.ALL
        when (val res = app.hotWater.fetchOrders(all = isAll, pageIndex = pageIndex)) {
            is HotWaterApiResult.Ok -> {
                val merged =
                    if (append) {
                        (prev.orders + res.value.orders).distinctBy { it.orderId }
                    } else {
                        res.value.orders
                    }
                if (pageIndex == 1 && !append) {
                    app.hotWaterBillsCache.write(all = isAll, page = res.value)
                }
                setTabState(
                    target,
                    BillTabState(
                        loaded = true,
                        attemptedInitialFetch = true,
                        initialLoading = false,
                        refreshing = false,
                        loadingMore = false,
                        orders = merged,
                        totalAmount = if (append) res.value.totalAmount ?: prev.totalAmount else res.value.totalAmount,
                        totalCount = if (append) res.value.totalCount ?: prev.totalCount else res.value.totalCount,
                        hasMore = res.value.hasMore,
                        pageIndex = pageIndex,
                        error = null,
                        failedRequest = null,
                    ),
                )
            }

            is HotWaterApiResult.Err -> {
                setTabState(
                    target,
                    prev.copy(
                        loaded = prev.loaded,
                        attemptedInitialFetch = true,
                        initialLoading = false,
                        refreshing = false,
                        loadingMore = false,
                        error = res.code,
                        failedRequest = BillRetryRequest(pageIndex = pageIndex, append = append),
                    ),
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { app.hotWater.ensureHydrated() }
        localRecords = app.hotWater.cachedShowerRecords()
    }

    LaunchedEffect(tab) {
        val st = tabState(tab)
        if (!st.attemptedInitialFetch && !st.isBusy) {
            localRecords = app.hotWater.cachedShowerRecords()
            loadPage(tab, pageIndex = 1, append = false)
        }
    }

    val active = tabState(tab)
    val tabOptions =
        listOf(
            HotWaterBillTab.CURRENT to stringResource(R.string.hotwater_bills_current),
            HotWaterBillTab.ALL to stringResource(R.string.hotwater_bills_all),
        )

    MintScreen(
        title = stringResource(R.string.hotwater_bills_title),
        onBack = onBack,
        onRefresh = {
            val targetTab = tab
            localRecords = app.hotWater.cachedShowerRecords()
            scope.launch {
                loadPage(targetTab, pageIndex = 1, append = false, isPullToRefresh = true)
            }
        },
        isRefreshing = active.refreshing,
        refreshEnabled = !active.isBusy,
    ) {
        val showSummary = currentTab.loaded && currentTab.orders.isNotEmpty() && tab == HotWaterBillTab.CURRENT
        val currentTabSummaryText =
            if (currentTab.loaded && currentTab.orders.isNotEmpty()) {
                val total =
                    currentTab.totalAmount
                        ?: currentTab.orders.sumOf { it.usePrice.toDoubleOrNull() ?: 0.0 }
                if (currentTab.totalCount != null || !currentTab.hasMore) {
                    stringResource(
                        R.string.hotwater_bills_summary,
                        currentTab.totalCount ?: currentTab.orders.size,
                        total,
                    )
                } else {
                    stringResource(
                        R.string.hotwater_bills_summary_partial,
                        currentTab.orders.size,
                        total,
                    )
                }
            } else {
                null
            }
        val cachedSummaryTextState = remember { mutableStateOf(currentTabSummaryText) }
        SideEffect {
            if (currentTabSummaryText != null) cachedSummaryTextState.value = currentTabSummaryText
        }
        val shownSummaryText = currentTabSummaryText ?: cachedSummaryTextState.value
        val bodyState =
            when {
                active.initialLoading && active.orders.isEmpty() -> HotWaterBillsBodyState.LOADING
                active.error != null && active.orders.isEmpty() -> HotWaterBillsBodyState.ERROR
                active.loaded && active.orders.isEmpty() -> HotWaterBillsBodyState.EMPTY
                else -> HotWaterBillsBodyState.LIST
            }
        Column(
            modifier = Modifier.fillMaxSize().widthIn(max = 680.dp),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SegmentedPill(
                    options = tabOptions,
                    selected = tab,
                    onSelect = { tab = it },
                )
                AnimatedVisibility(
                    visible = showSummary,
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                ) {
                    if (shownSummaryText != null) {
                        Text(
                            text = shownSummaryText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            MintContentSwap(
                targetState = tab to bodyState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "hotwater-bills-body",
            ) { (targetTab, targetBodyState) ->
                when (targetBodyState) {
                    HotWaterBillsBodyState.LOADING -> {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp)
                                    .navigationBarsPadding(),
                        ) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                MintProgressIndicator()
                            }
                        }
                    }

                    HotWaterBillsBodyState.ERROR -> {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp)
                                    .navigationBarsPadding(),
                        ) {
                            val err = active.error
                            if (err != null) {
                                MintErrorBanner(
                                    message = stringResource(err.errorStringRes()),
                                    primaryActionLabel = stringResource(R.string.hotwater_bills_retry),
                                    onPrimaryAction = {
                                        if (!active.isBusy) {
                                            localRecords = app.hotWater.cachedShowerRecords()
                                            scope.launch {
                                                loadPage(targetTab, pageIndex = 1, append = false)
                                            }
                                        }
                                    },
                                    primaryActionEnabled = !active.isBusy,
                                )
                            }
                        }
                    }

                    HotWaterBillsBodyState.EMPTY -> {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp)
                                    .navigationBarsPadding(),
                        ) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.hotwater_bills_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    HotWaterBillsBodyState.LIST -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            itemsIndexed(items = active.orders, key = { _, it -> it.orderId }) { idx, order ->
                                BillRow(
                                    order = order,
                                    showStatus = targetTab == HotWaterBillTab.ALL,
                                    localRecords = localRecords,
                                    shape = expressiveItemShape(idx, active.orders.size),
                                    modifier =
                                        Modifier.animateItem(
                                            fadeInSpec = MintTheme.effects(),
                                            placementSpec = MintTheme.spec(),
                                            fadeOutSpec = MintTheme.fastEffects(),
                                        ),
                                )
                            }
                            if (active.error != null) {
                                item(key = "load_more_error") {
                                    MintErrorBanner(
                                        message = stringResource(active.error.errorStringRes()),
                                        modifier =
                                            Modifier
                                                .animateItem(
                                                    fadeInSpec = MintTheme.effects(),
                                                    placementSpec = MintTheme.spec(),
                                                    fadeOutSpec = MintTheme.fastEffects(),
                                                ).padding(top = 10.dp),
                                        primaryActionLabel = stringResource(R.string.hotwater_bills_retry),
                                        onPrimaryAction = {
                                            if (!active.isBusy) {
                                                val retry = active.failedRequest ?: BillRetryRequest(pageIndex = 1, append = false)
                                                scope.launch {
                                                    if (!retry.append) {
                                                        localRecords = app.hotWater.cachedShowerRecords()
                                                    }
                                                    loadPage(targetTab, pageIndex = retry.pageIndex, append = retry.append)
                                                }
                                            }
                                        },
                                        primaryActionEnabled = !active.isBusy,
                                    )
                                }
                            } else if (active.hasMore) {
                                item(key = "load_more") {
                                    FilledTonalButton(
                                        onClick = {
                                            if (!active.isBusy) {
                                                val nextPage = active.pageIndex + 1
                                                scope.launch {
                                                    loadPage(targetTab, pageIndex = nextPage, append = true)
                                                }
                                            }
                                        },
                                        enabled = !active.isBusy,
                                        modifier =
                                            Modifier
                                                .animateItem(
                                                    fadeInSpec = MintTheme.effects(),
                                                    placementSpec = MintTheme.spec(),
                                                    fadeOutSpec = MintTheme.fastEffects(),
                                                ).fillMaxWidth()
                                                .padding(top = 10.dp),
                                    ) {
                                        MintContentSwap(
                                            targetState = active.loadingMore,
                                            contentAlignment = Alignment.Center,
                                            label = "hotwater-bills-load-more",
                                        ) { loadingMore ->
                                            if (loadingMore) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    MintProgressIndicator(
                                                        modifier = Modifier.size(16.dp),
                                                        strokeWidth = 2.dp,
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(
                                                        stringResource(R.string.hotwater_bills_loading_more),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            } else {
                                                Text(
                                                    stringResource(R.string.hotwater_bills_load_more),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item(key = "bottom_spacer") {
                                Spacer(Modifier.navigationBarsPadding().height(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BillRow(
    order: HotWaterOrder,
    showStatus: Boolean,
    localRecords: List<HotWaterShowerRecord>,
    shape: Shape = MaterialTheme.shapes.large,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val metrics = HotWaterMetrics.estimateForOrder(order, localRecords)
    MintCard(modifier = modifier, shape = shape) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = order.createTime.ifBlank { order.orderId },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (metrics.liters > 0.0) {
                    val durationSec = metrics.durationSec
                    val metricsText =
                        if (durationSec != null) {
                            val durationText = Notifications.formatHotWaterDuration(ctx, durationSec)
                            stringResource(R.string.hotwater_bill_metrics_exact, durationText, metrics.liters)
                        } else {
                            stringResource(R.string.hotwater_bill_metrics_liters, metrics.liters)
                        }
                    Text(
                        text = metricsText,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val subText =
                    if (order.isPaid && order.payTime.isNotBlank()) {
                        stringResource(R.string.hotwater_bills_pay_time, order.payTime)
                    } else {
                        order.orderId
                    }
                Text(
                    text = subText,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showStatus) {
                Tag(
                    text =
                        stringResource(
                            if (order.isPaid) R.string.hotwater_bills_status_paid else R.string.hotwater_bills_status_unpaid,
                        ),
                    bg = if (order.isPaid) scheme.surfaceContainerHighest else scheme.secondaryContainer,
                    fg = if (order.isPaid) scheme.onSurfaceVariant else scheme.onSecondaryContainer,
                )
            }
            Text(
                text = stringResource(R.string.hotwater_bills_amount, order.usePrice),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (order.isPaid) scheme.onSurface else scheme.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
