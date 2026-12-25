package app.goke.focus

import android.content.Context
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.focus.FocusPhase
import app.goke.core.focus.FocusTimerState
import app.goke.core.model.FocusMode
import app.goke.core.model.FocusSession
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import app.goke.data.Repository
import app.goke.notify.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class CompletedFocusBanner(
    val taskId: String,
    val taskTitle: String,
    val focusedMinutes: Int,
    val breakMinutes: Int,
    val fromBreak: Boolean = false,
)

data class FocusTimerUiState(
    val active: FocusTimerState? = null,
    val taskTitle: String = "",
    val courseName: String? = null,
    val nowMs: Long = System.currentTimeMillis(),
    val completedBanner: CompletedFocusBanner? = null,
)

/**
 * Device-wide single active focus timer manager.
 * Computes elapsed/remaining time strictly from wall-clock timestamps and
 * coordinates the foreground notification service and completion alerts.
 */
class FocusTimerManager(
    private val context: Context,
    private val repo: Repository,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ids: IdGenerator = Ids,
) {
    private val _state = MutableStateFlow(FocusTimerUiState(nowMs = clock()))
    val state: StateFlow<FocusTimerUiState> = _state.asStateFlow()

    private var tickJob: Job? = null

    val activeTaskId: String?
        get() = _state.value.active?.taskId

    fun hasActiveTimerForOtherTask(taskId: String): Boolean {
        val active = _state.value.active ?: return false
        return active.taskId != taskId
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
            )
        _state.value =
            FocusTimerUiState(
                active = timer,
                taskTitle = taskTitle,
                courseName = courseName,
                nowMs = now,
                completedBanner = null,
            )
        ensureTicker()
        FocusTimerService.startOrUpdate(context)
    }

    fun togglePauseResume() {
        val cur = _state.value
        val active = cur.active ?: return
        val now = clock()
        val next = if (active.isRunning) active.pause(now) else active.resume(now)
        _state.value = cur.copy(active = next, nowMs = now)
        if (next.isRunning) {
            ensureTicker()
        } else {
            tickJob?.cancel()
            tickJob = null
        }
        FocusTimerService.startOrUpdate(context)
    }

    fun startBreakFromBanner() {
        val banner = _state.value.completedBanner ?: return
        val snap = repo.snapshot.value.live()
        val task = snap.tasks.firstOrNull { it.id == banner.taskId }
        val course = task?.courseId?.let { cid -> snap.courses.firstOrNull { it.id == cid } }
        start(
            taskId = banner.taskId,
            taskTitle = task?.title ?: banner.taskTitle,
            courseId = task?.courseId,
            courseName = course?.name,
            mode = FocusMode.POMODORO,
            workMinutes = FocusTimerState.DEFAULT_WORK_MINUTES,
            breakMinutes = banner.breakMinutes,
            phase = FocusPhase.BREAK,
        )
    }

    fun dismissBanner() {
        _state.value = _state.value.copy(completedBanner = null)
    }

    /**
     * Stops the current timer and persists a [FocusSession] if it was a WORK session
     * lasting at least 1 minute. Sessions < 1 minute are discarded so they do not pollute stats.
     * Returns the saved [FocusSession] or null if discarded/break.
     */
    suspend fun stopAndSave(): FocusSession? {
        val cur = _state.value
        val active = cur.active ?: return null
        val now = clock()
        val session = active.toFocusSession(nowMs = now, ids = ids, includeCancelled = false)
        clearActive(banner = null, nowMs = now)
        if (session != null) {
            persistSession(session, cur.taskTitle, now)
        }
        return session
    }

    fun cancelActive() {
        clearActive(banner = null, nowMs = clock())
    }

    /** Refreshes wall-clock state (e.g. when returning from background/screen lock). */
    fun refreshNow() {
        val cur = _state.value
        val active = cur.active ?: return
        val now = clock()
        if (active.isRunning && active.isFinished(now)) {
            scope.launch { handlePomodoroFinished(cur, active, now) }
        } else {
            _state.value = cur.copy(nowMs = now)
        }
    }

    private fun ensureTicker() {
        tickJob?.cancel()
        tickJob =
            scope.launch {
                while (isActive) {
                    delay(1_000L)
                    val cur = _state.value
                    val active = cur.active ?: break
                    if (!active.isRunning) break
                    val now = clock()
                    if (active.isFinished(now)) {
                        handlePomodoroFinished(cur, active, now)
                        break
                    } else {
                        _state.value = cur.copy(nowMs = now)
                    }
                }
            }
    }

    private suspend fun handlePomodoroFinished(
        cur: FocusTimerUiState,
        active: FocusTimerState,
        now: Long,
    ) {
        if (active.phase == FocusPhase.WORK) {
            val session = active.toFocusSession(nowMs = now, ids = ids, includeCancelled = false)
            val banner =
                CompletedFocusBanner(
                    taskId = active.taskId,
                    taskTitle = cur.taskTitle,
                    focusedMinutes = session?.focusedMinutes ?: active.workMinutes,
                    breakMinutes = active.breakMinutes,
                    fromBreak = false,
                )
            clearActive(banner = banner, nowMs = now)
            if (session != null) {
                persistSession(session, cur.taskTitle, now)
            }
            Notifications.postFocusCompletedAlert(
                ctx = context,
                taskId = active.taskId,
                title = context.getString(R.string.focus_completed_title),
                body = context.getString(R.string.focus_completed_body, cur.taskTitle, banner.focusedMinutes),
            )
        } else {
            val banner =
                CompletedFocusBanner(
                    taskId = active.taskId,
                    taskTitle = cur.taskTitle,
                    focusedMinutes = 0,
                    breakMinutes = active.breakMinutes,
                    fromBreak = true,
                )
            clearActive(banner = banner, nowMs = now)
            Notifications.postFocusCompletedAlert(
                ctx = context,
                taskId = active.taskId,
                title = context.getString(R.string.focus_break_completed_title),
                body = context.getString(R.string.focus_break_completed_body),
            )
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

    private fun clearActive(
        banner: CompletedFocusBanner?,
        nowMs: Long,
    ) {
        tickJob?.cancel()
        tickJob = null
        _state.value =
            FocusTimerUiState(
                active = null,
                taskTitle = "",
                courseName = null,
                nowMs = nowMs,
                completedBanner = banner,
            )
        FocusTimerService.stop(context)
    }
}
