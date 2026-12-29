package app.goke.core.export

import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.FocusSession
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckIn
import app.goke.core.model.Record
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.model.TaskTemplate
import app.goke.core.model.isSafeAttachmentFileName
import app.goke.core.util.MintJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant

/** 备份文件 schema 版本不受当前应用支持。 */
class UnsupportedBackupVersionException(
    val foundVersion: Int,
    val minSupportedVersion: Int = ExportBundle.MIN_SUPPORTED_VERSION,
    val maxSupportedVersion: Int = ExportBundle.MAX_SUPPORTED_VERSION,
) : Exception(
        "Unsupported backup version: $foundVersion (supported: $minSupportedVersion..$maxSupportedVersion)",
    )

/** JSON 导出 / 备份格式。 */
@Serializable
data class ExportBundle(
    val app: String = "goke",
    val version: Int = 1,
    val exportedAt: Long,
    val snapshot: Snapshot,
) {
    fun toJson(pretty: Boolean = true): String = (if (pretty) PRETTY else MintJson).encodeToString(serializer(), normalize(this))

    companion object {
        const val MIN_SUPPORTED_VERSION = 1
        const val MAX_SUPPORTED_VERSION = 1

        private val PRETTY = Json(MintJson) { prettyPrint = true }

        fun fromJson(text: String): ExportBundle {
            val bundle =
                try {
                    MintJson.decodeFromString(serializer(), text)
                } catch (primaryError: Exception) {
                    if (primaryError !is SerializationException && primaryError !is IllegalArgumentException) {
                        throw primaryError
                    }
                    val root =
                        try {
                            MintJson.parseToJsonElement(text).jsonObject
                        } catch (_: Exception) {
                            throw primaryError
                        }
                    validateRawVersion(root)
                    if ("snapshot" !in root &&
                        (root["app"] as? JsonPrimitive)?.contentOrNull == "mintcal-web" &&
                        root["records"] is JsonArray
                    ) {
                        fromLegacyWebJson(root)
                    } else {
                        throw primaryError
                    }
                }
            validateVersion(bundle.version)
            return normalize(bundle)
        }

        private fun validateRawVersion(root: JsonObject) {
            val rawVersion = root["version"] ?: return
            val primitive = rawVersion.jsonPrimitive
            if (primitive.isString) return
            val parsed = primitive.longOrNull ?: return
            if (parsed < MIN_SUPPORTED_VERSION || parsed > MAX_SUPPORTED_VERSION) {
                val found = parsed.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
                throw UnsupportedBackupVersionException(found)
            }
        }

        private fun validateVersion(version: Int) {
            if (version < MIN_SUPPORTED_VERSION || version > MAX_SUPPORTED_VERSION) {
                throw UnsupportedBackupVersionException(version)
            }
        }

        private fun normalize(bundle: ExportBundle): ExportBundle {
            val tasks = bundle.snapshot.tasks
            val courses = bundle.snapshot.courses
            var tasksChanged = false
            var coursesChanged = false
            val normalizedTasks =
                tasks.map { task ->
                    val cleanedAttachments =
                        if (task.attachments.any { !isSafeAttachmentFileName(it.file) }) {
                            task.attachments.filter { isSafeAttachmentFileName(it.file) }
                        } else {
                            task.attachments
                        }
                    val markedImportant = task.important || task.extra["important"] == "true"
                    val normalizedExtra =
                        if (markedImportant && task.extra["important"] != "true") {
                            task.extra + ("important" to "true")
                        } else {
                            task.extra
                        }
                    if (cleanedAttachments !== task.attachments ||
                        markedImportant != task.important ||
                        normalizedExtra !== task.extra
                    ) {
                        tasksChanged = true
                        task.copy(
                            important = markedImportant,
                            extra = normalizedExtra,
                            attachments = cleanedAttachments,
                        )
                    } else {
                        task
                    }
                }
            val normalizedCourses =
                courses.map { course ->
                    if (course.attachments.any { !isSafeAttachmentFileName(it.file) }) {
                        coursesChanged = true
                        course.copy(attachments = course.attachments.filter { isSafeAttachmentFileName(it.file) })
                    } else {
                        course
                    }
                }
            return if (tasksChanged || coursesChanged) {
                bundle.copy(
                    snapshot =
                        bundle.snapshot.copy(
                            tasks = if (tasksChanged) normalizedTasks else tasks,
                            courses = if (coursesChanged) normalizedCourses else courses,
                        ),
                )
            } else {
                bundle
            }
        }

        private fun fromLegacyWebJson(root: JsonObject): ExportBundle {
            val exportedAt =
                root["exportedAt"]?.jsonPrimitive?.let { p ->
                    p.longOrNull ?: p.contentOrNull?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
                } ?: 0L
            val semesters = mutableListOf<Semester>()
            val courses = mutableListOf<Course>()
            val exceptions = mutableListOf<CourseException>()
            val events = mutableListOf<Event>()
            val tasks = mutableListOf<Task>()
            val lists = mutableListOf<TaskList>()
            val focusSessions = mutableListOf<FocusSession>()
            val taskTemplates = mutableListOf<TaskTemplate>()
            val habits = mutableListOf<Habit>()
            val habitCheckIns = mutableListOf<HabitCheckIn>()
            for (el in root.getValue("records").jsonArray) {
                val rec = runCatching { MintJson.decodeFromJsonElement(Record.serializer(), el) }.getOrNull() ?: continue
                when (rec) {
                    is Semester -> semesters += rec
                    is Course -> courses += rec
                    is CourseException -> exceptions += rec
                    is Event -> events += rec
                    is Task -> tasks += rec
                    is TaskList -> lists += rec
                    is FocusSession -> focusSessions += rec
                    is TaskTemplate -> taskTemplates += rec
                    is Habit -> habits += rec
                    is HabitCheckIn -> habitCheckIns += rec
                }
            }
            return ExportBundle(
                app = "mintcal-web",
                version = 1,
                exportedAt = exportedAt,
                snapshot = Snapshot(semesters, courses, exceptions, events, tasks, lists, focusSessions, taskTemplates, habits, habitCheckIns),
            )
        }
    }
}
