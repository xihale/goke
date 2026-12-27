package app.goke.data

import android.content.Context
import androidx.core.content.edit
import app.goke.core.util.MintJson
import app.goke.hotwater.HotWaterOrder
import app.goke.hotwater.HotWaterOrderPage
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/** 本地缓存的单页账单快照（仅存第 1 页非敏感账单字段，不含凭据或个人身份信息）。 */
@Serializable
data class HotWaterBillCacheSnapshot(
    val orders: List<HotWaterOrder> = emptyList(),
    val totalAmount: Double? = null,
    val totalCount: Int? = null,
    val hasMore: Boolean = false,
    val cachedAtMs: Long = 0L,
)

/**
 * 智慧热水账单第 1 页本地缓存：每个 Tab 独立保存最新第 1 页快照，
 * 弱网或离线打开账单页时可先展示上次缓存并提示重试，账号解绑时全部清空。
 */
class HotWaterBillCacheStore(
    context: Context,
) {
    private val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(all: Boolean): HotWaterBillCacheSnapshot? {
        val raw = sp.getString(keyFor(all), null) ?: return null
        if (raw.isBlank()) return null
        return runCatching { MintJson.decodeFromString<HotWaterBillCacheSnapshot>(raw) }.getOrNull()
    }

    fun write(
        all: Boolean,
        page: HotWaterOrderPage,
        cachedAtMs: Long = System.currentTimeMillis(),
    ) {
        val snapshot =
            HotWaterBillCacheSnapshot(
                orders = page.orders,
                totalAmount = page.totalAmount,
                totalCount = page.totalCount,
                hasMore = page.hasMore,
                cachedAtMs = cachedAtMs,
            )
        sp.edit {
            putString(keyFor(all), MintJson.encodeToString(snapshot))
        }
    }

    fun clear() {
        sp.edit {
            remove(KEY_CURRENT)
            remove(KEY_ALL)
        }
    }

    private fun keyFor(all: Boolean): String = if (all) KEY_ALL else KEY_CURRENT

    private companion object {
        const val PREFS_NAME = "hotwater_bills_cache"
        const val KEY_CURRENT = "current_page1"
        const val KEY_ALL = "all_page1"
    }
}
