package app.goke.data

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class SettingsStoreDigestTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit { clear() }
    }

    @Test
    fun upgradePreservesExistingMorningDigestAndDefaultsEveningOffAt2100() {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit {
            putBoolean("dailyDigest", true)
            putInt("digestHour", 8)
            putInt("digestMinute", 15)
        }

        val store = SettingsStore(ctx)
        val loaded = store.value

        assertTrue(loaded.dailyDigest)
        assertEquals(8, loaded.digestHour)
        assertEquals(15, loaded.digestMinute)
        assertFalse(loaded.eveningDigest)
        assertEquals(21, loaded.eveningDigestHour)
        assertEquals(0, loaded.eveningDigestMinute)
    }

    @Test
    fun eveningDigestToggleAndTimePersistAcrossRestarts() {
        val store1 = SettingsStore(ctx)
        store1.update {
            it.copy(
                eveningDigest = true,
                eveningDigestHour = 22,
                eveningDigestMinute = 30,
            )
        }

        val store2 = SettingsStore(ctx)
        assertTrue(store2.value.eveningDigest)
        assertEquals(22, store2.value.eveningDigestHour)
        assertEquals(30, store2.value.eveningDigestMinute)
    }
}
