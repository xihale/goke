package app.goke.ui.components

import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.model.FocusMode
import app.goke.core.model.Freq
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckInMode
import app.goke.core.model.HabitCheckInStatus
import app.goke.core.model.HabitScheduleType
import app.goke.core.parcel.DeadlineSpec
import app.goke.core.parcel.ParcelRule
import app.goke.core.subscription.SubscriptionRefreshInterval
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class SheetDraftDirtyStateTest {
    @Test
    fun countdownDraftDirtyDetectsChangesAndIgnoresWhitespaceOnly() {
        val baseDate = LocalDate.of(2026, 6, 1)
        assertFalse(
            isCountdownDraftDirty(
                title = "  期末考试 ",
                targetDate = baseDate,
                category = "考试",
                colorIndex = 4,
                note = "",
                pinned = false,
                initialTitle = "期末考试",
                initialTargetDate = baseDate,
                initialCategory = "考试",
                initialColorIndex = 4,
                initialNote = "",
                initialPinned = false,
            ),
        )
        assertTrue(
            isCountdownDraftDirty(
                title = "期末考试",
                targetDate = baseDate.plusDays(1),
                category = "考试",
                colorIndex = 4,
                note = "",
                pinned = false,
                initialTitle = "期末考试",
                initialTargetDate = baseDate,
                initialCategory = "考试",
                initialColorIndex = 4,
                initialNote = "",
                initialPinned = false,
            ),
        )
        assertTrue(
            isCountdownDraftDirty(
                title = "期末考试",
                targetDate = baseDate,
                category = "考试",
                colorIndex = 4,
                note = "",
                pinned = true,
                initialTitle = "期末考试",
                initialTargetDate = baseDate,
                initialCategory = "考试",
                initialColorIndex = 4,
                initialNote = "",
                initialPinned = false,
            ),
        )
    }

    @Test
    fun examEventDraftDirtyDetectsFieldChanges() {
        val baseDate = LocalDate.of(2026, 6, 15)
        val start = LocalTime.of(9, 0)
        val end = LocalTime.of(11, 0)
        assertFalse(
            isExamEventDraftDirty(
                title = "",
                date = baseDate,
                startTime = start,
                endTime = end,
                location = "",
                note = "",
                initialTitle = "",
                initialDate = baseDate,
                initialStartTime = start,
                initialEndTime = end,
                initialLocation = "",
                initialNote = "",
            ),
        )
        assertTrue(
            isExamEventDraftDirty(
                title = "高等数学",
                date = baseDate,
                startTime = start,
                endTime = end,
                location = "",
                note = "",
                initialTitle = "",
                initialDate = baseDate,
                initialStartTime = start,
                initialEndTime = end,
                initialLocation = "",
                initialNote = "",
            ),
        )
        assertTrue(
            isExamEventDraftDirty(
                title = "",
                date = baseDate,
                startTime = start,
                endTime = LocalTime.of(11, 30),
                location = "",
                note = "",
                initialTitle = "",
                initialDate = baseDate,
                initialStartTime = start,
                initialEndTime = end,
                initialLocation = "",
                initialNote = "",
            ),
        )
    }

    @Test
    fun subscriptionDraftDirtyDetectsChanges() {
        assertFalse(
            isSubscriptionDraftDirty(
                url = "https://example.com/cal.ics",
                title = "校历",
                colorIndex = 2,
                interval = SubscriptionRefreshInterval.HOURS_12,
                allowInsecureHttp = false,
                initialUrl = "https://example.com/cal.ics",
                initialTitle = "校历",
                initialColorIndex = 2,
                initialInterval = SubscriptionRefreshInterval.HOURS_12,
                initialAllowInsecureHttp = false,
            ),
        )
        assertTrue(
            isSubscriptionDraftDirty(
                url = "http://example.com/cal.ics",
                title = "校历",
                colorIndex = 2,
                interval = SubscriptionRefreshInterval.HOURS_12,
                allowInsecureHttp = true,
                initialUrl = "http://example.com/cal.ics",
                initialTitle = "校历",
                initialColorIndex = 2,
                initialInterval = SubscriptionRefreshInterval.HOURS_12,
                initialAllowInsecureHttp = false,
            ),
        )
    }

    @Test
    fun parcelRuleAndNoiseWordsDraftDirty() {
        val initialRule = ParcelRule(id = "r1", name = "菜鸟", template = "取件码{code}")
        assertFalse(isParcelRuleDraftDirty(initialRule, "", initialRule, ""))
        assertTrue(
            isParcelRuleDraftDirty(
                rule = initialRule.copy(deadline = DeadlineSpec.Const(24)),
                sample = "",
                initialRule = initialRule,
                initialSample = "",
            ),
        )
        assertTrue(isParcelRuleDraftDirty(initialRule, "您的取件码1234", initialRule, ""))

        assertFalse(isNoiseWordsDraftDirty("验证码，广告", "验证码，广告"))
        assertTrue(isNoiseWordsDraftDirty("验证码，广告，推广", "验证码，广告"))
    }

    @Test
    fun repairProfileDraftDirtyTreatsBackfilledBaselineAsClean() {
        val backfilled =
            RepairProfileFormSnapshot(
                presetLabel = "",
                schoolId = "s1",
                schoolName = "东校区",
                buildingId = "b1",
                buildingName = "1栋",
                address = "402",
                phone = "13800000000",
                acBrand = "格力",
            )
        assertFalse(isRepairProfileDraftDirty(current = backfilled, baseline = backfilled))
        assertTrue(
            isRepairProfileDraftDirty(
                current = backfilled.copy(address = "403"),
                baseline = backfilled,
            ),
        )
    }

    @Test
    fun repairQuickSubmitDirtyTracksPhotosAndIgnoresSeedMatch() {
        assertFalse(
            isRepairQuickSubmitDirty(
                selectedFaultId = "f1",
                baselineFaultId = "f1",
                acBrand = "格力",
                baselineAcBrand = "格力",
                content = "",
                onTime = "",
                uploadedPhotoCount = 0,
            ),
        )
        assertTrue(
            isRepairQuickSubmitDirty(
                selectedFaultId = "f1",
                baselineFaultId = "f1",
                acBrand = "格力",
                baselineAcBrand = "格力",
                content = "",
                onTime = "",
                uploadedPhotoCount = 1,
            ),
        )
        assertTrue(
            isRepairQuickSubmitDirty(
                selectedFaultId = "f2",
                baselineFaultId = "f1",
                acBrand = "格力",
                baselineAcBrand = "格力",
                content = "",
                onTime = "",
                uploadedPhotoCount = 0,
            ),
        )
        assertFalse(
            isRepairQuickSubmitDirty(
                selectedFaultId = "f2",
                baselineFaultId = "f1",
                acBrand = "格力",
                baselineAcBrand = "格力",
                content = "漏水",
                onTime = "",
                uploadedPhotoCount = 2,
                submitting = true,
            ),
        )
    }

    @Test
    fun feedbackDraftDirtyGuardsOnlyBeforeSubmitWithNonBlankNote() {
        assertFalse(isFeedbackDraftDirty(submittedCode = null, note = ""))
        assertFalse(isFeedbackDraftDirty(submittedCode = null, note = "   "))
        assertTrue(isFeedbackDraftDirty(submittedCode = null, note = "遇到一个小问题"))
        assertFalse(isFeedbackDraftDirty(submittedCode = "AB12CD34", note = "遇到一个小问题"))
    }

    @Test
    fun hypotheticalCourseDraftDirtyDetectsChanges() {
        assertFalse(isHypotheticalCourseDraftDirty("", "", "", "", "", ""))
        assertTrue(isHypotheticalCourseDraftDirty("大学物理", "", "", "", "", ""))
        assertTrue(isHypotheticalCourseDraftDirty("大学物理", "3.5", "90", "大学物理", "3", "90"))
    }

    @Test
    fun evaluationDraftDirtyGuardsOnlyLoadedNonSubmittingDivergence() {
        val preset = mapOf("q1" to "a", "q2" to "a")
        assertFalse(
            isEvaluationDraftDirty(
                hasForm = false,
                submitting = false,
                answers = mapOf("q1" to "b"),
                initialAnswers = preset,
                requireImpression = true,
                impressionScore = 80,
                initialImpressionScore = 95,
                comment = "很好",
                scoreReason = "",
            ),
        )
        assertFalse(
            isEvaluationDraftDirty(
                hasForm = true,
                submitting = false,
                answers = preset,
                initialAnswers = preset,
                requireImpression = true,
                impressionScore = 95,
                initialImpressionScore = 95,
                comment = "",
                scoreReason = "",
            ),
        )
        assertTrue(
            isEvaluationDraftDirty(
                hasForm = true,
                submitting = false,
                answers = mapOf("q1" to "b", "q2" to "a"),
                initialAnswers = preset,
                requireImpression = true,
                impressionScore = 95,
                initialImpressionScore = 95,
                comment = "",
                scoreReason = "",
            ),
        )
        assertTrue(
            isEvaluationDraftDirty(
                hasForm = true,
                submitting = false,
                answers = preset,
                initialAnswers = preset,
                requireImpression = true,
                impressionScore = 88,
                initialImpressionScore = 95,
                comment = "",
                scoreReason = "",
            ),
        )
        assertFalse(
            isEvaluationDraftDirty(
                hasForm = true,
                submitting = true,
                answers = mapOf("q1" to "b", "q2" to "a"),
                initialAnswers = preset,
                requireImpression = true,
                impressionScore = 88,
                initialImpressionScore = 95,
                comment = "很好",
                scoreReason = "原因",
            ),
        )
    }

    @Test
    fun dayOverrideDraftDirtyDetectsChangesAndPostApplyReset() {
        val d1 = LocalDate.of(2026, 10, 1)
        val d2 = d1.plusDays(3)
        val initial =
            DayOverrideFormSnapshot(
                mode = DayScheduleOverrideMode.MOVE,
                sourceDate = d1,
                targetDate = d2,
                label = "",
                includeExamsAndShifts = false,
            )
        assertFalse(isDayOverrideDraftDirty(initial, initial))
        assertTrue(isDayOverrideDraftDirty(initial.copy(label = "国庆调课"), initial))
        assertTrue(isDayOverrideDraftDirty(initial.copy(mode = DayScheduleOverrideMode.CANCEL), initial))

        val postApplyBaseline = initial.copy(sourceDate = d1.plusDays(1), label = "")
        assertFalse(isDayOverrideDraftDirty(postApplyBaseline, postApplyBaseline))
        assertTrue(isDayOverrideDraftDirty(postApplyBaseline.copy(includeExamsAndShifts = true), postApplyBaseline))
    }

    @Test
    fun habitEditDraftDirtyDetectsChangesAndIgnoresWhitespaceAndIrrelevantFields() {
        val baseline =
            HabitEditFormSnapshot(
                name = "背单词",
                note = "每天早起",
                colorIndex = 1,
                mode = HabitCheckInMode.COMPLETE_ALL,
                targetText = "20",
                incrementText = "5",
                unit = "词",
                scheduleType = HabitScheduleType.DAILY,
                weekdays = setOf(1, 2, 3, 4, 5),
                weeklyTargetDays = 5,
                reminderTimes = listOf(LocalTime.of(8, 0), LocalTime.of(21, 0)),
                archived = false,
            )

        assertFalse(isHabitEditDraftDirty(baseline, baseline))
        assertFalse(
            isHabitEditDraftDirty(
                baseline.copy(
                    name = "  背单词  ",
                    note = " 每天早起 ",
                    targetText = "99",
                    incrementText = "10",
                    unit = "页",
                    weekdays = setOf(1, 3, 5),
                    weeklyTargetDays = 3,
                    reminderTimes = listOf(LocalTime.of(21, 0), LocalTime.of(8, 0), LocalTime.of(8, 0)),
                ),
                baseline,
            ),
        )
        assertTrue(isHabitEditDraftDirty(baseline.copy(name = "阅读"), baseline))
        assertTrue(isHabitEditDraftDirty(baseline.copy(note = "睡前阅读"), baseline))
        assertTrue(isHabitEditDraftDirty(baseline.copy(colorIndex = 3), baseline))
        assertTrue(isHabitEditDraftDirty(baseline.copy(mode = HabitCheckInMode.MANUAL), baseline))
        assertTrue(isHabitEditDraftDirty(baseline.copy(scheduleType = HabitScheduleType.WEEKDAYS), baseline))
        assertTrue(isHabitEditDraftDirty(baseline.copy(reminderTimes = listOf(LocalTime.of(8, 0))), baseline))
        assertTrue(isHabitEditDraftDirty(baseline.copy(archived = true), baseline))

        val manualBaseline = baseline.copy(mode = HabitCheckInMode.MANUAL)
        assertFalse(
            isHabitEditDraftDirty(
                manualBaseline.copy(unit = " 词 ", targetText = " 20 ", incrementText = "12"),
                manualBaseline,
            ),
        )
        assertTrue(isHabitEditDraftDirty(manualBaseline.copy(targetText = "30"), manualBaseline))
        assertTrue(isHabitEditDraftDirty(manualBaseline.copy(unit = "页"), manualBaseline))

        val autoIncBaseline = baseline.copy(mode = HabitCheckInMode.AUTO_INCREMENT)
        assertTrue(isHabitEditDraftDirty(autoIncBaseline.copy(incrementText = "10"), autoIncBaseline))

        val weekdaysBaseline = baseline.copy(scheduleType = HabitScheduleType.WEEKDAYS)
        assertTrue(isHabitEditDraftDirty(weekdaysBaseline.copy(weekdays = setOf(1, 2, 3)), weekdaysBaseline))

        val weeklyBaseline = baseline.copy(scheduleType = HabitScheduleType.WEEKLY_COUNT)
        assertTrue(isHabitEditDraftDirty(weeklyBaseline.copy(weeklyTargetDays = 4), weeklyBaseline))
    }

    @Test
    fun habitCheckInDraftDirtyTracksStatusAmountAndNote() {
        assertFalse(
            isHabitCheckInDraftDirty(
                status = HabitCheckInStatus.COMPLETED,
                amountText = "20",
                note = "  ",
                showAmountField = true,
                initialStatus = HabitCheckInStatus.COMPLETED,
                initialAmountText = "20",
                initialNote = "",
            ),
        )
        assertFalse(
            isHabitCheckInDraftDirty(
                status = HabitCheckInStatus.COMPLETED,
                amountText = "10",
                note = "",
                showAmountField = false,
                initialStatus = HabitCheckInStatus.COMPLETED,
                initialAmountText = "20",
                initialNote = "",
            ),
        )
        assertTrue(
            isHabitCheckInDraftDirty(
                status = HabitCheckInStatus.PARTIAL,
                amountText = "20",
                note = "",
                showAmountField = true,
                initialStatus = HabitCheckInStatus.COMPLETED,
                initialAmountText = "20",
                initialNote = "",
            ),
        )
        assertTrue(
            isHabitCheckInDraftDirty(
                status = HabitCheckInStatus.COMPLETED,
                amountText = "15",
                note = "",
                showAmountField = true,
                initialStatus = HabitCheckInStatus.COMPLETED,
                initialAmountText = "20",
                initialNote = "",
            ),
        )
        assertTrue(
            isHabitCheckInDraftDirty(
                status = HabitCheckInStatus.COMPLETED,
                amountText = "20",
                note = "状态不错",
                showAmountField = true,
                initialStatus = HabitCheckInStatus.COMPLETED,
                initialAmountText = "20",
                initialNote = "",
            ),
        )
    }

    @Test
    fun habitCheckInPartialSupportPrefillValidationAndDirtyState() {
        val binaryHabit = Habit(id = "h-bin", name = "早起", checkInMode = HabitCheckInMode.COMPLETE_ALL, targetAmount = 1)
        val targetOneManual = Habit(id = "h-one", name = "练琴", checkInMode = HabitCheckInMode.MANUAL, targetAmount = 1)
        val manualHabit = Habit(id = "h-man", name = "阅读", checkInMode = HabitCheckInMode.MANUAL, targetAmount = 20, unit = "页")
        val autoIncHabit =
            Habit(
                id = "h-auto",
                name = "喝水",
                checkInMode = HabitCheckInMode.AUTO_INCREMENT,
                targetAmount = 2000,
                incrementAmount = 500,
                unit = "ml",
            )

        assertFalse(supportsPartialCheckIn(binaryHabit))
        assertFalse(supportsPartialCheckIn(targetOneManual))
        assertTrue(supportsPartialCheckIn(manualHabit))
        assertTrue(supportsPartialCheckIn(autoIncHabit))

        // Selecting PARTIAL prefills a valid amount strictly between 0 and target when current >= target
        assertEquals("10", adjustedAmountForStatusChange(manualHabit, HabitCheckInStatus.PARTIAL, "20", "20"))
        assertEquals("500", adjustedAmountForStatusChange(autoIncHabit, HabitCheckInStatus.PARTIAL, "2000", "2000"))
        // Existing valid partial value is preserved
        assertEquals("7", adjustedAmountForStatusChange(manualHabit, HabitCheckInStatus.PARTIAL, "7", "20"))

        // Switching back to COMPLETED restores initialAmountText (>= target) so dirty state returns to false
        val afterPartial = adjustedAmountForStatusChange(manualHabit, HabitCheckInStatus.PARTIAL, "20", "20")
        assertTrue(
            isHabitCheckInDraftDirty(
                status = HabitCheckInStatus.PARTIAL,
                amountText = afterPartial,
                note = "",
                showAmountField = true,
                initialStatus = HabitCheckInStatus.COMPLETED,
                initialAmountText = "20",
                initialNote = "",
            ),
        )
        val afterBackToCompleted = adjustedAmountForStatusChange(manualHabit, HabitCheckInStatus.COMPLETED, afterPartial, "20")
        assertEquals("20", afterBackToCompleted)
        assertFalse(
            isHabitCheckInDraftDirty(
                status = HabitCheckInStatus.COMPLETED,
                amountText = afterBackToCompleted,
                note = "",
                showAmountField = true,
                initialStatus = HabitCheckInStatus.COMPLETED,
                initialAmountText = "20",
                initialNote = "",
            ),
        )

        // Partial amount validation requires 0 < amount < effectiveTarget
        assertFalse(isHabitCheckInPartialAmountValid(manualHabit, HabitCheckInStatus.PARTIAL, ""))
        assertFalse(isHabitCheckInPartialAmountValid(manualHabit, HabitCheckInStatus.PARTIAL, "0"))
        assertFalse(isHabitCheckInPartialAmountValid(manualHabit, HabitCheckInStatus.PARTIAL, "20"))
        assertFalse(isHabitCheckInPartialAmountValid(manualHabit, HabitCheckInStatus.PARTIAL, "25"))
        assertTrue(isHabitCheckInPartialAmountValid(manualHabit, HabitCheckInStatus.PARTIAL, "1"))
        assertTrue(isHabitCheckInPartialAmountValid(manualHabit, HabitCheckInStatus.PARTIAL, "19"))
        assertTrue(isHabitCheckInPartialAmountValid(manualHabit, HabitCheckInStatus.COMPLETED, "20"))
        assertFalse(isHabitCheckInPartialAmountValid(binaryHabit, HabitCheckInStatus.PARTIAL, "1"))
    }

    @Test
    fun focusSessionDraftDirtyDetectsEditsAndRespectsAutoStartTime() {
        val baseline =
            FocusSessionFormSnapshot(
                taskId = "t1",
                courseId = "c1",
                mode = FocusMode.POMODORO,
                date = LocalDate.of(2026, 6, 1),
                startTime = LocalTime.of(14, 0),
                durationText = "25",
                note = "复习第三章",
            )

        assertFalse(isFocusSessionDraftDirty(baseline, baseline))
        assertFalse(
            isFocusSessionDraftDirty(
                current = baseline.copy(durationText = " 25 ", note = "  复习第三章  "),
                baseline = baseline,
            ),
        )
        // Auto-recalculated start time on a new session does not trigger false dirty state
        assertFalse(
            isFocusSessionDraftDirty(
                current =
                    baseline.copy(
                        date = LocalDate.of(2026, 6, 2),
                        startTime = LocalTime.of(14, 1),
                    ),
                baseline = baseline,
                compareStartDateTime = false,
            ),
        )
        // Manual edit to date or start time triggers dirty state
        assertTrue(
            isFocusSessionDraftDirty(
                current = baseline.copy(date = LocalDate.of(2026, 6, 2)),
                baseline = baseline,
                compareStartDateTime = true,
            ),
        )
        assertTrue(
            isFocusSessionDraftDirty(
                current = baseline.copy(startTime = LocalTime.of(14, 30)),
                baseline = baseline,
                compareStartDateTime = true,
            ),
        )
        assertTrue(isFocusSessionDraftDirty(baseline.copy(taskId = "t2"), baseline))
        assertTrue(isFocusSessionDraftDirty(baseline.copy(courseId = null), baseline))
        assertTrue(isFocusSessionDraftDirty(baseline.copy(mode = FocusMode.STOPWATCH), baseline))
        assertTrue(isFocusSessionDraftDirty(baseline.copy(durationText = "45"), baseline))
        assertTrue(isFocusSessionDraftDirty(baseline.copy(note = "完成习题"), baseline))
    }

    @Test
    fun createTimetableDraftDirtyDetectsChangesAndIgnoresWhitespaceOnly() {
        val baseline =
            CreateTimetableFormSnapshot(
                name = "",
                week1 = LocalDate.of(2026, 9, 7),
                totalWeeks = 20,
                isReference = true,
                accentColorIndex = null,
                weekendOverride = null,
            )

        assertFalse(isCreateTimetableDraftDirty(baseline, baseline))
        assertFalse(isCreateTimetableDraftDirty(baseline.copy(name = "   "), baseline))
        assertTrue(isCreateTimetableDraftDirty(baseline.copy(name = "2026 秋季学期"), baseline))
        assertTrue(isCreateTimetableDraftDirty(baseline.copy(week1 = LocalDate.of(2026, 9, 14)), baseline))
        assertTrue(isCreateTimetableDraftDirty(baseline.copy(totalWeeks = 18), baseline))
        assertTrue(isCreateTimetableDraftDirty(baseline.copy(isReference = false), baseline))
        assertTrue(isCreateTimetableDraftDirty(baseline.copy(accentColorIndex = 3), baseline))
        assertTrue(isCreateTimetableDraftDirty(baseline.copy(weekendOverride = true), baseline))
    }

    @Test
    fun slotEditorDraftDirtyDetectsChangesAndIgnoresWhitespaceOnly() {
        val baseline =
            SlotEditorFormSnapshot(
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                room = "教1-201",
                teacher = null,
                startTime = null,
                endTime = null,
            )

        assertFalse(isSlotEditorDraftDirty(baseline, baseline))
        assertFalse(
            isSlotEditorDraftDirty(
                current = baseline.copy(room = "  教1-201 ", teacher = "   "),
                baseline = baseline,
            ),
        )
        assertTrue(isSlotEditorDraftDirty(baseline.copy(dayOfWeek = 3), baseline))
        assertTrue(isSlotEditorDraftDirty(baseline.copy(startPeriod = 3, endPeriod = 4), baseline))
        assertTrue(isSlotEditorDraftDirty(baseline.copy(weeks = (1..8).toSet()), baseline))
        assertTrue(isSlotEditorDraftDirty(baseline.copy(room = "教2-301"), baseline))
        assertTrue(isSlotEditorDraftDirty(baseline.copy(teacher = "张老师"), baseline))
        assertTrue(
            isSlotEditorDraftDirty(
                current = baseline.copy(startTime = LocalTime.of(8, 30), endTime = LocalTime.of(10, 5)),
                baseline = baseline,
            ),
        )
    }

    @Test
    fun whenPanelDraftDirtyDetectsScheduleReminderAndRecurrenceChanges() {
        val baseDate = LocalDate.of(2026, 10, 12)
        val baseline =
            WhenPanelFormSnapshot(
                date = baseDate,
                datePicked = false,
                startMin = -1,
                minutes = null,
                remindMinutesList = emptyList(),
                remindPersistent = false,
                freq = null,
                interval = 1,
                until = null,
                byDays = emptySet(),
                byMonths = emptySet(),
            )

        assertFalse(isWhenPanelDraftDirty(baseline, baseline))
        // Irrelevant sub-fields (duration when startMin < 0, persistent when remind list empty, recurrence details when freq == null)
        assertFalse(
            isWhenPanelDraftDirty(
                current =
                    baseline.copy(
                        minutes = 60,
                        remindPersistent = true,
                        interval = 2,
                        until = baseDate.plusWeeks(2),
                        byDays = setOf(1, 3),
                        byMonths = setOf(10),
                    ),
                baseline = baseline,
            ),
        )
        assertTrue(isWhenPanelDraftDirty(baseline.copy(datePicked = true), baseline))
        assertTrue(isWhenPanelDraftDirty(baseline.copy(date = baseDate.plusDays(1)), baseline))
        assertTrue(isWhenPanelDraftDirty(baseline.copy(startMin = 9 * 60), baseline))

        val timedBaseline = baseline.copy(datePicked = true, startMin = 9 * 60, minutes = 60)
        assertTrue(isWhenPanelDraftDirty(timedBaseline.copy(minutes = 90), timedBaseline))
        assertTrue(isWhenPanelDraftDirty(timedBaseline.copy(minutes = null), timedBaseline))

        val remindBaseline = timedBaseline.copy(remindMinutesList = listOf(15, 5), remindPersistent = false)
        assertFalse(
            isWhenPanelDraftDirty(
                current = remindBaseline.copy(remindMinutesList = listOf(5, 15, 5)),
                baseline = remindBaseline,
            ),
        )
        assertTrue(isWhenPanelDraftDirty(remindBaseline.copy(remindMinutesList = listOf(15)), remindBaseline))
        assertTrue(isWhenPanelDraftDirty(remindBaseline.copy(remindPersistent = true), remindBaseline))

        val weeklyBaseline =
            timedBaseline.copy(
                freq = Freq.WEEKLY,
                interval = 1,
                until = baseDate.plusWeeks(4),
                byDays = setOf(1, 3),
            )
        assertFalse(isWhenPanelDraftDirty(weeklyBaseline.copy(byMonths = setOf(10)), weeklyBaseline))
        assertTrue(isWhenPanelDraftDirty(weeklyBaseline.copy(freq = Freq.DAILY), weeklyBaseline))
        assertTrue(isWhenPanelDraftDirty(weeklyBaseline.copy(interval = 2), weeklyBaseline))
        assertTrue(isWhenPanelDraftDirty(weeklyBaseline.copy(until = baseDate.plusWeeks(8)), weeklyBaseline))
        assertTrue(isWhenPanelDraftDirty(weeklyBaseline.copy(byDays = setOf(1, 3, 5)), weeklyBaseline))

        val yearlyBaseline = weeklyBaseline.copy(freq = Freq.YEARLY, byMonths = setOf(10))
        assertTrue(isWhenPanelDraftDirty(yearlyBaseline.copy(byMonths = setOf(10, 11)), yearlyBaseline))
    }
}
