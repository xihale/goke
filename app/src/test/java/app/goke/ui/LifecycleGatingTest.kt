package app.goke.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.data.Settings
import app.goke.ui.screens.LanWebScreen
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * 验证 Activity 生命周期门控（RESUMED -> CREATED -> STARTED）：
 * 1. `rememberNowGatedState()` 与 `rememberTodayGated()` 在 CREATED 下停止 30 秒轮询，回到 STARTED 立即校准；
 * 2. `liveSnapshot()` 在 CREATED 下暂停快照收集，回到 STARTED 立即反映最新状态；
 * 3. `LanWebScreen` 的 1 秒倒计时循环在 CREATED 下暂停，回到 STARTED 立即刷新剩余倒计时；
 * 4. 宿主生命周期降到 CREATED 时，与 `GokeRoot` 一致的 `LocalTabVisible` 状态立即变为 false。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi", application = SmokeTestApp::class)
class LifecycleGatingTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun rememberNowGatedStateAndTodayGatedPauseInCreatedAndRefreshOnStarted() {
        val baseDate = LocalDate.of(2026, 9, 7)
        val fakeClock = AtomicReference(LocalDateTime.of(baseDate, LocalTime.of(23, 59, 15)))
        val clockReads = AtomicInteger(0)
        var observedNow: LocalDateTime? = null
        var observedToday: LocalDate? = null

        rule.setContent {
            val visibleState = remember { mutableStateOf(true) }
            CompositionLocalProvider(
                LocalTabVisible provides visibleState,
                LocalNowClock provides {
                    clockReads.incrementAndGet()
                    fakeClock.get()
                },
            ) {
                val nowState = rememberNowGatedState()
                val now by nowState
                val today by rememberTodayGated(nowState)
                observedNow = now
                observedToday = today
                Text("now:$now today:$today")
            }
        }
        rule.waitForIdle()
        assertEquals(LocalDateTime.of(baseDate, LocalTime.of(23, 59, 15)), observedNow)
        assertEquals(baseDate, observedToday)

        // 前台 RESUMED：30 秒心跳正常推进
        val nextTick = LocalDateTime.of(baseDate, LocalTime.of(23, 59, 45))
        fakeClock.set(nextTick)
        rule.mainClock.advanceTimeBy(30_000L)
        rule.waitForIdle()
        assertEquals(nextTick, observedNow)
        assertEquals(baseDate, observedToday)

        // 退到后台 CREATED：停止 30 秒心跳，不再读时钟或推进状态
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.waitForIdle()
        val readsAtStop = clockReads.get()

        val afterMidnight = LocalDateTime.of(baseDate.plusDays(1), LocalTime.of(0, 0, 30))
        fakeClock.set(afterMidnight)
        rule.mainClock.advanceTimeBy(90_000L)
        rule.waitForIdle()

        assertEquals("No 30s timer ticks should execute while CREATED", readsAtStop, clockReads.get())
        assertEquals("observedNow must not advance while CREATED", nextTick, observedNow)
        assertEquals("observedToday must not advance while CREATED", baseDate, observedToday)

        // 回到前台 STARTED：跨午夜与 30 秒边界后首帧立即校准
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.waitForIdle()

        assertTrue("Clock should be read immediately on STARTED", clockReads.get() > readsAtStop)
        assertEquals("observedNow must catch up immediately on STARTED", afterMidnight, observedNow)
        assertEquals("observedToday must roll over immediately on STARTED", baseDate.plusDays(1), observedToday)
    }

    @Test
    fun liveSnapshotPausesInCreatedAndRefreshesOnStarted() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }

        val visibleState = mutableStateOf(true)
        var observedTaskIds: Set<String> = emptySet()

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalTabVisible provides visibleState,
            ) {
                val snap = liveSnapshot()
                observedTaskIds = snap.tasks.map { it.id }.toSet()
                Text("tasks:${snap.tasks.size}")
            }
        }
        rule.waitForIdle()

        val taskId = "lifecycle-gated-task-${System.currentTimeMillis()}"
        assertFalse(taskId in observedTaskIds)

        // 退到后台 CREATED 后仓库写入新任务，UI 快照不得更新
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.waitForIdle()

        val ts = System.currentTimeMillis()
        runBlocking {
            app.repo.commit(
                ChangeSet(
                    "cs-$taskId",
                    "lifecycle-test",
                    Source.MANUAL,
                    ts,
                    listOf(Change.Add(Task(id = taskId, title = "后台写入任务", updatedAt = ts))),
                ),
            )
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        assertFalse("liveSnapshot must pause collection while CREATED", taskId in observedTaskIds)

        // 回到前台 STARTED 后立即收到最新快照
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.waitForIdle()
        assertTrue("liveSnapshot must immediately catch up on STARTED", taskId in observedTaskIds)
    }

    @Test
    fun lanWebCountdownPausesInCreatedAndCatchesUpOnStarted() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }

        app.lanWeb.start()
        try {
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline) {
                val st = app.lanWeb.state.value
                if (st.running && st.expiresAtMs != null) break
                Thread.sleep(20)
            }
            val expiresAtMs = requireNotNull(app.lanWeb.state.value.expiresAtMs) { "LanWeb failed to start" }
            val fakeWallClock = AtomicLong(expiresAtMs - 120_000L)
            val clockReads = AtomicInteger(0)

            rule.setContent {
                val nav = rememberNav()
                val scope = rememberCoroutineScope()
                val actions = remember { Actions(app, scope, nav) }
                GokeTheme(settings = Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalActions provides actions,
                        LocalNav provides nav,
                        LocalWallClockMs provides {
                            clockReads.incrementAndGet()
                            fakeWallClock.get()
                        },
                    ) {
                        LanWebScreen(onBack = {})
                    }
                }
            }
            rule.waitForIdle()

            // 前台 RESUMED：1 秒心跳正常推进
            fakeWallClock.addAndGet(1_000L)
            rule.mainClock.advanceTimeBy(1_000L)
            rule.waitForIdle()
            val expectedBeforeStop = app.getString(R.string.lan_web_idle_countdown, 1, 59)
            assertTrue(
                "Expected countdown 01:59 before stop",
                rule
                    .onAllNodes(
                        androidx.compose.ui.test
                            .hasText(expectedBeforeStop),
                    ).fetchSemanticsNodes()
                    .isNotEmpty(),
            )

            // 退到后台 CREATED：1 秒倒计时循环必须停止
            rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            rule.waitForIdle()
            val readsAtStop = clockReads.get()

            fakeWallClock.addAndGet(45_000L)
            rule.mainClock.advanceTimeBy(45_000L)
            rule.waitForIdle()
            assertEquals("No 1s LanWeb timer ticks should execute while CREATED", readsAtStop, clockReads.get())

            // 回到前台 STARTED：立即读时钟刷新（无需等待 1 秒延迟）
            rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            rule.waitForIdle()
            assertTrue("Wall clock should be read immediately on STARTED", clockReads.get() > readsAtStop)

            // 恢复到 RESUMED 以查询 Compose 语义树，确认首帧已展示更新后的剩余 01:14
            rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            rule.waitForIdle()
            val expectedAfterStart = app.getString(R.string.lan_web_idle_countdown, 1, 14)
            assertTrue(
                "Expected countdown 01:14 immediately on return to foreground",
                rule
                    .onAllNodes(
                        androidx.compose.ui.test
                            .hasText(expectedAfterStart),
                    ).fetchSemanticsNodes()
                    .isNotEmpty(),
            )
        } finally {
            app.lanWeb.stop()
            val stopDeadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < stopDeadline && app.lanWeb.state.value.running) {
                Thread.sleep(20)
            }
        }
    }

    @Test
    fun gokeRootLocalTabVisibleTracksLifecycleStarted() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }

        var lifecycleStarted = false
        rule.setContent {
            val lifecycleOwner = LocalLifecycleOwner.current
            val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
            lifecycleStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
            Text("started:$lifecycleStarted")
        }
        rule.waitForIdle()
        assertTrue(lifecycleStarted)

        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.waitForIdle()
        assertFalse("Lifecycle state must drop below STARTED on CREATED", lifecycleStarted)

        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.waitForIdle()
        assertTrue("Lifecycle state must return to STARTED", lifecycleStarted)
    }

    @Test
    fun settingsStatePausesInCreatedAndRefreshesOnStarted() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }
        val initialShowTeacher = app.settings.value.showTeacher

        val visibleState = mutableStateOf(true)
        var observedShowTeacher = initialShowTeacher
        val recompositions = AtomicInteger(0)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalTabVisible provides visibleState,
            ) {
                val st = settingsState()
                recompositions.incrementAndGet()
                observedShowTeacher = st.showTeacher
                Text("showTeacher:${st.showTeacher}")
            }
        }
        rule.waitForIdle()
        assertEquals(initialShowTeacher, observedShowTeacher)

        try {
            // 退到后台 CREATED 后更新设置，不得触发重组或刷新状态
            rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            rule.waitForIdle()
            val countAtStop = recompositions.get()

            app.settings.update { it.copy(showTeacher = !initialShowTeacher) }
            rule.mainClock.advanceTimeBy(1_000L)
            rule.waitForIdle()

            assertEquals("settingsState must not recompose while CREATED", countAtStop, recompositions.get())
            assertEquals("settingsState must pause collection while CREATED", initialShowTeacher, observedShowTeacher)

            // 回到前台 STARTED 后立即收到最新设置
            rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            rule.waitForIdle()

            assertTrue("settingsState must recompose on STARTED after offscreen change", recompositions.get() > countAtStop)
            assertEquals("settingsState must immediately catch up on STARTED", !initialShowTeacher, observedShowTeacher)
        } finally {
            app.settings.update { it.copy(showTeacher = initialShowTeacher) }
        }
    }

    @Test
    fun settingsStateSkipsHiddenTabRecompositionsAndCatchesUpWhenVisible() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.load() }
        val initialShowTeacher = app.settings.value.showTeacher

        val visibleState = mutableStateOf(true)
        var observedShowTeacher = initialShowTeacher
        val recompositions = AtomicInteger(0)

        rule.setContent {
            CompositionLocalProvider(
                LocalApp provides app,
                LocalTabVisible provides visibleState,
            ) {
                val st = settingsState()
                recompositions.incrementAndGet()
                observedShowTeacher = st.showTeacher
                Text("showTeacher:${st.showTeacher}")
            }
        }
        rule.waitForIdle()
        assertEquals(initialShowTeacher, observedShowTeacher)

        try {
            visibleState.value = false
            rule.waitForIdle()
            val countAtHide = recompositions.get()

            app.settings.update { it.copy(showTeacher = !initialShowTeacher) }
            rule.mainClock.advanceTimeBy(1_000L)
            rule.waitForIdle()

            assertEquals("Hidden tab must trigger zero recompositions on settings change", countAtHide, recompositions.get())
            assertEquals("Hidden tab must not apply settings while invisible", initialShowTeacher, observedShowTeacher)

            visibleState.value = true
            rule.waitForIdle()

            assertTrue("Visible tab should recompose with updated settings", recompositions.get() > countAtHide)
            assertEquals("Visible tab must apply updated settings immediately", !initialShowTeacher, observedShowTeacher)
        } finally {
            app.settings.update { it.copy(showTeacher = initialShowTeacher) }
        }
    }
}
