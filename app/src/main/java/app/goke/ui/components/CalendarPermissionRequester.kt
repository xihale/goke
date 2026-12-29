package app.goke.ui.components

import android.Manifest
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import app.goke.R
import app.goke.ui.LocalActions

internal val CALENDAR_PERMISSIONS: Array<String> =
    arrayOf(
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
    )

internal fun isCalendarPermissionPermanentlyDenied(
    permissions: List<String>,
    results: Map<String, Boolean>,
    preRequestRationale: Map<String, Boolean>,
    postRequestRationale: Map<String, Boolean>,
): Boolean =
    isPermissionPermanentlyDenied(
        permissions = permissions,
        results = results,
        preRequestRationale = preRequestRationale,
        postRequestRationale = postRequestRationale,
    )

/**
 * 共享的系统日历权限请求器：
 * - 基于 [rememberRuntimePermissionsRequester] 追踪请求前后 rationale 状态；
 * - 识别永久拒绝或无法解包宿主 Activity 时弹出简短引导并直达应用详情设置页。
 */
@Composable
fun rememberCalendarPermissionRequester(onResult: (granted: Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current

    return rememberRuntimePermissionsRequester(
        permissions = CALENDAR_PERMISSIONS.toList(),
        onResult = { granted, permanentlyDenied ->
            onResult(granted)
            if (!granted && permanentlyDenied) {
                actions.toast(resources.getString(R.string.cal_sync_perm_open_settings_toast))
                openAppDetailsSettings(context)
            }
        },
    )
}
