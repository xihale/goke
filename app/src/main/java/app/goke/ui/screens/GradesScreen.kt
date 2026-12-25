package app.goke.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwGradeBreakdown
import app.goke.core.jxfw.JxfwGradeSummary
import app.goke.core.jxfw.JxfwParse
import app.goke.jxfw.JxfwException
import app.goke.jxfw.JxfwGradesState
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.OnJxfwAuthReturn
import app.goke.ui.Route
import app.goke.ui.components.CopyErrorButton
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ErrorMessageMapper
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.InlineTabItem
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.JxfwCaptchaRecoveryHost
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintErrorBanner
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberJxfwCaptchaRecovery
import app.goke.ui.icons.Grade
import app.goke.ui.icons.Notes
import app.goke.ui.icons.School
import app.goke.ui.theme.LocalThemeScope
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.launch
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** 「成绩与绩点」：本地只读查询教务成绩、按学期筛选并汇总加权均绩。 */
@Composable
fun GradesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    val jxfwState by app.jxfw.state.collectAsStateWithLifecycle()
    val gradesState by app.jxfw.gradesState.collectAsStateWithLifecycle()
    var transcriptBusy by remember { mutableStateOf(false) }
    var lastFailedTranscript by remember { mutableStateOf(false) }
    var pendingTranscriptAfterAuth by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<Pair<JxfwException.Kind?, String>?>(null) }
    LaunchedEffect(Unit) { app.jxfw.hydrateGrades() }

    val onRefresh: () -> Unit = {
        localError = null
        lastFailedTranscript = false
        scope.launch {
            app.jxfw
                .refreshGrades()
                .onSuccess { list ->
                    actions.feedback(FeedbackEvent.SUCCESS)
                    actions.toast(ctx.getString(R.string.grades_refreshed_toast, list.size))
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
                            actions.toast(ctx.getString(R.string.grades_transcript_success_toast, list.size))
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
    val captchaRecovery =
        rememberJxfwCaptchaRecovery(
            username = jxfwState.username.orEmpty(),
            onRetry = onRefresh,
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
        onBack = onBack,
        onOpenJxfw = {
            pendingTranscriptAfterAuth = false
            nav.push(Route.Jxfw(returnToCaller = true))
        },
        onRefresh = onRefresh,
        onTranscriptLookup = onTranscriptLookup,
        onRetryError = {
            if (lastFailedTranscript) {
                onTranscriptLookup()
            } else {
                onRefresh()
            }
        },
        onOpenEval = { grade -> nav.push(Route.Evaluation(courseName = grade.name)) },
        onStartCaptcha = captchaRecovery::start,
        onPortalSelfCheck = {
            app.portalChecker.requestAutoCheckOnNextOpen()
            nav.push(Route.Reliability)
        },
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
    onTranscriptLookup: () -> Unit = {},
    onRetryError: () -> Unit = onRefresh,
    onStartCaptcha: (() -> Unit)? = null,
    onPortalSelfCheck: (() -> Unit)? = null,
) {
    var selectedTerm by rememberSaveable { mutableStateOf<String?>(null) }
    var excludedKeys by remember { mutableStateOf(emptySet<String>()) }
    var excludedCategories by remember { mutableStateOf(emptySet<String>()) }
    var inspectedGrade by remember { mutableStateOf<JxfwGrade?>(null) }
    var showTranscriptConfirm by remember { mutableStateOf(false) }
    val isBusy = gradesState.busy || transcriptBusy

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
    val supersededKeys =
        remember(gradesState.grades) {
            JxfwParse.supersededGradeKeys(gradesState.grades)
        }
    val visibleGrades =
        remember(termGrades, activeExcludedCategories) {
            JxfwParse.filterGrades(termGrades, excludedCategories = activeExcludedCategories)
        }
    val summary =
        remember(termGrades, activeExcludedKeys, activeExcludedCategories, supersededKeys) {
            JxfwParse.summarizeGrades(
                termGrades,
                excludedKeys = activeExcludedKeys,
                excludedCategories = activeExcludedCategories,
                supersededKeys = supersededKeys,
            )
        }
    val hasFilter = activeExcludedKeys.isNotEmpty() || activeExcludedCategories.isNotEmpty()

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
                    CircularProgressIndicator(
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
    ) {
        if (!loggedIn) {
            EmptyState(
                title = stringResource(R.string.grades_not_logged_in_title),
                hint = stringResource(R.string.grades_not_logged_in_hint),
                icon = Icons.Rounded.School,
                actionLabel = stringResource(R.string.jxfw_card_bind_action),
                onAction = onOpenJxfw,
                modifier = Modifier.padding(top = 48.dp, start = 24.dp, end = 24.dp),
            )
            return@MintScreen
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "summary") {
                GradesSummaryCard(
                    summary = summary,
                    gradesState = gradesState,
                    busy = isBusy,
                    filteredByTerm = activeTerm != null,
                    hasFilter = hasFilter,
                    onRefresh = onRefresh,
                )
            }

            if (transcriptBusy) {
                item(key = "transcript-loading") {
                    MintCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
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
                        modifier = Modifier.padding(top = 4.dp),
                        contentPadding = PaddingValues(0.dp),
                    )
                }
            }

            if (categories.isNotEmpty()) {
                item(key = "categories") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        item(key = "category-all") {
                            InlineTabItem(
                                label = stringResource(R.string.grades_filter_all),
                                selected = !hasFilter,
                                role = Role.Checkbox,
                                onClick = {
                                    excludedCategories = emptySet()
                                    excludedKeys = emptySet()
                                },
                            )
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
                        modifier = Modifier.padding(top = 20.dp, start = 8.dp, end = 8.dp),
                    )
                }
            } else {
                item(key = "list-header") {
                    Column(
                        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        SectionLabel(stringResource(R.string.grades_list_section, visibleGrades.size))
                        Text(
                            stringResource(R.string.grades_filter_toggle_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                itemsIndexed(
                    visibleGrades,
                    key = { index, g -> "$index|${g.filterKey}" },
                ) { idx, grade ->
                    val excluded = grade.filterKey in activeExcludedKeys
                    val superseded = grade.filterKey in supersededKeys
                    GradeRow(
                        grade = grade,
                        showTerm = activeTerm == null,
                        excluded = excluded,
                        superseded = superseded,
                        shape = expressiveItemShape(idx, visibleGrades.size),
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
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                            )
                        }
                        itemsIndexed(
                            preTransferVisible,
                            key = { index, g -> "pre|$index|${g.filterKey}" },
                        ) { idx, grade ->
                            GradeRow(
                                grade = grade,
                                showTerm = true,
                                excluded = grade.filterKey in excludedKeys,
                                superseded = grade.filterKey in supersededKeys,
                                shape = expressiveItemShape(idx, preTransferVisible.size),
                                onOpenEval = { onOpenEval(grade) },
                                onClick = { inspectedGrade = grade },
                            )
                        }
                    }
                    if (otherExcludedVisible.isNotEmpty()) {
                        item(key = "other-excluded-spacer") {
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    itemsIndexed(
                        otherExcludedVisible,
                        key = { index, g -> "excluded|$index|${g.filterKey}" },
                    ) { idx, grade ->
                        GradeRow(
                            grade = grade,
                            showTerm = true,
                            excluded = grade.filterKey in excludedKeys,
                            superseded = grade.filterKey in supersededKeys,
                            shape = expressiveItemShape(idx, otherExcludedVisible.size),
                            onOpenEval = { onOpenEval(grade) },
                            onClick = { inspectedGrade = grade },
                        )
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

    inspectedGrade?.let { detail ->
        val key = detail.filterKey
        GradeDetailSheet(
            grade = detail,
            excluded = key in excludedKeys,
            superseded = key in supersededKeys,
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
                    Text(stringResource(R.string.cancel), maxLines = 1)
                }
                Button(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.grades_transcript_confirm_action), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun GradesSummaryCard(
    summary: JxfwGradeSummary,
    gradesState: JxfwGradesState,
    busy: Boolean,
    filteredByTerm: Boolean,
    hasFilter: Boolean,
    onRefresh: () -> Unit,
) {
    val dash = stringResource(R.string.grades_dash)
    val gpaDisplay =
        summary.weightedGpa?.let {
            String.format(Locale.US, "%.2f", it)
        } ?: dash
    val earnedCreditsText = stringResource(R.string.grades_earned_credits, formatCompactDecimal(summary.earnedCredits))
    val creditsText = stringResource(R.string.grades_total_credits, formatCompactDecimal(summary.totalCredits))
    val countText = stringResource(R.string.grades_course_count, summary.count)
    val fetchedText =
        gradesState.fetchedAt?.let {
            stringResource(R.string.grades_last_fetched, jxfwStamp(it))
        } ?: stringResource(R.string.grades_never_fetched)
    val gpaTitleRes =
        when {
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
            verticalAlignment = Alignment.CenterVertically,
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
                Text(
                    gpaDisplay,
                    style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = heroFg,
                )
            }
            FilledTonalButton(
                enabled = !busy,
                onClick = onRefresh,
                modifier = Modifier.heightIn(min = 48.dp),
                colors =
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = scheme.surfaceContainerHigh,
                        contentColor = scheme.onSurface,
                    ),
            ) {
                if (gradesState.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.grades_refreshing), maxLines = 1)
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.grades_refresh), maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "$earnedCreditsText · $creditsText · $countText · $fetchedText",
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = heroSubFg,
        )
    }
}

@Composable
internal fun GradesErrorBanner(
    gradesState: JxfwGradesState,
    busy: Boolean = gradesState.busy,
    onOpenJxfw: () -> Unit,
    onRetry: () -> Unit,
    onStartCaptcha: (() -> Unit)? = null,
    onPortalSelfCheck: (() -> Unit)? = null,
) {
    val app = LocalApp.current
    val kind = gradesState.lastErrorKind
    val raw = gradesState.lastError
    val message = ErrorMessageMapper.mapJxfwMessage(kind, raw)
    val needsRelogin = ErrorMessageMapper.suggestsRelogin(raw, kind)
    val suggestsSelfCheck = ErrorMessageMapper.suggestsPortalSelfCheck(raw, kind)
    val isUnexpected =
        kind == null ||
            kind == JxfwException.Kind.NETWORK ||
            kind == JxfwException.Kind.PROTOCOL ||
            kind == JxfwException.Kind.OTHER
    val reports by app.errors.reports.collectAsStateWithLifecycle()
    val host = app.jxfw.portalHost
    val extraContext =
        remember(kind, raw, host) {
            buildMap {
                put("source", "JxfwGrades")
                kind?.name?.let { put("kind", it) }
                if (host.isNotBlank()) put("portal", host)
                if (!raw.isNullOrBlank()) put("raw", raw)
            }
        }
    MintErrorBanner(
        message = message,
        modifier = Modifier.padding(top = 6.dp),
        primaryActionLabel = stringResource(R.string.error_banner_retry),
        onPrimaryAction = onRetry,
        primaryActionEnabled = !busy,
        secondaryActionLabel = if (needsRelogin) stringResource(R.string.grades_relogin_jxfw) else null,
        onSecondaryAction = if (needsRelogin) onOpenJxfw else null,
        onPortalSelfCheck = if (suggestsSelfCheck) onPortalSelfCheck else null,
        trailingAction = {
            if (kind == JxfwException.Kind.CAPTCHA && onStartCaptcha != null) {
                TextButton(
                    onClick = onStartCaptcha,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                ) {
                    Text(stringResource(R.string.jxfw_captcha_action))
                }
            }
            if (kind == JxfwException.Kind.SMS && host.isNotBlank()) {
                val ctx = LocalContext.current
                TextButton(
                    onClick = {
                        runCatching {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, host.toUri())
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                ) {
                    Text(host.removePrefix("https://"))
                }
            }
            if (isUnexpected && !raw.isNullOrBlank()) {
                CopyErrorButton(
                    errorSummary = raw,
                    reports = reports,
                    extraContext = extraContext,
                    reporter = app.errors,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        },
    )
}

@Composable
private fun GradeRow(
    grade: JxfwGrade,
    showTerm: Boolean,
    excluded: Boolean,
    superseded: Boolean = false,
    shape: Shape = MaterialTheme.shapes.large,
    onOpenEval: () -> Unit,
    onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val dash = stringResource(R.string.grades_dash)
    val isDeferred = JxfwParse.isDeferredGrade(grade)
    val isUngraded = JxfwParse.isUngradedGrade(grade)
    val unevaluated = grade.unevaluated
    val metaParts =
        remember(grade, ctx) {
            buildList {
                grade.credit?.takeIf { it > 0.0 }?.let {
                    add(ctx.getString(R.string.grades_credit_value, formatCompactDecimal(it)))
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
            else -> grade.score.ifBlank { dash }
        }
    val failed =
        !isDeferred &&
            !isUngraded &&
            !superseded &&
            (grade.gpa == 0.0 || grade.score.toDoubleOrNull()?.let { it < 60.0 } == true)
    val scoreColor =
        when {
            excluded || isDeferred || isUngraded || superseded -> MaterialTheme.colorScheme.onSurfaceVariant
            failed -> MintTheme.colors.removed
            else -> MaterialTheme.colorScheme.primary
        }

    Surface(
        shape = shape,
        color = if (excluded || superseded) MaterialTheme.colorScheme.surfaceContainerLow else MintTheme.card,
        modifier =
            Modifier
                .fillMaxWidth()
                .mintClickable(pressedScale = 0.98f, role = Role.Button, onClick = onClick),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .alpha(if (excluded || superseded || isDeferred) 0.58f else 1f),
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
                if (metaParts.isNotBlank()) {
                    Text(
                        metaParts,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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
                Text(
                    scoreText,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = scoreColor,
                    textDecoration = if (superseded && !isDeferred && !isUngraded) TextDecoration.LineThrough else null,
                    maxLines = 1,
                )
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
                                .padding(vertical = 4.dp)
                                .mintClickable(pressedScale = 0.96f, role = Role.Button, onClick = onOpenEval),
                    )
                } else if (!isDeferred && !isUngraded) {
                    grade.gpa?.let { gpa ->
                        Text(
                            stringResource(R.string.grades_gpa_value, formatCompactDecimal(gpa)),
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
    excluded: Boolean,
    superseded: Boolean,
    onToggleExclude: () -> Unit,
    onOpenEval: () -> Unit,
    onDismiss: () -> Unit,
) {
    val dash = stringResource(R.string.grades_dash)
    val isDeferred = JxfwParse.isDeferredGrade(grade)
    val isUngraded = JxfwParse.isUngradedGrade(grade)
    val scoreText =
        when {
            grade.unevaluated -> stringResource(R.string.grades_unevaluated_tag)
            isDeferred -> stringResource(R.string.grades_deferred)
            isUngraded -> dash
            else -> grade.score.ifBlank { dash }
        }
    val failed =
        !isDeferred &&
            !isUngraded &&
            !superseded &&
            (grade.gpa == 0.0 || grade.score.toDoubleOrNull()?.let { it < 60.0 } == true)
    val scoreColor =
        when {
            excluded || isDeferred || isUngraded || superseded || grade.unevaluated -> MaterialTheme.colorScheme.onSurfaceVariant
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
                    if (!grade.unevaluated && !isDeferred && !isUngraded) {
                        grade.gpa?.let { gpa ->
                            Text(
                                stringResource(R.string.grades_gpa_value, formatCompactDecimal(gpa)),
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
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
                        Text(stringResource(R.string.grades_go_eval), maxLines = 1)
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
