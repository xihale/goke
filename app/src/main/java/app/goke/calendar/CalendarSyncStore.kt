package app.goke.calendar

import android.content.Context
import android.content.SharedPreferences
import app.goke.core.sync.CalendarTaskLink
import app.goke.core.sync.CourseExportLink
import app.goke.core.util.MintJson
import kotlinx.serialization.builtins.ListSerializer

data class CalendarSyncPrefs(
    val enabled: Boolean = false,
    val selectedCalendarIds: Set<Long> = emptySet(),
    val primaryCalendarId: Long? = null,
    val exportCourses: Boolean = false,
    val lastSyncAt: Long? = null,
)

/** 系统日历同步配置与本地映射表存储（不进入云端 Snapshot，避免跨设备日历 ID 冲突）。 */
class CalendarSyncStore(
    context: Context,
    prefsName: String = "calendar_sync",
    private val courseLinksDecoder: (String) -> List<CourseExportLink> = DEFAULT_COURSE_LINKS_DECODER,
    private val taskLinksDecoder: (String) -> List<CalendarTaskLink> = DEFAULT_TASK_LINKS_DECODER,
) {
    private val sp: SharedPreferences = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val taskLinksLock = Any()
    private val courseLinksLock = Any()

    @Volatile
    private var cachedTaskLinks: List<CalendarTaskLink>? = null

    @Volatile
    private var cachedCourseLinks: List<CourseExportLink>? = null

    @Volatile
    private var cachedHasCourseLinks: Boolean? = null

    fun readPrefs(): CalendarSyncPrefs {
        val ids =
            sp
                .getStringSet("selected_ids", emptySet())
                .orEmpty()
                .mapNotNull { it.toLongOrNull() }
                .toSet()
        val primary = sp.getLong("primary_id", -1L).takeIf { it >= 0L }
        val lastAt = sp.getLong("last_sync_at", -1L).takeIf { it > 0L }
        return CalendarSyncPrefs(
            enabled = sp.getBoolean("enabled", false),
            selectedCalendarIds = ids,
            primaryCalendarId = primary,
            exportCourses = sp.getBoolean("export_courses", false),
            lastSyncAt = lastAt,
        )
    }

    fun writePrefs(prefs: CalendarSyncPrefs) {
        sp
            .edit()
            .putBoolean("enabled", prefs.enabled)
            .putStringSet("selected_ids", prefs.selectedCalendarIds.map { it.toString() }.toSet())
            .putLong("primary_id", prefs.primaryCalendarId ?: -1L)
            .putBoolean("export_courses", prefs.exportCourses)
            .putLong("last_sync_at", prefs.lastSyncAt ?: -1L)
            .apply()
    }

    fun hasCourseLinks(): Boolean {
        cachedCourseLinks?.let { return it.isNotEmpty() }
        cachedHasCourseLinks?.let { return it }
        val raw = sp.getString(KEY_COURSE_LINKS, null)?.trim()
        val has = !raw.isNullOrEmpty() && raw != "[]"
        cachedHasCourseLinks = has
        return has
    }

    fun loadTaskLinks(): List<CalendarTaskLink> {
        cachedTaskLinks?.let { return it }
        return synchronized(taskLinksLock) {
            cachedTaskLinks?.let { return@synchronized it }
            val raw = sp.getString(KEY_TASK_LINKS, null)
            val decoded =
                if (raw == null) {
                    emptyList()
                } else {
                    runCatching { taskLinksDecoder(raw) }.getOrDefault(emptyList())
                }
            cachedTaskLinks = decoded
            decoded
        }
    }

    fun saveTaskLinks(links: List<CalendarTaskLink>) {
        val snapshot = links.toList()
        val raw = MintJson.encodeToString(ListSerializer(CalendarTaskLink.serializer()), snapshot)
        synchronized(taskLinksLock) {
            cachedTaskLinks = snapshot
            sp.edit().putString(KEY_TASK_LINKS, raw).apply()
        }
    }

    fun loadCourseLinks(): List<CourseExportLink> {
        cachedCourseLinks?.let { return it }
        return synchronized(courseLinksLock) {
            cachedCourseLinks?.let { return@synchronized it }
            val raw = sp.getString(KEY_COURSE_LINKS, null)
            val decoded =
                if (raw == null) {
                    emptyList()
                } else {
                    runCatching { courseLinksDecoder(raw) }.getOrDefault(emptyList())
                }
            cachedCourseLinks = decoded
            cachedHasCourseLinks = decoded.isNotEmpty()
            decoded
        }
    }

    fun saveCourseLinks(links: List<CourseExportLink>) {
        val snapshot = links.toList()
        val raw = MintJson.encodeToString(ListSerializer(CourseExportLink.serializer()), snapshot)
        synchronized(courseLinksLock) {
            cachedCourseLinks = snapshot
            cachedHasCourseLinks = snapshot.isNotEmpty()
            sp.edit().putString(KEY_COURSE_LINKS, raw).apply()
        }
    }

    companion object {
        private const val KEY_TASK_LINKS = "task_links"
        private const val KEY_COURSE_LINKS = "course_links"

        private val DEFAULT_TASK_LINKS_DECODER: (String) -> List<CalendarTaskLink> = { raw ->
            MintJson.decodeFromString(ListSerializer(CalendarTaskLink.serializer()), raw)
        }

        private val DEFAULT_COURSE_LINKS_DECODER: (String) -> List<CourseExportLink> = { raw ->
            MintJson.decodeFromString(ListSerializer(CourseExportLink.serializer()), raw)
        }
    }
}
