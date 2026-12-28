package app.goke.core.model

import app.goke.core.recurrence.CourseOccurrenceIndex
import kotlinx.serialization.Serializable

/**
 * 某一时刻的完整数据快照（不含已删除之外的过滤，调用方按需取 live）。
 * 高级修改的 Dry Run 在快照上执行，ChangeSet 在快照上应用与撤销。
 */
@Serializable
data class Snapshot(
    val semesters: List<Semester> = emptyList(),
    val courses: List<Course> = emptyList(),
    val exceptions: List<CourseException> = emptyList(),
    val events: List<Event> = emptyList(),
    val tasks: List<Task> = emptyList(),
    val lists: List<TaskList> = emptyList(),
    val focusSessions: List<FocusSession> = emptyList(),
    val taskTemplates: List<TaskTemplate> = emptyList(),
    val habits: List<Habit> = emptyList(),
    val habitCheckIns: List<HabitCheckIn> = emptyList(),
) {
    val currentSemester: Semester?
        get() =
            semesters.firstOrNull { it.isCurrent && !it.isReference && it.deletedAt == null }
                ?: semesters.firstOrNull { !it.isReference && it.deletedAt == null }

    /** 按可选 [semesterId] 解析目标学期；未传时回退至 [currentSemester]，显式传入但不存在或已删除时返回 null。 */
    fun resolveSemester(semesterId: String? = null): Semester? =
        if (semesterId != null) {
            semesters.firstOrNull { it.id == semesterId && it.deletedAt == null }
        } else {
            currentSemester
        }

    /** 按教务学年学期代码查找非参考、未删除学期；若存在重复绑定，按主学期 > 在读课程数 > 最新更新时间确定性挑选。 */
    fun semesterForTerm(term: String): Semester? {
        val matches = semesters.filter { it.deletedAt == null && !it.isReference && it.academicTerm == term }
        if (matches.size <= 1) return matches.firstOrNull()
        val courseCounts =
            courses
                .asSequence()
                .filter { it.deletedAt == null }
                .groupingBy { it.semesterId }
                .eachCount()
        return matches
            .sortedWith(
                compareByDescending<Semester> { it.isCurrent }
                    .thenByDescending { courseCounts[it.id] ?: 0 }
                    .thenByDescending { it.updatedAt },
            ).first()
    }

    /** 无墓碑时 [live] 直接返回自身，避免每次调用都复制 6 个列表。按实例缓存（copy 后重算）。 */
    private val hasDeleted: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        semesters.any { it.deletedAt != null } ||
            courses.any { it.deletedAt != null } ||
            exceptions.any { it.deletedAt != null } ||
            events.any { it.deletedAt != null } ||
            tasks.any { it.deletedAt != null } ||
            lists.any { it.deletedAt != null } ||
            focusSessions.any { it.deletedAt != null } ||
            taskTemplates.any { it.deletedAt != null } ||
            habits.any { it.deletedAt != null } ||
            habitCheckIns.any { it.deletedAt != null }
    }

    fun live(): Snapshot =
        if (!hasDeleted) {
            this
        } else {
            Snapshot(
                semesters.filter { it.deletedAt == null },
                courses.filter { it.deletedAt == null },
                exceptions.filter { it.deletedAt == null },
                events.filter { it.deletedAt == null },
                tasks.filter { it.deletedAt == null },
                lists.filter { it.deletedAt == null },
                focusSessions.filter { it.deletedAt == null },
                taskTemplates.filter { it.deletedAt == null },
                habits.filter { it.deletedAt == null },
                habitCheckIns.filter { it.deletedAt == null },
            )
        }

    /** 按当前学期懒建课程出现索引，避免跨调用重复展开整学期课次。声明在类体中，不参与 data class 相等性、copy 与序列化。 */
    val courseOccurrenceIndex: CourseOccurrenceIndex? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        currentSemester?.let { sem -> CourseOccurrenceIndex(sem, courses, exceptions) }
    }

    /** 按 id 懒建索引，首次 [find] 后 O(1) 命中。声明在类体中，不参与 data class 相等性、copy 与序列化。 */
    private val byId: Map<String, Record> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val total =
            semesters.size + courses.size + exceptions.size + events.size + tasks.size + lists.size +
                focusSessions.size + taskTemplates.size + habits.size + habitCheckIns.size
        if (total == 0) {
            emptyMap()
        } else {
            HashMap<String, Record>((total * 4) / 3 + 1).apply {
                for (r in semesters) putIfAbsent(r.id, r)
                for (r in courses) putIfAbsent(r.id, r)
                for (r in exceptions) putIfAbsent(r.id, r)
                for (r in events) putIfAbsent(r.id, r)
                for (r in tasks) putIfAbsent(r.id, r)
                for (r in lists) putIfAbsent(r.id, r)
                for (r in focusSessions) putIfAbsent(r.id, r)
                for (r in taskTemplates) putIfAbsent(r.id, r)
                for (r in habits) putIfAbsent(r.id, r)
                for (r in habitCheckIns) putIfAbsent(r.id, r)
            }
        }
    }

    fun recordsOf(type: EntityType): List<Record> =
        when (type) {
            EntityType.SEMESTER -> semesters
            EntityType.LIST -> lists
            EntityType.COURSE -> courses
            EntityType.EXCEPTION -> exceptions
            EntityType.EVENT -> events
            EntityType.TASK -> tasks
            EntityType.FOCUS_SESSION -> focusSessions
            EntityType.TASK_TEMPLATE -> taskTemplates
            EntityType.HABIT -> habits
            EntityType.HABIT_CHECK_IN -> habitCheckIns
        }

    fun allRecords(): List<Record> {
        val out =
            ArrayList<Record>(
                semesters.size + courses.size + exceptions.size + events.size + tasks.size + lists.size +
                    focusSessions.size + taskTemplates.size + habits.size + habitCheckIns.size,
            )
        out.addAll(semesters)
        out.addAll(courses)
        out.addAll(exceptions)
        out.addAll(events)
        out.addAll(tasks)
        out.addAll(lists)
        out.addAll(focusSessions)
        out.addAll(taskTemplates)
        out.addAll(habits)
        out.addAll(habitCheckIns)
        return out
    }

    fun find(id: String): Record? = byId[id]

    /** 插入或替换（按 id）。 */
    fun put(r: Record): Snapshot =
        when (r) {
            is Semester -> copy(semesters = semesters.upsert(r))
            is Course -> copy(courses = courses.upsert(r))
            is CourseException -> copy(exceptions = exceptions.upsert(r))
            is Event -> copy(events = events.upsert(r))
            is Task -> copy(tasks = tasks.upsert(r))
            is TaskList -> copy(lists = lists.upsert(r))
            is FocusSession -> copy(focusSessions = focusSessions.upsert(r))
            is TaskTemplate -> copy(taskTemplates = taskTemplates.upsert(r))
            is Habit -> copy(habits = habits.upsert(r))
            is HabitCheckIn -> copy(habitCheckIns = habitCheckIns.upsert(r))
        }

    /** 物理移除（仅用于撤销「新增」）。 */
    fun purge(r: Record): Snapshot =
        when (r) {
            is Semester -> copy(semesters = semesters.filterNot { it.id == r.id })
            is Course -> copy(courses = courses.filterNot { it.id == r.id })
            is CourseException -> copy(exceptions = exceptions.filterNot { it.id == r.id })
            is Event -> copy(events = events.filterNot { it.id == r.id })
            is Task -> copy(tasks = tasks.filterNot { it.id == r.id })
            is TaskList -> copy(lists = lists.filterNot { it.id == r.id })
            is FocusSession -> copy(focusSessions = focusSessions.filterNot { it.id == r.id })
            is TaskTemplate -> copy(taskTemplates = taskTemplates.filterNot { it.id == r.id })
            is Habit -> copy(habits = habits.filterNot { it.id == r.id })
            is HabitCheckIn -> copy(habitCheckIns = habitCheckIns.filterNot { it.id == r.id })
        }

    /** 批量插入或替换（按 id），仅对涉及的实体类型物化一次 LinkedHashMap，保持原顺序语义。 */
    fun putAll(records: Collection<Record>): Snapshot =
        when (records.size) {
            0 -> this
            1 -> put(records.first())
            else -> batch { for (r in records) put(r) }
        }

    /** 批量物理移除（按 id），仅对涉及的实体类型物化一次 LinkedHashMap，保持剩余记录相对顺序。 */
    fun purgeAll(records: Collection<Record>): Snapshot =
        when (records.size) {
            0 -> this
            1 -> purge(records.first())
            else -> batch { for (r in records) purge(r) }
        }

    /** 单次 O(N + M) 批量变更入口：仅对触及的记录类型物化 LinkedHashMap，未触及列表直接复用原引用。 */
    fun batch(block: Batch.() -> Unit): Snapshot = Batch(this).apply(block).build()

    class Batch internal constructor(
        private val base: Snapshot,
    ) {
        private var semesters: LinkedHashMap<String, Semester>? = null
        private var courses: LinkedHashMap<String, Course>? = null
        private var exceptions: LinkedHashMap<String, CourseException>? = null
        private var events: LinkedHashMap<String, Event>? = null
        private var tasks: LinkedHashMap<String, Task>? = null
        private var lists: LinkedHashMap<String, TaskList>? = null
        private var focusSessions: LinkedHashMap<String, FocusSession>? = null
        private var taskTemplates: LinkedHashMap<String, TaskTemplate>? = null
        private var habits: LinkedHashMap<String, Habit>? = null
        private var habitCheckIns: LinkedHashMap<String, HabitCheckIn>? = null

        private fun <T : Record> List<T>.toLinkedMap(): LinkedHashMap<String, T> {
            val map = LinkedHashMap<String, T>((size * 4) / 3 + 1)
            for (item in this) {
                map[item.id] = item
            }
            return map
        }

        private fun semestersMap(): LinkedHashMap<String, Semester> = semesters ?: base.semesters.toLinkedMap().also { semesters = it }

        private fun coursesMap(): LinkedHashMap<String, Course> = courses ?: base.courses.toLinkedMap().also { courses = it }

        private fun exceptionsMap(): LinkedHashMap<String, CourseException> = exceptions ?: base.exceptions.toLinkedMap().also { exceptions = it }

        private fun eventsMap(): LinkedHashMap<String, Event> = events ?: base.events.toLinkedMap().also { events = it }

        private fun tasksMap(): LinkedHashMap<String, Task> = tasks ?: base.tasks.toLinkedMap().also { tasks = it }

        private fun listsMap(): LinkedHashMap<String, TaskList> = lists ?: base.lists.toLinkedMap().also { lists = it }

        private fun focusSessionsMap(): LinkedHashMap<String, FocusSession> = focusSessions ?: base.focusSessions.toLinkedMap().also { focusSessions = it }

        private fun taskTemplatesMap(): LinkedHashMap<String, TaskTemplate> = taskTemplates ?: base.taskTemplates.toLinkedMap().also { taskTemplates = it }

        private fun habitsMap(): LinkedHashMap<String, Habit> = habits ?: base.habits.toLinkedMap().also { habits = it }

        private fun habitCheckInsMap(): LinkedHashMap<String, HabitCheckIn> = habitCheckIns ?: base.habitCheckIns.toLinkedMap().also { habitCheckIns = it }

        fun put(r: Record) {
            when (r) {
                is Semester -> semestersMap()[r.id] = r
                is Course -> coursesMap()[r.id] = r
                is CourseException -> exceptionsMap()[r.id] = r
                is Event -> eventsMap()[r.id] = r
                is Task -> tasksMap()[r.id] = r
                is TaskList -> listsMap()[r.id] = r
                is FocusSession -> focusSessionsMap()[r.id] = r
                is TaskTemplate -> taskTemplatesMap()[r.id] = r
                is Habit -> habitsMap()[r.id] = r
                is HabitCheckIn -> habitCheckInsMap()[r.id] = r
            }
        }

        fun purge(r: Record) {
            when (r) {
                is Semester -> semestersMap().remove(r.id)
                is Course -> coursesMap().remove(r.id)
                is CourseException -> exceptionsMap().remove(r.id)
                is Event -> eventsMap().remove(r.id)
                is Task -> tasksMap().remove(r.id)
                is TaskList -> listsMap().remove(r.id)
                is FocusSession -> focusSessionsMap().remove(r.id)
                is TaskTemplate -> taskTemplatesMap().remove(r.id)
                is Habit -> habitsMap().remove(r.id)
                is HabitCheckIn -> habitCheckInsMap().remove(r.id)
            }
        }

        internal fun build(): Snapshot {
            if (semesters == null &&
                courses == null &&
                exceptions == null &&
                events == null &&
                tasks == null &&
                lists == null &&
                focusSessions == null &&
                taskTemplates == null &&
                habits == null &&
                habitCheckIns == null
            ) {
                return base
            }
            return Snapshot(
                semesters = semesters?.values?.let(::ArrayList) ?: base.semesters,
                courses = courses?.values?.let(::ArrayList) ?: base.courses,
                exceptions = exceptions?.values?.let(::ArrayList) ?: base.exceptions,
                events = events?.values?.let(::ArrayList) ?: base.events,
                tasks = tasks?.values?.let(::ArrayList) ?: base.tasks,
                lists = lists?.values?.let(::ArrayList) ?: base.lists,
                focusSessions = focusSessions?.values?.let(::ArrayList) ?: base.focusSessions,
                taskTemplates = taskTemplates?.values?.let(::ArrayList) ?: base.taskTemplates,
                habits = habits?.values?.let(::ArrayList) ?: base.habits,
                habitCheckIns = habitCheckIns?.values?.let(::ArrayList) ?: base.habitCheckIns,
            )
        }
    }

    private fun <T : Record> List<T>.upsert(item: T): List<T> {
        val idx = indexOfFirst { it.id == item.id }
        return if (idx < 0) this + item else toMutableList().also { it[idx] = item }
    }
}

/** 实体类型名（用于变更集展示与按父子依赖顺序遍历快照集合）。 */
enum class EntityType { SEMESTER, LIST, COURSE, EXCEPTION, EVENT, TASK, FOCUS_SESSION, TASK_TEMPLATE, HABIT, HABIT_CHECK_IN }

val Record.entityType: EntityType
    get() =
        when (this) {
            is Semester -> EntityType.SEMESTER
            is Course -> EntityType.COURSE
            is CourseException -> EntityType.EXCEPTION
            is Event -> EntityType.EVENT
            is Task -> EntityType.TASK
            is TaskList -> EntityType.LIST
            is FocusSession -> EntityType.FOCUS_SESSION
            is TaskTemplate -> EntityType.TASK_TEMPLATE
            is Habit -> EntityType.HABIT
            is HabitCheckIn -> EntityType.HABIT_CHECK_IN
        }

val Record.displayTitle: String
    get() =
        when (this) {
            is Semester -> {
                name
            }

            is Course -> {
                name
            }

            is CourseException -> {
                "#$week"
            }

            is Event -> {
                title
            }

            is Task -> {
                title
            }

            is TaskList -> {
                name
            }

            is FocusSession -> {
                "${focusedMinutes}m"
            }

            is TaskTemplate -> {
                name
            }

            is Habit -> {
                name
            }

            is HabitCheckIn -> {
                date.toString()
            }
        }
