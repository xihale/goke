package app.goke.lanweb

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.Record
import app.goke.core.model.Recurrence
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.parcel.ParcelPlaceHighlight
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.EventExpander
import app.goke.core.recurrence.EventOccurrence
import app.goke.core.subscription.SubscribedEvent
import app.goke.core.sync.SyncCodec
import app.goke.core.sync.WireRecord
import app.goke.core.todo.QuickAdd
import app.goke.core.todo.QuickAddResult
import app.goke.core.todo.QuickToken
import app.goke.core.todo.QuickTokenKind
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import app.goke.core.util.MintJson
import app.goke.core.workstudy.WorkStudyLogic
import app.goke.core.workstudy.WorkStudyMonthSummary
import app.goke.data.Repository
import app.goke.data.Settings
import app.goke.http.BadRequestException
import app.goke.http.HttpRequest
import app.goke.http.LocalTcpServer
import app.goke.http.PayloadTooLargeException
import app.goke.http.readHttpRequest
import app.goke.http.writeHeadResponse
import app.goke.http.writeResponse
import app.goke.mcp.McpPrefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.TreeMap
import java.util.concurrent.atomic.AtomicLong

@Serializable
internal data class McpStatusPayload(
    val running: Boolean,
    val host: String,
    val port: Int,
    val endpoint: String,
    val lanEndpoint: String?,
    val allowLan: Boolean,
    val hasToken: Boolean,
    val mcpServersJson: String,
    val toolCount: Int,
) {
    companion object {
        fun unavailable(toolCount: Int = 0): McpStatusPayload =
            McpStatusPayload(
                running = false,
                host = "127.0.0.1",
                port = McpPrefs.DEFAULT_PORT,
                endpoint = "http://127.0.0.1:${McpPrefs.DEFAULT_PORT}/mcp",
                lanEndpoint = null,
                allowLan = false,
                hasToken = false,
                mcpServersJson = "",
                toolCount = toolCount,
            )
    }
}

/**
 * 局域网电脑端控制台 HTTP 服务端：基于 [LocalTcpServer]，提供静态 Web 资源、
 * 6 位连接码登录、以及与云端服务端协议一致的增量同步接口（写入走 [Repository.commit]，支持手机端撤销）。
 */
internal class LanWebServer(
    private val repo: Repository,
    private val assetOpener: (String) -> InputStream?,
    private val host: String = "0.0.0.0",
    private val port: Int = DEFAULT_PORT,
    private val pinProvider: () -> String,
    private val onActivity: () -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    private val ids: IdGenerator = Ids,
    private val settingsProvider: () -> Settings = { Settings() },
    private val shiftCourseTitle: () -> String = { WorkStudyLogic.DEFAULT_COURSE_TITLE },
    private val nowProvider: () -> LocalDateTime = LocalDateTime::now,
    private val subscribedEventsProvider: () -> List<SubscribedEvent> = { emptyList() },
    private val mcpStatusProvider: () -> McpStatusPayload = { McpStatusPayload.unavailable() },
    private val parcelKeyLocationExtractor: (String) -> String = ParcelPlaceHighlight::extractKeyLocation,
    private val workStudySummarizer: (
        Snapshot,
        YearMonth,
        Double,
        String,
        Boolean,
        LocalDateTime,
    ) -> WorkStudyMonthSummary = WorkStudyLogic::summarizeMonth,
    private val subscribedEventsExpander: (
        List<Event>,
        LocalDate,
        LocalDate,
    ) -> List<EventOccurrence> = EventExpander::occurrences,
) {
    private val tcpServer =
        LocalTcpServer(
            host = host,
            port = port,
            maxConcurrentConnections = MAX_CONCURRENT_CONNECTIONS,
            onClient = ::handleClient,
        )

    private val sessionUserId: Long = nextSessionId(clock())
    private val random = SecureRandom()
    private val activeTokens = LinkedHashMap<String, Long>(16, 0.75f, true)
    private val rateLimiter =
        PinRateLimiter(
            maxAttempts = MAX_PIN_FAILS,
            lockoutMs = LOCKOUT_MS,
            entryTtlMs = RATE_LIMIT_ENTRY_TTL_MS,
            maxBuckets = MAX_RATE_LIMIT_BUCKETS,
        )
    private val syncMutex = Mutex()
    private val seqTracker = SessionSeqTracker(clock)
    private val parcelCacheLock = Any()
    private var parcelHighlightsCache: CachedParcelHighlights? = null
    private var parcelHighlightsRevSeq: Long = 0L
    private val workStudyCacheLock = Any()
    private var workStudyCache: CachedWorkStudy? = null
    private var workStudyRevSeq: Long = 0L
    private val subscribedEventsCacheLock = Any()
    private var subscribedEventsCache: CachedSubscribedEvents? = null
    private var subscribedEventsRevSeq: Long = 0L

    internal val reconcileDiffCount: Int
        get() = seqTracker.reconcileDiffCount

    val boundPort: Int
        get() = tcpServer.boundPort

    val isRunning: Boolean
        get() = tcpServer.isRunning

    fun start() {
        tcpServer.start()
    }

    fun stop() {
        tcpServer.stop()
        synchronized(activeTokens) { activeTokens.clear() }
    }

    private suspend fun handleClient(client: Socket) {
        client.use { sock ->
            sock.soTimeout = SOCKET_TIMEOUT_MS
            val clientIp = sock.inetAddress?.hostAddress ?: "unknown"
            val input = BufferedInputStream(sock.getInputStream())
            val output = sock.getOutputStream()
            val req =
                try {
                    readHttpRequest(input, output)
                } catch (_: PayloadTooLargeException) {
                    writeApiError(output, 413, "Payload Too Large", "too_large", "请求体太大")
                    return
                } catch (_: BadRequestException) {
                    writeApiError(output, 400, "Bad Request", "bad_request", "Bad Request")
                    return
                } catch (_: Throwable) {
                    return
                } ?: return

            if (req.method == "OPTIONS") {
                writeResponse(output, 204, "No Content", extraHeaders = securityHeaders(), body = ByteArray(0))
                return
            }

            if (req.path.startsWith("/api/")) {
                handleApi(req, clientIp, output)
            } else {
                handleStatic(req, output)
            }
        }
    }

    private fun handleStatic(
        req: HttpRequest,
        output: OutputStream,
    ) {
        if (req.method != "GET" && req.method != "HEAD") {
            writeResponse(
                output,
                405,
                "Method Not Allowed",
                extraHeaders = securityHeaders() + ("Allow" to "GET, HEAD"),
                contentType = "text/plain; charset=utf-8",
                body = "Method Not Allowed".toByteArray(),
            )
            return
        }

        if (req.path != "/" && !req.path.startsWith("/app/")) {
            writeResponse(
                output,
                404,
                "Not Found",
                extraHeaders = securityHeaders(),
                contentType = "text/plain; charset=utf-8",
                body = "Not Found".toByteArray(),
            )
            return
        }

        val assetPath = sanitizeAppAssetPath(req.path)
        if (assetPath == null) {
            writeResponse(
                output,
                403,
                "Forbidden",
                extraHeaders = securityHeaders(),
                contentType = "text/plain; charset=utf-8",
                body = "Forbidden".toByteArray(),
            )
            return
        }

        val bytes =
            try {
                assetOpener(assetPath)?.use { it.readBytes() }
            } catch (_: IOException) {
                null
            }
        if (bytes == null) {
            writeResponse(
                output,
                404,
                "Not Found",
                extraHeaders = securityHeaders(),
                contentType = "text/plain; charset=utf-8",
                body = "Not Found".toByteArray(),
            )
            return
        }

        val headers = securityHeaders() + ("Cache-Control" to "no-cache")
        val mime = mimeTypeFor(assetPath)
        if (req.method == "HEAD") {
            writeHeadResponse(output, 200, "OK", headers, mime, bytes.size)
        } else {
            writeResponse(output, 200, "OK", headers, mime, bytes)
        }
    }

    private suspend fun handleApi(
        req: HttpRequest,
        clientIp: String,
        output: OutputStream,
    ) {
        when {
            req.method == "GET" && req.path == "/api/v1/mode" -> {
                val payload =
                    buildJsonObject {
                        put("mode", "lan")
                        put("auth", "pin")
                    }
                writeApiJson(output, 200, "OK", payload)
            }

            req.method == "POST" && req.path == "/api/v1/login" -> {
                handleLogin(req, clientIp, output)
            }

            req.method == "POST" && req.path == "/api/v1/logout" -> {
                val token = requireAuth(req, output) ?: return
                onActivity()
                revokeToken(token)
                writeResponse(
                    output,
                    204,
                    "No Content",
                    extraHeaders = apiHeaders(),
                    body = ByteArray(0),
                )
            }

            req.method == "GET" && req.path == "/api/v1/me" -> {
                requireAuth(req, output) ?: return
                onActivity()
                repo.ready.first { it }
                val cursor =
                    syncMutex.withLock {
                        seqTracker.reconcile(repo.snapshot.value)
                        seqTracker.currentSeq
                    }
                val payload =
                    buildJsonObject {
                        put("id", sessionUserId)
                        put("username", LAN_USERNAME)
                        put("role", "user")
                        put("mode", "lan")
                        put("cursor", cursor)
                    }
                writeApiJson(output, 200, "OK", payload)
            }

            req.method == "POST" && req.path == "/api/v1/me/password" -> {
                requireAuth(req, output) ?: return
                onActivity()
                writeApiError(
                    output,
                    400,
                    "Bad Request",
                    "unsupported",
                    "局域网临时会话不支持修改密码",
                )
            }

            req.method == "GET" && req.path == "/api/v1/mcp/status" -> {
                requireAuth(req, output) ?: return
                if (!isPassiveRequest(req)) onActivity()
                handleMcpStatus(output)
            }

            req.method == "GET" && req.path == "/api/v1/sync/pull" -> {
                requireAuth(req, output) ?: return
                if (!isPassiveRequest(req)) onActivity()
                handlePull(req, output)
            }

            req.method == "POST" && req.path == "/api/v1/sync/push" -> {
                requireAuth(req, output) ?: return
                onActivity()
                handlePush(req, output)
            }

            req.method == "POST" && req.path == "/api/v1/tasks/parse" -> {
                requireAuth(req, output) ?: return
                onActivity()
                handleTaskParse(req, output)
            }

            else -> {
                writeApiError(output, 404, "Not Found", "not_found", "接口不存在")
            }
        }
    }

    private fun isPassiveRequest(req: HttpRequest): Boolean {
        val raw = req.queryParams["passive"]?.trim() ?: return false
        return raw == "1" || raw.equals("true", ignoreCase = true)
    }

    private fun handleLogin(
        req: HttpRequest,
        clientIp: String,
        output: OutputStream,
    ) {
        val now = clock()
        if (rateLimiter.isBlocked(clientIp, now)) {
            writeApiError(
                output,
                429,
                "Too Many Requests",
                "too_many_attempts",
                "尝试次数过多，请 30 秒后再试",
                extraHeaders = listOf("Retry-After" to (LOCKOUT_MS / 1000L).toString()),
            )
            return
        }

        val body =
            runCatching {
                MintJson.decodeFromString(LoginRequest.serializer(), req.body.toString(Charsets.UTF_8))
            }.getOrNull()
        if (body == null) {
            writeApiError(output, 400, "Bad Request", "bad_request", "请求格式不正确")
            return
        }

        val expectedPin = pinProvider()
        val providedPin = body.password.trim()
        val pinMatch =
            expectedPin.isNotEmpty() &&
                MessageDigest.isEqual(
                    providedPin.toByteArray(Charsets.UTF_8),
                    expectedPin.toByteArray(Charsets.UTF_8),
                )
        if (!pinMatch) {
            rateLimiter.recordFailure(clientIp, now)
            writeApiError(output, 401, "Unauthorized", "invalid_credentials", "连接码不正确")
            return
        }

        rateLimiter.reset(clientIp)
        onActivity()
        val token = generateToken()
        issueToken(token, now)

        val payload =
            buildJsonObject {
                put("token", token)
                putJsonObject("user") {
                    put("id", sessionUserId)
                    put("username", LAN_USERNAME)
                    put("role", "user")
                    put("mode", "lan")
                }
            }
        writeApiJson(output, 200, "OK", payload)
    }

    private fun handleMcpStatus(output: OutputStream) {
        val status = runCatching { mcpStatusProvider() }.getOrElse { McpStatusPayload.unavailable() }
        val jsonBytes = MintJson.encodeToString(McpStatusPayload.serializer(), status).toByteArray(Charsets.UTF_8)
        writeResponse(output, 200, "OK", extraHeaders = apiHeaders(), contentType = JSON_CONTENT_TYPE, body = jsonBytes)
    }

    private suspend fun handlePull(
        req: HttpRequest,
        output: OutputStream,
    ) {
        val since = req.queryParams["since"]?.toLongOrNull() ?: 0L
        val rawLimit = req.queryParams["limit"]?.toIntOrNull()
        val limit =
            when {
                rawLimit == null || rawLimit <= 0 -> DEFAULT_PULL_LIMIT
                rawLimit > MAX_PULL_LIMIT -> MAX_PULL_LIMIT
                else -> rawLimit
            }
        val reqParcelRev = req.queryParams["parcelHighlightsRev"]?.trim()?.takeIf { it.isNotEmpty() }
        val reqWorkStudyRev = req.queryParams["workStudyRev"]?.trim()?.takeIf { it.isNotEmpty() }
        val reqSubscribedRev = req.queryParams["subscribedEventsRev"]?.trim()?.takeIf { it.isNotEmpty() }

        repo.ready.first { it }
        val slice =
            syncMutex.withLock {
                val snapshot = repo.snapshot.value
                seqTracker.reconcile(snapshot)
                val (page, more) = seqTracker.sincePage(since, limit)
                val cursor = if (page.isEmpty()) since else page.last().seq
                PullSlice(snapshot = snapshot, page = page, cursor = cursor, more = more)
            }

        val wireRecords = slice.page.map { SyncCodec.encode(it.record).copy(seq = it.seq) }
        val parcelCached = getOrComputeParcelHighlights(slice.snapshot)
        val workStudyCached = getOrComputeWorkStudy(slice.snapshot)
        val subscribedCached = getOrComputeSubscribedEvents()

        val isIncremental = since > 0L
        val includeParcelHighlights = !isIncremental || reqParcelRev != parcelCached.rev
        val includeWorkStudy = !isIncremental || reqWorkStudyRev != workStudyCached.rev
        val includeSubscribedEvents = !isIncremental || reqSubscribedRev != subscribedCached.rev

        val resp =
            PullResponse(
                records = wireRecords,
                cursor = slice.cursor,
                more = slice.more,
                parcelHighlights = if (includeParcelHighlights) parcelCached.highlights else null,
                workStudy = if (includeWorkStudy) workStudyCached.summary else null,
                parcelHighlightsRev = parcelCached.rev,
                workStudyRev = workStudyCached.rev,
                subscribedEvents = if (includeSubscribedEvents) subscribedCached.items else null,
                subscribedEventsRev = subscribedCached.rev,
            )
        val jsonBytes = PullResponseJson.encodeToString(PullResponse.serializer(), resp).toByteArray(Charsets.UTF_8)
        writeResponse(output, 200, "OK", extraHeaders = apiHeaders(), contentType = JSON_CONTENT_TYPE, body = jsonBytes)
    }

    private fun getOrComputeParcelHighlights(snapshot: Snapshot): CachedParcelHighlights =
        synchronized(parcelCacheLock) {
            val cached = parcelHighlightsCache
            if (cached != null && (cached.snapshot === snapshot || cached.tasksRef === snapshot.tasks)) {
                return cached
            }
            val computed = buildParcelHighlights(snapshot)
            val rev =
                if (cached != null && cached.highlights == computed) {
                    cached.rev
                } else {
                    parcelHighlightsRevSeq += 1L
                    parcelHighlightsRevSeq.toString()
                }
            val next =
                CachedParcelHighlights(
                    snapshot = snapshot,
                    tasksRef = snapshot.tasks,
                    highlights = computed,
                    rev = rev,
                )
            parcelHighlightsCache = next
            next
        }

    private fun buildParcelHighlights(snapshot: Snapshot): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (task in snapshot.live().tasks) {
            val rawPlace =
                task.extra["place"]?.takeIf { it.isNotBlank() }
                    ?: task.extra["pickupPlace"]?.takeIf { it.isNotBlank() }
                    ?: continue
            if (task.source != Source.PARCEL && "code" !in task.extra && "pickupCode" !in task.extra) continue
            val keyLocation = parcelKeyLocationExtractor(rawPlace)
            if (keyLocation.isNotBlank()) {
                out[task.id] = keyLocation
            }
        }
        return out
    }

    private fun getOrComputeWorkStudy(snapshot: Snapshot): CachedWorkStudy =
        synchronized(workStudyCacheLock) {
            val st = settingsProvider()
            val hourlyWage = st.workStudyHourlyWage.toDouble()
            val onePeriodOneHour = st.workStudyOnePeriodOneHour
            val courseTitle = shiftCourseTitle()
            val now = nowProvider()
            val month = YearMonth.from(now)

            val cached = workStudyCache
            if (cached != null &&
                (
                    cached.snapshot === snapshot ||
                        (
                            cached.semestersRef === snapshot.semesters &&
                                cached.coursesRef === snapshot.courses &&
                                cached.exceptionsRef === snapshot.exceptions
                        )
                ) &&
                cached.hourlyWage == hourlyWage &&
                cached.onePeriodOneHour == onePeriodOneHour &&
                cached.courseTitle == courseTitle &&
                cached.month == month &&
                !now.isBefore(cached.validFromInclusive) &&
                now.isBefore(cached.validUntilExclusive)
            ) {
                return cached
            }

            val summary =
                workStudySummarizer(
                    snapshot,
                    month,
                    hourlyWage,
                    courseTitle,
                    onePeriodOneHour,
                    now,
                )
            var maxWorkedEnd: LocalDateTime? = null
            var minUnworkedEnd: LocalDateTime? = null
            for (shift in summary.shifts) {
                val shiftEnd = LocalDateTime.of(shift.date, shift.endTime)
                if (shift.worked) {
                    if (maxWorkedEnd == null || shiftEnd.isAfter(maxWorkedEnd)) {
                        maxWorkedEnd = shiftEnd
                    }
                } else {
                    if (minUnworkedEnd == null || shiftEnd.isBefore(minUnworkedEnd)) {
                        minUnworkedEnd = shiftEnd
                    }
                }
            }
            val monthStart = month.atDay(1).atStartOfDay()
            val nextMonthStart = month.plusMonths(1).atDay(1).atStartOfDay()
            val validFromInclusive =
                if (maxWorkedEnd != null && maxWorkedEnd.isAfter(monthStart)) maxWorkedEnd else monthStart
            val validUntilExclusive =
                if (minUnworkedEnd != null && minUnworkedEnd.isBefore(nextMonthStart)) minUnworkedEnd else nextMonthStart

            val pullSummary = buildWorkStudySummary(summary, onePeriodOneHour)
            val rev =
                if (cached != null && cached.summary == pullSummary) {
                    cached.rev
                } else {
                    workStudyRevSeq += 1L
                    workStudyRevSeq.toString()
                }
            val next =
                CachedWorkStudy(
                    snapshot = snapshot,
                    semestersRef = snapshot.semesters,
                    coursesRef = snapshot.courses,
                    exceptionsRef = snapshot.exceptions,
                    hourlyWage = hourlyWage,
                    onePeriodOneHour = onePeriodOneHour,
                    courseTitle = courseTitle,
                    month = month,
                    validFromInclusive = validFromInclusive,
                    validUntilExclusive = validUntilExclusive,
                    summary = pullSummary,
                    rev = rev,
                )
            workStudyCache = next
            next
        }

    private fun getOrComputeSubscribedEvents(): CachedSubscribedEvents =
        synchronized(subscribedEventsCacheLock) {
            val today = nowProvider().toLocalDate()
            val cached = subscribedEventsCache
            val overlaysResult = runCatching { subscribedEventsProvider() }
            if (overlaysResult.isFailure) {
                return CachedSubscribedEvents(
                    overlays = emptyList(),
                    today = today,
                    items = emptyList(),
                    rev = cached?.rev ?: "0",
                )
            }
            val overlays = overlaysResult.getOrThrow()
            if (cached != null && cached.today == today && (cached.overlays === overlays || cached.overlays == overlays)) {
                return cached
            }
            val computed = buildSubscribedEvents(overlays, today)
            val rev =
                if (cached != null && cached.items == computed) {
                    cached.rev
                } else {
                    subscribedEventsRevSeq += 1L
                    subscribedEventsRevSeq.toString()
                }
            val next =
                CachedSubscribedEvents(
                    overlays = overlays,
                    today = today,
                    items = computed,
                    rev = rev,
                )
            subscribedEventsCache = next
            next
        }

    private fun buildSubscribedEvents(
        overlays: List<SubscribedEvent>,
        today: LocalDate,
    ): List<SubscribedOverlayPullItem> {
        if (overlays.isEmpty()) return emptyList()
        val from = today.minusDays(7)
        val to = today.plusDays(30)
        val metaById = overlays.associateBy { it.event.id }
        val occurrences = subscribedEventsExpander(overlays.map { it.event }, from, to)
        val out = ArrayList<SubscribedOverlayPullItem>(occurrences.size)
        for (occ in occurrences) {
            val meta = metaById[occ.event.id] ?: continue
            val allDay = occ.event.allDay
            var d = occ.start.toLocalDate()
            val last =
                if (allDay) {
                    occ.end.toLocalDate()
                } else if (occ.end.toLocalTime() == java.time.LocalTime.MIDNIGHT && occ.end.isAfter(occ.start)) {
                    occ.end.toLocalDate().minusDays(1)
                } else {
                    occ.end.toLocalDate()
                }
            while (!d.isAfter(last) && !d.isAfter(to)) {
                if (!d.isBefore(from)) {
                    out.add(
                        SubscribedOverlayPullItem(
                            id = "${occ.event.id}@$d",
                            subscriptionId = meta.subscriptionId,
                            subscriptionTitle = meta.subscriptionTitle,
                            title = occ.event.title,
                            date = d.toString(),
                            startTime = if (allDay) "" else occ.start.format(HHMM_FORMAT),
                            endTime = if (allDay) "" else occ.end.format(HHMM_FORMAT),
                            allDay = allDay,
                            location = occ.event.location,
                            note = occ.event.note,
                            colorIndex = occ.event.colorIndex,
                            readOnly = true,
                        ),
                    )
                }
                d = d.plusDays(1)
            }
        }
        return out
    }

    private fun buildWorkStudySummary(
        summary: WorkStudyMonthSummary,
        onePeriodOneHour: Boolean,
    ): WorkStudyPullSummary =
        WorkStudyPullSummary(
            month = summary.month.toString(),
            hourlyWage = summary.hourlyWage,
            onePeriodOneHour = onePeriodOneHour,
            workedHours = summary.workedHours,
            workedWage = summary.workedWage,
            totalHours = summary.totalHours,
            estimatedWage = summary.estimatedWage,
            shifts =
                summary.shifts.map { shift ->
                    WorkStudyShiftItem(
                        courseId = shift.courseId,
                        week = shift.week,
                        date = shift.date.toString(),
                        startPeriod = shift.startPeriod,
                        endPeriod = shift.endPeriod,
                        startTime = shift.startTime.format(HHMM_FORMAT),
                        endTime = shift.endTime.format(HHMM_FORMAT),
                        hours = shift.hours,
                        worked = shift.worked,
                    )
                },
        )

    private suspend fun handlePush(
        req: HttpRequest,
        output: OutputStream,
    ) {
        val body =
            runCatching {
                MintJson.decodeFromString(PushRequest.serializer(), req.body.toString(Charsets.UTF_8))
            }.getOrNull()
        if (body == null) {
            writeApiError(output, 400, "Bad Request", "bad_request", "请求格式不正确")
            return
        }
        if (body.records.size > MAX_PUSH_BATCH) {
            writeApiError(output, 400, "Bad Request", "batch_too_large", "一次最多推送 1000 条记录")
            return
        }

        val decodedPairs = ArrayList<Pair<WireRecord, Record>>(body.records.size)
        for (w in body.records) {
            if (w.id.isBlank() || w.id.length > 64 || w.kind.isBlank() || w.kind.length > 32 || w.updatedAt <= 0) {
                writeApiError(output, 400, "Bad Request", "bad_record", "记录格式不正确：${w.id}")
                return
            }
            val decoded = SyncCodec.decode(w)?.withMeta(w.updatedAt, w.deletedAt)
            if (decoded == null || decoded.id != w.id) {
                writeApiError(output, 400, "Bad Request", "bad_record", "记录格式不正确：${w.id}")
                return
            }
            decodedPairs += w to decoded
        }

        repo.ready.first { it }
        val resp =
            syncMutex.withLock {
                seqTracker.reconcile(repo.snapshot.value)
                val currentById =
                    repo.snapshot.value
                        .allRecords()
                        .associateByTo(HashMap()) { it.id }

                val accepted = mutableListOf<String>()
                val rejected = mutableListOf<WireRecord>()
                val changes = mutableListOf<Change>()

                for ((wire, incoming) in decodedPairs) {
                    val local = currentById[incoming.id]
                    if (local != null && sameRecordState(local, incoming)) {
                        accepted += wire.id
                        continue
                    }
                    if (local != null && incoming.updatedAt <= local.updatedAt) {
                        val seq = seqTracker.seqOf(local.id) ?: seqTracker.currentSeq
                        rejected += SyncCodec.encode(local).copy(seq = seq)
                        continue
                    }
                    val normalized = normalizeIncomingRecord(local, incoming)
                    val change = buildChange(local, normalized)
                    if (change != null) {
                        changes += change
                        currentById[normalized.id] = normalized
                    }
                    accepted += wire.id
                }

                if (changes.isNotEmpty()) {
                    val cs =
                        ChangeSet(
                            id = ids.next(),
                            description = "电脑端编辑",
                            source = Source.MANUAL,
                            createdAt = clock(),
                            changes = changes,
                        )
                    repo.commit(cs)
                    seqTracker.reconcile(repo.snapshot.value)
                }

                val committedSnap = repo.snapshot.value
                val committed =
                    accepted
                        .distinct()
                        .mapNotNull { id ->
                            committedSnap.find(id)?.let { rec ->
                                SyncCodec.encode(rec).copy(seq = seqTracker.seqOf(rec.id) ?: seqTracker.currentSeq)
                            }
                        }

                PushResponse(
                    accepted = accepted,
                    rejected = rejected,
                    cursor = seqTracker.currentSeq,
                    records = committed,
                )
            }

        val jsonBytes = MintJson.encodeToString(PushResponse.serializer(), resp).toByteArray(Charsets.UTF_8)
        writeResponse(output, 200, "OK", extraHeaders = apiHeaders(), contentType = JSON_CONTENT_TYPE, body = jsonBytes)
    }

    private suspend fun handleTaskParse(
        req: HttpRequest,
        output: OutputStream,
    ) {
        val body =
            runCatching {
                MintJson.decodeFromString(TaskParseRequest.serializer(), req.body.toString(Charsets.UTF_8))
            }.getOrNull()
        if (body == null) {
            writeApiError(output, 400, "Bad Request", "bad_request", "请求格式不正确")
            return
        }

        repo.ready.first { it }
        val snapshot = repo.snapshot.value.live()
        val now = nowProvider()
        val config = settingsProvider().quickAddConfig
        val ignored =
            body.ignoredTokens
                .mapNotNull { token ->
                    val kind = QuickTokenKind.entries.firstOrNull { it.name.equals(token.kind.trim(), ignoreCase = true) }
                    val text = token.text
                    if (kind != null && text.isNotEmpty()) QuickToken(text, kind) else null
                }.toSet()

        val rawText = body.text
        val isMultiline = body.multiline || rawText.contains('\n') || rawText.contains('\r')
        val items =
            if (rawText.isBlank()) {
                emptyList()
            } else if (isMultiline) {
                QuickAdd.parseLines(rawText, now, config, ignored).map { batchItem ->
                    toTaskParseItem(batchItem.result, batchItem.parentIndex, snapshot, now)
                }
            } else {
                listOf(toTaskParseItem(QuickAdd.parse(rawText, now, config, ignored), null, snapshot, now))
            }

        val resp =
            TaskParseResponse(
                mode = if (isMultiline) "multiline" else "single",
                item = if (!isMultiline) items.firstOrNull() else null,
                items = items,
            )
        val jsonBytes = MintJson.encodeToString(TaskParseResponse.serializer(), resp).toByteArray(Charsets.UTF_8)
        writeResponse(output, 200, "OK", extraHeaders = apiHeaders(), contentType = JSON_CONTENT_TYPE, body = jsonBytes)
    }

    private fun toTaskParseItem(
        parsed: QuickAddResult,
        parentIndex: Int?,
        snapshot: Snapshot,
        now: LocalDateTime,
    ): TaskParseItem {
        val matchedList =
            parsed.listName?.let { name ->
                snapshot.lists.firstOrNull { it.name == name }
                    ?: snapshot.lists.firstOrNull { it.name.equals(name, ignoreCase = true) }
            }
        val matchedCourse = matchCourseForParse(snapshot, parsed.courseName)
        val nextClassDue =
            if (matchedCourse != null) {
                val sem =
                    snapshot.semesters.firstOrNull { it.id == matchedCourse.semesterId }
                        ?: snapshot.currentSemester
                sem?.let {
                    CourseExpander.nextOccurrence(it, snapshot.courses, snapshot.exceptions, matchedCourse.id, now)?.start
                }
            } else {
                null
            }
        val blockStart = if (matchedCourse == null) parsed.blockStart else null
        val blockMinutes = if (matchedCourse == null && blockStart != null) parsed.blockMinutes?.takeIf { it > 0 } else null
        val effectiveBlockStart = if (blockMinutes != null) blockStart else null
        return TaskParseItem(
            title = parsed.title,
            due = parsed.due?.format(ISO_LOCAL_DT_FORMAT),
            dueHasTime = parsed.dueHasTime,
            blockStart = effectiveBlockStart?.format(ISO_LOCAL_DT_FORMAT),
            blockMinutes = blockMinutes,
            priority = parsed.priority,
            listName = parsed.listName,
            listId = matchedList?.id,
            tags = parsed.tags,
            courseName = parsed.courseName,
            courseId = matchedCourse?.id,
            courseDisplayName = matchedCourse?.name,
            nextClassDue = nextClassDue?.format(ISO_LOCAL_DT_FORMAT),
            dueBeforeNextClass = matchedCourse != null,
            remindMinutes = parsed.remindMinutesList.firstOrNull(),
            remindMinutesList = parsed.remindMinutesList,
            remindPersistent = parsed.remindPersistent,
            repeat = parsed.repeat,
            tokens = parsed.tokens.map { TaskParseToken(text = it.text, kind = it.kind.name) },
            parentIndex = parentIndex,
        )
    }

    private fun matchCourseForParse(
        snapshot: Snapshot,
        name: String?,
    ): Course? =
        name?.takeIf { it.isNotBlank() }?.let { n ->
            val semId = snapshot.currentSemester?.id
            val base = snapshot.courses.filter { !it.isExam }
            val scoped = if (semId != null) base.filter { it.semesterId == semId }.ifEmpty { base } else base
            scoped.firstOrNull { it.name.replace(" ", "") == n }
                ?: scoped.firstOrNull { it.name.contains(n, ignoreCase = true) }
                ?: snapshot.courses.firstOrNull { it.name.replace(" ", "") == n }
                ?: snapshot.courses.firstOrNull { it.name.contains(n, ignoreCase = true) }
        }

    private fun normalizeIncomingRecord(
        local: Record?,
        incoming: Record,
    ): Record {
        if (local is Course && incoming is Course && incoming.deletedAt == null) {
            val markUserModified =
                incoming.userModified ||
                    local.userModified ||
                    (local.source == Source.IMPORT && JxfwSync.hasAcademicFieldDiff(local, incoming))
            if (markUserModified != incoming.userModified) {
                return incoming.copy(userModified = markUserModified)
            }
        }
        return incoming
    }

    private fun buildChange(
        local: Record?,
        incoming: Record,
    ): Change? =
        when {
            local == null && incoming.deletedAt == null -> {
                Change.Add(incoming)
            }

            local == null -> {
                Change.Remove(incoming)
            }

            local.deletedAt == null && incoming.deletedAt != null -> {
                Change.Remove(local)
            }

            local.withMeta(0, null) == incoming.withMeta(0, null) && local.deletedAt == incoming.deletedAt -> {
                null
            }

            else -> {
                Change.Modify(local, incoming)
            }
        }

    private fun sameRecordState(
        local: Record,
        incoming: Record,
    ): Boolean =
        local.updatedAt == incoming.updatedAt &&
            (local.deletedAt == null) == (incoming.deletedAt == null) &&
            local.withMeta(0, null) == incoming.withMeta(0, null)

    private fun requireAuth(
        req: HttpRequest,
        output: OutputStream,
    ): String? {
        val header = req.headers["authorization"]
        if (header.isNullOrBlank() || !header.startsWith("Bearer ", ignoreCase = true)) {
            writeApiError(output, 401, "Unauthorized", "unauthorized", "请先登录")
            return null
        }
        val token = header.substring("Bearer ".length).trim()
        if (token.isEmpty() || !isValidToken(token, clock())) {
            writeApiError(output, 401, "Unauthorized", "unauthorized", "登录已失效，请重新登录")
            return null
        }
        return token
    }

    private fun issueToken(
        token: String,
        nowMs: Long,
    ) {
        synchronized(activeTokens) {
            pruneExpiredTokensLocked(nowMs)
            while (activeTokens.size >= MAX_ACTIVE_TOKENS) {
                val it = activeTokens.entries.iterator()
                if (!it.hasNext()) break
                it.next()
                it.remove()
            }
            activeTokens[token] = nowMs + TOKEN_TTL_MS
        }
    }

    private fun isValidToken(
        token: String,
        nowMs: Long,
    ): Boolean {
        synchronized(activeTokens) {
            val expiresAt = activeTokens[token] ?: return false
            if (nowMs >= expiresAt) {
                activeTokens.remove(token)
                return false
            }
            activeTokens[token] = nowMs + TOKEN_TTL_MS
            return true
        }
    }

    private fun revokeToken(token: String) {
        synchronized(activeTokens) {
            activeTokens.remove(token)
        }
    }

    private fun pruneExpiredTokensLocked(nowMs: Long) {
        val it = activeTokens.entries.iterator()
        while (it.hasNext()) {
            if (nowMs >= it.next().value) {
                it.remove()
            }
        }
    }

    private fun generateToken(): String {
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun writeApiJson(
        out: OutputStream,
        status: Int,
        reason: String,
        payload: JsonElement,
        extraHeaders: List<Pair<String, String>> = emptyList(),
    ) {
        val bytes = MintJson.encodeToString(JsonElement.serializer(), payload).toByteArray(Charsets.UTF_8)
        writeResponse(
            out = out,
            status = status,
            reason = reason,
            extraHeaders = apiHeaders() + extraHeaders,
            contentType = JSON_CONTENT_TYPE,
            body = bytes,
        )
    }

    private fun writeApiError(
        out: OutputStream,
        status: Int,
        reason: String,
        code: String,
        message: String,
        extraHeaders: List<Pair<String, String>> = emptyList(),
    ) {
        val payload =
            buildJsonObject {
                put("error", code)
                put("message", message)
            }
        writeApiJson(out, status, reason, payload, extraHeaders)
    }

    private fun apiHeaders(): List<Pair<String, String>> = securityHeaders() + ("Cache-Control" to "no-store")

    private fun securityHeaders(): List<Pair<String, String>> =
        listOf(
            "X-Content-Type-Options" to "nosniff",
            "X-Frame-Options" to "DENY",
            "Referrer-Policy" to "no-referrer",
            "Content-Security-Policy" to CSP_POLICY,
        )

    @Serializable
    private data class LoginRequest(
        val username: String = "",
        val password: String = "",
        val deviceName: String = "",
    )

    @Serializable
    private data class WorkStudyShiftItem(
        val courseId: String,
        val week: Int,
        val date: String,
        val startPeriod: Int,
        val endPeriod: Int,
        val startTime: String,
        val endTime: String,
        val hours: Double,
        val worked: Boolean,
    )

    @Serializable
    private data class WorkStudyPullSummary(
        val month: String,
        val hourlyWage: Double,
        val onePeriodOneHour: Boolean,
        val workedHours: Double,
        val workedWage: Double,
        val totalHours: Double,
        val estimatedWage: Double,
        val shifts: List<WorkStudyShiftItem>,
    )

    private class PullSlice(
        val snapshot: Snapshot,
        val page: List<SessionSeqTracker.Entry>,
        val cursor: Long,
        val more: Boolean,
    )

    private class CachedParcelHighlights(
        val snapshot: Snapshot,
        val tasksRef: List<Task>,
        val highlights: Map<String, String>,
        val rev: String,
    )

    private class CachedWorkStudy(
        val snapshot: Snapshot,
        val semestersRef: List<Semester>,
        val coursesRef: List<Course>,
        val exceptionsRef: List<CourseException>,
        val hourlyWage: Double,
        val onePeriodOneHour: Boolean,
        val courseTitle: String,
        val month: YearMonth,
        val validFromInclusive: LocalDateTime,
        val validUntilExclusive: LocalDateTime,
        val summary: WorkStudyPullSummary,
        val rev: String,
    )

    private class CachedSubscribedEvents(
        val overlays: List<SubscribedEvent>,
        val today: LocalDate,
        val items: List<SubscribedOverlayPullItem>,
        val rev: String,
    )

    @Serializable
    private data class SubscribedOverlayPullItem(
        val id: String,
        val subscriptionId: String,
        val subscriptionTitle: String,
        val title: String,
        val date: String,
        val startTime: String,
        val endTime: String,
        val allDay: Boolean,
        val location: String = "",
        val note: String = "",
        val colorIndex: Int = 0,
        val readOnly: Boolean,
    )

    @Serializable
    private data class PullResponse(
        val records: List<WireRecord>,
        val cursor: Long,
        val more: Boolean,
        val parcelHighlights: Map<String, String>? = null,
        val workStudy: WorkStudyPullSummary? = null,
        val parcelHighlightsRev: String,
        val workStudyRev: String,
        val subscribedEvents: List<SubscribedOverlayPullItem>? = null,
        val subscribedEventsRev: String,
    )

    @Serializable
    private data class PushRequest(
        val records: List<WireRecord> = emptyList(),
    )

    @Serializable
    private data class PushResponse(
        val accepted: List<String>,
        val rejected: List<WireRecord>,
        val cursor: Long,
        val records: List<WireRecord> = emptyList(),
    )

    @Serializable
    private data class TaskParseToken(
        val text: String,
        val kind: String,
    )

    @Serializable
    private data class TaskParseRequest(
        val text: String = "",
        val multiline: Boolean = false,
        val ignoredTokens: List<TaskParseToken> = emptyList(),
    )

    @Serializable
    private data class TaskParseItem(
        val title: String,
        val due: String? = null,
        val dueHasTime: Boolean = false,
        val blockStart: String? = null,
        val blockMinutes: Int? = null,
        val priority: Int = 0,
        val listName: String? = null,
        val listId: String? = null,
        val tags: List<String> = emptyList(),
        val courseName: String? = null,
        val courseId: String? = null,
        val courseDisplayName: String? = null,
        val nextClassDue: String? = null,
        val dueBeforeNextClass: Boolean = false,
        val remindMinutes: Int? = null,
        val remindMinutesList: List<Int> = emptyList(),
        val remindPersistent: Boolean = false,
        val repeat: Recurrence? = null,
        val tokens: List<TaskParseToken> = emptyList(),
        val parentIndex: Int? = null,
    )

    @Serializable
    private data class TaskParseResponse(
        val mode: String,
        val item: TaskParseItem? = null,
        val items: List<TaskParseItem> = emptyList(),
    )

    companion object {
        const val DEFAULT_PORT = 17531
        private const val LAN_USERNAME = "本机 (局域网)"
        private const val SOCKET_TIMEOUT_MS = 15_000
        private const val MAX_CONCURRENT_CONNECTIONS = 16
        private const val MAX_ACTIVE_TOKENS = 64
        private const val TOKEN_TTL_MS = 24L * 60 * 60 * 1000
        private const val MAX_PIN_FAILS = 5
        private const val LOCKOUT_MS = 30_000L
        private const val RATE_LIMIT_ENTRY_TTL_MS = 5L * 60 * 1000
        private const val MAX_RATE_LIMIT_BUCKETS = 256
        private const val DEFAULT_PULL_LIMIT = 500
        private const val MAX_PULL_LIMIT = 1000
        private const val MAX_PUSH_BATCH = 1000
        private const val JSON_CONTENT_TYPE = "application/json; charset=utf-8"

        @OptIn(ExperimentalSerializationApi::class)
        private val PullResponseJson: Json =
            Json(MintJson) {
                explicitNulls = false
            }
        private val HHMM_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private val ISO_LOCAL_DT_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
        private const val CSP_POLICY =
            "default-src 'self'; script-src 'self'; style-src 'self'; " +
                "img-src 'self' data:; object-src 'none'; base-uri 'self'; frame-ancestors 'none'"

        private val lastSessionId = AtomicLong(0L)

        private fun nextSessionId(now: Long): Long = lastSessionId.updateAndGet { prev -> maxOf(now, prev + 1L) }

        internal fun sanitizeAppAssetPath(rawPath: String): String? {
            if (rawPath == "/") return "lanweb/app/index.html"
            if (!rawPath.startsWith("/app/")) return null
            val rawRel = rawPath.removePrefix("/app/")
            if (rawRel.isEmpty()) return null
            if ('\\' in rawRel || '\u0000' in rawRel) return null
            val decoded = decodePercentStrict(rawRel) ?: return null
            if ('\\' in decoded || '\u0000' in decoded) return null
            val segments = decoded.split('/')
            if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
            return "lanweb/app/" + segments.joinToString("/")
        }

        private fun decodePercentStrict(input: String): String? {
            if ('%' !in input) return input
            val out = ByteArrayOutputStream(input.length)
            var i = 0
            while (i < input.length) {
                val ch = input[i]
                if (ch == '%') {
                    if (i + 2 >= input.length) return null
                    val hi = Character.digit(input[i + 1], 16)
                    val lo = Character.digit(input[i + 2], 16)
                    if (hi < 0 || lo < 0) return null
                    out.write((hi shl 4) or lo)
                    i += 3
                } else {
                    val bytes = ch.toString().toByteArray(Charsets.UTF_8)
                    out.write(bytes)
                    i++
                }
            }
            return out.toString(Charsets.UTF_8.name())
        }

        internal fun mimeTypeFor(path: String): String =
            when (path.substringAfterLast('.', "").lowercase()) {
                "html" -> "text/html; charset=utf-8"
                "js", "mjs" -> "application/javascript; charset=utf-8"
                "css" -> "text/css; charset=utf-8"
                "svg" -> "image/svg+xml"
                "webp" -> "image/webp"
                "png" -> "image/png"
                "webmanifest" -> "application/manifest+json; charset=utf-8"
                "json" -> "application/json; charset=utf-8"
                "ico" -> "image/x-icon"
                else -> "application/octet-stream"
            }
    }
}

/** 单会话单调递增 seq 追踪器：将 [Snapshot] 的实时状态变化映射为供 Web 端增量拉取的游标序列。 */
private class SessionSeqTracker(
    private val clock: () -> Long,
    private val tombstoneTtlMs: Long = DEFAULT_TOMBSTONE_TTL_MS,
    private val maxTombstones: Int = DEFAULT_MAX_TOMBSTONES,
) {
    data class Entry(
        val seq: Long,
        val record: Record,
        val tombstonedAtMs: Long? = null,
        val isDetachedTombstone: Boolean = false,
    )

    var currentSeq: Long = 0L
        private set

    var reconcileDiffCount: Int = 0
        private set

    private var lastSnapshot: Snapshot? = null
    private var nextTombstoneExpiryAtMs: Long = Long.MAX_VALUE
    private val entries = HashMap<String, Entry>()
    private val entriesBySeq = TreeMap<Long, Entry>()

    fun reconcile(snapshot: Snapshot) {
        val now = clock()
        if (snapshot === lastSnapshot) {
            if (now >= nextTombstoneExpiryAtMs) {
                pruneExpiredDetachedTombstones(now)
            }
            return
        }

        reconcileDiffCount += 1
        val all = snapshot.allRecords()
        val liveIds = HashSet<String>(all.size * 2)
        for (r in all) {
            liveIds.add(r.id)
            val prev = entries[r.id]
            if (prev == null || prev.record != r) {
                currentSeq += 1L
                val tombstonedAt = if (r.deletedAt != null) now else null
                putEntry(r.id, Entry(currentSeq, r, tombstonedAt, isDetachedTombstone = false), prev)
            } else if (prev.isDetachedTombstone) {
                putEntry(r.id, prev.copy(isDetachedTombstone = false), prev)
            }
        }
        // 若手机端物理移除了记录（例如撤销「新增」或清空回收站），补一条墓碑通知 Web 端删除。
        for (id in entries.keys.toList()) {
            val prev = entries[id] ?: continue
            if (id !in liveIds) {
                if (prev.record.deletedAt == null) {
                    val ts = maxOf(now, prev.record.updatedAt + 1L)
                    currentSeq += 1L
                    putEntry(
                        id,
                        Entry(currentSeq, prev.record.withMeta(ts, ts), tombstonedAtMs = now, isDetachedTombstone = true),
                        prev,
                    )
                } else if (!prev.isDetachedTombstone) {
                    putEntry(
                        id,
                        prev.copy(tombstonedAtMs = prev.tombstonedAtMs ?: now, isDetachedTombstone = true),
                        prev,
                    )
                }
            }
        }
        pruneTombstones(now)
        lastSnapshot = snapshot
    }

    private fun putEntry(
        id: String,
        entry: Entry,
        prev: Entry?,
    ) {
        if (prev != null && prev.seq != entry.seq) {
            entriesBySeq.remove(prev.seq)
        }
        entries[id] = entry
        entriesBySeq[entry.seq] = entry
    }

    private fun pruneExpiredDetachedTombstones(now: Long) {
        var earliestExpiry = Long.MAX_VALUE
        val expiredIt = entries.entries.iterator()
        while (expiredIt.hasNext()) {
            val (_, entry) = expiredIt.next()
            if (!entry.isDetachedTombstone) continue
            val tombAt = entry.tombstonedAtMs ?: continue
            if (now - tombAt >= tombstoneTtlMs) {
                entriesBySeq.remove(entry.seq)
                expiredIt.remove()
            } else {
                val expiresAt = tombAt + tombstoneTtlMs
                if (expiresAt < earliestExpiry) earliestExpiry = expiresAt
            }
        }
        nextTombstoneExpiryAtMs = earliestExpiry
    }

    private fun pruneTombstones(now: Long) {
        pruneExpiredDetachedTombstones(now)
        val extraTombstones =
            entries.entries
                .filter { (_, entry) -> entry.isDetachedTombstone && entry.record.deletedAt != null }
        if (extraTombstones.size > maxTombstones) {
            val toEvict =
                extraTombstones
                    .sortedBy { it.value.seq }
                    .take(extraTombstones.size - maxTombstones)
            for ((id, entry) in toEvict) {
                entries.remove(id)
                entriesBySeq.remove(entry.seq)
            }
            var earliestExpiry = Long.MAX_VALUE
            for ((_, entry) in entries) {
                if (!entry.isDetachedTombstone) continue
                val tombAt = entry.tombstonedAtMs ?: continue
                val expiresAt = tombAt + tombstoneTtlMs
                if (expiresAt < earliestExpiry) earliestExpiry = expiresAt
            }
            nextTombstoneExpiryAtMs = earliestExpiry
        }
    }

    fun since(seq: Long): List<Entry> {
        if (seq >= currentSeq) return emptyList()
        return entriesBySeq.tailMap(seq, false).values.toList()
    }

    fun sincePage(
        seq: Long,
        limit: Int,
    ): Pair<List<Entry>, Boolean> {
        if (seq >= currentSeq || limit <= 0) return emptyList<Entry>() to false
        val tail = entriesBySeq.tailMap(seq, false).values
        if (tail.isEmpty()) return emptyList<Entry>() to false
        val page = ArrayList<Entry>(minOf(limit, tail.size))
        var more = false
        for (entry in tail) {
            if (page.size < limit) {
                page.add(entry)
            } else {
                more = true
                break
            }
        }
        return page to more
    }

    fun seqOf(id: String): Long? = entries[id]?.seq

    companion object {
        private const val DEFAULT_TOMBSTONE_TTL_MS = 24L * 60 * 60 * 1000
        private const val DEFAULT_MAX_TOMBSTONES = 1000
    }
}

/** 按客户端 IP 限制 PIN 登录尝试：连续失败 [maxAttempts] 次后锁定 [lockoutMs] 毫秒并返回 429。 */
private class PinRateLimiter(
    private val maxAttempts: Int,
    private val lockoutMs: Long,
    private val entryTtlMs: Long = maxOf(lockoutMs * 10, 5L * 60 * 1000),
    private val maxBuckets: Int = 256,
) {
    private data class Bucket(
        var fails: Int = 0,
        var lockedUntilMs: Long = 0L,
        var lastSeenMs: Long = 0L,
    )

    private val buckets = LinkedHashMap<String, Bucket>(16, 0.75f, true)

    @Synchronized
    fun isBlocked(
        key: String,
        nowMs: Long,
    ): Boolean {
        pruneLocked(nowMs)
        val b = buckets[key] ?: return false
        if (b.lockedUntilMs > 0L) {
            if (nowMs < b.lockedUntilMs) return true
            buckets.remove(key)
        }
        return false
    }

    @Synchronized
    fun recordFailure(
        key: String,
        nowMs: Long,
    ) {
        pruneLocked(nowMs)
        if (key !in buckets) {
            while (buckets.size >= maxBuckets) {
                val it = buckets.entries.iterator()
                if (!it.hasNext()) break
                it.next()
                it.remove()
            }
        }
        val b = buckets.getOrPut(key) { Bucket(lastSeenMs = nowMs) }
        if (b.lockedUntilMs in 1L..nowMs) {
            b.fails = 0
            b.lockedUntilMs = 0L
        }
        b.lastSeenMs = nowMs
        b.fails += 1
        if (b.fails >= maxAttempts) {
            b.lockedUntilMs = nowMs + lockoutMs
        }
    }

    @Synchronized
    fun reset(key: String) {
        buckets.remove(key)
    }

    private fun pruneLocked(nowMs: Long) {
        val it = buckets.entries.iterator()
        while (it.hasNext()) {
            val b = it.next().value
            val lockExpired = b.lockedUntilMs > 0L && nowMs >= b.lockedUntilMs
            val idleExpired = b.lockedUntilMs == 0L && nowMs - b.lastSeenMs >= entryTtlMs
            if (lockExpired || idleExpired) {
                it.remove()
            }
        }
    }
}
