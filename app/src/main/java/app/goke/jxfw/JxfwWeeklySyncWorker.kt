package app.goke.jxfw

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.goke.gokeApp
import app.goke.sync.PeriodicSync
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
        internal const val KEY_GUARD_ENABLED = "jxfw_weekly_sync_worker_enabled"
        internal const val KEY_SCHEDULE_VERSION = "jxfw_weekly_sync_schedule_version"
        internal const val SCHEDULE_VERSION = 1
        internal const val KEY_LEGACY_ALARM_CANCELLED = "jxfw_legacy_alarm_cancelled"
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

        /** 清理历史版本遗留的每周日 RTC_WAKEUP 闹钟（持久化一次性标记，避免每次启动重复查 AlarmManager）。 */
        fun cancelLegacyAlarm(context: Context): Boolean {
            val sp = context.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
            if (sp.getBoolean(KEY_LEGACY_ALARM_CANCELLED, false)) return false
            val am = context.getSystemService(AlarmManager::class.java) ?: return false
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
            sp.edit { putBoolean(KEY_LEGACY_ALARM_CANCELLED, true) }
            return true
        }

        /** 跟随「教务已登录 && 自动周同步开启」排/撤唯一 7 天周期任务（12h flex，KEEP；版本迁移时 UPDATE），并通过偏好守卫跳过幂等重写。 */
        fun follow(
            context: Context,
            enabled: Boolean,
        ): Boolean = follow(context, enabled, ZonedDateTime.now(ZoneId.systemDefault()))

        internal fun follow(
            context: Context,
            enabled: Boolean,
            now: ZonedDateTime,
        ): Boolean {
            val sp = context.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
            val hasPersisted = sp.contains(KEY_GUARD_ENABLED)
            val persistedEnabled = sp.getBoolean(KEY_GUARD_ENABLED, false)
            val needsMigration = sp.getInt(KEY_SCHEDULE_VERSION, 0) < SCHEDULE_VERSION
            if (hasPersisted && persistedEnabled == enabled && (!enabled || !needsMigration)) {
                return false
            }
            val wm = WorkManager.getInstance(context)
            if (enabled) {
                val effectivePolicy =
                    if (needsMigration) {
                        ExistingPeriodicWorkPolicy.UPDATE
                    } else {
                        ExistingPeriodicWorkPolicy.KEEP
                    }
                val req =
                    PeriodicWorkRequestBuilder<JxfwWeeklySyncWorker>(
                        7,
                        TimeUnit.DAYS,
                        12,
                        TimeUnit.HOURS,
                    ).setInitialDelay(computeInitialDelayMillis(now), TimeUnit.MILLISECONDS)
                        .setConstraints(weeklyConstraints)
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                        .build()
                wm.enqueueUniquePeriodicWork(WORK_NAME, effectivePolicy, req)
                sp.edit {
                    putBoolean(KEY_GUARD_ENABLED, true)
                    if (needsMigration) {
                        putInt(KEY_SCHEDULE_VERSION, SCHEDULE_VERSION)
                    }
                }
            } else {
                wm.cancelUniqueWork(WORK_NAME)
                sp.edit { putBoolean(KEY_GUARD_ENABLED, false) }
            }
            return true
        }
    }
}
