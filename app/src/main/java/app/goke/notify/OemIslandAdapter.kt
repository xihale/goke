package app.goke.notify

import android.app.NotificationManager
import android.content.Context
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.annotation.ColorInt
import androidx.core.app.NotificationCompat
import app.goke.R
import org.json.JSONObject
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class OemLiveCapability {
    ANDROID_16_LIVE_UPDATE,
    HYPER_OS_FOCUS_ENABLED,
    HYPER_OS_FOCUS_RESTRICTED,
    STANDARD_ONGOING,
}

/**
 * 厂商实况胶囊 / 系统 Live Updates 适配层（零新增依赖）。
 *
 * 厂商兼容矩阵（2025–2026 实测边界）：
 * - **Android 16+ (AOSP / Pixel) 与 OPPO/一加/真我 ColorOS 16 流体云**：
 *   直接通过标准 `POST_PROMOTED_NOTIFICATIONS` + `setRequestPromotedOngoing(true)` +
 *   `NotificationCompat.ProgressStyle` + `setShortCriticalText` 桥接，严禁设置自定义 `RemoteViews`。
 * - **小米 HyperOS 3 焦点通知 / 超级岛 (HyperIsland) 与 HyperBridge 双路径兼容**：
 *   - **原生焦点通知路径（`canShowFocus == true`）**：通过 `miui.focus.param`（`protocol = 3` 的 `param_v2` + `param_island`，含实时 `sameWidthDigitInfo` 倒计时、上课中 `combinePicInfo` 环形进度及精确 `islandTimeout`）与 `miui.focus.pics` 注入；精确 `islandTimeout` 也可让 HyperBridge 在同机共存时准确让渡而不误锁 1 小时。
 *   - **HyperBridge 桥接路径（`canShowFocus == false`，如未过白名单的国内版 ROM）**：严格不注入 `miui.focus.param`（避免触发 HyperBridge 的 `islandTimeout` 让渡），由 [LiveClassNotifier] 输出纯净标准通知（`setUsesChronometer(true)` + `setWhen(targetEpochMillis)` + 简洁课程名标题 + 无 `subText`），供 HyperBridge 的 `TimerTranslator` 直接桥接为实时倒计时超级岛。
 * - **vivo OriginOS 原子岛 / 荣耀 MagicOS 灵动胶囊 / 华为 HarmonyOS 实况窗 / 魅族 Flyme 实况通知**：
 *   受厂商企业白名单、专有推送 SDK 或未公开本地协议限制，不盲目注入未验证的私有 extras，统一走 Android 16 基线。
 */
object OemIslandAdapter {
    const val EXTRA_MIUI_FOCUS_PARAM = "miui.focus.param"
    const val EXTRA_MIUI_FOCUS_PICS = "miui.focus.pics"
    const val PIC_KEY_APP = "miui.focus.pic_app"
    const val BUSINESS_LIVE_CLASS = "goke_live_class"
    const val BUSINESS_REMINDER_ALERT = "goke_reminder_alert"

    private const val HYPER_OS_PROTOCOL_V3 = 3
    private const val ISLAND_MIN_TIMEOUT_SECONDS = 60L
    private const val ISLAND_MAX_TIMEOUT_SECONDS = 14_400L
    private const val ALERT_ISLAND_MIN_TIMEOUT_SECONDS = 30L
    private const val ALERT_ISLAND_MAX_TIMEOUT_SECONDS = 300L
    private const val ALERT_ISLAND_DEFAULT_TIMEOUT_SECONDS = 60L

    private const val MIUI_FOCUS_PROVIDER_URI = "content://miui.statusbar.notification.public"
    private const val MIUI_FOCUS_METHOD_CAN_SHOW = "canShowFocus"
    private const val MIUI_FOCUS_KEY_PACKAGE = "package"

    private val XIAOMI_BRANDS = setOf("xiaomi", "redmi", "poco")
    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun interface HyperOsFocusProbe {
        fun canShowFocus(context: Context): Boolean
    }

    private val defaultHyperOsFocusProbe =
        HyperOsFocusProbe { context ->
            val uri = Uri.parse(MIUI_FOCUS_PROVIDER_URI)
            val args =
                Bundle().apply {
                    putString(MIUI_FOCUS_KEY_PACKAGE, context.packageName)
                }
            val result = context.contentResolver.call(uri, MIUI_FOCUS_METHOD_CAN_SHOW, null, args)
            result?.getBoolean(MIUI_FOCUS_METHOD_CAN_SHOW, false) == true
        }

    fun isHyperOs(
        brand: String = Build.BRAND,
        manufacturer: String = Build.MANUFACTURER,
    ): Boolean {
        val normalizedBrand = brand.lowercase(Locale.ROOT)
        val normalizedManufacturer = manufacturer.lowercase(Locale.ROOT)
        return normalizedBrand in XIAOMI_BRANDS || normalizedManufacturer == "xiaomi"
    }

    /**
     * 探测当前小米 HyperOS 设备是否允许本应用发送焦点通知 / 超级岛。
     * 所有跨进程 ContentProvider 调用均包裹在 [runCatching] 中，非小米设备或受限 ROM 安全返回 false。
     */
    fun canShowHyperOsFocus(
        context: Context,
        brand: String = Build.BRAND,
        manufacturer: String = Build.MANUFACTURER,
        probe: HyperOsFocusProbe = defaultHyperOsFocusProbe,
    ): Boolean {
        if (!isHyperOs(brand, manufacturer)) return false
        return runCatching { probe.canShowFocus(context) }.getOrDefault(false)
    }

    /**
     * 检测 Android 16 (API 36+) 是否已授予实时更新（Promoted Ongoing Notifications）权限。
     */
    fun canPostPromotedNotifications(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean {
        if (sdkInt < 36) return false
        return runCatching {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.canPostPromotedNotifications() == true
        }.getOrDefault(false)
    }

    fun detectCapability(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT,
        brand: String = Build.BRAND,
        manufacturer: String = Build.MANUFACTURER,
        probe: HyperOsFocusProbe = defaultHyperOsFocusProbe,
    ): OemLiveCapability {
        if (isHyperOs(brand, manufacturer)) {
            return if (canShowHyperOsFocus(context, brand, manufacturer, probe)) {
                OemLiveCapability.HYPER_OS_FOCUS_ENABLED
            } else if (canPostPromotedNotifications(context, sdkInt)) {
                OemLiveCapability.ANDROID_16_LIVE_UPDATE
            } else {
                OemLiveCapability.HYPER_OS_FOCUS_RESTRICTED
            }
        }
        return if (canPostPromotedNotifications(context, sdkInt)) {
            OemLiveCapability.ANDROID_16_LIVE_UPDATE
        } else {
            OemLiveCapability.STANDARD_ONGOING
        }
    }

    /**
     * 仅在小米 HyperOS 且 [canShowHyperOsFocus] 为 true 时，向通知附加 `miui.focus.param` 与 `miui.focus.pics`。
     * 返回是否实际注入了 HyperOS 焦点参数。
     */
    fun applyHyperOsExtras(
        ctx: Context,
        builder: NotificationCompat.Builder,
        state: LiveClassState,
        @ColorInt accentColor: Int,
        targetEpochMillis: Long,
        nowEpochMillis: Long = System.currentTimeMillis(),
        brand: String = Build.BRAND,
        manufacturer: String = Build.MANUFACTURER,
        probe: HyperOsFocusProbe = defaultHyperOsFocusProbe,
    ): Boolean {
        if (!canShowHyperOsFocus(ctx, brand, manufacturer, probe)) return false
        val extras =
            Bundle().apply {
                putString(
                    EXTRA_MIUI_FOCUS_PARAM,
                    buildHyperOsFocusParamJson(ctx, state, accentColor, targetEpochMillis, nowEpochMillis),
                )
                putBundle(EXTRA_MIUI_FOCUS_PICS, buildHyperOsFocusPics(ctx))
            }
        builder.addExtras(extras)
        return true
    }

    /**
     * 仅在小米 HyperOS 且 [canShowHyperOsFocus] 为 true 时，向持续提醒通知附加 `miui.focus.param` 与 `miui.focus.pics`。
     * 提醒响铃时默认开启 `enableFloat` 与 `islandFirstFloat`，让用户第一时间从超级岛直接关闭。
     */
    fun applyHyperOsAlertExtras(
        ctx: Context,
        builder: NotificationCompat.Builder,
        notifId: Int,
        title: String,
        text: String,
        important: Boolean,
        @ColorInt accentColor: Int,
        autoStopAtMs: Long? = null,
        nowEpochMillis: Long = System.currentTimeMillis(),
        brand: String = Build.BRAND,
        manufacturer: String = Build.MANUFACTURER,
        probe: HyperOsFocusProbe = defaultHyperOsFocusProbe,
    ): Boolean {
        if (!canShowHyperOsFocus(ctx, brand, manufacturer, probe)) return false
        val extras =
            Bundle().apply {
                putString(
                    EXTRA_MIUI_FOCUS_PARAM,
                    buildHyperOsAlertParamJson(
                        ctx = ctx,
                        notifId = notifId,
                        title = title,
                        text = text,
                        important = important,
                        accentColor = accentColor,
                        autoStopAtMs = autoStopAtMs,
                        nowEpochMillis = nowEpochMillis,
                    ),
                )
                putBundle(EXTRA_MIUI_FOCUS_PICS, buildHyperOsFocusPics(ctx))
            }
        builder.addExtras(extras)
        return true
    }

    internal fun buildHyperOsFocusPics(ctx: Context): Bundle =
        Bundle().apply {
            putParcelable(PIC_KEY_APP, Icon.createWithResource(ctx, R.drawable.ic_notification))
        }

    internal fun buildHyperOsAlertParamJson(
        ctx: Context,
        notifId: Int,
        title: String,
        text: String,
        important: Boolean,
        @ColorInt accentColor: Int,
        autoStopAtMs: Long? = null,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): String {
        val phaseLabel =
            ctx.getString(
                if (important) R.string.reminder_alert_island_important else R.string.reminder_alert_island_normal,
            )
        val shortLabel = ctx.getString(R.string.reminder_alert_island_short)
        val baseContent = text.ifBlank { phaseLabel }
        val colorHex = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and accentColor)
        val remainingMillis = autoStopAtMs?.let { (it - nowEpochMillis).coerceAtLeast(0L) }
        val islandTimeoutSeconds =
            if (remainingMillis != null) {
                ((remainingMillis + 999L) / 1000L)
                    .coerceIn(ALERT_ISLAND_MIN_TIMEOUT_SECONDS, ALERT_ISLAND_MAX_TIMEOUT_SECONDS)
                    .toInt()
            } else {
                ALERT_ISLAND_DEFAULT_TIMEOUT_SECONDS.toInt()
            }

        val appPicInfo =
            JSONObject()
                .put("type", 1)
                .put("pic", PIC_KEY_APP)

        val baseInfo =
            JSONObject()
                .put("type", 2)
                .put("title", title)
                .put("content", baseContent)
                .put("subTitle", phaseLabel)

        val hasCountdown = autoStopAtMs != null && remainingMillis != null && remainingMillis > 0L
        val timerInfo =
            if (hasCountdown) {
                JSONObject()
                    .put("timerType", -1)
                    .put("timerWhen", autoStopAtMs)
                    .put("timerTotal", remainingMillis)
                    .put("timerSystemCurrent", nowEpochMillis)
            } else {
                null
            }

        val hintInfo =
            JSONObject()
                .put("type", 1)
                .put("title", shortLabel)
                .apply {
                    if (timerInfo != null) {
                        put("timerInfo", JSONObject(timerInfo.toString()))
                    }
                }

        val smallIslandArea =
            JSONObject().put("picInfo", JSONObject(appPicInfo.toString()))

        val bigIslandLeft =
            JSONObject()
                .put("type", 1)
                .put("picInfo", JSONObject(appPicInfo.toString()))
                .put(
                    "textInfo",
                    JSONObject()
                        .put("title", title)
                        .put("content", phaseLabel),
                )

        val bigIslandArea =
            JSONObject()
                .put("imageTextInfoLeft", bigIslandLeft)
                .apply {
                    if (timerInfo != null) {
                        put(
                            "sameWidthDigitInfo",
                            JSONObject()
                                .put("timerInfo", timerInfo)
                                .put("showHighlightColor", true),
                        )
                    } else {
                        put(
                            "textInfo",
                            JSONObject()
                                .put("title", shortLabel)
                                .put("showHighlightColor", true),
                        )
                    }
                }

        val paramIsland =
            JSONObject()
                .put("islandProperty", 1)
                .put("islandPriority", 2)
                .put("islandTimeout", islandTimeoutSeconds)
                .put("dismissIsland", false)
                .put("needCloseAnimation", true)
                .put("highlightColor", colorHex)
                .put("smallIslandArea", smallIslandArea)
                .put("bigIslandArea", bigIslandArea)

        val paramV2 =
            JSONObject()
                .put("protocol", HYPER_OS_PROTOCOL_V3)
                .put("business", BUSINESS_REMINDER_ALERT)
                .put("enableFloat", true)
                .put("islandFirstFloat", true)
                .put("isShowNotification", true)
                .put("reopen", true)
                .put("updatable", true)
                .put("orderId", "reminder_alert_$notifId")
                .put("ticker", title)
                .put("tickerPic", PIC_KEY_APP)
                .put("aodTitle", title)
                .put("aodPic", PIC_KEY_APP)
                .put("baseInfo", baseInfo)
                .put("hintInfo", hintInfo)
                .put("picInfo", appPicInfo)
                .put("param_island", paramIsland)

        return JSONObject().put("param_v2", paramV2).toString()
    }

    internal fun buildHyperOsFocusParamJson(
        ctx: Context,
        state: LiveClassState,
        @ColorInt accentColor: Int,
        targetEpochMillis: Long,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): String {
        val phaseLabel = LiveClassNotifier.formatPhaseLabel(ctx, state)
        val shortText = LiveClassNotifier.formatShortCriticalText(ctx, state)
        val startStr = state.start.format(TIME_FMT)
        val endStr = state.end.format(TIME_FMT)
        val timeRange = ctx.getString(R.string.live_class_time_range, startStr, endStr)

        val ticker =
            if (state.room.isNotEmpty()) {
                ctx.getString(R.string.live_class_sub_join, state.courseName, state.room)
            } else {
                state.courseName
            }
        val baseContent =
            if (state.room.isNotEmpty()) {
                ctx.getString(R.string.live_class_sub_join, state.room, shortText)
            } else {
                shortText
            }
        val periodText =
            if (state.startPeriod == state.endPeriod) {
                ctx.getString(R.string.live_class_period_single, state.startPeriod)
            } else {
                ctx.getString(R.string.live_class_period_range, state.startPeriod, state.endPeriod)
            }
        val islandTimeHint =
            when (state.phase) {
                LiveClassPhase.UPCOMING -> {
                    ctx.getString(
                        if (state.isExam) R.string.live_class_island_exam_start else R.string.live_class_island_start,
                        startStr,
                    )
                }

                LiveClassPhase.IN_PROGRESS -> {
                    ctx.getString(
                        if (state.isExam) R.string.live_class_island_exam_end else R.string.live_class_island_end,
                        endStr,
                    )
                }
            }

        val colorHex = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and accentColor)
        val remainingMillis = (targetEpochMillis - nowEpochMillis).coerceAtLeast(0L)
        val islandTimeoutSeconds =
            ((remainingMillis + 999L) / 1000L)
                .coerceIn(ISLAND_MIN_TIMEOUT_SECONDS, ISLAND_MAX_TIMEOUT_SECONDS)
                .toInt()
        val percent =
            ((state.elapsedMinutes * 100) / state.totalMinutes.coerceAtLeast(1))
                .coerceIn(0, 100)

        val appPicInfo =
            JSONObject()
                .put("type", 1)
                .put("pic", PIC_KEY_APP)

        val baseInfo =
            JSONObject()
                .put("type", 2)
                .put("title", state.courseName)
                .put("content", baseContent)
                .put("subTitle", periodText)
                .put("subContent", timeRange)

        val timerInfo =
            JSONObject()
                .put("timerType", -1)
                .put("timerWhen", targetEpochMillis)
                .put("timerTotal", remainingMillis)
                .put("timerSystemCurrent", nowEpochMillis)

        val hintInfo =
            JSONObject()
                .put("type", 1)
                .put("title", islandTimeHint)
                .put("timerInfo", JSONObject(timerInfo.toString()))

        val smallIslandArea =
            if (state.phase == LiveClassPhase.IN_PROGRESS) {
                JSONObject().put(
                    "combinePicInfo",
                    JSONObject()
                        .put("picInfo", JSONObject(appPicInfo.toString()))
                        .put(
                            "progressInfo",
                            JSONObject()
                                .put("progress", percent)
                                .put("colorReach", colorHex)
                                .put("isCCW", false),
                        ),
                )
            } else {
                JSONObject().put("picInfo", JSONObject(appPicInfo.toString()))
            }

        val bigIslandLeft =
            JSONObject()
                .put("type", 1)
                .put("picInfo", JSONObject(appPicInfo.toString()))
                .put(
                    "textInfo",
                    JSONObject()
                        .put("title", state.courseName)
                        .put("content", state.room.ifEmpty { phaseLabel }),
                )

        val bigIslandRightDigit =
            JSONObject()
                .put("timerInfo", timerInfo)
                .put("showHighlightColor", true)

        val bigIslandArea =
            JSONObject()
                .put("imageTextInfoLeft", bigIslandLeft)
                .put("sameWidthDigitInfo", bigIslandRightDigit)

        val paramIsland =
            JSONObject()
                .put("islandProperty", 1)
                .put("islandPriority", 2)
                .put("islandTimeout", islandTimeoutSeconds)
                .put("dismissIsland", false)
                .put("needCloseAnimation", true)
                .put("highlightColor", colorHex)
                .put("smallIslandArea", smallIslandArea)
                .put("bigIslandArea", bigIslandArea)

        val paramV2 =
            JSONObject()
                .put("protocol", HYPER_OS_PROTOCOL_V3)
                .put("business", BUSINESS_LIVE_CLASS)
                .put("enableFloat", false)
                .put("islandFirstFloat", false)
                .put("isShowNotification", true)
                .put("reopen", true)
                .put("updatable", true)
                .put("orderId", "live_class_${state.courseId}")
                .put("ticker", ticker)
                .put("tickerPic", PIC_KEY_APP)
                .put("aodTitle", state.courseName)
                .put("aodPic", PIC_KEY_APP)
                .put("baseInfo", baseInfo)
                .put("hintInfo", hintInfo)
                .put("picInfo", appPicInfo)
                .put("param_island", paramIsland)

        if (state.phase == LiveClassPhase.IN_PROGRESS) {
            paramV2.put(
                "progressInfo",
                JSONObject()
                    .put("progress", percent)
                    .put("colorProgress", colorHex),
            )
        }

        return JSONObject().put("param_v2", paramV2).toString()
    }
}
