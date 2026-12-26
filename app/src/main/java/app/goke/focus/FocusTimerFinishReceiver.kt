package app.goke.focus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.goke.GokeApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Receives the Doze-safe completion alarm for an active Pomodoro session so completion
 * persistence and alerting finish reliably before the CPU returns to sleep.
 */
class FocusTimerFinishReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        val app = context.applicationContext as? GokeApp ?: return
        val pending = goAsync()
        app.scope.launch {
            try {
                if (!app.repo.ready.value) {
                    app.repo.ready.first { it }
                }
                app.focusTimer.onFinishAlarm()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FOCUS_FINISHED = "app.goke.focus.ACTION_FOCUS_FINISHED"
    }
}
