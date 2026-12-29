package app.goke.focus

import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import app.goke.GokeApp
import app.goke.R
import app.goke.core.focus.FocusPhase
import app.goke.core.model.FocusMode
import app.goke.notify.Notifications
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Dedicated foreground service keeping the active Focus Timer visible in the Android
 * notification shade when the user leaves the app or locks the screen.
 */
class FocusTimerService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        Notifications.ensureChannels(this)
        val app = applicationContext as? GokeApp
        val manager = app?.focusTimer

        when (intent?.action) {
            ACTION_TOGGLE_PAUSE -> {
                manager?.togglePauseResume()
            }

            ACTION_SKIP_BREAK -> {
                if (manager != null && manager.state.value.active == null && manager.hasPersistedSession()) {
                    app.scope.launch {
                        if (!app.repo.ready.value) {
                            app.repo.ready.first { it }
                        }
                        manager.restore(allowStartForegroundService = false)
                        if (manager.state.value.active
                                ?.phase
                                ?.isBreak == true
                        ) {
                            manager.skipBreak()
                        } else if (manager.state.value.active != null) {
                            startOrUpdate(this@FocusTimerService)
                        } else {
                            stopForegroundCompat()
                            stopSelf(startId)
                        }
                    }
                    return START_STICKY
                }
                manager?.skipBreak()
            }

            ACTION_STOP -> {
                if (manager != null) {
                    app.scope.launch {
                        if (!app.repo.ready.value) {
                            app.repo.ready.first { it }
                        }
                        if (manager.state.value.active == null && manager.hasPersistedSession()) {
                            manager.restore(allowStartForegroundService = false)
                        }
                        val stoppingUi = manager.state.value
                        val stoppingActive = stoppingUi.active
                        val saved = manager.stopAndSave(stopService = false)
                        stopForegroundCompat()
                        stopSelf(startId)
                        if (stoppingActive != null && stoppingActive.phase == FocusPhase.WORK) {
                            val body =
                                if (saved != null) {
                                    getString(R.string.focus_saved_toast, saved.focusedMinutes)
                                } else {
                                    getString(R.string.focus_short_discarded)
                                }
                            Notifications.postFocusStopFeedback(
                                ctx = this@FocusTimerService,
                                taskId = stoppingActive.taskId,
                                title = stoppingUi.taskTitle.ifBlank { getString(R.string.focus_title) },
                                body = body,
                            )
                        }
                    }
                } else {
                    stopForegroundCompat()
                    stopSelf(startId)
                }
                return START_NOT_STICKY
            }
        }

        val uiState = manager?.state?.value
        val active = uiState?.active
        if (active == null) {
            if (app != null && manager != null && manager.hasPersistedSession()) {
                app.scope.launch {
                    if (!app.repo.ready.value) {
                        app.repo.ready.first { it }
                    }
                    manager.restore(allowStartForegroundService = true)
                    if (manager.state.value.active == null) {
                        stopForegroundCompat()
                        stopSelf(startId)
                    }
                }
                return START_STICKY
            }
            stopForegroundCompat()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val now = System.currentTimeMillis()
        val isCountdown = active.mode == FocusMode.POMODORO
        val chronometerBaseMs =
            if (!active.isRunning) {
                null
            } else if (isCountdown) {
                active.expectedFinishAtMs()
            } else {
                now - active.elapsedMs(now)
            }
        val modeDesc =
            when {
                !active.isRunning -> getString(R.string.focus_notif_paused, uiState.taskTitle)
                active.phase == FocusPhase.LONG_BREAK -> getString(R.string.focus_notif_running_long_break, uiState.taskTitle)
                active.phase == FocusPhase.BREAK -> getString(R.string.focus_notif_running_break, uiState.taskTitle)
                active.mode == FocusMode.POMODORO -> getString(R.string.focus_notif_running_pomodoro, uiState.taskTitle)
                else -> getString(R.string.focus_notif_running_stopwatch, uiState.taskTitle)
            }
        val pauseResumeLabel = getString(if (active.isRunning) R.string.focus_pause else R.string.focus_resume)
        val secondaryActionLabel =
            getString(if (active.phase.isBreak) R.string.focus_skip_break else R.string.focus_notif_stop)
        val secondaryActionIntent =
            if (active.phase.isBreak) {
                actionPendingIntent(this, ACTION_SKIP_BREAK, Notifications.NOTIFY_FOCUS_TIMER_ID + 3)
            } else {
                actionPendingIntent(this, ACTION_STOP, Notifications.NOTIFY_FOCUS_TIMER_ID + 2)
            }
        val notification =
            Notifications.buildFocusTimerNotification(
                ctx = this,
                taskId = active.taskId,
                taskTitle = uiState.taskTitle.ifBlank { getString(R.string.focus_title) },
                subtitle = modeDesc,
                isRunning = active.isRunning,
                isCountdown = isCountdown,
                chronometerBaseMs = chronometerBaseMs,
                pauseResumeLabel = pauseResumeLabel,
                pauseResumeIntent = actionPendingIntent(this, ACTION_TOGGLE_PAUSE, Notifications.NOTIFY_FOCUS_TIMER_ID + 1),
                secondaryActionLabel = secondaryActionLabel,
                secondaryActionIntent = secondaryActionIntent,
            )
        val fgsType =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
        try {
            ServiceCompat.startForeground(
                this,
                Notifications.NOTIFY_FOCUS_TIMER_ID,
                notification,
                fgsType,
            )
        } catch (e: RuntimeException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                // Android 12+/15+ background FGS restriction; keep completion alarm scheduled.
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopForegroundCompat()
        Notifications.cancelFocusTimerNotification(this)
        super.onDestroy()
    }

    private fun stopForegroundCompat() {
        runCatching { stopForeground(Service.STOP_FOREGROUND_REMOVE) }
    }

    companion object {
        const val ACTION_START_OR_UPDATE = "app.goke.focus.ACTION_START_OR_UPDATE"
        const val ACTION_TOGGLE_PAUSE = "app.goke.focus.ACTION_TOGGLE_PAUSE"
        const val ACTION_STOP = "app.goke.focus.ACTION_STOP"
        const val ACTION_SKIP_BREAK = "app.goke.focus.ACTION_SKIP_BREAK"

        fun startOrUpdate(context: Context) {
            try {
                context.startForegroundService(
                    Intent(context, FocusTimerService::class.java).setAction(ACTION_START_OR_UPDATE),
                )
            } catch (e: RuntimeException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                    // Android 12+/15+ background restriction; completion alarm remains scheduled.
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, FocusTimerService::class.java))
            }
        }

        private fun actionPendingIntent(
            context: Context,
            action: String,
            requestCode: Int,
        ): PendingIntent {
            val intent = Intent(context, FocusTimerService::class.java).setAction(action)
            return PendingIntent.getService(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
