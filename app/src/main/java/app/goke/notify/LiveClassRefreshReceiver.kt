package app.goke.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.goke.GokeApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 实时课程通知状态边界刷新接收器（课前窗口开始 / 上课 / 下课），
 * 配合系统 `setTimeoutAfter` 防止倒计时过零产生负数并在后台无缝切换阶段。
 */
class LiveClassRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        if (intent?.action == LiveClassNotifier.ACTION_REFRESH_PROGRESS && !LiveClassNotifier.isInteractive(context)) {
            LiveClassNotifier.cancelProgressRefresh(context)
            return
        }
        LiveClassNotifier.clearFiredAlarmCache(intent?.action)
        val app = context.applicationContext as? GokeApp ?: return
        val pending = goAsync()
        app.scope.launch {
            try {
                if (!app.repo.ready.value) {
                    app.repo.ready.first { it }
                }
                LiveClassNotifier.refresh(app, app.repo.snapshot.value, app.settings.value.liveClassEnabled)
            } finally {
                pending.finish()
            }
        }
    }
}
