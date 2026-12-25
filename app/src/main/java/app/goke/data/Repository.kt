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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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

    /** 打开历史页（或撤销页）时调用；之后每次提交都会刷新内存中的历史。 */
    suspend fun ensureHistoryLoaded() =
        withContext(Dispatchers.IO) {
            lock.withLock {
                if (!historyLoaded) {
                    _history.value = db.ops(100)
                    historyLoaded = true
                }
            }
        }

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    @Volatile
    var trackPurges: Boolean = false
        private set

    fun setTrackPurges(enabled: Boolean) {
        trackPurges = enabled
    }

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
                if (op != null) db.trimOps()
                _snapshot.value = next
                // 历史从未被加载过就不再回读 oplog：编辑路径上省掉一次 100 条大 JSON 的查询+解析
                if (op != null && historyLoaded) _history.value = db.ops(100)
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
                val addedChanges = cs.changes.filterIsInstance<Change.Add>()
                val deletes = addedChanges.map { it.after.id }
                val deleteIds = deletes.toHashSet()
                val upserts = touched.filter { it !in deleteIds }.mapNotNull { next.find(it) }
                val tombstones = if (trackPurges) addedChanges.map { it.after.withMeta(now, now) } else emptyList()
                db.write(upserts, deletes, null, opId to now, purged = tombstones)
                _snapshot.value = next
                if (historyLoaded) _history.value = db.ops(100)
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
                if (historyLoaded) _history.value = db.ops(100)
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
                val now = clock()
                val tombstones =
                    if (trackPurges) {
                        records.map { r -> if (r.deletedAt != null) r else r.withMeta(now, now) }
                    } else {
                        emptyList()
                    }
                db.write(emptyList(), records.map { it.id }, purged = tombstones)
                _snapshot.value = _snapshot.value.purgeAll(records)
            }
        }

    /** 应用远端合并记录（严格更新或本地缺失，同时间戳时删除胜出），不写入 oplog 撤销历史。 */
    suspend fun applyRemote(records: Collection<Record>): Int =
        withContext(Dispatchers.IO) {
            if (records.isEmpty()) return@withContext 0
            lock.withLock {
                val current = _snapshot.value
                val toWrite =
                    records.filter { remote ->
                        val local = current.find(remote.id)
                        when {
                            local == null -> true
                            remote.updatedAt > local.updatedAt -> true
                            remote.updatedAt == local.updatedAt && remote.deletedAt != null && local.deletedAt == null -> true
                            else -> false
                        }
                    }
                if (toWrite.isEmpty()) return@withLock 0
                db.write(toWrite, emptyList())
                _snapshot.value = current.putAll(toWrite)
                toWrite.size
            }
        }

    /** 清空本地全部记录但不写墓碑（用于全新安装首次从云端拉取时丢弃自动生成的空默认学期）。 */
    suspend fun discardAllLocal() =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val allIds = _snapshot.value.allRecords().map { it.id }
                if (allIds.isNotEmpty()) {
                    db.write(emptyList(), allIds)
                }
                _snapshot.value = Snapshot()
            }
        }

    suspend fun pendingPurged(): List<Record> =
        withContext(Dispatchers.IO) {
            lock.withLock { db.loadPurged() }
        }

    suspend fun clearPurged(ids: Collection<String>) =
        withContext(Dispatchers.IO) {
            if (ids.isEmpty()) return@withContext
            lock.withLock { db.clearPurged(ids) }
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

    companion object {
        const val TRASH_DAYS = 30
        private const val CHANGE_SET_CACHE_LIMIT = 128
    }
}
