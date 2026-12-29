package app.goke.ui.screens

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.AlarmManagerCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.BuildConfig
import app.goke.R
import app.goke.core.agenda.Agenda
import app.goke.core.agenda.CountdownSchedule
import app.goke.core.agenda.ExamSchedule
import app.goke.core.jxfw.JxfwParse
import app.goke.core.jxfw.TzcsParse
import app.goke.core.todo.QuickAddConfig
import app.goke.core.workstudy.WorkStudyLogic
import app.goke.data.CURRENT_TELEMETRY_NOTICE_VERSION
import app.goke.data.CourseColorMode
import app.goke.data.DarkMode
import app.goke.data.DownloadError
import app.goke.data.InstallLaunchResult
import app.goke.data.ReleaseInfo
import app.goke.data.Settings
import app.goke.data.Telemetry
import app.goke.data.ThemeContrast
import app.goke.data.ThemePaletteStyle
import app.goke.data.ThemeSource
import app.goke.data.TimetableCardStyle
import app.goke.data.UpdateCheckResult
import app.goke.data.UpdateChecker
import app.goke.data.UpdateDownloadState
import app.goke.data.UpdateInterval
import app.goke.debug.DebugHooks
import app.goke.hotwater.HotWaterPhase
import app.goke.notify.Notifications
import app.goke.notify.ReminderScheduler
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.LocalTabVisible
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.FeedbackBottomSheet
import app.goke.ui.components.FlatOptionGroup
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.LiquidGlassStyle
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintLinearProgressIndicator
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.MinutesDialSheet
import app.goke.ui.components.NavListInset
import app.goke.ui.components.NavRow
import app.goke.ui.components.QqGroupCardDialog
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.Tag
import app.goke.ui.components.TimeDialSheet
import app.goke.ui.components.TimetableWallpaperLayer
import app.goke.ui.components.TonalField
import app.goke.ui.components.TonalIconBadge
import app.goke.ui.components.ValueRow
import app.goke.ui.components.liquidGlass
import app.goke.ui.components.liquidGlassSource
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberLiquidGlassBackdrop
import app.goke.ui.icons.BatterySaver
import app.goke.ui.icons.CalendarMonth
import app.goke.ui.icons.CalendarViewWeek
import app.goke.ui.icons.Checklist
import app.goke.ui.icons.Event
import app.goke.ui.icons.FilterList
import app.goke.ui.icons.FitnessCenter
import app.goke.ui.icons.Flag
import app.goke.ui.icons.Grade
import app.goke.ui.icons.LaptopMac
import app.goke.ui.icons.LocalShipping
import app.goke.ui.icons.MeetingRoom
import app.goke.ui.icons.NotificationsActive
import app.goke.ui.icons.NotificationsNone
import app.goke.ui.icons.Palette
import app.goke.ui.icons.RestartAlt
import app.goke.ui.icons.School
import app.goke.ui.icons.SwapVert
import app.goke.ui.icons.Terminal
import app.goke.ui.icons.Tune
import app.goke.ui.icons.WaterDrop
import app.goke.ui.icons.Widgets
import app.goke.ui.icons.Work
import app.goke.ui.liveSnapshot
import app.goke.ui.postToast
import app.goke.ui.reduceMotion
import app.goke.ui.settingsState
import app.goke.ui.theme.LocalForegroundBlurDp
import app.goke.ui.theme.LocalLiquidGlassEnabled
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.util.Locale
import kotlin.math.roundToInt
import android.provider.Settings as AndroidSettings

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val st = settingsState()
    val reduce = reduceMotion()
    val listState = rememberLazyListState()
    val tabVisibleState = LocalTabVisible.current
    val focusManager = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    var searching by rememberSaveable { mutableStateOf(false) }
    var queryText by rememberSaveable { mutableStateOf("") }
    val searchCatalog = remember(ctx) { buildSettingsSearchCatalog(ctx) }
    val searchMatches =
        remember(queryText, searching, searchCatalog) {
            if (searching && queryText.isNotBlank()) searchSettings(queryText, searchCatalog) else emptyList()
        }

    BackHandler(enabled = tabVisibleState.value && searching) {
        searching = false
        queryText = ""
        focusManager.clearFocus()
    }
    LaunchedEffect(searching, tabVisibleState.value) {
        if (searching && tabVisibleState.value) searchFocus.requestFocus()
    }
    LaunchedEffect(searching, queryText) {
        if (searching && queryText.isNotBlank()) listState.scrollToItem(0)
    }

    // 权限入口行与桌面小组件行需要实时状态：切到本 Tab 或从子页/系统设置回来后在异步协程中重算
    var permOkCount by remember { mutableIntStateOf(4) }
    var widgetAddedCount by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    fun refreshStatus() {
        scope.launch {
            val (count, widgets) =
                withContext(Dispatchers.IO) {
                    permGrantedCount(ctx) to totalAddedWidgets(ctx)
                }
            if (permOkCount != count) permOkCount = count
            if (widgetAddedCount != widgets) widgetAddedCount = widgets
        }
    }
    LaunchedEffect(tabVisibleState) {
        snapshotFlow { tabVisibleState.value }.collect { visible ->
            if (visible) refreshStatus()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (tabVisibleState.value) refreshStatus()
    }
    LaunchedEffect(nav.reselect, reduce) {
        if (nav.reselect > 0 && nav.tab == Tab.ME) {
            if (reduce) listState.scrollToItem(0) else listState.animateScrollToItem(0)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .fillMaxHeight()
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .imePadding(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.tab_me),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    onClick = {
                        val next = !searching
                        searching = next
                        if (!next) {
                            queryText = ""
                            focusManager.clearFocus()
                        }
                    },
                    modifier = Modifier.testTag("settings_search_toggle"),
                ) {
                    MintContentSwap(
                        targetState = searching,
                        contentAlignment = Alignment.Center,
                        label = "settings-search-icon",
                    ) { isSearching ->
                        Icon(
                            imageVector = if (isSearching) Icons.Rounded.Close else Icons.Rounded.FilterList,
                            contentDescription =
                                stringResource(
                                    if (isSearching) R.string.settings_search_close_cd else R.string.settings_search_cd,
                                ),
                        )
                    }
                }
                IconButton(onClick = { nav.openGlobalSearch() }) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.global_search_open),
                    )
                }
            }
            SettingsSearchBar(
                visible = searching,
                queryText = queryText,
                searchFocus = searchFocus,
                onQueryChange = { queryText = it },
                onClearQuery = { queryText = "" },
                onSearchSubmit = { focusManager.clearFocus() },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
            LazyColumn(
                state = listState,
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = NavListInset),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (searching && queryText.isNotBlank()) {
                    if (searchMatches.isEmpty()) {
                        item(key = "search_empty", contentType = "search_empty") {
                            EmptyState(
                                title = stringResource(R.string.settings_search_empty_title),
                                modifier = Modifier.testTag("settings_search_empty"),
                                hint = stringResource(R.string.settings_search_empty_hint),
                                icon = Icons.Rounded.Search,
                                actionLabel = stringResource(R.string.settings_search_clear_action),
                                onAction = { queryText = "" },
                            )
                        }
                    } else {
                        item(key = "search_header", contentType = "search_header") {
                            SectionLabel(stringResource(R.string.settings_search_results_header, searchMatches.size))
                        }
                        items(searchMatches, key = { it.item.id }, contentType = { "search_result" }) { match ->
                            SettingsSearchResultRow(
                                match = match,
                                onClick = {
                                    focusManager.clearFocus()
                                    nav.push(match.item.route)
                                },
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = MintTheme.effects(),
                                        placementSpec = MintTheme.spec(),
                                        fadeOutSpec = MintTheme.fastEffects(),
                                    ),
                            )
                        }
                    }
                } else {
                    item(key = "campus_hub_card", contentType = "campus_card") {
                        CampusHubCard { nav.push(Route.Jxfw()) }
                    }
                    item(key = "academic_section", contentType = "form_section") {
                        val noticesState by app.jxfw.noticesState.collectAsStateWithLifecycle()
                        val unreadNotices = noticesState.activeUnreadIds.size
                        ExpressiveGroup(title = stringResource(R.string.me_section_academic)) {
                            item {
                                NavRow(
                                    stringResource(R.string.edit_timetable),
                                    null,
                                    Icons.Rounded.CalendarViewWeek,
                                ) { nav.push(Route.EditTimetable()) }
                            }
                            item {
                                NavRow(
                                    stringResource(R.string.jxfw_notices_title),
                                    null,
                                    Icons.Rounded.NotificationsNone,
                                    trailing =
                                        unreadNotices
                                            .takeIf { it > 0 }
                                            ?.let { stringResource(R.string.me_notices_unread, it) },
                                ) { nav.push(Route.JxfwNotices) }
                            }
                            item { GradesNavRow { nav.push(Route.Grades) } }
                            item { ExamsNavRow { nav.push(Route.Exams) } }
                            item { CountdownsNavRow { nav.push(Route.Countdowns()) } }
                            item { PhysicalTestNavRow { nav.push(Route.PhysicalTest) } }
                            item { ErkeNavRow { nav.push(Route.Erke) } }
                            item {
                                NavRow(
                                    stringResource(R.string.xk_title),
                                    null,
                                    Icons.Rounded.Checklist,
                                ) { nav.push(Route.CourseSelection) }
                            }
                            item {
                                NavRow(
                                    stringResource(R.string.eval_title),
                                    null,
                                    Icons.Rounded.Edit,
                                ) { nav.push(Route.Evaluation()) }
                            }
                        }
                    }
                    item(key = "campus_tools_section", contentType = "form_section") {
                        val hwState by app.hotWater.state.collectAsStateWithLifecycle()
                        val hwTrailing =
                            when {
                                !hwState.isBound -> {
                                    stringResource(R.string.hotwater_status_unbound)
                                }

                                hwState.phase == HotWaterPhase.VALVE_OPEN -> {
                                    stringResource(R.string.hotwater_status_open)
                                }

                                hwState.lastCheckAt > 0L -> {
                                    stringResource(R.string.hotwater_can_use_amount, hwState.canUseAmount / 100.0)
                                }

                                else -> {
                                    stringResource(R.string.hotwater_status_bound)
                                }
                            }
                        ExpressiveGroup(title = stringResource(R.string.me_section_campus_tools)) {
                            item {
                                NavRow(
                                    stringResource(R.string.classroom_title),
                                    null,
                                    Icons.Rounded.MeetingRoom,
                                ) { nav.push(Route.Classroom) }
                            }
                            item {
                                NavRow(
                                    stringResource(R.string.hotwater_title),
                                    null,
                                    Icons.Rounded.WaterDrop,
                                    trailing = hwTrailing,
                                ) { nav.push(Route.HotWater) }
                            }
                            item {
                                NavRow(
                                    stringResource(R.string.parcel_title),
                                    null,
                                    Icons.Rounded.LocalShipping,
                                    trailing = stringResource(if (st.parcelEnabled) R.string.parcel_status_on else R.string.parcel_status_off),
                                ) { nav.push(Route.Parcel) }
                            }
                            item {
                                NavRow(
                                    stringResource(R.string.show_title),
                                    null,
                                    Icons.Rounded.Event,
                                    trailing = stringResource(if (st.showSmsEnabled) R.string.parcel_status_on else R.string.parcel_status_off),
                                ) { nav.push(Route.ShowSms) }
                            }
                            item { WorkStudyNavRow { nav.push(Route.WorkStudy) } }
                            item { RepairNavRow { nav.push(Route.Repair) } }
                        }
                    }
                    item(key = "settings_section", contentType = "form_section") {
                        val sourceLabel =
                            when (st.themeSource) {
                                ThemeSource.DYNAMIC -> stringResource(R.string.theme_dynamic)
                                ThemeSource.CUSTOM -> stringResource(R.string.theme_custom)
                            }
                        val enabledReminders =
                            listOf(st.remindCourse, st.remindExam, st.remindTask, st.remindEvent, st.dailyDigest, st.eveningDigest).count { it }
                        val anyNotifFeature = enabledReminders > 0 || st.quickAddNotif || st.autoMute
                        val remindersTrailing =
                            when {
                                anyNotifFeature && permOkCount < 4 -> permStatusDesc(permOkCount)
                                enabledReminders > 0 -> stringResource(R.string.reminders_enabled_count, enabledReminders)
                                else -> stringResource(R.string.reminders_status_off)
                            }
                        ExpressiveGroup(title = stringResource(R.string.me_section_settings)) {
                            item {
                                NavRow(stringResource(R.string.appearance), null, Icons.Rounded.Palette, trailing = sourceLabel) { nav.push(Route.Appearance) }
                            }
                            item {
                                NavRow(
                                    stringResource(R.string.timetable_card_style),
                                    null,
                                    Icons.Rounded.CalendarViewWeek,
                                    trailing = formatTimetableCardStyleSummary(ctx, st.timetableCardStyle),
                                ) { nav.push(Route.TimetableStyle) }
                            }
                            item {
                                NavRow(stringResource(R.string.prefs_title), null, Icons.Rounded.Tune) { nav.push(Route.Preferences) }
                            }
                            item {
                                NavRow(
                                    stringResource(R.string.reminders_title),
                                    null,
                                    Icons.Rounded.NotificationsActive,
                                    trailing = remindersTrailing,
                                ) { nav.push(Route.Reminders) }
                            }
                            item {
                                NavRow(
                                    stringResource(R.string.widgets_title),
                                    null,
                                    Icons.Rounded.Widgets,
                                    trailing =
                                        if (widgetAddedCount > 0) {
                                            stringResource(R.string.widgets_added_count, widgetAddedCount)
                                        } else {
                                            stringResource(R.string.widgets_available_count, WidgetSpec.entries.size)
                                        },
                                ) { nav.push(Route.Widgets) }
                            }
                            item {
                                NavRow(
                                    stringResource(R.string.reliability_title),
                                    null,
                                    Icons.Rounded.BatterySaver,
                                    trailing = permStatusDesc(permOkCount),
                                ) { nav.push(Route.Reliability) }
                            }
                        }
                    }
                    item(key = "data_connect_section", contentType = "form_section") {
                        ExpressiveGroup(title = stringResource(R.string.me_section_data_connect)) {
                            item { CalendarSyncNavRow { nav.push(Route.CalendarSync) } }
                            item { NavRow(stringResource(R.string.data_title), null, Icons.Rounded.SwapVert) { nav.push(Route.Data) } }
                            item { DeveloperToolsNavRow { nav.push(Route.DeveloperTools) } }
                        }
                    }
                    item(key = "about_section", contentType = "form_section") {
                        val hasPendingUpdate =
                            st.pendingUpdateVersion.isNotBlank() &&
                                app.updateChecker.isNewerThanCurrent(st.pendingUpdateVersion)
                        ExpressiveGroup(title = stringResource(R.string.me_section_about)) {
                            item {
                                NavRow(
                                    stringResource(R.string.about_title),
                                    null,
                                    Icons.Rounded.Info,
                                    trailing =
                                        if (hasPendingUpdate) {
                                            stringResource(R.string.update_new_badge_with_version, st.pendingUpdateVersion)
                                        } else {
                                            null
                                        },
                                ) { nav.push(Route.About) }
                            }
                        }
                    }
                    item(key = "debug_mock_section") {
                        DebugHooks.SettingsDebugSection()
                    }
                }
            }
        }
    }
}

@Composable
fun PreferencesScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val st = settingsState()
    val view = LocalView.current

    MintScreen(title = stringResource(R.string.prefs_title), onBack = onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ExpressiveGroup(title = stringResource(R.string.prefs_section_schedule)) {
                item {
                    SwitchRow(stringResource(R.string.week_starts_monday), null, st.weekStartsMonday) { v ->
                        app.settings.update { it.copy(weekStartsMonday = v) }
                    }
                }
            }
            ExpressiveGroup(title = stringResource(R.string.prefs_section_todo)) {
                item {
                    var blockDial by remember { mutableStateOf(false) }
                    ValueRow(stringResource(R.string.default_block_minutes), durationLabel(st.defaultBlockMinutes), onClick = { blockDial = true })
                    if (blockDial) {
                        MinutesDialSheet(st.defaultBlockMinutes, onDismiss = { blockDial = false }) { v ->
                            app.settings.update { it.copy(defaultBlockMinutes = v) }
                        }
                    }
                }
                item {
                    SwitchRow(stringResource(R.string.swap_swipe), stringResource(R.string.swap_swipe_desc), st.swapSwipe) { v ->
                        app.settings.update { it.copy(swapSwipe = v) }
                    }
                }
            }
            ExpressiveGroup(title = stringResource(R.string.prefs_section_feedback)) {
                item {
                    SwitchRow(stringResource(R.string.haptic_feedback), stringResource(R.string.haptic_feedback_desc), st.hapticFeedback) { v ->
                        app.settings.update { it.copy(hapticFeedback = v) }
                        if (v) app.feedback.previewHaptic(view)
                    }
                }
                item {
                    SwitchRow(stringResource(R.string.sound_feedback), stringResource(R.string.sound_feedback_desc), st.soundFeedback) { v ->
                        app.settings.update { it.copy(soundFeedback = v) }
                        if (v) app.feedback.previewSound()
                    }
                }
            }
        }
    }
}

private fun readReminderPermissionSnapshot(ctx: Context): ReminderPermissionSnapshot {
    val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    return ReminderPermissionSnapshot(
        canPostNotifications = Notifications.canPost(ctx),
        areNotificationsEnabled = NotificationManagerCompat.from(ctx).areNotificationsEnabled(),
        dndAccessGranted = nm.isNotificationPolicyAccessGranted,
    )
}

@Composable
private fun ReminderPermissionStatusCard(
    showNotificationCard: Boolean,
    hasEnabledReminder: Boolean,
    showDndCard: Boolean,
    autoMuteEnabled: Boolean,
    onOpenNotificationSettings: () -> Unit,
    onOpenDndSettings: () -> Unit,
) {
    ExpressiveGroup(title = stringResource(R.string.reminders_perm_card_title)) {
        if (showNotificationCard) {
            item {
                ValueRow(
                    stringResource(R.string.reliability_notif),
                    stringResource(R.string.reminders_perm_blocked_status),
                    valueColor = MaterialTheme.colorScheme.error,
                    onClick = onOpenNotificationSettings,
                )
            }
            item {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)) {
                    Text(
                        stringResource(
                            if (hasEnabledReminder) {
                                R.string.reminders_perm_notif_paused_hint
                            } else {
                                R.string.reminders_perm_notif_denied_hint
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onOpenNotificationSettings) {
                            Text(stringResource(R.string.reminders_perm_open_notif_settings))
                        }
                    }
                }
            }
        }
        if (showDndCard) {
            item {
                ValueRow(
                    stringResource(R.string.reminders_perm_dnd_label),
                    stringResource(R.string.reminders_perm_missing_status),
                    valueColor = MaterialTheme.colorScheme.error,
                    onClick = onOpenDndSettings,
                )
            }
            item {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)) {
                    Text(
                        stringResource(
                            if (autoMuteEnabled) {
                                R.string.reminders_perm_dnd_paused_hint
                            } else {
                                R.string.reminders_perm_dnd_denied_hint
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onOpenDndSettings) {
                            Text(stringResource(R.string.reminders_perm_open_dnd_settings))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RemindersScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val st = settingsState()
    var permUiState by remember {
        mutableStateOf(ReminderPermissionGate.initialState(readReminderPermissionSnapshot(ctx)))
    }
    var permOkCount by remember { mutableIntStateOf(4) }
    val scope = rememberCoroutineScope()

    fun openNotificationSettings() {
        runCatching {
            ctx.startActivity(
                Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun openDndSettings() {
        runCatching {
            ctx.startActivity(
                Intent(AndroidSettings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    lateinit var executeAction: (ReminderToggleAction) -> Unit

    val askNotif =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val transition =
                ReminderPermissionGate.onNotificationPermissionResult(
                    state = permUiState,
                    granted = granted,
                    snapshot = readReminderPermissionSnapshot(ctx),
                )
            permUiState = transition.state
            executeAction(transition.action)
        }

    executeAction = { action ->
        when (action) {
            is ReminderToggleAction.CommitToggle -> {
                app.settings.update { ReminderPermissionGate.applyToggle(it, action.toggle, action.enabled) }
            }

            ReminderToggleAction.RequestPostNotifications -> {
                if (Build.VERSION.SDK_INT >= 33) {
                    askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            ReminderToggleAction.OpenNotificationSettings -> {
                openNotificationSettings()
            }

            ReminderToggleAction.OpenDndSettings -> {
                openDndSettings()
            }

            ReminderToggleAction.None -> {}
        }
    }

    fun requestToggle(
        toggle: ReminderToggle,
        targetEnabled: Boolean,
    ) {
        val transition =
            ReminderPermissionGate.onToggleRequested(
                state = permUiState,
                toggle = toggle,
                targetEnabled = targetEnabled,
                snapshot = readReminderPermissionSnapshot(ctx),
                sdkInt = Build.VERSION.SDK_INT,
            )
        permUiState = transition.state
        executeAction(transition.action)
    }

    fun refreshPermCount() {
        scope.launch {
            val count = withContext(Dispatchers.IO) { permGrantedCount(ctx) }
            if (permOkCount != count) permOkCount = count
        }
    }
    LaunchedEffect(Unit) { refreshPermCount() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refreshPermCount()
        val transition =
            ReminderPermissionGate.onResume(
                state = permUiState,
                snapshot = readReminderPermissionSnapshot(ctx),
            )
        permUiState = transition.state
        executeAction(transition.action)
    }

    val hasEnabledReminder = ReminderPermissionGate.hasAnyReminderEnabled(st)
    val showNotificationCard = permUiState.shouldShowNotificationCard(hasEnabledReminder)
    val showDndCard = permUiState.shouldShowDndCard(st.autoMute)

    MintScreen(title = stringResource(R.string.reminders_title), onBack = onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (showNotificationCard || showDndCard) {
                ReminderPermissionStatusCard(
                    showNotificationCard = showNotificationCard,
                    hasEnabledReminder = hasEnabledReminder,
                    showDndCard = showDndCard,
                    autoMuteEnabled = st.autoMute,
                    onOpenNotificationSettings = {
                        val transition = ReminderPermissionGate.onOpenNotificationSettings(permUiState)
                        permUiState = transition.state
                        executeAction(transition.action)
                    },
                    onOpenDndSettings = {
                        val transition = ReminderPermissionGate.onOpenDndSettings(permUiState, st.autoMute)
                        permUiState = transition.state
                        executeAction(transition.action)
                    },
                )
            }
            ExpressiveGroup(title = stringResource(R.string.reminders_section_schedule)) {
                item {
                    Column {
                        SwitchRow(stringResource(R.string.remind_courses), stringResource(R.string.remind_courses_desc), st.remindCourse) { v ->
                            requestToggle(ReminderToggle.REMIND_COURSE, v)
                        }
                        AnimatedVisibility(
                            visible = st.remindCourse,
                            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                        ) {
                            Column {
                                var remindDlg by remember { mutableStateOf(false) }
                                val courseReminders = st.effectiveCourseRemindMinutes
                                ValueRow(
                                    stringResource(R.string.remind_timing),
                                    remindSummaryLabel(courseReminders),
                                    onClick = { remindDlg = true },
                                )
                                if (remindDlg) {
                                    RemindPickDialog(
                                        initial = courseReminders,
                                        hasTime = true,
                                        initialPersistent = false,
                                        onDismiss = { remindDlg = false },
                                        noneLabel = null,
                                        allowEmpty = false,
                                        showPersistent = false,
                                    ) { list, _ ->
                                        if (list.isNotEmpty()) {
                                            app.settings.update {
                                                it.copy(
                                                    courseRemindMinutes = list.first(),
                                                    courseRemindMinutesList = list,
                                                )
                                            }
                                        }
                                        remindDlg = false
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Column {
                        SwitchRow(stringResource(R.string.remind_exams), stringResource(R.string.remind_exams_desc), st.remindExam) { v ->
                            requestToggle(ReminderToggle.REMIND_EXAM, v)
                        }
                        AnimatedVisibility(
                            visible = st.remindExam,
                            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                        ) {
                            Column {
                                var examRemindDlg by remember { mutableStateOf(false) }
                                val examReminders = st.effectiveExamRemindMinutes
                                val summary =
                                    if (st.examRemindPersistent) {
                                        "${remindSummaryLabel(examReminders)} · ${stringResource(R.string.remind_persistent)}"
                                    } else {
                                        remindSummaryLabel(examReminders)
                                    }
                                ValueRow(
                                    stringResource(R.string.remind_timing),
                                    summary,
                                    onClick = { examRemindDlg = true },
                                )
                                if (examRemindDlg) {
                                    RemindPickDialog(
                                        initial = examReminders,
                                        hasTime = true,
                                        initialPersistent = st.examRemindPersistent,
                                        onDismiss = { examRemindDlg = false },
                                        noneLabel = null,
                                        allowEmpty = false,
                                        showPersistent = true,
                                    ) { list, persistent ->
                                        if (list.isNotEmpty()) {
                                            app.settings.update {
                                                it.copy(
                                                    examRemindMinutesList = list,
                                                    examRemindPersistent = persistent,
                                                )
                                            }
                                        }
                                        examRemindDlg = false
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    SwitchRow(stringResource(R.string.remind_tasks), null, st.remindTask) { v ->
                        requestToggle(ReminderToggle.REMIND_TASK, v)
                    }
                }
                item {
                    SwitchRow(stringResource(R.string.remind_events), null, st.remindEvent) { v ->
                        requestToggle(ReminderToggle.REMIND_EVENT, v)
                    }
                }
                item {
                    SwitchRow(stringResource(R.string.remind_live_class), stringResource(R.string.remind_live_class_desc), st.liveClassEnabled) { v ->
                        requestToggle(ReminderToggle.LIVE_CLASS, v)
                    }
                }
            }
            val snap = liveSnapshot()
            val subState by app.calendarSubscriptions.state.collectAsStateWithLifecycle()
            val subscribedEvents = remember(subState) { subState.enabledOverlayEvents }
            ExpressiveGroup(title = stringResource(R.string.reminders_section_digest)) {
                item {
                    Column {
                        SwitchRow(stringResource(R.string.remind_digest_morning), stringResource(R.string.remind_digest_desc), st.dailyDigest) { v ->
                            requestToggle(ReminderToggle.DAILY_DIGEST, v)
                        }
                        AnimatedVisibility(
                            visible = st.dailyDigest,
                            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                        ) {
                            Column {
                                var pickTime by remember { mutableStateOf(false) }
                                ValueRow(
                                    stringResource(R.string.digest_time),
                                    "%02d:%02d".format(st.digestHour, st.digestMinute),
                                    onClick = { pickTime = true },
                                )
                                if (pickTime) {
                                    TimeDialSheet(LocalTime.of(st.digestHour, st.digestMinute), onDismiss = { pickTime = false }) { time ->
                                        app.settings.update { it.copy(digestHour = time.hour, digestMinute = time.minute) }
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Column {
                        SwitchRow(
                            stringResource(R.string.remind_evening_digest),
                            stringResource(R.string.remind_evening_digest_desc),
                            st.eveningDigest,
                        ) { v ->
                            requestToggle(ReminderToggle.EVENING_DIGEST, v)
                        }
                        AnimatedVisibility(
                            visible = st.eveningDigest,
                            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                        ) {
                            Column {
                                var pickEveningTime by remember { mutableStateOf(false) }
                                val eveningTimeLabel = "%02d:%02d".format(st.eveningDigestHour, st.eveningDigestMinute)
                                ValueRow(
                                    stringResource(R.string.evening_digest_time),
                                    eveningTimeLabel,
                                    onClick = { pickEveningTime = true },
                                )
                                if (pickEveningTime) {
                                    TimeDialSheet(
                                        LocalTime.of(st.eveningDigestHour, st.eveningDigestMinute),
                                        onDismiss = { pickEveningTime = false },
                                    ) { time ->
                                        app.settings.update { it.copy(eveningDigestHour = time.hour, eveningDigestMinute = time.minute) }
                                    }
                                }
                                val livePreviewBody =
                                    remember(snap, subscribedEvents, st.defaultBlockMinutes) {
                                        val tomorrow = LocalDate.now().plusDays(1)
                                        val items =
                                            Agenda.forDay(
                                                snap,
                                                tomorrow,
                                                st.defaultBlockMinutes,
                                                subscribedEvents = subscribedEvents,
                                            )
                                        ReminderScheduler.formatDigestSummary(ctx, items, isEvening = true)
                                    }
                                EveningDigestPreviewCard(
                                    livePreviewBody = livePreviewBody,
                                    eveningTimeLabel = eveningTimeLabel,
                                )
                            }
                        }
                    }
                }
            }
            ExpressiveGroup(title = stringResource(R.string.reminders_section_assist)) {
                item {
                    SwitchRow(stringResource(R.string.quick_notif_row), stringResource(R.string.quick_notif_desc), st.quickAddNotif) { v ->
                        requestToggle(ReminderToggle.QUICK_ADD_NOTIF, v)
                    }
                }
                item {
                    SwitchRow(stringResource(R.string.auto_mute), stringResource(R.string.auto_mute_desc), st.autoMute) { v ->
                        requestToggle(ReminderToggle.AUTO_MUTE, v)
                    }
                }
            }
            ExpressiveGroup(title = stringResource(R.string.reminders_section_delivery)) {
                item {
                    ReliabilityNavRow(permOkCount = { permOkCount }) { nav.push(Route.Reliability) }
                }
            }
            val qCfg = st.quickAddConfig
            val kw = qCfg.normalizedKeyword
            var kwDlg by remember { mutableStateOf(false) }
            var normalDlg by remember { mutableStateOf(false) }
            var bangDlg by remember { mutableStateOf(false) }
            ExpressiveGroup(title = stringResource(R.string.reminders_section_quick_add)) {
                item {
                    ValueRow(
                        stringResource(R.string.quick_remind_keyword),
                        kw.ifEmpty { stringResource(R.string.quick_remind_keyword_off) },
                        onClick = { kwDlg = true },
                    )
                }
                if (kw.isNotEmpty()) {
                    item {
                        ValueRow(
                            kw,
                            remindSummaryLabel(qCfg.effectiveRemindMinutes),
                            onClick = { normalDlg = true },
                        )
                    }
                    item {
                        val bangSummary =
                            if (st.quickRemindBangPersistent) {
                                "${remindSummaryLabel(qCfg.effectivePersistentRemindMinutes)} · ${stringResource(R.string.remind_persistent)}"
                            } else {
                                remindSummaryLabel(qCfg.effectivePersistentRemindMinutes)
                            }
                        ValueRow(
                            "$kw!",
                            bangSummary,
                            onClick = { bangDlg = true },
                        )
                    }
                }
                if (qCfg != QuickAddConfig.DEFAULT) {
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .mintClickable(pressedScale = 0.98f, role = Role.Button) {
                                    app.settings.update {
                                        it.copy(
                                            quickRemindKeyword = QuickAddConfig.DEFAULT_REMIND_KEYWORD,
                                            quickRemindMinutesList = QuickAddConfig.DEFAULT_REMIND_MINUTES,
                                            quickRemindPersistentMinutesList = QuickAddConfig.DEFAULT_REMIND_MINUTES,
                                            quickRemindBangPersistent = true,
                                        )
                                    }
                                }.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                stringResource(R.string.reset_default),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            if (kwDlg) {
                var draft by remember { mutableStateOf(kw) }
                MintAlertDialog(
                    onDismissRequest = { kwDlg = false },
                    title = { Text(stringResource(R.string.quick_remind_keyword)) },
                    text = {
                        TonalField(
                            label = "",
                            value = draft,
                            onChange = { raw ->
                                val cleaned = raw.replace(Regex("[\\s!！#@/]"), "").take(8)
                                draft = cleaned
                            },
                            supporting = stringResource(R.string.quick_remind_keyword_hint),
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                val saved = draft.replace(Regex("[\\s!！#@/]"), "").take(8)
                                app.settings.update { it.copy(quickRemindKeyword = saved) }
                                kwDlg = false
                            },
                        ) { Text(stringResource(R.string.ok)) }
                    },
                    dismissButton = { TextButton(onClick = { kwDlg = false }) { Text(stringResource(R.string.cancel)) } },
                )
            }
            if (normalDlg) {
                RemindPickDialog(
                    initial = qCfg.effectiveRemindMinutes,
                    hasTime = true,
                    initialPersistent = false,
                    onDismiss = { normalDlg = false },
                    noneLabel = null,
                    allowEmpty = false,
                    showPersistent = false,
                ) { list, _ ->
                    if (list.isNotEmpty()) {
                        app.settings.update { it.copy(quickRemindMinutesList = list) }
                    }
                    normalDlg = false
                }
            }
            if (bangDlg) {
                RemindPickDialog(
                    initial = qCfg.effectivePersistentRemindMinutes,
                    hasTime = true,
                    initialPersistent = st.quickRemindBangPersistent,
                    onDismiss = { bangDlg = false },
                    noneLabel = null,
                    allowEmpty = false,
                    showPersistent = true,
                ) { list, persistent ->
                    if (list.isNotEmpty()) {
                        app.settings.update {
                            it.copy(
                                quickRemindPersistentMinutesList = list,
                                quickRemindBangPersistent = persistent,
                            )
                        }
                    }
                    bangDlg = false
                }
            }
        }
    }
}

@Composable
internal fun EveningDigestPreviewCard(
    livePreviewBody: String?,
    eveningTimeLabel: String,
    modifier: Modifier = Modifier,
) {
    val isLive = livePreviewBody != null
    val bodyText = livePreviewBody ?: stringResource(R.string.digest_evening_preview_sample)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!isLive) {
            Text(
                text = stringResource(R.string.digest_evening_preview_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text =
                stringResource(
                    if (isLive) R.string.digest_preview_live_label else R.string.digest_preview_sample_label,
                ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.digest_evening_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (!isLive) {
                            Tag(
                                text = stringResource(R.string.digest_preview_sample_badge),
                                bg = MaterialTheme.colorScheme.secondaryContainer,
                                fg = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                    Text(
                        text = eveningTimeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CalendarSyncNavRow(onOpen: () -> Unit) {
    val app = LocalApp.current
    val calState by app.calendarSync.state.collectAsStateWithLifecycle()
    val subState by app.calendarSubscriptions.state.collectAsStateWithLifecycle()
    val webDavState by app.webDavSync.state.collectAsStateWithLifecycle()
    val webDavActive = webDavState.prefs.enabled && webDavState.prefs.isConfigured
    val activeSubCount = subState.subscriptions.count { it.enabled }
    val calCount = calState.prefs.selectedCalendarIds.size
    val status =
        formatCalendarSyncStatus(
            webDavActive = webDavActive,
            activeSubCount = activeSubCount,
            calEnabled = calState.prefs.enabled,
            calCount = calCount,
        )
    NavRow(
        stringResource(R.string.cal_sync_title),
        null,
        Icons.Rounded.CalendarMonth,
        trailing = status,
        onClick = onOpen,
    )
}

@Composable
internal fun formatCalendarSyncStatus(
    webDavActive: Boolean,
    activeSubCount: Int,
    calEnabled: Boolean,
    calCount: Int,
): String {
    val activeParts =
        buildList {
            if (webDavActive) add(stringResource(R.string.cal_sync_status_webdav_short))
            if (activeSubCount > 0) add(stringResource(R.string.cal_sync_status_sub_short, activeSubCount))
            if (calEnabled) {
                add(
                    if (calCount > 0) {
                        stringResource(R.string.cal_sync_status_cal_short, calCount)
                    } else {
                        stringResource(R.string.cal_sync_status_cal_on_short)
                    },
                )
            }
        }
    return when {
        activeParts.size > 1 -> activeParts.joinToString(" · ")
        webDavActive -> stringResource(R.string.webdav_status_on)
        activeSubCount > 0 -> stringResource(R.string.cal_sync_status_sub_count, activeSubCount)
        !calEnabled -> stringResource(R.string.cal_sync_status_off)
        calCount > 0 -> stringResource(R.string.cal_sync_status_count, calCount)
        else -> stringResource(R.string.cal_sync_status_on)
    }
}

@Composable
private fun CampusHubCard(onOpen: () -> Unit) {
    val app = LocalApp.current
    val jxfwState by app.jxfw.state.collectAsStateWithLifecycle()
    val snap = liveSnapshot()
    val studentId = jxfwState.username?.takeIf { it.isNotBlank() }
    val semesterName = snap.currentSemester?.name?.takeIf { it.isNotBlank() }
    val scheme = MaterialTheme.colorScheme

    ExpressiveHeroCard(
        onClick = onOpen,
        containerColor = scheme.primaryContainer,
        modifier = Modifier.padding(bottom = 4.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TonalIconBadge(
                icon = Icons.Rounded.School,
                containerColor = scheme.primary,
                contentColor = scheme.onPrimary,
                size = 44.dp,
                iconSize = 22.dp,
                shape = CircleShape,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (studentId != null) {
                        stringResource(R.string.me_hub_bound_id, studentId)
                    } else {
                        stringResource(R.string.me_hub_bind_jxfw)
                    },
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle =
                    when {
                        studentId != null && semesterName != null -> semesterName
                        studentId == null -> stringResource(R.string.me_hub_bind_jxfw_sub)
                        else -> null
                    }
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onPrimaryContainer.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = scheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun GradesNavRow(onOpen: () -> Unit) {
    val app = LocalApp.current
    val gradesState by app.jxfw.gradesState.collectAsStateWithLifecycle()
    // 与成绩页同一口径：有培养方案时只汇总方案命中的课程，抓不到方案时保持全课程。
    val planCodes = gradesState.plan?.courseCodes.orEmpty()
    val summary =
        remember(gradesState.grades, planCodes) {
            if (gradesState.grades.isEmpty()) {
                null
            } else {
                val counted =
                    if (planCodes.isEmpty()) {
                        gradesState.grades
                    } else {
                        val keys = JxfwParse.countedGradeKeys(planCodes, gradesState.grades)
                        gradesState.grades.filter { it.filterKey in keys }
                    }
                JxfwParse.summarizeGrades(counted)
            }
        }
    val trailing =
        summary?.weightedGpa?.let {
            stringResource(R.string.grades_nav_gpa, String.format(Locale.US, "%.2f", it))
        }
    NavRow(
        stringResource(R.string.grades_title),
        null,
        Icons.Rounded.Grade,
        trailing = trailing,
        onClick = onOpen,
    )
}

@Composable
internal fun ExamsNavRow(onOpen: () -> Unit) {
    val recompositionCounter = LocalRecompositionCounter.current
    recompositionCounter?.invoke("ExamsNavRow")
    val app = LocalApp.current
    val snap = liveSnapshot()
    val st by app.settings.flow.collectAsStateWithLifecycle()
    val gradesState by app.jxfw.gradesState.collectAsStateWithLifecycle()
    val upcomingCount =
        remember(
            snap.semesters,
            snap.courses,
            snap.exceptions,
            snap.events,
            snap.tasks,
            st.deferredExamKeys,
            st.dismissedAutoDeferredExamKeys,
            gradesState.grades,
        ) {
            recompositionCounter?.invoke("ExamsNavRowCompute")
            ExamSchedule
                .build(
                    snap = snap,
                    now = java.time.LocalDateTime.now(),
                    grades = gradesState.grades,
                    manualDeferredKeys = st.deferredExamKeys,
                    dismissedAutoDeferredKeys = st.dismissedAutoDeferredExamKeys,
                    semesterId = snap.currentSemester?.id,
                ).upcoming
                .size
        }
    val trailing =
        upcomingCount.takeIf { it > 0 }?.let {
            stringResource(R.string.exams_nav_upcoming, it)
        }
    NavRow(
        stringResource(R.string.exams_title),
        null,
        Icons.Rounded.Event,
        trailing = trailing,
        onClick = onOpen,
    )
}

@Composable
internal fun CountdownsNavRow(onOpen: () -> Unit) {
    val recompositionCounter = LocalRecompositionCounter.current
    recompositionCounter?.invoke("CountdownsNavRow")
    val snap = liveSnapshot()
    val upcomingCount =
        remember(snap.events) {
            recompositionCounter?.invoke("CountdownsNavRowCompute")
            CountdownSchedule.build(snap = snap, today = LocalDate.now()).upcoming.size
        }
    val trailing =
        upcomingCount.takeIf { it > 0 }?.let {
            stringResource(R.string.countdowns_nav_count, it)
        }
    NavRow(
        stringResource(R.string.countdowns_title),
        null,
        Icons.Rounded.Flag,
        trailing = trailing,
        onClick = onOpen,
    )
}

@Composable
private fun PhysicalTestNavRow(onOpen: () -> Unit) {
    val app = LocalApp.current
    val tzcsState by app.tzcs.state.collectAsStateWithLifecycle()
    val latest = tzcsState.latestSummaryReport
    val trailing =
        if (latest != null && TzcsParse.hasRecordedScores(latest) && latest.totalScore.isNotBlank()) {
            stringResource(R.string.tzcs_score_value, latest.totalScore)
        } else {
            null
        }
    NavRow(
        stringResource(R.string.tzcs_title),
        null,
        Icons.Rounded.FitnessCenter,
        trailing = trailing,
        onClick = onOpen,
    )
}

@Composable
internal fun WorkStudyNavRow(onOpen: () -> Unit) {
    val recompositionCounter = LocalRecompositionCounter.current
    recompositionCounter?.invoke("WorkStudyNavRow")
    val app = LocalApp.current
    val snap = liveSnapshot()
    val st by app.settings.flow.collectAsStateWithLifecycle()
    val wsState by app.workStudy.state.collectAsStateWithLifecycle()
    LaunchedEffect(app.workStudy.isSupported) {
        if (app.workStudy.isSupported) app.workStudy.hydrate()
    }
    val currentMonth = remember { YearMonth.now() }
    val currentMonthStr = currentMonth.toString()
    val syncedBrief = wsState.monthCache(currentMonthStr)?.brief
    val hourlyWage = syncedBrief?.hourlyWage?.takeIf { it > 0.0 } ?: st.workStudyHourlyWage.toDouble()
    val summary =
        remember(
            snap.semesters,
            snap.courses,
            snap.exceptions,
            currentMonth,
            hourlyWage,
            st.workStudyOnePeriodOneHour,
        ) {
            recompositionCounter?.invoke("WorkStudyNavRowCompute")
            WorkStudyLogic.summarizeMonth(
                snapshot = snap,
                month = currentMonth,
                hourlyWage = hourlyWage,
                onePeriodOneHour = st.workStudyOnePeriodOneHour,
            )
        }
    val trailing =
        when {
            summary.workedHours > 0.0 -> {
                stringResource(
                    R.string.work_study_nav_summary,
                    formatWorkStudyHours(summary.workedHours),
                )
            }

            syncedBrief != null && syncedBrief.workingHours > 0.0 -> {
                stringResource(
                    R.string.work_study_nav_summary,
                    formatWorkStudyHours(syncedBrief.workingHours),
                )
            }

            else -> {
                null
            }
        }
    NavRow(
        stringResource(R.string.work_study_title),
        null,
        Icons.Rounded.Work,
        trailing = trailing,
        onClick = onOpen,
    )
}

@Composable
private fun ErkeNavRow(onOpen: () -> Unit) {
    val app = LocalApp.current
    val erkeState by app.erke.state.collectAsStateWithLifecycle()
    LaunchedEffect(app.erke.isSupported) {
        if (app.erke.isSupported) app.erke.hydrate()
    }
    val totalPeriods = erkeState.overview?.totalPeriods
    val trailing =
        if (totalPeriods != null && erkeState.lastSyncAt != null) {
            stringResource(R.string.erke_nav_hours, formatWorkStudyHours(totalPeriods))
        } else {
            null
        }
    NavRow(
        stringResource(R.string.erke_title),
        null,
        Icons.Rounded.Star,
        trailing = trailing,
        onClick = onOpen,
    )
}

@Composable
private fun RepairNavRow(onOpen: () -> Unit) {
    val app = LocalApp.current
    val st by app.settings.flow.collectAsStateWithLifecycle()
    val repairState by app.repair.state.collectAsStateWithLifecycle()
    LaunchedEffect(app.repair.isSupported) {
        if (app.repair.isSupported) app.repair.hydrate()
    }
    val completedIds = st.repairDraftPrefs.locallyCompletedOrderIds
    val activeCount =
        remember(repairState.orders, completedIds) {
            repairState.orders.count { it.isEffectivelyActive(completedIds) }
        }
    val trailing =
        if (activeCount > 0) {
            stringResource(R.string.repair_nav_active_count, activeCount)
        } else {
            null
        }
    NavRow(
        stringResource(R.string.repair_title),
        null,
        Icons.Rounded.Build,
        trailing = trailing,
        onClick = onOpen,
    )
}

@Composable
private fun DeveloperToolsNavRow(onOpen: () -> Unit) {
    val app = LocalApp.current
    val mcpState by app.mcp.state.collectAsStateWithLifecycle()
    val lanWeb by app.lanWeb.state.collectAsStateWithLifecycle()
    val trailing =
        if (mcpState.running || lanWeb.running) {
            stringResource(R.string.dev_tools_running)
        } else {
            null
        }
    NavRow(
        stringResource(R.string.dev_tools_title),
        null,
        Icons.Rounded.Terminal,
        trailing = trailing,
        onClick = onOpen,
    )
}

@Composable
fun DeveloperToolsScreen(onBack: () -> Unit) {
    val nav = LocalNav.current
    MintScreen(title = stringResource(R.string.dev_tools_title), onBack = onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveGroup(title = stringResource(R.string.dev_tools_section_servers)) {
                item { McpNavRow { nav.push(Route.Mcp) } }
                item { LanWebNavRow { nav.push(Route.LanWeb) } }
            }
            Text(
                text = stringResource(R.string.dev_tools_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun LanWebNavRow(onOpen: () -> Unit) {
    val app = LocalApp.current
    val lanWeb by app.lanWeb.state.collectAsStateWithLifecycle()
    val trailing =
        if (lanWeb.running) {
            stringResource(R.string.lan_web_nav_running, lanWeb.port)
        } else {
            null
        }
    NavRow(
        stringResource(R.string.lan_web_title),
        null,
        Icons.Rounded.LaptopMac,
        trailing = trailing,
        onClick = onOpen,
    )
}

@Composable
private fun McpNavRow(onOpen: () -> Unit) {
    val app = LocalApp.current
    val mcpState by app.mcp.state.collectAsStateWithLifecycle()
    NavRow(
        stringResource(R.string.mcp_title),
        null,
        Icons.Rounded.Terminal,
        trailing = stringResource(if (mcpState.running) R.string.mcp_status_on else R.string.mcp_status_off),
        onClick = onOpen,
    )
}

@Composable
private fun ReliabilityNavRow(
    permOkCount: () -> Int,
    onOpen: () -> Unit,
) {
    NavRow(
        stringResource(R.string.reliability_title),
        null,
        Icons.Rounded.NotificationsActive,
        trailing = permStatusDesc(permOkCount()),
        onClick = onOpen,
    )
}

/** 可检测的四项提醒权限（通知开关 / 提醒渠道 / 精确闹钟 / 电池优化）；自启没有公开 API，不计数。 */
private fun permGrantedCount(ctx: Context): Int {
    val notif = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    Notifications.ensureChannels(ctx)
    val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channel =
        nm.getNotificationChannel(Notifications.CHANNEL_REMINDER)?.let {
            it.importance != NotificationManager.IMPORTANCE_NONE && it.importance >= NotificationManager.IMPORTANCE_DEFAULT
        } ?: false
    val exact = AlarmManagerCompat.canScheduleExactAlarms(ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
    val battery = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
    return listOf(notif, channel, exact, battery).count { it }
}

/** 权限状态短读数：全过 →「已就绪」，否则「N 项待授权」。 */
@Composable
private fun permStatusDesc(granted: Int): String =
    if (granted == 4) {
        stringResource(R.string.settings_perm_desc_ok)
    } else {
        stringResource(R.string.settings_perm_desc_n, 4 - granted)
    }

@Composable
fun AppearanceScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val st = settingsState()
    val dynamicOk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val sources =
        remember(resources) {
            listOf(
                ThemeSource.DYNAMIC to resources.getString(R.string.theme_dynamic),
                ThemeSource.CUSTOM to resources.getString(R.string.theme_custom),
            )
        }
    val darkModes =
        remember(resources) {
            listOf(
                DarkMode.SYSTEM to resources.getString(R.string.dark_system),
                DarkMode.LIGHT to resources.getString(R.string.dark_light),
                DarkMode.DARK to resources.getString(R.string.dark_dark),
            )
        }
    val paletteStyles =
        remember(resources) {
            listOf(
                ThemePaletteStyle.TONAL_SPOT to resources.getString(R.string.theme_style_tonal_spot),
                ThemePaletteStyle.EXPRESSIVE to resources.getString(R.string.theme_style_expressive),
                ThemePaletteStyle.VIBRANT to resources.getString(R.string.theme_style_vibrant),
                ThemePaletteStyle.NEUTRAL to resources.getString(R.string.theme_style_neutral),
                ThemePaletteStyle.MONOCHROME to resources.getString(R.string.theme_style_monochrome),
                ThemePaletteStyle.FIDELITY to resources.getString(R.string.theme_style_fidelity),
            )
        }
    val contrastOptions =
        remember(resources) {
            listOf(
                ThemeContrast.DEFAULT to resources.getString(R.string.theme_contrast_default),
                ThemeContrast.MEDIUM to resources.getString(R.string.theme_contrast_medium),
                ThemeContrast.HIGH to resources.getString(R.string.theme_contrast_high),
            )
        }
    val courseColorModes =
        remember(resources) {
            listOf(
                CourseColorMode.PLANT_CLASSIC to resources.getString(R.string.theme_course_plant),
                CourseColorMode.THEME_HARMONIZED to resources.getString(R.string.theme_course_harmonized),
                CourseColorMode.MONET_TONAL to resources.getString(R.string.theme_course_monet),
            )
        }
    val source = st.themeSource
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val onSurfaceColor = scheme.onSurface
    val onSurfaceVariantColor = scheme.onSurfaceVariant

    MintScreen(title = stringResource(R.string.appearance), onBack = onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val mintColors = MintTheme.colors
            ExpressiveHeroCard(containerColor = scheme.surfaceContainerHigh) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TonalIconBadge(
                            icon = Icons.Rounded.Palette,
                            containerColor = scheme.primaryContainer,
                            contentColor = scheme.onPrimaryContainer,
                            size = 36.dp,
                            iconSize = 18.dp,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                stringResource(R.string.theme_preview_title),
                                style = typography.titleSmall,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(R.string.theme_preview_subtitle),
                                style = typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Tag(
                            text = stringResource(R.string.theme_preview_status),
                            bg = scheme.primaryContainer,
                            fg = scheme.onPrimaryContainer,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            color = mintColors.bg(1),
                        ) {
                            Column(
                                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    stringResource(R.string.timetable_sample_course_1),
                                    style = typography.labelLarge,
                                    color = mintColors.fg(1),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    stringResource(R.string.timetable_sample_room_1),
                                    style = typography.labelSmall,
                                    color = mintColors.fg(1).copy(alpha = 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            color = mintColors.bg(2),
                        ) {
                            Column(
                                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    stringResource(R.string.timetable_sample_course_2),
                                    style = typography.labelLarge,
                                    color = mintColors.fg(2),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    stringResource(R.string.timetable_sample_room_2),
                                    style = typography.labelSmall,
                                    color = mintColors.fg(2).copy(alpha = 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf(
                                scheme.primary,
                                scheme.secondary,
                                scheme.tertiary,
                                scheme.surfaceContainer,
                            ).forEach { swatch ->
                                Box(
                                    Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(swatch)
                                        .border(1.dp, scheme.outlineVariant, CircleShape),
                                )
                            }
                        }
                        Tag(
                            text = stringResource(R.string.theme_preview_badge),
                            bg = scheme.surfaceContainerLow,
                            fg = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            ExpressiveGroup(title = stringResource(R.string.theme_color)) {
                item {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        SegmentedPill(sources, source, { v -> app.settings.update { it.copy(themeSource = v) } })
                        MintContentSwap(
                            targetState = source,
                            modifier = Modifier.fillMaxWidth(),
                            animateSize = true,
                            label = "appearance-theme-source",
                        ) { targetSource ->
                            Column(Modifier.fillMaxWidth()) {
                                when (targetSource) {
                                    ThemeSource.DYNAMIC -> {
                                        if (st.timetableCardStyle.hasWallpaper) {
                                            Text(
                                                stringResource(R.string.theme_dynamic_wallpaper_hint),
                                                style = typography.bodySmall,
                                                color = onSurfaceVariantColor,
                                                modifier = Modifier.padding(top = 8.dp),
                                            )
                                        } else if (!dynamicOk) {
                                            Text(
                                                stringResource(R.string.theme_dynamic_unavailable),
                                                style = typography.bodySmall,
                                                color = onSurfaceVariantColor,
                                                modifier = Modifier.padding(top = 8.dp),
                                            )
                                        }
                                    }

                                    ThemeSource.CUSTOM -> {
                                        Spacer(Modifier.height(12.dp))
                                        val seed = st.seedColor
                                        val hsvInit = remember(seed) { FloatArray(3).also { android.graphics.Color.colorToHSV(seed, it) } }
                                        val hueState = remember(seed) { SliderState(value = hsvInit[0], trackRange = 0f..360f) }
                                        val satState = remember(seed) { SliderState(value = hsvInit[1], trackRange = 0f..1f) }
                                        val valueState = remember(seed) { SliderState(value = hsvInit[2], trackRange = 0f..1f) }

                                        fun persist(
                                            h: Float,
                                            s: Float,
                                            v: Float,
                                        ) {
                                            app.settings.update { it.copy(seedColor = android.graphics.Color.HSVToColor(floatArrayOf(h, s, v))) }
                                        }

                                        Text(stringResource(R.string.theme_hue), style = typography.bodyMedium)
                                        Slider(
                                            state = hueState,
                                            onValueChange = { hueState.value = it },
                                            onValueChangeFinished = { persist(hueState.value, satState.value, valueState.value) },
                                        )
                                        Text(stringResource(R.string.theme_saturation), style = typography.bodyMedium)
                                        Slider(
                                            state = satState,
                                            onValueChange = { satState.value = it },
                                            onValueChangeFinished = { persist(hueState.value, satState.value, valueState.value) },
                                        )
                                        Text(stringResource(R.string.theme_lightness), style = typography.bodyMedium)
                                        Slider(
                                            state = valueState,
                                            onValueChange = { valueState.value = it },
                                            onValueChangeFinished = { persist(hueState.value, satState.value, valueState.value) },
                                        )

                                        // 拖动中的即时预览（当前主题真实生效色）
                                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            val preview = Color(android.graphics.Color.HSVToColor(floatArrayOf(hueState.value, satState.value, valueState.value)))
                                            listOf(
                                                preview,
                                                scheme.primary,
                                                scheme.primaryContainer,
                                                scheme.secondaryContainer,
                                            ).forEach { c ->
                                                Box(
                                                    Modifier
                                                        .weight(1f)
                                                        .height(28.dp)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .background(c),
                                                )
                                            }
                                        }

                                        // HEX 精确输入：行显示当前值，点开对话框编辑，确定才持久化
                                        var editHex by remember(seed) { mutableStateOf(false) }
                                        ValueRow(
                                            stringResource(R.string.theme_hex),
                                            String.format("#%06X", 0xFFFFFF and seed),
                                            onClick = { editHex = true },
                                        )
                                        if (editHex) {
                                            HexColorDialog(
                                                current = seed,
                                                onDismiss = { editHex = false },
                                                onConfirm = { rgb ->
                                                    val parts = FloatArray(3).also { android.graphics.Color.RGBToHSV((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF, it) }
                                                    hueState.value = parts[0]
                                                    satState.value = parts[1]
                                                    valueState.value = parts[2]
                                                    persist(hueState.value, satState.value, valueState.value)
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
            ExpressiveGroup(title = stringResource(R.string.theme_palette_section)) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            stringResource(R.string.theme_palette_style),
                            style = typography.bodyMedium,
                            color = onSurfaceVariantColor,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        InlineTabStrip(
                            options = paletteStyles,
                            selected = st.paletteStyle,
                            onSelect = { style -> app.settings.update { it.copy(paletteStyle = style) } },
                            contentPadding = PaddingValues(horizontal = 16.dp),
                        )
                    }
                }
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(stringResource(R.string.theme_contrast_label), style = typography.bodyMedium, color = onSurfaceVariantColor)
                        SegmentedPill(
                            contrastOptions,
                            if (st.contrastLevel == ThemeContrast.REDUCED) ThemeContrast.DEFAULT else st.contrastLevel,
                            { v -> app.settings.update { it.copy(contrastLevel = v) } },
                        )
                    }
                }
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(stringResource(R.string.dark_mode), style = typography.bodyMedium, color = onSurfaceVariantColor)
                        SegmentedPill(
                            darkModes,
                            st.darkMode,
                            { v -> app.settings.update { it.copy(darkMode = v) } },
                        )
                    }
                }
                item {
                    SwitchRow(
                        title = stringResource(R.string.theme_amoled_black),
                        subtitle = stringResource(R.string.theme_amoled_black_desc),
                        checked = st.amoledBlack,
                        onChange = { v -> app.settings.update { it.copy(amoledBlack = v) } },
                    )
                }
                item {
                    SwitchRow(
                        title = stringResource(R.string.theme_liquid_glass),
                        subtitle = stringResource(R.string.theme_liquid_glass_desc),
                        checked = st.liquidGlass,
                        onChange = { v -> app.settings.update { it.copy(liquidGlass = v) } },
                    )
                }
                if (st.liquidGlass) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                            val fgBlurState =
                                remember(st.foregroundBlurDp) {
                                    SliderState(
                                        value =
                                            st.foregroundBlurDp.coerceIn(
                                                Settings.MIN_FOREGROUND_BLUR_DP,
                                                Settings.MAX_FOREGROUND_BLUR_DP,
                                            ),
                                        trackRange = Settings.MIN_FOREGROUND_BLUR_DP..Settings.MAX_FOREGROUND_BLUR_DP,
                                    )
                                }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(stringResource(R.string.theme_foreground_blur), style = typography.bodyMedium, color = onSurfaceVariantColor)
                                Text(stringResource(R.string.theme_blur_dp_value, fgBlurState.value.toInt()), style = typography.bodySmall, color = onSurfaceVariantColor)
                            }
                            Slider(
                                state = fgBlurState,
                                onValueChange = { fgBlurState.value = it },
                                onValueChangeFinished = { app.settings.update { it.copy(foregroundBlurDp = fgBlurState.value) } },
                            )
                        }
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth()) {
                        SwitchRow(
                            title = stringResource(R.string.theme_wallpaper_all_screens),
                            subtitle = stringResource(R.string.theme_wallpaper_all_screens_desc),
                            checked = st.wallpaperAllScreens,
                            onChange = { v -> app.settings.update { it.copy(wallpaperAllScreens = v) } },
                        )
                        AnimatedVisibility(
                            visible = st.wallpaperAllScreens && st.timetableCardStyle.hasWallpaper,
                            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                                val timetableBlurState =
                                    remember(st.timetableWallpaperBlurDp) {
                                        SliderState(
                                            value =
                                                st.timetableWallpaperBlurDp.coerceIn(
                                                    Settings.MIN_TIMETABLE_WALLPAPER_BLUR_DP,
                                                    Settings.MAX_TIMETABLE_WALLPAPER_BLUR_DP,
                                                ),
                                            trackRange = Settings.MIN_TIMETABLE_WALLPAPER_BLUR_DP..Settings.MAX_TIMETABLE_WALLPAPER_BLUR_DP,
                                        )
                                    }
                                val otherBlurState =
                                    remember(st.otherWallpaperBlurDp) {
                                        SliderState(
                                            value =
                                                st.otherWallpaperBlurDp.coerceIn(
                                                    Settings.MIN_OTHER_WALLPAPER_BLUR_DP,
                                                    Settings.MAX_OTHER_WALLPAPER_BLUR_DP,
                                                ),
                                            trackRange = Settings.MIN_OTHER_WALLPAPER_BLUR_DP..Settings.MAX_OTHER_WALLPAPER_BLUR_DP,
                                        )
                                    }
                                val otherDimState =
                                    remember(st.otherWallpaperDim) {
                                        SliderState(
                                            value =
                                                st.otherWallpaperDim.coerceIn(
                                                    Settings.MIN_OTHER_WALLPAPER_DIM,
                                                    Settings.MAX_OTHER_WALLPAPER_DIM,
                                                ),
                                            trackRange = Settings.MIN_OTHER_WALLPAPER_DIM..Settings.MAX_OTHER_WALLPAPER_DIM,
                                        )
                                    }
                                val otherCardOpacityState =
                                    remember(st.otherCardOpacity) {
                                        SliderState(
                                            value =
                                                st.otherCardOpacity.coerceIn(
                                                    Settings.MIN_OTHER_CARD_OPACITY,
                                                    Settings.MAX_OTHER_CARD_OPACITY,
                                                ),
                                            trackRange = Settings.MIN_OTHER_CARD_OPACITY..Settings.MAX_OTHER_CARD_OPACITY,
                                        )
                                    }

                                // 实时预览框：直接在自定义壁纸上反映模糊、遮罩、前景不透明度与前景磨砂度
                                val previewBackdrop = rememberLiquidGlassBackdrop()
                                val darkPreview = scheme.background.luminance() < 0.5f
                                val previewNeutral =
                                    if (darkPreview) {
                                        lerp(scheme.surfaceContainerHigh, scheme.onSurface, 0.14f)
                                    } else {
                                        scheme.surfaceContainerLowest
                                    }
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(148.dp)
                                        .clip(RoundedCornerShape(20.dp)),
                                ) {
                                    Box(Modifier.matchParentSize().liquidGlassSource(previewBackdrop)) {
                                        TimetableWallpaperLayer(
                                            style = st.timetableCardStyle,
                                            blurDp = otherBlurState.value.dp,
                                            scrimAlphaOverride = otherDimState.value,
                                        )
                                    }
                                    Column(
                                        Modifier
                                            .fillMaxSize()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(
                                                    scheme.primaryContainer.copy(
                                                        alpha = (otherCardOpacityState.value + 0.14f).coerceAtMost(0.92f),
                                                    ),
                                                ).padding(horizontal = 12.dp, vertical = 8.dp),
                                        ) {
                                            Text(
                                                stringResource(R.string.theme_frosted_preview_hero),
                                                style = typography.titleSmall,
                                                color = scheme.onPrimaryContainer,
                                            )
                                        }
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(previewNeutral.copy(alpha = otherCardOpacityState.value))
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                        ) {
                                            Column {
                                                Text(
                                                    stringResource(R.string.theme_frosted_preview_row),
                                                    style = typography.bodyMedium,
                                                    color = scheme.onSurface,
                                                )
                                                Text(
                                                    stringResource(R.string.theme_frosted_preview_sub),
                                                    style = typography.bodySmall,
                                                    color = scheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.weight(1f))
                                        CompositionLocalProvider(LocalForegroundBlurDp provides st.foregroundBlurDp) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .height(26.dp)
                                                    .let { mod ->
                                                        if (LocalLiquidGlassEnabled.current) {
                                                            mod.liquidGlass(
                                                                shape = CircleShape,
                                                                style = LiquidGlassStyle.Regular,
                                                                backdropOverride = previewBackdrop,
                                                            )
                                                        } else {
                                                            mod.clip(CircleShape).background(scheme.surfaceContainerHigh)
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    stringResource(R.string.theme_blur_dp_value, st.foregroundBlurDp.toInt()),
                                                    style = typography.labelSmall,
                                                    color = scheme.primary,
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(Modifier.height(14.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(stringResource(R.string.theme_timetable_blur), style = typography.bodyMedium, color = onSurfaceVariantColor)
                                    Text(stringResource(R.string.theme_blur_dp_value, timetableBlurState.value.toInt()), style = typography.bodySmall, color = onSurfaceVariantColor)
                                }
                                Slider(
                                    state = timetableBlurState,
                                    onValueChange = { timetableBlurState.value = it },
                                    onValueChangeFinished = { app.settings.update { it.copy(timetableWallpaperBlurDp = timetableBlurState.value) } },
                                )

                                Spacer(Modifier.height(6.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(stringResource(R.string.theme_other_blur), style = typography.bodyMedium, color = onSurfaceVariantColor)
                                    Text(stringResource(R.string.theme_blur_dp_value, otherBlurState.value.toInt()), style = typography.bodySmall, color = onSurfaceVariantColor)
                                }
                                Slider(
                                    state = otherBlurState,
                                    onValueChange = { otherBlurState.value = it },
                                    onValueChangeFinished = { app.settings.update { it.copy(otherWallpaperBlurDp = otherBlurState.value) } },
                                )

                                Spacer(Modifier.height(6.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(stringResource(R.string.theme_other_dim), style = typography.bodyMedium, color = onSurfaceVariantColor)
                                    Text(stringResource(R.string.theme_percent_value, (otherDimState.value * 100f).toInt()), style = typography.bodySmall, color = onSurfaceVariantColor)
                                }
                                Slider(
                                    state = otherDimState,
                                    onValueChange = { otherDimState.value = it },
                                    onValueChangeFinished = { app.settings.update { it.copy(otherWallpaperDim = otherDimState.value) } },
                                )

                                Spacer(Modifier.height(6.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(stringResource(R.string.theme_other_card_opacity), style = typography.bodyMedium, color = onSurfaceVariantColor)
                                    Text(stringResource(R.string.theme_percent_value, (otherCardOpacityState.value * 100f).toInt()), style = typography.bodySmall, color = onSurfaceVariantColor)
                                }
                                Slider(
                                    state = otherCardOpacityState,
                                    onValueChange = { otherCardOpacityState.value = it },
                                    onValueChangeFinished = { app.settings.update { it.copy(otherCardOpacity = otherCardOpacityState.value) } },
                                )

                                Spacer(Modifier.height(4.dp))
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .mintClickable(pressedScale = 0.98f, role = Role.Button) {
                                            app.settings.update { it.resetFrostedDefaults() }
                                        }.padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.RestartAlt,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        stringResource(R.string.reset_default),
                                        style = typography.bodyMedium,
                                        color = scheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
                if (!st.timetableCardStyle.hasWallpaper) {
                    item {
                        NavRow(
                            title = stringResource(R.string.theme_wallpaper_all_screens_empty_title),
                            subtitle = stringResource(R.string.theme_wallpaper_all_screens_empty_desc),
                            trailing = stringResource(R.string.theme_wallpaper_all_screens_empty_action),
                            onClick = { nav.push(Route.TimetableStyle) },
                        )
                    }
                }
            }
            ExpressiveGroup(title = stringResource(R.string.theme_scope_section)) {
                item {
                    SwitchRow(
                        title = stringResource(R.string.theme_scope_campus),
                        subtitle = stringResource(R.string.theme_scope_campus_desc),
                        checked = st.themeScopeCampus,
                        onChange = { v -> app.settings.update { it.copy(themeScopeCampus = v) } },
                    )
                }
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(stringResource(R.string.theme_scope_course_label), style = typography.bodyMedium, color = onSurfaceVariantColor)
                        SegmentedPill(
                            courseColorModes,
                            st.courseColorMode,
                            { v -> app.settings.update { it.copy(courseColorMode = v) } },
                        )
                    }
                }
                item {
                    SwitchRow(
                        title = stringResource(R.string.theme_scope_widgets),
                        subtitle = stringResource(R.string.theme_scope_widgets_desc),
                        checked = st.themeScopeWidgets,
                        onChange = { v -> app.settings.update { it.copy(themeScopeWidgets = v) } },
                    )
                }
            }
            ExpressiveGroup(title = stringResource(R.string.tab_timetable)) {
                item {
                    NavRow(
                        title = stringResource(R.string.timetable_card_style),
                        trailing = formatTimetableCardStyleSummary(ctx, st.timetableCardStyle),
                        onClick = { nav.push(Route.TimetableStyle) },
                    )
                }
            }
        }
    }
}

private fun formatTimetableCardStyleSummary(
    ctx: Context,
    style: TimetableCardStyle,
): String {
    if (style.isDefault) return ctx.getString(R.string.timetable_card_style_default)
    val parts = mutableListOf<String>()
    if (style.hasWallpaper) {
        parts += ctx.getString(R.string.timetable_card_style_summary_wallpaper)
    }
    val opacityPct = (style.cardOpacity * 100f).roundToInt()
    if (opacityPct < 100) {
        parts += ctx.getString(R.string.timetable_card_style_summary_opacity, opacityPct)
    }
    val cornerDp = style.cornerRadiusDp.roundToInt()
    if (parts.size < 2 && cornerDp != TimetableCardStyle.DEFAULT_CORNER_RADIUS_DP.roundToInt()) {
        parts += ctx.getString(R.string.timetable_card_style_summary_corner, cornerDp)
    }
    return if (parts.isEmpty()) {
        ctx.getString(R.string.timetable_card_style_custom)
    } else {
        parts.joinToString(" · ")
    }
}

internal const val QQ_GROUP_NUMBER = "1137453860"
internal const val QQ_GROUP_URL = "https://qm.qq.com/q/VWUh0uEhKY"

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val st = settingsState()
    val scope = rememberCoroutineScope()
    val checking by app.updateChecker.checking.collectAsStateWithLifecycle()
    var showIntervalDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var showQqGroupDialog by remember { mutableStateOf(false) }
    var showFeedbackSheet by remember { mutableStateOf(false) }
    var dialogInfo by remember { mutableStateOf<ReleaseInfo?>(null) }
    val pendingInfo =
        remember(
            st.pendingUpdateVersion,
            st.pendingUpdateUrl,
            st.pendingUpdateNotes,
            st.pendingUpdateApkUrl,
            st.pendingUpdateApkSize,
            st.pendingUpdateApkSha256,
        ) {
            if (st.pendingUpdateVersion.isNotBlank() &&
                app.updateChecker.isNewerThanCurrent(st.pendingUpdateVersion)
            ) {
                ReleaseInfo(
                    version = st.pendingUpdateVersion,
                    url = st.pendingUpdateUrl.ifBlank { UpdateChecker.LANDING_URL },
                    notes = st.pendingUpdateNotes,
                    apkUrl = st.pendingUpdateApkUrl,
                    apkSize = st.pendingUpdateApkSize,
                    apkSha256 = st.pendingUpdateApkSha256,
                )
            } else {
                null
            }
        }

    MintScreen(title = stringResource(R.string.about_title), onBack = onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_goke_mark),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                "v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.about_tagline),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            ExpressiveGroup(title = stringResource(R.string.update_section_title)) {
                if (pendingInfo != null) {
                    item {
                        pendingInfo.let { info ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .mintClickable(pressedScale = 0.98f, role = Role.Button) {
                                        dialogInfo = info
                                    }.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.update_new_version_title, info.version),
                                    Modifier.weight(1f).padding(end = 12.dp),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Tag(
                                    stringResource(R.string.update_new_badge),
                                    MaterialTheme.colorScheme.errorContainer,
                                    MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .mintClickable(enabled = !checking, pressedScale = 0.98f, role = Role.Button) {
                                scope.launch {
                                    when (val res = app.updateChecker.checkNow()) {
                                        is UpdateCheckResult.Newer -> {
                                            dialogInfo = res.info
                                        }

                                        UpdateCheckResult.UpToDate -> {
                                            actions.toast(resources.getString(R.string.update_uptodate))
                                        }

                                        UpdateCheckResult.Error -> {
                                            actions.toast(resources.getString(R.string.update_check_failed))
                                        }

                                        UpdateCheckResult.Idle -> {}
                                    }
                                }
                            }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.update_check),
                            Modifier.weight(1f).padding(end = 16.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        if (checking) {
                            MintProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item {
                    NavRow(
                        title = stringResource(R.string.update_auto_check),
                        trailing = stringResource(st.updateInterval.labelRes()),
                        onClick = { showIntervalDialog = true },
                    )
                }
                item {
                    NavRow(
                        title = stringResource(R.string.about_privacy_policy),
                        onClick = { openExternalUrl(ctx, UpdateChecker.PRIVACY_URL) },
                    )
                }
                item {
                    NavRow(
                        title = stringResource(R.string.update_project_home),
                        onClick = { openExternalUrl(ctx, UpdateChecker.PROJECT_URL) },
                    )
                }
            }
            ExpressiveGroup(title = stringResource(R.string.about_community_section)) {
                item {
                    NavRow(
                        title = stringResource(R.string.faq_title),
                        subtitle = stringResource(R.string.faq_entry_desc),
                        onClick = { nav.push(Route.Faq()) },
                    )
                }
                item {
                    NavRow(
                        title = stringResource(R.string.about_qq_group_name),
                        subtitle = stringResource(R.string.about_qq_group_entry_desc, QQ_GROUP_NUMBER),
                        trailing = QQ_GROUP_NUMBER,
                        onClick = { showQqGroupDialog = true },
                    )
                }
            }
            ExpressiveGroup(title = stringResource(R.string.telemetry_section)) {
                item {
                    SwitchRow(
                        title = stringResource(R.string.telemetry_switch_title),
                        subtitle = stringResource(R.string.telemetry_switch_desc),
                        checked = st.telemetryEnabled,
                    ) { enabled ->
                        val updated =
                            st.copy(
                                telemetryEnabled = enabled,
                                telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION,
                            )
                        app.settings.update { updated }
                        Telemetry.setEnabled(ctx, isEnabled = enabled, settings = updated)
                    }
                }
                item {
                    NavRow(
                        title = stringResource(R.string.feedback_entry_title),
                        subtitle = stringResource(R.string.feedback_entry_desc),
                        onClick = { showFeedbackSheet = true },
                    )
                }
            }
            ExpressiveGroup(title = stringResource(R.string.about_license_section)) {
                item {
                    NavRow(
                        title = stringResource(R.string.about_license_title),
                        subtitle = stringResource(R.string.about_license_desc),
                        trailing = "Goke-NC-SA-2.0",
                        onClick = { showLicenseDialog = true },
                    )
                }
            }
            ExpressiveGroup(title = stringResource(R.string.about_ack_section)) {
                ACKNOWLEDGMENTS.forEach { ack ->
                    item {
                        NavRow(
                            title = stringResource(ack.nameRes),
                            subtitle = stringResource(ack.descRes),
                            onClick = { openExternalUrl(ctx, ack.url) },
                        )
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            stringResource(R.string.about_ack_community_title),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            stringResource(R.string.about_ack_community_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (showQqGroupDialog) {
        QqGroupCardDialog(
            groupNumber = QQ_GROUP_NUMBER,
            joinUrl = QQ_GROUP_URL,
            onDismiss = { showQqGroupDialog = false },
        )
    }

    if (showLicenseDialog) {
        OssLicensesDialog(onDismiss = { showLicenseDialog = false })
    }

    if (showFeedbackSheet) {
        FeedbackBottomSheet(
            telemetryEnabled = st.telemetryEnabled && Telemetry.isActive(),
            onDismiss = { showFeedbackSheet = false },
        )
    }

    if (showIntervalDialog) {
        val intervalOptions = UpdateInterval.entries.map { it to stringResource(it.labelRes()) }
        MintAlertDialog(
            onDismissRequest = { showIntervalDialog = false },
            title = { Text(stringResource(R.string.update_auto_check_dialog_title)) },
            text = {
                FlatOptionGroup(
                    options = intervalOptions,
                    selected = st.updateInterval,
                    onSelect = { option ->
                        app.settings.update { it.copy(updateInterval = option) }
                        showIntervalDialog = false
                    },
                )
            },
            confirmButton = {},
        )
    }

    dialogInfo?.let { info ->
        UpdateAvailableDialog(
            info = info,
            updateChecker = app.updateChecker,
            downloadScope = app.scope,
            onDismiss = {
                app.updateChecker.dismissUpdatePrompt(info.version)
                dialogInfo = null
            },
            onOpenUrl = { url -> openExternalUrl(ctx, url) },
        )
    }
}

private fun UpdateInterval.labelRes(): Int =
    when (this) {
        UpdateInterval.STARTUP -> R.string.update_freq_startup
        UpdateInterval.DAILY -> R.string.update_freq_daily
        UpdateInterval.WEEKLY -> R.string.update_freq_weekly
        UpdateInterval.OFF -> R.string.update_freq_off
    }

private data class AckEntry(
    val nameRes: Int,
    val descRes: Int,
    val url: String,
)

private val ACKNOWLEDGMENTS =
    listOf(
        AckEntry(
            nameRes = R.string.lic_jetpack_name,
            descRes = R.string.about_ack_jetpack_desc,
            url = "https://developer.android.com/compose",
        ),
        AckEntry(
            nameRes = R.string.lic_kotlin_name,
            descRes = R.string.about_ack_kotlin_desc,
            url = "https://github.com/JetBrains/kotlin",
        ),
        AckEntry(
            nameRes = R.string.lic_kolor_name,
            descRes = R.string.about_ack_kolor_desc,
            url = "https://github.com/jordond/material-kolor",
        ),
    )

private data class OssLicenseEntry(
    val nameRes: Int,
    val license: String,
    val url: String,
    val textRes: Int,
)

private val OSS_LICENSES =
    listOf(
        OssLicenseEntry(
            nameRes = R.string.lic_app_name,
            license = "Goke-NC-SA-2.0",
            url = "github.com/xihale/goke",
            textRes = R.raw.license_goke_nc_sa_2,
        ),
        OssLicenseEntry(
            nameRes = R.string.lic_jetpack_name,
            license = "Apache-2.0",
            url = "developer.android.com/jetpack",
            textRes = R.raw.license_apache_2,
        ),
        OssLicenseEntry(
            nameRes = R.string.lic_kotlin_name,
            license = "Apache-2.0",
            url = "github.com/JetBrains/kotlin",
            textRes = R.raw.license_apache_2,
        ),
        OssLicenseEntry(
            nameRes = R.string.lic_kolor_name,
            license = "MIT",
            url = "github.com/jordond/material-kolor",
            textRes = R.raw.license_mit,
        ),
    )

@Composable
private fun OssLicensesDialog(onDismiss: () -> Unit) {
    var viewing by remember { mutableStateOf<OssLicenseEntry?>(null) }
    val entry = viewing
    if (entry == null) {
        MintAlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.about_license_title)) },
            text = {
                Column {
                    OSS_LICENSES.forEach { item ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .mintClickable(pressedScale = 0.98f, role = Role.Button) {
                                    viewing = item
                                }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(stringResource(item.nameRes), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "${item.license} · ${item.url}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
            },
        )
    } else {
        LicenseTextDialog(entry = entry, onBack = { viewing = null })
    }
}

@Composable
private fun LicenseTextDialog(
    entry: OssLicenseEntry,
    onBack: () -> Unit,
) {
    val resources = LocalResources.current
    val text =
        remember(entry.textRes, resources) {
            resources
                .openRawResource(entry.textRes)
                .bufferedReader()
                .use { it.readText() }
        }
    MintAlertDialog(
        onDismissRequest = onBack,
        title = {
            Column {
                Text(stringResource(entry.nameRes))
                Text(
                    entry.license,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                modifier =
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
        },
    )
}

@Composable
internal fun UpdateAvailableDialog(
    info: ReleaseInfo,
    updateChecker: UpdateChecker,
    downloadScope: CoroutineScope,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val dlState by updateChecker.downloadState.collectAsStateWithLifecycle()
    var waitingInstallPermission by remember(info.version) { mutableStateOf(false) }

    fun triggerDownload() {
        if (info.apkUrl.isBlank()) {
            onOpenUrl(info.url.ifBlank { UpdateChecker.LANDING_URL })
            onDismiss()
            return
        }
        downloadScope.launch {
            when (updateChecker.downloadAndInstall(ctx.applicationContext, info)) {
                InstallLaunchResult.LAUNCHED -> onDismiss()
                InstallLaunchResult.NEEDS_PERMISSION -> waitingInstallPermission = true
                InstallLaunchResult.FAILED -> Unit
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (!waitingInstallPermission) return@LifecycleEventEffect
        waitingInstallPermission = false
        val st = updateChecker.downloadState.value
        if (st is UpdateDownloadState.ReadyToInstall &&
            st.version == info.version &&
            ctx.packageManager.canRequestPackageInstalls()
        ) {
            when (updateChecker.launchSystemInstaller(ctx.applicationContext, info.version, st.file)) {
                InstallLaunchResult.LAUNCHED -> {
                    onDismiss()
                }

                InstallLaunchResult.FAILED -> {
                    postToast(ctx, R.string.update_install_launch_failed)
                }

                InstallLaunchResult.NEEDS_PERMISSION -> {}
            }
        }
    }

    val stateForVersion =
        when (val s = dlState) {
            is UpdateDownloadState.Downloading if s.version == info.version -> s
            is UpdateDownloadState.ReadyToInstall if s.version == info.version -> s
            is UpdateDownloadState.Failed if s.version == info.version -> s
            else -> UpdateDownloadState.Idle
        }

    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_new_version_title, info.version)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    info.notes?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.update_new_version_body),
                )
                if (info.apkSize > 0L) {
                    Text(
                        text = stringResource(R.string.update_apk_size_hint, formatMiB(info.apkSize)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                MintContentSwap(
                    targetState = stateForVersion,
                    animateSize = true,
                    label = "update-download-state",
                    contentKey = { it::class },
                ) { downloadState ->
                    when (downloadState) {
                        is UpdateDownloadState.Downloading -> {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (downloadState.totalBytes > 0L) {
                                    val targetProgress =
                                        (downloadState.bytesRead.toFloat() / downloadState.totalBytes)
                                            .coerceIn(0f, 1f)
                                    val animatedProgress by animateFloatAsState(
                                        targetValue = targetProgress,
                                        animationSpec = MintTheme.spec(),
                                        label = "update-download-progress",
                                    )
                                    LinearProgressIndicator(
                                        progress = { animatedProgress },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Text(
                                        text =
                                            stringResource(
                                                R.string.update_download_progress,
                                                formatMiB(downloadState.bytesRead),
                                                formatMiB(downloadState.totalBytes),
                                            ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    MintLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    Text(
                                        text = formatMiB(downloadState.bytesRead),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        is UpdateDownloadState.ReadyToInstall -> {
                            if (downloadState.needsInstallPermission && !ctx.packageManager.canRequestPackageInstalls()) {
                                Text(
                                    text = stringResource(R.string.update_install_permission_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        is UpdateDownloadState.Failed -> {
                            val errRes =
                                if (downloadState.error == DownloadError.VERIFY) {
                                    R.string.update_verify_failed
                                } else {
                                    R.string.update_download_failed
                                }
                            Text(
                                text = stringResource(errRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        UpdateDownloadState.Idle -> {}
                    }
                }
            }
        },
        confirmButton = {
            when (stateForVersion) {
                is UpdateDownloadState.Downloading -> {
                    TextButton(onClick = {}, enabled = false) {
                        Text(stringResource(R.string.update_downloading))
                    }
                }

                is UpdateDownloadState.ReadyToInstall -> {
                    TextButton(onClick = {
                        when (updateChecker.launchSystemInstaller(ctx.applicationContext, info.version, stateForVersion.file)) {
                            InstallLaunchResult.LAUNCHED -> {
                                onDismiss()
                            }

                            InstallLaunchResult.NEEDS_PERMISSION -> {
                                waitingInstallPermission = true
                            }

                            InstallLaunchResult.FAILED -> {
                                postToast(ctx, R.string.update_install_launch_failed)
                            }
                        }
                    }) {
                        Text(stringResource(R.string.update_install_now))
                    }
                }

                is UpdateDownloadState.Failed -> {
                    TextButton(onClick = { triggerDownload() }) {
                        Text(stringResource(R.string.update_install_retry))
                    }
                }

                UpdateDownloadState.Idle -> {
                    TextButton(onClick = { triggerDownload() }) {
                        Text(stringResource(R.string.update_go))
                    }
                }
            }
        },
        dismissButton = {
            if (stateForVersion is UpdateDownloadState.Failed) {
                TextButton(onClick = {
                    onOpenUrl(info.url.ifBlank { UpdateChecker.LANDING_URL })
                    onDismiss()
                }) {
                    Text(stringResource(R.string.update_open_landing))
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.update_later))
                }
            }
        },
    )
}

private fun formatMiB(bytes: Long): String {
    val mib = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(java.util.Locale.US, "%.2f MiB", mib)
}

internal fun openExternalUrl(
    context: Context,
    url: String,
) {
    val opened =
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
    if (!opened) {
        postToast(context, R.string.update_open_failed)
    }
}

/** 时长读数：整小时 →「N小时」，不足一小时 →「N 分钟」，混合 →「N小时M分」。 */
@Composable
private fun durationLabel(m: Int): String =
    when {
        m % 60 == 0 -> stringResource(R.string.dur_h, m / 60)
        m < 60 -> stringResource(R.string.minutes_n, m)
        else -> stringResource(R.string.dur_h_m, m / 60, m % 60)
    }

/** 分钟数设置：常用预设芯片 + 「自定义」芯片，点自定义弹输入框（范围外不可保存，取消不改值）。 */
@Composable
internal fun MinutesChoiceRow(
    presets: List<Int>,
    current: Int,
    range: IntRange,
    dialogTitle: String,
    zeroHint: String? = null,
    label: @Composable (Int) -> String = { stringResource(R.string.minutes_n, it) },
    onSelect: (Int) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    val custom = current !in presets
    val customLabel =
        if (custom) {
            stringResource(R.string.detail_custom_value, label(current))
        } else {
            stringResource(R.string.detail_custom)
        }
    val options =
        buildList<Pair<Int?, String>> {
            presets.forEach { m -> add(m to label(m)) }
            add(null to customLabel)
        }
    InlineTabStrip(
        options = options,
        selected = if (custom) null else current,
        onSelect = { v -> if (v == null) editing = true else onSelect(v) },
        contentPadding = PaddingValues(0.dp),
    )
    if (editing) {
        MinutesDialog(range = range, initial = current, title = dialogTitle, zeroHint = zeroHint, onDismiss = { editing = false }, onConfirm = onSelect)
    }
}

@Composable
private fun MinutesDialog(
    range: IntRange,
    initial: Int,
    title: String,
    zeroHint: String?,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by remember { mutableStateOf(initial.toString()) }
    val parsed = text.toIntOrNull()
    val valid = parsed != null && parsed in range
    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                TonalField(
                    label = "",
                    value = text,
                    onChange = { t -> if (t.length <= 6 && t.all { it.isDigit() }) text = t },
                    number = true,
                    isError = !valid,
                    supporting =
                        when {
                            !valid -> stringResource(R.string.detail_minutes_invalid, range.first, range.last)
                            zeroHint != null -> zeroHint
                            else -> null
                        },
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onConfirm(parsed!!)
                onDismiss()
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** HEX 精确输入：合法值实时预览，确定才持久化，取消不改。 */
@Composable
private fun HexColorDialog(
    current: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by remember { mutableStateOf(String.format("#%06X", 0xFFFFFF and current)) }
    val parsed =
        Regex("^#?([0-9A-Fa-f]{6})$")
            .find(text)
            ?.groupValues
            ?.get(1)
            ?.toInt(16)
            ?.or(0xFF000000.toInt())
    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.theme_hex)) },
        text = {
            Column {
                TonalField(
                    label = "",
                    value = text,
                    onChange = { t ->
                        text = t.filter { it == '#' || it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' }.take(7)
                    },
                    isError = parsed == null,
                    supporting = if (parsed == null) stringResource(R.string.theme_hex_invalid) else null,
                )
                Spacer(Modifier.height(12.dp))
                // 未输入合法值时用当前色阶托底预览，不硬编码颜色
                val newPreview = if (parsed != null) Color(parsed) else MaterialTheme.colorScheme.surfaceContainerHighest
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(32.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(current)),
                        )
                        Text(stringResource(R.string.theme_hex_current), style = MaterialTheme.typography.labelSmall)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(32.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(newPreview),
                        )
                        Text(stringResource(R.string.theme_hex_new), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = parsed != null, onClick = {
                onConfirm(parsed!!)
                onDismiss()
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
