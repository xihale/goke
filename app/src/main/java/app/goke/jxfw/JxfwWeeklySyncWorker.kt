package app.goke.jxfw

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.goke.gokeApp
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

/**
 * 每周日 21:00 教务周同步周期 Worker：在联网且非低电量约束下后台拉取下周课表（含停课 / 调课 / 补课）与考试安排。
 */
class JxfwWeeklySyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.gokeApp
        val jxfw = app.jxfw
        jxfw.hydrate()

        val state = jxfw.state.value
        if (!jxfw.isSupported || !state.loggedIn || !state.autoSync) {
            return Result.success()
        }

        app.repo.ready.first { it }
        return try {
            jxfw.weeklySync(auto = true)
            Result.success()
        } catch (e: JxfwException) {
            if (e.kind == JxfwException.Kind.NETWORK && runAttemptCount < MAX_NETWORK_RETRIES) {
                Result.retry()
            } else {
                // 凭据失效 / 滑块验证码 / 短信验证等后台无法交互，绝不重试风暴
                Result.success()
            }
        }
    }

    companion object {
        const val WORK_NAME = "goke-jxfw-weekly-sync"
        internal const val LEGACY_ALARM_CODE = 7421
        internal const val LEGACY_RECEIVER_CLASS = "app.goke.jxfw.JxfwReceiver"
        private const val MAX_NETWORK_RETRIES = 2

        private val weeklyConstraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

        internal fun computeInitialDelayMillis(now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault())): Long {
            val zone = now.zone
            val localNow = now.toLocalDateTime()
            var nextRun =
                LocalDateTime.of(
                    localNow.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)),
                    LocalTime.of(21, 0),
                )
            if (nextRun.isBefore(localNow)) {
                nextRun = nextRun.plusWeeks(1)
            }
            return Duration
                .between(now.toInstant(), nextRun.atZone(zone).toInstant())
                .toMillis()
                .coerceAtLeast(0L)
        }

        /** 清理历史版本遗留的每周日 RTC_WAKEUP 闹钟。 */
        fun cancelLegacyAlarm(context: Context) {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val intent = Intent().setComponent(ComponentName(context, LEGACY_RECEIVER_CLASS))
            PendingIntent
                .getBroadcast(
                    context,
                    LEGACY_ALARM_CODE,
                    intent,
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                )?.let {
                    am.cancel(it)
                    it.cancel()
                }
        }

        /** 跟随「教务已登录 && 自动周同步开启」排/撤唯一 7 天周期任务（KEEP）。 */
        fun follow(
            context: Context,
            enabled: Boolean,
        ) {
            follow(context, enabled, ZonedDateTime.now(ZoneId.systemDefault()))
        }

        internal fun follow(
            context: Context,
            enabled: Boolean,
            now: ZonedDateTime,
        ) {
            val wm = WorkManager.getInstance(context)
            if (enabled) {
                val req =
                    PeriodicWorkRequestBuilder<JxfwWeeklySyncWorker>(7, TimeUnit.DAYS)
                        .setInitialDelay(computeInitialDelayMillis(now), TimeUnit.MILLISECONDS)
                        .setConstraints(weeklyConstraints)
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                        .build()
                wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
            } else {
                wm.cancelUniqueWork(WORK_NAME)
            }
        }
    }
}
