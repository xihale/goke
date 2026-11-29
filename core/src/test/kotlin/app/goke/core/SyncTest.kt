package app.goke.core

import app.goke.core.model.Course
import app.goke.core.model.Task
import app.goke.core.sync.SyncCodec
import app.goke.core.sync.WireRecord
import app.goke.core.util.MintJson
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SyncTest {
    private val sem = TestUtil.semester

    private fun course(
        id: String,
        name: String,
    ) = Course(id, sem.id, name, dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1, 2))

    private val a = course("a", "高数").withMeta(100, null)

    @Test fun `wire record round trip keeps every record kind`() {
        val task = Task("t1", "交作业").withMeta(5, null)
        for (r in listOf(sem, a, task)) {
            val w = SyncCodec.encode(r)
            assertEquals(r::class.simpleName, w.kind)
            val text = MintJson.encodeToString(WireRecord.serializer(), w)
            val back = SyncCodec.decode(MintJson.decodeFromString(WireRecord.serializer(), text))
            assertEquals(r, back)
        }
    }

    @Test fun `tombstone keeps deletedAt on the wire`() {
        val gone = a.withMeta(300, 300)
        val w = SyncCodec.encode(gone)
        assertEquals(300L, w.deletedAt)
        assertEquals(gone, SyncCodec.decode(w))
    }

    @Test fun `unknown record type is skipped`() {
        val future = MintJson.parseToJsonElement("""{"type":"from-the-future","id":"x"}""").jsonObject
        val w = SyncCodec.encode(a).copy(data = future)
        assertNull(SyncCodec.decode(w))
    }
}
