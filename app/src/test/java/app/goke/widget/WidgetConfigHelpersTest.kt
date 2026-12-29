package app.goke.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.todo.TodoWidgetFilter
import app.goke.core.todo.TodoWidgetListScope
import app.goke.core.todo.TodoWidgetRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class WidgetConfigHelpersTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun widgetPrefsStorePutGetDeleteAndDeleteAllWorkWithExpectedKeyPrefix() {
        val prefsName = "test_widget_prefs_store"
        val store = WidgetPrefsStore(prefsName = prefsName, keyPrefix = "item_")
        ctx
            .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        assertEquals("item_42", store.key(42))
        assertNull(store.getString(ctx, 42))

        store.putString(ctx, 42, "value_42")
        store.putString(ctx, 43, "value_43")
        store.putString(ctx, 44, "value_44")
        assertEquals("value_42", store.getString(ctx, 42))
        assertEquals(
            "value_42",
            ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE).getString("item_42", null),
        )

        // Blank or null values remove the key
        store.putString(ctx, 42, "   ")
        assertNull(store.getString(ctx, 42))
        store.putString(ctx, 42, "restored")
        store.putString(ctx, 42, null)
        assertNull(store.getString(ctx, 42))

        // delete removes a single instance key
        store.delete(ctx, 43)
        assertNull(store.getString(ctx, 43))
        assertEquals("value_44", store.getString(ctx, 44))

        // deleteAll with empty array is a no-op
        store.deleteAll(ctx, intArrayOf())
        assertEquals("value_44", store.getString(ctx, 44))

        // deleteAll removes all specified keys
        store.putString(ctx, 45, "value_45")
        store.deleteAll(ctx, intArrayOf(44, 45))
        assertNull(store.getString(ctx, 44))
        assertNull(store.getString(ctx, 45))
    }

    @Test
    fun countdownAndTodoWidgetPrefsKeepExistingFileNamesAndKeyPrefixes() {
        val countdownId = 101
        val todoId = 202
        try {
            CountdownWidgetPrefs.setEventId(ctx, countdownId, "exam-1")
            assertEquals("exam-1", CountdownWidgetPrefs.getEventId(ctx, countdownId))
            assertEquals(
                "exam-1",
                ctx.getSharedPreferences("countdown_widget_prefs", Context.MODE_PRIVATE).getString("event_id_$countdownId", null),
            )
            CountdownWidgetPrefs.setEventId(ctx, countdownId, " ")
            assertNull(CountdownWidgetPrefs.getEventId(ctx, countdownId))

            TodoWidgetPrefs.setRange(ctx, todoId, TodoWidgetRange.THIS_MONTH)
            assertEquals(TodoWidgetRange.THIS_MONTH, TodoWidgetPrefs.getRange(ctx, todoId))
            assertEquals(
                TodoWidgetRange.THIS_MONTH.name,
                ctx.getSharedPreferences("todo_widget_prefs", Context.MODE_PRIVATE).getString("range_$todoId", null),
            )
            TodoWidgetPrefs.delete(ctx, todoId)
            assertEquals(TodoWidgetRange.TODAY, TodoWidgetPrefs.getRange(ctx, todoId))
        } finally {
            CountdownWidgetPrefs.delete(ctx, countdownId)
            TodoWidgetPrefs.delete(ctx, todoId)
        }
    }

    @Test
    fun requireAppWidgetIdOrFinishExitsCanceledWhenWidgetIdMissingOrInvalid() {
        val missingActivity = Robolectric.buildActivity(ComponentActivity::class.java, Intent()).create().get()
        assertNull(missingActivity.requireAppWidgetIdOrFinish())
        assertTrue(missingActivity.isFinishing)
        val missingShadow = shadowOf(missingActivity)
        assertEquals(Activity.RESULT_CANCELED, missingShadow.resultCode)
        assertEquals(
            AppWidgetManager.INVALID_APPWIDGET_ID,
            missingShadow.resultIntent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1),
        )

        val invalidIntent = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val invalidActivity = Robolectric.buildActivity(ComponentActivity::class.java, invalidIntent).create().get()
        assertNull(invalidActivity.requireAppWidgetIdOrFinish())
        assertTrue(invalidActivity.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(invalidActivity).resultCode)
    }

    @Test
    fun requireAppWidgetIdOrFinishAndFinishWithWidgetResultHandleValidWidgetId() {
        val launchIntent = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 77)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java, launchIntent).create().get()

        val id = activity.requireAppWidgetIdOrFinish()
        assertEquals(77, id)
        assertFalse(activity.isFinishing)
        val shadow = shadowOf(activity)
        assertEquals(Activity.RESULT_CANCELED, shadow.resultCode)
        assertEquals(77, shadow.resultIntent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))

        activity.finishWithWidgetResult(77)
        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_OK, shadow.resultCode)
        assertEquals(77, shadow.resultIntent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))
    }

    @Test
    fun configActivitiesFinishCanceledWhenLaunchedWithoutWidgetId() {
        val countdown = Robolectric.buildActivity(CountdownWidgetConfigActivity::class.java, Intent()).create().get()
        assertTrue(countdown.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(countdown).resultCode)

        val todo = Robolectric.buildActivity(TodoWidgetConfigActivity::class.java, Intent()).create().get()
        assertTrue(todo.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(todo).resultCode)
    }

    @Test
    fun todoWidgetPrefsReadsLegacyRangePersistsFullFilterPerWidgetAndCleansUpOnDeleteAll() {
        val legacyId = 301
        val widgetA = 302
        val widgetB = 303
        val prefs = ctx.getSharedPreferences("todo_widget_prefs", Context.MODE_PRIVATE)
        try {
            // Legacy range_<id> key only
            prefs.edit().putString("range_$legacyId", TodoWidgetRange.THIS_WEEK.name).commit()
            assertEquals(
                TodoWidgetFilter(
                    range = TodoWidgetRange.THIS_WEEK,
                    listScope = TodoWidgetListScope.All,
                    tag = null,
                    minPriority = 0,
                ),
                TodoWidgetPrefs.getFilter(ctx, legacyId),
            )

            // Full filter per widget ID (two independent instances)
            val filterA =
                TodoWidgetFilter(
                    range = TodoWidgetRange.THIS_MONTH,
                    listScope = TodoWidgetListScope.Specific("list-calc"),
                    tag = "exam",
                    minPriority = 3,
                )
            val filterB =
                TodoWidgetFilter(
                    range = TodoWidgetRange.ALL,
                    listScope = TodoWidgetListScope.Inbox,
                    tag = null,
                    minPriority = 1,
                )
            TodoWidgetPrefs.setFilter(ctx, widgetA, filterA)
            TodoWidgetPrefs.setFilter(ctx, widgetB, filterB)

            assertEquals(filterA, TodoWidgetPrefs.getFilter(ctx, widgetA))
            assertEquals(filterB, TodoWidgetPrefs.getFilter(ctx, widgetB))
            assertEquals(TodoWidgetRange.THIS_MONTH, TodoWidgetPrefs.getRange(ctx, widgetA))
            assertEquals(TodoWidgetRange.ALL, TodoWidgetPrefs.getRange(ctx, widgetB))
            assertTrue(TodoWidgetPrefs.hasFilter(ctx, widgetA))

            // deleteAll removes all keys for removed widgets without touching others
            TodoWidgetPrefs.deleteAll(ctx, intArrayOf(legacyId, widgetA))
            assertFalse(TodoWidgetPrefs.hasFilter(ctx, legacyId))
            assertFalse(TodoWidgetPrefs.hasFilter(ctx, widgetA))
            assertFalse(prefs.contains("range_$widgetA"))
            assertFalse(prefs.contains("list_scope_$widgetA"))
            assertFalse(prefs.contains("tag_$widgetA"))
            assertFalse(prefs.contains("min_priority_$widgetA"))
            assertEquals(TodoWidgetFilter(), TodoWidgetPrefs.getFilter(ctx, widgetA))
            assertEquals(filterB, TodoWidgetPrefs.getFilter(ctx, widgetB))
        } finally {
            TodoWidgetPrefs.deleteAll(ctx, intArrayOf(legacyId, widgetA, widgetB))
        }
    }
}
