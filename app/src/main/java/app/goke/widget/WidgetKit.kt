package app.goke.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.core.os.BundleCompat
import app.goke.GokeApp
import app.goke.MainActivity
import app.goke.R
import app.goke.core.agenda.Agenda
import app.goke.core.agenda.BlockItem
import app.goke.core.agenda.CourseItem
import app.goke.core.agenda.EventItem
import app.goke.core.agenda.ExamSchedule
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.parcel.ParcelPlaceHighlight
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.time.SemesterCalendar
import app.goke.data.CourseColorMode
import app.goke.data.Settings
import app.goke.data.ThemeContrast
import app.goke.data.ThemePaletteStyle
import app.goke.data.ThemeSource
import app.goke.gokeApp
import app.goke.hotwater.HotWaterSchedule
import app.goke.notify.ReminderScheduler
import app.goke.ui.EmptyPoetry
import app.goke.ui.theme.DefaultBlueSeed
import app.goke.ui.theme.MintColors
import app.goke.ui.theme.mintColors
import app.goke.ui.theme.resolveColorScheme
import app.goke.ui.theme.resolveCustomCourseColors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

/** 小组件共用配色、周次文案、进度阶段与多尺寸自适应判断。 */
object WidgetKit {
    /** 一格超窄宽阈值（dp）：小于此值时按 1 列极限紧凑布局（收紧边距、隐藏次要操作）。 */
    const val ULTRA_COMPACT_WIDTH_DP = 105

    /** 两格窄宽阈值（dp）：小于此值时启用紧凑布局（折叠周次/左侧时间列/附加按钮）。 */
    const val COMPACT_WIDTH_DP = 180

    /** 单行矮高阈值（dp）：小于此值时折叠顶栏/多行看板，让单行卡片占满 1 行高度（兼容 4×5 高屏网格 1 行约 135dp）。 */
    const val COMPACT_HEIGHT_DP = 145
    const val PROGRESS_MAX = 1000
    internal const val SIG_PREFS_NAME = "goke_widget_state_sig"
    internal const val KEY_STATE_SIGNATURE = "widget_state_sig"
    internal const val COLD_START_HYDRATION_TIMEOUT_MS = 5_000L
    internal var coldStartHydrationTimeoutMs: Long = COLD_START_HYDRATION_TIMEOUT_MS
    internal var onColdStartHydrationFinishedForTest: (() -> Unit)? = null
    internal var asyncBroadcastDispatcher: CoroutineDispatcher = Dispatchers.IO

    /** 测试钩子：携带完成广播的 receiver，供测试归属「本次」广播（陈旧的后台广播可能晚到）。 */
    internal var onAsyncBroadcastFinishedForTest: ((BroadcastReceiver) -> Unit)? = null
    internal var onComputeStateSignatureForTest: (() -> Unit)? = null
    internal var onQueryActiveWidgetsForTest: (() -> Unit)? = null
    internal var onBuildCoursePaletteForTest: (() -> Unit)? = null
    internal var systemDynamicSeedProviderForTest: ((Context) -> Int)? = null

    private data class CoursePaletteKey(
        val dark: Boolean,
        val effectiveMode: CourseColorMode,
        val themeSource: ThemeSource,
        val seedColor: Int,
        val paletteStyle: ThemePaletteStyle,
        val contrastLevel: ThemeContrast,
        val amoledBlack: Boolean,
        val dynamicSeedColor: Int,
    )

    private class CoursePaletteCacheEntry(
        val key: CoursePaletteKey,
        val palette: MintColors,
    )

    @Volatile
    private var coursePaletteCache: CoursePaletteCacheEntry? = null

    internal fun invalidateCoursePaletteCache() {
        coursePaletteCache = null
    }

    private fun resolveSystemDynamicSeed(ctx: Context): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                ctx.getColor(android.R.color.system_accent1_500)
            }.getOrDefault(DefaultBlueSeed.toArgb())
        } else {
            DefaultBlueSeed.toArgb()
        }

    private class ActiveWidgetsCache(
        val appCtxRef: WeakReference<Context>,
        val targets: Set<WidgetTarget>,
    )

    @Volatile
    private var activeWidgetsCache: ActiveWidgetsCache? = null

    internal fun invalidateActiveWidgetsCache() {
        activeWidgetsCache = null
    }

    private fun cacheActiveWidgets(
        ctx: Context,
        active: Set<WidgetTarget>,
    ) {
        val appCtx = ctx.applicationContext ?: ctx
        activeWidgetsCache = ActiveWidgetsCache(WeakReference(appCtx), active)
    }

    internal fun hasActiveWidgets(ctx: Context): Boolean = activeTimeAwareWidgets(ctx).isNotEmpty()

    /** 等待仓库首启水合完成，受超时约束以避免超过 BroadcastReceiver 10s ANR 上限。 */
    internal suspend fun awaitRepoReady(app: GokeApp): Boolean {
        if (app.repo.ready.value) return true
        return withTimeoutOrNull(coldStartHydrationTimeoutMs) {
            app.repo.ready.first { it }
        } == true
    }

    /** 通用响应式批量更新循环：空 ID 时跳过状态准备，更新后按需触发列表视图刷新。 */
    @Suppress("DEPRECATION")
    internal fun <S> updateResponsiveWidgets(
        ctx: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        listViewId: Int? = null,
        prepare: () -> S,
        build: (widgetId: Int, size: SizeClass, state: S) -> RemoteViews,
    ) {
        if (appWidgetIds.isNotEmpty()) {
            val state = prepare()
            for (id in appWidgetIds) {
                manager.updateAppWidget(
                    id,
                    buildResponsive(ctx, manager, id) { size -> build(id, size, state) },
                )
            }
        }
        if (listViewId != null) {
            manager.notifyAppWidgetViewDataChanged(appWidgetIds, listViewId)
        }
    }

    /** 仓库就绪型小组件的 `onUpdate` 共享实现：等待仓库水合、批量响应式更新、按需刷新列表并同步闹钟。 */
    internal fun <S> onUpdateAfterRepoReady(
        receiver: BroadcastReceiver,
        ctx: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        listViewId: Int? = null,
        prepare: (appCtx: Context, snap: Snapshot, st: Settings, now: LocalDateTime) -> S,
        build: (appCtx: Context, widgetId: Int, snap: Snapshot, st: Settings, now: LocalDateTime, size: SizeClass, state: S) -> RemoteViews,
    ) {
        invalidateActiveWidgetsCache()
        val ids = appWidgetIds.copyOf()
        runAsyncAfterRepoReady(receiver, ctx) { appCtx, snap, st ->
            val now = LocalDateTime.now()
            updateResponsiveWidgets(
                ctx = appCtx,
                manager = manager,
                appWidgetIds = ids,
                listViewId = listViewId,
                prepare = { prepare(appCtx, snap, st, now) },
                build = { id, size, state -> build(appCtx, id, snap, st, now, size, state) },
            )
            syncTickAlarm(appCtx, snap, st)
        }
    }

    /** 仓库就绪型小组件的 `onAppWidgetOptionsChanged` 共享实现：同步拷贝尺寸参数、等待仓库水合、响应式更新并按需刷新列表。 */
    internal fun <S> onOptionsChangedAfterRepoReady(
        receiver: BroadcastReceiver,
        ctx: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
        listViewId: Int? = null,
        prepare: (appCtx: Context, snap: Snapshot, st: Settings, now: LocalDateTime) -> S,
        build: (appCtx: Context, snap: Snapshot, st: Settings, now: LocalDateTime, size: SizeClass, state: S) -> RemoteViews,
    ) {
        val optionsCopy = Bundle(newOptions)
        runAsyncAfterRepoReady(receiver, ctx) { appCtx, snap, st ->
            val now = LocalDateTime.now()
            val state = prepare(appCtx, snap, st, now)
            manager.updateAppWidget(
                appWidgetId,
                buildResponsive(appCtx, optionsCopy) { size ->
                    build(appCtx, snap, st, now, size, state)
                },
            )
            if (listViewId != null) {
                @Suppress("DEPRECATION")
                manager.notifyAppWidgetViewDataChanged(intArrayOf(appWidgetId), listViewId)
            }
        }
    }

    /** 直读型小组件的批量更新共享实现：不等待 `runAsyncAfterRepoReady`，更新后按需刷新列表并同步闹钟。 */
    internal fun <S> updateDirectWidgets(
        ctx: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        listViewId: Int? = null,
        rescheduleTick: Boolean = true,
        invalidateCache: Boolean = true,
        prepare: (now: LocalDateTime) -> S,
        build: (widgetId: Int, now: LocalDateTime, size: SizeClass, state: S) -> RemoteViews,
    ) {
        if (invalidateCache) invalidateActiveWidgetsCache()
        val now = LocalDateTime.now()
        updateResponsiveWidgets(
            ctx = ctx,
            manager = manager,
            appWidgetIds = appWidgetIds,
            listViewId = listViewId,
            prepare = { prepare(now) },
            build = { id, size, state -> build(id, now, size, state) },
        )
        if (rescheduleTick) syncTickAlarm(ctx)
    }

    /** 小组件全部移除时的共享 `onDisabled` 闹钟同步。 */
    internal fun onProviderDisabled(
        ctx: Context,
        providerClass: Class<*>,
    ) {
        invalidateActiveWidgetsCache()
        val remaining = activeTimeAwareWidgets(ctx, excludingProvider = providerClass)
        syncTickAlarm(ctx, activeWidgets = remaining)
        cacheActiveWidgets(ctx, remaining)
    }

    /** 仓库就绪型小组件的 `refreshAll` 共享实现。 */
    internal fun <S> refreshAllRepoWidgets(
        ctx: Context,
        providerClass: Class<*>,
        snap: Snapshot,
        st: Settings,
        rescheduleTick: Boolean = true,
        listViewId: Int? = null,
        prepare: (now: LocalDateTime) -> S,
        build: (widgetId: Int, now: LocalDateTime, size: SizeClass, state: S) -> RemoteViews,
    ) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, providerClass))
        if (ids.isEmpty()) return
        val now = LocalDateTime.now()
        updateResponsiveWidgets(
            ctx = ctx,
            manager = mgr,
            appWidgetIds = ids,
            listViewId = listViewId,
            prepare = { prepare(now) },
            build = { id, size, state -> build(id, now, size, state) },
        )
        if (rescheduleTick) syncTickAlarm(ctx, snap, st)
    }

    /** 直读型小组件的 `refreshAll` 共享实现。 */
    internal fun <S> refreshAllDirectWidgets(
        ctx: Context,
        providerClass: Class<*>,
        rescheduleTick: Boolean = true,
        listViewId: Int? = null,
        prepare: (now: LocalDateTime) -> S,
        build: (widgetId: Int, now: LocalDateTime, size: SizeClass, state: S) -> RemoteViews,
    ) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, providerClass))
        if (ids.isEmpty()) return
        updateDirectWidgets(
            ctx = ctx,
            manager = mgr,
            appWidgetIds = ids,
            listViewId = listViewId,
            rescheduleTick = rescheduleTick,
            invalidateCache = false,
            prepare = prepare,
            build = build,
        )
    }

    /**
     * 无条件通过 `goAsync()` 将小组件广播回调派发至后台调度器执行（温/冷启动均不阻塞主线程）：
     * 始终等待仓库就绪（受超时保护），并在 `finally` 中必调 `pending?.finish()` 防止 ANR。
     */
    internal fun runAsyncAfterRepoReady(
        receiver: BroadcastReceiver,
        context: Context,
        block: (appCtx: Context, snap: Snapshot, st: Settings) -> Unit,
    ) {
        val app = context.gokeApp
        val appCtx = context.applicationContext ?: context
        val pending = receiver.goAsync()
        try {
            app.scope.launch(asyncBroadcastDispatcher) {
                try {
                    if (awaitRepoReady(app)) {
                        block(appCtx, app.repo.snapshot.value, app.settings.value)
                    }
                } finally {
                    try {
                        pending?.finish()
                    } finally {
                        onAsyncBroadcastFinishedForTest?.invoke(receiver)
                    }
                }
            }
        } catch (t: Throwable) {
            try {
                pending?.finish()
            } finally {
                onAsyncBroadcastFinishedForTest?.invoke(receiver)
            }
            throw t
        }
    }

    enum class WidgetTarget {
        TODAY,
        SCHEDULE,
        WEEKLY,
        NEXT,
        TODO,
        PARCEL,
        EXAM,
        COUNTDOWN,
        FOCUS,
        HOT_WATER,
        HABIT_TODAY,
        HABIT_HEATMAP,
    }

    data class WidgetRefreshPlan(
        val targets: Set<WidgetTarget>,
        val rescheduleTick: Boolean,
        val persistSignature: Boolean = true,
        val intradayTick: Boolean = false,
    ) {
        val isEmpty: Boolean get() = targets.isEmpty() && !rescheduleTick
    }

    data class LayoutBucketKey(
        val compactWidth: Boolean,
        val ultraCompactWidth: Boolean,
        val compactHeight: Boolean,
        val isMultiRowCard: Boolean,
        val isTall: Boolean,
        val isTallSingleRow: Boolean,
        val isSquare: Boolean,
        val poetryTier: EmptyPoetry.WidthTier,
    )

    data class SizeClass(
        val compactWidth: Boolean = false,
        val ultraCompactWidth: Boolean = false,
        val compactHeight: Boolean = false,
        val widthDp: Int = 0,
        val heightDp: Int = 0,
    ) {
        /** 1 列或 1 行等迷你尺寸：各列表小组件按自身类型收敛为单行紧凑卡片。 */
        val isMini: Boolean get() = ultraCompactWidth || compactHeight

        /** 1×2 / 1×3 等竖向单列窄条。 */
        val isVerticalStrip: Boolean get() = ultraCompactWidth && !compactHeight

        /** 实测高度达到 2 行以上且宽度 ≥ 2 列（如 2×2 / 3×2 / 4×2 / 3×3），用于 Next 多行看板。 */
        val isMultiRowCard: Boolean get() = heightDp >= COMPACT_HEIGHT_DP && !ultraCompactWidth

        /** 3 行及以上高尺寸（1×3 / 2×3 / 3×3 / 4×3）。 */
        val isTall: Boolean get() = heightDp >= 220

        /** 偏高单行卡片（如 Android 17 / 4×5 高屏网格，1 行约 100–144dp）：放大字号、放宽行数与留白。 */
        val isTallSingleRow: Boolean get() = compactHeight && !ultraCompactWidth && heightDp >= 100

        /** 是否接近方形单元格（n×n 网格在竖屏通常略高、横屏略宽）。 */
        val isSquare: Boolean
            get() {
                if (widthDp <= 0 || heightDp <= 0) return false
                val minSide = minOf(widthDp, heightDp).coerceAtLeast(1)
                val ratio = maxOf(widthDp, heightDp).toFloat() / minSide.toFloat()
                return if (heightDp >= widthDp) ratio <= 1.45f else ratio <= 1.35f
            }

        /** 按当前小组件宽度映射到空状态诗句档位（1 列极简 → 4 列完整小诗）。 */
        fun poetryTier(): EmptyPoetry.WidthTier = EmptyPoetry.tierForWidthDp(widthDp, ultraCompact = ultraCompactWidth, compact = compactWidth)

        /** 离散布局分桶键：用于跨多组 launcher SizeF 去重，避免因像素/dp 细微差异重复构建相同 RemoteViews。 */
        val layoutBucketKey: LayoutBucketKey
            get() =
                LayoutBucketKey(
                    compactWidth = compactWidth,
                    ultraCompactWidth = ultraCompactWidth,
                    compactHeight = compactHeight,
                    isMultiRowCard = isMultiRowCard,
                    isTall = isTall,
                    isTallSingleRow = isTallSingleRow,
                    isSquare = isSquare,
                    poetryTier = poetryTier(),
                )
    }

    enum class TimePhase {
        UPCOMING,
        ONGOING,
        FINISHED,
    }

    data class MiniPaddingDp(
        val start: Int,
        val end: Int,
        val vertical: Int,
    )

    fun dp(
        ctx: Context,
        value: Int,
    ): Int = (value * ctx.resources.displayMetrics.density).roundToInt()

    fun miniPaddingDp(
        size: SizeClass,
        ultraCompactStartDp: Int = 8,
        compactStartDp: Int? = null,
        tallSingleRowStartDp: Int = 18,
        defaultStartDp: Int = 14,
        ultraCompactEndDp: Int = 8,
        compactEndDp: Int? = null,
        tallSingleRowEndDp: Int = 16,
        defaultEndDp: Int = 12,
        ultraCompactVerticalDp: Int = 8,
        compactVerticalDp: Int? = null,
        tallSingleRowVerticalDp: Int = 14,
        defaultVerticalDp: Int = 8,
    ): MiniPaddingDp {
        val start =
            when {
                size.ultraCompactWidth -> ultraCompactStartDp
                size.compactWidth && compactStartDp != null -> compactStartDp
                size.isTallSingleRow -> tallSingleRowStartDp
                else -> defaultStartDp
            }
        val end =
            when {
                size.ultraCompactWidth -> ultraCompactEndDp
                size.compactWidth && compactEndDp != null -> compactEndDp
                size.isTallSingleRow -> tallSingleRowEndDp
                else -> defaultEndDp
            }
        val vertical =
            when {
                size.ultraCompactWidth -> ultraCompactVerticalDp
                size.compactWidth && compactVerticalDp != null -> compactVerticalDp
                size.isTallSingleRow -> tallSingleRowVerticalDp
                else -> defaultVerticalDp
            }
        return MiniPaddingDp(start = start, end = end, vertical = vertical)
    }

    fun applyMiniPadding(
        ctx: Context,
        views: RemoteViews,
        size: SizeClass,
        viewId: Int = R.id.widget_root,
        ultraCompactStartDp: Int = 8,
        compactStartDp: Int? = null,
        tallSingleRowStartDp: Int = 18,
        defaultStartDp: Int = 14,
        ultraCompactEndDp: Int = 8,
        compactEndDp: Int? = null,
        tallSingleRowEndDp: Int = 16,
        defaultEndDp: Int = 12,
        ultraCompactVerticalDp: Int = 8,
        compactVerticalDp: Int? = null,
        tallSingleRowVerticalDp: Int = 14,
        defaultVerticalDp: Int = 8,
    ) {
        val pad =
            miniPaddingDp(
                size = size,
                ultraCompactStartDp = ultraCompactStartDp,
                compactStartDp = compactStartDp,
                tallSingleRowStartDp = tallSingleRowStartDp,
                defaultStartDp = defaultStartDp,
                ultraCompactEndDp = ultraCompactEndDp,
                compactEndDp = compactEndDp,
                tallSingleRowEndDp = tallSingleRowEndDp,
                defaultEndDp = defaultEndDp,
                ultraCompactVerticalDp = ultraCompactVerticalDp,
                compactVerticalDp = compactVerticalDp,
                tallSingleRowVerticalDp = tallSingleRowVerticalDp,
                defaultVerticalDp = defaultVerticalDp,
            )
        val padStart = dp(ctx, pad.start)
        val padEnd = dp(ctx, pad.end)
        val padV = dp(ctx, pad.vertical)
        views.setViewPadding(viewId, padStart, padV, padEnd, padV)
    }

    fun sizeClassFor(
        widthDp: Int,
        heightDp: Int,
    ): SizeClass =
        SizeClass(
            compactWidth = widthDp in 1 until COMPACT_WIDTH_DP,
            ultraCompactWidth = widthDp in 1 until ULTRA_COMPACT_WIDTH_DP,
            compactHeight = heightDp in 1 until COMPACT_HEIGHT_DP,
            widthDp = widthDp,
            heightDp = heightDp,
        )

    fun extractAppWidgetSizes(options: Bundle?): List<SizeF> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || options == null) return emptyList()
        val sizes = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
        return sizes?.filter { it.width > 0f && it.height > 0f }.orEmpty()
    }

    fun sizeClass(
        ctx: Context,
        options: Bundle?,
    ): SizeClass {
        if (options == null) return SizeClass()
        val sizes = extractAppWidgetSizes(options)
        if (sizes.size == 1) {
            return sizeClassFor(sizes[0].width.roundToInt(), sizes[0].height.roundToInt())
        }
        val isLandscape = ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
        val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        val widthDp =
            if (isLandscape) {
                if (maxW > 0) maxW else minW
            } else {
                if (minW > 0) minW else maxW
            }
        val heightDp =
            if (isLandscape) {
                if (minH > 0) minH else maxH
            } else {
                if (maxH > 0) maxH else minH
            }
        return sizeClassFor(widthDp, heightDp)
    }

    fun sizeClass(
        ctx: Context,
        manager: AppWidgetManager,
        widgetId: Int,
    ): SizeClass = sizeClass(ctx, manager.getAppWidgetOptions(widgetId))

    fun buildResponsive(
        ctx: Context,
        options: Bundle?,
        builder: (SizeClass) -> RemoteViews,
    ): RemoteViews {
        val sizes = extractAppWidgetSizes(options)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sizes.size >= 2) {
            val cache = HashMap<LayoutBucketKey, RemoteViews>(sizes.size)
            return RemoteViews(
                sizes.associateWith { sz ->
                    val size = sizeClassFor(sz.width.roundToInt(), sz.height.roundToInt())
                    cache.getOrPut(size.layoutBucketKey) { builder(size) }
                },
            )
        }
        return builder(sizeClass(ctx, options))
    }

    fun buildResponsive(
        ctx: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        builder: (SizeClass) -> RemoteViews,
    ): RemoteViews = buildResponsive(ctx, manager.getAppWidgetOptions(widgetId), builder)

    fun isCompactWidth(options: Bundle?): Boolean {
        val minWidth = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        return minWidth in 1 until COMPACT_WIDTH_DP
    }

    fun isCompactWidth(
        manager: AppWidgetManager,
        widgetId: Int,
    ): Boolean = isCompactWidth(manager.getAppWidgetOptions(widgetId))

    fun timePhase(
        start: LocalDateTime,
        end: LocalDateTime,
        now: LocalDateTime,
    ): TimePhase =
        when {
            !end.isAfter(start) -> TimePhase.FINISHED
            now.isBefore(start) -> TimePhase.UPCOMING
            !now.isBefore(end) -> TimePhase.FINISHED
            else -> TimePhase.ONGOING
        }

    fun timeProgress(
        start: LocalDateTime,
        end: LocalDateTime,
        now: LocalDateTime,
    ): Float =
        when (timePhase(start, end, now)) {
            TimePhase.UPCOMING -> {
                0f
            }

            TimePhase.FINISHED -> {
                1f
            }

            TimePhase.ONGOING -> {
                val total = Duration.between(start, end).toMillis().toFloat()
                val elapsed = Duration.between(start, now).toMillis().toFloat()
                if (total <= 0f) 1f else (elapsed / total).coerceIn(0f, 1f)
            }
        }

    /** 进行中进度条千分比（保留 4%–98% 可见区间，避免刚开课看不见或未下课就看似满格）。 */
    fun progressPermille(fraction: Float): Int = (fraction.coerceIn(0.04f, 0.98f) * PROGRESS_MAX).toInt()

    /** 查询当前仍有实例的时间敏感型桌面小组件（无排除项时复用进程内缓存，生命周期回调负责失效）。 */
    fun activeTimeAwareWidgets(
        ctx: Context,
        excludingProvider: Class<*>? = null,
    ): Set<WidgetTarget> {
        val appCtx = ctx.applicationContext ?: ctx
        if (excludingProvider == null) {
            val cached = activeWidgetsCache
            if (cached != null && cached.appCtxRef.get() === appCtx) {
                return cached.targets
            }
        }
        onQueryActiveWidgetsForTest?.invoke()
        val mgr = AppWidgetManager.getInstance(appCtx)

        fun hasIds(cls: Class<*>): Boolean = cls != excludingProvider && mgr.getAppWidgetIds(ComponentName(appCtx, cls)).isNotEmpty()
        val active =
            buildSet {
                if (hasIds(TodayWidgetProvider::class.java)) add(WidgetTarget.TODAY)
                if (hasIds(ScheduleWidgetProvider::class.java)) add(WidgetTarget.SCHEDULE)
                if (hasIds(WeeklyTimetableWidgetProvider::class.java)) add(WidgetTarget.WEEKLY)
                if (hasIds(NextWidgetProvider::class.java)) add(WidgetTarget.NEXT)
                if (hasIds(TodoWidgetProvider::class.java)) add(WidgetTarget.TODO)
                if (hasIds(ParcelWidgetProvider::class.java)) add(WidgetTarget.PARCEL)
                if (hasIds(ExamWidgetProvider::class.java)) add(WidgetTarget.EXAM)
                if (hasIds(CountdownWidgetProvider::class.java)) add(WidgetTarget.COUNTDOWN)
                if (hasIds(FocusWidgetProvider::class.java)) add(WidgetTarget.FOCUS)
                if (hasIds(HotWaterWidgetProvider::class.java)) add(WidgetTarget.HOT_WATER)
                if (hasIds(TodayHabitsWidgetProvider::class.java)) add(WidgetTarget.HABIT_TODAY)
                if (hasIds(HabitHeatmapWidgetProvider::class.java)) add(WidgetTarget.HABIT_HEATMAP)
            }
        if (excludingProvider == null) {
            cacheActiveWidgets(appCtx, active)
        }
        return active
    }

    /** 取消统一的桌面小组件 RTC 闹钟。 */
    fun cancelTickAlarm(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi =
            PendingIntent.getBroadcast(
                ctx,
                WidgetTickReceiver.REQUEST_CODE,
                Intent(ctx, WidgetTickReceiver::class.java).setAction(WidgetTickReceiver.ACTION_TICK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    /** 读取当前内存缓存的教务成绩列表，供考试小组件签名、差异规划与闹钟协调复用。 */
    private fun readCachedGrades(ctx: Context): List<JxfwGrade> =
        (ctx.applicationContext as? GokeApp)
            ?.jxfw
            ?.gradesState
            ?.value
            ?.grades
            .orEmpty()

    /** 统一协调器：按当前活跃的时间敏感小组件合并且只注册 1 个非唤醒 RTC 边界闹钟；无活跃实例时取消闹钟。 */
    fun syncTickAlarm(
        ctx: Context,
        snap: Snapshot?,
        st: Settings,
        now: LocalDateTime = LocalDateTime.now(),
        excludingProvider: Class<*>? = null,
        grades: List<JxfwGrade> = readCachedGrades(ctx),
        activeWidgets: Set<WidgetTarget>? = null,
    ): LocalDateTime? {
        val active = activeWidgets ?: activeTimeAwareWidgets(ctx, excludingProvider)
        if (active.isEmpty()) {
            cancelTickAlarm(ctx)
            return null
        }
        val hotWaterTargets = if (WidgetTarget.HOT_WATER in active) setOf(WidgetTarget.HOT_WATER) else emptySet()
        if (snap == null && hotWaterTargets.isEmpty()) {
            return null
        }
        val courseTargets =
            active.intersect(
                setOf(WidgetTarget.TODAY, WidgetTarget.NEXT, WidgetTarget.SCHEDULE, WidgetTarget.WEEKLY),
            )
        val agendaTimedTargets = active.intersect(setOf(WidgetTarget.TODAY, WidgetTarget.NEXT))
        val examTargets = if (WidgetTarget.EXAM in active) setOf(WidgetTarget.EXAM) else emptySet()
        val boundaryTargets = HashMap<LocalDateTime, MutableSet<WidgetTarget>>()

        fun recordBoundary(
            time: LocalDateTime,
            targets: Set<WidgetTarget>,
        ) {
            if (targets.isEmpty() || !time.isAfter(now)) return
            boundaryTargets.getOrPut(time) { mutableSetOf() }.addAll(targets)
        }

        if (snap != null && courseTargets.isNotEmpty()) {
            for (item in Agenda.forDay(snap, now.toLocalDate(), st.defaultBlockMinutes)) {
                when (item) {
                    is CourseItem -> {
                        recordBoundary(item.occ.start, courseTargets)
                        recordBoundary(item.occ.end, courseTargets)
                    }

                    is EventItem -> {
                        if (!item.allDay) {
                            recordBoundary(item.start, agendaTimedTargets)
                            recordBoundary(item.end, agendaTimedTargets)
                        }
                    }

                    is BlockItem -> {
                        if (!item.task.done) {
                            recordBoundary(item.start, agendaTimedTargets)
                            recordBoundary(item.end, agendaTimedTargets)
                        }
                    }

                    else -> {}
                }
            }
        }
        if (snap != null && examTargets.isNotEmpty()) {
            val exams =
                ExamSchedule
                    .build(
                        snap = snap,
                        now = now,
                        grades = grades,
                        manualDeferredKeys = st.deferredExamKeys,
                        dismissedAutoDeferredKeys = st.dismissedAutoDeferredExamKeys,
                    ).upcoming
            for (exam in exams) {
                recordBoundary(exam.start, examTargets)
                recordBoundary(exam.end, examTargets)
            }
        }
        if (hotWaterTargets.isNotEmpty()) {
            for (boundary in HotWaterSchedule.transitionTimesForDate(now.toLocalDate())) {
                recordBoundary(boundary, hotWaterTargets)
            }
        }

        val midnightRollover =
            now
                .toLocalDate()
                .plusDays(1)
                .atStartOfDay()
                .plusMinutes(1)
        val earliestBoundary = boundaryTargets.keys.minOrNull()
        val isRollover: Boolean
        val next: LocalDateTime
        val tickTargets: Set<WidgetTarget>
        if (earliestBoundary != null && earliestBoundary.isBefore(midnightRollover)) {
            next = earliestBoundary
            isRollover = earliestBoundary.toLocalDate().isAfter(now.toLocalDate())
            tickTargets = if (isRollover) active else boundaryTargets.getValue(earliestBoundary)
        } else {
            next = midnightRollover
            isRollover = true
            tickTargets = active
        }
        val tickIntent =
            Intent(ctx, WidgetTickReceiver::class.java)
                .setAction(WidgetTickReceiver.ACTION_TICK)
                .putExtra(
                    WidgetTickReceiver.EXTRA_TARGETS,
                    tickTargets.map { it.name }.sorted().toTypedArray(),
                ).putExtra(WidgetTickReceiver.EXTRA_IS_ROLLOVER, isRollover)
                .putExtra(WidgetTickReceiver.EXTRA_SCHEDULED_EPOCH_DAY, next.toLocalDate().toEpochDay())
        val pi =
            PendingIntent.getBroadcast(
                ctx,
                WidgetTickReceiver.REQUEST_CODE,
                tickIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.set(AlarmManager.RTC, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pi)
        return next
    }

    /** 便捷重载：从 GokeApp 读取当前快照与设置后同步共享闹钟。 */
    fun syncTickAlarm(
        ctx: Context,
        now: LocalDateTime = LocalDateTime.now(),
        excludingProvider: Class<*>? = null,
        activeWidgets: Set<WidgetTarget>? = null,
    ): LocalDateTime? {
        val app = ctx.applicationContext as? GokeApp
        val snap = if (app != null && app.repo.ready.value) app.repo.snapshot.value else null
        val st = app?.settings?.value ?: Settings()
        return syncTickAlarm(ctx, snap, st, now, excludingProvider, activeWidgets = activeWidgets)
    }

    /** 清除持久化的小组件状态签名（开机、升级、改时间/时区时由 [app.goke.notify.BootReceiver] 调用）。 */
    fun clearPersistedSignature(ctx: Context) {
        ctx.getSharedPreferences(SIG_PREFS_NAME, Context.MODE_PRIVATE).edit {
            remove(KEY_STATE_SIGNATURE)
        }
    }

    internal fun computeStateSignature(
        ctx: Context,
        snap: Snapshot,
        st: Settings,
        now: LocalDateTime = LocalDateTime.now(),
        bootCount: Int = ReminderScheduler.readBootCount(ctx),
        zoneId: String = ZoneId.systemDefault().id,
        grades: List<JxfwGrade> = readCachedGrades(ctx),
    ): String {
        onComputeStateSignatureForTest?.invoke()
        val md = MessageDigest.getInstance("SHA-256")

        fun feed(value: String?) {
            md.update((value ?: "\u0000").toByteArray(Charsets.UTF_8))
            md.update(0x1F)
        }

        feed("v2")
        feed(bootCount.toString())
        feed(zoneId)
        feed(now.toLocalDate().toString())
        feed(st.defaultBlockMinutes.toString())
        feed(if (st.showTeacher) "1" else "0")
        feed(if (st.showWeekend) "1" else "0")
        feed(if (st.weekStartsMonday) "1" else "0")
        feed(if (st.themeScopeWidgets) "1" else "0")
        feed(st.courseColorMode.name)
        feed(st.timetableCardStyle.toString())
        if (st.themeScopeWidgets) {
            feed(st.themeSource.name)
            feed(st.seedColor.toString())
        }
        feed(st.deferredExamKeys.size.toString())
        for (key in st.deferredExamKeys.sorted()) feed(key)
        feed(st.dismissedAutoDeferredExamKeys.size.toString())
        for (key in st.dismissedAutoDeferredExamKeys.sorted()) feed(key)
        feed(grades.size.toString())
        for (item in grades) feed(item.toString())
        feed(snap.semesters.size.toString())
        for (item in snap.semesters) feed(item.toString())
        feed(snap.courses.size.toString())
        for (item in snap.courses) feed(item.toString())
        feed(snap.exceptions.size.toString())
        for (item in snap.exceptions) feed(item.toString())
        feed(snap.events.size.toString())
        for (item in snap.events) feed(item.toString())
        feed(snap.lists.size.toString())
        for (item in snap.lists) feed(item.toString())
        feed(snap.tasks.size.toString())
        for (item in snap.tasks) feed(item.toString())
        feed(snap.focusSessions.size.toString())
        for (item in snap.focusSessions) feed(item.toString())
        feed(snap.habits.size.toString())
        for (item in snap.habits) feed(item.toString())
        feed(snap.habitCheckIns.size.toString())
        for (item in snap.habitCheckIns) feed(item.toString())
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * 带持久化冷启动签名检查的刷新计划：
     * 冷启动（[prevSnap] 或 [prevSettings] 为 null）时，若与上次已落盘的小组件状态签名一致，
     * 返回空计划以跳过全量小组件重建与闹钟重排。
     */
    fun planRefresh(
        ctx: Context,
        prevSnap: Snapshot?,
        currSnap: Snapshot,
        prevSettings: Settings?,
        currSettings: Settings,
        now: LocalDateTime = LocalDateTime.now(),
        bootCount: Int = ReminderScheduler.readBootCount(ctx),
        prevGrades: List<JxfwGrade>? = null,
        currGrades: List<JxfwGrade> = readCachedGrades(ctx),
    ): WidgetRefreshPlan {
        if (!hasActiveWidgets(ctx)) {
            return WidgetRefreshPlan(targets = emptySet(), rescheduleTick = false)
        }
        if (prevSnap == null || prevSettings == null) {
            val sig = computeStateSignature(ctx, currSnap, currSettings, now, bootCount, grades = currGrades)
            val persisted = ctx.getSharedPreferences(SIG_PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_STATE_SIGNATURE, null)
            if (persisted == sig) {
                return WidgetRefreshPlan(targets = emptySet(), rescheduleTick = false)
            }
            return WidgetRefreshPlan(
                targets = WidgetTarget.entries.toSet(),
                rescheduleTick = true,
            )
        }
        return planRefresh(
            prevSnap = prevSnap,
            currSnap = currSnap,
            prevSettings = prevSettings,
            currSettings = currSettings,
            prevGrades = prevGrades ?: currGrades,
            currGrades = currGrades,
        )
    }

    /** 对比前后快照切片与小组件相关设置，计算仅需刷新的小组件集合及是否需要重算共享边界闹钟。 */
    fun planRefresh(
        prevSnap: Snapshot?,
        currSnap: Snapshot,
        prevSettings: Settings?,
        currSettings: Settings,
        prevGrades: List<JxfwGrade> = emptyList(),
        currGrades: List<JxfwGrade> = prevGrades,
    ): WidgetRefreshPlan {
        if (prevSnap == null || prevSettings == null) {
            return WidgetRefreshPlan(
                targets = WidgetTarget.entries.toSet(),
                rescheduleTick = true,
            )
        }

        val semestersChanged = prevSnap.semesters !== currSnap.semesters && prevSnap.semesters != currSnap.semesters
        val coursesChanged = prevSnap.courses !== currSnap.courses && prevSnap.courses != currSnap.courses
        val exceptionsChanged = prevSnap.exceptions !== currSnap.exceptions && prevSnap.exceptions != currSnap.exceptions
        val eventsChanged = prevSnap.events !== currSnap.events && prevSnap.events != currSnap.events
        val listsChanged = prevSnap.lists !== currSnap.lists && prevSnap.lists != currSnap.lists
        val tasksRefChanged = prevSnap.tasks !== currSnap.tasks && prevSnap.tasks != currSnap.tasks
        val focusSessionsChanged =
            prevSnap.focusSessions !== currSnap.focusSessions && prevSnap.focusSessions != currSnap.focusSessions
        val habitsChanged =
            (prevSnap.habits !== currSnap.habits && prevSnap.habits != currSnap.habits) ||
                (prevSnap.habitCheckIns !== currSnap.habitCheckIns && prevSnap.habitCheckIns != currSnap.habitCheckIns)
        val parcelTasksChanged =
            tasksRefChanged && prevSnap.tasks.filter(::isParcel) != currSnap.tasks.filter(::isParcel)
        val nonParcelTasksChanged =
            tasksRefChanged && prevSnap.tasks.filterNot(::isParcel) != currSnap.tasks.filterNot(::isParcel)

        val defaultBlockChanged = prevSettings.defaultBlockMinutes != currSettings.defaultBlockMinutes
        val showTeacherChanged = prevSettings.showTeacher != currSettings.showTeacher
        val themeScopeChanged = prevSettings.themeScopeWidgets != currSettings.themeScopeWidgets
        val widgetThemePaletteChanged =
            currSettings.themeScopeWidgets &&
                (
                    prevSettings.themeSource != currSettings.themeSource ||
                        prevSettings.seedColor != currSettings.seedColor ||
                        prevSettings.paletteStyle != currSettings.paletteStyle
                )
        val courseColorChanged = prevSettings.courseColorMode != currSettings.courseColorMode
        val weeklyStyleChanged =
            prevSettings.timetableCardStyle != currSettings.timetableCardStyle ||
                prevSettings.showWeekend != currSettings.showWeekend ||
                prevSettings.weekStartsMonday != currSettings.weekStartsMonday ||
                widgetThemePaletteChanged
        val deferredExamsChanged =
            prevSettings.deferredExamKeys != currSettings.deferredExamKeys ||
                prevSettings.dismissedAutoDeferredExamKeys != currSettings.dismissedAutoDeferredExamKeys
        val gradesChanged = prevGrades !== currGrades && prevGrades != currGrades

        val courseSliceChanged = semestersChanged || coursesChanged || exceptionsChanged
        val courseAppearanceChanged = showTeacherChanged || themeScopeChanged || courseColorChanged

        val targets = mutableSetOf<WidgetTarget>()
        if (courseSliceChanged || eventsChanged || nonParcelTasksChanged || parcelTasksChanged || listsChanged || defaultBlockChanged || courseAppearanceChanged) {
            targets += WidgetTarget.TODAY
            targets += WidgetTarget.NEXT
        }
        if (courseSliceChanged || courseAppearanceChanged) {
            targets += WidgetTarget.SCHEDULE
        }
        if (courseSliceChanged || courseAppearanceChanged || weeklyStyleChanged) {
            targets += WidgetTarget.WEEKLY
        }
        if (nonParcelTasksChanged || parcelTasksChanged || listsChanged) {
            targets += WidgetTarget.TODO
        }
        if (parcelTasksChanged) {
            targets += WidgetTarget.PARCEL
        }
        if (courseSliceChanged || eventsChanged || nonParcelTasksChanged || deferredExamsChanged || themeScopeChanged || gradesChanged) {
            targets += WidgetTarget.EXAM
        }
        if (eventsChanged || themeScopeChanged || widgetThemePaletteChanged) {
            targets += WidgetTarget.COUNTDOWN
        }
        if (focusSessionsChanged || themeScopeChanged || widgetThemePaletteChanged) {
            targets += WidgetTarget.FOCUS
        }
        if (habitsChanged || themeScopeChanged || widgetThemePaletteChanged) {
            targets += WidgetTarget.HABIT_TODAY
            targets += WidgetTarget.HABIT_HEATMAP
        }

        val rescheduleTick =
            courseSliceChanged ||
                eventsChanged ||
                nonParcelTasksChanged ||
                parcelTasksChanged ||
                defaultBlockChanged ||
                deferredExamsChanged ||
                gradesChanged

        return WidgetRefreshPlan(targets = targets, rescheduleTick = rescheduleTick)
    }

    /** 按 [WidgetRefreshPlan] 定向刷新受影响的小组件，并在需要时仅协调一次共享闹钟。 */
    fun applyRefreshPlan(
        ctx: Context,
        plan: WidgetRefreshPlan,
        snap: Snapshot,
        st: Settings,
        now: LocalDateTime = LocalDateTime.now(),
        grades: List<JxfwGrade> = readCachedGrades(ctx),
    ) {
        val active = activeTimeAwareWidgets(ctx)
        if (active.isEmpty()) return
        val effectiveTargets = plan.targets.intersect(active)
        if (WidgetTarget.TODO in effectiveTargets) {
            TodoWidgetProvider.refreshAll(ctx, rescheduleTick = false)
        }
        if (WidgetTarget.PARCEL in effectiveTargets) {
            ParcelWidgetProvider.refreshAll(ctx, rescheduleTick = false)
        }
        if (WidgetTarget.TODAY in effectiveTargets) {
            TodayWidgetProvider.refreshAll(ctx, snap, st, rescheduleTick = false)
        }
        if (WidgetTarget.SCHEDULE in effectiveTargets) {
            ScheduleWidgetProvider.refreshAll(ctx, snap, st, rescheduleTick = false)
        }
        if (WidgetTarget.WEEKLY in effectiveTargets) {
            WeeklyTimetableWidgetProvider.refreshAll(
                ctx,
                snap,
                st,
                rescheduleTick = false,
                intradayTick = plan.intradayTick,
            )
        }
        if (WidgetTarget.NEXT in effectiveTargets) {
            NextWidgetProvider.refreshAll(ctx, snap, st, rescheduleTick = false)
        }
        if (WidgetTarget.EXAM in effectiveTargets) {
            ExamWidgetProvider.refreshAll(ctx, snap, st, rescheduleTick = false)
        }
        if (WidgetTarget.COUNTDOWN in effectiveTargets) {
            CountdownWidgetProvider.refreshAll(ctx, snap, st, rescheduleTick = false)
        }
        if (WidgetTarget.FOCUS in effectiveTargets) {
            FocusWidgetProvider.refreshAll(ctx, snap, st, rescheduleTick = false)
        }
        if (WidgetTarget.HOT_WATER in effectiveTargets) {
            HotWaterWidgetProvider.refreshAll(ctx, rescheduleTick = false, now = now)
        }
        if (WidgetTarget.HABIT_TODAY in effectiveTargets) {
            TodayHabitsWidgetProvider.refreshAll(ctx, snap, st, rescheduleTick = false)
        }
        if (WidgetTarget.HABIT_HEATMAP in effectiveTargets) {
            HabitHeatmapWidgetProvider.refreshAll(ctx, snap, st, rescheduleTick = false)
        }
        if (plan.rescheduleTick) {
            syncTickAlarm(ctx, snap, st, now, grades = grades, activeWidgets = active)
        }
        if (plan.persistSignature) {
            val sig = computeStateSignature(ctx, snap, st, now, grades = grades)
            ctx.getSharedPreferences(SIG_PREFS_NAME, Context.MODE_PRIVATE).edit {
                putString(KEY_STATE_SIGNATURE, sig)
            }
        }
    }

    /** 对比前后快照差异，仅刷新受影响的活跃小组件，并在需要时重算共享边界闹钟。 */
    fun refreshAffectedWidgets(
        ctx: Context,
        prevSnap: Snapshot?,
        currSnap: Snapshot,
        st: Settings,
        now: LocalDateTime = LocalDateTime.now(),
        grades: List<JxfwGrade>? = null,
    ): WidgetRefreshPlan {
        if (!hasActiveWidgets(ctx)) {
            return WidgetRefreshPlan(targets = emptySet(), rescheduleTick = false)
        }
        val resolvedGrades = grades ?: readCachedGrades(ctx)
        val plan =
            planRefresh(
                ctx = ctx,
                prevSnap = prevSnap,
                currSnap = currSnap,
                prevSettings = st,
                currSettings = st,
                now = now,
                prevGrades = resolvedGrades,
                currGrades = resolvedGrades,
            )
        if (!plan.isEmpty) {
            applyRefreshPlan(ctx, plan, currSnap, st, now = now, grades = resolvedGrades)
        }
        return plan
    }

    /** 刷新全部活跃的时间敏感型小组件并统一协调一次共享边界闹钟。 */
    fun refreshActiveTimeAwareWidgets(
        ctx: Context,
        snap: Snapshot,
        st: Settings,
        now: LocalDateTime = LocalDateTime.now(),
    ) {
        applyRefreshPlan(
            ctx = ctx,
            plan = WidgetRefreshPlan(targets = WidgetTarget.entries.toSet(), rescheduleTick = true),
            snap = snap,
            st = st,
            now = now,
        )
    }

    /** 当前桌面/系统是否处于深色模式（与小组件 XML values-night 解析保持一致）。 */
    fun isSystemDark(ctx: Context): Boolean = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** 解析小组件常规强调色与紧急（当天/进行中）强调色，遵循系统深浅色与 `themeScopeWidgets`。 */
    fun widgetAccentColors(
        ctx: Context,
        settings: Settings = (ctx.applicationContext as? GokeApp)?.settings?.value ?: Settings(),
    ): Pair<Int, Int> {
        if (!settings.themeScopeWidgets) {
            return ctx.getColor(R.color.widget_accent) to ctx.getColor(R.color.widget_overdue)
        }
        val scheme = resolveColorScheme(ctx, settings, isSystemDark(ctx), preferSystemDynamic = true)
        return scheme.primary.toArgb() to scheme.error.toArgb()
    }

    /**
     * 解析并缓存当前小组件主题对应的课程色板 [MintColors]：
     * - 缓存键包含深浅色、有效配色模式、主题源与全部调色板参数，以及 Android 12+ 系统动态种子色；
     * - 同一主题键下复用同一份 [MintColors]，避免逐项渲染时重复执行 `dynamicColorScheme` 与列表分配；
     * - 若调用方已提前解析过 [ColorScheme]（如周课表渲染器），可通过 [preResolvedScheme] 复用。
     */
    internal fun resolveCoursePalette(
        ctx: Context,
        settings: Settings = (ctx.applicationContext as? GokeApp)?.settings?.value ?: Settings(),
        preResolvedScheme: ColorScheme? = null,
    ): MintColors {
        val dark = isSystemDark(ctx)
        val effectiveMode = if (settings.themeScopeWidgets) settings.courseColorMode else CourseColorMode.PLANT_CLASSIC
        val dynamicSeedColor =
            if (settings.themeSource == ThemeSource.DYNAMIC) {
                (systemDynamicSeedProviderForTest ?: ::resolveSystemDynamicSeed)(ctx)
            } else {
                0
            }
        val key =
            CoursePaletteKey(
                dark = dark,
                effectiveMode = effectiveMode,
                themeSource = settings.themeSource,
                seedColor = settings.seedColor,
                paletteStyle = settings.paletteStyle,
                contrastLevel = settings.contrastLevel,
                amoledBlack = settings.amoledBlack,
                dynamicSeedColor = dynamicSeedColor,
            )
        val cached = coursePaletteCache
        if (cached != null && cached.key == key) {
            return cached.palette
        }
        onBuildCoursePaletteForTest?.invoke()
        val scheme =
            if (effectiveMode == CourseColorMode.PLANT_CLASSIC) {
                null
            } else {
                preResolvedScheme ?: resolveColorScheme(ctx, settings, dark, preferSystemDynamic = true)
            }
        val palette = mintColors(dark, scheme, effectiveMode)
        coursePaletteCache = CoursePaletteCacheEntry(key, palette)
        return palette
    }

    /** 从已解析的课程色板或自定义色直接取 (bg, fg) ARGB 对；自定义色仅计算一次。 */
    internal fun resolveCourseArgb(
        palette: MintColors,
        colorIndex: Int,
        customColor: Int? = null,
    ): Pair<Int, Int> =
        if (customColor != null) {
            val (bg, fg) = resolveCustomCourseColors(customColor, palette.dark)
            bg.toArgb() to fg.toArgb()
        } else {
            palette.bg(colorIndex).toArgb() to palette.fg(colorIndex).toArgb()
        }

    /**
     * 解析课程/日程色块 (bg, fg)（ARGB Int）：
     * - 跟随 App 外观设置的 `courseColorMode`（植物原色 / 莫奈调和 / 莫奈同色系）与当前主题源；
     * - 当用户关闭「桌面小组件跟随主题」（`themeScopeWidgets == false`）时，回退 8 组植物原色。
     */
    fun courseColors(
        ctx: Context,
        colorIndex: Int,
        settings: Settings = (ctx.applicationContext as? GokeApp)?.settings?.value ?: Settings(),
        customColor: Int? = null,
    ): Pair<Int, Int> {
        val dark = isSystemDark(ctx)
        if (customColor != null) {
            val (bg, fg) = resolveCustomCourseColors(customColor, dark)
            return bg.toArgb() to fg.toArgb()
        }
        val palette = resolveCoursePalette(ctx, settings)
        return palette.bg(colorIndex).toArgb() to palette.fg(colorIndex).toArgb()
    }

    fun courseFg(
        ctx: Context,
        colorIndex: Int,
        customColor: Int? = null,
    ): Int = courseColors(ctx, colorIndex, customColor = customColor).second

    /** 彩底上的副文：与 web `.item-meta`（opacity .8）/ App `fg.copy(alpha = .8f)` 同一档。 */
    fun softFg(color: Int): Int = ColorUtils.setAlphaComponent(color, 204)

    fun priorityColor(
        ctx: Context,
        priority: Int,
        overdue: Boolean = false,
    ): Int =
        when {
            overdue || priority >= 3 -> ctx.getColor(R.color.widget_overdue)
            priority == 2 -> ctx.getColor(R.color.widget_priority_mid)
            priority == 1 -> ctx.getColor(R.color.widget_priority_low)
            else -> ctx.getColor(R.color.widget_accent)
        }

    fun weekBadge(
        ctx: Context,
        semester: Semester?,
        today: LocalDate,
    ): String? {
        val sem = semester ?: return null
        val cal = SemesterCalendar(sem)
        val w = cal.weekOf(today)
        return if (w in 1..sem.totalWeeks) ctx.getString(R.string.week_n, w) else null
    }

    fun courseLocation(
        ctx: Context,
        occ: CourseOccurrence,
    ): String? =
        if (occ.course.isExam) {
            JxfwSync.formatExamLocation(
                occ.room,
                occ.course.note,
                ctx.getString(R.string.widget_exam_seat_suffix),
            )
        } else {
            occ.room.trim().takeIf { it.isNotEmpty() }
        }

    fun eventLocation(
        ctx: Context,
        event: Event,
    ): String? =
        if (event.kind == EventKind.EXAM) {
            JxfwSync.formatExamLocation(
                event.location,
                event.note,
                ctx.getString(R.string.widget_exam_seat_suffix),
            )
        } else {
            event.location.trim().takeIf { it.isNotEmpty() }
        }

    fun taskLocation(
        ctx: Context,
        task: Task,
    ): String? {
        val loc = task.extra["location"]?.trim().orEmpty()
        return if (task.extra["kind"] == EventKind.EXAM.name) {
            JxfwSync.formatExamLocation(
                loc,
                task.note,
                ctx.getString(R.string.widget_exam_seat_suffix),
            )
        } else {
            loc.takeIf { it.isNotEmpty() }
        }
    }

    fun isParcel(task: Task): Boolean = task.source == Source.PARCEL || parcelCode(task) != null

    fun parcelCode(task: Task): String? = (task.extra["code"] ?: task.extra["pickupCode"])?.trim()?.takeIf { it.isNotEmpty() }

    /** 当取件码已单独渲染为胶囊徽章时，去掉标题里重复的「取件 xxx · 」前缀，只留驿站 / 快递名。 */
    fun cleanTitleWithCode(
        ctx: Context,
        task: Task,
    ): String {
        val code = parcelCode(task) ?: return task.title
        val place = (task.extra["place"] ?: task.extra["pickupPlace"])?.trim().orEmpty()
        val company = task.extra["company"]?.trim().orEmpty()
        val combined =
            listOfNotNull(
                place.takeIf { it.isNotEmpty() },
                company.takeIf { it.isNotEmpty() && !place.contains(it) },
            ).joinToString(" · ")
        if (combined.isNotEmpty()) return combined
        val stripped =
            task.title
                .replace(code, "")
                .replace("取件", "")
                .trim(' ', '·', '-', '—', ':', '：')
        return stripped.ifEmpty { ctx.getString(R.string.widget_parcel_station) }
    }

    /** 桌面小组件用：仅展示快递地址中的重点取件位置（如「左侧3号丰巢」「11号丰巢柜前代收点」）。 */
    fun shortParcelPlace(place: String): String = ParcelPlaceHighlight.extractKeyLocation(place)

    fun mainActivityIntent(
        ctx: Context,
        requestCode: Int,
        uri: Uri,
    ): PendingIntent =
        PendingIntent.getActivity(
            ctx,
            requestCode,
            Intent(Intent.ACTION_VIEW, uri, ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    fun overlayIntent(
        ctx: Context,
        requestCode: Int,
        intent: Intent,
    ): PendingIntent =
        PendingIntent.getActivity(
            ctx,
            requestCode,
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    internal fun bindMoreButton(
        ctx: Context,
        views: RemoteViews,
        viewId: Int,
        moreCount: Int,
        size: SizeClass,
        requestCode: Int,
        kind: WidgetListKind,
        widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
    ) {
        if (size.ultraCompactWidth || moreCount <= 0) {
            views.setViewVisibility(viewId, View.GONE)
            return
        }
        views.setViewVisibility(viewId, View.VISIBLE)
        views.setTextViewText(viewId, "+$moreCount")
        views.setContentDescription(viewId, ctx.getString(R.string.widget_more_preview_desc, moreCount))
        val padH =
            dp(
                ctx,
                when {
                    size.compactWidth -> 5
                    size.isTallSingleRow -> 10
                    else -> 9
                },
            )
        val minW =
            dp(
                ctx,
                when {
                    size.compactWidth -> 24
                    size.isTallSingleRow -> 32
                    else -> 28
                },
            )
        val textSp =
            when {
                size.compactWidth -> 10.5f
                size.isTallSingleRow -> 12f
                else -> 11.5f
            }
        views.setViewPadding(viewId, padH, 0, padH, 0)
        views.setInt(viewId, "setMinWidth", minW)
        views.setTextViewTextSize(viewId, TypedValue.COMPLEX_UNIT_SP, textSp)
        views.setOnClickPendingIntent(
            viewId,
            overlayIntent(ctx, requestCode, WidgetOverlayActivity.listIntent(ctx, kind, widgetId)),
        )
    }

    fun refreshAllWidgets(app: GokeApp) {
        refreshActiveTimeAwareWidgets(app, app.repo.snapshot.value, app.settings.value)
    }
}
