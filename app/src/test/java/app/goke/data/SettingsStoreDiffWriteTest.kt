package app.goke.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.repair.RepairQuickDraftPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class SettingsStoreDiffWriteTest {
    private lateinit var ctx: Context
    private lateinit var sp: SharedPreferences

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        sp.edit(commit = true) { clear() }
    }

    @Test
    fun noOpUpdateSkipsSharedPreferencesWrites() {
        val store = SettingsStore(ctx)
        val changedKeys = mutableListOf<String?>()
        val listener =
            SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                changedKeys.add(key)
            }
        sp.registerOnSharedPreferenceChangeListener(listener)
        try {
            store.update { it }
            assertTrue("Expected no SharedPreferences callbacks on identity update", changedKeys.isEmpty())
            assertTrue("Expected SharedPreferences to remain empty on no-op update", sp.all.isEmpty())

            store.update {
                it.copy(
                    shiftPersonName = "Alice",
                    workStudyHourlyWage = 25f,
                    workStudyJobId = "job-1",
                    workStudyWeeklyCapHours = 8f,
                    workStudyMonthlyCapHours = 32f,
                    focusAmbientVolume = 1f,
                )
            }
            changedKeys.clear()

            // Inputs that normalize to the exact same values must be treated as no-op
            store.update {
                it.copy(
                    shiftPersonName = "  Alice  ",
                    workStudyHourlyWage = 25f,
                    workStudyJobId = " job-1 ",
                    workStudyWeeklyCapHours = 8f,
                    workStudyMonthlyCapHours = 32f,
                    focusAmbientVolume = 1.5f,
                )
            }
            assertTrue("Expected no SharedPreferences writes when normalized Settings is unchanged", changedKeys.isEmpty())
        } finally {
            sp.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    @Test
    fun updateWritesOnlyModifiedKeysAndSkipsUnchangedSerializedFields() {
        val store = SettingsStore(ctx)
        val changedKeys = mutableListOf<String?>()
        val listener =
            SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                changedKeys.add(key)
            }
        sp.registerOnSharedPreferenceChangeListener(listener)
        try {
            store.update { it.copy(focusAmbientVolume = 0.42f) }
            assertEquals(setOf("focusAmbientVolume"), sp.all.keys)
            assertEquals(listOf("focusAmbientVolume"), changedKeys)

            changedKeys.clear()
            store.update {
                it.copy(
                    timetableCardStyle = it.timetableCardStyle.copy(cornerRadiusDp = 16f),
                )
            }
            assertEquals(setOf("focusAmbientVolume", "timetableCardCornerRadiusF"), sp.all.keys)
            assertEquals(listOf("timetableCardCornerRadiusF"), changedKeys)

            changedKeys.clear()
            val updatedDraft =
                RepairQuickDraftPrefs(
                    activePresetId = "preset-1",
                    recentFaultIds = listOf("fault-1"),
                )
            store.update {
                it.copy(
                    courseRemindMinutesList = listOf(10, 30),
                    deferredExamKeys = setOf("exam-1"),
                    repairDraftPrefs = updatedDraft,
                )
            }
            assertEquals(
                setOf(
                    "courseRemindMinutes",
                    "courseRemindMinutesList",
                    "deferredExamKeys",
                    "repairDraftPrefs",
                ),
                changedKeys.toSet(),
            )

            val reloaded = SettingsStore(ctx).value
            assertEquals(0.42f, reloaded.focusAmbientVolume, 0.001f)
            assertEquals(16f, reloaded.timetableCardStyle.cornerRadiusDp, 0.001f)
            assertEquals(listOf(10, 30), reloaded.courseRemindMinutesList)
            assertEquals(setOf("exam-1"), reloaded.deferredExamKeys)
            assertEquals(updatedDraft, reloaded.repairDraftPrefs)
        } finally {
            sp.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    @Test
    fun foldedTrimsAndClampsNormalizeInMemoryAndPersistAcrossRestarts() {
        val store = SettingsStore(ctx)
        store.update {
            it.copy(
                shiftPersonName = "  Alice  ",
                workStudyHourlyWage = 999f,
                workStudyJobId = "  J-42  ",
                workStudyWeeklyCapHours = 100f,
                workStudyMonthlyCapHours = 2f,
            )
        }

        val current = store.value
        assertEquals("Alice", current.shiftPersonName)
        assertEquals(500f, current.workStudyHourlyWage, 0.001f)
        assertEquals("J-42", current.workStudyJobId)
        assertEquals(40f, current.workStudyWeeklyCapHours, 0.001f)
        assertEquals(4f, current.workStudyMonthlyCapHours, 0.001f)

        val reloaded = SettingsStore(ctx).value
        assertEquals(current, reloaded)
    }

    @Test
    fun pomodoroDefaultsClampAndPersistAcrossRestartsWithDiffWrites() {
        val store = SettingsStore(ctx)
        val changedKeys = mutableListOf<String?>()
        val listener =
            SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                changedKeys.add(key)
            }
        sp.registerOnSharedPreferenceChangeListener(listener)
        try {
            store.update {
                it.copy(
                    focusWorkMinutes = 50,
                    focusBreakMinutes = 10,
                    focusLongBreakMinutes = 20,
                    focusLongBreakInterval = 3,
                    focusAutoStartBreak = true,
                    focusAutoStartNextWork = true,
                )
            }
            assertEquals(
                setOf(
                    "focusWorkMinutes",
                    "focusBreakMinutes",
                    "focusLongBreakMinutes",
                    "focusLongBreakInterval",
                    "focusAutoStartBreak",
                    "focusAutoStartNextWork",
                ),
                changedKeys.toSet(),
            )

            val reloaded = SettingsStore(ctx).value
            assertEquals(50, reloaded.focusWorkMinutes)
            assertEquals(10, reloaded.focusBreakMinutes)
            assertEquals(20, reloaded.focusLongBreakMinutes)
            assertEquals(3, reloaded.focusLongBreakInterval)
            assertTrue(reloaded.focusAutoStartBreak)
            assertTrue(reloaded.focusAutoStartNextWork)

            // Out-of-bounds values clamp cleanly
            store.update {
                it.copy(
                    focusWorkMinutes = 999,
                    focusBreakMinutes = 0,
                    focusLongBreakMinutes = 99,
                    focusLongBreakInterval = 1,
                )
            }
            val clamped = SettingsStore(ctx).value
            assertEquals(180, clamped.focusWorkMinutes)
            assertEquals(1, clamped.focusBreakMinutes)
            assertEquals(60, clamped.focusLongBreakMinutes)
            assertEquals(2, clamped.focusLongBreakInterval)
        } finally {
            sp.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
}
