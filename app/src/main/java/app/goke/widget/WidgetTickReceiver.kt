package app.goke.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 统一小组件边界刷新接收器：仅在课程/日程起止与次日 00:01 边界触发一次非唤醒 RTC 闹钟。 */
class WidgetTickReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_TICK) return
        WidgetKit.runAfterRepoReady(this, context) { appCtx, snap, st ->
            WidgetKit.refreshActiveTimeAwareWidgets(appCtx, snap, st)
        }
    }

    companion object {
        const val ACTION_TICK = "app.goke.widget.WIDGET_TICK"
        internal const val REQUEST_CODE = 7001
    }
}
