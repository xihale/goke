package app.goke.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.campus.WorkStudyPhase
import app.goke.core.campus.WorkStudyState
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.CourseException
import app.goke.core.model.ExceptionType
import app.goke.core.model.Source
import app.goke.core.util.Ids
import app.goke.core.workstudy.LocalShiftOccurrence
import app.goke.core.workstudy.PlannedTimesheetEntry
import app.goke.core.workstudy.WorkStudyLogic
import app.goke.core.workstudy.WorkStudyMonthSummary
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TonalField
import app.goke.ui.icons.Work
import app.goke.ui.monthDayWeekday
import app.goke.ui.theme.LocalThemeScope
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val SHIFT_HM_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private const val REMOTE_FRESH_MS: Long = 60_000L

internal fun formatWorkStudyHours(hours: Double): String {
    val rounded = (hours * 10.0).roundToInt() / 10.0
    return if (abs(rounded - rounded.roundToInt()) < 0.05) {
        rounded.roundToInt().toString()
    } else {
        String.format(Locale.US, "%.1f", rounded)
    }
}

internal fun formatWorkStudyYuan(yuan: Double): String = String.format(Locale.US, "%.2f", yuan)

/** 「勤工俭学」：本地排班优先计算工时与薪酬，云端仅用于核对工时/时薪与向上报送（本地工时 > 云端工时才可推送）。 */
@Composable
fun WorkStudyScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val actions = LocalActions.current

    val snap by app.repo.snapshot.collectAsState()
    val settings by app.settings.flow.collectAsState()
    val wsState by app.workStudy.state.collectAsState()
    val notice by app.workStudyNotice.collectAsState()

    var selectedMonthStr by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val selectedMonth =
        remember(selectedMonthStr) {
            runCatching { YearMonth.parse(selectedMonthStr) }.getOrElse { YearMonth.now() }
        }
    var showConfig by remember { mutableStateOf(false) }
    var showPush by remember { mutableStateOf(false) }
    var showShiftImport by remember { mutableStateOf(false) }
    var pendingCancelShift by remember { mutableStateOf<LocalShiftOccurrence?>(null) }
    var loadingMonth by remember { mutableStateOf<String?>(null) }

    val effectiveJobId = settings.workStudyJobId.trim().ifEmpty { wsState.jobApplicationId.trim() }
    val monthCache = wsState.monthCache(selectedMonthStr)
    val hourlyWage =
        monthCache
            ?.brief
            ?.hourlyWage
            ?.takeIf { it > 0.0 } ?: settings.workStudyHourlyWage.toDouble()
    val remoteHours =
        monthCache?.let { cache ->
            cache.brief?.workingHours ?: cache.items.sumOf { it.workingHours }
        }
    val isBusy = wsState.phase == WorkStudyPhase.LOADING || wsState.phase == WorkStudyPhase.SUBMITTING
    val isOffline = wsState.phase == WorkStudyPhase.ERROR

    fun requestRefresh(
        month: String,
        jobId: String = effectiveJobId,
        clearNotice: Boolean = true,
    ) {
        loadingMonth = month
        if (clearNotice) app.workStudyNotice.value = null
        app.workStudy.clearError()
        app.workStudy.refresh(month, jobId)
    }

    // 首次进入或切换月份时自动平滑核对云端工时与时薪（绝不覆写本地课表）；失败时静默回退到按月离线缓存。
    LaunchedEffect(selectedMonthStr, app.workStudy.isSupported) {
        if (!app.workStudy.isSupported) return@LaunchedEffect
        app.workStudy.hydrate()
        val cur = app.workStudy.state.value
        val hydratedJobId = settings.workStudyJobId.trim().ifEmpty { cur.jobApplicationId.trim() }
        val cached = cur.monthCache(selectedMonthStr)
        val isFresh =
            cached != null &&
                cur.phase == WorkStudyPhase.IDLE &&
                (System.currentTimeMillis() - cached.lastSyncAt) < REMOTE_FRESH_MS
        if (!isFresh && !(cur.phase == WorkStudyPhase.LOADING && loadingMonth == selectedMonthStr)) {
            requestRefresh(selectedMonthStr, hydratedJobId, clearNotice = false)
        }
    }

    val summary =
        remember(snap, selectedMonth, hourlyWage, settings.workStudyOnePeriodOneHour) {
            WorkStudyLogic.summarizeMonth(
                snapshot = snap,
                month = selectedMonth,
                hourlyWage = hourlyWage,
                onePeriodOneHour = settings.workStudyOnePeriodOneHour,
            )
        }

    MintScreen(
        title = stringResource(R.string.work_study_title),
        onBack = onBack,
        actions = {
            if (app.workStudy.isSupported) {
                IconButton(
                    enabled = !isBusy,
                    onClick = { requestRefresh(selectedMonthStr) },
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.work_study_refresh_action))
                }
            }
            IconButton(onClick = { showConfig = true }) {
                Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.work_study_settings_action))
            }
        },
    ) {
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!app.workStudy.isSupported) {
                item(key = "unavailable") {
                    Text(
                        stringResource(R.string.adapter_unavailable_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item(key = "month-bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        onClick = {
                            selectedMonthStr = selectedMonth.minusMonths(1).toString()
                        },
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = stringResource(R.string.work_study_prev_month),
                        )
                    }
                    Text(
                        stringResource(R.string.work_study_month_label, selectedMonth.year, selectedMonth.monthValue),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    IconButton(
                        onClick = {
                            selectedMonthStr = selectedMonth.plusMonths(1).toString()
                        },
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.work_study_next_month),
                        )
                    }
                }
            }

            val noticeText = notice
            if (noticeText != null) {
                item(key = "notice") {
                    MintCard(color = MaterialTheme.colorScheme.errorContainer) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                noticeText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { app.workStudyNotice.value = null }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.close),
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "summary") {
                WorkStudySummaryCard(
                    summary = summary,
                    cloudSupported = app.workStudy.isSupported,
                    remoteHours = remoteHours,
                    isCheckingCloud = isBusy,
                    isOffline = isOffline,
                )
            }

            if (app.workStudy.isSupported) {
                item(key = "sync") {
                    Button(
                        enabled = wsState.phase != WorkStudyPhase.SUBMITTING && summary.shifts.isNotEmpty(),
                        onClick = { showPush = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        if (wsState.phase == WorkStudyPhase.SUBMITTING) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text(stringResource(R.string.work_study_push), maxLines = 1)
                        }
                    }
                }
            }

            if (summary.shifts.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        title = stringResource(R.string.work_study_empty_title),
                        hint = stringResource(R.string.work_study_empty_hint),
                        icon = Icons.Rounded.Work,
                        actionLabel = stringResource(R.string.work_study_import_shifts),
                        onAction = { showShiftImport = true },
                        modifier = Modifier.padding(top = 8.dp, start = 8.dp, end = 8.dp),
                    )
                }
            } else {
                item(key = "shifts-header") {
                    SectionLabel(
                        stringResource(R.string.work_study_shifts_section),
                        trailing = stringResource(R.string.work_study_shifts_count, summary.shifts.size),
                    )
                }
                item(key = "shifts") {
                    WorkStudyShiftsCard(summary.shifts, onRequestCancel = { pendingCancelShift = it })
                }
            }
        }
    }

    if (showConfig) {
        WorkStudyConfigDialog(
            initialWage = settings.workStudyHourlyWage,
            initialJobId = settings.workStudyJobId,
            initialOnePeriodOneHour = settings.workStudyOnePeriodOneHour,
            onDismiss = { showConfig = false },
            onSave = { wage, jobId, onePeriodOneHour ->
                showConfig = false
                app.settings.update {
                    it.copy(
                        workStudyHourlyWage = wage,
                        workStudyJobId = jobId,
                        workStudyOnePeriodOneHour = onePeriodOneHour,
                    )
                }
                if (app.workStudy.isSupported) requestRefresh(selectedMonthStr, jobId)
            },
        )
    }

    if (showShiftImport) ShiftImportSheet(onDismiss = { showShiftImport = false })

    if (showPush) {
        WorkStudyPushSheet(
            summary = summary,
            wsState = wsState,
            loadingMonth = loadingMonth,
            onePeriodOneHour = settings.workStudyOnePeriodOneHour,
            onOnePeriodOneHourChange = { enabled ->
                app.settings.update { it.copy(workStudyOnePeriodOneHour = enabled) }
            },
            onRefresh = { requestRefresh(selectedMonthStr) },
            onDismiss = { showPush = false },
            onSubmit = { entries, localTotalHours ->
                showPush = false
                app.workStudy.submitEntries(selectedMonthStr, effectiveJobId, entries, localTotalHours) { result ->
                    result
                        .onSuccess { count ->
                            actions.feedback(FeedbackEvent.SUCCESS)
                            val msg =
                                if (count == 0) {
                                    ctx.getString(R.string.work_study_push_nothing)
                                } else {
                                    ctx.getString(R.string.work_study_submit_done_toast, count)
                                }
                            actions.toast(msg)
                        }.onFailure { err ->
                            actions.toast(
                                ctx.getString(
                                    R.string.work_study_submit_failed_toast,
                                    err.message.orEmpty().ifBlank { err.javaClass.simpleName },
                                ),
                            )
                        }
                }
            },
        )
    }

    pendingCancelShift?.let { shift ->
        val dateText = ctx.monthDayWeekday(shift.date)
        ConfirmDialog(
            title = stringResource(R.string.work_study_cancel_shift_title),
            text = stringResource(R.string.work_study_cancel_shift_body, dateText),
            confirm = stringResource(R.string.work_study_shift_cancel),
            onConfirm = {
                pendingCancelShift = null
                val now = System.currentTimeMillis()
                val ex =
                    CourseException(
                        id = Ids.next(),
                        courseId = shift.courseId,
                        week = shift.week,
                        type = ExceptionType.CANCEL,
                        updatedAt = now,
                    )
                val cs =
                    ChangeSet(
                        id = Ids.next(),
                        description = ctx.getString(R.string.work_study_shift_cancel_desc, dateText),
                        source = Source.MANUAL,
                        createdAt = now,
                        changes = listOf(Change.Add(ex)),
                    )
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.commit(cs, ctx.getString(R.string.work_study_shift_cancel_toast, dateText))
            },
            onDismiss = { pendingCancelShift = null },
            danger = true,
        )
    }
}

/** 单张安静的汇总卡：左「已上工」右「预计」，底部一行直观对比云端/离线总工时与本地统计。 */
@Composable
private fun WorkStudySummaryCard(
    summary: WorkStudyMonthSummary,
    cloudSupported: Boolean,
    remoteHours: Double?,
    isCheckingCloud: Boolean,
    isOffline: Boolean,
) {
    val hasLocalData = summary.shifts.isNotEmpty()
    val workedHours = summary.workedHours
    val workedWage = summary.workedWage

    val scheme = MaterialTheme.colorScheme
    val campusTheme = LocalThemeScope.current.campus
    val heroBg = if (campusTheme) scheme.primaryContainer else scheme.surfaceContainerHigh
    val heroFg = if (campusTheme) scheme.onPrimaryContainer else scheme.onSurface
    val heroSubFg = if (campusTheme) scheme.onPrimaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant
    ExpressiveHeroCard(containerColor = heroBg) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SummaryColumn(
                label = stringResource(R.string.work_study_worked_label),
                wage = workedWage,
                hours = workedHours,
                hasData = true,
                emphasized = true,
                fg = heroFg,
                subFg = heroSubFg,
                modifier = Modifier.weight(1f),
            )
            SummaryColumn(
                label = stringResource(R.string.work_study_estimated_label),
                wage = summary.estimatedWage,
                hours = summary.totalHours,
                hasData = hasLocalData,
                emphasized = false,
                fg = heroFg,
                subFg = heroSubFg,
                modifier = Modifier.weight(1f),
            )
        }
        val showCloudRow = cloudSupported && (isCheckingCloud || remoteHours != null || isOffline)
        if (showCloudRow) {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = heroFg.copy(alpha = 0.16f),
            )
            when {
                isCheckingCloud -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = heroFg)
                        Text(
                            stringResource(R.string.work_study_cloud_checking),
                            style = MaterialTheme.typography.bodySmall,
                            color = heroSubFg,
                        )
                    }
                }

                remoteHours != null -> {
                    val diff = remember(summary, remoteHours) { WorkStudyLogic.compareWithRemote(summary, remoteHours) }
                    val statusText =
                        when {
                            isOffline && !hasLocalData -> {
                                stringResource(
                                    R.string.work_study_cloud_offline_only,
                                    formatWorkStudyHours(remoteHours),
                                )
                            }

                            isOffline && diff.isMatched -> {
                                stringResource(
                                    R.string.work_study_cloud_offline_matched,
                                    formatWorkStudyHours(diff.remoteHours),
                                )
                            }

                            isOffline -> {
                                stringResource(
                                    R.string.work_study_cloud_offline_diff,
                                    formatWorkStudyHours(diff.remoteHours),
                                    formatWorkStudyHours(diff.localHours),
                                )
                            }

                            !hasLocalData -> {
                                stringResource(
                                    R.string.work_study_cloud_only,
                                    formatWorkStudyHours(remoteHours),
                                )
                            }

                            diff.isMatched -> {
                                stringResource(
                                    R.string.work_study_cloud_matched,
                                    formatWorkStudyHours(diff.remoteHours),
                                )
                            }

                            else -> {
                                stringResource(
                                    R.string.work_study_cloud_diff,
                                    formatWorkStudyHours(diff.remoteHours),
                                    formatWorkStudyHours(diff.localHours),
                                )
                            }
                        }
                    val statusColor = if (isOffline) heroSubFg else heroFg
                    Text(
                        statusText,
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = statusColor,
                    )
                }

                isOffline -> {
                    Text(
                        stringResource(R.string.work_study_cloud_offline_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = heroSubFg,
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryColumn(
    label: String,
    wage: Double,
    hours: Double,
    hasData: Boolean,
    emphasized: Boolean,
    fg: Color,
    subFg: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = subFg)
        if (hasData) {
            Text(
                stringResource(R.string.work_study_wage_value, formatWorkStudyYuan(wage)),
                style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = if (emphasized) fg else subFg,
                maxLines = 1,
            )
            Text(
                stringResource(R.string.work_study_hours_value, formatWorkStudyHours(hours)),
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = subFg,
            )
        } else {
            Text(
                stringResource(R.string.work_study_no_data),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = subFg,
                maxLines = 1,
            )
        }
    }
}

/**
 * 报送前确认：必须先拿到本月远端最新工时才允许提交，自动跳过系统已有日期（绝不覆盖），
 * 默认仅报送截至今天的排班，并可选「1 节课按 1 小时前后扩充」实时预览时段。
 */
@Composable
private fun WorkStudyPushSheet(
    summary: WorkStudyMonthSummary,
    wsState: WorkStudyState,
    loadingMonth: String?,
    onePeriodOneHour: Boolean,
    onOnePeriodOneHourChange: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: (List<PlannedTimesheetEntry>, Double) -> Unit,
) {
    val ctx = LocalContext.current
    val monthStr = remember(summary.month) { summary.month.toString() }
    val openedAt = remember(monthStr) { System.currentTimeMillis() }
    val monthCache = wsState.monthCache(monthStr)
    val lastSyncAt = monthCache?.lastSyncAt
    val isRemoteFresh =
        lastSyncAt != null &&
            wsState.phase == WorkStudyPhase.IDLE &&
            (openedAt - lastSyncAt) < REMOTE_FRESH_MS

    LaunchedEffect(monthStr) {
        if (!isRemoteFresh && !(wsState.phase == WorkStudyPhase.LOADING && loadingMonth == monthStr)) {
            onRefresh()
        }
    }

    var expand by rememberSaveable(monthStr) { mutableStateOf(onePeriodOneHour) }
    var includeFuture by rememberSaveable(monthStr) { mutableStateOf(false) }
    val today = remember { LocalDate.now() }

    val existingDates =
        remember(isRemoteFresh, monthCache) {
            if (isRemoteFresh) {
                monthCache
                    ?.items
                    .orEmpty()
                    .map { it.workDate.trim() }
                    .toSet()
            } else {
                emptySet()
            }
        }
    val cloudHours =
        remember(isRemoteFresh, monthCache) {
            if (isRemoteFresh && monthCache != null) {
                monthCache.brief?.workingHours ?: monthCache.items.sumOf { it.workingHours }
            } else {
                0.0
            }
        }
    val localHoursInScope =
        remember(summary, expand, includeFuture, today) {
            summary.shifts
                .filter { includeFuture || !it.date.isAfter(today) }
                .sumOf { shift ->
                    if (expand) {
                        (shift.endPeriod - shift.startPeriod + 1).coerceAtLeast(0).toDouble()
                    } else {
                        shift.hours
                    }
                }
        }
    val canPushHours = isRemoteFresh && WorkStudyLogic.canPushToCloud(localHoursInScope, cloudHours)
    val localDates =
        remember(summary) {
            summary.shifts
                .map { it.date }
                .distinct()
                .sorted()
        }
    val skippedLocalDays = remember(localDates, existingDates) { localDates.count { it.toString() in existingDates } }
    val allMissingDays = remember(localDates, existingDates) { localDates.count { it.toString() !in existingDates } }
    val futureMissingDays =
        remember(localDates, existingDates, today) {
            localDates.count { it.isAfter(today) && it.toString() !in existingDates }
        }
    val entries =
        remember(isRemoteFresh, summary, existingDates, expand, includeFuture, today) {
            if (!isRemoteFresh) {
                emptyList()
            } else {
                WorkStudyLogic.planFromLocalShifts(
                    summary = summary,
                    existingDates = existingDates,
                    onePeriodOneHour = expand,
                    maxDate = if (includeFuture) null else today,
                )
            }
        }
    val totalHours = remember(entries) { entries.sumOf { it.hours } }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.work_study_push_title, summary.month.monthValue),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            if (isRemoteFresh) {
                Text(
                    stringResource(
                        R.string.work_study_push_hours_compare,
                        formatWorkStudyHours(localHoursInScope),
                        formatWorkStudyHours(cloudHours),
                    ),
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = if (canPushHours) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when {
                wsState.phase == WorkStudyPhase.ERROR -> {
                    MintCard(color = MaterialTheme.colorScheme.errorContainer) {
                        Text(
                            wsState.message?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.work_study_push_sync_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    FilledTonalButton(
                        onClick = onRefresh,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.work_study_push_retry))
                    }
                }

                !isRemoteFresh -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                stringResource(R.string.work_study_push_checking),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                stringResource(R.string.work_study_push_checking_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                allMissingDays == 0 -> {
                    MintCard(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)) {
                        Text(
                            stringResource(R.string.work_study_push_nothing),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        if (skippedLocalDays > 0) {
                            Text(
                                stringResource(R.string.work_study_push_all_synced_sub, skippedLocalDays),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                else -> {
                    val summaryLine =
                        when {
                            skippedLocalDays > 0 -> {
                                stringResource(R.string.work_study_push_diff_summary, skippedLocalDays, entries.size)
                            }

                            existingDates.isNotEmpty() -> {
                                stringResource(R.string.work_study_push_diff_remote_only, existingDates.size, entries.size)
                            }

                            else -> {
                                stringResource(R.string.work_study_push_diff_none_remote, entries.size)
                            }
                        }
                    Text(
                        summaryLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (futureMissingDays > 0) {
                        SwitchRow(
                            stringResource(R.string.work_study_include_future),
                            stringResource(R.string.work_study_include_future_sub, futureMissingDays),
                            includeFuture,
                        ) { includeFuture = it }
                    }
                    SwitchRow(
                        stringResource(R.string.work_study_one_period_one_hour),
                        stringResource(R.string.work_study_one_period_one_hour_sub),
                        expand,
                    ) {
                        expand = it
                        onOnePeriodOneHourChange(it)
                    }
                    if (!canPushHours) {
                        MintCard(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Text(
                                stringResource(R.string.work_study_push_blocked_hours),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (entries.isEmpty()) {
                        Text(
                            stringResource(R.string.work_study_push_only_future, futureMissingDays),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(
                            Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            entries.forEachIndexed { idx, entry ->
                                val label =
                                    runCatching { ctx.monthDayWeekday(LocalDate.parse(entry.workDate)) }
                                        .getOrDefault(entry.workDate)
                                ExpressiveGroupItem(index = idx, count = entries.size) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Text(
                                                entry.timeSequence.joinToString(" / "),
                                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            stringResource(R.string.work_study_hours_value, formatWorkStudyHours(entry.hours)),
                                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val submitLabel =
                when {
                    isRemoteFresh && !canPushHours && allMissingDays > 0 -> {
                        stringResource(R.string.work_study_push_blocked_hours)
                    }

                    canPushHours && entries.isNotEmpty() -> {
                        stringResource(R.string.work_study_submit_action, entries.size, formatWorkStudyHours(totalHours))
                    }

                    isRemoteFresh && allMissingDays == 0 -> {
                        stringResource(R.string.work_study_push_synced_action)
                    }

                    !isRemoteFresh && wsState.phase != WorkStudyPhase.ERROR -> {
                        stringResource(R.string.work_study_push_checking)
                    }

                    else -> {
                        stringResource(R.string.work_study_push_nothing_action)
                    }
                }
            Button(
                enabled = canPushHours && entries.isNotEmpty(),
                onClick = { onSubmit(entries, localHoursInScope) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(submitLabel)
            }
        }
    }
}

@Composable
private fun WorkStudyShiftsCard(
    shifts: List<LocalShiftOccurrence>,
    onRequestCancel: (LocalShiftOccurrence) -> Unit,
) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        shifts.forEachIndexed { idx, shift ->
            ExpressiveGroupItem(index = idx, count = shifts.size) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    val timeLabel = "${shift.startTime.format(SHIFT_HM_FMT)}–${shift.endTime.format(SHIFT_HM_FMT)}"
                    val tone =
                        if (shift.worked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                ctx.monthDayWeekday(shift.date),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = tone,
                            )
                            Text(
                                timeLabel,
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            stringResource(R.string.work_study_hours_value, formatWorkStudyHours(shift.hours)),
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!shift.worked) {
                            IconButton(onClick = { onRequestCancel(shift) }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.work_study_shift_cancel),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkStudyConfigDialog(
    initialWage: Float,
    initialJobId: String,
    initialOnePeriodOneHour: Boolean,
    onDismiss: () -> Unit,
    onSave: (Float, String, Boolean) -> Unit,
) {
    var wageText by remember { mutableStateOf(String.format(Locale.US, "%.1f", initialWage)) }
    var jobIdText by remember { mutableStateOf(initialJobId) }
    var onePeriodOneHour by remember { mutableStateOf(initialOnePeriodOneHour) }
    val parsedWage = wageText.trim().toFloatOrNull()
    val valid = parsedWage != null && parsedWage > 0f

    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.work_study_config_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TonalField(
                    label = stringResource(R.string.work_study_wage_field_label),
                    value = wageText,
                    onChange = { wageText = it },
                    placeholder = stringResource(R.string.work_study_wage_field_placeholder),
                    singleLine = true,
                )
                TonalField(
                    label = stringResource(R.string.work_study_job_id_field_label),
                    value = jobIdText,
                    onChange = { jobIdText = it },
                    placeholder = stringResource(R.string.work_study_job_id_field_placeholder),
                    singleLine = true,
                )
                SwitchRow(
                    stringResource(R.string.work_study_one_period_one_hour),
                    stringResource(R.string.work_study_one_period_one_hour_sub),
                    onePeriodOneHour,
                ) { onePeriodOneHour = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onSave(parsedWage ?: initialWage, jobIdText.trim(), onePeriodOneHour) },
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
