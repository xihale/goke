package app.goke.widget

import android.content.Context
import app.goke.core.todo.TodoWidgetRange

/** 待办小组件按实例（appWidgetId）持久化的显示范围偏好。 */
object TodoWidgetPrefs {
    private const val PREFS_NAME = "todo_widget_prefs"
    private const val KEY_PREFIX = "range_"

    fun getRange(
        ctx: Context,
        appWidgetId: Int,
    ): TodoWidgetRange {
        val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(key(appWidgetId), null)
        return raw?.let { runCatching { TodoWidgetRange.valueOf(it) }.getOrNull() } ?: TodoWidgetRange.TODAY
    }

    fun setRange(
        ctx: Context,
        appWidgetId: Int,
        range: TodoWidgetRange,
    ) {
        ctx
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key(appWidgetId), range.name)
            .apply()
    }

    fun delete(
        ctx: Context,
        appWidgetId: Int,
    ) {
        ctx
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(key(appWidgetId))
            .apply()
    }

    fun deleteAll(
        ctx: Context,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        val editor = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        for (id in appWidgetIds) {
            editor.remove(key(id))
        }
        editor.apply()
    }

    private fun key(appWidgetId: Int): String = "$KEY_PREFIX$appWidgetId"
}
