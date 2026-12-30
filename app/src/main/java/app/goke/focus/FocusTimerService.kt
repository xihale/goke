package app.goke.focus

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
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
import app.goke.core.focus.FocusTimerState
import app.goke.core.model.FocusMode
import app.goke.notify.Notifications
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Dedicated foreground service keeping a running Focus Timer visible in the Android
 * notification shade when the user leaves the app or locks the screen.
 * Paused timers are demoted to a regular notification so Android Doze can freeze the process.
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
                        val restoredUi = manager.state.value
                        val restoredActive = restoredUi.active
                        if (restoredActive?.phase?.isBreak == true) {
                            manager.skipBreak()
                        } else if (restoredActive != null && restoredActive.isRunning) {
                            startOrUpdate(this@FocusTimerService)
                        } else if (restoredActive != null) {
                            stopForegroundDetachCompat()
                            postRegularNotification(this@FocusTimerService, restoredUi)
                            stopSelf(startId)
                        } else {
                            stopForegroundRemoveCompat()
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
                        stopForegroundRemoveCompat()
                        Notifications.cancelFocusTimerNotification(this@FocusTimerService)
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
                    stopForegroundRemoveCompat()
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
                    val restored = manager.state.value.active
                    if (restored == null) {
                        stopForegroundRemoveCompat()
                        stopSelf(startId)
                    } else if (!restored.isRunning) {
                        stopForegroundDetachCompat()
                        stopSelf(startId)
                    }
                }
                return START_STICKY
            }
            stopForegroundRemoveCompat()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val notification = buildNotification(this, uiState, active)
        if (!active.isRunning) {
            stopForegroundDetachCompat()
            Notifications.postFocusTimerNotification(this, notification)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val ambientConfig =
            if (app.isFocusAmbientAudioInitialized()) {
                app.focusAmbientAudio.currentConfig
            } else {
                app.settings.value.focusAmbientConfig
            }
        val ambientPlaybackState =
            if (app.isFocusAmbientAudioInitialized()) {
                app.focusAmbientAudio.playbackState.value
            } else {
                null
            }
        val fgsType =
            resolveForegroundServiceType(
                sdkInt = Build.VERSION.SDK_INT,
                active = active,
                ambientConfig = ambientConfig,
                ambientPlaybackState = ambientPlaybackState,
            )
        try {
            ServiceCompat.startForeground(
                this,
                Notifications.NOTIFY_FOCUS_TIMER_ID,
                notification,
                fgsType,
            )
        } catch (e: RuntimeException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                // Android 12+/15+ background FGS restriction; keep regular notification and completion alarm intact.
                Notifications.postFocusTimerNotification(this, notification)
                stopForegroundDetachCompat()
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int) {
        handleTimeout(startId)
    }

    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        handleTimeout(startId)
    }

    private fun handleTimeout(startId: Int) {
        val app = applicationContext as? GokeApp
        val uiState = app?.focusTimer?.state?.value
        val active = uiState?.active
        stopForegroundDetachCompat()
        if (active != null) {
            Notifications.postFocusTimerNotification(this, buildNotification(this, uiState, active))
        }
        stopSelf(startId)
    }

    override fun onDestroy() {
        val app = applicationContext as? GokeApp
        val hasActiveSession =
            app
                ?.focusTimer
                ?.state
                ?.value
                ?.active != null
        if (hasActiveSession) {
            stopForegroundDetachCompat()
        } else {
            stopForegroundRemoveCompat()
            Notifications.cancelFocusTimerNotification(this)
        }
        super.onDestroy()
    }

    private fun stopForegroundDetachCompat() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH) }
    }

    private fun stopForegroundRemoveCompat() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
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
                    // Android 12+/15+ background restriction; fall back to regular notification while keeping alarm intact.
                    postRegularNotificationIfActive(context)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, FocusTimerService::class.java))
            }
        }

        fun postRegularNotification(
            context: Context,
            uiState: FocusTimerUiState,
        ) {
            val active = uiState.active ?: return
            Notifications.postFocusTimerNotification(context, buildNotification(context, uiState, active))
        }

        private fun postRegularNotificationIfActive(context: Context) {
            val app = context.applicationContext as? GokeApp ?: return
            postRegularNotification(context, app.focusTimer.state.value)
        }

        internal fun resolveForegroundServiceType(
            sdkInt: Int,
            active: FocusTimerState,
            ambientConfig: FocusAmbientConfig,
            ambientPlaybackState: FocusAmbientPlaybackState? = null,
        ): Int {
            if (sdkInt < Build.VERSION_CODES.Q) return 0
            val ambientPlaying =
                shouldPlayAmbient(active, ambientConfig) &&
                    (ambientPlaybackState == null || ambientPlaybackState == FocusAmbientPlaybackState.PLAYING)
            return if (ambientPlaying) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
        }

        internal fun buildNotification(
            context: Context,
            uiState: FocusTimerUiState,
            active: FocusTimerState,
            nowMs: Long = System.currentTimeMillis(),
        ): Notification {
            val isCountdown = active.mode == FocusMode.POMODORO
            val chronometerBaseMs =
                if (!active.isRunning) {
                    null
                } else if (isCountdown) {
                    active.expectedFinishAtMs()
                } else {
                    nowMs - active.elapsedMs(nowMs)
                }
            val modeDesc =
                when {
                    !active.isRunning -> context.getString(R.string.focus_notif_paused, uiState.taskTitle)
                    active.phase == FocusPhase.LONG_BREAK -> context.getString(R.string.focus_notif_running_long_break, uiState.taskTitle)
                    active.phase == FocusPhase.BREAK -> context.getString(R.string.focus_notif_running_break, uiState.taskTitle)
                    active.mode == FocusMode.POMODORO -> context.getString(R.string.focus_notif_running_pomodoro, uiState.taskTitle)
                    else -> context.getString(R.string.focus_notif_running_stopwatch, uiState.taskTitle)
                }
            val pauseResumeLabel = context.getString(if (active.isRunning) R.string.focus_pause else R.string.focus_resume)
            val secondaryActionLabel =
                context.getString(if (active.phase.isBreak) R.string.focus_skip_break else R.string.focus_notif_stop)
            val secondaryActionIntent =
                if (active.phase.isBreak) {
                    actionPendingIntent(context, ACTION_SKIP_BREAK, Notifications.NOTIFY_FOCUS_TIMER_ID + 3)
                } else {
                    actionPendingIntent(context, ACTION_STOP, Notifications.NOTIFY_FOCUS_TIMER_ID + 2)
                }
            return Notifications.buildFocusTimerNotification(
                ctx = context,
                taskId = active.taskId,
                taskTitle = uiState.taskTitle.ifBlank { context.getString(R.string.focus_title) },
                subtitle = modeDesc,
                isRunning = active.isRunning,
                isCountdown = isCountdown,
                chronometerBaseMs = chronometerBaseMs,
                pauseResumeLabel = pauseResumeLabel,
                pauseResumeIntent = actionPendingIntent(context, ACTION_TOGGLE_PAUSE, Notifications.NOTIFY_FOCUS_TIMER_ID + 1),
                secondaryActionLabel = secondaryActionLabel,
                secondaryActionIntent = secondaryActionIntent,
            )
        }

        private fun actionPendingIntent(
            context: Context,
            action: String,
            requestCode: Int,
        ): PendingIntent {
            val intent = Intent(context, FocusTimerActionReceiver::class.java).setAction(action)
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
