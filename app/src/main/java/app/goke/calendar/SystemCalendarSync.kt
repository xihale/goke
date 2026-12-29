package app.goke.calendar

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.OperationApplicationException
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import app.goke.R
import app.goke.core.model.Reminders
import app.goke.core.model.Snapshot
import app.goke.core.sync.CalendarBridge
import app.goke.core.sync.CalendarTaskLink
import app.goke.core.sync.CourseExportLink
import app.goke.core.sync.SystemEvent
import app.goke.core.sync.SystemEventDraft
import app.goke.data.Repository
import app.goke.data.SettingsStore
import app.goke.data.Telemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.time.ZoneId
import java.util.TimeZone

data class SystemCalendarAccount(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val accountType: String,
    val color: Int,
    val writable: Boolean,
)

enum class CalendarSyncSkipReason {
    MISSING_PERMISSIONS,
    DISABLED,
}

sealed interface CalendarSyncResult {
    data class Synced(
        val changedCount: Int,
    ) : CalendarSyncResult

    data class Skipped(
        val reason: CalendarSyncSkipReason,
    ) : CalendarSyncResult

    data class Failed(
        val message: String,
        val cause: Throwable,
    ) : CalendarSyncResult
}

enum class LocalCalendarFailureReason {
    MISSING_PERMISSIONS,
    INSERT_REJECTED,
    PROVIDER_ERROR,
}

sealed interface LocalCalendarResult {
    data class Created(
        val calendarId: Long,
    ) : LocalCalendarResult

    data class AlreadyExists(
        val calendarId: Long,
    ) : LocalCalendarResult

    data class Failed(
        val reason: LocalCalendarFailureReason,
        val cause: Throwable? = null,
    ) : LocalCalendarResult
}

data class CalendarSyncState(
    val prefs: CalendarSyncPrefs = CalendarSyncPrefs(),
    val calendars: List<SystemCalendarAccount> = emptyList(),
    val syncing: Boolean = false,
    val lastError: String? = null,
)

/**
 * Android 系统日历（CalendarContract）双向同步管理器：
 * - 支持读取并关联手机中已登录的 Google / 小米 / 华为 / DAVx5 / Exchange 等系统日历账本；
 * - 支持一键创建「Goke」本地日历账本，供系统桌面自带日历小组件、负一屏与智能手表直接展示日程与课表；
 * - 监听本地快照与系统日历 ContentObserver，防抖对账、零回声循环。
 */
class SystemCalendarSync(
    private val context: Context,
    private val repo: Repository,
    private val settings: SettingsStore,
    private val store: CalendarSyncStore,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private val _state = MutableStateFlow(CalendarSyncState(prefs = store.readPrefs()))
    val state: StateFlow<CalendarSyncState> = _state.asStateFlow()

    private var debounceJob: Job? = null

    @Volatile
    private var suppressObserverUntil: Long = 0L

    @Volatile
    private var lastSyncedSnap: Snapshot? = null

    @Volatile
    private var lastAttemptAt: Long? = null

    private var observerRegistered = false
    private val contentObserver =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                if (clock() < suppressObserverUntil) return
                requestSync(1_500L)
            }
        }

    internal fun isWithinSelfWriteSuppressionWindow(): Boolean = clock() < store.readSuppressWorkerUntil()

    /**
     * 后台内容触发器轻量预检：
     * 1. 若尚未建立水位线，或用户修改了所选日历/主日历/课表导出配置，则放行至完整 syncNow()；
     * 2. 若 triggeredContentUris 全部指向具体事件 ID 且均不属于关注日历，直接跳过；
     * 3. 否则仅查询关注日历的用户可见事件字段并计算 SHA-256 水位线（不含 _sync_id/DIRTY 等同步元数据与提醒表），
     *    与持久化水位线一致时跳过完整对账。
     */
    internal suspend fun hasWatchedCalendarChanges(triggeredContentUris: List<Uri> = emptyList()): Boolean =
        withContext(Dispatchers.IO) {
            if (!hasPermissions()) return@withContext false
            val prefs = store.readPrefs()
            if (!prefs.enabled && !store.hasCourseLinks()) return@withContext false

            val savedWatermark = store.readSyncWatermark() ?: return@withContext true
            val watchedIds = watchedCalendarIds(prefs)
            val configPrefix = buildWatermarkConfigPrefix(prefs, watchedIds)
            if (!savedWatermark.startsWith("$configPrefix|hash=")) {
                return@withContext true
            }

            val watchedIdSet = watchedIds.toHashSet()
            val specificEventIds = extractSpecificEventIds(triggeredContentUris)
            if (specificEventIds != null) {
                val eventCalendars = queryEventCalendarIds(specificEventIds)
                if (eventCalendars != null && eventCalendars.size == specificEventIds.size) {
                    if (eventCalendars.values.none { it in watchedIdSet }) {
                        return@withContext false
                    }
                }
            }

            val currentEvents =
                if (watchedIds.isEmpty()) {
                    emptyList()
                } else {
                    queryWatchedRawEvents(watchedIds, clock()) ?: return@withContext true
                }
            val currentWatermark = computeWatchedEventsWatermark(configPrefix, currentEvents)
            currentWatermark != savedWatermark
        }

    fun hasPermissions(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun updateObserving(active: Boolean) {
        val want = active && _state.value.prefs.enabled && hasPermissions()
        if (want && !observerRegistered) {
            runCatching {
                context.contentResolver.registerContentObserver(CalendarContract.Events.CONTENT_URI, true, contentObserver)
                observerRegistered = true
            }
        } else if (!want && observerRegistered) {
            runCatching { context.contentResolver.unregisterContentObserver(contentObserver) }
            observerRegistered = false
        }
    }

    suspend fun refreshCalendars(): List<SystemCalendarAccount> =
        withContext(Dispatchers.IO) {
            if (!hasPermissions()) {
                _state.value = _state.value.copy(calendars = emptyList())
                return@withContext emptyList()
            }
            val list = queryCalendars()
            val curPrefs = _state.value.prefs
            // 若已开启但还没选主账本，默认选中第一个可写账本
            val nextPrefs =
                if (curPrefs.selectedCalendarIds.isEmpty() && curPrefs.enabled && list.isNotEmpty()) {
                    val def = list.firstOrNull { it.writable } ?: list.first()
                    curPrefs.copy(selectedCalendarIds = setOf(def.id), primaryCalendarId = def.id).also(store::writePrefs)
                } else {
                    curPrefs
                }
            _state.value = _state.value.copy(calendars = list, prefs = nextPrefs)
            list
        }

    fun setEnabled(
        enabled: Boolean,
        uiActive: Boolean,
    ) {
        val cur = _state.value.prefs
        val cals = _state.value.calendars
        val selected =
            if (enabled && cur.selectedCalendarIds.isEmpty() && cals.isNotEmpty()) {
                setOf((cals.firstOrNull { it.writable } ?: cals.first()).id)
            } else {
                cur.selectedCalendarIds
            }
        val primary = cur.primaryCalendarId?.takeIf { it in selected } ?: selected.firstOrNull()
        val next = cur.copy(enabled = enabled, selectedCalendarIds = selected, primaryCalendarId = primary)
        store.writePrefs(next)
        _state.value = _state.value.copy(prefs = next, lastError = null)
        updateObserving(uiActive)
        if (enabled) requestSync(300L)
    }

    fun toggleCalendar(calendarId: Long) {
        val cur = _state.value.prefs
        val nextSet = if (calendarId in cur.selectedCalendarIds) cur.selectedCalendarIds - calendarId else cur.selectedCalendarIds + calendarId
        val writableIds =
            _state.value.calendars
                .filter { it.writable }
                .map { it.id }
                .toSet()
        val nextPrimary =
            cur.primaryCalendarId?.takeIf { it in nextSet && (writableIds.isEmpty() || it in writableIds) }
                ?: nextSet.firstOrNull { writableIds.isEmpty() || it in writableIds }
                ?: nextSet.firstOrNull()
        val next = cur.copy(selectedCalendarIds = nextSet, primaryCalendarId = nextPrimary)
        store.writePrefs(next)
        _state.value = _state.value.copy(prefs = next)
        if (next.enabled) requestSync(500L)
    }

    fun setExportCourses(export: Boolean) {
        val next = _state.value.prefs.copy(exportCourses = export)
        store.writePrefs(next)
        _state.value = _state.value.copy(prefs = next)
        if (next.enabled || !export) requestSync(300L)
    }

    /** 创建本地「Goke」系统日历账本，供无云端日历账号的设备及桌面自带日历插件读取。 */
    suspend fun ensureLocalCalendar(): LocalCalendarResult =
        withContext(Dispatchers.IO) {
            if (!hasPermissions()) return@withContext LocalCalendarResult.Failed(LocalCalendarFailureReason.MISSING_PERMISSIONS)
            val existing =
                try {
                    queryCalendarsOrThrow().firstOrNull {
                        it.accountName == LOCAL_ACCOUNT_NAME && it.accountType == CalendarContract.ACCOUNT_TYPE_LOCAL
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (e !is SecurityException) {
                        Telemetry.captureException("CalendarSyncLocalCreate", e)
                    }
                    return@withContext LocalCalendarResult.Failed(LocalCalendarFailureReason.PROVIDER_ERROR, e)
                }
            if (existing != null) {
                refreshCalendars()
                return@withContext LocalCalendarResult.AlreadyExists(existing.id)
            }
            val label = context.getString(R.string.cal_sync_local_account_name)
            val values =
                ContentValues().apply {
                    put(CalendarContract.Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT_NAME)
                    put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                    put(CalendarContract.Calendars.NAME, "goke_local")
                    put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, label)
                    put(CalendarContract.Calendars.CALENDAR_COLOR, DEFAULT_CALENDAR_COLOR)
                    put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
                    put(CalendarContract.Calendars.OWNER_ACCOUNT, LOCAL_ACCOUNT_NAME)
                    put(CalendarContract.Calendars.VISIBLE, 1)
                    put(CalendarContract.Calendars.SYNC_EVENTS, 1)
                    put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().id)
                }
            val uri =
                CalendarContract.Calendars.CONTENT_URI
                    .buildUpon()
                    .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                    .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT_NAME)
                    .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                    .build()
            val inserted =
                try {
                    context.contentResolver.insert(uri, values)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (e !is SecurityException) {
                        Telemetry.captureException("CalendarSyncLocalCreate", e)
                    }
                    val cals = queryCalendars()
                    _state.value = _state.value.copy(calendars = cals)
                    return@withContext LocalCalendarResult.Failed(LocalCalendarFailureReason.PROVIDER_ERROR, e)
                }
            val id = inserted?.let { runCatching { ContentUris.parseId(it) }.getOrNull() }?.takeIf { it >= 0L }
            val cals = queryCalendars()
            if (id != null) {
                val cur = _state.value.prefs
                val nextSet = cur.selectedCalendarIds + id
                val nextPrefs = cur.copy(selectedCalendarIds = nextSet, primaryCalendarId = cur.primaryCalendarId ?: id)
                store.writePrefs(nextPrefs)
                _state.value = _state.value.copy(calendars = cals, prefs = nextPrefs)
                if (nextPrefs.enabled) requestSync(300L)
                LocalCalendarResult.Created(id)
            } else {
                _state.value = _state.value.copy(calendars = cals)
                LocalCalendarResult.Failed(LocalCalendarFailureReason.INSERT_REJECTED)
            }
        }

    fun onLocalSnapshotChanged(snap: Snapshot) {
        val last = lastSyncedSnap
        if (last != null && snap.tasks == last.tasks && snap.courses == last.courses && snap.exceptions == last.exceptions) {
            return
        }
        requestSync()
    }

    fun requestSync(
        delayMs: Long = 1_500L,
        respectResumeCooldown: Boolean = false,
    ) {
        val prefs = _state.value.prefs
        if (respectResumeCooldown && isWithinForegroundResumeCooldown(prefs)) return
        if (!prefs.enabled && !store.hasCourseLinks()) return
        debounceJob?.cancel()
        debounceJob =
            scope.launch {
                delay(delayMs)
                when (syncNow()) {
                    is CalendarSyncResult.Synced,
                    is CalendarSyncResult.Skipped,
                    is CalendarSyncResult.Failed,
                    -> Unit
                }
            }
    }

    internal suspend fun awaitPendingSync() {
        debounceJob?.join()
    }

    private fun isWithinForegroundResumeCooldown(prefs: CalendarSyncPrefs): Boolean {
        val now = clock()
        val lastSyncAt = prefs.lastSyncAt
        if (lastSyncAt != null) {
            val elapsed = now - lastSyncAt
            if (elapsed in 0 until FOREGROUND_RESUME_COOLDOWN_MS) return true
        }
        val attemptAt = lastAttemptAt
        if (attemptAt != null) {
            val elapsed = now - attemptAt
            if (elapsed in 0 until FOREGROUND_RESUME_COOLDOWN_MS) return true
        }
        return false
    }

    suspend fun syncNow(): CalendarSyncResult =
        lock.withLock {
            if (!hasPermissions()) return@withLock CalendarSyncResult.Skipped(CalendarSyncSkipReason.MISSING_PERMISSIONS)
            val prefs = store.readPrefs()
            if (!prefs.enabled && !store.hasCourseLinks()) return@withLock CalendarSyncResult.Skipped(CalendarSyncSkipReason.DISABLED)
            lastAttemptAt = clock()
            _state.value = _state.value.copy(syncing = true, lastError = null)
            try {
                withContext(Dispatchers.IO) {
                    val prevCourseLinks = store.loadCourseLinks()
                    if (!prefs.enabled && prevCourseLinks.isEmpty()) {
                        _state.value = _state.value.copy(syncing = false, lastError = null)
                        return@withContext CalendarSyncResult.Skipped(CalendarSyncSkipReason.DISABLED)
                    }

                    val cals = queryCalendarsOrThrow()
                    val validIds = cals.map { it.id }.toSet()
                    val writableIds = cals.filter { it.writable }.map { it.id }.toSet()
                    val selectedIds = prefs.selectedCalendarIds.intersect(validIds)
                    val primaryId =
                        prefs.primaryCalendarId?.takeIf { it in selectedIds && it in writableIds }
                            ?: selectedIds.firstOrNull { it in writableIds }

                    val now = clock()
                    val zone = ZoneId.systemDefault()
                    val snap = repo.snapshot.value
                    val st = settings.value

                    val queryIds = (selectedIds + prevCourseLinks.map { it.calendarId }).distinct()
                    val remotes = if (queryIds.isEmpty()) emptyList() else queryEvents(queryIds, now)
                    val remotesById = remotes.associateBy { it.eventId }
                    val wantCourses = prefs.enabled && prefs.exportCourses && primaryId != null

                    var changedCount = 0
                    var executedRemoteWrite = false

                    try {
                        // 1. 双向同步日程与待办（显式排除已导出的课程事件与同槽位课表指纹，彻底阻断课表回流成待办）
                        var finalTaskLinks = store.loadTaskLinks()
                        if (prefs.enabled && selectedIds.isNotEmpty()) {
                            val existingLinks = finalTaskLinks
                            val courseRemoteKeys = prevCourseLinks.mapTo(HashSet()) { it.calendarId to it.eventId }
                            val ignoredCourseDedup =
                                if (wantCourses) CalendarBridge.courseExportDedupKeys(snap, primaryId, zone) else emptySet()
                            val plan =
                                CalendarBridge.planBidirectional(
                                    snapshot = snap,
                                    remoteEvents = remotes,
                                    existingLinks = existingLinks,
                                    primaryCalendarId = primaryId,
                                    selectedCalendarIds = selectedIds,
                                    defaultBlockMinutes = st.defaultBlockMinutes,
                                    zone = zone,
                                    nowMillis = now,
                                    ignoredRemoteKeys = courseRemoteKeys,
                                    ignoredCourseDedupKeys = ignoredCourseDedup,
                                )

                            val nextLinks = ArrayList<CalendarTaskLink>(plan.retainedAndPulledLinks)
                            val pendingUpserts = mutableListOf<Triple<String, Long, Pair<String, SystemEventDraft>>>()
                            val taskDeletes = plan.remoteDeletes.filter { it.calendarId in writableIds }
                            val taskUpdates = plan.remoteUpdates.filter { it.calendarId in writableIds }
                            val taskInserts = plan.remoteInserts.filter { it.draft.calendarId in writableIds }
                            val taskWriteOps =
                                buildList<RemoteWriteOp>(taskDeletes.size + taskUpdates.size + taskInserts.size) {
                                    for (del in taskDeletes) add(RemoteWriteOp.Delete(del.eventId))
                                    for (upd in taskUpdates) {
                                        val curReminders = remotesById[upd.eventId]?.effectiveRemindMinutes
                                        val updateReminders = curReminders == null || curReminders != upd.draft.effectiveRemindMinutes
                                        add(RemoteWriteOp.Update(upd.eventId, upd.draft, updateReminders))
                                    }
                                    for (ins in taskInserts) add(RemoteWriteOp.Insert(ins.draft))
                                }
                            if (taskWriteOps.isNotEmpty()) {
                                suppressObserverUntil = clock() + 5_000L
                                executedRemoteWrite = true
                            }
                            val taskResults = executeRemoteWrites(taskWriteOps)
                            var resultIdx = 0
                            for (del in taskDeletes) {
                                if ((taskResults[resultIdx++] as RemoteWriteResult.Deleted).success) changedCount++
                            }
                            for (upd in taskUpdates) {
                                if ((taskResults[resultIdx++] as RemoteWriteResult.Updated).success) {
                                    changedCount++
                                    pendingUpserts += Triple(upd.taskId, upd.eventId, upd.taskHash to upd.draft)
                                }
                            }
                            for (ins in taskInserts) {
                                val newId = (taskResults[resultIdx++] as RemoteWriteResult.Inserted).eventId
                                if (newId != null) {
                                    changedCount++
                                    pendingUpserts += Triple(ins.taskId, newId, ins.taskHash to ins.draft)
                                }
                            }
                            if (pendingUpserts.isNotEmpty()) {
                                // 回读 CalendarProvider 实际规范化后的事件再计算 eventHash，避免厂商日历归一化触发回声循环
                                val storedEvents = queryEventsByIds(pendingUpserts.map { it.second })
                                for ((taskId, eventId, hashAndDraft) in pendingUpserts) {
                                    val (tHash, draft) = hashAndDraft
                                    val actual = storedEvents[eventId] ?: CalendarBridge.draftToSimulatedEvent(eventId, draft)
                                    nextLinks += CalendarTaskLink(taskId, draft.calendarId, eventId, tHash, CalendarBridge.eventHash(actual, zone, st.defaultBlockMinutes), now)
                                }
                            }
                            val localCs = plan.localChanges
                            if (localCs != null && !localCs.isEmpty) {
                                repo.commit(localCs, record = false)
                                changedCount += localCs.changes.size
                            }
                            finalTaskLinks = nextLinks
                            store.saveTaskLinks(finalTaskLinks)
                        }

                        // 2. 导出或清理学期课表
                        if (wantCourses || prevCourseLinks.isNotEmpty()) {
                            val excludedTaskKeys = finalTaskLinks.mapTo(HashSet()) { it.calendarId to it.eventId }
                            val cPlan =
                                CalendarBridge.planCourseExport(
                                    snapshot = repo.snapshot.value,
                                    enabled = wantCourses,
                                    targetCalendarId = primaryId,
                                    existingLinks = prevCourseLinks,
                                    remoteEvents = remotes,
                                    zone = zone,
                                    excludedRemoteKeys = excludedTaskKeys,
                                )
                            val nextCourseLinks = ArrayList<CourseExportLink>(cPlan.unchangedLinks)
                            val courseWriteOps =
                                buildList<RemoteWriteOp>(cPlan.deletes.size + cPlan.updates.size + cPlan.inserts.size) {
                                    for (del in cPlan.deletes) add(RemoteWriteOp.Delete(del.eventId))
                                    for (upd in cPlan.updates) {
                                        val curReminders = remotesById[upd.eventId]?.effectiveRemindMinutes
                                        val updateReminders = curReminders == null || curReminders != upd.draft.effectiveRemindMinutes
                                        add(RemoteWriteOp.Update(upd.eventId, upd.draft, updateReminders))
                                    }
                                    for (ins in cPlan.inserts) add(RemoteWriteOp.Insert(ins.draft))
                                }
                            if (courseWriteOps.isNotEmpty()) {
                                suppressObserverUntil = clock() + 5_000L
                                executedRemoteWrite = true
                            }
                            val courseResults = executeRemoteWrites(courseWriteOps)
                            var cResultIdx = 0
                            for (del in cPlan.deletes) {
                                if ((courseResults[cResultIdx++] as RemoteWriteResult.Deleted).success) changedCount++
                            }
                            for (upd in cPlan.updates) {
                                if ((courseResults[cResultIdx++] as RemoteWriteResult.Updated).success) {
                                    changedCount++
                                    nextCourseLinks += CourseExportLink(upd.slotKey, upd.calendarId, upd.eventId, upd.slotHash)
                                }
                            }
                            for (ins in cPlan.inserts) {
                                val newId = (courseResults[cResultIdx++] as RemoteWriteResult.Inserted).eventId
                                if (newId != null) {
                                    changedCount++
                                    nextCourseLinks += CourseExportLink(ins.slotKey, ins.draft.calendarId, newId, ins.slotHash)
                                }
                            }
                            store.saveCourseLinks(nextCourseLinks)
                        }
                    } finally {
                        if (executedRemoteWrite) {
                            val suppressUntil = clock() + SELF_WRITE_SUPPRESSION_WINDOW_MS
                            suppressObserverUntil = suppressUntil
                            store.writeSuppressWorkerUntil(suppressUntil)
                        }
                    }

                    lastSyncedSnap = repo.snapshot.value
                    val finishedAt = clock()
                    lastAttemptAt = finishedAt
                    val nextPrefs = prefs.copy(lastSyncAt = finishedAt)
                    val postSyncWatchedIds = watchedCalendarIds(nextPrefs)
                    val watermarkConfigPrefix = buildWatermarkConfigPrefix(nextPrefs, postSyncWatchedIds)
                    val watermarkEvents =
                        if (!executedRemoteWrite && postSyncWatchedIds == queryIds.sorted()) {
                            remotes
                        } else if (postSyncWatchedIds.isEmpty()) {
                            emptyList()
                        } else {
                            queryWatchedRawEvents(postSyncWatchedIds, finishedAt)
                        }
                    if (watermarkEvents != null) {
                        store.writeSyncWatermark(computeWatchedEventsWatermark(watermarkConfigPrefix, watermarkEvents))
                    }
                    val persistedLastSyncAt = prefs.lastSyncAt
                    val shouldPersistLastSyncAt =
                        changedCount > 0 ||
                            persistedLastSyncAt == null ||
                            finishedAt - persistedLastSyncAt >= LAST_SYNC_PERSIST_INTERVAL_MS ||
                            finishedAt < persistedLastSyncAt
                    if (shouldPersistLastSyncAt) {
                        store.writePrefs(nextPrefs)
                    }
                    _state.value = _state.value.copy(calendars = cals, prefs = nextPrefs, syncing = false, lastError = null)
                    CalendarSyncResult.Synced(changedCount)
                }
            } catch (e: CancellationException) {
                _state.value = _state.value.copy(syncing = false)
                throw e
            } catch (e: Throwable) {
                lastAttemptAt = clock()
                val message = e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName ?: "CalendarSyncError"
                _state.value = _state.value.copy(syncing = false, lastError = message)
                if (e !is SecurityException) {
                    Telemetry.captureException("CalendarSync", e)
                }
                CalendarSyncResult.Failed(message = message, cause = e)
            }
        }

    private fun queryCalendars(): List<SystemCalendarAccount> = runCatching { queryCalendarsOrThrow() }.getOrDefault(emptyList())

    private fun queryCalendarsOrThrow(): List<SystemCalendarAccount> {
        val out = mutableListOf<SystemCalendarAccount>()
        val projection =
            arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.ACCOUNT_NAME,
                CalendarContract.Calendars.ACCOUNT_TYPE,
                CalendarContract.Calendars.CALENDAR_COLOR,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            )
        context.contentResolver
            .query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.DELETED} = 0",
                null,
                "${CalendarContract.Calendars.ACCOUNT_NAME} ASC, ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val display = c.getString(1).orEmpty().ifBlank { c.getString(2).orEmpty() }
                    val accName = c.getString(2).orEmpty()
                    val accType = c.getString(3).orEmpty()
                    val color = if (c.isNull(4)) DEFAULT_CALENDAR_COLOR else c.getInt(4)
                    val access = if (c.isNull(5)) 0 else c.getInt(5)
                    out +=
                        SystemCalendarAccount(
                            id = id,
                            displayName = display,
                            accountName = accName,
                            accountType = accType,
                            color = color,
                            writable = access >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR,
                        )
                }
            }
        return out
    }

    private fun watchedCalendarIds(prefs: CalendarSyncPrefs): List<Long> {
        val courseCalendarIds =
            if (store.hasCourseLinks()) {
                store.loadCourseLinks().map { it.calendarId }
            } else {
                emptyList()
            }
        return (prefs.selectedCalendarIds + courseCalendarIds).distinct().sorted()
    }

    private fun buildWatermarkConfigPrefix(
        prefs: CalendarSyncPrefs,
        watchedCalendarIds: List<Long>,
    ): String =
        buildString {
            append("v1|sel=")
            append(prefs.selectedCalendarIds.sorted().joinToString(","))
            append("|pri=")
            append(prefs.primaryCalendarId ?: -1L)
            append("|exp=")
            append(prefs.exportCourses)
            append("|watch=")
            append(watchedCalendarIds.sorted().joinToString(","))
        }

    private fun extractSpecificEventIds(triggeredContentUris: List<Uri>): List<Long>? {
        if (triggeredContentUris.isEmpty()) return null
        val ids = ArrayList<Long>(triggeredContentUris.size)
        for (uri in triggeredContentUris) {
            if (uri.authority != CalendarContract.AUTHORITY) return null
            val segments = uri.pathSegments
            if (segments.size != 2 || segments[0] != "events") return null
            val id = segments[1].toLongOrNull()?.takeIf { it >= 0L } ?: return null
            ids += id
        }
        return ids.distinct()
    }

    private fun queryEventCalendarIds(eventIds: List<Long>): Map<Long, Long>? {
        if (eventIds.isEmpty()) return emptyMap()
        val result = HashMap<Long, Long>(eventIds.size)
        val projection =
            arrayOf(
                CalendarContract.Events._ID,
                CalendarContract.Events.CALENDAR_ID,
            )
        for (chunk in eventIds.chunked(200)) {
            val ph = chunk.joinToString(",") { "?" }
            val queried =
                runCatching {
                    context.contentResolver
                        .query(
                            CalendarContract.Events.CONTENT_URI,
                            projection,
                            "${CalendarContract.Events._ID} IN ($ph)",
                            chunk.map { it.toString() }.toTypedArray(),
                            null,
                        )?.use { c ->
                            while (c.moveToNext()) {
                                if (!c.isNull(0) && !c.isNull(1)) {
                                    result[c.getLong(0)] = c.getLong(1)
                                }
                            }
                            true
                        } ?: false
                }.getOrDefault(false)
            if (!queried) return null
        }
        return result
    }

    private fun computeWatchedEventsWatermark(
        configPrefix: String,
        events: List<SystemEvent>,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")

        fun updateField(value: String?) {
            if (value == null) {
                digest.update(0)
            } else {
                digest.update(1)
                val bytes = value.toByteArray(Charsets.UTF_8)
                digest.update((bytes.size ushr 24).toByte())
                digest.update((bytes.size ushr 16).toByte())
                digest.update((bytes.size ushr 8).toByte())
                digest.update(bytes.size.toByte())
                digest.update(bytes)
            }
        }

        fun updateLong(value: Long) {
            for (shift in 56 downTo 0 step 8) {
                digest.update((value ushr shift).toByte())
            }
        }

        val sorted = events.sortedWith(compareBy<SystemEvent>({ it.calendarId }, { it.eventId }))
        for (ev in sorted) {
            updateLong(ev.calendarId)
            updateLong(ev.eventId)
            updateField(ev.title)
            updateField(ev.description)
            updateField(ev.location)
            updateLong(ev.dtStartMillis)
            val dtEnd = ev.dtEndMillis
            if (dtEnd != null) {
                digest.update(1)
                updateLong(dtEnd)
            } else {
                digest.update(0)
            }
            updateField(ev.durationRfc2445)
            digest.update(if (ev.allDay) 1 else 0)
            updateField(ev.rrule)
            digest.update(if (ev.deleted) 1 else 0)
            updateField(ev.customAppUri)
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        return "$configPrefix|hash=$hex"
    }

    private fun watchedEventsSelection(
        calendarIds: List<Long>,
        nowMillis: Long,
    ): Pair<String, Array<String>> {
        val windowStart = nowMillis - 90L * 24L * 3600_000L
        val windowEnd = nowMillis + 365L * 24L * 3600_000L
        val placeholders = calendarIds.joinToString(",") { "?" }
        val selection =
            "${CalendarContract.Events.CALENDAR_ID} IN ($placeholders) AND " +
                "(${CalendarContract.Events.RRULE} IS NOT NULL OR (${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?))"
        val args = (calendarIds.map { it.toString() } + listOf(windowStart.toString(), windowEnd.toString())).toTypedArray()
        return selection to args
    }

    private fun queryWatchedRawEvents(
        calendarIds: List<Long>,
        nowMillis: Long,
    ): List<SystemEvent>? {
        if (calendarIds.isEmpty()) return emptyList()
        val (selection, args) = watchedEventsSelection(calendarIds, nowMillis)
        return queryRawEventsOrNull(selection, args)
    }

    private fun queryEvents(
        calendarIds: List<Long>,
        nowMillis: Long,
    ): List<SystemEvent> {
        if (calendarIds.isEmpty()) return emptyList()
        val (selection, args) = watchedEventsSelection(calendarIds, nowMillis)

        val rawEvents = queryRawEvents(selection, args)
        if (rawEvents.isEmpty()) return emptyList()

        val remindersByEvent = queryReminders(rawEvents.map { it.eventId })
        return rawEvents.map { ev ->
            val list = remindersByEvent[ev.eventId].orEmpty()
            ev.copy(remindMinutes = list.firstOrNull(), remindMinutesList = list)
        }
    }

    private fun queryEventsByIds(eventIds: List<Long>): Map<Long, SystemEvent> {
        if (eventIds.isEmpty()) return emptyMap()
        val rawEvents = mutableListOf<SystemEvent>()
        for (chunk in eventIds.distinct().chunked(200)) {
            val ph = chunk.joinToString(",") { "?" }
            rawEvents +=
                queryRawEvents(
                    "${CalendarContract.Events._ID} IN ($ph)",
                    chunk.map { it.toString() }.toTypedArray(),
                )
        }
        if (rawEvents.isEmpty()) return emptyMap()
        val remindersByEvent = queryReminders(rawEvents.map { it.eventId })
        return rawEvents.associate { ev ->
            val list = remindersByEvent[ev.eventId].orEmpty()
            ev.eventId to ev.copy(remindMinutes = list.firstOrNull(), remindMinutesList = list)
        }
    }

    private fun queryRawEvents(
        selection: String,
        args: Array<String>,
    ): List<SystemEvent> = queryRawEventsOrThrow(selection, args).orEmpty()

    private fun queryRawEventsOrNull(
        selection: String,
        args: Array<String>,
    ): List<SystemEvent>? = runCatching { queryRawEventsOrThrow(selection, args) }.getOrNull()

    private fun queryRawEventsOrThrow(
        selection: String,
        args: Array<String>,
    ): List<SystemEvent>? {
        val projection =
            arrayOf(
                CalendarContract.Events._ID,
                CalendarContract.Events.CALENDAR_ID,
                CalendarContract.Events.TITLE,
                CalendarContract.Events.DESCRIPTION,
                CalendarContract.Events.EVENT_LOCATION,
                CalendarContract.Events.DTSTART,
                CalendarContract.Events.DTEND,
                CalendarContract.Events.DURATION,
                CalendarContract.Events.ALL_DAY,
                CalendarContract.Events.RRULE,
                CalendarContract.Events.DELETED,
                CalendarContract.Events.CUSTOM_APP_URI,
            )

        val rawEvents = mutableListOf<SystemEvent>()
        val cursor =
            context.contentResolver
                .query(CalendarContract.Events.CONTENT_URI, projection, selection, args, null)
                ?: return null
        cursor.use { c ->
            while (c.moveToNext()) {
                val evId = c.getLong(0)
                val calId = c.getLong(1)
                val title = c.getString(2).orEmpty()
                val desc = c.getString(3).orEmpty()
                val loc = c.getString(4).orEmpty()
                val dtStart = if (c.isNull(5)) continue else c.getLong(5)
                val dtEnd = if (c.isNull(6)) null else c.getLong(6).takeIf { it > 0L }
                val dur = c.getString(7)?.takeIf { it.isNotBlank() }
                val allDay = !c.isNull(8) && c.getInt(8) != 0
                val rrule = c.getString(9)?.takeIf { it.isNotBlank() }
                val deleted = !c.isNull(10) && c.getInt(10) != 0
                val appUri = c.getString(11)?.takeIf { it.isNotBlank() }
                rawEvents +=
                    SystemEvent(
                        eventId = evId,
                        calendarId = calId,
                        title = title,
                        description = desc,
                        location = loc,
                        dtStartMillis = dtStart,
                        dtEndMillis = dtEnd,
                        durationRfc2445 = dur,
                        allDay = allDay,
                        rrule = rrule,
                        remindMinutes = null,
                        deleted = deleted,
                        customAppUri = appUri,
                    )
            }
        }
        return rawEvents
    }

    private fun queryReminders(eventIds: List<Long>): Map<Long, List<Int>> {
        val grouped = HashMap<Long, MutableSet<Int>>()
        for (chunk in eventIds.chunked(200)) {
            val ph = chunk.joinToString(",") { "?" }
            runCatching {
                context.contentResolver
                    .query(
                        CalendarContract.Reminders.CONTENT_URI,
                        arrayOf(CalendarContract.Reminders.EVENT_ID, CalendarContract.Reminders.MINUTES),
                        "${CalendarContract.Reminders.EVENT_ID} IN ($ph)",
                        chunk.map { it.toString() }.toTypedArray(),
                        null,
                    )?.use { c ->
                        while (c.moveToNext()) {
                            val eid = c.getLong(0)
                            val min = c.getInt(1)
                            if (min >= 0) grouped.getOrPut(eid) { linkedSetOf() } += min
                        }
                    }
            }
        }
        return grouped.mapValues { (_, set) -> set.sorted() }
    }

    private fun draftToContentValues(draft: SystemEventDraft): ContentValues =
        ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, draft.calendarId)
            put(CalendarContract.Events.TITLE, draft.title)
            put(CalendarContract.Events.DESCRIPTION, draft.description)
            put(CalendarContract.Events.EVENT_LOCATION, draft.location)
            put(CalendarContract.Events.DTSTART, draft.dtStartMillis)
            if (draft.dtEndMillis != null) {
                put(CalendarContract.Events.DTEND, draft.dtEndMillis)
                putNull(CalendarContract.Events.DURATION)
            } else {
                putNull(CalendarContract.Events.DTEND)
                put(CalendarContract.Events.DURATION, draft.durationRfc2445)
            }
            put(CalendarContract.Events.ALL_DAY, if (draft.allDay) 1 else 0)
            put(CalendarContract.Events.EVENT_TIMEZONE, if (draft.allDay) "UTC" else TimeZone.getDefault().id)
            if (draft.rrule != null) {
                put(CalendarContract.Events.RRULE, draft.rrule)
            } else {
                putNull(CalendarContract.Events.RRULE)
            }
            put(CalendarContract.Events.HAS_ALARM, if (draft.effectiveRemindMinutes.isNotEmpty()) 1 else 0)
            put(CalendarContract.Events.CUSTOM_APP_PACKAGE, context.packageName)
            put(CalendarContract.Events.CUSTOM_APP_URI, draft.customAppUri)
        }

    private sealed interface RemoteWriteOp {
        val opCount: Int

        data class Delete(
            val eventId: Long,
        ) : RemoteWriteOp {
            override val opCount: Int = 1
        }

        data class Update(
            val eventId: Long,
            val draft: SystemEventDraft,
            val updateReminders: Boolean,
        ) : RemoteWriteOp {
            override val opCount: Int =
                1 + if (updateReminders) 1 + draft.effectiveRemindMinutes.size else 0
        }

        data class Insert(
            val draft: SystemEventDraft,
        ) : RemoteWriteOp {
            override val opCount: Int = 1 + draft.effectiveRemindMinutes.size
        }
    }

    private sealed interface RemoteWriteResult {
        data class Deleted(
            val success: Boolean,
        ) : RemoteWriteResult

        data class Updated(
            val success: Boolean,
        ) : RemoteWriteResult

        data class Inserted(
            val eventId: Long?,
        ) : RemoteWriteResult
    }

    private fun executeRemoteWrites(items: List<RemoteWriteOp>): List<RemoteWriteResult> {
        if (items.isEmpty()) return emptyList()
        val out = ArrayList<RemoteWriteResult>(items.size)
        var currentChunk = mutableListOf<RemoteWriteOp>()
        var currentOpCount = 0
        for (item in items) {
            if (currentChunk.isNotEmpty() && currentOpCount + item.opCount > MAX_BATCH_OPS) {
                out += executeBatchChunk(currentChunk)
                currentChunk = mutableListOf()
                currentOpCount = 0
            }
            currentChunk += item
            currentOpCount += item.opCount
        }
        if (currentChunk.isNotEmpty()) {
            out += executeBatchChunk(currentChunk)
        }
        return out
    }

    private fun executeBatchChunk(chunk: List<RemoteWriteOp>): List<RemoteWriteResult> {
        val operations = ArrayList<ContentProviderOperation>(chunk.sumOf { it.opCount })
        val eventOpIndices = IntArray(chunk.size)
        for ((idx, item) in chunk.withIndex()) {
            val eventOpIndex = operations.size
            eventOpIndices[idx] = eventOpIndex
            when (item) {
                is RemoteWriteOp.Delete -> {
                    val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, item.eventId)
                    operations +=
                        ContentProviderOperation
                            .newDelete(uri)
                            .withYieldAllowed(true)
                            .build()
                }

                is RemoteWriteOp.Update -> {
                    val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, item.eventId)
                    operations +=
                        ContentProviderOperation
                            .newUpdate(uri)
                            .withValues(draftToContentValues(item.draft))
                            .withYieldAllowed(true)
                            .build()
                    if (item.updateReminders) {
                        operations +=
                            ContentProviderOperation
                                .newDelete(CalendarContract.Reminders.CONTENT_URI)
                                .withSelection("${CalendarContract.Reminders.EVENT_ID} = ?", arrayOf(item.eventId.toString()))
                                .build()
                        for (remindMinutes in item.draft.effectiveRemindMinutes) {
                            operations +=
                                ContentProviderOperation
                                    .newInsert(CalendarContract.Reminders.CONTENT_URI)
                                    .withValue(CalendarContract.Reminders.EVENT_ID, item.eventId)
                                    .withValue(CalendarContract.Reminders.MINUTES, remindMinutes)
                                    .withValue(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                                    .build()
                        }
                    }
                }

                is RemoteWriteOp.Insert -> {
                    operations +=
                        ContentProviderOperation
                            .newInsert(CalendarContract.Events.CONTENT_URI)
                            .withValues(draftToContentValues(item.draft))
                            .withYieldAllowed(true)
                            .build()
                    for (remindMinutes in item.draft.effectiveRemindMinutes) {
                        operations +=
                            ContentProviderOperation
                                .newInsert(CalendarContract.Reminders.CONTENT_URI)
                                .withValueBackReference(CalendarContract.Reminders.EVENT_ID, eventOpIndex)
                                .withValue(CalendarContract.Reminders.MINUTES, remindMinutes)
                                .withValue(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                                .build()
                    }
                }
            }
        }

        val batchResults =
            try {
                context.contentResolver.applyBatch(CalendarContract.AUTHORITY, operations)
            } catch (_: OperationApplicationException) {
                null
            } catch (_: RemoteException) {
                null
            } catch (_: RuntimeException) {
                null
            }

        if (batchResults == null || batchResults.size < operations.size) {
            return executeChunkFallback(chunk)
        }

        return chunk.mapIndexed { idx, item ->
            val result = batchResults[eventOpIndices[idx]]
            when (item) {
                is RemoteWriteOp.Delete -> {
                    RemoteWriteResult.Deleted((result?.count ?: 0) >= 0)
                }

                is RemoteWriteOp.Update -> {
                    RemoteWriteResult.Updated((result?.count ?: 0) >= 0)
                }

                is RemoteWriteOp.Insert -> {
                    val eventId =
                        result
                            ?.uri
                            ?.let { runCatching { ContentUris.parseId(it) }.getOrNull() }
                            ?.takeIf { it >= 0L }
                    RemoteWriteResult.Inserted(eventId)
                }
            }
        }
    }

    private fun executeChunkFallback(chunk: List<RemoteWriteOp>): List<RemoteWriteResult> =
        chunk.map { item ->
            when (item) {
                is RemoteWriteOp.Delete -> RemoteWriteResult.Deleted(deleteRemoteEvent(item.eventId))
                is RemoteWriteOp.Update -> RemoteWriteResult.Updated(updateRemoteEvent(item.eventId, item.draft, item.updateReminders))
                is RemoteWriteOp.Insert -> RemoteWriteResult.Inserted(insertRemoteEvent(item.draft))
            }
        }

    private fun insertRemoteEvent(draft: SystemEventDraft): Long? {
        val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, draftToContentValues(draft)) ?: return null
        val eventId = runCatching { ContentUris.parseId(uri) }.getOrNull()?.takeIf { it >= 0L } ?: return null
        insertEventReminders(eventId, draft.effectiveRemindMinutes)
        return eventId
    }

    private fun updateRemoteEvent(
        eventId: Long,
        draft: SystemEventDraft,
        updateReminders: Boolean = true,
    ): Boolean {
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val updated = context.contentResolver.update(uri, draftToContentValues(draft), null, null)
        if (updateReminders) {
            syncEventReminders(eventId, draft.effectiveRemindMinutes)
        }
        return updated >= 0
    }

    private fun deleteRemoteEvent(eventId: Long): Boolean {
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        return context.contentResolver.delete(uri, null, null) >= 0
    }

    private fun syncEventReminders(
        eventId: Long,
        reminders: List<Int>,
    ) {
        runCatching {
            context.contentResolver.delete(
                CalendarContract.Reminders.CONTENT_URI,
                "${CalendarContract.Reminders.EVENT_ID} = ?",
                arrayOf(eventId.toString()),
            )
            insertEventReminders(eventId, reminders)
        }
    }

    private fun insertEventReminders(
        eventId: Long,
        reminders: List<Int>,
    ) {
        runCatching {
            for (remindMinutes in Reminders.normalize(null, reminders)) {
                val cv =
                    ContentValues().apply {
                        put(CalendarContract.Reminders.EVENT_ID, eventId)
                        put(CalendarContract.Reminders.MINUTES, remindMinutes)
                        put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                    }
                context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, cv)
            }
        }
    }

    companion object {
        const val LOCAL_ACCOUNT_NAME = "Goke"
        internal const val MAX_BATCH_OPS = 100
        internal const val SELF_WRITE_SUPPRESSION_WINDOW_MS = 60_000L
        internal const val FOREGROUND_RESUME_COOLDOWN_MS = 60_000L
        internal const val LAST_SYNC_PERSIST_INTERVAL_MS = 15L * 60L * 1_000L
        private const val DEFAULT_CALENDAR_COLOR = 0xFF2B6CB0.toInt()
    }
}
