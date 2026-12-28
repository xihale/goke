package app.goke.core.subscription

import app.goke.core.importer.IcsImporter
import app.goke.core.importer.IcsParser
import app.goke.core.importer.ImportError
import app.goke.core.importer.ImportResult
import app.goke.core.importer.Palette
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Source
import kotlinx.serialization.Serializable
import java.net.URI
import java.time.ZoneId

/** 远程 ICS 订阅的刷新周期。 */
@Serializable
enum class SubscriptionRefreshInterval(
    val hours: Int,
) {
    HOURS_6(6),
    HOURS_12(12),
    HOURS_24(24),
    MANUAL(0),
    ;

    val intervalMillis: Long?
        get() = if (hours > 0) hours * 60L * 60L * 1000L else null

    val isAutomatic: Boolean
        get() = hours > 0
}

/** 单个远程 ICS 日历订阅的元数据与同步状态（独立于 Snapshot.events 存储）。 */
@Serializable
data class CalendarSubscription(
    val id: String,
    val url: String,
    val title: String,
    val colorIndex: Int = 0,
    val enabled: Boolean = true,
    val refreshInterval: SubscriptionRefreshInterval = SubscriptionRefreshInterval.HOURS_12,
    val allowInsecureHttp: Boolean = false,
    val etag: String? = null,
    val lastModified: String? = null,
    val lastCheckedAt: Long? = null,
    val lastSyncedAt: Long? = null,
    val eventCount: Int = 0,
    val lastError: String? = null,
) {
    /** 当前时刻是否已到自动刷新窗口。 */
    fun isDue(nowMillis: Long): Boolean {
        if (!enabled) return false
        val intervalMs = refreshInterval.intervalMillis ?: return false
        val checkedAt = lastCheckedAt ?: return true
        return nowMillis - checkedAt >= intervalMs
    }
}

/** 从远程 ICS 订阅解析出的只读叠加日程。 */
data class SubscribedEvent(
    val subscriptionId: String,
    val subscriptionTitle: String,
    val event: Event,
)

/** URL 校验与规范化结果。 */
sealed interface UrlValidationResult {
    data class Valid(
        val normalizedUrl: String,
        val isInsecureHttp: Boolean,
        val suggestedTitle: String,
    ) : UrlValidationResult

    data class Invalid(
        val reason: UrlInvalidReason,
    ) : UrlValidationResult
}

enum class UrlInvalidReason {
    EMPTY,
    UNSUPPORTED_SCHEME,
    MALFORMED,
    INSECURE_HTTP_REQUIRES_CONFIRMATION,
}

/**
 * ICS 订阅链接规范化与安全校验：
 * - 自动将 `webcal://` 转为 `https://`；
 * - 默认仅放行 `https://`，`http://` 需用户显式确认后才允许保存；
 * - 拒绝空串、缺失主机名或其他协议（如 `file://`、`javascript:`）。
 */
object SubscriptionUrlValidator {
    fun validate(
        rawUrl: String,
        allowInsecureHttp: Boolean = false,
    ): UrlValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return UrlValidationResult.Invalid(UrlInvalidReason.EMPTY)

        val normalized =
            when {
                trimmed.startsWith("webcal://", ignoreCase = true) -> {
                    "https://" + trimmed.substring("webcal://".length)
                }

                trimmed.startsWith("webcals://", ignoreCase = true) -> {
                    "https://" + trimmed.substring("webcals://".length)
                }

                else -> {
                    trimmed
                }
            }

        val uri =
            runCatching { URI(normalized) }.getOrNull()
                ?: return UrlValidationResult.Invalid(UrlInvalidReason.MALFORMED)
        val scheme = uri.scheme?.lowercase() ?: return UrlValidationResult.Invalid(UrlInvalidReason.UNSUPPORTED_SCHEME)
        if (scheme != "https" && scheme != "http") {
            return UrlValidationResult.Invalid(UrlInvalidReason.UNSUPPORTED_SCHEME)
        }
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return UrlValidationResult.Invalid(UrlInvalidReason.MALFORMED)

        return when (scheme) {
            "https" -> {
                UrlValidationResult.Valid(
                    normalizedUrl = normalized,
                    isInsecureHttp = false,
                    suggestedTitle = suggestTitle(host, uri.path),
                )
            }

            else -> {
                if (!allowInsecureHttp) {
                    UrlValidationResult.Invalid(UrlInvalidReason.INSECURE_HTTP_REQUIRES_CONFIRMATION)
                } else {
                    UrlValidationResult.Valid(
                        normalizedUrl = normalized,
                        isInsecureHttp = true,
                        suggestedTitle = suggestTitle(host, uri.path),
                    )
                }
            }
        }
    }

    private fun suggestTitle(
        host: String,
        path: String?,
    ): String {
        val lastSeg =
            path
                ?.substringAfterLast('/')
                ?.removeSuffix(".ics")
                ?.removeSuffix(".ICS")
                ?.trim()
                ?.takeIf { it.isNotBlank() && it.length <= 40 && !it.equals("basic", ignoreCase = true) }
        return lastSeg ?: host
    }
}

data class ParsedSubscriptionFeed(
    val calendarName: String?,
    val events: List<Event>,
)

/**
 * 复用 [IcsParser] 与 [IcsImporter.toEvents]，将远程 ICS 文本解析为带确定性只读 ID 与订阅配色的 [Event] 列表。
 */
object IcsSubscriptionParser {
    const val SUBSCRIBED_ID_PREFIX = "sub:"

    fun isSubscribedEventId(id: String): Boolean = id.startsWith(SUBSCRIBED_ID_PREFIX)

    fun parseFeed(
        subscriptionId: String,
        colorIndex: Int,
        icsText: String,
        nowMillis: Long,
        targetZone: ZoneId = ZoneId.systemDefault(),
    ): ImportResult<ParsedSubscriptionFeed> {
        val parsed = IcsParser.parse(icsText, targetZone)
        val cal =
            parsed.value
                ?: return ImportResult(
                    value = null,
                    warnings = parsed.warnings,
                    errors = parsed.errors.ifEmpty { listOf(ImportError.NotIcs) },
                )
        val safeColor = ((colorIndex % Palette.SIZE) + Palette.SIZE) % Palette.SIZE
        val converted = IcsImporter.toEvents(cal, nowMillis, zone = targetZone).value.orEmpty()
        val rawEvents = cal.events.filter { it.start != null }
        val normalizedEvents =
            converted.mapIndexed { index, ev ->
                val rawUid =
                    rawEvents
                        .getOrNull(index)
                        ?.uid
                        ?.trim()
                        .orEmpty()
                val stableKey = if (rawUid.isNotEmpty()) "$rawUid#$index" else "idx-$index"
                ev.copy(
                    id = "$SUBSCRIBED_ID_PREFIX$subscriptionId:$stableKey",
                    colorIndex = safeColor,
                    remindMinutes = null,
                    remindMinutesList = emptyList(),
                    kind = EventKind.NORMAL,
                    source = Source.IMPORT,
                    updatedAt = nowMillis,
                )
            }
        return ImportResult(
            value = ParsedSubscriptionFeed(calendarName = cal.calName, events = normalizedEvents),
            warnings = parsed.warnings,
        )
    }
}
