package app.goke.widget

import android.content.Context
import androidx.core.content.edit

/** 按小组件实例（appWidgetId）持久化字符串偏好的共享存储助手。 */
internal class WidgetPrefsStore(
    private val prefsName: String,
    private val keyPrefix: String,
) {
    fun getString(
        ctx: Context,
        appWidgetId: Int,
    ): String? =
        ctx
            .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .getString(key(appWidgetId), null)

    /** 写入非空白字符串；传入 `null` 或空白字符串时移除该实例偏好。 */
    fun putString(
        ctx: Context,
        appWidgetId: Int,
        value: String?,
    ) {
        ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit {
            if (value.isNullOrBlank()) {
                remove(key(appWidgetId))
            } else {
                putString(key(appWidgetId), value)
            }
        }
    }

    fun delete(
        ctx: Context,
        appWidgetId: Int,
    ) {
        ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit {
            remove(key(appWidgetId))
        }
    }

    fun deleteAll(
        ctx: Context,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit {
            for (id in appWidgetIds) {
                remove(key(id))
            }
        }
    }

    internal fun key(appWidgetId: Int): String = "$keyPrefix$appWidgetId"
}
