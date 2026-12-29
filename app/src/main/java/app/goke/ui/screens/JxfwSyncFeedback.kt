package app.goke.ui.screens

import app.goke.core.jxfw.JxfwPlan
import app.goke.ui.FeedbackEvent

/**
 * 统一处理教务同步（全量 / 周增量 / 考试）返回后的触觉反馈与提示文案。
 *
 * - 当 [plan] 为 `null` 或携带非空 [JxfwPlan.skippedReason] 时：抑制 [FeedbackEvent.SUCCESS] 与完成提示，
 *   优先展示 [JxfwPlan.skippedReason]，否则回退到 [fallbackSkipMessage]（如 `state.lastResult`），并返回 `false`。
 * - 当 [plan] 非空且未被跳过时：触发 [onSuccessFeedback]，若提供 [successToast] 则展示对应提示，并返回 `true`。
 */
internal fun dispatchJxfwSyncFeedback(
    plan: JxfwPlan?,
    fallbackSkipMessage: String?,
    onSuccessFeedback: () -> Unit,
    showToast: (String) -> Unit,
    successToast: String? = null,
): Boolean {
    val skippedReason = plan?.skippedReason?.takeIf { it.isNotBlank() }
    if (plan == null || skippedReason != null) {
        val message = skippedReason ?: fallbackSkipMessage?.takeIf { it.isNotBlank() }
        if (message != null) {
            showToast(message)
        }
        return false
    }
    onSuccessFeedback()
    if (!successToast.isNullOrBlank()) {
        showToast(successToast)
    }
    return true
}
