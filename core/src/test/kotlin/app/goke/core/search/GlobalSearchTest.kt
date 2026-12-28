package app.goke.core.search

import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

class GlobalSearchTest {
    private val semester =
        Semester(
            id = "sem-1",
            name = "2026秋季学期",
            week1Monday = LocalDate.of(2026, 9, 7),
        )

    private val baseSnapshot =
        Snapshot(
            semesters = listOf(semester),
            courses =
                listOf(
                    Course(
                        id = "c-algo",
                        semesterId = "sem-1",
                        name = "数据结构与算法",
                        teacher = "张教授",
                        room = "教二-301",
                        dayOfWeek = 1,
                        startPeriod = 1,
                        endPeriod = 2,
                        weeks = (1..16).toSet(),
                        note = "每周五提交实验报告",
                    ),
                    Course(
                        id = "c-algo-exam",
                        semesterId = "sem-1",
                        name = "算法期中考试",
                        teacher = "张教授",
                        room = "教一-105",
                        dayOfWeek = 3,
                        startPeriod = 3,
                        endPeriod = 4,
                        weeks = setOf(9),
                        kind = EventKind.EXAM,
                    ),
                    Course(
                        id = "c-deleted",
                        semesterId = "sem-1",
                        name = "已删除的高等数学",
                        teacher = "张教授",
                        room = "教二-301",
                        dayOfWeek = 2,
                        startPeriod = 1,
                        endPeriod = 2,
                        weeks = setOf(1),
                        deletedAt = 123456L,
                    ),
                ),
            events =
                listOf(
                    Event(
                        id = "e-club",
                        title = "ACM 社团宣讲会",
                        start = LocalDateTime.of(2026, 9, 15, 19, 0),
                        end = LocalDateTime.of(2026, 9, 15, 21, 0),
                        location = "大礼堂-B201",
                        category = "社团",
                        note = "带上算法笔记",
                    ),
                    Event(
                        id = "e-exam",
                        title = "线性代数期末考试",
                        start = LocalDateTime.of(2026, 12, 20, 9, 0),
                        end = LocalDateTime.of(2026, 12, 20, 11, 0),
                        location = "工学馆-402",
                        category = "考试",
                        kind = EventKind.EXAM,
                    ),
                    Event(
                        id = "e-deleted",
                        title = "已取消的考试",
                        start = LocalDateTime.of(2026, 12, 21, 9, 0),
                        end = LocalDateTime.of(2026, 12, 21, 11, 0),
                        kind = EventKind.EXAM,
                        deletedAt = 999L,
                    ),
                ),
            lists =
                listOf(
                    TaskList(id = "l-hw", name = "作业"),
                    TaskList(id = "l-life", name = "生活"),
                ),
            tasks =
                listOf(
                    Task(
                        id = "t-hw1",
                        title = "完成链表实验",
                        note = "注意边界条件",
                        listId = "l-hw",
                        tags = listOf("实验", "urgent"),
                        priority = 3,
                        courseId = "c-algo",
                    ),
                    Task(
                        id = "t-hw1-sub",
                        title = "编写单元测试用例",
                        parentId = "t-hw1",
                    ),
                    Task(
                        id = "t-parcel",
                        title = "取菜鸟快递",
                        listId = "l-life",
                        source = Source.PARCEL,
                        extra = mapOf("code" to "5-2-8841", "place" to "西区菜鸟驿站", "company" to "顺丰"),
                    ),
                    Task(
                        id = "t-exam",
                        title = "大学英语四级考试",
                        priority = 3,
                        extra = mapOf("kind" to "EXAM", "location" to "教三-208"),
                    ),
                    Task(
                        id = "t-deleted",
                        title = "已删除的链表实验",
                        listId = "l-hw",
                        tags = listOf("urgent"),
                        priority = 3,
                        deletedAt = 888L,
                    ),
                ),
        )

    @Test
    fun `matches courses by teacher and room and excludes tombstones`() {
        val byTeacher = GlobalSearch.search(baseSnapshot, "张教授")
        assertEquals(listOf("c-algo"), byTeacher.courses.map { it.id })
        assertEquals(listOf("c-algo-exam"), byTeacher.exams.map { it.id })
        assertTrue(byTeacher.allHits().none { it.id == "c-deleted" })

        val byRoom = GlobalSearch.search(baseSnapshot, "教二-301")
        assertEquals(listOf("c-algo"), byRoom.courses.map { it.id })
        assertEquals(1, byRoom.totalCount)
    }

    @Test
    fun `classifies exams across courses events and tasks`() {
        val result = GlobalSearch.search(baseSnapshot, "考试")
        assertEquals(setOf("c-algo-exam", "e-exam", "t-exam"), result.exams.map { it.id }.toSet())
        assertTrue(result.courses.isEmpty())
        assertTrue(result.events.isEmpty())
        assertTrue(result.todos.isEmpty())

        val filteredExams = GlobalSearch.search(baseSnapshot, "考试", GlobalSearchCategory.EXAMS)
        assertEquals(3, filteredExams.exams.size)
        assertEquals(3, filteredExams.totalCount)
    }

    @Test
    fun `matches events by location and category`() {
        val byLoc = GlobalSearch.search(baseSnapshot, "大礼堂")
        assertEquals(listOf("e-club"), byLoc.events.map { it.id })

        val byCat = GlobalSearch.search(baseSnapshot, "社团")
        assertEquals(listOf("e-club"), byCat.events.map { it.id })
    }

    @Test
    fun `matches todos by structured tokens subtasks linked course and parcel metadata`() {
        val structured = GlobalSearch.search(baseSnapshot, "#作业 @urgent !high")
        assertEquals(listOf("t-hw1"), structured.todos.map { it.id })
        assertTrue(structured.courses.isEmpty())
        assertTrue(structured.events.isEmpty())

        val bySubtask = GlobalSearch.search(baseSnapshot, "单元测试")
        assertEquals(listOf("t-hw1"), bySubtask.todos.map { it.id })

        val byLinkedCourse = GlobalSearch.search(baseSnapshot, "数据结构")
        assertEquals(listOf("c-algo"), byLinkedCourse.courses.map { it.id })
        assertEquals(listOf("t-hw1"), byLinkedCourse.todos.map { it.id })

        val byParcel = GlobalSearch.search(baseSnapshot, "8841")
        assertEquals(listOf("t-parcel"), byParcel.todos.map { it.id })

        val byCourier = GlobalSearch.search(baseSnapshot, "顺丰")
        assertEquals(listOf("t-parcel"), byCourier.todos.map { it.id })
    }

    @Test
    fun `ranks exact and prefix title matches ahead of substring and note matches`() {
        val snap =
            Snapshot(
                courses =
                    listOf(
                        Course(id = "c-note", semesterId = "sem-1", name = "计算机基础", note = "包含算法导论", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1)),
                        Course(id = "c-sub", semesterId = "sem-1", name = "数据结构与算法", dayOfWeek = 1, startPeriod = 3, endPeriod = 4, weeks = setOf(1)),
                        Course(id = "c-prefix", semesterId = "sem-1", name = "算法设计与分析", dayOfWeek = 2, startPeriod = 1, endPeriod = 2, weeks = setOf(1)),
                        Course(id = "c-exact", semesterId = "sem-1", name = "算法", dayOfWeek = 3, startPeriod = 1, endPeriod = 2, weeks = setOf(1)),
                    ),
            )
        val res = GlobalSearch.search(snap, "算法")
        assertEquals(listOf("c-exact", "c-prefix", "c-sub", "c-note"), res.courses.map { it.id })
    }

    @Test
    fun `respects category filter and blank query returns empty`() {
        assertTrue(GlobalSearch.search(baseSnapshot, "   ").isEmpty)

        val onlyTodos = GlobalSearch.search(baseSnapshot, "算法", GlobalSearchCategory.TODOS)
        assertTrue(onlyTodos.courses.isEmpty())
        assertTrue(onlyTodos.exams.isEmpty())
        assertTrue(onlyTodos.events.isEmpty())
        assertEquals(listOf("t-hw1"), onlyTodos.todos.map { it.id })
    }

    @Test
    fun `completes full semester search well under 50ms`() {
        val courses =
            (1..120).map { i ->
                Course(
                    id = "c-$i",
                    semesterId = "sem-1",
                    name = "专业课程 $i",
                    teacher = "教师$i",
                    room = "教学楼-${100 + i}",
                    dayOfWeek = (i % 5) + 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = (1..16).toSet(),
                    note = "备注信息 $i",
                )
            }
        val events =
            (1..150).map { i ->
                Event(
                    id = "e-$i",
                    title = "校园活动 $i",
                    start = LocalDateTime.of(2026, 10, 1, 10, 0).plusDays(i.toLong()),
                    end = LocalDateTime.of(2026, 10, 1, 11, 0).plusDays(i.toLong()),
                    location = "报告厅-$i",
                    kind = if (i % 10 == 0) EventKind.EXAM else EventKind.NORMAL,
                )
            }
        val tasks =
            (1..300).map { i ->
                Task(
                    id = "t-$i",
                    title = "待办任务 $i",
                    note = "详细说明 $i",
                    tags = listOf("标签${i % 10}"),
                    priority = i % 4,
                    courseId = "c-${(i % 120) + 1}",
                )
            }
        val bigSnap = Snapshot(semesters = listOf(semester), courses = courses, events = events, tasks = tasks)
        // Warmup
        GlobalSearch.search(bigSnap, "10")
        val startNs = System.nanoTime()
        val result = GlobalSearch.search(bigSnap, "10")
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue(result.totalCount > 0)
        assertTrue(elapsedMs < 50L, "Expected search < 50ms, took ${elapsedMs}ms")
    }

    @Test
    fun `pre-indexed search matches GlobalSearch across entities filters tombstones and tie-breaking`() {
        val richSnap =
            baseSnapshot.copy(
                courses =
                    baseSnapshot.courses +
                        listOf(
                            Course(
                                id = "c-tie-b",
                                semesterId = "sem-1",
                                name = "Beta Lab",
                                teacher = "Prof. Tie",
                                room = "R-1",
                                dayOfWeek = 1,
                                startPeriod = 1,
                                endPeriod = 2,
                                weeks = setOf(1),
                            ),
                            Course(
                                id = "c-tie-a",
                                semesterId = "sem-1",
                                name = "alpha lab",
                                teacher = "Prof. Tie",
                                room = "R-2",
                                dayOfWeek = 1,
                                startPeriod = 3,
                                endPeriod = 4,
                                weeks = setOf(1),
                            ),
                            Course(
                                id = "c-tie-a2",
                                semesterId = "sem-1",
                                name = "ALPHA LAB",
                                teacher = "Prof. Tie",
                                room = "R-3",
                                dayOfWeek = 2,
                                startPeriod = 1,
                                endPeriod = 2,
                                weeks = setOf(1),
                            ),
                        ),
                lists =
                    baseSnapshot.lists +
                        listOf(
                            TaskList(id = "l-deleted", name = "已删清单", deletedAt = 777L),
                        ),
                tasks =
                    baseSnapshot.tasks +
                        listOf(
                            Task(
                                id = "t-hw1-sub-del",
                                title = "已删除子任务关键字",
                                parentId = "t-hw1",
                                deletedAt = 666L,
                            ),
                            Task(
                                id = "t-done-tie",
                                title = "Lab Report",
                                listId = "l-deleted",
                                courseId = "c-deleted",
                                done = true,
                                extra = mapOf("pickupCode" to "PK-99", "pickupPlace" to "东区驿站"),
                            ),
                            Task(
                                id = "t-undone-tie",
                                title = "lab report",
                                listId = "l-hw",
                                tags = listOf("URGENT", "lab"),
                                priority = 2,
                                done = false,
                            ),
                        ),
            )

        val index = GlobalSearch.buildIndex(richSnap)
        val queries =
            listOf(
                "",
                "   ",
                "!",
                "张教授",
                "考试",
                "大礼堂",
                "社团",
                "#作业 @urgent !high",
                "#作业 @urgent 链表",
                "@lab !mid",
                "#已删清单",
                "已删除子任务关键字",
                "已删除的高等数学",
                "单元测试",
                "数据结构",
                "8841",
                "顺丰",
                "pk-99",
                "东区驿站",
                "lab",
                "alpha lab",
                "算法 笔记",
                "report",
            )

        for (query in queries) {
            for (category in GlobalSearchCategory.entries) {
                val direct = GlobalSearch.search(richSnap, query, category)
                val indexed = index.search(query, category)
                assertEquals(
                    direct,
                    indexed,
                    "Mismatch for query='$query', category=$category",
                )
            }
        }

        // Verify deterministic case-insensitive title tie-breaking followed by id
        val tieResult = index.search("lab", GlobalSearchCategory.COURSES)
        assertEquals(listOf("c-tie-a", "c-tie-a2", "c-tie-b"), tieResult.courses.map { it.id })
    }

    @Test
    fun `pre-indexed 10-character typing sequence on 2200 records matches direct search and is fast`() {
        val lists =
            (1..20).map { i ->
                TaskList(id = "l-$i", name = "清单-$i")
            }
        val courses =
            (1..400).map { i ->
                Course(
                    id = "c-$i",
                    semesterId = "sem-1",
                    name = if (i % 25 == 0) "Algorithms Design $i" else "专业课程 $i",
                    teacher = "教师$i",
                    room = "教学楼-${100 + i}",
                    dayOfWeek = (i % 5) + 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = (1..16).toSet(),
                    note = "课程备注 algorithms $i",
                    kind = if (i % 20 == 0) EventKind.EXAM else EventKind.NORMAL,
                )
            }
        val events =
            (1..500).map { i ->
                Event(
                    id = "e-$i",
                    title = if (i % 30 == 0) "Algorithms Seminar $i" else "校园活动 $i",
                    start = LocalDateTime.of(2026, 10, 1, 10, 0).plusDays((i % 90).toLong()),
                    end = LocalDateTime.of(2026, 10, 1, 11, 0).plusDays((i % 90).toLong()),
                    location = "报告厅-$i",
                    category = "活动${i % 8}",
                    note = "活动说明 $i",
                    kind = if (i % 15 == 0) EventKind.EXAM else EventKind.NORMAL,
                )
            }
        val topTasks =
            (1..1100).map { i ->
                Task(
                    id = "t-$i",
                    title = if (i % 20 == 0) "Algorithms Homework $i" else "待办任务 $i",
                    note = "详细说明 $i",
                    listId = "l-${(i % 20) + 1}",
                    tags = listOf("标签${i % 10}", "study"),
                    priority = i % 4,
                    courseId = "c-${(i % 400) + 1}",
                    extra =
                        if (i % 10 == 0) {
                            mapOf("code" to "A-$i", "place" to "驿站${i % 5}", "location" to "教一-$i")
                        } else {
                            emptyMap()
                        },
                )
            }
        val subtasks =
            (1..200).map { i ->
                Task(
                    id = "st-$i",
                    title = if (i % 10 == 0) "Algorithms Subtask $i" else "子任务 $i",
                    parentId = "t-$i",
                )
            }
        // 400 + 500 + 1100 + 200 = 2,200 live searchable records
        val snap =
            Snapshot(
                semesters = listOf(semester),
                lists = lists,
                courses = courses,
                events = events,
                tasks = topTasks + subtasks,
            )
        val fullQuery = "algorithms"
        val prefixes = (1..fullQuery.length).map { len -> fullQuery.substring(0, len) }

        // Warmup both paths
        val warmupIndex = GlobalSearch.buildIndex(snap)
        for (prefix in prefixes) {
            GlobalSearch.search(snap, prefix)
            warmupIndex.search(prefix)
        }

        // Measure per-keystroke unindexed search (rebuilding index on each keystroke)
        val unindexedStartNs = System.nanoTime()
        val directResults = prefixes.map { prefix -> GlobalSearch.search(snap, prefix) }
        val unindexedElapsedNs = System.nanoTime() - unindexedStartNs

        // Measure pre-indexed search (build once, query 10 keystrokes)
        val index = GlobalSearch.buildIndex(snap)
        val indexedStartNs = System.nanoTime()
        val indexedResults = prefixes.map { prefix -> index.search(prefix) }
        val indexedElapsedNs = System.nanoTime() - indexedStartNs

        assertEquals(directResults, indexedResults)
        assertTrue(indexedResults.last().totalCount > 0)
        assertTrue(
            indexedElapsedNs < unindexedElapsedNs,
            "Expected pre-indexed 10-char search (${indexedElapsedNs / 1_000_000.0}ms) " +
                "to be faster than unindexed (${unindexedElapsedNs / 1_000_000.0}ms)",
        )
    }

    @Test
    fun `course subtitles include trimmed semester name when multiple live semesters exist`() {
        val semPast =
            Semester(
                id = "sem-past",
                name = "  2025秋季学期  ",
                week1Monday = LocalDate.of(2025, 9, 1),
                isCurrent = false,
            )
        val semCurrent =
            Semester(
                id = "sem-current",
                name = "2026春季学期",
                week1Monday = LocalDate.of(2026, 3, 2),
                isCurrent = true,
            )
        val snap =
            Snapshot(
                semesters = listOf(semPast, semCurrent),
                courses =
                    listOf(
                        Course(
                            id = "c-past",
                            semesterId = semPast.id,
                            name = "计算机网络",
                            teacher = "王老师",
                            room = "教二-204",
                            dayOfWeek = 1,
                            startPeriod = 1,
                            endPeriod = 2,
                            weeks = setOf(1, 2),
                        ),
                        Course(
                            id = "c-current-no-meta",
                            semesterId = semCurrent.id,
                            name = "计算机网络实验",
                            teacher = "",
                            room = "",
                            dayOfWeek = 2,
                            startPeriod = 3,
                            endPeriod = 4,
                            weeks = setOf(1),
                        ),
                        Course(
                            id = "c-past-exam",
                            semesterId = semPast.id,
                            name = "计算机网络期末考试",
                            teacher = "王老师",
                            room = "教一-101",
                            dayOfWeek = 5,
                            startPeriod = 1,
                            endPeriod = 2,
                            weeks = setOf(16),
                            kind = EventKind.EXAM,
                        ),
                    ),
            )

        val result = GlobalSearch.buildIndex(snap).search("计算机网络")
        val byId = result.allHits().associateBy { it.id }
        assertEquals("王老师 · 教二-204 · 2025秋季学期", byId.getValue("c-past").subtitle)
        assertEquals("2026春季学期", byId.getValue("c-current-no-meta").subtitle)
        assertEquals("王老师 · 教一-101 · 2025秋季学期", byId.getValue("c-past-exam").subtitle)
    }

    @Test
    fun `course subtitles omit semester name when only one live semester exists`() {
        val semDeleted =
            Semester(
                id = "sem-deleted",
                name = "已删除学期",
                week1Monday = LocalDate.of(2025, 3, 3),
                deletedAt = 999L,
            )
        val snap = baseSnapshot.copy(semesters = listOf(semester, semDeleted))

        val result = GlobalSearch.buildIndex(snap).search("数据结构")
        val courseHit = result.courses.single { it.id == "c-algo" }
        assertEquals("张教授 · 教二-301", courseHit.subtitle)
    }
}
