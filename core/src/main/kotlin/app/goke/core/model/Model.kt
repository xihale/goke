package app.goke.core.model

import app.goke.core.util.LocalDateSerializer
import app.goke.core.util.LocalDateTimeSerializer
import app.goke.core.util.LocalTimeSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 数据来源，用于标记与审计。 */
@Serializable
enum class Source { MANUAL, CODE, AI, IMPORT, PARCEL }

@Serializable
enum class Freq { DAILY, WEEKLY, MONTHLY, YEARLY }

@Serializable
enum class EventKind { NORMAL, EXAM, COUNTDOWN, SHIFT }

@Serializable
enum class ExceptionType { CANCEL, RESCHEDULE }

@Serializable
enum class DayScheduleOverrideMode { MOVE, CANCEL }

/**
 * 学期级整天调课/停课规则（如法定节假日调休、整天放假）。
 * 优先度低于单次课程例外 [CourseException]；默认跳过考试与排班，可按需显式开启。
 */
@Serializable
data class DayScheduleOverride(
    val id: String,
    val mode: DayScheduleOverrideMode,
    @Serializable(with = LocalDateSerializer::class) val sourceDate: LocalDate,
    @Serializable(with = LocalDateSerializer::class) val targetDate: LocalDate? = null,
    val label: String? = null,
    val includeExamsAndShifts: Boolean = false,
) {
    /** 判断该整天规则是否作用于指定课程。 */
    fun appliesTo(course: Course): Boolean =
        when (course.kind) {
            EventKind.EXAM, EventKind.SHIFT -> includeExamsAndShifts
            else -> true
        }
}

/** 提前提醒分钟数列表归一化：合并单值兼容字段与列表，去重并升序排列。 */
object Reminders {
    fun normalize(
        primary: Int?,
        list: List<Int>,
    ): List<Int> = (listOfNotNull(primary) + list).filter { it >= 0 }.distinct().sorted()
}

/** 所有实体的公共基类：UUID 主键、updatedAt、软删除、可空 userId，为同步预留。 */
@Serializable
sealed interface Record {
    val id: String
    val updatedAt: Long
    val deletedAt: Long?
    val userId: String?

    fun withMeta(
        updatedAt: Long,
        deletedAt: Long?,
    ): Record
}

@Serializable
data class PeriodTime(
    val index: Int,
    @Serializable(with = LocalTimeSerializer::class) val start: LocalTime,
    @Serializable(with = LocalTimeSerializer::class) val end: LocalTime,
)

@Serializable
@SerialName("semester")
data class Semester(
    override val id: String,
    val name: String,
    @Serializable(with = LocalDateSerializer::class) val week1Monday: LocalDate,
    val totalWeeks: Int = 20,
    val periods: List<PeriodTime> = GdutPeriods.default,
    val isCurrent: Boolean = true,
    override val updatedAt: Long = 0,
    override val deletedAt: Long? = null,
    override val userId: String? = null,
    val isReference: Boolean = false,
    val accentColorIndex: Int? = null,
    val showWeekendOverride: Boolean? = null,
    /** 关联的教务学年学期代码（如 "202601"、"202602"）；手动新建/导入/参考课表为 null。 */
    val academicTerm: String? = null,
    /** 学期级整天调课/停课规则列表（如法定节假日调休、整天放假）。 */
    val dayOverrides: List<DayScheduleOverride> = emptyList(),
) : Record {
    override fun withMeta(
        updatedAt: Long,
        deletedAt: Long?,
    ) = copy(updatedAt = updatedAt, deletedAt = deletedAt)
}

@Serializable
@SerialName("course")
data class Course(
    override val id: String,
    val semesterId: String,
    val name: String,
    val teacher: String = "",
    val room: String = "",
    /** 1=周一 … 7=周日 */
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weeks: Set<Int>,
    val colorIndex: Int = 0,
    val remindMinutes: Int? = null,
    val note: String = "",
    val attachments: List<Attachment> = emptyList(),
    val source: Source = Source.MANUAL,
    override val updatedAt: Long = 0,
    override val deletedAt: Long? = null,
    override val userId: String? = null,
    val remindMinutesList: List<Int> = emptyList(),
    val kind: EventKind = EventKind.NORMAL,
    val remindPersistent: Boolean = false,
    @Serializable(with = LocalTimeSerializer::class) val startTime: LocalTime? = null,
    @Serializable(with = LocalTimeSerializer::class) val endTime: LocalTime? = null,
    /** 用户主动编辑过教务导入课程/考试的核心字段；为 true 时教务同步不再覆盖或删除此条目。 */
    val userModified: Boolean = false,
    /** 可选的自定义不透明 ARGB 课程色；为 null 时回退到 [colorIndex] 预设色板。 */
    val customColor: Int? = null,
) : Record {
    companion object {
        /** 将任意 ARGB 颜色值归一化为不透明 ARGB（强制 alpha = 0xFF），避免半透明色导致卡片不可见。 */
        fun normalizeCustomColor(argb: Int?): Int? = argb?.or(0xFF000000.toInt())
    }

    val effectiveRemindMinutes: List<Int>
        get() = Reminders.normalize(remindMinutes, remindMinutesList)

    val isExam: Boolean
        get() = kind == EventKind.EXAM

    val isShift: Boolean
        get() = kind == EventKind.SHIFT

    override fun withMeta(
        updatedAt: Long,
        deletedAt: Long?,
    ) = copy(updatedAt = updatedAt, deletedAt = deletedAt)
}

@Serializable
@SerialName("courseException")
data class CourseException(
    override val id: String,
    val courseId: String,
    val week: Int,
    val type: ExceptionType,
    val newWeek: Int? = null,
    val newDayOfWeek: Int? = null,
    val newStartPeriod: Int? = null,
    val newEndPeriod: Int? = null,
    val newRoom: String? = null,
    override val updatedAt: Long = 0,
    override val deletedAt: Long? = null,
    override val userId: String? = null,
) : Record {
    override fun withMeta(
        updatedAt: Long,
        deletedAt: Long?,
    ) = copy(updatedAt = updatedAt, deletedAt = deletedAt)
}

@Serializable
data class Recurrence(
    val freq: Freq,
    val interval: Int = 1,
    /**
     * 复现的「日」：
     * WEEKLY → 1=周一…7=周日；MONTHLY / YEARLY → 1…31 日（该月没有这一天就跳过）。
     * 为空表示跟随起始日（同一星期几 / 同一日）。
     */
    val byDays: Set<Int> = emptySet(),
    @Serializable(with = LocalDateSerializer::class) val until: LocalDate? = null,
    val count: Int? = null,
    val exDates: Set<
        @Serializable(with = LocalDateSerializer::class)
        LocalDate,
    > = emptySet(),
    /** 仅 YEARLY 使用：1…12 月；与 [byDays] 取笛卡尔积（跨月多选时为每月的那几天）。为空表示跟随起始月。 */
    val byMonths: Set<Int> = emptySet(),
)

@Serializable
@SerialName("event")
data class Event(
    override val id: String,
    val title: String,
    @Serializable(with = LocalDateTimeSerializer::class) val start: LocalDateTime,
    @Serializable(with = LocalDateTimeSerializer::class) val end: LocalDateTime,
    val allDay: Boolean = false,
    val location: String = "",
    val note: String = "",
    val colorIndex: Int = 4,
    val category: String = "",
    val remindMinutes: Int? = null,
    val recurrence: Recurrence? = null,
    val kind: EventKind = EventKind.NORMAL,
    val source: Source = Source.MANUAL,
    override val updatedAt: Long = 0,
    override val deletedAt: Long? = null,
    override val userId: String? = null,
    val remindMinutesList: List<Int> = emptyList(),
    val important: Boolean = false,
) : Record {
    val effectiveRemindMinutes: List<Int>
        get() = Reminders.normalize(remindMinutes, remindMinutesList)

    override fun withMeta(
        updatedAt: Long,
        deletedAt: Long?,
    ) = copy(updatedAt = updatedAt, deletedAt = deletedAt)
}

@Serializable
@SerialName("taskList")
data class TaskList(
    override val id: String,
    val name: String,
    val colorIndex: Int = 1,
    val sort: Int = 0,
    override val updatedAt: Long = 0,
    override val deletedAt: Long? = null,
    override val userId: String? = null,
) : Record {
    override fun withMeta(
        updatedAt: Long,
        deletedAt: Long?,
    ) = copy(updatedAt = updatedAt, deletedAt = deletedAt)
}

/** 单条附件最大允许字节数（20 MB），用于本地导入、备份打包与 WebDAV 同步上限。 */
const val MAX_ATTACHMENT_BYTES: Long = 20L * 1024L * 1024L

/** 校验附件文件名是否为单层安全文件名（不含路径分隔符、NUL、`.` 或 `..`）。 */
fun isSafeAttachmentFileName(fileName: String): Boolean {
    val trimmed = fileName.trim()
    if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return false
    return fileName.none { it == '/' || it == '\\' || it == '\u0000' }
}

/** 待办附件：文件本体复制进应用私有目录，这里只记文件名与显示名。 */
@Serializable
data class Attachment(
    val name: String,
    val mime: String,
    /** 私有 attachments 目录下的文件名（不含路径）；换设备同步时文件本体不会跟过来。 */
    val file: String,
)

@Serializable
@SerialName("task")
data class Task(
    override val id: String,
    val title: String,
    val note: String = "",
    val listId: String? = null,
    val tags: List<String> = emptyList(),
    /** 0 无 / 1 低 / 2 中 / 3 高 */
    val priority: Int = 0,
    @Serializable(with = LocalDateSerializer::class) val startDate: LocalDate? = null,
    @Serializable(with = LocalDateTimeSerializer::class) val due: LocalDateTime? = null,
    val dueHasTime: Boolean = false,
    val estimateMinutes: Int? = null,
    val done: Boolean = false,
    val doneAt: Long? = null,
    /** 「不做了」：放弃而非完成。仍记 done=true（所有「已结束」逻辑复用），只是展示与统计上区分。 */
    val dropped: Boolean = false,
    /** 子任务（仅一层） */
    val parentId: String? = null,
    val repeat: Recurrence? = null,
    val remindMinutes: Int? = null,
    /** 持续提醒：通知铃声一直循环，直到完成、稍后或关掉这条提醒。 */
    val remindPersistent: Boolean = false,
    /** 关联课程；与 dueBeforeNextClass 配合，截止为「下节课前」 */
    val courseId: String? = null,
    val dueBeforeNextClass: Boolean = false,
    /** 排入日历的时间块 */
    @Serializable(with = LocalDateTimeSerializer::class) val blockStart: LocalDateTime? = null,
    val blockMinutes: Int? = null,
    val sortOrder: Int = 0,
    val source: Source = Source.MANUAL,
    /**
     * 扩展字段：
     * - 快递：`code` / `place` / `company` / `windowStart` / `windowEnd`（兼容旧键 `pickupCode` / `pickupPlace`）
     * - 日程/考试/倒数日：`kind`（`EXAM` / `COUNTDOWN` / `NORMAL`）、`location`、`checkable`（`"false"` 表示不可勾选）
     * - 课程具体课次：`courseWeek`（对应 `CourseOccurrence.originalWeek`，缺省表示未钉死到单次课）
     * - 提醒开关：`remindDisabled`（`"true"` 表示显式关闭默认提醒，避免回退课程/考试默认提醒）
     */
    val extra: Map<String, String> = emptyMap(),
    val attachments: List<Attachment> = emptyList(),
    override val updatedAt: Long = 0,
    override val deletedAt: Long? = null,
    override val userId: String? = null,
    val remindMinutesList: List<Int> = emptyList(),
    val important: Boolean = false,
) : Record {
    companion object {
        const val EXTRA_COURSE_WEEK = "courseWeek"
        const val EXTRA_REMIND_DISABLED = "remindDisabled"
    }

    val effectiveRemindMinutes: List<Int>
        get() = Reminders.normalize(remindMinutes, remindMinutesList)

    /** 是否显式关闭提醒（用于阻止 `dueBeforeNextClass` / `isExam` 回退到全局默认提前量）。 */
    val remindDisabled: Boolean
        get() = extra[EXTRA_REMIND_DISABLED] == "true"

    /** 钉死到某一节具体课时的原教学周（对应 `CourseOccurrence.originalWeek`）；null 表示未指定单节课。 */
    val courseWeek: Int?
        get() = extra[EXTRA_COURSE_WEEK]?.toIntOrNull()?.takeIf { it > 0 }

    val isExam: Boolean
        get() = extra["kind"] == EventKind.EXAM.name || id.startsWith("jxfw-exam/") || id.startsWith("jxfw-course-exam/")

    val isShow: Boolean
        get() = extra["kind"] == "SHOW"

    val isImportant: Boolean
        get() = isExam || important || extra["important"] == "true"

    fun withCourseLink(
        courseId: String?,
        courseWeek: Int? = null,
        dueBeforeNextClass: Boolean = false,
    ): Task {
        val nextExtra =
            if (courseId != null && courseWeek != null && courseWeek > 0) {
                extra + (EXTRA_COURSE_WEEK to courseWeek.toString())
            } else if (EXTRA_COURSE_WEEK in extra) {
                extra - EXTRA_COURSE_WEEK
            } else {
                extra
            }
        return copy(
            courseId = courseId,
            dueBeforeNextClass = courseId != null && dueBeforeNextClass,
            extra = nextExtra,
        )
    }

    override fun withMeta(
        updatedAt: Long,
        deletedAt: Long?,
    ) = copy(updatedAt = updatedAt, deletedAt = deletedAt)
}

/** 可复用的待办模板：保留标题、备注、清单、标签、优先级、估时、课程关联、提醒、重要标记与一层子任务顺序，不记录完成态、固定日期与附件。 */
@Serializable
@SerialName("taskTemplate")
data class TaskTemplate(
    override val id: String,
    val name: String,
    val title: String,
    val note: String = "",
    val listId: String? = null,
    val tags: List<String> = emptyList(),
    /** 0 无 / 1 低 / 2 中 / 3 高 */
    val priority: Int = 0,
    val estimateMinutes: Int? = null,
    val courseId: String? = null,
    val dueBeforeNextClass: Boolean = false,
    val remindMinutesList: List<Int> = emptyList(),
    val remindPersistent: Boolean = false,
    val important: Boolean = false,
    /** 一层子任务标题列表（按顺序）。 */
    val subtaskTitles: List<String> = emptyList(),
    val source: Source = Source.MANUAL,
    override val updatedAt: Long = 0,
    override val deletedAt: Long? = null,
    override val userId: String? = null,
) : Record {
    val effectiveRemindMinutes: List<Int>
        get() = Reminders.normalize(null, remindMinutesList)

    override fun withMeta(
        updatedAt: Long,
        deletedAt: Long?,
    ) = copy(updatedAt = updatedAt, deletedAt = deletedAt)
}

@Serializable
enum class FocusMode { POMODORO, STOPWATCH }

@Serializable
enum class FocusSessionStatus { COMPLETED, CANCELLED }

/** 任务关联的专注会话记录（番茄钟 / 正计时），支持跨设备同步与统计分析。 */
@Serializable
@SerialName("focusSession")
data class FocusSession(
    override val id: String,
    val taskId: String,
    val courseId: String? = null,
    val mode: FocusMode = FocusMode.POMODORO,
    val startedAt: Long,
    val endedAt: Long,
    val focusedMinutes: Int,
    val status: FocusSessionStatus = FocusSessionStatus.COMPLETED,
    override val updatedAt: Long = 0,
    override val deletedAt: Long? = null,
    override val userId: String? = null,
    val note: String? = null,
) : Record {
    override fun withMeta(
        updatedAt: Long,
        deletedAt: Long?,
    ) = copy(updatedAt = updatedAt, deletedAt = deletedAt)
}

/** 习惯打卡方式：一键完成 / 固定步长自动累加 / 手动输入定量数值。 */
@Serializable
enum class HabitCheckInMode { COMPLETE_ALL, AUTO_INCREMENT, MANUAL }

/** 习惯计划频率：每天 / 指定星期几 / 每周 N 天。 */
@Serializable
enum class HabitScheduleType { DAILY, WEEKDAYS, WEEKLY_COUNT }

/** 单日习惯打卡状态。 */
@Serializable
enum class HabitCheckInStatus { COMPLETED, PARTIAL, SKIPPED, UNACHIEVED }

/** 独立的每日习惯实体：支持二元/定量打卡、灵活周期、归档与每日多时间提醒。 */
@Serializable
@SerialName("habit")
data class Habit(
    override val id: String,
    val name: String,
    val note: String = "",
    val colorIndex: Int = 0,
    val checkInMode: HabitCheckInMode = HabitCheckInMode.COMPLETE_ALL,
    /** 每日目标值（定量模式下 >= 1；二元模式固定为 1）。 */
    val targetAmount: Int = 1,
    /** 自动累加模式下每次点击的步长（>= 1）。 */
    val incrementAmount: Int = 1,
    /** 定量单位（如「词」「页」「分钟」）。 */
    val unit: String = "",
    val scheduleType: HabitScheduleType = HabitScheduleType.DAILY,
    /** `WEEKDAYS` 模式下的星期集合（1=周一 … 7=周日）。 */
    val weekdays: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7),
    /** `WEEKLY_COUNT` 模式下的每周目标天数（1…7）。 */
    val weeklyTargetDays: Int = 7,
    /** 每日多个提醒时间点（升序去重）。 */
    val reminderTimes: List<
        @Serializable(with = LocalTimeSerializer::class)
        LocalTime,
    > = emptyList(),
    @Serializable(with = LocalDateSerializer::class) val startDate: LocalDate? = null,
    val archived: Boolean = false,
    val sortOrder: Int = 0,
    val source: Source = Source.MANUAL,
    override val updatedAt: Long = 0,
    override val deletedAt: Long? = null,
    override val userId: String? = null,
) : Record {
    val effectiveTarget: Int
        get() = if (checkInMode == HabitCheckInMode.COMPLETE_ALL) 1 else targetAmount.coerceAtLeast(1)

    val effectiveIncrement: Int
        get() = incrementAmount.coerceAtLeast(1)

    val effectiveReminderTimes: List<LocalTime>
        get() = reminderTimes.distinct().sorted()

    override fun withMeta(
        updatedAt: Long,
        deletedAt: Long?,
    ) = copy(updatedAt = updatedAt, deletedAt = deletedAt)
}

/** 习惯单日打卡记录：同一习惯同一天对应一条记录，支持补签与跳过。 */
@Serializable
@SerialName("habitCheckIn")
data class HabitCheckIn(
    override val id: String,
    val habitId: String,
    @Serializable(with = LocalDateSerializer::class) val date: LocalDate,
    val status: HabitCheckInStatus = HabitCheckInStatus.COMPLETED,
    val amount: Int = 0,
    val note: String = "",
    override val updatedAt: Long = 0,
    override val deletedAt: Long? = null,
    override val userId: String? = null,
) : Record {
    override fun withMeta(
        updatedAt: Long,
        deletedAt: Long?,
    ) = copy(updatedAt = updatedAt, deletedAt = deletedAt)
}

/** 广工全校统一作息节次时间（08:30 / 13:50 / 18:30，见学校作息时间表）。 */
object GdutPeriods {
    val default: List<PeriodTime> =
        listOf(
            "08:30" to "09:15",
            "09:20" to "10:05",
            "10:25" to "11:10",
            "11:15" to "12:00",
            "13:50" to "14:35",
            "14:40" to "15:25",
            "15:30" to "16:15",
            "16:30" to "17:15",
            "17:20" to "18:05",
            "18:30" to "19:15",
            "19:20" to "20:05",
            "20:10" to "20:55",
        ).mapIndexed { i, (s, e) -> PeriodTime(i + 1, LocalTime.parse(s), LocalTime.parse(e)) }

    /** 第 1 周周一（需求文档 6.2）。 */
    val week1Monday: LocalDate = LocalDate.of(2026, 8, 31)
}
