package app.goke.widget

import android.content.Context

/** 里程碑倒数小组件按实例（appWidgetId）持久化的固定事件 ID 偏好；为空表示自动追踪最近里程碑。 */
object CountdownWidgetPrefs {
    private const val PREFS_NAME = "countdown_widget_prefs"
    private const val KEY_PREFIX = "event_id_"
    private val store = WidgetPrefsStore(prefsName = PREFS_NAME, keyPrefix = KEY_PREFIX)

    fun getEventId(
        ctx: Context,
        appWidgetId: Int,
    ): String? = store.getString(ctx, appWidgetId)?.takeIf { it.isNotBlank() }

    fun setEventId(
        ctx: Context,
        appWidgetId: Int,
        eventId: String?,
    ) = store.putString(ctx, appWidgetId, eventId)

    fun delete(
        ctx: Context,
        appWidgetId: Int,
    ) = store.delete(ctx, appWidgetId)

    fun deleteAll(
        ctx: Context,
        appWidgetIds: IntArray,
    ) = store.deleteAll(ctx, appWidgetIds)
}
