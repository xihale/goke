package app.goke.core.jxfw

import app.goke.core.agenda.ExamEntry
import app.goke.core.agenda.ExamSchedule
import app.goke.core.model.Snapshot
import java.time.LocalDateTime

/**
 * 考后自动查成绩的纯本地门控与新成绩 Diff 工具（不含网络与 Android 依赖）。
 *
 * 规则：
 * - 逐门科目比对，而非简单比较成绩总数与考试总数（无考试考查课/实验课也会出分）。
 * - 仅关注已结束且满足 `delayDays <= 已过天数 <= maxAgeDays` 的非缓考考试科目；
 *   若本地缓存中同学期尚无对应有效成绩，则纳入待出分列表。
 * - 首次无基线缓存时静默建基线，不触发新成绩通知。
 */
object JxfwGradeCheck {
    const val DEFAULT_DELAY_DAYS = 7L
    const val DEFAULT_MAX_AGE_DAYS = 90L

    private val JXFW_EXAM_PREFIXES = listOf("jxfw-exam/", "jxfw-course-exam/")

    /** 从考试条目的 `sourceId` 提取教务学期代码；无教务前缀时按结束日期推导。 */
    fun extractExamTerm(exam: ExamEntry): String {
        for (prefix in JXFW_EXAM_PREFIXES) {
            if (exam.sourceId.startsWith(prefix)) {
                val segment = exam.sourceId.removePrefix(prefix).substringBefore('/')
                if (segment.length == 6 && segment.all { it.isDigit() }) {
                    return segment
                }
            }
        }
        return JxfwParse.currentTerm(exam.end.toLocalDate())
    }

    /** 成绩条目是否已有有效分数（排除缓考、空分及未解锁的 `unevaluated` 占位行）。 */
    fun isEffectiveGrade(grade: JxfwGrade): Boolean {
        if (JxfwParse.isDeferredGrade(grade)) return false
        return grade.score.isNotBlank() || grade.gpa != null
    }

    /**
     * 找出已结束至少 [delayDays] 天（且不超过 [maxAgeDays] 天）但本地缓存中同学期尚未出有效成绩的考试科目。
     *
     * 返回非空列表时才允许触发后台查分；空列表表示无需网络查询。
     */
    fun pendingExamsForGradeCheck(
        snap: Snapshot,
        now: LocalDateTime,
        grades: List<JxfwGrade>,
        manualDeferredKeys: Set<String> = emptySet(),
        dismissedAutoDeferredKeys: Set<String> = emptySet(),
        delayDays: Long = DEFAULT_DELAY_DAYS,
        maxAgeDays: Long = DEFAULT_MAX_AGE_DAYS,
    ): List<ExamEntry> {
        val finished =
            ExamSchedule
                .build(
                    snap = snap,
                    now = now,
                    grades = grades,
                    manualDeferredKeys = manualDeferredKeys,
                    dismissedAutoDeferredKeys = dismissedAutoDeferredKeys,
                ).finished
        if (finished.isEmpty()) return emptyList()

        val latestAllowedEnd = now.minusDays(delayDays)
        val earliestAllowedEnd = now.minusDays(maxAgeDays)
        val effectiveGradesByTerm =
            grades
                .filter(::isEffectiveGrade)
                .groupBy { it.term.trim() }

        val seenKeys = HashSet<Pair<String, String>>()
        val pending = ArrayList<ExamEntry>()
        for (exam in finished) {
            if (exam.end.isAfter(latestAllowedEnd) || exam.end.isBefore(earliestAllowedEnd)) continue
            val term = extractExamTerm(exam)
            val normName = JxfwSync.normalizeCourseNameForExam(exam.rawTitle).ifEmpty { exam.title.trim() }
            if (!seenKeys.add(term to normName)) continue

            val termGrades = effectiveGradesByTerm[term].orEmpty()
            val hasGrade =
                termGrades.any { g ->
                    JxfwSync.isSameCourseForExam(exam.rawTitle, g.name) ||
                        JxfwSync.isSameCourseForExam(exam.title, g.name)
                }
            if (!hasGrade) {
                pending += exam
            }
        }
        return pending
    }

    /**
     * 比对查分前后成绩列表，找出新出分的有效成绩条目。
     *
     * - [hadBaseline] 为 false（首次从未拉过成绩）时返回空列表，仅建基线不发通知。
     * - 识别新增有效成绩，以及原先为空分/未评教占位、本次变为有有效分数的条目。
     */
    fun diffNewlyReleasedGrades(
        before: List<JxfwGrade>,
        after: List<JxfwGrade>,
        hadBaseline: Boolean,
    ): List<JxfwGrade> {
        if (!hadBaseline || after.isEmpty()) return emptyList()
        val beforeEffectiveKeys =
            before
                .filter(::isEffectiveGrade)
                .mapTo(HashSet()) { it.filterKey }
        val seen = HashSet<String>()
        return after.filter { g ->
            isEffectiveGrade(g) && g.filterKey !in beforeEffectiveKeys && seen.add(g.filterKey)
        }
    }
}
