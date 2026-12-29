package app.goke.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import app.goke.R
import app.goke.core.change.ChangeSet
import app.goke.core.model.Source
import app.goke.core.todo.Bucket
import app.goke.core.todo.TodoGroupBy
import app.goke.core.todo.TodoSection
import app.goke.core.todo.TodoSectionKind
import app.goke.core.todo.TodoSortBy
import app.goke.core.util.Ids

internal fun csvToSet(s: String): Set<String> = s.split(',').filter { it.isNotEmpty() }.toSet()

internal fun Set<String>.toCsv(): String = joinToString(",")

internal fun bucketRes(b: Bucket): Int =
    when (b) {
        Bucket.OVERDUE -> R.string.bucket_overdue
        Bucket.TODAY -> R.string.bucket_today
        Bucket.TOMORROW -> R.string.bucket_tomorrow
        Bucket.THIS_WEEK -> R.string.bucket_this_week
        Bucket.LATER -> R.string.bucket_later
        Bucket.INBOX -> R.string.bucket_inbox
        Bucket.DONE -> R.string.bucket_done
    }

internal fun groupByRes(groupBy: TodoGroupBy): Int =
    when (groupBy) {
        TodoGroupBy.DATE -> R.string.todo_group_by_date
        TodoGroupBy.PRIORITY -> R.string.todo_group_by_priority
        TodoGroupBy.LIST -> R.string.todo_group_by_list
        TodoGroupBy.COURSE -> R.string.todo_group_by_course
        TodoGroupBy.NONE -> R.string.todo_group_by_none
    }

internal fun sortByRes(sortBy: TodoSortBy): Int =
    when (sortBy) {
        TodoSortBy.DUE_DATE -> R.string.todo_sort_by_due_date
        TodoSortBy.PRIORITY -> R.string.todo_sort_by_priority
        TodoSortBy.TITLE -> R.string.todo_sort_by_title
        TodoSortBy.CREATED_ORDER -> R.string.todo_sort_by_created_order
    }

internal fun prioritySectionRes(priority: Int): Int =
    when (priority) {
        3 -> R.string.todo_section_priority_high
        2 -> R.string.todo_section_priority_medium
        1 -> R.string.todo_section_priority_low
        else -> R.string.todo_section_priority_none
    }

internal fun sectionTitleRes(section: TodoSection): Int? =
    when (section.kind) {
        TodoSectionKind.DATE_BUCKET, TodoSectionKind.DONE -> section.bucket?.let(::bucketRes)
        TodoSectionKind.PRIORITY -> prioritySectionRes(section.priority ?: 0)
        TodoSectionKind.UNLISTED -> R.string.todo_section_unlisted
        TodoSectionKind.NO_COURSE -> R.string.todo_section_no_course
        TodoSectionKind.LIST, TodoSectionKind.COURSE, TodoSectionKind.ALL_ACTIVE -> null
    }

/** 把若干变更集合成一个（一次撤销）。 */
internal fun mergeChangeSets(
    description: String,
    sets: List<ChangeSet>,
): ChangeSet = ChangeSet(Ids.next(), description, Source.MANUAL, System.currentTimeMillis(), sets.flatMap { it.changes })
