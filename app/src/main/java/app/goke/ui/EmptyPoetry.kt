package app.goke.ui

import android.content.Context
import androidx.annotation.ArrayRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.goke.R
import java.time.LocalDate

/**
 * 空状态诗意小短诗：按业务场景与可用宽度（MICRO/SHORT/MEDIUM/WIDE）渐进展开，
 * 同一天内缩放小组件时保持同一首诗的意象，自然折叠/舒展。
 */
object EmptyPoetry {
    enum class Kind {
        PARCEL,
        SCHEDULE,
        TODO_TODAY,
        TODO_WEEK,
        TODO_MONTH,
        TODO_ALL,
        TODAY,
        DAY,
        NEXT,
    }

    enum class WidthTier {
        /** 1 列超窄（<105dp）：2–4 字极简意象。 */
        MICRO,

        /** 2 列窄宽（105–179dp）：5–8 字轻短句。 */
        SHORT,

        /** 3 列标准（180–259dp）：10–14 字两拍短诗。 */
        MEDIUM,

        /** 4 列宽幅或整屏（>=260dp）：舒展小诗/两行俳句。 */
        WIDE,
    }

    /** 3 列与 4 列宽度分界（dp）。 */
    const val WIDE_WIDTH_DP = 260

    /** 按可用宽度（dp）与紧凑标记选择诗句长度档位。 */
    fun tierForWidthDp(
        widthDp: Int,
        ultraCompact: Boolean = false,
        compact: Boolean = false,
    ): WidthTier =
        when {
            ultraCompact || widthDp in 1 until 105 -> WidthTier.MICRO
            compact || widthDp in 105 until 180 -> WidthTier.SHORT
            widthDp in 180 until WIDE_WIDTH_DP -> WidthTier.MEDIUM
            else -> WidthTier.WIDE
        }

    /**
     * 按场景、宽度档位与日期挑选一句诗意文案。
     * 同一天同一场景在所有宽度档位共享同一索引，缩放小组件时呈现同一首诗的短/中/长版本。
     */
    fun pick(
        ctx: Context,
        kind: Kind,
        tier: WidthTier,
        date: LocalDate = LocalDate.now(),
        multiline: Boolean = true,
    ): String {
        val poems = ctx.resources.getStringArray(arrayRes(kind, tier))
        if (poems.isEmpty()) return ""
        val idx = Math.floorMod(date.toEpochDay() + kind.ordinal * 3L, poems.size.toLong()).toInt()
        val raw = poems[idx]
        return if (multiline) raw else raw.replace("\n", "")
    }

    @ArrayRes
    internal fun arrayRes(
        kind: Kind,
        tier: WidthTier,
    ): Int =
        when (kind) {
            Kind.PARCEL -> {
                when (tier) {
                    WidthTier.MICRO -> R.array.poetry_parcel_micro
                    WidthTier.SHORT -> R.array.poetry_parcel_short
                    WidthTier.MEDIUM -> R.array.poetry_parcel_medium
                    WidthTier.WIDE -> R.array.poetry_parcel_wide
                }
            }

            Kind.SCHEDULE -> {
                when (tier) {
                    WidthTier.MICRO -> R.array.poetry_schedule_micro
                    WidthTier.SHORT -> R.array.poetry_schedule_short
                    WidthTier.MEDIUM -> R.array.poetry_schedule_medium
                    WidthTier.WIDE -> R.array.poetry_schedule_wide
                }
            }

            Kind.TODO_TODAY -> {
                when (tier) {
                    WidthTier.MICRO -> R.array.poetry_todo_today_micro
                    WidthTier.SHORT -> R.array.poetry_todo_today_short
                    WidthTier.MEDIUM -> R.array.poetry_todo_today_medium
                    WidthTier.WIDE -> R.array.poetry_todo_today_wide
                }
            }

            Kind.TODO_WEEK -> {
                when (tier) {
                    WidthTier.MICRO -> R.array.poetry_todo_week_micro
                    WidthTier.SHORT -> R.array.poetry_todo_week_short
                    WidthTier.MEDIUM -> R.array.poetry_todo_week_medium
                    WidthTier.WIDE -> R.array.poetry_todo_week_wide
                }
            }

            Kind.TODO_MONTH -> {
                when (tier) {
                    WidthTier.MICRO -> R.array.poetry_todo_month_micro
                    WidthTier.SHORT -> R.array.poetry_todo_month_short
                    WidthTier.MEDIUM -> R.array.poetry_todo_month_medium
                    WidthTier.WIDE -> R.array.poetry_todo_month_wide
                }
            }

            Kind.TODO_ALL -> {
                when (tier) {
                    WidthTier.MICRO -> R.array.poetry_todo_today_micro
                    WidthTier.SHORT -> R.array.poetry_todo_today_short
                    WidthTier.MEDIUM -> R.array.poetry_todo_today_medium
                    WidthTier.WIDE -> R.array.poetry_todo_all_wide
                }
            }

            Kind.TODAY -> {
                when (tier) {
                    WidthTier.MICRO -> R.array.poetry_today_micro
                    WidthTier.SHORT -> R.array.poetry_today_short
                    WidthTier.MEDIUM -> R.array.poetry_today_medium
                    WidthTier.WIDE -> R.array.poetry_today_wide
                }
            }

            Kind.DAY -> {
                when (tier) {
                    WidthTier.MICRO -> R.array.poetry_today_micro
                    WidthTier.SHORT -> R.array.poetry_today_short
                    WidthTier.MEDIUM -> R.array.poetry_today_medium
                    WidthTier.WIDE -> R.array.poetry_day_wide
                }
            }

            Kind.NEXT -> {
                when (tier) {
                    WidthTier.MICRO -> R.array.poetry_next_micro
                    WidthTier.SHORT -> R.array.poetry_next_short
                    WidthTier.MEDIUM -> R.array.poetry_next_medium
                    WidthTier.WIDE -> R.array.poetry_next_wide
                }
            }
        }

    @Composable
    fun rememberPoem(
        kind: Kind,
        date: LocalDate = LocalDate.now(),
        tier: WidthTier = WidthTier.WIDE,
        multiline: Boolean = true,
    ): String {
        val ctx = LocalContext.current
        return remember(ctx, kind, date, tier, multiline) {
            pick(ctx, kind, tier, date, multiline)
        }
    }
}
