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
import app.goke.notify.ReminderScheduler
import app.goke.share.TimetableShareManager
import app.goke.share.TimetableShareStore
import app.goke.sync.PeriodicSync
import app.goke.sync.WebDavSyncManager
import app.goke.sync.WebDavSyncStore
import app.goke.ui.campus.clearRepairBitmapCache
import app.goke.ui.components.clearWallpaperCache
import app.goke.ui.screens.jxfwTermLabel
import app.goke.widget.HotWaterWidgetProvider
import app.goke.widget.WidgetKit
import app.goke.workstudy.WorkStudySyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/** 应用级容器：数据仓库、设置、密钥、提醒调度、本地 MCP 与高级修改预览控制器。open 仅为测试子类（SmokeTestApp）服务。 */
open class GokeApp : Application() {
    val portalChecker = PortalReachabilityChecker()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + Telemetry.coroutineExceptionHandler)
    lateinit var repo: Repository
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var parcelRules: ParcelRuleStore
        private set
    lateinit var secrets: SecretStore
        private set
    lateinit var reminders: ReminderScheduler
        private set
    lateinit var advanced: AdvancedController
        private set
    lateinit var mcp: LocalMcpManager
        private set
    lateinit var lanWeb: LanWebManager
        private set
    lateinit var focusTimer: FocusTimerManager
        private set
    lateinit var focusAmbientAudio: FocusAmbientAudioController
        private set
    lateinit var calendarSync: SystemCalendarSync
        private set
    lateinit var calendarSubscriptions: CalendarSubscriptionManager
    lateinit var webDavSync: WebDavSyncManager
        private set
    lateinit var jxfw: JxfwAdapter
        private set
    lateinit var tzcs: TzcsAdapter
        private set
    lateinit var hotWater: HotWaterAdapter
        private set
    lateinit var hotWaterBillsCache: HotWaterBillCacheStore
        private set
    lateinit var workStudy: WorkStudyAdapter
        private set
    lateinit var erke: ErkeAdapter
        private set
    lateinit var repair: RepairAdapter
        private set
    lateinit var workStudySync: WorkStudySyncManager
        private set
    lateinit var timetableShare: TimetableShareManager
        private set
    lateinit var updateChecker: UpdateChecker
        private set
    lateinit var feedback: app.goke.ui.FeedbackEngine
        private set

    /** 外部入口（通知 / 小组件 / 快捷方式 / 分享）待处理的动作，由根组合消费后清空。 */
    val links = MutableStateFlow<DeepLink?>(null)

    /** 勤工俭学的预期内提示（如未找到勤工俭学项目）：只提示用户，不进错误报告弹窗。 */
    val workStudyNotice = MutableStateFlow<String?>(null)

    /** 有 Activity 在前台时为 true。小组件 tick / 开机 / 通知监听拉起的进程为 false：
     *  这些进程只需要读库刷新小组件与提醒，不需要网络同步和教务抓取。 */
    val uiActive = MutableStateFlow(false)

    private val foregroundInitialized = AtomicBoolean(false)

    @OptIn(FlowPreview::class)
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
        Telemetry.init(this, settings.value)
        feedback = app.goke.ui.FeedbackEngine(this) { settings.value }
        // 首屏仅依赖 repo 与 settings：立即在 IO 启动读库，与其余控制器构造并行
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
                JxfwSync.migrateExamTasksToCourses(repo.snapshot.value, System.currentTimeMillis())?.let { repo.commit(it) }
            }
        parcelRules = ParcelRuleStore(this)
        secrets = SecretStore(this)
        reminders = ReminderScheduler(this)
        advanced = AdvancedController(this)
        calendarSync = SystemCalendarSync(this, repo, settings, CalendarSyncStore(this), scope)
        calendarSubscriptions = CalendarSubscriptionManager(this, CalendarSubscriptionStore(this), scope)
        webDavSync = WebDavSyncManager(this, repo, WebDavSyncStore(this), secrets, scope)

        val campusHost = createCampusHost()
        val adapterFactory = loadCampusAdapterFactory()
        jxfw = adapterFactory.createJxfw(this, campusHost)
        tzcs = adapterFactory.createTzcs(this, campusHost)
        hotWater = adapterFactory.createHotWater(this, campusHost)
        hotWaterBillsCache = HotWaterBillCacheStore(this)
        workStudy = adapterFactory.createWorkStudy(this, campusHost)
        erke = adapterFactory.createErke(this, campusHost)
        repair = adapterFactory.createRepair(this, campusHost)
        mcp =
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
        lanWeb =
            LanWebManager(
                context = this,
                repo = repo,
                mcp = mcp,
                settingsProvider = { settings.value },
                shiftCourseTitle = { getString(R.string.shift_course_name) },
                subscribedEventsProvider = { calendarSubscriptions.enabledOverlayEvents() },
            )
        focusAmbientAudio =
            FocusAmbientAudioController(
                context = this,
                scope = scope,
                initialConfig = settings.value.focusAmbientConfig,
            )
        focusTimer =
            FocusTimerManager(
                context = this,
                repo = repo,
                scope = scope,
                uiActive = uiActive,
                ambientAudio = focusAmbientAudio,
            )
        scope.launch {
            settings.flow
                .map { it.focusAmbientConfig }
                .distinctUntilChanged()
                .collect { config ->
                    focusAmbientAudio.updateConfig(config)
                }
        }
        workStudySync =
            WorkStudySyncManager(
                workStudy = workStudy,
                settingsProvider = { settings.value },
                snapshotProvider = { repo.snapshot.value },
                hasCredentials = {
                    !getSharedPreferences("jxfw", Context.MODE_PRIVATE).getString("user", null).isNullOrBlank() &&
                        !secrets.jxfwPassword().isNullOrBlank()
                },
                courseTitle = { getString(R.string.shift_course_name) },
                scope = scope,
            )

        timetableShare =
            TimetableShareManager(
                repo = repo,
                store = TimetableShareStore(this, secrets),
                jxfw = jxfw,
                defaultServerUrlProvider = { TimetableShareManager.DEFAULT_SERVER_URL },
            )

        updateChecker = UpdateChecker(settings)
        scope.launch {
            loadJob.join()
            focusTimer.restore(
                allowStartForegroundService = uiActive.value || Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM,
            )
            workStudySync.seedBaseline(repo.snapshot.value)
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
            // 回到前台才做系统日历监听与教务抓取；后台拉起的进程（小组件 tick / 开机）不碰网络
            launch {
                uiActive.collect { active ->
                    calendarSync.updateObserving(active)
                    if (active) {
                        calendarSync.requestSync(delayMs = 1200, respectResumeCooldown = true)
                        launch { calendarSubscriptions.refreshAll(dueOnly = true) }
                        webDavSync.requestDebouncedSync(delayMs = 1500, respectResumeCooldown = true)
                        launch { jxfw.catchUp() }
                        if (settings.value.smsCaptureEnabled) {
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
                    }
                }
            }
            // 本地数据有变化后，稍后触发系统日历对账、WebDAV 防抖同步与勤工俭学本地 → 云端双向同步钩子
            launch {
                var isInitial = true
                repo.snapshot.collect { snap ->
                    workStudySync.onLocalSnapshotChanged(snap)
                    if (!isInitial || uiActive.value) {
                        calendarSync.onLocalSnapshotChanged(snap)
                    }
                    if (!isInitial && uiActive.value) {
                        webDavSync.onLocalSnapshotChanged()
                    }
                    isInitial = false
                }
            }
            launch {
                settings.flow
                    .map { it.quickAddNotif }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        if (enabled) Notifications.postQuickAdd(this@GokeApp) else Notifications.cancelQuickAdd(this@GokeApp)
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
                jxfw.gradesState
                    .map { it.grades }
                    .distinctUntilChanged()
            val subscribedOverlayEvents =
                calendarSubscriptions.state
                    .map { it.enabledOverlayEvents }
                    .distinctUntilChanged()
            var prevSnap: Snapshot? = null
            var prevSettings: Settings? = null
            var prevGrades: List<JxfwGrade>? = null
            var prevSubscribedEvents: List<SubscribedEvent>? = null
            combine(
                combine(repo.snapshot, relevantSettings) { s, (_, st) -> s to st },
                combine(relevantGrades, subscribedOverlayEvents) { grades, events -> grades to events },
            ) { (s, st), (grades, subscribedEvents) ->
                (s to st) to (grades to subscribedEvents)
            }.debounce(800)
                .collect { (snapSettings, gradesEvents) ->
                    val (snap, st) = snapSettings
                    val (grades, subscribedEvents) = gradesEvents
                    val snapshotOrSettingsChanged = prevSnap == null || prevSnap != snap || prevSettings != st
                    if (snapshotOrSettingsChanged || prevSubscribedEvents != subscribedEvents) {
                        reminders.reschedule(snap, st, subscribedEvents = subscribedEvents)
                    }
                    if (snapshotOrSettingsChanged) {
                        LiveClassNotifier.refresh(this@GokeApp, snap, st.liveClassEnabled)
                        launch(Dispatchers.IO) { AutoBackup.maybeRun(this@GokeApp, snap, st) }
                    }
                    val previousSnap = prevSnap
                    val previousSettings = prevSettings
                    val previousGrades = prevGrades
                    prevSnap = snap
                    prevSettings = st
                    prevGrades = grades
                    prevSubscribedEvents = subscribedEvents
                    withContext(Dispatchers.Default) {
                        val refreshPlan =
                            WidgetKit.planRefresh(
                                ctx = this@GokeApp,
                                prevSnap = previousSnap,
                                currSnap = snap,
                                prevSettings = previousSettings,
                                currSettings = st,
                                prevGrades = previousGrades,
                                currGrades = grades,
                            )
                        if (!refreshPlan.isEmpty) {
                            WidgetKit.applyRefreshPlan(this@GokeApp, refreshPlan, snap, st, grades = grades)
                        }
                    }
                }
        }
    }

    /** 首次进入前台时在后台线程执行全量校园适配器水合与一次性/按版本门控的 UI 启动任务。 */
    internal fun ensureForegroundInitialized() {
        if (!foregroundInitialized.compareAndSet(false, true)) return
        parcelRules.preload()
        jxfw.hydrate()
        tzcs.hydrate()
        hotWater.hydrate()
        workStudy.hydrate()
        erke.hydrate()
        // 仅读取本机缓存快照，绝不在后台触发明文 HTTP 会话登录
        repair.hydrate()
        scope.launch { calendarSubscriptions.ensureLoaded() }
        jxfw.ensureAlarm()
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
            hotWater.state
                .map { it.isBound && it.config.arrearsTodoEnabled }
                .distinctUntilChanged()
                .collect { HotWaterArrearsWorker.follow(this@GokeApp, it) }
        }
        PeriodicSync.cancelLegacyCloudSync(this)
        JxfwWeeklySyncWorker.cancelLegacyAlarm(this)
        updateChecker.clearStalePendingUpdate(cacheDir)
        val sp = getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        val versionCode = BuildConfig.VERSION_CODE
        if (sp.getInt(KEY_CHANNELS_VERSION_CODE, -1) != versionCode) {
            Notifications.ensureChannels(this)
            sp.edit { putInt(KEY_CHANNELS_VERSION_CODE, versionCode) }
        }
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
                    override val progressSaving: String get() = getString(R.string.jxfw_progress_saving)
                    override val resultSemesterOver: String get() = getString(R.string.jxfw_result_semester_over)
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
    }
}

val Context.gokeApp: GokeApp get() = applicationContext as GokeApp
