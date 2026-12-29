package app.goke.ui.screens

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.campus.HotWaterAdapter
import app.goke.core.campus.JxfwAdapter
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.hotwater.HotWaterApiResult
import app.goke.hotwater.HotWaterOrderPage
import app.goke.hotwater.HotWaterShowerRecord
import app.goke.hotwater.HotWaterState
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class AdapterHydrationOffMainThreadTest {
    @get:Rule val rule = createComposeRule()

    private fun mountScreen(
        app: GokeApp,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        val lightSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    content()
                }
            }
        }
    }

    private fun recordingJxfwAdapter(
        delegate: JxfwAdapter,
        onHydrateGrades: () -> Unit = {},
        onHydrateNotices: () -> Unit = {},
    ): JxfwAdapter =
        object : JxfwAdapter by delegate {
            override fun hydrateGrades() {
                onHydrateGrades()
            }

            override fun hydrateNotices() {
                onHydrateNotices()
            }
        }

    private fun recordingHotWaterAdapter(
        delegate: HotWaterAdapter,
        onEnsureHydrated: () -> Unit,
    ): HotWaterAdapter =
        object : HotWaterAdapter by delegate {
            override val state: StateFlow<HotWaterState> = MutableStateFlow(HotWaterState(isBound = true))

            override suspend fun ensureHydrated() {
                onEnsureHydrated()
            }

            override fun cachedShowerRecords(): List<HotWaterShowerRecord> = emptyList()

            override suspend fun fetchOrders(
                all: Boolean,
                pageIndex: Int,
            ): HotWaterApiResult<HotWaterOrderPage> = HotWaterApiResult.Ok(HotWaterOrderPage(orders = emptyList()))
        }

    @Test
    fun gradesScreenHydratesGradesOffMainThread() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val mainThread = Looper.getMainLooper().thread
        val latch = CountDownLatch(1)
        val ranOnMain = AtomicBoolean(true)
        app.setJxfwForTest(
            recordingJxfwAdapter(
                delegate = app.jxfw,
                onHydrateGrades = {
                    ranOnMain.set(Thread.currentThread() === mainThread)
                    latch.countDown()
                },
            ),
        )
        try {
            mountScreen(app) { GradesScreen(onBack = {}) }
            rule.waitForIdle()
            assertTrue("Expected hydrateGrades() to be called", latch.await(5, TimeUnit.SECONDS))
            assertFalse("GradesScreen must not call hydrateGrades() on the main thread", ranOnMain.get())
        } finally {
            app.setJxfwForTest(null)
        }
    }

    @Test
    fun jxfwNoticesScreenHydratesNoticesOffMainThread() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val mainThread = Looper.getMainLooper().thread
        val latch = CountDownLatch(1)
        val ranOnMain = AtomicBoolean(true)
        app.setJxfwForTest(
            recordingJxfwAdapter(
                delegate = app.jxfw,
                onHydrateNotices = {
                    ranOnMain.set(Thread.currentThread() === mainThread)
                    latch.countDown()
                },
            ),
        )
        try {
            mountScreen(app) { JxfwNoticesScreen(onBack = {}) }
            rule.waitForIdle()
            assertTrue("Expected hydrateNotices() to be called", latch.await(5, TimeUnit.SECONDS))
            assertFalse("JxfwNoticesScreen must not call hydrateNotices() on the main thread", ranOnMain.get())
        } finally {
            app.setJxfwForTest(null)
        }
    }

    @Test
    fun examsScreenHydratesGradesOffMainThread() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val mainThread = Looper.getMainLooper().thread
        val latch = CountDownLatch(1)
        val ranOnMain = AtomicBoolean(true)
        app.setJxfwForTest(
            recordingJxfwAdapter(
                delegate = app.jxfw,
                onHydrateGrades = {
                    ranOnMain.set(Thread.currentThread() === mainThread)
                    latch.countDown()
                },
            ),
        )
        try {
            mountScreen(app) { ExamsScreen(onBack = {}) }
            rule.waitForIdle()
            assertTrue("Expected hydrateGrades() to be called", latch.await(5, TimeUnit.SECONDS))
            assertFalse("ExamsScreen must not call hydrateGrades() on the main thread", ranOnMain.get())
        } finally {
            app.setJxfwForTest(null)
        }
    }

    @Test
    fun widgetsScreenHydratesGradesOffMainThread() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val mainThread = Looper.getMainLooper().thread
        val latch = CountDownLatch(1)
        val ranOnMain = AtomicBoolean(true)
        app.setJxfwForTest(
            recordingJxfwAdapter(
                delegate = app.jxfw,
                onHydrateGrades = {
                    ranOnMain.set(Thread.currentThread() === mainThread)
                    latch.countDown()
                },
            ),
        )
        try {
            mountScreen(app) { WidgetsScreen(onBack = {}) }
            rule.waitForIdle()
            assertTrue("Expected hydrateGrades() to be called", latch.await(5, TimeUnit.SECONDS))
            assertFalse("WidgetsScreen must not call hydrateGrades() on the main thread", ranOnMain.get())
        } finally {
            app.setJxfwForTest(null)
        }
    }

    @Test
    fun hotWaterBillsScreenEnsuresHydratedOffMainThread() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val mainThread = Looper.getMainLooper().thread
        val latch = CountDownLatch(1)
        val ranOnMain = AtomicBoolean(true)
        val baseHotWater = app.hotWater
        app.setHotWaterForTest(
            recordingHotWaterAdapter(
                delegate = baseHotWater,
                onEnsureHydrated = {
                    ranOnMain.set(Thread.currentThread() === mainThread)
                    latch.countDown()
                },
            ),
        )
        try {
            mountScreen(app) { HotWaterBillsScreen(onBack = {}) }
            rule.waitForIdle()
            assertTrue("Expected ensureHydrated() to be called", latch.await(5, TimeUnit.SECONDS))
            assertFalse("HotWaterBillsScreen must not call ensureHydrated() on the main thread", ranOnMain.get())
        } finally {
            app.setHotWaterForTest(null)
        }
    }
}
