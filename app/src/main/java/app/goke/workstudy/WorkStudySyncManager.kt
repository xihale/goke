package app.goke.workstudy

import app.goke.core.campus.WorkStudyAdapter
import app.goke.core.campus.WorkStudyMonthCache
import app.goke.core.model.Snapshot
import app.goke.core.workstudy.LocalShiftDelta
import app.goke.core.workstudy.PlannedTimesheetEntry
import app.goke.core.workstudy.WorkStudyBalancePlanner
import app.goke.core.workstudy.WorkStudyLogic
import app.goke.data.Settings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import kotlin.coroutines.resume

/**
 * 勤工俭学本地优先同步引擎（仅支持本地 → 云端增量推送，绝不从云端覆盖本地课表）：
 * - 监听 [app.goke.data.Repository.snapshot] 中排班课程（`EventKind.SHIFT` 或旧版「排班」）的变化，
 *   防抖后在 IO 线程串行执行：先实时拉取远端该月最新工时；
 * - 严格推送闸门：仅当本月截至今天的本地工时严格大于云端工时（`localHours > cloudHours + 1e-4`）时，
 *   才补报缺失日期（绝不覆盖已有远端日期）；
 * - 当本地某天排班被彻底清空（请假取消/删除课程）且远端存在记录时，删除对应远端条目。
 */
class WorkStudySyncManager(
    private val workStudyProvider: () -> WorkStudyAdapter,
    private val settingsProvider: () -> Settings,
    private val snapshotProvider: () -> Snapshot,
    private val hasCredentials: () -> Boolean,
    private val courseTitle: () -> String,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
) {
    private val stateLock = Any()
    private val syncMutex = Mutex()

    private var lastObservedSnapshot: Snapshot? = null
    private val pendingSnapshotPairs = ArrayDeque<Pair<Snapshot, Snapshot>>()
    private var debounceJob: Job? = null

    /** 冷启动读库完成后写入初始基线，避免启动时把历史排班误判为新增变更。 */
    fun seedBaseline(snapshot: Snapshot) {
        synchronized(stateLock) {
            lastObservedSnapshot = snapshot
        }
    }

    /** 响应本地仓库快照更新：仅当课表切片可能变更时入队并防抖，在 IO 线程计算排班差异后触发本地 → 云端增量同步。 */
    fun onLocalSnapshotChanged(snapshot: Snapshot) {
        synchronized(stateLock) {
            val prev = lastObservedSnapshot
            if (prev == null) {
                lastObservedSnapshot = snapshot
                return
            }
            if (prev === snapshot) return
            lastObservedSnapshot = snapshot
            if (
                prev.semesters === snapshot.semesters &&
                prev.courses === snapshot.courses &&
                prev.exceptions === snapshot.exceptions
            ) {
                return
            }
            pendingSnapshotPairs.addLast(prev to snapshot)
            debounceJob?.cancel()
            debounceJob =
                scope.launch(ioDispatcher) {
                    if (debounceMs > 0L) delay(debounceMs)
                    flushPendingLocalChanges()
                }
        }
    }

    /** 立即冲刷待同步的本地增量变更到云端（严格串行、静默容错、仅本地工时 > 云端工时才推送、绝不覆盖远端已有日期）。 */
    suspend fun flushPendingLocalChanges() {
        val pairs =
            synchronized(stateLock) {
                if (pendingSnapshotPairs.isEmpty()) return
                val copy = pendingSnapshotPairs.toList()
                pendingSnapshotPairs.clear()
                copy
            }
        withContext(ioDispatcher) {
            if (!hasCredentials()) return@withContext
            val title = courseTitle()
            val addedDates = linkedSetOf<LocalDate>()
            val emptiedDates = linkedSetOf<LocalDate>()
            for ((before, after) in pairs) {
                val pairDelta = WorkStudyLogic.diffLocalShiftSnapshots(before, after, title)
                if (pairDelta.isEmpty) continue
                for (d in pairDelta.addedDates) {
                    emptiedDates.remove(d)
                    addedDates.add(d)
                }
                for (d in pairDelta.emptiedDates) {
                    addedDates.remove(d)
                    emptiedDates.add(d)
                }
            }
            val delta = LocalShiftDelta(addedDates = addedDates, emptiedDates = emptiedDates)
            if (delta.isEmpty) return@withContext
            val workStudy = workStudyProvider()
            if (!workStudy.isSupported) return@withContext
            workStudy.hydrate()
            syncMutex.withLock {
                val st = settingsProvider()
                val today = todayProvider()
                for (month in delta.affectedMonths.sorted()) {
                    val hasPushableAdded = delta.addedDates.any { YearMonth.from(it) == month && !it.isAfter(today) }
                    if (!hasPushableAdded) continue

                    val monthStr = month.toString()
                    val activeMonth = workStudy.state.value.month
                    val updateActive = activeMonth.isEmpty() || activeMonth == monthStr
                    val requestedJobId =
                        st.workStudyJobId.trim().ifEmpty {
                            workStudy.state.value.jobApplicationId
                                .trim()
                        }

                    val remoteItems =
                        workStudy
                            .fetchMonth(monthStr, requestedJobId, updateActiveState = updateActive)
                            .getOrNull() ?: continue

                    val wsNow = workStudy.state.value
                    val prefetchedTimesheet = wsNow.monthCache(monthStr)
                    val hourlyWage =
                        wsNow.brief
                            ?.takeIf { wsNow.month == monthStr }
                            ?.hourlyWage
                            ?.takeIf { it > 0.0 } ?: st.workStudyHourlyWage.toDouble()
                    val remoteTotalHours =
                        wsNow.brief
                            ?.takeIf { wsNow.month == monthStr }
                            ?.workingHours ?: remoteItems.sumOf { it.workingHours }
                    val currentSnapshot = snapshotProvider()
                    val summary =
                        WorkStudyLogic.summarizeMonth(
                            snapshot = currentSnapshot,
                            month = month,
                            hourlyWage = hourlyWage,
                            courseTitle = title,
                            onePeriodOneHour = st.workStudyOnePeriodOneHour,
                        )
                    val localHoursUpToToday =
                        summary.shifts
                            .filter { !it.date.isAfter(today) }
                            .sumOf { it.hours }
                    if (!WorkStudyLogic.canPushToCloud(localHoursUpToToday, remoteTotalHours)) continue
                    val policy = st.workStudyPolicy
                    val carryInMinutes =
                        if (policy.enabled) {
                            WorkStudyBalancePlanner
                                .resolveCarryIn(
                                    snapshot = currentSnapshot,
                                    targetMonth = month,
                                    recordedCarryovers = st.workStudyCarryovers,
                                    hourlyWage = hourlyWage,
                                    courseTitle = title,
                                    onePeriodOneHour = st.workStudyOnePeriodOneHour,
                                    policy = policy,
                                ).sumOf { it.minutes }
                        } else {
                            0
                        }
                    val plan =
                        WorkStudyLogic.planLocalToCloudSync(
                            snapshot = currentSnapshot,
                            month = month,
                            delta = delta,
                            remoteItems = remoteItems,
                            hourlyWage = hourlyWage,
                            onePeriodOneHour = st.workStudyOnePeriodOneHour,
                            today = today,
                            courseTitle = title,
                            remoteTotalHours = remoteTotalHours,
                            balancePolicy = policy,
                            carryInMinutes = carryInMinutes,
                        )
                    if (plan.toSubmit.isEmpty()) continue

                    val resolvedJobId = st.workStudyJobId.trim().ifEmpty { wsNow.jobApplicationId.trim() }
                    submitEntriesAwait(
                        workStudy = workStudy,
                        month = monthStr,
                        jobApplicationId = resolvedJobId,
                        entries = plan.toSubmit,
                        localTotalHours = localHoursUpToToday,
                        prefetchedTimesheet = prefetchedTimesheet,
                    )
                }
            }
        }
    }

    private suspend fun submitEntriesAwait(
        workStudy: WorkStudyAdapter,
        month: String,
        jobApplicationId: String,
        entries: List<PlannedTimesheetEntry>,
        localTotalHours: Double,
        prefetchedTimesheet: WorkStudyMonthCache?,
    ): Result<Int> =
        suspendCancellableCoroutine { cont ->
            workStudy.submitEntries(
                month = month,
                jobApplicationId = jobApplicationId,
                entries = entries,
                localTotalHours = localTotalHours,
                prefetchedTimesheet = prefetchedTimesheet,
            ) { result ->
                if (cont.isActive) cont.resume(result)
            }
        }

    companion object {
        private const val DEFAULT_DEBOUNCE_MS = 600L
    }
}
