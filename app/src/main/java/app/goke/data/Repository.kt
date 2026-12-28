package app.goke.data

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.apply
import app.goke.core.change.canUndo
import app.goke.core.change.record
import app.goke.core.change.undo
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.FocusSession
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckIn
import app.goke.core.model.Record
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.model.TaskTemplate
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
 * 数据仓库：持有内存快照（StateFlow），所有写入都是「变更集」——写库 + 更新快照，
 * 仅在内存中保留最近一次可撤销变更集（[lastUndoable]）供单步撤销。
 */
class Repository(
    private val db: MintDb,
    private val ids: IdGenerator = Ids,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onAfterPurge: ((Snapshot, ChangeSet?) -> Unit)? = null,
) {
    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    /** 内存中保留的最近一次可撤销变更集；撤销成功或替换全部数据后清空。 */
    @Volatile
    var lastUndoable: ChangeSet? = null
        private set

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val lock = Mutex()

    internal var loadCount = 0

    suspend fun load() =
        withContext(Dispatchers.IO) {
            lock.withLock {
                loadCount += 1
                val records = db.loadRecords()
                // 一次性分组构建快照（旧实现逐条 put()：每条都全表线性查重 + 整表复制，O(N²)）
                val semesters = ArrayList<Semester>()
                val courses = ArrayList<Course>()
                val exceptions = ArrayList<CourseException>()
                val events = ArrayList<Event>()
                val tasks = ArrayList<Task>()
                val lists = ArrayList<TaskList>()
                val focusSessions = ArrayList<FocusSession>()
                val taskTemplates = ArrayList<TaskTemplate>()
                val habits = ArrayList<Habit>()
                val habitCheckIns = ArrayList<HabitCheckIn>()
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
                        is FocusSession -> focusSessions.add(r)
                        is TaskTemplate -> taskTemplates.add(r)
                        is Habit -> habits.add(r)
                        is HabitCheckIn -> habitCheckIns.add(r)
                    }
                }
                if (expiredIds.isNotEmpty()) db.write(emptyList(), expiredIds)
                val snap =
                    Snapshot(
                        semesters,
                        courses,
                        exceptions,
                        events,
                        tasks,
                        lists,
                        focusSessions,
                        taskTemplates,
                        habits,
                        habitCheckIns,
                    )
                _snapshot.value = snap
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

    /** 应用变更集。[record] 为 false 时不更新 [lastUndoable]（例如恢复备份）。 */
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
                db.write(upserts, emptyList())
                _snapshot.value = next
                if (record && !cs.isEmpty) lastUndoable = cs
                cs
            }
        }

    /** 撤销最近一次可撤销变更集（若指定 [csId] 则仅在匹配时撤销）。若后续修改改动了相同内容则返回 false。 */
    suspend fun undo(csId: String? = null): Boolean =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val cs = lastUndoable ?: return@withLock false
                if (csId != null && cs.id != csId) return@withLock false
                if (!_snapshot.value.canUndo(cs)) return@withLock false
                val now = clock()
                val next = _snapshot.value.undo(cs, now)
                val touched = cs.changes.map { it.record.id }.distinct()
                val addedChanges = cs.changes.filterIsInstance<Change.Add>()
                val deletes = addedChanges.map { it.after.id }
                val deleteIds = deletes.toHashSet()
                val upserts = touched.filter { it !in deleteIds }.mapNotNull { next.find(it) }
                db.write(upserts, deletes)
                _snapshot.value = next
                lastUndoable = null
                true
            }
        }

    /** 清空内存中最近一次可撤销变更集（若指定 [csId] 则仅在匹配时清空），便于撤销窗口结束后回收孤儿附件。 */
    suspend fun clearUndoable(csId: String? = null) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val current = lastUndoable ?: return@withLock
                if (csId == null || current.id == csId) {
                    lastUndoable = null
                }
            }
        }

    suspend fun restoreFromTrash(records: Collection<Record>) =
        withContext(Dispatchers.IO) {
            if (records.isEmpty()) return@withContext
            lock.withLock {
                val now = clock()
                val restored = records.map { it.withMeta(now, null) }
                db.write(restored, emptyList())
                _snapshot.value = _snapshot.value.putAll(restored)
            }
        }

    suspend fun purge(records: Collection<Record>) =
        withContext(Dispatchers.IO) {
            if (records.isEmpty()) return@withContext
            val (next, undoable) =
                lock.withLock {
                    db.write(emptyList(), records.map { it.id })
                    val updated = _snapshot.value.purgeAll(records)
                    _snapshot.value = updated
                    updated to lastUndoable
                }
            onAfterPurge?.invoke(next, undoable)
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

    /**
     * 用备份整体替换数据（会清空内存撤销缓存）。
     * 若提供 [beforeReplace]，将在加锁后、清空数据库前执行（例如写入恢复前安全快照）；
     * 该回调抛出异常时会中止替换，避免在未备份的情况下清空现有数据。
     */
    suspend fun replaceAll(
        snapshot: Snapshot,
        beforeReplace: (suspend (Snapshot) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        lock.withLock {
            beforeReplace?.invoke(_snapshot.value)
            db.replaceAll(snapshot.allRecords())
            _snapshot.value = snapshot
            lastUndoable = null
        }
    }

    companion object {
        const val TRASH_DAYS = 30
    }
}
