package app.goke.core.importer

import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.util.IdGenerator
import java.time.LocalTime

internal data class CourseSlotKey(
    val name: String,
    val teacher: String,
    val room: String,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val note: String = "",
    val startTime: LocalTime? = null,
    val endTime: LocalTime? = null,
)

/**
 * Shared internal accumulator for timetable importers: deduplicates course slots by [CourseSlotKey],
 * merges weeks into sorted sets while preserving insertion order, assigns palette colors, and builds
 * a [TimetableImport].
 */
internal class CourseSlotAccumulator {
    private val weeksByKey = LinkedHashMap<CourseSlotKey, MutableSet<Int>>()
    private val remindByKey = HashMap<CourseSlotKey, Int>()

    fun isEmpty(): Boolean = weeksByKey.isEmpty()

    fun add(
        key: CourseSlotKey,
        week: Int,
        remindMinutes: Int? = null,
    ) {
        weeksByKey.getOrPut(key) { sortedSetOf() } += week
        setReminder(key, remindMinutes)
    }

    fun add(
        key: CourseSlotKey,
        weeks: Iterable<Int>,
        remindMinutes: Int? = null,
    ) {
        val iterator = weeks.iterator()
        if (!iterator.hasNext()) return
        val weekSet = weeksByKey.getOrPut(key) { sortedSetOf() }
        while (iterator.hasNext()) {
            weekSet += iterator.next()
        }
        setReminder(key, remindMinutes)
    }

    fun build(
        semester: Semester,
        now: Long,
        ids: IdGenerator,
        skipped: List<String> = emptyList(),
    ): TimetableImport {
        val colors = Palette.assign(weeksByKey.keys.map { it.name })
        val courses =
            weeksByKey.map { (k, weeks) ->
                Course(
                    id = ids.next(),
                    semesterId = semester.id,
                    name = k.name,
                    teacher = k.teacher,
                    room = k.room,
                    dayOfWeek = k.dayOfWeek,
                    startPeriod = k.startPeriod,
                    endPeriod = k.endPeriod,
                    weeks = weeks.toSortedSet(),
                    colorIndex = colors[k.name] ?: 0,
                    remindMinutes = remindByKey[k],
                    note = k.note,
                    source = Source.IMPORT,
                    updatedAt = now,
                    startTime = k.startTime,
                    endTime = k.endTime,
                )
            }
        val maxWeek = courses.flatMap { it.weeks }.maxOrNull() ?: 0
        return TimetableImport(courses = courses, maxWeek = maxWeek, skipped = skipped)
    }

    private fun setReminder(
        key: CourseSlotKey,
        remindMinutes: Int?,
    ) {
        if (remindMinutes != null) {
            remindByKey[key] = remindMinutes
        } else {
            remindByKey.remove(key)
        }
    }
}
