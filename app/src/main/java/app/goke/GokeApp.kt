package app.goke

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import app.goke.advanced.AdvancedController
import app.goke.calendar.CalendarSubscriptionManager
import app.goke.calendar.CalendarSubscriptionStore
import app.goke.calendar.CalendarSyncStore
import app.goke.calendar.SystemCalendarSync
import app.goke.core.campus.CampusAdapterFactory
import app.goke.core.campus.CampusHost
import app.goke.core.campus.CampusRepoPort
import app.goke.core.campus.CampusVault
import app.goke.core.campus.ErkeAdapter
import app.goke.core.campus.HotWaterAdapter
import app.goke.core.campus.JxfwAdapter
import app.goke.core.campus.JxfwStrings
import app.goke.core.campus.RepairAdapter
import app.goke.core.campus.TzcsAdapter
import app.goke.core.campus.TzcsStrings
import app.goke.core.campus.UnavailableCampusAdapterFactory
import app.goke.core.campus.WorkStudyAdapter
import app.goke.core.change.ChangeSet
import app.goke.core.change.Unify
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwNotice
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Snapshot
import app.goke.core.subscription.SubscribedEvent
import app.goke.data.Attachments
import app.goke.data.AutoBackup
import app.goke.data.CURRENT_TELEMETRY_NOTICE_VERSION
import app.goke.data.CourseColorMode
import app.goke.data.HotWaterBillCacheStore
import app.goke.data.MintDb
import app.goke.data.ParcelRuleStore
import app.goke.data.PortalReachabilityChecker
import app.goke.data.Repository
import app.goke.data.SecretStore
import app.goke.data.Settings
import app.goke.data.SettingsStore
import app.goke.data.Telemetry
import app.goke.data.TelemetryFilters
import app.goke.data.ThemePaletteStyle
import app.goke.data.ThemeSource
import app.goke.data.TimetableCardStyle
import app.goke.data.UpdateChecker
import app.goke.debug.DebugHooks
import app.goke.focus.FocusAmbientAudioController
import app.goke.focus.FocusTimerManager
import app.goke.focus.FocusTimerStore
import app.goke.hotwater.HotWaterArrearsWorker
import app.goke.hotwater.HotWaterShowerRecord
import app.goke.hotwater.HotWaterTaskCopy
import app.goke.jxfw.JxfwGradeCheckWorker
import app.goke.jxfw.JxfwWeeklySyncWorker
import app.goke.lanweb.LanWebManager
import app.goke.mcp.LocalMcpManager
import app.goke.mcp.McpStore
import app.goke.notify.LiveClassNotifier
import app.goke.notify.Notifications
import app.goke.notify.ParcelCapture
import app.goke.notify.ParcelListenerService
import app.goke.notify.ParcelSmsReceiver
import app.goke.notify.ReminderScheduler
import app.goke.share.TimetableShareManager
import app.goke.share.TimetableShareStore
import app.goke.sync.PeriodicSync
import app.goke.sync.WebDavSyncManager
import app.goke.sync.WebDavSyncStore
import app.goke.ui.campus.clearRepairBitmapCache
import app.goke.ui.components.clearAttachmentBitmapCache
import app.goke.ui.components.clearWallpaperCache
import app.goke.ui.screens.jxfwTermLabel
import app.goke.widget.HotWaterWidgetProvider
import app.goke.widget.WidgetKit
import app.goke.workstudy.WorkStudySyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/** 应用级容器：数据仓库、设置、密钥、提醒调度、本地 MCP 与高级修改预览控制器。open 仅为测试子类（SmokeTestApp）服务。 */
open class GokeApp : Application() {
    private class LazyManager<T : Any>(
        private val onResolve: ((T?) -> Unit)? = null,
        private val factory: () -> T,
    ) {
        private val delegate =
            lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                factory().also { created ->
                    if (overrideValue == null) {
                        onResolve?.invoke(created)
                    }
                }
            }

        @Volatile
        private var overrideValue: T? = null

        val isInitialized: Boolean
            get() = overrideValue != null || delegate.isInitialized()

        fun get(): T = overrideValue ?: delegate.value

        fun override(value: T?) {
            overrideValue = value
            onResolve?.invoke(value ?: if (delegate.isInitialized()) delegate.value else null)
        }
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + Telemetry.coroutineExceptionHandler)
    lateinit var repo: Repository
        private set
    lateinit var settings: SettingsStore
        private set

    private val campusHostLazy = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { createCampusHost() }
    private val campusAdapterFactoryLazy = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { loadCampusAdapterFactory() }

    private val portalCheckerLazy = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { PortalReachabilityChecker() }
    val portalChecker: PortalReachabilityChecker get() = portalCheckerLazy.value

    private val parcelRulesLazy = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { ParcelRuleStore(this) }
    val parcelRules: ParcelRuleStore get() = parcelRulesLazy.value

    private val secretsLazy = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { SecretStore(this) }
    val secrets: SecretStore get() = secretsLazy.value

    private val remindersLazy = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { ReminderScheduler(this) }
    val reminders: ReminderScheduler get() = remindersLazy.value

    private val advancedLazy = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { AdvancedController(this) }
    val advanced: AdvancedController get() = advancedLazy.value

    private val jxfwFlow = MutableStateFlow<JxfwAdapter?>(null)
    internal val jxfwStateFlow: StateFlow<JxfwAdapter?> = jxfwFlow.asStateFlow()
    private val jxfwLazy =
        LazyManager(onResolve = { jxfwFlow.value = it }) {
            campusAdapterFactoryLazy.value.createJxfw(this, campusHostLazy.value)
        }
    val jxfw: JxfwAdapter get() = jxfwLazy.get()

    internal fun cachedGradesIfInitialized(): List<JxfwGrade>? =
        jxfwFlow.value
            ?.gradesState
            ?.value
            ?.grades

    private val tzcsFlow = MutableStateFlow<TzcsAdapter?>(null)
    internal val tzcsStateFlow: StateFlow<TzcsAdapter?> = tzcsFlow.asStateFlow()
    private val tzcsLazy =
        LazyManager(onResolve = { tzcsFlow.value = it }) {
            campusAdapterFactoryLazy.value.createTzcs(this, campusHostLazy.value)
        }
    val tzcs: TzcsAdapter get() = tzcsLazy.get()

    private val hotWaterFlow = MutableStateFlow<HotWaterAdapter?>(null)
    internal val hotWaterStateFlow: StateFlow<HotWaterAdapter?> = hotWaterFlow.asStateFlow()
    private val hotWaterLazy =
        LazyManager(onResolve = { hotWaterFlow.value = it }) {
            campusAdapterFactoryLazy.value.createHotWater(this, campusHostLazy.value)
        }
    val hotWater: HotWaterAdapter get() = hotWaterLazy.get()

    private val hotWaterBillsCacheLazy = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { HotWaterBillCacheStore(this) }
    val hotWaterBillsCache: HotWaterBillCacheStore get() = hotWaterBillsCacheLazy.value

    private val workStudyFlow = MutableStateFlow<WorkStudyAdapter?>(null)
    internal val workStudyStateFlow: StateFlow<WorkStudyAdapter?> = workStudyFlow.asStateFlow()
    private val workStudyLazy =
        LazyManager(onResolve = { workStudyFlow.value = it }) {
            campusAdapterFactoryLazy.value.createWorkStudy(this, campusHostLazy.value)
        }
    val workStudy: WorkStudyAdapter get() = workStudyLazy.get()

    private val erkeFlow = MutableStateFlow<ErkeAdapter?>(null)
    internal val erkeStateFlow: StateFlow<ErkeAdapter?> = erkeFlow.asStateFlow()
    private val erkeLazy =
        LazyManager(onResolve = { erkeFlow.value = it }) {
            campusAdapterFactoryLazy.value.createErke(this, campusHostLazy.value)
        }
    val erke: ErkeAdapter get() = erkeLazy.get()

    private val repairFlow = MutableStateFlow<RepairAdapter?>(null)
    internal val repairStateFlow: StateFlow<RepairAdapter?> = repairFlow.asStateFlow()
    private val repairLazy =
        LazyManager(onResolve = { repairFlow.value = it }) {
            campusAdapterFactoryLazy.value.createRepair(this, campusHostLazy.value)
        }
    val repair: RepairAdapter get() = repairLazy.get()

    private val calendarSyncLazy =
        LazyManager {
            SystemCalendarSync(this, repo, settings, CalendarSyncStore(this), scope)
        }
    val calendarSync: SystemCalendarSync get() = calendarSyncLazy.get()

    private val calendarSubscriptionsFlow = MutableStateFlow<CalendarSubscriptionManager?>(null)
    internal val calendarSubscriptionsStateFlow: StateFlow<CalendarSubscriptionManager?> = calendarSubscriptionsFlow.asStateFlow()
    private val calendarSubscriptionsLazy =
        LazyManager(onResolve = { calendarSubscriptionsFlow.value = it }) {
            CalendarSubscriptionManager(this, CalendarSubscriptionStore(this), scope)
        }
    val calendarSubscriptions: CalendarSubscriptionManager get() = calendarSubscriptionsLazy.get()

    private val webDavSyncLazy =
        LazyManager {
            WebDavSyncManager(this, repo, WebDavSyncStore(this), secrets, scope)
        }
    val webDavSync: WebDavSyncManager get() = webDavSyncLazy.get()

    private val mcpLazy =
        lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            LocalMcpManager(
                repo = repo,
                store = McpStore(this, secrets),
                scope = scope,
                settings = { settings.value },
                jxfw = jxfw,
                tzcs = tzcs,
                hotWater = hotWater,
                workStudy = workStudy,
                shiftCourseTitle = { getString(R.string.shift_course_name) },
            )
        }
    val mcp: LocalMcpManager get() = mcpLazy.value

    private val lanWebLazy =
        lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            LanWebManager(
                context = this,
                repo = repo,
                mcp = mcp,
                settingsProvider = { settings.value },
                shiftCourseTitle = { getString(R.string.shift_course_name) },
                subscribedEventsProvider = { calendarSubscriptions.enabledOverlayEvents() },
            )
        }
    val lanWeb: LanWebManager get() = lanWebLazy.value

    private val focusAmbientAudioLazy =
        lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            FocusAmbientAudioController(
                context = this,
                scope = scope,
                initialConfig = settings.value.focusAmbientConfig,
            )
        }
    val focusAmbientAudio: FocusAmbientAudioController get() = focusAmbientAudioLazy.value

    internal fun isFocusAmbientAudioInitialized(): Boolean = focusAmbientAudioLazy.isInitialized()

    private val focusTimerLazy =
        lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            FocusTimerManager(
                context = this,
                repo = repo,
                scope = scope,
                uiActive = uiActive,
                ambientAudio = focusAmbientAudio,
            )
        }
    val focusTimer: FocusTimerManager get() = focusTimerLazy.value

    private val workStudySyncLazy =
        lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            WorkStudySyncManager(
                workStudyProvider = { workStudy },
                settingsProvider = { settings.value },
                snapshotProvider = { repo.snapshot.value },
                hasCredentials = {
                    hasPersistedJxfwUser() &&
                        !secrets.jxfwPassword().isNullOrBlank()
                },
                courseTitle = { getString(R.string.shift_course_name) },
                scope = scope,
            )
        }
    val workStudySync: WorkStudySyncManager get() = workStudySyncLazy.value

    internal fun hasPersistedJxfwUser(): Boolean = !getSharedPreferences("jxfw", Context.MODE_PRIVATE).getString("user", null).isNullOrBlank()

    internal fun hasPersistedJxfwData(): Boolean {
        val sp = getSharedPreferences("jxfw", Context.MODE_PRIVATE)
        return !sp.getString("user", null).isNullOrBlank() ||
            !sp.getString("grades_json", null).isNullOrBlank() ||
            !sp.getString("notices_json", null).isNullOrBlank()
    }

    internal fun hasPersistedTzcsData(): Boolean {
        val sp = getSharedPreferences("tzcs", Context.MODE_PRIVATE)
        return !sp.getString("reports_json", null).isNullOrBlank() ||
            !sp.getString("username", null).isNullOrBlank()
    }

    internal fun hasPersistedHotWaterData(): Boolean =
        !getSharedPreferences("secrets", Context.MODE_PRIVATE).getString("hw_user_id", null).isNullOrBlank() ||
            getSharedPreferences("hotwater", Context.MODE_PRIVATE).getLong("last_check_at", 0L) > 0L

    internal fun hasPersistedHotWaterArrearsEnabled(): Boolean =
        getSharedPreferences("hotwater", Context.MODE_PRIVATE).getBoolean("arrears_todo_enabled", false) &&
            !getSharedPreferences("secrets", Context.MODE_PRIVATE).getString("hw_user_id", null).isNullOrBlank()

    internal fun hasPersistedWorkStudyData(): Boolean = !getSharedPreferences("work_study", Context.MODE_PRIVATE).getString("snapshot_json", null).isNullOrBlank()

    internal fun hasPersistedErkeData(): Boolean = !getSharedPreferences("erke", Context.MODE_PRIVATE).getString("snapshot_json", null).isNullOrBlank()

    internal fun hasPersistedRepairData(): Boolean = !getSharedPreferences("hqgl_repair", Context.MODE_PRIVATE).getString("snapshot_json", null).isNullOrBlank()

    private val timetableShareLazy =
        lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            TimetableShareManager(
                repo = repo,
                store = TimetableShareStore(this, secrets),
                jxfw = jxfw,
                defaultServerUrlProvider = { TimetableShareManager.DEFAULT_SERVER_URL },
            )
        }
    val timetableShare: TimetableShareManager get() = timetableShareLazy.value

    private val updateCheckerLazy = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { UpdateChecker(settings) }
    val updateChecker: UpdateChecker get() = updateCheckerLazy.value

    private val feedbackLazy =
        lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            app.goke.ui.FeedbackEngine(this) { settings.value }
        }
    val feedback: app.goke.ui.FeedbackEngine get() = feedbackLazy.value

    /** 外部入口（通知 / 小组件 / 快捷方式 / 分享）待处理的动作，由根组合消费后清空。 */
    val links = MutableStateFlow<DeepLink?>(null)

    /** 勤工俭学的预期内提示（如未找到勤工俭学项目）：只提示用户，不进错误报告弹窗。 */
    val workStudyNotice = MutableStateFlow<String?>(null)

    /** 有 Activity 在前台时为 true。小组件 tick / 开机 / 通知监听拉起的进程为 false：
     *  这些进程只需要读库刷新小组件与提醒，不需要网络同步和教务抓取。 */
    val uiActive = MutableStateFlow(false)

    private val foregroundInitialized = AtomicBoolean(false)

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    override fun onCreate() {
        super.onCreate()
        DebugHooks.init(this)
        repo =
            Repository(
                db = MintDb(this),
                onAfterPurge = { snapshot, lastUndoable ->
                    Attachments.pruneOrphansRetainingUndo(this, snapshot, lastUndoable)
                },
            )
        settings = SettingsStore(this)
        Telemetry.init(this, settings.value, allowFlush = uiActive.value)
        // 首屏仅依赖 repo 与 settings：立即在 IO 启动读库，其余控制器均按需延迟构造
        val initialSmsCaptureEnabled = settings.value.smsCaptureEnabled
        val loadJob =
            scope.launch {
                repo.load()
                // benchmark 变体：首启塞一份可滚动数据（release/debug 里 BENCHMARK=false，常量折叠后整段消失）
                if (BuildConfig.BENCHMARK) BenchSeed.seed(repo)
                // 一次性迁移：日程并进待办（「有时间的待办」），此后不再产生日程记录
                if (!settings.value.unifiedTasks) {
                    val snap = repo.snapshot.value
                    Unify.changeSet(snap, System.currentTimeMillis())?.let { repo.commit(it) }
                    settings.update { it.copy(unifiedTasks = true) }
                }
                if (!settings.value.examTasksMigrated) {
                    JxfwSync.migrateExamTasksToCourses(repo.snapshot.value, System.currentTimeMillis())?.let { repo.commit(it) }
                    settings.update { it.copy(examTasksMigrated = true) }
                }
            }
        scope.launch {
            loadJob.join()
            // 仅当存在持久化进行中专注计时或首次进入前台时，才恢复专注计时器并监听白噪音配置
            launch {
                val hadActiveTimer = FocusTimerStore.hasActive(this@GokeApp)
                if (!hadActiveTimer) {
                    uiActive.first { it }
                }
                if (hadActiveTimer || FocusTimerStore.hasActive(this@GokeApp)) {
                    focusTimer.restore(
                        allowStartForegroundService = uiActive.value || Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM,
                    )
                }
                settings.flow
                    .map { it.focusAmbientConfig }
                    .distinctUntilChanged()
                    .collect { config ->
                        focusAmbientAudio.updateConfig(config)
                    }
            }
            // 仅前台入口触发校园适配器全量水合、规则预热、快捷方式/通知渠道/过期更新包清理与一次性旧任务回收；
            // 后台唤醒（小组件 tick / 通知监听 / Worker）只由具体入口按需水合自身依赖
            launch(Dispatchers.IO) {
                uiActive.first { it }
                ensureForegroundInitialized()
            }
            // 首次进入前台且用户已确认首次提示后，按周期静默检测更新（小组件 / 闹钟拉起的后台进程不碰网络）
            launch(Dispatchers.IO) {
                uiActive.first { it }
                settings.flow.first { it.telemetryNoticeVersion >= CURRENT_TELEMETRY_NOTICE_VERSION }
                runCatching { updateChecker.maybeAutoCheck() }
            }
            // 回到前台才做遥测上报、系统日历监听与教务抓取；后台拉起的进程（小组件 tick / 开机）不碰网络
            launch {
                var wasActive = false
                uiActive.collect { active ->
                    if (active || calendarSyncLazy.isInitialized) {
                        calendarSync.updateObserving(active)
                    }
                    if (active) {
                        wasActive = true
                        Telemetry.enableForegroundFlush()
                        calendarSync.requestSync(delayMs = 1200, respectResumeCooldown = true)
                        if (calendarSubscriptionsLazy.isInitialized || CalendarSubscriptionStore.hasPersistedFile(this@GokeApp)) {
                            launch { calendarSubscriptions.refreshAll(dueOnly = true) }
                        }
                        webDavSync.requestDebouncedSync(delayMs = 1500, respectResumeCooldown = true)
                        if (jxfwLazy.isInitialized || hasPersistedJxfwUser()) {
                            launch { jxfw.catchUp() }
                        }
                        val smsCaptureEnabled = settings.value.smsCaptureEnabled
                        ParcelSmsReceiver.syncEnabled(this@GokeApp, smsCaptureEnabled)
                        if (smsCaptureEnabled) {
                            launch(Dispatchers.IO) {
                                ParcelCapture.scanRecentSmsInbox(
                                    this@GokeApp,
                                    respectResumeCooldown = true,
                                    holdWakeLock = false,
                                )
                                if (!ParcelListenerService.isConnected &&
                                    NotificationManagerCompat.getEnabledListenerPackages(this@GokeApp).contains(packageName)
                                ) {
                                    runCatching {
                                        NotificationListenerService.requestRebind(
                                            ComponentName(this@GokeApp, ParcelListenerService::class.java),
                                        )
                                    }
                                }
                            }
                        }
                    } else if (wasActive) {
                        wasActive = false
                        Telemetry.onAppBackgrounded()
                        if (webDavSyncLazy.isInitialized) {
                            webDavSync.flushPendingSyncIfNeeded()
                        }
                    }
                }
            }
            // 本地数据有变化后，稍后触发系统日历对账、WebDAV 防抖同步与勤工俭学本地 → 云端双向同步钩子
            launch {
                var isInitial = true
                var prevWorkStudySnap: Snapshot? = null
                repo.snapshot.collect { snap ->
                    if (!isInitial || uiActive.value) {
                        val prev = prevWorkStudySnap
                        if (workStudySyncLazy.isInitialized()) {
                            workStudySync.onLocalSnapshotChanged(snap)
                        } else if (
                            !isInitial &&
                            prev != null &&
                            hasPersistedJxfwUser() &&
                            (
                                prev.semesters !== snap.semesters ||
                                    prev.courses !== snap.courses ||
                                    prev.exceptions !== snap.exceptions
                            )
                        ) {
                            workStudySync.seedBaseline(prev)
                            workStudySync.onLocalSnapshotChanged(snap)
                        }
                        if (calendarSyncLazy.isInitialized || CalendarSyncStore.shouldSyncOnLocalChange(this@GokeApp)) {
                            calendarSync.onLocalSnapshotChanged(snap)
                        }
                    }
                    prevWorkStudySnap = snap
                    if (!isInitial && uiActive.value) {
                        webDavSync.onLocalSnapshotChanged()
                    }
                    isInitial = false
                }
            }
            launch {
                var isInitial = true
                settings.flow
                    .map { it.quickAddNotif }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        val initial = isInitial
                        isInitial = false
                        if (enabled) {
                            Notifications.postQuickAdd(this@GokeApp)
                        } else if (!initial) {
                            Notifications.cancelQuickAdd(this@GokeApp)
                        }
                    }
            }
            val initialCombinedEnabled = settings.value.parcelEnabled || settings.value.smsCaptureEnabled
            launch {
                var lastCombinedEnabled = initialCombinedEnabled
                settings.flow
                    .map { it.parcelEnabled || it.smsCaptureEnabled }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        if (enabled != lastCombinedEnabled) {
                            lastCombinedEnabled = enabled
                            ParcelSmsReceiver.syncEnabled(this@GokeApp, enabled)
                            if (enabled) {
                                launch(Dispatchers.IO) { parcelRules.preload() }
                            }
                        }
                    }
            }
            // 数据或设置变化后重新排提醒并按切片差异定向刷新受影响的桌面小组件（防抖，避免连续编辑时反复调度）
            val relevantSettings =
                settings.flow
                    .map { st ->
                        SideEffectSettingsKey(
                            autoBackup = st.autoBackup,
                            autoMute = st.autoMute,
                            backupKeep = st.backupKeep,
                            courseColorMode = st.courseColorMode,
                            dailyDigest = st.dailyDigest,
                            defaultBlockMinutes = st.defaultBlockMinutes,
                            digestHour = st.digestHour,
                            digestMinute = st.digestMinute,
                            eveningDigest = st.eveningDigest,
                            eveningDigestHour = st.eveningDigestHour,
                            eveningDigestMinute = st.eveningDigestMinute,
                            courseRemindMinutes = st.effectiveCourseRemindMinutes,
                            examRemindMinutes = st.effectiveExamRemindMinutes,
                            examRemindPersistent = st.examRemindPersistent,
                            liveClassEnabled = st.liveClassEnabled,
                            parcelEnabled = st.parcelEnabled,
                            remindCourse = st.remindCourse,
                            remindEvent = st.remindEvent,
                            remindExam = st.remindExam,
                            remindTask = st.remindTask,
                            showSmsEnabled = st.showSmsEnabled,
                            showTeacher = st.showTeacher,
                            showWeekend = st.showWeekend,
                            weekStartsMonday = st.weekStartsMonday,
                            themeScopeWidgets = st.themeScopeWidgets,
                            themeSource = st.themeSource,
                            seedColor = st.seedColor,
                            paletteStyle = st.paletteStyle,
                            timetableCardStyle = st.timetableCardStyle,
                            deferredExamKeys = st.deferredExamKeys,
                            dismissedAutoDeferredExamKeys = st.dismissedAutoDeferredExamKeys,
                        ) to st
                    }.distinctUntilChanged { old, new -> old.first == new.first }
            val relevantGrades =
                jxfwFlow
                    .flatMapLatest { adapter ->
                        adapter?.gradesState?.map { it.grades } ?: flowOf(emptyList())
                    }.distinctUntilChanged()
            val subscribedOverlayEvents =
                calendarSubscriptionsFlow
                    .flatMapLatest { manager ->
                        manager?.state?.map { it.enabledOverlayEvents } ?: flowOf(emptyList())
                    }.distinctUntilChanged()
            val foregroundEntered =
                MutableStateFlow(uiActive.value).also { flag ->
                    launch {
                        uiActive.first { it }
                        flag.value = true
                    }
                }
            var prevSnap: Snapshot? = null
            var prevSettings: Settings? = null
            var prevGrades: List<JxfwGrade>? = null
            var prevSubscribedEvents: List<SubscribedEvent>? = null
            var skippedInitialBackgroundSweep = false
            combine(
                combine(repo.snapshot, relevantSettings) { s, (_, st) -> s to st },
                combine(relevantGrades, subscribedOverlayEvents) { grades, events -> grades to events },
                foregroundEntered,
            ) { (s, st), (grades, subscribedEvents), inForeground ->
                Triple(s to st, grades to subscribedEvents, inForeground)
            }.debounce(800)
                .collect { (snapSettings, gradesEvents, inForeground) ->
                    val (snap, st) = snapSettings
                    val (grades, subscribedEvents) = gradesEvents
                    val isInitial = prevSnap == null
                    if (isInitial && !inForeground) {
                        prevSnap = snap
                        prevSettings = st
                        prevGrades = grades
                        prevSubscribedEvents = subscribedEvents
                        skippedInitialBackgroundSweep = true
                        clearImmediateSyncState()
                        return@collect
                    }
                    val runForegroundSweep = skippedInitialBackgroundSweep && inForeground
                    if (runForegroundSweep) {
                        skippedInitialBackgroundSweep = false
                    }
                    val synced = consumeImmediateSyncState()
                    val decision =
                        evaluateDebouncedSync(
                            isInitial = isInitial,
                            runForegroundSweep = runForegroundSweep,
                            prevSnap = prevSnap,
                            currSnap = snap,
                            prevSettings = prevSettings,
                            currSettings = st,
                            prevGrades = prevGrades,
                            currGrades = grades,
                            prevSubscribedEvents = prevSubscribedEvents,
                            currSubscribedEvents = subscribedEvents,
                            immediateSync = synced,
                        )
                    if (!decision.hasWork) {
                        prevSnap = snap
                        prevSettings = st
                        prevGrades = grades
                        prevSubscribedEvents = subscribedEvents
                        return@collect
                    }
                    if (decision.runReminders) {
                        reminders.reschedule(snap, st, subscribedEvents = subscribedEvents)
                    }
                    if (decision.runSideEffects) {
                        LiveClassNotifier.refresh(this@GokeApp, snap, st.liveClassEnabled)
                        launch(Dispatchers.IO) { AutoBackup.maybeRun(this@GokeApp, snap, st) }
                    }
                    prevSnap = snap
                    prevSettings = st
                    prevGrades = grades
                    prevSubscribedEvents = subscribedEvents
                    if (decision.runWidgets && WidgetKit.hasActiveWidgets(this@GokeApp)) {
                        withContext(Dispatchers.Default) {
                            val refreshPlan =
                                WidgetKit.planRefresh(
                                    ctx = this@GokeApp,
                                    prevSnap = decision.widgetPrevSnap,
                                    currSnap = snap,
                                    prevSettings = decision.widgetPrevSettings,
                                    currSettings = st,
                                    prevGrades = decision.widgetPrevGrades,
                                    currGrades = grades,
                                )
                            if (!refreshPlan.isEmpty) {
                                WidgetKit.applyRefreshPlan(this@GokeApp, refreshPlan, snap, st, grades = grades)
                            }
                        }
                    }
                }
        }
    }

    private val immediateSyncLock = Any()
    private var lastImmediateSync: ImmediateSyncState? = null

    private fun consumeImmediateSyncState(): ImmediateSyncState? =
        synchronized(immediateSyncLock) {
            lastImmediateSync.also { lastImmediateSync = null }
        }

    internal fun clearImmediateSyncState() {
        synchronized(immediateSyncLock) {
            lastImmediateSync = null
        }
    }

    internal fun peekImmediateSyncStateForTest(): ImmediateSyncState? =
        synchronized(immediateSyncLock) {
            lastImmediateSync
        }

    /**
     * 快捷操作（小组件勾选/通知栏操作/桌面悬浮层提交）完成后立即执行定向刷新，
     * 并记录即时同步状态供 800ms 防抖观察器去重。
     */
    internal suspend fun syncAfterQuickAction(
        prevSnap: Snapshot,
        currSnap: Snapshot,
        rescheduleReminders: Boolean = true,
    ): WidgetKit.WidgetRefreshPlan {
        val st = settings.value
        val subscribedEvents =
            if (rescheduleReminders) {
                val events =
                    if (calendarSubscriptionsLazy.isInitialized || CalendarSubscriptionStore.hasPersistedFile(this)) {
                        calendarSubscriptions.ensureLoaded()
                        calendarSubscriptions.enabledOverlayEvents()
                    } else {
                        emptyList()
                    }
                events.also {
                    reminders.reschedule(currSnap, st, subscribedEvents = it)
                }
            } else {
                null
            }
        val plan =
            withContext(Dispatchers.Default) {
                val grades = cachedGradesIfInitialized()
                WidgetKit.refreshAffectedWidgets(
                    ctx = this@GokeApp,
                    prevSnap = prevSnap,
                    currSnap = currSnap,
                    st = st,
                    grades = grades,
                )
            }
        recordImmediateSync(
            prevSnap = prevSnap,
            currSnap = currSnap,
            settings = st,
            subscribedEvents = subscribedEvents,
            remindersSynced = rescheduleReminders,
            widgetsSynced = true,
        )
        return plan
    }

    internal fun recordImmediateSync(
        prevSnap: Snapshot,
        currSnap: Snapshot,
        settings: Settings,
        subscribedEvents: List<SubscribedEvent>?,
        remindersSynced: Boolean,
        widgetsSynced: Boolean,
    ) {
        synchronized(immediateSyncLock) {
            val previous = lastImmediateSync
            val chainedBaseSnap =
                if (previous != null && previous.widgetsSynced && previous.snap == prevSnap && previous.settings == settings) {
                    previous.widgetBaseSnap
                } else {
                    prevSnap
                }
            lastImmediateSync =
                ImmediateSyncState(
                    widgetBaseSnap = chainedBaseSnap,
                    snap = currSnap,
                    settings = settings,
                    subscribedEvents = subscribedEvents,
                    remindersSynced = remindersSynced,
                    widgetsSynced = widgetsSynced,
                )
        }
    }

    /** 首次进入前台时在后台线程按功能开关与持久化状态按需预热必要模块，并执行一次性/按版本门控的 UI 启动任务。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    internal fun ensureForegroundInitialized() {
        if (!foregroundInitialized.compareAndSet(false, true)) return
        val st = settings.value
        if (st.parcelEnabled || st.smsCaptureEnabled) {
            parcelRules.preload()
        }
        if (jxfwLazy.isInitialized || hasPersistedJxfwUser()) {
            jxfw.hydrate()
            jxfw.ensureAlarm()
        }
        if (calendarSubscriptionsLazy.isInitialized || CalendarSubscriptionStore.hasPersistedFile(this)) {
            scope.launch { calendarSubscriptions.ensureLoaded() }
        }
        if (hotWaterLazy.isInitialized || hasPersistedHotWaterArrearsEnabled()) {
            hotWater.hydrate()
        }
        scope.launch {
            calendarSync.state
                .map { it.prefs.enabled }
                .distinctUntilChanged()
                .collect {
                    calendarSync.updateObserving(uiActive.value)
                    PeriodicSync.followCalendar(this@GokeApp, it)
                }
        }
        scope.launch {
            webDavSync.state
                .map { it.prefs.enabled && it.prefs.isConfigured }
                .distinctUntilChanged()
                .collect { enabled ->
                    PeriodicSync.followWebDav(this@GokeApp, enabled)
                }
        }
        scope.launch {
            hotWaterFlow
                .flatMapLatest { adapter ->
                    adapter?.state?.map { it.isBound && it.config.arrearsTodoEnabled } ?: flowOf(false)
                }.distinctUntilChanged()
                .collect { HotWaterArrearsWorker.follow(this@GokeApp, it) }
        }
        PeriodicSync.cancelLegacyCloudSync(this)
        updateChecker.clearStalePendingUpdate(cacheDir)
        val sp = getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        val versionCode = BuildConfig.VERSION_CODE
        Notifications.ensureChannels(this)
        if (sp.getInt(KEY_SHORTCUTS_VERSION_CODE, -1) != versionCode) {
            DeepLinks.publishShortcuts(this)
            sp.edit { putInt(KEY_SHORTCUTS_VERSION_CODE, versionCode) }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            clearWallpaperCache()
            clearRepairBitmapCache()
            clearAttachmentBitmapCache()
        }
    }

    private data class SideEffectSettingsKey(
        val autoBackup: Boolean,
        val autoMute: Boolean,
        val backupKeep: Int,
        val courseColorMode: CourseColorMode,
        val dailyDigest: Boolean,
        val defaultBlockMinutes: Int,
        val digestHour: Int,
        val digestMinute: Int,
        val eveningDigest: Boolean,
        val eveningDigestHour: Int,
        val eveningDigestMinute: Int,
        val courseRemindMinutes: List<Int>,
        val examRemindMinutes: List<Int>,
        val examRemindPersistent: Boolean,
        val liveClassEnabled: Boolean,
        val parcelEnabled: Boolean,
        val remindCourse: Boolean,
        val remindEvent: Boolean,
        val remindExam: Boolean,
        val remindTask: Boolean,
        val showSmsEnabled: Boolean,
        val showTeacher: Boolean,
        val showWeekend: Boolean,
        val weekStartsMonday: Boolean,
        val themeScopeWidgets: Boolean,
        val themeSource: ThemeSource,
        val seedColor: Int,
        val paletteStyle: ThemePaletteStyle,
        val timetableCardStyle: TimetableCardStyle,
        val deferredExamKeys: Set<String>,
        val dismissedAutoDeferredExamKeys: Set<String>,
    )

    private fun loadCampusAdapterFactory(): CampusAdapterFactory =
        runCatching {
            Class
                .forName(PRIVATE_ADAPTER_FACTORY)
                .getDeclaredConstructor()
                .newInstance() as CampusAdapterFactory
        }.getOrElse { UnavailableCampusAdapterFactory }

    internal fun createCampusHost(): CampusHost =
        object : CampusHost {
            override val vault: CampusVault get() = secrets
            override val repo: CampusRepoPort =
                object : CampusRepoPort {
                    override val snapshot: StateFlow<Snapshot> get() = this@GokeApp.repo.snapshot

                    override suspend fun awaitReady() {
                        this@GokeApp.repo.ready.first { it }
                    }

                    override suspend fun loadIfEmpty() {
                        if (!this@GokeApp.repo.ready.value) {
                            this@GokeApp.repo.load()
                        }
                    }

                    override suspend fun ensureDefaultSemester() {
                        this@GokeApp.repo.ensureDefaultSemester()
                    }

                    override suspend fun commit(changeSet: ChangeSet) {
                        this@GokeApp.repo.commit(changeSet)
                    }
                }

            override val jxfwStrings: JxfwStrings =
                object : JxfwStrings {
                    override val progressLogin: String get() = getString(R.string.jxfw_progress_login)
                    override val progressExams: String get() = getString(R.string.jxfw_progress_exams)
                    override val progressSaving: String get() = getString(R.string.jxfw_progress_saving)
                    override val resultSemesterOver: String get() = getString(R.string.jxfw_result_semester_over)
                    override val resultManualSemester: String get() = getString(R.string.jxfw_result_manual_semester)
                    override val resultNoSemester: String get() = getString(R.string.jxfw_result_no_semester)
                    override val notifyTitle: String get() = getString(R.string.jxfw_notify_title)
                    override val errNoCredentials: String get() = getString(R.string.jxfw_err_no_credentials)
                    override val errNetwork: String get() = getString(R.string.jxfw_err_network)
                    override val errUnsupported: String get() = getString(R.string.jxfw_err_unsupported)

                    override fun progressCourses(
                        done: Int,
                        total: Int,
                    ): String = getString(R.string.jxfw_progress_courses, done, total)

                    override fun progressRefineWeeks(
                        done: Int,
                        total: Int,
                    ): String = getString(R.string.jxfw_progress_refine_weeks, done, total)

                    override fun progressWeek(week: Int): String = getString(R.string.jxfw_progress_week, week)

                    override fun resultFull(
                        courses: Int,
                        exams: Int,
                    ): String = getString(R.string.jxfw_result_full, courses, exams)

                    override fun resultExams(exams: Int): String = getString(R.string.jxfw_result_exams, exams)

                    override fun resultNoChange(week: Int): String = getString(R.string.jxfw_result_nochange, week)

                    override fun resultChanged(
                        week: Int,
                        changes: Int,
                    ): String = getString(R.string.jxfw_result_changed, week, changes)

                    override fun termName(term: String): String = jxfwTermLabel(this@GokeApp, term)
                }

            override val tzcsStrings: TzcsStrings =
                object : TzcsStrings {
                    override val errUnknown: String get() = getString(R.string.tzcs_err_unknown)
                    override val errNetwork: String get() = getString(R.string.tzcs_err_network)
                    override val sessionExpired: String get() = getString(R.string.tzcs_session_expired)
                    override val errUnsupported: String get() = getString(R.string.tzcs_err_unsupported)
                }

            override fun recordError(
                tag: String,
                throwable: Throwable,
            ) {
                recordCampusError(tag, throwable)
            }

            override fun recordBreadcrumb(
                tag: String,
                message: String,
            ) {
                Telemetry.exceptionStep(tag, message)
            }

            override fun postWeeklyJxfwNotification(
                title: String,
                body: String,
            ) {
                Notifications.post(this@GokeApp, JXFW_NOTIFY_ID, Notifications.CHANNEL_REMINDER, title, body)
            }

            override fun postJxfwNoticeNotification(newNotices: List<JxfwNotice>) {
                Notifications.postJxfwNotices(this@GokeApp, newNotices)
            }

            override fun updateWeeklyJxfwAlarm(enabled: Boolean) {
                JxfwWeeklySyncWorker.cancelLegacyAlarm(this@GokeApp)
                JxfwWeeklySyncWorker.follow(this@GokeApp, enabled)
            }

            override fun followJxfwGradeCheckWorker(enabled: Boolean) {
                JxfwGradeCheckWorker.follow(this@GokeApp, enabled)
            }

            override fun followHotWaterArrearsWorker(enabled: Boolean) {
                HotWaterArrearsWorker.follow(this@GokeApp, enabled)
            }

            override fun hotWaterTaskCopy(arrearsYuan: Double): HotWaterTaskCopy =
                HotWaterTaskCopy(
                    title = getString(R.string.hw_arrears_task_title, arrearsYuan),
                    note = getString(R.string.hw_arrears_task_note, arrearsYuan),
                    opDesc = getString(R.string.hw_arrears_task_op_desc),
                )

            override fun onHotWaterWidgetRefresh() {
                HotWaterWidgetProvider.refreshAll(this@GokeApp)
            }

            override fun onHotWaterShowerCompleted(record: HotWaterShowerRecord) {
                Notifications.postHotWaterSummary(this@GokeApp, record)
            }
        }

    /**
     * 校园适配器错误入口：命中「预期内、用户可自行处理」的情形（如学工系统里没有勤工俭学项目）时
     * 只给出面向用户的简短提示，其余异常才交给 [Telemetry] 记录并经降噪过滤后上报。
     */
    internal fun recordCampusError(
        tag: String,
        throwable: Throwable,
    ) {
        val notice = campusExpectedNotice(tag, throwable)
        if (notice != null) {
            workStudyNotice.value = notice
            return
        }
        val networkReason = TelemetryFilters.transientNetworkReason(throwable)
        if (networkReason != null) {
            Telemetry.exceptionStep(tag, "network unavailable ($networkReason)")
            return
        }
        if (TelemetryFilters.isExpectedNetworkFailure(throwable)) {
            val detail =
                listOfNotNull(
                    throwable.javaClass.simpleName.takeIf { it.isNotBlank() },
                    throwable.message?.takeIf { it.isNotBlank() },
                ).joinToString(": ")
            Telemetry.exceptionStep(tag, "campus network failure: $detail")
            return
        }
        Telemetry.captureException(tag, throwable)
    }

    /** 判定适配器错误是否属于预期内情形；命中返回面向用户的提示文案，否则返回 null。 */
    internal fun campusExpectedNotice(
        tag: String,
        throwable: Throwable,
    ): String? {
        if (!tag.startsWith(WORK_STUDY_TAG_PREFIX)) return null
        val text = generateSequence(throwable) { it.cause }.mapNotNull { it.message }.joinToString(" ")
        return if (NO_WORK_STUDY_PROJECT_MARKERS.any { it in text }) getString(R.string.work_study_no_project_notice) else null
    }

    internal fun setJxfwForTest(adapter: JxfwAdapter?) = jxfwLazy.override(adapter)

    internal fun setTzcsForTest(adapter: TzcsAdapter?) = tzcsLazy.override(adapter)

    internal fun setWebDavSyncForTest(manager: WebDavSyncManager?) = webDavSyncLazy.override(manager)

    internal fun setCalendarSyncForTest(manager: SystemCalendarSync?) = calendarSyncLazy.override(manager)

    internal fun setCalendarSubscriptionsForTest(manager: CalendarSubscriptionManager?) = calendarSubscriptionsLazy.override(manager)

    internal fun setHotWaterForTest(adapter: HotWaterAdapter?) = hotWaterLazy.override(adapter)

    internal fun setWorkStudyForTest(adapter: WorkStudyAdapter?) = workStudyLazy.override(adapter)

    internal fun setErkeForTest(adapter: ErkeAdapter?) = erkeLazy.override(adapter)

    internal fun setRepairForTest(adapter: RepairAdapter?) = repairLazy.override(adapter)

    internal fun isManagerInitializedForTest(name: String): Boolean =
        when (name) {
            "portalChecker" -> portalCheckerLazy.isInitialized()
            "parcelRules" -> parcelRulesLazy.isInitialized()
            "secrets" -> secretsLazy.isInitialized()
            "reminders" -> remindersLazy.isInitialized()
            "advanced" -> advancedLazy.isInitialized()
            "mcp" -> mcpLazy.isInitialized()
            "lanWeb" -> lanWebLazy.isInitialized()
            "focusTimer" -> focusTimerLazy.isInitialized()
            "focusAmbientAudio" -> focusAmbientAudioLazy.isInitialized()
            "calendarSync" -> calendarSyncLazy.isInitialized
            "calendarSubscriptions" -> calendarSubscriptionsLazy.isInitialized
            "webDavSync" -> webDavSyncLazy.isInitialized
            "jxfw" -> jxfwLazy.isInitialized
            "tzcs" -> tzcsLazy.isInitialized
            "hotWater" -> hotWaterLazy.isInitialized
            "hotWaterBillsCache" -> hotWaterBillsCacheLazy.isInitialized()
            "workStudy" -> workStudyLazy.isInitialized
            "erke" -> erkeLazy.isInitialized
            "repair" -> repairLazy.isInitialized
            "workStudySync" -> workStudySyncLazy.isInitialized()
            "timetableShare" -> timetableShareLazy.isInitialized()
            "updateChecker" -> updateCheckerLazy.isInitialized()
            "feedback" -> feedbackLazy.isInitialized()
            else -> error("Unknown manager: $name")
        }

    companion object {
        private const val PRIVATE_ADAPTER_FACTORY = "app.goke.adapters.PrivateCampusAdapterFactory"
        private const val WORK_STUDY_TAG_PREFIX = "WorkStudy"
        private val NO_WORK_STUDY_PROJECT_MARKERS =
            listOf(
                "未在学工系统中找到勤工助学岗位",
                "未找到勤工助学岗位",
                "未找到勤工俭学项目",
            )
        private const val JXFW_NOTIFY_ID = 7422
        internal const val KEY_CHANNELS_VERSION_CODE = "channels_version_code"
        internal const val KEY_SHORTCUTS_VERSION_CODE = "shortcuts_version_code"

        internal data class ImmediateSyncState(
            val widgetBaseSnap: Snapshot?,
            val snap: Snapshot,
            val settings: Settings,
            val subscribedEvents: List<SubscribedEvent>?,
            val remindersSynced: Boolean,
            val widgetsSynced: Boolean,
        )

        internal data class DebouncedSyncDecision(
            val runReminders: Boolean,
            val runSideEffects: Boolean,
            val runWidgets: Boolean,
            val widgetPrevSnap: Snapshot?,
            val widgetPrevSettings: Settings?,
            val widgetPrevGrades: List<JxfwGrade>?,
        ) {
            val hasWork: Boolean get() = runReminders || runSideEffects || runWidgets
        }

        internal fun evaluateDebouncedSync(
            isInitial: Boolean,
            runForegroundSweep: Boolean,
            prevSnap: Snapshot?,
            currSnap: Snapshot,
            prevSettings: Settings?,
            currSettings: Settings,
            prevGrades: List<JxfwGrade>?,
            currGrades: List<JxfwGrade>,
            prevSubscribedEvents: List<SubscribedEvent>?,
            currSubscribedEvents: List<SubscribedEvent>,
            immediateSync: ImmediateSyncState?,
        ): DebouncedSyncDecision {
            val snapshotOrSettingsChanged =
                isInitial || runForegroundSweep || prevSnap != currSnap || prevSettings != currSettings
            val subscribedEventsChanged = prevSubscribedEvents != currSubscribedEvents
            val gradesChanged = prevGrades != currGrades
            if (!snapshotOrSettingsChanged && !subscribedEventsChanged && !gradesChanged) {
                return DebouncedSyncDecision(
                    runReminders = false,
                    runSideEffects = false,
                    runWidgets = false,
                    widgetPrevSnap = prevSnap,
                    widgetPrevSettings = prevSettings,
                    widgetPrevGrades = prevGrades,
                )
            }

            val remindersAlreadySynced =
                !isInitial &&
                    !runForegroundSweep &&
                    immediateSync != null &&
                    immediateSync.remindersSynced &&
                    immediateSync.snap == currSnap &&
                    immediateSync.settings == currSettings &&
                    immediateSync.subscribedEvents == currSubscribedEvents
            val runReminders = (snapshotOrSettingsChanged || subscribedEventsChanged) && !remindersAlreadySynced

            val widgetChainMatches =
                !isInitial &&
                    !runForegroundSweep &&
                    immediateSync != null &&
                    immediateSync.widgetsSynced &&
                    immediateSync.widgetBaseSnap == prevSnap &&
                    immediateSync.settings == prevSettings
            val widgetsAlreadySynced =
                widgetChainMatches &&
                    immediateSync.snap == currSnap &&
                    immediateSync.settings == currSettings &&
                    !gradesChanged

            val widgetPrevSnap =
                when {
                    runForegroundSweep -> null
                    widgetChainMatches -> immediateSync.snap
                    else -> prevSnap
                }
            val widgetPrevSettings = if (runForegroundSweep) null else prevSettings
            val widgetPrevGrades = if (runForegroundSweep) null else prevGrades

            return DebouncedSyncDecision(
                runReminders = runReminders,
                runSideEffects = snapshotOrSettingsChanged,
                runWidgets = !widgetsAlreadySynced,
                widgetPrevSnap = widgetPrevSnap,
                widgetPrevSettings = widgetPrevSettings,
                widgetPrevGrades = widgetPrevGrades,
            )
        }
    }
}

val Context.gokeApp: GokeApp get() = applicationContext as GokeApp
