package app.goke.focus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.goke.GokeApp
import app.goke.R
import app.goke.core.focus.FocusPhase
import app.goke.notify.Notifications
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Handles Focus Timer notification actions (Pause/Resume, Stop, Skip Break) via broadcast so
 * stopping a paused timer completes and cancels the notification without starting a foreground
 * service, while resuming transitions to running and promotes [FocusTimerService].
 */
class FocusTimerActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        val action = intent?.action ?: return
        val app = context.applicationContext as? GokeApp ?: return
        val manager = app.focusTimer

        when (action) {
            FocusTimerService.ACTION_TOGGLE_PAUSE -> {
                if (manager.state.value.active != null) {
                    manager.togglePauseResume()
                    return
                }
                if (!manager.hasPersistedSession()) {
                    Notifications.cancelFocusTimerNotification(context)
                    return
                }
                val pending = goAsync()
                app.scope.launch {
                    try {
                        if (!app.repo.ready.value) {
                            app.repo.ready.first { it }
                        }
                        manager.restore(allowStartForegroundService = false)
                        if (manager.state.value.active != null) {
                            manager.togglePauseResume()
                        } else {
                            Notifications.cancelFocusTimerNotification(context)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }

            FocusTimerService.ACTION_SKIP_BREAK -> {
                if (manager.state.value.active != null) {
                    manager.skipBreak()
                    return
                }
                if (!manager.hasPersistedSession()) {
                    Notifications.cancelFocusTimerNotification(context)
                    return
                }
                val pending = goAsync()
                app.scope.launch {
                    try {
                        if (!app.repo.ready.value) {
                            app.repo.ready.first { it }
                        }
                        manager.restore(allowStartForegroundService = false)
                        if (manager.state.value.active
                                ?.phase
                                ?.isBreak == true
                        ) {
                            manager.skipBreak()
                        } else if (manager.state.value.active == null) {
                            Notifications.cancelFocusTimerNotification(context)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }

            FocusTimerService.ACTION_STOP -> {
                val pending = goAsync()
                app.scope.launch {
                    try {
                        if (!app.repo.ready.value) {
                            app.repo.ready.first { it }
                        }
                        if (manager.state.value.active == null && manager.hasPersistedSession()) {
                            manager.restore(allowStartForegroundService = false)
                        }
                        val stoppingUi = manager.state.value
                        val stoppingActive = stoppingUi.active
                        val saved = manager.stopAndSave(stopService = true)
                        Notifications.cancelFocusTimerNotification(context)
                        if (stoppingActive != null && stoppingActive.phase == FocusPhase.WORK) {
                            val body =
                                if (saved != null) {
                                    context.getString(R.string.focus_saved_toast, saved.focusedMinutes)
                                } else {
                                    context.getString(R.string.focus_short_discarded)
                                }
                            Notifications.postFocusStopFeedback(
                                ctx = context,
                                taskId = stoppingActive.taskId,
                                title = stoppingUi.taskTitle.ifBlank { context.getString(R.string.focus_title) },
                                body = body,
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
