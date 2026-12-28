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
import app.goke.GokeApp
import app.goke.R
import app.goke.core.agenda.CountdownEntry
import app.goke.core.agenda.CountdownSchedule
import app.goke.core.agenda.CountdownScheduleState
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import app.goke.ui.weekdayShort
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** 「里程碑倒数」可配置桌面小组件：每个小组件实例可固定任意倒数日/考试，或自动追踪最近里程碑。 */
class CountdownWidgetProvider : AppWidgetProvider() {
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
            prepare = { _, snap, _, now ->
                pickState(snap, now.toLocalDate())
            },
            build = { appCtx, appWidgetId, snap, st, now, size, state ->
                val pinnedEventId = CountdownWidgetPrefs.getEventId(appCtx, appWidgetId)
                build(
                    ctx = appCtx,
                    snap = snap,
                    st = st,
                    now = now,
                    size = size,
                    selectedEventId = pinnedEventId,
                    precomputedState = state,
                    appWidgetId = appWidgetId,
                )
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
            val now = LocalDateTime.now()
            val state = pickState(snap, now.toLocalDate())
            val pinnedEventId = CountdownWidgetPrefs.getEventId(appCtx, appWidgetId)
            appWidgetManager.updateAppWidget(
                appWidgetId,
                WidgetKit.buildResponsive(appCtx, optionsCopy) { size ->
                    build(
                        ctx = appCtx,
                        snap = snap,
                        st = st,
                        now = now,
                        size = size,
                        selectedEventId = pinnedEventId,
                        precomputedState = state,
                        appWidgetId = appWidgetId,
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
        CountdownWidgetPrefs.deleteAll(context, appWidgetIds)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetKit.onProviderDisabled(context, CountdownWidgetProvider::class.java)
    }

    companion object {
        private const val RC_OPEN_COUNTDOWNS = 611
        private const val RC_CREATE_COUNTDOWN = 612
        private const val RC_CONFIGURE_BASE = 613_000
        private val SHORT_DATE = DateTimeFormatter.ofPattern("MM/dd")
        internal var onRefreshWidgetFinishedForTest: (() -> Unit)? = null

        fun refreshAll(
            ctx: Context,
            snap: Snapshot,
            st: Settings,
            rescheduleTick: Boolean = true,
        ) {
            WidgetKit.refreshAllRepoWidgets(
                ctx = ctx,
                providerClass = CountdownWidgetProvider::class.java,
                snap = snap,
                st = st,
                rescheduleTick = rescheduleTick,
                prepare = { now ->
                    pickState(snap, now.toLocalDate())
                },
                build = { appWidgetId, now, size, state ->
                    val pinnedEventId = CountdownWidgetPrefs.getEventId(ctx, appWidgetId)
                    build(
                        ctx = ctx,
                        snap = snap,
                        st = st,
                        now = now,
                        size = size,
                        selectedEventId = pinnedEventId,
                        precomputedState = state,
                        appWidgetId = appWidgetId,
                    )
                },
            )
        }

        fun refreshWidgetAsync(
            ctx: Context,
            appWidgetId: Int,
        ): Job? {
            val appCtx = ctx.applicationContext ?: ctx
            val app = appCtx as? GokeApp ?: return null
            return app.scope.launch(WidgetKit.asyncBroadcastDispatcher) {
                try {
                    if (WidgetKit.awaitRepoReady(app)) {
                        refreshWidget(appCtx, appWidgetId)
                    }
                } finally {
                    onRefreshWidgetFinishedForTest?.invoke()
                }
            }
        }

        fun refreshWidget(
            ctx: Context,
            appWidgetId: Int,
        ) {
            val app = ctx.applicationContext as? GokeApp ?: return
            if (!app.repo.ready.value) return
            val mgr = AppWidgetManager.getInstance(ctx)
            val snap = app.repo.snapshot.value
            val st = app.settings.value
            val now = LocalDateTime.now()
            val state = pickState(snap, now.toLocalDate())
            val pinnedEventId = CountdownWidgetPrefs.getEventId(ctx, appWidgetId)
            val options = mgr.getAppWidgetOptions(appWidgetId)
            mgr.updateAppWidget(
                appWidgetId,
                WidgetKit.buildResponsive(ctx, options) { size ->
                    build(
                        ctx = ctx,
                        snap = snap,
                        st = st,
                        now = now,
                        size = size,
                        selectedEventId = pinnedEventId,
                        precomputedState = state,
                        appWidgetId = appWidgetId,
                    )
                },
            )
            WidgetKit.syncTickAlarm(ctx, snap, st, now)
        }

        internal fun pickState(
            snap: Snapshot?,
            today: LocalDate,
        ): CountdownScheduleState {
            if (snap == null) return CountdownScheduleState()
            return CountdownSchedule.build(snap = snap, today = today)
        }

        internal fun countdownLabel(
            ctx: Context,
            entry: CountdownEntry,
        ): String =
            when {
                entry.daysRemaining < 0L -> ctx.getString(R.string.countdowns_days_passed, abs(entry.daysRemaining).toInt())
                entry.daysRemaining == 0L -> ctx.getString(R.string.countdowns_days_today)
                entry.daysRemaining == 1L -> ctx.getString(R.string.countdowns_days_tomorrow)
                else -> ctx.getString(R.string.countdowns_days_left, entry.daysRemaining.toInt())
            }

        internal fun formatMeta(
            ctx: Context,
            entry: CountdownEntry,
        ): String {
            val tag =
                entry.category.ifBlank {
                    ctx.getString(if (entry.isExam) R.string.countdowns_kind_exam else R.string.countdowns_kind_custom)
                }
            val date = entry.targetDate.format(SHORT_DATE)
            val weekday = ctx.weekdayShort(entry.targetDate.dayOfWeek.value)
            return "$tag · $date $weekday"
        }

        internal fun formatFollowingSub(
            ctx: Context,
            entry: CountdownEntry,
        ): String {
            val date = entry.targetDate.format(SHORT_DATE)
            val tag =
                entry.category.ifBlank {
                    ctx.getString(if (entry.isExam) R.string.countdowns_kind_exam else R.string.countdowns_kind_custom)
                }
            return "$date · $tag"
        }

        internal fun configActivityIntent(
            ctx: Context,
            appWidgetId: Int,
        ): PendingIntent {
            val intent =
                Intent(ctx, CountdownWidgetConfigActivity::class.java)
                    .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                    .setData("goke://widget/countdown/config/$appWidgetId".toUri())
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                ctx,
                RC_CONFIGURE_BASE + appWidgetId,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

        internal fun build(
            ctx: Context,
            snap: Snapshot?,
            st: Settings,
            now: LocalDateTime = LocalDateTime.now(),
            size: WidgetKit.SizeClass = WidgetKit.SizeClass(),
            selectedEventId: String? = null,
            precomputedState: CountdownScheduleState? = null,
            appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
        ): RemoteViews {
            val state = precomputedState ?: pickState(snap, now.toLocalDate())
            val resolution = state.resolveWidgetTarget(selectedEventId)
            val (accentColor, urgentColor) = WidgetKit.widgetAccentColors(ctx, st)
            val views =
                if (size.compactWidth) {
                    buildCompact(ctx, resolution.entry, resolution.fellBackFromMissingSelection, size, accentColor, urgentColor)
                } else {
                    buildWide(
                        ctx = ctx,
                        state = state,
                        target = resolution.entry,
                        fellBack = resolution.fellBackFromMissingSelection,
                        size = size,
                        accentColor = accentColor,
                        urgentColor = urgentColor,
                    )
                }
            val clickIntent =
                when {
                    resolution.entry == null -> {
                        WidgetKit.mainActivityIntent(ctx, RC_CREATE_COUNTDOWN, DeepLinks.countdownsUri(openCreate = true))
                    }

                    resolution.fellBackFromMissingSelection && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID -> {
                        configActivityIntent(ctx, appWidgetId)
                    }

                    else -> {
                        WidgetKit.mainActivityIntent(ctx, RC_OPEN_COUNTDOWNS, DeepLinks.countdownsUri(openCreate = false))
                    }
                }
            views.setOnClickPendingIntent(R.id.widget_root, clickIntent)
            return views
        }

        private fun buildCompact(
            ctx: Context,
            target: CountdownEntry?,
            fellBack: Boolean,
            size: WidgetKit.SizeClass,
            accentColor: Int,
            urgentColor: Int,
        ): RemoteViews {
            val views = RemoteViews(ctx.packageName, R.layout.widget_countdown_compact)
            val padH = WidgetKit.dp(ctx, if (size.ultraCompactWidth) 10 else 14)
            val padV = WidgetKit.dp(ctx, if (size.compactHeight || size.ultraCompactWidth) 10 else 14)
            views.setViewPadding(R.id.countdown_content_group, padH, padV, padH, padV)

            if (target == null) {
                views.setViewVisibility(R.id.countdown_content_group, View.GONE)
                views.setViewVisibility(R.id.countdown_empty_group, View.VISIBLE)
                views.setTextViewTextSize(
                    R.id.countdown_empty_title,
                    TypedValue.COMPLEX_UNIT_SP,
                    if (size.ultraCompactWidth) 11.5f else 13f,
                )
                return views
            }

            views.setViewVisibility(R.id.countdown_content_group, View.VISIBLE)
            views.setViewVisibility(R.id.countdown_empty_group, View.GONE)

            val tone = if (target.isToday) urgentColor else accentColor
            views.setInt(R.id.countdown_dot, "setColorFilter", tone)
            views.setTextViewText(R.id.countdown_meta, formatMeta(ctx, target))
            views.setTextViewText(R.id.countdown_title, target.title)
            views.setInt(R.id.countdown_title, "setMaxLines", if (size.compactHeight) 1 else 2)
            views.setTextViewTextSize(
                R.id.countdown_title,
                TypedValue.COMPLEX_UNIT_SP,
                if (size.ultraCompactWidth) 14f else 16.5f,
            )
            if (fellBack) {
                views.setViewVisibility(R.id.countdown_fallback_hint, View.VISIBLE)
                views.setTextViewText(
                    R.id.countdown_fallback_hint,
                    ctx.getString(R.string.widget_countdown_reselect_hint),
                )
            } else {
                views.setViewVisibility(R.id.countdown_fallback_hint, View.GONE)
            }
            val compactDaysText =
                if (target.isPast) {
                    ctx.getString(R.string.countdowns_days_left, abs(target.daysRemaining).toInt())
                } else {
                    countdownLabel(ctx, target)
                }
            views.setTextViewText(
                R.id.countdown_caption,
                ctx.getString(
                    if (target.isPast) R.string.widget_countdown_label_passed else R.string.widget_countdown_label_remaining,
                ),
            )
            views.setTextViewText(R.id.countdown_days, compactDaysText)
            views.setTextColor(R.id.countdown_days, tone)
            views.setTextViewTextSize(
                R.id.countdown_days,
                TypedValue.COMPLEX_UNIT_SP,
                if (size.ultraCompactWidth) 20f else 25f,
            )
            return views
        }

        private fun buildWide(
            ctx: Context,
            state: CountdownScheduleState,
            target: CountdownEntry?,
            fellBack: Boolean,
            size: WidgetKit.SizeClass,
            accentColor: Int,
            urgentColor: Int,
        ): RemoteViews {
            val views = RemoteViews(ctx.packageName, R.layout.widget_countdown_wide)
            val padH = WidgetKit.dp(ctx, if (size.compactWidth) 12 else 16)
            val padV = WidgetKit.dp(ctx, if (size.compactHeight) 10 else 12)
            views.setViewPadding(R.id.countdown_content_group, padH, padV, padH, padV)

            if (target == null) {
                views.setViewVisibility(R.id.countdown_content_group, View.GONE)
                views.setViewVisibility(R.id.countdown_empty_group, View.VISIBLE)
                return views
            }

            views.setViewVisibility(R.id.countdown_content_group, View.VISIBLE)
            views.setViewVisibility(R.id.countdown_empty_group, View.GONE)

            val tone = if (target.isToday) urgentColor else accentColor
            views.setInt(R.id.countdown_dot, "setColorFilter", tone)
            views.setTextViewText(R.id.countdown_meta, formatMeta(ctx, target))
            views.setTextViewText(R.id.countdown_title, target.title)
            views.setTextViewText(R.id.countdown_days, countdownLabel(ctx, target))
            views.setTextColor(R.id.countdown_days, tone)
            views.setTextViewText(
                R.id.countdown_total,
                ctx.getString(R.string.widget_countdown_total_upcoming, state.upcoming.size),
            )
            if (fellBack) {
                views.setViewVisibility(R.id.countdown_fallback_hint, View.VISIBLE)
                views.setTextViewText(
                    R.id.countdown_fallback_hint,
                    ctx.getString(R.string.widget_countdown_reselect_hint),
                )
            } else {
                views.setViewVisibility(R.id.countdown_fallback_hint, View.GONE)
            }

            val following = state.upcoming.filterNot { it.id == target.id }.take(if (size.compactHeight) 0 else 2)
            if (following.isEmpty()) {
                views.setViewVisibility(R.id.countdown_following_group, View.GONE)
            } else {
                views.setViewVisibility(R.id.countdown_following_group, View.VISIBLE)
                bindFollowingRow(
                    ctx = ctx,
                    views = views,
                    entry = following.getOrNull(0),
                    rowId = R.id.countdown_row1,
                    titleId = R.id.countdown_row1_title,
                    subId = R.id.countdown_row1_sub,
                    daysId = R.id.countdown_row1_days,
                    accentColor = accentColor,
                    urgentColor = urgentColor,
                )
                bindFollowingRow(
                    ctx = ctx,
                    views = views,
                    entry = following.getOrNull(1),
                    rowId = R.id.countdown_row2,
                    titleId = R.id.countdown_row2_title,
                    subId = R.id.countdown_row2_sub,
                    daysId = R.id.countdown_row2_days,
                    accentColor = accentColor,
                    urgentColor = urgentColor,
                )
            }
            return views
        }

        private fun bindFollowingRow(
            ctx: Context,
            views: RemoteViews,
            entry: CountdownEntry?,
            rowId: Int,
            titleId: Int,
            subId: Int,
            daysId: Int,
            accentColor: Int,
            urgentColor: Int,
        ) {
            if (entry == null) {
                views.setViewVisibility(rowId, View.GONE)
                return
            }
            views.setViewVisibility(rowId, View.VISIBLE)
            views.setTextViewText(titleId, entry.title)
            views.setTextViewText(subId, formatFollowingSub(ctx, entry))
            views.setTextViewText(daysId, countdownLabel(ctx, entry))
            views.setTextColor(daysId, if (entry.isToday) urgentColor else accentColor)
        }
    }
}
