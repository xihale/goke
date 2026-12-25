package app.goke.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import app.goke.DeepLinks
import app.goke.GokeApp
import app.goke.R
import app.goke.core.agenda.ExamEntry
import app.goke.core.agenda.ExamSchedule
import app.goke.core.agenda.ExamScheduleState
import app.goke.core.agenda.ExamStatus
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import app.goke.gokeApp
import app.goke.ui.hm
import app.goke.ui.weekdayFull
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 「考试倒计时」响应式桌面小组件：展示下场考试倒计时、时间、考场与座位号，宽卡片同时展示后续两场待考。 */
class ExamWidgetProvider : AppWidgetProvider() {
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
        val grades = readCachedGrades(context)
        if (appWidgetIds.isNotEmpty()) {
            val now = LocalDateTime.now()
            val state = pickState(context, snap, st, now, grades)
            for (id in appWidgetIds) {
                manager.updateAppWidget(
                    id,
                    WidgetKit.buildResponsive(context, manager, id) { size ->
                        build(context, snap, st, now = now, size = size, grades = grades, precomputedState = state)
                    },
                )
            }
        }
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
        val grades = readCachedGrades(context)
        val now = LocalDateTime.now()
        val state = pickState(context, snap, st, now, grades)
        appWidgetManager.updateAppWidget(
            appWidgetId,
            WidgetKit.buildResponsive(context, newOptions) { size ->
                build(context, snap, st, now = now, size = size, grades = grades, precomputedState = state)
            },
        )
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetKit.syncTickAlarm(context, excludingProvider = ExamWidgetProvider::class.java)
    }

    companion object {
        private const val RC_OPEN_EXAMS = 601
        private val SHORT_DATE = DateTimeFormatter.ofPattern("MM/dd")

        private fun readCachedGrades(ctx: Context): List<JxfwGrade> {
            val app = ctx.applicationContext as? GokeApp ?: return emptyList()
            runCatching { app.jxfw.hydrateGrades() }
            return app.jxfw.gradesState.value.grades
        }

        fun refreshAll(
            ctx: Context,
            snap: Snapshot,
            st: Settings,
            rescheduleTick: Boolean = true,
        ) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, ExamWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val now = LocalDateTime.now()
            val grades = readCachedGrades(ctx)
            val state = pickState(ctx, snap, st, now, grades)
            for (id in ids) {
                mgr.updateAppWidget(
                    id,
                    WidgetKit.buildResponsive(ctx, mgr, id) { size ->
                        build(ctx, snap, st, now = now, size = size, grades = grades, precomputedState = state)
                    },
                )
            }
            if (rescheduleTick) WidgetKit.syncTickAlarm(ctx, snap, st)
        }

        internal fun pickState(
            ctx: Context,
            snap: Snapshot?,
            st: Settings,
            now: LocalDateTime,
            grades: List<JxfwGrade> = emptyList(),
        ): ExamScheduleState {
            if (snap == null) return ExamScheduleState()
            return ExamSchedule.build(
                snap = snap,
                now = now,
                grades = grades,
                manualDeferredKeys = st.deferredExamKeys,
                dismissedAutoDeferredKeys = st.dismissedAutoDeferredExamKeys,
                fallbackBadge = ctx.getString(R.string.sync_diff_exam_tag),
            )
        }

        internal fun isUrgent(
            entry: ExamEntry,
            now: LocalDateTime,
        ): Boolean = entry.status == ExamStatus.IN_PROGRESS || ExamSchedule.daysUntil(now, entry.start) <= 0L

        internal fun countdownLabel(
            ctx: Context,
            entry: ExamEntry,
            now: LocalDateTime,
        ): String {
            if (entry.status == ExamStatus.IN_PROGRESS) {
                return ctx.getString(R.string.exams_status_in_progress)
            }
            val days = ExamSchedule.daysUntil(now, entry.start)
            return when {
                days <= 0L -> ctx.getString(R.string.exams_countdown_today)
                days == 1L -> ctx.getString(R.string.exams_countdown_tomorrow)
                else -> ctx.getString(R.string.exams_countdown_days, days.toInt())
            }
        }

        internal fun formatVenue(
            ctx: Context,
            entry: ExamEntry,
        ): String? =
            JxfwSync.formatExamLocation(
                entry.room,
                entry.note,
                ctx.getString(R.string.widget_exam_seat_suffix),
            )

        internal fun formatWideHeroMeta(
            ctx: Context,
            entry: ExamEntry,
        ): String {
            val date = entry.start.format(SHORT_DATE)
            val weekday = ctx.weekdayFull(entry.start.dayOfWeek.value)
            val timeRange =
                if (entry.end.isAfter(entry.start)) {
                    "${entry.start.hm()}–${entry.end.hm()}"
                } else {
                    entry.start.hm()
                }
            val venue = formatVenue(ctx, entry)
            return listOfNotNull(
                entry.badge.takeIf { it.isNotBlank() },
                "$date $weekday $timeRange",
                venue,
            ).joinToString(" · ")
        }

        internal fun formatCompactMeta(entry: ExamEntry): String {
            val dateTime = "${entry.start.format(SHORT_DATE)} ${entry.start.hm()}"
            return listOfNotNull(
                entry.badge.takeIf { it.isNotBlank() },
                dateTime,
            ).joinToString(" · ")
        }

        internal fun formatFollowingSub(
            ctx: Context,
            entry: ExamEntry,
        ): String {
            val date = entry.start.format(SHORT_DATE)
            val venue = formatVenue(ctx, entry)
            return listOfNotNull(date, venue).joinToString(" · ")
        }

        internal fun build(
            ctx: Context,
            snap: Snapshot?,
            st: Settings,
            now: LocalDateTime = LocalDateTime.now(),
            size: WidgetKit.SizeClass = WidgetKit.SizeClass(),
            grades: List<JxfwGrade> = emptyList(),
            precomputedState: ExamScheduleState? = null,
        ): RemoteViews {
            val state = precomputedState ?: pickState(ctx, snap, st, now, grades)
            val (accentColor, urgentColor) = WidgetKit.widgetAccentColors(ctx, st)
            val views =
                if (size.compactWidth) {
                    buildCompact(ctx, state, now, size, accentColor, urgentColor)
                } else {
                    buildWide(ctx, state, now, size, accentColor, urgentColor)
                }
            views.setOnClickPendingIntent(
                R.id.widget_root,
                WidgetKit.mainActivityIntent(ctx, RC_OPEN_EXAMS, DeepLinks.examsUri()),
            )
            return views
        }

        private fun buildCompact(
            ctx: Context,
            state: ExamScheduleState,
            now: LocalDateTime,
            size: WidgetKit.SizeClass,
            accentColor: Int,
            urgentColor: Int,
        ): RemoteViews {
            val views = RemoteViews(ctx.packageName, R.layout.widget_exam_compact)
            val padH = WidgetKit.dp(ctx, if (size.ultraCompactWidth) 10 else 14)
            val padV = WidgetKit.dp(ctx, if (size.compactHeight || size.ultraCompactWidth) 10 else 14)
            views.setViewPadding(R.id.exam_content_group, padH, padV, padH, padV)

            val next = state.nextExam
            if (next == null) {
                views.setViewVisibility(R.id.exam_content_group, View.GONE)
                views.setViewVisibility(R.id.exam_empty_group, View.VISIBLE)
                views.setTextViewTextSize(
                    R.id.exam_empty_title,
                    TypedValue.COMPLEX_UNIT_SP,
                    if (size.ultraCompactWidth) 11.5f else 13f,
                )
                return views
            }

            views.setViewVisibility(R.id.exam_content_group, View.VISIBLE)
            views.setViewVisibility(R.id.exam_empty_group, View.GONE)

            val tone = if (isUrgent(next, now)) urgentColor else accentColor
            views.setInt(R.id.exam_dot, "setColorFilter", tone)
            views.setTextViewText(R.id.exam_meta, formatCompactMeta(next))
            views.setTextViewText(R.id.exam_title, next.title)
            views.setInt(R.id.exam_title, "setMaxLines", if (size.compactHeight) 1 else 2)
            views.setTextViewTextSize(
                R.id.exam_title,
                TypedValue.COMPLEX_UNIT_SP,
                when {
                    size.ultraCompactWidth -> 13.5f
                    size.compactHeight -> 15f
                    else -> 17f
                },
            )

            val venue = formatVenue(ctx, next)
            if (!venue.isNullOrBlank() && !size.ultraCompactWidth) {
                views.setViewVisibility(R.id.exam_venue, View.VISIBLE)
                views.setTextViewText(R.id.exam_venue, venue)
            } else {
                views.setViewVisibility(R.id.exam_venue, View.GONE)
            }

            val showCaption = !size.compactHeight && !size.ultraCompactWidth
            views.setViewVisibility(R.id.exam_caption, if (showCaption) View.VISIBLE else View.GONE)
            if (showCaption) {
                val captionRes =
                    if (next.status == ExamStatus.IN_PROGRESS) {
                        R.string.widget_exam_label_status
                    } else {
                        R.string.widget_exam_label_countdown
                    }
                views.setTextViewText(R.id.exam_caption, ctx.getString(captionRes))
            }

            views.setTextViewText(R.id.exam_countdown, countdownLabel(ctx, next, now))
            views.setTextColor(R.id.exam_countdown, tone)
            views.setTextViewTextSize(
                R.id.exam_countdown,
                TypedValue.COMPLEX_UNIT_SP,
                when {
                    size.ultraCompactWidth -> 18f
                    size.compactHeight -> 20f
                    else -> 26f
                },
            )
            return views
        }

        private fun buildWide(
            ctx: Context,
            state: ExamScheduleState,
            now: LocalDateTime,
            size: WidgetKit.SizeClass,
            accentColor: Int,
            urgentColor: Int,
        ): RemoteViews {
            val views = RemoteViews(ctx.packageName, R.layout.widget_exam_wide)
            val padH = WidgetKit.dp(ctx, 16)
            val padV = WidgetKit.dp(ctx, if (size.compactHeight) 10 else 12)
            views.setViewPadding(R.id.exam_content_group, padH, padV, padH, padV)

            val next = state.nextExam
            if (next == null) {
                views.setViewVisibility(R.id.exam_content_group, View.GONE)
                views.setViewVisibility(R.id.exam_empty_group, View.VISIBLE)
                views.setViewVisibility(
                    R.id.exam_empty_hint,
                    if (size.compactHeight) View.GONE else View.VISIBLE,
                )
                return views
            }

            views.setViewVisibility(R.id.exam_content_group, View.VISIBLE)
            views.setViewVisibility(R.id.exam_empty_group, View.GONE)

            val following =
                if (size.isMultiRowCard) {
                    state.upcoming.drop(1).take(2)
                } else {
                    emptyList()
                }
            val tone = if (isUrgent(next, now)) urgentColor else accentColor
            views.setInt(R.id.exam_dot, "setColorFilter", tone)
            views.setTextViewText(R.id.exam_meta, formatWideHeroMeta(ctx, next))
            views.setTextViewText(R.id.exam_title, next.title)
            views.setInt(R.id.exam_title, "setMaxLines", if (following.isEmpty() && !size.compactHeight) 2 else 1)
            views.setTextViewTextSize(
                R.id.exam_title,
                TypedValue.COMPLEX_UNIT_SP,
                when {
                    size.compactHeight -> 17f
                    following.isNotEmpty() -> 18f
                    else -> 20f
                },
            )

            views.setTextViewText(R.id.exam_countdown, countdownLabel(ctx, next, now))
            views.setTextColor(R.id.exam_countdown, tone)
            views.setTextViewTextSize(
                R.id.exam_countdown,
                TypedValue.COMPLEX_UNIT_SP,
                when {
                    size.compactHeight -> 24f
                    following.isNotEmpty() -> 25f
                    else -> 28f
                },
            )
            views.setTextViewText(
                R.id.exam_total,
                ctx.getString(R.string.widget_exam_total_upcoming, state.upcoming.size),
            )

            if (following.isNotEmpty()) {
                views.setViewVisibility(R.id.exam_following_group, View.VISIBLE)
                bindFollowingRow(
                    ctx = ctx,
                    views = views,
                    entry = following[0],
                    now = now,
                    accentColor = accentColor,
                    urgentColor = urgentColor,
                    rowId = R.id.exam_row1,
                    titleId = R.id.exam_row1_title,
                    subId = R.id.exam_row1_sub,
                    countdownId = R.id.exam_row1_countdown,
                )
                val second = following.getOrNull(1)
                if (second != null) {
                    bindFollowingRow(
                        ctx = ctx,
                        views = views,
                        entry = second,
                        now = now,
                        accentColor = accentColor,
                        urgentColor = urgentColor,
                        rowId = R.id.exam_row2,
                        titleId = R.id.exam_row2_title,
                        subId = R.id.exam_row2_sub,
                        countdownId = R.id.exam_row2_countdown,
                    )
                } else {
                    views.setViewVisibility(R.id.exam_row2, View.GONE)
                }
            } else {
                views.setViewVisibility(R.id.exam_following_group, View.GONE)
            }
            return views
        }

        private fun bindFollowingRow(
            ctx: Context,
            views: RemoteViews,
            entry: ExamEntry,
            now: LocalDateTime,
            accentColor: Int,
            urgentColor: Int,
            rowId: Int,
            titleId: Int,
            subId: Int,
            countdownId: Int,
        ) {
            views.setViewVisibility(rowId, View.VISIBLE)
            views.setTextViewText(titleId, entry.title)
            views.setTextViewText(subId, formatFollowingSub(ctx, entry))
            views.setTextViewText(countdownId, countdownLabel(ctx, entry, now))
            views.setTextColor(countdownId, if (isUrgent(entry, now)) urgentColor else accentColor)
        }
    }
}
