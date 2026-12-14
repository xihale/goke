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
        val app = context.applicationContext as? GokeApp ?: return
        if (app.repo.ready.value) {
            LiveClassNotifier.refresh(context, app.repo.snapshot.value, app.settings.value.liveClassEnabled)
            return
        }
        val pending = goAsync()
        app.scope.launch {
            try {
                app.repo.ready.first { it }
                LiveClassNotifier.refresh(context, app.repo.snapshot.value, app.settings.value.liveClassEnabled)
            } finally {
                pending.finish()
            }
        }
    }
}
