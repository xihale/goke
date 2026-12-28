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
 * 面向单份 [Snapshot] 的预归一化跨实体搜索索引：一次性过滤墓碑、构建关联查找表、
 * 预计算副标题与小写字段，避免每次按键重复分配与大小写转换。
 */
class GlobalSearchIndex internal constructor(
    private val courses: List<IndexedCourse>,
    private val examCourses: List<IndexedCourse>,
    private val events: List<IndexedEvent>,
    private val examEvents: List<IndexedEvent>,
    private val todos: List<IndexedTask>,
    private val examTasks: List<IndexedTask>,
) {
    fun search(
        rawQuery: String,
        category: GlobalSearchCategory = GlobalSearchCategory.ALL,
    ): GlobalSearchResult {
        val trimmed = rawQuery.trim()
        val parsed = TodoSearch.parse(trimmed)
        if (parsed.isEmpty) {
            return GlobalSearchResult(query = trimmed, category = category)
        }
        return searchParsed(trimmed, parsed, category)
    }

    internal fun searchParsed(
        trimmed: String,
        parsed: TodoQuery,
        category: GlobalSearchCategory,
    ): GlobalSearchResult {
        val hasStructuredTaskFilters =
            parsed.lists.isNotEmpty() || parsed.tags.isNotEmpty() || parsed.priority != null
        val fullWordsQuery = parsed.words.joinToString(" ")

        val courseHits = mutableListOf<ScoredHit>()
        val examHits = mutableListOf<ScoredHit>()
        val eventHits = mutableListOf<ScoredHit>()
        val todoHits = mutableListOf<ScoredHit>()

        // 1. Courses (normal courses -> COURSES, exam courses -> EXAMS)
        if (!hasStructuredTaskFilters) {
            if (category == GlobalSearchCategory.ALL || category == GlobalSearchCategory.COURSES) {
                for (entry in courses) {
                    val score = scoreCourse(entry, parsed.words, fullWordsQuery) ?: continue
                    courseHits += ScoredHit(entry.toHit(score), entry.nameLower)
                }
            }
            if (category == GlobalSearchCategory.ALL || category == GlobalSearchCategory.EXAMS) {
                for (entry in examCourses) {
                    val score = scoreCourse(entry, parsed.words, fullWordsQuery) ?: continue
                    examHits += ScoredHit(entry.toHit(score), entry.nameLower)
                }
            }
        }

        // 2. Events (normal/countdown/shift -> EVENTS, exam events -> EXAMS)
        if (!hasStructuredTaskFilters) {
            if (category == GlobalSearchCategory.ALL || category == GlobalSearchCategory.EVENTS) {
                for (entry in events) {
                    val score = scoreEvent(entry, parsed.words, fullWordsQuery) ?: continue
                    eventHits += ScoredHit(entry.toHit(score), entry.titleLower)
                }
            }
            if (category == GlobalSearchCategory.ALL || category == GlobalSearchCategory.EXAMS) {
                for (entry in examEvents) {
                    val score = scoreEvent(entry, parsed.words, fullWordsQuery) ?: continue
                    examHits += ScoredHit(entry.toHit(score), entry.titleLower)
                }
            }
        }

        // 3. Top-level Tasks (exam tasks -> EXAMS, regular tasks -> TODOS)
        if (category == GlobalSearchCategory.ALL || category == GlobalSearchCategory.TODOS) {
            for (entry in todos) {
                val score = scoreTask(entry, parsed, fullWordsQuery) ?: continue
                todoHits += ScoredHit(entry.toHit(score), entry.titleLower)
            }
        }
        if (category == GlobalSearchCategory.ALL || category == GlobalSearchCategory.EXAMS) {
            for (entry in examTasks) {
                val score = scoreTask(entry, parsed, fullWordsQuery) ?: continue
                examHits += ScoredHit(entry.toHit(score), entry.titleLower)
            }
        }

        return GlobalSearchResult(
            query = trimmed,
            category = category,
            courses = sortAndUnwrap(courseHits),
            exams = sortAndUnwrap(examHits),
            events = sortAndUnwrap(eventHits),
            todos = sortAndUnwrap(todoHits),
        )
    }

    internal class IndexedCourse(
        val course: Course,
        val targetCategory: GlobalSearchCategory,
        val subtitle: String,
        val nameLower: String,
        val teacherLower: String,
        val roomLower: String,
        val noteLower: String,
    ) {
        fun toHit(score: Int): GlobalSearchHit =
            GlobalSearchHit(
                id = course.id,
                category = targetCategory,
                entityKind = GlobalSearchEntityKind.COURSE,
                title = course.name,
                subtitle = subtitle,
                score = score,
                course = course,
                semesterId = course.semesterId,
            )
    }

    internal class IndexedEvent(
        val event: Event,
        val targetCategory: GlobalSearchCategory,
        val eventDate: LocalDate,
        val subtitle: String,
        val titleLower: String,
        val locationLower: String,
        val categoryLower: String,
        val noteLower: String,
    ) {
        fun toHit(score: Int): GlobalSearchHit =
            GlobalSearchHit(
                id = event.id,
                category = targetCategory,
                entityKind = GlobalSearchEntityKind.EVENT,
                title = event.title,
                subtitle = subtitle,
                score = score,
                event = event,
                eventDate = eventDate,
            )
    }

    internal class IndexedTask(
        val task: Task,
        val targetCategory: GlobalSearchCategory,
        val subtitle: String,
        val titleLower: String,
        val noteLower: String,
        val listLower: String?,
        val courseLower: String,
        val tagsLower: List<String>,
        val parcelFieldsLower: List<String>,
        val subTitlesLower: List<String>,
    ) {
        fun toHit(score: Int): GlobalSearchHit =
            GlobalSearchHit(
                id = task.id,
                category = targetCategory,
                entityKind = GlobalSearchEntityKind.TASK,
                title = task.title,
                subtitle = subtitle,
                score = score,
                task = task,
            )
    }

    private class ScoredHit(
        val hit: GlobalSearchHit,
        val titleLower: String,
    )

    companion object {
        private val scoredHitComparator =
            compareByDescending<ScoredHit> { it.hit.score }
                .thenBy { it.titleLower }
                .thenBy { it.hit.id }

        private fun sortAndUnwrap(hits: MutableList<ScoredHit>): List<GlobalSearchHit> {
            if (hits.isEmpty()) return emptyList()
            if (hits.size > 1) {
                hits.sortWith(scoredHitComparator)
            }
            val out = ArrayList<GlobalSearchHit>(hits.size)
            for (scored in hits) {
                out.add(scored.hit)
            }
            return out
        }

        private fun scoreCourse(
            entry: IndexedCourse,
            words: List<String>,
            fullWordsQuery: String,
        ): Int? {
            if (words.isEmpty()) return null
            val name = entry.nameLower
            var score = if (fullWordsQuery.isNotEmpty() && name == fullWordsQuery) 100 else 0
            for (w in words) {
                val wordScore =
                    when {
                        name == w -> 100
                        name.startsWith(w) -> 60
                        name.contains(w) -> 40
                        entry.teacherLower.contains(w) || entry.roomLower.contains(w) -> 20
                        entry.noteLower.contains(w) -> 10
                        else -> return null
                    }
                score += wordScore
            }
            return score
        }

        private fun scoreEvent(
            entry: IndexedEvent,
            words: List<String>,
            fullWordsQuery: String,
        ): Int? {
            if (words.isEmpty()) return null
            val title = entry.titleLower
            var score = if (fullWordsQuery.isNotEmpty() && title == fullWordsQuery) 100 else 0
            for (w in words) {
                val wordScore =
                    when {
                        title == w -> 100
                        title.startsWith(w) -> 60
                        title.contains(w) -> 40
                        entry.locationLower.contains(w) || entry.categoryLower.contains(w) -> 20
                        entry.noteLower.contains(w) -> 10
                        else -> return null
                    }
                score += wordScore
            }
            return score
        }

        private fun scoreTask(
            entry: IndexedTask,
            query: TodoQuery,
            fullWordsQuery: String,
        ): Int? {
            val lowerList = entry.listLower
            if (query.lists.isNotEmpty() && query.lists.any { lowerList?.contains(it) != true }) {
                return null
            }
            val lowerTags = entry.tagsLower
            if (query.tags.isNotEmpty() && query.tags.any { t -> lowerTags.none { it.contains(t) } }) {
                return null
            }
            if (query.priority != null && entry.task.priority != query.priority) {
                return null
            }

            val title = entry.titleLower
            var score = if (!entry.task.done) 5 else 0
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

                        entry.courseLower.contains(w) ||
                            (lowerList != null && lowerList.contains(w)) ||
                            lowerTags.any { it.contains(w) } ||
                            entry.parcelFieldsLower.any { it.contains(w) } -> 20

                        entry.subTitlesLower.any { it.contains(w) } -> 15

                        entry.noteLower.contains(w) -> 10

                        else -> return null
                    }
                score += wordScore
            }
            return score
        }
    }
}

/**
 * 纯内存跨实体搜索引擎：直接扫描 [Snapshot.live] 中的课程、考试、日程与待办，
 * 复用 [TodoSearch] 的 `#清单` / `@标签` / `!优先级` 语法，并按相关性确定性排序。
 */
object GlobalSearch {
    /** 针对给定 [snapshot] 一次性预建可复用搜索索引。 */
    fun buildIndex(snapshot: Snapshot): GlobalSearchIndex {
        val live = snapshot.live()

        val coursesById = HashMap<String, Course>(live.courses.size * 4 / 3 + 1)
        for (c in live.courses) {
            coursesById[c.id] = c
        }
        val listsById = HashMap<String, TaskList>(live.lists.size * 4 / 3 + 1)
        for (l in live.lists) {
            listsById[l.id] = l
        }
        val subtasksByParent = HashMap<String, MutableList<String>>()
        for (t in live.tasks) {
            val pid = t.parentId ?: continue
            subtasksByParent.getOrPut(pid) { ArrayList() }.add(t.title.lowercase())
        }

        val showSemesterInSubtitle = live.semesters.size > 1
        val semesterNamesById =
            if (showSemesterInSubtitle) {
                HashMap<String, String>(live.semesters.size * 4 / 3 + 1).apply {
                    for (s in live.semesters) {
                        val trimmed = s.name.trim()
                        if (trimmed.isNotEmpty()) {
                            this[s.id] = trimmed
                        }
                    }
                }
            } else {
                emptyMap()
            }

        val indexedCourses = ArrayList<GlobalSearchIndex.IndexedCourse>(live.courses.size)
        val indexedExamCourses = ArrayList<GlobalSearchIndex.IndexedCourse>()
        for (course in live.courses) {
            val targetCat = if (course.isExam) GlobalSearchCategory.EXAMS else GlobalSearchCategory.COURSES
            val semesterName = if (showSemesterInSubtitle) semesterNamesById[course.semesterId] else null
            val subtitle =
                listOfNotNull(course.teacher, course.room, semesterName)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(" · ")
            val entry =
                GlobalSearchIndex.IndexedCourse(
                    course = course,
                    targetCategory = targetCat,
                    subtitle = subtitle,
                    nameLower = course.name.lowercase(),
                    teacherLower = course.teacher.lowercase(),
                    roomLower = course.room.lowercase(),
                    noteLower = course.note.lowercase(),
                )
            if (targetCat == GlobalSearchCategory.EXAMS) {
                indexedExamCourses += entry
            } else {
                indexedCourses += entry
            }
        }

        val indexedEvents = ArrayList<GlobalSearchIndex.IndexedEvent>(live.events.size)
        val indexedExamEvents = ArrayList<GlobalSearchIndex.IndexedEvent>()
        for (event in live.events) {
            val targetCat = if (event.kind == EventKind.EXAM) GlobalSearchCategory.EXAMS else GlobalSearchCategory.EVENTS
            val subtitle =
                listOf(event.location, event.category)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(" · ")
            val entry =
                GlobalSearchIndex.IndexedEvent(
                    event = event,
                    targetCategory = targetCat,
                    eventDate = event.start.toLocalDate(),
                    subtitle = subtitle,
                    titleLower = event.title.lowercase(),
                    locationLower = event.location.lowercase(),
                    categoryLower = event.category.lowercase(),
                    noteLower = event.note.lowercase(),
                )
            if (targetCat == GlobalSearchCategory.EXAMS) {
                indexedExamEvents += entry
            } else {
                indexedEvents += entry
            }
        }

        val indexedTodos = ArrayList<GlobalSearchIndex.IndexedTask>(live.tasks.size)
        val indexedExamTasks = ArrayList<GlobalSearchIndex.IndexedTask>()
        for (task in live.tasks) {
            if (task.parentId != null) continue
            val targetCat = if (task.isExam) GlobalSearchCategory.EXAMS else GlobalSearchCategory.TODOS
            val listName = task.listId?.let { listsById[it]?.name }
            val linkedCourseName = task.courseId?.let { coursesById[it]?.name }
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
            val tagsLower = if (task.tags.isEmpty()) emptyList() else task.tags.map { it.lowercase() }
            val parcelFieldsLower =
                if (task.extra.isEmpty()) {
                    emptyList()
                } else {
                    listOfNotNull(
                        task.extra["code"],
                        task.extra["pickupCode"],
                        task.extra["place"],
                        task.extra["pickupPlace"],
                        task.extra["company"],
                        task.extra["location"],
                    ).map { it.lowercase() }
                }
            val subTitlesLower = subtasksByParent[task.id] ?: emptyList()
            val entry =
                GlobalSearchIndex.IndexedTask(
                    task = task,
                    targetCategory = targetCat,
                    subtitle = subtitle,
                    titleLower = task.title.lowercase(),
                    noteLower = task.note.lowercase(),
                    listLower = listName?.lowercase(),
                    courseLower = linkedCourseName?.lowercase() ?: "",
                    tagsLower = tagsLower,
                    parcelFieldsLower = parcelFieldsLower,
                    subTitlesLower = subTitlesLower,
                )
            if (targetCat == GlobalSearchCategory.EXAMS) {
                indexedExamTasks += entry
            } else {
                indexedTodos += entry
            }
        }

        return GlobalSearchIndex(
            courses = indexedCourses,
            examCourses = indexedExamCourses,
            events = indexedEvents,
            examEvents = indexedExamEvents,
            todos = indexedTodos,
            examTasks = indexedExamTasks,
        )
    }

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
        return buildIndex(snapshot).searchParsed(trimmed, parsed, category)
    }
}
