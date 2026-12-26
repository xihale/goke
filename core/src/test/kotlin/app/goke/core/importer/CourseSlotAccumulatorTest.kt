package app.goke.core.importer

import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.util.IdGenerator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

class CourseSlotAccumulatorTest {
    private val semester =
        Semester(
            id = "sem-acc",
            name = "2026秋",
            week1Monday = LocalDate.of(2026, 9, 7),
            totalWeeks = 18,
            periods = GdutPeriods.default,
        )

    private fun seqIds(): IdGenerator {
        var n = 0
        return IdGenerator { "c-${++n}" }
    }

    @Test
    fun `empty accumulator returns empty courses with maxWeek zero and preserves skipped`() {
        val acc = CourseSlotAccumulator()
        assertTrue(acc.isEmpty())

        val result = acc.build(semester, now = 1000L, ids = seqIds(), skipped = listOf("无效课程"))
        assertTrue(result.courses.isEmpty())
        assertEquals(0, result.maxWeek)
        assertEquals(listOf("无效课程"), result.skipped)
    }

    @Test
    fun `empty week iterables are ignored without adding empty-week courses`() {
        val acc = CourseSlotAccumulator()
        val key =
            CourseSlotKey(
                name = "高等数学",
                teacher = "张老师",
                room = "教1-101",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
            )

        acc.add(key, weeks = emptyList(), remindMinutes = 15)
        assertTrue(acc.isEmpty())

        val emptyResult = acc.build(semester, now = 1000L, ids = seqIds())
        assertTrue(emptyResult.courses.isEmpty())
        assertEquals(0, emptyResult.maxWeek)

        // Adding empty weeks for an existing slot should not overwrite its reminder
        acc.add(key, weeks = listOf(1, 2), remindMinutes = 20)
        acc.add(key, weeks = emptySet(), remindMinutes = null)

        val built = acc.build(semester, now = 1000L, ids = seqIds())
        assertEquals(1, built.courses.size)
        assertEquals(
            listOf(1, 2),
            built.courses
                .single()
                .weeks
                .toList(),
        )
        assertEquals(20, built.courses.single().remindMinutes)
    }

    @Test
    fun `merges duplicate keys in insertion order with sorted weeks and shared palette colors`() {
        val acc = CourseSlotAccumulator()
        val mathMon =
            CourseSlotKey(
                name = "高等数学",
                teacher = "张老师",
                room = "教1-201",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
            )
        val physicsWed =
            CourseSlotKey(
                name = "大学物理",
                teacher = "李老师",
                room = "教2-305",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
            )
        val mathFri =
            CourseSlotKey(
                name = "高等数学",
                teacher = "张老师",
                room = "教1-201",
                dayOfWeek = 5,
                startPeriod = 5,
                endPeriod = 6,
            )

        acc.add(mathMon, weeks = listOf(10, 2, 5))
        acc.add(physicsWed, week = 8)
        acc.add(mathMon, weeks = listOf(1, 5, 16))
        acc.add(mathFri, week = 3)
        acc.add(physicsWed, week = 4)

        assertFalse(acc.isEmpty())
        val result = acc.build(semester, now = 4200L, ids = seqIds())

        assertEquals(3, result.courses.size)
        assertEquals(16, result.maxWeek)
        assertTrue(result.skipped.isEmpty())

        // Insertion order preserved: mathMon, physicsWed, mathFri
        assertEquals(listOf("c-1", "c-2", "c-3"), result.courses.map { it.id })
        assertEquals(listOf(1, 3, 5), result.courses.map { it.dayOfWeek })

        // Weeks are deduplicated and sorted ascending
        val c0 = result.courses[0]
        assertEquals(listOf(1, 2, 5, 10, 16), c0.weeks.toList())
        assertEquals(semester.id, c0.semesterId)
        assertEquals(Source.IMPORT, c0.source)
        assertEquals(4200L, c0.updatedAt)
        assertEquals("", c0.note)
        assertNull(c0.remindMinutes)
        assertNull(c0.startTime)
        assertNull(c0.endTime)

        val c1 = result.courses[1]
        assertEquals(listOf(4, 8), c1.weeks.toList())

        val c2 = result.courses[2]
        assertEquals(listOf(3), c2.weeks.toList())

        // Same course name shares palette color; different course name gets next color
        assertEquals(0, c0.colorIndex)
        assertEquals(1, c1.colorIndex)
        assertEquals(0, c2.colorIndex)
    }

    @Test
    fun `propagates custom note and startTime endTime and distinguishes slots by them`() {
        val acc = CourseSlotAccumulator()
        val keyA =
            CourseSlotKey(
                name = "形势与政策",
                teacher = "王老师",
                room = "大礼堂",
                dayOfWeek = 5,
                startPeriod = 7,
                endPeriod = 8,
                note = "带学生证",
                startTime = LocalTime.of(14, 30),
                endTime = LocalTime.of(16, 15),
            )
        val keyB =
            keyA.copy(
                startTime = LocalTime.of(15, 0),
                endTime = LocalTime.of(16, 45),
            )

        acc.add(keyA, weeks = listOf(2, 4))
        acc.add(keyB, weeks = listOf(6))

        val result = acc.build(semester, now = 2000L, ids = seqIds())
        assertEquals(2, result.courses.size)
        assertEquals(6, result.maxWeek)

        assertEquals("带学生证", result.courses[0].note)
        assertEquals(LocalTime.of(14, 30), result.courses[0].startTime)
        assertEquals(LocalTime.of(16, 15), result.courses[0].endTime)
        assertEquals(LocalTime.of(15, 0), result.courses[1].startTime)
        assertEquals(LocalTime.of(16, 45), result.courses[1].endTime)
        // Same course name still shares palette color
        assertEquals(result.courses[0].colorIndex, result.courses[1].colorIndex)
    }

    @Test
    fun `remindMinutes uses last-write-wins per slot key including clearing to null`() {
        val acc = CourseSlotAccumulator()
        val keyUpdated =
            CourseSlotKey(
                name = "概率论",
                teacher = "涂老师",
                room = "教3-204",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
            )
        val keyCleared =
            CourseSlotKey(
                name = "数据结构",
                teacher = "陈老师",
                room = "教2-102",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
            )

        acc.add(keyUpdated, weeks = listOf(1, 2), remindMinutes = 10)
        acc.add(keyUpdated, weeks = listOf(3, 4), remindMinutes = 25)

        acc.add(keyCleared, weeks = listOf(1), remindMinutes = 15)
        acc.add(keyCleared, weeks = listOf(2), remindMinutes = null)

        val result = acc.build(semester, now = 3000L, ids = seqIds())
        assertEquals(2, result.courses.size)
        assertEquals(25, result.courses[0].remindMinutes)
        assertNull(result.courses[1].remindMinutes)
    }

    @Test
    fun `mutating accumulator after build does not mutate previously built course weeks`() {
        val acc = CourseSlotAccumulator()
        val key =
            CourseSlotKey(
                name = "编译原理",
                teacher = "刘老师",
                room = "教4-101",
                dayOfWeek = 4,
                startPeriod = 1,
                endPeriod = 2,
            )

        acc.add(key, weeks = listOf(1, 2))
        val firstBuild = acc.build(semester, now = 1000L, ids = seqIds())

        acc.add(key, weeks = listOf(9))
        assertEquals(
            listOf(1, 2),
            firstBuild.courses
                .single()
                .weeks
                .toList(),
        )
    }
}
