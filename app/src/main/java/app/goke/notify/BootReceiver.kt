package app.goke.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import app.goke.focus.FocusTimerStore
import app.goke.gokeApp
import app.goke.widget.WidgetKit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 开机 / 升级 / 改时间或时区后：清空持久化排期与小组件签名，待仓库就绪后全量重排闹钟并刷新活跃小组件。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action !in HANDLED_ACTIONS) return
        val app = context.gokeApp
        val appCtx = context.applicationContext
        app.reminders.clearPersistedSignature()
        WidgetKit.clearPersistedSignature(appCtx)
        WidgetKit.invalidateActiveWidgetsCache()
        LiveClassNotifier.clearScheduledAlarmCache()
        val pending = goAsync()
        app.scope.launch(Dispatchers.Default) {
            try {
                app.repo.ready.first { it }
                if (FocusTimerStore.hasActive(appCtx)) {
                    app.focusTimer.restore(
                        allowStartForegroundService = Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM,
                    )
                }
                app.calendarSubscriptions.ensureLoaded()
                val snap = app.repo.snapshot.value
                val st = app.settings.value
                ParcelSmsReceiver.syncEnabled(appCtx, st.smsCaptureEnabled)
                app.reminders.reschedule(snap, st, subscribedEvents = app.calendarSubscriptions.enabledOverlayEvents())
                LiveClassNotifier.refresh(appCtx, snap, st.liveClassEnabled)
                WidgetKit.refreshActiveTimeAwareWidgets(appCtx, snap, st)
                withContext(Dispatchers.IO) {
                    app.jxfw.hydrate()
                    app.jxfw.ensureAlarm()
                }
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        internal val HANDLED_ACTIONS =
            setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
            )
    }
}
