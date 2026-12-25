package app.goke.core.importer

import app.goke.core.model.Semester
import app.goke.core.model.Source
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class CourseCsvImporterTest {
    private val sem =
        Semester(
            id = "sem-1",
            name = "2026-2027 第一学期",
            week1Monday = LocalDate.of(2026, 8, 31),
            totalWeeks = 20,
            updatedAt = 1L,
        )

    @Test
    fun `templateCsv includes UTF-8 BOM, 7 WakeUp columns, and round-trips cleanly`() {
        val csv = CourseCsvImporter.templateCsv()
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("课程名称,星期,开始节数,结束节数,老师,地点,周数"))
        assertTrue(CourseCsvImporter.looksLikeCourseCsv(csv))
        assertFalse(ShiftCsvImporter.looksLikeShiftCsv(csv))

        val result = CourseCsvImporter.import(csv, sem, now = 100L)
        assertTrue(result.ok)
        val imported = result.value
        assertNotNull(imported)
        assertEquals(1, imported!!.courses.size)
        val course = imported.courses.first()
        assertEquals("高等数学", course.name)
        assertEquals(1, course.dayOfWeek)
        assertEquals(1, course.startPeriod)
        assertEquals(2, course.endPeriod)
        assertEquals("张老师", course.teacher)
        assertEquals("教1-201", course.room)
        assertEquals((1..16).toSet(), course.weeks)
        assertEquals(Source.IMPORT, course.source)
        assertEquals(16, imported.maxWeek)
        assertTrue(result.warnings.isEmpty())
    }

    @Test
    fun `parses quoted fields, tab delimiter, single weeks, ranges, and odd-even suffixes`() {
        val tsv =
            listOf(
                "课程名称\t星期\t开始节数\t结束节数\t老师\t地点\t周数",
                "\"数据结构, 实验\"\t周一\t3\t4\t李老师\t\"实验楼 B-302\"\t\"1-8,10,12-16双\"",
                "大学物理\t星期三\t5\t6\t王老师\t教2-105\t1-15单",
                "体育\t5\t7\t8\t赵教练\t操场\t第4周",
            ).joinToString("\n")

        assertTrue(CourseCsvImporter.looksLikeCourseCsv(tsv))
        assertFalse(ShiftCsvImporter.looksLikeShiftCsv(tsv))

        val result = CourseCsvImporter.import(tsv, sem, now = 200L)
        assertTrue(result.ok)
        val courses = result.value!!.courses
        assertEquals(3, courses.size)

        val ds = courses[0]
        assertEquals("数据结构, 实验", ds.name)
        assertEquals(1, ds.dayOfWeek)
        assertEquals(3, ds.startPeriod)
        assertEquals(4, ds.endPeriod)
        assertEquals("实验楼 B-302", ds.room)
        assertEquals(setOf(1, 2, 3, 4, 5, 6, 7, 8, 10, 12, 14, 16), ds.weeks)

        val phys = courses[1]
        assertEquals(3, phys.dayOfWeek)
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13, 15), phys.weeks)

        val pe = courses[2]
        assertEquals(5, pe.dayOfWeek)
        assertEquals(setOf(4), pe.weeks)
    }

    @Test
    fun `malformed rows return structured warnings and skipped entries without crashing`() {
        val csv =
            """
            课程名称,星期,开始节数,结束节数,老师,地点,周数
            线性代数,2,1,2,陈老师,教3-101,1-16
            ,1,1,2,无名,教1-101,1-8
            概率论,星期八,3,4,周老师,教2-202,1-16
            英语,4,5,3,刘老师,教1-303,1-16
            毛概,5,7,8,孙老师,教4-404,无效周数
            """.trimIndent()

        val result = CourseCsvImporter.import(csv, sem, now = 300L)
        assertTrue(result.ok)
        val imported = result.value!!
        assertEquals(1, imported.courses.size)
        assertEquals("线性代数", imported.courses.first().name)
        assertEquals(4, result.warnings.size)
        assertEquals(4, imported.skipped.size)
    }

    @Test
    fun `work-study shift csv is not misclassified as course csv`() {
        val shiftCsv =
            """
            节次,9/2 周一,9/3 周二,9/4 周三
            1-2节,张三,李四,张三
            3-4节,李四,张三,王五
            """.trimIndent()

        assertFalse(CourseCsvImporter.looksLikeCourseCsv(shiftCsv))
        assertTrue(ShiftCsvImporter.looksLikeShiftCsv(shiftCsv))
    }
}
