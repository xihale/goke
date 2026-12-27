package app.goke.jxfw

import android.content.Context
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.goke.core.jxfw.JxfwGradeCheck
import app.goke.gokeApp
import app.goke.notify.Notifications
import app.goke.sync.PeriodicSync
import app.goke.widget.WidgetKit
import kotlinx.coroutines.flow.first
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * 考后自动查成绩周期 Worker：联网状态下每 24 小时检查一次。
 *
 * 仅当存在「已考完 ≥ 7 天且 ≤ 90 天，但本地缓存同学期仍无有效成绩」的考试科目时才发网络请求；
 * 否则零网络、零 CAS 登录直接结束。发现新出分科目时发送最高级别聚合通知。
 */
class JxfwGradeCheckWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.gokeApp
        val jxfw = app.jxfw
        jxfw.hydrate()
        jxfw.hydrateGrades()

        val state = jxfw.state.value
        if (!jxfw.isSupported || !state.loggedIn || !state.autoGradeCheck) {
            return Result.success()
        }

        val gs = jxfw.gradesState.value
        val nowMs = System.currentTimeMillis()
        if (gs.fetchedAt != null && nowMs - gs.fetchedAt!! < MIN_CHECK_INTERVAL_MS) {
            return Result.success()
        }

        app.repo.ready.first { it }
        val snap = app.repo.snapshot.value
        val settings = app.settings.value
        val pending =
            JxfwGradeCheck.pendingExamsForGradeCheck(
                snap = snap,
                now = LocalDateTime.now(),
                grades = gs.grades,
                manualDeferredKeys = settings.deferredExamKeys,
                dismissedAutoDeferredKeys = settings.dismissedAutoDeferredExamKeys,
            )
        if (pending.isEmpty()) {
            return Result.success()
        }

        val beforeGrades = gs.grades
        val hadBaseline = gs.fetchedAt != null
        val res = jxfw.refreshGrades(includeBreakdowns = false, includePlan = false)
        if (res.isFailure) {
            val err = res.exceptionOrNull() as? JxfwException
            return if (err?.kind == JxfwException.Kind.NETWORK && runAttemptCount < MAX_NETWORK_RETRIES) {
                Result.retry()
            } else {
                // 滑块验证码 / 短信验证 / 凭据失效等后台无法交互，绝不重试风暴
                Result.success()
            }
        }

        val afterGrades = res.getOrThrow()
        if (afterGrades != beforeGrades) {
            WidgetKit.applyRefreshPlan(
                ctx = applicationContext,
                plan = WidgetKit.WidgetRefreshPlan(targets = setOf(WidgetKit.WidgetTarget.EXAM), rescheduleTick = true),
                snap = snap,
                st = settings,
                grades = afterGrades,
            )
        }
        val newlyReleased = JxfwGradeCheck.diffNewlyReleasedGrades(beforeGrades, afterGrades, hadBaseline)
        if (newlyReleased.isNotEmpty()) {
            Notifications.postNewGrades(applicationContext, newlyReleased)
        }
        return Result.success()
    }

    companion object {
        const val WORK_NAME = "goke-jxfw-grade-check"
        internal const val KEY_GUARD_ENABLED = "jxfw_grade_check_worker_enabled"
        private const val MIN_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L
        private const val MAX_NETWORK_RETRIES = 2

        private val networkConstraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

        /** 跟随「教务已登录 && 考后自动查成绩开启」排/撤唯一 24h 周期任务（4h flex，NetworkType.CONNECTED + 非低电量，UPDATE），并通过偏好守卫跳过幂等重写。 */
        fun follow(
            context: Context,
            enabled: Boolean,
        ): Boolean {
            val sp = context.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
            if (sp.contains(KEY_GUARD_ENABLED) && sp.getBoolean(KEY_GUARD_ENABLED, false) == enabled) {
                return false
            }
            val wm = WorkManager.getInstance(context)
            if (enabled) {
                val req =
                    PeriodicWorkRequestBuilder<JxfwGradeCheckWorker>(24, TimeUnit.HOURS, 4, TimeUnit.HOURS)
                        .setConstraints(networkConstraints)
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                        .build()
                wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
            } else {
                wm.cancelUniqueWork(WORK_NAME)
            }
            sp.edit { putBoolean(KEY_GUARD_ENABLED, enabled) }
            return true
        }
    }
}
