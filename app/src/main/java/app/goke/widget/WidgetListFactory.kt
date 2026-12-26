package app.goke.widget

import android.content.Context
import android.widget.RemoteViews
import android.widget.RemoteViewsService

/** 通用桌面小组件列表 `RemoteViewsFactory`：封装数据刷新、稳定 ID 哈希与越界兜底视图。 */
internal class WidgetListFactory<T>(
    private val ctx: Context,
    private val fallbackLayoutRes: Int,
    private val viewTypeCount: Int = 1,
    private val loadRows: () -> List<T>,
    private val stableKey: (T) -> Any,
    private val renderItem: (T) -> RemoteViews,
) : RemoteViewsService.RemoteViewsFactory {
    private var rows: List<T> = emptyList()

    override fun onCreate() {}

    override fun onDataSetChanged() {
        rows = loadRows()
    }

    override fun onDestroy() {}

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val row = rows.getOrNull(position) ?: return RemoteViews(ctx.packageName, fallbackLayoutRes)
        return renderItem(row)
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = viewTypeCount

    override fun getItemId(position: Int): Long =
        rows
            .getOrNull(position)
            ?.let(stableKey)
            ?.hashCode()
            ?.toLong() ?: position.toLong()

    override fun hasStableIds(): Boolean = true
}
