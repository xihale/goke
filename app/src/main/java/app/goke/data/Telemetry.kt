package app.goke.data

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.edit
import app.goke.BuildConfig
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.Properties
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** 当前匿名统计告知版本号；高于旧版布尔标记 `telemetryNoticeSeen`（视为 0），老用户升级后必须重新确认。 */
const val CURRENT_TELEMETRY_NOTICE_VERSION: Int = 2

/** 反馈提交结果。 */
sealed interface FeedbackResult {
    data class Success(
        val shortCode: String,
    ) : FeedbackResult

    data object Disabled : FeedbackResult

    data object EmptyNote : FeedbackResult
}

/**
 * 可注入的底层遥测 sink 接口，便于 JVM 单测验证同意门控、optOut/optIn 与过滤逻辑而不触碰真实网络。
 */
internal interface TelemetrySink {
    val isInitialized: Boolean

    fun initialize(
        context: Context,
        token: String,
        host: String,
        debug: Boolean,
    )

    fun optIn()

    fun enableUploads() {}

    fun onAppBackgrounded() {}

    fun optOut()

    fun screen(routeKey: String)

    fun capture(
        event: String,
        properties: Map<String, Any>,
    )

    fun captureImmediate(
        event: String,
        properties: Map<String, Any>,
    ) {
        capture(event, properties)
    }

    fun captureException(
        throwable: Throwable,
        properties: Map<String, Any>,
    )

    fun addExceptionStep(message: String)

    fun distinctId(): String?
}

/**
 * 轻量级 PostHog HTTP `/batch/` 实现：
 * - 零第三方 SDK 依赖（复用 `HttpURLConnection` + `kotlinx.serialization.json`）；
 * - 不采集任何 `android.os.Build` 设备指纹、session replay、surveys、deep links 或 IP/GeoIP；
 * - 强制 `$geoip_disable = true` 与 `$process_person_profile = false`；
 * - 遵循 `optIn()` / `optOut()`：关闭时绝不缓存或发送，并在 `optOut()` 时清空队列与本地磁盘文件；
 * - 通过链式 `Thread.UncaughtExceptionHandler` 在崩溃时快速落盘脱敏 `$exception`（不做网络 I/O）。
 */
internal class PostHogHttpTelemetrySink(
    private val networkAvailableProvider: (() -> Boolean)? = null,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val jitterFactor: () -> Double = { ThreadLocalRandom.current().nextDouble(0.8, 1.2) },
    private val flushDelayMs: Long = FLUSH_DELAY_MS,
    private val connectionFactory: ((String) -> HttpURLConnection)? = null,
    private val postTransport: ((endpoint: String, body: String) -> Int)? = null,
) : TelemetrySink {
    @Volatile
    override var isInitialized: Boolean = false
        private set

    @Volatile
    private var optedIn: Boolean = false

    @Volatile
    private var uploadsEnabled: Boolean = false

    @Volatile
    private var token: String = ""

    @Volatile
    private var endpoint: String = ""

    @Volatile
    private var distinctIdValue: String? = null

    @Volatile
    private var proguardMapId: String? = null

    @Volatile
    private var appContext: Context? = null

    private var queueFile: File? = null
    private var previousExceptionHandler: Thread.UncaughtExceptionHandler? = null
    private var uncaughtHandlerInstalled: Boolean = false

    private val queueLock = Any()
    private val queue = ArrayDeque<JsonObject>()
    private var diskQueueLoaded: Boolean = false
    private var queueDirty: Boolean = false
    private val stepsLock = Any()
    private val exceptionSteps = ArrayDeque<String>()
    private val scheduleLock = Any()
    private var pendingFlush: ScheduledFuture<*>? = null
    private var pendingFlushImmediate: Boolean = false
    private var pendingFlushGeneration: Long = 0L
    private var consecutiveFailures: Int = 0
    private var nextAllowedFlushAtMs: Long = 0L
    private val isFlushing = AtomicBoolean(false)
    private val isoFormat: DateTimeFormatter =
        DateTimeFormatter
            .ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .withZone(ZoneOffset.UTC)
    private val executor: ScheduledExecutorService by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "goke-telemetry").apply { isDaemon = true }
        }
    }

    override fun initialize(
        context: Context,
        token: String,
        host: String,
        debug: Boolean,
    ) {
        if (isInitialized) return
        val appContext = context.applicationContext ?: context
        val trimmedHost = host.trim().trimEnd('/').ifEmpty { DEFAULT_HOST }
        this.appContext = appContext
        this.token = token.trim()
        this.endpoint = "$trimmedHost/batch/"
        this.distinctIdValue = loadOrCreateDistinctId(appContext)
        this.proguardMapId = readProguardMapId(appContext)
        this.queueFile = File(appContext.filesDir, QUEUE_FILE_NAME)
        installUncaughtExceptionHandler()
        isInitialized = true
    }

    override fun optIn() {
        if (!isInitialized) return
        optedIn = true
    }

    override fun enableUploads() {
        if (!isInitialized || !optedIn) return
        val firstEnable = !uploadsEnabled
        uploadsEnabled = true
        val hasPending = synchronized(queueLock) { queue.isNotEmpty() || !diskQueueLoaded }
        if (!firstEnable && !hasPending) return
        executor.execute {
            if (!optedIn || !uploadsEnabled) return@execute
            loadQueueFromDiskIfNeeded()
            flushNow()
        }
    }

    override fun onAppBackgrounded() {
        if (!isInitialized || !optedIn) return
        cancelPendingFlush()
        val hasPending = synchronized(queueLock) { queue.isNotEmpty() || queueDirty }
        if (!hasPending) return
        runCatching {
            executor.execute {
                if (!optedIn) return@execute
                synchronized(queueLock) {
                    if (optedIn && queueDirty) {
                        persistQueueLocked()
                    }
                }
                if (uploadsEnabled) {
                    flushNow()
                }
            }
        }
    }

    override fun optOut() {
        if (!isInitialized) return
        optedIn = false
        uploadsEnabled = false
        cancelPendingFlush()
        resetBackoff()
        synchronized(stepsLock) {
            exceptionSteps.clear()
        }
        synchronized(queueLock) {
            queue.clear()
            diskQueueLoaded = false
            queueDirty = false
            runCatching { queueFile?.delete() }
        }
    }

    override fun screen(routeKey: String) {
        if (!isInitialized || !optedIn) return
        enqueueEvent(
            event = "\$screen",
            properties = mapOf("\$screen_name" to routeKey),
        )
    }

    override fun capture(
        event: String,
        properties: Map<String, Any>,
    ) {
        if (!isInitialized || !optedIn) return
        enqueueEvent(event = event, properties = properties)
    }

    override fun captureImmediate(
        event: String,
        properties: Map<String, Any>,
    ) {
        if (!isInitialized || !optedIn) return
        enqueueEvent(event = event, properties = properties, immediate = true)
    }

    override fun captureException(
        throwable: Throwable,
        properties: Map<String, Any>,
    ) {
        if (!isInitialized || !optedIn) return
        val eventProps = buildExceptionProperties(throwable = throwable, extra = properties, handled = true)
        if (TelemetryFilters.shouldDropExceptionEvent(eventProps)) return
        enqueueEvent(event = "\$exception", properties = eventProps)
    }

    override fun addExceptionStep(message: String) {
        if (!isInitialized || !optedIn) return
        val clean = TelemetryFilters.sanitizeDiagnosticValue(message, MAX_STEP_CHARS)
        if (clean.isEmpty()) return
        synchronized(stepsLock) {
            if (exceptionSteps.size >= MAX_EXCEPTION_STEPS) exceptionSteps.removeFirst()
            exceptionSteps.addLast(clean)
        }
    }

    override fun distinctId(): String? = if (isInitialized) distinctIdValue else null

    private fun installUncaughtExceptionHandler() {
        if (uncaughtHandlerInstalled) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        previousExceptionHandler = previous
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                if (isInitialized && optedIn && !TelemetryFilters.shouldDropException(throwable)) {
                    val eventProps =
                        buildExceptionProperties(
                            throwable = throwable,
                            extra = mapOf("source" to "UncaughtException", "thread" to thread.name),
                            handled = false,
                        )
                    if (!TelemetryFilters.shouldDropExceptionEvent(eventProps)) {
                        val eventJson = buildEventJson("\$exception", eventProps)
                        if (eventJson != null) {
                            synchronized(queueLock) {
                                appendToQueueLocked(eventJson)
                                persistQueueLocked()
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                // 崩溃落盘不得二次抛错覆盖原始异常
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
        uncaughtHandlerInstalled = true
    }

    private fun buildExceptionProperties(
        throwable: Throwable,
        extra: Map<String, Any>,
        handled: Boolean,
    ): LinkedHashMap<String, Any> {
        val props = LinkedHashMap<String, Any>(extra.size + 6)
        props.putAll(extra)
        props["\$exception_list"] = buildExceptionList(throwable, handled)
        props["\$exception_level"] = "error"
        proguardMapId?.let { mapId ->
            props["\$exception_map_id"] = mapId
            props["map_id"] = mapId
        }
        val stepsSnapshot = synchronized(stepsLock) { exceptionSteps.toList() }
        if (stepsSnapshot.isNotEmpty()) {
            props["\$exception_steps"] = stepsSnapshot
        }
        return props
    }

    private fun buildExceptionList(
        root: Throwable,
        handled: Boolean,
    ): List<Map<String, Any>> {
        val items = ArrayList<Map<String, Any>>(4)
        var current: Throwable? = root
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            val frames =
                current.stackTrace.take(MAX_FRAMES_PER_EXCEPTION).map { frame ->
                    linkedMapOf<String, Any>(
                        "platform" to "java",
                        "lang" to "kotlin",
                        "function" to frame.methodName,
                        "module" to frame.className,
                        "lineno" to frame.lineNumber,
                        "in_app" to frame.className.startsWith("app.goke."),
                    ).apply {
                        frame.fileName?.takeIf { it.isNotBlank() }?.let { put("filename", it) }
                    }
                }
            val entry =
                linkedMapOf<String, Any>(
                    "type" to (current.javaClass.name.ifBlank { "Throwable" }),
                    "value" to (current.message.orEmpty()),
                    "mechanism" to
                        mapOf(
                            "handled" to handled,
                            "synthetic" to false,
                        ),
                    "stacktrace" to
                        mapOf(
                            "type" to "raw",
                            "frames" to frames,
                        ),
                )
            items.add(entry)
            current = current.cause
            depth++
        }
        return items
    }

    private fun enqueueEvent(
        event: String,
        properties: Map<String, Any>,
        immediate: Boolean = false,
    ) {
        val eventJson = buildEventJson(event, properties) ?: return
        val shouldFlushImmediately: Boolean
        synchronized(queueLock) {
            if (!optedIn) return
            appendToQueueLocked(eventJson)
            shouldFlushImmediately = immediate || queue.size >= MAX_BATCH_SIZE
        }
        scheduleFlush(immediate = shouldFlushImmediately)
    }

    private fun buildEventJson(
        event: String,
        properties: Map<String, Any>,
    ): JsonObject? {
        val id = distinctIdValue ?: return null
        val sanitized = TelemetryFilters.sanitizeProperties(properties)
        sanitized["\$geoip_disable"] = true
        sanitized["\$process_person_profile"] = false
        sanitized["\$lib"] = LIB_NAME
        sanitized["\$app_version"] = BuildConfig.VERSION_NAME
        sanitized["\$app_build"] = BuildConfig.VERSION_CODE
        val propsJson =
            buildJsonObject {
                for ((key, value) in sanitized) {
                    put(key, toJsonElement(value))
                }
            }
        val timestamp = isoFormat.format(Instant.now())
        return buildJsonObject {
            put("uuid", UUID.randomUUID().toString())
            put("event", event)
            put("distinct_id", id)
            put("timestamp", timestamp)
            put("properties", propsJson)
        }
    }

    private fun appendToQueueLocked(eventJson: JsonObject) {
        while (queue.size >= MAX_QUEUE_SIZE) {
            queue.removeFirst()
        }
        queue.addLast(eventJson)
        queueDirty = true
    }

    private fun isInBackoff(): Boolean =
        synchronized(scheduleLock) {
            consecutiveFailures > 0 && clockMs() < nextAllowedFlushAtMs
        }

    private fun recordBackoffFailure() {
        synchronized(scheduleLock) {
            consecutiveFailures++
            val shift = (consecutiveFailures - 1).coerceIn(0, 10)
            val baseDelay = minOf(MAX_BACKOFF_MS, BASE_BACKOFF_MS shl shift)
            val delayMs = (baseDelay * jitterFactor().coerceIn(0.5, 1.5)).toLong().coerceIn(1L, MAX_BACKOFF_MS)
            nextAllowedFlushAtMs = clockMs() + delayMs
            pendingFlushGeneration++
            pendingFlush?.cancel(false)
            pendingFlush = null
            pendingFlushImmediate = false
        }
    }

    private fun resetBackoff() {
        synchronized(scheduleLock) {
            consecutiveFailures = 0
            nextAllowedFlushAtMs = 0L
        }
    }

    private fun cancelPendingFlush() {
        synchronized(scheduleLock) {
            pendingFlushGeneration++
            pendingFlush?.cancel(false)
            pendingFlush = null
            pendingFlushImmediate = false
        }
    }

    private fun isNetworkAvailable(): Boolean {
        networkAvailableProvider?.let { provider ->
            return runCatching { provider() }.getOrDefault(false)
        }
        if (postTransport != null) return true
        val context = appContext ?: return true
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@runCatching true
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }

    private fun scheduleFlush(immediate: Boolean) {
        if (!optedIn || !uploadsEnabled) return
        val generation: Long
        val delayMs = if (immediate) 0L else flushDelayMs
        synchronized(scheduleLock) {
            if (consecutiveFailures > 0 && clockMs() < nextAllowedFlushAtMs) return
            val existing = pendingFlush
            if (existing != null && !existing.isDone) {
                if (!immediate || pendingFlushImmediate) return
                existing.cancel(false)
            }
            generation = ++pendingFlushGeneration
            pendingFlushImmediate = immediate
            pendingFlush =
                runCatching {
                    executor.schedule(
                        {
                            val stillCurrent =
                                synchronized(scheduleLock) {
                                    if (pendingFlushGeneration != generation) {
                                        false
                                    } else {
                                        pendingFlush = null
                                        pendingFlushImmediate = false
                                        true
                                    }
                                }
                            if (stillCurrent) {
                                flushNow()
                            }
                        },
                        delayMs,
                        TimeUnit.MILLISECONDS,
                    )
                }.getOrElse {
                    pendingFlushImmediate = false
                    null
                }
        }
    }

    private fun flushNow() {
        if (!optedIn || !uploadsEnabled || token.isBlank() || endpoint.isBlank()) return
        if (!isFlushing.compareAndSet(false, true)) return
        try {
            while (optedIn) {
                val batch =
                    synchronized(queueLock) {
                        if (!optedIn) return
                        if (queue.isEmpty()) {
                            if (queueDirty) persistQueueLocked()
                            return
                        }
                        val count = minOf(MAX_BATCH_SIZE, queue.size)
                        List(count) { queue.elementAt(it) }
                    }
                if (isInBackoff() || !isNetworkAvailable()) {
                    synchronized(queueLock) {
                        if (optedIn && queueDirty) persistQueueLocked()
                    }
                    return
                }
                val payload =
                    buildJsonObject {
                        put("api_key", token)
                        put("batch", JsonArray(batch))
                    }.toString()
                val status = postBatch(payload)
                when {
                    status in 200..299 -> {
                        resetBackoff()
                        synchronized(queueLock) {
                            if (!optedIn) return
                            val removeCount = minOf(batch.size, queue.size)
                            if (removeCount > 0) {
                                repeat(removeCount) { queue.removeFirst() }
                                queueDirty = true
                            }
                            persistQueueLocked()
                        }
                    }

                    status in 400..499 && status != 429 -> {
                        synchronized(queueLock) {
                            if (!optedIn) return
                            val removeCount = minOf(batch.size, queue.size)
                            if (removeCount > 0) {
                                repeat(removeCount) { queue.removeFirst() }
                                queueDirty = true
                            }
                            persistQueueLocked()
                        }
                    }

                    else -> {
                        recordBackoffFailure()
                        synchronized(queueLock) {
                            if (optedIn) persistQueueLocked()
                        }
                        return
                    }
                }
            }
        } finally {
            isFlushing.set(false)
        }
    }

    private fun postBatch(body: String): Int {
        postTransport?.let { transport ->
            return runCatching { transport(endpoint, body) }.getOrDefault(-1)
        }
        return postTelemetryBatch(endpoint, body)
    }

    internal fun postTelemetryBatch(
        targetEndpoint: String,
        body: String,
    ): Int {
        var connection: HttpURLConnection? = null
        var streamDrained = false
        return try {
            val conn =
                (connectionFactory?.invoke(targetEndpoint) ?: (URL(targetEndpoint).openConnection() as HttpURLConnection)).apply {
                    requestMethod = "POST"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            connection = conn
            val bytes = body.toByteArray(Charsets.UTF_8)
            conn.outputStream.use { it.write(bytes) }
            val status = conn.responseCode
            if (status >= 0) {
                val responseStream = if (status < 400) conn.inputStream else conn.errorStream
                if (responseStream != null) {
                    responseStream.use { stream ->
                        val buffer = ByteArray(1024)
                        while (stream.read(buffer) != -1) {
                            // Drain response body so HttpURLConnection can return the socket to the keep-alive pool.
                        }
                    }
                }
                streamDrained = true
            } else {
                runCatching { conn.disconnect() }
            }
            status
        } catch (_: Throwable) {
            if (!streamDrained) {
                runCatching { connection?.disconnect() }
            }
            -1
        }
    }

    private fun loadQueueFromDiskIfNeeded() {
        synchronized(queueLock) {
            if (diskQueueLoaded) return
            diskQueueLoaded = true
        }
        val file = queueFile ?: return
        if (!file.exists()) return
        runCatching {
            val raw = file.readText(Charsets.UTF_8)
            val parsed = Json.parseToJsonElement(raw).jsonArray
            synchronized(queueLock) {
                if (!optedIn) return
                val existing = queue.toList()
                queue.clear()
                var truncated = false
                for (element in parsed) {
                    if (queue.size >= MAX_QUEUE_SIZE) {
                        truncated = true
                        break
                    }
                    queue.addLast(element.jsonObject)
                }
                queueDirty = truncated
                for (event in existing) {
                    appendToQueueLocked(event)
                }
            }
        }.onFailure {
            runCatching { file.delete() }
            synchronized(queueLock) {
                if (queue.isNotEmpty()) queueDirty = true
            }
        }
    }

    private fun persistQueueLocked() {
        if (!queueDirty) return
        val file = queueFile ?: return
        if (queue.isEmpty()) {
            if (file.exists()) {
                runCatching { file.delete() }
            }
            queueDirty = false
            return
        }
        runCatching {
            val serialized = buildJsonArray { queue.forEach { add(it) } }.toString()
            file.writeText(serialized, Charsets.UTF_8)
        }.onSuccess {
            queueDirty = false
        }
    }

    internal val hasPendingFlushForTesting: Boolean
        get() = synchronized(scheduleLock) { pendingFlush?.let { !it.isDone } == true }

    internal val consecutiveFailuresForTesting: Int
        get() = synchronized(scheduleLock) { consecutiveFailures }

    internal val nextAllowedFlushAtMsForTesting: Long
        get() = synchronized(scheduleLock) { nextAllowedFlushAtMs }

    internal fun awaitIdleForTesting(timeoutMs: Long = 5_000L) {
        executor.submit {}.get(timeoutMs, TimeUnit.MILLISECONDS)
    }

    private fun loadOrCreateDistinctId(context: Context): String {
        val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_DISTINCT_ID, null)?.trim()
        if (!existing.isNullOrEmpty()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit { putString(KEY_DISTINCT_ID, created) }
        return created
    }

    private fun readProguardMapId(context: Context): String? =
        runCatching {
            context.assets.open(META_ASSET_NAME).use { input ->
                val props = Properties().apply { load(input) }
                props.getProperty(META_MAP_ID_KEY)?.trim()?.takeIf { it.isNotEmpty() }
            }
        }.getOrNull()

    private fun toJsonElement(value: Any?): JsonElement =
        when (value) {
            null -> {
                JsonNull
            }

            is JsonElement -> {
                value
            }

            is Boolean -> {
                JsonPrimitive(value)
            }

            is Number -> {
                JsonPrimitive(value)
            }

            is String -> {
                JsonPrimitive(value)
            }

            is Map<*, *> -> {
                buildJsonObject {
                    for ((k, v) in value) {
                        val key = k as? String ?: continue
                        put(key, toJsonElement(v))
                    }
                }
            }

            is Iterable<*> -> {
                buildJsonArray {
                    for (item in value) {
                        add(toJsonElement(item))
                    }
                }
            }

            is Array<*> -> {
                buildJsonArray {
                    for (item in value) {
                        add(toJsonElement(item))
                    }
                }
            }

            else -> {
                JsonPrimitive(value.toString())
            }
        }

    companion object {
        private const val DEFAULT_HOST = "https://eu.i.posthog.com"
        private const val PREFS_NAME = "goke_telemetry"
        private const val KEY_DISTINCT_ID = "distinct_id"
        private const val META_ASSET_NAME = "posthog-meta.properties"
        private const val META_MAP_ID_KEY = "io.posthog.proguard.mapid"
        private const val QUEUE_FILE_NAME = "posthog_queue.json"
        private const val LIB_NAME = "goke-http"
        private const val MAX_QUEUE_SIZE = 100
        private const val MAX_BATCH_SIZE = 20
        private const val MAX_EXCEPTION_STEPS = 40
        private const val MAX_STEP_CHARS = 160
        private const val MAX_CAUSE_DEPTH = 10
        private const val MAX_FRAMES_PER_EXCEPTION = 60
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val READ_TIMEOUT_MS = 10_000
        internal const val FLUSH_DELAY_MS = 60_000L
        internal const val BASE_BACKOFF_MS = 30_000L
        internal const val MAX_BACKOFF_MS = 30 * 60 * 1_000L
    }
}

/**
 * 统一匿名使用统计与崩溃上报入口（PostHog Cloud EU）：
 * - 门控：`telemetryNoticeVersion >= CURRENT_TELEMETRY_NOTICE_VERSION && telemetryEnabled && token.isNotBlank()`；
 * - 未通过门控前绝不初始化 HTTP sink（零网络）；
 * - 异常上报前统一经 [TelemetryFilters] 过滤预期内网络失败、用户输入/凭据类错误、协程取消与系统进程死亡；
 * - 本地保留最近 40 条脱敏面包屑，供错误横幅复制排查信息时复用。
 */
object Telemetry {
    private const val MAX_BREADCRUMBS = 40
    private const val MAX_BREADCRUMB_CHARS = 160
    private const val MAX_FEEDBACK_NOTE_CHARS = 500
    private const val FALLBACK_SHORT_CODE = "ANON0000"

    private val lock = Any()
    private val breadcrumbs = ArrayDeque<String>(MAX_BREADCRUMBS)
    private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

    @Volatile
    internal var sink: TelemetrySink = PostHogHttpTelemetrySink()

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var currentToken: String = ""

    @Volatile
    private var currentHost: String = ""

    @Volatile
    private var currentDebug: Boolean = false

    /** 协程未捕获异常处理器：复用统一的降噪与上报管线。 */
    val coroutineExceptionHandler: CoroutineExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            captureException("Coroutine", throwable)
        }

    /** 判定当前设置与构建 token 是否允许初始化 PostHog。 */
    fun canInitialize(
        settings: Settings,
        token: String = BuildConfig.POSTHOG_PROJECT_TOKEN,
    ): Boolean =
        settings.telemetryNoticeVersion >= CURRENT_TELEMETRY_NOTICE_VERSION &&
            settings.telemetryEnabled &&
            token.isNotBlank()

    /**
     * 按需初始化 PostHog。
     * 未确认新版披露、用户关闭统计、或本地构建未注入 token 时严格不初始化（零网络）。
     */
    fun init(
        context: Context,
        settings: Settings,
        token: String = BuildConfig.POSTHOG_PROJECT_TOKEN,
        host: String = BuildConfig.POSTHOG_HOST,
        debug: Boolean = BuildConfig.DEBUG,
        allowFlush: Boolean = true,
    ): Boolean {
        synchronized(lock) {
            currentToken = token
            currentHost = host
            currentDebug = debug
            if (!canInitialize(settings, token)) {
                enabled = false
                if (sink.isInitialized) {
                    sink.optOut()
                }
                return false
            }
            if (!sink.isInitialized) {
                sink.initialize(context, token, host, debug)
            }
            enabled = true
            sink.optIn()
            if (allowFlush) {
                sink.enableUploads()
            }
            return true
        }
    }

    /** 前台可见时开启磁盘队列加载与 HTTPS 批量上报，避免后台静默唤醒触发网络上传。 */
    fun enableForegroundFlush() {
        synchronized(lock) {
            if (!enabled || !sink.isInitialized) return
            sink.enableUploads()
        }
    }

    /** 应用退到后台时取消待执行的延迟定时器、持久化脏队列并在在线且未退避时触发一次上报。 */
    fun onAppBackgrounded() {
        synchronized(lock) {
            if (!enabled || !sink.isInitialized) return
            sink.onAppBackgrounded()
        }
    }

    /** 响应用户在设置页或披露横幅中切换统计开关。 */
    fun setEnabled(
        context: Context,
        isEnabled: Boolean,
        settings: Settings,
        token: String = BuildConfig.POSTHOG_PROJECT_TOKEN,
        host: String = BuildConfig.POSTHOG_HOST,
        debug: Boolean = BuildConfig.DEBUG,
    ) {
        synchronized(lock) {
            currentToken = token
            currentHost = host
            currentDebug = debug
            if (!isEnabled) {
                enabled = false
                if (sink.isInitialized) {
                    sink.optOut()
                }
                return
            }
            val effective = settings.copy(telemetryEnabled = true)
            if (canInitialize(effective, token)) {
                if (!sink.isInitialized) {
                    sink.initialize(context, token, host, debug)
                }
                enabled = true
                sink.optIn()
                sink.enableUploads()
            } else {
                enabled = false
            }
        }
    }

    /** 手动上报顶层 Tab / 二级页访问（仅传白名单 routeKey，绝不带业务参数）。 */
    fun screen(routeKey: String) {
        val key = routeKey.trim()
        if (key.isEmpty()) return
        if (!enabled || !sink.isInitialized) return
        sink.screen(key)
    }

    /** 上报白名单自定义事件，属性在发送前统一经过脱敏与 `$geoip_disable = true` 注入。 */
    fun capture(
        event: String,
        properties: Map<String, Any?> = emptyMap(),
    ) {
        val cleanEvent = event.trim()
        if (cleanEvent.isEmpty()) return
        if (!enabled || !sink.isInitialized) return
        val sanitized = TelemetryFilters.sanitizeProperties(properties)
        sink.capture(cleanEvent, sanitized)
    }

    /** 显式上报异常；预期内网络故障、用户输入/凭据类错误、取消与系统进程死亡会被降噪为面包屑。 */
    fun captureException(
        source: String,
        throwable: Throwable,
    ) {
        if (TelemetryFilters.shouldDropException(throwable)) {
            val detail =
                listOfNotNull(
                    throwable.javaClass.simpleName.takeIf { it.isNotBlank() },
                    throwable.message?.takeIf { it.isNotBlank() },
                ).joinToString(": ")
            exceptionStep(source, "filtered: $detail")
            return
        }
        if (!enabled || !sink.isInitialized) {
            exceptionStep(source, "uninitialized exception: ${throwable.javaClass.simpleName}")
            return
        }
        val props =
            TelemetryFilters.sanitizeProperties(
                mapOf(
                    "source" to source.take(64),
                ),
            )
        sink.captureException(throwable, props)
    }

    /** 记录脱敏面包屑（本地环形缓存 + 已初始化时同步写入 PostHog exception steps）。 */
    fun exceptionStep(
        tag: String,
        message: String,
    ) {
        val cleanTag = tag.trim().ifEmpty { "App" }
        val cleanMsg = TelemetryFilters.sanitizeDiagnosticValue(message, MAX_BREADCRUMB_CHARS)
        if (cleanMsg.isEmpty()) return
        val stamp = timeFormat.format(LocalTime.now())
        val line = "$stamp [$cleanTag] $cleanMsg"
        synchronized(lock) {
            if (breadcrumbs.size >= MAX_BREADCRUMBS) breadcrumbs.removeFirst()
            breadcrumbs.addLast(line)
        }
        if (enabled && sink.isInitialized) {
            sink.addExceptionStep("[$cleanTag] $cleanMsg")
        }
    }

    /** 返回压缩后的最近面包屑副本，供错误横幅复制诊断信息使用。 */
    fun recentBreadcrumbs(): List<String> = synchronized(lock) { TelemetryFilters.compactBreadcrumbs(breadcrumbs.toList()) }

    /** 用户主动提交问题反馈（`user_feedback` 事件），成功时返回 8 位匿名短码供排查对照。 */
    fun feedback(note: String): FeedbackResult {
        if (!enabled || !sink.isInitialized) return FeedbackResult.Disabled
        val sanitized = TelemetryFilters.sanitizeSensitiveText(note.trim(), MAX_FEEDBACK_NOTE_CHARS)
        if (sanitized.isEmpty()) return FeedbackResult.EmptyNote
        val props = TelemetryFilters.sanitizeProperties(mapOf("note" to sanitized))
        sink.captureImmediate("user_feedback", props)
        val shortCode = TelemetryFilters.anonymousShortCode(sink.distinctId()) ?: FALLBACK_SHORT_CODE
        return FeedbackResult.Success(shortCode)
    }

    /** 当前是否已启用并完成初始化（供 UI 判断是否可直接提交反馈）。 */
    fun isActive(): Boolean = enabled && sink.isInitialized

    /** 仅供单测重置状态与注入 fake sink。 */
    internal fun resetForTesting(testSink: TelemetrySink) {
        synchronized(lock) {
            sink = testSink
            enabled = false
            currentToken = ""
            currentHost = ""
            currentDebug = false
            breadcrumbs.clear()
        }
    }
}
