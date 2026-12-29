package app.goke.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.goke.R
import app.goke.ui.LocalActions
import android.provider.Settings as AndroidSettings

internal val CALENDAR_PERMISSIONS: Array<String> =
    arrayOf(
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
    )

internal tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

internal fun buildAppDetailsSettingsIntent(context: Context): Intent =
    Intent(
        AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
        "package:${context.packageName}".toUri(),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

internal fun openAppDetailsSettings(context: Context): Boolean =
    runCatching {
        context.startActivity(buildAppDetailsSettingsIntent(context))
    }.isSuccess

internal fun isCalendarPermissionPermanentlyDenied(
    permissions: List<String>,
    results: Map<String, Boolean>,
    preRequestRationale: Map<String, Boolean>,
    postRequestRationale: Map<String, Boolean>,
): Boolean {
    if (results.isEmpty()) return false
    return permissions.any { perm ->
        val granted = results[perm] == true
        if (granted) return@any false
        val hadRationaleBefore = preRequestRationale[perm] == true
        val hasRationaleAfter = postRequestRationale[perm] == true
        !hasRationaleAfter && (hadRationaleBefore || !hadRationaleBefore)
    }
}

/**
 * 共享的系统日历权限请求器：
 * - 发起请求前记录各权限的 `shouldShowRequestPermissionRationale` 状态；
 * - 请求返回未授权时结合请求前后 rationale 状态识别永久拒绝，弹出简短引导并直达应用详情设置页；
 * - 若无法从当前 Context 解包出宿主 Activity，则直接回退打开应用详情设置页。
 */
@Composable
fun rememberCalendarPermissionRequester(onResult: (granted: Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current
    val currentOnResult by rememberUpdatedState(onResult)
    var preRequestRationale by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }

    fun openSettingsWithGuidance() {
        actions.toast(resources.getString(R.string.cal_sync_perm_open_settings_toast))
        openAppDetailsSettings(context)
    }

    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
            val granted =
                CALENDAR_PERMISSIONS.all { perm ->
                    res[perm] == true || ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
                }
            currentOnResult(granted)
            if (!granted && res.isNotEmpty()) {
                val activity = context.findActivity()
                if (activity == null) {
                    openSettingsWithGuidance()
                } else {
                    val postRequestRationale =
                        CALENDAR_PERMISSIONS.associateWith { perm ->
                            ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
                        }
                    if (
                        isCalendarPermissionPermanentlyDenied(
                            permissions = CALENDAR_PERMISSIONS.toList(),
                            results = res,
                            preRequestRationale = preRequestRationale,
                            postRequestRationale = postRequestRationale,
                        )
                    ) {
                        openSettingsWithGuidance()
                    }
                }
            }
        }

    return remember(context, launcher) {
        {
            val activity = context.findActivity()
            if (activity == null) {
                openSettingsWithGuidance()
            } else {
                preRequestRationale =
                    CALENDAR_PERMISSIONS.associateWith { perm ->
                        ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
                    }
                launcher.launch(CALENDAR_PERMISSIONS)
            }
        }
    }
}
