package app.goke.widget

import android.content.Context
import androidx.core.content.edit
import app.goke.core.todo.TodoWidgetFilter
import app.goke.core.todo.TodoWidgetListScope
import app.goke.core.todo.TodoWidgetRange

/** 待办小组件按实例（appWidgetId）持久化的筛选条件偏好（时间范围、清单、标签、优先级）。 */
object TodoWidgetPrefs {
    private const val PREFS_NAME = "todo_widget_prefs"
    private const val KEY_PREFIX = "range_"
    private const val LIST_SCOPE_PREFIX = "list_scope_"
    private const val TAG_PREFIX = "tag_"
    private const val MIN_PRIORITY_PREFIX = "min_priority_"
    private const val LIST_SCOPE_INBOX = "inbox"
    private const val LIST_SCOPE_SPECIFIC_PREFIX = "list:"
    private val store = WidgetPrefsStore(prefsName = PREFS_NAME, keyPrefix = KEY_PREFIX)

    fun getRange(
        ctx: Context,
        appWidgetId: Int,
    ): TodoWidgetRange {
        val raw = store.getString(ctx, appWidgetId)
        return raw?.let { runCatching { TodoWidgetRange.valueOf(it) }.getOrNull() } ?: TodoWidgetRange.TODAY
    }

    fun setRange(
        ctx: Context,
        appWidgetId: Int,
        range: TodoWidgetRange,
    ) = store.putString(ctx, appWidgetId, range.name)

    fun hasFilter(
        ctx: Context,
        appWidgetId: Int,
    ): Boolean {
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.contains(rangeKey(appWidgetId)) ||
            prefs.contains(listScopeKey(appWidgetId)) ||
            prefs.contains(tagKey(appWidgetId)) ||
            prefs.contains(minPriorityKey(appWidgetId))
    }

    fun getFilter(
        ctx: Context,
        appWidgetId: Int,
    ): TodoWidgetFilter {
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val range =
            prefs
                .getString(rangeKey(appWidgetId), null)
                ?.let { runCatching { TodoWidgetRange.valueOf(it) }.getOrNull() }
                ?: TodoWidgetRange.TODAY
        val rawScope = prefs.getString(listScopeKey(appWidgetId), null)
        val listScope =
            when {
                rawScope == LIST_SCOPE_INBOX -> {
                    TodoWidgetListScope.Inbox
                }

                rawScope != null && rawScope.startsWith(LIST_SCOPE_SPECIFIC_PREFIX) -> {
                    rawScope
                        .removePrefix(LIST_SCOPE_SPECIFIC_PREFIX)
                        .trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let { TodoWidgetListScope.Specific(it) }
                        ?: TodoWidgetListScope.All
                }

                else -> {
                    TodoWidgetListScope.All
                }
            }
        val tag = prefs.getString(tagKey(appWidgetId), null)?.trim()?.takeIf { it.isNotEmpty() }
        val minPriority = prefs.getInt(minPriorityKey(appWidgetId), 0).coerceIn(0, 3)
        return TodoWidgetFilter(
            range = range,
            listScope = listScope,
            tag = tag,
            minPriority = minPriority,
        )
    }

    fun setFilter(
        ctx: Context,
        appWidgetId: Int,
        filter: TodoWidgetFilter,
    ) {
        val normalized = filter.normalized()
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(rangeKey(appWidgetId), normalized.range.name)
            when (val scope = normalized.listScope) {
                TodoWidgetListScope.All -> {
                    remove(listScopeKey(appWidgetId))
                }

                TodoWidgetListScope.Inbox -> {
                    putString(listScopeKey(appWidgetId), LIST_SCOPE_INBOX)
                }

                is TodoWidgetListScope.Specific -> {
                    putString(listScopeKey(appWidgetId), "$LIST_SCOPE_SPECIFIC_PREFIX${scope.listId}")
                }
            }
            val tag = normalized.tag
            if (tag == null) {
                remove(tagKey(appWidgetId))
            } else {
                putString(tagKey(appWidgetId), tag)
            }
            if (normalized.minPriority <= 0) {
                remove(minPriorityKey(appWidgetId))
            } else {
                putInt(minPriorityKey(appWidgetId), normalized.minPriority)
            }
        }
    }

    fun delete(
        ctx: Context,
        appWidgetId: Int,
    ) = deleteAll(ctx, intArrayOf(appWidgetId))

    fun deleteAll(
        ctx: Context,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            for (id in appWidgetIds) {
                remove(rangeKey(id))
                remove(listScopeKey(id))
                remove(tagKey(id))
                remove(minPriorityKey(id))
            }
        }
    }

    private fun rangeKey(appWidgetId: Int): String = "$KEY_PREFIX$appWidgetId"

    private fun listScopeKey(appWidgetId: Int): String = "$LIST_SCOPE_PREFIX$appWidgetId"

    private fun tagKey(appWidgetId: Int): String = "$TAG_PREFIX$appWidgetId"

    private fun minPriorityKey(appWidgetId: Int): String = "$MIN_PRIORITY_PREFIX$appWidgetId"
}
