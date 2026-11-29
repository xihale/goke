package app.goke.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.goke.gokeApp
import java.util.concurrent.TimeUnit

/**
 * 后台系统日历周期对账：
 * 系统日历双向同步开启时每 15 分钟对账一次本机 CalendarContract（无需网络约束）。
 */
object PeriodicSync {
    private const val LEGACY_CLOUD_WORK_NAME = "goke-periodic-sync"
    private const val CAL_WORK_NAME = "goke-periodic-cal-sync"

    /** 清理历史版本遗留的云同步周期任务。 */
    fun cancelLegacyCloudSync(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(LEGACY_CLOUD_WORK_NAME)
    }

    /** 跟随系统日历同步开关排 / 撤后台对账任务。 */
    fun followCalendar(
        context: Context,
        enabled: Boolean,
    ) {
        val wm = WorkManager.getInstance(context)
        if (enabled) {
            val req =
                PeriodicWorkRequestBuilder<CalendarSyncWorker>(15, TimeUnit.MINUTES)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                    .build()
            wm.enqueueUniquePeriodicWork(CAL_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        } else {
            wm.cancelUniqueWork(CAL_WORK_NAME)
        }
    }
}

/** 一次后台系统日历对账：无需网络，确保桌面或系统日历里的改动定期同步进 Goke。 */
class CalendarSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.gokeApp
        if (!app.calendarSync.state.value.prefs.enabled) return Result.success()
        runCatching { app.calendarSync.syncNow() }
        return Result.success()
    }
}
