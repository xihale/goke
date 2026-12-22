package app.goke.widget

import android.app.Activity
import android.os.Build

/** 无转场动画结束小组件跳板/悬浮 Activity，API 34+ 使用新转场 API，低版本回退旧接口。 */
internal fun Activity.finishWithoutTransition() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
        finish()
    } else {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
