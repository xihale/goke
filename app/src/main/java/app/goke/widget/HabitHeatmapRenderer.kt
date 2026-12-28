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
import java.time.LocalDate
import kotlin.math.ceil

/** 桌面小组件「习惯热力图」位图渲染器（无第三方图表库）。 */
internal object HabitHeatmapRenderer {
    data class RenderedHeatmap(
        val bitmap: Bitmap,
        val heatmap: YearlyHabitHeatmap,
    )

    fun render(
        ctx: Context,
        snap: Snapshot,
        settings: Settings,
        date: LocalDate = LocalDate.now(),
        size: WidgetKit.SizeClass = WidgetKit.SizeClass(widthDp = 320, heightDp = 160),
    ): RenderedHeatmap {
        val live = snap.live()
        val weeksToShow =
            when {
                size.ultraCompactWidth -> 8
                size.compactWidth -> 12
                else -> 20
            }
        val daysCount = weeksToShow * 7
        val heatmap = HabitLogic.aggregateHeatmap(live.habits, live.habitCheckIns, endDate = date, days = daysCount)

        val density =
            ctx.resources.displayMetrics.density
                .coerceAtLeast(1f)
        val widthPx = ((if (size.widthDp > 0) size.widthDp else 320).coerceIn(140, 460) * density).toInt()
        val heightPx = ((if (size.heightDp > 0) size.heightDp - 44 else 112).coerceIn(72, 220) * density).toInt()
        val bitmap = createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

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
        val totalSlots = leadingBlanks + days.size
        val columns = ceil(totalSlots / 7f).toInt().coerceAtLeast(1)
        val rows = 7

        val gap = 3f * density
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
        return RenderedHeatmap(bitmap = bitmap, heatmap = heatmap)
    }
}
