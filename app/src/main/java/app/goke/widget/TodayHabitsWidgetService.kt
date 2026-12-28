package app.goke.widget

import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import app.goke.DeepLinks
import app.goke.R

/** 「今日习惯」小组件的列表数据源。 */
class TodayHabitsWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val ctx = applicationContext
        val compact = intent.data?.getBooleanQueryParameter("compact", false) == true
        return WidgetListFactory(
            ctx = ctx,
            fallbackLayoutRes = R.layout.widget_habit_today_item,
            viewTypeCount = 1,
            loadRows = { TodayHabitsWidgetProvider.rows(ctx) },
            stableKey = { it.habitId },
            renderItem = { itemView(ctx, it, compact = compact) },
        )
    }

    companion object {
        internal fun itemView(
            ctx: Context,
            row: TodayHabitsWidgetProvider.Row,
            compact: Boolean = false,
        ): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_habit_today_item)
            v.setTextViewText(R.id.item_title, row.name)
            v.setTextViewTextSize(R.id.item_title, TypedValue.COMPLEX_UNIT_SP, if (compact) 13f else 14f)
            v.setTextViewText(R.id.item_meta, row.meta)

            val (_, accentFg) = WidgetKit.courseColors(ctx, row.colorIndex, customColor = row.customColor)
            val muted = ctx.getColor(R.color.widget_muted)
            val textColor =
                if (row.achieved || row.skipped) {
                    muted
                } else {
                    ctx.getColor(R.color.widget_text)
                }
            v.setTextColor(R.id.item_title, textColor)
            v.setInt(R.id.item_check, "setColorFilter", if (row.skipped) muted else accentFg)
            v.setFloat(R.id.item_check, "setAlpha", if (row.achieved) 1f else 0.72f)

            val checkInIntent =
                Intent()
                    .putExtra(TodoWidgetProvider.EXTRA_OP, TodayHabitsWidgetProvider.OP_HABIT_CHECK_IN)
                    .putExtra(TodayHabitsWidgetProvider.EXTRA_HABIT_ID, row.habitId)
            v.setOnClickFillInIntent(R.id.item_check, checkInIntent)

            val openDetailIntent =
                Intent().putExtra(
                    TodoWidgetProvider.EXTRA_URI,
                    DeepLinks.habitDetailUri(row.habitId).toString(),
                )
            v.setOnClickFillInIntent(R.id.item_root, openDetailIntent)
            v.setOnClickFillInIntent(R.id.item_body, openDetailIntent)
            v.setOnClickFillInIntent(R.id.item_title, openDetailIntent)
            v.setOnClickFillInIntent(R.id.item_meta, openDetailIntent)
            return v
        }
    }
}
