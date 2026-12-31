package app.goke.core.workstudy

import app.goke.core.campus.WorkStudyTimesheetItem
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

class WorkStudyBalanceTest {
    private val periods =
        listOf(
            PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(9, 0)),
            PeriodTime(2, LocalTime.of(9, 0), LocalTime.of(10, 0)),
            PeriodTime(3, LocalTime.of(10, 0), LocalTime.of(11, 0)),
            PeriodTime(4, LocalTime.of(11, 0), LocalTime.of(12, 0)),
            PeriodTime(5, LocalTime.of(14, 0), LocalTime.of(15, 0)),
            PeriodTime(6, LocalTime.of(15, 0), LocalTime.of(16, 0)),
            PeriodTime(7, LocalTime.of(16, 0), LocalTime.of(17, 0)),
            PeriodTime(8, LocalTime.of(17, 0), LocalTime.of(18, 0)),
        )

    private val sem =
        Semester(
            id = "s1",
            name = "2026秋",
            week1Monday = LocalDate.of(2026, 9, 7),
            totalWeeks = 20,
            periods = periods,
        )

    private fun shift(
        id: String,
        dayOfWeek: Int,
        startPeriod: Int,
        endPeriod: Int,
        weeks: Set<Int>,
    ): Course =
        Course(
            id = id,
            semesterId = sem.id,
            name = "图书馆助理",
            dayOfWeek = dayOfWeek,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            weeks = weeks,
            source = Source.IMPORT,
            kind = EventKind.SHIFT,
        )

    private fun assertIntervalsValid(entries: List<PlannedTimesheetEntry>) {
        for (entry in entries) {
            var prevEnd = LocalTime.MIDNIGHT
            for ((idx, raw) in entry.timeSequence.withIndex()) {
                val (sStr, eStr) = raw.split(" - ")
                val s = LocalTime.parse(sStr.trim())
                val e = LocalTime.parse(eStr.trim())
                assertTrue(e.isAfter(s), "Invalid interval $raw on ${entry.workDate}")
                if (idx > 0) {
                    assertFalse(s.isBefore(prevEnd), "Overlapping interval $raw on ${entry.workDate}")
                }
                prevEnd = e
            }
        }
    }

    @Test
    fun weeklyOverflowIsShavedAndFilledIntoValleyWeekWithinMonth() {
        // 2026年12月：
        // 第13周 (11/30-12/6)：周二 12/1 4h + 周三 12/2 4h + 周四 12/3 2h = 10h（超 2h）
        // 第14周 (12/7-12/13)：周一 12/7 4h（有 4h 空余）
        val courses =
            listOf(
                shift("c1", dayOfWeek = 2, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
                shift("c2", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
                shift("c3", dayOfWeek = 4, startPeriod = 1, endPeriod = 2, weeks = setOf(13)),
                shift("c4", dayOfWeek = 1, startPeriod = 5, endPeriod = 8, weeks = setOf(14)),
            )
        val snap = Snapshot(semesters = listOf(sem), courses = courses)
        val summary = WorkStudyLogic.summarizeMonth(snap, YearMonth.of(2026, 12), hourlyWage = 23.7)

        val plan = WorkStudyBalancePlanner.planMonth(snap, summary, policy = WorkStudyPolicy())
        assertIntervalsValid(plan.plannedEntries)

        // 守恒：14h 全部留在当月，无结转
        assertEquals(14 * 60, plan.actualMinutes)
        assertEquals(14 * 60, plan.totalReportableMinutes)
        assertEquals(0, plan.carryOutMinutes)
        assertEquals(0, plan.unplacedInMonthMinutes)
        assertNull(plan.suggestedCarryoverRecord)

        // 每一周均 <= 8h (480 min)
        assertTrue(plan.weeks.all { it.plannedMinutes <= 480 })
        // 削出来的 2h 应该填进了空周（0h 的周优先）
        val filledAdjustments = plan.adjustments.filter { it.kind == WorkStudyAdjustmentKind.FILLED_FROM_WEEK }
        assertEquals(120, filledAdjustments.sumOf { it.minutes })
    }

    @Test
    fun monthlyOverflowAbove32HoursCarriesOutToNextMonthAndNeverExceedsCap() {
        // 2026年12月 spanning weeks 13..17:
        // 每周 8h（周一 4h + 周三 4h）共 5 个自然周内的工作日：
        // 12/2(4h), 12/7(4h), 12/9(4h), 12/14(4h), 12/16(4h), 12/21(4h), 12/23(4h), 12/28(4h), 12/30(4h) = 36h
        val courses =
            listOf(
                shift("mon", dayOfWeek = 1, startPeriod = 5, endPeriod = 8, weeks = setOf(14, 15, 16, 17)),
                shift("wed", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(13, 14, 15, 16, 17)),
            )
        val snap = Snapshot(semesters = listOf(sem), courses = courses)
        val decSummary = WorkStudyLogic.summarizeMonth(snap, YearMonth.of(2026, 12), hourlyWage = 23.7)
        assertEquals(36.0, decSummary.totalHours, 1e-4)

        val decPlan = WorkStudyBalancePlanner.planMonth(snap, decSummary, policy = WorkStudyPolicy())
        assertIntervalsValid(decPlan.plannedEntries)

        assertEquals(36 * 60, decPlan.actualMinutes)
        assertEquals(32 * 60, decPlan.totalReportableMinutes)
        assertEquals(4 * 60, decPlan.carryOutMinutes)
        assertEquals(YearMonth.of(2027, 1), decPlan.carryOutTargetMonth)
        assertTrue(decPlan.weeks.all { it.plannedMinutes <= 480 })
        assertNotNull(decPlan.suggestedCarryoverRecord)
        val suggested = decPlan.suggestedCarryoverRecord!!
        assertEquals("2026-12", suggested.sourceMonth)
        assertEquals("2027-01", suggested.targetMonth)
        assertEquals(240, suggested.minutes)

        // 自动链式推演到 2027年1月（当月 20h 排班 → 纳入 4h 结转 → 24h 可报）
        val janCourses =
            courses + listOf(shift("jan", dayOfWeek = 2, startPeriod = 5, endPeriod = 8, weeks = setOf(18, 19, 20)))
        val janSnap = Snapshot(semesters = listOf(sem), courses = janCourses)
        val carryIn =
            WorkStudyBalancePlanner.resolveCarryIn(
                snapshot = janSnap,
                targetMonth = YearMonth.of(2027, 1),
                recordedCarryovers = emptyList(),
                hourlyWage = 23.7,
            )
        assertEquals(1, carryIn.size)
        assertEquals(240, carryIn[0].minutes)
        assertFalse(carryIn[0].isRecorded)

        val janSummary = WorkStudyLogic.summarizeMonth(janSnap, YearMonth.of(2027, 1), hourlyWage = 23.7)
        val janPlan =
            WorkStudyBalancePlanner.planMonth(
                snapshot = janSnap,
                summary = janSummary,
                carryIn = carryIn,
                policy = WorkStudyPolicy(),
            )
        assertIntervalsValid(janPlan.plannedEntries)
        assertEquals(janPlan.actualMinutes + 240, janPlan.totalReportableMinutes)
        assertEquals(0, janPlan.carryOutMinutes)
        assertTrue(janPlan.weeks.all { it.plannedMinutes <= 480 })
    }

    @Test
    fun chainedOverflowAcrossThreeMonthsAndRecordedCarryoverPreventsDoubleCounting() {
        // 10月 36h -> 结转 4h 到 11月
        // 11月 30h + 结转 4h = 34h -> 结转 2h 到 12月
        val oct =
            listOf(
                // 2026-10: w4(9/28-10/4), w5(10/5-10/11), w6(10/12-10/18), w7(10/19-10/25), w8(10/26-11/1)
                // Oct 1(Thu)=w4, Oct 2(Fri)=w4, Oct 5..28 = 36h
                shift("o-mon", dayOfWeek = 1, startPeriod = 5, endPeriod = 8, weeks = setOf(5, 6, 7, 8)),
                shift("o-wed", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(5, 6, 7, 8)),
                shift("o-thu", dayOfWeek = 4, startPeriod = 5, endPeriod = 8, weeks = setOf(4)),
            )
        val nov =
            listOf(
                // 2026-11: w9(11/2-11/8)..w12(11/23-11/29), w13(11/30)
                // 7 * 4h + 2h = 30h
                shift("n-mon", dayOfWeek = 1, startPeriod = 5, endPeriod = 8, weeks = setOf(9, 10, 11, 12)),
                shift("n-wed", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(9, 10, 11)),
                shift("n-fri", dayOfWeek = 5, startPeriod = 1, endPeriod = 2, weeks = setOf(12)),
            )
        val snap = Snapshot(semesters = listOf(sem), courses = oct + nov)
        val carryToDec =
            WorkStudyBalancePlanner.resolveCarryIn(
                snapshot = snap,
                targetMonth = YearMonth.of(2026, 12),
                recordedCarryovers = emptyList(),
                hourlyWage = 23.7,
            )
        assertEquals(120, carryToDec.sumOf { it.minutes })

        // 若手动记录 11月结转 0 分钟（已线下处理），必须覆写自动推演为 0，绝不重复累计
        val manualZero =
            WorkStudyCarryoverRecord(
                sourceMonth = "2026-11",
                targetMonth = "2026-12",
                minutes = 0,
                source = WorkStudyCarryoverSource.MANUAL,
            )
        val suppressed =
            WorkStudyBalancePlanner.resolveCarryIn(
                snapshot = snap,
                targetMonth = YearMonth.of(2026, 12),
                recordedCarryovers = listOf(manualZero),
                hourlyWage = 23.7,
            )
        assertTrue(suppressed.isEmpty())

        // 序列化往返一致
        val encoded = WorkStudyBalancePlanner.encodeCarryovers(listOf(manualZero))
        val decoded = WorkStudyBalancePlanner.decodeCarryovers(encoded)
        assertEquals(listOf(manualZero), decoded)
    }

    @Test
    fun lockedRemoteEntriesAreNeverOverwrittenEvenWhenOverWeeklyCap() {
        val courses =
            listOf(
                shift("c1", dayOfWeek = 2, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
                shift("c2", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
                shift("c3", dayOfWeek = 4, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
            )
        val snap = Snapshot(semesters = listOf(sem), courses = courses)
        val summary = WorkStudyLogic.summarizeMonth(snap, YearMonth.of(2026, 12), hourlyWage = 23.7)

        // 云端在 12/1、12/2 已提交共 9h（已超周上限 8h），本地 12/3 还有 4h 未提交
        val remote =
            listOf(
                WorkStudyTimesheetItem("r1", "j", "2026-12-01", listOf("14:00 - 18:30"), "well", 4.5),
                WorkStudyTimesheetItem("r2", "j", "2026-12-02", listOf("14:00 - 18:30"), "well", 4.5),
            )
        val plan = WorkStudyBalancePlanner.planMonth(snap, summary, remoteItems = remote, policy = WorkStudyPolicy())
        assertIntervalsValid(plan.plannedEntries)

        assertEquals(1, plan.lockedOverCapWeeks)
        // 绝不覆写云端已有日期
        assertTrue(plan.plannedEntries.none { it.workDate == "2026-12-01" || it.workDate == "2026-12-02" })
        // 本地 4h 被转移到了其他空周
        assertEquals(240, plan.plannedSubmitMinutes)
        assertTrue(plan.plannedEntries.none { it.workDate == "2026-12-03" })
    }

    @Test
    fun valleyFillAvoidsRegularClassTimes() {
        // 第13周 12/1 4h + 12/2 4h + 12/3 2h = 10h（削峰 2h）
        // 在第14周所有工作日 14:00-18:00 放满常规课程，填谷应自动避开 14:00-18:00！
        val shifts =
            listOf(
                shift("c1", dayOfWeek = 2, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
                shift("c2", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
                shift("c3", dayOfWeek = 4, startPeriod = 1, endPeriod = 2, weeks = setOf(13)),
            )
        val classes =
            (1..5).map { dow ->
                Course(
                    id = "cls-$dow",
                    semesterId = sem.id,
                    name = "高等数学",
                    dayOfWeek = dow,
                    startPeriod = 5,
                    endPeriod = 8,
                    weeks = (13..17).toSet(),
                    source = Source.IMPORT,
                    kind = EventKind.NORMAL,
                )
            }
        val snap = Snapshot(semesters = listOf(sem), courses = shifts + classes)
        val summary = WorkStudyLogic.summarizeMonth(snap, YearMonth.of(2026, 12), hourlyWage = 23.7)
        val plan = WorkStudyBalancePlanner.planMonth(snap, summary, policy = WorkStudyPolicy())
        assertIntervalsValid(plan.plannedEntries)

        val filled = plan.adjustments.filter { it.kind == WorkStudyAdjustmentKind.FILLED_FROM_WEEK }
        assertEquals(120, filled.sumOf { it.minutes })
        for (adj in filled) {
            val (sStr, eStr) = adj.timeRange!!.split(" - ")
            val s = LocalTime.parse(sStr.trim())
            val e = LocalTime.parse(eStr.trim())
            val overlapsAfternoonClass = s.isBefore(LocalTime.of(18, 0)) && e.isAfter(LocalTime.of(14, 0))
            assertFalse(overlapsAfternoonClass, "Filled slot ${adj.timeRange} collided with afternoon class")
            assertEquals(120L, Duration.between(s, e).toMinutes())
        }
    }

    @Test
    fun valleyFillNeverUsesPeriod8OrEveningStudy() {
        // 使用广工默认作息（1~7 节 08:30–12:00 / 13:50–16:15；第 8 节 16:30 起，10~12 节晚修 18:30–20:55）
        val gdutSem =
            Semester(
                id = "gdut",
                name = "2026秋",
                week1Monday = LocalDate.of(2026, 8, 31),
                totalWeeks = 20,
            )
        val shifts =
            listOf(
                Course(id = "s1", semesterId = gdutSem.id, name = "图书馆助理", dayOfWeek = 2, startPeriod = 5, endPeriod = 8, weeks = setOf(14), source = Source.IMPORT, kind = EventKind.SHIFT),
                Course(id = "s2", semesterId = gdutSem.id, name = "图书馆助理", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(14), source = Source.IMPORT, kind = EventKind.SHIFT),
                Course(id = "s3", semesterId = gdutSem.id, name = "图书馆助理", dayOfWeek = 4, startPeriod = 1, endPeriod = 4, weeks = setOf(14), source = Source.IMPORT, kind = EventKind.SHIFT),
            )
        // 占满所有 1~7 节常规课程，验证即使无空闲 1~7 节也不会溢出到第 8 节或晚修
        val fullDayClasses =
            (1..5).flatMap { dow ->
                listOf(
                    Course(id = "m-$dow", semesterId = gdutSem.id, name = "上午课", dayOfWeek = dow, startPeriod = 1, endPeriod = 4, weeks = (14..18).toSet(), source = Source.IMPORT, kind = EventKind.NORMAL),
                    Course(id = "a-$dow", semesterId = gdutSem.id, name = "下午课", dayOfWeek = dow, startPeriod = 5, endPeriod = 7, weeks = (14..18).toSet(), source = Source.IMPORT, kind = EventKind.NORMAL),
                )
            }
        val snap = Snapshot(semesters = listOf(gdutSem), courses = shifts + fullDayClasses)
        val summary = WorkStudyLogic.summarizeMonth(snap, YearMonth.of(2026, 12), hourlyWage = 23.7)
        val plan = WorkStudyBalancePlanner.planMonth(snap, summary, policy = WorkStudyPolicy())
        assertIntervalsValid(plan.plannedEntries)

        val filled = plan.adjustments.filter { it.kind == WorkStudyAdjustmentKind.FILLED_FROM_WEEK }
        assertTrue(filled.isNotEmpty())
        val period7End = LocalTime.of(16, 15)
        for (adj in filled) {
            val (sStr, eStr) = adj.timeRange!!.split(" - ")
            val s = LocalTime.parse(sStr.trim())
            val e = LocalTime.parse(eStr.trim())
            assertFalse(e.isAfter(period7End), "Filled slot ${adj.timeRange} exceeded period 7 end $period7End")
            assertFalse(s.isBefore(LocalTime.of(8, 30)), "Filled slot ${adj.timeRange} started before period 1")
        }
    }

    @Test
    fun partialMonthMaxDateKeepsOverflowInMonthInsteadOfFalseCarryOut() {
        // 第13周 12/1 4h + 12/2 4h + 12/3 2h = 10h，整月仅 10h（远低于 32h）
        // 截止日期 maxDate = 12/6（当周内）：当周内已满 8h，剩余 2h 必须记为 unplacedInMonth 而不是 carryOut!
        val courses =
            listOf(
                shift("c1", dayOfWeek = 2, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
                shift("c2", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
                shift("c3", dayOfWeek = 4, startPeriod = 1, endPeriod = 2, weeks = setOf(13)),
            )
        val snap = Snapshot(semesters = listOf(sem), courses = courses)
        val summary = WorkStudyLogic.summarizeMonth(snap, YearMonth.of(2026, 12), hourlyWage = 23.7)

        val plan =
            WorkStudyBalancePlanner.planMonth(
                snapshot = snap,
                summary = summary,
                policy = WorkStudyPolicy(),
                maxDate = LocalDate.of(2026, 12, 6),
            )
        assertEquals(8 * 60, plan.totalReportableMinutes)
        assertEquals(2 * 60, plan.unplacedInMonthMinutes)
        assertEquals(0, plan.carryOutMinutes)
    }

    @Test
    fun silentSyncGuardBlocksRawOverflowWhenBalancePolicyEnabled() {
        val base = Snapshot(semesters = listOf(sem))
        val after =
            base.copy(
                courses =
                    listOf(
                        shift("c1", dayOfWeek = 2, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
                        shift("c2", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
                        shift("c3", dayOfWeek = 4, startPeriod = 1, endPeriod = 2, weeks = setOf(13)),
                    ),
            )
        val delta = WorkStudyLogic.diffLocalShiftSnapshots(base, after)

        // 开启削峰填谷：当周 10h > 8h，静默同步不得盲推原始超额排班
        val blocked =
            WorkStudyLogic.planLocalToCloudSync(
                snapshot = after,
                month = YearMonth.of(2026, 12),
                delta = delta,
                remoteItems = emptyList(),
                hourlyWage = 23.7,
                today = LocalDate.of(2026, 12, 10),
                balancePolicy = WorkStudyPolicy(enabled = true),
            )
        assertTrue(blocked.toSubmit.isEmpty())

        // 有上月结转时也暂缓静默自动推送，等待用户在确认抽屉核对
        val blockedByCarryIn =
            WorkStudyLogic.planLocalToCloudSync(
                snapshot =
                    base.copy(
                        courses = listOf(shift("c-small", dayOfWeek = 4, startPeriod = 1, endPeriod = 2, weeks = setOf(13))),
                    ),
                month = YearMonth.of(2026, 12),
                delta = delta,
                remoteItems = emptyList(),
                hourlyWage = 23.7,
                today = LocalDate.of(2026, 12, 10),
                balancePolicy = WorkStudyPolicy(enabled = true),
                carryInMinutes = 120,
            )
        assertTrue(blockedByCarryIn.toSubmit.isEmpty())
    }

    @Test
    fun buildTimetablePreviewProducesReadOnlyDiffWithoutMutatingOriginalSnapshot() {
        // 第13周：12/1 4h + 12/2 4h + 12/3 2h = 10h（削峰 2h，填谷到第14周）
        val courses =
            listOf(
                shift("c1", dayOfWeek = 2, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
                shift("c2", dayOfWeek = 3, startPeriod = 5, endPeriod = 8, weeks = setOf(13)),
                shift("c3", dayOfWeek = 4, startPeriod = 1, endPeriod = 2, weeks = setOf(13)),
            )
        val snap = Snapshot(semesters = listOf(sem), courses = courses)
        val summary = WorkStudyLogic.summarizeMonth(snap, YearMonth.of(2026, 12), hourlyWage = 23.7)
        val plan = WorkStudyBalancePlanner.planMonth(snap, summary, policy = WorkStudyPolicy())
        val labels =
            WorkStudyPreviewLabels(
                shavedOutName = "Shaved",
                keptAfterShaveTemplate = "Kept (%sh)",
                valleyFillTemplate = "Fill (+%sh)",
                carryInTemplate = "Carry (+%sh)",
                fromMonthTemplate = " from %d",
                fromDateTemplate = " from %d/%d",
            )
        val preview = WorkStudyBalancePlanner.buildTimetablePreview(snap, summary, plan, labels)

        assertFalse(preview.isEmpty)
        // 原快照绝不被修改
        assertEquals(3, snap.courses.size)
        assertEquals(0, snap.exceptions.size)
        // 报告中包含新增填谷条目及削峰条目，且周次落在学期范围内
        assertTrue(preview.report.addedCount >= 1)
        assertTrue(preview.report.affectedWeeks.all { it in 1..sem.totalWeeks })
        assertTrue(preview.report.affectedWeeks.contains(13))
    }
}
