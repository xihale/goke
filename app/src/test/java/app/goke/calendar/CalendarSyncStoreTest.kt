package app.goke.calendar

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.sync.CalendarTaskLink
import app.goke.core.sync.CourseExportLink
import app.goke.core.util.MintJson
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class CalendarSyncStoreTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun loadCourseLinksCachesUntilSaveUpdatesCache() {
        val prefsName = "cal_store_test_${UUID.randomUUID()}"
        val seedLinks =
            listOf(
                CourseExportLink("c1:w1:2026-09-07:1-2", 11L, 101L, "h1"),
                CourseExportLink("c1:w2:2026-09-14:1-2", 11L, 102L, "h2"),
            )
        // Pre-seed SharedPreferences in the exact existing format
        context
            .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .putString("course_links", MintJson.encodeToString(ListSerializer(CourseExportLink.serializer()), seedLinks))
            .commit()

        val courseDecodes = AtomicInteger(0)
        val store =
            CalendarSyncStore(
                context = context,
                prefsName = prefsName,
                courseLinksDecoder = { raw ->
                    courseDecodes.incrementAndGet()
                    MintJson.decodeFromString(ListSerializer(CourseExportLink.serializer()), raw)
                },
            )

        // Lock-free check on cold start must not decode JSON
        assertTrue(store.hasCourseLinks())
        assertEquals(0, courseDecodes.get())

        // First load decodes once
        assertEquals(seedLinks, store.loadCourseLinks())
        assertEquals(1, courseDecodes.get())

        // Repeated loads hit in-memory cache without decoding
        assertEquals(seedLinks, store.loadCourseLinks())
        assertEquals(seedLinks, store.loadCourseLinks())
        assertEquals(1, courseDecodes.get())

        // Saving updates cache immediately without triggering a decode
        val updated = listOf(CourseExportLink("c2:w1:2026-09-08:3-4", 11L, 205L, "h3"))
        store.saveCourseLinks(updated)
        assertTrue(store.hasCourseLinks())
        assertEquals(updated, store.loadCourseLinks())
        assertEquals(1, courseDecodes.get())

        // Clearing links updates both cache and hasCourseLinks()
        store.saveCourseLinks(emptyList())
        assertFalse(store.hasCourseLinks())
        assertTrue(store.loadCourseLinks().isEmpty())
        assertEquals(1, courseDecodes.get())

        // Fresh store instance sees persisted empty state with zero decodes on hasCourseLinks()
        val freshDecodes = AtomicInteger(0)
        val freshStore =
            CalendarSyncStore(
                context = context,
                prefsName = prefsName,
                courseLinksDecoder = { raw ->
                    freshDecodes.incrementAndGet()
                    MintJson.decodeFromString(ListSerializer(CourseExportLink.serializer()), raw)
                },
            )
        assertFalse(freshStore.hasCourseLinks())
        assertEquals(0, freshDecodes.get())
    }

    @Test
    fun loadTaskLinksCachesAndPersistsAcrossInstances() {
        val prefsName = "cal_task_store_test_${UUID.randomUUID()}"
        val seedLinks = listOf(CalendarTaskLink("t1", 11L, 99L, "th1", "eh1", 1000L))
        context
            .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .putString("task_links", MintJson.encodeToString(ListSerializer(CalendarTaskLink.serializer()), seedLinks))
            .commit()

        val taskDecodes = AtomicInteger(0)
        val store =
            CalendarSyncStore(
                context = context,
                prefsName = prefsName,
                taskLinksDecoder = { raw ->
                    taskDecodes.incrementAndGet()
                    MintJson.decodeFromString(ListSerializer(CalendarTaskLink.serializer()), raw)
                },
            )

        assertEquals(seedLinks, store.loadTaskLinks())
        assertEquals(1, taskDecodes.get())
        assertEquals(seedLinks, store.loadTaskLinks())
        assertEquals(1, taskDecodes.get())

        val next = listOf(CalendarTaskLink("t2", 11L, 100L, "th2", "eh2", 2000L))
        store.saveTaskLinks(next)
        assertEquals(next, store.loadTaskLinks())
        assertEquals(1, taskDecodes.get())

        val reloaded = CalendarSyncStore(context, prefsName)
        assertEquals(next, reloaded.loadTaskLinks())
    }

    @Test
    fun saveTaskLinksCourseLinksAndWritePrefsSkipEncodingAndApplyWhenUnchanged() {
        val prefsName = "cal_dirty_store_test_${UUID.randomUUID()}"
        val countingSp = CountingSharedPreferences(context.getSharedPreferences(prefsName, Context.MODE_PRIVATE))
        val taskEncodes = AtomicInteger(0)
        val courseEncodes = AtomicInteger(0)
        val store =
            CalendarSyncStore(
                sp = countingSp,
                taskLinksEncoder = { links ->
                    taskEncodes.incrementAndGet()
                    MintJson.encodeToString(ListSerializer(CalendarTaskLink.serializer()), links)
                },
                courseLinksEncoder = { links ->
                    courseEncodes.incrementAndGet()
                    MintJson.encodeToString(ListSerializer(CourseExportLink.serializer()), links)
                },
            )

        val prefs =
            CalendarSyncPrefs(
                enabled = true,
                selectedCalendarIds = setOf(1L, 2L),
                primaryCalendarId = 1L,
                exportCourses = true,
                lastSyncAt = 10_000L,
            )
        store.writePrefs(prefs)
        assertEquals(1, countingSp.applyCalls.get())

        // Equal prefs -> 0 apply() calls
        store.writePrefs(prefs.copy(selectedCalendarIds = linkedSetOf(2L, 1L)))
        assertEquals(1, countingSp.applyCalls.get())

        // Changed prefs -> 1 more apply()
        val updatedPrefs = prefs.copy(lastSyncAt = 20_000L)
        store.writePrefs(updatedPrefs)
        assertEquals(2, countingSp.applyCalls.get())
        store.writePrefs(updatedPrefs)
        assertEquals(2, countingSp.applyCalls.get())

        // Task links: first save encodes + applies; identical save does 0 encodes and 0 apply()
        val taskLinks = listOf(CalendarTaskLink("t1", 1L, 101L, "th1", "eh1", 1000L))
        store.saveTaskLinks(taskLinks)
        assertEquals(1, taskEncodes.get())
        assertEquals(3, countingSp.applyCalls.get())

        store.saveTaskLinks(taskLinks.toList())
        assertEquals(1, taskEncodes.get())
        assertEquals(3, countingSp.applyCalls.get())

        // Course links: first save encodes + applies; identical save does 0 encodes and 0 apply()
        val courseLinks = listOf(CourseExportLink("c1:w1:2026-09-07:1-2", 1L, 201L, "ch1"))
        store.saveCourseLinks(courseLinks)
        assertEquals(1, courseEncodes.get())
        assertEquals(4, countingSp.applyCalls.get())

        store.saveCourseLinks(courseLinks.toList())
        assertEquals(1, courseEncodes.get())
        assertEquals(4, countingSp.applyCalls.get())

        // Fresh store instance reading cached state also skips no-op writes
        val freshSp = CountingSharedPreferences(context.getSharedPreferences(prefsName, Context.MODE_PRIVATE))
        val freshTaskEncodes = AtomicInteger(0)
        val freshCourseEncodes = AtomicInteger(0)
        val freshStore =
            CalendarSyncStore(
                sp = freshSp,
                taskLinksEncoder = { links ->
                    freshTaskEncodes.incrementAndGet()
                    MintJson.encodeToString(ListSerializer(CalendarTaskLink.serializer()), links)
                },
                courseLinksEncoder = { links ->
                    freshCourseEncodes.incrementAndGet()
                    MintJson.encodeToString(ListSerializer(CourseExportLink.serializer()), links)
                },
            )
        assertEquals(updatedPrefs, freshStore.readPrefs())
        assertEquals(taskLinks, freshStore.loadTaskLinks())
        assertEquals(courseLinks, freshStore.loadCourseLinks())

        freshStore.writePrefs(updatedPrefs)
        freshStore.saveTaskLinks(taskLinks)
        freshStore.saveCourseLinks(courseLinks)
        assertEquals(0, freshTaskEncodes.get())
        assertEquals(0, freshCourseEncodes.get())
        assertEquals(0, freshSp.applyCalls.get())
    }

    @Test
    fun suppressWorkerUntilPersistsAcrossInstancesAndSkipsDuplicateWrites() {
        val prefsName = "cal_suppress_store_test_${UUID.randomUUID()}"
        val countingSp = CountingSharedPreferences(context.getSharedPreferences(prefsName, Context.MODE_PRIVATE))
        val store = CalendarSyncStore(sp = countingSp)

        assertEquals(0L, store.readSuppressWorkerUntil())
        store.writeSuppressWorkerUntil(55_000L)
        assertEquals(55_000L, store.readSuppressWorkerUntil())
        assertEquals(1, countingSp.applyCalls.get())

        // Duplicate write skips apply()
        store.writeSuppressWorkerUntil(55_000L)
        assertEquals(1, countingSp.applyCalls.get())

        // Survives fresh store instance (simulated process restart)
        val reloaded = CalendarSyncStore(context, prefsName)
        assertEquals(55_000L, reloaded.readSuppressWorkerUntil())
    }
}

internal class CountingSharedPreferences(
    private val delegate: SharedPreferences,
) : SharedPreferences by delegate {
    val applyCalls = AtomicInteger(0)
    val commitCalls = AtomicInteger(0)

    fun resetCounts() {
        applyCalls.set(0)
        commitCalls.set(0)
    }

    override fun edit(): SharedPreferences.Editor = CountingEditor(delegate.edit(), applyCalls, commitCalls)

    private class CountingEditor(
        private val delegate: SharedPreferences.Editor,
        private val applyCalls: AtomicInteger,
        private val commitCalls: AtomicInteger,
    ) : SharedPreferences.Editor by delegate {
        override fun putString(
            key: String?,
            value: String?,
        ): SharedPreferences.Editor = apply { delegate.putString(key, value) }

        override fun putStringSet(
            key: String?,
            values: MutableSet<String>?,
        ): SharedPreferences.Editor = apply { delegate.putStringSet(key, values) }

        override fun putInt(
            key: String?,
            value: Int,
        ): SharedPreferences.Editor = apply { delegate.putInt(key, value) }

        override fun putLong(
            key: String?,
            value: Long,
        ): SharedPreferences.Editor = apply { delegate.putLong(key, value) }

        override fun putFloat(
            key: String?,
            value: Float,
        ): SharedPreferences.Editor = apply { delegate.putFloat(key, value) }

        override fun putBoolean(
            key: String?,
            value: Boolean,
        ): SharedPreferences.Editor = apply { delegate.putBoolean(key, value) }

        override fun remove(key: String?): SharedPreferences.Editor = apply { delegate.remove(key) }

        override fun clear(): SharedPreferences.Editor = apply { delegate.clear() }

        override fun apply() {
            applyCalls.incrementAndGet()
            delegate.apply()
        }

        override fun commit(): Boolean {
            commitCalls.incrementAndGet()
            return delegate.commit()
        }
    }
}
