package app.goke.core.repair

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 总务报修页面加载/提交阶段。 */
enum class RepairPhase {
    IDLE,
    LOADING,
    SUBMITTING,
    ERROR,
}

/** 报修业务常量。 */
object RepairConstants {
    /** 学生宿舍空调故障小类 ID：选中时须额外填写空调品牌 `ktbrand`。 */
    const val AC_FAULT_TYPE_ID = "lbs323"

    /** 空调品牌固定可选项（对齐官方表单）。 */
    val AC_BRANDS: List<String> = listOf("美的", "格力", "小天鹅", "TCL", "其他")

    const val MAX_PHOTOS = 6
    const val MAX_CONTENT_LENGTH = 300
    const val MAX_ADDRESS_LENGTH = 60
    const val MAX_PHONE_LENGTH = 30
    const val MAX_RATING_MEMO_LENGTH = 300
}

/** 校区 / 区域选项（`getschool.php`）。 */
@Serializable
data class RepairSchool(
    val id: String,
    val name: String,
)

/** 楼宇选项（`getbuilding.php`）。 */
@Serializable
data class RepairBuilding(
    val id: String,
    val name: String,
)

/** 报修故障小类（`getwxtype.php`）。 */
@Serializable
data class RepairFaultType(
    val id: String,
    val name: String,
    val largeName: String,
    val requiresAcBrand: Boolean = id == RepairConstants.AC_FAULT_TYPE_ID,
)

/** 报修故障大类分组（`getwxtype.php`）。 */
@Serializable
data class RepairCategoryGroup(
    val largeName: String,
    val items: List<RepairFaultType>,
)

/** 我的报修单列表项（`getwybx.php` 17 字段）。 */
@Serializable
data class RepairOrder(
    val id: Int,
    val num: Int = 0,
    val dateCreated: String = "",
    val onTime: String = "",
    val schoolName: String = "",
    val buildingName: String = "",
    val address: String = "",
    val smallName: String = "",
    val content: String = "",
    val username: String = "",
    val userName: String = "",
    val phone: String = "",
    val statusName: String = "",
    val workerName: String = "",
    val workerPhone: String = "",
    val cancelTag: String = "",
    val valueTag: String = "",
) {
    val canCancel: Boolean get() = cancelTag.isNotBlank()
    val canRate: Boolean get() = valueTag.isNotBlank()
    val isActive: Boolean
        get() = statusName.isNotBlank() && statusName !in TERMINAL_STATUSES

    /**
     * 服务端仍标记为受理中，但提交时间距今已满 [AUTO_COMPLETE_DAYS] 天（含）时，视为本地自动归档完成。
     */
    fun isAutoCompletedByAge(now: LocalDateTime = LocalDateTime.now()): Boolean {
        if (!isActive) return false
        val created = parseCreatedDateTime(dateCreated) ?: return false
        return !created.isAfter(now.minusDays(AUTO_COMPLETE_DAYS))
    }

    /**
     * 综合服务端状态、用户手动标记完成集合及 14 天自动归档规则，判断工单是否仍处于「处理中」。
     */
    fun isEffectivelyActive(
        locallyCompletedIds: Set<String> = emptySet(),
        now: LocalDateTime = LocalDateTime.now(),
    ): Boolean {
        if (!isActive) return false
        if (id.toString() in locallyCompletedIds) return false
        if (isAutoCompletedByAge(now)) return false
        return true
    }

    companion object {
        const val AUTO_COMPLETE_DAYS = 14L
        private val TERMINAL_STATUSES = setOf("已取消", "已完工", "已完成", "已评价")
        private val DATE_TIME_SECOND_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        private val DATE_TIME_MINUTE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        private val DATE_ONLY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

        internal fun parseCreatedDateTime(raw: String): LocalDateTime? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            runCatching { LocalDateTime.parse(trimmed, DATE_TIME_SECOND_FMT) }.getOrNull()?.let { return it }
            runCatching { LocalDateTime.parse(trimmed, DATE_TIME_MINUTE_FMT) }.getOrNull()?.let { return it }
            runCatching { LocalDate.parse(trimmed, DATE_ONLY_FMT).atStartOfDay() }.getOrNull()?.let { return it }
            return null
        }
    }
}

/** 受理时间线节点明细键值。 */
@Serializable
data class RepairTimelineField(
    val label: String,
    val value: String,
)

/** 受理时间线单条进度节点（`wybxdetail.php` `.repair-speed`）。 */
@Serializable
data class RepairTimelineNode(
    val title: String,
    val time: String = "",
    val details: List<RepairTimelineField> = emptyList(),
)

/** 报修单详情（`wybxdetail.php`）。 */
@Serializable
data class RepairOrderDetail(
    val id: Int,
    val repairMan: String = "",
    val repairTime: String = "",
    val repairProject: String = "",
    val repairAddress: String = "",
    val repairPhone: String = "",
    val repairContent: String = "",
    val photoUrls: List<String> = emptyList(),
    val timeline: List<RepairTimelineNode> = emptyList(),
)

/** 新建报修单提交请求（`wybxsubmit.php`）。 */
@Serializable
data class RepairSubmitRequest(
    val schoolId: String,
    val buildingId: String,
    val wxType: String,
    val address: String,
    val phone: String,
    val content: String,
    val ktBrand: String = "",
    val onTime: String = "",
)

/** 已完工订单服务评价记录（`getvalue.php`）。 */
@Serializable
data class RepairRating(
    val stars: Int,
    val dateCreated: String = "",
    val content: String = "",
)

/** 本地常用报修地点预设（仅存本机偏好，不进跨设备同步包）。 */
@Serializable
data class RepairLocationPreset(
    val id: String,
    val label: String,
    val schoolId: String,
    val schoolName: String,
    val buildingId: String,
    val buildingName: String,
    val address: String,
    val defaultAcBrand: String = "",
    val lastUsedAt: Long = 0L,
)

/** 本地报修快捷草稿偏好。 */
@Serializable
data class RepairQuickDraftPrefs(
    val presets: List<RepairLocationPreset> = emptyList(),
    val activePresetId: String? = null,
    val recentFaultIds: List<String> = emptyList(),
    val locallyCompletedOrderIds: Set<String> = emptySet(),
)

/** 总务报修页面订阅的不可变状态快照。 */
@Serializable
data class RepairState(
    val orders: List<RepairOrder> = emptyList(),
    val schools: List<RepairSchool> = emptyList(),
    val buildingsBySchool: Map<String, List<RepairBuilding>> = emptyMap(),
    val faultCategories: List<RepairCategoryGroup> = emptyList(),
    val phase: RepairPhase = RepairPhase.IDLE,
    val message: String? = null,
    val lastSyncAt: Long? = null,
)
