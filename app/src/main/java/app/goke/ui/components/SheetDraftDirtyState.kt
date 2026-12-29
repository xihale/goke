package app.goke.ui.components

import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.model.FocusMode
import app.goke.core.model.Freq
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckInMode
import app.goke.core.model.HabitCheckInStatus
import app.goke.core.model.HabitScheduleType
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

internal data class HabitEditFormSnapshot(
    val name: String,
    val note: String,
    val colorIndex: Int,
    val mode: HabitCheckInMode,
    val targetText: String,
    val incrementText: String,
    val unit: String,
    val scheduleType: HabitScheduleType,
    val weekdays: Set<Int>,
    val weeklyTargetDays: Int,
    val reminderTimes: List<LocalTime>,
    val archived: Boolean,
)

internal fun isHabitEditDraftDirty(
    current: HabitEditFormSnapshot,
    baseline: HabitEditFormSnapshot,
): Boolean =
    current.name.trim() != baseline.name.trim() ||
        current.note.trim() != baseline.note.trim() ||
        current.colorIndex != baseline.colorIndex ||
        current.mode != baseline.mode ||
        (
            current.mode != HabitCheckInMode.COMPLETE_ALL &&
                (
                    current.targetText.trim() != baseline.targetText.trim() ||
                        current.unit.trim() != baseline.unit.trim()
                )
        ) ||
        (
            current.mode == HabitCheckInMode.AUTO_INCREMENT &&
                current.incrementText.trim() != baseline.incrementText.trim()
        ) ||
        current.scheduleType != baseline.scheduleType ||
        (current.scheduleType == HabitScheduleType.WEEKDAYS && current.weekdays != baseline.weekdays) ||
        (current.scheduleType == HabitScheduleType.WEEKLY_COUNT && current.weeklyTargetDays != baseline.weeklyTargetDays) ||
        current.reminderTimes.distinct().sorted() != baseline.reminderTimes.distinct().sorted() ||
        current.archived != baseline.archived

internal fun supportsPartialCheckIn(habit: Habit): Boolean = habit.checkInMode != HabitCheckInMode.COMPLETE_ALL && habit.effectiveTarget > 1

internal fun suggestedPartialAmount(
    habit: Habit,
    currentAmountText: String,
    initialAmountText: String = "",
): Int {
    val target = habit.effectiveTarget
    val maxPartial = (target - 1).coerceAtLeast(1)
    val current = currentAmountText.trim().toIntOrNull()
    if (current != null && current in 1 until target) return current
    val initial = initialAmountText.trim().toIntOrNull()
    if (initial != null && initial in 1 until target) return initial
    if (habit.checkInMode == HabitCheckInMode.AUTO_INCREMENT && habit.effectiveIncrement in 1 until target) {
        return habit.effectiveIncrement
    }
    return (target / 2).coerceIn(1, maxPartial)
}

internal fun adjustedAmountForStatusChange(
    habit: Habit,
    targetStatus: HabitCheckInStatus,
    currentAmountText: String,
    initialAmountText: String,
): String {
    if (habit.checkInMode == HabitCheckInMode.COMPLETE_ALL) return currentAmountText
    val target = habit.effectiveTarget
    return when (targetStatus) {
        HabitCheckInStatus.PARTIAL -> {
            if (!supportsPartialCheckIn(habit)) {
                currentAmountText
            } else {
                suggestedPartialAmount(habit, currentAmountText, initialAmountText).toString()
            }
        }

        HabitCheckInStatus.COMPLETED -> {
            val current = currentAmountText.trim().toIntOrNull()
            if (current != null && current >= target) {
                currentAmountText
            } else {
                val initial = initialAmountText.trim().toIntOrNull()
                if (initial != null && initial >= target) {
                    initialAmountText
                } else {
                    target.toString()
                }
            }
        }

        HabitCheckInStatus.SKIPPED, HabitCheckInStatus.UNACHIEVED -> {
            currentAmountText
        }
    }
}

internal fun isHabitCheckInPartialAmountValid(
    habit: Habit,
    status: HabitCheckInStatus,
    amountText: String,
): Boolean {
    if (status != HabitCheckInStatus.PARTIAL) return true
    if (!supportsPartialCheckIn(habit)) return false
    val parsed = amountText.trim().toIntOrNull() ?: return false
    return parsed in 1 until habit.effectiveTarget
}

internal fun isHabitCheckInDraftDirty(
    status: HabitCheckInStatus,
    amountText: String,
    note: String,
    showAmountField: Boolean,
    initialStatus: HabitCheckInStatus,
    initialAmountText: String,
    initialNote: String,
): Boolean =
    status != initialStatus ||
        (showAmountField && amountText.trim() != initialAmountText.trim()) ||
        note.trim() != initialNote.trim()

internal data class FocusSessionFormSnapshot(
    val taskId: String?,
    val courseId: String?,
    val mode: FocusMode,
    val date: LocalDate,
    val startTime: LocalTime,
    val durationText: String,
    val note: String,
)

internal fun isFocusSessionDraftDirty(
    current: FocusSessionFormSnapshot,
    baseline: FocusSessionFormSnapshot,
    compareStartDateTime: Boolean = true,
): Boolean =
    current.taskId != baseline.taskId ||
        current.courseId != baseline.courseId ||
        current.mode != baseline.mode ||
        (compareStartDateTime && (current.date != baseline.date || current.startTime != baseline.startTime)) ||
        current.durationText.trim() != baseline.durationText.trim() ||
        current.note.trim() != baseline.note.trim()

internal data class CreateTimetableFormSnapshot(
    val name: String,
    val week1: LocalDate,
    val totalWeeks: Int,
    val isReference: Boolean,
    val accentColorIndex: Int?,
    val weekendOverride: Boolean?,
)

internal fun isCreateTimetableDraftDirty(
    current: CreateTimetableFormSnapshot,
    baseline: CreateTimetableFormSnapshot,
): Boolean =
    current.name.trim() != baseline.name.trim() ||
        current.week1 != baseline.week1 ||
        current.totalWeeks != baseline.totalWeeks ||
        current.isReference != baseline.isReference ||
        current.accentColorIndex != baseline.accentColorIndex ||
        current.weekendOverride != baseline.weekendOverride

internal data class SlotEditorFormSnapshot(
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weeks: Set<Int>,
    val room: String,
    val teacher: String? = null,
    val startTime: LocalTime? = null,
    val endTime: LocalTime? = null,
)

internal fun isSlotEditorDraftDirty(
    current: SlotEditorFormSnapshot,
    baseline: SlotEditorFormSnapshot,
): Boolean =
    current.dayOfWeek != baseline.dayOfWeek ||
        current.startPeriod != baseline.startPeriod ||
        current.endPeriod != baseline.endPeriod ||
        current.weeks != baseline.weeks ||
        current.room.trim() != baseline.room.trim() ||
        current.teacher.orEmpty().trim() != baseline.teacher.orEmpty().trim() ||
        current.startTime != baseline.startTime ||
        current.endTime != baseline.endTime

internal data class WhenPanelFormSnapshot(
    val date: LocalDate,
    val datePicked: Boolean,
    val startMin: Int,
    val minutes: Int?,
    val remindMinutesList: List<Int>,
    val remindPersistent: Boolean,
    val freq: Freq?,
    val interval: Int,
    val until: LocalDate?,
    val byDays: Set<Int>,
    val byMonths: Set<Int>,
)

internal fun isWhenPanelDraftDirty(
    current: WhenPanelFormSnapshot,
    baseline: WhenPanelFormSnapshot,
): Boolean {
    val currentMinutes = if (current.startMin >= 0) current.minutes else null
    val baselineMinutes = if (baseline.startMin >= 0) baseline.minutes else null
    val currentRemind = current.remindMinutesList.distinct().sorted()
    val baselineRemind = baseline.remindMinutesList.distinct().sorted()
    val currentPersistent = currentRemind.isNotEmpty() && current.remindPersistent
    val baselinePersistent = baselineRemind.isNotEmpty() && baseline.remindPersistent
    return current.date != baseline.date ||
        current.datePicked != baseline.datePicked ||
        current.startMin != baseline.startMin ||
        currentMinutes != baselineMinutes ||
        currentRemind != baselineRemind ||
        currentPersistent != baselinePersistent ||
        current.freq != baseline.freq ||
        (current.freq != null && current.interval != baseline.interval) ||
        (current.freq != null && current.until != baseline.until) ||
        (
            (current.freq == Freq.WEEKLY || current.freq == Freq.MONTHLY || current.freq == Freq.YEARLY) &&
                current.byDays != baseline.byDays
        ) ||
        (current.freq == Freq.YEARLY && current.byMonths != baseline.byMonths)
}
