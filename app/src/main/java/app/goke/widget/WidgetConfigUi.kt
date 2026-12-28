package app.goke.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import androidx.activity.ComponentActivity

/**
 * 从启动 Intent 中读取 [AppWidgetManager.EXTRA_APPWIDGET_ID]，先设置默认 [Activity.RESULT_CANCELED]；
 * 若 ID 无效则立即 [ComponentActivity.finish] 并返回 `null`。
 */
internal fun ComponentActivity.requireAppWidgetIdOrFinish(): Int? {
    val appWidgetId =
        intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

    setResult(
        Activity.RESULT_CANCELED,
        Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
    )
    if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
        finish()
        return null
    }
    return appWidgetId
}

/** 回传 [Activity.RESULT_OK] 与对应 [appWidgetId] 并关闭配置页。 */
internal fun ComponentActivity.finishWithWidgetResult(appWidgetId: Int) {
    setResult(
        Activity.RESULT_OK,
        Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
    )
    finish()
}
