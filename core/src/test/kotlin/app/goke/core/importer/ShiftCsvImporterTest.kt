package app.goke.core.importer

import app.goke.core.TestUtil
import app.goke.core.agenda.TimetableDiff
import app.goke.core.change.Change
import app.goke.core.change.apply
import app.goke.core.export.XlsxTimetableWriter
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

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

    @Test
    fun detectsAndParsesSingleSheetXlsxWithMultiWeekHeadersAndMergedCells() {
        val bytes =
            buildTestXlsx(
                listOf(
                    TestSheet(
                        name = "12月排班",
                        cells =
                            listOf(
                                // 整行合并标题（含日期区间，不应被误判为日期表头）
                                TestCell(1, 1, "12/1-12/31 图书馆排班表"),
                                // 第 1 周表头
                                TestCell(2, 1, "节次\\星期"),
                                TestCell(2, 2, "周二 12/1"),
                                TestCell(2, 3, "周三 12/2"),
                                TestCell(2, 4, "周四 12/3"),
                                TestCell(2, 5, "周五 12/4"),
                                TestCell(3, 1, "1"),
                                TestCell(4, 1, "2"),
                                TestCell(5, 1, "3"),
                                TestCell(5, 3, "贺怡"), // 合并 C5:C6 跨 3-4 节
                                TestCell(5, 5, "韩亮"), // 合并 E5:E6 跨 3-4 节
                                TestCell(6, 1, "4"),
                                // 整行午休分隔（不应被当成人员）
                                TestCell(7, 1, "午休"),
                                TestCell(8, 1, "5"),
                                TestCell(8, 4, "韩亮"), // 合并 D8:D10 跨 5-7 节
                                TestCell(9, 1, "6"),
                                TestCell(10, 1, "7"),
                                // 第 2 周重复表头
                                TestCell(11, 1, "节次\\星期"),
                                TestCell(11, 2, "周一 12月7日"),
                                TestCell(11, 3, "周二 12月8日"),
                                TestCell(12, 1, "3"),
                                TestCell(12, 2, "贺怡/韩亮"), // 合并 B12:B13 同班两人
                                TestCell(13, 1, "4"),
                            ),
                        merges = listOf("A1:E1", "C5:C6", "E5:E6", "A7:E7", "D8:D10", "B12:B13"),
                    ),
                ),
            )

        assertTrue(ShiftCsvImporter.looksLikeShiftXlsx(bytes))
        val parsed = ShiftCsvImporter.parseXlsx(bytes, sem)
        assertNotNull(parsed)
        parsed!!
        assertEquals(listOf("韩亮", "贺怡"), parsed.people)
        assertFalse("午休" in parsed.people)
        assertEquals(3, parsed.shiftCounts["韩亮"])
        assertEquals(2, parsed.shiftCounts["贺怡"])

        assertTrue(parsed.entries.any { it.person == "贺怡" && it.date == LocalDate.of(2026, 12, 2) && it.startPeriod == 3 && it.endPeriod == 4 })
        assertTrue(parsed.entries.any { it.person == "韩亮" && it.date == LocalDate.of(2026, 12, 3) && it.startPeriod == 5 && it.endPeriod == 7 })
        assertTrue(parsed.entries.any { it.person == "韩亮" && it.date == LocalDate.of(2026, 12, 4) && it.startPeriod == 3 && it.endPeriod == 4 })
        assertTrue(parsed.entries.any { it.person == "贺怡" && it.date == LocalDate.of(2026, 12, 7) && it.startPeriod == 3 && it.endPeriod == 4 })
        assertTrue(parsed.entries.any { it.person == "韩亮" && it.date == LocalDate.of(2026, 12, 7) && it.startPeriod == 3 && it.endPeriod == 4 })
    }

    @Test
    fun parsesMultiSheetXlsxWithExcelSerialDatesAndMergedPeriods() {
        // 46357 = 2026-12-01, 46358 = 2026-12-02, 46364 = 2026-12-08, 46365 = 2026-12-09
        val bytes =
            buildTestXlsx(
                listOf(
                    TestSheet(
                        name = "第1周",
                        cells =
                            listOf(
                                TestCell(1, 1, "节次"),
                                TestCell(1, 2, "46357", numeric = true),
                                TestCell(1, 3, "46358.0", numeric = true),
                                TestCell(2, 1, "3-4节"),
                                TestCell(2, 2, "贺怡"),
                                TestCell(3, 1, "5"),
                                TestCell(3, 3, "韩亮"),
                                TestCell(4, 1, "6"),
                            ),
                        merges = listOf("C3:C4"),
                    ),
                    TestSheet(
                        name = "第2周",
                        cells =
                            listOf(
                                TestCell(1, 1, "节次"),
                                TestCell(1, 2, "46364", numeric = true),
                                TestCell(1, 3, "46365", numeric = true),
                                TestCell(2, 1, "1"),
                                TestCell(2, 2, "贺怡"),
                                TestCell(3, 1, "2"),
                                TestCell(4, 1, "3"),
                                TestCell(4, 3, "王小明\n赵小红"),
                            ),
                        merges = listOf("B2:B3"),
                    ),
                ),
            )

        assertTrue(ShiftCsvImporter.looksLikeShiftXlsx(bytes))
        val parsed = ShiftCsvImporter.parseXlsx(bytes, sem)
        assertNotNull(parsed)
        parsed!!
        assertEquals(2, parsed.shiftCounts["贺怡"])
        assertEquals(1, parsed.shiftCounts["韩亮"])
        assertEquals(1, parsed.shiftCounts["王小明"])
        assertEquals(1, parsed.shiftCounts["赵小红"])
        assertTrue(parsed.entries.any { it.person == "贺怡" && it.date == LocalDate.of(2026, 12, 1) && it.startPeriod == 3 && it.endPeriod == 4 })
        assertTrue(parsed.entries.any { it.person == "韩亮" && it.date == LocalDate.of(2026, 12, 2) && it.startPeriod == 5 && it.endPeriod == 6 })
        assertTrue(parsed.entries.any { it.person == "贺怡" && it.date == LocalDate.of(2026, 12, 8) && it.startPeriod == 1 && it.endPeriod == 2 })
        assertTrue(parsed.entries.any { it.person == "王小明" && it.date == LocalDate.of(2026, 12, 9) && it.startPeriod == 3 && it.endPeriod == 3 })
        assertTrue(parsed.entries.any { it.person == "赵小红" && it.date == LocalDate.of(2026, 12, 9) && it.startPeriod == 3 && it.endPeriod == 3 })
    }

    @Test
    fun rejectsTimetableXlsxWorkbooksSoTheyRouteToTimetableImporter() {
        // 1. 常规课程表.xlsx（表头为 周一..周日）
        assertFalse(ShiftCsvImporter.looksLikeShiftXlsx(TestUtil.resource("/samples/timetable.xlsx")))

        // 2. 工课自身导出的 Excel 课表（表头含「周一 9/7」日期，但内容为多行课程+教室）
        val courses =
            listOf(
                Course(
                    id = "c1",
                    semesterId = sem.id,
                    name = "高等数学",
                    teacher = "张老师",
                    room = "教1-101",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = (1..16).toSet(),
                ),
                Course(
                    id = "c2",
                    semesterId = sem.id,
                    name = "数据结构",
                    teacher = "李老师",
                    room = "教2-302",
                    dayOfWeek = 3,
                    startPeriod = 3,
                    endPeriod = 4,
                    weeks = (1..16).toSet(),
                ),
            )
        val exported = XlsxTimetableWriter.write(sem, courses, includeTeacher = true)
        assertFalse(ShiftCsvImporter.looksLikeShiftXlsx(exported))
    }

    private data class TestCell(
        val row: Int,
        val col: Int,
        val value: String,
        val numeric: Boolean = false,
    )

    private data class TestSheet(
        val name: String,
        val cells: List<TestCell>,
        val merges: List<String> = emptyList(),
    )

    private fun buildTestXlsx(sheets: List<TestSheet>): ByteArray {
        val shared = LinkedHashMap<String, Int>()

        fun intern(s: String): Int = shared.getOrPut(s) { shared.size }

        fun esc(s: String): String =
            s
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")

        fun colLetters(col: Int): String {
            var n = col
            val sb = StringBuilder()
            while (n > 0) {
                val rem = (n - 1) % 26
                sb.append(('A'.code + rem).toChar())
                n = (n - 1) / 26
            }
            return sb.reverse().toString()
        }

        val sheetXmls =
            sheets.map { sheet ->
                val byRow = sheet.cells.groupBy { it.row }.toSortedMap()
                val sb = StringBuilder()
                sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                for ((row, rowCells) in byRow) {
                    sb.append("""<row r="$row">""")
                    for (c in rowCells.sortedBy { it.col }) {
                        val ref = "${colLetters(c.col)}${c.row}"
                        if (c.numeric) {
                            sb.append("""<c r="$ref"><v>${esc(c.value)}</v></c>""")
                        } else {
                            sb.append("""<c r="$ref" t="s"><v>${intern(c.value)}</v></c>""")
                        }
                    }
                    sb.append("</row>")
                }
                sb.append("</sheetData>")
                if (sheet.merges.isNotEmpty()) {
                    sb.append("""<mergeCells count="${sheet.merges.size}">""")
                    sheet.merges.forEach { sb.append("""<mergeCell ref="$it"/>""") }
                    sb.append("</mergeCells>")
                }
                sb.append("</worksheet>")
                sb.toString()
            }

        val wbXml =
            buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """)
                append("""xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
                sheets.forEachIndexed { idx, s ->
                    append("""<sheet name="${esc(s.name)}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>""")
                }
                append("</sheets></workbook>")
            }
        val relsXml =
            buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
                sheets.indices.forEach { idx ->
                    append(
                        """<Relationship Id="rId${idx + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${idx + 1}.xml"/>""",
                    )
                }
                append("</Relationships>")
            }
        val sharedXml =
            buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                append("""<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="${shared.size}" uniqueCount="${shared.size}">""")
                shared.keys.forEach { append("""<si><t xml:space="preserve">${esc(it)}</t></si>""") }
                append("</sst>")
            }

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            fun put(
                name: String,
                content: String,
            ) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("xl/workbook.xml", wbXml)
            put("xl/_rels/workbook.xml.rels", relsXml)
            put("xl/sharedStrings.xml", sharedXml)
            sheetXmls.forEachIndexed { idx, xml -> put("xl/worksheets/sheet${idx + 1}.xml", xml) }
        }
        return baos.toByteArray()
    }

    @Test
    fun resolveShiftTitlePriorityAndPreviewConflicts() {
        assertEquals("图书馆助理", ShiftCsvImporter.resolveShiftTitle("图书馆助理", "12月排班.xlsx", "勤工俭学"))
        assertEquals("勤工俭学", ShiftCsvImporter.resolveShiftTitle("", "图书馆12月排班.xlsx", "勤工俭学"))
        assertEquals("勤工俭学", ShiftCsvImporter.resolveShiftTitle("", "", "勤工俭学"))

        val parsed = ShiftCsvImporter.parse(sampleCsv, sem)!!
        val math =
            Course(
                id = "math",
                semesterId = sem.id,
                name = "高等数学",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(13),
                source = Source.IMPORT,
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(math))
        val plan =
            ShiftCsvImporter.planForPerson(
                schedule = parsed,
                person = "贺怡",
                snapshot = snap,
                semester = sem,
                now = 100L,
                courseTitle = "图书馆助理",
                description = "导入排班 · 贺怡",
            )
        val addedCourses =
            plan.changeSet.changes
                .filterIsInstance<Change.Add>()
                .map { it.after as Course }
        assertTrue(addedCourses.isNotEmpty())
        assertTrue(addedCourses.all { it.kind == EventKind.SHIFT && it.name == "图书馆助理" })

        val afterSnap = snap.apply(plan.changeSet, 100L).live()
        val conflicts = TimetableDiff.previewConflicts(snap, afterSnap)
        assertEquals(1, conflicts.size)
        assertEquals(13, conflicts[0].week)
        assertEquals(3, conflicts[0].dayOfWeek)
        assertEquals(3, conflicts[0].startPeriod)
        assertEquals(4, conflicts[0].endPeriod)
        assertEquals("高等数学", conflicts[0].existingName)
    }

    @Test
    fun ignoresExtremeCoordinatesAndMergeRangesWithoutHanging() {
        val sheetXml =
            """<?xml version="1.0" encoding="UTF-8"?>""" +
                """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
                """<sheetData>""" +
                """<row r="1">""" +
                """<c r="XFD1048576" t="inlineStr"><is><t>canary</t></is></c>""" +
                """<c r="A20000000" t="inlineStr"><is><t>canary</t></is></c>""" +
                """<c r="A9999999999" t="inlineStr"><is><t>canary</t></is></c>""" +
                """<c r="AAAAAAAAAAAAAA1" t="inlineStr"><is><t>canary</t></is></c>""" +
                """</row>""" +
                """</sheetData>""" +
                """<mergeCells count="1"><mergeCell ref="A1:XFD1048576"/></mergeCells>""" +
                """</worksheet>"""
        val wbXml =
            """<?xml version="1.0" encoding="UTF-8"?>""" +
                """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
                """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
                """<sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets></workbook>"""
        val relsXml =
            """<?xml version="1.0" encoding="UTF-8"?>""" +
                """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" """ +
                """Target="worksheets/sheet1.xml"/></Relationships>"""
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            fun put(
                name: String,
                content: String,
            ) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("xl/workbook.xml", wbXml)
            put("xl/_rels/workbook.xml.rels", relsXml)
            put("xl/worksheets/sheet1.xml", sheetXml)
        }
        val bytes = baos.toByteArray()

        assertFalse(ShiftCsvImporter.looksLikeShiftXlsx(bytes))
        assertEquals(null, ShiftCsvImporter.parseXlsx(bytes, sem))
    }
}
