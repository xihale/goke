package app.goke.core.jxfw

import app.goke.core.model.Course
import kotlinx.serialization.Serializable

/** 开放中的限选课计划时间窗。 */
@Serializable
data class XkOpenPlan(
    val jxjhdm: String,
    val jhfxdm: String = "",
    val planType: String = "",
    val planName: String,
    val startTime: String = "",
    val endTime: String = "",
)

/** 选课门户窗口状态。 */
@Serializable
data class XkWindowStatus(
    val xkjd: String,
    val xnxqdm: String,
    val isCreditWallet: Boolean = false,
    val canDrop: Boolean = false,
    val maxCourses: Int? = null,
    val headerNotice: String = "",
    val openPlans: List<XkOpenPlan> = emptyList(),
) {
    /** 当前是否处于开放选课阶段。 */
    val isOpen: Boolean
        get() = xkjd.isNotBlank() && xkjd != "0" && xnxqdm.isNotBlank() && xnxqdm != "-1"
}

/** 学分钱包额度。 */
@Serializable
data class XkCreditWallet(
    val totalCredits: Double,
    val usedCredits: Double,
) {
    /** 剩余可用学分。 */
    val availableCredits: Double
        get() = (totalCredits - usedCredits).coerceAtLeast(0.0)
}

/** 单次排课明细。 */
@Serializable
data class XkSessionSlot(
    val kcrwdm: String,
    val week: Int,
    val dayOfWeek: Int,
    val periods: List<Int>,
    val room: String = "",
    val roomType: String = "",
    val roomCode: String = "",
    val teacher: String = "",
    val teachingType: String = "",
    val classGroup: String = "",
    val content: String = "",
    val departmentCode: String = "",
    val hours: String = "",
)

/** 按星期/节次/地点归并后的排课摘要（用于课程卡片展示）。 */
@Serializable
data class XkScheduleSummary(
    val dayOfWeek: Int,
    val periods: List<Int>,
    val weeks: Set<Int>,
    val room: String = "",
    val campusHint: String = "",
)

/** 冲突占用来源。 */
@Serializable
enum class XkConflictSource {
    /** 来自远程课表的已排课。 */
    JXFW,

    /** 来自本地课表当前学期 `Course`。 */
    LOCAL_TIMETABLE,
}

/** 单个课节的已占用记录（用于冲突检测）。 */
@Serializable
data class XkOccupiedSlot(
    val week: Int,
    val dayOfWeek: Int,
    val period: Int,
    val courseName: String,
    val source: XkConflictSource,
)

/** 选课时间冲突条目（按课程、星期与来源聚合）。 */
@Serializable
data class XkConflict(
    val courseName: String,
    val dayOfWeek: Int,
    val periods: List<Int>,
    val weeks: Set<Int>,
    val source: XkConflictSource,
)

/** 选课单时段冲突明细（保留精确 `(dayOfWeek, periods)` 与 `weeks` 映射）。 */
@Serializable
data class XkSlotConflict(
    val dayOfWeek: Int,
    val periods: List<Int>,
    val weeks: Set<Int>,
    val courseName: String,
    val source: XkConflictSource,
)

/** 课表预览网格中的单个连续时段块（已有占课或待选课）。 */
data class XkPreviewBlock(
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val title: String,
    val weeks: Set<Int>,
    val room: String = "",
    val isCandidate: Boolean = false,
    val conflicts: List<XkSlotConflict> = emptyList(),
) {
    val hasConflict: Boolean get() = conflicts.isNotEmpty()
}

/** 选课详情页迷你周课表预览模型。 */
data class XkSchedulePreview(
    val occupiedBlocks: List<XkPreviewBlock>,
    val candidateBlocks: List<XkPreviewBlock>,
    val conflictCells: Map<Pair<Int, Int>, List<XkSlotConflict>>,
    val maxPeriod: Int,
    val candidateWeeks: Set<Int>,
)

/** 选课课程条目（聚合可选/已选列表、排课摘要与冲突信息）。 */
@Serializable
data class XkCourseItem(
    val kcrwdm: String,
    val kcdm: String = "",
    val jxbdm: String = "",
    val kcptdm: String = "",
    val name: String,
    val projectSuffix: String = "",
    val credit: Double? = null,
    val teacher: String = "",
    val capacity: Int? = null,
    val enrolledCount: Int? = null,
    val category: String = "",
    val subCategory: String = "",
    val enrolled: Boolean = false,
    val sessions: List<XkSessionSlot> = emptyList(),
    val scheduleSummary: List<XkScheduleSummary> = emptyList(),
    val classGroup: String = "",
    val campusHint: String = "",
    val conflicts: List<XkConflict> = emptyList(),
    val slotConflicts: List<XkSlotConflict> = emptyList(),
) {
    /** 拼接项目后缀后的展示名称。 */
    val displayName: String
        get() = if (projectSuffix.isNotBlank()) "$name [$projectSuffix]" else name

    /** 从课程名与项目后缀中提取出的结构化标题、时间与地点。 */
    val parsedTitle: XkParsedTitle
        get() = JxfwXkParse.parseCourseTitle(name = name, projectSuffix = projectSuffix)

    /** 剩余名额；容量或已选人数缺失时返回 null。 */
    val remainingSeats: Int?
        get() = if (capacity != null && enrolledCount != null) (capacity - enrolledCount).coerceAtLeast(0) else null

    /** 是否已满员。 */
    val isFull: Boolean
        get() = remainingSeats?.let { it <= 0 } ?: false

    /** 是否存在时间冲突。 */
    val hasConflict: Boolean
        get() = conflicts.isNotEmpty()
}

/** 课程补充元数据。 */
@Serializable
data class XkExtraMeta(
    val courseCode: String = "",
    val englishName: String = "",
    val studyMode: String = "",
    val plannedHours: String = "",
    val gradingMode: String = "",
    val platformName: String = "",
    val classGroup: String = "",
)

/** 课程详情（按需懒加载：中英文大纲、教学日历与补充元数据）。 */
@Serializable
data class XkCourseDetail(
    val kcrwdm: String,
    val kcptdm: String = "",
    val zhSyllabus: String = "",
    val enSyllabus: String = "",
    val calendar: List<XkSessionSlot> = emptyList(),
    val extra: XkExtraMeta? = null,
)

/** 选课/退选失败原因分类。 */
@Serializable
enum class XkFailureKind {
    FULL,
    CONFLICT,
    CREDIT_LIMIT,
    OUT_OF_WINDOW,
    ALREADY_ENROLLED,
    NOT_DROPPABLE,
    OTHER,
}

/** 选课/退选操作结果。 */
sealed interface XkActionResult {
    data class Success(
        val raw: String,
    ) : XkActionResult

    data class Failure(
        val reason: String,
        val kind: XkFailureKind,
    ) : XkActionResult
}

/** 从选课课程标题（如 `xmmc`）中抽取出的结构化展示信息。 */
@Serializable
data class XkParsedTitle(
    /** 简洁主标题（如「篮球提高班」或课程原名）。 */
    val shortTitle: String,
    /** 所属课程名（仅当主标题为子项目时非空，如「体育(4)」）。 */
    val parentCourse: String = "",
    /** 标题内提取的时间提示（如「周五67节」）。 */
    val timeHint: String = "",
    /** 常规上课地点（如「篮球场」、「健身室（器材室旁）」）。 */
    val location: String = "",
    /** 第一次课或上课集中地点（如「游泳场东侧通道」）。 */
    val firstMeetingLocation: String = "",
) {
    /** 最适合列表副行展示的简洁地点（优先常规地点，否则回退集中地点）。 */
    val primaryLocation: String
        get() = location.ifBlank { firstMeetingLocation }
}

/** 选课 UI 排课归并、周次格式化与冲突预览工具（不含任何协议解析）。 */
object JxfwXkParse {
    private val TITLE_TIME_PREFIX_RE =
        Regex("""^(?:周[一二三四五六日天]|星期[一二三四五六日天])[^，,、；;]{0,12}?节[，,、\s]*""")
    private val CLASS_GROUP_PREFIX_RE = Regex("""^【[^】]*】\s*""")

    /**
     * 解析课程名与项目后缀（如广工体育课 `xmmc`）：
     * - `"周五67节，篮球提高班（第一次课集中地点：游泳场东侧通道；上课地点：篮球场）"`
     *   -> `shortTitle="篮球提高班"`, `timeHint="周五67节"`, `location="篮球场"`, `firstMeetingLocation="游泳场东侧通道"`
     * - 容忍教务数据中偶发的缺失右括号（如 `健身室（器材室旁）`）。
     */
    fun parseCourseTitle(
        name: String,
        projectSuffix: String,
    ): XkParsedTitle {
        val cleanName = name.trim()
        val rawSuffix = projectSuffix.trim()
        if (rawSuffix.isEmpty()) {
            return XkParsedTitle(shortTitle = cleanName)
        }

        // 1. 提取开头的时间提示（如「周五67节，」）
        var remaining = rawSuffix
        var timeHint = ""
        val timeMatch = TITLE_TIME_PREFIX_RE.find(remaining)
        if (timeMatch != null) {
            timeHint = timeMatch.value.trimEnd('，', ',', '、', ' ', '\t')
            remaining = remaining.substring(timeMatch.range.last + 1).trim()
        }

        // 2. 分离主标题与括号内的地点/备注（容忍未闭合嵌套括号）
        val parenIdx = remaining.indexOfFirst { it == '（' || it == '(' }
        val shortTitle: String
        val noteRaw: String
        if (parenIdx >= 0) {
            shortTitle = remaining.substring(0, parenIdx).trim().ifBlank { cleanName }
            var tail = remaining.substring(parenIdx + 1).trim()
            if (tail.endsWith('）') || tail.endsWith(')')) {
                val opens = tail.count { it == '（' || it == '(' }
                val closes = tail.count { it == '）' || it == ')' }
                if (closes > opens) {
                    tail = tail.dropLast(1).trim()
                }
            }
            noteRaw = tail
        } else {
            shortTitle = remaining.ifBlank { cleanName }
            noteRaw = ""
        }

        // 3. 按分号拆解括号内地点信息
        var location = ""
        var firstMeeting = ""
        if (noteRaw.isNotEmpty()) {
            val segments =
                noteRaw
                    .split('；', ';')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            for (seg in segments) {
                val colonIdx = seg.indexOfFirst { it == '：' || it == ':' }
                if (colonIdx > 0) {
                    val key = seg.substring(0, colonIdx).trim()
                    val value = balanceTrailingParens(seg.substring(colonIdx + 1).trim())
                    when {
                        key.contains("第一次") || key.contains("首次") || key.contains("集中") -> {
                            if (firstMeeting.isEmpty()) firstMeeting = value
                            if (key.contains("上课") && location.isEmpty()) location = value
                        }

                        key.contains("地点") || key.contains("场地") || key.contains("教室") -> {
                            if (location.isEmpty()) location = value
                        }

                        location.isEmpty() -> {
                            location = value
                        }
                    }
                } else if (location.isEmpty()) {
                    location = balanceTrailingParens(seg)
                }
            }
        }

        val parentCourse = if (shortTitle != cleanName && cleanName.isNotEmpty()) cleanName else ""
        return XkParsedTitle(
            shortTitle = shortTitle.ifBlank { cleanName },
            parentCourse = parentCourse,
            timeHint = timeHint,
            location = location,
            firstMeetingLocation = firstMeeting,
        )
    }

    /** 去掉教学班名称开头与项目后缀重复的 `【...】` 前缀。 */
    fun cleanClassGroup(raw: String): String = CLASS_GROUP_PREFIX_RE.replace(raw.trim(), "").trim()

    private fun balanceTrailingParens(value: String): String {
        var result = value.trim()
        // 去掉多余的右括号，保留成对的嵌套说明括号（如「健身室（器材室旁）」）
        while (result.endsWith('）') || result.endsWith(')')) {
            val opens = result.count { it == '（' || it == '(' }
            val closes = result.count { it == '）' || it == ')' }
            if (closes <= opens) break
            result = result.dropLast(1).trim()
        }
        return result
    }

    private data class ScheduleGroupKey(
        val dayOfWeek: Int,
        val periods: List<Int>,
        val room: String,
    )

    private data class SlotLookupKey(
        val week: Int,
        val dayOfWeek: Int,
        val period: Int,
    )

    private data class ConflictGroupKey(
        val courseName: String,
        val dayOfWeek: Int,
    )

    private data class SlotConflictGroupKey(
        val courseName: String,
        val dayOfWeek: Int,
        val periods: List<Int>,
    )

    private data class OccupiedMergeKey(
        val week: Int,
        val dayOfWeek: Int,
        val period: Int,
        val courseName: String,
    )

    private data class ConflictAccum(
        val periods: MutableSet<Int> = sortedSetOf(),
        val weeks: MutableSet<Int> = sortedSetOf(),
        var source: XkConflictSource = XkConflictSource.LOCAL_TIMETABLE,
    )

    /** 将本地课表当前学期 [Course] 展开为 [XkOccupiedSlot]（自动跳过已软删记录）。 */
    fun localCoursesToOccupiedSlots(courses: List<Course>): List<XkOccupiedSlot> =
        courses.flatMap { course ->
            if (course.deletedAt != null) return@flatMap emptyList()
            if (course.dayOfWeek !in 1..7) return@flatMap emptyList()
            if (course.startPeriod > course.endPeriod) return@flatMap emptyList()
            course.weeks.flatMap { week ->
                (course.startPeriod..course.endPeriod).map { period ->
                    XkOccupiedSlot(
                        week = week,
                        dayOfWeek = course.dayOfWeek,
                        period = period,
                        courseName = course.name,
                        source = XkConflictSource.LOCAL_TIMETABLE,
                    )
                }
            }
        }

    /** 将散落排课课次按 `(dayOfWeek, periods, room)` 归并，并推导校区提示。 */
    fun summarizeSchedule(slots: List<XkSessionSlot>): List<XkScheduleSummary> =
        slots
            .groupBy { ScheduleGroupKey(it.dayOfWeek, it.periods, it.room.trim()) }
            .map { (key, group) ->
                val sampleCode = group.firstNotNullOfOrNull { it.roomCode.takeIf(String::isNotBlank) }.orEmpty()
                XkScheduleSummary(
                    dayOfWeek = key.dayOfWeek,
                    periods = key.periods,
                    weeks = group.map { it.week }.toSortedSet(),
                    room = key.room,
                    campusHint = inferCampusHint(sampleCode, key.room),
                )
            }.sortedWith(compareBy({ it.dayOfWeek }, { it.periods.firstOrNull() ?: 0 }, { it.room }))

    /** 将周次集合格式化为紧凑区间，如 `{1,2,3,5,7,8}` → `"1-3,5,7-8周"`。 */
    fun formatWeeksRange(weeks: Set<Int>): String {
        val sorted = weeks.filter { it > 0 }.distinct().sorted()
        if (sorted.isEmpty()) return ""
        val parts = mutableListOf<String>()
        var start = sorted[0]
        var end = sorted[0]
        for (i in 1 until sorted.size) {
            val w = sorted[i]
            if (w == end + 1) {
                end = w
            } else {
                parts += if (start == end) "$start" else "$start-$end"
                start = w
                end = w
            }
        }
        parts += if (start == end) "$start" else "$start-$end"
        return parts.joinToString(",") + "周"
    }

    /** 合并远程与本地课表已占用时段，同槽位同课程名时优先保留 [XkConflictSource.JXFW]。 */
    fun mergeOccupiedSlots(
        jxfwOccupied: List<XkOccupiedSlot>,
        localOccupied: List<XkOccupiedSlot>,
    ): List<XkOccupiedSlot> {
        val merged = linkedMapOf<OccupiedMergeKey, XkOccupiedSlot>()
        for (slot in jxfwOccupied + localOccupied) {
            val normalizedName = slot.courseName.trim()
            if (normalizedName.isEmpty()) continue
            val key = OccupiedMergeKey(slot.week, slot.dayOfWeek, slot.period, normalizedName)
            val existing = merged[key]
            if (existing == null || (existing.source != XkConflictSource.JXFW && slot.source == XkConflictSource.JXFW)) {
                merged[key] = slot.copy(courseName = normalizedName)
            }
        }
        return merged.values.sortedWith(
            compareBy({ it.dayOfWeek }, { it.period }, { it.week }, { it.courseName }),
        )
    }

    /** 构建课程详情页迷你周课表预览模型。 */
    fun buildSchedulePreview(
        occupiedSlots: List<XkOccupiedSlot>,
        candidate: XkCourseItem,
        calendarOverride: List<XkSessionSlot> = emptyList(),
    ): XkSchedulePreview {
        val slots = calendarOverride.ifEmpty { candidate.sessions }
        val candidateWeeks = slots.map { it.week }.filter { it > 0 }.toSortedSet()

        val filteredOccupied =
            if (candidate.enrolled) {
                occupiedSlots.filterNot { it.courseName.trim() == candidate.name.trim() }
            } else {
                occupiedSlots
            }

        val occupiedBlocks =
            filteredOccupied
                .groupBy { it.dayOfWeek to it.courseName.trim() }
                .flatMap { (key, daySlots) ->
                    val (dayOfWeek, title) = key
                    val weeksByPeriod = mutableMapOf<Int, MutableSet<Int>>()
                    for (s in daySlots) {
                        weeksByPeriod.getOrPut(s.period) { sortedSetOf() } += s.week
                    }
                    contiguousRuns(weeksByPeriod.keys.sorted()).map { run ->
                        val weeks = sortedSetOf<Int>()
                        for (p in run) {
                            weeks += weeksByPeriod[p].orEmpty()
                        }
                        XkPreviewBlock(
                            dayOfWeek = dayOfWeek,
                            startPeriod = run.first(),
                            endPeriod = run.last(),
                            title = title,
                            weeks = weeks,
                            isCandidate = false,
                        )
                    }
                }.sortedWith(
                    compareBy<XkPreviewBlock> {
                        candidateWeeks.isNotEmpty() && it.weeks.any { w -> w in candidateWeeks }
                    }.thenBy { it.dayOfWeek }.thenBy { it.startPeriod }.thenBy { it.title },
                )

        val occupiedIndex = filteredOccupied.groupBy { SlotLookupKey(it.week, it.dayOfWeek, it.period) }
        val slotConflicts =
            if (!candidate.enrolled && slots.isNotEmpty()) {
                detectSlotConflicts(candidate.name, slots, occupiedIndex)
            } else {
                emptyList()
            }

        val conflictCells = linkedMapOf<Pair<Int, Int>, MutableList<XkSlotConflict>>()
        for (conflict in slotConflicts) {
            for (period in conflict.periods) {
                val cell = conflict.dayOfWeek to period
                val list = conflictCells.getOrPut(cell) { mutableListOf() }
                if (conflict !in list) list += conflict
            }
        }

        val candidateGroupKey = mutableMapOf<Triple<Int, List<Int>, String>, MutableSet<Int>>()
        for (slot in slots) {
            val room = slot.room.trim()
            for (run in contiguousRuns(slot.periods)) {
                val key = Triple(slot.dayOfWeek, run, room)
                candidateGroupKey.getOrPut(key) { sortedSetOf() } += slot.week
            }
        }
        val candidateBlocks =
            candidateGroupKey
                .map { (key, weeks) ->
                    val (dayOfWeek, run, room) = key
                    val start = run.first()
                    val end = run.last()
                    val matchingConflicts =
                        slotConflicts.filter { c ->
                            c.dayOfWeek == dayOfWeek &&
                                c.periods.any { it in start..end } &&
                                c.weeks.any { it in weeks }
                        }
                    XkPreviewBlock(
                        dayOfWeek = dayOfWeek,
                        startPeriod = start,
                        endPeriod = end,
                        title = candidate.displayName,
                        weeks = weeks,
                        room = room,
                        isCandidate = true,
                        conflicts = matchingConflicts,
                    )
                }.sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }, { it.room }))

        val maxPeriod =
            maxOf(
                10,
                occupiedBlocks.maxOfOrNull { it.endPeriod } ?: 0,
                candidateBlocks.maxOfOrNull { it.endPeriod } ?: 0,
            )

        return XkSchedulePreview(
            occupiedBlocks = occupiedBlocks,
            candidateBlocks = candidateBlocks,
            conflictCells = conflictCells,
            maxPeriod = maxPeriod,
            candidateWeeks = candidateWeeks,
        )
    }

    /** 聚合课程列表、已选状态、排课明细与双重时间冲突。已选课程自身不标记冲突。 */
    fun mergeCourseData(
        items: List<XkCourseItem>,
        enrolledIds: Set<String>,
        slotsByTask: Map<String, List<XkSessionSlot>>,
        jxfwOccupied: List<XkOccupiedSlot>,
        localOccupied: List<XkOccupiedSlot>,
    ): List<XkCourseItem> {
        val occupiedIndex =
            mergeOccupiedSlots(jxfwOccupied, localOccupied)
                .groupBy { SlotLookupKey(it.week, it.dayOfWeek, it.period) }
        return items.map { item ->
            val isEnrolled = item.enrolled || item.kcrwdm in enrolledIds
            val slots = slotsByTask[item.kcrwdm].orEmpty()
            val summary = summarizeSchedule(slots)
            val teacher =
                item.teacher.ifBlank {
                    slots
                        .map { it.teacher.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .joinToString(",")
                }
            val classGroup =
                item.classGroup.ifBlank {
                    slots.firstOrNull { it.classGroup.isNotBlank() }?.classGroup.orEmpty()
                }
            val campusHint =
                item.campusHint.ifBlank {
                    summary.firstOrNull { it.campusHint.isNotBlank() }?.campusHint.orEmpty()
                }
            val conflicts =
                if (isEnrolled || slots.isEmpty()) {
                    emptyList()
                } else {
                    detectConflicts(item.name, slots, occupiedIndex)
                }
            val slotConflicts =
                if (isEnrolled || slots.isEmpty()) {
                    emptyList()
                } else {
                    detectSlotConflicts(item.name, slots, occupiedIndex)
                }
            item.copy(
                enrolled = isEnrolled,
                teacher = teacher,
                sessions = slots,
                scheduleSummary = summary,
                classGroup = classGroup,
                campusHint = campusHint,
                conflicts = conflicts,
                slotConflicts = slotConflicts,
            )
        }
    }

    private fun detectSlotConflicts(
        courseName: String,
        slots: List<XkSessionSlot>,
        occupiedIndex: Map<SlotLookupKey, List<XkOccupiedSlot>>,
    ): List<XkSlotConflict> {
        val grouped = linkedMapOf<SlotConflictGroupKey, ConflictAccum>()
        for (slot in slots) {
            val hitsByCourse = linkedMapOf<String, Pair<MutableSet<Int>, XkConflictSource>>()
            for (period in slot.periods) {
                val hits = occupiedIndex[SlotLookupKey(slot.week, slot.dayOfWeek, period)].orEmpty()
                for (hit in hits) {
                    if (hit.courseName == courseName) continue
                    val entry =
                        hitsByCourse.getOrPut(hit.courseName) {
                            sortedSetOf<Int>() to hit.source
                        }
                    entry.first += period
                    if (hit.source == XkConflictSource.JXFW && entry.second != XkConflictSource.JXFW) {
                        hitsByCourse[hit.courseName] = entry.first to XkConflictSource.JXFW
                    }
                }
            }
            for ((hitCourse, pair) in hitsByCourse) {
                val (collidingPeriods, source) = pair
                for (run in contiguousRuns(collidingPeriods.toList())) {
                    val key = SlotConflictGroupKey(hitCourse, slot.dayOfWeek, run)
                    val accum = grouped.getOrPut(key) { ConflictAccum(source = source) }
                    if (source == XkConflictSource.JXFW) {
                        accum.source = XkConflictSource.JXFW
                    }
                    accum.weeks += slot.week
                }
            }
        }
        return grouped
            .map { (key, accum) ->
                XkSlotConflict(
                    dayOfWeek = key.dayOfWeek,
                    periods = key.periods,
                    weeks = accum.weeks,
                    courseName = key.courseName,
                    source = accum.source,
                )
            }.sortedWith(compareBy({ it.dayOfWeek }, { it.periods.firstOrNull() ?: 0 }, { it.courseName }))
    }

    private fun contiguousRuns(periods: List<Int>): List<List<Int>> {
        val sorted = periods.filter { it > 0 }.distinct().sorted()
        if (sorted.isEmpty()) return emptyList()
        val runs = mutableListOf<List<Int>>()
        var current = mutableListOf(sorted[0])
        for (i in 1 until sorted.size) {
            if (sorted[i] == current.last() + 1) {
                current += sorted[i]
            } else {
                runs += current
                current = mutableListOf(sorted[i])
            }
        }
        runs += current
        return runs
    }

    private fun detectConflicts(
        courseName: String,
        slots: List<XkSessionSlot>,
        occupiedIndex: Map<SlotLookupKey, List<XkOccupiedSlot>>,
    ): List<XkConflict> {
        val grouped = linkedMapOf<ConflictGroupKey, ConflictAccum>()
        for (slot in slots) {
            for (period in slot.periods) {
                val hits = occupiedIndex[SlotLookupKey(slot.week, slot.dayOfWeek, period)].orEmpty()
                for (hit in hits) {
                    if (hit.courseName == courseName) continue
                    val key = ConflictGroupKey(hit.courseName, slot.dayOfWeek)
                    val accum = grouped.getOrPut(key) { ConflictAccum(source = hit.source) }
                    if (hit.source == XkConflictSource.JXFW) {
                        accum.source = XkConflictSource.JXFW
                    }
                    accum.periods += period
                    accum.weeks += slot.week
                }
            }
        }
        return grouped
            .map { (key, accum) ->
                XkConflict(
                    courseName = key.courseName,
                    dayOfWeek = key.dayOfWeek,
                    periods = accum.periods.toList(),
                    weeks = accum.weeks,
                    source = accum.source,
                )
            }.sortedWith(compareBy({ it.dayOfWeek }, { it.periods.firstOrNull() ?: 0 }, { it.courseName }))
    }

    private fun inferCampusHint(
        roomCode: String,
        roomName: String,
    ): String {
        val code = roomCode.trim()
        val name = roomName.trim()
        return when {
            code.startsWith("01") || name.contains("(城)") -> "大学城"
            code.startsWith("02") || name.contains("(龙)") -> "龙洞"
            code.startsWith("03") || name.contains("(东)") -> "东风路"
            code.startsWith("04") || name.contains("(番)") -> "番禺"
            code.startsWith("108291461") || name.contains("(揭)") || name.contains("揭阳") -> "揭阳"
            else -> ""
        }
    }
}

/** 预选志愿课程条目（本地持久化，支持多志愿分层与同志愿多选）。 */
@Serializable
data class XkWishlistItem(
    val kcrwdm: String,
    val name: String,
    val projectSuffix: String = "",
    val teacher: String = "",
    val credit: Double? = null,
    val category: String = "",
    val campusHint: String = "",
    val scheduleSummary: List<XkScheduleSummary> = emptyList(),
    /** 志愿层级：1 = 第一志愿，2 = 第二志愿，依此类推（>= 1）。 */
    val priority: Int = 1,
    /** 加入或调整顺序时的排序时间戳（毫秒）。 */
    val addedAt: Long = 0L,
) {
    /** 拼接项目后缀后的展示名称。 */
    val displayName: String
        get() = if (projectSuffix.isNotBlank()) "$name [$projectSuffix]" else name

    /** 从课程名与项目后缀中提取出的结构化标题、时间与地点。 */
    val parsedTitle: XkParsedTitle
        get() = JxfwXkParse.parseCourseTitle(name = name, projectSuffix = projectSuffix)

    /** 构造离线/详情预览回退用的课程条目。 */
    fun toFallbackCourseItem(): XkCourseItem =
        XkCourseItem(
            kcrwdm = kcrwdm,
            name = name,
            projectSuffix = projectSuffix,
            credit = credit,
            teacher = teacher,
            category = category,
            campusHint = campusHint,
            scheduleSummary = scheduleSummary,
        )
}

/** 从课程条目创建预选志愿快照。 */
fun XkCourseItem.toWishlistItem(
    priority: Int = 1,
    addedAt: Long = 0L,
): XkWishlistItem =
    XkWishlistItem(
        kcrwdm = kcrwdm,
        name = name,
        projectSuffix = projectSuffix,
        teacher = teacher,
        credit = credit,
        category = category,
        campusHint = campusHint,
        scheduleSummary = scheduleSummary,
        priority = priority.coerceAtLeast(1),
        addedAt = addedAt,
    )

/** 抢课请求激进程度预设。 */
@Serializable
enum class XkGrabAggression(
    val intervalMs: Long,
    val concurrency: Int,
    val maxFullRetries: Int,
) {
    /** 稳健：间隔 800ms，单并发，满员重试 2 次后滑动。 */
    STANDARD(intervalMs = 800L, concurrency = 1, maxFullRetries = 2),

    /** 均衡：间隔 400ms，双并发，满员重试 3 次后滑动。 */
    AGGRESSIVE(intervalMs = 400L, concurrency = 2, maxFullRetries = 3),

    /** 冲刺：间隔 200ms，三并发，满员重试 4 次后滑动（平衡风控上限）。 */
    EXTREME(intervalMs = 200L, concurrency = 3, maxFullRetries = 4),
}

/** 抢课引擎运行配置（本地持久化）。 */
@Serializable
data class XkGrabConfig(
    /** 目标选上课程数（例如选 2 节时设为 2，从第一志愿起按池子顺序往后滑）。 */
    val targetCount: Int = 1,
    /** 请求激进程度预设。 */
    val aggression: XkGrabAggression = XkGrabAggression.AGGRESSIVE,
    /** 未在选课窗口内时是否持续高频发送请求等待开选。 */
    val waitForWindow: Boolean = true,
    /** 课程满员达到重试上限后是否跳过并滑向下一志愿；false 则持续蹲守捡漏。 */
    val skipOnFull: Boolean = true,
) {
    fun normalized(
        maxCourses: Int? = null,
        enrolledCount: Int = 0,
    ): XkGrabConfig {
        val maxAllowed = maxTargetCount(maxCourses = maxCourses, enrolledCount = enrolledCount).coerceAtLeast(1)
        return copy(targetCount = targetCount.coerceIn(1, maxAllowed))
    }

    /** 距限选上限还可再选的门数；`null` 表示服务端未返回限选上限。 */
    fun remainingQuota(
        maxCourses: Int?,
        enrolledCount: Int = 0,
    ): Int? {
        val limit = maxCourses?.takeIf { it > 0 } ?: return null
        return (limit - enrolledCount.coerceAtLeast(0)).coerceAtLeast(0)
    }

    /** 目标选课数的允许上限（`<= 限选 - 已选`；未知上限时回退默认上限）。 */
    fun maxTargetCount(
        maxCourses: Int?,
        enrolledCount: Int = 0,
    ): Int = remainingQuota(maxCourses = maxCourses, enrolledCount = enrolledCount) ?: DEFAULT_MAX_TARGET_COUNT

    /** 本轮抢课实际执行的目标门数（已达限选上限时返回 `0`）。 */
    fun effectiveTargetCount(
        maxCourses: Int?,
        enrolledCount: Int = 0,
    ): Int {
        val maxAllowed = maxTargetCount(maxCourses = maxCourses, enrolledCount = enrolledCount)
        if (maxAllowed <= 0) return 0
        return targetCount.coerceIn(1, maxAllowed)
    }

    companion object {
        const val DEFAULT_MAX_TARGET_COUNT: Int = 10
    }
}

/** 志愿池内单门课程的抢课状态。 */
@Serializable
enum class XkGrabItemPhase {
    QUEUED,
    RUNNING,
    ENROLLED,
    FULL,
    CONFLICT,
    CREDIT_LIMIT,
    OUT_OF_WINDOW,
    FAILED,
    SKIPPED,
}

/** 志愿池内单门课程的实时抢课进度。 */
@Serializable
data class XkGrabItemStatus(
    val kcrwdm: String,
    val name: String,
    val priority: Int,
    val phase: XkGrabItemPhase = XkGrabItemPhase.QUEUED,
    val attempts: Int = 0,
    val lastMessage: String = "",
    val updatedAt: Long = 0L,
)

/** 抢课引擎整体状态。 */
@Serializable
enum class XkGrabRunPhase {
    IDLE,
    RUNNING,
    COMPLETED,
    STOPPED,
}

/** 抢课任务实时状态快照。 */
@Serializable
data class XkGrabStatus(
    val phase: XkGrabRunPhase = XkGrabRunPhase.IDLE,
    val targetCount: Int = 1,
    val enrolledCount: Int = 0,
    val totalAttempts: Int = 0,
    val aggression: XkGrabAggression = XkGrabAggression.AGGRESSIVE,
    val waitingForWindow: Boolean = false,
    val items: List<XkGrabItemStatus> = emptyList(),
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    /** 最近实测的请求往返时间（RTT，毫秒）。 */
    val measuredRttMs: Long? = null,
    /** 根据 RTT 计算出的提前发送偏移 `N`（毫秒）。 */
    val leadTimeMs: Long? = null,
    /** 预计开火时间戳（毫秒，仅在检测到未来选课开始时间时非空）。 */
    val scheduledFireAtMs: Long? = null,
) {
    val isRunning: Boolean
        get() = phase == XkGrabRunPhase.RUNNING
}

/**
 * 基于实测 RTT 的选课开火时间规划器（纯函数，无 Android 依赖）。
 *
 * 思路：先发轻量探测请求测出往返时间 `RTT`，单程传输约 `RTT / 2`，
 * 再叠加少量安全余量 `bufferMs`（默认 `60ms`），在 `开选时间 - N` 精确开火，
 * 让请求刚好在服务端放开窗口的瞬间抵达，既抢到首跳又避免关窗期狂刷触发 WAF。
 */
object XkTimingPlanner {
    private val DATE_TIME_RE = Regex("""(\d{4})[-/](\d{1,2})[-/](\d{1,2})\s+(\d{1,2}):(\d{2})(?::(\d{2}))?""")

    /** 从多条探测 RTT 中取中位数，过滤偶发毛刺。 */
    fun medianRttMs(samples: List<Long>): Long? {
        val valid = samples.filter { it >= 0L }.sorted()
        if (valid.isEmpty()) return null
        val mid = valid.size / 2
        return if (valid.size % 2 == 1) {
            valid[mid]
        } else {
            (valid[mid - 1] + valid[mid]) / 2L
        }
    }

    /** 根据实测 RTT 计算提前量 `N = clamp(RTT / 2 + bufferMs, 60ms, 1500ms)`。 */
    fun computeLeadTimeMs(
        rttMs: Long,
        bufferMs: Long = 60L,
    ): Long {
        val halfRtt = rttMs.coerceAtLeast(0L) / 2L
        return (halfRtt + bufferMs.coerceAtLeast(0L)).coerceIn(60L, 1_500L)
    }

    /** 计算实际本地开火时间戳：`openStartEpochMs - computeLeadTimeMs(rttMs, bufferMs)`。 */
    fun computeFireAtMs(
        openStartEpochMs: Long,
        rttMs: Long,
        bufferMs: Long = 60L,
    ): Long = openStartEpochMs - computeLeadTimeMs(rttMs = rttMs, bufferMs = bufferMs)

    /**
     * 从选课窗口状态中解析最近的未来开选时间戳（毫秒）：
     * 1. 优先读取 `openPlans.startTime`；
     * 2. 若计划列表为空，回退扫描 `headerNotice` 中的时间文本。
     */
    fun parseWindowStartEpochMs(
        window: XkWindowStatus,
        nowMs: Long,
        zoneId: String = "Asia/Shanghai",
    ): Long? {
        val fromPlans =
            window.openPlans
                .mapNotNull { parseDateTimeEpochMs(it.startTime, zoneId) }
                .filter { it > nowMs }
                .minOrNull()
        if (fromPlans != null) return fromPlans
        return DATE_TIME_RE
            .findAll(window.headerNotice)
            .mapNotNull { parseDateTimeEpochMs(it.value, zoneId) }
            .filter { it > nowMs }
            .minOrNull()
    }

    /** 将 `yyyy-MM-dd HH:mm[:ss]` 或 `yyyy/MM/dd HH:mm[:ss]` 解析为 epoch 毫秒。 */
    fun parseDateTimeEpochMs(
        raw: String,
        zoneId: String = "Asia/Shanghai",
    ): Long? {
        val m = DATE_TIME_RE.find(raw.trim()) ?: return null
        return runCatching {
            val year = m.groupValues[1].toInt()
            val month = m.groupValues[2].toInt()
            val day = m.groupValues[3].toInt()
            val hour = m.groupValues[4].toInt()
            val minute = m.groupValues[5].toInt()
            val second = m.groupValues[6].takeIf { it.isNotEmpty() }?.toInt() ?: 0
            java.time.LocalDateTime
                .of(year, month, day, hour, minute, second)
                .atZone(java.time.ZoneId.of(zoneId))
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
    }
}

/** 预选志愿池排序与滑动窗口调度纯函数工具。 */
object XkWishlistOps {
    private val COMPARATOR = compareBy<XkWishlistItem>({ it.priority }, { it.addedAt }, { it.kcrwdm })

    /** 按志愿层级升序、同级按加入/调整顺序升序排列。 */
    fun sort(items: List<XkWishlistItem>): List<XkWishlistItem> = items.sortedWith(COMPARATOR)

    /** 返回当前志愿池中已存在的志愿层级（升序去重）。 */
    fun existingTiers(list: List<XkWishlistItem>): List<Int> = list.map { it.priority.coerceAtLeast(1) }.distinct().sorted()

    /** 返回新建志愿时应分配的层级编号（无志愿时为 1，否则为最大层级 + 1）。 */
    fun nextNewTier(list: List<XkWishlistItem>): Int = (list.maxOfOrNull { it.priority.coerceAtLeast(1) } ?: 0) + 1

    /** 加入或更新志愿条目（按 `kcrwdm` 去重）。 */
    fun addOrUpdate(
        list: List<XkWishlistItem>,
        item: XkCourseItem,
        priority: Int,
        nowMs: Long,
    ): List<XkWishlistItem> {
        val safePriority = priority.coerceAtLeast(1)
        val existing = list.find { it.kcrwdm == item.kcrwdm }
        val next =
            if (existing != null) {
                list.map {
                    if (it.kcrwdm == item.kcrwdm) {
                        item.toWishlistItem(priority = safePriority, addedAt = it.addedAt)
                    } else {
                        it
                    }
                }
            } else {
                list + item.toWishlistItem(priority = safePriority, addedAt = nowMs)
            }
        return sort(next)
    }

    /** 移出志愿条目。 */
    fun remove(
        list: List<XkWishlistItem>,
        kcrwdm: String,
    ): List<XkWishlistItem> = sort(list.filterNot { it.kcrwdm == kcrwdm })

    /** 调整志愿层级。 */
    fun setPriority(
        list: List<XkWishlistItem>,
        kcrwdm: String,
        priority: Int,
    ): List<XkWishlistItem> {
        val safePriority = priority.coerceAtLeast(1)
        return sort(
            list.map {
                if (it.kcrwdm == kcrwdm) it.copy(priority = safePriority) else it
            },
        )
    }

    /** 在同一志愿层级内上移（delta < 0）或下移（delta > 0）。 */
    fun moveWithinPriority(
        list: List<XkWishlistItem>,
        kcrwdm: String,
        delta: Int,
    ): List<XkWishlistItem> {
        if (delta == 0) return sort(list)
        val sorted = sort(list)
        val target = sorted.find { it.kcrwdm == kcrwdm } ?: return sorted
        val sameTier = sorted.filter { it.priority == target.priority }.toMutableList()
        val idx = sameTier.indexOfFirst { it.kcrwdm == kcrwdm }
        val nextIdx = (idx + if (delta < 0) -1 else 1).coerceIn(0, sameTier.lastIndex)
        if (idx == nextIdx) return sorted
        val swapped = sameTier[nextIdx]
        sameTier[nextIdx] = sameTier[idx]
        sameTier[idx] = swapped
        // 重新分配连续递增的排序戳，保证顺序稳定持久化
        val reindexed =
            sameTier.mapIndexed { i, entry ->
                entry.copy(addedAt = (i + 1).toLong())
            }
        val byId = reindexed.associateBy { it.kcrwdm }
        return sort(sorted.map { byId[it.kcrwdm] ?: it })
    }

    /**
     * 按志愿顺序从池子中选择下一批待并发尝试的课程。
     *
     * 规则：
     * - 仅选择仍需补齐的缺口（`remaining = targetCount - enrolledCount`）及并发上限内的候选；
     * - 关窗探测模式（`singleProbe == true`）下每次只放行 1 条探测请求，避免无谓群发触发 WAF；
     * - 严格遵守每门课的 `nextEligibleAtMs` 冷却时间，冷却中的课程跳过让位给下一候选，避免连续死磕第 1 门；
     * - 同志愿内按 `lastDispatchedAtMs` 升序公平轮转，保证并发槽位真正覆盖多门候选；
     * - 已选上、时间冲突、超出学分上限或已明确跳过的课程自动滑过；
     * - 当 `skipOnFull == true` 且满员重试次数 >= `maxFullRetries` 时自动滑过到下一志愿；
     * - 正在请求中的课程不会被重复派发。
     */
    fun nextCandidates(
        pool: List<XkWishlistItem>,
        statuses: Map<String, XkGrabItemStatus>,
        targetCount: Int,
        enrolledCount: Int,
        activeIds: Set<String>,
        concurrency: Int,
        skipOnFull: Boolean,
        maxFullRetries: Int,
        nowMs: Long = Long.MAX_VALUE,
        nextEligibleAtMs: Map<String, Long> = emptyMap(),
        lastDispatchedAtMs: Map<String, Long> = emptyMap(),
        singleProbe: Boolean = false,
    ): List<XkWishlistItem> {
        val remainingGoal = targetCount - enrolledCount
        if (remainingGoal <= 0) return emptyList()
        val effectiveConcurrency = if (singleProbe) 1 else concurrency.coerceAtLeast(1)
        val slots = (effectiveConcurrency - activeIds.size).coerceAtLeast(0).coerceAtMost(remainingGoal)
        if (slots <= 0) return emptyList()
        val eligible =
            sort(pool).filter { entry ->
                if (entry.kcrwdm in activeIds) return@filter false
                val readyAt = nextEligibleAtMs[entry.kcrwdm] ?: 0L
                if (readyAt > nowMs) return@filter false
                val st = statuses[entry.kcrwdm] ?: return@filter true
                when (st.phase) {
                    XkGrabItemPhase.ENROLLED,
                    XkGrabItemPhase.CONFLICT,
                    XkGrabItemPhase.CREDIT_LIMIT,
                    XkGrabItemPhase.SKIPPED,
                    -> false

                    XkGrabItemPhase.FULL -> !skipOnFull || st.attempts < maxFullRetries

                    XkGrabItemPhase.QUEUED,
                    XkGrabItemPhase.RUNNING,
                    XkGrabItemPhase.OUT_OF_WINDOW,
                    XkGrabItemPhase.FAILED,
                    -> true
                }
            }
        return eligible
            .sortedWith(
                compareBy<XkWishlistItem> { it.priority }
                    .thenBy { lastDispatchedAtMs[it.kcrwdm] ?: 0L }
                    .thenBy { it.addedAt }
                    .thenBy { it.kcrwdm },
            ).take(slots)
    }

    /** 判断池子中是否还存在可能继续尝试的候选课程。 */
    fun hasPendingCandidates(
        pool: List<XkWishlistItem>,
        statuses: Map<String, XkGrabItemStatus>,
        skipOnFull: Boolean,
        maxFullRetries: Int,
    ): Boolean =
        pool.any { entry ->
            val st = statuses[entry.kcrwdm] ?: return@any true
            when (st.phase) {
                XkGrabItemPhase.ENROLLED,
                XkGrabItemPhase.CONFLICT,
                XkGrabItemPhase.CREDIT_LIMIT,
                XkGrabItemPhase.SKIPPED,
                -> false

                XkGrabItemPhase.FULL -> !skipOnFull || st.attempts < maxFullRetries

                XkGrabItemPhase.QUEUED,
                XkGrabItemPhase.RUNNING,
                XkGrabItemPhase.OUT_OF_WINDOW,
                XkGrabItemPhase.FAILED,
                -> true
            }
        }

    /**
     * 计算下一次发包前的防风控退避间隔（毫秒）：
     * - 窗口未开时至少保底 `1500ms`，避免关窗期间空转狂刷触发 WAF；
     * - 连续网络/异常错误时按 `2^n` 指数退避（封顶 `4000ms`）；
     * - 叠加可控随机抖动（默认 `±15%`），避免机械化整点脉冲。
     */
    fun nextPollDelayMs(
        aggression: XkGrabAggression,
        waitingForWindow: Boolean,
        consecutiveErrors: Int,
        jitterFraction: Double = 0.0,
    ): Long {
        val base =
            if (waitingForWindow) {
                maxOf(aggression.intervalMs, 1_500L)
            } else {
                aggression.intervalMs.coerceAtLeast(120L)
            }
        val backoffMultiplier =
            if (consecutiveErrors > 0) {
                1L shl consecutiveErrors.coerceAtMost(4)
            } else {
                1L
            }
        val raw = (base * backoffMultiplier).coerceAtMost(4_000L)
        val clampedJitter = jitterFraction.coerceIn(-0.15, 0.20)
        return (raw * (1.0 + clampedJitter)).toLong().coerceAtLeast(120L)
    }

    /** 计算距离最近一个可重试冷却到期所需的睡眠时间（毫秒），防止 0ms 忙等。 */
    fun nextWakeDelayMs(
        nowMs: Long,
        earliestReadyAtMs: Long?,
        fallbackMs: Long,
    ): Long {
        val target = earliestReadyAtMs ?: return fallbackMs.coerceAtLeast(80L)
        return (target - nowMs).coerceIn(80L, fallbackMs.coerceAtLeast(80L))
    }
}
