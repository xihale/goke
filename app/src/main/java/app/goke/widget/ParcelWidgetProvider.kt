package app.goke.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import app.goke.DeepLinks
import app.goke.R
import app.goke.core.model.Snapshot
import app.goke.core.todo.TaskLogic
import app.goke.gokeApp
import app.goke.ui.EmptyPoetry
import app.goke.ui.dueLabel
import java.time.LocalDateTime

/** 「待取快递」专属桌面小组件：票据式大号取件码、驿站地点、截止时刻，一键勾取。 */
@Suppress("DEPRECATION")
class ParcelWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) {
            manager.updateAppWidget(
                id,
                WidgetKit.buildResponsive(context, manager, id) { s ->
                    build(context, id, size = s)
                },
            )
        }
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.parcel_list)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        appWidgetManager.updateAppWidget(
            appWidgetId,
            WidgetKit.buildResponsive(context, newOptions) { s ->
                build(context, appWidgetId, size = s)
            },
        )
        appWidgetManager.notifyAppWidgetViewDataChanged(intArrayOf(appWidgetId), R.id.parcel_list)
    }

    data class Row(
        val id: String,
        val code: String,
        val place: String,
        val due: String?,
        val overdue: Boolean,
    )

    companion object {
        private const val MAX_ROWS = 30

        fun refreshAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, ParcelWidgetProvider::class.java))
            if (ids.isEmpty()) return
            for (id in ids) {
                mgr.updateAppWidget(
                    id,
                    WidgetKit.buildResponsive(ctx, mgr, id) { size ->
                        build(ctx, id, size = size)
                    },
                )
            }
            mgr.notifyAppWidgetViewDataChanged(ids, R.id.parcel_list)
        }

        fun rows(
            ctx: Context,
            now: LocalDateTime = LocalDateTime.now(),
        ): List<Row> {
            val app = ctx.gokeApp
            if (!app.repo.ready.value) return emptyList()
            return buildRows(ctx, app.repo.snapshot.value, now)
        }

        internal fun buildRows(
            ctx: Context,
            snap: Snapshot,
            now: LocalDateTime = LocalDateTime.now(),
        ): List<Row> {
            val live = snap.live()
            val today = now.toLocalDate()
            return TaskLogic
                .topLevel(live.tasks)
                .filter { !it.done && WidgetKit.isParcel(it) }
                .sortedWith(
                    compareBy<app.goke.core.model.Task>(
                        { it.due == null },
                        { it.due },
                        { it.updatedAt },
                    ),
                ).take(MAX_ROWS)
                .map { t ->
                    val due = TaskLogic.effectiveDue(t, live.currentSemester, live.courses, live.exceptions, now)
                    val overdue = due != null && due.isBefore(now)
                    Row(
                        id = t.id,
                        code = WidgetKit.parcelCode(t) ?: ctx.getString(R.string.widget_parcel_title),
                        place = WidgetKit.cleanTitleWithCode(ctx, t),
                        due = due?.let { ctx.dueLabel(it, t.dueHasTime, today) },
                        overdue = overdue,
                    )
                }
        }

        private fun buildMini(
            ctx: Context,
            widgetId: Int,
            parcelRows: List<Row>,
            now: LocalDateTime,
            size: WidgetKit.SizeClass,
        ): RemoteViews {
            val views = RemoteViews(ctx.packageName, R.layout.widget_parcel_mini)
            val openParcel = WidgetKit.mainActivityIntent(ctx, 30, DeepLinks.parcelUri())
            val first = parcelRows.firstOrNull()
            views.setOnClickPendingIntent(R.id.widget_root, openParcel)

            if (first == null) {
                val padStart =
                    WidgetKit.dp(
                        ctx,
                        when {
                            size.ultraCompactWidth -> 8
                            size.isTallSingleRow -> 18
                            else -> 14
                        },
                    )
                val padEnd =
                    WidgetKit.dp(
                        ctx,
                        when {
                            size.ultraCompactWidth -> 8
                            size.isTallSingleRow -> 16
                            else -> 12
                        },
                    )
                val padV = WidgetKit.dp(ctx, if (size.isTallSingleRow) 14 else 8)
                views.setViewPadding(R.id.widget_root, padStart, padV, padEnd, padV)
                views.setViewVisibility(R.id.parcel_mini_check, View.GONE)
                views.setViewVisibility(R.id.parcel_mini_body, View.GONE)
                views.setViewVisibility(R.id.parcel_mini_more, View.GONE)
                views.setViewVisibility(R.id.parcel_mini_icon, if (size.ultraCompactWidth) View.GONE else View.VISIBLE)
                views.setViewVisibility(R.id.parcel_mini_empty, View.VISIBLE)
                views.setTextViewText(
                    R.id.parcel_mini_empty,
                    EmptyPoetry.pick(ctx, EmptyPoetry.Kind.PARCEL, size.poetryTier(), now.toLocalDate(), multiline = size.isTallSingleRow),
                )
                views.setTextViewTextSize(
                    R.id.parcel_mini_empty,
                    TypedValue.COMPLEX_UNIT_SP,
                    when {
                        size.ultraCompactWidth -> 12f
                        size.isTallSingleRow -> 14.5f
                        else -> 13f
                    },
                )
                views.setInt(R.id.parcel_mini_empty, "setMaxLines", if (size.isTallSingleRow) 3 else 2)
                views.setOnClickPendingIntent(R.id.parcel_mini_empty, openParcel)
                return views
            }

            val padStart =
                WidgetKit.dp(
                    ctx,
                    when {
                        size.ultraCompactWidth -> 8
                        size.compactWidth -> 4
                        size.isTallSingleRow -> 14
                        else -> 10
                    },
                )
            val padEnd =
                WidgetKit.dp(
                    ctx,
                    when {
                        size.ultraCompactWidth -> 8
                        size.compactWidth -> 8
                        size.isTallSingleRow -> 16
                        else -> 12
                    },
                )
            val padV =
                WidgetKit.dp(
                    ctx,
                    when {
                        size.ultraCompactWidth -> 6
                        size.isTallSingleRow -> 14
                        else -> 8
                    },
                )
            views.setViewPadding(R.id.widget_root, padStart, padV, padEnd, padV)
            views.setViewVisibility(R.id.parcel_mini_icon, View.GONE)
            views.setViewVisibility(R.id.parcel_mini_empty, View.GONE)
            views.setViewVisibility(R.id.parcel_mini_body, View.VISIBLE)
            views.setViewVisibility(R.id.parcel_mini_check, if (size.ultraCompactWidth) View.GONE else View.VISIBLE)

            views.setTextViewText(R.id.parcel_mini_code, first.code)
            views.setTextViewTextSize(
                R.id.parcel_mini_code,
                TypedValue.COMPLEX_UNIT_SP,
                when {
                    size.ultraCompactWidth -> 13.5f
                    size.compactWidth -> if (size.isTallSingleRow) 14f else 12.5f
                    size.isTallSingleRow -> 19.5f
                    else -> 15f
                },
            )
            WidgetKit.bindMoreButton(
                ctx = ctx,
                views = views,
                viewId = R.id.parcel_mini_more,
                moreCount = (parcelRows.size - 1).coerceAtLeast(0),
                size = size,
                requestCode = 30000 + widgetId,
                kind = WidgetListKind.PARCEL,
                widgetId = widgetId,
            )
            val place = WidgetKit.shortParcelPlace(first.place)
            val subText =
                if (!size.compactWidth && !first.due.isNullOrBlank()) {
                    listOf(place, first.due).filter { it.isNotBlank() }.joinToString(" · ")
                } else {
                    place
                }
            views.setTextViewText(R.id.parcel_mini_place, subText)
            views.setTextViewTextSize(
                R.id.parcel_mini_place,
                TypedValue.COMPLEX_UNIT_SP,
                when {
                    size.ultraCompactWidth -> 10.5f
                    size.compactWidth -> if (size.isTallSingleRow) 12.5f else 12f
                    size.isTallSingleRow -> 13.5f
                    else -> 12.5f
                },
            )
            views.setInt(R.id.parcel_mini_place, "setMaxLines", if (size.isTallSingleRow) 2 else 1)
            views.setInt(R.id.parcel_mini_check, "setColorFilter", WidgetKit.priorityColor(ctx, 0, first.overdue))
            views.setOnClickPendingIntent(
                R.id.parcel_mini_check,
                PendingIntent.getActivity(
                    ctx,
                    350 + widgetId,
                    Intent(ctx, WidgetActionActivity::class.java)
                        .putExtra(TodoWidgetProvider.EXTRA_OP, TodoWidgetProvider.OP_DONE)
                        .putExtra(TodoWidgetProvider.EXTRA_TASK_ID, first.id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            views.setOnClickPendingIntent(
                R.id.parcel_mini_body,
                WidgetKit.overlayIntent(ctx, 380 + widgetId, WidgetOverlayActivity.taskIntent(ctx, first.id)),
            )
            return views
        }

        internal fun build(
            ctx: Context,
            widgetId: Int,
            now: LocalDateTime = LocalDateTime.now(),
            size: WidgetKit.SizeClass = WidgetKit.SizeClass(),
        ): RemoteViews {
            val parcelRows = rows(ctx, now)
            if (size.isMini) {
                return buildMini(ctx, widgetId, parcelRows, now, size)
            }
            val views = RemoteViews(ctx.packageName, R.layout.widget_parcel)
            views.setTextViewText(
                R.id.parcel_title,
                ctx.getString(if (size.compactWidth) R.string.widget_parcel_title else R.string.widget_parcel_name),
            )
            views.setTextViewTextSize(R.id.parcel_title, TypedValue.COMPLEX_UNIT_SP, if (size.compactWidth) 14f else 15f)
            views.setViewPadding(
                R.id.parcel_header,
                WidgetKit.dp(ctx, if (size.compactWidth) 12 else 16),
                0,
                WidgetKit.dp(ctx, if (size.compactWidth) 10 else 12),
                WidgetKit.dp(ctx, 6),
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val addDp = if (size.compactWidth) 28f else 32f
                views.setViewLayoutWidth(R.id.parcel_add, addDp, TypedValue.COMPLEX_UNIT_DIP)
                views.setViewLayoutHeight(R.id.parcel_add, addDp, TypedValue.COMPLEX_UNIT_DIP)
            }
            val count = parcelRows.size
            if (count > 0) {
                views.setViewVisibility(R.id.parcel_count, View.VISIBLE)
                views.setTextViewText(R.id.parcel_count, count.toString())
            } else {
                views.setViewVisibility(R.id.parcel_count, View.GONE)
            }
            views.setRemoteAdapter(
                R.id.parcel_list,
                Intent(ctx, ParcelWidgetService::class.java)
                    .setData(Uri.parse("goke://widget/parcel/$widgetId?compact=${size.compactWidth}")),
            )
            views.setTextViewText(
                R.id.parcel_empty,
                EmptyPoetry.pick(ctx, EmptyPoetry.Kind.PARCEL, size.poetryTier(), now.toLocalDate(), multiline = true),
            )
            views.setEmptyView(R.id.parcel_list, R.id.parcel_empty)
            views.setPendingIntentTemplate(
                R.id.parcel_list,
                PendingIntent.getActivity(
                    ctx,
                    300 + widgetId,
                    Intent(ctx, WidgetActionActivity::class.java),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            val openParcel = WidgetKit.mainActivityIntent(ctx, 30, DeepLinks.parcelUri())
            views.setOnClickPendingIntent(R.id.parcel_header, openParcel)
            views.setOnClickPendingIntent(R.id.parcel_empty, openParcel)
            views.setOnClickPendingIntent(R.id.widget_root, openParcel)
            views.setOnClickPendingIntent(R.id.parcel_add, WidgetKit.overlayIntent(ctx, 31, WidgetOverlayActivity.addIntent(ctx)))
            return views
        }
    }
}
