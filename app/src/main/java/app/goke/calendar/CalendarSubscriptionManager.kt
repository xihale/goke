package app.goke.calendar

import android.content.Context
import app.goke.R
import app.goke.core.model.Event
import app.goke.core.subscription.CalendarSubscription
import app.goke.core.subscription.IcsSubscriptionParser
import app.goke.core.subscription.SubscribedEvent
import app.goke.core.subscription.SubscriptionRefreshInterval
import app.goke.core.subscription.SubscriptionUrlValidator
import app.goke.core.subscription.UrlInvalidReason
import app.goke.core.subscription.UrlValidationResult
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import app.goke.sync.PeriodicSync
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.ZoneId

data class CalendarSubscriptionsState(
    val subscriptions: List<CalendarSubscription> = emptyList(),
    val eventsBySubscription: Map<String, List<Event>> = emptyMap(),
    val refreshingIds: Set<String> = emptySet(),
    val isRefreshingAll: Boolean = false,
) {
    /** 当前已启用订阅的全部只读叠加日程。 */
    val enabledOverlayEvents: List<SubscribedEvent> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        subscriptions
            .filter { it.enabled }
            .flatMap { sub ->
                eventsBySubscription[sub.id].orEmpty().map { ev ->
                    SubscribedEvent(
                        subscriptionId = sub.id,
                        subscriptionTitle = sub.title,
                        event = ev.copy(colorIndex = sub.colorIndex),
                    )
                }
            }
    }

    val minimumAutomaticIntervalHours: Int?
        get() =
            subscriptions
                .asSequence()
                .filter { it.enabled && it.refreshInterval.isAutomatic }
                .minOfOrNull { it.refreshInterval.hours }

    val hasAutomaticSchedule: Boolean
        get() = minimumAutomaticIntervalHours != null
}

data class SubscriptionRefreshSummary(
    val refreshedCount: Int,
    val notModifiedCount: Int,
    val failedCount: Int,
) {
    val hasFailures: Boolean
        get() = failedCount > 0
}

sealed interface SubscriptionRefreshOutcome {
    val subscriptionOrNull: CalendarSubscription?
        get() =
            when (this) {
                is Updated -> subscription
                is NotModified -> subscription
                is Failed -> subscription
                Missing -> null
            }

    data class Updated(
        val subscription: CalendarSubscription,
    ) : SubscriptionRefreshOutcome

    data class NotModified(
        val subscription: CalendarSubscription,
    ) : SubscriptionRefreshOutcome

    data class Failed(
        val subscription: CalendarSubscription,
        val errorMessage: String,
    ) : SubscriptionRefreshOutcome

    data object Missing : SubscriptionRefreshOutcome
}

data class SubscriptionSaveOutcome(
    val subscription: CalendarSubscription,
    val refreshOutcome: SubscriptionRefreshOutcome? = null,
) {
    val refreshError: String?
        get() = (refreshOutcome as? SubscriptionRefreshOutcome.Failed)?.errorMessage
}

/**
 * 远程 ICS URL 日历订阅管理器：
 * - 完全独立于系统日历权限与 `Snapshot.events`；
 * - 支持增删改、启停可见性、按需/定时条件请求刷新（ETag / Last-Modified / 304）；
 * - 刷新失败时保留本地缓存日程并记录非阻塞错误信息。
 */
class CalendarSubscriptionManager(
    private val context: Context?,
    private val store: CalendarSubscriptionStore,
    @Suppress("UNUSED_PARAMETER")
    scope: CoroutineScope,
    private val client: IcsFeedClient = HttpIcsFeedClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneProvider: () -> ZoneId = ZoneId::systemDefault,
    private val ids: IdGenerator = Ids,
    private val onScheduleChanged: (Int?) -> Unit = { intervalHours ->
        context?.let { PeriodicSync.followSubscriptions(it, intervalHours) }
    },
    private val maxConcurrentRefreshes: Int = DEFAULT_MAX_CONCURRENT_REFRESHES,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(CalendarSubscriptionsState())
    val state: StateFlow<CalendarSubscriptionsState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun ensureLoaded() {
        if (loaded) return
        mutex.withLock {
            if (loaded) return
            val payload = withContext(ioDispatcher) { store.load() }
            _state.value =
                CalendarSubscriptionsState(
                    subscriptions = payload.subscriptions,
                    eventsBySubscription = payload.eventsBySubscription,
                )
            loaded = true
            onScheduleChanged(_state.value.minimumAutomaticIntervalHours)
        }
    }

    fun enabledOverlayEvents(): List<SubscribedEvent> = _state.value.enabledOverlayEvents

    suspend fun addSubscription(
        rawUrl: String,
        title: String,
        colorIndex: Int,
        refreshInterval: SubscriptionRefreshInterval,
        allowInsecureHttp: Boolean,
    ): Result<SubscriptionSaveOutcome> {
        ensureLoaded()
        val validation = SubscriptionUrlValidator.validate(rawUrl, allowInsecureHttp = allowInsecureHttp)
        val valid =
            when (validation) {
                is UrlValidationResult.Valid -> validation
                is UrlValidationResult.Invalid -> return Result.failure(IllegalArgumentException(validationMessage(validation.reason)))
            }
        val cleanTitle = title.trim().ifEmpty { valid.suggestedTitle }
        val newSub =
            CalendarSubscription(
                id = ids.next(),
                url = valid.normalizedUrl,
                title = cleanTitle,
                colorIndex = ((colorIndex % 8) + 8) % 8,
                enabled = true,
                refreshInterval = refreshInterval,
                allowInsecureHttp = valid.isInsecureHttp,
            )
        val customTitleProvided = title.trim().isNotEmpty()
        mutex.withLock {
            val nextSubs = _state.value.subscriptions + newSub
            persistLocked(nextSubs, _state.value.eventsBySubscription)
        }
        val outcome = refreshOneWithOutcome(newSub.id, adoptFeedTitleIfEmpty = !customTitleProvided)
        val latest = outcome.subscriptionOrNull ?: _state.value.subscriptions.firstOrNull { it.id == newSub.id } ?: newSub
        return Result.success(SubscriptionSaveOutcome(subscription = latest, refreshOutcome = outcome))
    }

    suspend fun updateSubscription(
        id: String,
        rawUrl: String,
        title: String,
        colorIndex: Int,
        refreshInterval: SubscriptionRefreshInterval,
        allowInsecureHttp: Boolean,
    ): Result<SubscriptionSaveOutcome> {
        ensureLoaded()
        val validation = SubscriptionUrlValidator.validate(rawUrl, allowInsecureHttp = allowInsecureHttp)
        val valid =
            when (validation) {
                is UrlValidationResult.Valid -> validation
                is UrlValidationResult.Invalid -> return Result.failure(IllegalArgumentException(validationMessage(validation.reason)))
            }
        var urlChanged = false
        var updated: CalendarSubscription? = null
        mutex.withLock {
            val cur = _state.value
            val existing =
                cur.subscriptions.firstOrNull { it.id == id }
                    ?: return Result.failure(NoSuchElementException(notFoundMessage()))
            urlChanged = existing.url != valid.normalizedUrl
            val safeColor = ((colorIndex % 8) + 8) % 8
            val nextSub =
                existing.copy(
                    url = valid.normalizedUrl,
                    title = title.trim().ifEmpty { valid.suggestedTitle },
                    colorIndex = safeColor,
                    refreshInterval = refreshInterval,
                    allowInsecureHttp = valid.isInsecureHttp,
                    etag = if (urlChanged) null else existing.etag,
                    lastModified = if (urlChanged) null else existing.lastModified,
                    lastError = if (urlChanged) null else existing.lastError,
                )
            val nextSubs = cur.subscriptions.map { if (it.id == id) nextSub else it }
            val colorChanged = existing.colorIndex != safeColor
            val existingEvents = cur.eventsBySubscription[id]
            if (colorChanged && existingEvents != null) {
                val updatedEvents = existingEvents.map { it.copy(colorIndex = safeColor) }
                val nextEvents =
                    cur.eventsBySubscription.toMutableMap().apply {
                        this[id] = updatedEvents
                    }
                persistLocked(nextSubs, nextEvents, updatedEventIds = listOf(id))
            } else {
                persistLocked(nextSubs, cur.eventsBySubscription)
            }
            updated = nextSub
        }
        val outcome =
            if (urlChanged) {
                refreshOneWithOutcome(id, adoptFeedTitleIfEmpty = false)
            } else {
                null
            }
        val latest = outcome?.subscriptionOrNull ?: _state.value.subscriptions.firstOrNull { it.id == id } ?: updated!!
        return Result.success(SubscriptionSaveOutcome(subscription = latest, refreshOutcome = outcome))
    }

    suspend fun toggleEnabled(
        id: String,
        enabled: Boolean,
    ) {
        ensureLoaded()
        mutex.withLock {
            val cur = _state.value
            val nextSubs = cur.subscriptions.map { if (it.id == id) it.copy(enabled = enabled) else it }
            persistLocked(nextSubs, cur.eventsBySubscription)
        }
    }

    suspend fun deleteSubscription(id: String) {
        ensureLoaded()
        mutex.withLock {
            val cur = _state.value
            val nextSubs = cur.subscriptions.filterNot { it.id == id }
            val nextEvents = cur.eventsBySubscription - id
            persistLocked(nextSubs, nextEvents, deletedEventIds = listOf(id))
        }
    }

    suspend fun refreshOne(id: String): SubscriptionRefreshOutcome {
        ensureLoaded()
        return refreshOneWithOutcome(id, adoptFeedTitleIfEmpty = false)
    }

    suspend fun refreshAll(
        dueOnly: Boolean = false,
        retryFailed: Boolean = false,
    ): SubscriptionRefreshSummary {
        ensureLoaded()
        val now = clock()
        val targets =
            _state.value.subscriptions.filter { sub ->
                if (dueOnly) {
                    sub.isDue(now) || (retryFailed && sub.enabled && sub.refreshInterval.isAutomatic && sub.lastError != null)
                } else {
                    sub.enabled
                }
            }
        if (targets.isEmpty()) return SubscriptionRefreshSummary(0, 0, 0)
        _state.update { it.copy(isRefreshingAll = true) }
        var refreshed = 0
        var notModified = 0
        var failed = 0
        try {
            val semaphore = Semaphore(maxConcurrentRefreshes.coerceAtLeast(1))
            val results =
                coroutineScope {
                    targets
                        .map { target ->
                            async {
                                semaphore.withPermit {
                                    _state.update { it.copy(refreshingIds = it.refreshingIds + target.id) }
                                    try {
                                        fetchAndParseFeed(target)
                                    } finally {
                                        _state.update { it.copy(refreshingIds = it.refreshingIds - target.id) }
                                    }
                                }
                            }
                        }.awaitAll()
                }
            mutex.withLock {
                val cur = _state.value
                val nextSubs = cur.subscriptions.toMutableList()
                val nextEvents = cur.eventsBySubscription.toMutableMap()
                var changed = false
                val updatedEventIds = linkedSetOf<String>()
                for (result in results) {
                    when (
                        val outcome =
                            applyRefreshResult(
                                subscriptions = nextSubs,
                                eventsBySubscription = nextEvents,
                                result = result,
                                adoptFeedTitleIfEmpty = false,
                            )
                    ) {
                        is SubscriptionRefreshOutcome.Updated -> {
                            refreshed++
                            changed = true
                            updatedEventIds += outcome.subscription.id
                        }

                        is SubscriptionRefreshOutcome.NotModified -> {
                            notModified++
                            changed = true
                        }

                        is SubscriptionRefreshOutcome.Failed -> {
                            failed++
                            changed = true
                        }

                        SubscriptionRefreshOutcome.Missing -> {}
                    }
                }
                if (changed) {
                    persistLocked(
                        subscriptions = nextSubs,
                        eventsBySubscription = nextEvents,
                        updatedEventIds = updatedEventIds,
                    )
                }
            }
        } finally {
            _state.update { it.copy(isRefreshingAll = false) }
        }
        return SubscriptionRefreshSummary(refreshed, notModified, failed)
    }

    private sealed interface FeedRefreshResult {
        val target: CalendarSubscription
        val checkedAt: Long

        data class NotModified(
            override val target: CalendarSubscription,
            override val checkedAt: Long,
            val etag: String?,
            val lastModified: String?,
        ) : FeedRefreshResult

        data class Updated(
            override val target: CalendarSubscription,
            override val checkedAt: Long,
            val etag: String?,
            val lastModified: String?,
            val calendarName: String?,
            val events: List<Event>,
        ) : FeedRefreshResult

        data class Failed(
            override val target: CalendarSubscription,
            override val checkedAt: Long,
            val errorMessage: String,
        ) : FeedRefreshResult
    }

    private suspend fun refreshOneWithOutcome(
        id: String,
        adoptFeedTitleIfEmpty: Boolean,
    ): SubscriptionRefreshOutcome {
        val target = _state.value.subscriptions.firstOrNull { it.id == id } ?: return SubscriptionRefreshOutcome.Missing
        _state.update { it.copy(refreshingIds = it.refreshingIds + id) }
        return try {
            val result = fetchAndParseFeed(target)
            mutex.withLock {
                val cur = _state.value
                val nextSubs = cur.subscriptions.toMutableList()
                val nextEvents = cur.eventsBySubscription.toMutableMap()
                val outcome =
                    applyRefreshResult(
                        subscriptions = nextSubs,
                        eventsBySubscription = nextEvents,
                        result = result,
                        adoptFeedTitleIfEmpty = adoptFeedTitleIfEmpty,
                    )
                when (outcome) {
                    is SubscriptionRefreshOutcome.Updated -> {
                        persistLocked(
                            subscriptions = nextSubs,
                            eventsBySubscription = nextEvents,
                            updatedEventIds = listOf(outcome.subscription.id),
                        )
                    }

                    is SubscriptionRefreshOutcome.NotModified,
                    is SubscriptionRefreshOutcome.Failed,
                    -> {
                        persistLocked(
                            subscriptions = nextSubs,
                            eventsBySubscription = nextEvents,
                        )
                    }

                    SubscriptionRefreshOutcome.Missing -> {}
                }
                outcome
            }
        } finally {
            _state.update { it.copy(refreshingIds = it.refreshingIds - id) }
        }
    }

    private suspend fun fetchAndParseFeed(target: CalendarSubscription): FeedRefreshResult =
        withContext(ioDispatcher) {
            val fetchRes =
                client.fetch(
                    url = target.url,
                    etag = target.etag,
                    lastModified = target.lastModified,
                    allowInsecureHttp = target.allowInsecureHttp,
                )
            val now = clock()
            when (fetchRes) {
                is IcsFetchResult.NotModified -> {
                    FeedRefreshResult.NotModified(
                        target = target,
                        checkedAt = now,
                        etag = fetchRes.etag,
                        lastModified = fetchRes.lastModified,
                    )
                }

                is IcsFetchResult.Success -> {
                    val parsed =
                        withContext(defaultDispatcher) {
                            IcsSubscriptionParser.parseFeed(
                                subscriptionId = target.id,
                                colorIndex = target.colorIndex,
                                icsText = fetchRes.body,
                                nowMillis = now,
                                targetZone = zoneProvider(),
                            )
                        }
                    val feed = parsed.value
                    if (feed == null) {
                        FeedRefreshResult.Failed(
                            target = target,
                            checkedAt = now,
                            errorMessage = invalidIcsMessage(),
                        )
                    } else {
                        FeedRefreshResult.Updated(
                            target = target,
                            checkedAt = now,
                            etag = fetchRes.etag,
                            lastModified = fetchRes.lastModified,
                            calendarName = feed.calendarName,
                            events = feed.events,
                        )
                    }
                }

                is IcsFetchResult.Error -> {
                    FeedRefreshResult.Failed(
                        target = target,
                        checkedAt = now,
                        errorMessage = fetchErrorMessage(fetchRes),
                    )
                }
            }
        }

    private fun applyRefreshResult(
        subscriptions: MutableList<CalendarSubscription>,
        eventsBySubscription: MutableMap<String, List<Event>>,
        result: FeedRefreshResult,
        adoptFeedTitleIfEmpty: Boolean,
    ): SubscriptionRefreshOutcome {
        val index = subscriptions.indexOfFirst { it.id == result.target.id }
        if (index < 0) return SubscriptionRefreshOutcome.Missing
        val current = subscriptions[index]
        if (current.url != result.target.url) return SubscriptionRefreshOutcome.Missing

        return when (result) {
            is FeedRefreshResult.NotModified -> {
                val updated =
                    current.copy(
                        etag = result.etag ?: current.etag,
                        lastModified = result.lastModified ?: current.lastModified,
                        lastCheckedAt = result.checkedAt,
                        lastSyncedAt = current.lastSyncedAt ?: result.checkedAt,
                        lastError = null,
                    )
                subscriptions[index] = updated
                SubscriptionRefreshOutcome.NotModified(updated)
            }

            is FeedRefreshResult.Updated -> {
                val nextTitle =
                    if (adoptFeedTitleIfEmpty && !result.calendarName.isNullOrBlank()) {
                        result.calendarName
                    } else {
                        current.title
                    }
                val events =
                    if (current.colorIndex == result.target.colorIndex) {
                        result.events
                    } else {
                        result.events.map { it.copy(colorIndex = current.colorIndex) }
                    }
                val updated =
                    current.copy(
                        title = nextTitle,
                        etag = result.etag,
                        lastModified = result.lastModified,
                        lastCheckedAt = result.checkedAt,
                        lastSyncedAt = result.checkedAt,
                        eventCount = events.size,
                        lastError = null,
                    )
                subscriptions[index] = updated
                eventsBySubscription[current.id] = events
                SubscriptionRefreshOutcome.Updated(updated)
            }

            is FeedRefreshResult.Failed -> {
                // 保留原有缓存日程，不因单次拉取失败清空
                val updated =
                    current.copy(
                        lastCheckedAt = result.checkedAt,
                        lastError = result.errorMessage,
                    )
                subscriptions[index] = updated
                SubscriptionRefreshOutcome.Failed(updated, result.errorMessage)
            }
        }
    }

    private suspend fun persistLocked(
        subscriptions: List<CalendarSubscription>,
        eventsBySubscription: Map<String, List<Event>>,
        updatedEventIds: Collection<String> = emptyList(),
        deletedEventIds: Collection<String> = emptyList(),
    ) {
        val previousInterval = _state.value.minimumAutomaticIntervalHours
        val next =
            _state.value.copy(
                subscriptions = subscriptions,
                eventsBySubscription = eventsBySubscription,
            )
        _state.value = next
        withContext(ioDispatcher) {
            for (id in updatedEventIds) {
                store.saveSubscriptionEvents(id, eventsBySubscription[id].orEmpty())
            }
            store.saveMetadata(subscriptions)
            for (id in deletedEventIds) {
                store.deleteSubscriptionEvents(id)
            }
        }
        val nextInterval = next.minimumAutomaticIntervalHours
        if (nextInterval != previousInterval) {
            onScheduleChanged(nextInterval)
        }
    }

    private fun validationMessage(reason: UrlInvalidReason): String =
        when (reason) {
            UrlInvalidReason.EMPTY -> {
                str(R.string.cal_sub_err_url_empty, "请输入日历订阅链接")
            }

            UrlInvalidReason.UNSUPPORTED_SCHEME -> {
                str(R.string.cal_sub_err_url_scheme, "仅支持 https:// 或 webcal:// 链接")
            }

            UrlInvalidReason.MALFORMED -> {
                str(R.string.cal_sub_err_url_invalid, "日历链接格式不正确")
            }

            UrlInvalidReason.INSECURE_HTTP_REQUIRES_CONFIRMATION -> {
                str(R.string.cal_sub_err_http_confirm, "明文 http:// 链接需要确认后才能添加")
            }
        }

    private fun invalidIcsMessage(): String = str(R.string.cal_sub_err_invalid_ics, "返回的不是有效的 ICS 日历文件")

    private fun notFoundMessage(): String = str(R.string.cal_sub_err_not_found, "未找到该订阅")

    private fun fetchErrorMessage(err: IcsFetchResult.Error): String =
        when (err.code) {
            IcsFetchErrorCode.TIMEOUT -> {
                str(R.string.cal_sub_err_timeout, "请求超时，请检查网络后重试")
            }

            IcsFetchErrorCode.TOO_LARGE -> {
                str(R.string.cal_sub_err_too_large, "日历文件超过 5 MB 大小限制")
            }

            IcsFetchErrorCode.INSECURE_REDIRECT -> {
                str(R.string.cal_sub_err_insecure_redirect, "订阅链接跳转到了不安全的 HTTP 地址")
            }

            IcsFetchErrorCode.TOO_MANY_REDIRECTS -> {
                str(R.string.cal_sub_err_too_many_redirects, "重定向次数过多")
            }

            IcsFetchErrorCode.HTTP_STATUS -> {
                context?.getString(R.string.cal_sub_err_http_status, err.detail.orEmpty())
                    ?: "服务器返回错误（${err.detail.orEmpty()}）"
            }

            IcsFetchErrorCode.NETWORK -> {
                str(R.string.cal_sub_err_network, "无法连接订阅服务器，已保留上次缓存")
            }
        }

    private fun str(
        resId: Int,
        fallback: String,
    ): String = context?.getString(resId) ?: fallback

    companion object {
        const val DEFAULT_MAX_CONCURRENT_REFRESHES = 4
    }
}
