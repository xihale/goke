package app.goke.ui.campus

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.erke.ErkeActivity
import app.goke.core.erke.ErkeActivityDetail
import app.goke.core.erke.ErkeModuleProgress
import app.goke.core.erke.ErkeOverview
import app.goke.core.erke.ErkePeriodRecord
import app.goke.core.erke.ErkePhase
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.util.Ids
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.OnJxfwAuthReturn
import app.goke.ui.Route
import app.goke.ui.components.AnimatedErrorBanner
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.CopyErrorButton
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ErrorMessageMapper
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintErrorBanner
import app.goke.ui.components.MintLinearProgressIndicator
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.MintSearchBar
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.mintAnimateItem
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.Schedule
import app.goke.ui.theme.LocalThemeScope
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import app.goke.ui.icons.Event as EventIcon

private enum class ErkeSquareBodyState {
    LOADING,
    EMPTY,
    LIST,
}

private const val ERKE_FRESH_MS: Long = 120_000L
private const val ERKE_EVENT_PREFIX = "erke-activity/"
private const val ERKE_EVENT_COLOR_INDEX = 5
private const val ERKE_SQUARE_PAGE_SIZE = 45
private const val ERKE_SQUARE_MIN_VISIBLE_ITEMS = 10
private const val ERKE_SQUARE_MAX_AUTO_PAGES = 4
private val ERKE_LOCAL_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
internal val ERKE_KNOWN_CAMPUS_IDS: List<Int> = listOf(1, 2, 3, 4, 5)

internal fun buildErkeCampusFilterIds(
    userCampusId: Int?,
    activities: List<ErkeActivity> = emptyList(),
): List<Int?> {
    val result = mutableListOf<Int?>()
    if (userCampusId != null) {
        result += userCampusId
    }
    result += null
    for (id in ERKE_KNOWN_CAMPUS_IDS) {
        if (id !in result) result += id
    }
    for (activity in activities) {
        val id = activity.campusId ?: continue
        if (id !in result) result += id
    }
    return result
}

internal fun filterErkeActivitiesByCampus(
    activities: List<ErkeActivity>,
    campusId: Int?,
): List<ErkeActivity> =
    if (campusId == null) {
        activities
    } else {
        activities.filter { it.campusId == campusId }
    }

private fun erkeCampusLabel(
    ctx: android.content.Context,
    campusId: Int?,
): String =
    when (campusId) {
        null -> ctx.getString(R.string.erke_filter_all)
        1 -> ctx.getString(R.string.erke_campus_hemc)
        2 -> ctx.getString(R.string.erke_campus_dfl)
        3 -> ctx.getString(R.string.erke_campus_py)
        4 -> ctx.getString(R.string.erke_campus_ld)
        5 -> ctx.getString(R.string.erke_campus_jy)
        else -> ctx.getString(R.string.erke_campus_other, campusId)
    }

private enum class ErkeTab {
    MY_ACTIVITIES,
    PERIODS,
    SQUARE,
}

private enum class ErkeSquareSort(
    val apiValue: Int?,
) {
    DEFAULT(null),
    LATEST(1),
    SOONEST(2),
    HIGHEST_PERIODS(3),
}

internal enum class ErkeApplyButtonState {
    CAN_APPLY,
    APPLIED,
    FULL,
    NOT_STARTED,
    CLOSED,
}

internal enum class ErkeActivityVisualState {
    ONGOING,
    UPCOMING,
    ENDED,
}

internal fun resolveErkeActivityVisualState(activity: ErkeActivity): ErkeActivityVisualState {
    val actStatus = activity.activityStatus.trim().lowercase()
    val appStatus = activity.applyStatus.trim().lowercase()
    return when {
        actStatus == "ongoing" || actStatus == "in_progress" || actStatus == "active" -> {
            ErkeActivityVisualState.ONGOING
        }

        actStatus == "ended" || actStatus == "finished" || actStatus == "closed" -> {
            ErkeActivityVisualState.ENDED
        }

        appStatus == "ongoing" || appStatus == "in_progress" || appStatus == "active" -> {
            ErkeActivityVisualState.ONGOING
        }

        actStatus == "not_started" || actStatus == "waiting" -> {
            ErkeActivityVisualState.UPCOMING
        }

        appStatus == "ended" || appStatus == "finished" || appStatus == "closed" -> {
            ErkeActivityVisualState.ENDED
        }

        else -> {
            ErkeActivityVisualState.UPCOMING
        }
    }
}

internal fun resolveErkeApplyState(
    activity: ErkeActivity,
    isApplied: Boolean,
): ErkeApplyButtonState {
    if (isApplied) return ErkeApplyButtonState.APPLIED
    val status = activity.applyStatus.trim().lowercase()
    return when {
        status == "ongoing" -> {
            if (activity.applyLimit > 0 && activity.enrolledCount >= activity.applyLimit) {
                ErkeApplyButtonState.FULL
            } else {
                ErkeApplyButtonState.CAN_APPLY
            }
        }

        status == "not_started" || status == "waiting" -> {
            ErkeApplyButtonState.NOT_STARTED
        }

        else -> {
            ErkeApplyButtonState.CLOSED
        }
    }
}

internal fun erkeEventId(activityId: Long): String = "$ERKE_EVENT_PREFIX$activityId"

internal fun formatErkePeriods(periods: Double): String {
    val rounded = (periods * 100.0).roundToInt() / 100.0
    return when {
        abs(rounded - rounded.roundToInt()) < 0.005 -> rounded.roundToInt().toString()
        abs(rounded * 10.0 - (rounded * 10.0).roundToInt()) < 0.05 -> String.format(Locale.US, "%.1f", rounded)
        else -> String.format(Locale.US, "%.2f", rounded)
    }
}

internal fun parseErkeDateTime(
    millis: Long?,
    iso: String,
    text: String,
    zone: ZoneId = ZoneId.systemDefault(),
): LocalDateTime? {
    if (millis != null && millis > 0L) {
        return Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
    }
    if (iso.isNotBlank()) {
        runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(zone).toLocalDateTime() }
            .getOrNull()
            ?.let { return it }
        runCatching { Instant.parse(iso).atZone(zone).toLocalDateTime() }
            .getOrNull()
            ?.let { return it }
    }
    val cleaned = text.trim()
    if (cleaned.length >= 16) {
        runCatching { LocalDateTime.parse(cleaned.take(16), ERKE_LOCAL_FMT) }
            .getOrNull()
            ?.let { return it }
    }
    return null
}

/** 将第二课堂活动转换为确定性本地日程 [Event]，遵守课表网格 ≤3h 专注块规范（跨天或 >3h 自动标记全天）。 */
internal fun buildErkeScheduleEvent(
    activity: ErkeActivity,
    nowMs: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): Event {
    val fallbackStart =
        Instant
            .ofEpochMilli(nowMs)
            .atZone(zone)
            .toLocalDateTime()
            .withSecond(0)
            .withNano(0)
    val start = parseErkeDateTime(activity.startedAtMillis, activity.startedAtIso, activity.startedAtText, zone) ?: fallbackStart
    val rawEnd = parseErkeDateTime(activity.endedAtMillis, activity.endedAtIso, activity.endedAtText, zone)
    val end = if (rawEnd != null && rawEnd.isAfter(start)) rawEnd else start.plusHours(1)
    val durationMinutes = Duration.between(start, end).toMinutes()
    val allDay = start.toLocalDate() != end.toLocalDate() || durationMinutes > 180L
    val noteLines =
        buildList {
            if (activity.host.isNotBlank()) add(activity.host.trim())
            if (activity.groupName.isNotBlank()) add(activity.groupName.trim())
            if (activity.periods > 0.0) add("+${formatErkePeriods(activity.periods)}")
        }
    return Event(
        id = erkeEventId(activity.id),
        title = activity.name.trim(),
        start = start,
        end = end,
        allDay = allDay,
        location = activity.address.trim(),
        note = noteLines.joinToString(" · "),
        colorIndex = ERKE_EVENT_COLOR_INDEX,
        category = activity.groupName.trim(),
        remindMinutes = 30,
        remindMinutesList = listOf(30),
        kind = EventKind.NORMAL,
        source = Source.IMPORT,
        updatedAt = nowMs,
    )
}

internal fun buildErkeScheduleChangeSet(
    snap: Snapshot,
    activity: ErkeActivity,
    description: String,
    nowMs: Long = System.currentTimeMillis(),
): ChangeSet? {
    val eventId = erkeEventId(activity.id)
    val existing = snap.events.firstOrNull { it.id == eventId }
    if (existing != null && existing.deletedAt == null) return null
    val event = buildErkeScheduleEvent(activity, nowMs = nowMs)
    val change =
        if (existing == null) {
            Change.Add(event)
        } else {
            Change.Modify(before = existing, after = event.copy(deletedAt = null))
        }
    return ChangeSet(
        id = Ids.next(),
        description = description,
        source = Source.IMPORT,
        createdAt = nowMs,
        changes = listOf(change),
    )
}

/** 第二课堂（素拓学时 / 五大模块进度 / 我的活动 / 活动广场）页面。 */
@Composable
fun ErkeScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    val snap by app.repo.snapshot.collectAsStateWithLifecycle()
    val jxfwState by app.jxfw.state.collectAsStateWithLifecycle()
    val erkeState by app.erke.state.collectAsStateWithLifecycle()

    var activeTab by rememberSaveable { mutableStateOf(ErkeTab.MY_ACTIVITIES) }
    var selectedModuleId by rememberSaveable { mutableStateOf<Int?>(null) }
    var detailActivity by remember { mutableStateOf<ErkeActivity?>(null) }

    // 我的活动分页状态
    var myActivitiesExtra by remember { mutableStateOf<List<ErkeActivity>>(emptyList()) }
    var myPageLoaded by remember { mutableIntStateOf(1) }
    var myLastPage by remember { mutableIntStateOf(1) }
    var loadingMyMore by remember { mutableStateOf(false) }

    // 活动广场状态
    var squareQuery by rememberSaveable { mutableStateOf("") }
    var squareSort by rememberSaveable { mutableStateOf(ErkeSquareSort.DEFAULT) }
    var selectedCampusId by rememberSaveable { mutableStateOf(erkeState.overview?.campusId) }
    var campusFilterTouched by rememberSaveable { mutableStateOf(false) }
    var squareItems by remember { mutableStateOf<List<ErkeActivity>>(emptyList()) }
    var squarePage by remember { mutableIntStateOf(0) }
    var squareLastPage by remember { mutableIntStateOf(1) }
    var squareLoading by remember { mutableStateOf(false) }
    var squareError by remember { mutableStateOf<String?>(null) }
    var squareJob by remember { mutableStateOf<Job?>(null) }
    var squareRequestToken by remember { mutableIntStateOf(0) }

    val userCampusId = erkeState.overview?.campusId
    val campusFilterOptions =
        remember(userCampusId, squareItems) {
            buildErkeCampusFilterIds(userCampusId, squareItems).map { id ->
                id to erkeCampusLabel(ctx, id)
            }
        }
    val filteredSquareItems =
        remember(squareItems, selectedCampusId) {
            filterErkeActivitiesByCampus(squareItems, selectedCampusId)
        }

    val isBusy = erkeState.phase == ErkePhase.LOADING
    val scheduledEventIds =
        remember(snap.events) {
            snap.events
                .asSequence()
                .filter { it.deletedAt == null && it.id.startsWith(ERKE_EVENT_PREFIX) }
                .map { it.id }
                .toHashSet()
        }

    fun doRefresh(force: Boolean) {
        if (!app.erke.isSupported) return
        scope.launch {
            app.erke.clearError()
            app.erke.refreshOverview(force = force).onSuccess { refreshed ->
                myActivitiesExtra = emptyList()
                myPageLoaded = refreshed.myActivitiesPage
                myLastPage = refreshed.myActivitiesLastPage
                if (force) {
                    actions.feedback(FeedbackEvent.SUCCESS)
                    actions.toast(resources.getString(R.string.erke_refreshed_toast))
                }
            }
        }
    }

    fun loadSquare(
        reset: Boolean,
        targetCampusId: Int? = selectedCampusId,
    ) {
        if (!app.erke.isSupported) return
        if (!reset && squareLoading) return
        if (reset) {
            squareJob?.cancel()
        }
        val token = squareRequestToken + 1
        squareRequestToken = token
        squareJob =
            scope.launch {
                squareLoading = true
                squareError = null
                try {
                    var nextPage = if (reset) 1 else squarePage + 1
                    var accumulated = if (reset) emptyList() else squareItems
                    val initialMatched = filterErkeActivitiesByCampus(accumulated, targetCampusId).size
                    var fetchedPages = 0
                    while (true) {
                        val result =
                            app.erke.loadSquareActivities(
                                page = nextPage,
                                query = squareQuery.trim(),
                                sortType = squareSort.apiValue,
                                pageSize = ERKE_SQUARE_PAGE_SIZE,
                            )
                        val page =
                            result.getOrElse { err ->
                                squareError = ErrorMessageMapper.mapMessage(ctx, err, R.string.erke_load_failed)
                                break
                            }
                        accumulated = (accumulated + page.items).distinctBy { it.id }
                        squareItems = accumulated
                        squarePage = page.currentPage
                        squareLastPage = page.lastPage
                        fetchedPages += 1

                        val matchedCount = filterErkeActivitiesByCampus(accumulated, targetCampusId).size
                        val needMore =
                            targetCampusId != null &&
                                page.currentPage < page.lastPage &&
                                fetchedPages < ERKE_SQUARE_MAX_AUTO_PAGES &&
                                (if (reset) matchedCount < ERKE_SQUARE_MIN_VISIBLE_ITEMS else matchedCount <= initialMatched)
                        if (needMore) {
                            nextPage = page.currentPage + 1
                        } else {
                            break
                        }
                    }
                } finally {
                    if (squareRequestToken == token) {
                        squareLoading = false
                    }
                }
            }
    }

    LaunchedEffect(userCampusId, campusFilterTouched) {
        if (!campusFilterTouched && userCampusId != null && selectedCampusId != userCampusId) {
            selectedCampusId = userCampusId
        }
    }

    LaunchedEffect(app.erke.isSupported, jxfwState.loggedIn) {
        if (!app.erke.isSupported) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            app.erke.hydrate()
            app.jxfw.hydrate()
        }
        val cur = app.erke.state.value
        myPageLoaded = cur.myActivitiesPage
        myLastPage = cur.myActivitiesLastPage
        val isFresh =
            cur.lastSyncAt != null &&
                cur.overview?.campusId != null &&
                (System.currentTimeMillis() - cur.lastSyncAt!!) < ERKE_FRESH_MS
        if (jxfwState.loggedIn && !isFresh && cur.phase != ErkePhase.LOADING) {
            doRefresh(force = false)
        }
    }

    LaunchedEffect(activeTab, selectedCampusId, jxfwState.loggedIn) {
        if (activeTab == ErkeTab.SQUARE && jxfwState.loggedIn && app.erke.isSupported) {
            if (squarePage == 0 && !squareLoading) {
                loadSquare(reset = true, targetCampusId = selectedCampusId)
            } else if (
                selectedCampusId != null &&
                filteredSquareItems.size < ERKE_SQUARE_MIN_VISIBLE_ITEMS &&
                squarePage in 1 until squareLastPage &&
                !squareLoading
            ) {
                loadSquare(reset = false, targetCampusId = selectedCampusId)
            }
        }
    }

    OnJxfwAuthReturn(nav = nav) {
        if (app.erke.isSupported && !isBusy) {
            doRefresh(force = true)
            if (activeTab == ErkeTab.SQUARE && !squareLoading) {
                loadSquare(reset = true, targetCampusId = selectedCampusId)
            }
        }
    }

    val allMyActivities =
        remember(erkeState.myActivities, myActivitiesExtra) {
            if (myActivitiesExtra.isEmpty()) {
                erkeState.myActivities
            } else {
                (erkeState.myActivities + myActivitiesExtra).distinctBy { it.id }
            }
        }

    MintScreen(
        title = stringResource(R.string.erke_title),
        onBack = onBack,
        onRefresh =
            if (app.erke.isSupported && jxfwState.loggedIn) {
                { doRefresh(force = true) }
            } else {
                null
            },
        isRefreshing = isBusy,
        refreshContentDescription = stringResource(R.string.erke_refresh_action),
    ) {
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (!app.erke.isSupported) {
                item(key = "unavailable") {
                    Text(
                        stringResource(R.string.adapter_unavailable_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (!jxfwState.loggedIn && erkeState.overview == null) {
                item(key = "need_login") {
                    EmptyState(
                        title = stringResource(R.string.erke_need_login_title),
                        hint = stringResource(R.string.erke_need_login_hint),
                        icon = Icons.Rounded.Star,
                        actionLabel = stringResource(R.string.erke_bind_jxfw_action),
                        onAction = { nav.push(Route.Jxfw(returnToCaller = true)) },
                    )
                }
            } else {
                if (isBusy) {
                    item(key = "loading_bar") {
                        MintLinearProgressIndicator(
                            modifier = mintAnimateItem().fillMaxWidth().padding(bottom = 10.dp).clip(CircleShape),
                        )
                    }
                }
                item(key = "error_banner") {
                    AnimatedErrorBanner(
                        error = erkeState.message?.takeIf { it.isNotBlank() },
                        modifier = mintAnimateItem(),
                        label = "erke-error-banner",
                    ) { err ->
                        val mappedMessage = ErrorMessageMapper.mapMessage(err)
                        val needsRelogin = ErrorMessageMapper.suggestsRelogin(err)
                        val suggestsSelfCheck = ErrorMessageMapper.suggestsPortalSelfCheck(err)
                        val showDiagnostics = ErrorMessageMapper.looksTechnical(err)
                        val extraContext =
                            remember(err) {
                                mapOf(
                                    "source" to "Erke",
                                    "raw" to err,
                                )
                            }
                        MintErrorBanner(
                            message = mappedMessage,
                            modifier = Modifier.padding(bottom = 10.dp),
                            primaryActionLabel = stringResource(R.string.error_banner_retry),
                            onPrimaryAction = { doRefresh(force = true) },
                            primaryActionEnabled = !isBusy,
                            secondaryActionLabel = if (needsRelogin) stringResource(R.string.error_banner_relogin) else null,
                            onSecondaryAction = if (needsRelogin) ({ nav.push(Route.Jxfw(returnToCaller = true)) }) else null,
                            onPortalSelfCheck =
                                if (suggestsSelfCheck) {
                                    {
                                        app.portalChecker.requestAutoCheckOnNextOpen()
                                        nav.push(Route.Reliability)
                                    }
                                } else {
                                    null
                                },
                            trailingAction =
                                if (showDiagnostics) {
                                    {
                                        CopyErrorButton(
                                            errorSummary = err,
                                            extraContext = extraContext,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    }
                                } else {
                                    null
                                },
                        )
                    }
                }
                erkeState.overview?.let { overview ->
                    item(key = "overview") {
                        Box(mintAnimateItem().padding(bottom = 10.dp)) {
                            ErkeOverviewCard(overview)
                        }
                    }
                }
                if (erkeState.modules.isNotEmpty()) {
                    item(key = "modules_section") {
                        Column(
                            modifier = mintAnimateItem().padding(bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            SectionLabel(stringResource(R.string.erke_modules_section))
                            val modCount = erkeState.modules.size
                            erkeState.modules.forEachIndexed { idx, mod ->
                                ExpressiveGroupItem(index = idx, count = modCount) {
                                    Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                        ErkeModuleRow(
                                            module = mod,
                                            onClick = {
                                                selectedModuleId = mod.id
                                                activeTab = ErkeTab.PERIODS
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "tabs") {
                    Box(mintAnimateItem().padding(bottom = 10.dp)) {
                        SegmentedPill(
                            options =
                                listOf(
                                    ErkeTab.MY_ACTIVITIES to stringResource(R.string.erke_tab_my_activities),
                                    ErkeTab.PERIODS to stringResource(R.string.erke_tab_periods),
                                    ErkeTab.SQUARE to stringResource(R.string.erke_tab_square),
                                ),
                            selected = activeTab,
                            onSelect = { activeTab = it },
                        )
                    }
                }
                item(key = "tab_content") {
                    MintContentSwap(
                        targetState = activeTab,
                        modifier = mintAnimateItem().fillMaxWidth(),
                        label = "erke-tab-content",
                    ) { currentTab ->
                        when (currentTab) {
                            ErkeTab.MY_ACTIVITIES -> {
                                MintContentSwap(
                                    targetState = allMyActivities.isEmpty() && !isBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                    label = "erke-my-empty",
                                ) { showEmpty ->
                                    if (showEmpty) {
                                        EmptyState(
                                            title = stringResource(R.string.erke_my_empty_title),
                                            hint = stringResource(R.string.erke_my_empty_hint),
                                            icon = Icons.Rounded.EventIcon,
                                        )
                                    } else {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            allMyActivities.forEachIndexed { idx, activity ->
                                                key("my-${activity.id}") {
                                                    ErkeActivityCard(
                                                        activity = activity,
                                                        inSchedule = erkeEventId(activity.id) in scheduledEventIds,
                                                        shape = expressiveItemShape(idx, allMyActivities.size),
                                                        onClick = { detailActivity = activity },
                                                    )
                                                }
                                            }
                                            if (myPageLoaded < myLastPage) {
                                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                                    TextButton(
                                                        enabled = !loadingMyMore,
                                                        onClick = {
                                                            scope.launch {
                                                                loadingMyMore = true
                                                                app.erke.loadMyActivities(page = myPageLoaded + 1).onSuccess { page ->
                                                                    myActivitiesExtra = (myActivitiesExtra + page.items).distinctBy { it.id }
                                                                    myPageLoaded = page.currentPage
                                                                    myLastPage = page.lastPage
                                                                }
                                                                loadingMyMore = false
                                                            }
                                                        },
                                                    ) {
                                                        Text(
                                                            stringResource(
                                                                if (loadingMyMore) R.string.erke_loading_more else R.string.erke_load_more,
                                                            ),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            ErkeTab.PERIODS -> {
                                val filteredRecords =
                                    if (selectedModuleId == null) {
                                        erkeState.periodRecords
                                    } else {
                                        erkeState.periodRecords.filter {
                                            it.topGroupId == selectedModuleId || it.groupId == selectedModuleId
                                        }
                                    }
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    if (erkeState.modules.isNotEmpty()) {
                                        val options =
                                            buildList {
                                                add(null to stringResource(R.string.erke_filter_all))
                                                erkeState.modules.forEach { add(it.id to it.name) }
                                            }
                                        Box(Modifier.padding(bottom = 6.dp)) {
                                            InlineTabStrip(
                                                options = options,
                                                selected = selectedModuleId,
                                                onSelect = { selectedModuleId = it },
                                                contentPadding = PaddingValues(0.dp),
                                            )
                                        }
                                    }
                                    MintContentSwap(
                                        targetState = filteredRecords.isEmpty() && !isBusy,
                                        modifier = Modifier.fillMaxWidth(),
                                        label = "erke-periods-empty",
                                    ) { showEmpty ->
                                        if (showEmpty) {
                                            EmptyState(
                                                title = stringResource(R.string.erke_periods_empty_title),
                                                icon = Icons.Rounded.Star,
                                            )
                                        } else {
                                            Column(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                filteredRecords.forEachIndexed { idx, record ->
                                                    key("rec-${record.id}") {
                                                        ErkePeriodRecordCard(
                                                            record = record,
                                                            shape = expressiveItemShape(idx, filteredRecords.size),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            ErkeTab.SQUARE -> {
                                val squareBodyState =
                                    when {
                                        squareLoading && filteredSquareItems.isEmpty() -> ErkeSquareBodyState.LOADING
                                        filteredSquareItems.isEmpty() && !squareLoading && squareError == null -> ErkeSquareBodyState.EMPTY
                                        else -> ErkeSquareBodyState.LIST
                                    }
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(bottom = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        MintSearchBar(
                                            value = squareQuery,
                                            onValueChange = { squareQuery = it },
                                            placeholder = stringResource(R.string.erke_square_search_placeholder),
                                            clearContentDescription = stringResource(R.string.settings_search_clear_cd),
                                            onSearch = { loadSquare(reset = true) },
                                            submitContentDescription = stringResource(R.string.erke_search_action),
                                            submitEnabled = !squareLoading,
                                        )
                                        InlineTabStrip(
                                            options = campusFilterOptions,
                                            selected = selectedCampusId,
                                            onSelect = { next ->
                                                if (next != selectedCampusId) {
                                                    campusFilterTouched = true
                                                    selectedCampusId = next
                                                }
                                            },
                                            contentPadding = PaddingValues(0.dp),
                                        )
                                        InlineTabStrip(
                                            options =
                                                listOf(
                                                    ErkeSquareSort.DEFAULT to stringResource(R.string.erke_sort_default),
                                                    ErkeSquareSort.LATEST to stringResource(R.string.erke_sort_latest),
                                                    ErkeSquareSort.SOONEST to stringResource(R.string.erke_sort_soonest),
                                                    ErkeSquareSort.HIGHEST_PERIODS to stringResource(R.string.erke_sort_periods),
                                                ),
                                            selected = squareSort,
                                            onSelect = { next ->
                                                if (next != squareSort) {
                                                    squareSort = next
                                                    loadSquare(reset = true)
                                                }
                                            },
                                            contentPadding = PaddingValues(0.dp),
                                        )
                                    }
                                    AnimatedErrorBanner(
                                        error = squareError,
                                        label = "erke-square-error-banner",
                                    ) { err ->
                                        MintErrorBanner(
                                            message = ErrorMessageMapper.mapMessage(err, R.string.erke_load_failed),
                                            modifier = Modifier.padding(bottom = 10.dp),
                                            primaryActionLabel = stringResource(R.string.error_banner_retry),
                                            onPrimaryAction = { loadSquare(reset = true) },
                                            primaryActionEnabled = !squareLoading,
                                        )
                                    }
                                    MintContentSwap(
                                        targetState = squareBodyState,
                                        modifier = Modifier.fillMaxWidth(),
                                        label = "erke-square-body",
                                    ) { bodyState ->
                                        when (bodyState) {
                                            ErkeSquareBodyState.LOADING -> {
                                                Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                                                    MintProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                                }
                                            }

                                            ErkeSquareBodyState.EMPTY -> {
                                                EmptyState(
                                                    title = stringResource(R.string.erke_square_empty_title),
                                                    icon = Icons.Rounded.Search,
                                                )
                                            }

                                            ErkeSquareBodyState.LIST -> {
                                                Column(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    filteredSquareItems.forEachIndexed { idx, activity ->
                                                        key("sq-${activity.id}") {
                                                            ErkeActivityCard(
                                                                activity = activity,
                                                                inSchedule = erkeEventId(activity.id) in scheduledEventIds,
                                                                shape = expressiveItemShape(idx, filteredSquareItems.size),
                                                                onClick = { detailActivity = activity },
                                                            )
                                                        }
                                                    }
                                                    if (squarePage in 1 until squareLastPage && !(squareLoading && filteredSquareItems.isEmpty())) {
                                                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                                            TextButton(
                                                                enabled = !squareLoading,
                                                                onClick = { loadSquare(reset = false) },
                                                            ) {
                                                                Text(
                                                                    stringResource(
                                                                        if (squareLoading) R.string.erke_loading_more else R.string.erke_load_more,
                                                                    ),
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    detailActivity?.let { selected ->
        ErkeActivityDetailSheet(
            activity = selected,
            inSchedule = erkeEventId(selected.id) in scheduledEventIds,
            isApplied = allMyActivities.any { it.id == selected.id },
            onDismiss = { detailActivity = null },
            onAddToSchedule = { target ->
                val cs =
                    buildErkeScheduleChangeSet(
                        snap = snap,
                        activity = target,
                        description = resources.getString(R.string.erke_schedule_change_desc, target.name),
                    )
                if (cs == null) {
                    actions.toast(resources.getString(R.string.erke_already_in_schedule_toast))
                } else {
                    actions.feedback(FeedbackEvent.SUCCESS)
                    actions.commit(
                        cs = cs,
                        message = resources.getString(R.string.erke_added_to_schedule_toast),
                        undoable = true,
                    )
                }
            },
            onApplied = { msg ->
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.toast(msg)
            },
        )
    }
}

@Composable
private fun ErkeOverviewCard(overview: ErkeOverview) {
    val scheme = MaterialTheme.colorScheme
    val campusTheme = LocalThemeScope.current.campus
    val heroBg = if (campusTheme) scheme.primaryContainer else scheme.surfaceContainerHigh
    val heroFg = if (campusTheme) scheme.onPrimaryContainer else scheme.onSurface
    ExpressiveHeroCard(containerColor = heroBg) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = formatErkePeriods(overview.totalPeriods),
                    style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = heroFg,
                )
                Text(
                    text = stringResource(R.string.erke_hours_unit),
                    style = MaterialTheme.typography.titleSmall,
                    color = heroFg.copy(alpha = 0.78f),
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Text(
                text =
                    stringResource(
                        R.string.erke_overview_sub,
                        overview.activitiesCount,
                        formatErkePeriods(overview.labourPeriods),
                    ),
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = heroFg.copy(alpha = 0.82f),
            )
            val meta =
                listOf(overview.studentName, overview.collegeName, overview.majorName)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = heroFg.copy(alpha = 0.74f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ErkeModuleRow(
    module: ErkeModuleProgress,
    onClick: () -> Unit,
) {
    val target = module.minPeriods.takeIf { it > 0.0 } ?: module.maxPeriods.takeIf { it > 0.0 } ?: 1.0
    val progress = (module.earnedPeriods / target).toFloat().coerceIn(0f, 1f)
    val animatedProgress =
        animateFloatAsState(
            targetValue = progress,
            animationSpec = MintTheme.spec(),
            label = "erke-module-progress",
        )
    val periodColor by
        animateColorAsState(
            targetValue =
                if (module.minPeriods > 0.0 && module.earnedPeriods >= module.minPeriods) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            animationSpec = MintTheme.effects(),
            label = "erke-module-period-color",
        )
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .mintClickable(role = Role.Button, onClick = onClick)
                .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = module.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text =
                    if (module.minPeriods > 0.0) {
                        stringResource(
                            R.string.erke_module_progress_value,
                            formatErkePeriods(module.earnedPeriods),
                            formatErkePeriods(module.minPeriods),
                        )
                    } else {
                        stringResource(R.string.erke_nav_hours, formatErkePeriods(module.earnedPeriods))
                    },
                style = MaterialTheme.typography.labelMedium,
                color = periodColor,
            )
        }
        LinearProgressIndicator(
            progress = { animatedProgress.value },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
    }
}

@Composable
private fun ErkeActivityCard(
    activity: ErkeActivity,
    inSchedule: Boolean,
    shape: Shape = MaterialTheme.shapes.large,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val visualState = resolveErkeActivityVisualState(activity)
    val isOngoing = visualState == ErkeActivityVisualState.ONGOING
    val isEnded = visualState == ErkeActivityVisualState.ENDED
    val cardColor =
        if (isOngoing) {
            scheme.primary.copy(alpha = 0.12f).compositeOver(MintTheme.card)
        } else {
            MintTheme.card
        }
    val titleColor = if (isEnded) scheme.onSurfaceVariant else scheme.onSurface
    MintCard(
        color = cardColor,
        shape = shape,
        onClick = onClick,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = activity.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (activity.periods > 0.0) {
                    ErkeBadge(
                        text = stringResource(R.string.erke_period_plus, formatErkePeriods(activity.periods)),
                        highlighted = !isEnded,
                    )
                }
            }
            val timeRange =
                listOf(activity.startedAtText, activity.endedAtText)
                    .filter { it.isNotBlank() }
                    .joinToString(" ~ ")
            if (timeRange.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = timeRange,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (activity.address.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Rounded.Place,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = activity.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val sub =
                    listOf(activity.groupName, activity.host)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (inSchedule) {
                    ErkeBadge(text = stringResource(R.string.erke_already_in_schedule), highlighted = true)
                }
            }
        }
    }
}

@Composable
private fun ErkePeriodRecordCard(
    record: ErkePeriodRecord,
    shape: Shape = MaterialTheme.shapes.large,
) {
    MintCard(shape = shape) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = record.activityName.ifBlank { record.sourceType },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta =
                    listOf(record.termLabel, record.createdAtText)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            ErkeBadge(
                text = stringResource(R.string.erke_period_plus, formatErkePeriods(record.periods)),
                highlighted = true,
            )
        }
    }
}

@Composable
private fun ErkeBadge(
    text: String,
    highlighted: Boolean,
) {
    val bg =
        if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        }
    val fg =
        if (highlighted) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    Box(
        modifier =
            Modifier
                .clip(CircleShape)
                .background(bg)
                .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun ErkeActivityDetailSheet(
    activity: ErkeActivity,
    inSchedule: Boolean,
    isApplied: Boolean,
    onDismiss: () -> Unit,
    onAddToSchedule: (ErkeActivity) -> Unit,
    onApplied: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var detail by remember(activity.id) { mutableStateOf<ErkeActivityDetail?>(null) }
    var loading by remember(activity.id) { mutableStateOf(true) }
    var applying by remember(activity.id) { mutableStateOf(false) }
    var justApplied by remember(activity.id) { mutableStateOf(false) }
    var showApplyConfirm by remember(activity.id) { mutableStateOf(false) }
    var applyError by remember(activity.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(activity.id) {
        loading = true
        detail = app.erke.loadActivityDetail(activity.id).getOrNull()
        loading = false
    }

    val shown = detail?.activity ?: activity
    val effectivelyApplied = isApplied || detail?.isApplied == true || justApplied
    val applyState = resolveErkeApplyState(shown, effectivelyApplied)

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = shown.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (shown.periods > 0.0 || shown.groupName.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (shown.periods > 0.0) {
                        ErkeBadge(
                            text = stringResource(R.string.erke_period_plus, formatErkePeriods(shown.periods)),
                            highlighted = true,
                        )
                    }
                    if (shown.groupName.isNotBlank()) {
                        ErkeBadge(text = shown.groupName, highlighted = false)
                    }
                }
            }

            val timeRange =
                listOf(shown.startedAtText, shown.endedAtText)
                    .filter { it.isNotBlank() }
                    .joinToString(" ~ ")
            if (timeRange.isNotBlank()) {
                ErkeDetailLine(stringResource(R.string.erke_detail_time), timeRange)
            }
            if (shown.address.isNotBlank()) {
                ErkeDetailLine(stringResource(R.string.erke_detail_address), shown.address)
            }
            val org =
                listOf(shown.host, detail?.departmentName.orEmpty(), detail?.stuOrgName.orEmpty())
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" · ")
            if (org.isNotBlank()) {
                ErkeDetailLine(stringResource(R.string.erke_detail_host), org)
            }
            if (shown.applyLimit > 0) {
                ErkeDetailLine(
                    stringResource(R.string.erke_detail_enrolled),
                    stringResource(R.string.erke_enrolled_ratio, shown.enrolledCount, shown.applyLimit),
                )
            }

            if (loading) {
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    MintProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            } else {
                detail?.content?.takeIf { it.isNotBlank() }?.let { content ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val records = detail?.participateRecords.orEmpty()
                if (records.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    SectionLabel(stringResource(R.string.erke_detail_participate_records))
                    records.forEach { rec ->
                        val range =
                            listOf(rec.startedAtText, rec.endedAtText)
                                .filter { it.isNotBlank() }
                                .joinToString(" ~ ")
                        Text(
                            text =
                                listOf(
                                    range,
                                    if (rec.periods > 0.0) stringResource(R.string.erke_period_plus, formatErkePeriods(rec.periods)) else "",
                                    rec.remark,
                                ).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            applyError?.let { err ->
                MintErrorBanner(message = err)
            }

            Spacer(Modifier.height(4.dp))
            when (applyState) {
                ErkeApplyButtonState.CAN_APPLY -> {
                    Button(
                        enabled = !applying && app.erke.isSupported,
                        onClick = { showApplyConfirm = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(
                            stringResource(
                                if (applying) R.string.erke_applying else R.string.erke_apply_action,
                            ),
                        )
                    }
                }

                ErkeApplyButtonState.APPLIED -> {
                    FilledTonalButton(
                        enabled = false,
                        onClick = {},
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.erke_apply_already_applied))
                    }
                }

                ErkeApplyButtonState.FULL -> {
                    FilledTonalButton(
                        enabled = false,
                        onClick = {},
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.erke_apply_full))
                    }
                }

                ErkeApplyButtonState.NOT_STARTED -> {
                    FilledTonalButton(
                        enabled = false,
                        onClick = {},
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.erke_apply_not_started))
                    }
                }

                ErkeApplyButtonState.CLOSED -> {
                    if (shown.applyStatus.isNotBlank()) {
                        FilledTonalButton(
                            enabled = false,
                            onClick = {},
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.erke_apply_closed))
                        }
                    }
                }
            }

            if (inSchedule) {
                FilledTonalButton(
                    onClick = { onAddToSchedule(shown) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.erke_already_in_schedule))
                }
            } else {
                FilledTonalButton(
                    onClick = { onAddToSchedule(shown) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.erke_add_to_schedule))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showApplyConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.erke_apply_confirm_title),
            text = stringResource(R.string.erke_apply_confirm_body, shown.name),
            confirm = stringResource(R.string.erke_apply_action),
            onConfirm = {
                showApplyConfirm = false
                scope.launch {
                    applying = true
                    applyError = null
                    app.erke
                        .applyActivity(shown.id)
                        .onSuccess { serverMsg ->
                            justApplied = true
                            val toastMsg =
                                if (shown.isApplyNeedAudit) {
                                    resources.getString(R.string.erke_apply_success_audit)
                                } else {
                                    serverMsg.ifBlank { resources.getString(R.string.erke_apply_success) }
                                }
                            onApplied(toastMsg)
                            app.erke.loadActivityDetail(shown.id).onSuccess { refreshed ->
                                detail = refreshed
                            }
                        }.onFailure { err ->
                            applyError = ErrorMessageMapper.mapMessage(ctx, err, R.string.erke_apply_failed)
                        }
                    applying = false
                }
            },
            onDismiss = { showApplyConfirm = false },
        )
    }
}

@Composable
private fun ErkeDetailLine(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
