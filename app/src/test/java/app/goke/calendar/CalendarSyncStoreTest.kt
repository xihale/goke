package app.goke.calendar

import android.content.Context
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
}
