package app.goke.focus

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.TileService
import androidx.core.app.AlarmManagerCompat
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.focus.FocusPhase
import app.goke.core.focus.FocusTimerState
import app.goke.core.model.FocusMode
import app.goke.core.model.FocusSession
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import app.goke.data.Repository
import app.goke.links.FocusTileService
import app.goke.notify.Notifications
import app.goke.widget.FocusWidgetProvider
import app.goke.widget.WidgetKit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Schedules and cancels the single Doze-safe Pomodoro completion alarm. */
interface FocusAlarmScheduler {
    fun schedule(triggerAtMs: Long)

    fun cancel()
}

/**
 * Default [FocusAlarmScheduler] backed by [AlarmManager].
 * Uses [AlarmManager.setExactAndAllowWhileIdle] when exact alarms are permitted,
 * falling back to [AlarmManager.setAndAllowWhileIdle] otherwise.
 */
class AlarmManagerFocusAlarmScheduler(
    private val context: Context,
) : FocusAlarmScheduler {
    override fun schedule(triggerAtMs: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pendingIntent(create = true) ?: return
        val canExact = AlarmManagerCompat.canScheduleExactAlarms(am)
        runCatching {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        }.onFailure {
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        }
    }

    override fun cancel() {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pendingIntent(create = false) ?: return
        runCatching {
            am.cancel(pi)
            pi.cancel()
        }
    }

    private fun pendingIntent(create: Boolean): PendingIntent? {
        val flags =
            PendingIntent.FLAG_IMMUTABLE or
                if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
        val intent =
            Intent(context, FocusTimerFinishReceiver::class.java)
                .setAction(FocusTimerFinishReceiver.ACTION_FOCUS_FINISHED)
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }

    companion object {
        internal const val REQUEST_CODE = 9201
    }
}

data class CompletedFocusBanner(
    val taskId: String,
    val taskTitle: String,
    val focusedMinutes: Int,
    val breakMinutes: Int,
    val fromBreak: Boolean = false,
    val workMinutes: Int = FocusTimerState.DEFAULT_WORK_MINUTES,
    val longBreakMinutes: Int = FocusTimerState.DEFAULT_LONG_BREAK_MINUTES,
    val longBreakInterval: Int = FocusTimerState.DEFAULT_LONG_BREAK_INTERVAL,
    val completedPomodorosInCycle: Int = 0,
    val nextPhase: FocusPhase = if (fromBreak) FocusPhase.WORK else FocusPhase.BREAK,
    val autoStartBreak: Boolean = false,
    val autoStartNextWork: Boolean = false,
    val fromLongBreak: Boolean = false,
) {
    val nextBreakMinutes: Int
        get() = if (nextPhase == FocusPhase.LONG_BREAK) longBreakMinutes else breakMinutes
}

data class FocusTimerUiState(
    val active: FocusTimerState? = null,
    val taskTitle: String = "",
    val courseName: String? = null,
    val completedBanner: CompletedFocusBanner? = null,
)

/**
 * Tick cadence requested by a visible focus timer UI consumer.
 */
enum class FocusTickCadence {
    SECOND,
    MINUTE,
}

/**
 * Device-wide single active focus timer manager.
 * Computes elapsed/remaining time strictly from wall-clock timestamps,
 * gates its UI ticker on foreground visibility and active UI consumers, and coordinates the
 * foreground notification service and Doze-safe Pomodoro completion alarm.
 */
class FocusTimerManager(
    private val context: Context,
    private val repo: Repository,
    private val scope: CoroutineScope,
    private val uiActive: StateFlow<Boolean> = MutableStateFlow(true),
    private val alarmScheduler: FocusAlarmScheduler = AlarmManagerFocusAlarmScheduler(context),
    private val store: FocusTimerStore = FocusTimerStore(context),
    private val clock: () -> Long = System::currentTimeMillis,
    private val ids: IdGenerator = Ids,
    private val tickIntervalMs: Long = DEFAULT_TICK_INTERVAL_MS,
    private val ambientAudio: FocusAmbientAudio = NoOpFocusAmbientAudio,
    private val minuteTickIntervalMs: Long = DEFAULT_MINUTE_TICK_INTERVAL_MS,
) {
    private val _state = MutableStateFlow(FocusTimerUiState())
    val state: StateFlow<FocusTimerUiState> = _state.asStateFlow()

    private val _nowMs = MutableStateFlow(clock())
    val nowMs: StateFlow<Long> = _nowMs.asStateFlow()

    private val completionLock = Any()
    private var completingTimer: FocusTimerState? = null
    private val consumerLock = Any()
    private val uiConsumers = LinkedHashMap<Any, FocusTickCadence>()
    private var tickJob: Job? = null
    private var tickCadence: FocusTickCadence? = null
    private val widgetRefreshLock = Any()
    private var widgetRefreshDirty = false
    private var widgetRefreshJob: Job? = null

    internal val isTickerActive: Boolean
        get() = tickJob?.isActive == true

    internal val activeTickCadence: FocusTickCadence?
        get() = synchronized(consumerLock) { activeCadenceLocked() }

    private fun activeCadenceLocked(): FocusTickCadence? {
        if (uiConsumers.isEmpty()) return null
        return if (uiConsumers.values.any { it == FocusTickCadence.SECOND }) {
            FocusTickCadence.SECOND
        } else {
            FocusTickCadence.MINUTE
        }
    }

    /**
     * Registers a visible focus timer UI consumer with its desired [cadence].
     * Immediately refreshes [nowMs] so newly visible UI never renders stale timestamps,
     * and returns an idempotent unregister callback.
     */
    fun registerUiConsumer(cadence: FocusTickCadence): () -> Unit {
        val token = Any()
        val effectiveCadence =
            synchronized(consumerLock) {
                uiConsumers[token] = cadence
                activeCadenceLocked()
            }
        refreshNow()
        if (effectiveCadence != null && uiActive.value) {
            val active = _state.value.active
            if (active != null && active.isRunning && !active.isFinished(clock())) {
                if (!isTickerActive || tickCadence != effectiveCadence) {
                    ensureTicker()
                }
            }
        }
        return unregister@{
            val nextCadence =
                synchronized(consumerLock) {
                    if (uiConsumers.remove(token) == null) return@unregister
                    activeCadenceLocked()
                }
            if (nextCadence == null) {
                stopTicker()
            } else if (isTickerActive && tickCadence != nextCadence) {
                ensureTicker()
            }
        }
    }

    init {
        scope.launch {
            uiActive.collect { active ->
                if (active) {
                    refreshNow()
                    val uiState = _state.value
                    val timer = uiState.active
                    if (timer != null) {
                        if (timer.isRunning && !timer.isFinished(clock())) {
                            ensureTicker()
                        }
                        syncServiceOrRegularNotification(uiState, allowStartForegroundService = true)
                    }
                } else {
                    stopTicker()
                }
            }
        }
        scope.launch {
            ambientAudio.playbackState
                .map { it == FocusAmbientPlaybackState.PLAYING }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    val timer = _state.value.active
                    if (timer != null && timer.isRunning && !timer.isFinished(clock())) {
                        FocusTimerService.startOrUpdate(context)
                    }
                }
        }
    }

    fun start(
        taskId: String,
        taskTitle: String,
        courseId: String?,
        courseName: String?,
        mode: FocusMode,
        workMinutes: Int = FocusTimerState.DEFAULT_WORK_MINUTES,
        breakMinutes: Int = FocusTimerState.DEFAULT_BREAK_MINUTES,
        phase: FocusPhase = FocusPhase.WORK,
        longBreakMinutes: Int = FocusTimerState.DEFAULT_LONG_BREAK_MINUTES,
        longBreakInterval: Int = FocusTimerState.DEFAULT_LONG_BREAK_INTERVAL,
        completedPomodorosInCycle: Int = 0,
        autoStartBreak: Boolean = false,
        autoStartNextWork: Boolean = false,
    ) {
        val now = clock()
        val timer =
            FocusTimerState(
                taskId = taskId,
                courseId = courseId,
                mode = mode,
                phase = phase,
                workMinutes = workMinutes.coerceIn(FocusTimerState.MIN_WORK_MINUTES, FocusTimerState.MAX_WORK_MINUTES),
                breakMinutes = breakMinutes.coerceIn(FocusTimerState.MIN_BREAK_MINUTES, FocusTimerState.MAX_BREAK_MINUTES),
                startedAtMs = now,
                longBreakMinutes = longBreakMinutes.coerceIn(FocusTimerState.MIN_BREAK_MINUTES, FocusTimerState.MAX_BREAK_MINUTES),
                longBreakInterval =
                    longBreakInterval.coerceIn(
                        FocusTimerState.MIN_LONG_BREAK_INTERVAL,
                        FocusTimerState.MAX_LONG_BREAK_INTERVAL,
                    ),
                completedPomodorosInCycle = completedPomodorosInCycle.coerceAtLeast(0),
                autoStartBreak = autoStartBreak,
                autoStartNextWork = autoStartNextWork,
            )
        _nowMs.value = now
        _state.value =
            FocusTimerUiState(
                active = timer,
                taskTitle = taskTitle,
                courseName = courseName,
                completedBanner = null,
            )
        store.save(timer, taskTitle, courseName)
        syncCompletionAlarm(timer)
        if (uiActive.value) {
            ensureTicker()
        } else {
            stopTicker()
        }
        syncAmbientAudio(timer)
        FocusTimerService.startOrUpdate(context)
        refreshFocusWidgets()
    }

    fun togglePauseResume() {
        val cur = _state.value
        val active = cur.active ?: return
        val now = clock()
        val next = if (active.isRunning) active.pause(now) else active.resume(now)
        val nextUi = cur.copy(active = next)
        _nowMs.value = now
        _state.value = nextUi
        store.save(next, cur.taskTitle, cur.courseName)
        syncCompletionAlarm(next)
        if (next.isRunning && uiActive.value) {
            ensureTicker()
        } else {
            stopTicker()
        }
        syncAmbientAudio(next)
        syncServiceOrRegularNotification(nextUi, allowStartForegroundService = true)
        refreshFocusWidgets()
    }

    fun startBreakFromBanner() {
        val banner = _state.value.completedBanner ?: return
        if (banner.fromBreak) return
        val snap = repo.snapshot.value.live()
        val task = snap.tasks.firstOrNull { it.id == banner.taskId }
        val course = task?.courseId?.let { cid -> snap.courses.firstOrNull { it.id == cid } }
        start(
            taskId = banner.taskId,
            taskTitle = task?.title ?: banner.taskTitle,
            courseId = task?.courseId,
            courseName = course?.name,
            mode = FocusMode.POMODORO,
            workMinutes = banner.workMinutes,
            breakMinutes = banner.breakMinutes,
            phase = if (banner.nextPhase.isBreak) banner.nextPhase else FocusPhase.BREAK,
            longBreakMinutes = banner.longBreakMinutes,
            longBreakInterval = banner.longBreakInterval,
            completedPomodorosInCycle = banner.completedPomodorosInCycle,
            autoStartBreak = banner.autoStartBreak,
            autoStartNextWork = banner.autoStartNextWork,
        )
    }

    fun startNextWorkFromBanner() {
        val banner = _state.value.completedBanner ?: return
        if (!banner.fromBreak) return
        val snap = repo.snapshot.value.live()
        val task = snap.tasks.firstOrNull { it.id == banner.taskId }
        val course = task?.courseId?.let { cid -> snap.courses.firstOrNull { it.id == cid } }
        start(
            taskId = banner.taskId,
            taskTitle = task?.title ?: banner.taskTitle,
            courseId = task?.courseId,
            courseName = course?.name,
            mode = FocusMode.POMODORO,
            workMinutes = banner.workMinutes,
            breakMinutes = banner.breakMinutes,
            phase = FocusPhase.WORK,
            longBreakMinutes = banner.longBreakMinutes,
            longBreakInterval = banner.longBreakInterval,
            completedPomodorosInCycle = banner.completedPomodorosInCycle,
            autoStartBreak = banner.autoStartBreak,
            autoStartNextWork = banner.autoStartNextWork,
        )
    }

    fun dismissBanner() {
        _state.value = _state.value.copy(completedBanner = null)
    }

    /**
     * Skips an active Pomodoro short or long break and transitions directly into the next
     * [FocusPhase.WORK] session via [FocusTimerState.nextPhaseState] without persisting a
     * [FocusSession] or posting completion/discard alerts.
     */
    fun skipBreak(): Boolean {
        val nextState =
            synchronized(completionLock) {
                val cur = _state.value
                val active = cur.active
                if (active == null || !active.phase.isBreak || completingTimer == active) {
                    return false
                }
                val now = clock()
                val next = active.nextPhaseState(now)
                applyActiveTransitionLocked(
                    nextState = next,
                    taskTitle = cur.taskTitle,
                    courseName = cur.courseName,
                    nowMs = now,
                )
                next
            }
        syncAmbientAudio(nextState)
        FocusTimerService.startOrUpdate(context)
        refreshFocusWidgets()
        return true
    }

    /**
     * Stops the current timer and persists a [FocusSession] if it was a WORK session
     * lasting at least 1 minute. Sessions < 1 minute are discarded so they do not pollute stats.
     * Returns the saved [FocusSession] or null if discarded/break.
     */
    suspend fun stopAndSave(stopService: Boolean = true): FocusSession? {
        val cur = _state.value
        val active = cur.active ?: return null
        val now = clock()
        val currentJob = currentCoroutineContext()[Job]
        val claimed =
            synchronized(completionLock) {
                if (_state.value.active != active || completingTimer == active) {
                    false
                } else {
                    completingTimer = active
                    stopTicker(exceptCurrent = currentJob)
                    alarmScheduler.cancel()
                    true
                }
            }
        if (!claimed) return null
        return try {
            val session = active.toFocusSession(nowMs = now, ids = ids, includeCancelled = false)
            if (session != null) {
                persistSession(session, cur.taskTitle, now)
            }
            var cleared = false
            synchronized(completionLock) {
                if (_state.value.active == active) {
                    clearActive(banner = null, nowMs = now, stopService = stopService)
                    cleared = true
                }
            }
            if (cleared) {
                refreshFocusWidgets()
            }
            session
        } finally {
            synchronized(completionLock) {
                if (completingTimer == active) {
                    completingTimer = null
                }
            }
        }
    }

    fun cancelActive() {
        synchronized(completionLock) {
            clearActive(banner = null, nowMs = clock())
        }
        refreshFocusWidgets()
    }

    internal fun hasPersistedSession(): Boolean = store.hasActive()

    /**
     * Restores an active focus timer persisted in [FocusTimerStore] after process death,
     * app restart, or device reboot. Overdue Pomodoros are finalized immediately without
     * double-saving, while ongoing sessions reschedule their completion alarm and optionally
     * restart [FocusTimerService].
     */
    suspend fun restore(allowStartForegroundService: Boolean = true) {
        restoreInternal(allowStartForegroundService)
    }

    private suspend fun restoreInternal(allowStartForegroundService: Boolean): Boolean {
        val now = clock()
        val hydrated =
            synchronized(completionLock) {
                val existing = _state.value
                if (existing.active != null) {
                    existing
                } else {
                    val persisted = store.load() ?: return false
                    val timer = persisted.toTimerState()
                    val restoredUi =
                        FocusTimerUiState(
                            active = timer,
                            taskTitle = persisted.taskTitle,
                            courseName = persisted.courseName,
                            completedBanner = null,
                        )
                    _nowMs.value = now
                    _state.value = restoredUi
                    restoredUi
                }
            }
        val active = hydrated.active ?: return false
        if (active.isRunning && active.isFinished(now)) {
            handlePomodoroFinished(hydrated, active, now)
            return true
        }
        syncCompletionAlarm(active)
        if (active.isRunning && uiActive.value) {
            ensureTicker()
        } else {
            stopTicker()
        }
        syncAmbientAudio(active)
        syncServiceOrRegularNotification(hydrated, allowStartForegroundService = allowStartForegroundService)
        refreshFocusWidgets()
        return false
    }

    /** Refreshes wall-clock state (e.g. when returning from background/screen lock). */
    fun refreshNow() {
        val cur = _state.value
        val active = cur.active ?: return
        val now = clock()
        if (active.isRunning && active.isFinished(now)) {
            scope.launch { handlePomodoroFinished(cur, active, now) }
        } else {
            _nowMs.value = now
        }
    }

    /**
     * Invoked by [FocusTimerFinishReceiver] when the completion alarm fires.
     * Completes finished Pomodoro sessions, reschedules on early wakeups, and ignores stale alarms.
     */
    suspend fun onFinishAlarm() {
        if (_state.value.active == null) {
            if (restoreInternal(allowStartForegroundService = false)) {
                return
            }
        }
        val cur = _state.value
        val active = cur.active ?: return
        if (!active.isRunning) return
        val now = clock()
        if (active.isFinished(now)) {
            handlePomodoroFinished(cur, active, now)
        } else {
            _nowMs.value = now
            syncCompletionAlarm(active)
        }
    }

    private fun syncCompletionAlarm(timer: FocusTimerState?) {
        val finishAtMs = timer?.expectedFinishAtMs()
        if (finishAtMs != null) {
            alarmScheduler.schedule(finishAtMs)
        } else {
            alarmScheduler.cancel()
        }
    }

    internal fun nextTickDelayMs(
        active: FocusTimerState,
        nowMs: Long,
        cadence: FocusTickCadence,
    ): Long {
        val baseDelay =
            when (cadence) {
                FocusTickCadence.SECOND -> {
                    tickIntervalMs
                }

                FocusTickCadence.MINUTE -> {
                    val interval = minuteTickIntervalMs.coerceAtLeast(1L)
                    when (active.mode) {
                        FocusMode.POMODORO -> {
                            val remaining = active.remainingMs(nowMs)
                            if (remaining <= 0L) {
                                0L
                            } else {
                                val rem = remaining % interval
                                val aligned = if (rem == 0L) interval else rem
                                aligned.coerceAtMost(remaining)
                            }
                        }

                        FocusMode.STOPWATCH -> {
                            val elapsed = active.elapsedMs(nowMs)
                            interval - (elapsed % interval)
                        }
                    }
                }
            }
        val finishAtMs = active.expectedFinishAtMs()
        return if (finishAtMs != null) {
            val remaining = (finishAtMs - nowMs).coerceAtLeast(0L)
            baseDelay.coerceAtMost(remaining).coerceAtLeast(1L)
        } else {
            baseDelay.coerceAtLeast(1L)
        }
    }

    private fun ensureTicker() {
        stopTicker()
        if (!uiActive.value) return
        val cadence = activeTickCadence ?: return
        val active = _state.value.active ?: return
        if (!active.isRunning) return
        tickCadence = cadence
        tickJob =
            scope.launch {
                while (isActive) {
                    if (!uiActive.value) break
                    val beforeCur = _state.value
                    val beforeActive = beforeCur.active ?: break
                    if (!beforeActive.isRunning) break
                    val nowBeforeDelay = clock()
                    if (beforeActive.isFinished(nowBeforeDelay)) {
                        handlePomodoroFinished(beforeCur, beforeActive, nowBeforeDelay)
                        break
                    }
                    delay(nextTickDelayMs(beforeActive, nowBeforeDelay, cadence))
                    if (!uiActive.value) break
                    val cur = _state.value
                    val currentActive = cur.active ?: break
                    if (!currentActive.isRunning) break
                    val now = clock()
                    if (currentActive.isFinished(now)) {
                        handlePomodoroFinished(cur, currentActive, now)
                        break
                    } else {
                        _nowMs.value = now
                    }
                }
            }
    }

    private fun stopTicker(exceptCurrent: Job? = null) {
        val job = tickJob
        tickJob = null
        tickCadence = null
        if (job != null && job !== exceptCurrent) {
            job.cancel()
        }
    }

    private suspend fun handlePomodoroFinished(
        cur: FocusTimerUiState,
        active: FocusTimerState,
        now: Long,
    ) {
        val currentJob = currentCoroutineContext()[Job]
        val claimed =
            synchronized(completionLock) {
                if (_state.value.active != active || completingTimer == active) {
                    false
                } else {
                    completingTimer = active
                    stopTicker(exceptCurrent = currentJob)
                    alarmScheduler.cancel()
                    true
                }
            }
        if (!claimed) return
        // Stop ambient audio before posting the completion alert so the chime plays clearly.
        syncAmbientAudio(null)
        try {
            val expectedFinish = active.expectedFinishAtMs()
            val overdueMs = if (expectedFinish != null) (now - expectedFinish).coerceAtLeast(0L) else 0L
            val nextState = active.nextPhaseState(now)
            val isOverduePastGrace =
                overdueMs >= nextState.targetDurationMs || overdueMs > MAX_AUTO_START_OVERDUE_MS

            if (active.phase == FocusPhase.WORK) {
                val session = active.toFocusSession(nowMs = now, ids = ids, includeCancelled = false)
                val focusedMinutes = session?.focusedMinutes ?: active.workMinutes
                val shouldAutoStartBreak = active.autoStartBreak && !isOverduePastGrace
                val banner =
                    CompletedFocusBanner(
                        taskId = active.taskId,
                        taskTitle = cur.taskTitle,
                        focusedMinutes = focusedMinutes,
                        breakMinutes = active.breakMinutes,
                        fromBreak = false,
                        workMinutes = active.workMinutes,
                        longBreakMinutes = active.longBreakMinutes,
                        longBreakInterval = active.normalizedLongBreakInterval,
                        completedPomodorosInCycle = nextState.completedPomodorosInCycle,
                        nextPhase = nextState.phase,
                        autoStartBreak = active.autoStartBreak,
                        autoStartNextWork = active.autoStartNextWork,
                        fromLongBreak = false,
                    )
                if (session != null) {
                    persistSession(session, cur.taskTitle, now)
                }
                var transitioned = false
                synchronized(completionLock) {
                    if (_state.value.active == active) {
                        if (shouldAutoStartBreak) {
                            applyActiveTransitionLocked(
                                nextState = nextState,
                                taskTitle = cur.taskTitle,
                                courseName = cur.courseName,
                                nowMs = now,
                            )
                        } else {
                            clearActive(banner = banner, nowMs = now)
                        }
                        transitioned = true
                    }
                }
                if (transitioned) {
                    if (shouldAutoStartBreak) {
                        syncAmbientAudio(nextState)
                        FocusTimerService.startOrUpdate(context)
                    }
                    refreshFocusWidgets()
                }
                Notifications.postFocusCompletedAlert(
                    ctx = context,
                    taskId = active.taskId,
                    title = context.getString(R.string.focus_completed_title),
                    body = context.getString(R.string.focus_completed_body, cur.taskTitle, focusedMinutes),
                )
            } else {
                val fromLongBreak = active.phase == FocusPhase.LONG_BREAK
                val shouldAutoStartWork = active.autoStartNextWork && !isOverduePastGrace
                val banner =
                    CompletedFocusBanner(
                        taskId = active.taskId,
                        taskTitle = cur.taskTitle,
                        focusedMinutes = 0,
                        breakMinutes = active.breakMinutes,
                        fromBreak = true,
                        workMinutes = active.workMinutes,
                        longBreakMinutes = active.longBreakMinutes,
                        longBreakInterval = active.normalizedLongBreakInterval,
                        completedPomodorosInCycle = nextState.completedPomodorosInCycle,
                        nextPhase = FocusPhase.WORK,
                        autoStartBreak = active.autoStartBreak,
                        autoStartNextWork = active.autoStartNextWork,
                        fromLongBreak = fromLongBreak,
                    )
                var transitioned = false
                synchronized(completionLock) {
                    if (_state.value.active == active) {
                        if (shouldAutoStartWork) {
                            applyActiveTransitionLocked(
                                nextState = nextState,
                                taskTitle = cur.taskTitle,
                                courseName = cur.courseName,
                                nowMs = now,
                            )
                        } else {
                            clearActive(banner = banner, nowMs = now)
                        }
                        transitioned = true
                    }
                }
                if (transitioned) {
                    if (shouldAutoStartWork) {
                        syncAmbientAudio(nextState)
                        FocusTimerService.startOrUpdate(context)
                    }
                    refreshFocusWidgets()
                }
                Notifications.postFocusCompletedAlert(
                    ctx = context,
                    taskId = active.taskId,
                    title =
                        context.getString(
                            if (fromLongBreak) R.string.focus_long_break_completed_title else R.string.focus_break_completed_title,
                        ),
                    body = context.getString(R.string.focus_break_completed_body),
                )
            }
        } finally {
            synchronized(completionLock) {
                if (completingTimer == active) {
                    completingTimer = null
                }
            }
        }
    }

    private suspend fun persistSession(
        session: FocusSession,
        taskTitle: String,
        now: Long,
    ) {
        val desc = context.getString(R.string.focus_completed_body, taskTitle, session.focusedMinutes)
        val cs = Edits.save(repo.snapshot.value, session, desc, now, ids)
        repo.commit(cs, record = false)
    }

    private fun applyActiveTransitionLocked(
        nextState: FocusTimerState,
        taskTitle: String,
        courseName: String?,
        nowMs: Long,
    ) {
        _nowMs.value = nowMs
        _state.value =
            FocusTimerUiState(
                active = nextState,
                taskTitle = taskTitle,
                courseName = courseName,
                completedBanner = null,
            )
        store.save(nextState, taskTitle, courseName)
        syncCompletionAlarm(nextState)
        if (uiActive.value) {
            ensureTicker()
        } else {
            stopTicker()
        }
    }

    private fun clearActive(
        banner: CompletedFocusBanner?,
        nowMs: Long,
        stopService: Boolean = true,
    ) {
        stopTicker()
        alarmScheduler.cancel()
        store.clear()
        syncAmbientAudio(null)
        _nowMs.value = nowMs
        _state.value =
            FocusTimerUiState(
                active = null,
                taskTitle = "",
                courseName = null,
                completedBanner = banner,
            )
        if (stopService) {
            FocusTimerService.stop(context)
        }
        Notifications.cancelFocusTimerNotification(context)
    }

    private fun syncServiceOrRegularNotification(
        uiState: FocusTimerUiState,
        allowStartForegroundService: Boolean,
    ) {
        val active = uiState.active ?: return
        if (active.isRunning) {
            if (allowStartForegroundService) {
                FocusTimerService.startOrUpdate(context)
            }
        } else {
            FocusTimerService.stop(context)
            FocusTimerService.postRegularNotification(context, uiState)
        }
    }

    private fun refreshFocusWidgets() {
        synchronized(widgetRefreshLock) {
            widgetRefreshDirty = true
            if (widgetRefreshJob?.isActive == true) return
            widgetRefreshJob =
                scope.launch(WidgetKit.asyncBroadcastDispatcher) {
                    val self = currentCoroutineContext()[Job]
                    try {
                        while (true) {
                            val shouldRun =
                                synchronized(widgetRefreshLock) {
                                    if (widgetRefreshDirty) {
                                        widgetRefreshDirty = false
                                        true
                                    } else {
                                        if (widgetRefreshJob === self) {
                                            widgetRefreshJob = null
                                        }
                                        false
                                    }
                                }
                            if (!shouldRun) break
                            runCatching { FocusWidgetProvider.refreshAll(context, rescheduleTick = false) }
                            runCatching {
                                TileService.requestListeningState(
                                    context,
                                    ComponentName(context, FocusTileService::class.java),
                                )
                            }
                        }
                    } finally {
                        synchronized(widgetRefreshLock) {
                            if (widgetRefreshJob === self) {
                                widgetRefreshJob = null
                            }
                        }
                    }
                }
        }
    }

    internal suspend fun awaitPendingWidgetRefresh() {
        while (true) {
            val job = synchronized(widgetRefreshLock) { widgetRefreshJob } ?: return
            job.join()
        }
    }

    private fun syncAmbientAudio(active: FocusTimerState?) {
        runCatching { ambientAudio.syncTimerState(active) }
    }

    companion object {
        private const val DEFAULT_TICK_INTERVAL_MS = 1_000L
        private const val DEFAULT_MINUTE_TICK_INTERVAL_MS = 60_000L
        internal const val MAX_AUTO_START_OVERDUE_MS = 5 * 60_000L
    }
}
