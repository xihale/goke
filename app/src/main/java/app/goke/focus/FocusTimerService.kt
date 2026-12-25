package app.goke.focus

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.goke.GokeApp
import app.goke.R
import app.goke.core.focus.FocusPhase
import app.goke.core.model.FocusMode
import app.goke.notify.Notifications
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

            ACTION_STOP -> {
                if (manager != null) {
                    app.scope.launch {
                        manager.stopAndSave()
                    }
                }
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val uiState = manager?.state?.value
        val active = uiState?.active
        if (active == null) {
            stopForegroundCompat()
            stopSelf()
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
                active.phase == FocusPhase.BREAK -> getString(R.string.focus_notif_running_break, uiState.taskTitle)
                active.mode == FocusMode.POMODORO -> getString(R.string.focus_notif_running_pomodoro, uiState.taskTitle)
                else -> getString(R.string.focus_notif_running_stopwatch, uiState.taskTitle)
            }
        val pauseResumeLabel = getString(if (active.isRunning) R.string.focus_pause else R.string.focus_resume)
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
                stopIntent = actionPendingIntent(this, ACTION_STOP, Notifications.NOTIFY_FOCUS_TIMER_ID + 2),
            )
        val fgsType =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
        runCatching {
            ServiceCompat.startForeground(
                this,
                Notifications.NOTIFY_FOCUS_TIMER_ID,
                notification,
                fgsType,
            )
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopForegroundCompat()
        Notifications.cancelFocusTimerNotification(this)
        super.onDestroy()
    }

    private fun stopForegroundCompat() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
    }

    companion object {
        const val ACTION_START_OR_UPDATE = "app.goke.focus.ACTION_START_OR_UPDATE"
        const val ACTION_TOGGLE_PAUSE = "app.goke.focus.ACTION_TOGGLE_PAUSE"
        const val ACTION_STOP = "app.goke.focus.ACTION_STOP"

        fun startOrUpdate(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, FocusTimerService::class.java).setAction(ACTION_START_OR_UPDATE),
                )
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
