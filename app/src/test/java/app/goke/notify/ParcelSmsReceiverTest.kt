package app.goke.notify

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowApplicationPackageManager
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = SmokeTestApp::class,
    shadows = [ParcelSmsReceiverTest.CountingPackageManagerShadow::class],
)
class ParcelSmsReceiverTest {
    private val app: GokeApp get() = ApplicationProvider.getApplicationContext()
    private val receiverComponent: ComponentName
        get() = ComponentName(app, ParcelSmsReceiver::class.java)

    data class SetEnabledCall(
        val componentName: ComponentName,
        val newState: Int,
        val flags: Int,
    )

    @Implements(className = "android.app.ApplicationPackageManager")
    class CountingPackageManagerShadow : ShadowApplicationPackageManager() {
        @Implementation
        override fun setComponentEnabledSetting(
            componentName: ComponentName,
            newState: Int,
            flags: Int,
        ) {
            calls.add(SetEnabledCall(componentName, newState, flags))
            super.setComponentEnabledSetting(componentName, newState, flags)
        }

        companion object {
            val calls = CopyOnWriteArrayList<SetEnabledCall>()

            fun reset() {
                calls.clear()
            }

            fun callsFor(component: ComponentName): List<SetEnabledCall> = calls.filter { it.componentName == component }
        }
    }

    @Before
    fun setUp() {
        runBlocking {
            app.repo.ready.first { it }
        }
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        CountingPackageManagerShadow.reset()
    }

    @Test
    fun manifestDeclaresParcelSmsReceiverDisabledByDefault() {
        val info =
            app.packageManager.getReceiverInfo(
                receiverComponent,
                PackageManager.MATCH_DISABLED_COMPONENTS,
            )
        assertFalse("ParcelSmsReceiver must be disabled by default in AndroidManifest.xml", info.enabled)
    }

    @Test
    fun syncEnabledTransitionsStateWithDontKillAppAndSkipsIdempotentCalls() {
        app.packageManager.setComponentEnabledSetting(
            receiverComponent,
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )
        CountingPackageManagerShadow.reset()

        ParcelSmsReceiver.syncEnabled(app, enabled = false)
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            app.packageManager.getComponentEnabledSetting(receiverComponent),
        )
        assertEquals(1, CountingPackageManagerShadow.callsFor(receiverComponent).size)
        assertEquals(
            SetEnabledCall(
                receiverComponent,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            ),
            CountingPackageManagerShadow.callsFor(receiverComponent).last(),
        )

        // Idempotent disable is a no-op
        ParcelSmsReceiver.syncEnabled(app, enabled = false)
        assertEquals(1, CountingPackageManagerShadow.callsFor(receiverComponent).size)

        // Transition to enabled
        ParcelSmsReceiver.syncEnabled(app, enabled = true)
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            app.packageManager.getComponentEnabledSetting(receiverComponent),
        )
        assertEquals(2, CountingPackageManagerShadow.callsFor(receiverComponent).size)
        assertEquals(
            SetEnabledCall(
                receiverComponent,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            ),
            CountingPackageManagerShadow.callsFor(receiverComponent).last(),
        )

        // Idempotent enable is a no-op
        ParcelSmsReceiver.syncEnabled(app, enabled = true)
        assertEquals(2, CountingPackageManagerShadow.callsFor(receiverComponent).size)

        // Transition back to disabled
        ParcelSmsReceiver.syncEnabled(app, enabled = false)
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            app.packageManager.getComponentEnabledSetting(receiverComponent),
        )
        assertEquals(3, CountingPackageManagerShadow.callsFor(receiverComponent).size)
        assertEquals(
            SetEnabledCall(
                receiverComponent,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            ),
            CountingPackageManagerShadow.callsFor(receiverComponent).last(),
        )
    }

    @Test
    fun settingsFlowTogglesReceiverForParcelAndShowSmsFlags() {
        // Enable parcelEnabled -> enabled
        app.settings.update { it.copy(parcelEnabled = true, showSmsEnabled = false) }
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }

        // Enable showSmsEnabled as well -> remains enabled
        app.settings.update { it.copy(showSmsEnabled = true) }
        Thread.sleep(50)
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            app.packageManager.getComponentEnabledSetting(receiverComponent),
        )

        // Disable parcelEnabled while showSmsEnabled is still true -> remains enabled
        app.settings.update { it.copy(parcelEnabled = false) }
        Thread.sleep(50)
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            app.packageManager.getComponentEnabledSetting(receiverComponent),
        )

        // Disable showSmsEnabled too -> disabled
        app.settings.update { it.copy(showSmsEnabled = false) }
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }

        // Enable showSmsEnabled alone -> enabled
        app.settings.update { it.copy(showSmsEnabled = true) }
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }

        // Disable showSmsEnabled -> disabled
        app.settings.update { it.copy(showSmsEnabled = false) }
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
    }

    @Test
    fun foregroundSyncReconcilesReceiverStateWhenOutOfSync() {
        app.settings.update { it.copy(parcelEnabled = true) }
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }

        // Simulate default/disabled state after an upgrade before foreground resume
        app.packageManager.setComponentEnabledSetting(
            receiverComponent,
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            app.packageManager.getComponentEnabledSetting(receiverComponent),
        )

        app.uiActive.value = true
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }

        // Now verify foreground sync also disables when settings are off but component drifted to enabled
        app.uiActive.value = false
        app.settings.update { it.copy(parcelEnabled = false, showSmsEnabled = false) }
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }

        app.packageManager.setComponentEnabledSetting(
            receiverComponent,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        app.uiActive.value = true
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
    }

    @Test
    fun bootReceiverReenablesReceiverOnPackageReplacedWhenSmsCaptureEnabled() {
        app.settings.update { it.copy(parcelEnabled = true) }
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }

        // Simulate manifest default (disabled) immediately after app upgrade
        app.packageManager.setComponentEnabledSetting(
            receiverComponent,
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )

        BootReceiver().onReceive(app, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
    }

    @Test
    fun bootReceiverDisablesReceiverOnPackageReplacedWhenSmsCaptureDisabled() {
        app.settings.update { it.copy(parcelEnabled = false, showSmsEnabled = false) }
        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }

        app.packageManager.setComponentEnabledSetting(
            receiverComponent,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )

        BootReceiver().onReceive(app, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        waitUntil {
            app.packageManager.getComponentEnabledSetting(receiverComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
    }

    private fun waitUntil(
        timeoutMs: Long = 3_000L,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
        if (!condition()) {
            throw AssertionError("Condition not met within ${timeoutMs}ms")
        }
    }
}
