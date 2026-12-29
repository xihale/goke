package app.goke.widget

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import app.goke.DeepLinks
import app.goke.MainActivity
import app.goke.R
import app.goke.core.model.FocusMode
import app.goke.gokeApp
import app.goke.hotwater.HotWaterPhase
import app.goke.hotwater.HotWaterSchedule
import app.goke.ui.FeedbackEvent
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/** 内部小组件交互广播接收器（`android:exported="false"`）：统一处理热水开关、番茄专注控制与周课表翻周操作。 */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        when (val action = intent.action ?: return) {
            HotWaterWidgetProvider.ACTION_TOGGLE -> {
                handleHotWaterToggle(context)
            }

            FocusWidgetProvider.ACTION_START,
            FocusWidgetProvider.ACTION_TOGGLE_PAUSE,
            FocusWidgetProvider.ACTION_STOP,
            -> {
                handleFocusAction(context, action)
            }

            WeeklyTimetableWidgetProvider.ACTION_PREV_WEEK,
            WeeklyTimetableWidgetProvider.ACTION_NEXT_WEEK,
            WeeklyTimetableWidgetProvider.ACTION_RESET_WEEK,
            -> {
                handleWeeklyAction(context, intent, action)
            }
        }
    }

    private fun handleHotWaterToggle(context: Context) {
        val app = context.gokeApp
        val pending = goAsync()
        app.scope.launch {
            try {
                app.hotWater.ensureHydrated()
                val state = app.hotWater.state.value
                if (
                    !state.isBound ||
                    !hasBlePermission(context) ||
                    (state.phase == HotWaterPhase.ERROR && state.errorCode.requiresAppRecovery())
                ) {
                    val launch =
                        Intent(Intent.ACTION_VIEW, DeepLinks.hotWaterUri(), context, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    context.startActivity(launch)
                    return@launch
                }
                val now = hotWaterNowProvider()
                if (state.phase != HotWaterPhase.VALVE_OPEN && !HotWaterSchedule.statusAt(now).isSupplying) {
                    val overlay =
                        WidgetOverlayActivity
                            .hotWaterOffHoursIntent(context)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    context.startActivity(overlay)
                    return@launch
                }
                if (app.hotWater.toggleValve().ok) {
                    app.feedback.play(FeedbackEvent.SUCCESS)
                }
            } finally {
                pending?.finish()
            }
        }
    }

    private fun handleFocusAction(
        context: Context,
        action: String,
    ) {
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
                        FocusWidgetProvider.ACTION_START -> {
                            if (manager.state.value.active == null) {
                                val st = app.settings.value
                                manager.start(
                                    taskId = "",
                                    taskTitle = appCtx.getString(R.string.focus_quick_session_title),
                                    courseId = null,
                                    courseName = null,
                                    mode = FocusMode.POMODORO,
                                    workMinutes = st.focusWorkMinutes,
                                    breakMinutes = st.focusBreakMinutes,
                                    longBreakMinutes = st.focusLongBreakMinutes,
                                    longBreakInterval = st.focusLongBreakInterval,
                                    autoStartBreak = st.focusAutoStartBreak,
                                    autoStartNextWork = st.focusAutoStartNextWork,
                                )
                                handledByManager = true
                            }
                        }

                        FocusWidgetProvider.ACTION_TOGGLE_PAUSE -> {
                            if (manager.state.value.active != null) {
                                manager.togglePauseResume()
                                handledByManager = true
                            }
                        }

                        FocusWidgetProvider.ACTION_STOP -> {
                            if (manager.state.value.active != null) {
                                manager.stopAndSave()
                                handledByManager = true
                            }
                        }
                    }
                    if (handledByManager) {
                        manager.awaitPendingWidgetRefresh()
                    } else {
                        FocusWidgetProvider.refreshAll(appCtx, rescheduleTick = false)
                    }
                } finally {
                    try {
                        pending?.finish()
                    } finally {
                        WidgetKit.onAsyncBroadcastFinishedForTest?.invoke(this@WidgetActionReceiver)
                    }
                }
            }
        } catch (t: Throwable) {
            try {
                pending?.finish()
            } finally {
                WidgetKit.onAsyncBroadcastFinishedForTest?.invoke(this@WidgetActionReceiver)
            }
            throw t
        }
    }

    private fun handleWeeklyAction(
        context: Context,
        intent: Intent,
        action: String,
    ) {
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return

        WidgetKit.runAsyncAfterRepoReady(this, context) { appCtx, snap, st ->
            synchronized(weeklyActionLock) {
                val mgr = AppWidgetManager.getInstance(appCtx)
                if (widgetId !in mgr.getAppWidgetIds(ComponentName(appCtx, WeeklyTimetableWidgetProvider::class.java))) {
                    return@synchronized
                }
                val currentOffset = WeeklyTimetableWidgetProvider.readWeekOffset(appCtx, widgetId)
                val rawNext =
                    when (action) {
                        WeeklyTimetableWidgetProvider.ACTION_PREV_WEEK -> currentOffset - 1
                        WeeklyTimetableWidgetProvider.ACTION_NEXT_WEEK -> currentOffset + 1
                        else -> 0
                    }
                val clamped = WeeklyTimetableWidgetProvider.clampWeekOffset(snap, rawNext, LocalDateTime.now())
                WeeklyTimetableWidgetProvider.writeWeekOffset(appCtx, widgetId, clamped)
                WeeklyTimetableWidgetProvider.updateWidget(appCtx, mgr, widgetId, snap, st)
            }
        }
    }

    companion object {
        private val weeklyActionLock = Any()
        internal var hotWaterNowProvider: () -> LocalDateTime = { LocalDateTime.now() }

        private fun hasBlePermission(ctx: Context): Boolean {
            val perms =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
                } else {
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
                }
            return perms.all {
                ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
            }
        }
    }
}
