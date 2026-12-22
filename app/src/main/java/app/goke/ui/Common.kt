package app.goke.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import app.goke.core.model.Snapshot
import app.goke.data.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import androidx.compose.runtime.snapshots.Snapshot as ComposeSnapshot

/**
 * 当前 Tab 是否处于活跃/可见状态。
 * 由 Tabs 通过稳定的 State<Boolean> 提供（实例引用不变），
 * 避免切 Tab 时由于 CompositionLocal 实例变化导致下游所有 Tab 根作用域无谓失效。
 */
val LocalTabVisible = compositionLocalOf<State<Boolean>> { mutableStateOf(true) }

/** 快捷读取当前 Tab 可见性布尔值。 */
val isTabVisible: Boolean
    @Composable
    get() = LocalTabVisible.current.value

/**
 * 通用门控助手：在隐藏态不更新返回值，避免非当前 Tab 在不可见时触发无谓重组。
 * 兼容旧签名与调用方，同时通过 snapshotFlow 隔离可见性状态读取，不破坏外部根调用者的重组作用域。
 */
@Composable
fun <S : Any, T> gated(
    source: () -> S,
    calculate: (S) -> T,
): T {
    val tabVisibleState = LocalTabVisible.current
    val currentSource = rememberUpdatedState(source)
    val currentCalculate = rememberUpdatedState(calculate)
    val state =
        produceState(
            initialValue = currentCalculate.value(currentSource.value()),
            key1 = tabVisibleState,
        ) {
            snapshotFlow { tabVisibleState.value to currentSource.value() }
                .collect { (visible, s) ->
                    if (visible) {
                        val calc = currentCalculate.value(s)
                        if (value != calc) {
                            value = calc
                        }
                    }
                }
        }
    return state.value
}

/**
 * 过滤掉已删除记录的当前快照。
 * 门控优化：隐藏 Tab（常驻的另一页）取消订阅数据 Flow，不触发后台重组；
 * 仅在当前 Tab 可见且快照真正变更时才发出新快照；切 Tab 时若数据未变则零重组。
 */
@Composable
fun liveSnapshot(): Snapshot {
    val app = LocalApp.current
    val tabVisibleState = LocalTabVisible.current
    val state =
        produceState(
            initialValue =
                app.repo.snapshot.value
                    .live(),
            key1 = app,
            key2 = tabVisibleState,
        ) {
            snapshotFlow { tabVisibleState.value }
                .collectLatest { visible ->
                    if (visible) {
                        app.repo.snapshot.collect { rawSnap ->
                            val liveSnap = rawSnap.live()
                            if (value !== liveSnap && value != liveSnap) {
                                value = liveSnap
                            }
                        }
                    }
                }
        }
    return state.value
}

@Composable
fun settingsState(): Settings {
    val app = LocalApp.current
    val s by app.settings.flow.collectAsState()
    return s
}

/** 系统开启「移除动画」时为 true（配合 MintTheme.spec 使过渡直接切换）。 */
@Composable
fun reduceMotion(): Boolean = app.goke.ui.theme.LocalReduceMotion.current

/** 每 30 秒刷新一次的「现在」。 */
@Composable
fun rememberNow(): State<LocalDateTime> =
    produceState(LocalDateTime.now()) {
        while (true) {
            delay(30_000)
            value = LocalDateTime.now()
        }
    }

/** 测试注入用时间覆盖：生产环境恒为 null，单测可借此精确推进 30 秒心跳与跨午夜状态。 */
internal val LocalNowOverride = compositionLocalOf<State<LocalDateTime>?> { null }

/** 测试用重组计数器：生产环境恒为 null，单测可借此验证主 Tab 根作用域在同日心跳下零重组。 */
internal val LocalRecompositionCounter = compositionLocalOf<((String) -> Unit)?> { null }

/** 在不订阅当前重组作用域的前提下读取状态快照，供边界键控的 remember 块读取最新时刻。 */
internal fun <T> State<T>.peek(): T = ComposeSnapshot.withoutReadObservation { value }

/**
 * 追踪 [nowState] 跨越时间边界的次数（经 [derivedStateOf] 结构等价比较）：
 * - [inclusiveBoundaries]：当 `now >= threshold`（即 `!threshold.isAfter(now)`）时翻转为已跨越（如课程开始/结束边界）；
 * - [strictBoundaries]：当 `now > threshold`（即 `threshold.isBefore(now)`）时翻转为已跨越（如带时刻待办的逾期边界）。
 * 同日内未跨越任何边界的 30 秒心跳不会使返回令牌变化，从而避免调用方重组及重算。
 */
@Composable
internal fun rememberTimeBoundaryEpoch(
    nowState: State<LocalDateTime>,
    inclusiveBoundaries: List<LocalDateTime> = emptyList(),
    strictBoundaries: List<LocalDateTime> = emptyList(),
): State<Long> =
    remember(nowState, inclusiveBoundaries, strictBoundaries) {
        derivedStateOf {
            val now = nowState.value
            val inc = inclusiveBoundaries.count { !it.isAfter(now) }.toLong()
            val strict = strictBoundaries.count { it.isBefore(now) }.toLong()
            (inc shl 32) or (strict and 0xFFFF_FFFFL)
        }
    }

/**
 * [rememberNow] 的门控延迟状态版：
 * 1. 返回 `State<LocalDateTime>` 而非在调用方根作用域直接拆箱，由叶节点或 `derivedStateOf` 按需读取；
 * 2. 隐藏 Tab 停止 30 秒轮询协程，零后台 CPU 唤醒；
 * 3. 状态读取下沉至 snapshotFlow，切 Tab 时不让调用方根作用域同步失效；
 * 4. 重新可见时若距上次刷新已达 30 秒或跨天，立即同步校准时间；短时间（如快速切 Tab）复用现有时刻，避免瞬时重组。
 */
@Composable
fun rememberNowGatedState(): State<LocalDateTime> {
    val override = LocalNowOverride.current
    if (override != null) return override
    val tabVisibleState = LocalTabVisible.current
    return produceState(
        initialValue = remember { LocalDateTime.now() },
        key1 = tabVisibleState,
    ) {
        snapshotFlow { tabVisibleState.value }
            .collectLatest { visible ->
                if (visible) {
                    val current = LocalDateTime.now()
                    if (value.toLocalDate() != current.toLocalDate() ||
                        Duration.between(value, current).abs().seconds >= 30
                    ) {
                        value = current
                    }
                    while (true) {
                        delay(30_000)
                        value = LocalDateTime.now()
                    }
                }
            }
    }
}

/** [rememberNowGatedState] 的直接拆箱便捷版（新代码请优先用 [rememberNowGatedState] 将读取下沉到叶作用域）。 */
@Composable
fun rememberNowGated(): LocalDateTime = rememberNowGatedState().value

/**
 * 「今天」：由 [rememberNow] 派生 + structural equality——同一个日期反复计算不会通知读它
 * 的作用域。传给整张周网格/月网格的 `today` 参数从此只在跨天时才让子树重组。
 */
@Composable
fun rememberToday(): State<LocalDate> {
    val now = rememberNow()
    return remember(now) { derivedStateOf { now.value.toLocalDate() } }
}

/**
 * 门控版「今天」：由 [rememberNowGatedState] 经 [derivedStateOf] 派生 + structural equality，
 * 同日 30 秒心跳不触发调用方重组，仅跨天时更新；隐藏 Tab 不养 30 秒后台协程。
 */
@Composable
fun rememberTodayGated(nowState: State<LocalDateTime> = rememberNowGatedState()): State<LocalDate> = remember(nowState) { derivedStateOf { nowState.value.toLocalDate() } }
