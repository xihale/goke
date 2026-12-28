package app.goke.widget

import android.content.Context
import app.goke.core.todo.TodoWidgetRange

/** 待办小组件按实例（appWidgetId）持久化的显示范围偏好。 */
object TodoWidgetPrefs {
    private const val PREFS_NAME = "todo_widget_prefs"
    private const val KEY_PREFIX = "range_"
    private val store = WidgetPrefsStore(prefsName = PREFS_NAME, keyPrefix = KEY_PREFIX)

    fun getRange(
        ctx: Context,
        appWidgetId: Int,
    ): TodoWidgetRange {
        val raw = store.getString(ctx, appWidgetId)
        return raw?.let { runCatching { TodoWidgetRange.valueOf(it) }.getOrNull() } ?: TodoWidgetRange.TODAY
    }

    fun setRange(
        ctx: Context,
        appWidgetId: Int,
        range: TodoWidgetRange,
    ) = store.putString(ctx, appWidgetId, range.name)

    fun delete(
        ctx: Context,
        appWidgetId: Int,
    ) = store.delete(ctx, appWidgetId)

    fun deleteAll(
        ctx: Context,
        appWidgetIds: IntArray,
    ) = store.deleteAll(ctx, appWidgetIds)
}
