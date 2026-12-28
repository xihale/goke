package app.goke.ui.components

import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.parcel.DeadlineSpec
import app.goke.core.parcel.ParcelRule
import app.goke.core.subscription.SubscriptionRefreshInterval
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
}
