package app.goke.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.goke.gokeApp
import app.goke.widget.WidgetKit

/** 开机 / 升级 / 改时间或时区后：冷启动由 GokeApp 首帧自动刷新；热进程立即刷新活跃小组件并重排边界闹钟。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val app = context.gokeApp
        if (app.repo.ready.value) {
            WidgetKit.refreshActiveTimeAwareWidgets(context, app.repo.snapshot.value, app.settings.value)
        }
    }
}
