package app.goke.calendar

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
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
class CalendarSyncStore internal constructor(
    private val sp: SharedPreferences,
    private val courseLinksDecoder: (String) -> List<CourseExportLink> = DEFAULT_COURSE_LINKS_DECODER,
    private val taskLinksDecoder: (String) -> List<CalendarTaskLink> = DEFAULT_TASK_LINKS_DECODER,
    private val courseLinksEncoder: (List<CourseExportLink>) -> String = DEFAULT_COURSE_LINKS_ENCODER,
    private val taskLinksEncoder: (List<CalendarTaskLink>) -> String = DEFAULT_TASK_LINKS_ENCODER,
) {
    constructor(
        context: Context,
        prefsName: String = DEFAULT_PREFS_NAME,
        courseLinksDecoder: (String) -> List<CourseExportLink> = DEFAULT_COURSE_LINKS_DECODER,
        taskLinksDecoder: (String) -> List<CalendarTaskLink> = DEFAULT_TASK_LINKS_DECODER,
        courseLinksEncoder: (List<CourseExportLink>) -> String = DEFAULT_COURSE_LINKS_ENCODER,
        taskLinksEncoder: (List<CalendarTaskLink>) -> String = DEFAULT_TASK_LINKS_ENCODER,
    ) : this(
        sp = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE),
        courseLinksDecoder = courseLinksDecoder,
        taskLinksDecoder = taskLinksDecoder,
        courseLinksEncoder = courseLinksEncoder,
        taskLinksEncoder = taskLinksEncoder,
    )

    private val prefsLock = Any()
    private val taskLinksLock = Any()
    private val courseLinksLock = Any()

    @Volatile
    private var cachedPrefs: CalendarSyncPrefs? = null

    @Volatile
    private var cachedTaskLinks: List<CalendarTaskLink>? = null

    @Volatile
    private var cachedCourseLinks: List<CourseExportLink>? = null

    @Volatile
    private var cachedHasCourseLinks: Boolean? = null

    fun readPrefs(): CalendarSyncPrefs {
        cachedPrefs?.let { return it }
        return synchronized(prefsLock) {
            cachedPrefs?.let { return@synchronized it }
            val ids =
                sp
                    .getStringSet("selected_ids", emptySet())
                    .orEmpty()
                    .mapNotNull { it.toLongOrNull() }
                    .toSet()
            val primary = sp.getLong("primary_id", -1L).takeIf { it >= 0L }
            val lastAt = sp.getLong("last_sync_at", -1L).takeIf { it > 0L }
            CalendarSyncPrefs(
                enabled = sp.getBoolean(KEY_ENABLED, false),
                selectedCalendarIds = ids,
                primaryCalendarId = primary,
                exportCourses = sp.getBoolean("export_courses", false),
                lastSyncAt = lastAt,
            ).also { cachedPrefs = it }
        }
    }

    fun writePrefs(prefs: CalendarSyncPrefs) {
        val normalized = prefs.copy(selectedCalendarIds = prefs.selectedCalendarIds.toSet())
        synchronized(prefsLock) {
            if (cachedPrefs == normalized) return
            cachedPrefs = normalized
            sp.edit {
                putBoolean(KEY_ENABLED, normalized.enabled)
                putStringSet("selected_ids", normalized.selectedCalendarIds.map { it.toString() }.toSet())
                putLong("primary_id", normalized.primaryCalendarId ?: -1L)
                putBoolean("export_courses", normalized.exportCourses)
                putLong("last_sync_at", normalized.lastSyncAt ?: -1L)
            }
        }
    }

    fun readSuppressWorkerUntil(): Long = sp.getLong(KEY_SUPPRESS_WORKER_UNTIL, 0L)

    fun writeSuppressWorkerUntil(untilMillis: Long) {
        if (readSuppressWorkerUntil() == untilMillis) return
        sp.edit { putLong(KEY_SUPPRESS_WORKER_UNTIL, untilMillis) }
    }

    fun readSyncWatermark(): String? = sp.getString(KEY_SYNC_WATERMARK, null)

    fun writeSyncWatermark(watermark: String) {
        if (readSyncWatermark() == watermark) return
        sp.edit { putString(KEY_SYNC_WATERMARK, watermark) }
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
        synchronized(taskLinksLock) {
            if (cachedTaskLinks == snapshot) return
            val raw = taskLinksEncoder(snapshot)
            cachedTaskLinks = snapshot
            sp.edit { putString(KEY_TASK_LINKS, raw) }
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
        synchronized(courseLinksLock) {
            if (cachedCourseLinks == snapshot) return
            val raw = courseLinksEncoder(snapshot)
            cachedCourseLinks = snapshot
            cachedHasCourseLinks = snapshot.isNotEmpty()
            sp.edit { putString(KEY_COURSE_LINKS, raw) }
        }
    }

    companion object {
        const val DEFAULT_PREFS_NAME = "calendar_sync"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_TASK_LINKS = "task_links"
        private const val KEY_COURSE_LINKS = "course_links"
        private const val KEY_SUPPRESS_WORKER_UNTIL = "suppress_worker_until"
        private const val KEY_SYNC_WATERMARK = "sync_watermark"

        fun shouldSyncOnLocalChange(
            context: Context,
            prefsName: String = DEFAULT_PREFS_NAME,
        ): Boolean {
            val sp = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            if (sp.getBoolean(KEY_ENABLED, false)) return true
            val rawCourseLinks = sp.getString(KEY_COURSE_LINKS, null)?.trim()
            return !rawCourseLinks.isNullOrEmpty() && rawCourseLinks != "[]"
        }

        private val DEFAULT_TASK_LINKS_DECODER: (String) -> List<CalendarTaskLink> = { raw ->
            MintJson.decodeFromString(ListSerializer(CalendarTaskLink.serializer()), raw)
        }

        private val DEFAULT_COURSE_LINKS_DECODER: (String) -> List<CourseExportLink> = { raw ->
            MintJson.decodeFromString(ListSerializer(CourseExportLink.serializer()), raw)
        }

        private val DEFAULT_TASK_LINKS_ENCODER: (List<CalendarTaskLink>) -> String = { links ->
            MintJson.encodeToString(ListSerializer(CalendarTaskLink.serializer()), links)
        }

        private val DEFAULT_COURSE_LINKS_ENCODER: (List<CourseExportLink>) -> String = { links ->
            MintJson.encodeToString(ListSerializer(CourseExportLink.serializer()), links)
        }
    }
}
