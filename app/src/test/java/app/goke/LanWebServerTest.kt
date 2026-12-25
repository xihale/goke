package app.goke

import androidx.test.core.app.ApplicationProvider
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.parcel.ParcelPlaceHighlight
import app.goke.core.sync.SyncCodec
import app.goke.core.sync.WireRecord
import app.goke.core.util.Ids
import app.goke.core.util.MintJson
import app.goke.data.Settings
import app.goke.lanweb.LanWebServer
import app.goke.lanweb.McpStatusPayload
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(application = SmokeTestApp::class, sdk = [35])
class LanWebServerTest {
    private lateinit var app: SmokeTestApp
    private lateinit var server: LanWebServer
    private val fakeClock = AtomicLong(1_700_000_000_000L)
    private val activityCount = AtomicInteger(0)
    private var currentPin = "482913"
    private var fakeNow: LocalDateTime = LocalDateTime.of(2026, 9, 2, 12, 0)
    private var fakeSettings: Settings = Settings(workStudyHourlyWage = 25.0f, workStudyOnePeriodOneHour = false)
    private var fakeMcpStatus: McpStatusPayload = McpStatusPayload.unavailable(toolCount = 12)

    private val testAssets =
        mapOf(
            "lanweb/app/index.html" to "<!doctype html><html></html>".toByteArray(),
            "lanweb/app/app.css" to "body{}".toByteArray(),
            "lanweb/app/js/main.js" to "console.log('ok');".toByteArray(),
            "lanweb/app/icon.svg" to "<svg/>".toByteArray(),
            "lanweb/app/icon.png" to byteArrayOf(1, 2, 3),
            "lanweb/app/manifest.webmanifest" to "{}".toByteArray(),
        )

    @Before
    fun setUp() =
        runBlocking {
            app = ApplicationProvider.getApplicationContext()
            app.repo.load()
            server =
                LanWebServer(
                    repo = app.repo,
                    assetOpener = { path -> testAssets[path]?.let(::ByteArrayInputStream) },
                    host = "127.0.0.1",
                    port = 0,
                    pinProvider = { currentPin },
                    onActivity = { activityCount.incrementAndGet() },
                    clock = { fakeClock.get() },
                    settingsProvider = { fakeSettings },
                    nowProvider = { fakeNow },
                    mcpStatusProvider = { fakeMcpStatus },
                )
            server.start()
        }

    @After
    fun tearDown() {
        server.stop()
    }

    private fun baseUrl(): String = "http://127.0.0.1:${server.boundPort}"

    private fun request(
        method: String,
        path: String,
        body: String? = null,
        bearer: String? = null,
    ): HttpResult {
        val conn = (URL("${baseUrl()}$path").openConnection() as HttpURLConnection)
        conn.requestMethod = method
        if (bearer != null) conn.setRequestProperty("Authorization", "Bearer $bearer")
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        val headers = conn.headerFields.filterKeys { it != null }.mapKeys { it.key!!.lowercase() }
        conn.disconnect()
        return HttpResult(code, headers, text)
    }

    private fun login(pin: String = currentPin): String {
        val res = request("POST", "/api/v1/login", """{"username":"lan","password":"$pin"}""")
        assertEquals(200, res.code)
        val obj = MintJson.parseToJsonElement(res.body).jsonObject
        return obj["token"]!!.jsonPrimitive.content
    }

    @Test
    fun modeAndStaticAssetsWithTraversalGuard() {
        val mode = request("GET", "/api/v1/mode")
        assertEquals(200, mode.code)
        val modeObj = MintJson.parseToJsonElement(mode.body).jsonObject
        assertEquals("lan", modeObj["mode"]!!.jsonPrimitive.content)
        assertEquals("pin", modeObj["auth"]!!.jsonPrimitive.content)

        val index = request("GET", "/")
        assertEquals(200, index.code)
        assertEquals("text/html; charset=utf-8", index.header("content-type"))
        assertEquals("nosniff", index.header("x-content-type-options"))
        assertEquals("DENY", index.header("x-frame-options"))
        assertEquals("no-cache", index.header("cache-control"))
        assertEquals(
            "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; object-src 'none'; base-uri 'self'; frame-ancestors 'none'",
            index.header("content-security-policy"),
        )

        assertEquals("application/javascript; charset=utf-8", request("GET", "/app/js/main.js").header("content-type"))
        assertEquals("text/css; charset=utf-8", request("GET", "/app/app.css").header("content-type"))
        assertEquals("image/svg+xml", request("GET", "/app/icon.svg").header("content-type"))
        assertEquals("image/png", request("GET", "/app/icon.png").header("content-type"))
        assertEquals("application/manifest+json; charset=utf-8", request("GET", "/app/manifest.webmanifest").header("content-type"))

        // 路径穿越尝试必须被拒绝（使用原始 Socket 绕过 HttpURLConnection 客户端规范化）
        for (evil in listOf("/app/../secret.txt", "/app/js/../../secret.txt", "/app/%2e%2e/secret.txt", "/app/..\\secret")) {
            Socket("127.0.0.1", server.boundPort).use { sock ->
                val out = sock.getOutputStream()
                out.write("GET $evil HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
                val statusLine = sock.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 403 for $evil but got: $statusLine", statusLine.contains(" 403 "))
            }
        }
    }

    @Test
    fun pinAuthLockoutMePasswordAndLogout() {
        assertEquals(401, request("GET", "/api/v1/me").code)

        // 连续 5 次错误连接码均返回 401，第 6 次触发 30 秒 429 锁定
        repeat(5) {
            val bad = request("POST", "/api/v1/login", """{"password":"000000"}""")
            assertEquals(401, bad.code)
        }
        val locked = request("POST", "/api/v1/login", """{"password":"$currentPin"}""")
        assertEquals(429, locked.code)
        assertEquals(
            "too_many_attempts",
            MintJson
                .parseToJsonElement(locked.body)
                .jsonObject["error"]!!
                .jsonPrimitive.content,
        )

        // 超过 30 秒后解锁，正确连接码可正常登录
        fakeClock.addAndGet(30_001L)
        val loginRes = request("POST", "/api/v1/login", """{"username":"lan","password":"$currentPin"}""")
        assertEquals(200, loginRes.code)
        val loginJson = MintJson.parseToJsonElement(loginRes.body).jsonObject
        val token = loginJson["token"]!!.jsonPrimitive.content
        val user = loginJson["user"]!!.jsonObject
        assertTrue(user["id"]!!.jsonPrimitive.long > 0L)
        assertEquals("user", user["role"]!!.jsonPrimitive.content)
        assertEquals("lan", user["mode"]!!.jsonPrimitive.content)

        val beforeActivity = activityCount.get()
        val meRes = request("GET", "/api/v1/me", bearer = token)
        assertEquals(200, meRes.code)
        val meJson = MintJson.parseToJsonElement(meRes.body).jsonObject
        assertEquals("本机 (局域网)", meJson["username"]!!.jsonPrimitive.content)
        assertEquals("user", meJson["role"]!!.jsonPrimitive.content)
        assertEquals("lan", meJson["mode"]!!.jsonPrimitive.content)
        assertTrue(activityCount.get() > beforeActivity)

        val pwRes = request("POST", "/api/v1/me/password", """{"oldPassword":"a","newPassword":"b"}""", bearer = token)
        assertEquals(400, pwRes.code)
        assertEquals(
            "unsupported",
            MintJson
                .parseToJsonElement(pwRes.body)
                .jsonObject["error"]!!
                .jsonPrimitive.content,
        )

        val logoutRes = request("POST", "/api/v1/logout", bearer = token)
        assertEquals(204, logoutRes.code)
        assertEquals(401, request("GET", "/api/v1/me", bearer = token).code)
    }

    @Test
    fun syncPullPaginationAndUndoTombstone() =
        runBlocking {
            val t1 = Task(Ids.next(), "待办一")
            val t2 = Task(Ids.next(), "待办二")
            val cs1 = ChangeSet(Ids.next(), "本地新增", Source.MANUAL, fakeClock.get(), listOf(Change.Add(t1), Change.Add(t2)))
            app.repo.commit(cs1)

            val token = login()
            val page1 = request("GET", "/api/v1/sync/pull?since=0&limit=2", bearer = token)
            assertEquals(200, page1.code)
            val p1 = MintJson.parseToJsonElement(page1.body).jsonObject
            assertEquals(2, p1["records"]!!.jsonArray.size)
            assertTrue(p1["more"]!!.jsonPrimitive.boolean)
            val c1 = p1["cursor"]!!.jsonPrimitive.long

            val page2 = request("GET", "/api/v1/sync/pull?since=$c1&limit=10", bearer = token)
            assertEquals(200, page2.code)
            val p2 = MintJson.parseToJsonElement(page2.body).jsonObject
            assertFalse(p2["more"]!!.jsonPrimitive.boolean)
            val c2 = p2["cursor"]!!.jsonPrimitive.long
            assertTrue(c2 > c1)

            // 无新变更时，cursor 保持等于 since
            val page3 = request("GET", "/api/v1/sync/pull?since=$c2&limit=10", bearer = token)
            val p3 = MintJson.parseToJsonElement(page3.body).jsonObject
            assertEquals(0, p3["records"]!!.jsonArray.size)
            assertEquals(c2, p3["cursor"]!!.jsonPrimitive.long)

            // 手机端撤销新增后，pull 应发出对应记录的墓碑
            assertTrue(app.repo.undo(cs1.id))
            val afterUndo = request("GET", "/api/v1/sync/pull?since=$c2&limit=50", bearer = token)
            val undoArr = MintJson.parseToJsonElement(afterUndo.body).jsonObject["records"]!!.jsonArray
            val tombIds =
                undoArr
                    .filter { it.jsonObject["deletedAt"]?.let { d -> d.toString() != "null" } == true }
                    .map { it.jsonObject["id"]!!.jsonPrimitive.content }
                    .toSet()
            assertTrue(t1.id in tombIds)
            assertTrue(t2.id in tombIds)
        }

    @Test
    fun syncPushLwwCreatesUndoableChangeSet() =
        runBlocking {
            val token = login()
            val newTask = Task(id = "web-task-1", title = "来自电脑的新待办", updatedAt = fakeClock.get() + 1000L)
            val wireNew = SyncCodec.encode(newTask)
            val pushBody = """{"records":[${MintJson.encodeToString(WireRecord.serializer(), wireNew)}]}"""

            val res1 = request("POST", "/api/v1/sync/push", pushBody, bearer = token)
            assertEquals(200, res1.code)
            val r1 = MintJson.parseToJsonElement(res1.body).jsonObject
            assertEquals(listOf("web-task-1"), r1["accepted"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(0, r1["rejected"]!!.jsonArray.size)
            assertTrue(r1["cursor"]!!.jsonPrimitive.long > 0L)

            val saved =
                app.repo.snapshot.value
                    .find("web-task-1") as? Task
            assertNotNull(saved)
            assertEquals("来自电脑的新待办", saved!!.title)

            // 验证产生了可撤销的「电脑端编辑」历史记录
            app.repo.ensureHistoryLoaded()
            val op =
                app.repo.history.value
                    .firstOrNull { it.description == "电脑端编辑" }
            assertNotNull(op)
            assertTrue(app.repo.undoable(op!!))

            // 推送旧时间戳记录应被 LWW 拒绝并返回服务端当前版本
            val staleTask = saved.copy(title = "过期修改", updatedAt = saved.updatedAt - 500L)
            val staleBody = """{"records":[${MintJson.encodeToString(WireRecord.serializer(), SyncCodec.encode(staleTask))}]}"""
            val res2 = request("POST", "/api/v1/sync/push", staleBody, bearer = token)
            assertEquals(200, res2.code)
            val r2 = MintJson.parseToJsonElement(res2.body).jsonObject
            assertEquals(0, r2["accepted"]!!.jsonArray.size)
            assertEquals(1, r2["rejected"]!!.jsonArray.size)
            assertEquals(
                "来自电脑的新待办",
                (
                    app.repo.snapshot.value
                        .find("web-task-1") as Task
                ).title,
            )

            // 在手机端撤销该次电脑端编辑后，记录被移除
            assertTrue(app.repo.undo(op.id))
            assertNull(
                app.repo.snapshot.value
                    .find("web-task-1"),
            )
        }

    @Test
    fun syncRoundTripsUnifiedTaskCourseFieldsAndWorkStudySummary() =
        runBlocking {
            val token = login()
            val existingSem =
                app.repo.snapshot.value
                    .live()
                    .currentSemester
            val sem =
                (existingSem ?: Semester(id = "sem-ws-1", name = "2026 秋", week1Monday = LocalDate.of(2026, 8, 31)))
                    .copy(
                        name = "2026 秋",
                        week1Monday = LocalDate.of(2026, 8, 31),
                        totalWeeks = 20,
                        isCurrent = true,
                        updatedAt = maxOf(fakeClock.get(), existingSem?.updatedAt ?: 0L) + 10L,
                    )
            val shiftCourse =
                Course(
                    id = "course-shift-1",
                    semesterId = sem.id,
                    name = "图书馆排班",
                    room = "总馆一楼",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(1, 2),
                    kind = EventKind.SHIFT,
                    startTime = LocalTime.of(8, 30),
                    endTime = LocalTime.of(10, 30),
                    remindPersistent = true,
                    remindMinutesList = listOf(10, 30),
                    updatedAt = fakeClock.get() + 20L,
                )
            val examCourse =
                Course(
                    id = "course-exam-1",
                    semesterId = sem.id,
                    name = "高等数学期末",
                    room = "教二-301",
                    dayOfWeek = 3,
                    startPeriod = 3,
                    endPeriod = 4,
                    weeks = setOf(1),
                    kind = EventKind.EXAM,
                    startTime = LocalTime.of(14, 0),
                    endTime = LocalTime.of(16, 0),
                    updatedAt = fakeClock.get() + 30L,
                )
            val parentTask =
                Task(
                    id = "task-parent-1",
                    title = "提交实验报告",
                    dropped = true,
                    done = true,
                    remindPersistent = true,
                    remindMinutesList = listOf(5, 15),
                    courseId = examCourse.id,
                    dueBeforeNextClass = true,
                    extra = mapOf(Task.EXTRA_COURSE_WEEK to "3"),
                    updatedAt = fakeClock.get() + 40L,
                )
            val subtask =
                Task(
                    id = "task-sub-1",
                    title = "整理数据图表",
                    parentId = parentTask.id,
                    updatedAt = fakeClock.get() + 50L,
                )
            val parcelPlace = "大学城西四东侧3号丰巢智能快递柜"
            val parcelTask =
                Task(
                    id = "task-parcel-1",
                    title = "顺丰快递取件",
                    source = Source.PARCEL,
                    extra =
                        mapOf(
                            "code" to "12-3-4567",
                            "place" to parcelPlace,
                            "company" to "顺丰",
                            "windowStart" to "09:00",
                            "windowEnd" to "21:00",
                        ),
                    updatedAt = fakeClock.get() + 60L,
                )

            val wireList =
                listOf(sem, shiftCourse, examCourse, parentTask, subtask, parcelTask)
                    .map { SyncCodec.encode(it) }
            val pushJson =
                wireList.joinToString(prefix = """{"records":[""", postfix = "]}") {
                    MintJson.encodeToString(WireRecord.serializer(), it)
                }
            val pushRes = request("POST", "/api/v1/sync/push", pushJson, bearer = token)
            assertEquals(200, pushRes.code)
            val pushObj = MintJson.parseToJsonElement(pushRes.body).jsonObject
            assertEquals(6, pushObj["accepted"]!!.jsonArray.size)

            val savedParent =
                app.repo.snapshot.value
                    .find(parentTask.id) as Task
            assertTrue(savedParent.dropped)
            assertTrue(savedParent.remindPersistent)
            assertEquals(listOf(5, 15), savedParent.remindMinutesList)
            assertEquals(3, savedParent.courseWeek)

            val savedShift =
                app.repo.snapshot.value
                    .find(shiftCourse.id) as Course
            assertEquals(EventKind.SHIFT, savedShift.kind)
            assertEquals(LocalTime.of(8, 30), savedShift.startTime)
            assertEquals(LocalTime.of(10, 30), savedShift.endTime)

            val pullRes = request("GET", "/api/v1/sync/pull?since=0&limit=100", bearer = token)
            assertEquals(200, pullRes.code)
            val pullObj = MintJson.parseToJsonElement(pullRes.body).jsonObject

            val highlights = pullObj["parcelHighlights"]!!.jsonObject
            assertEquals(
                ParcelPlaceHighlight.extractKeyLocation(parcelPlace),
                highlights[parcelTask.id]!!.jsonPrimitive.content,
            )

            // 2026-08-31 (week 1 Monday) is in August; week 2 Monday is 2026-09-07 (September), after fakeNow=2026-09-02
            val ws = pullObj["workStudy"]!!.jsonObject
            assertEquals("2026-09", ws["month"]!!.jsonPrimitive.content)
            assertEquals(25.0, ws["hourlyWage"]!!.jsonPrimitive.double, 1e-4)
            assertEquals(0.0, ws["workedHours"]!!.jsonPrimitive.double, 1e-4)
            assertEquals(2.0, ws["totalHours"]!!.jsonPrimitive.double, 1e-4)
            assertEquals(50.0, ws["estimatedWage"]!!.jsonPrimitive.double, 1e-4)
            val shifts = ws["shifts"]!!.jsonArray
            assertEquals(1, shifts.size)
            val firstShift = shifts[0].jsonObject
            assertEquals(shiftCourse.id, firstShift["courseId"]!!.jsonPrimitive.content)
            assertEquals("2026-09-07", firstShift["date"]!!.jsonPrimitive.content)
            assertEquals("08:30", firstShift["startTime"]!!.jsonPrimitive.content)
            assertEquals("10:30", firstShift["endTime"]!!.jsonPrimitive.content)
            assertFalse(firstShift["worked"]!!.jsonPrimitive.boolean)
        }

    @Test
    fun mcpStatusRequiresAuthAndReportsStoppedOrRunning() {
        assertEquals(401, request("GET", "/api/v1/mcp/status").code)

        val token = login()

        // Stopped MCP state never crashes and returns canonical schema
        fakeMcpStatus = McpStatusPayload.unavailable(toolCount = 18)
        val stoppedRes = request("GET", "/api/v1/mcp/status", bearer = token)
        assertEquals(200, stoppedRes.code)
        val stoppedObj = MintJson.parseToJsonElement(stoppedRes.body).jsonObject
        assertFalse(stoppedObj["running"]!!.jsonPrimitive.boolean)
        assertEquals("127.0.0.1", stoppedObj["host"]!!.jsonPrimitive.content)
        assertEquals(17530, stoppedObj["port"]!!.jsonPrimitive.int)
        assertEquals("http://127.0.0.1:17530/mcp", stoppedObj["endpoint"]!!.jsonPrimitive.content)
        assertTrue(stoppedObj["lanEndpoint"] is JsonNull)
        assertFalse(stoppedObj["allowLan"]!!.jsonPrimitive.boolean)
        assertFalse(stoppedObj["hasToken"]!!.jsonPrimitive.boolean)
        assertEquals("", stoppedObj["mcpServersJson"]!!.jsonPrimitive.content)
        assertEquals(18, stoppedObj["toolCount"]!!.jsonPrimitive.int)

        // Running MCP state with LAN enabled
        fakeMcpStatus =
            McpStatusPayload(
                running = true,
                host = "192.168.1.23",
                port = 17530,
                endpoint = "http://192.168.1.23:17530/mcp",
                lanEndpoint = "http://192.168.1.23:17530/mcp",
                allowLan = true,
                hasToken = true,
                mcpServersJson = """{"mcpServers":{"goke":{"type":"http"}}}""",
                toolCount = 24,
            )
        val runningRes = request("GET", "/api/v1/mcp/status", bearer = token)
        assertEquals(200, runningRes.code)
        val runningObj = MintJson.parseToJsonElement(runningRes.body).jsonObject
        assertTrue(runningObj["running"]!!.jsonPrimitive.boolean)
        assertEquals("192.168.1.23", runningObj["host"]!!.jsonPrimitive.content)
        assertEquals(17530, runningObj["port"]!!.jsonPrimitive.int)
        assertEquals("http://192.168.1.23:17530/mcp", runningObj["endpoint"]!!.jsonPrimitive.content)
        assertEquals("http://192.168.1.23:17530/mcp", runningObj["lanEndpoint"]!!.jsonPrimitive.content)
        assertTrue(runningObj["allowLan"]!!.jsonPrimitive.boolean)
        assertTrue(runningObj["hasToken"]!!.jsonPrimitive.boolean)
        assertTrue(runningObj["mcpServersJson"]!!.jsonPrimitive.content.contains("mcpServers"))
        assertEquals(24, runningObj["toolCount"]!!.jsonPrimitive.int)
    }

    @Test
    fun passiveSyncAndMcpStatusSkipActivityWhileActiveCallsRecordActivity() {
        val token = login()
        val baseline = activityCount.get()

        // 被动轮询不刷新活跃时间
        assertEquals(200, request("GET", "/api/v1/sync/pull?since=0&limit=50&passive=1", bearer = token).code)
        assertEquals(baseline, activityCount.get())

        assertEquals(200, request("GET", "/api/v1/sync/pull?since=0&limit=50&passive=true", bearer = token).code)
        assertEquals(baseline, activityCount.get())

        assertEquals(200, request("GET", "/api/v1/mcp/status?passive=1", bearer = token).code)
        assertEquals(baseline, activityCount.get())

        // 主动请求（手动同步、手动刷新 MCP、推送）刷新活跃时间，兼容旧版浏览器
        assertEquals(200, request("GET", "/api/v1/sync/pull?since=0&limit=50", bearer = token).code)
        assertEquals(baseline + 1, activityCount.get())

        assertEquals(200, request("GET", "/api/v1/mcp/status", bearer = token).code)
        assertEquals(baseline + 2, activityCount.get())

        assertEquals(200, request("POST", "/api/v1/sync/push", """{"records":[]}""", bearer = token).code)
        assertEquals(baseline + 3, activityCount.get())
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

        // Valid chunked request with chunk extension, leading zeros, and trailer still succeeds
        val part1 = """{"username":"lan","""
        val part2 = """"password":"$currentPin"}"""
        val validChunked =
            buildString {
                append("POST /api/v1/login HTTP/1.1\r\n")
                append("Host: 127.0.0.1\r\n")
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
        assertTrue("Expected 200 for valid chunked login but got: $validStatus", validStatus.contains(" 200 "))
    }

    @Test
    fun syncPushPromotesUserModifiedOnImportedCourseAcademicEditOnly() =
        runBlocking {
            val semId =
                app.repo.snapshot.value
                    .live()
                    .currentSemester!!
                    .id
            val importedCourse =
                Course(
                    id = "jxfw-course-1",
                    semesterId = semId,
                    name = "线性代数",
                    teacher = "张老师",
                    room = "教一-101",
                    dayOfWeek = 2,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(1, 2, 3, 4),
                    colorIndex = 0,
                    remindMinutes = null,
                    source = Source.IMPORT,
                    userModified = false,
                )
            app.repo.commit(
                ChangeSet(
                    id = Ids.next(),
                    description = "导入课程",
                    source = Source.IMPORT,
                    createdAt = fakeClock.get(),
                    changes = listOf(Change.Add(importedCourse)),
                ),
            )
            val savedInitial =
                app.repo.snapshot.value
                    .find(importedCourse.id) as Course
            assertFalse(savedInitial.userModified)

            val token = login()

            // 1. 仅修改颜色与提醒（非教务核心字段）不应置 userModified = true
            val prefEdit =
                savedInitial.copy(
                    colorIndex = 4,
                    remindMinutes = 15,
                    remindMinutesList = listOf(15),
                    remindPersistent = true,
                    updatedAt = savedInitial.updatedAt + 1L,
                )
            val prefBody = """{"records":[${MintJson.encodeToString(WireRecord.serializer(), SyncCodec.encode(prefEdit))}]}"""
            val prefRes = request("POST", "/api/v1/sync/push", prefBody, bearer = token)
            assertEquals(200, prefRes.code)
            val prefObj = MintJson.parseToJsonElement(prefRes.body).jsonObject
            assertEquals(listOf(importedCourse.id), prefObj["accepted"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(0, prefObj["rejected"]!!.jsonArray.size)

            val savedAfterPref =
                app.repo.snapshot.value
                    .find(importedCourse.id) as Course
            assertFalse(savedAfterPref.userModified)
            assertEquals(4, savedAfterPref.colorIndex)
            assertEquals(listOf(15), savedAfterPref.remindMinutesList)

            val prefCommitted = prefObj["records"]!!.jsonArray.single().jsonObject
            assertEquals(savedAfterPref.updatedAt, prefCommitted["updatedAt"]!!.jsonPrimitive.long)
            assertFalse(prefCommitted["data"]!!.jsonObject["userModified"]!!.jsonPrimitive.boolean)

            // 2. 修改教室（教务核心字段）应由服务端提升 userModified = true 并随 PushResponse.records 返回
            val academicEdit =
                savedAfterPref.copy(
                    room = "教二-202",
                    userModified = false,
                    updatedAt = savedAfterPref.updatedAt + 1L,
                )
            val academicBody = """{"records":[${MintJson.encodeToString(WireRecord.serializer(), SyncCodec.encode(academicEdit))}]}"""
            val academicRes = request("POST", "/api/v1/sync/push", academicBody, bearer = token)
            assertEquals(200, academicRes.code)
            val academicObj = MintJson.parseToJsonElement(academicRes.body).jsonObject
            assertEquals(listOf(importedCourse.id), academicObj["accepted"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(0, academicObj["rejected"]!!.jsonArray.size)

            val savedAfterAcademic =
                app.repo.snapshot.value
                    .find(importedCourse.id) as Course
            assertTrue(savedAfterAcademic.userModified)
            assertEquals("教二-202", savedAfterAcademic.room)

            val academicCommitted = academicObj["records"]!!.jsonArray.single().jsonObject
            assertEquals(savedAfterAcademic.updatedAt, academicCommitted["updatedAt"]!!.jsonPrimitive.long)
            assertTrue(academicCommitted["data"]!!.jsonObject["userModified"]!!.jsonPrimitive.boolean)

            // 3. 常规教务同步（forceReset = false）不覆盖桌面端已编辑的课程
            val normalReconcile =
                JxfwSync.reconcileAcademicCourses(
                    snap = app.repo.snapshot.value,
                    semesterId = semId,
                    scopePrefix = "jxfw-",
                    wantCourses = listOf(importedCourse),
                    forceReset = false,
                )
            assertTrue(normalReconcile.isEmpty())

            // 4. 强制重置同步（forceReset = true）行为保持不变
            val forceReconcile =
                JxfwSync.reconcileAcademicCourses(
                    snap = app.repo.snapshot.value,
                    semesterId = semId,
                    scopePrefix = "jxfw-",
                    wantCourses = listOf(importedCourse),
                    forceReset = true,
                )
            assertEquals(1, forceReconcile.size)
            val resetAfter = (forceReconcile.single() as Change.Modify).after as Course
            assertFalse(resetAfter.userModified)
            assertEquals("教一-101", resetAfter.room)
        }

    @Test
    fun syncPushReturnsCommittedTimestampsForClockSkewFollowUpAndUndo() =
        runBlocking {
            val semId =
                app.repo.snapshot.value
                    .live()
                    .currentSemester!!
                    .id
            val baseCourse =
                Course(
                    id = "course-skew-1",
                    semesterId = semId,
                    name = "数据结构",
                    room = "A101",
                    dayOfWeek = 3,
                    startPeriod = 3,
                    endPeriod = 4,
                    weeks = setOf(1, 2, 3),
                    source = Source.IMPORT,
                )
            app.repo.commit(
                ChangeSet(
                    id = Ids.next(),
                    description = "初始课程",
                    source = Source.IMPORT,
                    createdAt = fakeClock.get(),
                    changes = listOf(Change.Add(baseCourse)),
                ),
            )
            val initial =
                app.repo.snapshot.value
                    .find(baseCourse.id) as Course
            val token = login()

            // 模拟电脑端时钟落后手机端 60 秒
            val pcClock = initial.updatedAt - 60_000L

            // 第一次编辑：客户端用 max(pcClock, local.updatedAt + 1)
            val edit1 =
                initial.copy(
                    room = "B201",
                    updatedAt = maxOf(pcClock, initial.updatedAt + 1L),
                )
            val res1 =
                request(
                    "POST",
                    "/api/v1/sync/push",
                    """{"records":[${MintJson.encodeToString(WireRecord.serializer(), SyncCodec.encode(edit1))}]}""",
                    bearer = token,
                )
            assertEquals(200, res1.code)
            val obj1 = MintJson.parseToJsonElement(res1.body).jsonObject
            assertEquals(0, obj1["rejected"]!!.jsonArray.size)
            val committed1 = obj1["records"]!!.jsonArray.single().jsonObject
            val committed1UpdatedAt = committed1["updatedAt"]!!.jsonPrimitive.long
            val saved1 =
                app.repo.snapshot.value
                    .find(baseCourse.id) as Course
            assertEquals(saved1.updatedAt, committed1UpdatedAt)
            assertTrue(committed1UpdatedAt >= pcClock + 60_000L)

            // 紧接着第二次编辑（电脑时钟仍落后 59 秒）：使用服务端返回的 committed1UpdatedAt + 1
            val edit2 =
                saved1.copy(
                    room = "B202",
                    updatedAt = maxOf(pcClock + 1_000L, committed1UpdatedAt + 1L),
                )
            val res2 =
                request(
                    "POST",
                    "/api/v1/sync/push",
                    """{"records":[${MintJson.encodeToString(WireRecord.serializer(), SyncCodec.encode(edit2))}]}""",
                    bearer = token,
                )
            assertEquals(200, res2.code)
            val obj2 = MintJson.parseToJsonElement(res2.body).jsonObject
            assertEquals(listOf(baseCourse.id), obj2["accepted"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(0, obj2["rejected"]!!.jsonArray.size)
            val committed2UpdatedAt =
                obj2["records"]!!
                    .jsonArray
                    .single()
                    .jsonObject["updatedAt"]!!
                    .jsonPrimitive.long
            val saved2 =
                app.repo.snapshot.value
                    .find(baseCourse.id) as Course
            assertEquals("B202", saved2.room)
            assertEquals(saved2.updatedAt, committed2UpdatedAt)

            // 紧接着撤销第二次编辑（电脑时钟仍落后 58 秒）：使用 committed2UpdatedAt + 1
            val undo2 =
                saved1.copy(
                    updatedAt = maxOf(pcClock + 2_000L, committed2UpdatedAt + 1L),
                )
            val res3 =
                request(
                    "POST",
                    "/api/v1/sync/push",
                    """{"records":[${MintJson.encodeToString(WireRecord.serializer(), SyncCodec.encode(undo2))}]}""",
                    bearer = token,
                )
            assertEquals(200, res3.code)
            val obj3 = MintJson.parseToJsonElement(res3.body).jsonObject
            assertEquals(listOf(baseCourse.id), obj3["accepted"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(0, obj3["rejected"]!!.jsonArray.size)
            assertEquals(
                "B201",
                (
                    app.repo.snapshot.value
                        .find(baseCourse.id) as Course
                ).room,
            )
        }

    private data class HttpResult(
        val code: Int,
        val headers: Map<String, List<String>>,
        val body: String,
    ) {
        fun header(name: String): String? = headers[name.lowercase()]?.firstOrNull()
    }
}
