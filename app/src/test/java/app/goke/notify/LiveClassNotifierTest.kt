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
        // Before 30-min lead window -> schedules at 07:30
        assertEquals(
            LocalDateTime.of(monday, LocalTime.of(7, 30, 0)),
            LiveClassNotifier.nextRefreshAt(snap, LocalDateTime.of(monday, LocalTime.of(7, 0, 0))),
        )
        // Inside UPCOMING at 07:45 (15/30 min left = 50%) -> next 5% reverse bucket is 45% at 07:46:30
        assertEquals(
            LocalDateTime.of(monday, LocalTime.of(7, 46, 30)),
            LiveClassNotifier.nextRefreshAt(snap, LocalDateTime.of(monday, LocalTime.of(7, 45, 0))),
        )
        // Inside final UPCOMING bucket at 07:59 (1/30 min left = 3%) -> aligns to class start 08:00
        assertEquals(
            LocalDateTime.of(monday, LocalTime.of(8, 0, 0)),
            LiveClassNotifier.nextRefreshAt(snap, LocalDateTime.of(monday, LocalTime.of(7, 59, 0))),
        )
        // Inside IN_PROGRESS at 08:30 (30% of 100 min) -> next 5% bucket is 35% at 08:35
        assertEquals(
            LocalDateTime.of(monday, LocalTime.of(8, 35, 0)),
            LiveClassNotifier.nextRefreshAt(snap, LocalDateTime.of(monday, LocalTime.of(8, 30, 0))),
        )
        // Inside final IN_PROGRESS bucket at 09:36 (96% of 100 min) -> aligns to class end 09:40
        assertEquals(
            LocalDateTime.of(monday, LocalTime.of(9, 40, 0)),
            LiveClassNotifier.nextRefreshAt(snap, LocalDateTime.of(monday, LocalTime.of(9, 36, 0))),
        )
        // Right at class end (09:40) -> next course starts at 10:00 (20/30 min left = 66%), next reverse bucket is 65% at 09:40:30
        assertEquals(
            LocalDateTime.of(monday, LocalTime.of(9, 40, 30)),
            LiveClassNotifier.nextRefreshAt(snap, LocalDateTime.of(monday, LocalTime.of(9, 40, 0))),
        )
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
            assertEquals(LiveClassNotifier.nextRefreshAt(snap, now), evaluation.nextRefreshAt)
        }

        // After Monday's last class ends, state is null while nextRefreshAt points to Tuesday's lead window
        val afterMonday = LiveClassNotifier.evaluate(snap, LocalDateTime.of(monday, LocalTime.of(12, 0, 0)))
        assertNull(afterMonday.state)
        assertEquals(LocalDateTime.of(monday.plusDays(1), LocalTime.of(7, 30, 0)), afterMonday.nextRefreshAt)

        // Empty snapshot returns nulls for both fields
        val emptyEval = LiveClassNotifier.evaluate(baseSnapshot(emptyList()), LocalDateTime.of(monday, LocalTime.of(8, 0, 0)))
        assertNull(emptyEval.state)
        assertNull(emptyEval.nextRefreshAt)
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
        // 8:15 距 8:00 开课已进行 15%（课程共 100 分钟），下一个 5% 进度档位在 8:20
        assertEquals(LocalDateTime.of(monday, LocalTime.of(8, 20, 0)), singlePass.nextRefreshAt)
    }
}
