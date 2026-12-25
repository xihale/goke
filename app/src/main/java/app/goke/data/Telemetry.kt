package app.goke.data

import android.content.Context
import app.goke.BuildConfig
import com.posthog.PersonProfiles
import com.posthog.PostHog
import com.posthog.PostHogEvent
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig
import kotlinx.coroutines.CoroutineExceptionHandler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    fun optOut()

    fun screen(routeKey: String)

    fun capture(
        event: String,
        properties: Map<String, Any>,
    )

    fun captureException(
        throwable: Throwable,
        properties: Map<String, Any>,
    )

    fun addExceptionStep(message: String)

    fun distinctId(): String?
}

/** PostHog Android 4.x 实现：默认关闭 session replay / surveys / deep links / IP & GeoIP 富化。 */
private class PostHogTelemetrySink : TelemetrySink {
    @Volatile
    override var isInitialized: Boolean = false
        private set

    override fun initialize(
        context: Context,
        token: String,
        host: String,
        debug: Boolean,
    ) {
        if (isInitialized) return
        val appContext = context.applicationContext ?: context
        val config =
            PostHogAndroidConfig(
                projectToken = token,
                host = host,
            ).apply {
                this.debug = debug
                captureApplicationLifecycleEvents = true
                captureScreenViews = false
                captureDeepLinks = false
                sessionReplay = false
                surveys = false
                personProfiles = PersonProfiles.NEVER
                preloadFeatureFlags = false
                errorTrackingConfig.autoCapture = true
                addBeforeSend(::sanitizePostHogEvent)
            }
        PostHogAndroid.setup(appContext, config)
        isInitialized = true
    }

    override fun optIn() {
        if (!isInitialized) return
        PostHog.optIn()
    }

    override fun optOut() {
        if (!isInitialized) return
        PostHog.optOut()
    }

    override fun screen(routeKey: String) {
        if (!isInitialized) return
        PostHog.screen(screenTitle = routeKey)
    }

    override fun capture(
        event: String,
        properties: Map<String, Any>,
    ) {
        if (!isInitialized) return
        PostHog.capture(event = event, properties = properties)
    }

    override fun captureException(
        throwable: Throwable,
        properties: Map<String, Any>,
    ) {
        if (!isInitialized) return
        PostHog.captureException(throwable = throwable, properties = properties)
    }

    override fun addExceptionStep(message: String) {
        if (!isInitialized) return
        PostHog.addExceptionStep(message)
    }

    override fun distinctId(): String? {
        if (!isInitialized) return null
        return runCatching { PostHog.distinctId() }.getOrNull()
    }

    private fun sanitizePostHogEvent(event: PostHogEvent): PostHogEvent? {
        val props = event.properties
        if (event.event == "\$exception" && props != null && TelemetryFilters.shouldDropExceptionEvent(props)) {
            return null
        }
        if (props != null) {
            val sanitized = TelemetryFilters.sanitizeProperties(props)
            props.clear()
            props.putAll(sanitized)
        }
        return event
    }
}

/**
 * 统一匿名使用统计与崩溃上报入口（PostHog Cloud EU）：
 * - 门控：`telemetryNoticeVersion >= CURRENT_TELEMETRY_NOTICE_VERSION && telemetryEnabled && token.isNotBlank()`；
 * - 未通过门控前绝不调用 `PostHogAndroid.setup`（零网络）；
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
    private val timeFormat = ThreadLocal.withInitial { SimpleDateFormat("HH:mm:ss", Locale.US) }

    @Volatile
    internal var sink: TelemetrySink = PostHogTelemetrySink()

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
            return true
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
        val stamp = timeFormat.get()?.format(Date()).orEmpty()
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
        sink.capture("user_feedback", props)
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
