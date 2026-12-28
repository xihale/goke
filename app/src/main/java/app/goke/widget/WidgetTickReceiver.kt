package app.goke.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.goke.gokeApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalDateTime

/** 统一小组件边界刷新接收器：仅在课程/日程/供水时段起止与次日 00:01 边界触发一次非唤醒 RTC 闹钟。 */
class WidgetTickReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_TICK) return
        val plan = resolveRefreshPlan(intent)
        val app = context.gokeApp
        val appCtx = context.applicationContext ?: context
        val needsHotWaterHydration =
            WidgetKit.WidgetTarget.HOT_WATER in plan.targets &&
                HotWaterWidgetProvider.hasWidgets(appCtx)
        if (!needsHotWaterHydration) {
            WidgetKit.runAsyncAfterRepoReady(this, context) { resolvedCtx, snap, st ->
                WidgetKit.applyRefreshPlan(resolvedCtx, plan, snap, st)
            }
            return
        }
        val pending = goAsync()
        app.scope.launch {
            try {
                withTimeoutOrNull(WidgetKit.coldStartHydrationTimeoutMs) {
                    app.hotWater.ensureHydrated()
                }
                if (WidgetKit.awaitRepoReady(app)) {
                    WidgetKit.applyRefreshPlan(appCtx, plan, app.repo.snapshot.value, app.settings.value)
                } else {
                    val now = LocalDateTime.now()
                    HotWaterWidgetProvider.refreshAll(appCtx, rescheduleTick = false, now = now)
                    if (plan.rescheduleTick) {
                        WidgetKit.syncTickAlarm(appCtx, snap = null, st = app.settings.value, now = now)
                    }
                }
            } finally {
                try {
                    pending?.finish()
                } finally {
                    WidgetKit.onColdStartHydrationFinishedForTest?.invoke()
                }
            }
        }
    }

    companion object {
        const val ACTION_TICK = "app.goke.widget.WIDGET_TICK"
        internal const val REQUEST_CODE = 7001
        internal const val EXTRA_TARGETS = "app.goke.widget.extra.TARGETS"
        internal const val EXTRA_IS_ROLLOVER = "app.goke.widget.extra.IS_ROLLOVER"
        internal const val EXTRA_SCHEDULED_EPOCH_DAY = "app.goke.widget.extra.SCHEDULED_EPOCH_DAY"

        internal fun resolveRefreshPlan(
            intent: Intent,
            today: LocalDate = LocalDate.now(),
        ): WidgetKit.WidgetRefreshPlan {
            val rawTargets = intent.getStringArrayExtra(EXTRA_TARGETS)
            val parsedTargets =
                rawTargets
                    ?.mapNotNull { name -> runCatching { WidgetKit.WidgetTarget.valueOf(name) }.getOrNull() }
                    ?.toSet()
                    .orEmpty()
            val hasScheduledDay = intent.hasExtra(EXTRA_SCHEDULED_EPOCH_DAY)
            val scheduledEpochDay = intent.getLongExtra(EXTRA_SCHEDULED_EPOCH_DAY, Long.MIN_VALUE)
            val delayedPastMidnight = hasScheduledDay && today.toEpochDay() > scheduledEpochDay

            if (rawTargets == null || parsedTargets.isEmpty() || delayedPastMidnight) {
                return WidgetKit.WidgetRefreshPlan(
                    targets = WidgetKit.WidgetTarget.entries.toSet(),
                    rescheduleTick = true,
                    persistSignature = true,
                    intradayTick = false,
                )
            }

            val isRollover = intent.getBooleanExtra(EXTRA_IS_ROLLOVER, false)
            return WidgetKit.WidgetRefreshPlan(
                targets = parsedTargets,
                rescheduleTick = true,
                persistSignature = isRollover,
                intradayTick = !isRollover,
            )
        }
    }
}
