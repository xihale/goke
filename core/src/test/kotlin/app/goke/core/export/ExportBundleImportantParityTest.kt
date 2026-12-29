package app.goke.core.export

import app.goke.core.model.Event
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.util.MintJson
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExportBundleImportantParityTest {
    @Test
    fun `decoding iOS ExportBundle with top-level important true preserves importance across round trip`() {
        val iosJson =
            """
            {
              "app": "goke-ios",
              "version": 1,
              "exportedAt": 1766486400000,
              "snapshot": {
                "semesters": [],
                "courses": [],
                "exceptions": [],
                "events": [],
                "tasks": [
                  {
                    "id": "ios-task-1",
                    "title": "Submit thesis",
                    "important": true,
                    "extra": {},
                    "updatedAt": 1766486400000
                  },
                  {
                    "id": "ios-task-2",
                    "title": "Normal errand",
                    "important": false,
                    "extra": {},
                    "updatedAt": 1766486400000
                  }
                ],
                "lists": []
              }
            }
            """.trimIndent()

        val decoded = ExportBundle.fromJson(iosJson)
        assertEquals("goke-ios", decoded.app)
        assertEquals(1, decoded.version)
        val starred = decoded.snapshot.tasks.first { it.id == "ios-task-1" }
        val normal = decoded.snapshot.tasks.first { it.id == "ios-task-2" }

        assertTrue(starred.important)
        assertTrue(starred.isImportant)
        assertEquals("true", starred.extra["important"])

        assertFalse(normal.important)
        assertFalse(normal.isImportant)
        assertFalse("important" in normal.extra)

        // Re-export to JSON for iOS and verify top-level "important": true is emitted
        val reExported = decoded.toJson(pretty = false)
        val root = MintJson.parseToJsonElement(reExported).jsonObject
        val tasksArr =
            root
                .getValue("snapshot")
                .jsonObject
                .getValue("tasks")
                .jsonArray
        val exportedStarred = tasksArr.first { it.jsonObject["id"]?.jsonPrimitive?.content == "ios-task-1" }.jsonObject
        assertEquals(true, exportedStarred["important"]?.jsonPrimitive?.booleanOrNull)
        assertEquals(
            "true",
            exportedStarred["extra"]
                ?.jsonObject
                ?.get("important")
                ?.jsonPrimitive
                ?.content,
        )

        // Decode again to verify full round-trip stability
        val roundTripped = ExportBundle.fromJson(reExported)
        assertTrue(
            roundTripped.snapshot.tasks
                .first { it.id == "ios-task-1" }
                .isImportant,
        )
        assertFalse(
            roundTripped.snapshot.tasks
                .first { it.id == "ios-task-2" }
                .isImportant,
        )
    }

    @Test
    fun `legacy Android backup with extra important only is normalized on decode and re-export`() {
        val legacyAndroidJson =
            """
            {
              "app": "goke",
              "version": 1,
              "exportedAt": 1766486400000,
              "snapshot": {
                "semesters": [],
                "courses": [],
                "exceptions": [],
                "events": [],
                "tasks": [
                  {
                    "id": "android-legacy-1",
                    "title": "Concert ticket",
                    "extra": {
                      "important": "true",
                      "kind": "SHOW"
                    },
                    "updatedAt": 1766486400000
                  }
                ],
                "lists": []
              }
            }
            """.trimIndent()

        val decoded = ExportBundle.fromJson(legacyAndroidJson)
        val task = decoded.snapshot.tasks.single()
        assertTrue(task.important)
        assertTrue(task.isImportant)
        assertEquals("true", task.extra["important"])

        // Exporting an in-memory legacy Task with only extra["important"] = "true" also emits top-level important = true
        val legacyInMemory = Task(id = "mem-1", title = "Legacy", extra = mapOf("important" to "true"))
        assertTrue(legacyInMemory.isImportant)
        val exported = ExportBundle(exportedAt = 1L, snapshot = Snapshot(tasks = listOf(legacyInMemory))).toJson(pretty = false)
        val taskJson =
            MintJson
                .parseToJsonElement(exported)
                .jsonObject
                .getValue("snapshot")
                .jsonObject
                .getValue("tasks")
                .jsonArray
                .single()
                .jsonObject
        assertEquals(true, taskJson["important"]?.jsonPrimitive?.booleanOrNull)
        assertEquals(
            "true",
            taskJson["extra"]
                ?.jsonObject
                ?.get("important")
                ?.jsonPrimitive
                ?.content,
        )
    }

    @Test
    fun `legacy mintcal-web json export still decodes cleanly`() {
        val webJson =
            """
            {
              "app": "mintcal-web",
              "exportedAt": 1766486400000,
              "records": [
                {
                  "_t": "task",
                  "id": "web-t-1",
                  "title": "Legacy web task",
                  "extra": {"important": "true"},
                  "updatedAt": 1766486400000
                }
              ]
            }
            """.trimIndent()

        val decoded = ExportBundle.fromJson(webJson)
        assertEquals("mintcal-web", decoded.app)
        val task = decoded.snapshot.tasks.single()
        assertTrue(task.important)
        assertTrue(task.isImportant)
    }

    @Test
    fun `decoding iOS ExportBundle with Event important true preserves flag across round trip`() {
        val iosJson =
            """
            {
              "app": "goke-ios",
              "version": 1,
              "exportedAt": 1766486400000,
              "snapshot": {
                "semesters": [],
                "courses": [],
                "exceptions": [],
                "events": [
                  {
                    "id": "ios-ev-1",
                    "title": "Defense",
                    "start": "2026-06-15T09:00",
                    "end": "2026-06-15T11:00",
                    "important": true,
                    "updatedAt": 1766486400000
                  },
                  {
                    "id": "ios-ev-2",
                    "title": "Casual meeting",
                    "start": "2026-06-16T14:00",
                    "end": "2026-06-16T15:00",
                    "updatedAt": 1766486400000
                  }
                ],
                "tasks": [],
                "lists": []
              }
            }
            """.trimIndent()

        val decoded = ExportBundle.fromJson(iosJson)
        val importantEvent = decoded.snapshot.events.first { it.id == "ios-ev-1" }
        val normalEvent = decoded.snapshot.events.first { it.id == "ios-ev-2" }

        assertTrue(importantEvent.important)
        assertFalse(normalEvent.important)

        val reExported = decoded.toJson(pretty = false)
        val eventsArr =
            MintJson
                .parseToJsonElement(reExported)
                .jsonObject
                .getValue("snapshot")
                .jsonObject
                .getValue("events")
                .jsonArray
        val exportedImportant = eventsArr.first { it.jsonObject["id"]?.jsonPrimitive?.content == "ios-ev-1" }.jsonObject
        assertEquals(true, exportedImportant["important"]?.jsonPrimitive?.booleanOrNull)

        val roundTripped = ExportBundle.fromJson(reExported)
        assertTrue(
            roundTripped.snapshot.events
                .first { it.id == "ios-ev-1" }
                .important,
        )
        assertFalse(
            roundTripped.snapshot.events
                .first { it.id == "ios-ev-2" }
                .important,
        )

        val constructed =
            Event(
                id = "ev-new",
                title = "Exam review",
                start = LocalDateTime.of(2026, 6, 17, 10, 0),
                end = LocalDateTime.of(2026, 6, 17, 12, 0),
                important = true,
            )
        val exportedNew = ExportBundle(exportedAt = 1L, snapshot = Snapshot(events = listOf(constructed))).toJson(pretty = false)
        assertTrue(
            ExportBundle
                .fromJson(exportedNew)
                .snapshot.events
                .single()
                .important,
        )
    }

    @Test
    fun `fromJson rejects unsupported backup schema versions above or below 1`() {
        val futureJson =
            """
            {
              "app": "goke",
              "version": 2,
              "exportedAt": 1766486400000,
              "snapshot": {
                "semesters": [],
                "courses": [],
                "exceptions": [],
                "events": [],
                "tasks": [],
                "lists": []
              }
            }
            """.trimIndent()

        val futureEx = assertFailsWith<UnsupportedBackupVersionException> { ExportBundle.fromJson(futureJson) }
        assertEquals(2, futureEx.foundVersion)

        val zeroJson =
            """
            {
              "app": "goke",
              "version": 0,
              "exportedAt": 1766486400000,
              "snapshot": {}
            }
            """.trimIndent()
        val zeroEx = assertFailsWith<UnsupportedBackupVersionException> { ExportBundle.fromJson(zeroJson) }
        assertEquals(0, zeroEx.foundVersion)

        val negativeJson =
            """
            {
              "app": "goke",
              "version": -1,
              "exportedAt": 1766486400000,
              "snapshot": {}
            }
            """.trimIndent()
        val negEx = assertFailsWith<UnsupportedBackupVersionException> { ExportBundle.fromJson(negativeJson) }
        assertEquals(-1, negEx.foundVersion)
    }

    @Test
    fun `fromJson cold fallback preserves UnsupportedBackupVersionException when future schema alters snapshot`() {
        val futureChangedSnapshotJson =
            """
            {
              "app": "goke",
              "version": 99,
              "exportedAt": 1766486400000,
              "snapshot": {
                "tasks": "not-an-array-in-v99"
              }
            }
            """.trimIndent()
        val changedEx = assertFailsWith<UnsupportedBackupVersionException> { ExportBundle.fromJson(futureChangedSnapshotJson) }
        assertEquals(99, changedEx.foundVersion)

        val futureMissingSnapshotJson =
            """
            {
              "app": "goke",
              "version": 3,
              "exportedAt": 1766486400000,
              "payload": {}
            }
            """.trimIndent()
        val missingEx = assertFailsWith<UnsupportedBackupVersionException> { ExportBundle.fromJson(futureMissingSnapshotJson) }
        assertEquals(3, missingEx.foundVersion)

        val futureOverflowVersionJson =
            """
            {
              "app": "goke",
              "version": 999999999999,
              "exportedAt": 1766486400000,
              "snapshot": {}
            }
            """.trimIndent()
        val overflowEx = assertFailsWith<UnsupportedBackupVersionException> { ExportBundle.fromJson(futureOverflowVersionJson) }
        assertEquals(Int.MAX_VALUE, overflowEx.foundVersion)
    }

    @Test
    fun `fromJson rejects malformed and non-object JSON without misclassifying as legacy web`() {
        assertFailsWith<SerializationException> { ExportBundle.fromJson("{not-valid-json") }
        assertFailsWith<SerializationException> { ExportBundle.fromJson("[1, 2, 3]") }
        assertFailsWith<SerializationException> {
            ExportBundle.fromJson("""{"app":"mintcal-web","exportedAt":1766486400000,"records":"not-an-array"}""")
        }
        val legacyUnsupportedVersion =
            """{"app":"mintcal-web","version":2,"exportedAt":1766486400000,"records":[]}"""
        val ex = assertFailsWith<UnsupportedBackupVersionException> { ExportBundle.fromJson(legacyUnsupportedVersion) }
        assertEquals(2, ex.foundVersion)
    }
}
