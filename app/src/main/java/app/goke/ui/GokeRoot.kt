package app.goke.ui

import android.content.res.Resources
import android.net.Uri
import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import app.goke.DeepLink
import app.goke.GokeApp
import app.goke.R
import app.goke.core.focus.FocusTimerState
import app.goke.core.model.FocusMode
import app.goke.data.CURRENT_TELEMETRY_NOTICE_VERSION
import app.goke.data.ReleaseInfo
import app.goke.data.Telemetry
import app.goke.data.UpdateChecker
import app.goke.focus.FocusTickCadence
import app.goke.focus.FocusTimerManager
import app.goke.ui.campus.ErkeScreen
import app.goke.ui.campus.RepairScreen
import app.goke.ui.components.FloatingNavBar
import app.goke.ui.components.LiquidGlassBackdrop
import app.goke.ui.components.LiquidGlassStyle
import app.goke.ui.components.LocalLiquidGlassBackdrop
import app.goke.ui.components.NavClearance
import app.goke.ui.components.ProvideMintModalScope
import app.goke.ui.components.TimetableWallpaperLayer
import app.goke.ui.components.extractWallpaperSeedColorFromFile
import app.goke.ui.components.liquidGlass
import app.goke.ui.components.liquidGlassSource
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberLiquidGlassBackdrop
import app.goke.ui.icons.Pause
import app.goke.ui.icons.Timer
import app.goke.ui.icons.Undo
import app.goke.ui.screens.AboutScreen
import app.goke.ui.screens.AppearanceScreen
import app.goke.ui.screens.CalendarScreen
import app.goke.ui.screens.CalendarSyncScreen
import app.goke.ui.screens.ClassroomScreen
import app.goke.ui.screens.CountdownsScreen
import app.goke.ui.screens.CourseEditScreen
import app.goke.ui.screens.CourseSelectionScreen
import app.goke.ui.screens.DataScreen
import app.goke.ui.screens.DeveloperToolsScreen
import app.goke.ui.screens.EditTimetableScreen
import app.goke.ui.screens.EvaluationScreen
import app.goke.ui.screens.ExamsScreen
import app.goke.ui.screens.FaqScreen
import app.goke.ui.screens.FocusStatsScreen
import app.goke.ui.screens.FocusTimerScreen
import app.goke.ui.screens.GlobalSearchSheet
import app.goke.ui.screens.GradesScreen
import app.goke.ui.screens.HabitDetailScreen
import app.goke.ui.screens.HabitEditScreen
import app.goke.ui.screens.HabitsScreen
import app.goke.ui.screens.HotWaterBillsScreen
import app.goke.ui.screens.HotWaterScreen
import app.goke.ui.screens.ImportScreen
import app.goke.ui.screens.ImportShareScreen
import app.goke.ui.screens.JxfwNoticesScreen
import app.goke.ui.screens.JxfwScreen
import app.goke.ui.screens.LanWebScreen
import app.goke.ui.screens.McpScreen
import app.goke.ui.screens.ParcelScreen
import app.goke.ui.screens.PeriodsScreen
import app.goke.ui.screens.PhysicalTestScreen
import app.goke.ui.screens.PreferencesScreen
import app.goke.ui.screens.ReliabilityScreen
import app.goke.ui.screens.RemindersScreen
import app.goke.ui.screens.SettingsScreen
import app.goke.ui.screens.ShowSmsScreen
import app.goke.ui.screens.SingleCourseEditScreen
import app.goke.ui.screens.TimetableScreen
import app.goke.ui.screens.TimetableShareScreen
import app.goke.ui.screens.TimetableStyleScreen
import app.goke.ui.screens.TodayScreen
import app.goke.ui.screens.TodoEditScreen
import app.goke.ui.screens.TodoScreen
import app.goke.ui.screens.TrashScreen
import app.goke.ui.screens.UpdateAvailableDialog
import app.goke.ui.screens.WidgetsScreen
import app.goke.ui.screens.WorkStudyScreen
import app.goke.ui.screens.openExternalUrl
import app.goke.ui.theme.LocalLiquidGlassEnabled
import app.goke.ui.theme.LocalPowerSaveMode
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 允许编辑页在不拦截普通预测性返回手势的前提下，接管确认退出逻辑（例如已有条目修改后自动保存并退栈）。
 * 仅在需要弹出「放弃更改」确认弹窗时才由页面注册 [BackHandler]。
 */
internal class RouteBackHolder {
    var onCommitBack: (() -> Unit)? = null
}

internal val LocalRouteBackHolder = staticCompositionLocalOf<RouteBackHolder?> { null }

@Composable
fun GokeRoot(
    app: GokeApp,
    incoming: Uri?,
    initialTab: Tab = Tab.TIMETABLE,
    nav: Nav = rememberNav(initialTab),
    onIncomingHandled: () -> Unit,
) {
    LocalRecompositionCounter.current?.invoke("GokeRoot")
    val scope = rememberCoroutineScope()
    val currentView by rememberUpdatedState(LocalView.current)
    val actions = remember { Actions(app, scope, nav) { currentView } }
    val ready by app.repo.ready.collectAsStateWithLifecycle()
    val settings by app.settings.flow.collectAsStateWithLifecycle()
    val timerState by app.focusTimer.state.collectAsStateWithLifecycle()
    val activeFocus = timerState.active
    val isOnFocusTimer = nav.topEntry?.route is Route.FocusTimer
    val activeScreenKey = nav.topEntry?.route?.screenKey() ?: nav.tab.screenKey()
    LaunchedEffect(activeScreenKey, ready, settings.telemetryEnabled, settings.telemetryNoticeVersion) {
        if (ready) {
            Telemetry.screen(activeScreenKey)
        }
    }
    val pendingUpdate =
        if (ready &&
            settings.pendingUpdateVersion.isNotBlank() &&
            settings.dismissedUpdateVersion != settings.pendingUpdateVersion &&
            app.updateChecker.isNewerThanCurrent(settings.pendingUpdateVersion)
        ) {
            ReleaseInfo(
                version = settings.pendingUpdateVersion,
                url = settings.pendingUpdateUrl.ifBlank { UpdateChecker.LANDING_URL },
                notes = settings.pendingUpdateNotes,
                apkUrl = settings.pendingUpdateApkUrl,
                apkSize = settings.pendingUpdateApkSize,
                apkSha256 = settings.pendingUpdateApkSha256,
            )
        } else {
            null
        }

    // 可撤销的说明条留到下一次操作，或用户自己关掉。不按秒数收起。
    val undoPrompt = actions.undo
    val undoShownState = remember { mutableStateOf(undoPrompt) }
    SideEffect { if (undoPrompt != null) undoShownState.value = undoPrompt }
    val undoShown = undoShownState.value

    val focusPillShownState = remember { mutableStateOf(activeFocus?.let { it to timerState.taskTitle }) }
    SideEffect { if (activeFocus != null) focusPillShownState.value = activeFocus to timerState.taskTitle }
    val focusPillShown = activeFocus?.let { it to timerState.taskTitle } ?: focusPillShownState.value

    val onRoute = nav.onRoute
    val reduce = LocalReduceMotion.current
    val currentReduce by rememberUpdatedState(reduce)
    val motion = remember { RouteStackMotion(nav.topEntry) }

    // Tab 层：非默认 Tab（周历）返回回周历，带轻量预测性返回手势反馈。
    PredictiveBackHandler(enabled = ready && !onRoute && nav.tab != Tab.TIMETABLE) { progress ->
        var startY: Float? = null
        try {
            progress.collect { event ->
                if (currentReduce) {
                    if (motion.tabBackProgress.value != 0f) motion.tabBackProgress.snapTo(0f)
                    if (motion.tabDeltaY.value != 0f) motion.tabDeltaY.snapTo(0f)
                } else {
                    val y0 = startY ?: event.touchY.also { startY = it }
                    motion.tabSwipeEdge = event.swipeEdge
                    motion.tabBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
                    motion.tabDeltaY.snapTo(event.touchY - y0)
                }
            }
            val hadProgress = motion.tabBackProgress.value > 0.01f
            nav.tab = Tab.TIMETABLE
            motion.recoverTabBack(scope = scope, animate = hadProgress && !currentReduce)
        } catch (e: CancellationException) {
            motion.recoverTabBack(scope = scope, animate = motion.tabBackProgress.value > 0f && !currentReduce)
            throw e
        }
    }
    // 压栈页兜底：显式注册返回 = 弹一层，绝不把返回事件漏给系统导致整个应用退出
    // （部分 ROM 的预测性返回会在无人认领事件时直接结束 Activity）。
    BackHandler(enabled = ready && onRoute) { nav.pop() }

    LaunchedEffect(incoming, ready) {
        if (incoming != null && ready) {
            nav.push(Route.Import(incoming.toString()))
            onIncomingHandled()
        }
    }

    // 外部入口：通知 / 小组件 / 桌面快捷方式 / 分享 / 划词
    val link by app.links.collectAsStateWithLifecycle()
    LaunchedEffect(link, ready) {
        val l = link
        if (l == null || !ready) return@LaunchedEffect
        app.links.value = null
        when (l) {
            is DeepLink.Task -> {
                nav.openTask(l.id)
            }

            is DeepLink.Course -> {
                nav.clearToRoot()
                nav.tab = Tab.TIMETABLE
                nav.pendingCourseId = l.id
            }

            DeepLink.Today -> {
                nav.clearToRoot()
                nav.tab = Tab.TODAY
            }

            DeepLink.Todo -> {
                nav.clearToRoot()
                nav.tab = Tab.TODO
            }

            DeepLink.Timetable -> {
                nav.clearToRoot()
                nav.tab = Tab.TIMETABLE
            }

            is DeepLink.Calendar -> {
                nav.clearToRoot()
                nav.tab = Tab.CALENDAR
                nav.pendingCalendarDate = l.date
            }

            DeepLink.Parcel -> {
                nav.push(Route.Parcel)
            }

            DeepLink.HotWater -> {
                nav.push(Route.HotWater)
            }

            DeepLink.JxfwNotices -> {
                nav.push(Route.JxfwNotices)
            }

            DeepLink.Grades -> {
                nav.push(Route.Grades)
            }

            DeepLink.Exams -> {
                nav.push(Route.Exams)
            }

            is DeepLink.Countdowns -> {
                nav.push(Route.Countdowns(openCreate = l.openCreate))
            }

            is DeepLink.ShareImport -> {
                nav.push(Route.ShareImport(l.input))
            }

            is DeepLink.FocusTimer -> {
                nav.push(Route.FocusTimer(l.taskId))
            }

            DeepLink.Habits -> {
                nav.push(Route.Habits)
            }

            is DeepLink.HabitDetail -> {
                nav.push(Route.HabitDetail(l.id))
            }

            is DeepLink.Add -> {
                val lines = l.text.lines().count { it.isNotBlank() }
                if (lines > 1) {
                    // 多行：交给待办页快速添加做批量预览
                    nav.clearToRoot()
                    nav.tab = Tab.TODO
                    nav.pendingAddText = l.text
                    return@LaunchedEffect
                }
                nav.push(Route.TodoEdit(text = l.text, courseId = l.courseId))
            }
        }
    }

    // 若已有自定义背景但尚未提取莫奈种子色（升级迁移场景），后台补提一次并持久化
    LaunchedEffect(settings.timetableCardStyle.wallpaperUpdatedAt, settings.wallpaperSeedColor) {
        if (settings.timetableCardStyle.hasWallpaper && settings.wallpaperSeedColor == 0) {
            val extracted = extractWallpaperSeedColorFromFile(app)
            if (extracted != null && extracted != 0) {
                val targetUpdatedAt = settings.timetableCardStyle.wallpaperUpdatedAt
                app.settings.update { cur ->
                    if (cur.timetableCardStyle.wallpaperUpdatedAt == targetUpdatedAt &&
                        cur.wallpaperSeedColor == 0
                    ) {
                        cur.copy(wallpaperSeedColor = extracted)
                    } else {
                        cur
                    }
                }
            }
        }
    }

    val tabsBackdrop = rememberLiquidGlassBackdrop()
    CompositionLocalProvider(
        LocalApp provides app,
        LocalActions provides actions,
        LocalNav provides nav,
    ) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            if (!ready && settings.wallpaperAllScreens && settings.timetableCardStyle.hasWallpaper) {
                TimetableWallpaperLayer(
                    style = settings.timetableCardStyle,
                    blurDp = settings.otherWallpaperBlurDp.coerceIn(8f, 48f).dp,
                    scrimAlphaOverride = settings.otherWallpaperDim.coerceIn(0f, 0.80f),
                )
            }
            ProvideMintModalScope(active = true) {
                val undoVisible = undoPrompt != null && !nav.composerOpen && !nav.sheetOpen
                Box(Modifier.fillMaxSize()) {
                    if (ready) {
                        Tabs(nav, onRoute, motion, tabsBackdrop)
                    }
                    val routeWallpaperBackdrop: (@Composable () -> Unit)? =
                        if (settings.wallpaperAllScreens && settings.timetableCardStyle.hasWallpaper) {
                            {
                                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                                    TimetableWallpaperLayer(
                                        style = settings.timetableCardStyle,
                                        blurDp = settings.otherWallpaperBlurDp.coerceIn(8f, 48f).dp,
                                        scrimAlphaOverride = settings.otherWallpaperDim.coerceIn(0f, 0.80f),
                                    )
                                }
                            }
                        } else {
                            null
                        }
                    RouteStackHost(
                        nav = nav,
                        modifier = Modifier.fillMaxSize(),
                        motion = motion,
                        layerBackdrop = routeWallpaperBackdrop,
                    )
                    if (ready && nav.globalSearchOpen) {
                        val liveSnap = liveSnapshot()
                        GlobalSearchSheet(
                            snap = liveSnap,
                            onDismiss = { nav.globalSearchOpen = false },
                        )
                    }
                }

                // 撤销：左下角一个圆钮，3 秒后自己消失。放左边就不和右下角的添加键打架，
                // 也不用一条通栏横条去盖列表内容。
                val undoAnchorBottom = 16.dp
                val undoExtraLiftState =
                    animateDpAsState(
                        targetValue = if (!onRoute) NavClearance - undoAnchorBottom else 0.dp,
                        animationSpec = MintTheme.spec(),
                        label = "undo-lift",
                    )
                AnimatedVisibility(
                    visible = undoVisible,
                    enter = fadeIn(MintTheme.effects()) + scaleIn(initialScale = 0.8f, animationSpec = MintTheme.spec()),
                    exit = fadeOut(MintTheme.fastEffects()) + scaleOut(targetScale = 0.8f, animationSpec = MintTheme.tuckExit()),
                    modifier =
                        Modifier
                            .align(Alignment.BottomStart)
                            .zIndex(3f)
                            .imePadding()
                            .navigationBarsPadding()
                            .padding(start = 16.dp, bottom = undoAnchorBottom)
                            .graphicsLayer { translationY = -undoExtraLiftState.value.toPx() },
                ) {
                    val prompt = undoShown
                    if (prompt != null) {
                        CompositionLocalProvider(
                            LocalLiquidGlassBackdrop provides (if (onRoute) null else tabsBackdrop),
                        ) {
                            UndoButton(prompt.text, prompt.seq, onUndo = { actions.undoNow() }, onTimeout = { actions.dismissUndo() })
                        }
                    }
                }

                // 专注返回胶囊：有进行中/已暂停专注且不在 FocusTimerScreen 时常驻，避让底栏、MintFab 与 UndoButton。
                val showFocusPill = ready && activeFocus != null && !isOnFocusTimer && !nav.composerOpen && !nav.sheetOpen
                val focusPillAnchorBottom = 16.dp
                val focusPillExtraLiftState =
                    animateDpAsState(
                        targetValue =
                            (if (!onRoute) NavClearance - focusPillAnchorBottom else 0.dp) +
                                if (undoVisible) 64.dp else 0.dp,
                        animationSpec = MintTheme.spec(),
                        label = "focus-pill-lift",
                    )
                AnimatedVisibility(
                    visible = showFocusPill,
                    enter = fadeIn(MintTheme.effects()) + slideInVertically(MintTheme.spec()) { it / 2 },
                    exit = fadeOut(MintTheme.fastEffects()) + slideOutVertically(MintTheme.tuckExit()) { it / 2 },
                    modifier =
                        Modifier
                            .align(Alignment.BottomStart)
                            .zIndex(3.2f)
                            .imePadding()
                            .navigationBarsPadding()
                            .padding(start = 16.dp, bottom = focusPillAnchorBottom)
                            .graphicsLayer { translationY = -focusPillExtraLiftState.value.toPx() },
                ) {
                    val shown = focusPillShown
                    if (shown != null) {
                        val focusPillEndPaddingState =
                            animateDpAsState(
                                targetValue = if (!onRoute) 88.dp else 16.dp,
                                animationSpec = MintTheme.spec(),
                                label = "focus-pill-end-padding",
                            )
                        val (active, cachedTitle) = shown
                        Box(
                            modifier =
                                Modifier.layout { measurable, constraints ->
                                    val endPadPx = focusPillEndPaddingState.value.roundToPx().coerceAtLeast(0)
                                    val placeable = measurable.measure(constraints.offset(horizontal = -endPadPx))
                                    val width = constraints.constrainWidth(placeable.width + endPadPx)
                                    val height = constraints.constrainHeight(placeable.height)
                                    layout(width, height) {
                                        placeable.placeRelative(0, 0)
                                    }
                                },
                        ) {
                            FocusReturnPill(
                                active = active,
                                taskTitle = cachedTitle.ifBlank { stringResource(R.string.focus_title) },
                                focusTimer = app.focusTimer,
                                tickerActive = showFocusPill,
                                onOpenTimer = { nav.push(Route.FocusTimer(active.taskId)) },
                                onTogglePauseResume = { app.focusTimer.togglePauseResume() },
                            )
                        }
                    }
                }

                val needsTelemetryNotice = ready && settings.telemetryNoticeVersion < CURRENT_TELEMETRY_NOTICE_VERSION

                AnimatedVisibility(
                    visible = needsTelemetryNotice && !onRoute && !nav.composerOpen && !nav.sheetOpen && undoPrompt == null && activeFocus == null,
                    enter = fadeIn(MintTheme.effects()) + slideInVertically(MintTheme.spec()) { it / 2 },
                    exit = fadeOut(MintTheme.fastEffects()) + slideOutVertically(MintTheme.tuckExit()) { it / 2 },
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .zIndex(2.5f)
                            .imePadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = NavClearance + 8.dp)
                            .widthIn(max = 480.dp),
                ) {
                    val context = LocalContext.current
                    TelemetryNoticeBanner(
                        onKeep = {
                            val updated =
                                settings.copy(
                                    telemetryEnabled = true,
                                    telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION,
                                )
                            app.settings.update { updated }
                            Telemetry.setEnabled(context, isEnabled = true, settings = updated)
                        },
                        onDisable = {
                            val updated =
                                settings.copy(
                                    telemetryEnabled = false,
                                    telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION,
                                )
                            app.settings.update { updated }
                            Telemetry.setEnabled(context, isEnabled = false, settings = updated)
                        },
                    )
                }

                if (pendingUpdate != null) {
                    val context = LocalContext.current
                    UpdateAvailableDialog(
                        info = pendingUpdate,
                        updateChecker = app.updateChecker,
                        downloadScope = app.scope,
                        onDismiss = { app.updateChecker.dismissUpdatePrompt(pendingUpdate.version) },
                        onOpenUrl = { url -> openExternalUrl(context, url) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun TelemetryNoticeBanner(
    onKeep: () -> Unit,
    onDisable: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val glassEnabled = LocalLiquidGlassEnabled.current
    val bannerShape = RoundedCornerShape(20.dp)
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(if (glassEnabled) Modifier.liquidGlass(bannerShape, LiquidGlassStyle.Sheet) else Modifier),
        shape = bannerShape,
        color = if (glassEnabled) Color.Transparent else scheme.surfaceContainerHigh,
        shadowElevation = if (glassEnabled) 4.dp else 0.dp, // ui-lint-ok: 液态玻璃浮层横幅微阴影区分背景
        tonalElevation = if (glassEnabled) 0.dp else 2.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.telemetry_notice_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Text(
                text = stringResource(R.string.telemetry_notice_body),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDisable) {
                    Text(stringResource(R.string.telemetry_notice_disable))
                }
                FilledTonalButton(onClick = onKeep) {
                    Text(stringResource(R.string.telemetry_notice_keep))
                }
            }
        }
    }
}

internal data class PredictiveExitSnapshot(
    val progress: Float,
    val swipeEdge: Int,
    val deltaY: Float,
)

@Stable
internal class RouteStackMotion(
    initialEntry: BackEntry?,
) {
    var currentEntry by mutableStateOf(initialEntry)
    var outgoingEntry by mutableStateOf<BackEntry?>(null)
    var inTransition by mutableStateOf(false)
    var pushing by mutableStateOf(true)
    var predictiveExit by mutableStateOf<PredictiveExitSnapshot?>(null)
    var transitionSeq by mutableIntStateOf(0)
    var anim by mutableStateOf(Animatable(1f))

    var livePredictiveId by mutableStateOf<Long?>(null)
    val livePredictiveProgress: Animatable<Float, AnimationVector1D> = Animatable(0f)
    var liveSwipeEdge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)
    val liveDeltaY: Animatable<Float, AnimationVector1D> = Animatable(0f)

    val tabBackProgress: Animatable<Float, AnimationVector1D> = Animatable(0f)
    var tabSwipeEdge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)
    val tabDeltaY: Animatable<Float, AnimationVector1D> = Animatable(0f)

    fun syncTarget(
        targetTop: BackEntry?,
        reduce: Boolean,
    ) {
        val prevCurrent = currentEntry
        if (targetTop?.id == prevCurrent?.id) return
        val prevOutgoing = outgoingEntry
        val wasInTransition = inTransition
        val prevAnimVal = anim.value
        val isPush = (targetTop?.depth ?: 0) >= (prevCurrent?.depth ?: 0)

        val liveP = if (prevCurrent != null && livePredictiveId == prevCurrent.id) livePredictiveProgress.value else 0f
        val exitSnapshot =
            if (!isPush && prevCurrent != null && liveP > 0.01f && !reduce) {
                PredictiveExitSnapshot(
                    progress = liveP.coerceIn(0f, 1f),
                    swipeEdge = liveSwipeEdge,
                    deltaY = liveDeltaY.value,
                )
            } else {
                null
            }

        val isReverse =
            wasInTransition &&
                exitSnapshot == null &&
                prevOutgoing?.id == targetTop?.id &&
                prevAnimVal < 0.99f &&
                pushing != isPush
        val startProgress =
            when {
                reduce -> 1f
                isReverse -> (1f - prevAnimVal).coerceIn(0f, 1f)
                else -> 0f
            }

        if (prevCurrent != null && livePredictiveId == prevCurrent.id) {
            livePredictiveId = null
        }
        outgoingEntry = if (reduce) null else prevCurrent
        inTransition = !reduce
        pushing = isPush
        predictiveExit = exitSnapshot
        currentEntry = targetTop
        transitionSeq += 1
        anim = Animatable(startProgress)
    }

    suspend fun onPredictiveProgress(
        entryId: Long,
        progress: Float,
        swipeEdge: Int,
        deltaY: Float,
    ) {
        livePredictiveId = entryId
        liveSwipeEdge = swipeEdge
        livePredictiveProgress.snapTo(progress.coerceIn(0f, 1f))
        liveDeltaY.snapTo(deltaY)
    }

    fun cancelPredictive(
        entryId: Long,
        scope: CoroutineScope,
        reduce: Boolean,
    ) {
        if (livePredictiveId != entryId) return
        scope.launch {
            if (livePredictiveId != entryId) return@launch
            if (!reduce && (livePredictiveProgress.value > 0f || liveDeltaY.value != 0f)) {
                val spec = MintTheme.pressSpec(reduce, visibilityThreshold = 0.001f)
                val deltaSpec = MintTheme.pressSpec(reduce, visibilityThreshold = 0.5f)
                coroutineScope {
                    launch {
                        if (livePredictiveProgress.value > 0f) {
                            livePredictiveProgress.animateTo(0f, spec)
                        } else {
                            livePredictiveProgress.snapTo(0f)
                        }
                    }
                    launch {
                        if (liveDeltaY.value != 0f) {
                            liveDeltaY.animateTo(0f, deltaSpec)
                        } else {
                            liveDeltaY.snapTo(0f)
                        }
                    }
                }
            } else {
                liveDeltaY.snapTo(0f)
                livePredictiveProgress.snapTo(0f)
            }
            if (livePredictiveId == entryId) {
                livePredictiveId = null
            }
        }
    }

    fun recoverTabBack(
        scope: CoroutineScope,
        animate: Boolean,
    ) {
        scope.launch {
            if (animate && (tabBackProgress.value > 0f || tabDeltaY.value != 0f)) {
                val spec = MintTheme.pressSpec(reduceMotion = false, visibilityThreshold = 0.001f)
                val deltaSpec = MintTheme.pressSpec(reduceMotion = false, visibilityThreshold = 0.5f)
                coroutineScope {
                    launch {
                        if (tabBackProgress.value > 0f) {
                            tabBackProgress.animateTo(0f, spec)
                        } else {
                            tabBackProgress.snapTo(0f)
                        }
                    }
                    launch {
                        if (tabDeltaY.value != 0f) {
                            tabDeltaY.animateTo(0f, deltaSpec)
                        } else {
                            tabDeltaY.snapTo(0f)
                        }
                    }
                }
            } else {
                tabDeltaY.snapTo(0f)
                tabBackProgress.snapTo(0f)
            }
        }
    }
}

private enum class LayerRole {
    ACTIVE,
    OUTGOING,
    PEEK,
}

private data class StackLayer(
    val entry: BackEntry,
    val role: LayerRole,
)

/**
 * 二级页返回栈宿主（Nav3 风格状态驱动）：
 * - 以 [Nav.topEntry] 驱动同步水平位移与预测性返回手势（缩放/圆角/视差与底栏同步，零整屏 Alpha FBO 常驻开销）。
 * - [rememberSaveableStateHolder] 按 entry.id 隔离状态，页面真正弹栈后在 onDispose 中回收。
 * - [RouteHost] 用 [rememberNavigationEventDispatcherOwner] 按 `isTop` 结构性隔离返回分发，
 *   退场中或被覆盖的二级页无法截获系统返回。
 * - [RouteContent] 对 [Route] sealed interface 做穷尽 `when` 分发，新增路由缺漏即编译期报错。
 */
@Composable
fun RouteStackHost(
    nav: Nav,
    modifier: Modifier = Modifier,
    layerBackdrop: (@Composable () -> Unit)? = null,
) {
    val motion = remember { RouteStackMotion(nav.topEntry) }
    RouteStackHost(nav = nav, modifier = modifier, motion = motion, layerBackdrop = layerBackdrop)
}

@Composable
internal fun RouteStackHost(
    nav: Nav,
    modifier: Modifier,
    motion: RouteStackMotion,
    layerBackdrop: (@Composable () -> Unit)? = null,
) {
    LocalRecompositionCounter.current?.invoke("RouteStackHost")
    val reduce = LocalReduceMotion.current
    val targetTop = nav.topEntry
    motion.syncTarget(targetTop, reduce)

    LaunchedEffect(motion.transitionSeq, reduce) {
        if (motion.transitionSeq > 0) {
            motion.livePredictiveId = null
            motion.livePredictiveProgress.snapTo(0f)
            motion.liveDeltaY.snapTo(0f)
            if (!reduce) {
                motion.anim.animateTo(1f, MintTheme.routeSettleSpec(reduce, visibilityThreshold = 0.0005f))
            } else {
                motion.anim.snapTo(1f)
            }
            motion.inTransition = false
            motion.outgoingEntry = null
            motion.predictiveExit = null
        }
    }

    val saveableHolder = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val scrimColor = MaterialTheme.colorScheme.scrim

    val current = motion.currentEntry
    val outgoing = motion.outgoingEntry
    val inTransition = motion.inTransition
    val peekEntry by
        remember(motion, nav) {
            derivedStateOf {
                val cur = motion.currentEntry
                if (!motion.inTransition &&
                    cur != null &&
                    motion.livePredictiveId == cur.id &&
                    motion.livePredictiveProgress.value > 0.001f &&
                    nav.stack.size >= 2
                ) {
                    nav.stack.getOrNull(nav.stack.lastIndex - 1)
                } else {
                    null
                }
            }
        }

    val layers =
        buildList {
            val peek = peekEntry
            if (peek != null && peek.id != current?.id) {
                add(StackLayer(peek, LayerRole.PEEK))
            }
            if (outgoing != null && outgoing.id != current?.id) {
                add(StackLayer(outgoing, LayerRole.OUTGOING))
            }
            if (current != null) {
                add(StackLayer(current, LayerRole.ACTIVE))
            }
        }

    Box(modifier) {
        for (layer in layers) {
            val entry = layer.entry
            key(entry.id) {
                val isTop = layer.role == LayerRole.ACTIVE && nav.topEntry?.id == entry.id
                val blockedState = rememberUpdatedState(!isTop)
                val visibleState = rememberUpdatedState(isTop)

                DisposableEffect(entry.id) {
                    onDispose {
                        if (nav.stack.none { it.id == entry.id }) {
                            saveableHolder.removeState(entry.id)
                        }
                    }
                }

                val layerZ =
                    when (layer.role) {
                        LayerRole.PEEK -> 0f
                        LayerRole.OUTGOING -> if (motion.pushing) 0f else 2f
                        LayerRole.ACTIVE -> if (inTransition && !motion.pushing) 0f else 2f
                    }

                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(layerZ)
                        .graphicsLayer {
                            val w = size.width
                            val maxTy = 20.dp.toPx()
                            when (layer.role) {
                                LayerRole.PEEK -> {
                                    val p = motion.livePredictiveProgress.value.coerceIn(0f, 1f)
                                    val rem = 1f - p
                                    val sc = 1f - 0.04f * rem
                                    scaleX = sc
                                    scaleY = sc
                                    translationX = -w * 0.03f * rem
                                    clip = false
                                    shadowElevation = 0f
                                }

                                LayerRole.OUTGOING -> {
                                    val t = motion.anim.value.coerceIn(0f, 1f)
                                    val pred = motion.predictiveExit
                                    when {
                                        motion.pushing -> {
                                            translationX = -w * 0.20f * t
                                            clip = false
                                            shadowElevation = 0f
                                        }

                                        pred != null -> {
                                            val p0 = pred.progress
                                            val dir = if (pred.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                                            val sc = (1f - 0.10f * p0) - 0.08f * t
                                            val startTx = dir * w * 0.035f * p0
                                            val startTy = (pred.deltaY * 0.10f).coerceIn(-maxTy, maxTy)
                                            val corner = 28f * (p0 + (1f - p0) * t)
                                            val a = (1f - t * 1.15f).coerceIn(0f, 1f)
                                            scaleX = sc
                                            scaleY = sc
                                            translationX = startTx + dir * w * 0.10f * t
                                            translationY = startTy * (1f - 0.3f * t)
                                            alpha = a
                                            clip = true
                                            shape = RoundedCornerShape(corner.dp)
                                            shadowElevation = (12f * (p0 + (1f - p0) * t) * a).dp.toPx()
                                        }

                                        else -> {
                                            translationX = w * t
                                            clip = false
                                            shape = RectangleShape
                                            shadowElevation = (8f * (1f - t)).dp.toPx()
                                        }
                                    }
                                }

                                LayerRole.ACTIVE -> {
                                    val t = motion.anim.value.coerceIn(0f, 1f)
                                    val pred = motion.predictiveExit
                                    val liveP =
                                        if (!inTransition && motion.livePredictiveId == entry.id) {
                                            motion.livePredictiveProgress.value.coerceIn(0f, 1f)
                                        } else {
                                            0f
                                        }
                                    when {
                                        inTransition && motion.pushing -> {
                                            translationX = w * (1f - t)
                                            clip = false
                                            shape = RectangleShape
                                            shadowElevation = (8f * (1f - t)).dp.toPx()
                                        }

                                        inTransition && !motion.pushing && pred != null -> {
                                            val rem = (1f - pred.progress) * (1f - t)
                                            val sc = 1f - 0.04f * rem
                                            scaleX = sc
                                            scaleY = sc
                                            translationX = -w * 0.03f * rem
                                            clip = false
                                            shadowElevation = 0f
                                        }

                                        inTransition && !motion.pushing -> {
                                            translationX = -w * 0.20f * (1f - t)
                                            clip = false
                                            shadowElevation = 0f
                                        }

                                        liveP > 0.001f -> {
                                            val dir = if (motion.liveSwipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                                            val sc = 1f - 0.10f * liveP
                                            scaleX = sc
                                            scaleY = sc
                                            translationX = dir * w * 0.035f * liveP
                                            translationY = (motion.liveDeltaY.value * 0.10f).coerceIn(-maxTy, maxTy)
                                            clip = true
                                            shape = RoundedCornerShape((28f * liveP).dp)
                                            shadowElevation = (12f * liveP).dp.toPx()
                                        }

                                        else -> {
                                            scaleX = 1f
                                            scaleY = 1f
                                            translationX = 0f
                                            translationY = 0f
                                            alpha = 1f
                                            clip = false
                                            shadowElevation = 0f
                                        }
                                    }
                                }
                            }
                        }.drawWithContent {
                            drawContent()
                            val scrimAlpha =
                                when (layer.role) {
                                    LayerRole.PEEK -> {
                                        0.14f * (1f - motion.livePredictiveProgress.value.coerceIn(0f, 1f))
                                    }

                                    LayerRole.OUTGOING -> {
                                        if (motion.pushing) 0.14f * motion.anim.value.coerceIn(0f, 1f) else 0f
                                    }

                                    LayerRole.ACTIVE -> {
                                        if (inTransition && !motion.pushing) {
                                            val t = motion.anim.value.coerceIn(0f, 1f)
                                            val pred = motion.predictiveExit
                                            if (pred != null) 0.14f * (1f - pred.progress) * (1f - t) else 0.14f * (1f - t)
                                        } else {
                                            0f
                                        }
                                    }
                                }
                            if (scrimAlpha > 0.001f) {
                                drawRect(scrimColor.copy(alpha = scrimAlpha))
                            }
                        }.tabSemantics(visibleState)
                        .blockPointer(blockedState),
                ) {
                    layerBackdrop?.invoke()
                    saveableHolder.SaveableStateProvider(entry.id) {
                        RouteHost(
                            nav = nav,
                            entry = entry,
                            isTop = isTop,
                            motion = motion,
                            scope = scope,
                            reduce = reduce,
                        ) { onBack ->
                            RouteContent(
                                route = entry.route,
                                onBack = onBack,
                                onHabitDeleted = { habitId ->
                                    nav.popDeletedHabit(habitId = habitId, entryId = entry.id)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RouteHost(
    nav: Nav,
    entry: BackEntry,
    isTop: Boolean,
    motion: RouteStackMotion,
    scope: CoroutineScope,
    reduce: Boolean,
    content: @Composable (onBack: () -> Unit) -> Unit,
) {
    val onBack =
        remember(nav, entry.id) {
            {
                nav.pop(entry.id)
                Unit
            }
        }
    val backHolder = remember(entry.id) { RouteBackHolder() }
    val rootOwner = LocalNavigationEventDispatcherOwner.current
    val scopedOwner = rememberNavigationEventDispatcherOwner(enabled = isTop, parent = rootOwner)
    val currentReduce by rememberUpdatedState(reduce)
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides scopedOwner,
        LocalRouteBackHolder provides backHolder,
        LocalRouteIsTop provides isTop,
    ) {
        PredictiveBackHandler(enabled = isTop) { progress ->
            var startY: Float? = null
            try {
                progress.collect { event ->
                    if (currentReduce) {
                        if (motion.livePredictiveId == entry.id) {
                            motion.livePredictiveId = null
                        }
                        if (motion.livePredictiveProgress.value != 0f) motion.livePredictiveProgress.snapTo(0f)
                        if (motion.liveDeltaY.value != 0f) motion.liveDeltaY.snapTo(0f)
                    } else {
                        val y0 = startY ?: event.touchY.also { startY = it }
                        motion.onPredictiveProgress(
                            entryId = entry.id,
                            progress = event.progress,
                            swipeEdge = event.swipeEdge,
                            deltaY = event.touchY - y0,
                        )
                    }
                }
                val commit = backHolder.onCommitBack ?: onBack
                commit()
                if (nav.topEntry?.id == entry.id) {
                    motion.cancelPredictive(entry.id, scope, currentReduce)
                }
            } catch (e: CancellationException) {
                motion.cancelPredictive(entry.id, scope, currentReduce)
                throw e
            }
        }
        ProvideMintModalScope(active = isTop) {
            content(onBack)
        }
    }
}

@Composable
private fun RouteContent(
    route: Route,
    onBack: () -> Unit,
    onHabitDeleted: (String) -> Unit,
) {
    when (route) {
        is Route.EditTimetable -> {
            EditTimetableScreen(onBack = onBack, semesterId = route.semesterId)
        }

        Route.Appearance -> {
            AppearanceScreen(onBack)
        }

        Route.TimetableStyle -> {
            TimetableStyleScreen(onBack)
        }

        Route.Preferences -> {
            PreferencesScreen(onBack)
        }

        Route.Reminders -> {
            RemindersScreen(onBack)
        }

        Route.Widgets -> {
            WidgetsScreen(onBack)
        }

        Route.Trash -> {
            TrashScreen(onBack)
        }

        Route.Parcel -> {
            ParcelScreen(onBack)
        }

        Route.ShowSms -> {
            ShowSmsScreen(onBack)
        }

        Route.HotWater -> {
            HotWaterScreen(onBack)
        }

        Route.HotWaterBills -> {
            HotWaterBillsScreen(onBack)
        }

        Route.WorkStudy -> {
            WorkStudyScreen(onBack)
        }

        Route.Erke -> {
            ErkeScreen(onBack)
        }

        Route.Repair -> {
            RepairScreen(onBack)
        }

        Route.Mcp -> {
            McpScreen(onBack)
        }

        Route.LanWeb -> {
            LanWebScreen(onBack)
        }

        Route.DeveloperTools -> {
            DeveloperToolsScreen(onBack)
        }

        is Route.Periods -> {
            PeriodsScreen(onBack = onBack, semesterId = route.semesterId)
        }

        Route.About -> {
            AboutScreen(onBack)
        }

        is Route.Faq -> {
            FaqScreen(
                onBack = onBack,
                initialArticleId = route.initialArticleId,
                initialCategory = route.initialCategory,
            )
        }

        Route.Data -> {
            DataScreen(onBack)
        }

        is Route.TimetableShare -> {
            TimetableShareScreen(onBack = onBack, semesterId = route.semesterId)
        }

        Route.CalendarSync -> {
            CalendarSyncScreen(onBack)
        }

        is Route.Jxfw -> {
            JxfwScreen(onBack = onBack, returnToCaller = route.returnToCaller)
        }

        Route.JxfwNotices -> {
            JxfwNoticesScreen(onBack)
        }

        Route.Grades -> {
            GradesScreen(onBack)
        }

        Route.Exams -> {
            ExamsScreen(onBack)
        }

        is Route.Countdowns -> {
            CountdownsScreen(onBack = onBack, openCreateOnStart = route.openCreate)
        }

        Route.PhysicalTest -> {
            PhysicalTestScreen(onBack)
        }

        Route.Classroom -> {
            ClassroomScreen(onBack)
        }

        Route.CourseSelection -> {
            CourseSelectionScreen(onBack)
        }

        is Route.Evaluation -> {
            EvaluationScreen(onBack, targetCourseName = route.courseName)
        }

        Route.Reliability -> {
            ReliabilityScreen(onBack)
        }

        is Route.Import -> {
            ImportScreen(route.uri, onBack, targetSemesterId = route.targetSemesterId)
        }

        is Route.ShareImport -> {
            ImportShareScreen(route.initialInput, onBack, targetSemesterId = route.targetSemesterId)
        }

        is Route.CourseEdit -> {
            if (route.id != null && route.focusWeek != null) {
                SingleCourseEditScreen(
                    courseId = route.id,
                    focusWeek = route.focusWeek,
                    focusWeekPicker = route.focusWeekPicker,
                    onBack = onBack,
                )
            } else {
                CourseEditScreen(
                    id = route.id,
                    initialDow = route.initialDow,
                    initialPeriod = route.initialPeriod,
                    initialEndPeriod = route.initialEndPeriod,
                    initialWeek = route.initialWeek,
                    initialKind = route.initialKind,
                    initialName = route.initialName,
                    initialRoom = route.initialRoom,
                    openSlotPicker = route.openSlotPicker,
                    semesterId = route.semesterId,
                    onBack = onBack,
                )
            }
        }

        is Route.TodoEdit -> {
            TodoEditScreen(
                id = route.id,
                dateArg = route.date,
                startArg = route.start,
                endArg = route.end,
                textDraft = route.text,
                courseArg = route.courseId,
                courseWeekArg = route.courseWeek,
                extraDatesArg = route.extraDates,
                noteDraft = route.note,
                locationArg = route.location,
                listArg = route.listId,
                remindArg = route.remindMinutes,
                remindListArg = route.remindList,
                remindPersistentArg = route.remindPersistent,
                repeatFreqArg = route.repeatFreq,
                repeatIntervalArg = route.repeatInterval,
                repeatUntilArg = route.repeatUntil,
                repeatByDaysArg = route.repeatByDays,
                repeatByMonthsArg = route.repeatByMonths,
                ignoredTokensArg = route.ignoredTokens,
                priorityArg = route.priority,
                tagsArg = route.tags,
                pendingListNameArg = route.pendingListName,
                onBack = onBack,
            )
        }

        is Route.FocusTimer -> {
            FocusTimerScreen(taskId = route.taskId, onBack = onBack)
        }

        Route.FocusStats -> {
            FocusStatsScreen(onBack = onBack)
        }

        Route.Habits -> {
            HabitsScreen(onBack = onBack)
        }

        is Route.HabitEdit -> {
            HabitEditScreen(
                id = route.id,
                onBack = onBack,
                onDeleted = {
                    val habitId = route.id
                    if (habitId != null) {
                        onHabitDeleted(habitId)
                    } else {
                        onBack()
                    }
                },
            )
        }

        is Route.HabitDetail -> {
            HabitDetailScreen(id = route.id, onBack = onBack)
        }
    }
}

/**
 * 撤销浮囊：有提示文案时展示紧凑胶囊（图标 + 单行截断说明 +「撤销」），无文案时退化为 56dp 圆钮；
 * 最大宽度限制为 220dp，保证左侧留足净空，不与右下角 MintFab 或居中 BulkBar 碰撞。到 UNDO_MS 自动收起。
 */
@Composable
internal fun UndoButton(
    label: String,
    token: Long,
    onUndo: () -> Unit,
    onTimeout: () -> Unit,
) {
    LaunchedEffect(token) {
        delay(UNDO_MS.toLong())
        onTimeout()
    }
    val undoText = stringResource(R.string.undo)
    val a11yDesc = if (label.isNotBlank()) "$label，$undoText" else undoText
    val baseModifier =
        if (label.isBlank()) {
            Modifier.size(56.dp)
        } else {
            Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp, max = 220.dp)
        }
    val glassEnabled = LocalLiquidGlassEnabled.current
    Surface(
        shape = CircleShape,
        color = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = if (glassEnabled) 6.dp else 3.dp, // ui-lint-ok: 悬浮撤回键与液态玻璃底栏层级对齐
        modifier =
            baseModifier
                .then(if (glassEnabled) Modifier.liquidGlass(CircleShape, LiquidGlassStyle.Regular) else Modifier)
                .mintClickable(role = Role.Button) { onUndo() }
                .semantics(mergeDescendants = true) { contentDescription = a11yDesc },
    ) {
        if (label.isBlank()) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.AutoMirrored.Rounded.Undo,
                    null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp),
                )
            }
        } else {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Undo,
                    null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    undoText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

private const val UNDO_MS = 4500

internal fun focusReturnDisplayMinutes(
    active: FocusTimerState,
    nowMs: Long,
): Int =
    if (active.mode == FocusMode.POMODORO) {
        val remaining = active.remainingMs(nowMs).coerceAtLeast(0L)
        ((remaining + 59_999L) / 60_000L).toInt()
    } else {
        (active.elapsedMs(nowMs).coerceAtLeast(0L) / 60_000L).toInt()
    }

private fun formatFocusReturnMinutes(
    resources: Resources,
    minutes: Int,
): String {
    val safeMinutes = minutes.coerceAtLeast(0)
    return when {
        safeMinutes < 60 -> resources.getString(R.string.focus_minutes_short, safeMinutes)
        safeMinutes % 60 == 0 -> resources.getString(R.string.dur_h, safeMinutes / 60)
        else -> resources.getString(R.string.dur_h_m, safeMinutes / 60, safeMinutes % 60)
    }
}

// ui-lint-ok: floating focus timer return overlay pill
@Composable
private fun FocusReturnPill(
    active: FocusTimerState,
    taskTitle: String,
    focusTimer: FocusTimerManager,
    tickerActive: Boolean,
    onOpenTimer: () -> Unit,
    onTogglePauseResume: () -> Unit,
) {
    LocalRecompositionCounter.current?.invoke("FocusReturnPill")
    val powerSaveMode = LocalPowerSaveMode.current
    DisposableEffect(focusTimer, tickerActive) {
        if (!tickerActive) {
            onDispose {}
        } else {
            val unregister = focusTimer.registerUiConsumer(FocusTickCadence.MINUTE)
            onDispose { unregister() }
        }
    }
    val nowMsState = focusTimer.nowMs.collectAsStateWithLifecycle()
    val displayMinutesState =
        remember(active, nowMsState) {
            derivedStateOf { focusReturnDisplayMinutes(active, nowMsState.value) }
        }
    val isRunning = active.isRunning
    val isBreak = active.phase.isBreak
    val scheme = MaterialTheme.colorScheme
    val accent = if (isBreak) scheme.tertiary else scheme.primary
    val resources = LocalResources.current
    val toggleDesc = stringResource(if (isRunning) R.string.focus_pause else R.string.focus_resume)

    val glassEnabled = LocalLiquidGlassEnabled.current && !powerSaveMode
    Surface(
        shape = CircleShape,
        color = if (glassEnabled) Color.Transparent else scheme.surfaceContainerHigh,
        shadowElevation = if (glassEnabled) 6.dp else 3.dp, // ui-lint-ok: 悬浮专注返回胶囊与液态玻璃底栏层级对齐
        modifier =
            Modifier
                .heightIn(min = 48.dp)
                .widthIn(min = 148.dp, max = 280.dp)
                .then(if (glassEnabled) Modifier.liquidGlass(CircleShape, LiquidGlassStyle.Regular) else Modifier)
                .mintClickable(role = Role.Button, onClick = onOpenTimer)
                .semantics {
                    val timeText = formatFocusReturnMinutes(resources, displayMinutesState.value)
                    contentDescription = resources.getString(R.string.focus_return_pill_cd, taskTitle, timeText)
                }.testTag("focus_return_pill"),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = taskTitle,
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            FocusReturnPillClockText(
                minutesProvider = { displayMinutesState.value },
                color = accent,
            )
            IconButton(
                onClick = onTogglePauseResume,
                modifier = Modifier.testTag("focus_return_pill_toggle"),
            ) {
                Icon(
                    imageVector = if (isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = toggleDesc,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun FocusReturnPillClockText(
    minutesProvider: () -> Int,
    color: Color,
) {
    LocalRecompositionCounter.current?.invoke("FocusReturnPillClockText")
    val resources = LocalResources.current
    val timeText = formatFocusReturnMinutes(resources, minutesProvider())
    Text(
        text = timeText,
        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
        fontWeight = FontWeight.SemiBold,
        color = color,
        maxLines = 1,
    )
}

internal fun isTabsOccluded(motion: RouteStackMotion): Boolean {
    val current = motion.currentEntry ?: return false
    val inTransition = motion.inTransition
    if (inTransition && motion.pushing && current.depth == 1 && motion.outgoingEntry == null) {
        return false
    }
    if (!inTransition && current.depth == 1 && motion.livePredictiveId == current.id) {
        val liveP = motion.livePredictiveProgress.value.coerceIn(0f, 1f)
        if (liveP > 0.001f) return false
    }
    return true
}

@Composable
internal fun Tabs(
    nav: Nav,
    onRoute: Boolean,
    motion: RouteStackMotion,
    backdrop: LiquidGlassBackdrop,
    tabContent: (@Composable (Tab) -> Unit)? = null,
) {
    // 首次访问再按需挂载，已访问 Tab 在本次会话内常驻保留滚动与状态，不再冷启预热未访问 Tab。
    val visited = remember { mutableStateMapOf<Tab, Boolean>().apply { put(nav.tab, true) } }
    SideEffect {
        visited[nav.tab] = true
    }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(nav.tab) { focusManager.clearFocus(force = true) }

    val onRouteState = rememberUpdatedState(onRoute)
    val notOnRouteState = rememberUpdatedState(!onRoute)
    val scrimColor = MaterialTheme.colorScheme.scrim

    val rootOwner = LocalNavigationEventDispatcherOwner.current

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val occluded = isTabsOccluded(motion)
                alpha = if (occluded) 0f else 1f
                if (occluded) {
                    scaleX = 1f
                    scaleY = 1f
                    translationX = 0f
                    return@graphicsLayer
                }
                val w = size.width
                val outgoing = motion.outgoingEntry
                val current = motion.currentEntry
                val inTransition = motion.inTransition
                val t = motion.anim.value.coerceIn(0f, 1f)
                val pred = motion.predictiveExit
                val liveP =
                    if (!inTransition && current != null && current.depth == 1 && motion.livePredictiveId == current.id) {
                        motion.livePredictiveProgress.value.coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                when {
                    !inTransition && current != null && current.depth == 1 && liveP > 0.001f -> {
                        val rem = 1f - liveP
                        val sc = 1f - 0.04f * rem
                        scaleX = sc
                        scaleY = sc
                        translationX = -w * 0.03f * rem
                    }

                    // Pushing from Tabs (depth 0) -> depth 1
                    inTransition && motion.pushing && current != null && current.depth == 1 && outgoing == null -> {
                        scaleX = 1f
                        scaleY = 1f
                        translationX = -w * 0.20f * t
                    }

                    // Popping back to Tabs (current == null)
                    inTransition && !motion.pushing && current == null -> {
                        if (pred != null) {
                            val rem = (1f - pred.progress) * (1f - t)
                            val sc = 1f - 0.04f * rem
                            scaleX = sc
                            scaleY = sc
                            translationX = -w * 0.03f * rem
                        } else {
                            scaleX = 1f
                            scaleY = 1f
                            translationX = -w * 0.20f * (1f - t)
                        }
                    }

                    else -> {
                        scaleX = 1f
                        scaleY = 1f
                        translationX = 0f
                    }
                }
            }.drawWithContent {
                if (isTabsOccluded(motion)) return@drawWithContent
                drawContent()
                val outgoing = motion.outgoingEntry
                val current = motion.currentEntry
                val inTransition = motion.inTransition
                val t = motion.anim.value.coerceIn(0f, 1f)
                val pred = motion.predictiveExit
                val liveP =
                    if (!inTransition && current != null && current.depth == 1 && motion.livePredictiveId == current.id) {
                        motion.livePredictiveProgress.value.coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                val scrimAlpha =
                    when {
                        !inTransition && current != null && current.depth == 1 && liveP > 0.001f -> {
                            0.14f * (1f - liveP)
                        }

                        inTransition && motion.pushing && current != null && current.depth == 1 && outgoing == null -> {
                            0.14f * t
                        }

                        inTransition && !motion.pushing && current == null -> {
                            if (pred != null) 0.14f * (1f - pred.progress) * (1f - t) else 0.14f * (1f - t)
                        }

                        else -> {
                            0f
                        }
                    }
                if (scrimAlpha > 0.001f) {
                    drawRect(scrimColor.copy(alpha = scrimAlpha))
                }
            }.tabSemantics(notOnRouteState)
            .blockPointer(onRouteState),
    ) {
        val tabSheetOpen = remember { mutableStateMapOf<Tab, Boolean>() }
        val activeSheetOpen = !onRoute && tabSheetOpen[nav.tab] == true
        LaunchedEffect(activeSheetOpen) {
            nav.sheetOpen = activeSheetOpen
        }
        DisposableEffect(Unit) {
            onDispose { nav.sheetOpen = false }
        }
        Box(
            Modifier
                .fillMaxSize()
                .liquidGlassSource(backdrop, active = !onRoute)
                .graphicsLayer {
                    val tp = motion.tabBackProgress.value.coerceIn(0f, 1f)
                    if (tp > 0.001f && !onRoute) {
                        val dir = if (motion.tabSwipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                        val maxTy = 16.dp.toPx()
                        val sc = 1f - 0.05f * tp
                        scaleX = sc
                        scaleY = sc
                        translationX = dir * size.width * 0.03f * tp
                        translationY = (motion.tabDeltaY.value * 0.08f).coerceIn(-maxTy, maxTy)
                        alpha = 1f - 0.15f * tp
                    } else {
                        scaleX = 1f
                        scaleY = 1f
                        translationX = 0f
                        translationY = 0f
                        alpha = 1f
                    }
                },
        ) {
            val tabSettings by LocalApp.current.settings.flow
                .collectAsStateWithLifecycle()
            if (tabSettings.timetableCardStyle.hasWallpaper) {
                val isTimetableTab = nav.tab == Tab.TIMETABLE
                val useOtherScreenWallpaper = !isTimetableTab && tabSettings.wallpaperAllScreens
                TimetableWallpaperLayer(
                    style = tabSettings.timetableCardStyle,
                    blurDp =
                        if (useOtherScreenWallpaper) {
                            tabSettings.otherWallpaperBlurDp.coerceIn(8f, 48f).dp
                        } else {
                            tabSettings.timetableWallpaperBlurDp.coerceIn(0f, 36f).dp
                        },
                    scrimAlphaOverride =
                        if (useOtherScreenWallpaper) {
                            tabSettings.otherWallpaperDim.coerceIn(0f, 0.80f)
                        } else {
                            null
                        },
                    visible = isTimetableTab || tabSettings.wallpaperAllScreens,
                )
            }
            val lifecycleOwner = LocalLifecycleOwner.current
            val lifecycleState = lifecycleOwner.lifecycle.currentStateAsState()
            Tab.entries.forEach { tab ->
                val isCurrentTab = tab == nav.tab
                if (visited[tab] == true || isCurrentTab) {
                    key(tab) {
                        val isTabActive = isCurrentTab && !onRoute
                        val isTabActiveState = rememberUpdatedState(isTabActive)
                        val visibleState =
                            remember(tab, lifecycleState) {
                                derivedStateOf {
                                    isTabActiveState.value && lifecycleState.value.isAtLeast(Lifecycle.State.STARTED)
                                }
                            }

                        val blockedState = remember(tab) { mutableStateOf(!isTabActive) }
                        blockedState.value = !isTabActive

                        val tabAlphaState =
                            animateFloatAsState(
                                targetValue = if (isCurrentTab) 1f else 0f,
                                animationSpec = if (isCurrentTab) MintTheme.effects() else snap(),
                                label = "tab-alpha-${tab.name}",
                            )

                        // 结构性隔离非活跃 Tab 的返回事件分发：隐藏态或被二级页覆盖时，
                        // 即使 Tab 内部页面漏检 LocalTabVisible 也绝不可能截获系统返回。
                        val tabNavEventOwner =
                            rememberNavigationEventDispatcherOwner(enabled = isTabActive, parent = rootOwner)

                        // 保持 Modifier 链结构绝对稳定：
                        // - graphicsLayer 在 draw 阶段读取透明度，切 Tab 时不触发子树重组与 measure/layout
                        // - tabSemantics 保持 Modifier 节点结构稳定，仅在内部设置 invisibleToUser
                        // - blockPointer 保持 pointerInput 节点稳定，在触摸事件处理时读取状态并拦截
                        Box(
                            Modifier
                                .zIndex(if (isCurrentTab) 1f else 0f)
                                .fillMaxSize()
                                .graphicsLayer { alpha = tabAlphaState.value }
                                .drawWithContent {
                                    if (isTabsOccluded(motion)) return@drawWithContent
                                    drawContent()
                                }.tabSemantics(visibleState)
                                .blockPointer(blockedState),
                        ) {
                            CompositionLocalProvider(
                                LocalTabVisible provides visibleState,
                                LocalNavigationEventDispatcherOwner provides tabNavEventOwner,
                            ) {
                                ProvideMintModalScope(
                                    active = isTabActive,
                                    onSheetOpenChange = { open -> tabSheetOpen[tab] = open },
                                ) {
                                    if (tabContent != null) {
                                        tabContent(tab)
                                    } else {
                                        when (tab) {
                                            Tab.TODAY -> TodayScreen()
                                            Tab.TIMETABLE -> TimetableScreen(renderWallpaper = false)
                                            Tab.CALENDAR -> CalendarScreen()
                                            Tab.TODO -> TodoScreen()
                                            Tab.ME -> SettingsScreen()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // zIndex(2f)：底栏必须压在所有 Tab 绘制层之上，否则被全屏 Tab 层挡住点击。
        // 仅在快速添加或底部抽屉模态层展开时让位，路由推入/返回时随底层 Tabs 一起平顺视差移动。
        AnimatedVisibility(
            visible = !nav.composerOpen && !nav.sheetOpen,
            enter = fadeIn(MintTheme.effects()) + slideInVertically(MintTheme.spec()) { it / 2 },
            exit = fadeOut(MintTheme.fastEffects()) + slideOutVertically(MintTheme.tuckExit()) { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter).zIndex(2f),
        ) {
            CompositionLocalProvider(LocalLiquidGlassBackdrop provides backdrop) {
                FloatingNavBar(nav.tab, nav::select, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

/** 隐藏页面拦截所有指针事件（Initial 消费），防止穿透到下层 Tab 的滚动/点击。保持 pointerInput 结构稳定。 */
private fun Modifier.blockPointer(shouldBlockState: State<Boolean>): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (shouldBlockState.value) {
                    event.changes.forEach { it.consume() }
                }
            }
        }
    }

/** 语义门控：隐藏态设置 hideFromAccessibility，保持 Modifier 节点稳定不动态增删。 */
private fun Modifier.tabSemantics(visibleState: State<Boolean>): Modifier =
    semantics {
        if (!visibleState.value) {
            hideFromAccessibility()
        }
    }
