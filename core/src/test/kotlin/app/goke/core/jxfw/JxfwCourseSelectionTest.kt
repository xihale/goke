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
    fun wishlistSlidingWindowAdvancesThroughPoolForMultiCourseGoal() {
        val pool =
            listOf(
                XkWishlistItem(kcrwdm = "1", name = "一志愿A", priority = 1, addedAt = 1L),
                XkWishlistItem(kcrwdm = "2", name = "一志愿B", priority = 1, addedAt = 2L),
                XkWishlistItem(kcrwdm = "3", name = "二志愿C", priority = 2, addedAt = 3L),
                XkWishlistItem(kcrwdm = "4", name = "三志愿D", priority = 3, addedAt = 4L),
            )

        // Start with targetCount=2, concurrency=2 -> pick both 1st choices
        val firstBatch =
            XkWishlistOps.nextCandidates(
                pool = pool,
                statuses = emptyMap(),
                targetCount = 2,
                enrolledCount = 0,
                activeIds = emptySet(),
                concurrency = 2,
                skipOnFull = true,
                maxFullRetries = 2,
            )
        assertEquals(listOf("1", "2"), firstBatch.map { it.kcrwdm })

        // 1 enrolled, 2 hit FULL twice -> should slide to 3 (only 1 remaining goal)
        val statuses =
            mapOf(
                "1" to XkGrabItemStatus("1", "一志愿A", 1, XkGrabItemPhase.ENROLLED, attempts = 1),
                "2" to XkGrabItemStatus("2", "一志愿B", 1, XkGrabItemPhase.FULL, attempts = 2),
            )
        val nextBatch =
            XkWishlistOps.nextCandidates(
                pool = pool,
                statuses = statuses,
                targetCount = 2,
                enrolledCount = 1,
                activeIds = emptySet(),
                concurrency = 2,
                skipOnFull = true,
                maxFullRetries = 2,
            )
        assertEquals(listOf("3"), nextBatch.map { it.kcrwdm })

        // If skipOnFull is false, 2 stays eligible for sniping
        val snipeBatch =
            XkWishlistOps.nextCandidates(
                pool = pool,
                statuses = statuses,
                targetCount = 2,
                enrolledCount = 1,
                activeIds = emptySet(),
                concurrency = 2,
                skipOnFull = false,
                maxFullRetries = 2,
            )
        assertEquals(listOf("2"), snipeBatch.map { it.kcrwdm })

        // When target reached, no more candidates returned
        val doneBatch =
            XkWishlistOps.nextCandidates(
                pool = pool,
                statuses = statuses,
                targetCount = 2,
                enrolledCount = 2,
                activeIds = emptySet(),
                concurrency = 2,
                skipOnFull = true,
                maxFullRetries = 2,
            )
        assertTrue(doneBatch.isEmpty())
    }

    @Test
    fun grabConfigEnforcesSelectionLimitAndRemainingQuota() {
        val cfg = XkGrabConfig(targetCount = 5)
        // Unknown limit falls back to default cap (10)
        assertEquals(10, cfg.maxTargetCount(maxCourses = null, enrolledCount = 0))
        assertEquals(5, cfg.effectiveTargetCount(maxCourses = null, enrolledCount = 0))
        assertEquals(5, cfg.normalized(maxCourses = null, enrolledCount = 0).targetCount)

        // Limit 2, enrolled 0 -> max 2
        assertEquals(2, cfg.maxTargetCount(maxCourses = 2, enrolledCount = 0))
        assertEquals(2, cfg.effectiveTargetCount(maxCourses = 2, enrolledCount = 0))
        assertEquals(2, cfg.normalized(maxCourses = 2, enrolledCount = 0).targetCount)

        // Limit 2, enrolled 1 -> max 1
        assertEquals(1, cfg.maxTargetCount(maxCourses = 2, enrolledCount = 1))
        assertEquals(1, cfg.effectiveTargetCount(maxCourses = 2, enrolledCount = 1))
        assertEquals(1, cfg.normalized(maxCourses = 2, enrolledCount = 1).targetCount)

        // Limit 2, enrolled 2 -> remaining quota 0, cannot grab more
        assertEquals(0, cfg.remainingQuota(maxCourses = 2, enrolledCount = 2))
        assertEquals(0, cfg.maxTargetCount(maxCourses = 2, enrolledCount = 2))
        assertEquals(0, cfg.effectiveTargetCount(maxCourses = 2, enrolledCount = 2))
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

        // Plain course without projectSuffix
        val plain = JxfwXkParse.parseCourseTitle(name = "高等数学(1)", projectSuffix = "")
        assertEquals("高等数学(1)", plain.shortTitle)
        assertEquals("", plain.parentCourse)
        assertEquals("", plain.location)
        assertEquals("", plain.timeHint)

        // Strip duplicate bracketed prefix from class group
        assertEquals(
            "量子信息科学25(1),应用物理学25(1)",
            JxfwXkParse.cleanClassGroup("【周五67节，足球（上课地点：足球场）】量子信息科学25(1),应用物理学25(1)"),
        )
    }

    @Test
    fun grabPollDelayAppliesWindowFloorAndErrorBackoff() {
        // Closed window enforces >= 1500ms floor even in EXTREME mode (200ms)
        assertEquals(
            1_500L,
            XkWishlistOps.nextPollDelayMs(
                aggression = XkGrabAggression.EXTREME,
                waitingForWindow = true,
                consecutiveErrors = 0,
                jitterFraction = 0.0,
            ),
        )
        // Open window uses preset interval (400ms for AGGRESSIVE)
        assertEquals(
            400L,
            XkWishlistOps.nextPollDelayMs(
                aggression = XkGrabAggression.AGGRESSIVE,
                waitingForWindow = false,
                consecutiveErrors = 0,
                jitterFraction = 0.0,
            ),
        )
        // Exponential backoff on consecutive transient errors, capped at 4000ms
        assertEquals(
            800L,
            XkWishlistOps.nextPollDelayMs(
                aggression = XkGrabAggression.AGGRESSIVE,
                waitingForWindow = false,
                consecutiveErrors = 1,
                jitterFraction = 0.0,
            ),
        )
        assertEquals(
            4_000L,
            XkWishlistOps.nextPollDelayMs(
                aggression = XkGrabAggression.STANDARD,
                waitingForWindow = false,
                consecutiveErrors = 5,
                jitterFraction = 0.0,
            ),
        )
    }

    @Test
    fun nextCandidatesRespectsCooldownFairRotationAndSingleProbe() {
        val pool =
            listOf(
                XkWishlistItem(kcrwdm = "1", name = "A", priority = 1, addedAt = 1L),
                XkWishlistItem(kcrwdm = "2", name = "B", priority = 1, addedAt = 2L),
                XkWishlistItem(kcrwdm = "3", name = "C", priority = 2, addedAt = 3L),
            )
        // Item 1 is cooling down -> item 2 is immediately selected instead of hammering item 1
        val rotated =
            XkWishlistOps.nextCandidates(
                pool = pool,
                statuses = emptyMap(),
                targetCount = 2,
                enrolledCount = 0,
                activeIds = emptySet(),
                concurrency = 2,
                skipOnFull = true,
                maxFullRetries = 3,
                nowMs = 1_000L,
                nextEligibleAtMs = mapOf("1" to 2_500L),
            )
        assertEquals(listOf("2", "3"), rotated.map { it.kcrwdm })

        // Fair round-robin within same priority tier prefers least recently dispatched
        val fair =
            XkWishlistOps.nextCandidates(
                pool = pool,
                statuses = emptyMap(),
                targetCount = 1,
                enrolledCount = 0,
                activeIds = emptySet(),
                concurrency = 2,
                skipOnFull = true,
                maxFullRetries = 3,
                nowMs = 3_000L,
                lastDispatchedAtMs = mapOf("1" to 1_000L, "2" to 500L),
            )
        assertEquals(listOf("2"), fair.map { it.kcrwdm })

        // Single probe mode caps concurrency to 1 when window is closed
        val probe =
            XkWishlistOps.nextCandidates(
                pool = pool,
                statuses = emptyMap(),
                targetCount = 2,
                enrolledCount = 0,
                activeIds = emptySet(),
                concurrency = 3,
                skipOnFull = true,
                maxFullRetries = 3,
                nowMs = 1_000L,
                singleProbe = true,
            )
        assertEquals(1, probe.size)

        // Dynamic tier helpers
        assertEquals(listOf(1, 2), XkWishlistOps.existingTiers(pool))
        assertEquals(3, XkWishlistOps.nextNewTier(pool))
        assertEquals(1, XkWishlistOps.nextNewTier(emptyList()))
    }

    @Test
    fun timingPlannerComputesRttLeadAndEarliestWindowStart() {
        assertEquals(60L, XkTimingPlanner.computeLeadTimeMs(rttMs = 0L, bufferMs = 60L))
        assertEquals(80L, XkTimingPlanner.computeLeadTimeMs(rttMs = 40L, bufferMs = 60L))
        assertEquals(1_500L, XkTimingPlanner.computeLeadTimeMs(rttMs = 5_000L, bufferMs = 60L))
        assertEquals(920L, XkTimingPlanner.computeFireAtMs(openStartEpochMs = 1_000L, rttMs = 40L, bufferMs = 60L))
        assertEquals(42L, XkTimingPlanner.medianRttMs(listOf(120L, 42L, 38L)))
        assertEquals(45L, XkTimingPlanner.medianRttMs(listOf(30L, 40L, 50L, 120L)))

        val t1 = XkTimingPlanner.parseDateTimeEpochMs("2026-12-28 12:00:00")!!
        val t2 = XkTimingPlanner.parseDateTimeEpochMs("2026/12/28 12:30")!!
        val win =
            XkWindowStatus(
                xkjd = "0",
                xnxqdm = "202602",
                openPlans =
                    listOf(
                        XkOpenPlan(jxjhdm = "2", planName = "晚轮", startTime = "2026/12/28 12:30"),
                        XkOpenPlan(jxjhdm = "1", planName = "早轮", startTime = "2026-12-28 12:00:00"),
                    ),
            )
        assertEquals(t1, XkTimingPlanner.parseWindowStartEpochMs(win, nowMs = t1 - 60_000L))
        assertEquals(t2, XkTimingPlanner.parseWindowStartEpochMs(win, nowMs = t1 + 60_000L))

        val noticeOnly =
            XkWindowStatus(
                xkjd = "0",
                xnxqdm = "202602",
                headerNotice = "下次选课时间：2026-12-28 12:00:00 至 2026-12-28 18:00:00",
            )
        assertEquals(t1, XkTimingPlanner.parseWindowStartEpochMs(noticeOnly, nowMs = t1 - 60_000L))
    }
}
