package app.goke.core.campus

import app.goke.core.erke.ErkeActivityDetail
import app.goke.core.erke.ErkeActivityPage
import app.goke.core.erke.ErkePhase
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
import app.goke.core.jxfw.JxfwNoticeSource
import app.goke.core.jxfw.JxfwParse
import app.goke.core.jxfw.JxfwPlan
import app.goke.core.jxfw.JxfwSliderChallenge
import app.goke.core.jxfw.JxfwSliderTrack
import app.goke.core.jxfw.TzcsYearReport
import app.goke.core.jxfw.XkActionResult
import app.goke.core.jxfw.XkCourseDetail
import app.goke.core.jxfw.XkCourseItem
import app.goke.core.jxfw.XkFailureKind
import app.goke.core.jxfw.XkGrabConfig
import app.goke.core.jxfw.XkGrabStatus
import app.goke.core.repair.RepairBuilding
import app.goke.core.repair.RepairCategoryGroup
import app.goke.core.repair.RepairOrder
import app.goke.core.repair.RepairOrderDetail
import app.goke.core.repair.RepairPhase
import app.goke.core.repair.RepairRating
import app.goke.core.repair.RepairSchool
import app.goke.core.repair.RepairState
import app.goke.core.repair.RepairSubmitRequest
import app.goke.core.workstudy.PlannedTimesheetEntry
import app.goke.hotwater.HotWaterApiResult
import app.goke.hotwater.HotWaterErrorCode
import app.goke.hotwater.HotWaterOpResult
import app.goke.hotwater.HotWaterOrderPage
import app.goke.hotwater.HotWaterPhase
import app.goke.hotwater.HotWaterShowerRecord
import app.goke.hotwater.HotWaterState
import app.goke.jxfw.JxfwCourseSelectionState
import app.goke.jxfw.JxfwEvaluationState
import app.goke.jxfw.JxfwException
import app.goke.jxfw.JxfwGradesState
import app.goke.jxfw.JxfwNoticesState
import app.goke.jxfw.JxfwState
import app.goke.jxfw.TzcsException
import app.goke.jxfw.TzcsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDate

/** 开源构建回退工厂：不包含私有协议实现，仅保留 UI 预览与测试注入能力。 */
object UnavailableCampusAdapterFactory : CampusAdapterFactory {
    override fun createJxfw(
        context: Any,
        host: CampusHost,
    ): JxfwAdapter = UnavailableJxfwAdapter(host)

    override fun createTzcs(
        context: Any,
        host: CampusHost,
    ): TzcsAdapter = UnavailableTzcsAdapter(host)

    override fun createHotWater(
        context: Any,
        host: CampusHost,
    ): HotWaterAdapter = UnavailableHotWaterAdapter()

    override fun createWorkStudy(
        context: Any,
        host: CampusHost,
    ): WorkStudyAdapter = UnavailableWorkStudyAdapter()

    override fun createErke(
        context: Any,
        host: CampusHost,
    ): ErkeAdapter = UnavailableErkeAdapter()

    override fun createRepair(
        context: Any,
        host: CampusHost,
    ): RepairAdapter = UnavailableRepairAdapter()
}

private class UnavailableJxfwAdapter(
    private val host: CampusHost,
) : JxfwAdapter {
    override val isSupported: Boolean = false
    override val portalHost: String = ""

    private val _state = MutableStateFlow(JxfwState())
    private val _gradesState = MutableStateFlow(JxfwGradesState())
    private val _noticesState = MutableStateFlow(JxfwNoticesState())
    private val _xkState = MutableStateFlow(JxfwCourseSelectionState())
    private val _evalState = MutableStateFlow(JxfwEvaluationState())

    private var cachedBuildings: List<ClassroomBuilding> = emptyList()
    private val cachedRooms = mutableMapOf<String, List<ClassroomRoom>>()
    private val cachedWeekOccupancy = mutableMapOf<Pair<String, LocalDate>, Map<LocalDate, List<ClassroomOccupancy>>>()

    override val state: StateFlow<JxfwState> = _state.asStateFlow()
    override val gradesState: StateFlow<JxfwGradesState> = _gradesState.asStateFlow()
    override val noticesState: StateFlow<JxfwNoticesState> = _noticesState.asStateFlow()
    override val xkState: StateFlow<JxfwCourseSelectionState> = _xkState.asStateFlow()
    override val evalState: StateFlow<JxfwEvaluationState> = _evalState.asStateFlow()

    override fun hydrate() = Unit

    override fun hydrateGrades() = Unit

    override fun hydrateNotices() = Unit

    override fun ensureAlarm() = Unit

    override suspend fun catchUp() = Unit

    override fun currentTerm(): String = JxfwParse.currentTerm(LocalDate.now())

    override fun availableTerms(syncedTerm: String?): List<String> {
        val cur = currentTerm()
        val year = cur.take(4).toIntOrNull()
        val sem = cur.drop(4).toIntOrNull()
        val neighbors =
            if (year != null && (sem == 1 || sem == 2)) {
                val prev = if (sem == 2) "${year}01" else "${year - 1}02"
                val next = if (sem == 1) "${year}02" else "${year + 1}01"
                listOf(prev, cur, next)
            } else {
                listOf(cur)
            }
        return (listOfNotNull(syncedTerm?.takeIf { it.isNotBlank() }) + neighbors).distinct().sorted()
    }

    private fun unsupported(): JxfwException = JxfwException(host.jxfwStrings.errUnsupported, JxfwException.Kind.UNSUPPORTED)

    override suspend fun login(
        username: String,
        password: String,
        termCode: String?,
    ): JxfwPlan {
        val err = unsupported()
        _state.update { it.copy(busy = false, progress = null, lastError = err.message, lastErrorKind = err.kind) }
        throw err
    }

    override suspend fun logout() {
        _state.value = JxfwState()
        _gradesState.value = JxfwGradesState()
        _noticesState.value = JxfwNoticesState()
        _xkState.value = JxfwCourseSelectionState()
        cachedBuildings = emptyList()
        cachedRooms.clear()
        cachedWeekOccupancy.clear()
    }

    override fun setAutoSync(on: Boolean) {
        _state.update { it.copy(autoSync = on) }
    }

    override fun setAutoGradeCheck(on: Boolean) {
        _state.update { it.copy(autoGradeCheck = on) }
    }

    override fun setNoticeEnabled(on: Boolean) {
        _noticesState.update { it.copy(enabled = on) }
    }

    override fun setNoticePublicEnabled(on: Boolean) {
        _noticesState.update { cur ->
            val nextUnread =
                if (on) {
                    cur.unreadIds
                } else {
                    val publicIds = cur.notices.filter { it.source == JxfwNoticeSource.PUBLIC }.mapTo(HashSet()) { it.id }
                    cur.unreadIds - publicIds
                }
            cur.copy(publicEnabled = on, unreadIds = nextUnread)
        }
    }

    override fun setNoticeInternalEnabled(on: Boolean) {
        _noticesState.update { cur ->
            val nextUnread =
                if (on) {
                    cur.unreadIds
                } else {
                    val internalIds = cur.notices.filter { it.source == JxfwNoticeSource.INTERNAL }.mapTo(HashSet()) { it.id }
                    cur.unreadIds - internalIds
                }
            cur.copy(internalEnabled = on, unreadIds = nextUnread)
        }
    }

    override suspend fun fullSync(
        termCode: String?,
        forceReset: Boolean,
        promoteToCurrent: Boolean?,
    ): JxfwPlan = throw unsupported()

    override suspend fun weeklySync(auto: Boolean): JxfwPlan? = null

    override suspend fun refreshGrades(
        termCode: String,
        includeBreakdowns: Boolean,
        includePlan: Boolean,
    ): Result<List<JxfwGrade>> {
        val err = unsupported()
        _gradesState.update { it.copy(busy = false, lastError = err.message, lastErrorKind = err.kind) }
        return Result.failure(err)
    }

    override suspend fun refreshGradesViaTranscript(): Result<List<JxfwGrade>> {
        val err = unsupported()
        _gradesState.update { it.copy(busy = false, lastError = err.message, lastErrorKind = err.kind) }
        return Result.failure(err)
    }

    override suspend fun refreshNotices(notify: Boolean): Result<List<JxfwNotice>> {
        val err = unsupported()
        _noticesState.update { it.copy(busy = false, lastError = err.message, lastErrorKind = err.kind) }
        return Result.failure(err)
    }

    override fun markNoticeRead(id: String) {
        _noticesState.update { it.copy(unreadIds = it.unreadIds - id) }
    }

    override fun markAllNoticesRead() {
        _noticesState.update { it.copy(unreadIds = emptySet()) }
    }

    override suspend fun loadCourseSelection(
        searchKey: String,
        searchValue: String,
        page: Int,
    ): Result<Unit> {
        val err = unsupported()
        _xkState.update { it.copy(loading = false, loadingMore = false, lastError = err.message, lastErrorKind = err.kind) }
        return Result.failure(err)
    }

    override suspend fun loadCourseDetail(item: XkCourseItem): Result<XkCourseDetail> = Result.failure(unsupported())

    override suspend fun enrollCourse(item: XkCourseItem): Result<XkActionResult> = Result.success(XkActionResult.Failure(reason = host.jxfwStrings.errUnsupported, kind = XkFailureKind.OTHER))

    override suspend fun dropCourse(item: XkCourseItem): Result<XkActionResult> = Result.success(XkActionResult.Failure(reason = host.jxfwStrings.errUnsupported, kind = XkFailureKind.OTHER))

    override fun addToXkWishlist(
        item: XkCourseItem,
        priority: Int,
    ) {}

    override fun removeFromXkWishlist(kcrwdm: String) {}

    override fun setXkWishlistPriority(
        kcrwdm: String,
        priority: Int,
    ) {}

    override fun moveXkWishlistItem(
        kcrwdm: String,
        delta: Int,
    ) {}

    override fun clearXkWishlist() {}

    override fun updateXkGrabConfig(config: XkGrabConfig) {}

    override suspend fun startXkGrab(): Result<XkGrabStatus> = Result.failure(unsupported())

    override fun stopXkGrab() {}

    override suspend fun prepareLoginCaptcha(username: String): Result<JxfwSliderChallenge?> = Result.failure(unsupported())

    override suspend fun verifyLoginCaptcha(
        canvasLength: Int,
        moveLength: Int,
        tracks: List<JxfwSliderTrack>,
    ): Result<Boolean> = Result.failure(unsupported())

    override suspend fun loadEvaluations(): Result<List<EvalItem>> {
        val err = unsupported()
        _evalState.update { it.copy(loading = false, lastError = err.message, lastErrorKind = err.kind) }
        return Result.failure(err)
    }

    override suspend fun loadEvaluationForm(item: EvalItem): Result<EvalForm> = Result.failure(unsupported())

    override suspend fun submitEvaluation(
        form: EvalForm,
        submission: EvalSubmission,
    ): Result<Unit> = Result.failure(unsupported())

    override suspend fun submitAllEvaluations(
        preset: EvalPreset,
        comment: String,
    ): Result<EvalBatchResult> = Result.failure(unsupported())

    override fun clearEvalBatchFailures() {
        _evalState.update { if (it.batchFailures.isEmpty()) it else it.copy(batchFailures = emptyList()) }
    }

    override suspend fun fetchClassroomBuildings(forceRefresh: Boolean): List<ClassroomBuilding> {
        if (!forceRefresh && cachedBuildings.isNotEmpty()) return cachedBuildings
        throw unsupported()
    }

    override suspend fun fetchClassroomRooms(
        buildingCode: String,
        forceRefresh: Boolean,
    ): List<ClassroomRoom> {
        if (!forceRefresh) cachedRooms[buildingCode]?.let { return it }
        throw unsupported()
    }

    override suspend fun fetchClassroomWeekOccupancy(
        buildingCode: String,
        weekStart: LocalDate,
        forceRefresh: Boolean,
    ): Map<LocalDate, List<ClassroomOccupancy>> {
        if (!forceRefresh) cachedWeekOccupancy[buildingCode to weekStart]?.let { return it }
        throw unsupported()
    }

    override fun seedStateForTest(
        state: JxfwState,
        buildings: List<ClassroomBuilding>,
        roomsByBuilding: Map<String, List<ClassroomRoom>>,
        weekOccupancy: Map<Pair<String, LocalDate>, Map<LocalDate, List<ClassroomOccupancy>>>,
        gradesState: JxfwGradesState?,
        noticesState: JxfwNoticesState?,
        evalState: JxfwEvaluationState?,
    ) {
        _state.value = state
        cachedBuildings = buildings
        cachedRooms.clear()
        cachedRooms.putAll(roomsByBuilding)
        cachedWeekOccupancy.clear()
        cachedWeekOccupancy.putAll(weekOccupancy)
        if (gradesState != null) {
            _gradesState.value = gradesState
        }
        if (noticesState != null) {
            _noticesState.value = noticesState
        }
        if (evalState != null) {
            _evalState.value = evalState
        }
    }
}

private class UnavailableTzcsAdapter(
    private val host: CampusHost,
) : TzcsAdapter {
    override val isSupported: Boolean = false
    private val _state = MutableStateFlow(TzcsState())
    override val state: StateFlow<TzcsState> = _state.asStateFlow()

    override fun hydrate() = Unit

    override fun savedPassword(): String? = null

    private fun unsupported(): TzcsException = TzcsException(host.tzcsStrings.errUnsupported, TzcsException.Kind.UNSUPPORTED)

    override suspend fun loadCaptcha(): Result<ByteArray> = Result.failure(unsupported())

    override suspend fun loginAndFetch(
        username: String,
        password: String,
        vercode: String,
        allowCleartextLogin: Boolean,
    ): Result<List<TzcsYearReport>> {
        val err = unsupported()
        _state.update { it.copy(busy = false, lastError = err.message, lastErrorKind = err.kind) }
        return Result.failure(err)
    }

    override suspend fun refreshIfSessionActive(): Result<List<TzcsYearReport>> = Result.failure(unsupported())

    override suspend fun logout() {
        _state.value = TzcsState()
    }

    override fun seedStateForTest(state: TzcsState) {
        _state.value = state
    }
}

private class UnavailableHotWaterAdapter : HotWaterAdapter {
    override val isSupported: Boolean = false
    private val _state = MutableStateFlow(HotWaterState())
    override val state: StateFlow<HotWaterState> = _state.asStateFlow()

    override fun hydrate() = Unit

    override suspend fun ensureHydrated() = Unit

    private fun unsupportedOp(): HotWaterOpResult =
        HotWaterOpResult(
            ok = false,
            phase = _state.value.phase,
            errorCode = HotWaterErrorCode.UNSUPPORTED,
        )

    override suspend fun sendSmsCode(phone: String): HotWaterOpResult = unsupportedOp()

    override suspend fun loginWithPassword(
        phone: String,
        password: String,
    ): HotWaterOpResult = unsupportedOp()

    override suspend fun loginWithSms(
        phone: String,
        code: String,
    ): HotWaterOpResult = unsupportedOp()

    override suspend fun bindWithUserId(
        userId: String,
        uuid: String,
    ): HotWaterOpResult = unsupportedOp()

    override fun unbind() {
        _state.value = HotWaterState(phase = HotWaterPhase.UNBOUND)
    }

    override fun updateArrearsConfig(
        enabled: Boolean,
        thresholdYuan: Int,
    ) = Unit

    override fun updateShowerNotifyEnabled(enabled: Boolean) = Unit

    override fun cachedShowerRecords(): List<HotWaterShowerRecord> = emptyList()

    override suspend fun refreshStatusAndCheckArrears(probeBle: Boolean): HotWaterOpResult = unsupportedOp()

    override suspend fun refreshBalanceAndCheckArrears(): HotWaterOpResult = unsupportedOp()

    override suspend fun fetchOrders(
        all: Boolean,
        pageIndex: Int,
    ): HotWaterApiResult<HotWaterOrderPage> = HotWaterApiResult.Err(HotWaterErrorCode.UNSUPPORTED)

    override suspend fun toggleValve(): HotWaterOpResult = unsupportedOp()

    override fun resetValveState() = Unit
}

private class UnavailableWorkStudyAdapter : WorkStudyAdapter {
    override val isSupported: Boolean = false
    private val _state = MutableStateFlow(WorkStudyState())
    override val state: StateFlow<WorkStudyState> = _state.asStateFlow()

    override fun hydrate() = Unit

    override fun refresh(
        month: String,
        jobApplicationId: String,
    ) {
        _state.update {
            it.copy(
                month = month,
                jobApplicationId = jobApplicationId,
                phase = WorkStudyPhase.ERROR,
                message = UNSUPPORTED_MESSAGE,
            )
        }
    }

    override suspend fun fetchMonth(
        month: String,
        jobApplicationId: String,
        updateActiveState: Boolean,
    ): Result<List<WorkStudyTimesheetItem>> {
        if (updateActiveState) {
            refresh(month, jobApplicationId)
        }
        return Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))
    }

    override fun submitEntries(
        month: String,
        jobApplicationId: String,
        entries: List<PlannedTimesheetEntry>,
        localTotalHours: Double,
        onDone: (Result<Int>) -> Unit,
    ) {
        _state.update {
            it.copy(
                month = month,
                jobApplicationId = jobApplicationId,
                phase = WorkStudyPhase.ERROR,
                message = UNSUPPORTED_MESSAGE,
            )
        }
        onDone(Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE)))
    }

    override fun deleteEntry(
        month: String,
        jobApplicationId: String,
        id: String,
        onDone: (Result<Unit>) -> Unit,
    ) {
        _state.update {
            it.copy(
                month = month,
                jobApplicationId = jobApplicationId,
                phase = WorkStudyPhase.ERROR,
                message = UNSUPPORTED_MESSAGE,
            )
        }
        onDone(Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE)))
    }

    override fun clearError() {
        _state.update { cur ->
            if (cur.phase == WorkStudyPhase.ERROR) {
                cur.copy(phase = WorkStudyPhase.IDLE, message = null)
            } else {
                cur.copy(message = null)
            }
        }
    }

    companion object {
        private const val UNSUPPORTED_MESSAGE = "Work-study adapter is unavailable in open-source build"
    }
}

private class UnavailableErkeAdapter : ErkeAdapter {
    override val isSupported: Boolean = false

    private val _state = MutableStateFlow(ErkeState())
    override val state: StateFlow<ErkeState> = _state.asStateFlow()

    override fun hydrate() = Unit

    override suspend fun refreshOverview(force: Boolean): Result<ErkeState> {
        _state.update { it.copy(phase = ErkePhase.ERROR, message = UNSUPPORTED_MESSAGE) }
        return Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))
    }

    override suspend fun loadMyActivities(
        page: Int,
        query: String,
    ): Result<ErkeActivityPage> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override suspend fun loadSquareActivities(
        page: Int,
        query: String,
        status: String,
        sortType: Int?,
        pageSize: Int?,
    ): Result<ErkeActivityPage> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override suspend fun loadActivityDetail(activityId: Long): Result<ErkeActivityDetail> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override suspend fun applyActivity(activityId: Long): Result<String> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override fun clearError() {
        _state.update { cur ->
            if (cur.phase == ErkePhase.ERROR) {
                cur.copy(phase = ErkePhase.IDLE, message = null)
            } else {
                cur.copy(message = null)
            }
        }
    }

    companion object {
        private const val UNSUPPORTED_MESSAGE = "Erke adapter is unavailable in open-source build"
    }
}

private class UnavailableRepairAdapter : RepairAdapter {
    override val isSupported: Boolean = false

    private val _state = MutableStateFlow(RepairState())
    override val state: StateFlow<RepairState> = _state.asStateFlow()

    override fun hydrate() = Unit

    override suspend fun refreshOrders(): Result<List<RepairOrder>> {
        _state.update { it.copy(phase = RepairPhase.ERROR, message = UNSUPPORTED_MESSAGE) }
        return Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))
    }

    override suspend fun fetchSchools(forceRefresh: Boolean): Result<List<RepairSchool>> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override suspend fun fetchBuildings(
        schoolId: String,
        forceRefresh: Boolean,
    ): Result<List<RepairBuilding>> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override suspend fun fetchFaultTypes(forceRefresh: Boolean): Result<List<RepairCategoryGroup>> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override suspend fun fetchOrderDetail(orderId: Int): Result<RepairOrderDetail> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override suspend fun uploadPhoto(
        jpegBytes: ByteArray,
        fileName: String,
    ): Result<Int> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override suspend fun deletePhoto(index: Int): Result<Unit> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override fun resetPendingPhotos() = Unit

    override suspend fun submitRepair(request: RepairSubmitRequest): Result<String> {
        _state.update { it.copy(phase = RepairPhase.ERROR, message = UNSUPPORTED_MESSAGE) }
        return Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))
    }

    override suspend fun cancelOrder(orderId: Int): Result<Unit> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override suspend fun fetchRatings(orderId: Int): Result<List<RepairRating>> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override suspend fun submitRating(
        orderId: Int,
        num: Int,
        stars: Int,
        memo: String,
    ): Result<String> = Result.failure(UnsupportedOperationException(UNSUPPORTED_MESSAGE))

    override fun clearError() {
        _state.update { cur ->
            if (cur.phase == RepairPhase.ERROR) {
                cur.copy(phase = RepairPhase.IDLE, message = null)
            } else {
                cur.copy(message = null)
            }
        }
    }

    companion object {
        private const val UNSUPPORTED_MESSAGE = "Repair adapter is unavailable in open-source build"
    }
}
