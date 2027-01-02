package app.goke.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.jxfw.GpaScale
import app.goke.core.jxfw.JxfwGeneralCourseType
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwGradeBreakdown
import app.goke.core.jxfw.JxfwGradeSummary
import app.goke.core.jxfw.JxfwHypotheticalGrade
import app.goke.core.jxfw.JxfwParse
import app.goke.jxfw.JxfwException
import app.goke.jxfw.JxfwGradesState
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.OnJxfwAuthReturn
import app.goke.ui.Route
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.InlineTabItem
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.JxfwCaptchaRecoveryHost
import app.goke.ui.components.JxfwErrorBanner
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.Tag
import app.goke.ui.components.TonalField
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.mintAnimateItem
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberJxfwCaptchaRecovery
import app.goke.ui.icons.Grade
import app.goke.ui.icons.Notes
import app.goke.ui.icons.School
import app.goke.ui.theme.LocalThemeScope
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

/** 「成绩与绩点」：本地只读查询教务成绩、按学期筛选并汇总加权均绩。 */
@Composable
fun GradesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    val jxfwState by app.jxfw.state.collectAsStateWithLifecycle()
    val gradesState by app.jxfw.gradesState.collectAsStateWithLifecycle()
    val settings by app.settings.flow.collectAsStateWithLifecycle()
    var transcriptBusy by remember { mutableStateOf(false) }
    var lastFailedTranscript by remember { mutableStateOf(false) }
    var pendingTranscriptAfterAuth by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<Pair<JxfwException.Kind?, String>?>(null) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { app.jxfw.hydrateGrades() } }

    val onRefresh: () -> Unit = {
        localError = null
        lastFailedTranscript = false
        scope.launch {
            app.jxfw
                .refreshGrades()
                .onSuccess { list ->
                    actions.feedback(FeedbackEvent.SUCCESS)
                    actions.toast(resources.getString(R.string.grades_refreshed_toast, list.size))
                }
        }
    }

    val onTranscriptLookup: () -> Unit = {
        if (!jxfwState.loggedIn) {
            pendingTranscriptAfterAuth = true
            nav.push(Route.Jxfw(returnToCaller = true))
        } else if (!gradesState.busy && !transcriptBusy) {
            localError = null
            lastFailedTranscript = true
            transcriptBusy = true
            scope.launch {
                try {
                    app.jxfw
                        .refreshGradesViaTranscript()
                        .onSuccess { list ->
                            lastFailedTranscript = false
                            actions.feedback(FeedbackEvent.SUCCESS)
                            actions.toast(resources.getString(R.string.grades_transcript_success_toast, list.size))
                        }.onFailure { err ->
                            val kind = (err as? JxfwException)?.kind
                            // ui-lint-ok: mapped via ErrorMessageMapper.mapJxfwMessage in GradesErrorBanner; raw preserved for diagnostics
                            val message = err.message?.takeIf { it.isNotBlank() } ?: err.toString()
                            localError = kind to message
                        }
                } finally {
                    transcriptBusy = false
                }
            }
        }
    }

    val effectiveGradesState =
        if (gradesState.lastError != null || localError == null) {
            gradesState
        } else {
            gradesState.copy(
                lastError = localError?.second,
                lastErrorKind = localError?.first,
            )
        }
    val onRetryError: () -> Unit = {
        if (lastFailedTranscript) {
            onTranscriptLookup()
        } else {
            onRefresh()
        }
    }
    val captchaRecovery =
        rememberJxfwCaptchaRecovery(
            username = jxfwState.username.orEmpty(),
            onRetry = onRetryError,
        )

    OnJxfwAuthReturn(nav = nav) {
        if (pendingTranscriptAfterAuth) {
            pendingTranscriptAfterAuth = false
            onTranscriptLookup()
        } else if (!gradesState.busy) {
            onRefresh()
        }
    }

    GradesContent(
        loggedIn = jxfwState.loggedIn,
        gradesState = effectiveGradesState,
        transcriptBusy = transcriptBusy,
        selectedScale = settings.gpaScale,
        onSelectScale = { scale -> app.settings.update { it.copy(gpaScale = scale) } },
        onBack = onBack,
        onOpenJxfw = {
            pendingTranscriptAfterAuth = false
            nav.push(Route.Jxfw(returnToCaller = true))
        },
        onRefresh = onRefresh,
        onTranscriptLookup = onTranscriptLookup,
        onRetryError = onRetryError,
        onOpenEval = { grade -> nav.push(Route.Evaluation(courseName = grade.name)) },
        onStartCaptcha = captchaRecovery::start,
        onPortalSelfCheck = {
            app.portalChecker.requestAutoCheckOnNextOpen()
            nav.push(Route.Reliability)
        },
        onFeedback = actions::feedback,
    )

    JxfwCaptchaRecoveryHost(captchaRecovery)
}

@Composable
internal fun GradesContent(
    loggedIn: Boolean,
    gradesState: JxfwGradesState,
    onBack: () -> Unit,
    onOpenJxfw: () -> Unit,
    onRefresh: () -> Unit,
    /** 未评教课程跳到教评页并尝试直接打开该科问卷。 */
    onOpenEval: (JxfwGrade) -> Unit,
    transcriptBusy: Boolean = false,
    selectedScale: GpaScale? = null,
    onSelectScale: ((GpaScale) -> Unit)? = null,
    onTranscriptLookup: () -> Unit = {},
    onRetryError: () -> Unit = onRefresh,
    onStartCaptcha: (() -> Unit)? = null,
    onPortalSelfCheck: (() -> Unit)? = null,
    onFeedback: (FeedbackEvent) -> Unit = {},
) {
    var selectedTerm by rememberSaveable { mutableStateOf<String?>(null) }
    var localSelectedScale by rememberSaveable { mutableStateOf(selectedScale ?: GpaScale.GDUT_5) }
    val activeScale = selectedScale ?: localSelectedScale
    val handleSelectScale: (GpaScale) -> Unit = { scale ->
        if (onSelectScale != null) {
            onSelectScale(scale)
        } else {
            localSelectedScale = scale
        }
    }
    var trendExpanded by remember { mutableStateOf(true) }
    var simulatorMode by remember { mutableStateOf(false) }
    var excludedKeys by remember { mutableStateOf(emptySet<String>()) }
    var excludedCategories by remember { mutableStateOf(emptySet<String>()) }
    var selectedGeneralType by remember { mutableStateOf<JxfwGeneralCourseType?>(null) }
    var scoreOverrides by remember { mutableStateOf(emptyMap<String, String>()) }
    var hypotheticals by remember { mutableStateOf(emptyList<JxfwHypotheticalGrade>()) }
    var targetGpaText by remember { mutableStateOf("") }
    var plannedCreditsText by remember { mutableStateOf("") }
    var showAddPlannedSheet by remember { mutableStateOf(false) }
    var editingHypothetical by remember { mutableStateOf<JxfwHypotheticalGrade?>(null) }
    var showResetSimulationConfirm by remember { mutableStateOf(false) }
    var pendingDeleteHypothetical by remember { mutableStateOf<JxfwHypotheticalGrade?>(null) }
    var inspectedGrade by remember { mutableStateOf<JxfwGrade?>(null) }
    var showTranscriptConfirm by remember { mutableStateOf(false) }
    val isBusy = gradesState.busy || transcriptBusy

    val resetSimulation: () -> Unit = {
        excludedKeys = emptySet()
        excludedCategories = emptySet()
        selectedGeneralType = null
        scoreOverrides = emptyMap()
        hypotheticals = emptyList()
        targetGpaText = ""
        plannedCreditsText = ""
    }

    // 口径对齐教务官方成绩单：只汇总当前专业培养方案命中的课程；抓不到方案时保持全课程口径、不分组。
    val planCodes = gradesState.plan?.courseCodes.orEmpty()
    val grouping = planCodes.isNotEmpty()
    val countedKeys =
        remember(gradesState.grades, planCodes) {
            if (grouping) {
                JxfwParse.countedGradeKeys(planCodes, gradesState.grades)
            } else {
                gradesState.grades.mapTo(LinkedHashSet()) { it.filterKey }
            }
        }
    val currentGrades =
        remember(gradesState.grades, countedKeys) {
            gradesState.grades.filter { it.filterKey in countedKeys }
        }
    val excludedGrades =
        remember(gradesState.grades, countedKeys) {
            gradesState.grades
                .filter { it.filterKey !in countedKeys }
                .sortedByDescending { it.term }
        }
    val terms =
        remember(currentGrades) {
            currentGrades
                .asSequence()
                .map { it.term }
                .filter { it.isNotBlank() }
                .distinct()
                .sortedDescending()
                .toList()
        }
    val activeTerm = selectedTerm?.takeIf { it in terms }
    val excludedVisible =
        remember(excludedGrades, activeTerm) {
            if (activeTerm == null) excludedGrades else excludedGrades.filter { it.term == activeTerm }
        }
    // 「转专业前」= 不在当前专业培养方案内、且不是公共选修课的课程（只可能是转专业前在原专业修的）。
    val preTransferKeys =
        remember(gradesState.grades, planCodes) {
            if (grouping) JxfwParse.preTransferGradeKeys(planCodes, gradesState.grades) else emptySet()
        }
    val preTransferVisible =
        remember(excludedVisible, preTransferKeys) {
            excludedVisible.filter { it.filterKey in preTransferKeys }
        }
    val otherExcludedVisible =
        remember(excludedVisible, preTransferKeys) {
            excludedVisible.filter { it.filterKey !in preTransferKeys }
        }
    val termGrades =
        remember(currentGrades, activeTerm) {
            val base =
                if (activeTerm == null) {
                    currentGrades
                } else {
                    currentGrades.filter { it.term == activeTerm }
                }
            base.sortedByDescending { it.term }
        }
    val categories = remember(termGrades) { JxfwParse.gradeCategories(termGrades) }
    val activeExcludedCategories =
        remember(excludedCategories, categories) {
            excludedCategories.intersect(categories.toSet())
        }
    val activeExcludedKeys =
        remember(excludedKeys, termGrades) {
            val validKeys = termGrades.mapTo(HashSet()) { it.filterKey }
            excludedKeys.intersect(validKeys)
        }
    val officialSupersededKeys =
        remember(gradesState.grades) {
            JxfwParse.supersededGradeKeys(gradesState.grades)
        }
    val activeScoreOverrides = if (simulatorMode) scoreOverrides else emptyMap()
    val activeHypotheticals = if (simulatorMode) hypotheticals else emptyList()
    val effectiveSupersededKeys =
        remember(officialSupersededKeys, activeScoreOverrides) {
            officialSupersededKeys - activeScoreOverrides.keys
        }
    val simulatedTermGrades =
        remember(termGrades, activeScoreOverrides, activeHypotheticals) {
            JxfwParse.applySimulation(
                grades = termGrades,
                scoreOverrides = activeScoreOverrides,
                hypotheticals = activeHypotheticals,
            )
        }
    val simulatedCurrentForTrend =
        remember(currentGrades, activeScoreOverrides) {
            JxfwParse.applySimulation(
                grades = currentGrades,
                scoreOverrides = activeScoreOverrides,
            )
        }
    val generalTypeCounts =
        remember(termGrades) {
            termGrades.any { it.generalType == JxfwGeneralCourseType.HUMANITIES } to
                termGrades.any { it.generalType == JxfwGeneralCourseType.NATURAL_SCIENCE }
        }
    val hasGeneralTypes = generalTypeCounts.first || generalTypeCounts.second
    val activeGeneralType =
        selectedGeneralType?.takeIf {
            (it == JxfwGeneralCourseType.HUMANITIES && generalTypeCounts.first) ||
                (it == JxfwGeneralCourseType.NATURAL_SCIENCE && generalTypeCounts.second)
        }
    val visibleGrades =
        remember(termGrades, activeExcludedCategories, activeGeneralType) {
            val filtered = JxfwParse.filterGrades(termGrades, excludedCategories = activeExcludedCategories)
            if (activeGeneralType == null) filtered else filtered.filter { it.generalType == activeGeneralType }
        }
    val keyedVisibleGrades =
        remember(visibleGrades) {
            assignStableGradeKeys(visibleGrades, "grade")
        }
    val keyedPreTransferVisible =
        remember(preTransferVisible) {
            assignStableGradeKeys(preTransferVisible, "pre")
        }
    val keyedOtherExcludedVisible =
        remember(otherExcludedVisible) {
            assignStableGradeKeys(otherExcludedVisible, "excluded")
        }
    val officialSummary =
        remember(termGrades, officialSupersededKeys, activeScale) {
            JxfwParse.summarizeGrades(
                termGrades,
                supersededKeys = officialSupersededKeys,
                scale = activeScale,
            )
        }
    val summary =
        remember(simulatedTermGrades, activeExcludedKeys, activeExcludedCategories, effectiveSupersededKeys, activeScale) {
            JxfwParse.summarizeGrades(
                simulatedTermGrades,
                excludedKeys = activeExcludedKeys,
                excludedCategories = activeExcludedCategories,
                supersededKeys = effectiveSupersededKeys,
                scale = activeScale,
            )
        }
    val weightedAverageScore =
        remember(simulatedTermGrades, activeExcludedKeys, activeExcludedCategories, effectiveSupersededKeys) {
            JxfwParse.weightedAverageScore(
                simulatedTermGrades,
                excludedKeys = activeExcludedKeys,
                excludedCategories = activeExcludedCategories,
                supersededKeys = effectiveSupersededKeys,
            )
        }
    val trendPoints =
        remember(simulatedCurrentForTrend, activeExcludedKeys, activeExcludedCategories, effectiveSupersededKeys, activeScale) {
            JxfwParse.summarizeTermTrends(
                grades = simulatedCurrentForTrend,
                excludedKeys = activeExcludedKeys,
                excludedCategories = activeExcludedCategories,
                supersededKeys = effectiveSupersededKeys,
                scale = activeScale,
            )
        }
    val hasFilter = activeExcludedKeys.isNotEmpty() || activeExcludedCategories.isNotEmpty()
    val hasSimulationEdits = activeScoreOverrides.isNotEmpty() || activeHypotheticals.isNotEmpty()
    val hasSavedSimulationDrafts = scoreOverrides.isNotEmpty() || hypotheticals.isNotEmpty()
    val hasAnyModification = hasFilter || hasSimulationEdits
    val gpaDelta =
        remember(hasAnyModification, summary.weightedGpa, officialSummary.weightedGpa) {
            val sim = summary.weightedGpa
            val off = officialSummary.weightedGpa
            if (hasAnyModification && sim != null && off != null) sim - off else null
        }

    MintScreen(
        title = stringResource(R.string.grades_title),
        onBack = onBack,
        actions = {
            TextButton(
                enabled = !isBusy,
                onClick = {
                    if (!loggedIn) {
                        onOpenJxfw()
                    } else {
                        showTranscriptConfirm = true
                    }
                },
            ) {
                if (transcriptBusy) {
                    MintProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.grades_transcript_loading), maxLines = 1)
                } else {
                    Icon(Icons.Rounded.Notes, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.me_hub_transcript_title), maxLines = 1)
                }
            }
        },
        onRefresh = if (loggedIn) onRefresh else null,
        isRefreshing = gradesState.busy,
        refreshEnabled = !transcriptBusy,
        refreshContentDescription =
            stringResource(
                if (gradesState.busy) R.string.grades_refreshing else R.string.grades_refresh,
            ),
    ) {
        MintContentSwap(
            targetState = loggedIn,
            modifier = Modifier.fillMaxSize(),
            label = "grades-login-state",
        ) { isLoggedIn ->
            if (!isLoggedIn) {
                EmptyState(
                    title = stringResource(R.string.grades_not_logged_in_title),
                    hint = stringResource(R.string.grades_not_logged_in_hint),
                    icon = Icons.Rounded.School,
                    actionLabel = stringResource(R.string.jxfw_card_bind_action),
                    onAction = onOpenJxfw,
                    modifier = Modifier.padding(top = 48.dp, start = 24.dp, end = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    item(key = "summary") {
                        GradesSummaryCard(
                            summary = summary,
                            officialSummary = officialSummary,
                            weightedAverageScore = weightedAverageScore,
                            gpaDelta = gpaDelta,
                            scale = activeScale,
                            onSelectScale = handleSelectScale,
                            gradesState = gradesState,
                            filteredByTerm = activeTerm != null,
                            hasFilter = hasFilter,
                            hasSimulationEdits = hasSimulationEdits,
                        )
                    }

                    if (trendPoints.size >= 2) {
                        item(key = "trend") {
                            GradesTrendCard(
                                points = trendPoints,
                                scale = activeScale,
                                selectedTerm = activeTerm,
                                expanded = trendExpanded,
                                onToggleExpanded = { trendExpanded = !trendExpanded },
                                onSelectTerm = { selectedTerm = it },
                                modifier = mintAnimateItem().padding(top = 8.dp),
                            )
                        }
                    }

                    if (gradesState.grades.isNotEmpty()) {
                        item(key = "simulator") {
                            GradesSimulatorCard(
                                enabled = simulatorMode,
                                onToggleEnabled = { simulatorMode = it },
                                scale = activeScale,
                                currentGpaCredits = summary.gpaCredits,
                                currentWeightedGpa = summary.weightedGpa,
                                targetGpaText = targetGpaText,
                                onTargetGpaChange = { targetGpaText = it },
                                plannedCreditsText = plannedCreditsText,
                                onPlannedCreditsChange = { plannedCreditsText = it },
                                hasModifications = hasAnyModification,
                                hasPausedDrafts = hasSavedSimulationDrafts,
                                onAddPlannedCourse = { showAddPlannedSheet = true },
                                onResetSimulation = { showResetSimulationConfirm = true },
                                modifier = mintAnimateItem().padding(top = 8.dp),
                            )
                        }
                    }

                    if (transcriptBusy) {
                        item(key = "transcript-loading") {
                            MintCard(
                                modifier = mintAnimateItem(),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    MintProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Text(
                                        stringResource(R.string.grades_transcript_loading_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    if (gradesState.lastError != null) {
                        item(key = "error") {
                            GradesErrorBanner(
                                gradesState = gradesState,
                                busy = isBusy,
                                modifier = mintAnimateItem(),
                                onRetry = onRetryError,
                                onOpenJxfw = onOpenJxfw,
                                onStartCaptcha = onStartCaptcha,
                                onPortalSelfCheck = onPortalSelfCheck,
                            )
                        }
                    }

                    if (terms.isNotEmpty()) {
                        item(key = "terms") {
                            val termOptions =
                                listOf<Pair<String?, String>>(null to stringResource(R.string.grades_all_terms)) +
                                    terms.map { it to JxfwParse.termLabel(it) }
                            InlineTabStrip(
                                options = termOptions,
                                selected = activeTerm,
                                onSelect = { selectedTerm = it },
                                modifier = mintAnimateItem().padding(top = 4.dp),
                                contentPadding = PaddingValues(0.dp),
                            )
                        }
                    }

                    if (categories.isNotEmpty() || hasGeneralTypes) {
                        item(key = "categories") {
                            LazyRow(
                                modifier = mintAnimateItem().fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                item(key = "category-all") {
                                    InlineTabItem(
                                        label = stringResource(R.string.grades_filter_all),
                                        selected = !hasFilter && activeGeneralType == null,
                                        role = Role.Checkbox,
                                        onClick = {
                                            excludedCategories = emptySet()
                                            excludedKeys = emptySet()
                                            selectedGeneralType = null
                                        },
                                    )
                                }
                                if (generalTypeCounts.first) {
                                    item(key = "general-humanities") {
                                        InlineTabItem(
                                            label = stringResource(R.string.general_type_humanities),
                                            selected = activeGeneralType == JxfwGeneralCourseType.HUMANITIES,
                                            role = Role.Checkbox,
                                            onClick = {
                                                selectedGeneralType =
                                                    if (activeGeneralType == JxfwGeneralCourseType.HUMANITIES) {
                                                        null
                                                    } else {
                                                        JxfwGeneralCourseType.HUMANITIES
                                                    }
                                            },
                                        )
                                    }
                                }
                                if (generalTypeCounts.second) {
                                    item(key = "general-natural") {
                                        InlineTabItem(
                                            label = stringResource(R.string.general_type_natural_science),
                                            selected = activeGeneralType == JxfwGeneralCourseType.NATURAL_SCIENCE,
                                            role = Role.Checkbox,
                                            onClick = {
                                                selectedGeneralType =
                                                    if (activeGeneralType == JxfwGeneralCourseType.NATURAL_SCIENCE) {
                                                        null
                                                    } else {
                                                        JxfwGeneralCourseType.NATURAL_SCIENCE
                                                    }
                                            },
                                        )
                                    }
                                }
                                items(categories, key = { it }) { category ->
                                    val included = category !in activeExcludedCategories
                                    InlineTabItem(
                                        label = category,
                                        selected = included,
                                        role = Role.Checkbox,
                                        onClick = {
                                            excludedCategories =
                                                if (category in excludedCategories) {
                                                    excludedCategories - category
                                                } else {
                                                    excludedCategories + category
                                                }
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (gradesState.grades.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(
                                title = stringResource(R.string.grades_empty_title),
                                hint = stringResource(R.string.grades_empty_hint),
                                icon = Icons.Rounded.Grade,
                                actionLabel = if (isBusy) null else stringResource(R.string.grades_refresh),
                                onAction = if (isBusy) null else onRefresh,
                                modifier = mintAnimateItem().padding(top = 20.dp, start = 8.dp, end = 8.dp),
                            )
                        }
                    } else {
                        val totalListedCount = visibleGrades.size + activeHypotheticals.size
                        item(key = "list-header") {
                            Column(
                                modifier = mintAnimateItem().padding(top = 10.dp, bottom = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                SectionLabel(stringResource(R.string.grades_list_section, totalListedCount))
                                Text(
                                    stringResource(
                                        if (simulatorMode) R.string.grades_sim_hint else R.string.grades_filter_toggle_hint,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (activeHypotheticals.isNotEmpty()) {
                            itemsIndexed(
                                activeHypotheticals,
                                key = { _, h -> "hyp|${h.id}" },
                            ) { idx, hyp ->
                                HypotheticalGradeRow(
                                    item = hyp,
                                    scale = activeScale,
                                    shape = expressiveItemShape(idx, totalListedCount),
                                    modifier = mintAnimateItem(),
                                    onClick = { editingHypothetical = hyp },
                                )
                            }
                        }
                        itemsIndexed(
                            keyedVisibleGrades,
                            key = { _, (rowKey, _) -> rowKey },
                        ) { idx, (_, grade) ->
                            val excluded = grade.filterKey in activeExcludedKeys
                            val overriddenScore = activeScoreOverrides[grade.filterKey]
                            val superseded = grade.filterKey in effectiveSupersededKeys
                            GradeRow(
                                grade = grade,
                                scale = activeScale,
                                overriddenScore = overriddenScore,
                                showTerm = activeTerm == null,
                                excluded = excluded,
                                superseded = superseded,
                                shape = expressiveItemShape(idx + activeHypotheticals.size, totalListedCount),
                                modifier = mintAnimateItem(),
                                onOpenEval = { onOpenEval(grade) },
                                onClick = { inspectedGrade = grade },
                            )
                        }

                        // 不计入汇总的课程行照常渲染在计入课程之后：其中「转专业前」的课带一个标题，其余（未通过 / 重修旧记录）不带。
                        if (grouping && excludedVisible.isNotEmpty()) {
                            if (preTransferVisible.isNotEmpty()) {
                                item(key = "pre-transfer-header") {
                                    SectionLabel(
                                        stringResource(R.string.grades_pre_transfer_section, preTransferVisible.size),
                                        modifier = mintAnimateItem().padding(top = 12.dp, bottom = 4.dp),
                                    )
                                }
                                itemsIndexed(
                                    keyedPreTransferVisible,
                                    key = { _, (rowKey, _) -> rowKey },
                                ) { idx, (_, grade) ->
                                    GradeRow(
                                        grade = grade,
                                        scale = activeScale,
                                        overriddenScore = activeScoreOverrides[grade.filterKey],
                                        showTerm = true,
                                        excluded = grade.filterKey in excludedKeys,
                                        superseded = grade.filterKey in effectiveSupersededKeys,
                                        shape = expressiveItemShape(idx, preTransferVisible.size),
                                        modifier = mintAnimateItem(),
                                        onOpenEval = { onOpenEval(grade) },
                                        onClick = { inspectedGrade = grade },
                                    )
                                }
                            }
                            if (otherExcludedVisible.isNotEmpty()) {
                                item(key = "other-excluded-spacer") {
                                    Spacer(mintAnimateItem().height(8.dp))
                                }
                            }
                            itemsIndexed(
                                keyedOtherExcludedVisible,
                                key = { _, (rowKey, _) -> rowKey },
                            ) { idx, (_, grade) ->
                                GradeRow(
                                    grade = grade,
                                    scale = activeScale,
                                    overriddenScore = activeScoreOverrides[grade.filterKey],
                                    showTerm = true,
                                    excluded = grade.filterKey in excludedKeys,
                                    superseded = grade.filterKey in effectiveSupersededKeys,
                                    shape = expressiveItemShape(idx, otherExcludedVisible.size),
                                    modifier = mintAnimateItem(),
                                    onOpenEval = { onOpenEval(grade) },
                                    onClick = { inspectedGrade = grade },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTranscriptConfirm) {
        TranscriptLookupConfirmSheet(
            onConfirm = {
                showTranscriptConfirm = false
                onTranscriptLookup()
            },
            onDismiss = { showTranscriptConfirm = false },
        )
    }

    if (showAddPlannedSheet || editingHypothetical != null) {
        val currentEditing = editingHypothetical
        HypotheticalCourseSheet(
            editing = currentEditing,
            scale = activeScale,
            onSave = { name, credit, score ->
                if (currentEditing == null) {
                    hypotheticals =
                        hypotheticals +
                        JxfwHypotheticalGrade(
                            id = UUID.randomUUID().toString(),
                            name = name,
                            credit = credit,
                            score = score,
                        )
                } else {
                    hypotheticals =
                        hypotheticals.map { item ->
                            if (item.id == currentEditing.id) {
                                item.copy(name = name, credit = credit, score = score)
                            } else {
                                item
                            }
                        }
                }
                showAddPlannedSheet = false
                editingHypothetical = null
            },
            onDelete =
                if (currentEditing != null) {
                    {
                        pendingDeleteHypothetical = currentEditing
                    }
                } else {
                    null
                },
            onDismiss = {
                showAddPlannedSheet = false
                editingHypothetical = null
            },
        )
    }

    if (showResetSimulationConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.grades_sim_reset_confirm_title),
            text = stringResource(R.string.grades_sim_reset_confirm_body),
            confirm = stringResource(R.string.grades_sim_reset_confirm_action),
            danger = true,
            onConfirm = {
                onFeedback(FeedbackEvent.DELETE)
                resetSimulation()
            },
            onDismiss = { showResetSimulationConfirm = false },
        )
    }

    pendingDeleteHypothetical?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.grades_sim_planned_delete_confirm_title),
            text = stringResource(R.string.grades_sim_planned_delete_confirm_body, target.name),
            confirm = stringResource(R.string.grades_sim_planned_delete_confirm_action),
            danger = true,
            onConfirm = {
                onFeedback(FeedbackEvent.DELETE)
                hypotheticals = hypotheticals.filterNot { it.id == target.id }
                editingHypothetical = null
            },
            onDismiss = { pendingDeleteHypothetical = null },
        )
    }

    inspectedGrade?.let { detail ->
        val key = detail.filterKey
        GradeDetailSheet(
            grade = detail,
            scale = activeScale,
            simulatorMode = simulatorMode,
            overriddenScore = activeScoreOverrides[key],
            excluded = key in excludedKeys,
            superseded = key in effectiveSupersededKeys,
            onApplyScoreOverride = { newScore ->
                scoreOverrides =
                    if (newScore.isNullOrBlank()) {
                        scoreOverrides - key
                    } else {
                        scoreOverrides + (key to newScore.trim())
                    }
            },
            onToggleExclude = {
                excludedKeys =
                    if (key in excludedKeys) {
                        excludedKeys - key
                    } else {
                        excludedKeys + key
                    }
            },
            onOpenEval = {
                inspectedGrade = null
                onOpenEval(detail)
            },
            onDismiss = { inspectedGrade = null },
        )
    }
}

@Composable
private fun TranscriptLookupConfirmSheet(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.me_hub_transcript_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                stringResource(R.string.grades_transcript_confirm_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                stringResource(R.string.grades_transcript_confirm_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.grades_transcript_confirm_action), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun GradesSummaryCard(
    summary: JxfwGradeSummary,
    officialSummary: JxfwGradeSummary,
    weightedAverageScore: Double?,
    gpaDelta: Double?,
    scale: GpaScale,
    onSelectScale: (GpaScale) -> Unit,
    gradesState: JxfwGradesState,
    filteredByTerm: Boolean,
    hasFilter: Boolean,
    hasSimulationEdits: Boolean,
) {
    val dash = stringResource(R.string.grades_dash)
    val gpaDisplay =
        summary.weightedGpa?.let {
            formatGpaForScale(it, scale)
        } ?: dash
    val earnedCreditsText = stringResource(R.string.grades_earned_credits, formatCompactDecimal(summary.earnedCredits))
    val creditsText = stringResource(R.string.grades_total_credits, formatCompactDecimal(summary.totalCredits))
    val countText = stringResource(R.string.grades_course_count, summary.count)
    val fetchedText =
        gradesState.fetchedAt?.let {
            stringResource(R.string.grades_last_fetched, jxfwStamp(it))
        } ?: stringResource(R.string.grades_never_fetched)
    val avgText =
        weightedAverageScore?.let {
            stringResource(R.string.grades_weighted_avg, String.format(Locale.US, "%.1f", it))
        }
    val officialBaselineText =
        if (hasSimulationEdits) {
            officialSummary.weightedGpa?.let {
                stringResource(R.string.grades_official_baseline, formatGpaForScale(it, scale))
            }
        } else {
            null
        }
    val gpaTitleRes =
        when {
            hasSimulationEdits -> R.string.grades_simulated_gpa
            hasFilter -> R.string.grades_filtered_gpa
            filteredByTerm -> R.string.grades_weighted_gpa_term
            else -> R.string.grades_weighted_gpa
        }

    val scheme = MaterialTheme.colorScheme
    val campusTheme = LocalThemeScope.current.campus
    val heroBg = if (campusTheme) scheme.primaryContainer else scheme.surfaceContainerHigh
    val heroFg = if (campusTheme) scheme.onPrimaryContainer else scheme.onSurface
    val heroSubFg = if (campusTheme) scheme.onPrimaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant
    ExpressiveHeroCard(containerColor = heroBg) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(gpaTitleRes),
                    style = MaterialTheme.typography.labelLarge,
                    color = heroSubFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MintContentSwap(
                        targetState = gpaDisplay,
                        label = "grades-hero-gpa",
                    ) { display ->
                        Text(
                            display,
                            style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = heroFg,
                            maxLines = 1,
                        )
                    }
                    val showDelta = gpaDelta != null && (hasSimulationEdits || abs(gpaDelta) >= 0.005)
                    var lastDelta by remember { mutableStateOf<Double?>(null) }
                    if (showDelta) {
                        lastDelta = gpaDelta
                    }
                    val activeDelta = lastDelta ?: 0.0
                    val positive = activeDelta >= -1e-9
                    val deltaBg by animateColorAsState(
                        targetValue = if (positive) scheme.primary else MintTheme.colors.removed,
                        animationSpec = MintTheme.effects(),
                        label = "grades-delta-bg",
                    )
                    val deltaFg by animateColorAsState(
                        targetValue = if (positive) scheme.onPrimary else scheme.onError,
                        animationSpec = MintTheme.effects(),
                        label = "grades-delta-fg",
                    )
                    AnimatedVisibility(
                        visible = showDelta,
                        enter = fadeIn(MintTheme.effects()) + expandHorizontally(MintTheme.spec()),
                        exit = fadeOut(MintTheme.fastEffects()) + shrinkHorizontally(MintTheme.spec()),
                    ) {
                        Tag(
                            text = stringResource(R.string.grades_simulated_delta_badge, formatSignedDelta(activeDelta, scale)),
                            bg = deltaBg,
                            fg = deltaFg,
                            tabularNums = true,
                        )
                    }
                }
            }
            GpaScaleSwitcher(
                selectedScale = scale,
                onSelectScale = onSelectScale,
            )
        }
        Spacer(Modifier.height(10.dp))
        val metaLine =
            listOfNotNull(
                officialBaselineText,
                avgText,
                earnedCreditsText,
                creditsText,
                countText,
                fetchedText,
            ).joinToString(" · ")
        Text(
            metaLine,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = heroSubFg,
        )
        if (summary.humanitiesCredits > 0.0 || summary.naturalScienceCredits > 0.0) {
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (summary.humanitiesCredits > 0.0) {
                    Tag(
                        text =
                            stringResource(
                                R.string.grades_general_credits_humanities,
                                formatCompactDecimal(summary.humanitiesCredits),
                            ),
                        bg = scheme.tertiaryContainer,
                        fg = scheme.onTertiaryContainer,
                        tabularNums = true,
                    )
                }
                if (summary.naturalScienceCredits > 0.0) {
                    Tag(
                        text =
                            stringResource(
                                R.string.grades_general_credits_natural_science,
                                formatCompactDecimal(summary.naturalScienceCredits),
                            ),
                        bg = scheme.secondaryContainer,
                        fg = scheme.onSecondaryContainer,
                        tabularNums = true,
                    )
                }
            }
        }
    }
}

@Composable
internal fun GeneralCourseTypeTag(type: JxfwGeneralCourseType) {
    val scheme = MaterialTheme.colorScheme
    when (type) {
        JxfwGeneralCourseType.HUMANITIES -> {
            Tag(
                text = stringResource(R.string.general_type_humanities),
                bg = scheme.tertiaryContainer,
                fg = scheme.onTertiaryContainer,
            )
        }

        JxfwGeneralCourseType.NATURAL_SCIENCE -> {
            Tag(
                text = stringResource(R.string.general_type_natural_science),
                bg = scheme.secondaryContainer,
                fg = scheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
internal fun GradesErrorBanner(
    gradesState: JxfwGradesState,
    busy: Boolean = gradesState.busy,
    modifier: Modifier = Modifier,
    onOpenJxfw: () -> Unit,
    onRetry: () -> Unit,
    onStartCaptcha: (() -> Unit)? = null,
    onPortalSelfCheck: (() -> Unit)? = null,
) {
    JxfwErrorBanner(
        kind = gradesState.lastErrorKind,
        raw = gradesState.lastError,
        source = "JxfwGrades",
        modifier = modifier.padding(top = 6.dp),
        onRetry = onRetry,
        retryEnabled = !busy,
        onOpenJxfw = onOpenJxfw,
        reloginLabel = stringResource(R.string.grades_relogin_jxfw),
        onStartCaptcha = onStartCaptcha,
        onPortalSelfCheck = onPortalSelfCheck,
    )
}

internal fun assignStableGradeKeys(
    grades: List<JxfwGrade>,
    sectionPrefix: String,
): List<Pair<String, JxfwGrade>> {
    val seen = HashMap<String, Int>(grades.size)
    return grades.map { g ->
        val base = "$sectionPrefix|${g.filterKey}|${g.examType}|${g.studyMode}|${g.score}|${g.status}"
        val occurrence = seen.getOrDefault(base, 0)
        seen[base] = occurrence + 1
        "$base|$occurrence" to g
    }
}

@Composable
private fun HypotheticalGradeRow(
    item: JxfwHypotheticalGrade,
    scale: GpaScale,
    shape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val scaledGpa = remember(item, scale) { JxfwParse.deriveGpaFromScore(item.score, scale) }
    Surface(
        shape = shape,
        color = scheme.surfaceContainerLow,
        modifier =
            modifier
                .fillMaxWidth()
                .mintClickable(pressedScale = 0.98f, role = Role.Button, onClick = onClick),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = stringResource(R.string.grades_sim_planned_name_prefix, item.name),
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.grades_sim_planned_meta, formatCompactDecimal(item.credit)),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Tag(
                    text = stringResource(R.string.grades_sim_planned_est_score, item.score),
                    bg = scheme.primaryContainer,
                    fg = scheme.onPrimaryContainer,
                    tabularNums = true,
                )
                scaledGpa?.let { gpa ->
                    Text(
                        text =
                            if (scale == GpaScale.PERCENTAGE_100) {
                                stringResource(R.string.grades_scale_100_value, formatGpaForScale(gpa, scale))
                            } else {
                                stringResource(R.string.grades_gpa_value, formatGpaForScale(gpa, scale))
                            },
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun GradeRow(
    grade: JxfwGrade,
    scale: GpaScale = GpaScale.GDUT_5,
    overriddenScore: String? = null,
    showTerm: Boolean,
    excluded: Boolean,
    superseded: Boolean = false,
    shape: Shape = MaterialTheme.shapes.large,
    onOpenEval: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val dash = stringResource(R.string.grades_dash)
    val effectiveGrade =
        remember(grade, overriddenScore) {
            if (overriddenScore.isNullOrBlank()) {
                grade
            } else {
                JxfwParse.applySimulation(listOf(grade), scoreOverrides = mapOf(grade.filterKey to overriddenScore)).first()
            }
        }
    val hasOverride = !overriddenScore.isNullOrBlank()
    val isDeferred = JxfwParse.isDeferredGrade(effectiveGrade)
    val isUngraded = JxfwParse.isUngradedGrade(effectiveGrade)
    val unevaluated = effectiveGrade.unevaluated
    val scaledGpa = remember(effectiveGrade, scale) { JxfwParse.gradeGpa(effectiveGrade, scale) }
    val metaParts =
        remember(grade, resources) {
            buildList {
                grade.credit?.takeIf { it > 0.0 }?.let {
                    add(resources.getString(R.string.grades_credit_value, formatCompactDecimal(it)))
                }
                if (grade.category.isNotBlank()) add(grade.category)
                if (grade.studyMode.isNotBlank()) add(grade.studyMode)
                if (grade.examType.isNotBlank()) add(grade.examType)
                if (grade.status.isNotBlank() && grade.status != grade.examType) add(grade.status)
            }.joinToString(" · ")
        }
    val scoreText =
        when {
            unevaluated -> stringResource(R.string.grades_unevaluated_tag)
            isDeferred -> stringResource(R.string.grades_deferred)
            isUngraded -> dash
            else -> effectiveGrade.score.ifBlank { dash }
        }
    val failed =
        !isDeferred &&
            !isUngraded &&
            !superseded &&
            (effectiveGrade.gpa == 0.0 || effectiveGrade.score.toDoubleOrNull()?.let { it < 60.0 } == true)
    val scoreColor by
        animateColorAsState(
            targetValue =
                when {
                    excluded || isDeferred || isUngraded || superseded -> MaterialTheme.colorScheme.onSurfaceVariant
                    failed -> MintTheme.colors.removed
                    else -> MaterialTheme.colorScheme.primary
                },
            animationSpec = MintTheme.effects(),
            label = "grade-row-score-color",
        )
    val containerColor by
        animateColorAsState(
            targetValue = if (excluded || superseded) MaterialTheme.colorScheme.surfaceContainerLow else MintTheme.card,
            animationSpec = MintTheme.effects(),
            label = "grade-row-container-color",
        )
    val rowAlpha =
        animateFloatAsState(
            targetValue = if (excluded || superseded || isDeferred) 0.58f else 1f,
            animationSpec = MintTheme.effects(),
            label = "grade-row-alpha",
        )

    Surface(
        shape = shape,
        color = containerColor,
        modifier =
            modifier
                .fillMaxWidth()
                .mintClickable(pressedScale = 0.98f, role = Role.Button, onClick = onClick),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .graphicsLayer { alpha = rowAlpha.value },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    grade.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (excluded) TextDecoration.LineThrough else null,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (metaParts.isNotBlank() || grade.generalType != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        grade.generalType?.let { GeneralCourseTypeTag(it) }
                        if (metaParts.isNotBlank()) {
                            Text(
                                metaParts,
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (showTerm && grade.term.isNotBlank()) {
                    Text(
                        JxfwParse.termLabel(grade.term),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (hasOverride) {
                    val originalLabel = grade.score.ifBlank { dash }
                    Tag(
                        text = stringResource(R.string.grades_sim_score_override_badge, scoreText, originalLabel),
                        bg = MaterialTheme.colorScheme.primaryContainer,
                        fg = MaterialTheme.colorScheme.onPrimaryContainer,
                        tabularNums = true,
                    )
                } else {
                    Text(
                        scoreText,
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = scoreColor,
                        textDecoration = if (superseded && !isDeferred && !isUngraded) TextDecoration.LineThrough else null,
                        maxLines = 1,
                    )
                }
                if (superseded) {
                    Text(
                        stringResource(R.string.grades_superseded_tag),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                } else if (unevaluated) {
                    Text(
                        stringResource(R.string.grades_go_eval),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier =
                            Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .mintClickable(pressedScale = 0.96f, role = Role.Button, onClick = onOpenEval)
                                .padding(vertical = 4.dp)
                                .wrapContentSize(Alignment.CenterEnd),
                    )
                } else if (!isDeferred && !isUngraded) {
                    scaledGpa?.let { gpa ->
                        Text(
                            text =
                                if (scale == GpaScale.PERCENTAGE_100) {
                                    stringResource(R.string.grades_scale_100_value, formatGpaForScale(gpa, scale))
                                } else {
                                    stringResource(R.string.grades_gpa_value, formatCompactDecimal(gpa))
                                },
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private fun formatCompactDecimal(value: Double): String = DecimalFormat("0.##", DecimalFormatSymbols(Locale.US)).format(value)

@Composable
private fun GradeDetailSheet(
    grade: JxfwGrade,
    scale: GpaScale = GpaScale.GDUT_5,
    simulatorMode: Boolean = false,
    overriddenScore: String? = null,
    excluded: Boolean,
    superseded: Boolean,
    onApplyScoreOverride: (String?) -> Unit = {},
    onToggleExclude: () -> Unit,
    onOpenEval: () -> Unit,
    onDismiss: () -> Unit,
) {
    val dash = stringResource(R.string.grades_dash)
    var overrideDraft by remember(grade.filterKey, overriddenScore) {
        mutableStateOf(overriddenScore ?: grade.score)
    }
    val effectiveGrade =
        remember(grade, overriddenScore) {
            if (overriddenScore.isNullOrBlank()) {
                grade
            } else {
                JxfwParse.applySimulation(listOf(grade), scoreOverrides = mapOf(grade.filterKey to overriddenScore)).first()
            }
        }
    val isDeferred = JxfwParse.isDeferredGrade(effectiveGrade)
    val isUngraded = JxfwParse.isUngradedGrade(effectiveGrade)
    val scaledGpa = remember(effectiveGrade, scale) { JxfwParse.gradeGpa(effectiveGrade, scale) }
    val draftGpa = remember(overrideDraft, scale) { JxfwParse.deriveGpaFromScore(overrideDraft, scale) }
    val scoreText =
        when {
            effectiveGrade.unevaluated -> stringResource(R.string.grades_unevaluated_tag)
            isDeferred -> stringResource(R.string.grades_deferred)
            isUngraded -> dash
            else -> effectiveGrade.score.ifBlank { dash }
        }
    val failed =
        !isDeferred &&
            !isUngraded &&
            !superseded &&
            (effectiveGrade.gpa == 0.0 || effectiveGrade.score.toDoubleOrNull()?.let { it < 60.0 } == true)
    val scoreColor =
        when {
            excluded || isDeferred || isUngraded || superseded || effectiveGrade.unevaluated -> MaterialTheme.colorScheme.onSurfaceVariant
            failed -> MintTheme.colors.removed
            else -> MaterialTheme.colorScheme.primary
        }
    val breakdown = grade.breakdown?.takeIf { it.hasAnyDetail() }
    val components = breakdown?.activeComponents().orEmpty()

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    grade.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        scoreText,
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = scoreColor,
                        maxLines = 1,
                    )
                    if (!effectiveGrade.unevaluated && !isDeferred && !isUngraded) {
                        scaledGpa?.let { gpa ->
                            Text(
                                text =
                                    if (scale == GpaScale.PERCENTAGE_100) {
                                        stringResource(R.string.grades_scale_100_value, formatGpaForScale(gpa, scale))
                                    } else {
                                        stringResource(R.string.grades_gpa_value, formatCompactDecimal(gpa))
                                    },
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (simulatorMode || !overriddenScore.isNullOrBlank()) {
                SectionLabel(
                    stringResource(R.string.grades_sim_override_section),
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                MintCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.grades_sim_override_official_hint, grade.score.ifBlank { dash }),
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TonalField(
                            label = stringResource(R.string.grades_sim_override_field_label),
                            value = overrideDraft,
                            onChange = { overrideDraft = it },
                            isError = overrideDraft.isNotBlank() && draftGpa == null,
                            supporting =
                                if (draftGpa != null) {
                                    if (scale == GpaScale.PERCENTAGE_100) {
                                        stringResource(R.string.grades_scale_100_value, formatGpaForScale(draftGpa, scale))
                                    } else {
                                        stringResource(R.string.grades_gpa_value, formatGpaForScale(draftGpa, scale))
                                    }
                                } else if (overrideDraft.isNotBlank()) {
                                    stringResource(R.string.grades_sim_override_invalid)
                                } else {
                                    null
                                },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!overriddenScore.isNullOrBlank()) {
                                FilledTonalButton(
                                    onClick = {
                                        overrideDraft = grade.score
                                        onApplyScoreOverride(null)
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                ) {
                                    Text(stringResource(R.string.grades_sim_override_restore), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Button(
                                enabled = draftGpa != null && overrideDraft.trim() != (overriddenScore ?: grade.score).trim(),
                                onClick = {
                                    val trimmed = overrideDraft.trim()
                                    if (trimmed == grade.score.trim()) {
                                        onApplyScoreOverride(null)
                                    } else {
                                        onApplyScoreOverride(trimmed)
                                    }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.grades_sim_override_apply), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            if (breakdown != null) {
                SectionLabel(
                    stringResource(R.string.grades_detail_breakdown_section),
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                ExpressiveGroup {
                    components.forEach { comp ->
                        item {
                            val labelRes =
                                when (comp.kind) {
                                    JxfwGradeBreakdown.Kind.USUAL -> R.string.grades_detail_usual
                                    JxfwGradeBreakdown.Kind.LAB -> R.string.grades_detail_lab
                                    JxfwGradeBreakdown.Kind.MIDTERM -> R.string.grades_detail_midterm
                                    JxfwGradeBreakdown.Kind.FINAL -> R.string.grades_detail_final
                                }
                            val weightText =
                                comp.weight
                                    ?.takeIf { w -> w.toDoubleOrNull()?.let { it != 0.0 } ?: (w != "0") }
                                    ?.let { stringResource(R.string.grades_detail_weight_percent, it) }
                            GradeDetailRow(
                                label = stringResource(labelRes),
                                secondaryLabel = weightText,
                                value = comp.score ?: dash,
                                emphasizeValue = true,
                            )
                        }
                    }
                    breakdown.recordedBy?.takeIf { it.isNotBlank() }?.let { teacher ->
                        item {
                            GradeDetailRow(
                                label = stringResource(R.string.grades_detail_recorded_by),
                                value = teacher,
                            )
                        }
                    }
                    breakdown.recordedAt?.takeIf { it.isNotBlank() }?.let { time ->
                        item {
                            GradeDetailRow(
                                label = stringResource(R.string.grades_detail_recorded_at),
                                value = time,
                            )
                        }
                    }
                }
            }

            val hasCourseInfo =
                grade.code.isNotBlank() ||
                    grade.term.isNotBlank() ||
                    grade.credit != null ||
                    grade.category.isNotBlank() ||
                    grade.subCategory.isNotBlank() ||
                    grade.studyMode.isNotBlank() ||
                    grade.examType.isNotBlank() ||
                    grade.status.isNotBlank()
            if (hasCourseInfo) {
                SectionLabel(
                    stringResource(R.string.grades_detail_course_section),
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                ExpressiveGroup {
                    if (grade.code.isNotBlank()) {
                        item {
                            GradeDetailRow(
                                label = stringResource(R.string.grades_detail_code),
                                value = grade.code,
                            )
                        }
                    }
                    if (grade.term.isNotBlank()) {
                        item {
                            GradeDetailRow(
                                label = stringResource(R.string.grades_detail_term),
                                value = JxfwParse.termLabel(grade.term),
                            )
                        }
                    }
                    grade.credit?.let { credit ->
                        item {
                            GradeDetailRow(
                                label = stringResource(R.string.grades_detail_credit),
                                value = formatCompactDecimal(credit),
                            )
                        }
                    }
                    if (grade.category.isNotBlank()) {
                        item {
                            GradeDetailRow(
                                label = stringResource(R.string.grades_detail_category),
                                value = grade.category,
                            )
                        }
                    }
                    if (grade.subCategory.isNotBlank()) {
                        item {
                            GradeDetailRow(
                                label = stringResource(R.string.grades_detail_sub_category),
                                value = grade.subCategory,
                            )
                        }
                    }
                    if (grade.studyMode.isNotBlank()) {
                        item {
                            GradeDetailRow(
                                label = stringResource(R.string.grades_detail_study_mode),
                                value = grade.studyMode,
                            )
                        }
                    }
                    if (grade.examType.isNotBlank()) {
                        item {
                            GradeDetailRow(
                                label = stringResource(R.string.grades_detail_exam_type),
                                value = grade.examType,
                            )
                        }
                    }
                    if (grade.status.isNotBlank() && grade.status != grade.examType) {
                        item {
                            GradeDetailRow(
                                label = stringResource(R.string.grades_detail_status),
                                value = grade.status,
                            )
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (grade.unevaluated) {
                    FilledTonalButton(
                        onClick = onOpenEval,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.grades_go_eval), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                FilledTonalButton(
                    onClick = onToggleExclude,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(
                            if (excluded) R.string.grades_detail_include_action else R.string.grades_detail_exclude_action,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun GradeDetailRow(
    label: String,
    value: String,
    secondaryLabel: String? = null,
    emphasizeValue: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!secondaryLabel.isNullOrBlank()) {
                Text(
                    secondaryLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        Text(
            value,
            style =
                (if (emphasizeValue) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
                    .copy(fontFeatureSettings = "tnum"),
            fontWeight = if (emphasizeValue) FontWeight.SemiBold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
