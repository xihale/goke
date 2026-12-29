package app.goke.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.goke.core.focus.FocusTimerState
import app.goke.core.jxfw.GpaScale
import app.goke.core.model.Reminders
import app.goke.core.repair.RepairQuickDraftPrefs
import app.goke.core.todo.QuickAddConfig
import app.goke.core.todo.TodoGroupBy
import app.goke.core.todo.TodoSortBy
import app.goke.core.workstudy.WorkStudyBalancePlanner
import app.goke.core.workstudy.WorkStudyCarryoverRecord
import app.goke.core.workstudy.WorkStudyPolicy
import app.goke.focus.FocusAmbientConfig
import app.goke.focus.FocusAmbientSound
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

enum class ThemeSource { DYNAMIC, CUSTOM }

enum class ThemePaletteStyle { EXPRESSIVE, TONAL_SPOT, VIBRANT, NEUTRAL, MONOCHROME, FIDELITY }

enum class ThemeContrast { REDUCED, DEFAULT, MEDIUM, HIGH }

enum class CourseColorMode { PLANT_CLASSIC, THEME_HARMONIZED, MONET_TONAL }

enum class DarkMode { SYSTEM, LIGHT, DARK }

enum class UpdateInterval { STARTUP, DAILY, WEEKLY, OFF }

enum class WallpaperScaleMode { CROP, FIT, STRETCH }

/** 课表网格课程块与待办时间块的外观样式配置；默认值与原生薄荷课表视觉 100% 一致。 */
data class TimetableCardStyle(
    val cornerRadiusDp: Float = DEFAULT_CORNER_RADIUS_DP,
    val cardInsetDp: Float = DEFAULT_CARD_INSET_DP,
    val borderWidthDp: Float = DEFAULT_BORDER_WIDTH_DP,
    val cardOpacity: Float = DEFAULT_CARD_OPACITY,
    val fontScale: Float = DEFAULT_FONT_SCALE,
    val rowHeightDp: Float = DEFAULT_ROW_HEIGHT_DP,
    val wallpaperUpdatedAt: Long = 0L,
    val wallpaperDim: Float = DEFAULT_WALLPAPER_DIM,
    val wallpaperScaleMode: WallpaperScaleMode = WallpaperScaleMode.CROP,
    val wallpaperScale: Float = DEFAULT_WALLPAPER_SCALE,
    val wallpaperOffsetX: Float = 0f,
    val wallpaperOffsetY: Float = 0f,
    val showRoom: Boolean = true,
    val showGridLines: Boolean = false,
    val showOtherWeekCourses: Boolean = false,
) {
    val hasWallpaper: Boolean get() = wallpaperUpdatedAt > 0L
    val isDefault: Boolean get() = this == Default
    val hasWallpaperTransform: Boolean
        get() =
            wallpaperScaleMode != WallpaperScaleMode.CROP ||
                kotlin.math.abs(wallpaperScale - DEFAULT_WALLPAPER_SCALE) > 0.001f ||
                kotlin.math.abs(wallpaperOffsetX) > 0.001f ||
                kotlin.math.abs(wallpaperOffsetY) > 0.001f

    fun resetWallpaperTransform(): TimetableCardStyle =
        copy(
            wallpaperScaleMode = WallpaperScaleMode.CROP,
            wallpaperScale = DEFAULT_WALLPAPER_SCALE,
            wallpaperOffsetX = 0f,
            wallpaperOffsetY = 0f,
        )

    fun normalized(): TimetableCardStyle =
        copy(
            cornerRadiusDp = cornerRadiusDp.coerceIn(MIN_CORNER_RADIUS_DP, MAX_CORNER_RADIUS_DP),
            cardInsetDp = cardInsetDp.coerceIn(MIN_CARD_INSET_DP, MAX_CARD_INSET_DP),
            borderWidthDp = borderWidthDp.coerceIn(MIN_BORDER_WIDTH_DP, MAX_BORDER_WIDTH_DP),
            cardOpacity = cardOpacity.coerceIn(MIN_CARD_OPACITY, MAX_CARD_OPACITY),
            fontScale = fontScale.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE),
            rowHeightDp = rowHeightDp.coerceIn(MIN_ROW_HEIGHT_DP, MAX_ROW_HEIGHT_DP),
            wallpaperDim = wallpaperDim.coerceIn(MIN_WALLPAPER_DIM, MAX_WALLPAPER_DIM),
            wallpaperUpdatedAt = wallpaperUpdatedAt.coerceAtLeast(0L),
            wallpaperScale = wallpaperScale.coerceIn(MIN_WALLPAPER_SCALE, MAX_WALLPAPER_SCALE),
            wallpaperOffsetX = wallpaperOffsetX.coerceIn(MIN_WALLPAPER_OFFSET, MAX_WALLPAPER_OFFSET),
            wallpaperOffsetY = wallpaperOffsetY.coerceIn(MIN_WALLPAPER_OFFSET, MAX_WALLPAPER_OFFSET),
        )

    companion object {
        const val MIN_CORNER_RADIUS_DP = 0f
        const val MAX_CORNER_RADIUS_DP = 24f
        const val DEFAULT_CORNER_RADIUS_DP = 12f

        const val MIN_CARD_INSET_DP = 0f
        const val MAX_CARD_INSET_DP = 6f
        const val DEFAULT_CARD_INSET_DP = 1.5f

        const val MIN_BORDER_WIDTH_DP = 0f
        const val MAX_BORDER_WIDTH_DP = 3f
        const val DEFAULT_BORDER_WIDTH_DP = 0f

        const val MIN_CARD_OPACITY = 0.15f
        const val MAX_CARD_OPACITY = 1.0f
        const val DEFAULT_CARD_OPACITY = 1.0f

        const val MIN_FONT_SCALE = 0.85f
        const val MAX_FONT_SCALE = 1.30f
        const val DEFAULT_FONT_SCALE = 1.0f

        const val MIN_ROW_HEIGHT_DP = 48f
        const val MAX_ROW_HEIGHT_DP = 88f
        const val DEFAULT_ROW_HEIGHT_DP = 60f

        const val MIN_WALLPAPER_DIM = 0f
        const val MAX_WALLPAPER_DIM = 0.70f
        const val DEFAULT_WALLPAPER_DIM = 0.18f

        const val MIN_WALLPAPER_SCALE = 0.5f
        const val MAX_WALLPAPER_SCALE = 4.0f
        const val DEFAULT_WALLPAPER_SCALE = 1.0f

        const val MIN_WALLPAPER_OFFSET = -1.5f
        const val MAX_WALLPAPER_OFFSET = 1.5f

        val Default = TimetableCardStyle()
    }
}

data class Settings(
    val themeSource: ThemeSource = ThemeSource.DYNAMIC,
    val seedColor: Int = 0xFF2B6CB0.toInt(),
    /** 从当前自定义背景提取的莫奈种子色（0 表示未提取/无自定义背景，此时应用内回退系统取色）。 */
    val wallpaperSeedColor: Int = 0,
    val darkMode: DarkMode = DarkMode.SYSTEM,
    val paletteStyle: ThemePaletteStyle = ThemePaletteStyle.TONAL_SPOT,
    val contrastLevel: ThemeContrast = ThemeContrast.DEFAULT,
    val amoledBlack: Boolean = false,
    val liquidGlass: Boolean = true,
    /** 其他页面也铺设自定义背景并施加磨砂层，同时前景卡片/列表自动半透明。 */
    val wallpaperAllScreens: Boolean = true,
    /** 课表背景模糊半径（dp，0 表示清晰原图）。 */
    val timetableWallpaperBlurDp: Float = 0f,
    /** 其他页面背景模糊半径（dp，强制 ≥ 8dp 确保始终磨砂）。 */
    val otherWallpaperBlurDp: Float = 24f,
    /** 其他页面背景遮罩浓度（0.00..0.80）。 */
    val otherWallpaperDim: Float = 0.24f,
    /** 其他页面前景卡片/列表不透明度（0.20..0.95）。 */
    val otherCardOpacity: Float = 0.32f,
    /** 前景浮层（底栏/抽屉/横幅/玻璃卡片）实时磨砂模糊半径（dp，0..36）。 */
    val foregroundBlurDp: Float = 18f,
    val expressiveColorSpec: Boolean = false,
    val themeScopeShell: Boolean = true,
    val themeScopeCampus: Boolean = true,
    val courseColorMode: CourseColorMode = CourseColorMode.MONET_TONAL,
    val themeScopeWidgets: Boolean = true,
    val timetableCardStyle: TimetableCardStyle = TimetableCardStyle.Default,
    val showTeacher: Boolean = true,
    val showWeekend: Boolean = true,
    val defaultBlockMinutes: Int = 30,
    val remindCourse: Boolean = false,
    val courseRemindMinutes: Int = 15,
    val courseRemindMinutesList: List<Int> = listOf(15),
    val remindExam: Boolean = true,
    val examRemindMinutesList: List<Int> = listOf(60, 1440),
    val examRemindPersistent: Boolean = false,
    val remindTask: Boolean = true,
    val remindEvent: Boolean = true,
    /** 「今日安排」摘要通知，默认关；时间由 [digestHour]/[digestMinute] 决定。 */
    val dailyDigest: Boolean = false,
    /** 每日摘要的触发时间（24 小时制），默认 7:30。 */
    val digestHour: Int = 7,
    val digestMinute: Int = 30,
    /** 「明日预告」晚间摘要通知，默认关；时间由 [eveningDigestHour]/[eveningDigestMinute] 决定。 */
    val eveningDigest: Boolean = false,
    /** 晚间明日预告的触发时间（24 小时制），默认 21:00。 */
    val eveningDigestHour: Int = 21,
    val eveningDigestMinute: Int = 0,
    /** 常驻通知栏的「快速添加待办」入口，默认关。 */
    val quickAddNotif: Boolean = false,
    /** 交换待办滑动方向：左滑完成、右滑改期。 */
    val swapSwipe: Boolean = false,
    /** 完成任务、新建保存等交互的震动反馈，默认开启。 */
    val hapticFeedback: Boolean = true,
    /** 完成任务、新建保存等交互的轻音效反馈，默认开启（随系统静音/震动模式自动静默）。 */
    val soundFeedback: Boolean = true,
    /** 上课期间自动静音（勿扰），下课恢复；需要勿扰权限。 */
    val autoMute: Boolean = false,
    /** 每天自动备份一次全量 JSON 到应用外部目录，默认关。 */
    val autoBackup: Boolean = false,
    val backupKeep: Int = 7,
    val parcelEnabled: Boolean = false,
    /** 演出短信/通知自动识别（新建日程 + 提前 1 天/3 小时/1.5 小时重要提醒），默认关。 */
    val showSmsEnabled: Boolean = false,
    val weekStartsMonday: Boolean = true,
    /** 一次性迁移标记：日程已并入待办。 */
    val unifiedTasks: Boolean = false,
    /** 一次性迁移标记：旧版考试待办已迁入课程表。 */
    val examTasksMigrated: Boolean = false,
    /** 自动检查更新频率，默认每天检查一次（从落地页获取更新清单）。 */
    val updateInterval: UpdateInterval = UpdateInterval.DAILY,
    val lastUpdateCheckAt: Long = 0L,
    val pendingUpdateVersion: String = "",
    val pendingUpdateUrl: String = "",
    val pendingUpdateNotes: String = "",
    val pendingUpdateApkUrl: String = "",
    val pendingUpdateApkSize: Long = 0L,
    val pendingUpdateApkSha256: String = "",
    /** 已在弹窗中点过「以后再说」的版本，同版本不再重复自动弹窗，仍保留在设置页提示。 */
    val dismissedUpdateVersion: String = "",
    val quickRemindKeyword: String = QuickAddConfig.DEFAULT_REMIND_KEYWORD,
    val quickRemindMinutesList: List<Int> = QuickAddConfig.DEFAULT_REMIND_MINUTES,
    val quickRemindPersistentMinutesList: List<Int> = QuickAddConfig.DEFAULT_REMIND_MINUTES,
    val quickRemindBangPersistent: Boolean = true,
    /** 用户在考试安排页手动标记为缓考的场次键。 */
    val deferredExamKeys: Set<String> = emptySet(),
    /** 用户在考试安排页手动取消自动缓考识别的场次键。 */
    val dismissedAutoDeferredExamKeys: Set<String> = emptySet(),
    /** 是否开启匿名使用统计与崩溃上报（PostHog Cloud EU），确认新版说明前绝不初始化。 */
    val telemetryEnabled: Boolean = false,
    /** 用户已确认的匿名统计告知版本（0 表示未确认或仅确认过旧版）；低于当前版本前绝不初始化 PostHog。 */
    val telemetryNoticeVersion: Int = 0,
    /** 上次排班导入选择的人员姓名，下次自动选中。 */
    val shiftPersonName: String = "",
    /** 勤工俭学默认时薪（元/小时），用于本地排班预估薪酬。 */
    val workStudyHourlyWage: Float = 23.7f,
    /** 勤工俭学岗位申请 ID（`job_application_id`），留空时自动从学工系统获取。 */
    val workStudyJobId: String = "",
    /** 勤工俭学排班是否按 1 节 = 1 小时折算（特殊岗位手动开启，默认按实际节次时长）。 */
    val workStudyOnePeriodOneHour: Boolean = false,
    /** 勤工俭学是否启用削峰填谷与跨月结转（默认开启：周 8h / 月 32h）。 */
    val workStudyBalanceEnabled: Boolean = true,
    /** 勤工俭学周上限（小时），超出部分优先在当月其他空闲周填补。 */
    val workStudyWeeklyCapHours: Float = 8f,
    /** 勤工俭学月上限（小时），超出部分记录并结转至下月填报。 */
    val workStudyMonthlyCapHours: Float = 32f,
    /** 勤工俭学跨月结转台账 JSON（非敏感记录）。 */
    val workStudyCarryoverJson: String = "",
    /** 上课前与上课中的实时课程通知（Android 16 实况更新 / 状态栏胶囊），默认开启。 */
    val liveClassEnabled: Boolean = true,
    /** 总务报修本地常用地点预设与最近故障偏好（仅存本机，不进跨设备同步包）。 */
    val repairDraftPrefs: RepairQuickDraftPrefs = RepairQuickDraftPrefs(),
    /** 成绩页默认使用的绩点制式（5.0 / 4.0 / WES / 百分制）。 */
    val gpaScale: GpaScale = GpaScale.GDUT_5,
    /** 专注计时白噪音/环境音预设（默认关闭）。 */
    val focusAmbientSound: FocusAmbientSound = FocusAmbientSound.OFF,
    /** 专注计时环境音量（0f..1f）。 */
    val focusAmbientVolume: Float = FocusAmbientConfig.DEFAULT_VOLUME,
    /** 专注计时进入休息阶段时是否自动静音环境音。 */
    val focusAmbientMuteOnBreak: Boolean = true,
    /** 专注番茄钟默认专注时长（分钟，1..180）。 */
    val focusWorkMinutes: Int = FocusTimerState.DEFAULT_WORK_MINUTES,
    /** 专注番茄钟默认短休息时长（分钟，1..60）。 */
    val focusBreakMinutes: Int = FocusTimerState.DEFAULT_BREAK_MINUTES,
    /** 专注番茄钟默认长休息时长（分钟，1..60）。 */
    val focusLongBreakMinutes: Int = FocusTimerState.DEFAULT_LONG_BREAK_MINUTES,
    /** 每完成多少轮专注后进入长休息（2..8）。 */
    val focusLongBreakInterval: Int = FocusTimerState.DEFAULT_LONG_BREAK_INTERVAL,
    /** 专注完成后是否自动开始休息。 */
    val focusAutoStartBreak: Boolean = false,
    /** 休息完成后是否自动开始下一轮专注。 */
    val focusAutoStartNextWork: Boolean = false,
    /** 待办页分组方式（默认按日期时间线）。 */
    val todoGroupBy: TodoGroupBy = TodoGroupBy.DATE,
    /** 待办页排序方式（默认按截止时间）。 */
    val todoSortBy: TodoSortBy = TodoSortBy.DUE_DATE,
) {
    val focusAmbientConfig: FocusAmbientConfig
        get() =
            FocusAmbientConfig(
                sound = focusAmbientSound,
                volume = focusAmbientVolume,
                muteOnBreak = focusAmbientMuteOnBreak,
            ).normalized()

    val smsCaptureEnabled: Boolean
        get() = parcelEnabled || showSmsEnabled

    val quickAddConfig: QuickAddConfig
        get() =
            QuickAddConfig(
                remindKeyword = quickRemindKeyword,
                remindMinutesList = quickRemindMinutesList,
                persistentRemindMinutesList = quickRemindPersistentMinutesList,
                bangPersistent = quickRemindBangPersistent,
            )

    val effectiveCourseRemindMinutes: List<Int>
        get() =
            Reminders
                .normalize(if (courseRemindMinutesList.isEmpty()) courseRemindMinutes else null, courseRemindMinutesList)
                .ifEmpty { listOf(courseRemindMinutes.coerceAtLeast(0)) }

    val effectiveExamRemindMinutes: List<Int>
        get() =
            Reminders
                .normalize(null, examRemindMinutesList)
                .ifEmpty { listOf(60, 1440) }

    val workStudyPolicy: WorkStudyPolicy
        get() =
            WorkStudyPolicy(
                weeklyCapHours = workStudyWeeklyCapHours.toDouble().coerceIn(1.0, 40.0),
                monthlyCapHours = workStudyMonthlyCapHours.toDouble().coerceIn(4.0, 160.0),
                enabled = workStudyBalanceEnabled,
            )

    val workStudyCarryovers: List<WorkStudyCarryoverRecord>
        get() = WorkStudyBalancePlanner.decodeCarryovers(workStudyCarryoverJson)

    fun resetFrostedDefaults(): Settings {
        val defaults = Settings()
        return copy(
            timetableWallpaperBlurDp = defaults.timetableWallpaperBlurDp,
            otherWallpaperBlurDp = defaults.otherWallpaperBlurDp,
            otherWallpaperDim = defaults.otherWallpaperDim,
            otherCardOpacity = defaults.otherCardOpacity,
            foregroundBlurDp = defaults.foregroundBlurDp,
        )
    }

    companion object {
        const val MIN_TIMETABLE_WALLPAPER_BLUR_DP = 0f
        const val MAX_TIMETABLE_WALLPAPER_BLUR_DP = 36f
        const val MIN_OTHER_WALLPAPER_BLUR_DP = 8f
        const val MAX_OTHER_WALLPAPER_BLUR_DP = 48f
        const val MIN_OTHER_WALLPAPER_DIM = 0f
        const val MAX_OTHER_WALLPAPER_DIM = 0.80f
        const val MIN_OTHER_CARD_OPACITY = 0.20f
        const val MAX_OTHER_CARD_OPACITY = 0.95f
        const val MIN_SURFACE_CONTAINER_LOWEST_ALPHA = 0.18f
        const val MIN_FOREGROUND_BLUR_DP = 0f
        const val MAX_FOREGROUND_BLUR_DP = 36f
    }
}

/** 轻量设置存储（SharedPreferences + StateFlow）。同步令牌等敏感值另存于 [SecretStore]，不进此处。 */
class SettingsStore(
    context: Context,
) {
    private val sp: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val _flow = MutableStateFlow(read())
    val flow: StateFlow<Settings> = _flow.asStateFlow()
    val value: Settings get() = _flow.value

    private fun readMinutesList(
        key: String,
        fallback: List<Int>,
    ): List<Int> {
        val raw = sp.getString(key, null) ?: return fallback
        val parsed = raw.split(',').mapNotNull { it.trim().toIntOrNull() }
        return Reminders.normalize(null, parsed).ifEmpty { fallback }
    }

    private fun read(): Settings {
        val d = Settings()
        val dStyle = d.timetableCardStyle
        val legacyBgMode = sp.getString("timetableCardBackgroundMode", null)
        val cornerRadiusDp =
            if (sp.contains("timetableCardCornerRadiusF")) {
                sp.getFloat("timetableCardCornerRadiusF", dStyle.cornerRadiusDp)
            } else {
                sp.getInt("timetableCardCornerRadiusDp", dStyle.cornerRadiusDp.toInt()).toFloat()
            }
        val cardInsetDp =
            if (sp.contains("timetableCardInsetDp")) {
                sp.getFloat("timetableCardInsetDp", dStyle.cardInsetDp)
            } else {
                when (sp.getString("timetableCardSpacing", null)) {
                    "COMPACT" -> 0.5f
                    "STANDARD" -> 1.5f
                    "LOOSE" -> 3.5f
                    else -> dStyle.cardInsetDp
                }
            }
        val borderWidthDp =
            if (sp.contains("timetableCardBorderWidthDp")) {
                sp.getFloat("timetableCardBorderWidthDp", dStyle.borderWidthDp)
            } else {
                when (sp.getString("timetableCardBorder", null)) {
                    "NONE" -> 0f
                    "THIN" -> 1f
                    "MEDIUM" -> 2f
                    else -> dStyle.borderWidthDp
                }
            }
        val cardOpacity =
            if (sp.contains("timetableCardOpacity")) {
                sp.getFloat("timetableCardOpacity", dStyle.cardOpacity)
            } else if (legacyBgMode == "TRANSLUCENT") {
                sp.getFloat("timetableCardBackgroundAlpha", 0.72f)
            } else {
                dStyle.cardOpacity
            }
        val fontScale =
            if (sp.contains("timetableCardFontScale")) {
                sp.getFloat("timetableCardFontScale", dStyle.fontScale)
            } else {
                when (sp.getString("timetableCardFontSize", null)) {
                    "SMALL" -> 0.90f
                    "STANDARD" -> 1.0f
                    "LARGE" -> 1.15f
                    else -> dStyle.fontScale
                }
            }
        val cardStyle =
            TimetableCardStyle(
                cornerRadiusDp = cornerRadiusDp,
                cardInsetDp = cardInsetDp,
                borderWidthDp = borderWidthDp,
                cardOpacity = cardOpacity,
                fontScale = fontScale,
                rowHeightDp = sp.getFloat("timetableCardRowHeightDp", dStyle.rowHeightDp),
                wallpaperUpdatedAt = sp.getLong("timetableWallpaperUpdatedAt", dStyle.wallpaperUpdatedAt),
                wallpaperDim = sp.getFloat("timetableWallpaperDim", dStyle.wallpaperDim),
                wallpaperScaleMode =
                    runCatching {
                        WallpaperScaleMode.valueOf(sp.getString("timetableWallpaperScaleMode", dStyle.wallpaperScaleMode.name)!!)
                    }.getOrDefault(dStyle.wallpaperScaleMode),
                wallpaperScale = sp.getFloat("timetableWallpaperScale", dStyle.wallpaperScale),
                wallpaperOffsetX = sp.getFloat("timetableWallpaperOffsetX", dStyle.wallpaperOffsetX),
                wallpaperOffsetY = sp.getFloat("timetableWallpaperOffsetY", dStyle.wallpaperOffsetY),
                showRoom = sp.getBoolean("timetableShowRoom", dStyle.showRoom),
                showGridLines = sp.getBoolean("timetableShowGridLines", dStyle.showGridLines),
                showOtherWeekCourses = sp.getBoolean("timetableShowOtherWeekCourses", dStyle.showOtherWeekCourses),
            ).normalized()
        val courseRemind = sp.getInt("courseRemindMinutes", d.courseRemindMinutes).coerceAtLeast(0)
        val parsedRemindList = readMinutesList("courseRemindMinutesList", listOf(courseRemind))
        val parsedExamRemindList = readMinutesList("examRemindMinutesList", d.examRemindMinutesList)
        return Settings(
            themeSource = runCatching { ThemeSource.valueOf(sp.getString("themeSource", d.themeSource.name)!!) }.getOrDefault(d.themeSource),
            seedColor = sp.getInt("seedColor", d.seedColor),
            wallpaperSeedColor = sp.getInt("wallpaperSeedColor", d.wallpaperSeedColor),
            darkMode = runCatching { DarkMode.valueOf(sp.getString("darkMode", d.darkMode.name)!!) }.getOrDefault(d.darkMode),
            paletteStyle = runCatching { ThemePaletteStyle.valueOf(sp.getString("paletteStyle", d.paletteStyle.name)!!) }.getOrDefault(d.paletteStyle),
            contrastLevel = runCatching { ThemeContrast.valueOf(sp.getString("contrastLevel", d.contrastLevel.name)!!) }.getOrDefault(d.contrastLevel),
            amoledBlack = sp.getBoolean("amoledBlack", d.amoledBlack),
            liquidGlass = sp.getBoolean("liquidGlass", d.liquidGlass),
            wallpaperAllScreens = sp.getBoolean("wallpaperAllScreens", d.wallpaperAllScreens),
            timetableWallpaperBlurDp =
                sp.getFloat("timetableWallpaperBlurDp", d.timetableWallpaperBlurDp).coerceIn(
                    Settings.MIN_TIMETABLE_WALLPAPER_BLUR_DP,
                    Settings.MAX_TIMETABLE_WALLPAPER_BLUR_DP,
                ),
            otherWallpaperBlurDp =
                sp.getFloat("otherWallpaperBlurDp", d.otherWallpaperBlurDp).coerceIn(
                    Settings.MIN_OTHER_WALLPAPER_BLUR_DP,
                    Settings.MAX_OTHER_WALLPAPER_BLUR_DP,
                ),
            otherWallpaperDim =
                sp.getFloat("otherWallpaperDim", d.otherWallpaperDim).coerceIn(
                    Settings.MIN_OTHER_WALLPAPER_DIM,
                    Settings.MAX_OTHER_WALLPAPER_DIM,
                ),
            otherCardOpacity =
                sp.getFloat("otherCardOpacity", d.otherCardOpacity).coerceIn(
                    Settings.MIN_OTHER_CARD_OPACITY,
                    Settings.MAX_OTHER_CARD_OPACITY,
                ),
            foregroundBlurDp =
                sp.getFloat("foregroundBlurDp", d.foregroundBlurDp).coerceIn(
                    Settings.MIN_FOREGROUND_BLUR_DP,
                    Settings.MAX_FOREGROUND_BLUR_DP,
                ),
            expressiveColorSpec = sp.getBoolean("expressiveColorSpec", d.expressiveColorSpec),
            themeScopeShell = sp.getBoolean("themeScopeShell", d.themeScopeShell),
            themeScopeCampus = sp.getBoolean("themeScopeCampus", d.themeScopeCampus),
            courseColorMode = runCatching { CourseColorMode.valueOf(sp.getString("courseColorMode", d.courseColorMode.name)!!) }.getOrDefault(d.courseColorMode),
            themeScopeWidgets = sp.getBoolean("themeScopeWidgets", d.themeScopeWidgets),
            timetableCardStyle = cardStyle,
            showTeacher = sp.getBoolean("showTeacher", d.showTeacher),
            showWeekend = sp.getBoolean("showWeekend", d.showWeekend),
            defaultBlockMinutes = sp.getInt("defaultBlockMinutes", d.defaultBlockMinutes),
            remindCourse = sp.getBoolean("remindCourse", d.remindCourse),
            courseRemindMinutes = parsedRemindList.first(),
            courseRemindMinutesList = parsedRemindList,
            remindExam = sp.getBoolean("remindExam", d.remindExam),
            examRemindMinutesList = parsedExamRemindList,
            examRemindPersistent = sp.getBoolean("examRemindPersistent", d.examRemindPersistent),
            remindTask = sp.getBoolean("remindTask", d.remindTask),
            remindEvent = sp.getBoolean("remindEvent", d.remindEvent),
            dailyDigest = sp.getBoolean("dailyDigest", d.dailyDigest),
            digestHour = sp.getInt("digestHour", d.digestHour).coerceIn(0, 23),
            digestMinute = sp.getInt("digestMinute", d.digestMinute).coerceIn(0, 59),
            eveningDigest = sp.getBoolean("eveningDigest", d.eveningDigest),
            eveningDigestHour = sp.getInt("eveningDigestHour", d.eveningDigestHour).coerceIn(0, 23),
            eveningDigestMinute = sp.getInt("eveningDigestMinute", d.eveningDigestMinute).coerceIn(0, 59),
            quickAddNotif = sp.getBoolean("quickAddNotif", d.quickAddNotif),
            swapSwipe = sp.getBoolean("swapSwipe", d.swapSwipe),
            hapticFeedback = sp.getBoolean("hapticFeedback", d.hapticFeedback),
            soundFeedback = sp.getBoolean("soundFeedback", d.soundFeedback),
            autoMute = sp.getBoolean("autoMute", d.autoMute),
            autoBackup = sp.getBoolean("autoBackup", d.autoBackup),
            backupKeep = sp.getInt("backupKeep", d.backupKeep),
            parcelEnabled = sp.getBoolean("parcelEnabled", d.parcelEnabled),
            showSmsEnabled = sp.getBoolean("showSmsEnabled", d.showSmsEnabled),
            weekStartsMonday = sp.getBoolean("weekStartsMonday", d.weekStartsMonday),
            unifiedTasks = sp.getBoolean("unifiedTasks", d.unifiedTasks),
            examTasksMigrated = sp.getBoolean("examTasksMigrated", d.examTasksMigrated),
            updateInterval = runCatching { UpdateInterval.valueOf(sp.getString("updateInterval", d.updateInterval.name)!!) }.getOrDefault(d.updateInterval),
            lastUpdateCheckAt = sp.getLong("lastUpdateCheckAt", d.lastUpdateCheckAt),
            pendingUpdateVersion = sp.getString("pendingUpdateVersion", d.pendingUpdateVersion)!!,
            pendingUpdateUrl = sp.getString("pendingUpdateUrl", d.pendingUpdateUrl)!!,
            pendingUpdateNotes = sp.getString("pendingUpdateNotes", d.pendingUpdateNotes)!!,
            pendingUpdateApkUrl = sp.getString("pendingUpdateApkUrl", d.pendingUpdateApkUrl)!!,
            pendingUpdateApkSize = sp.getLong("pendingUpdateApkSize", d.pendingUpdateApkSize),
            pendingUpdateApkSha256 = sp.getString("pendingUpdateApkSha256", d.pendingUpdateApkSha256)!!,
            dismissedUpdateVersion = sp.getString("dismissedUpdateVersion", d.dismissedUpdateVersion)!!,
            quickRemindKeyword = (sp.getString("quickRemindKeyword", d.quickRemindKeyword) ?: d.quickRemindKeyword).trim(),
            quickRemindMinutesList = readMinutesList("quickRemindMinutesList", d.quickRemindMinutesList),
            quickRemindPersistentMinutesList = readMinutesList("quickRemindPersistentMinutesList", d.quickRemindPersistentMinutesList),
            quickRemindBangPersistent = sp.getBoolean("quickRemindBangPersistent", d.quickRemindBangPersistent),
            deferredExamKeys = sp.getStringSet("deferredExamKeys", emptySet()).orEmpty().toSet(),
            dismissedAutoDeferredExamKeys = sp.getStringSet("dismissedAutoDeferredExamKeys", emptySet()).orEmpty().toSet(),
            telemetryEnabled = sp.getBoolean("telemetryEnabled", d.telemetryEnabled),
            telemetryNoticeVersion = sp.getInt("telemetryNoticeVersion", d.telemetryNoticeVersion),
            shiftPersonName = sp.getString("shiftPersonName", d.shiftPersonName) ?: d.shiftPersonName,
            workStudyHourlyWage = sp.getFloat("workStudyHourlyWage", d.workStudyHourlyWage).coerceIn(0f, 500f),
            workStudyJobId = runCatching { sp.getString("workStudyJobId", d.workStudyJobId) }.getOrNull()?.trim().orEmpty(),
            workStudyOnePeriodOneHour = sp.getBoolean("workStudyOnePeriodOneHour", d.workStudyOnePeriodOneHour),
            workStudyBalanceEnabled = sp.getBoolean("workStudyBalanceEnabled", d.workStudyBalanceEnabled),
            workStudyWeeklyCapHours = sp.getFloat("workStudyWeeklyCapHours", d.workStudyWeeklyCapHours).coerceIn(1f, 40f),
            workStudyMonthlyCapHours = sp.getFloat("workStudyMonthlyCapHours", d.workStudyMonthlyCapHours).coerceIn(4f, 160f),
            workStudyCarryoverJson = sp.getString("workStudyCarryoverJson", d.workStudyCarryoverJson).orEmpty(),
            liveClassEnabled = sp.getBoolean("liveClassEnabled", d.liveClassEnabled),
            repairDraftPrefs =
                sp.getString("repairDraftPrefs", null)?.let { raw ->
                    runCatching { json.decodeFromString<RepairQuickDraftPrefs>(raw) }.getOrNull()
                } ?: d.repairDraftPrefs,
            gpaScale = runCatching { GpaScale.valueOf(sp.getString("gpaScale", d.gpaScale.name)!!) }.getOrDefault(d.gpaScale),
            focusAmbientSound =
                runCatching {
                    FocusAmbientSound.valueOf(sp.getString("focusAmbientSound", d.focusAmbientSound.name)!!)
                }.getOrDefault(d.focusAmbientSound),
            focusAmbientVolume = sp.getFloat("focusAmbientVolume", d.focusAmbientVolume).coerceIn(0f, 1f),
            focusAmbientMuteOnBreak = sp.getBoolean("focusAmbientMuteOnBreak", d.focusAmbientMuteOnBreak),
            focusWorkMinutes =
                sp.getInt("focusWorkMinutes", d.focusWorkMinutes).coerceIn(
                    FocusTimerState.MIN_WORK_MINUTES,
                    FocusTimerState.MAX_WORK_MINUTES,
                ),
            focusBreakMinutes =
                sp.getInt("focusBreakMinutes", d.focusBreakMinutes).coerceIn(
                    FocusTimerState.MIN_BREAK_MINUTES,
                    FocusTimerState.MAX_BREAK_MINUTES,
                ),
            focusLongBreakMinutes =
                sp.getInt("focusLongBreakMinutes", d.focusLongBreakMinutes).coerceIn(
                    FocusTimerState.MIN_BREAK_MINUTES,
                    FocusTimerState.MAX_BREAK_MINUTES,
                ),
            focusLongBreakInterval =
                sp.getInt("focusLongBreakInterval", d.focusLongBreakInterval).coerceIn(
                    FocusTimerState.MIN_LONG_BREAK_INTERVAL,
                    FocusTimerState.MAX_LONG_BREAK_INTERVAL,
                ),
            focusAutoStartBreak = sp.getBoolean("focusAutoStartBreak", d.focusAutoStartBreak),
            focusAutoStartNextWork = sp.getBoolean("focusAutoStartNextWork", d.focusAutoStartNextWork),
            todoGroupBy =
                runCatching {
                    TodoGroupBy.valueOf(sp.getString("todoGroupBy", d.todoGroupBy.name)!!)
                }.getOrDefault(d.todoGroupBy),
            todoSortBy =
                runCatching {
                    TodoSortBy.valueOf(sp.getString("todoSortBy", d.todoSortBy.name)!!)
                }.getOrDefault(d.todoSortBy),
        )
    }

    @Synchronized
    fun update(block: (Settings) -> Settings) {
        val prev = _flow.value
        val n =
            block(prev).let { raw ->
                val list = raw.effectiveCourseRemindMinutes
                val examList = raw.effectiveExamRemindMinutes
                val qRemind = Reminders.normalize(null, raw.quickRemindMinutesList).ifEmpty { QuickAddConfig.DEFAULT_REMIND_MINUTES }
                val qBangRemind =
                    Reminders.normalize(null, raw.quickRemindPersistentMinutesList).ifEmpty {
                        QuickAddConfig.DEFAULT_REMIND_MINUTES
                    }
                raw.copy(
                    timetableWallpaperBlurDp =
                        raw.timetableWallpaperBlurDp.coerceIn(
                            Settings.MIN_TIMETABLE_WALLPAPER_BLUR_DP,
                            Settings.MAX_TIMETABLE_WALLPAPER_BLUR_DP,
                        ),
                    otherWallpaperBlurDp =
                        raw.otherWallpaperBlurDp.coerceIn(
                            Settings.MIN_OTHER_WALLPAPER_BLUR_DP,
                            Settings.MAX_OTHER_WALLPAPER_BLUR_DP,
                        ),
                    otherWallpaperDim =
                        raw.otherWallpaperDim.coerceIn(
                            Settings.MIN_OTHER_WALLPAPER_DIM,
                            Settings.MAX_OTHER_WALLPAPER_DIM,
                        ),
                    otherCardOpacity =
                        raw.otherCardOpacity.coerceIn(
                            Settings.MIN_OTHER_CARD_OPACITY,
                            Settings.MAX_OTHER_CARD_OPACITY,
                        ),
                    foregroundBlurDp =
                        raw.foregroundBlurDp.coerceIn(
                            Settings.MIN_FOREGROUND_BLUR_DP,
                            Settings.MAX_FOREGROUND_BLUR_DP,
                        ),
                    timetableCardStyle = raw.timetableCardStyle.normalized(),
                    courseRemindMinutes = list.first(),
                    courseRemindMinutesList = list,
                    examRemindMinutesList = examList,
                    quickRemindKeyword = raw.quickRemindKeyword.trim(),
                    quickRemindMinutesList = qRemind,
                    quickRemindPersistentMinutesList = qBangRemind,
                    shiftPersonName = raw.shiftPersonName.trim(),
                    workStudyHourlyWage = raw.workStudyHourlyWage.coerceIn(0f, 500f),
                    workStudyJobId = raw.workStudyJobId.trim(),
                    workStudyWeeklyCapHours = raw.workStudyWeeklyCapHours.coerceIn(1f, 40f),
                    workStudyMonthlyCapHours = raw.workStudyMonthlyCapHours.coerceIn(4f, 160f),
                    focusAmbientVolume = raw.focusAmbientVolume.coerceIn(0f, 1f),
                    focusWorkMinutes =
                        raw.focusWorkMinutes.coerceIn(
                            FocusTimerState.MIN_WORK_MINUTES,
                            FocusTimerState.MAX_WORK_MINUTES,
                        ),
                    focusBreakMinutes =
                        raw.focusBreakMinutes.coerceIn(
                            FocusTimerState.MIN_BREAK_MINUTES,
                            FocusTimerState.MAX_BREAK_MINUTES,
                        ),
                    focusLongBreakMinutes =
                        raw.focusLongBreakMinutes.coerceIn(
                            FocusTimerState.MIN_BREAK_MINUTES,
                            FocusTimerState.MAX_BREAK_MINUTES,
                        ),
                    focusLongBreakInterval =
                        raw.focusLongBreakInterval.coerceIn(
                            FocusTimerState.MIN_LONG_BREAK_INTERVAL,
                            FocusTimerState.MAX_LONG_BREAK_INTERVAL,
                        ),
                )
            }
        if (n == prev) return
        val style = n.timetableCardStyle
        val prevStyle = prev.timetableCardStyle
        sp.edit {
            if (n.themeSource != prev.themeSource) putString("themeSource", n.themeSource.name)
            if (n.seedColor != prev.seedColor) putInt("seedColor", n.seedColor)
            if (n.wallpaperSeedColor != prev.wallpaperSeedColor) putInt("wallpaperSeedColor", n.wallpaperSeedColor)
            if (n.darkMode != prev.darkMode) putString("darkMode", n.darkMode.name)
            if (n.paletteStyle != prev.paletteStyle) putString("paletteStyle", n.paletteStyle.name)
            if (n.contrastLevel != prev.contrastLevel) putString("contrastLevel", n.contrastLevel.name)
            if (n.amoledBlack != prev.amoledBlack) putBoolean("amoledBlack", n.amoledBlack)
            if (n.liquidGlass != prev.liquidGlass) putBoolean("liquidGlass", n.liquidGlass)
            if (n.wallpaperAllScreens != prev.wallpaperAllScreens) putBoolean("wallpaperAllScreens", n.wallpaperAllScreens)
            if (n.timetableWallpaperBlurDp != prev.timetableWallpaperBlurDp) {
                putFloat("timetableWallpaperBlurDp", n.timetableWallpaperBlurDp)
            }
            if (n.otherWallpaperBlurDp != prev.otherWallpaperBlurDp) {
                putFloat("otherWallpaperBlurDp", n.otherWallpaperBlurDp)
            }
            if (n.otherWallpaperDim != prev.otherWallpaperDim) putFloat("otherWallpaperDim", n.otherWallpaperDim)
            if (n.otherCardOpacity != prev.otherCardOpacity) putFloat("otherCardOpacity", n.otherCardOpacity)
            if (n.foregroundBlurDp != prev.foregroundBlurDp) putFloat("foregroundBlurDp", n.foregroundBlurDp)
            if (n.expressiveColorSpec != prev.expressiveColorSpec) putBoolean("expressiveColorSpec", n.expressiveColorSpec)
            if (n.themeScopeShell != prev.themeScopeShell) putBoolean("themeScopeShell", n.themeScopeShell)
            if (n.themeScopeCampus != prev.themeScopeCampus) putBoolean("themeScopeCampus", n.themeScopeCampus)
            if (n.courseColorMode != prev.courseColorMode) putString("courseColorMode", n.courseColorMode.name)
            if (n.themeScopeWidgets != prev.themeScopeWidgets) putBoolean("themeScopeWidgets", n.themeScopeWidgets)
            if (style != prevStyle) {
                if (style.cornerRadiusDp != prevStyle.cornerRadiusDp) {
                    putFloat("timetableCardCornerRadiusF", style.cornerRadiusDp)
                }
                if (style.cardInsetDp != prevStyle.cardInsetDp) putFloat("timetableCardInsetDp", style.cardInsetDp)
                if (style.borderWidthDp != prevStyle.borderWidthDp) {
                    putFloat("timetableCardBorderWidthDp", style.borderWidthDp)
                }
                if (style.cardOpacity != prevStyle.cardOpacity) putFloat("timetableCardOpacity", style.cardOpacity)
                if (style.fontScale != prevStyle.fontScale) putFloat("timetableCardFontScale", style.fontScale)
                if (style.rowHeightDp != prevStyle.rowHeightDp) putFloat("timetableCardRowHeightDp", style.rowHeightDp)
                if (style.wallpaperUpdatedAt != prevStyle.wallpaperUpdatedAt) {
                    putLong("timetableWallpaperUpdatedAt", style.wallpaperUpdatedAt)
                }
                if (style.wallpaperDim != prevStyle.wallpaperDim) putFloat("timetableWallpaperDim", style.wallpaperDim)
                if (style.wallpaperScaleMode != prevStyle.wallpaperScaleMode) {
                    putString("timetableWallpaperScaleMode", style.wallpaperScaleMode.name)
                }
                if (style.wallpaperScale != prevStyle.wallpaperScale) {
                    putFloat("timetableWallpaperScale", style.wallpaperScale)
                }
                if (style.wallpaperOffsetX != prevStyle.wallpaperOffsetX) {
                    putFloat("timetableWallpaperOffsetX", style.wallpaperOffsetX)
                }
                if (style.wallpaperOffsetY != prevStyle.wallpaperOffsetY) {
                    putFloat("timetableWallpaperOffsetY", style.wallpaperOffsetY)
                }
                if (style.showRoom != prevStyle.showRoom) putBoolean("timetableShowRoom", style.showRoom)
                if (style.showGridLines != prevStyle.showGridLines) {
                    putBoolean("timetableShowGridLines", style.showGridLines)
                }
                if (style.showOtherWeekCourses != prevStyle.showOtherWeekCourses) {
                    putBoolean("timetableShowOtherWeekCourses", style.showOtherWeekCourses)
                }
            }
            if (n.showTeacher != prev.showTeacher) putBoolean("showTeacher", n.showTeacher)
            if (n.showWeekend != prev.showWeekend) putBoolean("showWeekend", n.showWeekend)
            if (n.defaultBlockMinutes != prev.defaultBlockMinutes) putInt("defaultBlockMinutes", n.defaultBlockMinutes)
            if (n.remindCourse != prev.remindCourse) putBoolean("remindCourse", n.remindCourse)
            if (n.courseRemindMinutes != prev.courseRemindMinutes) putInt("courseRemindMinutes", n.courseRemindMinutes)
            if (n.courseRemindMinutesList != prev.courseRemindMinutesList) {
                putString("courseRemindMinutesList", n.courseRemindMinutesList.joinToString(","))
            }
            if (n.remindExam != prev.remindExam) putBoolean("remindExam", n.remindExam)
            if (n.examRemindMinutesList != prev.examRemindMinutesList) {
                putString("examRemindMinutesList", n.examRemindMinutesList.joinToString(","))
            }
            if (n.examRemindPersistent != prev.examRemindPersistent) {
                putBoolean("examRemindPersistent", n.examRemindPersistent)
            }
            if (n.remindTask != prev.remindTask) putBoolean("remindTask", n.remindTask)
            if (n.remindEvent != prev.remindEvent) putBoolean("remindEvent", n.remindEvent)
            if (n.dailyDigest != prev.dailyDigest) putBoolean("dailyDigest", n.dailyDigest)
            if (n.digestHour != prev.digestHour) putInt("digestHour", n.digestHour)
            if (n.digestMinute != prev.digestMinute) putInt("digestMinute", n.digestMinute)
            if (n.eveningDigest != prev.eveningDigest) putBoolean("eveningDigest", n.eveningDigest)
            if (n.eveningDigestHour != prev.eveningDigestHour) putInt("eveningDigestHour", n.eveningDigestHour)
            if (n.eveningDigestMinute != prev.eveningDigestMinute) putInt("eveningDigestMinute", n.eveningDigestMinute)
            if (n.quickAddNotif != prev.quickAddNotif) putBoolean("quickAddNotif", n.quickAddNotif)
            if (n.swapSwipe != prev.swapSwipe) putBoolean("swapSwipe", n.swapSwipe)
            if (n.hapticFeedback != prev.hapticFeedback) putBoolean("hapticFeedback", n.hapticFeedback)
            if (n.soundFeedback != prev.soundFeedback) putBoolean("soundFeedback", n.soundFeedback)
            if (n.autoMute != prev.autoMute) putBoolean("autoMute", n.autoMute)
            if (n.autoBackup != prev.autoBackup) putBoolean("autoBackup", n.autoBackup)
            if (n.backupKeep != prev.backupKeep) putInt("backupKeep", n.backupKeep)
            if (n.parcelEnabled != prev.parcelEnabled) putBoolean("parcelEnabled", n.parcelEnabled)
            if (n.showSmsEnabled != prev.showSmsEnabled) putBoolean("showSmsEnabled", n.showSmsEnabled)
            if (n.weekStartsMonday != prev.weekStartsMonday) putBoolean("weekStartsMonday", n.weekStartsMonday)
            if (n.unifiedTasks != prev.unifiedTasks) putBoolean("unifiedTasks", n.unifiedTasks)
            if (n.examTasksMigrated != prev.examTasksMigrated) putBoolean("examTasksMigrated", n.examTasksMigrated)
            if (n.updateInterval != prev.updateInterval) putString("updateInterval", n.updateInterval.name)
            if (n.lastUpdateCheckAt != prev.lastUpdateCheckAt) putLong("lastUpdateCheckAt", n.lastUpdateCheckAt)
            if (n.pendingUpdateVersion != prev.pendingUpdateVersion) {
                putString("pendingUpdateVersion", n.pendingUpdateVersion)
            }
            if (n.pendingUpdateUrl != prev.pendingUpdateUrl) putString("pendingUpdateUrl", n.pendingUpdateUrl)
            if (n.pendingUpdateNotes != prev.pendingUpdateNotes) putString("pendingUpdateNotes", n.pendingUpdateNotes)
            if (n.pendingUpdateApkUrl != prev.pendingUpdateApkUrl) {
                putString("pendingUpdateApkUrl", n.pendingUpdateApkUrl)
            }
            if (n.pendingUpdateApkSize != prev.pendingUpdateApkSize) {
                putLong("pendingUpdateApkSize", n.pendingUpdateApkSize)
            }
            if (n.pendingUpdateApkSha256 != prev.pendingUpdateApkSha256) {
                putString("pendingUpdateApkSha256", n.pendingUpdateApkSha256)
            }
            if (n.dismissedUpdateVersion != prev.dismissedUpdateVersion) {
                putString("dismissedUpdateVersion", n.dismissedUpdateVersion)
            }
            if (n.quickRemindKeyword != prev.quickRemindKeyword) putString("quickRemindKeyword", n.quickRemindKeyword)
            if (n.quickRemindMinutesList != prev.quickRemindMinutesList) {
                putString("quickRemindMinutesList", n.quickRemindMinutesList.joinToString(","))
            }
            if (n.quickRemindPersistentMinutesList != prev.quickRemindPersistentMinutesList) {
                putString("quickRemindPersistentMinutesList", n.quickRemindPersistentMinutesList.joinToString(","))
            }
            if (n.quickRemindBangPersistent != prev.quickRemindBangPersistent) {
                putBoolean("quickRemindBangPersistent", n.quickRemindBangPersistent)
            }
            if (n.deferredExamKeys != prev.deferredExamKeys) {
                putStringSet("deferredExamKeys", n.deferredExamKeys.toSet())
            }
            if (n.dismissedAutoDeferredExamKeys != prev.dismissedAutoDeferredExamKeys) {
                putStringSet("dismissedAutoDeferredExamKeys", n.dismissedAutoDeferredExamKeys.toSet())
            }
            if (n.telemetryEnabled != prev.telemetryEnabled) putBoolean("telemetryEnabled", n.telemetryEnabled)
            if (n.telemetryNoticeVersion != prev.telemetryNoticeVersion) {
                putInt("telemetryNoticeVersion", n.telemetryNoticeVersion)
            }
            if (n.shiftPersonName != prev.shiftPersonName) putString("shiftPersonName", n.shiftPersonName)
            if (n.workStudyHourlyWage != prev.workStudyHourlyWage) {
                putFloat("workStudyHourlyWage", n.workStudyHourlyWage)
            }
            if (n.workStudyJobId != prev.workStudyJobId) putString("workStudyJobId", n.workStudyJobId)
            if (n.workStudyOnePeriodOneHour != prev.workStudyOnePeriodOneHour) {
                putBoolean("workStudyOnePeriodOneHour", n.workStudyOnePeriodOneHour)
            }
            if (n.workStudyBalanceEnabled != prev.workStudyBalanceEnabled) {
                putBoolean("workStudyBalanceEnabled", n.workStudyBalanceEnabled)
            }
            if (n.workStudyWeeklyCapHours != prev.workStudyWeeklyCapHours) {
                putFloat("workStudyWeeklyCapHours", n.workStudyWeeklyCapHours)
            }
            if (n.workStudyMonthlyCapHours != prev.workStudyMonthlyCapHours) {
                putFloat("workStudyMonthlyCapHours", n.workStudyMonthlyCapHours)
            }
            if (n.workStudyCarryoverJson != prev.workStudyCarryoverJson) {
                putString("workStudyCarryoverJson", n.workStudyCarryoverJson)
            }
            if (n.liveClassEnabled != prev.liveClassEnabled) putBoolean("liveClassEnabled", n.liveClassEnabled)
            if (n.repairDraftPrefs != prev.repairDraftPrefs) {
                putString("repairDraftPrefs", json.encodeToString(RepairQuickDraftPrefs.serializer(), n.repairDraftPrefs))
            }
            if (n.gpaScale != prev.gpaScale) putString("gpaScale", n.gpaScale.name)
            if (n.focusAmbientSound != prev.focusAmbientSound) putString("focusAmbientSound", n.focusAmbientSound.name)
            if (n.focusAmbientVolume != prev.focusAmbientVolume) putFloat("focusAmbientVolume", n.focusAmbientVolume)
            if (n.focusAmbientMuteOnBreak != prev.focusAmbientMuteOnBreak) {
                putBoolean("focusAmbientMuteOnBreak", n.focusAmbientMuteOnBreak)
            }
            if (n.focusWorkMinutes != prev.focusWorkMinutes) putInt("focusWorkMinutes", n.focusWorkMinutes)
            if (n.focusBreakMinutes != prev.focusBreakMinutes) putInt("focusBreakMinutes", n.focusBreakMinutes)
            if (n.focusLongBreakMinutes != prev.focusLongBreakMinutes) {
                putInt("focusLongBreakMinutes", n.focusLongBreakMinutes)
            }
            if (n.focusLongBreakInterval != prev.focusLongBreakInterval) {
                putInt("focusLongBreakInterval", n.focusLongBreakInterval)
            }
            if (n.focusAutoStartBreak != prev.focusAutoStartBreak) {
                putBoolean("focusAutoStartBreak", n.focusAutoStartBreak)
            }
            if (n.focusAutoStartNextWork != prev.focusAutoStartNextWork) {
                putBoolean("focusAutoStartNextWork", n.focusAutoStartNextWork)
            }
            if (n.todoGroupBy != prev.todoGroupBy) putString("todoGroupBy", n.todoGroupBy.name)
            if (n.todoSortBy != prev.todoSortBy) putString("todoSortBy", n.todoSortBy.name)
        }
        _flow.value = n
    }
}
