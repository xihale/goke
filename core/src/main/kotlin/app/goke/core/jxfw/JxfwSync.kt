package app.goke.core.jxfw

import app.goke.core.agenda.Agenda
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.time.SemesterCalendar
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** 一次同步的结果：要落库的变更集，加上给用户看的统计。 */
data class JxfwPlan(
    val changeSet: ChangeSet,
    val courseCount: Int = 0,
    val examCount: Int = 0,
    val exceptionCount: Int = 0,
    val extraCount: Int = 0,
    val skippedReason: String? = null,
    val targetSemesterId: String? = null,
) {
    val isNoop: Boolean get() = changeSet.isEmpty
}

/** 教务全量同步目标学期解析结果：目标学期、需前置提交的学期变更以及是否新建。 */
data class ResolvedSyncSemester(
    val semester: Semester,
    val changes: List<Change>,
    val isNew: Boolean,
)

/** 通用课程考试识别规则（本地编辑与同步共用，不含任何协议细节）。 */
object JxfwSync {
    const val COURSE_PREFIX = "jxfw-course/"
    const val EXCEP_PREFIX = "jxfw-excep/"
    const val EXAM_PREFIX = "jxfw-exam/"
    const val COURSE_EXAM_PREFIX = "jxfw-course-exam/"
    const val EXAM_COURSE_PREFIX = "jxfw-exam-course/"
    const val COURSE_EXAM_COURSE_PREFIX = "jxfw-remark-exam/"
    const val EXAM_COLOR_INDEX = 2

    private val EXAM_PREFIX_CAPTURE_RE =
        Regex("""^((?:期中|期末|随堂|结课|实验|上机)?(?:考试|测验|小测|考核)|(?:期中|期末|随堂|结课)测试|补考|重考|缓考|机考|机试)\s*[:：·\-—]\s*(.*)$""")
    private val EXAM_NAME_PREFIX_RE =
        Regex("""^(?:(?:期中|期末|随堂|结课|实验|上机)?(?:考试|测验|小测|考核)|(?:期中|期末|随堂|结课)测试|补考|重考|缓考|机考|机试)\s*[:：·\-—]\s*""")
    private val EXAM_NAME_SUFFIX_RE =
        Regex("""\s*[:：·\-—]?\s*(?:(?:期中|期末|随堂|结课|实验|上机)?(?:考试|测验|小测|考核)|(?:期中|期末|随堂|结课)测试|补考|重考|缓考|机考|机试)$""")

    data class ExamDisplay(
        val badgeFull: String,
        val badgeShort: String,
        val title: String,
    )

    private fun shortenExamBadge(badgeFull: String): String =
        when {
            "期中" in badgeFull -> "期中"
            "期末" in badgeFull -> "期末"
            "随堂" in badgeFull -> "随堂"
            "结课" in badgeFull -> "结课"
            "补考" in badgeFull -> "补考"
            "重考" in badgeFull -> "重考"
            "缓考" in badgeFull -> "缓考"
            "机考" in badgeFull || "机试" in badgeFull || "上机" in badgeFull -> "机考"
            "实验" in badgeFull -> "实验"
            "测验" in badgeFull || "小测" in badgeFull || "测试" in badgeFull -> "测验"
            else -> badgeFull.take(2)
        }

    /** 拆分展示用考试徽标与去前缀后的干净课名，统一全半角括号。 */
    fun splitExamDisplay(
        rawName: String,
        fallbackBadge: String,
    ): ExamDisplay {
        val trimmed = rawName.trim()
        val m = EXAM_PREFIX_CAPTURE_RE.find(trimmed)
        val prefix =
            m
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        val rest =
            m
                ?.groupValues
                ?.getOrNull(2)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        val cleanTitle = (rest ?: trimmed).replace('（', '(').replace('）', ')')
        val badgeFull = prefix ?: fallbackBadge.trim().ifEmpty { "考试" }
        return ExamDisplay(
            badgeFull = badgeFull,
            badgeShort = shortenExamBadge(badgeFull),
            title = cleanTitle,
        )
    }

    private val VERTICAL_PAREN_RE = Regex("""^\([A-Za-z0-9+\-]{1,2}\)""")
    private val VERTICAL_ASCII_RE = Regex("""^[A-Za-z0-9+\-]{1,3}""")

    /** 将标题按直立纵中横切分为竖排 token：短括号后缀 `(3)` 与 `<=3` 位 ASCII 串保持整体直立。 */
    fun tokenizeVerticalTitle(raw: String): List<String> {
        val norm = raw.trim().replace('（', '(').replace('）', ')')
        if (norm.isEmpty()) return emptyList()
        val tokens = mutableListOf<String>()
        var i = 0
        while (i < norm.length) {
            val rest = norm.substring(i)
            val paren = VERTICAL_PAREN_RE.find(rest)
            if (paren != null) {
                tokens += paren.value
                i += paren.value.length
                continue
            }
            val ascii = VERTICAL_ASCII_RE.find(rest)
            if (ascii != null) {
                tokens += ascii.value
                i += ascii.value.length
                continue
            }
            val ch = norm[i]
            if (!ch.isWhitespace()) {
                tokens += ch.toString()
            }
            i++
        }
        return tokens
    }

    /** 格式化为竖排多行文本，超出 [maxTokens] 时末尾收为 `…`。 */
    fun formatVerticalText(
        raw: String,
        maxTokens: Int,
    ): String {
        val tokens = tokenizeVerticalTitle(raw)
        if (tokens.isEmpty() || maxTokens <= 0) return ""
        val limited =
            if (tokens.size > maxTokens) {
                if (maxTokens == 1) listOf("…") else tokens.take(maxTokens - 1) + "…"
            } else {
                tokens
            }
        return limited.joinToString("\n")
    }

    /** 归一化课程/考试名：剥离前后缀的考试标记、统一全半角括号与空白，用于随堂考/同课考试去重与升层。 */
    fun normalizeCourseNameForExam(raw: String): String {
        var s =
            raw
                .trim()
                .replace('（', '(')
                .replace('）', ')')
                .replace(Regex("""\s+"""), "")
        var prev: String
        do {
            prev = s
            s = s.replace(EXAM_NAME_PREFIX_RE, "").replace(EXAM_NAME_SUFFIX_RE, "").trim()
        } while (s != prev && s.isNotEmpty())
        return s.lowercase()
    }

    /** 判断考试与常规课程是否属于同一门课。 */
    fun isSameCourseForExam(
        examName: String,
        courseName: String,
    ): Boolean {
        val a = normalizeCourseNameForExam(examName)
        val b = normalizeCourseNameForExam(courseName)
        return a.isNotEmpty() && a == b
    }

    private val EXAM_SEAT_RE = Regex("""座位号\s*([^\s·,，;；]+)""")

    fun extractExamSeat(note: String): String? =
        EXAM_SEAT_RE
            .find(note)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    fun formatExamLocation(
        location: String,
        note: String,
        seatSuffix: String,
    ): String? {
        val loc = location.trim()
        val seat =
            extractExamSeat(note)?.let { s ->
                val suffix = seatSuffix.trim()
                if (suffix.isEmpty()) s else "$s$suffix"
            }
        return when {
            loc.isNotEmpty() && seat != null -> "$loc · $seat"
            loc.isNotEmpty() -> loc
            seat != null -> seat
            else -> null
        }
    }

    /** 从 `prefix<term>/...` 形式的教务记录 ID 中提取学期代码。 */
    internal fun extractTermFromId(
        id: String,
        prefix: String,
    ): String? {
        if (!id.startsWith(prefix)) return null
        return id
            .removePrefix(prefix)
            .substringBefore('/')
            .takeIf { it.isNotBlank() }
    }

    /** 缺少校历首周日期时的兜底开学周一：`YYYY01` → `YYYY-09-01` 所在周周一，`YYYY02` → `(YYYY+1)-03-01` 所在周周一。 */
    fun fallbackWeek1Monday(
        term: String,
        fallback: LocalDate = GdutPeriods.week1Monday,
    ): LocalDate {
        val trimmed = term.trim()
        if (trimmed.length != 6) return fallback.with(DayOfWeek.MONDAY)
        val year = trimmed.take(4).toIntOrNull()
        val sem = trimmed.drop(4).toIntOrNull()
        val anchor =
            when {
                year != null && sem == 1 -> LocalDate.of(year, 9, 1)
                year != null && sem == 2 -> LocalDate.of(year + 1, 3, 1)
                else -> fallback
            }
        return anchor.with(DayOfWeek.MONDAY)
    }

    /**
     * 为教务全量同步解析目标学期（仅考虑未删除且非参考课表的个人学期）：
     * 1. 精确匹配 `academicTerm == term`；
     * 2. 旧版迁移领养（按 `jxfw-course/<term>/` / `jxfw-exam-course/<term>/` 前缀，其次空默认主学期）；
     * 3. 自动新建专属学期，并顺带为未绑定的单学期旧主学期回填 `academicTerm`。
     */
    fun resolveTargetSemester(
        snap: Snapshot,
        term: String,
        termName: String,
        week1Monday: LocalDate?,
        maxLessonWeek: Int,
        promoteToCurrent: Boolean,
        ids: IdGenerator = Ids,
    ): ResolvedSyncSemester {
        fun demoteOtherCurrent(keepId: String): List<Change> =
            if (!promoteToCurrent) {
                emptyList()
            } else {
                snap.semesters
                    .filter { it.deletedAt == null && !it.isReference && it.isCurrent && it.id != keepId }
                    .map { Change.Modify(it, it.copy(isCurrent = false)) }
            }

        val bound = snap.semesterForTerm(term)
        if (bound != null) {
            val nextMonday = week1Monday ?: bound.week1Monday
            val nextWeeks = maxOf(bound.totalWeeks, maxLessonWeek)
            val nextCurrent = if (promoteToCurrent) true else bound.isCurrent
            val updated = bound.copy(week1Monday = nextMonday, totalWeeks = nextWeeks, isCurrent = nextCurrent)
            val changes =
                buildList {
                    addAll(demoteOtherCurrent(bound.id))
                    if (updated != bound) add(Change.Modify(bound, updated))
                }
            return ResolvedSyncSemester(semester = updated, changes = changes, isNew = false)
        }

        val unboundSemesters = snap.semesters.filter { it.deletedAt == null && !it.isReference && it.academicTerm == null }
        val coursePrefix = "$COURSE_PREFIX$term/"
        val examPrefix = "$EXAM_COURSE_PREFIX$term/"
        val matchingCounts =
            snap.courses
                .asSequence()
                .filter { it.deletedAt == null && (it.id.startsWith(coursePrefix) || it.id.startsWith(examPrefix)) }
                .groupingBy { it.semesterId }
                .eachCount()
        val adoptedByCourse =
            unboundSemesters
                .filter { (matchingCounts[it.id] ?: 0) > 0 }
                .sortedWith(
                    compareByDescending<Semester> { it.isCurrent }
                        .thenByDescending { matchingCounts[it.id] ?: 0 }
                        .thenByDescending { it.updatedAt },
                ).firstOrNull()
        if (adoptedByCourse != null) {
            val nextMonday = week1Monday ?: adoptedByCourse.week1Monday
            val nextWeeks = maxOf(adoptedByCourse.totalWeeks, maxLessonWeek)
            val nextCurrent = if (promoteToCurrent) true else adoptedByCourse.isCurrent
            val updated =
                adoptedByCourse.copy(
                    week1Monday = nextMonday,
                    totalWeeks = nextWeeks,
                    isCurrent = nextCurrent,
                    academicTerm = term,
                )
            val changes =
                buildList {
                    addAll(demoteOtherCurrent(adoptedByCourse.id))
                    if (updated != adoptedByCourse) add(Change.Modify(adoptedByCourse, updated))
                }
            return ResolvedSyncSemester(semester = updated, changes = changes, isNew = false)
        }

        val current = snap.currentSemester
        if (current != null && current.academicTerm == null) {
            val hasLiveCourses = snap.courses.any { it.deletedAt == null && it.semesterId == current.id }
            if (!hasLiveCourses) {
                val nextMonday = week1Monday ?: current.week1Monday
                val nextWeeks = maxOf(current.totalWeeks, maxLessonWeek)
                val nextCurrent = if (promoteToCurrent) true else current.isCurrent
                val updated =
                    current.copy(
                        name = termName,
                        week1Monday = nextMonday,
                        totalWeeks = nextWeeks,
                        isCurrent = nextCurrent,
                        academicTerm = term,
                    )
                val changes =
                    buildList {
                        addAll(demoteOtherCurrent(current.id))
                        if (updated != current) add(Change.Modify(current, updated))
                    }
                return ResolvedSyncSemester(semester = updated, changes = changes, isNew = false)
            }
        }

        val newSem =
            Semester(
                id = ids.next(),
                name = termName,
                week1Monday = week1Monday ?: fallbackWeek1Monday(term),
                totalWeeks = maxOf(20, maxLessonWeek),
                periods = current?.periods ?: GdutPeriods.default,
                isCurrent = promoteToCurrent,
                isReference = false,
                academicTerm = term,
            )
        val changes =
            buildList {
                val handledCurrentId =
                    if (current != null && current.academicTerm == null) {
                        val oldTerms =
                            snap.courses
                                .asSequence()
                                .filter { it.deletedAt == null && it.semesterId == current.id }
                                .mapNotNull { extractTermFromId(it.id, COURSE_PREFIX) }
                                .toSet()
                        val singleOldTerm = oldTerms.singleOrNull()?.takeIf { it != term }
                        val nextCurrentFlag = if (promoteToCurrent) false else current.isCurrent
                        if (singleOldTerm != null || nextCurrentFlag != current.isCurrent) {
                            val updatedCurrent =
                                current.copy(
                                    academicTerm = singleOldTerm ?: current.academicTerm,
                                    isCurrent = nextCurrentFlag,
                                )
                            if (updatedCurrent != current) add(Change.Modify(current, updatedCurrent))
                            current.id
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                if (promoteToCurrent) {
                    snap.semesters
                        .filter { it.deletedAt == null && !it.isReference && it.isCurrent && it.id != handledCurrentId }
                        .forEach { add(Change.Modify(it, it.copy(isCurrent = false))) }
                }
                add(Change.Add(newSem))
            }
        return ResolvedSyncSemester(semester = newSem, changes = changes, isNew = true)
    }

    /** 将旧版导入的考试待办迁移为考试课程，避免历史考试在待办里显示为逾期。 */
    fun migrateExamTasksToCourses(
        snap: Snapshot,
        now: Long,
        ids: IdGenerator = Ids,
    ): ChangeSet? {
        val legacy =
            snap.tasks.filter {
                it.deletedAt == null &&
                    it.source == Source.IMPORT &&
                    (it.id.startsWith(EXAM_PREFIX) || it.id.startsWith(COURSE_EXAM_PREFIX))
            }
        if (legacy.isEmpty()) return null
        val fallbackSem = snap.currentSemester
        val changes = mutableListOf<Change>()
        for (t in legacy) {
            changes += Change.Remove(t)
            val isOfficial = t.id.startsWith(EXAM_PREFIX)
            val prefix = if (isOfficial) EXAM_PREFIX else COURSE_EXAM_PREFIX
            val term = extractTermFromId(t.id, prefix)
            val sem = term?.let { snap.semesterForTerm(it) } ?: fallbackSem ?: continue
            val cal = SemesterCalendar(sem)
            val maxP = cal.periods.lastOrNull()?.index ?: 1
            val targetId =
                if (isOfficial) {
                    EXAM_COURSE_PREFIX + t.id.removePrefix(EXAM_PREFIX)
                } else {
                    COURSE_EXAM_COURSE_PREFIX + t.id.removePrefix(COURSE_EXAM_PREFIX)
                }
            if (snap.courses.any { it.id == targetId }) continue

            var week: Int? = null
            var dow: Int? = null
            var sp = 1.coerceAtMost(maxP)
            var ep = sp
            var startTime: LocalTime? = null
            var endTime: LocalTime? = null
            var resolved = false

            if (!isOfficial) {
                val parts = t.id.removePrefix(COURSE_EXAM_PREFIX).split("/")
                val w = parts.getOrNull(1)?.toIntOrNull()
                val d = parts.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..7 }
                val ps =
                    parts
                        .getOrNull(3)
                        ?.split('-', '_')
                        ?.mapNotNull { it.toIntOrNull() }
                        .orEmpty()
                if (w != null && d != null && ps.isNotEmpty()) {
                    week = w
                    dow = d
                    sp = ps.min().coerceIn(1, maxP)
                    ep = ps.max().coerceIn(sp, maxP)
                    resolved = true
                }
            }
            if (!resolved) {
                val date = t.blockStart?.toLocalDate() ?: t.startDate ?: t.due?.toLocalDate()
                if (date != null) {
                    week = cal.weekOf(date)
                    dow = date.dayOfWeek.value
                    val st = t.blockStart?.toLocalTime()
                    val mins = t.blockMinutes
                    if (st != null && mins != null) {
                        val et = t.blockStart.plusMinutes(mins.toLong()).toLocalTime()
                        val rows = Agenda.blockRows(cal.periods, st, et)
                        sp = (rows?.first ?: 1).coerceIn(1, maxP)
                        ep = (rows?.last ?: sp).coerceIn(sp, maxP)
                        startTime = st
                        endTime = et
                    }
                    resolved = true
                }
            }
            if (!resolved || week == null || dow == null) continue

            changes +=
                Change.Add(
                    Course(
                        id = targetId,
                        semesterId = sem.id,
                        name = t.title,
                        room = t.extra["location"].orEmpty(),
                        dayOfWeek = dow,
                        startPeriod = sp,
                        endPeriod = ep,
                        weeks = setOf(week),
                        colorIndex = EXAM_COLOR_INDEX,
                        remindMinutes = t.remindMinutes,
                        remindMinutesList = t.remindMinutesList,
                        note = t.note,
                        source = Source.IMPORT,
                        kind = EventKind.EXAM,
                        remindPersistent = t.remindPersistent,
                        startTime = startTime,
                        endTime = endTime,
                    ),
                )
        }
        return ChangeSet(ids.next(), "教务考试转为课程", Source.IMPORT, now, changes)
    }

    /**
     * 判断两次编辑之间是否改动了教务同步管辖的核心字段（不含颜色、提醒等纯个人偏好）。
     * 用于在用户主动编辑教务导入课程/考试时标记 `userModified = true`。
     */
    fun hasAcademicFieldDiff(
        before: Course,
        after: Course,
    ): Boolean =
        before.name != after.name ||
            before.teacher != after.teacher ||
            before.room != after.room ||
            before.dayOfWeek != after.dayOfWeek ||
            before.startPeriod != after.startPeriod ||
            before.endPeriod != after.endPeriod ||
            before.weeks != after.weeks ||
            before.note != after.note ||
            before.kind != after.kind ||
            before.startTime != after.startTime ||
            before.endTime != after.endTime

    /**
     * 教务同步覆盖对账（一切以教务为主，除非用户主动调整或主动删除）：
     * - 同语义学期内保留用户软删除 tombstone（`deletedAt != null`），永不复活（除非 [forceReset]）；
     * - 跨学期软删除 tombstone（旧单学期切换或被删学期残留）自动复活并迁移至 [semesterId]；
     * - 跨学期存量课程迁移 `semesterId`（若用户编辑过且未 [forceReset]，仅改归属并保留编辑字段）；
     * - 同语义学期内保留用户主动编辑过的条目（`userModified == true`），不覆盖也不删除；
     * - 其余同前缀教务导入条目以 [wantCourses] 为真源：覆盖核心字段（保留颜色与提醒偏好），
     *   并删除已不在 [wantCourses] 中的过期条目及其关联调停课异常。
     *
     * 调用方须在网络/接口失败返回 `null` 时跳过调用；当接口正常返回空列表或缩减列表时可安全传入。
     */
    fun reconcileAcademicCourses(
        snap: Snapshot,
        semesterId: String,
        scopePrefix: String,
        wantCourses: List<Course>,
        legacyTaskPrefix: String? = null,
        legacyCoursePrefix: String? = null,
        forceReset: Boolean = false,
    ): List<Change> {
        val out = mutableListOf<Change>()
        val expected = HashSet<String>(wantCourses.size)
        for (want in wantCourses) {
            expected += want.id
            val existing = snap.courses.firstOrNull { it.id == want.id }
            if (existing == null) {
                out += Change.Add(want)
                continue
            }
            val sameSemester = existing.semesterId == semesterId
            if (sameSemester && !forceReset && (existing.deletedAt != null || existing.userModified)) continue
            val isCrossSemesterRevive = !sameSemester && existing.deletedAt != null
            val merged =
                if (!sameSemester && existing.deletedAt == null && !forceReset && existing.userModified) {
                    existing.copy(semesterId = want.semesterId)
                } else {
                    existing.copy(
                        semesterId = want.semesterId,
                        name = want.name,
                        teacher = want.teacher,
                        room = want.room,
                        dayOfWeek = want.dayOfWeek,
                        startPeriod = want.startPeriod,
                        endPeriod = want.endPeriod,
                        weeks = want.weeks,
                        note = want.note,
                        kind = want.kind,
                        remindPersistent = if (want.kind == EventKind.EXAM) true else existing.remindPersistent,
                        startTime = want.startTime,
                        endTime = want.endTime,
                        userModified = if (forceReset || isCrossSemesterRevive) false else existing.userModified,
                        deletedAt = if (forceReset || isCrossSemesterRevive) null else existing.deletedAt,
                    )
                }
            if (merged != existing) out += Change.Modify(existing, merged)
        }
        val removedIds = HashSet<String>()
        for (c in snap.courses) {
            if (c.deletedAt != null || c.source != Source.IMPORT || c.semesterId != semesterId) continue
            if (!forceReset && c.userModified) continue
            val isStaleScoped = c.id.startsWith(scopePrefix) && c.id !in expected
            val isLegacyCourse = legacyCoursePrefix != null && c.id.startsWith(legacyCoursePrefix)
            if (isStaleScoped || isLegacyCourse) {
                out += Change.Remove(c)
                removedIds += c.id
            }
        }
        if (removedIds.isNotEmpty()) {
            for (e in snap.exceptions) {
                if (e.deletedAt == null && e.courseId in removedIds) out += Change.Remove(e)
            }
        }
        if (legacyTaskPrefix != null) {
            for (t in snap.tasks) {
                if (t.deletedAt == null && t.source == Source.IMPORT && t.id.startsWith(legacyTaskPrefix)) {
                    out += Change.Remove(t)
                }
            }
        }
        return out
    }
}
