package app.goke.core.erke

import kotlinx.serialization.Serializable

/** 第二课堂数据加载状态。 */
enum class ErkePhase {
    IDLE,
    LOADING,
    ERROR,
}

/** 第二课堂首页个人概览与累计学时（`/api/student/dashboard/index`）。 */
@Serializable
data class ErkeOverview(
    val studentName: String = "",
    val campusId: Int? = null,
    val entryYear: Int? = null,
    val status: String = "",
    val collegeName: String = "",
    val majorName: String = "",
    val yearLimit: Int? = null,
    val totalPeriods: Double = 0.0,
    val activitiesCount: Int = 0,
    val labourPeriods: Double = 0.0,
    val canUseLabour: Boolean = false,
)

/** 单条素拓学时入账记录（`/api/student/dashboard/course` 与 `/api/student/dashboard/period`）。 */
@Serializable
data class ErkePeriodRecord(
    val id: Long,
    val periods: Double,
    val topGroupId: Int = 0,
    val groupId: Int = 0,
    val termId: Int? = null,
    val schoolYear: Int? = null,
    val termLabel: String = "",
    val activityId: Long? = null,
    val activityName: String = "",
    val sourceType: String = "",
    val createdAtText: String = "",
)

/** 五大素拓模块进度（`/api/student/dashboard/course`）。 */
@Serializable
data class ErkeModuleProgress(
    val id: Int,
    val name: String,
    val minPeriods: Double = 0.0,
    val maxPeriods: Double = 0.0,
    val ratio: Double = 0.0,
    val maxCredit: Double = 0.0,
    val earnedPeriods: Double = 0.0,
    val records: List<ErkePeriodRecord> = emptyList(),
)

/** 第二课堂活动列表项（`/api/student/activity` 与 `/api/student/activity/my`）。 */
@Serializable
data class ErkeActivity(
    val id: Long,
    val name: String,
    val host: String = "",
    val campusId: Int? = null,
    val topGroupId: Int = 0,
    val groupId: Int = 0,
    val groupName: String = "",
    val isLabour: Boolean = false,
    val periods: Double = 0.0,
    val address: String = "",
    val startedAtIso: String = "",
    val endedAtIso: String = "",
    val startedAtText: String = "",
    val endedAtText: String = "",
    val startedAtMillis: Long? = null,
    val endedAtMillis: Long? = null,
    val applyStartedAtText: String = "",
    val applyEndedAtText: String = "",
    val applyType: String = "",
    val applyLimit: Int = 0,
    val enrolledCount: Int = 0,
    val applyStatus: String = "",
    val activityStatus: String = "",
    val coverUrl: String = "",
    val isApplyNeedAudit: Boolean = false,
)

/** 活动签到/参与评分记录（`/api/student/activity/participate/record`）。 */
@Serializable
data class ErkeParticipateRecord(
    val id: Long,
    val startedAtText: String = "",
    val endedAtText: String = "",
    val periods: Double = 0.0,
    val ratedAtText: String = "",
    val remark: String = "",
)

/** 活动详情（`/api/student/activity/{id}` + 参与记录）。 */
@Serializable
data class ErkeActivityDetail(
    val activity: ErkeActivity,
    val content: String = "",
    val departmentName: String = "",
    val stuOrgName: String = "",
    val colleges: List<String> = emptyList(),
    val participateWay: String = "",
    val participateType: String = "",
    val isLocationLimit: Boolean = false,
    val isApplied: Boolean = false,
    val participateRecords: List<ErkeParticipateRecord> = emptyList(),
)

/** 活动分页结果。 */
@Serializable
data class ErkeActivityPage(
    val items: List<ErkeActivity> = emptyList(),
    val currentPage: Int = 1,
    val lastPage: Int = 1,
    val total: Int = 0,
) {
    val hasMore: Boolean get() = currentPage < lastPage
}

/** 第二课堂页面订阅的不可变状态快照。 */
@Serializable
data class ErkeState(
    val overview: ErkeOverview? = null,
    val modules: List<ErkeModuleProgress> = emptyList(),
    val periodRecords: List<ErkePeriodRecord> = emptyList(),
    val myActivities: List<ErkeActivity> = emptyList(),
    val myActivitiesTotal: Int = 0,
    val myActivitiesPage: Int = 1,
    val myActivitiesLastPage: Int = 1,
    val phase: ErkePhase = ErkePhase.IDLE,
    val message: String? = null,
    val lastSyncAt: Long? = null,
)
