package app.goke.core.sync

import app.goke.core.model.Course
import app.goke.core.model.Record
import app.goke.core.model.Task
import app.goke.core.model.isSafeAttachmentFileName
import app.goke.core.util.MintJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** 局域网网页端交换的单条序列化记录。 */
@Serializable
data class WireRecord(
    val id: String,
    val kind: String,
    val data: JsonObject,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val seq: Long = 0,
)

object SyncCodec {
    fun encode(r: Record): WireRecord =
        WireRecord(
            id = r.id,
            kind = r::class.simpleName ?: "",
            data = MintJson.parseToJsonElement(MintJson.encodeToString(Record.serializer(), r)).jsonObject,
            updatedAt = r.updatedAt,
            deletedAt = r.deletedAt,
        )

    /** 解码失败（例如来自更新版本 App 的未知类型）返回 null，调用方应跳过。 */
    fun decode(w: WireRecord): Record? =
        runCatching { MintJson.decodeFromJsonElement(Record.serializer(), w.data) }
            .getOrNull()
            ?.let { rec ->
                when {
                    rec is Task && rec.attachments.any { !isSafeAttachmentFileName(it.file) } -> {
                        rec.copy(attachments = rec.attachments.filter { isSafeAttachmentFileName(it.file) })
                    }

                    rec is Course && rec.attachments.any { !isSafeAttachmentFileName(it.file) } -> {
                        rec.copy(attachments = rec.attachments.filter { isSafeAttachmentFileName(it.file) })
                    }

                    else -> {
                        rec
                    }
                }
            }
}
