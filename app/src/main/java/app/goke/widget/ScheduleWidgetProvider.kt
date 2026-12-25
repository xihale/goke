package app.goke.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.net.toUri
import app.goke.DeepLinks
import app.goke.R
import app.goke.core.agenda.Agenda
import app.goke.core.agenda.CourseItem
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import app.goke.gokeApp
import app.goke.ui.EmptyPoetry
import app.goke.ui.hm
import app.goke.ui.monthDay
import app.goke.ui.monthDayWeekday
import java.time.LocalDateTime

/**
 * 「今日课表」小组件：清爽日期 + 周次表头，可滚动列出今天未结束的课；
 * 已下课直接隐藏，正在上的课按已过时长渐进置灰，支持自由缩放到任意网格尺寸。
 */
@Suppress("DEPRECATION")
class ScheduleWidgetProvider : AppWidgetProvider() {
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

    private fun updateWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        snap: Snapshot,
        st: Settings,
    ) {
        val now = LocalDateTime.now()
        val miniRows =
            lazy(LazyThreadSafetyMode.NONE) {
                buildRows(snap, st, now, seatSuffix = context.getString(R.string.widget_exam_seat_suffix))
            }
        for (id in appWidgetIds) {
            manager.updateAppWidget(
                id,
                WidgetKit.buildResponsive(context, manager, id) { size ->
                    build(context, id, snap, st, now = now, size = size, miniRows = miniRows)
                },
            )
        }
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.sched_list)
        WidgetKit.syncTickAlarm(context, snap, st)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val app = context.gokeApp
        val snap = if (app.repo.ready.value) app.repo.snapshot.value else null
        val st = app.settings.value
        val now = LocalDateTime.now()
        val miniRows =
            lazy(LazyThreadSafetyMode.NONE) {
                if (snap != null) {
                    buildRows(snap, st, now, seatSuffix = context.getString(R.string.widget_exam_seat_suffix))
                } else {
                    emptyList()
                }
            }
        appWidgetManager.updateAppWidget(
            appWidgetId,
            WidgetKit.buildResponsive(context, newOptions) { size ->
                build(context, appWidgetId, snap, st, now = now, size = size, miniRows = miniRows)
            },
        )
        appWidgetManager.notifyAppWidgetViewDataChanged(intArrayOf(appWidgetId), R.id.sched_list)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetKit.syncTickAlarm(context, excludingProvider = ScheduleWidgetProvider::class.java)
    }

    internal data class Row(
        val key: String,
        val courseId: String,
        val courseDate: String,
        val startPeriod: Int,
        val endPeriod: Int,
        val startTime: String,
        val endTime: String,
        val name: String,
        val room: String,
        val colorIndex: Int,
        val phase: WidgetKit.TimePhase,
        val progress: Float,
    )

    companion object {
        internal var onBuildRowsForTest: (() -> Unit)? = null

        fun refreshAll(
            ctx: Context,
            snap: Snapshot,
            st: Settings,
            rescheduleTick: Boolean = true,
        ) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, ScheduleWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val now = LocalDateTime.now()
            val miniRows =
                lazy(LazyThreadSafetyMode.NONE) {
                    buildRows(snap, st, now, seatSuffix = ctx.getString(R.string.widget_exam_seat_suffix))
                }
            for (id in ids) {
                mgr.updateAppWidget(
                    id,
                    WidgetKit.buildResponsive(ctx, mgr, id) { size ->
                        build(ctx, id, snap, st, now = now, size = size, miniRows = miniRows)
                    },
                )
            }
            mgr.notifyAppWidgetViewDataChanged(ids, R.id.sched_list)
            if (rescheduleTick) WidgetKit.syncTickAlarm(ctx, snap, st)
        }

        internal fun rows(
            ctx: Context,
            now: LocalDateTime = LocalDateTime.now(),
        ): List<Row> {
            val app = ctx.gokeApp
            if (!app.repo.ready.value) return emptyList()
            return buildRows(
                app.repo.snapshot.value,
                app.settings.value,
                now,
                seatSuffix = ctx.getString(R.string.widget_exam_seat_suffix),
            )
        }

        internal fun buildRows(
            snap: Snapshot,
            st: Settings,
            now: LocalDateTime = LocalDateTime.now(),
            seatSuffix: String = "",
        ): List<Row> {
            onBuildRowsForTest?.invoke()
            val today = now.toLocalDate()
            val live = snap.live()
            return Agenda
                .forDay(live, today, st.defaultBlockMinutes)
                .filterIsInstance<CourseItem>()
                .filter { it.occ.end.isAfter(now) }
                .map { item ->
                    val o = item.occ
                    val roomText =
                        if (o.course.isExam) {
                            JxfwSync.formatExamLocation(o.room, o.course.note, seatSuffix).orEmpty()
                        } else {
                            o.room.trim()
                        }
                    Row(
                        key = "s_${o.course.id}_${o.start}",
                        courseId = o.course.id,
                        courseDate = o.date.toString(),
                        startPeriod = o.startPeriod,
                        endPeriod = o.endPeriod,
                        startTime = o.start.hm(),
                        endTime = o.end.hm(),
                        name = o.course.name,
                        room = roomText,
                        colorIndex = o.course.colorIndex,
                        phase = WidgetKit.timePhase(o.start, o.end, now),
                        progress = WidgetKit.timeProgress(o.start, o.end, now),
                    )
                }
        }

        private fun buildMini(
            ctx: Context,
            widgetId: Int,
            snap: Snapshot?,
            st: Settings,
            now: LocalDateTime,
            size: WidgetKit.SizeClass,
            miniRows: Lazy<List<Row>>? = null,
        ): RemoteViews {
            val views = RemoteViews(ctx.packageName, R.layout.widget_schedule_mini)
            val openTimetable = WidgetKit.mainActivityIntent(ctx, 40, DeepLinks.timetableUri())
            views.setOnClickPendingIntent(R.id.widget_root, openTimetable)
            val rows =
                miniRows?.value
                    ?: if (snap != null) {
                        buildRows(snap, st, now, seatSuffix = ctx.getString(R.string.widget_exam_seat_suffix))
                    } else {
                        emptyList()
                    }
            val first = rows.firstOrNull()
            WidgetKit.applyMiniPadding(ctx, views, size, ultraCompactVerticalDp = 6)

            if (first == null) {
                views.setViewVisibility(R.id.sched_mini_bar, View.GONE)
                views.setViewVisibility(R.id.sched_mini_time_col, View.GONE)
                views.setViewVisibility(R.id.sched_mini_body, View.GONE)
                views.setViewVisibility(R.id.sched_mini_more, View.GONE)
                views.setViewVisibility(R.id.sched_mini_empty, View.VISIBLE)
                views.setTextViewText(
                    R.id.sched_mini_empty,
                    if (snap == null) "" else EmptyPoetry.pick(ctx, EmptyPoetry.Kind.SCHEDULE, size.poetryTier(), now.toLocalDate(), multiline = size.isTallSingleRow),
                )
                views.setTextViewTextSize(
                    R.id.sched_mini_empty,
                    TypedValue.COMPLEX_UNIT_SP,
                    when {
                        size.ultraCompactWidth -> 11.5f
                        size.isTallSingleRow -> 14.5f
                        else -> 13f
                    },
                )
                views.setInt(R.id.sched_mini_empty, "setMaxLines", if (size.isTallSingleRow) 3 else 2)
                views.setOnClickPendingIntent(R.id.sched_mini_empty, openTimetable)
                return views
            }

            views.setViewVisibility(R.id.sched_mini_empty, View.GONE)
            views.setViewVisibility(R.id.sched_mini_body, View.VISIBLE)
            views.setViewVisibility(R.id.sched_mini_bar, if (size.compactWidth) View.GONE else View.VISIBLE)
            views.setViewVisibility(R.id.sched_mini_time_col, if (size.compactWidth) View.GONE else View.VISIBLE)
            views.setInt(R.id.sched_mini_bar, "setColorFilter", WidgetKit.courseFg(ctx, first.colorIndex))
            if (!size.compactWidth) {
                views.setTextViewText(R.id.sched_mini_start, first.startTime)
                views.setTextViewText(R.id.sched_mini_end, first.endTime)
                views.setTextViewTextSize(R.id.sched_mini_start, TypedValue.COMPLEX_UNIT_SP, if (size.isTallSingleRow) 15.5f else 14f)
                views.setTextViewTextSize(R.id.sched_mini_end, TypedValue.COMPLEX_UNIT_SP, if (size.isTallSingleRow) 11.5f else 10f)
            }

            views.setTextViewText(R.id.sched_mini_title, first.name)
            views.setTextViewTextSize(
                R.id.sched_mini_title,
                TypedValue.COMPLEX_UNIT_SP,
                when {
                    size.ultraCompactWidth -> 12.5f
                    size.isTallSingleRow -> if (size.compactWidth) 14.5f else 16.5f
                    else -> 14.5f
                },
            )
            views.setInt(R.id.sched_mini_title, "setMaxLines", if (size.ultraCompactWidth || size.isTallSingleRow) 2 else 1)

            val timeRange = "${first.startTime}–${first.endTime}"
            val subText =
                when {
                    size.ultraCompactWidth -> timeRange
                    size.compactWidth -> listOfNotNull(first.room.ifBlank { null }, timeRange).joinToString(" · ")
                    else -> first.room.ifBlank { null }
                }
            if (subText != null) {
                views.setViewVisibility(R.id.sched_mini_sub, View.VISIBLE)
                views.setTextViewText(R.id.sched_mini_sub, subText)
                views.setTextViewTextSize(
                    R.id.sched_mini_sub,
                    TypedValue.COMPLEX_UNIT_SP,
                    when {
                        size.ultraCompactWidth -> 10f
                        size.isTallSingleRow -> if (size.compactWidth) 11.5f else 13f
                        else -> 11.5f
                    },
                )
                views.setInt(R.id.sched_mini_sub, "setMaxLines", if (size.isTallSingleRow) 2 else 1)
            } else {
                views.setViewVisibility(R.id.sched_mini_sub, View.GONE)
            }

            WidgetKit.bindMoreButton(
                ctx = ctx,
                views = views,
                viewId = R.id.sched_mini_more,
                moreCount = (rows.size - 1).coerceAtLeast(0),
                size = size,
                requestCode = 40000 + widgetId,
                kind = WidgetListKind.SCHEDULE,
                widgetId = widgetId,
            )

            if (first.phase == WidgetKit.TimePhase.ONGOING) {
                views.setViewVisibility(R.id.sched_mini_progress, View.VISIBLE)
                views.setProgressBar(R.id.sched_mini_progress, WidgetKit.PROGRESS_MAX, WidgetKit.progressPermille(first.progress), false)
            } else {
                views.setViewVisibility(R.id.sched_mini_progress, View.GONE)
            }

            val openCourse =
                WidgetKit.overlayIntent(
                    ctx,
                    450 + widgetId,
                    WidgetOverlayActivity.courseIntent(ctx, first.courseId, first.courseDate, first.startPeriod, first.endPeriod),
                )
            views.setOnClickPendingIntent(R.id.sched_mini_body, openCourse)
            views.setOnClickPendingIntent(R.id.sched_mini_time_col, openCourse)
            return views
        }

        internal fun build(
            ctx: Context,
            widgetId: Int,
            snap: Snapshot?,
            st: Settings,
            now: LocalDateTime = LocalDateTime.now(),
            size: WidgetKit.SizeClass = WidgetKit.SizeClass(),
            miniRows: Lazy<List<Row>>? = null,
        ): RemoteViews {
            if (size.isMini) return buildMini(ctx, widgetId, snap, st, now, size, miniRows)
            val views = RemoteViews(ctx.packageName, R.layout.widget_schedule)
            val today = now.toLocalDate()
            val live = snap?.live()
            views.setTextViewText(R.id.sched_title, if (size.compactWidth) ctx.monthDay(today) else ctx.monthDayWeekday(today))
            views.setTextViewTextSize(R.id.sched_title, TypedValue.COMPLEX_UNIT_SP, if (size.compactWidth) 14f else 15f)
            views.setViewPadding(
                R.id.sched_header,
                WidgetKit.dp(ctx, if (size.compactWidth) 12 else 16),
                0,
                WidgetKit.dp(ctx, if (size.compactWidth) 10 else 12),
                WidgetKit.dp(ctx, 6),
            )
            val weekBadge = WidgetKit.weekBadge(ctx, live?.currentSemester, today)
            if (!size.compactWidth && weekBadge != null) {
                views.setViewVisibility(R.id.sched_week, View.VISIBLE)
                views.setTextViewText(R.id.sched_week, weekBadge)
            } else {
                views.setViewVisibility(R.id.sched_week, View.GONE)
            }

            views.setTextViewText(
                R.id.sched_empty,
                if (snap == null) "" else EmptyPoetry.pick(ctx, EmptyPoetry.Kind.SCHEDULE, size.poetryTier(), today, multiline = true),
            )
            views.setRemoteAdapter(
                R.id.sched_list,
                Intent(ctx, ScheduleWidgetService::class.java)
                    .setData("goke://widget/schedule/$widgetId?compact=${size.compactWidth}".toUri()),
            )
            views.setEmptyView(R.id.sched_list, R.id.sched_empty)
            views.setPendingIntentTemplate(
                R.id.sched_list,
                PendingIntent.getActivity(
                    ctx,
                    400 + widgetId,
                    Intent(ctx, WidgetActionActivity::class.java),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )

            val openTimetable = WidgetKit.mainActivityIntent(ctx, 40, DeepLinks.timetableUri())
            views.setOnClickPendingIntent(R.id.sched_header, openTimetable)
            views.setOnClickPendingIntent(R.id.sched_empty, openTimetable)
            views.setOnClickPendingIntent(R.id.widget_root, openTimetable)
            return views
        }
    }
}
