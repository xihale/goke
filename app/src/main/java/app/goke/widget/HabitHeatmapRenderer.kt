package app.goke.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import app.goke.R
import app.goke.core.habit.HabitLogic
import app.goke.core.habit.YearlyHabitHeatmap
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 桌面小组件「习惯热力图」位图渲染器（无第三方图表库）。 */
internal object HabitHeatmapRenderer {
    internal const val DEFAULT_WIDTH_DP = 320
    internal const val DEFAULT_CONTENT_HEIGHT_DP = 112
    internal const val HEADER_RESERVE_DP = 44
    internal const val MIN_WIDTH_DP = 140
    internal const val MAX_WIDTH_DP = 460
    internal const val MIN_HEIGHT_DP = 72
    internal const val MAX_HEIGHT_DP = 220
    internal const val MAX_RENDER_DENSITY = 2.0f
    internal const val MAX_BITMAP_PIXELS = 250_000
    private const val VISUAL_HASH_BYTES = 8

    internal data class RenderPlan(
        val heatmap: YearlyHabitHeatmap,
        val widthPx: Int,
        val heightPx: Int,
        val pxPerDp: Float,
        val levelColors: IntArray,
        val leadingBlanks: Int,
        val visualStateHash: String,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is RenderPlan) return false
            return heatmap == other.heatmap &&
                widthPx == other.widthPx &&
                heightPx == other.heightPx &&
                pxPerDp == other.pxPerDp &&
                levelColors.contentEquals(other.levelColors) &&
                leadingBlanks == other.leadingBlanks &&
                visualStateHash == other.visualStateHash
        }

        override fun hashCode(): Int {
            var result = heatmap.hashCode()
            result = 31 * result + widthPx
            result = 31 * result + heightPx
            result = 31 * result + pxPerDp.hashCode()
            result = 31 * result + levelColors.contentHashCode()
            result = 31 * result + leadingBlanks
            result = 31 * result + visualStateHash.hashCode()
            return result
        }
    }

    data class RenderedHeatmap(
        val bitmap: Bitmap,
        val heatmap: YearlyHabitHeatmap,
    )

    private class HashWriter {
        private val md = MessageDigest.getInstance("SHA-256")
        private val buf = ByteBuffer.allocate(4)

        fun putInt(value: Int) {
            buf.clear()
            buf.putInt(value)
            md.update(buf.array(), 0, 4)
        }

        fun putFloat(value: Float) {
            putInt(if (value == 0f) 0 else java.lang.Float.floatToIntBits(value))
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

    private fun clampContentDp(
        widthDp: Int,
        heightDp: Int,
    ): Pair<Int, Int> {
        val clampedW = (if (widthDp > 0) widthDp else DEFAULT_WIDTH_DP).coerceIn(MIN_WIDTH_DP, MAX_WIDTH_DP)
        val clampedH =
            (if (heightDp > 0) heightDp - HEADER_RESERVE_DP else DEFAULT_CONTENT_HEIGHT_DP)
                .coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP)
        return clampedW to clampedH
    }

    internal fun computeBitmapSize(
        widthDp: Int,
        heightDp: Int,
        density: Float,
    ): Pair<Int, Int> {
        val (clampedW, clampedH) = clampContentDp(widthDp, heightDp)
        val safeDensity = (if (density.isFinite()) density else 1f).coerceIn(1f, MAX_RENDER_DENSITY)
        var w = (clampedW * safeDensity).roundToInt().coerceAtLeast(1)
        var h = (clampedH * safeDensity).roundToInt().coerceAtLeast(1)

        val pixels = w.toLong() * h.toLong()
        if (pixels > MAX_BITMAP_PIXELS) {
            val scale = sqrt(MAX_BITMAP_PIXELS.toDouble() / pixels.toDouble())
            w = (w * scale).toInt().coerceAtLeast(1)
            h = (h * scale).toInt().coerceAtLeast(1)
        }
        return w to h
    }

    internal fun prepare(
        ctx: Context,
        snap: Snapshot,
        settings: Settings,
        date: LocalDate = LocalDate.now(),
        size: WidgetKit.SizeClass = WidgetKit.SizeClass(widthDp = 320, heightDp = 160),
    ): RenderPlan {
        val live = snap.live()
        val weeksToShow =
            when {
                size.ultraCompactWidth -> 8
                size.compactWidth -> 12
                else -> 20
            }
        val daysCount = weeksToShow * 7
        val heatmap = HabitLogic.aggregateHeatmap(live.habits, live.habitCheckIns, endDate = date, days = daysCount)

        val (clampedWDp, clampedHDp) = clampContentDp(size.widthDp, size.heightDp)
        val (widthPx, heightPx) = computeBitmapSize(size.widthDp, size.heightDp, ctx.resources.displayMetrics.density)
        val pxPerDp = minOf(widthPx / clampedWDp.toFloat(), heightPx / clampedHDp.toFloat()).coerceAtLeast(0.5f)

        val (accent, _) = WidgetKit.widgetAccentColors(ctx, settings)
        val emptyColor =
            ColorUtils.setAlphaComponent(
                ctx.getColor(R.color.widget_muted),
                if (WidgetKit.isSystemDark(ctx)) 48 else 36,
            )
        val levelColors =
            intArrayOf(
                emptyColor,
                ColorUtils.setAlphaComponent(accent, 72),
                ColorUtils.setAlphaComponent(accent, 132),
                ColorUtils.setAlphaComponent(accent, 196),
                accent,
            )

        val days = heatmap.days
        val leadingBlanks =
            (
                days
                    .firstOrNull()
                    ?.date
                    ?.dayOfWeek
                    ?.value ?: 1
            ) - 1

        val hasher = HashWriter()
        hasher.putInt(widthPx)
        hasher.putInt(heightPx)
        hasher.putFloat(pxPerDp)
        hasher.putInt(levelColors.size)
        for (color in levelColors) {
            hasher.putInt(color)
        }
        hasher.putInt(leadingBlanks)
        hasher.putInt(days.size)
        for (day in days) {
            hasher.putInt(day.intensityLevel.coerceIn(0, 4))
        }

        return RenderPlan(
            heatmap = heatmap,
            widthPx = widthPx,
            heightPx = heightPx,
            pxPerDp = pxPerDp,
            levelColors = levelColors,
            leadingBlanks = leadingBlanks,
            visualStateHash = hasher.digestHex(),
        )
    }

    internal fun render(plan: RenderPlan): RenderedHeatmap {
        val widthPx = plan.widthPx
        val heightPx = plan.heightPx
        val pxPerDp = plan.pxPerDp
        val levelColors = plan.levelColors
        val days = plan.heatmap.days
        val leadingBlanks = plan.leadingBlanks

        val bitmap = createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val totalSlots = leadingBlanks + days.size
        val columns = ceil(totalSlots / 7f).toInt().coerceAtLeast(1)
        val rows = 7

        val gap = 3f * pxPerDp
        val maxCellW = (widthPx - gap * (columns - 1)) / columns.toFloat()
        val maxCellH = (heightPx - gap * (rows - 1)) / rows.toFloat()
        val cellSize = minOf(maxCellW, maxCellH).coerceAtLeast(3f)
        val gridW = columns * cellSize + (columns - 1) * gap
        val gridH = rows * cellSize + (rows - 1) * gap
        val offsetX = ((widthPx - gridW) / 2f).coerceAtLeast(0f)
        val offsetY = ((heightPx - gridH) / 2f).coerceAtLeast(0f)
        val corner = (cellSize * 0.24f).coerceAtLeast(1.5f)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val rect = RectF()
        for (i in days.indices) {
            val slot = leadingBlanks + i
            val col = slot / 7
            val row = slot % 7
            val left = offsetX + col * (cellSize + gap)
            val top = offsetY + row * (cellSize + gap)
            rect.set(left, top, left + cellSize, top + cellSize)
            val level = days[i].intensityLevel.coerceIn(0, 4)
            paint.color = levelColors[level]
            canvas.drawRoundRect(rect, corner, corner, paint)
        }
        return RenderedHeatmap(bitmap = bitmap, heatmap = plan.heatmap)
    }

    fun render(
        ctx: Context,
        snap: Snapshot,
        settings: Settings,
        date: LocalDate = LocalDate.now(),
        size: WidgetKit.SizeClass = WidgetKit.SizeClass(widthDp = 320, heightDp = 160),
    ): RenderedHeatmap = render(prepare(ctx, snap, settings, date, size))
}
