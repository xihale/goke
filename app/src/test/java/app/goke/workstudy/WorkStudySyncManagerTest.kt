package app.goke.workstudy

import app.goke.core.campus.WorkStudyAdapter
import app.goke.core.campus.WorkStudyBrief
import app.goke.core.campus.WorkStudyMonthCache
import app.goke.core.campus.WorkStudyPhase
import app.goke.core.campus.WorkStudyState
import app.goke.core.campus.WorkStudyTimesheetItem
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.workstudy.PlannedTimesheetEntry
import app.goke.core.workstudy.WorkStudyLogic
import app.goke.data.Settings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.coroutines.CoroutineContext

class WorkStudySyncManagerTest {
    private val periods =
        listOf(
            PeriodTime(1, LocalTime.of(8, 30), LocalTime.of(9, 15)),
            PeriodTime(2, LocalTime.of(9, 20), LocalTime.of(10, 5)),
            PeriodTime(3, LocalTime.of(10, 25), LocalTime.of(11, 10)),
            PeriodTime(4, LocalTime.of(11, 15), LocalTime.of(12, 0)),
            PeriodTime(5, LocalTime.of(13, 45), LocalTime.of(14, 30)),
            PeriodTime(6, LocalTime.of(14, 35), LocalTime.of(15, 20)),
            PeriodTime(7, LocalTime.of(15, 25), LocalTime.of(16, 5)),
        )

    private val sem =
        Semester(
            id = "s1",
            name = "2026秋",
            week1Monday = LocalDate.of(2026, 9, 7),
            totalWeeks = 20,
            periods = periods,
        )

    @Test
    fun localAddSyncsMonotonicallyOnlyWhenLocalExceedsCloudAndNeverDeletesRemote() =
        runBlocking {
            val adapter = FakeWorkStudyAdapter()
            // 远端已有 2026-12-02 (2.0h)，不能被本地新增覆盖
            adapter.remoteByMonth["2026-12"] =
                mutableListOf(
                    WorkStudyTimesheetItem("r-dec02", "job1", "2026-12-02", listOf("09:00 - 11:00"), "well", 2.0),
                )

            var currentSnap = Snapshot(semesters = listOf(sem))
            val settings = Settings(workStudyJobId = "job1", workStudyHourlyWage = 23.7f)
            val manager =
                WorkStudySyncManager(
                    workStudyProvider = { adapter },
                    settingsProvider = { settings },
                    snapshotProvider = { currentSnap },
                    hasCredentials = { true },
                    courseTitle = { "排班" },
                    scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                    ioDispatcher = Dispatchers.Unconfined,
                    todayProvider = { LocalDate.of(2026, 12, 10) },
                    debounceMs = 0L,
                )
            manager.seedBaseline(currentSnap)

            // 1. 本地新增 EventKind.SHIFT 排班（具体岗位名）：12/2（远端已有）、12/4 早晚两班（远端缺失且 <= today）、12/18（未来排班）
            val cWed =
                Course("c-wed", sem.id, "图书馆助理", dayOfWeek = 3, startPeriod = 3, endPeriod = 4, weeks = setOf(13), source = Source.IMPORT, kind = EventKind.SHIFT)
            val cFriAm =
                Course("c-fri-am", sem.id, "图书馆助理", dayOfWeek = 5, startPeriod = 3, endPeriod = 4, weeks = setOf(13, 15), source = Source.IMPORT, kind = EventKind.SHIFT)
            val cFriPm =
                Course("c-fri-pm", sem.id, "图书馆助理", dayOfWeek = 5, startPeriod = 5, endPeriod = 7, weeks = setOf(13), source = Source.IMPORT, kind = EventKind.SHIFT)
            currentSnap = currentSnap.copy(courses = listOf(cWed, cFriAm, cFriPm))
            manager.onLocalSnapshotChanged(currentSnap)
            manager.flushPendingLocalChanges()

            // 本地截至今天 ~5.5h > 云端 2.0h：仅补报缺失的 2026-12-04，绝不覆盖 2026-12-02，也不报送未来的 2026-12-18
            assertEquals(listOf("2026-12-04"), adapter.submittedDates)
            assertEquals(listOf("09:00 - 11:00"), adapter.remoteByMonth["2026-12"]!!.single { it.workDate == "2026-12-02" }.timeSequence)
            assertTrue(adapter.deletedIds.isEmpty())

            // 2. 请假取消 12/2 的排班 → 严格单调追加，绝不自动删除远端 r-dec02
            val cancelWed = CourseException("ex2", "c-wed", 13, ExceptionType.CANCEL)
            currentSnap = currentSnap.copy(exceptions = listOf(cancelWed))
            manager.onLocalSnapshotChanged(currentSnap)
            manager.flushPendingLocalChanges()
            assertTrue(adapter.deletedIds.isEmpty())

            // 3. 远端工时已 >= 本地总工时时，即使本地新增某天排班也不得推送
            adapter.submittedDates.clear()
            adapter.remoteByMonth["2026-12"]!!.add(
                WorkStudyTimesheetItem("r-extra", "job1", "2026-12-01", listOf("08:00 - 18:00"), "well", 10.0),
            )
            val cThu =
                Course("c-thu", sem.id, "图书馆助理", dayOfWeek = 4, startPeriod = 3, endPeriod = 4, weeks = setOf(13), source = Source.IMPORT, kind = EventKind.SHIFT)
            currentSnap = currentSnap.copy(courses = currentSnap.courses + cThu)
            manager.onLocalSnapshotChanged(currentSnap)
            manager.flushPendingLocalChanges()
            assertTrue(adapter.submittedDates.isEmpty())
        }

    @Test
    fun silentSyncPausesWhenWeekExceedsCapAndBalanceEnabled() =
        runBlocking {
            val adapter = FakeWorkStudyAdapter()
            var currentSnap = Snapshot(semesters = listOf(sem))
            val settings = Settings(workStudyJobId = "job1", workStudyHourlyWage = 23.7f, workStudyBalanceEnabled = true)
            val manager =
                WorkStudySyncManager(
                    workStudyProvider = { adapter },
                    settingsProvider = { settings },
                    snapshotProvider = { currentSnap },
                    hasCredentials = { true },
                    courseTitle = { "排班" },
                    scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                    ioDispatcher = Dispatchers.Unconfined,
                    todayProvider = { LocalDate.of(2026, 12, 10) },
                    debounceMs = 0L,
                )
            manager.seedBaseline(currentSnap)

            // 第13周新增 3 次共 ~10h（> 8h 周上限），自动同步必须暂缓推送等待用户确认削峰填谷
            val c1 =
                Course("c1", sem.id, "图书馆助理", dayOfWeek = 2, startPeriod = 3, endPeriod = 4, weeks = setOf(13), source = Source.IMPORT, kind = EventKind.SHIFT)
            val c2 =
                Course("c2", sem.id, "图书馆助理", dayOfWeek = 3, startPeriod = 3, endPeriod = 4, weeks = setOf(13), source = Source.IMPORT, kind = EventKind.SHIFT)
            val c3 =
                Course("c3", sem.id, "图书馆助理", dayOfWeek = 4, startPeriod = 5, endPeriod = 7, weeks = setOf(13), source = Source.IMPORT, kind = EventKind.SHIFT)
            val c4 =
                Course("c4", sem.id, "图书馆助理", dayOfWeek = 5, startPeriod = 5, endPeriod = 7, weeks = setOf(13), source = Source.IMPORT, kind = EventKind.SHIFT)
            val c5 =
                Course("c5", sem.id, "图书馆助理", dayOfWeek = 6, startPeriod = 5, endPeriod = 7, weeks = setOf(13), source = Source.IMPORT, kind = EventKind.SHIFT)
            currentSnap = currentSnap.copy(courses = listOf(c1, c2, c3, c4, c5))
            manager.onLocalSnapshotChanged(currentSnap)
            manager.flushPendingLocalChanges()

            assertTrue(adapter.submittedDates.isEmpty())
        }

    @Test
    fun skipsAllNetworkCallsWhenCredentialsMissing() =
        runBlocking {
            val adapter = FakeWorkStudyAdapter()
            var providerCalls = 0
            var currentSnap = Snapshot(semesters = listOf(sem))
            val manager =
                WorkStudySyncManager(
                    workStudyProvider = {
                        providerCalls++
                        adapter
                    },
                    settingsProvider = { Settings() },
                    snapshotProvider = { currentSnap },
                    hasCredentials = { false },
                    courseTitle = { "排班" },
                    scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                    ioDispatcher = Dispatchers.Unconfined,
                    todayProvider = { LocalDate.of(2026, 12, 30) },
                    debounceMs = 0L,
                )
            manager.seedBaseline(currentSnap)
            val c = Course("c1", sem.id, "图书馆助理", dayOfWeek = 3, startPeriod = 3, endPeriod = 4, weeks = setOf(13), source = Source.IMPORT, kind = EventKind.SHIFT)
            currentSnap = currentSnap.copy(courses = listOf(c))
            manager.onLocalSnapshotChanged(currentSnap)
            manager.flushPendingLocalChanges()

            assertEquals(0, providerCalls)
            assertEquals(0, adapter.fetchCount)
            assertTrue(adapter.submittedDates.isEmpty())
            assertTrue(adapter.deletedIds.isEmpty())
        }

    @Test
    fun taskListAndEventEditsSkipDiffingAndDoNotScheduleSyncWork() {
        val adapter = FakeWorkStudyAdapter()
        val shift =
            Course(
                id = "c-shift",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(13),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        var currentSnap = Snapshot(semesters = listOf(sem), courses = listOf(shift))
        val dispatcher = RecordingQueueDispatcher()
        var courseTitleCalls = 0
        val manager =
            WorkStudySyncManager(
                workStudyProvider = { adapter },
                settingsProvider = { Settings(workStudyJobId = "job1", workStudyHourlyWage = 23.7f) },
                snapshotProvider = { currentSnap },
                hasCredentials = { true },
                courseTitle = {
                    courseTitleCalls++
                    "排班"
                },
                scope = CoroutineScope(SupervisorJob() + dispatcher),
                ioDispatcher = dispatcher,
                todayProvider = { LocalDate.of(2026, 12, 10) },
                debounceMs = 0L,
            )
        manager.seedBaseline(currentSnap)

        currentSnap = currentSnap.put(Task(id = "t1", title = "提交报告"))
        manager.onLocalSnapshotChanged(currentSnap)
        currentSnap = currentSnap.put(TaskList(id = "l1", name = "日常"))
        manager.onLocalSnapshotChanged(currentSnap)
        currentSnap =
            currentSnap.put(
                Event(
                    id = "e1",
                    title = "班会",
                    start = LocalDateTime.of(2026, 12, 3, 18, 0),
                    end = LocalDateTime.of(2026, 12, 3, 19, 0),
                ),
            )
        manager.onLocalSnapshotChanged(currentSnap)

        assertEquals(0, dispatcher.dispatchCount)
        assertEquals(0, courseTitleCalls)
        assertEquals(0, adapter.hydrateCount)
        assertEquals(0, adapter.fetchCount)
        assertTrue(adapter.submittedDates.isEmpty())
    }

    @Test
    fun shiftEditsOffloadDiffingToIoDispatcher() {
        val adapter = FakeWorkStudyAdapter()
        var currentSnap = Snapshot(semesters = listOf(sem))
        val dispatcher = RecordingQueueDispatcher()
        var courseTitleCalls = 0
        val manager =
            WorkStudySyncManager(
                workStudyProvider = { adapter },
                settingsProvider = { Settings(workStudyJobId = "job1", workStudyHourlyWage = 23.7f) },
                snapshotProvider = { currentSnap },
                hasCredentials = { true },
                courseTitle = {
                    courseTitleCalls++
                    "排班"
                },
                scope = CoroutineScope(SupervisorJob() + dispatcher),
                ioDispatcher = dispatcher,
                todayProvider = { LocalDate.of(2026, 12, 10) },
                debounceMs = 0L,
            )
        manager.seedBaseline(currentSnap)

        val cWed =
            Course(
                id = "c-wed",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(13),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        currentSnap = currentSnap.put(cWed)
        manager.onLocalSnapshotChanged(currentSnap)

        // Diffing must not execute synchronously on the calling thread during onLocalSnapshotChanged.
        assertEquals(1, dispatcher.dispatchCount)
        assertEquals(0, courseTitleCalls)
        assertEquals(0, adapter.fetchCount)
        assertTrue(adapter.submittedDates.isEmpty())

        dispatcher.drainAll()

        assertEquals(1, courseTitleCalls)
        assertEquals(1, adapter.fetchCount)
        assertEquals(listOf("2026-12-02"), adapter.submittedDates)
    }

    @Test
    fun rapidSemesterSwitchFollowedByShiftEditPreservesShiftEditInOrder() {
        val adapter = FakeWorkStudyAdapter()
        val sem2 =
            Semester(
                id = "s2",
                name = "2027春",
                week1Monday = LocalDate.of(2027, 3, 1),
                totalWeeks = 20,
                periods = periods,
                isCurrent = true,
            )
        val oldShift =
            Course(
                id = "c-old",
                semesterId = sem.id,
                name = "图书馆助理",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(13),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        var currentSnap = Snapshot(semesters = listOf(sem), courses = listOf(oldShift))
        val dispatcher = RecordingQueueDispatcher()
        val manager =
            WorkStudySyncManager(
                workStudyProvider = { adapter },
                settingsProvider = { Settings(workStudyJobId = "job1", workStudyHourlyWage = 23.7f) },
                snapshotProvider = { currentSnap },
                hasCredentials = { true },
                courseTitle = { "排班" },
                scope = CoroutineScope(SupervisorJob() + dispatcher),
                ioDispatcher = dispatcher,
                todayProvider = { LocalDate.of(2027, 3, 20) },
                debounceMs = 0L,
            )
        manager.seedBaseline(currentSnap)

        // 1. Switch current semester from s1 to s2 within the debounce window
        currentSnap = currentSnap.copy(semesters = listOf(sem.copy(isCurrent = false), sem2))
        manager.onLocalSnapshotChanged(currentSnap)

        // 2. Immediately add a new shift in s2 (week 1 Wednesday = 2027-03-03) before draining
        val newShift =
            Course(
                id = "c-new",
                semesterId = sem2.id,
                name = "图书馆助理",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1),
                source = Source.IMPORT,
                kind = EventKind.SHIFT,
            )
        currentSnap = currentSnap.put(newShift)
        manager.onLocalSnapshotChanged(currentSnap)

        // Drain queued IO tasks: pair 1 (s1 -> s2) yields empty delta, pair 2 (s2 -> s2 + newShift) yields 2027-03-03.
        dispatcher.drainAll()

        assertEquals(listOf("2027-03-03"), adapter.submittedDates)
        assertTrue(adapter.deletedIds.isEmpty())
    }

    @Test
    fun missingCredentialsClearsQueuedSnapshotPairsSoStaleDiffsDoNotReplayLater() =
        runBlocking {
            val adapter = FakeWorkStudyAdapter()
            var currentSnap = Snapshot(semesters = listOf(sem))
            var credsAvailable = false
            val manager =
                WorkStudySyncManager(
                    workStudyProvider = { adapter },
                    settingsProvider = { Settings(workStudyJobId = "job1", workStudyHourlyWage = 23.7f) },
                    snapshotProvider = { currentSnap },
                    hasCredentials = { credsAvailable },
                    courseTitle = { "排班" },
                    scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                    ioDispatcher = Dispatchers.Unconfined,
                    todayProvider = { LocalDate.of(2026, 12, 30) },
                    debounceMs = 0L,
                )
            manager.seedBaseline(currentSnap)

            val c1 =
                Course(
                    id = "c1",
                    semesterId = sem.id,
                    name = "图书馆助理",
                    dayOfWeek = 3,
                    startPeriod = 3,
                    endPeriod = 4,
                    weeks = setOf(13),
                    source = Source.IMPORT,
                    kind = EventKind.SHIFT,
                )
            currentSnap = currentSnap.put(c1)
            manager.onLocalSnapshotChanged(currentSnap)
            manager.flushPendingLocalChanges()
            assertEquals(0, adapter.fetchCount)

            // Enabling credentials later and flushing without new changes must not replay the stale pair.
            credsAvailable = true
            manager.flushPendingLocalChanges()
            assertEquals(0, adapter.fetchCount)
            assertTrue(adapter.submittedDates.isEmpty())
        }

    @Test
    fun flushPendingLocalChangesPassesFetchedMonthCacheToSubmitEntries() =
        runBlocking {
            val adapter = FakeWorkStudyAdapter()
            val remoteItem =
                WorkStudyTimesheetItem("r-dec02", "job1", "2026-12-02", listOf("09:00 - 11:00"), "well", 2.0)
            adapter.remoteByMonth["2026-12"] = mutableListOf(remoteItem)

            var currentSnap = Snapshot(semesters = listOf(sem))
            val settings = Settings(workStudyJobId = "job1", workStudyHourlyWage = 23.7f)
            val manager =
                WorkStudySyncManager(
                    workStudyProvider = { adapter },
                    settingsProvider = { settings },
                    snapshotProvider = { currentSnap },
                    hasCredentials = { true },
                    courseTitle = { "排班" },
                    scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                    ioDispatcher = Dispatchers.Unconfined,
                    todayProvider = { LocalDate.of(2026, 12, 10) },
                    debounceMs = 0L,
                )
            manager.seedBaseline(currentSnap)

            // 1. Active month sync passes the freshly fetched WorkStudyMonthCache
            val cFriAm =
                Course(
                    "c-fri-am",
                    sem.id,
                    "图书馆助理",
                    dayOfWeek = 5,
                    startPeriod = 3,
                    endPeriod = 4,
                    weeks = setOf(13),
                    source = Source.IMPORT,
                    kind = EventKind.SHIFT,
                )
            val cFriPm =
                Course(
                    "c-fri-pm",
                    sem.id,
                    "图书馆助理",
                    dayOfWeek = 5,
                    startPeriod = 5,
                    endPeriod = 7,
                    weeks = setOf(13),
                    source = Source.IMPORT,
                    kind = EventKind.SHIFT,
                )
            currentSnap = currentSnap.copy(courses = listOf(cFriAm, cFriPm))
            manager.onLocalSnapshotChanged(currentSnap)
            manager.flushPendingLocalChanges()

            assertEquals(1, adapter.receivedPrefetchedTimesheets.size)
            val firstPrefetch = requireNotNull(adapter.receivedPrefetchedTimesheets.single())
            assertEquals("2026-12", firstPrefetch.month)
            assertEquals(listOf(remoteItem), firstPrefetch.items)
            assertEquals(2.0, firstPrefetch.brief!!.workingHours, 1e-6)
            assertEquals(1L, firstPrefetch.lastSyncAt)

            // 2. Background month sync (active month differs, updateActiveState = false) still forwards cachedMonths entry
            adapter.receivedPrefetchedTimesheets.clear()
            adapter.setActiveMonth("2026-11")
            val cTue =
                Course(
                    "c-tue",
                    sem.id,
                    "图书馆助理",
                    dayOfWeek = 2,
                    startPeriod = 3,
                    endPeriod = 4,
                    weeks = setOf(14),
                    source = Source.IMPORT,
                    kind = EventKind.SHIFT,
                )
            val cThu =
                Course(
                    "c-thu",
                    sem.id,
                    "图书馆助理",
                    dayOfWeek = 3,
                    startPeriod = 3,
                    endPeriod = 4,
                    weeks = setOf(14),
                    source = Source.IMPORT,
                    kind = EventKind.SHIFT,
                )
            currentSnap = currentSnap.copy(courses = currentSnap.courses + listOf(cTue, cThu))
            manager.onLocalSnapshotChanged(currentSnap)
            manager.flushPendingLocalChanges()

            assertEquals(1, adapter.receivedPrefetchedTimesheets.size)
            val bgPrefetch = requireNotNull(adapter.receivedPrefetchedTimesheets.single())
            assertEquals("2026-12", bgPrefetch.month)
            assertEquals(2L, bgPrefetch.lastSyncAt)
            assertEquals(listOf("2026-12-02", "2026-12-04"), bgPrefetch.items.map { it.workDate })
        }

    private class RecordingQueueDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        var dispatchCount: Int = 0
            private set

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            dispatchCount++
            queue.addLast(block)
        }

        fun drainAll() {
            while (queue.isNotEmpty()) {
                queue.removeFirst().run()
            }
        }
    }

    private class FakeWorkStudyAdapter : WorkStudyAdapter {
        override val isSupported: Boolean = true
        private val _state = MutableStateFlow(WorkStudyState(jobApplicationId = "job1", jobName = "图书馆助理"))
        override val state: StateFlow<WorkStudyState> = _state.asStateFlow()

        val remoteByMonth = LinkedHashMap<String, MutableList<WorkStudyTimesheetItem>>()
        val submittedDates = mutableListOf<String>()
        val deletedIds = mutableListOf<String>()
        val receivedPrefetchedTimesheets = mutableListOf<WorkStudyMonthCache?>()
        var hydrateCount = 0
        var fetchCount = 0
        private var nextRemoteId = 1

        fun setActiveMonth(month: String) {
            _state.value = _state.value.copy(month = month)
        }

        override fun hydrate() {
            hydrateCount++
        }

        override fun refresh(
            month: String,
            jobApplicationId: String,
        ) {
            runBlocking { fetchMonth(month, jobApplicationId, updateActiveState = true) }
        }

        override suspend fun fetchMonth(
            month: String,
            jobApplicationId: String,
            updateActiveState: Boolean,
        ): Result<List<WorkStudyTimesheetItem>> {
            fetchCount++
            val items = remoteByMonth[month].orEmpty().toList()
            val hours = items.sumOf { it.workingHours }
            val brief = WorkStudyBrief(items.size, 23.7, hours, hours * 23.7)
            val syncAt = fetchCount.toLong()
            val updatedMonths =
                _state.value.cachedMonths +
                    (month to WorkStudyMonthCache(month = month, items = items, brief = brief, lastSyncAt = syncAt))
            _state.value =
                if (updateActiveState) {
                    _state.value.copy(
                        month = month,
                        items = items,
                        brief = brief,
                        phase = WorkStudyPhase.IDLE,
                        lastSyncAt = syncAt,
                        cachedMonths = updatedMonths,
                    )
                } else {
                    _state.value.copy(cachedMonths = updatedMonths)
                }
            return Result.success(items)
        }

        override fun submitEntries(
            month: String,
            jobApplicationId: String,
            entries: List<PlannedTimesheetEntry>,
            localTotalHours: Double,
            prefetchedTimesheet: WorkStudyMonthCache?,
            onDone: (Result<Int>) -> Unit,
        ) {
            receivedPrefetchedTimesheets += prefetchedTimesheet
            submitEntries(month, jobApplicationId, entries, localTotalHours, onDone)
        }

        override fun submitEntries(
            month: String,
            jobApplicationId: String,
            entries: List<PlannedTimesheetEntry>,
            localTotalHours: Double,
            onDone: (Result<Int>) -> Unit,
        ) {
            val list = remoteByMonth.getOrPut(month) { mutableListOf() }
            val remoteHours = list.sumOf { it.workingHours }
            if (!WorkStudyLogic.canPushToCloud(localTotalHours, remoteHours)) {
                onDone(Result.success(0))
                return
            }
            val existing = list.map { it.workDate }.toMutableSet()
            var count = 0
            for (e in entries) {
                if (e.workDate in existing) continue
                submittedDates += e.workDate
                existing += e.workDate
                list +=
                    WorkStudyTimesheetItem(
                        id = "sub-${nextRemoteId++}",
                        jobApplicationId = jobApplicationId,
                        workDate = e.workDate,
                        timeSequence = e.timeSequence,
                        evaluation = e.evaluation,
                        workingHours = e.hours,
                    )
                count++
            }
            onDone(Result.success(count))
        }

        override fun deleteEntry(
            month: String,
            jobApplicationId: String,
            id: String,
            onDone: (Result<Unit>) -> Unit,
        ) {
            deletedIds += id
            remoteByMonth[month]?.removeAll { it.id == id }
            onDone(Result.success(Unit))
        }

        override fun clearError() = Unit
    }
}
