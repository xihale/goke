package app.goke.core.change

import app.goke.core.habit.HabitLogic
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckIn
import app.goke.core.model.HabitCheckInStatus
import app.goke.core.model.Record
import app.goke.core.model.Recurrence
import app.goke.core.model.Reminders
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.model.TaskTemplate
import app.goke.core.todo.TaskLogic
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import java.time.LocalDate
import java.time.LocalDateTime

/** 从模板实例化时的草稿覆盖值（用于 QuickAdd 有草稿时保留已输入的标题、时间、重复、提醒、标签、优先级、清单与课程）。 */
data class TemplateDraftOverride(
    val title: String? = null,
    val startDate: LocalDate? = null,
    val due: LocalDateTime? = null,
    val dueHasTime: Boolean = false,
    val blockStart: LocalDateTime? = null,
    val blockMinutes: Int? = null,
    val repeat: Recurrence? = null,
    val remindMinutesList: List<Int> = emptyList(),
    val remindPersistent: Boolean? = null,
    val tags: List<String> = emptyList(),
    val priority: Int? = null,
    val listId: String? = null,
    val courseId: String? = null,
    val dueBeforeNextClass: Boolean? = null,
)

/** 手动编辑也走变更集：保存 / 删除（带级联）/ 完成待办 / 复制学期，统一可撤销、可记录。 */
object Edits {
    fun save(
        s: Snapshot,
        r: Record,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
    ): ChangeSet {
        val before = s.find(r.id)?.takeIf { it.deletedAt == null }
        val change = if (before == null) Change.Add(r) else Change.Modify(before, r)
        return ChangeSet(ids.next(), description, Source.MANUAL, now, listOf(change))
    }

    fun saveAll(
        s: Snapshot,
        records: List<Record>,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
    ): ChangeSet {
        val changes =
            records.map { r ->
                val before = s.find(r.id)?.takeIf { it.deletedAt == null }
                if (before == null) Change.Add(r) else Change.Modify(before, r)
            }
        return ChangeSet(ids.next(), description, Source.MANUAL, now, changes)
    }

    /** 删除并级联：课程 → 其调课记录；待办 → 子任务；清单 → 其下待办改为无清单；习惯 → 其打卡记录。 */
    fun delete(
        s: Snapshot,
        r: Record,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
    ): ChangeSet {
        val live = s.live()
        val changes = mutableListOf<Change>()
        changes += Change.Remove(live.find(r.id) ?: r)
        when (r) {
            is Course -> {
                live.exceptions.filter { it.courseId == r.id }.forEach { changes += Change.Remove(it) }
            }

            is Task -> {
                live.tasks.filter { it.parentId == r.id }.forEach { changes += Change.Remove(it) }
            }

            is TaskList -> {
                live.tasks.filter { it.listId == r.id }.forEach { changes += Change.Modify(it, it.copy(listId = null)) }
                live.taskTemplates.filter { it.listId == r.id }.forEach { changes += Change.Modify(it, it.copy(listId = null)) }
            }

            is Habit -> {
                live.habitCheckIns.filter { it.habitId == r.id }.forEach { changes += Change.Remove(it) }
            }

            else -> {}
        }
        return ChangeSet(ids.next(), description, Source.MANUAL, now, changes)
    }

    /** 回收站顶层展示条目：过滤从属子记录（调课记录、习惯打卡记录），按删除时间倒序排列。 */
    fun topLevelTrash(s: Snapshot): List<Record> =
        s
            .allRecords()
            .filter { it.deletedAt != null && it !is CourseException && it !is HabitCheckIn }
            .sortedByDescending { it.deletedAt }

    /** 收集随 [r] 一起软删除的从属记录（课程 → 调课记录；待办 → 子任务；习惯 → 打卡记录），供回收站恢复与永久删除级联复用。 */
    fun trashedDependents(
        s: Snapshot,
        r: Record,
    ): List<Record> =
        when (r) {
            is Course -> s.exceptions.filter { it.courseId == r.id && it.deletedAt != null }
            is Task -> s.tasks.filter { it.parentId == r.id && it.deletedAt != null }
            is Habit -> s.habitCheckIns.filter { it.habitId == r.id && it.deletedAt != null }
            else -> emptyList()
        }

    /** 返回 [r] 及其已软删除的从属记录，供回收站恢复与永久删除直接传入仓储。 */
    fun trashCascadeRecords(
        s: Snapshot,
        r: Record,
    ): List<Record> = listOf(r) + trashedDependents(s, r)

    /** 一键习惯打卡：根据习惯模式（二元/自动累加/手动）计算并提交单日打卡记录；取消已达成打卡时软删除当日记录。 */
    fun quickCheckInHabit(
        s: Snapshot,
        habit: Habit,
        date: LocalDate,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
    ): ChangeSet {
        val existingForDay =
            s
                .live()
                .habitCheckIns
                .filter { it.habitId == habit.id && it.date == date }
        val existing = existingForDay.maxByOrNull { it.updatedAt }
        val next = HabitLogic.nextQuickCheckIn(habit, existing, date, now, ids)
        val changes =
            when {
                next == null -> existingForDay.map { Change.Remove(it) }
                existing == null -> listOf(Change.Add(next))
                else -> listOf(Change.Modify(existing, next))
            }
        return ChangeSet(ids.next(), description, Source.MANUAL, now, changes)
    }

    /** 清除指定习惯在指定日期的打卡记录（软删除为 tombstone，可单步撤销，且不进入回收站顶层列表）。 */
    fun clearHabitCheckIn(
        s: Snapshot,
        habit: Habit,
        date: LocalDate,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
    ): ChangeSet {
        val changes =
            s
                .live()
                .habitCheckIns
                .filter { it.habitId == habit.id && it.date == date }
                .map { Change.Remove(it) }
        return ChangeSet(ids.next(), description, Source.MANUAL, now, changes)
    }

    /** 手动/补签习惯打卡：设置指定日期的状态、定量数值与备注。 */
    fun saveHabitCheckIn(
        s: Snapshot,
        habit: Habit,
        date: LocalDate,
        status: HabitCheckInStatus,
        amount: Int,
        note: String,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
    ): ChangeSet {
        val existing =
            s
                .live()
                .habitCheckIns
                .filter { it.habitId == habit.id && it.date == date }
                .maxByOrNull { it.updatedAt }
        val next = HabitLogic.buildCheckIn(habit, existing, date, status, amount, note, now, ids)
        val change = if (existing == null) Change.Add(next) else Change.Modify(existing, next)
        return ChangeSet(ids.next(), description, Source.MANUAL, now, listOf(change))
    }

    /** 批量改任务字段，合成一个变更集（一次撤销）。无变化的任务跳过。 */
    fun updateTasks(
        tasks: List<Task>,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
        transform: (Task) -> Task,
    ): ChangeSet {
        val changes =
            tasks.mapNotNull { t ->
                val n = transform(t)
                if (n == t) null else Change.Modify(t, n)
            }
        return ChangeSet(ids.next(), description, Source.MANUAL, now, changes)
    }

    /** 改期：[date] 为 null 清除日期（回收集箱）。带时间的保留原时刻，若改到今天且原时刻已过且指定 [clearTimeIfPast] 则转为全天，避免继续卡在逾期。 */
    fun reschedule(
        tasks: List<Task>,
        date: LocalDate?,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
        clearTimeIfPast: LocalDateTime? = null,
    ): ChangeSet =
        updateTasks(tasks, description, now, ids) { t ->
            if (date == null) {
                t.copy(due = null, dueHasTime = false, startDate = null, blockStart = null, dueBeforeNextClass = false)
            } else {
                val origTime = if (t.dueHasTime) t.due?.toLocalTime() else null
                val dropPastTime =
                    origTime != null &&
                        clearTimeIfPast != null &&
                        LocalDateTime.of(date, origTime).isBefore(clearTimeIfPast)
                val time = if (origTime != null && !dropPastTime) origTime else java.time.LocalTime.of(23, 59)
                t.copy(
                    due = LocalDateTime.of(date, time),
                    dueHasTime = t.dueHasTime && !dropPastTime,
                    startDate = null,
                    blockStart = null,
                    dueBeforeNextClass = false,
                )
            }
        }

    /** 「不做了」：放弃而非完成。 */
    fun dropTasks(
        tasks: List<Task>,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
    ): ChangeSet = updateTasks(tasks.filter { !it.done }, description, now, ids) { it.copy(done = true, dropped = true, doneAt = now) }

    /** 变成另一条任务的子任务（只允许一层，且被拖的任务不能自带子任务）。条件不满足返回空变更集。 */
    fun makeSubtask(
        s: Snapshot,
        task: Task,
        parent: Task,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
    ): ChangeSet {
        val ok = task.id != parent.id && parent.parentId == null && task.parentId != parent.id && s.live().tasks.none { it.parentId == task.id }
        if (!ok) return ChangeSet(ids.next(), description, Source.MANUAL, now, emptyList())
        val order =
            (
                s
                    .live()
                    .tasks
                    .filter { it.parentId == parent.id }
                    .maxOfOrNull { it.sortOrder } ?: 0
            ) + 1
        return updateTasks(listOf(task), description, now, ids) { it.copy(parentId = parent.id, listId = parent.listId, sortOrder = order) }
    }

    /** 完成 / 取消完成待办；重复任务完成后生成下一次实例。 */
    fun toggleTask(
        s: Snapshot,
        task: Task,
        done: Boolean,
        now: Long,
        nowDt: LocalDateTime,
        description: String,
        ids: IdGenerator = Ids,
    ): ChangeSet {
        val changes = mutableListOf<Change>()
        if (done) {
            val (finished, next) = TaskLogic.complete(task, now, nowDt, ids)
            changes += Change.Modify(task, finished)
            if (next != null) changes += Change.Add(next)
        } else {
            changes += Change.Modify(task, TaskLogic.reopen(task, now))
        }
        return ChangeSet(ids.next(), description, Source.MANUAL, now, changes)
    }

    /** 把当前学期的课程复制到新学期（不复制调课记录），新学期成为当前学期。 */
    fun copyToNextSemester(
        s: Snapshot,
        from: Semester,
        name: String,
        week1Monday: LocalDate,
        now: Long,
        description: String,
        ids: IdGenerator = Ids,
    ): ChangeSet {
        val live = s.live()
        val newSem =
            from.copy(
                id = ids.next(),
                name = name,
                week1Monday = week1Monday,
                isCurrent = true,
                isReference = false,
                academicTerm = null,
                updatedAt = now,
            )
        val changes = mutableListOf<Change>()
        live.semesters.filter { it.isCurrent }.forEach { changes += Change.Modify(it, it.copy(isCurrent = false)) }
        changes += Change.Add(newSem)
        live.courses.filter { it.semesterId == from.id }.forEach {
            changes += Change.Add(it.copy(id = ids.next(), semesterId = newSem.id, updatedAt = now))
        }
        return ChangeSet(ids.next(), description, Source.MANUAL, now, changes)
    }

    /**
     * 将待办及其一层子任务保存为可复用模板。
     * 自动清除完成态、放弃态、固定日期、排期时间块与本地附件，保留可复用元数据与子任务顺序。
     */
    fun saveAsTemplate(
        s: Snapshot,
        task: Task,
        templateName: String,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
        subtaskTitlesOverride: List<String>? = null,
    ): ChangeSet {
        val live = s.live()
        val orderedSubtasks =
            (subtaskTitlesOverride ?: TaskLogic.subtasks(live.tasks, task.id).map { it.title })
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        val normalizedReminders = task.effectiveRemindMinutes
        val cleanTitle = task.title.trim()
        val resolvedName = templateName.trim().ifEmpty { cleanTitle }
        val template =
            TaskTemplate(
                id = ids.next(),
                name = resolvedName,
                title = cleanTitle.ifEmpty { resolvedName },
                note = task.note,
                listId = task.listId,
                tags = task.tags,
                priority = task.priority.coerceIn(0, 3),
                estimateMinutes = task.estimateMinutes,
                courseId = task.courseId,
                dueBeforeNextClass = task.courseId != null && task.dueBeforeNextClass,
                remindMinutesList = normalizedReminders,
                remindPersistent = task.remindPersistent && normalizedReminders.isNotEmpty(),
                important = task.important,
                subtaskTitles = orderedSubtasks,
                source = Source.MANUAL,
                updatedAt = now,
            )
        return ChangeSet(ids.next(), description, Source.MANUAL, now, listOf(Change.Add(template)))
    }

    /**
     * 从模板原子实例化父待办及其全部一层子任务（全新 ID、未完成、无固定日期与附件），支持单步撤销。
     * 若模板引用的清单或课程已不存在，自动清空该引用以避免悬空外键。
     * 传入 [draftOverride] 时，优先采用草稿中的标题、时间、重复、提醒、标签、优先级、清单与课程，未填项回退到模板默认值。
     */
    fun instantiateTemplate(
        s: Snapshot,
        template: TaskTemplate,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
        listIdOverride: String? = null,
        draftOverride: TemplateDraftOverride? = null,
    ): ChangeSet {
        val live = s.live()
        val resolvedListId =
            when {
                draftOverride?.listId != null -> draftOverride.listId.takeIf { id -> live.lists.any { it.id == id } }
                listIdOverride != null -> listIdOverride.takeIf { id -> live.lists.any { it.id == id } }
                template.listId != null -> template.listId.takeIf { id -> live.lists.any { it.id == id } }
                else -> null
            }
        val draftCourseId = draftOverride?.courseId?.takeIf { id -> live.courses.any { it.id == id } }
        val resolvedCourseId = draftCourseId ?: template.courseId?.takeIf { id -> live.courses.any { it.id == id } }
        val hasDraftSchedule =
            draftOverride != null &&
                draftCourseId == null &&
                (draftOverride.due != null || draftOverride.blockStart != null || draftOverride.startDate != null)
        val resolvedDueBeforeNextClass =
            when {
                resolvedCourseId == null -> false
                draftOverride?.dueBeforeNextClass != null -> draftOverride.dueBeforeNextClass
                draftCourseId != null -> true
                hasDraftSchedule -> false
                else -> template.dueBeforeNextClass
            }
        val resolvedStartDate = if (draftCourseId != null) null else draftOverride?.startDate
        val resolvedDue = if (draftCourseId != null) null else draftOverride?.due
        val resolvedDueHasTime = resolvedDue != null && draftOverride?.dueHasTime == true
        val resolvedBlockMinutes =
            if (draftCourseId != null || draftOverride?.blockStart == null) {
                null
            } else {
                draftOverride.blockMinutes?.takeIf { it > 0 }
            }
        val resolvedBlockStart = if (resolvedBlockMinutes != null) draftOverride?.blockStart else null
        val draftReminders =
            draftOverride
                ?.remindMinutesList
                ?.takeIf { it.isNotEmpty() }
                ?.let { Reminders.normalize(null, it) }
                ?.takeIf { it.isNotEmpty() }
        val reminders = draftReminders ?: template.effectiveRemindMinutes
        val resolvedRemindPersistent =
            (if (draftReminders != null) draftOverride.remindPersistent == true else template.remindPersistent) &&
                reminders.isNotEmpty()
        val resolvedTags =
            (template.tags + draftOverride?.tags.orEmpty())
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        val resolvedPriority = (draftOverride?.priority?.takeIf { it > 0 } ?: template.priority).coerceIn(0, 3)
        val resolvedTitle =
            draftOverride?.title?.trim()?.takeIf { it.isNotEmpty() }
                ?: template.title.trim().ifEmpty { template.name.trim() }
        val parentId = ids.next()
        val parent =
            Task(
                id = parentId,
                title = resolvedTitle,
                note = template.note,
                listId = resolvedListId,
                tags = resolvedTags,
                priority = resolvedPriority,
                startDate = resolvedStartDate,
                due = resolvedDue,
                dueHasTime = resolvedDueHasTime,
                estimateMinutes = template.estimateMinutes,
                done = false,
                doneAt = null,
                dropped = false,
                parentId = null,
                repeat = draftOverride?.repeat,
                remindMinutes = reminders.firstOrNull(),
                remindPersistent = resolvedRemindPersistent,
                courseId = resolvedCourseId,
                dueBeforeNextClass = resolvedDueBeforeNextClass,
                blockStart = resolvedBlockStart,
                blockMinutes = resolvedBlockMinutes,
                source = Source.MANUAL,
                attachments = emptyList(),
                updatedAt = now,
                remindMinutesList = reminders,
                important = template.important,
            )
        val changes = mutableListOf<Change>(Change.Add(parent))
        template.subtaskTitles
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEachIndexed { idx, subTitle ->
                changes +=
                    Change.Add(
                        Task(
                            id = ids.next(),
                            title = subTitle,
                            listId = resolvedListId,
                            done = false,
                            doneAt = null,
                            dropped = false,
                            parentId = parentId,
                            sortOrder = idx + 1,
                            source = Source.MANUAL,
                            updatedAt = now,
                        ),
                    )
            }
        return ChangeSet(ids.next(), description, Source.MANUAL, now, changes)
    }

    /**
     * 原子复制待办及其一层子任务：生成全新 ID，清除完成与放弃状态，支持单步撤销。
     */
    fun duplicateTask(
        s: Snapshot,
        task: Task,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
        subtaskTitlesOverride: List<String>? = null,
    ): ChangeSet {
        val live = s.live()
        val clonedId = ids.next()
        val cloned =
            task.copy(
                id = clonedId,
                done = false,
                doneAt = null,
                dropped = false,
                attachments = emptyList(),
                updatedAt = now,
                deletedAt = null,
            )
        val changes = mutableListOf<Change>(Change.Add(cloned))
        if (task.parentId == null) {
            if (subtaskTitlesOverride != null) {
                subtaskTitlesOverride
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEachIndexed { idx, subTitle ->
                        changes +=
                            Change.Add(
                                Task(
                                    id = ids.next(),
                                    title = subTitle,
                                    listId = cloned.listId,
                                    done = false,
                                    doneAt = null,
                                    dropped = false,
                                    parentId = clonedId,
                                    sortOrder = idx + 1,
                                    source = Source.MANUAL,
                                    updatedAt = now,
                                ),
                            )
                    }
            } else {
                TaskLogic.subtasks(live.tasks, task.id).forEachIndexed { idx, sub ->
                    changes +=
                        Change.Add(
                            sub.copy(
                                id = ids.next(),
                                listId = cloned.listId,
                                done = false,
                                doneAt = null,
                                dropped = false,
                                parentId = clonedId,
                                sortOrder = idx + 1,
                                attachments = emptyList(),
                                updatedAt = now,
                                deletedAt = null,
                            ),
                        )
                }
            }
        }
        return ChangeSet(ids.next(), description, Source.MANUAL, now, changes)
    }
}
