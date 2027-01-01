package app.goke.calendar

import android.content.Context
import app.goke.core.model.Event
import app.goke.core.subscription.CalendarSubscription
import app.goke.core.util.MintJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.util.Base64

@Serializable
data class CalendarSubscriptionStorePayload(
    val subscriptions: List<CalendarSubscription> = emptyList(),
    val eventsBySubscription: Map<String, List<Event>> = emptyMap(),
)

@Serializable
private data class CalendarSubscriptionIndexPayload(
    val subscriptions: List<CalendarSubscription> = emptyList(),
)

/**
 * 独立的远程 ICS 订阅本地存储：
 * - 订阅元数据索引持久化到应用私有文件 `calendar_subscriptions.json`；
 * - 各订阅缓存日程按订阅拆分为独立文件存放在同级目录 `calendar_subscription_events/`；
 * - 所有写入均采用临时文件 + 原子重命名语义，并与可编辑的 `Snapshot.events` 完全隔离。
 */
open class CalendarSubscriptionStore(
    private val file: File,
) {
    constructor(context: Context) : this(File(context.filesDir, FILE_NAME))

    internal val eventsDir: File
        get() = file.parentFile?.let { File(it, EVENTS_DIR_NAME) } ?: File(EVENTS_DIR_NAME)

    internal fun eventCacheFile(subscriptionId: String): File = File(eventsDir, eventCacheFileName(subscriptionId))

    @Synchronized
    open fun load(): CalendarSubscriptionStorePayload {
        if (!file.exists()) {
            pruneOrphanedEventFilesLocked(emptySet())
            return CalendarSubscriptionStorePayload()
        }
        val decoded =
            runCatching {
                val raw = file.readText(Charsets.UTF_8)
                if (raw.isBlank()) {
                    CalendarSubscriptionStorePayload()
                } else {
                    MintJson.decodeFromString(CalendarSubscriptionStorePayload.serializer(), raw)
                }
            }.getOrDefault(CalendarSubscriptionStorePayload())

        val subscriptions = decoded.subscriptions
        val validIds = subscriptions.mapTo(HashSet()) { it.id }

        if (decoded.eventsBySubscription.isNotEmpty()) {
            val migratedEvents = LinkedHashMap<String, List<Event>>()
            for (sub in subscriptions) {
                val legacyEvents = decoded.eventsBySubscription[sub.id]
                if (!legacyEvents.isNullOrEmpty()) {
                    writeSubscriptionEventsLocked(sub.id, legacyEvents)
                    migratedEvents[sub.id] = legacyEvents
                } else {
                    readSubscriptionEventsLocked(sub.id)?.let { existing ->
                        migratedEvents[sub.id] = existing
                    }
                }
            }
            writeMetadataLocked(subscriptions)
            pruneOrphanedEventFilesLocked(validIds)
            return CalendarSubscriptionStorePayload(
                subscriptions = subscriptions,
                eventsBySubscription = migratedEvents,
            )
        }

        pruneOrphanedEventFilesLocked(validIds)
        val loadedEvents = LinkedHashMap<String, List<Event>>()
        for (sub in subscriptions) {
            readSubscriptionEventsLocked(sub.id)?.let { events ->
                loadedEvents[sub.id] = events
            }
        }
        return CalendarSubscriptionStorePayload(
            subscriptions = subscriptions,
            eventsBySubscription = loadedEvents,
        )
    }

    @Synchronized
    open fun saveMetadata(subscriptions: List<CalendarSubscription>) {
        writeMetadataLocked(subscriptions)
    }

    @Synchronized
    open fun saveSubscriptionEvents(
        subscriptionId: String,
        events: List<Event>,
    ) {
        writeSubscriptionEventsLocked(subscriptionId, events)
    }

    @Synchronized
    open fun deleteSubscriptionEvents(subscriptionId: String) {
        deleteSubscriptionEventsLocked(subscriptionId)
    }

    @Synchronized
    open fun save(payload: CalendarSubscriptionStorePayload) {
        val validIds = payload.subscriptions.mapTo(HashSet()) { it.id }
        for (sub in payload.subscriptions) {
            val events = payload.eventsBySubscription[sub.id]
            if (events != null) {
                writeSubscriptionEventsLocked(sub.id, events)
            } else {
                deleteSubscriptionEventsLocked(sub.id)
            }
        }
        writeMetadataLocked(payload.subscriptions)
        pruneOrphanedEventFilesLocked(validIds)
    }

    private fun writeMetadataLocked(subscriptions: List<CalendarSubscription>) {
        val encoded =
            MintJson.encodeToString(
                CalendarSubscriptionIndexPayload.serializer(),
                CalendarSubscriptionIndexPayload(subscriptions = subscriptions),
            )
        writeAtomically(file, encoded)
    }

    private fun writeSubscriptionEventsLocked(
        subscriptionId: String,
        events: List<Event>,
    ) {
        val encoded = MintJson.encodeToString(EVENTS_LIST_SERIALIZER, events)
        writeAtomically(eventCacheFile(subscriptionId), encoded)
    }

    private fun readSubscriptionEventsLocked(subscriptionId: String): List<Event>? {
        val eventFile = eventCacheFile(subscriptionId)
        if (!eventFile.exists()) return null
        return runCatching {
            val raw = eventFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) {
                emptyList()
            } else {
                MintJson.decodeFromString(EVENTS_LIST_SERIALIZER, raw)
            }
        }.getOrNull()
    }

    private fun deleteSubscriptionEventsLocked(subscriptionId: String) {
        val target = eventCacheFile(subscriptionId)
        if (target.exists()) {
            target.delete()
        }
        val tmp = tempFileFor(target)
        if (tmp.exists()) {
            tmp.delete()
        }
    }

    private fun pruneOrphanedEventFilesLocked(validSubscriptionIds: Set<String>) {
        val dir = eventsDir
        if (!dir.exists() || !dir.isDirectory) return
        val expectedNames = validSubscriptionIds.mapTo(HashSet()) { eventCacheFileName(it) }
        for (child in dir.listFiles().orEmpty()) {
            if (child.isFile && child.name !in expectedNames) {
                child.delete()
            }
        }
    }

    private fun writeAtomically(
        target: File,
        content: String,
    ) {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tmp = tempFileFor(target)
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun tempFileFor(target: File): File = target.parentFile?.let { File(it, "${target.name}.tmp") } ?: File("${target.name}.tmp")

    companion object {
        private const val FILE_NAME = "calendar_subscriptions.json"
        internal const val EVENTS_DIR_NAME = "calendar_subscription_events"
        private const val EVENT_FILE_PREFIX = "feed_"
        private const val EVENT_FILE_SUFFIX = ".json"
        private val EVENTS_LIST_SERIALIZER = ListSerializer(Event.serializer())

        internal fun hasPersistedFile(context: Context): Boolean = File(context.filesDir, FILE_NAME).exists()

        internal fun eventCacheFileName(subscriptionId: String): String {
            val encoded =
                Base64
                    .getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(subscriptionId.toByteArray(Charsets.UTF_8))
            return "$EVENT_FILE_PREFIX$encoded$EVENT_FILE_SUFFIX"
        }
    }
}
