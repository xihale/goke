package app.goke.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.goke.core.time.SemesterCalendar
import app.goke.core.time.WeekSets
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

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

    internal fun weekToXFloat(
        week: Float,
        trackStartX: Float,
        trackEndX: Float,
        minWeek: Float,
        maxWeek: Float,
    ): Float {
        if (minWeek >= maxWeek) return (trackStartX + trackEndX) * 0.5f
        val fraction = (week - minWeek) / (maxWeek - minWeek)
        return trackStartX + fraction * (trackEndX - trackStartX)
    }

    internal fun xToWeekFloat(
        x: Float,
        trackStartX: Float,
        trackEndX: Float,
        minWeek: Int,
        maxWeek: Int,
    ): Float {
        if (minWeek >= maxWeek || trackEndX <= trackStartX) return minWeek.toFloat()
        val fraction = ((x - trackStartX) / (trackEndX - trackStartX)).coerceIn(0f, 1f)
        return minWeek + fraction * (maxWeek - minWeek)
    }

    /**
     * Smooth C-infinity magnetic pull toward integer week ticks.
     * Slope at integer ticks is `1 - strength` (subtle cling); slope at half-week midpoints is
     * `1 + strength` (crisp release over the crest). Strictly monotonic for `0 <= strength < 1`.
     */
    internal fun applyMagneticDetent(
        rawWeek: Float,
        minWeek: Int,
        maxWeek: Int,
        strength: Float = 0.28f,
    ): Float {
        if (minWeek >= maxWeek) return minWeek.toFloat()
        val clamped = rawWeek.coerceIn(minWeek.toFloat(), maxWeek.toFloat())
        val nearest = clamped.roundToInt().coerceIn(minWeek, maxWeek)
        val delta = clamped - nearest
        return nearest + delta - strength * (sin(2.0 * PI * delta) / (2.0 * PI)).toFloat()
    }

    /**
     * Signed rubber-band overshoot offset outside `[minX, maxX]`, asymptotically bounded by
     * `maxOvershootPx`. Returns `0f` inside `[minX, maxX]`.
     */
    internal fun rubberBandOffset(
        x: Float,
        minX: Float,
        maxX: Float,
        maxOvershootPx: Float,
    ): Float {
        if (maxOvershootPx <= 0f) return 0f
        val lo = minOf(minX, maxX)
        val hi = maxOf(minX, maxX)
        return when {
            x < lo -> {
                val over = lo - x
                -maxOvershootPx * (1f - exp(-over / (maxOvershootPx * 3f)))
            }

            x > hi -> {
                val over = x - hi
                maxOvershootPx * (1f - exp(-over / (maxOvershootPx * 3f)))
            }

            else -> {
                0f
            }
        }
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
    val reduce = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val insetPx = with(density) { 14.dp.toPx() }
    val handleHitRadiusPx = with(density) { 22.dp.toPx() }

    val popSpec = MintTheme.expressivePop<Float>()
    val tuckSpec = MintTheme.tuckExit<Float>()
    val fastEffectsFloat = MintTheme.fastEffects<Float>()
    val fastEffectsIntOffset = MintTheme.fastEffects<IntOffset>()

    val currentSelected by rememberUpdatedState(selectedWeeks)
    val currentVisibleStart by rememberUpdatedState(visibleStart)
    val currentVisibleEnd by rememberUpdatedState(visibleEnd)
    val currentOnChange by rememberUpdatedState(onChange)
    val currentHaptic by rememberUpdatedState(haptic)
    val currentReduce by rememberUpdatedState(reduce)
    val currentPopSpec by rememberUpdatedState(popSpec)
    val currentTuckSpec by rememberUpdatedState(tuckSpec)

    val animatedMinWeek = remember { Animatable(visibleStart.toFloat()) }
    LaunchedEffect(visibleStart, reduce) {
        if (reduce) {
            animatedMinWeek.snapTo(visibleStart.toFloat())
        } else {
            animatedMinWeek.animateTo(
                visibleStart.toFloat(),
                spring(dampingRatio = 0.88f, stiffness = 580f),
            )
        }
    }

    val handleGrabProgress = remember { Animatable(0f) }
    val dragBubbleProgress = remember { Animatable(0f) }
    val activeDragWeekAnim = remember { Animatable(safeAnchor.toFloat()) }

    var lastGrabbedHandle by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    var isDraggingTrack by remember { mutableStateOf(false) }
    var activeDragIsEndpoint by remember { mutableStateOf(false) }
    var activeDragIsStart by remember { mutableStateOf(false) }
    var activeHoveredWeek by remember { mutableIntStateOf(safeAnchor) }
    var showDragBubble by remember { mutableStateOf(false) }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var bubbleWidthPx by remember { mutableFloatStateOf(0f) }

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
                    AnimatedContent(
                        targetState = toggleLabel,
                        transitionSpec = {
                            if (reduce) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                fadeIn(fastEffectsFloat) togetherWith fadeOut(fastEffectsFloat)
                            }
                        },
                        label = "week-range-toggle",
                    ) { label ->
                        Text(
                            text = label,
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
        }

        val segments = remember(selectedWeeks) { WeekTrackMath.weeksToSegments(selectedWeeks) }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { trackWidthPx = it.width.toFloat() },
        ) {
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
                                val horizontalSlop = touchSlop * 0.5f
                                var totalDx = 0f
                                var totalDy = 0f

                                try {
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
                                            if (abs(totalDx) > horizontalSlop && abs(totalDx) >= abs(totalDy)) {
                                                isDragging = true
                                                isDraggingTrack = true
                                                showDragBubble = true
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
                                                val rawWeek =
                                                    WeekTrackMath.xToWeekFloat(
                                                        change.position.x,
                                                        trackStartX,
                                                        trackEndX,
                                                        minW,
                                                        maxW,
                                                    )
                                                val detented =
                                                    WeekTrackMath.applyMagneticDetent(
                                                        rawWeek,
                                                        minW,
                                                        maxW,
                                                        strength = 0.35f,
                                                    )
                                                val curWeek = rawWeek.roundToInt().coerceIn(minW, maxW)
                                                activeHoveredWeek = curWeek
                                                activeDragIsEndpoint = dragEndpoint != null
                                                activeDragIsStart = dragEndpoint?.second == true
                                                if (dragEndpoint != null) {
                                                    lastGrabbedHandle = curWeek to dragEndpoint.second
                                                    scope.launch {
                                                        if (currentReduce) {
                                                            handleGrabProgress.snapTo(1f)
                                                        } else {
                                                            handleGrabProgress.animateTo(1f, currentPopSpec)
                                                        }
                                                    }
                                                }
                                                scope.launch {
                                                    activeDragWeekAnim.snapTo(detented)
                                                }
                                                scope.launch {
                                                    if (currentReduce) {
                                                        dragBubbleProgress.snapTo(1f)
                                                    } else {
                                                        dragBubbleProgress.animateTo(1f, currentPopSpec)
                                                    }
                                                }
                                                if (curWeek != lastDragWeek) {
                                                    lastDragWeek = curWeek
                                                    currentHaptic.performHapticFeedback(
                                                        HapticFeedbackType.TextHandleMove,
                                                    )
                                                }
                                                val updated =
                                                    dragEndpoint?.let { (seg, draggingStart) ->
                                                        WeekTrackMath.adjustSegmentEndpoint(
                                                            baseWeeks,
                                                            seg,
                                                            draggingStart,
                                                            curWeek,
                                                        )
                                                    } ?: WeekTrackMath.applyDragRange(
                                                        baseWeeks,
                                                        startWeek,
                                                        curWeek,
                                                        dragAdding,
                                                    )
                                                currentOnChange(updated)
                                            }
                                        } else {
                                            change.consume()
                                            val rawWeek =
                                                WeekTrackMath.xToWeekFloat(
                                                    change.position.x,
                                                    trackStartX,
                                                    trackEndX,
                                                    minW,
                                                    maxW,
                                                )
                                            val detented =
                                                WeekTrackMath.applyMagneticDetent(
                                                    rawWeek,
                                                    minW,
                                                    maxW,
                                                    strength = 0.35f,
                                                )
                                            scope.launch {
                                                activeDragWeekAnim.snapTo(detented)
                                            }
                                            val curWeek = rawWeek.roundToInt().coerceIn(minW, maxW)
                                            if (curWeek != lastDragWeek) {
                                                lastDragWeek = curWeek
                                                activeHoveredWeek = curWeek
                                                if (dragEndpoint != null) {
                                                    lastGrabbedHandle = curWeek to dragEndpoint.second
                                                }
                                                currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                val updated =
                                                    dragEndpoint?.let { (seg, draggingStart) ->
                                                        WeekTrackMath.adjustSegmentEndpoint(
                                                            baseWeeks,
                                                            seg,
                                                            draggingStart,
                                                            curWeek,
                                                        )
                                                    } ?: WeekTrackMath.applyDragRange(
                                                        baseWeeks,
                                                        startWeek,
                                                        curWeek,
                                                        dragAdding,
                                                    )
                                                currentOnChange(updated)
                                            }
                                        }
                                    }
                                } finally {
                                    if (isDragging) {
                                        isDraggingTrack = false
                                        val finalWeek = lastDragWeek.coerceIn(minW, maxW)
                                        scope.launch {
                                            if (currentReduce) {
                                                activeDragWeekAnim.snapTo(finalWeek.toFloat())
                                            } else {
                                                activeDragWeekAnim.animateTo(
                                                    finalWeek.toFloat(),
                                                    spring(dampingRatio = 0.82f, stiffness = 720f),
                                                )
                                            }
                                            if (!isDraggingTrack) {
                                                activeDragIsEndpoint = false
                                            }
                                        }
                                        scope.launch {
                                            if (currentReduce) {
                                                handleGrabProgress.snapTo(0f)
                                            } else {
                                                handleGrabProgress.animateTo(0f, currentTuckSpec)
                                            }
                                            if (!isDraggingTrack) {
                                                lastGrabbedHandle = null
                                            }
                                        }
                                        scope.launch {
                                            if (currentReduce) {
                                                dragBubbleProgress.snapTo(0f)
                                            } else {
                                                dragBubbleProgress.animateTo(0f, currentTuckSpec)
                                            }
                                            if (!isDraggingTrack) {
                                                showDragBubble = false
                                            }
                                        }
                                    }
                                }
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
                val curMinW = animatedMinWeek.value
                val maxWf = visibleEnd.toFloat()
                val grabP = handleGrabProgress.value.coerceIn(0f, 1f)
                val dragWeek = activeDragWeekAnim.value

                clipRect(
                    left = trackStartX - 16.dp.toPx(),
                    top = 0f,
                    right = trackEndX + 16.dp.toPx(),
                    bottom = size.height,
                ) {
                    // Base thin track
                    drawLine(
                        color = scheme.surfaceContainerHighest,
                        start = Offset(trackStartX, cy),
                        end = Offset(trackEndX, cy),
                        strokeWidth = baseTrackStroke,
                        cap = StrokeCap.Round,
                    )

                    // Subtle tick dots for each week with left-edge fade during minVisibleWeek glide
                    val tickColor = scheme.onSurfaceVariant.copy(alpha = 0.30f)
                    val anchorTickColor = scheme.primary.copy(alpha = 0.45f)
                    for (w in 1..visibleEnd) {
                        val fadeAlpha = ((w - curMinW) + 0.65f).coerceIn(0f, 1f)
                        if (fadeAlpha <= 0.005f) continue
                        val x = WeekTrackMath.weekToXFloat(w.toFloat(), trackStartX, trackEndX, curMinW, maxWf)
                        val isAnchorMarker = curMinW < safeAnchor.toFloat() - 0.01f && w == safeAnchor
                        val baseColor = if (isAnchorMarker) anchorTickColor else tickColor
                        drawCircle(
                            color = baseColor.copy(alpha = baseColor.alpha * fadeAlpha),
                            radius = if (isAnchorMarker) tickRadius * 1.5f else tickRadius,
                            center = Offset(x, cy),
                        )
                    }

                    // Selected segments (points & multi-week bars)
                    val grabbed = lastGrabbedHandle
                    for (seg in segments) {
                        if (seg.last < curMinW - 1f || seg.first > visibleEnd) continue

                        val startW =
                            if (activeDragIsEndpoint &&
                                activeDragIsStart &&
                                grabbed != null &&
                                grabbed.second &&
                                seg.first == grabbed.first
                            ) {
                                dragWeek.coerceAtMost(seg.last.toFloat())
                            } else {
                                seg.first.toFloat()
                            }
                        val endW =
                            if (activeDragIsEndpoint &&
                                !activeDragIsStart &&
                                grabbed != null &&
                                !grabbed.second &&
                                seg.last == grabbed.first
                            ) {
                                dragWeek.coerceAtLeast(seg.first.toFloat())
                            } else {
                                seg.last.toFloat()
                            }

                        if (endW < curMinW) continue
                        val visStartW = if (startW < curMinW) curMinW else startW
                        val visEndW = endW.coerceAtMost(maxWf)
                        val xStart = WeekTrackMath.weekToXFloat(visStartW, trackStartX, trackEndX, curMinW, maxWf)
                        val xEnd = WeekTrackMath.weekToXFloat(visEndW, trackStartX, trackEndX, curMinW, maxWf)

                        if (seg.first == seg.last) {
                            val pointFade = ((seg.first - curMinW) + 0.65f).coerceIn(0f, 1f)
                            if (pointFade <= 0.005f) continue
                            drawCircle(
                                color = scheme.primary.copy(alpha = 0.18f * pointFade),
                                radius = pointRadius + 4.dp.toPx(),
                                center = Offset(xStart, cy),
                            )
                            drawCircle(
                                color = scheme.primary.copy(alpha = pointFade),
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
                            if (seg.first >= curMinW - 0.5f) {
                                val handleFade = ((seg.first - curMinW) + 0.65f).coerceIn(0f, 1f)
                                val p = if (grabbed != null && grabbed.second && seg.first == grabbed.first) grabP else 0f
                                val outerR = lerp(8.dp.toPx(), 11.dp.toPx(), p)
                                val innerR = lerp(3.dp.toPx(), 3.8.dp.toPx(), p)
                                if (p > 0.005f) {
                                    drawCircle(
                                        color = scheme.primary.copy(alpha = 0.20f * p * handleFade),
                                        radius = lerp(0f, 16.dp.toPx(), p),
                                        center = Offset(xStart, cy),
                                    )
                                }
                                drawCircle(
                                    color = scheme.primary.copy(alpha = handleFade),
                                    radius = outerR,
                                    center = Offset(xStart, cy),
                                )
                                drawCircle(
                                    color = scheme.onPrimary.copy(alpha = handleFade),
                                    radius = innerR,
                                    center = Offset(xStart, cy),
                                )
                            }
                            if (seg.last <= visibleEnd) {
                                val p = if (grabbed != null && !grabbed.second && seg.last == grabbed.first) grabP else 0f
                                val outerR = lerp(8.dp.toPx(), 11.dp.toPx(), p)
                                val innerR = lerp(3.dp.toPx(), 3.8.dp.toPx(), p)
                                if (p > 0.005f) {
                                    drawCircle(
                                        color = scheme.primary.copy(alpha = 0.20f * p),
                                        radius = lerp(0f, 16.dp.toPx(), p),
                                        center = Offset(xEnd, cy),
                                    )
                                }
                                drawCircle(
                                    color = scheme.primary,
                                    radius = outerR,
                                    center = Offset(xEnd, cy),
                                )
                                drawCircle(
                                    color = scheme.onPrimary,
                                    radius = innerR,
                                    center = Offset(xEnd, cy),
                                )
                            }
                        }
                    }
                }
            }

            if (showDragBubble) {
                Box(
                    modifier =
                        Modifier
                            .onSizeChanged { bubbleWidthPx = it.width.toFloat() }
                            .graphicsLayer {
                                val p = dragBubbleProgress.value
                                val trackStartX = insetPx
                                val trackEndX = (trackWidthPx - insetPx).coerceAtLeast(insetPx)
                                val bubbleX =
                                    WeekTrackMath.weekToXFloat(
                                        activeDragWeekAnim.value,
                                        trackStartX,
                                        trackEndX,
                                        animatedMinWeek.value,
                                        visibleEnd.toFloat(),
                                    )
                                val maxTx = (trackWidthPx - bubbleWidthPx).coerceAtLeast(0f)
                                translationX = (bubbleX - bubbleWidthPx * 0.5f).coerceIn(0f, maxTx)
                                transformOrigin = TransformOrigin(0.5f, 1f)
                                val s = 0.72f + 0.28f * p
                                scaleX = s
                                scaleY = s
                                translationY = (1f - p) * 14.dp.toPx() - 26.dp.toPx()
                                alpha = (p * 1.8f).coerceIn(0f, 1f)
                            }.clip(CircleShape)
                            .background(scheme.primary)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "$activeHoveredWeek",
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                        color = scheme.onPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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
            AnimatedContent(
                targetState = resolvedStartBound,
                transitionSpec = {
                    if (reduce) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (slideInHorizontally(fastEffectsIntOffset) { -it / 3 } + fadeIn(fastEffectsFloat))
                            .togetherWith(
                                slideOutHorizontally(fastEffectsIntOffset) { -it / 3 } + fadeOut(fastEffectsFloat),
                            )
                    }
                },
                label = "week-range-start-bound",
            ) { bound ->
                Text(
                    text = bound,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                )
            }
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
        val summaryColor by animateColorAsState(
            targetValue = if (selectedWeeks.isEmpty()) scheme.onSurfaceVariant else scheme.onSurface,
            animationSpec = MintTheme.fastEffects(),
            label = "week-range-summary-color",
        )
        if (summaryText.isNotEmpty()) {
            AnimatedContent(
                targetState = summaryText,
                transitionSpec = {
                    if (reduce) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else if (isDraggingTrack) {
                        fadeIn(fastEffectsFloat) togetherWith fadeOut(fastEffectsFloat)
                    } else {
                        (slideInVertically(fastEffectsIntOffset) { it / 4 } + fadeIn(fastEffectsFloat))
                            .togetherWith(
                                slideOutVertically(fastEffectsIntOffset) { -it / 4 } + fadeOut(fastEffectsFloat),
                            )
                    }
                },
                label = "week-range-summary",
            ) { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = summaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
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
    val reduce = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val insetPx = with(density) { 14.dp.toPx() }
    val maxOvershootPx = with(density) { 10.dp.toPx() }

    val popSpec = MintTheme.expressivePop<Float>()
    val tuckSpec = MintTheme.tuckExit<Float>()
    val pressIntOffset = MintTheme.press<IntOffset>()
    val fastEffectsFloat = MintTheme.fastEffects<Float>()

    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentSafeTotal by rememberUpdatedState(safeTotal)
    val currentHaptic by rememberUpdatedState(haptic)
    val currentReduce by rememberUpdatedState(reduce)
    val currentPopSpec by rememberUpdatedState(popSpec)
    val currentTuckSpec by rememberUpdatedState(tuckSpec)

    val thumbWeekAnim = remember { Animatable(clampedSelected.toFloat()) }
    val edgeOvershootPx = remember { Animatable(0f) }
    val scrubActiveAnim = remember { Animatable(0f) }

    var dragging by remember { mutableStateOf(false) }
    var showBubble by remember { mutableStateOf(false) }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var bubbleWidthPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(clampedSelected, reduce) {
        if (!dragging) {
            if (reduce) {
                thumbWeekAnim.snapTo(clampedSelected.toFloat())
            } else {
                thumbWeekAnim.animateTo(
                    clampedSelected.toFloat(),
                    spring(dampingRatio = 0.82f, stiffness = 720f),
                )
            }
        }
    }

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
                    AnimatedContent(
                        targetState = clampedSelected,
                        transitionSpec = {
                            if (dragging || reduce) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                val dir = if (targetState > initialState) 1 else -1
                                (slideInVertically(pressIntOffset) { dir * (it / 3) } + fadeIn(fastEffectsFloat))
                                    .togetherWith(
                                        slideOutVertically(pressIntOffset) { -dir * (it / 3) } +
                                            fadeOut(fastEffectsFloat),
                                    )
                            }
                        },
                        label = "week-scrubber-title",
                    ) { week ->
                        Text(
                            text = weekTitle(week),
                            style =
                                MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    AnimatedVisibility(
                        visible = clampedSelected == clampedCurrent && currentWeekBadge.isNotEmpty(),
                        enter = fadeIn(MintTheme.fastEffects()) + scaleIn(MintTheme.expressivePop(), initialScale = 0.85f),
                        exit = fadeOut(MintTheme.fastEffects()) + scaleOut(MintTheme.tuckExit(), targetScale = 0.85f),
                    ) {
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

            AnimatedVisibility(
                visible = clampedSelected != clampedCurrent && jumpToCurrentLabel.isNotEmpty(),
                enter = fadeIn(MintTheme.fastEffects()) + expandHorizontally(MintTheme.spec()),
                exit = fadeOut(MintTheme.fastEffects()) + shrinkHorizontally(MintTheme.spec()),
            ) {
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

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { trackWidthPx = it.width.toFloat() },
        ) {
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
                                val horizontalSlop = touchSlop * 0.5f
                                var totalDx = 0f
                                var totalDy = 0f

                                try {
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
                                            if (abs(totalDx) > horizontalSlop && abs(totalDx) >= abs(totalDy)) {
                                                isDragging = true
                                                dragging = true
                                                showBubble = true
                                                change.consume()
                                                scope.launch {
                                                    if (currentReduce) {
                                                        scrubActiveAnim.snapTo(1f)
                                                    } else {
                                                        scrubActiveAnim.animateTo(1f, currentPopSpec)
                                                    }
                                                }
                                                val x = change.position.x
                                                val rawWeek =
                                                    WeekTrackMath.xToWeekFloat(x, trackStartX, trackEndX, 1, maxW)
                                                val detented = WeekTrackMath.applyMagneticDetent(rawWeek, 1, maxW)
                                                val overshoot =
                                                    WeekTrackMath.rubberBandOffset(
                                                        x,
                                                        trackStartX,
                                                        trackEndX,
                                                        maxOvershootPx,
                                                    )
                                                scope.launch {
                                                    thumbWeekAnim.snapTo(detented)
                                                    edgeOvershootPx.snapTo(overshoot)
                                                }
                                                val curWeek = rawWeek.roundToInt().coerceIn(1, maxW)
                                                if (curWeek != lastDragWeek) {
                                                    lastDragWeek = curWeek
                                                    currentHaptic.performHapticFeedback(
                                                        HapticFeedbackType.TextHandleMove,
                                                    )
                                                }
                                                currentOnSelect(curWeek)
                                            }
                                        } else {
                                            change.consume()
                                            val x = change.position.x
                                            val rawWeek =
                                                WeekTrackMath.xToWeekFloat(x, trackStartX, trackEndX, 1, maxW)
                                            val detented = WeekTrackMath.applyMagneticDetent(rawWeek, 1, maxW)
                                            val overshoot =
                                                WeekTrackMath.rubberBandOffset(
                                                    x,
                                                    trackStartX,
                                                    trackEndX,
                                                    maxOvershootPx,
                                                )
                                            scope.launch {
                                                thumbWeekAnim.snapTo(detented)
                                                edgeOvershootPx.snapTo(overshoot)
                                            }
                                            val curWeek = rawWeek.roundToInt().coerceIn(1, maxW)
                                            if (curWeek != lastDragWeek) {
                                                lastDragWeek = curWeek
                                                currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                currentOnSelect(curWeek)
                                            }
                                        }
                                    }
                                } finally {
                                    if (isDragging) {
                                        dragging = false
                                        val finalWeek = lastDragWeek.coerceIn(1, maxW)
                                        scope.launch {
                                            if (currentReduce) {
                                                edgeOvershootPx.snapTo(0f)
                                            } else {
                                                edgeOvershootPx.animateTo(
                                                    0f,
                                                    spring(dampingRatio = 0.72f, stiffness = 620f),
                                                )
                                            }
                                        }
                                        scope.launch {
                                            if (currentReduce) {
                                                thumbWeekAnim.snapTo(finalWeek.toFloat())
                                            } else {
                                                thumbWeekAnim.animateTo(
                                                    finalWeek.toFloat(),
                                                    spring(dampingRatio = 0.82f, stiffness = 720f),
                                                )
                                            }
                                        }
                                        scope.launch {
                                            if (currentReduce) {
                                                scrubActiveAnim.snapTo(0f)
                                            } else {
                                                scrubActiveAnim.animateTo(0f, currentTuckSpec)
                                            }
                                            if (!dragging) {
                                                showBubble = false
                                            }
                                        }
                                    }
                                }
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
                val thumbInnerRadius = 3.dp.toPx()

                val active = scrubActiveAnim.value.coerceIn(0f, 1f)
                val animWeek = thumbWeekAnim.value
                val thumbX =
                    WeekTrackMath.weekToXFloat(animWeek, trackStartX, trackEndX, 1f, safeTotal.toFloat()) +
                        edgeOvershootPx.value
                val thumbRadius = lerp(8.dp.toPx(), 11.dp.toPx(), active)
                val haloRadius = thumbRadius + lerp(4.dp.toPx(), 9.dp.toPx(), active)
                val haloAlpha = lerp(0.14f, 0.24f, active)

                // Base thin track
                drawLine(
                    color = scheme.surfaceContainerHighest,
                    start = Offset(trackStartX, cy),
                    end = Offset(trackEndX, cy),
                    strokeWidth = baseTrackStroke,
                    cap = StrokeCap.Round,
                )

                // Subtle filled progress trace
                val progressEndX = thumbX.coerceIn(trackStartX, trackEndX)
                if (progressEndX > trackStartX) {
                    drawLine(
                        color = scheme.primary.copy(alpha = 0.28f),
                        start = Offset(trackStartX, cy),
                        end = Offset(progressEndX, cy),
                        strokeWidth = baseTrackStroke,
                        cap = StrokeCap.Round,
                    )
                }

                // Subtle tick dots with proximity emphasis near the thumb
                val tickColor = scheme.onSurfaceVariant.copy(alpha = 0.28f)
                val nearTickColor = scheme.primary.copy(alpha = 0.60f)
                for (w in 1..safeTotal) {
                    val x = WeekTrackMath.weekToX(w, trackStartX, trackEndX, 1, safeTotal)
                    val proximity = (1f - abs(w - animWeek) / 1.5f).coerceIn(0f, 1f)
                    drawCircle(
                        color = lerp(tickColor, nearTickColor, proximity),
                        radius = tickRadius * (1f + 0.35f * proximity),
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
                drawCircle(
                    color = scheme.primary.copy(alpha = haloAlpha),
                    radius = haloRadius,
                    center = Offset(thumbX, cy),
                )
                drawCircle(
                    color = scheme.primary,
                    radius = thumbRadius,
                    center = Offset(thumbX, cy),
                )
                drawCircle(
                    color = scheme.onPrimary,
                    radius = thumbInnerRadius,
                    center = Offset(thumbX, cy),
                )
            }

            if (showBubble) {
                Box(
                    modifier =
                        Modifier
                            .onSizeChanged { bubbleWidthPx = it.width.toFloat() }
                            .graphicsLayer {
                                val p = scrubActiveAnim.value
                                val trackStartX = insetPx
                                val trackEndX = (trackWidthPx - insetPx).coerceAtLeast(insetPx)
                                val thumbX =
                                    WeekTrackMath.weekToXFloat(
                                        thumbWeekAnim.value,
                                        trackStartX,
                                        trackEndX,
                                        1f,
                                        safeTotal.toFloat(),
                                    ) + edgeOvershootPx.value
                                val maxTx = (trackWidthPx - bubbleWidthPx).coerceAtLeast(0f)
                                translationX = (thumbX - bubbleWidthPx * 0.5f).coerceIn(0f, maxTx)
                                transformOrigin = TransformOrigin(0.5f, 1f)
                                val s = 0.72f + 0.28f * p
                                scaleX = s
                                scaleY = s
                                translationY = (1f - p) * 14.dp.toPx() - 28.dp.toPx()
                                alpha = (p * 1.8f).coerceIn(0f, 1f)
                            }.clip(CircleShape)
                            .background(scheme.primary)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = weekTitle(clampedSelected),
                        style =
                            MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                        color = scheme.onPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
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
    val labelColor by animateColorAsState(
        targetValue = if (selected) scheme.primary else scheme.onSurface,
        animationSpec = MintTheme.fastEffects(),
        label = "flat-option-label",
    )
    val washAlpha by animateFloatAsState(
        targetValue = if (selected) 0.06f else 0f,
        animationSpec = MintTheme.fastEffects(),
        label = "flat-option-wash",
    )
    val checkProgress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (selected) MintTheme.expressivePop() else MintTheme.tuckExit(),
        label = "flat-option-check",
    )
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .drawBehind {
                    if (washAlpha > 0.002f) {
                        drawRect(scheme.primary.copy(alpha = washAlpha))
                    }
                }.mintClickable(
                    enabled = enabled,
                    pressedScale = 0.98f,
                    role = Role.RadioButton,
                    selected = selected,
                    onClick = onClick,
                ).padding(horizontal = 8.dp, vertical = 12.dp),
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
                color = labelColor,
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
        Box(
            modifier = Modifier.size(18.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (selected || checkProgress > 0.01f) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier =
                        Modifier
                            .size(18.dp)
                            .graphicsLayer {
                                val p = checkProgress
                                scaleX = 0.55f + 0.45f * p
                                scaleY = 0.55f + 0.45f * p
                                alpha = p.coerceIn(0f, 1f)
                            },
                )
            }
        }
    }
}
