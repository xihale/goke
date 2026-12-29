package app.goke.ui.components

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
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import android.provider.Settings as AndroidSettings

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

internal fun isPermissionPermanentlyDenied(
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
 * 共享的运行时权限请求器（支持多权限）：
 * - 发起请求前记录各权限的 `shouldShowRequestPermissionRationale` 状态；
 * - 请求返回未授权时结合请求前后 rationale 状态识别永久拒绝并回传 [permanentlyDenied]；
 * - 若无法从当前 Context 解包出宿主 Activity，则直接按永久拒绝回传以便调用方引导打开应用详情设置页。
 */
@Composable
fun rememberRuntimePermissionsRequester(
    permissions: List<String>,
    onResult: (granted: Boolean, permanentlyDenied: Boolean) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val currentPermissions by rememberUpdatedState(permissions)
    val currentOnResult by rememberUpdatedState(onResult)
    var preRequestRationale by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }

    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
            val targetPerms = currentPermissions
            val granted =
                targetPerms.all { perm ->
                    res[perm] == true || ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
                }
            val permanentlyDenied =
                if (!granted && res.isNotEmpty()) {
                    val activity = context.findActivity()
                    if (activity == null) {
                        true
                    } else {
                        val postRequestRationale =
                            targetPerms.associateWith { perm ->
                                ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
                            }
                        isPermissionPermanentlyDenied(
                            permissions = targetPerms,
                            results = res,
                            preRequestRationale = preRequestRationale,
                            postRequestRationale = postRequestRationale,
                        )
                    }
                } else {
                    false
                }
            currentOnResult(granted, permanentlyDenied)
        }

    return remember(context, launcher) {
        {
            val targetPerms = currentPermissions
            val activity = context.findActivity()
            if (activity == null) {
                currentOnResult(false, true)
            } else {
                preRequestRationale =
                    targetPerms.associateWith { perm ->
                        ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
                    }
                launcher.launch(targetPerms.toTypedArray())
            }
        }
    }
}

/** 单权限快捷入口，委托给 [rememberRuntimePermissionsRequester]。 */
@Composable
fun rememberRuntimePermissionRequester(
    permission: String,
    onResult: (granted: Boolean, permanentlyDenied: Boolean) -> Unit,
): () -> Unit =
    rememberRuntimePermissionsRequester(
        permissions = remember(permission) { listOf(permission) },
        onResult = onResult,
    )
