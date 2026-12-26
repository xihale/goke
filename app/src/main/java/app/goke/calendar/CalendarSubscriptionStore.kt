package app.goke.calendar

import android.content.Context
import app.goke.core.model.Event
import app.goke.core.subscription.CalendarSubscription
import app.goke.core.util.MintJson
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class CalendarSubscriptionStorePayload(
    val subscriptions: List<CalendarSubscription> = emptyList(),
    val eventsBySubscription: Map<String, List<Event>> = emptyMap(),
)

/**
 * 独立的远程 ICS 订阅本地存储：
 * 持久化到应用私有文件 `calendar_subscriptions.json`（临时文件写入 + 原子重命名），
 * 与可编辑的 `Snapshot.events` 完全隔离，避免污染撤销历史与系统日历双向同步。
 */
open class CalendarSubscriptionStore(
    private val file: File,
) {
    constructor(context: Context) : this(File(context.filesDir, FILE_NAME))

    @Synchronized
    open fun load(): CalendarSubscriptionStorePayload {
        if (!file.exists()) return CalendarSubscriptionStorePayload()
        return runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) {
                CalendarSubscriptionStorePayload()
            } else {
                MintJson.decodeFromString(CalendarSubscriptionStorePayload.serializer(), raw)
            }
        }.getOrDefault(CalendarSubscriptionStorePayload())
    }

    @Synchronized
    open fun save(payload: CalendarSubscriptionStorePayload) {
        val parent = file.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tmp = File(parent, "${file.name}.tmp")
        val encoded = MintJson.encodeToString(CalendarSubscriptionStorePayload.serializer(), payload)
        tmp.writeText(encoded, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(encoded, Charsets.UTF_8)
            tmp.delete()
        }
    }

    companion object {
        private const val FILE_NAME = "calendar_subscriptions.json"
    }
}
