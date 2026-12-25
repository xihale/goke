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
) : SQLiteOpenHelper(context, name, null, 3) {
    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE records (id TEXT PRIMARY KEY, kind TEXT NOT NULL, json TEXT NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER)")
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

    /** 事务内写入或删除记录。 */
    fun write(
        upserts: Collection<Record>,
        deletes: Collection<String>,
    ) {
        val db = writableDatabase
        db.transaction {
            upsertRecords(this, upserts)
            for (id in deletes) delete("records", "id = ?", arrayOf(id))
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

    fun clearAll() {
        writableDatabase.transaction {
            delete("records", null, null)
        }
    }
}
