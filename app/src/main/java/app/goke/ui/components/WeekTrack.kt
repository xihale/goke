package app.goke.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.core.time.SemesterCalendar
import app.goke.core.time.WeekSets
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure math helpers for [WeekRangeTrack] and [WeekScrubberBar].
 * Kept internal and stateless for deterministic JVM unit testing.
 */
internal object WeekTrackMath {
    /** Converts a set of week numbers into sorted contiguous ranges (`first == last` = point, `first < last` = line). */
    fun weeksToSegments(weeks: Set<Int>): List<IntRange> {
        if (weeks.isEmpty()) return emptyList()
        val sorted = weeks.sorted()
        val result = mutableListOf<IntRange>()
        var start = sorted[0]
        var end = start
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            if (cur == end + 1) {
                end = cur
            } else {
                result += start..end
                start = cur
                end = cur
            }
        }
        result += start..end
        return result
    }

    /** Toggles a single week point on or off. */
    fun toggleWeekPoint(
        weeks: Set<Int>,
        week: Int,
    ): Set<Int> = if (week in weeks) weeks - week else weeks + week

    /** Applies a horizontal drag range from [startWeek] to [endWeek], either adding or removing weeks. */
    fun applyDragRange(
        baseWeeks: Set<Int>,
        startWeek: Int,
        endWeek: Int,
        adding: Boolean,
    ): Set<Int> {
        val lo = minOf(startWeek, endWeek)
        val hi = maxOf(startWeek, endWeek)
        val range = lo..hi
        return if (adding) baseWeeks + range else baseWeeks - range
    }

    /**
     * Moves either the start or end endpoint of [segment] to [targetWeek].
     * Allows shrinking down to 1 week (clamped at the opposite endpoint) or extending/merging with neighbors.
     */
    fun adjustSegmentEndpoint(
        weeks: Set<Int>,
        segment: IntRange,
        draggingStart: Boolean,
        targetWeek: Int,
    ): Set<Int> {
        if (segment.isEmpty()) return weeks
        val without = weeks - segment
        val adjusted =
            if (draggingStart) {
                val newStart = targetWeek.coerceAtMost(segment.last)
                newStart..segment.last
            } else {
                val newEnd = targetWeek.coerceAtLeast(segment.first)
                segment.first..newEnd
            }
        return without + adjusted
    }

    /**
     * Returns all weeks `w in anchorWeek..totalWeeks` where `cal.dateOf(w, anchorDate.dayOfWeek.value)`
     * falls in the same [YearMonth] as [anchorDate], always including `anchorWeek`.
     */
    fun weeksUntilMonthEnd(
        cal: SemesterCalendar,
        anchorDate: LocalDate,
        totalWeeks: Int,
    ): Set<Int> {
        if (totalWeeks <= 0) return emptySet()
        val anchorWeek = cal.weekOf(anchorDate).coerceIn(1, totalWeeks)
        val targetMonth = YearMonth.from(anchorDate)
        val dow = anchorDate.dayOfWeek.value
        val result = linkedSetOf(anchorWeek)
        for (w in anchorWeek..totalWeeks) {
            if (YearMonth.from(cal.dateOf(w, dow)) == targetMonth) {
                result += w
            }
        }
        return result
    }

    internal fun weekToX(
        week: Int,
        trackStartX: Float,
        trackEndX: Float,
        minWeek: Int,
        maxWeek: Int,
    ): Float {
        if (minWeek >= maxWeek) return (trackStartX + trackEndX) * 0.5f
        val fraction = (week - minWeek).toFloat() / (maxWeek - minWeek).toFloat()
        return trackStartX + fraction * (trackEndX - trackStartX)
    }

    internal fun xToWeek(
        x: Float,
        trackStartX: Float,
        trackEndX: Float,
        minWeek: Int,
        maxWeek: Int,
    ): Int {
        if (minWeek >= maxWeek || trackEndX <= trackStartX) return minWeek
        val fraction = ((x - trackStartX) / (trackEndX - trackStartX)).coerceIn(0f, 1f)
        return minWeek + (fraction * (maxWeek - minWeek)).roundToInt()
    }

    /**
     * Hit-tests the left/right endpoint handles of multi-week segments within [hitRadiusPx].
     * Returns `(segment, draggingStart)` for the closest matching handle, or null if none match.
     */
    internal fun hitTestEndpoint(
        x: Float,
        segments: List<IntRange>,
        trackStartX: Float,
        trackEndX: Float,
        minWeek: Int,
        maxWeek: Int,
        hitRadiusPx: Float,
    ): Pair<IntRange, Boolean>? {
        var best: Pair<IntRange, Boolean>? = null
        var bestDist = hitRadiusPx
        for (seg in segments) {
            if (seg.first >= seg.last) continue
            if (seg.first in minWeek..maxWeek) {
                val startX = weekToX(seg.first, trackStartX, trackEndX, minWeek, maxWeek)
                val dist = abs(x - startX)
                if (dist <= bestDist) {
                    bestDist = dist
                    best = seg to true
                }
            }
            if (seg.last in minWeek..maxWeek) {
                val endX = weekToX(seg.last, trackStartX, trackEndX, minWeek, maxWeek)
                val dist = abs(x - endX)
                if (dist <= bestDist) {
                    bestDist = dist
                    best = seg to false
                }
            }
        }
        return best
    }
}

/**
 * Minimalist interactive week-range track:
 * - Tap an empty tick to add a point, tap an existing point/week to toggle it.
 * - Drag horizontally from empty space to draw a new week segment.
 * - Drag a multi-week segment's start or end handle to resize or merge it.
 * - Haptics fire only when dragging snaps across a week tick; plain taps never vibrate.
 */
@Composable
fun WeekRangeTrack(
    selectedWeeks: Set<Int>,
    totalWeeks: Int,
    anchorWeek: Int,
    onChange: (Set<Int>) -> Unit,
    modifier: Modifier = Modifier,
    expandPastLabel: String = "",
    collapsePastLabel: String = "",
    summaryPrefix: String = "",
    emptyLabel: String = "",
    startBoundLabel: String = "",
    endBoundLabel: String = "",
) {
    val safeTotal = totalWeeks.coerceAtLeast(1)
    val safeAnchor = anchorWeek.coerceIn(1, safeTotal)
    val hasPastSelection = selectedWeeks.any { it < safeAnchor }
    var pastExpanded by remember(safeAnchor) { mutableStateOf(hasPastSelection) }
    LaunchedEffect(hasPastSelection) {
        if (hasPastSelection) pastExpanded = true
    }

    val visibleStart = if (pastExpanded) 1 else safeAnchor
    val visibleEnd = safeTotal

    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val insetPx = with(density) { 14.dp.toPx() }
    val handleHitRadiusPx = with(density) { 22.dp.toPx() }

    val currentSelected by rememberUpdatedState(selectedWeeks)
    val currentVisibleStart by rememberUpdatedState(visibleStart)
    val currentVisibleEnd by rememberUpdatedState(visibleEnd)
    val currentOnChange by rememberUpdatedState(onChange)
    val currentHaptic by rememberUpdatedState(haptic)

    var activeEndpoint by remember { mutableStateOf<Pair<IntRange, Boolean>?>(null) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (safeAnchor > 1) {
            val toggleLabel = if (pastExpanded) collapsePastLabel else expandPastLabel
            if (toggleLabel.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Text(
                        text = toggleLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.primary,
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .mintClickable(pressedScale = 0.96f, role = Role.Button) {
                                    pastExpanded = !pastExpanded
                                }.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
        }

        val segments = remember(selectedWeeks) { WeekTrackMath.weeksToSegments(selectedWeeks) }

        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downX = down.position.x
                            val trackStartX = insetPx
                            val trackEndX = (size.width - insetPx).coerceAtLeast(insetPx)
                            val minW = currentVisibleStart
                            val maxW = currentVisibleEnd
                            val baseWeeks = currentSelected
                            val startWeek = WeekTrackMath.xToWeek(downX, trackStartX, trackEndX, minW, maxW)

                            var isDragging = false
                            var dragEndpoint: Pair<IntRange, Boolean>? = null
                            var dragAdding = true
                            var lastDragWeek = startWeek
                            var cancelled = false

                            val touchSlop = viewConfiguration.touchSlop
                            var totalDx = 0f
                            var totalDy = 0f

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                if (change.isConsumed) {
                                    cancelled = true
                                    break
                                }
                                val delta = change.position - change.previousPosition
                                if (!isDragging) {
                                    totalDx += delta.x
                                    totalDy += delta.y
                                    if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx)) {
                                        cancelled = true
                                        break
                                    }
                                    if (abs(totalDx) > touchSlop) {
                                        isDragging = true
                                        change.consume()
                                        val segs = WeekTrackMath.weeksToSegments(baseWeeks)
                                        dragEndpoint =
                                            WeekTrackMath.hitTestEndpoint(
                                                x = downX,
                                                segments = segs,
                                                trackStartX = trackStartX,
                                                trackEndX = trackEndX,
                                                minWeek = minW,
                                                maxWeek = maxW,
                                                hitRadiusPx = handleHitRadiusPx,
                                            )
                                        dragAdding =
                                            if (dragEndpoint != null) {
                                                true
                                            } else {
                                                val containing = segs.firstOrNull { startWeek in it }
                                                containing == null || containing.first == containing.last
                                            }
                                        activeEndpoint = dragEndpoint
                                        val curWeek =
                                            WeekTrackMath.xToWeek(change.position.x, trackStartX, trackEndX, minW, maxW)
                                        if (curWeek != lastDragWeek) {
                                            lastDragWeek = curWeek
                                            currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        val updated =
                                            dragEndpoint?.let { (seg, draggingStart) ->
                                                WeekTrackMath.adjustSegmentEndpoint(baseWeeks, seg, draggingStart, curWeek)
                                            } ?: WeekTrackMath.applyDragRange(baseWeeks, startWeek, curWeek, dragAdding)
                                        currentOnChange(updated)
                                    }
                                } else {
                                    change.consume()
                                    val curWeek =
                                        WeekTrackMath.xToWeek(change.position.x, trackStartX, trackEndX, minW, maxW)
                                    if (curWeek != lastDragWeek) {
                                        lastDragWeek = curWeek
                                        currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val updated =
                                            dragEndpoint?.let { (seg, draggingStart) ->
                                                WeekTrackMath.adjustSegmentEndpoint(baseWeeks, seg, draggingStart, curWeek)
                                            } ?: WeekTrackMath.applyDragRange(baseWeeks, startWeek, curWeek, dragAdding)
                                        currentOnChange(updated)
                                    }
                                }
                            }
                            activeEndpoint = null
                            if (!isDragging && !cancelled) {
                                currentOnChange(WeekTrackMath.toggleWeekPoint(baseWeeks, startWeek))
                            }
                        }
                    },
        ) {
            val cy = size.height * 0.5f
            val trackStartX = insetPx
            val trackEndX = (size.width - insetPx).coerceAtLeast(insetPx)
            val baseTrackStroke = 4.dp.toPx()
            val segmentStroke = 10.dp.toPx()
            val tickRadius = 2.dp.toPx()
            val pointRadius = 7.dp.toPx()
            val handleOuterRadius = 8.dp.toPx()
            val handleActiveRadius = 10.dp.toPx()
            val handleInnerRadius = 3.dp.toPx()

            // Base thin track
            drawLine(
                color = scheme.surfaceContainerHighest,
                start = Offset(trackStartX, cy),
                end = Offset(trackEndX, cy),
                strokeWidth = baseTrackStroke,
                cap = StrokeCap.Round,
            )

            // Subtle tick dots for each visible week
            val tickColor = scheme.onSurfaceVariant.copy(alpha = 0.30f)
            val anchorTickColor = scheme.primary.copy(alpha = 0.45f)
            for (w in visibleStart..visibleEnd) {
                val x = WeekTrackMath.weekToX(w, trackStartX, trackEndX, visibleStart, visibleEnd)
                val isAnchorMarker = visibleStart < safeAnchor && w == safeAnchor
                drawCircle(
                    color = if (isAnchorMarker) anchorTickColor else tickColor,
                    radius = if (isAnchorMarker) tickRadius * 1.5f else tickRadius,
                    center = Offset(x, cy),
                )
            }

            // Selected segments (points & multi-week bars)
            for (seg in segments) {
                if (seg.last < visibleStart || seg.first > visibleEnd) continue
                val visFirst = seg.first.coerceAtLeast(visibleStart)
                val visLast = seg.last.coerceAtMost(visibleEnd)
                val xStart = WeekTrackMath.weekToX(visFirst, trackStartX, trackEndX, visibleStart, visibleEnd)
                val xEnd = WeekTrackMath.weekToX(visLast, trackStartX, trackEndX, visibleStart, visibleEnd)

                if (visFirst == visLast) {
                    drawCircle(
                        color = scheme.primary.copy(alpha = 0.18f),
                        radius = pointRadius + 4.dp.toPx(),
                        center = Offset(xStart, cy),
                    )
                    drawCircle(
                        color = scheme.primary,
                        radius = pointRadius,
                        center = Offset(xStart, cy),
                    )
                } else {
                    drawLine(
                        color = scheme.primary,
                        start = Offset(xStart, cy),
                        end = Offset(xEnd, cy),
                        strokeWidth = segmentStroke,
                        cap = StrokeCap.Round,
                    )
                    if (seg.first >= visibleStart) {
                        val active = activeEndpoint?.let { it.first == seg && it.second } == true
                        drawCircle(
                            color = scheme.primary,
                            radius = if (active) handleActiveRadius else handleOuterRadius,
                            center = Offset(xStart, cy),
                        )
                        drawCircle(
                            color = scheme.onPrimary,
                            radius = handleInnerRadius,
                            center = Offset(xStart, cy),
                        )
                    }
                    if (seg.last <= visibleEnd) {
                        val active = activeEndpoint?.let { it.first == seg && !it.second } == true
                        drawCircle(
                            color = scheme.primary,
                            radius = if (active) handleActiveRadius else handleOuterRadius,
                            center = Offset(xEnd, cy),
                        )
                        drawCircle(
                            color = scheme.onPrimary,
                            radius = handleInnerRadius,
                            center = Offset(xEnd, cy),
                        )
                    }
                }
            }
        }

        // Left / right bound labels
        val resolvedStartBound =
            when {
                startBoundLabel.isEmpty() -> "$visibleStart"
                visibleStart == safeAnchor -> startBoundLabel
                else -> startBoundLabel.replace(safeAnchor.toString(), visibleStart.toString())
            }
        val resolvedEndBound = endBoundLabel.ifEmpty { "$visibleEnd" }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = resolvedStartBound,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant,
            )
            Text(
                text = resolvedEndBound,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant,
            )
        }

        // Plain tabular-numerals summary line
        val summaryText =
            if (selectedWeeks.isEmpty()) {
                emptyLabel
            } else {
                val formatted = WeekSets.format(selectedWeeks)
                "$summaryPrefix$formatted · ${selectedWeeks.size}"
            }
        if (summaryText.isNotEmpty()) {
            Text(
                text = summaryText,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = if (selectedWeeks.isEmpty()) scheme.onSurfaceVariant else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * Sleek single-week horizontal scrubber replacing bulky multi-row week button grids.
 * Tap or drag along the track to pick `1..totalWeeks`; haptics fire only on drag tick snaps.
 */
@Composable
fun WeekScrubberBar(
    selectedWeek: Int,
    currentWeek: Int,
    totalWeeks: Int,
    subtitle: String,
    weekTitle: (Int) -> String,
    currentWeekBadge: String,
    jumpToCurrentLabel: String,
    onSelect: (Int) -> Unit,
    onJumpCurrent: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val safeTotal = totalWeeks.coerceAtLeast(1)
    val clampedSelected = selectedWeek.coerceIn(1, safeTotal)
    val clampedCurrent = currentWeek.coerceIn(1, safeTotal)

    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val insetPx = with(density) { 14.dp.toPx() }

    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentSafeTotal by rememberUpdatedState(safeTotal)
    val currentHaptic by rememberUpdatedState(haptic)

    var dragging by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = weekTitle(clampedSelected),
                        style =
                            MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (clampedSelected == clampedCurrent && currentWeekBadge.isNotEmpty()) {
                        Box(
                            modifier =
                                Modifier
                                    .clip(CircleShape)
                                    .background(scheme.primaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = currentWeekBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (clampedSelected != clampedCurrent && jumpToCurrentLabel.isNotEmpty()) {
                Text(
                    text = jumpToCurrentLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.primary,
                    modifier =
                        Modifier
                            .clip(CircleShape)
                            .mintClickable(pressedScale = 0.96f, role = Role.Button) {
                                onJumpCurrent?.invoke() ?: onSelect(clampedCurrent)
                            }.padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }

        Canvas(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val trackStartX = insetPx
                            val trackEndX = (size.width - insetPx).coerceAtLeast(insetPx)
                            val maxW = currentSafeTotal
                            val startWeek = WeekTrackMath.xToWeek(down.position.x, trackStartX, trackEndX, 1, maxW)

                            var isDragging = false
                            var lastDragWeek = startWeek
                            var cancelled = false

                            val touchSlop = viewConfiguration.touchSlop
                            var totalDx = 0f
                            var totalDy = 0f

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                if (change.isConsumed) {
                                    cancelled = true
                                    break
                                }
                                val delta = change.position - change.previousPosition
                                if (!isDragging) {
                                    totalDx += delta.x
                                    totalDy += delta.y
                                    if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx)) {
                                        cancelled = true
                                        break
                                    }
                                    if (abs(totalDx) > touchSlop) {
                                        isDragging = true
                                        dragging = true
                                        change.consume()
                                        val curWeek =
                                            WeekTrackMath.xToWeek(change.position.x, trackStartX, trackEndX, 1, maxW)
                                        if (curWeek != lastDragWeek) {
                                            lastDragWeek = curWeek
                                            currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        currentOnSelect(curWeek)
                                    }
                                } else {
                                    change.consume()
                                    val curWeek =
                                        WeekTrackMath.xToWeek(change.position.x, trackStartX, trackEndX, 1, maxW)
                                    if (curWeek != lastDragWeek) {
                                        lastDragWeek = curWeek
                                        currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        currentOnSelect(curWeek)
                                    }
                                }
                            }
                            dragging = false
                            if (!isDragging && !cancelled) {
                                currentOnSelect(startWeek)
                            }
                        }
                    },
        ) {
            val cy = size.height * 0.5f
            val trackStartX = insetPx
            val trackEndX = (size.width - insetPx).coerceAtLeast(insetPx)
            val baseTrackStroke = 4.dp.toPx()
            val tickRadius = 2.dp.toPx()
            val currentDotRadius = 4.dp.toPx()
            val thumbRadius = if (dragging) 10.dp.toPx() else 8.dp.toPx()
            val thumbInnerRadius = 3.dp.toPx()

            // Base thin track
            drawLine(
                color = scheme.surfaceContainerHighest,
                start = Offset(trackStartX, cy),
                end = Offset(trackEndX, cy),
                strokeWidth = baseTrackStroke,
                cap = StrokeCap.Round,
            )

            // Subtle tick dots for each week
            val tickColor = scheme.onSurfaceVariant.copy(alpha = 0.28f)
            for (w in 1..safeTotal) {
                val x = WeekTrackMath.weekToX(w, trackStartX, trackEndX, 1, safeTotal)
                drawCircle(
                    color = tickColor,
                    radius = tickRadius,
                    center = Offset(x, cy),
                )
            }

            // Subtle marker for actual currentWeek
            val currentX = WeekTrackMath.weekToX(clampedCurrent, trackStartX, trackEndX, 1, safeTotal)
            if (clampedCurrent != clampedSelected) {
                drawCircle(
                    color = scheme.primary.copy(alpha = 0.45f),
                    radius = currentDotRadius,
                    center = Offset(currentX, cy),
                )
            }

            // Selected week thumb
            val selectedX = WeekTrackMath.weekToX(clampedSelected, trackStartX, trackEndX, 1, safeTotal)
            drawCircle(
                color = scheme.primary.copy(alpha = if (dragging) 0.22f else 0.14f),
                radius = thumbRadius + 5.dp.toPx(),
                center = Offset(selectedX, cy),
            )
            drawCircle(
                color = scheme.primary,
                radius = thumbRadius,
                center = Offset(selectedX, cy),
            )
            drawCircle(
                color = scheme.onPrimary,
                radius = thumbInnerRadius,
                center = Offset(selectedX, cy),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "1",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant,
            )
            Text(
                text = "$safeTotal",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Borderless 48dp checkable option row (Linear / Things 3 inspired).
 * Displays a trailing [Icons.Rounded.Check] in primary color only when [selected] is true.
 */
@Composable
fun FlatOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .mintClickable(
                    enabled = enabled,
                    pressedScale = 0.98f,
                    role = Role.RadioButton,
                    selected = selected,
                    onClick = onClick,
                ).padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) scheme.primary else scheme.onSurface,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
