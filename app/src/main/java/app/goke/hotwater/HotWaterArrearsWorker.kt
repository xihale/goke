package app.goke.hotwater

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.goke.gokeApp
import app.goke.sync.PeriodicSync

/**
 * 周期性热水欠费检查 Worker：联网状态下每 6 小时检查一次欠费并在超阈值时自动生成待办。
 */
class HotWaterArrearsWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.gokeApp
        val hw = app.hotWater
        hw.ensureHydrated()
        val snap = hw.state.value
        if (!snap.isBound || !snap.config.arrearsTodoEnabled) {
            return Result.success()
        }
        val res = hw.refreshBalanceAndCheckArrears()
        return if (res.ok) {
            Result.success()
        } else if (res.errorCode == HotWaterErrorCode.NETWORK_ERROR && runAttemptCount < MAX_NETWORK_RETRIES) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        const val WORK_NAME = "goke-hotwater-arrears"
        internal const val KEY_GUARD_ENABLED = "hotwater_arrears_worker_enabled"
        private const val MAX_NETWORK_RETRIES = 2

        /** 跟随「已绑定 && 欠费自动待办开启」排/撤唯一周期任务（6h 周期、1h flex，NetworkType.CONNECTED + 非低电量，UPDATE），并通过偏好守卫跳过幂等重写。 */
        fun follow(
            context: Context,
            enabled: Boolean,
        ): Boolean =
            PeriodicSync.followPeriodicWork<HotWaterArrearsWorker>(
                context = context,
                enabled = enabled,
                workName = WORK_NAME,
                guardKey = KEY_GUARD_ENABLED,
                repeatInterval = 6,
                flexInterval = 1,
            )
    }
}
