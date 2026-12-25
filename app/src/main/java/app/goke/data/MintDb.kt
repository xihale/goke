package app.goke.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import app.goke.core.model.Record
import app.goke.core.util.MintJson

/**
 * 本地存储：所有实体存成一张「records」表（JSON + 元数据），与 core 的快照模型一一对应。见 ADR-0002。
 */
class MintDb(
    context: Context,
    name: String = "goke.db",
) : SQLiteOpenHelper(context, name, null, 4) {
    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE records (id TEXT PRIMARY KEY, kind TEXT NOT NULL, json TEXT NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER)")
        db.execSQL("CREATE TABLE sync_purged (id TEXT PRIMARY KEY, json TEXT NOT NULL)")
    }

    override fun onUpgrade(
        db: SQLiteDatabase,
        oldVersion: Int,
        newVersion: Int,
    ) {
        if (oldVersion < 3) {
            db.execSQL("DROP TABLE IF EXISTS purged")
            db.execSQL("DROP TABLE IF EXISTS oplog")
        }
        if (oldVersion < 4) {
            db.execSQL("CREATE TABLE IF NOT EXISTS sync_purged (id TEXT PRIMARY KEY, json TEXT NOT NULL)")
        }
    }

    fun loadRecords(): List<Record> {
        val out = ArrayList<Record>()
        readableDatabase.rawQuery("SELECT json FROM records", null).use { c ->
            while (c.moveToNext()) {
                runCatching { MintJson.decodeFromString(Record.serializer(), c.getString(0)) }.getOrNull()?.let(out::add)
            }
        }
        return out
    }

    /** 事务内写入或删除记录，可选写入待同步的彻底删除墓碑。 */
    fun write(
        upserts: Collection<Record>,
        deletes: Collection<String>,
        purged: Collection<Record> = emptyList(),
    ) {
        val db = writableDatabase
        db.transaction {
            upsertRecords(this, upserts)
            for (id in deletes) delete("records", "id = ?", arrayOf(id))
            for (p in purged) {
                val v =
                    ContentValues().apply {
                        put("id", p.id)
                        put("json", MintJson.encodeToString(Record.serializer(), p))
                    }
                replaceOrThrow("sync_purged", null, v)
            }
        }
    }

    /** 单事务原子替换：清空 records 并写入全量记录；中途失败时整体回滚。 */
    fun replaceAll(records: Collection<Record>) {
        writableDatabase.transaction {
            delete("records", null, null)
            upsertRecords(this, records)
        }
    }

    private fun upsertRecords(
        db: SQLiteDatabase,
        upserts: Collection<Record>,
    ) {
        for (r in upserts) {
            val v =
                ContentValues().apply {
                    put("id", r.id)
                    put("kind", r::class.simpleName ?: "")
                    put("json", MintJson.encodeToString(Record.serializer(), r))
                    put("updated_at", r.updatedAt)
                    if (r.deletedAt != null) put("deleted_at", r.deletedAt) else putNull("deleted_at")
                }
            db.replaceOrThrow("records", null, v)
        }
    }

    fun loadPurged(): List<Record> {
        val out = ArrayList<Record>()
        readableDatabase.rawQuery("SELECT json FROM sync_purged", null).use { c ->
            while (c.moveToNext()) {
                runCatching { MintJson.decodeFromString(Record.serializer(), c.getString(0)) }.getOrNull()?.let(out::add)
            }
        }
        return out
    }

    fun clearPurged(ids: Collection<String>) {
        if (ids.isEmpty()) return
        writableDatabase.transaction {
            for (id in ids) {
                delete("sync_purged", "id = ?", arrayOf(id))
            }
        }
    }

    fun clearAll() {
        writableDatabase.transaction {
            delete("records", null, null)
            delete("sync_purged", null, null)
        }
    }
}
