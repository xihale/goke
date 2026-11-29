package app.goke

import androidx.work.testing.WorkManagerTestInitHelper

/** Robolectric 测试用 Application：在 GokeApp.onCreate 排周期同步前初始化 WorkManager 测试实例。 */
class SmokeTestApp : GokeApp() {
    override fun onCreate() {
        WorkManagerTestInitHelper.initializeTestWorkManager(this)
        super.onCreate()
    }
}
