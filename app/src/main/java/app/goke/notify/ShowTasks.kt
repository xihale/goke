package app.goke.notify

import android.content.Context
import app.goke.R
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.show.ShowInfo
import app.goke.core.show.ShowParser
import app.goke.core.util.Ids
import java.time.format.DateTimeFormatter

object ShowTasks {
    /** 演出默认日程时长（分钟）：2 小时，符合课表网格 ≤3h 专注块规范。 */
    const val DEFAULT_DURATION_MINUTES = 120

    /** 演出默认提前提醒（分钟）：提前 1.5 小时、提前 3 小时、提前 1 天。 */
    val DEFAULT_REMIND_MINUTES: List<Int> = listOf(90, 180, 1440)

    private val START_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

    fun formatStart(info: ShowInfo): String = info.start.format(START_STAMP)

    fun build(
        ctx: Context,
        info: ShowInfo,
    ): Task {
        val extra =
            buildMap {
                put("kind", "SHOW")
                put("important", "true")
                put("showKey", info.dedupKey)
                if (info.platform.isNotBlank()) put("platform", info.platform)
                if (info.venue.isNotBlank()) put("location", info.venue)
                if (info.ticketUrl.isNotBlank()) put("ticketUrl", info.ticketUrl)
            }
        return Task(
            id = Ids.next(),
            title = info.title,
            note = ShowParser.redact(info.raw),
            tags = listOf(ctx.getString(R.string.show_tag)),
            priority = 3,
            due = info.start.plusMinutes(DEFAULT_DURATION_MINUTES.toLong()),
            dueHasTime = true,
            blockStart = info.start,
            blockMinutes = DEFAULT_DURATION_MINUTES,
            remindMinutes = DEFAULT_REMIND_MINUTES.first(),
            remindMinutesList = DEFAULT_REMIND_MINUTES,
            remindPersistent = true,
            important = true,
            source = Source.IMPORT,
            extra = extra,
        )
    }
}
