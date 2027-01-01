package app.goke

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import app.goke.calendar.CalendarSubscriptionStore
import app.goke.calendar.CalendarSyncStore
import app.goke.core.change.Edits
import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.data.McpTokenVault
import app.goke.data.Settings
import app.goke.data.SettingsStore
import app.goke.focus.FocusTimerStore
import app.goke.focus.PersistedFocusTimer
import app.goke.hotwater.HotWaterArrearsWorker
import app.goke.lanweb.LanWebManager
import app.goke.mcp.LocalMcpManager
import app.goke.mcp.McpStore
import app.goke.notify.BootReceiver
import app.goke.notify.Notifications
import app.goke.notify.ParcelSmsReceiver
import app.goke.notify.ReminderScheduler
import app.goke.sync.PeriodicSync
import app.goke.widget.ExamWidgetProvider
import app.goke.widget.TodayWidgetProvider
import app.goke.widget.WidgetKit
import app.goke.widget.WidgetTickReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowApplicationPackageManager
import org.robolectric.shadows.ShadowNotificationManager
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(
    application = SmokeTestApp::class,
    sdk = [35],
    shadows = [
        ColdStartGuardTest.CountingNotificationManagerShadow::class,
        ColdStartGuardTest.CountingPackageManagerShadow::class,
    ],
)
class ColdStartGuardTest {
    private val app: SmokeTestApp get() = ApplicationProvider.getApplicationContext()

    @Implements(NotificationManager::class)
    class CountingNotificationManagerShadow : ShadowNotificationManager() {
        @Implementation
        override fun cancel(
            tag: String?,
            id: Int,
        ) {
            canceledIds.add(id)
            super.cancel(tag, id)
        }

        companion object {
            val canceledIds = CopyOnWriteArrayList<Int>()

            fun reset() {
                canceledIds.clear()
            }
        }
    }

    @Implements(className = "android.app.ApplicationPackageManager")
    class CountingPackageManagerShadow : ShadowApplicationPackageManager() {
        @Implementation
        override fun getComponentEnabledSetting(componentName: ComponentName): Int {
            queriedComponents.add(componentName)
            return super.getComponentEnabledSetting(componentName)
        }

        companion object {
            val queriedComponents = CopyOnWriteArrayList<ComponentName>()

            fun reset() {
                queriedComponents.clear()
            }
        }
    }

    @After
    fun tearDown() {
        CountingNotificationManagerShadow.reset()
        CountingPackageManagerShadow.reset()
    }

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
            am.cancelAll()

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
            am.cancelAll()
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

        awaitAsyncBroadcast {
            shadowOf(AppWidgetManager.getInstance(app))
                .createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
        }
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
            awaitAsyncBroadcast {
                shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
            }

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
            am.cancelAll()

            BootReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
            assertTickScheduled(am, minimumAlarms = 2)
            assertTrue("BootReceiver must reschedule reminder alarms", shadowAm.scheduledAlarms.isNotEmpty())
        }

    @Test
    fun widgetTickReceiverAwaitsRepoReadyOnColdStartAndRefreshesWidgets(): Unit =
        runBlocking {
            app.repo.load()
            val shadowMgr = shadowOf(AppWidgetManager.getInstance(app))
            awaitAsyncBroadcast {
                shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
            }

            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            am.cancelAll()

            // Simulate cold start where repo.ready is initially false
            val readyField =
                app.repo.javaClass
                    .getDeclaredField("_ready")
                    .apply { isAccessible = true }

            @Suppress("UNCHECKED_CAST")
            val readyFlow = readyField.get(app.repo) as MutableStateFlow<Boolean>
            readyFlow.value = false

            awaitAsyncBroadcast(receiverClass = WidgetTickReceiver::class.java) {
                WidgetTickReceiver().onReceive(app, Intent(WidgetTickReceiver.ACTION_TICK))
                Thread.sleep(80)
                assertTrue("Tick must wait for repo.ready before refreshing", shadowAm.scheduledAlarms.isEmpty())

                // Once repo becomes ready, WidgetTickReceiver refreshes widgets and schedules next tick
                readyFlow.value = true
                assertTickScheduled(am)
            }
        }

    @Test
    fun backgroundColdStartDefersNonCoreManagersUntilAccessed() {
        assertFalse(app.uiActive.value)
        waitUntil { app.repo.ready.value }
        waitElapsed(950L)

        val deferredManagers =
            listOf(
                "portalChecker",
                "parcelRules",
                "secrets",
                "reminders",
                "advanced",
                "mcp",
                "lanWeb",
                "focusTimer",
                "focusAmbientAudio",
                "calendarSync",
                "calendarSubscriptions",
                "webDavSync",
                "jxfw",
                "tzcs",
                "hotWater",
                "hotWaterBillsCache",
                "workStudy",
                "erke",
                "repair",
                "workStudySync",
                "timetableShare",
                "updateChecker",
                "feedback",
            )
        for (name in deferredManagers) {
            assertFalse(
                "Cold background wakeup must not eagerly instantiate $name",
                app.isManagerInitializedForTest(name),
            )
        }

        // Accessing one manager initializes only that dependency on demand
        app.updateChecker
        assertTrue(app.isManagerInitializedForTest("updateChecker"))
        assertFalse(app.isManagerInitializedForTest("mcp"))
        assertFalse(app.isManagerInitializedForTest("lanWeb"))
        assertFalse(app.isManagerInitializedForTest("jxfw"))
    }

    @Test
    fun backgroundColdStartSkipsInitialDebouncedSideEffectsAndReactsToRealCommit(): Unit =
        runBlocking {
            assertFalse(app.uiActive.value)
            waitUntil { app.repo.ready.value }

            val shadowMgr = shadowOf(AppWidgetManager.getInstance(app))
            awaitAsyncBroadcast {
                shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
            }
            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val shadowAm = shadowOf(am)
            am.cancelAll()
            WidgetKit.clearPersistedSignature(app)

            // Wait past the 800ms debounce window with uiActive == false
            waitElapsed(1_050L)
            assertFalse(
                "Cold background start must not instantiate reminders during initial 800ms sweep",
                app.isManagerInitializedForTest("reminders"),
            )
            assertTrue(
                "Cold background start must not schedule reminder/widget alarms on initial baseline",
                shadowAm.scheduledAlarms.isEmpty(),
            )
            assertFalse(
                "Cold background start must not persist a widget refresh signature on initial baseline",
                WidgetKit.planRefresh(app, null, app.repo.snapshot.value, null, app.settings.value).isEmpty,
            )

            // A real repository commit in background still triggers reminders and widgets
            val task =
                Task(
                    id = "bg-commit-task",
                    title = "Background mutation reminder",
                    due = LocalDateTime.of(LocalDate.now().plusDays(1), LocalTime.of(10, 0)),
                    remindMinutes = 15,
                )
            app.repo.commit(Edits.save(app.repo.snapshot.value, task, "bg-test", System.currentTimeMillis()))

            // Advance MainLooper past the 800ms debounce window so the collector fires
            waitElapsed(1_050L)
            waitUntil(timeoutMs = 5_000L) {
                app.isManagerInitializedForTest("reminders") && shadowAm.scheduledAlarms.isNotEmpty()
            }
            assertTrue(shadowAm.scheduledAlarms.isNotEmpty())
        }

    @Test
    fun examMigrationFlagPersistsAfterColdStart() {
        waitUntil { app.repo.ready.value && app.settings.value.examTasksMigrated }
        assertTrue(app.settings.value.examTasksMigrated)
        assertTrue(SettingsStore(app).value.examTasksMigrated)
    }

    @Test
    fun widgetTickWithoutExamWidgetLeavesJxfwUninitializedAndExamWidgetHydratesJxfw() {
        assertFalse(app.uiActive.value)
        waitUntil { app.repo.ready.value }

        val shadowMgr = shadowOf(AppWidgetManager.getInstance(app))
        awaitAsyncBroadcast(receiverClass = TodayWidgetProvider::class.java) {
            shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
        }

        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancelAll()
        awaitAsyncBroadcast(receiverClass = WidgetTickReceiver::class.java) {
            WidgetTickReceiver().onReceive(app, Intent(WidgetTickReceiver.ACTION_TICK))
        }
        assertTickScheduled(am)

        val snap = app.repo.snapshot.value
        val st = app.settings.value
        WidgetKit.planRefresh(app, null, snap, null, st)
        WidgetKit.syncTickAlarm(app, snap, st)
        WidgetKit.refreshAffectedWidgets(app, snap, snap, st)

        assertFalse(
            "WidgetTickReceiver and WidgetKit without ExamWidgetProvider must leave jxfw uninitialized",
            app.isManagerInitializedForTest("jxfw"),
        )

        // Installing an ExamWidgetProvider still hydrates jxfw on demand
        awaitAsyncBroadcast(receiverClass = ExamWidgetProvider::class.java) {
            shadowMgr.createWidget(ExamWidgetProvider::class.java, R.layout.widget_exam_wide)
        }
        assertTrue(
            "ExamWidgetProvider must hydrate jxfw when installed",
            app.isManagerInitializedForTest("jxfw"),
        )
    }

    @Test
    fun headlessColdStartSkipsQuickAddCancelAndSmsReceiverQueryAndRuntimeTogglesWork() {
        assertFalse(app.uiActive.value)
        waitUntil { app.repo.ready.value }
        waitElapsed(200L)

        assertFalse(app.settings.value.quickAddNotif)
        assertFalse(app.settings.value.smsCaptureEnabled)
        assertTrue(
            "Headless cold start with default quickAddNotif=false must not call NotificationManagerCompat.cancel",
            CountingNotificationManagerShadow.canceledIds.isEmpty(),
        )
        val gokeQueried =
            CountingPackageManagerShadow.queriedComponents.filter {
                it.className.startsWith("app.goke.")
            }
        assertTrue(
            "Headless cold start with default smsCaptureEnabled=false must not query PackageManager.getComponentEnabledSetting, but queried: $gokeQueried",
            gokeQueried.isEmpty(),
        )

        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val nm = app.getSystemService(NotificationManager::class.java)
        app.settings.update { it.copy(quickAddNotif = true) }
        waitUntil { shadowOf(nm).getNotification(Notifications.NOTIFY_QUICK_ID) != null }

        app.settings.update { it.copy(quickAddNotif = false) }
        waitUntil { Notifications.NOTIFY_QUICK_ID in CountingNotificationManagerShadow.canceledIds }
        assertNull(shadowOf(nm).getNotification(Notifications.NOTIFY_QUICK_ID))

        val receiverComponent = ComponentName(app, ParcelSmsReceiver::class.java)
        app.settings.update { it.copy(parcelEnabled = true) }
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        assertTrue(
            "Runtime smsCaptureEnabled toggle must call ParcelSmsReceiver.syncEnabled",
            receiverComponent in CountingPackageManagerShadow.queriedComponents,
        )

        app.settings.update { it.copy(parcelEnabled = false) }
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
    }

    @Test
    fun backgroundRepoCommitSkipsCalendarSyncWhenDisabledAndTriggersWhenEnabledOrLinked(): Unit =
        runBlocking {
            assertFalse(app.uiActive.value)
            waitUntil { app.repo.ready.value }

            val helperPrefs = "calendar_sync_guard_helper_test"
            assertFalse(CalendarSyncStore.shouldSyncOnLocalChange(app, helperPrefs))
            app.getSharedPreferences(helperPrefs, Context.MODE_PRIVATE).edit(commit = true) {
                putString("course_links", "[]")
            }
            assertFalse(CalendarSyncStore.shouldSyncOnLocalChange(app, helperPrefs))
            app.getSharedPreferences(helperPrefs, Context.MODE_PRIVATE).edit(commit = true) {
                putBoolean("enabled", true)
            }
            assertTrue(CalendarSyncStore.shouldSyncOnLocalChange(app, helperPrefs))

            assertFalse(CalendarSyncStore.shouldSyncOnLocalChange(app))
            val firstTask = Task(id = "cal-guard-1", title = "Disabled calendar sync write")
            app.repo.commit(Edits.save(app.repo.snapshot.value, firstTask, "test", System.currentTimeMillis()))
            waitElapsed(200L)
            assertFalse(
                "Background repo.commit with calendar sync disabled and no course links must leave calendarSync uninitialized",
                app.isManagerInitializedForTest("calendarSync"),
            )

            // Persisted course_links with enabled=false must still wake calendarSync on local writes
            app.getSharedPreferences(CalendarSyncStore.DEFAULT_PREFS_NAME, Context.MODE_PRIVATE).edit(commit = true) {
                putString("course_links", "[{\"courseId\":\"c-1\"}]")
            }
            assertTrue(CalendarSyncStore.shouldSyncOnLocalChange(app))

            val secondTask = Task(id = "cal-guard-2", title = "Linked calendar sync write")
            app.repo.commit(Edits.save(app.repo.snapshot.value, secondTask, "test", System.currentTimeMillis()))
            waitUntil { app.isManagerInitializedForTest("calendarSync") }
            assertTrue(app.isManagerInitializedForTest("calendarSync"))
        }

    @Test
    fun bootReceiverWithoutActiveFocusTimerLeavesFocusManagersUninitialized() {
        assertFalse(app.uiActive.value)
        waitUntil { app.repo.ready.value }
        assertFalse(FocusTimerStore.hasActive(app))

        val shadowMgr = shadowOf(AppWidgetManager.getInstance(app))
        awaitAsyncBroadcast {
            shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
        }
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val actions =
            listOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
            )
        for (action in actions) {
            am.cancelAll()
            BootReceiver().onReceive(app, Intent(action))
            assertTickScheduled(am)
            assertFalse(
                "BootReceiver($action) without active focus timer must leave focusTimer uninitialized",
                app.isManagerInitializedForTest("focusTimer"),
            )
            assertFalse(
                "BootReceiver($action) without active focus timer must leave focusAmbientAudio uninitialized",
                app.isManagerInitializedForTest("focusAmbientAudio"),
            )
        }

        // With an active focus timer persisted, BootReceiver still restores focusTimer
        FocusTimerStore(app).save(
            PersistedFocusTimer(
                taskId = "focus-boot-task",
                startedAtMs = System.currentTimeMillis(),
                taskTitle = "Active focus",
            ),
        )
        assertTrue(FocusTimerStore.hasActive(app))
        BootReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        waitUntil { app.isManagerInitializedForTest("focusTimer") }
        assertTrue(app.isManagerInitializedForTest("focusTimer"))
    }

    @Test
    fun foregroundColdStartLeavesUnusedCampusAdaptersAndOptionalSubsystemsUninitialized() {
        assertFalse(app.uiActive.value)
        assertFalse(app.settings.value.parcelEnabled)
        assertFalse(app.settings.value.smsCaptureEnabled)
        assertFalse(CalendarSubscriptionStore.hasPersistedFile(app))

        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        app.uiActive.value = true
        waitUntil { sp.getInt(GokeApp.KEY_SHORTCUTS_VERSION_CODE, -1) == BuildConfig.VERSION_CODE }
        waitElapsed(200L)

        val deferredOnForeground =
            listOf(
                "tzcs",
                "hotWater",
                "workStudy",
                "erke",
                "repair",
                "workStudySync",
                "parcelRules",
                "calendarSubscriptions",
            )
        for (name in deferredOnForeground) {
            assertFalse(
                "Foreground cold start without persisted data or flags must leave $name uninitialized",
                app.isManagerInitializedForTest(name),
            )
        }

        // Enabling parcelEnabled hydrates parcelRules on demand
        app.settings.update { it.copy(parcelEnabled = true) }
        waitUntil { app.isManagerInitializedForTest("parcelRules") }
        assertTrue(app.isManagerInitializedForTest("parcelRules"))

        // Adding a calendar subscription hydrates calendarSubscriptions cleanly on demand
        val store = CalendarSubscriptionStore(app)
        store.saveMetadata(emptyList())
        assertTrue(CalendarSubscriptionStore.hasPersistedFile(app))
        runBlocking { app.calendarSubscriptions.ensureLoaded() }
        assertTrue(app.isManagerInitializedForTest("calendarSubscriptions"))
    }

    private fun waitElapsed(durationMs: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(durationMs))
        val deadline = System.currentTimeMillis() + 100L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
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

    private fun assertTickScheduled(
        am: AlarmManager,
        minimumAlarms: Int = 1,
    ) {
        val shadowAm = shadowOf(am)
        waitUntil {
            val alarms = shadowAm.scheduledAlarms
            alarms.size >= minimumAlarms && alarms.any { it.getType() == AlarmManager.RTC }
        }
        // Only the matching widget tick PendingIntent can cancel this alarm.
        val before = shadowAm.scheduledAlarms
        WidgetKit.cancelTickAlarm(app)
        val removed = before - shadowAm.scheduledAlarms.toSet()
        assertEquals(AlarmManager.RTC, removed.single().getType())
    }

    private fun <T> awaitAsyncBroadcast(
        count: Int = 1,
        receiverClass: Class<out BroadcastReceiver>? = null,
        action: () -> T,
    ): T {
        val latch = CountDownLatch(count)
        WidgetKit.onAsyncBroadcastFinishedForTest = { receiver ->
            if (receiverClass == null || receiverClass.isInstance(receiver)) {
                latch.countDown()
            }
        }
        return try {
            action().also {
                assertTrue("Async widget broadcast did not finish in time", latch.await(5, TimeUnit.SECONDS))
            }
        } finally {
            WidgetKit.onAsyncBroadcastFinishedForTest = null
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
