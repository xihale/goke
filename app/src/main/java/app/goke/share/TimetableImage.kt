package app.goke.share

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import app.goke.R
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.PeriodTime
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.time.SemesterCalendar
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.ui.formatRooms
import app.goke.ui.hm
import app.goke.ui.monthDay
import app.goke.ui.theme.mintColors
import app.goke.ui.theme.resolveColorScheme
import app.goke.ui.weekdayShort

/** 把某一周的课表画成一张 PNG（对齐当前主题、周末/周起始日与冲突排布设置）。 */
object TimetableImage {
    internal const val W = 1080
    internal const val LEFT = 96
    internal const val HEADER = 120
    internal const val ROW = 118
    internal const val PAD = 36
    internal const val TITLE_H = 110
    internal const val MIN_LANE_WIDTH_PX = 48f
    private const val CARD_INSET_PX = 3f
    private const val LANE_GAP_PX = 3f
    private const val STACK_PEEK_DX = 6f
    private const val STACK_PEEK_DY = 6f
    private const val MAX_STACK_PEEKS = 2

    internal data class PeriodRow(
        val index: Int,
        val startLabel: String,
        val endLabel: String,
    )

    internal data class StackPeekRect(
        val rect: RectF,
        val colorIndex: Int,
    )

    internal data class CardPlacement(
        val occurrence: CourseOccurrence,
        val colIndex: Int,
        val startRow: Int,
        val endRow: Int,
        val rect: RectF,
        val lane: Int,
        val lanes: Int,
        val stacked: Boolean,
        val hiddenCount: Int,
        val peeks: List<StackPeekRect>,
    )

    internal fun visibleDays(st: Settings): List<Int> =
        when {
            !st.showWeekend -> listOf(1, 2, 3, 4, 5)
            st.weekStartsMonday -> listOf(1, 2, 3, 4, 5, 6, 7)
            else -> listOf(7, 1, 2, 3, 4, 5, 6)
        }

    internal fun resolveDarkMode(
        ctx: Context,
        st: Settings,
    ): Boolean =
        when (st.darkMode) {
            DarkMode.DARK -> true
            DarkMode.LIGHT -> false
            DarkMode.SYSTEM -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }

    internal fun resolvePeriodRows(
        periods: List<PeriodTime>,
        occs: List<CourseOccurrence>,
    ): List<PeriodRow> {
        val sorted = periods.sortedBy { it.index }
        val maxOccPeriod = occs.maxOfOrNull { maxOf(it.startPeriod, it.endPeriod) } ?: 0
        if (sorted.isEmpty()) {
            val count = maxOf(12, maxOccPeriod)
            return (1..count).map { PeriodRow(index = it, startLabel = "", endLabel = "") }
        }
        val rows =
            sorted
                .map { PeriodRow(index = it.index, startLabel = it.start.hm(), endLabel = it.end.hm()) }
                .toMutableList()
        val lastIndex = sorted.last().index
        if (maxOccPeriod > lastIndex) {
            for (p in (lastIndex + 1)..maxOccPeriod) {
                rows += PeriodRow(index = p, startLabel = "", endLabel = "")
            }
        }
        return rows
    }

    private fun rowIndexFor(
        rows: List<PeriodRow>,
        periodIndex: Int,
    ): Int {
        if (rows.isEmpty()) return 0
        val exact = rows.indexOfFirst { it.index == periodIndex }
        if (exact >= 0) return exact
        val firstAtOrAfter = rows.indexOfFirst { it.index >= periodIndex }
        return if (firstAtOrAfter >= 0) firstAtOrAfter else rows.lastIndex
    }

    internal fun computeLayout(
        occs: List<CourseOccurrence>,
        days: List<Int>,
        rows: List<PeriodRow>,
        colW: Float,
        gridTop: Float,
    ): List<CardPlacement> {
        if (occs.isEmpty() || days.isEmpty() || rows.isEmpty()) return emptyList()
        val dayToCol = days.withIndex().associate { (idx, dow) -> dow to idx }

        data class IndexedOcc(
            val occ: CourseOccurrence,
            val colIndex: Int,
            val startRow: Int,
            val endRow: Int,
        )

        val byCol =
            occs
                .mapNotNull { o ->
                    val colIndex = dayToCol[o.date.dayOfWeek.value] ?: return@mapNotNull null
                    val startRow = rowIndexFor(rows, o.startPeriod)
                    val endRow = rowIndexFor(rows, o.endPeriod).coerceAtLeast(startRow)
                    IndexedOcc(o, colIndex, startRow, endRow)
                }.groupBy { it.colIndex }

        val placements = mutableListOf<CardPlacement>()
        val usableW = (colW - CARD_INSET_PX * 2).coerceAtLeast(16f)

        for ((colIndex, colItems) in byCol) {
            val sorted =
                colItems.sortedWith(
                    compareBy<IndexedOcc> { it.startRow }
                        .thenByDescending { it.endRow }
                        .thenBy { it.occ.course.name }
                        .thenBy { it.occ.course.id },
                )
            val colLeft = LEFT + colIndex * colW

            var cluster = mutableListOf<IndexedOcc>()
            var clusterMaxEnd = -1

            fun flushCluster() {
                if (cluster.isEmpty()) return
                if (cluster.size == 1) {
                    val item = cluster[0]
                    val top = gridTop + item.startRow * ROW + CARD_INSET_PX
                    val bottom = gridTop + (item.endRow + 1) * ROW - CARD_INSET_PX
                    placements +=
                        CardPlacement(
                            occurrence = item.occ,
                            colIndex = colIndex,
                            startRow = item.startRow,
                            endRow = item.endRow,
                            rect = RectF(colLeft + CARD_INSET_PX, top, colLeft + colW - CARD_INSET_PX, bottom),
                            lane = 0,
                            lanes = 1,
                            stacked = false,
                            hiddenCount = 0,
                            peeks = emptyList(),
                        )
                } else {
                    // 贪心分配泳道：同一簇内不重叠的课程可复用同一泳道，最大化每道可用宽度
                    val laneEnds = mutableListOf<Int>()
                    val assignedLanes = IntArray(cluster.size)
                    for ((idx, item) in cluster.withIndex()) {
                        val freeLane = laneEnds.indexOfFirst { it < item.startRow }
                        if (freeLane >= 0) {
                            laneEnds[freeLane] = item.endRow
                            assignedLanes[idx] = freeLane
                        } else {
                            assignedLanes[idx] = laneEnds.size
                            laneEnds += item.endRow
                        }
                    }
                    val laneCount = laneEnds.size.coerceAtLeast(1)
                    val laneW = (usableW - LANE_GAP_PX * (laneCount - 1)) / laneCount
                    if (laneW >= MIN_LANE_WIDTH_PX) {
                        for ((idx, item) in cluster.withIndex()) {
                            val lane = assignedLanes[idx]
                            val left = colLeft + CARD_INSET_PX + lane * (laneW + LANE_GAP_PX)
                            val top = gridTop + item.startRow * ROW + CARD_INSET_PX
                            val bottom = gridTop + (item.endRow + 1) * ROW - CARD_INSET_PX
                            placements +=
                                CardPlacement(
                                    occurrence = item.occ,
                                    colIndex = colIndex,
                                    startRow = item.startRow,
                                    endRow = item.endRow,
                                    rect = RectF(left, top, left + laneW, bottom),
                                    lane = lane,
                                    lanes = laneCount,
                                    stacked = false,
                                    hiddenCount = 0,
                                    peeks = emptyList(),
                                )
                        }
                    } else {
                        // 列太窄无法并排：展示正面锚卡 + 右下错位背面卡层 + 显式冲突计数徽标
                        val front = cluster[0]
                        val backItems = cluster.drop(1)
                        val peekCount = minOf(backItems.size, MAX_STACK_PEEKS)
                        val frontReserveX = STACK_PEEK_DX * peekCount
                        val frontReserveY = STACK_PEEK_DY * peekCount
                        val frontTop = gridTop + front.startRow * ROW + CARD_INSET_PX
                        val frontBottom = (gridTop + (front.endRow + 1) * ROW - CARD_INSET_PX - frontReserveY).coerceAtLeast(frontTop + 32f)
                        val frontLeft = colLeft + CARD_INSET_PX
                        val frontRight = (colLeft + colW - CARD_INSET_PX - frontReserveX).coerceAtLeast(frontLeft + 24f)
                        val peeks =
                            (peekCount downTo 1).map { depth ->
                                val back = backItems[depth - 1]
                                val backTop = gridTop + back.startRow * ROW + CARD_INSET_PX + STACK_PEEK_DY * depth
                                val backBottom =
                                    (gridTop + (back.endRow + 1) * ROW - CARD_INSET_PX)
                                        .coerceAtLeast(backTop + 24f)
                                StackPeekRect(
                                    rect =
                                        RectF(
                                            frontLeft + STACK_PEEK_DX * depth,
                                            backTop,
                                            frontRight + STACK_PEEK_DX * depth,
                                            backBottom,
                                        ),
                                    colorIndex = back.occ.course.colorIndex,
                                )
                            }
                        placements +=
                            CardPlacement(
                                occurrence = front.occ,
                                colIndex = colIndex,
                                startRow = front.startRow,
                                endRow = front.endRow,
                                rect = RectF(frontLeft, frontTop, frontRight, frontBottom),
                                lane = 0,
                                lanes = 1,
                                stacked = true,
                                hiddenCount = backItems.size,
                                peeks = peeks,
                            )
                    }
                }
                cluster = mutableListOf()
                clusterMaxEnd = -1
            }

            for (item in sorted) {
                if (cluster.isNotEmpty() && item.startRow > clusterMaxEnd) {
                    flushCluster()
                }
                cluster += item
                clusterMaxEnd = maxOf(clusterMaxEnd, item.endRow)
            }
            flushCluster()
        }
        return placements
    }

    fun render(
        ctx: Context,
        snap: Snapshot,
        st: Settings,
        week: Int,
        semesterId: String? = null,
    ): Bitmap? {
        val live = snap.live()
        val sem = live.resolveSemester(semesterId) ?: return null
        val cal = SemesterCalendar(sem)
        val dark = resolveDarkMode(ctx, st)
        val scheme = resolveColorScheme(ctx, st, dark)
        val colors = mintColors(dark, scheme, st.courseColorMode)

        val days = visibleDays(st)
        val occs = CourseExpander.occurrencesInWeek(sem, live.courses, live.exceptions, week)
        val visibleDaySet = days.toSet()
        val visibleOccs = occs.filter { it.date.dayOfWeek.value in visibleDaySet }
        val periodRows = resolvePeriodRows(sem.periods, visibleOccs)

        val title = ctx.getString(R.string.image_title, sem.name, week)
        val h = TITLE_H + HEADER + ROW * periodRows.size + PAD
        val bmp = createBitmap(W, h)
        val c = Canvas(bmp)
        c.drawColor(scheme.background.toArgb())

        val primaryInk = scheme.onBackground.toArgb()
        val secondaryInk = scheme.onSurfaceVariant.toArgb()
        val dividerColor = scheme.outlineVariant.toArgb()

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)

        tp.color = primaryInk
        tp.textSize = 44f
        tp.typeface = Typeface.DEFAULT_BOLD
        c.drawText(title, PAD.toFloat(), 74f, tp)

        val colW = (W - LEFT - PAD) / days.size.toFloat()
        val top = TITLE_H.toFloat()
        val gridTop = top + HEADER

        // 星期头（按 weekStartsMonday 与 showWeekend 排列）
        for ((colIdx, dow) in days.withIndex()) {
            val x = LEFT + colIdx * colW
            tp.typeface = Typeface.DEFAULT_BOLD
            tp.textSize = 30f
            tp.color = primaryInk
            tp.textAlign = Paint.Align.CENTER
            c.drawText(ctx.weekdayShort(dow), x + colW / 2, top + 50f, tp)
            tp.typeface = Typeface.DEFAULT
            tp.textSize = 22f
            tp.color = secondaryInk
            c.drawText(ctx.monthDay(cal.dateOf(week, dow)), x + colW / 2, top + 88f, tp)
        }
        tp.textAlign = Paint.Align.LEFT

        // 节次与分隔线
        p.color = dividerColor
        p.strokeWidth = 2f
        for ((i, pt) in periodRows.withIndex()) {
            val y = gridTop + i * ROW
            c.drawLine(PAD.toFloat(), y, (W - PAD).toFloat(), y, p)
            tp.textAlign = Paint.Align.CENTER
            tp.typeface = Typeface.DEFAULT_BOLD
            tp.textSize = 28f
            tp.color = primaryInk
            c.drawText("${pt.index}", PAD + (LEFT - PAD) / 2f, y + 46f, tp)
            if (pt.startLabel.isNotEmpty() || pt.endLabel.isNotEmpty()) {
                tp.typeface = Typeface.DEFAULT
                tp.textSize = 17f
                tp.color = secondaryInk
                c.drawText(pt.startLabel, PAD + (LEFT - PAD) / 2f, y + 72f, tp)
                c.drawText(pt.endLabel, PAD + (LEFT - PAD) / 2f, y + 94f, tp)
            }
        }
        tp.textAlign = Paint.Align.LEFT

        val placements = computeLayout(visibleOccs, days, periodRows, colW, gridTop)
        for (placement in placements) {
            val o = placement.occurrence
            val r = placement.rect
            val corner = if (placement.lanes > 1) 11f else 14f

            // 叠放模式先画背面错位卡层
            for (peek in placement.peeks) {
                p.color = colors.bg(peek.colorIndex).toArgb()
                c.drawRoundRect(peek.rect, corner, corner, p)
            }

            p.color = colors.bg(o.course.colorIndex).toArgb()
            c.drawRoundRect(r, corner, corner, p)

            val fg = colors.fg(o.course.colorIndex).toArgb()
            val roomText = if (o.room.isNotBlank()) ctx.formatRooms(o.room) else ""
            val teacherText = if (st.showTeacher) o.course.teacher else ""
            val narrow = r.width() < 90f
            val hPad = if (narrow) 6f else 9f
            val innerW = (r.width() - hPad * 2).toInt().coerceAtLeast(1)
            var contentTop = r.top + (if (narrow) 7f else 10f)
            val titleText: String
            val extraMeta: List<String>

            if (o.course.isExam) {
                val display = JxfwSync.splitExamDisplay(o.course.name, ctx.getString(R.string.kind_exam))
                val seatText =
                    JxfwSync.extractExamSeat(o.course.note)?.let {
                        "$it${ctx.getString(R.string.widget_exam_seat_suffix)}"
                    }
                val pillText = display.badgeShort
                tp.textSize = if (narrow) 13.5f else 15.5f
                tp.typeface = Typeface.DEFAULT_BOLD
                tp.color = fg
                val pillW = (tp.measureText(pillText) + 12f).coerceAtMost(innerW.toFloat())
                p.color = (fg and 0x00FFFFFF) or (46 shl 24)
                c.drawRoundRect(RectF(r.left + hPad, contentTop, r.left + hPad + pillW, contentTop + 21f), 10.5f, 10.5f, p)
                c.drawText(pillText, r.left + hPad + 6f, contentTop + 15.5f, tp)
                contentTop += 26f
                titleText = display.title
                extraMeta =
                    buildList {
                        if (roomText.isNotBlank()) add(roomText)
                        if (seatText != null) add(seatText)
                        if (teacherText.isNotBlank()) add(teacherText)
                    }
            } else {
                titleText = o.course.name
                extraMeta =
                    buildList {
                        if (roomText.isNotBlank()) add("@$roomText")
                        if (teacherText.isNotBlank()) add(teacherText)
                    }
            }

            // 叠放冲突模式为底部徽标预留空间
            val badgeReserveH = if (placement.stacked && placement.hiddenCount > 0) 26f else 0f
            val contentBottom = r.bottom - 6f - badgeReserveH

            // 标题微调字号，避免末行只剩 1 个孤字
            tp.color = fg
            tp.typeface = Typeface.DEFAULT_BOLD
            val sizeCandidates = if (narrow) floatArrayOf(17f, 16f, 15f, 14f) else floatArrayOf(21f, 20f, 19f, 18f)
            val lineStep = if (narrow) 21f else 26f
            val titleMaxLines = (((contentBottom - contentTop) / lineStep).toInt()).coerceIn(1, 4)
            var chosenSize = sizeCandidates.first()
            var titleLayout: StaticLayout? = null
            for (sz in sizeCandidates) {
                tp.textSize = sz
                val sl =
                    StaticLayout.Builder
                        .obtain(titleText, 0, titleText.length, tp, innerW)
                        .setEllipsize(TextUtils.TruncateAt.END)
                        .setMaxLines(titleMaxLines)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .build()
                chosenSize = sz
                titleLayout = sl
                if (sl.lineCount <= 1) break
                val last = sl.lineCount - 1
                val lastStr = titleText.substring(sl.getLineStart(last), sl.getLineEnd(last)).trim()
                if (lastStr.length != 1) break
            }
            tp.textSize = chosenSize
            val sl = titleLayout!!
            c.withTranslation(r.left + hPad, contentTop) {
                sl.draw(this)
            }

            val metaY = contentTop + sl.height + 4f
            if (extraMeta.isNotEmpty() && metaY + 16f < contentBottom) {
                val metaStr = extraMeta.joinToString("\n")
                tp.color = (fg and 0x00FFFFFF) or (210 shl 24)
                tp.typeface = Typeface.DEFAULT
                tp.textSize = if (narrow) 14.5f else 17.5f
                val metaLineStep = if (narrow) 18f else 21f
                val availLines = ((contentBottom - metaY) / metaLineStep).toInt().coerceAtLeast(1)
                val metaLayout =
                    StaticLayout.Builder
                        .obtain(metaStr, 0, metaStr.length, tp, innerW)
                        .setEllipsize(TextUtils.TruncateAt.END)
                        .setMaxLines(availLines)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .build()
                c.withTranslation(r.left + hPad, metaY) {
                    metaLayout.draw(this)
                }
            }

            if (placement.stacked && placement.hiddenCount > 0) {
                val badgeText = "+${placement.hiddenCount}"
                tp.textSize = 15f
                tp.typeface = Typeface.DEFAULT_BOLD
                val badgeW = tp.measureText(badgeText) + 14f
                val badgeH = 22f
                val badgeRect =
                    RectF(
                        (r.right - hPad - badgeW).coerceAtLeast(r.left + hPad),
                        r.bottom - 6f - badgeH,
                        r.right - hPad,
                        r.bottom - 6f,
                    )
                p.color = colors.conflictBg.toArgb()
                c.drawRoundRect(badgeRect, 11f, 11f, p)
                tp.color = colors.removed.toArgb()
                tp.textAlign = Paint.Align.CENTER
                c.drawText(badgeText, badgeRect.centerX(), badgeRect.bottom - 5.5f, tp)
                tp.textAlign = Paint.Align.LEFT
            }
        }
        return bmp
    }
}
