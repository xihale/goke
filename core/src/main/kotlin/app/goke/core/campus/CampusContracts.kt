package app.goke.core.campus

import app.goke.core.change.ChangeSet
import app.goke.core.erke.ErkeActivityDetail
import app.goke.core.erke.ErkeActivityPage
import app.goke.core.erke.ErkeState
import app.goke.core.jxfw.ClassroomBuilding
import app.goke.core.jxfw.ClassroomOccupancy
import app.goke.core.jxfw.ClassroomRoom
import app.goke.core.jxfw.EvalBatchResult
import app.goke.core.jxfw.EvalForm
import app.goke.core.jxfw.EvalItem
import app.goke.core.jxfw.EvalPreset
import app.goke.core.jxfw.EvalSubmission
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwNotice
import app.goke.core.jxfw.JxfwParse
import app.goke.core.jxfw.JxfwPlan
import app.goke.core.jxfw.JxfwSliderChallenge
import app.goke.core.jxfw.JxfwSliderTrack
import app.goke.core.jxfw.TzcsYearReport
import app.goke.core.jxfw.XkActionResult
import app.goke.core.jxfw.XkCourseDetail
import app.goke.core.jxfw.XkCourseItem
import app.goke.core.model.Snapshot
import app.goke.core.repair.RepairBuilding
import app.goke.core.repair.RepairCategoryGroup
import app.goke.core.repair.RepairOrder
import app.goke.core.repair.RepairOrderDetail
import app.goke.core.repair.RepairRating
import app.goke.core.repair.RepairSchool
import app.goke.core.repair.RepairState
import app.goke.core.repair.RepairSubmitRequest
import app.goke.core.workstudy.PlannedTimesheetEntry
import app.goke.hotwater.HotWaterApiResult
import app.goke.hotwater.HotWaterOpResult
import app.goke.hotwater.HotWaterOrderPage
import app.goke.hotwater.HotWaterShowerRecord
import app.goke.hotwater.HotWaterState
import app.goke.hotwater.HotWaterTaskCopy
import app.goke.hotwater.HotWaterVault
import app.goke.jxfw.JxfwCourseSelectionState
import app.goke.jxfw.JxfwEvaluationState
import app.goke.jxfw.JxfwGradesState
import app.goke.jxfw.JxfwNoticesState
import app.goke.jxfw.JxfwState
import app.goke.jxfw.TzcsState
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate

/** 校园适配器凭据存储契约（真机由 SecretStore 实现）。 */
interface CampusVault : HotWaterVault {
    fun jxfwPassword(): String?

    fun setJxfwPassword(plain: String)

    fun tzcsPassword(): String?

    fun setTzcsPassword(plain: String)

    fun tzcsCookies(): String?

    fun setTzcsCookies(plain: String)

    fun erkeToken(): String? = null

    fun setErkeToken(plain: String) = Unit

    fun repairPhone(): String? = null

    fun setRepairPhone(plain: String) = Unit
}

/** 仓库访问契约，避免适配器模块直接依赖 app 模块实现类。 */
interface CampusRepoPort {
    val snapshot: StateFlow<Snapshot>

    suspend fun awaitReady()

    suspend fun loadIfEmpty()

    suspend fun ensureDefaultSemester()

    suspend fun commit(changeSet: ChangeSet)
}

/** 教务同步文案回调（由宿主从 strings.xml 注入）。 */
interface JxfwStrings {
    val progressLogin: String
    val progressExams: String
    val progressSaving: String
    val resultSemesterOver: String
    val resultManualSemester: String
    val resultNoSemester: String
    val notifyTitle: String
    val errNoCredentials: String
    val errNetwork: String
    val errUnsupported: String

    fun progressCourses(
        done: Int,
        total: Int,
    ): String

    fun progressRefineWeeks(
        done: Int,
        total: Int,
    ): String

    fun progressWeek(week: Int): String

    fun resultFull(
        courses: Int,
        exams: Int,
    ): String

    fun resultExams(exams: Int): String

    fun resultNoChange(week: Int): String

    fun resultChanged(
        week: Int,
        changes: Int,
    ): String

    fun termName(term: String): String = JxfwParse.termLabel(term)
}

/** 体测同步文案回调（由宿主从 strings.xml 注入）。 */
interface TzcsStrings {
    val errUnknown: String
    val errNetwork: String
    val sessionExpired: String
    val errUnsupported: String
}

/** 宿主向校园/热水适配器提供的运行时端口。 */
interface CampusHost {
    val vault: CampusVault
    val repo: CampusRepoPort
    val jxfwStrings: JxfwStrings
    val tzcsStrings: TzcsStrings

    fun recordError(
        tag: String,
        throwable: Throwable,
    )

    fun recordBreadcrumb(
        tag: String,
        message: String,
    ) {}

    fun postWeeklyJxfwNotification(
        title: String,
        body: String,
    )

    fun postJxfwNoticeNotification(newNotices: List<JxfwNotice>)

    fun updateWeeklyJxfwAlarm(enabled: Boolean)

    fun followJxfwGradeCheckWorker(enabled: Boolean) = Unit

    fun followHotWaterArrearsWorker(enabled: Boolean)

    fun hotWaterTaskCopy(arrearsYuan: Double): HotWaterTaskCopy

    fun onHotWaterWidgetRefresh()

    fun onHotWaterShowerCompleted(record: HotWaterShowerRecord)
}

/** 教务 / 空教室 / 选课 UI 门面接口：开源构建回退为桩实现，完整协议实现位于私有模块。 */
interface JxfwAdapter {
    val isSupported: Boolean
    val portalHost: String
    val state: StateFlow<JxfwState>
    val gradesState: StateFlow<JxfwGradesState>
    val noticesState: StateFlow<JxfwNoticesState>
    val xkState: StateFlow<JxfwCourseSelectionState>
    val evalState: StateFlow<JxfwEvaluationState>

    fun hydrate()

    fun hydrateGrades()

    fun hydrateNotices()

    fun ensureAlarm()

    suspend fun catchUp()

    fun currentTerm(): String

    fun availableTerms(syncedTerm: String? = state.value.term): List<String>

    suspend fun login(
        username: String,
        password: String,
        termCode: String? = null,
    ): JxfwPlan

    /** 仅验证教务身份并保存凭据/会话，不触发课表或考试同步。 */
    suspend fun loginOnly(
        username: String,
        password: String,
    ) {
        login(username, password)
    }

    suspend fun logout()

    fun setAutoSync(on: Boolean)

    fun setAutoGradeCheck(on: Boolean)

    fun setNoticeEnabled(on: Boolean)

    fun setNoticePublicEnabled(on: Boolean)

    fun setNoticeInternalEnabled(on: Boolean)

    suspend fun fullSync(
        termCode: String? = null,
        forceReset: Boolean = false,
        promoteToCurrent: Boolean? = null,
    ): JxfwPlan

    suspend fun weeklySync(auto: Boolean = false): JxfwPlan?

    suspend fun syncExams(termCode: String? = null): JxfwPlan

    suspend fun refreshGrades(
        termCode: String = "",
        includeBreakdowns: Boolean = true,
        includePlan: Boolean = true,
    ): Result<List<JxfwGrade>>

    /**
     * 走门户「成绩单申请」补齐被未评教隐藏的成绩。
     *
     * 每次调用都会在教务生成一条申请实例（只发起、不提交），因此只能在用户明确点击时调用。
     */
    suspend fun refreshGradesViaTranscript(): Result<List<JxfwGrade>>

    suspend fun refreshNotices(notify: Boolean = false): Result<List<JxfwNotice>>

    fun markNoticeRead(id: String)

    fun markAllNoticesRead()

    suspend fun loadCourseSelection(
        searchKey: String = "",
        searchValue: String = "",
        page: Int = 1,
        refresh: Boolean = true,
    ): Result<Unit>

    suspend fun loadCourseDetail(item: XkCourseItem): Result<XkCourseDetail>

    suspend fun enrollCourse(item: XkCourseItem): Result<XkActionResult>

    suspend fun dropCourse(item: XkCourseItem): Result<XkActionResult>

    fun addToXkWishlist(
        item: XkCourseItem,
        priority: Int = 1,
    )

    fun removeFromXkWishlist(kcrwdm: String)

    fun setXkWishlistPriority(
        kcrwdm: String,
        priority: Int,
    )

    fun moveXkWishlistItem(
        kcrwdm: String,
        delta: Int,
    )

    fun clearXkWishlist()

    /** 是否支持独立的浏览器 Cookie 会话导入与导出。 */
    val supportsCookieSession: Boolean get() = false

    /**
     * 使用用户从浏览器复制的 `Cookie` 请求头直接接管教务选课会话（不顶掉浏览器会话）。
     * 成功返回注入的 Cookie 名称列表（绝不包含 Cookie 值）。
     */
    suspend fun loginWithCookieHeader(rawCookieHeader: String): Result<List<String>> = Result.failure(UnsupportedOperationException("Cookie session is not supported"))

    /**
     * 导出当前内存教务会话的 `Cookie` 请求头（格式 `k1=v1; k2=v2`），用于引导用户在浏览器复刻会话。
     * 无活跃会话或不支持时返回 `null`。
     */
    fun exportSessionCookieHeader(): String? = null

    /**
     * 准备登录会话并按需返回滑块拼图验证码挑战。
     *
     * 服务端判定当前账号无需验证码时返回 `null`，调用方可直接 [login]；
     * 返回挑战时须先 [verifyLoginCaptcha] 通过，再调用 [login]（会复用这里准备好的会话）。
     */
    suspend fun prepareLoginCaptcha(username: String): Result<JxfwSliderChallenge?>

    /** 提交滑块拖动轨迹完成校验；[canvasLength] / [moveLength] / [tracks] 口径同官方脚本。 */
    suspend fun verifyLoginCaptcha(
        canvasLength: Int,
        moveLength: Int,
        tracks: List<JxfwSliderTrack>,
    ): Result<Boolean>

    suspend fun loadEvaluations(): Result<List<EvalItem>>

    suspend fun loadEvaluationForm(item: EvalItem): Result<EvalForm>

    suspend fun submitEvaluation(
        form: EvalForm,
        submission: EvalSubmission,
    ): Result<Unit>

    suspend fun submitAllEvaluations(
        preset: EvalPreset,
        comment: String = "",
    ): Result<EvalBatchResult>

    fun clearEvalBatchFailures() {}

    suspend fun fetchClassroomBuildings(forceRefresh: Boolean = false): List<ClassroomBuilding>

    suspend fun fetchClassroomRooms(
        buildingCode: String,
        forceRefresh: Boolean = false,
    ): List<ClassroomRoom>

    suspend fun fetchClassroomWeekOccupancy(
        buildingCode: String,
        weekStart: LocalDate,
        forceRefresh: Boolean = false,
    ): Map<LocalDate, List<ClassroomOccupancy>>

    fun seedStateForTest(
        state: JxfwState,
        buildings: List<ClassroomBuilding> = emptyList(),
        roomsByBuilding: Map<String, List<ClassroomRoom>> = emptyMap(),
        weekOccupancy: Map<Pair<String, LocalDate>, Map<LocalDate, List<ClassroomOccupancy>>> = emptyMap(),
        gradesState: JxfwGradesState? = null,
        noticesState: JxfwNoticesState? = null,
        evalState: JxfwEvaluationState? = null,
    )
}

/** 体测查询 UI 门面接口：开源构建回退为桩实现，完整协议实现位于私有模块。 */
interface TzcsAdapter {
    val isSupported: Boolean
    val requiresCleartextLogin: Boolean get() = false
    val state: StateFlow<TzcsState>

    fun hydrate()

    fun savedPassword(): String?

    suspend fun loadCaptcha(): Result<ByteArray>

    suspend fun loginAndFetch(
        username: String,
        password: String,
        vercode: String,
        allowCleartextLogin: Boolean = false,
    ): Result<List<TzcsYearReport>>

    suspend fun refreshIfSessionActive(): Result<List<TzcsYearReport>>

    suspend fun logout()

    fun seedStateForTest(state: TzcsState)
}

/** 智慧热水 UI 与小组件门面接口：开源构建回退为桩实现，完整协议实现位于私有模块。 */
interface HotWaterAdapter {
    val isSupported: Boolean
    val state: StateFlow<HotWaterState>

    fun hydrate()

    suspend fun ensureHydrated()

    suspend fun sendSmsCode(phone: String): HotWaterOpResult

    suspend fun loginWithPassword(
        phone: String,
        password: String,
    ): HotWaterOpResult

    suspend fun loginWithSms(
        phone: String,
        code: String,
    ): HotWaterOpResult

    suspend fun bindWithUserId(
        userId: String,
        uuid: String = "",
    ): HotWaterOpResult

    fun unbind()

    fun updateArrearsConfig(
        enabled: Boolean,
        thresholdYuan: Int,
    )

    fun updateShowerNotifyEnabled(enabled: Boolean)

    fun cachedShowerRecords(): List<HotWaterShowerRecord>

    suspend fun refreshStatusAndCheckArrears(probeBle: Boolean = false): HotWaterOpResult

    suspend fun refreshBalanceAndCheckArrears(): HotWaterOpResult = refreshStatusAndCheckArrears(probeBle = false)

    suspend fun fetchOrders(
        all: Boolean,
        pageIndex: Int = 1,
    ): HotWaterApiResult<HotWaterOrderPage>

    suspend fun toggleValve(): HotWaterOpResult

    /** 仅重置本地残留的“出水中”状态为待机（不发起蓝牙开关指令，用于已在别处关水后的兜底同步）。 */
    fun resetValveState() = Unit
}

/** 勤工俭学同步/提交阶段状态。 */
enum class WorkStudyPhase {
    IDLE,
    LOADING,
    SUBMITTING,
    ERROR,
}

/** 勤工俭学单条已报送工时记录。 */
data class WorkStudyTimesheetItem(
    val id: String,
    val jobApplicationId: String,
    val workDate: String,
    val timeSequence: List<String>,
    val evaluation: String,
    val workingHours: Double,
)

/** 勤工俭学月度工时与薪酬摘要。 */
data class WorkStudyBrief(
    val workDays: Int,
    val hourlyWage: Double,
    val workingHours: Double,
    val wage: Double,
)

/** 单月云端勤工俭学工时缓存快照。 */
data class WorkStudyMonthCache(
    val month: String,
    val items: List<WorkStudyTimesheetItem> = emptyList(),
    val brief: WorkStudyBrief? = null,
    val lastSyncAt: Long,
)

/** 勤工俭学页面订阅的不可变状态快照。 */
data class WorkStudyState(
    val month: String = "",
    val jobApplicationId: String = "",
    val jobName: String = "",
    val studentName: String = "",
    val studentNumber: String = "",
    val items: List<WorkStudyTimesheetItem> = emptyList(),
    val brief: WorkStudyBrief? = null,
    val phase: WorkStudyPhase = WorkStudyPhase.IDLE,
    val message: String? = null,
    val lastSyncAt: Long? = null,
    val cachedMonths: Map<String, WorkStudyMonthCache> = emptyMap(),
) {
    /** 读取指定月份的云端缓存（兼容仅含顶层月份字段的旧快照）。 */
    fun monthCache(targetMonth: String): WorkStudyMonthCache? =
        cachedMonths[targetMonth]
            ?: if (month == targetMonth && lastSyncAt != null) {
                WorkStudyMonthCache(
                    month = month,
                    items = items,
                    brief = brief,
                    lastSyncAt = lastSyncAt,
                )
            } else {
                null
            }
}

/** 勤工俭学工时报送 UI 门面接口：开源构建回退为桩实现，完整协议实现位于私有模块。 */
interface WorkStudyAdapter {
    val isSupported: Boolean
    val state: StateFlow<WorkStudyState>

    fun hydrate()

    fun refresh(
        month: String,
        jobApplicationId: String = "",
    )

    /** 挂起拉取指定月份远端工时（可选是否覆写当前界面展示月份），供本地 → 云端增量同步与工时核对使用。 */
    suspend fun fetchMonth(
        month: String,
        jobApplicationId: String = "",
        updateActiveState: Boolean = true,
    ): Result<List<WorkStudyTimesheetItem>>

    fun submitEntries(
        month: String,
        jobApplicationId: String,
        entries: List<PlannedTimesheetEntry>,
        localTotalHours: Double,
        onDone: (Result<Int>) -> Unit = {},
    )

    fun submitEntries(
        month: String,
        jobApplicationId: String,
        entries: List<PlannedTimesheetEntry>,
        localTotalHours: Double,
        prefetchedTimesheet: WorkStudyMonthCache? = null,
        onDone: (Result<Int>) -> Unit = {},
    ) = submitEntries(
        month = month,
        jobApplicationId = jobApplicationId,
        entries = entries,
        localTotalHours = localTotalHours,
        onDone = onDone,
    )

    fun deleteEntry(
        month: String,
        jobApplicationId: String,
        id: String,
        onDone: (Result<Unit>) -> Unit = {},
    )

    fun clearError()
}

/** 第二课堂（`erke.gdut.edu.cn`）只读 UI 门面接口：开源构建回退为桩实现，完整协议实现位于私有模块。 */
interface ErkeAdapter {
    val isSupported: Boolean
    val state: StateFlow<ErkeState>

    fun hydrate()

    /** 刷新个人总览、五大模块学时进度、学时明细与首页我的活动（自动复用缓存 Token，401 自动重登 CAS 并持久化新 Token）。 */
    suspend fun refreshOverview(force: Boolean = false): Result<ErkeState>

    /** 分页加载「我的活动」列表。 */
    suspend fun loadMyActivities(
        page: Int = 1,
        query: String = "",
    ): Result<ErkeActivityPage>

    /** 分页浏览/搜索全校活动广场（只读）。 */
    suspend fun loadSquareActivities(
        page: Int = 1,
        query: String = "",
        status: String = "",
        sortType: Int? = null,
        pageSize: Int? = null,
    ): Result<ErkeActivityPage>

    /** 加载单场活动详情及其签到/参与记录。 */
    suspend fun loadActivityDetail(activityId: Long): Result<ErkeActivityDetail>

    /** 报名参加指定第二课堂活动（`POST /api/student/activity/apply`）。 */
    suspend fun applyActivity(activityId: Long): Result<String>

    fun clearError()
}

/** 总务报修（`hqgl.gdut.edu.cn/wechat/`）UI 门面接口：前台按需登录（严禁后台静默走明文 HTTP），开源构建回退为桩实现。 */
interface RepairAdapter {
    val isSupported: Boolean
    val state: StateFlow<RepairState>

    /** 当前内存会话是否已认证（无需重新明文登录即可拉取数据）。 */
    val isSessionAuthenticated: Boolean get() = false

    fun hydrate()

    /**
     * 显式确认后授权本次登录使用明文 HTTP 连接总务报修系统。
     * 未授权前，实现类应默认拒绝发送明文凭据；单次登录后应自动回收该授权。
     */
    fun grantCleartextLoginConsent() = Unit

    /** 拉取我的报修单列表并更新状态快照。 */
    suspend fun refreshOrders(): Result<List<RepairOrder>>

    /** 拉取校区/区域字典。 */
    suspend fun fetchSchools(forceRefresh: Boolean = false): Result<List<RepairSchool>>

    /** 按校区拉取楼宇字典。 */
    suspend fun fetchBuildings(
        schoolId: String,
        forceRefresh: Boolean = false,
    ): Result<List<RepairBuilding>>

    /** 拉取两级故障类别字典（`lbs323` 标记 `requiresAcBrand = true`）。 */
    suspend fun fetchFaultTypes(forceRefresh: Boolean = false): Result<List<RepairCategoryGroup>>

    /** 拉取报修单详情（含附图 URL 与受理时间线）。 */
    suspend fun fetchOrderDetail(orderId: Int): Result<RepairOrderDetail>

    /** 上传故障附图（JPEG 字节，返回当前会话 0-based 暂存索引）。 */
    suspend fun uploadPhoto(
        jpegBytes: ByteArray,
        fileName: String = "photo.jpg",
    ): Result<Int>

    /** 删除当前会话中已上传的暂存附图。 */
    suspend fun deletePhoto(index: Int): Result<Unit>

    /** 重置当前未提交表单的暂存照片索引（例如取消新建报修时）。 */
    fun resetPendingPhotos()

    /** 提交报修单（成功后自动刷新订单列表并重置会话图片标记）。 */
    suspend fun submitRepair(request: RepairSubmitRequest): Result<String>

    /** 取消报修单（仅 `canCancel == true` 时可用，成功后自动刷新订单列表）。 */
    suspend fun cancelOrder(orderId: Int): Result<Unit>

    /** 查询订单已有服务评价记录（空列表表示尚未评价）。 */
    suspend fun fetchRatings(orderId: Int): Result<List<RepairRating>>

    /** 提交完工服务评价。 */
    suspend fun submitRating(
        orderId: Int,
        num: Int,
        stars: Int,
        memo: String,
    ): Result<String>

    fun clearError()
}

/** 私有适配器工厂契约（由私有模块通过固定类名实现，开源构建缺失时自动回退至桩实现）。 */
interface CampusAdapterFactory {
    fun createJxfw(
        context: Any,
        host: CampusHost,
    ): JxfwAdapter

    fun createTzcs(
        context: Any,
        host: CampusHost,
    ): TzcsAdapter

    fun createHotWater(
        context: Any,
        host: CampusHost,
    ): HotWaterAdapter

    fun createWorkStudy(
        context: Any,
        host: CampusHost,
    ): WorkStudyAdapter = UnavailableCampusAdapterFactory.createWorkStudy(context, host)

    fun createErke(
        context: Any,
        host: CampusHost,
    ): ErkeAdapter = UnavailableCampusAdapterFactory.createErke(context, host)

    fun createRepair(
        context: Any,
        host: CampusHost,
    ): RepairAdapter = UnavailableCampusAdapterFactory.createRepair(context, host)
}
