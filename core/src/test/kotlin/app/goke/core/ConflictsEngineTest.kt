package app.goke.core

import app.goke.core.change.Conflict
import app.goke.core.change.Conflicts
import app.goke.core.change.SlotClash
import app.goke.core.change.clashesOf
import app.goke.core.change.repeatInstances
import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Freq
import app.goke.core.model.Recurrence
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.EventExpander
import app.goke.core.time.SemesterCalendar
import org.junit.jupiter.api.Tag
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConflictsEngineTest {
    private val sem = Semester("sem1", "2026秋", LocalDate.of(2026, 8, 31), totalWeeks = 20)

    private fun course(
        id: String,
        name: String,
        dow: Int = 1,
        sp: Int = 1,
        ep: Int = 2,
        weeks: Set<Int> = (1..20).toSet(),
        kind: EventKind = EventKind.NORMAL,
        startTime: LocalTime? = null,
        endTime: LocalTime? = null,
    ) = Course(
        id = id,
        semesterId = sem.id,
        name = name,
        dayOfWeek = dow,
        startPeriod = sp,
        endPeriod = ep,
        weeks = weeks,
        kind = kind,
        startTime = startTime,
        endTime = endTime,
    )

    private data class RefSlot(
        val ownerId: String,
        val title: String,
        val start: LocalDateTime,
        val end: LocalDateTime,
    )

    /** Reference unbucketed implementation matching the pre-bucketing Conflicts.detect semantics. */
    private fun referenceDetect(
        snapshot: Snapshot,
        focusIds: Set<String>,
        limit: Int = 30,
    ): List<Conflict> {
        if (focusIds.isEmpty() || limit <= 0) return emptyList()
        val live = snapshot.live()
        val semester = live.currentSemester ?: return emptyList()
        val cal = SemesterCalendar(semester)
        val from = cal.weekStart(1)
        val to = cal.weekEnd(cal.totalWeeks)
        val slots = mutableListOf<RefSlot>()
        for (o in CourseExpander.occurrences(semester, live.courses, live.exceptions, from, to)) {
            slots += RefSlot(o.course.id, o.course.name, o.start, o.end)
        }
        for (e in live.events.filter { !it.allDay }) {
            for (o in EventExpander.occurrences(e, from, to)) {
                slots += RefSlot(e.id, e.title, o.start, o.end)
            }
        }
        val focus = slots.filter { it.ownerId in focusIds }
        val result = mutableListOf<Conflict>()
        val seen = mutableSetOf<String>()
        for (a in focus) {
            for (b in slots) {
                if (a.ownerId == b.ownerId) continue
                if (a.start < b.end && b.start < a.end) {
                    val key = listOf(a.ownerId, b.ownerId).sorted().joinToString("|") + a.start.toLocalDate()
                    if (seen.add(key)) {
                        result += Conflict(a.ownerId, a.title, b.ownerId, b.title, maxOf(a.start, b.start))
                        if (result.size >= limit) return result
                    }
                }
            }
        }
        return result
    }

    /** Reference unbucketed implementation matching the pre-bucketing clashesOf semantics. */
    private fun referenceClashesOf(
        snapshot: Snapshot,
        excludeId: String?,
        instances: List<LocalDate>,
        start: LocalTime,
        minutes: Int,
        limit: Int = 6,
    ): List<SlotClash> {
        if (instances.isEmpty() || minutes <= 0 || limit <= 0) return emptyList()
        val live = snapshot.live()
        val from = instances.min()
        val maxDate = instances.max()
        val maxEnd = LocalDateTime.of(maxDate, start).plusMinutes(minutes.toLong())
        val to = if (maxEnd.isAfter(LocalDateTime.of(maxDate, start))) maxEnd.minusNanos(1).toLocalDate() else maxDate
        val taken = mutableListOf<RefSlot>()
        live.currentSemester?.let { semester ->
            for (o in CourseExpander.occurrences(semester, live.courses, live.exceptions, from, to)) {
                taken += RefSlot(o.course.id, o.course.name, o.start, o.end)
            }
        }
        for (t in live.tasks) {
            if (t.id == excludeId || t.done) continue
            val b = t.blockStart ?: continue
            taken += RefSlot(t.id, t.title, b, b.plusMinutes((t.blockMinutes ?: 60).toLong()))
        }
        val out = mutableListOf<SlotClash>()
        val seen = mutableSetOf<String>()
        for (d in instances) {
            val a0 = LocalDateTime.of(d, start)
            val a1 = a0.plusMinutes(minutes.toLong())
            for (s in taken) {
                if (a0 < s.end && s.start < a1 && seen.add(s.ownerId + d)) {
                    out += SlotClash(maxOf(a0, s.start), s.title, s.ownerId !in live.tasks.map { it.id })
                }
            }
        }
        return out.sortedBy { it.at }.take(limit)
    }

    @Test
    fun `detect handles multi-slot focusIds with parity and deduplication`() {
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses =
                    listOf(
                        course("c1", "高等数学", dow = 1, sp = 1, ep = 2, weeks = setOf(1, 2)),
                        course("c2", "线性代数", dow = 3, sp = 3, ep = 4, weeks = setOf(1, 2)),
                        // Two focus slots for the same edited course: one overlaps c1, one overlaps c2, plus a third overlapping slot1
                        course("f1", "新课程", dow = 1, sp = 2, ep = 3, weeks = setOf(1, 2)),
                        course("f2", "新课程", dow = 3, sp = 3, ep = 4, weeks = setOf(1)),
                        course("f3", "新课程", dow = 1, sp = 2, ep = 3, weeks = setOf(1)),
                    ),
            )
        val focusIds = setOf("f1", "f2", "f3")
        val actual = Conflicts.detect(snap, focusIds)
        val expected = referenceDetect(snap, focusIds)
        assertEquals(expected, actual)
        // f1 overlaps c1 on w1 & w2 (2), f1 overlaps f3 on w1 (1), f2 overlaps c2 on w1 (1), f3 overlaps c1 on w1 (1)
        assertEquals(5, actual.size)
        assertTrue(Conflicts.detect(snap, emptySet()).isEmpty())
        assertTrue(Conflicts.detect(snap, focusIds, limit = 0).isEmpty())
    }

    @Test
    fun `detect handles overnight, multi-day, and midnight-ending events without missed or false overlaps`() {
        val day1 = sem.week1Monday
        val day2 = day1.plusDays(1)
        val day3 = day1.plusDays(2)

        val overnight =
            Event(
                id = "ev-overnight",
                title = "通宵黑客松",
                start = LocalDateTime.of(day1, LocalTime.of(22, 0)),
                end = LocalDateTime.of(day2, LocalTime.of(9, 0)),
            )
        val multiDay =
            Event(
                id = "ev-multiday",
                title = "三天竞赛",
                start = LocalDateTime.of(day1, LocalTime.of(14, 0)),
                end = LocalDateTime.of(day3, LocalTime.of(12, 0)),
            )
        val midnightEnding =
            Event(
                id = "ev-midnight-end",
                title = "晚间自习",
                start = LocalDateTime.of(day2, LocalTime.of(21, 0)),
                end = LocalDateTime.of(day3, LocalTime.MIDNIGHT),
            )
        val midnightStarting =
            Event(
                id = "ev-midnight-start",
                title = "零点抢票",
                start = LocalDateTime.of(day3, LocalTime.MIDNIGHT),
                end = LocalDateTime.of(day3, LocalTime.of(1, 0)),
            )
        val day2MorningCourse = course("c-day2", "早八课程", dow = 2, sp = 1, ep = 2, weeks = setOf(1))
        val day3MorningCourse = course("c-day3", "周三早八", dow = 3, sp = 1, ep = 2, weeks = setOf(1))

        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(day2MorningCourse, day3MorningCourse),
                events = listOf(overnight, multiDay, midnightEnding, midnightStarting),
            )

        // Overnight event overlaps day2 morning course (08:00-09:40) on day2 and ev-multiday on day1
        val overnightActual = Conflicts.detect(snap, setOf("ev-overnight"))
        assertEquals(
            referenceDetect(snap, setOf("ev-overnight")).toSet(),
            overnightActual.toSet(),
        )
        assertTrue(overnightActual.any { it.bId == "c-day2" })

        // Multi-day event overlaps day2 and day3 courses
        val multiActual = Conflicts.detect(snap, setOf("ev-multiday"))
        assertEquals(referenceDetect(snap, setOf("ev-multiday")).toSet(), multiActual.toSet())
        assertTrue(multiActual.any { it.bId == "c-day2" })
        assertTrue(multiActual.any { it.bId == "c-day3" })

        // Midnight-ending event [day2 21:00, day3 00:00) must NOT conflict with [day3 00:00, day3 01:00)
        val midnightSnap =
            Snapshot(
                semesters = listOf(sem),
                events = listOf(midnightEnding, midnightStarting),
            )
        assertTrue(Conflicts.detect(midnightSnap, setOf("ev-midnight-end")).isEmpty())
        assertTrue(Conflicts.detect(midnightSnap, setOf("ev-midnight-start")).isEmpty())
    }

    @Test
    fun `detect respects limit early exit and preserves exam promotion`() {
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses =
                    listOf(
                        course("c-math", "高等数学", dow = 1, sp = 1, ep = 2, weeks = (1..20).toSet()),
                        course("c-exam", "期中考试：高等数学", dow = 1, sp = 1, ep = 2, weeks = setOf(10), kind = EventKind.EXAM),
                        course("c-clash", "冲突实验", dow = 1, sp = 1, ep = 2, weeks = (1..20).toSet()),
                    ),
            )

        // Exam promotion: same-course exam does not conflict with its regular session, only with c-clash
        val examConflicts = Conflicts.detect(snap, setOf("c-exam"))
        assertEquals(1, examConflicts.size)
        assertEquals("c-clash", examConflicts.single().bId)

        // Limit early exit: 20 weeks of clashes capped at limit = 4
        val capped = Conflicts.detect(snap, setOf("c-clash"), limit = 4)
        assertEquals(4, capped.size)
        assertEquals(referenceDetect(snap, setOf("c-clash"), limit = 4), capped)
    }

    @Test
    fun `clashesOf handles overnight task blocks, course vs task flags, excludeId, done tasks, and limit early exit`() {
        val day1 = sem.week1Monday
        val day2 = day1.plusDays(1)
        val day3 = day1.plusDays(2)

        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses =
                    listOf(
                        course("c-mon", "高等数学", dow = 1, sp = 1, ep = 2, weeks = (1..10).toSet()),
                        course(
                            "c-late",
                            "夜间实验",
                            dow = 2,
                            sp = 1,
                            ep = 1,
                            weeks = setOf(1),
                            startTime = LocalTime.of(0, 30),
                            endTime = LocalTime.of(1, 30),
                        ),
                    ),
                tasks =
                    listOf(
                        Task(
                            id = "t-self",
                            title = "正在编辑的待办",
                            blockStart = LocalDateTime.of(day1, LocalTime.of(8, 0)),
                            blockMinutes = 60,
                        ),
                        Task(
                            id = "t-done",
                            title = "已完成待办",
                            blockStart = LocalDateTime.of(day1, LocalTime.of(8, 0)),
                            blockMinutes = 60,
                            done = true,
                        ),
                        Task(
                            id = "t-active",
                            title = "小组讨论",
                            blockStart = LocalDateTime.of(day1, LocalTime.of(8, 30)),
                            blockMinutes = 60,
                        ),
                        Task(
                            id = "t-overnight",
                            title = "跨夜任务",
                            blockStart = LocalDateTime.of(day2, LocalTime.of(23, 0)),
                            blockMinutes = 120,
                        ),
                    ),
            )

        // 1. Course vs task flag accuracy + excludeId + done filtering
        val morningClashes = clashesOf(snap, excludeId = "t-self", instances = listOf(day1), start = LocalTime.of(8, 15), minutes = 60)
        assertEquals(referenceClashesOf(snap, "t-self", listOf(day1), LocalTime.of(8, 15), 60), morningClashes)
        assertEquals(2, morningClashes.size)
        val courseClash = morningClashes.single { it.title == "高等数学" }
        val taskClash = morningClashes.single { it.title == "小组讨论" }
        assertTrue(courseClash.course)
        assertFalse(taskClash.course)

        // 2. Incoming overnight block (day1 23:30 + 90m -> day2 01:00) clashes with course on day2 00:30
        val overnightIncoming = clashesOf(snap, excludeId = null, instances = listOf(day1), start = LocalTime.of(23, 30), minutes = 90)
        assertEquals(1, overnightIncoming.size)
        assertEquals("夜间实验", overnightIncoming.single().title)
        assertTrue(overnightIncoming.single().course)
        assertEquals(LocalDateTime.of(day2, LocalTime.of(0, 30)), overnightIncoming.single().at)

        // 3. Existing overnight task (day2 23:00 + 120m -> day3 01:00) clashes with morning block on day3 00:15
        val overnightExisting = clashesOf(snap, excludeId = null, instances = listOf(day3), start = LocalTime.of(0, 15), minutes = 60)
        assertEquals(1, overnightExisting.size)
        assertEquals("跨夜任务", overnightExisting.single().title)
        assertFalse(overnightExisting.single().course)
        assertEquals(LocalDateTime.of(day3, LocalTime.of(0, 15)), overnightExisting.single().at)

        // 4. Unsorted instances + limit early exit returns exact earliest clashes
        val tenMondaysReversed = (0L until 10L).map { day1.plusWeeks(it) }.reversed()
        val limited = clashesOf(snap, excludeId = "t-self", instances = tenMondaysReversed, start = LocalTime.of(8, 15), minutes = 60, limit = 4)
        val expectedLimited = referenceClashesOf(snap, "t-self", tenMondaysReversed, LocalTime.of(8, 15), 60, limit = 4)
        assertEquals(expectedLimited, limited)
        assertEquals(4, limited.size)
        assertTrue(limited.zipWithNext().all { (a, b) -> !a.at.isAfter(b.at) })
    }

    private data class FullSemesterFixture(
        val snapshot: Snapshot,
        val focusIds: Set<String>,
        val instances: List<LocalDate>,
    )

    private fun fullSemesterFixture(): FullSemesterFixture {
        val cal = SemesterCalendar(sem)
        val courses = mutableListOf<Course>()
        var cid = 0
        for (dow in 1..5) {
            for (slot in 0 until 5) {
                val sp = slot * 2 + 1
                courses +=
                    course(
                        id = "c-${cid++}",
                        name = "课程-$dow-$sp",
                        dow = dow,
                        sp = sp,
                        ep = sp + 1,
                        weeks = (1..20).toSet(),
                    )
            }
        }
        // Add a multi-slot focus course that conflicts on week 19 & 20 (so detect scans through most of semester)
        courses += course("focus-a", "编辑课", dow = 1, sp = 1, ep = 2, weeks = (1..20).toSet())
        courses += course("focus-b", "编辑课", dow = 4, sp = 5, ep = 6, weeks = (1..20).toSet())

        val events =
            (0 until 4).map { idx ->
                Event(
                    id = "ev-$idx",
                    title = "周会-$idx",
                    start = LocalDateTime.of(cal.weekStart(1).plusDays(idx.toLong()), LocalTime.of(19, 0)),
                    end = LocalDateTime.of(cal.weekStart(1).plusDays(idx.toLong()), LocalTime.of(20, 30)),
                    recurrence = Recurrence(freq = Freq.WEEKLY, interval = 1, until = cal.weekEnd(20)),
                )
            }

        val tasks =
            (0 until 400).map { i ->
                val dayOffset = (i % 140).toLong()
                val hour = 8 + (i % 12)
                Task(
                    id = "t-$i",
                    title = "待办-$i",
                    blockStart = LocalDateTime.of(cal.weekStart(1).plusDays(dayOffset), LocalTime.of(hour, 0)),
                    blockMinutes = 60,
                )
            }

        val snap = Snapshot(semesters = listOf(sem), courses = courses, events = events, tasks = tasks)
        val focusIds = setOf("focus-a", "focus-b")
        val instances = repeatInstances(cal.weekStart(1), Freq.DAILY, cal.weekStart(1).plusDays(120), cap = 120)
        return FullSemesterFixture(snap, focusIds, instances)
    }

    @Test
    fun `full 20-week semester confirms parity for detect and clashesOf`() {
        val (snap, focusIds, instances) = fullSemesterFixture()

        assertEquals(referenceDetect(snap, focusIds, limit = 100), Conflicts.detect(snap, focusIds, limit = 100))
        assertEquals(
            referenceClashesOf(snap, excludeId = null, instances = instances, start = LocalTime.of(10, 0), minutes = 60, limit = 6),
            clashesOf(snap, excludeId = null, instances = instances, start = LocalTime.of(10, 0), minutes = 60, limit = 6),
        )
    }

    @Tag("benchmark")
    @Test
    fun `benchmark full 20-week semester timings for detect and clashesOf`() {
        val (snap, focusIds, instances) = fullSemesterFixture()

        // Warmup JIT
        repeat(5) {
            referenceDetect(snap, focusIds, limit = 100)
            Conflicts.detect(snap, focusIds, limit = 100)
            referenceClashesOf(snap, null, instances, LocalTime.of(10, 0), 60, limit = 6)
            clashesOf(snap, null, instances, LocalTime.of(10, 0), 60, limit = 6)
        }

        val iterations = 15
        var checksum = 0

        val refDetectStart = System.nanoTime()
        repeat(iterations) { checksum += referenceDetect(snap, focusIds, limit = 100).size }
        val refDetectMs = (System.nanoTime() - refDetectStart) / 1_000_000.0

        val optDetectStart = System.nanoTime()
        repeat(iterations) { checksum += Conflicts.detect(snap, focusIds, limit = 100).size }
        val optDetectMs = (System.nanoTime() - optDetectStart) / 1_000_000.0

        val refClashStart = System.nanoTime()
        repeat(iterations) { checksum += referenceClashesOf(snap, null, instances, LocalTime.of(10, 0), 60, limit = 6).size }
        val refClashMs = (System.nanoTime() - refClashStart) / 1_000_000.0

        val optClashStart = System.nanoTime()
        repeat(iterations) { checksum += clashesOf(snap, null, instances, LocalTime.of(10, 0), 60, limit = 6).size }
        val optClashMs = (System.nanoTime() - optClashStart) / 1_000_000.0

        assertTrue(checksum > 0)
        println(
            "ConflictsEngine benchmark (${iterations}x): " +
                "detect bucketed=${"%.2f".format(optDetectMs)}ms vs ref=${"%.2f".format(refDetectMs)}ms, " +
                "clashesOf bucketed=${"%.2f".format(optClashMs)}ms vs ref=${"%.2f".format(refClashMs)}ms",
        )
    }
}
