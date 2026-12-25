package app.goke.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.goke.gokeApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 统一小组件边界刷新接收器：仅在课程/日程起止与次日 00:01 边界触发一次非唤醒 RTC 闹钟。 */
class WidgetTickReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_TICK) return
        val app = context.gokeApp
        val appCtx = context.applicationContext
        if (app.repo.ready.value) {
            WidgetKit.refreshActiveTimeAwareWidgets(appCtx, app.repo.snapshot.value, app.settings.value)
            return
        }
        val pending = goAsync()
        app.scope.launch(Dispatchers.Default) {
            try {
                app.repo.ready.first { it }
                WidgetKit.refreshActiveTimeAwareWidgets(appCtx, app.repo.snapshot.value, app.settings.value)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        const val ACTION_TICK = "app.goke.widget.WIDGET_TICK"
        internal const val REQUEST_CODE = 7001
    }
}
