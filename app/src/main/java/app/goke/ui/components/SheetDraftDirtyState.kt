package app.goke.ui.components

import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.parcel.ParcelRule
import app.goke.core.subscription.SubscriptionRefreshInterval
import java.time.LocalDate
import java.time.LocalTime

internal fun isCountdownDraftDirty(
    title: String,
    targetDate: LocalDate,
    category: String,
    colorIndex: Int,
    note: String,
    pinned: Boolean,
    initialTitle: String,
    initialTargetDate: LocalDate,
    initialCategory: String,
    initialColorIndex: Int,
    initialNote: String,
    initialPinned: Boolean,
): Boolean =
    title.trim() != initialTitle.trim() ||
        targetDate != initialTargetDate ||
        category.trim() != initialCategory.trim() ||
        colorIndex != initialColorIndex ||
        note.trim() != initialNote.trim() ||
        pinned != initialPinned

internal fun isExamEventDraftDirty(
    title: String,
    date: LocalDate,
    startTime: LocalTime,
    endTime: LocalTime,
    location: String,
    note: String,
    initialTitle: String,
    initialDate: LocalDate,
    initialStartTime: LocalTime,
    initialEndTime: LocalTime,
    initialLocation: String,
    initialNote: String,
): Boolean =
    title.trim() != initialTitle.trim() ||
        date != initialDate ||
        startTime != initialStartTime ||
        endTime != initialEndTime ||
        location.trim() != initialLocation.trim() ||
        note.trim() != initialNote.trim()

internal fun isSubscriptionDraftDirty(
    url: String,
    title: String,
    colorIndex: Int,
    interval: SubscriptionRefreshInterval,
    allowInsecureHttp: Boolean,
    initialUrl: String,
    initialTitle: String,
    initialColorIndex: Int,
    initialInterval: SubscriptionRefreshInterval,
    initialAllowInsecureHttp: Boolean,
): Boolean =
    url.trim() != initialUrl.trim() ||
        title.trim() != initialTitle.trim() ||
        colorIndex != initialColorIndex ||
        interval != initialInterval ||
        allowInsecureHttp != initialAllowInsecureHttp

internal fun isParcelRuleDraftDirty(
    rule: ParcelRule,
    sample: String,
    initialRule: ParcelRule,
    initialSample: String,
): Boolean = rule != initialRule || sample.trim() != initialSample.trim()

internal fun isNoiseWordsDraftDirty(
    text: String,
    initialText: String,
): Boolean = text.trim() != initialText.trim()

internal data class RepairProfileFormSnapshot(
    val presetLabel: String = "",
    val schoolId: String = "",
    val schoolName: String = "",
    val buildingId: String = "",
    val buildingName: String = "",
    val address: String = "",
    val phone: String = "",
    val acBrand: String = "",
)

internal fun isRepairProfileDraftDirty(
    current: RepairProfileFormSnapshot,
    baseline: RepairProfileFormSnapshot,
): Boolean =
    current.presetLabel.trim() != baseline.presetLabel.trim() ||
        current.schoolId != baseline.schoolId ||
        current.schoolName != baseline.schoolName ||
        current.buildingId != baseline.buildingId ||
        current.buildingName != baseline.buildingName ||
        current.address.trim() != baseline.address.trim() ||
        current.phone.trim() != baseline.phone.trim() ||
        current.acBrand != baseline.acBrand

internal fun isRepairQuickSubmitDirty(
    selectedFaultId: String,
    baselineFaultId: String,
    acBrand: String,
    baselineAcBrand: String,
    content: String,
    onTime: String,
    uploadedPhotoCount: Int,
    uploadingPhoto: Boolean = false,
    submitting: Boolean = false,
): Boolean =
    !submitting &&
        (
            selectedFaultId != baselineFaultId ||
                acBrand != baselineAcBrand ||
                content.isNotBlank() ||
                onTime.isNotBlank() ||
                uploadedPhotoCount > 0 ||
                uploadingPhoto
        )

internal fun isFeedbackDraftDirty(
    submittedCode: String?,
    note: String,
): Boolean = submittedCode == null && note.isNotBlank()

internal fun isHypotheticalCourseDraftDirty(
    name: String,
    creditText: String,
    scoreText: String,
    initialName: String,
    initialCreditText: String,
    initialScoreText: String,
): Boolean =
    name.trim() != initialName.trim() ||
        creditText.trim() != initialCreditText.trim() ||
        scoreText.trim() != initialScoreText.trim()

internal fun isEvaluationDraftDirty(
    hasForm: Boolean,
    submitting: Boolean,
    answers: Map<String, String>,
    initialAnswers: Map<String, String>,
    requireImpression: Boolean,
    impressionScore: Int,
    initialImpressionScore: Int,
    comment: String,
    scoreReason: String,
): Boolean =
    hasForm &&
        !submitting &&
        (
            answers != initialAnswers ||
                (requireImpression && impressionScore != initialImpressionScore) ||
                comment.isNotBlank() ||
                scoreReason.isNotBlank()
        )

internal data class DayOverrideFormSnapshot(
    val mode: DayScheduleOverrideMode,
    val sourceDate: LocalDate,
    val targetDate: LocalDate,
    val label: String,
    val includeExamsAndShifts: Boolean,
)

internal fun isDayOverrideDraftDirty(
    current: DayOverrideFormSnapshot,
    baseline: DayOverrideFormSnapshot,
): Boolean =
    current.mode != baseline.mode ||
        current.sourceDate != baseline.sourceDate ||
        (current.mode == DayScheduleOverrideMode.MOVE && current.targetDate != baseline.targetDate) ||
        current.label.trim() != baseline.label.trim() ||
        current.includeExamsAndShifts != baseline.includeExamsAndShifts
