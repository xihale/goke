package app.goke.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import app.goke.DeepLinks
import app.goke.R
import app.goke.core.focus.FocusAnalytics
import app.goke.core.focus.FocusPhase
import app.goke.core.focus.FocusTimerState
import app.goke.core.focus.TodayFocusTotals
import app.goke.core.model.FocusMode
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import app.goke.focus.FocusTimerUiState
import app.goke.gokeApp
import kotlinx.coroutines.launch
import java.util.Locale

/** 桌面番茄专注小组件：空闲展示今日专注统计并一键开始，计时中通过原生 Chronometer 实时倒计时/正计时并支持暂停与结束。 */
class FocusWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        val ids = appWidgetIds.copyOf()
        WidgetKit.runAsyncAfterRepoReady(this, context) { appCtx, snap, st ->
            val uiState = appCtx.gokeApp.focusTimer.state.value
            val nowWallMs = System.currentTimeMillis()
            val nowElapsedMs = SystemClock.elapsedRealtime()
            WidgetKit.updateResponsiveWidgets(
                ctx = appCtx,
                manager = manager,
                appWidgetIds = ids,
                prepare = { prepareState(uiState, snap, nowWallMs) },
                build = { _, size, state ->
                    build(
                        ctx = appCtx,
                        snap = snap,
                        st = st,
                        uiState = state.uiState,
                        nowWallMs = nowWallMs,
                        nowElapsedRealtimeMs = nowElapsedMs,
                        size = size,
                        precomputedTodayTotals = state.todayTotals,
                    )
                },
            )
            WidgetKit.syncTickAlarm(appCtx, snap, st)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val optionsCopy = Bundle(newOptions)
        WidgetKit.runAsyncAfterRepoReady(this, context) { appCtx, snap, st ->
            val uiState = appCtx.gokeApp.focusTimer.state.value
            val nowWallMs = System.currentTimeMillis()
            val nowElapsedMs = SystemClock.elapsedRealtime()
            val prepared = prepareState(uiState, snap, nowWallMs)
            val rv =
                WidgetKit.buildResponsive(appCtx, optionsCopy) { size ->
                    build(
                        ctx = appCtx,
                        snap = snap,
                        st = st,
                        uiState = prepared.uiState,
                        nowWallMs = nowWallMs,
                        nowElapsedRealtimeMs = nowElapsedMs,
                        size = size,
                        precomputedTodayTotals = prepared.todayTotals,
                    )
                }
            appWidgetManager.updateAppWidget(appWidgetId, rv)
        }
    }

    override fun onDisabled(context: Context) {
        WidgetKit.onProviderDisabled(context, FocusWidgetProvider::class.java)
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action != ACTION_START && action != ACTION_TOGGLE_PAUSE && action != ACTION_STOP) return

        val app = context.gokeApp
        val appCtx = context.applicationContext ?: context
        val pending = goAsync()
        try {
            app.scope.launch(WidgetKit.asyncBroadcastDispatcher) {
                try {
                    if (!WidgetKit.awaitRepoReady(app)) return@launch
                    val manager = app.focusTimer
                    if (manager.state.value.active == null && manager.hasPersistedSession()) {
                        manager.restore(allowStartForegroundService = false)
                    }
                    var handledByManager = false
                    when (action) {
                        ACTION_START -> {
                            if (manager.state.value.active == null) {
                                manager.start(
                                    taskId = "",
                                    taskTitle = appCtx.getString(R.string.focus_quick_session_title),
                                    courseId = null,
                                    courseName = null,
                                    mode = FocusMode.POMODORO,
                                    workMinutes = FocusTimerState.DEFAULT_WORK_MINUTES,
                                    breakMinutes = FocusTimerState.DEFAULT_BREAK_MINUTES,
                                )
                                handledByManager = true
                            }
                        }

                        ACTION_TOGGLE_PAUSE -> {
                            if (manager.state.value.active != null) {
                                manager.togglePauseResume()
                                handledByManager = true
                            }
                        }

                        ACTION_STOP -> {
                            if (manager.state.value.active != null) {
                                manager.stopAndSave()
                                handledByManager = true
                            }
                        }
                    }
                    if (handledByManager) {
                        manager.awaitPendingWidgetRefresh()
                    } else {
                        refreshAll(appCtx, rescheduleTick = false)
                    }
                } finally {
                    try {
                        pending?.finish()
                    } finally {
                        WidgetKit.onAsyncBroadcastFinishedForTest?.invoke()
                    }
                }
            }
        } catch (t: Throwable) {
            try {
                pending?.finish()
            } finally {
                WidgetKit.onAsyncBroadcastFinishedForTest?.invoke()
            }
            throw t
        }
    }

    companion object {
        const val ACTION_START = "app.goke.widget.FOCUS_START"
        const val ACTION_TOGGLE_PAUSE = "app.goke.widget.FOCUS_TOGGLE_PAUSE"
        const val ACTION_STOP = "app.goke.widget.FOCUS_STOP"

        private const val RC_OPEN_TIMER = 3201
        private const val RC_START = 3202
        private const val RC_TOGGLE_PAUSE = 3203
        private const val RC_STOP = 3204

        private data class PreparedFocusWidgetState(
            val uiState: FocusTimerUiState,
            val todayTotals: TodayFocusTotals?,
        )

        internal var onComputeTodayTotalsForTest: (() -> Unit)? = null
        internal var onRefreshAllForTest: ((rescheduleTick: Boolean) -> Unit)? = null

        private fun computeTodayTotals(
            snap: Snapshot,
            nowWallMs: Long,
        ): TodayFocusTotals {
            onComputeTodayTotalsForTest?.invoke()
            return FocusAnalytics.todayTotals(snap, nowWallMs)
        }

        private fun prepareState(
            uiState: FocusTimerUiState,
            snap: Snapshot,
            nowWallMs: Long,
        ): PreparedFocusWidgetState =
            PreparedFocusWidgetState(
                uiState = uiState,
                todayTotals = if (uiState.active == null) computeTodayTotals(snap, nowWallMs) else null,
            )

        fun refreshAll(
            ctx: Context,
            snap: Snapshot = ctx.gokeApp.repo.snapshot.value,
            st: Settings = ctx.gokeApp.settings.value,
            rescheduleTick: Boolean = true,
        ) {
            onRefreshAllForTest?.invoke(rescheduleTick)
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, FocusWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val uiState = ctx.gokeApp.focusTimer.state.value
            val nowWallMs = System.currentTimeMillis()
            val nowElapsedMs = SystemClock.elapsedRealtime()
            WidgetKit.updateResponsiveWidgets(
                ctx = ctx,
                manager = mgr,
                appWidgetIds = ids,
                prepare = { prepareState(uiState, snap, nowWallMs) },
                build = { _, size, state ->
                    build(
                        ctx = ctx,
                        snap = snap,
                        st = st,
                        uiState = state.uiState,
                        nowWallMs = nowWallMs,
                        nowElapsedRealtimeMs = nowElapsedMs,
                        size = size,
                        precomputedTodayTotals = state.todayTotals,
                    )
                },
            )
            if (rescheduleTick) {
                WidgetKit.syncTickAlarm(ctx, snap, st)
            }
        }

        /**
         * 将壁钟时间戳（`System.currentTimeMillis`）转换为 `Chronometer` 所需的
         * `SystemClock.elapsedRealtime` 基准值，避免锁屏或后台期间产生漂移或轮询耗电。
         */
        internal fun chronometerBaseElapsedRealtime(
            active: FocusTimerState,
            nowWallMs: Long,
            nowElapsedRealtimeMs: Long,
        ): Long? {
            if (!active.isRunning) return null
            return when (active.mode) {
                FocusMode.POMODORO -> {
                    val finishAtMs = active.expectedFinishAtMs() ?: return null
                    val deltaMs = (finishAtMs - nowWallMs).coerceAtLeast(0L)
                    nowElapsedRealtimeMs + deltaMs
                }

                FocusMode.STOPWATCH -> {
                    nowElapsedRealtimeMs - active.elapsedMs(nowWallMs)
                }
            }
        }

        internal fun formatDuration(ms: Long): String {
            val totalSeconds = (ms.coerceAtLeast(0L) + 500L) / 1000L
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }

        internal fun build(
            ctx: Context,
            snap: Snapshot,
            st: Settings = Settings(),
            uiState: FocusTimerUiState = FocusTimerUiState(),
            nowWallMs: Long = System.currentTimeMillis(),
            nowElapsedRealtimeMs: Long = SystemClock.elapsedRealtime(),
            size: WidgetKit.SizeClass = WidgetKit.SizeClass(),
            precomputedTodayTotals: TodayFocusTotals? = null,
        ): RemoteViews {
            val isCompact = size.ultraCompactWidth
            val layoutRes = if (isCompact) R.layout.widget_focus_compact else R.layout.widget_focus
            val rv = RemoteViews(ctx.packageName, layoutRes)

            val (accentColor, _) = WidgetKit.widgetAccentColors(ctx, st)
            val pillFg = ContextCompat.getColor(ctx, R.color.widget_pill_fg)
            val mutedColor = ContextCompat.getColor(ctx, R.color.widget_muted)

            rv.setTextColor(R.id.focus_status, accentColor)
            if (!isCompact) {
                rv.setInt(R.id.focus_icon, "setColorFilter", accentColor)
            }
            rv.setInt(R.id.focus_start_icon, "setColorFilter", pillFg)
            rv.setInt(R.id.focus_action_toggle, "setColorFilter", pillFg)
            rv.setInt(R.id.focus_action_stop, "setColorFilter", mutedColor)

            val active = uiState.active
            if (active == null) {
                val totals = precomputedTodayTotals ?: computeTodayTotals(snap, nowWallMs)
                val statusLabel = ctx.getString(R.string.widget_focus_name)
                val mainText = ctx.getString(R.string.focus_minutes_short, totals.todayMinutes)
                val subText =
                    if (totals.todaySessions > 0) {
                        ctx.getString(R.string.widget_focus_today_summary, totals.todaySessions, totals.todayMinutes)
                    } else {
                        ctx.getString(R.string.widget_focus_today_empty)
                    }
                rv.setTextViewText(R.id.focus_status, statusLabel)
                rv.setChronometer(R.id.focus_chronometer, nowElapsedRealtimeMs, null, false)
                rv.setViewVisibility(R.id.focus_chronometer, View.GONE)
                rv.setViewVisibility(R.id.focus_time_text, View.VISIBLE)
                rv.setTextViewText(R.id.focus_time_text, mainText)
                rv.setTextViewText(R.id.focus_subtitle, subText)
                rv.setViewVisibility(R.id.focus_subtitle, if (isCompact) View.GONE else View.VISIBLE)
                rv.setViewVisibility(R.id.focus_action_start, View.VISIBLE)
                rv.setViewVisibility(R.id.focus_active_controls, View.GONE)
            } else {
                val statusLabel =
                    when {
                        !active.isRunning -> ctx.getString(R.string.focus_pause)
                        active.phase == FocusPhase.BREAK -> ctx.getString(R.string.focus_phase_break)
                        else -> ctx.getString(R.string.focus_phase_work)
                    }
                val subtitle =
                    uiState.taskTitle.ifBlank { ctx.getString(R.string.focus_quick_session_title) }
                rv.setTextViewText(R.id.focus_status, statusLabel)
                rv.setTextViewText(R.id.focus_subtitle, subtitle)
                rv.setViewVisibility(R.id.focus_subtitle, if (isCompact) View.GONE else View.VISIBLE)

                if (active.isRunning) {
                    val base = chronometerBaseElapsedRealtime(active, nowWallMs, nowElapsedRealtimeMs)
                    if (base != null) {
                        rv.setChronometerCountDown(R.id.focus_chronometer, active.mode == FocusMode.POMODORO)
                        rv.setChronometer(R.id.focus_chronometer, base, null, true)
                        rv.setViewVisibility(R.id.focus_chronometer, View.VISIBLE)
                        rv.setViewVisibility(R.id.focus_time_text, View.GONE)
                    } else {
                        val fallbackMs =
                            if (active.mode == FocusMode.POMODORO) active.remainingMs(nowWallMs) else active.elapsedMs(nowWallMs)
                        rv.setChronometer(R.id.focus_chronometer, nowElapsedRealtimeMs, null, false)
                        rv.setViewVisibility(R.id.focus_chronometer, View.GONE)
                        rv.setViewVisibility(R.id.focus_time_text, View.VISIBLE)
                        rv.setTextViewText(R.id.focus_time_text, formatDuration(fallbackMs))
                    }
                } else {
                    val staticMs =
                        if (active.mode == FocusMode.POMODORO) active.remainingMs(nowWallMs) else active.elapsedMs(nowWallMs)
                    rv.setChronometer(R.id.focus_chronometer, nowElapsedRealtimeMs, null, false)
                    rv.setViewVisibility(R.id.focus_chronometer, View.GONE)
                    rv.setViewVisibility(R.id.focus_time_text, View.VISIBLE)
                    rv.setTextViewText(R.id.focus_time_text, formatDuration(staticMs))
                }

                rv.setViewVisibility(R.id.focus_action_start, View.GONE)
                rv.setViewVisibility(R.id.focus_active_controls, View.VISIBLE)
                rv.setImageViewResource(
                    R.id.focus_action_toggle,
                    if (active.isRunning) R.drawable.ic_widget_focus_pause else R.drawable.ic_widget_focus_play,
                )
                rv.setContentDescription(
                    R.id.focus_action_toggle,
                    ctx.getString(if (active.isRunning) R.string.widget_focus_pause else R.string.widget_focus_resume),
                )
            }

            if (!isCompact) {
                val timeSp =
                    when {
                        size.isTallSingleRow || size.isMultiRowCard -> 24f
                        size.compactWidth -> 18f
                        else -> 22f
                    }
                rv.setTextViewTextSize(R.id.focus_chronometer, TypedValue.COMPLEX_UNIT_SP, timeSp)
                rv.setTextViewTextSize(R.id.focus_time_text, TypedValue.COMPLEX_UNIT_SP, timeSp)
                if (size.compactWidth) {
                    rv.setViewVisibility(R.id.focus_start_label, View.GONE)
                } else {
                    rv.setViewVisibility(R.id.focus_start_label, View.VISIBLE)
                }
            }

            val targetTaskId = active?.taskId?.takeIf { it.isNotBlank() }
            rv.setOnClickPendingIntent(
                R.id.widget_root,
                WidgetKit.mainActivityIntent(ctx, RC_OPEN_TIMER, DeepLinks.focusTimerUri(targetTaskId)),
            )
            rv.setOnClickPendingIntent(R.id.focus_action_start, actionPendingIntent(ctx, ACTION_START, RC_START))
            rv.setOnClickPendingIntent(R.id.focus_action_toggle, actionPendingIntent(ctx, ACTION_TOGGLE_PAUSE, RC_TOGGLE_PAUSE))
            rv.setOnClickPendingIntent(R.id.focus_action_stop, actionPendingIntent(ctx, ACTION_STOP, RC_STOP))
            return rv
        }

        private fun actionPendingIntent(
            ctx: Context,
            action: String,
            requestCode: Int,
        ): PendingIntent =
            PendingIntent.getBroadcast(
                ctx,
                requestCode,
                Intent(ctx, FocusWidgetProvider::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
    }
}
