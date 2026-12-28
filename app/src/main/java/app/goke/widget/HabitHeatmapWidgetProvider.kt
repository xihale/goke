package app.goke.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import android.widget.RemoteViews
import app.goke.DeepLinks
import app.goke.R
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import java.time.LocalDate
import java.time.LocalDateTime

/** 「习惯热力图」桌面小组件：以紧凑色块矩阵展示近期全习惯打卡密度，点击直达习惯页。 */
class HabitHeatmapWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        WidgetKit.onUpdateAfterRepoReady(
            receiver = this,
            ctx = context,
            manager = manager,
            appWidgetIds = appWidgetIds,
            prepare = { _, _, _, _ -> Unit },
            build = { appCtx, _, snap, st, now, size, _ ->
                build(appCtx, snap, st, now.toLocalDate(), size)
            },
        )
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val optionsCopy = Bundle(newOptions)
        WidgetKit.runAsyncAfterRepoReady(this, context) { appCtx, snap, st ->
            val today = LocalDate.now()
            appWidgetManager.updateAppWidget(
                appWidgetId,
                WidgetKit.buildResponsive(appCtx, optionsCopy) { s ->
                    build(appCtx, snap, st, today, s)
                },
            )
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetKit.onProviderDisabled(context, HabitHeatmapWidgetProvider::class.java)
    }

    companion object {
        private const val REQUEST_CODE_OPEN_HABITS = 760

        fun refreshAll(
            ctx: Context,
            snap: Snapshot,
            st: Settings,
            rescheduleTick: Boolean = true,
        ) {
            WidgetKit.refreshAllRepoWidgets(
                ctx = ctx,
                providerClass = HabitHeatmapWidgetProvider::class.java,
                snap = snap,
                st = st,
                rescheduleTick = rescheduleTick,
                prepare = { now: LocalDateTime -> now.toLocalDate() },
                build = { _, _, size, date ->
                    build(ctx, snap, st, date, size)
                },
            )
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
