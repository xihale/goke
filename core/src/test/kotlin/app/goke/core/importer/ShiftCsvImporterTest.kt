package app.goke.core.importer

import app.goke.core.change.Change
import app.goke.core.change.apply
import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class ShiftCsvImporterTest {
    private val sampleCsv =
        """
        节次\星期,周二 12/1,周三 12/2,周四 12/3,周五 12/4,周六 12/5,周日 12/6
        1,,,,,,
        2,,,,,,
        3,,贺怡,,韩亮,,
        4,,贺怡,,韩亮,,
        5,,,,,,
        6,,,韩亮,韩亮,,
        7,,,韩亮,韩亮,,
        节次\星期,周一 12/7,周二 12/8,周三 12/9,周四 12/10,周五 12/11,周六 12/12,周日 12/13
        1,,韩亮,,,,,
        2,,韩亮,,,,,
        3,韩亮,,贺怡,,韩亮,,
        4,韩亮,,贺怡,,韩亮,,
        5,贺怡,,,,贺怡,,
        6,贺怡,,,韩亮,贺怡,,
        7,贺怡,,,韩亮,贺怡,,
        节次\星期,周一 12/14,周二 12/15,周三 12/16,周四 12/17,周五 12/18,周六 12/19,周日 12/20
        1,,韩亮,,,,,
        2,,韩亮,,,,,
        3,韩亮,,贺怡,,,,
        4,韩亮,,贺怡,,,,
        5,贺怡,,,,贺怡,,
        6,贺怡,,,韩亮,贺怡,,
        7,贺怡,,,韩亮,贺怡,,
        节次\星期,周一 12/21,周二 12/22,周三 12/23,周四 12/24,周五 12/25,周六 12/26,周日 12/27
        1,,,,,,,
        2,,,,,,,
        3,韩亮,韩亮,贺怡,,贺怡,,
        4,韩亮,韩亮,贺怡,,贺怡,,
        5,贺怡,,,,,,
        6,贺怡,,,韩亮,韩亮,,
        7,贺怡,,,韩亮,韩亮,,
        节次\星期,周一 12/28,周二 12/29,周三 12/30,周四 12/31
        1,,,,
        2,,,,
        3,韩亮,,贺怡,贺怡
        4,韩亮,,贺怡,贺怡
        5,贺怡,,,
        6,贺怡,,,韩亮
        7,贺怡,,,韩亮
        """.trimIndent()

    // 2026 秋季学期：第 1 周周一 = 2026-09-07，20 周覆盖 12/1–12/31（第 13–17 周）
    private val sem = Semester(id = "s1", name = "2026秋", week1Monday = LocalDate.of(2026, 9, 7), totalWeeks = 20)

    @Test
    fun detectsAndParsesMultiWeekShiftCsv() {
        assertTrue(ShiftCsvImporter.looksLikeShiftCsv(sampleCsv))
        assertFalse(ShiftCsvImporter.looksLikeShiftCsv("BEGIN:VCALENDAR\nEND:VCALENDAR"))

        val parsed = ShiftCsvImporter.parse(sampleCsv, sem)
        assertNotNull(parsed)
        parsed!!
        assertEquals(listOf("韩亮", "贺怡"), parsed.people)
        assertEquals(16, parsed.shiftCounts["韩亮"])
        assertEquals(13, parsed.shiftCounts["贺怡"])

        // 贺怡 12/7 的 5,6,7 节应合并成 5-7 节；12/2 的 3,4 节合并成 3-4 节
        val heyi = parsed.entries.filter { it.person == "贺怡" }
        assertTrue(heyi.any { it.date == LocalDate.of(2026, 12, 2) && it.startPeriod == 3 && it.endPeriod == 4 })
        assertTrue(heyi.any { it.date == LocalDate.of(2026, 12, 7) && it.startPeriod == 5 && it.endPeriod == 7 })
    }

    @Test
    fun matchesPersonByRememberedThenShareName() {
        val people = listOf("韩亮", "贺怡")
        assertEquals(
            ShiftPersonMatch("贺怡", ShiftMatchSource.REMEMBERED),
            ShiftCsvImporter.matchPerson(people, remembered = "贺怡", shareDisplayName = "韩亮"),
        )
        assertEquals(
            ShiftPersonMatch("韩亮", ShiftMatchSource.SHARE_NAME),
            ShiftCsvImporter.matchPerson(people, remembered = "", shareDisplayName = "韩亮"),
        )
        assertEquals(
            ShiftPersonMatch("贺怡", ShiftMatchSource.SHARE_NAME),
            ShiftCsvImporter.matchPerson(people, remembered = "", shareDisplayName = "贺怡的课表"),
        )
    }

    @Test
    fun plansNonDestructiveAndIdempotentChanges() {
        val parsed = ShiftCsvImporter.parse(sampleCsv, sem)!!
        val existingCourse =
            Course(
                id = "c1",
                semesterId = sem.id,
                name = "高等数学",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2, 3),
                source = Source.IMPORT,
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(existingCourse))

        val plan =
            ShiftCsvImporter.planForPerson(
                schedule = parsed,
                person = "贺怡",
                snapshot = snap,
                semester = sem,
                now = 1000L,
                courseTitle = "排班",
                description = "导入排班 · 贺怡",
            )
        assertEquals(13, plan.shiftCount)
        assertEquals(LocalDate.of(2026, 12, 2) to LocalDate.of(2026, 12, 31), plan.dateRange)
        assertTrue(plan.skippedDates.isEmpty())
        assertTrue(plan.changeSet.changes.all { it is Change.Add })
        // 已有课程不会被删除
        val after = snap.apply(plan.changeSet, 1000L).live()
        assertTrue(after.courses.any { it.id == "c1" })

        // 重复导入同一份排班应幂等（0 项变更）
        val second =
            ShiftCsvImporter.planForPerson(
                schedule = parsed,
                person = "贺怡",
                snapshot = after,
                semester = sem,
                now = 2000L,
                courseTitle = "排班",
                description = "导入排班 · 贺怡",
            )
        assertTrue(second.changeSet.isEmpty)
    }
}
