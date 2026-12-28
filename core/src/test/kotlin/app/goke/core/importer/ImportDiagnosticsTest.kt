package app.goke.core.importer

import app.goke.core.TestUtil
import app.goke.core.export.SharedCourse
import app.goke.core.export.SharedCourseException
import app.goke.core.export.SharedSemester
import app.goke.core.export.SharedTimetable
import app.goke.core.export.SharedTimetablePayload
import app.goke.core.util.SequentialIds
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImportDiagnosticsTest {
    private val sem = TestUtil.semester

    private fun zipEntries(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, content) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun `XlsxReader emits structured errors and missing sheet warning`() {
        val notZip = XlsxReader.read("not a zip".toByteArray())
        assertFalse(notZip.ok)
        assertEquals(listOf(ImportError.NotXlsx), notZip.errors)

        val badXml =
            zipEntries(
                "xl/workbook.xml" to "<workbook><unclosed",
            )
        val badRes = XlsxReader.read(badXml)
        assertFalse(badRes.ok)
        assertEquals(listOf(ImportError.BadXlsx), badRes.errors)

        val missingSheetZip =
            zipEntries(
                "xl/workbook.xml" to
                    """<?xml version="1.0" encoding="UTF-8"?>""" +
                    """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
                    """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
                    """<sheets><sheet name="第1周" sheetId="1" r:id="rId1"/></sheets></workbook>""",
                "xl/_rels/workbook.xml.rels" to
                    """<?xml version="1.0" encoding="UTF-8"?>""" +
                    """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                    """<Relationship Id="rId1" Target="worksheets/missing.xml"/></Relationships>""",
            )
        val missingRes = XlsxReader.read(missingSheetZip)
        assertTrue(missingRes.ok)
        assertEquals(listOf(ImportWarning.MissingSheet("第1周")), missingRes.warnings)
    }

    @Test
    fun `XlsxTimetableImporter emits MissingSheetHeader NoCourses and WeeksExceedSemester`() {
        val noHeaderSheet = XlsxSheet(name = "封面", cells = mapOf((1 to 1) to "说明"), merges = emptyList())
        val noCoursesRes = XlsxTimetableImporter.fromSheets(listOf(noHeaderSheet), sem, now = 1L, ids = SequentialIds())
        assertFalse(noCoursesRes.ok)
        assertEquals(listOf(ImportError.NoCourses), noCoursesRes.errors)
        assertEquals(listOf(ImportWarning.MissingSheetHeader("封面")), noCoursesRes.warnings)

        val week25Sheet =
            XlsxSheet(
                name = "第25周",
                cells =
                    mapOf(
                        (1 to 2) to "周一",
                        (1 to 3) to "周二",
                        (1 to 4) to "周三",
                        (1 to 5) to "周四",
                        (1 to 6) to "周五",
                        (2 to 1) to "1",
                        (2 to 2) to "算法设计\n教1-101",
                    ),
                merges = emptyList(),
            )
        val exceedRes = XlsxTimetableImporter.fromSheets(listOf(week25Sheet), sem.copy(totalWeeks = 18), now = 1L, ids = SequentialIds())
        assertTrue(exceedRes.ok)
        assertEquals(listOf(ImportWarning.WeeksExceedSemester(25)), exceedRes.warnings)
    }

    @Test
    fun `IcsParser and IcsImporter emit structured diagnostics without raw DTSTART tokens`() {
        val notIcs = IcsParser.parse("hello world")
        assertFalse(notIcs.ok)
        assertEquals(listOf(ImportError.NotIcs), notIcs.errors)

        val badDtStartIcs =
            """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VEVENT
            DTSTART:INVALID_DATE
            SUMMARY:高等数学
            END:VEVENT
            END:VCALENDAR
            """.trimIndent()
        val parsed = IcsParser.parse(badDtStartIcs)
        assertTrue(parsed.ok)
        assertEquals(listOf(ImportWarning.InvalidEventStartTime("高等数学")), parsed.warnings)

        val longTermIcs =
            """
            BEGIN:VCALENDAR
            VERSION:2.0
            PRODID:-//WakeUp//CN
            BEGIN:VEVENT
            DTSTART:20260901T083000
            DTEND:20260901T100500
            RRULE:FREQ=WEEKLY;COUNT=22
            SUMMARY:软件工程
            DESCRIPTION:第 1 - 2 节\n教2-201\n王老师
            END:VEVENT
            END:VCALENDAR
            """.trimIndent()
        val cal = IcsParser.parse(longTermIcs).value!!
        val res = IcsImporter.toCourses(cal, sem.copy(totalWeeks = 18), now = 1L, ids = SequentialIds())
        assertTrue(res.ok)
        assertEquals(listOf(ImportWarning.WeeksExceedSemester(22)), res.warnings)
    }

    @Test
    fun `WakeUpImporter emits structured errors and skipped warnings`() {
        assertEquals(listOf(ImportError.WakeUpInvalidFormat), WakeUpImporter.import("{}\n[]", sem, 1L).errors)
        assertEquals(listOf(ImportError.WakeUpInvalidPeriods), WakeUpImporter.import("{}\nbad\n{}\n[]\n[]", sem, 1L).errors)
        assertEquals(listOf(ImportError.WakeUpInvalidSettings), WakeUpImporter.import("{}\n[]\nbad\n[]\n[]", sem, 1L).errors)
        assertEquals(listOf(ImportError.WakeUpInvalidCourses), WakeUpImporter.import("{}\n[]\n{}\nbad\n[]", sem, 1L).errors)
        assertEquals(listOf(ImportError.WakeUpInvalidSlots), WakeUpImporter.import("{}\n[]\n{}\n[]\nbad", sem, 1L).errors)

        val mixed =
            """
            {"id":1}
            []
            {"startDate":"2026-9-7","maxWeek":20,"nodes":12,"tableName":"T"}
            [{"id":0,"courseName":"","note":""},{"id":1,"courseName":"周日错课","note":""},{"id":2,"courseName":"节次错课","note":""},{"id":3,"courseName":"周次空课","note":""},{"id":4,"courseName":"正常课程","note":""}]
            [{"id":0,"day":1,"startNode":1,"step":2,"startWeek":1,"endWeek":8,"type":0},{"id":1,"day":9,"startNode":1,"step":2,"startWeek":1,"endWeek":8,"type":0},{"id":2,"day":1,"startNode":0,"step":2,"startWeek":1,"endWeek":8,"type":0},{"id":3,"day":1,"startNode":1,"step":2,"startWeek":0,"endWeek":0,"type":0},{"id":4,"day":1,"startNode":1,"step":2,"startWeek":1,"endWeek":8,"type":0}]
            """.trimIndent()
        val res = WakeUpImporter.import(mixed, sem, 1L, ids = SequentialIds())
        assertTrue(res.ok)
        assertEquals(
            listOf(
                ImportWarning.SkippedUnnamedCourse,
                ImportWarning.SkippedInvalidWeekday("周日错课"),
                ImportWarning.SkippedInvalidPeriod("节次错课"),
                ImportWarning.SkippedEmptyWeeks("周次空课"),
            ),
            res.warnings,
        )
    }

    @Test
    fun `CourseCsvImporter and EasHtmlTimetableImporter emit structured diagnostics`() {
        assertEquals(listOf(ImportError.EmptyCsv), CourseCsvImporter.import("   ", sem, 1L).errors)
        assertEquals(listOf(ImportError.MissingCourseCsvHeader), CourseCsvImporter.import("a,b,c,d\n1,2,3,4", sem, 1L).errors)

        val csv =
            """
            课程名称,星期,开始节数,结束节数,老师,地点,周数
            ,1,1,2,无名,教1-101,1-8
            概率论,星期八,3,4,周老师,教2-202,1-16
            英语,4,5,3,刘老师,教1-303,1-16
            毛概,5,7,8,孙老师,教4-404,无效周数
            """.trimIndent()
        val csvRes = CourseCsvImporter.import(csv, sem, 1L)
        assertFalse(csvRes.ok)
        assertEquals(listOf(ImportError.NoCourses), csvRes.errors)
        assertEquals(
            listOf(
                ImportWarning.CsvMissingCourseName(2),
                ImportWarning.CsvInvalidWeekday(3, "概率论", "星期八"),
                ImportWarning.CsvInvalidPeriod(4, "英语"),
                ImportWarning.CsvInvalidWeeks(5, "毛概", "无效周数"),
            ),
            csvRes.warnings,
        )

        assertEquals(listOf(ImportError.EmptyHtml), EasHtmlTimetableImporter.import(ByteArray(0), sem, 1L).errors)
        assertEquals(listOf(ImportError.EmptyHtml), EasHtmlTimetableImporter.importHtml("   ", sem, 1L).errors)

        val listHtml =
            """
            <html><body><table>
              <tr><th>课程名称</th><th>星期</th><th>节次</th><th>周次</th></tr>
              <tr><td>离散数学</td><td>未知</td><td>1-2节</td><td>1-16周</td></tr>
              <tr><td>操作系统</td><td>周一</td><td>无效</td><td>1-16周</td></tr>
              <tr><td>编译原理</td><td>周二</td><td>3-4节</td><td>无周次</td></tr>
            </table></body></html>
            """.trimIndent()
        val htmlRes = EasHtmlTimetableImporter.importHtml(listHtml, sem, 1L)
        assertFalse(htmlRes.ok)
        assertEquals(listOf(ImportError.NoCourses), htmlRes.errors)
        assertEquals(
            listOf(
                ImportWarning.UnparsedWeekday("离散数学"),
                ImportWarning.UnparsedPeriod("操作系统"),
                ImportWarning.UnparsedWeeks("编译原理"),
            ),
            htmlRes.warnings,
        )
    }

    @Test
    fun `SharedTimetable emits structured warnings without debug tokens`() {
        val payload =
            SharedTimetablePayload(
                schema = SharedTimetablePayload.SCHEMA_V1,
                name = "测试分享",
                updatedAt = 1L,
                semester = SharedSemester("2026秋", "2026-09-07", 20, emptyList()),
                courses =
                    listOf(
                        SharedCourse("", "", "", 1, 1, 2, listOf(1), 0, "NORMAL", ""),
                        SharedCourse("错节次", "", "", 9, 1, 2, listOf(1), 0, "NORMAL", ""),
                        SharedCourse("空周次", "", "", 1, 1, 2, emptyList(), 0, "NORMAL", ""),
                        SharedCourse("正常课", "", "", 1, 1, 2, listOf(1), 0, "NORMAL", ""),
                    ),
                exceptions =
                    listOf(
                        SharedCourseException(courseIndex = 99, week = 1, type = "CANCEL"),
                        SharedCourseException(courseIndex = 3, week = 0, type = "CANCEL"),
                        SharedCourseException(courseIndex = 3, week = 1, type = "BOGUS"),
                    ),
            )
        val res = SharedTimetable.toImport(payload, sem, now = 1L, ids = SequentialIds())
        assertTrue(res.ok)
        assertEquals(
            listOf(
                ImportWarning.SkippedUnnamedCourse,
                ImportWarning.SkippedInvalidSchedule("错节次"),
                ImportWarning.SkippedEmptyWeeks("空周次"),
                ImportWarning.SkippedUnlinkedException,
                ImportWarning.SkippedInvalidExceptionWeek,
                ImportWarning.SkippedUnknownExceptionType,
            ),
            res.warnings,
        )
    }
}
