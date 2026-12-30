package app.goke.ui.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.agenda.CellKind
import app.goke.core.agenda.TimetableCell
import app.goke.core.agenda.TimetableDiff
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.recurrence.CourseExpander
import app.goke.core.time.SemesterCalendar
import app.goke.data.TimetableCardStyle
import app.goke.data.WallpaperScaleMode
import app.goke.ui.LocalApp
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TimetableWallpaperLayer
import app.goke.ui.components.clearTimetableWallpaper
import app.goke.ui.components.extractWallpaperSeedColorFromFile
import app.goke.ui.components.importTimetableWallpaper
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberTimetableWallpaper
import app.goke.ui.icons.DeleteOutline
import app.goke.ui.icons.RestartAlt
import app.goke.ui.icons.Tune
import app.goke.ui.liveSnapshot
import app.goke.ui.settingsState
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt
import app.goke.ui.icons.Image as ImageIcon

private data class StudioPreviewData(
    val semester: Semester,
    val calendar: SemesterCalendar,
    val periods: List<PeriodTime>,
    val week: Int,
    val currentWeek: Int,
    val today: LocalDate,
    val cells: List<TimetableCell>,
    val otherWeekCourses: List<Course>,
    val isSample: Boolean,
)

private val StudioTabLabels =
    listOf(
        0 to R.string.timetable_style_tab_background,
        1 to R.string.timetable_style_tab_card,
        2 to R.string.timetable_style_tab_layout,
        3 to R.string.timetable_style_tab_display,
    )

/**
 * 课表样式工作室（`Route.TimetableStyle`）。
 *
 * 复用透明全宽 [MintScreen] 骨架承接 `64.dp` 半透顶栏，底层铺设全屏 edge-to-edge 课表背景图预览、
 * 实时真课表网格与底部可收起抽屉式调节面板。
 */
@Composable
fun TimetableStyleScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val st = settingsState()
    val snap = liveSnapshot()
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    var draftStyle by remember { mutableStateOf(st.timetableCardStyle) }
    LaunchedEffect(st.timetableCardStyle) {
        draftStyle = st.timetableCardStyle
    }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var panelExpanded by rememberSaveable { mutableStateOf(true) }
    var adjustingWallpaper by remember { mutableStateOf(false) }
    var adjustDraft by remember { mutableStateOf(st.timetableCardStyle) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var showRemoveWallpaperConfirm by remember { mutableStateOf(false) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    val gridScroll = rememberScrollState()

    LaunchedEffect(adjustingWallpaper) {
        if (adjustingWallpaper) {
            showResetConfirm = false
            showRemoveWallpaperConfirm = false
        }
    }

    BackHandler(enabled = adjustingWallpaper) {
        adjustingWallpaper = false
    }

    fun persistStyle(next: TimetableCardStyle) {
        val normalized = next.normalized()
        draftStyle = normalized
        app.settings.update { it.copy(timetableCardStyle = normalized) }
    }

    val wallpaperPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val ts = importTimetableWallpaper(ctx, uri) ?: return@launch
                val seedColor = extractWallpaperSeedColorFromFile(ctx) ?: 0
                val normalized = draftStyle.resetWallpaperTransform().copy(wallpaperUpdatedAt = ts).normalized()
                draftStyle = normalized
                app.settings.update { it.copy(timetableCardStyle = normalized, wallpaperSeedColor = seedColor) }
            }
        }

    val today = remember { LocalDate.now() }
    val previewData =
        remember(snap, today, ctx) {
            val sem = snap.currentSemester
            val activeCourses =
                if (sem != null) {
                    snap.courses.filter { it.semesterId == sem.id && it.deletedAt == null }
                } else {
                    emptyList()
                }
            if (sem != null && activeCourses.isNotEmpty()) {
                val cal = SemesterCalendar(sem)
                val periods = sem.periods.sortedBy { it.index }
                val rawCurrentWeek = cal.weekOf(today)
                val clampedCurrent = rawCurrentWeek.coerceIn(1, sem.totalWeeks)
                val currentCells = TimetableDiff.week(snap, null, clampedCurrent)
                val previewWeek =
                    if (currentCells.isNotEmpty()) {
                        clampedCurrent
                    } else {
                        (1..sem.totalWeeks).firstOrNull { w -> TimetableDiff.week(snap, null, w).isNotEmpty() } ?: clampedCurrent
                    }
                val cells = if (previewWeek == clampedCurrent) currentCells else TimetableDiff.week(snap, null, previewWeek)
                val otherWeekCourses =
                    activeCourses.filter { c ->
                        previewWeek !in c.weeks &&
                            cells.none { cell ->
                                cell.occ.date.dayOfWeek.value == c.dayOfWeek &&
                                    cell.occ.startPeriod <= c.endPeriod &&
                                    cell.occ.endPeriod >= c.startPeriod
                            }
                    }
                StudioPreviewData(
                    semester = sem,
                    calendar = cal,
                    periods = periods,
                    week = previewWeek,
                    currentWeek = rawCurrentWeek,
                    today = today,
                    cells = cells,
                    otherWeekCourses = otherWeekCourses,
                    isSample = false,
                )
            } else {
                buildSampleTimetableData(ctx, today)
            }
        }

    val activeStyle = if (adjustingWallpaper) adjustDraft else draftStyle
    val showReset = !draftStyle.isDefault || draftStyle.hasWallpaper
    val topBarBg =
        if (activeStyle.hasWallpaper) {
            scheme.surface.copy(alpha = 0.78f)
        } else {
            Color.Transparent
        }

    Box(
        Modifier
            .fillMaxSize()
            .background(scheme.background)
            .onSizeChanged { rootSize = it },
    ) {
        TimetableWallpaperLayer(activeStyle)

        MintScreen(
            title =
                stringResource(
                    if (adjustingWallpaper) {
                        R.string.timetable_wallpaper_adjust_title
                    } else {
                        R.string.timetable_card_style
                    },
                ),
            onBack =
                if (adjustingWallpaper) {
                    { adjustingWallpaper = false }
                } else {
                    onBack
                },
            containerColor = Color.Transparent,
            topBarColor = topBarBg,
            maxContentWidth = Dp.Unspecified,
            navigationIcon = if (adjustingWallpaper) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
            navigationContentDescription =
                stringResource(
                    if (adjustingWallpaper) {
                        R.string.cancel
                    } else {
                        R.string.back
                    },
                ),
            actions = {
                if (adjustingWallpaper) {
                    if (adjustDraft.hasWallpaperTransform) {
                        IconButton(onClick = { adjustDraft = adjustDraft.resetWallpaperTransform() }) {
                            Icon(
                                Icons.Rounded.RestartAlt,
                                contentDescription = stringResource(R.string.reset_default),
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            persistStyle(adjustDraft)
                            adjustingWallpaper = false
                        },
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.padding(end = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.save),
                            style = typography.labelLarge,
                            maxLines = 1,
                        )
                    }
                } else {
                    Box(
                        Modifier
                            .padding(end = if (showReset) 2.dp else 8.dp)
                            .clip(CircleShape)
                            .background(scheme.surfaceContainerHigh.copy(alpha = 0.88f))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text =
                                if (previewData.isSample) {
                                    stringResource(R.string.timetable_style_sample_badge)
                                } else {
                                    stringResource(R.string.week_n, previewData.week)
                                },
                            style = typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (showReset) {
                        IconButton(onClick = { showResetConfirm = true }) {
                            Icon(
                                Icons.Rounded.RestartAlt,
                                contentDescription = stringResource(R.string.reset_default),
                            )
                        }
                    }
                }
            },
        ) {
            Column(Modifier.fillMaxSize()) {
                // 实时真课表网格（只读预览，支持纵向滚动；调整背景图时由手势层接管拖动与双指缩放）
                BoxWithConstraints(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    WeekGrid(
                        sem = previewData.semester,
                        cal = previewData.calendar,
                        week = previewData.week,
                        currentWeek = previewData.currentWeek,
                        today = previewData.today,
                        nowState = null,
                        cells = previewData.cells,
                        blocks = emptyList(),
                        defaultBlockMinutes = st.defaultBlockMinutes,
                        showTeacher = st.showTeacher,
                        showWeekend = st.showWeekend,
                        weekStartsMonday = st.weekStartsMonday,
                        gridWidth = maxWidth,
                        scroll = gridScroll,
                        periods = previewData.periods,
                        cardStyle = activeStyle,
                        showRoom = activeStyle.showRoom,
                        interactive = false,
                        bottomInset = 16.dp,
                        otherWeekCourses = previewData.otherWeekCourses,
                    )

                    if (adjustingWallpaper) {
                        val latestDraft by rememberUpdatedState(adjustDraft)
                        val latestRootSize by rememberUpdatedState(rootSize)
                        var overlaySize by remember { mutableStateOf(IntSize.Zero) }
                        Box(
                            Modifier
                                .fillMaxSize()
                                .onSizeChanged { overlaySize = it }
                                .pointerInput(Unit) {
                                    detectTransformGestures { centroid, pan, zoom, _ ->
                                        val rw = latestRootSize.width.toFloat().coerceAtLeast(1f)
                                        val rh = latestRootSize.height.toFloat().coerceAtLeast(1f)
                                        val cur = latestDraft
                                        val oldScale = cur.wallpaperScale
                                        val newScale =
                                            (oldScale * zoom).coerceIn(
                                                TimetableCardStyle.MIN_WALLPAPER_SCALE,
                                                TimetableCardStyle.MAX_WALLPAPER_SCALE,
                                            )
                                        val zoomFactor = if (oldScale > 0f) newScale / oldScale else 1f
                                        val oldTx = cur.wallpaperOffsetX * rw
                                        val oldTy = cur.wallpaperOffsetY * rh
                                        val cx = centroid.x - overlaySize.width / 2f
                                        val cy = centroid.y - overlaySize.height / 2f
                                        val newTx = (oldTx - cx) * zoomFactor + cx + pan.x
                                        val newTy = (oldTy - cy) * zoomFactor + cy + pan.y
                                        adjustDraft =
                                            cur.copy(
                                                wallpaperScale = newScale,
                                                wallpaperOffsetX =
                                                    (newTx / rw).coerceIn(
                                                        TimetableCardStyle.MIN_WALLPAPER_OFFSET,
                                                        TimetableCardStyle.MAX_WALLPAPER_OFFSET,
                                                    ),
                                                wallpaperOffsetY =
                                                    (newTy / rh).coerceIn(
                                                        TimetableCardStyle.MIN_WALLPAPER_OFFSET,
                                                        TimetableCardStyle.MAX_WALLPAPER_OFFSET,
                                                    ),
                                            )
                                    }
                                },
                        )
                    }
                }

                MintContentSwap(
                    targetState = adjustingWallpaper,
                    animateSize = true,
                    label = "timetable-style-bottom-panel",
                ) { isAdjusting ->
                    if (isAdjusting) {
                        WallpaperAdjustPanel(
                            adjustDraft = adjustDraft,
                            onChange = { adjustDraft = it },
                        )
                    } else {
                        // 底部可收起 Docked 面板（4 Tab：背景 / 卡片 / 排版 / 显示）
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                            color = if (activeStyle.hasWallpaper) scheme.surface.copy(alpha = 0.90f) else scheme.surfaceContainerLow,
                            tonalElevation = 3.dp,
                        ) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding(),
                            ) {
                                // 面板收起/展开把手
                                val togglePanelDesc =
                                    stringResource(
                                        if (panelExpanded) {
                                            R.string.timetable_style_collapse_panel
                                        } else {
                                            R.string.timetable_style_expand_panel
                                        },
                                    )
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .mintClickable(pressedScale = 0.98f, role = Role.Button) {
                                            panelExpanded = !panelExpanded
                                        }.semantics { contentDescription = togglePanelDesc }
                                        .padding(top = 10.dp, bottom = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier
                                            .width(36.dp)
                                            .height(4.dp)
                                            .clip(CircleShape)
                                            .background(scheme.onSurfaceVariant.copy(alpha = 0.4f)),
                                    )
                                }

                                // 4 个无框横排标签栏
                                InlineTabStrip(
                                    options = StudioTabLabels.map { (idx, labelRes) -> idx to stringResource(labelRes) },
                                    selected = selectedTab,
                                    onSelect = { index ->
                                        selectedTab = index
                                        if (!panelExpanded) panelExpanded = true
                                    },
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )

                                AnimatedVisibility(
                                    visible = panelExpanded,
                                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                                ) {
                                    MintContentSwap(
                                        targetState = selectedTab,
                                        animateSize = true,
                                        label = "timetable-style-tab",
                                    ) { activeTab ->
                                        Column(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            when (activeTab) {
                                                0 -> {
                                                    BackgroundTabContent(
                                                        draftStyle = draftStyle,
                                                        onDraftChange = { draftStyle = it },
                                                        onCommit = ::persistStyle,
                                                        onPickWallpaper = {
                                                            wallpaperPicker.launch(
                                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                                            )
                                                        },
                                                        onAdjustWallpaper = {
                                                            adjustDraft = draftStyle
                                                            adjustingWallpaper = true
                                                        },
                                                        onRemoveWallpaper = { showRemoveWallpaperConfirm = true },
                                                    )
                                                }

                                                1 -> {
                                                    CardTabContent(
                                                        draftStyle = draftStyle,
                                                        onDraftChange = { draftStyle = it },
                                                        onCommit = ::persistStyle,
                                                    )
                                                }

                                                2 -> {
                                                    LayoutTabContent(
                                                        draftStyle = draftStyle,
                                                        onDraftChange = { draftStyle = it },
                                                        onCommit = ::persistStyle,
                                                    )
                                                }

                                                else -> {
                                                    DisplayTabContent(
                                                        draftStyle = draftStyle,
                                                        showTeacher = st.showTeacher,
                                                        onCommitStyle = ::persistStyle,
                                                        onToggleTeacher = { enabled ->
                                                            app.settings.update { it.copy(showTeacher = enabled) }
                                                        },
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

        if (showResetConfirm) {
            ConfirmDialog(
                title = stringResource(R.string.timetable_style_reset_confirm_title),
                text =
                    stringResource(
                        if (draftStyle.hasWallpaper) {
                            R.string.timetable_style_reset_confirm_text_with_wallpaper
                        } else {
                            R.string.timetable_style_reset_confirm_text
                        },
                    ),
                confirm = stringResource(R.string.reset_default),
                danger = true,
                onConfirm = {
                    val hadWallpaper = draftStyle.hasWallpaper
                    val normalized = TimetableCardStyle.Default.normalized()
                    draftStyle = normalized
                    app.settings.update {
                        it.copy(
                            timetableCardStyle = normalized,
                            wallpaperSeedColor = if (hadWallpaper) 0 else it.wallpaperSeedColor,
                        )
                    }
                    if (hadWallpaper) {
                        scope.launch { clearTimetableWallpaper(ctx) }
                    }
                },
                onDismiss = { showResetConfirm = false },
            )
        }

        if (showRemoveWallpaperConfirm) {
            ConfirmDialog(
                title = stringResource(R.string.timetable_wallpaper_remove_confirm_title),
                text = stringResource(R.string.timetable_wallpaper_remove_confirm_text),
                confirm = stringResource(R.string.timetable_wallpaper_remove),
                danger = true,
                onConfirm = {
                    val normalized = draftStyle.resetWallpaperTransform().copy(wallpaperUpdatedAt = 0L).normalized()
                    draftStyle = normalized
                    app.settings.update { it.copy(timetableCardStyle = normalized, wallpaperSeedColor = 0) }
                    scope.launch { clearTimetableWallpaper(ctx) }
                },
                onDismiss = { showRemoveWallpaperConfirm = false },
            )
        }
    }
}

@Composable
private fun WallpaperAdjustPanel(
    adjustDraft: TimetableCardStyle,
    onChange: (TimetableCardStyle) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val modes =
        listOf(
            WallpaperScaleMode.CROP to R.string.timetable_wallpaper_mode_crop,
            WallpaperScaleMode.FIT to R.string.timetable_wallpaper_mode_fit,
            WallpaperScaleMode.STRETCH to R.string.timetable_wallpaper_mode_stretch,
        )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = scheme.surfaceContainerLow,
        tonalElevation = 3.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.timetable_wallpaper_adjust_hint),
                    style = typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(scheme.surfaceContainerHigh)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "${(adjustDraft.wallpaperScale * 100f).roundToInt()}%",
                        style = typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            SegmentedPill(
                options = modes.map { (mode, labelRes) -> mode to stringResource(labelRes) },
                selected = adjustDraft.wallpaperScaleMode,
                onSelect = { mode ->
                    onChange(
                        adjustDraft.copy(
                            wallpaperScaleMode = mode,
                            wallpaperScale = TimetableCardStyle.DEFAULT_WALLPAPER_SCALE,
                            wallpaperOffsetX = 0f,
                            wallpaperOffsetY = 0f,
                        ),
                    )
                },
            )
        }
    }
}

@Composable
private fun BackgroundTabContent(
    draftStyle: TimetableCardStyle,
    onDraftChange: (TimetableCardStyle) -> Unit,
    onCommit: (TimetableCardStyle) -> Unit,
    onPickWallpaper: () -> Unit,
    onAdjustWallpaper: () -> Unit,
    onRemoveWallpaper: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val wallpaperBitmap = rememberTimetableWallpaper(draftStyle.wallpaperUpdatedAt)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainer,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (wallpaperBitmap != null) {
                    Image(
                        bitmap = wallpaperBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier =
                            Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp)),
                    )
                } else {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(scheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ImageIcon,
                            contentDescription = null,
                            tint = scheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.timetable_wallpaper),
                        style = typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AnimatedVisibility(
                        visible = draftStyle.hasWallpaper,
                        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.fastEffects()),
                        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                    ) {
                        val modeLabel =
                            stringResource(
                                when (draftStyle.wallpaperScaleMode) {
                                    WallpaperScaleMode.CROP -> R.string.timetable_wallpaper_mode_crop
                                    WallpaperScaleMode.FIT -> R.string.timetable_wallpaper_mode_fit
                                    WallpaperScaleMode.STRETCH -> R.string.timetable_wallpaper_mode_stretch
                                },
                            )
                        Text(
                            text = "$modeLabel · ${(draftStyle.wallpaperScale * 100f).roundToInt()}%",
                            style = typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val reduce = LocalReduceMotion.current
                val actionFadeSpec = MintTheme.fastEffects<Float>()
                val actionSizeSpec = MintTheme.spec<IntSize>()
                AnimatedContent(
                    targetState = draftStyle.hasWallpaper,
                    transitionSpec = {
                        (fadeIn(actionFadeSpec) togetherWith fadeOut(actionFadeSpec)).using(
                            if (reduce) null else SizeTransform(clip = false) { _, _ -> actionSizeSpec },
                        )
                    },
                    label = "wallpaper-header-action",
                ) { hasWallpaper ->
                    if (hasWallpaper) {
                        IconButton(onClick = onRemoveWallpaper) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.timetable_wallpaper_remove),
                                tint = scheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onPickWallpaper,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.timetable_wallpaper_pick),
                                style = typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = draftStyle.hasWallpaper,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onAdjustWallpaper,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.timetable_wallpaper_adjust),
                            style = typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalButton(
                        onClick = onPickWallpaper,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = stringResource(R.string.timetable_wallpaper_change),
                            style = typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    AnimatedVisibility(
        visible = draftStyle.hasWallpaper,
        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
    ) {
        StudioSliderRow(
            label = stringResource(R.string.timetable_wallpaper_dim),
            valueText = "${(draftStyle.wallpaperDim * 100f).roundToInt()}%",
            value = draftStyle.wallpaperDim,
            valueRange = TimetableCardStyle.MIN_WALLPAPER_DIM..TimetableCardStyle.MAX_WALLPAPER_DIM,
            onValueChange = { onDraftChange(draftStyle.copy(wallpaperDim = it)) },
            onValueChangeFinished = { onCommit(draftStyle) },
        )
    }

    StudioSliderRow(
        label = stringResource(R.string.timetable_card_opacity),
        valueText = "${(draftStyle.cardOpacity * 100f).roundToInt()}%",
        value = draftStyle.cardOpacity,
        valueRange = TimetableCardStyle.MIN_CARD_OPACITY..TimetableCardStyle.MAX_CARD_OPACITY,
        onValueChange = { onDraftChange(draftStyle.copy(cardOpacity = it)) },
        onValueChangeFinished = { onCommit(draftStyle) },
    )
}

@Composable
private fun CardTabContent(
    draftStyle: TimetableCardStyle,
    onDraftChange: (TimetableCardStyle) -> Unit,
    onCommit: (TimetableCardStyle) -> Unit,
) {
    StudioSliderRow(
        label = stringResource(R.string.timetable_card_corner),
        valueText = "${draftStyle.cornerRadiusDp.roundToInt()}dp",
        value = draftStyle.cornerRadiusDp,
        valueRange = TimetableCardStyle.MIN_CORNER_RADIUS_DP..TimetableCardStyle.MAX_CORNER_RADIUS_DP,
        onValueChange = { onDraftChange(draftStyle.copy(cornerRadiusDp = it)) },
        onValueChangeFinished = { onCommit(draftStyle) },
    )
    StudioSliderRow(
        label = stringResource(R.string.timetable_card_inset),
        valueText = String.format(Locale.US, "%.1fdp", draftStyle.cardInsetDp),
        value = draftStyle.cardInsetDp,
        valueRange = TimetableCardStyle.MIN_CARD_INSET_DP..TimetableCardStyle.MAX_CARD_INSET_DP,
        onValueChange = { onDraftChange(draftStyle.copy(cardInsetDp = it)) },
        onValueChangeFinished = { onCommit(draftStyle) },
    )
    StudioSliderRow(
        label = stringResource(R.string.timetable_card_border_width),
        valueText =
            if (draftStyle.borderWidthDp < 0.1f) {
                stringResource(R.string.timetable_card_border_none)
            } else {
                String.format(Locale.US, "%.1fdp", draftStyle.borderWidthDp)
            },
        value = draftStyle.borderWidthDp,
        valueRange = TimetableCardStyle.MIN_BORDER_WIDTH_DP..TimetableCardStyle.MAX_BORDER_WIDTH_DP,
        onValueChange = { onDraftChange(draftStyle.copy(borderWidthDp = it)) },
        onValueChangeFinished = { onCommit(draftStyle) },
    )
}

@Composable
private fun LayoutTabContent(
    draftStyle: TimetableCardStyle,
    onDraftChange: (TimetableCardStyle) -> Unit,
    onCommit: (TimetableCardStyle) -> Unit,
) {
    StudioSliderRow(
        label = stringResource(R.string.timetable_card_row_height),
        valueText = "${draftStyle.rowHeightDp.roundToInt()}dp",
        value = draftStyle.rowHeightDp,
        valueRange = TimetableCardStyle.MIN_ROW_HEIGHT_DP..TimetableCardStyle.MAX_ROW_HEIGHT_DP,
        onValueChange = { onDraftChange(draftStyle.copy(rowHeightDp = it)) },
        onValueChangeFinished = { onCommit(draftStyle) },
    )
    StudioSliderRow(
        label = stringResource(R.string.timetable_card_font_scale),
        valueText = "${(draftStyle.fontScale * 100f).roundToInt()}%",
        value = draftStyle.fontScale,
        valueRange = TimetableCardStyle.MIN_FONT_SCALE..TimetableCardStyle.MAX_FONT_SCALE,
        onValueChange = { onDraftChange(draftStyle.copy(fontScale = it)) },
        onValueChangeFinished = { onCommit(draftStyle) },
    )
}

@Composable
private fun DisplayTabContent(
    draftStyle: TimetableCardStyle,
    showTeacher: Boolean,
    onCommitStyle: (TimetableCardStyle) -> Unit,
    onToggleTeacher: (Boolean) -> Unit,
) {
    ExpressiveGroup {
        item {
            SwitchRow(
                title = stringResource(R.string.timetable_show_room),
                checked = draftStyle.showRoom,
                onChange = { onCommitStyle(draftStyle.copy(showRoom = it)) },
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.show_teacher),
                checked = showTeacher,
                onChange = onToggleTeacher,
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.timetable_show_grid_lines),
                checked = draftStyle.showGridLines,
                onChange = { onCommitStyle(draftStyle.copy(showGridLines = it)) },
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.timetable_show_other_week),
                checked = draftStyle.showOtherWeekCourses,
                onChange = { onCommitStyle(draftStyle.copy(showOtherWeekCourses = it)) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val clamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val sliderState =
        remember(valueRange) {
            SliderState(value = clamped, trackRange = valueRange)
        }
    LaunchedEffect(clamped) {
        if (kotlin.math.abs(sliderState.value - clamped) > 0.0001f) {
            sliderState.value = clamped
        }
    }
    Column {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label,
                style = typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(scheme.primaryContainer.copy(alpha = 0.72f))
                    .padding(horizontal = 10.dp, vertical = 2.dp),
            ) {
                Text(
                    text = valueText,
                    style = typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Slider(
            state = sliderState,
            onValueChange = {
                sliderState.value = it
                onValueChange(it)
            },
            onValueChangeFinished = onValueChangeFinished,
        )
    }
}

private fun buildSampleTimetableData(
    ctx: Context,
    today: LocalDate,
): StudioPreviewData {
    val week1Monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val sem =
        Semester(
            id = "sample-sem",
            name = ctx.getString(R.string.timetable_style_sample_badge),
            week1Monday = week1Monday,
            totalWeeks = 16,
            periods = GdutPeriods.default,
            isCurrent = true,
        )
    val cal = SemesterCalendar(sem)
    val sampleWeek = 1
    val allWeeks = (1..16).toSet()
    val otherWeeks = setOf(2, 4, 6, 8)
    val courses =
        listOf(
            Course(
                id = "s1",
                semesterId = sem.id,
                name = ctx.getString(R.string.timetable_sample_course_1),
                teacher = ctx.getString(R.string.timetable_sample_teacher_1),
                room = ctx.getString(R.string.timetable_sample_room_1),
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = allWeeks,
                colorIndex = 0,
            ),
            Course(
                id = "s2",
                semesterId = sem.id,
                name = ctx.getString(R.string.timetable_sample_course_2),
                teacher = ctx.getString(R.string.timetable_sample_teacher_2),
                room = ctx.getString(R.string.timetable_sample_room_2),
                dayOfWeek = 1,
                startPeriod = 5,
                endPeriod = 7,
                weeks = allWeeks,
                colorIndex = 1,
            ),
            Course(
                id = "s3",
                semesterId = sem.id,
                name = ctx.getString(R.string.timetable_sample_course_3),
                teacher = ctx.getString(R.string.timetable_sample_teacher_3),
                room = ctx.getString(R.string.timetable_sample_room_3),
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = allWeeks,
                colorIndex = 2,
            ),
            Course(
                id = "s4",
                semesterId = sem.id,
                name = ctx.getString(R.string.timetable_sample_course_4),
                teacher = ctx.getString(R.string.timetable_sample_teacher_4),
                room = ctx.getString(R.string.timetable_sample_room_4),
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = allWeeks,
                colorIndex = 4,
            ),
            Course(
                id = "s5",
                semesterId = sem.id,
                name = ctx.getString(R.string.timetable_sample_course_5),
                teacher = ctx.getString(R.string.timetable_sample_teacher_5),
                room = ctx.getString(R.string.timetable_sample_room_5),
                dayOfWeek = 3,
                startPeriod = 1,
                endPeriod = 2,
                weeks = allWeeks,
                colorIndex = 3,
            ),
            Course(
                id = "s6",
                semesterId = sem.id,
                name = ctx.getString(R.string.timetable_sample_course_6),
                teacher = ctx.getString(R.string.timetable_sample_teacher_6),
                room = ctx.getString(R.string.timetable_sample_room_6),
                dayOfWeek = 4,
                startPeriod = 5,
                endPeriod = 6,
                weeks = allWeeks,
                colorIndex = 5,
            ),
            Course(
                id = "s7",
                semesterId = sem.id,
                name = ctx.getString(R.string.timetable_sample_course_7),
                teacher = ctx.getString(R.string.timetable_sample_teacher_7),
                room = ctx.getString(R.string.timetable_sample_room_7),
                dayOfWeek = 5,
                startPeriod = 1,
                endPeriod = 2,
                weeks = allWeeks,
                colorIndex = 6,
            ),
            // 非本周课程示例（周三 5–6 节，用于即时预览「显示非本周课程」开关）
            Course(
                id = "s8",
                semesterId = sem.id,
                name = ctx.getString(R.string.timetable_sample_course_other),
                teacher = ctx.getString(R.string.timetable_sample_teacher_1),
                room = ctx.getString(R.string.timetable_sample_room_other),
                dayOfWeek = 3,
                startPeriod = 5,
                endPeriod = 6,
                weeks = otherWeeks,
                colorIndex = 7,
            ),
        )
    val occs = CourseExpander.occurrences(sem, courses, emptyList(), cal.weekStart(sampleWeek), cal.weekEnd(sampleWeek))
    val cells = occs.map { TimetableCell(it, CellKind.NORMAL) }
    val otherWeek = courses.filter { sampleWeek !in it.weeks }
    return StudioPreviewData(
        semester = sem,
        calendar = cal,
        periods = sem.periods.sortedBy { it.index },
        week = sampleWeek,
        currentWeek = sampleWeek,
        today = today,
        cells = cells,
        otherWeekCourses = otherWeek,
        isSample = true,
    )
}
