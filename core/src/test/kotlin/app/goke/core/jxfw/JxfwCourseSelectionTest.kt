package app.goke.core.jxfw

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JxfwCourseSelectionTest {
    @Test
    fun summarizeAndFormatWeeksRangeWorks() {
        val slots =
            listOf(
                XkSessionSlot("1", week = 1, dayOfWeek = 2, periods = listOf(3, 4), room = "教3-201(城)", roomCode = "011030201"),
                XkSessionSlot("1", week = 2, dayOfWeek = 2, periods = listOf(3, 4), room = "教3-201(城)", roomCode = "011030201"),
                XkSessionSlot("1", week = 3, dayOfWeek = 2, periods = listOf(3, 4), room = "教3-201(城)", roomCode = "011030201"),
                XkSessionSlot("1", week = 5, dayOfWeek = 2, periods = listOf(3, 4), room = "教3-201(城)", roomCode = "011030201"),
            )
        val summary = JxfwXkParse.summarizeSchedule(slots)
        assertEquals(1, summary.size)
        assertEquals(setOf(1, 2, 3, 5), summary[0].weeks)
        assertEquals("大学城", summary[0].campusHint)
        assertEquals("1-3,5周", JxfwXkParse.formatWeeksRange(summary[0].weeks))
    }

    @Test
    fun mergeOccupiedSlotsAndSlotConflictsAndBuildSchedulePreview() {
        val jxfwOccupied =
            listOf(
                XkOccupiedSlot(week = 1, dayOfWeek = 1, period = 1, courseName = "高等数学", source = XkConflictSource.JXFW),
                XkOccupiedSlot(week = 1, dayOfWeek = 1, period = 2, courseName = "高等数学", source = XkConflictSource.JXFW),
                XkOccupiedSlot(week = 5, dayOfWeek = 1, period = 7, courseName = "高等数学", source = XkConflictSource.JXFW),
                XkOccupiedSlot(week = 5, dayOfWeek = 1, period = 8, courseName = "高等数学", source = XkConflictSource.JXFW),
            )
        val localOccupied =
            listOf(
                XkOccupiedSlot(week = 1, dayOfWeek = 1, period = 1, courseName = "高等数学 ", source = XkConflictSource.LOCAL_TIMETABLE),
                XkOccupiedSlot(week = 2, dayOfWeek = 3, period = 3, courseName = "大学物理", source = XkConflictSource.LOCAL_TIMETABLE),
                XkOccupiedSlot(week = 2, dayOfWeek = 3, period = 4, courseName = "大学物理", source = XkConflictSource.LOCAL_TIMETABLE),
            )

        val unified = JxfwXkParse.mergeOccupiedSlots(jxfwOccupied, localOccupied)
        assertEquals(6, unified.size)
        assertEquals(
            XkConflictSource.JXFW,
            unified.first { it.week == 1 && it.dayOfWeek == 1 && it.period == 1 }.source,
        )

        val candidate = XkCourseItem(kcrwdm = "900", name = "工程伦理", capacity = 50, enrolledCount = 10)
        val slots =
            listOf(
                XkSessionSlot("900", week = 1, dayOfWeek = 1, periods = listOf(1, 2), room = "教1-101"),
                XkSessionSlot("900", week = 2, dayOfWeek = 1, periods = listOf(1, 2), room = "教1-101"),
                XkSessionSlot("900", week = 5, dayOfWeek = 1, periods = listOf(7, 8), room = "教1-101"),
                XkSessionSlot("900", week = 6, dayOfWeek = 1, periods = listOf(7, 8), room = "教1-101"),
            )

        val merged =
            JxfwXkParse.mergeCourseData(
                items = listOf(candidate),
                enrolledIds = emptySet(),
                slotsByTask = mapOf("900" to slots),
                jxfwOccupied = jxfwOccupied,
                localOccupied = localOccupied,
            )
        val slotConflicts = merged[0].slotConflicts
        assertEquals(2, slotConflicts.size)
        assertEquals(
            XkSlotConflict(
                dayOfWeek = 1,
                periods = listOf(1, 2),
                weeks = setOf(1),
                courseName = "高等数学",
                source = XkConflictSource.JXFW,
            ),
            slotConflicts[0],
        )
        assertEquals(
            XkSlotConflict(
                dayOfWeek = 1,
                periods = listOf(7, 8),
                weeks = setOf(5),
                courseName = "高等数学",
                source = XkConflictSource.JXFW,
            ),
            slotConflicts[1],
        )

        val preview =
            JxfwXkParse.buildSchedulePreview(
                occupiedSlots = unified,
                candidate = candidate,
                calendarOverride = slots,
            )
        assertEquals(setOf(1, 2, 5, 6), preview.candidateWeeks)
        assertEquals(10, preview.maxPeriod)
        assertEquals(2, preview.candidateBlocks.size)
        assertTrue(preview.candidateBlocks.all { it.isCandidate && it.hasConflict })
        assertEquals(3, preview.occupiedBlocks.size)
        assertTrue(preview.occupiedBlocks.none { it.isCandidate })
        assertEquals(setOf(1 to 1, 1 to 2, 1 to 7, 1 to 8), preview.conflictCells.keys)
    }

    @Test
    fun buildSchedulePreviewOrdersOverlappingOccupiedLastAndScopesCandidateConflictsByWeeks() {
        val occupied =
            listOf(
                XkOccupiedSlot(week = 1, dayOfWeek = 2, period = 3, courseName = "重合周课程", source = XkConflictSource.JXFW),
                XkOccupiedSlot(week = 1, dayOfWeek = 2, period = 4, courseName = "重合周课程", source = XkConflictSource.JXFW),
                XkOccupiedSlot(week = 9, dayOfWeek = 2, period = 3, courseName = "非重合周课程", source = XkConflictSource.LOCAL_TIMETABLE),
                XkOccupiedSlot(week = 9, dayOfWeek = 2, period = 4, courseName = "非重合周课程", source = XkConflictSource.LOCAL_TIMETABLE),
            )
        val candidate = XkCourseItem(kcrwdm = "901", name = "专题研讨")
        val slots =
            listOf(
                XkSessionSlot("901", week = 1, dayOfWeek = 2, periods = listOf(3, 4), room = "教A-101"),
                XkSessionSlot("901", week = 2, dayOfWeek = 2, periods = listOf(3, 4), room = "教B-202"),
            )

        val preview =
            JxfwXkParse.buildSchedulePreview(
                occupiedSlots = occupied,
                candidate = candidate,
                calendarOverride = slots,
            )

        assertEquals(listOf("非重合周课程", "重合周课程"), preview.occupiedBlocks.map { it.title })

        val blockA = preview.candidateBlocks.first { it.room == "教A-101" }
        val blockB = preview.candidateBlocks.first { it.room == "教B-202" }
        assertTrue(blockA.hasConflict)
        assertFalse(blockB.hasConflict)
    }

    @Test
    fun wishlistOpsSortsByPriorityAndReordersWithinTier() {
        val c1 = XkCourseItem(kcrwdm = "101", name = "课程A")
        val c2 = XkCourseItem(kcrwdm = "102", name = "课程B")
        val c3 = XkCourseItem(kcrwdm = "103", name = "课程C")

        var list = emptyList<XkWishlistItem>()
        list = XkWishlistOps.addOrUpdate(list, c3, priority = 2, nowMs = 1L)
        list = XkWishlistOps.addOrUpdate(list, c1, priority = 1, nowMs = 2L)
        list = XkWishlistOps.addOrUpdate(list, c2, priority = 1, nowMs = 3L)

        assertEquals(listOf("101", "102", "103"), list.map { it.kcrwdm })

        // Move 102 up within priority 1
        list = XkWishlistOps.moveWithinPriority(list, "102", delta = -1)
        assertEquals(listOf("102", "101", "103"), list.map { it.kcrwdm })

        // Demote 102 to priority 2 -> moves behind priority 1
        list = XkWishlistOps.setPriority(list, "102", priority = 2)
        assertEquals("101", list.first().kcrwdm)
        assertEquals(2, list.first { it.kcrwdm == "102" }.priority)
    }

    @Test
    fun wishlistTierAndQuotaHelpersWork() {
        val pool =
            listOf(
                XkWishlistItem(kcrwdm = "1", name = "A", priority = 1, addedAt = 1L),
                XkWishlistItem(kcrwdm = "2", name = "B", priority = 1, addedAt = 2L),
                XkWishlistItem(kcrwdm = "3", name = "C", priority = 2, addedAt = 3L),
            )
        assertEquals(listOf(1, 2), XkWishlistOps.existingTiers(pool))
        assertEquals(3, XkWishlistOps.nextNewTier(pool))
        assertEquals(1, XkWishlistOps.nextNewTier(emptyList()))

        // Quota math
        assertEquals(null, XkWishlistOps.remainingQuota(maxCourses = null, enrolledCount = 1))
        assertEquals(null, XkWishlistOps.remainingQuota(maxCourses = 0, enrolledCount = 1))
        assertEquals(2, XkWishlistOps.remainingQuota(maxCourses = 2, enrolledCount = 0))
        assertEquals(1, XkWishlistOps.remainingQuota(maxCourses = 2, enrolledCount = 1))
        assertEquals(0, XkWishlistOps.remainingQuota(maxCourses = 2, enrolledCount = 2))
        assertEquals(0, XkWishlistOps.remainingQuota(maxCourses = 2, enrolledCount = 5))
    }

    @Test
    fun parseCourseTitleExtractsTimeLocationAndMeetingPoint() {
        val basketball =
            JxfwXkParse.parseCourseTitle(
                name = "体育(4)",
                projectSuffix = "周五67节，篮球提高班（第一次课集中地点：游泳场东侧通道；上课地点：篮球场）",
            )
        assertEquals("篮球提高班", basketball.shortTitle)
        assertEquals("体育(4)", basketball.parentCourse)
        assertEquals("周五67节", basketball.timeHint)
        assertEquals("篮球场", basketball.location)
        assertEquals("游泳场东侧通道", basketball.firstMeetingLocation)
        assertEquals("篮球场", basketball.primaryLocation)

        // Missing closing parenthesis from real GDUT data
        val gym =
            JxfwXkParse.parseCourseTitle(
                name = "体育(4)",
                projectSuffix = "周五67节，健身（上课地点：健身室（器材室旁）",
            )
        assertEquals("健身", gym.shortTitle)
        assertEquals("健身室（器材室旁）", gym.location)
        assertEquals("", gym.firstMeetingLocation)

        // Meeting point only
        val swim =
            JxfwXkParse.parseCourseTitle(
                name = "体育(4)",
                projectSuffix = "周五67节，游泳（上课集中地点：游泳场入口）",
            )
        assertEquals("游泳", swim.shortTitle)
        assertEquals("游泳场入口", swim.location)
        assertEquals("游泳场入口", swim.firstMeetingLocation)

        // Nested parens in meeting point
        val pingpong =
            JxfwXkParse.parseCourseTitle(
                name = "体育(4)",
                projectSuffix = "周五67节，乒乓球（第一次课集中地点：板球场北楼（近中环路））",
            )
        assertEquals("乒乓球", pingpong.shortTitle)
        assertEquals("板球场北楼（近中环路）", pingpong.firstMeetingLocation)
        assertEquals("板球场北楼（近中环路）", pingpong.primaryLocation)

        // Mixed ASCII/Chinese parens, duplicate whitespace, trailing punctuation, and literal null segment
        val messy =
            JxfwXkParse.parseCourseTitle(
                name = "  体育(4)  ",
                projectSuffix = "  星期三34节,   羽毛球提高班  ( 第一次课集中地点: 体育馆南门(近停车场) ; 上课地点: null ; 羽毛球场； ) ",
            )
        assertEquals("羽毛球提高班", messy.shortTitle)
        assertEquals("体育(4)", messy.parentCourse)
        assertEquals("星期三34节", messy.timeHint)
        assertEquals("体育馆南门(近停车场)", messy.firstMeetingLocation)
        assertEquals("羽毛球场", messy.location)

        // Plain course without projectSuffix
        val plain = JxfwXkParse.parseCourseTitle(name = "高等数学(1)", projectSuffix = "")
        assertEquals("高等数学(1)", plain.shortTitle)
        assertEquals("", plain.parentCourse)
        assertEquals("", plain.location)
        assertEquals("", plain.timeHint)
    }

    @Test
    fun cleanClassGroupAndSyllabusHtmlSanitizeMessyUpstreamValues() {
        // Strip single and repeated leading bracketed prefixes and collapse whitespace
        assertEquals(
            "量子信息科学25(1),应用物理学25(1)",
            JxfwXkParse.cleanClassGroup("【周五67节，足球（上课地点：足球场）】量子信息科学25(1),应用物理学25(1)"),
        )
        assertEquals(
            "计科25(1) 软工25(2)",
            JxfwXkParse.cleanClassGroup("【体育】【周五67节】  计科25(1)   软工25(2) "),
        )

        // Empty / placeholder syllabus HTML normalizes to null
        assertEquals(null, JxfwXkParse.cleanSyllabusHtml(null))
        assertEquals(null, JxfwXkParse.cleanSyllabusHtml(""))
        assertEquals(null, JxfwXkParse.cleanSyllabusHtml("   \n\t "))
        assertEquals(null, JxfwXkParse.cleanSyllabusHtml("null"))
        assertEquals(null, JxfwXkParse.cleanSyllabusHtml("NULL"))
        assertEquals(null, JxfwXkParse.cleanSyllabusHtml("<div>null</div>"))
        assertEquals(null, JxfwXkParse.cleanSyllabusHtml("<p>  null </p>"))
        assertEquals(null, JxfwXkParse.cleanSyllabusHtml("<div><br/>&nbsp;</div>"))
        assertEquals(null, JxfwXkParse.cleanSyllabusHtml("<div><span></span></div>"))

        // Meaningful HTML and image-only syllabus are preserved
        val realHtml = "<div><p>课程简介：介绍基本数据结构与算法。</p></div>"
        assertEquals(realHtml, JxfwXkParse.cleanSyllabusHtml("  $realHtml  "))
        val imgHtml = """<div><img src="data:image/png;base64,abc"/></div>"""
        assertEquals(imgHtml, JxfwXkParse.cleanSyllabusHtml(imgHtml))
    }
}
