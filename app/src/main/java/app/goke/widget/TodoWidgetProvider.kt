package app.goke.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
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
import app.goke.core.todo.TodoWidgetFilter
import app.goke.core.todo.TodoWidgetListScope
import app.goke.core.todo.TodoWidgetRange
import app.goke.gokeApp
import app.goke.ui.EmptyPoetry
import app.goke.ui.taskTimeLabel
import java.time.LocalDateTime

/** 「待办清单」小组件：逾期 + 今天的未完成待办；点圆角方框直接完成，点行进编辑页，点＋新建。 */
class TodoWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        WidgetKit.updateDirectWidgets(
            ctx = context,
            manager = manager,
            appWidgetIds = appWidgetIds,
            listViewId = R.id.widget_list,
            prepare = { HashMap<TodoWidgetFilter, Pair<List<Row>, Int>>() },
            build = { id, now, size, rowsByFilter ->
                build(context, id, now = now, size = size, precomputedRowsByFilter = rowsByFilter)
            },
        )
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
            listViewId = R.id.widget_list,
            prepare = { _, _, _, _ -> HashMap<TodoWidgetFilter, Pair<List<Row>, Int>>() },
            build = { appCtx, _, _, now, size, rowsByFilter ->
                build(appCtx, appWidgetId, now = now, size = size, precomputedRowsByFilter = rowsByFilter)
            },
        )
    }

    override fun onDeleted(
        context: Context,
        appWidgetIds: IntArray,
    ) {
        TodoWidgetPrefs.deleteAll(context, appWidgetIds)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetKit.onProviderDisabled(context, TodoWidgetProvider::class.java)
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

    data class ResolvedWidgetState(
        val filter: TodoWidgetFilter,
        val resolvedListName: String?,
        val headerTitle: String,
        val headerSubtitle: String,
    )

    companion object {
        const val EXTRA_OP = "op"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_URI = "uri"
        const val OP_DONE = "done"
        const val OP_OPEN = "open"
        internal const val MAX_ROWS = 40
        private const val MORE_ROW_ID = "__widget_todo_more__"
        internal var onLoadRowsForTest: (() -> Unit)? = null

        internal fun rangeLabelRes(range: TodoWidgetRange): Int =
            when (range) {
                TodoWidgetRange.TODAY -> R.string.widget_todo_range_today
                TodoWidgetRange.THIS_WEEK -> R.string.widget_todo_range_week
                TodoWidgetRange.THIS_MONTH -> R.string.widget_todo_range_month
                TodoWidgetRange.ALL -> R.string.widget_todo_range_all
            }

        internal fun emptyKind(range: TodoWidgetRange): EmptyPoetry.Kind =
            when (range) {
                TodoWidgetRange.TODAY -> EmptyPoetry.Kind.TODO_TODAY
                TodoWidgetRange.THIS_WEEK -> EmptyPoetry.Kind.TODO_WEEK
                TodoWidgetRange.THIS_MONTH -> EmptyPoetry.Kind.TODO_MONTH
                TodoWidgetRange.ALL -> EmptyPoetry.Kind.TODO_ALL
            }

        internal fun priorityShortLabelRes(minPriority: Int): Int? =
            when (minPriority) {
                1 -> R.string.widget_todo_priority_low_short
                2 -> R.string.widget_todo_priority_mid_short
                3 -> R.string.widget_todo_priority_high_short
                else -> null
            }

        internal fun resolveFilter(
            snap: Snapshot,
            filter: TodoWidgetFilter,
        ): Pair<TodoWidgetFilter, String?> {
            val normalized = filter.normalized()
            return when (val scope = normalized.listScope) {
                is TodoWidgetListScope.Specific -> {
                    val list = snap.live().lists.firstOrNull { it.id == scope.listId }
                    if (list != null) {
                        normalized to list.name
                    } else {
                        normalized.copy(listScope = TodoWidgetListScope.All) to null
                    }
                }

                else -> {
                    normalized to null
                }
            }
        }

        internal fun headerLabels(
            ctx: Context,
            filter: TodoWidgetFilter,
            resolvedListName: String?,
        ): Pair<String, String> {
            val normalized = filter.normalized()
            val title =
                when (normalized.listScope) {
                    TodoWidgetListScope.All -> ctx.getString(R.string.tab_todo)
                    TodoWidgetListScope.Inbox -> ctx.getString(R.string.bucket_inbox)
                    is TodoWidgetListScope.Specific -> resolvedListName ?: ctx.getString(R.string.tab_todo)
                }
            val parts =
                buildList {
                    add(ctx.getString(rangeLabelRes(normalized.range)))
                    normalized.tag?.let { add("@$it") }
                    priorityShortLabelRes(normalized.minPriority)?.let { add(ctx.getString(it)) }
                }
            return title to parts.joinToString(" · ")
        }

        internal fun resolveWidgetState(
            ctx: Context,
            widgetId: Int,
            snap: Snapshot?,
            fallbackFilter: TodoWidgetFilter = TodoWidgetFilter(),
        ): ResolvedWidgetState {
            val rawFilter =
                if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID && TodoWidgetPrefs.hasFilter(ctx, widgetId)) {
                    TodoWidgetPrefs.getFilter(ctx, widgetId)
                } else {
                    fallbackFilter
                }
            val (effectiveFilter, resolvedListName) =
                if (snap != null) {
                    resolveFilter(snap, rawFilter)
                } else {
                    rawFilter.normalized() to null
                }
            val (headerTitle, headerSubtitle) = headerLabels(ctx, effectiveFilter, resolvedListName)
            return ResolvedWidgetState(
                filter = effectiveFilter,
                resolvedListName = resolvedListName,
                headerTitle = headerTitle,
                headerSubtitle = headerSubtitle,
            )
        }

        internal fun serviceUri(
            widgetId: Int,
            compact: Boolean,
            filter: TodoWidgetFilter,
        ): Uri {
            val normalized = filter.normalized()
            return Uri
                .Builder()
                .scheme("goke")
                .authority("widget")
                .appendPath("todo")
                .appendPath(widgetId.toString())
                .appendQueryParameter("compact", compact.toString())
                .appendQueryParameter("range", normalized.range.name)
                .apply {
                    when (val scope = normalized.listScope) {
                        TodoWidgetListScope.All -> {
                            Unit
                        }

                        TodoWidgetListScope.Inbox -> {
                            appendQueryParameter("listScope", "inbox")
                        }

                        is TodoWidgetListScope.Specific -> {
                            appendQueryParameter("listScope", "specific")
                            appendQueryParameter("listId", scope.listId)
                        }
                    }
                    normalized.tag?.let { appendQueryParameter("tag", it) }
                    if (normalized.minPriority > 0) {
                        appendQueryParameter("minPriority", normalized.minPriority.toString())
                    }
                }.build()
        }

        internal fun parseServiceUriFilter(uri: Uri): TodoWidgetFilter? {
            val rawRange = uri.getQueryParameter("range")
            val rawListScope = uri.getQueryParameter("listScope")
            val rawListId = uri.getQueryParameter("listId")
            val rawTag = uri.getQueryParameter("tag")
            val rawMinPriority = uri.getQueryParameter("minPriority")
            if (rawRange == null && rawListScope == null && rawListId == null && rawTag == null && rawMinPriority == null) {
                return null
            }
            val range =
                rawRange?.let { runCatching { TodoWidgetRange.valueOf(it) }.getOrNull() } ?: TodoWidgetRange.TODAY
            val listScope =
                when (rawListScope) {
                    "inbox" -> {
                        TodoWidgetListScope.Inbox
                    }

                    "specific" -> {
                        rawListId
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { TodoWidgetListScope.Specific(it) }
                            ?: TodoWidgetListScope.All
                    }

                    else -> {
                        TodoWidgetListScope.All
                    }
                }
            val minPriority = rawMinPriority?.toIntOrNull()?.coerceIn(0, 3) ?: 0
            return TodoWidgetFilter(
                range = range,
                listScope = listScope,
                tag = rawTag,
                minPriority = minPriority,
            ).normalized()
        }

        fun refreshWidget(
            ctx: Context,
            appWidgetId: Int,
        ) {
            WidgetKit.updateDirectWidgets(
                ctx = ctx,
                manager = AppWidgetManager.getInstance(ctx),
                appWidgetIds = intArrayOf(appWidgetId),
                listViewId = R.id.widget_list,
                prepare = { HashMap<TodoWidgetFilter, Pair<List<Row>, Int>>() },
                build = { id, now, size, rowsByFilter ->
                    build(ctx, id, now = now, size = size, precomputedRowsByFilter = rowsByFilter)
                },
            )
        }

        fun refreshAll(
            ctx: Context,
            rescheduleTick: Boolean = true,
        ) {
            WidgetKit.refreshAllDirectWidgets(
                ctx = ctx,
                providerClass = TodoWidgetProvider::class.java,
                rescheduleTick = rescheduleTick,
                listViewId = R.id.widget_list,
                prepare = { HashMap<TodoWidgetFilter, Pair<List<Row>, Int>>() },
                build = { id, now, size, rowsByFilter ->
                    build(ctx, id, now = now, size = size, precomputedRowsByFilter = rowsByFilter)
                },
            )
        }

        /** 当前该显示的行：逾期 + 指定范围内的未完成顶层待办；超出 [MAX_ROWS] 时末尾追加「还有 N 项」。 */
        fun rows(
            ctx: Context,
            now: LocalDateTime = LocalDateTime.now(),
            range: TodoWidgetRange = TodoWidgetRange.TODAY,
        ): List<Row> = rows(ctx, now, TodoWidgetFilter(range = range))

        /** 按完整筛选条件加载当前小组件应显示的行。 */
        fun rows(
            ctx: Context,
            now: LocalDateTime = LocalDateTime.now(),
            filter: TodoWidgetFilter,
        ): List<Row> = loadRows(ctx, now, filter).first

        private fun loadRows(
            ctx: Context,
            now: LocalDateTime,
            filter: TodoWidgetFilter,
        ): Pair<List<Row>, Int> {
            onLoadRowsForTest?.invoke()
            val app = ctx.gokeApp
            if (!app.repo.ready.value) return emptyList<Row>() to 0
            return buildRows(ctx, app.repo.snapshot.value, now, filter)
        }

        internal fun buildRows(
            ctx: Context,
            snap: Snapshot,
            now: LocalDateTime = LocalDateTime.now(),
            range: TodoWidgetRange = TodoWidgetRange.TODAY,
        ): Pair<List<Row>, Int> = buildRows(ctx, snap, now, TodoWidgetFilter(range = range))

        internal fun buildRows(
            ctx: Context,
            snap: Snapshot,
            now: LocalDateTime = LocalDateTime.now(),
            filter: TodoWidgetFilter,
        ): Pair<List<Row>, Int> {
            val live = snap.live()
            val (effectiveFilter, _) = resolveFilter(snap, filter)
            val allInRange = TaskLogic.forWidgetFilter(live.tasks, effectiveFilter, now)
            val totalCount = allInRange.size
            val listNames = live.lists.associate { it.id to it.name }
            val date = now.toLocalDate()
            val items =
                allInRange.take(MAX_ROWS).map { t ->
                    val courseIndex = if (t.dueBeforeNextClass && t.courseId != null) snap.courseOccurrenceIndex else null
                    val due = TaskLogic.effectiveDue(t, courseIndex, now)
                    val code = WidgetKit.parcelCode(t)
                    val cleanTitle = if (code != null) WidgetKit.cleanTitleWithCode(ctx, t) else t.title
                    Row(
                        id = t.id,
                        title = cleanTitle,
                        code = code,
                        due = ctx.taskTimeLabel(t.blockStart, t.blockMinutes, due, t.dueHasTime, date),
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

        private fun buildMini(
            ctx: Context,
            widgetId: Int,
            todoRows: List<Row>,
            totalCount: Int,
            range: TodoWidgetRange,
            now: LocalDateTime,
            size: WidgetKit.SizeClass,
        ): RemoteViews {
            val views = RemoteViews(ctx.packageName, R.layout.widget_todo_mini)
            val openTodo = WidgetKit.mainActivityIntent(ctx, 10, DeepLinks.todoUri())
            val first = todoRows.firstOrNull { it.moreCount == 0 }
            views.setViewVisibility(R.id.todo_mini_add, if (size.compactWidth) View.GONE else View.VISIBLE)
            views.setOnClickPendingIntent(R.id.todo_mini_add, WidgetKit.overlayIntent(ctx, 11, WidgetOverlayActivity.addIntent(ctx)))
            views.setOnClickPendingIntent(R.id.widget_root, openTodo)

            if (first == null) {
                WidgetKit.applyMiniPadding(ctx, views, size)
                views.setViewVisibility(R.id.todo_mini_check, View.GONE)
                views.setViewVisibility(R.id.todo_mini_body, View.GONE)
                views.setViewVisibility(R.id.todo_mini_more, View.GONE)
                views.setViewVisibility(R.id.todo_mini_empty, View.VISIBLE)
                views.setTextViewText(
                    R.id.todo_mini_empty,
                    EmptyPoetry.pick(ctx, emptyKind(range), size.poetryTier(), now.toLocalDate(), multiline = size.isTallSingleRow),
                )
                views.setTextViewTextSize(
                    R.id.todo_mini_empty,
                    TypedValue.COMPLEX_UNIT_SP,
                    when {
                        size.ultraCompactWidth -> 12f
                        size.isTallSingleRow -> 14.5f
                        else -> 13f
                    },
                )
                views.setInt(R.id.todo_mini_empty, "setMaxLines", if (size.isTallSingleRow) 3 else 2)
                views.setOnClickPendingIntent(R.id.todo_mini_empty, openTodo)
                return views
            }

            WidgetKit.applyMiniPadding(
                ctx = ctx,
                views = views,
                size = size,
                compactStartDp = 8,
                tallSingleRowStartDp = 14,
                defaultStartDp = 10,
                ultraCompactVerticalDp = 6,
            )
            views.setViewVisibility(R.id.todo_mini_empty, View.GONE)
            views.setViewVisibility(R.id.todo_mini_body, View.VISIBLE)
            views.setViewVisibility(R.id.todo_mini_check, if (size.ultraCompactWidth) View.GONE else View.VISIBLE)

            views.setTextViewText(R.id.todo_mini_title, first.title)
            views.setTextViewTextSize(
                R.id.todo_mini_title,
                TypedValue.COMPLEX_UNIT_SP,
                when {
                    size.ultraCompactWidth -> 12.5f
                    size.compactWidth -> if (size.isTallSingleRow) 14.5f else 14f
                    size.isTallSingleRow -> 16.5f
                    else -> 14.5f
                },
            )
            views.setInt(R.id.todo_mini_title, "setMaxLines", if (size.ultraCompactWidth || size.isTallSingleRow) 2 else 1)

            val subText =
                when {
                    size.ultraCompactWidth -> first.due ?: first.code ?: first.listName
                    size.compactWidth -> first.due ?: first.code ?: first.listName
                    else -> listOfNotNull(first.code, first.due, first.listName?.takeIf { it.isNotBlank() }).joinToString(" · ")
                }?.takeIf { it.isNotBlank() }
            if (subText != null) {
                views.setViewVisibility(R.id.todo_mini_sub, View.VISIBLE)
                views.setTextViewText(R.id.todo_mini_sub, subText)
                views.setTextViewTextSize(
                    R.id.todo_mini_sub,
                    TypedValue.COMPLEX_UNIT_SP,
                    when {
                        size.ultraCompactWidth -> 10f
                        size.isTallSingleRow -> if (size.compactWidth) 11.5f else 13f
                        else -> 11.5f
                    },
                )
                views.setInt(R.id.todo_mini_sub, "setMaxLines", if (size.isTallSingleRow) 2 else 1)
                views.setTextColor(
                    R.id.todo_mini_sub,
                    ctx.getColor(if (first.overdue) R.color.widget_overdue else R.color.widget_muted),
                )
            } else {
                views.setViewVisibility(R.id.todo_mini_sub, View.GONE)
            }

            WidgetKit.bindMoreButton(
                ctx = ctx,
                views = views,
                viewId = R.id.todo_mini_more,
                moreCount = (totalCount - 1).coerceAtLeast(0),
                size = size,
                requestCode = 10000 + widgetId,
                kind = WidgetListKind.TODO,
                widgetId = widgetId,
            )

            views.setInt(R.id.todo_mini_check, "setColorFilter", WidgetKit.priorityColor(ctx, first.priority, first.overdue))
            views.setOnClickPendingIntent(
                R.id.todo_mini_check,
                PendingIntent.getActivity(
                    ctx,
                    150 + widgetId,
                    Intent(ctx, WidgetActionActivity::class.java)
                        .putExtra(EXTRA_OP, OP_DONE)
                        .putExtra(EXTRA_TASK_ID, first.id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            views.setOnClickPendingIntent(
                R.id.todo_mini_body,
                WidgetKit.overlayIntent(ctx, 180 + widgetId, WidgetOverlayActivity.taskIntent(ctx, first.id)),
            )
            return views
        }

        internal fun build(
            ctx: Context,
            widgetId: Int,
            now: LocalDateTime = LocalDateTime.now(),
            size: WidgetKit.SizeClass = WidgetKit.SizeClass(),
            precomputedRowsByFilter: MutableMap<TodoWidgetFilter, Pair<List<Row>, Int>>? = null,
        ): RemoteViews {
            val app = ctx.gokeApp
            val snap =
                app.repo.snapshot.value
                    .takeIf { app.repo.ready.value }
            val state = resolveWidgetState(ctx, widgetId, snap)
            val effectiveFilter = state.filter
            val (todoRows, count) =
                precomputedRowsByFilter?.getOrPut(effectiveFilter) { loadRows(ctx, now, effectiveFilter) }
                    ?: loadRows(ctx, now, effectiveFilter)
            if (size.isMini) {
                return buildMini(ctx, widgetId, todoRows, count, effectiveFilter.range, now, size)
            }
            val views = RemoteViews(ctx.packageName, R.layout.widget_todo)
            views.setTextViewText(R.id.widget_title, state.headerTitle)
            views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, if (size.compactWidth) 14f else 15f)
            views.setTextViewText(R.id.widget_range, state.headerSubtitle)
            views.setTextViewText(
                R.id.widget_empty,
                EmptyPoetry.pick(ctx, emptyKind(effectiveFilter.range), size.poetryTier(), now.toLocalDate(), multiline = true),
            )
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
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(
                R.id.widget_list,
                Intent(ctx, TodoWidgetService::class.java)
                    .setData(serviceUri(widgetId, size.compactWidth, effectiveFilter)),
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
