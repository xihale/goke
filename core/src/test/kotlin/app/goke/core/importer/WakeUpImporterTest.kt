package app.goke.core.importer

import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.util.IdGenerator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

class WakeUpImporterTest {
    private val sem =
        Semester(
            id = "sem-wakeup",
            name = "2026秋",
            week1Monday = LocalDate.of(2026, 9, 7),
            totalWeeks = 18,
            periods = GdutPeriods.default,
        )

    private fun seqIds(): IdGenerator {
        var n = 0
        return IdGenerator { "wu-${++n}" }
    }

    private val sampleWakeUp =
        """
        {"courseLen":50,"id":1,"name":"默认课表","sameBreakLen":false,"sameLen":true,"theBreakLen":10}
        [{"endTime":"08:50","node":1,"startTime":"08:00","timeTable":1},{"endTime":"09:50","node":2,"startTime":"09:00","timeTable":1},{"endTime":"00:00","node":3,"startTime":"00:00","timeTable":1}]
        {"id":1,"maxWeek":20,"nodes":12,"startDate":"2026-9-7","tableName":"2026秋季课表"}
        [{"color":"#ff2196f3","courseName":"高等数学","id":0,"note":"带计算器"},{"color":"#ff4caf50","courseName":"大学物理实验","id":1,"note":""},{"color":"#ffff9800","courseName":"形势与政策","id":2,"note":""}]
        [{"day":1,"endTime":"","endWeek":8,"id":0,"ownTime":false,"room":"教2-101","startNode":1,"startTime":"","startWeek":1,"step":2,"teacher":"张老师","type":0},{"day":1,"endTime":"","endWeek":16,"id":0,"ownTime":false,"room":"教2-101","startNode":1,"startTime":"","startWeek":10,"step":2,"teacher":"张老师","type":0},{"day":3,"endTime":"","endWeek":15,"id":1,"ownTime":false,"room":"实验楼302","startNode":5,"startTime":"","startWeek":1,"step":3,"teacher":"李老师","type":1},{"day":5,"endTime":"16:15","endWeek":12,"id":2,"ownTime":true,"room":"大礼堂","startNode":7,"startTime":"14:30","startWeek":2,"step":2,"teacher":"王老师","type":2}]
        """.trimIndent()

    @Test
    fun `looksLikeWakeUp detects valid wakeup files and rejects ICS, JSON backup, and CSV`() {
        assertTrue(WakeUpImporter.looksLikeWakeUp(sampleWakeUp))
        assertTrue(WakeUpImporter.looksLikeWakeUp("\uFEFF$sampleWakeUp\r\n"))

        assertFalse(WakeUpImporter.looksLikeWakeUp("BEGIN:VCALENDAR\nVERSION:2.0\nEND:VCALENDAR"))
        assertFalse(WakeUpImporter.looksLikeWakeUp("""{"version":1,"semesters":[],"courses":[]}"""))
        assertFalse(WakeUpImporter.looksLikeWakeUp("日期,星期,班次\n2026-09-07,一,张三"))
        assertFalse(WakeUpImporter.looksLikeWakeUp("{}\n[]\n{}"))
    }

    @Test
    fun `import parses courses, odd and even weeks, multi-period blocks, merged slots, and metadata`() {
        val res = WakeUpImporter.import(sampleWakeUp, sem, now = 5000L, ids = seqIds())
        assertTrue(res.ok, "errors=${res.errors}")
        val value = res.value!!

        assertEquals(LocalDate.of(2026, 9, 7), value.suggestedWeek1Monday)
        assertEquals(20, value.suggestedTotalWeeks)
        assertEquals("2026秋季课表", value.tableName)
        // Placeholder 00:00-00:00 node 3 is filtered out
        assertEquals(2, value.suggestedPeriods.size)
        assertEquals(LocalTime.of(8, 0), value.suggestedPeriods[0].start)
        assertEquals(LocalTime.of(8, 50), value.suggestedPeriods[0].end)

        assertEquals(3, value.courses.size)
        assertEquals(16, value.maxWeek)

        // Merged weeks 1..8 and 10..16, step=2 -> periods 1..2
        val math = value.courses.first { it.name == "高等数学" }
        assertEquals(Source.IMPORT, math.source)
        assertEquals(1, math.dayOfWeek)
        assertEquals(1, math.startPeriod)
        assertEquals(2, math.endPeriod)
        assertEquals("教2-101", math.room)
        assertEquals("张老师", math.teacher)
        assertEquals("带计算器", math.note)
        assertEquals(((1..8) + (10..16)).toSet(), math.weeks)
        assertNull(math.startTime)

        // Odd weeks (type=1), 3-period block (startNode=5, step=3 -> 5..7)
        val lab = value.courses.first { it.name == "大学物理实验" }
        assertEquals(3, lab.dayOfWeek)
        assertEquals(5, lab.startPeriod)
        assertEquals(7, lab.endPeriod)
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13, 15), lab.weeks)

        // Even weeks (type=2), ownTime=true -> custom startTime/endTime
        val policy = value.courses.first { it.name == "形势与政策" }
        assertEquals(5, policy.dayOfWeek)
        assertEquals(7, policy.startPeriod)
        assertEquals(8, policy.endPeriod)
        assertEquals(setOf(2, 4, 6, 8, 10, 12), policy.weeks)
        assertEquals(LocalTime.of(14, 30), policy.startTime)
        assertEquals(LocalTime.of(16, 15), policy.endTime)
    }

    @Test
    fun `import normalizes non-monday startDate to monday and rejects malformed input`() {
        val wedStart = sampleWakeUp.replace("\"2026-9-7\"", "\"2026-09-09\"")
        val res = WakeUpImporter.import(wedStart, sem, now = 1000L, ids = seqIds())
        assertTrue(res.ok)
        assertEquals(LocalDate.of(2026, 9, 7), res.value!!.suggestedWeek1Monday)

        val badJson = WakeUpImporter.import("{}\n[]\n{}\nnot-json\n[]", sem, now = 1000L)
        assertFalse(badJson.ok)
        assertNotNull(badJson.errors.firstOrNull())

        val tooFewLines = WakeUpImporter.import("{}\n[]", sem, now = 1000L)
        assertFalse(tooFewLines.ok)

        val emptyCourses = WakeUpImporter.import("{}\n[]\n{\"startDate\":\"2026-09-07\"}\n[]\n[]", sem, now = 1000L)
        assertFalse(emptyCourses.ok)
    }

    @Test
    fun `import accepts endWeek at upper bound 60 and skips endWeek above 60 without exhausting memory`() {
        fun singleSlotPayload(endWeek: Int): String =
            """
            {"id":1}
            [{"node":1,"startTime":"08:00","endTime":"08:50"}]
            {"startDate":"2026-9-7","maxWeek":20,"nodes":12,"tableName":"T"}
            [{"id":0,"courseName":"TestCourse","note":""}]
            [{"id":0,"day":1,"startNode":1,"step":2,"startWeek":1,"endWeek":$endWeek,"type":0}]
            """.trimIndent()

        val atBound = WakeUpImporter.import(singleSlotPayload(60), sem, now = 1000L, ids = seqIds())
        assertTrue(atBound.ok, "errors=${atBound.errors}")
        val atBoundValue = atBound.value!!
        assertEquals(1, atBoundValue.courses.size)
        assertEquals(60, atBoundValue.maxWeek)
        assertEquals((1..60).toSet(), atBoundValue.courses.single().weeks)

        for (outOfRangeEndWeek in listOf(61, 50_000_000, Int.MAX_VALUE)) {
            val res = WakeUpImporter.import(singleSlotPayload(outOfRangeEndWeek), sem, now = 1000L, ids = seqIds())
            assertFalse(res.ok, "expected endWeek=$outOfRangeEndWeek to be rejected")
            assertEquals(listOf(ImportError.WakeUpNoCourses), res.errors)
            assertTrue(res.warnings.isNotEmpty(), "expected warning for endWeek=$outOfRangeEndWeek")
        }

        val mixedPayload =
            """
            {"id":1}
            [{"node":1,"startTime":"08:00","endTime":"08:50"}]
            {"startDate":"2026-9-7","maxWeek":20,"nodes":12,"tableName":"T"}
            [{"id":0,"courseName":"ValidCourse","note":""},{"id":1,"courseName":"HugeWeekCourse","note":""}]
            [{"id":0,"day":1,"startNode":1,"step":2,"startWeek":1,"endWeek":60,"type":0},{"id":1,"day":2,"startNode":1,"step":2,"startWeek":1,"endWeek":50000000,"type":0}]
            """.trimIndent()
        val mixed = WakeUpImporter.import(mixedPayload, sem, now = 1000L, ids = seqIds())
        assertTrue(mixed.ok, "errors=${mixed.errors}")
        val mixedValue = mixed.value!!
        assertEquals(listOf("ValidCourse"), mixedValue.courses.map { it.name })
        assertEquals(60, mixedValue.maxWeek)
        assertEquals(listOf("HugeWeekCourse"), mixedValue.skipped)
        assertTrue(mixed.warnings.any { it == ImportWarning.SkippedEmptyWeeks("HugeWeekCourse") })
    }
}
