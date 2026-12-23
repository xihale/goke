package app.goke.core.export

import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.util.MintJson
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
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
}
