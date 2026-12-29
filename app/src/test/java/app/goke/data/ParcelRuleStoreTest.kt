package app.goke.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.parcel.ParcelRule
import app.goke.core.parcel.ParcelRuleEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class ParcelRuleStoreTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var store: ParcelRuleStore

    @Before
    fun setUp() {
        store = ParcelRuleStore(ctx)
        store.restoreDefaults()
    }

    @After
    fun tearDown() {
        store.restoreDefaults()
    }

    @Test
    fun restoreBuiltinDefaultsClearsDisabledBuiltinsWhilePreservingUserAndRejects() {
        val customRule = ParcelRule(id = "custom-1", name = "菜鸟驿站", template = "取件码{code}")
        val builtinId = ParcelRuleEngine.BUILTIN.first().id
        val customRejects = listOf("广告", "营销")

        store.upsert(customRule)
        store.setBuiltinEnabled(builtinId, false)
        store.setRejects(customRejects)

        store.restoreBuiltinDefaults()

        assertTrue(store.value.disabledBuiltins.isEmpty())
        assertEquals(listOf(customRule), store.value.user)
        assertEquals(customRejects, store.value.rejects)

        val reloaded = ParcelRuleStore(ctx)
        assertTrue(reloaded.value.disabledBuiltins.isEmpty())
        assertEquals(listOf(customRule), reloaded.value.user)
        assertEquals(customRejects, reloaded.value.rejects)
    }

    @Test
    fun restoreDefaultsResetsUserBuiltinsAndRejects() {
        val customRule = ParcelRule(id = "custom-2", name = "丰巢", template = "凭{code}取件")
        val builtinId = ParcelRuleEngine.BUILTIN.first().id

        store.upsert(customRule)
        store.setBuiltinEnabled(builtinId, false)
        store.setRejects(listOf("自定义噪声"))

        store.restoreDefaults()

        assertEquals(ParcelRuleConfig(), store.value)
        assertTrue(store.value.user.isEmpty())
        assertTrue(store.value.disabledBuiltins.isEmpty())
        assertEquals(ParcelRuleEngine.DEFAULT_REJECTS, store.value.rejects)

        val reloaded = ParcelRuleStore(ctx)
        assertEquals(ParcelRuleConfig(), reloaded.value)
    }
}
