package app.goke.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.FileProvider
import androidx.core.content.edit
import app.goke.DeepLinks
import app.goke.R
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import java.io.File
import java.time.LocalDateTime

/**
 * 「本周课表」桌面小组件：Canvas 渲染多尺寸周课表网格，支持 2×2 缩略图、5/7 日自适应、
 * 自定义壁纸与 `TimetableCardStyle` 同步，以及原生表头上一周/下一周/回本周切换。
 */
class WeeklyTimetableWidgetProvider : AppWidgetProvider() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        when (intent.action) {
            ACTION_PREV_WEEK, ACTION_NEXT_WEEK, ACTION_RESET_WEEK -> {
                val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
                val action = intent.action
                WidgetKit.runAfterRepoReady(this, context) { appCtx, snap, st ->
                    val currentOffset = readWeekOffset(appCtx, widgetId)
                    val rawNext =
                        when (action) {
                            ACTION_PREV_WEEK -> currentOffset - 1
                            ACTION_NEXT_WEEK -> currentOffset + 1
                            else -> 0
                        }
                    val clamped = clampWeekOffset(snap, rawNext, LocalDateTime.now())
                    writeWeekOffset(appCtx, widgetId, clamped)
                    val mgr = AppWidgetManager.getInstance(appCtx)
                    updateWidget(appCtx, mgr, widgetId, snap, st)
                }
                return
            }
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val ids = appWidgetIds.copyOf()
        WidgetKit.runAfterRepoReady(this, context) { appCtx, snap, st ->
            updateWidgets(appCtx, manager, ids, snap, st)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val optionsCopy = Bundle(newOptions)
        WidgetKit.runAsyncAfterRepoReady(this, context) { appCtx, snap, st ->
            val now = LocalDateTime.now()
            val offset = readWeekOffset(appCtx, appWidgetId)
            val launcherPkgs = resolveLauncherPackages(appCtx)
            appWidgetManager.updateAppWidget(
                appWidgetId,
                WidgetKit.buildResponsive(appCtx, optionsCopy) { size ->
                    build(
                        appCtx,
                        appWidgetId,
                        snap,
                        st,
                        now = now,
                        size = size,
                        weekOffset = offset,
                        launcherPkgs = launcherPkgs,
                    )
                },
            )
        }
    }

    override fun onDeleted(
        context: Context,
        appWidgetIds: IntArray,
    ) {
        super.onDeleted(context, appWidgetIds)
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit {
            for (id in appWidgetIds) {
                remove(offsetKey(id))
            }
        }
        for (id in appWidgetIds) {
            cleanupWidgetFiles(context, id)
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        cleanupWidgetFiles(context, widgetId = null)
        WidgetKit.syncTickAlarm(context, excludingProvider = WeeklyTimetableWidgetProvider::class.java)
    }

    companion object {
        internal const val PREFS_NAME = "goke_weekly_widget_prefs"
        internal const val ACTION_PREV_WEEK = "app.goke.widget.WEEKLY_PREV_WEEK"
        internal const val ACTION_NEXT_WEEK = "app.goke.widget.WEEKLY_NEXT_WEEK"
        internal const val ACTION_RESET_WEEK = "app.goke.widget.WEEKLY_RESET_WEEK"
        internal var onRenderForTest: ((widgetId: Int, weekOffset: Int) -> Unit)? = null
        internal var onResolveLauncherPackagesForTest: (() -> Unit)? = null

        private fun offsetKey(widgetId: Int): String = "week_offset_$widgetId"

        internal fun readWeekOffset(
            ctx: Context,
            widgetId: Int,
        ): Int = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(offsetKey(widgetId), 0)

        internal fun writeWeekOffset(
            ctx: Context,
            widgetId: Int,
            offset: Int,
        ) {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                if (offset == 0) {
                    remove(offsetKey(widgetId))
                } else {
                    putInt(offsetKey(widgetId), offset)
                }
            }
        }

        private fun clampWeekOffset(
            snap: Snapshot?,
            desiredOffset: Int,
            now: LocalDateTime,
        ): Int {
            val sem = snap?.live()?.currentSemester ?: return 0
            val maxWeek = sem.totalWeeks.coerceAtLeast(1)
            val baseWeek = WeeklyTimetableRenderer.resolveDisplayedWeek(sem, now.toLocalDate(), 0)
            val clampedWeek = (baseWeek + desiredOffset).coerceIn(1, maxWeek)
            return clampedWeek - baseWeek
        }

        private fun updateWidgets(
            ctx: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray,
            snap: Snapshot,
            st: Settings,
        ) {
            val now = LocalDateTime.now()
            if (appWidgetIds.isNotEmpty()) {
                val launcherPkgs = resolveLauncherPackages(ctx)
                for (id in appWidgetIds) {
                    updateWidget(ctx, manager, id, snap, st, now, launcherPkgs)
                }
            }
            WidgetKit.syncTickAlarm(ctx, snap, st, now)
        }

        private fun updateWidget(
            ctx: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            snap: Snapshot?,
            st: Settings,
            now: LocalDateTime = LocalDateTime.now(),
            launcherPkgs: Set<String> = resolveLauncherPackages(ctx),
        ) {
            val offset = readWeekOffset(ctx, widgetId)
            manager.updateAppWidget(
                widgetId,
                WidgetKit.buildResponsive(ctx, manager, widgetId) { size ->
                    build(
                        ctx,
                        widgetId,
                        snap,
                        st,
                        now = now,
                        size = size,
                        weekOffset = offset,
                        launcherPkgs = launcherPkgs,
                    )
                },
            )
        }

        fun refreshAll(
            ctx: Context,
            snap: Snapshot,
            st: Settings,
            rescheduleTick: Boolean = true,
            intradayTick: Boolean = false,
        ) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, WeeklyTimetableWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val now = LocalDateTime.now()
            val targetIds =
                if (intradayTick) {
                    ids.filter { readWeekOffset(ctx, it) == 0 }
                } else {
                    ids.toList()
                }
            if (targetIds.isNotEmpty()) {
                val launcherPkgs = resolveLauncherPackages(ctx)
                for (id in targetIds) {
                    updateWidget(ctx, mgr, id, snap, st, now, launcherPkgs)
                }
            }
            if (rescheduleTick) WidgetKit.syncTickAlarm(ctx, snap, st, now)
        }

        private fun weekActionIntent(
            ctx: Context,
            widgetId: Int,
            action: String,
            slotOffset: Int,
        ): PendingIntent =
            PendingIntent.getBroadcast(
                ctx,
                71000 + widgetId * 4 + slotOffset,
                Intent(ctx, WeeklyTimetableWidgetProvider::class.java)
                    .setAction(action)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        internal fun build(
            ctx: Context,
            widgetId: Int,
            snap: Snapshot?,
            st: Settings,
            now: LocalDateTime = LocalDateTime.now(),
            size: WidgetKit.SizeClass = WidgetKit.SizeClass(),
            weekOffset: Int = 0,
            launcherPkgs: Set<String> = resolveLauncherPackages(ctx),
        ): RemoteViews {
            val views = RemoteViews(ctx.packageName, R.layout.widget_weekly_timetable)
            onRenderForTest?.invoke(widgetId, weekOffset)
            val rendered = WeeklyTimetableRenderer.render(ctx, snap, st, size, now, weekOffset)
            val gridUri = saveWidgetBitmapUri(ctx, widgetId, size, rendered.bitmap, launcherPkgs)
            if (gridUri != null) {
                views.setImageViewUri(R.id.weekly_grid, gridUri)
                rendered.bitmap.recycle()
            } else {
                views.setImageViewBitmap(R.id.weekly_grid, rendered.bitmap)
            }

            val openTimetable = WidgetKit.mainActivityIntent(ctx, 70, DeepLinks.timetableUri())
            views.setOnClickPendingIntent(R.id.weekly_grid, openTimetable)
            views.setOnClickPendingIntent(R.id.widget_root, openTimetable)

            val showHeader = rendered.mode != WeeklyTimetableRenderer.LayoutMode.COMPACT_MINIMAP
            if (!showHeader) {
                views.setViewVisibility(R.id.weekly_header, View.GONE)
                return views
            }

            views.setViewVisibility(R.id.weekly_header, View.VISIBLE)
            val weekNum = rendered.displayedWeek
            if (weekNum != null) {
                views.setViewVisibility(R.id.weekly_week_badge, View.VISIBLE)
                views.setTextViewText(R.id.weekly_week_badge, ctx.getString(R.string.week_n, weekNum))
                views.setTextColor(R.id.weekly_week_badge, rendered.palette.headerAccent)
                views.setOnClickPendingIntent(
                    R.id.weekly_week_badge,
                    weekActionIntent(ctx, widgetId, ACTION_RESET_WEEK, 0),
                )

                val rangeText = rendered.dateRangeText
                if (rangeText != null) {
                    views.setViewVisibility(R.id.weekly_date_range, View.VISIBLE)
                    views.setTextViewText(R.id.weekly_date_range, rangeText)
                    views.setTextColor(R.id.weekly_date_range, rendered.palette.secondaryInk)
                } else {
                    views.setViewVisibility(R.id.weekly_date_range, View.GONE)
                }

                views.setViewVisibility(R.id.weekly_prev_btn, View.VISIBLE)
                views.setViewVisibility(R.id.weekly_next_btn, View.VISIBLE)
                views.setOnClickPendingIntent(
                    R.id.weekly_prev_btn,
                    weekActionIntent(ctx, widgetId, ACTION_PREV_WEEK, 1),
                )
                views.setOnClickPendingIntent(
                    R.id.weekly_next_btn,
                    weekActionIntent(ctx, widgetId, ACTION_NEXT_WEEK, 2),
                )
            } else {
                views.setViewVisibility(R.id.weekly_week_badge, View.VISIBLE)
                views.setTextViewText(R.id.weekly_week_badge, ctx.getString(R.string.widget_weekly_name))
                views.setTextColor(R.id.weekly_week_badge, rendered.palette.primaryInk)
                views.setOnClickPendingIntent(R.id.weekly_week_badge, openTimetable)
                views.setViewVisibility(R.id.weekly_date_range, View.GONE)
                views.setViewVisibility(R.id.weekly_prev_btn, View.GONE)
                views.setViewVisibility(R.id.weekly_next_btn, View.GONE)
            }
            return views
        }

        private val uriSeq =
            java.util.concurrent.atomic
                .AtomicLong(0L)

        private fun cleanupWidgetFiles(
            ctx: Context,
            widgetId: Int?,
        ) {
            runCatching {
                val dir = File(ctx.cacheDir, "widgets")
                if (!dir.exists()) return@runCatching
                val prefix = widgetId?.let { "weekly_${it}_" } ?: "weekly_"
                dir.listFiles()?.forEach { f ->
                    if (f.name.startsWith(prefix)) {
                        runCatching {
                            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                            ctx.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        f.delete()
                    }
                }
            }
        }

        internal fun resolveLauncherPackages(ctx: Context): Set<String> =
            runCatching {
                onResolveLauncherPackagesForTest?.invoke()
                val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                ctx.packageManager
                    .queryIntentActivities(homeIntent, 0)
                    .mapNotNull { it.activityInfo?.packageName }
                    .toSet()
            }.getOrDefault(emptySet())

        private fun saveWidgetBitmapUri(
            ctx: Context,
            widgetId: Int,
            size: WidgetKit.SizeClass,
            bitmap: Bitmap,
            launcherPkgs: Set<String>,
        ): android.net.Uri? =
            runCatching {
                val dir = File(ctx.cacheDir, "widgets").apply { mkdirs() }
                val prefix = "weekly_${widgetId}_"
                val nowMs = System.currentTimeMillis()
                dir.listFiles()?.forEach { f ->
                    // 避免并发刷新时删掉 Launcher 尚未异步解码完成的上一帧 PNG
                    if (f.name.startsWith(prefix) && nowMs - f.lastModified() > 10_000L) {
                        runCatching {
                            val oldUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                            ctx.revokeUriPermission(oldUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        f.delete()
                    }
                }
                val seq = uriSeq.incrementAndGet()
                val file = File(dir, "$prefix${size.widthDp}x${size.heightDp}_${nowMs}_$seq.png")
                file.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
                launcherPkgs.forEach { pkg ->
                    runCatching {
                        ctx.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                uri
            }.getOrNull()
    }
}
