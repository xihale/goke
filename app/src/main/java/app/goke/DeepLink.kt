package app.goke

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import java.time.LocalDate

/** 从外部（通知、小组件、桌面快捷方式、磁贴、分享菜单、划词）进入应用时要做的事。 */
sealed interface DeepLink {
    /** 打开某条待办的底部抽屉。 */
    data class Task(
        val id: String,
    ) : DeepLink

    /** 打开某门课程的详情/编辑页。 */
    data class Course(
        val id: String,
    ) : DeepLink

    /** 新建待办；[text] 会按快速添加语法解析后带进编辑页，可为空。 */
    data class Add(
        val text: String,
        val courseId: String? = null,
    ) : DeepLink

    data object Today : DeepLink

    data object Todo : DeepLink

    data object Timetable : DeepLink

    data class Calendar(
        val date: LocalDate? = null,
    ) : DeepLink

    data object Parcel : DeepLink

    data object HotWater : DeepLink

    data object JxfwNotices : DeepLink

    data object Grades : DeepLink

    data object Exams : DeepLink

    /** 打开倒数日中心；[openCreate] 为 true 时直接拉起新建倒数日抽屉。 */
    data class Countdowns(
        val openCreate: Boolean = false,
    ) : DeepLink

    /** 打开课表分享链接/分享码导入页。 */
    data class ShareImport(
        val input: String,
    ) : DeepLink

    /** 打开任务专注计时页。 */
    data class FocusTimer(
        val taskId: String? = null,
    ) : DeepLink

    /** 打开习惯列表页。 */
    data object Habits : DeepLink

    /** 打开指定习惯详情页。 */
    data class HabitDetail(
        val id: String,
    ) : DeepLink
}

object DeepLinks {
    const val SCHEME = "goke"
    const val ACTION_ADD = "app.goke.action.ADD_TASK"

    fun taskUri(id: String): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("task")
            .appendPath(id)
            .build()

    fun courseUri(id: String): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("course")
            .appendPath(id)
            .build()

    fun addUri(
        text: String? = null,
        courseId: String? = null,
    ): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("add")
            .apply {
                if (!text.isNullOrBlank()) appendQueryParameter("text", text)
                if (!courseId.isNullOrBlank()) appendQueryParameter("courseId", courseId)
            }.build()

    fun todayUri(): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("today")
            .build()

    fun todoUri(): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("todo")
            .build()

    fun timetableUri(): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("timetable")
            .build()

    fun calendarUri(date: LocalDate? = null): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("calendar")
            .apply {
                if (date != null) appendQueryParameter("date", date.toString())
            }.build()

    fun parcelUri(): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("parcel")
            .build()

    fun hotWaterUri(): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("hotwater")
            .build()

    fun jxfwNoticesUri(): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("jxfw-notices")
            .build()

    fun gradesUri(): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("grades")
            .build()

    fun examsUri(): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("exams")
            .build()

    fun countdownsUri(openCreate: Boolean = false): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("countdowns")
            .apply {
                if (openCreate) appendQueryParameter("create", "1")
            }.build()

    fun focusTimerUri(taskId: String? = null): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("focus")
            .apply {
                if (!taskId.isNullOrBlank()) appendPath(taskId)
            }.build()

    fun habitsUri(): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("habits")
            .build()

    fun habitDetailUri(id: String): Uri =
        Uri
            .Builder()
            .scheme(SCHEME)
            .authority("habit")
            .appendPath(id)
            .build()

    fun parseUri(uri: Uri): DeepLink? {
        if (uri.scheme != SCHEME) return null
        return when (uri.host) {
            "task" -> {
                uri.lastPathSegment?.takeIf { it.isNotBlank() }?.let { DeepLink.Task(it) }
            }

            "course" -> {
                uri.lastPathSegment?.takeIf { it.isNotBlank() }?.let { DeepLink.Course(it) }
            }

            "add" -> {
                DeepLink.Add(uri.getQueryParameter("text").orEmpty(), uri.getQueryParameter("courseId")?.takeIf { it.isNotBlank() })
            }

            "today" -> {
                DeepLink.Today
            }

            "todo" -> {
                DeepLink.Todo
            }

            "timetable" -> {
                DeepLink.Timetable
            }

            "calendar" -> {
                val date = uri.getQueryParameter("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                DeepLink.Calendar(date)
            }

            "parcel" -> {
                DeepLink.Parcel
            }

            "hotwater" -> {
                DeepLink.HotWater
            }

            "jxfw-notices" -> {
                DeepLink.JxfwNotices
            }

            "grades" -> {
                DeepLink.Grades
            }

            "exams" -> {
                DeepLink.Exams
            }

            "countdowns", "countdown" -> {
                val create =
                    uri.getQueryParameter("create")?.let { it == "1" || it.equals("true", ignoreCase = true) } == true
                DeepLink.Countdowns(openCreate = create)
            }

            "share" -> {
                val input =
                    uri.getQueryParameter("url")?.takeIf { it.isNotBlank() }
                        ?: uri.getQueryParameter("code")?.takeIf { it.isNotBlank() }
                        ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
                        ?: uri.toString()
                DeepLink.ShareImport(input)
            }

            "focus" -> {
                DeepLink.FocusTimer(uri.lastPathSegment?.takeIf { it.isNotBlank() })
            }

            "habits" -> {
                DeepLink.Habits
            }

            "habit" -> {
                uri.lastPathSegment?.takeIf { it.isNotBlank() }?.let { DeepLink.HabitDetail(it) } ?: DeepLink.Habits
            }

            else -> {
                null
            }
        }
    }

    /** 不是深链的意图（导入文件等）返回 null，交给原有流程。 */
    fun parse(intent: Intent): DeepLink? =
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let(::parseUri)
            }

            ACTION_ADD -> {
                DeepLink.Add(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
            }

            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/plain") == true && !intent.hasExtra(Intent.EXTRA_STREAM)) {
                    DeepLink.Add(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
                } else {
                    null
                }
            }

            Intent.ACTION_PROCESS_TEXT -> {
                DeepLink.Add(intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty())
            }

            else -> {
                null
            }
        }

    /** 长按桌面图标出现的快捷方式（用动态快捷方式，避免静态 XML 写死调试包的包名）。 */
    fun publishShortcuts(ctx: Context) {
        fun shortcut(
            id: String,
            label: Int,
            uri: Uri,
        ): ShortcutInfoCompat =
            ShortcutInfoCompat
                .Builder(ctx, id)
                .setShortLabel(ctx.getString(label))
                .setIcon(IconCompat.createWithResource(ctx, R.drawable.ic_shortcut_mint))
                .setIntent(Intent(Intent.ACTION_VIEW, uri, ctx, MainActivity::class.java))
                .build()
        runCatching {
            ShortcutManagerCompat.setDynamicShortcuts(
                ctx,
                listOf(
                    shortcut("add_task", R.string.shortcut_add_task, addUri()),
                    shortcut("today", R.string.shortcut_today, todayUri()),
                    shortcut("focus", R.string.shortcut_focus, focusTimerUri()),
                ),
            )
        }
    }
}
