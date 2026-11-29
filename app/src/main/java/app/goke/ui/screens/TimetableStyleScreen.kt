package app.goke.ui.screens

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import app.goke.ui.LocalApp
import app.goke.ui.components.LocalMintModalScope
import app.goke.ui.components.ProvideMintModalScope
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TimetableWallpaperLayer
import app.goke.ui.components.clearTimetableWallpaper
import app.goke.ui.components.importTimetableWallpaper
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberTimetableWallpaper
import app.goke.ui.icons.DeleteOutline
import app.goke.ui.icons.ExpandLess
import app.goke.ui.icons.ExpandMore
import app.goke.ui.icons.GridView
import app.goke.ui.icons.RestartAlt
import app.goke.ui.icons.SwapVert
import app.goke.ui.icons.Visibility
import app.goke.ui.liveSnapshot
import app.goke.ui.settingsState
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

private data class StudioTabItem(
    val labelRes: Int,
    val icon: ImageVector,
)

private val StudioTabs =
    listOf(
        StudioTabItem(R.string.timetable_style_tab_background, Icons.Rounded.ImageIcon),
        StudioTabItem(R.string.timetable_style_tab_card, Icons.Rounded.GridView),
        StudioTabItem(R.string.timetable_style_tab_layout, Icons.Rounded.SwapVert),
        StudioTabItem(R.string.timetable_style_tab_display, Icons.Rounded.Visibility),
    )

/**
 * 课表样式工作室（`Route.TimetableStyle`）。
 *
 * 为何不使用 [app.goke.ui.components.MintScreen]（见 `AGENTS.md` #3 与 `docs/architecture.md`）：
 * `MintScreen` 会将内容限制在 `680.dp` 居中列并在刚性 `64.dp` 顶栏下铺满不透明 `background`，
 * 无法承接全屏 edge-to-edge 课表背景图预览、实时真课表网格与底部可收起抽屉式调节面板的 Studio 布局。
 */
@Composable
fun TimetableStyleScreen(onBack: () -> Unit) {
    val existingScope = LocalMintModalScope.current
    if (existingScope != null) {
        TimetableStyleStudioContent(onBack = onBack)
    } else {
        ProvideMintModalScope {
            TimetableStyleStudioContent(onBack = onBack)
        }
    }
}

@Composable
private fun TimetableStyleStudioContent(onBack: () -> Unit) {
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
    val gridScroll = rememberScrollState()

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
                persistStyle(draftStyle.copy(wallpaperUpdatedAt = ts))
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

    val showReset = !draftStyle.isDefault || draftStyle.hasWallpaper
    val topBarBg =
        if (draftStyle.hasWallpaper) {
            scheme.surface.copy(alpha = 0.78f)
        } else {
            Color.Transparent
        }

    Box(Modifier.fillMaxSize().background(scheme.background)) {
        TimetableWallpaperLayer(draftStyle)

        Column(Modifier.fillMaxSize()) {
            // 顶部精简透明/半透标题栏
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(topBarBg)
                    .statusBarsPadding()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
                Text(
                    text = stringResource(R.string.timetable_card_style),
                    style = typography.titleLarge,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .padding(end = if (showReset) 2.dp else 10.dp)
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
                    IconButton(
                        onClick = {
                            val hadWallpaper = draftStyle.hasWallpaper
                            persistStyle(TimetableCardStyle.Default)
                            if (hadWallpaper) {
                                scope.launch { clearTimetableWallpaper(ctx) }
                            }
                        },
                    ) {
                        Icon(
                            Icons.Rounded.RestartAlt,
                            contentDescription = stringResource(R.string.reset_default),
                        )
                    }
                }
            }

            // 实时真课表网格（只读预览，支持纵向滚动）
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
                    now = null,
                    cells = previewData.cells,
                    blocks = emptyList(),
                    defaultBlockMinutes = st.defaultBlockMinutes,
                    showTeacher = st.showTeacher,
                    gridWidth = maxWidth,
                    scroll = gridScroll,
                    periods = previewData.periods,
                    cardStyle = draftStyle,
                    showRoom = draftStyle.showRoom,
                    interactive = false,
                    bottomInset = 16.dp,
                    otherWeekCourses = previewData.otherWeekCourses,
                )
            }

            // 底部可收起 Docked 面板（4 Tab：背景 / 卡片 / 排版 / 显示）
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = scheme.surfaceContainerLow,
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
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 32.dp)
                            .mintClickable(pressedScale = 0.98f, role = Role.Button) {
                                panelExpanded = !panelExpanded
                            }.semantics { contentDescription = togglePanelDesc }
                            .padding(top = 8.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .width(32.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(scheme.outlineVariant),
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (panelExpanded) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    // 4 个紧凑胶囊标签栏
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StudioTabs.forEachIndexed { index, tab ->
                            val isSelected = selectedTab == index
                            val label = stringResource(tab.labelRes)
                            Row(
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 40.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) scheme.primaryContainer else Color.Transparent)
                                    .mintClickable(pressedScale = 0.96f, role = Role.Tab) {
                                        selectedTab = index
                                        if (!panelExpanded) panelExpanded = true
                                    }.semantics { selected = isSelected }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = null,
                                    tint = if (isSelected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = label,
                                    style = typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isSelected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = panelExpanded,
                        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.spec()),
                        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.spec()),
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            when (selectedTab) {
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
                                        onRemoveWallpaper = {
                                            persistStyle(draftStyle.copy(wallpaperUpdatedAt = 0L))
                                            scope.launch { clearTimetableWallpaper(ctx) }
                                        },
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

@Composable
private fun BackgroundTabContent(
    draftStyle: TimetableCardStyle,
    onDraftChange: (TimetableCardStyle) -> Unit,
    onCommit: (TimetableCardStyle) -> Unit,
    onPickWallpaper: () -> Unit,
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
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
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
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(10.dp)),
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
            Text(
                text = stringResource(R.string.timetable_wallpaper),
                style = typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(
                onClick = onPickWallpaper,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    text =
                        stringResource(
                            if (draftStyle.hasWallpaper) {
                                R.string.timetable_wallpaper_change
                            } else {
                                R.string.timetable_wallpaper_pick
                            },
                        ),
                    style = typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (draftStyle.hasWallpaper) {
                IconButton(onClick = onRemoveWallpaper) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.timetable_wallpaper_remove),
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    AnimatedVisibility(
        visible = draftStyle.hasWallpaper,
        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.spec()),
        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.spec()),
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
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            SwitchRow(
                title = stringResource(R.string.timetable_show_room),
                checked = draftStyle.showRoom,
                onChange = { onCommitStyle(draftStyle.copy(showRoom = it)) },
            )
            SwitchRow(
                title = stringResource(R.string.show_teacher),
                checked = showTeacher,
                onChange = onToggleTeacher,
            )
            SwitchRow(
                title = stringResource(R.string.timetable_show_grid_lines),
                checked = draftStyle.showGridLines,
                onChange = { onCommitStyle(draftStyle.copy(showGridLines = it)) },
            )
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
