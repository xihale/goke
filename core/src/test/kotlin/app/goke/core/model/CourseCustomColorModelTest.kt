package app.goke.core.model

import app.goke.core.change.Change
import app.goke.core.export.SharedTimetable
import app.goke.core.importer.ImportPlanner
import app.goke.core.util.MintJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class CourseCustomColorModelTest {
    private val sem =
        Semester(
            id = "sem-1",
            name = "2026秋",
            week1Monday = LocalDate.of(2026, 9, 7),
            totalWeeks = 18,
            isCurrent = true,
        )

    @Test
    fun courseJsonDeserializationDefaultsCustomColorToNullAndPreservesExplicitValue() {
        val legacyJson =
            """
            {
              "id": "c-legacy",
              "semesterId": "sem-1",
              "name": "高等数学",
              "dayOfWeek": 1,
              "startPeriod": 1,
              "endPeriod": 2,
              "weeks": [1, 2],
              "colorIndex": 3
            }
            """.trimIndent()
        val legacy = MintJson.decodeFromString(Course.serializer(), legacyJson)
        assertNull(legacy.customColor)
        assertEquals(3, legacy.colorIndex)

        val colored = legacy.copy(customColor = 0xFFE55353.toInt())
        val encoded = MintJson.encodeToString(Course.serializer(), colored)
        val decoded = MintJson.decodeFromString(Course.serializer(), encoded)
        assertEquals(0xFFE55353.toInt(), decoded.customColor)
    }

    @Test
    fun normalizeCustomColorMasksAlphaToOpaque() {
        assertNull(Course.normalizeCustomColor(null))
        assertEquals(0xFF123456.toInt(), Course.normalizeCustomColor(0x00123456))
        assertEquals(0xFFABCDEF.toInt(), Course.normalizeCustomColor(0x40ABCDEF))
        assertEquals(0xFFE55353.toInt(), Course.normalizeCustomColor(0xFFE55353.toInt()))
    }

    @Test
    fun sharedTimetableRoundTripsCustomColorAndHandlesLegacyJson() {
        val customCourse =
            Course(
                id = "c1",
                semesterId = sem.id,
                name = "编译原理",
                teacher = "王老师",
                room = "教1-201",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 2, 3),
                colorIndex = 2,
                customColor = 0x40E87A3E, // translucent input should be normalized
            )
        val defaultCourse =
            Course(
                id = "c2",
                semesterId = sem.id,
                name = "线性代数",
                dayOfWeek = 4,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                colorIndex = 5,
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(customCourse, defaultCourse))
        val payload = SharedTimetable.fromSnapshot(snap, displayName = "测试分享", updatedAt = 1000L)
        val raw = SharedTimetable.toJson(payload)
        val parsed = SharedTimetable.fromJson(raw)
        val imported = SharedTimetable.toImport(parsed, sem, now = 2000L)
        assertTrue(imported.ok)
        val byName = imported.value!!.courses.associateBy { it.name }
        assertEquals(0xFFE87A3E.toInt(), byName.getValue("编译原理").customColor)
        assertEquals(2, byName.getValue("编译原理").colorIndex)
        assertNull(byName.getValue("线性代数").customColor)

        // Legacy payload without customColor field still imports cleanly as null
        val legacyRaw = raw.replace(Regex(",\"customColor\":(?:null|-?\\d+)"), "")
        val legacyImported = SharedTimetable.toImport(SharedTimetable.fromJson(legacyRaw), sem, now = 3000L)
        assertTrue(legacyImported.ok)
        assertTrue(legacyImported.value!!.courses.all { it.customColor == null })
    }

    @Test
    fun importPlannerPreservesExistingCustomColorOnReimport() {
        val existing =
            Course(
                id = "c-imp",
                semesterId = sem.id,
                name = "数据结构",
                teacher = "李老师",
                room = "教2-101",
                dayOfWeek = 3,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(1, 2, 3),
                colorIndex = 4,
                customColor = 0xFF9354C9.toInt(),
                source = Source.IMPORT,
            )
        val reimported =
            Course(
                id = "c-new",
                semesterId = sem.id,
                name = "数据结构",
                teacher = "李老师",
                room = "教2-202",
                dayOfWeek = 3,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(1, 2, 3, 4),
                colorIndex = 0,
                customColor = null,
                source = Source.IMPORT,
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(existing))
        val changeSet = ImportPlanner.planCourses(snap, sem, listOf(reimported), now = 5000L, description = "reimport")
        val mod = changeSet.changes.filterIsInstance<Change.Modify>().single()
        val after = mod.after as Course
        assertEquals(existing.id, after.id)
        assertEquals(4, after.colorIndex)
        assertEquals(0xFF9354C9.toInt(), after.customColor)
        assertEquals("教2-202", after.room)
    }
}
