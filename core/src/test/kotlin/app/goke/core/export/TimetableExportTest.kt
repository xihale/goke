package app.goke.core.export

import app.goke.core.importer.CellRange
import app.goke.core.importer.IcsParser
import app.goke.core.importer.IcsWriter
import app.goke.core.importer.ImportError
import app.goke.core.importer.ImportTargetMode
import app.goke.core.importer.XlsxReader
import app.goke.core.importer.XlsxTimetableImporter
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.util.SequentialIds
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimetableExportTest {
    private val fallSem =
        Semester(
            id = "sem-fall",
            name = "2026-2027学年第一学期",
            week1Monday = LocalDate.of(2026, 9, 7),
            totalWeeks = 18,
            periods = GdutPeriods.default,
        )

    private val springSem =
        Semester(
            id = "sem-spring",
            name = "2026-2027学年第二学期",
            week1Monday = LocalDate.of(2027, 3, 1),
            totalWeeks = 18,
            periods = GdutPeriods.default,
        )

    private fun readZipEntries(bytes: ByteArray): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    out[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                }
                entry = zip.nextEntry
            }
        }
        return out
    }

    @Test
    fun `xlsx round-trip preserves courses, rooms, weeks, periods, and exceptions`() {
        val courses =
            listOf(
                Course(
                    id = "c1",
                    semesterId = fallSem.id,
                    name = "高等数学",
                    teacher = "张老师",
                    room = "教1-101",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(1, 2, 3),
                    colorIndex = 0,
                ),
                Course(
                    id = "c2",
                    semesterId = fallSem.id,
                    name = "大学物理",
                    teacher = "李老师",
                    room = "教2-202",
                    dayOfWeek = 3,
                    startPeriod = 5,
                    endPeriod = 7,
                    weeks = setOf(1, 2),
                    colorIndex = 2,
                ),
            )
        val exceptions =
            listOf(
                // 第 2 周高等数学取消
                CourseException(
                    id = "ex1",
                    courseId = "c1",
                    week = 2,
                    type = ExceptionType.CANCEL,
                ),
                // 第 2 周大学物理调到第 4 周周四 3-4 节
                CourseException(
                    id = "ex2",
                    courseId = "c2",
                    week = 2,
                    type = ExceptionType.RESCHEDULE,
                    newWeek = 4,
                    newDayOfWeek = 4,
                    newStartPeriod = 3,
                    newEndPeriod = 4,
                    newRoom = "实验楼301",
                ),
            )

        val bytes = XlsxTimetableWriter.write(fallSem, courses, exceptions, includeTeacher = true)
        val sheets = XlsxReader.read(bytes)
        assertTrue(sheets.ok, sheets.errors.toString())
        assertEquals(fallSem.totalWeeks, sheets.value!!.size)
        assertEquals("第1周", sheets.value[0].name)
        assertEquals("周一 9/7", sheets.value[0].text(1, 2))

        val imported = XlsxTimetableImporter.import(bytes, fallSem, now = 100L, ids = SequentialIds())
        assertTrue(imported.ok, imported.errors.toString())
        val list = imported.value!!.courses

        val math = list.single { it.name == "高等数学" }
        assertEquals("教1-101", math.room)
        assertEquals("张老师", math.teacher)
        assertEquals(1, math.dayOfWeek)
        assertEquals(1, math.startPeriod)
        assertEquals(2, math.endPeriod)
        assertEquals(setOf(1, 3), math.weeks)

        val physOrig = list.single { it.name == "大学物理" && it.dayOfWeek == 3 }
        assertEquals(setOf(1), physOrig.weeks)
        assertEquals(5, physOrig.startPeriod)
        assertEquals(7, physOrig.endPeriod)
        assertEquals("教2-202", physOrig.room)

        val physMoved = list.single { it.name == "大学物理" && it.dayOfWeek == 4 }
        assertEquals(setOf(4), physMoved.weeks)
        assertEquals(3, physMoved.startPeriod)
        assertEquals(4, physMoved.endPeriod)
        assertEquals("实验楼301", physMoved.room)
    }

    @Test
    fun `xlsx styles include all 8 LightCourse RGBs and collisions emit no overlapping mergeCell`() {
        val courses =
            listOf(
                Course(
                    id = "c1",
                    semesterId = fallSem.id,
                    name = "数据结构",
                    teacher = "王老师",
                    room = "A101",
                    dayOfWeek = 2,
                    startPeriod = 1,
                    endPeriod = 3,
                    weeks = setOf(1),
                    colorIndex = 1,
                ),
                Course(
                    id = "c2",
                    semesterId = fallSem.id,
                    name = "英语口语",
                    teacher = "赵老师",
                    room = "B202",
                    dayOfWeek = 2,
                    startPeriod = 2,
                    endPeriod = 2,
                    weeks = setOf(1),
                    colorIndex = 4,
                ),
            )

        val bytes = XlsxTimetableWriter.write(fallSem, courses, includeTeacher = false)
        val entries = readZipEntries(bytes)

        val stylesXml = entries["xl/styles.xml"]
        assertNotNull(stylesXml)
        val expectedRgbs =
            listOf(
                "FFD9E8EF",
                "FF3B6173",
                "FFBFDCD5",
                "FF2C5B53",
                "FFDAD8EE",
                "FF4F4D7C",
                "FFF3EBCF",
                "FF75662F",
                "FFF7DFD2",
                "FF85503A",
                "FFDFE8DA",
                "FF4B5F49",
                "FFF4D9E0",
                "FF83465A",
                "FFD2D8EA",
                "FF454F7A",
                "FFFCE9E7",
                "FF7A2A22",
            )
        for (rgb in expectedRgbs) {
            assertTrue(stylesXml.contains(rgb), "Missing RGB $rgb in xl/styles.xml")
        }

        val sheet1Xml = entries["xl/worksheets/sheet1.xml"]!!
        val mergeRefs =
            Regex("""<mergeCell ref="([^"]+)"""")
                .findAll(sheet1Xml)
                .map { it.groupValues[1] }
                .toList()
        // 周二(列 C) 第1节(row2)单课, 第2节(row3)冲突(不合并), 第3节(row4)单课 -> 没有任何跨冲突格的重叠合并
        assertTrue(mergeRefs.isEmpty(), "Expected no overlapping merges, got $mergeRefs")

        val parsed = XlsxReader.read(bytes).value!![0]
        val conflictText = parsed.text(3, 3) // row 3 (period 2), col 3 (Tue)
        assertTrue(conflictText.contains("数据结构"))
        assertTrue(conflictText.contains("───"))
        assertTrue(conflictText.contains("英语口语"))
        assertFalse(conflictText.contains("王老师"))
    }

    @Test
    fun `IcsWriter writeTimetable emits timetable headers, excludes events and tasks, and adds rescheduled description`() {
        val course =
            Course(
                id = "c1",
                semesterId = fallSem.id,
                name = "操作系统",
                teacher = "陈老师",
                room = "教3-301",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
            )
        val ex =
            CourseException(
                id = "ex1",
                courseId = "c1",
                week = 2,
                type = ExceptionType.RESCHEDULE,
                newWeek = 2,
                newDayOfWeek = 3,
                newStartPeriod = 5,
                newEndPeriod = 6,
                newRoom = "教4-102",
            )
        val ev =
            Event(
                id = "ev1",
                title = "不要导出的日程",
                start = LocalDateTime.of(2026, 9, 8, 10, 0),
                end = LocalDateTime.of(2026, 9, 8, 11, 0),
            )
        val task = Task(id = "t1", title = "不要导出的待办")
        val snap =
            Snapshot(
                semesters = listOf(fallSem),
                courses = listOf(course),
                exceptions = listOf(ex),
                events = listOf(ev),
                tasks = listOf(task),
            )

        val ics =
            IcsWriter.writeTimetable(
                semester = fallSem,
                courses = snap.courses,
                exceptions = snap.exceptions,
                zone = ZoneId.of("Asia/Shanghai"),
                nowMillis = 0L,
            )

        assertTrue(ics.contains("X-WR-CALNAME:${fallSem.name}"))
        assertTrue(ics.contains("X-GOKE-SEMESTER:${fallSem.name}"))
        assertTrue(ics.contains("X-GOKE-WEEK1-MONDAY:2026-09-07"))
        assertTrue(ics.contains("X-GOKE-TOTAL-WEEKS:18"))
        assertFalse(ics.contains("BEGIN:VTODO"))
        assertFalse(ics.contains("不要导出的日程"))
        assertFalse(ics.contains("不要导出的待办"))

        val parsed = IcsParser.parse(ics)
        assertTrue(parsed.ok, parsed.errors.toString())
        val resched = parsed.value!!.events.single { it.uid == "ex1@goke" }
        assertTrue(resched.description.startsWith("第5 - 6节"))
        assertTrue(resched.description.contains("教4-102"))
    }

    @Test
    fun `SharedTimetable JSON round-trip filters deleted records and excludes sensitive fields`() {
        val liveCourse =
            Course(
                id = "c-live",
                semesterId = fallSem.id,
                name = "编译原理",
                teacher = "周老师",
                room = "教5-201",
                dayOfWeek = 5,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 3, 5),
                colorIndex = 3,
                kind = EventKind.EXAM,
                note = "带计算器",
                userId = "secret-user-id",
            )
        val deletedCourse =
            Course(
                id = "c-del",
                semesterId = fallSem.id,
                name = "已删除课程",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                deletedAt = 999L,
            )
        val liveEx =
            CourseException(
                id = "ex-live",
                courseId = "c-live",
                week = 3,
                type = ExceptionType.CANCEL,
                userId = "secret-user-id",
            )
        val deletedEx =
            CourseException(
                id = "ex-del",
                courseId = "c-live",
                week = 5,
                type = ExceptionType.CANCEL,
                deletedAt = 888L,
            )
        val snap =
            Snapshot(
                semesters = listOf(fallSem.copy(userId = "secret-user-id")),
                courses = listOf(liveCourse, deletedCourse),
                exceptions = listOf(liveEx, deletedEx),
            )

        val payload =
            SharedTimetable.fromSnapshot(
                snap = snap,
                displayName = "小明的秋学期课表",
                updatedAt = 123456789L,
                expiresAt = 987654321L,
                code = "ABCD12",
            )
        val json = payload.toJson()
        assertFalse(json.contains("studentId"))
        assertFalse(json.contains("userId"))
        assertFalse(json.contains("manageToken"))
        assertFalse(json.contains("secret-user-id"))
        assertFalse(json.contains("已删除课程"))

        val decoded = SharedTimetable.fromJson(json)
        assertEquals("goke.timetable.v1", decoded.schema)
        assertEquals("ABCD12", decoded.code)
        assertEquals("小明的秋学期课表", decoded.name)
        assertEquals("2026-09-07", decoded.semester.week1Monday)
        assertEquals(1, decoded.courses.size)
        assertEquals("编译原理", decoded.courses[0].name)
        assertEquals(listOf(1, 3, 5), decoded.courses[0].weeks)
        assertEquals(1, decoded.exceptions.size)
        assertEquals(0, decoded.exceptions[0].courseIndex)
        assertEquals("CANCEL", decoded.exceptions[0].type)
    }

    @Test
    fun `SharedTimetable toImport and planImport round-trip courses and exceptions`() {
        val srcCourse =
            Course(
                id = "c-src",
                semesterId = fallSem.id,
                name = "操作系统",
                teacher = "陈老师",
                room = "教1-202",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 2, 3, 4),
                colorIndex = 5,
                note = "实验课",
                source = Source.MANUAL,
            )
        val srcEx =
            CourseException(
                id = "ex-src",
                courseId = "c-src",
                week = 2,
                type = ExceptionType.RESCHEDULE,
                newWeek = 5,
                newDayOfWeek = 4,
                newStartPeriod = 5,
                newEndPeriod = 6,
                newRoom = "教3-101",
            )
        val srcSnap = Snapshot(semesters = listOf(fallSem), courses = listOf(srcCourse), exceptions = listOf(srcEx))
        val payload = SharedTimetable.fromSnapshot(srcSnap, displayName = "同学课表", code = "12345678")

        val targetSem = fallSem.copy(id = "sem-target", week1Monday = LocalDate.of(2026, 8, 31), totalWeeks = 16)
        val importedRes = SharedTimetable.toImport(payload, targetSem, now = 9000L)
        assertTrue(importedRes.ok, "errors=${importedRes.errors}")
        val imported = importedRes.value!!
        assertEquals(1, imported.courses.size)
        assertEquals(Source.IMPORT, imported.courses[0].source)
        assertEquals(targetSem.id, imported.courses[0].semesterId)
        assertEquals(1, imported.exceptions.size)
        assertEquals(imported.courses[0].id, imported.exceptions[0].courseId)
        assertEquals(ExceptionType.RESCHEDULE, imported.exceptions[0].type)
        assertEquals(5, imported.exceptions[0].newWeek)
        assertEquals(LocalDate.of(2026, 9, 7), imported.suggestedWeek1Monday)
        assertEquals(18, imported.suggestedTotalWeeks)

        val targetSnap = Snapshot(semesters = listOf(targetSem))
        val cs =
            SharedTimetable.planImport(
                snapshot = targetSnap,
                semester = targetSem,
                imported = imported,
                now = 9000L,
                description = "导入分享课表",
                applySemesterMetadata = true,
            )
        assertEquals(Source.IMPORT, cs.source)
        assertEquals(1, cs.modifyCount) // Semester metadata updated
        assertEquals(2, cs.addCount) // 1 course + 1 exception

        val badSchema = SharedTimetable.toImport(payload.copy(schema = "goke.timetable.v99"), targetSem, now = 9000L)
        assertFalse(badSchema.ok)
    }

    @Test
    fun `ShareExpiry computes fall, spring, 210d cap, and expired semester clamping`() {
        // 秋季学期: 2026-09-07 + 18w = 2027-01-11, +6w = 2027-02-22
        assertEquals(LocalDate.of(2027, 1, 11), ShareExpiry.semesterEnd(fallSem))
        assertEquals(LocalDate.of(2027, 2, 22), ShareExpiry.nextSemesterStart(fallSem))
        // 若 today = 2026-09-01, nextSemesterStart (174d) < today + 210d -> 选 2027-02-22
        assertEquals(
            LocalDate.of(2027, 2, 22),
            ShareExpiry.maxDate(fallSem, today = LocalDate.of(2026, 9, 1)),
        )
        // 若 today = 2026-07-01, today + 210d = 2027-01-27 < 2027-02-22 -> 被 210d 截断
        assertEquals(
            LocalDate.of(2027, 1, 27),
            ShareExpiry.maxDate(fallSem, today = LocalDate.of(2026, 7, 1)),
        )

        // 春季学期: 2027-03-01 + 18w = 2027-07-05, +8w = 2027-08-30
        assertEquals(LocalDate.of(2027, 7, 5), ShareExpiry.semesterEnd(springSem))
        assertEquals(LocalDate.of(2027, 8, 30), ShareExpiry.nextSemesterStart(springSem))
        assertEquals(
            LocalDate.of(2027, 8, 30),
            ShareExpiry.maxDate(springSem, today = LocalDate.of(2027, 3, 1)),
        )

        // 学期已结束很久: nextSemesterStart <= today -> 至少 clamped 到 today + 1d
        val todayAfter = LocalDate.of(2027, 6, 1)
        assertEquals(
            todayAfter.plusDays(1),
            ShareExpiry.maxDate(fallSem, today = todayAfter),
        )
        val presetsAfter = ShareExpiry.presets(fallSem, today = todayAfter)
        assertEquals(1, presetsAfter.size)
        assertEquals(todayAfter.plusDays(1), presetsAfter[0].date)

        // 正常学期内 presets 返回去重且递增的预设
        val presets = ShareExpiry.presets(fallSem, today = LocalDate.of(2026, 9, 1))
        assertEquals(listOf("1d", "7d", "30d", "semesterEnd", "nextSemesterStart"), presets.map { it.key })
        assertTrue(presets.all { it.date >= LocalDate.of(2026, 9, 2) && it.date <= LocalDate.of(2027, 2, 22) })
    }

    private fun writeCompressedZip(entries: List<Pair<String, Int>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.setLevel(Deflater.BEST_COMPRESSION)
            val chunk = ByteArray(64 * 1024) { ' '.code.toByte() }
            for ((name, size) in entries) {
                zos.putNextEntry(ZipEntry(name))
                var remaining = size
                while (remaining > 0) {
                    val toWrite = minOf(remaining, chunk.size)
                    zos.write(chunk, 0, toWrite)
                    remaining -= toWrite
                }
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun `XlsxReader rejects oversized single entry without exhausting memory`() {
        val zipBytes = writeCompressedZip(listOf("xl/workbook.xml" to (XlsxReader.MAX_ENTRY_BYTES + 1)))
        val result = XlsxReader.read(zipBytes)
        assertFalse(result.ok)
        assertNull(result.value)
        assertEquals(listOf(ImportError.XlsxTooLarge), result.errors)
    }

    @Test
    fun `XlsxReader rejects archive exceeding cumulative decompressed byte limit`() {
        val perEntry = 12 * 1024 * 1024 // each under 16 MiB, 3 * 12 MiB = 36 MiB > 32 MiB
        val zipBytes =
            writeCompressedZip(
                listOf(
                    "xl/workbook.xml" to perEntry,
                    "xl/worksheets/sheet1.xml" to perEntry,
                    "xl/worksheets/sheet2.xml" to perEntry,
                ),
            )
        val result = XlsxReader.read(zipBytes)
        assertFalse(result.ok)
        assertNull(result.value)
        assertEquals(listOf(ImportError.XlsxTooLarge), result.errors)
    }

    @Test
    fun `XlsxReader rejects archive exceeding maximum entry count including non-XML entries`() {
        val entries = (1..XlsxReader.MAX_ENTRIES + 1).map { i -> "media/file$i.bin" to 1 }
        val zipBytes = writeCompressedZip(entries)
        val result = XlsxReader.read(zipBytes)
        assertFalse(result.ok)
        assertNull(result.value)
        assertEquals(listOf(ImportError.XlsxTooLarge), result.errors)
    }

    @Test
    fun `XlsxReader rejects oversized skipped non-XML and directory entries`() {
        val oversizedBytes = XlsxReader.MAX_TOTAL_BYTES + 2 * 1024 * 1024
        for (entryName in listOf("ignored.bin", "dir/")) {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zos ->
                zos.setLevel(Deflater.BEST_COMPRESSION)
                zos.putNextEntry(ZipEntry(entryName))
                val chunk = ByteArray(64 * 1024)
                var remaining = oversizedBytes
                while (remaining > 0) {
                    val toWrite = minOf(remaining, chunk.size)
                    zos.write(chunk, 0, toWrite)
                    remaining -= toWrite
                }
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/workbook.xml"))
                zos.write("<workbook/>".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            val result = XlsxReader.read(out.toByteArray())
            assertFalse(result.ok, "Expected failure for oversized $entryName")
            assertNull(result.value)
            assertEquals(listOf(ImportError.XlsxTooLarge), result.errors, "Entry: $entryName")
        }
    }

    @Test
    fun `XlsxReader reads valid archive containing small media and directory entries`() {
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
        val sheetXml =
            """<?xml version="1.0" encoding="UTF-8"?>""" +
                """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
                """<sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Hello</t></is></c></row></sheetData>""" +
                """</worksheet>"""
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("xl/media/"))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("xl/media/logo.png"))
            zos.write(ByteArray(1024) { 1 })
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("xl/workbook.xml"))
            zos.write(wbXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("xl/_rels/workbook.xml.rels"))
            zos.write(relsXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zos.write(sheetXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val result = XlsxReader.read(out.toByteArray())
        assertTrue(result.ok, result.errors.toString())
        assertEquals("Hello", result.value!!.single().text(1, 1))
    }

    private fun buildMinimalXlsx(sheetXml: String): ByteArray {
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
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            fun put(
                name: String,
                xml: String,
            ) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            put("xl/workbook.xml", wbXml)
            put("xl/_rels/workbook.xml.rels", relsXml)
            put("xl/worksheets/sheet1.xml", sheetXml)
        }
        return out.toByteArray()
    }

    @Test
    fun `XlsxReader parseRef enforces coordinate bounds and guards against overflow`() {
        assertEquals(12 to 2, XlsxReader.parseRef("B12"))
        assertEquals(3 to 27, XlsxReader.parseRef("AA3"))
        assertEquals(XlsxReader.MAX_ROW to XlsxReader.MAX_COL, XlsxReader.parseRef("IV2000"))

        assertNull(XlsxReader.parseRef("XFD1048576"))
        assertNull(XlsxReader.parseRef("A20000000"))
        assertNull(XlsxReader.parseRef("A9999999999"))
        assertNull(XlsxReader.parseRef("AAAAAAAAAAAAAA1"))
        assertNull(XlsxReader.parseRef("A0"))
        assertNull(XlsxReader.parseRef("IW1"))
        assertNull(XlsxReader.parseRef("A2001"))
    }

    @Test
    fun `XlsxReader drops out-of-bounds cells and extreme or inverted merge ranges`() {
        val sheetXml =
            """<?xml version="1.0" encoding="UTF-8"?>""" +
                """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
                """<sheetData>""" +
                """<row r="1">""" +
                """<c r="B1" t="inlineStr"><is><t>周一</t></is></c>""" +
                """<c r="C1" t="inlineStr"><is><t>周二</t></is></c>""" +
                """<c r="D1" t="inlineStr"><is><t>周三</t></is></c>""" +
                """<c r="E1" t="inlineStr"><is><t>周四</t></is></c>""" +
                """<c r="F1" t="inlineStr"><is><t>周五</t></is></c>""" +
                """</row>""" +
                """<row r="2">""" +
                """<c r="A20000000" t="inlineStr"><is><t>canary</t></is></c>""" +
                """<c r="XFD1048576" t="inlineStr"><is><t>canary</t></is></c>""" +
                """<c r="A9999999999" t="inlineStr"><is><t>canary</t></is></c>""" +
                """<c r="AAAAAAAAAAAAAA1" t="inlineStr"><is><t>canary</t></is></c>""" +
                """</row>""" +
                """</sheetData>""" +
                """<mergeCells count="3">""" +
                """<mergeCell ref="A1:XFD1048576"/>""" +
                """<mergeCell ref="B3:A2"/>""" +
                """<mergeCell ref="B2:B3"/>""" +
                """</mergeCells>""" +
                """</worksheet>"""
        val bytes = buildMinimalXlsx(sheetXml)

        val read = XlsxReader.read(bytes)
        assertTrue(read.ok)
        val sheet = read.value!!.single()
        assertEquals(5, sheet.cells.size)
        assertEquals(1, sheet.merges.size)
        assertEquals(CellRange(2, 2, 3, 2), sheet.merges.single())

        val imported = XlsxTimetableImporter.import(bytes, fallSem, 0L, SequentialIds())
        assertNull(imported.value)
        assertEquals(listOf(ImportError.NoCourses), imported.errors)
    }

    @Test
    fun `exporters serialize explicit non-primary semester and exclude deleted courses and exceptions`() {
        val primarySem = fallSem.copy(id = "sem-primary", name = "2026秋主课表", isCurrent = true, isReference = false)
        val refSem =
            springSem.copy(
                id = "sem-ref",
                name = "同学参考课表",
                isCurrent = false,
                isReference = true,
                totalWeeks = 10,
            )
        val primaryCourse =
            Course(
                id = "c-primary",
                semesterId = primarySem.id,
                name = "主学期微积分",
                teacher = "主老师",
                room = "主楼101",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                colorIndex = 0,
            )
        val refCourse =
            Course(
                id = "c-ref",
                semesterId = refSem.id,
                name = "参考课表操作系统",
                teacher = "参考老师",
                room = "实验楼404",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 2),
                colorIndex = 2,
            )
        val deletedRefCourse =
            Course(
                id = "c-ref-del",
                semesterId = refSem.id,
                name = "已删除参考课",
                teacher = "删老师",
                room = "删楼999",
                dayOfWeek = 3,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                colorIndex = 1,
                deletedAt = 999L,
            )
        val activeRefEx =
            CourseException(
                id = "ex-ref-active",
                courseId = refCourse.id,
                week = 2,
                type = ExceptionType.RESCHEDULE,
                newRoom = "新机房505",
            )
        val deletedRefEx =
            CourseException(
                id = "ex-ref-del",
                courseId = refCourse.id,
                week = 1,
                type = ExceptionType.CANCEL,
                deletedAt = 999L,
            )
        val snap =
            Snapshot(
                semesters = listOf(primarySem, refSem),
                courses = listOf(primaryCourse, refCourse, deletedRefCourse),
                exceptions = listOf(activeRefEx, deletedRefEx),
            )

        // 1. SharedTimetable.fromSnapshot with explicit semesterId
        val refPayload = SharedTimetable.fromSnapshot(snap, displayName = "参考分享", semesterId = refSem.id)
        assertEquals(SharedTimetablePayload.SCHEMA_V1, refPayload.schema)
        assertEquals("同学参考课表", refPayload.semester.name)
        assertEquals(10, refPayload.semester.totalWeeks)
        assertEquals(listOf("参考课表操作系统"), refPayload.courses.map { it.name })
        assertEquals(1, refPayload.exceptions.size)
        assertEquals("新机房505", refPayload.exceptions.single().newRoom)

        // Omitting semesterId falls back to currentSemester
        val defaultPayload = SharedTimetable.fromSnapshot(snap, displayName = "默认分享")
        assertEquals("2026秋主课表", defaultPayload.semester.name)
        assertEquals(listOf("主学期微积分"), defaultPayload.courses.map { it.name })

        // 2. XlsxTimetableWriter.write with explicit semesterId
        val refXlsx = XlsxTimetableWriter.write(snap, includeTeacher = true, semesterId = refSem.id)
        val refEntries = readZipEntries(refXlsx)
        val refStrings = refEntries["xl/sharedStrings.xml"].orEmpty()
        assertTrue(refStrings.contains("参考课表操作系统"))
        assertTrue(refStrings.contains("新机房505"))
        assertFalse(refStrings.contains("主学期微积分"))
        assertFalse(refStrings.contains("已删除参考课"))

        // 3. Explicit unknown semesterId fails instead of silently exporting currentSemester
        val unknownErr =
            runCatching { SharedTimetable.fromSnapshot(snap, displayName = "x", semesterId = "missing-id") }.exceptionOrNull()
        assertNotNull(unknownErr)
        assertEquals("semester_not_found", unknownErr.message)
    }

    @Test
    fun `SharedTimetable imports iOS-formatted v1 JSON across destination modes and rejects unsupported schema`() {
        val iosJson =
            """
            {
              "courses": [
                {
                  "colorIndex": 2,
                  "dayOfWeek": 3,
                  "endPeriod": 4,
                  "kind": "NORMAL",
                  "name": "计算机网络",
                  "note": "带实验报告",
                  "room": "教3-402",
                  "startPeriod": 3,
                  "teacher": "王老师",
                  "weeks": [1, 2, 3, 4]
                }
              ],
              "exceptions": [
                {
                  "courseIndex": 0,
                  "newDayOfWeek": 5,
                  "newEndPeriod": 2,
                  "newRoom": "实验楼201",
                  "newStartPeriod": 1,
                  "newWeek": 4,
                  "type": "RESCHEDULE",
                  "week": 3
                }
              ],
              "name": "iOS分享课表",
              "schema": "goke.timetable.v1",
              "semester": {
                "name": "2026-2027学年第一学期",
                "periods": [
                  {"end": "09:15", "index": 1, "start": "08:30"},
                  {"end": "10:05", "index": 2, "start": "09:20"}
                ],
                "totalWeeks": 18,
                "week1Monday": "2026-09-07"
              },
              "updatedAt": 1700000000000
            }
            """.trimIndent()

        val payload = SharedTimetable.fromJson(iosJson)
        val res = SharedTimetable.toImport(payload, fallSem, now = 1000L, ids = SequentialIds())
        assertTrue(res.ok, res.errors.toString())
        val imported = res.value!!
        assertEquals(1, imported.courses.size)
        assertEquals(1, imported.exceptions.size)
        assertEquals("计算机网络", imported.courses.single().name)
        assertEquals(imported.courses.single().id, imported.exceptions.single().courseId)
        assertEquals(ExceptionType.RESCHEDULE, imported.exceptions.single().type)
        assertEquals("实验楼201", imported.exceptions.single().newRoom)
        assertEquals(LocalDate.of(2026, 9, 7), imported.suggestedWeek1Monday)
        assertEquals(18, imported.suggestedTotalWeeks)
        assertEquals(2, imported.suggestedPeriods.size)

        // New reference destination creates a reference semester without mutating primary
        val existingSnap = Snapshot(semesters = listOf(fallSem))
        val refCs =
            SharedTimetable.planImportForDestination(
                snapshot = existingSnap,
                mode = ImportTargetMode.NEW_REFERENCE,
                existingSemester = fallSem,
                baseFallbackSemester = fallSem,
                imported = imported,
                now = 2000L,
                description = "导入课表",
                newSemesterId = "sem-ref-new",
                referenceName = "iOS分享课表",
                autoPrimaryName = "默认学期",
                fallbackWeek1Monday = LocalDate.of(2026, 9, 7),
                ids = SequentialIds(),
            )
        assertEquals(Source.IMPORT, refCs.source)
        assertEquals(3, refCs.addCount) // 1 reference semester + 1 course + 1 exception
        assertEquals(0, refCs.modifyCount)

        // Auto-primary destination when no semester exists
        val autoPrimaryCs =
            SharedTimetable.planImportForDestination(
                snapshot = Snapshot(),
                mode = ImportTargetMode.AUTO_PRIMARY,
                existingSemester = null,
                baseFallbackSemester = null,
                imported = imported,
                now = 2000L,
                description = "导入课表",
                newSemesterId = "sem-auto-primary",
                referenceName = "iOS分享课表",
                autoPrimaryName = imported.semesterName,
                fallbackWeek1Monday = LocalDate.of(2026, 9, 7),
                ids = SequentialIds(),
            )
        assertEquals(3, autoPrimaryCs.addCount)

        // Unsupported schema version fails cleanly
        val v2Payload = payload.copy(schema = "goke.timetable.v2")
        val v2Res = SharedTimetable.toImport(v2Payload, fallSem, now = 1000L, ids = SequentialIds())
        assertFalse(v2Res.ok)
        assertEquals(listOf(ImportError.UnsupportedSchema), v2Res.errors)

        // Empty course list yields empty courses list cleanly
        val emptyPayload = payload.copy(courses = emptyList(), exceptions = emptyList())
        val emptyRes = SharedTimetable.toImport(emptyPayload, fallSem, now = 1000L, ids = SequentialIds())
        assertTrue(emptyRes.ok)
        assertTrue(emptyRes.value!!.courses.isEmpty())
    }
}
