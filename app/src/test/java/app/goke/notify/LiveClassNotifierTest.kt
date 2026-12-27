package app.goke.notify

import app.goke.core.agenda.NextUps
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class LiveClassNotifierTest {
    private val monday = LocalDate.of(2026, 3, 2)

    private fun baseSnapshot(
        courses: List<Course>,
        tasks: List<Task> = emptyList(),
    ): Snapshot {
        val semester =
            Semester(
                id = "sem-1",
                name = "2026 Spring",
                week1Monday = monday,
                totalWeeks = 16,
                periods =
                    listOf(
                        PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                        PeriodTime(2, LocalTime.of(8, 55), LocalTime.of(9, 40)),
                        PeriodTime(3, LocalTime.of(10, 0), LocalTime.of(10, 45)),
                        PeriodTime(4, LocalTime.of(10, 55), LocalTime.of(11, 40)),
                    ),
                isCurrent = true,
            )
        return Snapshot(
            semesters = listOf(semester),
            courses = courses,
            tasks = tasks,
        )
    }

    private fun course(
        id: String,
        name: String,
        dayOfWeek: Int = 1,
        startPeriod: Int = 1,
        endPeriod: Int = 2,
        room: String = "A101",
        note: String = "",
        kind: EventKind = EventKind.NORMAL,
    ): Course =
        Course(
            id = id,
            semesterId = "sem-1",
            name = name,
            teacher = "Dr. Lin",
            room = room,
            dayOfWeek = dayOfWeek,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            weeks = setOf(1),
            note = note,
            kind = kind,
        )

    @Test
    fun returnsNullOutsideLeadWindow() {
        val snap = baseSnapshot(listOf(course("c1", "Calculus")))
        val now = LocalDateTime.of(monday, LocalTime.of(7, 29, 0))
        assertNull(LiveClassNotifier.resolve(snap, now))
    }

    @Test
    fun resolvesUpcomingWithinLeadWindowWithNextCourseAndTasks() {
        val snap =
            baseSnapshot(
                courses =
                    listOf(
                        course("c1", "Calculus", startPeriod = 1, endPeriod = 2, room = "A101"),
                        course("c2", "Linear Algebra", startPeriod = 3, endPeriod = 4, room = "B202"),
                    ),
                tasks =
                    listOf(
                        Task(id = "t1", title = "Homework 1", courseId = "c1"),
                    ),
            )
        val now = LocalDateTime.of(monday, LocalTime.of(7, 45, 0))
        val state = LiveClassNotifier.resolve(snap, now)
        assertNotNull(state)
        state!!
        assertEquals(LiveClassPhase.UPCOMING, state.phase)
        assertEquals("c1", state.courseId)
        assertEquals("Calculus", state.courseName)
        assertEquals("A101", state.room)
        assertEquals(15, state.remainingMinutes)
        assertEquals(0, state.elapsedMinutes)
        assertEquals(100, state.totalMinutes)
        assertEquals("Linear Algebra", state.nextCourseName)
        assertEquals("B202", state.nextCourseRoom)
        assertEquals(1, state.pendingTaskCount)
        assertFalse(state.isExam)
    }

    @Test
    fun resolvesInProgressWithElapsedAndRemainingMinutes() {
        val snap = baseSnapshot(listOf(course("c1", "Calculus", startPeriod = 1, endPeriod = 2)))
        val now = LocalDateTime.of(monday, LocalTime.of(8, 30, 0))
        val state = LiveClassNotifier.resolve(snap, now)
        assertNotNull(state)
        state!!
        assertEquals(LiveClassPhase.IN_PROGRESS, state.phase)
        assertEquals(30, state.elapsedMinutes)
        assertEquals(70, state.remainingMinutes)
        assertEquals(100, state.totalMinutes)
        assertNull(state.nextCourseName)
    }

    @Test
    fun excludesNextDayCourseFromNextCoursePreview() {
        val snap =
            baseSnapshot(
                listOf(
                    course("c1", "Calculus", dayOfWeek = 1, startPeriod = 1, endPeriod = 2),
                    course("c2", "Physics", dayOfWeek = 2, startPeriod = 1, endPeriod = 2, room = "C303"),
                ),
            )
        val now = LocalDateTime.of(monday, LocalTime.of(8, 10, 0))
        val state = LiveClassNotifier.resolve(snap, now)
        assertNotNull(state)
        assertNull(state!!.nextCourseName)
        assertNull(state.nextCourseRoom)
    }

    @Test
    fun returnsNullAfterClassEnds() {
        val snap = baseSnapshot(listOf(course("c1", "Calculus", startPeriod = 1, endPeriod = 2)))
        val now = LocalDateTime.of(monday, LocalTime.of(9, 40, 0))
        assertNull(LiveClassNotifier.resolve(snap, now))
    }

    @Test
    fun marksExamCourses() {
        val snap =
            baseSnapshot(
                listOf(
                    course("e1", "期末考试 · 高等数学", startPeriod = 1, endPeriod = 2, room = "考场 101", kind = EventKind.EXAM),
                ),
            )
        val now = LocalDateTime.of(monday, LocalTime.of(8, 5, 0))
        val state = LiveClassNotifier.resolve(snap, now)
        assertNotNull(state)
        assertTrue(state!!.isExam)
    }

    @Test
    fun nextRefreshAtTracksLeadStartClassStartAndClassEnd() {
        val snap =
            baseSnapshot(
                listOf(
                    course("c1", "Calculus", startPeriod = 1, endPeriod = 2),
                    course("c2", "Linear Algebra", startPeriod = 3, endPeriod = 4),
                ),
            )
        // Before 30-min lead window -> idle, phase boundary at 07:30, no progress step
        val beforeLead = LiveClassNotifier.evaluate(snap, LocalDateTime.of(monday, LocalTime.of(7, 0, 0)))
        assertNull(beforeLead.state)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(7, 30, 0)), beforeLead.nextPhaseBoundaryAt)
        assertNull(beforeLead.nextProgressStepAt)

        // Inside UPCOMING at 07:45 (15/30 min left = 50%) -> phase boundary 08:00, progress step floored to 5 min (07:50)
        val upcomingMid = LiveClassNotifier.evaluate(snap, LocalDateTime.of(monday, LocalTime.of(7, 45, 0)))
        assertEquals(LiveClassPhase.UPCOMING, upcomingMid.state?.phase)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(8, 0, 0)), upcomingMid.nextPhaseBoundaryAt)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(7, 50, 0)), upcomingMid.nextProgressStepAt)

        // Inside final UPCOMING bucket at 07:59 (1/30 min left = 3%) -> phase boundary 08:00, no intermediate progress step
        val upcomingFinal = LiveClassNotifier.evaluate(snap, LocalDateTime.of(monday, LocalTime.of(7, 59, 0)))
        assertEquals(LiveClassPhase.UPCOMING, upcomingFinal.state?.phase)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(8, 0, 0)), upcomingFinal.nextPhaseBoundaryAt)
        assertNull(upcomingFinal.nextProgressStepAt)

        // Inside IN_PROGRESS at 08:30 (30% of 100 min) -> phase boundary 09:40, next 10% bucket is 40% at 08:40
        val inProgressMid = LiveClassNotifier.evaluate(snap, LocalDateTime.of(monday, LocalTime.of(8, 30, 0)))
        assertEquals(LiveClassPhase.IN_PROGRESS, inProgressMid.state?.phase)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(9, 40, 0)), inProgressMid.nextPhaseBoundaryAt)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(8, 40, 0)), inProgressMid.nextProgressStepAt)

        // Inside IN_PROGRESS at 08:38 (38% of 100 min) -> 40% is 2 min away (< 5 min floor), so progress step floors to 08:43
        val inProgressFloored = LiveClassNotifier.evaluate(snap, LocalDateTime.of(monday, LocalTime.of(8, 38, 0)))
        assertEquals(LocalDateTime.of(monday, LocalTime.of(9, 40, 0)), inProgressFloored.nextPhaseBoundaryAt)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(8, 43, 0)), inProgressFloored.nextProgressStepAt)

        // Inside final IN_PROGRESS bucket at 09:36 (96% of 100 min) -> phase boundary 09:40, no intermediate progress step
        val inProgressFinal = LiveClassNotifier.evaluate(snap, LocalDateTime.of(monday, LocalTime.of(9, 36, 0)))
        assertEquals(LiveClassPhase.IN_PROGRESS, inProgressFinal.state?.phase)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(9, 40, 0)), inProgressFinal.nextPhaseBoundaryAt)
        assertNull(inProgressFinal.nextProgressStepAt)

        // Right at class end (09:40) -> next course starts at 10:00 (20/30 min left = 66%), phase boundary 10:00, progress step floored to 09:45
        val betweenClasses = LiveClassNotifier.evaluate(snap, LocalDateTime.of(monday, LocalTime.of(9, 40, 0)))
        assertEquals(LiveClassPhase.UPCOMING, betweenClasses.state?.phase)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(10, 0, 0)), betweenClasses.nextPhaseBoundaryAt)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(9, 45, 0)), betweenClasses.nextProgressStepAt)

        // Short 45-min class at 08:00 (0%) with no subsequent class -> phase boundary skipped (setTimeoutAfter clears), progress step floors to 08:05
        val shortSnap = baseSnapshot(listOf(course("short", "Short Seminar", startPeriod = 1, endPeriod = 1)))
        val shortEval = LiveClassNotifier.evaluate(shortSnap, LocalDateTime.of(monday, LocalTime.of(8, 0, 0)))
        assertNull(shortEval.nextPhaseBoundaryAt)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(8, 5, 0)), shortEval.nextProgressStepAt)

        // After all courses in horizon -> returns null
        assertNull(
            LiveClassNotifier.nextRefreshAt(
                baseSnapshot(emptyList()),
                LocalDateTime.of(monday, LocalTime.of(8, 0, 0)),
            ),
        )
    }

    @Test
    fun evaluateMatchesResolveAndNextRefreshAtAcrossPhases() {
        val snap =
            baseSnapshot(
                courses =
                    listOf(
                        course("c1", "Calculus", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, room = "A101"),
                        course("c2", "Linear Algebra", dayOfWeek = 1, startPeriod = 3, endPeriod = 4, room = "B202"),
                        course("c3", "Physics", dayOfWeek = 2, startPeriod = 1, endPeriod = 2, room = "C303"),
                    ),
                tasks =
                    listOf(
                        Task(id = "t1", title = "Homework 1", courseId = "c1"),
                    ),
            )
        val checkpoints =
            listOf(
                LocalDateTime.of(monday, LocalTime.of(7, 0, 0)),
                LocalDateTime.of(monday, LocalTime.of(7, 45, 0)),
                LocalDateTime.of(monday, LocalTime.of(8, 30, 0)),
                LocalDateTime.of(monday, LocalTime.of(9, 40, 0)),
                LocalDateTime.of(monday, LocalTime.of(10, 30, 0)),
                LocalDateTime.of(monday, LocalTime.of(12, 0, 0)),
            )

        for (now in checkpoints) {
            val evaluation = LiveClassNotifier.evaluate(snap, now)
            assertEquals(LiveClassNotifier.resolve(snap, now), evaluation.state)
            assertEquals(LiveClassNotifier.nextRefreshAt(snap, now), evaluation.nextPhaseBoundaryAt)
            if (evaluation.state == null) {
                assertNull(evaluation.nextProgressStepAt)
            } else if (evaluation.nextProgressStepAt != null) {
                assertTrue(evaluation.nextProgressStepAt.isAfter(now))
                assertTrue(evaluation.nextProgressStepAt.isBefore(evaluation.nextPhaseBoundaryAt))
            }
        }

        // After Monday's last class ends, state is null while nextPhaseBoundaryAt falls back to 7-day horizon (Tuesday's lead window)
        val afterMonday = LiveClassNotifier.evaluate(snap, LocalDateTime.of(monday, LocalTime.of(12, 0, 0)))
        assertNull(afterMonday.state)
        assertEquals(LocalDateTime.of(monday.plusDays(1), LocalTime.of(7, 30, 0)), afterMonday.nextPhaseBoundaryAt)
        assertNull(afterMonday.nextProgressStepAt)

        // Empty snapshot returns nulls for all fields
        val emptyEval = LiveClassNotifier.evaluate(baseSnapshot(emptyList()), LocalDateTime.of(monday, LocalTime.of(8, 0, 0)))
        assertNull(emptyEval.state)
        assertNull(emptyEval.nextPhaseBoundaryAt)
        assertNull(emptyEval.nextProgressStepAt)
    }

    @Test
    fun singlePassEvaluateMatchesThreePassNextUpsOnMultiCourseSemester() {
        val semester =
            Semester(
                id = "sem-full",
                name = "2026 Spring",
                week1Monday = monday,
                totalWeeks = 18,
                periods =
                    listOf(
                        PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                        PeriodTime(2, LocalTime.of(8, 55), LocalTime.of(9, 40)),
                        PeriodTime(3, LocalTime.of(10, 0), LocalTime.of(10, 45)),
                        PeriodTime(4, LocalTime.of(10, 55), LocalTime.of(11, 40)),
                        PeriodTime(5, LocalTime.of(14, 0), LocalTime.of(14, 45)),
                        PeriodTime(6, LocalTime.of(14, 55), LocalTime.of(15, 40)),
                        PeriodTime(7, LocalTime.of(16, 0), LocalTime.of(16, 45)),
                        PeriodTime(8, LocalTime.of(16, 55), LocalTime.of(17, 40)),
                    ),
                isCurrent = true,
            )
        val courses =
            (0 until 20).map { idx ->
                val slot = idx % 4
                Course(
                    id = "course-$idx",
                    semesterId = "sem-full",
                    name = "Course $idx",
                    teacher = "Teacher $idx",
                    room = "R${100 + idx}",
                    dayOfWeek = (idx / 4) + 1,
                    startPeriod = slot * 2 + 1,
                    endPeriod = slot * 2 + 2,
                    weeks = (1..16).toSet(),
                )
            }
        val tasks =
            (0 until 40).map { idx ->
                Task(
                    id = "task-$idx",
                    title = "Task $idx",
                    courseId = "course-${idx % 20}",
                )
            }
        val snap = Snapshot(semesters = listOf(semester), courses = courses, tasks = tasks)
        val now = LocalDateTime.of(monday, LocalTime.of(8, 15, 0))

        val singlePass = LiveClassNotifier.evaluate(snap, now)
        val legacyFirst = NextUps.find(snap, now, horizonDays = 1)!!
        val legacyFollowing = NextUps.find(snap, legacyFirst.occurrence.end, horizonDays = 1)?.occurrence?.takeIf { it.date == legacyFirst.occurrence.date }

        assertNotNull(singlePass.state)
        assertEquals(legacyFirst.occurrence.course.id, singlePass.state!!.courseId)
        assertEquals(legacyFirst.tasks.size, singlePass.state!!.pendingTaskCount)
        assertEquals(legacyFollowing?.course?.name, singlePass.state!!.nextCourseName)
        assertEquals(legacyFollowing?.room, singlePass.state!!.nextCourseRoom)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(9, 40, 0)), singlePass.nextPhaseBoundaryAt)
        // 8:15 距 8:00 开课已进行 15%（课程共 100 分钟），下一个 10% 进度档位在 8:20（恰好满足 5 分钟下限）
        assertEquals(LocalDateTime.of(monday, LocalTime.of(8, 20, 0)), singlePass.nextProgressStepAt)
    }

    @Test
    fun inProgressSkipsClassEndWhenNextClassOutsideLeadWindowOrAbsent() {
        val semester =
            Semester(
                id = "sem-gap",
                name = "2026 Spring",
                week1Monday = monday,
                totalWeeks = 16,
                periods =
                    listOf(
                        PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                        PeriodTime(2, LocalTime.of(8, 55), LocalTime.of(9, 40)),
                        PeriodTime(3, LocalTime.of(10, 10), LocalTime.of(10, 55)),
                        PeriodTime(4, LocalTime.of(14, 0), LocalTime.of(14, 45)),
                    ),
                isCurrent = true,
            )

        // 1. Next class starts > 30 min after occ.end (09:40 -> 14:00) -> jump directly to 13:30 leadStart
        val afternoonGapSnap =
            Snapshot(
                semesters = listOf(semester),
                courses =
                    listOf(
                        Course("c1", "sem-gap", "Calculus", "Dr. Lin", "A101", 1, 1, 2, setOf(1)),
                        Course("c2", "sem-gap", "Physics", "Dr. Wang", "B202", 1, 4, 4, setOf(1)),
                    ),
            )
        val afternoonGapEval = LiveClassNotifier.evaluate(afternoonGapSnap, LocalDateTime.of(monday, LocalTime.of(8, 30, 0)))
        assertEquals(LiveClassPhase.IN_PROGRESS, afternoonGapEval.state?.phase)
        assertEquals(LocalDateTime.of(monday, LocalTime.of(13, 30, 0)), afternoonGapEval.nextPhaseBoundaryAt)

        // 2. Next class starts exactly leadWindowMinutes (30 min) after occ.end (09:40 -> 10:10) -> boundary at 09:40
        val exactLeadGapSnap =
            Snapshot(
                semesters = listOf(semester),
                courses =
                    listOf(
                        Course("c1", "sem-gap", "Calculus", "Dr. Lin", "A101", 1, 1, 2, setOf(1)),
                        Course("c2", "sem-gap", "Algebra", "Dr. Lin", "A102", 1, 3, 3, setOf(1)),
                    ),
            )
        val exactLeadGapEval = LiveClassNotifier.evaluate(exactLeadGapSnap, LocalDateTime.of(monday, LocalTime.of(8, 30, 0)))
        assertEquals(LocalDateTime.of(monday, LocalTime.of(9, 40, 0)), exactLeadGapEval.nextPhaseBoundaryAt)

        // 3. Last class today with another class tomorrow -> jump directly to tomorrow's leadStart (Tue 07:30)
        val nextDaySnap =
            Snapshot(
                semesters = listOf(semester),
                courses =
                    listOf(
                        Course("c1", "sem-gap", "Calculus", "Dr. Lin", "A101", 1, 1, 2, setOf(1)),
                        Course("c2", "sem-gap", "Chemistry", "Dr. Li", "C303", 2, 1, 2, setOf(1)),
                    ),
            )
        val nextDayEval = LiveClassNotifier.evaluate(nextDaySnap, LocalDateTime.of(monday, LocalTime.of(8, 30, 0)))
        assertEquals(LocalDateTime.of(monday.plusDays(1), LocalTime.of(7, 30, 0)), nextDayEval.nextPhaseBoundaryAt)

        // 4. Last class in 7-day horizon -> null phase boundary (setTimeoutAfter dismisses)
        val lastInHorizonSnap =
            Snapshot(
                semesters = listOf(semester),
                courses = listOf(Course("c1", "sem-gap", "Calculus", "Dr. Lin", "A101", 1, 1, 2, setOf(1))),
            )
        val lastEval = LiveClassNotifier.evaluate(lastInHorizonSnap, LocalDateTime.of(monday, LocalTime.of(8, 30, 0)))
        assertNull(lastEval.nextPhaseBoundaryAt)
    }
}
