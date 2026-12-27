package app.goke

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import app.goke.core.change.Edits
import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.data.McpTokenVault
import app.goke.data.Settings
import app.goke.hotwater.HotWaterArrearsWorker
import app.goke.lanweb.LanWebManager
import app.goke.mcp.LocalMcpManager
import app.goke.mcp.McpStore
import app.goke.notify.BootReceiver
import app.goke.notify.ReminderScheduler
import app.goke.sync.PeriodicSync
import app.goke.widget.TodayWidgetProvider
import app.goke.widget.WidgetKit
import app.goke.widget.WidgetTickReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = SmokeTestApp::class, sdk = [35])
class ColdStartGuardTest {
    private val app: SmokeTestApp get() = ApplicationProvider.getApplicationContext()

    private class CountingVault(
        private var stored: String? = null,
    ) : McpTokenVault {
        val reads = AtomicInteger(0)
        val writes = AtomicInteger(0)

        override fun mcpToken(): String? {
            reads.incrementAndGet()
            return stored
        }

        override fun setMcpToken(plain: String) {
            writes.incrementAndGet()
            stored = plain
        }
    }

    @Test
    fun localMcpManagerDefersTokenAndNetworkScanWhenDisabled() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val vault = CountingVault()
            val store = McpStore(app, vault = vault, prefsName = "mcp_lazy_test")
            val lanScans = AtomicInteger(0)

            val manager =
                LocalMcpManager(
                    repo = app.repo,
                    store = store,
                    scope = scope,
                    lanIpProvider = {
                        lanScans.incrementAndGet()
                        "192.168.1.25"
                    },
                )

            // Wait briefly to confirm no background IO coroutine runs on init when disabled
            Thread.sleep(150)
            assertEquals("Disabled MCP must not touch Keystore on init", 0, vault.reads.get())
            assertEquals("Disabled MCP must not write Keystore on init", 0, vault.writes.get())
            assertEquals("Disabled MCP must not scan network interfaces on init", 0, lanScans.get())
            assertEquals("", manager.state.value.token)
            assertNull(manager.state.value.lanIp)

            // Opening MCP settings triggers on-demand initialization
            manager.ensureInitialized()
            waitUntil {
                manager.state.value.token
                    .isNotBlank() && manager.state.value.lanIp == "192.168.1.25"
            }
            assertTrue("ensureInitialized should read/create token", vault.reads.get() > 0)
            assertTrue("ensureInitialized should detect LAN IP", lanScans.get() > 0)
            assertFalse(manager.state.value.running)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun lanWebManagerDoesNotScanNetworkInInit() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val lanScans = AtomicInteger(0)
            val manager =
                LanWebManager(
                    context = app,
                    repo = app.repo,
                    scope = scope,
                    clock = System::currentTimeMillis,
                    lanIpProvider = {
                        lanScans.incrementAndGet()
                        "192.168.1.30"
                    },
                )

            Thread.sleep(150)
            assertEquals("LanWebManager init must not scan network interfaces", 0, lanScans.get())
            assertNull(manager.state.value.lanIp)

            manager.refreshNetwork()
            assertEquals(1, lanScans.get())
            assertEquals("192.168.1.30", manager.state.value.lanIp)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun backgroundColdStartSkipsShortcutsAndForegroundPublishesOncePerVersion() {
        // Fresh process starts with uiActive = false
        assertFalse(app.uiActive.value)
        Thread.sleep(150)
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        assertEquals(-1, sp.getInt(GokeApp.KEY_SHORTCUTS_VERSION_CODE, -1))
        assertTrue(ShortcutManagerCompat.getDynamicShortcuts(app).isEmpty())

        // Entering foreground triggers deferred foreground init and publishes shortcuts
        app.uiActive.value = true
        waitUntil { sp.getInt(GokeApp.KEY_SHORTCUTS_VERSION_CODE, -1) == BuildConfig.VERSION_CODE }
        assertTrue(ShortcutManagerCompat.getDynamicShortcuts(app).isNotEmpty())
        assertEquals(BuildConfig.VERSION_CODE, sp.getInt(GokeApp.KEY_CHANNELS_VERSION_CODE, -1))
        assertTrue(sp.getBoolean(PeriodicSync.KEY_LEGACY_CLOUD_CANCELLED, false))

        // Subsequent call to cancelLegacyCloudSync is guarded by the persisted flag
        assertFalse(PeriodicSync.cancelLegacyCloudSync(app))
    }

    @Test
    fun backgroundColdStartDefersSyncCollectorsUntilForeground() {
        assertFalse(app.uiActive.value)
        Thread.sleep(150)
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        assertFalse(
            "Background cold start must not run calendar WorkManager reconciliation",
            sp.contains(PeriodicSync.KEY_CAL_SYNC_ENABLED),
        )
        assertFalse(
            "Background cold start must not run WebDAV WorkManager reconciliation",
            sp.contains(PeriodicSync.KEY_WEBDAV_SYNC_ENABLED),
        )
        assertFalse(
            "Background cold start must not run hot-water WorkManager reconciliation",
            sp.contains(HotWaterArrearsWorker.KEY_GUARD_ENABLED),
        )

        // Entering foreground starts deferred collectors and persists initial guard states once
        app.uiActive.value = true
        waitUntil {
            sp.contains(PeriodicSync.KEY_CAL_SYNC_ENABLED) &&
                sp.contains(PeriodicSync.KEY_WEBDAV_SYNC_ENABLED) &&
                sp.contains(HotWaterArrearsWorker.KEY_GUARD_ENABLED)
        }
        assertFalse(sp.getBoolean(PeriodicSync.KEY_CAL_SYNC_ENABLED, true))
        assertFalse(sp.getBoolean(PeriodicSync.KEY_WEBDAV_SYNC_ENABLED, true))
        assertFalse(sp.getBoolean(HotWaterArrearsWorker.KEY_GUARD_ENABLED, true))

        // Repeat calls with unchanged disabled state skip WorkManager
        assertFalse(PeriodicSync.followCalendar(app, enabled = false))
        assertFalse(PeriodicSync.followWebDav(app, enabled = false))
        assertFalse(HotWaterArrearsWorker.follow(app, enabled = false))
    }

    @Test
    fun reminderSchedulerSkipsAlarmManagerOnColdStartWhenSignatureMatchesAndReactsToChanges(): Unit =
        runBlocking {
            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            val now = LocalDateTime.of(2026, 9, 14, 8, 0)
            val snap = sampleSnapshot(now.toLocalDate())
            val st = Settings(remindCourse = true, remindTask = true, autoMute = true)
            val bootCount = AtomicInteger(5)

            ReminderScheduler.clearPersistedSignature(app)

            // First cold start: schedules alarms and persists signature
            val first = ReminderScheduler(app, bootCountProvider = { bootCount.get() })
            first.reschedule(snap, st, now)
            assertTrue("First cold start must schedule alarms", shadowAm.scheduledAlarms.isNotEmpty())

            // Clear scheduled alarms to detect whether a second cold start touches AlarmManager
            clearAlarms(am)

            // Second cold start with unchanged data/settings/bootCount/timezone: skips AlarmManager completely
            val second = ReminderScheduler(app, bootCountProvider = { bootCount.get() })
            second.reschedule(snap, st, now)
            assertTrue("Second cold start with unchanged signature must skip AlarmManager", shadowAm.scheduledAlarms.isEmpty())

            // Incrementing bootCount simulates a device reboot -> forces full reschedule
            bootCount.incrementAndGet()
            val afterReboot = ReminderScheduler(app, bootCountProvider = { bootCount.get() })
            afterReboot.reschedule(snap, st, now)
            assertTrue("Boot count change must force alarm rescheduling", shadowAm.scheduledAlarms.isNotEmpty())

            // Changing timezone also forces reschedule
            clearAlarms(am)
            val originalTz = TimeZone.getDefault()
            try {
                TimeZone.setDefault(TimeZone.getTimeZone(if (originalTz.id == "UTC") "Asia/Shanghai" else "UTC"))
                val afterTz = ReminderScheduler(app, bootCountProvider = { bootCount.get() })
                afterTz.reschedule(snap, st, now)
                assertTrue("Timezone change must force alarm rescheduling", shadowAm.scheduledAlarms.isNotEmpty())
            } finally {
                TimeZone.setDefault(originalTz)
            }
        }

    @Test
    fun widgetKitSkipsColdStartRefreshWhenPersistedSignatureMatches() {
        val now = LocalDateTime.of(2026, 9, 14, 8, 0)
        val snap = sampleSnapshot(now.toLocalDate())
        val st = Settings()

        WidgetKit.clearPersistedSignature(app)

        // First cold start: no persisted signature -> full refresh plan
        val firstPlan = WidgetKit.planRefresh(app, null, snap, null, st, now, bootCount = 3)
        assertEquals(WidgetKit.WidgetTarget.entries.toSet(), firstPlan.targets)
        assertTrue(firstPlan.rescheduleTick)

        // Applying refresh plan persists the signature
        WidgetKit.applyRefreshPlan(app, firstPlan, snap, st, now)

        // Second cold start with unchanged snapshot/settings/bootCount/date -> empty plan
        val secondPlan = WidgetKit.planRefresh(app, null, snap, null, st, now)
        assertTrue("Second cold start with matching persisted signature must return empty plan", secondPlan.isEmpty)

        // Changing data invalidates the cold-start signature
        val mutatedSnap = snap.put(Task(id = "t-new", title = "New task"))
        val mutatedPlan = WidgetKit.planRefresh(app, null, mutatedSnap, null, st, now)
        assertFalse(mutatedPlan.isEmpty)

        // Changing bootCount invalidates the cold-start signature
        val rebootPlan = WidgetKit.planRefresh(app, null, snap, null, st, now, bootCount = 999)
        assertFalse(rebootPlan.isEmpty)

        // Clearing persisted signature forces full refresh
        WidgetKit.clearPersistedSignature(app)
        val clearedPlan = WidgetKit.planRefresh(app, null, snap, null, st, now)
        assertEquals(WidgetKit.WidgetTarget.entries.toSet(), clearedPlan.targets)
    }

    @Test
    fun bootReceiverClearsSignaturesAndReschedulesAlarmsAndWidgets(): Unit =
        runBlocking {
            app.repo.load()
            val today = LocalDate.now()
            val snap0 = app.repo.snapshot.value
            val task =
                Task(
                    id = "boot-test-task",
                    title = "Boot reminder",
                    due = LocalDateTime.of(today.plusDays(1), LocalTime.of(10, 0)),
                    remindMinutes = 15,
                )
            app.repo.commit(Edits.save(snap0, task, "test", System.currentTimeMillis()))

            val shadowMgr = shadowOf(AppWidgetManager.getInstance(app))
            shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)

            val snap = app.repo.snapshot.value
            val st = app.settings.value
            app.reminders.reschedule(snap, st)
            WidgetKit.applyRefreshPlan(
                app,
                WidgetKit.WidgetRefreshPlan(WidgetKit.WidgetTarget.entries.toSet(), rescheduleTick = true),
                snap,
                st,
            )

            // Confirm signatures are persisted before boot broadcast
            assertTrue(
                WidgetKit
                    .planRefresh(app, null, snap, null, st)
                    .isEmpty,
            )

            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            clearAlarms(am)

            BootReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
            waitUntil {
                val alarms = shadowAm.scheduledAlarms
                alarms.any { shadowOf(it.operation).savedIntent.action == WidgetTickReceiver.ACTION_TICK } &&
                    alarms.size >= 2
            }

            // Verify both reminder alarms and widget tick alarm were rescheduled
            val hasTickAlarm =
                shadowAm.scheduledAlarms.any {
                    shadowOf(it.operation).savedIntent.action == WidgetTickReceiver.ACTION_TICK
                }
            assertTrue("BootReceiver must reschedule widget tick alarm", hasTickAlarm)
            assertTrue("BootReceiver must reschedule reminder alarms", shadowAm.scheduledAlarms.size >= 2)
        }

    @Test
    fun widgetTickReceiverAwaitsRepoReadyOnColdStartAndRefreshesWidgets(): Unit =
        runBlocking {
            app.repo.load()
            val shadowMgr = shadowOf(AppWidgetManager.getInstance(app))
            shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)

            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            clearAlarms(am)

            // Simulate cold start where repo.ready is initially false
            val readyField =
                app.repo.javaClass
                    .getDeclaredField("_ready")
                    .apply { isAccessible = true }

            @Suppress("UNCHECKED_CAST")
            val readyFlow = readyField.get(app.repo) as MutableStateFlow<Boolean>
            readyFlow.value = false

            WidgetTickReceiver().onReceive(app, Intent(WidgetTickReceiver.ACTION_TICK))
            Thread.sleep(80)
            assertTrue("Tick must wait for repo.ready before refreshing", shadowAm.scheduledAlarms.isEmpty())

            // Once repo becomes ready, WidgetTickReceiver refreshes widgets and schedules next tick
            readyFlow.value = true
            waitUntil {
                shadowAm.scheduledAlarms.any {
                    shadowOf(it.operation).savedIntent.action == WidgetTickReceiver.ACTION_TICK
                }
            }
        }

    private fun sampleSnapshot(today: LocalDate): Snapshot {
        val sem =
            Semester(
                id = "sem-1",
                name = "2026 Fall",
                week1Monday = today.with(java.time.DayOfWeek.MONDAY),
                totalWeeks = 18,
                isCurrent = true,
            )
        val course =
            Course(
                id = "c-1",
                semesterId = sem.id,
                name = "Algorithms",
                dayOfWeek = today.dayOfWeek.value,
                startPeriod = 3,
                endPeriod = 4,
                startTime = LocalTime.of(10, 0),
                endTime = LocalTime.of(11, 40),
                weeks = setOf(1, 2),
                remindMinutes = 15,
            )
        return Snapshot(
            semesters = listOf(sem),
            courses = listOf(course),
        )
    }

    private fun clearAlarms(am: AlarmManager) {
        val shadowAm = shadowOf(am)
        shadowAm.scheduledAlarms.toList().forEach { alarm ->
            @Suppress("DEPRECATION")
            alarm.operation?.let(am::cancel)
        }
    }

    private fun waitUntil(
        timeoutMs: Long = 5_000L,
        predicate: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Condition not met within ${timeoutMs}ms", predicate())
    }
}
