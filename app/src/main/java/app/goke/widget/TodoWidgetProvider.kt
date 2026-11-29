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
import app.goke.core.todo.TaskLogic
import app.goke.core.todo.TodoWidgetRange
import app.goke.gokeApp
import app.goke.ui.dueLabel
import java.time.LocalDateTime

/** 「待办清单」小组件：逾期 + 今天的未完成待办；点圆角方框直接完成，点行进编辑页，点＋新建。 */
@Suppress("DEPRECATION")
class TodoWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        var hasMini = false
        for (id in appWidgetIds) {
            val size = WidgetKit.sizeClass(context, manager, id)
            if (size.isMini) hasMini = true
            manager.updateAppWidget(
                id,
                WidgetKit.buildResponsive(context, manager, id) { s ->
                    build(context, id, size = s)
                },
            )
        }
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_list)
        if (hasMini && context.gokeApp.repo.ready.value) {
            NextWidgetProvider.scheduleTick(context, context.gokeApp.repo.snapshot.value, context.gokeApp.settings.value)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val size = WidgetKit.sizeClass(context, newOptions)
        appWidgetManager.updateAppWidget(
            appWidgetId,
            WidgetKit.buildResponsive(context, newOptions) { s ->
                build(context, appWidgetId, size = s)
            },
        )
        appWidgetManager.notifyAppWidgetViewDataChanged(intArrayOf(appWidgetId), R.id.widget_list)
        if (size.isMini && context.gokeApp.repo.ready.value) {
            NextWidgetProvider.scheduleTick(context, context.gokeApp.repo.snapshot.value, context.gokeApp.settings.value)
        }
    }

    override fun onDeleted(
        context: Context,
        appWidgetIds: IntArray,
    ) {
        TodoWidgetPrefs.deleteAll(context, appWidgetIds)
    }

    data class Row(
        val id: String,
        val title: String,
        val code: String?,
        val due: String?,
        val priority: Int,
        val overdue: Boolean,
        val note: String? = null,
        val listName: String? = null,
        val hasRemind: Boolean = false,
        val repeating: Boolean = false,
        val moreCount: Int = 0,
    ) {
        val isMoreFooter: Boolean get() = moreCount > 0
    }

    companion object {
        const val EXTRA_OP = "op"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_URI = "uri"
        const val OP_DONE = "done"
        const val OP_OPEN = "open"
        internal const val MAX_ROWS = 40
        private const val MORE_ROW_ID = "__widget_todo_more__"

        internal fun rangeLabelRes(range: TodoWidgetRange): Int =
            when (range) {
                TodoWidgetRange.TODAY -> R.string.widget_todo_range_today
                TodoWidgetRange.THIS_WEEK -> R.string.widget_todo_range_week
                TodoWidgetRange.THIS_MONTH -> R.string.widget_todo_range_month
            }

        internal fun emptyTextRes(range: TodoWidgetRange): Int =
            when (range) {
                TodoWidgetRange.TODAY -> R.string.widget_todo_empty
                TodoWidgetRange.THIS_WEEK -> R.string.widget_todo_empty_week
                TodoWidgetRange.THIS_MONTH -> R.string.widget_todo_empty_month
            }

        fun refreshWidget(
            ctx: Context,
            appWidgetId: Int,
        ) {
            val mgr = AppWidgetManager.getInstance(ctx)
            mgr.updateAppWidget(
                appWidgetId,
                WidgetKit.buildResponsive(ctx, mgr, appWidgetId) { size ->
                    build(ctx, appWidgetId, size = size)
                },
            )
            mgr.notifyAppWidgetViewDataChanged(intArrayOf(appWidgetId), R.id.widget_list)
        }

        fun refreshAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, TodoWidgetProvider::class.java))
            if (ids.isEmpty()) return
            for (id in ids) {
                mgr.updateAppWidget(
                    id,
                    WidgetKit.buildResponsive(ctx, mgr, id) { size ->
                        build(ctx, id, size = size)
                    },
                )
            }
            mgr.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
        }

        fun refreshMini(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, TodoWidgetProvider::class.java))
            for (id in ids) {
                val size = WidgetKit.sizeClass(ctx, mgr, id)
                if (size.isMini) {
                    mgr.updateAppWidget(
                        id,
                        WidgetKit.buildResponsive(ctx, mgr, id) { s ->
                            build(ctx, id, size = s)
                        },
                    )
                }
            }
        }

        /** 当前该显示的行：逾期 + 指定范围内的未完成顶层待办；超出 [MAX_ROWS] 时末尾追加「还有 N 项」。 */
        fun rows(
            ctx: Context,
            now: LocalDateTime = LocalDateTime.now(),
            range: TodoWidgetRange = TodoWidgetRange.TODAY,
        ): List<Row> = loadRows(ctx, now, range).first

        private fun loadRows(
            ctx: Context,
            now: LocalDateTime,
            range: TodoWidgetRange,
        ): Pair<List<Row>, Int> {
            val app = ctx.gokeApp
            if (!app.repo.ready.value) return emptyList<Row>() to 0
            val snap =
                app.repo.snapshot.value
                    .live()
            val allInRange = TaskLogic.forWidgetRange(snap.tasks, range, now)
            val totalCount = allInRange.size
            val listNames = snap.lists.associate { it.id to it.name }
            val date = now.toLocalDate()
            val items =
                allInRange.take(MAX_ROWS).map { t ->
                    val due = TaskLogic.effectiveDue(t, snap.currentSemester, snap.courses, snap.exceptions, now)
                    val code = WidgetKit.parcelCode(t)
                    val cleanTitle = if (code != null) WidgetKit.cleanTitleWithCode(ctx, t) else t.title
                    Row(
                        id = t.id,
                        title = cleanTitle,
                        code = code,
                        // 快递行已有取件码胶囊占宽，省略行尾时间以免把驿站名挤成两字
                        due = if (code != null) null else due?.let { ctx.dueLabel(it, t.dueHasTime, date) },
                        priority = t.priority,
                        overdue = TaskLogic.isOverdue(t, now),
                        note =
                            if (code != null) {
                                null
                            } else {
                                t.note
                                    .lineSequence()
                                    .map { it.trim() }
                                    .firstOrNull { it.isNotEmpty() }
                                    ?.take(80)
                            },
                        listName = t.listId?.let { listNames[it] } ?: ctx.getString(R.string.bucket_inbox),
                        hasRemind = t.effectiveRemindMinutes.isNotEmpty(),
                        repeating = t.repeat != null,
                    )
                }
            val overflow = totalCount - MAX_ROWS
            val finalRows =
                if (overflow > 0) {
                    items +
                        Row(
                            id = MORE_ROW_ID,
                            title = ctx.getString(R.string.widget_todo_more, overflow),
                            code = null,
                            due = null,
                            priority = 0,
                            overdue = false,
                            moreCount = overflow,
                        )
                } else {
                    items
                }
            return finalRows to totalCount
        }

        internal fun build(
            ctx: Context,
            widgetId: Int,
            now: LocalDateTime = LocalDateTime.now(),
            size: WidgetKit.SizeClass = WidgetKit.SizeClass(),
        ): RemoteViews {
            if (size.isMini) {
                val app = ctx.gokeApp
                val snap = if (app.repo.ready.value) app.repo.snapshot.value else null
                return NextWidgetProvider.build(ctx, snap, app.settings.value, now, size)
            }
            val range = TodoWidgetPrefs.getRange(ctx, widgetId)
            val views = RemoteViews(ctx.packageName, R.layout.widget_todo)
            val (_, count) = loadRows(ctx, now, range)
            views.setTextViewText(R.id.widget_title, ctx.getString(R.string.tab_todo))
            views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, if (size.compactWidth) 14f else 15f)
            views.setTextViewText(R.id.widget_range, ctx.getString(rangeLabelRes(range)))
            views.setTextViewText(R.id.widget_empty, ctx.getString(emptyTextRes(range)))
            views.setViewPadding(
                R.id.widget_header,
                WidgetKit.dp(ctx, if (size.compactWidth) 12 else 16),
                0,
                WidgetKit.dp(ctx, if (size.compactWidth) 10 else 12),
                WidgetKit.dp(ctx, 4),
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val addDp = if (size.compactWidth) 28f else 32f
                views.setViewLayoutWidth(R.id.widget_add, addDp, TypedValue.COMPLEX_UNIT_DIP)
                views.setViewLayoutHeight(R.id.widget_add, addDp, TypedValue.COMPLEX_UNIT_DIP)
            }
            if (count > 0) {
                views.setViewVisibility(R.id.widget_count, View.VISIBLE)
                views.setTextViewText(R.id.widget_count, count.toString())
            } else {
                views.setViewVisibility(R.id.widget_count, View.GONE)
            }
            views.setRemoteAdapter(
                R.id.widget_list,
                Intent(ctx, TodoWidgetService::class.java)
                    .setData(Uri.parse("goke://widget/todo/$widgetId?compact=${size.compactWidth}&range=${range.name}")),
            )
            views.setEmptyView(R.id.widget_list, R.id.widget_empty)
            views.setPendingIntentTemplate(
                R.id.widget_list,
                PendingIntent.getActivity(
                    ctx,
                    100 + widgetId,
                    Intent(ctx, WidgetActionActivity::class.java),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            val openTodo = WidgetKit.mainActivityIntent(ctx, 10, DeepLinks.todoUri())
            views.setOnClickPendingIntent(R.id.widget_header, openTodo)
            views.setOnClickPendingIntent(R.id.widget_empty, openTodo)
            views.setOnClickPendingIntent(R.id.widget_root, openTodo)
            views.setOnClickPendingIntent(R.id.widget_add, WidgetKit.overlayIntent(ctx, 11, WidgetOverlayActivity.addIntent(ctx)))
            return views
        }
    }
}
