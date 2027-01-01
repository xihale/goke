package app.goke.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.jxfw.GpaScale
import app.goke.core.jxfw.JxfwHypotheticalGrade
import app.goke.core.jxfw.JxfwParse
import app.goke.core.jxfw.JxfwTargetGpaResult
import app.goke.core.jxfw.JxfwTermGpaTrendPoint
import app.goke.ui.components.DiscardChangesDialog
import app.goke.ui.components.HoldDragMenu
import app.goke.ui.components.HoldDragOption
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TonalField
import app.goke.ui.components.isHypotheticalCourseDraftDirty
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.ExpandMore
import app.goke.ui.icons.Tune
import app.goke.ui.theme.MintTheme
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

internal fun gpaScaleLabelRes(scale: GpaScale): Int =
    when (scale) {
        GpaScale.GDUT_5 -> R.string.grades_scale_gdut_5
        GpaScale.STANDARD_4 -> R.string.grades_scale_standard_4
        GpaScale.WES_4 -> R.string.grades_scale_wes_4
        GpaScale.PERCENTAGE_100 -> R.string.grades_scale_percentage_100
    }

internal fun formatGpaForScale(
    value: Double,
    scale: GpaScale,
): String =
    if (scale.fractionDigits == 1) {
        String.format(Locale.US, "%.1f", value)
    } else {
        String.format(Locale.US, "%.2f", value)
    }

internal fun formatSignedDelta(
    delta: Double,
    scale: GpaScale,
): String {
    val sign = if (delta >= 0.0) "+" else "-"
    return "$sign${formatGpaForScale(abs(delta), scale)}"
}

internal fun compactTermShortLabel(termCode: String): String {
    val trimmed = termCode.trim()
    if (trimmed.length != 6) return trimmed
    val year = trimmed.substring(0, 4)
    val sem =
        when (trimmed.substring(4, 6)) {
            "01" -> "1"
            "02" -> "2"
            else -> trimmed.substring(4, 6)
        }
    return "$year-$sem"
}

private fun formatCompactNum(value: Double): String = DecimalFormat("0.##", DecimalFormatSymbols(Locale.US)).format(value)

@Composable
internal fun GpaScaleSwitcher(
    selectedScale: GpaScale,
    onSelectScale: (GpaScale) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val switcherCd = stringResource(R.string.grades_scale_switcher_cd)
    val options =
        GpaScale.entries.map { scale ->
            HoldDragOption(
                value = scale,
                label = stringResource(gpaScaleLabelRes(scale)),
            )
        }
    HoldDragMenu(
        options = options,
        selected = selectedScale,
        onSelect = onSelectScale,
        modifier = Modifier.semantics { contentDescription = switcherCd },
    ) { _ ->
        Surface(
            shape = CircleShape,
            color = scheme.surfaceContainerLowest,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(gpaScaleLabelRes(selectedScale)),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
internal fun GradesTrendCard(
    points: List<JxfwTermGpaTrendPoint>,
    scale: GpaScale,
    selectedTerm: String?,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectTerm: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (points.size < 2) return
    val scheme = MaterialTheme.colorScheme
    val toggleCd =
        stringResource(if (expanded) R.string.grades_trend_collapse_cd else R.string.grades_trend_expand_cd)

    MintCard(modifier = modifier) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = toggleCd }
                    .mintClickable(pressedScale = 0.99f, role = Role.Button, onClick = onToggleExpanded),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.grades_trend_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val chevronRotationState =
                animateFloatAsState(
                    targetValue = if (expanded) 180f else 0f,
                    animationSpec = MintTheme.spec(),
                    label = "grades-trend-chevron",
                )
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier =
                    Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = chevronRotationState.value },
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(width = 14.dp, height = 2.5.dp)
                                        .background(scheme.primary, CircleShape),
                            )
                            Text(
                                text = stringResource(R.string.grades_trend_term_legend),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Canvas(modifier = Modifier.size(width = 14.dp, height = 2.5.dp)) {
                                drawLine(
                                    color = scheme.outline,
                                    start = Offset(0f, size.height / 2f),
                                    end = Offset(size.width, size.height / 2f),
                                    strokeWidth = size.height,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f),
                                )
                            }
                            Text(
                                text = stringResource(R.string.grades_trend_cumulative_legend),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.grades_trend_tap_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }

                GradesTrendCanvas(
                    points = points,
                    scale = scale,
                    selectedTerm = selectedTerm,
                    onTapTerm = { tappedTerm ->
                        onSelectTerm(if (selectedTerm == tappedTerm) null else tappedTerm)
                    },
                )
            }
        }
    }
}

@Composable
private fun GradesTrendCanvas(
    points: List<JxfwTermGpaTrendPoint>,
    scale: GpaScale,
    selectedTerm: String?,
    onTapTerm: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle =
        MaterialTheme.typography.labelSmall.copy(
            fontFeatureSettings = "tnum",
            color = scheme.onSurfaceVariant,
        )
    val selectedLabelStyle =
        MaterialTheme.typography.labelSmall.copy(
            fontFeatureSettings = "tnum",
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
    val valueStyle =
        MaterialTheme.typography.labelSmall.copy(
            fontFeatureSettings = "tnum",
            fontWeight = FontWeight.SemiBold,
            color = scheme.primary,
        )

    val allValues = points.flatMap { listOf(it.termGpa, it.cumulativeGpa) }
    val rawMin = allValues.minOrNull() ?: 0.0
    val rawMax = allValues.maxOrNull() ?: scale.maxValue
    val pad = if (scale == GpaScale.PERCENTAGE_100) 4.0 else 0.35
    val yMin = (rawMin - pad).coerceAtLeast(0.0)
    val yMax = (rawMax + pad).coerceAtMost(scale.maxValue).coerceAtLeast(yMin + 0.2)
    val ySpan = (yMax - yMin).coerceAtLeast(0.1)

    val activeIndex =
        selectedTerm?.let { sel -> points.indexOfFirst { it.term == sel } }?.takeIf { it >= 0 }
            ?: points.lastIndex

    Canvas(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(124.dp)
                .pointerInput(points) {
                    detectTapGestures { offset ->
                        val leftPad = with(density) { 26.dp.toPx() }
                        val rightPad = with(density) { 26.dp.toPx() }
                        val usableWidth = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                        val stepX = usableWidth / (points.size - 1).coerceAtLeast(1)
                        var nearestIdx = 0
                        var bestDist = Float.MAX_VALUE
                        points.indices.forEach { idx ->
                            val x = leftPad + idx * stepX
                            val dist = abs(offset.x - x)
                            if (dist < bestDist) {
                                bestDist = dist
                                nearestIdx = idx
                            }
                        }
                        onTapTerm(points[nearestIdx].term)
                    }
                },
    ) {
        val leftPad = 26.dp.toPx()
        val rightPad = 26.dp.toPx()
        val topPad = 22.dp.toPx()
        val bottomPad = 26.dp.toPx()
        val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
        val stepX = chartW / (points.size - 1).coerceAtLeast(1)

        fun yFor(value: Double): Float {
            val frac = ((value - yMin) / ySpan).toFloat().coerceIn(0f, 1f)
            return topPad + chartH * (1f - frac)
        }

        // Subtle horizontal gridlines
        val gridLineStroke = 1.dp.toPx()
        for (i in 0..2) {
            val y = topPad + chartH * (i / 2f)
            drawLine(
                color = scheme.outlineVariant.copy(alpha = 0.55f),
                start = Offset(8.dp.toPx(), y),
                end = Offset(size.width - 8.dp.toPx(), y),
                strokeWidth = gridLineStroke,
            )
        }

        // Cumulative GPA dashed polyline
        val cumPath = Path()
        points.forEachIndexed { idx, pt ->
            val x = leftPad + idx * stepX
            val y = yFor(pt.cumulativeGpa)
            if (idx == 0) cumPath.moveTo(x, y) else cumPath.lineTo(x, y)
        }
        drawPath(
            path = cumPath,
            color = scheme.outline,
            style =
                Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                ),
        )

        // Term GPA solid polyline
        val termPath = Path()
        points.forEachIndexed { idx, pt ->
            val x = leftPad + idx * stepX
            val y = yFor(pt.termGpa)
            if (idx == 0) termPath.moveTo(x, y) else termPath.lineTo(x, y)
        }
        drawPath(
            path = termPath,
            color = scheme.primary,
            style =
                Stroke(
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
        )

        // Data points & X-axis labels
        val labelStep = if (points.size <= 5) 1 else ((points.size + 3) / 4)
        points.forEachIndexed { idx, pt ->
            val x = leftPad + idx * stepX
            val y = yFor(pt.termGpa)
            val isActive = idx == activeIndex
            if (isActive) {
                drawCircle(
                    color = scheme.primaryContainer,
                    radius = 8.dp.toPx(),
                    center = Offset(x, y),
                )
                drawCircle(
                    color = scheme.primary,
                    radius = 4.5.dp.toPx(),
                    center = Offset(x, y),
                )
                drawCircle(
                    color = scheme.surfaceContainerLowest,
                    radius = 4.5.dp.toPx(),
                    center = Offset(x, y),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                val valText = formatGpaForScale(pt.termGpa, scale)
                val valLayout = textMeasurer.measure(valText, style = valueStyle)
                val valX = (x - valLayout.size.width / 2f).coerceIn(4f, size.width - valLayout.size.width - 4f)
                val valY = (y - valLayout.size.height - 6.dp.toPx()).coerceAtLeast(0f)
                drawText(valLayout, topLeft = Offset(valX, valY))
            } else {
                drawCircle(
                    color = scheme.surfaceContainerLowest,
                    radius = 3.5.dp.toPx(),
                    center = Offset(x, y),
                )
                drawCircle(
                    color = scheme.primary,
                    radius = 3.5.dp.toPx(),
                    center = Offset(x, y),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }

            if (idx % labelStep == 0 || idx == points.lastIndex || isActive) {
                val xLabel = compactTermShortLabel(pt.term)
                val xLayout = textMeasurer.measure(xLabel, style = if (isActive) selectedLabelStyle else labelStyle)
                val lx = (x - xLayout.size.width / 2f).coerceIn(2f, size.width - xLayout.size.width - 2f)
                val ly = size.height - xLayout.size.height
                drawText(xLayout, topLeft = Offset(lx, ly))
            }
        }
    }
}

@Composable
internal fun GradesSimulatorCard(
    enabled: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    scale: GpaScale,
    currentGpaCredits: Double,
    currentWeightedGpa: Double?,
    targetGpaText: String,
    onTargetGpaChange: (String) -> Unit,
    plannedCreditsText: String,
    onPlannedCreditsChange: (String) -> Unit,
    hasModifications: Boolean,
    hasPausedDrafts: Boolean = false,
    onAddPlannedCourse: () -> Unit,
    onResetSimulation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val targetResult =
        remember(currentGpaCredits, currentWeightedGpa, targetGpaText, plannedCreditsText, scale) {
            val targetVal = targetGpaText.trim().toDoubleOrNull()
            val plannedVal = plannedCreditsText.trim().toDoubleOrNull()
            if (targetVal == null || plannedVal == null) {
                null
            } else {
                JxfwParse.solveTargetGpa(
                    currentGpaCredits = currentGpaCredits,
                    currentWeightedGpa = currentWeightedGpa,
                    targetGpa = targetVal,
                    plannedCredits = plannedVal,
                    scale = scale,
                )
            }
        }

    MintCard(modifier = modifier) {
        // ui-lint-ok: expandable simulator card combines toggle header with inline body
        SwitchRow(
            title = stringResource(R.string.grades_sim_title),
            subtitle =
                when {
                    enabled -> stringResource(R.string.grades_sim_hint)
                    hasPausedDrafts -> stringResource(R.string.grades_sim_paused_draft_hint)
                    else -> null
                },
            checked = enabled,
            icon = Icons.Rounded.Tune,
            tonalIcon = false,
            onChange = onToggleEnabled,
        )

        AnimatedVisibility(
            visible = enabled,
            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TonalField(
                        label = stringResource(R.string.grades_sim_target_gpa_label),
                        value = targetGpaText,
                        onChange = onTargetGpaChange,
                        number = true,
                        placeholder = formatGpaForScale(scale.maxValue * 0.8, scale),
                        modifier = Modifier.weight(1f),
                    )
                    TonalField(
                        label = stringResource(R.string.grades_sim_planned_credits_label),
                        value = plannedCreditsText,
                        onChange = onPlannedCreditsChange,
                        number = true,
                        placeholder = "12",
                        imeAction = ImeAction.Done,
                        modifier = Modifier.weight(1f),
                    )
                }

                val cachedTargetResultState = remember { mutableStateOf(targetResult) }
                val cachedPlannedNumState = remember { mutableStateOf(plannedCreditsText.trim().toDoubleOrNull() ?: 0.0) }
                SideEffect {
                    if (targetResult != null) {
                        cachedTargetResultState.value = targetResult
                        cachedPlannedNumState.value = plannedCreditsText.trim().toDoubleOrNull() ?: 0.0
                    }
                }
                val shownTargetResult = targetResult ?: cachedTargetResultState.value
                val shownPlannedNum =
                    if (targetResult != null) {
                        plannedCreditsText.trim().toDoubleOrNull() ?: 0.0
                    } else {
                        cachedPlannedNumState.value
                    }
                val targetColor =
                    when (shownTargetResult?.status) {
                        JxfwTargetGpaResult.Status.IMPOSSIBLE,
                        JxfwTargetGpaResult.Status.INVALID_INPUT,
                        -> MintTheme.colors.removed

                        else -> scheme.primary
                    }
                val statusColor by animateColorAsState(
                    targetValue = targetColor,
                    animationSpec = MintTheme.effects(),
                    label = "target-gpa-status-color",
                )
                AnimatedVisibility(
                    visible = targetResult != null,
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                ) {
                    if (shownTargetResult != null) {
                        val statusText =
                            when (shownTargetResult.status) {
                                JxfwTargetGpaResult.Status.ALREADY_MET -> {
                                    stringResource(R.string.grades_sim_target_already_met)
                                }

                                JxfwTargetGpaResult.Status.ACHIEVABLE -> {
                                    stringResource(
                                        R.string.grades_sim_target_need,
                                        formatGpaForScale(shownTargetResult.requiredGpa ?: 0.0, scale),
                                        formatCompactNum(shownPlannedNum),
                                    )
                                }

                                JxfwTargetGpaResult.Status.IMPOSSIBLE -> {
                                    stringResource(
                                        R.string.grades_sim_target_impossible,
                                        formatGpaForScale(shownTargetResult.requiredGpa ?: 0.0, scale),
                                        formatGpaForScale(shownTargetResult.maxScaleGpa, scale),
                                    )
                                }

                                JxfwTargetGpaResult.Status.INVALID_INPUT -> {
                                    stringResource(
                                        R.string.grades_sim_target_invalid,
                                        formatGpaForScale(shownTargetResult.maxScaleGpa, scale),
                                    )
                                }
                            }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Medium,
                            color = statusColor,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onAddPlannedCourse,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.grades_sim_add_planned), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        enabled = hasModifications || targetGpaText.isNotBlank() || plannedCreditsText.isNotBlank(),
                        onClick = onResetSimulation,
                        colors =
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                        modifier = Modifier.widthIn(min = 88.dp).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.grades_sim_reset), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
internal fun HypotheticalCourseSheet(
    editing: JxfwHypotheticalGrade?,
    scale: GpaScale,
    onSave: (name: String, credit: Double, score: String) -> Unit,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val initialName = remember(editing) { editing?.name.orEmpty() }
    val initialCreditText = remember(editing) { editing?.credit?.let(::formatCompactNum).orEmpty() }
    val initialScoreText = remember(editing) { editing?.score.orEmpty() }
    var name by remember(editing) { mutableStateOf(initialName) }
    var creditText by remember(editing) { mutableStateOf(initialCreditText) }
    var scoreText by remember(editing) { mutableStateOf(initialScoreText) }
    var showDiscardConfirm by remember(editing) { mutableStateOf(false) }

    val isDirty =
        isHypotheticalCourseDraftDirty(
            name = name,
            creditText = creditText,
            scoreText = scoreText,
            initialName = initialName,
            initialCreditText = initialCreditText,
            initialScoreText = initialScoreText,
        )

    fun requestDismiss() {
        if (isDirty) {
            showDiscardConfirm = true
        } else {
            onDismiss()
        }
    }

    val parsedCredit = creditText.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    val parsedGpa = remember(scoreText, scale) { JxfwParse.deriveGpaFromScore(scoreText, scale) }
    val canSave = name.trim().isNotEmpty() && parsedCredit != null && parsedGpa != null

    MintBottomSheet(
        onDismissRequest = onDismiss,
        needsConfirmOnDismiss = isDirty,
        onDismissConfirmRequest = { showDiscardConfirm = true },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text =
                    stringResource(
                        if (editing == null) {
                            R.string.grades_sim_planned_sheet_add_title
                        } else {
                            R.string.grades_sim_planned_sheet_edit_title
                        },
                    ),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            TonalField(
                label = stringResource(R.string.grades_sim_planned_course_name),
                value = name,
                onChange = { name = it },
                placeholder = stringResource(R.string.grades_sim_planned_course_name_hint),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TonalField(
                    label = stringResource(R.string.grades_sim_planned_course_credit),
                    value = creditText,
                    onChange = { creditText = it },
                    number = true,
                    placeholder = "3.0",
                    modifier = Modifier.weight(1f),
                )
                TonalField(
                    label = stringResource(R.string.grades_sim_planned_course_score),
                    value = scoreText,
                    onChange = { scoreText = it },
                    placeholder = stringResource(R.string.grades_sim_planned_course_score_hint),
                    imeAction = ImeAction.Done,
                    isError = scoreText.isNotBlank() && parsedGpa == null,
                    supporting =
                        if (parsedGpa != null) {
                            if (scale == GpaScale.PERCENTAGE_100) {
                                stringResource(R.string.grades_scale_100_value, formatGpaForScale(parsedGpa, scale))
                            } else {
                                stringResource(R.string.grades_gpa_value, formatGpaForScale(parsedGpa, scale))
                            }
                        } else if (scoreText.isNotBlank()) {
                            stringResource(R.string.grades_sim_override_invalid)
                        } else {
                            null
                        },
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (onDelete != null) {
                    FilledTonalButton(
                        onClick = onDelete,
                        colors =
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.grades_sim_planned_delete), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    FilledTonalButton(
                        onClick = ::requestDismiss,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Button(
                    enabled = canSave,
                    onClick = {
                        val c = parsedCredit ?: return@Button
                        onSave(name.trim(), c, scoreText.trim())
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(
                            if (editing == null) R.string.grades_sim_planned_save else R.string.grades_sim_planned_update,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (showDiscardConfirm) {
        DiscardChangesDialog(
            onConfirm = onDismiss,
            onDismiss = { showDiscardConfirm = false },
        )
    }
}
