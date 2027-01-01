package app.goke.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.campus.WorkStudyPhase
import app.goke.core.campus.WorkStudyState
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.CourseException
import app.goke.core.model.ExceptionType
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.util.Ids
import app.goke.core.workstudy.LocalShiftOccurrence
import app.goke.core.workstudy.PlannedTimesheetEntry
import app.goke.core.workstudy.WorkStudyBalancePlan
import app.goke.core.workstudy.WorkStudyBalancePlanner
import app.goke.core.workstudy.WorkStudyCarryInInfo
import app.goke.core.workstudy.WorkStudyCarryoverRecord
import app.goke.core.workstudy.WorkStudyCarryoverSource
import app.goke.core.workstudy.WorkStudyEntryMeta
import app.goke.core.workstudy.WorkStudyLogic
import app.goke.core.workstudy.WorkStudyMonthSummary
import app.goke.core.workstudy.WorkStudyPolicy
import app.goke.core.workstudy.WorkStudyPreviewLabels
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.OnJxfwAuthReturn
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.AnimatedErrorBanner
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ErrorMessageMapper
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintErrorBanner
import app.goke.ui.components.MintOverflowMenu
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.SingleFieldInputDialog
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TonalField
import app.goke.ui.components.mintAnimateItem
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.CalendarMonth
import app.goke.ui.icons.UploadFile
import app.goke.ui.icons.Work
import app.goke.ui.monthDayWeekday
import app.goke.ui.theme.LocalThemeScope
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current

    val snap by app.repo.snapshot.collectAsStateWithLifecycle()
    val settings by app.settings.flow.collectAsStateWithLifecycle()
    val wsState by app.workStudy.state.collectAsStateWithLifecycle()
    val jxfwState by app.jxfw.state.collectAsStateWithLifecycle()
    val notice by app.workStudyNotice.collectAsStateWithLifecycle()

    var selectedMonthStr by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val selectedMonth =
        remember(selectedMonthStr) {
            runCatching { YearMonth.parse(selectedMonthStr) }.getOrElse { YearMonth.now() }
        }
    var showConfig by remember { mutableStateOf(false) }
    var showPush by remember { mutableStateOf(false) }
    var showShiftImport by remember { mutableStateOf(false) }
    var showCarryoverDialog by remember { mutableStateOf(false) }
    var pendingCarryoverPrompt by remember { mutableStateOf<WorkStudyCarryoverRecord?>(null) }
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
    val needsRelogin = ErrorMessageMapper.suggestsRelogin(wsState.message)
    val needsLogin = !jxfwState.loggedIn || needsRelogin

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
        withContext(Dispatchers.IO) {
            app.workStudy.hydrate()
            app.jxfw.hydrate()
        }
        if (!app.jxfw.state.value.loggedIn) return@LaunchedEffect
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

    OnJxfwAuthReturn(nav = nav) {
        if (app.workStudy.isSupported && !isBusy) {
            requestRefresh(selectedMonthStr)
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
    val policy =
        remember(
            settings.workStudyBalanceEnabled,
            settings.workStudyWeeklyCapHours,
            settings.workStudyMonthlyCapHours,
        ) {
            settings.workStudyPolicy
        }
    val recordedCarryovers =
        remember(settings.workStudyCarryoverJson) {
            settings.workStudyCarryovers
        }
    val carryInSources =
        remember(snap, selectedMonth, recordedCarryovers, hourlyWage, settings.workStudyOnePeriodOneHour, policy) {
            WorkStudyBalancePlanner.resolveCarryIn(
                snapshot = snap,
                targetMonth = selectedMonth,
                recordedCarryovers = recordedCarryovers,
                hourlyWage = hourlyWage,
                onePeriodOneHour = settings.workStudyOnePeriodOneHour,
                policy = policy,
            )
        }
    val defaultIncludeCarryIn = remember(carryInSources) { carryInSources.any { it.isRecorded } }
    var includeCarryIn by rememberSaveable(selectedMonthStr, defaultIncludeCarryIn) { mutableStateOf(defaultIncludeCarryIn) }
    val activeCarryIn = remember(carryInSources, includeCarryIn) { if (includeCarryIn) carryInSources else emptyList() }
    val balancePlan =
        remember(snap, summary, monthCache?.items, activeCarryIn, policy, settings.workStudyOnePeriodOneHour) {
            WorkStudyBalancePlanner.planMonth(
                snapshot = snap,
                summary = summary,
                remoteItems = monthCache?.items.orEmpty(),
                carryIn = activeCarryIn,
                policy = policy,
                onePeriodOneHour = settings.workStudyOnePeriodOneHour,
            )
        }
    val recordedCarryOutForMonth =
        remember(recordedCarryovers, selectedMonthStr) {
            recordedCarryovers.firstOrNull { it.sourceMonth == selectedMonthStr }
        }

    fun saveCarryoverMinutes(
        minutes: Int,
        source: WorkStudyCarryoverSource,
        sourceReportedMinutes: Int = balancePlan.totalReportableMinutes,
    ) {
        val targetMonth = selectedMonth.plusMonths(1)
        val record =
            WorkStudyCarryoverRecord(
                sourceMonth = selectedMonthStr,
                targetMonth = targetMonth.toString(),
                minutes = minutes,
                sourceActualMinutes = balancePlan.actualMinutes,
                sourceReportedMinutes = sourceReportedMinutes,
                source = source,
                updatedAt = System.currentTimeMillis(),
            )
        app.settings.update { cur ->
            val next = WorkStudyBalancePlanner.upsertCarryover(cur.workStudyCarryovers, record)
            cur.copy(workStudyCarryoverJson = WorkStudyBalancePlanner.encodeCarryovers(next))
        }
        actions.feedback(FeedbackEvent.SUCCESS)
        val msg =
            if (minutes > 0) {
                resources.getString(
                    R.string.work_study_carryover_saved_toast,
                    formatWorkStudyHours(minutes / 60.0),
                    targetMonth.monthValue,
                )
            } else {
                resources.getString(R.string.work_study_carryover_declined_toast, targetMonth.monthValue)
            }
        actions.toast(msg)
    }

    fun previewPlanOnTimetable(plan: WorkStudyBalancePlan) {
        val labels =
            WorkStudyPreviewLabels(
                shavedOutName = resources.getString(R.string.work_study_preview_shaved),
                keptAfterShaveTemplate = resources.getString(R.string.work_study_preview_kept_fmt),
                valleyFillTemplate = resources.getString(R.string.work_study_preview_fill_fmt),
                carryInTemplate = resources.getString(R.string.work_study_preview_carry_fmt),
                fromMonthTemplate = resources.getString(R.string.work_study_preview_from_month_fmt),
                fromDateTemplate = resources.getString(R.string.work_study_preview_from_date_fmt),
            )
        val preview =
            WorkStudyBalancePlanner.buildTimetablePreview(
                snapshot = snap,
                summary = summary,
                plan = plan,
                labels = labels,
            )
        if (preview.isEmpty) {
            actions.toast(resources.getString(R.string.work_study_balance_preview_empty_toast))
            return
        }
        app.advanced.stageSyncDiffPreview(preview.before, preview.after, preview.report)
        nav.tab = Tab.TIMETABLE
        nav.clearToRoot()
    }

    var actionsMenuOpen by remember { mutableStateOf(false) }

    MintScreen(
        title = stringResource(R.string.work_study_title),
        onBack = onBack,
        actions = {
            Box {
                IconButton(onClick = { actionsMenuOpen = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.more_options))
                }
                MintOverflowMenu(
                    expanded = actionsMenuOpen,
                    onDismissRequest = { actionsMenuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.work_study_import_shifts)) },
                        leadingIcon = { Icon(Icons.Rounded.UploadFile, contentDescription = null) },
                        onClick = {
                            actionsMenuOpen = false
                            showShiftImport = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.work_study_settings_action)) },
                        leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                        onClick = {
                            actionsMenuOpen = false
                            showConfig = true
                        },
                    )
                }
            }
        },
        onRefresh =
            if (app.workStudy.isSupported) {
                { requestRefresh(selectedMonthStr) }
            } else {
                null
            },
        isRefreshing = isBusy,
        refreshContentDescription = stringResource(R.string.work_study_refresh_action),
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
                        modifier = mintAnimateItem(),
                    )
                }
            }

            item(key = "month-bar") {
                Row(
                    modifier = mintAnimateItem().fillMaxWidth(),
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

            item(key = "notice") {
                AnimatedErrorBanner(
                    error = notice,
                    modifier = mintAnimateItem(),
                    label = "work-study-notice",
                ) { noticeText ->
                    MintErrorBanner(
                        message = noticeText,
                        primaryActionLabel = stringResource(R.string.close),
                        onPrimaryAction = { app.workStudyNotice.value = null },
                    )
                }
            }

            item(key = "summary") {
                WorkStudySummaryCard(
                    summary = summary,
                    balancePlan = balancePlan,
                    cloudSupported = app.workStudy.isSupported,
                    remoteHours = remoteHours,
                    isCheckingCloud = isBusy,
                    isOffline = isOffline,
                    needsLogin = needsLogin,
                    needsRelogin = needsRelogin,
                    onOpenJxfw = { nav.push(Route.Jxfw(returnToCaller = true)) },
                    onRetry = { requestRefresh(selectedMonthStr) },
                    modifier = mintAnimateItem(),
                )
            }

            if (app.workStudy.isSupported) {
                item(key = "sync") {
                    val hasPushableContent = summary.shifts.isNotEmpty() || activeCarryIn.isNotEmpty()
                    Button(
                        enabled = wsState.phase != WorkStudyPhase.SUBMITTING && hasPushableContent,
                        onClick = { showPush = true },
                        modifier = mintAnimateItem().fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        MintContentSwap(
                            targetState = wsState.phase == WorkStudyPhase.SUBMITTING,
                            contentAlignment = Alignment.Center,
                            label = "work-study-push-action",
                        ) { submitting ->
                            if (submitting) {
                                MintProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Text(stringResource(R.string.work_study_push), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            if (policy.enabled && (balancePlan.hasBalancedChanges || carryInSources.isNotEmpty() || recordedCarryOutForMonth != null)) {
                item(key = "balance") {
                    WorkStudyBalanceSection(
                        plan = balancePlan,
                        carryInSources = carryInSources,
                        includeCarryIn = includeCarryIn,
                        onIncludeCarryInChange = { includeCarryIn = it },
                        recordedCarryOut = recordedCarryOutForMonth,
                        onAcceptCarryOut = {
                            saveCarryoverMinutes(balancePlan.carryOutMinutes, WorkStudyCarryoverSource.MANUAL)
                        },
                        onDeclineCarryOut = {
                            saveCarryoverMinutes(0, WorkStudyCarryoverSource.MANUAL)
                        },
                        onPreviewTimetable = { previewPlanOnTimetable(balancePlan) },
                        onManageCarryover = { showCarryoverDialog = true },
                        modifier = mintAnimateItem(),
                    )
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
                        modifier = mintAnimateItem().padding(top = 8.dp, start = 8.dp, end = 8.dp),
                    )
                }
            } else {
                item(key = "shifts-header") {
                    SectionLabel(
                        stringResource(R.string.work_study_shifts_section),
                        modifier = mintAnimateItem(),
                        trailing = stringResource(R.string.work_study_shifts_count, summary.shifts.size),
                    )
                }
                item(key = "shifts") {
                    WorkStudyShiftsCard(
                        summary.shifts,
                        onRequestCancel = { pendingCancelShift = it },
                        modifier = mintAnimateItem(),
                    )
                }
            }
        }
    }

    if (showConfig) {
        WorkStudyConfigDialog(
            initialWage = settings.workStudyHourlyWage,
            initialJobId = settings.workStudyJobId,
            initialOnePeriodOneHour = settings.workStudyOnePeriodOneHour,
            initialBalanceEnabled = settings.workStudyBalanceEnabled,
            initialWeeklyCap = settings.workStudyWeeklyCapHours,
            initialMonthlyCap = settings.workStudyMonthlyCapHours,
            onDismiss = { showConfig = false },
            onSave = { wage, jobId, onePeriodOneHour, balanceEnabled, weeklyCap, monthlyCap ->
                showConfig = false
                app.settings.update {
                    it.copy(
                        workStudyHourlyWage = wage,
                        workStudyJobId = jobId,
                        workStudyOnePeriodOneHour = onePeriodOneHour,
                        workStudyBalanceEnabled = balanceEnabled,
                        workStudyWeeklyCapHours = weeklyCap,
                        workStudyMonthlyCapHours = monthlyCap,
                    )
                }
                if (app.workStudy.isSupported) requestRefresh(selectedMonthStr, jobId)
            },
        )
    }

    if (showCarryoverDialog) {
        WorkStudyCarryoverDialog(
            month = selectedMonth,
            plan = balancePlan,
            recordedCarryOut = recordedCarryOutForMonth,
            onDismiss = { showCarryoverDialog = false },
            onSave = { minutes ->
                showCarryoverDialog = false
                saveCarryoverMinutes(minutes, WorkStudyCarryoverSource.MANUAL)
            },
            onResetAuto = {
                showCarryoverDialog = false
                app.settings.update { cur ->
                    val next = WorkStudyBalancePlanner.removeCarryover(cur.workStudyCarryovers, selectedMonthStr)
                    cur.copy(workStudyCarryoverJson = WorkStudyBalancePlanner.encodeCarryovers(next))
                }
                actions.toast(resources.getString(R.string.work_study_carryover_reset_toast, selectedMonth.monthValue))
            },
        )
    }

    if (showShiftImport) ShiftImportSheet(onDismiss = { showShiftImport = false })

    if (showPush) {
        WorkStudyPushSheet(
            snapshot = snap,
            summary = summary,
            wsState = wsState,
            loadingMonth = loadingMonth,
            onePeriodOneHour = settings.workStudyOnePeriodOneHour,
            policy = policy,
            carryInSources = carryInSources,
            includeCarryIn = includeCarryIn,
            onIncludeCarryInChange = { includeCarryIn = it },
            onOnePeriodOneHourChange = { enabled ->
                app.settings.update { it.copy(workStudyOnePeriodOneHour = enabled) }
            },
            onBalanceEnabledChange = { enabled ->
                app.settings.update { it.copy(workStudyBalanceEnabled = enabled) }
            },
            onPreviewTimetable = { previewPlan ->
                showPush = false
                previewPlanOnTimetable(previewPlan)
            },
            onRefresh = { requestRefresh(selectedMonthStr) },
            onOpenJxfw = {
                showPush = false
                nav.push(Route.Jxfw(returnToCaller = true))
            },
            onDismiss = { showPush = false },
            onSubmit = { entries, localTotalHours, suggestedCarryover ->
                showPush = false
                app.workStudy.submitEntries(selectedMonthStr, effectiveJobId, entries, localTotalHours) { result ->
                    result
                        .onSuccess { count ->
                            actions.feedback(FeedbackEvent.SUCCESS)
                            val msg =
                                if (count == 0) {
                                    resources.getString(R.string.work_study_push_nothing)
                                } else {
                                    resources.getString(R.string.work_study_submit_done_toast, count)
                                }
                            actions.toast(msg)
                            if (count > 0 && policy.enabled && suggestedCarryover != null && recordedCarryOutForMonth?.source != WorkStudyCarryoverSource.MANUAL) {
                                pendingCarryoverPrompt = suggestedCarryover
                            }
                        }.onFailure { err ->
                            actions.toast(
                                resources.getString(
                                    R.string.work_study_submit_failed_toast,
                                    ErrorMessageMapper.mapMessage(ctx, err),
                                ),
                            )
                        }
                }
            },
        )
    }

    pendingCarryoverPrompt?.let { record ->
        val nextMonthVal = selectedMonth.plusMonths(1).monthValue
        ConfirmDialog(
            title = stringResource(R.string.work_study_carryover_confirm_title, nextMonthVal),
            text =
                stringResource(
                    R.string.work_study_carryover_confirm_body,
                    formatWorkStudyHours(record.hours),
                    nextMonthVal,
                ),
            confirm = stringResource(R.string.work_study_carryover_confirm_yes),
            onConfirm = {
                saveCarryoverMinutes(
                    minutes = record.minutes,
                    source = WorkStudyCarryoverSource.SUBMITTED,
                    sourceReportedMinutes = record.sourceReportedMinutes,
                )
            },
            neutral = stringResource(R.string.work_study_carryover_confirm_no),
            onNeutral = {
                saveCarryoverMinutes(
                    minutes = 0,
                    source = WorkStudyCarryoverSource.MANUAL,
                    sourceReportedMinutes = record.sourceReportedMinutes,
                )
            },
            onDismiss = { pendingCarryoverPrompt = null },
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
                        description = resources.getString(R.string.work_study_shift_cancel_desc, dateText),
                        source = Source.MANUAL,
                        createdAt = now,
                        changes = listOf(Change.Add(ex)),
                    )
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.commit(cs, resources.getString(R.string.work_study_shift_cancel_toast, dateText))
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
    balancePlan: WorkStudyBalancePlan,
    cloudSupported: Boolean,
    remoteHours: Double?,
    isCheckingCloud: Boolean,
    isOffline: Boolean,
    needsLogin: Boolean,
    needsRelogin: Boolean,
    onOpenJxfw: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasLocalData = summary.shifts.isNotEmpty()
    val workedHours = summary.workedHours
    val workedWage = summary.workedWage

    val scheme = MaterialTheme.colorScheme
    val campusTheme = LocalThemeScope.current.campus
    val heroBg = if (campusTheme) scheme.primaryContainer else scheme.surfaceContainerHigh
    val heroFg = if (campusTheme) scheme.onPrimaryContainer else scheme.onSurface
    val heroSubFg = if (campusTheme) scheme.onPrimaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant
    ExpressiveHeroCard(modifier = modifier, containerColor = heroBg) {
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
        if (balancePlan.policy.enabled) {
            val capText =
                if (balancePlan.carryOutMinutes > 0) {
                    stringResource(
                        R.string.work_study_balance_cap_summary,
                        formatWorkStudyHours(balancePlan.totalReportableHours),
                        formatWorkStudyHours(balancePlan.policy.monthlyCapHours),
                        formatWorkStudyHours(balancePlan.carryOutHours),
                    )
                } else {
                    stringResource(
                        R.string.work_study_balance_cap_line,
                        formatWorkStudyHours(balancePlan.policy.weeklyCapHours),
                        formatWorkStudyHours(balancePlan.policy.monthlyCapHours),
                    )
                }
            Text(
                capText,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = heroSubFg,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        val cloudRowState: WorkStudyCloudRowState? =
            if (!cloudSupported) {
                null
            } else {
                when {
                    isCheckingCloud -> {
                        WorkStudyCloudRowState.Checking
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
                        WorkStudyCloudRowState.RemoteStatus(
                            statusText = statusText,
                            isOffline = isOffline,
                            needsRelogin = needsRelogin,
                            needsLogin = needsLogin,
                        )
                    }

                    needsLogin -> {
                        WorkStudyCloudRowState.NeedLogin
                    }

                    isOffline -> {
                        WorkStudyCloudRowState.OfflineEmpty
                    }

                    else -> {
                        null
                    }
                }
            }
        var cachedCloudRowState by remember { mutableStateOf(cloudRowState) }
        if (cloudRowState != null) {
            cachedCloudRowState = cloudRowState
        }
        val showCloudRow = cloudRowState != null
        AnimatedVisibility(
            visible = showCloudRow,
            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
            label = "work-study-cloud-row-visibility",
        ) {
            val activeState = cachedCloudRowState
            if (activeState != null) {
                Column(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(10.dp))
                    MintContentSwap(
                        targetState = activeState,
                        modifier = Modifier.fillMaxWidth(),
                        animateSize = true,
                        contentKey = { state ->
                            when (state) {
                                WorkStudyCloudRowState.Checking -> "checking"
                                is WorkStudyCloudRowState.RemoteStatus -> "remote-${state.isOffline || state.needsRelogin}"
                                WorkStudyCloudRowState.NeedLogin -> "need-login"
                                WorkStudyCloudRowState.OfflineEmpty -> "offline-empty"
                            }
                        },
                        label = "work-study-cloud-row",
                    ) { state ->
                        when (state) {
                            WorkStudyCloudRowState.Checking -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    MintProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = heroFg)
                                    Text(
                                        stringResource(R.string.work_study_cloud_checking),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = heroSubFg,
                                    )
                                }
                            }

                            is WorkStudyCloudRowState.RemoteStatus -> {
                                val statusColor = if (state.isOffline) heroSubFg else heroFg
                                if (state.isOffline || state.needsRelogin) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            state.statusText,
                                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                            color = statusColor,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(
                                            enabled = showCloudRow,
                                            onClick = if (state.needsLogin) onOpenJxfw else onRetry,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        ) {
                                            Text(
                                                stringResource(
                                                    if (state.needsLogin) R.string.work_study_go_login else R.string.error_banner_retry,
                                                ),
                                                color = heroFg,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        state.statusText,
                                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                        color = statusColor,
                                    )
                                }
                            }

                            WorkStudyCloudRowState.NeedLogin -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.work_study_cloud_need_login),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = heroSubFg,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        enabled = showCloudRow,
                                        onClick = onOpenJxfw,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            stringResource(R.string.work_study_go_login),
                                            color = heroFg,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            WorkStudyCloudRowState.OfflineEmpty -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.work_study_cloud_offline_empty),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = heroSubFg,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        enabled = showCloudRow,
                                        onClick = onRetry,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            stringResource(R.string.error_banner_retry),
                                            color = heroFg,
                                            maxLines = 1,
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

private sealed interface WorkStudyCloudRowState {
    data object Checking : WorkStudyCloudRowState

    data class RemoteStatus(
        val statusText: String,
        val isOffline: Boolean,
        val needsRelogin: Boolean,
        val needsLogin: Boolean,
    ) : WorkStudyCloudRowState

    data object NeedLogin : WorkStudyCloudRowState

    data object OfflineEmpty : WorkStudyCloudRowState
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

/** 极简 ExpressiveGroup「调剂」分组：零分隔线、零冗长副标题，周明细默认折叠保持呼吸感。 */
@Composable
private fun WorkStudyBalanceSection(
    plan: WorkStudyBalancePlan,
    carryInSources: List<WorkStudyCarryInInfo>,
    includeCarryIn: Boolean,
    onIncludeCarryInChange: (Boolean) -> Unit,
    recordedCarryOut: WorkStudyCarryoverRecord?,
    onAcceptCarryOut: () -> Unit,
    onDeclineCarryOut: () -> Unit,
    onPreviewTimetable: () -> Unit,
    onManageCarryover: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var weeksExpanded by rememberSaveable(plan.month.toString()) { mutableStateOf(false) }
    val showCarryIn = carryInSources.isNotEmpty()
    val showCarryOut = plan.carryOutMinutes > 0 || recordedCarryOut != null
    val activeWeeks = remember(plan.weeks) { plan.weeks.filter { it.rawMinutes > 0 || it.lockedMinutes > 0 || it.plannedMinutes > 0 } }
    val showWeeks = activeWeeks.isNotEmpty()
    val rowCount = (if (showCarryIn) 1 else 0) + (if (showCarryOut) 1 else 0) + (if (showWeeks) 1 else 0)
    if (rowCount == 0) return

    val adjustedWeekCount = remember(activeWeeks) { activeWeeks.count { it.rawMinutes != it.plannedMinutes || it.overCap } }
    val chevronRot by animateFloatAsState(if (weeksExpanded) 90f else 0f, animationSpec = MintTheme.spec(), label = "wsWeeksChevron")

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(R.string.work_study_balance_card_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (plan.hasBalancedChanges) {
                Text(
                    stringResource(R.string.work_study_balance_preview_short),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier =
                        Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .mintClickable(role = Role.Button, onClick = onPreviewTimetable)
                            .padding(horizontal = 4.dp)
                            .wrapContentSize(Alignment.Center),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            var idx = 0
            if (showCarryIn) {
                val primarySrc = carryInSources.first()
                val totalCarryInHours = carryInSources.sumOf { it.hours }
                ExpressiveGroupItem(index = idx++, count = rowCount) {
                    SwitchRow(
                        title = stringResource(R.string.work_study_balance_carry_in_row),
                        subtitle =
                            stringResource(
                                R.string.work_study_balance_carry_in_meta,
                                primarySrc.sourceMonth.monthValue,
                                formatWorkStudyHours(totalCarryInHours),
                            ),
                        checked = includeCarryIn,
                        onChange = onIncludeCarryInChange,
                    )
                }
            }

            if (showCarryOut) {
                val targetMonthVal = plan.carryOutTargetMonth.monthValue
                val isPending = recordedCarryOut == null && plan.carryOutMinutes > 0
                ExpressiveGroupItem(index = idx++, count = rowCount) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .mintClickable(role = Role.Button, onClick = onManageCarryover)
                                .padding(start = 16.dp, end = if (isPending) 8.dp else 12.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                stringResource(R.string.work_study_balance_carry_out_row, targetMonthVal),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                            )
                            val metaText =
                                when {
                                    recordedCarryOut != null && recordedCarryOut.minutes > 0 -> {
                                        stringResource(
                                            R.string.work_study_balance_carry_out_meta_recorded,
                                            formatWorkStudyHours(recordedCarryOut.hours),
                                        )
                                    }

                                    recordedCarryOut != null -> {
                                        stringResource(R.string.work_study_balance_carry_out_meta_skipped)
                                    }

                                    else -> {
                                        stringResource(R.string.work_study_hours_value, formatWorkStudyHours(plan.carryOutHours))
                                    }
                                }
                            Text(
                                metaText,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isPending) {
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = onDeclineCarryOut,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.work_study_balance_carry_out_decline),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                TextButton(
                                    onClick = onAcceptCarryOut,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.work_study_balance_carry_out_accept),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                }
                            }
                        } else {
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            if (showWeeks) {
                val weeksMeta =
                    when {
                        plan.lockedOverCapWeeks > 0 -> {
                            stringResource(R.string.work_study_balance_weeks_meta_locked_over, plan.lockedOverCapWeeks)
                        }

                        adjustedWeekCount > 0 -> {
                            stringResource(R.string.work_study_balance_weeks_meta_adjusted, adjustedWeekCount)
                        }

                        else -> {
                            stringResource(
                                R.string.work_study_balance_weeks_meta_cap,
                                formatWorkStudyHours(plan.policy.weeklyCapHours),
                            )
                        }
                    }
                ExpressiveGroupItem(index = idx, count = rowCount) {
                    Column {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .mintClickable(role = Role.Button) { weeksExpanded = !weeksExpanded }
                                    .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    stringResource(R.string.work_study_balance_weeks_row),
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                )
                                Text(
                                    weeksMeta,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    color =
                                        if (plan.lockedOverCapWeeks > 0) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = chevronRot },
                            )
                        }
                        AnimatedVisibility(
                            visible = weeksExpanded,
                            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                            exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
                        ) {
                            Column(
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                activeWeeks.forEach { w ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            stringResource(
                                                R.string.work_study_balance_week_range,
                                                w.weekStart.monthValue,
                                                w.weekStart.dayOfMonth,
                                                w.weekEnd.monthValue,
                                                w.weekEnd.dayOfMonth,
                                            ),
                                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        val valueText =
                                            when {
                                                w.lockedOverCap -> {
                                                    stringResource(
                                                        R.string.work_study_balance_week_locked_over,
                                                        formatWorkStudyHours(w.lockedHours),
                                                    )
                                                }

                                                w.rawMinutes != w.plannedMinutes -> {
                                                    stringResource(
                                                        R.string.work_study_balance_week_adjusted,
                                                        formatWorkStudyHours(w.rawHours),
                                                        formatWorkStudyHours(w.plannedHours),
                                                    )
                                                }

                                                else -> {
                                                    stringResource(
                                                        R.string.work_study_balance_week_hours,
                                                        formatWorkStudyHours(w.plannedHours),
                                                    )
                                                }
                                            }
                                        val valueColor =
                                            when {
                                                w.lockedOverCap -> MaterialTheme.colorScheme.error
                                                w.overCap || w.rawMinutes != w.plannedMinutes -> MaterialTheme.colorScheme.primary
                                                else -> MaterialTheme.colorScheme.onSurface
                                            }
                                        Text(
                                            valueText,
                                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                            color = valueColor,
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

/**
 * 报送前确认：必须先拿到本月远端最新工时才允许提交，自动跳过系统已有日期（绝不覆盖），
 * 支持「削峰填谷与跨月结转」以及「1 节课按 1 小时前后扩充」实时预览时段。
 */
@Composable
private fun WorkStudyPushSheet(
    snapshot: Snapshot,
    summary: WorkStudyMonthSummary,
    wsState: WorkStudyState,
    loadingMonth: String?,
    onePeriodOneHour: Boolean,
    policy: WorkStudyPolicy,
    carryInSources: List<WorkStudyCarryInInfo>,
    includeCarryIn: Boolean,
    onIncludeCarryInChange: (Boolean) -> Unit,
    onOnePeriodOneHourChange: (Boolean) -> Unit,
    onBalanceEnabledChange: (Boolean) -> Unit,
    onPreviewTimetable: (WorkStudyBalancePlan) -> Unit,
    onRefresh: () -> Unit,
    onOpenJxfw: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: (List<PlannedTimesheetEntry>, Double, WorkStudyCarryoverRecord?) -> Unit,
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
    var balanceEnabled by rememberSaveable(monthStr) { mutableStateOf(policy.enabled) }
    var includeFuture by rememberSaveable(monthStr) { mutableStateOf(false) }
    val today = remember { LocalDate.now() }

    val effectivePolicy = remember(policy, balanceEnabled) { policy.copy(enabled = balanceEnabled) }
    val remoteItems = remember(isRemoteFresh, monthCache) { if (isRemoteFresh) monthCache.items else emptyList() }
    val existingDates = remember(remoteItems) { remoteItems.map { it.workDate.trim() }.toSet() }
    val cloudHours =
        remember(isRemoteFresh, monthCache) {
            if (isRemoteFresh) {
                monthCache.brief?.workingHours ?: monthCache.items.sumOf { it.workingHours }
            } else {
                0.0
            }
        }
    val activeCarryIn = remember(carryInSources, includeCarryIn) { if (includeCarryIn) carryInSources else emptyList() }
    val pushPlan =
        remember(isRemoteFresh, snapshot, summary, remoteItems, activeCarryIn, effectivePolicy, expand, includeFuture, today) {
            WorkStudyBalancePlanner.planMonth(
                snapshot = snapshot,
                summary = summary,
                remoteItems = remoteItems,
                carryIn = activeCarryIn,
                policy = effectivePolicy,
                onePeriodOneHour = expand,
                maxDate = if (includeFuture) null else today,
            )
        }
    val entries = if (isRemoteFresh) pushPlan.plannedEntries else emptyList()
    val localHoursForGate = if (effectivePolicy.enabled) pushPlan.totalReportableHours else pushPlan.inScopeActualHours
    val canPushHours = isRemoteFresh && entries.isNotEmpty() && WorkStudyLogic.canPushToCloud(localHoursForGate, cloudHours)
    val localDates =
        remember(summary) {
            summary.shifts
                .map { it.date }
                .distinct()
                .sorted()
        }
    val allMissingDays =
        remember(localDates, existingDates, entries) {
            localDates.count { it.toString() !in existingDates } + entries.count { e -> localDates.none { it.toString() == e.workDate } }
        }
    val futureMissingDays =
        remember(localDates, existingDates, today) {
            localDates.count { it.isAfter(today) && it.toString() !in existingDates }
        }
    val totalHours = remember(entries) { entries.sumOf { it.hours } }

    var moreExpanded by rememberSaveable(monthStr) { mutableStateOf(false) }
    val moreRot by animateFloatAsState(if (moreExpanded) 90f else 0f, animationSpec = MintTheme.spec(), label = "wsPushMoreChevron")

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.work_study_push_title, summary.month.monthValue),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                if (isRemoteFresh) {
                    val metaLine =
                        if (effectivePolicy.enabled && pushPlan.carryOutMinutes > 0) {
                            stringResource(
                                R.string.work_study_push_meta_line_carry,
                                formatWorkStudyHours(cloudHours),
                                formatWorkStudyHours(totalHours),
                                formatWorkStudyHours(pushPlan.carryOutHours),
                            )
                        } else {
                            stringResource(
                                R.string.work_study_push_meta_line,
                                formatWorkStudyHours(cloudHours),
                                formatWorkStudyHours(totalHours),
                            )
                        }
                    Text(
                        metaLine,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when {
                    wsState.phase == WorkStudyPhase.ERROR -> {
                        val needsRelogin = ErrorMessageMapper.suggestsRelogin(wsState.message)
                        MintErrorBanner(
                            message =
                                ErrorMessageMapper.mapMessage(
                                    wsState.message,
                                    fallbackRes = R.string.work_study_push_sync_failed,
                                ),
                            primaryActionLabel = stringResource(R.string.work_study_push_retry),
                            onPrimaryAction = onRefresh,
                            secondaryActionLabel =
                                if (needsRelogin) stringResource(R.string.error_banner_relogin) else null,
                            onSecondaryAction = if (needsRelogin) onOpenJxfw else null,
                        )
                    }

                    !isRemoteFresh -> {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            MintProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                stringResource(R.string.work_study_push_checking),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    allMissingDays == 0 -> {
                        ExpressiveGroupItem(index = 0, count = 1) {
                            Text(
                                stringResource(R.string.work_study_push_nothing),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            )
                        }
                    }

                    else -> {
                        // 选项分组：极简紧凑单行 + 折叠「更多选项」
                        val showCarryToggle = effectivePolicy.enabled && carryInSources.isNotEmpty()
                        val showMoreRow = futureMissingDays > 0 || true
                        val optCount = 1 + (if (showCarryToggle) 1 else 0) + (if (showMoreRow) 1 else 0)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            var oIdx = 0
                            ExpressiveGroupItem(index = oIdx++, count = optCount) {
                                SwitchRow(
                                    title = stringResource(R.string.work_study_push_opt_balance),
                                    subtitle =
                                        stringResource(
                                            R.string.work_study_push_opt_balance_meta,
                                            formatWorkStudyHours(policy.weeklyCapHours),
                                            formatWorkStudyHours(policy.monthlyCapHours),
                                        ),
                                    checked = balanceEnabled,
                                    onChange = { next ->
                                        balanceEnabled = next
                                        onBalanceEnabledChange(next)
                                    },
                                )
                            }
                            if (showCarryToggle) {
                                val primarySrc = carryInSources.first()
                                val totalCarryInHours = carryInSources.sumOf { it.hours }
                                ExpressiveGroupItem(index = oIdx++, count = optCount) {
                                    SwitchRow(
                                        title = stringResource(R.string.work_study_balance_carry_in_row),
                                        subtitle =
                                            stringResource(
                                                R.string.work_study_balance_carry_in_meta,
                                                primarySrc.sourceMonth.monthValue,
                                                formatWorkStudyHours(totalCarryInHours),
                                            ),
                                        checked = includeCarryIn,
                                        onChange = onIncludeCarryInChange,
                                    )
                                }
                            }
                            val moreSummary =
                                listOfNotNull(
                                    if (futureMissingDays > 0) {
                                        stringResource(
                                            if (includeFuture) R.string.work_study_push_opt_future_on else R.string.work_study_push_opt_future_off,
                                        )
                                    } else {
                                        null
                                    },
                                    stringResource(
                                        if (expand) R.string.work_study_push_opt_expand_on else R.string.work_study_push_opt_expand_off,
                                    ),
                                ).joinToString(" · ")
                            ExpressiveGroupItem(index = oIdx, count = optCount) {
                                Column {
                                    Row(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 52.dp)
                                                .mintClickable(role = Role.Button) { moreExpanded = !moreExpanded }
                                                .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(stringResource(R.string.work_study_push_opt_more), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                                            Text(
                                                moreSummary,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Icon(
                                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = moreRot },
                                        )
                                    }
                                    AnimatedVisibility(
                                        visible = moreExpanded,
                                        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                        exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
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
                                        }
                                    }
                                }
                            }
                        }

                        if (!canPushHours && entries.isNotEmpty()) {
                            Text(
                                stringResource(R.string.work_study_push_blocked_hours),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        } else if (entries.isEmpty()) {
                            Text(
                                stringResource(R.string.work_study_push_only_future, futureMissingDays),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    stringResource(R.string.work_study_push_list_header),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val countRight =
                                    if (effectivePolicy.enabled && pushPlan.unplacedInMonthMinutes > 0) {
                                        stringResource(R.string.work_study_push_days_count, entries.size) +
                                            " · " +
                                            stringResource(
                                                R.string.work_study_push_unplaced_inline,
                                                formatWorkStudyHours(pushPlan.unplacedInMonthHours),
                                            )
                                    } else {
                                        stringResource(R.string.work_study_push_days_count, entries.size)
                                    }
                                Text(
                                    countRight,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                entries.forEachIndexed { idx, entry ->
                                    val label =
                                        runCatching { ctx.monthDayWeekday(LocalDate.parse(entry.workDate)) }
                                            .getOrDefault(entry.workDate)
                                    val entryMeta = pushPlan.entryMetaByDate[entry.workDate]
                                    val tagText = formatEntryMetaTag(ctx, entryMeta)
                                    val detailLine =
                                        entry.timeSequence.joinToString(" / ") +
                                            if (tagText != null) " · $tagText" else ""
                                    ExpressiveGroupItem(index = idx, count = entries.size) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    label,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                )
                                                Text(
                                                    detailLine,
                                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Text(
                                                stringResource(R.string.work_study_hours_value, formatWorkStudyHours(entry.hours)),
                                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val submitLabel =
                when {
                    isRemoteFresh && !canPushHours && entries.isNotEmpty() -> {
                        stringResource(R.string.work_study_push_blocked_hours)
                    }

                    canPushHours && entries.isNotEmpty() -> {
                        stringResource(R.string.work_study_push_submit_short, formatWorkStudyHours(totalHours))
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isRemoteFresh && effectivePolicy.enabled && pushPlan.hasBalancedChanges) {
                    FilledTonalButton(
                        onClick = { onPreviewTimetable(pushPlan) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        Icon(
                            Icons.Rounded.CalendarMonth,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.work_study_balance_preview_short), maxLines = 1)
                    }
                }
                Button(
                    enabled = canPushHours && entries.isNotEmpty(),
                    onClick = { onSubmit(entries, localHoursForGate, pushPlan.suggestedCarryoverRecord) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(submitLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun formatEntryMetaTag(
    ctx: android.content.Context,
    meta: WorkStudyEntryMeta?,
): String? {
    if (meta == null || !meta.isAdjusted) return null
    val parts = mutableListOf<String>()
    if (meta.shavedMinutes > 0) {
        parts += ctx.getString(R.string.work_study_entry_tag_shaved, formatWorkStudyHours(meta.shavedMinutes / 60.0))
    }
    if (meta.filledFromWeekMinutes > 0) {
        parts += ctx.getString(R.string.work_study_entry_tag_filled_week, formatWorkStudyHours(meta.filledFromWeekMinutes / 60.0))
    }
    if (meta.filledFromCarryInMinutes > 0) {
        parts += ctx.getString(R.string.work_study_entry_tag_filled_carry, formatWorkStudyHours(meta.filledFromCarryInMinutes / 60.0))
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

@Composable
private fun WorkStudyShiftsCard(
    shifts: List<LocalShiftOccurrence>,
    onRequestCancel: (LocalShiftOccurrence) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
private fun WorkStudyCarryoverDialog(
    month: YearMonth,
    plan: WorkStudyBalancePlan,
    recordedCarryOut: WorkStudyCarryoverRecord?,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
    onResetAuto: () -> Unit,
) {
    val defaultHours = recordedCarryOut?.hours ?: plan.carryOutHours
    var hoursText by remember { mutableStateOf(formatWorkStudyHours(defaultHours)) }
    val parsedHours = hoursText.trim().toDoubleOrNull()
    val valid = parsedHours != null && parsedHours >= 0.0 && parsedHours <= 200.0
    val nextMonth = month.plusMonths(1)

    SingleFieldInputDialog(
        title = stringResource(R.string.work_study_carryover_dialog_title, month.monthValue),
        value = hoursText,
        onValueChange = { hoursText = it },
        onConfirm = { onSave(((parsedHours ?: defaultHours) * 60.0).roundToInt()) },
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.save),
        fieldLabel = stringResource(R.string.work_study_carryover_field_label, nextMonth.monthValue),
        placeholder = stringResource(R.string.work_study_carryover_field_placeholder),
        number = true,
        isError = !valid,
        supporting = if (!valid) stringResource(R.string.work_study_carryover_invalid) else null,
        canSubmit = valid,
        leadingContent = {
            Text(
                stringResource(R.string.work_study_carryover_dialog_hint, nextMonth.monthValue),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            plan.carryInSources.forEach { src ->
                Text(
                    stringResource(
                        R.string.work_study_carryover_prev_info,
                        src.sourceMonth.monthValue,
                        formatWorkStudyHours(src.hours),
                        stringResource(
                            if (src.isRecorded) {
                                R.string.work_study_carryover_prev_recorded
                            } else {
                                R.string.work_study_carryover_prev_auto
                            },
                        ),
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        neutralLabel = if (recordedCarryOut != null) stringResource(R.string.work_study_carryover_reset_auto) else null,
        onNeutral = if (recordedCarryOut != null) onResetAuto else null,
    )
}

@Composable
private fun WorkStudyConfigDialog(
    initialWage: Float,
    initialJobId: String,
    initialOnePeriodOneHour: Boolean,
    initialBalanceEnabled: Boolean,
    initialWeeklyCap: Float,
    initialMonthlyCap: Float,
    onDismiss: () -> Unit,
    onSave: (Float, String, Boolean, Boolean, Float, Float) -> Unit,
) {
    var wageText by remember { mutableStateOf(String.format(Locale.US, "%.1f", initialWage)) }
    var jobIdText by remember { mutableStateOf(initialJobId) }
    var onePeriodOneHour by remember { mutableStateOf(initialOnePeriodOneHour) }
    var balanceEnabled by remember { mutableStateOf(initialBalanceEnabled) }
    var weeklyCapText by remember { mutableStateOf(formatWorkStudyHours(initialWeeklyCap.toDouble())) }
    var monthlyCapText by remember { mutableStateOf(formatWorkStudyHours(initialMonthlyCap.toDouble())) }

    val parsedWage = wageText.trim().toFloatOrNull()
    val parsedWeekly = weeklyCapText.trim().toFloatOrNull()
    val parsedMonthly = monthlyCapText.trim().toFloatOrNull()
    val valid =
        parsedWage != null && parsedWage > 0f &&
            (!balanceEnabled || (parsedWeekly != null && parsedWeekly in 1f..40f && parsedMonthly != null && parsedMonthly in 4f..160f))

    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.work_study_config_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
                SwitchRow(
                    stringResource(R.string.work_study_balance_switch),
                    stringResource(
                        R.string.work_study_balance_switch_sub,
                        formatWorkStudyHours((parsedWeekly ?: initialWeeklyCap).toDouble()),
                        formatWorkStudyHours((parsedMonthly ?: initialMonthlyCap).toDouble()),
                    ),
                    balanceEnabled,
                ) { balanceEnabled = it }
                if (balanceEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TonalField(
                            label = stringResource(R.string.work_study_weekly_cap_label),
                            value = weeklyCapText,
                            onChange = { weeklyCapText = it },
                            placeholder = stringResource(R.string.work_study_weekly_cap_placeholder),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TonalField(
                            label = stringResource(R.string.work_study_monthly_cap_label),
                            value = monthlyCapText,
                            onChange = { monthlyCapText = it },
                            placeholder = stringResource(R.string.work_study_monthly_cap_placeholder),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSave(
                        parsedWage ?: initialWage,
                        jobIdText.trim(),
                        onePeriodOneHour,
                        balanceEnabled,
                        (parsedWeekly ?: initialWeeklyCap).coerceIn(1f, 40f),
                        (parsedMonthly ?: initialMonthlyCap).coerceIn(4f, 160f),
                    )
                },
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
