package app.goke.core

import app.goke.core.agenda.NextUps
import app.goke.core.agenda.TimetableDiff
import app.goke.core.change.Edits
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.util.MintJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

class SemesterIsolationTest {
    @Test
    fun legacySemesterJsonDecodesWithReferenceFalseAndNullDisplayOverrides() {
        val legacyJson =
            """
            {
              "id": "sem-legacy",
              "name": "2025–2026 学年第一学期",
              "week1Monday": "2025-09-01",
              "totalWeeks": 18,
              "isCurrent": true
            }
            """.trimIndent()

        val decoded = MintJson.decodeFromString(Semester.serializer(), legacyJson)
        assertEquals("sem-legacy", decoded.id)
        assertEquals("2025–2026 学年第一学期", decoded.name)
        assertEquals(LocalDate.of(2025, 9, 1), decoded.week1Monday)
        assertEquals(18, decoded.totalWeeks)
        assertTrue(decoded.isCurrent)
        assertFalse(decoded.isReference)
        assertNull(decoded.accentColorIndex)
        assertNull(decoded.showWeekendOverride)
    }

    @Test
    fun semesterWithReferenceAndDisplayOverridesRoundTripsCleanly() {
        val ref =
            Semester(
                id = "sem-partner",
                name = "室友课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                periods = GdutPeriods.default,
                isCurrent = false,
                isReference = true,
                accentColorIndex = 3,
                showWeekendOverride = false,
            )

        val encoded = MintJson.encodeToString(Semester.serializer(), ref)
        val decoded = MintJson.decodeFromString(Semester.serializer(), encoded)
        assertEquals(ref, decoded)
        assertTrue(decoded.isReference)
        assertEquals(3, decoded.accentColorIndex)
        assertEquals(false, decoded.showWeekendOverride)
    }

    @Test
    fun currentSemesterNeverSelectsReferenceSemesterWhenPersonalExists() {
        val ref =
            Semester(
                id = "sem-ref",
                name = "伴侣课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                isCurrent = true,
                isReference = true,
            )
        val personal =
            Semester(
                id = "sem-personal",
                name = "我的学期",
                week1Monday = LocalDate.of(2026, 8, 31),
                totalWeeks = 20,
                isCurrent = false,
                isReference = false,
            )

        val snap = Snapshot(semesters = listOf(ref, personal))
        assertEquals("sem-personal", snap.currentSemester?.id)
    }

    @Test
    fun currentSemesterReturnsNullWhenOnlyReferenceSemestersExist() {
        val ref =
            Semester(
                id = "sem-ref-only",
                name = "参考课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                isCurrent = true,
                isReference = true,
            )

        val snap = Snapshot(semesters = listOf(ref))
        assertNull(snap.currentSemester)
    }

    @Test
    fun timetableDiffWeekRendersViewedReferenceSemesterWhileNextUpStaysBoundToPrimary() {
        val monday = LocalDate.of(2026, 8, 31)
        val primary =
            Semester(
                id = "sem-primary",
                name = "我的课表",
                week1Monday = monday,
                totalWeeks = 20,
                periods = GdutPeriods.default,
                isCurrent = true,
                isReference = false,
            )
        val reference =
            Semester(
                id = "sem-ref",
                name = "伴侣课表",
                week1Monday = monday,
                totalWeeks = 16,
                periods = GdutPeriods.default,
                isCurrent = false,
                isReference = true,
            )
        val myCourse =
            Course(
                id = "c-my",
                semesterId = primary.id,
                name = "高等数学",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
            )
        val partnerCourse =
            Course(
                id = "c-partner",
                semesterId = reference.id,
                name = "西方经济学",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
            )

        val snap = Snapshot(semesters = listOf(primary, reference), courses = listOf(myCourse, partnerCourse))

        // Viewing reference timetable renders only partner's course without mutating isCurrent
        val refCells = TimetableDiff.week(snap, null, week = 1, semesterId = reference.id)
        assertEquals(listOf("西方经济学"), refCells.map { it.occ.course.name })

        // Default (primary) still renders personal course
        val primaryCells = TimetableDiff.week(snap, null, week = 1)
        assertEquals(listOf("高等数学"), primaryCells.map { it.occ.course.name })

        // Global NextUp stays strictly bound to primary semester
        val now = LocalDateTime.of(2026, 8, 31, 7, 30)
        val next = NextUps.find(snap, now)
        assertEquals("高等数学", next?.occurrence?.course?.name)
    }

    @Test
    fun copyToNextSemesterClearsReferenceFlag() {
        val ref =
            Semester(
                id = "sem-ref",
                name = "参考课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                isCurrent = false,
                isReference = true,
            )
        val snap = Snapshot(semesters = listOf(ref))
        val cs =
            Edits.copyToNextSemester(
                s = snap,
                from = ref,
                name = "新个人学期",
                week1Monday = LocalDate.of(2027, 2, 22),
                now = 1000L,
                description = "复制",
            )
        val addedSem = cs.changes.mapNotNull { (it as? app.goke.core.change.Change.Add)?.after as? Semester }.single()
        assertFalse(addedSem.isReference)
        assertTrue(addedSem.isCurrent)
    }
}
