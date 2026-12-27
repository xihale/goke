package app.goke.core.search

import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.todo.TodoQuery
import app.goke.core.todo.TodoSearch
import java.time.LocalDate

/** 跨实体全局搜索分类筛选。 */
enum class GlobalSearchCategory {
    ALL,
    COURSES,
    EXAMS,
    EVENTS,
    TODOS,
}

/** 命中记录的底层实体类型，决定点击后路由到的目标页面/抽屉。 */
enum class GlobalSearchEntityKind {
    COURSE,
    EVENT,
    TASK,
}

/** 单条跨实体搜索命中结果。 */
data class GlobalSearchHit(
    val id: String,
    val category: GlobalSearchCategory,
    val entityKind: GlobalSearchEntityKind,
    val title: String,
    val subtitle: String,
    val score: Int,
    val course: Course? = null,
    val event: Event? = null,
    val task: Task? = null,
    val eventDate: LocalDate? = null,
    val semesterId: String? = null,
)

/** 分组后的跨实体搜索结果，顺序固定为 课程 → 考试 → 日程 → 待办。 */
data class GlobalSearchResult(
    val query: String,
    val category: GlobalSearchCategory,
    val courses: List<GlobalSearchHit> = emptyList(),
    val exams: List<GlobalSearchHit> = emptyList(),
    val events: List<GlobalSearchHit> = emptyList(),
    val todos: List<GlobalSearchHit> = emptyList(),
) {
    val totalCount: Int
        get() = courses.size + exams.size + events.size + todos.size

    val isEmpty: Boolean
        get() = totalCount == 0

    fun allHits(): List<GlobalSearchHit> =
        ArrayList<GlobalSearchHit>(totalCount).apply {
            addAll(courses)
            addAll(exams)
            addAll(events)
            addAll(todos)
        }
}

/**
 * 纯内存跨实体搜索引擎：直接扫描 [Snapshot.live] 中的课程、考试、日程与待办，
 * 复用 [TodoSearch] 的 `#清单` / `@标签` / `!优先级` 语法，并按相关性确定性排序。
 */
object GlobalSearch {
    private val hitComparator =
        compareByDescending<GlobalSearchHit> { it.score }
            .thenBy { it.title.lowercase() }
            .thenBy { it.id }

    fun search(
        snapshot: Snapshot,
        rawQuery: String,
        category: GlobalSearchCategory = GlobalSearchCategory.ALL,
    ): GlobalSearchResult {
        val trimmed = rawQuery.trim()
        val parsed = TodoSearch.parse(trimmed)
        if (parsed.isEmpty) {
            return GlobalSearchResult(query = trimmed, category = category)
        }

        val live = snapshot.live()
        val hasStructuredTaskFilters =
            parsed.lists.isNotEmpty() || parsed.tags.isNotEmpty() || parsed.priority != null
        val fullWordsQuery = parsed.words.joinToString(" ")

        val coursesById = HashMap<String, Course>(live.courses.size * 4 / 3 + 1)
        for (c in live.courses) {
            coursesById[c.id] = c
        }
        val listsById = HashMap<String, TaskList>(live.lists.size * 4 / 3 + 1)
        for (l in live.lists) {
            listsById[l.id] = l
        }
        val subtasksByParent = HashMap<String, MutableList<Task>>()
        for (t in live.tasks) {
            val pid = t.parentId ?: continue
            subtasksByParent.getOrPut(pid) { ArrayList() }.add(t)
        }

        val courseHits = mutableListOf<GlobalSearchHit>()
        val examHits = mutableListOf<GlobalSearchHit>()
        val eventHits = mutableListOf<GlobalSearchHit>()
        val todoHits = mutableListOf<GlobalSearchHit>()

        // 1. Courses (normal courses -> COURSES, exam courses -> EXAMS)
        if (!hasStructuredTaskFilters &&
            (category == GlobalSearchCategory.ALL || category == GlobalSearchCategory.COURSES || category == GlobalSearchCategory.EXAMS)
        ) {
            for (course in live.courses) {
                val targetCat = if (course.isExam) GlobalSearchCategory.EXAMS else GlobalSearchCategory.COURSES
                if (category != GlobalSearchCategory.ALL && category != targetCat) continue
                val score = scoreCourse(course, parsed.words, fullWordsQuery) ?: continue
                val subtitle =
                    listOf(course.teacher, course.room)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .joinToString(" · ")
                val hit =
                    GlobalSearchHit(
                        id = course.id,
                        category = targetCat,
                        entityKind = GlobalSearchEntityKind.COURSE,
                        title = course.name,
                        subtitle = subtitle,
                        score = score,
                        course = course,
                        semesterId = course.semesterId,
                    )
                if (targetCat == GlobalSearchCategory.EXAMS) examHits += hit else courseHits += hit
            }
        }

        // 2. Events (normal/countdown/shift -> EVENTS, exam events -> EXAMS)
        if (!hasStructuredTaskFilters &&
            (category == GlobalSearchCategory.ALL || category == GlobalSearchCategory.EVENTS || category == GlobalSearchCategory.EXAMS)
        ) {
            for (event in live.events) {
                val targetCat = if (event.kind == EventKind.EXAM) GlobalSearchCategory.EXAMS else GlobalSearchCategory.EVENTS
                if (category != GlobalSearchCategory.ALL && category != targetCat) continue
                val score = scoreEvent(event, parsed.words, fullWordsQuery) ?: continue
                val subtitle =
                    listOf(event.location, event.category)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .joinToString(" · ")
                val hit =
                    GlobalSearchHit(
                        id = event.id,
                        category = targetCat,
                        entityKind = GlobalSearchEntityKind.EVENT,
                        title = event.title,
                        subtitle = subtitle,
                        score = score,
                        event = event,
                        eventDate = event.start.toLocalDate(),
                    )
                if (targetCat == GlobalSearchCategory.EXAMS) examHits += hit else eventHits += hit
            }
        }

        // 3. Top-level Tasks (exam tasks -> EXAMS, regular tasks -> TODOS)
        if (category == GlobalSearchCategory.ALL || category == GlobalSearchCategory.TODOS || category == GlobalSearchCategory.EXAMS) {
            for (task in live.tasks) {
                if (task.parentId != null) continue
                val targetCat = if (task.isExam) GlobalSearchCategory.EXAMS else GlobalSearchCategory.TODOS
                if (category != GlobalSearchCategory.ALL && category != targetCat) continue
                val subs = subtasksByParent[task.id].orEmpty()
                val listName = task.listId?.let { listsById[it]?.name }
                val linkedCourseName = task.courseId?.let { coursesById[it]?.name }
                val score =
                    scoreTask(
                        task = task,
                        subs = subs,
                        listName = listName,
                        linkedCourseName = linkedCourseName,
                        query = parsed,
                        fullWordsQuery = fullWordsQuery,
                    ) ?: continue
                val subtitle =
                    listOfNotNull(
                        linkedCourseName?.trim()?.takeIf { it.isNotEmpty() },
                        listName?.trim()?.takeIf { it.isNotEmpty() },
                        task.extra["location"]?.trim()?.takeIf { it.isNotEmpty() },
                        task.extra["code"]?.trim()?.takeIf { it.isNotEmpty() }
                            ?: task.extra["pickupCode"]?.trim()?.takeIf { it.isNotEmpty() },
                        task.extra["place"]?.trim()?.takeIf { it.isNotEmpty() }
                            ?: task.extra["pickupPlace"]?.trim()?.takeIf { it.isNotEmpty() },
                    ).distinct().joinToString(" · ")
                val hit =
                    GlobalSearchHit(
                        id = task.id,
                        category = targetCat,
                        entityKind = GlobalSearchEntityKind.TASK,
                        title = task.title,
                        subtitle = subtitle,
                        score = score,
                        task = task,
                    )
                if (targetCat == GlobalSearchCategory.EXAMS) examHits += hit else todoHits += hit
            }
        }

        courseHits.sortWith(hitComparator)
        examHits.sortWith(hitComparator)
        eventHits.sortWith(hitComparator)
        todoHits.sortWith(hitComparator)

        return GlobalSearchResult(
            query = trimmed,
            category = category,
            courses = courseHits,
            exams = examHits,
            events = eventHits,
            todos = todoHits,
        )
    }

    private fun scoreCourse(
        course: Course,
        words: List<String>,
        fullWordsQuery: String,
    ): Int? {
        if (words.isEmpty()) return null
        val name = course.name.lowercase()
        val teacher = course.teacher.lowercase()
        val room = course.room.lowercase()
        val note = course.note.lowercase()

        var score = if (fullWordsQuery.isNotEmpty() && name == fullWordsQuery) 100 else 0
        for (w in words) {
            val wordScore =
                when {
                    name == w -> 100
                    name.startsWith(w) -> 60
                    name.contains(w) -> 40
                    teacher.contains(w) || room.contains(w) -> 20
                    note.contains(w) -> 10
                    else -> return null
                }
            score += wordScore
        }
        return score
    }

    private fun scoreEvent(
        event: Event,
        words: List<String>,
        fullWordsQuery: String,
    ): Int? {
        if (words.isEmpty()) return null
        val title = event.title.lowercase()
        val location = event.location.lowercase()
        val category = event.category.lowercase()
        val note = event.note.lowercase()

        var score = if (fullWordsQuery.isNotEmpty() && title == fullWordsQuery) 100 else 0
        for (w in words) {
            val wordScore =
                when {
                    title == w -> 100
                    title.startsWith(w) -> 60
                    title.contains(w) -> 40
                    location.contains(w) || category.contains(w) -> 20
                    note.contains(w) -> 10
                    else -> return null
                }
            score += wordScore
        }
        return score
    }

    private fun scoreTask(
        task: Task,
        subs: List<Task>,
        listName: String?,
        linkedCourseName: String?,
        query: TodoQuery,
        fullWordsQuery: String,
    ): Int? {
        val lowerList = listName?.lowercase()
        if (query.lists.isNotEmpty() && query.lists.any { lowerList?.contains(it) != true }) {
            return null
        }
        val lowerTags = task.tags.map { it.lowercase() }
        if (query.tags.isNotEmpty() && query.tags.any { t -> lowerTags.none { it.contains(t) } }) {
            return null
        }
        if (query.priority != null && task.priority != query.priority) {
            return null
        }

        val title = task.title.lowercase()
        val note = task.note.lowercase()
        val courseLower = linkedCourseName?.lowercase() ?: ""
        val parcelFields =
            listOfNotNull(
                task.extra["code"],
                task.extra["pickupCode"],
                task.extra["place"],
                task.extra["pickupPlace"],
                task.extra["company"],
                task.extra["location"],
            ).map { it.lowercase() }
        val subTitles = subs.map { it.title.lowercase() }

        var score = if (!task.done) 5 else 0
        if (query.lists.isNotEmpty()) score += 20
        if (query.tags.isNotEmpty()) score += 20
        if (query.priority != null) score += 20

        if (fullWordsQuery.isNotEmpty() && title == fullWordsQuery) {
            score += 100
        }
        for (w in query.words) {
            val wordScore =
                when {
                    title == w -> 100

                    title.startsWith(w) -> 60

                    title.contains(w) -> 40

                    courseLower.contains(w) ||
                        (lowerList != null && lowerList.contains(w)) ||
                        lowerTags.any { it.contains(w) } ||
                        parcelFields.any { it.contains(w) } -> 20

                    subTitles.any { it.contains(w) } -> 15

                    note.contains(w) -> 10

                    else -> return null
                }
            score += wordScore
        }
        return score
    }
}
