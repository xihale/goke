package app.goke.core.importer

import app.goke.core.change.Change
import app.goke.core.export.SharedCourse
import app.goke.core.export.SharedPeriodTime
import app.goke.core.export.SharedSemester
import app.goke.core.export.SharedTimetable
import app.goke.core.export.SharedTimetablePayload
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

class ImportDestinationPlannerTest {
    private val primarySemester =
        Semester(
            id = "sem-primary",
            name = "2026秋季学期",
            week1Monday = LocalDate.of(2026, 8, 31),
            totalWeeks = 18,
            periods = GdutPeriods.default,
            isCurrent = true,
            isReference = false,
            updatedAt = 1000L,
        )

    private val existingPrimaryCourse =
        Course(
            id = "course-existing",
            semesterId = primarySemester.id,
            name = "原有课程",
            dayOfWeek = 1,
            startPeriod = 1,
            endPeriod = 2,
            weeks = setOf(1, 2, 3),
            source = Source.IMPORT,
            updatedAt = 1000L,
        )

    @Test
    fun `defaultTargetMode selects safe defaults for share and file imports`() {
        assertEquals(
            ImportTargetMode.NEW_REFERENCE,
            ImportPlanner.defaultTargetMode(listOf(primarySemester), isShareImport = true),
        )
        assertEquals(
            ImportTargetMode.EXISTING_SEMESTER,
            ImportPlanner.defaultTargetMode(listOf(primarySemester), isShareImport = false),
        )
        assertEquals(
            ImportTargetMode.AUTO_PRIMARY,
            ImportPlanner.defaultTargetMode(emptyList(), isShareImport = true),
        )
        assertEquals(
            ImportTargetMode.AUTO_PRIMARY,
            ImportPlanner.defaultTargetMode(emptyList(), isShareImport = false),
        )
        assertEquals(
            ImportTargetMode.EXISTING_SEMESTER,
            ImportPlanner.defaultTargetMode(listOf(primarySemester), isShareImport = true, targetSemesterId = primarySemester.id),
        )
    }

    @Test
    fun `wakeup reference import with metadata creates isolated reference semester without mutating primary`() {
        val snap = Snapshot(semesters = listOf(primarySemester), courses = listOf(existingPrimaryCourse))
        val customPeriods =
            listOf(
                PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                PeriodTime(2, LocalTime.of(8, 55), LocalTime.of(9, 40)),
            )
        val wakeUpMonday = LocalDate.of(2026, 9, 7)

        val usedSem =
            ImportPlanner.resolveTargetSemester(
                mode = ImportTargetMode.NEW_REFERENCE,
                existingSemester = primarySemester,
                baseFallbackSemester = primarySemester,
                newSemesterId = "sem-ref-1",
                referenceName = "室友的WakeUp课表",
                autoPrimaryName = "默认学期",
                fallbackWeek1Monday = LocalDate.of(2026, 8, 31),
                now = 2000L,
                applyMetadata = true,
                suggestedWeek1Monday = wakeUpMonday,
                suggestedTotalWeeks = 20,
                suggestedPeriods = customPeriods,
            )

        assertEquals("sem-ref-1", usedSem.id)
        assertTrue(usedSem.isReference)
        assertFalse(usedSem.isCurrent)
        assertEquals(wakeUpMonday, usedSem.week1Monday)
        assertEquals(20, usedSem.totalWeeks)
        assertEquals(customPeriods, usedSem.periods)

        val importedCourse =
            Course(
                id = "c-wu-1",
                semesterId = primarySemester.id, // deliberately mismatched to verify remapping
                name = "离散数学",
                dayOfWeek = 2,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2, 3, 4),
                source = Source.IMPORT,
                updatedAt = 2000L,
            )
        val rawPlan = ImportPlanner.planCourses(snap, usedSem, listOf(importedCourse), 2000L, "wakeup", replaceImported = false)
        val finalCs =
            ImportPlanner.finalizeTimetableChangeSet(
                cs = rawPlan,
                mode = ImportTargetMode.NEW_REFERENCE,
                existingSemester = primarySemester,
                usedSemester = usedSem,
                maxWeek = 4,
            )

        val addedSemesters = finalCs.changes.filterIsInstance<Change.Add>().mapNotNull { it.after as? Semester }
        val modifiedSemesters = finalCs.changes.filterIsInstance<Change.Modify>().mapNotNull { it.after as? Semester }
        val addedCourses = finalCs.changes.filterIsInstance<Change.Add>().mapNotNull { it.after as? Course }
        val removedCourses = finalCs.changes.filterIsInstance<Change.Remove>().mapNotNull { it.before as? Course }

        assertEquals(1, addedSemesters.size)
        assertEquals("sem-ref-1", addedSemesters.single().id)
        assertTrue(addedSemesters.single().isReference)
        assertEquals(wakeUpMonday, addedSemesters.single().week1Monday)
        assertTrue(modifiedSemesters.isEmpty())
        assertTrue(removedCourses.isEmpty())
        assertEquals(1, addedCourses.size)
        assertEquals("sem-ref-1", addedCourses.single().semesterId)
    }

    @Test
    fun `share import defaults to isolated reference semester when primary exists and auto-primary on first run`() {
        val payload =
            SharedTimetablePayload(
                name = "小明的课表",
                updatedAt = 2000L,
                semester =
                    SharedSemester(
                        name = "2026秋",
                        week1Monday = "2026-09-07",
                        totalWeeks = 20,
                        periods =
                            listOf(
                                SharedPeriodTime(1, "08:00", "08:45"),
                                SharedPeriodTime(2, "08:55", "09:40"),
                            ),
                    ),
                courses =
                    listOf(
                        SharedCourse(
                            name = "操作系统",
                            teacher = "李老师",
                            room = "教2-101",
                            dayOfWeek = 3,
                            startPeriod = 1,
                            endPeriod = 2,
                            weeks = listOf(1, 2, 3, 4),
                            colorIndex = 2,
                            kind = "NORMAL",
                            note = "",
                        ),
                    ),
                exceptions = emptyList(),
            )
        val parsed = SharedTimetable.toImport(payload, primarySemester, 2000L).value!!

        // Case 1: primary semester exists -> default NEW_REFERENCE leaves primary untouched
        val snapWithPrimary = Snapshot(semesters = listOf(primarySemester), courses = listOf(existingPrimaryCourse))
        val refCs =
            SharedTimetable.planImportForDestination(
                snapshot = snapWithPrimary,
                mode = ImportTargetMode.NEW_REFERENCE,
                existingSemester = primarySemester,
                baseFallbackSemester = primarySemester,
                imported = parsed,
                now = 2000L,
                description = "share-ref",
                newSemesterId = "sem-share-ref",
                referenceName = "小明的课表",
                autoPrimaryName = "2026秋",
                fallbackWeek1Monday = LocalDate.of(2026, 8, 31),
            )

        val refSem =
            refCs.changes
                .filterIsInstance<Change.Add>()
                .mapNotNull { it.after as? Semester }
                .single()
        assertEquals("sem-share-ref", refSem.id)
        assertTrue(refSem.isReference)
        assertFalse(refSem.isCurrent)
        assertEquals(LocalDate.of(2026, 9, 7), refSem.week1Monday)
        assertEquals(20, refSem.totalWeeks)
        assertTrue(refCs.changes.filterIsInstance<Change.Modify>().isEmpty())
        assertTrue(refCs.changes.filterIsInstance<Change.Remove>().isEmpty())
        val refCourse =
            refCs.changes
                .filterIsInstance<Change.Add>()
                .mapNotNull { it.after as? Course }
                .single()
        assertEquals("sem-share-ref", refCourse.semesterId)

        // Case 2: zero semesters -> AUTO_PRIMARY creates active primary semester with imported metadata
        val emptySnap = Snapshot()
        val firstRunCs =
            SharedTimetable.planImportForDestination(
                snapshot = emptySnap,
                mode = ImportTargetMode.AUTO_PRIMARY,
                existingSemester = null,
                baseFallbackSemester = null,
                imported = parsed,
                now = 2000L,
                description = "share-first-run",
                newSemesterId = "sem-auto-primary",
                referenceName = "小明的课表",
                autoPrimaryName = "2026秋",
                fallbackWeek1Monday = LocalDate.of(2026, 8, 31),
            )
        val autoSem =
            firstRunCs.changes
                .filterIsInstance<Change.Add>()
                .mapNotNull { it.after as? Semester }
                .single()
        assertEquals("sem-auto-primary", autoSem.id)
        assertTrue(autoSem.isCurrent)
        assertFalse(autoSem.isReference)
        assertEquals(LocalDate.of(2026, 9, 7), autoSem.week1Monday)
        assertEquals(20, autoSem.totalWeeks)
        assertEquals(2, autoSem.periods.size)
        val firstRunCourse =
            firstRunCs.changes
                .filterIsInstance<Change.Add>()
                .mapNotNull { it.after as? Course }
                .single()
        assertEquals("sem-auto-primary", firstRunCourse.semesterId)

        // Case 3: EXISTING_SEMESTER with replaceImported = false preserves existing imported course
        val mergeCs =
            SharedTimetable.planImportForDestination(
                snapshot = snapWithPrimary,
                mode = ImportTargetMode.EXISTING_SEMESTER,
                existingSemester = primarySemester,
                baseFallbackSemester = primarySemester,
                imported = parsed,
                now = 2000L,
                description = "share-merge",
                newSemesterId = "unused",
                referenceName = "小明的课表",
                autoPrimaryName = "2026秋",
                fallbackWeek1Monday = LocalDate.of(2026, 8, 31),
                applySemesterMetadata = false,
                replaceImported = false,
            )
        assertTrue(mergeCs.changes.filterIsInstance<Change.Remove>().isEmpty())
        assertTrue(mergeCs.changes.filterIsInstance<Change.Modify>().isEmpty())

        // Case 4: EXISTING_SEMESTER with replaceImported = true removes stale imported course
        val replaceCs =
            SharedTimetable.planImportForDestination(
                snapshot = snapWithPrimary,
                mode = ImportTargetMode.EXISTING_SEMESTER,
                existingSemester = primarySemester,
                baseFallbackSemester = primarySemester,
                imported = parsed,
                now = 2000L,
                description = "share-replace",
                newSemesterId = "unused",
                referenceName = "小明的课表",
                autoPrimaryName = "2026秋",
                fallbackWeek1Monday = LocalDate.of(2026, 8, 31),
                applySemesterMetadata = false,
                replaceImported = true,
            )
        val removed = replaceCs.changes.filterIsInstance<Change.Remove>().mapNotNull { it.before as? Course }
        assertEquals(listOf(existingPrimaryCourse.id), removed.map { it.id })
    }
}
