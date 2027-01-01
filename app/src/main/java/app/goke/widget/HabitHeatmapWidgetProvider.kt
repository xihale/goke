package app.goke.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.RemoteViews
import app.goke.DeepLinks
import app.goke.R
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import java.time.LocalDate
import java.time.LocalDateTime

/** 「习惯热力图」桌面小组件：以紧凑色块矩阵展示近期全习惯打卡密度，点击直达习惯页。 */
class HabitHeatmapWidgetProvider : RepoWidgetProvider<HabitHeatmapWidgetProvider.Prepared>() {
    data class Prepared(
        val date: LocalDate,
        val launcherPkgs: Set<String>,
    )

    override fun prepare(
        appCtx: Context,
        snap: Snapshot,
        st: Settings,
        now: LocalDateTime,
    ): Prepared =
        Prepared(
            date = now.toLocalDate(),
            launcherPkgs = resolveLauncherPackages(appCtx),
        )

    override fun buildWidget(
        appCtx: Context,
        appWidgetId: Int,
        snap: Snapshot,
        st: Settings,
        now: LocalDateTime,
        size: WidgetKit.SizeClass,
        prepared: Prepared,
    ): RemoteViews =
        build(
            ctx = appCtx,
            snap = snap,
            st = st,
            date = prepared.date,
            size = size,
            widgetId = appWidgetId,
            launcherPkgs = prepared.launcherPkgs,
        )

    override fun onDeleted(
        context: Context,
        appWidgetIds: IntArray,
    ) {
        super.onDeleted(context, appWidgetIds)
        for (id in appWidgetIds) {
            WidgetBitmapCache.cleanupFiles(context, FILE_PREFIX, id)
        }
    }

    override fun onAllProvidersDisabled(context: Context) {
        WidgetBitmapCache.cleanupFiles(context, FILE_PREFIX, widgetId = null)
    }

    companion object {
        private const val REQUEST_CODE_OPEN_HABITS = 760
        private const val WEBP_QUALITY = 88
        internal const val FILE_PREFIX = "habit_heatmap"
        internal var onResolveLauncherPackagesForTest: (() -> Unit)? = null
        internal var onRenderedBitmapForTest: ((Bitmap) -> Unit)? = null
        internal var onBitmapRenderForTest: ((widgetId: Int, cacheHit: Boolean) -> Unit)? = null

        internal fun widgetCacheFileName(
            widgetId: Int,
            size: WidgetKit.SizeClass,
            visualStateHash: String,
        ): String = "${FILE_PREFIX}_${widgetId}_${size.widthDp}x${size.heightDp}_$visualStateHash.webp"

        internal fun resolveLauncherPackages(ctx: Context): Set<String> {
            onResolveLauncherPackagesForTest?.invoke()
            return WidgetBitmapCache.resolveLauncherPackages(ctx)
        }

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
            widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
            launcherPkgs: Set<String> = resolveLauncherPackages(ctx),
        ): RemoteViews {
            val plan = HabitHeatmapRenderer.prepare(ctx, snap, st, date, size)
            val views = RemoteViews(ctx.packageName, R.layout.widget_habit_heatmap)
            views.setTextViewText(R.id.widget_title, ctx.getString(R.string.widget_habit_heatmap_name))
            views.setTextViewText(
                R.id.widget_summary,
                ctx.getString(
                    R.string.widget_habit_heatmap_summary,
                    plan.heatmap.activeDays,
                    plan.heatmap.totalCompleted,
                ),
            )
            val cacheFileName = widgetCacheFileName(widgetId, size, plan.visualStateHash)
            val cachedUri =
                WidgetBitmapCache.findCachedBitmapUri(
                    ctx = ctx,
                    fileName = cacheFileName,
                    launcherPkgs = launcherPkgs,
                )
            if (cachedUri != null) {
                onBitmapRenderForTest?.invoke(widgetId, true)
                views.setImageViewUri(R.id.widget_heatmap_image, cachedUri)
            } else {
                onBitmapRenderForTest?.invoke(widgetId, false)
                val rendered = HabitHeatmapRenderer.render(plan)
                onRenderedBitmapForTest?.invoke(rendered.bitmap)
                val heatmapUri =
                    WidgetBitmapCache.saveBitmapUri(
                        ctx = ctx,
                        filePrefix = FILE_PREFIX,
                        widgetId = widgetId,
                        size = size,
                        bitmap = rendered.bitmap,
                        launcherPkgs = launcherPkgs,
                        compressFormat = WidgetBitmapCache.webpCompressFormat(),
                        compressQuality = WEBP_QUALITY,
                        fileName = cacheFileName,
                    )
                if (heatmapUri != null) {
                    views.setImageViewUri(R.id.widget_heatmap_image, heatmapUri)
                    rendered.bitmap.recycle()
                } else {
                    views.setImageViewBitmap(R.id.widget_heatmap_image, rendered.bitmap)
                }
            }
            val openHabits = WidgetKit.mainActivityIntent(ctx, REQUEST_CODE_OPEN_HABITS, DeepLinks.habitsUri())
            views.setOnClickPendingIntent(R.id.widget_root, openHabits)
            return views
        }
    }
}
