package app.goke.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.net.toUri
import app.goke.DeepLinks
import app.goke.R
import app.goke.core.habit.HabitLogic
import app.goke.core.model.HabitCheckInMode
import app.goke.core.model.HabitCheckInStatus
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import app.goke.gokeApp
import java.time.LocalDate
import java.time.LocalDateTime

/** 「今日习惯」桌面小组件：展示今日计划打卡习惯列表，支持点击直接打卡或进入习惯详情。 */
class TodayHabitsWidgetProvider : AppWidgetProvider() {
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
            listViewId = R.id.widget_list,
            prepare = { appCtx, snap, _, now -> buildSummary(appCtx, snap, now.toLocalDate()) },
            build = { appCtx, id, _, _, _, size, summary ->
                build(appCtx, id, summary = summary, size = size)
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
        WidgetKit.runAsyncAfterRepoReady(this, context) { appCtx, snap, _ ->
            val summary = buildSummary(appCtx, snap, LocalDate.now())
            appWidgetManager.updateAppWidget(
                appWidgetId,
                WidgetKit.buildResponsive(appCtx, optionsCopy) { s ->
                    build(appCtx, appWidgetId, summary = summary, size = s)
                },
            )
            @Suppress("DEPRECATION")
            appWidgetManager.notifyAppWidgetViewDataChanged(intArrayOf(appWidgetId), R.id.widget_list)
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetKit.onProviderDisabled(context, TodayHabitsWidgetProvider::class.java)
    }

    data class Row(
        val habitId: String,
        val name: String,
        val meta: String,
        val achieved: Boolean,
        val skipped: Boolean,
        val colorIndex: Int,
        val customColor: Int?,
    )

    data class Summary(
        val rows: List<Row>,
        val completedCount: Int,
        val totalCount: Int,
    )

    companion object {
        const val OP_HABIT_CHECK_IN = "habit_check_in"
        const val EXTRA_HABIT_ID = "habit_id"
        private const val REQUEST_CODE_OPEN_HABITS = 720
        private const val REQUEST_CODE_LIST_TEMPLATE = 740

        fun refreshAll(
            ctx: Context,
            snap: Snapshot,
            st: Settings,
            rescheduleTick: Boolean = true,
        ) {
            WidgetKit.refreshAllRepoWidgets(
                ctx = ctx,
                providerClass = TodayHabitsWidgetProvider::class.java,
                snap = snap,
                st = st,
                rescheduleTick = rescheduleTick,
                listViewId = R.id.widget_list,
                prepare = { now: LocalDateTime -> buildSummary(ctx, snap, now.toLocalDate()) },
                build = { id, _, size, summary ->
                    build(ctx, id, summary = summary, size = size)
                },
            )
        }

        fun rows(
            ctx: Context,
            date: LocalDate = LocalDate.now(),
        ): List<Row> = loadSummary(ctx, date).rows

        private fun loadSummary(
            ctx: Context,
            date: LocalDate,
        ): Summary {
            val app = ctx.gokeApp
            if (!app.repo.ready.value) return Summary(emptyList(), 0, 0)
            return buildSummary(ctx, app.repo.snapshot.value, date)
        }

        internal fun buildSummary(
            ctx: Context,
            snap: Snapshot,
            date: LocalDate = LocalDate.now(),
        ): Summary {
            val live = snap.live()
            val active = HabitLogic.activeHabits(live.habits)
            val scheduled = active.filter { HabitLogic.isScheduledOn(it, date) }
            val shown = scheduled.ifEmpty { active }
            val checkInMaps = HabitLogic.checkInMapsByHabit(live.habitCheckIns)
            var completedCount = 0
            val rows =
                shown.map { habit ->
                    val habitCheckIns = checkInMaps[habit.id].orEmpty()
                    val ci = habitCheckIns[date]
                    val status = HabitLogic.effectiveStatus(habit, ci)
                    val achieved = status == HabitCheckInStatus.COMPLETED
                    val skipped = status == HabitCheckInStatus.SKIPPED
                    if (achieved) completedCount++
                    val streak = HabitLogic.currentStreak(habit, habitCheckIns, date)
                    val meta =
                        when {
                            skipped -> {
                                ctx.getString(R.string.habit_status_skipped)
                            }

                            habit.checkInMode != HabitCheckInMode.COMPLETE_ALL -> {
                                val amt = HabitLogic.effectiveAmount(habit, ci)
                                val unit = habit.unit.trim()
                                val progressText =
                                    if (unit.isNotEmpty()) {
                                        "$amt/${habit.effectiveTarget} $unit"
                                    } else {
                                        "$amt/${habit.effectiveTarget}"
                                    }
                                if (streak > 0) {
                                    "$progressText · ${ctx.getString(R.string.habit_streak_days, streak)}"
                                } else {
                                    progressText
                                }
                            }

                            achieved -> {
                                if (streak > 0) {
                                    ctx.getString(R.string.habit_streak_days, streak)
                                } else {
                                    ctx.getString(R.string.habit_status_completed)
                                }
                            }

                            streak > 0 -> {
                                ctx.getString(R.string.habit_streak_days, streak)
                            }

                            else -> {
                                ctx.getString(R.string.habit_status_pending)
                            }
                        }
                    Row(
                        habitId = habit.id,
                        name = habit.name,
                        meta = meta,
                        achieved = achieved,
                        skipped = skipped,
                        colorIndex = habit.colorIndex,
                        customColor = null,
                    )
                }
            return Summary(
                rows = rows,
                completedCount = completedCount,
                totalCount = shown.size,
            )
        }

        internal fun build(
            ctx: Context,
            widgetId: Int,
            snap: Snapshot? = null,
            date: LocalDate = LocalDate.now(),
            summary: Summary? = null,
            size: WidgetKit.SizeClass = WidgetKit.SizeClass(),
        ): RemoteViews {
            val resolved =
                summary
                    ?: snap?.let { buildSummary(ctx, it, date) }
                    ?: loadSummary(ctx, date)
            val views = RemoteViews(ctx.packageName, R.layout.widget_habit_today)
            views.setTextViewText(R.id.widget_title, ctx.getString(R.string.widget_habit_today_name))
            views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, if (size.compactWidth) 13.5f else 15f)
            if (resolved.totalCount > 0) {
                views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                views.setTextViewText(R.id.widget_progress, "${resolved.completedCount}/${resolved.totalCount}")
            } else {
                views.setViewVisibility(R.id.widget_progress, View.GONE)
            }
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(
                R.id.widget_list,
                Intent(ctx, TodayHabitsWidgetService::class.java)
                    .setData("goke://widget/habit_today/$widgetId?compact=${size.compactWidth}".toUri()),
            )
            views.setEmptyView(R.id.widget_list, R.id.widget_empty)
            views.setPendingIntentTemplate(
                R.id.widget_list,
                PendingIntent.getActivity(
                    ctx,
                    REQUEST_CODE_LIST_TEMPLATE + widgetId,
                    Intent(ctx, WidgetActionActivity::class.java),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            val openHabits = WidgetKit.mainActivityIntent(ctx, REQUEST_CODE_OPEN_HABITS, DeepLinks.habitsUri())
            views.setOnClickPendingIntent(R.id.widget_root, openHabits)
            views.setOnClickPendingIntent(R.id.widget_header, openHabits)
            views.setOnClickPendingIntent(R.id.widget_empty, openHabits)
            return views
        }
    }
}
