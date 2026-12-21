package app.goke.mcp

import app.goke.core.agenda.Agenda
import app.goke.core.agenda.BlockItem
import app.goke.core.agenda.CourseItem
import app.goke.core.agenda.EventItem
import app.goke.core.agenda.ExamEntry
import app.goke.core.agenda.ExamSchedule
import app.goke.core.agenda.TaskItem
import app.goke.core.campus.HotWaterAdapter
import app.goke.core.campus.JxfwAdapter
import app.goke.core.campus.TzcsAdapter
import app.goke.core.campus.WorkStudyAdapter
import app.goke.core.change.Edits
import app.goke.core.jxfw.JxfwParse
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.Freq
import app.goke.core.model.Recurrence
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.parcel.ParcelPlaceHighlight
import app.goke.core.util.Ids
import app.goke.core.util.MintJson
import app.goke.core.workstudy.WorkStudyBalancePlanner
import app.goke.core.workstudy.WorkStudyLogic
import app.goke.data.Repository
import app.goke.data.Settings
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter

internal class McpToolError(
    override val message: String,
) : RuntimeException(message)

internal data class McpToolDef(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val handler: suspend (JsonObject) -> JsonElement,
)

/**
 * 本地 MCP 工具集：
 * 待办 / 清单 / 日程 / 课表 / 排班 / 考试 / 快递 / 本地缓存校园信息工具与一键撤销，
 * 本地写入均通过 [Repository.commit] 记入可撤销历史，校园数据仅读取本地只读缓存。
 */
internal class LocalMcpTools(
    private val repo: Repository,
    private val settings: () -> Settings = { Settings() },
    private val jxfw: JxfwAdapter? = null,
    private val tzcs: TzcsAdapter? = null,
    private val hotWater: HotWaterAdapter? = null,
    private val workStudy: WorkStudyAdapter? = null,
    private val shiftCourseTitle: () -> String = { WorkStudyLogic.DEFAULT_COURSE_TITLE },
    private val clock: () -> Long = System::currentTimeMillis,
    private val nowProvider: () -> LocalDateTime = LocalDateTime::now,
) {
    val definitions: List<McpToolDef> =
        listOf(
            McpToolDef(
                name = "list_lists",
                description = "列出全部待办清单，包含每个清单的未完成与已完成数量",
                inputSchema = emptyObjectSchema(),
                handler = { listLists() },
            ),
            McpToolDef(
                name = "create_list",
                description = "新建待办清单",
                inputSchema =
                    objectSchema(
                        required = listOf("name"),
                        "name" to prop("string", "清单名称（必填）"),
                        "colorIndex" to prop("integer", "配色序号 0..7，默认 1"),
                    ),
                handler = ::createList,
            ),
            McpToolDef(
                name = "get_task",
                description = "按 id 查看单条待办完整内容及其子任务",
                inputSchema =
                    objectSchema(
                        required = listOf("id"),
                        "id" to prop("string", "待办 id（必填）"),
                    ),
                handler = ::getTask,
            ),
            McpToolDef(
                name = "search_tasks",
                description = "搜索待办：支持关键词、清单、状态（open/done/dropped/all）、来源（parcel/manual/code/import）与日期范围",
                inputSchema =
                    objectSchema(
                        required = emptyList(),
                        "query" to prop("string", "关键词：匹配标题、备注、标签"),
                        "listId" to prop("string", "限定清单 id"),
                        "status" to prop("string", "open / done / dropped / all，默认 open"),
                        "source" to prop("string", "来源筛选：all（默认）/ parcel / manual / code / import"),
                        "from" to prop("string", "起始日期 YYYY-MM-DD（含）"),
                        "to" to prop("string", "结束日期 YYYY-MM-DD（含）"),
                        "limit" to prop("integer", "最多返回条数，默认 50，上限 200"),
                    ),
                handler = ::searchTasks,
            ),
            McpToolDef(
                name = "create_task",
                description = "新建待办或排入日历的时间块；带具体时刻或 blockStart 即作为日程时间块",
                inputSchema =
                    objectSchema(
                        required = listOf("title"),
                        "title" to prop("string", "标题（必填）"),
                        "note" to prop("string", "备注"),
                        "listId" to prop("string", "清单 id；缺省进入收集箱"),
                        "priority" to prop("integer", "优先级：0 无 / 1 低 / 2 中 / 3 高"),
                        "startDate" to prop("string", "开始日期 YYYY-MM-DD"),
                        "due" to prop("string", "截止日期或时刻：YYYY-MM-DD 或 YYYY-MM-DD HH:MM"),
                        "remindMinutes" to prop("integer", "提前提醒分钟数"),
                        "remindMinutesList" to arrayProp("integer", "多个提前提醒分钟数列表"),
                        "remindPersistent" to prop("boolean", "是否持续提醒（铃声循环直至处理）"),
                        "repeat" to repeatSchema("重复规则"),
                        "parentId" to prop("string", "父待办 id（仅支持一层子任务）"),
                        "courseId" to prop("string", "关联课程 id"),
                        "courseWeek" to prop("integer", "钉死到关联课程的原教学周次（正整数）"),
                        "dueBeforeNextClass" to prop("boolean", "是否截止于关联课程的下节课前"),
                        "blockStart" to prop("string", "排入日历开始时刻 YYYY-MM-DD HH:MM"),
                        "blockMinutes" to prop("integer", "排入日历时长（分钟）"),
                        "tags" to arrayProp("string", "标签列表"),
                    ),
                handler = ::createTask,
            ),
            McpToolDef(
                name = "update_task",
                description = "按需更新待办字段；未传字段保持不变，空字符串可清空可空文本/时间字段",
                inputSchema =
                    objectSchema(
                        required = listOf("id"),
                        "id" to prop("string", "待办 id（必填）"),
                        "title" to prop("string", "新标题"),
                        "note" to prop("string", "新备注"),
                        "listId" to prop("string", "清单 id；传空字符串回到收集箱"),
                        "priority" to prop("integer", "0 无 / 1 低 / 2 中 / 3 高"),
                        "startDate" to prop("string", "开始日期 YYYY-MM-DD；传空字符串清除"),
                        "due" to prop("string", "截止 YYYY-MM-DD 或 YYYY-MM-DD HH:MM；传空字符串清除"),
                        "remindMinutes" to prop("integer", "提前提醒分钟数；传 -1 清除提醒"),
                        "remindMinutesList" to arrayProp("integer", "多个提前提醒分钟数列表；传空数组清除"),
                        "remindPersistent" to prop("boolean", "是否持续提醒"),
                        "repeat" to repeatSchema("重复规则；freq 传 NONE 清除重复"),
                        "courseId" to prop("string", "关联课程 id；传空字符串清除"),
                        "courseWeek" to prop("integer", "关联课程原教学周次；传 0 或 null 清除"),
                        "dueBeforeNextClass" to prop("boolean", "是否下节课前截止"),
                        "blockStart" to prop("string", "排入日历开始时刻 YYYY-MM-DD HH:MM；传空字符串清除"),
                        "blockMinutes" to prop("integer", "排入日历时长（分钟）；传 0 清除"),
                        "tags" to arrayProp("string", "整体替换标签列表"),
                    ),
                handler = ::updateTask,
            ),
            McpToolDef(
                name = "complete_task",
                description = "完成、重开或放弃（「不做了」）一条待办；重复任务完成时会自动生成下一期",
                inputSchema =
                    objectSchema(
                        required = listOf("id"),
                        "id" to prop("string", "待办 id（必填）"),
                        "done" to prop("boolean", "true 完成（默认）/ false 重开"),
                        "dropped" to prop("boolean", "true 标记为「不做了」（放弃）"),
                    ),
                handler = ::completeTask,
            ),
            McpToolDef(
                name = "delete_task",
                description = "删除一条待办（移入回收站并支持撤销）",
                inputSchema =
                    objectSchema(
                        required = listOf("id"),
                        "id" to prop("string", "待办 id（必填）"),
                    ),
                handler = ::deleteTask,
            ),
            McpToolDef(
                name = "get_agenda",
                description = "查询日期区间 [from, to] 内每天的完整日程（自动展开学期周次课表、调停课、时间块与到期任务）",
                inputSchema =
                    objectSchema(
                        required = listOf("from", "to"),
                        "from" to prop("string", "起始日期 YYYY-MM-DD（含）"),
                        "to" to prop("string", "结束日期 YYYY-MM-DD（含）"),
                        "includeDone" to prop("boolean", "是否包含已完成待办，默认 false"),
                    ),
                handler = ::getAgenda,
            ),
            McpToolDef(
                name = "list_courses",
                description = "列出学期配置、每周课程表（支持按 kind 筛选 NORMAL/EXAM/SHIFT）与单周调停课记录（CourseException）",
                inputSchema =
                    objectSchema(
                        required = emptyList(),
                        "kind" to prop("string", "课程类型筛选：all（默认）/ NORMAL / EXAM / SHIFT"),
                    ),
                handler = ::listCourses,
            ),
            McpToolDef(
                name = "save_course",
                description = "新建或更新课程/考试/排班（kind 支持 NORMAL/EXAM/SHIFT），写入可撤销历史",
                inputSchema =
                    objectSchema(
                        required = emptyList(),
                        "id" to prop("string", "课程 id；缺省新建，传入则按需更新"),
                        "semesterId" to prop("string", "学期 id；新建缺省为当前学期"),
                        "name" to prop("string", "课程或排班名称（新建必填）"),
                        "kind" to prop("string", "NORMAL（默认）/ EXAM / SHIFT / COUNTDOWN"),
                        "teacher" to prop("string", "教师"),
                        "room" to prop("string", "教室或地点"),
                        "dayOfWeek" to prop("integer", "星期几 1..7（新建必填）"),
                        "startPeriod" to prop("integer", "开始节次（新建必填）"),
                        "endPeriod" to prop("integer", "结束节次（新建必填）"),
                        "weeks" to arrayProp("integer", "上课周次列表（新建必填）"),
                        "startTime" to prop("string", "自定义开始时刻 HH:MM；传空字符串清除"),
                        "endTime" to prop("string", "自定义结束时刻 HH:MM；传空字符串清除"),
                        "colorIndex" to prop("integer", "配色序号 0..7"),
                        "remindMinutes" to prop("integer", "提前提醒分钟数；传 -1 清除"),
                        "remindMinutesList" to arrayProp("integer", "多个提前提醒分钟数；传空数组清除"),
                        "remindPersistent" to prop("boolean", "是否持续提醒"),
                        "note" to prop("string", "备注"),
                    ),
                handler = ::saveCourse,
            ),
            McpToolDef(
                name = "list_parcels",
                description = "列出快递取件待办，返回取件码、地点、重点落点高亮（keyLocation）与快递公司",
                inputSchema =
                    objectSchema(
                        required = emptyList(),
                        "status" to prop("string", "open（默认）/ done / all"),
                    ),
                handler = ::listParcels,
            ),
            McpToolDef(
                name = "list_exams",
                description = "聚合当前学期的考试安排，按 upcoming / deferred / finished 分组",
                inputSchema =
                    objectSchema(
                        required = emptyList(),
                        "semesterId" to prop("string", "学期 id；缺省为当前学期"),
                        "includeFinished" to prop("boolean", "是否包含已考完，默认 true"),
                    ),
                handler = ::listExams,
            ),
            McpToolDef(
                name = "get_work_study_summary",
                description = "汇总指定月份的本地排班工时与预估薪酬，并附带本地缓存的勤工俭学云端工时",
                inputSchema =
                    objectSchema(
                        required = emptyList(),
                        "month" to prop("string", "月份 YYYY-MM；缺省为当月"),
                    ),
                handler = ::getWorkStudySummary,
            ),
            McpToolDef(
                name = "get_grades",
                description = "读取本地缓存的成绩与学分加权均绩统计（只读缓存，不触发网络请求）",
                inputSchema =
                    objectSchema(
                        required = emptyList(),
                        "term" to prop("string", "按学年学期代码筛选，如 202601"),
                        "planOnly" to prop("boolean", "是否按官方培养方案口径汇总（含公共选修课），默认 true"),
                    ),
                handler = ::getGrades,
            ),
            McpToolDef(
                name = "list_notices",
                description = "读取本地缓存的教务通知列表与未读数（只读缓存，不触发网络请求）",
                inputSchema =
                    objectSchema(
                        required = emptyList(),
                        "unreadOnly" to prop("boolean", "仅返回未读通知，默认 false"),
                        "limit" to prop("integer", "最多返回条数，默认 20，上限 50"),
                    ),
                handler = ::listNotices,
            ),
            McpToolDef(
                name = "get_campus_status",
                description = "一次性读取本地缓存的智慧热水、教学评价与体测成绩状态摘要（只读缓存）",
                inputSchema = emptyObjectSchema(),
                handler = { getCampusStatus() },
            ),
            McpToolDef(
                name = "undo_change",
                description = "撤销一次修改（默认撤销最近一次未撤销的 MCP 修改，也可指定 changeSetId）",
                inputSchema =
                    objectSchema(
                        required = emptyList(),
                        "changeSetId" to prop("string", "要撤销的变更集 id；缺省撤销最近一条可撤销操作"),
                    ),
                handler = ::undoChange,
            ),
        )

    private val byName = definitions.associateBy { it.name }

    suspend fun call(
        name: String,
        arguments: JsonObject,
    ): JsonElement {
        val tool = byName[name] ?: throw McpToolError("未知工具：$name")
        repo.ready.first { it }
        return tool.handler(arguments)
    }

    private fun listLists(): JsonElement {
        val snap = repo.snapshot.value.live()
        val counts = HashMap<String, IntArray>()
        for (t in snap.tasks) {
            if (t.parentId != null) continue
            val k = t.listId.orEmpty()
            val pair = counts.getOrPut(k) { IntArray(2) }
            if (t.done) pair[1]++ else pair[0]++
        }
        val arr =
            buildJsonArray {
                for (l in snap.lists.sortedBy { it.sort }) {
                    val c = counts[l.id] ?: IntArray(2)
                    add(
                        buildJsonObject {
                            put("id", l.id)
                            put("name", l.name)
                            put("colorIndex", l.colorIndex)
                            put("sort", l.sort)
                            put("open", c[0])
                            put("done", c[1])
                        },
                    )
                }
                val inbox = counts[""] ?: IntArray(2)
                add(
                    buildJsonObject {
                        put("id", "")
                        put("name", "收集箱")
                        put("open", inbox[0])
                        put("done", inbox[1])
                    },
                )
            }
        return buildJsonObject { put("lists", arr) }
    }

    private suspend fun createList(args: JsonObject): JsonElement {
        val name = args.str("name")?.trim()?.takeIf { it.isNotEmpty() } ?: throw McpToolError("清单名称不能为空")
        val color = (args.int("colorIndex") ?: 1).coerceIn(0, 7)
        val snap = repo.snapshot.value.live()
        val sort = (snap.lists.maxOfOrNull { it.sort } ?: 0) + 1
        val now = clock()
        val list = TaskList(id = Ids.next(), name = name, colorIndex = color, sort = sort, updatedAt = now)
        val cs = Edits.save(snap, list, "MCP 新建清单「$name」", now).copy(source = Source.CODE)
        repo.commit(cs)
        return buildJsonObject {
            put("id", list.id)
            put("name", list.name)
            put("colorIndex", list.colorIndex)
            put("changeSetId", cs.id)
        }
    }

    private fun getTask(args: JsonObject): JsonElement {
        val id = args.str("id")?.trim()?.takeIf { it.isNotEmpty() } ?: throw McpToolError("缺少待办 id")
        val snap = repo.snapshot.value.live()
        val task = snap.tasks.firstOrNull { it.id == id } ?: throw McpToolError("未找到待办：$id")
        val listName = task.listId?.let { lid -> snap.lists.firstOrNull { it.id == lid }?.name }.orEmpty()
        val subtasks = snap.tasks.filter { it.parentId == task.id }.sortedBy { it.sortOrder }
        return buildJsonObject {
            put("listName", listName)
            put("task", MintJson.encodeToJsonElement(Task.serializer(), task))
            putJsonArray("subtasks") {
                subtasks.forEach { add(MintJson.encodeToJsonElement(Task.serializer(), it)) }
            }
        }
    }

    private fun searchTasks(args: JsonObject): JsonElement {
        val status = args.str("status")?.lowercase()?.ifBlank { "open" } ?: "open"
        val sourceFilter = args.str("source")?.lowercase()?.ifBlank { "all" } ?: "all"
        val limit = (args.int("limit") ?: 50).coerceIn(1, 200)
        val from = args.str("from")?.takeIf { it.isNotBlank() }?.let(::parseDateStrict)
        val to = args.str("to")?.takeIf { it.isNotBlank() }?.let(::parseDateStrict)
        val q =
            args
                .str("query")
                ?.trim()
                ?.lowercase()
                .orEmpty()
        val listFilter = args.str("listId")
        val snap = repo.snapshot.value.live()
        val listNames = snap.lists.associate { it.id to it.name }

        val matched =
            snap.tasks
                .filter { t ->
                    val statusOk =
                        when (status) {
                            "open" -> !t.done
                            "done" -> t.done && !t.dropped
                            "dropped" -> t.dropped
                            "all" -> true
                            else -> throw McpToolError("status 仅支持 open / done / dropped / all")
                        }
                    val sourceOk =
                        when (sourceFilter) {
                            "all" -> true
                            "parcel" -> t.source == Source.PARCEL
                            "manual" -> t.source == Source.MANUAL
                            "code" -> t.source == Source.CODE
                            "import" -> t.source == Source.IMPORT
                            "ai" -> t.source == Source.AI
                            else -> throw McpToolError("source 仅支持 all / parcel / manual / code / import")
                        }
                    val listOk = listFilter == null || (listFilter.isEmpty() && t.listId == null) || t.listId == listFilter
                    val textOk =
                        q.isEmpty() ||
                            t.title.lowercase().contains(q) ||
                            t.note.lowercase().contains(q) ||
                            t.tags.any { it.lowercase().contains(q) }
                    val anchorDate = t.blockStart?.toLocalDate() ?: t.due?.toLocalDate() ?: t.startDate
                    val dateOk =
                        (from == null && to == null) ||
                            (
                                anchorDate != null &&
                                    (from == null || !anchorDate.isBefore(from)) &&
                                    (to == null || !anchorDate.isAfter(to))
                            )
                    statusOk && sourceOk && listOk && textOk && dateOk
                }.take(limit)

        return buildJsonObject {
            put("total", matched.size)
            putJsonArray("tasks") {
                matched.forEach { t ->
                    add(
                        buildJsonObject {
                            put("id", t.id)
                            put("title", t.title)
                            if (t.note.isNotBlank()) put("note", t.note)
                            put("listId", t.listId)
                            put("listName", t.listId?.let { listNames[it] }.orEmpty())
                            put("priority", t.priority)
                            put("done", t.done)
                            put("dropped", t.dropped)
                            put("source", t.source.name)
                            if (t.remindPersistent) put("remindPersistent", true)
                            t.due?.let { put("due", if (t.dueHasTime) it.format(DT_FMT) else it.toLocalDate().toString()) }
                            t.blockStart?.let { put("blockStart", it.format(DT_FMT)) }
                            t.blockMinutes?.let { put("blockMinutes", it) }
                            t.courseId?.let { put("courseId", it) }
                            t.courseWeek?.let { put("courseWeek", it) }
                            if (t.tags.isNotEmpty()) {
                                putJsonArray("tags") { t.tags.forEach { tag -> add(JsonPrimitive(tag)) } }
                            }
                            if (t.source == Source.PARCEL) {
                                val code = t.parcelCode()
                                val place = t.parcelPlace()
                                val company = t.parcelCompany()
                                putJsonObject("parcel") {
                                    if (code.isNotEmpty()) put("code", code)
                                    if (place.isNotEmpty()) {
                                        put("place", place)
                                        val keyLoc = ParcelPlaceHighlight.extractKeyLocation(place)
                                        if (keyLoc.isNotEmpty()) put("keyLocation", keyLoc)
                                    }
                                    if (company.isNotEmpty()) put("company", company)
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    private suspend fun createTask(args: JsonObject): JsonElement {
        val title = args.str("title")?.trim()?.takeIf { it.isNotEmpty() } ?: throw McpToolError("待办标题不能为空")
        val snap = repo.snapshot.value.live()
        val listId = args.str("listId")?.takeIf { it.isNotBlank() }
        if (listId != null && snap.lists.none { it.id == listId }) {
            throw McpToolError("清单不存在：$listId")
        }
        val parentId = args.str("parentId")?.takeIf { it.isNotBlank() }
        if (parentId != null) {
            val p = snap.tasks.firstOrNull { it.id == parentId } ?: throw McpToolError("父待办不存在：$parentId")
            if (p.parentId != null) throw McpToolError("仅支持一层子任务")
        }
        val courseId = args.str("courseId")?.takeIf { it.isNotBlank() }
        if (courseId != null && snap.courses.none { it.id == courseId }) {
            throw McpToolError("课程不存在：$courseId")
        }
        val startDate = args.str("startDate")?.takeIf { it.isNotBlank() }?.let(::parseDateStrict)
        val parsedDue = args.str("due")?.takeIf { it.isNotBlank() }?.let(::parseDateOrDateTime)
        val blockStart = args.str("blockStart")?.takeIf { it.isNotBlank() }?.let(::parseDateTimeStrict)
        val blockMinutes = args.int("blockMinutes")?.takeIf { it > 0 }
        val repeat = args["repeat"]?.jsonObject?.let(::parseRepeat)
        val tags = args.strList("tags")
        val now = clock()

        val reminders =
            if ("remindMinutesList" in args) {
                args.intList("remindMinutesList")
            } else {
                listOfNotNull(args.int("remindMinutes")?.takeIf { it >= 0 })
            }
        val courseWeek = args.int("courseWeek")?.takeIf { it > 0 }
        val task =
            Task(
                id = Ids.next(),
                title = title,
                note = args.str("note").orEmpty(),
                listId = listId,
                tags = tags,
                priority = (args.int("priority") ?: 0).coerceIn(0, 3),
                startDate = startDate,
                due = parsedDue?.first,
                dueHasTime = parsedDue?.second ?: false,
                parentId = parentId,
                repeat = repeat,
                remindMinutes = reminders.firstOrNull(),
                remindMinutesList = reminders,
                remindPersistent = args.bool("remindPersistent") ?: false,
                blockStart = blockStart,
                blockMinutes = if (blockStart != null) (blockMinutes ?: 30) else null,
                source = Source.CODE,
                updatedAt = now,
            ).withCourseLink(
                courseId = courseId,
                courseWeek = courseWeek,
                dueBeforeNextClass = args.bool("dueBeforeNextClass") ?: false,
            )
        val cs = Edits.save(snap, task, "MCP 新建待办「$title」", now).copy(source = Source.CODE)
        repo.commit(cs)
        return buildJsonObject {
            put("id", task.id)
            put("title", task.title)
            put("changeSetId", cs.id)
        }
    }

    private suspend fun updateTask(args: JsonObject): JsonElement {
        val id = args.str("id")?.trim()?.takeIf { it.isNotEmpty() } ?: throw McpToolError("缺少待办 id")
        val snap = repo.snapshot.value.live()
        val cur = snap.tasks.firstOrNull { it.id == id } ?: throw McpToolError("未找到待办：$id")

        var next = cur
        args.str("title")?.let { t ->
            val trimmed = t.trim()
            if (trimmed.isEmpty()) throw McpToolError("标题不能为空")
            next = next.copy(title = trimmed)
        }
        if ("note" in args) next = next.copy(note = args.str("note").orEmpty())
        if ("listId" in args) {
            val lid = args.str("listId")?.takeIf { it.isNotBlank() }
            if (lid != null && snap.lists.none { it.id == lid }) throw McpToolError("清单不存在：$lid")
            next = next.copy(listId = lid)
        }
        args.int("priority")?.let { next = next.copy(priority = it.coerceIn(0, 3)) }
        if ("startDate" in args) {
            val raw = args.str("startDate").orEmpty().trim()
            next = next.copy(startDate = if (raw.isEmpty()) null else parseDateStrict(raw))
        }
        if ("due" in args) {
            val raw = args.str("due").orEmpty().trim()
            if (raw.isEmpty()) {
                next = next.copy(due = null, dueHasTime = false)
            } else {
                val (dt, hasTime) = parseDateOrDateTime(raw)
                next = next.copy(due = dt, dueHasTime = hasTime)
            }
        }
        if ("remindMinutesList" in args) {
            val list = args.intList("remindMinutesList")
            next = next.copy(remindMinutes = list.firstOrNull(), remindMinutesList = list)
        } else if ("remindMinutes" in args) {
            val rm = args.int("remindMinutes")
            val list = if (rm == null || rm < 0) emptyList() else listOf(rm)
            next = next.copy(remindMinutes = list.firstOrNull(), remindMinutesList = list)
        }
        args.bool("remindPersistent")?.let { next = next.copy(remindPersistent = it) }
        if ("repeat" in args) {
            val repObj = args["repeat"]
            next = next.copy(repeat = if (repObj == null || repObj is JsonNull) null else parseRepeat(repObj.jsonObject))
        }
        val hasCourseId = "courseId" in args
        val hasCourseWeek = "courseWeek" in args
        val hasDueBefore = "dueBeforeNextClass" in args
        if (hasCourseId || hasCourseWeek || hasDueBefore) {
            val cid =
                if (hasCourseId) {
                    args.str("courseId")?.takeIf { it.isNotBlank() }.also { idArg ->
                        if (idArg != null && snap.courses.none { it.id == idArg }) throw McpToolError("课程不存在：$idArg")
                    }
                } else {
                    next.courseId
                }
            val cw =
                when {
                    hasCourseWeek -> args.int("courseWeek")?.takeIf { it > 0 }
                    hasCourseId && cid != next.courseId -> null
                    else -> next.courseWeek
                }
            val dueBefore =
                if (hasDueBefore) {
                    args.bool("dueBeforeNextClass") ?: next.dueBeforeNextClass
                } else {
                    next.dueBeforeNextClass
                }
            next = next.withCourseLink(cid, courseWeek = cw, dueBeforeNextClass = dueBefore)
        }
        if ("blockStart" in args) {
            val raw = args.str("blockStart").orEmpty().trim()
            next =
                if (raw.isEmpty()) {
                    next.copy(blockStart = null, blockMinutes = null)
                } else {
                    next.copy(blockStart = parseDateTimeStrict(raw), blockMinutes = next.blockMinutes ?: 30)
                }
        }
        if ("blockMinutes" in args) {
            val bm = args.int("blockMinutes") ?: 0
            next = next.copy(blockMinutes = bm.takeIf { it > 0 })
        }
        if ("tags" in args) {
            next = next.copy(tags = args.strList("tags"))
        }

        val now = clock()
        val cs = Edits.save(snap, next, "MCP 修改待办「${next.title}」", now).copy(source = Source.CODE)
        repo.commit(cs)
        return buildJsonObject {
            put("id", next.id)
            put("changeSetId", cs.id)
            put("task", MintJson.encodeToJsonElement(Task.serializer(), next))
        }
    }

    private suspend fun completeTask(args: JsonObject): JsonElement {
        val id = args.str("id")?.trim()?.takeIf { it.isNotEmpty() } ?: throw McpToolError("缺少待办 id")
        val snap = repo.snapshot.value.live()
        val cur = snap.tasks.firstOrNull { it.id == id } ?: throw McpToolError("未找到待办：$id")
        val dropped = args.bool("dropped") ?: false
        val done = args.bool("done") ?: true
        val now = clock()
        val cs =
            if (dropped) {
                Edits.dropTasks(listOf(cur), "MCP 放弃待办「${cur.title}」", now).copy(source = Source.CODE)
            } else {
                Edits.toggleTask(snap, cur, done, now, nowProvider(), "MCP 完成待办「${cur.title}」").copy(source = Source.CODE)
            }
        repo.commit(cs)
        return buildJsonObject {
            put("id", cur.id)
            put("done", if (dropped) true else done)
            put("dropped", dropped)
            put("changeSetId", cs.id)
        }
    }

    private suspend fun deleteTask(args: JsonObject): JsonElement {
        val id = args.str("id")?.trim()?.takeIf { it.isNotEmpty() } ?: throw McpToolError("缺少待办 id")
        val snap = repo.snapshot.value.live()
        val cur = snap.tasks.firstOrNull { it.id == id } ?: throw McpToolError("未找到待办：$id")
        val now = clock()
        val cs = Edits.delete(snap, cur, "MCP 删除待办「${cur.title}」", now).copy(source = Source.CODE)
        repo.commit(cs)
        return buildJsonObject {
            put("deleted", id)
            put("changeSetId", cs.id)
        }
    }

    private fun getAgenda(args: JsonObject): JsonElement {
        val from = parseDateStrict(args.str("from") ?: throw McpToolError("缺少起始日期 from"))
        val to = parseDateStrict(args.str("to") ?: throw McpToolError("缺少结束日期 to"))
        if (to.isBefore(from)) throw McpToolError("结束日期不能早于起始日期")
        if (from.plusDays(92).isBefore(to)) throw McpToolError("单次查询跨度请不超过 92 天")
        val includeDone = args.bool("includeDone") ?: false
        val snap = repo.snapshot.value.live()
        val byDay = Agenda.range(snap, from, to, includeDoneTasks = includeDone)

        val days =
            buildJsonArray {
                for ((date, items) in byDay.entries.sortedBy { it.key }) {
                    add(
                        buildJsonObject {
                            put("date", date.toString())
                            put("dayOfWeek", date.dayOfWeek.value)
                            putJsonArray("items") {
                                for (item in items) {
                                    when (item) {
                                        is CourseItem -> {
                                            val o = item.occ
                                            add(
                                                buildJsonObject {
                                                    put("kind", "course")
                                                    put("courseKind", o.course.kind.name)
                                                    put("courseId", o.course.id)
                                                    put("title", o.course.name)
                                                    put("start", o.start.format(DT_FMT))
                                                    put("end", o.end.format(DT_FMT))
                                                    put("week", o.week)
                                                    put("periods", "${o.startPeriod}-${o.endPeriod}")
                                                    if (o.room.isNotBlank()) put("room", o.room)
                                                    if (o.course.teacher.isNotBlank()) put("teacher", o.course.teacher)
                                                    if (o.course.remindPersistent) put("remindPersistent", true)
                                                    put("rescheduled", o.rescheduled)
                                                },
                                            )
                                        }

                                        is BlockItem -> {
                                            add(
                                                buildJsonObject {
                                                    put("kind", "block")
                                                    put("taskId", item.task.id)
                                                    put("title", item.task.title)
                                                    put("start", item.start.format(DT_FMT))
                                                    put("end", item.end.format(DT_FMT))
                                                    put("done", item.task.done)
                                                    put("priority", item.task.priority)
                                                    if (item.task.remindPersistent) put("remindPersistent", true)
                                                    if (item.task.source == Source.PARCEL) {
                                                        put("source", Source.PARCEL.name)
                                                        item.task
                                                            .parcelCode()
                                                            .takeIf { it.isNotEmpty() }
                                                            ?.let { put("parcelCode", it) }
                                                        item.task
                                                            .parcelPlace()
                                                            .takeIf { it.isNotEmpty() }
                                                            ?.let { put("parcelPlace", it) }
                                                    }
                                                },
                                            )
                                        }

                                        is TaskItem -> {
                                            add(
                                                buildJsonObject {
                                                    put("kind", "task")
                                                    put("taskId", item.task.id)
                                                    put("title", item.task.title)
                                                    put("due", if (item.hasTime) item.due.format(DT_FMT) else item.due.toLocalDate().toString())
                                                    put("hasTime", item.hasTime)
                                                    put("done", item.task.done)
                                                    put("priority", item.task.priority)
                                                    if (item.task.remindPersistent) put("remindPersistent", true)
                                                    if (item.task.source == Source.PARCEL) {
                                                        put("source", Source.PARCEL.name)
                                                        item.task
                                                            .parcelCode()
                                                            .takeIf { it.isNotEmpty() }
                                                            ?.let { put("parcelCode", it) }
                                                        item.task
                                                            .parcelPlace()
                                                            .takeIf { it.isNotEmpty() }
                                                            ?.let { put("parcelPlace", it) }
                                                    }
                                                },
                                            )
                                        }

                                        is EventItem -> {
                                            add(
                                                buildJsonObject {
                                                    put("kind", "event")
                                                    put("eventKind", item.event.kind.name)
                                                    put("eventId", item.event.id)
                                                    put("title", item.event.title)
                                                    put("start", item.start.format(DT_FMT))
                                                    put("end", item.end.format(DT_FMT))
                                                    put("allDay", item.allDay)
                                                    if (item.event.location.isNotBlank()) put("location", item.event.location)
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        },
                    )
                }
            }
        return buildJsonObject {
            put("from", from.toString())
            put("to", to.toString())
            put("days", days)
        }
    }

    private fun listCourses(args: JsonObject): JsonElement {
        val kindRaw = args.str("kind")?.trim().orEmpty()
        val kindFilter: EventKind? =
            if (kindRaw.isEmpty() || kindRaw.equals("all", ignoreCase = true)) {
                null
            } else {
                runCatching { EventKind.valueOf(kindRaw.uppercase()) }
                    .getOrElse { throw McpToolError("kind 仅支持 all / NORMAL / EXAM / SHIFT / COUNTDOWN") }
            }
        val snap = repo.snapshot.value.live()
        return buildJsonObject {
            putJsonArray("semesters") {
                for (s in snap.semesters) {
                    add(
                        buildJsonObject {
                            put("id", s.id)
                            put("name", s.name)
                            put("week1Monday", s.week1Monday.toString())
                            put("totalWeeks", s.totalWeeks)
                            put("isCurrent", s.isCurrent)
                            putJsonArray("periods") {
                                for (p in s.periods) {
                                    add(
                                        buildJsonObject {
                                            put("index", p.index)
                                            put("start", p.start.toString())
                                            put("end", p.end.toString())
                                        },
                                    )
                                }
                            }
                        },
                    )
                }
            }
            putJsonArray("courses") {
                for (c in snap.courses.filter { kindFilter == null || it.kind == kindFilter }.sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }, { it.name }))) {
                    add(
                        buildJsonObject {
                            put("id", c.id)
                            put("semesterId", c.semesterId)
                            put("name", c.name)
                            put("kind", c.kind.name)
                            put("teacher", c.teacher)
                            put("room", c.room)
                            put("dayOfWeek", c.dayOfWeek)
                            put("startPeriod", c.startPeriod)
                            put("endPeriod", c.endPeriod)
                            c.startTime?.let { put("startTime", it.toString()) }
                            c.endTime?.let { put("endTime", it.toString()) }
                            putJsonArray("weeks") { c.weeks.sorted().forEach { w -> add(JsonPrimitive(w)) } }
                            put("colorIndex", c.colorIndex)
                            c.effectiveRemindMinutes.firstOrNull()?.let { put("remindMinutes", it) }
                            if (c.effectiveRemindMinutes.isNotEmpty()) {
                                putJsonArray("remindMinutesList") { c.effectiveRemindMinutes.forEach { m -> add(JsonPrimitive(m)) } }
                            }
                            if (c.remindPersistent) put("remindPersistent", true)
                            if (c.note.isNotBlank()) put("note", c.note)
                        },
                    )
                }
            }
            putJsonArray("exceptions") {
                for (ex in snap.exceptions) {
                    add(
                        buildJsonObject {
                            put("id", ex.id)
                            put("courseId", ex.courseId)
                            put("week", ex.week)
                            put("type", ex.type.name)
                            ex.newWeek?.let { put("newWeek", it) }
                            ex.newDayOfWeek?.let { put("newDayOfWeek", it) }
                            ex.newStartPeriod?.let { put("newStartPeriod", it) }
                            ex.newEndPeriod?.let { put("newEndPeriod", it) }
                            ex.newRoom?.let { put("newRoom", it) }
                        },
                    )
                }
            }
        }
    }

    private suspend fun saveCourse(args: JsonObject): JsonElement {
        val snap = repo.snapshot.value.live()
        val requestedId = args.str("id")?.trim()?.takeIf { it.isNotEmpty() }
        val existing =
            if (requestedId != null) {
                snap.courses.firstOrNull { it.id == requestedId } ?: throw McpToolError("未找到课程：$requestedId")
            } else {
                null
            }

        val semesterId =
            args.str("semesterId")?.trim()?.takeIf { it.isNotEmpty() }
                ?: existing?.semesterId
                ?: snap.currentSemester?.id
                ?: throw McpToolError("当前没有可用学期")
        if (snap.semesters.none { it.id == semesterId }) {
            throw McpToolError("学期不存在：$semesterId")
        }

        val name =
            args.str("name")?.trim()?.also { if (it.isEmpty()) throw McpToolError("课程名称不能为空") }
                ?: existing?.name
                ?: throw McpToolError("课程名称不能为空")
        val kind =
            args.str("kind")?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                runCatching { EventKind.valueOf(raw.uppercase()) }
                    .getOrElse { throw McpToolError("kind 仅支持 NORMAL / EXAM / SHIFT / COUNTDOWN") }
            } ?: existing?.kind ?: EventKind.NORMAL
        val dayOfWeek =
            (args.int("dayOfWeek") ?: existing?.dayOfWeek ?: throw McpToolError("缺少星期几 dayOfWeek"))
                .also { if (it !in 1..7) throw McpToolError("dayOfWeek 须在 1..7 之间") }
        val startPeriod =
            (args.int("startPeriod") ?: existing?.startPeriod ?: throw McpToolError("缺少开始节次 startPeriod"))
                .also { if (it < 1) throw McpToolError("startPeriod 须为正整数") }
        val endPeriod =
            (args.int("endPeriod") ?: existing?.endPeriod ?: throw McpToolError("缺少结束节次 endPeriod"))
                .also { if (it < startPeriod) throw McpToolError("endPeriod 不能小于 startPeriod") }
        val weeks =
            if ("weeks" in args) {
                args.intList("weeks").filter { it > 0 }.toSet().also {
                    if (it.isEmpty()) throw McpToolError("weeks 不能为空")
                }
            } else {
                existing?.weeks ?: throw McpToolError("缺少上课周次 weeks")
            }
        val startTime =
            if ("startTime" in args) {
                val raw = args.str("startTime").orEmpty().trim()
                if (raw.isEmpty()) null else parseTimeStrict(raw)
            } else {
                existing?.startTime
            }
        val endTime =
            if ("endTime" in args) {
                val raw = args.str("endTime").orEmpty().trim()
                if (raw.isEmpty()) null else parseTimeStrict(raw)
            } else {
                existing?.endTime
            }
        val reminders =
            when {
                "remindMinutesList" in args -> {
                    args.intList("remindMinutesList")
                }

                "remindMinutes" in args -> {
                    val rm = args.int("remindMinutes")
                    if (rm == null || rm < 0) emptyList() else listOf(rm)
                }

                else -> {
                    existing?.effectiveRemindMinutes.orEmpty()
                }
            }
        val now = clock()
        val course =
            (
                existing?.copy(
                    semesterId = semesterId,
                    name = name,
                    teacher = if ("teacher" in args) args.str("teacher").orEmpty() else existing.teacher,
                    room = if ("room" in args) args.str("room").orEmpty() else existing.room,
                    dayOfWeek = dayOfWeek,
                    startPeriod = startPeriod,
                    endPeriod = endPeriod,
                    weeks = weeks,
                    colorIndex = (args.int("colorIndex") ?: existing.colorIndex).coerceIn(0, 7),
                    remindMinutes = reminders.firstOrNull(),
                    remindMinutesList = reminders,
                    note = if ("note" in args) args.str("note").orEmpty() else existing.note,
                    kind = kind,
                    remindPersistent = args.bool("remindPersistent") ?: existing.remindPersistent,
                    startTime = startTime,
                    endTime = endTime,
                    updatedAt = now,
                ) ?: Course(
                    id = Ids.next(),
                    semesterId = semesterId,
                    name = name,
                    teacher = args.str("teacher").orEmpty(),
                    room = args.str("room").orEmpty(),
                    dayOfWeek = dayOfWeek,
                    startPeriod = startPeriod,
                    endPeriod = endPeriod,
                    weeks = weeks,
                    colorIndex = (args.int("colorIndex") ?: 0).coerceIn(0, 7),
                    remindMinutes = reminders.firstOrNull(),
                    remindMinutesList = reminders,
                    note = args.str("note").orEmpty(),
                    source = Source.CODE,
                    updatedAt = now,
                    kind = kind,
                    remindPersistent = args.bool("remindPersistent") ?: false,
                    startTime = startTime,
                    endTime = endTime,
                )
            )
        val desc = if (existing == null) "MCP 新建课程「$name」" else "MCP 修改课程「$name」"
        val cs = Edits.save(snap, course, desc, now).copy(source = Source.CODE)
        repo.commit(cs)
        return buildJsonObject {
            put("id", course.id)
            put("name", course.name)
            put("kind", course.kind.name)
            put("changeSetId", cs.id)
        }
    }

    private fun listParcels(args: JsonObject): JsonElement {
        val status = args.str("status")?.lowercase()?.ifBlank { "open" } ?: "open"
        val snap = repo.snapshot.value.live()
        val matched =
            snap.tasks.filter { t ->
                if (t.source != Source.PARCEL) return@filter false
                when (status) {
                    "open" -> !t.done
                    "done" -> t.done && !t.dropped
                    "all" -> true
                    else -> throw McpToolError("status 仅支持 open / done / all")
                }
            }
        return buildJsonObject {
            put("total", matched.size)
            putJsonArray("parcels") {
                matched.forEach { t ->
                    val code = t.parcelCode()
                    val place = t.parcelPlace()
                    val company = t.parcelCompany()
                    val keyLocation = if (place.isNotEmpty()) ParcelPlaceHighlight.extractKeyLocation(place) else ""
                    add(
                        buildJsonObject {
                            put("id", t.id)
                            put("title", t.title)
                            put("code", code)
                            put("place", place)
                            put("keyLocation", keyLocation)
                            put("company", company)
                            t.due?.let { put("due", if (t.dueHasTime) it.format(DT_FMT) else it.toLocalDate().toString()) }
                            put("done", t.done)
                            if (t.note.isNotBlank()) put("note", t.note)
                        },
                    )
                }
            }
        }
    }

    private fun listExams(args: JsonObject): JsonElement {
        val snap = repo.snapshot.value.live()
        val semId = args.str("semesterId")?.trim()?.takeIf { it.isNotEmpty() } ?: snap.currentSemester?.id
        val includeFinished = args.bool("includeFinished") ?: true
        val st = settings()
        val grades =
            jxfw
                ?.gradesState
                ?.value
                ?.grades
                .orEmpty()
        val schedule =
            ExamSchedule.build(
                snap = snap,
                now = nowProvider(),
                grades = grades,
                manualDeferredKeys = st.deferredExamKeys,
                dismissedAutoDeferredKeys = st.dismissedAutoDeferredExamKeys,
                semesterId = semId,
            )
        return buildJsonObject {
            putJsonArray("upcoming") { schedule.upcoming.forEach { add(examEntryToJson(it)) } }
            putJsonArray("deferred") { schedule.deferred.forEach { add(examEntryToJson(it)) } }
            putJsonArray("finished") {
                if (includeFinished) {
                    schedule.finished.forEach { add(examEntryToJson(it)) }
                }
            }
        }
    }

    private fun getWorkStudySummary(args: JsonObject): JsonElement {
        val now = nowProvider()
        val ym = args.str("month")?.takeIf { it.isNotBlank() }?.let(::parseYearMonthStrict) ?: YearMonth.from(now)
        val monthStr = ym.toString()
        val snap = repo.snapshot.value.live()
        val st = settings()
        val ws = workStudy
        if (ws != null && ws.isSupported && ws.state.value.lastSyncAt == null) {
            ws.hydrate()
        }
        val summary =
            WorkStudyLogic.summarizeMonth(
                snapshot = snap,
                month = ym,
                hourlyWage = st.workStudyHourlyWage.toDouble(),
                courseTitle = shiftCourseTitle(),
                onePeriodOneHour = st.workStudyOnePeriodOneHour,
                now = now,
            )
        val wsStateOpt = ws?.takeIf { it.isSupported }?.state?.value
        val remoteItems = wsStateOpt?.monthCache(monthStr)?.items.orEmpty()
        val policy = st.workStudyPolicy
        val carryIn =
            WorkStudyBalancePlanner.resolveCarryIn(
                snapshot = snap,
                targetMonth = ym,
                recordedCarryovers = st.workStudyCarryovers,
                hourlyWage = st.workStudyHourlyWage.toDouble(),
                courseTitle = shiftCourseTitle(),
                onePeriodOneHour = st.workStudyOnePeriodOneHour,
                policy = policy,
            )
        val balancePlan =
            WorkStudyBalancePlanner.planMonth(
                snapshot = snap,
                summary = summary,
                remoteItems = remoteItems,
                carryIn = carryIn,
                policy = policy,
                onePeriodOneHour = st.workStudyOnePeriodOneHour,
                courseTitle = shiftCourseTitle(),
            )
        return buildJsonObject {
            put("month", monthStr)
            putJsonObject("balance") {
                put("enabled", policy.enabled)
                put("weeklyCapHours", policy.weeklyCapHours)
                put("monthlyCapHours", policy.monthlyCapHours)
                put("actualHours", balancePlan.actualHours)
                put("carryInHours", balancePlan.carryInHours)
                put("carryOutHours", balancePlan.carryOutHours)
                put("carryOutTargetMonth", balancePlan.carryOutTargetMonth.toString())
                put("totalReportableHours", balancePlan.totalReportableHours)
                put("hasBalancedChanges", balancePlan.hasBalancedChanges)
                put("lockedOverCapWeeks", balancePlan.lockedOverCapWeeks)
                putJsonArray("weeks") {
                    for (w in balancePlan.weeks) {
                        add(
                            buildJsonObject {
                                put("weekStart", w.weekStart.toString())
                                put("weekEnd", w.weekEnd.toString())
                                put("rawHours", w.rawHours)
                                put("lockedHours", w.lockedHours)
                                put("plannedHours", w.plannedHours)
                                put("overCap", w.overCap)
                                put("lockedOverCap", w.lockedOverCap)
                            },
                        )
                    }
                }
            }
            putJsonObject("local") {
                put("workedHours", summary.workedHours)
                put("workedWage", summary.workedWage)
                put("totalHours", summary.totalHours)
                put("estimatedWage", summary.estimatedWage)
                put("hourlyWage", summary.hourlyWage)
                putJsonArray("shifts") {
                    for (s in summary.shifts) {
                        add(
                            buildJsonObject {
                                put("courseId", s.courseId)
                                put("week", s.week)
                                put("date", s.date.toString())
                                put("startPeriod", s.startPeriod)
                                put("endPeriod", s.endPeriod)
                                put("startTime", s.startTime.toString())
                                put("endTime", s.endTime.toString())
                                put("hours", s.hours)
                                put("worked", s.worked)
                            },
                        )
                    }
                }
            }
            putJsonObject("cloud") {
                if (ws == null || !ws.isSupported) {
                    put("supported", false)
                } else {
                    val wsState = ws.state.value
                    val cache = wsState.monthCache(monthStr)
                    put("supported", true)
                    if (wsState.jobName.isNotBlank()) put("jobName", wsState.jobName)
                    cache?.lastSyncAt?.let { put("lastSyncAt", it) }
                    cache?.brief?.let { b ->
                        putJsonObject("brief") {
                            put("workDays", b.workDays)
                            put("hourlyWage", b.hourlyWage)
                            put("workingHours", b.workingHours)
                            put("wage", b.wage)
                        }
                    }
                    putJsonArray("items") {
                        cache?.items.orEmpty().forEach { item ->
                            add(
                                buildJsonObject {
                                    put("id", item.id)
                                    put("workDate", item.workDate)
                                    putJsonArray("timeSequence") { item.timeSequence.forEach { add(JsonPrimitive(it)) } }
                                    put("evaluation", item.evaluation)
                                    put("workingHours", item.workingHours)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun getGrades(args: JsonObject): JsonElement {
        val adapter = jxfw
        if (adapter == null || !adapter.isSupported) {
            return buildJsonObject { put("supported", false) }
        }
        if (adapter.gradesState.value.fetchedAt == null) {
            adapter.hydrateGrades()
        }
        val gs = adapter.gradesState.value
        val term = args.str("term")?.trim()?.takeIf { it.isNotEmpty() }
        val planOnly = args.bool("planOnly") ?: true
        val planCodes = gs.plan?.courseCodes.orEmpty()
        val hasStudyPlan = planCodes.isNotEmpty()
        val byTerm = if (term == null) gs.grades else gs.grades.filter { it.term == term }
        val unevaluatedCount = byTerm.count { it.unevaluated }
        val selected =
            if (planOnly && hasStudyPlan) {
                val counted = JxfwParse.countedGradeKeys(planCodes, gs.grades)
                byTerm.filter { it.filterKey in counted }
            } else {
                byTerm
            }
        val summary = JxfwParse.summarizeGrades(selected)
        return buildJsonObject {
            put("supported", true)
            gs.fetchedAt?.let { put("fetchedAt", it) }
            put("hasStudyPlan", hasStudyPlan)
            putJsonObject("summary") {
                put("totalCredits", summary.totalCredits)
                put("earnedCredits", summary.earnedCredits)
                put("gpaCredits", summary.gpaCredits)
                summary.weightedGpa?.let { put("weightedGpa", it) }
                put("count", summary.count)
            }
            put("unevaluatedCount", unevaluatedCount)
            putJsonArray("grades") {
                selected.forEach { g ->
                    add(
                        buildJsonObject {
                            put("term", g.term)
                            if (g.code.isNotBlank()) put("code", g.code)
                            put("name", g.name)
                            g.credit?.let { put("credit", it) }
                            if (g.score.isNotBlank()) put("score", g.score)
                            g.gpa?.let { put("gpa", it) }
                            if (g.category.isNotBlank()) put("category", g.category)
                            if (g.studyMode.isNotBlank()) put("studyMode", g.studyMode)
                            if (g.examType.isNotBlank()) put("examType", g.examType)
                            if (g.status.isNotBlank()) put("status", g.status)
                            if (g.unevaluated) put("unevaluated", true)
                        },
                    )
                }
            }
        }
    }

    private fun listNotices(args: JsonObject): JsonElement {
        val adapter = jxfw
        if (adapter == null || !adapter.isSupported) {
            return buildJsonObject { put("supported", false) }
        }
        if (adapter.noticesState.value.fetchedAt == null) {
            adapter.hydrateNotices()
        }
        val ns = adapter.noticesState.value
        val unreadOnly = args.bool("unreadOnly") ?: false
        val limit = (args.int("limit") ?: 20).coerceIn(1, 50)
        val unreadIds = ns.activeUnreadIds
        val filtered =
            ns.notices
                .filter { ns.isSourceEnabled(it.source) && (!unreadOnly || it.id in unreadIds) }
                .take(limit)
        return buildJsonObject {
            put("supported", true)
            ns.fetchedAt?.let { put("fetchedAt", it) }
            put("unreadCount", unreadIds.size)
            putJsonArray("notices") {
                filtered.forEach { n ->
                    add(
                        buildJsonObject {
                            put("id", n.id)
                            put("title", n.title)
                            if (n.date.isNotBlank()) put("date", n.date)
                            if (n.url.isNotBlank()) put("url", n.url)
                            put("source", n.source.name)
                            put("unread", n.id in unreadIds)
                        },
                    )
                }
            }
        }
    }

    private fun getCampusStatus(): JsonElement {
        val hw = hotWater
        if (hw != null && hw.isSupported && hw.state.value.lastCheckAt == 0L) {
            hw.hydrate()
        }
        val tz = tzcs
        if (tz != null && tz.isSupported && tz.state.value.fetchedAt == null) {
            tz.hydrate()
        }
        val jx = jxfw
        return buildJsonObject {
            putJsonObject("hotWater") {
                if (hw == null || !hw.isSupported) {
                    put("supported", false)
                } else {
                    val s = hw.state.value
                    put("supported", true)
                    put("isBound", s.isBound)
                    put("phase", s.phase.name)
                    put("isArrearage", s.isArrearage)
                    put("arrearsYuan", s.arrearsYuan)
                    put("canUseAmount", s.canUseAmount)
                    put("lastCheckAt", s.lastCheckAt)
                }
            }
            putJsonObject("evaluations") {
                if (jx == null || !jx.isSupported) {
                    put("supported", false)
                } else {
                    val s = jx.evalState.value
                    put("supported", true)
                    if (s.term.isNotBlank()) put("term", s.term)
                    put("pendingCount", s.pendingCount)
                    put("doneCount", s.doneCount)
                    s.fetchedAt?.let { put("fetchedAt", it) }
                }
            }
            putJsonObject("physicalTest") {
                if (tz == null || !tz.isSupported) {
                    put("supported", false)
                } else {
                    val s = tz.state.value
                    val latest = s.latestSummaryReport
                    put("supported", true)
                    latest?.year?.let { put("latestYear", it) }
                    latest?.totalScore?.takeIf { it.isNotBlank() }?.let { put("totalScore", it) }
                    latest?.totalGrade?.takeIf { it.isNotBlank() }?.let { put("level", it) }
                    s.fetchedAt?.let { put("fetchedAt", it) }
                }
            }
        }
    }

    private suspend fun undoChange(args: JsonObject): JsonElement {
        repo.ensureHistoryLoaded()
        val requestedId = args.str("changeSetId")?.trim()?.takeIf { it.isNotEmpty() }
        val ops = repo.history.value
        val target =
            if (requestedId != null) {
                ops.firstOrNull { it.id == requestedId } ?: throw McpToolError("未找到操作记录：$requestedId")
            } else {
                ops.firstOrNull { repo.undoable(it) } ?: throw McpToolError("当前没有可撤销的操作")
            }
        val ok = repo.undo(target.id)
        if (!ok) throw McpToolError("无法撤销操作 ${target.id}（后续修改可能已覆盖同一记录）")
        return buildJsonObject {
            put("undone", true)
            put("changeSetId", target.id)
            put("description", target.description)
        }
    }

    companion object {
        private val DT_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

        private fun emptyObjectSchema(): JsonObject =
            buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {}
            }

        private fun objectSchema(
            required: List<String>,
            vararg props: Pair<String, JsonObject>,
        ): JsonObject =
            buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    for ((k, v) in props) put(k, v)
                }
                if (required.isNotEmpty()) {
                    putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
                }
            }

        private fun prop(
            type: String,
            desc: String,
        ): JsonObject =
            buildJsonObject {
                put("type", type)
                put("description", desc)
            }

        private fun arrayProp(
            itemType: String,
            desc: String,
        ): JsonObject =
            buildJsonObject {
                put("type", "array")
                put("description", desc)
                putJsonObject("items") { put("type", itemType) }
            }

        private fun repeatSchema(desc: String): JsonObject =
            buildJsonObject {
                put("type", "object")
                put("description", desc)
                putJsonObject("properties") {
                    put("freq", prop("string", "DAILY / WEEKLY / MONTHLY / YEARLY / NONE"))
                    put("interval", prop("integer", "间隔数，默认 1"))
                    put("byDays", arrayProp("integer", "WEEKLY：1=周一 … 7=周日；MONTHLY / YEARLY：1…31 日"))
                    put("byMonths", arrayProp("integer", "仅 YEARLY：1…12 月"))
                    put("until", prop("string", "重复截止日期 YYYY-MM-DD"))
                    put("count", prop("integer", "重复次数"))
                }
            }

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull

        private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

        private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

        private fun JsonObject.strList(key: String): List<String> =
            (this[key] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
                .orEmpty()

        private fun JsonObject.intList(key: String): List<Int> =
            (this[key] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.intOrNull?.takeIf { m -> m >= 0 } }
                ?.distinct()
                ?.sorted()
                .orEmpty()

        private fun parseDateStrict(raw: String): LocalDate =
            runCatching { LocalDate.parse(raw.trim()) }
                .getOrElse { throw McpToolError("日期格式应为 YYYY-MM-DD，收到：$raw") }

        private fun parseTimeStrict(raw: String): LocalTime =
            runCatching { LocalTime.parse(raw.trim()) }
                .getOrElse { throw McpToolError("时刻格式应为 HH:MM，收到：$raw") }

        private fun parseYearMonthStrict(raw: String): YearMonth =
            runCatching { YearMonth.parse(raw.trim()) }
                .getOrElse { throw McpToolError("月份格式应为 YYYY-MM，收到：$raw") }

        private fun Task.parcelCode(): String = (extra["code"] ?: extra["pickupCode"]).orEmpty().trim()

        private fun Task.parcelPlace(): String = (extra["place"] ?: extra["pickupPlace"]).orEmpty().trim()

        private fun Task.parcelCompany(): String = extra["company"].orEmpty().trim()

        private fun examEntryToJson(entry: ExamEntry): JsonObject =
            buildJsonObject {
                put("key", entry.key)
                put("title", entry.title)
                put("badge", entry.badge)
                put("start", entry.start.format(DT_FMT))
                put("end", entry.end.format(DT_FMT))
                entry.week?.let { put("week", it) }
                if (entry.room.isNotBlank()) put("room", entry.room)
                entry.seat?.takeIf { it.isNotBlank() }?.let { put("seat", it) }
                if (entry.teacher.isNotBlank()) put("teacher", entry.teacher)
                put("status", entry.status.name)
                put("sourceKind", entry.sourceKind.name)
                put("sourceId", entry.sourceId)
            }

        private fun parseDateTimeStrict(raw: String): LocalDateTime {
            val norm = raw.trim().replace(' ', 'T')
            return runCatching { LocalDateTime.parse(norm) }
                .getOrElse { throw McpToolError("时刻格式应为 YYYY-MM-DD HH:MM，收到：$raw") }
        }

        private fun parseDateOrDateTime(raw: String): Pair<LocalDateTime, Boolean> {
            val s = raw.trim().replace(' ', 'T')
            runCatching { LocalDate.parse(s) }.getOrNull()?.let { d ->
                return d.atTime(23, 59) to false
            }
            runCatching { LocalDateTime.parse(s) }.getOrNull()?.let { dt ->
                return dt to true
            }
            throw McpToolError("时间格式应为 YYYY-MM-DD 或 YYYY-MM-DD HH:MM，收到：$raw")
        }

        private fun parseRepeat(obj: JsonObject): Recurrence? {
            val freqRaw = obj.str("freq")?.trim()?.uppercase() ?: return null
            if (freqRaw.isEmpty() || freqRaw == "NONE") return null
            val freq =
                runCatching { Freq.valueOf(freqRaw) }
                    .getOrElse { throw McpToolError("不支持的重复频率：$freqRaw") }
            val interval = (obj.int("interval") ?: 1).coerceIn(1, 365)
            val rawDays =
                (obj["byDays"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }
                    ?.toSet()
                    .orEmpty()
            // 同一个字段周内指星期几、月/年内指第几天，按频率各自校验
            val byDays =
                when (freq) {
                    Freq.WEEKLY -> rawDays.filter { it in 1..7 }.toSet()
                    Freq.MONTHLY, Freq.YEARLY -> rawDays.filter { it in 1..31 }.toSet()
                    Freq.DAILY -> emptySet()
                }
            val byMonths =
                if (freq == Freq.YEARLY) {
                    (obj["byMonths"] as? JsonArray)
                        ?.mapNotNull { (it as? JsonPrimitive)?.intOrNull?.takeIf { m -> m in 1..12 } }
                        ?.toSet()
                        .orEmpty()
                } else {
                    emptySet()
                }
            val until = obj.str("until")?.takeIf { it.isNotBlank() }?.let(::parseDateStrict)
            val count = obj.int("count")?.takeIf { it > 0 }
            return Recurrence(freq = freq, interval = interval, byDays = byDays, until = until, count = count, byMonths = byMonths)
        }
    }
}
