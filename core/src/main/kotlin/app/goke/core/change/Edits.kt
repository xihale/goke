package app.goke.core.change

import app.goke.core.model.Course
import app.goke.core.model.Record
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.model.TaskTemplate
import app.goke.core.todo.MatrixQuadrant
import app.goke.core.todo.TaskLogic
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import java.time.LocalDate
import java.time.LocalDateTime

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

    /** 删除并级联：课程 → 其调课记录；待办 → 子任务；清单 → 其下待办改为无清单。 */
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

            else -> {}
        }
        return ChangeSet(ids.next(), description, Source.MANUAL, now, changes)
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

    /** 将任务移动到艾森豪威尔四象限的目标象限（自动调整 priority / important / due，保留考试标记）。 */
    fun moveToQuadrant(
        task: Task,
        target: MatrixQuadrant,
        currentDue: LocalDateTime?,
        nowDt: LocalDateTime,
        now: Long,
        description: String,
        ids: IdGenerator = Ids,
        urgencyWindowDays: Int = TaskLogic.DEFAULT_URGENCY_WINDOW_DAYS,
    ): ChangeSet =
        updateTasks(listOf(task), description, now, ids) { t ->
            TaskLogic.movedToQuadrant(
                task = t,
                target = target,
                currentDue = currentDue,
                now = nowDt,
                nowMillis = now,
                urgencyWindowDays = urgencyWindowDays,
            )
        }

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
     */
    fun instantiateTemplate(
        s: Snapshot,
        template: TaskTemplate,
        description: String,
        now: Long,
        ids: IdGenerator = Ids,
        listIdOverride: String? = null,
    ): ChangeSet {
        val live = s.live()
        val resolvedListId =
            when {
                listIdOverride != null -> listIdOverride.takeIf { id -> live.lists.any { it.id == id } }
                template.listId != null -> template.listId.takeIf { id -> live.lists.any { it.id == id } }
                else -> null
            }
        val resolvedCourseId = template.courseId?.takeIf { id -> live.courses.any { it.id == id } }
        val reminders = template.effectiveRemindMinutes
        val parentId = ids.next()
        val parent =
            Task(
                id = parentId,
                title = template.title.trim().ifEmpty { template.name.trim() },
                note = template.note,
                listId = resolvedListId,
                tags = template.tags,
                priority = template.priority.coerceIn(0, 3),
                startDate = null,
                due = null,
                dueHasTime = false,
                estimateMinutes = template.estimateMinutes,
                done = false,
                doneAt = null,
                dropped = false,
                parentId = null,
                repeat = null,
                remindMinutes = reminders.firstOrNull(),
                remindPersistent = template.remindPersistent && reminders.isNotEmpty(),
                courseId = resolvedCourseId,
                dueBeforeNextClass = resolvedCourseId != null && template.dueBeforeNextClass,
                blockStart = null,
                blockMinutes = null,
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
