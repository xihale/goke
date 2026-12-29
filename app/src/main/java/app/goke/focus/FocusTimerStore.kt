package app.goke.focus

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.goke.core.focus.FocusPhase
import app.goke.core.focus.FocusTimerState
import app.goke.core.model.FocusMode
import app.goke.core.util.MintJson
import kotlinx.serialization.Serializable

/**
 * Serializable snapshot of an active focus timer session stored in [SharedPreferences]
 * so process kills, app restarts, and device reboots do not lose in-progress focus work.
 */
@Serializable
data class PersistedFocusTimer(
    val taskId: String,
    val courseId: String? = null,
    val mode: FocusMode = FocusMode.POMODORO,
    val phase: FocusPhase = FocusPhase.WORK,
    val workMinutes: Int = FocusTimerState.DEFAULT_WORK_MINUTES,
    val breakMinutes: Int = FocusTimerState.DEFAULT_BREAK_MINUTES,
    val startedAtMs: Long,
    val accumulatedPausedMs: Long = 0L,
    val pausedAtMs: Long? = null,
    val taskTitle: String = "",
    val courseName: String? = null,
    val longBreakMinutes: Int = FocusTimerState.DEFAULT_LONG_BREAK_MINUTES,
    val longBreakInterval: Int = FocusTimerState.DEFAULT_LONG_BREAK_INTERVAL,
    val completedPomodorosInCycle: Int = 0,
    val autoStartBreak: Boolean = false,
    val autoStartNextWork: Boolean = false,
) {
    fun toTimerState(): FocusTimerState =
        FocusTimerState(
            taskId = taskId,
            courseId = courseId,
            mode = mode,
            phase = phase,
            workMinutes = workMinutes.coerceIn(FocusTimerState.MIN_WORK_MINUTES, FocusTimerState.MAX_WORK_MINUTES),
            breakMinutes = breakMinutes.coerceIn(FocusTimerState.MIN_BREAK_MINUTES, FocusTimerState.MAX_BREAK_MINUTES),
            startedAtMs = startedAtMs,
            accumulatedPausedMs = accumulatedPausedMs.coerceAtLeast(0L),
            pausedAtMs = pausedAtMs,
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

    companion object {
        fun from(
            state: FocusTimerState,
            taskTitle: String,
            courseName: String?,
        ): PersistedFocusTimer =
            PersistedFocusTimer(
                taskId = state.taskId,
                courseId = state.courseId,
                mode = state.mode,
                phase = state.phase,
                workMinutes = state.workMinutes,
                breakMinutes = state.breakMinutes,
                startedAtMs = state.startedAtMs,
                accumulatedPausedMs = state.accumulatedPausedMs,
                pausedAtMs = state.pausedAtMs,
                taskTitle = taskTitle,
                courseName = courseName,
                longBreakMinutes = state.longBreakMinutes,
                longBreakInterval = state.longBreakInterval,
                completedPomodorosInCycle = state.completedPomodorosInCycle,
                autoStartBreak = state.autoStartBreak,
                autoStartNextWork = state.autoStartNextWork,
            )
    }
}

/**
 * Persists and clears the single active focus timer session in [SharedPreferences]
 * using [MintJson] (`kotlinx.serialization`).
 */
class FocusTimerStore internal constructor(
    private val sp: SharedPreferences,
) {
    constructor(
        context: Context,
        prefsName: String = DEFAULT_PREFS_NAME,
    ) : this(context.getSharedPreferences(prefsName, Context.MODE_PRIVATE))

    fun load(): PersistedFocusTimer? {
        val raw = sp.getString(KEY_ACTIVE_SESSION, null) ?: return null
        return runCatching {
            MintJson.decodeFromString(PersistedFocusTimer.serializer(), raw)
        }.onFailure {
            clear()
        }.getOrNull()
    }

    fun save(snapshot: PersistedFocusTimer) {
        val encoded = MintJson.encodeToString(PersistedFocusTimer.serializer(), snapshot)
        sp.edit { putString(KEY_ACTIVE_SESSION, encoded) }
    }

    fun save(
        state: FocusTimerState,
        taskTitle: String,
        courseName: String?,
    ) {
        save(PersistedFocusTimer.from(state, taskTitle, courseName))
    }

    fun clear() {
        sp.edit { remove(KEY_ACTIVE_SESSION) }
    }

    fun hasActive(): Boolean = sp.contains(KEY_ACTIVE_SESSION)

    companion object {
        const val DEFAULT_PREFS_NAME = "focus_timer"
        internal const val KEY_ACTIVE_SESSION = "active_session"

        fun hasActive(
            context: Context,
            prefsName: String = DEFAULT_PREFS_NAME,
        ): Boolean = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).contains(KEY_ACTIVE_SESSION)
    }
}
