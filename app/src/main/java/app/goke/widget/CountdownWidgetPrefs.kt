package app.goke.widget

import android.content.Context
import androidx.core.content.edit

/** 里程碑倒数小组件按实例（appWidgetId）持久化的固定事件 ID 偏好；为空表示自动追踪最近里程碑。 */
object CountdownWidgetPrefs {
    private const val PREFS_NAME = "countdown_widget_prefs"
    private const val KEY_PREFIX = "event_id_"

    fun getEventId(
        ctx: Context,
        appWidgetId: Int,
    ): String? =
        ctx
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(key(appWidgetId), null)
            ?.takeIf { it.isNotBlank() }

    fun setEventId(
        ctx: Context,
        appWidgetId: Int,
        eventId: String?,
    ) {
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            if (eventId.isNullOrBlank()) {
                remove(key(appWidgetId))
            } else {
                putString(key(appWidgetId), eventId)
            }
        }
    }

    fun delete(
        ctx: Context,
        appWidgetId: Int,
    ) {
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            remove(key(appWidgetId))
        }
    }

    fun deleteAll(
        ctx: Context,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            for (id in appWidgetIds) {
                remove(key(id))
            }
        }
    }

    private fun key(appWidgetId: Int): String = "$KEY_PREFIX$appWidgetId"
}
