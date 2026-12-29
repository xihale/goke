package app.goke.sync

import android.content.Context
import android.provider.CalendarContract
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.goke.calendar.CalendarSyncResult
import app.goke.core.sync.SyncCryptoException
import app.goke.core.sync.WebDavErrorCode
import app.goke.core.sync.WebDavException
import app.goke.gokeApp
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * 后台系统日历对账与 WebDAV 加密云同步调度：
 * - 系统日历：内容触发器 + 6 小时低电量约束周期任务兜底；
 * - WebDAV 云同步：联网且非低电量约束的 6 小时周期任务（1 小时 flex），仅对瞬时网络/服务端错误有限重试。
 */
object PeriodicSync {
    private const val LEGACY_CLOUD_WORK_NAME = "goke-periodic-sync"
    internal const val WEBDAV_WORK_NAME = "goke-webdav-periodic-sync"
    internal const val WEBDAV_ATTACHMENT_WORK_NAME = "goke-webdav-attachment-sync"
    internal const val CAL_WORK_NAME = "goke-periodic-cal-sync"
    internal const val CAL_CONTENT_WORK_NAME = "goke-cal-content-sync"
    internal const val SUB_WORK_NAME = "goke-periodic-ics-sub-sync"
    internal const val KEY_CONTENT_TRIGGERED = "content_triggered"
    internal const val GUARD_PREFS_NAME = "goke_startup_guards"
    internal const val KEY_LEGACY_CLOUD_CANCELLED = "legacy_cloud_sync_cancelled"
    internal const val KEY_SUB_SYNC_INTERVAL_HOURS = "sub_sync_interval_hours"
    private const val SUB_SYNC_INTERVAL_UNSET = -1
    private const val SUB_SYNC_INTERVAL_DISABLED = 0
    internal const val KEY_CAL_SYNC_ENABLED = "cal_periodic_sync_enabled"
    internal const val KEY_CAL_SCHEDULE_VERSION = "cal_periodic_schedule_version"
    internal const val CAL_SCHEDULE_VERSION = 3
    internal const val KEY_WEBDAV_SYNC_ENABLED = "webdav_periodic_sync_enabled"
    internal const val KEY_WEBDAV_SCHEDULE_VERSION = "webdav_periodic_schedule_version"
    internal const val WEBDAV_SCHEDULE_VERSION = 2

    private val fallbackConstraints =
        Constraints
            .Builder()
            .setRequiresBatteryNotLow(true)
            .build()

    internal val connectedBatteryConstraints =
        Constraints
            .Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

    private val webDavAttachmentConstraints =
        Constraints
            .Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresBatteryNotLow(true)
            .build()

    private fun contentTriggerConstraints(): Constraints =
        Constraints
            .Builder()
            .addContentUriTrigger(CalendarContract.Events.CONTENT_URI, true)
            .setRequiresBatteryNotLow(true)
            .setTriggerContentUpdateDelay(60, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(15, TimeUnit.MINUTES)
            .build()

    /** 清理历史版本遗留的云同步周期任务（持久化一次性标记，避免每次冷启动重复写 WorkManager）。 */
    fun cancelLegacyCloudSync(context: Context): Boolean {
        val sp = context.getSharedPreferences(GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        if (sp.getBoolean(KEY_LEGACY_CLOUD_CANCELLED, false)) return false
        WorkManager.getInstance(context).cancelUniqueWork(LEGACY_CLOUD_WORK_NAME)
        sp.edit { putBoolean(KEY_LEGACY_CLOUD_CANCELLED, true) }
        return true
    }

    /** 通用偏好守卫周期任务排 / 撤辅助方法：跳过幂等重写，支持可选版本迁移、策略选择、附加任务取消与入队后钩子。 */
    internal inline fun <reified W : ListenableWorker> followPeriodicWork(
        context: Context,
        enabled: Boolean,
        workName: String,
        guardKey: String,
        repeatInterval: Long,
        flexInterval: Long,
        repeatIntervalTimeUnit: TimeUnit = TimeUnit.HOURS,
        flexIntervalTimeUnit: TimeUnit = repeatIntervalTimeUnit,
        constraints: Constraints = connectedBatteryConstraints,
        backoffPolicy: BackoffPolicy = BackoffPolicy.EXPONENTIAL,
        backoffDelay: Long = 15,
        backoffTimeUnit: TimeUnit = TimeUnit.MINUTES,
        policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.UPDATE,
        scheduleVersionKey: String? = null,
        scheduleVersion: Int = 0,
        extraCancelWorkName: String? = null,
        onEnqueued: (needsMigration: Boolean) -> Unit = {},
    ): Boolean {
        val sp = context.getSharedPreferences(GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        val hasPersisted = sp.contains(guardKey)
        val persistedEnabled = sp.getBoolean(guardKey, false)
        val needsMigration =
            scheduleVersionKey != null && sp.getInt(scheduleVersionKey, 0) < scheduleVersion
        if (hasPersisted && persistedEnabled == enabled && (!enabled || !needsMigration)) {
            return false
        }
        val wm = WorkManager.getInstance(context)
        if (enabled) {
            val effectivePolicy =
                if (needsMigration) {
                    ExistingPeriodicWorkPolicy.UPDATE
                } else {
                    policy
                }
            val req =
                PeriodicWorkRequestBuilder<W>(
                    repeatInterval,
                    repeatIntervalTimeUnit,
                    flexInterval,
                    flexIntervalTimeUnit,
                ).setConstraints(constraints)
                    .setBackoffCriteria(backoffPolicy, backoffDelay, backoffTimeUnit)
                    .build()
            wm.enqueueUniquePeriodicWork(workName, effectivePolicy, req)
            onEnqueued(needsMigration)
            sp.edit {
                putBoolean(guardKey, true)
                if (needsMigration) {
                    putInt(scheduleVersionKey, scheduleVersion)
                }
            }
        } else {
            wm.cancelUniqueWork(workName)
            if (extraCancelWorkName != null) {
                wm.cancelUniqueWork(extraCancelWorkName)
            }
            sp.edit { putBoolean(guardKey, false) }
        }
        return true
    }

    /** 跟随系统日历同步开关排 / 撤后台对账任务（内容触发器 + 6 小时兜底周期任务与 1 小时 flex 窗口），并通过偏好守卫跳过幂等重写。 */
    fun followCalendar(
        context: Context,
        enabled: Boolean,
    ): Boolean =
        followPeriodicWork<CalendarSyncWorker>(
            context = context,
            enabled = enabled,
            workName = CAL_WORK_NAME,
            guardKey = KEY_CAL_SYNC_ENABLED,
            repeatInterval = 6,
            flexInterval = 1,
            constraints = fallbackConstraints,
            backoffDelay = 5,
            scheduleVersionKey = KEY_CAL_SCHEDULE_VERSION,
            scheduleVersion = CAL_SCHEDULE_VERSION,
            extraCancelWorkName = CAL_CONTENT_WORK_NAME,
            onEnqueued = { needsMigration ->
                val contentPolicy =
                    if (needsMigration) {
                        ExistingWorkPolicy.REPLACE
                    } else {
                        ExistingWorkPolicy.KEEP
                    }
                scheduleContentTrigger(context, contentPolicy)
            },
        )

    internal fun scheduleContentTrigger(
        context: Context,
        policy: ExistingWorkPolicy,
    ) {
        val req =
            OneTimeWorkRequestBuilder<CalendarSyncWorker>()
                .setConstraints(contentTriggerConstraints())
                .setInputData(workDataOf(KEY_CONTENT_TRIGGERED to true))
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(CAL_CONTENT_WORK_NAME, policy, req)
    }

    /** 跟随远程 ICS 订阅的自动刷新计划按最短激活周期（含 flex 窗口）排 / 撤后台拉取任务，并通过偏好守卫跳过幂等重写。 */
    fun followSubscriptions(
        context: Context,
        intervalHours: Int?,
    ): Boolean {
        val normalizedHours = intervalHours?.takeIf { it > 0 }
        val targetPref = normalizedHours ?: SUB_SYNC_INTERVAL_DISABLED
        val sp = context.getSharedPreferences(GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        if (sp.getInt(KEY_SUB_SYNC_INTERVAL_HOURS, SUB_SYNC_INTERVAL_UNSET) == targetPref) {
            return false
        }
        val wm = WorkManager.getInstance(context)
        if (normalizedHours != null) {
            val flexHours = (normalizedHours / 4).coerceAtLeast(1)
            val req =
                PeriodicWorkRequestBuilder<CalendarSubscriptionWorker>(
                    normalizedHours.toLong(),
                    TimeUnit.HOURS,
                    flexHours.toLong(),
                    TimeUnit.HOURS,
                ).setConstraints(connectedBatteryConstraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                    .build()
            wm.enqueueUniquePeriodicWork(SUB_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm.cancelUniqueWork(SUB_WORK_NAME)
        }
        sp.edit { putInt(KEY_SUB_SYNC_INTERVAL_HOURS, targetPref) }
        return true
    }

    /** 跟随 WebDAV 自动同步开关排 / 撤后台周期同步任务（联网 + 非低电量约束，6 小时周期 + 1 小时 flex 窗口），并通过偏好守卫跳过幂等重写。 */
    fun followWebDav(
        context: Context,
        enabled: Boolean,
    ): Boolean =
        followPeriodicWork<WebDavSyncWorker>(
            context = context,
            enabled = enabled,
            workName = WEBDAV_WORK_NAME,
            guardKey = KEY_WEBDAV_SYNC_ENABLED,
            repeatInterval = 6,
            flexInterval = 1,
            policy = ExistingPeriodicWorkPolicy.KEEP,
            scheduleVersionKey = KEY_WEBDAV_SCHEDULE_VERSION,
            scheduleVersion = WEBDAV_SCHEDULE_VERSION,
            extraCancelWorkName = WEBDAV_ATTACHMENT_WORK_NAME,
        )

    /** 排入一次性非计费网络 WebDAV 附件加密同步任务（仅在 Wi-Fi 等非计费网络且非低电量时运行）。 */
    fun enqueueWebDavAttachmentSync(context: Context) {
        val req =
            OneTimeWorkRequestBuilder<WebDavAttachmentSyncWorker>()
                .setConstraints(webDavAttachmentConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            WEBDAV_ATTACHMENT_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            req,
        )
    }

    /** 取消待执行的后台 WebDAV 附件加密同步任务。 */
    fun cancelWebDavAttachmentSync(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WEBDAV_ATTACHMENT_WORK_NAME)
    }
}

/** 一次后台 WebDAV 加密快照同步：联网且电量正常时自动合并远端与本地变更。 */
class WebDavSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.gokeApp
        val prefs = app.webDavSync.state.value.prefs
        if (!prefs.enabled || !prefs.isConfigured) return Result.success()
        val outcome = app.webDavSync.syncNow()
        if (outcome.isSuccess) return Result.success()
        return if (isRetryableError(outcome.exceptionOrNull()) && runAttemptCount < MAX_NETWORK_RETRIES) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        internal const val MAX_NETWORK_RETRIES = 2

        internal fun isRetryableError(throwable: Throwable?): Boolean {
            if (throwable == null) return false
            val chain = generateSequence(throwable) { it.cause }.toList()
            if (chain.any { it is SyncCryptoException }) return false
            val dav = chain.firstNotNullOfOrNull { it as? WebDavException } ?: return false
            return when (dav.code) {
                WebDavErrorCode.NETWORK_ERROR,
                WebDavErrorCode.SERVER_ERROR,
                WebDavErrorCode.RATE_LIMITED,
                WebDavErrorCode.CONFLICT_PRECONDITION_FAILED,
                -> true

                WebDavErrorCode.AUTH_FAILED,
                WebDavErrorCode.FORBIDDEN,
                WebDavErrorCode.NOT_FOUND,
                WebDavErrorCode.INVALID_URL,
                WebDavErrorCode.INSECURE_HTTP_NOT_ALLOWED,
                WebDavErrorCode.CRYPTO_ERROR,
                -> false
            }
        }
    }
}

/** 一次后台 WebDAV 附件加密同步：仅在非计费网络且电量正常时执行大文件上传、下载与远端孤儿清理。 */
class WebDavAttachmentSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.gokeApp
        val prefs = app.webDavSync.state.value.prefs
        if (!prefs.enabled || !prefs.isConfigured) return Result.success()
        val outcome = app.webDavSync.syncAttachmentsNow()
        if (outcome.isSuccess) return Result.success()
        return if (
            WebDavSyncWorker.isRetryableError(outcome.exceptionOrNull()) &&
            runAttemptCount < WebDavSyncWorker.MAX_NETWORK_RETRIES
        ) {
            Result.retry()
        } else {
            Result.success()
        }
    }
}

/** 一次后台系统日历对账：无需网络，确保桌面或系统日历里的改动及时同步进 Goke。 */
class CalendarSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.gokeApp
        if (!app.calendarSync.state.value.prefs.enabled) return Result.success()
        val contentTriggered = inputData.getBoolean(PeriodicSync.KEY_CONTENT_TRIGGERED, false)
        val syncResult =
            if (!contentTriggered) {
                app.calendarSync.syncNow()
            } else if (
                !app.calendarSync.isWithinSelfWriteSuppressionWindow() &&
                app.calendarSync.hasWatchedCalendarChanges(triggeredContentUris)
            ) {
                app.calendarSync.syncNow()
            } else {
                null
            }
        val shouldRetry =
            when (syncResult) {
                null,
                is CalendarSyncResult.Synced,
                is CalendarSyncResult.Skipped,
                -> {
                    false
                }

                is CalendarSyncResult.Failed -> {
                    syncResult.cause !is SecurityException && runAttemptCount < MAX_RETRY_ATTEMPTS
                }
            }
        if (!shouldRetry && contentTriggered && app.calendarSync.state.value.prefs.enabled) {
            PeriodicSync.scheduleContentTrigger(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
        return if (shouldRetry) Result.retry() else Result.success()
    }

    companion object {
        internal const val MAX_RETRY_ATTEMPTS = 2
    }
}

/** 后台周期刷新到期的远程 ICS 日历订阅（支持条件请求 304 跳过未变更源与有界指数退避重试）。 */
class CalendarSubscriptionWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.gokeApp
        app.calendarSubscriptions.ensureLoaded()
        if (!app.calendarSubscriptions.state.value.hasAutomaticSchedule) return Result.success()
        val outcome =
            runCatching {
                app.calendarSubscriptions.refreshAll(
                    dueOnly = true,
                    retryFailed = runAttemptCount > 0,
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
            }
        val shouldRetry = outcome.isFailure || outcome.getOrThrow().failedCount > 0
        return if (shouldRetry && runAttemptCount < MAX_RETRY_ATTEMPTS) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        internal const val MAX_RETRY_ATTEMPTS = 3
    }
}
