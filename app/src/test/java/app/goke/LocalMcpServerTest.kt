package app.goke

import androidx.test.core.app.ApplicationProvider
import app.goke.core.campus.HotWaterAdapter
import app.goke.core.campus.JxfwAdapter
import app.goke.core.campus.TzcsAdapter
import app.goke.core.campus.WorkStudyAdapter
import app.goke.core.campus.WorkStudyBrief
import app.goke.core.campus.WorkStudyMonthCache
import app.goke.core.campus.WorkStudyState
import app.goke.core.campus.WorkStudyTimesheetItem
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.jxfw.EvalItem
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwNotice
import app.goke.core.jxfw.JxfwNoticeSource
import app.goke.core.jxfw.JxfwStudyPlan
import app.goke.core.jxfw.TzcsYearReport
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.data.DemoData
import app.goke.data.Settings
import app.goke.hotwater.HotWaterPhase
import app.goke.hotwater.HotWaterState
import app.goke.jxfw.JxfwEvaluationState
import app.goke.jxfw.JxfwGradesState
import app.goke.jxfw.JxfwNoticesState
import app.goke.jxfw.JxfwState
import app.goke.jxfw.TzcsState
import app.goke.mcp.LocalMcpServer
import app.goke.mcp.LocalMcpTools
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.time.LocalDateTime
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(application = SmokeTestApp::class, sdk = [35])
class LocalMcpServerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var app: SmokeTestApp
    private lateinit var server: LocalMcpServer
    private val token = "mc_test_secret_token_1234567890"
    private val fixedNow = LocalDateTime.of(2026, 9, 14, 10, 0)
    private var testSettings = Settings(workStudyHourlyWage = 20f)

    @Before
    fun setUp() =
        runBlocking {
            app = ApplicationProvider.getApplicationContext()
            app.repo.load()
            app.repo.ensureDefaultSemester()
            val sem = app.repo.snapshot.value.currentSemester!!
            val demo =
                DemoData.build(
                    LocalDateTime.of(2026, 9, 14, 9, 0),
                    sem.id,
                    replace = true,
                    existing =
                        app.repo.snapshot.value
                            .allRecords(),
                )
            app.repo.commit(demo)
            testSettings = Settings(workStudyHourlyWage = 20f)
            startServerWith(
                LocalMcpTools(
                    repo = app.repo,
                    settings = { testSettings },
                    nowProvider = { fixedNow },
                ),
            )
        }

    @After
    fun tearDown() {
        server.stop()
    }

    private fun startServerWith(tools: LocalMcpTools) {
        if (::server.isInitialized) server.stop()
        server =
            LocalMcpServer(
                tools = tools,
                host = "127.0.0.1",
                port = 0,
                tokenProvider = { token },
            )
        server.start()
    }

    private fun baseUrl(): String = "http://127.0.0.1:${server.boundPort}"

    private fun postMcp(
        body: String,
        bearer: String? = token,
    ): Pair<Int, String> {
        val conn = (URL("${baseUrl()}/mcp").openConnection() as HttpURLConnection)
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        if (bearer != null) conn.setRequestProperty("Authorization", "Bearer $bearer")
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val resp = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        return code to resp
    }

    private fun callTool(
        name: String,
        arguments: JsonObject = JsonObject(emptyMap()),
    ): Pair<Boolean, JsonObject> {
        val req =
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "tools/call")
                putJsonObject("params") {
                    put("name", name)
                    put("arguments", arguments)
                }
            }
        val (status, raw) = postMcp(req.toString())
        assertEquals(200, status)
        val root = json.parseToJsonElement(raw).jsonObject
        val result =
            requireNotNull(root["result"]) { "Expected JSON-RPC result in: $raw" }
                .jsonObject
        val isError = result["isError"]?.jsonPrimitive?.boolean ?: false
        val text =
            result["content"]!!
                .jsonArray[0]
                .jsonObject["text"]!!
                .jsonPrimitive.content
        val payload =
            if (isError) {
                buildJsonObject { put("error", text) }
            } else {
                json.parseToJsonElement(text).jsonObject
            }
        return isError to payload
    }

    @Test
    fun authAndProtocolLifecycle() {
        // 未带或带错令牌均拒绝
        assertEquals(401, postMcp("""{"jsonrpc":"2.0","id":1,"method":"ping"}""", bearer = null).first)
        assertEquals(401, postMcp("""{"jsonrpc":"2.0","id":1,"method":"ping"}""", bearer = "wrong").first)

        // GET /mcp 按无状态 Streamable HTTP 规范返回 405
        val getConn = (URL("${baseUrl()}/mcp").openConnection() as HttpURLConnection)
        getConn.requestMethod = "GET"
        getConn.setRequestProperty("Authorization", "Bearer $token")
        assertEquals(405, getConn.responseCode)
        getConn.disconnect()

        // initialize -> 200
        val (initCode, initBody) =
            postMcp(
                """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"test","version":"1.0"}}}""",
            )
        assertEquals(200, initCode)
        val initRes =
            json
                .parseToJsonElement(initBody)
                .jsonObject["result"]!!
                .jsonObject
        assertEquals("2025-03-26", initRes["protocolVersion"]!!.jsonPrimitive.content)
        assertEquals("goke-local", initRes["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content)

        // notifications/initialized -> 202 Accepted 空响应
        val (notifCode, notifBody) = postMcp("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        assertEquals(202, notifCode)
        assertTrue(notifBody.isEmpty())

        // tools/list 包含标准工具与新增工具（不含已移除的脚本沙箱工具）
        val (listCode, listBody) = postMcp("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
        assertEquals(200, listCode)
        val toolNames =
            json
                .parseToJsonElement(listBody)
                .jsonObject["result"]!!
                .jsonObject["tools"]!!
                .jsonArray
                .map { it.jsonObject["name"]!!.jsonPrimitive.content }
                .toSet()
        assertFalse("get_script_sdk" in toolNames)
        assertFalse("preview_script" in toolNames)
        assertFalse("apply_script" in toolNames)
        assertTrue("undo_change" in toolNames)
        assertTrue("get_agenda" in toolNames)
        assertTrue("save_course" in toolNames)
        assertTrue("list_parcels" in toolNames)
        assertTrue("list_exams" in toolNames)
        assertTrue("get_work_study_summary" in toolNames)
        assertTrue("get_grades" in toolNames)
        assertTrue("list_notices" in toolNames)
        assertTrue("get_campus_status" in toolNames)
        assertTrue("save_event" in toolNames)
        assertTrue("list_events" in toolNames)
        assertTrue("delete_event" in toolNames)
        assertTrue("update_list" in toolNames)
        assertTrue("delete_list" in toolNames)
        assertTrue("delete_course" in toolNames)
        assertTrue("save_course_exception" in toolNames)
        assertTrue("delete_course_exception" in toolNames)
        assertTrue("batch_tasks" in toolNames)
        assertTrue("quick_add_task" in toolNames)
        assertTrue("list_trash" in toolNames)
        assertTrue("restore_trash" in toolNames)
        assertFalse("list_changes" in toolNames)
        assertFalse("redo_change" in toolNames)
        assertTrue("find_free_slots" in toolNames)
        assertTrue("refresh_campus_data" in toolNames)
        assertTrue("query_free_classrooms" in toolNames)

        // initialize 声明 resources 能力
        assertTrue(initRes["capabilities"]!!.jsonObject.containsKey("resources"))

        // resources/list & resources/read
        val (resListCode, resListBody) = postMcp("""{"jsonrpc":"2.0","id":3,"method":"resources/list"}""")
        assertEquals(200, resListCode)
        val uris =
            json
                .parseToJsonElement(resListBody)
                .jsonObject["result"]!!
                .jsonObject["resources"]!!
                .jsonArray
                .map { it.jsonObject["uri"]!!.jsonPrimitive.content }
                .toSet()
        assertTrue("goke://agenda/today" in uris)
        assertTrue("goke://tasks/open" in uris)
        assertTrue("goke://campus/status" in uris)

        val (readCode, readBody) = postMcp("""{"jsonrpc":"2.0","id":4,"method":"resources/read","params":{"uri":"goke://tasks/open"}}""")
        assertEquals(200, readCode)
        val contents =
            json
                .parseToJsonElement(readBody)
                .jsonObject["result"]!!
                .jsonObject["contents"]!!
                .jsonArray
        assertEquals(1, contents.size)
        assertEquals("goke://tasks/open", contents[0].jsonObject["uri"]!!.jsonPrimitive.content)

        val (badCode, badBody) = postMcp("""{"jsonrpc":"2.0","id":5,"method":"resources/read","params":{"uri":"goke://nope"}}""")
        assertEquals(200, badCode)
        assertEquals(
            -32002,
            json
                .parseToJsonElement(badBody)
                .jsonObject["error"]!!
                .jsonObject["code"]!!
                .jsonPrimitive.int,
        )
    }

    @Test
    fun createAndUpdateTaskWithPersistentRemindAndCourseWeek() {
        val courseId =
            app.repo.snapshot.value
                .live()
                .courses
                .first()
                .id

        val (createErr, created) =
            callTool(
                "create_task",
                buildJsonObject {
                    put("title", "MCP 联调测试待办")
                    put("due", "2026-09-15 16:00")
                    put("priority", 2)
                    put("remindPersistent", true)
                    put("courseId", courseId)
                    put("courseWeek", 3)
                },
            )
        assertFalse(createErr)
        val taskId = created["id"]!!.jsonPrimitive.content

        val (searchErr, found) =
            callTool(
                "search_tasks",
                buildJsonObject {
                    put("query", "MCP 联调测试待办")
                    put("source", "code")
                },
            )
        assertFalse(searchErr)
        val taskObj = found["tasks"]!!.jsonArray.single().jsonObject
        assertEquals(taskId, taskObj["id"]!!.jsonPrimitive.content)
        assertTrue(taskObj["remindPersistent"]!!.jsonPrimitive.boolean)
        assertEquals(3, taskObj["courseWeek"]!!.jsonPrimitive.int)
        assertEquals("CODE", taskObj["source"]!!.jsonPrimitive.content)

        val (agendaErr, agenda) =
            callTool(
                "get_agenda",
                buildJsonObject {
                    put("from", "2026-09-14")
                    put("to", "2026-09-16")
                },
            )
        assertFalse(agendaErr)
        val daysText = agenda["days"].toString()
        assertTrue(daysText.contains(taskId))
        assertTrue(daysText.contains("\"remindPersistent\":true"))

        // 更新清除 courseWeek 并关闭持续提醒
        val (updErr, _) =
            callTool(
                "update_task",
                buildJsonObject {
                    put("id", taskId)
                    put("remindPersistent", false)
                    put("courseWeek", 0)
                },
            )
        assertFalse(updErr)
        val updated =
            app.repo.snapshot.value
                .live()
                .tasks
                .first { it.id == taskId }
        assertFalse(updated.remindPersistent)
        assertNull(updated.courseWeek)
    }

    @Test
    fun saveCourseListCoursesAndAgendaExposeKindTimeAndPersistent() {
        val (saveErr, saved) =
            callTool(
                "save_course",
                buildJsonObject {
                    put("name", "图书馆值班")
                    put("kind", "SHIFT")
                    put("room", "东区图书馆")
                    put("dayOfWeek", 1)
                    put("startPeriod", 1)
                    put("endPeriod", 2)
                    putJsonArray("weeks") {
                        add(1)
                        add(3)
                    }
                    put("startTime", "08:30")
                    put("endTime", "10:30")
                    put("remindPersistent", true)
                },
            )
        assertFalse(saveErr)
        val shiftId = saved["id"]!!.jsonPrimitive.content
        assertEquals("SHIFT", saved["kind"]!!.jsonPrimitive.content)

        val (listErr, listed) =
            callTool(
                "list_courses",
                buildJsonObject { put("kind", "SHIFT") },
            )
        assertFalse(listErr)
        val shiftObj = listed["courses"]!!.jsonArray.single { it.jsonObject["id"]!!.jsonPrimitive.content == shiftId }.jsonObject
        assertEquals("SHIFT", shiftObj["kind"]!!.jsonPrimitive.content)
        assertEquals("08:30", shiftObj["startTime"]!!.jsonPrimitive.content)
        assertEquals("10:30", shiftObj["endTime"]!!.jsonPrimitive.content)
        assertTrue(shiftObj["remindPersistent"]!!.jsonPrimitive.boolean)

        // 2026-09-14 是第 3 周周一（week1Monday = 2026-08-31）
        val (agendaErr, agenda) =
            callTool(
                "get_agenda",
                buildJsonObject {
                    put("from", "2026-09-14")
                    put("to", "2026-09-14")
                },
            )
        assertFalse(agendaErr)
        val items =
            agenda["days"]!!
                .jsonArray
                .single()
                .jsonObject["items"]!!
                .jsonArray
        val shiftAgenda = items.first { it.jsonObject["courseId"]?.jsonPrimitive?.content == shiftId }.jsonObject
        assertEquals("SHIFT", shiftAgenda["courseKind"]!!.jsonPrimitive.content)
        assertTrue(shiftAgenda["remindPersistent"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun listParcelsAndSearchTasksHighlightKeyLocation() =
        runBlocking {
            val snap =
                app.repo.snapshot.value
                    .live()
            val openParcel =
                Task(
                    id = "parcel-open-1",
                    title = "顺丰快递取件",
                    due = LocalDateTime.of(2026, 9, 14, 22, 0),
                    dueHasTime = true,
                    source = Source.PARCEL,
                    extra =
                        mapOf(
                            "code" to "12-3-4567",
                            "place" to "广工西区生活区左侧2号丰巢柜",
                            "company" to "顺丰",
                        ),
                )
            val doneParcel =
                Task(
                    id = "parcel-done-1",
                    title = "中通快递取件",
                    done = true,
                    source = Source.PARCEL,
                    extra =
                        mapOf(
                            "code" to "88-9-0011",
                            "place" to "东区菜鸟驿站3号货架",
                            "company" to "中通",
                        ),
                )
            app.repo.commit(Edits.save(snap, openParcel, "test parcel 1", 1L))
            app.repo.commit(
                Edits.save(
                    app.repo.snapshot.value
                        .live(),
                    doneParcel,
                    "test parcel 2",
                    2L,
                ),
            )

            val (openErr, openRes) = callTool("list_parcels", buildJsonObject { put("status", "open") })
            assertFalse(openErr)
            val openParcels = openRes["parcels"]!!.jsonArray
            assertEquals(openParcels.size, openRes["total"]!!.jsonPrimitive.int)
            assertFalse(openParcels.any { it.jsonObject["id"]!!.jsonPrimitive.content == "parcel-done-1" })
            val p = openParcels.single { it.jsonObject["id"]!!.jsonPrimitive.content == "parcel-open-1" }.jsonObject
            assertEquals("12-3-4567", p["code"]!!.jsonPrimitive.content)
            assertEquals("顺丰", p["company"]!!.jsonPrimitive.content)
            assertTrue(p["keyLocation"]!!.jsonPrimitive.content.contains("丰巢柜"))

            val (doneErr, doneRes) = callTool("list_parcels", buildJsonObject { put("status", "done") })
            assertFalse(doneErr)
            val doneParcels = doneRes["parcels"]!!.jsonArray
            assertEquals(doneParcels.size, doneRes["total"]!!.jsonPrimitive.int)
            assertFalse(doneParcels.any { it.jsonObject["id"]!!.jsonPrimitive.content == "parcel-open-1" })
            val dp = doneParcels.single { it.jsonObject["id"]!!.jsonPrimitive.content == "parcel-done-1" }.jsonObject
            assertEquals("88-9-0011", dp["code"]!!.jsonPrimitive.content)

            val (searchErr, searchRes) = callTool("search_tasks", buildJsonObject { put("source", "parcel") })
            assertFalse(searchErr)
            val parcelBlock =
                searchRes["tasks"]!!
                    .jsonArray
                    .single { it.jsonObject["id"]!!.jsonPrimitive.content == "parcel-open-1" }
                    .jsonObject["parcel"]!!
                    .jsonObject
            assertEquals("12-3-4567", parcelBlock["code"]!!.jsonPrimitive.content)
            assertTrue(parcelBlock["keyLocation"]!!.jsonPrimitive.content.contains("丰巢柜"))
        }

    @Test
    fun listExamsGroupsUpcomingDeferredAndFinished() =
        runBlocking {
            val sem = app.repo.snapshot.value.currentSemester!!
            // week1Monday = 2026-08-31; fixedNow = 2026-09-14 10:00 (Week 3 Monday)
            val finishedExam =
                Course(
                    id = "exam-finished",
                    semesterId = sem.id,
                    name = "高等数学期末考试",
                    room = "教1-101",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(2), // 2026-09-07
                    kind = EventKind.EXAM,
                )
            val upcomingExam =
                Course(
                    id = "exam-upcoming",
                    semesterId = sem.id,
                    name = "数据结构期末考试",
                    room = "教2-202",
                    dayOfWeek = 3,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(4), // 2026-09-23
                    kind = EventKind.EXAM,
                )
            val deferredExam =
                Course(
                    id = "exam-deferred",
                    semesterId = sem.id,
                    name = "大学物理期末考试",
                    room = "教3-303",
                    dayOfWeek = 5,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(4), // 2026-09-25
                    kind = EventKind.EXAM,
                )
            app.repo.commit(
                Edits.save(
                    app.repo.snapshot.value
                        .live(),
                    finishedExam,
                    "e1",
                    1L,
                ),
            )
            app.repo.commit(
                Edits.save(
                    app.repo.snapshot.value
                        .live(),
                    upcomingExam,
                    "e2",
                    2L,
                ),
            )
            app.repo.commit(
                Edits.save(
                    app.repo.snapshot.value
                        .live(),
                    deferredExam,
                    "e3",
                    3L,
                ),
            )

            // 先查一次取得 deferredExam 的 key，再标记为手动缓考
            val (firstErr, firstRes) = callTool("list_exams")
            assertFalse(firstErr)
            val deferredKey =
                firstRes["upcoming"]!!
                    .jsonArray
                    .first { it.jsonObject["sourceId"]!!.jsonPrimitive.content == "exam-deferred" }
                    .jsonObject["key"]!!
                    .jsonPrimitive.content
            testSettings = testSettings.copy(deferredExamKeys = setOf(deferredKey))

            val (err, res) = callTool("list_exams")
            assertFalse(err)
            assertTrue(res["upcoming"]!!.jsonArray.any { it.jsonObject["sourceId"]!!.jsonPrimitive.content == "exam-upcoming" })
            assertTrue(res["deferred"]!!.jsonArray.any { it.jsonObject["sourceId"]!!.jsonPrimitive.content == "exam-deferred" })
            assertTrue(res["finished"]!!.jsonArray.any { it.jsonObject["sourceId"]!!.jsonPrimitive.content == "exam-finished" })

            val (noFinErr, noFinRes) = callTool("list_exams", buildJsonObject { put("includeFinished", false) })
            assertFalse(noFinErr)
            assertEquals(0, noFinRes["finished"]!!.jsonArray.size)
        }

    @Test
    fun workStudySummaryCalculatesLocalHoursAndWages() =
        runBlocking {
            val sem = app.repo.snapshot.value.currentSemester!!
            // week1Monday = 2026-08-31; week 2 Mon = 2026-09-07 (已上工), week 4 Mon = 2026-09-21 (未上工)
            val shift =
                Course(
                    id = "shift-1",
                    semesterId = sem.id,
                    name = "排班",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(2, 4),
                    kind = EventKind.SHIFT,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(10, 0),
                )
            app.repo.commit(
                Edits.save(
                    app.repo.snapshot.value
                        .live(),
                    shift,
                    "shift",
                    1L,
                ),
            )

            val (err, res) = callTool("get_work_study_summary", buildJsonObject { put("month", "2026-09") })
            assertFalse(err)
            assertEquals("2026-09", res["month"]!!.jsonPrimitive.content)
            val local = res["local"]!!.jsonObject
            assertEquals(2.0, local["workedHours"]!!.jsonPrimitive.double, 1e-4)
            assertEquals(40.0, local["workedWage"]!!.jsonPrimitive.double, 1e-4)
            assertEquals(4.0, local["totalHours"]!!.jsonPrimitive.double, 1e-4)
            assertEquals(80.0, local["estimatedWage"]!!.jsonPrimitive.double, 1e-4)
            assertEquals(2, local["shifts"]!!.jsonArray.size)
            assertFalse(res["cloud"]!!.jsonObject["supported"]!!.jsonPrimitive.boolean)
        }

    @Test
    fun campusToolsDegradeGracefullyWhenUnsupported() {
        val (gErr, gRes) = callTool("get_grades")
        assertFalse(gErr)
        assertFalse(gRes["supported"]!!.jsonPrimitive.boolean)

        val (nErr, nRes) = callTool("list_notices")
        assertFalse(nErr)
        assertFalse(nRes["supported"]!!.jsonPrimitive.boolean)

        val (sErr, sRes) = callTool("get_campus_status")
        assertFalse(sErr)
        assertFalse(sRes["hotWater"]!!.jsonObject["supported"]!!.jsonPrimitive.boolean)
        assertFalse(sRes["evaluations"]!!.jsonObject["supported"]!!.jsonPrimitive.boolean)
        assertFalse(sRes["physicalTest"]!!.jsonObject["supported"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun campusToolsReturnSeededDataWhenSupported() {
        val jxfwStub =
            object : JxfwAdapter by app.jxfw {
                override val isSupported: Boolean = true
            }
        jxfwStub.seedStateForTest(
            state = JxfwState(username = "3124000001"),
            gradesState =
                JxfwGradesState(
                    fetchedAt = 1_700_000_000_000L,
                    plan = JxfwStudyPlan(id = "P1", courseCodes = listOf("CS101")),
                    grades =
                        listOf(
                            JxfwGrade(term = "202601", code = "CS101", name = "程序设计", credit = 4.0, score = "92", gpa = 4.2),
                            JxfwGrade(term = "202601", code = "OLD99", name = "转专业前课程", credit = 2.0, score = "70", gpa = 2.0),
                            JxfwGrade(term = "202601", code = "CS102", name = "待评教课程", credit = 3.0, unevaluated = true),
                        ),
                ),
            noticesState =
                JxfwNoticesState(
                    fetchedAt = 1_700_000_000_100L,
                    notices =
                        listOf(
                            JxfwNotice(id = "n1", title = "选课通知", date = "2026-09-10", source = JxfwNoticeSource.PUBLIC),
                            JxfwNotice(id = "n2", title = "站内消息", date = "2026-09-11", source = JxfwNoticeSource.INTERNAL),
                        ),
                    unreadIds = setOf("n2"),
                ),
            evalState =
                JxfwEvaluationState(
                    term = "202601",
                    items =
                        listOf(
                            testEvalItem(pdm = "1", courseName = "A", teacherName = "T1", evaluated = false),
                            testEvalItem(pdm = "2", courseName = "B", teacherName = "T2", evaluated = true),
                        ),
                    fetchedAt = 1_700_000_000_200L,
                ),
        )
        val tzcsStub =
            object : TzcsAdapter by app.tzcs {
                override val isSupported: Boolean = true
            }
        tzcsStub.seedStateForTest(
            TzcsState(
                username = "3124000001",
                fetchedAt = 1_700_000_000_300L,
                reports = listOf(TzcsYearReport(year = 2025, totalScore = "86.5", totalGrade = "良好")),
            ),
        )
        val hwFlow =
            MutableStateFlow(
                HotWaterState(
                    isBound = true,
                    phase = HotWaterPhase.IDLE,
                    isArrearage = true,
                    arrearsYuan = 12.5,
                    canUseAmount = 0,
                    lastCheckAt = 1_700_000_000_400L,
                ),
            )
        val hwStub =
            object : HotWaterAdapter by app.hotWater {
                override val isSupported: Boolean = true
                override val state: StateFlow<HotWaterState> = hwFlow
            }
        val wsFlow =
            MutableStateFlow(
                WorkStudyState(
                    month = "2026-09",
                    jobName = "图书馆助理",
                    lastSyncAt = 1_700_000_000_500L,
                    cachedMonths =
                        mapOf(
                            "2026-09" to
                                WorkStudyMonthCache(
                                    month = "2026-09",
                                    items =
                                        listOf(
                                            WorkStudyTimesheetItem(
                                                id = "ws1",
                                                jobApplicationId = "job1",
                                                workDate = "2026-09-07",
                                                timeSequence = listOf("08:00-10:00"),
                                                evaluation = "well",
                                                workingHours = 2.0,
                                            ),
                                        ),
                                    brief = WorkStudyBrief(workDays = 1, hourlyWage = 20.0, workingHours = 2.0, wage = 40.0),
                                    lastSyncAt = 1_700_000_000_500L,
                                ),
                        ),
                ),
            )
        val wsStub =
            object : WorkStudyAdapter by app.workStudy {
                override val isSupported: Boolean = true
                override val state: StateFlow<WorkStudyState> = wsFlow
            }

        startServerWith(
            LocalMcpTools(
                repo = app.repo,
                settings = { testSettings },
                jxfw = jxfwStub,
                tzcs = tzcsStub,
                hotWater = hwStub,
                workStudy = wsStub,
                nowProvider = { fixedNow },
            ),
        )

        val (gErr, gRes) = callTool("get_grades", buildJsonObject { put("planOnly", true) })
        assertFalse(gErr)
        assertTrue(gRes["supported"]!!.jsonPrimitive.boolean)
        assertTrue(gRes["hasStudyPlan"]!!.jsonPrimitive.boolean)
        assertEquals(1, gRes["unevaluatedCount"]!!.jsonPrimitive.int)
        assertEquals(1, gRes["grades"]!!.jsonArray.size)
        assertEquals(4.2, gRes["summary"]!!.jsonObject["weightedGpa"]!!.jsonPrimitive.double, 1e-4)

        val (nErr, nRes) = callTool("list_notices", buildJsonObject { put("unreadOnly", true) })
        assertFalse(nErr)
        assertTrue(nRes["supported"]!!.jsonPrimitive.boolean)
        assertEquals(1, nRes["unreadCount"]!!.jsonPrimitive.int)
        assertEquals(
            "n2",
            nRes["notices"]!!
                .jsonArray
                .single()
                .jsonObject["id"]!!
                .jsonPrimitive.content,
        )

        val (sErr, sRes) = callTool("get_campus_status")
        assertFalse(sErr)
        val hw = sRes["hotWater"]!!.jsonObject
        assertTrue(hw["supported"]!!.jsonPrimitive.boolean)
        assertTrue(hw["isBound"]!!.jsonPrimitive.boolean)
        assertTrue(hw["isArrearage"]!!.jsonPrimitive.boolean)
        assertEquals(12.5, hw["arrearsYuan"]!!.jsonPrimitive.double, 1e-4)
        val ev = sRes["evaluations"]!!.jsonObject
        assertEquals(1, ev["pendingCount"]!!.jsonPrimitive.int)
        assertEquals(1, ev["doneCount"]!!.jsonPrimitive.int)
        val pt = sRes["physicalTest"]!!.jsonObject
        assertEquals(2025, pt["latestYear"]!!.jsonPrimitive.int)
        assertEquals("86.5", pt["totalScore"]!!.jsonPrimitive.content)
        assertEquals("良好", pt["level"]!!.jsonPrimitive.content)

        val (wsErr, wsRes) = callTool("get_work_study_summary", buildJsonObject { put("month", "2026-09") })
        assertFalse(wsErr)
        val cloud = wsRes["cloud"]!!.jsonObject
        assertTrue(cloud["supported"]!!.jsonPrimitive.boolean)
        assertEquals("图书馆助理", cloud["jobName"]!!.jsonPrimitive.content)
        assertEquals(1, cloud["items"]!!.jsonArray.size)
    }

    @Test
    fun expandedCrudBatchTrashHistoryAndFreeSlots() {
        // 1. list CRUD: create -> update -> delete (tasks moved to inbox)
        val (clErr, clRes) =
            callTool(
                "create_list",
                buildJsonObject {
                    put("name", "学习")
                    put("colorIndex", 2)
                },
            )
        assertFalse(clErr)
        val listId = clRes["id"]!!.jsonPrimitive.content

        val (ulErr, ulRes) =
            callTool(
                "update_list",
                buildJsonObject {
                    put("id", listId)
                    put("name", "课程作业")
                    put("colorIndex", 5)
                },
            )
        assertFalse(ulErr)
        assertEquals("课程作业", ulRes["list"]!!.jsonObject["name"]!!.jsonPrimitive.content)

        // 2. quick_add_task (dryRun + real)
        val (qaDryErr, qaDryRes) =
            callTool(
                "quick_add_task",
                buildJsonObject {
                    put("text", "明天 @高数 !2 交作业")
                    put("dryRun", true)
                },
            )
        assertFalse(qaDryErr)
        assertTrue(qaDryRes["dryRun"]!!.jsonPrimitive.boolean)
        assertEquals(2, qaDryRes["parsed"]!!.jsonObject["priority"]!!.jsonPrimitive.int)

        val (qaErr, qaRes) = callTool("quick_add_task", buildJsonObject { put("text", "明天 @高数 !2 交作业") })
        assertFalse(qaErr)
        val qaTaskId = qaRes["task"]!!.jsonObject["id"]!!.jsonPrimitive.content

        // 3. batch_tasks: move_list -> complete -> delete
        val (bmErr, bmRes) =
            callTool(
                "batch_tasks",
                buildJsonObject {
                    put("ids", json.parseToJsonElement("""["$qaTaskId"]"""))
                    put("action", "move_list")
                    put("listId", listId)
                },
            )
        assertFalse(bmErr)
        assertEquals(1, bmRes["affected"]!!.jsonPrimitive.int)

        // search_tasks with priority & tag filters
        val (stErr, stRes) =
            callTool(
                "search_tasks",
                buildJsonObject {
                    put("priority", 2)
                    put("tag", "高数")
                },
            )
        assertFalse(stErr)
        assertEquals(1, stRes["total"]!!.jsonPrimitive.int)

        // delete_list moves task back to inbox
        val (dlErr, dlRes) = callTool("delete_list", buildJsonObject { put("id", listId) })
        assertFalse(dlErr)
        assertEquals(1, dlRes["movedTasksToInbox"]!!.jsonPrimitive.int)

        // batch delete -> list_trash -> restore_trash
        val (bdErr, _) =
            callTool(
                "batch_tasks",
                buildJsonObject {
                    put("ids", json.parseToJsonElement("""["$qaTaskId"]"""))
                    put("action", "delete")
                },
            )
        assertFalse(bdErr)

        val (ltErr, ltRes) = callTool("list_trash", buildJsonObject { put("type", "task") })
        assertFalse(ltErr)
        assertTrue(ltRes["items"]!!.jsonArray.any { it.jsonObject["id"]!!.jsonPrimitive.content == qaTaskId })

        val (rtErr, rtRes) = callTool("restore_trash", buildJsonObject { put("id", qaTaskId) })
        assertFalse(rtErr)
        assertTrue(rtRes["restored"]!!.jsonPrimitive.boolean)

        // 4. single-step undo_change (list_changes / redo_change removed)
        // restore_trash modified the same task as batch delete, so single-step undo safely rejects it
        val (staleUndoErr, _) = callTool("undo_change")
        assertTrue(staleUndoErr)

        val (bcErr, _) =
            callTool(
                "batch_tasks",
                buildJsonObject {
                    put("ids", json.parseToJsonElement("""["$qaTaskId"]"""))
                    put("action", "complete")
                },
            )
        assertFalse(bcErr)

        val (uErr, uRes) = callTool("undo_change")
        assertFalse(uErr)
        assertTrue(uRes["undone"]!!.jsonPrimitive.boolean)
        assertTrue(uRes["changeSetId"]!!.jsonPrimitive.content.isNotBlank())

        val (u2Err, _) = callTool("undo_change")
        assertTrue(u2Err)

        // 5. event CRUD + find_free_slots (use an empty date outside DemoData's semester)
        val (seErr, seRes) =
            callTool(
                "save_event",
                buildJsonObject {
                    put("title", "小组讨论")
                    put("start", "2027-03-01 10:00")
                    put("end", "2027-03-01 12:00")
                    put("location", "工学一号馆")
                },
            )
        assertFalse(seErr)
        val evId = seRes["event"]!!.jsonObject["id"]!!.jsonPrimitive.content

        val (leErr, leRes) =
            callTool(
                "list_events",
                buildJsonObject {
                    put("from", "2027-03-01")
                    put("to", "2027-03-01")
                },
            )
        assertFalse(leErr)
        assertEquals(1, leRes["total"]!!.jsonPrimitive.int)

        val (fsErr, fsRes) =
            callTool(
                "find_free_slots",
                buildJsonObject {
                    put("from", "2027-03-01")
                    put("to", "2027-03-01")
                    put("dayStart", "08:00")
                    put("dayEnd", "14:00")
                    put("minMinutes", 60)
                },
            )
        assertFalse(fsErr)
        val slots =
            fsRes["days"]!!
                .jsonArray[0]
                .jsonObject["freeSlots"]!!
                .jsonArray
        assertEquals(2, slots.size)
        assertEquals("08:00", slots[0].jsonObject["start"]!!.jsonPrimitive.content)
        assertEquals("10:00", slots[0].jsonObject["end"]!!.jsonPrimitive.content)
        assertEquals("12:00", slots[1].jsonObject["start"]!!.jsonPrimitive.content)
        assertEquals("14:00", slots[1].jsonObject["end"]!!.jsonPrimitive.content)

        val (deErr, deRes) = callTool("delete_event", buildJsonObject { put("id", evId) })
        assertFalse(deErr)
        assertTrue(deRes["deleted"]!!.jsonPrimitive.boolean)

        // 6. course exception + delete_course cascades
        val (scErr, scRes) =
            callTool(
                "save_course",
                buildJsonObject {
                    put("name", "线性代数")
                    put("dayOfWeek", 2)
                    put("startPeriod", 1)
                    put("endPeriod", 2)
                    put("weeks", json.parseToJsonElement("[1,2,3]"))
                },
            )
        assertFalse(scErr)
        val courseId = scRes["id"]!!.jsonPrimitive.content

        val (exErr, exRes) =
            callTool(
                "save_course_exception",
                buildJsonObject {
                    put("courseId", courseId)
                    put("week", 2)
                    put("type", "CANCEL")
                },
            )
        assertFalse(exErr)
        val exId = exRes["exception"]!!.jsonObject["id"]!!.jsonPrimitive.content

        val (dcErr, dcRes) = callTool("delete_course", buildJsonObject { put("id", courseId) })
        assertFalse(dcErr)
        assertEquals(1, dcRes["removedExceptions"]!!.jsonPrimitive.int)
        assertFalse(
            app.repo.snapshot.value
                .live()
                .exceptions
                .any { it.id == exId },
        )

        // 7. campus refresh & classrooms degrade gracefully when unsupported
        val (rcErr, rcRes) = callTool("refresh_campus_data", buildJsonObject { put("target", "grades") })
        assertFalse(rcErr)
        assertFalse(rcRes["supported"]!!.jsonPrimitive.boolean)

        val (qcErr, qcRes) = callTool("query_free_classrooms")
        assertFalse(qcErr)
        assertFalse(qcRes["supported"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun chunkedBodyRejectsOverflowNegativeAndMalformedSizes() {
        fun sendRaw(rawRequest: String): String =
            Socket("127.0.0.1", server.boundPort).use { sock ->
                sock.soTimeout = 5_000
                val out = sock.getOutputStream()
                out.write(rawRequest.toByteArray(Charsets.US_ASCII))
                out.flush()
                sock
                    .getInputStream()
                    .bufferedReader(Charsets.UTF_8)
                    .readLine()
                    .orEmpty()
            }

        for (chunkBody in listOf(
            "3\r\nabc\r\n7ffffffd\r\n",
            "1\r\na\r\n7fffffff\r\n",
            "ffffffff\r\n",
            "10000000000000000\r\n",
        )) {
            val raw = "POST / HTTP/1.1\r\nHost: 127.0.0.1\r\nTransfer-Encoding: chunked\r\n\r\n$chunkBody"
            val statusLine = sendRaw(raw)
            assertTrue("Expected 413 for chunk body [$chunkBody] but got: $statusLine", statusLine.contains(" 413 "))
        }

        for (chunkBody in listOf("-1\r\n", "+1\r\n", "xyz\r\n")) {
            val raw = "POST / HTTP/1.1\r\nHost: 127.0.0.1\r\nTransfer-Encoding: chunked\r\n\r\n$chunkBody"
            val statusLine = sendRaw(raw)
            assertTrue("Expected 400 for chunk body [$chunkBody] but got: $statusLine", statusLine.contains(" 400 "))
        }

        // Valid chunked JSON-RPC request with chunk extension, leading zeros, and trailer still succeeds
        val part1 = """{"jsonrpc":"2.0","id":1,"""
        val part2 = """"method":"ping"}"""
        val validChunked =
            buildString {
                append("POST /mcp HTTP/1.1\r\n")
                append("Host: 127.0.0.1\r\n")
                append("Authorization: Bearer $token\r\n")
                append("Content-Type: application/json\r\n")
                append("Transfer-Encoding: chunked\r\n")
                append("\r\n")
                append("00${part1.length.toString(16)};ext=val\r\n")
                append(part1)
                append("\r\n")
                append("${part2.length.toString(16)}\r\n")
                append(part2)
                append("\r\n")
                append("0;final=1\r\n")
                append("X-Trailer: ok\r\n")
                append("\r\n")
            }
        val validStatus = sendRaw(validChunked)
        assertTrue("Expected 200 for valid chunked MCP request but got: $validStatus", validStatus.contains(" 200 "))
    }

    @Test
    fun listCoursesEmitsAcademicTermAndIsReferenceFlags() =
        runBlocking {
            val baseSem = app.repo.snapshot.value.currentSemester!!
            val termSem =
                Semester(
                    id = "sem-term-202601",
                    name = "2026-2027-1",
                    week1Monday = baseSem.week1Monday,
                    totalWeeks = 20,
                    isCurrent = false,
                    isReference = false,
                    academicTerm = "202601",
                )
            val refSem =
                Semester(
                    id = "sem-ref-partner",
                    name = "伴侣课表",
                    week1Monday = baseSem.week1Monday,
                    totalWeeks = 18,
                    isCurrent = false,
                    isReference = true,
                    academicTerm = "202602",
                )
            app.repo.commit(
                ChangeSet(
                    id = "cs-mcp-semesters",
                    description = "添加测试学期",
                    source = Source.MANUAL,
                    createdAt = 1000L,
                    changes =
                        listOf(
                            Change.Add(termSem),
                            Change.Add(refSem),
                        ),
                ),
            )
            val (isErr, res) = callTool("list_courses")
            assertFalse(isErr)
            val semesters = res["semesters"]!!.jsonArray.map { it.jsonObject }
            val defaultObj = semesters.single { it["id"]!!.jsonPrimitive.content == baseSem.id }
            assertFalse(defaultObj.containsKey("academicTerm"))
            assertFalse(defaultObj.containsKey("isReference"))

            val termObj = semesters.single { it["id"]!!.jsonPrimitive.content == "sem-term-202601" }
            assertEquals("202601", termObj["academicTerm"]!!.jsonPrimitive.content)
            assertFalse(termObj.containsKey("isReference"))

            val refObj = semesters.single { it["id"]!!.jsonPrimitive.content == "sem-ref-partner" }
            assertEquals("202602", refObj["academicTerm"]!!.jsonPrimitive.content)
            assertTrue(refObj["isReference"]!!.jsonPrimitive.boolean)
        }

    private fun testEvalItem(
        pdm: String,
        courseName: String,
        teacherName: String,
        evaluated: Boolean,
    ): EvalItem =
        EvalItem(
            pdm = pdm,
            wjdm = "w1",
            term = "202601",
            targetType = "",
            evalType = "",
            targetId = pdm,
            targetCode = pdm,
            teacherName = teacherName,
            coursePlatformId = "",
            courseName = courseName,
            linkCode = "",
            linkName = "",
            scheduleType = "",
            requireImpression = false,
            minScoreForReason = null,
            maxScoreForReason = null,
            impressionRatio = "",
            impressionLabel = "",
            hasComment = false,
            commentLabel = "",
            questionnaireType = "",
            surveyIndicator = "",
            evaluatedCount = if (evaluated) 1 else 0,
            evaluated = evaluated,
        )
}
