package app.goke.core.recurrence

import app.goke.core.agenda.Agenda
import app.goke.core.agenda.CourseItem
import app.goke.core.change.Edits
import app.goke.core.change.apply
import app.goke.core.change.undo
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.DayScheduleOverride
import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.sync.SnapshotMerger
import app.goke.core.util.MintJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

class DayScheduleOverrideTest {
    private val week1Monday = LocalDate.of(2026, 9, 7) // Monday

    private fun baseSemester(overrides: List<DayScheduleOverride> = emptyList()) =
        Semester(
            id = "sem-1",
            name = "2026秋",
            week1Monday = week1Monday,
            totalWeeks = 18,
            periods = GdutPeriods.default,
            dayOverrides = overrides,
        )

    private fun course(
        id: String,
        name: String,
        dayOfWeek: Int,
        startPeriod: Int = 1,
        endPeriod: Int = 2,
        weeks: Set<Int> = (1..16).toSet(),
        kind: EventKind = EventKind.NORMAL,
        startTime: LocalTime? = null,
        endTime: LocalTime? = null,
    ) = Course(
        id = id,
        semesterId = "sem-1",
        name = name,
        dayOfWeek = dayOfWeek,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        weeks = weeks,
        kind = kind,
        startTime = startTime,
        endTime = endTime,
    )

    @Test
    fun `MOVE shifts all regular classes from weekday onto weekend makeup day`() {
        val wedWeek5 = LocalDate.of(2026, 10, 7) // Week 5 Wed
        val satWeek5 = LocalDate.of(2026, 10, 10) // Week 5 Sat
        val ov =
            DayScheduleOverride(
                id = "ov-1",
                mode = DayScheduleOverrideMode.MOVE,
                sourceDate = wedWeek5,
                targetDate = satWeek5,
                label = "国庆调休",
            )
        val sem = baseSemester(listOf(ov))
        val c1 = course("c1", "高等数学", dayOfWeek = 3, startPeriod = 1, endPeriod = 2)
        val c2 = course("c2", "大学物理", dayOfWeek = 3, startPeriod = 3, endPeriod = 4)

        val wedOccs = CourseExpander.occurrences(sem, listOf(c1, c2), emptyList(), wedWeek5, wedWeek5)
        assertTrue(wedOccs.isEmpty(), "Source date should have no classes after MOVE")

        val satOccs = CourseExpander.occurrences(sem, listOf(c1, c2), emptyList(), satWeek5, satWeek5)
        assertEquals(2, satOccs.size)
        assertEquals(listOf("高等数学", "大学物理"), satOccs.map { it.course.name })
        assertTrue(satOccs.all { it.date == satWeek5 && it.week == 5 && it.originalWeek == 5 && it.rescheduled && it.dayOverrideId == ov.id })

        val agendaSat = Agenda.forDay(Snapshot(semesters = listOf(sem), courses = listOf(c1, c2)), satWeek5)
        assertEquals(2, agendaSat.filterIsInstance<CourseItem>().size)
    }

    @Test
    fun `CANCEL hides all regular classes on holiday date`() {
        val thuWeek5 = LocalDate.of(2026, 10, 1) // Week 4 Thu
        val ov =
            DayScheduleOverride(
                id = "ov-cancel",
                mode = DayScheduleOverrideMode.CANCEL,
                sourceDate = thuWeek5,
                label = "国庆节",
            )
        val sem = baseSemester(listOf(ov))
        val c1 = course("c1", "线性代数", dayOfWeek = 4)

        val occs = CourseExpander.occurrences(sem, listOf(c1), emptyList(), thuWeek5, thuWeek5)
        assertTrue(occs.isEmpty())

        val idx = CourseOccurrenceIndex(sem, listOf(c1), emptyList())
        assertNull(idx.occurrence("c1", 4))
    }

    @Test
    fun `cross-week MOVE is discovered when querying only target week`() {
        val wedWeek5 = LocalDate.of(2026, 10, 7) // Week 5 Wed
        val sunWeek4 = LocalDate.of(2026, 10, 4) // Week 4 Sun
        val ov =
            DayScheduleOverride(
                id = "ov-cross",
                mode = DayScheduleOverrideMode.MOVE,
                sourceDate = wedWeek5,
                targetDate = sunWeek4,
            )
        val sem = baseSemester(listOf(ov))
        val c1 = course("c1", "数据结构", dayOfWeek = 3)

        val sunOccs = CourseExpander.occurrences(sem, listOf(c1), emptyList(), sunWeek4, sunWeek4)
        assertEquals(1, sunOccs.size)
        assertEquals(sunWeek4, sunOccs[0].date)
        assertEquals(4, sunOccs[0].week)
        assertEquals(5, sunOccs[0].originalWeek)
        assertTrue(sunOccs[0].rescheduled)
        assertEquals(ov.id, sunOccs[0].dayOverrideId)

        val week4Occs = CourseExpander.occurrencesInWeek(sem, listOf(c1), emptyList(), 4)
        assertEquals(2, week4Occs.size) // Normal Week 4 Wed + Moved Week 5 Wed on Week 4 Sun
        val normalWed = week4Occs.first { it.date != sunWeek4 }
        assertFalse(normalWed.rescheduled)
        assertNull(normalWed.dayOverrideId)
    }

    @Test
    fun `EXAM and SHIFT are excluded by default and included when opted in`() {
        val wedWeek5 = LocalDate.of(2026, 10, 7)
        val satWeek5 = LocalDate.of(2026, 10, 10)
        val regular = course("c1", "操作系统", dayOfWeek = 3, startPeriod = 1, endPeriod = 2)
        val exam =
            course(
                id = "c2",
                name = "期中考试",
                dayOfWeek = 3,
                startPeriod = 5,
                endPeriod = 6,
                kind = EventKind.EXAM,
                startTime = LocalTime.of(14, 0),
                endTime = LocalTime.of(16, 0),
            )
        val shift = course("c3", "图书馆值班", dayOfWeek = 3, startPeriod = 7, endPeriod = 8, kind = EventKind.SHIFT)

        val semDefault =
            baseSemester(
                listOf(
                    DayScheduleOverride("ov1", DayScheduleOverrideMode.MOVE, wedWeek5, satWeek5, includeExamsAndShifts = false),
                ),
            )
        val wedDefault = CourseExpander.occurrences(semDefault, listOf(regular, exam, shift), emptyList(), wedWeek5, wedWeek5)
        val satDefault = CourseExpander.occurrences(semDefault, listOf(regular, exam, shift), emptyList(), satWeek5, satWeek5)
        assertEquals(setOf("期中考试", "图书馆值班"), wedDefault.map { it.course.name }.toSet())
        assertEquals(listOf("操作系统"), satDefault.map { it.course.name })

        val semInclude =
            baseSemester(
                listOf(
                    DayScheduleOverride("ov1", DayScheduleOverrideMode.MOVE, wedWeek5, satWeek5, includeExamsAndShifts = true),
                ),
            )
        val wedInclude = CourseExpander.occurrences(semInclude, listOf(regular, exam, shift), emptyList(), wedWeek5, wedWeek5)
        val satInclude = CourseExpander.occurrences(semInclude, listOf(regular, exam, shift), emptyList(), satWeek5, satWeek5)
        assertTrue(wedInclude.isEmpty())
        assertEquals(3, satInclude.size)
        val movedExam = satInclude.first { it.course.id == "c2" }
        assertEquals(LocalTime.of(14, 0), movedExam.start.toLocalTime())
        assertEquals(LocalTime.of(16, 0), movedExam.end.toLocalTime())
    }

    @Test
    fun `single-course CourseException takes precedence over day override`() {
        val wedWeek5 = LocalDate.of(2026, 10, 7)
        val satWeek5 = LocalDate.of(2026, 10, 10)
        val friWeek5 = LocalDate.of(2026, 10, 9)
        val sem =
            baseSemester(
                listOf(DayScheduleOverride("ov1", DayScheduleOverrideMode.MOVE, wedWeek5, satWeek5)),
            )
        val c1 = course("c1", "普通课", dayOfWeek = 3, startPeriod = 1, endPeriod = 2)
        val c2 = course("c2", "实验课", dayOfWeek = 3, startPeriod = 3, endPeriod = 4)
        val c3 = course("c3", "选修课", dayOfWeek = 3, startPeriod = 5, endPeriod = 6)

        val exReschedule =
            CourseException(
                id = "ex-1",
                courseId = "c2",
                week = 5,
                type = ExceptionType.RESCHEDULE,
                newWeek = 5,
                newDayOfWeek = 5, // Friday
                newStartPeriod = 3,
                newEndPeriod = 4,
            )
        val exCancel =
            CourseException(
                id = "ex-2",
                courseId = "c3",
                week = 5,
                type = ExceptionType.CANCEL,
            )

        val satOccs = CourseExpander.occurrences(sem, listOf(c1, c2, c3), listOf(exReschedule, exCancel), satWeek5, satWeek5)
        assertEquals(listOf("普通课"), satOccs.map { it.course.name })
        assertEquals("ov1", satOccs.single().dayOverrideId)

        val friOccs = CourseExpander.occurrences(sem, listOf(c1, c2, c3), listOf(exReschedule, exCancel), friWeek5, friWeek5)
        assertEquals(listOf("实验课"), friOccs.map { it.course.name })
        assertTrue(friOccs.single().rescheduled)
        assertNull(friOccs.single().dayOverrideId)

        val idx = CourseOccurrenceIndex(sem, listOf(c1, c2, c3), listOf(exReschedule, exCancel))
        assertEquals(satWeek5, idx.occurrence("c1", 5)?.date)
        assertEquals(friWeek5, idx.occurrence("c2", 5)?.date)
        assertNull(idx.occurrence("c3", 5))
    }

    @Test
    fun `validator rejects missing target, self-move, duplicate source, and circular overrides`() {
        val d1 = LocalDate.of(2026, 10, 1)
        val d2 = LocalDate.of(2026, 10, 2)
        val d3 = LocalDate.of(2026, 10, 3)

        assertEquals(
            DayOverrideValidationError.MISSING_TARGET_DATE,
            DayScheduleOverrides.validate(emptyList(), DayScheduleOverride("1", DayScheduleOverrideMode.MOVE, d1, null)),
        )
        assertEquals(
            DayOverrideValidationError.SAME_SOURCE_AND_TARGET,
            DayScheduleOverrides.validate(emptyList(), DayScheduleOverride("1", DayScheduleOverrideMode.MOVE, d1, d1)),
        )

        val existing = listOf(DayScheduleOverride("1", DayScheduleOverrideMode.MOVE, d1, d2))
        assertEquals(
            DayOverrideValidationError.DUPLICATE_SOURCE_DATE,
            DayScheduleOverrides.validate(existing, DayScheduleOverride("2", DayScheduleOverrideMode.CANCEL, d1)),
        )
        assertEquals(
            DayOverrideValidationError.CIRCULAR_OVERRIDE,
            DayScheduleOverrides.validate(existing, DayScheduleOverride("2", DayScheduleOverrideMode.MOVE, d2, d1)),
        )

        val chain = existing + DayScheduleOverride("2", DayScheduleOverrideMode.MOVE, d2, d3)
        assertNull(DayScheduleOverrides.validate(existing, DayScheduleOverride("2", DayScheduleOverrideMode.MOVE, d2, d3)))
        assertEquals(
            DayOverrideValidationError.CIRCULAR_OVERRIDE,
            DayScheduleOverrides.validate(chain, DayScheduleOverride("3", DayScheduleOverrideMode.MOVE, d3, d1)),
        )
    }

    @Test
    fun `preview reports affected classes, conflicts, skipped exceptions, and excluded exams`() {
        val wedWeek5 = LocalDate.of(2026, 10, 7)
        val satWeek5 = LocalDate.of(2026, 10, 10)
        val sem = baseSemester()
        val c1 = course("c1", "高等数学", dayOfWeek = 3, startPeriod = 1, endPeriod = 2)
        val c2 = course("c2", "已单独调课", dayOfWeek = 3, startPeriod = 3, endPeriod = 4)
        val exam = course("c3", "随堂考", dayOfWeek = 3, startPeriod = 5, endPeriod = 6, kind = EventKind.EXAM)
        val satExisting = course("c4", "周末公选", dayOfWeek = 6, startPeriod = 1, endPeriod = 2)
        val ex = CourseException("ex1", "c2", 5, ExceptionType.CANCEL)

        val candidate = DayScheduleOverride("cand", DayScheduleOverrideMode.MOVE, wedWeek5, satWeek5)
        val preview = DayScheduleOverrides.preview(sem, listOf(c1, c2, exam, satExisting), listOf(ex), candidate)

        assertTrue(preview.isValid)
        assertEquals(listOf("高等数学"), preview.affectedOccurrences.map { it.course.name })
        assertEquals(1, preview.conflicts.size)
        assertEquals(
            "高等数学",
            preview.conflicts[0]
                .moved.course.name,
        )
        assertEquals(
            "周末公选",
            preview.conflicts[0]
                .existing.course.name,
        )
        assertEquals(1, preview.skippedByExceptionCount)
        assertEquals(1, preview.excludedExamOrShiftCount)
    }

    @Test
    fun `JSON serialization is backward compatible and round-trips through ChangeSet and SnapshotMerger`() {
        val legacyJson = """{"_t":"semester","id":"s1","name":"Legacy","week1Monday":"2026-09-07"}"""
        val decodedLegacy = MintJson.decodeFromString(Semester.serializer(), legacyJson)
        assertTrue(decodedLegacy.dayOverrides.isEmpty())

        val ov =
            DayScheduleOverride(
                id = "ov-1",
                mode = DayScheduleOverrideMode.MOVE,
                sourceDate = LocalDate.of(2026, 10, 7),
                targetDate = LocalDate.of(2026, 10, 10),
                label = "国庆调休",
                includeExamsAndShifts = true,
            )
        val sem = baseSemester(listOf(ov)).copy(updatedAt = 200L)
        val encoded = MintJson.encodeToString(Semester.serializer(), sem)
        val decoded = MintJson.decodeFromString(Semester.serializer(), encoded)
        assertEquals(sem, decoded)

        val initialSnap = Snapshot(semesters = listOf(baseSemester().copy(updatedAt = 100L)))
        val cs = Edits.save(initialSnap, sem, "add override", 200L)
        val applied = initialSnap.apply(cs, 200L)
        assertEquals(
            1,
            applied.semesters
                .single()
                .dayOverrides.size,
        )

        val undone = applied.undo(cs, 201L)
        assertTrue(
            undone.semesters
                .single()
                .dayOverrides
                .isEmpty(),
        )

        val merge = SnapshotMerger.merge(local = initialSnap, remote = applied)
        assertNotNull(merge.mergedSnapshot.semesters.singleOrNull { it.dayOverrides == listOf(ov) })
        assertFalse(merge.remoteNeedsUpdate)
    }
}
