package app.goke.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import app.goke.GokeApp
import app.goke.R
import app.goke.core.change.ChangeSet
import app.goke.data.Attachments
import app.goke.data.Telemetry
import app.goke.ui.components.UndoPrompt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

enum class Tab { TODAY, TIMETABLE, CALENDAR, TODO, ME }

/** 返回栈单条记录：唯一 [id] 供转场 key、SaveableStateHolder 隔离与防重入 pop 使用；[depth] 决定入栈/出栈方向。 */
data class BackEntry(
    val id: Long,
    val route: Route,
    val depth: Int,
)

@Serializable
sealed interface Route {
    /** 目标课表 ID；为空时默认编辑主课表。 */
    @Serializable data class EditTimetable(
        val semesterId: String? = null,
    ) : Route

    @Serializable data object Appearance : Route

    @Serializable data object TimetableStyle : Route

    @Serializable data object Preferences : Route

    @Serializable data object Reminders : Route

    @Serializable data object Widgets : Route

    @Serializable data object Trash : Route

    @Serializable data object Parcel : Route

    @Serializable data object ShowSms : Route

    @Serializable data object HotWater : Route

    @Serializable data object HotWaterBills : Route

    @Serializable data object WorkStudy : Route

    @Serializable data object Erke : Route

    @Serializable data object Repair : Route

    @Serializable data object Mcp : Route

    @Serializable data object LanWeb : Route

    @Serializable data object DeveloperTools : Route

    /** 目标课表 ID；为空时默认编辑主课表作息。 */
    @Serializable data class Periods(
        val semesterId: String? = null,
    ) : Route

    @Serializable data object About : Route

    /** 离线帮助与常见问题；[initialArticleId] 非空时自动展开对应条目，[initialCategory] 非空时预设分类筛选。 */
    @Serializable data class Faq(
        val initialArticleId: String? = null,
        val initialCategory: String? = null,
    ) : Route

    @Serializable data object Data : Route

    /** 目标课表 ID；为空时默认分享主课表。 */
    @Serializable data class TimetableShare(
        val semesterId: String? = null,
    ) : Route

    @Serializable data object CalendarSync : Route

    /** [returnToCaller] 为 true 时仅登录教务并返回调用页，不执行课表同步或切回课表 Tab。 */
    @Serializable data class Jxfw(
        val returnToCaller: Boolean = false,
    ) : Route

    @Serializable data object JxfwNotices : Route

    @Serializable data object Grades : Route

    @Serializable data object Exams : Route

    /** 倒数日中心：[openCreate] 为 true 时自动弹出新建倒数日面板。 */
    @Serializable data class Countdowns(
        val openCreate: Boolean = false,
    ) : Route

    @Serializable data object PhysicalTest : Route

    @Serializable data object Classroom : Route

    @Serializable data object CourseSelection : Route

    /** [courseName] 非空表示从成绩页「去评教」跳进来，命中唯一同名课程时直接打开问卷。 */
    @Serializable data class Evaluation(
        val courseName: String? = null,
    ) : Route

    @Serializable data object Reliability : Route

    /** uri 为空表示先让用户选择文件；[targetSemesterId] 非空时预选目标课表。 */
    @Serializable data class Import(
        val uri: String?,
        val targetSemesterId: String? = null,
    ) : Route

    /** 从同学分享的课表链接或分享码导入；[initialInput] 非空时自动填入并拉取；[targetSemesterId] 非空时预选目标课表。 */
    @Serializable data class ShareImport(
        val initialInput: String? = null,
        val targetSemesterId: String? = null,
    ) : Route

    @Serializable data class CourseEdit(
        val id: String? = null,
        val initialDow: Int? = null,
        val initialPeriod: Int? = null,
        val initialEndPeriod: Int? = null,
        val initialWeek: Int? = null,
        val initialKind: String? = null,
        val initialName: String? = null,
        val initialRoom: String? = null,
        val openSlotPicker: Boolean = false,
        /** 聚焦到某一节具体课时的原教学周（`CourseOccurrence.originalWeek`）；非空且 [id] 非空时进入单课直接编辑。 */
        val focusWeek: Int? = null,
        /** 目标课表 ID；新建课程时归属到当前浏览课表而非写死主课表。 */
        val semesterId: String? = null,
        /** 进入单课直接编辑时是否自动滚动并聚焦到内联周次选择器。 */
        val focusWeekPicker: Boolean = false,
    ) : Route

    /** 唯一的编辑页：新建 / 修改共用；[id] 为空时 [text] 是带过来的草稿标题。 */
    @Serializable data class TodoEdit(
        val id: String? = null,
        val date: String? = null,
        // 课表格子上框选带来的起止时刻（ISO），新建时预填
        val start: String? = null,
        val end: String? = null,
        val text: String? = null,
        /** 快速添加带过来的备注草稿。 */
        val note: String? = null,
        /** 从空教室等入口预填地点。 */
        val location: String? = null,
        /** 从课程页「加一条待办」带过来的关联课程。 */
        val courseId: String? = null,
        /** 钉死到某一节具体课时的原教学周（`CourseOccurrence.originalWeek`）。 */
        val courseWeek: Int? = null,
        /** 周历上框选了几天：其余日期（ISO，逗号分隔）跟着一起建。 */
        val extraDates: String? = null,
        val listId: String? = null,
        val remindMinutes: Int? = null,
        val remindList: String? = null,
        val remindPersistent: Boolean = false,
        val repeatFreq: String? = null,
        val repeatInterval: Int = 1,
        val repeatUntil: String? = null,
        val repeatByDays: String? = null,
        val repeatByMonths: String? = null,
        val ignoredTokens: List<String> = emptyList(),
        val priority: Int = 0,
        val tags: List<String> = emptyList(),
        val pendingListName: String? = null,
    ) : Route

    /** 任务关联专注计时器（番茄钟 / 正计时）。 */
    @Serializable data class FocusTimer(
        val taskId: String? = null,
    ) : Route

    /** 专注统计与时间线。 */
    @Serializable data object FocusStats : Route

    /** 习惯打卡列表页。 */
    @Serializable data object Habits : Route

    /** 新建或编辑习惯页。 */
    @Serializable data class HabitEdit(
        val id: String? = null,
    ) : Route

    /** 习惯详情、月度复盘表与年度热力图页。 */
    @Serializable data class HabitDetail(
        val id: String,
    ) : Route
}

/** 顶层 Tab 的白名单页面键，供匿名页面统计使用，不含任何业务参数。 */
fun Tab.screenKey(): String =
    when (this) {
        Tab.TODAY -> "today"
        Tab.TIMETABLE -> "timetable"
        Tab.CALENDAR -> "calendar"
        Tab.TODO -> "todo"
        Tab.ME -> "me"
    }

/** 二级页 Route 的白名单页面键，供匿名页面统计使用，不含任何业务参数。 */
fun Route.screenKey(): String =
    when (this) {
        is Route.EditTimetable -> "edit_timetable"
        Route.Appearance -> "appearance"
        Route.TimetableStyle -> "timetable_style"
        Route.Preferences -> "preferences"
        Route.Reminders -> "reminders"
        Route.Widgets -> "widgets"
        Route.Trash -> "trash"
        Route.Parcel -> "parcel"
        Route.ShowSms -> "show_sms"
        Route.HotWater -> "hot_water"
        Route.HotWaterBills -> "hot_water_bills"
        Route.WorkStudy -> "work_study"
        Route.Erke -> "erke"
        Route.Repair -> "repair"
        Route.Mcp -> "mcp"
        Route.LanWeb -> "lan_web"
        Route.DeveloperTools -> "developer_tools"
        is Route.Periods -> "periods"
        Route.About -> "about"
        is Route.Faq -> "faq"
        Route.Data -> "data"
        is Route.TimetableShare -> "timetable_share"
        Route.CalendarSync -> "calendar_sync"
        is Route.Jxfw -> "jxfw"
        Route.JxfwNotices -> "jxfw_notices"
        Route.Grades -> "grades"
        Route.Exams -> "exams"
        is Route.Countdowns -> "countdowns"
        Route.PhysicalTest -> "physical_test"
        Route.Classroom -> "classroom"
        Route.CourseSelection -> "course_selection"
        is Route.Evaluation -> "evaluation"
        Route.Reliability -> "reliability"
        is Route.Import -> "import"
        is Route.ShareImport -> "share_import"
        is Route.CourseEdit -> "course_edit"
        is Route.TodoEdit -> "todo_edit"
        is Route.FocusTimer -> "focus_timer"
        Route.FocusStats -> "focus_stats"
        Route.Habits -> "habits"
        is Route.HabitEdit -> "habit_edit"
        is Route.HabitDetail -> "habit_detail"
    }

/**
 * 导航门面：由状态驱动的返回栈（Nav3 风格）替代 NavHostController，避免上游
 * NavHost 内置 PredictiveBackHandler 导致二级页返回锁死。
 * Tab 状态仍在此处（Tab 层常驻组合，切换零重组）。
 */
class Nav(
    initialTab: Tab = Tab.TIMETABLE,
) {
    private var nextId = 1L

    var tab by mutableStateOf(initialTab)

    /** 压栈中的二级页返回栈（空表示当前位于底层常驻 Tabs）。 */
    val stack: SnapshotStateList<BackEntry> = mutableStateListOf()

    val topEntry: BackEntry?
        get() = stack.lastOrNull()

    val onRoute: Boolean
        get() = stack.isNotEmpty()

    /** 外部分享来的多行文字，待办页的快速添加接手并给出批量预览。 */
    var pendingAddText by mutableStateOf<String?>(null)

    /** 快速添加浮层展开中。浮层是模态层：底栏与撤销条都要让位，不能再叠在输入区上。 */
    var composerOpen by mutableStateOf(false)

    /** 底部抽屉模态打开中（Tab 级）：底栏与撤销条同步让位。 */
    var sheetOpen by mutableStateOf(false)

    /** 全局跨实体搜索抽屉是否打开。 */
    var globalSearchOpen by mutableStateOf(false)

    fun openGlobalSearch() {
        globalSearchOpen = true
    }

    fun openTask(id: String) {
        push(Route.TodoEdit(id = id))
    }

    /** 要求课表跳到某一天（冲突面板「去查看」用），课表消费后清空。 */
    var focusDate by mutableStateOf<java.time.LocalDate?>(null)

    /** 要求日历跳到某一天（晚间明日预告通知点击用），日历消费后清空。 */
    var pendingCalendarDate by mutableStateOf<java.time.LocalDate?>(null)

    /** 要求日历打开某条日程详情抽屉（全局搜索点击日程/考试用），日历消费后清空。 */
    var pendingEventId by mutableStateOf<String?>(null)

    /** 要求课表打开某门课程的只读详情抽屉（DeepLink.Course 用），课表消费后清空。 */
    var pendingCourseId by mutableStateOf<String?>(null)

    /** 要求课表切换到指定学期视图（教务同步指定学期后跳转用），课表消费后清空。 */
    var pendingSemesterId by mutableStateOf<String?>(null)

    /** 再次点按当前 Tab 时自增，供各 Tab 内滚动回顶部。 */
    var reselect by mutableIntStateOf(0)

    /** 仅登录模式教务认证成功返回后自增，供原校园工具页自动刷新数据。 */
    var jxfwAuthTick by mutableIntStateOf(0)

    fun select(t: Tab) {
        if (tab == t) reselect++ else tab = t
    }

    fun push(r: Route) {
        if (stack.lastOrNull()?.route == r) return
        stack.add(BackEntry(id = nextId++, route = r, depth = stack.size + 1))
    }

    fun pop(): Boolean {
        if (stack.isEmpty()) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    /** 按 entryId 安全弹栈：防止退出动画期间双击或重复触发误弹下层页面。 */
    fun pop(entryId: Long): Boolean {
        val idx = stack.indexOfLast { it.id == entryId }
        if (idx < 0) return false
        while (stack.size > idx) {
            stack.removeAt(stack.lastIndex)
        }
        return true
    }

    /**
     * 删除习惯后安全退栈：弹出当前 [Route.HabitEdit] 条目，并在其紧邻下层为同 [habitId] 的
     * [Route.HabitDetail] 时一并弹出，避免回到已删除习惯的空态详情页；不影响其他习惯详情页或更早路由。
     */
    fun popDeletedHabit(
        habitId: String,
        entryId: Long? = null,
    ): Boolean {
        val editIdx =
            if (entryId != null) {
                stack.indexOfLast { it.id == entryId }
            } else {
                stack.indexOfLast { it.route == Route.HabitEdit(habitId) }
            }
        if (editIdx < 0) return false
        val detailIdx = editIdx - 1
        val targetIdx =
            if (detailIdx >= 0 && stack[detailIdx].route == Route.HabitDetail(habitId)) {
                detailIdx
            } else {
                editIdx
            }
        while (stack.size > targetIdx) {
            stack.removeAt(stack.lastIndex)
        }
        return true
    }

    /** 关闭全部压栈页，回到 Tab 层（如「预览到课表」）。 */
    fun clearToRoot(): Boolean {
        if (stack.isEmpty()) return false
        stack.clear()
        return true
    }

    fun back(): Boolean = pop() || (tab != Tab.TIMETABLE).also { if (it) tab = Tab.TIMETABLE }
}

@Composable
fun rememberNav(initialTab: Tab = Tab.TIMETABLE): Nav = remember { Nav(initialTab) }

/** 页面里发起的写操作:统一走变更集。可撤销的操作留一条说明，直到下一次操作或用户关掉；不能撤销的提示走系统 Toast。 */
class Actions(
    val app: GokeApp,
    val scope: CoroutineScope,
    val nav: Nav,
    private val viewProvider: () -> View? = { null },
) {
    private val mutationMutex = Mutex()

    /** 当前可撤销的一步；非空即显示底部说明条。 */
    var undo by mutableStateOf<UndoPrompt?>(null)
        private set

    fun commit(
        cs: ChangeSet,
        message: String? = null,
        undoable: Boolean = true,
        onCommitted: (() -> Unit)? = null,
    ) {
        scope.launch {
            var committed = false
            mutationMutex.withLock {
                try {
                    val hadPendingUndo = undo != null || app.repo.lastUndoable != null
                    app.repo.commit(cs)
                    // 说明条 = 4.5s 撤销入口：调用方显式给了 message 就出现（完成、改期、拖拽、批量新增都给退路）。
                    // 单条新增 / 编辑保存不适合一键撤销，调用方传 undoable=false，退化为 Toast——反馈不再被吞掉。
                    if (message != null && !cs.isEmpty) {
                        if (undoable) {
                            undo = UndoPrompt(cs.id, System.currentTimeMillis(), message)
                        } else {
                            undo = null
                            app.repo.clearUndoable(cs.id)
                            toast(message)
                        }
                    }
                    if ((hadPendingUndo || !undoable) && !cs.isEmpty) {
                        pruneOrphanAttachments()
                    }
                    committed = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Telemetry.captureException("ActionCommit", e)
                }
            }
            if (committed) {
                onCommitted?.invoke()
            }
        }
    }

    /** 在 IO 线程清理本机孤儿附件，保留当前快照（含回收站）与待撤销步骤引用的文件。 */
    fun pruneOrphanAttachments(extraKeep: Set<String> = emptySet()) {
        scope.launch(Dispatchers.IO) {
            try {
                Attachments.pruneOrphansRetainingUndo(
                    ctx = app,
                    snapshot = app.repo.snapshot.value,
                    lastUndoable = app.repo.lastUndoable,
                    extraKeep = extraKeep,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Telemetry.captureException("ActionPruneOrphans", e)
            }
        }
    }

    /** 触发统一触觉与音效反馈。 */
    fun feedback(event: FeedbackEvent) {
        app.feedback.play(event, viewProvider())
    }

    /** 撤销当前提示对应的操作。 */
    fun undoNow() {
        val p = undo ?: return
        undo = null
        scope.launch {
            mutationMutex.withLock {
                try {
                    val ok = app.repo.undo(p.csId)
                    if (ok) {
                        app.feedback.play(FeedbackEvent.UNDO, viewProvider())
                        pruneOrphanAttachments()
                    }
                    toast(app.getString(if (ok) R.string.undone_toast else R.string.history_blocked_toast))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Telemetry.captureException("ActionUndo", e)
                }
            }
        }
    }

    /** 用户关掉说明条，不撤销。 */
    fun dismissUndo() {
        val dismissed = undo
        undo = null
        if (dismissed != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    app.repo.clearUndoable(dismissed.csId)
                    Attachments.pruneOrphansRetainingUndo(
                        ctx = app,
                        snapshot = app.repo.snapshot.value,
                        lastUndoable = app.repo.lastUndoable,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Telemetry.captureException("ActionDismissUndoPrune", e)
                }
            }
        }
    }

    fun toast(message: String) {
        postToast(app, message)
    }

    /** 统一剪贴板复制：写入主剪贴板、触发轻触觉确认并在主线程弹出短提示。 */
    fun copyToClipboard(
        label: String,
        text: String,
        toastMessage: String,
    ) {
        app.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
        feedback(FeedbackEvent.SOFT_TICK)
        toast(toastMessage)
    }
}

/** 在主线程 Looper 上安全展示短 Toast（供组合协程及非 Composable 工具函数复用）。 */
fun postToast(
    context: Context,
    message: String,
) {
    val appCtx = context.applicationContext ?: context
    Handler(Looper.getMainLooper()).post {
        Toast.makeText(appCtx, message, Toast.LENGTH_SHORT).show()
    }
}

/** 在主线程 Looper 上安全展示短 Toast（字符串资源重载）。 */
fun postToast(
    context: Context,
    @StringRes messageRes: Int,
) {
    val appCtx = context.applicationContext ?: context
    postToast(appCtx, appCtx.getString(messageRes))
}

val LocalActions = compositionLocalOf<Actions> { error("no actions") }
val LocalNav = compositionLocalOf<Nav> { error("no nav") }
val LocalApp = compositionLocalOf<GokeApp> { error("no app") }
val LocalRouteIsTop = compositionLocalOf { true }

/** 监听教务仅登录模式成功返回当前页，在页面重新获得焦点时触发一次性刷新。 */
@Composable
internal fun OnJxfwAuthReturn(
    nav: Nav = LocalNav.current,
    onReturn: () -> Unit,
) {
    val currentOnReturn by rememberUpdatedState(onReturn)
    val isTop = LocalRouteIsTop.current
    var lastSeenTick by remember { mutableIntStateOf(nav.jxfwAuthTick) }
    val currentTick = nav.jxfwAuthTick
    LaunchedEffect(currentTick, isTop) {
        if (isTop && currentTick != lastSeenTick) {
            lastSeenTick = currentTick
            currentOnReturn()
        }
    }
}
