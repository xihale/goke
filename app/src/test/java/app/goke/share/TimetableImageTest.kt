package app.goke.share

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.export.SharedTimetable
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import app.goke.data.CourseColorMode
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.theme.mintColors
import app.goke.ui.theme.resolveColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi", application = SmokeTestApp::class)
class TimetableImageTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private val primarySem =
        Semester(
            id = "sem-primary",
            name = "2026秋主课表",
            week1Monday = LocalDate.of(2026, 9, 7),
            totalWeeks = 18,
            periods = GdutPeriods.default,
            isCurrent = true,
            isReference = false,
        )

    private val refSem =
        Semester(
            id = "sem-ref",
            name = "同学参考课表",
            week1Monday = LocalDate.of(2026, 9, 7),
            totalWeeks = 12,
            periods = GdutPeriods.default.take(10),
            isCurrent = false,
            isReference = true,
        )

    @Test
    fun `visibleDays respects showWeekend and weekStartsMonday`() {
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), TimetableImage.visibleDays(Settings(showWeekend = true, weekStartsMonday = true)))
        assertEquals(listOf(7, 1, 2, 3, 4, 5, 6), TimetableImage.visibleDays(Settings(showWeekend = true, weekStartsMonday = false)))
        assertEquals(listOf(1, 2, 3, 4, 5), TimetableImage.visibleDays(Settings(showWeekend = false, weekStartsMonday = true)))
        assertEquals(listOf(1, 2, 3, 4, 5), TimetableImage.visibleDays(Settings(showWeekend = false, weekStartsMonday = false)))
    }

    @Test
    fun `computeLayout splits overlapping courses into side-by-side lanes and falls back to stacked conflict badge when narrow`() {
        val c1 =
            Course(
                id = "c1",
                semesterId = primarySem.id,
                name = "高等数学",
                teacher = "张老师",
                room = "教1-101",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                colorIndex = 0,
            )
        val c2 =
            Course(
                id = "c2",
                semesterId = primarySem.id,
                name = "线性代数",
                teacher = "李老师",
                room = "教2-202",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                colorIndex = 4,
            )
        val c3 =
            Course(
                id = "c3",
                semesterId = primarySem.id,
                name = "大学物理",
                teacher = "王老师",
                room = "教3-303",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1),
                colorIndex = 1,
            )
        val c4 =
            Course(
                id = "c4",
                semesterId = primarySem.id,
                name = "程序设计",
                teacher = "赵老师",
                room = "实验楼102",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1),
                colorIndex = 2,
            )
        val c5 =
            Course(
                id = "c5",
                semesterId = primarySem.id,
                name = "概率统计",
                teacher = "孙老师",
                room = "教4-404",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1),
                colorIndex = 6,
            )

        val occs = CourseExpander.occurrencesInWeek(primarySem, listOf(c1, c2, c3, c4, c5), emptyList(), week = 1)
        val days = TimetableImage.visibleDays(Settings(showWeekend = true, weekStartsMonday = true))
        val rows = TimetableImage.resolvePeriodRows(primarySem.periods, occs)
        val colW = (TimetableImage.W - TimetableImage.LEFT - TimetableImage.PAD) / days.size.toFloat()
        val gridTop = (TimetableImage.TITLE_H + TimetableImage.HEADER).toFloat()

        val placements = TimetableImage.computeLayout(occs, days, rows, colW, gridTop)

        // Monday: 2 overlapping courses -> 2 side-by-side non-overlapping lanes
        val mon = placements.filter { it.colIndex == 0 }
        assertEquals(2, mon.size)
        assertTrue(mon.all { !it.stacked && it.lanes == 2 })
        val monLeft = mon.minBy { it.rect.left }
        val monRight = mon.maxBy { it.rect.left }
        assertTrue("Side-by-side lanes must not overlap horizontally", monLeft.rect.right < monRight.rect.left)

        // Tuesday: 3 simultaneous overlapping courses in 7-day grid -> stacked with visible peeks + hiddenCount = 2
        val tue = placements.filter { it.colIndex == 1 }
        assertEquals(1, tue.size)
        assertTrue(tue.single().stacked)
        assertEquals(2, tue.single().hiddenCount)
        assertEquals(2, tue.single().peeks.size)

        // Render and verify both lanes have their distinct course colors (no opaque overpainting)
        val settings =
            Settings(
                darkMode = DarkMode.LIGHT,
                themeSource = ThemeSource.CUSTOM,
                courseColorMode = CourseColorMode.PLANT_CLASSIC,
                showWeekend = true,
                weekStartsMonday = true,
                showTeacher = true,
            )
        val snap = Snapshot(semesters = listOf(primarySem), courses = listOf(c1, c2, c3, c4, c5))
        val bmp = TimetableImage.render(ctx, snap, settings, week = 1)
        assertNotNull(bmp)
        val scheme = resolveColorScheme(ctx, settings, dark = false)
        val colors = mintColors(false, scheme, settings.courseColorMode)
        val leftColor = bmp!!.getPixel(monLeft.rect.centerX().toInt(), (monLeft.rect.bottom - 10f).toInt())
        val rightColor = bmp.getPixel(monRight.rect.centerX().toInt(), (monRight.rect.bottom - 10f).toInt())
        assertEquals(colors.bg(monLeft.occurrence.course.colorIndex).toArgb(), leftColor)
        assertEquals(colors.bg(monRight.occurrence.course.colorIndex).toArgb(), rightColor)

        // Save PNG for visual inspection
        File("/tmp/android_timetable_overlap_light.png").outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bmp.recycle()
    }

    @Test
    fun `render respects dark theme, Sunday week start, out-of-range periods, and non-primary semester`() {
        val primaryCourse =
            Course(
                id = "c-primary",
                semesterId = primarySem.id,
                name = "主学期课程",
                teacher = "主老师",
                room = "主101",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                colorIndex = 0,
            )
        val sundayRefCourse =
            Course(
                id = "c-sun-ref",
                semesterId = refSem.id,
                name = "周日参考实验",
                teacher = "陈老师",
                room = "实验楼301",
                dayOfWeek = 7,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                colorIndex = 3,
            )
        val lateOutOfRangeCourse =
            Course(
                id = "c-late-ref",
                semesterId = refSem.id,
                name = "晚间拓展课",
                teacher = "林老师",
                room = "报告厅",
                dayOfWeek = 3,
                startPeriod = 11,
                endPeriod = 12,
                weeks = setOf(1),
                colorIndex = 5,
                startTime = LocalTime.of(19, 30),
                endTime = LocalTime.of(21, 5),
            )
        val snap = Snapshot(semesters = listOf(primarySem, refSem), courses = listOf(primaryCourse, sundayRefCourse, lateOutOfRangeCourse))

        val darkSundaySettings =
            Settings(
                darkMode = DarkMode.DARK,
                themeSource = ThemeSource.CUSTOM,
                courseColorMode = CourseColorMode.PLANT_CLASSIC,
                showWeekend = true,
                weekStartsMonday = false,
                showTeacher = false,
            )

        val bmp = TimetableImage.render(ctx, snap, darkSundaySettings, week = 1, semesterId = refSem.id)
        assertNotNull(bmp)

        // Height expanded to 12 period rows because refSem only defines 10 periods and lateOutOfRangeCourse ends at 12
        val expectedHeight = TimetableImage.TITLE_H + TimetableImage.HEADER + TimetableImage.ROW * 12 + TimetableImage.PAD
        assertEquals(expectedHeight, bmp!!.height)

        // Dark theme background pixel check
        val darkScheme = resolveColorScheme(ctx, darkSundaySettings, dark = true)
        assertEquals(darkScheme.background.toArgb(), bmp.getPixel(5, 5))

        // Sunday course must be rendered in column 0 (leftmost day column)
        val colW = (TimetableImage.W - TimetableImage.LEFT - TimetableImage.PAD) / 7f
        val col0CenterX = (TimetableImage.LEFT + colW / 2f).toInt()
        val row1BottomY = TimetableImage.TITLE_H + TimetableImage.HEADER + TimetableImage.ROW * 2 - 12
        val colors = mintColors(true, darkScheme, darkSundaySettings.courseColorMode)
        assertEquals(colors.bg(3).toArgb(), bmp.getPixel(col0CenterX, row1BottomY))

        // Primary semester course must NOT appear in Monday (col 1) when exporting refSem
        val col1CenterX = (TimetableImage.LEFT + colW + colW / 2f).toInt()
        assertNotEquals(colors.bg(0).toArgb(), bmp.getPixel(col1CenterX, row1BottomY))

        // Missing explicit semesterId returns null
        assertNull(TimetableImage.render(ctx, snap, darkSundaySettings, week = 1, semesterId = "does-not-exist"))

        File("/tmp/android_timetable_sunday_dark.png").outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bmp.recycle()
    }

    @Test
    fun `Sharing exporters serialize non-primary semester for XLSX, ICS, JSON, and PNG`() {
        val primaryCourse =
            Course(
                id = "c-p",
                semesterId = primarySem.id,
                name = "主课表算法",
                teacher = "主师",
                room = "A101",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
            )
        val refCourse =
            Course(
                id = "c-r",
                semesterId = refSem.id,
                name = "参考课表编译原理",
                teacher = "参师",
                room = "B202",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1),
            )
        val snap = Snapshot(semesters = listOf(primarySem, refSem), courses = listOf(primaryCourse, refCourse))

        val icsFile = checkNotNull(Sharing.exportTimetableIcs(ctx, snap, displayName = "ref", semesterId = refSem.id))
        val icsText = icsFile.readText(Charsets.UTF_8)
        assertTrue(icsText.contains("同学参考课表"))
        assertTrue(icsText.contains("参考课表编译原理"))
        assertFalse(icsText.contains("主课表算法"))

        val jsonFile = checkNotNull(Sharing.exportTimetableJson(ctx, snap, displayName = "ref", semesterId = refSem.id))
        val payload = SharedTimetable.fromJson(jsonFile.readText(Charsets.UTF_8))
        assertEquals("同学参考课表", payload.semester.name)
        assertEquals(listOf("参考课表编译原理"), payload.courses.map { it.name })

        val xlsxFile = checkNotNull(Sharing.exportTimetableXlsx(ctx, snap, showTeacher = true, displayName = "ref", semesterId = refSem.id))
        val sharedStrings =
            ZipInputStream(ByteArrayInputStream(xlsxFile.readBytes())).use { zip ->
                var xml = ""
                var e = zip.nextEntry
                while (e != null) {
                    if (e.name == "xl/sharedStrings.xml") {
                        xml = zip.readBytes().toString(Charsets.UTF_8)
                        break
                    }
                    e = zip.nextEntry
                }
                xml
            }
        assertTrue(sharedStrings.contains("参考课表编译原理"))
        assertFalse(sharedStrings.contains("主课表算法"))

        val pngFile = Sharing.exportTimetableImage(ctx, snap, Settings(), week = 1, semesterId = refSem.id)
        assertNotNull(pngFile)
        assertTrue(pngFile!!.length() > 0L)
    }

    @Test
    fun `computeLayout reuses freed lanes within an overlap cluster and breaks ties deterministically`() {
        // Cluster 1 on Monday: long course (1..4) overlaps early (1..2) and late (3..4);
        // late reuses early's lane so laneCount stays 2 instead of 3.
        val longCourse =
            Course(
                id = "c-long",
                semesterId = primarySem.id,
                name = "软件工程",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 4,
                weeks = setOf(1),
                colorIndex = 0,
            )
        val earlyShort =
            Course(
                id = "c-early",
                semesterId = primarySem.id,
                name = "编译原理",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                colorIndex = 1,
            )
        val lateShort =
            Course(
                id = "c-late",
                semesterId = primarySem.id,
                name = "计算机网络",
                dayOfWeek = 1,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1),
                colorIndex = 2,
            )

        // Cluster 2 on Tuesday (narrow 7-day col with 3 simultaneous courses -> stacked):
        // Verify 4-level comparator picks descending endRow, then name, then id as front anchor.
        val stackedAnchor =
            Course(
                id = "id-a",
                semesterId = primarySem.id,
                name = "A算法",
                dayOfWeek = 2,
                startPeriod = 5,
                endPeriod = 7,
                weeks = setOf(1),
                colorIndex = 3,
            )
        val stackedSameNameHigherId =
            Course(
                id = "id-b",
                semesterId = primarySem.id,
                name = "A算法",
                dayOfWeek = 2,
                startPeriod = 5,
                endPeriod = 7,
                weeks = setOf(1),
                colorIndex = 4,
            )
        val stackedShorter =
            Course(
                id = "id-0",
                semesterId = primarySem.id,
                name = "0早排序但更短",
                dayOfWeek = 2,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(1),
                colorIndex = 5,
            )

        // Pass courses in intentionally scrambled order
        val occs =
            CourseExpander.occurrencesInWeek(
                primarySem,
                listOf(lateShort, earlyShort, longCourse, stackedShorter, stackedSameNameHigherId, stackedAnchor),
                emptyList(),
                week = 1,
            )
        val days = TimetableImage.visibleDays(Settings(showWeekend = true, weekStartsMonday = true))
        val rows = TimetableImage.resolvePeriodRows(primarySem.periods, occs)
        val colW = (TimetableImage.W - TimetableImage.LEFT - TimetableImage.PAD) / days.size.toFloat()
        val gridTop = (TimetableImage.TITLE_H + TimetableImage.HEADER).toFloat()

        val placements = TimetableImage.computeLayout(occs, days, rows, colW, gridTop)

        val monById = placements.filter { it.colIndex == 0 }.associateBy { it.occurrence.course.id }
        assertEquals(3, monById.size)
        assertTrue(monById.values.all { !it.stacked && it.lanes == 2 })
        // Longer span (1..4) sorts before shorter span (1..2) -> lane 0
        assertEquals(0, monById.getValue("c-long").lane)
        assertEquals(1, monById.getValue("c-early").lane)
        // Late short (3..4) reuses lane 1 freed after period 2
        assertEquals(1, monById.getValue("c-late").lane)

        // Stacked fallback chooses cluster[0] (longest span, then name, then id) as front anchor
        val tueStacked = placements.filter { it.colIndex == 1 }.single()
        assertTrue(tueStacked.stacked)
        assertEquals("id-a", tueStacked.occurrence.course.id)
        assertEquals(2, tueStacked.hiddenCount)
        assertEquals(listOf(5, 4), tueStacked.peeks.map { it.colorIndex })
    }

    @Test
    fun `rowIndexFor and computeLayout clamp out-of-range and reversed periods`() {
        assertEquals(0, TimetableLaneLayout.rowIndexFor(emptyList(), 5))
        val sparseRows =
            listOf(
                TimetableImage.PeriodRow(index = 2, startLabel = "", endLabel = ""),
                TimetableImage.PeriodRow(index = 5, startLabel = "", endLabel = ""),
                TimetableImage.PeriodRow(index = 8, startLabel = "", endLabel = ""),
            )
        assertEquals(0, TimetableLaneLayout.rowIndexFor(sparseRows, 1))
        assertEquals(0, TimetableLaneLayout.rowIndexFor(sparseRows, 2))
        assertEquals(1, TimetableLaneLayout.rowIndexFor(sparseRows, 3))
        assertEquals(1, TimetableLaneLayout.rowIndexFor(sparseRows, 5))
        assertEquals(2, TimetableLaneLayout.rowIndexFor(sparseRows, 7))
        assertEquals(2, TimetableLaneLayout.rowIndexFor(sparseRows, 12))

        val reversedCourse =
            Course(
                id = "c-rev",
                semesterId = primarySem.id,
                name = "倒序节次",
                dayOfWeek = 1,
                startPeriod = 6,
                endPeriod = 3,
                weeks = setOf(1),
                colorIndex = 0,
            )
        val occs = CourseExpander.occurrencesInWeek(primarySem, listOf(reversedCourse), emptyList(), week = 1)
        val placements = TimetableImage.computeLayout(occs, listOf(1), sparseRows, colW = 160f, gridTop = 200f)
        val single = placements.single()
        // startPeriod=6 snaps to row index 2 (period 8); endPeriod=3 snaps to 1 then clamps to startRow=2
        assertEquals(2, single.startRow)
        assertEquals(2, single.endRow)
    }

    @Test
    fun `renderWeek uses customColor when set on course`() {
        val customArgb = 0xFFE55353.toInt()
        val defaultCourse =
            Course(
                id = "c-default",
                semesterId = primarySem.id,
                name = "默认配色",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                colorIndex = 0,
            )
        val customCourse =
            Course(
                id = "c-custom",
                semesterId = primarySem.id,
                name = "自定义配色",
                dayOfWeek = 2,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                colorIndex = 0,
                customColor = customArgb,
            )
        val st = Settings(darkMode = DarkMode.LIGHT, themeSource = ThemeSource.CUSTOM, courseColorMode = CourseColorMode.PLANT_CLASSIC)
        val snap = Snapshot(semesters = listOf(primarySem), courses = listOf(defaultCourse, customCourse))
        val bmp = TimetableImage.render(ctx, snap, st, week = 1)
        assertNotNull(bmp)
        bmp!!

        val days = TimetableImage.visibleDays(st)
        val occs = CourseExpander.occurrencesInWeek(primarySem, listOf(defaultCourse, customCourse), emptyList(), week = 1)
        val rows = TimetableImage.resolvePeriodRows(primarySem.periods, occs)
        val colW = (TimetableImage.W - TimetableImage.LEFT - TimetableImage.PAD) / days.size.toFloat()
        val gridTop = (TimetableImage.TITLE_H + TimetableImage.HEADER).toFloat()
        val placements = TimetableImage.computeLayout(occs, days, rows, colW, gridTop).associateBy { it.occurrence.course.id }

        val defaultRect = placements.getValue("c-default").rect
        val customRect = placements.getValue("c-custom").rect
        // Sample bottom-right corner inside each card (away from text)
        val defaultPixel = bmp.getPixel((defaultRect.right - 12f).toInt(), (defaultRect.bottom - 12f).toInt())
        val customPixel = bmp.getPixel((customRect.right - 12f).toInt(), (customRect.bottom - 12f).toInt())

        val colors = mintColors(false, resolveColorScheme(ctx, st, dark = false), st.courseColorMode)
        assertEquals(colors.bg(0).toArgb(), defaultPixel)
        assertEquals(colors.resolveBg(0, customArgb).toArgb(), customPixel)
        assertNotEquals(defaultPixel, customPixel)
    }
}
