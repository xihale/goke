package app.goke.data

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.apply
import app.goke.core.change.canRedo
import app.goke.core.change.canUndo
import app.goke.core.change.record
import app.goke.core.change.undo
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Record
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 历史页预计算条目：在后台线程完成 ChangeSet 解析与撤销/重做资格判定。 */
data class HistoryEntry(
    val op: OpRow,
    val canUndo: Boolean,
    val canRedo: Boolean,
)

/**
 * 数据仓库：持有内存快照（StateFlow），所有写入都是「变更集」——写库 + 记录历史 + 更新快照，
 * 因此撤销、预览、导入、AI 修改走同一条路径。
 */
class Repository(
    private val db: MintDb,
    private val ids: IdGenerator = Ids,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    private val _history = MutableStateFlow<List<OpRow>>(emptyList())
    val history: StateFlow<List<OpRow>> = _history.asStateFlow()

    /** 操作历史按需加载：从未打开过历史页就不读 oplog（冷启动路径上省掉 100 条大 JSON 的解析）。 */
    private var historyLoaded = false

    /** 打开历史页（或撤销页）时调用；之后每次提交都会增量刷新内存中的历史。 */
    suspend fun ensureHistoryLoaded() =
        withContext(Dispatchers.IO) {
            lock.withLock {
                if (!historyLoaded) {
                    _history.value = db.ops(HISTORY_LIMIT)
                    historyLoaded = true
                }
            }
        }

    /**
     * 在后台调度器预计算历史列表的撤销/重做资格；
     * 当新的 [Snapshot] 或 [history] 到来时通过 [mapLatest] 取消陈旧计算。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun historyEntriesFlow(dispatcher: CoroutineDispatcher = Dispatchers.Default): Flow<List<HistoryEntry>> =
        combine(history, snapshot) { ops, snap -> ops to snap }
            .mapLatest { (ops, snap) -> computeHistoryEntries(ops, snap) }
            .flowOn(dispatcher)

    internal suspend fun computeHistoryEntries(
        ops: List<OpRow>,
        snapshot: Snapshot,
    ): List<HistoryEntry> =
        ops.map { op ->
            currentCoroutineContext().ensureActive()
            val cs = parseChangeSet(op)
            val canUndo = op.undoneAt == null && cs != null && snapshot.canUndo(cs)
            val canRedo = op.undoneAt != null && cs != null && snapshot.canRedo(cs)
            HistoryEntry(op = op, canUndo = canUndo, canRedo = canRedo)
        }

    internal fun isChangeSetCached(opId: String): Boolean = synchronized(changeSetCache) { changeSetCache.containsKey(opId) }

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val lock = Mutex()

    /** 缓存已解析的变更集，避免历史页重组时反复 JSON 反序列化；按 LRU 限制上限。 */
    private val changeSetCache =
        object : LinkedHashMap<String, ChangeSet>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChangeSet>?): Boolean = size > CHANGE_SET_CACHE_LIMIT
        }

    private fun parseChangeSet(op: OpRow): ChangeSet? {
        synchronized(changeSetCache) {
            changeSetCache[op.id]?.let { return it }
        }
        val parsed = runCatching { ChangeSet.fromJson(op.json) }.getOrNull() ?: return null
        synchronized(changeSetCache) {
            changeSetCache[op.id] = parsed
        }
        return parsed
    }

    suspend fun load() =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val records = db.loadRecords()
                // 一次性分组构建快照（旧实现逐条 put()：每条都全表线性查重 + 整表复制，O(N²)）
                val semesters = ArrayList<Semester>()
                val courses = ArrayList<Course>()
                val exceptions = ArrayList<CourseException>()
                val events = ArrayList<Event>()
                val tasks = ArrayList<Task>()
                val lists = ArrayList<TaskList>()
                val now = clock()
                // 30 天前删除的回收站内容顺带清理（物理删除，与旧行为一致）
                val cutoff = now - TRASH_DAYS * 24L * 3600_000L
                val expiredIds = ArrayList<String>()
                for (r in records) {
                    if ((r.deletedAt ?: Long.MAX_VALUE) < cutoff) {
                        expiredIds.add(r.id)
                        continue
                    }
                    when (r) {
                        is Semester -> semesters.add(r)
                        is Course -> courses.add(r)
                        is CourseException -> exceptions.add(r)
                        is Event -> events.add(r)
                        is Task -> tasks.add(r)
                        is TaskList -> lists.add(r)
                    }
                }
                if (expiredIds.isNotEmpty()) db.write(emptyList(), expiredIds)
                var snap = Snapshot(semesters, courses, exceptions, events, tasks, lists)
                snap = withDefaultSemester(snap, now)
                _snapshot.value = snap
                // 历史不在这里读：ensureHistoryLoaded() 由历史页首次进入时触发
                _ready.value = true
            }
        }

    private fun withDefaultSemester(
        snap: Snapshot,
        now: Long,
    ): Snapshot {
        if (snap.semesters.any { it.deletedAt == null }) return snap
        val sem = Semester(ids.next(), "2026–2027 学年第一学期", GdutPeriods.week1Monday, 20, GdutPeriods.default, true, now)
        db.write(listOf(sem), emptyList())
        return snap.put(sem)
    }

    /** 若本地没有任何学期，补回默认学期。 */
    suspend fun ensureDefaultSemester() =
        withContext(Dispatchers.IO) {
            lock.withLock { _snapshot.value = withDefaultSemester(_snapshot.value, clock()) }
        }

    /** 应用变更集。[record] 为 false 时不进入历史（例如恢复备份）。 */
    suspend fun commit(
        cs: ChangeSet,
        record: Boolean = true,
    ): ChangeSet =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val now = clock()
                val next = _snapshot.value.apply(cs, now)
                val ids = cs.changes.map { it.record.id }.distinct()
                val upserts = ids.mapNotNull { next.find(it) }
                val op = if (record && !cs.isEmpty) OpRow(cs.id, now, cs.description, cs.source.name, cs.toJson(), null) else null
                db.write(upserts, emptyList(), op)
                if (op != null) {
                    db.trimOps()
                    synchronized(changeSetCache) {
                        changeSetCache[op.id] = cs
                    }
                }
                _snapshot.value = next
                if (op != null && historyLoaded) {
                    _history.value = prependHistory(_history.value, op)
                }
                cs
            }
        }

    /** 某次操作当前能否撤销 / 重做（状态比对，见 [canUndo]、[canRedo]）。 */
    fun undoable(
        op: OpRow,
        snapshot: Snapshot = _snapshot.value,
    ): Boolean = op.undoneAt == null && parseChangeSet(op)?.let { snapshot.canUndo(it) } == true

    fun redoable(
        op: OpRow,
        snapshot: Snapshot = _snapshot.value,
    ): Boolean = op.undoneAt != null && parseChangeSet(op)?.let { snapshot.canRedo(it) } == true

    /** 撤销某次操作。若之后的操作改动了同样的内容则返回 false，不做任何事。可连续撤销多步。 */
    suspend fun undo(opId: String): Boolean =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val op = db.opById(opId)?.takeIf { it.undoneAt == null } ?: return@withLock false
                val cs = parseChangeSet(op) ?: return@withLock false
                if (!_snapshot.value.canUndo(cs)) return@withLock false
                val now = clock()
                val next = _snapshot.value.undo(cs, now)
                val touched = cs.changes.map { it.record.id }.distinct()
                val deletes = cs.changes.filterIsInstance<Change.Add>().map { it.after.id }
                val deleteIds = deletes.toHashSet()
                val upserts = touched.filter { it !in deleteIds }.mapNotNull { next.find(it) }
                db.write(upserts, deletes, null, opId to now)
                _snapshot.value = next
                if (historyLoaded) {
                    _history.value = updateHistoryUndoneAt(_history.value, opId, now)
                }
                true
            }
        }

    /** 重做一个已撤销的操作；当前内容已和撤销后不同则返回 false。 */
    suspend fun redo(opId: String): Boolean =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val op = db.opById(opId)?.takeIf { it.undoneAt != null } ?: return@withLock false
                val cs = parseChangeSet(op) ?: return@withLock false
                if (!_snapshot.value.canRedo(cs)) return@withLock false
                val now = clock()
                val next = _snapshot.value.apply(cs, now)
                val upserts =
                    cs.changes
                        .map { it.record.id }
                        .distinct()
                        .mapNotNull { next.find(it) }
                db.write(upserts, emptyList(), null, opId to null)
                _snapshot.value = next
                if (historyLoaded) {
                    _history.value = updateHistoryUndoneAt(_history.value, opId, null)
                }
                true
            }
        }

    suspend fun restoreFromTrash(r: Record) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val now = clock()
                val restored = r.withMeta(now, null)
                db.write(listOf(restored), emptyList())
                _snapshot.value = _snapshot.value.put(restored)
            }
        }

    suspend fun purge(records: Collection<Record>) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                db.write(emptyList(), records.map { it.id })
                _snapshot.value = _snapshot.value.purgeAll(records)
            }
        }

    /**
     * 用备份整体替换数据（会清空历史）。
     * 若提供 [beforeReplace]，将在加锁后、清空数据库前执行（例如写入恢复前安全快照）；
     * 该回调抛出异常时会中止替换，避免在未备份的情况下清空现有数据。
     */
    suspend fun replaceAll(
        snapshot: Snapshot,
        beforeReplace: (suspend (Snapshot) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        lock.withLock {
            beforeReplace?.invoke(_snapshot.value)
            db.clearAll()
            db.write(snapshot.allRecords(), emptyList())
            _snapshot.value = snapshot
            _history.value = emptyList()
            synchronized(changeSetCache) { changeSetCache.clear() }
        }
    }

    private fun prependHistory(
        current: List<OpRow>,
        op: OpRow,
    ): List<OpRow> {
        val withoutDup = if (current.any { it.id == op.id }) current.filterNot { it.id == op.id } else current
        return if (withoutDup.isEmpty() || op.createdAt >= withoutDup.first().createdAt) {
            ArrayList<OpRow>(minOf(withoutDup.size + 1, HISTORY_LIMIT)).apply {
                add(op)
                val takeCount = minOf(withoutDup.size, HISTORY_LIMIT - 1)
                for (i in 0 until takeCount) add(withoutDup[i])
            }
        } else {
            (listOf(op) + withoutDup).sortedByDescending { it.createdAt }.take(HISTORY_LIMIT)
        }
    }

    private fun updateHistoryUndoneAt(
        current: List<OpRow>,
        opId: String,
        undoneAt: Long?,
    ): List<OpRow> {
        val idx = current.indexOfFirst { it.id == opId }
        if (idx < 0) return current
        val target = current[idx]
        if (target.undoneAt == undoneAt) return current
        return ArrayList(current).apply {
            set(idx, target.copy(undoneAt = undoneAt))
        }
    }

    companion object {
        const val TRASH_DAYS = 30
        internal const val HISTORY_LIMIT = 100
        private const val CHANGE_SET_CACHE_LIMIT = 128
    }
}
