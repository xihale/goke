package app.goke.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import app.goke.R
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.time.SemesterCalendar
import app.goke.data.Settings
import app.goke.data.TimetableCardStyle
import app.goke.data.WallpaperScaleMode
import app.goke.share.TimetableImage
import app.goke.share.TimetableLaneLayout
import app.goke.ui.formatRooms
import app.goke.ui.theme.MintColors
import app.goke.ui.theme.resolveColorScheme
import app.goke.ui.weekdayShort
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 将某一周的课程表渲染为适用于 Android 桌面小组件的轻量 Canvas Bitmap：
 * - 支持 2×2 紧凑色块缩略图（无文字）、中尺寸 5/7 日网格与高尺寸 7 日带节次栏网格；
 * - 同步应用内自定义课表壁纸（按目标像素直接降采样）、纱幕压暗、卡片不透明度与网格线；
 * - 严格限制单张 Bitmap 像素面积并采用 RGB_565，确保多尺寸 RemoteViews 远低于 1 MiB Binder 上限。
 */
internal object WeeklyTimetableRenderer {
    internal const val WALLPAPER_FILENAME = "timetable_wallpaper.jpg"
    internal const val DEFAULT_WIDTH_DP = 320
    internal const val DEFAULT_HEIGHT_DP = 240
    internal const val MAX_BITMAP_DIM_PX = 1600
    internal const val MAX_BITMAP_PIXELS = 2_000_000
    internal const val HEADER_RESERVE_DP = 38f
    private const val PROGRESS_QUANTIZATION_STEPS = 20
    private const val VISUAL_HASH_BYTES = 8

    enum class LayoutMode {
        COMPACT_MINIMAP,
        MEDIUM_GRID,
        TALL_GRID,
    }

    internal data class RenderPalette(
        val paperBg: Int,
        val primaryInk: Int,
        val secondaryInk: Int,
        val accentBg: Int,
        val onAccent: Int,
        val todayColTint: Int,
        val dividerColor: Int,
        val gridLineColor: Int,
        val headerAccent: Int,
        val dark: Boolean,
    )

    internal data class BlockPlacement(
        val occurrence: CourseOccurrence,
        val colIndex: Int,
        val startRow: Int,
        val endRow: Int,
        val lane: Int,
        val laneCount: Int,
        val rect: RectF,
    )

    internal data class RenderPlan(
        val mode: LayoutMode,
        val cardStyle: TimetableCardStyle,
        val bmpW: Int,
        val bmpH: Int,
        val pxPerDp: Float,
        val palette: RenderPalette,
        val colorScheme: ColorScheme?,
        val semester: Semester?,
        val today: LocalDate,
        val displayedWeek: Int?,
        val dateRangeText: String?,
        val visibleDays: List<Int>,
        val visibleOccs: List<CourseOccurrence>,
        val periodRows: List<TimetableImage.PeriodRow>,
        val visualStateHash: String,
    )

    internal data class RenderResult(
        val bitmap: Bitmap,
        val mode: LayoutMode,
        val displayedWeek: Int?,
        val dateRangeText: String?,
        val visibleDays: List<Int>,
        val placements: List<BlockPlacement>,
        val palette: RenderPalette,
    )

    fun resolveLayoutMode(size: WidgetKit.SizeClass): LayoutMode =
        when {
            size.compactWidth || size.compactHeight -> LayoutMode.COMPACT_MINIMAP
            size.isTall -> LayoutMode.TALL_GRID
            else -> LayoutMode.MEDIUM_GRID
        }

    fun resolveVisibleDays(
        mode: LayoutMode,
        settings: Settings,
        weekOccurrences: List<CourseOccurrence>,
    ): List<Int> {
        val showWeekend =
            when (mode) {
                LayoutMode.COMPACT_MINIMAP -> false
                LayoutMode.TALL_GRID -> true
                LayoutMode.MEDIUM_GRID -> settings.showWeekend || weekOccurrences.any { it.date.dayOfWeek.value >= 6 }
            }
        return app.goke.share.resolveTimetableVisibleDays(
            showWeekend = showWeekend,
            weekStartsMonday = settings.weekStartsMonday,
        )
    }

    fun computeBitmapSize(
        widthDp: Int,
        heightDp: Int,
        density: Float,
    ): Pair<Int, Int> {
        val safeW = if (widthDp > 0) widthDp else DEFAULT_WIDTH_DP
        val safeH = if (heightDp > 0) heightDp else DEFAULT_HEIGHT_DP
        val safeDensity = density.coerceIn(2f, 4f)
        var w = (safeW * safeDensity).roundToInt().coerceAtLeast(64)
        var h = (safeH * safeDensity).roundToInt().coerceAtLeast(64)

        val maxSide = maxOf(w, h)
        if (maxSide > MAX_BITMAP_DIM_PX) {
            val scale = MAX_BITMAP_DIM_PX.toFloat() / maxSide.toFloat()
            w = (w * scale).toInt().coerceAtLeast(64)
            h = (h * scale).toInt().coerceAtLeast(64)
        }
        val pixels = w.toLong() * h.toLong()
        if (pixels > MAX_BITMAP_PIXELS) {
            val scale = sqrt(MAX_BITMAP_PIXELS.toDouble() / pixels.toDouble())
            w = (w * scale).toInt().coerceAtLeast(64)
            h = (h * scale).toInt().coerceAtLeast(64)
        }
        return w to h
    }

    fun resolveDisplayedWeek(
        semester: Semester,
        today: LocalDate,
        weekOffset: Int,
    ): Int {
        val cal = SemesterCalendar(semester)
        val maxWeek = semester.totalWeeks.coerceAtLeast(1)
        val baseWeek = cal.weekOf(today).coerceIn(1, maxWeek)
        return (baseWeek + weekOffset).coerceIn(1, maxWeek)
    }

    fun formatDateRange(
        semester: Semester,
        week: Int,
        weekStartsMonday: Boolean,
    ): String {
        val cal = SemesterCalendar(semester)
        val monday = cal.dateOf(week, 1)
        val start = if (weekStartsMonday) monday else monday.minusDays(1)
        val end = start.plusDays(6)
        return "${start.monthValue}/${start.dayOfMonth} - ${end.monthValue}/${end.dayOfMonth}"
    }

    internal fun computePlacements(
        occs: List<CourseOccurrence>,
        days: List<Int>,
        rows: List<TimetableImage.PeriodRow>,
        gridLeft: Float,
        gridTop: Float,
        colW: Float,
        rowH: Float,
        colGap: Float,
        insetPx: Float,
        laneGapPx: Float,
    ): List<BlockPlacement> {
        val clusters = TimetableLaneLayout.computeClusters(occs, days, rows)
        if (clusters.isEmpty()) return emptyList()

        val placements = mutableListOf<BlockPlacement>()
        val usableW = (colW - insetPx * 2f).coerceAtLeast(4f)
        for (cluster in clusters) {
            val colLeft = gridLeft + cluster.colIndex * (colW + colGap)
            val laneCount = cluster.laneCount
            val totalGap = laneGapPx * (laneCount - 1)
            val laneW = ((usableW - totalGap) / laneCount).coerceAtLeast(3f)
            for (item in cluster.items) {
                val left = colLeft + insetPx + item.lane * (laneW + laneGapPx)
                val top = gridTop + item.startRow * rowH + insetPx
                val bottom = (gridTop + (item.endRow + 1) * rowH - insetPx).coerceAtLeast(top + 4f)
                placements +=
                    BlockPlacement(
                        occurrence = item.occurrence,
                        colIndex = item.colIndex,
                        startRow = item.startRow,
                        endRow = item.endRow,
                        lane = item.lane,
                        laneCount = laneCount,
                        rect = RectF(left, top, left + laneW, bottom),
                    )
            }
        }
        return placements
    }

    fun resolvePalette(
        ctx: Context,
        settings: Settings,
        hasWallpaper: Boolean,
    ): RenderPalette = resolvePaletteWithScheme(ctx, settings, hasWallpaper).first

    private fun resolvePaletteWithScheme(
        ctx: Context,
        settings: Settings,
        hasWallpaper: Boolean,
    ): Pair<RenderPalette, ColorScheme?> {
        val dark = WidgetKit.isSystemDark(ctx)
        return if (settings.themeScopeWidgets) {
            val scheme = resolveColorScheme(ctx, settings, dark, preferSystemDynamic = true)
            val outline = scheme.outlineVariant.toArgb()
            RenderPalette(
                paperBg = if (dark) scheme.surfaceContainerLow.toArgb() else scheme.surface.toArgb(),
                primaryInk = scheme.onSurface.toArgb(),
                secondaryInk = scheme.onSurfaceVariant.toArgb(),
                accentBg = scheme.primary.toArgb(),
                onAccent = scheme.onPrimary.toArgb(),
                todayColTint = ColorUtils.setAlphaComponent(scheme.primaryContainer.toArgb(), if (hasWallpaper) 54 else 0),
                dividerColor = ColorUtils.setAlphaComponent(outline, if (dark) 48 else 84),
                gridLineColor = ColorUtils.setAlphaComponent(outline, if (dark) 28 else 52),
                headerAccent = scheme.onSurface.toArgb(),
                dark = dark,
            ) to scheme
        } else {
            val muted = ctx.getColor(R.color.widget_muted)
            val accent = ctx.getColor(R.color.widget_accent)
            RenderPalette(
                paperBg = ctx.getColor(R.color.widget_bg),
                primaryInk = ctx.getColor(R.color.widget_text),
                secondaryInk = muted,
                accentBg = accent,
                onAccent = if (dark) ctx.getColor(R.color.widget_bg) else 0xFFFFFFFF.toInt(),
                todayColTint = ColorUtils.setAlphaComponent(ctx.getColor(R.color.widget_pill_bg), if (hasWallpaper) 76 else 64),
                dividerColor = ColorUtils.setAlphaComponent(muted, 72),
                gridLineColor = ColorUtils.setAlphaComponent(muted, 44),
                headerAccent = accent,
                dark = dark,
            ) to null
        }
    }

    private class HashWriter {
        private val md = MessageDigest.getInstance("SHA-256")
        private val buf = ByteBuffer.allocate(8)

        fun putInt(value: Int) {
            buf.clear()
            buf.putInt(value)
            md.update(buf.array(), 0, 4)
        }

        fun putLong(value: Long) {
            buf.clear()
            buf.putLong(value)
            md.update(buf.array(), 0, 8)
        }

        fun putFloat(value: Float) {
            putInt(if (value == 0f) 0 else java.lang.Float.floatToIntBits(value))
        }

        fun putBoolean(value: Boolean) {
            md.update(if (value) 1.toByte() else 0.toByte())
        }

        fun putString(value: String?) {
            if (value == null) {
                putInt(-1)
            } else {
                val bytes = value.toByteArray(Charsets.UTF_8)
                putInt(bytes.size)
                md.update(bytes)
            }
        }

        fun digestHex(byteCount: Int = VISUAL_HASH_BYTES): String {
            val digest = md.digest()
            val len = byteCount.coerceIn(1, digest.size)
            val sb = StringBuilder(len * 2)
            for (i in 0 until len) {
                val b = digest[i].toInt() and 0xFF
                sb.append(HEX_DIGITS[b ushr 4])
                sb.append(HEX_DIGITS[b and 0x0F])
            }
            return sb.toString()
        }

        companion object {
            private const val HEX_DIGITS = "0123456789abcdef"
        }
    }

    internal fun prepare(
        ctx: Context,
        snap: Snapshot?,
        settings: Settings,
        size: WidgetKit.SizeClass,
        now: LocalDateTime = LocalDateTime.now(),
        weekOffset: Int = 0,
    ): RenderPlan {
        val mode = resolveLayoutMode(size)
        val cardStyle = settings.timetableCardStyle.normalized()
        val density = ctx.resources.displayMetrics.density
        val (bmpW, bmpH) = computeBitmapSize(size.widthDp, size.heightDp, density)
        val effectiveWDp = (if (size.widthDp > 0) size.widthDp else DEFAULT_WIDTH_DP).toFloat()
        val effectiveHDp = (if (size.heightDp > 0) size.heightDp else DEFAULT_HEIGHT_DP).toFloat()
        val pxPerDp = minOf(bmpW / effectiveWDp, bmpH / effectiveHDp).coerceAtLeast(0.6f)

        // 桌面小组件统一不绘制课表背景图，保持原生简洁质感与系统动态取色
        val (palette, colorScheme) = resolvePaletteWithScheme(ctx, settings, hasWallpaper = false)

        val live = snap?.live()
        val sem = live?.currentSemester
        val today = now.toLocalDate()
        val displayedWeek: Int?
        val dateRangeText: String?
        val visibleDays: List<Int>
        val visibleOccs: List<CourseOccurrence>
        val periodRows: List<TimetableImage.PeriodRow>
        if (sem == null) {
            displayedWeek = null
            dateRangeText = null
            visibleDays = emptyList()
            visibleOccs = emptyList()
            periodRows = emptyList()
        } else {
            val week = resolveDisplayedWeek(sem, today, weekOffset)
            displayedWeek = week
            dateRangeText = formatDateRange(sem, week, settings.weekStartsMonday)
            val weekOccs = CourseExpander.occurrencesInWeek(sem, live.courses, live.exceptions, week)
            visibleDays = resolveVisibleDays(mode, settings, weekOccs)
            val visibleDaySet = visibleDays.toSet()
            visibleOccs = weekOccs.filter { it.date.dayOfWeek.value in visibleDaySet }
            periodRows = TimetableImage.resolvePeriodRows(sem.periods, visibleOccs)
        }

        val hasher = HashWriter()
        hasher.putInt(mode.ordinal)
        hasher.putInt(size.widthDp)
        hasher.putInt(size.heightDp)
        hasher.putBoolean(size.compactWidth)
        hasher.putBoolean(size.compactHeight)
        hasher.putBoolean(size.isTall)
        hasher.putInt(bmpW)
        hasher.putInt(bmpH)
        hasher.putFloat(density)
        hasher.putString(
            ctx.resources.configuration.locales
                .toLanguageTags(),
        )

        // Palette & relevant theme/layout settings
        hasher.putInt(palette.paperBg)
        hasher.putInt(palette.primaryInk)
        hasher.putInt(palette.secondaryInk)
        hasher.putInt(palette.accentBg)
        hasher.putInt(palette.onAccent)
        hasher.putInt(palette.todayColTint)
        hasher.putInt(palette.dividerColor)
        hasher.putInt(palette.gridLineColor)
        hasher.putInt(palette.headerAccent)
        hasher.putBoolean(palette.dark)
        hasher.putBoolean(settings.themeScopeWidgets)
        hasher.putInt(settings.courseColorMode.ordinal)
        hasher.putInt(settings.themeSource.ordinal)
        hasher.putInt(settings.seedColor)
        hasher.putInt(settings.paletteStyle.ordinal)
        hasher.putInt(settings.contrastLevel.ordinal)
        hasher.putBoolean(settings.amoledBlack)
        hasher.putBoolean(settings.showWeekend)
        hasher.putBoolean(settings.weekStartsMonday)
        hasher.putBoolean(cardStyle.showGridLines)
        hasher.putFloat(cardStyle.cardOpacity)
        hasher.putFloat(cardStyle.cornerRadiusDp)
        hasher.putFloat(cardStyle.borderWidthDp)
        hasher.putBoolean(cardStyle.showRoom)
        hasher.putFloat(cardStyle.fontScale)

        // Calendar & visible course state
        hasher.putBoolean(sem != null)
        if (sem != null) {
            hasher.putLong(sem.week1Monday.toEpochDay())
            hasher.putInt(displayedWeek ?: -1)
            hasher.putString(dateRangeText)
            hasher.putLong(today.toEpochDay())
            hasher.putInt(visibleDays.size)
            for (dow in visibleDays) {
                hasher.putInt(dow)
            }
            hasher.putInt(periodRows.size)
            for (row in periodRows) {
                hasher.putInt(row.index)
                hasher.putString(row.startLabel)
                hasher.putString(row.endLabel)
            }
            hasher.putInt(visibleOccs.size)
            for (occ in visibleOccs) {
                val phase = WidgetKit.timePhase(occ.start, occ.end, now)
                val quantizedProgress =
                    if (phase == WidgetKit.TimePhase.ONGOING) {
                        (WidgetKit.timeProgress(occ.start, occ.end, now) * PROGRESS_QUANTIZATION_STEPS)
                            .roundToInt()
                            .coerceIn(0, PROGRESS_QUANTIZATION_STEPS)
                    } else {
                        -1
                    }
                hasher.putString(occ.course.id)
                hasher.putString(occ.course.name)
                hasher.putString(occ.room)
                hasher.putLong(occ.date.toEpochDay())
                hasher.putInt(occ.startPeriod)
                hasher.putInt(occ.endPeriod)
                hasher.putInt(occ.start.toLocalTime().toSecondOfDay())
                hasher.putInt(occ.end.toLocalTime().toSecondOfDay())
                hasher.putInt(occ.course.colorIndex)
                hasher.putInt(occ.course.customColor ?: Int.MIN_VALUE)
                hasher.putBoolean(occ.course.isExam)
                hasher.putInt(phase.ordinal)
                hasher.putInt(quantizedProgress)
            }
        }

        return RenderPlan(
            mode = mode,
            cardStyle = cardStyle,
            bmpW = bmpW,
            bmpH = bmpH,
            pxPerDp = pxPerDp,
            palette = palette,
            colorScheme = colorScheme,
            semester = sem,
            today = today,
            displayedWeek = displayedWeek,
            dateRangeText = dateRangeText,
            visibleDays = visibleDays,
            visibleOccs = visibleOccs,
            periodRows = periodRows,
            visualStateHash = hasher.digestHex(),
        )
    }

    fun render(
        ctx: Context,
        snap: Snapshot?,
        settings: Settings,
        size: WidgetKit.SizeClass,
        now: LocalDateTime = LocalDateTime.now(),
        weekOffset: Int = 0,
    ): RenderResult = render(ctx, prepare(ctx, snap, settings, size, now, weekOffset), now, settings)

    internal fun render(
        ctx: Context,
        plan: RenderPlan,
        now: LocalDateTime,
        settings: Settings,
    ): RenderResult {
        val mode = plan.mode
        val cardStyle = plan.cardStyle
        val bmpW = plan.bmpW
        val bmpH = plan.bmpH
        val pxPerDp = plan.pxPerDp
        val palette = plan.palette
        val colorScheme = plan.colorScheme

        val bmp = createBitmap(bmpW, bmpH, Bitmap.Config.RGB_565)
        val canvas = Canvas(bmp)
        drawBackground(canvas, bmpW, bmpH, palette, cardStyle, wallpaperFile = null)

        val sem = plan.semester
        if (sem == null) {
            drawEmptyMessage(
                canvas = canvas,
                bmpW = bmpW,
                topY = if (mode == LayoutMode.COMPACT_MINIMAP) 0f else HEADER_RESERVE_DP * pxPerDp,
                bmpH = bmpH,
                message = ctx.getString(R.string.widget_weekly_no_semester),
                palette = palette,
                pxPerDp = pxPerDp,
            )
            return RenderResult(
                bitmap = bmp,
                mode = mode,
                displayedWeek = null,
                dateRangeText = null,
                visibleDays = emptyList(),
                placements = emptyList(),
                palette = palette,
            )
        }

        val today = plan.today
        val displayedWeek = plan.displayedWeek!!
        val dateRangeText = plan.dateRangeText
        val cal = SemesterCalendar(sem)
        val visibleDays = plan.visibleDays
        val visibleOccs = plan.visibleOccs
        val periodRows = plan.periodRows

        val padH = (if (mode == LayoutMode.COMPACT_MINIMAP) 8f else 10f) * pxPerDp
        val padBottom = (if (mode == LayoutMode.COMPACT_MINIMAP) 8f else 8f) * pxPerDp
        val headerReservePx = if (mode == LayoutMode.COMPACT_MINIMAP) 6f * pxPerDp else HEADER_RESERVE_DP * pxPerDp
        val railW = if (mode == LayoutMode.TALL_GRID) 18f * pxPerDp else 0f
        val colGap = (if (mode == LayoutMode.COMPACT_MINIMAP) 4f else 2.5f) * pxPerDp
        val weekdayHeaderH =
            when (mode) {
                LayoutMode.COMPACT_MINIMAP -> 18f * pxPerDp
                LayoutMode.MEDIUM_GRID -> 20f * pxPerDp
                LayoutMode.TALL_GRID -> 30f * pxPerDp
            }

        val gridLeft = padH + railW
        val gridRight = bmpW - padH
        val gridWidth = (gridRight - gridLeft).coerceAtLeast(32f)
        val colCount = visibleDays.size.coerceAtLeast(1)
        val colW = ((gridWidth - colGap * (colCount - 1)) / colCount).coerceAtLeast(8f)

        val weekdayTop = headerReservePx
        val dividerY = weekdayTop + weekdayHeaderH
        val gridTop = dividerY + 4f * pxPerDp
        val gridBottom = (bmpH - padBottom).coerceAtLeast(gridTop + 24f)
        val gridHeight = gridBottom - gridTop
        val rowCount = periodRows.size.coerceAtLeast(1)
        val rowH = gridHeight / rowCount.toFloat()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)

        // 1. Weekday header row
        drawWeekdayHeader(
            ctx = ctx,
            canvas = canvas,
            paint = paint,
            tp = textPaint,
            mode = mode,
            visibleDays = visibleDays,
            cal = cal,
            displayedWeek = displayedWeek,
            today = today,
            gridLeft = gridLeft,
            colW = colW,
            colGap = colGap,
            topY = weekdayTop,
            headerH = weekdayHeaderH,
            palette = palette,
            pxPerDp = pxPerDp,
        )

        // Separator line beneath weekday header
        paint.style = Paint.Style.FILL
        paint.color = palette.dividerColor
        paint.strokeWidth = (0.75f * pxPerDp).coerceAtLeast(1f)
        canvas.drawLine(padH, dividerY, gridRight, dividerY, paint)

        // 2. 无壁纸时不再画贯穿整列的重色条，仅靠顶部当日圆标 + 当前时间细线表达今日
        if (android.graphics.Color.alpha(palette.todayColTint) > 0) {
            for ((colIdx, dow) in visibleDays.withIndex()) {
                val date = cal.dateOf(displayedWeek, dow)
                if (date == today) {
                    val x = gridLeft + colIdx * (colW + colGap)
                    paint.style = Paint.Style.FILL
                    paint.color = palette.todayColTint
                    val colCorner = 5f * pxPerDp
                    canvas.drawRoundRect(RectF(x, gridTop, x + colW, gridBottom), colCorner, colCorner, paint)
                }
            }
        }

        // 3. Period rail (Tall mode) + horizontal dividers / optional per-period gridlines
        if (mode == LayoutMode.TALL_GRID) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = Typeface.DEFAULT
            textPaint.textSize = (9f * pxPerDp).coerceIn(10f, 32f)
            textPaint.color = palette.secondaryInk
            val fm = textPaint.fontMetrics
            val baselineOffset = -(fm.ascent + fm.descent) / 2f
            for ((i, pt) in periodRows.withIndex()) {
                val cy = gridTop + (i + 0.5f) * rowH + baselineOffset
                canvas.drawText(pt.index.toString(), padH + railW * 0.45f, cy, textPaint)
            }
            textPaint.textAlign = Paint.Align.LEFT
        }

        if (cardStyle.showGridLines && rowCount > 1) {
            paint.color = palette.gridLineColor
            paint.strokeWidth = (0.6f * pxPerDp).coerceAtLeast(1f)
            for (r in 1 until rowCount) {
                val y = gridTop + r * rowH
                canvas.drawLine(gridLeft, y, gridRight, y, paint)
            }
        }

        // Morning / afternoon / evening hairline dividers (after periods 4 and 9)
        if (mode != LayoutMode.COMPACT_MINIMAP) {
            paint.color = palette.dividerColor
            paint.strokeWidth = (0.65f * pxPerDp).coerceAtLeast(1f)
            for (splitRow in intArrayOf(4, 9)) {
                if (splitRow < rowCount) {
                    val y = gridTop + splitRow * rowH
                    canvas.drawLine(gridLeft, y, gridRight, y, paint)
                }
            }
        }

        // 4. Course placements
        val insetPx = (if (mode == LayoutMode.COMPACT_MINIMAP) 0.75f else 1f) * pxPerDp
        val laneGapPx = (if (mode == LayoutMode.COMPACT_MINIMAP) 1.5f else 1.5f) * pxPerDp
        val placements =
            computePlacements(
                occs = visibleOccs,
                days = visibleDays,
                rows = periodRows,
                gridLeft = gridLeft,
                gridTop = gridTop,
                colW = colW,
                rowH = rowH,
                colGap = colGap,
                insetPx = insetPx,
                laneGapPx = laneGapPx,
            )

        if (placements.isEmpty()) {
            drawEmptyMessage(
                canvas = canvas,
                bmpW = bmpW,
                topY = gridTop,
                bmpH = bmpH,
                message = ctx.getString(R.string.widget_weekly_empty_week),
                palette = palette,
                pxPerDp = pxPerDp,
            )
        } else {
            val coursePalette = WidgetKit.resolveCoursePalette(ctx, settings, preResolvedScheme = colorScheme)
            if (mode == LayoutMode.COMPACT_MINIMAP) {
                drawMinimapBlocks(
                    canvas = canvas,
                    paint = paint,
                    placements = placements,
                    coursePalette = coursePalette,
                    cardStyle = cardStyle,
                    now = now,
                    pxPerDp = pxPerDp,
                )
            } else {
                drawGridBlocks(
                    ctx = ctx,
                    canvas = canvas,
                    paint = paint,
                    tp = textPaint,
                    placements = placements,
                    mode = mode,
                    coursePalette = coursePalette,
                    cardStyle = cardStyle,
                    palette = palette,
                    now = now,
                    pxPerDp = pxPerDp,
                )
            }
        }

        return RenderResult(
            bitmap = bmp,
            mode = mode,
            displayedWeek = displayedWeek,
            dateRangeText = dateRangeText,
            visibleDays = visibleDays,
            placements = placements,
            palette = palette,
        )
    }

    private fun drawBackground(
        canvas: Canvas,
        bmpW: Int,
        bmpH: Int,
        palette: RenderPalette,
        cardStyle: TimetableCardStyle,
        wallpaperFile: File?,
    ) {
        canvas.drawColor(palette.paperBg)
        if (wallpaperFile == null || !wallpaperFile.exists()) return

        val decoded = decodeDownsampledWallpaper(wallpaperFile, bmpW, bmpH) ?: return
        try {
            val matrix = computeWallpaperMatrix(decoded.width, decoded.height, bmpW, bmpH, cardStyle)
            val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(decoded, matrix, bmpPaint)
            val scrimAlpha = (cardStyle.wallpaperDim * 255f).roundToInt().coerceIn(0, 255)
            val scrimPaint = Paint().apply { color = ColorUtils.setAlphaComponent(palette.paperBg, scrimAlpha) }
            canvas.drawRect(0f, 0f, bmpW.toFloat(), bmpH.toFloat(), scrimPaint)
        } finally {
            decoded.recycle()
        }
    }

    internal fun computeInSampleSize(
        srcW: Int,
        srcH: Int,
        reqW: Int,
        reqH: Int,
    ): Int {
        var sample = 1
        var halfW = srcW / 2
        var halfH = srcH / 2
        while (halfW >= reqW && halfH >= reqH) {
            sample *= 2
            halfW /= 2
            halfH /= 2
        }
        return sample.coerceAtLeast(1)
    }

    private fun decodeDownsampledWallpaper(
        file: File,
        targetW: Int,
        targetH: Int,
    ): Bitmap? =
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts =
                BitmapFactory.Options().apply {
                    inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, targetW, targetH)
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()

    private fun computeWallpaperMatrix(
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        style: TimetableCardStyle,
    ): Matrix {
        val m = Matrix()
        val sw = srcW.toFloat().coerceAtLeast(1f)
        val sh = srcH.toFloat().coerceAtLeast(1f)
        val dw = dstW.toFloat()
        val dh = dstH.toFloat()
        val baseScaleX: Float
        val baseScaleY: Float
        when (style.wallpaperScaleMode) {
            WallpaperScaleMode.CROP -> {
                val s = maxOf(dw / sw, dh / sh)
                baseScaleX = s
                baseScaleY = s
            }

            WallpaperScaleMode.FIT -> {
                val s = minOf(dw / sw, dh / sh)
                baseScaleX = s
                baseScaleY = s
            }

            WallpaperScaleMode.STRETCH -> {
                baseScaleX = dw / sw
                baseScaleY = dh / sh
            }
        }
        val userScale = style.wallpaperScale
        val finalScaleX = baseScaleX * userScale
        val finalScaleY = baseScaleY * userScale
        val dx = (dw - sw * finalScaleX) * 0.5f + style.wallpaperOffsetX * dw
        val dy = (dh - sh * finalScaleY) * 0.5f + style.wallpaperOffsetY * dh
        m.setScale(finalScaleX, finalScaleY)
        m.postTranslate(dx, dy)
        return m
    }

    private fun drawWeekdayHeader(
        ctx: Context,
        canvas: Canvas,
        paint: Paint,
        tp: TextPaint,
        mode: LayoutMode,
        visibleDays: List<Int>,
        cal: SemesterCalendar,
        displayedWeek: Int,
        today: LocalDate,
        gridLeft: Float,
        colW: Float,
        colGap: Float,
        topY: Float,
        headerH: Float,
        palette: RenderPalette,
        pxPerDp: Float,
    ) {
        tp.textAlign = Paint.Align.CENTER
        for ((colIdx, dow) in visibleDays.withIndex()) {
            val date = cal.dateOf(displayedWeek, dow)
            val isToday = date == today
            val cx = gridLeft + colIdx * (colW + colGap) + colW * 0.5f
            val weekdayText = ctx.weekdayShort(dow)

            when (mode) {
                LayoutMode.TALL_GRID -> {
                    if (isToday) {
                        val pillW = minOf(colW * 0.82f, 24f * pxPerDp)
                        val pillH = headerH - 3f * pxPerDp
                        val pillRect =
                            RectF(
                                cx - pillW * 0.5f,
                                topY + 1f * pxPerDp,
                                cx + pillW * 0.5f,
                                topY + 1f * pxPerDp + pillH,
                            )
                        paint.style = Paint.Style.FILL
                        paint.color = palette.accentBg
                        canvas.drawRoundRect(pillRect, pillW * 0.5f, pillW * 0.5f, paint)
                    }
                    tp.textSize = (9.5f * pxPerDp).coerceIn(10f, 32f)
                    tp.typeface = if (isToday) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    tp.color = if (isToday) palette.onAccent else palette.secondaryInk
                    canvas.drawText(weekdayText, cx, topY + 11.5f * pxPerDp, tp)

                    tp.textSize = (9.5f * pxPerDp).coerceIn(10f, 32f)
                    tp.typeface = if (isToday) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    tp.color = if (isToday) palette.onAccent else palette.primaryInk
                    canvas.drawText(date.dayOfMonth.toString(), cx, topY + 23.5f * pxPerDp, tp)
                }

                LayoutMode.MEDIUM_GRID -> {
                    val cy = topY + headerH * 0.5f
                    if (isToday) {
                        val radius = minOf(colW * 0.36f, 8.5f * pxPerDp)
                        paint.style = Paint.Style.FILL
                        paint.color = palette.accentBg
                        canvas.drawCircle(cx, cy, radius, paint)
                    }
                    tp.textSize = (9.8f * pxPerDp).coerceIn(10f, 32f)
                    tp.typeface = if (isToday) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    tp.color = if (isToday) palette.onAccent else palette.secondaryInk
                    val fm = tp.fontMetrics
                    canvas.drawText(weekdayText, cx, cy - (fm.ascent + fm.descent) * 0.5f, tp)
                }

                LayoutMode.COMPACT_MINIMAP -> {
                    val cy = topY + headerH * 0.5f
                    tp.textSize = (9.8f * pxPerDp).coerceIn(10f, 32f)
                    tp.typeface = if (isToday) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    tp.color = if (isToday) palette.headerAccent else palette.secondaryInk
                    val fm = tp.fontMetrics
                    canvas.drawText(weekdayText, cx, cy - (fm.ascent + fm.descent) * 0.5f, tp)
                }
            }
        }
        tp.textAlign = Paint.Align.LEFT
    }

    private fun drawMinimapBlocks(
        canvas: Canvas,
        paint: Paint,
        placements: List<BlockPlacement>,
        coursePalette: MintColors,
        cardStyle: TimetableCardStyle,
        now: LocalDateTime,
        pxPerDp: Float,
    ) {
        for (placement in placements) {
            val occ = placement.occurrence
            val r = placement.rect
            val phase = WidgetKit.timePhase(occ.start, occ.end, now)
            val (bg, fg) = WidgetKit.resolveCourseArgb(coursePalette, occ.course.colorIndex, occ.course.customColor)
            val baseAlpha = if (phase == WidgetKit.TimePhase.FINISHED) 0.48f else 0.92f
            val alpha = (baseAlpha * cardStyle.cardOpacity * 255f).roundToInt().coerceIn(32, 255)
            val corner = minOf(r.width() * 0.5f, 6f * pxPerDp)

            paint.style = Paint.Style.FILL
            paint.color = ColorUtils.setAlphaComponent(bg, alpha)
            canvas.drawRoundRect(r, corner, corner, paint)

            if (phase == WidgetKit.TimePhase.ONGOING) {
                val progress = WidgetKit.timeProgress(occ.start, occ.end, now)
                canvas.withClip(r) {
                    paint.color = ColorUtils.setAlphaComponent(fg, 58)
                    drawRect(r.left, r.top, r.right, r.top + r.height() * progress, paint)
                }
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (1.2f * pxPerDp).coerceAtLeast(1f)
                paint.color = fg
                canvas.drawRoundRect(r, corner, corner, paint)
                paint.style = Paint.Style.FILL
            }
        }
    }

    private fun drawGridBlocks(
        ctx: Context,
        canvas: Canvas,
        paint: Paint,
        tp: TextPaint,
        placements: List<BlockPlacement>,
        mode: LayoutMode,
        coursePalette: MintColors,
        cardStyle: TimetableCardStyle,
        palette: RenderPalette,
        now: LocalDateTime,
        pxPerDp: Float,
    ) {
        val isTall = mode == LayoutMode.TALL_GRID
        // 与软件内 TimetableCardStyle.cornerRadiusDp 保持同一圆角语汇
        val baseCornerDp = cardStyle.cornerRadiusDp.coerceIn(6f, 12f)
        for (placement in placements) {
            val occ = placement.occurrence
            val r = placement.rect
            val phase = WidgetKit.timePhase(occ.start, occ.end, now)
            val (rawBg, rawFg) = WidgetKit.resolveCourseArgb(coursePalette, occ.course.colorIndex, occ.course.customColor)
            val isFinished = phase == WidgetKit.TimePhase.FINISHED
            val isOngoing = phase == WidgetKit.TimePhase.ONGOING

            // Stitch 风格：深色下统一收敛课程块亮度与饱和度，消除亮蓝贴片与灰块混杂的廉价反差；考试采用克制的暖陶土暗调
            val opaqueRaw = ColorUtils.setAlphaComponent(rawBg, 255)
            val harmonizedBg =
                if (palette.dark) {
                    val targetLum = ColorUtils.calculateLuminance(opaqueRaw)
                    val toned =
                        if (occ.course.isExam) {
                            ColorUtils.blendARGB(0xFF4B3226.toInt(), opaqueRaw, 0.18f)
                        } else if (targetLum > 0.22) {
                            ColorUtils.blendARGB(opaqueRaw, palette.paperBg, 0.62f)
                        } else {
                            ColorUtils.blendARGB(opaqueRaw, palette.paperBg, 0.30f)
                        }
                    if (isFinished) ColorUtils.blendARGB(toned, palette.paperBg, 0.12f) else toned
                } else {
                    if (isFinished) ColorUtils.blendARGB(opaqueRaw, palette.paperBg, 0.14f) else opaqueRaw
                }
            val bg = harmonizedBg
            val candidateFg =
                if (palette.dark) {
                    ColorUtils.blendARGB(ColorUtils.setAlphaComponent(rawFg, 255), palette.primaryInk, 0.65f)
                } else {
                    ColorUtils.setAlphaComponent(rawFg, 255)
                }
            val contrast = ColorUtils.calculateContrast(candidateFg, bg)
            val fg =
                if (contrast >= 4.5) {
                    candidateFg
                } else {
                    val onLight = ColorUtils.calculateContrast(0xFFF5F7FA.toInt(), bg)
                    val onDark = ColorUtils.calculateContrast(0xFF14181C.toInt(), bg)
                    if (onLight >= onDark) 0xFFF5F7FA.toInt() else 0xFF14181C.toInt()
                }
            val fgAlpha = if (isFinished) 232 else 255
            val effectiveFg = ColorUtils.setAlphaComponent(fg, fgAlpha)

            val corner = minOf(baseCornerDp * pxPerDp, minOf(r.width(), r.height()) * 0.42f)
            paint.style = Paint.Style.FILL
            paint.color = bg
            canvas.drawRoundRect(r, corner, corner, paint)

            if (isOngoing) {
                val progress = WidgetKit.timeProgress(occ.start, occ.end, now)
                canvas.withClip(r) {
                    paint.color = ColorUtils.setAlphaComponent(fg, 28)
                    drawRect(r.left, r.top, r.right, r.top + r.height() * progress, paint)
                }
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (1.25f * pxPerDp).coerceAtLeast(1.2f)
                paint.color = palette.accentBg
                canvas.drawRoundRect(r, corner, corner, paint)
                paint.style = Paint.Style.FILL
            } else if (cardStyle.borderWidthDp >= 0.1f) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (cardStyle.borderWidthDp * pxPerDp).coerceAtLeast(0.75f)
                paint.color = ColorUtils.setAlphaComponent(fg, if (palette.dark) 52 else 64)
                canvas.drawRoundRect(r, corner, corner, paint)
                paint.style = Paint.Style.FILL
            }

            val narrow = placement.laneCount > 1 || r.width() < 34f * pxPerDp
            val hPad = (if (narrow) 3f else 5f) * pxPerDp
            val vPad =
                when {
                    !isTall -> 2f
                    narrow -> 3f
                    else -> 4.5f
                } * pxPerDp
            val innerW = (r.width() - hPad * 2f).toInt().coerceAtLeast(1)
            val innerH = r.height() - vPad * 2f
            if (innerH < 6f * pxPerDp || innerW < 8) continue

            var contentTop = r.top + vPad
            val contentBottom = r.bottom - vPad
            val roomText = if (cardStyle.showRoom && occ.room.isNotBlank()) ctx.formatRooms(occ.room) else ""
            val titleText: String
            val roomLine: String?

            if (occ.course.isExam) {
                val display = JxfwSync.splitExamDisplay(occ.course.name, ctx.getString(R.string.kind_exam))
                val pillText = display.badgeShort
                val badgeH = 14.5f * pxPerDp
                if (contentTop + badgeH + 10f * pxPerDp <= contentBottom && !narrow) {
                    tp.textSize = (8.8f * pxPerDp).coerceIn(10f, 30f)
                    tp.typeface = Typeface.DEFAULT_BOLD
                    tp.color = effectiveFg
                    val pillW = (tp.measureText(pillText) + 8f * pxPerDp).coerceAtMost(innerW.toFloat())
                    paint.color = ColorUtils.setAlphaComponent(fg, 52)
                    canvas.drawRoundRect(
                        RectF(r.left + hPad, contentTop, r.left + hPad + pillW, contentTop + badgeH),
                        badgeH * 0.42f,
                        badgeH * 0.42f,
                        paint,
                    )
                    val fm = tp.fontMetrics
                    val baseline = contentTop + badgeH * 0.5f - (fm.ascent + fm.descent) * 0.5f
                    val prevAlign = tp.textAlign
                    tp.textAlign = Paint.Align.CENTER
                    canvas.drawText(pillText, r.left + hPad + pillW * 0.5f, baseline, tp)
                    tp.textAlign = prevAlign
                    contentTop += badgeH + 3f * pxPerDp
                    titleText = display.title
                } else {
                    titleText = "${display.badgeShort} ${display.title}"
                }
                roomLine = roomText.takeIf { it.isNotBlank() }
            } else {
                titleText = occ.course.name
                roomLine = roomText.takeIf { it.isNotBlank() }
            }

            val baseTitleSp =
                when {
                    narrow -> 8.8f
                    isTall -> 10.0f
                    else -> 9.2f
                } * cardStyle.fontScale
            tp.color = effectiveFg
            tp.typeface = Typeface.DEFAULT_BOLD
            tp.textSize = (baseTitleSp * pxPerDp).coerceIn(10f, 40f)

            val showRoom = roomLine != null && (contentBottom - contentTop) >= (if (isTall) 26f else 24f) * pxPerDp
            val roomReserveH = if (showRoom) 13f * pxPerDp else 0f
            val availForTitle = (contentBottom - contentTop - roomReserveH).coerceAtLeast(tp.textSize)
            val approxLineH = (tp.textSize * 1.18f).coerceAtLeast(8f)
            val maxTitleLines = (availForTitle / approxLineH).toInt().coerceIn(1, if (isTall) 4 else 2)

            val titleLayout =
                StaticLayout.Builder
                    .obtain(titleText, 0, titleText.length, tp, innerW)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .setMaxLines(maxTitleLines)
                    .setIncludePad(false)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .build()

            canvas.withClip(r) {
                withTranslation(r.left + hPad, contentTop) {
                    titleLayout.draw(this)
                }
                val afterTitleY = contentTop + titleLayout.height + 2f * pxPerDp
                val roomToDraw = if (showRoom) roomLine else null
                if (roomToDraw != null && afterTitleY + 7f * pxPerDp < contentBottom) {
                    tp.color = ColorUtils.setAlphaComponent(fg, (fgAlpha * 0.78f).roundToInt().coerceIn(80, 255))
                    tp.typeface = Typeface.DEFAULT
                    tp.textSize = ((baseTitleSp - 1.2f) * pxPerDp).coerceIn(9f, 34f)
                    val roomLineH = (tp.textSize * 1.18f).coerceAtLeast(7f)
                    val roomMaxLines = ((contentBottom - afterTitleY) / roomLineH).toInt().coerceIn(1, 2)
                    val roomLayout =
                        StaticLayout.Builder
                            .obtain(roomToDraw, 0, roomToDraw.length, tp, innerW)
                            .setEllipsize(TextUtils.TruncateAt.END)
                            .setMaxLines(roomMaxLines)
                            .setIncludePad(false)
                            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                            .build()
                    val roomY = maxOf(afterTitleY, contentBottom - roomLayout.height)
                    withTranslation(r.left + hPad, roomY) {
                        roomLayout.draw(this)
                    }
                }
            }
        }
    }

    private fun drawEmptyMessage(
        canvas: Canvas,
        bmpW: Int,
        topY: Float,
        bmpH: Int,
        message: String,
        palette: RenderPalette,
        pxPerDp: Float,
    ) {
        val tp =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.secondaryInk
                textSize = (12f * pxPerDp).coerceIn(10f, 20f)
                typeface = Typeface.DEFAULT
                textAlign = Paint.Align.CENTER
            }
        val cy = topY + (bmpH - topY) * 0.5f
        val fm = tp.fontMetrics
        canvas.drawText(message, bmpW * 0.5f, cy - (fm.ascent + fm.descent) * 0.5f, tp)
    }
}
