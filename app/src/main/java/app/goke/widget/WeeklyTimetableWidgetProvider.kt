package app.goke.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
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
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        WidgetKit.invalidateActiveWidgetsCache()
        val ids = appWidgetIds.copyOf()
        WidgetKit.runAsyncAfterRepoReady(this, context) { appCtx, snap, st ->
            updateWidgets(appCtx, manager, ids, snap, st)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        WidgetKit.onOptionsChangedAfterRepoReady(
            receiver = this,
            ctx = context,
            manager = appWidgetManager,
            appWidgetId = appWidgetId,
            newOptions = newOptions,
            prepare = { appCtx, _, _, _ ->
                readWeekOffset(appCtx, appWidgetId) to resolveLauncherPackages(appCtx)
            },
            build = { appCtx, snap, st, now, size, (offset, launcherPkgs) ->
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
        WidgetKit.onProviderDisabled(context, WeeklyTimetableWidgetProvider::class.java)
    }

    companion object {
        internal const val PREFS_NAME = "goke_weekly_widget_prefs"
        internal const val ACTION_PREV_WEEK = "app.goke.widget.WEEKLY_PREV_WEEK"
        internal const val ACTION_NEXT_WEEK = "app.goke.widget.WEEKLY_NEXT_WEEK"
        internal const val ACTION_RESET_WEEK = "app.goke.widget.WEEKLY_RESET_WEEK"
        private const val WEBP_QUALITY = 88
        private const val FILE_CLEANUP_GRACE_MS = 10_000L
        internal var onRenderForTest: ((widgetId: Int, weekOffset: Int) -> Unit)? = null
        internal var onBitmapRenderForTest: ((widgetId: Int, cacheHit: Boolean) -> Unit)? = null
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

        internal fun clampWeekOffset(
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

        internal fun updateWidget(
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
                Intent(ctx, WidgetActionReceiver::class.java)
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
            val plan = WeeklyTimetableRenderer.prepare(ctx, snap, st, size, now, weekOffset)
            val cachedUri = findCachedWidgetBitmapUri(ctx, widgetId, size, plan.visualStateHash, launcherPkgs)
            if (cachedUri != null) {
                onBitmapRenderForTest?.invoke(widgetId, true)
                views.setImageViewUri(R.id.weekly_grid, cachedUri)
            } else {
                onBitmapRenderForTest?.invoke(widgetId, false)
                val rendered = WeeklyTimetableRenderer.render(ctx, plan, now, st)
                val gridUri = saveWidgetBitmapUri(ctx, widgetId, size, plan.visualStateHash, rendered.bitmap, launcherPkgs)
                if (gridUri != null) {
                    views.setImageViewUri(R.id.weekly_grid, gridUri)
                    rendered.bitmap.recycle()
                } else {
                    views.setImageViewBitmap(R.id.weekly_grid, rendered.bitmap)
                }
            }

            val openTimetable = WidgetKit.mainActivityIntent(ctx, 70, DeepLinks.timetableUri())
            views.setOnClickPendingIntent(R.id.weekly_grid, openTimetable)
            views.setOnClickPendingIntent(R.id.widget_root, openTimetable)

            val showHeader = plan.mode != WeeklyTimetableRenderer.LayoutMode.COMPACT_MINIMAP
            if (!showHeader) {
                views.setViewVisibility(R.id.weekly_header, View.GONE)
                return views
            }

            views.setViewVisibility(R.id.weekly_header, View.VISIBLE)
            val weekNum = plan.displayedWeek
            if (weekNum != null) {
                views.setViewVisibility(R.id.weekly_week_badge, View.VISIBLE)
                views.setTextViewText(R.id.weekly_week_badge, ctx.getString(R.string.week_n, weekNum))
                views.setTextColor(R.id.weekly_week_badge, plan.palette.headerAccent)
                views.setOnClickPendingIntent(
                    R.id.weekly_week_badge,
                    weekActionIntent(ctx, widgetId, ACTION_RESET_WEEK, 0),
                )

                val rangeText = plan.dateRangeText
                if (rangeText != null) {
                    views.setViewVisibility(R.id.weekly_date_range, View.VISIBLE)
                    views.setTextViewText(R.id.weekly_date_range, rangeText)
                    views.setTextColor(R.id.weekly_date_range, plan.palette.secondaryInk)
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
                views.setTextColor(R.id.weekly_week_badge, plan.palette.primaryInk)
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

        private fun webpCompressFormat(): Bitmap.CompressFormat =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }

        internal fun widgetCacheFileName(
            widgetId: Int,
            size: WidgetKit.SizeClass,
            visualStateHash: String,
        ): String = "weekly_${widgetId}_${size.widthDp}x${size.heightDp}_$visualStateHash.webp"

        private fun grantLauncherReadPermissions(
            ctx: Context,
            uri: Uri,
            launcherPkgs: Set<String>,
        ) {
            launcherPkgs.forEach { pkg ->
                runCatching {
                    ctx.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
        }

        private fun findCachedWidgetBitmapUri(
            ctx: Context,
            widgetId: Int,
            size: WidgetKit.SizeClass,
            visualStateHash: String,
            launcherPkgs: Set<String>,
        ): Uri? =
            runCatching {
                val dir = File(ctx.cacheDir, "widgets")
                val file = File(dir, widgetCacheFileName(widgetId, size, visualStateHash))
                if (!file.isFile || file.length() <= 0L) return@runCatching null
                runCatching { file.setLastModified(System.currentTimeMillis()) }
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
                grantLauncherReadPermissions(ctx, uri, launcherPkgs)
                uri
            }.getOrNull()

        private fun saveWidgetBitmapUri(
            ctx: Context,
            widgetId: Int,
            size: WidgetKit.SizeClass,
            visualStateHash: String,
            bitmap: Bitmap,
            launcherPkgs: Set<String>,
        ): Uri? =
            runCatching {
                val dir = File(ctx.cacheDir, "widgets").apply { mkdirs() }
                val prefix = "weekly_${widgetId}_"
                val nowMs = System.currentTimeMillis()
                val targetName = widgetCacheFileName(widgetId, size, visualStateHash)
                dir.listFiles()?.forEach { f ->
                    // 避免并发刷新时删掉 Launcher 尚未异步解码完成的上一帧图片，同时清理历史 .png / .webp 文件
                    if (f.name.startsWith(prefix) && f.name != targetName && nowMs - f.lastModified() > FILE_CLEANUP_GRACE_MS) {
                        runCatching {
                            val oldUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                            ctx.revokeUriPermission(oldUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        f.delete()
                    }
                }
                val seq = uriSeq.incrementAndGet()
                val targetFile = File(dir, targetName)
                val tempFile = File(dir, "${prefix}tmp_${nowMs}_$seq.webp")
                val compressed =
                    try {
                        tempFile.outputStream().use { out ->
                            bitmap.compress(webpCompressFormat(), WEBP_QUALITY, out)
                        }
                    } catch (t: Throwable) {
                        tempFile.delete()
                        throw t
                    }
                if (!compressed || tempFile.length() <= 0L) {
                    tempFile.delete()
                    return@runCatching null
                }
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", targetFile)
                grantLauncherReadPermissions(ctx, uri, launcherPkgs)
                uri
            }.getOrNull()
    }
}
