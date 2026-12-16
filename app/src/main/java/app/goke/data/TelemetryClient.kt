package app.goke.data

import android.os.Build
import app.goke.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

sealed interface ErrorUploadResult {
    data class Success(
        val code: String,
    ) : ErrorUploadResult

    data object Failed : ErrorUploadResult
}

@Serializable
internal data class TelemetryPingPayload(
    val platform: String,
    val channel: String,
    val version: String,
    val os: String,
)

@Serializable
internal data class ErrorUploadPayload(
    val platform: String,
    val channel: String,
    val version: String,
    val os: String,
    @SerialName("device_model")
    val deviceModel: String = "",
    val source: String,
    val summary: String,
    val detail: String,
    val fatal: Boolean,
    val note: String = "",
)

@Serializable
internal data class ErrorUploadResponse(
    val ok: Boolean = false,
    val code: String = "",
)

/**
 * 极简匿名遥测与错误上报客户端：
 * 1. 每日匿名心跳（DAU）：仅在用户看过首次提示、开启统计且当日未发送时，向自建服务发送无设备 ID 的聚合字段；
 * 2. 主动一键错误上报：独立于统计开关，仅在用户主动点击时上传脱敏堆栈并返回短识别码（如 `GK-XXXX-XXXX`）。
 */
class TelemetryClient(
    private val settings: SettingsStore,
    private val networkAllowed: () -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis,
    private val versionProvider: () -> String = { BuildConfig.VERSION_NAME },
    private val channelProvider: () -> String = { if (BuildConfig.STORE_BUILD) "store" else "direct" },
    private val osProvider: () -> String = { "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT}" },
    private val deviceModelProvider: () -> String = {
        listOfNotNull(Build.MANUFACTURER?.trim(), Build.MODEL?.trim())
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")
    },
    private val httpPost: suspend (url: String, jsonBody: String) -> Pair<Int, String> = ::defaultHttpPost,
) {
    private val pingMutex = Mutex()
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    /** 前台按自然日（东八区）最多发送一次无设备 ID 的匿名活跃计数，失败静默忽略。 */
    suspend fun maybePingDaily(): Boolean =
        withContext(Dispatchers.IO) {
            if (!networkAllowed()) return@withContext false
            val st = settings.value
            if (!st.telemetryEnabled || !st.telemetryNoticeSeen) return@withContext false
            val today = formatCstDay(clock())
            if (st.lastTelemetryPingDay == today) return@withContext false

            pingMutex.withLock {
                val latest = settings.value
                if (!latest.telemetryEnabled || !latest.telemetryNoticeSeen) return@withContext false
                if (latest.lastTelemetryPingDay == today) return@withContext false
                val payload =
                    TelemetryPingPayload(
                        platform = "android",
                        channel = channelProvider(),
                        version = versionProvider(),
                        os = osProvider(),
                    )
                val ok =
                    try {
                        val (code, _) = httpPost(PING_URL, json.encodeToString(TelemetryPingPayload.serializer(), payload))
                        code in 200..299
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                if (ok) {
                    settings.update { it.copy(lastTelemetryPingDay = today) }
                }
                ok
            }
        }

    /** 用户主动一键上报脱敏错误堆栈，返回服务端生成的短识别码；独立于每日匿名统计开关。 */
    suspend fun uploadErrorReport(
        report: ErrorReport,
        note: String = "",
    ): ErrorUploadResult =
        withContext(Dispatchers.IO) {
            val payload =
                ErrorUploadPayload(
                    platform = "android",
                    channel = channelProvider(),
                    version = versionProvider(),
                    os = osProvider(),
                    deviceModel = deviceModelProvider().take(64),
                    source = report.source.take(64),
                    summary = sanitizeSensitiveText(report.summary).take(300),
                    detail = sanitizeSensitiveText(report.detail).take(MAX_UPLOAD_DETAIL_CHARS),
                    fatal = report.fatal,
                    note = sanitizeSensitiveText(note.trim()).take(500),
                )
            try {
                val (statusCode, body) =
                    httpPost(ERROR_UPLOAD_URL, json.encodeToString(ErrorUploadPayload.serializer(), payload))
                if (statusCode !in 200..299) return@withContext ErrorUploadResult.Failed
                val resp = json.decodeFromString(ErrorUploadResponse.serializer(), body)
                val code = resp.code.trim()
                if (resp.ok && code.isNotEmpty()) {
                    ErrorUploadResult.Success(code)
                } else {
                    ErrorUploadResult.Failed
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ErrorUploadResult.Failed
            }
        }

    companion object {
        const val PING_URL = "https://goke.xeed.ink/api/v1/ping"
        const val ERROR_UPLOAD_URL = "https://goke.xeed.ink/api/v1/error"
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val READ_TIMEOUT_MS = 8_000
        private const val MAX_UPLOAD_DETAIL_CHARS = 40_000

        private val CST_OFFSET: ZoneOffset = ZoneOffset.ofHours(8)
        private val DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

        private val BEARER_REGEX = Regex("""(?i)(Bearer\s+)[A-Za-z0-9._\-+/=]{8,}""")
        private val COOKIE_REGEX = Regex("""(?i)((?:Cookie|Set-Cookie|JSESSIONID|route|token|password|passwd|secret)\s*[:=]\s*)([^\s;,&"']+)""")

        fun formatCstDay(epochMs: Long): String =
            Instant
                .ofEpochMilli(epochMs)
                .atOffset(CST_OFFSET)
                .toLocalDate()
                .format(DAY_FORMATTER)

        /** 上传前额外做一层敏感凭据兜底脱敏，避免意外泄露 Cookie / Token / 密码参数。 */
        fun sanitizeSensitiveText(raw: String): String =
            raw
                .replace(BEARER_REGEX, "$1<redacted>")
                .replace(COOKIE_REGEX, "$1<redacted>")

        private fun defaultHttpPost(
            url: String,
            jsonBody: String,
        ): Pair<Int, String> {
            val conn =
                (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "Goke/${BuildConfig.VERSION_NAME} (Android)")
                }
            return try {
                conn.outputStream.use { out ->
                    out.write(jsonBody.toByteArray(Charsets.UTF_8))
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                code to body
            } catch (e: IOException) {
                throw e
            } finally {
                conn.disconnect()
            }
        }
    }
}
