package app.goke.ui.screens

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.agenda.Agenda
import app.goke.core.jxfw.ClassroomBuilding
import app.goke.core.jxfw.ClassroomOccupancy
import app.goke.core.jxfw.ClassroomRoom
import app.goke.core.jxfw.OccupancyType
import app.goke.core.model.GdutPeriods
import app.goke.core.model.PeriodTime
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.TaskExpander
import app.goke.core.time.SemesterCalendar
import app.goke.jxfw.JxfwException
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.OnJxfwAuthReturn
import app.goke.ui.Route
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.InlineTabItem
import app.goke.ui.components.JxfwCaptchaRecoveryHost
import app.goke.ui.components.JxfwErrorBanner
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintScreen
import app.goke.ui.components.MintSearchBar
import app.goke.ui.components.Tag
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.mintClickable
import app.goke.ui.components.parcelCode
import app.goke.ui.components.rememberJxfwCaptchaRecovery
import app.goke.ui.hm
import app.goke.ui.icons.MeetingRoom
import app.goke.ui.icons.School
import app.goke.ui.liveSnapshot
import app.goke.ui.reduceMotion
import app.goke.ui.rememberTodayGated
import app.goke.ui.theme.LocalGlobalWallpaperActive
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class ClassroomBoxSelection(
    val date: String,
    val start: String,
    val end: String,
    val extraDates: String?,
    val location: String,
    val overlapsOccupancy: Boolean,
    val overlapsPersonal: Boolean,
)

internal data class PersonalOverlayItem(
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val title: String,
)

internal object ClassroomGridHelper {
    private val BoundariesAbove8 = listOf(4, 8)
    private val BoundariesAbove4 = listOf(4)
    private val TeacherRoleTagRegex = Regex("""\s*\[(?:主讲|辅讲)]""")

    fun cleanTeacherLabel(teacher: String): String = teacher.replace(TeacherRoleTagRegex, "").trim()

    fun groupBoundaries(periodCount: Int): List<Int> =
        when {
            periodCount > 8 -> BoundariesAbove8
            periodCount > 4 -> BoundariesAbove4
            else -> emptyList()
        }

    fun calcPeriodTop(
        p: Int,
        periodCount: Int,
        rowH: Dp,
        groupGap: Dp,
    ): Dp {
        var gaps = 0
        if (periodCount > 4 && p > 4) gaps++
        if (periodCount > 8 && p > 8) gaps++
        return rowH * (p - 1) + groupGap * gaps
    }

    fun defaultCampusName(buildings: List<ClassroomBuilding>): String? {
        if (buildings.isEmpty()) return null
        val hemc = buildings.firstOrNull { it.campusName.isNotBlank() && it.campusCode.trim() == "1" }
        return hemc?.campusName ?: buildings.firstOrNull { it.campusName.isNotBlank() }?.campusName
    }

    enum class RoomStatus {
        ALL_FREE,
        PARTIAL_FREE,
        BUSY,
    }

    private const val ALL_PERIODS_MASK = (1 shl 12) - 1

    private fun periodMask(periods: Iterable<Int>): Int {
        var mask = 0
        for (p in periods) {
            if (p in 1..12) {
                mask = mask or (1 shl (p - 1))
            }
        }
        return mask
    }

    private fun occupiedPeriodMask(roomOccupancies: List<ClassroomOccupancy>): Int {
        var mask = 0
        for (occ in roomOccupancies) {
            mask = mask or periodMask(occ.periods)
        }
        return mask
    }

    fun isRoomFree(
        roomOccupancies: List<ClassroomOccupancy>,
        targetPeriods: Set<Int>,
    ): Boolean {
        val occupiedMask = occupiedPeriodMask(roomOccupancies)
        if (targetPeriods.isEmpty()) {
            return occupiedMask != ALL_PERIODS_MASK
        }
        val targetMask = periodMask(targetPeriods)
        return (occupiedMask and targetMask) == 0
    }

    fun isRoomFree(
        occupancies: List<ClassroomOccupancy>,
        roomCode: String,
        targetPeriods: Set<Int>,
    ): Boolean = isRoomFree(occupancies.filter { it.roomCode == roomCode }, targetPeriods)

    fun roomStatus(
        roomOccupancies: List<ClassroomOccupancy>,
        targetPeriods: Set<Int> = emptySet(),
    ): RoomStatus {
        val scopeMask =
            if (targetPeriods.isEmpty()) {
                ALL_PERIODS_MASK
            } else {
                periodMask(targetPeriods)
            }
        if (scopeMask == 0) return RoomStatus.ALL_FREE
        return when (occupiedPeriodMask(roomOccupancies) and scopeMask) {
            0 -> RoomStatus.ALL_FREE
            scopeMask -> RoomStatus.BUSY
            else -> RoomStatus.PARTIAL_FREE
        }
    }

    fun roomStatus(
        occupancies: List<ClassroomOccupancy>,
        roomCode: String,
        targetPeriods: Set<Int> = emptySet(),
    ): RoomStatus = roomStatus(occupancies.filter { it.roomCode == roomCode }, targetPeriods)

    fun roomDayAvailability(roomOccupancies: List<ClassroomOccupancy>): Map<Int, OccupancyType?> {
        val result = LinkedHashMap<Int, OccupancyType?>(16)
        for (p in 1..12) {
            result[p] = null
        }
        for (occ in roomOccupancies) {
            for (p in occ.periods) {
                if (p in 1..12) {
                    result.putIfAbsent(p, occ.type)
                }
            }
        }
        return result
    }

    fun roomDayAvailability(
        occupancies: List<ClassroomOccupancy>,
        roomCode: String,
    ): Map<Int, OccupancyType?> = roomDayAvailability(occupancies.filter { it.roomCode == roomCode })

    fun resolveClassroomBoxSelection(
        periods: List<PeriodTime>,
        weekStart: LocalDate,
        days: IntRange,
        firstPeriod: Int,
        lastPeriod: Int,
        roomName: String,
        roomOccupanciesByDay: Map<Int, List<ClassroomOccupancy>> = emptyMap(),
        personalBusyByDay: Map<Int, Set<Int>> = emptyMap(),
    ): ClassroomBoxSelection? {
        val sortedPeriods = periods.sortedBy { it.index }
        val p1 = minOf(firstPeriod, lastPeriod)
        val p2 = maxOf(firstPeriod, lastPeriod)
        val startP = sortedPeriods.firstOrNull { it.index == p1 } ?: return null
        val endP = sortedPeriods.firstOrNull { it.index == p2 } ?: return null
        val d1 = minOf(days.first, days.last).coerceIn(1, 7)
        val d2 = maxOf(days.first, days.last).coerceIn(1, 7)
        val dayRange = d1..d2
        val dates = dayRange.map { weekStart.plusDays((it - 1).toLong()) }
        val firstDate = dates.first()
        val extraDates = dates.drop(1).takeIf { it.isNotEmpty() }?.joinToString(",") { it.toString() }
        val periodRange = p1..p2
        val overlapsOccupancy =
            dayRange.any { d ->
                roomOccupanciesByDay[d].orEmpty().any { occ -> occ.periods.any { it in periodRange } }
            }
        val overlapsPersonal =
            dayRange.any { d ->
                personalBusyByDay[d].orEmpty().any { it in periodRange }
            }
        return ClassroomBoxSelection(
            date = firstDate.toString(),
            start = firstDate.atTime(startP.start).toString(),
            end = firstDate.atTime(endP.end).toString(),
            extraDates = extraDates,
            location = roomName,
            overlapsOccupancy = overlapsOccupancy,
            overlapsPersonal = overlapsPersonal,
        )
    }

    fun formatPeriodRange(periods: List<Int>): String {
        val sorted = periods.distinct().sorted()
        if (sorted.isEmpty()) return ""
        return if (sorted.size == 1) {
            sorted.first().toString()
        } else if (sorted.last() - sorted.first() + 1 == sorted.size) {
            "${sorted.first()}–${sorted.last()}"
        } else {
            sorted.joinToString(",")
        }
    }

    fun formatPeriodSpans(periods: Set<Int>): String {
        val sorted = periods.filter { it in 1..12 }.distinct().sorted()
        if (sorted.isEmpty()) return ""
        val spans = mutableListOf<String>()
        var start = sorted[0]
        var prev = sorted[0]
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            if (cur != prev + 1) {
                spans += if (start == prev) "$start" else "$start–$prev"
                start = cur
            }
            prev = cur
        }
        spans += if (start == prev) "$start" else "$start–$prev"
        return spans.joinToString("、")
    }

    /** Maps a horizontal touch X inside the 12-period grouped strip (1–4 | 5–9 | 10–12) to period 1..12. */
    fun periodIndexAtX(
        x: Float,
        width: Float,
        gapPx: Float,
        groupGapPx: Float,
    ): Int {
        if (width <= 0f) return 1
        val pillW = ((width - 9f * gapPx - 2f * groupGapPx) / 12f).coerceAtLeast(1f)
        var cursor = 0f
        for (p in 1..12) {
            val end = cursor + pillW
            val nextGap =
                if (p == 4 || p == 9) {
                    groupGapPx
                } else if (p < 12) {
                    gapPx
                } else {
                    0f
                }
            if (x < end + nextGap * 0.5f || p == 12) return p
            cursor = end + nextGap
        }
        return 12
    }

    fun applyPeriodDrag(
        baseSelected: Set<Int>,
        anchorPeriod: Int,
        currentPeriod: Int,
        selectMode: Boolean,
    ): Set<Int> {
        val lo = minOf(anchorPeriod, currentPeriod).coerceIn(1, 12)
        val hi = maxOf(anchorPeriod, currentPeriod).coerceIn(1, 12)
        val range = (lo..hi).toSet()
        return if (selectMode) baseSelected + range else baseSelected - range
    }

    fun personalOverlayForWeek(
        snap: Snapshot,
        week: Int,
        weekStart: LocalDate,
        periods: List<PeriodTime>,
    ): List<PersonalOverlayItem> {
        val live = snap.live()
        val items = mutableListOf<PersonalOverlayItem>()
        val sem = live.currentSemester
        if (sem != null) {
            val occs = CourseExpander.occurrencesInWeek(sem, live.courses, live.exceptions, week)
            occs.forEach { occ ->
                items +=
                    PersonalOverlayItem(
                        dayOfWeek = occ.date.dayOfWeek.value,
                        startPeriod = occ.startPeriod,
                        endPeriod = occ.endPeriod,
                        title = occ.course.name,
                    )
            }
        }
        val weekEnd = weekStart.plusDays(6)
        live.tasks
            .filter { t -> t.parentId == null && t.parcelCode() == null && (t.blockStart ?: t.due) != null }
            .forEach { t ->
                val mins = t.blockMinutes ?: 60
                if (t.blockStart != null && mins > 180) return@forEach
                TaskExpander.occurrences(t, weekStart, weekEnd).forEach { occ ->
                    val at = occ.blockStart ?: occ.due ?: return@forEach
                    val d = at.toLocalDate()
                    if (d.isBefore(weekStart) || d.isAfter(weekEnd)) return@forEach
                    val startT = at.toLocalTime()
                    val endT = startT.plusMinutes(if (occ.blockStart != null) mins.toLong() else 1L)
                    val rows = Agenda.blockRows(periods, startT, endT) ?: return@forEach
                    items +=
                        PersonalOverlayItem(
                            dayOfWeek = d.dayOfWeek.value,
                            startPeriod = rows.first,
                            endPeriod = rows.last,
                            title = t.title,
                        )
                }
            }
        return items
    }
}

private data class ClassroomBoxSel(
    val day1: Int,
    val day2: Int,
    val first: Int,
    val last: Int,
)

private val SelectedPeriodsSaver =
    Saver<Set<Int>, IntArray>(
        save = { it.sorted().toIntArray() },
        restore = { it.toSet() },
    )

/** 「空教室」：按教学楼与节次查空闲教室，查看单间周课表并框选/点按新建日程。 */
@Composable
fun ClassroomScreen(
    onBack: () -> Unit,
    initialRoomCode: String? = null,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    val jxfwState by app.jxfw.state.collectAsStateWithLifecycle()
    val snap = liveSnapshot()
    val today by rememberTodayGated()

    val semester = snap.currentSemester
    val cal = remember(semester) { semester?.let { SemesterCalendar(it) } }
    val periods = remember(semester) { (semester?.periods ?: GdutPeriods.default).sortedBy { it.index } }
    val maxWeeks = semester?.totalWeeks ?: 20
    val defaultWeek =
        remember(cal, today, maxWeeks) {
            cal?.weekOf(today)?.coerceIn(1, maxWeeks) ?: 1
        }

    var buildings by remember { mutableStateOf<List<ClassroomBuilding>>(emptyList()) }
    var buildingsLoading by remember { mutableStateOf(false) }
    var buildingsError by remember { mutableStateOf<String?>(null) }
    var buildingsErrorKind by remember { mutableStateOf<JxfwException.Kind?>(null) }

    val hotspotStore = remember(ctx) { ClassroomHotspotStore(ctx) }
    var hotspots by remember { mutableStateOf(hotspotStore.loadHotspots()) }

    var selectedCampus by rememberSaveable { mutableStateOf(hotspotStore.lastCampus()) }
    var selectedBuildingCode by rememberSaveable { mutableStateOf(hotspotStore.lastBuildingCode()) }
    var selectedWeek by rememberSaveable { mutableIntStateOf(defaultWeek) }
    var selectedDayOfWeek by rememberSaveable { mutableIntStateOf(today.dayOfWeek.value) }
    var selectedPeriods by rememberSaveable(stateSaver = SelectedPeriodsSaver) {
        mutableStateOf<Set<Int>>(emptySet())
    }

    var roomsByBuilding by remember { mutableStateOf<Map<String, List<ClassroomRoom>>>(emptyMap()) }
    var occupancyByKey by remember {
        mutableStateOf<Map<Pair<String, LocalDate>, Map<LocalDate, List<ClassroomOccupancy>>>>(emptyMap())
    }
    var roomLoading by remember { mutableStateOf(false) }
    var roomError by remember { mutableStateOf<String?>(null) }
    var roomErrorKind by remember { mutableStateOf<JxfwException.Kind?>(null) }

    var selectedRoomCode by rememberSaveable(initialRoomCode) { mutableStateOf(initialRoomCode) }
    var overlayPersonal by rememberSaveable { mutableStateOf(true) }
    var detailOccupancy by remember { mutableStateOf<ClassroomOccupancy?>(null) }
    var reloadToken by remember { mutableIntStateOf(0) }
    OnJxfwAuthReturn(nav = nav) {
        reloadToken++
    }
    val captchaRecovery =
        rememberJxfwCaptchaRecovery(
            username = jxfwState.username.orEmpty(),
            onRetry = { reloadToken++ },
        )

    fun weekStartFor(week: Int): LocalDate = cal?.weekStart(week) ?: GdutPeriods.week1Monday.plusWeeks((week - 1).toLong())

    LaunchedEffect(jxfwState.loggedIn, reloadToken) {
        if (!jxfwState.loggedIn) return@LaunchedEffect
        buildingsLoading = true
        buildingsError = null
        buildingsErrorKind = null
        try {
            val list = app.jxfw.fetchClassroomBuildings(forceRefresh = reloadToken > 0)
            buildings = list
            if (selectedCampus == null || list.none { it.campusName == selectedCampus }) {
                selectedCampus = ClassroomGridHelper.defaultCampusName(list)
            }
        } catch (e: JxfwException) {
            // ui-lint-ok: mapped via ErrorMessageMapper.mapJxfwMessage in ClassroomErrorBanner; raw preserved for diagnostics
            buildingsError = e.message
            buildingsErrorKind = e.kind
        } finally {
            buildingsLoading = false
        }
    }

    val campuses =
        remember(buildings) {
            ClassroomPickerLogic.sortedCampuses(buildings)
        }
    val activeCampus = selectedCampus?.takeIf { it in campuses } ?: campuses.firstOrNull()
    val campusBuildings =
        remember(buildings, activeCampus) {
            val scoped = if (activeCampus == null) buildings else buildings.filter { it.campusName == activeCampus }
            ClassroomPickerLogic.sortBuildings(scoped)
        }
    val activeBuilding =
        remember(campusBuildings, selectedBuildingCode) {
            campusBuildings.firstOrNull { it.code == selectedBuildingCode } ?: campusBuildings.firstOrNull()
        }

    val weekStart = remember(cal, selectedWeek) { weekStartFor(selectedWeek) }
    var lastRoomReloadToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(jxfwState.loggedIn, activeBuilding?.code, weekStart, reloadToken) {
        val bCode = activeBuilding?.code ?: return@LaunchedEffect
        roomLoading = true
        roomError = null
        roomErrorKind = null
        val force = reloadToken > 0 && reloadToken != lastRoomReloadToken
        lastRoomReloadToken = reloadToken
        try {
            if (force || !roomsByBuilding.containsKey(bCode)) {
                val rList = app.jxfw.fetchClassroomRooms(bCode, forceRefresh = force)
                roomsByBuilding = roomsByBuilding + (bCode to rList)
            }
            val key = bCode to weekStart
            if (force || !occupancyByKey.containsKey(key)) {
                val occMap = app.jxfw.fetchClassroomWeekOccupancy(bCode, weekStart, forceRefresh = force)
                occupancyByKey = occupancyByKey + (key to occMap)
            }
        } catch (e: JxfwException) {
            // ui-lint-ok: mapped via ErrorMessageMapper.mapJxfwMessage in ClassroomErrorBanner; raw preserved for diagnostics
            roomError = e.message
            roomErrorKind = e.kind
        } finally {
            roomLoading = false
        }
    }

    val currentRooms =
        remember(activeBuilding, roomsByBuilding) {
            ClassroomPickerLogic.sortRooms(activeBuilding?.let { roomsByBuilding[it.code] }.orEmpty())
        }
    val currentWeekOccupancy =
        remember(activeBuilding, weekStart, occupancyByKey) {
            activeBuilding?.let { occupancyByKey[it.code to weekStart] }.orEmpty()
        }
    val selectedRoom =
        remember(currentRooms, selectedRoomCode) {
            selectedRoomCode?.let { code -> currentRooms.firstOrNull { it.code == code } }
        }

    // Silently prefetch next week's occupancy so horizontal week swiping feels instant
    LaunchedEffect(jxfwState.loggedIn, activeBuilding?.code, selectedWeek, maxWeeks) {
        val bCode = activeBuilding?.code ?: return@LaunchedEffect
        if (!jxfwState.loggedIn || selectedWeek >= maxWeeks) return@LaunchedEffect
        val nextStart = weekStartFor(selectedWeek + 1)
        val key = bCode to nextStart
        if (!occupancyByKey.containsKey(key)) {
            runCatching {
                app.jxfw.fetchClassroomWeekOccupancy(bCode, nextStart, forceRefresh = false)
            }.onSuccess { occMap ->
                occupancyByKey = occupancyByKey + (key to occMap)
            }
        }
    }

    val roomBackScope = rememberCoroutineScope()
    val roomReduce = reduceMotion()
    val roomPredictiveProgress = remember { Animatable(0f) }
    var roomSwipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }

    LaunchedEffect(selectedRoom != null) {
        roomPredictiveProgress.snapTo(0f)
    }

    PredictiveBackHandler(enabled = selectedRoom != null) { progress ->
        try {
            progress.collect { event ->
                roomSwipeEdge = event.swipeEdge
                roomPredictiveProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            selectedRoomCode = null
        } catch (e: CancellationException) {
            roomBackScope.launch {
                if (roomPredictiveProgress.value > 0f && !roomReduce) {
                    roomPredictiveProgress.animateTo(0f, MintTheme.pressSpec(roomReduce))
                } else {
                    roomPredictiveProgress.snapTo(0f)
                }
            }
            throw e
        }
    }

    val screenTitle =
        if (selectedRoom != null) {
            val cap = selectedRoom.capacity
            if (cap != null) {
                stringResource(R.string.classroom_room_title_with_cap, selectedRoom.name, cap)
            } else {
                selectedRoom.name
            }
        } else {
            stringResource(R.string.classroom_title)
        }

    MintScreen(
        title = screenTitle,
        onBack = {
            if (selectedRoom != null) selectedRoomCode = null else onBack()
        },
        actions = {
            if (jxfwState.loggedIn) {
                IconButton(
                    onClick = {
                        reloadToken++
                    },
                ) {
                    Icon(Icons.Rounded.Refresh, stringResource(R.string.classroom_refresh_cd))
                }
            }
        },
    ) {
        if (!jxfwState.loggedIn) {
            EmptyState(
                title = stringResource(R.string.classroom_not_logged_in_title),
                hint = stringResource(R.string.classroom_not_logged_in_hint),
                icon = Icons.Rounded.School,
                actionLabel = stringResource(R.string.jxfw_card_bind_action),
                onAction = { nav.push(Route.Jxfw(returnToCaller = true)) },
                modifier = Modifier.padding(top = 48.dp, start = 24.dp, end = 24.dp),
            )
            return@MintScreen
        }

        val isLoading = buildingsLoading || roomLoading
        val reduce = reduceMotion()
        val slideSpec = MintTheme.spec<IntOffset>()
        val fadeSpec = MintTheme.effects<Float>()

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = roomPredictiveProgress.value.coerceIn(0f, 1f)
                    if (p > 0.001f && selectedRoom != null) {
                        val dir = if (roomSwipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                        val sc = 1f - 0.06f * p
                        scaleX = sc
                        scaleY = sc
                        translationX = dir * 16.dp.toPx() * p
                        clip = true
                        shape = RoundedCornerShape((20f * p).dp)
                    } else {
                        scaleX = 1f
                        scaleY = 1f
                        translationX = 0f
                        clip = false
                    }
                },
        ) {
            AnimatedContent(
                targetState = selectedRoom != null && activeBuilding != null,
                transitionSpec = {
                    val transition =
                        if (reduce) {
                            fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)
                        } else if (targetState) {
                            (slideInHorizontally(slideSpec) { it / 4 } + fadeIn(fadeSpec)) togetherWith
                                (slideOutHorizontally(slideSpec) { -it / 4 } + fadeOut(fadeSpec))
                        } else {
                            (slideInHorizontally(slideSpec) { -it / 4 } + fadeIn(fadeSpec)) togetherWith
                                (slideOutHorizontally(slideSpec) { it / 4 } + fadeOut(fadeSpec))
                        }
                    transition.using(null)
                },
                label = "classroom-mode",
            ) { showingSchedule ->
                val room = selectedRoom
                val building = activeBuilding
                if (showingSchedule && room != null && building != null) {
                    ClassroomRoomScheduleView(
                        building = building,
                        room = room,
                        periods = periods,
                        week = selectedWeek,
                        maxWeeks = maxWeeks,
                        weekStartFor = ::weekStartFor,
                        today = today,
                        snap = snap,
                        occupancyForWeek = { ws -> occupancyByKey[building.code to ws].orEmpty() },
                        error = roomError,
                        errorKind = roomErrorKind,
                        overlayPersonal = overlayPersonal,
                        onToggleOverlay = { overlayPersonal = !overlayPersonal },
                        onWeekChange = { selectedWeek = it.coerceIn(1, maxWeeks) },
                        onRetry = {
                            reloadToken++
                        },
                        onOpenJxfw = { nav.push(Route.Jxfw(returnToCaller = true)) },
                        onStartCaptcha = captchaRecovery::start,
                        onTapOccupancy = { detailOccupancy = it },
                        onSelectBox = { boxWeekStart, days, firstP, lastP, occByDay, personalByDay ->
                            val sel =
                                ClassroomGridHelper.resolveClassroomBoxSelection(
                                    periods = periods,
                                    weekStart = boxWeekStart,
                                    days = days,
                                    firstPeriod = firstP,
                                    lastPeriod = lastP,
                                    roomName = room.name,
                                    roomOccupanciesByDay = occByDay,
                                    personalBusyByDay = personalByDay,
                                ) ?: return@ClassroomRoomScheduleView
                            if (sel.overlapsOccupancy || sel.overlapsPersonal) {
                                actions.toast(resources.getString(R.string.classroom_overlap_note))
                            }
                            nav.push(
                                Route.TodoEdit(
                                    id = null,
                                    date = sel.date,
                                    start = sel.start,
                                    end = sel.end,
                                    location = sel.location,
                                    extraDates = sel.extraDates,
                                ),
                            )
                        },
                    )
                } else {
                    val targetDate = weekStart.plusDays((selectedDayOfWeek - 1).toLong())
                    val hasOccupancyData =
                        activeBuilding != null && occupancyByKey.containsKey(activeBuilding.code to weekStart)
                    val dayOccupancies = currentWeekOccupancy[targetDate].orEmpty()
                    val occupanciesByRoom = remember(dayOccupancies) { dayOccupancies.groupBy { it.roomCode } }
                    val targetPeriods = selectedPeriods
                    val freeRoomsCount =
                        remember(currentRooms, occupanciesByRoom, targetPeriods, hasOccupancyData) {
                            if (!hasOccupancyData) {
                                0
                            } else {
                                currentRooms.count { r ->
                                    ClassroomGridHelper.isRoomFree(occupanciesByRoom[r.code].orEmpty(), targetPeriods)
                                }
                            }
                        }
                    ClassroomFinderView(
                        campuses = campuses,
                        activeCampus = activeCampus,
                        allBuildings = buildings,
                        activeBuilding = activeBuilding,
                        hotspots = hotspots,
                        onSelectBuilding = { b ->
                            hotspots = hotspotStore.recordSelection(b)
                            if (b.campusName.isNotBlank()) {
                                selectedCampus = b.campusName
                            }
                            selectedBuildingCode = b.code
                            selectedRoomCode = null
                        },
                        week = selectedWeek,
                        maxWeeks = maxWeeks,
                        weekStart = weekStart,
                        today = today,
                        onWeekChange = { selectedWeek = it.coerceIn(1, maxWeeks) },
                        selectedDayOfWeek = selectedDayOfWeek,
                        onSelectDayOfWeek = { selectedDayOfWeek = it },
                        selectedPeriods = selectedPeriods,
                        onSelectedPeriodsChange = { selectedPeriods = it },
                        rooms = currentRooms,
                        totalRoomsCount = currentRooms.size,
                        freeRoomsCount = freeRoomsCount,
                        occupanciesByRoom = occupanciesByRoom,
                        hasOccupancyData = hasOccupancyData,
                        targetPeriods = targetPeriods,
                        loading = isLoading,
                        error = buildingsError ?: roomError,
                        errorKind = buildingsErrorKind ?: roomErrorKind,
                        onRetry = {
                            reloadToken++
                        },
                        onOpenJxfw = { nav.push(Route.Jxfw(returnToCaller = true)) },
                        onStartCaptcha = captchaRecovery::start,
                        onSelectRoom = { r -> selectedRoomCode = r.code },
                    )
                }
            }

            AnimatedVisibility(
                visible = isLoading,
                enter = fadeIn(fadeSpec),
                exit = fadeOut(fadeSpec),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    trackColor = Color.Transparent,
                )
            }
        }
    }

    detailOccupancy?.let { occ ->
        ClassroomOccupancyDialog(
            occ = occ,
            periods = periods,
            onDismiss = { detailOccupancy = null },
        )
    }

    JxfwCaptchaRecoveryHost(captchaRecovery)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClassroomFinderView(
    campuses: List<String>,
    activeCampus: String?,
    allBuildings: List<ClassroomBuilding>,
    activeBuilding: ClassroomBuilding?,
    hotspots: List<ClassroomHotspot>,
    onSelectBuilding: (ClassroomBuilding) -> Unit,
    week: Int,
    maxWeeks: Int,
    weekStart: LocalDate,
    today: LocalDate,
    onWeekChange: (Int) -> Unit,
    selectedDayOfWeek: Int,
    onSelectDayOfWeek: (Int) -> Unit,
    selectedPeriods: Set<Int>,
    onSelectedPeriodsChange: (Set<Int>) -> Unit,
    rooms: List<ClassroomRoom>,
    totalRoomsCount: Int,
    freeRoomsCount: Int,
    occupanciesByRoom: Map<String, List<ClassroomOccupancy>>,
    hasOccupancyData: Boolean,
    targetPeriods: Set<Int>,
    loading: Boolean,
    error: String?,
    errorKind: JxfwException.Kind?,
    onRetry: () -> Unit,
    onOpenJxfw: () -> Unit,
    onStartCaptcha: () -> Unit,
    onSelectRoom: (ClassroomRoom) -> Unit,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val weekdayLabels = remember(ctx) { (1..7).map { ctx.weekdayShort(it) } }
    val dateSubStyle =
        remember {
            androidx.compose.ui.text
                .TextStyle(fontSize = 10.sp, fontFeatureSettings = "tnum")
        }
    var showBuildingSheet by remember { mutableStateOf(false) }
    val displayedRooms =
        remember(rooms, occupanciesByRoom, hasOccupancyData, targetPeriods) {
            if (hasOccupancyData && targetPeriods.isNotEmpty()) {
                rooms.filter { room ->
                    ClassroomGridHelper.isRoomFree(occupanciesByRoom[room.code].orEmpty(), targetPeriods)
                }
            } else {
                rooms
            }
        }

    val selectorLabel =
        when {
            activeCampus != null && activeBuilding != null -> {
                stringResource(R.string.classroom_campus_building, activeCampus, activeBuilding.name)
            }

            activeBuilding != null -> {
                activeBuilding.name
            }

            else -> {
                stringResource(R.string.classroom_select_building)
            }
        }

    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (error != null) {
            item(key = "error") {
                Box(Modifier.padding(bottom = 8.dp)) {
                    ClassroomErrorBanner(
                        error = error,
                        errorKind = errorKind,
                        onRetry = onRetry,
                        onOpenJxfw = onOpenJxfw,
                        onStartCaptcha = onStartCaptcha,
                    )
                }
            }
        }

        // Single clean selector row: left building picker pill + right compact week capsule
        item(key = "top-selector-row") {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = scheme.surfaceContainerHighest,
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .semantics { role = Role.Button }
                            .mintClickable(pressedScale = 0.97f) {
                                if (allBuildings.isNotEmpty()) showBuildingSheet = true
                            },
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Rounded.MeetingRoom,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            selectorLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        val chevronRotation by animateFloatAsState(
                            if (showBuildingSheet) 180f else 0f,
                            MintTheme.press(),
                            label = "building-chevron-rotation",
                        )
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.classroom_building_picker_cd),
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = chevronRotation },
                        )
                    }
                }

                CompactWeekCapsule(
                    week = week,
                    label = stringResource(R.string.classroom_week_label, week),
                    canPrev = week > 1,
                    canNext = week < maxWeeks,
                    onPrev = { onWeekChange(week - 1) },
                    onNext = { onWeekChange(week + 1) },
                )
            }
        }

        // Compact control panel MintCard: 7-col equal-width weekday strip + period quick-filter row
        item(key = "control-panel") {
            MintCard(
                modifier = Modifier.padding(bottom = 8.dp),
                color = scheme.surfaceContainerLow,
                shape = RoundedCornerShape(22.dp),
            ) {
                val pillPos by animateFloatAsState(
                    (selectedDayOfWeek - 1).toFloat(),
                    MintTheme.spec(),
                    label = "weekday-pill-pos",
                )
                val pillColor = scheme.primaryContainer
                Row(
                    Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            val gap = 4.dp.toPx()
                            val colW = (size.width - gap * 6f) / 7f
                            val left = pillPos * (colW + gap)
                            val radius = 14.dp.toPx()
                            drawRoundRect(
                                color = pillColor,
                                topLeft = Offset(left, 0f),
                                size = Size(colW, size.height),
                                cornerRadius = CornerRadius(radius, radius),
                            )
                        },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (dow in 1..7) {
                        val date = weekStart.plusDays((dow - 1).toLong())
                        val isSelected = dow == selectedDayOfWeek
                        val isToday = date == today
                        val targetTextColor =
                            when {
                                isSelected -> scheme.onPrimaryContainer
                                isToday -> scheme.primary
                                else -> scheme.onSurfaceVariant
                            }
                        val textColor by animateColorAsState(
                            targetTextColor,
                            MintTheme.fastEffects(),
                            label = "weekday-text-color",
                        )
                        Column(
                            Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .semantics {
                                    role = Role.RadioButton
                                    selected = isSelected
                                }.mintClickable(pressedScale = 0.96f) { onSelectDayOfWeek(dow) }
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                weekdayLabels[dow - 1],
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Medium,
                                color = textColor,
                                maxLines = 1,
                            )
                            Text(
                                "${date.monthValue}/${date.dayOfMonth}",
                                style = dateSubStyle,
                                color = textColor.copy(alpha = if (isSelected) 0.92f else 0.72f),
                                maxLines = 1,
                            )
                            if (isToday) {
                                Box(
                                    Modifier
                                        .padding(top = 2.dp)
                                        .size(4.dp)
                                        .clip(CircleShape)
                                        .background(textColor),
                                )
                            } else {
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                ClassroomPeriodSelectorStrip(
                    selectedPeriods = selectedPeriods,
                    onSelectedPeriodsChange = onSelectedPeriodsChange,
                )
            }
        }

        // Summary & date context row (non-sticky so it scrolls naturally with the list)
        if (activeBuilding != null && totalRoomsCount > 0) {
            val selectedDate = weekStart.plusDays((selectedDayOfWeek - 1).toLong())
            item(key = "summary-row") {
                val globalWallpaper = LocalGlobalWallpaperActive.current
                val dark = MintTheme.colors.dark
                val textShadow =
                    if (globalWallpaper) {
                        Shadow(
                            color = (if (dark) scheme.scrim else scheme.surface).copy(alpha = if (dark) 0.65f else 0.78f),
                            offset = Offset(0f, 1f),
                            blurRadius = 8f,
                        )
                    } else {
                        null
                    }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val summaryFadeSpec = MintTheme.effects<Float>()
                    AnimatedContent(
                        targetState = Triple(totalRoomsCount, freeRoomsCount, hasOccupancyData to loading),
                        transitionSpec = { (fadeIn(summaryFadeSpec) togetherWith fadeOut(summaryFadeSpec)).using(null) },
                        modifier = Modifier.weight(1f),
                        label = "classroom-summary-count",
                    ) { (total, free, dataState) ->
                        val (loaded, isBusyLoading) = dataState
                        val summaryText =
                            when {
                                loaded -> stringResource(R.string.classroom_summary_count, total, free)
                                isBusyLoading -> stringResource(R.string.classroom_summary_loading, total)
                                else -> stringResource(R.string.classroom_summary_unknown, total)
                            }
                        Text(
                            summaryText,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum", shadow = textShadow),
                            color = if (globalWallpaper && dark) scheme.onSurface.copy(alpha = 0.88f) else scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(
                            R.string.classroom_summary_date,
                            week,
                            weekdayLabels[selectedDayOfWeek - 1],
                            selectedDate.monthValue,
                            selectedDate.dayOfMonth,
                        ),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum", shadow = textShadow),
                        color = scheme.primary,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }

        if (!loading && allBuildings.isEmpty() && error == null) {
            item(key = "empty-buildings") {
                EmptyState(
                    title = stringResource(R.string.classroom_empty_buildings),
                    icon = Icons.Rounded.MeetingRoom,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        } else if (!loading && rooms.isEmpty() && activeBuilding != null && error == null) {
            item(key = "empty-rooms") {
                EmptyState(
                    title = stringResource(R.string.classroom_empty_rooms),
                    icon = Icons.Rounded.MeetingRoom,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        } else if (rooms.isNotEmpty() && displayedRooms.isEmpty() && hasOccupancyData && targetPeriods.isNotEmpty() && activeBuilding != null && error == null) {
            item(key = "empty-period-rooms") {
                EmptyState(
                    title = stringResource(R.string.classroom_empty_periods_title),
                    hint =
                        stringResource(
                            R.string.classroom_empty_periods_hint,
                            ClassroomGridHelper.formatPeriodSpans(targetPeriods),
                        ),
                    icon = Icons.Rounded.MeetingRoom,
                    actionLabel = stringResource(R.string.classroom_clear_periods),
                    onAction = { onSelectedPeriodsChange(emptySet()) },
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        } else {
            itemsIndexed(displayedRooms, key = { _, it -> it.code }) { idx, room ->
                val roomFadeIn = MintTheme.effects<Float>()
                val roomPlacement = MintTheme.spec<IntOffset>()
                val roomFadeOut = MintTheme.fastEffects<Float>()
                ClassroomRoomRow(
                    room = room,
                    roomOccupancies = occupanciesByRoom[room.code].orEmpty(),
                    hasOccupancyData = hasOccupancyData,
                    loading = loading,
                    targetPeriods = targetPeriods,
                    shape = expressiveItemShape(idx, displayedRooms.size),
                    modifier =
                        Modifier.animateItem(
                            fadeInSpec = roomFadeIn,
                            placementSpec = roomPlacement,
                            fadeOutSpec = roomFadeOut,
                        ),
                    onClick = { onSelectRoom(room) },
                )
            }
        }
    }

    if (showBuildingSheet) {
        ClassroomBuildingPickerSheet(
            campuses = campuses,
            activeCampus = activeCampus,
            allBuildings = allBuildings,
            activeBuildingCode = activeBuilding?.code,
            hotspots = hotspots,
            onSelect = { b ->
                onSelectBuilding(b)
                showBuildingSheet = false
            },
            onDismiss = { showBuildingSheet = false },
        )
    }
}

@Composable
private fun CompactWeekCapsule(
    week: Int,
    label: String,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val reduce = reduceMotion()
    val slideSpec = MintTheme.press<IntOffset>()
    val fadeSpec = MintTheme.fastEffects<Float>()
    val sizeSpec = MintTheme.spec<IntSize>()
    Surface(
        shape = CircleShape,
        color = scheme.surfaceContainerHighest,
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(width = 36.dp, height = 48.dp)
                    .clip(CircleShape)
                    .mintClickable(enabled = canPrev, pressedScale = 0.92f, role = Role.Button, onClick = onPrev),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.classroom_prev_week_cd),
                    tint = if (canPrev) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(20.dp),
                )
            }
            AnimatedContent(
                targetState = week to label,
                transitionSpec = {
                    val transition =
                        if (reduce) {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        } else if (targetState.first > initialState.first) {
                            (slideInVertically(slideSpec) { it / 2 } + fadeIn(fadeSpec)) togetherWith
                                (slideOutVertically(slideSpec) { -it / 2 } + fadeOut(fadeSpec))
                        } else {
                            (slideInVertically(slideSpec) { -it / 2 } + fadeIn(fadeSpec)) togetherWith
                                (slideOutVertically(slideSpec) { it / 2 } + fadeOut(fadeSpec))
                        }
                    transition.using(if (reduce) null else SizeTransform(clip = true) { _, _ -> sizeSpec })
                },
                contentAlignment = Alignment.Center,
                label = "compact-week-label",
            ) { (_, weekText) ->
                Text(
                    weekText,
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Box(
                Modifier
                    .size(width = 36.dp, height = 48.dp)
                    .clip(CircleShape)
                    .mintClickable(enabled = canNext, pressedScale = 0.92f, role = Role.Button, onClick = onNext),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.classroom_next_week_cd),
                    tint = if (canNext) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ClassroomPeriodSelectorStrip(
    selectedPeriods: Set<Int>,
    onSelectedPeriodsChange: (Set<Int>) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val gapDp = 2.dp
    val groupGapDp = 6.dp
    val gapPx = with(density) { gapDp.toPx() }
    val groupGapPx = with(density) { groupGapDp.toPx() }

    val latestSelected by rememberUpdatedState(selectedPeriods)
    val latestOnChange by rememberUpdatedState(onSelectedPeriodsChange)
    var stripWidthPx by remember { mutableIntStateOf(0) }
    var dragPreview by remember { mutableStateOf<Set<Int>?>(null) }

    val displaySelected = dragPreview ?: selectedPeriods
    val numStyle =
        remember {
            androidx.compose.ui.text
                .TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
        }

    // Interactive 12-period strip matching room cards (1–4 | 5–9 | 10–12)
    // Supports single tap toggle and press-drag multi-select/deselect committed on release
    Row(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { stripWidthPx = it.width }
            .pointerInput(gapPx, groupGapPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = stripWidthPx.toFloat().coerceAtLeast(size.width.toFloat())
                    if (width <= 0f) return@awaitEachGesture
                    val base = latestSelected
                    val anchor = ClassroomGridHelper.periodIndexAtX(down.position.x, width, gapPx, groupGapPx)
                    val selectMode = anchor !in base
                    var lastPeriod = anchor
                    var dragStarted = false
                    var abortedForVertical = false
                    var currentPreview = ClassroomGridHelper.applyPeriodDrag(base, anchor, anchor, selectMode)
                    dragPreview = currentPreview

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (!abortedForVertical) {
                                latestOnChange(currentPreview)
                            }
                            dragPreview = null
                            break
                        }
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (!dragStarted && abs(dy) > viewConfiguration.touchSlop && abs(dy) > abs(dx)) {
                            // Yield to parent LazyColumn vertical scroll
                            abortedForVertical = true
                            dragPreview = null
                            break
                        }
                        if (!dragStarted && abs(dx) > viewConfiguration.touchSlop * 0.5f) {
                            dragStarted = true
                        }
                        val p = ClassroomGridHelper.periodIndexAtX(change.position.x, width, gapPx, groupGapPx)
                        if (p != lastPeriod) {
                            lastPeriod = p
                            dragStarted = true
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentPreview = ClassroomGridHelper.applyPeriodDrag(base, anchor, p, selectMode)
                            dragPreview = currentPreview
                        }
                        if (dragStarted) {
                            change.consume()
                        }
                    }
                    dragPreview = null
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (p in 1..12) {
            val isSelected = p in displaySelected
            val bg = if (isSelected) scheme.primary else scheme.surfaceContainerHighest
            val fg = if (isSelected) scheme.onPrimary else scheme.onSurfaceVariant
            Box(
                Modifier
                    .weight(1f)
                    .height(28.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(bg)
                    .semantics {
                        role = Role.Checkbox
                        selected = isSelected
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    p.toString(),
                    style = numStyle,
                    color = fg,
                    maxLines = 1,
                )
            }
            if (p == 4 || p == 9) {
                Spacer(Modifier.width(groupGapDp))
            } else if (p < 12) {
                Spacer(Modifier.width(gapDp))
            }
        }
    }
}

private enum class BuildingPickerStep {
    CAMPUS,
    CATEGORY,
    BUILDING,
}

@Composable
private fun BuildingCategory.label(): String =
    when (this) {
        BuildingCategory.TEACHING -> stringResource(R.string.classroom_picker_cat_teaching)
        BuildingCategory.ENGINEERING -> stringResource(R.string.classroom_picker_cat_engineering)
        BuildingCategory.LAB -> stringResource(R.string.classroom_picker_cat_lab)
        BuildingCategory.OTHER -> stringResource(R.string.classroom_picker_cat_other)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClassroomBuildingPickerSheet(
    campuses: List<String>,
    activeCampus: String?,
    allBuildings: List<ClassroomBuilding>,
    activeBuildingCode: String?,
    hotspots: List<ClassroomHotspot>,
    onSelect: (ClassroomBuilding) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val reduce = reduceMotion()
    val slideSpec = MintTheme.spec<IntOffset>()
    val fadeSpec = MintTheme.effects<Float>()

    var query by remember { mutableStateOf("") }
    var pickedCampus by remember(activeCampus, campuses) {
        mutableStateOf(activeCampus ?: campuses.firstOrNull())
    }
    val initialCategories =
        remember(allBuildings, pickedCampus) {
            ClassroomPickerLogic.categoriesForCampus(allBuildings, pickedCampus)
        }
    var pickedCategory by remember(pickedCampus) {
        val activeCat =
            activeBuildingCode
                ?.let { code -> allBuildings.firstOrNull { it.code == code && it.campusName == pickedCampus } }
                ?.let { ClassroomPickerLogic.classifyBuilding(it.name) }
        mutableStateOf(
            when {
                activeCat != null -> activeCat
                initialCategories.size == 1 -> initialCategories.first().first
                else -> null
            },
        )
    }
    var step by remember {
        mutableStateOf(
            when {
                campuses.size <= 1 && initialCategories.size <= 1 -> BuildingPickerStep.BUILDING
                campuses.size <= 1 -> BuildingPickerStep.CATEGORY
                pickedCategory != null -> BuildingPickerStep.BUILDING
                else -> BuildingPickerStep.CATEGORY
            },
        )
    }

    val buildingByCode = remember(allBuildings) { allBuildings.associateBy { it.code } }
    val topHotspots =
        remember(hotspots, buildingByCode) {
            ClassroomPickerLogic
                .topHotspots(hotspots, buildingByCode.keys, limit = 6)
                .mapNotNull { h -> buildingByCode[h.buildingCode]?.let { h to it } }
        }

    val categoriesInCampus =
        remember(allBuildings, pickedCampus) {
            ClassroomPickerLogic.categoriesForCampus(allBuildings, pickedCampus)
        }
    val buildingsInStep =
        remember(categoriesInCampus, pickedCategory) {
            val cat = pickedCategory
            if (cat != null) {
                categoriesInCampus.firstOrNull { it.first == cat }?.second.orEmpty()
            } else {
                ClassroomPickerLogic.sortBuildings(categoriesInCampus.flatMap { it.second })
            }
        }
    val searchResults =
        remember(allBuildings, query) {
            val q = query.trim()
            if (q.isEmpty()) {
                emptyList()
            } else {
                ClassroomPickerLogic.sortBuildings(
                    allBuildings.filter {
                        it.name.contains(q, ignoreCase = true) || it.campusName.contains(q, ignoreCase = true)
                    },
                )
            }
        }

    val stepTitle =
        when (step) {
            BuildingPickerStep.CAMPUS -> stringResource(R.string.classroom_picker_step_campus)
            BuildingPickerStep.CATEGORY -> stringResource(R.string.classroom_picker_step_category)
            BuildingPickerStep.BUILDING -> stringResource(R.string.classroom_picker_step_building)
        }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.classroom_select_building),
                style = MaterialTheme.typography.titleLarge,
            )

            MintSearchBar(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.classroom_building_search_hint),
                clearContentDescription = stringResource(R.string.settings_search_clear_cd),
            )

            if (query.isBlank()) {
                if (topHotspots.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(R.string.classroom_picker_hotspots),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(topHotspots, key = { (h, _) -> h.buildingCode }) { (h, building) ->
                                val isSelected = building.code == activeBuildingCode
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) scheme.primaryContainer else scheme.surfaceContainerHigh,
                                    modifier =
                                        Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .mintClickable(pressedScale = 0.96f, role = Role.Button) {
                                                onSelect(building)
                                            },
                                ) {
                                    Box(
                                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            building.name,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isSelected) scheme.onPrimaryContainer else scheme.onSurface,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Breadcrumb step navigation: 校区 > 区域 > 楼栋
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (campuses.size > 1) {
                        val campusLabel = pickedCampus ?: stringResource(R.string.classroom_picker_step_campus)
                        Box(
                            Modifier
                                .heightIn(min = 48.dp)
                                .widthIn(min = 48.dp)
                                .clip(CircleShape)
                                .mintClickable(pressedScale = 0.96f, role = Role.Button) {
                                    step = BuildingPickerStep.CAMPUS
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color =
                                    if (step == BuildingPickerStep.CAMPUS) {
                                        scheme.primaryContainer
                                    } else {
                                        scheme.surfaceContainerHighest
                                    },
                            ) {
                                Text(
                                    campusLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (step == BuildingPickerStep.CAMPUS) FontWeight.SemiBold else FontWeight.Medium,
                                    color =
                                        if (step == BuildingPickerStep.CAMPUS) {
                                            scheme.onPrimaryContainer
                                        } else {
                                            scheme.onSurfaceVariant
                                        },
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    if (categoriesInCampus.size > 1) {
                        val catLabel = pickedCategory?.label() ?: stringResource(R.string.classroom_picker_step_category)
                        Box(
                            Modifier
                                .heightIn(min = 48.dp)
                                .widthIn(min = 48.dp)
                                .clip(CircleShape)
                                .mintClickable(pressedScale = 0.96f, role = Role.Button) {
                                    step = BuildingPickerStep.CATEGORY
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color =
                                    if (step == BuildingPickerStep.CATEGORY) {
                                        scheme.primaryContainer
                                    } else {
                                        scheme.surfaceContainerHighest
                                    },
                            ) {
                                Text(
                                    catLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (step == BuildingPickerStep.CATEGORY) FontWeight.SemiBold else FontWeight.Medium,
                                    color =
                                        if (step == BuildingPickerStep.CATEGORY) {
                                            scheme.onPrimaryContainer
                                        } else {
                                            scheme.onSurfaceVariant
                                        },
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                        if (step == BuildingPickerStep.BUILDING) {
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    if (step == BuildingPickerStep.BUILDING) {
                        Text(
                            stepTitle,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.primary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }

                AnimatedContent(
                    targetState = Triple(step, pickedCampus, pickedCategory),
                    transitionSpec = {
                        val transition =
                            if (reduce) {
                                fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)
                            } else if (targetState.first.ordinal >= initialState.first.ordinal) {
                                (slideInHorizontally(slideSpec) { it / 5 } + fadeIn(fadeSpec)) togetherWith
                                    (slideOutHorizontally(slideSpec) { -it / 5 } + fadeOut(fadeSpec))
                            } else {
                                (slideInHorizontally(slideSpec) { -it / 5 } + fadeIn(fadeSpec)) togetherWith
                                    (slideOutHorizontally(slideSpec) { it / 5 } + fadeOut(fadeSpec))
                            }
                        transition.using(null)
                    },
                    label = "classroom-picker-step",
                ) { (curStep, curCampus, _) ->
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                    ) {
                        when (curStep) {
                            BuildingPickerStep.CAMPUS -> {
                                item(key = "campus-group") {
                                    ExpressiveGroup {
                                        campuses.forEach { campus ->
                                            item {
                                                val cats = ClassroomPickerLogic.categoriesForCampus(allBuildings, campus)
                                                val totalCount = cats.sumOf { it.second.size }
                                                val isCurrent = campus == curCampus
                                                Row(
                                                    modifier =
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(min = 52.dp)
                                                            .then(
                                                                if (isCurrent) {
                                                                    Modifier.background(scheme.primaryContainer)
                                                                } else {
                                                                    Modifier
                                                                },
                                                            ).mintClickable(pressedScale = 0.98f, role = Role.Button) {
                                                                pickedCampus = campus
                                                                if (cats.size == 1) {
                                                                    pickedCategory = cats.first().first
                                                                    step = BuildingPickerStep.BUILDING
                                                                } else {
                                                                    pickedCategory = null
                                                                    step = BuildingPickerStep.CATEGORY
                                                                }
                                                            }.padding(horizontal = 16.dp, vertical = 14.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        campus,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = if (isCurrent) scheme.onPrimaryContainer else scheme.onSurface,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    Text(
                                                        stringResource(
                                                            R.string.classroom_picker_count_categories,
                                                            cats.size,
                                                            totalCount,
                                                        ),
                                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                        color =
                                                            if (isCurrent) {
                                                                scheme.onPrimaryContainer.copy(alpha = 0.8f)
                                                            } else {
                                                                scheme.onSurfaceVariant
                                                            },
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Icon(
                                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                        contentDescription = null,
                                                        tint =
                                                            if (isCurrent) {
                                                                scheme.onPrimaryContainer
                                                            } else {
                                                                scheme.onSurfaceVariant
                                                            },
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            BuildingPickerStep.CATEGORY -> {
                                item(key = "category-group") {
                                    ExpressiveGroup {
                                        categoriesInCampus.forEach { (cat, list) ->
                                            item {
                                                val isCurrent = cat == pickedCategory
                                                Row(
                                                    modifier =
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(min = 52.dp)
                                                            .then(
                                                                if (isCurrent) {
                                                                    Modifier.background(scheme.primaryContainer)
                                                                } else {
                                                                    Modifier
                                                                },
                                                            ).mintClickable(pressedScale = 0.98f, role = Role.Button) {
                                                                pickedCategory = cat
                                                                step = BuildingPickerStep.BUILDING
                                                            }.padding(horizontal = 16.dp, vertical = 14.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        cat.label(),
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = if (isCurrent) scheme.onPrimaryContainer else scheme.onSurface,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    Text(
                                                        stringResource(R.string.classroom_picker_count_buildings, list.size),
                                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                        color =
                                                            if (isCurrent) {
                                                                scheme.onPrimaryContainer.copy(alpha = 0.8f)
                                                            } else {
                                                                scheme.onSurfaceVariant
                                                            },
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Icon(
                                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                        contentDescription = null,
                                                        tint =
                                                            if (isCurrent) {
                                                                scheme.onPrimaryContainer
                                                            } else {
                                                                scheme.onSurfaceVariant
                                                            },
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            BuildingPickerStep.BUILDING -> {
                                val rows = buildingsInStep.chunked(2)
                                items(rows, key = { pair -> pair.joinToString(",") { it.code } }) { pair ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(bottom = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        pair.forEach { b ->
                                            val isSelected = b.code == activeBuildingCode
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = if (isSelected) scheme.primaryContainer else scheme.surfaceContainerHighest,
                                                modifier =
                                                    Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 48.dp)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .semantics {
                                                            role = Role.RadioButton
                                                            selected = isSelected
                                                        }.mintClickable(pressedScale = 0.96f) { onSelect(b) },
                                            ) {
                                                Box(
                                                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                    contentAlignment = Alignment.CenterStart,
                                                ) {
                                                    Text(
                                                        b.name,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = if (isSelected) scheme.onPrimaryContainer else scheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                        if (pair.size == 1) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (searchResults.isEmpty()) {
                Text(
                    stringResource(R.string.classroom_building_search_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 20.dp),
                )
            } else {
                val rows = searchResults.chunked(2)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    items(rows, key = { pair -> pair.joinToString(",") { it.code } }) { pair ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEach { b ->
                                val isSelected = b.code == activeBuildingCode
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isSelected) scheme.primaryContainer else scheme.surfaceContainerHighest,
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .semantics {
                                                role = Role.RadioButton
                                                selected = isSelected
                                            }.mintClickable(pressedScale = 0.96f) { onSelect(b) },
                                ) {
                                    Column(
                                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            b.name,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isSelected) scheme.onPrimaryContainer else scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (b.campusName.isNotBlank()) {
                                            Text(
                                                b.campusName,
                                                style = MaterialTheme.typography.labelSmall,
                                                color =
                                                    if (isSelected) {
                                                        scheme.onPrimaryContainer.copy(alpha = 0.8f)
                                                    } else {
                                                        scheme.onSurfaceVariant
                                                    },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClassroomRoomRow(
    room: ClassroomRoom,
    roomOccupancies: List<ClassroomOccupancy>,
    hasOccupancyData: Boolean,
    loading: Boolean,
    targetPeriods: Set<Int>,
    shape: Shape = MaterialTheme.shapes.large,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val status =
        remember(roomOccupancies, hasOccupancyData, targetPeriods) {
            if (!hasOccupancyData) {
                null
            } else {
                ClassroomGridHelper.roomStatus(roomOccupancies, targetPeriods)
            }
        }
    val availability =
        remember(roomOccupancies, hasOccupancyData) {
            if (!hasOccupancyData) {
                emptyMap()
            } else {
                ClassroomGridHelper.roomDayAvailability(roomOccupancies)
            }
        }
    val freeRatio =
        remember(availability, hasOccupancyData, targetPeriods) {
            if (!hasOccupancyData) {
                0f
            } else {
                val scopedPeriods =
                    if (targetPeriods.isEmpty()) {
                        (1..12).toList()
                    } else {
                        targetPeriods.filter { it in 1..12 }
                    }
                if (scopedPeriods.isEmpty()) {
                    1f
                } else {
                    scopedPeriods.count { availability[it] == null }.toFloat() / scopedPeriods.size
                }
            }
        }
    val (statusText, statusBg, statusFg) =
        when (status) {
            null -> {
                Triple(
                    stringResource(if (loading) R.string.classroom_status_loading else R.string.classroom_status_unknown),
                    scheme.surfaceContainerHigh,
                    scheme.onSurfaceVariant,
                )
            }

            ClassroomGridHelper.RoomStatus.ALL_FREE -> {
                Triple(
                    stringResource(
                        if (targetPeriods.isNotEmpty()) {
                            R.string.classroom_status_period_free
                        } else {
                            R.string.classroom_status_all_free
                        },
                    ),
                    scheme.primaryContainer,
                    scheme.onPrimaryContainer,
                )
            }

            ClassroomGridHelper.RoomStatus.PARTIAL_FREE -> {
                val tint =
                    androidx.compose.ui.graphics.lerp(
                        scheme.surfaceContainerHighest,
                        scheme.primaryContainer,
                        (freeRatio * 0.85f).coerceIn(0.15f, 0.85f),
                    )
                Triple(
                    stringResource(R.string.classroom_status_partial_free),
                    tint,
                    if (freeRatio >= 0.4f) scheme.onPrimaryContainer else scheme.onSurface,
                )
            }

            ClassroomGridHelper.RoomStatus.BUSY -> {
                Triple(
                    stringResource(R.string.classroom_status_busy),
                    scheme.surfaceContainerHighest,
                    scheme.onSurfaceVariant,
                )
            }
        }
    val captionStyle =
        remember {
            androidx.compose.ui.text
                .TextStyle(fontSize = 10.sp, fontFeatureSettings = "tnum")
        }

    MintCard(
        modifier = modifier.fillMaxWidth(),
        color = scheme.surfaceContainerLow,
        shape = shape,
        onClick = onClick,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                room.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            room.capacity?.let { cap ->
                Text(
                    stringResource(R.string.classroom_capacity_seats, cap),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                )
            }
            Tag(
                text = statusText,
                bg = statusBg,
                fg = statusFg,
            )
        }

        Spacer(Modifier.height(10.dp))

        // 12-period day availability strip (grouped 1-4, 5-9, 10-12)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (p in 1..12) {
                val barColor =
                    if (!hasOccupancyData) {
                        scheme.surfaceContainerHighest.copy(alpha = 0.7f)
                    } else {
                        when (availability[p]) {
                            null -> scheme.primaryContainer.copy(alpha = 0.75f)
                            OccupancyType.COURSE -> scheme.onSurfaceVariant.copy(alpha = 0.28f)
                            OccupancyType.BORROWED -> scheme.secondary.copy(alpha = 0.50f)
                            OccupancyType.EXAM -> scheme.tertiary.copy(alpha = 0.50f)
                            OccupancyType.LOCKED -> scheme.error.copy(alpha = 0.45f)
                            OccupancyType.OTHER -> scheme.outline.copy(alpha = 0.35f)
                        }
                    }
                val highlighted = p in targetPeriods
                val highlightColor = if (hasOccupancyData && availability[p] != null) scheme.error else scheme.primary
                Box(
                    Modifier
                        .weight(1f)
                        .height(7.dp)
                        .clip(RoundedCornerShape(3.5.dp))
                        .background(barColor)
                        .then(
                            if (highlighted) {
                                // ui-lint-ok: highlighted period indicator
                                Modifier.border(1.dp, highlightColor, RoundedCornerShape(3.5.dp))
                            } else {
                                Modifier
                            },
                        ),
                )
                if (p == 4 || p == 9) {
                    Spacer(Modifier.width(4.dp))
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        Row(Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.classroom_timeline_morning),
                style = captionStyle,
                color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(4f),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.classroom_timeline_afternoon),
                style = captionStyle,
                color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(5f),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.classroom_timeline_evening),
                style = captionStyle,
                color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(3f),
            )
        }
    }
}

@Composable
private fun ClassroomRoomScheduleView(
    building: ClassroomBuilding,
    room: ClassroomRoom,
    periods: List<PeriodTime>,
    week: Int,
    maxWeeks: Int,
    weekStartFor: (Int) -> LocalDate,
    today: LocalDate,
    snap: Snapshot,
    occupancyForWeek: (LocalDate) -> Map<LocalDate, List<ClassroomOccupancy>>,
    error: String?,
    errorKind: JxfwException.Kind?,
    overlayPersonal: Boolean,
    onToggleOverlay: () -> Unit,
    onWeekChange: (Int) -> Unit,
    onRetry: () -> Unit,
    onOpenJxfw: () -> Unit,
    onStartCaptcha: () -> Unit,
    onTapOccupancy: (ClassroomOccupancy) -> Unit,
    onSelectBox: (
        boxWeekStart: LocalDate,
        days: IntRange,
        firstPeriod: Int,
        lastPeriod: Int,
        occByDay: Map<Int, List<ClassroomOccupancy>>,
        personalByDay: Map<Int, Set<Int>>,
    ) -> Unit,
) {
    val ctx = LocalContext.current
    val reduce = reduceMotion()
    val pageCount = maxWeeks.coerceAtLeast(1)
    val pager = rememberPagerState(initialPage = (week - 1).coerceIn(0, pageCount - 1), pageCount = { pageCount })
    val scroll = rememberScrollState()

    LaunchedEffect(week, reduce) {
        val target = (week - 1).coerceIn(0, pageCount - 1)
        if (pager.currentPage != target && !pager.isScrollInProgress) {
            if (reduce) pager.scrollToPage(target) else pager.animateScrollToPage(target)
        }
    }
    LaunchedEffect(pager.settledPage) {
        val settledWeek = pager.settledPage + 1
        if (settledWeek != week) {
            onWeekChange(settledWeek)
        }
    }

    val currentWeekStart = weekStartFor(week)
    val currentWeekEnd = currentWeekStart.plusDays(6)

    val resources = LocalResources.current
    val density = LocalDensity.current
    val windowWidthPx = LocalWindowInfo.current.containerSize.width
    val fallbackWidth =
        with(density) {
            val widthPx = if (windowWidthPx > 0) windowWidthPx else resources.displayMetrics.widthPixels
            widthPx.coerceAtLeast(0).toDp()
        }
    var measuredWidthPx by remember { mutableIntStateOf(0) }
    val gridWidth = if (measuredWidthPx > 0) with(density) { measuredWidthPx.toDp() } else fallbackWidth

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompactWeekCapsule(
                week = week,
                label =
                    stringResource(
                        R.string.classroom_week_capsule_range,
                        week,
                        currentWeekStart.monthValue,
                        currentWeekStart.dayOfMonth,
                        currentWeekEnd.monthValue,
                        currentWeekEnd.dayOfMonth,
                    ),
                canPrev = week > 1,
                canNext = week < maxWeeks,
                onPrev = { onWeekChange(week - 1) },
                onNext = { onWeekChange(week + 1) },
                modifier = Modifier.weight(1f),
            )
            InlineTabItem(
                label = stringResource(R.string.classroom_overlay_personal),
                selected = overlayPersonal,
                role = Role.Checkbox,
                onClick = onToggleOverlay,
            )
        }

        if (error != null) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                ClassroomErrorBanner(
                    error = error,
                    errorKind = errorKind,
                    onRetry = onRetry,
                    onOpenJxfw = onOpenJxfw,
                    onStartCaptcha = onStartCaptcha,
                )
            }
        }

        Text(
            stringResource(R.string.classroom_grid_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )

        HorizontalPager(
            state = pager,
            beyondViewportPageCount = 1,
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { measuredWidthPx = it.width },
        ) { page ->
            val pageWeek = page + 1
            val pageWeekStart = remember(pageWeek) { weekStartFor(pageWeek) }
            val pageWeekOccupancy = occupancyForWeek(pageWeekStart)
            val occByDay =
                remember(pageWeekOccupancy, room.code, pageWeekStart) {
                    (1..7).associateWith { dow ->
                        val date = pageWeekStart.plusDays((dow - 1).toLong())
                        pageWeekOccupancy[date].orEmpty().filter { it.roomCode == room.code }
                    }
                }
            val personalItems =
                remember(snap, pageWeek, pageWeekStart, periods) {
                    ClassroomGridHelper.personalOverlayForWeek(snap, pageWeek, pageWeekStart, periods)
                }
            val personalBusyByDay =
                remember(personalItems, overlayPersonal) {
                    if (!overlayPersonal) {
                        emptyMap()
                    } else {
                        personalItems
                            .groupBy { it.dayOfWeek }
                            .mapValues { (_, list) ->
                                list.flatMapTo(HashSet()) { it.startPeriod..it.endPeriod }
                            }
                    }
                }

            ClassroomWeekGrid(
                periods = periods,
                weekStart = pageWeekStart,
                today = today,
                occByDay = occByDay,
                personalItems = personalItems,
                showPersonalOverlay = overlayPersonal,
                gridWidth = gridWidth,
                scroll = scroll,
                modifier = Modifier.fillMaxSize(),
                onTapOccupancy = onTapOccupancy,
                onSelectBox = { days, firstP, lastP ->
                    onSelectBox(pageWeekStart, days, firstP, lastP, occByDay, personalBusyByDay)
                },
            )
        }
    }
}

@Composable
private fun ClassroomWeekGrid(
    periods: List<PeriodTime>,
    weekStart: LocalDate,
    today: LocalDate,
    occByDay: Map<Int, List<ClassroomOccupancy>>,
    personalItems: List<PersonalOverlayItem>,
    showPersonalOverlay: Boolean,
    gridWidth: Dp,
    scroll: androidx.compose.foundation.ScrollState,
    modifier: Modifier = Modifier,
    onTapOccupancy: (ClassroomOccupancy) -> Unit,
    onSelectBox: (days: IntRange, firstPeriod: Int, lastPeriod: Int) -> Unit,
) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val localDensity = LocalDensity.current
    val fontScale = localDensity.fontScale.coerceIn(1f, 1.35f)
    val rowH = 54.dp * fontScale
    val groupGap = 10.dp
    val timeColW = 36.dp * fontScale
    val colW = (gridWidth - timeColW) / 7
    val n = periods.size
    val boundaries = remember(n) { ClassroomGridHelper.groupBoundaries(n) }
    val totalH = ClassroomGridHelper.calcPeriodTop(n, n, rowH, groupGap) + rowH

    val scheme = MaterialTheme.colorScheme
    val outline = scheme.outlineVariant
    val primaryContainer = scheme.primaryContainer
    val onPrimaryContainer = scheme.onPrimaryContainer
    val color = scheme.onSurface
    val variantColor = scheme.onSurfaceVariant
    val typography = MaterialTheme.typography
    val labelStyle = typography.labelMedium
    val bodySmall = typography.bodySmall
    val labelSmall = typography.labelSmall
    val headerDateStyle = remember(bodySmall) { bodySmall.copy(fontSize = 10.sp, fontFeatureSettings = "tnum") }
    val timeStyle = remember(labelSmall) { labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp, fontFeatureSettings = "tnum") }
    val blockTitleStyle = remember(labelSmall) { labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp, letterSpacing = 0.sp) }
    val blockSubStyle = remember(labelSmall) { labelSmall.copy(fontSize = 9.5.sp, lineHeight = 11.sp, letterSpacing = 0.sp) }
    val weekdayShorts = remember(ctx) { (1..7).map { ctx.weekdayShort(it) } }

    val currentOnSelectBox by rememberUpdatedState(onSelectBox)
    val currentOccByDay by rememberUpdatedState(occByDay)

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = timeColW)) {
            for (d in 1..7) {
                val date = weekStart.plusDays((d - 1).toLong())
                val isToday = date == today
                val dayTextColor = if (isToday) onPrimaryContainer else variantColor
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .padding(2.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isToday) primaryContainer else Color.Transparent),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(weekdayShorts[d - 1], style = labelStyle, color = dayTextColor)
                    Text("${date.monthValue}/${date.dayOfMonth}", style = headerDateStyle, color = dayTextColor)
                }
            }
        }

        Box(
            Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            var box by remember { mutableStateOf<ClassroomBoxSel?>(null) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(totalH)
                    .drawBehind {
                        val startX = timeColW.toPx()
                        val lineW = (size.width - startX).coerceAtLeast(0f)
                        val slotLineH = 0.5.dp.toPx()
                        val groupLineH = 1.dp.toPx()
                        val slotLineColor = outline.copy(alpha = 0.25f)
                        val groupLineColor = outline.copy(alpha = 0.65f)
                        for (p in 1 until n) {
                            if (p !in boundaries) {
                                val y = (ClassroomGridHelper.calcPeriodTop(p, n, rowH, groupGap) + rowH).toPx()
                                drawRect(
                                    color = slotLineColor,
                                    topLeft = Offset(startX, y),
                                    size = Size(lineW, slotLineH),
                                )
                            }
                        }
                        boundaries.forEach { b ->
                            val y = (ClassroomGridHelper.calcPeriodTop(b, n, rowH, groupGap) + rowH + groupGap / 2).toPx()
                            drawRect(
                                color = groupLineColor,
                                topLeft = Offset(startX, y),
                                size = Size(lineW, groupLineH),
                            )
                        }
                    }.pointerInput(n, timeColW, rowH) {
                        val timeColPx = timeColW.toPx()
                        val colPx = (size.width - timeColPx) / 7f
                        val rowPx = rowH.toPx()

                        fun colOf(x: Float): Int = (((x - timeColPx) / colPx).toInt().coerceIn(0, 6)) + 1

                        fun slotOf(y: Float): Int {
                            for (p in 1..n) {
                                val top = (rowH.value * (p - 1) + groupGap.value * boundaries.count { p > it }) * density
                                if (y < top + rowPx) return p
                            }
                            return n
                        }

                        detectTapGestures(
                            onTap = { off ->
                                if (box == null && off.x >= timeColPx) {
                                    val d = colOf(off.x)
                                    val p = slotOf(off.y)
                                    val occupied = currentOccByDay[d].orEmpty().any { p in it.periods }
                                    if (!occupied) {
                                        currentOnSelectBox(d..d, p, p)
                                    }
                                }
                            },
                        )
                    }.pointerInput(n, timeColW, rowH) {
                        val timeColPx = timeColW.toPx()
                        val colPx = (size.width - timeColPx) / 7f
                        val rowPx = rowH.toPx()

                        fun colOf(x: Float): Int = (((x - timeColPx) / colPx).toInt().coerceIn(0, 6)) + 1

                        fun slotOf(y: Float): Int {
                            for (p in 1..n) {
                                val top = (rowH.value * (p - 1) + groupGap.value * boundaries.count { p > it }) * density
                                if (y < top + rowPx) return p
                            }
                            return n
                        }

                        var anchorDay = 1
                        var anchorSlot = 1
                        detectDragGesturesAfterLongPress(
                            onDragStart = { off ->
                                if (off.x >= timeColPx) {
                                    anchorDay = colOf(off.x)
                                    anchorSlot = slotOf(off.y)
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    box = ClassroomBoxSel(anchorDay, anchorDay, anchorSlot, anchorSlot)
                                }
                            },
                            onDrag = { change, _ ->
                                val b = box ?: return@detectDragGesturesAfterLongPress
                                change.consume()
                                val d = colOf(change.position.x)
                                val e = slotOf(change.position.y).coerceIn(1, n)
                                val first = minOf(anchorSlot, e)
                                val last = maxOf(anchorSlot, e)
                                if (d != b.day2 || first != b.first || last != b.last) {
                                    box = b.copy(day2 = d, first = first, last = last)
                                }
                            },
                            onDragEnd = {
                                box?.let { b ->
                                    currentOnSelectBox(minOf(b.day1, b.day2)..maxOf(b.day1, b.day2), b.first, b.last)
                                }
                                box = null
                            },
                            onDragCancel = { box = null },
                        )
                    },
            ) {
                val periodLabels =
                    remember(periods, timeStyle, labelStyle, color, variantColor) {
                        periods.map { p ->
                            buildAnnotatedString {
                                withStyle(
                                    SpanStyle(
                                        fontSize = labelStyle.fontSize,
                                        fontWeight = FontWeight.Bold,
                                        color = color,
                                    ),
                                ) {
                                    append("${p.index}\n")
                                }
                                withStyle(
                                    SpanStyle(
                                        fontSize = timeStyle.fontSize,
                                        color = variantColor,
                                        fontFeatureSettings = "tnum",
                                    ),
                                ) {
                                    append("${p.start.hm()}\n${p.end.hm()}")
                                }
                            }
                        }
                    }
                periods.forEachIndexed { i, p ->
                    Text(
                        text = periodLabels[i],
                        modifier =
                            Modifier
                                .absoluteOffset(0.dp, ClassroomGridHelper.calcPeriodTop(p.index, n, rowH, groupGap) + 4.dp)
                                .width(timeColW),
                        style = timeStyle,
                        textAlign = TextAlign.Center,
                    )
                }

                // Overlaid personal courses & tasks when room itself is free in those periods
                val reduce = reduceMotion()
                val overlayFadeInSpec = MintTheme.effects<Float>()
                val overlayScaleInSpec = MintTheme.spec<Float>()
                val overlayFadeOutSpec = MintTheme.fastEffects<Float>()
                val overlayScaleOutSpec = MintTheme.press<Float>()
                androidx.compose.animation.AnimatedVisibility(
                    visible = showPersonalOverlay && personalItems.isNotEmpty(),
                    enter =
                        if (reduce) {
                            fadeIn(snap())
                        } else {
                            fadeIn(overlayFadeInSpec) + scaleIn(overlayScaleInSpec, initialScale = 0.96f)
                        },
                    exit =
                        if (reduce) {
                            fadeOut(snap())
                        } else {
                            fadeOut(overlayFadeOutSpec) + scaleOut(overlayScaleOutSpec, targetScale = 0.96f)
                        },
                ) {
                    Box(Modifier.fillMaxSize()) {
                        personalItems.forEach { item ->
                            val roomOccs = occByDay[item.dayOfWeek].orEmpty()
                            val overlapsRoom = roomOccs.any { occ -> occ.periods.any { it in item.startPeriod..item.endPeriod } }
                            if (!overlapsRoom) {
                                val sp = item.startPeriod.coerceIn(1, n)
                                val ep = item.endPeriod.coerceIn(sp, n)
                                val top = ClassroomGridHelper.calcPeriodTop(sp, n, rowH, groupGap) + 2.dp
                                val bottom = ClassroomGridHelper.calcPeriodTop(ep, n, rowH, groupGap) + rowH - 2.dp
                                Box(
                                    Modifier
                                        .absoluteOffset(timeColW + colW * (item.dayOfWeek - 1) + 1.5.dp, top)
                                        .width(colW - 3.dp)
                                        .height(bottom - top)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(scheme.surfaceContainerHighest.copy(alpha = 0.88f))
                                        .padding(4.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.classroom_personal_prefix, item.title),
                                        style = blockSubStyle,
                                        color = variantColor,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                // Classroom occupancy blocks
                occByDay.forEach { (dow, occs) ->
                    occs.forEach { occ ->
                        val p1 = occ.periods.minOrNull()?.coerceIn(1, n) ?: return@forEach
                        val p2 = occ.periods.maxOrNull()?.coerceIn(p1, n) ?: return@forEach
                        val top = ClassroomGridHelper.calcPeriodTop(p1, n, rowH, groupGap) + 2.dp
                        val bottom = ClassroomGridHelper.calcPeriodTop(p2, n, rowH, groupGap) + rowH - 2.dp
                        val (bg, fg, badgeRes) = occupancyColorsAndBadge(occ.type)
                        val title = occ.courseName.ifBlank { occ.note.ifBlank { stringResource(R.string.classroom_unnamed_occupancy) } }
                        val cleanedTeacher = remember(occ.teacher) { ClassroomGridHelper.cleanTeacherLabel(occ.teacher) }
                        Column(
                            Modifier
                                .absoluteOffset(timeColW + colW * (dow - 1) + 1.5.dp, top)
                                .width(colW - 3.dp)
                                .height(bottom - top)
                                .clip(RoundedCornerShape(12.dp))
                                .background(bg)
                                .mintClickable(pressedScale = 0.96f) { onTapOccupancy(occ) }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    stringResource(badgeRes),
                                    style = blockSubStyle,
                                    fontWeight = FontWeight.Bold,
                                    color = fg,
                                    modifier =
                                        Modifier
                                            .clip(CircleShape)
                                            .background(fg.copy(alpha = 0.14f))
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                    maxLines = 1,
                                )
                            }
                            Text(
                                title,
                                style = blockTitleStyle,
                                fontWeight = FontWeight.Medium,
                                color = fg,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (cleanedTeacher.isNotBlank()) {
                                Text(
                                    cleanedTeacher,
                                    style = blockSubStyle,
                                    color = fg.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // BoxSel highlight + floating time preview badge positioned via IntOffset
                var lastBox by remember { mutableStateOf<ClassroomBoxSel?>(null) }
                var wasActive by remember { mutableStateOf(false) }
                val boxVisible = box != null
                val boxAlpha by animateFloatAsState(
                    if (boxVisible) 1f else 0f,
                    MintTheme.fastEffects(),
                    label = "classroom-box-alpha",
                )
                val boxScale by animateFloatAsState(
                    if (boxVisible) 1f else 0.94f,
                    MintTheme.press(),
                    label = "classroom-box-scale",
                )
                val animLeft = remember { Animatable(0f) }
                val animTop = remember { Animatable(0f) }
                val animWidth = remember { Animatable(0f) }
                val animHeight = remember { Animatable(0f) }
                val boxSpringSpec = MintTheme.press<Float>()

                LaunchedEffect(box, colW, rowH) {
                    val b = box
                    if (b == null) {
                        wasActive = false
                        return@LaunchedEffect
                    }
                    val d1 = minOf(b.day1, b.day2)
                    val d2 = maxOf(b.day1, b.day2)
                    val top = ClassroomGridHelper.calcPeriodTop(b.first, n, rowH, groupGap) + 2.dp
                    val bottom = ClassroomGridHelper.calcPeriodTop(b.last, n, rowH, groupGap) + rowH - 2.dp
                    val targetLeft = with(localDensity) { (timeColW + colW * (d1 - 1) + 1.5.dp).toPx() }
                    val targetTop = with(localDensity) { top.toPx() }
                    val targetWidth = with(localDensity) { (colW * (d2 - d1 + 1) - 3.dp).toPx() }
                    val targetHeight = with(localDensity) { (bottom - top).toPx() }
                    if (!wasActive) {
                        animLeft.snapTo(targetLeft)
                        animTop.snapTo(targetTop)
                        animWidth.snapTo(targetWidth)
                        animHeight.snapTo(targetHeight)
                        wasActive = true
                        lastBox = b
                    } else {
                        lastBox = b
                        launch { animLeft.animateTo(targetLeft, boxSpringSpec) }
                        launch { animTop.animateTo(targetTop, boxSpringSpec) }
                        launch { animWidth.animateTo(targetWidth, boxSpringSpec) }
                        launch { animHeight.animateTo(targetHeight, boxSpringSpec) }
                    }
                }
                LaunchedEffect(boxVisible, boxAlpha) {
                    if (!boxVisible && boxAlpha == 0f) {
                        lastBox = null
                    }
                }

                val activeBox = box ?: lastBox
                if (activeBox != null && (boxVisible || boxAlpha > 0.001f)) {
                    val b = activeBox
                    val d1 = minOf(b.day1, b.day2)
                    val d2 = maxOf(b.day1, b.day2)

                    Box(
                        Modifier
                            .offset { IntOffset(animLeft.value.roundToInt(), animTop.value.roundToInt()) }
                            .layout { measurable, _ ->
                                val w = animWidth.value.roundToInt().coerceAtLeast(0)
                                val h = animHeight.value.roundToInt().coerceAtLeast(0)
                                val placeable = measurable.measure(Constraints.fixed(w, h))
                                layout(w, h) { placeable.place(0, 0) }
                            }.graphicsLayer {
                                alpha = boxAlpha
                                scaleX = boxScale
                                scaleY = boxScale
                            }.clip(RoundedCornerShape(14.dp))
                            .background(scheme.primary.copy(alpha = 0.28f))
                            // ui-lint-ok: drag selection outline
                            .border(2.dp, scheme.primary, RoundedCornerShape(14.dp)),
                    )

                    val startP = periods.firstOrNull { it.index == b.first }
                    val endP = periods.firstOrNull { it.index == b.last }
                    if (startP != null && endP != null) {
                        val periodStr = if (b.first == b.last) "${b.first}" else "${b.first}–${b.last}"
                        val badgeText =
                            if (d1 == d2) {
                                stringResource(
                                    R.string.classroom_box_preview_single,
                                    weekdayShorts[d1 - 1],
                                    periodStr,
                                    startP.start.hm(),
                                    endP.end.hm(),
                                )
                            } else {
                                stringResource(
                                    R.string.classroom_box_preview_multi,
                                    weekdayShorts[d1 - 1],
                                    weekdayShorts[d2 - 1],
                                    periodStr,
                                    startP.start.hm(),
                                    endP.end.hm(),
                                )
                            }
                        val gridWPx = with(localDensity) { gridWidth.toPx() }.roundToInt()
                        val timeColPx = with(localDensity) { timeColW.toPx() }.roundToInt()
                        val gapPx = with(localDensity) { 6.dp.toPx() }.roundToInt()
                        var badgeW by remember { mutableIntStateOf(0) }
                        var badgeH by remember { mutableIntStateOf(0) }

                        Surface(
                            shape = CircleShape,
                            color = scheme.primary,
                            shadowElevation = 0.dp,
                            modifier =
                                Modifier
                                    .offset {
                                        val boxX = animLeft.value.roundToInt()
                                        val boxY = animTop.value.roundToInt()
                                        val boxW = animWidth.value.roundToInt()
                                        val boxH = animHeight.value.roundToInt()
                                        val badgeX =
                                            (boxX + (boxW - badgeW) / 2)
                                                .coerceIn(timeColPx, (gridWPx - badgeW).coerceAtLeast(timeColPx))
                                        val badgeY =
                                            if (b.first > 1 && boxY - badgeH - gapPx >= 0) {
                                                boxY - badgeH - gapPx
                                            } else {
                                                boxY + boxH + gapPx
                                            }
                                        IntOffset(badgeX, badgeY)
                                    }.graphicsLayer {
                                        alpha = boxAlpha
                                        scaleX = boxScale
                                        scaleY = boxScale
                                    }.onSizeChanged {
                                        badgeW = it.width
                                        badgeH = it.height
                                    },
                        ) {
                            Text(
                                badgeText,
                                style = labelSmall.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onPrimary,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun occupancyColorsAndBadge(type: OccupancyType): Triple<Color, Color, Int> {
    val scheme = MaterialTheme.colorScheme
    return when (type) {
        OccupancyType.COURSE -> Triple(scheme.primaryContainer.copy(alpha = 0.85f), scheme.onPrimaryContainer, R.string.classroom_badge_course)
        OccupancyType.BORROWED -> Triple(scheme.secondaryContainer.copy(alpha = 0.85f), scheme.onSecondaryContainer, R.string.classroom_badge_borrowed)
        OccupancyType.EXAM -> Triple(scheme.tertiaryContainer.copy(alpha = 0.85f), scheme.onTertiaryContainer, R.string.classroom_badge_exam)
        OccupancyType.LOCKED -> Triple(scheme.errorContainer.copy(alpha = 0.85f), scheme.onErrorContainer, R.string.classroom_badge_locked)
        OccupancyType.OTHER -> Triple(scheme.surfaceContainerHigh, scheme.onSurfaceVariant, R.string.classroom_badge_other)
    }
}

@Composable
private fun ClassroomErrorBanner(
    error: String,
    errorKind: JxfwException.Kind?,
    onRetry: () -> Unit,
    onOpenJxfw: () -> Unit,
    onStartCaptcha: (() -> Unit)? = null,
) {
    val app = LocalApp.current
    val nav = LocalNav.current
    JxfwErrorBanner(
        kind = errorKind,
        raw = error,
        source = "Classroom",
        onRetry = onRetry,
        retryLabel = stringResource(R.string.classroom_retry),
        onOpenJxfw = onOpenJxfw,
        reloginLabel = stringResource(R.string.grades_relogin_jxfw),
        onStartCaptcha = onStartCaptcha,
        onPortalSelfCheck = {
            app.portalChecker.requestAutoCheckOnNextOpen()
            nav.push(Route.Reliability)
        },
    )
}

@Composable
private fun ClassroomOccupancyDialog(
    occ: ClassroomOccupancy,
    periods: List<PeriodTime>,
    onDismiss: () -> Unit,
) {
    val (bg, fg, _) = occupancyColorsAndBadge(occ.type)
    val typeLabelRes =
        when (occ.type) {
            OccupancyType.COURSE -> R.string.classroom_type_course
            OccupancyType.BORROWED -> R.string.classroom_type_borrowed
            OccupancyType.LOCKED -> R.string.classroom_type_locked
            OccupancyType.EXAM -> R.string.classroom_type_exam
            OccupancyType.OTHER -> R.string.classroom_type_other
        }
    val periodRangeStr = ClassroomGridHelper.formatPeriodRange(occ.periods)
    val startT = occ.periods.minOrNull()?.let { p -> periods.firstOrNull { it.index == p }?.start }
    val endT = occ.periods.maxOrNull()?.let { p -> periods.firstOrNull { it.index == p }?.end }
    val periodLine =
        if (startT != null && endT != null) {
            stringResource(R.string.classroom_detail_periods, periodRangeStr, startT.hm(), endT.hm())
        } else {
            stringResource(R.string.classroom_detail_periods_only, periodRangeStr)
        }
    val title = occ.courseName.ifBlank { occ.note.ifBlank { stringResource(typeLabelRes) } }

    MintAlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Tag(text = stringResource(typeLabelRes), bg = bg, fg = fg)
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (periodRangeStr.isNotEmpty()) {
                    Text(
                        periodLine,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    )
                }
                if (occ.teacher.isNotBlank()) {
                    Text(
                        stringResource(R.string.classroom_detail_teacher, occ.teacher),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (occ.className.isNotBlank()) {
                    Text(
                        stringResource(R.string.classroom_detail_class, occ.className),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (occ.note.isNotBlank() && occ.note != title) {
                    Text(
                        stringResource(R.string.classroom_detail_note, occ.note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.classroom_detail_close))
            }
        },
    )
}
