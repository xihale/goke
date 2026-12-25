package app.goke.core

import app.goke.core.agenda.NextUps
import app.goke.core.agenda.TimetableDiff
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.change.apply
import app.goke.core.change.undo
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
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
        assertNull(decoded.academicTerm)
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
                academicTerm = "202601",
            )

        val encoded = MintJson.encodeToString(Semester.serializer(), ref)
        val decoded = MintJson.decodeFromString(Semester.serializer(), encoded)
        assertEquals(ref, decoded)
        assertTrue(decoded.isReference)
        assertEquals(3, decoded.accentColorIndex)
        assertEquals(false, decoded.showWeekendOverride)
        assertEquals("202601", decoded.academicTerm)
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
    fun copyToNextSemesterClearsReferenceFlagAndAcademicTerm() {
        val ref =
            Semester(
                id = "sem-ref",
                name = "参考课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                isCurrent = false,
                isReference = true,
                academicTerm = "202601",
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
        val addedSem = cs.changes.mapNotNull { (it as? Change.Add)?.after as? Semester }.single()
        assertFalse(addedSem.isReference)
        assertTrue(addedSem.isCurrent)
        assertNull(addedSem.academicTerm)
    }

    @Test
    fun resolveTargetSemesterHandlesExactMatchAdoptionAndAutoCreateWithUndo() {
        // 1. Empty default semester adoption
        val emptyDefault =
            Semester(
                id = "sem-default",
                name = "默认学期",
                week1Monday = LocalDate.of(2026, 8, 31),
                totalWeeks = 18,
                isCurrent = true,
            )
        val adoptedEmpty =
            JxfwSync.resolveTargetSemester(
                snap = Snapshot(semesters = listOf(emptyDefault)),
                term = "202601",
                termName = "2026-2027-1",
                week1Monday = LocalDate.of(2026, 9, 7),
                maxLessonWeek = 20,
                promoteToCurrent = true,
            )
        assertFalse(adoptedEmpty.isNew)
        assertEquals("sem-default", adoptedEmpty.semester.id)
        assertEquals("202601", adoptedEmpty.semester.academicTerm)
        assertEquals("2026-2027-1", adoptedEmpty.semester.name)
        assertEquals(LocalDate.of(2026, 9, 7), adoptedEmpty.semester.week1Monday)
        assertEquals(20, adoptedEmpty.semester.totalWeeks)

        // 2. Exact match ignores reference semester and updates personal bound semester
        val refSameTerm =
            Semester(
                id = "sem-ref-202601",
                name = "参考 202601",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                isCurrent = false,
                isReference = true,
                academicTerm = "202601",
            )
        val personal202601 =
            Semester(
                id = "sem-202601",
                name = "2026-2027-1",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                isCurrent = false,
                academicTerm = "202601",
            )
        val personal202602 =
            Semester(
                id = "sem-202602",
                name = "2026-2027-2",
                week1Monday = LocalDate.of(2027, 3, 1),
                totalWeeks = 20,
                isCurrent = true,
                academicTerm = "202602",
            )
        val exact =
            JxfwSync.resolveTargetSemester(
                snap = Snapshot(semesters = listOf(refSameTerm, personal202601, personal202602)),
                term = "202601",
                termName = "2026-2027-1",
                week1Monday = null,
                maxLessonWeek = 19,
                promoteToCurrent = true,
            )
        assertFalse(exact.isNew)
        assertEquals("sem-202601", exact.semester.id)
        assertTrue(exact.semester.isCurrent)
        assertEquals(19, exact.semester.totalWeeks)
        assertTrue(
            exact.changes.any {
                it is Change.Modify && it.before.id == "sem-202602" && !(it.after as Semester).isCurrent
            },
        )

        // 3. Legacy mixed-term adoption picks unbound semester containing matching course prefix
        val legacyUnbound =
            Semester(
                id = "sem-legacy",
                name = "旧学期",
                week1Monday = LocalDate.of(2026, 8, 31),
                totalWeeks = 18,
                isCurrent = true,
                academicTerm = null,
            )
        val c202601 =
            Course(
                id = "${JxfwSync.COURSE_PREFIX}202601/1/1-2/高等数学",
                semesterId = legacyUnbound.id,
                name = "高等数学",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                source = Source.IMPORT,
            )
        val c202502 =
            Course(
                id = "${JxfwSync.COURSE_PREFIX}202502/2/3-4/大学物理",
                semesterId = legacyUnbound.id,
                name = "大学物理",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 2),
                source = Source.IMPORT,
            )
        val mixedSnap = Snapshot(semesters = listOf(legacyUnbound), courses = listOf(c202601, c202502))
        val adoptedMixed =
            JxfwSync.resolveTargetSemester(
                snap = mixedSnap,
                term = "202601",
                termName = "2026-2027-1",
                week1Monday = LocalDate.of(2026, 9, 7),
                maxLessonWeek = 18,
                promoteToCurrent = true,
            )
        assertFalse(adoptedMixed.isNew)
        assertEquals("sem-legacy", adoptedMixed.semester.id)
        assertEquals("202601", adoptedMixed.semester.academicTerm)

        // 4. Auto-create backfills single-term unbound current semester and supports atomic Undo
        val singleOldSnap = Snapshot(semesters = listOf(legacyUnbound), courses = listOf(c202601))
        val created =
            JxfwSync.resolveTargetSemester(
                snap = singleOldSnap,
                term = "202602",
                termName = "2026-2027-2",
                week1Monday = LocalDate.of(2027, 3, 1),
                maxLessonWeek = 18,
                promoteToCurrent = true,
            )
        assertTrue(created.isNew)
        assertEquals("202602", created.semester.academicTerm)
        assertTrue(created.semester.isCurrent)
        val cs = ChangeSet("cs-create-sem", "新建学期", Source.IMPORT, 1000L, created.changes)
        val after = singleOldSnap.apply(cs, 1000L)
        assertEquals(2, after.semesters.count { it.deletedAt == null })
        val oldAfter = after.semesters.single { it.id == "sem-legacy" }
        assertEquals("202601", oldAfter.academicTerm)
        assertFalse(oldAfter.isCurrent)
        assertEquals(created.semester.id, after.currentSemester?.id)

        val undone = after.undo(cs, 2000L)
        val oldUndone = undone.semesters.single { it.id == "sem-legacy" }
        assertNull(oldUndone.academicTerm)
        assertTrue(oldUndone.isCurrent)
        assertTrue(undone.semesters.none { it.id == created.semester.id })
        assertEquals("sem-legacy", undone.currentSemester?.id)
    }

    @Test
    fun reconcileAcademicCoursesRespectsSameSemesterTombstoneAndMigratesCrossSemester() {
        val semA = Semester(id = "sem-a", name = "202601", week1Monday = LocalDate.of(2026, 9, 7), totalWeeks = 20, academicTerm = "202601")
        val semB = Semester(id = "sem-b", name = "202602", week1Monday = LocalDate.of(2027, 3, 1), totalWeeks = 20, academicTerm = "202602")
        val idDeletedSame = "${JxfwSync.COURSE_PREFIX}202602/1/1-2/同学期已删"
        val idTombstoneCross = "${JxfwSync.COURSE_PREFIX}202602/2/3-4/跨学期复活"
        val idModifiedCross = "${JxfwSync.COURSE_PREFIX}202602/3/5-6/跨学期已改"

        val existing =
            listOf(
                Course(
                    id = idDeletedSame,
                    semesterId = semB.id,
                    name = "同学期已删",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(1, 2),
                    source = Source.IMPORT,
                    deletedAt = 500L,
                ),
                Course(
                    id = idTombstoneCross,
                    semesterId = semA.id,
                    name = "跨学期复活",
                    room = "旧教室",
                    dayOfWeek = 2,
                    startPeriod = 3,
                    endPeriod = 4,
                    weeks = setOf(1),
                    source = Source.IMPORT,
                    userModified = true,
                    deletedAt = 600L,
                ),
                Course(
                    id = idModifiedCross,
                    semesterId = semA.id,
                    name = "跨学期已改",
                    room = "用户自填教室",
                    dayOfWeek = 3,
                    startPeriod = 5,
                    endPeriod = 6,
                    weeks = setOf(1, 3, 5),
                    source = Source.IMPORT,
                    userModified = true,
                ),
            )
        val want =
            listOf(
                Course(
                    id = idDeletedSame,
                    semesterId = semB.id,
                    name = "同学期已删",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(1, 2, 3),
                    source = Source.IMPORT,
                ),
                Course(
                    id = idTombstoneCross,
                    semesterId = semB.id,
                    name = "跨学期复活",
                    room = "教务新教室",
                    dayOfWeek = 2,
                    startPeriod = 3,
                    endPeriod = 4,
                    weeks = setOf(1, 2, 3, 4),
                    source = Source.IMPORT,
                ),
                Course(
                    id = idModifiedCross,
                    semesterId = semB.id,
                    name = "跨学期已改",
                    room = "教务默认教室",
                    dayOfWeek = 3,
                    startPeriod = 5,
                    endPeriod = 6,
                    weeks = setOf(1, 2),
                    source = Source.IMPORT,
                ),
            )
        val snap = Snapshot(semesters = listOf(semA, semB), courses = existing)
        val changes =
            JxfwSync.reconcileAcademicCourses(
                snap = snap,
                semesterId = semB.id,
                scopePrefix = "${JxfwSync.COURSE_PREFIX}202602/",
                wantCourses = want,
                forceReset = false,
            )
        val after = snap.apply(ChangeSet("cs-reconcile", "对账", Source.IMPORT, 1000L, changes), 1000L)

        // Same-semester tombstone stays deleted when forceReset = false
        val sameDeleted = after.courses.single { it.id == idDeletedSame }
        assertEquals(500L, sameDeleted.deletedAt)

        // Cross-semester tombstone is revived & re-homed to semB with fresh academic fields
        val revived = after.courses.single { it.id == idTombstoneCross }
        assertNull(revived.deletedAt)
        assertFalse(revived.userModified)
        assertEquals(semB.id, revived.semesterId)
        assertEquals("教务新教室", revived.room)
        assertEquals(setOf(1, 2, 3, 4), revived.weeks)

        // Cross-semester live userModified course is re-homed while preserving user edits
        val migrated = after.courses.single { it.id == idModifiedCross }
        assertNull(migrated.deletedAt)
        assertTrue(migrated.userModified)
        assertEquals(semB.id, migrated.semesterId)
        assertEquals("用户自填教室", migrated.room)
        assertEquals(setOf(1, 3, 5), migrated.weeks)
    }
}
