package app.goke.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.LocalDate

/** 统一小组件边界刷新接收器：仅在课程/日程起止与次日 00:01 边界触发一次非唤醒 RTC 闹钟。 */
class WidgetTickReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_TICK) return
        WidgetKit.runAfterRepoReady(this, context) { appCtx, snap, st ->
            val plan = resolveRefreshPlan(intent)
            WidgetKit.applyRefreshPlan(appCtx, plan, snap, st)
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
