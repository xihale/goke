package app.goke.widget

import android.content.Context
import android.widget.RemoteViews
import app.goke.DeepLinks
import app.goke.R
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import java.time.LocalDate
import java.time.LocalDateTime

/** 「习惯热力图」桌面小组件：以紧凑色块矩阵展示近期全习惯打卡密度，点击直达习惯页。 */
class HabitHeatmapWidgetProvider : RepoWidgetProvider<LocalDate>() {
    override fun prepare(
        appCtx: Context,
        snap: Snapshot,
        st: Settings,
        now: LocalDateTime,
    ): LocalDate = now.toLocalDate()

    override fun buildWidget(
        appCtx: Context,
        appWidgetId: Int,
        snap: Snapshot,
        st: Settings,
        now: LocalDateTime,
        size: WidgetKit.SizeClass,
        prepared: LocalDate,
    ): RemoteViews = build(appCtx, snap, st, prepared, size)

    companion object {
        private const val REQUEST_CODE_OPEN_HABITS = 760

        fun refreshAll(
            ctx: Context,
            snap: Snapshot,
            st: Settings,
            rescheduleTick: Boolean = true,
        ) {
            HabitHeatmapWidgetProvider().refreshAll(ctx, snap, st, rescheduleTick)
        }

        internal fun build(
            ctx: Context,
            snap: Snapshot,
            st: Settings = Settings(),
            date: LocalDate = LocalDate.now(),
            size: WidgetKit.SizeClass = WidgetKit.SizeClass(),
        ): RemoteViews {
            val rendered = HabitHeatmapRenderer.render(ctx, snap, st, date, size)
            val views = RemoteViews(ctx.packageName, R.layout.widget_habit_heatmap)
            views.setTextViewText(R.id.widget_title, ctx.getString(R.string.widget_habit_heatmap_name))
            views.setTextViewText(
                R.id.widget_summary,
                ctx.getString(
                    R.string.widget_habit_heatmap_summary,
                    rendered.heatmap.activeDays,
                    rendered.heatmap.totalCompleted,
                ),
            )
            views.setImageViewBitmap(R.id.widget_heatmap_image, rendered.bitmap)
            val openHabits = WidgetKit.mainActivityIntent(ctx, REQUEST_CODE_OPEN_HABITS, DeepLinks.habitsUri())
            views.setOnClickPendingIntent(R.id.widget_root, openHabits)
            return views
        }
    }
}
