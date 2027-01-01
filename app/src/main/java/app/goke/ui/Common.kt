package app.goke.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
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
 * 过滤掉已删除记录的当前快照。
 * 门控优化：隐藏 Tab（常驻的另一页）取消订阅数据 Flow，不触发后台重组；
 * 仅在当前 Tab 可见且快照真正变更时才发出新快照；切 Tab 时若数据未变则零重组。
 */
@Composable
fun liveSnapshot(): Snapshot {
    val app = LocalApp.current
    val tabVisibleState = LocalTabVisible.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state =
        produceState(
            initialValue =
                app.repo.snapshot.value
                    .live(),
            key1 = app,
            key2 = tabVisibleState,
            key3 = lifecycleOwner,
        ) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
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
        }
    return state.value
}

/**
 * 当前应用设置快照。
 * 门控优化：隐藏 Tab 或后台态取消订阅设置 Flow，不触发后台重组；
 * 仅在当前 Tab 可见且宿主处于 STARTED 及以上、且设置真正变更时才更新；切回可见时立即同步最新值。
 */
@Composable
fun settingsState(): Settings {
    val app = LocalApp.current
    val tabVisibleState = LocalTabVisible.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state =
        produceState(
            initialValue = app.settings.value,
            key1 = app,
            key2 = tabVisibleState,
            key3 = lifecycleOwner,
        ) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                snapshotFlow { tabVisibleState.value }
                    .collectLatest { visible ->
                        if (visible) {
                            app.settings.flow.collect { latest ->
                                if (value !== latest && value != latest) {
                                    value = latest
                                }
                            }
                        }
                    }
            }
        }
    return state.value
}

/** 系统开启「移除动画」时为 true（配合 MintTheme.spec 使过渡直接切换）。 */
@Composable
fun reduceMotion(): Boolean = app.goke.ui.theme.LocalReduceMotion.current

/** 测试注入用时间源：生产环境为 [LocalDateTime.now]，单测可借此验证真实门控协程与跨边界校准。 */
internal val LocalNowClock = compositionLocalOf<() -> LocalDateTime> { LocalDateTime::now }

/** 测试注入用毫秒时钟源：生产环境为 [System.currentTimeMillis]，供倒计时协程在单测中推进时间。 */
internal val LocalWallClockMs = compositionLocalOf<() -> Long> { System::currentTimeMillis }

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
 * 生命周期与可见性双重门控的 30 秒延迟时间状态：
 * 1. 返回 `State<LocalDateTime>` 而非在调用方根作用域直接拆箱，由叶节点或 `derivedStateOf` 按需读取；
 * 2. Activity 退到后台（低于 [Lifecycle.State.STARTED]）或隐藏 Tab 时停止 30 秒轮询协程，零后台 CPU 唤醒；
 * 3. 状态读取下沉至 snapshotFlow，切 Tab 时不让调用方根作用域同步失效；
 * 4. 重新可见或回到前台时若距上次刷新已达 30 秒或跨天，立即同步校准时间；短时间（如快速切 Tab）复用现有时刻，避免瞬时重组。
 */
@Composable
fun rememberNowGatedState(): State<LocalDateTime> {
    val override = LocalNowOverride.current
    if (override != null) return override
    val tabVisibleState = LocalTabVisible.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val nowClock = LocalNowClock.current
    return produceState(
        initialValue = remember(nowClock) { nowClock() },
        key1 = tabVisibleState,
        key2 = lifecycleOwner,
        key3 = nowClock,
    ) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow { tabVisibleState.value }
                .collectLatest { visible ->
                    if (visible) {
                        val current = nowClock()
                        if (value.toLocalDate() != current.toLocalDate() ||
                            Duration.between(value, current).abs().seconds >= 30
                        ) {
                            value = current
                        }
                        while (true) {
                            delay(30_000)
                            value = nowClock()
                        }
                    }
                }
        }
    }
}

/**
 * 门控版「今天」：由 [rememberNowGatedState] 经 [derivedStateOf] 派生 + structural equality，
 * 同日 30 秒心跳不触发调用方重组，仅跨天时更新；后台与隐藏 Tab 不养 30 秒协程。
 */
@Composable
fun rememberTodayGated(nowState: State<LocalDateTime> = rememberNowGatedState()): State<LocalDate> = remember(nowState) { derivedStateOf { nowState.value.toLocalDate() } }
